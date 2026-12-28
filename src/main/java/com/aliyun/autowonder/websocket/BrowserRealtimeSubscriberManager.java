package com.aliyun.autowonder.websocket;

import com.aliyun.autowonder.auth.directory.DirectoryLifecycleService;
import com.aliyun.autowonder.auth.session.AuthMethod;
import com.aliyun.autowonder.auth.session.SessionService;
import com.aliyun.autowonder.email.EmailVerificationPolicyService;
import com.aliyun.autowonder.user.UserAccountStates;
import com.aliyun.autowonder.user.UserDao;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Date;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.annotation.PreDestroy;
import javax.websocket.CloseReason;
import javax.websocket.Session;

@Component
public class BrowserRealtimeSubscriberManager {

    private static final Logger log =
            LoggerFactory.getLogger(BrowserRealtimeSubscriberManager.class);

    private static final ConcurrentHashMap<Session, PrincipalInfo> SESSION_PRINCIPALS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Session, Set<String>> SESSION_CHANNELS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Set<Session>> CHANNEL_SESSIONS =
            new ConcurrentHashMap<>();
    private static final int MAX_QUEUED_FRAMES = 64;
    private static final int MAX_QUEUED_BYTES = 512 * 1024;
    private static final String CLOSED_SEND_KEY =
            BrowserRealtimeSubscriberManager.class.getName() + ".closed";

