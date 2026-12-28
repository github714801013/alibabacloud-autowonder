package com.aliyun.autowonder.executor;

import com.aliyun.autowonder.access.WorkspaceAccessLevel;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.executor.dto.CreateExecutorRequest;
import com.aliyun.autowonder.executor.dto.ExecutorLaunchConfigVO;
import com.aliyun.autowonder.executor.dto.SelectOptionVO;
import com.aliyun.autowonder.executor.dto.UpdateExecutorLaunchConfigRequest;
import com.aliyun.autowonder.workspace.WorkspaceService;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;

/**
 * Server-side persistence for the executor launch config, the single source of truth the page's 启动命令 dialog, the
 * page's command generation and every MCP executor tool share. One JSON row per executor in executor.launch_config
 * guarded by an optimistic-lock version in executor.config_version. Nothing here ever reads a browser preference or
 * backfills a system default into a stored config: an incomplete config is reported as incomplete.
 */
@Service
public class ExecutorLaunchConfigService {

    public static final int DEFAULT_MAX_CONCURRENT_DISPATCHES = 10;
    public static final int MAX_CONCURRENT_DISPATCHES = ExecutorConcurrencyPolicy.MAX_CONCURRENT_DISPATCHES;
    public static final int MAX_PREFIX_COMMAND_LENGTH = 4000;

    private static final Logger log = LoggerFactory.getLogger(ExecutorLaunchConfigService.class);
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private final ExecutorDao executorDao;
    private final ExecutorLaunchOptionsService options;
    private ExecutorConcurrencyPolicy concurrencyPolicy;
    private com.aliyun.autowonder.runtimeinstance.QcaBindingService qcaBindings;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setConcurrencyPolicy(ExecutorConcurrencyPolicy concurrencyPolicy) {
        this.concurrencyPolicy = concurrencyPolicy;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public void setQcaBindings(com.aliyun.autowonder.runtimeinstance.QcaBindingService service) { qcaBindings = service; }

    /** Credentials stay in the server; the browser receives only enabled model identifiers and names. */
    public List<com.aliyun.autowonder.runtimeinstance.QcaBindingService.ModelChoice> availableQcaModels(long id, long tenantId) {
        ExecutorDO executor = requireExecutor(id, tenantId);
        requireManagedQca(executor);
        return qcaBindings.availableModelsForBinding(executor);
    }

    private com.aliyun.autowonder.runtimeinstance.RuntimeInstanceService managedControl;
    private com.aliyun.autowonder.runtimeinstance.RuntimeInstanceOperationDao managedOperations;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    public void configureManagedControl(com.aliyun.autowonder.runtimeinstance.RuntimeInstanceService control,
            com.aliyun.autowonder.runtimeinstance.RuntimeInstanceOperationDao operations) {managedControl=control;managedOperations=operations;}
    private com.aliyun.autowonder.runtimeinstance.RuntimeInstanceDao managedInstances;
    private org.springframework.jdbc.core.JdbcTemplate managedJdbc;
    private com.aliyun.autowonder.runtimeinstance.ManagedCompatibilityGate managedGate;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    public void configureManagedUpdates(com.aliyun.autowonder.runtimeinstance.RuntimeInstanceDao instances,
            org.springframework.jdbc.core.JdbcTemplate jdbc,
            com.aliyun.autowonder.runtimeinstance.ManagedCompatibilityGate gate) {
        managedInstances=instances;managedJdbc=jdbc;managedGate=gate;
    }

    /** Preserve the instance snapshot revision contract for the existing managed-only writer. */
    private com.aliyun.autowonder.runtimeinstance.RuntimeInstanceDO beginManagedUpdate(ExecutorDO executor) {
        return beginManagedUpdate(executor,null,false);
    }
    private com.aliyun.autowonder.runtimeinstance.RuntimeInstanceDO beginManagedUpdate(ExecutorDO executor,String proposedRoot,boolean checkRoot) {
        if(!"managed".equals(executor.getManagementMode())) return null;
        if(managedInstances==null || managedJdbc==null || managedGate==null
                || executor.getRuntimeInstanceId()==null
                || !org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("managed configuration transaction unavailable");
        managedGate.requireMode("managed");
        var instance=managedInstances.lockById(executor.getTenantId(),executor.getRuntimeInstanceId());
        if(instance==null) throw new IllegalStateException("managed configuration instance unavailable");
        var current=managedJdbc.queryForList("SELECT id FROM executor WHERE tenant_id=? AND runtime_instance_id=? AND id=? AND management_mode='managed' AND config_version=? AND worker_generation=? AND is_deleted=0 FOR UPDATE",executor.getTenantId(),executor.getRuntimeInstanceId(),executor.getId(),executor.getConfigVersion(),executor.getWorkerGeneration());
        if(current.size()!=1) throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_VERSION_CONFLICT);
        com.aliyun.autowonder.runtimeinstance.QcaBindingService.requireActiveForUpdate(managedJdbc,executor);
        if(instance.getActiveOperationId()!=null) {
            if(managedOperations==null)throw new IllegalStateException("managed operation scope unavailable");
            var active=managedOperations.findById(executor.getTenantId(),instance.getId(),instance.getActiveOperationId());
            if(active==null)throw new IllegalStateException("managed operation scope unavailable");
            if(com.aliyun.autowonder.runtimeinstance.RuntimeWorkerLifecycleService.isWorkerOperation(active.getOperationType())) {
                try {
                    var scope=JSON_MAPPER.readTree(active.getFrozenInventory()).path("workerTransition");
                    if(Long.toString(executor.getId()).equals(scope.path("targetExecutorId").asText()))throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_VERSION_CONFLICT);
                } catch(JsonProcessingException invalid) {throw new IllegalStateException("managed operation scope unavailable");}
            }
        }
        if(checkRoot && proposedRoot!=null && !proposedRoot.isBlank()) {
            if(managedControl==null)throw BizException.keyed(ErrorCode.PARAM_INVALID,"runtime.control.workspace_static_incompatible",null,"managed root observation unavailable");
            managedControl.requireCanonicalWorkspaceRoot(instance,executor,proposedRoot);
        }
        return instance;
    }
    private void finishManagedUpdate(com.aliyun.autowonder.runtimeinstance.RuntimeInstanceDO instance) {
        if(instance==null) return;
        long previous=instance.getDesiredRevision();
        instance.setDesiredRevision(Math.addExact(previous,1));instance.setAdmissionState("CLOSED");
        if(managedInstances.updateState(instance,instance.getManagerEpoch(),previous)!=1)
            throw new IllegalStateException("managed configuration revision changed");
    }

