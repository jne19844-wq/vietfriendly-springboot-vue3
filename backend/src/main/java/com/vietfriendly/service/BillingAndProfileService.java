package com.vietfriendly.service;

import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.dto.ProfileAndBillingDtos;
import com.vietfriendly.entity.NearbyLocation;
import com.vietfriendly.entity.Subscription;
import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserPhoto;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.SubscriptionRepository;
import com.vietfriendly.repository.UserPhotoRepository;
import com.vietfriendly.repository.UserProfileRepository;
import com.vietfriendly.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class BillingAndProfileService {

    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final UserPhotoRepository photoRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final VietnamRiskEngineService riskEngine;
    private final SystemRuleService ruleService;
    private final RedisCooldownAndPresenceService redisService;
    private final DtoMapperService dtoMapper;
    private final MediaStorageService mediaStorageService;

    public BillingAndProfileService(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            UserPhotoRepository photoRepository,
            SubscriptionRepository subscriptionRepository,
            VietnamRiskEngineService riskEngine,
            SystemRuleService ruleService,
            RedisCooldownAndPresenceService redisService,
            DtoMapperService dtoMapper,
            MediaStorageService mediaStorageService) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.photoRepository = photoRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.riskEngine = riskEngine;
        this.ruleService = ruleService;
        this.redisService = redisService;
        this.dtoMapper = dtoMapper;
        this.mediaStorageService = mediaStorageService;
    }

    @Transactional
    public AuthDtos.OwnUserDto updateSettings(Long userId, ProfileAndBillingDtos.SettingsRequest request) {
        User user = getUser(userId);
        if (request.messageAlerts() != null) user.setMessageAlerts(request.messageAlerts());
        if (request.showUnreadBadge() != null) user.setShowUnreadBadge(request.showUnreadBadge());
        if (request.showMessagePreview() != null) user.setShowMessagePreview(request.showMessagePreview());
        if (request.appRating() != null) user.setAppRating(request.appRating());
        return dtoMapper.toOwnUserDto(user, getProfile(userId));
    }

    @Transactional
    public AuthDtos.OwnUserDto updateNearby(Long userId, ProfileAndBillingDtos.NearbyRequest request) {
        User user = getUser(userId);
        user.setNearby(request == null ? null : new NearbyLocation(
                request.latitudeCell(), request.longitudeCell(), System.currentTimeMillis()));
        return dtoMapper.toOwnUserDto(user, getProfile(userId));
    }

    @Scheduled(fixedDelay = 900000)
    public void clearExpiredLocations() {
        userRepository.clearExpiredLocations(System.currentTimeMillis());
    }

    @Transactional
    public AuthDtos.OwnUserDto updateProfile(Long userId, ProfileAndBillingDtos.UpdateProfileRequest req) {
        User user = getUser(userId);
        UserProfile profile = getProfile(userId);

        if (req.nickname() != null && !req.nickname().isBlank()) profile.setNickname(req.nickname().trim());
        if (req.city() != null && !req.city().isBlank()) profile.setCity(req.city().trim());
        if (req.district() != null) profile.setDistrict(req.district().trim());
        if (req.hometownCity() != null) profile.setHometownCity(req.hometownCity().trim());
        if (req.seeking() != null && !req.seeking().isBlank()) profile.setSeeking(req.seeking().trim().toUpperCase());
        if (req.seekingCity() != null && !req.seekingCity().isBlank()) profile.setSeekingCity(req.seekingCity().trim());
        if (req.identityTag() != null && !req.identityTag().isBlank()) profile.setIdentityTag(req.identityTag().toUpperCase());
        if (req.heightCm() != null) profile.setHeightCm(req.heightCm());
        if (req.weightKg() != null) profile.setWeightKg(req.weightKg());
        if (req.education() != null) profile.setEducation(req.education().trim());
        if (req.hasChildren() != null) profile.setHasChildren(req.hasChildren());
        if (req.languages() != null && !req.languages().isEmpty()) {
            profile.setLanguages(String.join(",", req.languages()));
        }
        if (req.occupation() != null) profile.setOccupation(req.occupation().trim());
        if (req.bio() != null) {
            profile.setBio(riskEngine.validateAndSanitizeBio(req.bio()));
        }
        if (req.voiceIntroText() != null) {
            profile.setVoiceIntroText(req.voiceIntroText().trim());
            profile.setVoiceDurationSec(req.voiceDurationSec() != null ? req.voiceDurationSec() : (req.voiceIntroText().isBlank() ? 0 : 12));
        }

        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        return dtoMapper.toOwnUserDto(user, profile);
    }

    @Transactional
    public AuthDtos.OwnUserDto addPhoto(Long userId, ProfileAndBillingDtos.AddPhotoRequest req) {
        User user = getUser(userId);
        UserProfile profile = getProfile(userId);
        boolean isVip = user.isActiveVip();
        int maxPhotos = isVip ? ruleService.getVipPhotoLimit() : ruleService.getFreePhotoLimit();

        long currentCount = photoRepository.countByUserId(userId);
        if (currentCount >= maxPhotos) {
            throw new BusinessException(
                    HttpStatus.PAYMENT_REQUIRED,
                    "PHOTO_LIMIT_REACHED",
                    "相册已达到 " + maxPhotos + " 项上限，请先移除不需要的照片或视频。");
        }

        if (req.makePrimary() || currentCount == 0) {
            List<UserPhoto> existing = photoRepository.findByUserIdOrderByPrimaryPhotoDescCreatedAtAsc(userId);
            for (UserPhoto p : existing) {
                p.setPrimaryPhoto(false);
                photoRepository.save(p);
            }
            profile.setAvatarUrl(req.url().trim());
            // PRD FR-2.3: Changing primary photo freezes Blue Tick until re-verified
            if (profile.isFaceVerified()) {
                profile.setFaceVerified(false);
                redisService.evictFaceVerified(userId);
            }
            profileRepository.save(profile);
        }

        String cleanUrl = req.url().trim();
        String mediaType = resolveMediaType(req.mediaType(), cleanUrl);
        UserPhoto photo = new UserPhoto();
        photo.setUserId(userId);
        photo.setUrl(cleanUrl);
        photo.setMediaType(mediaType);
        if (req.posterUrl() != null && !req.posterUrl().isBlank()) {
            photo.setPosterUrl(req.posterUrl().trim());
        }
        photo.setPrimaryPhoto(req.makePrimary() || currentCount == 0);
        photo.setModerationStatus("APPROVED");
        photoRepository.save(photo);

        return dtoMapper.toOwnUserDto(user, profile);
    }

    private String resolveMediaType(String explicit, String url) {
        if (explicit != null && !explicit.isBlank()) {
            return "VIDEO".equalsIgnoreCase(explicit.trim()) ? "VIDEO" : "IMAGE";
        }
        if (url != null) {
            String lower = url.toLowerCase();
            int q = lower.indexOf('?');
            if (q >= 0) lower = lower.substring(0, q);
            if (lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mov") || lower.endsWith(".m4v")) {
                return "VIDEO";
            }
        }
        return "IMAGE";
    }

    @Transactional
    public AuthDtos.OwnUserDto setPrimaryPhoto(Long userId, Long photoId) {
        User user = getUser(userId);
        UserProfile profile = getProfile(userId);
        List<UserPhoto> photos = photoRepository.findByUserIdOrderByPrimaryPhotoDescCreatedAtAsc(userId);
        UserPhoto target = photos.stream()
                .filter(p -> p.getId().equals(photoId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "PHOTO_NOT_FOUND", "照片不存在或无权操作"));

        if (!target.isPrimaryPhoto()) {
            for (UserPhoto p : photos) {
                p.setPrimaryPhoto(p.getId().equals(photoId));
                photoRepository.save(p);
            }
            profile.setAvatarUrl(target.getUrl());
            if (profile.isFaceVerified()) {
                profile.setFaceVerified(false);
                redisService.evictFaceVerified(userId);
            }
            profile.setUpdatedAt(LocalDateTime.now());
            profileRepository.save(profile);
        }
        return dtoMapper.toOwnUserDto(user, profile);
    }

    @Transactional
    public AuthDtos.OwnUserDto deletePhoto(Long userId, Long photoId) {
        User user = getUser(userId);
        UserProfile profile = getProfile(userId);
        List<UserPhoto> photos = photoRepository.findByUserIdOrderByPrimaryPhotoDescCreatedAtAsc(userId);
        UserPhoto target = photos.stream()
                .filter(p -> p.getId().equals(photoId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "PHOTO_NOT_FOUND", "照片不存在或无权操作"));

        if (photos.size() <= 1) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "LAST_PHOTO_REQUIRED", "至少需保留 1 张个人主照片");
        }

        boolean wasPrimary = target.isPrimaryPhoto();
        String removedUrl = target.getUrl();
        photoRepository.delete(target);
        mediaStorageService.deleteLocalMediaIfManaged(removedUrl);

        if (wasPrimary) {
            UserPhoto replacement = photos.stream()
                    .filter(p -> !p.getId().equals(photoId))
                    .findFirst()
                    .orElse(null);
            if (replacement != null) {
                replacement.setPrimaryPhoto(true);
                photoRepository.save(replacement);
                profile.setAvatarUrl(replacement.getUrl());
                if (profile.isFaceVerified()) {
                    profile.setFaceVerified(false);
                    redisService.evictFaceVerified(userId);
                }
                profile.setUpdatedAt(LocalDateTime.now());
                profileRepository.save(profile);
            }
        }
        return dtoMapper.toOwnUserDto(user, profile);
    }

    @Transactional
    public ProfileAndBillingDtos.FaceVerifyResponse verifyFaceLiveness(Long userId, ProfileAndBillingDtos.FaceVerifyRequest req) {
        UserProfile profile = getProfile(userId);
        if (photoRepository.countByUserId(userId) == 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "NO_PHOTO", "请先上传至少一张本人清晰露脸主图后再进行活体核验。");
        }

        boolean simulateFail = req != null && "FAIL_DEMO".equalsIgnoreCase(req.selfieMode());
        double liveness = simulateFail ? 0.48 : 0.986;
        double similarity = simulateFail ? 0.52 : 0.951;
        boolean passed = liveness >= 0.85 && similarity >= 0.85;

        if (passed) {
            profile.setFaceVerified(true);
            profile.setUpdatedAt(LocalDateTime.now());
            profileRepository.save(profile);
            redisService.evictFaceVerified(userId);
        }

        return new ProfileAndBillingDtos.FaceVerifyResponse(
                passed,
                liveness,
                similarity,
                passed ? "活体检测与主图人脸特征比对通过！已点亮真人蓝标（Blue Tick）。" : "人脸相似度未达标，请在光线充足环境下正对镜头重试。"
        );
    }

    @Transactional
    public AuthDtos.OwnUserDto updateStealthSettings(Long userId, ProfileAndBillingDtos.StealthUpdateRequest req) {
        User user = getUser(userId);
        if (!user.isActiveVip()) {
            throw new BusinessException(HttpStatus.PAYMENT_REQUIRED, "VIP_REQUIRED", "隐身模式与无痕访问属于 VIP 会员专属隐私特权。");
        }
        user.setStealthOnline(req.stealthOnline());
        user.setStealthRegDate(req.stealthRegDate());
        user.setStealthFootprint(req.stealthFootprint());
        userRepository.save(user);
        return dtoMapper.toOwnUserDto(user, getProfile(userId));
    }

    @Transactional
    public AuthDtos.OwnUserDto checkoutSubscription(Long userId, ProfileAndBillingDtos.CheckoutRequest req) {
        User user = getUser(userId);
        UserProfile profile = getProfile(userId);

        String planId = req.planId().toLowerCase();
        String channel = req.channel() != null ? req.channel().toUpperCase() : "STRIPE_WEB";

        if ("boost_30m".equals(planId)) {
            user.setBoostExpiresAt(LocalDateTime.now().plusMinutes(30));
            userRepository.save(user);
            return dtoMapper.toOwnUserDto(user, profile);
        }

        int days;
        BigDecimal price;
        String tier = "VIP";

        switch (planId) {
            case "trial_7d" -> {
                days = 7;
                price = BigDecimal.ZERO;
                tier = "TRIAL";
            }
            case "monthly_2495" -> {
                days = 30;
                price = new BigDecimal("24.95");
            }
            case "quarterly_4499" -> {
                days = 90;
                price = new BigDecimal("44.99"); // Day-1 CAC Cashflow Positive Hero Plan!
            }
            case "annual_9995" -> {
                days = 365;
                price = new BigDecimal("99.95");
            }
            default -> throw new BusinessException(HttpStatus.BAD_REQUEST, "UNKNOWN_PLAN", "未知的订阅套餐: " + planId);
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime baseStart = (user.getVipExpiresAt() != null && user.getVipExpiresAt().isAfter(now))
                ? user.getVipExpiresAt() : now;
        LocalDateTime endsAt = baseStart.plusDays(days);

        user.setTier(tier);
        user.setVipExpiresAt(endsAt);
        userRepository.save(user);

        Subscription sub = new Subscription();
        sub.setUserId(userId);
        sub.setPlanId(planId);
        sub.setChannel(channel);
        sub.setAmountUsd(price);
        sub.setStatus("TRIAL".equals(tier) ? "TRIALING" : "ACTIVE");
        sub.setStartsAt(now);
        sub.setEndsAt(endsAt);
        subscriptionRepository.save(sub);

        // Immediately clear Redis 10-minute cooldown upon upgrading!
        redisService.clearCooldown(userId);
        redisService.incrementMetric("paywall_conversions");

        return dtoMapper.toOwnUserDto(user, profile);
    }

    @Transactional
    public AuthDtos.OwnUserDto downgradeToFreeForDemo(Long userId) {
        User user = getUser(userId);
        user.setTier("FREE");
        user.setVipExpiresAt(null);
        user.setStealthOnline(false);
        user.setStealthRegDate(false);
        user.setStealthFootprint(false);
        userRepository.save(user);
        return dtoMapper.toOwnUserDto(user, getProfile(userId));
    }

    private User getUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户不存在"));
    }

    private UserProfile getProfile(Long userId) {
        return profileRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "用户档案不存在"));
    }
}
