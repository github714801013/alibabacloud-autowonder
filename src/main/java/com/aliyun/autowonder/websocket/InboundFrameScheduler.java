package com.aliyun.autowonder.websocket;

import com.google.common.util.concurrent.ThreadFactoryBuilder;
import com.aliyun.autowonder.configuration.MdcAwareThreadPoolExecutor;
import org.springframework.scheduling.annotation.Scheduled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PreDestroy;
import javax.websocket.CloseReason;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Preserve dispatch and conversation frame order without holding the WebSocket reader or unrelated ACKs. */
@Component
public class InboundFrameScheduler {
    private static final Logger log = LoggerFactory.getLogger(InboundFrameScheduler.class);
    private static final int MAX_PENDING = 256;
    private final SessionRegistry sessions;
    private final Executor results;
    private final Executor controls;
    private final Executor heartbeatTasks;
    private final Executor conversationTasks;
    private final int capacity;
    private final int perDispatchCapacity;
    private final int conversationCapacity;
    private final int perTurnCapacity;
    private final Map<Key, ArrayDeque<Pending>> queues = new HashMap<>();
    // A heartbeat already published presence. Keep a bounded latest snapshot per
    // executor when the dedicated lane stalls. Never put business receipts here.
    private final LinkedHashMap<Key, Pending> deferred = new LinkedHashMap<>();
    private final Set<Key> runningHeartbeats = new HashSet<>();
    private int pendingCount;
    private int pendingHeartbeatCount;
    private int pendingConversationCount;

    public InboundFrameScheduler(SessionRegistry sessions) {
        this(sessions, pool("ws-result"), pool("ws-control"), pool("ws-heartbeat"),
                pool("ws-conversation"), MAX_PENDING, MAX_PENDING, MAX_PENDING, MAX_PENDING);
    }

    @Autowired
    public InboundFrameScheduler(SessionRegistry sessions,
            @Value("${autowonder.websocket.inbound.control-threads:32}") int controlThreads,
            @Value("${autowonder.websocket.inbound.result-threads:8}") int resultThreads,
            @Value("${autowonder.websocket.inbound.conversation-threads:8}") int conversationThreads,
            @Value("${autowonder.websocket.inbound.max-pending:2048}") int maxPending,
            @Value("${autowonder.websocket.inbound.max-pending-per-dispatch:64}") int maxPendingPerDispatch,
            @Value("${autowonder.websocket.inbound.max-pending-conversation:2048}") int maxPendingConversation,
            @Value("${autowonder.websocket.inbound.max-pending-per-turn:1024}") int maxPendingPerTurn) {
        this(sessions, pool("ws-result", resultThreads, maxPending),
                pool("ws-control", controlThreads, maxPending),
                pool("ws-heartbeat"),
                pool("ws-conversation", conversationThreads, maxPendingConversation),
                maxPending, maxPendingPerDispatch, maxPendingConversation, maxPendingPerTurn);
    }

    InboundFrameScheduler(SessionRegistry sessions, Executor results, Executor controls,
            Executor heartbeatTasks, int capacity) {
        this(sessions, results, controls, heartbeatTasks, controls, capacity, capacity, capacity, capacity);
    }

    InboundFrameScheduler(SessionRegistry sessions, Executor results, Executor controls,
            Executor heartbeatTasks, int capacity, int perDispatchCapacity) {
        this(sessions, results, controls, heartbeatTasks, controls, capacity, perDispatchCapacity,
                capacity, capacity);
    }

    InboundFrameScheduler(SessionRegistry sessions, Executor results, Executor controls,
            Executor heartbeatTasks, int capacity, int perDispatchCapacity,
            int conversationCapacity, int perTurnCapacity) {
        this(sessions, results, controls, heartbeatTasks, controls, capacity, perDispatchCapacity,
                conversationCapacity, perTurnCapacity);
    }

    InboundFrameScheduler(SessionRegistry sessions, Executor results, Executor controls,
            Executor heartbeatTasks, Executor conversationTasks, int capacity, int perDispatchCapacity,
            int conversationCapacity, int perTurnCapacity) {
        this.sessions = sessions;
        this.results = results;
        this.controls = controls;
        this.heartbeatTasks = heartbeatTasks;
        this.conversationTasks = conversationTasks;
        this.capacity = Math.max(1, capacity);
        this.perDispatchCapacity = Math.max(1, perDispatchCapacity);
        this.conversationCapacity = Math.max(1, conversationCapacity);
        this.perTurnCapacity = Math.max(1, perTurnCapacity);
    }