    /**
     * A managed binding's protected configuration must stay byte-identical for one config version, so the
     * capability ceiling is frozen here and refreshed only when a new version is saved.
     */
    void freezeManagedCeiling(ExecutorDO executor,
            com.aliyun.autowonder.runtimeinstance.RuntimeInstanceDO instance, LaunchConfig stored) {
        if (!"managed".equals(executor.getManagementMode())) return;
        if (ExecutorConcurrencyPolicy.isQca(executor)) {
            stored.managedConcurrencyCeiling = ExecutorConcurrencyPolicy.MAX_CONCURRENT_DISPATCHES;
            return;
        }
        if (concurrencyPolicy == null) return;
        String release = instance == null ? null
                : instance.getObservedRelease() == null ? instance.getDesiredRelease() : instance.getObservedRelease();
        stored.managedConcurrencyCeiling = concurrencyPolicy.managedCeiling(executor, release);
    }
    private final WorkspaceService workspaceService;

    public ExecutorLaunchConfigService(ExecutorDao executorDao, ExecutorLaunchOptionsService options) {
        this(executorDao, options, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ExecutorLaunchConfigService(ExecutorDao executorDao, ExecutorLaunchOptionsService options,
            WorkspaceService workspaceService) {
        this.executorDao = executorDao;
        this.options = options;
        this.workspaceService = workspaceService;
    }

    /**
     * 前置命令会随启动命令一起由管理员复制执行，只有工作空间管理员可以设置或修改；
     * 编辑其他字段时原值写法不变（调用方先比对旧值）。清空始终允许，攻击面只会缩小。
     */
    public void requirePrefixCommandAdmin(long tenantId, long userId, String prefixCommand) {
        if (prefixCommand == null) {
            return;
        }
        requireWorkspaceAdmin(tenantId, userId, "executor.launch.prefix_admin_required",
                "prefix command requires workspace ADMIN");
    }

    private void requireWorkspaceAdmin(long tenantId, long userId, String messageKey, String diagnostic) {
        if (!workspaceService.activeAccessLevel(tenantId, userId).allows(WorkspaceAccessLevel.ADMIN)) {
            throw BizException.keyed(ErrorCode.NO_PERMISSION, messageKey, null, diagnostic);
        }
    }

    /**
     * Page read path. A missing config is not an error: it returns every field null at version 1 so the page can show
     * 「未配置」 and the first PUT can carry version=1. A stored model the live catalog no longer offers is cleared here
     * and best-effort written back, so the page prompts the operator to pick again instead of launching a dead id; the
     * write-back never blocks the read and, when it lands, the returned version already reflects the bump.
     */
    /**
     * Read-only view of exactly what the database holds, for the MCP config query tool. Never writes back and never
     * re-resolves a rotated-out model, so a caller learns the truth instead of a silently repaired value; an
     * executor that does not exist in this workspace is an error, not an empty config.
     */
    public ExecutorLaunchConfigVO readStoredConfig(long id, long tenantId) {
        ExecutorDO executor = requireExecutor(id, tenantId);
        LaunchConfig stored = parse(executor.getLaunchConfig());
        int version = versionOf(executor);
        String provider = ExecutorLaunchOptionsService.resolveProvider(executor.getClientKind());
        ExecutorLaunchConfigVO vo = toVo(stored, version, "qca".equals(provider) || ExecutorLaunchOptionsService.isQoderFamily(provider));
        vo.setMaxConcurrentDispatchesCeiling(ceilingOf(executor));
        return vo;
    }

    /**
     * Page and MCP write path. Validates every value against the same source of truth the create form uses; a model
     * the catalog no longer offers is rejected so a dead id is never persisted, and a stale version is a conflict the
     * page turns into "刷新后重试". The returned VO is what the database now holds.
     *
     * <p>Executors created before client kinds were enforced (client_kind NULL/blank) recover here: the caller must
     * pick QODER_CLI/QODER_CN_CLI once and the kind is persisted with the config in the same guarded write, so the
     * row is command-ready afterwards. An executor that already has a kind never has it changed.
     */
    @org.springframework.transaction.annotation.Transactional
    public ExecutorLaunchConfigVO updateConfig(long id, long tenantId, UpdateExecutorLaunchConfigRequest req,
            long userId) {
        ExecutorDO executor = requireExecutor(id, tenantId);
        if (req == null || req.getVersion() == null) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.config.version_required", null, "缺少启动配置版本号");
        }
        int expectedVersion = req.getVersion();
        String kindToPersist = resolveRecoveryClientKind(executor.getClientKind(), req.getClientKind());
        LaunchConfig stored = resolveUpdatedConfig(tenantId, executor, req,
                kindToPersist != null ? kindToPersist : executor.getClientKind());
        LaunchConfig previous = parse(executor.getLaunchConfig());
        if (stored.prefixCommand != null && !stored.prefixCommand.equals(previous.prefixCommand)) {
            requirePrefixCommandAdmin(tenantId, userId, stored.prefixCommand);
        }
        // 平台服务地址同时决定启动命令的 --ws-url 与任务包内的平台 MCP 地址，修改或新增时同样只允许管理员；
        // 清空（null）始终允许，攻击面只会缩小。
        if (stored.serverBaseUrl != null && !stored.serverBaseUrl.equals(previous.serverBaseUrl)) {
            requireWorkspaceAdmin(tenantId, userId, "executor.launch.server_base_url_admin_required",
                    "server base url requires workspace ADMIN");
        }
        var managedUpdate=beginManagedUpdate(executor,stored.workspaceRoot,true);
        freezeManagedCeiling(executor, managedUpdate, stored);
        int rows = kindToPersist != null
                ? executorDao.updateLaunchConfigWithClientKind(id, tenantId, toJson(stored), kindToPersist,
                        expectedVersion, userId)
                : executorDao.updateLaunchConfig(id, tenantId, toJson(stored), expectedVersion, userId);
        if (rows == 0) {
            throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_VERSION_CONFLICT);
        }
        finishManagedUpdate(managedUpdate);
        String provider = ExecutorLaunchOptionsService.resolveProvider(kindToPersist != null ? kindToPersist : executor.getClientKind());
        ExecutorLaunchConfigVO vo = toVo(stored, expectedVersion + 1, "qca".equals(provider) || ExecutorLaunchOptionsService.isQoderFamily(provider));
        vo.setMaxConcurrentDispatchesCeiling(ceilingOf(executor, stored));
        return vo;
    }

