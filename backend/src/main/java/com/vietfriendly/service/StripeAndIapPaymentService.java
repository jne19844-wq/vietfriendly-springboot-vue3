package com.vietfriendly.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.dto.ProfileAndBillingDtos;
import com.vietfriendly.entity.PaymentTransaction;
import com.vietfriendly.entity.User;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.PaymentTransactionRepository;
import com.vietfriendly.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

/**
 * Production Payment Gateway & Webhook Signature Verifier:
 * 1. Creates real Stripe Hosted Checkout Sessions when STRIPE_SECRET_KEY is configured,
 *    or executes sandbox fulfillment seamlessly in local dev mode.
 * 2. Verifies Stripe-Signature header (t=...,v1=...) via HMAC-SHA256 + constant-time comparison + 300s replay guard.
 * 3. Guarantees idempotent entitlement fulfillment using payment_transactions(external_event_id UNIQUE).
 */
@Service
public class StripeAndIapPaymentService {

    private static final Logger log = LoggerFactory.getLogger(StripeAndIapPaymentService.class);
    private static final long WEBHOOK_TOLERANCE_SECONDS = 300L;

    private final String stripeSecretKey;
    private final String stripeWebhookSecret;
    private final boolean allowUnsignedWebhook;
    private final String successUrl;
    private final String cancelUrl;
    private final BillingAndProfileService billingService;
    private final PaymentTransactionRepository txRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public StripeAndIapPaymentService(
            String stripeSecretKey,
            String stripeWebhookSecret,
            String successUrl,
            String cancelUrl,
            BillingAndProfileService billingService,
            PaymentTransactionRepository txRepository,
            UserRepository userRepository,
            ObjectMapper objectMapper) {
        this(stripeSecretKey, stripeWebhookSecret, false, successUrl, cancelUrl,
                billingService, txRepository, userRepository, objectMapper);
    }

