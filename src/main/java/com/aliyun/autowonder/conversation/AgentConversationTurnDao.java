package com.aliyun.autowonder.conversation;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.Date;
import java.util.List;

@Mapper
public interface AgentConversationTurnDao {
    Long recoverableTurnId(@Param("tenantId") long tenantId, @Param("conversationId") long conversationId,
            @Param("userId") long userId);

    List<AgentConversationTurnDO> listHistoryAfterPage(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("afterTurnId") Long afterTurnId,
            @Param("limit") int limit, @Param("prd") boolean prd);
    List<AgentConversationTurnDO> listHistoryPage(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("beforeTurnId") Long beforeTurnId,
            @Param("limit") int limit, @Param("prd") boolean prd);

    AgentConversationTurnDO findHistoryContentSegment(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("id") Long id,
            @Param("offset") long offset, @Param("prd") boolean prd);

    AgentConversationTurnDO findActiveHistoryTurn(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId);
    int insert(AgentConversationTurnDO row);

    List<AgentConversationTurnDO> listActiveWorkflowTurns(@Param("afterId") long afterId,
            @Param("limit") int limit);

    List<AgentConversationTurnDO> listActiveWecomTurns(@Param("afterId") long afterId,
            @Param("cutoff") Date cutoff, @Param("limit") int limit);

    AgentConversationTurnDO findByExternalMsgId(@Param("tenantId") Long tenantId,
            @Param("externalMsgId") String externalMsgId);

    AgentConversationTurnDO findByConversationTurn(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("id") Long id);

    AgentConversationTurnDO findByConversationTurnForUpdate(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("id") Long id);

    AgentConversationTurnDO findProcessingInbound(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId);

    AgentConversationTurnDO findNextQueuedInbound(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId);

    /** 合并追加消息：改写排队轮次正文，并用最新消息幂等键保持重试去重。 */
    int appendQueuedInbound(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("id") Long id,
            @Param("content") String content, @Param("externalMsgId") String externalMsgId);

    AgentConversationTurnDO findLatestInbound(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId);

    int resetFailedInboundForRetry(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("id") Long id);

    List<AgentConversationTurnDO> listQueuedInboundAfter(@Param("afterId") long afterId,
            @Param("limit") int limit);

    List<Long> managedRecoveryPageIds(@Param("afterId") long afterId, @Param("limit") int limit);

    List<AgentConversationTurnDO> listPendingManagedAdmissions(@Param("ids") List<Long> ids, @Param("retrySeconds") int retrySeconds);

    int touchPendingManagedAdmission(@Param("tenantId") long tenantId, @Param("conversationId") long conversationId,
            @Param("id") long id, @Param("attempt") int attempt, @Param("retrySeconds") int retrySeconds);

    List<AgentConversationTurnDO> listStaleProcessingInboundAfter(@Param("cutoff") Date cutoff,
            @Param("afterId") long afterId, @Param("limit") int limit);

    List<AgentConversationTurnDO> listStaleProcessingInboundByExecutor(
            @Param("tenantId") Long tenantId, @Param("executorId") Long executorId,
            @Param("cutoff") Date cutoff, @Param("limit") int limit);

    List<AgentConversationTurnDO> listStaleProcessingInbound(
            @Param("cutoff") Date cutoff, @Param("limit") int limit);

    Integer acquireConversationLock(@Param("lockName") String lockName,
            @Param("timeoutSeconds") int timeoutSeconds);

    Integer releaseConversationLock(@Param("lockName") String lockName);

    int updateStatus(@Param("tenantId") Long tenantId, @Param("id") Long id,
            @Param("status") String status, @Param("error") String error);

    int updateInboundStatusIfProcessingAttempt(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("id") Long id,
            @Param("status") String status, @Param("error") String error,
            @Param("dispatchAttempt") int dispatchAttempt);

    int updateInboundStatusIfProcessing(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("id") Long id,
            @Param("status") String status, @Param("error") String error);

