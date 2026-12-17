package com.aliyun.autowonder.dispatch;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.session.ResultHandler;

import java.util.List;

/** 二次开发：进度投影的专用查询，避免上游按工单全量扫描运行事件。 */
@Mapper
public interface DeliveryProgressEventDao {

    /**
     * 流式读取进度投影事件：按 dispatch 列表做索引区间扫描，跳过高频消息，保留步骤与计划类事件。
     */
    void streamForProgress(@Param("tenantId") long tenantId, @Param("dispatchIds") List<Long> dispatchIds,
                           ResultHandler<DispatchRuntimeEventDO> handler);

    /** 每个 dispatch 最近一条非消息、非 step.timing 进度事件。 */
    List<DispatchRuntimeEventDO> selectLatestProgressEvents(@Param("tenantId") long tenantId,
                                                            @Param("dispatchIds") List<Long> dispatchIds);

    /** 每个 dispatch 最近一条 agent.message 事件。 */
    List<DispatchRuntimeEventDO> selectLatestAgentMessages(@Param("tenantId") long tenantId,
                                                           @Param("dispatchIds") List<Long> dispatchIds);

    /** 工单范围内最近一条 workflow.plan_applied 事件。 */
    DispatchRuntimeEventDO selectLatestPlanEvent(@Param("tenantId") long tenantId,
                                                 @Param("dispatchIds") List<Long> dispatchIds);

    /** agent.progress 活动候选，按 id 升序返回，由适配层筛选每个数字人的最后一条有效进度。 */
    List<DispatchRuntimeEventDO> selectAgentProgressForActivity(@Param("tenantId") long tenantId,
                                                                @Param("dispatchIds") List<Long> dispatchIds);

    /** 按 dispatch 与数字人聚合最近活动时间对应的原始事件行。 */
    List<DispatchRuntimeEventDO> selectMaxActivityEventsByAgent(@Param("tenantId") long tenantId,
                                                                @Param("dispatchIds") List<Long> dispatchIds,
                                                                @Param("activityEventTypes") List<String> activityEventTypes);
}
