package com.vietfriendly.service;

import com.vietfriendly.exception.BusinessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Redis ZSET sliding-window rate limiter and login brute-force lockout guard
 * (with thread-safe in-memory sliding-window fallback when local Redis is offline).
 */
@Service
public class RateLimitService {

    private static final String RL_PREFIX = "vf:rl:sw:";
    private static final String LOGIN_FAIL_PREFIX = "vf:login_fail:";
    private static final String LOGIN_LOCK_PREFIX = "vf:login_lock:";

    public static final int MAX_LOGIN_FAILURES = 5;
    public static final int LOGIN_LOCK_SECONDS = 15 * 60;

    public record RateLimitDecision(boolean allowed, int limit, int remaining, long retryAfterSec) {}

    private record WindowBucket(AtomicLong count, long expiresAt) {}

    private final StringRedisTemplate redisTemplate;
    private final Map<String, Deque<Long>> localSlidingWindows = new ConcurrentHashMap<>();
    private final Map<String, WindowBucket> localFailBuckets = new ConcurrentHashMap<>();
    private final Map<String, Long> localLocks = new ConcurrentHashMap<>();

    public RateLimitService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public RateLimitDecision evaluateSlidingWindow(String scope, String subject, int maxRequests, int windowSeconds) {
        if (maxRequests <= 0 || windowSeconds <= 0 || subject == null || subject.isBlank()) {
            return new RateLimitDecision(true, maxRequests, maxRequests, 0);
        }
        String norm = subject.trim().toLowerCase(Locale.ROOT);
        String key = RL_PREFIX + scope + ":" + norm;
        long nowMs = System.currentTimeMillis();
        long windowMs = windowSeconds * 1000L;
        long cutoffMs = nowMs - windowMs;

        try {
            var zset = redisTemplate.opsForZSet();
            zset.removeRangeByScore(key, 0, cutoffMs);
            Long current = zset.zCard(key);
            if (current != null) {
                if (current >= maxRequests) {
                    var oldest = zset.rangeWithScores(key, 0, 0);
                    long retrySec = windowSeconds;
                    if (oldest != null && !oldest.isEmpty()) {
                        Double score = oldest.iterator().next().getScore();
                        if (score != null) {
                            retrySec = Math.max(1L, (score.longValue() + windowMs - nowMs + 999L) / 1000L);
                        }
                    }
                    return new RateLimitDecision(false, maxRequests, 0, retrySec);
                }
                String member = nowMs + ":" + UUID.randomUUID().toString().substring(0, 8);
                zset.add(key, member, nowMs);
                redisTemplate.expire(key, Duration.ofSeconds(windowSeconds + 1L));
                int remaining = (int) Math.max(0L, maxRequests - (current + 1L));
                return new RateLimitDecision(true, maxRequests, remaining, 0);
            }
        } catch (Exception ignored) {
        }

        // Thread-safe local sliding-window fallback
        Deque<Long> deque = localSlidingWindows.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            while (!deque.isEmpty() && deque.peekFirst() <= cutoffMs) {
                deque.pollFirst();
            }
            if (deque.size() >= maxRequests) {
                long oldestMs = deque.peekFirst() != null ? deque.peekFirst() : nowMs;
                long retrySec = Math.max(1L, (oldestMs + windowMs - nowMs + 999L) / 1000L);
                return new RateLimitDecision(false, maxRequests, 0, retrySec);
            }
            deque.addLast(nowMs);
            int remaining = Math.max(0, maxRequests - deque.size());
            return new RateLimitDecision(true, maxRequests, remaining, 0);
        }
    }

    public boolean tryAcquire(String scope, String subject, int maxRequests, int windowSeconds) {
        return evaluateSlidingWindow(scope, subject, maxRequests, windowSeconds).allowed();
    }

    public void enforceLimit(String scope, String subject, int maxRequests, int windowSeconds, String code, String message) {
        RateLimitDecision decision = evaluateSlidingWindow(scope, subject, maxRequests, windowSeconds);
        if (!decision.allowed()) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, code, message,
                    Map.of("retryAfterSec", decision.retryAfterSec()));
        }
    }

    public void assertLoginNotLocked(String email) {
        if (email == null || email.isBlank()) return;
        String norm = email.trim().toLowerCase(Locale.ROOT);
        String lockKey = LOGIN_LOCK_PREFIX + norm;
        try {
            Long ttl = redisTemplate.getExpire(lockKey);
            if (ttl != null && ttl > 0) {
                throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_LOCKED",
                        "密码错误次数过多，账号已临时锁定，请 " + Math.max(1, (ttl + 59) / 60) + " 分钟后再试");
            }
        } catch (BusinessException be) {
            throw be;
        } catch (Exception ignored) {
        }
        Long localUntil = localLocks.get(norm);
        if (localUntil != null && localUntil > System.currentTimeMillis()) {
            long mins = Math.max(1, (localUntil - System.currentTimeMillis() + 59_999) / 60_000);
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_LOCKED",
                    "密码错误次数过多，账号已临时锁定，请 " + mins + " 分钟后再试");
        }
    }

    public void recordLoginFailure(String email) {
        if (email == null || email.isBlank()) return;
        String norm = email.trim().toLowerCase(Locale.ROOT);
        String failKey = LOGIN_FAIL_PREFIX + norm;
        String lockKey = LOGIN_LOCK_PREFIX + norm;
        long failures = -1;
        try {
            Long count = redisTemplate.opsForValue().increment(failKey);
            if (count != null) {
                if (count == 1L) {
                    redisTemplate.expire(failKey, Duration.ofSeconds(LOGIN_LOCK_SECONDS));
                }
                failures = count;
                if (failures >= MAX_LOGIN_FAILURES) {
                    redisTemplate.opsForValue().set(lockKey, "1", Duration.ofSeconds(LOGIN_LOCK_SECONDS));
                    redisTemplate.delete(failKey);
                }
            }
        } catch (Exception ignored) {
        }
        if (failures < 0) {
            long now = System.currentTimeMillis();
            WindowBucket bucket = localFailBuckets.compute(failKey, (k, existing) -> {
                if (existing == null || existing.expiresAt() <= now) {
                    return new WindowBucket(new AtomicLong(1L), now + LOGIN_LOCK_SECONDS * 1000L);
                }
                existing.count().incrementAndGet();
                return existing;
            });
            if (bucket.count().get() >= MAX_LOGIN_FAILURES) {
                localLocks.put(norm, now + LOGIN_LOCK_SECONDS * 1000L);
                localFailBuckets.remove(failKey);
            }
        }
    }

    public void clearLoginFailures(String email) {
        if (email == null || email.isBlank()) return;
        String norm = email.trim().toLowerCase(Locale.ROOT);
        localFailBuckets.remove(LOGIN_FAIL_PREFIX + norm);
        localLocks.remove(norm);
        try {
            redisTemplate.delete(LOGIN_FAIL_PREFIX + norm);
            redisTemplate.delete(LOGIN_LOCK_PREFIX + norm);
        } catch (Exception ignored) {
        }
    }

    @Scheduled(fixedDelay = 300000)
    public void cleanupExpired() {
        long now = System.currentTimeMillis();
        localFailBuckets.values().removeIf(b -> b.expiresAt() <= now);
        localLocks.values().removeIf(exp -> exp <= now);
        long maxAgeCutoff = now - 3600_000L;
        localSlidingWindows.entrySet().removeIf(entry -> {
            Deque<Long> q = entry.getValue();
            synchronized (q) {
                while (!q.isEmpty() && q.peekFirst() <= maxAgeCutoff) q.pollFirst();
                return q.isEmpty();
            }
        });
    }
}
