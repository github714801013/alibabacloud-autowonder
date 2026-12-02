package com.aliyun.autowonder.conversation;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 二次开发：只读查询同一轮次已下发的平台提问卡，供去重层判断是否重复出题。
 */
@Mapper
public interface ConversationQuestionRepeatDao {

    /** 返回该轮次内平台工具下发的卡片，新卡在前；去重层按指纹从中挑第一张。 */
    @Select("SELECT id, request_id, status, schema_json, answer_json FROM agent_conversation_elicitation "
            + "WHERE tenant_id = #{tenantId} AND conversation_id = #{conversationId} "
            + "AND turn_id = #{turnId} AND request_id LIKE CONCAT(#{requestIdPrefix}, '%') "
            + "ORDER BY id DESC")
    List<AgentConversationElicitationDO> listToolCardsByTurn(@Param("tenantId") long tenantId,
            @Param("conversationId") long conversationId, @Param("turnId") long turnId,
            @Param("requestIdPrefix") String requestIdPrefix);
}
