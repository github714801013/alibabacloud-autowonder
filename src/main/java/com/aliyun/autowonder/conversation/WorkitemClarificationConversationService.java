package com.aliyun.autowonder.conversation;

import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.common.error.KeyedIllegalArgumentException;

import com.aliyun.autowonder.agent.AgentDO;
import com.aliyun.autowonder.agent.AgentDao;
import com.aliyun.autowonder.conversation.dto.ClarificationAttachmentVO;
import com.aliyun.autowonder.conversation.dto.ClarificationConversationVO;
import com.aliyun.autowonder.conversation.dto.ClarificationElicitationVO;
import com.aliyun.autowonder.conversation.dto.ClarificationSlashCommandVO;
import com.aliyun.autowonder.conversation.dto.ClarificationTurnVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class WorkitemClarificationConversationService {

    private static final Logger log = LoggerFactory.getLogger(WorkitemClarificationConversationService.class);
    static final String CHANNEL = "WORKITEM_CLARIFICATION";
    static final String BIZ_REF_TYPE = "WORKITEM";

    private final AgentConversationDao convDao;
    private final AgentConversationTurnDao turnDao;
    private final AgentConversationService conversationService;
    private final AgentDao agentDao;
    private final ConversationRuntimePresence runtimePresence;
    private final ConversationElicitationService elicitationService;
    private final ConversationCommandsService commandsService;
    private final ConversationExecutorRouter executorRouter;
    private final ClarificationAttachmentService attachmentService;

    private ConversationAdmissionService admissionService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAdmissionService(ConversationAdmissionService admissionService) {
        this.admissionService = admissionService;
    }

    public WorkitemClarificationConversationService(AgentConversationDao convDao,
            AgentConversationTurnDao turnDao, AgentConversationService conversationService,
            AgentDao agentDao,
            ConversationRuntimePresence runtimePresence,
            ConversationElicitationService elicitationService,
            ConversationCommandsService commandsService,
            ConversationExecutorRouter executorRouter,
            ClarificationAttachmentService attachmentService) {
        this.convDao = convDao;
        this.turnDao = turnDao;
        this.conversationService = conversationService;
        this.agentDao = agentDao;
        this.runtimePresence = runtimePresence;
        this.elicitationService = elicitationService;
        this.commandsService = commandsService;
        this.executorRouter = executorRouter;
        this.attachmentService = attachmentService;
    }

    public void verifyConversationBelongsToWorkitem(Long tenantId, Long workitemId, Long conversationId) {
        AgentConversationDO conv = convDao.findById(tenantId, conversationId);
        if (conv == null) {
            throw new KeyedIllegalArgumentException("conversation.not_found", null, "conversation not found");
        }
        if (!CHANNEL.equals(conv.getChannel()) || !BIZ_REF_TYPE.equals(conv.getBizRefType())
                || !workitemId.equals(conv.getBizRefId())) {
            throw new KeyedIllegalArgumentException("conversation.workitem_mismatch", null, "conversation does not belong to this workitem");
        }
    }

    public List<ClarificationConversationVO> listConversations(Long tenantId, Long workitemId, Long agentId) {
        List<AgentConversationDO> conversations = convDao.listByBizRef(
                tenantId, CHANNEL, BIZ_REF_TYPE, workitemId, agentId);
        return conversations.stream()
                .map(c -> toVO(c, null))
                .collect(Collectors.toList());
    }

    /**
     * 工单维度最近一次澄清会话：供前端进入面板时直接落定身份与会话。
     * 跨数字人、按最近活跃时间取一条；该工单没有任何会话时返回 null（不是错误）。
     */
    public ClarificationConversationVO getLatestConversation(Long tenantId, Long workitemId) {
        AgentConversationDO conv = convDao.findLatestByBizRefWithoutAgent(
                tenantId, CHANNEL, BIZ_REF_TYPE, workitemId);
        return conv == null ? null : toVO(conv, List.of());
    }

    public ClarificationConversationVO getConversation(Long tenantId, Long workitemId, Long conversationId) {
        AgentConversationDO conv = convDao.findById(tenantId, conversationId);
        if (conv == null) {
            throw new KeyedIllegalArgumentException("conversation.not_found", null, "conversation not found");
        }
        if (!CHANNEL.equals(conv.getChannel()) || !BIZ_REF_TYPE.equals(conv.getBizRefType())
                || !workitemId.equals(conv.getBizRefId())) {
            throw new KeyedIllegalArgumentException("conversation.workitem_mismatch", null, "conversation does not belong to this workitem");
        }
        // 历史正文是详情接口的核心价值，读取失败必须显式抛错：
        // 降级成空 turns 会把「读取失败」伪装成「没有历史」（工单 55411 缺陷一形态）。
        AgentConversationTurnDO processing = turnDao.findActiveHistoryTurn(tenantId, conversationId);
        var page = turnPage(tenantId, workitemId, conversationId, null, 50);
        processing = ConversationTurnSnapshot.activeInbound(processing, page.items(),
                ClarificationTurnVO::getId, ClarificationTurnVO::getDirection, ClarificationTurnVO::getStatus, ClarificationTurnVO::getGmtCreate,
                () -> turnDao.findActiveHistoryTurn(tenantId, conversationId));
        var vo = toVO(conv, page.items(), processing,
                pendingElicitationsQuietly(tenantId, conversationId),
                commandsSnapshotQuietly(tenantId, conversationId));
        if (processing == null) {
            // 二次开发：平台提问卡超时后仍保持 PENDING，轮次结束也要回显供用户继续作答；
            // 其余残留卡仍按上游口径隐藏。上游同步时保留。
            vo.setPendingElicitations(vo.getPendingElicitations().stream()
                    .filter(q -> ConversationQuestionToolService.isToolRequest(q.getRequestId()))
                    .toList());
            Long userId = com.aliyun.autowonder.context.AutoWonderContext.get().getUserId();
            if (userId != null && userId > 0 && "ACTIVE".equals(conv.getStatus())) {
                vo.setRecoverableTurnId(turnDao.recoverableTurnId(tenantId, conversationId, userId));
            }
        } else {
            Long active = processing.getId();
            Integer attempt = processing.getDispatchAttempt();
            // 二次开发：平台提问卡超时后保持 PENDING，即使下一轮已开始处理也要继续回显供作答；
            // 当前轮次出自己的卡时前端优先展示当前卡。上游同步时保留。
            vo.setPendingElicitations(vo.getPendingElicitations().stream()
                    .filter(q -> ConversationQuestionToolService.isToolRequest(q.getRequestId())
                            || (active.equals(q.getTurnId()) && "PROCESSING".equals(vo.getProcessingStatus())
                                && (attempt == null || q.getDispatchAttempt() == null
                                    || attempt.equals(q.getDispatchAttempt()))))
                    .toList());
        }
        vo.setTurnsHasMore(page.hasMore());
        vo.setNextBeforeTurnId(page.nextBeforeTurnId());
        if (elicitationService != null) {
            vo.setQuestionHistory(List.of());
            vo.setQuestionHistoryPaged(true);
            vo.setAnswerDeliveries(elicitationService.listActiveAnswerDeliveryStatuses(tenantId, conversationId).stream()
                    .map(ClarificationElicitationVO::fromDelivery).toList());
        }
        return ConversationTurnHistory.envelope(page, bounded -> {
            vo.setTurns(bounded.items());
            vo.setTurnsHasMore(bounded.hasMore());
            vo.setNextBeforeTurnId(bounded.nextBeforeTurnId());
            return vo;
        });
    }

    public ConversationTurnHistory.ContentSegment turnContent(Long tenantId, Long workitemId,
            Long conversationId, Long turnId, String cursor) {
        verifyConversationBelongsToWorkitem(tenantId, workitemId, conversationId);
        return ConversationTurnHistory.content(turnDao, tenantId, conversationId, turnId, cursor, false);
    }
    public ConversationQuestionHistory.Page questionPage(Long tenantId, Long workitemId, Long conversationId,
            Long turnId, Long beforeId, Long afterId) {
        verifyConversationBelongsToWorkitem(tenantId, workitemId, conversationId);
        return elicitationService.questionPage(tenantId, conversationId, turnId, beforeId, afterId);
    }
    public ConversationQuestionHistory.Segment questionContent(Long tenantId, Long workitemId, Long conversationId,
            Long turnId, Long id, String cursor) {
        verifyConversationBelongsToWorkitem(tenantId, workitemId, conversationId);
        return elicitationService.questionContent(tenantId, conversationId, turnId, id, cursor);
    }

    public ConversationTurnHistory.Page<ClarificationTurnVO> turnPage(Long tenantId, Long workitemId,
            Long conversationId, Long beforeTurnId, Integer limit) {
        return turnPage(tenantId, workitemId, conversationId, beforeTurnId, null, limit);
    }
    public ConversationTurnHistory.Page<ClarificationTurnVO> turnPage(Long tenantId, Long workitemId,
            Long conversationId, Long beforeTurnId, Long afterTurnId, Integer limit) {
        verifyConversationBelongsToWorkitem(tenantId, workitemId, conversationId);
        var page = ConversationTurnHistory.page(turnDao, tenantId, conversationId, beforeTurnId, afterTurnId, limit, false);
        List<AgentConversationTurnDO> turns = page.items();
        List<Long> turnIds = turns.stream()
                .map(AgentConversationTurnDO::getId)
                .filter(id -> id != null)
                .collect(Collectors.toList());
        Map<Long, List<ClarificationAttachmentVO>> attachmentsByTurn =
                attachmentService.listByTurnIds(tenantId, conversationId, turnIds);
        Set<Long> legacyTimeoutInboundIds = legacyTimeoutInboundIds(turns);
        return page.map(t -> ClarificationTurnVO.builder()
                        .id(t.getId())
                        .direction(t.getDirection())
                        .content(t.getContent())
                        .contentHasMore(t.isContentHasMore())
                        .status(t.getStatus())
                        .error(t.getError())
                        .display(turnDisplay(t, legacyTimeoutInboundIds.contains(t.getId())))
                        .attachments(attachmentsByTurn.getOrDefault(t.getId(), List.of()))
                        .gmtCreate(t.getGmtCreate())
                        .build());
    }

    /** 二次开发：系统等答超时结束的入站轮次不是用户撤回，向浏览器标注 QUESTION_EXPIRED；上游同步时保留。 */
    private ConversationTurnDisplay turnDisplay(AgentConversationTurnDO turn, boolean legacyTimeoutInbound) {
        ConversationTurnDisplay display = ConversationTurnDisplay.project(CHANNEL, turn.getSourceContext());
        if (display == null && "IN".equals(turn.getDirection())
                && "CANCELED".equalsIgnoreCase(turn.getStatus())
                && (legacyTimeoutInbound || AgentConversationService.questionExpiryStop(turn) != null)) {
            return new ConversationTurnDisplay(
                    new ConversationTurnDisplay.Entry("QUESTION_EXPIRED", Map.of()), null);
        }
        return display;
    }

    /**
     * 存量超时结束的入站轮次未持久化 stopped 标记，紧随其后的出站轮次已带 QUESTION_EXPIRED，
     * 据此补出展示标记，避免历史记录仍显示为已撤回。
     */
    private Set<Long> legacyTimeoutInboundIds(List<AgentConversationTurnDO> turns) {
        Set<Long> ids = new HashSet<>();
        for (int i = 0; i + 1 < turns.size(); i++) {
            AgentConversationTurnDO current = turns.get(i);
            AgentConversationTurnDO next = turns.get(i + 1);
            if (!"IN".equals(current.getDirection()) || !"CANCELED".equalsIgnoreCase(current.getStatus())
                    || turnDisplay(current, false) != null || !"OUT".equals(next.getDirection())) {
                continue;
            }
            ConversationTurnDisplay nextDisplay =
                    ConversationTurnDisplay.project(CHANNEL, next.getSourceContext());
            if (nextDisplay != null && (isQuestionExpired(nextDisplay.content())
                    || isQuestionExpired(nextDisplay.error()))) {
                ids.add(current.getId());
            }
        }
        return ids;
    }

    private boolean isQuestionExpired(ConversationTurnDisplay.Entry entry) {
        return entry != null && "QUESTION_EXPIRED".equals(entry.code());
    }

    /** 挂起卡片是辅助信息：失败降级为空列表，已有历史仍正常返回。 */
    private List<ClarificationElicitationVO> pendingElicitationsQuietly(Long tenantId, Long conversationId) {
        try {
            return pendingElicitationVOs(tenantId, conversationId);
        } catch (RuntimeException e) {
            log.warn("pending elicitations degraded tenantId={} conversationId={}: {}", tenantId,
                    conversationId, e.getMessage());
            return List.of();
        }
    }

    /** 命令快照（Redis 种子）是辅助信息：失败降级为空列表，已有历史仍正常返回。 */
    private List<ClarificationSlashCommandVO> commandsSnapshotQuietly(Long tenantId, Long conversationId) {
        try {
            return commandsService.snapshot(tenantId, conversationId);
        } catch (RuntimeException e) {
            log.warn("commands snapshot degraded tenantId={} conversationId={}: {}", tenantId,
                    conversationId, e.getMessage());
            return List.of();
        }
    }

    private List<ClarificationElicitationVO> pendingElicitationVOs(Long tenantId, Long conversationId) {
        return elicitationService.listPending(tenantId, conversationId).stream()
                .map(record -> ClarificationElicitationVO.builder()
                        .requestId(record.getRequestId())
                        .turnId(record.getTurnId())
                        .dispatchAttempt(record.getDispatchAttempt())
                        .mode(record.getMode())
                        .message(record.getMessage())
                        .requestedSchema(record.getSchemaJson())
                        .status(record.getStatus())
                        .gmtCreate(record.getGmtCreate())
                        .build())
                .collect(Collectors.toList());
    }

    public void continueTurn(Long tenantId, Long workitemId, Long conversationId, Long failedTurnId, Long userId) {
        if (userId == null) throw new BizException(ErrorCode.NO_PERMISSION);
        conversationService.continueClarification(tenantId, workitemId, conversationId, failedTurnId, userId);
    }

    /** 提交问答卡片的回答。归属校验先于卡片操作，避免跨工单猜 conversationId。 */
    public void replyElicitation(Long tenantId, Long workitemId, Long conversationId,
            String requestId, String action, String content) {
        replyElicitation(tenantId, workitemId, conversationId, requestId, action, content, null);
    }

    public void replyElicitation(Long tenantId, Long workitemId, Long conversationId,
            String requestId, String action, String content, Long respondingUserId) {
        verifyConversationBelongsToWorkitem(tenantId, workitemId, conversationId);
        elicitationService.reply(tenantId, conversationId, requestId, action, content, respondingUserId);
    }

    @Transactional
    public ClarificationConversationVO getOrCreateConversation(Long tenantId, Long workitemId, Long agentId) {
        AgentConversationDO existing = convDao.findLatestByBizRef(
                tenantId, CHANNEL, BIZ_REF_TYPE, workitemId, agentId);
        if (existing != null) {
            return getConversation(tenantId, workitemId, existing.getId());
        }
        return createConversation(tenantId, workitemId, agentId);
    }

    @Transactional
    public ClarificationConversationVO createConversation(Long tenantId, Long workitemId, Long agentId) {
        AgentDO agent = agentDao.findById(agentId);
        if (agent == null) {
            throw new KeyedIllegalArgumentException("conversation.agent_not_found", null, "agent not found");
        }
        Long onlineVersionId = requireOnlineVersion(agent);
        Long executorId = admissionService == null ? null
                : admissionService.selectNewConversation(tenantId, agentId, onlineVersionId, false);
        if (executorId == null) {
            executorId = executorRouter.select(tenantId, agentId, onlineVersionId, null);
        }

        AgentConversationDO conv = new AgentConversationDO();
        conv.setTenantId(tenantId);
        conv.setAgentId(agentId);
        conv.setAgentVersionId(agent.getOnlineVersionId());
        conv.setChannel(CHANNEL);
        conv.setBizRefType(BIZ_REF_TYPE);
        conv.setBizRefId(workitemId);
        conv.setChannelConversationId(UUID.randomUUID().toString());
        conv.setExecutorId(executorId);
        conv.setStatus("ACTIVE");
        // 新建的空会话没有对话记录：不写 last_turn_at，默认会话选择只认「最近对话过」的会话。
        convDao.insert(conv);
        if (executorId != null && admissionService != null) {
            admissionService.recordBinding(tenantId, agentId, executorId);
        }

        return toVO(conv, List.of());
    }

    @Transactional
    public void submitTurn(Long tenantId, Long workitemId, Long conversationId, Long userId,
            String content, String clientMessageId, List<Long> attachmentIds) {
        if (userId == null || userId <= 0) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        AgentConversationDO conv = convDao.findById(tenantId, conversationId);
        if (conv == null) {
            throw new KeyedIllegalArgumentException("conversation.not_found", null, "conversation not found");
        }
        if (!CHANNEL.equals(conv.getChannel()) || !BIZ_REF_TYPE.equals(conv.getBizRefType())
                || !workitemId.equals(conv.getBizRefId())) {
            throw new KeyedIllegalArgumentException("conversation.workitem_mismatch", null, "conversation does not belong to this workitem");
        }
        boolean hasAttachments = attachmentIds != null && !attachmentIds.isEmpty();
        if ((content == null || content.trim().isEmpty()) && !hasAttachments) {
            throw new BizException(ErrorCode.PARAM_INVALID);
        }
        // 带附件时必须能定位到唯一一条消息，否则重试会重复绑定/重复投递。
        if (hasAttachments && (clientMessageId == null || clientMessageId.isBlank())) {
            throw new BizException(ErrorCode.PARAM_INVALID);
        }
        String externalMsgId = "web-clarification:" + conversationId + ":"
                + (clientMessageId == null || clientMessageId.isBlank()
                        ? java.util.UUID.randomUUID().toString() : clientMessageId);
        AgentConversationTurnDO existing = turnDao.findByExternalMsgId(tenantId, externalMsgId);
        if (existing == null && clientMessageId != null && !clientMessageId.isBlank()) {
            AgentConversationTurnDO legacy = turnDao.findByExternalMsgId(
                    tenantId, "web-clarification:" + clientMessageId);
            if (legacy != null && conversationId.equals(legacy.getConversationId())) {
                existing = legacy;
            }
        }
        if (existing != null) {
            if (!conversationId.equals(existing.getConversationId())
                    || !userId.equals(existing.getSubmittedUserId())
                    || !"IN".equals(existing.getDirection())) {
                throw new BizException(ErrorCode.CONFLICT);
            }
            List<Long> unbound = attachmentService.verifyReplay(
                    tenantId, conversationId, userId, attachmentIds, existing.getId());
            // 重试时把上一笔可能未绑定成功的附件补绑到已落库的这条消息上（幂等）。
            attachmentService.bindToTurn(tenantId, conversationId, userId, unbound, existing.getId());
            return;
        }
        AgentDO agent = agentDao.findById(conv.getAgentId());
        Long executorId = requireDispatchableExecutor(tenantId, conv, agent);
        if (executorId != null && !executorId.equals(conv.getExecutorId())) {
            boolean firstBinding = conv.getExecutorId() == null;
            convDao.updateExecutor(tenantId, conversationId, executorId);
            if (firstBinding && admissionService != null) {
                admissionService.recordBinding(tenantId, conv.getAgentId(), executorId);
            }
        }
        List<Long> bindableIds = attachmentService.requireBindableIds(
                tenantId, conversationId, userId, attachmentIds);
        String normalizedContent = content == null || content.isBlank() ? "" : content;
        conversationService.submitTurn(tenantId, conv.getAgentId(), CHANNEL,
                conv.getChannelConversationId(), normalizedContent, externalMsgId, null, userId);
        AgentConversationTurnDO turn = turnDao.findByExternalMsgId(tenantId, externalMsgId);
        if (turn == null) {
            throw new IllegalStateException("clarification turn was not persisted");
        }
        // 用户消息落库即算一次对话：默认会话选择按 last_turn_at，不能等执行器 ack 或回复结束。
        convDao.updateLastTurnAt(tenantId, conversationId, new Date());
        // 与消息同事务绑定：绑定失败（附件被并发删除/发送）整笔回滚，避免消息已投递却丢附件。
        attachmentService.bindToTurn(tenantId, conversationId, userId, bindableIds, turn.getId());
    }

    public void cancelTurn(Long tenantId, Long workitemId, Long conversationId, Long turnId) {
        AgentConversationDO conv = convDao.findById(tenantId, conversationId);
        if (conv == null) {
            throw new KeyedIllegalArgumentException("conversation.not_found", null, "conversation not found");
        }
        if (!CHANNEL.equals(conv.getChannel()) || !BIZ_REF_TYPE.equals(conv.getBizRefType())
                || !workitemId.equals(conv.getBizRefId())) {
            throw new KeyedIllegalArgumentException("conversation.workitem_mismatch", null, "conversation does not belong to this workitem");
        }
        conversationService.requestTurnCancel(tenantId, conversationId, turnId);
    }

    @Transactional
    public void retryTurn(Long tenantId, Long workitemId, Long conversationId, Long turnId) {
        AgentConversationDO conv = convDao.findById(tenantId, conversationId);
        if (conv == null) {
            throw new KeyedIllegalArgumentException("conversation.not_found", null, "conversation not found");
        }
        if (!CHANNEL.equals(conv.getChannel()) || !BIZ_REF_TYPE.equals(conv.getBizRefType())
                || !workitemId.equals(conv.getBizRefId())) {
            throw new KeyedIllegalArgumentException("conversation.workitem_mismatch", null, "conversation does not belong to this workitem");
        }
        // 与发送同一口径先判执行器：离线时直接报错，不让轮次脱离 FAILED。
        requireDispatchableExecutor(tenantId, conv, agentDao.findById(conv.getAgentId()));
        conversationService.retryTurn(tenantId, conversationId, turnId);
    }

    private Long requireDispatchableExecutor(Long tenantId, AgentConversationDO conv, AgentDO agent) {
        Long onlineVersionId = requireOnlineVersion(agent);
        if (executorRouter.isManagedContinuation(conv)) {
            Long conversationVersionId = conv.getAgentVersionId() != null
                    ? conv.getAgentVersionId() : onlineVersionId;
            Long executorId = executorRouter.selectContinuation(conv, false);
            if (executorId == null && !executorRouter.canQueueOnOwner(tenantId, conv.getAgentId(),
                    conversationVersionId, conv.getExecutorId(), false)) {
                throw new BizException(ErrorCode.CLARIFICATION_EXECUTOR_OFFLINE);
            }
            return executorId;
        }
        if (conv.getExecutorId() != null) {
            // 会话硬绑自身执行器：在线但无剩余容量时入队，离线明确报错，不回落其他机器。
            Long executorId = executorRouter.selectStrict(tenantId, conv.getAgentId(),
                    onlineVersionId, conv.getExecutorId());
            if (executorId == null && !executorRouter.canQueueOnOwner(tenantId, conv.getAgentId(),
                    onlineVersionId, conv.getExecutorId(), false)) {
                throw new BizException(ErrorCode.CLARIFICATION_EXECUTOR_OFFLINE);
            }
            return executorId;
        }
        Long executorId = executorRouter.select(tenantId, conv.getAgentId(), onlineVersionId, null);
        if (executorId == null) {
            throw new BizException(ErrorCode.CLARIFICATION_EXECUTOR_OFFLINE);
        }
        return executorId;
    }

    private Long requireOnlineVersion(AgentDO agent) {
        if (agent == null || agent.getOnlineVersionId() == null) {
            throw new IllegalStateException("agent has no online version");
        }
        return agent.getOnlineVersionId();
    }

    private ClarificationConversationVO toVO(AgentConversationDO conv, List<ClarificationTurnVO> turns) {
        return toVO(conv, turns, null, List.of(), List.of());
    }

    private ClarificationConversationVO toVO(AgentConversationDO conv, List<ClarificationTurnVO> turns,
            AgentConversationTurnDO processing, List<ClarificationElicitationVO> pendingElicitations,
            List<ClarificationSlashCommandVO> availableCommands) {
        boolean executorOnline = executorOnlineQuietly(conv.getExecutorId());
        boolean streamingSupported = executorOnline
                && protocolFeatureQuietly(conv.getExecutorId(), "CONVERSATION_TURN_EVENT");
        boolean cancelSupported = executorOnline
                && protocolFeatureQuietly(conv.getExecutorId(), "CONVERSATION_TURN_CANCEL");
        // 离线时卡片提交必然失败（回答要下发帧），所以入口也不该亮出来。
        boolean acpInteractionSupported = executorOnline
                && protocolFeatureQuietly(conv.getExecutorId(),
                        "CONVERSATION_ACP_INTERACTION_V1");
        AgentDO agent = agentDao.findById(conv.getAgentId());
        return ClarificationConversationVO.builder()
                .id(conv.getId())
                .agentId(conv.getAgentId())
                .agentName(agent != null ? agent.getName() : null)
                .channelConversationId(conv.getChannelConversationId())
                .status(conv.getStatus())
                .executorOnline(executorOnline)
                .streamingSupported(streamingSupported)
                .cancelSupported(cancelSupported)
                .acpInteractionSupported(acpInteractionSupported)
                .cliSessionRef(conv.getCliSessionRef())
                .processingStatus(processing != null ? processing.getStatus() : null)
                .processingTurnId(processing != null ? processing.getId() : null)
                .lastTurnAt(conv.getLastTurnAt())
                .gmtCreate(conv.getGmtCreate())
                .turns(turns)
                .pendingElicitations(pendingElicitations)
                .availableCommands(availableCommands)
                .build();
    }

    /** 在线状态是辅助能力：查询失败按离线降级并留诊断日志，不阻断历史返回。 */
    private boolean executorOnlineQuietly(Long executorId) {
        if (executorId == null || runtimePresence == null) {
            return false;
        }
        try {
            return runtimePresence.isExecutorOnline(executorId);
        } catch (RuntimeException e) {
            log.warn("executor presence degraded executorId={}: {}", executorId, e.getMessage());
            return false;
        }
    }

    /** 协议能力协商同属辅助信息：失败按不支持降级，不阻断历史返回。 */
    private boolean protocolFeatureQuietly(Long executorId, String feature) {
        if (executorId == null || runtimePresence == null) {
            return false;
        }
        try {
            return runtimePresence.supportsProtocolFeature(executorId, feature);
        } catch (RuntimeException e) {
            log.warn("protocol feature degraded executorId={} feature={}: {}", executorId, feature,
                    e.getMessage());
            return false;
        }
    }
}
