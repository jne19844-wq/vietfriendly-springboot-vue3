package com.vietfriendly.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vietfriendly.config.SocialLoginProperties;
import com.vietfriendly.dto.SocialDtos;
import com.vietfriendly.exception.BusinessException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Jwks;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class SocialProviderClientTest {
    private final ObjectMapper json = new ObjectMapper();
    private final SocialLoginProperties config = new SocialLoginProperties(
            "https://example.org/", "google-id", "google-secret", "apple-id", "", "", "", "apple-secret");
    private static final KeyPair KEY = Jwts.SIG.RS256.keyPair().build();

    private String token(String issuer, String aud, String nonce, int ttl) {
        return Jwts.builder().header().keyId("test-key").and().issuer(issuer)
                .audience().add(aud).and().subject("unique-user").issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(ttl))).claim("nonce", nonce)
                .claim("email_verified", "true").claim("email", "name@example.org")
                .signWith(KEY.getPrivate(), Jwts.SIG.RS256).compact();
    }

    private String publicKeys() throws Exception {
        var key = new HashMap<String, Object>(Jwks.builder().key(KEY.getPublic()).build());
        key.put("kid", "test-key");
        key.put("use", "sig");
        key.put("alg", "RS256");
        return json.writeValueAsString(Map.of("keys", List.of(key)));
    }

    @Test
    void googleValidatesNonceAudienceIssuerExpiryAndSignature() throws Exception {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        String issuer = "https://accounts.google.com";
        String signed = token(issuer, "google-id", "nonce", 120);
        server.expect(requestTo("https://oauth2.googleapis.com/token"))
                .andRespond(withSuccess(json.writeValueAsString(Map.of("id_token", signed)), MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://www.googleapis.com/oauth2/v3/certs"))
                .andRespond(withSuccess(publicKeys(), MediaType.APPLICATION_JSON));
        var client = new SocialProviderClient(config, builder.build());
        var profile = client.exchange("google", "code", "nonce", "verifier");
        assertThat(profile.email()).isEqualTo("name@example.org");
        assertThat(profile.subjectHash()).hasSize(64);
        assertThatThrownBy(() -> client.verify("google", signed, "google-id", "wrong")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> client.verify("google", signed, "other", "nonce")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> client.verify("google", token("not-google","google-id","nonce",120),
                "google-id", "nonce")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> client.verify("google", token(issuer,"google-id","nonce",-10),
                "google-id", "nonce")).isInstanceOf(RuntimeException.class);
        String modified = signed.substring(0, signed.lastIndexOf('.') + 1) + "AAAA";
        assertThatThrownBy(() -> client.verify("google", modified, "google-id", "nonce")).isInstanceOf(RuntimeException.class);
        server.verify();
    }

    @Test
    void appleExchangesAuthorizationCodeAndValidatesIdentity() throws Exception {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        String signed = token("https://appleid.apple.com", "apple-id", "nonce", 120);
        server.expect(requestTo("https://appleid.apple.com/auth/token"))
                .andRespond(withSuccess(json.writeValueAsString(Map.of("id_token", signed)), MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://appleid.apple.com/auth/keys"))
                .andRespond(withSuccess(publicKeys(), MediaType.APPLICATION_JSON));
        var client = new SocialProviderClient(config, builder.build());
        assertThat(client.authorizationUrl("apple", "state", "nonce", "verifier"))
                .contains("response_mode=form_post", "scope=email", "response_type=code").doesNotContain("apple-secret");
        assertThat(client.authorizationUrl("google", "state", "nonce", "verifier"))
                .contains("code_challenge_method=S256", "scope=openid%20email%20profile").doesNotContain("google-secret");
        assertThat(client.exchange("apple", "code", "nonce", "verifier").email()).isEqualTo("name@example.org");
        server.verify();
    }

    @Test
    @SuppressWarnings("unchecked")
    void callbackAndTicketAreSingleUseAndBoundToOriginalBrowser() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        Map<String, String> storage = new HashMap<>();
        doAnswer(a -> storage.put(a.getArgument(0), a.getArgument(1)))
                .when(values).set(anyString(), anyString(), any(Duration.class));
        when(values.getAndDelete(anyString())).thenAnswer(a -> storage.remove((String) a.getArgument(0)));
        var client = spy(new SocialProviderClient(config));
        var identity = new SocialProviderClient.Identity("google", "a".repeat(64), "test@example.org", "Test");
        doReturn(identity).when(client).exchange(eq("google"), eq("valid-code"), anyString(), anyString());
        var accounts = mock(SocialAccountService.class);
        when(accounts.login(identity)).thenReturn(Optional.empty());
        var flow = new SocialLoginFlow(redis, json, config, client, accounts);
        var start = flow.start("google");
        String state = UriComponentsBuilder.fromUriString(start.get("url")).build().getQueryParams().getFirst("state");
        assertThat(flow.callback("apple", state, "valid-code", null)).endsWith("social-error=expired");
        String redirect = flow.callback("google", state, "valid-code", null);
        assertThat(redirect).startsWith("https://example.org/login#social=").doesNotContain("valid-code", start.get("proof"));
        assertThat(flow.callback("google", state, "valid-code", null)).endsWith("social-error=expired");
        String ticket = redirect.split("=")[1];
        var req = new SocialDtos.Exchange(ticket, start.get("proof"));
        assertThatThrownBy(() -> flow.exchange(new SocialDtos.Exchange(ticket, "wrong"))).isInstanceOf(BusinessException.class);
        assertThat(((SocialDtos.Next) flow.exchange(req)).action()).isEqualTo("register");
        assertThatThrownBy(() -> flow.exchange(req)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> flow.start("unsupported")).isInstanceOf(BusinessException.class);
        assertThat(new SocialLoginProperties("http://localhost:5173", "", "", "id", "", "", "", "secret")
                .enabled("apple")).isFalse();
    }
}
