package com.aliyun.autowonder.dispatch;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.session.ResultHandler;

/** 二次开发：进度投影的专用查询，避免上游按工单全量扫描运行事件。 */
@Mapper
public interface DeliveryProgressEventDao {

    /**
     * 流式读取进度投影事件：按 dispatch 归属过滤高频消息，保留步骤与计划类事件。
     */
    void streamForProgress(@Param("tenantId") long tenantId, @Param("workitemId") long workitemId,
                           ResultHandler<DispatchRuntimeEventDO> handler);
}
