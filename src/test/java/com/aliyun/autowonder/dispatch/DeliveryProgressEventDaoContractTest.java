package com.aliyun.autowonder.dispatch;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeliveryProgressEventDaoContractTest {

    @Test
    void customProgressProjectionKeepsPlanHistoryAndExcludesAgentMessagesInBothSchemas() throws Exception {
        for (String databaseId : java.util.List.of("autowonder-source-aware", "autowonder-legacy")) {
            org.apache.ibatis.session.Configuration config = new org.apache.ibatis.session.Configuration();
            config.setDatabaseId(databaseId);
            try (var input = getClass().getResourceAsStream("/mapping/DeliveryProgressEventDao.xml")) {
                new org.apache.ibatis.builder.xml.XMLMapperBuilder(input, config,
                        "mapping/DeliveryProgressEventDao.xml", config.getSqlFragments()).parse();
            }
            assertTrue(config.hasStatement(DeliveryProgressEventDao.class.getName() + ".streamForProgress"));
            String sql = config.getMappedStatement(DeliveryProgressEventDao.class.getName() + ".streamForProgress")
                    .getBoundSql(java.util.Map.of("tenantId", 7L, "dispatchIds", java.util.List.of(10L))).getSql();
            assertTrue(sql.contains("CASE WHEN e.event_type IN ('workflow.plan_applied', 'step.timing', 'step.started') THEN e.detail_json ELSE NULL END"));
            assertTrue(sql.contains("e.dispatch_id IN"));
            assertTrue(sql.contains("e.event_type NOT IN ('operation.timing', 'agent.message')"));
            assertTrue(sql.contains("ORDER BY e.id ASC"));
            assertFalse(sql.contains("LIMIT"));
            assertFalse(sql.contains("JOIN dispatch"));
            try (var db = java.sql.DriverManager.getConnection("jdbc:h2:mem:delivery-progress-" + databaseId);
                 var schema = db.createStatement()) {
                schema.execute("CREATE TABLE dispatch_runtime_event(id BIGINT, tenant_id BIGINT, workitem_id BIGINT, dispatch_id BIGINT, agent_id BIGINT, event_id VARCHAR, seq BIGINT, event_type VARCHAR, step_id BIGINT, step_key VARCHAR, step_order INT, step_name VARCHAR, message VARCHAR, error VARCHAR, detail_json VARCHAR, event_time TIMESTAMP, gmt_create TIMESTAMP)");
                schema.execute("INSERT INTO dispatch_runtime_event(id,tenant_id,workitem_id,dispatch_id,event_type,detail_json) VALUES(1,7,100,10,'step.timing','timing')");
                schema.execute("INSERT INTO dispatch_runtime_event(id,tenant_id,workitem_id,dispatch_id,event_type,detail_json) VALUES(2,7,100,10,'workflow.plan_applied','plan')");
                schema.execute("INSERT INTO dispatch_runtime_event(id,tenant_id,workitem_id,dispatch_id,event_type,detail_json) VALUES(3,7,100,10,'agent.message','private')");
                schema.execute("INSERT INTO dispatch_runtime_event(id,tenant_id,workitem_id,dispatch_id,event_type,detail_json) VALUES(4,7,100,10,'step.started','{\"stepAttempt\":2}')");
                schema.execute("INSERT INTO dispatch_runtime_event(id,tenant_id,workitem_id,dispatch_id,event_type,detail_json) VALUES(5,7,200,11,'step.started','other')");
                try (var query = db.prepareStatement(sql)) {
                    query.setLong(1, 7); query.setLong(2, 10L);
                    try (var rows = query.executeQuery()) {
                        assertTrue(rows.next()); org.junit.jupiter.api.Assertions.assertEquals("timing", rows.getString("detail_json"));
                        assertTrue(rows.next()); org.junit.jupiter.api.Assertions.assertEquals("plan", rows.getString("detail_json"));
                        assertTrue(rows.next()); org.junit.jupiter.api.Assertions.assertEquals("{\"stepAttempt\":2}", rows.getString("detail_json"));
                        assertFalse(rows.next());
                    }
                }
            }
        }
    }
}
