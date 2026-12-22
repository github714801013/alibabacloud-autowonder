package com.aliyun.autowonder.runtimeinstance;
import com.aliyun.autowonder.executor.*;
import com.aliyun.autowonder.executor.dto.*;
import com.aliyun.autowonder.agent.*;
import com.aliyun.autowonder.websocket.PresenceManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class RuntimeManagementServiceTest {
    final RuntimeInstanceService control=mock(RuntimeInstanceService.class);
    final RuntimeInstanceDao instances=mock(RuntimeInstanceDao.class);
    final RuntimeInstanceOperationDao operations=mock(RuntimeInstanceOperationDao.class);
    final ExecutorDao executors=mock(ExecutorDao.class);
    final PresenceManager presence=mock(PresenceManager.class);
    final AgentDao agents=mock(AgentDao.class);
    final ExecutorService creator=mock(ExecutorService.class);
    final ProviderBindingPolicy providers=mock(ProviderBindingPolicy.class);
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final RuntimeManagementService service=new RuntimeManagementService(control,instances,operations,executors,presence,agents,creator,providers,jdbc);
    final RuntimeInstanceService.AuthenticatedPrincipal actor=new RuntimeInstanceService.AuthenticatedPrincipal(1,1);
    RuntimeInstanceDO row(long id) {
        var r=new RuntimeInstanceDO();r.setId(id);r.setTenantId(1L);r.setWorkspaceAuthorization("1");r.setInstallationId("install-"+id);
        r.setLifecycleState("REGISTERED");r.setAdmissionState("CLOSED");r.setDesiredRevision(2L);r.setObservedRevision(0L);r.setManagerEpoch(1L);
        return r;
    }
    @Test void activeOperationIsReadByExactPointerOutsideHistoryPage() {
        var instance=row(9); instance.setActiveOperationId(999L);
        when(instances.findById(1L,9L)).thenReturn(instance);
        when(executors.listManagedByInstance(1L,9L,0L,100)).thenReturn(List.of());
        when(operations.listByInstance(1L,9L,0L,100)).thenReturn(List.of());
        var current=new RuntimeInstanceOperationDO(); current.setRequestId("current"); current.setOperationType("UPGRADE"); current.setPhase("STAGING");
        when(operations.findById(1L,9L,999L)).thenReturn(current);
        var detail=service.detail(actor,9,0,0);
        assertEquals("current",detail.activeOperation().requestId());
        assertTrue(detail.operations().isEmpty());
        verify(operations).findById(1L,9L,999L);
    }
    @Test void normalLongWorkspaceAndRequestProduceStableNativeSafeInstallationIdentity() {
        var install=new RuntimeManagementService.OnboardingInstall("awtest","/var/lib/awtest","/etc/trust.pub","key","/usr/bin/node","/opt/qoder","qoder","/opt/helpers","/etc/ca.pem");
        var longActor=new RuntimeInstanceService.AuthenticatedPrincipal(1234567890123456L,1234567890123456L);
        when(control.registerOnboarding(any(),eq(longActor),anyString())).thenAnswer(a->new RuntimeInstanceService.InstanceRegistration(ManagedProtocol.Decimal.of(9),((RuntimeInstanceService.RegistrationRequest)a.getArgument(0)).installationId(),"private"));
        var request=new RuntimeManagementService.OnboardingRequest("normalg1-1234567890123456789012345678901234567890","name","https://runtime.example","/root/private",install);
        var first=service.onboarding(longActor,request);var replay=service.onboarding(longActor,request);
        assertEquals(64,first.registration().installationId().length());assertTrue(first.registration().installationId().matches("[A-Za-z0-9_-]{1,64}"));
        assertEquals(first.registration().installationId(),replay.registration().installationId());assertEquals(first.request(),replay.request());
        var shortActor=new RuntimeInstanceService.AuthenticatedPrincipal(1,1);
        when(control.registerOnboarding(any(),eq(shortActor),eq("short"))).thenReturn(new RuntimeInstanceService.InstanceRegistration(ManagedProtocol.Decimal.of(10),"onboard-1-1-short","private"));
        assertEquals("onboard-1-1-short",service.onboarding(shortActor,new RuntimeManagementService.OnboardingRequest("short","name","https://runtime.example","/root/private",install)).registration().installationId());
    }
    @Test void derivedIdentityKeeps64AndHashes65WithoutCrossWorkspaceCollision() {
        var install=new RuntimeManagementService.OnboardingInstall("awtest","/var/lib/awtest","/etc/trust.pub","key","/usr/bin/node","/opt/qoder","qoder","/opt/helpers","/etc/ca.pem");
        when(control.registerOnboarding(any(),any(),anyString())).thenAnswer(a->new RuntimeInstanceService.InstanceRegistration(ManagedProtocol.Decimal.of(9),((RuntimeInstanceService.RegistrationRequest)a.getArgument(0)).installationId(),"private"));
        var a=new RuntimeInstanceService.AuthenticatedPrincipal(1,1);var b=new RuntimeInstanceService.AuthenticatedPrincipal(1,2);
        var at64=new RuntimeManagementService.OnboardingRequest("r".repeat(52),"name","https://runtime.example","/root/private",install);
        var at65=new RuntimeManagementService.OnboardingRequest("r".repeat(53),"name","https://runtime.example","/root/private",install);
        assertEquals("onboard-1-1-"+"r".repeat(52),service.onboarding(a,at64).registration().installationId());
        String hashed=service.onboarding(a,at65).registration().installationId();assertEquals(64,hashed.length());
        assertNotEquals(hashed,service.onboarding(b,at65).registration().installationId());
        var max=new RuntimeInstanceService.AuthenticatedPrincipal(Long.MAX_VALUE,Long.MAX_VALUE);
        var maxRequest=new RuntimeManagementService.OnboardingRequest("r".repeat(64),"name","https://runtime.example","/root/private",install);
        assertEquals(64,service.onboarding(max,maxRequest).registration().installationId().length());
    }
    @Test void installationIdentityBoundaryAndOldInvalidRegistrationAreExplicit() {
        assertDoesNotThrow(()->new RuntimeInstanceService.RegistrationRequest("a".repeat(64),"name"));
        assertThrows(IllegalArgumentException.class,()->new RuntimeInstanceService.RegistrationRequest("a".repeat(65),"name"));
        assertThrows(IllegalArgumentException.class,()->new RuntimeInstanceService.RegistrationRequest("unsafe.id","name"));
        assertThrows(IllegalArgumentException.class,()->new RuntimeInstanceService.RegistrationRequest("-x","name"));
        assertThrows(IllegalArgumentException.class,()->new RuntimeInstanceService.RegistrationRequest("_x","name"));
        assertDoesNotThrow(()->new RuntimeInstanceService.RegistrationRequest("a_-1","name"));
        var install=new RuntimeManagementService.OnboardingInstall("awtest","/var/lib/awtest","/etc/trust.pub","key","/usr/bin/node","/opt/qoder","qoder","/opt/helpers","/etc/ca.pem");
        var large=new RuntimeInstanceService.AuthenticatedPrincipal(Long.MAX_VALUE,Long.MAX_VALUE);
        String request="r".repeat(64),old="onboard-"+Long.MAX_VALUE+"-"+Long.MAX_VALUE+"-"+request;
        when(instances.findByInstallation(Long.MAX_VALUE,old)).thenReturn(row(9));
        assertThrows(IllegalStateException.class,()->service.onboarding(large,new RuntimeManagementService.OnboardingRequest(request,"name","https://runtime.example","/root/private",install)));
        verify(control,never()).registerOnboarding(any(),any(),any());
    }
    @Test void independentSameHostInstancesStayUnreadyUntilObservedAndDetachedDoesNotTouchWorkers() {
        var a=row(9);var b=row(10);
        assertNotEquals(service.summary(a).installationId(),service.summary(b).installationId());
        assertEquals("REGISTERED",service.summary(a).lifecycleState());
        assertFalse(service.summary(a).managerOnline());
        assertNull(service.summary(a).observedRelease());
        a.setResourceSummary("{\"blocked\":{\"code\":\"INVENTORY_UNAVAILABLE\",\"evidence\":\"private-path\"}}");
        assertEquals("INVENTORY_UNAVAILABLE",service.summary(a).reasonCode());
        assertFalse(service.summary(a).toString().contains("private-path"));
        verifyNoInteractions(executors,creator);
    }
    @Test void recoveryReasonAndStageArePublicButPrivateDiagnosticsAreNot() {
        var r=row(9);
        r.setResourceSummary("{\"reasonCode\":\"RESOURCE_INDEX_UNAVAILABLE\",\"blocked\":{\"code\":\"RESOURCE_INDEX_UNAVAILABLE\",\"failureStage\":\"WORKER_ATTACH\",\"evidence\":\"private-path\",\"error\":\"secret-token\"}}");
        var summary=service.summary(r);
        assertEquals("RESOURCE_INDEX_UNAVAILABLE",summary.reasonCode());
        assertEquals("WORKER_ATTACH",summary.reasonStage());
        assertFalse(summary.toString().contains("private-path"));
        assertFalse(summary.toString().contains("secret-token"));
        for (String stage:List.of("MANAGER_READINESS","READINESS_BOOT_RECORD","READINESS_PROXY","PROXY_RESTORE")) {
            r.setResourceSummary("{\"reasonCode\":\"INVENTORY_UNAVAILABLE\",\"blocked\":{\"failureStage\":\""+stage+"\",\"error\":\"secret-token\"}}");
            assertEquals(stage,service.summary(r).reasonStage());
            assertEquals("INVENTORY_UNAVAILABLE",service.summary(r).reasonCode());
            assertFalse(service.summary(r).toString().contains("secret-token"));
        }
        r.setResourceSummary("{\"blocked\":{\"failureStage\":\"secret-token\",\"code\":\"secret-token\"}}");
        assertNull(service.summary(r).reasonStage());assertNull(service.summary(r).reasonCode());
        r.setResourceSummary("{}");assertNull(service.summary(r).reasonStage());assertNull(service.summary(r).reasonCode());
    }
    @Test void actorDetailIsWorkspaceScopedBoundedAndSecretFree() {
        var row=row(9);row.setCredentialRef("private");row.setResourceSummary("private internal paths");
        when(instances.findById(1L,9L)).thenReturn(row);
        when(executors.listManagedByInstance(1L,9L,4L,100)).thenReturn(List.of());
        when(operations.listByInstance(1L,9L,5L,100)).thenReturn(List.of());
        var detail=service.detail(actor,9,4,5);
        assertFalse(detail.toString().contains("private"));
        verify(executors).listManagedByInstance(1L,9L,4L,100);
        verify(operations).listByInstance(1L,9L,5L,100);
        row.setWorkspaceAuthorization("2");
        assertThrows(SecurityException.class,()->service.detail(actor,9,0,0));
        assertThrows(IllegalArgumentException.class,()->service.detail(actor,9,-1,0));
    }
    @Test void bindingRowsReportAgentNameModelAndConcurrencyForLocalAndCloudWithOneAgentLookup() {
        when(instances.findById(1L,9L)).thenReturn(row(9));
        var local=new ExecutorDO();local.setId(20L);local.setTenantId(1L);local.setAgentId(8L);local.setName("local");local.setManagementMode("managed");
        local.setProviderId("qoder");local.setConfigVersion(1);local.setLaunchConfig("{\"model\":\"qmodel\",\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":4}");
        var cloud=new ExecutorDO();cloud.setId(21L);cloud.setTenantId(1L);cloud.setAgentId(12L);cloud.setName("cloud");cloud.setManagementMode("managed");
        cloud.setProviderId("qca");cloud.setConfigVersion(1);cloud.setClientKind("QODER_CLOUD_AGENT");cloud.setLaunchConfig("{\"model\":\"auto\",\"memoryMode\":\"none\",\"maxConcurrentDispatches\":2}");
        var unknown=new ExecutorDO();unknown.setId(22L);unknown.setTenantId(1L);unknown.setAgentId(13L);unknown.setName("bare");unknown.setManagementMode("managed");unknown.setProviderId("qoder");unknown.setConfigVersion(1);
        when(executors.listManagedByInstance(1L,9L,0L,100)).thenReturn(List.of(local,cloud,unknown));
        when(operations.listByInstance(1L,9L,0L,100)).thenReturn(List.of());
        var developer=new AgentDO();developer.setId(8L);developer.setTenantId(1L);developer.setName("Developer");
        var reviewer=new AgentDO();reviewer.setId(12L);reviewer.setTenantId(1L);reviewer.setName("Reviewer");
        when(agents.listByIds(eq(1L),any())).thenReturn(List.of(developer,reviewer));
        service.setConcurrencyPolicy(new com.aliyun.autowonder.executor.ExecutorConcurrencyPolicy());
        var wire=new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(service.detail(actor,9,0,0)).get("bindings");
        assertEquals("Developer",wire.get(0).path("agentName").asText());assertEquals("qmodel",wire.get(0).path("model").asText());
        assertEquals(4,wire.get(0).path("maxConcurrentDispatches").asInt());
        assertEquals("Reviewer",wire.get(1).path("agentName").asText());assertEquals("auto",wire.get(1).path("model").asText());
        assertEquals(2,wire.get(1).path("maxConcurrentDispatches").asInt());
        assertTrue(wire.get(2).has("agentName"));assertTrue(wire.get(2).path("agentName").isNull());
        assertTrue(wire.get(2).path("model").isNull());assertTrue(wire.get(2).path("maxConcurrentDispatches").isNull());
        assertEquals(10,wire.get(0).path("maxConcurrentDispatchesCeiling").asInt());
        assertEquals(9999,wire.get(1).path("maxConcurrentDispatchesCeiling").asInt());
        assertEquals(10,wire.get(2).path("maxConcurrentDispatchesCeiling").asInt());
        assertEquals("13",wire.get(2).path("agentId").asText());
        verify(agents,times(1)).listByIds(eq(1L),any());verify(agents,never()).findById(anyLong());
    }
    @Test void bindingCeilingUsesTheFrozenBindingCeilingNotTheLiveRelease() {
        var instance=row(9);instance.setObservedRelease("0.4.7");
        when(instances.findById(1L,9L)).thenReturn(instance);
        var local=new ExecutorDO();local.setId(20L);local.setTenantId(1L);local.setAgentId(8L);local.setName("local");local.setManagementMode("managed");
        local.setProviderId("qoder");local.setConfigVersion(1);local.setLaunchConfig("{\"model\":\"qmodel\",\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":9999}");
        when(executors.listManagedByInstance(1L,9L,0L,100)).thenReturn(List.of(local));
        when(operations.listByInstance(1L,9L,0L,100)).thenReturn(List.of());
        service.setConcurrencyPolicy(new com.aliyun.autowonder.executor.ExecutorConcurrencyPolicy());
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        // An upgraded release alone must not raise the ceiling of an existing config version.
        assertEquals(10,mapper.valueToTree(service.detail(actor,9,0,0)).get("bindings").get(0).path("maxConcurrentDispatchesCeiling").asInt());
        // Saving again freezes the wider ceiling into the new config version.
        local.setLaunchConfig("{\"model\":\"qmodel\",\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":9999,\"managedConcurrencyCeiling\":9999}");
        assertEquals(9999,mapper.valueToTree(service.detail(actor,9,0,0)).get("bindings").get(0).path("maxConcurrentDispatchesCeiling").asInt());
    }

    @Test void bindingCeilingIsAbsentWithoutAPolicy() {
        when(instances.findById(1L,9L)).thenReturn(row(9));
        var local=new ExecutorDO();local.setId(20L);local.setTenantId(1L);local.setAgentId(8L);local.setName("local");local.setManagementMode("managed");
        local.setProviderId("qoder");local.setConfigVersion(1);local.setLaunchConfig("{\"model\":\"qmodel\",\"maxConcurrentDispatches\":4}");
        when(executors.listManagedByInstance(1L,9L,0L,100)).thenReturn(List.of(local));
        when(operations.listByInstance(1L,9L,0L,100)).thenReturn(List.of());
        var wire=new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(service.detail(actor,9,0,0)).get("bindings");
        assertTrue(wire.get(0).path("maxConcurrentDispatchesCeiling").isNull());
    }

    @Test void bindingCreationFreezesTheCeilingForLocalAndCloudProviders() {
        var instance=row(9);instance.setObservedRelease("0.4.6");
        var binding=new ExecutorDO();binding.setId(20L);binding.setTenantId(1L);binding.setProviderId("qoder");binding.setConfigVersion(1);
        binding.setManagementMode("managed");
        binding.setLaunchConfig("{\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":9999}");
        when(executors.findById(20L)).thenReturn(binding);
        service.setConcurrencyPolicy(new com.aliyun.autowonder.executor.ExecutorConcurrencyPolicy());

        var merged=org.mockito.ArgumentCaptor.forClass(Object.class);
        service.freezeManagedLaunchConfig(1L,20L,instance,false);
        verify(jdbc).update(org.mockito.ArgumentMatchers.anyString(),merged.capture(),
                org.mockito.ArgumentMatchers.eq(1L),org.mockito.ArgumentMatchers.eq(20L));
        assertTrue(((String)merged.getValue()).contains("\"managedConcurrencyCeiling\":10"));

        clearInvocations(jdbc);
        service.freezeManagedLaunchConfig(1L,20L,instance,true);
        verify(jdbc).update(org.mockito.ArgumentMatchers.anyString(),merged.capture(),
                org.mockito.ArgumentMatchers.eq(1L),org.mockito.ArgumentMatchers.eq(20L));
        assertTrue(((String)merged.getValue()).contains("\"managedConcurrencyCeiling\":9999"));

        // A not-yet-observed instance falls back to the live worker, which is conservative here.
        clearInvocations(jdbc);
        binding.setLaunchConfig("{\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":9999}");
        service.freezeManagedLaunchConfig(1L,20L,null,false);
        verify(jdbc).update(org.mockito.ArgumentMatchers.anyString(),merged.capture(),
                org.mockito.ArgumentMatchers.eq(1L),org.mockito.ArgumentMatchers.eq(20L));
        assertTrue(((String)merged.getValue()).contains("\"managedConcurrencyCeiling\":10"));
    }

    @Test void bindingCreationFreezeSkipsMissingForeignOrUnchangedConfigs() {
        var instance=row(9);instance.setObservedRelease("0.4.6");
        when(executors.findById(20L)).thenReturn(null);
        service.freezeManagedLaunchConfig(1L,20L,instance,false);
        verify(jdbc,never()).update(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyLong());

        var binding=new ExecutorDO();binding.setId(21L);binding.setTenantId(2L);binding.setConfigVersion(1);
        binding.setLaunchConfig("{\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":9999}");
        when(executors.findById(21L)).thenReturn(binding);
        // Foreign tenant and a missing config both leave the row untouched.
        service.freezeManagedLaunchConfig(1L,21L,instance,false);
        binding.setTenantId(1L);binding.setLaunchConfig(null);
        service.freezeManagedLaunchConfig(1L,21L,instance,false);
        // An unchanged annotation is not rewritten, even without a policy.
        binding.setLaunchConfig("{\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":9999,\"managedConcurrencyCeiling\":10}");
        service.freezeManagedLaunchConfig(1L,21L,null,false);
        verify(jdbc,never()).update(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyLong());
    }

    @Test void installAndMigrationAndProviderQualificationsAreIndependentAndClosed() {
        var q=service.installationContract();
        assertFalse(q.newManagedInstall().enabled());assertEquals("NATIVE_OPEN_NOT_QUALIFIED",q.newManagedInstall().reason());
        assertTrue(q.onboarding().available());assertEquals("autowonder",q.onboarding().executable());
        assertFalse(q.legacyMigration().enabled());assertFalse(q.neutralProviderPath().enabled());
        assertNotEquals(q.newManagedInstall().reason(),q.legacyMigration().reason());
    }
    @Test void pureAppendPreservesTheControlFenceOnlyForCapableManagers() {
        var row=row(9);row.setAdmissionState("OPEN");when(instances.findById(1L,9L)).thenReturn(row);when(instances.lockById(1L,9L)).thenReturn(row);
        var agent=new AgentDO();agent.setId(8L);agent.setTenantId(1L);when(agents.findById(8L)).thenReturn(agent);
        var req=new CreateExecutorRequest();req.setName("worker");req.setClientKind("QODER_CLI");
        var issued=new IssuedExecutorVO();issued.setId(7L);issued.setToken("SECRET");
        when(creator.create(8,req,1,3)).thenReturn(issued);when(providers.verified(any())).thenReturn(true);
        when(jdbc.queryForList(anyString(),eq(1L),eq(9L),eq("request-1"))).thenReturn(List.of());
        when(jdbc.update(anyString(),any(),any(),any(),any(),any(),any(),any())).thenReturn(1);
        row.setLifecycleState("READY");
        row.setObservedRevision(2L);
        row.setResourceSummary("{\"independentWorkerStartup\":true}");
        service.createBinding(actor,9,3,new RuntimeManagementService.CreateBinding("request-1",8,req,null,null,null,null));
        assertEquals(2L, row.getDesiredRevision());
        assertEquals("OPEN", row.getAdmissionState());
        verify(instances,never()).updateState(any(),anyLong(),anyLong());
    }

    @Test void managedCreateReusesLaunchValidationNeverReturnsPlaintextAndBumpsInstanceRevision() throws Exception {
        var row=row(9);row.setAdmissionState("OPEN");when(instances.findById(1L,9L)).thenReturn(row);when(instances.lockById(1L,9L)).thenReturn(row);
        var agent=new AgentDO();agent.setId(8L);agent.setTenantId(1L);when(agents.findById(8L)).thenReturn(agent);
        var req=new CreateExecutorRequest();req.setName("worker");req.setClientKind("QODER_CLI");
        var issued=new IssuedExecutorVO();issued.setId(7L);issued.setToken("SECRET");
        when(creator.create(8,req,1,3)).thenReturn(issued);when(providers.verified(any())).thenReturn(true);
        when(jdbc.queryForList(anyString(),eq(1L),eq(9L),eq("request-1"))).thenReturn(List.of());
        when(jdbc.update(anyString(),any(),any(),any(),any(),any(),any(),any())).thenReturn(1);when(instances.updateState(row,1L,2L)).thenReturn(1);
        var result=service.createBinding(actor,9,3,new RuntimeManagementService.CreateBinding("request-1",8,req,null,null,null,null));
        assertEquals(Map.of("executorId","7"),result);assertFalse(result.toString().contains("SECRET"));assertEquals(3L,row.getDesiredRevision());assertEquals("CLOSED",row.getAdmissionState());
        verify(creator).create(8,req,1,3);
        String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(req)));
        when(jdbc.queryForList(anyString(),eq(1L),eq(9L),eq("request-1"))).thenReturn(List.of(Map.of("id",7L,"agent_id",8L,"name","worker","client_kind","QODER_CLI","runtime_binding_request_sha256",hash)));
        assertEquals(result,service.createBinding(actor,9,3,new RuntimeManagementService.CreateBinding("request-1",8,req,null,null,null,null)));
        verify(creator,times(1)).create(anyLong(),any(),anyLong(),anyLong());
        req.setModel("changed");
        assertThrows(IllegalStateException.class,()->service.createBinding(actor,9,3,new RuntimeManagementService.CreateBinding("request-1",8,req,null,null,null,null)));
    }
    @Test void managedCreateSupportsClaudeAndCodexWithCanonicalKindProviderIdentityAndStableReplay() throws Exception {
        for (String[] entry : new String[][]{{" claude_code ", "CLAUDE_CODE", "claude"}, {"CODEX_CLI", "CODEX_CLI", "codex"}}) {
            var row=row(9);row.setAdmissionState("OPEN");when(instances.findById(1L,9L)).thenReturn(row);when(instances.lockById(1L,9L)).thenReturn(row);
            var agent=new AgentDO();agent.setId(8L);agent.setTenantId(1L);when(agents.findById(8L)).thenReturn(agent);
            var req=new CreateExecutorRequest();req.setName("worker");req.setClientKind(entry[0]);
            var issued=new IssuedExecutorVO();issued.setId(7L);issued.setToken("SECRET");
            when(creator.create(8,req,1,3)).thenReturn(issued);when(providers.verified(any())).thenReturn(true);
            when(jdbc.queryForList(anyString(),eq(1L),eq(9L),eq("request-1"))).thenReturn(List.of());
            when(jdbc.update(anyString(),any(),any(),any(),any(),any(),any(),any())).thenReturn(1);when(instances.updateState(row,1L,2L)).thenReturn(1);
            var result=service.createBinding(actor,9,3,new RuntimeManagementService.CreateBinding("request-1",8,req,null,null,null,null));
            assertEquals(Map.of("executorId","7"),result);assertFalse(result.toString().contains("SECRET"));
            assertEquals(entry[1],req.getClientKind());
            assertEquals(3L,row.getDesiredRevision());assertEquals("CLOSED",row.getAdmissionState());
            verify(providers).verified(argThat(c -> entry[2].equals(c.providerId()) && "local".equals(c.environmentRef().kind())));
            verify(jdbc).update(anyString(),eq(9L),eq(entry[2]),contains("\"providerId\":\""+entry[2]+"\""),eq("request-1"),anyString(),eq(1L),eq(7L));
            verify(creator).create(8,req,1,3);
            String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(req)));
            when(jdbc.queryForList(anyString(),eq(1L),eq(9L),eq("request-1"))).thenReturn(List.of(Map.of("id",7L,"agent_id",8L,"name","worker","client_kind",entry[1],"runtime_binding_request_sha256",hash)));
            assertEquals(result,service.createBinding(actor,9,3,new RuntimeManagementService.CreateBinding("request-1",8,req,null,null,null,null)));
            verify(creator,times(1)).create(anyLong(),any(),anyLong(),anyLong());
            req.setModel("changed");
            assertThrows(IllegalStateException.class,()->service.createBinding(actor,9,3,new RuntimeManagementService.CreateBinding("request-1",8,req,null,null,null,null)));
            reset(providers,creator,jdbc,instances,agents);
        }
    }

    @Test void managedCreateRejectsNonCreatableKindsBeforeAnyWriteOrProviderLookup() {
        var row=row(9);row.setAdmissionState("OPEN");when(instances.findById(1L,9L)).thenReturn(row);when(instances.lockById(1L,9L)).thenReturn(row);
        var agent=new AgentDO();agent.setId(8L);agent.setTenantId(1L);when(agents.findById(8L)).thenReturn(agent);
        for (String kind : List.of("CURSOR_CLI", "QODER_CLOUD_AGENT")) {
            var req=new CreateExecutorRequest();req.setName("worker");req.setClientKind(kind);
            var error=assertThrows(com.aliyun.autowonder.common.error.BizException.class,
                    ()->service.createBinding(actor,9,3,new RuntimeManagementService.CreateBinding("request-1",8,req,null,null,null,null)));
            assertEquals("17009",error.getCode(),kind);
        }
        verifyNoInteractions(providers,creator,jdbc);
    }

    @Test void localControllerUsesTransactionalBeanWithoutQcaConfigurationAndRollsBack() {
        var db = new org.h2.jdbcx.JdbcDataSource();
        db.setURL("jdbc:h2:mem:local_route_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var localJdbc = new JdbcTemplate(db); localJdbc.execute("CREATE TABLE local_effect(id BIGINT)");
        var instance = row(9); when(instances.findById(1L,9L)).thenReturn(instance);
        when(instances.lockById(1L,9L)).thenReturn(instance);
        var agent = new AgentDO(); agent.setTenantId(1L); when(agents.findById(8L)).thenReturn(agent);
        when(providers.verified(any())).thenReturn(true);
        when(creator.create(eq(8L),any(),eq(1L),eq(3L))).thenAnswer(call -> {
            assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive(),
                    "Local route must enter the original @Transactional bean method");
            localJdbc.update("INSERT INTO local_effect VALUES(1)");
            throw new IllegalStateException("original local failure");
        });
        var proxy = new org.springframework.aop.framework.ProxyFactory(service);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new org.springframework.transaction.interceptor.TransactionInterceptor(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(db),
                new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource()));
        var controller = new RuntimeInstanceController(control, mock(RuntimeInstanceOperationService.class));
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "management", proxy.getProxy());
        com.aliyun.autowonder.context.AutoWonderContext.get().setCurrentWorkspaceId(1L);
        com.aliyun.autowonder.context.AutoWonderContext.get().setUserId(3L);
        try {
            var request = new CreateExecutorRequest(); request.setName("local"); request.setClientKind("QODER_CLI");
            var error = assertThrows(IllegalStateException.class, () -> controller.createBinding("9",
                    new RuntimeManagementService.CreateBinding("local-request",8,request,null,null,null,null)));
            assertEquals("original local failure", error.getMessage());
            assertEquals(0, localJdbc.queryForObject("SELECT COUNT(*) FROM local_effect", Integer.class));
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
        } finally { com.aliyun.autowonder.context.AutoWonderContext.destroy(); }
    }
    @Test void cloudOrchestrationNeverFallsBackToLocalCreation() {
        var instance = row(9); when(instances.findById(1L,9L)).thenReturn(instance);
        for (String kind : List.of("QODER_CLI", "qoder_cloud_agent", " QODER_CLOUD_AGENT")) {
            var request = new CreateExecutorRequest(); request.setName("local"); request.setClientKind(kind);
            var error = assertThrows(com.aliyun.autowonder.common.error.BizException.class,
                    () -> service.createRuntimeBinding(actor,9,3,new RuntimeManagementService.CreateBinding("stable",8,request,null,null,null,null)));
            assertEquals("runtime.qca.config_invalid", error.getMessageKey());
        }
        verifyNoInteractions(agents,creator);
    }
    @Test void publicOnboardingReturnsPrivateFileTemplateAndStableScopedRegistration() throws Exception {
        var registration=new RuntimeInstanceService.InstanceRegistration(ManagedProtocol.Decimal.of(99),"onboard-1-1-stable","REGISTRATION-SECRET");
        when(control.registerOnboarding(any(),eq(actor),eq("stable"))).thenReturn(registration);
        var input=new RuntimeManagementService.OnboardingRequest("stable","name","https://runtime.example","/root/private",new RuntimeManagementService.OnboardingInstall("awtest","/var/lib/awtest","/etc/autowonder/trust.pub","release-key","/usr/bin/node","/opt/qoder/qodercli","qoder","/opt/autowonder/helpers","/etc/ssl/ca.pem"));
        var bundle=service.onboarding(actor,input);
        var fresh=(Map<?,?>)bundle.request().get("install");assertEquals(Set.of("installationId","runId","user","home","stateRoot","publicKey","keyId","nodePath","qoderPath","qoderProvider","helperRoot","caPath"),fresh.keySet());assertEquals("/home/awtest",fresh.get("home"));
        assertEquals(input,new com.fasterxml.jackson.databind.ObjectMapper().readValue(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(input),RuntimeManagementService.OnboardingRequest.class));
        var explicitNull=new RuntimeManagementService.OnboardingRequest(input.requestId(),input.displayName(),input.endpoint(),input.privateDirectory(),new RuntimeManagementService.OnboardingInstall("awtest","/var/lib/awtest","/etc/autowonder/trust.pub","release-key","/usr/bin/node","/opt/qoder/qodercli","qoder","/opt/autowonder/helpers","/etc/ssl/ca.pem",null));
        assertEquals(bundle,service.onboarding(actor,explicitNull));
        assertEquals(registration,bundle.registration());assertEquals(List.of("runtime","install","/root/private/onboard-1-1-stable.install.json"),bundle.commandArguments());assertEquals("/root/private/onboard-1-1-stable.registration",bundle.request().get("registrationCredentialFile"));assertFalse(bundle.request().toString().contains("SECRET"));assertFalse(bundle.toString().contains("SECRET"));assertEquals(bundle,service.onboarding(actor,input));
    }

    RuntimeManagementService.OnboardingRequest migrationInput() throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().readValue("""
            {"requestId":"stable","displayName":"name","endpoint":"https://runtime.example","privateDirectory":"/root/private",
             "install":{"user":"awtest","stateRoot":"/var/lib/awtest","publicKey":"/etc/aw/trust.pub","keyId":"release-key","nodePath":"/usr/bin/node","qoderPath":"/opt/qoder/qodercli","qoderProvider":"qoder","helperRoot":"/opt/aw/helpers","caPath":"/etc/ssl/ca.pem",
             "migration":{"home":"/srv/awhome","handoffDirectory":"/srv/awhome/handoff","originalConfig":"/srv/awhome/install.json","request":{"handoffId":"move-1","executorId":"7","canonicalDataRoot":"/srv/awhome/workspace","storageRevision":"1","expectedMode":"legacy","targetMode":"managed",
             "source":{"qoderConfig":"/srv/awhome/.qoder","user":"awtest","home":"/srv/awhome","qoderCN":"/srv/awhome/.qodercn","cli":"/opt/qoder/qodercli","git":"/srv/awhome/.gitconfig","ssh":"/srv/awhome/.ssh","proxy":"/srv/awhome/proxy"},
             "target":{"qoderConfig":"/srv/awhome/.qoder","user":"awtest","home":"/srv/awhome","qoderCN":"/srv/awhome/.qodercn","cli":"/opt/qoder/qodercli","git":"/srv/awhome/.gitconfig","ssh":"/srv/awhome/.ssh","proxy":"/srv/awhome/proxy"},"consumers":["7"]}}}}
            """,RuntimeManagementService.OnboardingRequest.class);
    }
    @Test void normalProducerCarriesCompleteMigrationAndChecksScopedLegacyExecutor() throws Exception {
        var executor=new ExecutorDO();executor.setId(7L);executor.setTenantId(1L);executor.setAgentId(8L);executor.setClientKind("QODER_CLI");executor.setIsDeleted(0);
        when(executors.findById(7L)).thenReturn(executor);
        var input=migrationInput();var bundle=service.onboarding(actor,input);
        var install=(Map<?,?>)bundle.request().get("install");
        assertEquals("/srv/awhome",install.get("home"));
        assertEquals(new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(input.install()).get("migration"),new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(install.get("migration")));
        assertFalse(bundle.qualification().legacyMigration().enabled());
        var wire=new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(bundle.request());
        assertEquals(Set.of("qoderConfig","user","home","qoderCN","cli","git","ssh","proxy"),new HashSet<String>(){{wire.at("/install/migration/request/source").fieldNames().forEachRemaining(this::add);}});
        assertEquals("/srv/awhome/.qodercn",wire.at("/install/migration/request/source/qoderCN").asText());
        assertFalse(bundle.request().toString().contains("token"));
        verify(control).registerOnboarding(any(),eq(actor),eq("stable"));
        clearInvocations(control);
        executor.setTenantId(2L);
        assertThrows(SecurityException.class,()->service.onboarding(actor,input));
        executor.setTenantId(1L);
        assertThrows(SecurityException.class,()->service.onboarding(new RuntimeInstanceService.AuthenticatedPrincipal(1,2),input));
        executor.setClientKind("QODER_CN_CLI");
        assertThrows(SecurityException.class,()->service.onboarding(actor,input));
        executor.setClientKind("QODER_CLI");executor.setIsDeleted(1);
        assertThrows(SecurityException.class,()->service.onboarding(actor,input));
        executor.setIsDeleted(0);executor.setManagementMode("managed");
        assertThrows(SecurityException.class,()->service.onboarding(actor,input));
        verifyNoInteractions(control);
    }

    @Test void invalidMigrationContextFailsBeforeRegistration() throws Exception {
        var json=new com.fasterxml.jackson.databind.ObjectMapper();var valid=json.valueToTree(migrationInput());
        for(String pointer:List.of("/install/migration/home","/install/migration/handoffDirectory","/install/migration/originalConfig","/install/migration/request","/install/migration/request/source","/install/migration/request/target","/install/migration/request/consumers")) {
            var changed=valid.deepCopy();var parent=(com.fasterxml.jackson.databind.node.ObjectNode)changed.at(pointer.substring(0,pointer.lastIndexOf('/')));parent.remove(pointer.substring(pointer.lastIndexOf('/')+1));
            var input=json.treeToValue(changed,RuntimeManagementService.OnboardingRequest.class);
            assertThrows(IllegalArgumentException.class,()->service.onboarding(actor,input),pointer);
        }
        for(var change:List.of(Map.entry("/install/migration/home","/wrong"),Map.entry("/install/migration/originalConfig","/srv/../unsafe"),Map.entry("/install/migration/handoffDirectory","/srv//unsafe"),Map.entry("/install/migration/request/executorId","07"),Map.entry("/install/migration/request/storageRevision","9223372036854775808"),Map.entry("/install/migration/request/expectedMode","managed"),Map.entry("/install/migration/request/target/proxy","/wrong"),Map.entry("/install/stateRoot","/srv/awhome/managed"),Map.entry("/install/qoderPath","/different"))) {
            var changed=valid.deepCopy();var pointer=change.getKey();((com.fasterxml.jackson.databind.node.ObjectNode)changed.at(pointer.substring(0,pointer.lastIndexOf('/')))).put(pointer.substring(pointer.lastIndexOf('/')+1),change.getValue());
            var input=json.treeToValue(changed,RuntimeManagementService.OnboardingRequest.class);
            assertThrows(IllegalArgumentException.class,()->service.onboarding(actor,input),pointer);
        }
        // Spring MVC's normal mapper ignores unknown legacy fields. The new migration
        // subtree must remain strict even with that compatibility setting.
        var mvc=org.springframework.http.converter.json.Jackson2ObjectMapperBuilder.json().build();
        for(String pointer:List.of("/install/migration","/install/migration/request","/install/migration/request/source")) {
            var unknown=valid.deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)unknown.at(pointer)).put("credentialProof",true);
            assertThrows(com.fasterxml.jackson.core.JsonProcessingException.class,()->mvc.treeToValue(unknown,RuntimeManagementService.OnboardingRequest.class));
        }
        verifyNoInteractions(control,executors);
    }
    @Test void diagnosticConsumerUsesActualInstanceAndNeverGatesExistingOnboarding() {
        var catalog=mock(RuntimeQualificationCatalog.class);service.setQualificationCatalog(catalog);
        when(catalog.qualifiedGroups(null)).thenReturn(Set.of("defaultLocalLifecycle"));
        assertTrue(service.installationContract().newManagedInstall().enabled());assertFalse(service.installationContract().neutralProviderPath().enabled());
        var row=row(9);row.setObservedRelease("actual-old");row.setDesiredRelease("actual-new");when(instances.findById(1L,9L)).thenReturn(row);
        when(executors.listManagedByInstance(1L,9L,0L,100)).thenReturn(List.of());when(operations.listByInstance(1L,9L,0L,100)).thenReturn(List.of());
        when(catalog.qualifiedGroups(row)).thenReturn(Set.of());assertFalse(service.detail(actor,9,0,0).qualification().newManagedInstall().enabled());verify(catalog).qualifiedGroups(row);
        when(catalog.qualifiedGroups(null)).thenReturn(Set.of());
        service.onboarding(actor,new RuntimeManagementService.OnboardingRequest("old-client","name","https://runtime.example","/root/private",new RuntimeManagementService.OnboardingInstall("awtest","/var/lib/awtest","/etc/autowonder/trust.pub","release-key","/usr/bin/node","/opt/qoder/qodercli","qoder","/opt/autowonder/helpers","/etc/ssl/ca.pem")));
        verify(control).registerOnboarding(any(),eq(actor),eq("old-client"));
    }
}
