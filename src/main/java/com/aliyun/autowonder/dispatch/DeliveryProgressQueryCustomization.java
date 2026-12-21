package com.aliyun.autowonder.dispatch;

import com.aliyun.autowonder.util.MojibakeDetector;
import com.aliyun.autowonder.workitem.DispatchStepTimings;
import org.apache.ibatis.executor.result.DefaultResultContext;
import org.apache.ibatis.session.ResultHandler;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 二次开发：为进度投影加包装层。
 *
 * 上游按工单全量扫描 dispatch_runtime_event（热点工单九成以上是 agent.message），
 * 轮询会长期占用数据库连接；这里用独立投影替代该次查询，并批量补齐最新消息与活动时间。
 * 上游代码不引用本类，移除时删除本包新增文件，
 * 并移除 IntentCandidateStreamingInterceptor 的注册常量与判断。
 */
@Configuration
public class DeliveryProgressQueryCustomization {

    private static final List<String> ACTIVITY_EVENT_TYPES = Stream.concat(
                    DispatchStepTimings.ACTIVITY_EVENT_TYPES.stream()
                            .filter(type -> !"agent.message".equals(type)),
                    Stream.of("runtime.last_activity"))
            .sorted()
            .toList();

    /**
     * 以代理替换上游 DAO：仅 streamForProgress 走自定义投影，其余方法原样委托。
     */
    @Bean
    @Primary
    public DispatchRuntimeEventDao deliveryProgressRuntimeEventDao(
            @Qualifier("dispatchRuntimeEventDao") DispatchRuntimeEventDao delegate,
            DeliveryProgressEventDao progressEventDao,
            DispatchDao dispatchDao) {
        return (DispatchRuntimeEventDao) Proxy.newProxyInstance(
                DispatchRuntimeEventDao.class.getClassLoader(),
                new Class<?>[]{DispatchRuntimeEventDao.class},
                (proxy, method, args) -> {
                    if ("streamForProgress".equals(method.getName()) && args != null && args.length == 4
                            && args[3] instanceof ResultHandler<?>) {
                        @SuppressWarnings("unchecked")
                        ResultHandler<DispatchRuntimeEventDO> handler = (ResultHandler<DispatchRuntimeEventDO>) args[3];
                        streamProgress(progressEventDao, dispatchDao,
                                (Long) args[0], (Long) args[1], handler);
                        return null;
                    }
                    try {
                        return method.invoke(delegate, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    /**
     * 批量查询时间线、最新事件、最新消息、最新计划与活动时间，去重后先按 id 投递非消息事件，
     * 再按 dispatch 原顺序补齐每个 dispatch 的最新一条消息。
     */
    static void streamProgress(DeliveryProgressEventDao progressEventDao, DispatchDao dispatchDao,
                               long tenantId, long workitemId, ResultHandler<DispatchRuntimeEventDO> handler) {
        List<DispatchDO> dispatches = dispatchDao.listByWorkitem(tenantId, workitemId);
        if (dispatches == null || dispatches.isEmpty()) {
            return;
        }
        List<Long> dispatchIds = dispatches.stream().map(DispatchDO::getId).toList();
        Map<Long, DispatchRuntimeEventDO> merged = new LinkedHashMap<>();
        progressEventDao.streamForProgress(tenantId, dispatchIds,
                row -> mergeEvent(merged, row.getResultObject()));
        for (DispatchRuntimeEventDO event : safeList(progressEventDao.selectLatestProgressEvents(tenantId, dispatchIds))) {
            mergeEvent(merged, event);
        }
        Map<Long, DispatchRuntimeEventDO> latestMessages = new LinkedHashMap<>();
        for (DispatchRuntimeEventDO event : safeList(progressEventDao.selectLatestAgentMessages(tenantId, dispatchIds))) {
            if (event == null) {
                continue;
            }
            // 与上游进度投影一致：agent.message 不透传 detail_json。
            event.setDetailJson(null);
            latestMessages.put(event.getDispatchId(), event);
            mergeEvent(merged, event);
        }
        mergeEvent(merged, progressEventDao.selectLatestPlanEvent(tenantId, dispatchIds));
        Map<AgentDispatchKey, DispatchRuntimeEventDO> latestProgress = new HashMap<>();
        for (DispatchRuntimeEventDO event : safeList(progressEventDao.selectAgentProgressForActivity(tenantId, dispatchIds))) {
            if (event == null || event.getMessage() == null || event.getMessage().isBlank()
                    || MojibakeDetector.looksLikeMojibake(event.getMessage())) {
                continue;
            }
            AgentDispatchKey key = new AgentDispatchKey(event.getAgentId(), event.getDispatchId());
            DispatchRuntimeEventDO existing = latestProgress.get(key);
            if (existing == null || compareById(event, existing) > 0) {
                latestProgress.put(key, event);
            }
        }
        for (DispatchRuntimeEventDO event : latestProgress.values()) {
            mergeEvent(merged, event);
        }
        for (DispatchRuntimeEventDO event : safeList(progressEventDao.selectMaxActivityEventsByAgent(
                tenantId, dispatchIds, ACTIVITY_EVENT_TYPES))) {
            mergeEvent(merged, event);
        }

        List<DispatchRuntimeEventDO> ordered = new ArrayList<>(merged.values());
        ordered.removeIf(event -> "agent.message".equals(event.getEventType()));
        ordered.sort((left, right) -> compareById(left, right));
        for (DispatchRuntimeEventDO event : ordered) {
            deliver(handler, event);
        }
        for (DispatchDO dispatch : dispatches) {
            DispatchRuntimeEventDO latest = latestMessages.get(dispatch.getId());
            if (latest != null) {
                deliver(handler, latest);
            }
        }
    }

    private static void mergeEvent(Map<Long, DispatchRuntimeEventDO> merged, DispatchRuntimeEventDO event) {
        if (event == null || event.getId() == null) {
            return;
        }
        merged.putIfAbsent(event.getId(), event);
    }

    private static void deliver(ResultHandler<DispatchRuntimeEventDO> handler, DispatchRuntimeEventDO event) {
        DefaultResultContext<DispatchRuntimeEventDO> context = new DefaultResultContext<>();
        context.nextResultObject(event);
        handler.handleResult(context);
    }

    private static int compareById(DispatchRuntimeEventDO left, DispatchRuntimeEventDO right) {
        long leftId = left.getId() == null ? Long.MIN_VALUE : left.getId();
        long rightId = right.getId() == null ? Long.MIN_VALUE : right.getId();
        return Long.compare(leftId, rightId);
    }

    private static <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private record AgentDispatchKey(Long agentId, Long dispatchId) {
    }
}
