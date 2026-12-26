package com.vietfriendly;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vietfriendly.controller.ChatController;
import com.vietfriendly.controller.ProfileAndBillingController;
import com.vietfriendly.dto.ProfileAndBillingDtos;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.PaymentTransactionRepository;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.service.BillingAndProfileService;
import com.vietfriendly.service.ChatService;
import com.vietfriendly.service.MediaStorageService;
import com.vietfriendly.service.StripeAndIapPaymentService;
import com.vietfriendly.service.TranslationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.mock.web.MockMultipartFile;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class StripeWebhookSignatureTest {

    @Test
    void shouldVerifyValidHmacSha256SignatureAndRejectTamperedPayload() throws Exception {
        StripeAndIapPaymentService service = new StripeAndIapPaymentService(
                "", "whsec_test_secret_2026", "http://localhost/ok", "http://localhost/cancel",
                Mockito.mock(BillingAndProfileService.class),
                Mockito.mock(PaymentTransactionRepository.class),
                Mockito.mock(UserRepository.class),
                new ObjectMapper()
        );

        String secret = "whsec_test_secret_2026";
        String payload = "{\"id\":\"evt_123\",\"type\":\"checkout.session.completed\"}";
        long ts = System.currentTimeMillis() / 1000L;

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sigHex = HexFormat.of().formatHex(mac.doFinal((ts + "." + payload).getBytes(StandardCharsets.UTF_8)));
        String header = "t=" + ts + ",v1=" + sigHex;

        assertTrue(service.verifyStripeSignature(payload, header, secret, 300));
        assertFalse(service.verifyStripeSignature(payload + " ", header, secret, 300));
        assertFalse(service.verifyStripeSignature(payload, "t=" + (ts - 900) + ",v1=" + sigHex, secret, 300));
    }

    @Test
    void shouldRejectUnsignedWebhookWhenSecretMissingAndUnsignedNotAllowed() {
        StripeAndIapPaymentService service = new StripeAndIapPaymentService(
                "", "", false, "http://localhost/ok", "http://localhost/cancel",
                Mockito.mock(BillingAndProfileService.class),
                Mockito.mock(PaymentTransactionRepository.class),
                Mockito.mock(UserRepository.class),
                new ObjectMapper()
        );

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.handleStripeWebhook("{\"id\":\"evt_fake\",\"type\":\"checkout.session.completed\"}", null));
        assertEquals("WEBHOOK_SECRET_NOT_CONFIGURED", ex.getCode());
    }

    @Test
    void shouldBlockDemoEndpointsWhenDisabledAndRejectSpoofedAudioMagicBytes(@TempDir Path tempDir) {
        var principal = new AuthUserPrincipal(1L, "u@demo.com", "USER");
        var billingCtrl = new ProfileAndBillingController(Mockito.mock(BillingAndProfileService.class), false);
        var chatCtrl = new ChatController(
                Mockito.mock(ChatService.class),
                Mockito.mock(TranslationService.class),
                Mockito.mock(com.vietfriendly.repository.UserProfileRepository.class),
                false);

        assertEquals("DEMO_ENDPOINT_DISABLED", assertThrows(BusinessException.class,
                () -> billingCtrl.checkout(principal, new ProfileAndBillingDtos.CheckoutRequest("quarterly_4499", "STRIPE_WEB"))).getCode());
        assertEquals("DEMO_ENDPOINT_DISABLED", assertThrows(BusinessException.class,
                () -> billingCtrl.verifyFace(principal, null)).getCode());
        assertEquals("DEMO_ENDPOINT_DISABLED", assertThrows(BusinessException.class,
                () -> chatCtrl.resetCooldown(principal, 2L)).getCode());

        var storage = new MediaStorageService(tempDir.toString(), "");
        var spoofedAudio = new MockMultipartFile(
                "file", "evil.webm", "audio/webm", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
        assertEquals("INVALID_AUDIO_SIGNATURE", assertThrows(BusinessException.class,
                () -> storage.storeVoiceAudio(spoofedAudio, 10)).getCode());
    }
}