    int updateStatusIfCurrent(@Param("tenantId") Long tenantId, @Param("id") Long id,
            @Param("fromStatus") String fromStatus, @Param("toStatus") String toStatus,
            @Param("error") String error);

    int updateInboundStatusAndContextIfProcessing(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("id") Long id,
            @Param("status") String status, @Param("error") String error,
            @Param("sourceContext") String sourceContext);

    int updateStatusAndContextIfCurrent(@Param("tenantId") Long tenantId, @Param("id") Long id,
            @Param("fromStatus") String fromStatus, @Param("toStatus") String toStatus,
            @Param("error") String error, @Param("sourceContext") String sourceContext);

    int updateProcessingSourceContext(@Param("tenantId") Long tenantId, @Param("id") Long id,
            @Param("previousContext") String previousContext, @Param("sourceContext") String sourceContext);

    int recordDispatchAttemptIfProcessing(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("id") Long id);

    /** Managed prepare retry preserves the existing business attempt; never confuses TTL with stop proof. */
    @org.apache.ibatis.annotations.Update("UPDATE agent_conversation_turn SET last_dispatch_at=NOW() WHERE tenant_id=#{tenantId} AND conversation_id=#{conversationId} AND id=#{id} AND status='PROCESSING' AND direction='IN' AND (last_dispatch_at IS NULL OR last_dispatch_at <= #{cutoff})")
    int touchManagedPreparationIfStale(@Param("tenantId") Long tenantId,@Param("conversationId") Long conversationId,
            @Param("id") Long id,@Param("cutoff") Date cutoff);

    int claimStaleDispatchAttemptIfProcessing(@Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId, @Param("id") Long id,
            @Param("cutoff") Date cutoff);

    List<AgentConversationTurnDO> listTurnsByConversation(
            @Param("tenantId") Long tenantId,
            @Param("conversationId") Long conversationId);

    AgentConversationTurnDO findDeliveryTurn(@Param("id") Long id);

    List<Long> listDueDeliveryTurnIds(@Param("limit") int limit);

    int claimPendingDelivery(@Param("id") Long id, @Param("leaseUntil") Date leaseUntil);

    int claimExpiredDelivery(@Param("id") Long id, @Param("leaseUntil") Date leaseUntil,
            @Param("maxAttempts") int maxAttempts,
            @Param("retryWindowStart") Date retryWindowStart);

    int finishDelivery(@Param("id") Long id, @Param("attempt") int attempt,
            @Param("status") String status, @Param("error") String error,
            @Param("availableAt") Date availableAt);

    int expireUnconfirmedDelivery(@Param("id") Long id, @Param("error") String error);

    int cancelUndeliverableDelivery(@Param("id") Long id, @Param("error") String error);

    /** Managed-only persistence contract; call the local schema/protocol gate first. Legacy callers keep existing methods. */
    AgentConversationTurnDO findManagedById(@Param("tenantId") Long tenantId, @Param("id") Long id);
    /** CAS storage only: P3/P4 must authenticate, hold the business transaction, and prove predecessor
     * termination before transfer. A lease expiry alone is never permission to start duplicate work. */
    int compareAndSetManagedOwner(@Param("row") AgentConversationTurnDO row, @Param("expectedEpoch") Long expectedEpoch, @Param("expectedAttempt") int expectedAttempt, @Param("expectedStatus") String expectedStatus, @Param("expectedExecutorId") Long expectedExecutorId);
    /** Tenant/binding/status bounded scan. Resume using BOTH the last leaseExpiresAt and id. */
    List<AgentConversationTurnDO> listManagedActive(@Param("tenantId") Long tenantId, @Param("executorId") Long executorId, @Param("status") String status, @Param("before") java.util.Date before, @Param("afterLease") java.util.Date afterLease, @Param("afterId") long afterId, @Param("limit") int limit);
}
