package com.vietfriendly.db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * 100K DAU chat scalability migration:
 * 1. Denormalized per-participant unread counters on conversations (eliminates GROUP BY scans on messages).
 * 2. Covering composite indexes for UNION ALL inbox queries, cursor-based message pagination, and free-quota checks.
 */
public class V10__ChatScale100kDau extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        try (Statement stmt = connection.createStatement()) {
            boolean addedUnread = false;
            if (!hasColumn(connection, "conversations", "unread_count_a")) {
                stmt.execute("ALTER TABLE conversations ADD COLUMN unread_count_a INT NOT NULL DEFAULT 0");
                addedUnread = true;
            }
            if (!hasColumn(connection, "conversations", "unread_count_b")) {
                stmt.execute("ALTER TABLE conversations ADD COLUMN unread_count_b INT NOT NULL DEFAULT 0");
                addedUnread = true;
            }

            if (addedUnread
                    && hasColumn(connection, "conversations", "user_a_id")
                    && hasColumn(connection, "conversations", "user_b_id")
                    && hasColumn(connection, "messages", "conversation_id")
                    && hasColumn(connection, "messages", "receiver_id")
                    && hasColumn(connection, "messages", "read_at")) {
                stmt.execute("""
                        UPDATE conversations c
                        SET unread_count_a = (
                                SELECT COUNT(*) FROM messages m
                                WHERE m.conversation_id = c.id AND m.receiver_id = c.user_a_id AND m.read_at IS NULL
                            ),
                            unread_count_b = (
                                SELECT COUNT(*) FROM messages m
                                WHERE m.conversation_id = c.id AND m.receiver_id = c.user_b_id AND m.read_at IS NULL
                            )
                        """);
            }

            if (hasColumn(connection, "conversations", "user_a_id")
                    && hasColumn(connection, "conversations", "last_message_at")
                    && !hasIndex(connection, "conversations", "idx_conv_user_a_time")) {
                stmt.execute("CREATE INDEX idx_conv_user_a_time ON conversations (user_a_id, last_message_at, id)");
            }
            if (hasColumn(connection, "conversations", "user_b_id")
                    && hasColumn(connection, "conversations", "last_message_at")
                    && !hasIndex(connection, "conversations", "idx_conv_user_b_time")) {
                stmt.execute("CREATE INDEX idx_conv_user_b_time ON conversations (user_b_id, last_message_at, id)");
            }
            if (hasColumn(connection, "messages", "conversation_id")
                    && !hasIndex(connection, "messages", "idx_msg_conv_id")) {
                stmt.execute("CREATE INDEX idx_msg_conv_id ON messages (conversation_id, id)");
            }
            if (hasColumn(connection, "messages", "sender_id")
                    && hasColumn(connection, "messages", "receiver_id")
                    && hasColumn(connection, "messages", "sender_was_vip")
                    && !hasIndex(connection, "messages", "idx_msg_free_quota")) {
                stmt.execute("CREATE INDEX idx_msg_free_quota ON messages (sender_id, receiver_id, sender_was_vip)");
            }
        }
    }

    private boolean hasColumn(Connection connection, String table, String column) throws Exception {
        DatabaseMetaData meta = connection.getMetaData();
        String catalog = connection.getCatalog();
        if (checkColumn(meta, catalog, table, column)) return true;
        return checkColumn(meta, catalog, table.toUpperCase(), column.toUpperCase());
    }

    private boolean checkColumn(DatabaseMetaData meta, String catalog, String table, String column) throws Exception {
        try (ResultSet rs = meta.getColumns(catalog, null, table, column)) {
            return rs.next();
        }
    }

    private boolean hasIndex(Connection connection, String table, String indexName) throws Exception {
        DatabaseMetaData meta = connection.getMetaData();
        String catalog = connection.getCatalog();
        if (checkIndex(meta, catalog, table, indexName)) return true;
        return checkIndex(meta, catalog, table.toUpperCase(), indexName);
    }

    private boolean checkIndex(DatabaseMetaData meta, String catalog, String table, String indexName) throws Exception {
        try (ResultSet rs = meta.getIndexInfo(catalog, null, table, false, false)) {
            while (rs.next()) {
                String name = rs.getString("INDEX_NAME");
                if (name != null && name.equalsIgnoreCase(indexName)) {
                    return true;
                }
            }
            return false;
        }
    }
}
