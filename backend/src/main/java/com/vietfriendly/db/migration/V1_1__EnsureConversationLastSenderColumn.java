package com.vietfriendly.db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * Idempotent schema safeguard for pre-Flyway databases baselined at V1:
 * ensures conversations.last_sender_id exists for strict alternating mutual-round counting.
 */
public class V1_1__EnsureConversationLastSenderColumn extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        if (hasColumn(connection, "conversations", "last_sender_id")) {
            return;
        }
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("ALTER TABLE conversations ADD COLUMN last_sender_id BIGINT NULL");
        }
    }

    private boolean hasColumn(Connection connection, String table, String column) throws Exception {
        DatabaseMetaData meta = connection.getMetaData();
        String catalog = connection.getCatalog();
        if (checkMeta(meta, catalog, table, column)) {
            return true;
        }
        return checkMeta(meta, catalog, table.toUpperCase(), column.toUpperCase());
    }

    private boolean checkMeta(DatabaseMetaData meta, String catalog, String table, String column) throws Exception {
        try (ResultSet rs = meta.getColumns(catalog, null, table, column)) {
            return rs.next();
        }
    }
}
