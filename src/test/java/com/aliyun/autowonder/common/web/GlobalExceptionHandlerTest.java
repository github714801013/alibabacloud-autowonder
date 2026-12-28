package com.aliyun.autowonder.common.web;

import com.aliyun.autowonder.access.WorkspaceAccessDeniedException;
import com.aliyun.autowonder.access.WorkspaceAccessLevel;
import com.aliyun.autowonder.access.dto.WorkspaceAccessDeniedVO;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.common.result.Result;
import com.aliyun.autowonder.context.AutoWonderContext;
import com.aliyun.autowonder.im.ImIdentityConflictException;
import com.aliyun.autowonder.im.ImIdentityConflictReason;
import com.aliyun.autowonder.im.dto.ImIdentityConflictView;
import com.aliyun.autowonder.workitem.WorkitemInOtherWorkspaceException;
import com.aliyun.autowonder.workitem.dto.WorkitemOwningWorkspaceVO;
import com.aliyun.autowonder.workspace.WorkspaceService;
import com.aliyun.autowonder.workspace.dto.WorkspaceVO;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.catalina.connector.ClientAbortException;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class GlobalExceptionHandlerTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @AfterEach
    void tearDown() {
        AutoWonderContext.destroy();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void pendingRegistrationRejectionCarriesAdministratorContacts() {
        var contacts = java.util.List.of(new com.aliyun.autowonder.user.dto.AdministratorContactVO(
                "周宁", "zhou@example.com"));

        Result<RegistrationReviewDeniedVO> result = handler.handleRegistrationReviewPending(
                new com.aliyun.autowonder.user.RegistrationReviewPendingException(contacts));

        assertEquals("37012", result.getCode());
        assertEquals(1, result.getData().getAdministratorContacts().size());
        assertEquals("zhou@example.com", result.getData().getAdministratorContacts().get(0).getEmail());
    }

    @Test
    void workspaceCreationDenialCarriesAdministratorContacts() {
        var contacts = java.util.List.of(new com.aliyun.autowonder.user.dto.AdministratorContactVO(
                null, "only@example.com"));

        Result<RegistrationReviewDeniedVO> result = handler.handleWorkspaceCreationDenied(
                new com.aliyun.autowonder.workspace.WorkspaceCreationDeniedException(contacts));

        assertEquals("37015", result.getCode());
        assertEquals(1, result.getData().getAdministratorContacts().size());
        assertNull(result.getData().getAdministratorContacts().get(0).getNickname());
    }

    @Test
    void unauthorizedBizExceptionReturnsHttp401WithBody() {
        assertBizResponse(ErrorCode.UNAUTHORIZED, HttpStatus.UNAUTHORIZED);
    }

    @Test
    void orgNotMemberBizExceptionReturnsHttp403WithBody() {
        assertBizResponse(ErrorCode.WORKSPACE_NOT_MEMBER, HttpStatus.FORBIDDEN);
    }

    @Test
    void genericNoPermissionBizExceptionReturnsHttp403WithBody() {
        assertBizResponse(ErrorCode.NO_PERMISSION, HttpStatus.FORBIDDEN);
    }

    @Test
    void otherBizExceptionPreservesHttp200WithBody() {
        assertBizResponse(ErrorCode.NOT_FOUND, HttpStatus.OK);
    }

    @Test
    void parameterValidationBizExceptionsReturnHttp400() {
        assertBizResponse(ErrorCode.PARAM_INVALID, HttpStatus.BAD_REQUEST);
        assertBizResponse(ErrorCode.WORKSPACE_ACCESS_LEVEL_INVALID, HttpStatus.BAD_REQUEST);
    }

    @Test
    void nullAccessLevelBizExceptionReturnsHttp400WithSpecificCode() {
        ResponseEntity<Result<Void>> response =
                handler.handleBiz(new BizException(ErrorCode.WORKSPACE_ACCESS_LEVEL_INVALID));

        assertErrorResponse(
                response, HttpStatus.BAD_REQUEST, ErrorCode.WORKSPACE_ACCESS_LEVEL_INVALID);
    }

    @Test
    void governanceConflictBizExceptionsReturnHttp409() {
        assertBizResponse(ErrorCode.CONFLICT, HttpStatus.CONFLICT);
        assertBizResponse(ErrorCode.WORKSPACE_OWNER_MUTATION_PROTECTED, HttpStatus.CONFLICT);
        assertBizResponse(ErrorCode.WORKSPACE_SELF_LEVEL_MUTATION_FORBIDDEN, HttpStatus.CONFLICT);
        assertBizResponse(ErrorCode.WORKSPACE_OWNER_TRANSFER_INVALID, HttpStatus.CONFLICT);
    }

    @Test
    void handlesAbortedMultipartAsClientParameterFailure() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/daemon/dispatches/1/artifacts");

        ResponseEntity<Result<Void>> response = handler.handleMultipartAbort(
                new MultipartException("Failed to parse multipart servlet request"), request);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), response.getBody().getCode());
    }

    @Test
    void handlesAbortedMultipartWithoutRequestContext() {
        ResponseEntity<Result<Void>> response = handler.handleMultipartAbort(
                new MultipartException("truncated body"), null);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), response.getBody().getCode());
    }

    @Test
    void clientAbortExceptionIsLoggedOnlyAtDebugWithoutErrorBody() {
        Result<Void>[] result = new Result[1];
        List<LogEvent> events = captureLogs(Level.DEBUG, () ->
                result[0] = handler.handleThrowable(new ClientAbortException("Connection reset by peer")));

        assertNull(result[0]);
        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.DEBUG
                && event.getMessage().getFormattedMessage().contains("client disconnected")));
        assertFalse(events.stream().anyMatch(event -> event.getLevel() == Level.ERROR));
    }

    @Test
    void committedResponseDisconnectIoExceptionIsLoggedOnlyAtDebugAwayFromError() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/daemon/snapshot");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setCommitted(true);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
        Result<Void>[] result = new Result[1];
        List<LogEvent> events = captureLogs(Level.DEBUG, () ->
                result[0] = handler.handleThrowable(new IOException("Broken pipe")));

        assertNull(result[0]);
        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.DEBUG
                && event.getMessage().getFormattedMessage().contains("client disconnected")));
        assertFalse(events.stream().anyMatch(event -> event.getLevel() == Level.ERROR));
    }

    @Test
    void uncommittedResponseIoExceptionRemainsUnexpectedSystemError() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/daemon/snapshot");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setCommitted(false);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
        Result<Void>[] result = new Result[1];
        List<LogEvent> events = captureLogs(Level.DEBUG, () ->
                result[0] = handler.handleThrowable(new IOException("disk full")));

        assertNotNull(result[0]);
        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), result[0].getCode());
        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.ERROR
                && event.getMessage().getFormattedMessage().contains("unexpected exception")));
    }

    @Test
    void nestedCauseChainClientAbortIsLoggedOnlyAtDebug() {
        RuntimeException nested = new RuntimeException("outer",
                new IllegalStateException("middle", new ClientAbortException("Connection reset by peer")));
        Result<Void>[] result = new Result[1];
        List<LogEvent> events = captureLogs(Level.DEBUG, () -> result[0] = handler.handleThrowable(nested));

        assertNull(result[0]);
        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.DEBUG
                && event.getMessage().getFormattedMessage().contains("client disconnected")));
        assertFalse(events.stream().anyMatch(event -> event.getLevel() == Level.ERROR));
    }

    @Test
    void committedResponseNestedDisconnectIoExceptionIsLoggedOnlyAtDebug() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/daemon/snapshot");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setCommitted(true);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
        RuntimeException nested = new RuntimeException(new IllegalStateException(
                new IOException("Connection reset by peer")));
        Result<Void>[] result = new Result[1];
        List<LogEvent> events = captureLogs(Level.DEBUG, () -> result[0] = handler.handleThrowable(nested));

        assertNull(result[0]);
        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.DEBUG));
        assertFalse(events.stream().anyMatch(event -> event.getLevel() == Level.ERROR));
    }

    @Test
    void uncommittedResponseBrokenPipeIoExceptionRemainsUnexpectedSystemError() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/daemon/snapshot");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setCommitted(false);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
        Result<Void>[] result = new Result[1];
        List<LogEvent> events = captureLogs(Level.DEBUG, () ->
                result[0] = handler.handleThrowable(new IOException("Broken pipe")));

        assertNotNull(result[0]);
        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), result[0].getCode());
        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.ERROR
                && event.getMessage().getFormattedMessage().contains("unexpected exception")));
    }

    @Test
    void committedResponseRealIoExceptionRemainsUnexpectedSystemError() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/daemon/snapshot");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setCommitted(true);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
        IOException realFailure = new IOException("disk full");
        Result<Void>[] result = new Result[1];
        List<LogEvent> events = captureLogs(Level.DEBUG, () ->
                result[0] = handler.handleThrowable(realFailure));

        assertNotNull(result[0]);
        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), result[0].getCode());
        assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.ERROR
                && event.getMessage().getFormattedMessage().contains("unexpected exception")
                && event.getThrown() == realFailure));
    }

    @Test
    void mockMvcCommittedClientAbortDoesNotWriteTwiceOrLogResolverFailure() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new DisconnectController())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        AtomicReference<MvcResult> result = new AtomicReference<>();
        List<LogEvent> resolverLogs = captureLogs(ExceptionHandlerExceptionResolver.class, Level.DEBUG, () -> {
            List<LogEvent> handlerLogs = captureLogs(GlobalExceptionHandler.class, Level.DEBUG, () ->
                    result.set(performGet(mvc, "/committed-client-abort")));
            assertTrue(handlerLogs.stream().anyMatch(event -> event.getLevel() == Level.DEBUG
                    && event.getMessage().getFormattedMessage().contains("client disconnected")));
            assertFalse(handlerLogs.stream().anyMatch(event -> event.getLevel() == Level.ERROR));
        });

        assertEquals(200, result.get().getResponse().getStatus());
        assertEquals("partial", result.get().getResponse().getContentAsString());
        assertFalse(resolverLogs.stream().anyMatch(event ->
                (event.getLevel() == Level.WARN || event.getLevel() == Level.ERROR)
                        && event.getMessage().getFormattedMessage().contains("Failure in @ExceptionHandler")));
    }

    @Test
    void mockMvcCommittedIoDisconnectDoesNotWriteTwiceOrLogResolverFailure() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new DisconnectController())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        AtomicReference<MvcResult> result = new AtomicReference<>();
        List<LogEvent> resolverLogs = captureLogs(ExceptionHandlerExceptionResolver.class, Level.DEBUG, () -> {
            List<LogEvent> handlerLogs = captureLogs(GlobalExceptionHandler.class, Level.DEBUG, () ->
                    result.set(performGet(mvc, "/committed-io-disconnect")));
            assertTrue(handlerLogs.stream().anyMatch(event -> event.getLevel() == Level.DEBUG
                    && event.getMessage().getFormattedMessage().contains("client disconnected")));
            assertFalse(handlerLogs.stream().anyMatch(event -> event.getLevel() == Level.ERROR));
        });

        assertEquals(200, result.get().getResponse().getStatus());
        assertEquals("partial", result.get().getResponse().getContentAsString());
        assertFalse(resolverLogs.stream().anyMatch(event ->
                (event.getLevel() == Level.WARN || event.getLevel() == Level.ERROR)
                        && event.getMessage().getFormattedMessage().contains("Failure in @ExceptionHandler")));
    }

    private static MvcResult performGet(MockMvc mvc, String path) {
        try {
            return mvc.perform(get(path)).andReturn();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static List<LogEvent> captureLogs(Level level, Runnable action) {
        return captureLogs(GlobalExceptionHandler.class, level, action);
    }

    private static List<LogEvent> captureLogs(Class<?> loggerType, Level level, Runnable action) {
        Logger logger = (Logger) LogManager.getLogger(loggerType);
        Level previous = logger.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(level);
        try {
            action.run();
            return new ArrayList<>(appender.events);
        } finally {
            logger.removeAppender(appender);
            logger.setLevel(previous);
            appender.stop();
        }
    }

    private static final class CapturingAppender extends AbstractAppender {
        private final List<LogEvent> events = new ArrayList<>();

        private CapturingAppender() {
            super("global-exception-handler-test", null, PatternLayout.createDefaultLayout(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
        }
    }

    @Test
    void missingRequiredParameterReturnsHttp400WithParameterInvalidCode() {
        ResponseEntity<Result<Void>> response = handler.handleRequestBinding(
                new MissingServletRequestParameterException("storeId", "long"));

        assertErrorResponse(response, HttpStatus.BAD_REQUEST, ErrorCode.PARAM_INVALID);
    }

    @Test
    void parameterTypeMismatchReturnsHttp400WithParameterInvalidCode() {
        MethodArgumentTypeMismatchException error = new MethodArgumentTypeMismatchException(
                "abc", long.class, "limit", null, new IllegalArgumentException("bad number"));

        ResponseEntity<Result<Void>> response = handler.handleTypeMismatch(error);

        assertErrorResponse(response, HttpStatus.BAD_REQUEST, ErrorCode.PARAM_INVALID);
    }

    @Test
    void handlesUnsupportedMethodAsHttp405() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/mcp/rpc");
        HttpRequestMethodNotSupportedException error =
                new HttpRequestMethodNotSupportedException("GET", java.util.List.of("POST"));

        ResponseEntity<Result<Void>> response = handler.handleMethodNotSupported(error, request);

        assertEquals(HttpStatus.METHOD_NOT_ALLOWED, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), response.getBody().getCode());
    }

    @Test
    void handlesWorkspaceAccessDenialAsStructuredHttp403() {
        AutoWonderContext.get().setTraceId("trace-access");
        AutoWonderContext.get().setRequestId("request-access");
        WorkspaceAccessDeniedException error = new WorkspaceAccessDeniedException(
                WorkspaceAccessLevel.READ_ONLY, WorkspaceAccessLevel.ADMIN, "管理工作空间");

        ResponseEntity<Result<WorkspaceAccessDeniedVO>> response =
                handler.handleWorkspaceAccessDenied(error);

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals(ErrorCode.WORKSPACE_ACCESS_INSUFFICIENT.getCode(), response.getBody().getCode());
        assertEquals("当前角色权限不足，无法管理工作空间", response.getBody().getMessage());
        assertEquals("trace-access", response.getBody().getTraceId());
        assertEquals("request-access", response.getBody().getRequestId());
        assertEquals(WorkspaceAccessLevel.READ_ONLY, response.getBody().getData().getCurrent());
        assertEquals(WorkspaceAccessLevel.ADMIN, response.getBody().getData().getRequired());
        assertEquals("管理工作空间", response.getBody().getData().getAction());
    }

    @Test
    void handlesWorkitemInOtherWorkspaceWithSwitchPayload() {
        AutoWonderContext.get().setTraceId("trace-owning");
        AutoWonderContext.get().setRequestId("request-owning");
        WorkitemInOtherWorkspaceException error =
                new WorkitemInOtherWorkspaceException(55698L, 200L, "项目B");

        ResponseEntity<Result<WorkitemOwningWorkspaceVO>> response =
                handler.handleWorkitemInOtherWorkspace(error);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals(ErrorCode.WORKITEM_IN_OTHER_WORKSPACE.getCode(), response.getBody().getCode());
        assertEquals("该工单属于工作空间「项目B」，是否切换到该项目并打开？",
                response.getBody().getMessage());
        assertEquals(200L, response.getBody().getData().getWorkspaceId());
        assertEquals("项目B", response.getBody().getData().getWorkspaceName());
        assertEquals("trace-owning", response.getBody().getTraceId());
        assertEquals("request-owning", response.getBody().getRequestId());
    }

    @Test
    void invalidWorkspaceAccessLevelJsonReturnsHttp400WithSpecificCode() {
        InvalidFormatException invalidLevel = InvalidFormatException.from(
                null, "invalid workspace access level", "OWNER", WorkspaceAccessLevel.class);
        HttpMessageNotReadableException error = new HttpMessageNotReadableException(
                "JSON parse error", new IllegalArgumentException(invalidLevel));

        ResponseEntity<Result<Void>> response = handler.handleMessageNotReadable(error);

        assertErrorResponse(
                response, HttpStatus.BAD_REQUEST, ErrorCode.WORKSPACE_ACCESS_LEVEL_INVALID);
    }

    @Test
    void otherMalformedJsonReturnsHttp400WithParameterInvalidCode() {
        HttpMessageNotReadableException error = new HttpMessageNotReadableException(
                "JSON parse error", new IllegalArgumentException("malformed JSON"));

        ResponseEntity<Result<Void>> response = handler.handleMessageNotReadable(error);

        assertErrorResponse(response, HttpStatus.BAD_REQUEST, ErrorCode.PARAM_INVALID);
    }

    @Test
    void handlesBeanValidationAsInvalidParameter() {
        Object target = new Object();
        BeanPropertyBindingResult bindingResult =
                new BeanPropertyBindingResult(target, "request");
        bindingResult.addError(new FieldError("request", "appKey", "too long"));
        MethodArgumentNotValidException error =
                new MethodArgumentNotValidException(null, bindingResult);

        ResponseEntity<Result<Void>> response = handler.handleValidation(error);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), response.getBody().getCode());
        assertEquals("appKey 参数不合法", response.getBody().getMessage());
    }

    @Test
    void legacyOccupiedConflictListsOnlyVisibleWorkspacesAndFlagsRestricted() {
        WorkspaceService workspaceService = mock(WorkspaceService.class);
        AutoWonderContext.get().setUserId(100L);
        WorkspaceVO visible = new WorkspaceVO();
        visible.setId(7L);
        visible.setName("项目A");
        when(workspaceService.listByUserWithAccess(100L)).thenReturn(java.util.List.of(visible));
        GlobalExceptionHandler structured = new GlobalExceptionHandler(workspaceService);

        ResponseEntity<Result<ImIdentityConflictView>> response = structured
                .handleImIdentityConflict(new ImIdentityConflictException(
                        ImIdentityConflictReason.LEGACY_BINDING_OCCUPIED,
                        java.util.List.of(7L, 8L, 7L)));

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals(ErrorCode.CONFLICT.getCode(), response.getBody().getCode());
        ImIdentityConflictView data = response.getBody().getData();
        assertEquals("LEGACY_BINDING_OCCUPIED", data.getReason());
        assertEquals(1, data.getWorkspaces().size());
        assertEquals(7L, data.getWorkspaces().get(0).getWorkspaceId());
        assertEquals("项目A", data.getWorkspaces().get(0).getWorkspaceName());
        assertTrue(data.isRestricted());
    }

    @Test
    void notifyIdentityConflictCarriesReasonWithoutWorkspaceDetails() {
        GlobalExceptionHandler structured = new GlobalExceptionHandler(mock(WorkspaceService.class));

        ResponseEntity<Result<ImIdentityConflictView>> response = structured
                .handleImIdentityConflict(new ImIdentityConflictException(
                        ImIdentityConflictReason.NOTIFY_GROUP_IDENTITY_CONFLICT,
                        java.util.List.of(9L)));

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertNotNull(response.getBody());
        ImIdentityConflictView data = response.getBody().getData();
        assertEquals("NOTIFY_GROUP_IDENTITY_CONFLICT", data.getReason());
        assertTrue(data.getWorkspaces().isEmpty());
        assertFalse(data.isRestricted());
    }

    @Test
    void handlesSingleFileUploadLimitAsStructuredParamError() {
        Result<Void> result = handler.handleMaxUploadSize(
                new org.springframework.web.multipart.MaxUploadSizeExceededException(100L * 1024 * 1024,
                        new FileSizeLimitExceededException()));

        assertFalse(result.isSuccess());
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), result.getCode());
        assertTrue(result.getMessage().contains("100MB"), result.getMessage());
    }

    @Test
    void handlesRequestUploadLimitAsStructuredParamError() {
        Result<Void> result = handler.handleMaxUploadSize(
                new org.springframework.web.multipart.MaxUploadSizeExceededException(200L * 1024 * 1024,
                        new RequestLimitExceededException()));

        assertFalse(result.isSuccess());
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), result.getCode());
        assertTrue(result.getMessage().contains("200MB"), result.getMessage());
    }

    @Test
    void handlesSelfReferentialCauseChainWithoutLooping() {
        RuntimeException loop = new RuntimeException("loop") {
            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };
        Result<Void> result = handler.handleMaxUploadSize(
                new org.springframework.web.multipart.MaxUploadSizeExceededException(100L, loop));

        assertFalse(result.isSuccess());
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), result.getCode());
    }

    /** Name-matched cause mirroring Tomcat's per-file multipart limit exception. */
    private static class FileSizeLimitExceededException extends RuntimeException {
    }

    private static class RequestLimitExceededException extends RuntimeException {
    }

    private void assertBizResponse(ErrorCode errorCode, HttpStatus expectedStatus) {
        ResponseEntity<Result<Void>> response =
                handler.handleBiz(new BizException(errorCode));

        assertEquals(expectedStatus, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals(errorCode.getCode(), response.getBody().getCode());
        assertEquals(errorCode.getMessage(), response.getBody().getMessage());
    }

    private void assertErrorResponse(ResponseEntity<Result<Void>> response,
                                     HttpStatus status, ErrorCode errorCode) {
        assertEquals(status, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals(errorCode.getCode(), response.getBody().getCode());
        assertEquals(errorCode.getMessage(), response.getBody().getMessage());
    }

    @RestController
    private static final class DisconnectController {
        @GetMapping("/committed-client-abort")
        public void committedClientAbort(HttpServletResponse response) throws IOException {
            response.getWriter().write("partial");
            response.flushBuffer();
            throw new ClientAbortException("Connection reset by peer");
        }

        @GetMapping("/committed-io-disconnect")
        public void committedIoDisconnect(HttpServletResponse response) throws IOException {
            response.getWriter().write("partial");
            response.flushBuffer();
            throw new IOException("Broken pipe");
        }
    }
}
