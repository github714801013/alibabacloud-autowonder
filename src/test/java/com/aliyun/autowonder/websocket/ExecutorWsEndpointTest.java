package com.aliyun.autowonder.websocket;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import javax.websocket.CloseReason;
import javax.websocket.Session;
import java.io.EOFException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExecutorWsEndpointTest {
    @Test
    void retiredCancellationNeverRegistersPresenceOrRoutesInboundBusinessFrames() throws Exception {
        var context = new org.springframework.context.support.GenericApplicationContext();
        var auth = mock(ExecutorWsAuthenticator.class);
        var cancellation = mock(RetiredQcaCancellation.class);
        var registry = mock(SessionRegistry.class);
        var presence = mock(PresenceManager.class);
        var router = mock(InboundFrameRouter.class);
        var principal = new RetiredQcaCancellation.Principal(100, 9, 8, 3, "original");
        org.mockito.Mockito.when(auth.authenticate(9L, "worker", "3")).thenReturn(ExecutorWsAuthenticator.AuthResult.fail());
        org.mockito.Mockito.when(cancellation.authenticate(9L, "worker", "3")).thenReturn(principal);
        String frame = "{\"type\":\"TASK_PAUSE\",\"dispatchId\":12,\"cancel\":true}";
        org.mockito.Mockito.when(cancellation.frames(principal)).thenReturn(java.util.List.of(frame));
        context.registerBean(ExecutorWsAuthenticator.class, () -> auth);
        context.registerBean(RetiredQcaCancellation.class, () -> cancellation);
        context.registerBean(SessionRegistry.class, () -> registry);
        context.registerBean(PresenceManager.class, () -> presence);
        context.registerBean(InboundFrameRouter.class, () -> router);
        context.refresh(); new WsSpringContext().setApplicationContext(context);
        var socket = mock(Session.class);
        var remote = mock(javax.websocket.RemoteEndpoint.Basic.class);
        org.mockito.Mockito.when(socket.getBasicRemote()).thenReturn(remote);
        org.mockito.Mockito.when(socket.getRequestParameterMap()).thenReturn(java.util.Map.of(
                "token", java.util.List.of("worker"), "executorId", java.util.List.of("9"),
                "workerGeneration", java.util.List.of("3")));
        try {
            var endpoint = new ExecutorWsEndpoint();
            endpoint.onOpen(socket);
            endpoint.onMessage("{\"type\":\"TASK_RESULT\"}", socket);
            endpoint.onMessage("{\"type\":\"HEARTBEAT\"}", socket);
            endpoint.onClose(socket, null);
            verify(remote).sendText(frame);
            org.mockito.Mockito.verifyNoInteractions(registry, presence, router);
        } finally { new WsSpringContext().setApplicationContext(null); context.close(); }
    }

    @Test
    void deletionWinningAfterAuthenticationClosesTheNewlyAttachedSocket() throws Exception {
        var context=new org.springframework.context.support.GenericApplicationContext();
        var auth=mock(ExecutorWsAuthenticator.class);var registry=new SessionRegistry();var presence=mock(PresenceManager.class);
        org.mockito.Mockito.when(auth.authenticate(9L,"worker")).thenReturn(ExecutorWsAuthenticator.AuthResult.success(9L,5L,100L));
        org.mockito.Mockito.when(auth.isCurrent(org.mockito.ArgumentMatchers.any())).thenReturn(false);
        org.mockito.Mockito.when(presence.announceSession(org.mockito.ArgumentMatchers.eq(9L), org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        context.registerBean(ExecutorWsAuthenticator.class,()->auth);context.registerBean(SessionRegistry.class,()->registry);context.registerBean(PresenceManager.class,()->presence);
        context.registerBean(com.aliyun.autowonder.guidance.GuidanceService.class,()->mock(com.aliyun.autowonder.guidance.GuidanceService.class));
        context.refresh();new WsSpringContext().setApplicationContext(context);
        var socket=mock(Session.class);org.mockito.Mockito.when(socket.getId()).thenReturn("socket");
        org.mockito.Mockito.when(socket.getRequestParameterMap()).thenReturn(java.util.Map.of("token",java.util.List.of("worker"),"executorId",java.util.List.of("9")));
        try {
            new ExecutorWsEndpoint().onOpen(socket);
            org.junit.jupiter.api.Assertions.assertNull(registry.findByExecutorId(9L));
            verify(socket).close(org.mockito.ArgumentMatchers.any(javax.websocket.CloseReason.class));verify(presence).unregister(9L,5L);
        } finally {new WsSpringContext().setApplicationContext(null);context.close();}
    }

    @Test
    void configuresTextMessageBufferAboveRuntimeFrameBudget() {
        Session session = mock(Session.class);

        ExecutorWsEndpoint.configureMessageLimits(session);

        verify(session).setMaxTextMessageBufferSize(1024 * 1024);
    }

    @Test
    void isolatesInboundFrameRoutingFailureFromWebSocketContainer() {
        ExecutorSession executor = mock(ExecutorSession.class);
        InboundFrameRouter router = mock(InboundFrameRouter.class);
        doThrow(new IllegalStateException("temporary workflow failure"))
                .when(router).route(executor, "result");

        assertDoesNotThrow(() -> ExecutorWsEndpoint.routeSafely(executor, "result", router));

        verify(router).route(executor, "result");
    }

    @Test
    void normalCloseLogsInfoWithCloseMetadataAndCleansUp() throws Exception {
        Session ws = mock(Session.class);
        when(ws.getId()).thenReturn("s1");
        ExecutorWsEndpoint endpoint = endpointWithSession(ws);
        String executorSessionId = attachedSessionId(endpoint);
        ExecutorSession removed = new ExecutorSession(9L, 3L, 1L, ws);
        SessionRegistry registry = mock(SessionRegistry.class);
        when(registry.removeBySessionId(executorSessionId)).thenReturn(removed);
        PresenceManager presence = mock(PresenceManager.class);
        when(presence.unregisterIfCurrent(9L, 3L, executorSessionId)).thenReturn(true);
        List<LogEvent> captured = new ArrayList<>();
        withContext(registry, presence, () -> captured.addAll(captureLogs(Level.INFO, () ->
                endpoint.onClose(ws, new CloseReason(CloseReason.CloseCodes.NORMAL_CLOSURE, "bye")))));

        assertTrue(captured.stream().anyMatch(event -> event.getLevel() == Level.INFO
                && "executor disconnected executorId=9 sessionId=s1 closeCode=1000 closeReason=bye"
                        .equals(event.getMessage().getFormattedMessage())));
        assertTrue(captured.stream().noneMatch(event -> event.getLevel() == Level.WARN
                || event.getLevel() == Level.ERROR));
        verify(registry).removeBySessionId(executorSessionId);
        verify(presence).unregisterIfCurrent(9L, 3L, executorSessionId);
        verify(ws, never()).setMaxIdleTimeout(anyLong());
    }

    @Test
    void abnormalCloseLogsSingleWarnWithCloseMetadataAndNoStack() throws Exception {
        Session ws = mock(Session.class);
        when(ws.getId()).thenReturn("s1");
        ExecutorWsEndpoint endpoint = endpointWithSession(ws);
        String executorSessionId = attachedSessionId(endpoint);
        ExecutorSession removed = new ExecutorSession(9L, 3L, 1L, ws);
        SessionRegistry registry = mock(SessionRegistry.class);
        when(registry.removeBySessionId(executorSessionId)).thenReturn(removed);
        PresenceManager presence = mock(PresenceManager.class);
        when(presence.unregisterIfCurrent(9L, 3L, executorSessionId)).thenReturn(true);
        List<LogEvent> captured = new ArrayList<>();
        withContext(registry, presence, () -> captured.addAll(captureLogs(Level.INFO, () ->
                endpoint.onClose(ws, new CloseReason(CloseReason.CloseCodes.CLOSED_ABNORMALLY, "eof")))));

        List<LogEvent> warns = captured.stream().filter(event -> event.getLevel() == Level.WARN).toList();
        assertEquals(1, warns.size());
        assertEquals("executor disconnected abnormally executorId=9 sessionId=s1 closeCode=1006 closeReason=eof",
                warns.get(0).getMessage().getFormattedMessage());
        assertNull(warns.get(0).getThrown());
        verify(registry).removeBySessionId(executorSessionId);
        verify(presence).unregisterIfCurrent(9L, 3L, executorSessionId);
        verify(ws, never()).setMaxIdleTimeout(anyLong());
    }

    @Test
    void closeWithMissingReasonUsesPlaceholdersAndStillCleansUp() throws Exception {
        Session ws = mock(Session.class);
        when(ws.getId()).thenReturn("s1");
        ExecutorWsEndpoint endpoint = endpointWithSession(ws);
        String executorSessionId = attachedSessionId(endpoint);
        ExecutorSession removed = new ExecutorSession(9L, 3L, 1L, ws);
        SessionRegistry registry = mock(SessionRegistry.class);
        when(registry.removeBySessionId(executorSessionId)).thenReturn(removed);
        PresenceManager presence = mock(PresenceManager.class);
        when(presence.unregisterIfCurrent(9L, 3L, executorSessionId)).thenReturn(true);
        List<LogEvent> captured = new ArrayList<>();
        withContext(registry, presence, () -> captured.addAll(captureLogs(Level.WARN, () ->
                endpoint.onClose(ws, null))));

        assertTrue(captured.stream().anyMatch(event -> event.getLevel() == Level.WARN
                && "executor disconnected abnormally executorId=9 sessionId=s1 closeCode=-1 closeReason="
                        .equals(event.getMessage().getFormattedMessage())));
        verify(registry).removeBySessionId(executorSessionId);
        verify(presence).unregisterIfCurrent(9L, 3L, executorSessionId);
    }

    @Test
    void onErrorKeepsLegacyPrefixAndThrowableStack() {
        Session ws = mock(Session.class);
        when(ws.getId()).thenReturn("s1");
        ExecutorWsEndpoint endpoint = endpointWithSession(ws);
        List<LogEvent> events = captureLogs(Level.WARN, () ->
                endpoint.onError(ws, new EOFException("eof")));

        List<LogEvent> warns = events.stream().filter(event -> event.getLevel() == Level.WARN).toList();
        assertEquals(1, warns.size());
        String message = warns.get(0).getMessage().getFormattedMessage();
        assertTrue(message.startsWith("WS error executorId=9 sessionId=s1 errorType=java.io.EOFException at="));
        assertNotNull(warns.get(0).getThrown());
        assertTrue(warns.get(0).getThrown() instanceof EOFException);
    }

    private static ExecutorWsEndpoint endpointWithSession(Session ws) {
        ExecutorWsEndpoint endpoint = new ExecutorWsEndpoint();
        ReflectionTestUtils.setField(endpoint, "executorSession", new ExecutorSession(9L, 3L, 1L, ws));
        return endpoint;
    }

    private static String attachedSessionId(ExecutorWsEndpoint endpoint) {
        return ((ExecutorSession) ReflectionTestUtils.getField(endpoint, "executorSession")).getSessionId();
    }

    private static void withContext(SessionRegistry registry, PresenceManager presence, Runnable action) throws Exception {
        GenericApplicationContext context = new GenericApplicationContext();
        context.getBeanFactory().registerSingleton("sessionRegistry", registry);
        context.getBeanFactory().registerSingleton("presenceManager", presence);
        context.refresh();
        Field contextField = WsSpringContext.class.getDeclaredField("context");
        contextField.setAccessible(true);
        Object previous = contextField.get(null);
        new WsSpringContext().setApplicationContext(context);
        try {
            action.run();
        } finally {
            contextField.set(null, previous);
            context.close();
        }
    }

    private static List<LogEvent> captureLogs(Level level, Runnable action) {
        Logger logger = (Logger) LogManager.getLogger(ExecutorWsEndpoint.class);
        Level previous = logger.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(level);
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
            super("executor-ws-endpoint-test", null, PatternLayout.createDefaultLayout(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
        }
    }
}
