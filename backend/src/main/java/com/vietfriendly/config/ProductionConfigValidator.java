package com.vietfriendly.config;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Fail-fast guard for production deployments (SPRING_PROFILES_ACTIVE=prod or app.security.strict-prod-checks=true).
 * Prevents accidental launch with insecure development defaults (wildcard CORS, dev JWT secret, demo/OTP preview flags).
 */
@Component
public class ProductionConfigValidator {

    static final String DEV_JWT_PREFIX = "VietFriendly2026Dev";

    private final Environment environment;
    private final boolean strictProdChecks;
    private final String jwtSecret;
    private final String allowedOrigins;
    private final boolean demoEndpointsEnabled;
    private final boolean otpDevPreviewEnabled;
    private final boolean allowUnsignedStripeWebhook;

    public ProductionConfigValidator(
            Environment environment,
            @Value("${app.security.strict-prod-checks:false}") boolean strictProdChecks,
            @Value("${app.jwt.secret:}") String jwtSecret,
            @Value("${app.security.allowed-origins:*}") String allowedOrigins,
            @Value("${app.security.demo-endpoints-enabled:true}") boolean demoEndpointsEnabled,
            @Value("${app.otp.dev-preview-enabled:true}") boolean otpDevPreviewEnabled,
            @Value("${app.stripe.allow-unsigned-webhook:false}") boolean allowUnsignedStripeWebhook) {
        this.environment = environment;
        this.strictProdChecks = strictProdChecks;
        this.jwtSecret = jwtSecret;
        this.allowedOrigins = allowedOrigins;
        this.demoEndpointsEnabled = demoEndpointsEnabled;
        this.otpDevPreviewEnabled = otpDevPreviewEnabled;
        this.allowUnsignedStripeWebhook = allowUnsignedStripeWebhook;
    }

    @PostConstruct
    public void validate() {
        boolean isProd = strictProdChecks || (environment != null
                && Arrays.stream(environment.getActiveProfiles()).anyMatch(p -> "prod".equalsIgnoreCase(p) || "production".equalsIgnoreCase(p)));
        if (!isProd) {
            return;
        }

        List<String> violations = new ArrayList<>();
        if (jwtSecret == null || jwtSecret.isBlank()
                || jwtSecret.startsWith(DEV_JWT_PREFIX)
                || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            violations.add("JWT_SECRET must be a custom secret of at least 32 bytes in production");
        }
        String origins = allowedOrigins == null ? "" : allowedOrigins.trim();
        if (origins.isEmpty() || "*".equals(origins) || origins.contains("*")) {
            violations.add("CORS_ALLOWED_ORIGINS must specify explicit origin(s) without wildcard '*' in production");
        }
        if (demoEndpointsEnabled) {
            violations.add("DEMO_ENDPOINTS_ENABLED must be false in production");
        }
        if (otpDevPreviewEnabled) {
            violations.add("OTP_DEV_PREVIEW must be false in production");
        }
        if (allowUnsignedStripeWebhook) {
            violations.add("STRIPE_ALLOW_UNSIGNED_WEBHOOK must be false in production");
        }

        if (!violations.isEmpty()) {
            throw new IllegalStateException("Production security configuration failed fast:\n - "
                    + String.join("\n - ", violations));
        }
    }
}
