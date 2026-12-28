package com.aliyun.autowonder.dispatch;

import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.json.JSONObject;
import com.aliyun.autowonder.audit.AuditLogRecord;
import com.aliyun.autowonder.audit.AuditLogService;
import com.aliyun.autowonder.artifact.ArtifactOwnerRef;
import com.aliyun.autowonder.agent.AgentDO;
import com.aliyun.autowonder.agent.AgentDao;
import com.aliyun.autowonder.agent.AgentVersionDO;
import com.aliyun.autowonder.agent.AgentVersionDao;
import com.aliyun.autowonder.agent.AgentEnvironmentVariableRefDao;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.debuglog.DebugLogService;
import com.aliyun.autowonder.evolution.EvolutionTelemetryEvidenceLiteService;
import com.aliyun.autowonder.evolution.EvolutionTrialAssignmentLiteService;
import com.aliyun.autowonder.executor.ExecutorRegistry;
import com.aliyun.autowonder.environment.EnvironmentSnapshotResolutionException;
import com.aliyun.autowonder.util.MojibakeDetector;
import com.aliyun.autowonder.redis.RedisManager;
import com.aliyun.autowonder.configuration.ThreadPoolManager;
import com.aliyun.autowonder.storage.ObjectStorageException;
import com.aliyun.autowonder.taskpackage.PackageContext;
import com.aliyun.autowonder.taskpackage.TaskPackageResult;
import com.aliyun.autowonder.taskpackage.TaskPackager;
import com.aliyun.autowonder.workitem.WorkitemDO;
import com.aliyun.autowonder.workitem.WorkitemDao;
import com.aliyun.autowonder.workitem.AssignmentActor;
import com.aliyun.autowonder.workitem.WorkitemControlEventWriter.ExecutionControlEvent;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskRunService;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskRunOrchestrator;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskNotificationService;
import org.springframework.context.annotation.Lazy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class DispatchService {

    private static final int MAX_ERROR_CHARS = 512;
    private static final int MAX_PROGRESS_TEXT_CHARS = 1024;
    private static final int MAX_SESSION_CANDIDATES = 20;

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);

    private static final long SYSTEM_USER_ID = 0L;
    private static final long LOCK_TTL_MS = 30_000L;
    private static final long CAPACITY_LOCK_TTL_MS = 10_000L;
    private static final Set<String> PERMANENT_PACKAGE_INPUT_MESSAGE_KEYS = Set.of(
            TaskPackager.MESSAGE_KEY_NO_CHECKOUT, TaskPackager.MESSAGE_KEY_QA_UNPUSHED);

    private final DispatchDao dispatchDao;
    private final DispatchRuntimeEventDao runtimeEventDao;
    private final WorkitemDao workitemDao;
    private final AgentDao agentDao;
    private final AgentVersionDao agentVersionDao;
    private final ExecutorSelector executorSelector;
    private final PackageContextAssembler assembler;
    private final TaskPackager taskPackager;
    private final DispatchTransport transport;
    private final SdlcDriver sdlcDriver;
    private final RedisManager redisManager;
    private final DispatchCheckpointService checkpointService;
    private final AuditLogService auditLogService;
    private final ExecutorRegistry executorRegistry;
    private TransactionTemplate tx;
    private com.aliyun.autowonder.websocket.ManagedAdmissionCoordinator managedAdmissionCoordinator;
    @Autowired public void setManagedAdmissionCoordinator(com.aliyun.autowonder.websocket.ManagedAdmissionCoordinator value) { managedAdmissionCoordinator=value; }
    private DispatchProgressEventBatcher progressEventBatcher;
    private final EvolutionTelemetryEvidenceLiteService telemetryEvidenceService;
	private final EvolutionTrialAssignmentLiteService trialAssignmentService;
    private AgentEnvironmentVariableRefDao environmentVariableRefDao;
    private ScheduledTaskRunService scheduledTaskRunService;
    private ScheduledTaskRunOrchestrator scheduledTaskRunOrchestrator;
    private ScheduledTaskNotificationService scheduledTaskNotificationService;
    private DebugLogService debugLogService;
    private DispatchLiveActivityPublisher liveActivityPublisher;
    @org.springframework.context.annotation.Lazy
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.context.ApplicationEventPublisher eventPublisher;
    private DispatchRecoveryService recoveryService;
    @Autowired
    public void setRecoveryService(DispatchRecoveryService service) { this.recoveryService = service; }
    private ExecutionAvailabilityService availabilityService;
    private DispatchAdmissionService admissionService;
    private com.aliyun.autowonder.approval.ApprovalAdmissionGuard executionApprovalGuard;

    @Autowired(required = false)
    public void setExecutionApprovalGuard(com.aliyun.autowonder.approval.ApprovalAdmissionGuard value) {
        executionApprovalGuard = value;
    }
    @Autowired(required = false)
    private DispatchWorkflowSnapshotStore workflowSnapshots;

    @Autowired(required = false)
    public void setExecutionAvailabilityService(ExecutionAvailabilityService service) {
        this.availabilityService = service;
    }

    @Autowired(required = false)
    public void setDispatchAdmissionService(DispatchAdmissionService service) {
        this.admissionService = service;
    }

    private void insertDispatch(DispatchDO d) {
        if (recoveryService != null) recoveryService.insert(d); else dispatchDao.insert(d);
    }


    @Autowired
    public void setScheduledTaskRunService(ScheduledTaskRunService scheduledTaskRunService) {
        this.scheduledTaskRunService = scheduledTaskRunService;
    }
    @Autowired
    public void setScheduledTaskRunOrchestrator(@Lazy ScheduledTaskRunOrchestrator scheduledTaskRunOrchestrator) {
        this.scheduledTaskRunOrchestrator = scheduledTaskRunOrchestrator;
    }
    @Autowired(required = false)
    public void setScheduledTaskNotificationService(ScheduledTaskNotificationService service) { this.scheduledTaskNotificationService = service; }
    @Autowired(required = false)
    public void setDebugLogService(DebugLogService debugLogService) { this.debugLogService = debugLogService; }
    @Autowired(required = false)
    public void setLiveActivityPublisher(DispatchLiveActivityPublisher publisher) { this.liveActivityPublisher = publisher; }
    @Autowired
    public void setEnvironmentVariableRefDao(AgentEnvironmentVariableRefDao dao) {
        this.environmentVariableRefDao = dao;
    }

    /** 派发绑定机器不可用时的等待窗口，到期派发失败，不换机。 */
    @Value("${autowonder.dispatch.binding.timeout-ms:1800000}")
    private long bindingTimeoutMs = 1_800_000L;

    private static final Set<String> EXECUTOR_FAILURE_CATEGORIES = Set.of(
            "agent_error.provider_auth_or_access",
            "agent_error.provider_quota_limit",
            "agent_error.provider_capacity_or_rate_limit",
            "agent_error.provider_server_error",
            "agent_error.provider_network",
            "agent_error.missing_config",
            "agent_error.model_not_found_or_unavailable",
            "agent_error.runtime_version_unsupported",
            "agent_error.runtime_missing_executable",
            "runtime_recovery");

    private static final long MAX_SESSION_RECOVERY_FAILOVERS = 1L;

    /**
     * Provider-class failover budget. Provider outages are retryable, but an
     * unbounded supply of healthy executors must not turn a deterministic
     * failure (dead session, exhausted quota) into an endless requeue loop.
     */
    private static final long MAX_PROVIDER_FAILOVERS = 3L;

    /** Structured relocation error emitted when an existing provider transcript cannot be read. */
    private static final String QODER_SESSION_RELOCATION_SIGNATURE = "qoder session relocation incomplete";

    /** Structured Qoder error when session/fork no longer finds the source conversation. */
    private static final String QODER_SESSION_INVALID_SIGNATURE = "no conversation to branch";

    /** 执行器准备阶段失败的预留类别；老 runtime 不上报，error 文本特征兜底。 */
    private static final String PREPARE_FAILURE_CATEGORY = "executor.prepare_repo_failed";
    private static final List<String> PREPARE_FAILURE_MARKERS = List.of("prepare repos", "materialize repo");
    /** 重试不会成功的永久性准备失败，直接按普通失败处理。 */
    private static final List<String> PERMANENT_PREPARE_ERRORS = List.of(
            "repository not found", "does not appear to be a git repository",
            "authentication failed", "permission denied", "not authorized",
            "couldn't find remote ref", "remote branch not found", "could not read username");

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTransactionManager(org.springframework.transaction.PlatformTransactionManager transactionManager) {
        this.tx = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    }

    @Autowired(required = false)
    public void setProgressEventBatcher(DispatchProgressEventBatcher progressEventBatcher) {
        this.progressEventBatcher = progressEventBatcher;
    }

    @Autowired
    public DispatchService(DispatchDao dispatchDao, DispatchRuntimeEventDao runtimeEventDao,
            WorkitemDao workitemDao, AgentDao agentDao,
            AgentVersionDao agentVersionDao, ExecutorSelector executorSelector,
            PackageContextAssembler assembler, TaskPackager taskPackager,
            DispatchTransport transport, SdlcDriver sdlcDriver, RedisManager redisManager,
            DispatchCheckpointService checkpointService, AuditLogService auditLogService,
            ExecutorRegistry executorRegistry,
			EvolutionTelemetryEvidenceLiteService telemetryEvidenceService,
			EvolutionTrialAssignmentLiteService trialAssignmentService) {
        this.dispatchDao = dispatchDao;
        this.runtimeEventDao = runtimeEventDao;
        this.workitemDao = workitemDao;
        this.agentDao = agentDao;
        this.agentVersionDao = agentVersionDao;
        this.executorSelector = executorSelector;
        this.assembler = assembler;
        this.taskPackager = taskPackager;
        this.transport = transport;
        this.sdlcDriver = sdlcDriver;
        this.redisManager = redisManager;
        this.checkpointService = checkpointService;
        this.auditLogService = auditLogService;
        this.executorRegistry = executorRegistry;
        this.telemetryEvidenceService = telemetryEvidenceService;
		this.trialAssignmentService = trialAssignmentService;
    }

    public DispatchService(DispatchDao dispatchDao, DispatchRuntimeEventDao runtimeEventDao,
            WorkitemDao workitemDao, AgentDao agentDao,
            AgentVersionDao agentVersionDao, ExecutorSelector executorSelector,
            PackageContextAssembler assembler, TaskPackager taskPackager,
            DispatchTransport transport, SdlcDriver sdlcDriver, RedisManager redisManager,
            DispatchCheckpointService checkpointService, AuditLogService auditLogService,
            ExecutorRegistry executorRegistry) {
        this(dispatchDao, runtimeEventDao, workitemDao, agentDao, agentVersionDao,
                executorSelector, assembler, taskPackager, transport, sdlcDriver,
				redisManager, checkpointService, auditLogService, executorRegistry, null, null);
    }

    DispatchService(DispatchDao dispatchDao, DispatchRuntimeEventDao runtimeEventDao,
            WorkitemDao workitemDao, AgentDao agentDao,
            AgentVersionDao agentVersionDao, ExecutorSelector executorSelector,
            PackageContextAssembler assembler, TaskPackager taskPackager,
            DispatchTransport transport, SdlcDriver sdlcDriver, RedisManager redisManager,
            DispatchCheckpointService checkpointService, AuditLogService auditLogService) {
        this(dispatchDao, runtimeEventDao, workitemDao, agentDao, agentVersionDao,
                executorSelector, assembler, taskPackager, transport, sdlcDriver,
				redisManager, checkpointService, auditLogService, null, null, null);
    }

    DispatchService(DispatchDao dispatchDao, DispatchRuntimeEventDao runtimeEventDao,
            WorkitemDao workitemDao, AgentDao agentDao,
            AgentVersionDao agentVersionDao, ExecutorSelector executorSelector,
            PackageContextAssembler assembler, TaskPackager taskPackager,
            DispatchTransport transport, SdlcDriver sdlcDriver, RedisManager redisManager,
            DispatchCheckpointService checkpointService) {
        this(dispatchDao, runtimeEventDao, workitemDao, agentDao, agentVersionDao,
                executorSelector, assembler, taskPackager, transport, sdlcDriver,
				redisManager, checkpointService, null, null, null, null);
    }

    public boolean hasDurableCheckpoint(long workspaceId, long dispatchId,
            long checkpointSeq, String checkpointSha256) {
        return checkpointService != null && checkpointService.matchesDurableReceipt(
                workspaceId, dispatchId, checkpointSeq, checkpointSha256);
    }

    public boolean hasResumableSession(long workspaceId, long dispatchId) {
        return checkpointService != null && checkpointService.hasResumableSession(workspaceId, dispatchId);
    }

    DispatchService(DispatchDao dispatchDao, DispatchRuntimeEventDao runtimeEventDao,
            WorkitemDao workitemDao, AgentDao agentDao,
            AgentVersionDao agentVersionDao, ExecutorSelector executorSelector,
            PackageContextAssembler assembler, TaskPackager taskPackager,
            DispatchTransport transport, SdlcDriver sdlcDriver, RedisManager redisManager) {
        this(dispatchDao, runtimeEventDao, workitemDao, agentDao, agentVersionDao,
                executorSelector, assembler, taskPackager, transport, sdlcDriver,
				redisManager, null, null, null, null, null);
    }

    /** Idempotent on (workitemId, sdlcStepId, attempt). Returns existing or a new PENDING row. */
    public DispatchDO enqueue(long workspaceId, long workitemId, long sdlcStepId, long agentId,
            int attempt, long userId) {
        return enqueueSubject(workspaceId, ExecutionSourceType.WORKITEM, workitemId,
                sdlcStepId, agentId, attempt, userId);
    }

    /** Idempotent on the complete execution subject, step (or root), and attempt. */
    public DispatchDO enqueueSubject(long workspaceId, ExecutionSourceType sourceType,
            long sourceId, Long sdlcStepId, long agentId, int attempt, long creatorId) {
        Objects.requireNonNull(sourceType, "sourceType");
        if (sourceType == ExecutionSourceType.SCHEDULED_TASK) {
            throw new IllegalArgumentException("scheduled task definitions are not executable subjects");
        }
        if (sourceType == ExecutionSourceType.WORKITEM && sdlcStepId == null) {
            throw new IllegalArgumentException("workitem dispatch requires an SDLC step");
        }
        String idem = idempotencyKey(sourceType, sourceId, sdlcStepId, attempt);
        DispatchDO existing = dispatchDao.findByIdempotencyKey(workspaceId, idem);
        String alternateWorkitemKey = sourceType == ExecutionSourceType.WORKITEM
                ? ExecutionSourceType.WORKITEM.name() + ":" + idem : null;
        if (existing == null && alternateWorkitemKey != null) {
            existing = dispatchDao.findByIdempotencyKey(workspaceId, alternateWorkitemKey);
        }
        if (existing != null) {
            log.info("dispatch enqueue idempotent hit key={}", idem);
            return existing;
        }
        DispatchDO d = new DispatchDO();
        d.setTenantId(workspaceId);
        d.setSourceType(sourceType.name());
        d.setWorkitemId(sourceId);
        d.setSdlcStepId(sdlcStepId);
        d.setAgentId(agentId);
        d.setStatus(DispatchStatus.PENDING);
        d.setAttempt(attempt);
        d.setIdempotencyKey(idem);
        d.setCreatorId(creatorId);
        d.setModifierId(creatorId);
        d.setVersion(0);
        try {
            insertDispatch(d);
            log.info("dispatch enqueued dispatchId={} workitemId={} stepId={} agentId={} attempt={}",
                    d.getId(), sourceId, sdlcStepId, agentId, attempt);
            return d;
        } catch (DuplicateKeyException race) {
            DispatchDO winner = dispatchDao.findByIdempotencyKey(workspaceId, idem);
            if (winner == null && alternateWorkitemKey != null) {
                winner = dispatchDao.findByIdempotencyKey(workspaceId, alternateWorkitemKey);
            }
            if (winner == null) {
                throw race;
            }
            return winner;
        }
    }

    /**
     * Persists the immutable version selected by a Scheduled Run snapshot before the row can be driven.
     * A scheduled dispatch is never allowed to silently fall back to an Agent's current online version.
     */
    public void pinScheduledAgentVersion(long dispatchId, long workspaceId, long agentVersionId) {
        DispatchDO dispatch = dispatchDao.findById(dispatchId);
        if (dispatch == null || !Objects.equals(dispatch.getTenantId(), workspaceId)
                || dispatch.executionSourceType() != ExecutionSourceType.SCHEDULED_TASK_RUN
                || dispatch.getAgentId() == null || agentVersionId <= 0) {
            throw BizException.keyed(ErrorCode.SCHEDULED_TASK_INVALID_STATE, "dispatch.pin.invalid", new Object[0],
                    "scheduled dispatch cannot be pinned to its frozen agent version");
        }
        // A recovery can encounter an already-delivered row after a process crash.
        // That is safe only when its immutable pin is exactly the requested one;
        // accepting a different existing pin would silently execute the wrong Run ledger.
        if (Objects.equals(dispatch.getAgentVersionId(), agentVersionId)) {
            return;
        }
        if (dispatch.getAgentVersionId() != null) {
            throw pinLost(dispatchId);
        }
        int rows = dispatchDao.pinScheduledAgentVersion(dispatchId, workspaceId, dispatch.getAgentId(),
                agentVersionId, SYSTEM_USER_ID);
        if (rows == 1) {
            dispatch.setAgentVersionId(agentVersionId);
            return;
        }
        // The NULL-only PENDING update deliberately loses races with delivery and
        // other schedulers. Re-read to separate an equal winner from a true loss.
        DispatchDO current = dispatchDao.findById(dispatchId);
        if (current != null && Objects.equals(current.getTenantId(), workspaceId)
                && current.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN
                && Objects.equals(current.getAgentVersionId(), agentVersionId)) {
            return;
        }
        throw pinLost(dispatchId);
    }

    private static BizException pinLost(long dispatchId) {
        return BizException.keyed(ErrorCode.SCHEDULED_TASK_INVALID_STATE, "dispatch.pin.lost", new Object[]{dispatchId},
                "scheduled dispatch version pin was lost: dispatchId=" + dispatchId);
    }

    /** Starts an assignment with a fresh attempt while remaining idempotent for the assignment write. */
    public DispatchDO enqueueAssignment(long workspaceId, long workitemId, long sdlcStepId, long agentId,
            int assignmentVersion, long userId) {
        return enqueueAssignment(workspaceId, workitemId, sdlcStepId, agentId, assignmentVersion, userId,
                userId == SYSTEM_USER_ID ? AssignmentActor.systemFallback() : AssignmentActor.human(userId, null));
    }

    public DispatchDO enqueueAssignment(long workspaceId, long workitemId, long sdlcStepId, long agentId,
            int assignmentVersion, long userId, AssignmentActor actor) {
        String idem = "assignment:" + workitemId + ":" + sdlcStepId + ":" + agentId
                + ":" + assignmentVersion;
        return enqueueAssignmentWithKey(workspaceId, workitemId, sdlcStepId, agentId, idem, userId, actor);
    }

    /**
     * New formal round of a delivery restart, idempotent on the restart-round key: one
     * round per user-initiated restart, duplicated retries of the same submission map to
     * the same row, the next explicit reassignment allocates the next round.
     */
    public DispatchDO enqueueRestartAssignment(long workspaceId, long workitemId, long sdlcStepId,
            long agentId, String restartKey, long userId) {
        return enqueueAssignmentWithKey(workspaceId, workitemId, sdlcStepId, agentId, restartKey, userId, null);
    }

    public DispatchDO findByIdempotencyKey(long workspaceId, String idempotencyKey) {
        return dispatchDao.findByIdempotencyKey(workspaceId, idempotencyKey);
    }

    public List<DispatchDO> listByWorkitem(long workspaceId, long workitemId) {
        return dispatchDao.listByWorkitem(workspaceId, workitemId);
    }

    private DispatchDO enqueueAssignmentWithKey(long workspaceId, long workitemId, long sdlcStepId,
            long agentId, String idem, long userId, AssignmentActor actor) {
        DispatchDO existing = dispatchDao.findByIdempotencyKey(workspaceId, idem);
        if (existing != null) {
            log.info("assignment enqueue idempotent hit key={}", idem);
            return existing;
        }
        if (executionApprovalGuard != null) executionApprovalGuard.requireExecutionStart(workspaceId, workitemId);
        Integer maxAttempt = dispatchDao.findMaxAttempt(workspaceId, workitemId, sdlcStepId);
        int attempt = (maxAttempt == null ? 0 : maxAttempt) + 1;
        DispatchDO d = new DispatchDO();
        d.setTenantId(workspaceId);
        d.setSourceType(ExecutionSourceType.WORKITEM.name());
        d.setWorkitemId(workitemId);
        d.setSdlcStepId(sdlcStepId);
        d.setAgentId(agentId);
        d.setStatus(DispatchStatus.PENDING);
        d.setAttempt(attempt);
        d.setIdempotencyKey(idem);
        DispatchDO previousFormal = latestFormalDispatch(workspaceId, workitemId);
        if (previousFormal != null) {
            d.setDeliverySourceDispatchId(effectiveDeliverySource(previousFormal));
        }
        d.setCreatorId(userId);
        d.setModifierId(userId);
        d.setVersion(0);
        try {
            if (actor != null && recoveryService != null) {
                recoveryService.insert(d, new ExecutionControlEvent()
                        .setAction("START").setPhase("CONFIRMED").setOrigin("ASSIGNMENT")
                        .setAgentId(agentId).setActorType(actor.type()).setActorRef(actor.ref())
                        .setRequestedById(actor.isHuman() ? actor.ref() : null)
                        .setRequestedByName("SYSTEM".equals(actor.type()) ? null : actor.displayName()));
            } else {
                insertDispatch(d);
            }
            log.info("assignment dispatch enqueued dispatchId={} workitemId={} stepId={} agentId={} attempt={}",
                    d.getId(), workitemId, sdlcStepId, agentId, attempt);
            return d;
        } catch (DuplicateKeyException race) {
            DispatchDO winner = dispatchDao.findByIdempotencyKey(workspaceId, idem);
            if (winner == null) {
                throw race;
            }
            return winner;
        }
    }

    /** Idempotent on the source dispatch and allocates a fresh attempt for a worker handoff. */
    public DispatchDO enqueueHandoff(long workspaceId, long workitemId, long sdlcStepId, long agentId,
            long sourceDispatchId, long userId) {
        return enqueueWorkerContinuation(workspaceId, workitemId, sdlcStepId, agentId, sourceDispatchId,
                userId, handoffIdempotencyKey(sourceDispatchId));
    }

    public DispatchDO enqueueWorkerContinuation(long workspaceId, long workitemId, long sdlcStepId, long agentId,
            long sourceDispatchId, long userId, String idem) {
        requireWorkitemDispatch(workspaceId, workitemId, sourceDispatchId);
        DispatchDO existing = dispatchDao.findByIdempotencyKey(workspaceId, idem);
        if (existing != null) {
            log.info("handoff enqueue idempotent hit key={}", idem);
            return existing;
        }
        Integer maxAttempt = dispatchDao.findMaxAttempt(workspaceId, workitemId, sdlcStepId);
        int attempt = (maxAttempt == null ? 0 : maxAttempt) + 1;
        DispatchDO d = new DispatchDO();
        d.setTenantId(workspaceId);
        d.setSourceType(ExecutionSourceType.WORKITEM.name());
        d.setWorkitemId(workitemId);
        d.setSdlcStepId(sdlcStepId);
        d.setAgentId(agentId);
        d.setStatus(DispatchStatus.PENDING);
        d.setAttempt(attempt);
        d.setIdempotencyKey(idem);
        d.setDeliverySourceDispatchId(sourceDispatchId);
        DispatchDO priorWorkerDispatch = latestResumableWorkerDispatch(workspaceId, workitemId, agentId);
        if (priorWorkerDispatch != null) {
            d.setResumeFromDispatchId(priorWorkerDispatch.getId());
            d.setResumeMode("RETURNING_WORKER");
        }
        d.setCreatorId(userId);
        d.setModifierId(userId);
        d.setVersion(0);
        try {
            insertDispatch(d);
            log.info("handoff dispatch enqueued dispatchId={} sourceDispatchId={} attempt={}",
                    d.getId(), sourceDispatchId, attempt);
            return d;
        } catch (DuplicateKeyException race) {
            DispatchDO winner = dispatchDao.findByIdempotencyKey(workspaceId, idem);
            if (winner == null) {
                throw race;
            }
            return winner;
        }
    }

    private DispatchDO latestResumableWorkerDispatch(long workspaceId, long workitemId, long agentId) {
        if (checkpointService == null) {
            return null;
        }
        List<DispatchDO> candidates = dispatchDao.listLatestByWorkitemAndAgent(
                workspaceId, workitemId, agentId, MAX_SESSION_CANDIDATES);
        if (candidates == null) {
            return null;
        }
        for (DispatchDO candidate : candidates) {
            if (candidate != null && candidate.getId() != null
                    && checkpointService.hasResumableSession(workspaceId, candidate.getId())) {
                return candidate;
            }
        }
        return null;
    }

    public DispatchDO findHandoffBySource(long workspaceId, long sourceDispatchId) {
        return dispatchDao.findByIdempotencyKey(workspaceId, handoffIdempotencyKey(sourceDispatchId));
    }

    /** Durable source-keyed handoff for a Scheduled Run. */
    public DispatchDO enqueueScheduledHandoff(long workspaceId, long runId, Long stepId, long agentId,
            long sourceDispatchId, int attempt, long userId) {
        String idem = handoffIdempotencyKey(sourceDispatchId);
        DispatchDO existing = dispatchDao.findByIdempotencyKey(workspaceId, idem);
        if (existing != null) return existing;
        DispatchDO d = new DispatchDO();
        d.setTenantId(workspaceId); d.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        d.setWorkitemId(runId); d.setSdlcStepId(stepId); d.setAgentId(agentId); d.setStatus(DispatchStatus.PENDING);
        d.setAttempt(attempt); d.setIdempotencyKey(idem); d.setDeliverySourceDispatchId(sourceDispatchId);
        d.setCreatorId(userId); d.setModifierId(userId); d.setVersion(0);
        try { insertDispatch(d); return d; }
        catch (DuplicateKeyException race) { DispatchDO winner = dispatchDao.findByIdempotencyKey(workspaceId, idem); if (winner == null) throw race; return winner; }
    }

    /**
     * Builds a new immutable scheduled-run Dispatch from a previous Run's
     * checkpoint lineage. CONTINUOUS preserves native-session affinity; the
     * degraded form deliberately carries checkpoints only.
     */
    public DispatchDO enqueueScheduledResume(long workspaceId, long runId, Long stepId, long agentId,
            int attempt, long sourceDispatchId, boolean degraded, long userId) {
        // A degraded checkpoint recovery replaces a fenced native-session row;
        // it must never idempotently return that canceled row.
        String idem = "scheduled-resume:" + runId + ":" + sourceDispatchId
                + (degraded ? ":degraded" : ":native");
        DispatchDO existing = dispatchDao.findByIdempotencyKey(workspaceId, idem);
        if (existing != null) return existing;
        DispatchDO d = new DispatchDO();
        d.setTenantId(workspaceId); d.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        d.setWorkitemId(runId); d.setSdlcStepId(stepId); d.setAgentId(agentId);
        d.setStatus(DispatchStatus.PENDING); d.setAttempt(attempt); d.setIdempotencyKey(idem);
        d.setResumeFromDispatchId(sourceDispatchId);
        d.setResumeMode(degraded ? "DEGRADED_CONTINUOUS" : "CONTINUOUS");
        d.setCreatorId(userId); d.setModifierId(userId); d.setVersion(0);
        try { insertDispatch(d); return d; }
        catch (DuplicateKeyException race) {
            DispatchDO winner = dispatchDao.findByIdempotencyKey(workspaceId, idem);
            if (winner == null) throw race;
            return winner;
        }
    }

    public List<DispatchDO> listBySource(long workspaceId, ExecutionSourceType sourceType, long sourceId) {
        return dispatchDao.listBySource(workspaceId, sourceType.name(), sourceId);
    }

    /** Visible recovery seam: compensation records a source-executor timeout before fallback. */
    public void degradeResume(long runId, long sourceDispatchId, String reason, long workspaceId) {
        log.info("scheduled resume degraded runId={} sourceDispatchId={} reason={} workspaceId={}",
                runId, sourceDispatchId, reason, workspaceId);
    }

    /** Fence an undelivered native-session resume before a checkpoint-only fallback is created. */
    public boolean fencePendingContinuousResume(long workspaceId, long runId) {
        List<DispatchDO> rows = dispatchDao.listBySource(workspaceId,
                ExecutionSourceType.SCHEDULED_TASK_RUN.name(), runId);
        if (rows == null) return true;
        for (DispatchDO row : rows) {
            if (row == null || !"CONTINUOUS".equals(row.getResumeMode())) continue;
            if (DispatchStatus.CANCELED.equals(row.getStatus())) continue;
            if (!DispatchStatus.PENDING.equals(row.getStatus())
                    || !transition(row, DispatchStatus.CANCELED, null, null, null, null,
                    "SOURCE_EXECUTOR_TIMEOUT")) {
                // A concurrent delivery may have won the CAS. Re-read it before
                // allowing a replacement; concurrent native and degraded Runs are unsafe.
                DispatchDO current = row.getId() == null ? null : dispatchDao.findById(row.getId());
                if (current == null || !DispatchStatus.CANCELED.equals(current.getStatus())) return false;
            }
        }
        return true;
    }

    /**
     * Returns whether the next automatic handoff would exceed the allowed number of
     * repetitions for the same directed worker edge. A user-triggered COMMENT_REWORK
     * starts a new delivery segment and resets the counter.
     */
    public boolean hasReachedAutomaticHandoffLimit(long workspaceId, long workitemId,
            long sourceDispatchId, long targetAgentId, int maxRepeats) {
        if (maxRepeats <= 0) {
            return true;
        }
        List<DispatchDO> rows = dispatchDao.listByWorkitem(workspaceId, workitemId);
        if (rows == null || rows.isEmpty()) {
            return false;
        }

        Map<Long, DispatchDO> byId = new HashMap<>();
        long resetBoundary = Long.MIN_VALUE;
        for (DispatchDO row : rows) {
            if (row == null || row.getId() == null) {
                continue;
            }
            byId.put(row.getId(), row);
            if (row.getId() <= sourceDispatchId && "COMMENT_REWORK".equals(row.getResumeMode())) {
                resetBoundary = Math.max(resetBoundary, row.getId());
            }
        }
        DispatchDO source = byId.get(sourceDispatchId);
        if (source == null || source.getAgentId() == null) {
            return false;
        }

        int repeats = 0;
        for (DispatchDO row : rows) {
            if (row == null || row.getId() == null
                    || row.getId() <= resetBoundary || row.getId() > sourceDispatchId
                    || row.getAgentId() == null || row.getAgentId() != targetAgentId) {
                continue;
            }
            Long parentId = handoffSourceId(row.getIdempotencyKey());
            DispatchDO parent = parentId == null ? null : byId.get(parentId);
            if (parent != null && Objects.equals(parent.getAgentId(), source.getAgentId())) {
                repeats++;
            }
        }
        return repeats >= maxRepeats;
    }

    private Long handoffSourceId(String idempotencyKey) {
        if (idempotencyKey == null || !idempotencyKey.startsWith("handoff:")) {
            return null;
        }
        try {
            return Long.parseLong(idempotencyKey.substring("handoff:".length()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** Starts one comment turn, either as an isolated active-turn fork or on the worker's canonical session. */
    public DispatchDO enqueueCommentInteraction(long workspaceId, long workitemId, long agentId,
            Long sourceDispatchId, boolean forkSourceSession, Long sdlcStepId,
            long guidanceId, long userId) {
        DispatchDO validatedSource = sourceDispatchId == null ? null
                : requireWorkitemDispatch(workspaceId, workitemId, sourceDispatchId);
        String idem = "guidance:" + guidanceId;
        DispatchDO existing = dispatchDao.findByIdempotencyKey(workspaceId, idem);
        if (existing != null) {
            return existing;
        }
        if (executionApprovalGuard != null) executionApprovalGuard.requireExecutionStart(workspaceId, workitemId);
        Integer maxAttempt = dispatchDao.findMaxAttempt(workspaceId, workitemId, sdlcStepId);
        DispatchDO interaction = new DispatchDO();
        interaction.setTenantId(workspaceId);
        interaction.setSourceType(ExecutionSourceType.WORKITEM.name());
        interaction.setWorkitemId(workitemId);
        interaction.setSdlcStepId(sdlcStepId);
        interaction.setAgentId(agentId);
        interaction.setStatus(DispatchStatus.PENDING);
        interaction.setAttempt((maxAttempt == null ? 0 : maxAttempt) + 1);
        interaction.setIdempotencyKey(idem);
        interaction.setResumeFromDispatchId(sourceDispatchId);
        DispatchDO deliverySource = validatedSource == null
                ? latestFormalDispatch(workspaceId, workitemId)
                : validatedSource;
        if (deliverySource != null) {
            interaction.setDeliverySourceDispatchId(effectiveDeliverySource(deliverySource));
        }
        interaction.setResumeMode(forkSourceSession ? "SIDE_INTERACTION" : "CANONICAL_INTERACTION");
        interaction.setCreatorId(userId);
        interaction.setModifierId(userId);
        interaction.setVersion(0);
        try {
            insertDispatch(interaction);
        } catch (DuplicateKeyException race) {
            DispatchDO winner = dispatchDao.findByIdempotencyKey(workspaceId, idem);
            if (winner == null) {
                throw race;
            }
            return winner;
        }
        return interaction;
    }

    /** Source-safe counterpart for a scheduled Run; Runtime wire remains unchanged. */
    public DispatchDO enqueueScheduledRunCommentInteraction(long workspaceId, long runId, long agentId,
            Long sourceDispatchId, long guidanceId, long userId) {
        String idem = "scheduled-run-guidance:" + guidanceId;
        DispatchDO existing = dispatchDao.findByIdempotencyKey(workspaceId, idem);
        if (existing != null) return existing;
        Integer maxAttempt = dispatchDao.findMaxAttemptBySource(workspaceId,
                ExecutionSourceType.SCHEDULED_TASK_RUN.name(), runId, null);
        DispatchDO interaction = new DispatchDO();
        interaction.setTenantId(workspaceId);
        interaction.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        interaction.setWorkitemId(runId);
        interaction.setAgentId(agentId);
        interaction.setStatus(DispatchStatus.PENDING);
        interaction.setAttempt((maxAttempt == null ? 0 : maxAttempt) + 1);
        interaction.setIdempotencyKey(idem);
        interaction.setResumeFromDispatchId(sourceDispatchId);
        interaction.setResumeMode("CANONICAL_INTERACTION");
        interaction.setCreatorId(userId);
        interaction.setModifierId(userId);
        interaction.setVersion(0);
        try {
            insertDispatch(interaction);
        } catch (DuplicateKeyException race) {
            DispatchDO winner = dispatchDao.findByIdempotencyKey(workspaceId, idem);
            if (winner == null) throw race;
            return winner;
        }
        return interaction;
    }

    /** Queue a comment-triggered rework. It remains fenced until the active main dispatch is durably paused. */
    public DispatchDO enqueueInteractionRework(long workspaceId, long workitemId, long agentId,
            long sdlcStepId, Long resumeFromDispatchId, long sourceInteractionDispatchId,
            Long waitForDispatchId, long userId) {
        DispatchDO resumeSource = resumeFromDispatchId == null ? null
                : requireWorkitemDispatch(workspaceId, workitemId, resumeFromDispatchId);
        requireWorkitemDispatch(workspaceId, workitemId, sourceInteractionDispatchId);
        if (waitForDispatchId != null) {
            requireWorkitemDispatch(workspaceId, workitemId, waitForDispatchId);
        }
        String idem = "interaction-rework:" + sourceInteractionDispatchId;
        DispatchDO existing = dispatchDao.findByIdempotencyKey(workspaceId, idem);
        if (existing != null) {
            return existing;
        }
        Integer maxAttempt = dispatchDao.findMaxAttempt(workspaceId, workitemId, sdlcStepId);
        DispatchDO rework = new DispatchDO();
        rework.setTenantId(workspaceId);
        rework.setSourceType(ExecutionSourceType.WORKITEM.name());
        rework.setWorkitemId(workitemId);
        rework.setSdlcStepId(sdlcStepId);
        rework.setAgentId(agentId);
        // The workflow coordinator first binds the authoritative workitem owner/SDLC/step,
        // then releases this row and starts it after that transaction commits.
        rework.setStatus(DispatchStatus.WAITING_FOR_PAUSE);
        rework.setAttempt((maxAttempt == null ? 0 : maxAttempt) + 1);
        rework.setIdempotencyKey(idem);
        rework.setResumeFromDispatchId(resumeFromDispatchId);
        DispatchDO deliverySource = resumeSource;
        if (deliverySource != null) {
            rework.setDeliverySourceDispatchId(effectiveDeliverySource(deliverySource));
        }
        rework.setResumeMode("COMMENT_REWORK");
        rework.setResultSummary(waitForDispatchId == null ? null : "waitForDispatchId=" + waitForDispatchId);
        rework.setCreatorId(userId);
        rework.setModifierId(userId);
        rework.setVersion(0);
        try {
            insertDispatch(rework);
        } catch (DuplicateKeyException race) {
            DispatchDO winner = dispatchDao.findByIdempotencyKey(workspaceId, idem);
            if (winner == null) {
                throw race;
            }
            return winner;
        }
        return rework;
    }

    private DispatchDO latestFormalDispatch(long workspaceId, long workitemId) {
        List<DispatchDO> rows = dispatchDao.listByWorkitem(workspaceId, workitemId);
        if (rows == null) {
            return null;
        }
        return rows.stream()
                .filter(Objects::nonNull)
                .filter(row -> !isInteractionDispatch(row))
                .filter(row -> row.getId() != null)
                .filter(row -> DispatchStatus.SUCCEEDED.equals(row.getStatus()))
                .max(Comparator.comparingLong(DispatchDO::getId))
                .orElse(null);
    }

    static long effectiveDeliverySource(DispatchDO source) {
        // Interaction turns never become formal delivery lineage. A successful formal
        // dispatch does: its own artifacts supersede the predecessor it inherited.
        if (isInteractionDispatchValue(source) && source.getDeliverySourceDispatchId() != null) {
            return source.getDeliverySourceDispatchId();
        }
        if (DispatchStatus.SUCCEEDED.equals(source.getStatus())) {
            return source.getId();
        }
        // In-flight or failed rows are not authoritative deliveries. Preserve the last
        // accepted predecessor when a caller explicitly points at such a row.
        if (source.getDeliverySourceDispatchId() != null) {
            return source.getDeliverySourceDispatchId();
        }
        return source.getId();
    }

    /** Release one fenced comment rework. External dispatch starts only after its caller commits. */
    public boolean releaseInteractionRework(long workspaceId, long dispatchId) {
        DispatchDO candidate = dispatchDao.findById(dispatchId);
        if (candidate != null && candidate.getTenantId() == workspaceId && workflowSnapshots != null
                && candidate.executionSourceType() == ExecutionSourceType.WORKITEM
                && DispatchStatus.WAITING_FOR_PAUSE.equals(candidate.getStatus())) {
            WorkitemDO workitem = workitemDao.findById(candidate.getWorkitemId());
            if (workitem == null || workitem.getTenantId() != workspaceId) return false;
            Long priorStep = candidate.getSdlcStepId();
            candidate.setSdlcStepId(workitem.getCurrentStepId());
            candidate.setStatus(DispatchStatus.PENDING);
            var snapshot = workflowSnapshots.prepare(candidate);
            if (!Objects.equals(priorStep, candidate.getSdlcStepId())) candidate.setResumeFromDispatchId(null);
            if (dispatchDao.activateInteractionRework(candidate) != 1) return false;
            workflowSnapshots.insert(candidate, snapshot);
            return true;
        }
        return candidate != null && candidate.getTenantId() == workspaceId
                && candidate.executionSourceType() == ExecutionSourceType.WORKITEM
                && DispatchStatus.WAITING_FOR_PAUSE.equals(candidate.getStatus())
                && dispatchDao.updateStatus(candidate.getId(), workspaceId, DispatchStatus.PENDING,
                null, null, null, null, null, candidate.getVersion(), 0L) == 1;
    }

    /** Supersede a fenced rework that lost to a newer user comment or whose pause request failed. */
    public boolean cancelWaitingInteractionRework(long workspaceId, long dispatchId) {
        DispatchDO candidate = dispatchDao.findById(dispatchId);
        return candidate != null && candidate.getTenantId() == workspaceId
                && candidate.executionSourceType() == ExecutionSourceType.WORKITEM
                && DispatchStatus.WAITING_FOR_PAUSE.equals(candidate.getStatus())
                && dispatchDao.updateStatus(candidate.getId(), workspaceId, DispatchStatus.CANCELED,
                null, null, null, null, DispatchFailureReason.COMMENT_REWORK,
                candidate.getVersion(), 0L) == 1;
    }

    /** Fence a lost pause once the executor heartbeat no longer reports this dispatch. */
    public boolean cancelPauseFailedIfExecutorReleased(long workspaceId, long dispatchId) {
        DispatchDO current = dispatchDao.findById(dispatchId);
        if (current == null || current.getTenantId() != workspaceId
                || current.executionSourceType() != ExecutionSourceType.WORKITEM
                || !DispatchStatus.PAUSE_FAILED.equals(current.getStatus())
                || current.getExecutorId() == null
                || executorRegistry.isDispatchOwnedOrUnknown(current.getExecutorId(), dispatchId)) {
            return false;
        }
        String reason = current.getError() != null
                && current.getError().startsWith(DispatchFailureReason.PAUSE_CONFIRMATION_MISSING + ":")
                ? current.getError()
                : DispatchFailureReason.PAUSE_CONFIRMATION_MISSING
                    + ": 执行器权威清单已释放该任务，但平台未收到有效暂停检查点";
        return recoveryService != null
                ? recoveryService.fencePauseFailed(current, reason)
                : transition(current, DispatchStatus.CANCELED, null, null, null, null, reason);
    }

    /** Cancel a not-yet-delivered main dispatch before a comment rework replaces it. */
    public boolean cancelUndeliveredForInteraction(long workspaceId, long dispatchId) {
        for (int retry = 0; retry < 3; retry++) {
            DispatchDO current = dispatchDao.findById(dispatchId);
            if (current == null || current.getTenantId() != workspaceId) {
                return false;
            }
            if (current.executionSourceType() != ExecutionSourceType.WORKITEM) {
                return false;
            }
            if (DispatchStatus.isTerminal(current.getStatus()) || DispatchStatus.PAUSED.equals(current.getStatus())) {
                return true;
            }
            if (!DispatchStatus.PENDING.equals(current.getStatus())
                    && !DispatchStatus.PACKAGING.equals(current.getStatus())) {
                return false;
            }
            if (transition(current, DispatchStatus.CANCELED, null, null, null, null,
                    DispatchFailureReason.COMMENT_REWORK)) {
                return true;
            }
        }
        return false;
    }

    private DispatchRequestService requests;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DispatchModelSelectionService modelSelectionService;
    @Autowired
    private com.aliyun.autowonder.sdlc.SdlcExecutionSnapshotService sdlcExecutionSnapshotService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDispatchRequests(DispatchRequestService requests) { this.requests = requests; }

    // 旧路径（未注入 DispatchRecoveryService）也要写执行异常事实；正常路径由恢复服务统一捕获。
    private com.aliyun.autowonder.workitem.WorkitemExecutionAlertService executionAlerts;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setExecutionAlerts(com.aliyun.autowonder.workitem.WorkitemExecutionAlertService value) {
        executionAlerts = value;
    }
    private com.aliyun.autowonder.workitem.WorkitemExecutionAlertWakeJob executionAlertWake;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setExecutionAlertWake(com.aliyun.autowonder.workitem.WorkitemExecutionAlertWakeJob value) {
        executionAlertWake = value;
    }

    /**
     * Create a new fenced dispatch from a failed/stale one. The old dispatch ID
     * is never reused, so delayed frames from the old executor cannot complete
     * the recovered run.
     */
    public DispatchDO continueDispatch(long workspaceId, long workitemId, long sourceDispatchId,
            long userId) {
        String lockKey = "dispatch:continue:" + workspaceId + ":" + workitemId;
        String lockOwner = UUID.randomUUID().toString();
        if (!redisManager.tryAcquireLock(lockKey, lockOwner, LOCK_TTL_MS)) {
            throw BizException.keyed(ErrorCode.CONFLICT, "dispatch.recovery.busy", new Object[0], "恢复请求正在处理中");
        }
        try {
            ContinueResult result;
            try {
                result = tx == null
                        ? continueDispatchDb(workspaceId, workitemId, sourceDispatchId, userId)
                        : tx.execute(status -> continueDispatchDb(workspaceId, workitemId, sourceDispatchId, userId));
            } catch (ContinueDuplicateKeyException race) {
                DispatchDO winner = dispatchDao.findByIdempotencyKey(workspaceId, "continue:" + race.targetId());
                if (winner == null) throw race.duplicate();
                return winner;
            }
            if (result.created()) runPendingAfterCommit(result.dispatch().getId());
            return result.dispatch();
        } finally {
            redisManager.releaseLock(lockKey, lockOwner);
        }
    }

    private ContinueResult continueDispatchDb(long workspaceId, long workitemId,
            long sourceDispatchId, long userId) {
        // Approval takes the workitem lock before recovery takes execution-control locks;
        // rejection must leave a paused source and all retry rows untouched.
        if (executionApprovalGuard != null) executionApprovalGuard.requireExecutionStart(workspaceId, workitemId);
        // Lock the workitem control row before the first consistent read. Under MySQL
        // REPEATABLE READ a read before this lock would pin an old snapshot across a
        // concurrent close, letting a terminal retry insert into a closed delivery.
        if (recoveryService != null) {
            DispatchDO subject = new DispatchDO();
            subject.setTenantId(workspaceId);
            subject.setWorkitemId(workitemId);
            subject.setSourceType(ExecutionSourceType.WORKITEM.name());
            recoveryService.lockWorkitemControl(subject);
        }
        DispatchDO source = dispatchDao.findById(sourceDispatchId);
        if (source == null || source.getTenantId() != workspaceId
                || source.executionSourceType() != ExecutionSourceType.WORKITEM
                || source.getWorkitemId() != workitemId) {
            throw new BizException(ErrorCode.DISPATCH_NOT_FOUND);
        }
        if (recoveryService != null) recoveryService.requireOpen(source);
        if (workflowSnapshots != null && workflowSnapshots.fenced(source)) throw DispatchWorkflowSnapshotStore.superseded();
        DispatchDO alreadyRetried = dispatchDao.findByIdempotencyKey(workspaceId, "continue:" + sourceDispatchId);
        if (alreadyRetried != null) return new ContinueResult(alreadyRetried, false);
        List<DispatchDO> workitemDispatches = dispatchDao.listByWorkitem(workspaceId, workitemId);
        ContinueResolution resolution = resolveContinueTarget(source, workitemDispatches);
        if (resolution.errorKey() != null) {
            throw BizException.keyed(ErrorCode.CONFLICT, resolution.errorKey(),
                    resolution.errorArgs() == null ? new Object[0] : resolution.errorArgs(),
                    resolution.diagnostic());
        }
        DispatchDO target = resolution.target();
        DispatchWorkflowSnapshotStore.Snapshot frozenTarget = null;
        if (workflowSnapshots != null) {
            if (workflowSnapshots.fenced(target)) throw DispatchWorkflowSnapshotStore.superseded();
            frozenTarget = workflowSnapshots.require(target);
        }
        String idem = "continue:" + target.getId();
        DispatchDO existing = dispatchDao.findByIdempotencyKey(workspaceId, idem);
        if (existing != null) return new ContinueResult(existing, false);
        if (recoveryService != null && !DispatchStatus.isTerminal(target.getStatus()) && !DispatchStatus.PAUSED.equals(target.getStatus())) {
            throw BizException.keyed(ErrorCode.CONFLICT, "dispatch.recovery.end_previous", new Object[0], "请先取消或强制结束旧执行，再重试");
        }
        if (!canContinue(target, System.currentTimeMillis())) {
            throw BizException.keyed(ErrorCode.CONFLICT, "dispatch.recovery.online", new Object[0], "当前执行仍在线或已成功，不能继续");
        }
        if (executionApprovalGuard != null) {
            Long targetSdlcId = frozenTarget == null ? executionSdlcId(target) : frozenTarget.sdlcId();
            executionApprovalGuard.requireExecutionStart(workspaceId, workitemId, target.getAgentId(), targetSdlcId);
            executionApprovalGuard.requireRecoveryStart(workspaceId, workitemId, target.getAgentId(), targetSdlcId,
                    frozenTarget == null || frozenTarget.agentVersionId() == null
                            ? target.getAgentVersionId() : frozenTarget.agentVersionId(),
                    frozenTarget == null ? null : frozenTarget.workflow());
        }
        // Entry rejection happens before the source is cancelled, so a PAUSED source keeps
        // its checkpoint and remains explicitly resumable after the state is restored.
        if (availabilityService != null) {
            availabilityService.requireStartable(workspaceId, target.getAgentId(), executionSdlcId(target));
        }
        String resumeMode = DispatchStatus.PAUSED.equals(target.getStatus()) ? "RESUME" : "RETRY";
        if (!DispatchStatus.isTerminal(target.getStatus())
                && !transition(target, DispatchStatus.CANCELED, null, null, null, null,
                        DispatchFailureReason.MANUAL_CONTINUE)) {
            throw BizException.keyed(ErrorCode.CONFLICT, "dispatch.state_changed", new Object[0], "执行状态已变化，请刷新后重试");
        }
        Integer maxAttempt = dispatchDao.findMaxAttempt(workspaceId, workitemId,
                target.getSdlcStepId());
        DispatchDO recovery = new DispatchDO();
        recovery.setTenantId(workspaceId);
        recovery.setSourceType(ExecutionSourceType.WORKITEM.name());
        recovery.setWorkitemId(workitemId);
        recovery.setSdlcStepId(target.getSdlcStepId());
        recovery.setAgentId(target.getAgentId());
        recovery.setStatus(DispatchStatus.PENDING);
        recovery.setAttempt((maxAttempt == null ? 0 : maxAttempt) + 1);
        recovery.setIdempotencyKey(idem);
        recovery.setResumeFromDispatchId(target.getId());
        recovery.setDeliverySourceDispatchId(recoveryDeliverySource(target));
        recovery.setResumeMode(isInteractionDispatch(target) ? "CANONICAL_INTERACTION" : "RECOVERY");
        recovery.setCreatorId(userId);
        recovery.setModifierId(userId);
        recovery.setVersion(0);
        try {
            insertDispatch(recovery);
        } catch (DuplicateKeyException race) {
            throw new ContinueDuplicateKeyException(target.getId(), race);
        }
        if (recoveryService != null) recoveryService.recordResumeOutcome(target, recovery, userId, resumeMode);
        return new ContinueResult(recovery, true);
    }

    /** Explicit operator recovery from a proven checkpoint ancestor, rather than a failed replacement. */
    public DispatchDO restoreFromDispatch(long workspaceId, long workitemId, long latestId, long sourceId, long userId) {
        return restoreFromDispatchInternal(workspaceId,workitemId,latestId,sourceId,userId,null,null);
    }

    /** Personal ADMIN boundary only: caller explicitly supplies a NEW stopped-source reconstruction. */
    public DispatchDO restoreFromReconstructedCheckpoint(long workspaceId,long workitemId,long latestId,long sourceId,
            long userId,byte[] snapshot,String sha256) {
        if(snapshot==null||snapshot.length>StoppedCheckpointReconstruction.MAX_BYTES) throw reconstructionInvalid(null);
        return restoreFromDispatchInternal(workspaceId,workitemId,latestId,sourceId,userId,snapshot.clone(),sha256);
    }

    private DispatchDO restoreFromDispatchInternal(long workspaceId,long workitemId,long latestId,long sourceId,long userId,
            byte[] snapshot,String snapshotSha) {
        String lockKey = "dispatch:continue:" + workspaceId + ":" + workitemId;
        String owner = UUID.randomUUID().toString();
        if (!redisManager.tryAcquireLock(lockKey, owner, LOCK_TTL_MS))
            throw BizException.keyed(ErrorCode.CONFLICT, "dispatch.recovery.busy", new Object[0], "recovery request in progress");
        try {
            ContinueResult result = tx == null
                    ? restoreFromDispatchDb(workspaceId, workitemId, latestId, sourceId, userId, snapshot, snapshotSha)
                    : tx.execute(status -> restoreFromDispatchDb(workspaceId, workitemId, latestId, sourceId, userId, snapshot, snapshotSha));
            if (result.created()) runPending(result.dispatch().getId());
            return result.dispatch();
        } finally { redisManager.releaseLock(lockKey, owner); }
    }

    private ContinueResult restoreFromDispatchDb(long tenant, long workitem, long latestId, long sourceId, long user, byte[] snapshot, String snapshotSha) {
        if (executionApprovalGuard != null) executionApprovalGuard.requireExecutionStart(tenant, workitem);
        DispatchDO subject = new DispatchDO(); subject.setTenantId(tenant); subject.setWorkitemId(workitem);
        subject.setSourceType(ExecutionSourceType.WORKITEM.name());
        if (recoveryService == null || workflowSnapshots == null || executionOwnership == null || checkpointService == null)
            throw checkpointRestoreUnavailable("DEPENDENCIES");
        recoveryService.lockWorkitemControl(subject); recoveryService.requireOpen(subject);
        DispatchDO source = requireWorkitemDispatch(tenant, workitem, sourceId);
        DispatchDO latest = requireWorkitemDispatch(tenant, workitem, latestId);
        String key = "continue:" + latestId + ":restore:" + sourceId;
        DispatchDO prior = dispatchDao.findByIdempotencyKey(tenant, key);
        if (prior != null) {
            if(snapshot!=null) {
                var saved=checkpointService.latest(tenant,sourceId);
                if(saved==null||!Objects.equals(saved.getSha256(),snapshotSha))throw reconstructionInvalid(null);
            }
            return new ContinueResult(prior, false);
        }
        var rows = dispatchDao.listByWorkitem(tenant, workitem);
        DispatchDO current = rows == null ? null : rows.stream().filter(Objects::nonNull)
                .filter(d -> !isInteractionDispatch(d) && d.getId() != null)
                .max(Comparator.comparingLong(DispatchDO::getId)).orElse(null);
        if (current == null || current.getId() != latestId || sourceId > latestId
                || isInteractionDispatch(source) || isInteractionDispatch(latest)
                || !Objects.equals(source.getAgentId(), latest.getAgentId())
                || !restorableBusinessState(source) || !restorableBusinessState(latest)
                || !checkpointAncestor(tenant, workitem, latest, sourceId)) throw checkpointRestoreUnavailable("BUSINESS_LINEAGE");
        for (var row : rows) {
            if (row != null && !DispatchStatus.isTerminal(row.getStatus())
                    && !DispatchStatus.PAUSED.equals(row.getStatus())) throw checkpointRestoreUnavailable("ACTIVE_EXECUTION");
        }
        if (workflowSnapshots.fenced(source) || workflowSnapshots.fenced(latest)) throw DispatchWorkflowSnapshotStore.superseded();
        var original = workflowSnapshots.require(source);
        var target = workflowSnapshots.require(latest);
        if (executionApprovalGuard != null) {
            executionApprovalGuard.requireExecutionStart(tenant, workitem, source.getAgentId(), original.sdlcId());
            executionApprovalGuard.requireRecoveryStart(tenant, workitem, source.getAgentId(), original.sdlcId(),
                    original.agentVersionId() == null ? source.getAgentVersionId() : original.agentVersionId(), original.workflow());
        }
        var oldFlow = original.workflow(); var newFlow = target.workflow();
        oldFlow.remove("currentStepId"); newFlow.remove("currentStepId");
        oldFlow.remove("stageTimingEnabled"); newFlow.remove("stageTimingEnabled");
        if (!Objects.equals(original.sdlcId(), target.sdlcId()) || original.sdlcId() == null
                || !Objects.equals(original.agentVersionId(), target.agentVersionId()) || !oldFlow.equals(newFlow))
            throw checkpointRestoreUnavailable("FROZEN_WORKFLOW");
        var checkpoint = checkpointService.latest(tenant, sourceId);
        var sourceOwner = checkpointOwnership(tenant, source);
        StoppedCheckpointReconstruction.Validated reconstructed = null;
        if (snapshot != null) {
            if (checkpoint != null || sourceOwner.getExecutionEpoch()==null || sourceOwner.getExecutionEpoch()<=0)
                throw reconstructionInvalid(null);
            var completed = new HashSet<String>();
            runtimeEventDao.streamForProgress(tenant,workitem,List.of(sourceId), context -> {
                var event=context.getResultObject();
                if ("step.completed".equals(event.getEventType())) {
                    String step=event.getStepKey()!=null?event.getStepKey():Objects.toString(event.getStepId(),null);
                    if(step!=null)completed.add(step);
                }
            });
            try {
                reconstructed=StoppedCheckpointReconstruction.validate(snapshot,snapshotSha,sourceOwner,
                        checkpointService.pinnedQcaSession(tenant,sourceId),original.workflow(),completed);
                var previousCheckpoint=runtimeEventDao.findLatestByDispatchAndType(tenant,sourceId,"runtime.checkpoint_saved");
                Long previousSequence=previousCheckpoint==null?null:JSON.parseObject(previousCheckpoint.getDetailJson()).getLong("checkpointSeq");
                if(previousSequence==null||reconstructed.sequence()<=previousSequence)throw new IllegalArgumentException("reconstruction sequence must follow original receipt");
            } catch(RuntimeException invalid) {throw reconstructionInvalid(invalid);}
            checkpoint=new DispatchCheckpointDO();checkpoint.setCheckpointSeq(reconstructed.sequence());
            checkpoint.setProvider("qca");checkpoint.setProviderSessionId(reconstructed.session());checkpoint.setSha256(reconstructed.sha256());
        }
        if (checkpoint == null || checkpoint.getCheckpointSeq() == null || checkpoint.getCheckpointSeq() <= 0
                || checkpoint.getSha256() == null || !checkpoint.getSha256().matches("[a-f0-9]{64}")
                || checkpoint.getProvider() == null || checkpoint.getProviderSessionId() == null
                || checkpoint.getProviderSessionId().isBlank() || source.getExecutorId() == null)
            throw checkpointRestoreUnavailable("CHECKPOINT_METADATA");
        // The compatibility mapper intentionally omits managed columns. Authority
        // must come from the explicit managed projection, never a nullable DTO default.
        if (sourceOwner.getExecutionEpoch() == null || sourceOwner.getExecutionEpoch() <= 0)
            throw checkpointRestoreUnavailable("SOURCE_MANAGED_OWNER");
        var item = workitemDao.findById(workitem);
        if (item == null || !Objects.equals(item.getTenantId(), tenant) || !"AGENT".equals(item.getAssigneeType())
                || !Objects.equals(item.getAssigneeRef(), source.getAgentId())
                || !Objects.equals(item.getSdlcId(), original.sdlcId())) throw checkpointRestoreUnavailable("ASSIGNEE");
        var previous = sourceId == latestId ? List.of(source) : List.of(source, latest);
        for (var row : rows.stream().filter(Objects::nonNull).sorted(Comparator.comparingLong(DispatchDO::getId)).toList()) {
            var owner = checkpointOwnership(tenant, row);
            boolean admitted = owner.getExecutionEpoch() != null && owner.getExecutionEpoch() > 0;
            boolean inconsistent = owner.getExecutionEpoch() == null && (owner.getOwnerWorkerGeneration() != null
                    || owner.getLeaseExpiresAt() != null || owner.getProviderConfigSnapshot() != null);
            if (inconsistent || admitted && !executionOwnership.lockAcceptedStopForCommit(tenant, row.getId(), null))
                throw BizException.keyed(ErrorCode.CONFLICT, "dispatch.recovery.source_not_stopped", new Object[0],
                        "checkpoint restore requires accepted physical stop receipts");
        }
        if (availabilityService != null) availabilityService.requireStartable(tenant, source.getAgentId(), original.sdlcId());
        if (reconstructed != null) {
            var saved=checkpointService.store(source,reconstructed.sequence(),"qca",reconstructed.session(),
                    StoppedCheckpointReconstruction.RUNTIME,reconstructed.step(),snapshot);
            if(saved==null||!Objects.equals(saved.getSha256(),reconstructed.sha256()))throw reconstructionInvalid(null);
            log.info("Operator reconstructed stopped-source checkpoint sourceDispatchId={} checkpointSeq={} sha256={} userId={}",
                    sourceId,reconstructed.sequence(),reconstructed.sha256(),user);
        }
        // Restore the frozen workflow ENTRY. The checkpoint, not this entry cursor,
        // supplies the proven completed steps and active internal step.
        if (!Objects.equals(item.getCurrentStepId(), source.getSdlcStepId())
                && workitemDao.updateSdlcAndStep(workitem, tenant, original.sdlcId(), source.getSdlcStepId(), item.getVersion(), user) != 1)
            throw new BizException(ErrorCode.WORKITEM_VERSION_CONFLICT);
        for (var row : previous) {
            if (!DispatchStatus.isTerminal(row.getStatus()) && !transition(row, DispatchStatus.CANCELED,
                    null, null, null, null, DispatchFailureReason.MANUAL_CONTINUE)) throw checkpointRestoreUnavailable("CANCEL_CAS");
        }
        Integer max = dispatchDao.findMaxAttempt(tenant, workitem, source.getSdlcStepId());
        var restored = new DispatchDO(); restored.setTenantId(tenant); restored.setSourceType(ExecutionSourceType.WORKITEM.name());
        restored.setWorkitemId(workitem); restored.setAgentId(source.getAgentId()); restored.setSdlcStepId(source.getSdlcStepId());
        restored.setAgentVersionId(original.agentVersionId());
        restored.setStatus(DispatchStatus.PENDING); restored.setAttempt((max == null ? 0 : max) + 1);
        restored.setIdempotencyKey(key); restored.setResumeMode("RECOVERY");
        restored.setResumeFromDispatchId(sourceId); restored.setDeliverySourceDispatchId(sourceId);
        restored.setCreatorId(user); restored.setModifierId(user); restored.setVersion(0);
        insertDispatch(restored);
        recoveryService.recordResumeOutcome(source, restored, user, "RESUME");
        return new ContinueResult(restored, true);
    }

    private static BizException reconstructionInvalid(Throwable cause) {
        return BizException.keyed(ErrorCode.CONFLICT,"dispatch.recovery.reconstruction_invalid",new Object[0],
                "stopped-source reconstruction failed validation; original receipt remains unchanged",cause);
    }

    private DispatchDO checkpointOwnership(long tenant, DispatchDO row) {
        var owner = dispatchDao.findManagedById(tenant, row.getId());
        if (owner == null || !Objects.equals(owner.getId(), row.getId())
                || !Objects.equals(owner.getTenantId(), tenant) || !Objects.equals(owner.getWorkitemId(), row.getWorkitemId())
                || !Objects.equals(owner.getAgentId(), row.getAgentId())
                || !Objects.equals(owner.getExecutorId(), row.getExecutorId())
                || !Objects.equals(owner.getAttempt(), row.getAttempt())
                || owner.executionSourceType() != row.executionSourceType()
                || owner.getExecutionEpoch() != null && owner.getExecutionEpoch() < 0)
            throw checkpointRestoreUnavailable("MANAGED_OWNERSHIP");
        return owner;
    }

    private static boolean restorableBusinessState(DispatchDO row) {
        return Set.of(DispatchStatus.PAUSED, DispatchStatus.FAILED, DispatchStatus.TIMEOUT, DispatchStatus.CANCELED).contains(row.getStatus());
    }

    private boolean checkpointAncestor(long tenant, long workitem, DispatchDO latest, long sourceId) {
        var pending = new java.util.ArrayDeque<DispatchDO>(); pending.add(latest);
        var seen = new HashSet<Long>();
        while (!pending.isEmpty() && seen.size() < 64) {
            var row = pending.removeFirst();
            if (!seen.add(row.getId())) continue;
            if (row.getId() == sourceId) return true;
            Long interactionId = null;
            if ("COMMENT_REWORK".equals(row.getResumeMode()) && row.getIdempotencyKey() != null
                    && row.getIdempotencyKey().matches("interaction-rework:[1-9][0-9]{0,18}")) {
                try { interactionId = Long.parseLong(row.getIdempotencyKey().substring("interaction-rework:".length())); }
                catch (NumberFormatException invalid) { return false; }
            }
            // A workflow entry change clears native session reuse. The immutable
            // rework key still identifies the interaction that caused this business
            // round; it is provenance, never a native execution grant.
            for (Long parentId : new Long[]{row.getResumeFromDispatchId(), row.getDeliverySourceDispatchId(), interactionId}) {
                if (parentId == null || parentId >= row.getId() || seen.contains(parentId)) continue;
                var parent = dispatchDao.findById(parentId);
                if (parent != null && Objects.equals(parent.getTenantId(), tenant)
                        && Objects.equals(parent.getWorkitemId(), workitem)
                        && Objects.equals(parent.getAgentId(), latest.getAgentId())
                        && (!Objects.equals(parentId, interactionId) || isInteractionDispatch(parent))
                        && parent.executionSourceType() == ExecutionSourceType.WORKITEM) pending.add(parent);
            }
        }
        return false;
    }

    private static BizException checkpointRestoreUnavailable(String reason) {
        log.warn("Explicit checkpoint restore rejected reason={}", reason);
        return BizException.keyed(ErrorCode.CONFLICT, "dispatch.recovery.checkpoint_source_invalid", new Object[0],
                "checkpoint source must be a compatible frozen ancestor of the latest paused or failed execution; reason=" + reason);
    }

    private Long recoveryDeliverySource(DispatchDO target) {
        DispatchDO current = target;
        Set<Long> visited = new HashSet<>();
        while (current != null && visited.size() < 64 && visited.add(current.getId())) {
            if (current.getDeliverySourceDispatchId() != null) {
                return current.getDeliverySourceDispatchId();
            }
            // Legacy retries could lose the delivery predecessor. Recover that
            // reference without changing the independent checkpoint/session link.
            if (!"RECOVERY".equals(current.getResumeMode()) || current.getResumeFromDispatchId() == null) {
                return null;
            }
            DispatchDO parent = dispatchDao.findById(current.getResumeFromDispatchId());
            if (parent == null || parent.getId() == null || parent.getId() >= current.getId()
                    || parent.executionSourceType() != ExecutionSourceType.WORKITEM
                    || !Objects.equals(parent.getTenantId(), target.getTenantId())
                    || !Objects.equals(parent.getWorkitemId(), target.getWorkitemId())
                    || !Objects.equals(parent.getAgentId(), target.getAgentId())
                    || !Objects.equals(parent.getSdlcStepId(), target.getSdlcStepId())) {
                return null;
            }
            current = parent;
        }
        return null;
    }

    private record ContinueResult(DispatchDO dispatch, boolean created) {
    }

    private static final class ContinueDuplicateKeyException extends RuntimeException {
        private final long targetId;
        private final DuplicateKeyException duplicate;

        private ContinueDuplicateKeyException(long targetId, DuplicateKeyException duplicate) {
            super(duplicate);
            this.targetId = targetId;
            this.duplicate = duplicate;
        }

        private long targetId() {
            return targetId;
        }

        private DuplicateKeyException duplicate() {
            return duplicate;
        }
    }

    /** Shared pause rule for the write endpoint and delivery-progress capability flags. */
    public static PauseResolution resolvePauseCapability(DispatchDO target, List<DispatchDO> workitemDispatches,
                                                         boolean closed, boolean cancelRequested,
                                                         boolean runtimeFailed, boolean executorOnline) {
        if (target == null) {
            return PauseResolution.deny("delivery.controlReason.notResumable", "dispatch.pause.invalid_state",
                    "执行不存在");
        }
        if (closed) {
            return PauseResolution.deny("delivery.controlReason.closed", "dispatch.recovery.closed",
                    "交付已关闭，请先重新开启交付");
        }
        if (isInteractionDispatchValue(target)) {
            return PauseResolution.deny("delivery.controlReason.interactionNoPause", "dispatch.pause.interaction",
                    "评论交互执行不支持暂停");
        }
        if (cancelRequested) {
            return PauseResolution.deny("delivery.controlReason.cancelling", "dispatch.pause.invalid_state",
                    "正在结束本次执行");
        }
        List<DispatchDO> worker = (workitemDispatches == null ? List.<DispatchDO>of() : workitemDispatches).stream()
                .filter(item -> Objects.equals(item.getAgentId(), target.getAgentId()))
                .toList();
        DispatchDO latestFormal = worker.stream()
                .filter(item -> !isInteractionDispatchValue(item))
                .reduce((left, right) -> right)
                .orElse(null);
        boolean pauseBarrier = latestFormal != null
                && DispatchStatus.WAITING_FOR_PAUSE.equals(latestFormal.getStatus())
                && ("waitForDispatchId=" + target.getId()).equals(latestFormal.getResultSummary());
        if (!pauseBarrier && (latestFormal == null || !Objects.equals(latestFormal.getId(), target.getId()))) {
            return PauseResolution.deny("delivery.controlReason.notLatest", "dispatch.pause.not_latest",
                    "只能暂停该数字员工最新的执行");
        }
        if (runtimeFailed) {
            return PauseResolution.deny("delivery.controlReason.runtimeFailed", "dispatch.pause.invalid_state",
                    "执行已失败，不能暂停");
        }
        if (DispatchStatus.PAUSING.equals(target.getStatus())) {
            return PauseResolution.deny("delivery.controlReason.pausing", "dispatch.pause.invalid_state",
                    "正在暂停");
        }
        if (DispatchStatus.isTerminal(target.getStatus())) {
            return PauseResolution.deny("delivery.controlReason.terminal", "dispatch.pause.invalid_state",
                    "执行已结束");
        }
        if (!DispatchStatus.isPauseable(target.getStatus()) && !DispatchStatus.PAUSE_FAILED.equals(target.getStatus())) {
            return PauseResolution.deny("delivery.controlReason.notPauseable", "dispatch.pause.invalid_state",
                    "当前执行状态不能暂停");
        }
        if (!executorOnline) {
            return PauseResolution.deny("delivery.controlReason.executorOffline", "dispatch.pause.executor_offline",
                    "执行器离线，不能暂停");
        }
        return PauseResolution.allow();
    }

    public record PauseResolution(boolean allowed, String reasonKey, String errorKey, String diagnostic) {
        static PauseResolution allow() {
            return new PauseResolution(true, null, null, null);
        }

        static PauseResolution deny(String reasonKey, String errorKey, String diagnostic) {
            return new PauseResolution(false, reasonKey, errorKey, diagnostic);
        }
    }

    /** Shared by the write endpoint and delivery-progress capability flags. */
    public static ContinueResolution resolveContinueTarget(DispatchDO source, List<DispatchDO> workitemDispatches) {
        List<DispatchDO> workerDispatches = (workitemDispatches == null ? List.<DispatchDO>of() : workitemDispatches).stream()
                .filter(item -> java.util.Objects.equals(item.getAgentId(), source.getAgentId()))
                .toList();
        DispatchDO latestAny = workerDispatches.stream().reduce((left, right) -> right).orElse(null);
        DispatchDO target;
        if (isInteractionDispatchValue(source)) {
            if (latestAny == null || !latestAny.getId().equals(source.getId())) {
                return ContinueResolution.error("dispatch.recovery.latest", new Object[0],
                        "只能继续该 Worker 的最新一次执行");
            }
            target = source;
        } else {
            if (latestAny != null && isInteractionDispatchValue(latestAny)
                    && !DispatchStatus.isTerminal(latestAny.getStatus())) {
                return ContinueResolution.error("dispatch.recovery.interaction", new Object[0],
                        "该 Worker 正在处理评论交互，请稍后再试");
            }
            target = workerDispatches.stream()
                    .filter(item -> !isInteractionDispatchValue(item))
                    .reduce((left, right) -> right)
                    .orElse(null);
            if (target == null) {
                return ContinueResolution.error("dispatch.recovery.latest", new Object[0],
                        "只能继续该 Worker 的最新一次执行");
            }
            if (!target.getId().equals(source.getId())
                    && !java.util.Objects.equals(target.getSdlcStepId(), source.getSdlcStepId())) {
                return ContinueResolution.error("dispatch.recovery.newer",
                        new Object[]{target.getId(), target.getSdlcStepId()},
                        "该 Worker 有更新的执行（dispatchId=" + target.getId()
                                + ", stepId=" + target.getSdlcStepId() + "），请刷新后对最新执行操作");
            }
        }
        return new ContinueResolution(target, null, null, null);
    }

    public record ContinueResolution(DispatchDO target, String errorKey, Object[] errorArgs, String diagnostic) {
        static ContinueResolution error(String key, Object[] args, String diagnostic) {
            return new ContinueResolution(null, key, args, diagnostic);
        }
    }

    public static boolean canContinue(DispatchDO dispatch, long nowMillis) {
        if (dispatch == null || DispatchStatus.SUCCEEDED.equals(dispatch.getStatus())) {
            return false;
        }
        if (DispatchStatus.PAUSED.equals(dispatch.getStatus())) {
            return true;
        }
        if (DispatchStatus.PAUSING.equals(dispatch.getStatus())
                || DispatchStatus.PAUSE_FAILED.equals(dispatch.getStatus())) {
            return true;
        }
        if (DispatchStatus.FAILED.equals(dispatch.getStatus())
                || DispatchStatus.TIMEOUT.equals(dispatch.getStatus())
                || DispatchStatus.CANCELED.equals(dispatch.getStatus())) {
            return true;
        }
        return (DispatchStatus.PACKAGING.equals(dispatch.getStatus())
                || DispatchStatus.DISPATCHED.equals(dispatch.getStatus())
                || DispatchStatus.ACKED.equals(dispatch.getStatus())
                || DispatchStatus.RUNNING.equals(dispatch.getStatus()))
                && dispatch.getGmtModified() != null
                && dispatch.getGmtModified().getTime() < nowMillis - 120_000L;
    }

    public DispatchCheckpointDO latestCheckpoint(long workspaceId, long dispatchId) {
        return checkpointService != null ? checkpointService.latest(workspaceId, dispatchId) : null;
    }

    public boolean mayRouteHandoff(long workspaceId, long executorId, long dispatchId) {
        DispatchDO dispatch = loadInboundRow(workspaceId, executorId, dispatchId);
        return dispatch != null && DispatchStatus.SUCCEEDED.equals(dispatch.getStatus())
                && (recoveryService == null || !recoveryService.fenced(dispatch))
                && (workflowSnapshots == null || !workflowSnapshots.fenced(dispatch))
                && !isInteractionDispatch(dispatch);
    }

    /** A comment-triggered rework is a newer authoritative delivery revision. */
    public boolean isSupersededByInteractionRework(long workspaceId, long workitemId, long sourceDispatchId) {
        return dispatchDao.listByWorkitem(workspaceId, workitemId).stream()
                .filter(Objects::nonNull)
                .anyMatch(row -> row.getId() != null && row.getId() > sourceDispatchId
                        && "COMMENT_REWORK".equals(row.getResumeMode())
                        && !DispatchStatus.CANCELED.equals(row.getStatus())
                        && !DispatchStatus.FAILED.equals(row.getStatus())
                        && !DispatchStatus.TIMEOUT.equals(row.getStatus()));
    }

    /**
     * Packaging and sending must start only after the caller's transaction commits. Callers
     * that create a dispatch inside their own transaction use this instead of {@link #runPending}:
     * an outer rollback then sends nothing, and the admission transaction (including its row
     * locks and the network send) runs separately from the caller's still-uncommitted state.
     */
    public void runPendingAfterCommit(long dispatchId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            runPending(dispatchId);
            return;
        }
        if (DispatchAfterCommitContext.active()) {
            // Already inside an afterCommit callback: registering another synchronization
            // would never run. The business transaction is committed, so schedule the send now.
            runPendingAsync(dispatchId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                DispatchAfterCommitContext.enter();
                try {
                    runPendingAsync(dispatchId);
                } finally {
                    DispatchAfterCommitContext.exit();
                }
            }
        });
    }

    /**
     * Runs packaging and sending on a worker thread after the business transaction committed.
     * The worker has no caller transaction bound, so its transitions and admission use fresh
     * transactions and the caller never blocks on packaging or on the executor.
     */
    public void runPendingAsync(long dispatchId) {
        ThreadPoolManager.asyncTaskThreadPool.execute(() -> runPending(dispatchId));
    }

    /** Package and dispatch a PENDING row. Returns true once capacity was reserved. */
    public boolean runPending(long dispatchId) {
        // Packaging after commit must not block the WebSocket reader that delivers comments on ACK.
        if (ResultCommitActions.deferAsync("dispatch:" + dispatchId, () -> runPending(dispatchId))) return false;
        String lockKey = "dispatch:lock:" + dispatchId;
        String lockOwner = UUID.randomUUID().toString();
        if (!redisManager.tryAcquireLock(lockKey, lockOwner, LOCK_TTL_MS)) {
            return false;
        }
        try {
            log.info("dispatch runPending start dispatchId={}", dispatchId);
            DispatchDO d = dispatchDao.findById(dispatchId);
            if (d == null || !DispatchStatus.PENDING.equals(d.getStatus())) {
                return false;
            }
            long workspaceId = d.getTenantId();
            if (workflowSnapshots != null && workflowSnapshots.fenced(d)) return false;
            if (recoveryService != null) {
                if (recoveryService.fenced(d)) return false;
                if (!recoveryService.ready(d)) return false;
            }

            AgentDO agent = agentDao.findById(d.getAgentId());
            if (agent == null || workspaceId != agent.getTenantId()) {
                failAndDrive(d, DispatchWaitingReason.AGENT_NOT_PUBLISHED.error());
                return false;
            }
            boolean scheduledRun = d.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN;
            boolean versionAlreadyFrozen = d.getAgentVersionId() != null;
            if (scheduledRun && !versionAlreadyFrozen) {
                failAndDrive(d, frozenVersionErrorPrefix(true)
                        + "frozen agent version is missing");
                return false;
            }
            Long selectedVersionId = versionAlreadyFrozen
                    ? d.getAgentVersionId() : agent.getOnlineVersionId();
            if (selectedVersionId == null || selectedVersionId <= 0) {
                if (scheduledRun || versionAlreadyFrozen) {
                    failAndDrive(d, frozenVersionErrorPrefix(scheduledRun)
                            + "frozen agent version is missing");
                    return false;
                } else {
                    failAndDrive(d, DispatchWaitingReason.AGENT_NOT_PUBLISHED.error());
                }
                return false;
            }
            AgentVersionDO version = agentVersionDao.findById(selectedVersionId);
            if (version == null || workspaceId != version.getTenantId()
                    || !Objects.equals(version.getAgentId(), d.getAgentId())) {
                if (scheduledRun || versionAlreadyFrozen) {
                    failAndDrive(d, frozenVersionErrorPrefix(scheduledRun)
                            + "frozen agent version is invalid");
                } else {
                    failAndDrive(d, DispatchWaitingReason.AGENT_VERSION_NOT_FOUND.error());
                }
                return false;
            }

            // Reject before packaging when the management state already forbids a new execution.
            // The final admission repeats this check under row locks to cover the packaging window.
            // Resolve the flow only when an admission dependency needs it: assemblies without
            // a workitem DAO (scheduled-only) must keep working.
            Long executionSdlcId;
            try {
                executionSdlcId = availabilityService == null && admissionService == null ? null : executionSdlcId(d);
                if (availabilityService != null) {
                    availabilityService.requireStartable(workspaceId, d.getAgentId(), executionSdlcId);
                }
            } catch (BizException unavailable) {
                if (ErrorCode.SDLC_STEP_NOT_FOUND.getCode().equals(unavailable.getCode())) {
                    failAndDrive(d, ErrorCode.SDLC_STEP_NOT_FOUND.name() + ": " + unavailable.getMessage());
                } else {
                    failForUnavailable(d, unavailable);
                }
                return false;
            }

            // Storage probes stay outside the per-agent capacity lock.
            boolean lightweightReader = checkpointService != null && checkpointService.requiresLightweightReader(d);
            String capacityLockKey = "dispatch:agent-capacity:" + d.getAgentId();
            String capacityLockOwner = UUID.randomUUID().toString();
            if (!redisManager.tryAcquireLock(capacityLockKey, capacityLockOwner, CAPACITY_LOCK_TTL_MS)) {
                if (recoveryService != null) recoveryService.waiting(d, DispatchWaitingReason.CAPACITY_LOCK_BUSY.name());
                    log.info("dispatch pending dispatchId={} reason=CAPACITY_LOCK_BUSY", d.getId());
                return false;
            }
            Long executorId;
            try {
                Long preferredExecutorId = preferredResumeExecutor(d);
                String requiredFeature = hasEnvironmentBindings(workspaceId, version.getId())
                        ? ExecutorProtocolFeatures.AGENT_ENVIRONMENT_VARIABLES_V1 : null;
                if (requests != null && requests.requiresHumanRequests(d)) {
                    requiredFeature = requiredFeature == null ? "DISPATCH_REQUESTS_V1" : requiredFeature + ",DISPATCH_REQUESTS_V1";
                }
                if (lightweightReader) {
                    requiredFeature = requiredFeature == null ? ExecutorProtocolFeatures.CHECKPOINT_LIGHTWEIGHT_V1
                            : requiredFeature + "," + ExecutorProtocolFeatures.CHECKPOINT_LIGHTWEIGHT_V1;
                }
                DispatchWaitingReason selectionFailure = null;
                try {
                    BindingSelection selection = selectWithDispatchBinding(
                            d, preferredExecutorId, requiredFeature);
                    if (selection == null) {
                        selection = new BindingSelection(
                                selectExecutorForDispatch(d, preferredExecutorId, requiredFeature), false);
                    }
                    executorId = selection.executorId();
                    if (selection.waiting()) {
                        return false;
                    }
                } catch (ExecutorProtocolCompatibilityException compatibilityFailure) {
                    failAndDrive(d, compatibilityFailure.getMessage());
                    return false;
                } catch (RuntimeException selectionError) {
                    log.error("executor selection failed dispatchId={} agentId={}",
                            d.getId(), d.getAgentId(), selectionError);
                    executorId = null;
                    selectionFailure = DispatchWaitingReason.SELECTION_INTERNAL_ERROR;
                }
                if (executorId == null) {
                    DispatchWaitingReason reason = selectionFailure != null
                            ? selectionFailure : executorSelector.unavailableReason(d.getAgentId());
                    if (reason == DispatchWaitingReason.SELECTION_INTERNAL_ERROR) {
                        failAndDrive(d, reason.error());
                    } else if (reason.retryable()) {
                        if (recoveryService != null) recoveryService.waiting(d, reason.name());
                    } else {
                        failAndDrive(d, reason.error());
                    }
                    log.info("dispatch not scheduled dispatchId={} reason={}", d.getId(), reason);
                    return false;
                }
                if ("SIDE_INTERACTION".equals(d.getResumeMode())
                        && preferredExecutorId != null
                        && !Objects.equals(preferredExecutorId, executorId)) {
                    d.setResumeMode("CANONICAL_INTERACTION");
                    log.info("dispatch fork degraded to canonical dispatchId={} sourceExecutorId={} executorId={}",
                            d.getId(), preferredExecutorId, executorId);
                }
                log.info("dispatch executor selected dispatchId={} executorId={}", d.getId(), executorId);

                if (!transition(d, DispatchStatus.PACKAGING, version.getId(), executorId, null, null, null)) {
                    return false; // lost optimistic race; another worker owns it
                }
            } finally {
                redisManager.releaseLock(capacityLockKey, capacityLockOwner);
            }
            d.setAgentVersionId(version.getId());
            d.setExecutorId(executorId);

            freezeDebugLogFlag(d, workspaceId);

            TaskPackageResult pkg;
            PackageContext ctx;
            try {
                if (modelSelectionService != null) modelSelectionService.freeze(d);
                ctx = assembler.assemble(d, version);
				if (trialAssignmentService != null) {
					trialAssignmentService.prepare(ctx, d);
				}
                pkg = taskPackager.build(ctx);
                d.setPackagedApprovalSpecDigest(ctx.getApprovalSpecDigest());
            } catch (Exception packagingFailure) {
                if (findCause(packagingFailure,
                        com.aliyun.autowonder.approval.ApprovalPackagingDeniedException.class) != null) {
                    failForUnavailable(d, DispatchFailureReason.APPROVAL_NOT_GRANTED);
                    return false;
                }
                ObjectStorageException storageFailure = findCause(packagingFailure, ObjectStorageException.class);
                if (storageFailure != null && storageFailure.isPermanentConfigurationError()) {
                    String reason = "TASK_PACKAGE_STORAGE_CONFIG_ERROR: " + storageFailure.describe();
                    log.error("dispatch packaging permanent failure dispatchId={} reason={}",
                            d.getId(), reason, packagingFailure);
                    failAndDrive(d, reason);
                } else if (isPermanentPackageInputFailure(packagingFailure)) {
                    String reason = "TASK_PACKAGE_CONFIG_ERROR: "
                            + packageInputFailureDetail(packagingFailure);
                    log.error("dispatch packaging input failure dispatchId={} reason={}",
                            d.getId(), reason, packagingFailure);
                    failAndDrive(d, reason);
                } else {
                    if (recoveryService == null) returnPackagingToPending(d.getTenantId(), d.getId());
                    else if (!recoveryService.retryPackaging(d, rootFailureMessage(packagingFailure)))
                        failAndDrive(d, "TASK_PACKAGE_RETRIES_EXHAUSTED: " + rootFailureMessage(packagingFailure));
                }
                throw packagingFailure;
            }

            if(managedAdmissionCoordinator!=null) {
                try { d.setManagedAdmission(managedAdmissionCoordinator.prepare(d)); }
                catch(com.aliyun.autowonder.websocket.ManagedAdmissionCoordinator.Deferred unavailable) {
                    returnPackagingToPending(d.getTenantId(),d.getId()); return false;
                }
                if(d.getManagedAdmission()!=null && !managedAdmissionCoordinator.current(d.getManagedAdmission())) {
                    returnPackagingToPending(d.getTenantId(),d.getId()); return false;
                }
            }
            if (admissionService != null) {
                // The admit transaction is the authorization to send: it re-checks the
                // management state under row locks and commits PACKAGING -> DISPATCHED.
                DispatchAdmissionService.Result admission =
                        admissionService.admit(d, executionSdlcId, executorId, pkg.getOssRef());
                if(admission.outcome()==DispatchAdmissionService.Outcome.DEFERRED) {
                    returnPackagingToPending(d.getTenantId(),d.getId()); return false;
                }
                if (admission.outcome() == DispatchAdmissionService.Outcome.REJECTED) {
                    failForUnavailable(d, admission.failureReason());
                    return false;
                }
                if (admission.outcome() == DispatchAdmissionService.Outcome.LOST) {
                    return true; // another writer owns the row; never send a loser
                }
            } else if (!transition(d, DispatchStatus.DISPATCHED, null, executorId, pkg.getOssRef(), null, null)) {
                return true;
            }
            if (sdlcExecutionSnapshotService != null && ctx.isStageTimingEnabled()) {
                try {
                    sdlcExecutionSnapshotService.capture(ctx, pkg, d.getVersion());
                } catch (RuntimeException snapshotFailure) {
                    // Analytical capture must not prevent delivery; the verified task package can recover it.
                    log.warn("SDLC snapshot capture failed dispatchId={}", d.getId(), snapshotFailure);
                }
            }
            // 派发开始执行：工单仍处于 INIT 类别时自动推进到模板首个 IN_PROGRESS 节点（规格 3.3）。
            // 定时任务派发的 workitemId 列存的是 run ID，不是工单 ID，绝不能参与自动推进。
            if (d.executionSourceType() == ExecutionSourceType.WORKITEM) {
                sdlcDriver.onDeliveryStart(d.getTenantId(), d.getWorkitemId());
            }
            try {
                transport.dispatch(d, pkg);
            } catch (EnvironmentSnapshotResolutionException resolutionFailure) {
                failAndDrive(d, "ENVIRONMENT_SNAPSHOT_INVALID: " + resolutionFailure.getMessage());
                return false;
            } catch (ExecutorProtocolCompatibilityException compatibilityFailure) {
                failAndDrive(d, compatibilityFailure.getMessage());
                return false;
            } catch (Exception sendFailure) {
                // Delivery may already have reached Runtime. Keep ownership until
                // ACK/result or timeout reconciliation; only TASK_BUSY proves rejection.
                throw sendFailure;
            }
            return true;
        } catch (Exception e) {
            log.error("runPending failed dispatchId={}", dispatchId, e);
            return false;
        } finally {
            redisManager.releaseLock(lockKey, lockOwner);
        }
    }

    private boolean hasEnvironmentBindings(long workspaceId, long agentVersionId) {
        if (environmentVariableRefDao == null) {
            return false;
        }
        var refs = environmentVariableRefDao.listByVersion(workspaceId, agentVersionId);
        return refs != null && !refs.isEmpty();
    }

    private String frozenVersionErrorPrefix(boolean scheduledRun) {
        return scheduledRun ? "SCHEDULED_TASK_INVALID_STATE(30005): "
                : "DISPATCH_FROZEN_AGENT_VERSION_INVALID: ";
    }

    /**
     * 打包时把小队 debug 开关冻结到 dispatch 行（设计文档 §4.1：判定发生在派发打包时，
     * 下一轮生效）。best-effort：判定或写入失败只记 warn，绝不阻断核心派发链路。
     *
     * <p>写入受 {@code status = 'PACKAGING'} 守卫；rows==0 表示守卫拒绝（补偿重排队/终态竞态），
     * 此时内存 flag 必须保持不置位——组帧只看内存对象，若与 DB 不一致会对 debug_log_enabled=0
     * 的行下发 enabled=true，runtime 直传签发会被服务端 422 拒。
     */
    private void freezeDebugLogFlag(DispatchDO d, long workspaceId) {
        if (debugLogService == null) {
            return;
        }
        try {
            if (debugLogService.enabledForAgent(workspaceId, d.getAgentId())) {
                int rows = dispatchDao.markDebugLogEnabled(d.getId(), workspaceId);
                if (rows == 0) {
                    log.warn("debug log freeze matched no row dispatchId={} agentId={} "
                                    + "reason=DEBUG_LOG_FREEZE_NO_ROW", d.getId(), d.getAgentId());
                    return;
                }
                d.setDebugLogEnabled(true);
                log.info("dispatch debug log frozen dispatchId={} agentId={}", d.getId(), d.getAgentId());
            }
        } catch (RuntimeException freezeFailure) {
            log.warn("debug log freeze skipped dispatchId={} reason=DEBUG_LOG_FREEZE_ERROR",
                    d.getId(), freezeFailure);
        }
    }

    private Long preferredResumeExecutor(DispatchDO dispatch) {
        if (dispatch == null || dispatch.getResumeFromDispatchId() == null
                || !("RETURNING_WORKER".equals(dispatch.getResumeMode())
                    || "CONTINUOUS".equals(dispatch.getResumeMode())
                    || "SIDE_INTERACTION".equals(dispatch.getResumeMode())
                    || "CANONICAL_INTERACTION".equals(dispatch.getResumeMode()))) {
            return null;
        }
        DispatchDO source = dispatchDao.findById(dispatch.getResumeFromDispatchId());
        if (source == null
                || !Objects.equals(dispatch.getTenantId(), source.getTenantId())
                || dispatch.executionSourceType() != source.executionSourceType()
                || (!"CONTINUOUS".equals(dispatch.getResumeMode())
                    && !Objects.equals(dispatch.getWorkitemId(), source.getWorkitemId()))
                || !Objects.equals(dispatch.getAgentId(), source.getAgentId())) {
            return null;
        }
        // 血缘只追溯到仍在飞行中的源派发：源已进入终态即视为已交付，后续重试/继续按新派发重新选机。
        if (isInteractionResumeMode(dispatch) && DispatchStatus.isTerminal(source.getStatus())) {
            return null;
        }
        return source.getExecutorId();
    }

    /** 侧交互与正式交互：血缘严格绑定源执行器。 */
    private static boolean isInteractionResumeMode(DispatchDO dispatch) {
        return dispatch != null && ("SIDE_INTERACTION".equals(dispatch.getResumeMode())
                || "CANONICAL_INTERACTION".equals(dispatch.getResumeMode()));
    }

    /** 绑定选择结果：waiting=true 表示已写入等待原因（或已失败），调用方直接返回。 */
    private record BindingSelection(Long executorId, boolean waiting) { }

    /** 工单派发才参与执行器绑定：定时任务的 workitem_id 列存的是 run ID。 */
    private static boolean bindingEnabled(DispatchDO dispatch) {
        return dispatch != null && dispatch.executionSourceType() == ExecutionSourceType.WORKITEM
                && dispatch.getWorkitemId() != null && dispatch.getWorkitemId() > 0;
    }

    private Long selectExecutorForDispatch(DispatchDO d, Long preferredExecutorId,
            String requiredFeature) {
        if ("CONTINUOUS".equals(d.getResumeMode()) && preferredExecutorId != null) {
            // Do not fall through to a different executor: its local provider session is invalid.
            return requiredFeature == null
                    ? executorSelector.selectStrict(d.getAgentId(), preferredExecutorId)
                    : executorSelector.selectStrict(d.getAgentId(), preferredExecutorId,
                            requiredFeature);
        }
        if (isInteractionDispatch(d)) {
            return requiredFeature == null
                    ? executorSelector.selectForInteraction(d.getAgentId(), preferredExecutorId)
                    : executorSelector.selectForInteraction(d.getAgentId(), preferredExecutorId,
                            requiredFeature);
        }
        if (requiredFeature == null) {
            return preferredExecutorId == null
                    ? executorSelector.select(d.getAgentId())
                    : executorSelector.select(d.getAgentId(), preferredExecutorId);
        }
        return executorSelector.select(d.getAgentId(), preferredExecutorId, requiredFeature);
    }

    /**
     * 派发级绑定：已选定执行器的派发重试时严格回到同一台，交互续跑严格回到飞行中源派发的执行器；
     * 不可用则等待，窗口到期派发失败即交付，不换机。无绑定时返回 null 交回既有选机。
     */
    private BindingSelection selectWithDispatchBinding(DispatchDO d, Long preferredExecutorId,
            String requiredFeature) {
        if (!bindingEnabled(d)) {
            return null;
        }
        Long binding = d.getExecutorId() != null ? d.getExecutorId()
                : (isInteractionResumeMode(d) ? preferredExecutorId : null);
        if (binding == null) {
            return null;
        }
        long bound = binding;
        Long usable = selectBoundExecutor(d, bound, requiredFeature);
        if (usable != null) {
            return new BindingSelection(usable, false);
        }
        long waited = Math.max(0L, System.currentTimeMillis() - bindingWaitStart(d));
        if (waited < bindingTimeoutMs) {
            if (recoveryService != null) {
                recoveryService.waiting(d, DispatchWaitingReason.DISPATCH_BINDING_WAIT.name());
            }
            log.info("dispatch waiting for bound executor dispatchId={} executorId={} waitedMs={}",
                    d.getId(), bound, waited);
            return new BindingSelection(null, true);
        }
        log.warn("dispatch bound executor unavailable past window dispatchId={} executorId={} waitedMs={}",
                d.getId(), bound, waited);
        failAndDrive(d, DispatchWaitingReason.DISPATCH_BINDING_TIMEOUT.error());
        return new BindingSelection(null, true);
    }

    /**
     * 等待窗口起点：派发最近一次进入当前状态的时间，退回待办即重新计时。
     * 依赖待办行在等待期间不被其他组件更新；若未来新增更新待办行的路径，需改用专用时间戳字段。
     */
    private static long bindingWaitStart(DispatchDO dispatch) {
        return dispatch.getGmtModified() == null
                ? System.currentTimeMillis() : dispatch.getGmtModified().getTime();
    }

    private Long selectBoundExecutor(DispatchDO d, long executorId, String requiredFeature) {
        try {
            return executorSelector.selectStrict(d.getAgentId(), executorId, requiredFeature,
                    isInteractionDispatch(d));
        } catch (ExecutorProtocolCompatibilityException incompatible) {
            // 缺 runtime 特性时绑定机器暂不可用，按等待处理而不是直接失败。
            log.info("bound executor lacks required runtime feature dispatchId={} executorId={}",
                    d.getId(), executorId);
            return null;
        }
    }

    private DispatchDO requireWorkitemDispatch(long workspaceId, long workitemId, long dispatchId) {
        DispatchDO dispatch = dispatchDao.findById(dispatchId);
        if (dispatch == null
                || !Long.valueOf(workspaceId).equals(dispatch.getTenantId())
                || dispatch.executionSourceType() != ExecutionSourceType.WORKITEM
                || !Long.valueOf(workitemId).equals(dispatch.getWorkitemId())) {
            throw new BizException(ErrorCode.DISPATCH_NOT_FOUND);
        }
        return dispatch;
    }

    void requireWorkitemDispatchBoundary(long workspaceId, long workitemId, long dispatchId) {
        requireWorkitemDispatch(workspaceId, workitemId, dispatchId);
    }

    /** Fill currently available capacity from the durable oldest-first PENDING queue. */
    public void drainPending(long agentId) {
        if (ResultCommitActions.deferAsync("drain:" + agentId, () -> drainPending(agentId))) return;
        while (true) {
            java.util.List<DispatchDO> pending = dispatchDao.listOldestPendingByAgent(agentId, 20);
            if (pending == null || pending.isEmpty()) {
                return;
            }
            boolean progressed = false;
            for (DispatchDO queued : pending) {
                if (runPending(queued.getId())) {
                    progressed = true;
                    continue;
                }
                DispatchDO after = dispatchDao.findById(queued.getId());
                if (after == null || !DispatchStatus.PENDING.equals(after.getStatus())) {
                    progressed = true;
                }
            }
            if (!progressed) return;
        }
    }

    // ---- shared helpers (used by Tasks 11/12 as well) ----

    static String idempotencyKey(ExecutionSourceType sourceType, long sourceId,
            Long sdlcStepId, int attempt) {
        String subject = sourceId + ":"
                + (sdlcStepId == null ? "root" : sdlcStepId) + ":" + attempt;
        return sourceType == ExecutionSourceType.WORKITEM
                ? subject : sourceType.name() + ":" + subject;
    }

    static String handoffIdempotencyKey(long sourceDispatchId) {
        return "handoff:" + sourceDispatchId;
    }

    /** Optimistic transition; refreshes local version on success. Returns false on version conflict. */
    boolean transition(DispatchDO d, String status, Long agentVersionId, Long executorId,
            String packageOssRef, String resultSummary, String error) {
        int rows = recoveryService == null ? dispatchDao.updateStatus(d.getId(), d.getTenantId(), status,
                agentVersionId, executorId, packageOssRef, resultSummary,
                truncateCodePoints(error, MAX_ERROR_CHARS), d.getVersion(), SYSTEM_USER_ID)
                : recoveryService.transition(d, status, agentVersionId, executorId, packageOssRef,
                        resultSummary, truncateCodePoints(error, MAX_ERROR_CHARS));
        if (rows == 0) {
            log.info("dispatch transition lost race dispatchId={} targetStatus={}", d.getId(), status);
            return false;
        }
        d.setStatus(status);
        d.setVersion(d.getVersion() + 1);
        log.info("dispatch transition dispatchId={} status={} version={}", d.getId(), status, d.getVersion());
        if (recoveryService == null && executionAlerts != null
                && (DispatchStatus.FAILED.equals(status) || DispatchStatus.TIMEOUT.equals(status))) {
            executionAlerts.captureDispatchTerminal(d, status, new java.util.Date());
            wakeExecutionAlertsAfterCommit();
        }
        return true;
    }

    private void wakeExecutionAlertsAfterCommit() {
        if (executionAlertWake == null) {
            return;
        }
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            executionAlertWake.wake();
                        }
                    });
        } else {
            executionAlertWake.wake();
        }
    }

    public void onUnacknowledgedTimeout(DispatchDO d) {
        if (!DispatchStatus.DISPATCHED.equals(d.getStatus())) return;
        if (transition(d, DispatchStatus.TIMEOUT, null, null, null, null,
                "DISPATCH_ACK_TIMEOUT: 接单确认超时，旧执行已隔离，请确认外部操作后重试")
                && !isInteractionDispatch(d) && d.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN)
            completeScheduledRun(d, false, null, "DISPATCH_ACK_TIMEOUT");
    }

    public void failPackagingDeadline(DispatchDO d) {
        failAndDrive(d, "TASK_PACKAGE_RETRIES_EXHAUSTED: 打包重试次数已耗尽");
    }

    private void failAndDrive(DispatchDO d, String reason) {
        if (!transition(d, DispatchStatus.FAILED, null, null, null, null, reason)) {
            return; // lost optimistic race; the winner drives
        }
        if (isInteractionDispatch(d)) return;
        if (d.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN) {
            completeScheduledRun(d, false, null, reason);
        } else {
            sdlcDriver.onFail(d.getTenantId(), d.getWorkitemId(), d.getSdlcStepId());
        }
    }

    /** Scheduled runs use the ledger; a workitem interaction carries its own target worker's step. */
    private Long executionSdlcId(DispatchDO d) {
        if (d == null || d.getTenantId() == null || d.getWorkitemId() == null) {
            return null;
        }
        if (d.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN) {
            return scheduledTaskRunService == null ? null
                    : scheduledTaskRunService.sdlcId(d.getTenantId(), d.getWorkitemId());
        }
        if (workflowSnapshots != null) return workflowSnapshots.require(d).sdlcId();
        if (isInteractionDispatch(d)) {
            var step = assembler.workitemStep(d);
            return step == null ? null : step.getSdlcId();
        }
        WorkitemDO workitem = workitemDao == null ? null : workitemDao.findById(d.getWorkitemId());
        return workitem == null ? null : workitem.getSdlcId();
    }

    private void failForUnavailable(DispatchDO d, BizException unavailable) {
        String reason = ExecutionAvailabilityService.failureReason(unavailable);
        if (reason == null) {
            log.warn("dispatch availability rejection without a stable reason dispatchId={}",
                    d == null ? null : d.getId(), unavailable);
            return;
        }
        failForUnavailable(d, reason);
    }

    /**
     * Converges a management-state rejection. It deliberately does not enqueue a new attempt
     * or hand the failure to the business retry chain; recovery needs an explicit restart.
     */
    private void failForUnavailable(DispatchDO d, String reason) {
        String stableReason = stableManagementReason(reason);
        String detail = stableReason + ": " + managementRejectionMessage(stableReason);
        if (!transition(d, DispatchStatus.FAILED, null, null, null, null, detail)) {
            return;
        }
        log.info("dispatch rejected by management state dispatchId={} agentId={} reason={}",
                d.getId(), d.getAgentId(), stableReason);
        if (isInteractionDispatch(d)) return;
        if (d.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN) {
            completeScheduledRun(d, false, null, detail);
            return;
        }
        // A user resume rejected only at final admission restores its PAUSED source instead of
        // driving the workitem to failure. Production resume rows are RECOVERY/CANONICAL_INTERACTION,
        // so the resumeFrom lineage and the source's MANUAL_CONTINUE cancellation are authoritative.
        if (d.getResumeFromDispatchId() != null && recoveryService != null
                && recoveryService.restorePausedAfterRejectedAdmission(d)) {
            return;
        }
        sdlcDriver.onFail(d.getTenantId(), d.getWorkitemId(), d.getSdlcStepId());
    }

    private static String stableManagementReason(String reason) {
        if (DispatchFailureReason.APPROVAL_NOT_GRANTED.equals(reason)) {
            return DispatchFailureReason.APPROVAL_NOT_GRANTED;
        }
        if (DispatchFailureReason.SDLC_DISABLED.equals(reason)) {
            return DispatchFailureReason.SDLC_DISABLED;
        }
        if (DispatchFailureReason.WORKSPACE_DELETED.equals(reason)) {
            return DispatchFailureReason.WORKSPACE_DELETED;
        }
        return DispatchFailureReason.AGENT_OFFLINE;
    }

    private static String managementRejectionMessage(String reason) {
        if (DispatchFailureReason.APPROVAL_NOT_GRANTED.equals(reason)) {
            return com.aliyun.autowonder.common.i18n.SystemMessages.render("approval.error.grant_invalid",
                    new Object[0], "Execution approval is missing or no longer valid");
        }
        if (DispatchFailureReason.SDLC_DISABLED.equals(reason)) {
            return "SDLC 流程已禁用，无法启动新的执行";
        }
        if (DispatchFailureReason.WORKSPACE_DELETED.equals(reason)) {
            return "工作空间已删除，无法启动新的执行";
        }
        return "数字员工已下线，无法启动新的执行";
    }

    private void completeScheduledRun(DispatchDO dispatch, boolean success, String summary, String error) {
        if (scheduledTaskRunService != null) {
            scheduledTaskRunService.completeFromDispatch(dispatch, success, summary, error);
        }
    }

    private static <T extends Throwable> T findCause(Throwable failure, Class<T> type) {
        Throwable cursor = failure;
        while (cursor != null) {
            if (type.isInstance(cursor)) {
                return type.cast(cursor);
            }
            cursor = cursor.getCause();
        }
        return null;
    }

    private static boolean isPermanentPackageInputFailure(Throwable failure) {
        BizException businessFailure = findCause(failure, BizException.class);
        if (businessFailure != null
                && (ErrorCode.SCHEDULED_TASK_INVALID_STATE.getCode().equals(businessFailure.getCode())
                || ErrorCode.SDLC_STEP_NOT_FOUND.getCode().equals(businessFailure.getCode())
                || isPermanentPackageInputKey(businessFailure))) {
            return true;
        }
        if (findCause(failure, IllegalArgumentException.class) != null) {
            return true;
        }
        IllegalStateException illegalState = findCause(failure, IllegalStateException.class);
        if (illegalState == null || illegalState.getMessage() == null) {
            return false;
        }
        return illegalState.getMessage().startsWith("bound capability is missing")
                || illegalState.getMessage().startsWith("capability config must be a JSON object")
                || illegalState.getMessage().startsWith("COMMENT_REWORK_CONTEXT_MISSING:");
    }

    private static String packageInputFailureDetail(Throwable failure) {
        BizException businessFailure = findCause(failure, BizException.class);
        if (businessFailure != null && isPermanentPackageInputKey(businessFailure)) {
            return com.aliyun.autowonder.common.i18n.SystemMessages.render(businessFailure.getMessageKey(),
                    businessFailure.getMessageArgs(), rootFailureMessage(failure));
        }
        return rootFailureMessage(failure);
    }

    // Legacy non-keyed BizExceptions carry a null message key, which immutable sets reject on lookup.
    private static boolean isPermanentPackageInputKey(BizException businessFailure) {
        String messageKey = businessFailure.getMessageKey();
        return messageKey != null && PERMANENT_PACKAGE_INPUT_MESSAGE_KEYS.contains(messageKey);
    }

    private static String rootFailureMessage(Throwable failure) {
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        return message == null || message.isBlank()
                ? root.getClass().getSimpleName() : message;
    }

    DispatchDO loadForTenant(long dispatchId) {
        DispatchDO d = dispatchDao.findById(dispatchId);
        if (d == null) {
            throw new BizException(ErrorCode.DISPATCH_NOT_FOUND);
        }
        return d;
    }

    /**
     * Resolves the durable execution subject for an inbound runtime artifact.
     * Runtime frames still contain the historical {@code workitemId} field, so
     * that value must never choose the persistence owner for a scheduled Run.
     */
    public ArtifactOwnerRef artifactOwnerForInbound(long workspaceId, long dispatchId) {
        DispatchDO dispatch = loadInboundRow(workspaceId, dispatchId);
        if (dispatch == null || dispatch.getWorkitemId() == null || dispatch.getWorkitemId() <= 0) {
            return null;
        }
        return new ArtifactOwnerRef(dispatch.executionSourceType(), dispatch.getWorkitemId());
    }

    /**
     * A managed worker may report the terminal artifact delivery diagnostic for its own
     * active dispatch after a restart whose new generation no longer carries a live
     * execution grant. This only gates the runtime delivery projection: it never
     * authorizes results, pauses or uploads, and cancel-requested or otherwise fenced
     * dispatches stay excluded.
     */
    public boolean ownsActiveDispatchForDiagnostic(long workspaceId, long executorId, long dispatchId) {
        DispatchDO dispatch = loadInboundRow(workspaceId, executorId, dispatchId);
        return dispatch != null
                && (DispatchStatus.DISPATCHED.equals(dispatch.getStatus())
                        || DispatchStatus.ACKED.equals(dispatch.getStatus())
                        || DispatchStatus.RUNNING.equals(dispatch.getStatus()))
                && (recoveryService == null || !recoveryService.fenced(dispatch));
    }

    /** DISPATCHED -> ACKED. Idempotent; ignores terminal/foreign-tenant rows. */
    public void onAck(long workspaceId, long dispatchId) {
        log.info("dispatch onAck dispatchId={}", dispatchId);
        DispatchDO d = loadInboundRow(workspaceId, dispatchId);
        if (d == null || DispatchStatus.isTerminal(d.getStatus())) {
            return;
        }
        if (DispatchStatus.DISPATCHED.equals(d.getStatus())) {
            transition(d, DispatchStatus.ACKED, null, null, null, null, null);
        }
    }

    /** ACKED -> RUNNING. Idempotent; no-op once RUNNING. */
    public void onProgress(long workspaceId, long dispatchId) {
        onProgress(workspaceId, dispatchId, null);
    }

    /** ACKED -> RUNNING and persist runtime step/progress signals when provided. */
    public void onProgress(long workspaceId, long dispatchId, JSONObject frame) {
        onProgress(workspaceId, null, dispatchId, frame);
    }

    /** Whether owned progress may trigger queued guidance delivery. Terminal diagnostics are still persisted. */
    public boolean onProgress(long workspaceId, Long executorId, long dispatchId, JSONObject frame) {
        try (ResultCommitActions actions = ResultCommitActions.open()) {
            boolean accepted = tx == null
                    ? ingestProgress(workspaceId, executorId, dispatchId, frame)
                    : Boolean.TRUE.equals(tx.execute(status -> ingestProgress(workspaceId, executorId, dispatchId, frame)));
            actions.committed();
            return accepted;
        }
    }

    private boolean ingestProgress(long workspaceId, Long executorId, long dispatchId, JSONObject frame) {
        log.info("dispatch onProgress dispatchId={} workspaceId={} frameKeys={}",
                dispatchId, workspaceId, frame != null ? frame.keySet() : "null");
        DispatchDO d = loadInboundRow(workspaceId, executorId, dispatchId, tx != null);
        if (d == null) {
            log.info("dispatch onProgress skip dispatchId={} reason=NOT_FOUND", dispatchId);
            return false;
        }
        if (DispatchStatus.isTerminal(d.getStatus())) {
            // The ws result frame can terminalize the row before the runtime's trailing event
            // frames arrive; persist them so the chain keeps the aggregate dispatch.failed, but
            // never transition a terminal row again.
            recordRuntimeEvent(d, frame);
            log.info("dispatch onProgress skip transition dispatchId={} reason={}", dispatchId,
                    "TERMINAL_" + d.getStatus());
            return false;
        }
        recordRuntimeEvent(d, frame);
        if (DispatchStatus.ACKED.equals(d.getStatus()) || DispatchStatus.DISPATCHED.equals(d.getStatus())) {
            if (!transition(d, DispatchStatus.RUNNING, null, null, null, null, null)) {
                return false;
            }
            if (scheduledTaskRunService != null) {
                ResultCommitActions.defer("running:" + dispatchId, () -> scheduledTaskRunService.markRunningFromDispatch(d));
            }
        }
        return DispatchStatus.isPauseable(d.getStatus());
    }

    private void recordRuntimeEvent(DispatchDO d, JSONObject frame) {
        JSONObject detail = extractRuntimeDetail(frame);
        if (detail == null) {
            log.info("dispatch progress skip dispatchId={} agentId={} reason=NULL_DETAIL", d.getId(), d.getAgentId());
            return;
        }
        String eventType = runtimeEventType(detail);
        if (!shouldPersistRuntimeEvent(eventType)) {
            log.info("dispatch progress filtered dispatchId={} agentId={} eventType={} keys={}",
                    d.getId(), d.getAgentId(), eventType, detail.keySet());
            return;
        }
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setTenantId(d.getTenantId());
        event.setWorkitemId(d.getWorkitemId());
        event.setDispatchId(d.getId());
        event.setAgentId(d.getAgentId());
        String runtimeEventId = firstText(detail, "eventId");
        // Runtime sequences restart on another executor; keep replays idempotent within that executor.
        event.setEventId(runtimeEventId == null || d.getExecutorId() == null ? runtimeEventId
                : "runtime:" + d.getExecutorId() + ":"
                + com.aliyun.autowonder.util.MessageDigestUtil.sha256Hex(runtimeEventId));
        event.setSeq(firstLong(detail, "seq"));
        event.setEventType(eventType);
        Long stepId = firstLong(detail, "stepId");
        event.setStepId(stepId);
        String stepKey = firstText(detail, "stepKey", "stepCode", "code", "step");
        // 非数字 stepId（如 root）不能落 BIGINT 列，保留原值到 step_key 供排查与展示。
        if (stepKey == null && stepId == null && detail.get("stepId") != null) {
            String rawStepId = String.valueOf(detail.get("stepId"));
            stepKey = rawStepId.isBlank() ? null : truncateCodePoints(rawStepId, 128);
        }
        event.setStepKey(stepKey);
        event.setStepOrder(firstInt(detail, "stepOrder", "order"));
        event.setStepName(firstText(detail, "stepName", "name", "title"));
        event.setMessage(truncateCodePoints(
                firstText(detail, "message", "summary", "text", "resultSummary", "log"),
                MAX_PROGRESS_TEXT_CHARS));
        event.setError(truncateCodePoints(firstText(detail, "error", "errorMessage"),
                MAX_PROGRESS_TEXT_CHARS));
        event.setDetailJson(detail.toJSONString());
        if (MojibakeDetector.looksLikeMojibake(event.getMessage())
                || MojibakeDetector.looksLikeMojibake(event.getError())) {
            log.warn("dispatch progress mojibake detected dispatchId={} agentId={} workitemId={} eventType={} "
                            + "executor environment may decode subprocess output with the wrong charset",
                    d.getId(), d.getAgentId(), d.getWorkitemId(), eventType);
        }
        event.setEventTime(detail.getDate("eventTime"));
        // 进度事件在结果提交后进入批量缓冲；无提交作用域时保持同步写入，避免测试/直调丢事件。
        if (progressEventBatcher != null
                && ResultCommitActions.defer("runtime-event:" + d.getId(),
                        () -> progressEventBatcher.offer(d, event, () -> publishRuntimeEvent(d, event)))) {
            return;
        }
        runtimeEventDao.insert(event);
        ResultCommitActions.defer("runtime-event:" + d.getId(), () -> publishRuntimeEvent(d, event));
    }

    /** 系统/终态事件写入前冲刷同 dispatch 的缓冲，保证事件顺序与 seq 连续。 */
    private void flushRuntimeEvents(long dispatchId) {
        if (progressEventBatcher != null) {
            progressEventBatcher.flush(dispatchId);
        }
    }

    private void publishRuntimeEvent(DispatchDO d, DispatchRuntimeEventDO event) {
        String eventType = event.getEventType();
        if (liveActivityPublisher != null) {
            // Best-effort realtime fan-out: the event is already durable, so a publish failure must
            // not fail ingestion and make the runtime retry an event that is already recorded.
            try {
                liveActivityPublisher.publish(d, event);
            } catch (RuntimeException e) {
                log.warn("dispatch live activity publish skipped dispatchId={} eventId={}: {}",
                        d.getId(), event.getEventId(), e.getMessage());
            }
        }
        if (scheduledTaskNotificationService != null && d.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN) {
            scheduledTaskNotificationService.runtime(d.getTenantId(), d.getWorkitemId());
        }
        recordAgentAudit(d, "RUNTIME_EVENT", eventType, "runtime.progress",
                new JSONObject()
                        .fluentPut("stepId", event.getStepId())
                        .fluentPut("stepKey", event.getStepKey())
                        .fluentPut("stepOrder", event.getStepOrder())
                        .fluentPut("stepName", event.getStepName())
                        .fluentPut("message", event.getMessage())
                        .fluentPut("error", event.getError()));
        log.info("dispatch progress persisted dispatchId={} agentId={} workitemId={} eventType={} stepOrder={} stepKey={} stepName={}",
                d.getId(), d.getAgentId(), d.getWorkitemId(), eventType,
                event.getStepOrder(), event.getStepKey(), event.getStepName());
    }

    private JSONObject extractRuntimeDetail(JSONObject frame) {
        if (frame == null) {
            return null;
        }
        Object runtimeEvent = frame.get("runtimeEvent");
        if (runtimeEvent instanceof JSONObject json) {
            JSONObject detail = new JSONObject();
            detail.putAll(json);
            return detail;
        }
        Object detailJson = frame.get("detail");
        if (detailJson instanceof JSONObject json) {
            JSONObject detail = new JSONObject();
            detail.putAll(json);
            return detail;
        }
        JSONObject detail = new JSONObject();
        detail.putAll(frame);
        Object log = frame.get("log");
        if (log instanceof String text && text.trim().startsWith("{")) {
            try {
                JSONObject parsed = JSON.parseObject(text);
                if (parsed != null) {
                    detail.putAll(parsed);
                }
            } catch (Exception ignored) {
                // Plain text progress logs are valid, but only structured runtime events drive the UI.
            }
        }
        return detail;
    }

    private boolean shouldPersistRuntimeEvent(String eventType) {
        return isRuntimeEventType(eventType);
    }

    static boolean isRuntimeEventType(String eventType) {
        if (eventType == null || eventType.isBlank()) {
            return false;
        }
        return "context.compact_started".equals(eventType)
                || "context.compact_completed".equals(eventType)
                || eventType.startsWith("step.")
                || eventType.startsWith("workflow.")
                || eventType.startsWith("agent.")
                || "completion_requested".equals(eventType)
                || eventType.startsWith("package.")
                || eventType.startsWith("workspace.")
                || eventType.startsWith("bootstrap.")
                || eventType.startsWith("repo.")
                || eventType.startsWith("artifact.")
                || eventType.startsWith("upload.")
                || eventType.startsWith("dispatch.")
                || eventType.startsWith("runtime.")
                || eventType.startsWith("session.")
                || eventType.startsWith("turn.")
                || eventType.startsWith("llm.")
                || eventType.startsWith("mcp.")
                || eventType.startsWith("cli.")
                || eventType.startsWith("bash.")
                || "operation.timing".equals(eventType)
                || eventType.startsWith("skill.")
                || eventType.startsWith("plugin.")
                || eventType.startsWith("subagent.")
                || eventType.startsWith("task.")
                || eventType.startsWith("sdlc.");
    }

    private String runtimeEventType(JSONObject json) {
        String eventType = firstText(json, "eventType", "event", "resultSummary");
        if (shouldPersistRuntimeEvent(eventType)) {
            return eventType;
        }
        String type = firstText(json, "type");
        if (shouldPersistRuntimeEvent(type)) {
            return type;
        }
        String name = firstText(json, "name");
        return shouldPersistRuntimeEvent(name) ? name : eventType;
    }

    private String firstText(JSONObject json, String... keys) {
        for (String key : keys) {
            Object value = json.get(key);
            if (value instanceof String text && !text.isBlank()) {
                return text;
            }
        }
        return null;
    }

    /** 读取首个可解析为 long 的字段；非数字值（如 stepId=root）返回 null，不让整帧失败。 */
    private Long firstLong(JSONObject json, String... keys) {
        for (String key : keys) {
            Object value = json.get(key);
            if (value == null) {
                continue;
            }
            if (value instanceof Number number) {
                return number.longValue();
            }
            try {
                return Long.valueOf(value.toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    /** 读取首个可解析为 int 的字段；非数字值返回 null，避免进度帧因可选字段回滚。 */
    private Integer firstInt(JSONObject json, String... keys) {
        for (String key : keys) {
            Object value = json.get(key);
            if (value == null) {
                continue;
            }
            if (value instanceof Number number) {
                return number.intValue();
            }
            try {
                return Integer.valueOf(value.toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    /** Called only inside the v2 result transaction, with subject and dispatch locks held. */
    public boolean rejectProtocolResult(long workspaceId, long executorId, long dispatchId, String reason) {
        DispatchDO row = loadInboundRow(workspaceId, executorId, dispatchId);
        if (row == null) return false;
        flushRuntimeEvents(dispatchId);
        if (DispatchStatus.isTerminal(row.getStatus()) && !DispatchStatus.SUCCEEDED.equals(row.getStatus())) return true;
        if (!transition(row, DispatchStatus.FAILED, null, null, null, null, reason)) return false;
        ResultCommitActions.cancel("succeeded:" + dispatchId);
        if (row.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN && !isInteractionDispatch(row))
            completeScheduledRun(row, false, null, reason);
        return true;
    }

    /** Terminal result. Idempotent; returns true when the authenticated owner may be ACKed. */
    public boolean onResult(long workspaceId, long dispatchId, boolean success,
            String resultSummary, String error) {
        return onResult(workspaceId, null, dispatchId, success, resultSummary, error);
    }

    public boolean onResult(long workspaceId, Long executorId, long dispatchId, boolean success,
            String resultSummary, String error) {
        return onResult(workspaceId, executorId, dispatchId, success, resultSummary, error, false);
    }

    public boolean onResult(long workspaceId, Long executorId, long dispatchId, boolean success,
            String resultSummary, String error, boolean workflowChanged) {
        return onResult(workspaceId, executorId, dispatchId, success, resultSummary, error,
                workflowChanged, false);
    }

    public boolean onResult(long workspaceId, Long executorId, long dispatchId, boolean success,
            String resultSummary, String error, boolean workflowChanged,
            boolean explicitHandoff) {
        return onResult(workspaceId, executorId, dispatchId, success, resultSummary, error,
                workflowChanged, explicitHandoff, null);
    }

    public boolean onResult(long workspaceId, Long executorId, long dispatchId, boolean success,
            String resultSummary, String error, boolean workflowChanged,
            boolean explicitHandoff, String failureCategory) {
        log.info("dispatch onResult dispatchId={} success={} failureCategory={}",
                dispatchId, success, failureCategory);
        DispatchDO d = loadInboundRow(workspaceId, executorId, dispatchId);
        if (d == null) {
            return false;
        }
        flushRuntimeEvents(dispatchId);
        if (DispatchStatus.PAUSING.equals(d.getStatus())
                || DispatchStatus.PAUSED.equals(d.getStatus())
                || DispatchStatus.PAUSE_FAILED.equals(d.getStatus())) {
            return false;
        }
        if (DispatchStatus.CANCELED.equals(d.getStatus()) || (recoveryService != null && recoveryService.fenced(d))) return false;
        if (DispatchStatus.isTerminal(d.getStatus())) {
            return reconcileTerminalResult(d, success, explicitHandoff);
        }
        String terminal = success ? DispatchStatus.SUCCEEDED : DispatchStatus.FAILED;
        if (!transition(d, terminal, null, null, null, resultSummary, error)) {
            DispatchDO winner = loadInboundRow(workspaceId, executorId, dispatchId);
            return reconcileTerminalResult(winner, success, explicitHandoff);
        }
		if (success && executorId != null && executorRegistry != null) {
			executorRegistry.markProviderAvailable(executorId);
		}
        JSONObject resultDetail = new JSONObject()
                .fluentPut("success", success)
                .fluentPut("resultSummary", resultSummary)
                .fluentPut("error", error);
        if (failureCategory != null && !failureCategory.isBlank()) {
            resultDetail.fluentPut("failureCategory", failureCategory);
        }
        recordAgentAudit(d, success ? "COMPLETE_DISPATCH" : "FAIL_DISPATCH",
                success ? "dispatch.succeeded" : "dispatch.failed", "runtime.result", resultDetail);
        recordEvolutionTelemetryEvidence(d, success, resultSummary, error);
        // 产物上传在 runtime 轮结束时已完成，成功终态后发布事件让监听者
        //（如对外分享 DispatchShareListener）在数据就绪的前提下执行
        if (success && eventPublisher != null) {
            Runnable publish = () -> eventPublisher.publishEvent(new DispatchSucceededEvent(
                    d.getTenantId(), d.getWorkitemId(), d.getId(), d.getAgentId()));
            if (!ResultCommitActions.defer("succeeded:" + d.getId(), publish)) publish.run();
        }
        if (d.executionSourceType() == ExecutionSourceType.WORKITEM
                && d.getWorkitemId() != null && eventPublisher != null) {
            Runnable refresh = () -> eventPublisher.publishEvent(
                    new com.aliyun.autowonder.workitem.decision.WorkitemDecisionRefreshEvent(
                            d.getTenantId(), d.getWorkitemId(), "DISPATCH_" + terminal));
            if (!ResultCommitActions.defer("decision-refresh:" + d.getId(), refresh)) refresh.run();
        }
        // Run guidance is a detached conversational turn.  It shares the Run
        // owner solely for packaging/audit; it must not advance or terminalize
        // the formal Run state machine.
        if (d.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN
                && isInteractionDispatch(d)) {
            if (d.getAgentId() != null) drainPending(d.getAgentId());
            return true;
        }
        if (d.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN
                && !(success && explicitHandoff)) {
            if (scheduledTaskRunOrchestrator != null) {
                scheduledTaskRunOrchestrator.onDispatchResult(d, success, resultSummary, error);
            } else {
                completeScheduledRun(d, success, resultSummary, error);
            }
            if (d.getAgentId() != null) {
                drainPending(d.getAgentId());
            }
            return true;
        }
        // Detached comment turns report workflow effects through InteractionWorkflowService.
        // They must never drive the formal SDLC directly, otherwise the stale formal step can
        // hand off while a rework plan is pausing it and routing work back to an earlier worker.
        if (isDetachedInteractionDispatch(d)
                || (isInteractionDispatch(d) && !workflowChanged)) {
            if (d.getAgentId() != null) {
                drainPending(d.getAgentId());
            }
            return true;
        }
        // A valid explicit handoff is the downstream transition. It is mutually
        // exclusive with the ordinary next SDLC step; routing both creates two
        // authoritative successors for one terminal dispatch.
        if (success && explicitHandoff) {
            if (d.getAgentId() != null) {
                drainPending(d.getAgentId());
            }
            return true;
        }
        DriveResult next = success
                ? sdlcDriver.onSuccess(workspaceId, d.getWorkitemId(), d.getSdlcStepId())
                : sdlcDriver.onFail(workspaceId, d.getWorkitemId(), d.getSdlcStepId());
        act(d, next);
        if (d.getAgentId() != null) {
            drainPending(d.getAgentId());
        }
        return true;
    }

    private boolean reconcileTerminalResult(DispatchDO dispatch, boolean success, boolean explicitHandoff) {
        if (dispatch == null || !(success ? DispatchStatus.SUCCEEDED : DispatchStatus.FAILED).equals(dispatch.getStatus())
                || (recoveryService != null && recoveryService.fenced(dispatch))) {
            return false;
        }
        if (dispatch.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN
                && !isInteractionDispatch(dispatch)
                && !(success && (explicitHandoff
                    || findHandoffBySource(dispatch.getTenantId(), dispatch.getId()) != null))) {
            // Dispatch is durable before the Run transaction. A retry must finish
            // that transaction using persisted data before acknowledging the result.
            // RunService's terminal CAS makes repeated completion side effects idempotent.
            if (scheduledTaskRunOrchestrator != null) {
                scheduledTaskRunOrchestrator.onDispatchResult(dispatch, success,
                        dispatch.getResultSummary(), dispatch.getError());
            } else {
                completeScheduledRun(dispatch, success, dispatch.getResultSummary(), dispatch.getError());
            }
        }
        return true;
    }

    private void recordEvolutionTelemetryEvidence(DispatchDO d, boolean success,
                                                  String resultSummary, String error) {
        if (telemetryEvidenceService == null) {
            return;
        }
        long dispatchId = d.getId();
        long workspaceId = d.getTenantId();
        Long agentId = d.getAgentId();
        Runnable ingest = () -> {
            long started = System.nanoTime();
            try {
                telemetryEvidenceService.ingestDispatch(dispatchId, success, resultSummary, error,
                        workspaceId, SYSTEM_USER_ID);
            } catch (RuntimeException e) {
                log.warn("evolution telemetry evidence ingestion failed dispatchId={} agentId={} reason={}",
                        dispatchId, agentId, e.getMessage());
            } finally {
                log.info("dispatch result telemetry finished dispatchId={} elapsedMs={}", dispatchId,
                        java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
            }
        };
        // Best-effort, idempotent statistics must not hold the result's dispatch/workitem locks.
        if (!ResultCommitActions.deferAsync("telemetry:" + dispatchId, ingest)) ingest.run();
    }

    public static boolean isExecutorFailureCategory(String failureCategory) {
        return failureCategory != null && EXECUTOR_FAILURE_CATEGORIES.contains(failureCategory);
    }

    /** 准备阶段瞬时失败判定：永久性错误不重试；否则类别优先、error 文本特征兜底。 */
    public static boolean shouldRetryPrepareFailure(String failureCategory, String error) {
        boolean categoryHit = failureCategory != null && PREPARE_FAILURE_CATEGORY.equals(failureCategory.trim());
        String normalized = error == null ? "" : error.toLowerCase(Locale.ROOT);
        if (!categoryHit && (normalized.isBlank()
                || PREPARE_FAILURE_MARKERS.stream().noneMatch(normalized::contains))) {
            return false;
        }
        return PERMANENT_PREPARE_ERRORS.stream().noneMatch(normalized::contains);
    }

    /**
     * Runtime 0.3.48 classified an existing-but-unreadable Qoder transcript as a retryable
     * provider 5xx because a path/UUID fragment looked like an HTTP 5xx status. The explicit
     * structured signature is authoritative: recover through the bounded session-recovery
     * budget instead of unbounded provider failover.
     *
     * <p>Older runtimes make the same mistake when Qoder refuses session/fork for a source
     * conversation that no longer exists (account switch / quota change): the response is a
     * generic code=500 "No conversation to branch." and the "500" lands in provider_server_error.
     * The wording is stable, so it is normalized the same way; runtimes that already recognize
     * the signature never report this category. Anything else keeps the reported category.
     */
    public static String effectiveFailureCategory(String failureCategory, String error) {
        if (isExecutorFailureCategory(failureCategory) && error != null) {
            String lower = error.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains(QODER_SESSION_RELOCATION_SIGNATURE)
                    || lower.contains(QODER_SESSION_INVALID_SIGNATURE)) {
                return "runtime_recovery";
            }
        }
        // Older runtimes reported a set_model rejection as agent_error.unknown. The explicit
        // model/catalog signature is authoritative, so it becomes a failover category instead
        // of consuming every business retry round. Specific reported categories are kept.
        return DispatchFailureClassifier.effectiveCategory(failureCategory, error);
    }

    /**
     * Treat a provider/account failure as executor infrastructure failover, not as an SDLC failure.
     * The same dispatch and step attempt are returned to PENDING so business retry budgets are untouched.
     * Both failover classes are bounded: session recovery stops after one attempt, and provider-class
     * failover stops after {@link #MAX_PROVIDER_FAILOVERS} so a dead session or an exhausted quota
     * cannot requeue the dispatch forever.
     */
    public boolean onExecutorUnavailableResult(long workspaceId, long executorId, long dispatchId,
            String failureCategory, String error, long committedRecoveryFailures,
            long committedProviderFailovers) {
        if (!isExecutorFailureCategory(failureCategory) || executorRegistry == null) {
            return false;
        }
        DispatchDO current = loadInboundRow(workspaceId, executorId, dispatchId);
        if (current == null) {
            return false;
        }
        if (!ResultCommitActions.defer("provider-failure:" + executorId,
                () -> executorRegistry.markProviderUnavailable(executorId, failureCategory)))
            executorRegistry.markProviderUnavailable(executorId, failureCategory);
        if ("runtime_recovery".equals(failureCategory)
                && committedRecoveryFailures >= MAX_SESSION_RECOVERY_FAILOVERS) {
            String reason = "SESSION_RECOVERY_EXHAUSTED: " + error;
            log.error("provider session recovery exhausted dispatchId={} executorId={}",
                    dispatchId, executorId);
            failAndDrive(current, reason);
            return true;
        }
        if (!"runtime_recovery".equals(failureCategory)
                && committedProviderFailovers >= MAX_PROVIDER_FAILOVERS) {
            String reason = "PROVIDER_FAILOVER_EXHAUSTED: " + error;
            log.error("provider failover exhausted dispatchId={} executorId={} category={}",
                    dispatchId, executorId, failureCategory);
            failAndDrive(current, reason);
            return true;
        }
        for (int retry = 0; retry < 3; retry++) {
            if (DispatchStatus.isTerminal(current.getStatus())) {
                return true;
            }
            if (!Long.valueOf(executorId).equals(current.getExecutorId())) {
                return true;
            }
            if (DispatchStatus.PAUSING.equals(current.getStatus())
                    || DispatchStatus.PAUSED.equals(current.getStatus())
                    || DispatchStatus.PAUSE_FAILED.equals(current.getStatus())) {
                return false;
            }
            int rows = dispatchDao.returnOwnedActiveToPending(current.getId(), workspaceId, executorId,
                    current.getVersion(), SYSTEM_USER_ID);
            if (rows == 1) {
                recordExecutorFailoverEvent(current, executorId, failureCategory, error);
                log.warn("executor provider unavailable; dispatch requeued dispatchId={} executorId={} category={}",
                        dispatchId, executorId, failureCategory);
                recordAgentAudit(current, "FAILOVER_DISPATCH", "dispatch.executor_failover",
                        "runtime.result", new JSONObject()
                                .fluentPut("executorId", executorId)
                                .fluentPut("failureCategory", failureCategory)
                                .fluentPut("error", error));
                return true;
            }
            current = dispatchDao.findById(dispatchId);
            if (current == null || current.getTenantId() != workspaceId) {
                return false;
            }
        }
        return false;
    }

    /**
     * Persists the structured reason of a rejected handoff as a runtime event so the delivery
     * progress read model can explain the failure in the viewer's language.
     */
    public void recordHandoffRejection(long workspaceId, long dispatchId, HandoffFailureDetail detail) {
        if (detail == null) return;
        DispatchDO dispatch = dispatchDao.findById(dispatchId);
        if (dispatch == null || !Long.valueOf(workspaceId).equals(dispatch.getTenantId())) return;
        String message = HandoffFailureMessages.render(detail);
        long lastSeq = runtimeEventDao.listByDispatch(workspaceId, dispatchId).stream()
                .map(DispatchRuntimeEventDO::getSeq).filter(java.util.Objects::nonNull)
                .mapToLong(Long::longValue).max().orElse(0L);
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setTenantId(workspaceId);
        event.setWorkitemId(dispatch.getWorkitemId());
        event.setDispatchId(dispatchId);
        event.setAgentId(dispatch.getAgentId());
        event.setStepId(dispatch.getSdlcStepId());
        event.setEventId("dispatch:" + dispatchId + ":handoff-rejected:" + detail.reasonCode());
        event.setEventType(HandoffFailureDetail.EVENT_TYPE);
        event.setSeq(lastSeq + 1);
        event.setMessage(truncateCodePoints(
                message == null ? "handoff rejected: " + detail.reasonCode() : message,
                MAX_PROGRESS_TEXT_CHARS));
        event.setError(truncateCodePoints("HANDOFF_" + detail.reasonCode(), MAX_PROGRESS_TEXT_CHARS));
        event.setDetailJson(detail.toJson().toJSONString());
        event.setEventTime(new java.util.Date());
        runtimeEventDao.insert(event);
    }

    /** 准备阶段瞬时失败：重新排队或新建 attempt 行自动重试；不消耗业务重试预算、不标记执行器不可用。 */
    public DispatchRecoveryService.PrepareRetryOutcome onPrepareFailure(long workspaceId, Long executorId,
            long dispatchId, String error) {
        DispatchDO current = loadInboundRow(workspaceId, executorId, dispatchId);
        if (current == null || recoveryService == null
                || DispatchStatus.isTerminal(current.getStatus())
                || DispatchStatus.PAUSING.equals(current.getStatus())
                || DispatchStatus.PAUSED.equals(current.getStatus())
                || DispatchStatus.PAUSE_FAILED.equals(current.getStatus())) {
            return DispatchRecoveryService.PrepareRetryOutcome.REJECTED;
        }
        DispatchRecoveryService.PrepareRetry retry = recoveryService.retryPrepareFailure(current, error);
        if (retry.outcome() == DispatchRecoveryService.PrepareRetryOutcome.RETRIED) {
            recordPrepareRetryEvent(current, executorId, error, retry.attempt(), retry.maxAttempts());
        }
        return retry.outcome();
    }

    void recordRuntimeRecoveryEvent(DispatchDO source, DispatchDO replacement) {
        flushRuntimeEvents(source.getId());
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setTenantId(source.getTenantId());
        event.setWorkitemId(source.getWorkitemId());
        event.setDispatchId(source.getId());
        event.setAgentId(source.getAgentId());
        event.setStepId(source.getSdlcStepId());
        event.setEventId("dispatch:" + source.getId() + ":runtime-recovery:" + replacement.getId());
        event.setEventType("dispatch.runtime_recovery");
        // This is the final event of the fenced source, not a new runtime stream.
        // Give polling clients a cursor beyond all accepted source events.
        long lastSeq = runtimeEventDao.listByDispatch(source.getTenantId(), source.getId()).stream()
                .map(DispatchRuntimeEventDO::getSeq).filter(java.util.Objects::nonNull)
                .mapToLong(Long::longValue).max().orElse(0L);
        event.setSeq(lastSeq + 1);
        event.setMessage(com.aliyun.autowonder.common.i18n.SystemMessages.render(
                "dispatch.runtime_recovery.queued", new Object[]{replacement.getId()},
                "Execution interrupted; automatic recovery queued"));
        event.setDetailJson(new JSONObject()
                .fluentPut("recoveredDispatchId", replacement.getId())
                .fluentPut("reason", "RUNTIME_INVENTORY_LOST")
                .fluentPut("retrying", true).toJSONString());
        event.setEventTime(new java.util.Date());
        runtimeEventDao.insert(event);
        if (liveActivityPublisher != null) {
            try {
                liveActivityPublisher.publish(source, event);
            } catch (RuntimeException e) {
                log.warn("runtime recovery activity publish failed dispatchId={}", source.getId(), e);
            }
        }
    }

    private void recordExecutorFailoverEvent(DispatchDO dispatch, long executorId,
            String failureCategory, String error) {
        flushRuntimeEvents(dispatch.getId());
        String detailError = "Runtime " + executorId + " · " + failureCategory
                + (error == null || error.isBlank() ? "" : " · " + error);
        JSONObject detail = new JSONObject()
                .fluentPut("executorId", executorId)
                .fluentPut("failureCategory", failureCategory)
                .fluentPut("failureScope", "EXECUTOR")
                .fluentPut("error", error)
                .fluentPut("retrying", true);
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setTenantId(dispatch.getTenantId());
        event.setWorkitemId(dispatch.getWorkitemId());
        event.setDispatchId(dispatch.getId());
        event.setAgentId(dispatch.getAgentId());
        event.setEventId("dispatch:" + dispatch.getId() + ":executor-failover:" + dispatch.getVersion());
        event.setEventType("dispatch.executor_failover");
        event.setStepId(dispatch.getSdlcStepId());
        event.setMessage("Runtime " + executorId + " 执行失败，正在切换其他在线 Runtime");
        event.setError(truncateCodePoints(detailError, MAX_PROGRESS_TEXT_CHARS));
        event.setDetailJson(detail.toJSONString());
        event.setEventTime(new java.util.Date());
        runtimeEventDao.insert(event);
        if (scheduledTaskNotificationService != null && dispatch.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN) {
            scheduledTaskNotificationService.runtime(dispatch.getTenantId(), dispatch.getWorkitemId());
        }
    }

    private void recordPrepareRetryEvent(DispatchDO dispatch, Long executorId, String error,
            int attempt, int maxAttempts) {
        flushRuntimeEvents(dispatch.getId());
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setTenantId(dispatch.getTenantId());
        event.setWorkitemId(dispatch.getWorkitemId());
        event.setDispatchId(dispatch.getId());
        event.setAgentId(dispatch.getAgentId());
        event.setEventId("dispatch:" + dispatch.getId() + ":prepare-retry:" + dispatch.getVersion());
        event.setEventType("dispatch.prepare_retry");
        event.setStepId(dispatch.getSdlcStepId());
        event.setMessage(com.aliyun.autowonder.common.i18n.SystemMessages.render(
                "dispatch.prepare_retry.retrying", new Object[]{attempt, maxAttempts},
                "Environment preparation failed; retrying automatically (" + attempt + "/" + maxAttempts + ")"));
        event.setError(truncateCodePoints(error, MAX_PROGRESS_TEXT_CHARS));
        event.setDetailJson(new JSONObject()
                .fluentPut("executorId", executorId)
                .fluentPut("failureScope", "EXECUTOR")
                .fluentPut("attempt", attempt)
                .fluentPut("maxAttempts", maxAttempts)
                .fluentPut("error", error)
                .fluentPut("retrying", true).toJSONString());
        event.setEventTime(new java.util.Date());
        runtimeEventDao.insert(event);
    }

    public boolean isInteractionDispatch(DispatchDO dispatch) {
        return isInteractionDispatchValue(dispatch);
    }

    /** Static form for read-model/helper code; the instance method stays mock-friendly. */
    public static boolean isInteractionDispatchValue(DispatchDO dispatch) {
        return dispatch != null && ("COMMENT_INTERACTION".equals(dispatch.getResumeMode())
                || "SIDE_INTERACTION".equals(dispatch.getResumeMode())
                || "CANONICAL_INTERACTION".equals(dispatch.getResumeMode()));
    }

    private static boolean isDetachedInteractionDispatch(DispatchDO dispatch) {
        return dispatch != null && ("SIDE_INTERACTION".equals(dispatch.getResumeMode())
                || "CANONICAL_INTERACTION".equals(dispatch.getResumeMode()));
    }

    private static String truncateCodePoints(String value, int maxCodePoints) {
        if (value == null || value.codePointCount(0, value.length()) <= maxCodePoints) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints));
    }

    private void recordAgentAudit(DispatchDO d, String action, String eventType,
            String triggerSource, JSONObject detail) {
        if (auditLogService == null || d == null) {
            return;
        }
        AuditLogRecord record = new AuditLogRecord();
        record.setTenantId(d.getTenantId());
        record.setActorId(d.getAgentId());
        record.setActorType("AGENT");
        record.setModule("DISPATCH");
        record.setAction(action);
        record.setTargetType("dispatch");
        record.setTargetId(d.getId());
        record.setTriggerType("EVENT");
        record.setTriggerSource(triggerSource);
        record.setEventType(eventType);
        record.detail("workitemId", d.getWorkitemId())
                .detail("sdlcStepId", d.getSdlcStepId());
        if (detail != null) {
            detail.forEach(record::detail);
        }
        auditLogService.record(record);
    }

    /** Interpret a DriveResult from the SDLC driver. */
    private void act(DispatchDO current, DriveResult next) {
        log.info("dispatch drive dispatchId={} action={}", current.getId(), next.getKind());
        switch (next.getKind()) {
            case ENQUEUE:
                DispatchDO created = enqueue(current.getTenantId(), current.getWorkitemId(),
                        next.getNextStepId(), next.getNextAgentId(), 1, SYSTEM_USER_ID);
                runPending(created.getId());
                break;
            case RETRY:
                retry(current, next.getMaxAttempts());
                break;
            case STOP:
            default:
                // nothing to do
        }
    }

    private DispatchDO loadInboundRow(long workspaceId, long dispatchId) {
        return loadInboundRow(workspaceId, null, dispatchId);
    }

    private DispatchDO loadInboundRow(long workspaceId, Long executorId, long dispatchId) {
        return loadInboundRow(workspaceId, executorId, dispatchId, false);
    }

    private DispatchDO loadInboundRow(long workspaceId, Long executorId, long dispatchId, boolean lock) {
        DispatchDO d = lock ? dispatchDao.findByIdForUpdate(workspaceId, dispatchId) : dispatchDao.findById(dispatchId);
        if (d == null || workspaceId != d.getTenantId()
                || (executorId != null && !executorId.equals(d.getExecutorId()))) {
            return null;
        }
        if (workflowSnapshots != null && workflowSnapshots.fenced(d)) return null;
        return d;
    }

    public boolean onBusy(long workspaceId, long executorId, long dispatchId) {
        if(executionOwnership!=null && executionOwnership.isManagedBinding(workspaceId,executorId)
                && !executionOwnership.lockAcceptedStopForCommit(workspaceId,dispatchId,null)) return false;
        DispatchDO d = loadInboundRow(workspaceId, executorId, dispatchId);
        if (d == null || !DispatchStatus.DISPATCHED.equals(d.getStatus())) {
            return false;
        }
        int rows = dispatchDao.returnDispatchedToPending(d.getId(), workspaceId, executorId,
                d.getVersion(), SYSTEM_USER_ID);
        if (rows == 1) {
            if (recoveryService != null) {
                recoveryService.waiting(d, DispatchWaitingReason.EXECUTOR_AT_CAPACITY.name(), 2_000L);
            }
            log.info("dispatch returned to pending dispatchId={} executorId={} reason=AT_CAPACITY",
                    dispatchId, executorId);
            return true;
        }
        return false;
    }

    public boolean returnPackagingToPending(long workspaceId, long dispatchId) {
        DispatchDO d = loadInboundRow(workspaceId, dispatchId);
        if (d == null || !DispatchStatus.PACKAGING.equals(d.getStatus())) {
            return false;
        }
        int rows = dispatchDao.returnPackagingToPending(
                d.getId(), workspaceId, d.getVersion(), SYSTEM_USER_ID);
        if (rows == 1) {
            log.info("dispatch packaging returned to pending dispatchId={}", dispatchId);
            return true;
        }
        return false;
    }

    public void recordRunningDispatches(long executorId, java.util.List<Long> dispatchIds) {
        if (executorRegistry != null) {
            executorRegistry.updateRunningDispatches(executorId, dispatchIds);
        }
    }

    /** Database renewal may wait on a result transaction; inventory publication must happen first. */
    private ExecutionOwnershipService executionOwnership;
    @Autowired public void setExecutionOwnership(ExecutionOwnershipService value) { executionOwnership=value; }
    /** One heartbeat may report up to the inventory limit; bound each UPDATE's placeholder list. */
    private static final int LEASE_TOUCH_BATCH = 500;
    public void renewActiveLeases(long workspaceId, long executorId, java.util.List<Long> dispatchIds) {
        if(executionOwnership!=null && executionOwnership.isManagedBinding(workspaceId,executorId)) return;
        if (dispatchIds == null || dispatchIds.isEmpty()) {
            return;
        }
        java.util.List<Long> owned = new java.util.ArrayList<>(
                new java.util.LinkedHashSet<>(dispatchIds));
        // The reported inventory is already bounded by max(50, capacity); never renew fewer than it.
        int limit = Math.max(50, executorCapacity(executorId));
        if (owned.size() > limit) {
            owned = new java.util.ArrayList<>(owned.subList(0, limit));
        }
        for (int from = 0; from < owned.size(); from += LEASE_TOUCH_BATCH) {
            dispatchDao.touchOwnedActive(workspaceId, executorId,
                    new java.util.ArrayList<>(owned.subList(from, Math.min(from + LEASE_TOUCH_BATCH, owned.size()))));
        }
    }

    private int executorCapacity(long executorId) {
        if (executorRegistry == null) {
            return 50;
        }
        return executorRegistry.currentDispatchSnapshot(executorId)
                .map(snapshot -> snapshot.capacity()).orElse(50);
    }

    /** Re-enqueue the same (workitem, step) at the next business attempt while budget remains; else hand to human. */
    void retry(DispatchDO failed, int maxAttempts) {
        int nextAttempt = nextBusinessAttempt(failed);
        log.info("dispatch retry dispatchId={} attempt={}/{}", failed.getId(), nextAttempt, maxAttempts);
        if (nextAttempt > maxAttempts) {
            // budget exhausted -> human handoff via the fail branch (no retry action returned)
            sdlcDriver.onFail(failed.getTenantId(), failed.getWorkitemId(), failed.getSdlcStepId());
            return;
        }
        if (availabilityService != null) {
            try {
                availabilityService.requireStartable(failed.getTenantId(), failed.getAgentId(),
                        executionSdlcId(failed));
            } catch (BizException unavailable) {
                // Management rejection is permanent for this attempt: never consume the retry
                // budget with a new row and never loop automatically.
                log.info("dispatch retry rejected by management state dispatchId={} agentId={} reason={}",
                        failed.getId(), failed.getAgentId(),
                        ExecutionAvailabilityService.failureReason(unavailable));
                return;
            }
        }
        DispatchDO retryRow = enqueue(failed.getTenantId(), failed.getWorkitemId(),
                failed.getSdlcStepId(), failed.getAgentId(), nextAttempt, SYSTEM_USER_ID);
        runPending(retryRow.getId());
    }

    /** 业务重试只统计标准业务键；prepare/continue 等平台链不占业务 attempt 预算。 */
    private int nextBusinessAttempt(DispatchDO failed) {
        Integer maxAttempt = null;
        List<DispatchDO> rows = dispatchDao.listByWorkitem(failed.getTenantId(), failed.getWorkitemId());
        if (rows != null) {
            for (DispatchDO row : rows) {
                if (!Objects.equals(row.getSdlcStepId(), failed.getSdlcStepId())) continue;
                String key = row.getIdempotencyKey();
                // 标准业务键是 <workitem>:<step>:<attempt> 或其 WORKITEM: 前缀别名。
                if (key == null || !key.matches("(?:WORKITEM:)?\\d+:\\d+:\\d+")) continue;
                int attempt = row.getAttempt() == null ? 0 : row.getAttempt();
                if (maxAttempt == null || attempt > maxAttempt) maxAttempt = attempt;
            }
        }
        return (maxAttempt == null ? (failed.getAttempt() == null ? 0 : failed.getAttempt()) : maxAttempt) + 1;
    }

    /** Executor deadline exceeded: terminate as TIMEOUT and drive the fail branch. */
    public void onTimeout(long workspaceId, long dispatchId) {
        log.info("dispatch onTimeout dispatchId={}", dispatchId);
        DispatchDO d = loadInboundRow(workspaceId, dispatchId);
        if (d == null || DispatchStatus.isTerminal(d.getStatus())) {
            return;
        }
        if (!DispatchStatus.ACKED.equals(d.getStatus())
                && !DispatchStatus.RUNNING.equals(d.getStatus())) {
            log.info("dispatch timeout ignored before executor ack dispatchId={} status={}",
                    dispatchId, d.getStatus());
            return;
        }
        if (!transition(d, DispatchStatus.TIMEOUT, null, null, null, null, DispatchFailureReason.TIMEOUT)) {
            return;
        }
        if (!isInteractionDispatch(d)) {
            if (d.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN)
                completeScheduledRun(d, false, null, DispatchFailureReason.TIMEOUT);
            else sdlcDriver.onFail(workspaceId, d.getWorkitemId(), d.getSdlcStepId());
        }
        if (d.executionSourceType() == ExecutionSourceType.WORKITEM
                && d.getWorkitemId() != null && eventPublisher != null) {
            eventPublisher.publishEvent(
                    new com.aliyun.autowonder.workitem.decision.WorkitemDecisionRefreshEvent(
                            d.getTenantId(), d.getWorkitemId(), "DISPATCH_TIMEOUT"));
        }
        if (d.getAgentId() != null) {
            drainPending(d.getAgentId());
        }
    }
}
