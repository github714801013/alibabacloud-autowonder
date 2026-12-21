package com.aliyun.autowonder.runtimeinstance;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

/** Read-only information_schema probe, following the existing V037 startup capability pattern.
 * Independent of V037's databaseId: legacy methods never reference these new columns.
 * A failed/partial probe disables managed mode without preventing legacy DAO use.
 */
public final class ManagedSchemaCapability {
    private record Column(String table, String name, String type, boolean nullable) {}
    private record Index(String table, String name, boolean unique, List<String> columns) {}
    private static final List<Column> COLUMNS = List.of(
        new Column("runtime_instance", "id", "bigint unsigned", false),
        new Column("runtime_instance", "workspace_id", "bigint unsigned", false),
        new Column("runtime_instance", "installation_id", "varchar(128)", false),
        new Column("runtime_instance", "display_name", "varchar(128)", true),
        new Column("runtime_instance", "credential_ref", "text", true),
        new Column("runtime_instance", "bootstrap_manifest", "json", true),
        new Column("runtime_instance", "workspace_authorization", "json", true),
        new Column("runtime_instance", "desired_release", "varchar(256)", true),
        new Column("runtime_instance", "observed_release", "varchar(256)", true),
        new Column("runtime_instance", "manager_epoch", "bigint", false),
        new Column("runtime_instance", "desired_revision", "bigint", false),
        new Column("runtime_instance", "observed_revision", "bigint", false),
        new Column("runtime_instance", "commit_revision", "bigint", false),
        new Column("runtime_instance", "admission_state", "varchar(32)", false),
        new Column("runtime_instance", "lifecycle_state", "varchar(32)", false),
        new Column("runtime_instance", "active_operation_id", "bigint unsigned", true),
        new Column("runtime_instance", "last_seen", "datetime(3)", true),
        new Column("runtime_instance", "capabilities", "json", true),
        new Column("runtime_instance", "resource_summary", "json", true),
        new Column("runtime_instance", "gmt_create", "datetime(3)", false),
        new Column("runtime_instance", "gmt_modified", "datetime(3)", false),
        new Column("runtime_instance_operation", "id", "bigint unsigned", false),
        new Column("runtime_instance_operation", "workspace_id", "bigint unsigned", false),
        new Column("runtime_instance_operation", "runtime_instance_id", "bigint unsigned", false),
        new Column("runtime_instance_operation", "request_id", "varchar(128)", false),
        new Column("runtime_instance_operation", "operation_type", "varchar(32)", false),
        new Column("runtime_instance_operation", "target_release", "varchar(256)", true),
        new Column("runtime_instance_operation", "target_digest", "varchar(256)", false),
        new Column("runtime_instance_operation", "phase", "varchar(32)", false),
        new Column("runtime_instance_operation", "op_version", "bigint", false),
        new Column("runtime_instance_operation", "receipt", "json", true),
        new Column("runtime_instance_operation", "frozen_inventory", "json", false),
        new Column("runtime_instance_operation", "finished_at", "datetime(3)", true),
        new Column("runtime_instance_operation", "gmt_create", "datetime(3)", false),
        new Column("runtime_instance_operation", "gmt_modified", "datetime(3)", false),
        new Column("executor", "runtime_binding_request_id", "varchar(128)", true),
        new Column("executor", "runtime_binding_request_sha256", "varchar(64)", true),
        new Column("dispatch", "execution_authority", "json", true),
        new Column("agent_conversation_turn", "execution_authority", "json", true),
        new Column("agent_conversation_turn", "managed_receipt", "json", true),
        new Column("delivery_external_operation", "managed_owner", "json", true),
        new Column("memory_store", "maintenance_managed_owner", "json", true),
        new Column("memory_import_snapshot", "managed_claim_owner", "json", true),
        new Column("memory_import_snapshot", "managed_claim_dispatch_id", "bigint unsigned", true),
        new Column("dispatch_result_decision", "managed_origin", "json", true),
        new Column("debug_log", "managed_storage", "json", true),
        new Column("agent_conversation_turn_event", "managed_origin_sha256", "char(64)", true),
        new Column("agent_conversation_elicitation", "managed_origin_sha256", "char(64)", true),
        new Column("executor", "runtime_instance_id", "bigint", true),
        new Column("executor", "management_mode", "varchar(16)", true),
        new Column("executor", "provider_id", "varchar(128)", true),
        new Column("executor", "provider_identity", "json", true),
        new Column("executor", "desired_state", "varchar(32)", true),
        new Column("executor", "observed_config_version", "bigint", true),
        new Column("executor", "worker_generation", "bigint", true),
        new Column("dispatch", "execution_epoch", "bigint", true),
        new Column("dispatch", "owner_worker_generation", "bigint", true),
        new Column("dispatch", "lease_expires_at", "datetime(3)", true),
        new Column("dispatch", "provider_config_snapshot", "json", true),
        new Column("agent_conversation", "session_ref", "json", true),
        new Column("agent_conversation", "session_ref_version", "int", true),
        new Column("agent_conversation", "session_config_revision", "bigint", true),
        new Column("agent_conversation_turn", "owner_executor_id", "bigint", true),
        new Column("agent_conversation_turn", "execution_epoch", "bigint", true),
        new Column("agent_conversation_turn", "owner_worker_generation", "bigint", true),
        new Column("agent_conversation_turn", "lease_expires_at", "datetime(3)", true),
        new Column("agent_conversation_turn", "provider_config_snapshot", "json", true)
    );
    private static final List<Index> INDEXES = List.of(
        new Index("runtime_instance", "PRIMARY", true, List.of("id")),
        new Index("runtime_instance_operation", "PRIMARY", true, List.of("id")),
        new Index("runtime_instance", "uk_runtime_installation", true, List.of("workspace_id","installation_id")),
        new Index("runtime_instance", "idx_runtime_workspace", false, List.of("workspace_id","id")),
        new Index("runtime_instance", "idx_runtime_status", false, List.of("workspace_id","lifecycle_state","id")),
        new Index("runtime_instance_operation", "uk_runtime_request", true, List.of("workspace_id","runtime_instance_id","request_id")),
        new Index("runtime_instance_operation", "idx_runtime_operation", false, List.of("workspace_id","runtime_instance_id","id")),
        new Index("runtime_instance_operation", "idx_runtime_retention", false, List.of("workspace_id","finished_at","id")),
        new Index("runtime_instance_operation", "idx_runtime_repair_release", false, List.of("workspace_id","runtime_instance_id","operation_type","phase","id")),
        new Index("artifact", "idx_artifact_tenant_oss_ref", false, List.of("tenant_id","oss_ref")),
        new Index("memory_import_snapshot", "idx_memory_import_managed_claim", false, List.of("tenant_id","managed_claim_dispatch_id")),
        new Index("executor", "uk_runtime_binding_request", true, List.of("tenant_id","runtime_instance_id","runtime_binding_request_id")),
        new Index("executor", "idx_executor_runtime", false, List.of("tenant_id","runtime_instance_id","id")),
        new Index("dispatch", "idx_dispatch_managed_active", false, List.of("tenant_id","executor_id","status","lease_expires_at","id")),
        new Index("agent_conversation_turn", "idx_turn_managed_active", false, List.of("tenant_id","owner_executor_id","status","lease_expires_at","id"))
    );
    public boolean detect(DataSource source) {
        try (Connection c = source.getConnection()) {
            if (c.getCatalog() == null || c.getCatalog().isBlank()) return false;
            Map<String, Column> actualColumns = new HashMap<>();
            try (PreparedStatement q = c.prepareStatement("""
                SELECT TABLE_NAME,COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,EXTRA,COLLATION_NAME FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA=? AND TABLE_NAME IN ('runtime_instance','runtime_instance_operation','executor','dispatch','agent_conversation','agent_conversation_turn','delivery_external_operation','memory_store','memory_import_snapshot','dispatch_result_decision','debug_log','agent_conversation_turn_event','agent_conversation_elicitation')
                """)) {
                q.setQueryTimeout(5); q.setString(1,c.getCatalog());
                try (ResultSet r=q.executeQuery()) {
                    while(r.next()) {
                        String table=r.getString(1), name=r.getString(2);
                        if (table.equals("executor") && name.equals("runtime_binding_request_id") && !"ascii_bin".equals(r.getString(6))) return false;
                        if (table.equals("memory_import_snapshot") && name.equals("managed_claim_dispatch_id") && !r.getString(5).contains("VIRTUAL GENERATED")) return false;
                        actualColumns.put(table+"."+name,new Column(table,name,normalizeType(r.getString(3)),r.getString(4).equals("YES")));
                        if ((table.equals("runtime_instance") || table.equals("runtime_instance_operation")) && name.equals("id") && !r.getString(5).contains("auto_increment")) return false;
                        if ((table.equals("runtime_instance") && name.equals("installation_id") || table.equals("runtime_instance_operation") && name.equals("request_id")) && !"utf8mb4_0900_bin".equals(r.getString(6))) return false;
                    }
                }
            }
            for(Column required:COLUMNS) if(!required.equals(actualColumns.get(required.table()+"."+required.name()))) return false;
            Map<String,List<String>> columns=new HashMap<>(); Map<String,Boolean> unique=new HashMap<>();
            try(PreparedStatement q=c.prepareStatement("""
                SELECT TABLE_NAME,INDEX_NAME,COLUMN_NAME,NON_UNIQUE FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA=? AND TABLE_NAME IN ('runtime_instance','runtime_instance_operation','executor','dispatch','agent_conversation_turn','artifact','memory_import_snapshot')
                ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX
                """)) {
                q.setQueryTimeout(5);q.setString(1,c.getCatalog());
                try(ResultSet r=q.executeQuery()) { while(r.next()) {
                    String key=r.getString(1)+"."+r.getString(2);
                    columns.computeIfAbsent(key,k->new ArrayList<>()).add(r.getString(3)); unique.put(key,r.getInt(4)==0);
                } }
            }
            for(Index required:INDEXES) {
                String key=required.table()+"."+required.name();
                if(!required.columns().equals(columns.get(key)) || !Objects.equals(required.unique(),unique.get(key))) return false;
            }
            return true;
        } catch(SQLException e) { return false; }
    }
    /** OceanBase 等 MySQL 兼容库的 COLUMN_TYPE 会保留整数显示宽度；归一化时保留 unsigned 等语义。 */
    private static String normalizeType(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("^(bigint|int|tinyint)\\s*\\(\\d+\\)(?=\\s|$)", "$1");
    }
}
