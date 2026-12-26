package com.vietfriendly.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves visitor language (zh / vi / ko / en) from client IP geolocation on first visit.
 * Priority:
 * 1. Explicit CDN geo headers (CF-IPCountry, CloudFront-Viewer-Country, X-Country-Code)
 * 2. IP geolocation API with 1.8s timeout & 30-minute in-memory cache
 * 3. Graceful fallback to HTTP Accept-Language header
 */
@Service
public class GeoIpLanguageService {

    public record LocaleDetectionResult(
            String lang,
            String countryCode,
            String country,
            String ip,
            String source
    ) {}

    private record CachedGeo(String countryCode, String country, String resolvedIp, Instant expiresAt) {}

    private static final Set<String> ZH_COUNTRIES = Set.of("CN", "TW", "HK", "MO", "SG");
    private static final long CACHE_TTL_SECONDS = 1800;

    private final RestClient restClient;
    private final Map<String, CachedGeo> cache = new ConcurrentHashMap<>();

    public GeoIpLanguageService() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1800);
        factory.setReadTimeout(1800);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public LocaleDetectionResult detect(HttpServletRequest request, String ipOverride) {
        String explicitIp = (ipOverride != null && !ipOverride.isBlank()) ? ipOverride.trim() : null;

        // 1. Check edge/CDN country headers if no explicit override IP is passed
        if (explicitIp == null) {
            String headerCountry = firstNonBlankHeader(request,
                    "CF-IPCountry", "CloudFront-Viewer-Country", "X-Country-Code", "X-Geo-Country");
            if (headerCountry != null && headerCountry.length() == 2 && !"XX".equalsIgnoreCase(headerCountry)) {
                String cc = headerCountry.toUpperCase(Locale.ROOT);
                return new LocaleDetectionResult(mapCountryToLang(cc), cc, cc, extractClientIp(request), "cdn_header");
            }
        }

        // 2. Lookup by IP (public IP directly, or outbound IP when running on localhost/LAN)
        String clientIp = explicitIp != null ? explicitIp : extractClientIp(request);
        String cacheKey = isPrivateOrLocalIp(clientIp) ? "__SELF_PUBLIC_IP__" : clientIp;
        CachedGeo geo = lookupWithCache(cacheKey, isPrivateOrLocalIp(clientIp) ? null : clientIp);
        if (geo != null && geo.countryCode() != null && !geo.countryCode().isBlank()) {
            String cc = geo.countryCode().toUpperCase(Locale.ROOT);
            return new LocaleDetectionResult(
                    mapCountryToLang(cc),
                    cc,
                    geo.country() != null ? geo.country() : cc,
                    geo.resolvedIp() != null ? geo.resolvedIp() : clientIp,
                    "ip_geolocation"
            );
        }

        // 3. Offline / timeout fallback: Accept-Language header
        String fallbackLang = mapAcceptLanguage(request != null ? request.getHeader("Accept-Language") : null);
        return new LocaleDetectionResult(fallbackLang, mapLangToDefaultCountryCode(fallbackLang), "", clientIp, "accept_language_fallback");
    }

    public String mapCountryToLang(String countryCode) {
        if (countryCode == null || countryCode.isBlank()) return "en";
        String cc = countryCode.trim().toUpperCase(Locale.ROOT);
        if (ZH_COUNTRIES.contains(cc)) return "zh";
        if ("VN".equals(cc)) return "vi";
        if ("KR".equals(cc)) return "ko";
        return "en";
    }

    public String mapAcceptLanguage(String acceptLanguage) {
        if (acceptLanguage == null || acceptLanguage.isBlank()) return "zh";
        String lower = acceptLanguage.toLowerCase(Locale.ROOT);
        for (String part : lower.split(",")) {
            String tag = part.split(";")[0].trim();
            if (tag.startsWith("vi")) return "vi";
            if (tag.startsWith("ko")) return "ko";
            if (tag.startsWith("zh")) return "zh";
            if (tag.startsWith("en")) return "en";
        }
        return "en";
    }

    public boolean isPrivateOrLocalIp(String ip) {
        if (ip == null || ip.isBlank()) return true;
        String v = ip.trim();
        return v.equals("127.0.0.1")
                || v.equals("::1")
                || v.equals("0:0:0:0:0:0:0:1")
                || v.startsWith("10.")
                || v.startsWith("192.168.")
                || v.startsWith("169.254.")
                || v.matches("^172\\.(1[6-9]|2[0-9]|3[0-1])\\..*");
    }

    @SuppressWarnings("unchecked")
    private CachedGeo lookupWithCache(String cacheKey, String publicIp) {
        Instant now = Instant.now();
        CachedGeo existing = cache.get(cacheKey);
        if (existing != null && existing.expiresAt().isAfter(now)) {
            return existing;
        }
        try {
            String uri = (publicIp == null)
                    ? "http://ip-api.com/json/?fields=status,countryCode,country,query"
                    : "http://ip-api.com/json/" + publicIp + "?fields=status,countryCode,country,query";
            Map<String, Object> resp = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(Map.class);
            if (resp != null && "success".equalsIgnoreCase(String.valueOf(resp.get("status")))) {
                String cc = resp.get("countryCode") != null ? String.valueOf(resp.get("countryCode")) : null;
                String country = resp.get("country") != null ? String.valueOf(resp.get("country")) : null;
                String resolvedIp = resp.get("query") != null ? String.valueOf(resp.get("query")) : publicIp;
                if (cc != null && !cc.isBlank()) {
                    CachedGeo fresh = new CachedGeo(cc, country, resolvedIp, now.plusSeconds(CACHE_TTL_SECONDS));
                    if (cache.size() > 1000) cache.clear();
                    cache.put(cacheKey, fresh);
                    return fresh;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String extractClientIp(HttpServletRequest request) {
        if (request == null) return "127.0.0.1";
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "127.0.0.1";
    }

    private String firstNonBlankHeader(HttpServletRequest request, String... names) {
        if (request == null) return null;
        for (String name : names) {
            String val = request.getHeader(name);
            if (val != null && !val.isBlank()) return val.trim();
        }
        return null;
    }

    private String mapLangToDefaultCountryCode(String lang) {
        return switch (lang) {
            case "vi" -> "VN";
            case "ko" -> "KR";
            case "zh" -> "CN";
            default -> "US";
        };
    }
}
