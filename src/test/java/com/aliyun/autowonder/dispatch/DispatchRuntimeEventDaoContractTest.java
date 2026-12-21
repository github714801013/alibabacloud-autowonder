package com.aliyun.autowonder.dispatch;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DispatchRuntimeEventDaoContractTest {

    @Test
    void progressProjectionLoadsOnlyLifecycleRowsOfTheWorkitemDispatchesInBothSchemas() throws Exception {
        for (String databaseId : java.util.List.of("autowonder-source-aware", "autowonder-legacy")) {
            org.apache.ibatis.session.Configuration config = new org.apache.ibatis.session.Configuration();
            config.setDatabaseId(databaseId);
            try (var input = getClass().getResourceAsStream("/mapping/DispatchRuntimeEventDao.xml")) {
                new org.apache.ibatis.builder.xml.XMLMapperBuilder(input, config,
                        "mapping/DispatchRuntimeEventDao.xml", config.getSqlFragments()).parse();
            }
            assertTrue(config.hasStatement(DispatchRuntimeEventDao.class.getName() + ".streamForProgress"));
            var statement = config.getMappedStatement(DispatchRuntimeEventDao.class.getName() + ".streamForProgress");
            var bound = statement.getBoundSql(java.util.Map.of("tenantId", 7L, "workitemId", 100L,
                    "dispatchIds", java.util.List.of(10L)));
            String sql = bound.getSql();
            assertTrue(sql.contains("CASE WHEN event_type IN ('workflow.plan_applied', 'step.timing', 'step.started', 'dispatch.handoff_rejected') THEN detail_json ELSE NULL END"));
            assertTrue(sql.contains("e.tenant_id = ? AND e.workitem_id = ?"));
            assertTrue(sql.contains("e.dispatch_id IN"));
            org.junit.jupiter.api.Assertions.assertEquals(3, bound.getParameterMappings().size(),
                    "tenant, workitem and one binding per dispatch id");
            for (String lifecycle : java.util.List.of("LIKE 'step.%'", "LIKE 'workflow.%'", "LIKE 'dispatch.%'",
                    "LIKE 'session.%'", "'completion_requested'", "'agent.progress'", "'turn.failed'",
                    "'runtime.failed'", "'task.failed'")) {
                assertTrue(sql.contains(lifecycle), lifecycle);
            }
            for (String telemetry : java.util.List.of("'agent.message'", "'llm.", "'bash.", "'mcp.")) {
                assertFalse(sql.contains(telemetry), "telemetry must be filtered in the index, not in Java");
            }
            assertFalse(sql.contains("EXISTS"), "listByWorkitem already applies the dispatch fence for the caller");
            assertTrue(sql.contains("ORDER BY id ASC"));
            assertFalse(sql.contains("LIMIT"));
            String emptySql = statement.getBoundSql(java.util.Map.of("tenantId", 7L, "workitemId", 100L,
                    "dispatchIds", java.util.List.<Long>of())).getSql().replaceAll("\\s+", " ");
            assertTrue(emptySql.contains("e.dispatch_id IN (NULL)"),
                    "a workitem without dispatches must not render the syntax error IN ()");
            var lastActivity = config.getMappedStatement(DispatchRuntimeEventDao.class.getName() + ".lastActivityTimes")
                    .getBoundSql(java.util.Map.of("tenantId", 7L, "dispatchIds", java.util.List.of(10L)));
            String lastActivitySql = lastActivity.getSql().replaceAll("\\s+", " ");
            assertTrue(lastActivitySql.contains("MAX(COALESCE(event_time, gmt_create))"));
            String xml = new String(getClass().getResourceAsStream("/mapping/DispatchRuntimeEventDao.xml").readAllBytes(),
                    StandardCharsets.UTF_8);
            int lastActivityStart = xml.indexOf("id=\"lastActivityTimes\"");
            assertTrue(xml.substring(lastActivityStart, xml.indexOf("</select>", lastActivityStart))
                            .contains("DispatchStepTimings@ACTIVITY_EVENT_TYPES"),
                    "the unobserved-tail cutoff keeps the full activity set, as insights does");
            assertTrue(lastActivitySql.contains("GROUP BY dispatch_id, agent_id"));
            try (var db = java.sql.DriverManager.getConnection("jdbc:h2:mem:progress-" + databaseId);
                 var schema = db.createStatement()) {
                schema.execute("CREATE TABLE dispatch_runtime_event(id BIGINT, tenant_id BIGINT, workitem_id BIGINT, dispatch_id BIGINT, agent_id BIGINT, event_id VARCHAR, seq BIGINT, event_type VARCHAR, step_id BIGINT, step_key VARCHAR, step_order INT, step_name VARCHAR, message VARCHAR, error VARCHAR, detail_json VARCHAR, event_time TIMESTAMP, gmt_create TIMESTAMP)");
                schema.execute("INSERT INTO dispatch_runtime_event(id,tenant_id,workitem_id,dispatch_id,agent_id,event_type,detail_json,event_time,gmt_create) VALUES"
                        + "(1,7,100,10,41,'step.timing','timing','2026-11-01 10:00:00','2026-11-01 10:00:00'),"
                        + "(2,7,100,10,41,'workflow.plan_applied','plan','2026-11-01 10:00:01','2026-11-01 10:00:01'),"
                        + "(3,7,100,10,41,'agent.message','private','2026-11-01 10:00:05','2026-11-01 10:00:05'),"
                        + "(4,7,100,10,41,'step.started','{\"stepAttempt\":2}','2026-11-01 10:00:02','2026-11-01 10:00:02'),"
                        + "(5,7,100,10,41,'bash.result',NULL,'2026-11-01 10:00:06','2026-11-01 10:00:06'),"
                        + "(6,7,100,10,41,'dispatch.failed',NULL,'2026-11-01 10:00:04','2026-11-01 10:00:04'),"
                        + "(7,7,100,10,41,'llm.thinking_started',NULL,'2026-11-01 10:00:03','2026-11-01 10:00:03'),"
                        + "(8,7,100,10,41,'dispatch.handoff_rejected','{\"reasonCode\":\"TARGET_AGENT_HAS_NO_SDLC\"}','2026-11-01 10:00:07','2026-11-01 10:00:07')");
                try (var query = db.prepareStatement(sql)) {
                    query.setLong(1, 7); query.setLong(2, 100); query.setLong(3, 10);
                    try (var rows = query.executeQuery()) {
                        assertTrue(rows.next()); org.junit.jupiter.api.Assertions.assertEquals("timing", rows.getString("detail_json"));
                        assertTrue(rows.next()); org.junit.jupiter.api.Assertions.assertEquals("plan", rows.getString("detail_json"));
                        assertTrue(rows.next()); org.junit.jupiter.api.Assertions.assertEquals("{\"stepAttempt\":2}", rows.getString("detail_json"));
                        assertTrue(rows.next()); org.junit.jupiter.api.Assertions.assertEquals("dispatch.failed", rows.getString("event_type"));
                        assertTrue(rows.next());
                        org.junit.jupiter.api.Assertions.assertEquals("dispatch.handoff_rejected", rows.getString("event_type"));
                        org.junit.jupiter.api.Assertions.assertEquals("{\"reasonCode\":\"TARGET_AGENT_HAS_NO_SDLC\"}", rows.getString("detail_json"),
                                "handoff rejection detail must be projected so the timeline can re-render it in the viewer locale");
                        assertFalse(rows.next(), "agent.message, bash and llm telemetry must not reach the progress projection");
                    }
                }
                try (var query = db.prepareStatement(lastActivity.getSql())) {
                    java.util.List<Object> arguments = new java.util.ArrayList<>(java.util.List.of(7L, 10L));
                    arguments.addAll(com.aliyun.autowonder.workitem.DispatchStepTimings.ACTIVITY_EVENT_TYPES);
                    org.junit.jupiter.api.Assertions.assertEquals(arguments.size(), lastActivity.getParameterMappings().size(),
                            "tenant, dispatch id and one binding per activity type");
                    for (int index = 0; index < arguments.size(); index++) {
                        query.setObject(index + 1, arguments.get(index));
                    }
                    try (var rows = query.executeQuery()) {
                        assertTrue(rows.next());
                        org.junit.jupiter.api.Assertions.assertEquals(10L, rows.getLong("dispatch_id"));
                        org.junit.jupiter.api.Assertions.assertEquals(41L, rows.getLong("agent_id"));
                        org.junit.jupiter.api.Assertions.assertEquals(java.sql.Timestamp.valueOf("2026-11-01 10:00:06"), rows.getTimestamp("event_time"),
                                "last activity follows the latest activity row, telemetry included");
                        assertFalse(rows.next());
                    }
                }
            }
            String fullSql = config.getMappedStatement(DispatchRuntimeEventDao.class.getName() + ".listByWorkitem")
                    .getBoundSql(java.util.Map.of("tenantId", 7L, "workitemId", 100L)).getSql();
            assertFalse(fullSql.contains("CASE WHEN"));
        }
    }

    @Test
    void progressRevisionReadsOnlyLifecycleRowsOfTheListedDispatches() throws Exception {
        for (String databaseId : java.util.List.of("autowonder-source-aware", "autowonder-legacy")) {
            org.apache.ibatis.session.Configuration config = new org.apache.ibatis.session.Configuration();
            config.setDatabaseId(databaseId);
            try (var input = getClass().getResourceAsStream("/mapping/DispatchRuntimeEventDao.xml")) {
                new org.apache.ibatis.builder.xml.XMLMapperBuilder(input, config,
                        "mapping/DispatchRuntimeEventDao.xml", config.getSqlFragments()).parse();
            }
            String statementId = DispatchRuntimeEventDao.class.getName() + ".latestProgressEventId";
            assertTrue(config.hasStatement(statementId));
            var statement = config.getMappedStatement(statementId);
            var bound = statement.getBoundSql(java.util.Map.of("tenantId", 7L, "workitemId", 100L,
                    "dispatchIds", java.util.List.of(10L)));
            String sql = bound.getSql().replaceAll("\\s+", " ");
            assertTrue(sql.contains("MAX(e.id)"));
            assertTrue(sql.contains("e.tenant_id = ? AND e.workitem_id = ?"));
            assertTrue(sql.contains("e.dispatch_id IN ("));
            for (String lifecycle : java.util.List.of("LIKE 'step.%'", "LIKE 'workflow.%'", "LIKE 'dispatch.%'",
                    "LIKE 'session.%'", "'completion_requested'", "'agent.progress'", "'turn.failed'",
                    "'runtime.failed'", "'task.failed'")) {
                assertTrue(sql.contains(lifecycle), lifecycle);
            }
            org.junit.jupiter.api.Assertions.assertEquals(3, bound.getParameterMappings().size(),
                    "tenant, workitem and one binding per dispatch id");
            String emptySql = statement.getBoundSql(java.util.Map.of("tenantId", 7L, "workitemId", 100L,
                    "dispatchIds", java.util.List.<Long>of())).getSql().replaceAll("\\s+", " ");
            assertTrue(emptySql.contains("e.dispatch_id IN (NULL)"),
                    "a workitem without dispatches must not render the syntax error IN ()");
        }
    }

    @Test
    void workitemTimelineRequiresMatchingWorkitemDispatchSource() throws Exception {
        String xml = new String(getClass().getResourceAsStream(
                "/mapping/DispatchRuntimeEventDao.xml").readAllBytes(), StandardCharsets.UTF_8);
        int start = xml.indexOf("id=\"listByWorkitem\"");
        int end = xml.indexOf("</select>", start);
        String sql = xml.substring(start, end);

        assertTrue(sql.contains("EXISTS"));
        assertTrue(sql.contains("d.tenant_id = #{tenantId}"));
        assertTrue(sql.contains("d.source_type = 'WORKITEM'"));
        assertTrue(sql.contains("d.workitem_id = #{workitemId}"));
        assertTrue(sql.contains("d.id = e.dispatch_id"));
    }

    @Test
    void traceProjectionExcludesAgentMessagesAndKeepsArrivalOrder() throws Exception {
        String xml = new String(getClass().getResourceAsStream(
                "/mapping/DispatchRuntimeEventDao.xml").readAllBytes(), StandardCharsets.UTF_8);
        int start = xml.indexOf("id=\"listByDispatchForTrace\"");
        assertTrue(start >= 0, "listByDispatchForTrace select must exist");
        int end = xml.indexOf("</select>", start);
        String sql = xml.substring(start, end).replace("&lt;", "<").replace("&gt;", ">");

        assertTrue(sql.contains("tenant_id = #{tenantId}"));
        assertTrue(sql.contains("dispatch_id = #{dispatchId}"));
        assertTrue(sql.contains("event_type <> 'agent.message'"));
        assertTrue(sql.contains("ORDER BY id ASC"));

        int latestStart = xml.indexOf("id=\"findLatestIdForTrace\"");
        assertTrue(latestStart >= 0, "findLatestIdForTrace select must exist");
        String latestSql = xml.substring(latestStart, xml.indexOf("</select>", latestStart))
                .replace("&lt;", "<").replace("&gt;", ">");
        assertTrue(latestSql.contains("MAX(id)"));
        assertTrue(latestSql.contains("event_type <> 'agent.message'"));
        assertTrue(latestSql.contains("tenant_id = #{tenantId}"));
        assertTrue(latestSql.contains("dispatch_id = #{dispatchId}"));
    }

    @Test
    void batchUpsertKeepsIdempotentKeyAndTruncatedDetailSemantics() throws Exception {
        org.apache.ibatis.session.Configuration config = new org.apache.ibatis.session.Configuration();
        try (var input = getClass().getResourceAsStream("/mapping/DispatchRuntimeEventDao.xml")) {
            new org.apache.ibatis.builder.xml.XMLMapperBuilder(input, config,
                    "mapping/DispatchRuntimeEventDao.xml", config.getSqlFragments()).parse();
        }
        String statement = DispatchRuntimeEventDao.class.getName() + ".insertBatch";
        assertTrue(config.hasStatement(statement));
        DispatchRuntimeEventDO first = new DispatchRuntimeEventDO();
        first.setTenantId(1L);
        first.setWorkitemId(2L);
        first.setDispatchId(3L);
        DispatchRuntimeEventDO second = new DispatchRuntimeEventDO();
        second.setTenantId(1L);
        second.setWorkitemId(2L);
        second.setDispatchId(3L);

        String sql = config.getMappedStatement(statement)
                .getBoundSql(java.util.Map.of("list", java.util.List.of(first, second))).getSql();

        assertTrue(sql.contains("INSERT INTO dispatch_runtime_event"));
        assertTrue(sql.contains("ON DUPLICATE KEY UPDATE"));
        assertTrue(sql.contains("seq = VALUES(seq)"));
        assertTrue(sql.contains("detail_json = CASE"));
        assertTrue(sql.contains("$.truncated"));
        org.junit.jupiter.api.Assertions.assertEquals(30L,
                sql.chars().filter(character -> character == '?').count());
    }

    @Test
    void activityTimelineUsesPersistentArrivalOrderWithoutSequenceFallback() throws Exception {
        String xml = new String(getClass().getResourceAsStream(
                "/mapping/DispatchRuntimeEventDao.xml").readAllBytes(), StandardCharsets.UTF_8);
        int start = xml.indexOf("id=\"listByDispatchInArrivalOrder\"");
        int end = xml.indexOf("</select>", start);
        String sql = xml.substring(start, end);

        assertTrue(sql.contains("ORDER BY id ASC"));
        assertFalse(sql.contains("COALESCE(seq, id)"));
    }

    @Test
    void liveActivityWindowIsBoundedScopedAndBudgeted() throws Exception {
        String xml = new String(getClass().getResourceAsStream(
                "/mapping/DispatchRuntimeEventDao.xml").readAllBytes(), StandardCharsets.UTF_8);
        int start = xml.indexOf("id=\"selectLiveActivityWindow\"");
        assertTrue(start >= 0, "selectLiveActivityWindow must exist");
        int end = xml.indexOf("</select>", start);
        String sql = xml.substring(start, end);

        assertTrue(sql.contains("tenant_id = #{tenantId}"));
        assertTrue(sql.contains("dispatch_id = #{dispatchId}"));
        assertTrue(sql.contains("ORDER BY id DESC LIMIT #{lookahead}"),
                "a first page must read the newest rows, not the whole history");
        assertTrue(sql.contains("p.position_in_page &lt;= #{limit}"));
        assertTrue(sql.contains("p.used_bytes &lt;= #{maxBytes}"),
                "the cumulative payload budget bounds the read and the response");
        assertTrue(sql.contains("LEAD(id) OVER recent AS older_id"),
                "the older lookahead id tells the client whether history remains");
        assertFalse(sql.contains("${"));
    }

    @Test
    void dispatchAfterIdCursorRequiresTenantIsolationAndStrictlyGreaterId() throws Exception {
        String xml = new String(getClass().getResourceAsStream(
                "/mapping/DispatchRuntimeEventDao.xml").readAllBytes(), StandardCharsets.UTF_8);
        int start = xml.indexOf("id=\"listByDispatchAfterId\"");
        assertTrue(start >= 0, "listByDispatchAfterId select must exist");
        int end = xml.indexOf("</select>", start);
        assertTrue(end > start, "listByDispatchAfterId select must be closed");
        String sql = xml.substring(start, end);
        String normalized = sql.replace("&gt;", ">").replace("&lt;", "<");

        assertTrue(normalized.contains("tenant_id = #{tenantId}"));
        assertTrue(normalized.contains("dispatch_id = #{dispatchId}"));
        assertTrue(normalized.contains("id > #{afterId}"));
        assertFalse(normalized.contains("id >= #{afterId}"),
                "afterId cursor must be strictly greater, otherwise reconnect re-delivers the cursor row");
        assertTrue(normalized.contains("ORDER BY id ASC"));
        assertFalse(normalized.contains("COALESCE(seq, id)"),
                "failover re-runs restart the runtime-numbered seq, so the cursor must follow arrival id");
        assertFalse(sql.contains("${"));
    }
}
