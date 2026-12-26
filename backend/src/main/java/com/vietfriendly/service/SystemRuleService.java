package com.vietfriendly.service;

import com.vietfriendly.entity.SystemConfig;
import com.vietfriendly.repository.SystemConfigRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;

@Service
public class SystemRuleService {

    public static final String KEY_COOLDOWN_SEC = "cooldown_seconds";
    public static final String KEY_MALE_COOLDOWN_SEC = "male_cooldown_seconds";
    public static final String KEY_FEMALE_COOLDOWN_SEC = "female_cooldown_seconds";
    public static final int MAX_COOLDOWN_SECONDS = 3600;
    public static final int MAX_FREE_MESSAGES = 100;
    public static final String KEY_FREE_SAFE_ROUNDS = "free_safe_rounds";
    public static final String KEY_FREE_MALE_MSG_LIMIT = "free_male_message_limit";
    public static final String KEY_FREE_FEMALE_MSG_LIMIT = "free_female_message_limit";
    public static final String KEY_FREE_PHOTO_LIMIT = "free_photo_limit";
    public static final String KEY_VIP_PHOTO_LIMIT = "vip_photo_limit";
    public static final String KEY_CUSTOM_RISK_KEYWORDS = "custom_risk_keywords";
    public static final String KEY_REQUIRE_FACE_VERIFICATION = "require_face_verification";
    public static final String KEY_FACE_VERIFICATION_GRACE_HOURS = "face_verification_grace_hours";
    public static final int MAX_FACE_VERIFICATION_GRACE_HOURS = 720;

    private final SystemConfigRepository configRepository;
    private final int defaultCooldownSec;
    private final int defaultFreeSafeRounds;
    private final int defaultFreePhotoLimit;
    private final int defaultVipPhotoLimit;
    private final boolean defaultRequireFaceVerification;
    private final int defaultFaceVerificationGraceHours;

    public SystemRuleService(
            SystemConfigRepository configRepository,
            int defaultCooldownSec,
            int defaultFreeSafeRounds,
            int freePhotoLimit,
            int vipPhotoLimit) {
        this(configRepository, defaultCooldownSec, defaultFreeSafeRounds, freePhotoLimit, vipPhotoLimit, true, 24);
    }

    @Autowired
    public SystemRuleService(
            SystemConfigRepository configRepository,
            @Value("${app.rules.default-cooldown-seconds:600}") int defaultCooldownSec,
            @Value("${app.rules.default-free-safe-rounds:5}") int defaultFreeSafeRounds,
            @Value("${app.rules.free-photo-limit:3}") int freePhotoLimit,
            @Value("${app.rules.vip-photo-limit:50}") int vipPhotoLimit,
            @Value("${app.rules.require-face-verification:true}") boolean defaultRequireFaceVerification,
            @Value("${app.rules.face-verification-grace-hours:24}") int defaultFaceVerificationGraceHours) {
        this.configRepository = configRepository;
        this.defaultCooldownSec = defaultCooldownSec;
        this.defaultFreeSafeRounds = defaultFreeSafeRounds;
        this.defaultFreePhotoLimit = freePhotoLimit;
        this.defaultVipPhotoLimit = vipPhotoLimit;
        this.defaultRequireFaceVerification = defaultRequireFaceVerification;
        this.defaultFaceVerificationGraceHours = defaultFaceVerificationGraceHours;
    }

    public int getCooldownSeconds() {
        return configRepository.findById(KEY_COOLDOWN_SEC)
                .map(c -> parseIntSafe(c.getConfigValue(), defaultCooldownSec))
                .orElse(defaultCooldownSec);
    }

    // Existing installations have a shared interval until a gender-specific value is saved.
    public int getCooldownSeconds(String gender) {
        String key = "MALE".equalsIgnoreCase(gender) ? KEY_MALE_COOLDOWN_SEC : KEY_FEMALE_COOLDOWN_SEC;
        return configRepository.findById(key)
                .map(c -> parseIntSafe(c.getConfigValue(), -1))
                .filter(n -> n >= 0 && n <= MAX_COOLDOWN_SECONDS)
                .orElseGet(this::getCooldownSeconds);
    }

    public int getFreeSafeRounds() {
        return configRepository.findById(KEY_FREE_SAFE_ROUNDS)
                .map(c -> parseIntSafe(c.getConfigValue(), defaultFreeSafeRounds))
                .orElse(defaultFreeSafeRounds);
    }

    public int getFreeMaleMessageLimit() {
        return configRepository.findById(KEY_FREE_MALE_MSG_LIMIT)
                .map(c -> parseIntSafe(c.getConfigValue(), 1))
                .orElse(1);
    }

    public int getFreeFemaleMessageLimit() {
        return configRepository.findById(KEY_FREE_FEMALE_MSG_LIMIT)
                .map(c -> parseIntSafe(c.getConfigValue(), 0))
                .orElse(0);
    }

    public int getFreeMessageLimit(String gender) {
        return "MALE".equalsIgnoreCase(gender) ? getFreeMaleMessageLimit() : getFreeFemaleMessageLimit();
    }

    public int getFreePhotoLimit() {
        return configRepository.findById(KEY_FREE_PHOTO_LIMIT)
                .map(c -> parseIntSafe(c.getConfigValue(), defaultFreePhotoLimit))
                .orElse(defaultFreePhotoLimit);
    }

    public int getVipPhotoLimit() {
        return configRepository.findById(KEY_VIP_PHOTO_LIMIT)
                .map(c -> parseIntSafe(c.getConfigValue(), defaultVipPhotoLimit))
                .orElse(defaultVipPhotoLimit);
    }

    public boolean isFaceVerificationRequired() {
        return configRepository.findById(KEY_REQUIRE_FACE_VERIFICATION)
                .map(c -> !"false".equalsIgnoreCase(c.getConfigValue().trim()))
                .orElse(defaultRequireFaceVerification);
    }

