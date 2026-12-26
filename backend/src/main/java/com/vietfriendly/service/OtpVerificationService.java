package com.vietfriendly.service;

import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.UserProfileRepository;
import com.vietfriendly.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Vietnam Decree 147 / ND-CP Real-Name Mobile OTP Verification Service:
 * - Normalizes Vietnam mobile numbers (+84 / 03x / 05x / 07x / 08x / 09x) & international roaming numbers
 * - Stores 6-digit OTP in Redis with 300s TTL, 60s resend rate-limit, and 5-attempt brute-force lockout
 * - Dispatches SMS via configurable HTTP gateway (SpeedSMS Vietnam / Twilio) with optional dev preview
 */
@Service
public class OtpVerificationService {

    private static final Logger log = LoggerFactory.getLogger(OtpVerificationService.class);
    private static final Pattern PHONE_CLEAN_PATTERN = Pattern.compile("^\\+?[1-9]\\d{7,14}$");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final StringRedisTemplate redisTemplate;
    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final DtoMapperService dtoMapper;
    private final int otpTtlSec;
    private final int otpCooldownSec;
    private final boolean devPreviewEnabled;
    private final String smsWebhookUrl;
    private final RestClient restClient;

    // Resilient fallback if local Redis isn't running during IDE debugging
    private final Map<String, OtpEntry> fallbackOtpMap = new ConcurrentHashMap<>();

