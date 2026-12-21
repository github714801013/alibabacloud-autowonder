package com.aliyun.autowonder.conversation;

import com.aliyun.autowonder.access.WorkspaceAccessLevel;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.json.JSONObject;
import com.aliyun.autowonder.mcp.McpAccessTokenService;
import com.aliyun.autowonder.redis.RedisManager;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.context.ApplicationEventPublisher;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConversationQuestionRepeatCustomizationTest {

    private static final long TENANT = 1L;
    private static final long CONVERSATION = 10L;
    private static final long OLD_TURN = 10L;
    private static final long CURRENT_TURN = 20L;
    private static final String HEADER = "明细粒度";
    private static final String QUESTION = "大件 PPID 的明细按什么粒度展示？";
    private static final String LABEL_A = "一行一个 MKC 序列号（推荐）";
    private static final String LABEL_B = "保持聚合行";

    @Test
    void settledCardOfSameTurnIsReused() {
        String schema = schemaOf(List.of(field(HEADER, QUESTION, List.of("13", "16"))));
        ConversationQuestionRepeatDao repeatDao = daoReturning(
                card(CURRENT_TURN, "mcpq-1", "ANSWERED", schema, "{\"q1\":\"13\"}"));

        Map<String, Object> answered = proxy(repeatDao, mock(AgentConversationElicitationDao.class))
                .ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16"));
        assertEquals("answered", answered.get("status"));
        assertEquals("13", ((JSONObject) answered.get("answers")).getString("q1"));

        AgentConversationElicitationDO multi = card(CURRENT_TURN, "mcpq-1", "ANSWERED",
                multiSelectSchema(HEADER, QUESTION, "13", "16"), "{\"q1\":[\"13\"]}");
        assertEquals(1, ((JSONObject) proxy(daoReturning(multi), mock(AgentConversationElicitationDao.class))
                .ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16")).get("answers"))
                .getJSONArray("q1").size());

        for (String status : List.of("EXPIRED", "DECLINED", "CANCELED")) {
            AgentConversationElicitationDO settled =
                    card(CURRENT_TURN, "mcpq-1", status, schema, null);
            Map<String, Object> result =
                    proxy(daoReturning(settled), mock(AgentConversationElicitationDao.class))
                            .ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16"));
            assertEquals(status.toLowerCase(java.util.Locale.ROOT), result.get("status"));
            assertFalse(result.containsKey("answers"));
        }
    }

    /** 事故形态：上一轮 ANSWERED、新 turn 重问只看到 DECLINED 副本，答案必须跨轮可见。 */
    @Test
    void crossTurnAnsweredCardIsReplayed() {
        String schema = schemaOf(List.of(field(HEADER, QUESTION, List.of("13", "16"))));
        ConversationQuestionRepeatDao repeatDao = daoReturning(
                card(CURRENT_TURN, "mcpq-new", "DECLINED", schema, null),
                card(OLD_TURN, "mcpq-old", "ANSWERED", schema, "{\"q1\":\"13\"}"));

        Map<String, Object> result = proxy(repeatDao, mock(AgentConversationElicitationDao.class))
                .ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16"));

        assertEquals("answered", result.get("status"));
        assertEquals("13", ((JSONObject) result.get("answers")).getString("q1"));
    }

    /** 事故的四题形态：q1–q4 答案必须原样透传，且选项文案漂移时只能靠题干签名命中。 */
    @Test
    void crossTurnFourQuestionAnswersAreReplayed() {
        String schema = schemaOf(List.of(
                field("明细粒度", "大件 PPID 的明细按什么粒度展示？", List.of("一行一个 MKC 序列号", LABEL_B)),
                field("生效范围", "应用到哪些位置？", List.of("弹窗+方案5+导出", "仅明细弹窗")),
                field("混合结果", "混合时 MKCID 列如何处理？", List.of("显示列", "不显示列")),
                field("金额库龄", "库存金额和库龄如何取值？", List.of("按序列取值", "按聚合行均摊"))));
        ConversationQuestionRepeatDao repeatDao = daoReturning(
                card(CURRENT_TURN, "mcpq-new", "DECLINED", schema, null),
                card(OLD_TURN, "mcpq-old", "ANSWERED", schema,
                        "{\"q1\":\"一行一个 MKC 序列号\",\"q2\":\"弹窗+方案5+导出\","
                                + "\"q3\":\"显示列\",\"q4\":\"按序列取值\"}"));

        Map<String, Object> result = proxy(repeatDao, mock(AgentConversationElicitationDao.class))
                .ask(principal(CURRENT_TURN), argsOf(List.of(
                        question("明细粒度", "大件 PPID 的明细按什么粒度展示？",
                                "一行一个 MKC 序列号（推荐）", LABEL_B),
                        question("生效范围", "应用到哪些位置？", "弹窗+方案5+导出", "仅明细弹窗"),
                        question("混合结果", "混合时 MKCID 列如何处理？", "显示列", "不显示列"),
                        question("金额库龄", "库存金额和库龄如何取值？", "按序列取值", "按聚合行均摊"))));

        assertEquals("answered", result.get("status"));
        JSONObject answers = (JSONObject) result.get("answers");
        assertEquals("一行一个 MKC 序列号", answers.getString("q1"));
        assertEquals("弹窗+方案5+导出", answers.getString("q2"));
        assertEquals("显示列", answers.getString("q3"));
        assertEquals("按序列取值", answers.getString("q4"));
    }

    /** 题干全等时容忍选项文案漂移；题干不同但首题选项 label 多重集相同时按选项命中。 */
    @Test
    void contentSignaturesTolerateQuestionAndOptionDrift() {
        String schema = schemaOf(List.of(field(HEADER, QUESTION,
                List.of("保持 PPID+门店+类别聚合行", LABEL_B))));
        AgentConversationElicitationDao elicitationDao = mock(AgentConversationElicitationDao.class);
        ConversationQuestionToolService proxy = proxy(daoReturning(
                card(OLD_TURN, "mcpq-old", "ANSWERED", schema, "{\"q1\":\"保持聚合行\"}")),
                elicitationDao);

        Map<String, Object> byQuestions = proxy.ask(principal(CURRENT_TURN),
                args(HEADER, QUESTION, LABEL_B, "保持聚合行（模型改写）"));
        assertEquals("answered", byQuestions.get("status"));

        Map<String, Object> byOptions = proxy.ask(principal(CURRENT_TURN),
                args(HEADER, "大件明细怎么展示？", LABEL_B, "保持 PPID+门店+类别聚合行"));
        assertEquals("answered", byOptions.get("status"));

        // 后几题 header/题干漂移，但首题 header、题数与首题选项 label 不变：按选项命中。
        String threeSchema = schemaOf(List.of(
                field(HEADER, QUESTION, List.of(LABEL_A, LABEL_B)),
                field("生效范围", "应用到哪些位置？", List.of("弹窗+方案5+导出", "仅明细弹窗")),
                field("混合结果", "混合时 MKCID 列如何处理？", List.of("显示列", "不显示列"))));
        ConversationQuestionToolService threeProxy = proxy(daoReturning(
                card(OLD_TURN, "mcpq-old", "ANSWERED", threeSchema, "{\"q1\":\"保持聚合行\"}")),
                elicitationDao);
        Map<String, Object> drifted = threeProxy.ask(principal(CURRENT_TURN), argsOf(List.of(
                question(HEADER, QUESTION, LABEL_A, LABEL_B),
                question("作用范围", "应用位置有哪些？", "弹窗+方案5+导出", "仅明细弹窗"),
                question("混合类型", "混合结果如何展示？", "显示列", "不显示列"))));
        assertEquals("answered", drifted.get("status"));
    }

    /** 较新的 DECLINED 不得遮蔽较早的 ANSWERED；多个 ANSWERED 取最新一张。 */
    @Test
    void answeredWinsOverNewerTerminalCardAndNewestAnsweredWins() {
        String schema = schemaOf(List.of(field(HEADER, QUESTION, List.of("13", "16"))));
        AgentConversationElicitationDao elicitationDao = mock(AgentConversationElicitationDao.class);

        Map<String, Object> shadowed = proxy(daoReturning(
                card(CURRENT_TURN, "mcpq-declined", "DECLINED", schema, null),
                card(CURRENT_TURN, "mcpq-answered", "ANSWERED", schema, "{\"q1\":\"13\"}")),
                elicitationDao).ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16"));
        assertEquals("answered", shadowed.get("status"));

        Map<String, Object> newest = proxy(daoReturning(
                card(CURRENT_TURN, "mcpq-a3", "ANSWERED", schema, "{\"q1\":\"16\"}"),
                card(CURRENT_TURN, "mcpq-a2", "ANSWERED", schema, "{\"q1\":\"13\"}")),
                elicitationDao).ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16"));
        assertEquals("16", ((JSONObject) newest.get("answers")).getString("q1"));
    }

    /** 当前轮同题 PENDING 且工具等待已到期时回放 expired，不再交回上游新建重复卡片。 */
    @Test
    void currentTurnPendingReplaysExpiredWithoutNewCard() {
        String schema = schemaOf(List.of(field(HEADER, QUESTION, List.of("13", "16"))));
        AgentConversationElicitationDao elicitationDao = fallbackDao();
        AgentConversationElicitationDO pending =
                card(CURRENT_TURN, "mcpq-pending", "PENDING", schema, null);
        pending.setGmtCreate(new Date(System.currentTimeMillis() - 2000L));
        ConversationQuestionToolService proxy = proxy(daoReturning(
                pending,
                card(OLD_TURN, "mcpq-old", "ANSWERED", schema, "{\"q1\":\"13\"}")), elicitationDao);

        assertEquals("expired", proxy.ask(principal(CURRENT_TURN),
                args(HEADER, QUESTION, "13", "16")).get("status"));
        verify(elicitationDao, never()).insertIfAbsent(any());
    }

    /** 当前轮待答卡的工具等待仍在窗口内时交回上游，不提前告诉模型已超时。 */
    @Test
    void currentTurnPendingWithinWaitWindowFallsBackToUpstream() {
        String schema = schemaOf(List.of(field(HEADER, QUESTION, List.of("13", "16"))));
        AgentConversationElicitationDao elicitationDao = fallbackDao();
        when(elicitationDao.listPendingByTurn(TENANT, CURRENT_TURN))
                .thenReturn(List.of(card(CURRENT_TURN, "mcpq-active", "PENDING", schema, null)));
        ConversationQuestionToolService proxy = proxy(daoReturning(
                card(CURRENT_TURN, "mcpq-active", "PENDING", schema, null)), elicitationDao);

        BizException error = assertThrows(BizException.class, () -> proxy.ask(principal(CURRENT_TURN),
                args(HEADER, QUESTION, "13", "16")));

        assertEquals(ErrorCode.CONFLICT.getCode(), error.getCode());
        verify(elicitationDao, never()).insertIfAbsent(any());
    }

    /** 上一轮遗留的 PENDING 不阻塞更早的真实答案；只有遗留 PENDING 时回放 expired，不再新建重复卡片。 */
    @Test
    void previousTurnPendingReplaysExpiredAndDoesNotBlockAnswered() {
        String schema = schemaOf(List.of(field(HEADER, QUESTION, List.of("13", "16"))));
        assertEquals("answered", proxy(daoReturning(
                card(OLD_TURN, "mcpq-pending", "PENDING", schema, null),
                card(OLD_TURN, "mcpq-answered", "ANSWERED", schema, "{\"q1\":\"13\"}")),
                mock(AgentConversationElicitationDao.class)).ask(principal(CURRENT_TURN),
                args(HEADER, QUESTION, "13", "16")).get("status"));

        AgentConversationElicitationDao elicitationDao = fallbackDao();
        assertEquals("expired", proxy(daoReturning(
                card(OLD_TURN, "mcpq-pending-only", "PENDING", schema, null)), elicitationDao)
                .ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16")).get("status"));
        verify(elicitationDao, never()).insertIfAbsent(any());
    }

    /** 硬门控不满足、窗口外、坏 schema、ANSWERED 无答案时放行上游。 */
    @Test
    void hardGateAndBadDataFallBackToUpstream() {
        AgentConversationElicitationDao elicitationDao = fallbackDao();

        String twoQuestions = schemaOf(List.of(
                field(HEADER, QUESTION, List.of("13", "16")),
                field("生效范围", "应用到哪些位置？", List.of("弹窗", "导出"))));
        assertEquals("expired", proxy(daoReturning(card(OLD_TURN, "mcpq-two", "ANSWERED",
                twoQuestions, "{\"q1\":\"13\"}")), elicitationDao)
                .ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16")).get("status"));

        AgentConversationElicitationDO old = card(OLD_TURN, "mcpq-old", "ANSWERED",
                schemaOf(List.of(field(HEADER, QUESTION, List.of("13", "16")))), "{\"q1\":\"13\"}");
        old.setGmtCreate(new Date(System.currentTimeMillis() - 31 * 60_000L));
        assertEquals("expired", proxy(daoReturning(old), elicitationDao)
                .ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16")).get("status"));

        assertEquals("expired", proxy(daoReturning(
                card(OLD_TURN, "mcpq-bad", "ANSWERED", "not-json", "{\"q1\":\"13\"}")), elicitationDao)
                .ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16")).get("status"));

        assertEquals("expired", proxy(daoReturning(
                card(OLD_TURN, "mcpq-empty", "ANSWERED",
                        schemaOf(List.of(field(HEADER, QUESTION, List.of("13", "16")))), null)),
                elicitationDao).ask(principal(CURRENT_TURN),
                args(HEADER, QUESTION, "13", "16")).get("status"));

        assertEquals("expired", proxy(daoReturning(card(OLD_TURN, "mcpq-header", "ANSWERED",
                schemaOf(List.of(field("其他标题", QUESTION, List.of("13", "16")))),
                "{\"q1\":\"13\"}")), elicitationDao)
                .ask(principal(CURRENT_TURN), args(HEADER, QUESTION, "13", "16")).get("status"));

        assertEquals("expired", proxy(daoReturning(card(OLD_TURN, "mcpq-bad-answer", "ANSWERED",
                schemaOf(List.of(field(HEADER, QUESTION, List.of("13", "16")))), "not-json")),
                elicitationDao).ask(principal(CURRENT_TURN),
                args(HEADER, QUESTION, "13", "16")).get("status"));

        verify(elicitationDao, times(6)).insertIfAbsent(any());
    }

    @Test
    void unmatchedOrFailedLookupFallsBackToUpstream() {
        AgentConversationElicitationDao elicitationDao = fallbackDao();
        ConversationQuestionRepeatDao repeatDao = daoReturning();
        ConversationQuestionToolService proxy = proxy(repeatDao, elicitationDao);

        assertEquals("expired", proxy.ask(principal(CURRENT_TURN),
                args(HEADER, QUESTION, "13", "16")).get("status"));
        verify(elicitationDao, times(1)).insertIfAbsent(any());

        when(repeatDao.listToolCardsSince(eq(TENANT), eq(CONVERSATION), eq("mcpq-"),
                any(Date.class), eq(50))).thenThrow(new RuntimeException("db down"));
        assertEquals("expired", proxy.ask(principal(CURRENT_TURN),
                args(HEADER, QUESTION, "13", "16")).get("status"));
        verify(elicitationDao, times(2)).insertIfAbsent(any());
    }

    private static AgentConversationElicitationDao fallbackDao() {
        AgentConversationElicitationDao elicitationDao = mock(AgentConversationElicitationDao.class);
        when(elicitationDao.insertIfAbsent(any())).thenReturn(1);
        when(elicitationDao.settleIfPending(eq(TENANT), eq(CONVERSATION), any(), eq("EXPIRED"),
                isNull())).thenReturn(1);
        return elicitationDao;
    }

    private static ConversationQuestionRepeatDao daoReturning(AgentConversationElicitationDO... cards) {
        ConversationQuestionRepeatDao repeatDao = mock(ConversationQuestionRepeatDao.class);
        when(repeatDao.listToolCardsSince(eq(TENANT), eq(CONVERSATION), eq("mcpq-"),
                any(Date.class), eq(50))).thenReturn(List.of(cards));
        return repeatDao;
    }

    private static ConversationQuestionToolService proxy(ConversationQuestionRepeatDao repeatDao,
            AgentConversationElicitationDao elicitationDao) {
        ConversationQuestionToolService service = service(elicitationDao);
        setField(service, "waitSeconds", 1);
        AspectJProxyFactory factory = new AspectJProxyFactory(service);
        factory.addAspect(new ConversationQuestionRepeatCustomization(repeatDao));
        return factory.getProxy();
    }

    private static ConversationQuestionToolService service(AgentConversationElicitationDao elicitationDao) {
        AgentConversationDao conversationDao = mock(AgentConversationDao.class);
        AgentConversationTurnDao turnDao = mock(AgentConversationTurnDao.class);
        ConversationRuntimePresence runtimePresence = mock(ConversationRuntimePresence.class);
        ConversationBrowserEventPublisher browserEventPublisher = mock(ConversationBrowserEventPublisher.class);
        RedisManager redisManager = mock(RedisManager.class);
        AgentConversationDO conversation = new AgentConversationDO();
        conversation.setExecutorId(7L);
        when(conversationDao.findById(TENANT, CONVERSATION)).thenReturn(conversation);
        when(runtimePresence.isExecutorOnline(7L)).thenReturn(true);
        when(runtimePresence.supportsProtocolFeature(7L, ConversationProtocolFeatures.ACP_INTERACTION))
                .thenReturn(true);
        return new ConversationQuestionToolService(elicitationDao, conversationDao, turnDao,
                runtimePresence, browserEventPublisher, redisManager, mock(ApplicationEventPublisher.class));
    }

    private static AgentConversationElicitationDO card(long turnId, String requestId, String status,
            String schemaJson, String answerJson) {
        AgentConversationElicitationDO card = new AgentConversationElicitationDO();
        card.setTurnId(turnId);
        card.setRequestId(requestId);
        card.setStatus(status);
        card.setSchemaJson(schemaJson);
        card.setAnswerJson(answerJson);
        card.setGmtCreate(new Date());
        return card;
    }

    private static String schemaOf(List<Map<String, Object>> fields) {
        JSONObject properties = new JSONObject();
        for (int i = 0; i < fields.size(); i++) {
            properties.put("q" + (i + 1), fields.get(i));
        }
        JSONObject root = new JSONObject();
        root.put("type", "object");
        root.put("properties", properties);
        return JSON.toJSONString(root);
    }

    private static Map<String, Object> field(String header, String question, List<String> labels) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("title", header);
        field.put("description", question);
        field.put("type", "string");
        List<Map<String, Object>> options = new ArrayList<>();
        for (String label : labels) {
            options.add(Map.of("const", label));
        }
        field.put("oneOf", options);
        return field;
    }

    private static String multiSelectSchema(String header, String question, String... labels) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("title", header);
        field.put("description", question);
        field.put("type", "array");
        List<Map<String, Object>> options = new ArrayList<>();
        for (String label : labels) {
            options.add(Map.of("const", label));
        }
        field.put("items", Map.of("anyOf", options));
        return schemaOf(List.of(field));
    }

    private static Map<String, Object> args(String header, String question, String... labels) {
        return argsOf(List.of(question(header, question, labels)));
    }

    private static Map<String, Object> argsOf(List<Map<String, Object>> questions) {
        return Map.of("questions", questions);
    }

    private static Map<String, Object> question(String header, String question, String... labels) {
        List<Map<String, Object>> options = new ArrayList<>();
        for (String label : labels) {
            options.add(Map.of("label", label));
        }
        return Map.of("header", header, "question", question, "options", options);
    }

    private static void setField(Object target, String name, Object value) {
        try {
            java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static McpAccessTokenService.Principal principal(long turnId) {
        return new McpAccessTokenService.Principal(TENANT, 2L, 3L, WorkspaceAccessLevel.READ_WRITE,
                McpAccessTokenService.CredentialType.CONVERSATION,
                new McpAccessTokenService.ExecutionScope(CONVERSATION, turnId, 1, 7L, 5L, 6L));
    }
}
