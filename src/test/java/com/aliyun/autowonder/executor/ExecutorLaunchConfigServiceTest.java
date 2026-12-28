package com.aliyun.autowonder.executor;

import com.aliyun.autowonder.access.WorkspaceAccessLevel;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.workspace.WorkspaceService;
import com.aliyun.autowonder.executor.dto.CreateExecutorRequest;
import com.aliyun.autowonder.executor.dto.ExecutorLaunchConfigVO;
import com.aliyun.autowonder.executor.dto.ProviderModelCatalogItemVO;
import com.aliyun.autowonder.executor.dto.ProviderModelCatalogVO;
import com.aliyun.autowonder.executor.dto.UpdateExecutorLaunchConfigRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The database is the only source of the executor launch config, shared by the page's 启动命令 dialog, the page's
 * command generation and every MCP executor tool. These tests pin each path: creation resolves and validates the
 * config before anything is written, the page read clears a rotated-out model and bumps the optimistic-lock
 * version, the MCP read is strictly read-only, writes validate against the live catalog and the version guard, and
 * command generation refuses an incomplete config instead of padding it with defaults.
 */
class ExecutorLaunchConfigServiceTest {

    private static final long TENANT = 100L;
    private static final long USER = 7L;

    ExecutorDao executorDao;
    ProviderModelCatalogService modelCatalogService;
    ExecutorLaunchOptionsService options;
    WorkspaceService workspaceService;
    ExecutorLaunchConfigService service;

    @BeforeEach
    void setUp() {
        executorDao = mock(ExecutorDao.class);
        // read() 未打桩 → 返回 null → options.models() 回退到 FALLBACK_MODELS（含 qmodel_38max，不含 removed-model）
        modelCatalogService = mock(ProviderModelCatalogService.class);
        options = new ExecutorLaunchOptionsService(modelCatalogService);
        workspaceService = mock(WorkspaceService.class);
        when(workspaceService.activeAccessLevel(TENANT, USER)).thenReturn(WorkspaceAccessLevel.ADMIN);
        service = new ExecutorLaunchConfigService(executorDao, options, workspaceService);
    }

    private ExecutorDO executor(long id, String clientKind, String launchConfig, Integer configVersion) {
        ExecutorDO executor = new ExecutorDO();
        executor.setId(id);
        executor.setTenantId(TENANT);
        executor.setClientKind(clientKind);
        executor.setLaunchConfig(launchConfig);
        executor.setConfigVersion(configVersion);
        return executor;
    }

    private UpdateExecutorLaunchConfigRequest req(Integer version, String memoryMode, String model,
                                                  String reasoningEffort, String contextWindow) {
        UpdateExecutorLaunchConfigRequest request = new UpdateExecutorLaunchConfigRequest();
        request.setVersion(version);
        request.setMemoryMode(memoryMode);
        request.setModel(model);
        request.setReasoningEffort(reasoningEffort);
        request.setContextWindow(contextWindow);
        return request;
    }

    private UpdateExecutorLaunchConfigRequest req(Integer version, String memoryMode, String model,
                                                  String reasoningEffort, String contextWindow, String extraArgs) {
        UpdateExecutorLaunchConfigRequest request = req(version, memoryMode, model, reasoningEffort, contextWindow);
        request.setExtraArgs(extraArgs);
        return request;
    }

    private UpdateExecutorLaunchConfigRequest reqWithPrefix(Integer version, String prefixCommand) {
        UpdateExecutorLaunchConfigRequest request = req(version, "platform", "qmodel_38max", "medium", "260000");
        request.setPrefixCommand(prefixCommand);
        return request;
    }

    @Test
    void qcaEditsValidateLimitsPreserveOtherFieldsAndRequireManagedAuthority() {
        var row = executor(9L,"QODER_CLOUD_AGENT","{\"model\":\"auto\",\"memoryMode\":\"none\",\"maxConcurrentDispatches\":5,\"debug\":true}",4);
        row.setName("cloud"); row.setManagementMode("managed"); row.setProviderId("qca"); row.setRuntimeInstanceId(10L);
        when(executorDao.findById(9L)).thenReturn(row);
        var draft=req(4,null,"dfmodel",null,null); draft.setMaxConcurrentDispatches(7);
        var config=service.previewConfig(9,TENANT,draft);
        assertEquals("dfmodel",config.model); assertEquals(7,config.maxConcurrentDispatches); assertEquals("none",config.memoryMode); assertTrue(config.debug);
        draft.setModel(null); assertEquals("auto",service.previewConfig(9,TENANT,draft).model);
        draft.setMaxConcurrentDispatches(10000); assertThrows(BizException.class,()->service.previewConfig(9,TENANT,draft));
        draft.setMaxConcurrentDispatches(0); assertThrows(BizException.class,()->service.previewConfig(9,TENANT,draft));
        draft.setMaxConcurrentDispatches(7); draft.setModel("invalid model"); assertThrows(BizException.class,()->service.previewConfig(9,TENANT,draft));
        draft.setModel("auto"); draft.setMemoryMode("platform"); assertThrows(BizException.class,()->service.previewConfig(9,TENANT,draft));
        draft.setMemoryMode(null); draft.setWorkspaceRoot("/new/root"); assertThrows(BizException.class,()->service.previewConfig(9,TENANT,draft));
        draft.setWorkspaceRoot(null); row.setManagementMode("legacy"); assertThrows(BizException.class,()->service.previewConfig(9,TENANT,draft));
        verify(executorDao,never()).updateLaunchConfig(anyLong(),anyLong(),anyString(),anyInt(),anyLong());
    }

    @Test void qcaModelCatalogChecksWorkspaceAndProviderBeforeCredentials() {
        var qca=mock(com.aliyun.autowonder.runtimeinstance.QcaBindingService.class); service.setQcaBindings(qca);
        var row=executor(9,"QODER_CLOUD_AGENT","{}",1);
        row.setManagementMode("managed"); row.setProviderId("qca"); row.setRuntimeInstanceId(10L);
        when(executorDao.findById(9L)).thenReturn(row);
        assertThrows(BizException.class,()->service.availableQcaModels(9,999));
        row.setProviderId("qoder"); assertThrows(BizException.class,()->service.availableQcaModels(9,TENANT));
        org.mockito.Mockito.verifyNoInteractions(qca);
        row.setProviderId("qca"); when(qca.availableModelsForBinding(row)).thenReturn(List.of());
        assertEquals(List.of(),service.availableQcaModels(9,TENANT)); verify(qca).availableModelsForBinding(row);
    }

    @Test
    void previewValidatesTheDraftAndPreservesSavedLaunchFieldsWithoutWriting() {
        String original = "{\"memoryMode\":\"platform\",\"model\":\"auto\",\"reasoningEffort\":\"medium\","
                + "\"contextWindow\":\"260000\",\"runtimeVersion\":\"0.3.9\",\"workspaceRoot\":\"/data/tasks\","
                + "\"daemonName\":\"saved-name\",\"debug\":true}";
        ExecutorDO row = executor(9L, "QODER_CLI", original, 4);
        when(executorDao.findById(9L)).thenReturn(row);
        var request = req(4, "none", "ultimate", "low", "1000000");
        request.setMaxConcurrentDispatches(7);

        var preview = service.previewConfig(9L, TENANT, request);

        assertEquals("ultimate", preview.model);
        assertEquals("low", preview.reasoningEffort);
        assertEquals("1000000", preview.contextWindow);
        assertEquals("none", preview.memoryMode);
        assertEquals(7, preview.maxConcurrentDispatches);
        assertEquals("0.3.9", preview.runtimeVersion);
        assertEquals("/data/tasks", preview.workspaceRoot);
        assertEquals("saved-name", preview.daemonName);
        assertTrue(preview.debug);
        assertEquals(original, row.getLaunchConfig());
        assertEquals(4, row.getConfigVersion());
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
        verify(executorDao, never()).updateLaunchConfigWithClientKind(anyLong(), anyLong(), anyString(), anyString(), anyInt(), anyLong());
        request.setModel("removed-model");
        assertThrows(BizException.class, () -> service.previewConfig(9L, TENANT, request));
        request.setModel("ultimate");
        request.setMaxConcurrentDispatches(10000);
        assertThrows(BizException.class, () -> service.previewConfig(9L, TENANT, request));
    }

