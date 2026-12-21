package com.aliyun.autowonder.conversation;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.Date;

@Mapper
public interface AgentConversationDao {
    int insert(AgentConversationDO row);

    AgentConversationDO findByKey(@Param("tenantId") Long tenantId,
            @Param("channel") String channel,
            @Param("channelConversationId") String channelConversationId,
            @Param("agentId") Long agentId);

    AgentConversationDO findById(@Param("tenantId") Long tenantId, @Param("id") Long id);

    int resetClarificationSession(@Param("tenantId") long tenantId,
            @Param("id") long id, @Param("workitemId") long workitemId);

    int bindClarificationOwnerIfAbsent(@Param("tenantId") Long tenantId, @Param("id") Long id,
            @Param("ownerUserId") Long ownerUserId);

    Long findClarificationOwnerForUpdate(@Param("tenantId") Long tenantId, @Param("id") Long id);

    int updateCliSessionRef(@Param("tenantId") Long tenantId, @Param("id") Long id,
            @Param("cliSessionRef") String cliSessionRef);

    int updateExecutor(@Param("tenantId") Long tenantId, @Param("id") Long id,
            @Param("executorId") Long executorId);

    int updateAgentVersion(@Param("tenantId") Long tenantId, @Param("id") Long id,
            @Param("agentVersionId") Long agentVersionId);

    int updateStatusAndLastTurn(@Param("tenantId") Long tenantId, @Param("id") Long id,
            @Param("status") String status, @Param("lastTurnAt") Date lastTurnAt);

    int updateLastTurnAt(@Param("tenantId") Long tenantId, @Param("id") Long id,
            @Param("lastTurnAt") Date lastTurnAt);

    java.util.List<AgentConversationDO> listByBizRef(
            @Param("tenantId") Long tenantId,
            @Param("channel") String channel,
            @Param("bizRefType") String bizRefType,
            @Param("bizRefId") Long bizRefId,
            @Param("agentId") Long agentId);

    AgentConversationDO findLatestByBizRef(
            @Param("tenantId") Long tenantId,
            @Param("channel") String channel,
            @Param("bizRefType") String bizRefType,
            @Param("bizRefId") Long bizRefId,
            @Param("agentId") Long agentId);

    AgentConversationDO findLatestByWorkitemChannel(@Param("tenantId") Long tenantId,
            @Param("channel") String channel, @Param("workitemId") Long workitemId);

    AgentConversationDO findLatestByBizRefWithoutAgent(
            @Param("tenantId") Long tenantId,
            @Param("channel") String channel,
            @Param("bizRefType") String bizRefType,
            @Param("bizRefId") Long bizRefId);

    java.util.List<AgentConversationDO> listPlatformByOwner(
            @Param("tenantId") Long tenantId,
            @Param("ownerUserId") Long ownerUserId,
            @Param("archived") Boolean archived,
            @Param("keyword") String keyword,
            @Param("limit") int limit,
            @Param("offset") int offset);

    int updatePlatformMetadata(@Param("tenantId") Long tenantId,
            @Param("id") Long id,
            @Param("ownerUserId") Long ownerUserId,
            @Param("title") String title,
            @Param("titleSource") String titleSource,
            @Param("archivedAt") Date archivedAt);

    int markPlatformDeleted(@Param("tenantId") Long tenantId,
            @Param("id") Long id,
            @Param("ownerUserId") Long ownerUserId,
            @Param("deletedAt") Date deletedAt);

    /** Managed-only persistence contract; call the local schema/protocol gate first. Legacy callers keep existing methods. */
    AgentConversationDO findManagedById(@Param("tenantId") Long tenantId, @Param("id") Long id);
    int updateManagedSession(@Param("row") AgentConversationDO row, @Param("expectedVersion") int expectedVersion);
}
