package com.vietfriendly.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.security.JwtTokenProvider;
import com.vietfriendly.service.RedisCooldownAndPresenceService;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ChatWebSocketHandler extends TextWebSocketHandler {

    public static final String CHAT_EVENT_CHANNEL = "vf:ws:chat:events";

    private final JwtTokenProvider jwtTokenProvider;
    private final RedisCooldownAndPresenceService redisService;
    private final UserRepository users;
    private final ObjectMapper objectMapper;
    private final StringRedisTemplate redisTemplate;
    private final Map<Long, Set<WebSocketSession>> userSessions = new ConcurrentHashMap<>();

    public ChatWebSocketHandler(
            JwtTokenProvider jwtTokenProvider,
            RedisCooldownAndPresenceService redisService,
            UserRepository users,
            ObjectMapper objectMapper,
            StringRedisTemplate redisTemplate) {
        this.users = users;
        this.jwtTokenProvider = jwtTokenProvider;
        this.redisService = redisService;
        this.objectMapper = objectMapper;
        this.redisTemplate = redisTemplate;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        AuthUserPrincipal principal = extractPrincipal(session);
        if (principal == null || users.findById(principal.userId())
                .filter(u -> "ACTIVE".equals(u.getStatus()) && u.getTokenVersion() == principal.tokenVersion())
                .isEmpty()) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        Long userId = principal.userId();
        session.getAttributes().put("userId", userId);
        userSessions.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet()).add(session);
        refreshPresence(session, userId);
        sendJson(session, Map.of("type", "CONNECTED", "userId", userId, "ts", System.currentTimeMillis()));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        Long userId = (Long) session.getAttributes().get("userId");
        if (userId == null) return;
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> payload = objectMapper.readValue(message.getPayload(), Map.class);
            String type = String.valueOf(payload.getOrDefault("type", ""));
            if ("PING".equalsIgnoreCase(type)) {
                refreshPresence(session, userId);
                sendJson(session, Map.of("type", "PONG", "ts", System.currentTimeMillis()));
            } else if ("TYPING".equalsIgnoreCase(type) && payload.get("toUserId") != null) {
                Long toUserId = Long.valueOf(String.valueOf(payload.get("toUserId")));
                dispatchToUser(toUserId, Map.of("type", "PARTNER_TYPING", "fromUserId", userId));
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long userId = (Long) session.getAttributes().get("userId");
        if (userId != null) {
            Set<WebSocketSession> set = userSessions.get(userId);
            if (set != null) {
                set.remove(session);
                if (set.isEmpty()) userSessions.remove(userId);
            }
        }
    }

    private void refreshPresence(WebSocketSession session, Long userId) {
        redisService.markUserOnline(userId);
        // Keep the indexed SQL filter current for idle clients that only send heartbeats.
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime last = (LocalDateTime) session.getAttributes().get("presenceAt");
        if (last == null || last.isBefore(now.minusMinutes(2))) {
            users.updateLastOnline(userId, now, now.minusMinutes(2));
            session.getAttributes().put("presenceAt", now);
        }
    }

    @TransactionalEventListener
    public void afterChatCommit(ChatEvent event) {
        dispatchToUser(event.userId(), event.payload());
    }

    /**
     * Broadcasts across backend nodes via Redis Pub/Sub when active; falls back to local delivery if Redis is offline.
     */
    public void dispatchToUser(Long userId, Object eventPayload) {
        if (userId == null || eventPayload == null) return;
        try {
            byte[] channel = CHAT_EVENT_CHANNEL.getBytes(StandardCharsets.UTF_8);
            byte[] body = objectMapper.writeValueAsBytes(Map.of("userId", userId, "payload", eventPayload));
            Long receivers = redisTemplate.execute((RedisCallback<Long>) conn -> conn.publish(channel, body));
            if (receivers != null && receivers > 0) {
                return;
            }
        } catch (Exception ignored) {
        }
        pushToUser(userId, eventPayload);
    }

    public void onRedisBroadcast(String rawMessage) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> envelope = objectMapper.readValue(rawMessage, Map.class);
            Object uid = envelope.get("userId");
            Object payload = envelope.get("payload");
            if (uid != null && payload != null) {
                pushToUser(Long.valueOf(String.valueOf(uid)), payload);
            }
        } catch (Exception ignored) {
        }
    }

    private void pushToUser(Long userId, Object eventPayload) {
        Set<WebSocketSession> sessions = userSessions.get(userId);
        if (sessions == null || sessions.isEmpty()) return;
        for (WebSocketSession ws : sessions) {
            if (ws.isOpen()) {
                sendJson(ws, eventPayload);
            }
        }
    }

    private void sendJson(WebSocketSession session, Object payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            synchronized (session) {
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(json));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private AuthUserPrincipal extractPrincipal(WebSocketSession session) {
        URI uri = session.getUri();
        if (uri == null || uri.getQuery() == null) return null;
        for (String param : uri.getQuery().split("&")) {
            String[] kv = param.split("=", 2);
            if (kv.length == 2 && "token".equals(kv[0])) {
                return jwtTokenProvider.parseToken(kv[1]);
            }
        }
        return null;
    }
}
