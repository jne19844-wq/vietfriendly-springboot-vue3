package com.vietfriendly.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.vietfriendly.config.SocialLoginProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Jwks;
import io.jsonwebtoken.security.RsaPublicJwk;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

@Component
@EnableConfigurationProperties(SocialLoginProperties.class)
public class SocialProviderClient {
    private static final String APPLE = "https://appleid.apple.com";
    private static final String GOOGLE = "https://accounts.google.com";
    private final SocialLoginProperties settings;
    private final RestClient http;
    private final Map<String, KeyCache> keys = new HashMap<>();

    private record KeyCache(Map<String, RSAPublicKey> byId, Instant fetched) {}
    public record Identity(String provider, String subjectHash, String email, String name) {}

    @Autowired
    public SocialProviderClient(SocialLoginProperties settings) {
        this(settings, httpClient());
    }

    SocialProviderClient(SocialLoginProperties settings, RestClient http) {
        this.settings = settings;
        this.http = http;
    }

    private static RestClient httpClient() {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(8));
        return RestClient.builder().requestFactory(factory).build();
    }

    public String authorizationUrl(String provider, String state, String nonce, String verifier) {
        boolean google = "google".equals(provider);
        var uri = UriComponentsBuilder.fromUriString(google ? GOOGLE + "/o/oauth2/v2/auth" : APPLE + "/auth/authorize")
                .queryParam("client_id", google ? settings.googleClientId() : settings.appleClientId())
                .queryParam("redirect_uri", settings.callback(provider))
                .queryParam("response_type", "code")
                .queryParam("scope", google ? "openid email profile" : "email")
                .queryParam("state", state).queryParam("nonce", nonce);
        if (google) {
            uri.queryParam("code_challenge", Base64.getUrlEncoder().withoutPadding().encodeToString(digest(verifier)))
                    .queryParam("code_challenge_method", "S256").queryParam("prompt", "select_account");
        } else {
            uri.queryParam("response_mode", "form_post");
        }
        return uri.build().encode().toUriString();
    }

    public Identity exchange(String provider, String code, String nonce, String verifier) throws Exception {
        boolean google = "google".equals(provider);
        String clientId = google ? settings.googleClientId() : settings.appleClientId();
        var form = new LinkedMultiValueMap<String, String>();
        form.add("code", code);
        form.add("client_id", clientId);
        form.add("client_secret", google ? settings.googleClientSecret() : appleSecret());
        form.add("redirect_uri", settings.callback(provider));
        form.add("grant_type", "authorization_code");
        if (google) form.add("code_verifier", verifier);
        JsonNode result = http.post().uri(google ? "https://oauth2.googleapis.com/token" : APPLE + "/auth/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(JsonNode.class);
        if (result == null) throw new IllegalArgumentException("Missing token response");
        return verify(provider, result.path("id_token").asText(), clientId, nonce);
    }

    private String appleSecret() throws Exception {
        if (settings.appleClientSecret() != null && !settings.appleClientSecret().isBlank()) return settings.appleClientSecret();
        String pem = Files.readString(Path.of(settings.applePrivateKeyPath())).replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "").replaceAll("\\s", "");
        ECPrivateKey key = (ECPrivateKey) KeyFactory.getInstance("EC")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
        var now = Instant.now();
        return Jwts.builder().header().keyId(settings.appleKeyId()).and()
                .issuer(settings.appleTeamId()).subject(settings.appleClientId())
                .audience().add(APPLE).and().issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(300)))
                .signWith(key, Jwts.SIG.ES256).compact();
    }

    Identity verify(String provider, String token, String clientId, String nonce) {
        Claims claims = Jwts.parser()
                .keyLocator(header -> {
                    if (!"RS256".equals(header.getAlgorithm()) || !(header.get("kid") instanceof String kid) || kid.isBlank()) {
                        throw new IllegalArgumentException("Unexpected signing key");
                    }
                    return signingKey(provider, kid);
                })
                .requireAudience(clientId).require("nonce", nonce).build().parseSignedClaims(token).getPayload();
        String issuer = claims.getIssuer();
        boolean trusted = "google".equals(provider)
                ? GOOGLE.equals(issuer) || "accounts.google.com".equals(issuer) : APPLE.equals(issuer);
        String subject = claims.getSubject();
        if (!trusted || subject == null || subject.isBlank() || claims.getExpiration() == null
                || claims.getIssuedAt() == null || claims.getIssuedAt().toInstant().isAfter(Instant.now().plusSeconds(60))
                || (claims.getAudience().size() > 1 || claims.containsKey("azp")) && !clientId.equals(claims.get("azp"))) {
            throw new IllegalArgumentException("Invalid identity claims");
        }
        boolean verified = "true".equalsIgnoreCase(String.valueOf(claims.get("email_verified")));
        String email = verified ? claims.get("email", String.class) : null;
        return new Identity(provider, HexFormat.of().formatHex(digest(subject)), email, claims.get("name", String.class));
    }

    // Keys are fetched only from the two fixed issuer endpoints, never a URL in a token header.
    private synchronized RSAPublicKey signingKey(String provider, String kid) {
        var now = Instant.now();
        KeyCache cached = keys.get(provider);
        if (cached == null || cached.fetched().plusSeconds(3600).isBefore(now)
                || !cached.byId().containsKey(kid) && cached.fetched().plusSeconds(30).isBefore(now)) {
            String uri = "google".equals(provider) ? "https://www.googleapis.com/oauth2/v3/certs" : APPLE + "/auth/keys";
            String body = http.get().uri(uri).retrieve().body(String.class);
            var byId = new HashMap<String, RSAPublicKey>();
            for (var jwk : Jwks.setParser().build().parse(body).getKeys()) {
                if (jwk instanceof RsaPublicJwk rsa && "sig".equals(rsa.get("use"))
                        && "RS256".equals(rsa.getAlgorithm())) byId.put(rsa.getId(), rsa.toKey());
            }
            cached = new KeyCache(byId, now);
            keys.put(provider, cached);
        }
        var key = cached.byId().get(kid);
        if (key == null) throw new IllegalArgumentException("Unrecognized signing key");
        return key;
    }

    private static byte[] digest(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
