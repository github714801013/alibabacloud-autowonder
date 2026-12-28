package com.aliyun.autowonder.dispatch;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Comparator;
import java.util.List;

@Mapper
public interface DispatchRuntimeEventDao {
    Boolean isQcaDispatch(@Param("tenantId") long tenantId, @Param("dispatchId") long dispatchId);

    Long latestArrivalId(@Param("tenantId") long tenantId, @Param("dispatchId") long dispatchId);

    default List<DispatchRuntimeEventDO> listTracePage(long tenantId, long dispatchId, Long beforeId,
                                                       int limit, long maxBytes) {
        // Ordering the admitted rows here keeps large JSON columns out of the database sort buffer.
        return selectTracePage(tenantId, dispatchId, beforeId, limit, maxBytes).stream()
                .sorted(Comparator.comparing(DispatchRuntimeEventDO::getId)).toList();
    }

    List<DispatchRuntimeEventDO> selectTracePage(@Param("tenantId") long tenantId,
            @Param("dispatchId") long dispatchId, @Param("beforeId") Long beforeId,
            @Param("limit") int limit, @Param("maxBytes") long maxBytes);
    String selectOmittedTraceRouting(@Param("tenantId") long tenantId, @Param("dispatchId") long dispatchId,
                                   @Param("id") long id);
    void insert(DispatchRuntimeEventDO event);

    /** 批量 upsert；按 uk_dispatch_event 幂等，detail_json 保留已有的 truncated 快照。 */
    void insertBatch(List<DispatchRuntimeEventDO> events);

    List<DispatchRuntimeEventDO> listByWorkitem(@Param("tenantId") Long tenantId,
                                                @Param("workitemId") Long workitemId);

    /** Lifecycle rows of the listed dispatches in arrival order; telemetry is filtered in the index. */
    void streamForProgress(@Param("tenantId") long tenantId, @Param("workitemId") long workitemId,
                           @Param("dispatchIds") List<Long> dispatchIds,
                           org.apache.ibatis.session.ResultHandler<DispatchRuntimeEventDO> handler);

    /** Highest lifecycle event id of the listed dispatches; the lightweight progress revision cursor. */
    Long latestProgressEventId(@Param("tenantId") long tenantId, @Param("workitemId") long workitemId,
                               @Param("dispatchIds") List<Long> dispatchIds);

    /** Last activity per dispatch and agent over the full activity set; read only for executions whose stage is still open. */
    List<DispatchRuntimeEventDO> lastActivityTimes(@Param("tenantId") long tenantId,
                                                   @Param("dispatchIds") List<Long> dispatchIds);

    List<DispatchRuntimeEventDO> listByDispatch(@Param("tenantId") Long tenantId,
                                                @Param("dispatchId") Long dispatchId);

    List<DispatchRuntimeEventDO> listByDispatchInArrivalOrder(@Param("tenantId") Long tenantId,
                                                               @Param("dispatchId") Long dispatchId);

    /**
     * Newest rows of one dispatch for a bounded live activity first page: id descending, capped by
     * row count and cumulative payload bytes. Payload columns over the budget are omitted instead of
     * streamed, so a dispatch with a huge history never loads every row into memory.
     */
    default List<DispatchRuntimeEventDO> listLiveActivityWindow(long tenantId, long dispatchId,
                                                                int limit, long maxBytes) {
        return selectLiveActivityWindow(tenantId, dispatchId, limit, maxBytes).stream()
                .sorted(Comparator.comparing(DispatchRuntimeEventDO::getId)).toList();
    }

    List<DispatchRuntimeEventDO> selectLiveActivityWindow(@Param("tenantId") long tenantId,
            @Param("dispatchId") long dispatchId, @Param("limit") int limit,
            @Param("maxBytes") long maxBytes);

    /** Rows arrived after a client cursor, so a backfill read does not reproject the whole history. */
    List<DispatchRuntimeEventDO> listByDispatchAfterId(@Param("tenantId") Long tenantId,
                                                       @Param("dispatchId") Long dispatchId,
                                                       @Param("afterId") long afterId);

    DispatchRuntimeEventDO findLatestByDispatchAndType(@Param("tenantId") Long tenantId,
                                                       @Param("dispatchId") Long dispatchId,
                                                       @Param("eventType") String eventType);
}