    private final ConcurrentHashMap<Session, Sender> senders = new ConcurrentHashMap<>();
    private final ScheduledThreadPoolExecutor deadlines =
            new ScheduledThreadPoolExecutor(
                    1,
                    task -> {
                        Thread thread = new Thread(task, "browser-send-deadline");
                        thread.setDaemon(true);
                        return thread;
                    });
    // Closing a socket may itself wait on the transport; it must not run on the Redis subscriber.
    private final ThreadPoolExecutor closers =
            new ThreadPoolExecutor(
                    1,
                    2,
                    30,
                    TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(64),
                    task -> {
                        Thread thread = new Thread(task, "browser-send-close");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new ThreadPoolExecutor.DiscardPolicy());
    private final long sendTimeoutMs;

    @Autowired private UserDao users;
    @Autowired private EmailVerificationPolicyService emailPolicy;
    @Autowired private DirectoryLifecycleService lifecycle;
    @Autowired private SessionService sessions;

    public BrowserRealtimeSubscriberManager() {
        this(5_000L);
    }

    @Autowired
    public BrowserRealtimeSubscriberManager(
            @Value("${autowonder.browser-realtime.send-timeout-ms:5000}") long sendTimeoutMs) {
        if (sendTimeoutMs <= 0)
            throw new IllegalArgumentException("browser send timeout must be positive");
        this.sendTimeoutMs = sendTimeoutMs;
        deadlines.setRemoveOnCancelPolicy(true);
    }

    public void recordPrincipal(Session session, long tenantId, long userId) {
        recordPrincipal(session, new PrincipalInfo(tenantId, userId));
    }

    public void recordPrincipal(Session session, PrincipalInfo principal) {
        SESSION_PRINCIPALS.put(session, principal);
    }

    /** Shared by handshake, subscription and every actual send, including queued frames. */
    String accessFailure(PrincipalInfo principal) {
        if (principal == null || principal.getUserId() <= 0) {
            return "unknown user";
        }
        var user = users.findById(principal.getUserId());
        if (user == null) {
            return "unknown user";
        }
        if (!UserAccountStates.isActive(user)) {
            return "account disabled";
        }
        if (principal.getJti() != null && sessions.isBlacklisted(principal.getJti())
                || sessions.isFederatedSessionRevoked(principal.getSessionId())) {
            return "session revoked";
        }
        if (lifecycle.isSuspended(principal.getUserId())
                || lifecycle.revoked(principal.getUserId(), principal.getSessionIssuedAt())) {
            return "account disabled";
        }
        if (!principal.getAuthMethod().isEnterprise() && emailPolicy.requiresVerification(user)) {
            return "email verification required";
        }
        return null;
    }

    public PrincipalInfo getPrincipal(Session session) {
        return SESSION_PRINCIPALS.get(session);
    }

    public boolean addSubscription(Session session, String channel) {
        SESSION_CHANNELS.computeIfAbsent(session, k -> ConcurrentHashMap.newKeySet()).add(channel);
        CHANNEL_SESSIONS.computeIfAbsent(channel, k -> ConcurrentHashMap.newKeySet()).add(session);
        log.debug("subscription added sessionId={} channel={}", session.getId(), channel);
        return true;
    }

    public void removeSubscription(Session session, String channel) {
        Set<String> channels = SESSION_CHANNELS.get(session);
        if (channels != null) {
            channels.remove(channel);
        }
        Set<Session> sessions = CHANNEL_SESSIONS.get(channel);
        if (sessions != null) {
            sessions.remove(session);
            if (sessions.isEmpty()) {
                CHANNEL_SESSIONS.remove(channel);
            }
        }
    }

    public Set<Session> getChannelSubscribers(String channel) {
        Set<Session> sessions = CHANNEL_SESSIONS.get(channel);
        if (sessions == null) {
            return Collections.emptySet();
        }
        return Collections.unmodifiableSet(sessions);
    }

    public void removeSession(Session session) {
        if (session.getUserProperties() != null)
            session.getUserProperties().put(CLOSED_SEND_KEY, Boolean.TRUE);
        Sender sender = senders.remove(session);
        if (sender != null) sender.stop();
        SESSION_PRINCIPALS.remove(session);
        Set<String> channels = SESSION_CHANNELS.remove(session);
        if (channels != null) {
            for (String channel : channels) {
                Set<Session> sessions = CHANNEL_SESSIONS.get(channel);
                if (sessions != null) {
                    sessions.remove(session);
                    if (sessions.isEmpty()) {
                        CHANNEL_SESSIONS.remove(channel);
                    }
                }
            }
        }
    }

    public void deliverToChannel(String channel, String frameJson) {
        Set<Session> subscribers = CHANNEL_SESSIONS.get(channel);
        if (subscribers == null || subscribers.isEmpty()) {
            return;
        }
        for (Session session : subscribers) {
            deliverToSession(session, frameJson, channel);
        }
    }

    /** All browser sends, including legacy broadcasts, share one ordered async mailbox. */
    public void deliverToSession(Session session, String frameJson) {
        deliverToSession(session, frameJson, null);
    }

    /** 重载 channel 仅用于断连日志观测，不改变消息路由与队列行为。 */
    private void deliverToSession(Session session, String frameJson, String channel) {
        if (session.getUserProperties() != null
                && Boolean.TRUE.equals(session.getUserProperties().get(CLOSED_SEND_KEY))) return;
        if (!session.isOpen()) {
            removeSession(session);
            return;
        }
        Sender sender = senders.computeIfAbsent(session, Sender::new);
        sender.enqueue(new Frame(frameJson, channel));
    }

    @PreDestroy
    public void shutdown() {
        for (Session session : senders.keySet()) removeSession(session);
        deadlines.shutdownNow();
        closers.shutdownNow();
    }

    private final class Sender {
        private final Session session;
        private final ArrayDeque<Frame> queue = new ArrayDeque<>();
        private int queuedBytes;
        private boolean closed;

        private Sender(Session session) {
            this.session = session;
        }

        void enqueue(Frame frame) {
            boolean start;
            boolean overflow;
            synchronized (this) {
                if (closed) return;
                overflow =
                        queue.size() >= MAX_QUEUED_FRAMES
                                || frame.bytes > MAX_QUEUED_BYTES - queuedBytes;
                start = queue.isEmpty();
                if (!overflow) {
                    queue.addLast(frame);
                    queuedBytes += frame.bytes;
                }
            }
            if (overflow) fail("send queue full", frame);
            else if (start) send(frame);
        }

        private void send(Frame frame) {
            try {
                String failure = accessFailure(getPrincipal(session));
                if (failure != null) {
                    fail(failure, CloseReason.CloseCodes.VIOLATED_POLICY);
                    return;
                }
                synchronized (this) {
                    if (closed || queue.peekFirst() != frame) return;
                    frame.deadline =
                            deadlines.schedule(
                                    () -> timedOut(frame), sendTimeoutMs, TimeUnit.MILLISECONDS);
                }
                session.getAsyncRemote().setSendTimeout(sendTimeoutMs);
                session.getAsyncRemote()
                        .sendText(
                                frame.text,
                                result -> {
                                    if (!result.isOK()) {
                                        fail("async send failed", frame);
                                        return;
                                    }
                                    Frame next;
                                    synchronized (this) {
                                        if (closed || queue.peekFirst() != frame) return;
                                        frame.cancelDeadline();
                                        queue.removeFirst();
                                        queuedBytes -= frame.bytes;
                                        next = queue.peekFirst();
                                    }
                                    if (next != null) send(next);
                                });
            } catch (RuntimeException e) {
                fail("async send rejected", frame);
            }
        }

        private void timedOut(Frame frame) {
            synchronized (this) {
                if (closed || queue.peekFirst() != frame) return;
                fail("async send timed out", frame);
            }
        }

        private void fail(String reason) {
            fail(reason, CloseReason.CloseCodes.TRY_AGAIN_LATER, null);
        }

        private void fail(String reason, CloseReason.CloseCode closeCode) {
            fail(reason, closeCode, null);
        }

        private void fail(String reason, Frame frame) {
            fail(reason, CloseReason.CloseCodes.TRY_AGAIN_LATER, frame);
        }

        private void fail(String reason, CloseReason.CloseCode closeCode, Frame frame) {
            int queuedFrames;
            int queuedBytes;
            // stop 会清空队列与字节计数，需在清理前快照用于 WARN 观测字段。
            synchronized (this) {
                if (closed) return;
                queuedFrames = queue.size();
                queuedBytes = this.queuedBytes;
                stop();
            }
            removeSession(session);
            if (frame != null) {
                log.warn("browser realtime disconnected sessionId={} reason={} queuedFrames={} queuedBytes={} "
                                + "frameBytes={} channel={}",
                        session.getId(), reason, queuedFrames, queuedBytes, frame.bytes, frame.channel);
            } else {
                log.warn(
                        "browser realtime disconnected sessionId={} reason={}",
                        session.getId(),
                        reason);
            }
            // Idle timeout is a bounded fallback if the close executor is saturated.
            try {
                session.setMaxIdleTimeout(1L);
            } catch (RuntimeException ignored) {
            }
            closers.execute(
                    () -> {
                        try {
                            session.close(new CloseReason(closeCode, reason));
                        } catch (Exception ignored) {
                        }
                    });
        }

        synchronized void stop() {
            closed = true;
            for (Frame frame : queue) frame.cancelDeadline();
            queue.clear();
            queuedBytes = 0;
        }
    }

    private static final class Frame {
        private final String text;
        private final int bytes;
        private final String channel;
        private ScheduledFuture<?> deadline;

        private Frame(String text, String channel) {
            this.text = text;
            this.channel = channel;
            // 超长文本仅记录超过上限的哨兵值，避免为观测再分配一份大字节数组。
            this.bytes =
                    text.length() > MAX_QUEUED_BYTES
                            ? MAX_QUEUED_BYTES + 1
                            : text.getBytes(StandardCharsets.UTF_8).length;
        }

        private void cancelDeadline() {
            if (deadline != null) deadline.cancel(false);
        }
    }

    public static class PrincipalInfo {
        private final long tenantId;
        private final long userId;
        private final AuthMethod authMethod;
        private final Date sessionIssuedAt;
        private final String sessionId;
        private final String jti;

        public PrincipalInfo(long tenantId, long userId) {
            this(tenantId, userId, AuthMethod.PASSWORD, null, null, null);
        }

        public PrincipalInfo(
                long tenantId,
                long userId,
                AuthMethod authMethod,
                Date sessionIssuedAt,
                String sessionId,
                String jti) {
            this.tenantId = tenantId;
            this.userId = userId;
            this.authMethod = authMethod == null ? AuthMethod.PASSWORD : authMethod;
            this.sessionIssuedAt =
                    sessionIssuedAt == null ? null : new Date(sessionIssuedAt.getTime());
            this.sessionId = sessionId;
            this.jti = jti;
        }

        public AuthMethod getAuthMethod() {
            return authMethod;
        }

        public Date getSessionIssuedAt() {
            return sessionIssuedAt == null ? null : new Date(sessionIssuedAt.getTime());
        }

        public String getSessionId() {
            return sessionId;
        }

        public String getJti() {
            return jti;
        }

        public long getTenantId() {
            return tenantId;
        }

        public long getUserId() {
            return userId;
        }
    }
}
