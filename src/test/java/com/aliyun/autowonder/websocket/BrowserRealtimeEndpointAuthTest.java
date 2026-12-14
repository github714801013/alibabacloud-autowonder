package com.aliyun.autowonder.websocket;

import com.aliyun.autowonder.auth.jwt.JwtService;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.MalformedJwtException;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;

import javax.websocket.CloseReason;
import javax.websocket.Session;
import java.lang.reflect.Field;

import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 过期或非法 JWT 属于可预期鉴权失败：服务端必须按 1008 关闭会话，客户端据此刷新 token 重连；
 * 若只记日志不关闭，浏览器会持续在失效连接上重发消息并刷屏。
 */
class BrowserRealtimeEndpointAuthTest {

    @Test
    void rejectedTokensCloseSessionWithPolicyViolation() throws Exception {
        JwtService jwtService = mock(JwtService.class);
        when(jwtService.parse("expired-token"))
                .thenThrow(new ExpiredJwtException(null, null, "JWT expired"));
        when(jwtService.parse("malformed-token"))
                .thenThrow(new MalformedJwtException("malformed token"));

        Field contextField = WsSpringContext.class.getDeclaredField("context");
        contextField.setAccessible(true);
        Object previousContext = contextField.get(null);
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.registerBean(JwtService.class, () -> jwtService);
            context.refresh();
            new WsSpringContext().setApplicationContext(context);

            assertClosedWithAuthRequired("expired-token");
            assertClosedWithAuthRequired("malformed-token");
        } finally {
            contextField.set(null, previousContext);
        }
    }

    private void assertClosedWithAuthRequired(String token) throws Exception {
        Session session = mock(Session.class);
        when(session.getId()).thenReturn("s-" + token);
        BrowserRealtimeEndpoint endpoint = new BrowserRealtimeEndpoint();

        endpoint.onMessage("{\"type\":\"auth\",\"token\":\"" + token + "\"}", session);

        ArgumentCaptor<CloseReason> reason = ArgumentCaptor.forClass(CloseReason.class);
        verify(session).close(reason.capture());
        assertEquals(CloseReason.CloseCodes.VIOLATED_POLICY, reason.getValue().getCloseCode());
        assertEquals("auth required", reason.getValue().getReasonPhrase(),
                "close reason must match the client contract that triggers a token refresh");
    }
}