    public int getFaceVerificationGraceHours() {
        return configRepository.findById(KEY_FACE_VERIFICATION_GRACE_HOURS)
                .map(c -> parseIntSafe(c.getConfigValue(), defaultFaceVerificationGraceHours))
                .filter(n -> n >= 0 && n <= MAX_FACE_VERIFICATION_GRACE_HOURS)
                .orElse(defaultFaceVerificationGraceHours);
    }

    public String getCustomRiskKeywordsRaw() {
        return configRepository.findById(KEY_CUSTOM_RISK_KEYWORDS)
                .map(SystemConfig::getConfigValue)
                .orElse("");
    }

    public List<String> getCustomRiskKeywords() {
        String raw = getCustomRiskKeywordsRaw();
        if (raw == null || raw.isBlank()) return List.of();
        return Arrays.stream(raw.split("[,，\\n\\r]+"))
                .map(String::trim)
                .filter(s -> s.length() >= 2)
                .distinct()
                .toList();
    }

    public void updateRules(Integer cooldownSeconds, Integer freeSafeRounds) {
        updateExtendedRules(cooldownSeconds, null, null, freeSafeRounds, null, null, null, null, null);
    }

    public void updateExtendedRules(
            Integer cooldownSeconds,
            Integer maleCooldownSeconds,
            Integer femaleCooldownSeconds,
            Integer freeSafeRounds,
            Integer freeMaleMessageLimit,
            Integer freeFemaleMessageLimit,
            Integer freePhotoLimit,
            Integer vipPhotoLimit,
            String customRiskKeywords) {
        updateExtendedRules(cooldownSeconds, maleCooldownSeconds, femaleCooldownSeconds, freeSafeRounds,
                freeMaleMessageLimit, freeFemaleMessageLimit, freePhotoLimit, vipPhotoLimit, customRiskKeywords, null);
    }

    public void updateExtendedRules(
            Integer cooldownSeconds,
            Integer maleCooldownSeconds,
            Integer femaleCooldownSeconds,
            Integer freeSafeRounds,
            Integer freeMaleMessageLimit,
            Integer freeFemaleMessageLimit,
            Integer freePhotoLimit,
            Integer vipPhotoLimit,
            String customRiskKeywords,
            Boolean requireFaceVerification) {
        updateExtendedRules(cooldownSeconds, maleCooldownSeconds, femaleCooldownSeconds, freeSafeRounds,
                freeMaleMessageLimit, freeFemaleMessageLimit, freePhotoLimit, vipPhotoLimit, customRiskKeywords,
                requireFaceVerification, null);
    }

    public void updateExtendedRules(
            Integer cooldownSeconds,
            Integer maleCooldownSeconds,
            Integer femaleCooldownSeconds,
            Integer freeSafeRounds,
            Integer freeMaleMessageLimit,
            Integer freeFemaleMessageLimit,
            Integer freePhotoLimit,
            Integer vipPhotoLimit,
            String customRiskKeywords,
            Boolean requireFaceVerification,
            Integer faceVerificationGraceHours) {
        // A legacy client can still update the shared interval for both genders.
        saveNumber(KEY_COOLDOWN_SEC, cooldownSeconds, MAX_COOLDOWN_SECONDS);
        saveNumber(KEY_MALE_COOLDOWN_SEC, maleCooldownSeconds != null ? maleCooldownSeconds : cooldownSeconds, MAX_COOLDOWN_SECONDS);
        saveNumber(KEY_FEMALE_COOLDOWN_SEC, femaleCooldownSeconds != null ? femaleCooldownSeconds : cooldownSeconds, MAX_COOLDOWN_SECONDS);
        if (freeSafeRounds != null && freeSafeRounds >= 0 && freeSafeRounds <= 50) {
            configRepository.save(new SystemConfig(KEY_FREE_SAFE_ROUNDS, String.valueOf(freeSafeRounds)));
        }
        saveNumber(KEY_FREE_MALE_MSG_LIMIT, freeMaleMessageLimit, MAX_FREE_MESSAGES);
        saveNumber(KEY_FREE_FEMALE_MSG_LIMIT, freeFemaleMessageLimit, MAX_FREE_MESSAGES);
        if (freePhotoLimit != null && freePhotoLimit >= 1 && freePhotoLimit <= 20) {
            configRepository.save(new SystemConfig(KEY_FREE_PHOTO_LIMIT, String.valueOf(freePhotoLimit)));
        }
        if (vipPhotoLimit != null && vipPhotoLimit >= 5 && vipPhotoLimit <= 200) {
            configRepository.save(new SystemConfig(KEY_VIP_PHOTO_LIMIT, String.valueOf(vipPhotoLimit)));
        }
        if (customRiskKeywords != null) {
            String trimmed = customRiskKeywords.trim();
            if (trimmed.length() > 250) trimmed = trimmed.substring(0, 250);
            configRepository.save(new SystemConfig(KEY_CUSTOM_RISK_KEYWORDS, trimmed));
        }
        if (requireFaceVerification != null) {
            configRepository.save(new SystemConfig(KEY_REQUIRE_FACE_VERIFICATION, String.valueOf(requireFaceVerification)));
        }
        saveNumber(KEY_FACE_VERIFICATION_GRACE_HOURS, faceVerificationGraceHours, MAX_FACE_VERIFICATION_GRACE_HOURS);
    }

    private void saveNumber(String key, Integer value, int max) {
        if (value != null && value >= 0 && value <= max) {
            configRepository.save(new SystemConfig(key, value.toString()));
        }
    }

    private int parseIntSafe(String val, int fallback) {
        try {
            return Integer.parseInt(val.trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
