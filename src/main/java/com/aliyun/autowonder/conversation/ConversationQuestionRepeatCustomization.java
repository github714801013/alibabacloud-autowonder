package com.aliyun.autowonder.conversation;

import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.json.JSONObject;
import com.aliyun.autowonder.mcp.McpAccessTokenService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 二次开发：同一会话在超时重试或新一轮追问时不重复出同一张澄清卡。
 *
 * <p>上游工具等待超时只返回 expired，模型会再次提问，平台随即生成第二张同题卡片，
 * 用户因此被要求回答两遍；重试还可能落到新 turn，上一轮的真实答案对当前轮不可见。
 * 这里在工具入口前按会话默认 30 分钟窗口（复用 elicitation.timeout-minutes）回看平台提问卡：首题标题与题数硬门控，题干全等
 * 或首题选项 label 多重集相等时命中；已答优先回放答案，其次回放终态，当前轮仍有同题
 * 待答卡或未命中则交回上游。上游代码不引用本类，移除时删除本包新增文件即可。
 */
@Aspect
@Component
@Order(1)
public class ConversationQuestionRepeatCustomization {

    private static final Logger log =
            LoggerFactory.getLogger(ConversationQuestionRepeatCustomization.class);
    private static final Set<String> REPLAYABLE =
            Set.of("ANSWERED", "DECLINED", "EXPIRED", "CANCELED");
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_ANSWERED = "ANSWERED";
    private static final String STATUS_EXPIRED = "EXPIRED";
    private static final int LOOKBACK_LIMIT = 50;

    private final ConversationQuestionRepeatDao repeatDao;

    /** 与回答投递共用同一超时配置，不新增配置键。 */
    @Value("${autowonder.conversation.elicitation.timeout-minutes:30}")
    private int windowMinutes = 30;

    public ConversationQuestionRepeatCustomization(ConversationQuestionRepeatDao repeatDao) {
        this.repeatDao = repeatDao;
    }

    /** 命中会话窗口内同题卡片时回放终态，否则放行到上游；查询失败按上游原行为继续。 */
    @Around("execution(* com.aliyun.autowonder.conversation.ConversationQuestionToolService.ask(..))")
    public Object reuseSettledCard(ProceedingJoinPoint joinPoint) throws Throwable {
        Object[] args = joinPoint.getArgs();
        if (args.length != 2 || !(args[0] instanceof McpAccessTokenService.Principal principal)
                || !(args[1] instanceof Map<?, ?> toolArgs)) {
            return joinPoint.proceed();
        }
        if (!(joinPoint.getTarget() instanceof ConversationQuestionToolService service)
                || !service.isAvailable(principal)) {
            return joinPoint.proceed();
        }
        McpAccessTokenService.ExecutionScope scope = principal.executionScope();
        Signature signal = signatureOfArgs(toolArgs);
        if (scope == null || signal == null) {
            return joinPoint.proceed();
        }
        Date cutoff = new Date(System.currentTimeMillis() - Math.max(1, windowMinutes) * 60_000L);
        List<AgentConversationElicitationDO> cards;
        try {
            cards = repeatDao.listToolCardsSince(principal.workspaceId(), scope.conversationId(),
                    ConversationQuestionToolService.REQUEST_ID_PREFIX, cutoff, LOOKBACK_LIMIT);
        } catch (RuntimeException e) {
            log.warn("question repeat lookup failed conversationId={} turnId={}: {}",
                    scope.conversationId(), scope.turnId(), e.getMessage());
            return joinPoint.proceed();
        }
        if (cards == null || cards.isEmpty()) {
            return joinPoint.proceed();
        }
        AgentConversationElicitationDO currentTurnPending = null;
        AgentConversationElicitationDO answered = null;
        JSONObject answeredPayload = null;
        String answeredMatch = null;
        AgentConversationElicitationDO fallbackCard = null;
        String fallbackMatch = null;
        for (AgentConversationElicitationDO card : cards) {
            if (card.getGmtCreate() == null || card.getGmtCreate().before(cutoff)) {
                continue;
            }
            String match = matchOf(signal, card.getSchemaJson());
            if (match == null) {
                continue;
            }
            String status = card.getStatus();
            if (STATUS_PENDING.equals(status)) {
                if (card.getTurnId() != null && card.getTurnId() == scope.turnId()) {
                    if (currentTurnPending == null) {
                        currentTurnPending = card;
                    }
                } else if (fallbackCard == null) {
                    // 二次开发：轮次已结束仍保持 PENDING 的卡片视为已超时，回放 expired
                    // 而非新建重复卡片；上游同步时保留。
                    fallbackCard = card;
                    fallbackMatch = match;
                }
                continue;
            }
            if (!REPLAYABLE.contains(status)) {
                continue;
            }
            if (STATUS_ANSWERED.equals(status)) {
                JSONObject answers = answerObject(card.getAnswerJson());
                if (answers != null && answered == null) {
                    answered = card;
                    answeredPayload = answers;
                    answeredMatch = match;
                }
                continue;
            }
            if (fallbackCard == null) {
                fallbackCard = card;
                fallbackMatch = match;
            }
        }
        if (currentTurnPending != null) {
            if (service.isAnswerWindowOpen(currentTurnPending)) {
                // 工具仍在等待：交回上游按「同轮已有待答卡」拒绝重复提问，不提前回放超时。
                return joinPoint.proceed();
            }
            // 二次开发：同轮待答卡的工具等待已到期，回放 expired，不新建重复卡片；
            // 上游同步时保留。
            return payload(STATUS_EXPIRED, null);
        }
        if (answered != null) {
            logReuse(scope, answered, answeredMatch, answered.getStatus());
            return payload(answered.getStatus(), answeredPayload);
        }
        if (fallbackCard != null) {
            String fallbackStatus = STATUS_PENDING.equals(fallbackCard.getStatus())
                    ? STATUS_EXPIRED : fallbackCard.getStatus();
            logReuse(scope, fallbackCard, fallbackMatch, fallbackStatus);
            return payload(fallbackStatus, null);
        }
        return joinPoint.proceed();
    }

