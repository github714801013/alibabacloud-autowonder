package com.aliyun.autowonder.conversation;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Date;
import java.util.List;

/**
 * 二次开发：只读查询会话时间窗内已下发的平台提问卡，供去重层判断是否重复出题。
 */
@Mapper
public interface ConversationQuestionRepeatDao {

    /** 返回时间窗内平台工具下发的卡片，新卡在前；去重层按签名从中挑 ANSWERED 优先。 */
    @Select("SELECT id, turn_id, request_id, status, schema_json, answer_json, gmt_create "
            + "FROM agent_conversation_elicitation "
            + "WHERE tenant_id = #{tenantId} AND conversation_id = #{conversationId} "
            + "AND request_id LIKE CONCAT(#{requestIdPrefix}, '%') "
            + "AND gmt_create >= #{createdAfter} "
            + "ORDER BY id DESC LIMIT #{limit}")
    List<AgentConversationElicitationDO> listToolCardsSince(@Param("tenantId") long tenantId,
            @Param("conversationId") long conversationId,
            @Param("requestIdPrefix") String requestIdPrefix,
            @Param("createdAfter") Date createdAfter, @Param("limit") int limit);
}
