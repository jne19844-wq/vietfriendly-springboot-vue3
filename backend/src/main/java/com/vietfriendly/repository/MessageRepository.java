package com.vietfriendly.repository;

import com.vietfriendly.entity.Message;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.time.LocalDateTime;
import java.util.List;

public interface MessageRepository extends JpaRepository<Message, Long> {
    record UnreadCount(Long conversationId, long total) {}

    @Query("""
            select new com.vietfriendly.repository.MessageRepository$UnreadCount(m.conversationId, count(m))
            from Message m where m.receiverId = :receiverId and m.readAt is null
            group by m.conversationId
            """)
    List<UnreadCount> unreadCounts(Long receiverId);

    @Modifying
    @Query("""
            update Message m set m.readAt = :now
            where m.conversationId = :conversationId and m.receiverId = :receiverId and m.readAt is null
            """)
    int markRead(Long conversationId, Long receiverId, LocalDateTime now);

    List<Message> findByConversationIdOrderByCreatedAtAscIdAsc(Long conversationId);
    List<Message> findByConversationIdOrderByIdDesc(Long conversationId, Pageable pageable);
    List<Message> findByConversationIdAndIdLessThanOrderByIdDesc(Long conversationId, Long beforeId, Pageable pageable);
    long countByConversationIdAndReceiverIdAndReadAtIsNull(Long conversationId, Long receiverId);
    long countByReceiverIdAndReadAtIsNull(Long receiverId);
    long countBySenderId(Long senderId);
    long countBySenderIdAndReceiverIdAndSenderWasVipFalse(Long senderId, Long receiverId);
    boolean existsByConversationIdAndSenderId(Long conversationId, Long senderId);
    List<Message> findByMediaExpiresAtBeforeAndMediaUrlIsNotNull(LocalDateTime cutoff);
    long deleteByCreatedAtBefore(LocalDateTime cutoff);
    long countByRiskFlagIsNotNull();
    List<Message> findTop100ByRiskFlagIsNotNullOrderByCreatedAtDesc();
    List<Message> findTop100ByOrderByCreatedAtDesc();
}
