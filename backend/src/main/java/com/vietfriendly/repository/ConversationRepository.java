package com.vietfriendly.repository;

import com.vietfriendly.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    Optional<Conversation> findByUserAIdAndUserBId(Long userAId, Long userBId);

    @Query(value = """
            SELECT * FROM (
                SELECT * FROM conversations WHERE user_a_id = :uid
                UNION ALL
                SELECT * FROM conversations WHERE user_b_id = :uid
            ) inbox
            ORDER BY inbox.last_message_at DESC, inbox.id DESC
            LIMIT :limit OFFSET :offset
            """, nativeQuery = true)
    List<Conversation> findUserInboxPage(@Param("uid") Long userId, @Param("limit") int limit, @Param("offset") int offset);

    default List<Conversation> findUserInboxPrioritized(Long userId) {
        return findUserInboxPage(userId, 100, 0);
    }

    @Query(value = """
            SELECT COALESCE(
                (SELECT SUM(unread_count_a) FROM conversations WHERE user_a_id = :uid AND unread_count_a > 0), 0
            ) + COALESCE(
                (SELECT SUM(unread_count_b) FROM conversations WHERE user_b_id = :uid AND unread_count_b > 0), 0
            )
            """, nativeQuery = true)
    long sumUnreadCountByUserId(@Param("uid") Long userId);

    @Modifying
    @Query("""
            update Conversation c
            set c.unreadCountA = case when c.userAId = :viewerId then 0 else c.unreadCountA end,
                c.unreadCountB = case when c.userBId = :viewerId then 0 else c.unreadCountB end
            where c.id = :conversationId
            """)
    int clearUnreadCount(@Param("conversationId") Long conversationId, @Param("viewerId") Long viewerId);
}
