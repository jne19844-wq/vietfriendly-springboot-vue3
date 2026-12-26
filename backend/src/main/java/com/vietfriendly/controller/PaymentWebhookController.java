package com.vietfriendly.controller;

import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.service.StripeAndIapPaymentService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class PaymentWebhookController {

    private final StripeAndIapPaymentService paymentService;

    public PaymentWebhookController(StripeAndIapPaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/api/billing/create-checkout-session")
    public Map<String, Object> createCheckoutSession(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody Map<String, String> body) {
        return paymentService.createStripeCheckoutOrSandbox(principal.userId(), body.get("planId"));
    }

    @PostMapping("/api/webhooks/stripe")
    public Map<String, Object> stripeWebhook(
            @RequestBody String rawBody,
            @RequestHeader(value = "Stripe-Signature", required = false) String stripeSignature) {
        return paymentService.handleStripeWebhook(rawBody, stripeSignature);
    }
}
