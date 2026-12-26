package com.vietfriendly.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

public class AuthDtos {
    public record LoginRequest(
        @NotBlank @Email String email,
        @NotBlank String password
    ) {}

    public record PasswordChangeRequest(
        @NotBlank String currentPassword,
        @NotBlank @Size(min = 6, max = 64) String newPassword
    ) {}

    public record RegisterRequest(
        @NotBlank @Email String email,
        @NotBlank @Size(min = 6, max = 64) String password,
        @NotBlank @Size(min = 3, max = 32) String username,
        @NotBlank @Size(min = 2, max = 32) String nickname,
        @NotBlank String birthDate,
        @NotBlank String gender,
        String seeking,
        String seekingCity,
        String identityTag,
        String city,
        @Size(max = 64) String hometownCity,
        @Size(max = 1000) String bio
    ) {}

    public record PhotoDto(
        Long id,
        String url,
        String mediaType,
        String posterUrl,
        boolean isPrimary,
        String status
    ) {
        public PhotoDto(Long id, String url, boolean isPrimary, String status) {
            this(id, url, "IMAGE", null, isPrimary, status);
        }
    }

    public record OwnUserDto(
        Long id,
        String email,
        String phoneVn,
        boolean phoneVerified,
        String role,
        String status,
        String tier,
        boolean isVip,
        LocalDateTime vipExpiresAt,
        boolean isBoosted,
        LocalDateTime boostExpiresAt,
        boolean stealthOnline,
        boolean stealthRegDate,
        boolean stealthFootprint,
        int cooldownRemainingSec,
        long unreadCount,
        long sentMessageCount,
        int age,
        String username,
        String nickname,
        String gender,
        String seeking,
        String seekingCity,
        String identityTag,
        String city,
        String district,
        String hometownCity,
        Integer heightCm,
        Integer weightKg,
        String education,
        boolean hasChildren,
        List<String> languages,
        String occupation,
        String bio,
        boolean isFaceVerified,
        boolean requireFaceVerification,
        int faceVerificationGraceHours,
        LocalDateTime faceVerificationDeadline,
        Long faceVerificationDeadlineMs,
        boolean faceVerificationExpired,
        String voiceIntroUrl,
        String voiceIntroText,
        int voiceDurationSec,
        String avatarUrl,
        String primaryMediaType,
        boolean messageAlerts,
        boolean showUnreadBadge,
        boolean showMessagePreview,
        Integer appRating,
        Long nearbyUntil,
        int photoLimit,
        List<PhotoDto> photos
    ) {}

    public record AuthResponse(
        String token,
        OwnUserDto user
    ) {}
}
