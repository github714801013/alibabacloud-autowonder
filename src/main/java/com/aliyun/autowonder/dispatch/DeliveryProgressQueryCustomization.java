package com.aliyun.autowonder.dispatch;

import org.apache.ibatis.executor.result.DefaultResultContext;
import org.apache.ibatis.session.ResultHandler;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;

/**
 * 二次开发：为进度投影加包装层。
 *
 * 上游按工单全量扫描 dispatch_runtime_event（热点工单九成以上是 agent.message），
 * 轮询会长期占用数据库连接；这里用独立投影替代该次查询，并按 dispatch 补齐最新消息。
 * 上游代码不引用本类，移除时删除本包新增文件，
 * 并移除 IntentCandidateStreamingInterceptor 的注册常量与判断。
 */
@Configuration
public class DeliveryProgressQueryCustomization {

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
                    if ("streamForProgress".equals(method.getName()) && args != null && args.length == 3
                            && args[2] instanceof ResultHandler<?>) {
                        @SuppressWarnings("unchecked")
                        ResultHandler<DispatchRuntimeEventDO> handler = (ResultHandler<DispatchRuntimeEventDO>) args[2];
                        streamProgress(delegate, progressEventDao, dispatchDao,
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
     * 先按 dispatch 列表输出投影事件，再为每个 dispatch 追加最新一条消息，保持活跃时间语义。
     */
    static void streamProgress(DispatchRuntimeEventDao delegate, DeliveryProgressEventDao progressEventDao,
                               DispatchDao dispatchDao, long tenantId, long workitemId,
                               ResultHandler<DispatchRuntimeEventDO> handler) {
        List<DispatchDO> dispatches = dispatchDao.listByWorkitem(tenantId, workitemId);
        if (dispatches == null || dispatches.isEmpty()) {
            return;
        }
        progressEventDao.streamForProgress(tenantId, dispatches.stream().map(DispatchDO::getId).toList(), handler);
        for (DispatchDO dispatch : dispatches) {
            DispatchRuntimeEventDO latest =
                    delegate.findLatestByDispatchAndType(tenantId, dispatch.getId(), "agent.message");
            if (latest != null) {
                // 与上游进度投影一致：agent.message 不透传 detail_json。
                latest.setDetailJson(null);
                DefaultResultContext<DispatchRuntimeEventDO> context = new DefaultResultContext<>();
                context.nextResultObject(latest);
                handler.handleResult(context);
            }
        }
    }
}