    @Autowired
    public StripeAndIapPaymentService(
            @Value("${app.stripe.secret-key:}") String stripeSecretKey,
            @Value("${app.stripe.webhook-secret:}") String stripeWebhookSecret,
            @Value("${app.stripe.allow-unsigned-webhook:false}") boolean allowUnsignedWebhook,
            @Value("${app.stripe.success-url:http://localhost:5173/profile?payment=success}") String successUrl,
            @Value("${app.stripe.cancel-url:http://localhost:5173/profile?payment=cancel}") String cancelUrl,
            BillingAndProfileService billingService,
            PaymentTransactionRepository txRepository,
            UserRepository userRepository,
            ObjectMapper objectMapper) {
        this.stripeSecretKey = stripeSecretKey;
        this.stripeWebhookSecret = stripeWebhookSecret;
        this.allowUnsignedWebhook = allowUnsignedWebhook;
        this.successUrl = successUrl;
        this.cancelUrl = cancelUrl;
        this.billingService = billingService;
        this.txRepository = txRepository;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(java.time.Duration.ofSeconds(3));
        factory.setReadTimeout(java.time.Duration.ofSeconds(10));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> createStripeCheckoutOrSandbox(Long userId, String planId) {
        PlanSpec spec = resolvePlanSpec(planId);

        // Production Mode: Call Stripe API v1/checkout/sessions if sk_live_ / sk_test_ is configured
        if (stripeSecretKey != null && !stripeSecretKey.isBlank()) {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("mode", spec.recurring ? "subscription" : "payment");
            form.add("success_url", successUrl + "&session_id={CHECKOUT_SESSION_ID}");
            form.add("cancel_url", cancelUrl);
            form.add("client_reference_id", String.valueOf(userId));
            form.add("metadata[userId]", String.valueOf(userId));
            form.add("metadata[planId]", planId);
            form.add("line_items[0][quantity]", "1");
            form.add("line_items[0][price_data][currency]", "usd");
            form.add("line_items[0][price_data][unit_amount]", String.valueOf(spec.cents));
            form.add("line_items[0][price_data][product_data][name]", "VietFriendly " + spec.title);
            if (spec.recurring) {
                form.add("line_items[0][price_data][recurring][interval]", spec.interval);
                form.add("line_items[0][price_data][recurring][interval_count]", String.valueOf(spec.intervalCount));
                if (spec.trialDays > 0) {
                    form.add("subscription_data[trial_period_days]", String.valueOf(spec.trialDays));
                }
            }

            Map<String, Object> stripeResp = restClient.post()
                    .uri("https://api.stripe.com/v1/checkout/sessions")
                    .header("Authorization", "Bearer " + stripeSecretKey)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(Map.class);

            if (stripeResp == null || stripeResp.get("url") == null) {
                throw new BusinessException(HttpStatus.BAD_GATEWAY, "STRIPE_SESSION_FAILED", "创建 Stripe 收银台会话失败");
            }
            return Map.of(
                    "mode", "STRIPE_HOSTED_REDIRECT",
                    "checkoutUrl", String.valueOf(stripeResp.get("url")),
                    "sessionId", String.valueOf(stripeResp.get("id"))
            );
        }

        // Sandbox Fallback Mode (Zero API Key required for local dev/testing)
        AuthDtos.OwnUserDto updatedUser = billingService.checkoutSubscription(
                userId, new ProfileAndBillingDtos.CheckoutRequest(planId, "STRIPE_SANDBOX"));

        PaymentTransaction tx = new PaymentTransaction();
        tx.setExternalEventId("evt_sandbox_" + UUID.randomUUID().toString().replace("-", ""));
        tx.setUserId(userId);
        tx.setPlanId(planId);
        tx.setChannel("STRIPE_SANDBOX");
        tx.setAmountUsd(BigDecimal.valueOf(spec.cents, 2));
        tx.setStatus("SUCCEEDED");
        tx.setRawPayload("{\"sandbox\":true}");
        txRepository.save(tx);

        return Map.of(
                "mode", "SANDBOX_INSTANT",
                "user", updatedUser
        );
    }

    @Transactional
    public Map<String, Object> handleStripeWebhook(String rawPayload, String stripeSignatureHeader) {
        if (stripeWebhookSecret == null || stripeWebhookSecret.isBlank()) {
            if (!allowUnsignedWebhook) {
                throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "WEBHOOK_SECRET_NOT_CONFIGURED",
                        "未配置 STRIPE_WEBHOOK_SECRET，拒绝处理未经签名的 Webhook 请求");
            }
        } else {
            boolean valid = verifyStripeSignature(rawPayload, stripeSignatureHeader, stripeWebhookSecret, WEBHOOK_TOLERANCE_SECONDS);
            if (!valid) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_STRIPE_SIGNATURE",
                        "Stripe-Signature HMAC-SHA256 签名验签失败或时间戳超出防重放窗口");
            }
        }

        try {
            JsonNode event = objectMapper.readTree(rawPayload);
            String eventId = event.path("id").asText("");
            String eventType = event.path("type").asText("");

            if (eventId.isEmpty() || eventType.isEmpty()) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "MALFORMED_EVENT", "无效的 Webhook JSON 负载");
            }

            // Idempotency guard: prevent duplicate VIP extension if Stripe retries webhook
            if (txRepository.existsByExternalEventId(eventId)) {
                return Map.of("received", true, "duplicateIgnored", true, "eventId", eventId);
            }

            JsonNode obj = event.path("data").path("object");
            if ("checkout.session.completed".equals(eventType)) {
                long userId = obj.path("metadata").path("userId").asLong(obj.path("client_reference_id").asLong(0));
                String planId = obj.path("metadata").path("planId").asText("quarterly_4499");
                long amountTotalCents = obj.path("amount_total").asLong(4499);

                if (userId > 0) {
                    billingService.checkoutSubscription(userId, new ProfileAndBillingDtos.CheckoutRequest(planId, "STRIPE_WEBHOOK"));

                    PaymentTransaction tx = new PaymentTransaction();
                    tx.setExternalEventId(eventId);
                    tx.setUserId(userId);
                    tx.setPlanId(planId);
                    tx.setChannel("STRIPE_WEBHOOK");
                    tx.setAmountUsd(BigDecimal.valueOf(amountTotalCents, 2));
                    tx.setStatus("SUCCEEDED");
                    tx.setRawPayload(rawPayload);
                    txRepository.save(tx);
                }
            } else if ("customer.subscription.deleted".equals(eventType)) {
                long userId = obj.path("metadata").path("userId").asLong(0);
                if (userId > 0) {
                    User user = userRepository.findById(userId).orElse(null);
                    if (user != null) {
                        user.setTier("FREE");
                        user.setVipExpiresAt(null);
                        userRepository.save(user);
                    }
                }
            }

            log.info("[StripeWebhook] Processed event {} ({})", eventId, eventType);
            return Map.of("received", true, "eventId", eventId, "type", eventType);
        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "WEBHOOK_PARSE_ERROR", "解析 Stripe Webhook 失败: " + e.getMessage());
        }
    }

    /**
     * Standard Stripe HMAC-SHA256 Webhook Verification (t=timestamp,v1=signature)
     */
    public boolean verifyStripeSignature(String payload, String sigHeader, String secret, long toleranceSeconds) {
        if (payload == null || sigHeader == null || secret == null) return false;
        long timestamp = -1;
        String v1Sig = null;

        for (String part : sigHeader.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length == 2) {
                if ("t".equals(kv[0])) {
                    try { timestamp = Long.parseLong(kv[1]); } catch (NumberFormatException ignored) {}
                } else if ("v1".equals(kv[0])) {
                    v1Sig = kv[1];
                }
            }
        }

        if (timestamp <= 0 || v1Sig == null || v1Sig.isEmpty()) return false;

        long nowSec = System.currentTimeMillis() / 1000L;
        if (toleranceSeconds > 0 && Math.abs(nowSec - timestamp) > toleranceSeconds) {
            return false; // Replay attack window exceeded
        }

        try {
            String signedPayload = timestamp + "." + payload;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8));
            String computedHex = HexFormat.of().formatHex(digest);

            return MessageDigest.isEqual(
                    computedHex.getBytes(StandardCharsets.UTF_8),
                    v1Sig.toLowerCase().getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            return false;
        }
    }

    private PlanSpec resolvePlanSpec(String planId) {
        return switch (planId == null ? "" : planId.toLowerCase()) {
            case "trial_7d" -> new PlanSpec("7-Day Free VIP Trial", 1999, true, "month", 1, 7);
            case "monthly_2495" -> new PlanSpec("1-Month VIP Pass", 2495, true, "month", 1, 0);
            case "quarterly_4499" -> new PlanSpec("3-Month VIP Explorer Pass", 4499, true, "month", 3, 0);
            case "annual_9995" -> new PlanSpec("12-Month VIP Expat Pass", 9995, true, "year", 1, 0);
            case "boost_30m" -> new PlanSpec("30-Minute Top Profile Boost", 499, false, "month", 1, 0);
            default -> throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_PLAN", "不支持的订阅套餐: " + planId);
        };
    }

    private record PlanSpec(String title, long cents, boolean recurring, String interval, int intervalCount, int trialDays) {}
}
