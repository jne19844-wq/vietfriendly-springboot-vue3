package com.vietfriendly.service;

import com.vietfriendly.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Manages per-recipient free messaging intervals, Online Presence, and Funnel Metrics in Redis 7.
 * Includes resilient in-memory fallback if local Redis service is temporarily offline during IDE debugging.
 */
@Service
public class RedisCooldownAndPresenceService {

    private static final Logger log = LoggerFactory.getLogger(RedisCooldownAndPresenceService.class);
    private static final String COOLDOWN_PREFIX = "vf:cooldown:peers:";
    private static final String FREE_SENT_PREFIX = "vf:free_sent:";
    private static final String SEND_LOCK_PREFIX = "vf:send_lock:";
    private static final String AUTH_USER_PREFIX = "vf:auth_user:";
    private static final String FACE_VERIFIED_PREFIX = "vf:face_verified:";
    private static final String BROWSE_COUNT_PREFIX = "vf:browse_cnt:";
    private static final String TRANSLATE_CACHE_PREFIX = "vf:translate:v1:";
    private static final String ONLINE_PREFIX = "vf:online:";
    private static final String METRIC_PREFIX = "vf:metrics:";

    public record CachedAuthUser(String status, String role, int tokenVersion, long createdAtEpochMs) {
        public CachedAuthUser(String status, String role) {
            this(status, role, 0, 0L);
        }
    }
    private record LocalAuthCache(CachedAuthUser user, long expiresAt) {}
    private record LocalBoolCache(boolean value, long expiresAt) {}
    private record LocalLongCache(long value, long expiresAt) {}
    private record LocalStringCache(String value, long expiresAt) {}
    private record LocalObjectCache(Map<String, Object> value, long expiresAt) {}

    private final StringRedisTemplate redisTemplate;

    // Fallback memory maps if Redis daemon isn't running locally
    private record MessagePair(Long senderId, Long receiverId) {}
    private final Map<MessagePair, Long> fallbackCooldowns = new ConcurrentHashMap<>();
    private final Map<MessagePair, Long> fallbackFreeSent = new ConcurrentHashMap<>();
    private final Map<MessagePair, Long> fallbackSendLocks = new ConcurrentHashMap<>();
    private final Map<Long, LocalAuthCache> localAuthCache = new ConcurrentHashMap<>();
    private final Map<Long, LocalBoolCache> localFaceVerifiedCache = new ConcurrentHashMap<>();
    private final Map<String, LocalLongCache> localBrowseCountCache = new ConcurrentHashMap<>();
    private final Map<String, LocalStringCache> localTranslationCache = new ConcurrentHashMap<>();
    private volatile LocalObjectCache localAdminDashboardCache;
    private final Map<Long, Long> lastOnlineDbSync = new ConcurrentHashMap<>();
    private final Map<Long, Long> fallbackOnline = new ConcurrentHashMap<>();
    private final Map<Long, Long> fallbackLastSeen = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> fallbackMetrics = new ConcurrentHashMap<>();

