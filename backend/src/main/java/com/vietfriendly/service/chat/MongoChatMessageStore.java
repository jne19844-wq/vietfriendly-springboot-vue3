package com.vietfriendly.service.chat;

import com.vietfriendly.entity.Message;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * MongoDB-backed message store for 100K+ DAU chat streams.
 * Keeps users/VIP/orders/conversations in MySQL while offloading high-volume message documents to MongoDB
 * with monotonic Long IDs (for cursor pagination and MySQL moderation references) and production compound indexes.
 */
@Service
@ConditionalOnProperty(name = "app.chat.message-store", havingValue = "mongodb")
public class MongoChatMessageStore implements ChatMessageStore {

    private static final Logger log = LoggerFactory.getLogger(MongoChatMessageStore.class);
    private static final String SEQUENCE_COLLECTION = "chat_sequences";
    private static final String MESSAGE_SEQ_ID = "chat_message_id";
    public static final long ID_BATCH_SIZE = 500L;

    private final MongoTemplate mongoTemplate;
    private final Object sequenceLock = new Object();
    private long nextLocalId = 0L;
    private long maxLocalId = -1L;

    public MongoChatMessageStore(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    public void ensureIndexes(int retentionDays) {
        var ops = mongoTemplate.indexOps(ChatMessageDocument.class);
        ops.ensureIndex(new Index()
                .on("conversationId", Sort.Direction.ASC)
                .on("_id", Sort.Direction.DESC)
                .named("idx_conv_id_desc"));
        ops.ensureIndex(new Index()
                .on("conversationId", Sort.Direction.ASC)
                .on("receiverId", Sort.Direction.ASC)
                .on("readAt", Sort.Direction.ASC)
                .named("idx_conv_receiver_read"));
        ops.ensureIndex(new Index()
                .on("senderId", Sort.Direction.ASC)
                .on("receiverId", Sort.Direction.ASC)
                .on("senderWasVip", Sort.Direction.ASC)
                .named("idx_free_quota"));
        ops.ensureIndex(new Index()
                .on("mediaExpiresAt", Sort.Direction.ASC)
                .sparse()
                .named("idx_media_expires"));
        ops.ensureIndex(new Index()
                .on("riskFlag", Sort.Direction.ASC)
                .on("createdAt", Sort.Direction.DESC)
                .sparse()
                .named("idx_risk_created"));
        Index createdIdx = new Index()
                .on("createdAt", Sort.Direction.DESC)
                .named("idx_created_at");
        if (retentionDays > 0) {
            createdIdx.expire(Duration.ofDays(retentionDays));
        }
        ops.ensureIndex(createdIdx);
        log.info("MongoDB chat_messages indexes ensured (retentionDays={})", retentionDays);
    }

    @Override
    public String driverName() {
        return "MONGODB";
    }

    private long nextMessageId() {
        synchronized (sequenceLock) {
            if (nextLocalId > maxLocalId) {
                Query q = Query.query(Criteria.where("_id").is(MESSAGE_SEQ_ID));
                Update u = new Update().inc("seq", ID_BATCH_SIZE);
                FindAndModifyOptions opts = FindAndModifyOptions.options().returnNew(true).upsert(true);
                Document seqDoc = mongoTemplate.findAndModify(q, u, opts, Document.class, SEQUENCE_COLLECTION);
                if (seqDoc == null || seqDoc.get("seq") == null) {
                    return System.currentTimeMillis();
                }
                long batchEnd = ((Number) seqDoc.get("seq")).longValue();
                long batchStart = Math.max(1L, batchEnd - ID_BATCH_SIZE + 1L);
                nextLocalId = batchStart;
                maxLocalId = batchEnd;
            }
            return nextLocalId++;
        }
    }

    public void advanceSequenceAtLeast(long minValue) {
        if (minValue <= 0) return;
        synchronized (sequenceLock) {
            if (minValue >= nextLocalId) {
                nextLocalId = maxLocalId + 1L; // Force fresh segment beyond explicit ID on next allocation
            }
        }
        Query q = Query.query(Criteria.where("_id").is(MESSAGE_SEQ_ID));
        Update u = new Update().max("seq", minValue);
        mongoTemplate.upsert(q, u, SEQUENCE_COLLECTION);
    }

    @Override
    public Message save(Message message) {
        if (message.getId() == null) {
            message.setId(nextMessageId());
        } else {
            advanceSequenceAtLeast(message.getId());
        }
        if (message.getCreatedAt() == null) {
            message.setCreatedAt(LocalDateTime.now());
        }
        ChatMessageDocument saved = mongoTemplate.save(ChatMessageDocument.fromEntity(message));
        return saved.toEntity();
    }

    @Override
    public Optional<Message> findById(Long id) {
        if (id == null) return Optional.empty();
        ChatMessageDocument doc = mongoTemplate.findById(id, ChatMessageDocument.class);
        return Optional.ofNullable(doc).map(ChatMessageDocument::toEntity);
    }

    @Override
    public void deleteById(Long id) {
        if (id == null) return;
        mongoTemplate.remove(Query.query(Criteria.where("_id").is(id)), ChatMessageDocument.class);
    }

    @Override
    public List<Message> findLatestPageDesc(Long conversationId, int limit) {
        Query q = Query.query(Criteria.where("conversationId").is(conversationId))
                .with(Sort.by(Sort.Direction.DESC, "_id"))
                .limit(limit);
        return mongoTemplate.find(q, ChatMessageDocument.class).stream()
                .map(ChatMessageDocument::toEntity)
                .toList();
    }

    @Override
    public List<Message> findOlderPageDesc(Long conversationId, Long beforeId, int limit) {
        Query q = Query.query(Criteria.where("conversationId").is(conversationId).and("_id").lt(beforeId))
                .with(Sort.by(Sort.Direction.DESC, "_id"))
                .limit(limit);
        return mongoTemplate.find(q, ChatMessageDocument.class).stream()
                .map(ChatMessageDocument::toEntity)
                .toList();
    }

    @Override
    public List<Message> findAllByConversationAsc(Long conversationId) {
        Query q = Query.query(Criteria.where("conversationId").is(conversationId))
                .with(Sort.by(Sort.Direction.ASC, "_id"));
        return mongoTemplate.find(q, ChatMessageDocument.class).stream()
                .map(ChatMessageDocument::toEntity)
                .toList();
    }

    @Override
    public int markRead(Long conversationId, Long receiverId, LocalDateTime readAt) {
        Query q = Query.query(Criteria.where("conversationId").is(conversationId)
                .and("receiverId").is(receiverId)
                .and("readAt").is(null));
        Update u = new Update().set("readAt", readAt);
        var result = mongoTemplate.updateMulti(q, u, ChatMessageDocument.class);
        return (int) result.getModifiedCount();
    }

    @Override
    public long countBySenderId(Long senderId) {
        return mongoTemplate.count(Query.query(Criteria.where("senderId").is(senderId)), ChatMessageDocument.class);
    }

    @Override
    public long countFreeSent(Long senderId, Long receiverId) {
        Query q = Query.query(Criteria.where("senderId").is(senderId)
                .and("receiverId").is(receiverId)
                .and("senderWasVip").is(false));
        return mongoTemplate.count(q, ChatMessageDocument.class);
    }

    @Override
    public boolean existsByConversationAndSender(Long conversationId, Long senderId) {
        Query q = Query.query(Criteria.where("conversationId").is(conversationId)
                .and("senderId").is(senderId));
        return mongoTemplate.exists(q, ChatMessageDocument.class);
    }

    @Override
    public List<Message> findExpiredMedia(LocalDateTime cutoff) {
        Query q = Query.query(Criteria.where("mediaExpiresAt").lt(cutoff).and("mediaUrl").ne(null));
        return mongoTemplate.find(q, ChatMessageDocument.class).stream()
                .map(ChatMessageDocument::toEntity)
                .toList();
    }

    @Override
    public long deleteCreatedBefore(LocalDateTime cutoff) {
        var result = mongoTemplate.remove(
                Query.query(Criteria.where("createdAt").lt(cutoff)),
                ChatMessageDocument.class);
        return result.getDeletedCount();
    }

    @Override
    public long countAll() {
        return mongoTemplate.count(new Query(), ChatMessageDocument.class);
    }

    @Override
    public long countRisky() {
        return mongoTemplate.count(Query.query(Criteria.where("riskFlag").ne(null)), ChatMessageDocument.class);
    }

    @Override
    public List<Message> findTop100Risky() {
        Query q = Query.query(Criteria.where("riskFlag").ne(null))
                .with(Sort.by(Sort.Direction.DESC, "createdAt"))
                .limit(100);
        return mongoTemplate.find(q, ChatMessageDocument.class).stream()
                .map(ChatMessageDocument::toEntity)
                .toList();
    }

    @Override
    public List<Message> findTop100Recent() {
        Query q = new Query()
                .with(Sort.by(Sort.Direction.DESC, "createdAt"))
                .limit(100);
        return mongoTemplate.find(q, ChatMessageDocument.class).stream()
                .map(ChatMessageDocument::toEntity)
                .toList();
    }
}
