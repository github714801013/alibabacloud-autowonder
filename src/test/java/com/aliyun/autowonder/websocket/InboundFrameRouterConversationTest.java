package com.aliyun.autowonder.websocket;

import com.aliyun.autowonder.artifact.ArtifactService;
import com.aliyun.autowonder.conversation.AgentConversationService;
import com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue;
import com.aliyun.autowonder.conversation.ConversationTurnEventService;
import com.aliyun.autowonder.dispatch.DispatchPauseService;
import com.aliyun.autowonder.dispatch.DispatchService;
import com.aliyun.autowonder.dispatch.HandoffService;
import com.aliyun.autowonder.guidance.GuidanceService;
import com.aliyun.autowonder.guidance.InteractionWorkflowService;
import com.aliyun.autowonder.skill.RuntimeMcpConnectionTestService;
import javax.websocket.CloseReason;
import javax.websocket.RemoteEndpoint;
import javax.websocket.Session;
import java.util.ArrayDeque;
import java.util.List;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class InboundFrameRouterConversationTest {

    private static final String USAGE_FRAME = "{\"type\":\"CONVERSATION_TURN_USAGE\",\"conversationId\":77,\"turnId\":55,"
            + "\"dispatchAttempt\":2,\"conversationDeliveryProtocolVersion\":1,\"eventSeq\":9,\"chunkIndex\":0,"
            + "\"usage\":{\"provider\":\"qoder\",\"model\":\"native\",\"credits\":0.75}}";

    private static ExecutorSession openExecutorSession() {
        ExecutorSession es = mock(ExecutorSession.class);
        Session socket = mock(Session.class);
        when(socket.isOpen()).thenReturn(true);
        when(es.getSession()).thenReturn(socket);
        when(es.getTenantId()).thenReturn(1L);
        when(es.getExecutorId()).thenReturn(9L);
        return es;
    }

    @Test
    void reliableUsageReceiptPreservesUsageIdentityWithoutTerminalEffects() throws Exception {
        ExecutorSession es = openExecutorSession();
        router.route(es, USAGE_FRAME);
        var sent = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(es).sendText(sent.capture());
        var ack = com.aliyun.autowonder.json.JSON.parseObject(sent.getValue());
        assertEquals("CONVERSATION_TURN_USAGE", ack.getString("frameType"));
        assertEquals(9L, ack.getLongValue("eventSeq"));
        assertEquals(0, ack.getIntValue("chunkIndex"));
        assertEquals(2, ack.getIntValue("dispatchAttempt"));
        verify(convSvc).recordTurnUsage(eq(1L), eq(9L), eq(77L), eq(55L), any(), eq(2));
        verify(convSvc, never()).acknowledgeTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void usageReceiptWaitsForCommitAndDoesNotConfirmRejectedOrFailedWrites() throws Exception {
        ExecutorSession es = openExecutorSession();
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            router.route(es, USAGE_FRAME);
            verify(es, never()).sendText(anyString());
            TransactionSynchronizationUtils.triggerAfterCommit();
            verify(es).sendText(contains("CONVERSATION_TURN_USAGE"));
        } finally {
            TransactionSynchronizationManager.clear();
        }
        clearInvocations(es);
        for (RuntimeException failure : List.of(new SecurityException("wrong owner"), new IllegalStateException("db unavailable"))) {
            doThrow(failure).when(convSvc).recordTurnUsage(any(), any(), any(), any(), any(), any());
            org.junit.jupiter.api.Assertions.assertThrows(failure.getClass(), () -> router.route(es, USAGE_FRAME));
        }
        verify(es, never()).sendText(anyString());
    }

    @Test
    void usageRequiresReliableIdentityAndPayload() throws Exception {
        ExecutorSession es = mock(ExecutorSession.class);
        for (String invalid : List.of(
                USAGE_FRAME.replace("\"conversationDeliveryProtocolVersion\":1", "\"conversationDeliveryProtocolVersion\":0"),
                USAGE_FRAME.replace("\"dispatchAttempt\":2", "\"dispatchAttempt\":0"),
                USAGE_FRAME.replace("\"eventSeq\":9", "\"eventSeq\":0"),
                USAGE_FRAME.replace("\"chunkIndex\":0", "\"chunkIndex\":1"),
                USAGE_FRAME.replace("\"usage\":", "\"ignored\":"))) {
            org.junit.jupiter.api.Assertions.assertThrows(SecurityException.class, () -> router.route(es, invalid));
        }
        verifyNoInteractions(convSvc);
        verify(es, never()).sendText(anyString());
    }

    @Test
    void usageDoesNotBypassManagedProofGate() {
        var ownership = mock(com.aliyun.autowonder.dispatch.ExecutionOwnershipService.class);
        when(ownership.isManagedBinding(1L, 9L)).thenReturn(true);
        router.setManagedExecution(ownership, null);
        var es = new ExecutorSession(9L, 3L, 1L, mock(Session.class));
        org.junit.jupiter.api.Assertions.assertThrows(SecurityException.class, () -> router.route(es, USAGE_FRAME));
        es.setManagedPrincipal(new com.aliyun.autowonder.dispatch.ExecutionWorkerAuthFilter.WorkerPrincipal(
                1L, 9L, 90L, 2L, "test"));
        org.junit.jupiter.api.Assertions.assertThrows(SecurityException.class, () -> router.route(es, USAGE_FRAME));
        verifyNoInteractions(convSvc);
    }

    private static String heartbeat(String conversationIds) {
        return "{\"type\":\"HEARTBEAT\",\"maxConcurrentDispatches\":1,"
                + "\"protocolFeatures\":[\"dispatch_inventory_v1\"],"
                + "\"runningDispatchIds\":[],\"ownedDispatchIds\":[],"
                + "\"runningConversationTurnIds\":" + conversationIds + ","
                + "\"dispatchInventoryReady\":true}";
    }

    private static String turnEventFrame(long eventSeq, int dispatchAttempt, int chunkIndex, int chunkCount,
            String eventType, String payloadFragment) {
        var frame = new com.aliyun.autowonder.json.JSONObject();
        frame.put("type", "CONVERSATION_TURN_EVENT");
        frame.put("conversationId", 77L);
        frame.put("turnId", 55L);
        frame.put("dispatchAttempt", dispatchAttempt);
        frame.put("conversationDeliveryProtocolVersion", 1);
        frame.put("eventSeq", eventSeq);
        frame.put("chunkIndex", chunkIndex);
        frame.put("chunkCount", chunkCount);
        frame.put("eventType", eventType);
        frame.put("payloadFragment", payloadFragment);
        return frame.toJSONString();
    }

    private final DispatchService dispatchService = mock(DispatchService.class);
    private final ArtifactService artifactService = mock(ArtifactService.class);
    private final PresenceManager presenceManager = mock(PresenceManager.class);
    private final HandoffService handoffService = mock(HandoffService.class);
    private final DispatchDrainScheduler drainScheduler = mock(DispatchDrainScheduler.class);
    private final DispatchPauseService pauseService = mock(DispatchPauseService.class);
    private final GuidanceService guidanceService = mock(GuidanceService.class);
    private final InteractionWorkflowService interactionWorkflowService = mock(InteractionWorkflowService.class);
    private final AgentConversationService convSvc = mock(AgentConversationService.class);
    private final RuntimeMcpConnectionTestService runtimeMcpConnectionTestService =
            mock(RuntimeMcpConnectionTestService.class);

    private final InboundFrameRouter router = new InboundFrameRouter(dispatchService, artifactService,
            presenceManager, handoffService, drainScheduler, pauseService, guidanceService,
            interactionWorkflowService, convSvc, null, runtimeMcpConnectionTestService);

    @Test
    void doesNotConfirmWhenTerminalPersistenceFails() throws Exception {
        ExecutorSession es = mock(ExecutorSession.class);
        when(es.getTenantId()).thenReturn(1L); when(es.getExecutorId()).thenReturn(9L);
        doThrow(new IllegalStateException("db unavailable")).when(convSvc).acknowledgeTurn(
                eq(1L), eq(9L), eq(77L), eq(55L), any(), any(), any(), any(), any(), eq(2));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> router.route(es,
                "{\"type\":\"CONVERSATION_TURN_ACK\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":2,\"conversationDeliveryProtocolVersion\":1,\"status\":\"SUCCESS\"}"));
        verify(es, never()).sendText(anyString());
    }

    @Test
    void sendsReceiptInTheCommittingTransactionCallbackExactlyOnce() throws Exception {
        ExecutorSession es = openExecutorSession();
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            router.route(es, "{\"type\":\"CONVERSATION_TURN_ACK\",\"conversationId\":77,\"turnId\":55,"
                    + "\"dispatchAttempt\":2,\"conversationDeliveryProtocolVersion\":1,\"status\":\"SUCCESS\"}");
            verify(es, never()).sendText(anyString());
            TransactionSynchronizationUtils.triggerAfterCommit();
            verify(es).sendText(contains("CONVERSATION_DELIVERY_ACK"));
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }

    @Test
    void confirmsNegotiatedTerminalDeliveryWithExactIdentity() throws Exception {
        ExecutorSession es = openExecutorSession();
        String terminal = "{\"type\":\"CONVERSATION_TURN_ACK\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":2,\"conversationDeliveryProtocolVersion\":1,\"status\":\"SUCCESS\"}";
        router.route(es, terminal);
        router.route(es, terminal);
        var sent = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(es, times(2)).sendText(sent.capture());
        assertEquals(sent.getAllValues().get(0), sent.getAllValues().get(1));
        verify(convSvc, times(2)).acknowledgeTurn(1L, 9L, 77L, 55L, "SUCCESS", null, null, null, null, 2);
        var ack = com.aliyun.autowonder.json.JSON.parseObject(sent.getAllValues().get(0));
        assertEquals("CONVERSATION_DELIVERY_ACK", ack.getString("type"));
        assertEquals("CONVERSATION_TURN_ACK", ack.getString("frameType"));
        assertEquals(2, ack.getIntValue("dispatchAttempt"));
        assertEquals(55L, ack.getLongValue("turnId"));
        assertEquals(77L, ack.getLongValue("conversationId"));
        assertEquals(0L, ack.getLongValue("eventSeq"));
        assertEquals(0, ack.getIntValue("chunkIndex"));
    }

    @Test
    void routesConversationTurnAckToService() {
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, mock(Session.class));
        String frame = "{\"type\":\"CONVERSATION_TURN_ACK\",\"conversationId\":77,\"turnId\":55,"
                + "\"status\":\"SUCCESS\",\"replyMarkdown\":\"hi\",\"sessionId\":\"s1\"}";

        router.route(es, frame);

        verify(convSvc).acknowledgeTurn(1L, 9L, 77L, 55L, "SUCCESS", null, "hi", "s1", null);
    }

    @Test
    void parsesConversationTurnUsageFromAck() {
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, mock(Session.class));
        String frame = "{\"type\":\"CONVERSATION_TURN_ACK\",\"conversationId\":77,\"turnId\":55,"
                + "\"status\":\"SUCCESS\",\"replyMarkdown\":\"hi\",\"sessionId\":\"s1\","
                + "\"usage\":{\"provider\":\"qoder\",\"model\":\"ultimate\",\"inputTokens\":1234,"
                + "\"outputTokens\":56,\"cacheReadTokens\":7,\"cacheWriteTokens\":8,"
                + "\"reasoningTokens\":9,\"credits\":0.3512}}";

        router.route(es, frame);

        var captor = org.mockito.ArgumentCaptor.forClass(
                com.aliyun.autowonder.aiusage.dto.ConversationTurnUsage.class);
        verify(convSvc).acknowledgeTurn(eq(1L), eq(9L), eq(77L), eq(55L), eq("SUCCESS"),
                isNull(), eq("hi"), eq("s1"), captor.capture());
        var usage = captor.getValue();
        assertEquals("qoder", usage.getProvider());
        assertEquals("ultimate", usage.getModel());
        assertEquals(1234L, usage.getInputTokens());
        assertEquals(56L, usage.getOutputTokens());
        assertEquals(7L, usage.getCacheReadTokens());
        assertEquals(8L, usage.getCacheWriteTokens());
        assertEquals(9L, usage.getReasoningTokens());
        assertEquals(0, new java.math.BigDecimal("0.3512").compareTo(usage.getCredits()));
    }

    @Test
    void heartbeatRecoversStaleConversationTurnsForExecutor() {
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, mock(Session.class));
        when(presenceManager.publishHeartbeat(anyLong(), anyLong(), any(), any(), any(), any(), any()))
                .thenReturn(PresenceManager.SessionMutationResult.APPLIED);

        router.route(es, heartbeat("[55]"));

        verify(convSvc).recoverStaleTurnsForExecutor(1L, 9L, java.util.Set.of(55L));
    }

    @Test
    void firstHeartbeatAfterReplacementImmediatelyRecoversInactiveTurns() {
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, mock(Session.class));
        es.markReplacementRecoveryPending();
        when(presenceManager.publishHeartbeat(anyLong(), anyLong(), any(), any(), any(), any(), any()))
                .thenReturn(PresenceManager.SessionMutationResult.APPLIED);

        router.route(es, heartbeat("[]"));

        verify(convSvc).recoverInactiveTurnsForReplacedExecutor(1L, 9L, java.util.Set.of());
        verify(convSvc, never()).recoverStaleTurnsForExecutor(anyLong(), anyLong(), any());
    }

    @Test
    void legacyHeartbeatRemainsCompatibleWithoutInventingConversationActivity() throws Exception {
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, mock(Session.class));
        when(presenceManager.publishHeartbeat(anyLong(), anyLong(), any(), any(), any(), any(), any()))
                .thenReturn(PresenceManager.SessionMutationResult.APPLIED);

        router.route(es, "{\"type\":\"HEARTBEAT\"}");

        verify(convSvc, never()).recoverStaleTurnsForExecutor(anyLong(), anyLong(), any());
        verify(presenceManager).publishHeartbeat(eq(9L), eq(3L), eq(es.getSessionId()), any(),
                isNull(), isNull(), isNull());
        verify(es.getSession(), never()).close();
    }

    @Test
    void ordinaryTurnEventIsQueuedAndReliableEventFlushesFirst() throws Exception {
        Session ws = mock(Session.class);
        javax.websocket.RemoteEndpoint.Basic basic = mock(javax.websocket.RemoteEndpoint.Basic.class);
        when(ws.getBasicRemote()).thenReturn(basic);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        com.aliyun.autowonder.conversation.ConversationTurnEventService eventService =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventService.class);
        com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue queue =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.class);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        when(queue.flushAndWait(1L, 55L)).thenReturn(true);
        when(queue.offer(any(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.Event.class),
                eq(es))).thenReturn(true);

        router.route(es, "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":1,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"text\",\"payloadFragment\":\"hi\"}");

        verify(queue).offer(any(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.Event.class),
                eq(es));
        verifyNoInteractions(eventService);
        var sent = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(basic).sendText(sent.capture());
        var bufferedAck = com.aliyun.autowonder.json.JSON.parseObject(sent.getValue());
        assertEquals("CONVERSATION_DELIVERY_ACK", bufferedAck.getString("type"));
        assertEquals("CONVERSATION_TURN_EVENT", bufferedAck.getString("frameType"));
        assertEquals(1L, bufferedAck.getLongValue("eventSeq"));

        router.route(es, "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":2,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"status\",\"payloadFragment\":\"{\\\"status\\\":\\\"running\\\"}\"}");

        var ordered = inOrder(queue, eventService);
        ordered.verify(queue).flushAndWait(1L, 55L);
        ordered.verify(eventService).persistReliableEvent(1L, 9L, 77L, 55L, 1, 2L, 0, 1,
                "status", "{\"status\":\"running\"}");
    }

    @Test
    void retransmittedTurnEventIsConfirmedWithoutEnteringQueueTwice() throws Exception {
        Session ws = mock(Session.class);
        javax.websocket.RemoteEndpoint.Basic basic = mock(javax.websocket.RemoteEndpoint.Basic.class);
        when(ws.getBasicRemote()).thenReturn(basic);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        com.aliyun.autowonder.conversation.ConversationTurnEventService eventService =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventService.class);
        com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue queue =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.class);
        when(queue.offer(any(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.Event.class),
                eq(es))).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        String frame = "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":1,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"text\",\"payloadFragment\":\"hi\"}";

        router.route(es, frame);
        router.route(es, frame);

        verify(queue, times(1)).offer(
                any(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.Event.class), eq(es));
        var sent = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(basic, times(2)).sendText(sent.capture());
        assertEquals("CONVERSATION_DELIVERY_ACK",
                com.aliyun.autowonder.json.JSON.parseObject(sent.getAllValues().get(1)).getString("type"));
    }

    @Test
    void inFlightTurnEventIsDroppedWithoutQueueingOrAck() throws Exception {
        Session ws = mock(Session.class);
        javax.websocket.RemoteEndpoint.Basic basic = mock(javax.websocket.RemoteEndpoint.Basic.class);
        when(ws.getBasicRemote()).thenReturn(basic);
        when(ws.isOpen()).thenReturn(true);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        com.aliyun.autowonder.conversation.ConversationTurnEventService eventService =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventService.class);
        com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue queue =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.class);
        when(queue.offer(any(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.Event.class),
                eq(es))).thenReturn(true);
        SessionRegistry registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        router.setFrameScheduler(new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8));
        String frame = "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":1,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"text\",\"payloadFragment\":\"hi\"}";

        router.route(es, frame);
        router.route(es, frame);

        assertEquals(1, tasks.size());
        verifyNoInteractions(queue);
        verify(basic, never()).sendText(anyString());

        tasks.remove().run();
        router.route(es, frame);

        verify(queue, times(1)).offer(
                any(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.Event.class), eq(es));
        verify(basic, times(2)).sendText(anyString());
    }

    @Test
    void bufferedRejectionAllowsRetransmissionAfterAbandon() throws Exception {
        ExecutorSession es = mock(ExecutorSession.class);
        when(es.getTenantId()).thenReturn(1L);
        when(es.getExecutorId()).thenReturn(9L);
        com.aliyun.autowonder.conversation.ConversationTurnEventService eventService =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventService.class);
        com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue queue =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.class);
        when(queue.offer(any(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.Event.class),
                eq(es))).thenReturn(false, true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        String frame = "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":3,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"text\",\"payloadFragment\":\"hi\"}";

        router.route(es, frame);

        verify(es, never()).sendText(anyString());

        router.route(es, frame);

        verify(queue, times(2)).offer(
                any(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.Event.class), eq(es));
        verify(es, times(1)).sendText(anyString());
    }

    @Test
    void bufferedRejectionSendsNoDeliveryAck() throws Exception {
        ExecutorSession es = mock(ExecutorSession.class);
        when(es.getTenantId()).thenReturn(1L);
        when(es.getExecutorId()).thenReturn(9L);
        com.aliyun.autowonder.conversation.ConversationTurnEventService eventService =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventService.class);
        com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue queue =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.class);
        when(queue.offer(any(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.Event.class),
                eq(es))).thenReturn(false);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);

        router.route(es, "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":1,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"text\",\"payloadFragment\":\"hi\"}");

        verify(es, never()).sendText(anyString());
        verifyNoInteractions(eventService);
    }

    @Test
    void reliableEventDefersWhenFlushIsNotConfirmed() throws Exception {
        ExecutorSession es = mock(ExecutorSession.class);
        when(es.getTenantId()).thenReturn(1L);
        when(es.getExecutorId()).thenReturn(9L);
        com.aliyun.autowonder.conversation.ConversationTurnEventService eventService =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventService.class);
        com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue queue =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.class);
        when(queue.flushAndWait(1L, 55L)).thenReturn(false);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);

        router.route(es, "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":2,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"status\",\"payloadFragment\":\"{\\\"status\\\":\\\"running\\\"}\"}");

        verify(eventService).isRejectable(1L, 77L, 55L, 1);
        verify(eventService, never()).persistReliableEvent(anyLong(), anyLong(), anyLong(), anyLong(),
                anyInt(), anyLong(), anyInt(), anyInt(), anyString(), anyString());
        verify(eventService, never()).persistEvent(anyLong(), anyLong(), anyLong(), anyLong(),
                anyInt(), anyLong(), anyInt(), anyInt(), anyString(), anyString());
        verify(es, never()).sendText(anyString());
    }

    @Test
    void staleReliableEventIsAckedWithoutFlushOrPersist() throws Exception {
        ExecutorSession es = mock(ExecutorSession.class);
        when(es.getTenantId()).thenReturn(1L);
        when(es.getExecutorId()).thenReturn(9L);
        com.aliyun.autowonder.conversation.ConversationTurnEventService eventService =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventService.class);
        com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue queue =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(1L, 77L, 55L, 1)).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);

        router.route(es, "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":9,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"status\",\"payloadFragment\":\"{\\\"status\\\":\\\"running\\\"}\"}");

        verify(eventService).isRejectable(1L, 77L, 55L, 1);
        verify(queue, never()).flushAndWait(anyLong(), anyLong());
        verify(eventService, never()).persistReliableEvent(anyLong(), anyLong(), anyLong(), anyLong(),
                anyInt(), anyLong(), anyInt(), anyInt(), anyString(), anyString());
        var sent = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(es).sendText(sent.capture());
        var ack = com.aliyun.autowonder.json.JSON.parseObject(sent.getValue());
        assertEquals("CONVERSATION_DELIVERY_ACK", ack.getString("type"));
        assertEquals("CONVERSATION_TURN_EVENT", ack.getString("frameType"));
        assertEquals(9L, ack.getLongValue("eventSeq"));
    }

    @Test
    void currentReliableEventStillFlushesAndPersists() throws Exception {
        ExecutorSession es = mock(ExecutorSession.class);
        when(es.getTenantId()).thenReturn(1L);
        when(es.getExecutorId()).thenReturn(9L);
        com.aliyun.autowonder.conversation.ConversationTurnEventService eventService =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventService.class);
        com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue queue =
                mock(com.aliyun.autowonder.conversation.ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(1L, 77L, 55L, 2)).thenReturn(false);
        when(queue.flushAndWait(1L, 55L)).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);

        router.route(es, "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":2,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":7,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"status\",\"payloadFragment\":\"{\\\"status\\\":\\\"running\\\"}\"}");

        var ordered = inOrder(eventService, queue);
        ordered.verify(eventService).isRejectable(1L, 77L, 55L, 2);
        ordered.verify(queue).flushAndWait(1L, 55L);
        ordered.verify(eventService).persistReliableEvent(1L, 9L, 77L, 55L, 2, 7L, 0, 1,
                "status", "{\"status\":\"running\"}");
        verify(es).sendText(anyString());
    }

    @Test
    void duplicateSingleChunkStatusPayloadIsAckedWithoutRepeatingReliablePath() throws Exception {
        Session ws = mock(Session.class);
        RemoteEndpoint.Basic basic = mock(RemoteEndpoint.Basic.class);
        when(ws.getBasicRemote()).thenReturn(basic);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        ConversationTurnEventService eventService = mock(ConversationTurnEventService.class);
        ConversationTurnEventIngestQueue queue = mock(ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(1L, 77L, 55L, 2)).thenReturn(false);
        when(queue.flushAndWait(1L, 55L)).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        String payload = "{\"type\":\"status\",\"status\":\"running\",\"sessionId\":\"s-1\"}";

        router.route(es, turnEventFrame(1L, 2, 0, 1, "status", payload));
        router.route(es, turnEventFrame(2L, 2, 0, 1, "status", payload));
        router.route(es, turnEventFrame(3L, 2, 0, 1, "status", payload));
        router.route(es, turnEventFrame(2L, 2, 0, 1, "status", payload));

        verify(eventService).isRejectable(1L, 77L, 55L, 2);
        verify(queue).flushAndWait(1L, 55L);
        verify(eventService).persistReliableEvent(1L, 9L, 77L, 55L, 2, 1L, 0, 1, "status", payload);
        var sent = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(basic, times(4)).sendText(sent.capture());
        var firstAck = com.aliyun.autowonder.json.JSON.parseObject(sent.getAllValues().get(0));
        assertEquals("CONVERSATION_DELIVERY_ACK", firstAck.getString("type"));
        assertEquals("CONVERSATION_TURN_EVENT", firstAck.getString("frameType"));
        var ackSeqs = sent.getAllValues().stream()
                .map(value -> com.aliyun.autowonder.json.JSON.parseObject(value).getLongValue("eventSeq"))
                .toList();
        assertEquals(List.of(1L, 2L, 3L, 2L), ackSeqs);
    }

    @Test
    void changedStatusPayloadOrDispatchAttemptStillUsesReliablePath() throws Exception {
        Session ws = mock(Session.class);
        RemoteEndpoint.Basic basic = mock(RemoteEndpoint.Basic.class);
        when(ws.getBasicRemote()).thenReturn(basic);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        ConversationTurnEventService eventService = mock(ConversationTurnEventService.class);
        ConversationTurnEventIngestQueue queue = mock(ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(eq(1L), eq(77L), eq(55L), anyInt())).thenReturn(false);
        when(queue.flushAndWait(1L, 55L)).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        String running = "{\"type\":\"status\",\"status\":\"running\",\"sessionId\":\"s-1\"}";
        String waiting = "{\"type\":\"status\",\"status\":\"waiting\",\"sessionId\":\"s-1\"}";

        router.route(es, turnEventFrame(1L, 2, 0, 1, "status", running));
        router.route(es, turnEventFrame(2L, 2, 0, 1, "status", running));
        router.route(es, turnEventFrame(3L, 2, 0, 1, "status", waiting));
        router.route(es, turnEventFrame(4L, 2, 0, 1, "status", waiting));
        router.route(es, turnEventFrame(5L, 2, 0, 1, "status", running));
        router.route(es, turnEventFrame(1L, 3, 0, 1, "status", running));

        verify(eventService, times(3)).isRejectable(1L, 77L, 55L, 2);
        verify(eventService).isRejectable(1L, 77L, 55L, 3);
        verify(queue, times(4)).flushAndWait(1L, 55L);
        var payloads = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(eventService, times(4)).persistReliableEvent(eq(1L), eq(9L), eq(77L), eq(55L),
                anyInt(), anyLong(), anyInt(), anyInt(), eq("status"), payloads.capture());
        assertEquals(List.of(running, waiting, running, running), payloads.getAllValues());
        verify(basic, times(6)).sendText(anyString());
    }

    @Test
    void invalidOrMultiChunkStatusPayloadsInvalidateStatusFastPath() throws Exception {
        Session ws = mock(Session.class);
        RemoteEndpoint.Basic basic = mock(RemoteEndpoint.Basic.class);
        when(ws.getBasicRemote()).thenReturn(basic);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        ConversationTurnEventService eventService = mock(ConversationTurnEventService.class);
        ConversationTurnEventIngestQueue queue = mock(ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(1L, 77L, 55L, 2)).thenReturn(false);
        when(queue.flushAndWait(1L, 55L)).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        String running = "{\"type\":\"status\",\"status\":\"running\",\"sessionId\":\"s-1\"}";
        String missingStatus = "{\"type\":\"status\",\"sessionId\":\"s-2\"}";

        router.route(es, turnEventFrame(1L, 2, 0, 1, "status", running));
        router.route(es, turnEventFrame(2L, 2, 0, 1, "status", missingStatus));
        router.route(es, turnEventFrame(3L, 2, 0, 1, "status", missingStatus));
        router.route(es, turnEventFrame(4L, 2, 0, 1, "status", running));
        router.route(es, turnEventFrame(5L, 2, 0, 1, "status", running));
        router.route(es, turnEventFrame(6L, 2, 0, 2, "status", running));
        router.route(es, turnEventFrame(7L, 2, 0, 1, "status", running));
        router.route(es, turnEventFrame(8L, 2, 0, 1, "status", running));

        verify(eventService, times(6)).isRejectable(1L, 77L, 55L, 2);
        verify(queue, times(6)).flushAndWait(1L, 55L);
        verify(eventService, times(6)).persistReliableEvent(eq(1L), eq(9L), eq(77L), eq(55L),
                eq(2), anyLong(), anyInt(), anyInt(), eq("status"), anyString());
        verify(basic, times(8)).sendText(anyString());
    }

    @Test
    void routesRuntimeMcpConnectionTestResult() {
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, mock(Session.class));

        router.route(es, "{\"type\":\"MCP_CONNECTION_TEST_RESULT\",\"testId\":\"test-1\","
                + "\"success\":true,\"message\":\"连接成功\",\"durationMs\":12}");

        verify(runtimeMcpConnectionTestService).complete(1L, 9L, "test-1", true, "连接成功", 12L, List.of());
    }

    @Test
    void fullQueueStaleTurnEventAcksAndDropsBeforeDedupClaim() throws Exception {
        Session ws = mock(Session.class);
        RemoteEndpoint.Basic basic = mock(RemoteEndpoint.Basic.class);
        when(ws.getId()).thenReturn("s1");
        when(ws.isOpen()).thenReturn(true);
        when(ws.getBasicRemote()).thenReturn(basic);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        SessionRegistry registry = mock(SessionRegistry.class);
        when(registry.isCurrent(es)).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 8, 1);
        scheduler.dispatchConversation(es, 55, "CONVERSATION_TURN_EVENT", () -> {});
        ConversationTurnEventService eventService = mock(ConversationTurnEventService.class);
        ConversationTurnEventIngestQueue queue = mock(ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(1L, 77L, 55L, 1)).thenReturn(true, false);
        when(queue.offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es))).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        router.setFrameScheduler(scheduler);
        String frame = "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":1,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"text\",\"payloadFragment\":\"hi\"}";

        router.route(es, frame);

        assertEquals(1, tasks.size());
        verify(eventService).isRejectable(1L, 77L, 55L, 1);
        verify(queue, never()).offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es));
        verify(ws, never()).close(any(CloseReason.class));
        var sent = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(basic).sendText(sent.capture());
        var ack = com.aliyun.autowonder.json.JSON.parseObject(sent.getValue());
        assertEquals("CONVERSATION_DELIVERY_ACK", ack.getString("type"));
        assertEquals("CONVERSATION_TURN_EVENT", ack.getString("frameType"));
        assertEquals(1, ack.getIntValue("dispatchAttempt"));
        assertEquals(1L, ack.getLongValue("eventSeq"));

        tasks.remove().run();

        router.route(es, frame);

        assertEquals(1, tasks.size());
        tasks.remove().run();
        verify(queue).offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es));
        verify(eventService, times(1)).isRejectable(1L, 77L, 55L, 1);
    }

    @Test
    void fullQueueCurrentAttemptRoutesNormallyAndNonFullSkipsStaleLookup() throws Exception {
        Session ws = mock(Session.class);
        RemoteEndpoint.Basic basic = mock(RemoteEndpoint.Basic.class);
        when(ws.getId()).thenReturn("s1");
        when(ws.isOpen()).thenReturn(true);
        when(ws.getBasicRemote()).thenReturn(basic);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        SessionRegistry registry = mock(SessionRegistry.class);
        when(registry.isCurrent(es)).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 8, 1);
        scheduler.dispatchConversation(es, 55, "CONVERSATION_TURN_EVENT", () -> {});
        ConversationTurnEventService eventService = mock(ConversationTurnEventService.class);
        ConversationTurnEventIngestQueue queue = mock(ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(1L, 77L, 55L, 2)).thenReturn(false);
        when(queue.offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es))).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        router.setFrameScheduler(scheduler);
        String frame = "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":2,\"conversationDeliveryProtocolVersion\":1,"
                + "\"eventSeq\":2,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"text\",\"payloadFragment\":\"hi\"}";

        router.route(es, frame);

        verify(eventService).isRejectable(1L, 77L, 55L, 2);
        verify(queue, never()).offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es));
        verify(ws).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));

        tasks.remove().run();

        router.route(es, frame);

        assertEquals(1, tasks.size());
        tasks.remove().run();
        verify(queue).offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es));
        verify(eventService, times(1)).isRejectable(1L, 77L, 55L, 2);
        verify(basic, times(1)).sendText(anyString());
    }

    @Test
    void fullQueueNonEventAndElicitationReplyAckSkipStalePrecheck() throws Exception {
        Session ws = mock(Session.class);
        RemoteEndpoint.Basic basic = mock(RemoteEndpoint.Basic.class);
        when(ws.getId()).thenReturn("s1");
        when(ws.isOpen()).thenReturn(true);
        when(ws.getBasicRemote()).thenReturn(basic);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        SessionRegistry registry = mock(SessionRegistry.class);
        when(registry.isCurrent(es)).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 8, 1);
        scheduler.dispatchConversation(es, 55, "CONVERSATION_TURN_EVENT", () -> {});
        ConversationTurnEventService eventService = mock(ConversationTurnEventService.class);
        ConversationTurnEventIngestQueue queue = mock(ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(anyLong(), anyLong(), anyLong(), anyInt())).thenReturn(true);
        when(queue.offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es))).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        router.setFrameScheduler(scheduler);

        router.route(es, "{\"type\":\"CONVERSATION_TURN_ACK\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,\"status\":\"SUCCESS\"}");
        router.route(es, "{\"type\":\"CONVERSATION_ELICITATION_REPLY_ACK\",\"conversationId\":77,"
                + "\"turnId\":55,\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,"
                + "\"elicitationId\":\"e1\",\"status\":\"SUCCESS\"}");

        verifyNoInteractions(eventService);
        verify(queue, never()).offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es));
        verify(ws, atLeastOnce()).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));
        assertEquals(1, tasks.size());
    }

    @Test
    void fullQueueIncompleteEventsStillRunStalePrecheckAndDropWithoutClosing() throws Exception {
        Session ws = mock(Session.class);
        RemoteEndpoint.Basic basic = mock(RemoteEndpoint.Basic.class);
        when(ws.getId()).thenReturn("s1");
        when(ws.isOpen()).thenReturn(true);
        when(ws.getBasicRemote()).thenReturn(basic);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        SessionRegistry registry = mock(SessionRegistry.class);
        when(registry.isCurrent(es)).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 8, 1);
        scheduler.dispatchConversation(es, 55, "CONVERSATION_TURN_EVENT", () -> {});
        ConversationTurnEventService eventService = mock(ConversationTurnEventService.class);
        ConversationTurnEventIngestQueue queue = mock(ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(1L, 0L, 55L, 0)).thenReturn(true);
        when(eventService.isRejectable(1L, 77L, 55L, 0)).thenReturn(true);
        when(eventService.isRejectable(1L, 0L, 55L, 1)).thenReturn(true);
        when(queue.offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es))).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        router.setFrameScheduler(scheduler);

        router.route(es, "{\"type\":\"CONVERSATION_TURN_EVENT\",\"turnId\":55,"
                + "\"conversationDeliveryProtocolVersion\":1,\"eventSeq\":1,\"chunkIndex\":0,"
                + "\"chunkCount\":1,\"eventType\":\"text\",\"payloadFragment\":\"hi\"}");
        router.route(es, "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"conversationDeliveryProtocolVersion\":1,\"eventSeq\":1,\"chunkIndex\":0,"
                + "\"chunkCount\":1,\"eventType\":\"text\",\"payloadFragment\":\"hi\"}");
        router.route(es, "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":0,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":1,\"eventSeq\":1,"
                + "\"chunkIndex\":0,\"chunkCount\":1,\"eventType\":\"text\",\"payloadFragment\":\"hi\"}");

        verify(eventService).isRejectable(1L, 0L, 55L, 0);
        verify(eventService).isRejectable(1L, 77L, 55L, 0);
        verify(eventService).isRejectable(1L, 0L, 55L, 1);
        verify(queue, never()).offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es));
        verify(ws, never()).close(any(CloseReason.class));
        verify(basic, org.mockito.Mockito.times(3)).sendText(anyString());
        assertEquals(1, tasks.size());
    }

    @Test
    void reconnectReplayDoesNotRepeat1013AndPendingCountReturnsToZero() throws Exception {
        Session oldWs = mock(Session.class);
        when(oldWs.getId()).thenReturn("old");
        when(oldWs.isOpen()).thenReturn(true);
        when(oldWs.getBasicRemote()).thenReturn(mock(RemoteEndpoint.Basic.class));
        Session newWs = mock(Session.class);
        RemoteEndpoint.Basic newBasic = mock(RemoteEndpoint.Basic.class);
        when(newWs.getId()).thenReturn("new");
        when(newWs.isOpen()).thenReturn(true);
        when(newWs.getBasicRemote()).thenReturn(newBasic);
        ExecutorSession old = new ExecutorSession(9L, 3L, 1L, oldWs);
        ExecutorSession replacement = new ExecutorSession(9L, 3L, 1L, newWs);
        SessionRegistry registry = new SessionRegistry();
        registry.register(old);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 8, 2);
        ConversationTurnEventService eventService = mock(ConversationTurnEventService.class);
        ConversationTurnEventIngestQueue queue = mock(ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(anyLong(), anyLong(), anyLong(), anyInt())).thenReturn(false);
        when(queue.offer(any(ConversationTurnEventIngestQueue.Event.class), eq(old))).thenReturn(true);
        when(queue.offer(any(ConversationTurnEventIngestQueue.Event.class), eq(replacement))).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        router.setFrameScheduler(scheduler);

        String old1 = "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":2,\"conversationDeliveryProtocolVersion\":1,\"eventSeq\":1,"
                + "\"chunkIndex\":0,\"chunkCount\":1,\"eventType\":\"text\",\"payloadFragment\":\"a\"}";
        String old2 = "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":2,\"conversationDeliveryProtocolVersion\":1,\"eventSeq\":2,"
                + "\"chunkIndex\":0,\"chunkCount\":1,\"eventType\":\"text\",\"payloadFragment\":\"b\"}";
        String old3 = "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":2,\"conversationDeliveryProtocolVersion\":1,\"eventSeq\":3,"
                + "\"chunkIndex\":0,\"chunkCount\":1,\"eventType\":\"text\",\"payloadFragment\":\"c\"}";
        router.route(old, old1);
        router.route(old, old2);
        router.route(old, old3);
        verify(oldWs, times(1)).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));

        registry.register(replacement);
        String replay1 = old1.replace("\"dispatchAttempt\":2", "\"dispatchAttempt\":3");
        String replay2 = old2.replace("\"dispatchAttempt\":2", "\"dispatchAttempt\":3");
        router.route(replacement, replay1);
        router.route(replacement, replay2);

        verify(oldWs, times(1)).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));
        verify(newWs, never()).close(any(CloseReason.class));

        tasks.remove().run();
        tasks.remove().run();
        assertEquals(1, tasks.size());
        tasks.remove().run();
        assertEquals(0, tasks.size());
        verify(queue, never()).offer(any(ConversationTurnEventIngestQueue.Event.class), eq(old));
        verify(queue, times(2)).offer(any(ConversationTurnEventIngestQueue.Event.class), eq(replacement));
        assertEquals(0, org.springframework.test.util.ReflectionTestUtils
                .getField(scheduler, "pendingConversationCount"));
        assertEquals(false, scheduler.isConversationQueueFull(1L, 55L));

        router.route(replacement, replay1);
        router.route(replacement, replay2);
        assertTrue(tasks.isEmpty());
        verify(oldWs, times(1)).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));
        verify(newWs, never()).close(any(CloseReason.class));
        verify(queue, times(2)).offer(any(ConversationTurnEventIngestQueue.Event.class), eq(replacement));
    }

    @Test
    void fullQueueStaleTurnEventUnderProtocolV0SkipsAckButStillDrops() throws Exception {
        Session ws = mock(Session.class);
        RemoteEndpoint.Basic basic = mock(RemoteEndpoint.Basic.class);
        when(ws.getId()).thenReturn("s1");
        when(ws.isOpen()).thenReturn(true);
        when(ws.getBasicRemote()).thenReturn(basic);
        ExecutorSession es = new ExecutorSession(9L, 3L, 1L, ws);
        SessionRegistry registry = mock(SessionRegistry.class);
        when(registry.isCurrent(es)).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 8, 1);
        scheduler.dispatchConversation(es, 55, "CONVERSATION_TURN_EVENT", () -> {});
        ConversationTurnEventService eventService = mock(ConversationTurnEventService.class);
        ConversationTurnEventIngestQueue queue = mock(ConversationTurnEventIngestQueue.class);
        when(eventService.isRejectable(1L, 77L, 55L, 1)).thenReturn(true);
        when(queue.offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es))).thenReturn(true);
        router.setConversationTurnEventService(eventService);
        router.setConversationTurnEventIngestQueue(queue);
        router.setFrameScheduler(scheduler);

        router.route(es, "{\"type\":\"CONVERSATION_TURN_EVENT\",\"conversationId\":77,\"turnId\":55,"
                + "\"dispatchAttempt\":1,\"conversationDeliveryProtocolVersion\":0,"
                + "\"eventSeq\":1,\"chunkIndex\":0,\"chunkCount\":1,"
                + "\"eventType\":\"text\",\"payloadFragment\":\"hi\"}");

        verify(eventService).isRejectable(1L, 77L, 55L, 1);
        verify(queue, never()).offer(any(ConversationTurnEventIngestQueue.Event.class), eq(es));
        verify(ws, never()).close(any(CloseReason.class));
        verify(basic, never()).sendText(anyString());
        assertEquals(1, tasks.size());
    }
}
