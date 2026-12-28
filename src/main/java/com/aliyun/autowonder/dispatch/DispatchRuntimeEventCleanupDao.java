package com.aliyun.autowonder.dispatch;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Date;

/** 二次开发：运行事件保留清理的独立删除入口，避免改动上游事件 DAO。 */
@Mapper
public interface DispatchRuntimeEventCleanupDao {

    /** 物理删除 cutoff 之前的 agent.message，单批最多 limit 行。 */
    int deleteExpiredMessageBatch(@Param("cutoff") Date cutoff, @Param("limit") int limit);
}
