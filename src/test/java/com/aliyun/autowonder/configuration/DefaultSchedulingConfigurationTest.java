package com.aliyun.autowonder.configuration;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

class DefaultSchedulingConfigurationTest {
    @Test
    void runningTaskCanStillAcquireConnectionWhileSchedulerDrains() throws Exception {
        var context = new AnnotationConfigApplicationContext(
                Fixture.class, DefaultSchedulingConfiguration.class);
        var pool = context.getBean(HikariDataSource.class);
        var task = context.getBean(Reader.class);
        var scheduler = context.getBean("taskScheduler", ThreadPoolTaskScheduler.class)
                .getScheduledThreadPoolExecutor();
        try {
            assertEquals(1, scheduler.getCorePoolSize());
            assertTrue(task.started.await(5, SECONDS));
            var closing = CompletableFuture.runAsync(context::close);
            long deadline = System.nanoTime() + SECONDS.toNanos(3);
            while (!scheduler.isShutdown() && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertTrue(scheduler.isShutdown());
            assertFalse(pool.isClosed());
            task.proceed.countDown();
            assertTrue(task.read.get(5, SECONDS));
            closing.get(5, SECONDS);
            assertTrue(pool.isClosed());
            assertTrue(scheduler.isTerminated());
        } finally {
            task.proceed.countDown();
            context.close();
        }
    }

    @Test
    void configuredPoolSizeIsApplied() {
        var context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("test", Map.of("spring.task.scheduling.pool.size", "4")));
        context.register(Fixture.class, DefaultSchedulingConfiguration.class);
        context.refresh();
        try {
            var scheduler = context.getBean("taskScheduler", ThreadPoolTaskScheduler.class);
            assertEquals(4, scheduler.getScheduledThreadPoolExecutor().getCorePoolSize());
        } finally {
            context.close();
        }
    }

    @Configuration
    @EnableScheduling
    static class Fixture {
        @Bean HikariDataSource dataSource() {
            var pool = new HikariDataSource();
            pool.setJdbcUrl("jdbc:h2:mem:schedulerClose");
            return pool;
        }

        @Bean ThreadPoolTaskScheduler dedicatedScheduler() {
            return new ThreadPoolTaskScheduler();
        }

        @Bean Reader reader(HikariDataSource pool) {
            return new Reader(pool);
        }
    }

    static class Reader {
        private final HikariDataSource pool;
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch proceed = new CountDownLatch(1);
        final CompletableFuture<Boolean> read = new CompletableFuture<>();

        Reader(HikariDataSource pool) {
            this.pool = pool;
        }

        @Scheduled(fixedDelay = 1000)
        public void readAfterShutdownStarts() {
            started.countDown();
            try {
                if (!proceed.await(8, SECONDS)) throw new IllegalStateException("close did not start");
                try (var connection = pool.getConnection()) {
                    read.complete(connection.isValid(1));
                }
            } catch (Exception ex) {
                read.completeExceptionally(ex);
            }
        }
    }
}
