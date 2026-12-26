package com.vietfriendly;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vietfriendly.entity.Conversation;
import com.vietfriendly.entity.Message;
import com.vietfriendly.entity.User;
import com.vietfriendly.repository.ConversationRepository;
import com.vietfriendly.repository.MessageRepository;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.security.JwtTokenProvider;
import com.vietfriendly.service.RedisCooldownAndPresenceService;
import com.vietfriendly.service.chat.ChatMessageDocument;
import com.vietfriendly.service.chat.MongoChatMessageStore;
import com.vietfriendly.ws.ChatWebSocketHandler;
import com.mongodb.client.result.UpdateResult;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=jdbc:h2:mem:chat_scale_100k;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=true",
        "spring.flyway.baseline-on-migrate=true",
        "spring.flyway.baseline-version=1",
        "spring.flyway.locations=classpath:db/migration,classpath:com/vietfriendly/db/migration",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ChatScale100kDauTest {

    @Autowired ConversationRepository conversationRepository;
    @Autowired MessageRepository messageRepository;
    @Autowired UserRepository userRepository;

    @Test
    void unionInboxOrdersLatestFirstSupportsPaginationAndDenormalizedUnreadCounts() {
        LocalDateTime base = LocalDateTime.of(2026, 12, 24, 20, 0);

        Conversation cOldVip = new Conversation();
        cOldVip.setUserAId(10L);
        cOldVip.setUserBId(20L);
        cOldVip.setLastSenderVip(true);
        cOldVip.setLastMessageAt(base.plusMinutes(5));
        cOldVip.incrementUnreadFor(10L);
        cOldVip = conversationRepository.save(cOldVip);

        Conversation cNewestNonVip = new Conversation();
        cNewestNonVip.setUserAId(5L);
        cNewestNonVip.setUserBId(10L);
        cNewestNonVip.setLastSenderVip(false);
        cNewestNonVip.setLastMessageAt(base.plusMinutes(20));
        cNewestNonVip.incrementUnreadFor(10L);
        cNewestNonVip.incrementUnreadFor(10L);
        cNewestNonVip = conversationRepository.save(cNewestNonVip);

        Conversation cMiddle = new Conversation();
        cMiddle.setUserAId(10L);
        cMiddle.setUserBId(30L);
        cMiddle.setLastSenderVip(false);
        cMiddle.setLastMessageAt(base.plusMinutes(10));
        cMiddle = conversationRepository.save(cMiddle);

        List<Conversation> page1 = conversationRepository.findUserInboxPage(10L, 2, 0);
        assertThat(page1).extracting(Conversation::getId)
                .containsExactly(cNewestNonVip.getId(), cMiddle.getId());

        List<Conversation> page2 = conversationRepository.findUserInboxPage(10L, 2, 2);
        assertThat(page2).extracting(Conversation::getId)
                .containsExactly(cOldVip.getId());

        assertThat(conversationRepository.sumUnreadCountByUserId(10L)).isEqualTo(3L);
        conversationRepository.clearUnreadCount(cNewestNonVip.getId(), 10L);
        assertThat(conversationRepository.sumUnreadCountByUserId(10L)).isEqualTo(1L);
    }

    @Test
    void cursorPaginationReturnsLatestBatchThenOlderPages() {
        Conversation conv = new Conversation();
        conv.setUserAId(100L);
        conv.setUserBId(200L);
        conv.setLastMessageAt(LocalDateTime.now());
        conv = conversationRepository.save(conv);

        for (int i = 1; i <= 7; i++) {
            Message m = new Message();
            m.setConversationId(conv.getId());
            m.setSenderId(i % 2 == 0 ? 200L : 100L);
            m.setReceiverId(i % 2 == 0 ? 100L : 200L);
            m.setContent("msg-" + i);
            messageRepository.save(m);
        }

        List<Message> latest = messageRepository.findByConversationIdOrderByIdDesc(conv.getId(), PageRequest.of(0, 3));
        assertThat(latest).extracting(Message::getContent).containsExactly("msg-7", "msg-6", "msg-5");

        Long cursor = latest.get(latest.size() - 1).getId();
        List<Message> older = messageRepository.findByConversationIdAndIdLessThanOrderByIdDesc(
                conv.getId(), cursor, PageRequest.of(0, 3));
        assertThat(older).extracting(Message::getContent).containsExactly("msg-4", "msg-3", "msg-2");

        Long oldestCursor = older.get(older.size() - 1).getId();
        List<Message> tail = messageRepository.findByConversationIdAndIdLessThanOrderByIdDesc(
                conv.getId(), oldestCursor, PageRequest.of(0, 3));
        assertThat(tail).extracting(Message::getContent).containsExactly("msg-1");
    }

    @Test
    void authCacheSendLockAndFreeCountWorkWithOfflineRedisFallback() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new IllegalStateException("offline"));
        var service = new RedisCooldownAndPresenceService(redis);

        assertThat(service.tryAcquireSendLock(1L, 2L)).isTrue();
        assertThat(service.tryAcquireSendLock(1L, 2L)).isFalse();
        assertThat(service.tryAcquireSendLock(1L, 3L)).isTrue();
        service.releaseSendLock(1L, 2L);
        assertThat(service.tryAcquireSendLock(1L, 2L)).isTrue();

        AtomicInteger dbLoads = new AtomicInteger();
        assertThat(service.getOrLoadFreeSentCount(1L, 2L, () -> {
            dbLoads.incrementAndGet();
            return 2L;
        })).isEqualTo(2L);
        assertThat(service.getOrLoadFreeSentCount(1L, 2L, () -> {
            dbLoads.incrementAndGet();
            return 99L;
        })).isEqualTo(2L);
        assertThat(dbLoads.get()).isEqualTo(1);
        service.incrementFreeSentCount(1L, 2L);
        assertThat(service.getOrLoadFreeSentCount(1L, 2L, () -> 99L)).isEqualTo(3L);

        service.cacheAuthUser(7L, "ACTIVE", "USER");
        var cached = service.getCachedAuthUser(7L);
        assertThat(cached).isNotNull();
        assertThat(cached.status()).isEqualTo("ACTIVE");
        assertThat(cached.role()).isEqualTo("USER");
        service.evictAuthUser(7L);
        assertThat(service.getCachedAuthUser(7L)).isNull();
    }

    @Test
    void webSocketHandlerPublishesViaRedisAndDeliversOnBroadcast() throws Exception {
        var jwt = mock(JwtTokenProvider.class);
        var presence = mock(RedisCooldownAndPresenceService.class);
        var redis = mock(StringRedisTemplate.class);
        var mapper = new ObjectMapper();
        var handler = new ChatWebSocketHandler(jwt, presence, userRepository, mapper, redis);

        User u = new User();
        u.setEmail("ws_node@demo.com");
        u.setPasswordHash("hash");
        u.setStatus("ACTIVE");
        u = userRepository.save(u);

        when(jwt.parseToken("tok")).thenReturn(new com.vietfriendly.security.AuthUserPrincipal(u.getId(), u.getEmail(), "USER"));

        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getUri()).thenReturn(URI.create("ws://localhost/ws/chat?token=tok"));
        when(session.getAttributes()).thenReturn(new HashMap<>());
        when(session.isOpen()).thenReturn(true);

        handler.afterConnectionEstablished(session);
        reset(session);
        when(session.isOpen()).thenReturn(true);

        // Simulate another node publishing over Redis Pub/Sub and this node receiving the broadcast
        when(redis.execute(any(RedisCallback.class))).thenReturn(1L);
        handler.dispatchToUser(u.getId(), Map.of("type", "NEW_MESSAGE", "id", 42));
        verify(session, never()).sendMessage(any(TextMessage.class)); // Not double-delivered locally when Redis has subscribers

        String envelope = mapper.writeValueAsString(Map.of("userId", u.getId(), "payload", Map.of("type", "NEW_MESSAGE", "id", 42)));
        handler.onRedisBroadcast(envelope);
        verify(session, times(1)).sendMessage(any(TextMessage.class));
    }

    @Test
    void mongoMessageStoreAssignsMonotonicIdsCreatesIndexesAndPaginates() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        IndexOperations indexOps = mock(IndexOperations.class);
        when(mongo.indexOps(ChatMessageDocument.class)).thenReturn(indexOps);

        MongoChatMessageStore store = new MongoChatMessageStore(mongo);
        assertThat(store.driverName()).isEqualTo("MONGODB");

        store.ensureIndexes(365);
        verify(indexOps, times(6)).ensureIndex(any());

        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(Document.class), eq("chat_sequences")))
                .thenReturn(new Document("_id", "chat_message_id").append("seq", 500L));
        when(mongo.save(any(ChatMessageDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        Message m = new Message();
        m.setConversationId(9L);
        m.setSenderId(1L);
        m.setReceiverId(2L);
        m.setContent("hello mongo");
        Message saved = store.save(m);
        assertThat(saved.getId()).isEqualTo(1L);
        assertThat(saved.getContent()).isEqualTo("hello mongo");

        // Second save reuses the pre-allocated local ID segment without another Mongo findAndModify
        Message m2 = new Message();
        m2.setConversationId(9L);
        m2.setSenderId(1L);
        m2.setReceiverId(2L);
        m2.setContent("second msg");
        Message saved2 = store.save(m2);
        assertThat(saved2.getId()).isEqualTo(2L);
        verify(mongo, times(1)).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(Document.class), eq("chat_sequences"));

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        when(mongo.find(queryCaptor.capture(), eq(ChatMessageDocument.class)))
                .thenReturn(List.of(ChatMessageDocument.fromEntity(saved)));
        List<Message> older = store.findOlderPageDesc(9L, 105L, 30);
        assertThat(older).hasSize(1);
        assertThat(queryCaptor.getValue().getLimit()).isEqualTo(30);
        assertThat(queryCaptor.getValue().getQueryObject().get("conversationId")).isEqualTo(9L);

        when(mongo.updateMulti(any(Query.class), any(Update.class), eq(ChatMessageDocument.class)))
                .thenReturn(UpdateResult.acknowledged(2L, 2L, null));
        assertThat(store.markRead(9L, 2L, LocalDateTime.now())).isEqualTo(2);
    }
}