    @Test
    void previewRejectsMissingOrStaleVersionsAndAnotherWorkspace() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", "{}", 4));
        assertThrows(BizException.class, () -> service.previewConfig(9L, TENANT, null));
        assertThrows(BizException.class, () -> service.previewConfig(9L, TENANT, req(null, "none", "auto", "medium", "260000")));
        var stale = assertThrows(BizException.class, () -> service.previewConfig(9L, TENANT, req(3, "none", "auto", "medium", "260000")));
        assertEquals(com.aliyun.autowonder.common.error.ErrorCode.EXECUTOR_LAUNCH_CONFIG_VERSION_CONFLICT.getCode(), stale.getCode());
        assertThrows(BizException.class, () -> service.previewConfig(9L, TENANT + 1, req(4, "none", "auto", "medium", "260000")));
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void concurrencyDefaultsAndValidationMatchLaunchSettings() {
        CreateExecutorRequest request = new CreateExecutorRequest();
        request.setClientKind("QODER_CLI");
        assertEquals(10, service.resolveForCreate(TENANT, request).maxConcurrentDispatches);
        request.setMaxConcurrentDispatches(1);
        assertEquals(1, service.resolveForCreate(TENANT, request).maxConcurrentDispatches);
        request.setMaxConcurrentDispatches(9999);
        assertEquals(9999, service.resolveForCreate(TENANT, request).maxConcurrentDispatches);
        for (int invalid : new int[]{0, -1, 10000}) {
            request.setMaxConcurrentDispatches(invalid);
            assertThrows(BizException.class, () -> service.resolveForCreate(TENANT, request));
        }
    }

    @Test
    void managedCeilingUsesTheFrozenBindingCeilingWhenOffline() {
        ExecutorDO executor = executor(9L, "QODER_CLI",
                "{\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":9999,\"managedConcurrencyCeiling\":10}", 2);
        executor.setManagementMode("managed");
        executor.setRuntimeInstanceId(10L);
        when(executorDao.findById(9L)).thenReturn(executor);
        com.aliyun.autowonder.websocket.PresenceManager presence = mock(com.aliyun.autowonder.websocket.PresenceManager.class);
        when(presence.presenceState(9L)).thenReturn(com.aliyun.autowonder.websocket.PresenceManager.ExecutorPresence.ABSENT);
        ExecutorConcurrencyPolicy policy = new ExecutorConcurrencyPolicy();
        policy.setPresence(presence);
        service.setConcurrencyPolicy(policy);

        assertEquals(10, service.readStoredConfig(9L, TENANT).getMaxConcurrentDispatchesCeiling());

        executor.setLaunchConfig("{\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":9999,\"managedConcurrencyCeiling\":9999}");
        assertEquals(9999, service.readStoredConfig(9L, TENANT).getMaxConcurrentDispatchesCeiling());

        executor.setLaunchConfig("{\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":9999}");
        assertEquals(10, service.readStoredConfig(9L, TENANT).getMaxConcurrentDispatchesCeiling());
    }

    @Test
    void managedConfigSaveFreezesTheCeilingOfTheCurrentVersion() {
        ExecutorDO executor = executor(9L, "QODER_CLI", "{}", 2);
        executor.setManagementMode("managed");
        ExecutorConcurrencyPolicy policy = new ExecutorConcurrencyPolicy();
        policy.setPresence(mock(com.aliyun.autowonder.websocket.PresenceManager.class));
        service.setConcurrencyPolicy(policy);
        var stored = new ExecutorLaunchConfigService.LaunchConfig();
        var instance = new com.aliyun.autowonder.runtimeinstance.RuntimeInstanceDO();
        instance.setObservedRelease("0.4.6");
        service.freezeManagedCeiling(executor, instance, stored);
        assertEquals(10, stored.managedConcurrencyCeiling);
        instance.setObservedRelease("0.4.7");
        service.freezeManagedCeiling(executor, instance, stored);
        assertEquals(9999, stored.managedConcurrencyCeiling);

        ExecutorDO legacy = executor(9L, "QODER_CLI", "{}", 2);
        var legacyStored = new ExecutorLaunchConfigService.LaunchConfig();
        service.freezeManagedCeiling(legacy, instance, legacyStored);
        assertNull(legacyStored.managedConcurrencyCeiling);

        ExecutorDO qca = executor(9L, "QODER_CLOUD_AGENT", "{}", 2);
        qca.setManagementMode("managed");
        qca.setProviderId("qca");
        var qcaStored = new ExecutorLaunchConfigService.LaunchConfig();
        instance.setObservedRelease("0.4.6");
        service.freezeManagedCeiling(qca, instance, qcaStored);
        assertEquals(9999, qcaStored.managedConcurrencyCeiling);

        // Without a policy the previous frozen value is kept; a missing instance stays conservative.
        service.setConcurrencyPolicy(null);
        var noPolicy = new ExecutorLaunchConfigService.LaunchConfig();
        service.freezeManagedCeiling(executor, instance, noPolicy);
        assertNull(noPolicy.managedConcurrencyCeiling);
        service.setConcurrencyPolicy(policy);
        var noInstance = new ExecutorLaunchConfigService.LaunchConfig();
        service.freezeManagedCeiling(executor, null, noInstance);
        assertEquals(10, noInstance.managedConcurrencyCeiling);
    }

    @Test
    void managedQcaReadReportsTheFullRangeCeiling() {
        ExecutorDO executor = executor(9L, "QODER_CLOUD_AGENT",
                "{\"model\":\"auto\",\"memoryMode\":\"none\",\"maxConcurrentDispatches\":9999}", 2);
        executor.setManagementMode("managed");
        executor.setProviderId("qca");
        executor.setRuntimeInstanceId(10L);
        when(executorDao.findById(9L)).thenReturn(executor);
        com.aliyun.autowonder.websocket.PresenceManager presence = mock(com.aliyun.autowonder.websocket.PresenceManager.class);
        when(presence.presenceState(9L)).thenReturn(com.aliyun.autowonder.websocket.PresenceManager.ExecutorPresence.ABSENT);
        ExecutorConcurrencyPolicy policy = new ExecutorConcurrencyPolicy();
        policy.setPresence(presence);
        service.setConcurrencyPolicy(policy);

        assertEquals(9999, service.readStoredConfig(9L, TENANT).getMaxConcurrentDispatchesCeiling());
    }

    @Test
    void managedQcaConcurrencyAcceptsTheFullRange() {
        CreateExecutorRequest qca = new CreateExecutorRequest();
        qca.setClientKind("QODER_CLOUD_AGENT");
        qca.setName("cloud");
        qca.setMaxConcurrentDispatches(9999);
        assertEquals(9999, ExecutorLaunchConfigService.resolveManagedQca(qca).maxConcurrentDispatches);
        qca.setMaxConcurrentDispatches(10000);
        assertThrows(BizException.class, () -> ExecutorLaunchConfigService.resolveManagedQca(qca));
    }

