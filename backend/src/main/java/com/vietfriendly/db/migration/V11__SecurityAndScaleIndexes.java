package com.vietfriendly.db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * Security & discovery scalability migration:
 * 1. Adds users.token_version for immediate JWT revocation on logout / password change / admin reset.
 * 2. Adds composite index on (nearby_until, nearby_lat_cell, nearby_lon_cell) for bounding-box nearby search.
 */
public class V11__SecurityAndScaleIndexes extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        try (Statement stmt = connection.createStatement()) {
            if (!hasColumn(connection, "users", "token_version")) {
                stmt.execute("ALTER TABLE users ADD COLUMN token_version INT NOT NULL DEFAULT 0");
            }
            if (hasColumn(connection, "users", "nearby_until")
                    && hasColumn(connection, "users", "nearby_lat_cell")
                    && hasColumn(connection, "users", "nearby_lon_cell")
                    && !hasIndex(connection, "users", "idx_users_nearby_cells")) {
                stmt.execute("CREATE INDEX idx_users_nearby_cells ON users (nearby_until, nearby_lat_cell, nearby_lon_cell)");
            }
        }
    }

    private boolean hasColumn(Connection connection, String table, String column) throws Exception {
        DatabaseMetaData meta = connection.getMetaData();
        String catalog = connection.getCatalog();
        return checkColumn(meta, catalog, table, column)
                || checkColumn(meta, catalog, table.toUpperCase(), column.toUpperCase());
    }

    private boolean checkColumn(DatabaseMetaData meta, String catalog, String table, String column) throws Exception {
        try (ResultSet rs = meta.getColumns(catalog, null, table, column)) {
            return rs.next();
        }
    }

    private boolean hasIndex(Connection connection, String table, String indexName) throws Exception {
        DatabaseMetaData meta = connection.getMetaData();
        String catalog = connection.getCatalog();
        return checkIndex(meta, catalog, table, indexName)
                || checkIndex(meta, catalog, table.toUpperCase(), indexName);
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
