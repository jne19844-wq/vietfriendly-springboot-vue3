package com.vietfriendly.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

@ConfigurationProperties(prefix = "app.social")
public record SocialLoginProperties(
        String baseUrl, String googleClientId, String googleClientSecret,
        String appleClientId, String appleTeamId, String appleKeyId,
        String applePrivateKeyPath, String appleClientSecret) {

    public SocialLoginProperties {
        baseUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
    }

    public boolean enabled(String provider) {
        try {
            URI origin = URI.create(baseUrl);
            String host = origin.getHost();
            if (host == null || origin.getUserInfo() != null || !origin.getRawPath().isEmpty()
                    || origin.getRawQuery() != null || origin.getRawFragment() != null) return false;
            boolean https = "https".equals(origin.getScheme());
            boolean local = Set.of("localhost", "127.0.0.1", "[::1]").contains(host);
            return switch (provider) {
                case "google" -> (https || local && "http".equals(origin.getScheme()))
                        && present(googleClientId) && present(googleClientSecret);
                case "apple" -> https && !local && host.contains(".") && !host.matches("[0-9.]+")
                        && present(appleClientId) && (present(appleClientSecret)
                        || present(appleTeamId) && present(appleKeyId) && present(applePrivateKeyPath)
                        && Files.isRegularFile(Path.of(applePrivateKeyPath)) && Files.isReadable(Path.of(applePrivateKeyPath)));
                default -> false;
            };
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public String callback(String provider) {
        return baseUrl + "/api/auth/social/" + provider + "/callback";
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