    private static void logReuse(McpAccessTokenService.ExecutionScope scope,
            AgentConversationElicitationDO card, String match, String status) {
        log.info("question already asked, reuse conversationId={} turnId={} requestId={} status={} "
                        + "match={}", scope.conversationId(), scope.turnId(), card.getRequestId(),
                status, match);
    }

    private static Map<String, Object> payload(String status, JSONObject answers) {
        JSONObject out = new JSONObject();
        out.put("status", status.toLowerCase(Locale.ROOT));
        if (answers != null) {
            out.put("answers", answers);
        }
        return out;
    }

    // shortcut: 同首题 header、同题数且同题干（或同首题选项 label）的另一轮追问会被当作重复；默认 30 分钟窗口限制影响面，必要时收紧签名或缩短窗口。
    private static String matchOf(Signature signal, String schemaJson) {
        if (schemaJson == null || schemaJson.isBlank()) {
            return null;
        }
        try {
            JSONObject root = JSON.parseObject(schemaJson);
            JSONObject properties = root == null ? null : root.getJSONObject("properties");
            if (properties == null || properties.getJSONObject("q1") == null
                    || properties.containsKey("q" + (signal.questions.size() + 1))) {
                return null;
            }
            List<JSONObject> fields = new ArrayList<>();
            for (int i = 1; i <= signal.questions.size(); i++) {
                JSONObject field = properties.getJSONObject("q" + i);
                if (field == null) {
                    return null;
                }
                fields.add(field);
            }
            if (!normalize(fields.get(0).getString("title")).equals(signal.header)) {
                return null;
            }
            List<String> texts = new ArrayList<>();
            for (JSONObject field : fields) {
                texts.add(normalize(firstLine(field.getString("description"))));
            }
            if (texts.equals(signal.questions)) {
                return "questions";
            }
            if (!signal.firstLabels.isEmpty()) {
                List<String> schemaLabels = labelsOfSchema(fields.get(0));
                if (!schemaLabels.isEmpty()
                        && sorted(schemaLabels).equals(sorted(signal.firstLabels))) {
                    return "options";
                }
            }
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Signature signatureOfArgs(Map<?, ?> toolArgs) {
        Object raw = toolArgs.get("questions");
        if (!(raw instanceof List<?> questions) || questions.isEmpty()) {
            return null;
        }
        String header = "";
        List<String> texts = new ArrayList<>();
        List<String> firstLabels = List.of();
        for (int i = 0; i < questions.size(); i++) {
            if (!(questions.get(i) instanceof Map<?, ?> question)) {
                return null;
            }
            texts.add(normalize(question.get("question")));
            if (i == 0) {
                header = normalize(question.get("header"));
                firstLabels = labelsOfArgs(question.get("options"));
            }
        }
        return new Signature(header, texts, firstLabels);
    }

    private static List<String> labelsOfArgs(Object rawOptions) {
        return labelsOf(rawOptions, "label");
    }

    private static List<String> labelsOfSchema(JSONObject first) {
        Object rawOptions = first.get("oneOf");
        if (!(rawOptions instanceof List<?>)) {
            Object items = first.get("items");
            rawOptions = items instanceof Map<?, ?> map ? map.get("anyOf") : null;
        }
        return labelsOf(rawOptions, "const");
    }

    /** 取选项 label；任一缺失或空白时整体视为无效，避免半截多重集误命中。 */
    private static List<String> labelsOf(Object rawOptions, String key) {
        if (!(rawOptions instanceof List<?> options) || options.isEmpty()) {
            return List.of();
        }
        List<String> labels = new ArrayList<>();
        for (Object option : options) {
            Object label = option instanceof Map<?, ?> map ? map.get(key) : null;
            if (label == null || String.valueOf(label).isBlank()) {
                return List.of();
            }
            labels.add(normalize(label));
        }
        return labels;
    }

    private static JSONObject answerObject(String answerJson) {
        if (answerJson == null || answerJson.isBlank()) {
            return null;
        }
        try {
            return JSON.parseObject(answerJson);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static List<String> sorted(List<String> values) {
        List<String> copy = new ArrayList<>(values);
        copy.sort(String::compareTo);
        return copy;
    }

    private static String firstLine(String value) {
        if (value == null) {
            return "";
        }
        int end = value.indexOf('\n');
        return end < 0 ? value : value.substring(0, end);
    }

    private static String normalize(Object value) {
        return value == null ? "" : String.valueOf(value).replaceAll("\\s+", " ").trim();
    }

    /** 入参侧签名：首题 header + 全部题干 + 首题选项 label。 */
    private static final class Signature {
        private final String header;
        private final List<String> questions;
        private final List<String> firstLabels;

        private Signature(String header, List<String> questions, List<String> firstLabels) {
            this.header = header;
            this.questions = questions;
            this.firstLabels = firstLabels;
        }
    }
}
