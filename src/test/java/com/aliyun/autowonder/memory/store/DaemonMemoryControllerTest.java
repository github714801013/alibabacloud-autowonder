package com.aliyun.autowonder.memory.store;

import com.aliyun.autowonder.access.WorkspaceAccessLevel;
import com.aliyun.autowonder.memory.store.dto.MemoryMutationRequest;
import com.aliyun.autowonder.memory.store.dto.MemoryMaintenanceLeaseRequest;
import com.aliyun.autowonder.memory.store.dto.MemoryMaintenanceLeaseVO;
import com.aliyun.autowonder.memory.store.dto.MemorySnapshotVO;
import com.aliyun.autowonder.mcp.DispatchMcpTokenService;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class DaemonMemoryControllerTest {
    private DispatchMcpTokenService tokens;
    private MemoryStoreApplicationService memories;
    private DaemonMemoryController controller;
    private DispatchMcpTokenService.DispatchPrincipal principal;

    @BeforeEach
    void setUp() {
        tokens = mock(DispatchMcpTokenService.class);
        memories = mock(MemoryStoreApplicationService.class);
        controller = new DaemonMemoryController(tokens, memories, mock(MemoryImportService.class));
        principal = new DispatchMcpTokenService.DispatchPrincipal(
                7L, 9L, 99L, 42L, WorkspaceAccessLevel.READ_WRITE);
        when(tokens.authenticateDispatch("awdispatch_token")).thenReturn(principal);
        when(tokens.authenticateMemoryDispatch("awdispatch_token")).thenReturn(principal);
    }

    @Test
    void returnsOnlyDispatchAgentsAuthorizedSnapshot() {
        MemorySnapshotVO snapshot = new MemorySnapshotVO("index", List.of());
        when(memories.snapshotForAgent(principal)).thenReturn(snapshot);

        ResponseEntity<?> response = controller.snapshot(99L, "Bearer awdispatch_token");

        assertEquals(200, response.getStatusCode().value());
        assertSame(snapshot, response.getBody());
        verify(memories).snapshotForAgent(principal);
    }

    @Test
    void rejectsTokenIssuedForAnotherDispatch() {
        ResponseEntity<?> response = controller.snapshot(100L, "Bearer awdispatch_token");

        assertEquals(401, response.getStatusCode().value());
        verifyNoInteractions(memories);
    }

    @Test
    void snapshotLogsSizesAndDurationWithoutContentOrToken() {
        MemorySnapshotVO snapshot = new MemorySnapshotVO("index界", List.of(
                new MemorySnapshotVO.Store(1L, "agent", 2L, 3L, "READ_WRITE", List.of(
                        new MemorySnapshotVO.Document("a.md", "hello", 1),
                        new MemorySnapshotVO.Document("b.md", "界界", 1),
                        new MemorySnapshotVO.Document("c.md", null, 1))),
                new MemorySnapshotVO.Store(2L, "agent", 2L, 4L, "READ_WRITE", List.of(
                        new MemorySnapshotVO.Document("d.md", "秘密正文", 1)))));
        when(memories.snapshotForAgent(principal)).thenReturn(snapshot);
        ResponseEntity<?>[] result = new ResponseEntity<?>[1];
        List<LogEvent> events = captureInfo(() ->
                result[0] = controller.snapshot(99L, "Bearer awdispatch_token"));

        assertEquals(200, result[0].getStatusCode().value());
        assertSame(snapshot, result[0].getBody());
        String message = events.stream()
                .filter(event -> event.getLevel() == Level.INFO)
                .map(event -> event.getMessage().getFormattedMessage())
                .filter(text -> text.startsWith("memory snapshot served"))
                .findFirst()
                .orElseThrow();
        assertTrue(message.contains("memory snapshot served dispatchId=99 agentId=42 stores=2 documents=4 "
                + "documentChars=11 documentBytes=23 composedIndexChars=6 composedIndexBytes=8 durationMs="));
        assertTrue(message.matches(".*durationMs=\\d+$"));
        assertFalse(message.contains("hello"));
        assertFalse(message.contains("界界"));
        assertFalse(message.contains("秘密正文"));
        assertFalse(message.contains("awdispatch_token"));
    }

    @Test
    void snapshotWithNullCollectionsLogsZeroSizesSafely() {
        MemorySnapshotVO snapshot = new MemorySnapshotVO(null, null);
        when(memories.snapshotForAgent(principal)).thenReturn(snapshot);
        ResponseEntity<?>[] result = new ResponseEntity<?>[1];
        List<LogEvent> events = captureInfo(() ->
                result[0] = controller.snapshot(99L, "Bearer awdispatch_token"));

        assertEquals(200, result[0].getStatusCode().value());
        assertSame(snapshot, result[0].getBody());
        assertTrue(events.stream()
                .filter(event -> event.getLevel() == Level.INFO)
                .map(event -> event.getMessage().getFormattedMessage())
                .anyMatch(text -> text.contains("memory snapshot served dispatchId=99 agentId=42 stores=0 "
                        + "documents=0 documentChars=0 documentBytes=0 composedIndexChars=0 composedIndexBytes=0 "
                        + "durationMs=")));
    }

    private static List<LogEvent> captureInfo(Runnable action) {
        Logger logger = (Logger) LogManager.getLogger(DaemonMemoryController.class);
        Level previous = logger.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.INFO);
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
            super("daemon-memory-controller-test", null, PatternLayout.createDefaultLayout(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
        }
    }

    @Test
    void mapsOptimisticMutationConflictToHttp409() {
        MemoryMutationRequest request = MemoryMutationRequest.update("feedback.md", "body", 3, "request-1");
        when(memories.mutateForAgent(principal, 11L, request)).thenThrow(
                new MemoryDocumentService.MemoryConflictException("changed"));

        ResponseEntity<?> response = controller.mutate(99L, 11L, "Bearer awdispatch_token", request);

        assertEquals(409, response.getStatusCode().value());
        verify(tokens).authenticateDispatch("awdispatch_token");
    }

    @Test
    void mapsTemporaryMaintenanceOwnershipToRetryableHttp423() {
        MemoryMutationRequest request = MemoryMutationRequest.update("feedback.md", "body", 3, "request-1");
        when(memories.mutateForAgent(principal, 11L, request)).thenThrow(
                new MemoryStoreApplicationService.MemoryMaintenanceLeaseConflictException());

        ResponseEntity<?> response = controller.mutate(99L, 11L, "Bearer awdispatch_token", request);

        assertEquals(423, response.getStatusCode().value());
    }

    @Test
    void terminalDispatchCannotStartAnUnleasedMutation() {
        when(tokens.authenticateDispatch("awdispatch_token")).thenReturn(null);
        MemoryMutationRequest request = MemoryMutationRequest.update("feedback.md", "body", 3, "request-1");

        ResponseEntity<?> response = controller.mutate(99L, 11L, "Bearer awdispatch_token", request);

        assertEquals(401, response.getStatusCode().value());
        verify(tokens).authenticateMemoryDispatch("awdispatch_token");
        verifyNoInteractions(memories);
    }

    @Test
    void terminalDispatchCanOnlyUseLineageCheckedMaintenanceReclaim() {
        when(tokens.authenticateDispatch("awdispatch_token")).thenReturn(null);
        MemoryMaintenanceLeaseVO lease = new MemoryMaintenanceLeaseVO(true,
                "12345678-1234-1234-1234-123456789abc");
        when(memories.reclaimMaintenance(principal, 11L)).thenReturn(lease);

        ResponseEntity<?> response = controller.claimMaintenance(99L, "Bearer awdispatch_token",
                new MemoryMaintenanceLeaseRequest(11L));

        assertEquals(200, response.getStatusCode().value());
        assertSame(lease, response.getBody());
        verify(memories, never()).claimMaintenance(any(), anyLong());
        verify(memories).reclaimMaintenance(principal, 11L);
    }

    @Test
    void recallIsAcceptedOnlyAfterTheServerValidatesVisibleDocument() {
        ResponseEntity<?> response = controller.recall(99L, "Bearer awdispatch_token",
                Map.of("storeId", 11, "path", "feedback.md"));

        assertEquals(202, response.getStatusCode().value());
        verify(memories).validateRecall(principal, 11L, "feedback.md");
    }
    @Test void daemonSuccessPreservesTheEntireBaselineJsonIncludingExistingNullFields() throws Exception {
        var document = new MemoryDocumentDO(); document.setPath("raw.md");
        document.setContentMd("<b>原始内容</b>"); document.setVersion(7);
        var request = MemoryMutationRequest.create("raw.md", "<b>原始内容</b>", "key");
        when(memories.mutateForAgent(principal, 11L, request)).thenReturn(document);
        var response = controller.mutate(99L, 11L, "Bearer awdispatch_token", request);
        assertEquals(200, response.getStatusCode().value()); assertSame(document, response.getBody());
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var expected = json.readTree("{\"id\":null,\"tenantId\":null,\"storeId\":null,\"path\":\"raw.md\",\"contentMd\":\"<b>原始内容</b>\",\"contentSha256\":null,\"byteSize\":null,\"modifiedAt\":null,\"deletedAt\":null,\"creatorType\":null,\"creatorRef\":null,\"sourceDispatchId\":null,\"sourceSessionId\":null,\"creatorId\":null,\"modifierId\":null,\"version\":7,\"gmtCreate\":null,\"gmtModified\":null,\"title\":null,\"memoryType\":null,\"description\":null,\"body\":null}");
        assertEquals(expected, json.valueToTree(response.getBody()));
    }

    @Test void sharedKeyedValidationStillProducesRawDaemon400AndFixedRetryTokens() {
        var request = MemoryMutationRequest.create("../raw.md", "body", "key");
        IllegalArgumentException error = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> MemoryPathValidator.requireSafe(request.path()));
        when(memories.mutateForAgent(principal, 11L, request)).thenThrow(error);
        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
            var response = controller.mutate(99L, 11L, "Bearer awdispatch_token", request);
            assertEquals(400, response.getStatusCode().value());
            assertEquals(Map.of("error", "unsafe memory path: empty or traversal segments are not allowed"), response.getBody());
            doThrow(new MemoryDocumentService.MemoryConflictException("<b>raw conflict</b>")).when(memories).mutateForAgent(principal, 11L, request);
            response = controller.mutate(99L, 11L, "Bearer awdispatch_token", request);
            assertEquals(409, response.getStatusCode().value()); assertEquals(Map.of("error", "MEMORY_VERSION_CONFLICT"), response.getBody());
            doThrow(new MemoryStoreApplicationService.MemoryMaintenanceLeaseConflictException()).when(memories).mutateForAgent(principal, 11L, request);
            response = controller.mutate(99L, 11L, "Bearer awdispatch_token", request);
            assertEquals(423, response.getStatusCode().value()); assertEquals(Map.of("error", "MEMORY_MAINTENANCE_LOCKED"), response.getBody());
        } finally { org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext(); }
    }

}
