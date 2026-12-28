package com.aliyun.autowonder.dispatch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 按 dispatch 聚合进度事件后批量 upsert，降低 dispatch_runtime_event 的逐帧写入放大。
 *
 * shortcut: 缓冲在单进程内存中，进程崩溃时最多丢失一个批次窗口（50 帧/200ms）的进度事件，进度可由执行器重投或后续帧恢复；若要求零丢失需改为持久化队列.
 * shortcut: 批量写入不返回自增 id，实时活动推送的 lastSeq 暂为空，由心跳/回补推进游标，事件展示不受影响.
 */
@Component
public class DispatchProgressEventBatcher {

    private static final Logger log = LoggerFactory.getLogger(DispatchProgressEventBatcher.class);
    static final int BATCH_SIZE = 50;
    static final int MAX_BUFFERED_EVENTS_PER_DISPATCH = 500;
    static final int MAX_BUFFERED_DISPATCHES = 2_000;
    static final long FLUSH_INTERVAL_MS = 200L;

    private final DispatchRuntimeEventDao runtimeEventDao;
    private final ConcurrentMap<Long, Buffer> buffers = new ConcurrentHashMap<>();
    /** 独立调度线程：批量写入阻塞时不得拖慢共享调度器上的恢复/补偿任务。 */
    private final ScheduledExecutorService flushScheduler;
    private TransactionTemplate tx;

    public DispatchProgressEventBatcher(DispatchRuntimeEventDao runtimeEventDao) {
        this.runtimeEventDao = runtimeEventDao;
        this.flushScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "dispatch-progress-flush");
            thread.setDaemon(true);
            return thread;
        });
    }

    @PostConstruct
    void startFlushScheduler() {
        flushScheduler.scheduleWithFixedDelay(this::flushPendingSafely,
                FLUSH_INTERVAL_MS, FLUSH_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        if (transactionManager == null) {
            this.tx = null;
            return;
        }
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 加入缓冲区；达到批次阈值立即冲刷，单 dispatch 或全局缓冲溢出时同步写兜底。 */
    public void offer(DispatchDO dispatch, DispatchRuntimeEventDO event, Runnable afterCommit) {
        if (dispatch == null || event == null) {
            return;
        }
        long dispatchId = dispatch.getId();
        for (;;) {
            Buffer buffer = buffers.get(dispatchId);
            if (buffer == null) {
                if (buffers.size() >= MAX_BUFFERED_DISPATCHES) {
                    insertSingle(dispatchId, event, afterCommit);
                    return;
                }
                Buffer created = new Buffer();
                Buffer existing = buffers.putIfAbsent(dispatchId, created);
                buffer = existing == null ? created : existing;
            }

            boolean overflow;
            boolean flushNow;
            synchronized (buffer) {
                if (buffer.closed) {
                    continue;
                }
                overflow = buffer.events.size() >= MAX_BUFFERED_EVENTS_PER_DISPATCH;
                if (!overflow) {
                    buffer.events.add(event);
                    buffer.afterCommits.add(afterCommit);
                }
                flushNow = !overflow && buffer.events.size() >= BATCH_SIZE;
            }
            if (overflow) {
                insertSingle(dispatchId, event, afterCommit);
                return;
            }
            if (flushNow) {
                flush(dispatchId);
            }
            return;
        }
    }

    /** 摘除并写入该 dispatch 的缓冲；closed 防止摘除与并发 offer 之间丢事件。 */
    public void flush(long dispatchId) {
        Buffer buffer = buffers.remove(dispatchId);
        if (buffer == null) {
            return;
        }
        List<DispatchRuntimeEventDO> events;
        List<Runnable> afterCommits;
        synchronized (buffer) {
            buffer.closed = true;
            events = new ArrayList<>(buffer.events);
            afterCommits = new ArrayList<>(buffer.afterCommits);
            buffer.events.clear();
            buffer.afterCommits.clear();
        }
        if (!events.isEmpty()) {
            writeBatch(dispatchId, events, afterCommits);
        }
    }

    /** 定时冲刷所有缓冲，保证低频进度帧也能在 200ms 内落库。 */
    public void flushPending() {
        for (Long dispatchId : new ArrayList<>(buffers.keySet())) {
            flush(dispatchId);
        }
    }

    private void flushPendingSafely() {
        try {
            flushPending();
        } catch (RuntimeException failure) {
            log.warn("runtime progress scheduled flush failed", failure);
        }
    }

    /** 停机前停止调度并冲刷剩余事件；写入失败仅记录日志，依赖执行器重投或恢复。 */
    @PreDestroy
    public void shutdown() {
        flushScheduler.shutdown();
        for (Long dispatchId : new ArrayList<>(buffers.keySet())) {
            flush(dispatchId);
        }
    }

    /** 批量失败重试一次，仍失败则逐条写；只有成功写入的事件才执行提交后动作。 */
    private void writeBatch(long dispatchId, List<DispatchRuntimeEventDO> events, List<Runnable> afterCommits) {
        try {
            executeBatch(events);
        } catch (RuntimeException firstFailure) {
            log.warn("runtime progress batch insert failed, retrying once dispatchId={} size={}",
                    dispatchId, events.size(), firstFailure);
            try {
                executeBatch(events);
            } catch (RuntimeException secondFailure) {
                log.warn("runtime progress batch failed, fallback to single inserts "
                        + "dispatchId={} size={}", dispatchId, events.size(), secondFailure);
                for (int i = 0; i < events.size(); i++) {
                    DispatchRuntimeEventDO event = events.get(i);
                    if (executeSingle(event)) {
                        runSafely(afterCommits.get(i));
                    }
                }
                return;
            }
        }
        for (Runnable afterCommit : afterCommits) {
            runSafely(afterCommit);
        }
    }

    private void executeBatch(List<DispatchRuntimeEventDO> events) {
        if (tx == null) {
            runtimeEventDao.insertBatch(events);
        } else {
            tx.executeWithoutResult(status -> runtimeEventDao.insertBatch(events));
        }
    }

    private boolean executeSingle(DispatchRuntimeEventDO event) {
        try {
            insertOnce(event);
            return true;
        } catch (RuntimeException firstFailure) {
            log.warn("runtime progress single insert failed, retrying once dispatchId={} eventId={}",
                    event.getDispatchId(), event.getEventId(), firstFailure);
            try {
                insertOnce(event);
                return true;
            } catch (RuntimeException secondFailure) {
                log.error("runtime progress single insert failed twice dispatchId={} eventId={}",
                        event.getDispatchId(), event.getEventId(), secondFailure);
                return false;
            }
        }
    }

    private void insertOnce(DispatchRuntimeEventDO event) {
        if (tx == null) {
            runtimeEventDao.insert(event);
        } else {
            tx.executeWithoutResult(status -> runtimeEventDao.insert(event));
        }
    }

    private void insertSingle(long dispatchId, DispatchRuntimeEventDO event, Runnable afterCommit) {
        log.warn("runtime progress queue full, synchronous fallback dispatchId={} eventId={}",
                dispatchId, event.getEventId());
        if (executeSingle(event)) {
            runSafely(afterCommit);
        }
    }

    private void runSafely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            log.warn("runtime progress after-commit action failed", failure);
        }
    }

    /** 单 dispatch 的内存缓冲；flush 摘除后置 closed，拒绝并发 offer 继续写入旧对象。 */
    private static final class Buffer {
        private final List<DispatchRuntimeEventDO> events = new ArrayList<>();
        private final List<Runnable> afterCommits = new ArrayList<>();
        private boolean closed;
    }
}
