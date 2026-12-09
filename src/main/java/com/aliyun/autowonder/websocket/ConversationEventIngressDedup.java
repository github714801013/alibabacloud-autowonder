package com.aliyun.autowonder.websocket;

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

    private final Cache<Key, Boolean> accepted = CacheBuilder.newBuilder()
            .maximumSize(200_000L)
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
}
