package com.aliyun.autowonder.dispatch;

import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.json.JSONObject;
import com.aliyun.autowonder.guidance.GuidanceService;
import com.aliyun.autowonder.guidance.InteractionWorkflowService;
import com.aliyun.autowonder.scheduledtask.compat.ScheduledTaskCapabilityGuard;
import java.util.function.Supplier;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DispatchResultCoordinatorTest {
    DispatchResultStore store = mock(DispatchResultStore.class);
    DispatchDao dao = mock(DispatchDao.class);
    DispatchService dispatches = mock(DispatchService.class);
    DispatchCheckpointService checkpoints = mock(DispatchCheckpointService.class);
    DispatchPauseService pauses = mock(DispatchPauseService.class);
    DispatchRecoveryService recovery = mock(DispatchRecoveryService.class);
    HandoffService handoffs = mock(HandoffService.class);
    GuidanceService guidance = mock(GuidanceService.class);
    InteractionWorkflowService workflows = mock(InteractionWorkflowService.class);
    ScheduledTaskCapabilityGuard scheduled = mock(ScheduledTaskCapabilityGuard.class);
    DispatchResultCoordinator coordinator;
    JSONObject input;
    DispatchDO dispatch;
    static final String RESULT_ID = "b55aa1a7-43d5-4452-b39a-278554b67942";
    @BeforeEach void setup() {
        coordinator = new DispatchResultCoordinator(store, dao, dispatches, checkpoints, pauses,
                recovery, handoffs, guidance, workflows, scheduled);
        when(store.transaction(any())).thenAnswer(call -> ((Supplier<?>)call.getArgument(0)).get());
        input = JSON.parseObject("{\"type\":\"TASK_RESULT\",\"resultProtocolVersion\":2,\"resultId\":\""
                + RESULT_ID + "\",\"dispatchId\":55,\"success\":true,\"checkpointSeq\":7,\"checkpointSha256\":\"sha256:abc\"}");
        dispatch = new DispatchDO(); dispatch.setId(55L); dispatch.setTenantId(100L);
        dispatch.setExecutorId(1L); dispatch.setWorkitemId(200L); dispatch.setStatus("RUNNING");
        when(dao.findById(55L)).thenReturn(dispatch);
    }
    @Test void replayReturnsOriginalAcceptedDecisionAfterCheckpointWasPruned() {
        JSONObject ack = JSON.parseObject("{\"disposition\":\"ACCEPTED\",\"accepted\":true,\"retryable\":false}");
        when(store.find(100,55,RESULT_ID)).thenReturn(new DispatchResultStore.Decision(1,
                DispatchResultCoordinator.payloadHash(input),ack,null));
        assertSame(ack, coordinator.handle(100,1,input).ack());
        verifyNoInteractions(checkpoints,dispatches,handoffs,dao,recovery);
    }
    @Test void unavailableSchemaReturnsRetryableWithoutTerminalMutation() {
        doThrow(new IllegalStateException("schema missing")).when(store).requireReady();
        JSONObject ack = coordinator.handle(100,1,input).ack();
        assertEquals("RETRYABLE",ack.getString("disposition"));
        assertEquals(RESULT_ID,ack.getString("resultId"));
        assertTrue(ack.getBoolean("retryable"));
        verifyNoInteractions(dao,dispatches,handoffs);
    }
    @Test void invalidCheckpointPersistsPlatformFailureBeforeRejection() {
        when(dispatches.rejectProtocolResult(100,1,55,"COMPLETION_CHECKPOINT_INVALID")).thenReturn(true);
        JSONObject ack = coordinator.handle(100,1,input).ack();
        assertEquals("REJECTED",ack.getString("disposition"));
        var order = inOrder(dispatches,store);
        order.verify(dispatches).rejectProtocolResult(100,1,55,"COMPLETION_CHECKPOINT_INVALID");
        order.verify(store).insert(eq(100L),eq(1L),eq(input),anyString(),eq(ack),isNull());
        verifyNoInteractions(handoffs);
    }
    @Test void failedPlatformRejectionRemainsRetryable() {
        assertEquals("RETRYABLE",coordinator.handle(100,1,input).ack().getString("disposition"));
        verify(store,never()).insert(anyLong(),anyLong(),any(),any(),any(),any());
    }
    @Test void handoffExceptionCannotProduceAnAcceptedDecision() {
        allowCompletion();
        input.put("handoff",JSON.parseObject("{\"to\":\"qa\",\"toType\":\"AGENT\"}"));
        when(dispatches.onResult(100L,1L,55,true,null,null,false,true,null)).thenReturn(true);
        when(dispatches.mayRouteHandoff(100,1,55)).thenReturn(true);
        when(handoffs.handle(100,200,55,"qa","AGENT")).thenThrow(new IllegalStateException("db unavailable"));
        assertEquals("RETRYABLE",coordinator.handle(100,1,input).ack().getString("disposition"));
        verify(store,never()).insert(anyLong(),anyLong(),any(),any(),any(),any());
    }
    @Test void handoffUsesDurableOwnerAndPersistsOutcomeBeforeAcknowledging() {
        allowCompletion();
        input.put("workitemId",999L);
        input.put("handoff",JSON.parseObject("{\"to\":\"qa\",\"toType\":\"AGENT\"}"));
        when(dispatches.onResult(100L,1L,55,true,null,null,false,true,null)).thenReturn(true);
        when(dispatches.mayRouteHandoff(100,1,55)).thenReturn(true);
        when(handoffs.handle(100,200,55,"qa","AGENT")).thenReturn(HandoffResult.agent(7,56));
        var result = coordinator.handle(100,1,input);
        assertEquals("ACCEPTED",result.ack().getString("disposition"));
        assertEquals(56,result.handoff().getLongValue("downstreamDispatchId"));
        var order=inOrder(store,handoffs);
        order.verify(store).lockSubject(dispatch);
        order.verify(store).lockDispatch(100,55);
        order.verify(handoffs).handle(100,200,55,"qa","AGENT");
        order.verify(store).insert(eq(100L),eq(1L),eq(input),anyString(),eq(result.ack()),eq(result.handoff()));
    }
    @Test void staleExecutorGetsDurableRejectionWithoutTerminalizingCurrentOwner() {
        assertEquals("REJECTED",coordinator.handle(100,2,input).ack().getString("disposition"));
        verifyNoInteractions(checkpoints,dispatches,handoffs);
        verify(store).insert(eq(100L),eq(2L),eq(input),anyString(),any(),isNull());
    }

    @ParameterizedTest @ValueSource(strings = {DispatchStatus.CANCELED, DispatchStatus.SUCCEEDED, DispatchStatus.FAILED})
    void acceptedDecisionReplaysOnlyForItsOwnerAcrossTerminalStates(String status) {
        dispatch.setStatus(status);
        JSONObject stored = JSON.parseObject("{\"type\":\"TASK_RESULT_ACK\",\"disposition\":\"ACCEPTED\","
                + "\"accepted\":true,\"retryable\":false,\"resultProtocolVersion\":2,\"resultId\":\"" + RESULT_ID + "\","
                + "\"reasonCode\":null}");
        when(store.find(100,55,RESULT_ID)).thenReturn(new DispatchResultStore.Decision(1,
                DispatchResultCoordinator.payloadHash(input),stored,null));
        JSONObject foreign = coordinator.handle(100,2,input).ack();
        assertEquals("RETRYABLE",foreign.getString("disposition"));
        assertEquals("RESULT_OWNER_MISMATCH",foreign.getString("reasonCode"));
        assertEquals(RESULT_ID,foreign.getString("resultId"));
        assertFalse(foreign.getBoolean("accepted"));
        assertTrue(foreign.getBoolean("retryable"));
        // The original identity and payload still receive the committed decision.
        assertSame(stored,coordinator.handle(100,1,input).ack());
        // A cross-identity replay must not mint a new durable decision.
        verify(store,never()).insert(anyLong(),anyLong(),any(),anyString(),any(),any());
        verifyNoInteractions(checkpoints,dispatches,handoffs);
    }

    @ParameterizedTest @ValueSource(strings = {DispatchStatus.CANCELED, DispatchStatus.SUCCEEDED, DispatchStatus.FAILED})
    void foreignExecutorWithoutPreviousDecisionGetsTerminalStaleRejection(String status) {
        dispatch.setStatus(status);
        JSONObject ack = coordinator.handle(100,2,input).ack();
        assertEquals("REJECTED",ack.getString("disposition"));
        assertEquals("STALE_EXECUTOR",ack.getString("reasonCode"));
        assertFalse(ack.getBoolean("accepted"));
        assertFalse(ack.getBoolean("retryable"));
        verify(store).insert(eq(100L),eq(2L),eq(input),anyString(),eq(ack),isNull());
        verifyNoInteractions(checkpoints,dispatches,handoffs,recovery);
    }
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void delayedSuccessPreservesReleasedPauseAndDoesNotReplayOldHandoff(boolean legacy) {
        if (legacy) { input.remove("resultProtocolVersion"); input.remove("resultId"); }
        dispatch.setStatus(DispatchStatus.PAUSED);
        input.put("handoff", JSON.parseObject("{\"to\":\"qa\",\"toType\":\"AGENT\"}"));
        input.put("workflowPlan", JSON.parseObject("{\"targetAgentId\":9}"));
        JSONObject ack = coordinator.handle(100, 1, input).ack();
        assertEquals("REJECTED", ack.getString("disposition"));
        assertEquals("DISPATCH_PAUSED", ack.getString("reasonCode"));
        assertFalse(ack.getBoolean("retryable"));
        verify(store).insert(eq(100L), eq(1L), any(), anyString(), eq(ack), isNull());
        verifyNoInteractions(checkpoints, pauses, dispatches, handoffs, guidance, workflows);
    }
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void delayedFailureCannotRestartOrFailReleasedPause(boolean legacy) {
        if (legacy) { input.remove("resultProtocolVersion"); input.remove("resultId"); }
        dispatch.setStatus(DispatchStatus.PAUSED);
        input.put("success", false);
        input.put("failureCategory", "runtime_recovery");
        JSONObject ack = coordinator.handle(100, 1, input).ack();
        assertEquals("DISPATCH_PAUSED", ack.getString("reasonCode"));
        verify(store).insert(eq(100L), eq(1L), any(), anyString(), eq(ack), isNull());
        verifyNoInteractions(checkpoints, pauses, dispatches, handoffs, guidance, workflows);
    }
    @Test void canonicalHashIgnoresObjectOrderButProtectsPayload() {
        JSONObject reordered=JSON.parseObject("{\"workflowPlan\":{\"z\":2,\"a\":1},\"resultSummary\":\"done\"}");
        JSONObject original=JSON.parseObject("{\"resultSummary\":\"done\",\"workflowPlan\":{\"a\":1,\"z\":2}}");
        assertEquals(DispatchResultCoordinator.payloadHash(original),DispatchResultCoordinator.payloadHash(reordered));
        reordered.put("resultSummary","changed");
        assertNotEquals(DispatchResultCoordinator.payloadHash(original),DispatchResultCoordinator.payloadHash(reordered));
    }
    @Test void optionalDebugLogCannotChangeBusinessIdentity() {
        String original=DispatchResultCoordinator.payloadHash(input);
        input.put("debugLog",JSON.parseObject("{\"status\":\"UPLOADED\",\"sha256\":\"abc\"}"));
        assertEquals(original,DispatchResultCoordinator.payloadHash(input));
        input.put("resultSummary","different business result");
        assertNotEquals(original,DispatchResultCoordinator.payloadHash(input));
    }
    @Test void failureHistoryDiagnosticsCannotChangeBusinessIdentityOrRouting() {
        String original=DispatchResultCoordinator.payloadHash(input);
        input.put("failureHistory",JSON.parseObject("{\"rounds\":[{\"phase\":\"routing_preflight\","
                + "\"attemptIndex\":1,\"sessionId\":\"689186f5-a6bd-4816-9fa1-6bff68e7b896\",\"status\":\"failed\","
                + "\"error\":\"round one\",\"diagnostics\":[{\"source\":\"provider_log\",\"code\":\"10605\","
                + "\"subCode\":\"model_queued\",\"message\":\"Queuing failed\","
                + "\"requestId\":\"f203f510-c793-4e82-b64d-18c879abb08c\"}]}],\"truncated\":false}"));
        assertEquals(original,DispatchResultCoordinator.payloadHash(input));
        input.put("success",false); input.put("failureCategory","tool_hook_blocked");
        input.put("error","workflow routing preflight failed: qoder semantic inactivity timeout after 10m0s");
        when(dispatches.onResult(100L,1L,55,false,null,input.getString("error"),false,false,"tool_hook_blocked")).thenReturn(true);
        assertEquals("ACCEPTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        verify(dispatches,never()).onExecutorUnavailableResult(anyLong(),anyLong(),anyLong(),any(),any(),anyLong(),anyLong());
        verify(store).insert(eq(100L),eq(1L),eq(input),eq(DispatchResultCoordinator.payloadHash(input)),any(),isNull());
    }
    @Test void failedResultPreservesCategoryWithoutCheckpointOrHandoff() {
        input.put("success",false); input.put("failureCategory","tool_hook_blocked");
        input.put("error","usage limit is tool output, not provider metadata");
        when(dispatches.onResult(100L,1L,55,false,null,input.getString("error"),false,false,"tool_hook_blocked")).thenReturn(true);
        assertEquals("ACCEPTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        verifyNoInteractions(checkpoints,handoffs);
        verify(dispatches,never()).onExecutorUnavailableResult(anyLong(),anyLong(),anyLong(),any(),any(),anyLong(),anyLong());
    }
    @Test void failoverUsesOnlyCommittedDecisionBudget() {
        input.put("success",false); input.put("failureCategory","runtime_recovery");
        when(store.countSessionRecoveryDecisions(100,55)).thenReturn(1L);
        when(dispatches.onExecutorUnavailableResult(100,1,55,"runtime_recovery",null,1,0L)).thenReturn(true);
        assertEquals("ACCEPTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        verify(dispatches).onExecutorUnavailableResult(100,1,55,"runtime_recovery",null,1,0L);
        verify(guidance).requeueForExecutorFailover(100,55);
        verifyNoInteractions(checkpoints,handoffs);
    }
    @Test void modelCredentialFailureWithinBudgetFailsOverOnce() {
        String error = "qoder could not switch to model \"dfmodel\": session/set_model: "
                + "Invalid or unavailable model; this session exposed no models";
        input.put("success", false);
        input.put("error", error);
        when(store.countModelCredentialFailovers(100, 55)).thenReturn(0L);
        when(store.countSessionRecoveryDecisions(100, 55)).thenReturn(0L);
        when(dispatches.onExecutorUnavailableResult(100, 1, 55,
                "agent_error.provider_auth_or_access", error, 0L, 0L)).thenReturn(true);

        assertEquals("ACCEPTED", coordinator.handle(100, 1, input).ack().getString("disposition"));

        verify(dispatches).onExecutorUnavailableResult(100, 1, 55,
                "agent_error.provider_auth_or_access", error, 0L, 0L);
        verify(guidance).requeueForExecutorFailover(100, 55);
        verify(dispatches).runPending(55);
        verify(guidance, never()).failForDispatch(anyLong(), anyLong(), any());
    }

    @Test void modelCredentialFailureBeyondBudgetTerminatesWithModelError() {
        String error = "qoder could not switch to model \"dfmodel\": session/set_model: "
                + "Invalid or unavailable model; this session exposed no models";
        input.put("success", false);
        input.put("error", error);
        when(store.countModelCredentialFailovers(100, 55)).thenReturn(1L);
        when(dispatches.onResult(100L, 1L, 55, false, null, error, false, false,
                "agent_error.provider_auth_or_access")).thenReturn(true);

        assertEquals("ACCEPTED", coordinator.handle(100, 1, input).ack().getString("disposition"));

        verify(dispatches).onResult(100L, 1L, 55, false, null, error, false, false,
                "agent_error.provider_auth_or_access");
        verify(dispatches, never()).onExecutorUnavailableResult(anyLong(), anyLong(), anyLong(),
                any(), any(), anyLong(), anyLong());
        verify(guidance).failForDispatch(100, 55, error);
        verify(guidance, never()).requeueForExecutorFailover(anyLong(), anyLong());
        verify(dispatches, never()).runPending(anyLong());
    }

    @Test void nonModelExecutorFailureIgnoresTheModelCredentialBudget() {
        input.put("success", false);
        input.put("failureCategory", "agent_error.provider_server_error");
        input.put("error", "got HTTP 503 from provider");
        when(store.countSessionRecoveryDecisions(100, 55)).thenReturn(0L);
        when(dispatches.onExecutorUnavailableResult(100, 1, 55,
                "agent_error.provider_server_error", "got HTTP 503 from provider", 0L, 0L)).thenReturn(true);

        coordinator.handle(100, 1, input);

        verify(store, never()).countModelCredentialFailovers(anyLong(), anyLong());
        verify(dispatches).onExecutorUnavailableResult(100, 1, 55,
                "agent_error.provider_server_error", "got HTTP 503 from provider", 0L, 0L);
    }

    @Test void replayedModelFailoverWhilePendingFinalizesFailed() {
        String error = "qoder could not switch to model \"dfmodel\": session/set_model: "
                + "Invalid or unavailable model; this session exposed no models";
        JSONObject ack = JSON.parseObject("{\"disposition\":\"ACCEPTED\",\"accepted\":true,\"retryable\":false}");
        input.put("success", false);
        input.put("error", error);
        // returnOwnedActiveToPending clears both status and executor ownership.
        dispatch.setStatus("PENDING");
        dispatch.setExecutorId(null);
        when(store.find(100, 55, RESULT_ID)).thenReturn(new DispatchResultStore.Decision(1,
                DispatchResultCoordinator.payloadHash(input), ack, null));
        when(store.countModelCredentialFailovers(100, 55)).thenReturn(1L);
        when(dispatches.onResult(eq(100L), isNull(), eq(55L), eq(false), isNull(), eq(error),
                eq(false), eq(false), eq("agent_error.provider_auth_or_access"))).thenReturn(true);

        DispatchResultCoordinator.Outcome outcome = coordinator.handle(100, 1, input);

        assertSame(ack, outcome.ack());
        // PENDING has no executor owner to compare, so finalization must not re-check ownership.
        verify(dispatches).onResult(eq(100L), isNull(), eq(55L), eq(false), isNull(), eq(error),
                eq(false), eq(false), eq("agent_error.provider_auth_or_access"));
        verify(dispatches, never()).onExecutorUnavailableResult(anyLong(), anyLong(), anyLong(),
                any(), any(), anyLong(), anyLong());
        verify(guidance).failForDispatch(100, 55, error);
        verify(store, never()).insert(anyLong(), anyLong(), any(), any(), any(), any());
    }

    @ParameterizedTest @ValueSource(strings = {"PACKAGING", "DISPATCHED", "ACKED", "RUNNING"})
    void replayedModelFailoverOnSameExecutorRedispatchFinalizesFailed(String status) {
        String error = "qoder could not switch to model \"dfmodel\": session/set_model: "
                + "Invalid or unavailable model; this session exposed no models";
        JSONObject ack = JSON.parseObject("{\"disposition\":\"ACCEPTED\",\"accepted\":true,\"retryable\":false}");
        input.put("success", false);
        input.put("error", error);
        dispatch.setStatus(status);
        dispatch.setExecutorId(1L);
        when(store.find(100, 55, RESULT_ID)).thenReturn(new DispatchResultStore.Decision(1,
                DispatchResultCoordinator.payloadHash(input), ack, null));
        when(store.countModelCredentialFailovers(100, 55)).thenReturn(1L);
        when(dispatches.onResult(eq(100L), isNull(), eq(55L), eq(false), isNull(), eq(error),
                eq(false), eq(false), eq("agent_error.provider_auth_or_access"))).thenReturn(true);

        DispatchResultCoordinator.Outcome outcome = coordinator.handle(100, 1, input);

        assertSame(ack, outcome.ack());
        verify(dispatches).onResult(eq(100L), isNull(), eq(55L), eq(false), isNull(), eq(error),
                eq(false), eq(false), eq("agent_error.provider_auth_or_access"));
        verify(guidance).failForDispatch(100, 55, error);
    }

    @Test void replayedModelFailoverOnAnotherExecutorsAttemptStaysReplayOnly() {
        String error = "qoder could not switch to model \"dfmodel\": session/set_model: "
                + "Invalid or unavailable model; this session exposed no models";
        JSONObject ack = JSON.parseObject("{\"disposition\":\"ACCEPTED\",\"accepted\":true,\"retryable\":false}");
        input.put("success", false);
        input.put("error", error);
        dispatch.setStatus("RUNNING");
        dispatch.setExecutorId(2L);
        when(store.find(100, 55, RESULT_ID)).thenReturn(new DispatchResultStore.Decision(1,
                DispatchResultCoordinator.payloadHash(input), ack, null));
        when(store.countModelCredentialFailovers(100, 55)).thenReturn(1L);

        DispatchResultCoordinator.Outcome outcome = coordinator.handle(100, 1, input);

        assertSame(ack, outcome.ack());
        verify(dispatches, never()).onResult(anyLong(), any(), anyLong(), anyBoolean(), any(), any(),
                anyBoolean(), anyBoolean(), any());
        verify(guidance, never()).failForDispatch(anyLong(), anyLong(), any());
    }

    @Test void replayedModelFailoverWithoutSpentBudgetStaysReplayOnly() {
        String error = "qoder could not switch to model \"dfmodel\": session/set_model: "
                + "Invalid or unavailable model; this session exposed no models";
        JSONObject ack = JSON.parseObject("{\"disposition\":\"ACCEPTED\",\"accepted\":true,\"retryable\":false}");
        input.put("success", false);
        input.put("error", error);
        dispatch.setStatus("PENDING");
        when(store.find(100, 55, RESULT_ID)).thenReturn(new DispatchResultStore.Decision(1,
                DispatchResultCoordinator.payloadHash(input), ack, null));
        when(store.countModelCredentialFailovers(100, 55)).thenReturn(0L);

        DispatchResultCoordinator.Outcome outcome = coordinator.handle(100, 1, input);

        assertSame(ack, outcome.ack());
        verify(dispatches, never()).onResult(anyLong(), any(), anyLong(), anyBoolean(), any(), any(),
                anyBoolean(), anyBoolean(), any());
        verify(guidance, never()).failForDispatch(anyLong(), anyLong(), any());
    }

    @ParameterizedTest @ValueSource(strings = {"FAILED", "SUCCEEDED", "CANCELED", "PAUSED"})
    void replayedModelFailoverOnTerminalOrPausedDispatchStaysReplayOnly(String status) {
        String error = "qoder could not switch to model \"dfmodel\": session/set_model: "
                + "Invalid or unavailable model; this session exposed no models";
        JSONObject ack = JSON.parseObject("{\"disposition\":\"ACCEPTED\",\"accepted\":true,\"retryable\":false}");
        input.put("success", false);
        input.put("error", error);
        dispatch.setStatus(status);
        when(store.find(100, 55, RESULT_ID)).thenReturn(new DispatchResultStore.Decision(1,
                DispatchResultCoordinator.payloadHash(input), ack, null));
        when(store.countModelCredentialFailovers(100, 55)).thenReturn(1L);

        DispatchResultCoordinator.Outcome outcome = coordinator.handle(100, 1, input);

        assertSame(ack, outcome.ack());
        verify(dispatches, never()).onResult(anyLong(), any(), anyLong(), anyBoolean(), any(), any(),
                anyBoolean(), anyBoolean(), any());
        verify(guidance, never()).failForDispatch(anyLong(), anyLong(), any());
    }

    @Test void legacyProvider5xxWithRelocationSignatureUsesBoundedSessionRecovery() {
        String error="qoder session relocation incomplete: open /Users/dev/.qoder/projects/-workspace/"
                +"0518c0cd-d556-47c1-b7db-a7e6c048d0ad.jsonl: operation not permitted";
        input.put("success",false); input.put("failureCategory","agent_error.provider_server_error"); input.put("error",error);
        when(store.countSessionRecoveryDecisions(100,55)).thenReturn(0L);
        when(dispatches.onExecutorUnavailableResult(100,1,55,"runtime_recovery",error,0L,0L)).thenReturn(true);
        assertEquals("ACCEPTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        ArgumentCaptor<JSONObject> stored=ArgumentCaptor.forClass(JSONObject.class);
        verify(store).insert(eq(100L),eq(1L),stored.capture(),eq(DispatchResultCoordinator.payloadHash(input)),any(),isNull());
        assertEquals("runtime_recovery",stored.getValue().getString("failureCategory"));
        verify(dispatches).onExecutorUnavailableResult(100,1,55,"runtime_recovery",error,0L,0L);
        verify(dispatches,never()).onResult(anyLong(),anyLong(),anyLong(),anyBoolean(),any(),any(),anyBoolean(),anyBoolean(),any());
        verify(guidance).requeueForExecutorFailover(100,55);
    }
    @Test void realProvider5xxKeepsProviderFailoverCategory() {
        input.put("success",false); input.put("failureCategory","agent_error.provider_server_error");
        input.put("error","got HTTP 503 from provider");
        when(store.countSessionRecoveryDecisions(100,55)).thenReturn(0L);
        when(dispatches.onExecutorUnavailableResult(100,1,55,"agent_error.provider_server_error","got HTTP 503 from provider",0L,0L)).thenReturn(true);
        coordinator.handle(100,1,input);
        verify(dispatches).onExecutorUnavailableResult(100,1,55,"agent_error.provider_server_error","got HTTP 503 from provider",0L,0L);
        verify(dispatches,never()).onExecutorUnavailableResult(anyLong(),anyLong(),anyLong(),eq("runtime_recovery"),any(),anyLong(),anyLong());
    }
    @Test void replayedTerminalResultIdReturnsCommittedDecisionWithoutNewStateChange() {
        JSONObject priorAck=JSON.parseObject("{\"type\":\"TASK_RESULT_ACK\",\"disposition\":\"ACCEPTED\",\"accepted\":true}");
        when(store.findLocked(100,55,RESULT_ID))
                .thenReturn(new DispatchResultStore.Decision(1,DispatchResultCoordinator.payloadHash(input),priorAck,null));
        assertSame(priorAck,coordinator.handle(100,1,input).ack());
        verify(store,never()).insert(anyLong(),anyLong(),any(),any(),any(),any());
        verifyNoInteractions(dispatches,guidance,handoffs);
    }
    @Test void transientPrepareFailureRequeuesWithoutFailingTheDispatch() {
        input.put("success",false);
        input.put("error","execute dispatch: prepare repos: materialize repo huishou: git command failed");
        when(dispatches.onPrepareFailure(100,1L,55,input.getString("error")))
                .thenReturn(DispatchRecoveryService.PrepareRetryOutcome.RETRIED);
        assertEquals("ACCEPTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        verify(guidance).requeueForExecutorFailover(100,55);
        verify(guidance,never()).failForDispatch(anyLong(),anyLong(),any());
        verify(dispatches,never()).runPending(anyLong());
        verifyNoInteractions(checkpoints,handoffs);
    }
    @Test void exhaustedPrepareRetryFallsBackToOrdinaryFailure() {
        input.put("success",false);
        input.put("error","execute dispatch: prepare repos: materialize repo huishou: git command failed");
        when(dispatches.onPrepareFailure(100,1L,55,input.getString("error")))
                .thenReturn(DispatchRecoveryService.PrepareRetryOutcome.EXHAUSTED);
        when(dispatches.onResult(100L,1L,55,false,null,input.getString("error"),false,false,null)).thenReturn(true);
        assertEquals("ACCEPTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        verify(guidance).failForDispatch(100,55,input.getString("error"));
    }
    @Test void permanentPrepareErrorSkipsTheRetryBudget() {
        input.put("success",false);
        input.put("error","execute dispatch: prepare repos: materialize repo app: remote branch not found");
        when(dispatches.onResult(100L,1L,55,false,null,input.getString("error"),false,false,null)).thenReturn(true);
        assertEquals("ACCEPTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        verify(dispatches,never()).onPrepareFailure(anyLong(),anyLong(),anyLong(),any());
        verify(guidance).failForDispatch(100,55,input.getString("error"));
    }

    @Test void completionWhilePausingCommitsReworkWithoutOrdinaryResult() {
        allowCompletion();
        when(pauses.onCompletedWhilePausing(100,1,55,7,"sha256:abc"))
                .thenReturn(DispatchPauseService.CompletionDisposition.PAUSED);
        assertEquals("ACCEPTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        verify(guidance).requeueDeliveredForDispatch(100,55);
        verify(workflows).onPaused(100,55);
        verifyNoInteractions(dispatches,handoffs);
    }
    @Test void failureWhilePausingRejectsResultAndDefersWaiterReleaseAfterCommit() {
        dispatch.setStatus(DispatchStatus.PAUSING);
        input.put("success", false);
        when(dispatches.onResult(100L, 1L, 55, false, null, null, false, false, null)).thenReturn(false);
        when(dispatches.rejectProtocolResult(100, 1, 55, "RESULT_STATE_CONFLICT")).thenReturn(true);
        when(dao.existsWaitingForPredecessor(100L, 55L)).thenReturn(true);

        JSONObject ack = coordinator.handle(100, 1, input).ack();

        assertEquals("REJECTED", ack.getString("disposition"));
        assertEquals("RESULT_STATE_CONFLICT", ack.getString("reasonCode"));
        var order = inOrder(store, workflows);
        order.verify(store).insert(eq(100L), eq(1L), eq(input), anyString(), eq(ack), isNull());
        order.verify(workflows).reconcileWaitersForPredecessor(100L, 55L);
    }

    @Test void acceptedTerminalFailureAlsoDefersWaiterRelease() {
        input.put("success", false);
        when(dispatches.onResult(100L, 1L, 55, false, null, null, false, false, null)).thenReturn(true);
        when(dao.existsWaitingForPredecessor(100L, 55L)).thenReturn(true);

        assertEquals("ACCEPTED", coordinator.handle(100, 1, input).ack().getString("disposition"));

        verify(workflows).reconcileWaitersForPredecessor(100L, 55L);
    }

    @Test void workflowPlanIsAppliedBeforeDecisionPersistence() {
        allowCompletion();
        JSONObject plan=JSON.parseObject("{\"targetAgentId\":9}");input.put("workflowPlan",plan);
        when(dispatches.onResult(100L,1L,55,true,null,null,false,false,null)).thenReturn(true);
        assertEquals("ACCEPTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        var order=inOrder(workflows,store);
        order.verify(workflows).apply(100,55,plan);
        order.verify(store).insert(eq(100L),eq(1L),eq(input),anyString(),any(),isNull());
    }
    @Test void canceledExecutionIsResolvedBeforeItsRejectedDecision() {
        when(recovery.cancelRequested(100,55)).thenReturn(true);
        when(recovery.onStopped(100,1,55)).thenReturn(true);
        assertEquals("REJECTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        var order=inOrder(recovery,store);
        order.verify(recovery).onStopped(100,1,55);
        order.verify(store).insert(eq(100L),eq(1L),eq(input),anyString(),any(),isNull());
        verifyNoInteractions(checkpoints,dispatches,handoffs);
    }

    @Test void legacyResultIsAcceptedAndReplayedWithoutV2CheckpointIdentity() {
        JSONObject legacy = JSON.parseObject("{\"type\":\"TASK_RESULT\",\"dispatchId\":55,\"success\":true,"
                + "\"resultSummary\":\"done\",\"checkpointReceiptVersion\":1,\"checkpointSeq\":7,"
                + "\"checkpointSha256\":\"sha256:old\"}");
        when(dispatches.onResult(100L,1L,55,true,"done",null,false,false,null)).thenReturn(true);

        var first = coordinator.handle(100,1,legacy);

        assertTrue(first.ack().getBoolean("accepted"));
        assertEquals("ACCEPTED", first.ack().getString("disposition"));
        assertTrue(DispatchResultCoordinator.validResultId(first.ack().getString("resultId")));
        ArgumentCaptor<JSONObject> inserted = ArgumentCaptor.forClass(JSONObject.class);
        verify(store).insert(eq(100L),eq(1L),inserted.capture(),anyString(),eq(first.ack()),isNull());
        String stableId = inserted.getValue().getString("resultId");
        assertTrue(DispatchResultCoordinator.validResultId(stableId));
        assertEquals(2, inserted.getValue().getIntValue("resultProtocolVersion"));
        verify(checkpoints,never()).matchesCompletionReceipt(anyLong(),anyLong(),anyString(),anyLong(),anyString());

        when(store.find(100,55,stableId)).thenReturn(new DispatchResultStore.Decision(1,
                DispatchResultCoordinator.payloadHash(inserted.getValue()), first.ack(), null));
        var replay = coordinator.handle(100,1,legacy);

        assertSame(first.ack(), replay.ack());
        verify(dispatches,times(1)).onResult(100L,1L,55,true,"done",null,false,false,null);
    }

    @Test void legacyCompletionCannotBypassAnExistingPauseIntent() {
        input.remove("resultProtocolVersion"); input.remove("resultId");
        dispatch.setStatus("PAUSING");
        when(pauses.onCompletedWhilePausing(100,1,55,7,"sha256:abc"))
                .thenReturn(DispatchPauseService.CompletionDisposition.REJECTED);
        when(dispatches.rejectProtocolResult(100,1,55,"COMPLETION_PAUSE_REJECTED")).thenReturn(true);
        assertEquals("REJECTED",coordinator.handle(100,1,input).ack().getString("disposition"));
        verify(dispatches,never()).onResult(anyLong(),anyLong(),anyLong(),anyBoolean(),any(),any(),anyBoolean(),anyBoolean(),any());
    }

    @Test void legacyFailoverDoesNotShadowLaterCompletionOnTheSameExecutor() {
        var decisions = new java.util.HashMap<String, DispatchResultStore.Decision>();
        when(store.find(eq(100L),eq(55L),anyString())).thenAnswer(call -> decisions.get(call.getArgument(2)));
        doAnswer(call -> {
            JSONObject frame = call.getArgument(2);
            decisions.put(frame.getString("resultId"),new DispatchResultStore.Decision(1,
                    call.getArgument(3),call.getArgument(4),call.getArgument(5)));
            return null;
        }).when(store).insert(anyLong(),anyLong(),any(),anyString(),any(),any());
        JSONObject failure=JSON.parseObject("{\"dispatchId\":55,\"success\":false,\"failureCategory\":\"runtime_recovery\"}");
        when(dispatches.onExecutorUnavailableResult(100,1,55,"runtime_recovery",null,0,0L)).thenReturn(true);
        assertTrue(coordinator.handle(100,1,failure).ack().getBooleanValue("accepted"));
        JSONObject completed=JSON.parseObject("{\"dispatchId\":55,\"success\":true}");
        when(dispatches.onResult(100L,1L,55,true,null,null,false,false,null)).thenReturn(true);
        assertTrue(coordinator.handle(100,1,completed).ack().getBooleanValue("accepted"));
        assertTrue(coordinator.handle(100,1,completed).ack().getBooleanValue("accepted"));
        verify(dispatches,times(1)).onResult(100L,1L,55,true,null,null,false,false,null);
        assertEquals(2,decisions.size());
    }

    @Test void partialV2IdentityDoesNotDowngradeToLegacyCompatibility() {
        JSONObject malformed = JSON.parseObject("{\"type\":\"TASK_RESULT\",\"dispatchId\":55,"
                + "\"success\":true,\"resultProtocolVersion\":2}");

        var result = coordinator.handle(100,1,malformed);

        assertEquals("RETRYABLE",result.ack().getString("disposition"));
        assertEquals("INVALID_RESULT_IDENTITY",result.ack().getString("reasonCode"));
        verifyNoInteractions(store,dao,dispatches,checkpoints,handoffs);
    }

    @Test void rejectedHandoffPersistsStructuredDetailForTheProgressView() {
        allowCompletion();
        input.put("handoff", JSON.parseObject("{\"to\":\"fs_dev\",\"toType\":\"AGENT\"}"));
        when(dispatches.onResult(100L,1L,55,true,null,null,false,true,null)).thenReturn(true);
        when(dispatches.mayRouteHandoff(100,1,55)).thenReturn(true);
        when(dispatches.rejectProtocolResult(100,1,55,"HANDOFF_TARGET_AGENT_HAS_NO_SDLC")).thenReturn(true);
        HandoffFailureDetail detail = new HandoffFailureDetail("TARGET_AGENT_HAS_NO_SDLC", "AGENT", 12L,
                "FS开发数字人", "FS_DEV", java.util.List.of("AGENT_SDLC_BINDING"),
                "handoff.suggestion.bind_agent_sdlc", 1);
        when(handoffs.handle(100,200,55,"fs_dev","AGENT"))
                .thenReturn(HandoffResult.rejected("TARGET_AGENT_HAS_NO_SDLC", "target agent has no SDLC", detail));

        var result = coordinator.handle(100,1,input);

        assertEquals("REJECTED", result.ack().getString("disposition"));
        assertEquals("HANDOFF_TARGET_AGENT_HAS_NO_SDLC", result.ack().getString("reasonCode"));
        verify(dispatches).recordHandoffRejection(100,55,detail);
        verify(store).insert(eq(100L),eq(1L),eq(input),anyString(),eq(result.ack()),isNull());
    }

    @Test void rejectedHandoffWithoutStructuredDetailSkipsTheDetailEvent() {
        allowCompletion();
        input.put("handoff", JSON.parseObject("{\"to\":\"fs_dev\",\"toType\":\"AGENT\"}"));
        when(dispatches.onResult(100L,1L,55,true,null,null,false,true,null)).thenReturn(true);
        when(dispatches.mayRouteHandoff(100,1,55)).thenReturn(true);
        when(dispatches.rejectProtocolResult(100,1,55,"HANDOFF_SOURCE_SUPERSEDED")).thenReturn(true);
        when(handoffs.handle(100,200,55,"fs_dev","AGENT"))
                .thenReturn(HandoffResult.rejected("SOURCE_SUPERSEDED", "source dispatch was fenced before handoff"));

        var result = coordinator.handle(100,1,input);

        assertEquals("REJECTED", result.ack().getString("disposition"));
        verify(dispatches, never()).recordHandoffRejection(anyLong(), anyLong(), any());
    }

    private void allowCompletion() {
        when(checkpoints.matchesCompletionReceipt(100,55,RESULT_ID,7,"sha256:abc")).thenReturn(true);
    }
}
