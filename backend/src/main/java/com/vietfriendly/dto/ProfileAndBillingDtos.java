package com.vietfriendly.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public class ProfileAndBillingDtos {
    public record SettingsRequest(
        Boolean messageAlerts,
        Boolean showUnreadBadge,
        Boolean showMessagePreview,
        @Min(1) @Max(5) Integer appRating
    ) {}

    public record NearbyRequest(
        @NotNull @Min(-4500) @Max(4500) Integer latitudeCell,
        @NotNull @Min(-9000) @Max(9000) Integer longitudeCell
    ) {}

    public record UpdateProfileRequest(
        String nickname,
        String city,
        String district,
        String hometownCity,
        String seeking,
        String seekingCity,
        String identityTag,
        Integer heightCm,
        Integer weightKg,
        String education,
        Boolean hasChildren,
        List<String> languages,
        String occupation,
        String bio,
        String voiceIntroText,
        Integer voiceDurationSec
    ) {}

    public record AddPhotoRequest(
        @NotBlank String url,
        boolean makePrimary,
        String mediaType,
        String posterUrl
    ) {
        public AddPhotoRequest(String url, boolean makePrimary) {
            this(url, makePrimary, null, null);
        }
    }

    public record FaceVerifyRequest(
        String selfieMode
    ) {}

    public record FaceVerifyResponse(
        boolean passed,
        double livenessScore,
        double similarityScore,
        String message
    ) {}

    public record StealthUpdateRequest(
        boolean stealthOnline,
        boolean stealthRegDate,
        boolean stealthFootprint
    ) {}

    public record CheckoutRequest(
        @NotBlank String planId,
        String channel
    ) {}

    public record NoteRequest(
        String noteText
    ) {}

    public record ReportRequest(
        Long reportedUserId,
        @NotBlank String category,
        String details,
        Long evidenceMessageId
    ) {}
}
