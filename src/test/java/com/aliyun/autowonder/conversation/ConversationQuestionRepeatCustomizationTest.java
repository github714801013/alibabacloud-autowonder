package com.aliyun.autowonder.conversation;

import com.aliyun.autowonder.access.WorkspaceAccessLevel;
import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.json.JSONObject;
import com.aliyun.autowonder.mcp.McpAccessTokenService;
import com.aliyun.autowonder.redis.RedisManager;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.context.ApplicationEventPublisher;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConversationQuestionRepeatCustomizationTest {

    @Test
    void settledCardOfSameTurnIsReused() {
        ConversationQuestionRepeatDao repeatDao = mock(ConversationQuestionRepeatDao.class);
        AgentConversationElicitationDO card = new AgentConversationElicitationDO();
        card.setRequestId("mcpq-1");
        card.setStatus("ANSWERED");
        card.setSchemaJson(schema("调拨来源", "13", "16"));
        card.setAnswerJson("{\"q1\":\"13\"}");
        when(repeatDao.listToolCardsByTurn(1L, 10L, 20L, "mcpq-")).thenReturn(List.of(card));

        AspectJProxyFactory factory = new AspectJProxyFactory(service());
        factory.addAspect(new ConversationQuestionRepeatCustomization(repeatDao));
        ConversationQuestionToolService proxy = factory.getProxy();

        Map<String, Object> answered = proxy.ask(principal(), args("调拨来源", "13", "16"));
        assertEquals("answered", answered.get("status"));
        assertEquals("13", ((JSONObject) answered.get("answers")).getString("q1"));

        card.setSchemaJson(multiSelectSchema("调拨来源", "13", "16"));
        card.setAnswerJson("{\"q1\":[\"13\"]}");
        Map<String, Object> multi = proxy.ask(principal(), args("调拨来源", "13", "16"));
        assertEquals("answered", multi.get("status"));
        assertEquals(1, ((JSONObject) multi.get("answers")).getJSONArray("q1").size());

        card.setStatus("EXPIRED");
        card.setAnswerJson(null);
        Map<String, Object> expired = proxy.ask(principal(), args("调拨来源", "13", "16"));
        assertEquals("expired", expired.get("status"));
        assertFalse(expired.containsKey("answers"));

        for (String status : List.of("DECLINED", "CANCELED")) {
            card.setStatus(status);
            Map<String, Object> terminal = proxy.ask(principal(), args("调拨来源", "13", "16"));
            assertEquals(status.toLowerCase(java.util.Locale.ROOT), terminal.get("status"));
            assertFalse(terminal.containsKey("answers"));
        }
    }

    @Test
    void unmatchedOrFailedLookupFallsBackToUpstream() {
        ConversationQuestionRepeatDao repeatDao = mock(ConversationQuestionRepeatDao.class);
        AgentConversationElicitationDao elicitationDao = mock(AgentConversationElicitationDao.class);
        ConversationQuestionToolService service = service(elicitationDao);
        setField(service, "waitSeconds", 1);
        when(elicitationDao.insertIfAbsent(any())).thenReturn(1);
        when(elicitationDao.settleIfPending(eq(1L), eq(10L), any(), eq("EXPIRED"), isNull()))
                .thenReturn(1);
        AspectJProxyFactory factory = new AspectJProxyFactory(service);
        factory.addAspect(new ConversationQuestionRepeatCustomization(repeatDao));
        ConversationQuestionToolService proxy = factory.getProxy();

        when(repeatDao.listToolCardsByTurn(1L, 10L, 20L, "mcpq-")).thenReturn(List.of());
        assertEquals("expired", proxy.ask(principal(), args("调拨来源", "13", "16")).get("status"));
        verify(elicitationDao, times(1)).insertIfAbsent(any());

        AgentConversationElicitationDO pending = new AgentConversationElicitationDO();
        pending.setRequestId("mcpq-pending");
        pending.setStatus("PENDING");
        pending.setSchemaJson(schema("调拨来源", "13", "16"));
        when(repeatDao.listToolCardsByTurn(1L, 10L, 20L, "mcpq-")).thenReturn(List.of(pending));
        assertEquals("expired", proxy.ask(principal(), args("调拨来源", "13", "16")).get("status"));
        verify(elicitationDao, times(2)).insertIfAbsent(any());

        when(repeatDao.listToolCardsByTurn(1L, 10L, 20L, "mcpq-"))
                .thenThrow(new RuntimeException("db down"));
        assertEquals("expired", proxy.ask(principal(), args("调拨来源", "13", "16")).get("status"));
        verify(elicitationDao, times(3)).insertIfAbsent(any());
    }

    private static ConversationQuestionToolService service() {
        return service(mock(AgentConversationElicitationDao.class));
    }

    private static ConversationQuestionToolService service(AgentConversationElicitationDao elicitationDao) {
        AgentConversationDao conversationDao = mock(AgentConversationDao.class);
        AgentConversationTurnDao turnDao = mock(AgentConversationTurnDao.class);
        ConversationRuntimePresence runtimePresence = mock(ConversationRuntimePresence.class);
        ConversationBrowserEventPublisher browserEventPublisher = mock(ConversationBrowserEventPublisher.class);
        RedisManager redisManager = mock(RedisManager.class);
        AgentConversationDO conversation = new AgentConversationDO();
        conversation.setExecutorId(7L);
        when(conversationDao.findById(1L, 10L)).thenReturn(conversation);
        when(runtimePresence.isExecutorOnline(7L)).thenReturn(true);
        when(runtimePresence.supportsProtocolFeature(7L, ConversationProtocolFeatures.ACP_INTERACTION))
                .thenReturn(true);
        return new ConversationQuestionToolService(elicitationDao, conversationDao, turnDao,
                runtimePresence, browserEventPublisher, redisManager, mock(ApplicationEventPublisher.class));
    }

    private static String schema(String header, String... labels) {
        JSONObject first = new JSONObject();
        first.put("title", header);
        first.put("description", "本次修复覆盖哪些自动调拨来源（transfer_from_type）？本次报障路径为 13 苹果调拨分货。");
        first.put("type", "string");
        List<Map<String, Object>> options = new ArrayList<>();
        for (String label : labels) {
            options.add(Map.of("const", label));
        }
        first.put("oneOf", options);
        JSONObject properties = new JSONObject();
        properties.put("q1", first);
        JSONObject root = new JSONObject();
        root.put("type", "object");
        root.put("properties", properties);
        return JSON.toJSONString(root);
    }

    private static String multiSelectSchema(String header, String... labels) {
        JSONObject first = new JSONObject();
        first.put("title", header);
        first.put("type", "array");
        List<Map<String, Object>> options = new ArrayList<>();
        for (String label : labels) {
            options.add(Map.of("const", label));
        }
        first.put("items", Map.of("anyOf", options));
        JSONObject properties = new JSONObject();
        properties.put("q1", first);
        JSONObject root = new JSONObject();
        root.put("type", "object");
        root.put("properties", properties);
        return JSON.toJSONString(root);
    }

    private static Map<String, Object> args(String header, String... labels) {
        List<Map<String, Object>> options = new ArrayList<>();
        for (String label : labels) {
            options.add(Map.of("label", label));
        }
        return Map.of("questions", List.of(Map.of(
                "header", header, "question", "选哪个", "options", options)));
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

    private static McpAccessTokenService.Principal principal() {
        return new McpAccessTokenService.Principal(1L, 2L, 3L, WorkspaceAccessLevel.READ_WRITE,
                McpAccessTokenService.CredentialType.CONVERSATION,
                new McpAccessTokenService.ExecutionScope(10L, 20L, 1, 7L, 5L, 6L));
    }
}
