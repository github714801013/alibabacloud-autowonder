package com.aliyun.autowonder.websocket;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import javax.websocket.CloseReason;
import javax.websocket.Session;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InboundFrameSchedulerTest {
    private static ExecutorSession session(long tenant, long executor, String id) {
        Session ws = mock(Session.class);
        when(ws.getId()).thenReturn(id);
        when(ws.isOpen()).thenReturn(true);
        return new ExecutorSession(executor, 10, tenant, ws);
    }

    @Test
    void queuedFramesAreDiscardedAfterDeletionEvenIfSocketIsStillOpen() {
        var registry=new SessionRegistry();var tasks=new ArrayDeque<Runnable>();
        var scheduler=new InboundFrameScheduler(registry,tasks::add,tasks::add,tasks::add,8);
        var executor=session(100,1,"old");var live=new AtomicBoolean(true);executor.setCurrentBinding(live::get);registry.register(executor);
        scheduler.dispatch(executor,55,"TASK_ACK",()->fail("deleted frame executed"));
        scheduler.heartbeat(executor,()->fail("deleted heartbeat executed"));
        live.set(false);
        while(!tasks.isEmpty())tasks.remove().run();
    }
    @Test
    void boundsQueuedFramesAndRecoversCapacityWithoutRunningRejectedWorkOnTheReader() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 1);
        var first = session(100, 1, "first");
        var rejected = session(100, 2, "rejected");
        var completed = new ArrayList<String>();
        scheduler.dispatch(first, 55, "TASK_RESULT", () -> completed.add("first"));
        scheduler.dispatch(rejected, 56, "TASK_RESULT", () -> completed.add("rejected"));
        assertTrue(completed.isEmpty());
        verify(rejected.getSession()).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));
        tasks.remove().run();
        scheduler.dispatch(first, 57, "TASK_ACK", () -> completed.add("next"));
        tasks.remove().run();
        assertEquals(List.of("first", "next"), completed);
    }

    @Test
    void executorRejectionReleasesAdmissionAndNeverFabricatesAReceipt() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var rejecting = new AtomicBoolean(true);
        var tasks = new ArrayDeque<Runnable>();
        Executor pool = task -> {
            if (rejecting.get()) throw new RejectedExecutionException("full");
            tasks.add(task);
        };
        var scheduler = new InboundFrameScheduler(registry, pool, pool, pool, 1);
        var old = session(100, 1, "old");
        scheduler.dispatch(old, 55, "TASK_RESULT", () -> fail("rejected action must not execute"));
        verify(old.getSession()).close(any(CloseReason.class));
        verify(old.getSession(), never()).getBasicRemote();
        rejecting.set(false);
        var replacement = session(100, 1, "new");
        var replayed = new AtomicBoolean();
        scheduler.dispatch(replacement, 55, "TASK_RESULT", () -> replayed.set(true));
        tasks.remove().run();
        assertTrue(replayed.get());
    }

    @Test
    void heartbeatExecutorRejectionDropsSideEffectsWithoutClosingSession() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var rejecting = new AtomicBoolean(true);
        var heartbeats = new ArrayDeque<Runnable>();
        Executor heartbeatPool = task -> {
            if (rejecting.get()) throw new RejectedExecutionException("full");
            heartbeats.add(task);
        };
        var conversations = new ArrayDeque<Runnable>();
        var controls = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, controls::add, controls::add, heartbeatPool,
                conversations::add, 1, 1, 1, 1);
        var session = session(100, 1, "current");
        var completed = new ArrayList<String>();
        scheduler.dispatchConversation(session, 29384L, "CONVERSATION_TURN_EVENT",
                () -> completed.add("conversation"));

        List<LogEvent> events = captureSchedulerWarn(() ->
                scheduler.heartbeat(session, () -> fail("rejected heartbeat side effects must not run")));

        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.WARN
                && event.getMessage().getFormattedMessage().contains(
                        "inbound heartbeat side effects dropped executorId=1 type=HEARTBEAT "
                                + "reason=EXECUTOR queued=1 pendingHeartbeatCount=0")));
        verify(session.getSession(), never()).close(any(CloseReason.class));
        assertEquals(1, conversations.size());

        conversations.remove().run();
        assertEquals(List.of("conversation"), completed);

        rejecting.set(false);
        scheduler.heartbeat(session, () -> completed.add("heartbeat"));
        verify(session.getSession(), never()).close(any(CloseReason.class));
        assertEquals(1, heartbeats.size());
        heartbeats.remove().run();
        assertEquals(List.of("conversation", "heartbeat"), completed);
    }

    @Test
    void queuesSkipReplacedSessionAndRetainNewSessionOrderAndTenantIsolation() {
        var registry = new SessionRegistry();
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8);
        var old = session(100, 1, "old");
        var replacement = session(100, 1, "new");
        var otherTenant = session(200, 2, "other");
        registry.register(old);
        registry.register(otherTenant);
        var events = new ArrayList<String>();
        scheduler.dispatch(old, 55, "TASK_RESULT", () -> events.add("stale"));
        registry.register(replacement);
        scheduler.dispatch(replacement, 55, "TASK_ACK", () -> events.add("new-ack"));
        scheduler.dispatch(otherTenant, 55, "TASK_ACK", () -> events.add("other-tenant"));
        scheduler.dispatch(replacement, 55, "TASK_PROGRESS", () -> events.add("new-progress"));
        while (!tasks.isEmpty()) tasks.remove().run();
        assertEquals(List.of("new-ack", "other-tenant", "new-progress"), events);
    }

    @Test
    void failedFrameDoesNotStrandFollowingFramesAndEachKeepsItsOwnTraceContext() {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 4);
        var session = session(100, 1, "current");
        var contexts = new ArrayList<String>();
        try {
            MDC.put("traceId", "first");
            scheduler.dispatch(session, 55, "TASK_RESULT", () -> {
                contexts.add(MDC.get("traceId"));
                throw new IllegalStateException("retryable fixture failure");
            });
            MDC.put("traceId", "second");
            scheduler.dispatch(session, 55, "TASK_RESULT", () -> contexts.add(MDC.get("traceId")));
            MDC.put("traceId", "caller");
            while (!tasks.isEmpty()) tasks.remove().run();
            assertEquals(List.of("first", "second"), contexts);
            assertEquals("caller", MDC.get("traceId"));
        } finally {
            MDC.clear();
        }
    }

    @Test
    void heartbeatSideEffectsKeepOnlyTheLatestWaitingSnapshot() {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 2);
        var session = session(100, 1, "current");
        var values = new ArrayList<Integer>();
        for (int i = 0; i < 100; i++) {
            int value = i;
            scheduler.heartbeat(session, () -> values.add(value));
        }
        while (!tasks.isEmpty()) tasks.remove().run();
        assertEquals(List.of(99), values);
    }

    @Test
    void traceBacklogDoesNotConsumeHeartbeatAdmissionAndBothRemainBounded() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var frames = new ArrayDeque<Runnable>();
        var heartbeats = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, frames::add, frames::add, heartbeats::add, 1);
        var noisy = session(100, 1, "noisy");
        var healthy = session(100, 2, "healthy");
        var excess = session(100, 3, "excess");
        var completed = new ArrayList<String>();
        scheduler.dispatch(noisy, 55, "TASK_PROGRESS", () -> completed.add("progress"));
        scheduler.heartbeat(healthy, () -> completed.add("heartbeat"));
        verify(healthy.getSession(), never()).close(any(CloseReason.class));
        assertEquals(1, frames.size());
        assertEquals(1, heartbeats.size());
        assertTrue(completed.isEmpty());
        scheduler.heartbeat(excess, () -> fail("superseded snapshot"));
        scheduler.heartbeat(excess, () -> completed.add("deferred"));
        verify(excess.getSession(), never()).close(any(CloseReason.class));
        assertEquals(1, heartbeats.size());
        frames.remove().run();
        scheduler.dispatch(noisy, 56, "TASK_ACK", () -> completed.add("ack"));
        frames.remove().run();
        heartbeats.remove().run();
        scheduler.retryHeartbeats();
        heartbeats.remove().run();
        scheduler.heartbeat(healthy, () -> completed.add("next-heartbeat"));
        heartbeats.remove().run();
        assertEquals(List.of("progress", "ack", "heartbeat", "deferred", "next-heartbeat"), completed);
    }

    @Test
    void rejectedHeartbeatResumesOnRecoveryWithoutClosingSocketOrExecutingOnReader() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var rejecting = new AtomicBoolean(true);
        var tasks = new ArrayDeque<Runnable>();
        Executor pool = task -> {
            if (rejecting.get()) throw new RejectedExecutionException("full");
            tasks.add(task);
        };
        var scheduler = new InboundFrameScheduler(registry, pool, pool, pool, 2);
        var session = session(100, 1, "current");
        var completed = new ArrayList<Integer>();
        scheduler.heartbeat(session, () -> completed.add(1));
        scheduler.heartbeat(session, () -> completed.add(2));
        verify(session.getSession(), never()).close(any(CloseReason.class));
        rejecting.set(false);
        scheduler.retryHeartbeats();
        assertTrue(completed.isEmpty());
        tasks.remove().run();
        scheduler.retryHeartbeats();
        assertEquals(List.of(2), completed);
        assertTrue(tasks.isEmpty());
    }

    @Test
    void deferredHeartbeatsAreBoundedAndNeverRunForReplacedSocket() {
        var registry = new SessionRegistry();
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 1);
        for (int i = 1; i <= 6; i++) {
            var session = session(100, i, "socket-" + i);
            registry.register(session);
            scheduler.heartbeat(session, () -> {});
        }
        assertEquals(1, tasks.size());
        tasks.remove().run();
        scheduler.retryHeartbeats();
        assertEquals(1, tasks.size());
        tasks.remove().run();
        scheduler.retryHeartbeats();
        assertTrue(tasks.isEmpty());

        var current = session(100, 7, "original");
        var replaced = session(100, 8, "replace");
        registry.register(current);
        registry.register(replaced);
        scheduler.heartbeat(current, () -> {});
        scheduler.heartbeat(replaced, () -> fail("stale heartbeat"));
        registry.register(session(100, 8, "replacement"));
        tasks.remove().run();
        scheduler.retryHeartbeats();
        while (!tasks.isEmpty()) tasks.remove().run();
    }

    @Test
    void queuedHeartbeatCannotStarveLeaseRenewalWhenEveryWorkerWaitExceedsOnePeriod() {
        var registry = new SessionRegistry();
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 1);
        var es = session(100, 13541, "busy");
        registry.register(es);
        var renewed = new ArrayList<Long>();
        for (int cycle = 0; cycle < 5; cycle++) {
            for (int interval = 0; interval < 3; interval++) {
                long revision = es.receivedHeartbeat();
                scheduler.heartbeat(es, () -> {
                    if (es.isLatestHeartbeat(revision)) renewed.add(revision);
                });
            }
            tasks.remove().run();
            scheduler.retryHeartbeats();
        }
        assertEquals(List.of(3L, 6L, 9L, 12L, 15L), renewed);
        assertTrue(tasks.isEmpty());
    }

    @Test
    void boundsPerDispatchBacklogWithoutClosingOtherExecutors() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 10, 1);
        // 一个执行器会话承载多个 dispatch，拒绝粒度为整条会话，因此只会影响同一执行器。
        var busy = session(100, 1, "busy");
        var other = session(100, 2, "other");
        scheduler.dispatch(busy, 55, "TASK_RESULT", () -> { });
        scheduler.dispatch(busy, 55, "TASK_RESULT", () -> fail("critical backlog must be bounded"));
        verify(busy.getSession()).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));
        scheduler.dispatch(other, 56, "TASK_PROGRESS", () -> { });
        verify(other.getSession(), never()).close(any(CloseReason.class));
    }

    @Test
    void queuedProgressKeepsOnlyTheLatestWithoutClosingSession() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 10, 2);
        var session = session(100, 1, "busy");
        var completed = new ArrayList<String>();
        scheduler.dispatch(session, 55, "TASK_PROGRESS", () -> completed.add("first"));
        scheduler.dispatch(session, 55, "TASK_PROGRESS", () -> completed.add("stale"));
        scheduler.dispatch(session, 55, "TASK_PROGRESS", () -> completed.add("latest"));
        verify(session.getSession(), never()).close(any(CloseReason.class));
        while (!tasks.isEmpty()) tasks.remove().run();
        assertEquals(List.of("first", "latest"), completed);
    }

    @Test
    void progressOverflowDropsIncomingFrameInsteadOfClosingSession() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 10, 1);
        var session = session(100, 1, "busy");
        var completed = new ArrayList<String>();
        scheduler.dispatch(session, 55, "TASK_PROGRESS", () -> completed.add("first"));
        scheduler.dispatch(session, 55, "TASK_PROGRESS", () -> completed.add("dropped"));
        verify(session.getSession(), never()).close(any(CloseReason.class));
        while (!tasks.isEmpty()) tasks.remove().run();
        assertEquals(List.of("first"), completed);
    }

    @Test
    void progressMergeKeepsQueuedCriticalFramesInOrder() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 10, 3);
        var session = session(100, 1, "busy");
        var completed = new ArrayList<String>();
        scheduler.dispatch(session, 55, "TASK_PROGRESS", () -> completed.add("p1"));
        scheduler.dispatch(session, 55, "TASK_ACK", () -> completed.add("ack"));
        scheduler.dispatch(session, 55, "TASK_PROGRESS", () -> completed.add("p2"));
        scheduler.dispatch(session, 55, "TASK_PROGRESS", () -> completed.add("p3"));
        verify(session.getSession(), never()).close(any(CloseReason.class));
        while (!tasks.isEmpty()) tasks.remove().run();
        assertEquals(List.of("p1", "ack", "p3"), completed);
    }

    @Test
    void perDispatchLimitDoesNotApplyToHeartbeatLane() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 10, 1);
        var session = session(100, 1, "busy");
        var completed = new ArrayList<String>();
        scheduler.dispatch(session, 55, "TASK_PROGRESS", () -> completed.add("progress"));
        scheduler.heartbeat(session, () -> completed.add("heartbeat"));
        verify(session.getSession(), never()).close(any(CloseReason.class));
        while (!tasks.isEmpty()) tasks.remove().run();
        assertEquals(List.of("progress", "heartbeat"), completed);
    }

    @Test
    void conversationFramesRunInArrivalOrderPerTurn() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8);
        var session = session(100, 1, "busy");
        var completed = new ArrayList<String>();
        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT", () -> completed.add("event-1"));
        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_ACK", () -> completed.add("ack"));
        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT", () -> completed.add("event-2"));
        verify(session.getSession(), never()).close(any(CloseReason.class));
        while (!tasks.isEmpty()) tasks.remove().run();
        assertEquals(List.of("event-1", "ack", "event-2"), completed);
    }

    @Test
    void conversationFramesUseTheirOwnLaneInsteadOfDispatchControls() {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var controls = new ArrayDeque<Runnable>();
        var conversations = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, controls::add, controls::add, controls::add,
                conversations::add, 8, 8, 8, 8);
        var session = session(100, 1, "busy");
        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT", () -> { });
        scheduler.dispatch(session, 56, "TASK_ACK", () -> { });
        assertEquals(1, conversations.size());
        assertEquals(1, controls.size());
    }

    @Test
    void conversationFrameInvokesAbandonWhenSessionIsNoLongerCurrent() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(false);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8);
        var session = session(100, 1, "busy");
        var abandoned = new ArrayList<String>();
        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT",
                () -> fail("stale action must not execute"), () -> abandoned.add("event"));

        assertEquals(List.of("event"), abandoned);
        assertTrue(tasks.isEmpty());
        verify(session.getSession(), never()).close(any(CloseReason.class));
    }

    @Test
    void conversationFrameAbandonsWhenExecutorPoolRejects() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var rejecting = new AtomicBoolean(true);
        var tasks = new ArrayDeque<Runnable>();
        Executor pool = task -> {
            if (rejecting.get()) throw new RejectedExecutionException("full");
            tasks.add(task);
        };
        var scheduler = new InboundFrameScheduler(registry, pool, pool, pool, pool, 8, 8, 8, 8);
        var session = session(100, 1, "busy");
        var abandoned = new AtomicBoolean();

        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT",
                () -> fail("rejected conversation action must not execute"), () -> abandoned.set(true));

        assertTrue(abandoned.get());
        assertTrue(tasks.isEmpty());
        verify(session.getSession()).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));
    }

    @Test
    void conversationPerTurnOverflowClosesSessionForReplay() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 8, 1);
        var session = session(100, 1, "busy");
        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT", () -> {});
        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT", () -> {});
        verify(session.getSession()).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));
    }

    @Test
    void conversationGlobalOverflowClosesSessionForReplay() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 2, 8);
        var session = session(100, 1, "busy");
        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT", () -> {});
        scheduler.dispatchConversation(session, 56, "CONVERSATION_TURN_EVENT", () -> {});
        scheduler.dispatchConversation(session, 57, "CONVERSATION_TURN_EVENT", () -> {});
        verify(session.getSession()).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));
    }

    @Test
    void staleSessionQueueIsPurgedBeforeCapacityAndAbandonedOnce() throws Exception {
        var registry = new SessionRegistry();
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 1, 1);
        var old = session(100, 1, "old");
        var replacement = session(100, 1, "new");
        registry.register(old);
        var oldActions = new AtomicInteger();
        var oldAbandons = new AtomicInteger();
        scheduler.dispatchConversation(old, 77, "CONVERSATION_TURN_EVENT",
                oldActions::incrementAndGet, oldAbandons::incrementAndGet);
        assertTrue(scheduler.isConversationQueueFull(100, 77));
        assertFalse(scheduler.isConversationQueueFull(100, 78));
        registry.register(replacement);
        var newActions = new AtomicInteger();
        scheduler.dispatchConversation(replacement, 77, "CONVERSATION_TURN_EVENT",
                newActions::incrementAndGet);

        assertEquals(1, oldAbandons.get());
        assertTrue(scheduler.isConversationQueueFull(100, 77));
        assertEquals(2, tasks.size());

        tasks.remove().run();
        assertEquals(0, oldActions.get());
        assertEquals(1, oldAbandons.get());

        tasks.remove().run();
        assertEquals(1, newActions.get());
        assertFalse(scheduler.isConversationQueueFull(100, 77));
        verify(replacement.getSession(), never()).close(any(CloseReason.class));
    }

    @Test
    void stalePurgeOnlyRemovesMatchingKeyAndKeepsCurrentEntries() {
        var registry = new SessionRegistry();
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 8, 8);
        var old = session(100, 1, "old");
        var otherTenant = session(200, 2, "other");
        registry.register(old);
        registry.register(otherTenant);
        var old55Actions = new AtomicInteger();
        var old55Abandons = new AtomicInteger();
        var old56Actions = new AtomicInteger();
        var old56Abandons = new AtomicInteger();
        var otherActions = new AtomicInteger();
        scheduler.dispatchConversation(old, 55, "CONVERSATION_TURN_EVENT",
                old55Actions::incrementAndGet, old55Abandons::incrementAndGet);
        scheduler.dispatchConversation(old, 56, "CONVERSATION_TURN_EVENT",
                old56Actions::incrementAndGet, old56Abandons::incrementAndGet);
        scheduler.dispatchConversation(otherTenant, 55, "CONVERSATION_TURN_EVENT",
                otherActions::incrementAndGet);
        var replacement = session(100, 1, "new");
        registry.register(replacement);
        var new55First = new AtomicInteger();
        var new55Second = new AtomicInteger();
        scheduler.dispatchConversation(replacement, 55, "CONVERSATION_TURN_EVENT", new55First::incrementAndGet);
        scheduler.dispatchConversation(replacement, 55, "CONVERSATION_TURN_EVENT", new55Second::incrementAndGet);

        assertEquals(1, old55Abandons.get());
        assertEquals(0, old56Abandons.get());
        while (!tasks.isEmpty()) tasks.remove().run();

        assertEquals(0, old55Actions.get());
        assertEquals(0, old56Actions.get());
        assertEquals(1, old56Abandons.get());
        assertEquals(1, otherActions.get());
        assertEquals(1, new55First.get());
        assertEquals(1, new55Second.get());
    }

    @Test
    void conversationTurnOverflowWarningKeepsLegacySignatureAndAddsCounts() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 8, 1);
        var session = session(100, 1, "turbo");
        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT", () -> {});
        List<LogEvent> events = captureSchedulerWarn(() ->
                scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT", () -> {}));

        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.WARN
                && event.getMessage().getFormattedMessage().contains(
                        "inbound frame queue full executorId=1 turnId=55 type=CONVERSATION_TURN_EVENT "
                                + "reason=CONVERSATION_TURN; closing session for replay "
                                + "queued=1 pendingConversationCount=1")));
        verify(session.getSession()).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));
    }

    @Test
    void conversationGlobalOverflowWarningRetainsReasonAndPendingCount() throws Exception {
        var registry = mock(SessionRegistry.class);
        when(registry.isCurrent(any())).thenReturn(true);
        var tasks = new ArrayDeque<Runnable>();
        var scheduler = new InboundFrameScheduler(registry, tasks::add, tasks::add, tasks::add, 8, 8, 1, 8);
        var session = session(100, 1, "busy");
        scheduler.dispatchConversation(session, 55, "CONVERSATION_TURN_EVENT", () -> {});
        List<LogEvent> events = captureSchedulerWarn(() ->
                scheduler.dispatchConversation(session, 56, "CONVERSATION_TURN_EVENT", () -> {}));

        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.WARN
                && event.getMessage().getFormattedMessage().contains(
                        "inbound frame queue full executorId=1 turnId=56 type=CONVERSATION_TURN_EVENT "
                                + "reason=CONVERSATION_GLOBAL; closing session for replay "
                                + "queued=0 pendingConversationCount=1")));
        verify(session.getSession()).close(argThat(reason -> reason.getCloseCode().getCode() == 1013));
    }

    private static List<LogEvent> captureSchedulerWarn(Runnable action) {
        Logger logger = (Logger) LogManager.getLogger(InboundFrameScheduler.class);
        Level previous = logger.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.WARN);
        try {
            action.run();
            return new ArrayList<>(appender.events);
        } finally {
            logger.removeAppender(appender);
            logger.setLevel(previous);
            appender.stop();
        }
    }

    private static final class CapturingAppender extends AbstractAppender {
        private final List<LogEvent> events = new ArrayList<>();

        private CapturingAppender() {
            super("inbound-frame-scheduler-test", null, PatternLayout.createDefaultLayout(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
        }
    }
}
