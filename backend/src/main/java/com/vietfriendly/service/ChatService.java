package com.vietfriendly.service;

import com.vietfriendly.dto.ChatDtos;
import com.vietfriendly.entity.*;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.*;
import com.vietfriendly.service.chat.ChatMessageStore;
import com.vietfriendly.ws.ChatEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ChatService {

    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final ConversationRepository conversationRepository;
    private final ChatMessageStore messageStore;
    private final UserInteractionRepository interactionRepository;
    private final ModerationReportRepository reportRepository;
    private final RedisCooldownAndPresenceService redisService;
    private final VietnamRiskEngineService riskEngine;
    private final SystemRuleService ruleService;
    private final ApplicationEventPublisher events;

    public ChatService(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            ConversationRepository conversationRepository,
            ChatMessageStore messageStore,
            UserInteractionRepository interactionRepository,
            ModerationReportRepository reportRepository,
            RedisCooldownAndPresenceService redisService,
            VietnamRiskEngineService riskEngine,
            SystemRuleService ruleService,
            ApplicationEventPublisher events) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.conversationRepository = conversationRepository;
        this.messageStore = messageStore;
        this.interactionRepository = interactionRepository;
        this.reportRepository = reportRepository;
        this.redisService = redisService;
        this.riskEngine = riskEngine;
        this.ruleService = ruleService;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public ChatDtos.SendStatus getSendStatus(Long senderId, Long receiverId) {
        User sender = userRepository.findById(senderId)
                .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "发送方不存在"));
        return sendStatus(senderId, receiverId, sender.isActiveVip());
    }

    private ChatDtos.SendStatus sendStatus(Long senderId, Long receiverId, boolean vip) {
        if (vip) return new ChatDtos.SendStatus(receiverId, 0, 0, 0, 0);
        String gender = profileRepository.findById(senderId).map(UserProfile::getGender).orElse("FEMALE");
        int limit = ruleService.getFreeMessageLimit(gender);
        int interval = ruleService.getCooldownSeconds(gender);
        long sent = redisService.getOrLoadFreeSentCount(senderId, receiverId,
                () -> messageStore.countFreeSent(senderId, receiverId));
        int remaining = redisService.getCooldownRemainingSec(senderId, receiverId, interval);
        return new ChatDtos.SendStatus(receiverId, limit, sent, interval, remaining);
    }

    @Transactional
    public ChatDtos.SendMessageResult sendMessage(Long senderId, ChatDtos.SendMessageRequest req) {
        if (senderId.equals(req.receiverId())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "SELF_MESSAGE", "不能给自己发送私信");
        }

        if (!redisService.tryAcquireSendLock(senderId, req.receiverId())) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "SEND_IN_PROGRESS", "消息发送中，请稍候");
        }
        try {
            User sender = userRepository.findById(senderId)
                    .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "发送方不存在"));
            User receiver = userRepository.findById(req.receiverId())
                    .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "RECEIVER_NOT_FOUND", "接收方不存在"));

            if (!"ACTIVE".equalsIgnoreCase(receiver.getStatus())) {
                throw new BusinessException(HttpStatus.FORBIDDEN, "RECEIVER_UNAVAILABLE", "对方账号已被封禁或停用");
            }

            if (interactionRepository.existsByActorIdAndTargetIdAndInteractionType(receiver.getId(), senderId, "BLOCK")
                    || interactionRepository.existsByActorIdAndTargetIdAndInteractionType(senderId, receiver.getId(), "BLOCK")) {
                throw new BusinessException(HttpStatus.FORBIDDEN, "BLOCKED_CONVERSATION", "双方已解除连接或拉黑，无法发送消息");
            }

            boolean senderVip = sender.isActiveVip();
            ChatDtos.SendStatus status = sendStatus(senderId, receiver.getId(), senderVip);
            if (status.isLimitReached()) {
                redisService.incrementMetric("cooldown_hits");
                throw new BusinessException(HttpStatus.PAYMENT_REQUIRED, "VIP_MESSAGE_REQUIRED",
                        "给这位会员的 " + status.freeMessageLimit() + " 条免费消息已用完。可继续联系其他会员。",
                        Map.of("sendStatus", status));
            }
            if (status.cooldownRemainingSec() > 0) {
                redisService.incrementMetric("cooldown_hits");
                throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "COOLDOWN_ACTIVE",
                        "请等待 " + status.cooldownRemainingSec() + " 秒再给这位会员发消息。",
                        Map.of("cooldownRemainingSec", status.cooldownRemainingSec(), "sendStatus", status));
            }

            // 2. Locate or initialize Conversation (ordered pair userAId < userBId)
            Long userA = Math.min(senderId, receiver.getId());
            Long userB = Math.max(senderId, receiver.getId());
            Conversation conv = conversationRepository.findByUserAIdAndUserBId(userA, userB)
                    .orElseGet(() -> {
                        Conversation c = new Conversation();
                        c.setUserAId(userA);
                        c.setUserBId(userB);
                        c.setMutualRounds(0);
                        return conversationRepository.save(c);
                    });

            // 3. Run Vietnam Trust & Safety Risk Engine (Anti-Zalo + Anti-Coc/Booking Bar)
            String cleanContent = req.content().trim();
            String riskFlag = riskEngine.inspectOutgoingMessage(sender, cleanContent, conv.getMutualRounds());

            // Check strict alternating turn before incrementing mutualRounds (prevents single-side spam from bypassing safeRounds)
            boolean alternatingTurn = conv.getLastSenderId() != null
                    ? !conv.getLastSenderId().equals(senderId)
                    : messageStore.existsByConversationAndSender(conv.getId(), receiver.getId());

            Message msg = new Message();
            msg.setConversationId(conv.getId());
            msg.setSenderId(senderId);
            msg.setReceiverId(receiver.getId());
            msg.setContent(cleanContent);
            if (req.mediaUrl() != null && !req.mediaUrl().isBlank()) {
                msg.setMediaUrl(req.mediaUrl().trim());
                msg.setMediaExpiresAt(LocalDateTime.now().plusDays(7)); // PRD FR-4.3: 7-day media auto-expiry
            }
            msg.setSenderWasVip(senderVip);
            msg.setRiskFlag(riskFlag);
            msg.setCreatedAt(LocalDateTime.now());
            msg = messageStore.save(msg);

            if (alternatingTurn) {
                conv.setMutualRounds(conv.getMutualRounds() + 1);
            }
            if (riskFlag != null) {
                conv.setHasRiskWarning(true);
                conv.setRiskWarningType(riskFlag);
                // Auto-enqueue into Trust & Safety Moderation Queue
                ModerationReport autoReport = new ModerationReport();
                autoReport.setReporterId(null);
                autoReport.setReportedUserId(senderId);
                autoReport.setCategory("SCAM_COC_DEPOSIT".equals(riskFlag) ? "SCAM_COC" : "BOOKING_BAR");
                autoReport.setDetails("风控引擎实时命中高危关键词 [" + riskFlag + "]：" + cleanContent);
                autoReport.setEvidenceMessageId(msg.getId());
                autoReport.setStatus("OPEN");
                reportRepository.save(autoReport);
                redisService.evictAdminDashboard();
            }

            conv.setLastMessagePreview(cleanContent.length() > 120 ? cleanContent.substring(0, 120) + "..." : cleanContent);
            conv.setLastSenderId(senderId);
            conv.setLastSenderVip(senderVip);
            conv.setLastMessageAt(msg.getCreatedAt());
            conv.incrementUnreadFor(receiver.getId());
            conv = conversationRepository.save(conv);

            ChatDtos.MessageDto messageDto = toMessageDto(msg, senderVip);
            ChatDtos.ConversationItemDto senderConvDto = toConversationItemDto(conv, senderId);
            ChatDtos.ConversationItemDto receiverConvDto = toConversationItemDto(conv, receiver.getId());

            // 5. Push Real-Time WebSocket Event to Receiver (multi-node via Redis Pub/Sub)
            events.publishEvent(new ChatEvent(receiver.getId(), Map.of(
                    "type", "NEW_MESSAGE",
                    "message", toMessageDto(msg, true),
                    "conversation", receiverConvDto
            )));

            if (!senderVip) {
                redisService.recordFreeSend(senderId, receiver.getId());
                redisService.incrementFreeSentCount(senderId, receiver.getId());
            }
            ChatDtos.SendStatus updated = senderVip ? status : status.afterSend();
            return new ChatDtos.SendMessageResult(messageDto, senderConvDto, updated.cooldownRemainingSec(),
                    riskFlag != null, updated);
        } finally {
            redisService.releaseSendLock(senderId, req.receiverId());
        }
    }

    @Transactional(readOnly = true)
    public List<ChatDtos.ConversationItemDto> listInbox(Long viewerId) {
        return listInbox(viewerId, 50, 0);
    }

    @Transactional(readOnly = true)
    public List<ChatDtos.ConversationItemDto> listInbox(Long viewerId, int limit, int offset) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        int safeOffset = Math.max(offset, 0);
        Set<Long> blockedIds = interactionRepository
                .findByActorIdAndInteractionTypeOrderByCreatedAtDesc(viewerId, "BLOCK")
                .stream().map(UserInteraction::getTargetId).collect(Collectors.toSet());

        var inbox = conversationRepository.findUserInboxPage(viewerId, safeLimit, safeOffset).stream()
                .filter(c -> !blockedIds.contains(c.getPartnerId(viewerId))).toList();
        if (inbox.isEmpty()) return List.of();
        var ids = inbox.stream().map(c -> c.getPartnerId(viewerId)).toList();
        var profiles = profileRepository.findByUserIdIn(ids);
        var byId = profiles.stream().collect(Collectors.toMap(UserProfile::getUserId, p -> p));
        var online = redisService.onlineUsers(profiles.stream().map(UserProfile::getUser).toList());
        return inbox.stream().map(c -> {
            Long partnerId = c.getPartnerId(viewerId);
            return conversationItem(c, partnerId, byId.get(partnerId), online.contains(partnerId),
                    c.getUnreadCountFor(viewerId));
        }).toList();
    }

    @Transactional
    public List<ChatDtos.MessageDto> getConversationMessages(Long viewerId, Long partnerId) {
        return getConversationMessages(viewerId, partnerId, null, 50);
    }

    @Transactional
    public List<ChatDtos.MessageDto> getConversationMessages(Long viewerId, Long partnerId, Long beforeId, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        User viewer = userRepository.findById(viewerId)
                .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "未登录"));
        boolean viewerIsVip = viewer.isActiveVip();

        Long userA = Math.min(viewerId, partnerId);
        Long userB = Math.max(viewerId, partnerId);
        Conversation conv = conversationRepository.findByUserAIdAndUserBId(userA, userB).orElse(null);
        if (conv == null) {
            return List.of();
        }

        if (beforeId == null) {
            LocalDateTime now = LocalDateTime.now();
            int marked = messageStore.markRead(conv.getId(), viewerId, now);
            if (marked > 0 || conv.getUnreadCountFor(viewerId) > 0) {
                conv.clearUnreadFor(viewerId);
                conversationRepository.clearUnreadCount(conv.getId(), viewerId);
            }
            if (marked > 0) {
                User partner = userRepository.findById(partnerId).orElse(null);
                if (partner != null && partner.isActiveVip()) {
                    events.publishEvent(new ChatEvent(partnerId, Map.of(
                            "type", "MESSAGES_READ",
                            "conversationId", conv.getId(),
                            "readerId", viewerId,
                            "readAt", now.toString()
                    )));
                }
            }
        }

        List<Message> batch = beforeId == null
                ? messageStore.findLatestPageDesc(conv.getId(), safeLimit)
                : messageStore.findOlderPageDesc(conv.getId(), beforeId, safeLimit);
        List<Message> ordered = new ArrayList<>(batch);
        Collections.reverse(ordered);

        return ordered.stream()
                .map(m -> toMessageDto(m, viewerIsVip))
                .toList();
    }

    @Transactional
    public void resetMyCooldownForDemo(Long userId, Long receiverId) {
        redisService.clearCooldown(userId, receiverId);
    }

    private ChatDtos.MessageDto toMessageDto(Message m, boolean canSeeReadReceipts) {
        return new ChatDtos.MessageDto(
                m.getId(),
                m.getConversationId(),
                m.getSenderId(),
                m.getReceiverId(),
                m.getContent(),
                (m.getMediaExpiresAt() == null || m.getMediaExpiresAt().isAfter(LocalDateTime.now())) ? m.getMediaUrl() : null,
                m.isSenderWasVip(),
                m.getRiskFlag(),
                canSeeReadReceipts ? m.getReadAt() : null,
                m.getCreatedAt()
        );
    }

    private ChatDtos.ConversationItemDto toConversationItemDto(Conversation c, Long viewerId) {
        Long partnerId = c.getPartnerId(viewerId);
        UserProfile pProfile = profileRepository.findById(partnerId).orElse(null);
        long unread = c.getUnreadCountFor(viewerId);

        User partner = pProfile == null ? null : pProfile.getUser();
        boolean online = partner != null && !(partner.isActiveVip() && partner.isStealthOnline())
                && redisService.isUserOnline(partnerId, partner.getLastOnlineAt());
        return conversationItem(c, partnerId, pProfile, online, unread);
    }

    private ChatDtos.ConversationItemDto conversationItem(Conversation c, Long partnerId, UserProfile pProfile,
            boolean partnerOnline, long unread) {
        boolean partnerVip = pProfile != null && pProfile.getUser().isActiveVip();

        return new ChatDtos.ConversationItemDto(
                c.getId(),
                partnerId,
                pProfile != null ? pProfile.getNickname() : "Member",
                pProfile != null ? pProfile.getUsername() : "member",
                pProfile != null && pProfile.getAvatarUrl() != null ? pProfile.getAvatarUrl() : "",
                pProfile != null ? pProfile.getCity() : "",
                pProfile != null && pProfile.isFaceVerified(),
                partnerOnline,
                partnerVip,
                c.getMutualRounds(),
                c.isHasRiskWarning(),
                c.getRiskWarningType(),
                c.getLastMessagePreview(),
                c.isLastSenderVip(),
                c.getLastMessageAt(),
                unread
        );
    }
}
