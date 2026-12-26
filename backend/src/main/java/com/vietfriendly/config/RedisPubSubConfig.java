package com.vietfriendly.config;

import com.vietfriendly.ws.ChatWebSocketHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;

/**
 * Enables horizontal WebSocket scaling across multiple backend nodes via Redis Pub/Sub.
 */
@Configuration
@ConditionalOnBean(RedisConnectionFactory.class)
public class RedisPubSubConfig {

    private static final Logger log = LoggerFactory.getLogger(RedisPubSubConfig.class);

    @Bean
    public RedisMessageListenerContainer chatRedisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            ChatWebSocketHandler chatWebSocketHandler) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.setErrorHandler(err -> log.debug("Redis Pub/Sub listener error (fallback active): {}", err.getMessage()));
        container.addMessageListener(
                (message, pattern) -> chatWebSocketHandler.onRedisBroadcast(new String(message.getBody(), StandardCharsets.UTF_8)),
                new ChannelTopic(ChatWebSocketHandler.CHAT_EVENT_CHANNEL)
        );
        return container;
    }
}
