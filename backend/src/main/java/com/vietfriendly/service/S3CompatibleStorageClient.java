package com.vietfriendly.service;

import com.vietfriendly.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * Lightweight, zero-dependency AWS Signature Version 4 (AWS4-HMAC-SHA256) HTTP client
 * compatible with Amazon S3, Cloudflare R2, MinIO, and S3-compatible object stores.
 */
public class S3CompatibleStorageClient {

    private static final Logger log = LoggerFactory.getLogger(S3CompatibleStorageClient.class);
    private static final DateTimeFormatter AMZ_DATE_FMT =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DATE_STAMP_FMT =
            DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    private final URI endpointUri;
    private final String region;
    private final String bucket;
    private final String accessKey;
    private final String secretKey;
    private final String publicCdnBase;
    private final boolean pathStyle;
    private final String keyPrefix;
    private final HttpClient httpClient;

    public S3CompatibleStorageClient(
            String endpoint,
            String region,
            String bucket,
            String accessKey,
            String secretKey,
            String publicCdnBase,
            boolean pathStyle,
            String keyPrefix) {
        if (isBlank(endpoint) || isBlank(bucket) || isBlank(accessKey) || isBlank(secretKey)) {
            throw new IllegalArgumentException(
                    "S3/R2 storage driver requires s3-endpoint, s3-bucket, s3-access-key, and s3-secret-key.");
        }
        String normalizedEndpoint = endpoint.trim().replaceAll("/+$", "");
        this.endpointUri = URI.create(normalizedEndpoint);
        this.region = isBlank(region) ? "auto" : region.trim();
        this.bucket = bucket.trim();
        this.accessKey = accessKey.trim();
        this.secretKey = secretKey.trim();
        this.publicCdnBase = isBlank(publicCdnBase) ? "" : publicCdnBase.trim().replaceAll("/+$", "");
        this.pathStyle = pathStyle;
        this.keyPrefix = normalizePrefix(keyPrefix);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public String putObject(String relativeKey, byte[] body, String contentType, String cacheControl) {
        String objectKey = qualifyKey(relativeKey);
        URI requestUri = buildObjectUri(objectKey);
        Instant now = Instant.now();

        Map<String, String> signedHeaders = new TreeMap<>();
        signedHeaders.put("host", formatHostHeader(requestUri));
        String payloadHash = sha256Hex(body);
        signedHeaders.put("x-amz-content-sha256", payloadHash);
        signedHeaders.put("x-amz-date", AMZ_DATE_FMT.format(now));
        if (!isBlank(contentType)) {
            signedHeaders.put("content-type", contentType);
        }
        if (!isBlank(cacheControl)) {
            signedHeaders.put("cache-control", cacheControl);
        }

        String authorization = buildAuthorizationHeader("PUT", requestUri.getRawPath(), signedHeaders, payloadHash, now);

        HttpRequest.Builder builder = HttpRequest.newBuilder(requestUri)
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", authorization)
                .header("x-amz-date", signedHeaders.get("x-amz-date"))
                .header("x-amz-content-sha256", payloadHash)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(body));
        if (!isBlank(contentType)) {
            builder.header("Content-Type", contentType);
        }
        if (!isBlank(cacheControl)) {
            builder.header("Cache-Control", cacheControl);
        }

        try {
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.error("S3/R2 PUT failed [status={}] key={} body={}", response.statusCode(), objectKey, response.body());
                throw new BusinessException(HttpStatus.BAD_GATEWAY, "CLOUD_STORAGE_UPLOAD_FAILED",
                        "云端对象存储上传失败 (HTTP " + response.statusCode() + ")");
            }
            return buildPublicUrl(objectKey);
        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            log.error("S3/R2 PUT exception key={}: {}", objectKey, e.getMessage());
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "CLOUD_STORAGE_UPLOAD_FAILED",
                    "云端对象存储连接失败: " + e.getMessage());
        }
    }

    public boolean deleteObjectByUrl(String url) {
        String objectKey = resolveManagedObjectKey(url);
        if (objectKey == null) {
            return false;
        }
        return deleteObject(objectKey);
    }

    public boolean deleteObject(String objectKey) {
        URI requestUri = buildObjectUri(objectKey);
        Instant now = Instant.now();
        String emptyHash = sha256Hex(new byte[0]);

        Map<String, String> signedHeaders = new TreeMap<>();
        signedHeaders.put("host", formatHostHeader(requestUri));
        signedHeaders.put("x-amz-content-sha256", emptyHash);
        signedHeaders.put("x-amz-date", AMZ_DATE_FMT.format(now));

        String authorization = buildAuthorizationHeader("DELETE", requestUri.getRawPath(), signedHeaders, emptyHash, now);

        HttpRequest request = HttpRequest.newBuilder(requestUri)
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", authorization)
                .header("x-amz-date", signedHeaders.get("x-amz-date"))
                .header("x-amz-content-sha256", emptyHash)
                .DELETE()
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();
            if ((code >= 200 && code < 300) || code == 404) {
                return true;
            }
            log.warn("S3/R2 DELETE unexpected status [{}] key={}", code, objectKey);
            return false;
        } catch (Exception e) {
            log.warn("S3/R2 DELETE failed for key={}: {}", objectKey, e.getMessage());
            return false;
        }
    }

    public String buildPublicUrl(String objectKey) {
        String encodedKey = encodeObjectKey(objectKey);
        if (!publicCdnBase.isEmpty()) {
            return publicCdnBase + "/" + encodedKey;
        }
        return buildObjectUri(objectKey).toString();
    }

    public String resolveManagedObjectKey(String url) {
        if (isBlank(url)) {
            return null;
        }
        String trimmed = url.trim();
        if (!publicCdnBase.isEmpty() && trimmed.startsWith(publicCdnBase + "/")) {
            return stripQuery(trimmed.substring(publicCdnBase.length() + 1));
        }
        String pathStylePrefix = endpointUri.toString().replaceAll("/+$", "") + "/" + bucket + "/";
        if (trimmed.startsWith(pathStylePrefix)) {
            return stripQuery(trimmed.substring(pathStylePrefix.length()));
        }
        String vhostPrefix = endpointUri.getScheme() + "://" + bucket + "." + formatHostHeader(endpointUri) + "/";
        if (trimmed.startsWith(vhostPrefix)) {
            return stripQuery(trimmed.substring(vhostPrefix.length()));
        }
        return null;
    }

    URI buildObjectUri(String objectKey) {
        String encodedKey = encodeObjectKey(objectKey);
        if (pathStyle) {
            String base = endpointUri.toString().replaceAll("/+$", "");
            return URI.create(base + "/" + encodeSegment(bucket) + "/" + encodedKey);
        }
        String host = bucket + "." + endpointUri.getHost();
        String portPart = endpointUri.getPort() > 0 ? (":" + endpointUri.getPort()) : "";
        return URI.create(endpointUri.getScheme() + "://" + host + portPart + "/" + encodedKey);
    }

    String buildAuthorizationHeader(
            String method,
            String canonicalUri,
            Map<String, String> signedHeaders,
            String payloadHash,
            Instant timestamp) {
        String amzDate = AMZ_DATE_FMT.format(timestamp);
        String dateStamp = DATE_STAMP_FMT.format(timestamp);

        StringBuilder canonicalHeaders = new StringBuilder();
        StringBuilder signedHeaderNames = new StringBuilder();
        for (Map.Entry<String, String> entry : signedHeaders.entrySet()) {
            String lowerKey = entry.getKey().toLowerCase();
            canonicalHeaders.append(lowerKey).append(':').append(entry.getValue().trim()).append('\n');
            if (signedHeaderNames.length() > 0) {
                signedHeaderNames.append(';');
            }
            signedHeaderNames.append(lowerKey);
        }

        String normalizedUri = isBlank(canonicalUri) ? "/" : canonicalUri;
        String canonicalRequest = method + "\n"
                + normalizedUri + "\n"
                + "\n"
                + canonicalHeaders + "\n"
                + signedHeaderNames + "\n"
                + payloadHash;

        String credentialScope = dateStamp + "/" + region + "/s3/aws4_request";
        String stringToSign = "AWS4-HMAC-SHA256\n"
                + amzDate + "\n"
                + credentialScope + "\n"
                + sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));

        byte[] signingKey = deriveSigningKey(secretKey, dateStamp, region, "s3");
        String signature = HexFormat.of().formatHex(hmacSha256(signingKey, stringToSign));

        return "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + credentialScope
                + ", SignedHeaders=" + signedHeaderNames
                + ", Signature=" + signature;
    }

    private String qualifyKey(String relativeKey) {
        String clean = relativeKey.replaceAll("^/+", "");
        return keyPrefix.isEmpty() ? clean : (keyPrefix + "/" + clean);
    }

    private static String normalizePrefix(String prefix) {
        if (isBlank(prefix)) return "";
        return prefix.trim().replaceAll("^/+", "").replaceAll("/+$", "");
    }

    private static String formatHostHeader(URI uri) {
        int port = uri.getPort();
        boolean defaultPort = port <= 0
                || ("http".equalsIgnoreCase(uri.getScheme()) && port == 80)
                || ("https".equalsIgnoreCase(uri.getScheme()) && port == 443);
        return defaultPort ? uri.getHost() : (uri.getHost() + ":" + port);
    }

    private static String stripQuery(String key) {
        int q = key.indexOf('?');
        return q >= 0 ? key.substring(0, q) : key;
    }

    private static String encodeObjectKey(String key) {
        String[] parts = key.split("/");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append('/');
            sb.append(encodeSegment(parts[i]));
        }
        return sb.toString();
    }

    private static String encodeSegment(String segment) {
        StringBuilder out = new StringBuilder();
        byte[] bytes = segment.getBytes(StandardCharsets.UTF_8);
        for (byte b : bytes) {
            int c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~') {
                out.append((char) c);
            } else {
                out.append(String.format("%%%02X", c));
            }
        }
        return out.toString();
    }

    private static byte[] deriveSigningKey(String secret, String dateStamp, String region, String service) {
        byte[] kDate = hmacSha256(("AWS4" + secret).getBytes(StandardCharsets.UTF_8), dateStamp);
        byte[] kRegion = hmacSha256(kDate, region);
        byte[] kService = hmacSha256(kRegion, service);
        return hmacSha256(kService, "aws4_request");
    }

    private static byte[] hmacSha256(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 computation failed", e);
        }
    }

    private static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 computation failed", e);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