    public OtpVerificationService(
            StringRedisTemplate redisTemplate,
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            DtoMapperService dtoMapper,
            @Value("${app.otp.ttl-seconds:300}") int otpTtlSec,
            @Value("${app.otp.cooldown-seconds:60}") int otpCooldownSec,
            @Value("${app.otp.dev-preview-enabled:true}") boolean devPreviewEnabled,
            @Value("${app.otp.sms-webhook-url:}") String smsWebhookUrl) {
        this.redisTemplate = redisTemplate;
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.dtoMapper = dtoMapper;
        this.otpTtlSec = otpTtlSec;
        this.otpCooldownSec = otpCooldownSec;
        this.devPreviewEnabled = devPreviewEnabled;
        this.smsWebhookUrl = smsWebhookUrl;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(8));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public String normalizeVietnamOrIntlPhone(String rawPhone) {
        if (rawPhone == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_PHONE", "请输入手机号码");
        }
        String digits = rawPhone.trim().replaceAll("[\\s()-]", "");
        if (digits.startsWith("0") && digits.length() == 10) {
            digits = "+84" + digits.substring(1);
        } else if (digits.startsWith("84") && digits.length() == 11) {
            digits = "+" + digits;
        } else if (!digits.startsWith("+")) {
            digits = "+" + digits;
        }
        if (!PHONE_CLEAN_PATTERN.matcher(digits).matches()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_PHONE_FORMAT",
                    "手机号格式不正确（支持越南本地 09xx/+849xx 或国际 E.164 格式）");
        }
        return digits;
    }

    public Map<String, Object> sendPhoneOtp(Long userId, String rawPhone) {
        String normalizedPhone = normalizeVietnamOrIntlPhone(rawPhone);
        String limitKey = "vf:otp:limit:" + userId;
        String codeKey = "vf:otp:code:" + userId;
        String attemptsKey = "vf:otp:attempts:" + userId;

        if (isRateLimited(limitKey)) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "OTP_RATE_LIMITED",
                    "验证码发送过于频繁，请等待 60 秒后再试");
        }

        String code = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        String valuePayload = normalizedPhone + ":" + code;

        saveOtpToRedisOrFallback(codeKey, limitKey, attemptsKey, valuePayload);

        if (smsWebhookUrl != null && !smsWebhookUrl.isBlank()) {
            try {
                restClient.post()
                        .uri(smsWebhookUrl)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("to", normalizedPhone, "text", "[VietFriendly] Mã xác thực (OTP) của bạn là: " + code))
                        .retrieve()
                        .toBodilessEntity();
            } catch (Exception e) {
                log.warn("SMS gateway dispatch warning: {}", e.getMessage());
            }
        } else {
            log.info("[OTP-SMS] Sent OTP {} to {} for userId={}", code, normalizedPhone, userId);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("phone", normalizedPhone);
        result.put("expiresInSec", otpTtlSec);
        result.put("cooldownSec", otpCooldownSec);
        if (devPreviewEnabled) {
            result.put("devPreviewCode", code);
        }
        return result;
    }

    @Transactional
    public AuthDtos.OwnUserDto verifyPhoneOtp(Long userId, String rawPhone, String submittedCode) {
        String normalizedPhone = normalizeVietnamOrIntlPhone(rawPhone);
        if (submittedCode == null || !submittedCode.trim().matches("^\\d{6}$")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_OTP_CODE", "请输入 6 位数字验证码");
        }

        String codeKey = "vf:otp:code:" + userId;
        String attemptsKey = "vf:otp:attempts:" + userId;

        int attempts = incrementAttempts(attemptsKey);
        if (attempts > 5) {
            clearOtp(codeKey, attemptsKey);
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "OTP_LOCKED", "连续输错超过 5 次，验证码已失效，请重新获取");
        }

        String stored = readOtpValue(codeKey);
        if (stored == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "OTP_EXPIRED", "验证码不存在或已过期（有效期 5 分钟）");
        }

        String expected = normalizedPhone + ":" + submittedCode.trim();
        if (!expected.equals(stored)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "OTP_MISMATCH", "验证码不正确（剩余重试次数：" + (5 - attempts) + "）");
        }

        clearOtp(codeKey, attemptsKey);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
        UserProfile profile = profileRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "用户档案不存在"));

        user.setPhoneVn(normalizedPhone);
        user.setPhoneVerified(true);
        userRepository.save(user);

        return dtoMapper.toOwnUserDto(user, profile);
    }

    private boolean isRateLimited(String limitKey) {
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(limitKey));
        } catch (Exception e) {
            OtpEntry entry = fallbackOtpMap.get(limitKey);
            return entry != null && entry.expiresAt > System.currentTimeMillis();
        }
    }

    private void saveOtpToRedisOrFallback(String codeKey, String limitKey, String attemptsKey, String payload) {
        long now = System.currentTimeMillis();
        fallbackOtpMap.put(codeKey, new OtpEntry(payload, now + otpTtlSec * 1000L));
        fallbackOtpMap.put(limitKey, new OtpEntry("1", now + otpCooldownSec * 1000L));
        fallbackOtpMap.remove(attemptsKey);
        try {
            redisTemplate.opsForValue().set(codeKey, payload, Duration.ofSeconds(otpTtlSec));
            redisTemplate.opsForValue().set(limitKey, "1", Duration.ofSeconds(otpCooldownSec));
            redisTemplate.delete(attemptsKey);
        } catch (Exception ignored) {
        }
    }

    private String readOtpValue(String codeKey) {
        try {
            String val = redisTemplate.opsForValue().get(codeKey);
            if (val != null) return val;
        } catch (Exception ignored) {
        }
        OtpEntry entry = fallbackOtpMap.get(codeKey);
        if (entry != null && entry.expiresAt > System.currentTimeMillis()) {
            return entry.value;
        }
        return null;
    }

    private int incrementAttempts(String attemptsKey) {
        try {
            Long count = redisTemplate.opsForValue().increment(attemptsKey);
            if (count != null) {
                if (count == 1L) redisTemplate.expire(attemptsKey, Duration.ofSeconds(otpTtlSec));
                return count.intValue();
            }
        } catch (Exception ignored) {
        }
        OtpEntry existing = fallbackOtpMap.get(attemptsKey);
        int next = (existing == null || existing.expiresAt < System.currentTimeMillis())
                ? 1 : Integer.parseInt(existing.value) + 1;
        fallbackOtpMap.put(attemptsKey, new OtpEntry(String.valueOf(next), System.currentTimeMillis() + otpTtlSec * 1000L));
        return next;
    }

    private void clearOtp(String codeKey, String attemptsKey) {
        fallbackOtpMap.remove(codeKey);
        fallbackOtpMap.remove(attemptsKey);
        try {
            redisTemplate.delete(codeKey);
            redisTemplate.delete(attemptsKey);
        } catch (Exception ignored) {
        }
    }

    private record OtpEntry(String value, long expiresAt) {}
}
