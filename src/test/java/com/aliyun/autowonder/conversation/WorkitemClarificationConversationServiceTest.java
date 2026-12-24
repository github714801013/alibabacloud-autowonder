package com.aliyun.autowonder.conversation;

import com.aliyun.autowonder.agent.AgentDO;
import com.aliyun.autowonder.agent.AgentDao;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.conversation.dto.ClarificationConversationVO;
import com.aliyun.autowonder.dispatch.ExecutorSelector;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WorkitemClarificationConversationServiceTest {

    private final AgentConversationDao convDao = mock(AgentConversationDao.class);
    private final AgentConversationTurnDao turnDao = mock(AgentConversationTurnDao.class);
    private final AgentConversationService conversationService = mock(AgentConversationService.class);
    private final AgentDao agentDao = mock(AgentDao.class);
    private final ExecutorSelector executorSelector = mock(ExecutorSelector.class);
    private final ConversationRuntimePresence runtimePresence = mock(ConversationRuntimePresence.class);
    private final ConversationElicitationService elicitationService =
            mock(ConversationElicitationService.class);
    private final ConversationCommandsService commandsService =
            mock(ConversationCommandsService.class);
    private final ConversationExecutorRouter executorRouter = mock(ConversationExecutorRouter.class);
    private final ClarificationAttachmentService attachmentService =
            mock(ClarificationAttachmentService.class);

    private final WorkitemClarificationConversationService service =
            new WorkitemClarificationConversationService(convDao, turnDao, conversationService,
                    agentDao, runtimePresence, elicitationService, commandsService,
                    executorRouter, attachmentService);

    private AgentConversationDO clarificationConversation(Long workitemId) {
        AgentConversationDO conv = new AgentConversationDO();
        conv.setId(77L);
        conv.setTenantId(1L);
        conv.setChannel("WORKITEM_CLARIFICATION");
        conv.setBizRefType("WORKITEM");
        conv.setBizRefId(workitemId);
        conv.setAgentId(3L);
        conv.setExecutorId(9L);
        conv.setStatus("ACTIVE");
        return conv;
    }

    @Test
    void expiredHistorySurvivesTerminalAndHistoryReadFailureIsExplicit() {
        when(convDao.findById(1L,77L)).thenReturn(clarificationConversation(10011L));
        var expired=new AgentConversationElicitationDO();expired.setRequestId("expired");expired.setTurnId(55L);
        expired.setStatus("EXPIRED");expired.setMessage("Original question");expired.setSchemaJson("{}");
        var history = new ConversationQuestionHistory.Page(java.util.List.of(com.aliyun.autowonder.conversation.dto.ClarificationElicitationVO.fromDelivery(expired)), false, 1L, 1L);
        when(elicitationService.questionPage(1L,77L,55L,null,0L)).thenReturn(history);
        var vo=service.getConversation(1L,10011L,77L);
        assertTrue(vo.isQuestionHistoryPaged()); assertTrue(vo.getQuestionHistory().isEmpty());
        var page = service.questionPage(1L,10011L,77L,55L,null,0L);
        assertEquals("EXPIRED",page.items().getFirst().getStatus());
        assertEquals("Original question",page.items().getFirst().getMessage());
        assertTrue(vo.getPendingElicitations().isEmpty());assertTrue(vo.getAnswerDeliveries().isEmpty());
        verifyNoInteractions(conversationService);
        when(elicitationService.questionPage(1L,77L,55L,null,0L)).thenThrow(new IllegalStateException("read failed"));
        assertThrows(IllegalStateException.class,()->service.questionPage(1L,10011L,77L,55L,null,0L));
    }

    @Test
    void replayFromAnotherActorCannotBorrowAttachments() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        var persisted = turn(90L, "IN", "look");
        persisted.setSubmittedUserId(41L);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:c-1")).thenReturn(persisted);
        assertThrows(BizException.class, () -> service.submitTurn(1L, 10011L, 77L, 42L,
                "look", "c-1", java.util.List.of(5L)));
        verifyNoInteractions(attachmentService, conversationService);
    }

    @Test
    void legacyReplayWithoutActorCannotBindAttachments() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.findByExternalMsgId(1L, "web-clarification:c-1"))
                .thenReturn(turn(90L, "IN", "look"));
        assertThrows(BizException.class, () -> service.submitTurn(1L, 10011L, 77L, 42L,
                "look", "c-1", java.util.List.of(5L)));
        verifyNoInteractions(attachmentService, conversationService);
    }

    @Test
    void cancelTurnDelegatesToConversationService() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));

        service.cancelTurn(1L, 10011L, 77L, 55L);

        verify(conversationService).requestTurnCancel(1L, 77L, 55L);
    }

    @Test
    void cancelTurnRejectsConversationFromOtherWorkitem() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));

        assertThrows(IllegalArgumentException.class,
                () -> service.cancelTurn(1L, 99999L, 77L, 55L));
        verify(conversationService, never()).requestTurnCancel(anyLong(), anyLong(), anyLong());
    }

    /** 重试与发送同一口径：绑定执行器离线直接报错，轮次保持 FAILED，不委派给会话服务。 */
    @Test
    void retryTurnRejectsOfflineBoundExecutorWithoutTouchingTheTurn() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.selectStrict(1L, 3L, 50L, 9L)).thenReturn(null);
        when(executorRouter.canQueueOnOwner(1L, 3L, 50L, 9L, false)).thenReturn(false);

        BizException ex = assertThrows(BizException.class,
                () -> service.retryTurn(1L, 10011L, 77L, 55L));

        assertEquals(ErrorCode.CLARIFICATION_EXECUTOR_OFFLINE.getCode(), ex.getCode());
        verify(conversationService, never()).retryTurn(anyLong(), anyLong(), anyLong());
    }

    /** 绑定执行器在线但无空位：允许重置入队，由排队恢复继续推进。 */
    @Test
    void retryTurnQueuesWhenTheBoundExecutorHasNoFreeSlot() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.selectStrict(1L, 3L, 50L, 9L)).thenReturn(null);
        when(executorRouter.canQueueOnOwner(1L, 3L, 50L, 9L, false)).thenReturn(true);

        service.retryTurn(1L, 10011L, 77L, 55L);

        verify(conversationService).retryTurn(1L, 77L, 55L);
    }

    @Test
    void retryTurnDelegatesWhenTheBoundExecutorHasCapacity() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.selectStrict(1L, 3L, 50L, 9L)).thenReturn(9L);

        service.retryTurn(1L, 10011L, 77L, 55L);

        verify(conversationService).retryTurn(1L, 77L, 55L);
    }

    @Test
    void retryTurnRejectsConversationFromOtherWorkitem() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));

        assertThrows(IllegalArgumentException.class,
                () -> service.retryTurn(1L, 99999L, 77L, 55L));
        verify(conversationService, never()).retryTurn(anyLong(), anyLong(), anyLong());
    }

    @Test
    void getConversationReportsCancelSupportedWhenRuntimeNegotiatesFeature() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of());
        when(runtimePresence.isExecutorOnline(9L)).thenReturn(true);
        when(runtimePresence.supportsProtocolFeature(9L, "CONVERSATION_TURN_CANCEL")).thenReturn(true);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setName("澄清数字人");
        when(agentDao.findById(3L)).thenReturn(agent);

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertTrue(vo.isExecutorOnline());
        assertTrue(vo.isCancelSupported());
    }

    @Test
    void getConversationHidesCancelSupportWhenRuntimeLacksFeature() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of());
        when(runtimePresence.isExecutorOnline(9L)).thenReturn(true);
        when(runtimePresence.supportsProtocolFeature(9L, "CONVERSATION_TURN_CANCEL")).thenReturn(false);
        when(agentDao.findById(3L)).thenReturn(null);

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertFalse(vo.isCancelSupported());
    }

    @Test
    void getConversationSurfacesQueuedTurnAsProcessing() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentConversationTurnDO queued = new AgentConversationTurnDO();
        queued.setId(55L);
        queued.setTenantId(1L);
        queued.setConversationId(77L);
        queued.setDirection("IN");
        queued.setStatus("QUEUED");
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of(queued));

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertEquals("QUEUED", vo.getProcessingStatus());
        assertEquals(55L, vo.getProcessingTurnId());
    }

    @Test
    void getConversationClearsStaleProcessingWhenHistoryAlreadyContainsCompletion() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        var stale = turn(55L, "IN", "question");
        stale.setStatus("PROCESSING");
        when(turnDao.findActiveHistoryTurn(1L, 77L)).thenReturn(stale);
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false))
                .thenReturn(java.util.List.of(turn(55L, "IN", "question"), turn(56L, "OUT", "answer")));

        var detail = service.getConversation(1L, 10011L, 77L);

        assertNull(detail.getProcessingTurnId());
        assertNull(detail.getProcessingStatus());
        assertEquals("answer", detail.getTurns().getLast().getContent());
    }

    @Test
    void getConversationUsesVisibleProcessingStatusAfterQueuedTurnStarts() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        var queued = turn(55L, "IN", "question");
        queued.setStatus("QUEUED");
        var started = turn(55L, "IN", "question");
        started.setStatus("PROCESSING");
        when(turnDao.findActiveHistoryTurn(1L, 77L)).thenReturn(queued);
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of(started));

        var detail = service.getConversation(1L, 10011L, 77L);

        assertEquals(55L, detail.getProcessingTurnId());
        assertEquals("PROCESSING", detail.getProcessingStatus());
    }

    @Test
    void getConversationPreservesActiveTurnOutsideTheVisibleHistoryPage() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        var active = turn(1L, "IN", "older question");
        active.setStatus("PROCESSING");
        when(turnDao.findActiveHistoryTurn(1L, 77L)).thenReturn(active);
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false))
                .thenReturn(java.util.List.of(turn(55L, "IN", "recent question")));

        var detail = service.getConversation(1L, 10011L, 77L);

        assertEquals(1L, detail.getProcessingTurnId());
        assertEquals("PROCESSING", detail.getProcessingStatus());
    }

    @Test
    void getConversationKeepsProcessingUntilReplyAppearsInTheSameHistorySnapshot() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        var processing = turn(55L, "IN", "question");
        processing.setStatus("PROCESSING");
        var completed = turn(55L, "IN", "question");
        var reply = turn(56L, "OUT", "answer");
        // Completion commits after the first history read; later status queries see no active turn.
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false))
                .thenReturn(java.util.List.of(processing), java.util.List.of(completed, reply));

        var duringCompletion = service.getConversation(1L, 10011L, 77L);
        assertEquals(1, duringCompletion.getTurns().size());
        assertEquals("PROCESSING", duringCompletion.getProcessingStatus());
        assertEquals(55L, duringCompletion.getProcessingTurnId());

        var afterCompletion = service.getConversation(1L, 10011L, 77L);
        assertNull(afterCompletion.getProcessingStatus());
        assertNull(afterCompletion.getProcessingTurnId());
        assertEquals("answer", afterCompletion.getTurns().getLast().getContent());
        verify(turnDao, never()).findProcessingInbound(anyLong(), anyLong());
        verify(turnDao, never()).findNextQueuedInbound(anyLong(), anyLong());
    }

    /** S14：前端据此决定是否启用卡片交互入口，必须随 feature 变化。 */
    @Test
    void getConversationReportsAcpInteractionSupportedWhenRuntimeNegotiatesFeature() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of());
        when(runtimePresence.isExecutorOnline(9L)).thenReturn(true);
        when(runtimePresence.supportsProtocolFeature(9L, "CONVERSATION_ACP_INTERACTION_V1"))
                .thenReturn(true);

        assertTrue(service.getConversation(1L, 10011L, 77L).isAcpInteractionSupported());
    }

    @Test
    void getConversationHidesAcpInteractionWhenRuntimeLacksFeature() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of());
        when(runtimePresence.isExecutorOnline(9L)).thenReturn(true);
        when(runtimePresence.supportsProtocolFeature(9L, "CONVERSATION_ACP_INTERACTION_V1"))
                .thenReturn(false);

        assertFalse(service.getConversation(1L, 10011L, 77L).isAcpInteractionSupported());
    }

    /** 执行器离线时卡片提交必然失败，不该把交互入口亮出来。 */
    @Test
    void getConversationHidesAcpInteractionWhenExecutorOffline() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of());
        when(runtimePresence.isExecutorOnline(9L)).thenReturn(false);
        when(runtimePresence.supportsProtocolFeature(9L, "CONVERSATION_ACP_INTERACTION_V1"))
                .thenReturn(true);

        assertFalse(service.getConversation(1L, 10011L, 77L).isAcpInteractionSupported());
    }

    /** 浏览器刷新后要能从服务端状态恢复未解决卡片，而不是把用户卡在空白处。 */
    @Test
    void getConversationEchoesPendingElicitationsForRefreshRecovery() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of());
        AgentConversationElicitationDO pending = new AgentConversationElicitationDO();
        var active = new AgentConversationTurnDO();
        active.setId(55L);
        active.setStatus("PROCESSING");
        when(turnDao.findActiveHistoryTurn(1L,77L)).thenReturn(active);
        pending.setRequestId("req-1");
        pending.setTurnId(55L);
        pending.setMode("form");
        pending.setMessage("pick one");
        pending.setSchemaJson("{\"type\":\"object\"}");
        pending.setStatus("PENDING");
        when(elicitationService.listPending(1L, 77L)).thenReturn(java.util.List.of(pending));

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertEquals(1, vo.getPendingElicitations().size());
        assertEquals("req-1", vo.getPendingElicitations().get(0).getRequestId());
        assertEquals(55L, vo.getPendingElicitations().get(0).getTurnId());
        assertEquals("pick one", vo.getPendingElicitations().get(0).getMessage());
        assertEquals("{\"type\":\"object\"}",
                vo.getPendingElicitations().get(0).getRequestedSchema());
    }

    /** 平台提问卡超时后保持 PENDING，轮次结束仍要回显供用户继续作答；其他残留卡继续隐藏。 */
    @Test
    void getConversationEchoesPlatformQuestionAfterTimeoutWithoutActiveTurn() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of());
        AgentConversationElicitationDO platform = new AgentConversationElicitationDO();
        platform.setRequestId("mcpq-late");
        platform.setTurnId(55L);
        platform.setMode("form");
        platform.setMessage("late question");
        platform.setSchemaJson("{\"type\":\"object\"}");
        platform.setStatus("PENDING");
        AgentConversationElicitationDO stale = new AgentConversationElicitationDO();
        stale.setRequestId("req-stale");
        stale.setTurnId(55L);
        stale.setStatus("PENDING");
        when(elicitationService.listPending(1L, 77L))
                .thenReturn(java.util.List.of(platform, stale));

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertEquals(1, vo.getPendingElicitations().size());
        assertEquals("mcpq-late", vo.getPendingElicitations().get(0).getRequestId());
        assertEquals("late question", vo.getPendingElicitations().get(0).getMessage());
    }

    /** 超时轮次的平台提问卡在下一轮处理中仍要回显；当前轮次自己的待答卡也要保留。 */
    @Test
    void getConversationKeepsTimedOutPlatformQuestionWhileAnotherTurnProcesses() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentConversationTurnDO active = new AgentConversationTurnDO();
        active.setId(56L);
        active.setStatus("PROCESSING");
        active.setDispatchAttempt(1);
        when(turnDao.findActiveHistoryTurn(1L, 77L)).thenReturn(active);
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of());
        AgentConversationElicitationDO timedOut = new AgentConversationElicitationDO();
        timedOut.setRequestId("mcpq-late"); timedOut.setTurnId(55L); timedOut.setStatus("PENDING");
        timedOut.setDispatchAttempt(1); timedOut.setMessage("late question");
        AgentConversationElicitationDO activeCard = new AgentConversationElicitationDO();
        activeCard.setRequestId("req-active"); activeCard.setTurnId(56L); activeCard.setStatus("PENDING");
        activeCard.setDispatchAttempt(1); activeCard.setMessage("active question");
        AgentConversationElicitationDO stale = new AgentConversationElicitationDO();
        stale.setRequestId("req-stale"); stale.setTurnId(55L); stale.setStatus("PENDING");
        when(elicitationService.listPending(1L, 77L))
                .thenReturn(java.util.List.of(timedOut, activeCard, stale));

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertEquals(java.util.List.of("mcpq-late", "req-active"),
                vo.getPendingElicitations().stream().map(q -> q.getRequestId()).toList());
    }

    /** 系统等答超时结束的入站轮次要标出 QUESTION_EXPIRED，避免前端把它当作已撤回。 */
    @Test
    void projectsTimeoutDisplayForQuestionStoppedInboundTurn() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentConversationTurnDO turn = new AgentConversationTurnDO();
        turn.setId(55L); turn.setDirection("IN"); turn.setStatus("CANCELED"); turn.setDispatchAttempt(1);
        turn.setContent("一致，按此推进");
        turn.setSourceContext("{\"questionExpiryStop\":{\"attempt\":1,\"executorId\":9,\"requestedAt\":1}}");
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of(turn));

        var vo = service.getConversation(1L, 10011L, 77L);

        var display = vo.getTurns().get(0).getDisplay();
        assertNotNull(display);
        assertEquals("QUESTION_EXPIRED", display.content().code());
        assertNull(display.error());
    }

    /** 存量超时轮次没有 stopped 标记时，按紧随的超时出站轮次补出展示标记；用户撤回不误判。 */
    @Test
    void projectsTimeoutDisplayForLegacyQuestionStoppedInboundTurn() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentConversationTurnDO inbound = turn(36028L, "IN", "一致，按此推进");
        inbound.setStatus("CANCELED");
        AgentConversationTurnDO outbound = turn(36092L, "OUT", "等待回答的时间已结束。你可以发送新消息继续。");
        outbound.setStatus("CANCELED");
        outbound.setSourceContext("{\"conversationDisplay\":{\"content\":{\"code\":\"QUESTION_EXPIRED\",\"args\":{}}}}");
        AgentConversationTurnDO canceledInbound = turn(36171L, "IN", "手动停止");
        canceledInbound.setStatus("CANCELED");
        AgentConversationTurnDO canceledOutbound = turn(36199L, "OUT", "响应已终止");
        canceledOutbound.setStatus("CANCELED");
        canceledOutbound.setSourceContext("{\"conversationDisplay\":{\"content\":{\"code\":\"CANCELED\",\"args\":{}}}}");
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of(
                inbound, outbound, canceledInbound, canceledOutbound));

        var vo = service.getConversation(1L, 10011L, 77L);

        var timeoutDisplay = vo.getTurns().get(0).getDisplay();
        assertNotNull(timeoutDisplay);
        assertEquals("QUESTION_EXPIRED", timeoutDisplay.content().code());
        assertNull(vo.getTurns().get(2).getDisplay());
        var canceledDisplay = vo.getTurns().get(3).getDisplay();
        assertNotNull(canceledDisplay);
        assertEquals("CANCELED", canceledDisplay.content().code());
    }

    /** 列表接口不该为每个会话都去查挂起卡片，那是详情页才需要的数据。 */
    @Test
    void listConversationsDoesNotLoadPendingElicitations() {
        when(convDao.listByBizRef(1L, "WORKITEM_CLARIFICATION", "WORKITEM", 10011L, 3L))
                .thenReturn(java.util.List.of(clarificationConversation(10011L)));

        service.listConversations(1L, 10011L, 3L);

        verify(elicitationService, never()).listPending(anyLong(), anyLong());
    }

    /** 默认打开最近一次会话只需要列表形态的身份信息，正文仍由详情接口加载。 */
    @Test
    void getLatestConversationReturnsIdentityWithoutHistory() {
        when(convDao.findLatestByBizRefWithoutAgent(1L, "WORKITEM_CLARIFICATION", "WORKITEM", 10011L))
                .thenReturn(clarificationConversation(10011L));

        ClarificationConversationVO vo = service.getLatestConversation(1L, 10011L);

        assertEquals(77L, vo.getId());
        assertEquals(3L, vo.getAgentId());
        assertTrue(vo.getTurns().isEmpty());
        assertTrue(vo.getPendingElicitations().isEmpty());
        assertTrue(vo.getAvailableCommands().isEmpty());
        verify(turnDao, never()).listTurnsByConversation(anyLong(), anyLong());
        verify(elicitationService, never()).listPending(anyLong(), anyLong());
    }

    /** 该工单没有任何会话时返回 null：前端据此继续走本地记忆/选人页，而不是报错。 */
    @Test
    void getLatestConversationReturnsNullWhenWorkitemHasNoConversation() {
        when(convDao.findLatestByBizRefWithoutAgent(1L, "WORKITEM_CLARIFICATION", "WORKITEM", 10011L))
                .thenReturn(null);

        assertNull(service.getLatestConversation(1L, 10011L));
    }

    /** 最近会话属于工作空间共享数据：查询必须带调用方租户，不能跨工作空间串数据。 */
    @Test
    void getLatestConversationScopesQueryToCallerTenant() {
        when(convDao.findLatestByBizRefWithoutAgent(7L, "WORKITEM_CLARIFICATION", "WORKITEM", 10011L))
                .thenReturn(null);

        service.getLatestConversation(7L, 10011L);

        verify(convDao).findLatestByBizRefWithoutAgent(7L, "WORKITEM_CLARIFICATION", "WORKITEM", 10011L);
    }

    @Test
    void replyElicitationDelegatesToElicitationService() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));

        service.replyElicitation(1L, 10011L, 77L, "req-1", "accept", "{\"q0\":\"A\"}");

        verify(elicitationService).reply(1L, 77L, "req-1", "accept", "{\"q0\":\"A\"}", null);
    }

    /** S16 的回答侧对偶：跨工单猜 conversationId 必须在触达卡片之前就被拒。 */
    @Test
    void replyElicitationRejectsConversationFromOtherWorkitem() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));

        assertThrows(IllegalArgumentException.class,
                () -> service.replyElicitation(1L, 99999L, 77L, "req-1", "accept", "{}"));
        verify(elicitationService, never()).reply(anyLong(), anyLong(), anyString(), anyString(),
                anyString());
    }

    @Test
    void createConversationUsesAdmissionSelectionAndRecordsBinding() {
        ConversationAdmissionService admission = mock(ConversationAdmissionService.class);
        service.setAdmissionService(admission);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(admission.selectNewConversation(1L, 3L, 50L, false)).thenReturn(10L);

        service.createConversation(1L, 10011L, 3L);

        ArgumentCaptor<AgentConversationDO> inserted = ArgumentCaptor.forClass(AgentConversationDO.class);
        verify(convDao).insert(inserted.capture());
        assertEquals(Long.valueOf(10L), inserted.getValue().getExecutorId());
        verify(admission).recordBinding(1L, 3L, 10L);
        verify(executorRouter, never()).select(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void createConversationFallsBackToRouterWhenAdmissionDegrades() {
        ConversationAdmissionService admission = mock(ConversationAdmissionService.class);
        service.setAdmissionService(admission);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(admission.selectNewConversation(1L, 3L, 50L, false)).thenReturn(null);
        when(executorRouter.select(1L, 3L, 50L, null)).thenReturn(9L);

        service.createConversation(1L, 10011L, 3L);

        ArgumentCaptor<AgentConversationDO> inserted = ArgumentCaptor.forClass(AgentConversationDO.class);
        verify(convDao).insert(inserted.capture());
        assertEquals(Long.valueOf(9L), inserted.getValue().getExecutorId());
        verify(admission).recordBinding(1L, 3L, 9L);
    }

    @Test
    void submitTurnBindsAnUnboundConversationThroughTheRouter() {
        AgentConversationDO conv = clarificationConversation(10011L);
        conv.setExecutorId(null);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.select(1L, 3L, 50L, null)).thenReturn(10L);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:client-1"))
                .thenReturn(null, turn(90L, "IN", "clarify"));

        service.submitTurn(1L, 10011L, 77L, 42L, "clarify", "client-1", null);

        verify(convDao).updateExecutor(1L, 77L, 10L);
        verify(conversationService).submitTurn(1L, 3L, "WORKITEM_CLARIFICATION",
                conv.getChannelConversationId(), "clarify", "web-clarification:77:client-1", null, 42L);
    }

    @Test
    void submitTurnUsesTheConversationBoundExecutor() {
        AgentConversationDO conv = clarificationConversation(10011L);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.selectStrict(1L, 3L, 50L, 9L)).thenReturn(9L);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:bound"))
                .thenReturn(null, turn(91L, "IN", "hi"));

        service.submitTurn(1L, 10011L, 77L, 42L, "hi", "bound", null);

        verify(executorRouter).selectStrict(1L, 3L, 50L, 9L);
        verify(executorRouter, never()).select(anyLong(), anyLong(), anyLong(), any());
        verify(convDao, never()).updateExecutor(anyLong(), anyLong(), anyLong());
    }

    /** 绑定机器在线但无空闲槽位时排队，不换机也不报离线。 */
    @Test
    void submitTurnQueuesOnBoundExecutorWithoutFreeSlot() {
        AgentConversationDO conv = clarificationConversation(10011L);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.selectStrict(1L, 3L, 50L, 9L)).thenReturn(null);
        when(executorRouter.canQueueOnOwner(1L, 3L, 50L, 9L, false)).thenReturn(true);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:queued"))
                .thenReturn(null, turn(92L, "IN", "hi"));

        service.submitTurn(1L, 10011L, 77L, 42L, "hi", "queued", null);

        verify(executorRouter, never()).select(anyLong(), anyLong(), anyLong(), any());
        verify(convDao, never()).updateExecutor(anyLong(), anyLong(), anyLong());
        verify(conversationService).submitTurn(1L, 3L, "WORKITEM_CLARIFICATION",
                conv.getChannelConversationId(), "hi", "web-clarification:77:queued", null, 42L);
    }

    @Test
    void submitTurnRecordsFirstBindingCountWhenUnboundConversationBinds() {
        ConversationAdmissionService admission = mock(ConversationAdmissionService.class);
        service.setAdmissionService(admission);
        AgentConversationDO conv = clarificationConversation(10011L);
        conv.setExecutorId(null);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.select(1L, 3L, 50L, null)).thenReturn(10L);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:first-bind"))
                .thenReturn(null, turn(93L, "IN", "hi"));

        service.submitTurn(1L, 10011L, 77L, 42L, "hi", "first-bind", null);

        verify(convDao).updateExecutor(1L, 77L, 10L);
        verify(admission).recordBinding(1L, 3L, 10L);
    }

    /** 绑定机器离线时澄清会话不换机：按离线报错，不投递到其他执行器。 */
    @Test
    void submitTurnDoesNotSwitchExecutorWhenTheBoundExecutorIsOffline() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.selectStrict(1L, 3L, 50L, 9L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> service.submitTurn(1L, 10011L, 77L, 42L, "hi", "bound-offline", null));

        assertEquals(ErrorCode.CLARIFICATION_EXECUTOR_OFFLINE.getCode(), ex.getCode());
        verify(executorRouter, never()).select(anyLong(), anyLong(), anyLong(), any());
        verify(convDao, never()).updateExecutor(anyLong(), anyLong(), anyLong());
        verify(conversationService, never()).submitTurn(anyLong(), anyLong(), anyString(),
                nullable(String.class), anyString(), anyString(), nullable(String.class), anyLong());
    }

    /** E2E 回归：执行器离线返回可判定的业务错误码，而不是落到 10000 系统错误。 */
    @Test
    void submitTurnReportsCodedErrorWhenNoExecutorAvailable() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.selectStrict(1L, 3L, 50L, 9L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> service.submitTurn(1L, 10011L, 77L, 42L, "hello", "c-offline", null));

        assertEquals(ErrorCode.CLARIFICATION_EXECUTOR_OFFLINE.getCode(), ex.getCode());
        verify(conversationService, never()).submitTurn(anyLong(), anyLong(), anyString(),
                nullable(String.class), anyString(), anyString(), nullable(String.class), anyLong());
    }

    @Test
    void submitTurnBindsUploadedAttachmentsToPersistedTurn() {
        AgentConversationDO conv = clarificationConversation(10011L);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.selectStrict(1L, 3L, 50L, 9L)).thenReturn(9L);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:c-1"))
                .thenReturn(null, turn(90L, "IN", "look at this"));
        when(attachmentService.requireBindableIds(1L, 77L, 42L, java.util.List.of(5L, 6L)))
                .thenReturn(java.util.List.of(5L, 6L));

        service.submitTurn(1L, 10011L, 77L, 42L, "look at this", "c-1",
                java.util.List.of(5L, 6L));

        verify(attachmentService).bindToTurn(1L, 77L, 42L,
                java.util.List.of(5L, 6L), 90L);
    }

    /** 用户消息落库即刷新活跃时间：默认会话选择不能等到执行器 ack 或回复结束。 */
    @Test
    void submitTurnRefreshesConversationActivityTime() {
        AgentConversationDO conv = clarificationConversation(10011L);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.select(1L, 3L, 50L, 9L)).thenReturn(9L);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:c-9"))
                .thenReturn(null, turn(95L, "IN", "hello"));

        service.submitTurn(1L, 10011L, 77L, 42L, "hello", "c-9", null);

        ArgumentCaptor<java.util.Date> lastTurnAt =
                ArgumentCaptor.forClass(java.util.Date.class);
        verify(convDao).updateLastTurnAt(eq(1L), eq(77L), lastTurnAt.capture());
        assertNotNull(lastTurnAt.getValue());
    }

    /** 新建的空会话没有对话记录：不能伪造 last_turn_at，否则它会抢占默认会话。 */
    @Test
    void createConversationLeavesActivityTimeEmpty() {
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.select(1L, 3L, 50L, null)).thenReturn(10L);

        service.createConversation(1L, 10011L, 3L);

        ArgumentCaptor<AgentConversationDO> inserted =
                ArgumentCaptor.forClass(AgentConversationDO.class);
        verify(convDao).insert(inserted.capture());
        assertNull(inserted.getValue().getLastTurnAt());
        assertEquals("ACTIVE", inserted.getValue().getStatus());
    }

    @Test
    void submitTurnAllowsAttachmentOnlyMessage() {
        AgentConversationDO conv = clarificationConversation(10011L);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.selectStrict(1L, 3L, 50L, 9L)).thenReturn(9L);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:c-2"))
                .thenReturn(null, turn(91L, "IN", ""));
        when(attachmentService.requireBindableIds(1L, 77L, 42L, java.util.List.of(5L)))
                .thenReturn(java.util.List.of(5L));

        service.submitTurn(1L, 10011L, 77L, 42L, "   ", "c-2",
                java.util.List.of(5L));

        verify(conversationService).submitTurn(1L, 3L, "WORKITEM_CLARIFICATION",
                conv.getChannelConversationId(), "", "web-clarification:77:c-2", null, 42L);
        verify(attachmentService).bindToTurn(1L, 77L, 42L, java.util.List.of(5L), 91L);
    }

    @Test
    void submitTurnRejectsAMissingOrInvalidAuthenticatedSpeaker() {
        for (Long userId : new Long[]{null, 0L, -1L}) {
            BizException error = assertThrows(BizException.class,
                    () -> service.submitTurn(1L, 10011L, 77L, userId, "澄清", "invalid", null));
            assertEquals(ErrorCode.UNAUTHORIZED.getCode(), error.getCode());
        }
        verifyNoInteractions(convDao, turnDao, conversationService);
    }

    @Test
    void submitTurnRejectsEmptyMessageWithoutAttachments() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));

        assertThrows(com.aliyun.autowonder.common.error.BizException.class,
                () -> service.submitTurn(1L, 10011L, 77L, 42L, "   ", "c-3",
                        java.util.List.of()));
        verify(conversationService, never()).submitTurn(anyLong(), anyLong(), anyString(),
                nullable(String.class), anyString(), anyString(), nullable(String.class), anyLong());
    }

    @Test
    void submitTurnReplayDoesNotDispatchAgainAndBindsUnboundAttachments() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentConversationTurnDO persisted = turn(90L, "IN", "look");
        persisted.setSubmittedUserId(42L);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:c-1")).thenReturn(persisted);
        when(attachmentService.verifyReplay(1L, 77L, 42L, java.util.List.of(5L), 90L))
                .thenReturn(java.util.List.of(5L));

        service.submitTurn(1L, 10011L, 77L, 42L, "look", "c-1",
                java.util.List.of(5L));

        verify(attachmentService).verifyReplay(1L, 77L, 42L, java.util.List.of(5L), 90L);
        verify(attachmentService).bindToTurn(1L, 77L, 42L, java.util.List.of(5L), 90L);
        verify(conversationService, never()).submitTurn(anyLong(), anyLong(), anyString(),
                nullable(String.class), anyString(), anyString(), nullable(String.class), anyLong());
    }

    @Test
    void getConversationAttachesHistoryAttachmentsPerTurn() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of(
                turn(1L, "IN", "带图的问题"), turn(2L, "OUT", "回答")));
        com.aliyun.autowonder.conversation.dto.ClarificationAttachmentVO image =
                com.aliyun.autowonder.conversation.dto.ClarificationAttachmentVO.builder()
                        .id(5L).name("shot.png").contentType("image/png").size(12L)
                        .previewable(true).build();
        when(attachmentService.listByTurnIds(1L, 77L, java.util.List.of(1L, 2L)))
                .thenReturn(java.util.Map.of(1L, java.util.List.of(image)));

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertEquals(1, vo.getTurns().get(0).getAttachments().size());
        assertEquals("shot.png", vo.getTurns().get(0).getAttachments().get(0).getName());
        assertTrue(vo.getTurns().get(1).getAttachments().isEmpty());
    }

    private AgentConversationTurnDO turn(long id, String direction, String content) {
        AgentConversationTurnDO t = new AgentConversationTurnDO();
        t.setId(id);
        t.setTenantId(1L);
        t.setConversationId(77L);
        t.setDirection(direction);
        t.setContent(content);
        t.setStatus("SUCCESS");
        return t;
    }

    private void mockConversationWithHistory() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of(
                turn(1L, "IN", "第一个问题"),
                turn(2L, "OUT", "第一段回答")));
    }

    /** 修复要求 3：命令快照（Redis 种子）失败时，已有历史仍完整返回且内容与顺序不变。 */
    @Test
    void getConversationReturnsHistoryWhenCommandsSnapshotFails() {
        mockConversationWithHistory();
        when(commandsService.snapshot(1L, 77L)).thenThrow(new RuntimeException("redis down"));

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertEquals(2, vo.getTurns().size());
        assertEquals("第一个问题", vo.getTurns().get(0).getContent());
        assertEquals("第一段回答", vo.getTurns().get(1).getContent());
        assertTrue(vo.getAvailableCommands().isEmpty());
    }

    /** 修复要求 3：挂起卡片查询失败降级为空，不阻断已有历史返回。 */
    @Test
    void getConversationReturnsHistoryWhenPendingElicitationsFail() {
        mockConversationWithHistory();
        when(elicitationService.listPending(1L, 77L)).thenThrow(new RuntimeException("db glitch"));

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertEquals(2, vo.getTurns().size());
        assertTrue(vo.getPendingElicitations().isEmpty());
    }

    /** 修复要求 3：在线状态查询失败按离线降级，不阻断已有历史返回。 */
    @Test
    void getConversationReturnsHistoryWhenExecutorPresenceFails() {
        mockConversationWithHistory();
        when(runtimePresence.isExecutorOnline(9L)).thenThrow(new RuntimeException("presence down"));

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertEquals(2, vo.getTurns().size());
        assertFalse(vo.isExecutorOnline());
        assertFalse(vo.isCancelSupported());
        assertFalse(vo.isAcpInteractionSupported());
    }

    /** 在线判定成功但协议能力协商失败：按不支持降级，历史照常返回。 */
    @Test
    void getConversationReturnsHistoryWhenProtocolFeatureNegotiationFails() {
        mockConversationWithHistory();
        when(runtimePresence.isExecutorOnline(9L)).thenReturn(true);
        when(runtimePresence.supportsProtocolFeature(eq(9L), anyString()))
                .thenThrow(new RuntimeException("negotiation down"));

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertEquals(2, vo.getTurns().size());
        assertTrue(vo.isExecutorOnline());
        assertFalse(vo.isStreamingSupported());
        assertFalse(vo.isCancelSupported());
        assertFalse(vo.isAcpInteractionSupported());
    }

    /** 未绑定执行器的会话走降级兜底分支：能力位全部为 false，历史不受影响。 */
    @Test
    void getConversationTreatsUnboundExecutorAsOffline() {
        mockConversationWithHistory();
        AgentConversationDO unbound = clarificationConversation(10011L);
        unbound.setExecutorId(null);
        when(convDao.findById(1L, 77L)).thenReturn(unbound);

        ClarificationConversationVO vo = service.getConversation(1L, 10011L, 77L);

        assertFalse(vo.isExecutorOnline());
        assertEquals(2, vo.getTurns().size());
    }

    /** runtimePresence 缺失（未装配）同样降级为离线，不抛 NPE。 */
    @Test
    void getConversationDegradesWhenRuntimePresenceMissing() {
        WorkitemClarificationConversationService bare =
                new WorkitemClarificationConversationService(convDao, turnDao, conversationService,
                        agentDao, null, elicitationService, commandsService, executorRouter,
                        attachmentService);
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of());

        ClarificationConversationVO vo = bare.getConversation(1L, 10011L, 77L);

        assertFalse(vo.isExecutorOnline());
    }

    /** 历史正文读取失败必须显式报错：绝不伪造成功空数组（工单 55411 修复要求 3）。 */
    @Test
    void getConversationFailsExplicitlyWhenHistoryReadFails() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false))
                .thenThrow(new RuntimeException("history db down"));

        assertThrows(RuntimeException.class, () -> service.getConversation(1L, 10011L, 77L));
    }

    /** 列表页的在线位同样降级：presence 故障不能让会话列表整体失败。 */
    @Test
    void listConversationsDegradesWhenExecutorPresenceFails() {
        when(convDao.listByBizRef(1L, "WORKITEM_CLARIFICATION", "WORKITEM", 10011L, 3L))
                .thenReturn(java.util.List.of(clarificationConversation(10011L)));
        when(runtimePresence.isExecutorOnline(9L)).thenThrow(new RuntimeException("presence down"));

        java.util.List<ClarificationConversationVO> list = service.listConversations(1L, 10011L, 3L);

        assertEquals(1, list.size());
        assertFalse(list.get(0).isExecutorOnline());
    }
    @Test
    void projectsOnlyFiniteBrowserDisplayWithoutSourcePrivacy() {
        when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(10011L));
        AgentConversationTurnDO turn = new AgentConversationTurnDO();
        turn.setId(55L); turn.setDirection("OUT"); turn.setStatus("CANCELED");
        turn.setContent("响应已终止");
        turn.setSourceContext("{\"senderNick\":\"private\",\"conversationDisplay\":{\"content\":{\"code\":\"CANCELED\",\"args\":{}}}}");
        when(turnDao.listHistoryPage(1L, 77L, null, 51, false)).thenReturn(java.util.List.of(turn));
        var json = com.aliyun.autowonder.json.JSON.parseObject(com.aliyun.autowonder.json.JSON.toJSONString(
                service.getConversation(1L, 10011L, 77L).getTurns().get(0)));
        assertEquals("响应已终止", json.getString("content"));
        assertFalse(json.containsKey("sourceContext"));
        assertFalse(json.toJSONString().contains("private"));
        assertNotNull(json.getJSONObject("display"));
        assertEquals("CANCELED", json.getJSONObject("display").getJSONObject("content").getString("code"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"missing", "wrong", "agent"})
    void humanValidationKeepsRawTypeAndLocalizesAtGlobal200(String branch) {
        if ("wrong".equals(branch)) when(convDao.findById(1L, 77L)).thenReturn(clarificationConversation(999L));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> {
            if ("agent".equals(branch)) service.createConversation(1L, 10011L, 3L);
            else service.verifyConversationBelongsToWorkitem(1L, 10011L, 77L);
        });
        String raw = switch(branch) { case "wrong" -> "conversation does not belong to this workitem";
            case "agent" -> "agent not found"; default -> "conversation not found"; };
        assertEquals(raw, error.getMessage()); assertNull(error.getCause());
        org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
        try {
            var result = new com.aliyun.autowonder.common.web.GlobalExceptionHandler().handleIllegalArg(error);
            assertEquals("10001", result.getCode());
            assertEquals(switch(branch) {case "wrong" -> "This conversation does not belong to this Workitem.";
                case "agent" -> "Agent not found."; default -> "Conversation not found.";}, result.getMessage());
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.SIMPLIFIED_CHINESE);
            assertEquals(switch(branch) {case "wrong" -> "此会话不属于当前工单。";
                case "agent" -> "数字员工不存在。"; default -> "会话不存在。";},
                new com.aliyun.autowonder.common.web.GlobalExceptionHandler().handleIllegalArg(error).getMessage());

        } finally {org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();}
    }


    @Test
    void submitTurnRoutesManagedContinuationThroughOwnerWithoutNewSelection() {
        AgentConversationDO conv = clarificationConversation(10011L);
        conv.setAgentVersionId(48L);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.isManagedContinuation(conv)).thenReturn(true);
        when(executorRouter.selectContinuation(conv, false)).thenReturn(9L);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:m-1"))
                .thenReturn(null, turn(90L, "IN", "clarify"));

        service.submitTurn(1L, 10011L, 77L, 42L, "clarify", "m-1", null);

        verify(executorRouter).selectContinuation(conv, false);
        verify(executorRouter, never()).select(anyLong(), anyLong(), anyLong(), any());
        verify(conversationService).submitTurn(1L, 3L, "WORKITEM_CLARIFICATION",
                conv.getChannelConversationId(), "clarify", "web-clarification:77:m-1", null, 42L);
    }

    @Test
    void submitTurnQueuesManagedContinuationWithConversationVersionWhenOwnerSlotUnavailable() {
        AgentConversationDO conv = clarificationConversation(10011L);
        conv.setAgentVersionId(48L);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.isManagedContinuation(conv)).thenReturn(true);
        when(executorRouter.selectContinuation(conv, false)).thenReturn(null);
        when(executorRouter.canQueueOnOwner(1L, 3L, 48L, 9L, false)).thenReturn(true);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:m-2"))
                .thenReturn(null, turn(91L, "IN", "queued"));

        service.submitTurn(1L, 10011L, 77L, 42L, "queued", "m-2", null);

        verify(executorRouter).selectContinuation(conv, false);
        verify(executorRouter).canQueueOnOwner(1L, 3L, 48L, 9L, false);
        verify(executorRouter, never()).select(anyLong(), anyLong(), anyLong(), any());
        verify(conversationService).submitTurn(1L, 3L, "WORKITEM_CLARIFICATION",
                conv.getChannelConversationId(), "queued", "web-clarification:77:m-2", null, 42L);
    }

    @Test
    void submitTurnReportsOfflineWhenManagedContinuationNotQueueable() {
        AgentConversationDO conv = clarificationConversation(10011L);
        conv.setAgentVersionId(48L);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.isManagedContinuation(conv)).thenReturn(true);
        when(executorRouter.selectContinuation(conv, false)).thenReturn(null);
        when(executorRouter.canQueueOnOwner(1L, 3L, 48L, 9L, false)).thenReturn(false);

        BizException ex = assertThrows(BizException.class,
                () -> service.submitTurn(1L, 10011L, 77L, 42L, "hello", "m-offline", null));

        assertEquals(ErrorCode.CLARIFICATION_EXECUTOR_OFFLINE.getCode(), ex.getCode());
        verify(executorRouter, never()).select(anyLong(), anyLong(), anyLong(), any());
        verify(conversationService, never()).submitTurn(anyLong(), anyLong(), anyString(),
                anyString(), anyString(), anyString());
    }

    @Test
    void submitTurnFallsBackToOnlineVersionForManagedContinuationWithoutPinnedVersion() {
        AgentConversationDO conv = clarificationConversation(10011L);
        when(convDao.findById(1L, 77L)).thenReturn(conv);
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(50L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(executorRouter.isManagedContinuation(conv)).thenReturn(true);
        when(executorRouter.selectContinuation(conv, false)).thenReturn(null);
        when(executorRouter.canQueueOnOwner(1L, 3L, 50L, 9L, false)).thenReturn(true);
        when(turnDao.findByExternalMsgId(1L, "web-clarification:77:m-3"))
                .thenReturn(null, turn(92L, "IN", "queued"));

        service.submitTurn(1L, 10011L, 77L, 42L, "queued", "m-3", null);

        verify(executorRouter).selectContinuation(conv, false);
        verify(executorRouter).canQueueOnOwner(1L, 3L, 50L, 9L, false);
        verify(conversationService).submitTurn(1L, 3L, "WORKITEM_CLARIFICATION",
                conv.getChannelConversationId(), "queued", "web-clarification:77:m-3", null, 42L);
    }
}
