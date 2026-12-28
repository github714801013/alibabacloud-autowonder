package com.aliyun.autowonder.conversation;

import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.json.JSONObject;
import com.aliyun.autowonder.json.Feature;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * ACP 问答卡片的生命周期：受理执行器上行事件、承接用户回答、轮次取消联动、
 * 30 分钟兜底过期。
 *
 * <p>回答、取消、过期三条路径会竞争同一次 PENDING → 终态的转移，全部经
 * {@link AgentConversationElicitationDao#settleIfPending} 收口，只有抢到转移
 * 的那个才产生后续副作用。系统过期只停止执行，不发送合成回答。
 *
 * <p>日志<b>严禁</b>打印 {@code answerJson} 与 {@code schemaJson}：两者承载
 * 用户填写的业务内容与 Agent 生成的问题正文，可能含敏感信息。
 */
@Service
public class ConversationElicitationService {

    private static final Logger log = LoggerFactory.getLogger(ConversationElicitationService.class);

    /** 卡片类事件的类型前缀，与 ConversationTurnEventService 的分派条件对应。 */
    public static final String EVENT_TYPE_PREFIX = "acp_elicitation";
    private static final String EVENT_OPENED = "acp_elicitation";
    private static final String EVENT_RESOLVED = "acp_elicitation_resolved";

    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_ANSWERED = "ANSWERED";
    private static final String STATUS_DECLINED = "DECLINED";
    private static final String STATUS_CANCELED = "CANCELED";
    private static final String STATUS_EXPIRED = "EXPIRED";

    private static final String ACTION_ACCEPT = "accept";
    private static final String ACTION_DECLINE = "decline";
    private static final String ACTION_CANCEL = "cancel";

    private static final String DEFAULT_MODE = "form";
    /** 与 agent_conversation_elicitation.message 的 VARCHAR(1024) 对齐。 */
    private static final int MAX_MESSAGE_LENGTH = 1024;

    private static final String TURN_STATUS_PROCESSING = "PROCESSING";

    @org.springframework.beans.factory.annotation.Autowired private com.aliyun.autowonder.dispatch.ManagedConversationReceiptService managedReceipts;
    private final AgentConversationElicitationDao elicitationDao;
    private final AgentConversationDao convDao;
    private final ConversationTransport transport;
    private final ConversationRuntimePresence runtimePresence;
    private final AgentConversationTurnDao turnDao;
    /** 用 setter 注入：ConversationTurnEventService 也持有本服务，构造器注入会成环。 */
    private ConversationBrowserEventPublisher browserEventPublisher;
    private ConversationAnswerDeliveryService answerDeliveryService;
    private ClarificationAnswerActorPolicy answerActorPolicy;
    private ApplicationEventPublisher events;
    private ConversationQuestionToolService questionTool;
    private long expiryCursor;
    @Autowired(required = false)
    public void setAnswerDeliveryService(ConversationAnswerDeliveryService service) { this.answerDeliveryService=service; }

    @Autowired(required = false)
    public void setQuestionTool(ConversationQuestionToolService questionTool) {
        this.questionTool = questionTool;
    }

    @Autowired(required = false)
    public void setAnswerActorPolicy(ClarificationAnswerActorPolicy answerActorPolicy) {
        this.answerActorPolicy = answerActorPolicy;
    }

    public ConversationElicitationService(AgentConversationElicitationDao elicitationDao,
            AgentConversationDao convDao, ConversationTransport transport,
            ConversationRuntimePresence runtimePresence, AgentConversationTurnDao turnDao) {
        this.elicitationDao = elicitationDao;
        this.convDao = convDao;
        this.transport = transport;
        this.runtimePresence = runtimePresence;
        this.turnDao = turnDao;
    }

    @Autowired(required = false)
    public void setBrowserEventPublisher(
            ConversationBrowserEventPublisher browserEventPublisher) {
        this.browserEventPublisher = browserEventPublisher;
    }

    @Autowired(required = false)
    public void setApplicationEventPublisher(ApplicationEventPublisher events) {
        this.events = events;
    }

    /**
     * 受理执行器上行的 {@code acp_elicitation*} 事件。
     *
     * <p>这里跑在事件热路径上：一条畸形事件不该中断整条事件流，因此所有解析
     * 与状态问题只记 warn 不抛。
     */
    @org.springframework.transaction.annotation.Transactional
    public String onEvent(long tenantId, long conversationId, long turnId, String eventType,
            String payload) {
        String requestId;
        JSONObject data;
        try {
            // 一次提问的多个题目整体存在 schema_json.requestedSchema.properties 这个 JSON
            // 对象里，表上没有 order/seq 列，题目顺序只存在于键序中。fastjson 默认用
            // HashMap 承载 JSONObject，落库前的 toJSONString 会把键序重排成哈希桶序，
            // 用户看到的题目就被打乱了，因此这里必须保序解析。
            JSONObject root = payload == null ? null
                    : JSON.parseObject(payload, Feature.OrderedField);
            data = root == null ? null : root.getJSONObject("data");
            requestId = data == null ? null : data.getString("requestId");
        } catch (RuntimeException e) {
            log.warn("acp elicitation event payload unparsable conversationId={} turnId={} type={}",
                    conversationId, turnId, eventType);
            return null;
        }
        if (requestId == null || requestId.isBlank()) {
            log.warn("acp elicitation event without requestId conversationId={} turnId={} type={}",
                    conversationId, turnId, eventType);
            return null;
        }
        if (EVENT_OPENED.equals(eventType)) {
            return openPending(tenantId, conversationId, turnId, requestId, data);
        } else if (EVENT_RESOLVED.equals(eventType)) {
            settleFromRuntime(tenantId, conversationId, requestId, data.getString("action"));
        } else {
            log.info("acp elicitation event type not handled conversationId={} type={}",
                    conversationId, eventType);
        }
        return null;
    }

    /** Non-action receipt can settle only the already committed question of this exact turn. */
    public void settleReceipt(long tenant,long conversation,long turn,String payload) {
        var root=JSON.parseObject(payload);var data=root==null?null:root.getJSONObject("data");
        String request=data==null?null:data.getString("requestId");
        var existing=request==null?null:elicitationDao.findByRequestId(tenant,conversation,request);
        if(existing==null || !Long.valueOf(turn).equals(existing.getTurnId()))throw new SecurityException("resolved receipt has no matching original question");
        onEvent(tenant,conversation,turn,EVENT_RESOLVED,payload);
    }

    private String openPending(long tenantId, long conversationId, long turnId, String requestId,
            JSONObject data) {
        AgentConversationElicitationDO record = new AgentConversationElicitationDO();
        record.setTenantId(tenantId);
        record.setConversationId(conversationId);
        record.setTurnId(turnId);
        record.setRequestId(requestId);
        String mode = data.getString("mode");
        record.setMode(mode == null || mode.isBlank() ? DEFAULT_MODE : mode);
        record.setMessage(truncateMessage(data.getString("message")));
        JSONObject requestedSchema = data.getJSONObject("requestedSchema");
        record.setSchemaJson(requestedSchema == null ? null : requestedSchema.toJSONString());
        record.setStatus(STATUS_PENDING);
        AgentConversationDO conv = convDao.findById(tenantId, conversationId);
        Long submittedUserId = null;
        {
            AgentConversationTurnDO turn = turnDao.findByConversationTurnForUpdate(tenantId, conversationId, turnId);
            if (turn != null) submittedUserId = turn.getSubmittedUserId();
            if (AgentConversationService.questionExpiryStop(turn) != null) record.setStatus(STATUS_CANCELED);
            if (turn != null && turn.getDispatchAttempt() != null && turn.getDispatchAttempt() > 0
                    && conv != null && conv.getExecutorId() != null) {
                if (data.getIntValue("answerProtocolVersion") == 1) record.setAnswerProtocolVersion(1);
                record.setDispatchAttempt(turn.getDispatchAttempt());
                record.setExecutorId(conv.getExecutorId());
            }
        }
        // 幂等靠 uk_conv_request 的 INSERT IGNORE，不在热路径上多一次查询。
        int inserted = elicitationDao.insertIfAbsent(record);
        if (managedReceipts != null) {
            managedReceipts.freezeQuestion(tenantId, conversationId, requestId, inserted == 1);
        }
        if (inserted == 1 && STATUS_PENDING.equals(record.getStatus())) {
            publishQuestionOpened(events, tenantId, conv, conversationId, turnId,
                    submittedUserId, requestId, record.getMessage());
        }
        if (STATUS_CANCELED.equals(record.getStatus())) {
            boolean settled = inserted == 1 || elicitationDao.settleIfPending(tenantId, conversationId,
                    requestId, STATUS_CANCELED, null) == 1;
            if (settled) afterCommit(() -> notifySystemStopped(List.of(record)));
        }
        log.info("acp elicitation opened conversationId={} turnId={} requestId={} mode={}",
                conversationId, turnId, requestId, record.getMode());
        return record.getStatus();
    }

    private void settleFromRuntime(long tenantId, long conversationId, String requestId,
            String action) {
        String status = terminalStatusOf(action);
        if (status == null) {
            log.warn("acp elicitation resolved with unknown action conversationId={} requestId={} action={}",
                    conversationId, requestId, action);
            return;
        }
        // answerJson 传 null：答案已由 reply() 落库，resolved 只是执行器的确认回声。
        // 已终态的记录抢不到这次转移，因此不会覆盖掉库里的答案。
        int settled = elicitationDao.settleIfPending(tenantId, conversationId, requestId, status, null);
        log.info("acp elicitation resolved conversationId={} requestId={} status={} settled={}",
                conversationId, requestId, status, settled);
    }

    /**
     * 用户提交回答。校验通过后先抢状态转移，抢到才下发帧。
     *
     * @param action accept 或 decline；cancel 是服务端内部的取消联动动作，不接受外部提交
     */
    public void reply(long tenantId, long conversationId, String requestId, String action,
            String answerJson) {
        reply(tenantId, conversationId, requestId, action, answerJson, null);
    }

    public void reply(long tenantId, long conversationId, String requestId, String action,
            String answerJson, Long respondingUserId) {
        AgentConversationElicitationDO record =
                elicitationDao.findByRequestId(tenantId, conversationId, requestId);
        if (record == null) {
            // findByRequestId 按 conversationId 收口，跨会话猜 requestId 走到这里。
            throw BizException.keyed(ErrorCode.NOT_FOUND, "conversation.elicitation_not_found",
                    new Object[]{requestId}, "elicitation not found in this conversation: " + requestId);
        }
        AgentConversationTurnDO origin = turnDao.findByConversationTurn(tenantId, conversationId, record.getTurnId());
        if (origin != null && origin.getSubmittedUserId() != null
                && !origin.getSubmittedUserId().equals(respondingUserId)
                && (answerActorPolicy == null
                        || !answerActorPolicy.mayAnswer(tenantId, conversationId, respondingUserId))) {
            throw BizException.keyed(ErrorCode.NO_PERMISSION, "conversation.actor_reply_forbidden", null,
                    "only the original message sender or the current work item owner may answer this question");
        }
        if (questionTool != null && ConversationQuestionToolService.isToolRequest(requestId)) {
            replyQuestionTool(tenantId, conversationId, record, action, answerJson);
            return;
        }
        if (Integer.valueOf(1).equals(record.getAnswerProtocolVersion()) && answerDeliveryService != null) {
            String normalized = normalizeReply(record.getSchemaJson(), action, answerJson);
            answerDeliveryService.submit(tenantId, conversationId, requestId, action, normalized);
            return;
        }
        if (!STATUS_PENDING.equals(record.getStatus())) {
            throw BizException.keyed(ErrorCode.CONFLICT, "conversation.elicitation_settled",
                    new Object[]{record.getStatus()}, "elicitation already settled: " + record.getStatus());
        }
        String normalizedAnswer = normalizeReply(record.getSchemaJson(), action, answerJson);
        AgentConversationDO conv = requireOnlineConversation(tenantId, conversationId);

        String status = ACTION_ACCEPT.equals(action) ? STATUS_ANSWERED : STATUS_DECLINED;
        int settled = legacyAnswerTransaction(() -> {
            requireProcessingTurn(tenantId, conversationId, record.getTurnId());
            return elicitationDao.settleIfPending(tenantId, conversationId, requestId, status, normalizedAnswer);
        });
        if (settled != 1) {
            // 过期任务或取消联动刚好先抢到，答案已无处可去。
            throw BizException.keyed(ErrorCode.CONFLICT, "conversation.elicitation_concurrent",
                    new Object[]{requestId}, "elicitation was settled concurrently: " + requestId);
        }
        try {
            transport.sendElicitationReply(conv, record.getTurnId(), requestId, action,
                    normalizedAnswer);
        } catch (RuntimeException e) {
            // 卡片已是终态而答案没送出去，不补偿回 PENDING 用户就再也无法重答。
            // 只回滚仍停在自己刚写下那个终态的记录，避免覆盖并发赢家。
            int restored = legacyAnswerTransaction(() -> {
                var current = turnDao.findByConversationTurnForUpdate(tenantId, conversationId, record.getTurnId());
                // The admitted human answer is history if a later stop won. Never reopen its request.
                if (AgentConversationService.questionExpiryStop(current) != null) return 0;
                return elicitationDao.restorePendingIfStatus(tenantId, conversationId, requestId, status);
            });
            log.warn("acp elicitation reply delivery failed, restored={} conversationId={} "
                    + "requestId={}: {}", restored, conversationId, requestId, e.getMessage());
            throw e;
        }
        log.info("acp elicitation replied conversationId={} turnId={} requestId={} action={}",
                conversationId, record.getTurnId(), requestId, action);
    }

    /**
     * 平台提问工具创建的卡片没有执行器侧挂起请求：抢到终态后只唤醒平台上的
     * 工具调用者，不发执行器帧。
     */
    private void replyQuestionTool(long tenantId, long conversationId,
            AgentConversationElicitationDO record, String action, String answerJson) {
        String requestId = record.getRequestId();
        if (!STATUS_PENDING.equals(record.getStatus())) {
            throw BizException.keyed(ErrorCode.CONFLICT, "conversation.elicitation_settled",
                    new Object[]{record.getStatus()}, "elicitation already settled: " + record.getStatus());
        }
        String normalizedAnswer = normalizeReply(record.getSchemaJson(), action, answerJson);
        String status = ACTION_ACCEPT.equals(action) ? STATUS_ANSWERED : STATUS_DECLINED;
        AgentConversationTurnDO turn = turnDao.findByConversationTurn(tenantId, conversationId,
                record.getTurnId());
        boolean turnInactive = turn == null || !TURN_STATUS_PROCESSING.equals(turn.getStatus())
                || AgentConversationService.questionExpiryStop(turn) != null;
        if (turnInactive || !questionTool.isAnswerWindowOpen(record)) {
            // 二次开发：轮次超时收口后答题卡仍保持 PENDING，迟到作答落库为终态；工具等待窗口
            // 已过但轮次尚未收口时不落终态，保持 PENDING 让 ACK 仍按超时收口，答案由前端
            // 409 兜底作为普通消息发出；上游同步时保留。
            if (!turnInactive) {
                throw BizException.keyed(ErrorCode.CONFLICT, "conversation.elicitation_turn_inactive",
                        new Object[]{String.valueOf(record.getTurnId())},
                        "question answer window closed; answer must be sent as a new message");
            }
            int settledLate = legacyAnswerTransaction(() -> elicitationDao.settleIfPending(
                    tenantId, conversationId, requestId, status, normalizedAnswer));
            if (settledLate != 1) {
                throw BizException.keyed(ErrorCode.CONFLICT, "conversation.elicitation_concurrent",
                        new Object[]{requestId}, "elicitation was settled concurrently: " + requestId);
            }
            throw BizException.keyed(ErrorCode.CONFLICT, "conversation.elicitation_turn_inactive",
                    new Object[]{String.valueOf(record.getTurnId())},
                    "elicitation turn is no longer processing; late answer saved");
        }
        int settled = legacyAnswerTransaction(() -> {
            requireProcessingTurn(tenantId, conversationId, record.getTurnId());
            return elicitationDao.settleIfPending(tenantId, conversationId, requestId, status, normalizedAnswer);
        });
        if (settled != 1) {
            throw BizException.keyed(ErrorCode.CONFLICT, "conversation.elicitation_concurrent",
                    new Object[]{requestId}, "elicitation was settled concurrently: " + requestId);
        }
        questionTool.publishAnswer(tenantId, conversationId, record.getTurnId(), requestId, status,
                normalizedAnswer);
        log.info("question tool replied conversationId={} turnId={} requestId={} action={}",
                conversationId, record.getTurnId(), requestId, action);
    }

    /** 平台提问卡只有工具等待窗口内才能被 IM 文本消费；窗口外交给普通消息开新轮次。 */
    boolean isAnswerWindowOpen(AgentConversationElicitationDO record) {
        return questionTool == null
                || !ConversationQuestionToolService.isToolRequest(record.getRequestId())
                || questionTool.isAnswerWindowOpen(record);
    }

    private org.springframework.transaction.support.TransactionTemplate legacyAnswerAdmission;

    @Autowired
    void configureLegacyAnswerTransaction(org.springframework.transaction.PlatformTransactionManager manager) {
        legacyAnswerAdmission = new org.springframework.transaction.support.TransactionTemplate(manager);
        legacyAnswerAdmission.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private int legacyAnswerTransaction(java.util.function.Supplier<Integer> action) {
        // The caller's authorization read may have a transaction; do not carry answer row locks
        // into legacy transport. Only admission and conditional compensation happen here.
        return legacyAnswerAdmission == null ? action.get() : legacyAnswerAdmission.execute(status -> action.get());
    }

    /**
     * 轮次已不在 PROCESSING 时执行器侧的挂起 JSON-RPC 请求早已消失，答案会进
     * 黑洞。必须在落终态前拦住，否则卡片变成 ANSWERED 而 Agent 永远收不到。
     */
    private void requireProcessingTurn(long tenantId, long conversationId, long turnId) {
        AgentConversationTurnDO turn = turnDao.findByConversationTurnForUpdate(tenantId, conversationId,
                turnId);
        if (turn == null || !TURN_STATUS_PROCESSING.equals(turn.getStatus())
                || AgentConversationService.questionExpiryStop(turn) != null) {
            throw BizException.keyed(ErrorCode.CONFLICT, "conversation.elicitation_turn_inactive",
                    new Object[]{String.valueOf(turnId)}, "elicitation turn is no longer processing: " + turnId);
        }
    }

    /**
     * 校验并归一化回答载荷。decline 一律不带答案 —— 用户点的是「跳过」，
     * 界面上残留的表单内容不该被当成答案交给 Agent。
     *
     * <p>accept 还要按卡片自身的 schema 兜底：只挡 required 的前端仍可能把部分
     * 答案当完整答案发上来，落终态前必须以声明字段复核，否则数字人拿着残卷继续执行。
     */
    private String normalizeReply(String schemaJson, String action, String answerJson) {
        if (ACTION_DECLINE.equals(action)) {
            return null;
        }
        if (!ACTION_ACCEPT.equals(action)) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "conversation.elicitation_action_unsupported",
                    new Object[]{action}, "unsupported elicitation action: " + action);
        }
        if (answerJson == null || answerJson.isBlank()) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "conversation.elicitation_answer_required", null, "elicitation answer is required");
        }
        // content 必须是 JSON 对象：帧构造要把它放进 content 键，数组、裸标量、
        // 字面量 null 都会在投递时炸掉，而那时卡片已经落成 ANSWERED 了。
        Object parsed;
        try {
            parsed = JSON.parse(answerJson);
        } catch (RuntimeException e) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "conversation.elicitation_answer_object", null, "elicitation answer must be a JSON object");
        }
        if (!(parsed instanceof JSONObject)) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "conversation.elicitation_answer_object", null, "elicitation answer must be a JSON object");
        }
        ElicitationAnswerValidator.validate(schemaJson, (JSONObject) parsed);
        return answerJson;
    }

    private AgentConversationDO requireOnlineConversation(long tenantId, long conversationId) {
        AgentConversationDO conv = convDao.findById(tenantId, conversationId);
        if (conv == null || conv.getExecutorId() == null
                || !runtimePresence.isExecutorOnline(conv.getExecutorId())) {
            // 先判在线再落终态：否则卡片变成 ANSWERED 而执行器永远收不到答案，
            // 用户既看不到进展也无法重答。
            throw new IllegalStateException("RUNTIME_OFFLINE");
        }
        return conv;
    }

    /**
     * 轮次取消前把该轮所有挂起卡片置 CANCELED，**只写库、不发副作用**。
     *
     * <p>拆成两步是因为调用方都在事务里：状态转移必须与轮次状态原子提交、可随
     * 事务回滚，而下发给执行器的 cancel 帧不可回滚 —— 若回滚了卡片却已把帧发
     * 出去，卡片回到 PENDING 而执行器侧 requestId 已取消，用户之后的回答会被
     * 服务端接受却永远投不进去。
     *
     * <p>返回真正抢到状态转移的记录，调用方须在**提交之后**用它调
     * {@link #notifyCanceled(List)}。
     */
    public List<AgentConversationElicitationDO> settlePendingForTurn(long tenantId,
            long conversationId, long turnId) {
        return settlePendingForTurn(tenantId, conversationId, turnId, STATUS_CANCELED);
    }

    /**
     * 轮次已终结但卡片仍要保留：把该轮执行器侧挂起卡置 EXPIRED，前端按超时卡片继续提供文本作答；
     * 平台提问卡保持 PENDING，由迟到作答链路转成新消息。
     *
     * <p>与 {@link #settlePendingForTurn} 一样只写库、不发副作用，调用方须在提交之后
     * 用 {@link #notifySystemStopped(List)} 唤醒工具等待线程并通知浏览器。
     */
    public List<AgentConversationElicitationDO> expirePendingForTurn(long tenantId,
            long conversationId, long turnId) {
        return settlePendingForTurn(tenantId, conversationId, turnId, STATUS_EXPIRED);
    }

    private List<AgentConversationElicitationDO> settlePendingForTurn(long tenantId,
            long conversationId, long turnId, String status) {
        turnDao.findByConversationTurnForUpdate(tenantId, conversationId, turnId);
        elicitationDao.closeAnswerDeliveriesForTurn(tenantId, conversationId, turnId);
        List<AgentConversationElicitationDO> settled = new ArrayList<>();
        for (AgentConversationElicitationDO record : elicitationDao.listPendingByTurn(tenantId, turnId)) {
            // 二次开发：超时收口不关闭平台提问卡，保持 PENDING 供用户稍后作答；
            // 只唤醒仍在等待的工具调用（不推浏览器终态），上游同步时保留。
            if (STATUS_EXPIRED.equals(status)
                    && ConversationQuestionToolService.isToolRequest(record.getRequestId())) {
                afterCommit(() -> wakeQuestionTool(record, STATUS_EXPIRED));
                continue;
            }
            if (elicitationDao.settleIfPending(record.getTenantId(), record.getConversationId(),
                    record.getRequestId(), status, null) == 1) {
                record.setStatus(status);
                settled.add(record);
            }
            // 抢不到说明用户刚好同时作答，答案已下发，不能再发一个矛盾的动作。
        }
        return settled;
    }

    /** 发出 {@link #settlePendingForTurn} 攒下的副作用。必须在事务提交之后调用。 */
    public void notifyCanceled(List<AgentConversationElicitationDO> settled) {
        for (AgentConversationElicitationDO record : settled) {
            if (!wakeQuestionTool(record, STATUS_CANCELED)) {
                notifyRuntimeBestEffort(record, ACTION_CANCEL, STATUS_CANCELED);
            }
            notifyBrowserBestEffort(record, ACTION_CANCEL, STATUS_CANCELED);
        }
    }

    /**
     * 工具创建的卡片没有执行器侧挂起请求：唤醒平台上的工具调用即可，返回 true
     * 表示已接管，调用方不要再发执行器帧。
     */
    private boolean wakeQuestionTool(AgentConversationElicitationDO record, String status) {
        if (questionTool == null || !ConversationQuestionToolService.isToolRequest(record.getRequestId())) {
            return false;
        }
        questionTool.wake(record.getConversationId(), record.getRequestId(), status,
                record.getAnswerJson());
        return true;
    }

    /** System expiry stops the execution; it never fabricates an ACP answer. */
    public synchronized void expirePending(Date cutoff, int limit) {
        int boundedLimit = Math.max(1, limit);
        var page = elicitationDao.listPendingOlderThan(cutoff, expiryCursor, boundedLimit);
        for (var record : page) {
            // Advance even for permanently unprovable identities or transient per-row failures.
            expiryCursor = record.getId();
            try {
                if (answerDeliveryService != null) answerDeliveryService.expireQuestion(record, cutoff);
            } catch (RuntimeException e) {
                log.warn("question expiry deferred conversationId={} turnId={}", record.getConversationId(), record.getTurnId(), e);
            }
        }
        if (page.size() < boundedLimit) expiryCursor = 0;
    }

    /** Caller holds conversation coordination, then the current turn row lock. */
    List<AgentConversationElicitationDO> expireForAttempt(AgentConversationElicitationDO candidate,
            Date cutoff, AgentConversationTurnDO turn, AgentConversationDO conv) {
        var row = elicitationDao.findByRequestIdForUpdate(candidate.getTenantId(),
                candidate.getConversationId(), candidate.getRequestId());
        if (row == null || !STATUS_PENDING.equals(row.getStatus()) || row.getGmtCreate() == null
                || !row.getGmtCreate().before(cutoff)
                || !java.util.Objects.equals(row.getTurnId(), turn.getId())
                || !java.util.Objects.equals(row.getDispatchAttempt(), candidate.getDispatchAttempt())
                || !java.util.Objects.equals(row.getExecutorId(), candidate.getExecutorId())) return List.of();
        if (row.getDispatchAttempt() == null && row.getExecutorId() == null) {
            // Old legacy rows have no identity. Missing timestamps prove nothing.
            // TIMESTAMP precision is seconds, so equal seconds remain a valid first dispatch.
            if (turn.getLastDispatchAt() == null
                    || turn.getLastDispatchAt().getTime() / 1000 > row.getGmtCreate().getTime() / 1000) return List.of();
        } else if (!java.util.Objects.equals(row.getDispatchAttempt(), turn.getDispatchAttempt())
                || !java.util.Objects.equals(row.getExecutorId(), conv.getExecutorId())) return List.of();
        // 二次开发：兜底停止轮次时不结算卡片，保持 PENDING 供用户稍后作答；
        // 返回命中记录仅用于调用方判断是否继续停止轮次；上游同步时保留。
        return List.of(row);
    }

    private void afterCommit(Runnable effect) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                && org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { effect.run(); }
                    });
        } else effect.run();
    }

    void notifySystemStopped(List<AgentConversationElicitationDO> settled) {
        for (var row : settled) {
            wakeQuestionTool(row,
                    STATUS_EXPIRED.equals(row.getStatus()) ? STATUS_EXPIRED : STATUS_CANCELED);
            notifyBrowserBestEffort(row, ACTION_CANCEL,
                    STATUS_EXPIRED.equals(row.getStatus()) ? STATUS_EXPIRED : STATUS_CANCELED, true);
        }
    }

    /**
     * 卡片进终态时向浏览器推一条 {@code acp_elicitation_resolved}。
     *
     * <p>不推的话执行器离线或超时后前端卡片永远停在未解决态：用户既看不到卡片
     * 已失效，也会继续对着一个没人接收答案的表单填内容。
     *
     * <p>与执行器帧一样是 best-effort：状态已落库，推送失败不该让剩下的卡片
     * 和后续的取消 / 过期流程停摆。
     */
    private void notifyBrowserBestEffort(AgentConversationElicitationDO record, String action,
            String status) {
        notifyBrowserBestEffort(record, action, status, false);
    }

    private void notifyBrowserBestEffort(AgentConversationElicitationDO record, String action,
            String status, boolean committed) {
        if (browserEventPublisher == null) {
            return;
        }
        JSONObject data = new JSONObject();
        data.put("requestId", record.getRequestId());
        data.put("action", action);
        data.put("status", status);
        JSONObject payload = new JSONObject();
        payload.put("type", EVENT_RESOLVED);
        payload.put("data", data);
        try {
            if (committed) {
                browserEventPublisher.publishCommittedServerEvent(record.getTenantId(),
                        record.getConversationId(), record.getTurnId(), EVENT_RESOLVED, payload.toJSONString());
            } else {
                browserEventPublisher.publishServerEvent(record.getTenantId(),
                        record.getConversationId(), record.getTurnId(), EVENT_RESOLVED, payload.toJSONString());
            }
        } catch (RuntimeException e) {
            log.warn("acp elicitation {} browser push failed conversationId={} requestId={}: {}",
                    status, record.getConversationId(), record.getRequestId(), e.getMessage());
        }
    }

    /**
     * 批量路径的投递是 best-effort：状态已落终态，一张卡片投递失败不该让
     * 剩下的卡片和后续的取消 / 过期流程停摆。执行器侧另有 30 分钟超时兜底。
     */
    private void notifyRuntimeBestEffort(AgentConversationElicitationDO record, String action,
            String status) {
        AgentConversationDO conv = convDao.findById(record.getTenantId(),
                record.getConversationId());
        if (conv == null || conv.getExecutorId() == null) {
            log.info("acp elicitation {} not delivered: conversation or executor gone "
                            + "conversationId={} requestId={}",
                    status, record.getConversationId(), record.getRequestId());
            return;
        }
        try {
            transport.sendElicitationReply(conv, record.getTurnId(), record.getRequestId(),
                    action, null);
            log.info("acp elicitation {} delivered conversationId={} turnId={} requestId={}",
                    status, record.getConversationId(), record.getTurnId(), record.getRequestId());
        } catch (RuntimeException e) {
            log.warn("acp elicitation {} delivery failed conversationId={} requestId={}: {}",
                    status, record.getConversationId(), record.getRequestId(), e.getMessage());
        }
    }

    /** 供会话详情回显未解决卡片，浏览器刷新后据此恢复卡片。 */
    public List<AgentConversationElicitationDO> listPending(long tenantId, long conversationId) {
        return elicitationDao.listPendingByConversation(tenantId, conversationId);
    }

    public List<AgentConversationElicitationDO> listQuestionHistory(long tenantId, long conversationId) {
        return elicitationDao.listQuestionHistory(tenantId, conversationId);
    }
    public List<AgentConversationElicitationDO> listActiveAnswerDeliveryStatuses(long tenantId, long conversationId) {
        return elicitationDao.listActiveAnswerDeliveryStatuses(tenantId, conversationId);
    }
    public ConversationQuestionHistory.Page questionPage(long tenantId, long conversationId, long turnId,
            Long beforeId, Long afterId) {
        return ConversationQuestionHistory.page(elicitationDao, tenantId, conversationId, turnId, beforeId, afterId);
    }
    public ConversationQuestionHistory.Segment questionContent(long tenantId, long conversationId, long turnId,
            long id, String cursor) {
        return ConversationQuestionHistory.content(elicitationDao, tenantId, conversationId, turnId, id, cursor);
    }

    public List<AgentConversationElicitationDO> listAnswerDeliveries(long tenantId, long conversationId) {
        return elicitationDao.listAnswerDeliveries(tenantId, conversationId);
    }

    private String terminalStatusOf(String action) {
        if (ACTION_ACCEPT.equals(action)) {
            return STATUS_ANSWERED;
        }
        if (ACTION_DECLINE.equals(action)) {
            return STATUS_DECLINED;
        }
        if (ACTION_CANCEL.equals(action)) {
            return STATUS_CANCELED;
        }
        return null;
    }

    private String truncateMessage(String message) {
        if (message == null || message.length() <= MAX_MESSAGE_LENGTH) {
            return message;
        }
        return message.substring(0, MAX_MESSAGE_LENGTH);
    }

    /** 工单澄清会话出现新卡时发布待回答事件；非澄清会话或无发布器时静默跳过。 */
    static void publishQuestionOpened(ApplicationEventPublisher events, long tenantId,
            AgentConversationDO conv, long conversationId, long turnId, Long submittedUserId,
            String requestId, String message) {
        if (events == null || conv == null
                || !WorkitemClarificationConversationService.CHANNEL.equals(conv.getChannel())
                || !WorkitemClarificationConversationService.BIZ_REF_TYPE.equals(conv.getBizRefType())
                || conv.getBizRefId() == null) {
            return;
        }
        events.publishEvent(new WorkitemClarificationQuestionOpened(tenantId, conv.getBizRefId(),
                conversationId, conv.getAgentId(), turnId, submittedUserId, requestId, message));
    }

    /** 工单需求澄清对话中出现待人工回答的问题，通知监听器据此推送待决策提醒。 */
    public record WorkitemClarificationQuestionOpened(long tenantId, long workitemId, long conversationId,
            Long agentId, long turnId, Long submittedUserId, String requestId, String message) {}
}
