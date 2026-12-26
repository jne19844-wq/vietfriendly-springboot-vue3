package com.vietfriendly;

import com.vietfriendly.entity.Conversation;
import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserProfile;
import jakarta.persistence.EntityManager;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=jdbc:h2:mem:flyway_verify;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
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
class FlywayMigrationTest {

    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;

    @Test
    void appliesAllMigrationsAndSupportsJpaOperations() {
        List<String> versions = Arrays.stream(flyway.info().applied())
                .map(MigrationInfo::getVersion)
                .map(Object::toString)
                .toList();
        assertThat(versions).containsExactly("1", "1.1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11");

        Integer tokenVersionCol = jdbc.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS " +
                        "WHERE LOWER(TABLE_NAME) = 'users' AND LOWER(COLUMN_NAME) = 'token_version'",
                Integer.class);
        assertThat(tokenVersionCol).isEqualTo(1);

        Integer unreadCols = jdbc.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS " +
                        "WHERE LOWER(TABLE_NAME) = 'conversations' AND LOWER(COLUMN_NAME) IN ('unread_count_a','unread_count_b')",
                Integer.class);
        assertThat(unreadCols).isEqualTo(2);

        Integer v10Indexes = jdbc.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.INDEXES " +
                        "WHERE LOWER(INDEX_NAME) IN ('idx_conv_user_a_time','idx_conv_user_b_time','idx_msg_conv_id','idx_msg_free_quota')",
                Integer.class);
        assertThat(v10Indexes).isGreaterThanOrEqualTo(4);

        Integer mediaTypeCol = jdbc.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS " +
                        "WHERE LOWER(TABLE_NAME) = 'user_photos' AND LOWER(COLUMN_NAME) IN ('media_type','poster_url')",
                Integer.class);
        assertThat(mediaTypeCol).isEqualTo(2);

        Integer lastSenderCol = jdbc.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS " +
                        "WHERE LOWER(TABLE_NAME) = 'conversations' AND LOWER(COLUMN_NAME) = 'last_sender_id'",
                Integer.class);
        assertThat(lastSenderCol).isEqualTo(1);

        Integer v2Indexes = jdbc.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.INDEXES " +
                        "WHERE LOWER(INDEX_NAME) IN ('idx_users_status_online_id','idx_users_status_created_id','idx_profile_specs_filter','idx_msg_media_expiry')",
                Integer.class);
        assertThat(v2Indexes).isGreaterThanOrEqualTo(4);

        // Verify JPA persistence works directly on Flyway-created schema
        User u = new User();
        u.setEmail("flyway_user@demo.com");
        u.setPasswordHash("hash");
        em.persist(u);
        UserProfile p = new UserProfile();
        p.setUser(u);
        p.setUsername("flyway_user");
        p.setNickname("Flyway User");
        p.setBirthDate(LocalDate.of(1996, 5, 12));
        em.persist(p);

        Conversation c = new Conversation();
        c.setUserAId(u.getId());
        c.setUserBId(u.getId() + 100);
        c.setLastSenderId(u.getId());
        c.setLastMessagePreview("hello from flyway schema");
        em.persist(c);
        em.flush();
        em.clear();

        Conversation reloaded = em.find(Conversation.class, c.getId());
        assertThat(reloaded).isNotNull();
        assertThat(reloaded.getLastSenderId()).isEqualTo(u.getId());
    }

    @Test
    void upgradesPreFlywayLegacySchemaViaBaselineAndV1_1Migration() throws Exception {
        String url = "jdbc:h2:mem:legacy_upgrade;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        try (Connection conn = DriverManager.getConnection(url, "sa", "");
             Statement stmt = conn.createStatement()) {
            // Simulate existing pre-Flyway DB missing conversations.last_sender_id
            stmt.execute("CREATE TABLE users (id BIGINT AUTO_INCREMENT PRIMARY KEY, status VARCHAR(20), last_online_at DATETIME, created_at DATETIME)");
            stmt.execute("CREATE TABLE user_profiles (user_id BIGINT PRIMARY KEY, city VARCHAR(64), gender VARCHAR(24), has_children TINYINT(1), height_cm INT, weight_kg INT)");
            stmt.execute("CREATE TABLE user_photos (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT NOT NULL, url VARCHAR(500) NOT NULL, is_primary TINYINT(1) NOT NULL DEFAULT 0)");
            stmt.execute("CREATE TABLE conversations (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_a_id BIGINT, user_b_id BIGINT, last_message_preview VARCHAR(300))");
            stmt.execute("CREATE TABLE messages (id BIGINT AUTO_INCREMENT PRIMARY KEY, media_expires_at DATETIME)");
        }

        Flyway legacyFlyway = Flyway.configure()
                .dataSource(url, "sa", "")
                .baselineOnMigrate(true)
                .baselineVersion("1")
                .locations("classpath:db/migration", "classpath:com/vietfriendly/db/migration")
                .load();

        var result = legacyFlyway.migrate();
        assertThat(result.migrationsExecuted).isEqualTo(11); // V1.1 through V11

        try (Connection conn = DriverManager.getConnection(url, "sa", "");
             var rs = conn.getMetaData().getColumns(null, null, "conversations", "last_sender_id")) {
            assertThat(rs.next()).isTrue();
        }
    }
}
