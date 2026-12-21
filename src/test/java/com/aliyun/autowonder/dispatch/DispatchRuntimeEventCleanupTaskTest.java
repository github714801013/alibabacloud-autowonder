package com.aliyun.autowonder.dispatch;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.yaml.snakeyaml.Yaml;

import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 纯 Mockito 单测：不启动 Spring Context，验证批删循环、保留期/批大小参数与异常边界。 */
class DispatchRuntimeEventCleanupTaskTest {

    @Test
    void deletesInBatchesUntilReturnedCountIsBelowBatchSize() {
        DispatchRuntimeEventCleanupDao dao = mock(DispatchRuntimeEventCleanupDao.class);
        when(dao.deleteExpiredMessageBatch(any(Date.class), eq(1000))).thenReturn(1000, 1000, 300);
        long now = System.currentTimeMillis();

        new DispatchRuntimeEventCleanupTask(dao, 30, 1000, Runnable::run).cleanup();

        ArgumentCaptor<Date> cutoff = ArgumentCaptor.forClass(Date.class);
        ArgumentCaptor<Integer> limit = ArgumentCaptor.forClass(Integer.class);
        verify(dao, times(3)).deleteExpiredMessageBatch(cutoff.capture(), limit.capture());
        assertEquals(List.of(1000, 1000, 1000), limit.getAllValues());
        for (Date value : cutoff.getAllValues()) {
            assertCutoffApproximatelyDaysAgo(value, 30, now);
        }
    }

    @Test
    void defaultRetentionAndBatchSizeDriveCutoffAndLimit() {
        DispatchRuntimeEventCleanupDao dao = mock(DispatchRuntimeEventCleanupDao.class);
        when(dao.deleteExpiredMessageBatch(any(Date.class), eq(1000))).thenReturn(0);
        long now = System.currentTimeMillis();

        new DispatchRuntimeEventCleanupTask(dao, 30, 1000, Runnable::run).cleanup();

        ArgumentCaptor<Date> cutoff = ArgumentCaptor.forClass(Date.class);
        ArgumentCaptor<Integer> limit = ArgumentCaptor.forClass(Integer.class);
        verify(dao).deleteExpiredMessageBatch(cutoff.capture(), limit.capture());
        assertEquals(1000, limit.getValue());
        assertCutoffApproximatelyDaysAgo(cutoff.getValue(), 30, now);
    }

    @Test
    void configuredRetentionAndBatchSizeOverrideDefaults() {
        DispatchRuntimeEventCleanupDao dao = mock(DispatchRuntimeEventCleanupDao.class);
        when(dao.deleteExpiredMessageBatch(any(Date.class), eq(250))).thenReturn(0);
        long now = System.currentTimeMillis();

        new DispatchRuntimeEventCleanupTask(dao, 7, 250, Runnable::run).cleanup();

        ArgumentCaptor<Date> cutoff = ArgumentCaptor.forClass(Date.class);
        ArgumentCaptor<Integer> limit = ArgumentCaptor.forClass(Integer.class);
        verify(dao).deleteExpiredMessageBatch(cutoff.capture(), limit.capture());
        assertEquals(250, limit.getValue());
        assertCutoffApproximatelyDaysAgo(cutoff.getValue(), 7, now);
    }

    @Test
    void emptyResultEndsAfterSingleBatchAndLogsZeroStatistics() {
        DispatchRuntimeEventCleanupDao dao = mock(DispatchRuntimeEventCleanupDao.class);
        when(dao.deleteExpiredMessageBatch(any(Date.class), eq(1000))).thenReturn(0);

        List<String> messages = captureInfoLogs(
                () -> new DispatchRuntimeEventCleanupTask(dao, 30, 1000, Runnable::run).cleanup());

        verify(dao, times(1)).deleteExpiredMessageBatch(any(Date.class), eq(1000));
        assertTrue(messages.stream().anyMatch(message -> message.contains("deleted=0")
                        && message.contains("retentionDays=30")),
                "0 行删除也应记录统计日志，实际日志=" + messages);
    }

    @Test
    void secondRunAfterCleanupDeletesZeroRows() {
        DispatchRuntimeEventCleanupDao dao = mock(DispatchRuntimeEventCleanupDao.class);
        when(dao.deleteExpiredMessageBatch(any(Date.class), eq(1000))).thenReturn(1000, 400, 0);
        DispatchRuntimeEventCleanupTask task = new DispatchRuntimeEventCleanupTask(dao, 30, 1000, Runnable::run);

        task.cleanup();
        task.cleanup();

        verify(dao, times(3)).deleteExpiredMessageBatch(any(Date.class), eq(1000));
    }

    @Test
    void skipsRoundWhilePreviousCleanupStillRunning() {
        DispatchRuntimeEventCleanupDao dao = mock(DispatchRuntimeEventCleanupDao.class);
        when(dao.deleteExpiredMessageBatch(any(Date.class), eq(1000))).thenReturn(1000, 0);
        List<Runnable> queued = new ArrayList<>();
        DispatchRuntimeEventCleanupTask task = new DispatchRuntimeEventCleanupTask(dao, 30, 1000, queued::add);

        task.cleanup();
        List<String> messages = captureInfoLogs(task::cleanup);
        assertEquals(1, queued.size(), "上一轮未结束时不得重复提交");
        assertTrue(messages.stream().anyMatch(message -> message.contains("still running")),
                "跳过本轮应记录 INFO，实际日志=" + messages);

        queued.remove(0).run();
        task.cleanup();
        assertEquals(1, queued.size(), "上一轮结束后应允许提交新一轮");

        queued.remove(0).run();
        verify(dao, times(3)).deleteExpiredMessageBatch(any(Date.class), eq(1000));
    }

