package com.aliyun.autowonder.runtimeinstance;

import com.aliyun.autowonder.executor.*;
import com.aliyun.autowonder.executor.dto.CreateExecutorRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class QcaCreationContractTest {
    @Test void qcaWireAcceptsBindingPatAndRedactsDiagnosticRepresentation() throws Exception {
        var json = new ObjectMapper();
        var request = assertDoesNotThrow(() -> json.readValue("""
            {"requestId":"stable","agentId":8,"executor":{"name":"cloud","clientKind":"QODER_CLOUD_AGENT","memoryMode":"platform","maxConcurrentDispatches":5,"model":"auto"},"providerPat":"synthetic-secret"}
            """, RuntimeManagementService.CreateBinding.class));
        assertFalse(request.toString().contains("synthetic-secret"));
    }
    @Test void qcaHasAnExplicitManagedOnlyCreationPath() {
        assertDoesNotThrow(() -> ExecutorService.class.getMethod("createManaged", long.class,
                CreateExecutorRequest.class, long.class, long.class));
        assertFalse(ExecutorLaunchOptionsService.isCreatableClientKind("QODER_CLOUD_AGENT"));
        assertTrue(ExecutorLaunchOptionsService.isCreatableClientKind("CLAUDE_CODE"));
        assertTrue(ExecutorLaunchOptionsService.isCreatableClientKind("CODEX_CLI"));
        assertEquals("qca", ExecutorLaunchOptionsService.resolveProvider("QODER_CLOUD_AGENT"));
        assertEquals("claude", ExecutorLaunchOptionsService.resolveProvider("CLAUDE_CODE"));
        assertEquals("codex", ExecutorLaunchOptionsService.resolveProvider("CODEX_CLI"));
    }
    @Test void authorizationHasPrivateProviderCredentialsWithoutChangingLegacyWire() {
        assertTrue(java.util.Arrays.stream(RuntimeInstanceService.NativeBindingAuthorization.class.getRecordComponents())
                .anyMatch(c -> c.getName().equals("providerCredentials")));
        assertFalse(java.util.Arrays.stream(RuntimeInstanceService.BindingAuthorization.class.getRecordComponents())
                .anyMatch(c -> c.getName().equals("providerCredentials")));
    }
}
