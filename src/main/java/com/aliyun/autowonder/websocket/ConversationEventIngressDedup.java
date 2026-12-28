package com.aliyun.autowonder.websocket;

import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.json.JSONObject;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

import java.util.concurrent.TimeUnit;

/**
 * 会话事件帧入口去重：执行器按 outbox 重发未回执帧时，同一事件只允许一个实例进入单轮串行队列，
 * 避免重复帧先于唯一事件数达到队列上限触发 1013 关闭。
 */
class ConversationEventIngressDedup {

    /** ENQUEUE 首次到达须入队；IN_FLIGHT 处理中静默丢弃；DONE 已处理完成，直接回执并丢弃。 */
    enum Verdict {
        ENQUEUE, IN_FLIGHT, DONE
    }

    record Key(long tenantId, long turnId, int dispatchAttempt, long eventSeq, int chunkIndex) {
    }

    record StatusKey(long tenantId, long conversationId, long turnId, int dispatchAttempt, long executorId) {
    }

    private final Cache<Key, Boolean> accepted = CacheBuilder.newBuilder()
            .maximumSize(200_000L)
            .expireAfterWrite(15L, TimeUnit.MINUTES)
            .build();

    /** 记录每个轮次最近一次已处理的单分片 status payload，用于跳过无落库副作用的重复帧。 */
    private final Cache<StatusKey, String> latestStatusPayloads = CacheBuilder.newBuilder()
            .maximumSize(50_000L)
            .expireAfterWrite(15L, TimeUnit.MINUTES)
            .build();

    /** 缺少去重字段或无有效 dispatchAttempt 的旧协议帧返回 null，不做入口去重。 */
    static Key keyOf(long tenantId, JSONObject frame) {
        if (tenantId <= 0 || frame == null
                || !frame.containsKey("turnId")
                || !frame.containsKey("eventSeq")
                || !frame.containsKey("chunkIndex")) {
            return null;
        }
        int dispatchAttempt = frame.getIntValue("dispatchAttempt");
        if (dispatchAttempt <= 0) {
            return null;
        }
        return new Key(tenantId, frame.getLongValue("turnId"), dispatchAttempt,
                frame.getLongValue("eventSeq"), frame.getIntValue("chunkIndex"));
    }

    /** 原子占位：首次到达获得处理资格，重复到达按处理中或已完成区分。 */
    Verdict claim(Key key) {
        Boolean finished = accepted.asMap().putIfAbsent(key, Boolean.FALSE);
        if (finished == null) {
            return Verdict.ENQUEUE;
        }
        return Boolean.TRUE.equals(finished) ? Verdict.DONE : Verdict.IN_FLIGHT;
    }

    /** 处理成功并已回执后标记完成，后续重发帧直接回执并丢弃。 */
    void finish(Key key) {
        accepted.put(key, Boolean.TRUE);
    }

    /** 帧未成功处理即被丢弃时撤销占位，允许执行器重投后重新入队。 */
    void abandon(Key key) {
        accepted.asMap().remove(key, Boolean.FALSE);
    }

    /** 字段不全或缺少有效 dispatchAttempt 时返回 null，回退原有可靠路径。 */
    static StatusKey statusKeyOf(long tenantId, long conversationId, long turnId,
            int dispatchAttempt, long executorId) {
        if (tenantId <= 0 || conversationId <= 0 || turnId <= 0
                || dispatchAttempt <= 0 || executorId <= 0) {
            return null;
        }
        return new StatusKey(tenantId, conversationId, turnId, dispatchAttempt, executorId);
    }

    /** 仅精确匹配最近已处理 payload；负载变化必须走可靠落库路径。 */
    boolean isDuplicateStatus(StatusKey key, String payloadFragment) {
        if (key == null || payloadFragment == null) {
            return false;
        }
        String latest = latestStatusPayloads.getIfPresent(key);
        return latest != null && latest.equals(payloadFragment);
    }

    /** 单分片且含有效 status 字段才缓存；多分片、缺字段或非法 JSON 必须失效旧缓存。 */
    void rememberStatus(StatusKey key, String payloadFragment, boolean singleChunk) {
        if (key == null) {
            return;
        }
        if (singleChunk && hasStatus(payloadFragment)) {
            latestStatusPayloads.put(key, payloadFragment);
        } else {
            latestStatusPayloads.invalidate(key);
        }
    }

    private static boolean hasStatus(String payloadFragment) {
        if (payloadFragment == null || payloadFragment.isBlank()) {
            return false;
        }
        try {
            JSONObject payload = JSON.parseObject(payloadFragment);
            if (payload == null) {
                return false;
            }
            String status = payload.getString("status");
            return status != null && !status.isBlank();
        } catch (Exception invalidPayload) {
            return false;
        }
    }
}