    private static ExecutorService pool(String name) {
        int threads = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors()));
        return new MdcAwareThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(MAX_PENDING), new ThreadFactoryBuilder()
                .setNameFormat("autowonder-" + name + "-%d").setDaemon(true).build());
    }

    private static ExecutorService pool(String name, int threads, int queueCapacity) {
        int actualThreads = Math.max(2, threads);
        return new MdcAwareThreadPoolExecutor(actualThreads, actualThreads, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(Math.max(1, queueCapacity)), new ThreadFactoryBuilder()
                .setNameFormat("autowonder-" + name + "-%d").setDaemon(true).build());
    }

    public boolean isCurrent(ExecutorSession session) {
        return sessions.isCurrent(session) && session.getSession().isOpen() && session.isBindingCurrent();
    }

    public void dispatch(ExecutorSession session, long dispatchId, String type, Runnable action) {
        submit(new Key(session.getTenantId(), dispatchId, false, false), session, type, action, null);
    }

    public void conversation(ExecutorSession session, long turnId, String type, Runnable action) {
        submit(new Key(session.getTenantId(), turnId, false, true), session, type, action, null);
    }

    /**
     * 同一轮次的对话帧串行执行：事件与 ACK 保持到达顺序，同时不再占住 WebSocket 读线程。
     */
    public void dispatchConversation(ExecutorSession session, long turnId, String type, Runnable action) {
        dispatchConversation(session, turnId, type, action, null);
    }

    /** abandon 在帧未执行即被丢弃时调用（会话过期、入队或执行被拒、执行异常），用于释放入口去重标记。 */
    public void dispatchConversation(ExecutorSession session, long turnId, String type, Runnable action,
            Runnable abandon) {
        submit(new Key(session.getTenantId(), turnId, false, true), session, type, action, abandon);
    }

    public void heartbeat(ExecutorSession session, Runnable action) {
        submit(new Key(session.getTenantId(), session.getExecutorId(), true, false), session, "HEARTBEAT", action, null);
    }

    private void submit(Key key, ExecutorSession session, String type, Runnable action, Runnable abandon) {
        if (!isCurrent(session)) {
            abandon(abandon);
            return;
        }
        Pending item = new Pending(session, type, action, System.nanoTime(), MDC.getCopyOfContextMap(), abandon);
        boolean start = false;
        Pending scheduleNext = null;
        String rejectReason = null;
        boolean fullHeartbeat = false;
        boolean deferredFull = false;
        List<Pending> purged = null;
        synchronized (queues) {
            if (key.heartbeat() && deferred.containsKey(key)) {
                deferred.put(key, item);
                if (pendingHeartbeatCount < capacity && !queues.containsKey(key)) {
                    deferred.remove(key);
                    ArrayDeque<Pending> queue = new ArrayDeque<>();
                    queue.addLast(item);
                    queues.put(key, queue);
                    changePendingCount(key, 1);
                    start = true;
                }
            } else {
                ArrayDeque<Pending> queue = queues.get(key);
                if (queue != null) {
                    // 容量判断前清理非当前 session 残留，避免旧会话占满单轮队列阻断新 session。
                    Pending oldHead = queue.peekFirst();
                    purged = purgeStale(key, queue);
                    if (queue.isEmpty()) {
                        queues.remove(key);
                        queue = null;
                    } else if (queue.peekFirst() != oldHead) {
                        scheduleNext = queue.peekFirst();
                    }
                }
                // Only the latest heartbeat side effects matter; liveness was already published.
                if (key.heartbeat() && queue != null
                        && (!runningHeartbeats.contains(key) || queue.size() > 1)) {
                    queue.removeLast();
                    queue.addLast(item);
                } else {
                    // 进度帧只影响展示：排队中的旧进度可丢弃，队首正在执行不能从结构中移除。
                    boolean progress = "TASK_PROGRESS".equals(type);
                    boolean droppedProgress = false;
                    if (progress && queue != null) {
                        dropQueuedProgress(key, queue);
                        // 合并后仍无空间，说明等待中的是关键帧；丢弃新进度而不是关闭整条会话。
                        if (queue.size() >= perDispatchCapacity) {
                            log.debug("inbound progress dropped executorId={} {}={} queued={}",
                                    session.getExecutorId(), keyLabel(key), key.id(), queue.size());
                            droppedProgress = true;
                        }
                    }
                    if (!droppedProgress) {
                        if (key.conversation()) {
                            // 对话帧必须保序且不可丢：超过上限时关闭会话，由执行器重投（事件唯一键幂等）。
                            if (pendingConversationCount >= conversationCapacity) {
                                rejectReason = "CONVERSATION_GLOBAL";
                            } else if (queue != null && queue.size() >= perTurnCapacity) {
                                rejectReason = "CONVERSATION_TURN";
                            } else {
                                if (queue == null) {
                                    queue = new ArrayDeque<>();
                                    queues.put(key, queue);
                                    start = true;
                                }
                                queue.addLast(item);
                                changePendingCount(key, 1);
                            }
                        } else if (key.heartbeat()) {
                            // Trace pressure must not consume admission for unrelated heartbeat side effects.
                            if (pendingHeartbeatCount >= capacity) {
                                fullHeartbeat = true;
                                deferredFull = !defer(key, item);
                            } else {
                                if (queue == null) {
                                    queue = new ArrayDeque<>();
                                    queues.put(key, queue);
                                    start = true;
                                }
                                queue.addLast(item);
                                changePendingCount(key, 1);
                            }
                        } else {
                            // Trace pressure must not consume admission for unrelated heartbeat side effects.
                            int pending = pendingCount;
                            if (pending >= capacity) {
                                if (progress) {
                                    log.debug("inbound progress dropped executorId={} dispatchId={} pending={}",
                                            session.getExecutorId(), key.id(), pending);
                                    droppedProgress = true;
                                } else {
                                    rejectReason = "GLOBAL";
                                }
                            } else if (queue != null && queue.size() >= perDispatchCapacity) {
                                // One slow dispatch must not exhaust the shared admission for every session.
                                rejectReason = "DISPATCH";
                            } else {
                                if (queue == null) {
                                    queue = new ArrayDeque<>();
                                    queues.put(key, queue);
                                    start = true;
                                }
                                queue.addLast(item);
                                changePendingCount(key, 1);
                            }
                        }
                    }
                }
            }
        }
        // 锁外执行 abandon 与调度，避免外部回调在持锁状态重入。
        if (purged != null) {
            purged.forEach(pending -> abandon(pending.abandon()));
        }
        if (scheduleNext != null) {
            schedule(key, scheduleNext);
        }
        if (fullHeartbeat) {
            overloaded(key, session, type, deferredFull ? "reserve_full" : "capacity");
        } else if (rejectReason != null) {
            abandon(abandon);
            reject(session, key, type, rejectReason);
        } else if (start) {
            schedule(key, item);
        }
    }

    /** 只读判断单轮对话队列是否已满，供入口在 claim 去重前做 stale 预检。 */
    public boolean isConversationQueueFull(long tenantId, long turnId) {
        synchronized (queues) {
            ArrayDeque<Pending> queue = queues.get(new Key(tenantId, turnId, false, true));
            return queue != null && queue.size() >= perTurnCapacity;
        }
    }

    // Called under queues. If even the reserve fills, the next periodic
    // heartbeat repairs missing work. Keep FIFO order to avoid starving a busy executor.
    private boolean defer(Key key, Pending item) {
        if (deferred.size() >= capacity && !deferred.containsKey(key)) return false;
        deferred.put(key, item);
        return true;
    }

    @Scheduled(fixedDelay = 1000)
    void retryHeartbeats() {
        Map<Key, Pending> ready = new LinkedHashMap<>();
        synchronized (queues) {
            var iterator = deferred.entrySet().iterator();
            while (iterator.hasNext() && pendingHeartbeatCount < capacity) {
                var entry = iterator.next();
                Key key = entry.getKey();
                if (queues.containsKey(key)) continue;
                var queue = new ArrayDeque<Pending>();
                queue.add(entry.getValue());
                queues.put(key, queue);
                pendingHeartbeatCount++;
                ready.put(key, entry.getValue());
                iterator.remove();
            }
        }
        ready.forEach(this::schedule);
    }

    /** 移除队列中非当前 session 的待执行条目并返回待锁外 abandon 的列表；已启动队首不可移除。 */
    private List<Pending> purgeStale(Key key, ArrayDeque<Pending> queue) {
        List<Pending> purged = null;
        Iterator<Pending> items = queue.iterator();
        boolean head = true;
        while (items.hasNext()) {
            Pending pending = items.next();
            if (head) {
                // 队首已开始执行时不能从队列移除，由 run 的 isCurrent 兜底处理。
                head = false;
                if (pending.isStarted()) {
                    continue;
                }
            }
            if (!isCurrent(pending.session())) {
                items.remove();
                changePendingCount(key, -1);
                if (purged == null) {
                    purged = new ArrayList<>();
                }
                purged.add(pending);
            }
        }
        return purged;
    }

    /** 丢弃队首之外已排队的进度帧；队首正在执行，不能从结构中移除。 */
    private void dropQueuedProgress(Key key, ArrayDeque<Pending> queue) {
        int dropped = 0;
        ArrayDeque<Pending> kept = new ArrayDeque<>();
        Iterator<Pending> items = queue.iterator();
        if (items.hasNext()) kept.addLast(items.next());
        while (items.hasNext()) {
            Pending queued = items.next();
            if ("TASK_PROGRESS".equals(queued.type())) dropped++;
            else kept.addLast(queued);
        }
        if (dropped == 0) return;
        queue.clear();
        queue.addAll(kept);
        changePendingCount(key, -dropped);
    }

    private Executor executor(Key key, String type) {
        if (key.heartbeat()) return heartbeatTasks;
        if (key.conversation()) return conversationTasks;
        return ("TASK_RESULT".equals(type) || "CONVERSATION_TURN_ACK".equals(type)) ? results : controls;
    }

    private Pending startHeartbeat(Key key) {
        synchronized (queues) {
            ArrayDeque<Pending> queue = queues.get(key);
            if (queue == null || queue.isEmpty()) return null;
            runningHeartbeats.add(key);
            return queue.getFirst();
        }
    }

    private void schedule(Key key, Pending item) {
        try {
            executor(key, item.type()).execute(() -> {
                // Read the head at execution time. An unstarted snapshot can be superseded
                // even when the queue is full and every worker waits longer than a heartbeat.
                Pending selected = key.heartbeat() ? startHeartbeat(key) : item;
                if (selected == null) return;
                MdcAwareThreadPoolExecutor.wrap(() -> run(key, selected), selected.context()).run();
            });
        } catch (RejectedExecutionException unavailable) {
            List<Pending> rejected;
            int remainingHeartbeat;
            synchronized (queues) {
                ArrayDeque<Pending> queue = queues.remove(key);
                rejected = queue == null ? List.of() : List.copyOf(queue);
                changePendingCount(key, -rejected.size());
                remainingHeartbeat = pendingHeartbeatCount;
                if (key.heartbeat() && !rejected.isEmpty() && !deferred.containsKey(key)) {
                    defer(key, rejected.get(rejected.size() - 1));
                }
            }
            // 心跳副作用是辅助任务，调度被拒时丢弃即可，不能因此关闭会话。
            if (key.heartbeat()) {
                log.warn("inbound heartbeat side effects dropped executorId={} type={} reason=EXECUTOR"
                                + " queued={} pendingHeartbeatCount={}",
                        item.session().getExecutorId(), item.type(), rejected.size(), remainingHeartbeat);
                return;
            }
            rejected.stream().map(Pending::abandon).forEach(InboundFrameScheduler::abandon);
            rejected.stream().map(Pending::session).distinct()
                    .forEach(session -> reject(session, key, item.type(), "EXECUTOR"));
        }
    }

    private void run(Key key, Pending item) {
        synchronized (queues) {
            ArrayDeque<Pending> queue = queues.get(key);
            // started 标记与队首身份校验确保旧调度任务不重复执行/扣减计数。
            if (queue == null || queue.peekFirst() != item || !item.markStarted()) {
                if (key.heartbeat()) runningHeartbeats.remove(key);
                return;
            }
        }
        long started = System.nanoTime();
        try {
            if (isCurrent(item.session())) item.action().run();
            else abandon(item.abandon());
        } catch (RuntimeException failure) {
            log.error("inbound frame handling failed executorId={} {}={} type={}",
                    item.session().getExecutorId(), keyLabel(key), key.heartbeat() ? 0 : key.id(), item.type(), failure);
            abandon(item.abandon());
        } finally {
            long finished = System.nanoTime();
            if ("TASK_RESULT".equals(item.type()) || started - item.enqueued() >= TimeUnit.SECONDS.toNanos(1)
                    || finished - started >= TimeUnit.SECONDS.toNanos(1)) {
                log.info("inbound frame finished executorId={} {}={} type={} queueMs={} processingMs={}",
                        item.session().getExecutorId(), keyLabel(key), key.heartbeat() ? 0 : key.id(), item.type(),
                        TimeUnit.NANOSECONDS.toMillis(started - item.enqueued()),
                        TimeUnit.NANOSECONDS.toMillis(finished - started));
            }
            Pending next = null;
            synchronized (queues) {
                ArrayDeque<Pending> queue = queues.get(key);
                if (key.heartbeat()) runningHeartbeats.remove(key);
                // 仅当前项仍为队首时才出队，避免清理后的旧任务破坏新队列计数。
                if (queue != null && queue.peekFirst() == item) {
                    queue.removeFirst();
                    changePendingCount(key, -1);
                    next = queue.peekFirst();
                    if (next == null) queues.remove(key);
                }
            }
            if (next != null) schedule(key, next);
        }
    }

    private void changePendingCount(Key key, int delta) {
        if (key.heartbeat()) pendingHeartbeatCount += delta;
        else if (key.conversation()) pendingConversationCount += delta;
        else pendingCount += delta;
    }

    private static String keyLabel(Key key) {
        return key.conversation() ? "turnId" : "dispatchId";
    }

    private void reject(ExecutorSession session, Key key, String type, String reason) {
        int queued;
        int conversationPending;
        synchronized (queues) {
            ArrayDeque<Pending> queue = queues.get(key);
            queued = queue == null ? 0 : queue.size();
            conversationPending = pendingConversationCount;
        }
        // No receipt: both legacy and V2 Runtime keep unacknowledged results for replay.
        // 保留原 WARN 签名与 1013 关闭语义，仅追加队列观测字段便于定位满载原因。
        log.warn("inbound frame queue full executorId={} {}={} type={} reason={}; closing session for replay"
                        + " queued={} pendingConversationCount={}",
                session.getExecutorId(), keyLabel(key), key.heartbeat() ? 0 : key.id(), type, reason,
                queued, conversationPending);
        try {
            session.getSession().close(new CloseReason(CloseReason.CloseCodes.getCloseCode(1013),
                    "inbound processing busy; retry"));
        } catch (IOException failure) {
            log.debug("inbound overload close failed executorId={}", session.getExecutorId(), failure);
        }
    }

    private void overloaded(Key key, ExecutorSession session, String type, String reason) {
        var pool = executor(key, type) instanceof ThreadPoolExecutor p ? p : null;
        int pending;
        int backlog;
        synchronized (queues) {
            pending = key.heartbeat() ? pendingHeartbeatCount : pendingCount;
            backlog = deferred.size();
        }
        int active = pool == null ? -1 : pool.getActiveCount();
        int queued = pool == null ? -1 : pool.getQueue().size();
        if (key.heartbeat()) {
            log.warn("inbound overload executorId={} dispatchId=0 type={} cause={} pending={} deferred={} "
                            + "poolActive={} poolQueued={} action={}",
                    session.getExecutorId(), type, reason, pending, backlog, active, queued,
                    "reserve_full".equals(reason) ? "next_heartbeat" : "retry_heartbeat");
            return;
        }
        reject(session, key, type, reason);
    }

    @PreDestroy
    public void shutdown() {
        if (results instanceof ExecutorService service) service.shutdown();
        if (controls instanceof ExecutorService service) service.shutdown();
        if (heartbeatTasks instanceof ExecutorService service) service.shutdown();
        if (conversationTasks instanceof ExecutorService service) service.shutdown();
    }

    private static void abandon(Runnable abandon) {
        if (abandon != null) abandon.run();
    }

    private record Key(long tenantId, long id, boolean heartbeat, boolean conversation) {}

    private record Pending(ExecutorSession session, String type, Runnable action, long enqueued,
                           Map<String, String> context, Runnable abandon, AtomicBoolean started) {
        private Pending(ExecutorSession session, String type, Runnable action, long enqueued,
                        Map<String, String> context, Runnable abandon) {
            this(session, type, action, enqueued, context, abandon, new AtomicBoolean());
        }

        boolean isStarted() {
            return started.get();
        }

        boolean markStarted() {
            return started.compareAndSet(false, true);
        }
    }
}
