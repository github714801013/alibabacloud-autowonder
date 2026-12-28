package com.aliyun.autowonder.executor;

import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.executor.dto.CreateExecutorRequest;
import com.aliyun.autowonder.executor.dto.ExecutorUpdateVO;
import com.aliyun.autowonder.executor.dto.ExecutorVO;
import com.aliyun.autowonder.executor.dto.IssuedExecutorVO;
import com.aliyun.autowonder.json.JSONObject;
import com.aliyun.autowonder.redis.RedisManager;
import com.aliyun.autowonder.runtimeinstance.RuntimeReadinessVerifier;
import com.aliyun.autowonder.squad.SquadAttributionService;
import com.aliyun.autowonder.websocket.ExecutorSession;
import com.aliyun.autowonder.websocket.PresenceManager;
import com.aliyun.autowonder.websocket.SessionRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.websocket.Session;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ExecutorService {

    private static final Logger log = LoggerFactory.getLogger(ExecutorService.class);
    private static final String BROADCAST_CHANNEL = "node:dispatch:broadcast";
    static final long HEARTBEAT_THROTTLE_SECONDS = 60;
    final ConcurrentHashMap<Long, Instant> heartbeatPersistedAt = new ConcurrentHashMap<>();

    private final ExecutorDao executorDao;
    private final TokenService tokenService;
    private final RedisManager redisManager;
    private final PresenceManager presenceManager;
    private final SessionRegistry sessionRegistry;
    private final ExecutorLaunchConfigService launchConfigService;
    private SquadAttributionService squadAttributionService;
    private ExecutorRestartService restartService;
    private ExecutorUpdateService updateService;
    private ProviderModelCatalogService providerModelCatalogService;
    @Autowired private com.aliyun.autowonder.runtimeinstance.RuntimeInstanceDao runtimeInstances;
    private com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy providerBindings;
    private ExecutorConcurrencyPolicy concurrencyPolicy;
    private ManagedExecutorAvailability managedAvailability;
    @Autowired public void setProviderBindings(com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy policy) { providerBindings=policy; }
    @Autowired(required = false)
    public void setManagedAvailability(ManagedExecutorAvailability managedAvailability) { this.managedAvailability = managedAvailability; }
    @Autowired(required = false)
    public void setConcurrencyPolicy(ExecutorConcurrencyPolicy policy) { concurrencyPolicy=policy; }
    public com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy.BindingId replaceProvider(long executorId,long tenantId,
            com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy.ProviderConfig config,long expectedRevision) {
        if(providerBindings==null) throw new IllegalStateException("provider policy unavailable");
        return providerBindings.replaceProvider(new com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy.BindingId(tenantId,executorId),config,expectedRevision);
    }


    @Autowired
    public void setRestartService(ExecutorRestartService service) { this.restartService = service; }

    @Autowired
    public void setUpdateService(ExecutorUpdateService service) { this.updateService = service; }

    @Autowired(required = false)
    public void setProviderModelCatalogService(ProviderModelCatalogService service) {
        this.providerModelCatalogService = service;
    }


    @Autowired(required = false)
    public void setSquadAttributionService(SquadAttributionService squadAttributionService) {
        this.squadAttributionService = squadAttributionService;
    }

    @Autowired
    public ExecutorService(ExecutorDao executorDao,
                           TokenService tokenService, RedisManager redisManager,
                           PresenceManager presenceManager, SessionRegistry sessionRegistry,
                           ExecutorLaunchConfigService launchConfigService) {
        this.executorDao = executorDao;
        this.tokenService = tokenService;
        this.redisManager = redisManager;
        this.presenceManager = presenceManager;
        this.sessionRegistry = sessionRegistry;
        this.launchConfigService = launchConfigService;
    }

    @Transactional
    public IssuedExecutorVO create(long agentId, CreateExecutorRequest req, long tenantId, long userId) {
        if (req.getName() == null || req.getName().isBlank()) {
            throw new BizException(ErrorCode.EXECUTOR_NAME_REQUIRED);
        }
        // REST 与 MCP 入口共用同一类型闸门并统一大小写：落库前拒绝空/非法类型，历史空值只存在于存量数据。
        req.setClientKind(ExecutorLaunchOptionsService.requireCreatableClientKind(
                req.getClientKind(), ErrorCode.EXECUTOR_CLIENT_KIND_INVALID));
        // 先校验启动配置再落库：非法取值不能留下一个已创建的执行器和一个已签发的 Token。
        ExecutorLaunchConfigService.LaunchConfig launchConfig = launchConfigService.resolveForCreate(tenantId, req);
        launchConfigService.requirePrefixCommandAdmin(tenantId, userId, launchConfig.prefixCommand);

        return persistCreation(agentId, req, tenantId, userId, launchConfig);
    }

    /** Only runtime binding orchestration calls this; legacy REST/MCP create stays local-only. */
    @Transactional
    public IssuedExecutorVO createManaged(long agentId, CreateExecutorRequest req, long tenantId, long userId) {
        return createManaged(agentId, req, tenantId, userId, null, null);
    }

    /** Same as {@link #createManaged(long, CreateExecutorRequest, long, long)}, recording the non-secret QCA
     * region and custom endpoint host for display. */
    @Transactional
    public IssuedExecutorVO createManaged(long agentId, CreateExecutorRequest req, long tenantId, long userId,
            String qcaRegion, String qcaEndpointHost) {
        ExecutorLaunchConfigService.LaunchConfig config = ExecutorLaunchConfigService.resolveManagedQca(req);
        config.qcaRegion = qcaRegion;
        config.qcaEndpointHost = qcaEndpointHost;
        return persistCreation(agentId, req, tenantId, userId, config);
    }

    private IssuedExecutorVO persistCreation(long agentId, CreateExecutorRequest req, long tenantId,
            long userId, ExecutorLaunchConfigService.LaunchConfig launchConfig) {
        ExecutorDO e = new ExecutorDO();
        e.setTenantId(tenantId);
        e.setAgentId(agentId);
        e.setName(req.getName().trim());
        e.setStatus("OFFLINE");
        e.setClientKind(req.getClientKind());
        e.setCreatorId(userId);
        e.setLaunchConfig(launchConfigService.toJson(launchConfig));
        executorDao.insert(e);

        long id = e.getId();
        TokenService.IssuedToken token = tokenService.issue(id);
        executorDao.updateTokenRef(id, token.getTokenRef());
        log.info("executor registered id={} agentId={}", id, agentId);

        IssuedExecutorVO vo = new IssuedExecutorVO();
        vo.setId(id);
        vo.setAgentId(agentId);
        vo.setName(e.getName());
        vo.setToken(token.getPlaintext());
        vo.setClientKind(e.getClientKind());
        vo.setMemoryMode(launchConfig.memoryMode);
        vo.setMaxConcurrentDispatches(launchConfig.maxConcurrentDispatches);
        vo.setModel(launchConfig.model);
        vo.setReasoningEffort(launchConfig.reasoningEffort);
        vo.setContextWindow(launchConfig.contextWindow);
        // The insert leaves config_version to its database default, so the first update carries version=1.
        vo.setConfigVersion(1);
        return vo;
    }

    public String getToken(long id, long tenantId) {
        ExecutorDO e = executorDao.findById(id);
        if (e == null || e.getTenantId() == null || e.getTenantId() != tenantId) {
            throw new BizException(ErrorCode.EXECUTOR_NOT_FOUND);
        }
        if (e.getManagementMode() != null && !"legacy".equals(e.getManagementMode()))
            throw BizException.keyed(
                    ErrorCode.PARAM_INVALID,
                    "runtime.control.use_instance",
                    null,
                    "managed binding credentials require instance authorization");
        String plaintext = tokenService.resolve(e.getTokenRef());
        if (plaintext == null || plaintext.isBlank()) {
            throw new BizException(ErrorCode.EXECUTOR_TOKEN_NOT_RETRIEVABLE);
        }
        return plaintext;
    }

    public void recordLastConnectInfo(long executorId, long tenantId, String ip, String hostname) {
        String cleanIp = ip == null || ip.isBlank() ? null : ip.trim();
        // 每次成功接入都以本次值整体覆盖（含 null）：不早退——两个字段都缺失时也必须清掉
        // 上一次连接留下的机器标识，否则列表会把旧 hostname 拼到新连接的机器上。
        executorDao.updateLastConnectInfo(executorId, tenantId, cleanIp, sanitizeHostname(hostname), null);
    }

    private static final int MAX_HOSTNAME_LENGTH = 128;

    /** 主机名是客户端自报值：去空白与控制字符（防日志伪造），截断到列宽，空结果按未上报处理。 */
    public static String sanitizeHostname(String hostname) {
        if (hostname == null) {
            return null;
        }
        String cleaned = hostname.strip().replaceAll("\\p{Cntrl}", "");
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > MAX_HOSTNAME_LENGTH ? cleaned.substring(0, MAX_HOSTNAME_LENGTH) : cleaned;
    }

    public void persistHeartbeatIfNeeded(long executorId, long tenantId) {
        Instant now = Instant.now();
        Instant last = heartbeatPersistedAt.get(executorId);
        if (last != null && now.getEpochSecond() - last.getEpochSecond() < HEARTBEAT_THROTTLE_SECONDS) {
            return;
        }
        try {
            executorDao.updateLastHeartbeat(executorId, tenantId);
            heartbeatPersistedAt.put(executorId, now);
        } catch (Exception e) {
            log.warn("failed to persist executor heartbeat executorId={} tenantId={}",
                    executorId, tenantId, e);
        }
    }

    public ExecutorVO getDetail(long id, long tenantId) {
        ExecutorDO e = executorDao.findById(id);
        if (e == null || e.getTenantId() == null || e.getTenantId() != tenantId) {
            throw new BizException(ErrorCode.EXECUTOR_NOT_FOUND);
        }
        ExecutorVO vo = toVO(e, presenceManager.presenceState(e.getId()),
                restartService == null ? null : restartService.status(e.getId()));
        applyManagedAvailability(tenantId, List.of(e), List.of(vo));
        fillModelNames(tenantId, List.of(vo));
        fillUpdates(tenantId, List.of(vo));
        return vo;
    }

    public List<ExecutorVO> listByAgent(long agentId, long tenantId) {
        return toVOs(executorDao.listByAgent(tenantId, agentId), tenantId);
    }

    public List<ExecutorVO> listAll(long tenantId, List<Long> squadIds) {
        return toVOs(executorDao.listAll(tenantId, squadIds), tenantId);
    }

    /**
     * Maps a whole page with one presence batch and one restart-state batch. Reading each field per
     * row made the list endpoint cost about twenty Redis round trips per executor, which is what
     * made the executor page slow to open.
     */
    private List<ExecutorVO> toVOs(List<ExecutorDO> executors, long tenantId) {
        List<Long> ids = new ArrayList<>(executors.size());
        for (ExecutorDO e : executors) {
            ids.add(e.getId());
        }
        Map<Long, PresenceManager.ExecutorPresence> presences = presenceManager.presenceStates(ids);
        Map<Long, JSONObject> restarts = restartService == null ? Map.of() : restartService.statuses(ids);
        Map<Long, ManagedExecutorAvailability.Availability> availabilities = managedAvailability == null
                ? Map.of() : managedAvailability.evaluate(tenantId, executors);
        List<ExecutorVO> result = new ArrayList<>(executors.size());
        for (ExecutorDO e : executors) {
            ExecutorVO vo = toVO(e, presences.getOrDefault(e.getId(), PresenceManager.ExecutorPresence.ABSENT),
                    restarts.get(e.getId()));
            applyManagedAvailability(vo, e, availabilities.get(e.getId()));
            result.add(vo);
        }
        fillSquads(tenantId, result);
        fillModelNames(tenantId, result);
        fillUpdates(tenantId, result);
        return result;
    }

    private void applyManagedAvailability(long tenantId, List<ExecutorDO> executors, List<ExecutorVO> result) {
        Map<Long, ManagedExecutorAvailability.Availability> availabilities = managedAvailability == null
                ? Map.of() : managedAvailability.evaluate(tenantId, executors);
        for (int index = 0; index < executors.size(); index++) {
            applyManagedAvailability(result.get(index), executors.get(index),
                    availabilities.get(executors.get(index).getId()));
        }
    }

    private void applyManagedAvailability(ExecutorVO vo, ExecutorDO e,
            ManagedExecutorAvailability.Availability availability) {
        boolean online = "ONLINE".equals(vo.getStatus());
        if (!"managed".equals(e.getManagementMode()) || availability == null) {
            vo.setDispatchable(online);
            return;
        }
        vo.setDispatchable(online && availability.dispatchable());
        vo.setUnavailableReason(availability.unavailableReason());
        vo.setRuntimeManagerOnline(availability.runtimeManagerOnline());
        vo.setRuntimeLifecycleState(availability.runtimeLifecycleState());
        vo.setRuntimeAdmissionState(availability.runtimeAdmissionState());
    }

    /** Resolves catalog display names from the owning workspace's catalog, one read per provider. */
    private void fillModelNames(long tenantId, List<ExecutorVO> result) {
        if (providerModelCatalogService == null) {
            return;
        }
        java.util.Map<String, java.util.Map<String, String>> namesByProvider = new java.util.HashMap<>();
        for (ExecutorVO vo : result) {
            if (vo.getModel() == null || vo.getModel().isBlank()) {
                continue;
            }
            String provider = ProviderModelCatalogService.providerForClientKind(vo.getClientKind());
            // QCA has no local model catalog (read() rejects it); its "auto" label is rendered by the page.
            if (provider == null || "qca".equals(provider) || "qca".equals(vo.getProviderId())) {
                continue;
            }
            String name = namesByProvider.computeIfAbsent(provider, key -> catalogNames(tenantId, key))
                    .get(vo.getModel());
            if (name != null) {
                vo.setModelName(name);
            }
        }
    }

    private java.util.Map<String, String> catalogNames(long tenantId, String provider) {
        try {
            java.util.Map<String, String> names = new java.util.HashMap<>();
            for (var item : providerModelCatalogService.read(tenantId, provider).getModels()) {
                if (item.getId() != null && item.getName() != null) {
                    names.putIfAbsent(item.getId(), item.getName());
                }
            }
            return names;
        } catch (RuntimeException exception) {
            log.debug("model catalog lookup failed provider={}", provider, exception);
            return java.util.Map.of();
        }
    }

    private void fillSquads(long tenantId, List<ExecutorVO> result) {
        if (squadAttributionService != null) {
            squadAttributionService.fillExecutorSquads(tenantId, result);
        }
    }

    @Transactional
    public void delete(long id, long tenantId, long userId) {
        deleteInternal(id, tenantId, userId, null);
    }

    @Transactional
    public void deleteQca(long id, long tenantId, long userId,
            com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy.QcaRetirement retirement) {
        if (retirement == null) throw new BizException(ErrorCode.EXECUTOR_BINDING_PINNED);
        deleteInternal(id, tenantId, userId, retirement);
    }

    private void deleteInternal(long id, long tenantId, long userId,
            com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy.QcaRetirement retirement) {
        ExecutorDO e = executorDao.findById(id);
        if (e == null && retirement == null && runtimeInstances != null)
            e = executorDao.findDeletedManagedById(tenantId, id);
        if (e == null || e.getTenantId() == null || e.getTenantId() != tenantId) {
            throw new BizException(ErrorCode.EXECUTOR_NOT_FOUND);
        }
        com.aliyun.autowonder.runtimeinstance.RuntimeInstanceDO instance = null;
        if ("managed".equals(e.getManagementMode()) && runtimeInstances != null && e.getRuntimeInstanceId() != null) {
            instance = runtimeInstances.lockById(tenantId, e.getRuntimeInstanceId());
            if (instance == null) throw new BizException(ErrorCode.EXECUTOR_NOT_FOUND);
            e = Integer.valueOf(1).equals(e.getIsDeleted())
                    ? executorDao.lockDeletedManagedById(tenantId, id) : executorDao.lockById(tenantId, id);
            if (e == null) throw new BizException(ErrorCode.EXECUTOR_NOT_FOUND);
        }
        boolean cloud = "managed".equals(e.getManagementMode()) && "qca".equals(e.getProviderId());
        if (retirement != null && !cloud) throw new BizException(ErrorCode.EXECUTOR_BINDING_PINNED);
        if (retirement != null) e = providerBindings.lockFinalizedQcaRetirement(retirement, tenantId, id);
        int deleted = executorDao.softDelete(id, tenantId, userId);
        // The deleted row is itself the durable tombstone. Keep a healthy sibling's
        // control fence only when the Manager can consume that tombstone in place.
        // A sibling may have been deleted since findById took its snapshot, before we locked the instance.
        if (instance != null && (deleted == 1 || Integer.valueOf(1).equals(e.getIsDeleted()))
                && (!RuntimeReadinessVerifier.independentRemoval(instance)
                    || executorDao.lockFirstManagedIdByInstance(tenantId, e.getRuntimeInstanceId()) == null)) {
            long revision = instance.getDesiredRevision();
            instance.setDesiredRevision(Math.addExact(revision, 1));
            instance.setAdmissionState("CLOSED");
            if (runtimeInstances.updateState(instance, instance.getManagerEpoch(), revision) != 1)
                throw new IllegalStateException("instance changed during binding deletion");
        }
        if (retirement != null) {
            if (deleted != 1) throw new BizException(ErrorCode.EXECUTOR_BINDING_PINNED);
            providerBindings.discardFinalizedQcaCredentials(retirement);
        }
        long agentId = e.getAgentId();
        Runnable revoke = () -> revokeDeletedExecutor(id, agentId);
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                && org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { revoke.run(); }
                    });
        } else revoke.run();
    }

    private void revokeDeletedExecutor(long id, long agentId) {

        if (redisManager != null) {
            try {
                redisManager.setIfAbsent(ExecutorRegistry.deletedKey(id), "1", ExecutorRegistry.TOMBSTONE_TTL_SECONDS);
            } catch (RuntimeException error) { log.warn("executor deletion tombstone notification failed id={}", id, error); }
        }

        if (presenceManager != null) {
            try { presenceManager.unregister(id, agentId); }
            catch (RuntimeException error) { log.warn("executor deletion presence notification failed id={}", id, error); }
        }

        if (sessionRegistry != null) {
            ExecutorSession es = sessionRegistry.findByExecutorId(id);
            if (es != null && es.getSession() != null) {
                try {
                    es.closeDeleted();
                    log.info("closed local WS session for deleted executor {}", id);
                } catch (Exception closeEx) {
                    log.warn("failed to close local session for deleted executor {}", id, closeEx);
                }
            }
        }

        if (redisManager != null) {
            try {
                redisManager.publish(BROADCAST_CHANNEL, "{\"type\":\"SESSION_CLOSE\",\"executorId\":" + id + "}");
            } catch (RuntimeException error) { log.warn("executor deletion close notification failed id={}", id, error); }
        }

        log.info("executor deleted id={} agentId={}", id, agentId);
    }

    private ExecutorVO toVO(ExecutorDO e, PresenceManager.ExecutorPresence presence, JSONObject restart) {
        ExecutorVO vo = new ExecutorVO();
        vo.setManagementMode(e.getManagementMode());
        vo.setRuntimeInstanceId(e.getRuntimeInstanceId()==null?null:e.getRuntimeInstanceId().toString());
        vo.setProviderId(e.getProviderId()); vo.setDesiredState(e.getDesiredState());
        vo.setObservedConfigVersion(e.getObservedConfigVersion()); vo.setWorkerGeneration(e.getWorkerGeneration());
        vo.setId(e.getId());
        vo.setAgentId(e.getAgentId());
        vo.setAgentName(e.getAgentName());
        vo.setName(e.getName());
        vo.setStatus(presence.online() ? "ONLINE" : "OFFLINE");
        vo.setClientKind(e.getClientKind());
        vo.setLastConnectIp(e.getLastConnectIp());
        vo.setLastConnectHostname(e.getLastConnectHostname());
        vo.setLastHeartbeat(e.getLastHeartbeat());
        vo.setVersion(presence.version());
        if ("QODER_CLOUD_AGENT".equals(e.getClientKind())) {
            ExecutorLaunchConfigService.LaunchConfig cloud = ExecutorLaunchConfigService.parse(e.getLaunchConfig());
            vo.setModel(cloud.model);
            // Bindings created before region selection were international-only.
            vo.setProviderRegion(cloud.qcaRegion == null ? "international" : cloud.qcaRegion);
            vo.setProviderEndpointHost(cloud.qcaEndpointHost);
        } else {
            vo.setModel(presence.model());
        }
        vo.setGmtCreate(e.getGmtCreate());
        vo.setLastStartedAt(e.getLastStartedAt());
        Set<String> features = presence.protocolFeatures();
        vo.setRestartSupported(features.contains("EXECUTOR_RESTART_V1"));
        vo.setUpdateRestartSupported(features.contains("EXECUTOR_UPDATE_RESTART_V1"));
        vo.setRestartPolicySupported(features.contains("EXECUTOR_RESTART_POLICY_V1"));
        vo.setLaunchCommandSupported(features.contains("EXECUTOR_LAUNCH_COMMAND_V1"));
        if (concurrencyPolicy != null) {
            vo.setMaxConcurrentDispatchesCeiling(concurrencyPolicy.ceiling(e, presence));
        }
        vo.setRestart(restart);
        boolean managed = "managed".equals(e.getManagementMode());
        if (managed) {
            boolean supported=restartService!=null && restartService.managedAvailable(e);
            vo.setRestartUnavailableReason(supported?null:"MANAGED_WORKER_SOURCE_UNOBSERVED");
            vo.setRestartSupported(supported); vo.setUpdateRestartSupported(supported);
            vo.setRestartPolicySupported(supported); vo.setLaunchCommandSupported(supported);
        }
        if (updateService != null) {
            String target = managed
                    ? updateService.managedTargetVersion() : updateService.targetVersion();
            vo.setTargetVersion(target);
            // A Managed worker delegates package updates to its instance, including while offline.
            vo.setUpgradeSupported(managed
                    ? e.getRuntimeInstanceId() != null && target != null && !target.isBlank()
                            && restartService != null && restartService.managedAvailable()
                    : updateService.supportsUpgrade(features));
            // One comparison feeds both flags: an empty result means the versions could not be read, which
            // is not 无需升级 — updateOne only rejects when the comparison succeeded and came out >= 0.
            OptionalInt comparison = RuntimeVersion.compare(vo.getVersion(), target);
            vo.setVersionComparable(comparison.isPresent());
            vo.setUpgradeAvailable(comparison.isPresent() && comparison.getAsInt() < 0);
        }
        return vo;
    }

    private void fillUpdates(long tenantId, List<ExecutorVO> result) {
        if (updateService == null || result.isEmpty()) {
            return;
        }
        List<Long> ids = new ArrayList<>(result.size());
        for (ExecutorVO vo : result) {
            ids.add(vo.getId());
        }
        Map<Long, ExecutorUpdateVO> updates = updateService.latestByExecutors(tenantId, ids);
        for (ExecutorVO vo : result) {
            vo.setUpdate(updates.get(vo.getId()));
        }
    }
}
