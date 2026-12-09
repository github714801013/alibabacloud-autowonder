package com.aliyun.autowonder.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 二次开发：容器中已存在 TaskScheduler（imTaskScheduler）时，@Scheduled 会退化为单线程调度器；
 * 长时批删任务会占用唯一线程，导致企微连接维护、会话恢复等定时任务停摆。这里提供名为 taskScheduler
 * 的多线程调度器供 @Scheduled 优先选用，池大小由 spring.task.scheduling.pool.size 控制；上游同步时保留。
 */
@Configuration
public class SchedulingPoolConfiguration {

    @Bean(name = "taskScheduler")
    public ThreadPoolTaskScheduler taskScheduler(
            @Value("${spring.task.scheduling.pool.size:4}") int poolSize) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(poolSize);
        scheduler.setThreadNamePrefix("scheduled-");
        scheduler.setDaemon(true);
        return scheduler;
    }
}
