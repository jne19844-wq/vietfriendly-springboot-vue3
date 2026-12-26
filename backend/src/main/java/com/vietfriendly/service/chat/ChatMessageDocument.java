package com.vietfriendly.service.chat;

import com.vietfriendly.entity.Message;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

@Document(collection = ChatMessageDocument.COLLECTION)
public class ChatMessageDocument {

    public static final String COLLECTION = "chat_messages";

    @Id
    private Long id;
    private Long conversationId;
    private Long senderId;
    private Long receiverId;
    private String content;
    private String mediaUrl;
    private LocalDateTime mediaExpiresAt;
    private boolean senderWasVip;
    private String riskFlag;
    private LocalDateTime readAt;
    private LocalDateTime createdAt;

    public static ChatMessageDocument fromEntity(Message m) {
        ChatMessageDocument doc = new ChatMessageDocument();
        doc.setId(m.getId());
        doc.setConversationId(m.getConversationId());
        doc.setSenderId(m.getSenderId());
        doc.setReceiverId(m.getReceiverId());
        doc.setContent(m.getContent());
        doc.setMediaUrl(m.getMediaUrl());
        doc.setMediaExpiresAt(m.getMediaExpiresAt());
        doc.setSenderWasVip(m.isSenderWasVip());
        doc.setRiskFlag(m.getRiskFlag());
        doc.setReadAt(m.getReadAt());
        doc.setCreatedAt(m.getCreatedAt() != null ? m.getCreatedAt() : LocalDateTime.now());
        return doc;
    }

    public Message toEntity() {
        Message m = new Message();
        m.setId(this.id);
        m.setConversationId(this.conversationId);
        m.setSenderId(this.senderId);
        m.setReceiverId(this.receiverId);
        m.setContent(this.content);
        m.setMediaUrl(this.mediaUrl);
        m.setMediaExpiresAt(this.mediaExpiresAt);
        m.setSenderWasVip(this.senderWasVip);
        m.setRiskFlag(this.riskFlag);
        m.setReadAt(this.readAt);
        m.setCreatedAt(this.createdAt);
        return m;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getConversationId() { return conversationId; }
    public void setConversationId(Long conversationId) { this.conversationId = conversationId; }
    public Long getSenderId() { return senderId; }
    public void setSenderId(Long senderId) { this.senderId = senderId; }
    public Long getReceiverId() { return receiverId; }
    public void setReceiverId(Long receiverId) { this.receiverId = receiverId; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getMediaUrl() { return mediaUrl; }
    public void setMediaUrl(String mediaUrl) { this.mediaUrl = mediaUrl; }
    public LocalDateTime getMediaExpiresAt() { return mediaExpiresAt; }
    public void setMediaExpiresAt(LocalDateTime mediaExpiresAt) { this.mediaExpiresAt = mediaExpiresAt; }
    public boolean isSenderWasVip() { return senderWasVip; }
    public void setSenderWasVip(boolean senderWasVip) { this.senderWasVip = senderWasVip; }
    public String getRiskFlag() { return riskFlag; }
    public void setRiskFlag(String riskFlag) { this.riskFlag = riskFlag; }
    public LocalDateTime getReadAt() { return readAt; }
    public void setReadAt(LocalDateTime readAt) { this.readAt = readAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