    public RedisCooldownAndPresenceService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        fallbackMetrics.put("cooldown_hits", new AtomicLong(42));
        fallbackMetrics.put("zalo_interceptions", new AtomicLong(19));
        fallbackMetrics.put("scam_warnings", new AtomicLong(7));
        fallbackMetrics.put("paywall_conversions", new AtomicLong(15));
    }

    // Keep the last successful send time, so a rule change also updates an active wait.
    public int getCooldownRemainingSec(Long senderId, Long receiverId, int intervalSec) {
        if (intervalSec <= 0) return 0;
        Long lastSent = fallbackCooldowns.get(new MessagePair(senderId, receiverId));
        try {
            Double score = redisTemplate.opsForZSet().score(COOLDOWN_PREFIX + senderId, receiverId.toString());
            if (score != null) lastSent = Math.max(score.longValue(), lastSent == null ? 0L : lastSent);
        } catch (Exception ignored) {
            // Local fallback also covers sends made while Redis was unavailable.
        }
        if (lastSent == null) return 0;
        long remaining = lastSent + intervalSec * 1000L - System.currentTimeMillis();
        return (int) Math.max(0, (remaining + 999) / 1000);
    }

    public void recordFreeSend(Long senderId, Long receiverId) {
        long now = System.currentTimeMillis();
        String key = COOLDOWN_PREFIX + senderId;
        fallbackCooldowns.put(new MessagePair(senderId, receiverId), now);
        try {
            var times = redisTemplate.opsForZSet();
            times.removeRangeByScore(key, 0, now - SystemRuleService.MAX_COOLDOWN_SECONDS * 1000L);
            times.add(key, receiverId.toString(), now);
            redisTemplate.expire(key, Duration.ofSeconds(SystemRuleService.MAX_COOLDOWN_SECONDS));
        } catch (Exception e) {
            log.debug("Using local message interval cache: {}", e.getMessage());
        }
    }

    public void clearCooldown(Long userId) {
        clearCooldown(userId, null);
    }

    public void clearCooldown(Long senderId, Long receiverId) {
        if (senderId == null) return;
        String key = COOLDOWN_PREFIX + senderId;
        if (receiverId == null) fallbackCooldowns.keySet().removeIf(pair -> senderId.equals(pair.senderId()));
        else fallbackCooldowns.remove(new MessagePair(senderId, receiverId));
        try {
            if (receiverId == null) redisTemplate.delete(key);
            else redisTemplate.opsForZSet().remove(key, receiverId.toString());
        } catch (Exception ignored) {
        }
    }

    public void markUserOnline(Long userId) {
        if (userId == null) return;
        long now = System.currentTimeMillis();
        fallbackLastSeen.put(userId, now);
        fallbackOnline.put(userId, now + 15 * 60 * 1000L);
        try {
            redisTemplate.opsForValue().set(ONLINE_PREFIX + userId, String.valueOf(now), Duration.ofMinutes(15));
        } catch (Exception ignored) {
        }
    }

    public Map<Long, LocalDateTime> latestOnlineAtMap(List<User> users) {
        Map<Long, LocalDateTime> result = new HashMap<>();
        if (users == null || users.isEmpty()) return result;
        List<Long> ids = users.stream().map(User::getId).toList();
        List<String> redisValues = null;
        try {
            redisValues = redisTemplate.opsForValue().multiGet(ids.stream().map(id -> ONLINE_PREFIX + id).toList());
        } catch (Exception ignored) {
        }
        ZoneId zone = ZoneId.systemDefault();
        for (int i = 0; i < users.size(); i++) {
            User user = users.get(i);
            LocalDateTime best = user.getLastOnlineAt();
            Long ts = null;
            if (redisValues != null && i < redisValues.size() && redisValues.get(i) != null) {
                try {
                    long parsed = Long.parseLong(redisValues.get(i));
                    if (parsed > 1_000_000_000_000L) ts = parsed;
                } catch (NumberFormatException ignored) {
                }
            }
            Long memTs = fallbackLastSeen.get(user.getId());
            if (memTs != null && (ts == null || memTs > ts)) ts = memTs;
            if (ts != null) {
                LocalDateTime liveAt = LocalDateTime.ofInstant(Instant.ofEpochMilli(ts), zone);
                if (best == null || liveAt.isAfter(best)) best = liveAt;
            }
            if (best != null) result.put(user.getId(), best);
        }
        return result;
    }

    public boolean isUserOnline(Long userId, LocalDateTime dbLastOnlineAt) {
        if (userId == null) return false;
        try {
            Boolean exists = redisTemplate.hasKey(ONLINE_PREFIX + userId);
            if (Boolean.TRUE.equals(exists)) return true;
        } catch (Exception e) {
            Long exp = fallbackOnline.get(userId);
            if (exp != null && exp > System.currentTimeMillis()) return true;
        }
        return dbLastOnlineAt != null && dbLastOnlineAt.isAfter(LocalDateTime.now().minusMinutes(15));
    }

    public Set<Long> onlineUsers(List<User> users) {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(15);
        Set<Long> online = new HashSet<>();
        List<Long> stale = new ArrayList<>();
        for (var user : users) {
            if (user.isStealthOnline() && user.isActiveVip()) continue;
            if (user.getLastOnlineAt() != null && user.getLastOnlineAt().isAfter(cutoff)) {
                online.add(user.getId());
            } else {
                stale.add(user.getId());
            }
        }
        if (stale.isEmpty()) return online;
        try {
            var values = redisTemplate.opsForValue().multiGet(stale.stream().map(id -> ONLINE_PREFIX + id).toList());
            if (values != null) {
                for (int i = 0; i < values.size(); i++) {
                    if (values.get(i) != null) online.add(stale.get(i));
                }
            }
        } catch (Exception e) {
            long now = System.currentTimeMillis();
            stale.stream().filter(id -> fallbackOnline.getOrDefault(id, 0L) > now).forEach(online::add);
        }
        return online;
    }

    @Scheduled(fixedDelay = 300000)
    public void clearExpiredEntries() {
        long now = System.currentTimeMillis();
        fallbackCooldowns.values().removeIf(sent -> sent + SystemRuleService.MAX_COOLDOWN_SECONDS * 1000L <= now);
        fallbackOnline.values().removeIf(expiry -> expiry <= now);
        fallbackLastSeen.values().removeIf(ts -> ts + 15 * 60 * 1000L <= now);
        fallbackSendLocks.values().removeIf(expiry -> expiry <= now);
        localAuthCache.values().removeIf(entry -> entry.expiresAt() <= now);
        localFaceVerifiedCache.values().removeIf(entry -> entry.expiresAt() <= now);
        localBrowseCountCache.values().removeIf(entry -> entry.expiresAt() <= now);
        localTranslationCache.values().removeIf(entry -> entry.expiresAt() <= now);
        lastOnlineDbSync.values().removeIf(ts -> ts + 10 * 60 * 1000L <= now);
    }

    public boolean tryAcquireSendLock(Long senderId, Long receiverId) {
        if (senderId == null || receiverId == null) return true;
        String key = SEND_LOCK_PREFIX + senderId + ":" + receiverId;
        try {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, "1", Duration.ofSeconds(3));
            if (acquired != null) return acquired;
        } catch (Exception ignored) {
        }
        long now = System.currentTimeMillis();
        MessagePair pair = new MessagePair(senderId, receiverId);
        Long existing = fallbackSendLocks.get(pair);
        if (existing != null && existing > now) return false;
        return fallbackSendLocks.put(pair, now + 3000L) == null || (existing != null && existing <= now);
    }

    public void releaseSendLock(Long senderId, Long receiverId) {
        if (senderId == null || receiverId == null) return;
        fallbackSendLocks.remove(new MessagePair(senderId, receiverId));
        try {
            redisTemplate.delete(SEND_LOCK_PREFIX + senderId + ":" + receiverId);
        } catch (Exception ignored) {
        }
    }

    public long getOrLoadFreeSentCount(Long senderId, Long receiverId, LongSupplier dbLoader) {
        if (senderId == null || receiverId == null) return 0L;
        String key = FREE_SENT_PREFIX + senderId + ":" + receiverId;
        try {
            String raw = redisTemplate.opsForValue().get(key);
            if (raw != null) return Long.parseLong(raw);
            long loaded = dbLoader.getAsLong();
            redisTemplate.opsForValue().set(key, String.valueOf(loaded), Duration.ofHours(12));
            fallbackFreeSent.put(new MessagePair(senderId, receiverId), loaded);
            return loaded;
        } catch (Exception ignored) {
        }
        MessagePair pair = new MessagePair(senderId, receiverId);
        Long cached = fallbackFreeSent.get(pair);
        if (cached != null) return cached;
        long loaded = dbLoader.getAsLong();
        fallbackFreeSent.put(pair, loaded);
        return loaded;
    }

    public void incrementFreeSentCount(Long senderId, Long receiverId) {
        if (senderId == null || receiverId == null) return;
        MessagePair pair = new MessagePair(senderId, receiverId);
        fallbackFreeSent.computeIfPresent(pair, (k, v) -> v + 1);
        String key = FREE_SENT_PREFIX + senderId + ":" + receiverId;
        try {
            if (Boolean.TRUE.equals(redisTemplate.hasKey(key))) {
                redisTemplate.opsForValue().increment(key);
                redisTemplate.expire(key, Duration.ofHours(12));
            }
        } catch (Exception ignored) {
        }
    }

    public CachedAuthUser getCachedAuthUser(Long userId) {
        if (userId == null) return null;
        long now = System.currentTimeMillis();
        LocalAuthCache local = localAuthCache.get(userId);
        if (local != null && local.expiresAt() > now) return local.user();
        try {
            String raw = redisTemplate.opsForValue().get(AUTH_USER_PREFIX + userId);
            if (raw != null) {
                String[] parts = raw.split(":");
                if (parts.length >= 2) {
                    int tv = parts.length >= 3 ? parseIntSafe(parts[2], 0) : 0;
                    long createdMs = parts.length >= 4 ? parseLongSafe(parts[3], 0L) : 0L;
                    CachedAuthUser user = new CachedAuthUser(parts[0], parts[1], tv, createdMs);
                    localAuthCache.put(userId, new LocalAuthCache(user, now + 5_000L));
                    return user;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public void cacheAuthUser(Long userId, String status, String role) {
        cacheAuthUser(userId, status, role, 0, 0L);
    }

    public void cacheAuthUser(Long userId, String status, String role, int tokenVersion, long createdAtEpochMs) {
        if (userId == null || status == null || role == null) return;
        CachedAuthUser user = new CachedAuthUser(status, role, tokenVersion, createdAtEpochMs);
        localAuthCache.put(userId, new LocalAuthCache(user, System.currentTimeMillis() + 5_000L));
        try {
            String encoded = status + ":" + role + ":" + tokenVersion + ":" + createdAtEpochMs;
            redisTemplate.opsForValue().set(AUTH_USER_PREFIX + userId, encoded, Duration.ofSeconds(60));
        } catch (Exception ignored) {
        }
    }

    public long getOrLoadBrowseCount(String filterKey, LongSupplier dbCounter) {
        if (filterKey == null || filterKey.isBlank()) return dbCounter.getAsLong();
        long now = System.currentTimeMillis();
        LocalLongCache local = localBrowseCountCache.get(filterKey);
        if (local != null && local.expiresAt() > now) return local.value();
        String redisKey = BROWSE_COUNT_PREFIX + filterKey;
        try {
            String raw = redisTemplate.opsForValue().get(redisKey);
            if (raw != null) {
                long parsed = Long.parseLong(raw);
                localBrowseCountCache.put(filterKey, new LocalLongCache(parsed, now + 15_000L));
                return parsed;
            }
        } catch (Exception ignored) {
        }
        long count = dbCounter.getAsLong();
        if (localBrowseCountCache.size() > 1000) localBrowseCountCache.clear();
        localBrowseCountCache.put(filterKey, new LocalLongCache(count, now + 15_000L));
        try {
            redisTemplate.opsForValue().set(redisKey, String.valueOf(count), Duration.ofSeconds(30));
        } catch (Exception ignored) {
        }
        return count;
    }

    public String getCachedTranslation(String cacheKey) {
        if (cacheKey == null || cacheKey.isBlank()) return null;
        long now = System.currentTimeMillis();
        LocalStringCache local = localTranslationCache.get(cacheKey);
        if (local != null && local.expiresAt() > now) return local.value();
        try {
            String val = redisTemplate.opsForValue().get(TRANSLATE_CACHE_PREFIX + cacheKey);
            if (val != null) {
                if (localTranslationCache.size() > 2000) localTranslationCache.clear();
                localTranslationCache.put(cacheKey, new LocalStringCache(val, now + 10 * 60 * 1000L));
                return val;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public void cacheTranslation(String cacheKey, String translated) {
        if (cacheKey == null || cacheKey.isBlank() || translated == null) return;
        if (localTranslationCache.size() > 2000) localTranslationCache.clear();
        localTranslationCache.put(cacheKey, new LocalStringCache(translated, System.currentTimeMillis() + 10 * 60 * 1000L));
        try {
            redisTemplate.opsForValue().set(TRANSLATE_CACHE_PREFIX + cacheKey, translated, Duration.ofDays(7));
        } catch (Exception ignored) {
        }
    }

    public Map<String, Object> getCachedAdminDashboard() {
        LocalObjectCache cached = localAdminDashboardCache;
        if (cached != null && cached.expiresAt() > System.currentTimeMillis()) {
            return cached.value();
        }
        return null;
    }

    public void cacheAdminDashboard(Map<String, Object> payload) {
        if (payload == null) return;
        localAdminDashboardCache = new LocalObjectCache(payload, System.currentTimeMillis() + 30_000L);
    }

    public void evictAdminDashboard() {
        localAdminDashboardCache = null;
    }

    private static int parseIntSafe(String raw, int fallback) {
        try { return Integer.parseInt(raw); } catch (Exception e) { return fallback; }
    }

    private static long parseLongSafe(String raw, long fallback) {
        try { return Long.parseLong(raw); } catch (Exception e) { return fallback; }
    }

    public void evictAuthUser(Long userId) {
        if (userId == null) return;
        localAuthCache.remove(userId);
        try {
            redisTemplate.delete(AUTH_USER_PREFIX + userId);
        } catch (Exception ignored) {
        }
    }

    public Boolean getCachedFaceVerified(Long userId) {
        if (userId == null) return null;
        long now = System.currentTimeMillis();
        LocalBoolCache local = localFaceVerifiedCache.get(userId);
        if (local != null && local.expiresAt() > now) return local.value();
        try {
            String raw = redisTemplate.opsForValue().get(FACE_VERIFIED_PREFIX + userId);
            if (raw != null) {
                boolean val = "1".equals(raw);
                localFaceVerifiedCache.put(userId, new LocalBoolCache(val, now + 5_000L));
                return val;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public void cacheFaceVerified(Long userId, boolean verified) {
        if (userId == null) return;
        localFaceVerifiedCache.put(userId, new LocalBoolCache(verified, System.currentTimeMillis() + 5_000L));
        try {
            redisTemplate.opsForValue().set(FACE_VERIFIED_PREFIX + userId, verified ? "1" : "0", Duration.ofSeconds(60));
        } catch (Exception ignored) {
        }
    }

    public void evictFaceVerified(Long userId) {
        if (userId == null) return;
        localFaceVerifiedCache.remove(userId);
        try {
            redisTemplate.delete(FACE_VERIFIED_PREFIX + userId);
        } catch (Exception ignored) {
        }
    }

    public boolean shouldSyncLastOnlineDb(Long userId) {
        if (userId == null) return false;
        long now = System.currentTimeMillis();
        Long last = lastOnlineDbSync.get(userId);
        if (last != null && now - last < 120_000L) return false;
        lastOnlineDbSync.put(userId, now);
        return true;
    }

    public void incrementMetric(String metricKey) {
        fallbackMetrics.computeIfAbsent(metricKey, k -> new AtomicLong(0)).incrementAndGet();
        try {
            redisTemplate.opsForValue().increment(METRIC_PREFIX + metricKey);
        } catch (Exception ignored) {
        }
    }

    public long getMetric(String metricKey, long seedBaseline) {
        try {
            String val = redisTemplate.opsForValue().get(METRIC_PREFIX + metricKey);
            if (val != null) {
                return seedBaseline + Long.parseLong(val);
            }
            return seedBaseline;
        } catch (Exception e) {
            AtomicLong counter = fallbackMetrics.get(metricKey);
            return counter != null ? counter.get() : seedBaseline;
        }
    }
}
