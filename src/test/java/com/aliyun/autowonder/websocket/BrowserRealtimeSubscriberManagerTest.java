package com.aliyun.autowonder.websocket;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.aliyun.autowonder.auth.directory.DirectoryLifecycleService;
import com.aliyun.autowonder.auth.session.SessionService;
import com.aliyun.autowonder.email.EmailVerificationPolicyService;
import com.aliyun.autowonder.user.UserDO;
import com.aliyun.autowonder.user.UserDao;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import javax.websocket.CloseReason;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.websocket.RemoteEndpoint;
import javax.websocket.SendHandler;
import javax.websocket.SendResult;
import javax.websocket.Session;

class BrowserRealtimeSubscriberManagerTest {

    private BrowserRealtimeSubscriberManager manager;

    @BeforeEach
    void setUp() {
        clearStaticMaps();
        manager = transportManager(5_000L);
    }

    @AfterEach
    void tearDown() {
        manager.shutdown();
        clearStaticMaps();
    }

    @SuppressWarnings("unchecked")
    private void clearStaticMaps() {
        try {
            for (String name :
                    new String[] {"SESSION_PRINCIPALS", "SESSION_CHANNELS", "CHANNEL_SESSIONS"}) {
                Field f = BrowserRealtimeSubscriberManager.class.getDeclaredField(name);
                f.setAccessible(true);
                ((ConcurrentHashMap<?, ?>) f.get(null)).clear();
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void recordsAndRetrievesPrincipal() {
        Session session = mock(Session.class);
        when(session.getId()).thenReturn("s1");
        manager.recordPrincipal(session, 100L, 42L);

        BrowserRealtimeSubscriberManager.PrincipalInfo info = manager.getPrincipal(session);
        assertNotNull(info);
        assertEquals(100L, info.getTenantId());
        assertEquals(42L, info.getUserId());
    }

    @Test
    void addAndRetrieveSubscription() {
        Session session = mock(Session.class);
        when(session.getId()).thenReturn("s1");
        when(session.isOpen()).thenReturn(true);

        manager.addSubscription(session, "conversation:10");

        Set<Session> subscribers = manager.getChannelSubscribers("conversation:10");
        assertEquals(1, subscribers.size());
        assertTrue(subscribers.contains(session));
    }

    @Test
    void removeSubscription() {
        Session session = mock(Session.class);
        when(session.getId()).thenReturn("s1");
        manager.addSubscription(session, "conversation:10");
        manager.removeSubscription(session, "conversation:10");

        Set<Session> subscribers = manager.getChannelSubscribers("conversation:10");
        assertTrue(subscribers.isEmpty());
    }

    @Test
    void removeSessionCleansAllSubscriptions() {
        Session session = mock(Session.class);
        when(session.getId()).thenReturn("s1");
        manager.addSubscription(session, "conversation:10");
        manager.addSubscription(session, "conversation:20");

        manager.removeSession(session);

        assertTrue(manager.getChannelSubscribers("conversation:10").isEmpty());
        assertTrue(manager.getChannelSubscribers("conversation:20").isEmpty());
        assertNull(manager.getPrincipal(session));
    }

    @Test
    void multipleSubscribersToSameChannel() {
        Session s1 = mock(Session.class);
        when(s1.getId()).thenReturn("s1");
        when(s1.isOpen()).thenReturn(true);
        Session s2 = mock(Session.class);
        when(s2.getId()).thenReturn("s2");
        when(s2.isOpen()).thenReturn(true);

        manager.addSubscription(s1, "conversation:10");
        manager.addSubscription(s2, "conversation:10");

        Set<Session> subscribers = manager.getChannelSubscribers("conversation:10");
        assertEquals(2, subscribers.size());
    }

    @Test
    void emptyChannelReturnsEmptySet() {
        Set<Session> subscribers = manager.getChannelSubscribers("conversation:999");
        assertTrue(subscribers.isEmpty());
    }

    @Test
    void slowSubscriberDoesNotHoldOtherSessionsAndSendsInOrder() throws Exception {
        List<String> slowFrames = new ArrayList<>();
        List<SendHandler> completions = new ArrayList<>();
        Session slow = subscriber("slow", slowFrames, completions);
        List<String> fastFrames = new ArrayList<>();
        List<SendHandler> fastCompletions = new ArrayList<>();
        Session fast = subscriber("fast", fastFrames, fastCompletions);

        manager.deliverToChannel("conversation:10", "first");
        manager.deliverToChannel("conversation:10", "second");
        assertEquals(List.of("first"), slowFrames);
        assertEquals(List.of("first"), fastFrames);
        fastCompletions.get(0).onResult(new SendResult());
        assertEquals(List.of("first", "second"), fastFrames);
        assertEquals(List.of("first"), slowFrames);
        completions.get(0).onResult(new SendResult());
        assertEquals(List.of("first", "second"), slowFrames);
        verify(slow, never()).getBasicRemote();
        verify(fast, never()).getBasicRemote();
    }

    @Test
    void queueFrameLimitDisconnectsOnlyTheSlowSubscriber() {
        Session slow = subscriber("slow", new ArrayList<>(), new ArrayList<>());
        Session healthy = subscriber("healthy", new ArrayList<>(), new ArrayList<>());
        manager.removeSubscription(healthy, "conversation:10");
        manager.addSubscription(healthy, "conversation:20");
        manager.recordPrincipal(slow, 100L, 42L);
        for (int i = 0; i < 65; i++) {
            manager.deliverToChannel("conversation:10", "frame-" + i);
        }
        assertFalse(manager.getChannelSubscribers("conversation:10").contains(slow));
        assertNull(manager.getPrincipal(slow));
        assertTrue(manager.getChannelSubscribers("conversation:20").contains(healthy));
    }

    @Test
    void queueByteLimitCountsUtf8AndDisconnectsBeforeTheFrameLimit() {
        Session slow = subscriber("slow", new ArrayList<>(), new ArrayList<>());
        for (int i = 0; i < 3; i++) {
            manager.deliverToChannel("conversation:10", "界".repeat(90_000));
        }
        assertFalse(manager.getChannelSubscribers("conversation:10").contains(slow));
    }

    @Test
    void failedOrTimedOutSendRemovesTheSessionAndDiscardsPendingFrames() {
        for (Exception failure :
                List.of(new IOException("disconnected"), new SocketTimeoutException("slow"))) {
            List<String> frames = new ArrayList<>();
            List<SendHandler> completions = new ArrayList<>();
            Session session = subscriber(failure.getClass().getSimpleName(), frames, completions);
            manager.deliverToChannel("conversation:10", "first");
            manager.deliverToChannel("conversation:10", "pending");
            completions.get(0).onResult(new SendResult(failure));
            assertFalse(manager.getChannelSubscribers("conversation:10").contains(session));
            assertEquals(List.of("first"), frames);
        }
    }

    @Test
    void removedSessionCannotRestartSendingFromAnOldCompletion() {
        List<String> frames = new ArrayList<>();
        List<SendHandler> completions = new ArrayList<>();
        Session session = subscriber("removed", frames, completions);
        manager.deliverToChannel("conversation:10", "first");
        manager.deliverToChannel("conversation:10", "pending");
        manager.removeSession(session);
        completions.get(0).onResult(new SendResult());
        manager.deliverToSession(session, "late");
        assertEquals(List.of("first"), frames);
    }

    @Test
    void independentWatchdogReleasesSessionWhenTransportNeverCallsBack() throws Exception {
        manager.shutdown();
        manager = transportManager(30L);
        Session session = subscriber("timeout", new ArrayList<>(), new ArrayList<>());
        manager.recordPrincipal(session, 100L, 42L);
        manager.deliverToChannel("conversation:10", "first");
        verify(session, timeout(1000)).setMaxIdleTimeout(1L);
        assertFalse(manager.getChannelSubscribers("conversation:10").contains(session));
        assertNull(manager.getPrincipal(session));
    }

    @Test
    void directAndSubscribedFramesShareTheSameOrderedMailbox() {
        List<String> frames = new ArrayList<>();
        List<SendHandler> completions = new ArrayList<>();
        Session session = subscriber("shared", frames, completions);
        manager.removeSubscription(session, "conversation:10");
        manager.deliverToSession(session, "direct");
        manager.addSubscription(session, "conversation:10");
        manager.deliverToChannel("conversation:10", "subscribed");
        assertEquals(List.of("direct"), frames);
        completions.get(0).onResult(new SendResult());
        assertEquals(List.of("direct", "subscribed"), frames);
    }

    @Test
    void queueOverflowWarningKeepsLegacySignatureAndAddsQueueFields() throws Exception {
        Session slow = subscriber("7c48", new ArrayList<>(), new ArrayList<>());
        Session healthy = subscriber("healthy", new ArrayList<>(), new ArrayList<>());
        manager.removeSubscription(healthy, "conversation:10");
        manager.addSubscription(healthy, "conversation:20");
        manager.recordPrincipal(slow, 100L, 42L);
        String payload = "x".repeat(1000);
        List<LogEvent> events = captureWarn(() -> {
            for (int i = 0; i < 65; i++) {
                manager.deliverToChannel("conversation:10", payload);
            }
        });

        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.WARN
                && event.getMessage().getFormattedMessage().contains(
                        "browser realtime disconnected sessionId=7c48 reason=send queue full "
                                + "queuedFrames=64 queuedBytes=64000 frameBytes=1000 channel=conversation:10")));
        assertFalse(manager.getChannelSubscribers("conversation:10").contains(slow));
        assertNull(manager.getPrincipal(slow));
        verify(slow, timeout(2000)).setMaxIdleTimeout(1L);
        verify(slow, timeout(2000)).close(argThat(reason ->
                reason.getCloseCode().getCode() == 1013 && "send queue full".equals(reason.getReasonPhrase())));
        assertTrue(manager.getChannelSubscribers("conversation:20").contains(healthy));
        verify(healthy, never()).setMaxIdleTimeout(anyLong());
        verify(healthy, never()).close(any(CloseReason.class));
    }

    @Test
    void oversizedSingleFrameWarningRecordsZeroQueuedAndSentinelFrameBytes() throws Exception {
        Session slow = subscriber("7c48", new ArrayList<>(), new ArrayList<>());
        String payload = "a".repeat(512 * 1024 + 1);
        List<LogEvent> events = captureWarn(() -> manager.deliverToChannel("conversation:10", payload));

        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.WARN
                && event.getMessage().getFormattedMessage().contains(
                        "browser realtime disconnected sessionId=7c48 reason=send queue full "
                                + "queuedFrames=0 queuedBytes=0 frameBytes=524289 channel=conversation:10")));
        assertFalse(manager.getChannelSubscribers("conversation:10").contains(slow));
        verify(slow, timeout(2000)).setMaxIdleTimeout(1L);
        verify(slow, timeout(2000)).close(argThat(reason ->
                reason.getCloseCode().getCode() == 1013 && "TRY_AGAIN_LATER".equals(reason.getCloseCode().toString())));
    }

    private static List<LogEvent> captureWarn(Runnable action) {
        Logger logger = (Logger) LogManager.getLogger(BrowserRealtimeSubscriberManager.class);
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
            super("browser-realtime-manager-test", null, PatternLayout.createDefaultLayout(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void legacyBroadcastUsesTheSameAsyncMailboxAndKeepsWorkspaceIsolation() throws Exception {
        List<String> frames = new ArrayList<>();
        List<SendHandler> completions = new ArrayList<>();
        Session session = subscriber("broadcast", frames, completions);
        Field workspaceField = BrowserRealtimeEndpoint.class.getDeclaredField("SESSION_WORKSPACES");
        workspaceField.setAccessible(true);
        Map<Session, Long> workspaces = (Map<Session, Long>) workspaceField.get(null);
        Field contextField = WsSpringContext.class.getDeclaredField("context");
        contextField.setAccessible(true);
        Object previousContext = contextField.get(null);
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.getBeanFactory().registerSingleton("browserSubscriberManager", manager);
            context.refresh();
            new WsSpringContext().setApplicationContext(context);
            workspaces.put(session, 100L);
            manager.deliverToChannel("conversation:10", "subscribed");
            BrowserRealtimeEndpoint.broadcast(200L, "other-workspace");
            BrowserRealtimeEndpoint.broadcast(100L, "broadcast");
            assertEquals(List.of("subscribed"), frames);
            completions.get(0).onResult(new SendResult());
            assertEquals(List.of("subscribed", "broadcast"), frames);
            verify(session, never()).getBasicRemote();
        } finally {
            workspaces.remove(session);
            contextField.set(null, previousContext);
        }
    }

    private BrowserRealtimeSubscriberManager transportManager(long timeout) {
        var result = new BrowserRealtimeSubscriberManager(timeout);
        var users = mock(UserDao.class);
        var user = new UserDO();
        user.setId(42L);
        user.setStatus(0);
        user.setIsDeleted(0);
        when(users.findById(42L)).thenReturn(user);
        ReflectionTestUtils.setField(result, "users", users);
        ReflectionTestUtils.setField(
                result, "emailPolicy", mock(EmailVerificationPolicyService.class));
        ReflectionTestUtils.setField(result, "lifecycle", mock(DirectoryLifecycleService.class));
        ReflectionTestUtils.setField(result, "sessions", mock(SessionService.class));
        return result;
    }

    private Session subscriber(String id, List<String> frames, List<SendHandler> completions) {
        Session session = mock(Session.class);
        RemoteEndpoint.Async remote = mock(RemoteEndpoint.Async.class);
        RemoteEndpoint.Basic basic = mock(RemoteEndpoint.Basic.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        when(session.getUserProperties()).thenReturn(new ConcurrentHashMap<>());
        when(session.getAsyncRemote()).thenReturn(remote);
        when(session.getBasicRemote()).thenReturn(basic);
        try {
            doAnswer(
                            invocation -> {
                                frames.add(invocation.getArgument(0));
                                return null;
                            })
                    .when(basic)
                    .sendText(anyString());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        doAnswer(
                        invocation -> {
                            frames.add(invocation.getArgument(0));
                            completions.add(invocation.getArgument(1));
                            return null;
                        })
                .when(remote)
                .sendText(anyString(), any(SendHandler.class));
        manager.recordPrincipal(session, 100L, 42L);
        manager.addSubscription(session, "conversation:10");
        return session;
    }
}
