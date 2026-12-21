package com.aliyun.autowonder.runtimeinstance;

import com.aliyun.autowonder.executor.ExecutorDO;
import com.aliyun.autowonder.executor.ExecutorDao;
import com.aliyun.autowonder.dispatch.*;
import com.aliyun.autowonder.conversation.*;
import org.apache.ibatis.session.*;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.core.io.*;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.MySQLContainer;
import java.nio.file.*;
import java.sql.*;
import java.util.Date;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.GZIPInputStream;
import static org.junit.jupiter.api.Assertions.*;

/** Required real-MySQL gate: failure to start Docker is a failure, never a skipped PASS. */
class ManagedPersistenceRoundTripTest {
    private DriverManagerDataSource db;
    private SqlSessionFactory factory;
    private Long raceOperationId;
    private final Date lease = new Date(1800000000123L);

    @Test void fullV081MigrationLegacyRoundTripManagedReloadConcurrentCasAndIndexedScans() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                org.testcontainers.DockerClientFactory.instance().isDockerAvailable(),
                "Docker is required for real MySQL 8.4.4 integration semantics");
        try (var mysql = new MySQLContainer<>(org.testcontainers.utility.DockerImageName.parse(System.getProperty("managed.mysql.image", "mysql:8.4.4")).asCompatibleSubstituteFor("mysql")).withDatabaseName("p1_foundation")
                .withUsername("test").withPassword("test")
                .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(768L * 1024 * 1024).withNanoCPUs(1000000000L))) {
            mysql.start();
            db = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            byte[] baseline;
            try (var in = new GZIPInputStream(getClass().getResourceAsStream("/runtime-managed/v081-schema.sql.gz"))) { baseline = in.readAllBytes(); }
            assertEquals("4a3b1f7d766ed3b7171e25ac8c38e90cf107e26682cd16834fd6bac12a6f7e84", java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(baseline)));
            script(baseline);
            factory = factory();
            assertFalse(new ManagedSchemaCapability().detect(db));
            legacyRoundTrip();
            byte[] foundation = Files.readAllBytes(Path.of("docs/migration/V135__runtime_instance_foundation.sql"));
            script(foundation); script(foundation);
            script(
                    Files.readAllBytes(
                            Path.of("docs/migration/V138__runtime_instance_control.sql")));
            byte[] identityMigration=Files.readAllBytes(Path.of("docs/migration/V158__provider_binding_identity.sql"));
            script(identityMigration);script(identityMigration);
            for (String migration : List.of("V140__execution_authority.sql",
                    "V141__managed_external_operation_owner.sql",
                    "V143__managed_memory_continuations.sql",
                    "V146__managed_result_origin.sql",
                    "V150__managed_requirement_reference_index.sql",
                    "V153__managed_debug_storage.sql",
                    "V155__managed_conversation_receipt.sql",
                    "V160__runtime_repair_release_lookup.sql")) {
                script(Files.readAllBytes(Path.of("docs/migration", migration)));
            }
            var gate = new ManagedCompatibilityGate(true, () -> new ManagedSchemaCapability().detect(db), Set.of("v1"));
            assertThrows(ManagedCompatibilityGate.Unavailable.class, () -> gate.requireMode("managed"));
            gate.requireMode(null);
            try (var session = factory.openSession(true)) {
                assertEquals("old-token", session.getMapper(ExecutorDao.class).findById(10001L).getTokenRef());
            }
            script(Files.readAllBytes(Path.of("docs/migration/V161__runtime_binding_request_identity.sql")));
            gate.requireMode("managed");
            assertTrue(new ManagedSchemaCapability().detect(db), "Qualified local schema must not require QCA credential migration");
            assertFalse(new QcaSchemaCapability().detect(db));
            byte[] qcaMigration=Files.readAllBytes(Path.of("docs/migration/V134__qca_binding_credentials.sql"));
            script(qcaMigration);script(qcaMigration);
            assertTrue(new ManagedSchemaCapability().detect(db));
            assertTrue(new QcaSchemaCapability().detect(db));
            factory = factory(); // Fresh mapper/session after migration.
            try (var s=factory.openSession(true)) {
                assertNull(s.getMapper(DispatchDao.class).findManagedById(7L,10000L).getExecutionEpoch());
                assertNull(s.getMapper(AgentConversationDao.class).findManagedById(7L,10000L).getSessionRef());
                assertNull(s.getMapper(AgentConversationTurnDao.class).findManagedById(7L,10000L).getOwnerExecutorId());
            }
            managedRoundTrip();
            concurrentCas();
            indexedQueries();
            // Partial capability must close managed only; legacy remains usable.
            sql("ALTER TABLE executor DROP COLUMN desired_state");
            assertFalse(new ManagedSchemaCapability().detect(db));
            try (var s = factory.openSession(true)) { assertEquals("old-token", s.getMapper(ExecutorDao.class).findById(10001L).getTokenRef()); }
        }
    }
    @Test void qualifiedLocalSchemaMissingOnlyQcaCredentialColumnRemainsReady() throws Exception {
        assertTrue(new ManagedSchemaCapability().detect(managedSchemaSource(type -> type)));
    }
    @Test void oceanBaseIntegerDisplayWidthKeepsManagedSchemaReadyAndPreservesUnsignedness() throws Exception {
        assertTrue(new ManagedSchemaCapability().detect(managedSchemaSource(type -> switch (type) {
            case "bigint unsigned" -> "bigint(20) unsigned";
            case "bigint" -> "bigint(20)";
            case "int" -> "int(11)";
            default -> type;
        })));
        assertFalse(new ManagedSchemaCapability().detect(managedSchemaSource(type ->
                "bigint".equals(type) ? "bigint(20) unsigned" : type)));
    }
    private javax.sql.DataSource managedSchemaSource(java.util.function.UnaryOperator<String> types) throws Exception {
        var source = org.mockito.Mockito.mock(javax.sql.DataSource.class);
        var connection = org.mockito.Mockito.mock(Connection.class);
        var columns = org.mockito.Mockito.mock(PreparedStatement.class);
        var indexes = org.mockito.Mockito.mock(PreparedStatement.class);
        org.mockito.Mockito.when(source.getConnection()).thenReturn(connection);
        org.mockito.Mockito.when(connection.getCatalog()).thenReturn("qualified_local");
        org.mockito.Mockito.when(connection.prepareStatement(org.mockito.ArgumentMatchers.contains("information_schema.COLUMNS"))).thenReturn(columns);
        org.mockito.Mockito.when(connection.prepareStatement(org.mockito.ArgumentMatchers.contains("information_schema.STATISTICS"))).thenReturn(indexes);
        var columnRows = new ArrayList<List<Object>>();
        var requiredColumns = ManagedSchemaCapability.class.getDeclaredField("COLUMNS");
        requiredColumns.setAccessible(true);
        for (Object column : (List<?>) requiredColumns.get(null)) {
            String table = (String) schemaField(column, "table");
            String name = (String) schemaField(column, "name");
            String columnType = types.apply((String) schemaField(column, "type"));
            boolean nullable = (boolean) schemaField(column, "nullable");
            String extra = "id".equals(name) ? "auto_increment"
                    : "memory_import_snapshot".equals(table) && "managed_claim_dispatch_id".equals(name) ? "VIRTUAL GENERATED" : "";
            String collation = "executor".equals(table) && "runtime_binding_request_id".equals(name) ? "ascii_bin" : "utf8mb4_0900_bin";
            columnRows.add(Arrays.asList(table, name, columnType, nullable ? "YES" : "NO", extra, collation));
        }
        var indexRows = new ArrayList<List<Object>>();
        var requiredIndexes = ManagedSchemaCapability.class.getDeclaredField("INDEXES");
        requiredIndexes.setAccessible(true);
        for (Object index : (List<?>) requiredIndexes.get(null)) {
            String table = (String) schemaField(index, "table");
            String name = (String) schemaField(index, "name");
            boolean unique = (boolean) schemaField(index, "unique");
            for (Object column : (List<?>) schemaField(index, "columns"))
                indexRows.add(List.of(table, name, column, unique ? 0 : 1));
        }
        var actualColumns = schemaRows(columnRows); var actualIndexes = schemaRows(indexRows);
        org.mockito.Mockito.when(columns.executeQuery()).thenReturn(actualColumns);
        org.mockito.Mockito.when(indexes.executeQuery()).thenReturn(actualIndexes);
        return source;
    }
    @Test void qcaMySqlGateRequiresEveryV094ColumnAndExactUniqueRetryKey() throws Exception {
        var columns = new ArrayList<List<Object>>();
        columns.add(List.of("executor","provider_credential_ref","text","YES",""));
        for (var column : List.of(
                List.of("tenant_id","bigint","NO"), List.of("runtime_instance_id","bigint","NO"),
                List.of("request_id","varchar(128)","NO"), List.of("request_sha256","varchar(64)","NO"),
                List.of("authority_ref","varchar(128)","NO"), List.of("credential_ref","text","NO"),
                List.of("stage","varchar(32)","NO"), List.of("claim_owner","varchar(36)","YES"),
                List.of("claim_until","bigint","NO")))
            columns.add(List.of("qca_binding_provision",column.get(0),column.get(1),column.get(2),"utf8mb4_0900_bin"));
        List<List<Object>> key = List.of(Arrays.asList("PRIMARY","tenant_id",null),
                Arrays.asList("PRIMARY","runtime_instance_id",null),Arrays.asList("PRIMARY","request_id",null));
        assertTrue(new QcaSchemaCapability().detect(qcaSchemaSource(columns,key)));
        for (int missing = 0; missing < columns.size(); missing++) {
            var partial = new ArrayList<>(columns); partial.remove(missing);
            assertFalse(new QcaSchemaCapability().detect(qcaSchemaSource(partial,key)), "Missing V134 column " + missing);
        }
        assertFalse(new QcaSchemaCapability().detect(qcaSchemaSource(columns,List.of())));
        var prefixed = new ArrayList<>(key); prefixed.set(2,List.of("PRIMARY","request_id",64));
        assertFalse(new QcaSchemaCapability().detect(qcaSchemaSource(columns,prefixed)));
        var reversed = new ArrayList<>(key); Collections.reverse(reversed);
        assertFalse(new QcaSchemaCapability().detect(qcaSchemaSource(columns,reversed)));
        var caseInsensitive = new ArrayList<>(columns);
        caseInsensitive.set(3,List.of("qca_binding_provision","request_id","varchar(128)","NO","utf8mb4_0900_ai_ci"));
        assertFalse(new QcaSchemaCapability().detect(qcaSchemaSource(caseInsensitive,key)));
    }
    @Test void qcaMySqlGateAcceptsOceanBaseIntegerDisplayWidth() throws Exception {
        var columns = new ArrayList<List<Object>>();
        columns.add(List.of("executor","provider_credential_ref","text","YES",""));
        for (var column : List.of(
                List.of("tenant_id","bigint(20)","NO"), List.of("runtime_instance_id","bigint(20)","NO"),
                List.of("request_id","varchar(128)","NO"), List.of("request_sha256","varchar(64)","NO"),
                List.of("authority_ref","varchar(128)","NO"), List.of("credential_ref","text","NO"),
                List.of("stage","varchar(32)","NO"), List.of("claim_owner","varchar(36)","YES"),
                List.of("claim_until","bigint(20)","NO")))
            columns.add(List.of("qca_binding_provision",column.get(0),column.get(1),column.get(2),"utf8mb4_0900_bin"));
        List<List<Object>> key = List.of(Arrays.asList("PRIMARY","tenant_id",null),
                Arrays.asList("PRIMARY","runtime_instance_id",null),Arrays.asList("PRIMARY","request_id",null));
        assertTrue(new QcaSchemaCapability().detect(qcaSchemaSource(columns,key)));
        var unsigned = new ArrayList<>(columns);
        unsigned.set(1,List.of("qca_binding_provision","tenant_id","bigint(20) unsigned","NO","utf8mb4_0900_bin"));
        assertFalse(new QcaSchemaCapability().detect(qcaSchemaSource(unsigned,key)));
    }
    private javax.sql.DataSource qcaSchemaSource(List<List<Object>> columns, List<List<Object>> indexes) throws Exception {
        var source = org.mockito.Mockito.mock(javax.sql.DataSource.class);
        var connection = org.mockito.Mockito.mock(Connection.class);
        var metadata = org.mockito.Mockito.mock(DatabaseMetaData.class);
        org.mockito.Mockito.when(source.getConnection()).thenReturn(connection);
        org.mockito.Mockito.when(connection.getCatalog()).thenReturn("qca_snapshot");
        org.mockito.Mockito.when(connection.getMetaData()).thenReturn(metadata);
        org.mockito.Mockito.when(metadata.getDatabaseProductName()).thenReturn("MySQL");
        var columnQuery = org.mockito.Mockito.mock(PreparedStatement.class);
        var indexQuery = org.mockito.Mockito.mock(PreparedStatement.class);
        org.mockito.Mockito.when(connection.prepareStatement(org.mockito.ArgumentMatchers.contains("information_schema.COLUMNS"))).thenReturn(columnQuery);
        org.mockito.Mockito.when(connection.prepareStatement(org.mockito.ArgumentMatchers.contains("information_schema.STATISTICS"))).thenReturn(indexQuery);
        var columnRows = schemaRows(columns); var indexRows = schemaRows(indexes);
        org.mockito.Mockito.when(columnQuery.executeQuery()).thenReturn(columnRows);
        org.mockito.Mockito.when(indexQuery.executeQuery()).thenReturn(indexRows);
        return source;
    }
    private Object schemaField(Object row, String name) throws Exception {
        var method = row.getClass().getDeclaredMethod(name); method.setAccessible(true);
        return method.invoke(row);
    }
    private ResultSet schemaRows(List<List<Object>> rows) throws Exception {
        var result = org.mockito.Mockito.mock(ResultSet.class);
        var position = new java.util.concurrent.atomic.AtomicInteger(-1);
        org.mockito.Mockito.when(result.next()).thenAnswer(call -> position.incrementAndGet() < rows.size());
        org.mockito.Mockito.when(result.getString(org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer(call -> rows.get(position.get()).get((int) call.getArgument(0) - 1).toString());
        org.mockito.Mockito.when(result.getInt(org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer(call -> ((Number) rows.get(position.get()).get((int) call.getArgument(0) - 1)).intValue());
        org.mockito.Mockito.when(result.getObject(org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer(call -> rows.get(position.get()).get((int) call.getArgument(0) - 1));
        return result;
    }
    private SqlSessionFactory factory() throws Exception {
        var config = new Configuration(); config.setMapUnderscoreToCamelCase(true);
        config.setDatabaseId("autowonder-source-aware");
        var bean = new SqlSessionFactoryBean(); bean.setDataSource(db); bean.setConfiguration(config);
        bean.setMapperLocations(Arrays.stream(new String[]{"ExecutorDao", "DispatchDao", "AgentConversationDao", "AgentConversationTurnDao", "RuntimeInstanceDao", "RuntimeInstanceOperationDao"})
                .map(n -> new ClassPathResource("mapping/" + n + ".xml")).toArray(Resource[]::new));
        return bean.getObject();
    }
    private void legacyRoundTrip() throws Exception {
        try (var s = factory.openSession(true)) {
            var ex = new ExecutorDO(); ex.setTenantId(7L); ex.setAgentId(9L); ex.setName("old"); ex.setTokenRef("old-token"); ex.setStatus("OFFLINE"); ex.setConfigVersion(1);
            s.getMapper(ExecutorDao.class).insert(ex); assertEquals(10000L, ex.getId());
            sql("UPDATE executor SET id=10001 WHERE id=10000");
            assertNull(s.getMapper(ExecutorDao.class).findById(10001L).getManagementMode());
            var d = new DispatchDO(); d.setTenantId(7L); d.setSourceType("WORKITEM"); d.setWorkitemId(11L); d.setAgentId(9L); d.setExecutorId(10001L); d.setAttempt(2); d.setStatus("RUNNING"); d.setIdempotencyKey("old:dispatch"); d.setVersion(0);
            s.getMapper(DispatchDao.class).insert(d); assertEquals(10000L, d.getId());
            assertEquals(2, s.getMapper(DispatchDao.class).findById(d.getId()).getAttempt());
            var c = new AgentConversationDO(); c.setTenantId(7L); c.setAgentId(9L); c.setChannel("DINGTALK"); c.setChannelConversationId("old-conversation"); c.setCliSessionRef("old-session"); c.setStatus("ACTIVE"); c.setExecutorId(10001L);
            s.getMapper(AgentConversationDao.class).insert(c); assertEquals(10000L, c.getId());
            assertEquals("old-session", s.getMapper(AgentConversationDao.class).findById(7L,c.getId()).getCliSessionRef());
            var t = new AgentConversationTurnDO(); t.setTenantId(7L); t.setConversationId(c.getId()); t.setDirection("IN"); t.setStatus("PROCESSING"); t.setContent("old");
            s.getMapper(AgentConversationTurnDao.class).insert(t); assertEquals(10000L,t.getId());
            assertEquals(0,s.getMapper(AgentConversationTurnDao.class).findByConversationTurn(7L,c.getId(),t.getId()).getDispatchAttempt());
        }
    }
    private void managedRoundTrip() throws Exception {
        try (var s = factory.openSession(false)) {
            var instances = s.getMapper(RuntimeInstanceDao.class);
            var i = new RuntimeInstanceDO(); i.setTenantId(7L); i.setInstallationId("installation-A"); i.setDisplayName("local instance"); i.setCredentialRef("opaque-handle"); i.setWorkspaceAuthorization("[7]"); i.setDesiredRelease("release-A"); i.setObservedRelease("release-B"); i.setManagerEpoch(1L); i.setDesiredRevision(2L); i.setObservedRevision(1L); i.setCommitRevision(1L); i.setAdmissionState("CLOSED"); i.setLifecycleState("READY"); i.setLastSeen(lease); i.setCapabilities("[\"local\"]"); i.setResourceSummary("{\"slots\":2}");
            instances.insert(i);
            assertThrows(org.apache.ibatis.exceptions.PersistenceException.class, () -> instances.insert(i));
            assertNull(instances.findById(8L,i.getId()));
            var op = new RuntimeInstanceOperationDO(); op.setTenantId(7L); op.setRuntimeInstanceId(i.getId()); op.setRequestId("request-A"); op.setOperationType("UPGRADE"); op.setTargetRelease("release-A"); op.setTargetDigest("sha256:opaque"); op.setPhase("PREPARED"); op.setOpVersion(0L); op.setReceipt("{\"accepted\":true}"); op.setFrozenInventory("[]");
            var operations = s.getMapper(RuntimeInstanceOperationDao.class); operations.insert(op);
            assertThrows(org.apache.ibatis.exceptions.PersistenceException.class, () -> operations.insert(op));
            assertEquals(1,instances.compareAndSetActiveOperation(7L,i.getId(),1L,null,op.getId()));
            assertEquals(0,instances.compareAndSetManagerEpoch(7L,i.getId(),0L));
            assertEquals(1,instances.compareAndSetManagerEpoch(7L,i.getId(),1L));
            i.setManagerEpoch(2L); i.setObservedRelease("release-A"); i.setObservedRevision(2L); i.setCommitRevision(2L);
            assertEquals(1,instances.updateState(i,2L,2L));
            assertEquals(0,instances.updateState(i,1L,2L));
            op.setPhase("COMMITTED"); op.setReceipt("{\"committed\":true}"); op.setFinishedAt(lease);
            assertEquals(1,operations.updatePhase(op,0L,"PREPARED")); assertEquals(0,operations.updatePhase(op,0L,"PREPARED"));
            var ex = s.getMapper(ExecutorDao.class).findById(10001L);
            ex.setRuntimeInstanceId(i.getId()); ex.setManagementMode("managed"); ex.setProviderId("local"); ex.setDesiredState("READY"); ex.setObservedConfigVersion(3L); ex.setWorkerGeneration(9007199254740993L);
            assertEquals(1,s.getMapper(ExecutorDao.class).updateManagedFields(ex,null));
            assertEquals(0,s.getMapper(ExecutorDao.class).updateManagedFields(ex,null));
            var d = s.getMapper(DispatchDao.class).findById(10000L); d.setOwnerWorkerGeneration(ex.getWorkerGeneration()); d.setLeaseExpiresAt(lease); d.setProviderConfigSnapshot("{\"provider\":\"local\"}");
            assertEquals(0,s.getMapper(DispatchDao.class).compareAndSetManagedOwner(d,null,3,"RUNNING",10001L));
            assertEquals(0,s.getMapper(DispatchDao.class).compareAndSetManagedOwner(d,null,2,"PENDING",10001L));
            d.setOwnerWorkerGeneration(99L);
            assertEquals(0,s.getMapper(DispatchDao.class).compareAndSetManagedOwner(d,null,2,"RUNNING",10001L));
            d.setOwnerWorkerGeneration(ex.getWorkerGeneration());
            assertEquals(1,s.getMapper(DispatchDao.class).compareAndSetManagedOwner(d,null,2,"RUNNING",10001L));
            assertEquals(0,s.getMapper(DispatchDao.class).compareAndSetManagedOwner(d,null,2,"RUNNING",10001L));
            var c = s.getMapper(AgentConversationDao.class).findById(7L,10000L); c.setSessionRef("{\"schema\":\"sessionRef/v1\",\"sessionId\":\"opaque\"}"); c.setSessionRefVersion(1); c.setSessionConfigRevision(3L);
            assertEquals(1,s.getMapper(AgentConversationDao.class).updateManagedSession(c,0));
            assertEquals(0,s.getMapper(AgentConversationDao.class).updateManagedSession(c,0));
            var t = s.getMapper(AgentConversationTurnDao.class).findByConversationTurn(7L,10000L,10000L); t.setOwnerExecutorId(10001L); t.setOwnerWorkerGeneration(ex.getWorkerGeneration()); t.setLeaseExpiresAt(lease); t.setProviderConfigSnapshot(d.getProviderConfigSnapshot());
            assertEquals(0,s.getMapper(AgentConversationTurnDao.class).compareAndSetManagedOwner(t,null,1,"PROCESSING",null));
            assertEquals(1,s.getMapper(AgentConversationTurnDao.class).compareAndSetManagedOwner(t,null,0,"PROCESSING",null));
            s.commit();
        }
        try (var s = factory.openSession(true)) { // transaction and session restart
            var i=s.getMapper(RuntimeInstanceDao.class).findById(7L,10000L);
            assertEquals(2L,i.getManagerEpoch()); assertEquals(2L,i.getCommitRevision()); assertEquals(10000L,i.getActiveOperationId());
            assertEquals("installation-A",i.getInstallationId()); assertEquals("local instance",i.getDisplayName()); assertEquals("opaque-handle",i.getCredentialRef()); assertEquals("[7]",i.getWorkspaceAuthorization()); assertEquals("release-A",i.getDesiredRelease()); assertEquals("release-A",i.getObservedRelease()); assertEquals(2L,i.getDesiredRevision()); assertEquals(2L,i.getObservedRevision()); assertEquals("CLOSED",i.getAdmissionState()); assertEquals("READY",i.getLifecycleState()); assertEquals(lease,i.getLastSeen()); assertTrue(i.getCapabilities().contains("local")); assertTrue(i.getResourceSummary().contains("slots")); assertNotNull(i.getGmtCreate()); assertNotNull(i.getGmtModified());
            var op=s.getMapper(RuntimeInstanceOperationDao.class).findByRequest(7L,10000L,"request-A");
            assertEquals("COMMITTED",op.getPhase()); assertEquals(1L,op.getOpVersion()); assertEquals(lease,op.getFinishedAt()); assertEquals("[]",op.getFrozenInventory()); assertTrue(op.getReceipt().contains("committed")); assertEquals("release-A",op.getTargetRelease()); assertEquals("sha256:opaque",op.getTargetDigest()); assertEquals("UPGRADE",op.getOperationType()); assertNotNull(op.getGmtCreate()); assertNotNull(op.getGmtModified());
            var ex=s.getMapper(ExecutorDao.class).findManagedById(7L,10001L); assertEquals("old-token",ex.getTokenRef()); assertEquals(10000L,ex.getRuntimeInstanceId()); assertEquals("managed",ex.getManagementMode()); assertEquals("local",ex.getProviderId()); assertEquals("READY",ex.getDesiredState()); assertEquals(3L,ex.getObservedConfigVersion()); assertEquals(9007199254740993L,ex.getWorkerGeneration());
            var d=s.getMapper(DispatchDao.class).findManagedById(7L,10000L); assertEquals(1L,d.getExecutionEpoch()); assertEquals(ex.getWorkerGeneration(),d.getOwnerWorkerGeneration()); assertEquals(lease,d.getLeaseExpiresAt()); assertTrue(d.getProviderConfigSnapshot().contains("local")); assertEquals(2,d.getAttempt());
            var c=s.getMapper(AgentConversationDao.class).findManagedById(7L,10000L); assertEquals("old-session",c.getCliSessionRef()); assertEquals(1,c.getSessionRefVersion()); assertEquals(3L,c.getSessionConfigRevision()); assertTrue(c.getSessionRef().contains("sessionRef/v1"));
            var t=s.getMapper(AgentConversationTurnDao.class).findManagedById(7L,10000L); assertEquals(1L,t.getExecutionEpoch()); assertEquals(10001L,t.getOwnerExecutorId()); assertEquals(ex.getWorkerGeneration(),t.getOwnerWorkerGeneration()); assertEquals(lease,t.getLeaseExpiresAt()); assertTrue(t.getProviderConfigSnapshot().contains("local")); assertEquals(0,t.getDispatchAttempt());
            sql("INSERT INTO executor(tenant_id,agent_id,name,token_ref) VALUES(7,9,'still legacy','legacy-token')");
            var legacy=s.getMapper(ExecutorDao.class).findById(10002L); assertNull(legacy.getRuntimeInstanceId()); assertNull(legacy.getManagementMode()); assertEquals("legacy-token",legacy.getTokenRef());
        }
    }
    private void concurrentCas() throws Exception {
        try (var s = factory.openSession(true)) { assertEquals(1,s.getMapper(RuntimeInstanceDao.class).compareAndSetActiveOperation(7L,10000L,2L,10000L,null)); }
        try (var s=factory.openSession(true)) {
            var op=new RuntimeInstanceOperationDO(); op.setTenantId(7L); op.setRuntimeInstanceId(10000L);
            op.setRequestId("request-race"); op.setOperationType("DRAIN"); op.setTargetDigest("opaque-race");
            op.setPhase("PREPARED"); op.setOpVersion(0L); op.setFrozenInventory("[]");
            s.getMapper(RuntimeInstanceOperationDao.class).insert(op); raceOperationId=op.getId();
        }
        var pool=Executors.newFixedThreadPool(2); var start=new CountDownLatch(1);
        try {
            List<Future<Integer>> results=new ArrayList<>();
            for(int n=0;n<2;n++) results.add(pool.submit(() -> { start.await(); try(var s=factory.openSession(true)) { return s.getMapper(RuntimeInstanceDao.class).compareAndSetActiveOperation(7L,10000L,2L,null,raceOperationId); } }));
            start.countDown(); assertEquals(1,results.get(0).get(15,TimeUnit.SECONDS)+results.get(1).get(15,TimeUnit.SECONDS));
            assertEquals(1,runEpochRace(pool));
            var turnStart=new CountDownLatch(1); List<Future<Integer>> turnResults=new ArrayList<>();
            for(int n=0;n<2;n++) turnResults.add(pool.submit(() -> { turnStart.await(); try(var s=factory.openSession(true)) {
                var t=s.getMapper(AgentConversationTurnDao.class).findManagedById(7L,10000L);
                return s.getMapper(AgentConversationTurnDao.class).compareAndSetManagedOwner(t,1L,0,"PROCESSING",10001L);
            } }));
            turnStart.countDown(); assertEquals(1,turnResults.get(0).get(15,TimeUnit.SECONDS)+turnResults.get(1).get(15,TimeUnit.SECONDS));
            var managerStart=new CountDownLatch(1); List<Future<Integer>> managerResults=new ArrayList<>();
            for(int n=0;n<2;n++) managerResults.add(pool.submit(() -> { managerStart.await(); try(var s=factory.openSession(true)) {
                return s.getMapper(RuntimeInstanceDao.class).compareAndSetManagerEpoch(7L,10000L,2L);
            } }));
            managerStart.countDown(); assertEquals(1,managerResults.get(0).get(15,TimeUnit.SECONDS)+managerResults.get(1).get(15,TimeUnit.SECONDS));
            try(var s=factory.openSession(true)) {
                assertEquals(3L,s.getMapper(RuntimeInstanceDao.class).findById(7L,10000L).getManagerEpoch());
                assertEquals(2L,s.getMapper(DispatchDao.class).findManagedById(7L,10000L).getExecutionEpoch());
                assertEquals(2L,s.getMapper(AgentConversationTurnDao.class).findManagedById(7L,10000L).getExecutionEpoch());
            }
        } finally { pool.shutdownNow(); }
    }
    private int runEpochRace(ExecutorService pool) throws Exception {
        var start=new CountDownLatch(1); List<Future<Integer>> results=new ArrayList<>();
        for(int n=0;n<2;n++) results.add(pool.submit(() -> { start.await(); try(var s=factory.openSession(true)) { var d=s.getMapper(DispatchDao.class).findManagedById(7L,10000L); return s.getMapper(DispatchDao.class).compareAndSetManagedOwner(d,1L,2,"RUNNING",10001L); } }));
        start.countDown(); return results.get(0).get(15,TimeUnit.SECONDS)+results.get(1).get(15,TimeUnit.SECONDS);
    }
    private void indexedQueries() throws Exception {
        sql("UPDATE runtime_instance SET bootstrap_manifest=JSON_OBJECT('release','test'),credential_ref='test-reference' WHERE id=10000");
        try(var s=factory.openSession(true)) {
            assertEquals(1,s.getMapper(RuntimeInstanceDao.class).listByStatus(7L,"READY",0L,10).size());
            var page = s.getMapper(RuntimeInstanceDao.class).listByTenant(7L,0L,10);
            assertEquals(1,page.size());
            assertNull(page.getFirst().getBootstrapManifest());
            // The DAO supplies the encrypted reference for registration observation.
            // RuntimeSummaryMetadataTest verifies the service strips it before returning the list.
            assertEquals("test-reference", page.getFirst().getCredentialRef());
            assertNotNull(s.getMapper(RuntimeInstanceDao.class).findById(7L,10000L).getBootstrapManifest());
            assertEquals(2,s.getMapper(RuntimeInstanceOperationDao.class).listByInstance(7L,10000L,0L,10).size());
            assertEquals(1,s.getMapper(ExecutorDao.class).listManagedByInstance(7L,10000L,0L,10).size());
            assertEquals(1,s.getMapper(RuntimeInstanceOperationDao.class).listFinishedBefore(7L,new Date(lease.getTime()+1),null,0L,10).size());
            assertEquals(1,s.getMapper(DispatchDao.class).listManagedActive(7L,10001L,"RUNNING",new Date(lease.getTime()+1),null,0L,10).size());
            assertEquals(1,s.getMapper(AgentConversationTurnDao.class).listManagedActive(7L,10001L,"PROCESSING",new Date(lease.getTime()+1),null,0L,10).size());
        }
        try(var c=db.getConnection();var q=c.prepareStatement("INSERT INTO runtime_instance(workspace_id,installation_id,lifecycle_state) VALUES(7,?,'OFFLINE')")) {
            for(int n=0;n<1000;n++) { q.setString(1,"indexed-instance-"+n); q.addBatch(); } q.executeBatch();
        }
        sql("ANALYZE TABLE runtime_instance");
        explain("SELECT id FROM runtime_instance WHERE workspace_id=7 AND lifecycle_state='READY' AND id>0 ORDER BY id LIMIT 10","idx_runtime_status");
        explain("SELECT id FROM runtime_instance_operation WHERE workspace_id=7 AND finished_at<'2030-01-01' ORDER BY finished_at,id LIMIT 10","idx_runtime_retention");
        explain("SELECT id FROM dispatch WHERE tenant_id=7 AND executor_id=10001 AND status='RUNNING' AND lease_expires_at<'2030-01-01' ORDER BY lease_expires_at,id LIMIT 10","idx_dispatch_managed_active");
        explain("SELECT id FROM agent_conversation_turn WHERE tenant_id=7 AND owner_executor_id=10001 AND status='PROCESSING' AND lease_expires_at<'2030-01-01' ORDER BY lease_expires_at,id LIMIT 10","idx_turn_managed_active");
    }
    private void explain(String query,String index) throws Exception {
        try(var c=db.getConnection();var st=c.createStatement();var r=st.executeQuery("EXPLAIN "+query)) {
            assertTrue(r.next()); assertTrue(r.getString("possible_keys").contains(index)); assertNotEquals("ALL",r.getString("type"));
            System.out.println("P1 EXPLAIN "+index+": key="+r.getString("key")+", type="+r.getString("type")+", rows="+r.getString("rows"));
        }
    }
    private void sql(String sql) throws Exception { try(var c=db.getConnection();var st=c.createStatement()) { st.execute(sql); } }
    private void script(byte[] bytes) throws Exception { try(var c=db.getConnection()) { ScriptUtils.executeSqlScript(c,new EncodedResource(new ByteArrayResource(bytes))); } }
}
