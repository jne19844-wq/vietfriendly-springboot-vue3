package com.vietfriendly.config;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.vietfriendly.service.chat.MongoChatMessageStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;

import java.util.concurrent.TimeUnit;

/**
 * Lazily activates MongoDB only when {@code app.chat.message-store=mongodb}.
 * Default MySQL mode incurs zero Mongo connections or health-check noise.
 */
@Configuration
@ConditionalOnProperty(name = "app.chat.message-store", havingValue = "mongodb")
public class MongoChatConfig {

    @Bean(destroyMethod = "close")
    public MongoClient chatMongoClient(
            @Value("${app.chat.mongodb.uri:mongodb://localhost:27017/vietfriendly_chat}") String uri) {
        ConnectionString cs = new ConnectionString(uri);
        MongoClientSettings settings = MongoClientSettings.builder()
                .applyConnectionString(cs)
                .applyToClusterSettings(b -> b.serverSelectionTimeout(5, TimeUnit.SECONDS))
                .applyToConnectionPoolSettings(b -> b.maxSize(80).minSize(5))
                .build();
        return MongoClients.create(settings);
    }

    @Bean
    public MongoTemplate chatMongoTemplate(
            MongoClient chatMongoClient,
            @Value("${app.chat.mongodb.uri:mongodb://localhost:27017/vietfriendly_chat}") String uri) {
        ConnectionString cs = new ConnectionString(uri);
        String dbName = cs.getDatabase() != null && !cs.getDatabase().isBlank()
                ? cs.getDatabase() : "vietfriendly_chat";
        return new MongoTemplate(new SimpleMongoClientDatabaseFactory(chatMongoClient, dbName));
    }

    @Bean
    public ApplicationRunner mongoChatIndexInitializer(
            MongoChatMessageStore store,
            @Value("${app.chat.mongodb.retention-days:365}") int retentionDays) {
        return args -> store.ensureIndexes(retentionDays);
    }
}
