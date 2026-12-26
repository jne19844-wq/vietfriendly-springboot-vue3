package com.vietfriendly.service;

import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.dto.MemberCardDto;
import com.vietfriendly.entity.NearbyLocation;
import com.vietfriendly.entity.PrivateNote;
import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.entity.UserPhoto;
import com.vietfriendly.repository.ConversationRepository;
import com.vietfriendly.repository.PrivateNoteRepository;
import com.vietfriendly.repository.UserInteractionRepository;
import com.vietfriendly.repository.UserPhotoRepository;
import com.vietfriendly.service.chat.ChatMessageStore;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class DtoMapperService {

    private final UserPhotoRepository photoRepository;
    private final UserInteractionRepository interactionRepository;
    private final PrivateNoteRepository privateNoteRepository;
    private final ConversationRepository conversationRepository;
    private final ChatMessageStore messageStore;
    private final RedisCooldownAndPresenceService redisService;
    private final SystemRuleService ruleService;

    public DtoMapperService(
            UserPhotoRepository photoRepository,
            UserInteractionRepository interactionRepository,
            PrivateNoteRepository privateNoteRepository,
            ConversationRepository conversationRepository,
            ChatMessageStore messageStore,
            RedisCooldownAndPresenceService redisService,
            SystemRuleService ruleService) {
        this.photoRepository = photoRepository;
        this.interactionRepository = interactionRepository;
        this.privateNoteRepository = privateNoteRepository;
        this.conversationRepository = conversationRepository;
        this.messageStore = messageStore;
        this.redisService = redisService;
        this.ruleService = ruleService;
    }

    public AuthDtos.OwnUserDto toOwnUserDto(User user, UserProfile profile) {
        boolean isVip = user.isActiveVip();
        boolean isBoosted = user.isActiveBoosted();
        long unreadCount = conversationRepository.sumUnreadCountByUserId(user.getId());
        long sentMessageCount = messageStore.countBySenderId(user.getId());
        List<AuthDtos.PhotoDto> photos = photoRepository
                .findByUserIdOrderByPrimaryPhotoDescCreatedAtAsc(user.getId())
                .stream()
                .map(p -> new AuthDtos.PhotoDto(
                        p.getId(), p.getUrl(), normalizeMediaType(p.getMediaType(), p.getUrl()),
                        p.getPosterUrl(), p.isPrimaryPhoto(), p.getModerationStatus()))
                .toList();

        String avatar = resolveAvatar(profile, photos);
        String primaryMediaType = resolvePrimaryMediaType(avatar, photos);

        NearbyLocation nearby = user.activeLocation(System.currentTimeMillis());
        boolean requireFace = ruleService.isFaceVerificationRequired();
        int graceHours = ruleService.getFaceVerificationGraceHours();
        LocalDateTime createdAt = user.getCreatedAt() != null ? user.getCreatedAt() : LocalDateTime.now();
        LocalDateTime faceDeadline = (requireFace && !profile.isFaceVerified() && !"ADMIN".equalsIgnoreCase(user.getRole()))
                ? createdAt.plusHours(graceHours)
                : null;
        Long faceDeadlineMs = faceDeadline != null
                ? faceDeadline.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                : null;
        boolean faceExpired = faceDeadlineMs != null && System.currentTimeMillis() >= faceDeadlineMs;
        return new AuthDtos.OwnUserDto(
                user.getId(),
                user.getEmail(),
                user.getPhoneVn(),
                user.isPhoneVerified(),
                user.getRole(),
                user.getStatus(),
                isVip ? user.getTier() : "FREE",
                isVip,
                user.getVipExpiresAt(),
                isBoosted,
                user.getBoostExpiresAt(),
                user.isStealthOnline() && isVip,
                user.isStealthRegDate() && isVip,
                user.isStealthFootprint() && isVip,
                0, // Legacy account-wide cooldown. The current interval is scoped to a recipient.
                unreadCount,
                sentMessageCount,
                profile.calculateAge(),
                profile.getUsername(),
                profile.getNickname(),
                profile.getGender(),
                profile.getSeeking(),
                profile.getSeekingCity(),
                profile.getIdentityTag(),
                profile.getCity(),
                profile.getDistrict(),
                profile.getHometownCity(),
                profile.getHeightCm(),
                profile.getWeightKg(),
                profile.getEducation(),
                profile.isHasChildren(),
                splitLanguages(profile.getLanguages()),
                profile.getOccupation(),
                profile.getBio(),
                profile.isFaceVerified(),
                requireFace,
                graceHours,
                faceDeadline,
                faceDeadlineMs,
                faceExpired,
                profile.getVoiceIntroUrl(),
                profile.getVoiceIntroText(),
                profile.getVoiceDurationSec(),
                avatar,
                primaryMediaType,
                user.isMessageAlerts(),
                user.isShowUnreadBadge(),
                user.isShowMessagePreview(),
                user.getAppRating(),
                nearby == null ? null : nearby.expiresAt(),
                isVip ? ruleService.getVipPhotoLimit() : ruleService.getFreePhotoLimit(),
                photos
        );
    }

    public List<MemberCardDto> toMemberCards(List<UserProfile> profiles, User viewer) {
        if (profiles.isEmpty()) return List.of();
        List<Long> ids = profiles.stream().map(UserProfile::getUserId).toList();
        Map<Long, List<AuthDtos.PhotoDto>> photos = photoRepository
                .findByUserIdInOrderByPrimaryPhotoDescCreatedAtAscIdAsc(ids).stream()
                .filter(p -> "APPROVED".equalsIgnoreCase(p.getModerationStatus()))
                .collect(Collectors.groupingBy(UserPhoto::getUserId, Collectors.mapping(
                        p -> new AuthDtos.PhotoDto(
                                p.getId(), p.getUrl(), normalizeMediaType(p.getMediaType(), p.getUrl()),
                                p.getPosterUrl(), p.isPrimaryPhoto(), p.getModerationStatus()),
                        Collectors.toList())));
        Set<Long> favorites = new HashSet<>();
        Set<Long> interests = new HashSet<>();
        Map<Long, String> notes = new HashMap<>();
        if (viewer != null) {
            for (var action : interactionRepository.findByActorIdAndTargetIdInAndInteractionTypeIn(
                    viewer.getId(), ids, List.of("FAVORITE", "INTEREST"))) {
                if ("FAVORITE".equals(action.getInteractionType())) favorites.add(action.getTargetId());
                if ("INTEREST".equals(action.getInteractionType())) interests.add(action.getTargetId());
            }
            for (PrivateNote note : privateNoteRepository.findByActorIdAndTargetIdIn(viewer.getId(), ids)) {
                notes.put(note.getTargetId(), note.getNoteText());
            }
        }
        List<User> users = profiles.stream().map(UserProfile::getUser).toList();
        Set<Long> online = redisService.onlineUsers(users);
        Map<Long, LocalDateTime> latestOnlineAt = redisService.latestOnlineAtMap(users);
        long now = System.currentTimeMillis();
        NearbyLocation origin = viewer == null ? null : viewer.activeLocation(now);
        Set<Long> blocked = origin == null ? Set.of() : interactionRepository.blockedBetween(viewer.getId(), ids);
        return profiles.stream().map(profile -> {
            Long id = profile.getUserId();
            NearbyLocation target = profile.getUser().activeLocation(now);
            Integer distanceKm = origin == null || target == null || id.equals(viewer.getId()) || blocked.contains(id)
                    ? null : origin.approximateKmTo(target);
            return toMemberCard(profile, photos.getOrDefault(id, List.of()), online.contains(id),
                    latestOnlineAt.getOrDefault(id, profile.getUser().getLastOnlineAt()),
                    favorites.contains(id), interests.contains(id), notes.getOrDefault(id, ""), distanceKm);
        }).toList();
    }

    public MemberCardDto maskedCard(MemberCardDto card) {
        String nickname = card.nickname();
        String initial = nickname.isEmpty() ? "" : nickname.substring(0, nickname.offsetByCodePoints(0, 1));
        return new MemberCardDto(
                0L, card.isVip(), card.isBoosted(), card.online(), null, null, card.age(), "vip_locked",
                initial + "***", card.gender(), card.seeking(), card.seekingCity(), card.identityTag(), card.city(), card.district(), null,
                null, null, null, false, card.languages(), null, "升级 VIP 查看完整档案",
                card.isFaceVerified(), null, null, 0, null, "IMAGE", List.of(), false, false, "", null, true);
    }

    private MemberCardDto toMemberCard(UserProfile profile, List<AuthDtos.PhotoDto> photos,
            boolean isOnline, LocalDateTime lastOnlineAt, boolean isFav, boolean isInt, String note, Integer distanceKm) {
        User targetUser = profile.getUser();
        boolean isVip = targetUser.isActiveVip();
        boolean isBoosted = targetUser.isActiveBoosted();
        boolean hideOnline = targetUser.isStealthOnline() && isVip;
        boolean hideRegDate = targetUser.isStealthRegDate() && isVip;
        String avatar = resolveAvatar(profile, photos);
        String primaryMediaType = resolvePrimaryMediaType(avatar, photos);

        return new MemberCardDto(
                targetUser.getId(),
                isVip,
                isBoosted,
                isOnline,
                hideOnline ? null : lastOnlineAt,
                hideRegDate ? null : targetUser.getCreatedAt(),
                profile.calculateAge(),
                profile.getUsername(),
                profile.getNickname(),
                profile.getGender(),
                profile.getSeeking(),
                profile.getSeekingCity(),
                profile.getIdentityTag(),
                profile.getCity(),
                profile.getDistrict(),
                profile.getHometownCity(),
                profile.getHeightCm(),
                profile.getWeightKg(),
                profile.getEducation(),
                profile.isHasChildren(),
                splitLanguages(profile.getLanguages()),
                profile.getOccupation(),
                profile.getBio(),
                profile.isFaceVerified(),
                profile.getVoiceIntroUrl(),
                profile.getVoiceIntroText(),
                profile.getVoiceDurationSec(),
                avatar,
                primaryMediaType,
                photos,
                isFav,
                isInt,
                note,
                distanceKm,
                false
        );
    }

    private String resolvePrimaryMediaType(String avatarUrl, List<AuthDtos.PhotoDto> photos) {
        if (!photos.isEmpty()) {
            return normalizeMediaType(photos.get(0).mediaType(), photos.get(0).url());
        }
        return normalizeMediaType(null, avatarUrl);
    }

    private String normalizeMediaType(String mediaType, String url) {
        if ("VIDEO".equalsIgnoreCase(mediaType)) return "VIDEO";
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

    private List<String> splitLanguages(String langs) {
        if (langs == null || langs.isBlank()) return List.of("vi");
        return Arrays.stream(langs.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private String resolveAvatar(UserProfile profile, List<AuthDtos.PhotoDto> photos) {
        if (!photos.isEmpty()) return photos.get(0).url();
        if (profile.getAvatarUrl() != null && !profile.getAvatarUrl().isBlank()) return profile.getAvatarUrl();
        return null;
    }
}
