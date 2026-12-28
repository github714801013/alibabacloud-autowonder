package com.aliyun.autowonder.dispatch;

import com.aliyun.autowonder.util.MojibakeDetector;
import com.aliyun.autowonder.workitem.DispatchStepTimings;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeliveryProgressEventDaoContractTest {

    private static final long TENANT_ID = 7L;
    private static final List<Long> DISPATCH_IDS = List.of(10L, 11L);
    private static final String DETAIL_PROJECTION =
            "CASE WHEN e.event_type IN ('workflow.plan_applied', 'step.timing', 'step.started') THEN e.detail_json ELSE NULL END";
    private static final Set<String> TIMING_BOUNDARY_TYPES = Set.of(
            "step.started", "dispatch.executor_failover",
            "step.completed", "step.failed", "step.reused", "step.stale", "step.skipped", "step.cancelled", "step.blocked",
            "dispatch.failed", "dispatch.cancelled", "dispatch.completed",
            "session.interrupted", "session.failed", "session.cancelled", "dispatch.paused",
            "session.resumed", "dispatch.resumed", "dispatch.recovered");

    @Test
    void progressQueriesKeepRequiredShapeAndWorkInBothSchemas() throws Exception {
        String mapperXml = mapperXml();
        assertTrue(mapperXml.contains("max_activity.agent_id &lt;=> e.agent_id"));
        assertFalse(mapperXml.replaceAll("\\s+", " ").toUpperCase().contains(" OR "));
        int dbIndex = 0;
        for (String databaseId : List.of("autowonder-source-aware", "autowonder-legacy")) {
            String url = "jdbc:h2:mem:delivery_progress_" + dbIndex++ + ";DB_CLOSE_DELAY=-1";
            prepareData(url);
            Configuration config = configuration(databaseId, url);

            assertQueryShape(config, databaseId);

            try (SqlSession session = new SqlSessionFactoryBuilder().build(config).openSession()) {
                DeliveryProgressEventDao dao = session.getMapper(DeliveryProgressEventDao.class);
                assertQueryResults(dao);
            }
        }
    }

    private static Configuration configuration(String databaseId, String url) throws Exception {
        Configuration config = new Configuration();
        config.setDatabaseId(databaseId);
        config.setEnvironment(new Environment("test", new JdbcTransactionFactory(),
                new UnpooledDataSource("org.h2.Driver", url, "sa", "")));
        // H2 不支持 MySQL/OceanBase 的 <=>，执行阶段替换为语义相同的标准空安全比较；生产 SQL 由上方原始 XML 断言固定。
        String h2MapperXml = mapperXml().replace("&lt;=>", "IS NOT DISTINCT FROM");
        new XMLMapperBuilder(new StringReader(h2MapperXml), config, "mapping/DeliveryProgressEventDao.xml",
                config.getSqlFragments()).parse();
        return config;
    }

    private static String mapperXml() throws Exception {
        try (var input = DeliveryProgressEventDaoContractTest.class.getResourceAsStream(
                "/mapping/DeliveryProgressEventDao.xml")) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void assertQueryShape(Configuration config, String databaseId) {
        List<String> methods = List.of("streamForProgress", "selectLatestProgressEvents",
                "selectLatestAgentMessages", "selectLatestPlanEvent", "selectAgentProgressForActivity",
                "selectMaxActivityEventsByAgent");
        Map<String, Object> params = new HashMap<>();
        params.put("tenantId", TENANT_ID);
        params.put("dispatchIds", DISPATCH_IDS);
        params.put("activityEventTypes", activityTypes());
        for (String method : methods) {
            String statementId = DeliveryProgressEventDao.class.getName() + "." + method;
            assertTrue(config.hasStatement(statementId), databaseId + " 缺少 " + method);
            String sql = normalize(config.getMappedStatement(statementId).getBoundSql(params).getSql());
            assertTrue(sql.contains("tenant_id = ?"), method + " 缺少租户过滤");
            assertTrue(sql.toLowerCase().contains("dispatch_id in"), method + " 缺少 dispatch 过滤");
            assertFalse(sql.toLowerCase().contains("join dispatch"), method + " 不应 JOIN dispatch");
            assertFalse(sql.toUpperCase().contains("OVER ("), method + " 不应使用窗口函数");
            if ("selectLatestPlanEvent".equals(method)) {
                assertTrue(sql.contains("ORDER BY e.id DESC LIMIT 1"));
            } else {
                assertFalse(sql.toUpperCase().contains("LIMIT"), method + " 不应使用 LIMIT");
            }
        }

        var stream = config.getMappedStatement(DeliveryProgressEventDao.class.getName() + ".streamForProgress");
        assertEquals(org.apache.ibatis.mapping.ResultSetType.FORWARD_ONLY, stream.getResultSetType());
        assertFalse(stream.isUseCache());
        String streamSql = normalize(stream.getBoundSql(params).getSql());
        assertTrue(streamSql.contains(DETAIL_PROJECTION));
        assertTrue(streamSql.contains("e.event_type NOT IN ('operation.timing', 'agent.message')"));
        assertTrue(streamSql.contains("ORDER BY e.id ASC"));
        assertTrue(streamSql.contains("e.step_id IS NOT NULL"));
        assertTrue(streamSql.contains("e.step_order IS NOT NULL"));
        assertTrue(streamSql.contains("e.step_key IS NOT NULL"));
        assertTrue(streamSql.contains("e.step_name IS NOT NULL"));
        assertEquals(TIMING_BOUNDARY_TYPES, timingBoundaryTypes(streamSql));

        String latestEvents = normalize(config.getMappedStatement(
                DeliveryProgressEventDao.class.getName() + ".selectLatestProgressEvents").getBoundSql(params).getSql());
        assertTrue(latestEvents.contains("MAX(id) AS max_id"));
        assertTrue(latestEvents.contains("event_type NOT IN ('operation.timing', 'step.timing', 'agent.message')"));
        assertTrue(latestEvents.contains("ORDER BY e.id ASC"));

        String latestMessages = normalize(config.getMappedStatement(
                DeliveryProgressEventDao.class.getName() + ".selectLatestAgentMessages").getBoundSql(params).getSql());
        assertTrue(latestMessages.contains("MAX(id) AS max_id"));
        assertTrue(latestMessages.contains("event_type = 'agent.message'"));

        String latestPlan = normalize(config.getMappedStatement(
                DeliveryProgressEventDao.class.getName() + ".selectLatestPlanEvent").getBoundSql(params).getSql());
        assertTrue(latestPlan.contains("event_type = 'workflow.plan_applied'"));
        assertTrue(latestPlan.contains(DETAIL_PROJECTION));

        String progressCandidates = normalize(config.getMappedStatement(
                DeliveryProgressEventDao.class.getName() + ".selectAgentProgressForActivity").getBoundSql(params).getSql());
        assertTrue(progressCandidates.contains("event_type = 'agent.progress'"));
        assertTrue(progressCandidates.contains("e.message IS NOT NULL"));
        assertTrue(progressCandidates.contains("ORDER BY e.id ASC"));

        String maxActivity = normalize(config.getMappedStatement(
                DeliveryProgressEventDao.class.getName() + ".selectMaxActivityEventsByAgent").getBoundSql(params).getSql());
        assertTrue(maxActivity.contains("MAX(COALESCE(event_time, gmt_create)) AS max_time"));
        assertTrue(maxActivity.contains("/*+ INDEX(e idx_dispatch_event_type) */"));
        assertTrue(maxActivity.contains("/*+ INDEX(dispatch_runtime_event idx_dispatch_event_type) */"));
        assertTrue(maxActivity.contains("GROUP BY dispatch_id, agent_id"));
        assertTrue(maxActivity.contains("COALESCE(e.event_time, e.gmt_create) = max_activity.max_time"));
        assertTrue(maxActivity.contains("max_activity.agent_id IS NOT DISTINCT FROM e.agent_id"));
        assertTrue(maxActivity.contains("ORDER BY e.id ASC"));
    }

    private static void assertQueryResults(DeliveryProgressEventDao dao) {
        List<DispatchRuntimeEventDO> streamed = new ArrayList<>();
        dao.streamForProgress(TENANT_ID, DISPATCH_IDS, context ->
                streamed.add((DispatchRuntimeEventDO) context.getResultObject()));
        assertEquals(List.of(3L, 5L, 12L, 14L, 15L, 19L, 21L), ids(streamed));
        assertEquals("timing", byId(streamed, 3L).getDetailJson());
        assertEquals("{\"stepAttempt\":2}", byId(streamed, 5L).getDetailJson());
        assertNull(byId(streamed, 12L).getDetailJson());
        assertEquals("{\"stepAttempt\":1}", byId(streamed, 15L).getDetailJson());
        assertNull(byId(streamed, 19L).getDetailJson());
        assertEquals("d11 timing", byId(streamed, 21L).getDetailJson());

        List<DispatchRuntimeEventDO> latestEvents = dao.selectLatestProgressEvents(TENANT_ID, DISPATCH_IDS);
        assertEquals(List.of(14L, 19L), ids(latestEvents));
        assertNull(byId(latestEvents, 14L).getDetailJson());

        List<DispatchRuntimeEventDO> latestMessages = dao.selectLatestAgentMessages(TENANT_ID, DISPATCH_IDS);
        assertEquals(List.of(6L, 18L), ids(latestMessages));
        assertEquals("latest-msg", byId(latestMessages, 6L).getMessage());
        assertEquals("d11 latest msg", byId(latestMessages, 18L).getMessage());

        DispatchRuntimeEventDO latestPlan = dao.selectLatestPlanEvent(TENANT_ID, DISPATCH_IDS);
        assertNotNull(latestPlan);
        assertEquals(17L, latestPlan.getId());
        assertEquals("plan-d11-latest", latestPlan.getDetailJson());

        List<DispatchRuntimeEventDO> progressCandidates =
                dao.selectAgentProgressForActivity(TENANT_ID, DISPATCH_IDS);
        assertEquals(List.of(7L, 8L, 9L, 10L, 16L), ids(progressCandidates));
        assertEquals("   ", byId(progressCandidates, 8L).getMessage());
        assertTrue(MojibakeDetector.looksLikeMojibake(byId(progressCandidates, 10L).getMessage()));

        List<DispatchRuntimeEventDO> maxActivity =
                dao.selectMaxActivityEventsByAgent(TENANT_ID, DISPATCH_IDS, activityTypes());
        assertEquals(List.of(10L, 13L, 15L, 16L, 19L), ids(maxActivity));
        assertEquals(101L, byId(maxActivity, 10L).getAgentId());
        assertEquals(100L, byId(maxActivity, 13L).getAgentId());
        assertNull(byId(maxActivity, 13L).getEventTime());
        assertNotNull(byId(maxActivity, 13L).getGmtCreate());
    }

    private static Set<String> timingBoundaryTypes(String sql) {
        Matcher matcher = Pattern.compile("AND\\s+e\\.event_type\\s+IN\\s*\\(([^)]*)\\)", Pattern.DOTALL).matcher(sql);
        assertTrue(matcher.find(), "未找到时间线边界事件 IN 列表");
        Set<String> types = new java.util.HashSet<>();
        Matcher values = Pattern.compile("'([^']+)'").matcher(matcher.group(1));
        while (values.find()) {
            types.add(values.group(1));
        }
        return types;
    }

    private static List<String> activityTypes() {
        return Stream.concat(
                        DispatchStepTimings.ACTIVITY_EVENT_TYPES.stream()
                                .filter(type -> !"agent.message".equals(type)),
                        Stream.of("runtime.last_activity"))
                .sorted()
                .toList();
    }

    private static String normalize(String sql) {
        return sql.replaceAll("\\s+", " ").trim();
    }

    private static List<Long> ids(List<DispatchRuntimeEventDO> events) {
        return events.stream().map(DispatchRuntimeEventDO::getId).toList();
    }

    private static DispatchRuntimeEventDO byId(List<DispatchRuntimeEventDO> events, long id) {
        return events.stream().filter(event -> event.getId() == id).findFirst().orElseThrow();
    }

    private static void prepareData(String url) throws Exception {
        try (Connection db = DriverManager.getConnection(url, "sa", "");
             var schema = db.createStatement()) {
            schema.execute("CREATE TABLE dispatch_runtime_event(id BIGINT, tenant_id BIGINT, workitem_id BIGINT, "
                    + "dispatch_id BIGINT, agent_id BIGINT, event_id VARCHAR, seq BIGINT, event_type VARCHAR, "
                    + "step_id BIGINT, step_key VARCHAR, step_order INT, step_name VARCHAR, message VARCHAR, "
                    + "error VARCHAR, detail_json VARCHAR, event_time TIMESTAMP, gmt_create TIMESTAMP)");
            insertEvent(db, 1, 7, 10, 100L, "operation.timing", null, null, null, null,
                    "op", "op", ts("09:00"), ts("09:00"));
            insertEvent(db, 2, 7, 10, 100L, "agent.message", null, null, null, null,
                    "old-msg", "old-msg-detail", ts("10:00"), ts("10:00"));
            insertEvent(db, 3, 7, 10, 100L, "step.timing", 501L, null, null, null,
                    null, "timing", ts("09:01"), ts("09:01"));
            insertEvent(db, 4, 7, 10, 100L, "workflow.plan_applied", null, null, null, null,
                    null, "plan-old", ts("09:02"), ts("09:02"));
            insertEvent(db, 5, 7, 10, 100L, "step.started", 501L, "dev", 1, "开发",
                    null, "{\"stepAttempt\":2}", ts("10:01"), ts("10:01"));
            insertEvent(db, 6, 7, 10, 100L, "agent.message", null, null, null, null,
                    "latest-msg", "private", ts("10:03"), ts("10:03"));
            insertEvent(db, 7, 7, 10, 100L, "agent.progress", null, null, null, null,
                    "progress ok 1", null, ts("10:04"), ts("10:04"));
            insertEvent(db, 8, 7, 10, 101L, "agent.progress", null, null, null, null,
                    "   ", null, ts("10:05"), ts("10:05"));
            insertEvent(db, 9, 7, 10, 101L, "agent.progress", null, null, null, null,
                    "progress ok 2", null, ts("10:06"), ts("10:06"));
            insertEvent(db, 10, 7, 10, 101L, "agent.progress", null, null, null, null,
                    String.valueOf((char) 0x00C3).repeat(3), null, ts("10:07"), ts("10:07"));
            insertEvent(db, 11, 7, 10, 100L, "workflow.plan_applied", null, null, null, null,
                    null, "plan-d10-latest", ts("10:08"), ts("10:08"));
            insertEvent(db, 12, 7, 10, 100L, "step.completed", 501L, null, null, null,
                    null, null, ts("09:00"), ts("09:00"));
            insertEvent(db, 13, 7, 10, 100L, "runtime.last_activity", null, null, null, null,
                    null, null, null, ts("10:09"));
            insertEvent(db, 14, 7, 10, 100L, "step.completed", 501L, null, null, null,
                    null, null, ts("09:30"), ts("09:30"));
            insertEvent(db, 15, 7, 11, 200L, "step.started", 601L, null, 1, "测试",
                    null, "{\"stepAttempt\":1}", ts("10:10"), ts("10:10"));
            insertEvent(db, 16, 7, 11, 200L, "agent.progress", null, null, null, null,
                    "progress d11", null, ts("10:10"), ts("10:10"));
            insertEvent(db, 17, 7, 11, 200L, "workflow.plan_applied", null, null, null, null,
                    null, "plan-d11-latest", ts("10:11"), ts("10:11"));
            insertEvent(db, 18, 7, 11, 200L, "agent.message", null, null, null, null,
                    "d11 latest msg", "d11-msg-detail", ts("10:12"), ts("10:12"));
            insertEvent(db, 19, 7, 11, 200L, "step.completed", 601L, null, null, null,
                    null, null, ts("10:10"), ts("10:13"));
            insertEvent(db, 20, 7, 11, 200L, "operation.timing", null, null, null, null,
                    "ignore", null, ts("10:14"), ts("10:14"));
            insertEvent(db, 21, 7, 11, 200L, "step.timing", 601L, null, null, null,
                    null, "d11 timing", ts("10:15"), ts("10:15"));
            insertEvent(db, 22, 7, 12, 300L, "step.started", 701L, null, null, null,
                    null, null, ts("10:16"), ts("10:16"));
            insertEvent(db, 23, 8, 10, 400L, "step.started", 702L, null, null, null,
                    null, null, ts("10:17"), ts("10:17"));
        }
    }

    private static void insertEvent(Connection db, long id, long tenantId, long dispatchId, Long agentId,
                                    String eventType, Long stepId, String stepKey, Integer stepOrder, String stepName,
                                    String message, String detailJson, Timestamp eventTime, Timestamp gmtCreate)
            throws Exception {
        try (PreparedStatement insert = db.prepareStatement(
                "INSERT INTO dispatch_runtime_event(id, tenant_id, workitem_id, dispatch_id, agent_id, event_id, seq, "
                        + "event_type, step_id, step_key, step_order, step_name, message, error, detail_json, event_time, gmt_create) "
                        + "VALUES (?, ?, 100, ?, ?, NULL, NULL, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?)")) {
            insert.setLong(1, id);
            insert.setLong(2, tenantId);
            insert.setLong(3, dispatchId);
            insert.setObject(4, agentId);
            insert.setString(5, eventType);
            insert.setObject(6, stepId);
            insert.setString(7, stepKey);
            insert.setObject(8, stepOrder);
            insert.setString(9, stepName);
            insert.setString(10, message);
            insert.setString(11, detailJson);
            insert.setObject(12, eventTime);
            insert.setObject(13, gmtCreate);
            insert.executeUpdate();
        }
    }

    private static Timestamp ts(String time) {
        return Timestamp.valueOf("2026-12-17 " + time + ":00");
    }
}
