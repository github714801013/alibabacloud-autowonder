package com.aliyun.autowonder.websocket;

import com.aliyun.autowonder.auth.jwt.JwtService;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.MalformedJwtException;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;

import javax.websocket.CloseReason;
import javax.websocket.Session;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

            List<String> warnings = captureWarnings(() -> {
                try {
                    assertClosedWithAuthRequired("expired-token");
                    assertClosedWithAuthRequired("expired-token");
                    assertClosedWithAuthRequired("expired-token");
                    assertClosedWithAuthRequired("malformed-token");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            long expiredWarns = warnings.stream()
                    .filter(message -> message.startsWith("browser realtime token expired"))
                    .count();
            assertEquals(1, expiredWarns, "重复过期 token 重连不应逐条刷 WARN 日志");
            assertTrue(warnings.stream().anyMatch(message ->
                    message.startsWith("browser realtime token expired") && message.contains("suppressed=0")));
            assertTrue(warnings.stream().anyMatch(message ->
                    message.startsWith("browser realtime token invalid")));
        } finally {
            contextField.set(null, previousContext);
        }
    }

    private static List<String> captureWarnings(Runnable action) {
        Logger logger = (Logger) LogManager.getLogger(BrowserRealtimeEndpoint.class);
        Level previousLevel = logger.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.WARN);
        try {
            action.run();
        } finally {
            logger.removeAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
        }
        return appender.events.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(event -> event.getMessage().getFormattedMessage())
                .toList();
    }

    private static final class CapturingAppender extends AbstractAppender {
        private final List<LogEvent> events = new ArrayList<>();

        private CapturingAppender() {
            super("browser-realtime-auth-test", null,
                    PatternLayout.createDefaultLayout(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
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
