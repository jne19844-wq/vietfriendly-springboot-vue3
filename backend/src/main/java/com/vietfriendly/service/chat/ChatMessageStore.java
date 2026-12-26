package com.vietfriendly.service.chat;

import com.vietfriendly.entity.Message;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Storage abstraction for high-volume chat messages.
 * Relational entities (users, profiles, VIP, orders, conversations) stay in MySQL,
 * while chat message streams can run on either MySQL (default local/dev) or MongoDB (100K+ DAU).
 */
public interface ChatMessageStore {

    String driverName();

    Message save(Message message);

    Optional<Message> findById(Long id);

    void deleteById(Long id);

    /** Returns up to {@code limit} latest messages in descending ID order. */
    List<Message> findLatestPageDesc(Long conversationId, int limit);

    /** Returns up to {@code limit} messages strictly older than {@code beforeId} in descending ID order. */
    List<Message> findOlderPageDesc(Long conversationId, Long beforeId, int limit);

    /** Returns all messages of a conversation ordered ascending (admin audit viewer). */
    List<Message> findAllByConversationAsc(Long conversationId);

    int markRead(Long conversationId, Long receiverId, LocalDateTime readAt);

    long countBySenderId(Long senderId);

    long countFreeSent(Long senderId, Long receiverId);

    boolean existsByConversationAndSender(Long conversationId, Long senderId);

    List<Message> findExpiredMedia(LocalDateTime cutoff);

    long deleteCreatedBefore(LocalDateTime cutoff);

    long countAll();

    long countRisky();

    List<Message> findTop100Risky();

    List<Message> findTop100Recent();
}
