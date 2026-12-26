package com.vietfriendly;

import com.vietfriendly.service.RedisCooldownAndPresenceService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class MessageIntervalTest {
    @Test
    void fallbackTimerIsDirectionalAndCanBeAdjustedOrClearedPerRecipient() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForZSet()).thenThrow(new IllegalStateException("offline"));
        var timers = new RedisCooldownAndPresenceService(redis);
        timers.recordFreeSend(1L, 2L);
        assertThat(timers.getCooldownRemainingSec(1L, 2L, 30)).isBetween(28, 30);
        assertThat(timers.getCooldownRemainingSec(1L, 2L, 120)).isBetween(118, 120);
        assertThat(timers.getCooldownRemainingSec(1L, 2L, 0)).isZero();
        assertThat(timers.getCooldownRemainingSec(1L, 3L, 30)).isZero();
        assertThat(timers.getCooldownRemainingSec(2L, 1L, 30)).isZero();
        timers.recordFreeSend(1L, 3L);
        timers.clearCooldown(1L, 2L);
        assertThat(timers.getCooldownRemainingSec(1L, 2L, 30)).isZero();
        assertThat(timers.getCooldownRemainingSec(1L, 3L, 30)).isPositive();
        timers.clearCooldown(1L);
        assertThat(timers.getCooldownRemainingSec(1L, 3L, 30)).isZero();
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisUsesSenderAndRecipientAndExpiresPastSends() {
        var redis = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> timestamps = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(timestamps);
        var timers = new RedisCooldownAndPresenceService(redis);
        timers.recordFreeSend(1L, 2L);
        verify(timestamps).add(eq("vf:cooldown:peers:1"), eq("2"), anyDouble());
        var otherNode = new RedisCooldownAndPresenceService(redis);
        when(timestamps.score("vf:cooldown:peers:1", "2")).thenReturn(System.currentTimeMillis() - 15000d);
        assertThat(otherNode.getCooldownRemainingSec(1L, 2L, 30)).isBetween(13, 15);
        assertThat(otherNode.getCooldownRemainingSec(1L, 2L, 10)).isZero();
        assertThat(otherNode.getCooldownRemainingSec(1L, 3L, 30)).isZero();
        assertThat(otherNode.getCooldownRemainingSec(2L, 1L, 30)).isZero();
    }
}
