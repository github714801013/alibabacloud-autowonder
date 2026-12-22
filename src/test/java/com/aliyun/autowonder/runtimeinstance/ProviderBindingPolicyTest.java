package com.aliyun.autowonder.runtimeinstance;

import com.aliyun.autowonder.executor.ExecutorDO;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProviderBindingPolicyTest {
    private final ManagedProtocol.EnvironmentRef local = new ManagedProtocol.EnvironmentRef("local", "root-a", List.of());
    private ProviderBindingPolicy.ProviderConfig config(String provider) {
        return new ProviderBindingPolicy.ProviderConfig(provider, "account-a", local, "v1");
    }
    @Test void qcaRetirementReadsValidatedStoredProofWithNullOptionalFenceFields() throws Exception {
        var executors=org.mockito.Mockito.mock(com.aliyun.autowonder.executor.ExecutorDao.class);
        var instances=org.mockito.Mockito.mock(RuntimeInstanceDao.class);
        var operations=org.mockito.Mockito.mock(RuntimeInstanceOperationDao.class);
        var binding=new ExecutorDO();binding.setId(20L);binding.setTenantId(1L);binding.setRuntimeInstanceId(10L);binding.setWorkerGeneration(1L);binding.setDesiredState("STOPPED");binding.setProviderId("qca");
        var instance=new RuntimeInstanceDO();instance.setLifecycleState("STOPPED");instance.setCommitRevision(2L);
        org.mockito.Mockito.when(instances.lockById(1L,10L)).thenReturn(instance);
        var proof=new RuntimeInstanceOperationDO();
        String receipt="{\"requestId\":\"stop-test\",\"managerEpoch\":\"1\",\"sourceDigest\":\""+"a".repeat(64)+"\",\"actualBootRecord\":{\"revision\":\"2\",\"active\":\""+"a".repeat(64)+"\",\"pending\":null,\"admissionState\":\"CLOSED\"},\"closedWorkers\":[{\"source\":{\"executorId\":\"20\",\"generation\":\"1\",\"executions\":[{\"executorId\":\"20\",\"workerGeneration\":\"1\",\"executionEpoch\":\"1\",\"dispatchId\":\"30\",\"conversationTurnId\":null,\"attempt\":\"1\"}]},\"unitInactive\":true,\"nativeProducersClosed\":true,\"usageTransferred\":true}]}";
        proof.setReceipt(receipt);
        org.mockito.Mockito.when(operations.findLatestCommittedStop(1L,10L)).thenReturn(proof);
        var policy=new ProviderBindingPolicy(executors,instances,new ManagedCompatibilityGate(true,()->true,Set.of("v1")),null,null);
        org.springframework.test.util.ReflectionTestUtils.setField(policy,"retirementOperations",operations);
        assertDoesNotThrow(()->policy.requireRetired(binding));
        binding.setProviderId("qoder");
        assertThrows(com.aliyun.autowonder.common.error.BizException.class,()->policy.requireRetired(binding));
        binding.setProviderId("qca");
        proof.setReceipt(receipt.replace("\"unitInactive\":true","\"unitInactive\":false"));
        assertThrows(com.aliyun.autowonder.common.error.BizException.class,()->policy.requireRetired(binding));
        proof.setReceipt(receipt.replace("\"managerEpoch\":\"1\"","\"managerEpoch\":null"));
        assertThrows(com.aliyun.autowonder.common.error.BizException.class,()->policy.requireRetired(binding));
    }

    @Test void newProviderDoesNotMoveExistingSession() {
        var session = new ManagedProtocol.SessionRef("local-a", "account-a", "native-session", local, "v1");
        assertThrows(ProviderBindingPolicy.SessionIdentityMismatch.class,
                () -> ProviderBindingPolicy.requireIdentity(session, config("cloud-b")));
        assertEquals("local-a", session.providerId());
    }
    @Test void oldBindingContinuesWithoutNewAssignments() {
        var binding = new ExecutorDO(); binding.setDesiredState("NO_NEW_ASSIGNMENTS");
        assertFalse(ProviderBindingPolicy.acceptsNew(binding));
        assertTrue(ProviderBindingPolicy.acceptsContinuation(binding));
        binding.setDesiredState("RETIRED");
        assertFalse(ProviderBindingPolicy.acceptsContinuation(binding));
    }
    @Test void unknownLegacyIdentityNotGuessed() {
        var legacy = new ExecutorDO(); legacy.setClientKind("QODER_CLI");
        assertNull(ProviderBindingPolicy.identity(legacy));
    }
    @Test void runtimeAdmissionRequiresReadyOpenAndLiveManager() {
        var instance = new RuntimeInstanceDO();
        assertFalse(ProviderBindingPolicy.runtimeAdmits(null, true));
        assertFalse(ProviderBindingPolicy.runtimeAdmits(instance, true));
        instance.setLifecycleState("DEGRADED");
        instance.setAdmissionState("OPEN");
        assertFalse(ProviderBindingPolicy.runtimeAdmits(instance, true));
        instance.setLifecycleState("READY");
        instance.setAdmissionState("CLOSED");
        assertFalse(ProviderBindingPolicy.runtimeAdmits(instance, true));
        instance.setAdmissionState("OPEN");
        assertFalse(ProviderBindingPolicy.runtimeAdmits(instance, false));
        assertTrue(ProviderBindingPolicy.runtimeAdmits(instance, true));
    }
    @Test void legacyRuntimeDoesNotInventNewProviderCapabilities() {
        var executors=org.mockito.Mockito.mock(com.aliyun.autowonder.executor.ExecutorDao.class);
        var row=new ExecutorDO();row.setId(20L);
        org.mockito.Mockito.when(executors.findById(20L)).thenReturn(row);
        var policy=new ProviderBindingPolicy(executors,null,null,null,null);
        assertTrue(policy.eligible(20,false,Set.of("task")));
        assertFalse(policy.eligible(20,false,Set.of("remote-browser")));
    }
    @Test void explicitVersionedDescriptorOverridesStaticLocalCatalogAndExtendsFutureProviders() throws Exception {
        var executors=org.mockito.Mockito.mock(com.aliyun.autowonder.executor.ExecutorDao.class);
        var instances=org.mockito.Mockito.mock(RuntimeInstanceDao.class);
        var row=new ExecutorDO();row.setId(20L);row.setTenantId(7L);row.setManagementMode("managed");
        row.setRuntimeInstanceId(10L);row.setWorkerGeneration(4L);row.setConfigVersion(3);row.setObservedConfigVersion(3L);row.setDesiredState("READY");
        row.setProviderId("qoder");row.setProviderIdentity(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(config("qoder")));
        var instance=new RuntimeInstanceDO();instance.setLifecycleState("READY");instance.setAdmissionState("OPEN");
        org.mockito.Mockito.when(executors.findById(20L)).thenReturn(row);
        org.mockito.Mockito.when(instances.findById(7L,10L)).thenReturn(instance);
        var policy=new ProviderBindingPolicy(executors,instances,new ManagedCompatibilityGate(true,()->true,Set.of("v1")),null,null);
        assertTrue(policy.eligible(20,false,Set.of("conversation")));
        var presence=org.mockito.Mockito.mock(com.aliyun.autowonder.websocket.PresenceManager.class);
        policy.setPresence(presence);
        assertFalse(policy.eligible(20,false,Set.of("conversation")),"Detached Manager closes new work only");
        row.setDesiredState("NO_NEW_ASSIGNMENTS");
        assertTrue(policy.eligible(20,true,Set.of("conversation")),"Original session survives Manager detachment");
        row.setDesiredState("READY");
        org.mockito.Mockito.when(presence.runtimeManagerOnline(7,10)).thenReturn(true);
        policy.setDescriptorSources(List.of((provider,version)->new ProviderBindingPolicy.Descriptor(provider,version,Set.of("conversation"),false)));
        assertFalse(policy.eligible(20,false,Set.of("conversation")));
        // Test-only trusted adapter source, never a production provider option or a real cloud qualification.
        row.setProviderId("test-remote");
        var remote=new ProviderBindingPolicy.ProviderConfig("test-remote","account-a",new ManagedProtocol.EnvironmentRef("remote","test-environment",List.of()),"v1");
        row.setProviderIdentity(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(remote));
        policy.setDescriptorSources(List.of());assertFalse(policy.eligible(20,false,Set.of("remote-browser")));
        policy.setDescriptorSources(List.of((provider,version)->new ProviderBindingPolicy.Descriptor(provider,version,Set.of("remote-browser"),true)));
        assertTrue(policy.eligible(20,false,Set.of("remote-browser")));
        assertFalse(policy.eligible(20,false,Set.of("unsupported-feature")));
    }
    @Test void qcaDescriptorRequiresRemoteAuthorityAndCannotEnterIdentityOnlyReplacement() {
        var source=new QcaProviderDescriptorSource();
        var remote=new ProviderBindingPolicy.ProviderConfig("qca","aw-qca:"+java.util.UUID.randomUUID(),new ManagedProtocol.EnvironmentRef("remote","actual-env",List.of("task")),"v1");
        assertTrue(source.descriptor(remote).supports(Set.of("task")));
        assertFalse(source.descriptor(remote).supports(Set.of("conversation")));
        assertFalse(source.descriptor("qca", "v1").capabilities().contains("conversation"));
        assertTrue(source.descriptor(new ProviderBindingPolicy.ProviderConfig("qca",remote.accountScopeRef(),
                new ManagedProtocol.EnvironmentRef("remote","actual-env",List.of("task","conversation")),"v1")).verified());
        assertFalse(source.descriptor(new ProviderBindingPolicy.ProviderConfig("qca","vendor-account-guessed",remote.environmentRef(),"v1")).verified());
        assertFalse(source.descriptor(new ProviderBindingPolicy.ProviderConfig("qca",remote.accountScopeRef(),new ManagedProtocol.EnvironmentRef("local","actual-env",List.of("task","conversation")),"v1")).verified());
        assertFalse(source.descriptor(remote).supports(Set.of("background-agent")));
        var executors=org.mockito.Mockito.mock(com.aliyun.autowonder.executor.ExecutorDao.class);var row=new ExecutorDO();row.setTenantId(1L);row.setManagementMode("managed");row.setRuntimeInstanceId(9L);
        org.mockito.Mockito.when(executors.findById(20L)).thenReturn(row);
        var policy=new ProviderBindingPolicy(executors,null,new ManagedCompatibilityGate(true,()->true,Set.of("v1")),null,null);
        assertThrows(com.aliyun.autowonder.common.error.BizException.class,()->policy.replaceProvider(new ProviderBindingPolicy.BindingId(1,20),remote,1));
    }
    @Test void onlyLiveManagedQcaBindingsUseFullDispatchCapacity() {
        var executors=org.mockito.Mockito.mock(com.aliyun.autowonder.executor.ExecutorDao.class);
        var qca=new ExecutorDO();qca.setId(20L);qca.setManagementMode("managed");qca.setProviderId("qca");
        var local=new ExecutorDO();local.setId(21L);local.setManagementMode("managed");local.setProviderId("qoder");
        var legacy=new ExecutorDO();legacy.setId(22L);legacy.setClientKind("QODER_CLI");
        var unmanagedQca=new ExecutorDO();unmanagedQca.setId(23L);unmanagedQca.setProviderId("qca");
        for(var row:List.of(qca,local,legacy,unmanagedQca)) org.mockito.Mockito.when(executors.findById(row.getId())).thenReturn(row);
        var policy=new ProviderBindingPolicy(executors,null,null,null,null);
        assertTrue(policy.usesFullDispatchCapacity(20));
        assertFalse(policy.usesFullDispatchCapacity(21));
        assertFalse(policy.usesFullDispatchCapacity(22));
        assertFalse(policy.usesFullDispatchCapacity(23));
        assertFalse(policy.usesFullDispatchCapacity(24), "missing rows keep the conservative reservation");
    }
    @Test void qcaTaskOnlyIsVerifiedAndEligibleButConversationIsRejectedBeforeDispatch() throws Exception {
        var executors=org.mockito.Mockito.mock(com.aliyun.autowonder.executor.ExecutorDao.class);
        var instances=org.mockito.Mockito.mock(RuntimeInstanceDao.class);
        var row=new ExecutorDO();row.setId(20L);row.setTenantId(7L);row.setManagementMode("managed");
        row.setRuntimeInstanceId(10L);row.setWorkerGeneration(4L);row.setConfigVersion(3);row.setObservedConfigVersion(3L);row.setDesiredState("READY");
        var instance=new RuntimeInstanceDO();instance.setLifecycleState("READY");instance.setAdmissionState("OPEN");
        org.mockito.Mockito.when(executors.findById(20L)).thenReturn(row);
        org.mockito.Mockito.when(instances.findById(7L,10L)).thenReturn(instance);
        var policy=new ProviderBindingPolicy(executors,instances,new ManagedCompatibilityGate(true,()->true,Set.of("v1")),null,null);
        policy.setDescriptorSources(List.of(new QcaProviderDescriptorSource()));
        var qca=new ProviderBindingPolicy.ProviderConfig("qca","aw-qca:"+java.util.UUID.randomUUID(),
                new ManagedProtocol.EnvironmentRef("remote","actual-env",List.of("task")),"v1");
        row.setProviderId("qca");row.setProviderIdentity(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(qca));
        assertTrue(policy.verified(qca));
        assertTrue(policy.eligible(20,false,Set.of("task")));
        assertFalse(policy.eligible(20,false,Set.of("conversation")));
        assertFalse(policy.eligible(20,true,Set.of("conversation")));
        assertFalse(policy.eligible(20,false,Set.of("task","conversation")));
        for(String provider:List.of("qoder","qodercn","claude","codex")) {
            row.setProviderId(provider);row.setProviderIdentity(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(config(provider)));
            assertTrue(policy.verified(config(provider)));
            assertTrue(policy.eligible(20,false,Set.of("task","conversation")));
        }
        policy.setDescriptorSources(List.of((provider,version)->new ProviderBindingPolicy.Descriptor(provider,version,Set.of("task"),true)));
        assertFalse(policy.verified(config("qoder")), "Every non-QCA provider still requires both capabilities");
        assertFalse(policy.verified(config("test-remote")), "Trusted fake sources retain the original verification requirement");
    }
    @Test void qcaConversationDescriptorRequiresExplicitBindingCapability() {
        var source=new QcaProviderDescriptorSource();
        String account="aw-qca:"+java.util.UUID.randomUUID();
        var original=new ProviderBindingPolicy.ProviderConfig("qca",account,
                new ManagedProtocol.EnvironmentRef("remote","binding",List.of("task")),"v1");
        var conversation=new ProviderBindingPolicy.ProviderConfig("qca",account,
                new ManagedProtocol.EnvironmentRef("remote","binding",List.of("task","conversation")),"v1");
        assertTrue(source.descriptor(original).supports(Set.of("task")));
        assertFalse(source.descriptor(original).supports(Set.of("conversation")));
        assertTrue(source.descriptor(conversation).supports(Set.of("task","conversation")));
        assertFalse(source.descriptor(new ProviderBindingPolicy.ProviderConfig("qca",account,
                new ManagedProtocol.EnvironmentRef("remote","binding",List.of("conversation")),"v1")).verified());
        assertFalse(source.descriptor(new ProviderBindingPolicy.ProviderConfig("qca",account,
                new ManagedProtocol.EnvironmentRef("remote","binding",List.of("task","conversation","conversation")),"v1")).verified());
    }
    @Test void qcaConversationRequiresTheCurrentWorkerProtocolWithoutBlockingTasks() throws Exception {
        var executors=org.mockito.Mockito.mock(com.aliyun.autowonder.executor.ExecutorDao.class);
        var instances=org.mockito.Mockito.mock(RuntimeInstanceDao.class);
        var presence=org.mockito.Mockito.mock(com.aliyun.autowonder.websocket.PresenceManager.class);
        var binding=new ExecutorDO();binding.setId(20L);binding.setTenantId(7L);binding.setManagementMode("managed");
        binding.setProviderId("qca");binding.setRuntimeInstanceId(10L);binding.setWorkerGeneration(4L);
        binding.setConfigVersion(3);binding.setObservedConfigVersion(3L);binding.setDesiredState("READY");
        String account="aw-qca:"+java.util.UUID.randomUUID();
        var identity=new ProviderBindingPolicy.ProviderConfig("qca",account,
                new ManagedProtocol.EnvironmentRef("remote","binding",List.of("task","conversation")),"v1");
        binding.setProviderIdentity(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(identity));
        var instance=new RuntimeInstanceDO();instance.setLifecycleState("READY");instance.setAdmissionState("OPEN");
        org.mockito.Mockito.when(executors.findById(20L)).thenReturn(binding);
        org.mockito.Mockito.when(instances.findById(7L,10L)).thenReturn(instance);
        org.mockito.Mockito.when(presence.runtimeManagerOnline(7L,10L)).thenReturn(true);
        var policy=new ProviderBindingPolicy(executors,instances,new ManagedCompatibilityGate(true,()->true,Set.of("v1")),null,null);
        policy.setDescriptorSources(List.of(new QcaProviderDescriptorSource()));policy.setPresence(presence);
        assertTrue(policy.eligible(20,false,Set.of("task")));
        assertFalse(policy.eligible(20,false,Set.of("conversation")));
        org.mockito.Mockito.when(presence.supportsProtocolFeature(20L,"QCA_CONVERSATION_V1")).thenReturn(true);
        assertTrue(policy.eligible(20,false,Set.of("conversation")));
        assertTrue(policy.eligible(20,true,Set.of("conversation")));
        binding.setObservedConfigVersion(2L);assertFalse(policy.eligible(20,false,Set.of("conversation")));
        binding.setObservedConfigVersion(3L);
        binding.setProviderIdentity(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                new ProviderBindingPolicy.ProviderConfig("qca",account,new ManagedProtocol.EnvironmentRef("remote","binding",List.of("task")),"v1")));
        assertFalse(policy.eligible(20,false,Set.of("conversation")));
        assertTrue(policy.eligible(20,false,Set.of("task")));
    }
    @Test void qcaConversationCapableBindingsKeepTheInteractionCapacityReservation() throws Exception {
        var executors=org.mockito.Mockito.mock(com.aliyun.autowonder.executor.ExecutorDao.class);
        var binding=new ExecutorDO();binding.setId(20L);binding.setManagementMode("managed");binding.setProviderId("qca");
        String account="aw-qca:"+java.util.UUID.randomUUID();
        binding.setProviderIdentity(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                new ProviderBindingPolicy.ProviderConfig("qca",account,new ManagedProtocol.EnvironmentRef("remote","binding",List.of("task","conversation")),"v1")));
        org.mockito.Mockito.when(executors.findById(20L)).thenReturn(binding);
        var policy=new ProviderBindingPolicy(executors,null,null,null,null);
        assertFalse(policy.usesFullDispatchCapacity(20));
    }
    @Test void localVerifiedCatalogIncludesClaudeAndCodexButRejectsUnknownProvidersAndNonLocalOrV2() {
        var policy=new ProviderBindingPolicy(null,null,null,null,null);
        for(String provider:List.of("qoder","qodercn","claude","codex"))
            assertTrue(policy.verified(config(provider)),provider);
        for(String provider:List.of("cursor","qca","unknown")) assertFalse(policy.verified(config(provider)),provider);
        var remote=new ManagedProtocol.EnvironmentRef("remote","root-a",List.of());
        for(String provider:List.of("claude","codex")) {
            assertFalse(policy.verified(new ProviderBindingPolicy.ProviderConfig(provider,"account-a",remote,"v1")),provider);
            assertFalse(policy.verified(new ProviderBindingPolicy.ProviderConfig(provider,"account-a",local,"v2")),provider);
        }
    }
    @Test void unsupportedCapabilitiesRejectedBeforeDispatch() {
        var descriptor = new ProviderBindingPolicy.Descriptor("provider-a", "v1", Set.of("conversation"), true);
        assertFalse(descriptor.supports(Set.of("remote-browser")));
        assertTrue(descriptor.supports(Set.of("conversation")));
        assertFalse(new ProviderBindingPolicy.Descriptor("provider-a", "v1", Set.of("conversation"), false)
                .supports(Set.of("conversation")));
    }
    @Test void managedDeleteConsumesOnlyAcceptedClosedCurrentGenerationStopProof() throws Exception {
        var instances=org.mockito.Mockito.mock(RuntimeInstanceDao.class);var operations=org.mockito.Mockito.mock(RuntimeInstanceOperationDao.class);
        var policy=new ProviderBindingPolicy(null,instances,new ManagedCompatibilityGate(true,()->true,Set.of("v1")),null,null);
        org.springframework.test.util.ReflectionTestUtils.setField(policy,"retirementOperations",operations);
        var binding=new ExecutorDO();binding.setId(20L);binding.setTenantId(7L);binding.setRuntimeInstanceId(10L);binding.setWorkerGeneration(4L);binding.setDesiredState("STOPPED");
        var instance=new RuntimeInstanceDO();instance.setLifecycleState("STOPPED");instance.setCommitRevision(9L);org.mockito.Mockito.when(instances.lockById(7L,10L)).thenReturn(instance);
        assertThrows(com.aliyun.autowonder.common.error.BizException.class,()->policy.requireRetired(binding));
        var source=new ManagedProtocol.WorkerSnapshot(ManagedProtocol.Decimal.of(20),ManagedProtocol.Decimal.of(4),"unit","birth","/data",ManagedProtocol.Decimal.of(1),"IDLE",List.of(),List.of(),"proxy");
        var boot=new ManagedProtocol.BootRecord(ManagedProtocol.Decimal.of(9),"a".repeat(64),null,null,"CLOSED");
        var op=new RuntimeInstanceOperationDO();op.setReceipt(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(new RuntimeInstanceOperationService.StopProof("stop",ManagedProtocol.Decimal.of(1),"a".repeat(64),boot,List.of(new RuntimeInstanceOperationService.ClosedWorker(source,true,true,true)))));
        org.mockito.Mockito.when(operations.findLatestCommittedStop(7L,10L)).thenReturn(op);
        assertDoesNotThrow(()->policy.requireRetired(binding));binding.setWorkerGeneration(5L);assertThrows(com.aliyun.autowonder.common.error.BizException.class,()->policy.requireRetired(binding));
    }
}
