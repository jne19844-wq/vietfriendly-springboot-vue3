package com.vietfriendly.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vietfriendly.config.SocialLoginProperties;
import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.dto.SocialDtos;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.service.SocialProviderClient.Identity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

@Service
public class SocialLoginFlow {
    private static final Logger LOG = LoggerFactory.getLogger(SocialLoginFlow.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PREFIX = "vf:social:";
    private static final Duration TTL = Duration.ofMinutes(10);
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final SocialLoginProperties settings;
    private final SocialProviderClient client;
    private final SocialAccountService accounts;

    private record Attempt(String nonce, String verifier, String proof) {}
    private record Pending(Identity identity, String action) {}

    public SocialLoginFlow(StringRedisTemplate redis, ObjectMapper json, SocialLoginProperties settings,
                           SocialProviderClient client, SocialAccountService accounts) {
        this.redis = redis;
        this.json = json;
        this.settings = settings;
        this.client = client;
        this.accounts = accounts;
    }

    public Map<String, Object> providers() {
        return Map.of("google", settings.enabled("google"), "apple", settings.enabled("apple"),
                "origin", settings.baseUrl());
    }

    public Map<String, String> start(String provider) {
        if (!settings.enabled(provider)) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "SOCIAL_DISABLED", "此登录方式尚未配置，请使用邮箱登录。");
        }
        String state = random();
        Attempt attempt = new Attempt(random(), random(), random());
        put("state:" + provider + ":" + state, attempt, TTL);
        return Map.of("url", client.authorizationUrl(provider, state, attempt.nonce(), attempt.verifier()),
                "proof", attempt.proof());
    }

    // Only a short-lived ticket travels through the redirect. It also needs the initiating tab's proof.
    public String callback(String provider, String state, String code, String error) {
        String login = settings.baseUrl() + "/login#";
        if (state == null || !state.matches(SocialDtos.OPAQUE)) return login + "social-error=expired";
        try {
            Attempt attempt = take("state:" + provider + ":" + state, Attempt.class);
            if (error != null || code == null || code.isBlank() || code.length() > 4096) {
                return login + ("access_denied".equals(error) || "user_cancelled_authorize".equals(error)
                        ? "social-error=cancelled" : "social-error=failed");
            }
            Identity identity = client.exchange(provider, code, attempt.nonce(), attempt.verifier());
            String ticket = random();
            put("ticket:" + ticket + ":" + attempt.proof(), identity, Duration.ofMinutes(2));
            return login + "social=" + ticket;
        } catch (BusinessException ex) {
            return login + "social-error=expired";
        } catch (Exception ex) {
            // Provider errors can contain credentials. Do not forward or log their contents.
            LOG.warn("{} login failed ({})", provider, ex.getClass().getSimpleName());
            return login + "social-error=failed";
        }
    }

    public Object exchange(SocialDtos.Exchange req) {
        Identity identity = take("ticket:" + req.ticket() + ":" + req.proof(), Identity.class);
        var session = accounts.login(identity);
        if (session.isPresent()) return session.get();
        String next = accounts.needsLink(identity) ? "link" : "register";
        String token = random();
        put("pending:" + token, new Pending(identity, next), TTL);
        return new SocialDtos.Next(next, token, identity.provider(), identity.email(), identity.name());
    }

    public AuthDtos.AuthResponse register(SocialDtos.Register req) {
        String key = "pending:" + req.pendingToken();
        var pending = pending(key, "register");
        var result = accounts.register(pending.identity(), req);
        redis.delete(PREFIX + key);
        return result;
    }

    public AuthDtos.AuthResponse link(SocialDtos.Link req) {
        String key = "pending:" + req.pendingToken();
        var pending = pending(key, "link");
        String tries = PREFIX + "tries:" + req.pendingToken();
        Long count = redis.opsForValue().increment(tries);
        if (count != null && count == 1) redis.expire(tries, TTL);
        if (count == null || count > 5) {
            redis.delete(PREFIX + key);
            throw expired();
        }
        var result = accounts.link(pending.identity(), req.password());
        redis.delete(PREFIX + key);
        return result;
    }

    private Pending pending(String key, String expected) {
        Pending pending = read(redis.opsForValue().get(PREFIX + key), Pending.class);
        if (!expected.equals(pending.action())) throw expired();
        return pending;
    }

    private <T> T take(String key, Class<T> type) {
        return read(redis.opsForValue().getAndDelete(PREFIX + key), type);
    }

    private <T> T read(String raw, Class<T> type) {
        if (raw == null) throw expired();
        try {
            return json.readValue(raw, type);
        } catch (JsonProcessingException invalid) {
            throw expired();
        }
    }

    private void put(String key, Object value, Duration ttl) {
        try {
            redis.opsForValue().set(PREFIX + key, json.writeValueAsString(value), ttl);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Cannot encode social login request");
        }
    }

    private static BusinessException expired() {
        return new BusinessException(HttpStatus.UNAUTHORIZED, "SOCIAL_EXPIRED", "本次授权已过期，请重新登录。");
    }

    private static String random() {
        byte[] data = new byte[32];
        RANDOM.nextBytes(data);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }
}
