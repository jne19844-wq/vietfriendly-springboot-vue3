package com.vietfriendly.service.chat;

import com.vietfriendly.entity.Message;
import com.vietfriendly.repository.MessageRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@ConditionalOnProperty(name = "app.chat.message-store", havingValue = "mysql", matchIfMissing = true)
public class MysqlChatMessageStore implements ChatMessageStore {

    private final MessageRepository messageRepository;

    public MysqlChatMessageStore(MessageRepository messageRepository) {
        this.messageRepository = messageRepository;
    }

    @Override
    public String driverName() {
        return "MYSQL";
    }

    @Override
    public Message save(Message message) {
        return messageRepository.save(message);
    }

    @Override
    public Optional<Message> findById(Long id) {
        return messageRepository.findById(id);
    }

    @Override
    public void deleteById(Long id) {
        messageRepository.deleteById(id);
    }

    @Override
    public List<Message> findLatestPageDesc(Long conversationId, int limit) {
        return messageRepository.findByConversationIdOrderByIdDesc(conversationId, PageRequest.of(0, limit));
    }

    @Override
    public List<Message> findOlderPageDesc(Long conversationId, Long beforeId, int limit) {
        return messageRepository.findByConversationIdAndIdLessThanOrderByIdDesc(
                conversationId, beforeId, PageRequest.of(0, limit));
    }

    @Override
    public List<Message> findAllByConversationAsc(Long conversationId) {
        return messageRepository.findByConversationIdOrderByCreatedAtAscIdAsc(conversationId);
    }

    @Override
    public int markRead(Long conversationId, Long receiverId, LocalDateTime readAt) {
        return messageRepository.markRead(conversationId, receiverId, readAt);
    }

    @Override
    public long countBySenderId(Long senderId) {
        return messageRepository.countBySenderId(senderId);
    }

    @Override
    public long countFreeSent(Long senderId, Long receiverId) {
        return messageRepository.countBySenderIdAndReceiverIdAndSenderWasVipFalse(senderId, receiverId);
    }

    @Override
    public boolean existsByConversationAndSender(Long conversationId, Long senderId) {
        return messageRepository.existsByConversationIdAndSenderId(conversationId, senderId);
    }

    @Override
    public List<Message> findExpiredMedia(LocalDateTime cutoff) {
        return messageRepository.findByMediaExpiresAtBeforeAndMediaUrlIsNotNull(cutoff);
    }

    @Override
    public long deleteCreatedBefore(LocalDateTime cutoff) {
        return messageRepository.deleteByCreatedAtBefore(cutoff);
    }

    @Override
    public long countAll() {
        return messageRepository.count();
    }

    @Override
    public long countRisky() {
        return messageRepository.countByRiskFlagIsNotNull();
    }

    @Override
    public List<Message> findTop100Risky() {
        return messageRepository.findTop100ByRiskFlagIsNotNullOrderByCreatedAtDesc();
    }

    @Override
    public List<Message> findTop100Recent() {
        return messageRepository.findTop100ByOrderByCreatedAtDesc();
    }
}