    @Test
    void storedConfigReportsTheExecutorConcurrencyCeiling() {
        ExecutorDO executor = executor(9L, "QODER_CLI",
                "{\"memoryMode\":\"platform\",\"model\":\"auto\",\"reasoningEffort\":\"medium\","
                        + "\"contextWindow\":\"260000\",\"maxConcurrentDispatches\":9999,"
                        + "\"runtimeVersion\":\"0.3.48\",\"runtimeVersionPinned\":true}", 2);
        when(executorDao.findById(9L)).thenReturn(executor);
        com.aliyun.autowonder.websocket.PresenceManager presence = mock(com.aliyun.autowonder.websocket.PresenceManager.class);
        when(presence.presenceState(9L)).thenReturn(com.aliyun.autowonder.websocket.PresenceManager.ExecutorPresence.ABSENT);
        ExecutorConcurrencyPolicy policy = new ExecutorConcurrencyPolicy();
        policy.setPresence(presence);
        service.setConcurrencyPolicy(policy);

        ExecutorLaunchConfigVO vo = service.readStoredConfig(9L, TENANT);

        assertEquals(9999, vo.getMaxConcurrentDispatches());
        assertEquals(10, vo.getMaxConcurrentDispatchesCeiling());
    }

    @Test
    void concurrencyRoundTripsAndOlderCallersPreserveIt() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "CLAUDE_CODE",
                "{\"memoryMode\":\"platform\",\"maxConcurrentDispatches\":5}", 2));
        assertEquals(5, service.readStoredConfig(9L, TENANT).getMaxConcurrentDispatches());
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(2), eq(USER))).thenReturn(1);
        var request = req(2, "platform", null, null, null);
        assertEquals(5, service.updateConfig(9L, TENANT, request, USER).getMaxConcurrentDispatches());
        request.setMaxConcurrentDispatches(3);
        assertEquals(3, service.updateConfig(9L, TENANT, request, USER).getMaxConcurrentDispatches());
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(executorDao, org.mockito.Mockito.times(2)).updateLaunchConfig(eq(9L), eq(TENANT), json.capture(), eq(2), eq(USER));
        assertTrue(json.getValue().contains("\"maxConcurrentDispatches\":3"));
    }

    @Test void formUpdatesPreserveCommandOverridesAndExplicitBlankClearsThem() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"memoryMode\":\"platform\",\"model\":\"auto\",\"runtimeVersion\":\"0.3.9\","
                        + "\"workspaceRoot\":\"/data/tasks\",\"daemonName\":\"my-daemon\",\"debug\":true}", 4));
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(4), eq(USER))).thenReturn(1);
        var request = req(4, "none", "auto", "medium", "260000");
        var saved = service.updateConfig(9L, TENANT, request, USER);
        assertEquals("0.3.9", saved.getRuntimeVersion());
        assertEquals("/data/tasks", saved.getWorkspaceRoot());
        assertEquals("my-daemon", saved.getDaemonName());
        assertTrue(saved.getDebug());
        request.setRuntimeVersion(""); request.setWorkspaceRoot(""); request.setDaemonName(""); request.setDebug(false);
        saved = service.updateConfig(9L, TENANT, request, USER);
        assertNull(saved.getRuntimeVersion()); assertNull(saved.getWorkspaceRoot()); assertNull(saved.getDaemonName());
        assertFalse(saved.getDebug());
    }

    @Test void clearingAnExplicitRuntimePinPreservesTheOtherSavedLaunchSettings() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"memoryMode\":\"none\",\"model\":\"auto\",\"runtimeVersion\":\"0.3.35\","
                        + "\"runtimeVersionPinned\":true,\"maxConcurrentDispatches\":1,"
                        + "\"workspaceRoot\":\"/data/tasks\",\"daemonName\":\"cleaner\",\"debug\":true}", 4));
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(4), eq(USER))).thenReturn(1);
        var request = req(4, "none", "auto", "medium", "260000");
        request.setRuntimeVersion("");
        var saved = service.updateConfig(9L, TENANT, request, USER);
        assertNull(saved.getRuntimeVersion());
        assertNull(saved.getRuntimeVersionPinned());
        assertEquals("none", saved.getMemoryMode());
        assertEquals("auto", saved.getModel());
        assertEquals(1, saved.getMaxConcurrentDispatches());
        assertEquals("/data/tasks", saved.getWorkspaceRoot());
        assertEquals("cleaner", saved.getDaemonName());
        assertTrue(saved.getDebug());
        assertEquals(5, saved.getVersion());
    }

    @Test void applyRequiresTheSavedVersionFromTheSameExecutorSnapshot() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "CLAUDE_CODE", "{\"memoryMode\":\"platform\"}", 4));
        assertThrows(BizException.class, () -> service.requireCompleteConfig(9L, TENANT, 3));
        assertEquals("platform", service.requireCompleteConfig(9L, TENANT, 4).memoryMode);
    }

    @Test void editedRuntimeVersionSurvivesPersistenceAndFormSavesWithoutRevivingLegacyPins() {
        ExecutorDO row = executor(9L, "CLAUDE_CODE",
                "{\"memoryMode\":\"platform\",\"runtimeVersion\":\"0.3.9\"}", 4);
        when(executorDao.findById(9L)).thenReturn(row);
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), anyInt(), eq(USER))).thenAnswer(call -> {
            if (!row.getConfigVersion().equals(call.getArgument(3))) return 0;
            row.setLaunchConfig(call.getArgument(2));
            row.setConfigVersion(row.getConfigVersion() + 1);
            return 1;
        });
        var executors = mock(ExecutorService.class);
        var executor = new com.aliyun.autowonder.executor.dto.ExecutorVO();
        executor.setId(9L);
        executor.setClientKind("CLAUDE_CODE");
        when(executors.getDetail(9L, TENANT)).thenReturn(executor);
        when(executors.getToken(9L, TENANT)).thenReturn("test-token");
        var branding = mock(com.aliyun.autowonder.branding.PlatformBrandingService.class);
        when(branding.effectivePublicBaseUrl()).thenReturn("https://example.test");
        when(branding.recommendedRuntimeVersion()).thenReturn("0.3.34");
        var commands = new ExecutorLaunchCommandService(branding, executors, service);
        var request = new com.aliyun.autowonder.executor.dto.UpdateExecutorLaunchCommandRequest();
        String original = commands.buildForExecutor(9L, TENANT, "posix", false, null).getCommand();
        assertTrue(original.contains("@alicloud/autowonder@0.3.34"));
        request.setVersion(4);
        request.setCommand(original + " --workspace-root /data/tasks");
        assertNull(commands.saveCommand(9L, TENANT, USER, request).getRuntimeVersionPinned());
        when(branding.recommendedRuntimeVersion()).thenReturn("0.3.35");
        String refreshed = commands.buildForExecutor(9L, TENANT, "posix", false, null).getCommand();
        assertTrue(refreshed.contains("@alicloud/autowonder@0.3.35"));

        request.setVersion(5);
        request.setCommand(refreshed.replace("@0.3.35", "@0.3.36"));
        var saved = commands.saveCommand(9L, TENANT, USER, request);
        assertEquals("0.3.36", saved.getRuntimeVersion());
        assertTrue(saved.getRuntimeVersionPinned());
        assertTrue(service.readStoredConfig(9L, TENANT).getRuntimeVersionPinned());
        var form = req(6, "none", null, null, null);
        saved = service.updateConfig(9L, TENANT, form, USER);
        assertEquals("0.3.36", saved.getRuntimeVersion());
        assertTrue(saved.getRuntimeVersionPinned());
        when(branding.recommendedRuntimeVersion()).thenReturn("0.3.37");
        assertEquals("0.3.36", commands.buildForExecutor(9L, TENANT, "windows", false, null).getRuntimeVersion());
        assertTrue(commands.buildForExecutor(9L, TENANT, "posix", true, "bash").getCommand()
                .contains("@alicloud/autowonder@0.3.36"));

        form.setVersion(7);
        form.setRuntimeVersion("");
        assertNull(service.updateConfig(9L, TENANT, form, USER).getRuntimeVersionPinned());
        assertEquals("0.3.37", commands.buildForExecutor(9L, TENANT, "posix", false, null).getRuntimeVersion());
    }

    @Test
    void legacySavedConcurrencyDefaultsToTenWithoutWriting() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "CLAUDE_CODE", "{\"memoryMode\":\"platform\"}", 1));
        assertEquals(10, service.readStoredConfig(9L, TENANT).getMaxConcurrentDispatches());
        assertEquals(10, service.requireCompleteConfig(9L, TENANT).maxConcurrentDispatches);
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    // ---------- readStoredConfig：MCP 只读 ----------

    @Test
    void readStoredConfig_throws_not_found_when_the_executor_is_missing() {
        when(executorDao.findById(9L)).thenReturn(null);

        // An executor that does not exist in this workspace is an error, not an empty config.
        BizException ex = assertThrows(BizException.class, () -> service.readStoredConfig(9L, TENANT));
        assertEquals("17001", ex.getCode());
    }

    @Test
    void readStoredConfig_throws_not_found_on_tenant_mismatch() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        BizException ex = assertThrows(BizException.class, () -> service.readStoredConfig(9L, 999L));
        assertEquals("17001", ex.getCode());
    }

    @Test
    void readStoredConfig_never_writes_back_a_rotated_out_model() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"model\":\"removed-model\",\"memoryMode\":\"none\"}", 6));

        ExecutorLaunchConfigVO vo = service.readStoredConfig(9L, TENANT);

        // 只读：即便模型已不可用也原样返回，生成命令时再显式报 17006 要求重新保存
        assertEquals("removed-model", vo.getModel());
        assertEquals(6, vo.getVersion());
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void readStoredConfig_returns_all_null_at_version_1_when_never_configured() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, null));

        ExecutorLaunchConfigVO vo = service.readStoredConfig(9L, TENANT);

        // 未配置的执行器如实返回 null，不回填任何系统默认值
        assertNull(vo.getModel());
        assertNull(vo.getReasoningEffort());
        assertNull(vo.getContextWindow());
        assertNull(vo.getMemoryMode());
        assertEquals(1, vo.getVersion());
    }

    @Test
    void readStoredConfig_returns_only_memory_mode_for_a_non_qoder_executor() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "CODEX_CLI",
                "{\"model\":\"qmodel_38max\",\"memoryMode\":\"provider-local\"}", 2));

        ExecutorLaunchConfigVO vo = service.readStoredConfig(9L, TENANT);

        assertNull(vo.getModel());
        assertEquals("provider-local", vo.getMemoryMode());
    }

    @Test
    void readStoredConfig_returns_the_stored_extra_args() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"model\":\"qmodel_38max\",\"memoryMode\":\"none\",\"extraArgs\":\"--foo bar\"}", 4));

        assertEquals("--foo bar", service.readStoredConfig(9L, TENANT).getExtraArgs());
    }

    // ---------- updateConfig：页面写入 ----------

    @Test
    void updateConfig_persists_a_valid_qoder_config_and_bumps_version() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(1), eq(USER))).thenReturn(1);

        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT,
                req(1, "none", "qmodel_38max", "low", "400000"), USER);

        assertEquals("qmodel_38max", vo.getModel());
        assertEquals("low", vo.getReasoningEffort());
        assertEquals("400000", vo.getContextWindow());
        assertEquals("none", vo.getMemoryMode());
        assertEquals(2, vo.getVersion());
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(executorDao).updateLaunchConfig(eq(9L), eq(TENANT), json.capture(), eq(1), eq(USER));
        assertTrue(json.getValue().contains("\"model\":\"qmodel_38max\""));
        assertTrue(json.getValue().contains("\"memoryMode\":\"none\""));
    }

    @Test
    void updateConfig_fills_defaults_when_optional_fields_are_blank() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(1), eq(USER))).thenReturn(1);

        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT,
                req(1, null, "qmodel_38max", null, null), USER);

        assertEquals("platform", vo.getMemoryMode());
        assertEquals("medium", vo.getReasoningEffort());
        assertEquals("260000", vo.getContextWindow());
    }

    @Test
    void updateConfig_rejects_a_model_the_catalog_no_longer_offers() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                req(1, "platform", "removed-model", "medium", "260000"), USER));
        assertEquals("17006", ex.getCode());
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void updateConfig_rejects_a_missing_version() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                req(null, "platform", "qmodel_38max", "medium", "260000"), USER));
        assertEquals("10001", ex.getCode());
    }

    @Test
    void updateConfig_rejects_a_null_request() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT, null, USER));
        assertEquals("10001", ex.getCode());
    }

    @Test
    void updateConfig_reports_a_conflict_when_the_version_moved_on() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 3));
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(3), eq(USER))).thenReturn(0);

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                req(3, "platform", "qmodel_38max", "medium", "260000"), USER));
        assertEquals("17005", ex.getCode());
    }

    @Test
    void updateConfig_stores_only_memory_mode_for_a_non_qoder_executor() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "CLAUDE_CODE", null, 1));
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(1), eq(USER))).thenReturn(1);

        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT,
                req(1, "none", "qmodel_38max", "low", "400000"), USER);

        assertNull(vo.getModel());
        assertEquals("none", vo.getMemoryMode());
        assertEquals(2, vo.getVersion());
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(executorDao).updateLaunchConfig(eq(9L), eq(TENANT), json.capture(), eq(1), eq(USER));
        assertFalse(json.getValue().contains("model"));
        assertTrue(json.getValue().contains("\"memoryMode\":\"none\""));
    }

    @Test
    void updateConfig_propagates_invalid_memory_mode() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                req(1, "bogus", "qmodel_38max", "medium", "260000"), USER));
        assertEquals("27003", ex.getCode());
    }

    @Test
    void updateConfig_throws_not_found_on_tenant_mismatch() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, 999L,
                req(1, "platform", "qmodel_38max", "medium", "260000"), USER));
        assertEquals("17001", ex.getCode());
    }

    @Test
    void updateConfig_persists_and_reads_back_the_server_base_url() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), json.capture(), eq(1), eq(USER))).thenReturn(1);

        var request = req(1, "platform", "qmodel_38max", "medium", "260000");
        request.setServerBaseUrl("  http://host:7001  ");
        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT, request, USER);

        assertEquals("http://host:7001", vo.getServerBaseUrl());
        assertTrue(json.getValue().contains("\"serverBaseUrl\":\"http://host:7001\""), json.getValue());
    }

    @Test
    void updateConfig_rejects_a_server_base_url_with_a_path_query_fragment_or_unsupported_scheme() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        for (String invalid : new String[]{"http://host:7001/foo", "http://host:7001?a=1", "http://host:7001#x",
                "http://host:7001/", "ftp://host", "http://", "//host:7001", "not a url"}) {
            var request = req(1, "platform", "qmodel_38max", "medium", "260000");
            request.setServerBaseUrl(invalid);
            BizException ex = assertThrows(BizException.class,
                    () -> service.updateConfig(9L, TENANT, request, USER), invalid);
            assertEquals("10001", ex.getCode(), invalid);
        }
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void updateConfig_preserves_the_stored_server_base_url_when_omitted_and_clears_it_on_blank() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"memoryMode\":\"platform\",\"model\":\"qmodel_38max\",\"reasoningEffort\":\"medium\","
                        + "\"contextWindow\":\"260000\",\"serverBaseUrl\":\"http://host:7001\"}", 1));
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(1), eq(USER))).thenReturn(1);

        var request = req(1, "platform", "qmodel_38max", "medium", "260000");
        assertEquals("http://host:7001", service.updateConfig(9L, TENANT, request, USER).getServerBaseUrl());
        request.setServerBaseUrl("  ");
        assertNull(service.updateConfig(9L, TENANT, request, USER).getServerBaseUrl());
    }

    @Test
    void readStoredConfig_returns_the_stored_server_base_url() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"memoryMode\":\"platform\",\"serverBaseUrl\":\"https://platform.example.test\"}", 3));

        assertEquals("https://platform.example.test", service.readStoredConfig(9L, TENANT).getServerBaseUrl());
    }

    @Test
    void updateConfig_rejects_setting_or_changing_server_base_url_without_workspace_admin() {
        for (String stored : new String[]{null,
                "{\"memoryMode\":\"platform\",\"model\":\"qmodel_38max\",\"reasoningEffort\":\"medium\","
                        + "\"contextWindow\":\"260000\",\"serverBaseUrl\":\"http://host:7001\"}"}) {
            when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", stored, 1));
            when(workspaceService.activeAccessLevel(TENANT, USER)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
            var request = req(1, "platform", "qmodel_38max", "medium", "260000");
            request.setServerBaseUrl("https://platform.example.test");

            BizException ex = assertThrows(BizException.class,
                    () -> service.updateConfig(9L, TENANT, request, USER));

            assertEquals("10403", ex.getCode());
        }
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void updateConfig_allows_clearing_or_keeping_the_stored_server_base_url_without_workspace_admin() {
        String stored = "{\"memoryMode\":\"platform\",\"model\":\"qmodel_38max\",\"reasoningEffort\":\"medium\","
                + "\"contextWindow\":\"260000\",\"serverBaseUrl\":\"http://host:7001\"}";
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", stored, 1));
        when(workspaceService.activeAccessLevel(TENANT, USER)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(1), eq(USER))).thenReturn(1);

        var omitted = req(1, "platform", "qmodel_38max", "medium", "260000");
        assertEquals("http://host:7001", service.updateConfig(9L, TENANT, omitted, USER).getServerBaseUrl());
        var unchanged = req(1, "platform", "qmodel_38max", "medium", "260000");
        unchanged.setServerBaseUrl("http://host:7001");
        assertEquals("http://host:7001", service.updateConfig(9L, TENANT, unchanged, USER).getServerBaseUrl());
        var blank = req(1, "platform", "qmodel_38max", "medium", "260000");
        blank.setServerBaseUrl("  ");
        assertNull(service.updateConfig(9L, TENANT, blank, USER).getServerBaseUrl());
    }

    @Test
    void updateConfig_persists_and_reads_back_the_extra_args() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), json.capture(), eq(1), eq(USER))).thenReturn(1);

        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT,
                req(1, "platform", "qmodel_38max", "medium", "260000", "  --foo bar  "), USER);

        assertEquals("--foo bar", vo.getExtraArgs());
        assertTrue(json.getValue().contains("\"extraArgs\":\"--foo bar\""));
    }

    @Test
    void updateConfig_lets_extra_args_override_a_platform_flag() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(1), eq(USER))).thenReturn(1);

        // 覆盖平台参数是有意允许的：按输入落库，不在这里拦截
        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT,
                req(1, "platform", "qmodel_38max", "medium", "260000", "--model my-model"), USER);

        assertEquals("--model my-model", vo.getExtraArgs());
    }

    @Test
    void updateConfig_rejects_extra_args_with_an_unclosed_quote() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                req(1, "platform", "qmodel_38max", "medium", "260000", "--foo 'bar"), USER));
        assertEquals("17014", ex.getCode());
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void updateConfig_stores_extra_args_for_a_non_qoder_executor_too() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "CLAUDE_CODE", null, 1));
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), json.capture(), eq(1), eq(USER))).thenReturn(1);

        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT,
                req(1, "platform", null, null, null, "--foo bar"), USER);

        assertEquals("--foo bar", vo.getExtraArgs());
        assertNull(vo.getModel());
        assertTrue(json.getValue().contains("\"extraArgs\":\"--foo bar\""));
    }

    @Test
    void updateConfig_persists_and_reads_back_the_prefix_command() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), json.capture(), eq(1), eq(USER))).thenReturn(1);

        String prefix = "SHELL=/bin/bash\nexport A=1";
        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT, reqWithPrefix(1, prefix), USER);

        assertEquals(prefix, vo.getPrefixCommand());
        assertTrue(json.getValue().contains("\"prefixCommand\":\"SHELL=/bin/bash\\nexport A=1\""),
                json.getValue());
    }

    @Test
    void updateConfig_normalizes_a_blank_prefix_command_to_null() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), json.capture(), eq(1), eq(USER))).thenReturn(1);

        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT, reqWithPrefix(1, "  \n "), USER);

        assertNull(vo.getPrefixCommand());
        assertFalse(json.getValue().contains("prefixCommand"), json.getValue());
    }

    @Test
    void updateConfig_accepts_a_prefix_command_at_the_length_limit() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(1), eq(USER))).thenReturn(1);
        String prefix = "x".repeat(4000);

        assertEquals(prefix, service.updateConfig(9L, TENANT, reqWithPrefix(1, prefix), USER).getPrefixCommand());
    }

    @Test
    void updateConfig_rejects_a_prefix_command_over_the_length_limit() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                reqWithPrefix(1, "x".repeat(4001)), USER));

        assertEquals("17015", ex.getCode());
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void updateConfig_rejects_a_new_prefix_command_without_workspace_admin() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));
        when(workspaceService.activeAccessLevel(TENANT, USER)).thenReturn(WorkspaceAccessLevel.READ_WRITE);

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                reqWithPrefix(1, "SHELL=/bin/bash"), USER));

        assertEquals("10403", ex.getCode());
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void updateConfig_allowsEditingOtherFieldsWithTheStoredPrefixCommand() {
        String stored = "{\"memoryMode\":\"platform\",\"model\":\"qmodel_38max\",\"reasoningEffort\":\"medium\","
                + "\"contextWindow\":\"260000\",\"prefixCommand\":\"SHELL=/bin/bash\"}";
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", stored, 1));
        when(workspaceService.activeAccessLevel(TENANT, USER)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(1), eq(USER))).thenReturn(1);

        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT, reqWithPrefix(1, "SHELL=/bin/bash"), USER);

        assertEquals("SHELL=/bin/bash", vo.getPrefixCommand());
    }

    @Test
    void updateConfig_rejects_a_prefix_command_containing_nul() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                reqWithPrefix(1, "SHELL=/bin/bash\u0000rm -rf /"), USER));

        assertEquals("17015", ex.getCode());
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void resolveForCreate_keeps_the_prefix_command() {
        CreateExecutorRequest request = create("QODER_CLI", "platform", "lite", "low", "400000");
        request.setPrefixCommand("SHELL=/bin/bash");

        assertEquals("SHELL=/bin/bash", service.resolveForCreate(TENANT, request).prefixCommand);
    }

    // ---------- updateConfig：历史缺失类型执行器的恢复 ----------

    private UpdateExecutorLaunchConfigRequest recoveryReq(String clientKind, Integer version, String memoryMode,
                                                          String model, String reasoningEffort, String contextWindow) {
        UpdateExecutorLaunchConfigRequest request = req(version, memoryMode, model, reasoningEffort, contextWindow);
        request.setClientKind(clientKind);
        return request;
    }

    @Test
    void updateConfig_recovers_a_legacy_kindless_executor_with_the_chosen_qoder_kind() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, null, "{\"memoryMode\":\"platform\"}", 1));
        when(executorDao.updateLaunchConfigWithClientKind(eq(9L), eq(TENANT), anyString(), eq("QODER_CN_CLI"),
                eq(1), eq(USER))).thenReturn(1);

        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT,
                recoveryReq("QODER_CN_CLI", 1, "none", "qmodel_38max", "low", "400000"), USER);

        // 类型与启动配置一次写入：返回值反映补选后数据库应持有的内容
        assertEquals("qmodel_38max", vo.getModel());
        assertEquals("none", vo.getMemoryMode());
        assertEquals(2, vo.getVersion());
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(executorDao).updateLaunchConfigWithClientKind(eq(9L), eq(TENANT), json.capture(), eq("QODER_CN_CLI"),
                eq(1), eq(USER));
        assertTrue(json.getValue().contains("\"model\":\"qmodel_38max\""));
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void updateConfig_canonicalizes_the_recovered_kind_and_fills_the_dialog_defaults() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "  ", null, 1));
        when(executorDao.updateLaunchConfigWithClientKind(eq(9L), eq(TENANT), anyString(), eq("QODER_CLI"),
                eq(1), eq(USER))).thenReturn(1);

        // 空白类型的执行器同样走恢复路径；小写输入被归一成规范枚举值，未传字段按弹窗默认值补齐
        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT,
                recoveryReq("qoder_cli", 1, null, "qmodel_38max", null, null), USER);

        assertEquals("qmodel_38max", vo.getModel());
        assertEquals("platform", vo.getMemoryMode());
        assertEquals("medium", vo.getReasoningEffort());
        assertEquals("260000", vo.getContextWindow());
        verify(executorDao).updateLaunchConfigWithClientKind(eq(9L), eq(TENANT), anyString(), eq("QODER_CLI"),
                eq(1), eq(USER));
    }

    @Test
    void updateConfig_rejects_a_kindless_save_without_a_client_kind() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, null, "{\"memoryMode\":\"platform\"}", 1));

        // 不带类型保存仍然生成不了命令，必须一次补齐而不是继续攒下不完整状态
        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                req(1, "platform", "qmodel_38max", "medium", "260000"), USER));
        assertEquals("17011", ex.getCode());
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
        verify(executorDao, never()).updateLaunchConfigWithClientKind(anyLong(), anyLong(), anyString(), anyString(),
                anyInt(), anyLong());
    }

    @Test
    void updateConfig_recovery_supports_claude_and_codex_without_storing_model_fields() {
        for (String[] pair : new String[][]{{"claude_code", "CLAUDE_CODE"}, {"CODEX_CLI", "CODEX_CLI"}}) {
            when(executorDao.findById(9L)).thenReturn(executor(9L, null, null, 1));
            when(executorDao.updateLaunchConfigWithClientKind(eq(9L), eq(TENANT), anyString(), eq(pair[1]),
                    eq(1), eq(USER))).thenReturn(1);

            ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT,
                    recoveryReq(pair[0], 1, "provider-local", "qmodel_38max", "medium", "260000"), USER);

            assertNull(vo.getModel());
            assertNull(vo.getReasoningEffort());
            assertNull(vo.getContextWindow());
            assertEquals("provider-local", vo.getMemoryMode());
            assertEquals(2, vo.getVersion());
            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(executorDao).updateLaunchConfigWithClientKind(eq(9L), eq(TENANT), json.capture(), eq(pair[1]),
                    eq(1), eq(USER));
            assertFalse(json.getValue().contains("model"), json.getValue());
            assertFalse(json.getValue().contains("reasoningEffort"), json.getValue());
            assertFalse(json.getValue().contains("contextWindow"), json.getValue());
            assertTrue(json.getValue().contains("\"memoryMode\":\"provider-local\""), json.getValue());
            verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
            reset(executorDao);
        }
        verify(modelCatalogService, never()).read(anyLong(), anyString());
    }

    @Test
    void updateConfig_rejects_a_recovery_kind_outside_the_creatable_set() {
        for (String kind : List.of("CURSOR_CLI", "QODER_CLOUD_AGENT")) {
            when(executorDao.findById(9L)).thenReturn(executor(9L, null, null, 1));

            BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                    recoveryReq(kind, 1, "platform", "qmodel_38max", "medium", "260000"), USER));
            assertEquals("17009", ex.getCode(), kind);
        }
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
        verify(executorDao, never()).updateLaunchConfigWithClientKind(anyLong(), anyLong(), anyString(), anyString(),
                anyInt(), anyLong());
    }

    @Test
    void updateConfig_reports_a_conflict_when_the_kind_recovery_write_loses_the_version_race() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, null, null, 1));
        when(executorDao.updateLaunchConfigWithClientKind(eq(9L), eq(TENANT), anyString(), eq("QODER_CLI"),
                eq(1), eq(USER))).thenReturn(0);

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                recoveryReq("QODER_CLI", 1, "platform", "qmodel_38max", "medium", "260000"), USER));
        assertEquals("17005", ex.getCode());
    }

    @Test
    void updateConfig_ignores_the_same_kind_on_a_typed_executor_and_keeps_the_original_write() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));
        when(executorDao.updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(1), eq(USER))).thenReturn(1);

        // 旧客户端误带同名类型不改变任何行为：仍走原更新路径，类型列不动
        ExecutorLaunchConfigVO vo = service.updateConfig(9L, TENANT,
                recoveryReq("qoder_cli", 1, "platform", "qmodel_38max", "medium", "260000"), USER);

        assertEquals("qmodel_38max", vo.getModel());
        verify(executorDao).updateLaunchConfig(eq(9L), eq(TENANT), anyString(), eq(1), eq(USER));
        verify(executorDao, never()).updateLaunchConfigWithClientKind(anyLong(), anyLong(), anyString(), anyString(),
                anyInt(), anyLong());
    }

    @Test
    void updateConfig_refuses_to_rewrite_the_kind_of_a_typed_executor() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, 1));

        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                recoveryReq("QODER_CN_CLI", 1, "platform", "qmodel_38max", "medium", "260000"), USER));
        assertEquals("10001", ex.getCode());
        assertTrue(ex.getMessage().contains("QODER_CLI"));
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
        verify(executorDao, never()).updateLaunchConfigWithClientKind(anyLong(), anyLong(), anyString(), anyString(),
                anyInt(), anyLong());
    }

    @Test
    void updateConfig_validates_the_recovered_config_against_the_chosen_qoder_kind() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, null, null, 1));

        // 恢复路径的模型校验与正常保存一致：不可用模型直接拒绝，且不落任何写入
        BizException ex = assertThrows(BizException.class, () -> service.updateConfig(9L, TENANT,
                recoveryReq("QODER_CLI", 1, "platform", "removed-model", "medium", "260000"), USER));
        assertEquals("17006", ex.getCode());
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
        verify(executorDao, never()).updateLaunchConfigWithClientKind(anyLong(), anyLong(), anyString(), anyString(),
                anyInt(), anyLong());
    }

    // ---------- resolveForCreate：创建时的校验与默认值 ----------

    private CreateExecutorRequest create(String clientKind, String memoryMode, String model,
                                         String reasoningEffort, String contextWindow) {
        CreateExecutorRequest request = new CreateExecutorRequest();
        request.setName("dev-machine-01");
        request.setClientKind(clientKind);
        request.setMemoryMode(memoryMode);
        request.setModel(model);
        request.setReasoningEffort(reasoningEffort);
        request.setContextWindow(contextWindow);
        return request;
    }

    @Test
    void resolveForCreate_fills_the_dialog_defaults_for_an_omitted_launch_value() {
        ExecutorLaunchConfigService.LaunchConfig config =
                service.resolveForCreate(TENANT, create("QODER_CLI", null, null, null, null));

        assertEquals("auto", config.model);
        assertEquals("medium", config.reasoningEffort);
        assertEquals("260000", config.contextWindow);
        assertEquals("platform", config.memoryMode);
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void resolveForCreate_keeps_explicit_values_verbatim() {
        ExecutorLaunchConfigService.LaunchConfig config =
                service.resolveForCreate(TENANT, create("QODER_CN_CLI", "none", "lite", "low", "400000"));

        assertEquals("lite", config.model);
        assertEquals("low", config.reasoningEffort);
        assertEquals("400000", config.contextWindow);
        assertEquals("none", config.memoryMode);
    }

    @Test
    void resolveForCreate_derives_the_ultimate_reasoning_effort() {
        ExecutorLaunchConfigService.LaunchConfig config =
                service.resolveForCreate(TENANT, create("QODER_CLI", null, "ultimate", null, null));

        assertEquals("ultimate", config.model);
        assertEquals("high", config.reasoningEffort);
    }

    @Test
    void resolveForCreate_rejects_a_model_the_catalog_no_longer_offers() {
        // 显式传入的模型不可用必须报错，不能悄悄替换成别的 id 落库
        BizException ex = assertThrows(BizException.class, () ->
                service.resolveForCreate(TENANT, create("QODER_CLI", null, "removed-model", null, null)));
        assertEquals("17006", ex.getCode());
    }

    @Test
    void resolveForCreate_validatesModelsAgainstTheRequestingWorkspaceOnly() {
        // Workspace 100's account only offers auto; workspace 200 still sees the full catalog.
        when(modelCatalogService.read(100L, "qoder")).thenReturn(new ProviderModelCatalogVO("qoder",
                List.of(new ProviderModelCatalogItemVO("auto", "Auto (default)")), new Date()));
        when(modelCatalogService.read(200L, "qoder")).thenReturn(new ProviderModelCatalogVO("qoder",
                List.of(new ProviderModelCatalogItemVO("auto", "Auto (default)"),
                        new ProviderModelCatalogItemVO("ultimate", "Ultimate")), new Date()));
        CreateExecutorRequest ultimate = create("QODER_CLI", null, "ultimate", null, null);
        CreateExecutorRequest auto = create("QODER_CLI", null, "auto", null, null);

        assertEquals("ultimate", service.resolveForCreate(200L, ultimate).model);
        // 100 cannot borrow 200's catalog entry, but its own shorter list still validates successfully.
        BizException rejected = assertThrows(BizException.class,
                () -> service.resolveForCreate(100L, ultimate));
        assertEquals("17006", rejected.getCode());
        assertEquals("auto", service.resolveForCreate(100L, auto).model);
        // The omitted-model default comes from the same workspace catalog.
        assertEquals("auto", service.resolveForCreate(100L, create("QODER_CLI", null, null, null, null)).model);
    }

    @Test
    void resolveForCreate_rejects_an_unknown_context_window() {
        BizException ex = assertThrows(BizException.class, () ->
                service.resolveForCreate(TENANT, create("QODER_CLI", null, null, null, "512000")));
        assertEquals("27003", ex.getCode());
    }

    @Test
    void resolveForCreate_stores_only_memory_mode_for_a_non_qoder_client_kind() {
        ExecutorLaunchConfigService.LaunchConfig config =
                service.resolveForCreate(TENANT, create("CLAUDE_CODE", "provider-local", "lite", "low", "400000"));

        assertEquals("provider-local", config.memoryMode);
        assertNull(config.model);
        assertNull(config.reasoningEffort);
        assertNull(config.contextWindow);
    }

    @Test
    void resolveForCreate_defaults_memory_mode_when_the_request_is_null() {
        ExecutorLaunchConfigService.LaunchConfig config = service.resolveForCreate(TENANT, null);

        assertEquals("platform", config.memoryMode);
        assertNull(config.model);
    }

    @Test
    void resolveForCreate_keeps_the_extra_args() {
        CreateExecutorRequest request = create("QODER_CLI", "platform", "lite", "low", "400000");
        request.setExtraArgs("--foo bar");

        assertEquals("--foo bar", service.resolveForCreate(TENANT, request).extraArgs);
    }

    // ---------- requireCompleteConfig：生成命令前读取 ----------

    @Test
    void requireCompleteConfig_returns_the_stored_config_verbatim() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"model\":\"qmodel_38max\",\"reasoningEffort\":\"low\",\"contextWindow\":\"400000\","
                        + "\"memoryMode\":\"none\"}", 4));

        ExecutorLaunchConfigService.LaunchConfig config = service.requireCompleteConfig(9L, TENANT);

        assertEquals("qmodel_38max", config.model);
        assertEquals("low", config.reasoningEffort);
        assertEquals("400000", config.contextWindow);
        assertEquals("none", config.memoryMode);
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void requireCompleteConfig_refuses_a_never_configured_executor() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI", null, null));

        // 未配置就是未配置：不回填系统默认值，也不去读浏览器偏好
        BizException ex = assertThrows(BizException.class, () -> service.requireCompleteConfig(9L, TENANT));
        assertEquals("17007", ex.getCode());
    }

    @Test
    void requireCompleteConfig_refuses_a_partially_saved_config() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"model\":\"qmodel_38max\",\"memoryMode\":\"platform\"}", 2));

        BizException ex = assertThrows(BizException.class, () -> service.requireCompleteConfig(9L, TENANT));
        assertEquals("17007", ex.getCode());
    }

    @Test
    void requireCompleteConfig_refuses_a_config_without_memory_mode() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"model\":\"qmodel_38max\",\"reasoningEffort\":\"low\",\"contextWindow\":\"400000\"}", 2));

        BizException ex = assertThrows(BizException.class, () -> service.requireCompleteConfig(9L, TENANT));
        assertEquals("17007", ex.getCode());
    }

    @Test
    void requireCompleteConfig_names_the_rotated_out_model_it_refuses() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"model\":\"removed-model\",\"reasoningEffort\":\"low\",\"contextWindow\":\"400000\","
                        + "\"memoryMode\":\"none\"}", 3));

        BizException ex = assertThrows(BizException.class, () -> service.requireCompleteConfig(9L, TENANT));
        assertEquals("17006", ex.getCode());
        assertTrue(ex.getMessage().contains("removed-model"));
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test
    void requireCompleteConfig_accepts_a_non_qoder_executor_that_only_needs_memory_mode() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "CLAUDE_CODE",
                "{\"memoryMode\":\"provider-local\"}", 2));

        ExecutorLaunchConfigService.LaunchConfig config = service.requireCompleteConfig(9L, TENANT);

        assertEquals("provider-local", config.memoryMode);
        assertNull(config.model);
    }

    @Test
    void requireCompleteConfig_throws_not_found_for_a_deleted_executor() {
        when(executorDao.findById(9L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> service.requireCompleteConfig(9L, TENANT));
        assertEquals("17001", ex.getCode());
    }

    @Test
    void requireCompleteConfig_throws_not_found_on_tenant_mismatch() {
        when(executorDao.findById(9L)).thenReturn(executor(9L, "QODER_CLI",
                "{\"model\":\"qmodel_38max\",\"reasoningEffort\":\"low\",\"contextWindow\":\"400000\","
                        + "\"memoryMode\":\"none\"}", 1));

        BizException ex = assertThrows(BizException.class, () -> service.requireCompleteConfig(9L, 999L));
        assertEquals("17001", ex.getCode());
    }

    @Test void upgradePolicyIsManagedForNonQoderAndOldWritesPreserveIt() {
        ExecutorDO e = executor(1, "CLAUDE_CODE", "{\"memoryMode\":\"platform\",\"modelUpgradePolicy\":{\"enabled\":true,\"levels\":[{\"entryCount\":3,\"model\":\"opus\"}]}}", 1);
        when(executorDao.findById(1L)).thenReturn(e);
        when(executorDao.updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong())).thenReturn(1);
        assertEquals(3, service.readStoredConfig(1, TENANT).getModelUpgradePolicy().getLevels().get(0).getEntryCount());
        UpdateExecutorLaunchConfigRequest request = new UpdateExecutorLaunchConfigRequest(); request.setVersion(1);
        assertTrue(service.updateConfig(1, TENANT, request, USER).getModelUpgradePolicy().isEnabled());
        ModelUpgradePolicy policy = new ModelUpgradePolicy(); policy.setEnabled(true);
        ModelUpgradePolicy.Level level = new ModelUpgradePolicy.Level(); level.setEntryCount(1); level.setModel("opus");
        policy.setLevels(java.util.List.of(level)); request.setModelUpgradePolicy(policy);
        assertThrows(BizException.class, () -> service.updateConfig(1,TENANT,request,USER));
        level.setEntryCount(2);
        assertEquals("opus", service.updateConfig(1,TENANT,request,USER).getModelUpgradePolicy().getLevels().get(0).getModel());
        policy.setEnabled(false); policy.setLevels(java.util.List.of());
        assertFalse(service.updateConfig(1,TENANT,request,USER).getModelUpgradePolicy().isEnabled());
    }

    @Test void upgradePolicyRejectsAModelOnlyAnotherWorkspaceCatalogOffers() {
        when(executorDao.findById(1L)).thenReturn(executor(1L, "QODER_CLI",
                "{\"model\":\"auto\",\"memoryMode\":\"platform\",\"reasoningEffort\":\"medium\","
                        + "\"contextWindow\":\"260000\"}", 1));
        when(executorDao.updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong())).thenReturn(1);
        // The executor's workspace only offers auto; workspace 200 additionally offers ultimate.
        when(modelCatalogService.read(TENANT, "qoder")).thenReturn(new ProviderModelCatalogVO("qoder",
                List.of(new ProviderModelCatalogItemVO("auto", "Auto (default)")), new Date()));
        when(modelCatalogService.read(200L, "qoder")).thenReturn(new ProviderModelCatalogVO("qoder",
                List.of(new ProviderModelCatalogItemVO("auto", "Auto (default)"),
                        new ProviderModelCatalogItemVO("ultimate", "Ultimate")), new Date()));
        ModelUpgradePolicy policy = new ModelUpgradePolicy(); policy.setEnabled(true);
        ModelUpgradePolicy.Level level = new ModelUpgradePolicy.Level(); level.setEntryCount(2); level.setModel("ultimate");
        policy.setLevels(java.util.List.of(level));
        UpdateExecutorLaunchConfigRequest request = req(1, "platform", "auto", "medium", "260000");
        request.setModelUpgradePolicy(policy);

        BizException rejected = assertThrows(BizException.class,
                () -> service.updateConfig(1L, TENANT, request, USER));

        assertEquals("17006", rejected.getCode());
        verify(executorDao, never()).updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong());
    }

    @Test void upgradePolicyAcceptsAModelTheExecutorsOwnWorkspaceCatalogOffers() {
        when(executorDao.findById(1L)).thenReturn(executor(1L, "QODER_CLI",
                "{\"model\":\"auto\",\"memoryMode\":\"platform\",\"reasoningEffort\":\"medium\","
                        + "\"contextWindow\":\"260000\"}", 1));
        when(executorDao.updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong())).thenReturn(1);
        when(modelCatalogService.read(TENANT, "qoder")).thenReturn(new ProviderModelCatalogVO("qoder",
                List.of(new ProviderModelCatalogItemVO("auto", "Auto (default)"),
                        new ProviderModelCatalogItemVO("ultimate", "Ultimate")), new Date()));
        ModelUpgradePolicy policy = new ModelUpgradePolicy(); policy.setEnabled(true);
        ModelUpgradePolicy.Level level = new ModelUpgradePolicy.Level(); level.setEntryCount(2); level.setModel("ultimate");
        policy.setLevels(java.util.List.of(level));
        UpdateExecutorLaunchConfigRequest request = req(1, "platform", "auto", "medium", "260000");
        request.setModelUpgradePolicy(policy);

        ExecutorLaunchConfigVO saved = service.updateConfig(1L, TENANT, request, USER);

        assertEquals("ultimate", saved.getModelUpgradePolicy().getLevels().get(0).getModel());
        verify(modelCatalogService, never()).read(200L, "qoder");
    }

    @Test void fractionalEntryThresholdsAreRejectedAtJsonBoundary() {
        assertThrows(com.fasterxml.jackson.core.JsonProcessingException.class, () ->
                new com.fasterxml.jackson.databind.ObjectMapper().readValue(
                        "{\"enabled\":true,\"levels\":[{\"entryCount\":2.5,\"model\":\"best\"}]}", ModelUpgradePolicy.class));
    }

    @Test void policyOnlyUpdatePreservesStartupFieldsAndDoesNotRepairRetiredDefaultModel() {
        ExecutorDO e = executor(1, "QODER_CLI", "{\"model\":\"retired-default\",\"memoryMode\":\"none\",\"reasoningEffort\":\"high\",\"contextWindow\":\"400000\",\"maxConcurrentDispatches\":8}", 7);
        when(executorDao.findById(1L)).thenReturn(e);
        when(executorDao.updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong())).thenReturn(1);
        UpdateExecutorLaunchConfigRequest req = new UpdateExecutorLaunchConfigRequest(); req.setVersion(7);
        ModelUpgradePolicy policy = new ModelUpgradePolicy(); policy.setEnabled(false);
        ModelUpgradePolicy.Level level = new ModelUpgradePolicy.Level(); level.setEntryCount(2); level.setModel("retired-upgrade");
        policy.setLevels(java.util.List.of(level)); req.setModelUpgradePolicy(policy);
        var result = service.updateModelUpgradePolicy(1,TENANT,req,USER);
        assertEquals("retired-default",result.getModel()); assertEquals("none",result.getMemoryMode());
        assertEquals("high",result.getReasoningEffort()); assertEquals("400000",result.getContextWindow());
        assertEquals(8,result.getMaxConcurrentDispatches()); assertEquals(8,result.getVersion());
        when(executorDao.updateLaunchConfig(anyLong(), anyLong(), anyString(), anyInt(), anyLong())).thenReturn(0);
        assertThrows(BizException.class, () -> service.updateModelUpgradePolicy(1,TENANT,req,USER));
    }

    @Test void policyOnlyWritePreservesUnknownFieldsAndDoesNotPersistLegacyDefaults() throws Exception {
        when(executorDao.findById(1L)).thenReturn(executor(1,"CLAUDE_CODE","{\"memoryMode\":\"platform\",\"customFlag\":\"keep\"}",1));
        when(executorDao.updateLaunchConfig(anyLong(),anyLong(),anyString(),anyInt(),anyLong())).thenReturn(1);
        var request = new UpdateExecutorLaunchConfigRequest(); request.setVersion(1);
        var policy = new ModelUpgradePolicy(); policy.setEnabled(false); policy.setLevels(java.util.List.of()); request.setModelUpgradePolicy(policy);
        service.updateModelUpgradePolicy(1,TENANT,request,USER);
        var json = ArgumentCaptor.forClass(String.class);
        verify(executorDao).updateLaunchConfig(eq(1L),eq(TENANT),json.capture(),eq(1),eq(USER));
        var root = new com.fasterxml.jackson.databind.ObjectMapper().readTree(json.getValue());
        assertEquals("keep",root.path("customFlag").asText()); assertFalse(root.has("maxConcurrentDispatches"));
        assertFalse(root.has("model"));
    }
}
