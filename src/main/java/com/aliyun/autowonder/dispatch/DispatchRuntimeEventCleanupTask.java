package com.aliyun.autowonder.dispatch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Calendar;
import java.util.Date;

/** 二次开发：按保留期清理高频 agent.message 运行事件，避免事件表无限增长。 */
@Component
public class DispatchRuntimeEventCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(DispatchRuntimeEventCleanupTask.class);

    private final DispatchRuntimeEventCleanupDao cleanupDao;
    private final int retentionDays;
    private final int batchSize;

    public DispatchRuntimeEventCleanupTask(DispatchRuntimeEventCleanupDao cleanupDao,
            @Value("${autowonder.dispatch.events.retention-days:30}") int retentionDays,
            @Value("${autowonder.dispatch.events.cleanup-batch-size:1000}") int batchSize) {
        this.cleanupDao = cleanupDao;
        this.retentionDays = retentionDays;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${autowonder.dispatch.events.cleanup-fixed-delay-ms:3600000}")
    public void cleanup() {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_MONTH, -retentionDays);
        Date cutoff = cal.getTime();
        int totalDeleted = 0;
        try {
            int deleted;
            do {
                deleted = cleanupDao.deleteExpiredMessageBatch(cutoff, batchSize);
                totalDeleted += deleted;
            } while (deleted >= batchSize);
        } catch (RuntimeException e) {
            // 单批失败不阻断调度，异常留给下一周期重试。
            log.warn("dispatch runtime event cleanup failed: {}", e.getMessage());
        }
        log.info("dispatch runtime event cleanup deleted={} cutoff={} retentionDays={}",
                totalDeleted, cutoff.getTime(), retentionDays);
    }
}
