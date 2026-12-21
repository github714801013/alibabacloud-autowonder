package com.aliyun.autowonder.runtimeinstance;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

/** Read-only V134 gate used only by cloud provisioning, never by local managed readiness. */
public final class QcaSchemaCapability {
    private record Column(String table, String name, String type, boolean nullable) {}
    private static final List<Column> COLUMNS = List.of(
            new Column("executor", "provider_credential_ref", "text", true),
            new Column("qca_binding_provision", "tenant_id", "bigint", false),
            new Column("qca_binding_provision", "runtime_instance_id", "bigint", false),
            new Column("qca_binding_provision", "request_id", "varchar(128)", false),
            new Column("qca_binding_provision", "request_sha256", "varchar(64)", false),
            new Column("qca_binding_provision", "authority_ref", "varchar(128)", false),
            new Column("qca_binding_provision", "credential_ref", "text", false),
            new Column("qca_binding_provision", "stage", "varchar(32)", false),
            new Column("qca_binding_provision", "claim_owner", "varchar(36)", true),
            new Column("qca_binding_provision", "claim_until", "bigint", false));
    private static final List<String> RETRY_KEY = List.of("tenant_id", "runtime_instance_id", "request_id");

    public boolean detect(DataSource source) {
        if (source == null) return false;
        try (Connection connection = source.getConnection()) {
            String catalog = connection.getCatalog();
            if (catalog == null || catalog.isBlank()) return false;
            String product = connection.getMetaData().getDatabaseProductName();
            if ("MySQL".equalsIgnoreCase(product)) return mysql(connection, catalog);
            // H2 is the existing isolated Java test boundary, not a substitute for MySQL qualification.
            if ("H2".equalsIgnoreCase(product)) return h2(connection, catalog);
            return false;
        } catch (SQLException unavailable) { return false; }
    }

    private boolean mysql(Connection connection, String catalog) throws SQLException {
        Map<String, Column> columns = new HashMap<>();
        try (PreparedStatement query = connection.prepareStatement("""
                SELECT TABLE_NAME,COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,COLLATION_NAME FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA=? AND TABLE_NAME IN ('executor','qca_binding_provision')
                """)) {
            query.setQueryTimeout(5); query.setString(1, catalog);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    String table = rows.getString(1), name = rows.getString(2);
                    columns.put(table + "." + name, new Column(table, name,
                            normalizeType(rows.getString(3)), "YES".equals(rows.getString(4))));
                    if ("qca_binding_provision".equals(table) && "request_id".equals(name)
                            && !"utf8mb4_0900_bin".equals(rows.getString(5))) return false;
                }
            }
        }
        if (!complete(columns)) return false;
        Map<String, List<String>> indexes = new HashMap<>();
        Set<String> partial = new HashSet<>();
        try (PreparedStatement query = connection.prepareStatement("""
                SELECT INDEX_NAME,COLUMN_NAME,SUB_PART FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA=? AND TABLE_NAME='qca_binding_provision' AND NON_UNIQUE=0
                ORDER BY INDEX_NAME,SEQ_IN_INDEX
                """)) {
            query.setQueryTimeout(5); query.setString(1, catalog);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    String name = rows.getString(1);
                    indexes.computeIfAbsent(name, ignored -> new ArrayList<>()).add(rows.getString(2));
                    if (rows.getObject(3) != null) partial.add(name);
                }
            }
        }
        return indexes.entrySet().stream().anyMatch(index -> !partial.contains(index.getKey()) && RETRY_KEY.equals(index.getValue()));
    }

    private boolean h2(Connection connection, String catalog) throws SQLException {
        var metadata = connection.getMetaData();
        String schema = connection.getSchema();
        Map<String, Column> columns = new HashMap<>();
        for (String table : List.of("executor", "qca_binding_provision")) {
            try (ResultSet rows = metadata.getColumns(catalog, schema, table, null)) {
                while (rows.next()) {
                    // JDBC metadata table arguments are patterns: do not accept similarly named tables.
                    if (!table.equals(rows.getString("TABLE_NAME"))) continue;
                    String name = rows.getString("COLUMN_NAME"), type = rows.getString("TYPE_NAME").toLowerCase(Locale.ROOT);
                    if (rows.getInt("DATA_TYPE") == Types.VARCHAR) {
                        // H2 MySQL mode represents TEXT as VARCHAR with its default billion-character size.
                        int size = rows.getInt("COLUMN_SIZE");
                        type = size == 1_000_000_000 ? "text" : "varchar(" + size + ")";
                    } else if (rows.getInt("DATA_TYPE") == Types.CLOB) type = "text";
                    columns.put(table + "." + name, new Column(table, name, type,
                            rows.getInt("NULLABLE") == DatabaseMetaData.columnNullable));
                }
            }
        }
        if (!complete(columns)) return false;
        Map<String, SortedMap<Integer, String>> indexes = new HashMap<>();
        try (ResultSet rows = metadata.getIndexInfo(catalog, schema, "qca_binding_provision", true, false)) {
            while (rows.next()) {
                String name = rows.getString("INDEX_NAME");
                if (name == null || rows.getBoolean("NON_UNIQUE")) continue;
                indexes.computeIfAbsent(name, ignored -> new TreeMap<>())
                        .put(rows.getInt("ORDINAL_POSITION"), rows.getString("COLUMN_NAME"));
            }
        }
        return indexes.values().stream().anyMatch(index -> RETRY_KEY.equals(new ArrayList<>(index.values())));
    }

    private boolean complete(Map<String, Column> columns) {
        return COLUMNS.stream().allMatch(column -> column.equals(columns.get(column.table() + "." + column.name())));
    }

    /** OceanBase 等 MySQL 兼容库的 COLUMN_TYPE 会保留整数显示宽度；归一化时保留 unsigned 等语义。 */
    private static String normalizeType(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("^(bigint|int|tinyint)\\s*\\(\\d+\\)(?=\\s|$)", "$1");
    }
}
