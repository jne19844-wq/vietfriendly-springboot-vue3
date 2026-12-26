package com.vietfriendly.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

public class ChatDtos {
    public record SendMessageRequest(
        @NotNull Long receiverId,
        @NotBlank String content,
        String mediaUrl
    ) {}

    public record MessageDto(
        Long id,
        Long conversationId,
        Long senderId,
        Long receiverId,
        String content,
        String mediaUrl,
        boolean senderWasVip,
        String riskFlag,
        LocalDateTime readAt,
        LocalDateTime createdAt
    ) {}

    public record ConversationItemDto(
        Long id,
        Long partnerId,
        String partnerNickname,
        String partnerUsername,
        String partnerAvatar,
        String partnerCity,
        boolean partnerVerified,
        boolean partnerOnline,
        boolean partnerIsVip,
        int mutualRounds,
        boolean hasRiskWarning,
        String riskWarningType,
        String lastMessagePreview,
        boolean lastSenderVip,
        LocalDateTime lastMessageAt,
        long unreadCount
    ) {}

    public record SendStatus(
        Long receiverId,
        int freeMessageLimit,
        long sentToReceiver,
        int cooldownSeconds,
        int cooldownRemainingSec
    ) {
        public boolean isLimitReached() {
            return freeMessageLimit > 0 && sentToReceiver >= freeMessageLimit;
        }

        public SendStatus afterSend() {
            return new SendStatus(receiverId, freeMessageLimit, sentToReceiver + 1, cooldownSeconds, cooldownSeconds);
        }
    }

    public record SendMessageResult(
        MessageDto message,
        ConversationItemDto conversation,
        int cooldownRemainingSec,
        boolean riskWarningTriggered,
        SendStatus sendStatus
    ) {}

    public record TranslateRequest(
        @NotBlank String text,
        @NotBlank String targetLang,
        String hometownCity
    ) {
        public TranslateRequest(String text, String targetLang) {
            this(text, targetLang, null);
        }
    }

    public record TranslateResponse(
        String translatedText,
        String provider,
        String dialectLabel
    ) {
        public TranslateResponse(String translatedText, String provider) {
            this(translatedText, provider, null);
        }
    }
}
