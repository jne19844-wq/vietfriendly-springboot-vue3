package com.vietfriendly.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "conversations", uniqueConstraints = {
    @UniqueConstraint(name = "uk_conv_pair", columnNames = {"user_a_id", "user_b_id"})
})
public class Conversation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_a_id", nullable = false)
    private Long userAId;

    @Column(name = "user_b_id", nullable = false)
    private Long userBId;

    @Column(name = "mutual_rounds", nullable = false)
    private int mutualRounds = 0;

    @Column(name = "has_risk_warning", nullable = false)
    private boolean hasRiskWarning = false;

    @Column(name = "risk_warning_type", length = 64)
    private String riskWarningType;

    @Column(name = "last_message_preview", length = 300)
    private String lastMessagePreview;

    @Column(name = "last_sender_id")
    private Long lastSenderId;

    @Column(name = "last_sender_vip", nullable = false)
    private boolean lastSenderVip = false;

    @Column(name = "last_message_at", nullable = false)
    private LocalDateTime lastMessageAt = LocalDateTime.now();

    @Column(name = "unread_count_a", nullable = false)
    private int unreadCountA = 0;

    @Column(name = "unread_count_b", nullable = false)
    private int unreadCountB = 0;

    public Long getPartnerId(Long viewerId) {
        return viewerId.equals(userAId) ? userBId : userAId;
    }

    public int getUnreadCountFor(Long viewerId) {
        return viewerId.equals(userAId) ? unreadCountA : unreadCountB;
    }

    public void incrementUnreadFor(Long receiverId) {
        if (receiverId.equals(userAId)) unreadCountA++;
        else if (receiverId.equals(userBId)) unreadCountB++;
    }

    public void clearUnreadFor(Long viewerId) {
        if (viewerId.equals(userAId)) unreadCountA = 0;
        else if (viewerId.equals(userBId)) unreadCountB = 0;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserAId() { return userAId; }
    public void setUserAId(Long userAId) { this.userAId = userAId; }
    public Long getUserBId() { return userBId; }
    public void setUserBId(Long userBId) { this.userBId = userBId; }
    public int getMutualRounds() { return mutualRounds; }
    public void setMutualRounds(int mutualRounds) { this.mutualRounds = mutualRounds; }
    public boolean isHasRiskWarning() { return hasRiskWarning; }
    public void setHasRiskWarning(boolean hasRiskWarning) { this.hasRiskWarning = hasRiskWarning; }
    public String getRiskWarningType() { return riskWarningType; }
    public void setRiskWarningType(String riskWarningType) { this.riskWarningType = riskWarningType; }
    public String getLastMessagePreview() { return lastMessagePreview; }
    public void setLastMessagePreview(String lastMessagePreview) { this.lastMessagePreview = lastMessagePreview; }
    public Long getLastSenderId() { return lastSenderId; }
    public void setLastSenderId(Long lastSenderId) { this.lastSenderId = lastSenderId; }
    public boolean isLastSenderVip() { return lastSenderVip; }
    public void setLastSenderVip(boolean lastSenderVip) { this.lastSenderVip = lastSenderVip; }
    public LocalDateTime getLastMessageAt() { return lastMessageAt; }
    public void setLastMessageAt(LocalDateTime lastMessageAt) { this.lastMessageAt = lastMessageAt; }
    public int getUnreadCountA() { return unreadCountA; }
    public void setUnreadCountA(int unreadCountA) { this.unreadCountA = unreadCountA; }
    public int getUnreadCountB() { return unreadCountB; }
    public void setUnreadCountB(int unreadCountB) { this.unreadCountB = unreadCountB; }
}
