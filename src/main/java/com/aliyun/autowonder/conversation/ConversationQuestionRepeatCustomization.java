package com.aliyun.autowonder.conversation;

import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.json.JSONObject;
import com.aliyun.autowonder.mcp.McpAccessTokenService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 二次开发：同一轮次内不重复出同一张澄清卡。
 *
 * <p>上游工具等待超时只返回 expired，模型会再次提问，平台随即生成第二张同题卡片，
 * 用户因此被要求回答两遍。这里在工具入口前按首题标题与选项标签匹配本轮已出卡片：
 * 已答直接回放答案，已过期、取消或拒绝直接回放终态；仍在等待或未命中则交回上游。
 * 上游代码不引用本类，移除时删除本包新增文件即可。
 */
@Aspect
@Component
@Order(1)
public class ConversationQuestionRepeatCustomization {

    private static final Logger log =
            LoggerFactory.getLogger(ConversationQuestionRepeatCustomization.class);
    private static final Set<String> REPLAYABLE =
            Set.of("ANSWERED", "DECLINED", "EXPIRED", "CANCELED");

    private final ConversationQuestionRepeatDao repeatDao;

    public ConversationQuestionRepeatCustomization(ConversationQuestionRepeatDao repeatDao) {
        this.repeatDao = repeatDao;
    }

    /** 命中本轮已出卡片时回放终态，否则放行到上游；查询失败按上游原行为继续。 */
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
        String fingerprint = fingerprintOfArgs(toolArgs);
        if (scope == null || fingerprint == null) {
            return joinPoint.proceed();
        }
        List<AgentConversationElicitationDO> cards;
        try {
            cards = repeatDao.listToolCardsByTurn(principal.workspaceId(), scope.conversationId(),
                    scope.turnId(), ConversationQuestionToolService.REQUEST_ID_PREFIX);
        } catch (RuntimeException e) {
            log.warn("question repeat lookup failed conversationId={} turnId={}: {}",
                    scope.conversationId(), scope.turnId(), e.getMessage());
            return joinPoint.proceed();
        }
        if (cards != null) {
            for (AgentConversationElicitationDO card : cards) {
                if (!fingerprint.equals(fingerprintOfSchema(card.getSchemaJson()))) {
                    continue;
                }
                if (card.getStatus() == null || !REPLAYABLE.contains(card.getStatus())) {
                    // shortcut: 最新同指纹卡不可回放时直接放行；依赖上游「同一会话仅一个待答问题」，放宽后旧已答卡可能漏回放。
                    break;
                }
                log.info("question already asked in turn, reuse conversationId={} turnId={} "
                                + "requestId={} status={}", scope.conversationId(), scope.turnId(),
                        card.getRequestId(), card.getStatus());
                return payload(card.getStatus(), card.getAnswerJson());
            }
        }
        return joinPoint.proceed();
    }

    private static Map<String, Object> payload(String status, String answerJson) {
        JSONObject out = new JSONObject();
        out.put("status", status.toLowerCase(Locale.ROOT));
        if (answerJson != null && !answerJson.isBlank()) {
            out.put("answers", JSON.parseObject(answerJson));
        }
        return out;
    }

    // shortcut: 只按首题标题与选项比对，首题相同而后续问题不同会被当作重复；若需要同轮追问同一首题，改为全量指纹并接受题干措辞漂移。
    private static String fingerprintOfArgs(Map<?, ?> toolArgs) {
        Object raw = toolArgs.get("questions");
        if (!(raw instanceof List<?> questions) || questions.isEmpty()
                || !(questions.get(0) instanceof Map<?, ?> first)) {
            return null;
        }
        Object rawOptions = first.get("options");
        if (!(rawOptions instanceof List<?> options) || options.isEmpty()) {
            return null;
        }
        List<String> labels = new ArrayList<>();
        for (Object option : options) {
            Object label = option instanceof Map<?, ?> map ? map.get("label") : null;
            if (label == null) {
                return null;
            }
            labels.add(String.valueOf(label));
        }
        return fingerprint(first.get("header"), labels);
    }

    private static String fingerprintOfSchema(String schemaJson) {
        if (schemaJson == null || schemaJson.isBlank()) {
            return null;
        }
        JSONObject root;
        try {
            root = JSON.parseObject(schemaJson);
        } catch (RuntimeException e) {
            return null;
        }
        JSONObject properties = root == null ? null : root.getJSONObject("properties");
        JSONObject first = properties == null ? null : properties.getJSONObject("q1");
        if (first == null) {
            return null;
        }
        Object rawOptions = first.get("oneOf");
        if (!(rawOptions instanceof List<?>)) {
            Object items = first.get("items");
            rawOptions = items instanceof Map<?, ?> map ? map.get("anyOf") : null;
        }
        if (!(rawOptions instanceof List<?> options) || options.isEmpty()) {
            return null;
        }
        List<String> labels = new ArrayList<>();
        for (Object option : options) {
            Object label = option instanceof Map<?, ?> map ? map.get("const") : null;
            if (label == null) {
                return null;
            }
            labels.add(String.valueOf(label));
        }
        return fingerprint(first.getString("title"), labels);
    }

    private static String fingerprint(Object header, List<String> labels) {
        StringBuilder builder = new StringBuilder(normalize(header));
        for (String label : labels) {
            builder.append('\u0001').append(normalize(label));
        }
        return builder.toString();
    }

    private static String normalize(Object value) {
        return value == null ? "" : String.valueOf(value).replaceAll("\\s+", " ").trim();
    }
}
