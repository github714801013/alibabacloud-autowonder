package com.aliyun.autowonder.dispatch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Calendar;
import java.util.Date;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** 二次开发：按保留期清理高频 agent.message 运行事件，避免事件表无限增长。 */
@Component
public class DispatchRuntimeEventCleanupTask implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(DispatchRuntimeEventCleanupTask.class);

    private final DispatchRuntimeEventCleanupDao cleanupDao;
    private final int retentionDays;
    private final int batchSize;
    private final Executor executor;
    /** 二次开发：清理循环可能连续数小时，独立线程执行，避免占用 Spring 默认调度单线程导致企业微信连接维护等定时任务停摆；上游同步时保留。 */
    private final AtomicBoolean running = new AtomicBoolean();

    @Autowired
    public DispatchRuntimeEventCleanupTask(DispatchRuntimeEventCleanupDao cleanupDao,
            @Value("${autowonder.dispatch.events.retention-days:30}") int retentionDays,
            @Value("${autowonder.dispatch.events.cleanup-batch-size:1000}") int batchSize) {
        this(cleanupDao, retentionDays, batchSize, defaultExecutor());
    }

    /** 测试注入同步执行器，避免异步断言。 */
    DispatchRuntimeEventCleanupTask(DispatchRuntimeEventCleanupDao cleanupDao,
            int retentionDays, int batchSize, Executor executor) {
        this.cleanupDao = cleanupDao;
        this.retentionDays = retentionDays;
        this.batchSize = batchSize;
        this.executor = executor;
    }

    /** 清理专用单线程执行器；daemon 线程不阻止应用退出。 */
    private static ExecutorService defaultExecutor() {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "dispatch-event-cleanup");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * 调度线程只负责触发：以当前时间减去保留天数作为 cutoff，在独立线程逐批物理删除
     * agent.message，直到单批删除数不足批大小；上一轮未结束时跳过本轮。单批异常记录后
     * 结束本轮，等待下一周期重试。
     */
    @Scheduled(fixedDelayString = "${autowonder.dispatch.events.cleanup-fixed-delay-ms:3600000}")
    public void cleanup() {
        if (!running.compareAndSet(false, true)) {
            log.info("dispatch runtime event cleanup still running, skip this round");
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    cleanupExpired();
                } finally {
                    running.set(false);
                }
            });
        } catch (RuntimeException e) {
            // 提交失败（如关闭阶段执行器已停止）时复位标志，避免后续轮次被永久跳过。
            running.set(false);
            log.warn("dispatch runtime event cleanup submit failed", e);
        }
    }

    /** 逐批删除过期 agent.message，直到单批删除数不足批大小；异常记录后结束本轮。 */
    private void cleanupExpired() {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_MONTH, -retentionDays);
        Date cutoff = cal.getTime();
        int totalDeleted = 0;
        try {
            int deleted;
            do {
                deleted = cleanupDao.deleteExpiredMessageBatch(cutoff, batchSize);
                totalDeleted += deleted;
            } while (batchSize > 0 && deleted >= batchSize);
        } catch (RuntimeException e) {
            // 单批失败不阻断调度，异常留给下一周期重试。
            log.warn("dispatch runtime event cleanup failed", e);
        }
        log.info("dispatch runtime event cleanup deleted={} cutoff={} retentionDays={}",
                totalDeleted, cutoff.getTime(), retentionDays);
    }

    /** 应用关闭时停止清理线程。 */
    @Override
    public void destroy() {
        if (executor instanceof ExecutorService executorService) {
            executorService.shutdown();
        }
    }
}