    public LaunchConfig previewConfig(long id, long tenantId, UpdateExecutorLaunchConfigRequest request) {
        ExecutorDO executor = requireExecutor(id, tenantId);
        if (request == null || request.getVersion() == null) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.config.version_required", null, "缺少启动配置版本号");
        }
        if (request.getVersion() != versionOf(executor)) {
            throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_VERSION_CONFLICT);
        }
        String recoveredKind = resolveRecoveryClientKind(executor.getClientKind(), request.getClientKind());
        return resolveUpdatedConfig(tenantId, executor, request,
                recoveredKind != null ? recoveredKind : executor.getClientKind());
    }

    private LaunchConfig resolveUpdatedConfig(long tenantId, ExecutorDO executor,
            UpdateExecutorLaunchConfigRequest req, String clientKind) {
        LaunchConfig previous = parse(executor.getLaunchConfig());
        if ("QODER_CLOUD_AGENT".equals(clientKind)) {
            requireManagedQca(executor);
            // An existing binding's authority/environment is immutable here. No provisioning or credential rewrite.
            if (req.getReasoningEffort() != null || req.getContextWindow() != null || req.getRuntimeVersion() != null
                    || req.getWorkspaceRoot() != null || req.getDaemonName() != null || req.getDebug() != null
                    || req.getModelUpgradePolicy() != null
                    || req.getMemoryMode() != null && !java.util.Objects.equals(req.getMemoryMode(), previous.memoryMode))
                throw BizException.keyed(ErrorCode.PARAM_INVALID, "runtime.qca.config_invalid", null, "Only model and concurrency may change on an existing QCA binding");
            var draft = new CreateExecutorRequest();
            draft.setClientKind(clientKind); draft.setName(executor.getName()); draft.setMemoryMode(previous.memoryMode);
            draft.setModel(req.getModel() == null ? previous.model : req.getModel());
            draft.setMaxConcurrentDispatches(req.getMaxConcurrentDispatches() == null ? previous.maxConcurrentDispatches : req.getMaxConcurrentDispatches());
            LaunchConfig validated = resolveManagedQca(draft);
            previous.model = validated.model;
            previous.maxConcurrentDispatches = validated.maxConcurrentDispatches;
            return previous;
        }
        LaunchConfig stored = resolve(tenantId, clientKind,
                req.getMemoryMode(), req.getModel(),
                req.getReasoningEffort(), req.getContextWindow(), req.getExtraArgs(), req.getPrefixCommand(), true);
        stored.runtimeStorageHandoff = previous.runtimeStorageHandoff;
        stored.managedConcurrencyCeiling = previous.managedConcurrencyCeiling;
        stored.maxConcurrentDispatches = resolveMaxConcurrentDispatches(req.getMaxConcurrentDispatches() != null
                ? req.getMaxConcurrentDispatches() : previous.maxConcurrentDispatches);
        stored.modelUpgradePolicy = req.getModelUpgradePolicy() == null
                ? previous.modelUpgradePolicy : validatePolicy(tenantId, req.getModelUpgradePolicy(),
                        clientKind);
        stored.runtimeVersion = req.getRuntimeVersion() == null ? previous.runtimeVersion : runtimeVersion(req.getRuntimeVersion());
        stored.runtimeVersionPinned = req.getRuntimeVersion() == null ? previous.runtimeVersionPinned
                : stored.runtimeVersion == null ? null : true;
        stored.workspaceRoot = req.getWorkspaceRoot() == null ? previous.workspaceRoot : launchText(req.getWorkspaceRoot(), 4096);
        stored.daemonName = req.getDaemonName() == null ? previous.daemonName : launchText(req.getDaemonName(), 200);
        stored.debug = req.getDebug() == null ? previous.debug : req.getDebug();
        stored.serverBaseUrl = req.getServerBaseUrl() == null
                ? previous.serverBaseUrl : normalizeServerBaseUrl(req.getServerBaseUrl());
        return stored;
    }

    private static void requireManagedQca(ExecutorDO executor) {
        if (!"managed".equals(executor.getManagementMode()) || !"qca".equals(executor.getProviderId())
                || !"QODER_CLOUD_AGENT".equals(executor.getClientKind()) || executor.getRuntimeInstanceId() == null)
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "runtime.qca.config_invalid", null, "Managed QCA binding required");
    }

    /** Policy-only write: preserve every launch field, including legacy and retired model values. */
    @org.springframework.transaction.annotation.Transactional
    public ExecutorLaunchConfigVO updateModelUpgradePolicy(long id, long tenantId,
            UpdateExecutorLaunchConfigRequest request, long userId) {
        ExecutorDO executor = requireExecutor(id, tenantId);
        if (request == null || request.getVersion() == null) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.config.version_required", null, "缺少启动配置版本号");
        }
        if (request.getModelUpgradePolicy() == null) throw invalidPolicy();
        LaunchConfig stored = parse(executor.getLaunchConfig());
        stored.modelUpgradePolicy = validatePolicy(tenantId, request.getModelUpgradePolicy(),
                executor.getClientKind());
        var managedUpdate=beginManagedUpdate(executor);
        if (executorDao.updateLaunchConfig(id, tenantId, mergePolicy(executor.getLaunchConfig(), stored.modelUpgradePolicy), request.getVersion(), userId) == 0)
            throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_VERSION_CONFLICT);
        finishManagedUpdate(managedUpdate);
        ExecutorLaunchConfigVO vo = toVo(stored, request.getVersion() + 1, ExecutorLaunchOptionsService.isQoderFamily(
                ExecutorLaunchOptionsService.resolveProvider(executor.getClientKind())));
        vo.setMaxConcurrentDispatchesCeiling(ceilingOf(executor));
        return vo;
    }

    private Integer ceilingOf(ExecutorDO executor) {
        return ceilingOf(executor, parse(executor.getLaunchConfig()));
    }

    private Integer ceilingOf(ExecutorDO executor, LaunchConfig stored) {
        if (concurrencyPolicy == null) return null;
        if ("managed".equals(executor.getManagementMode())) {
            // Frozen when the saved config version was created: this is exactly what the worker applies.
            return concurrencyPolicy.frozenManagedCeiling(executor, stored.managedConcurrencyCeiling);
        }
        return concurrencyPolicy.ceiling(executor);
    }

    private String mergePolicy(String json, ModelUpgradePolicy policy) {
        try {
            var root = json == null || json.isBlank() ? JSON_MAPPER.createObjectNode() : JSON_MAPPER.readTree(json);
            if (!(root instanceof com.fasterxml.jackson.databind.node.ObjectNode object)) {
                throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.config.serialization_failed", null, "Invalid stored launch config");
            }
            object.set("modelUpgradePolicy", JSON_MAPPER.valueToTree(policy));
            return JSON_MAPPER.writeValueAsString(object);
        } catch (JsonProcessingException error) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.config.serialization_failed", null, "Invalid stored launch config");
        }
    }

    /**
     * Resolves the client kind a legacy-kindless executor should be recovered with: null means the executor already
     * has one and this write must not touch it. A kindless executor must pick a creatable Qoder kind in the same
     * save, because a config saved without a kind still cannot produce a command; a typed executor asked for a
     * different kind is refused instead of silently rewritten.
     */
    private static String resolveRecoveryClientKind(String currentKind, String requestedKind) {
        if (isNotBlank(currentKind)) {
            if (isNotBlank(requestedKind) && !currentKind.trim().equalsIgnoreCase(requestedKind.trim())) {
                throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.config.client_kind_immutable",
                        new Object[]{currentKind}, "执行器客户端类型已存在（" + currentKind + "），不允许通过启动配置修改");
            }
            return null;
        }
        if (!isNotBlank(requestedKind)) {
            throw BizException.keyed(ErrorCode.EXECUTOR_CLIENT_KIND_MISSING, "executor.config.client_kind_required", null,
                    "该执行器缺少客户端类型，请在保存启动配置时选择客户端类型");
        }
        String canonical = ExecutorLaunchOptionsService.canonicalClientKind(requestedKind);
        if (!ExecutorLaunchOptionsService.isCreatableClientKind(canonical)) {
            throw new BizException(ErrorCode.EXECUTOR_CLIENT_KIND_INVALID);
        }
        return canonical;
    }

    /**
     * Resolves the config a brand new executor is created with, so create and update validate identically and the row
     * is command-ready the moment it exists. An omitted value takes the same default the create dialog pre-fills; an
     * explicitly passed model the catalog no longer offers is rejected rather than silently replaced.
     */
    public static LaunchConfig resolveManagedQca(CreateExecutorRequest req) {
        if (req == null || !"QODER_CLOUD_AGENT".equals(req.getClientKind()) || req.getName() == null
                || req.getName().isBlank() || req.getName().trim().length() > 128
                || req.getReasoningEffort() != null || req.getContextWindow() != null)
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "runtime.qca.config_invalid", null, "Invalid managed QCA configuration");
        String memory = req.getMemoryMode() == null ? "platform" : req.getMemoryMode();
        if (!java.util.Set.of("platform", "none").contains(memory))
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "runtime.qca.config_invalid", null, "Invalid managed QCA configuration");
        String model = req.getModel() == null ? "auto" : req.getModel();
        if (!model.matches("[A-Za-z0-9_.:/+-]{1,200}"))
            throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_MODEL_INVALID);
        LaunchConfig config = new LaunchConfig();
        config.memoryMode = memory;
        config.model = model;
        config.maxConcurrentDispatches = resolveMaxConcurrentDispatches(req.getMaxConcurrentDispatches());
        return config;
    }

    public LaunchConfig resolveForCreate(long tenantId, CreateExecutorRequest req) {
        boolean explicitModel = req != null && isNotBlank(req.getModel());
        // An omitted model takes the same catalog-derived default the create dialog pre-fills; an explicitly passed
        // one must still be offered, so a dead id is never persisted behind the operator's back.
        LaunchConfig config = resolve(tenantId, req == null ? null : req.getClientKind(),
                req == null ? null : req.getMemoryMode(),
                explicitModel ? req.getModel() : null,
                req == null ? null : req.getReasoningEffort(),
                req == null ? null : req.getContextWindow(),
                req == null ? null : req.getExtraArgs(),
                req == null ? null : req.getPrefixCommand(),
                explicitModel);
        config.maxConcurrentDispatches = resolveMaxConcurrentDispatches(req == null ? null : req.getMaxConcurrentDispatches());
        return config;
    }

    /**
     * The config command generation must use. An incomplete config (a row created before launch config persistence, or
     * one cleared because its model rotated out) is refused instead of being padded with system defaults, and a model
     * the catalog no longer offers must be re-saved before a command may be generated again.
     */
    public LaunchConfig requireCompleteConfig(long id, long tenantId) {
        return requireCompleteConfig(id, tenantId, null);
    }

    public LaunchConfig requireCompleteConfig(long id, long tenantId, Integer expectedVersion) {
        ExecutorDO executor = requireExecutor(id, tenantId);
        if (expectedVersion != null && expectedVersion != versionOf(executor)) {
            throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_VERSION_CONFLICT);
        }
        LaunchConfig stored = parse(executor.getLaunchConfig());
        String provider = ExecutorLaunchOptionsService.resolveProvider(executor.getClientKind());
        if (!isNotBlank(stored.memoryMode)) {
            throw incomplete();
        }
        if (!ExecutorLaunchOptionsService.isQoderFamily(provider)) {
            stored.model = null;
            stored.reasoningEffort = null;
            stored.contextWindow = null;
            return stored;
        }
        if (!isNotBlank(stored.model) || !isNotBlank(stored.reasoningEffort)
                || !isNotBlank(stored.contextWindow)) {
            throw incomplete();
        }
        if (!modelIds(tenantId, provider).contains(stored.model)) {
            throw BizException.keyed(ErrorCode.EXECUTOR_LAUNCH_CONFIG_MODEL_INVALID, "executor.config.saved_model_unavailable",
                    new Object[]{stored.model}, "已保存的模型 " + stored.model + " 已不可用，请重新选择并保存启动配置");
        }
        return stored;
    }

    public String toJson(LaunchConfig config) {
        try {
            return JSON_MAPPER.writeValueAsString(config);
        } catch (JsonProcessingException exception) {
            throw BizException.keyed(ErrorCode.SYSTEM_ERROR, "executor.config.serialization_failed", null, "启动配置序列化失败");
        }
    }

    /**
     * Shared create/update validation. {@code requireKnownModel} rejects a model id the catalog does not offer; when
     * it is false the caller is asking for a default and the id is demoted to a usable one instead.
     */
    private LaunchConfig resolve(long tenantId, String clientKind, String memoryMode, String model,
            String reasoningEffort, String contextWindow, String extraArgs, String prefixCommand,
            boolean requireKnownModel) {
        String provider = ExecutorLaunchOptionsService.resolveProvider(clientKind);
        LaunchConfig config = new LaunchConfig();
        config.memoryMode = options.resolveMemoryMode(memoryMode);
        // 扩展参数与前置命令都与客户端类型无关，因此在 Qoder 分支之前就校验并落库。
        config.extraArgs = ExecutorLaunchExtraArgs.normalize(extraArgs);
        config.prefixCommand = normalizePrefixCommand(prefixCommand);
        if (!ExecutorLaunchOptionsService.isQoderFamily(provider)) {
            return config;
        }
        String requested = model == null ? null : model.trim();
        if (isNotBlank(requested) && modelIds(tenantId, provider).contains(requested)) {
            config.model = requested;
        } else if (requireKnownModel || isNotBlank(requested)) {
            throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_MODEL_INVALID);
        } else {
            config.model = ExecutorLaunchOptionsService.chooseModel(options.models(tenantId, provider), requested);
        }
        config.reasoningEffort = options.resolveReasoningEffort(config.model, reasoningEffort);
        config.contextWindow = options.resolveContextWindow(contextWindow);
        return config;
    }

    /**
     * 前置命令是任意 shell 文本，只做长度与 NUL 校验：不解析、不改写、不补分隔符，非空白内容原样落库。
     */
    private static String normalizePrefixCommand(String prefixCommand) {
        if (prefixCommand == null || prefixCommand.isBlank()) {
            return null;
        }
        if (prefixCommand.length() > MAX_PREFIX_COMMAND_LENGTH) {
            throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_PREFIX_COMMAND_INVALID,
                    "前置命令不能超过 " + MAX_PREFIX_COMMAND_LENGTH + " 个字符");
        }
        if (prefixCommand.indexOf('\0') >= 0) {
            throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_PREFIX_COMMAND_INVALID,
                    "前置命令不能包含 NUL 字符");
        }
        return prefixCommand;
    }

    /**
     * 执行器级平台服务地址只接受 scheme://host[:port]，路径、查询参数、片段和用户信息一律拒绝；
     * 空白表示回退全局品牌地址。
     */
    private static String normalizeServerBaseUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme();
            if ((!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                    || uri.getHost() == null || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || !uri.getRawPath().isEmpty()) {
                throw invalidServerBaseUrl();
            }
            return trimmed;
        } catch (URISyntaxException | IllegalArgumentException exception) {
            throw invalidServerBaseUrl();
        }
    }

    private static BizException invalidServerBaseUrl() {
        return BizException.keyed(ErrorCode.PARAM_INVALID, "executor.config.server_base_url_invalid", null,
                "平台服务地址必须是 scheme://host[:port] 形式的 http(s) 地址，且不能包含路径、查询参数或片段");
    }

    private static BizException incomplete() {
        return new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_INCOMPLETE);
    }

    private ExecutorDO requireExecutor(long id, long tenantId) {
        ExecutorDO executor = executorDao.findById(id);
        if (executor == null || executor.getTenantId() == null || executor.getTenantId() != tenantId) {
            throw new BizException(ErrorCode.EXECUTOR_NOT_FOUND);
        }
        return executor;
    }


    private List<String> modelIds(long tenantId, String provider) {
        return options.models(tenantId, provider).stream().map(SelectOptionVO::getValue).toList();
    }

    private static int versionOf(ExecutorDO executor) {
        return executor.getConfigVersion() == null ? 1 : executor.getConfigVersion();
    }

    public static LaunchConfig parse(String json) {
        if (json == null || json.isBlank()) {
            return new LaunchConfig();
        }
        try {
            LaunchConfig parsed = JSON_MAPPER.readValue(json, LaunchConfig.class);
            if (parsed == null) return new LaunchConfig();
            if (parsed.maxConcurrentDispatches == null && isNotBlank(parsed.memoryMode)) {
                parsed.maxConcurrentDispatches = DEFAULT_MAX_CONCURRENT_DISPATCHES;
            }
            return parsed;
        } catch (JsonProcessingException exception) {
            log.warn("executor launch config is not valid JSON, treating it as empty");
            return new LaunchConfig();
        }
    }

    private static ExecutorLaunchConfigVO toVo(LaunchConfig config, int version, boolean qoder) {
        ExecutorLaunchConfigVO vo = new ExecutorLaunchConfigVO();
        vo.setModel(qoder ? config.model : null);
        vo.setReasoningEffort(qoder ? config.reasoningEffort : null);
        vo.setContextWindow(qoder ? config.contextWindow : null);
        vo.setMemoryMode(config.memoryMode);
        vo.setMaxConcurrentDispatches(config.maxConcurrentDispatches);
        vo.setModelUpgradePolicy(config.modelUpgradePolicy);
        vo.setRuntimeVersion(config.runtimeVersion);
        vo.setRuntimeVersionPinned(config.runtimeVersionPinned);
        vo.setWorkspaceRoot(config.workspaceRoot);
        vo.setDaemonName(config.daemonName);
        vo.setDebug(config.debug);
        vo.setExtraArgs(config.extraArgs);
        vo.setPrefixCommand(config.prefixCommand);
        vo.setServerBaseUrl(config.serverBaseUrl);
        vo.setVersion(version);
        return vo;
    }

    private static String runtimeVersion(String value) {
        String version = launchText(value, 64);
        if (version != null && (!version.matches("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)")
                || RuntimeVersion.compare(version, version).isEmpty())) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.command.version_invalid", null,
                    "执行器版本必须是 X.Y.Z 格式的稳定发布版本");
        }
        return version;
    }

    private static String launchText(String value, int maxLength) {
        if (value.isBlank()) return null;
        if (value.length() > maxLength || value.chars().anyMatch(Character::isISOControl)) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.command.parameter_invalid", null,
                    "启动参数过长或包含控制字符");
        }
        return value;
    }

    public static int resolveMaxConcurrentDispatches(Integer value) {
        if (value == null) return DEFAULT_MAX_CONCURRENT_DISPATCHES;
        if (value < 1 || value > MAX_CONCURRENT_DISPATCHES) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.config.concurrency_invalid", null, "最大并发任务数必须为 1 到 9999 的整数");
        }
        return value;
    }

    private ModelUpgradePolicy validatePolicy(long tenantId, ModelUpgradePolicy policy, String clientKind) {
        if (policy.getLevels() == null) policy.setLevels(List.of());
        if (policy.isEnabled() && policy.getLevels().isEmpty()) throw invalidPolicy();
        if (policy.getLevels().size() > 20) throw invalidPolicy();
        int previous = 1;
        java.util.Set<String> models = new java.util.HashSet<>();
        String provider = ExecutorLaunchOptionsService.resolveProvider(clientKind);
        for (ModelUpgradePolicy.Level level : policy.getLevels()) {
            if (level == null || level.getEntryCount() == null || level.getEntryCount() <= previous
                    || level.getModel() == null || level.getModel().isBlank()
                    || level.getModel().length() > 200 || !level.getModel().matches("[A-Za-z0-9_.:/+-]+")
                    || !models.add(level.getModel())) throw invalidPolicy();
            if (policy.isEnabled() && ExecutorLaunchOptionsService.isQoderFamily(provider)
                    && !modelIds(tenantId, provider).contains(level.getModel()))
                throw new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_MODEL_INVALID);
            previous = level.getEntryCount();
        }
        return policy;
    }

    private static BizException invalidPolicy() {
        return BizException.keyed(ErrorCode.PARAM_INVALID, "executor.config.upgrade_policy_invalid", null,
                "模型升级策略必须包含递增且不小于 2 的进入次数，以及不重复的有效模型 ID");
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }

    /** Persisted shape of executor.launch_config; public fields mirror the repo's JSON-column POJO style. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static final class LaunchConfig {
        public com.fasterxml.jackson.databind.JsonNode runtimeStorageHandoff;
        public ModelUpgradePolicy modelUpgradePolicy;
        public String model;
        public String reasoningEffort;
        public String contextWindow;
        public String memoryMode;
        public Integer maxConcurrentDispatches;
        public String runtimeVersion;
        public Boolean runtimeVersionPinned;
        public String workspaceRoot;
        public String daemonName;
        public Boolean debug;
        /** Managed QCA display only (non-secret): international|china|custom, and the custom host[:port].
         * Never part of the runtime config bytes; the SDK base URL lives in the encrypted credential. */
        public String qcaRegion;
        public String qcaEndpointHost;
        /** Server-managed ceiling frozen when this config version was created; never part of the protected
         * config bytes, so an instance release upgrade cannot change a version's protected configuration. */
        public Integer managedConcurrencyCeiling;
        public String extraArgs;
        public String prefixCommand;
        /** 执行器级平台服务地址覆盖；null 表示回退全局品牌地址。 */
        public String serverBaseUrl;
    }
}
