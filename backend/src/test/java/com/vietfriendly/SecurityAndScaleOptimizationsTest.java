package com.vietfriendly;

import com.vietfriendly.config.ProductionConfigValidator;
import com.vietfriendly.controller.GlobalExceptionHandler;
import com.vietfriendly.entity.ModerationReport;
import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserPhoto;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.FaceVerificationLogRepository;
import com.vietfriendly.repository.ModerationReportRepository;
import com.vietfriendly.repository.UserPhotoRepository;
import com.vietfriendly.repository.UserProfileRepository;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.security.ApiRateLimitInterceptor;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.security.FaceVerificationGateFilter;
import com.vietfriendly.security.JwtAuthenticationFilter;
import com.vietfriendly.security.JwtTokenProvider;
import com.vietfriendly.service.BiometricFaceVerifyService;
import com.vietfriendly.service.MediaStorageService;
import com.vietfriendly.service.RateLimitService;
import com.vietfriendly.service.RedisCooldownAndPresenceService;
import com.vietfriendly.service.SystemRuleService;
import com.vietfriendly.service.TranslationService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SecurityAndScaleOptimizationsTest {

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void productionConfigValidatorFailsFastOnInsecureDefaultsAndPassesStrictConfig() {
        var prodEnv = new MockEnvironment().withProperty("dummy", "1");
        prodEnv.setActiveProfiles("prod");

        var weak = new ProductionConfigValidator(
                prodEnv, false,
                "VietFriendly2026DevJwtSecretKeyMustBeAtLeast256BitsLongForHmacSha256!",
                "*", true, true, true);
        assertThatThrownBy(weak::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET")
                .hasMessageContaining("CORS_ALLOWED_ORIGINS")
                .hasMessageContaining("DEMO_ENDPOINTS_ENABLED")
                .hasMessageContaining("OTP_DEV_PREVIEW")
                .hasMessageContaining("STRIPE_ALLOW_UNSIGNED_WEBHOOK");

        var strict = new ProductionConfigValidator(
                prodEnv, true,
                "ProductionOnlyStrongSecretKeyWithMoreThan32BytesEntropy_2026!",
                "https://vietfriendly.vn,https://app.vietfriendly.vn",
                false, false, false);
        strict.validate(); // Should not throw
    }

    @Test
    void jwtTokenVersionRevokesOldTokensImmediately() throws Exception {
        var jwt = new JwtTokenProvider("CustomTestJwtSecretKeyThatIsLongEnoughForHmacSha256_2026!", 3600);
        var users = mock(UserRepository.class);
        var redis = mock(RedisCooldownAndPresenceService.class);

        String v0Token = jwt.generateToken(7L, "alice@demo.com", "USER", 0);
        String v1Token = jwt.generateToken(7L, "alice@demo.com", "USER", 1);

        // User bumped tokenVersion to 1 after password change / logout
        when(redis.getCachedAuthUser(7L))
                .thenReturn(new RedisCooldownAndPresenceService.CachedAuthUser("ACTIVE", "USER", 1, System.currentTimeMillis()));

        var filter = new JwtAuthenticationFilter(jwt, users, redis);

        // Old v0 token is rejected (no authentication set)
        var oldReq = new MockHttpServletRequest("GET", "/api/auth/me");
        oldReq.addHeader("Authorization", "Bearer " + v0Token);
        filter.doFilter(oldReq, new MockHttpServletResponse(), mock(FilterChain.class));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();

        // New v1 token is accepted
        var newReq = new MockHttpServletRequest("GET", "/api/auth/me");
        newReq.addHeader("Authorization", "Bearer " + v1Token);
        filter.doFilter(newReq, new MockHttpServletResponse(), mock(FilterChain.class));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        verify(users, never()).findById(any());
    }

    @Test
    void rateLimitServiceEnforcesWindowAndLoginFailureLockout() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new IllegalStateException("offline"));
        var rl = new RateLimitService(redis);

        assertThat(rl.tryAcquire("translate_user", "9", 2, 60)).isTrue();
        assertThat(rl.tryAcquire("translate_user", "9", 2, 60)).isTrue();
        assertThat(rl.tryAcquire("translate_user", "9", 2, 60)).isFalse();

        // 5 consecutive login failures lock account
        for (int i = 0; i < RateLimitService.MAX_LOGIN_FAILURES; i++) {
            rl.recordLoginFailure("victim@demo.com");
        }
        assertThatThrownBy(() -> rl.assertLoginNotLocked("victim@demo.com"))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("LOGIN_LOCKED");

        rl.clearLoginFailures("victim@demo.com");
        rl.assertLoginNotLocked("victim@demo.com"); // Unlocked
    }

    @Test
    void apiRateLimitInterceptorEnforcesSlidingWindowWithHeaders() throws Exception {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForZSet()).thenThrow(new IllegalStateException("offline"));
        var rl = new RateLimitService(redis);
        var interceptor = new ApiRateLimitInterceptor(rl);

        // Register endpoint allows 10/hr per IP; 11th request returns 429 + Retry-After
        for (int i = 1; i <= 10; i++) {
            var req = new MockHttpServletRequest("POST", "/api/auth/register");
            req.addHeader("X-Forwarded-For", "203.0.113.9");
            var res = new MockHttpServletResponse();
            assertThat(interceptor.preHandle(req, res, new Object())).isTrue();
            assertThat(res.getHeader("X-RateLimit-Limit")).isEqualTo("10");
            assertThat(res.getHeader("X-RateLimit-Remaining")).isEqualTo(String.valueOf(10 - i));
        }

        var blockedReq = new MockHttpServletRequest("POST", "/api/auth/register");
        blockedReq.addHeader("X-Forwarded-For", "203.0.113.9");
        var blockedRes = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(blockedReq, blockedRes, new Object())).isFalse();
        assertThat(blockedRes.getStatus()).isEqualTo(429);
        assertThat(blockedRes.getHeader("Retry-After")).isNotBlank();
        assertThat(blockedRes.getContentAsString()).contains("REGISTER_RATE_LIMITED");

        // OTP endpoint (/api/otp/phone/send) is covered by unified interceptor with 15/10m limit
        var otpReq = new MockHttpServletRequest("POST", "/api/otp/phone/send");
        otpReq.addHeader("X-Forwarded-For", "198.51.100.7");
        var otpRes = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(otpReq, otpRes, new Object())).isTrue();
        assertThat(otpRes.getHeader("X-RateLimit-Limit")).isEqualTo("15");
    }

    @Test
    void globalExceptionHandlerMaps400And404CleanlyWithoutLeakingInternals() {
        var handler = new GlobalExceptionHandler();
        var badReq = handler.handleBadRequest(new IllegalArgumentException("secret internal detail"));
        assertThat(badReq.getStatusCode().value()).isEqualTo(400);
        assertThat(String.valueOf(badReq.getBody().get("message"))).doesNotContain("secret internal");

        var notFound = handler.handleNotFound(new org.springframework.web.servlet.resource.NoResourceFoundException(
                org.springframework.http.HttpMethod.GET, "/uploads/missing.jpg"));
        assertThat(notFound.getStatusCode().value()).isEqualTo(404);

        var generic = handler.handleGenericException(new RuntimeException("jdbc:mysql://secret-pass"));
        assertThat(generic.getStatusCode().value()).isEqualTo(500);
        assertThat(String.valueOf(generic.getBody().get("message"))).doesNotContain("jdbc:mysql");
    }

    @Test
    void faceVerificationGateUsesCachedCreatedAtWithZeroDbQueries() throws Exception {
        var rules = mock(SystemRuleService.class);
        var profiles = mock(UserProfileRepository.class);
        var users = mock(UserRepository.class);
        var redis = mock(RedisCooldownAndPresenceService.class);
        when(rules.isFaceVerificationRequired()).thenReturn(true);
        when(rules.getFaceVerificationGraceHours()).thenReturn(24);
        when(redis.getCachedFaceVerified(42L)).thenReturn(false);
        long oneHourAgoMs = System.currentTimeMillis() - 3_600_000L;
        when(redis.getCachedAuthUser(42L))
                .thenReturn(new RedisCooldownAndPresenceService.CachedAuthUser("ACTIVE", "USER", 0, oneHourAgoMs));

        var filter = new FaceVerificationGateFilter(rules, profiles, users, redis);
        var principal = new AuthUserPrincipal(42L, "u42@demo.com", "USER", 0);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));

        var req = new MockHttpServletRequest("GET", "/api/members/browse");
        var res = new MockHttpServletResponse();
        var chain = mock(FilterChain.class);
        filter.doFilter(req, res, chain);

        assertThat(res.getStatus()).isEqualTo(200);
        verify(chain, times(1)).doFilter(req, res);
        verify(users, never()).findById(any());
        verify(profiles, never()).findById(any());
    }

    @Test
    void biometricVerifyRejectsUndecodableWebpAndEnqueuesReviewOnFailedSelfie(@TempDir Path tempDir) throws Exception {
        var storage = new MediaStorageService(tempDir.toString(), "");
        var profiles = mock(UserProfileRepository.class);
        var photos = mock(UserPhotoRepository.class);
        var logs = mock(FaceVerificationLogRepository.class);
        var reports = mock(ModerationReportRepository.class);
        var redis = mock(RedisCooldownAndPresenceService.class);

        UserProfile up = new UserProfile();
        up.setUserId(5L);
        when(profiles.findById(5L)).thenReturn(Optional.of(up));
        UserPhoto primary = new UserPhoto();
        primary.setUrl("/uploads/photos/missing.jpg");
        when(photos.findByUserIdOrderByPrimaryPhotoDescCreatedAtAsc(5L)).thenReturn(List.of(primary));

        var service = new BiometricFaceVerifyService(storage, profiles, photos, logs, reports, redis, "LOCAL_COMPARE", "", "");

        // 1. Fake/undecodable WebP header must be rejected (no blind 0.88 pass)
        byte[] fakeWebp = new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 0, 0, 0, 0};
        var webpFile = new MockMultipartFile("file", "spoof.webp", "image/webp", fakeWebp);
        assertThatThrownBy(() -> service.verifyUploadedSelfie(5L, webpFile))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("UNSUPPORTED_SELFIE_FORMAT");

        // 2. Pitch-black JPEG fails and enqueues manual moderation review
        BufferedImage dark = new BufferedImage(240, 240, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(dark, "jpg", baos);
        var darkFile = new MockMultipartFile("file", "dark.jpg", "image/jpeg", baos.toByteArray());
        var result = service.verifyUploadedSelfie(5L, darkFile);
        assertThat(result.passed()).isFalse();
        verify(reports, times(1)).save(any(ModerationReport.class));
    }

    @Test
    void mediaStorageGenerates400pxThumbnailAndCleansUpBothOnDelete(@TempDir Path tempDir) throws Exception {
        var storage = new MediaStorageService(tempDir.toString(), "");
        BufferedImage big = new BufferedImage(1200, 900, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = big.createGraphics();
        g.setColor(new Color(200, 140, 110));
        g.fillRect(0, 0, 1200, 900);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(big, "jpg", baos);

        var file = new MockMultipartFile("file", "portrait.jpg", "image/jpeg", baos.toByteArray());
        var stored = storage.storeImage(file, "photos");
        String thumbUrl = MediaStorageService.deriveThumbnailUrl(stored.publicUrl());
        assertThat(thumbUrl).isNotNull();

        Path fullPath = storage.resolveLocalManagedPath(stored.publicUrl());
        Path thumbPath = storage.resolveLocalManagedPath(thumbUrl);
        assertThat(Files.exists(fullPath)).isTrue();
        assertThat(Files.exists(thumbPath)).isTrue();

        BufferedImage thumbImg = ImageIO.read(thumbPath.toFile());
        assertThat(Math.max(thumbImg.getWidth(), thumbImg.getHeight())).isLessThanOrEqualTo(400);

        assertThat(storage.deleteManagedMedia(stored.publicUrl())).isTrue();
        assertThat(Files.exists(fullPath)).isFalse();
        assertThat(Files.exists(thumbPath)).isFalse();
    }

    @Test
    void translationServiceReturnsRedisCachedTranslationBeforeCallingLlm() {
        var redis = mock(RedisCooldownAndPresenceService.class);
        when(redis.getCachedTranslation(any())).thenReturn("嗨，周末喝咖啡吗？");
        var svc = new TranslationService("https://example.invalid", "fake-key", "gemini-2.5-flash", redis);

        var resp = svc.translate("Wanna grab coffee this weekend?", "zh", "中国");
        assertThat(resp.translatedText()).isEqualTo("嗨，周末喝咖啡吗？");
        assertThat(resp.provider()).isEqualTo("redis_cache");
    }
}