    @Test
    void rejectedSubmissionResetsRunningFlag() {
        DispatchRuntimeEventCleanupDao dao = mock(DispatchRuntimeEventCleanupDao.class);
        Executor rejecting = runnable -> {
            throw new RejectedExecutionException("executor stopped");
        };
        DispatchRuntimeEventCleanupTask task = new DispatchRuntimeEventCleanupTask(dao, 30, 1000, rejecting);

        List<String> messages = captureLogs(() -> {
            task.cleanup();
            task.cleanup();
        }, Level.WARN);

        assertEquals(2, messages.stream().filter(message -> message.contains("submit failed")).count(),
                "提交失败应复位标志，允许后续轮次重新提交，实际日志=" + messages);
    }

    @Test
    void batchRuntimeExceptionEndsRoundWithoutPropagating() {
        DispatchRuntimeEventCleanupDao dao = mock(DispatchRuntimeEventCleanupDao.class);
        when(dao.deleteExpiredMessageBatch(any(Date.class), eq(1000)))
                .thenThrow(new RuntimeException("db unavailable"));

        assertDoesNotThrow(() -> new DispatchRuntimeEventCleanupTask(dao, 30, 1000, Runnable::run).cleanup());

        verify(dao, times(1)).deleteExpiredMessageBatch(any(Date.class), eq(1000));
    }

    @Test
    void zeroBatchSizeDoesNotLoopForever() {
        DispatchRuntimeEventCleanupDao dao = mock(DispatchRuntimeEventCleanupDao.class);
        when(dao.deleteExpiredMessageBatch(any(Date.class), eq(0))).thenReturn(0);

        new DispatchRuntimeEventCleanupTask(dao, 30, 0, Runnable::run).cleanup();

        verify(dao, times(1)).deleteExpiredMessageBatch(any(Date.class), eq(0));
    }

    @Test
    void defaultCleanupSettingsDeclaredInCodeAndYml() throws Exception {
        Constructor<?> constructor = DispatchRuntimeEventCleanupTask.class.getConstructors()[0];
        List<String> valueDeclarations = Arrays.stream(constructor.getParameters())
                .map(parameter -> parameter.getAnnotation(Value.class))
                .filter(Objects::nonNull)
                .map(Value::value)
                .toList();
        assertTrue(valueDeclarations.contains("${autowonder.dispatch.events.retention-days:30}"));
        assertTrue(valueDeclarations.contains("${autowonder.dispatch.events.cleanup-batch-size:1000}"));
        Scheduled scheduled = DispatchRuntimeEventCleanupTask.class.getMethod("cleanup")
                .getAnnotation(Scheduled.class);
        assertEquals("${autowonder.dispatch.events.cleanup-fixed-delay-ms:3600000}",
                scheduled.fixedDelayString());
        Map<String, Object> root;
        try (InputStream input = new FileInputStream("src/main/resources/application.yml")) {
            root = new Yaml().load(input);
        }
        Map<String, Object> events = nestedMap(root, "autowonder", "dispatch", "events");
        assertEquals("${AUTOWONDER_DISPATCH_EVENTS_RETENTION_DAYS:30}", events.get("retention-days"));
        assertEquals("${AUTOWONDER_DISPATCH_EVENTS_CLEANUP_BATCH_SIZE:1000}", events.get("cleanup-batch-size"));
        assertEquals("${AUTOWONDER_DISPATCH_EVENTS_CLEANUP_FIXED_DELAY_MS:3600000}", events.get("cleanup-fixed-delay-ms"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> nestedMap(Map<String, Object> root, String... keys) {
        Map<String, Object> current = root;
        for (String key : keys) {
            Object next = current.get(key);
            assertTrue(next instanceof Map, "缺少配置节点 " + key);
            current = (Map<String, Object>) next;
        }
        return current;
    }

    private static void assertCutoffApproximatelyDaysAgo(Date cutoff, int days, long nowMillis) {
        long expected = Duration.ofDays(days).toMillis();
        long actual = nowMillis - cutoff.getTime();
        assertTrue(Math.abs(actual - expected) <= Duration.ofHours(2).toMillis(),
                "cutoff 应约为 " + days + " 天前，实际毫秒差=" + actual);
    }

    private static List<String> captureInfoLogs(Runnable action) {
        return captureLogs(action, Level.INFO);
    }

    private static List<String> captureLogs(Runnable action, Level level) {
        Logger logger = (Logger) LogManager.getLogger(DispatchRuntimeEventCleanupTask.class);
        Level previousLevel = logger.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(level);
        try {
            action.run();
        } finally {
            logger.removeAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
        }
        return appender.events.stream()
                .filter(event -> event.getLevel() == level)
                .map(event -> event.getMessage().getFormattedMessage())
                .toList();
    }

    private static final class CapturingAppender extends AbstractAppender {
        private final List<LogEvent> events = new ArrayList<>();

        private CapturingAppender() {
            super("dispatch-runtime-event-cleanup-task-test", null,
                    PatternLayout.createDefaultLayout(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
        }
    }
}
