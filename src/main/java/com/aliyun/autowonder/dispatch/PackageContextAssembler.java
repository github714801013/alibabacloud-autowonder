package com.aliyun.autowonder.dispatch;

import com.aliyun.autowonder.json.JSONArray;
import com.aliyun.autowonder.agent.*;
import com.aliyun.autowonder.artifact.ArtifactDO;
import com.aliyun.autowonder.artifact.ArtifactDao;
import com.aliyun.autowonder.artifact.RequirementDocumentService;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.repo.RepoDO;
import com.aliyun.autowonder.repo.RepoDao;
import com.aliyun.autowonder.repo.RepoNameValidator;
import com.aliyun.autowonder.repo.RepoRelationDO;
import com.aliyun.autowonder.repo.RepoRelationDao;
import com.aliyun.autowonder.skill.SkillDO;
import com.aliyun.autowonder.skill.SkillDao;
import com.aliyun.autowonder.clarification.ClarificationDO;
import com.aliyun.autowonder.clarification.ClarificationDao;
import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.json.JSONObject;
import com.aliyun.autowonder.executor.ExecutorDO;
import com.aliyun.autowonder.executor.ExecutorDao;
import com.aliyun.autowonder.executor.ExecutorLaunchConfigService;
import com.aliyun.autowonder.memory.MemoryDO;
import com.aliyun.autowonder.memory.MemoryDao;
import com.aliyun.autowonder.guidance.GuidanceDO;
import com.aliyun.autowonder.guidance.GuidanceDao;
import com.aliyun.autowonder.sdlc.SdlcStepDO;
import com.aliyun.autowonder.sdlc.SdlcStepDao;
import com.aliyun.autowonder.statemachine.StatusNodeDO;
import com.aliyun.autowonder.statemachine.StatusNodeDao;
import com.aliyun.autowonder.squad.SquadMemberDO;
import com.aliyun.autowonder.squad.SquadMemberDao;
import com.aliyun.autowonder.taskpackage.PackageContext;
import com.aliyun.autowonder.taskpackage.TaskArtifactRef;
import com.aliyun.autowonder.taskpackage.TaskComment;
import com.aliyun.autowonder.taskpackage.TeammateOutput;
import com.aliyun.autowonder.user.UserDO;
import com.aliyun.autowonder.user.UserDao;
import com.aliyun.autowonder.workspace.WorkspaceMemberDO;
import com.aliyun.autowonder.workspace.WorkspaceMemberDao;
import com.aliyun.autowonder.workitem.WorkitemDO;
import com.aliyun.autowonder.workitem.WorkitemDao;
import com.aliyun.autowonder.workitem.WorkitemCommentDO;
import com.aliyun.autowonder.workitem.WorkitemCommentDao;
import com.aliyun.autowonder.dispatch.subject.ExecutionSubject;
import com.aliyun.autowonder.dispatch.subject.ExecutionSubjectProvider;
import com.aliyun.autowonder.dispatch.subject.ExecutionSubjectRegistry;
import com.aliyun.autowonder.dispatch.subject.WorkitemExecutionSubjectProvider;
import com.aliyun.autowonder.scheduledtask.ScheduledRunExecutionSubjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Freezes a PackageContext from a dispatch + its online agent version.
 * Runs on a background thread (no tenant context) → every fetched row is
 * tenant-guarded against the dispatch's tenantId before use.
 */
@Component
public class PackageContextAssembler {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DispatchWorkflowSnapshotStore workflowSnapshots;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DeliveryExternalOperationService externalOperations;

    private static final Logger log = LoggerFactory.getLogger(PackageContextAssembler.class);
    private final WorkitemDao workitemDao;
    private final ClarificationDao clarificationDao;
    private final WorkitemCommentDao commentDao;
    private final GuidanceDao guidanceDao;
    private final SdlcStepDao stepDao;
    private final AgentRepoPermDao repoPermDao;
    private final AgentSkillDao skillDao;
    private final SkillDao skillCatalogDao;
    private final AgentMemoryRefDao memoryRefDao;
    private final MemoryDao memoryDao;
    private final DispatchDao dispatchDao;
    private final ArtifactDao artifactDao;
    private final SquadMemberDao squadMemberDao;
    private final AgentDao agentDao;
    private final AgentVersionDao agentVersionDao;
    private final UserDao userDao;
    private final WorkspaceMemberDao workspaceMemberDao;
    private final RepoDao repoDao;
    private final RepoRelationDao repoRelationDao;
    private final StatusNodeDao statusNodeDao;
    private final DispatchCheckpointService checkpointService;
    private ExecutionSubjectRegistry subjectRegistry;
    private ExecutorDao executorDao;

    /**
     * Optional so the many existing constructor call sites and non-Spring test composition are
     * unaffected. When absent, PRD-driven packaging is simply not attempted and every workitem
     * keeps its original delivery path.
     */
    @Autowired(required = false)
    private com.aliyun.autowonder.prd.PrdDeliveryFreezeService prdDeliveryFreezeService;

    @Autowired
    public PackageContextAssembler(WorkitemDao workitemDao, ClarificationDao clarificationDao,
            WorkitemCommentDao commentDao, GuidanceDao guidanceDao,
            SdlcStepDao stepDao, AgentRepoPermDao repoPermDao, AgentSkillDao skillDao,
            SkillDao skillCatalogDao,
            AgentMemoryRefDao memoryRefDao, MemoryDao memoryDao, DispatchDao dispatchDao,
            ArtifactDao artifactDao, SquadMemberDao squadMemberDao, AgentDao agentDao,
            AgentVersionDao agentVersionDao, UserDao userDao, WorkspaceMemberDao workspaceMemberDao, RepoDao repoDao,
            RepoRelationDao repoRelationDao,
            StatusNodeDao statusNodeDao, DispatchCheckpointService checkpointService,
            ScheduledRunExecutionSubjectProvider scheduledRunProvider) {
        this(workitemDao, clarificationDao, commentDao, guidanceDao, stepDao, repoPermDao,
                skillDao, skillCatalogDao, memoryRefDao, memoryDao, dispatchDao, artifactDao,
                squadMemberDao, agentDao, agentVersionDao, userDao, workspaceMemberDao, repoDao, repoRelationDao,
                statusNodeDao, checkpointService);
        this.subjectRegistry = new ExecutionSubjectRegistry(List.of(
                new WorkitemExecutionSubjectProvider(workitemDao, this), scheduledRunProvider));
    }

    public PackageContextAssembler(WorkitemDao workitemDao, ClarificationDao clarificationDao,
            WorkitemCommentDao commentDao, GuidanceDao guidanceDao,
            SdlcStepDao stepDao, AgentRepoPermDao repoPermDao, AgentSkillDao skillDao,
            SkillDao skillCatalogDao,
            AgentMemoryRefDao memoryRefDao, MemoryDao memoryDao, DispatchDao dispatchDao,
            ArtifactDao artifactDao, SquadMemberDao squadMemberDao, AgentDao agentDao,
            AgentVersionDao agentVersionDao, UserDao userDao, WorkspaceMemberDao workspaceMemberDao, RepoDao repoDao,
            RepoRelationDao repoRelationDao,
            StatusNodeDao statusNodeDao, DispatchCheckpointService checkpointService) {
        this.workitemDao = workitemDao;
        this.clarificationDao = clarificationDao;
        this.commentDao = commentDao;
        this.guidanceDao = guidanceDao;
        this.stepDao = stepDao;
        this.repoPermDao = repoPermDao;
        this.skillDao = skillDao;
        this.skillCatalogDao = skillCatalogDao;
        this.memoryRefDao = memoryRefDao;
        this.memoryDao = memoryDao;
        this.dispatchDao = dispatchDao;
        this.artifactDao = artifactDao;
        this.squadMemberDao = squadMemberDao;
        this.agentDao = agentDao;
        this.agentVersionDao = agentVersionDao;
        this.userDao = userDao;
        this.workspaceMemberDao = workspaceMemberDao;
        this.repoDao = repoDao;
        this.repoRelationDao = repoRelationDao;
        this.statusNodeDao = statusNodeDao;
        this.checkpointService = checkpointService;
        this.subjectRegistry = new ExecutionSubjectRegistry(List.of(
                new WorkitemExecutionSubjectProvider(workitemDao, this)));
    }

    /** Focused constructor for registry contract tests and non-Spring composition. */
    public PackageContextAssembler(ExecutionSubjectRegistry subjectRegistry) {
        this.workitemDao = null;
        this.clarificationDao = null;
        this.commentDao = null;
        this.guidanceDao = null;
        this.stepDao = null;
        this.repoPermDao = null;
        this.skillDao = null;
        this.skillCatalogDao = null;
        this.memoryRefDao = null;
        this.memoryDao = null;
        this.dispatchDao = null;
        this.artifactDao = null;
        this.squadMemberDao = null;
        this.agentDao = null;
        this.agentVersionDao = null;
        this.userDao = null;
        this.workspaceMemberDao = null;
        this.repoDao = null;
        this.repoRelationDao = null;
        this.statusNodeDao = null;
        this.checkpointService = null;
        this.subjectRegistry = java.util.Objects.requireNonNull(subjectRegistry, "subjectRegistry");
    }

    private com.aliyun.autowonder.approval.ApprovalService approvalService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setApprovalService(com.aliyun.autowonder.approval.ApprovalService value) {
        this.approvalService = value;
    }

    public PackageContext assemble(DispatchDO dispatch, AgentVersionDO version) {
        if (approvalService != null && dispatch.executionSourceType() == ExecutionSourceType.WORKITEM) {
            return approvalService.withApprovedPackagingInputs(dispatch, () -> assembleSubject(dispatch, version));
        }
        return assembleSubject(dispatch, version);
    }

    private PackageContext assembleSubject(DispatchDO dispatch, AgentVersionDO version) {
        ExecutionSubjectProvider provider = subjectRegistry.require(dispatch);
        ExecutionSubject subject = provider.load(dispatch.getTenantId(), dispatch.getWorkitemId());
        PackageContext context = provider.assemble(dispatch, subject, version);
        context.setMcpBaseUrl(resolveMcpBaseUrl(dispatch));
        return context;
    }

    /** 执行器级平台地址覆盖只影响任务包内的平台 MCP 地址；未配置时由 TaskPackager 回退全局地址。 */
    private String resolveMcpBaseUrl(DispatchDO dispatch) {
        if (executorDao == null || dispatch.getExecutorId() == null) {
            return null;
        }
        ExecutorDO executor = executorDao.findById(dispatch.getExecutorId());
        if (executor == null || executor.getTenantId() == null
                || !executor.getTenantId().equals(dispatch.getTenantId())) {
            return null;
        }
        String base = ExecutorLaunchConfigService.parse(executor.getLaunchConfig()).serverBaseUrl;
        return base == null || base.isBlank() ? null : base.trim();
    }

    /** Spring 注入；直接用构造器组合（测试、非 Spring 环境）时保持 null 并回退全局地址。 */
    @Autowired(required = false)
    public void setExecutorDao(ExecutorDao executorDao) {
        this.executorDao = executorDao;
    }

    /** Existing Workitem assembler retained as the adapter's compatibility implementation. */
    public PackageContext assembleWorkitem(DispatchDO dispatch, AgentVersionDO version) {        return assembleWorkitem(dispatch, version, workitemDao.findById(dispatch.getWorkitemId()));
    }

    public PackageContext assembleWorkitem(DispatchDO dispatch, AgentVersionDO version, WorkitemDO loadedWorkitem) {
        log.info("package assemble dispatchId={} workitemId={} agentId={}", dispatch.getId(), dispatch.getWorkitemId(), dispatch.getAgentId());
        long tenantId = dispatch.getTenantId();
        PackageContext ctx = new PackageContext();
        ctx.setTenantId(tenantId);
        ctx.setDispatchId(dispatch.getId());
        ctx.setWorkitemId(dispatch.getWorkitemId());
        ctx.setAgentId(dispatch.getAgentId());
        ctx.setSdlcStepId(dispatch.getSdlcStepId());
        ctx.setAttempt(dispatch.getAttempt());
        ctx.setExecutorId(dispatch.getExecutorId());
        ctx.setIdempotencyKey(dispatch.getIdempotencyKey());
        ctx.setAgentVersionId(version.getId());
        ctx.setRoleCode(version.getRoleCode());
        ctx.setRoleName(version.getRoleName());

        WorkitemDO w = loadedWorkitem;
        if (w != null && tenantId == w.getTenantId()) {
            ctx.setWorkitemTitle(w.getTitle());
            ctx.setWorkitemContentMd(w.getContentMd());
            ctx.setWorkType(w.getWorkType());
            ctx.setSdlcId(w.getSdlcId());
            ctx.setWorkitemStatus(buildWorkitemStatus(w));
        }
        ClarificationDO c = clarificationDao.findByWorkitem(dispatch.getWorkitemId());
        if (c != null && tenantId == c.getTenantId()) {
            ctx.setClarificationMd(c.getContentMd());
        }
        List<TaskComment> comments = loadComments(tenantId, dispatch.getWorkitemId());
        ctx.setComments(comments);
        ctx.setCommentsMd(buildComments(comments));
        populateSideInteractionContext(ctx, dispatch);
        ctx.setRequirementDocuments(buildRequirementDocuments(tenantId, dispatch.getWorkitemId()));
        // Controlled executions package the frozen approved snapshot, never any latest input.
        if (approvalService != null) {
            approvalService.approvedFrozenSnapshot(tenantId, dispatch.getWorkitemId()).ifPresent(snapshot -> {
                ctx.setApprovalSpecDigest(snapshot.contentDigest());
                ctx.setWorkitemTitle(snapshot.title());
                ctx.setWorkitemContentMd(snapshot.contentMd());
                ctx.setClarificationMd(snapshot.clarificationMd());
                // Live side-interaction turns are new instructions, outside the approved snapshot.
                ctx.setInteractionContextMd(null);
                applyFrozenComments(ctx, snapshot);
                if (snapshot.requirementDocumentsJson() != null) {
                    ctx.setRequirementDocuments(parseFrozenDocuments(snapshot.requirementDocumentsJson()));
                }
            });
        }

        ctx.setIdentity(buildIdentity(version));
        Set<String> declaredRepoNames = w != null && tenantId == w.getTenantId()
                ? declaredRepoNames(w.getContentMd()) : null;
        ctx.setRepos(buildRepos(tenantId, version.getId(),
                dispatch.getAgentId() == null ? null : agentDao.findById(dispatch.getAgentId()),
                declaredRepoNames));
        ctx.setRepoMap(buildRepoMap(tenantId, ctx.getRepos()));
        ctx.setSkills(buildCapabilities(skillDao, skillCatalogDao, tenantId, version.getId()));
        boolean interaction = DispatchService.isInteractionDispatchValue(dispatch);
        var snapshot = workflowSnapshots == null ? null : workflowSnapshots.require(dispatch);
        if (snapshot != null) {
            ctx.setSdlcId(snapshot.sdlcId());
            ctx.setSdlc(snapshot.workflow());
            ctx.setDeliveryRoundId(snapshot.roundId());
            ctx.setWorkflowSnapshotSha256(snapshot.sha256());
            if (externalOperations != null) ctx.setExternalOperations(externalOperations.list(tenantId, dispatch.getWorkitemId()));
        } else {
            SdlcStepDO current = workitemStep(dispatch);
            if (interaction) ctx.setSdlcId(current == null ? null : current.getSdlcId());
            ctx.setSdlc(buildSdlc(tenantId, dispatch.getSdlcStepId(), current));
        }
        boolean commentRework = "COMMENT_REWORK".equals(dispatch.getResumeMode());
        Long sourceDispatchId = dispatch.getDeliverySourceDispatchId();
        if (sourceDispatchId == null) {
            sourceDispatchId = interaction || commentRework
                    ? dispatch.getResumeFromDispatchId() : parseSourceDispatchId(dispatch.getIdempotencyKey());
        }
        boolean recoverySource = "RECOVERY".equals(dispatch.getResumeMode())
                || interaction
                || commentRework
                || (dispatch.getIdempotencyKey() != null && dispatch.getIdempotencyKey().startsWith("restart:"))
                || (dispatch.getIdempotencyKey() != null && dispatch.getIdempotencyKey().startsWith("continue:"));
        ctx.setSourceDispatchId(sourceDispatchId);
        if (dispatch.getDeliverySourceDispatchId() == null && snapshot != null
                && snapshot.sourceDispatchId() != null) ctx.setSourceDispatchId(snapshot.sourceDispatchId());
        ctx.setPrdDesign(resolvePrdDesign(tenantId, dispatch, version.getId(), sourceDispatchId));
        ctx.setTeammates(buildTeammates(tenantId, dispatch.getWorkitemId(), dispatch.getId(),
                sourceDispatchId, recoverySource));
        // Business delivery and runtime recovery are independent lineages. A retry
        // must materialize its latest checkpoint base before older delivery HEADs.
        Long revisionSourceDispatchId = "RECOVERY".equals(dispatch.getResumeMode())
                && dispatch.getResumeFromDispatchId() != null
                ? dispatch.getResumeFromDispatchId() : sourceDispatchId;
        ctx.setSourceRevisionArtifacts(buildSourceRevisionArtifacts(tenantId,
                dispatch.getWorkitemId(), dispatch.getId(), revisionSourceDispatchId, recoverySource));
        ctx.setRoster(buildRoster(tenantId, dispatch.getAgentId(), w));
        ctx.setMemory(buildMemoryMap(memoryRefDao, memoryDao, tenantId, version.getId()));
        if (approvalService != null) approvalService.requireApprovedPackageProjection(ctx);
        log.info("package assembled dispatchId={} repos={} skills={} teammates={}",
                dispatch.getId(), ctx.getRepos().size(), ctx.getSkills().size(), ctx.getTeammates().size());
        return ctx;
    }

    private List<TaskComment> loadComments(long tenantId, long workitemId) {
        List<WorkitemCommentDO> comments = commentDao.listByWorkitem(tenantId, workitemId);
        if (comments == null || comments.isEmpty()) {
            return List.of();
        }
        List<TaskComment> snapshots = new ArrayList<>();
        for (WorkitemCommentDO comment : comments) {
            if (comment == null || comment.getTenantId() == null || comment.getTenantId() != tenantId
                    || comment.getId() == null || comment.getId() <= 0) {
                continue;
            }
            snapshots.add(new TaskComment(comment.getId(), comment.getAuthorType(),
                    comment.getAuthorRef(), comment.getContentMd()));
        }
        return snapshots;
    }

    private String buildComments(List<TaskComment> comments) {
        if (comments.isEmpty()) {
            return null;
        }
        StringBuilder markdown = new StringBuilder("# Workitem Comments\n\n");
        for (TaskComment comment : comments) {
            markdown.append("## Comment ").append(comment.id())
                    .append(" · ").append(comment.authorType())
                    .append(" ").append(comment.authorRef()).append("\n\n")
                    .append(comment.contentMd() == null ? "" : comment.contentMd().trim())
                    .append("\n\n");
        }
        return markdown.toString();
    }

    private void applyFrozenComments(PackageContext ctx, com.aliyun.autowonder.approval.ApprovalService.FrozenSnapshot snapshot) {
        if (snapshot.commentsJson() != null) {
            List<TaskComment> frozen = new ArrayList<>();
            for (Object item : JSON.parseArray(snapshot.commentsJson())) {
                if (!(item instanceof JSONObject object)) {
                    continue;
                }
                frozen.add(new TaskComment(object.getLongValue("id"), object.getString("authorType"),
                        object.getLong("authorRef"), object.getString("contentMd")));
            }
            ctx.setComments(frozen);
            ctx.setCommentsMd(snapshot.commentsMd() != null ? snapshot.commentsMd() : buildComments(frozen));
        } else if (snapshot.commentsMd() != null) {
            ctx.setCommentsMd(snapshot.commentsMd());
        }
    }

    private List<TaskArtifactRef> parseFrozenDocuments(String json) {
        List<TaskArtifactRef> refs = new ArrayList<>();
        for (Object item : JSON.parseArray(json)) {
            if (!(item instanceof JSONObject object)) {
                continue;
            }
            TaskArtifactRef ref = new TaskArtifactRef();
            ref.setName(object.getString("name"));
            ref.setOssRef(object.getString("ossRef"));
            refs.add(ref);
        }
        return refs;
    }

    private void populateSideInteractionContext(PackageContext ctx, DispatchDO dispatch) {
        DispatchDO reworkSource = resolveCommentReworkSource(dispatch);
        if (reworkSource == null) {
            return;
        }
        Long sourceInteractionDispatchId = parsePrefixedId(
                reworkSource.getIdempotencyKey(), "interaction-rework:");
        if (sourceInteractionDispatchId == null) {
            return;
        }
        ctx.setInteractionContextMd(buildSideInteractionContext(dispatch, sourceInteractionDispatchId));
    }

    private String buildSideInteractionContext(DispatchDO dispatch, Long sourceInteractionDispatchId) {
        DispatchDO sourceInteraction = dispatchDao.findById(sourceInteractionDispatchId);
        if (sourceInteraction == null
                || !"SIDE_INTERACTION".equals(sourceInteraction.getResumeMode())
                || sourceInteraction.getResumeFromDispatchId() == null) {
            return null;
        }
        Long canonicalSourceId = sourceInteraction.getResumeFromDispatchId();
        List<GuidanceDO> guidanceRows = guidanceDao.listByWorkitem(
                dispatch.getTenantId(), dispatch.getWorkitemId());
        if (guidanceRows == null || guidanceRows.isEmpty()) {
            return null;
        }
        StringBuilder markdown = new StringBuilder("# Side Interaction Conversation\n\n");
        for (GuidanceDO guidance : guidanceRows) {
            if (guidance == null || guidance.getDispatchId() == null
                    || guidance.getDispatchId() > sourceInteractionDispatchId
                    || !java.util.Objects.equals(guidance.getTenantId(), dispatch.getTenantId())
                    || !java.util.Objects.equals(guidance.getWorkitemId(), dispatch.getWorkitemId())
                    || !java.util.Objects.equals(guidance.getTargetAgentId(), sourceInteraction.getAgentId())) {
                continue;
            }
            DispatchDO interaction = dispatchDao.findById(guidance.getDispatchId());
            if (interaction == null
                    || !"SIDE_INTERACTION".equals(interaction.getResumeMode())
                    || !java.util.Objects.equals(interaction.getResumeFromDispatchId(), canonicalSourceId)) {
                continue;
            }
            appendInteractionComment(markdown, dispatch.getTenantId(), dispatch.getWorkitemId(),
                    guidance.getCommentId());
            appendInteractionComment(markdown, dispatch.getTenantId(), dispatch.getWorkitemId(),
                    guidance.getReplyCommentId());
        }
        return markdown.length() == "# Side Interaction Conversation\n\n".length()
                ? null : markdown.toString();
    }

    private void appendInteractionComment(StringBuilder markdown, Long tenantId, Long workitemId,
            Long commentId) {
        if (commentId == null) {
            return;
        }
        WorkitemCommentDO comment = commentDao.findById(tenantId, commentId);
        if (comment == null
                || !java.util.Objects.equals(comment.getTenantId(), tenantId)
                || !java.util.Objects.equals(comment.getWorkitemId(), workitemId)) {
            return;
        }
        markdown.append("## Comment ").append(comment.getId())
                .append(" · ").append(comment.getAuthorType())
                .append(" ").append(comment.getAuthorRef()).append("\n\n")
                .append(comment.getContentMd() == null ? "" : comment.getContentMd().trim())
                .append("\n\n");
    }

    private DispatchDO resolveCommentReworkSource(DispatchDO dispatch) {
        DispatchDO current = dispatch;
        Set<Long> visited = new HashSet<>();
        while (current != null) {
            if ("COMMENT_REWORK".equals(current.getResumeMode())) {
                return current;
            }
            if (!"RECOVERY".equals(current.getResumeMode())
                    || current.getResumeFromDispatchId() == null
                    || !visited.add(current.getResumeFromDispatchId())) {
                return null;
            }
            DispatchDO source = dispatchDao.findById(current.getResumeFromDispatchId());
            if (source == null
                    || !java.util.Objects.equals(source.getTenantId(), dispatch.getTenantId())
                    || !java.util.Objects.equals(source.getWorkitemId(), dispatch.getWorkitemId())) {
                return null;
            }
            current = source;
        }
        return null;
    }

    private Long parsePrefixedId(String value, String prefix) {
        if (value == null || !value.startsWith(prefix)) {
            return null;
        }
        try {
            return Long.parseLong(value.substring(prefix.length()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * Resolve the frozen PRD inputs for this dispatch, or null when the workitem has no design or
     * keeps its legacy delivery path. Failures propagate: a PRD-driven dispatch must not be packaged
     * from anything other than the confirmed version, so packaging stops instead of degrading.
     */
    private com.aliyun.autowonder.taskpackage.PrdDesignPackage resolvePrdDesign(
            long tenantId, DispatchDO dispatch, Long agentVersionId, Long sourceDispatchId) {
        if (prdDeliveryFreezeService == null) {
            return null;
        }
        return prdDeliveryFreezeService.resolve(tenantId, dispatch.getId(), dispatch.getWorkitemId(),
                agentVersionId, dispatch.getCreatorId(), sourceDispatchId);
    }

    private List<TaskArtifactRef> buildRequirementDocuments(long tenantId, long workitemId) {
        List<TaskArtifactRef> refs = new ArrayList<>();
        List<ArtifactDO> artifacts = artifactDao.listByWorkitemAndType(
                tenantId, workitemId, RequirementDocumentService.TYPE);
        if (artifacts == null) {
            return refs;
        }
        for (ArtifactDO artifact : artifacts) {
            if (artifact == null || artifact.getTenantId() == null || artifact.getTenantId() != tenantId
                    || artifact.getWorkitemId() == null || artifact.getWorkitemId() != workitemId
                    || artifact.getName() == null || artifact.getOssRef() == null) {
                continue;
            }
            TaskArtifactRef ref = new TaskArtifactRef();
            ref.setName(artifact.getName());
            ref.setOssRef(artifact.getOssRef());
            refs.add(ref);
        }
        return refs;
    }

    private static final int MAX_MEMORIES = 50;

    /**
     * Adopted memory for the acting agent version: each ref in agent_memory_ref
     * resolves to a memory row whose contentMd is written to memory/&lt;key&gt;.md
     * by the packager. Tenant-guarded on both the ref and the resolved memory.
     */
    static Map<String, String> buildMemoryMap(AgentMemoryRefDao memoryRefDao, MemoryDao memoryDao,
            long tenantId, long agentVersionId) {
        Map<String, String> out = new LinkedHashMap<>();
        List<AgentMemoryRefDO> refs = memoryRefDao.listByVersion(agentVersionId);
        if (refs == null) {
            return out;
        }
        // DAO order is unspecified. Stable selection and names prevent unchanged memories
        // from moving between paths on every dispatch and looking like new context.
        List<AgentMemoryRefDO> ordered = refs.stream()
                .filter(ref -> ref != null && ref.getMemoryId() != null
                        && ref.getMemoryId() > 0 && Long.valueOf(tenantId).equals(ref.getTenantId()))
                .sorted(Comparator.comparing(AgentMemoryRefDO::getMemoryId))
                .toList();
        Set<Long> seen = new HashSet<>();
        for (AgentMemoryRefDO ref : ordered) {
            if (out.size() >= MAX_MEMORIES) {
                break;
            }
            if (!seen.add(ref.getMemoryId())) {
                continue;
            }
            MemoryDO m = memoryDao.findById(ref.getMemoryId());
            if (m == null || !Long.valueOf(tenantId).equals(m.getTenantId())
                    || !"ADOPTED".equals(m.getStatus())
                    || memoryDao.isMigrated(tenantId, ref.getMemoryId())
                    || m.getContentMd() == null || m.getContentMd().isBlank()) {
                continue;
            }
            out.put("mem_id_" + ref.getMemoryId(), m.getContentMd());
        }
        return out;
    }

    /**
     * Roster the client Agent uses to pick a hand-off target:
     * digital teammates (members of the acting agent's squads) + active workspace humans.
     * AgentDO carries no role fields, so roleCode/roleName are resolved from the
     * agent's online AgentVersionDO.
     */
    private Map<String, Object> buildRoster(long tenantId, long selfAgentId, WorkitemDO w) {
        Map<String, Object> roster = new LinkedHashMap<>();
        List<Map<String, Object>> digital = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (SquadMemberDO myMembership : squadMemberDao.listByAgent(selfAgentId)) {
            if (tenantId != myMembership.getTenantId()) {
                continue;
            }
            for (SquadMemberDO mate : squadMemberDao.listBySquad(myMembership.getSquadId())) {
                if (tenantId != mate.getTenantId() || mate.getAgentId() == null
                        || mate.getAgentId().equals(selfAgentId) || !seen.add(mate.getAgentId())) {
                    continue;
                }
                AgentDO a = agentDao.findById(mate.getAgentId());
                if (a == null || tenantId != a.getTenantId()) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("agentId", a.getId());
                String roleCode = null;
                String roleName = null;
                if (a.getOnlineVersionId() != null) {
                    AgentVersionDO v = agentVersionDao.findById(a.getOnlineVersionId());
                    if (v != null && tenantId == v.getTenantId()) {
                        roleCode = v.getRoleCode();
                        roleName = v.getRoleName();
                    }
                }
                m.put("roleCode", roleCode);
                m.put("roleName", roleName);
                digital.add(m);
            }
        }
        roster.put("digitalTeammates", digital);

        List<Map<String, Object>> humans = new ArrayList<>();
        if (w != null && tenantId == w.getTenantId()) {
            List<Long> memberIds = workspaceMemberDao.listByTenant(tenantId).stream()
                    .map(WorkspaceMemberDO::getUserId).toList();
            for (UserDO user : memberIds.isEmpty() ? List.<UserDO>of() : userDao.listByIds(memberIds)) {
                if (!Integer.valueOf(0).equals(user.getStatus())) {
                    continue;
                }
                Map<String, Object> human = new LinkedHashMap<>();
                human.put("userId", user.getId());
                human.put("name", user.getNickname() != null && !user.getNickname().isBlank()
                        ? user.getNickname() : user.getUsername());
                if (user.getId().equals(w.getAssignOperatorId())) {
                    human.put("relation", "指派操作人");
                    human.put("role", "需求决策人");
                } else if ("HUMAN".equalsIgnoreCase(w.getAssigneeType()) && user.getId().equals(w.getAssigneeRef())) {
                    human.put("relation", "assignee");
                } else {
                    human.put("relation", "空间成员");
                }
                humans.add(human);
            }
        }
        roster.put("humanTeammates", humans);
        return roster;
    }

    private Map<String, Object> buildWorkitemStatus(WorkitemDO w) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (w.getTemplateId() == null) {
            return result;
        }
        StatusNodeDO currentNode = w.getStatusNodeId() != null ? statusNodeDao.findById(w.getStatusNodeId()) : null;
        if (currentNode != null) {
            Map<String, Object> current = new LinkedHashMap<>();
            current.put("nodeId", currentNode.getId());
            current.put("code", currentNode.getCode());
            current.put("name", currentNode.getName());
            current.put("category", currentNode.getCategory());
            result.put("currentStatus", current);
        }
        List<StatusNodeDO> allNodes = statusNodeDao.listByTemplateId(w.getTemplateId());
        List<Map<String, Object>> statuses = new ArrayList<>();
        if (allNodes != null) {
            for (StatusNodeDO node : allNodes) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("nodeId", node.getId());
                m.put("code", node.getCode());
                m.put("name", node.getName());
                m.put("category", node.getCategory());
                statuses.add(m);
            }
        }
        result.put("statuses", statuses);
        return result;
    }

    private Map<String, Object> buildIdentity(AgentVersionDO version) {
        if (version.getIdentityJson() != null && !version.getIdentityJson().isBlank()) {
            try {
                return JSON.parseObject(version.getIdentityJson());
            } catch (Exception ignore) {
                // fall through to assembled identity
            }
        }
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("name", version.getRoleName());
        identity.put("roleCode", version.getRoleCode());
        identity.put("businessBackground", version.getBusinessBackground());
        identity.put("responsibilities", version.getResponsibilities());
        return identity;
    }

    private static final String JIRA_STATUS_START = "<!-- autowonder-jira-status:start";
    private static final String JIRA_STATUS_END = "autowonder-jira-status:end -->";

    /**
     * 工单同步块中 included 任务声明的仓库名；无块或没有可用声明时返回 null（沿用全部 eager）。
     * 块存在但没有纳入任何仓库时记 warn，避免范围声明异常被静默忽略。
     */
    private Set<String> declaredRepoNames(String contentMd) {
        if (contentMd == null || contentMd.isBlank()) {
            return null;
        }
        int start = contentMd.indexOf(JIRA_STATUS_START);
        int end = start < 0 ? -1 : contentMd.indexOf(JIRA_STATUS_END, start);
        if (start < 0 || end < 0) {
            return null;
        }
        try {
            JSONObject block = JSON.parseObject(
                    contentMd.substring(start + JIRA_STATUS_START.length(), end).trim());
            JSONArray tasks = block == null ? null : block.getJSONArray("tasks");
            if (tasks == null || tasks.size() == 0) {
                log.warn("workitem jira status block has no tasks, fallback to all writable eager");
                return null;
            }
            Set<String> names = new HashSet<>();
            for (int i = 0; i < tasks.size(); i++) {
                JSONObject task = tasks.getJSONObject(i);
                if (task == null || !task.containsKey("repos")
                        || Boolean.FALSE.equals(task.getBoolean("included"))) {
                    continue;
                }
                JSONArray repos = task.getJSONArray("repos");
                if (repos == null) {
                    continue;
                }
                for (int j = 0; j < repos.size(); j++) {
                    String name = normalizeRepoName(repos.getString(j));
                    if (name != null) {
                        names.add(name);
                    }
                }
            }
            if (names.isEmpty()) {
                log.warn("workitem jira status block declares no repos, fallback to all writable eager");
                return null;
            }
            return names;
        } catch (RuntimeException e) {
            log.warn("workitem jira status block unparsable, fallback to eager repos: {}", e.getMessage());
            return null;
        }
    }

    private static String normalizeRepoName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        return name.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static Set<String> normalizeRepoNames(Set<String> names) {
        if (names == null) {
            return null;
        }
        Set<String> normalized = new HashSet<>();
        for (String name : names) {
            String key = normalizeRepoName(name);
            if (key != null) {
                normalized.add(key);
            }
        }
        return normalized;
    }

    public List<Map<String, Object>> buildRepos(long tenantId, long versionId, AgentDO agent) {
        return buildRepos(tenantId, versionId, agent, null);
    }

    /** eagerRepoNames 为非空集合时只把其中声明的仓库标为 eager（按名称、忽略大小写与首尾空白），其余可写仓库保持 lazy；null 或空集合沿用全部 eager。 */
    public List<Map<String, Object>> buildRepos(long tenantId, long versionId, AgentDO agent,
            Set<String> eagerRepoNames) {
        if (isPlatformAgent(tenantId, agent)) {
            return buildAllTenantRepos(tenantId);
        }
        Set<String> declared = normalizeRepoNames(eagerRepoNames);
        boolean enforceDeclaredScope = declared != null && !declared.isEmpty();
        java.util.Map<String, Integer> writableMatches = new java.util.HashMap<>();
        Set<String> readOnlyMatches = new HashSet<>();
        List<Map<String, Object>> repos = new ArrayList<>();
        for (AgentRepoPermDO p : repoPermDao.listByVersion(versionId)) {
            if (tenantId != p.getTenantId()) {
                continue;
            }
            RepoDO repo = repoDao.findById(p.getRepoId());
            if (repo == null || tenantId != repo.getTenantId()) {
                continue;
            }
            String repoName = normalizeRepoName(repo.getName());
            boolean writable = "WRITE".equalsIgnoreCase(p.getPermLevel());
            if (enforceDeclaredScope && repoName != null) {
                if (writable) {
                    writableMatches.merge(repoName, 1, Integer::sum);
                } else if (declared.contains(repoName)) {
                    readOnlyMatches.add(repoName);
                }
            }
            boolean eager = writable && (!enforceDeclaredScope || declared.contains(repoName));
            repos.add(buildRepoEntry(repo, writable,
                    BranchPatternPolicy.decode(p.getAllowedBranchPatterns()), eager));
        }
        if (enforceDeclaredScope) {
            for (String name : declared) {
                int matches = writableMatches.getOrDefault(name, 0);
                if (matches == 0) {
                    if (readOnlyMatches.contains(name)) {
                        log.warn("declared workitem repo is bound read-only, keeps lazy: {}", name);
                    } else {
                        log.warn("declared workitem repo is not bound, keeps lazy: {}", name);
                    }
                } else if (matches > 1) {
                    log.warn("declared workitem repo matched multiple writable bindings, all marked eager: {}", name);
                }
            }
        }
        return repos;
    }

    /** 平台智能体（Chief of Staff）特权：不依赖仓库绑定，每次装配都拿到租户全量仓库的只读权限。 */
    private List<Map<String, Object>> buildAllTenantRepos(long tenantId) {
        List<Map<String, Object>> repos = new ArrayList<>();
        for (RepoDO repo : repoDao.listAllByTenant(tenantId)) {
            if (repo == null || repo.getTenantId() == null || tenantId != repo.getTenantId()) {
                continue;
            }
            repos.add(buildRepoEntry(repo, false));
        }
        return repos;
    }

    private boolean isPlatformAgent(long tenantId, AgentDO agent) {
        return agent != null && agent.getTenantId() != null && tenantId == agent.getTenantId()
                && PlatformAgentSeeder.PLATFORM_KIND.equals(agent.getKind());
    }

    private Map<String, Object> buildRepoEntry(RepoDO repo, boolean writable) {
        return buildRepoEntry(repo, writable, null);
    }

    private Map<String, Object> buildRepoEntry(RepoDO repo, boolean writable, List<String> allowedBranchPatterns) {
        return buildRepoEntry(repo, writable, allowedBranchPatterns, writable);
    }

    private Map<String, Object> buildRepoEntry(RepoDO repo, boolean writable, List<String> allowedBranchPatterns,
            boolean eager) {
        RepoNameValidator.Problem problem = RepoNameValidator.inspect(repo.getName());
        if (problem != null) {
            String nameProblem = RepoNameValidator.validate(repo.getName());
            throw BizException.keyed(ErrorCode.REPO_NAME_INVALID, "dispatch.repo_name." + problem.name().toLowerCase(java.util.Locale.ROOT), new Object[]{repo.getName(), repo.getId(), repo.getName() == null ? null : repo.getName().trim()},
                    "仓库「" + repo.getName() + "」(#" + repo.getId() + ")名称不是合法的单级目录名，无法派发任务："
                            + nameProblem + " 请先在仓库中心将名称改为单级目录名（Git 地址保持不变）后再重试。");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("repoId", repo.getId());
        m.put("name", repo.getName());
        m.put("url", repo.getUrl());
        if (repo.getDefaultBranch() != null && !repo.getDefaultBranch().isBlank()) {
            m.put("ref", repo.getDefaultBranch().trim());
        }
        m.put("path", repo.getName());
        m.put("mode", eager ? "eager" : "lazy");
        m.put("allowCommit", writable);
        m.put("allowPush", writable);
        if (allowedBranchPatterns != null && !allowedBranchPatterns.isEmpty()) {
            m.put("allowedBranchPatterns", allowedBranchPatterns);
        }
        // Bound repositories must remain cloneable on a fresh Runtime. This flag
        // governs package-declared preparation only; it does not prohibit the
        // worker from discovering and cloning additional task repositories.
        m.put("allowNetwork", true);
        return m;
    }

    public Map<String, Object> buildRepoMap(long tenantId, List<Map<String, Object>> boundRepos) {
        if (boundRepos == null || boundRepos.isEmpty()) {
            return null;
        }
        List<Long> boundRepoIds = boundRepos.stream()
                .map(repo -> repo.get("repoId"))
                .filter(java.util.Objects::nonNull)
                .map(value -> ((Number) value).longValue())
                .distinct()
                .toList();
        Map<Long, RepoRelationDO> relationsById = new LinkedHashMap<>();
        for (Long repoId : boundRepoIds) {
            List<RepoRelationDO> relations = repoRelationDao.listByRepoId(tenantId, repoId);
            if (relations == null) {
                continue;
            }
            for (RepoRelationDO relation : relations) {
                if (relation != null && relation.getId() != null
                        && relation.getTenantId() != null && relation.getTenantId() == tenantId) {
                    relationsById.putIfAbsent(relation.getId(), relation);
                }
            }
        }
        List<Map<String, Object>> relations = relationsById.values().stream()
                .sorted(java.util.Comparator.comparingLong(RepoRelationDO::getId))
                .map(relation -> buildRepoRelation(tenantId, relation))
                .filter(java.util.Objects::nonNull)
                .toList();
        Map<String, Object> repoMap = new LinkedHashMap<>();
        repoMap.put("boundRepoIds", boundRepoIds);
        repoMap.put("relations", relations);
        return repoMap;
    }

    private Map<String, Object> buildRepoRelation(long tenantId, RepoRelationDO relation) {
        RepoDO fromRepo = repoDao.findById(relation.getFromRepoId());
        RepoDO toRepo = repoDao.findById(relation.getToRepoId());
        if (fromRepo == null || toRepo == null
                || fromRepo.getTenantId() == null || fromRepo.getTenantId() != tenantId
                || toRepo.getTenantId() == null || toRepo.getTenantId() != tenantId) {
            log.warn("skip invalid repo relation relationId={} tenantId={}", relation.getId(), tenantId);
            return null;
        }
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", relation.getId());
        item.put("fromRepoId", relation.getFromRepoId());
        item.put("fromRepoName", fromRepo.getName());
        item.put("toRepoId", relation.getToRepoId());
        item.put("toRepoName", toRepo.getName());
        item.put("relationType", relation.getRelationType());
        if (relation.getDescription() != null && !relation.getDescription().isBlank()) {
            item.put("description", relation.getDescription());
        }
        return item;
    }

    public static List<Map<String, Object>> buildCapabilities(AgentSkillDao bindingDao, SkillDao catalogDao,
                                                       long tenantId, long versionId) {
        return buildCapabilities(bindingDao, catalogDao, tenantId, versionId, false);
    }

    /** Chief requires every workspace extension; ordinary task compatibility remains unchanged. */
    public static List<Map<String, Object>> buildCapabilities(AgentSkillDao bindingDao, SkillDao catalogDao,
                                                       long tenantId, long versionId, boolean requireAll) {
        List<Map<String, Object>> capabilities = new ArrayList<>();
        List<AgentSkillDO> bindings = bindingDao.listByVersion(versionId);
        if (bindings == null) {
            if (requireAll) throw new IllegalStateException("Chief workspace capability bindings were not loaded");
            return capabilities;
        }
        for (AgentSkillDO binding : bindings) {
            if (requireAll && (binding == null || binding.getSkillId() == null
                    || binding.getTenantId() == null || tenantId != binding.getTenantId())) {
                throw new IllegalStateException("Chief workspace capability binding is invalid");
            }
            if (binding == null || binding.getSkillId() == null || tenantId != binding.getTenantId()) {
                continue;
            }
            SkillDO capability = catalogDao.findById(binding.getSkillId());
            if (capability == null) {
                if (requireAll) throw new IllegalStateException("Chief required workspace capability is missing: " + binding.getSkillId());
                log.warn("skip deleted bound capability agentVersionId={} skillId={}",
                        versionId, binding.getSkillId());
                continue;
            }
            if (capability.getTenantId() == null || tenantId != capability.getTenantId()) {
                throw new IllegalStateException("bound capability is missing or belongs to another tenant: "
                        + binding.getSkillId());
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", capability.getId());
            m.put("type", capability.getType());
            m.put("name", capability.getName());
            m.put("description", capability.getDescription());
            m.put("version", capability.getVersion() == null ? 0 : capability.getVersion());
            m.put("required", true);
            if (capability.getPackageOssRef() != null && !capability.getPackageOssRef().isBlank()) {
                m.put("packageOssRef", capability.getPackageOssRef());
                m.put("packageMd5", capability.getPackageMd5());
            }
            if (capability.getInstallSpec() != null && !capability.getInstallSpec().isBlank()) {
                Object config;
                try {
                    config = JSON.parse(capability.getInstallSpec());
                } catch (Exception e) {
                    config = null;
                }
                if (config instanceof Map) {
                    m.put("config", config);
                } else if ("SKILL".equalsIgnoreCase(capability.getType())) {
                    m.put("config", Map.of("instructions", capability.getInstallSpec()));
                } else {
                    throw new IllegalStateException("capability config must be a JSON object: " + capability.getId());
                }
            }
            capabilities.add(m);
        }
        capabilities.sort((left, right) -> {
            int type = String.valueOf(left.get("type")).compareTo(String.valueOf(right.get("type")));
            if (type != 0) return type;
            int name = String.valueOf(left.get("name")).compareTo(String.valueOf(right.get("name")));
            if (name != 0) return name;
            return Long.compare(((Number) left.get("id")).longValue(), ((Number) right.get("id")).longValue());
        });
        return capabilities;
    }

    /** Guidance pins the target worker's entry step on the interaction, independently of the workitem cursor. */
    SdlcStepDO workitemStep(DispatchDO dispatch) {
        if (dispatch.getSdlcStepId() == null) {
            return null;
        }
        SdlcStepDO step = stepDao.findById(dispatch.getSdlcStepId());
        if (step != null && dispatch.getTenantId().equals(step.getTenantId()) && step.getSdlcId() != null) {
            return step;
        }
        if (DispatchService.isInteractionDispatchValue(dispatch)) {
            throw new BizException(ErrorCode.SDLC_STEP_NOT_FOUND);
        }
        return null;
    }

    private Map<String, Object> buildSdlc(long tenantId, Long stepId, SdlcStepDO current) {
        if (stepId != null && current == null) return new LinkedHashMap<>();
        return SdlcSnapshotBuilder.build(tenantId, stepId, stepDao);
    }

    private Long parseSourceDispatchId(String idempotencyKey) {
        String prefix;
        if (idempotencyKey != null && idempotencyKey.startsWith("handoff:")) {
            prefix = "handoff:";
        } else if (idempotencyKey != null && idempotencyKey.startsWith("continue:")) {
            prefix = "continue:";
        } else {
            return null;
        }
        String raw = idempotencyKey.substring(prefix.length());
        try {
            long sourceDispatchId = Long.parseLong(raw);
            return sourceDispatchId > 0 ? sourceDispatchId : null;
        } catch (NumberFormatException ignored) {
            log.warn("invalid source dispatch idempotency key ignored key={}", idempotencyKey);
            return null;
        }
    }

    private List<TeammateOutput> buildTeammates(long tenantId, long workitemId,
            long selfDispatchId, Long sourceDispatchId, boolean recoverySource) {
        List<TeammateOutput> teammates = new ArrayList<>();
        if (sourceDispatchId == null || sourceDispatchId == selfDispatchId) {
            return teammates;
        }
        DispatchDO d = dispatchDao.findById(sourceDispatchId);
        if (d == null || d.getTenantId() == null || d.getTenantId() != tenantId
                || d.getWorkitemId() == null || d.getWorkitemId() != workitemId
                || (!recoverySource && !DispatchStatus.SUCCEEDED.equals(d.getStatus()))) {
            return teammates;
        }
        TeammateOutput t = new TeammateOutput();
        t.setAgentId(String.valueOf(d.getAgentId()));
        t.setDispatchId(String.valueOf(d.getId()));
        t.setConclusionMd(d.getResultSummary());
        AgentVersionDO peerVersion = d.getAgentVersionId() != null
                ? agentVersionDao.findById(d.getAgentVersionId()) : null;
        if (peerVersion != null && tenantId == peerVersion.getTenantId()) {
            t.setRoleName(peerVersion.getRoleName());
        }
        t.setArtifacts(buildDeliveryArtifactRefs(d));
        teammates.add(t);
        return teammates;
    }

    /** A resumed delivery also owns the accepted outputs of its reused steps. */
    private List<TaskArtifactRef> buildDeliveryArtifactRefs(DispatchDO direct) {
        Map<String, TaskArtifactRef> refs = new LinkedHashMap<>();
        Set<Long> visited = new HashSet<>();
        DispatchDO current = direct;
        while (current != null && visited.add(current.getId()) && visited.size() <= 64) {
            List<ArtifactDO> artifacts = artifactDao.listByDispatch(direct.getTenantId(), current.getId());
            if (artifacts != null) {
                for (ArtifactDO artifact : artifacts) {
                    if (artifact == null || !Objects.equals(direct.getTenantId(), artifact.getTenantId())
                            || !isTeammateHandoffArtifact(artifact)) continue;
                    TaskArtifactRef ref = new TaskArtifactRef();
                    ref.setName(artifact.getName());
                    ref.setOssRef(artifact.getOssRef());
                    // Newer accepted bytes win. Do not resurrect a superseded output
                    // under a second spelling of the artifact-root prefix.
                    refs.putIfAbsent(teammateArtifactPath(artifact.getName()), ref);
                }
            }
            current = recoveryArtifactPredecessor(current);
        }
        return new ArrayList<>(refs.values());
    }

    private DispatchDO recoveryArtifactPredecessor(DispatchDO current) {
        if (!"RECOVERY".equals(current.getResumeMode()) || current.getResumeFromDispatchId() == null
                || current.getId() == null || current.getResumeFromDispatchId() >= current.getId()
                || workflowSnapshots == null) return null;
        DispatchDO parent = dispatchDao.findById(current.getResumeFromDispatchId());
        if (parent == null || !Objects.equals(current.getResumeFromDispatchId(), parent.getId())
                || !Objects.equals(current.getTenantId(), parent.getTenantId())
                || !Objects.equals(current.getWorkitemId(), parent.getWorkitemId())
                || current.executionSourceType() != parent.executionSourceType()
                || current.getAgentId() == null || !Objects.equals(current.getAgentId(), parent.getAgentId())
                || current.getAgentVersionId() == null
                || !Objects.equals(current.getAgentVersionId(), parent.getAgentVersionId())
                || DispatchService.isInteractionDispatchValue(parent)
                || (!DispatchStatus.isTerminal(parent.getStatus())
                    && !DispatchStatus.PAUSED.equals(parent.getStatus()))) return null;
        var childSnapshot = workflowSnapshots.find(current.getTenantId(), current.getId());
        var parentSnapshot = workflowSnapshots.find(parent.getTenantId(), parent.getId());
        if (childSnapshot == null || parentSnapshot == null || childSnapshot.roundId() <= 0
                || childSnapshot.roundId() != parentSnapshot.roundId()
                || childSnapshot.sdlcId() == null
                || !Objects.equals(childSnapshot.sdlcId(), parentSnapshot.sdlcId())
                || !Objects.equals(childSnapshot.stepId(), parentSnapshot.stepId())
                || !Objects.equals(childSnapshot.agentVersionId(), current.getAgentVersionId())
                || !Objects.equals(parentSnapshot.agentVersionId(), parent.getAgentVersionId())
                || childSnapshot.sha256() == null || childSnapshot.sha256().isBlank()
                || !childSnapshot.sha256().equals(parentSnapshot.sha256())
                || (childSnapshot.fencedBy() != null && !childSnapshot.fencedBy().isBlank())
                || (parentSnapshot.fencedBy() != null && !parentSnapshot.fencedBy().isBlank())) return null;
        return parent;
    }

    private static String teammateArtifactPath(String name) {
        String path = name.replace('\\', '/');
        while (path.startsWith("/")) path = path.substring(1);
        if (path.startsWith("artifacts/output/")) path = path.substring("artifacts/output/".length());
        return path;
    }

    /**
     * Selects only business-facing predecessor output for the next worker's
     * immutable package. All artifacts remain stored for trace, recovery,
     * checkpoint and evolution ingestion; this method only prevents recursive
     * context growth across teammate handoffs.
     */
    static boolean isTeammateHandoffArtifact(ArtifactDO artifact) {
        if (artifact == null || artifact.getName() == null || artifact.getName().isBlank()
                || artifact.getOssRef() == null || artifact.getOssRef().isBlank()
                || (artifact.getSize() != null && artifact.getSize() <= 0)) {
            return false;
        }
        String path = artifact.getName().replace('\\', '/');
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        if (path.startsWith("artifacts/attempts/")) {
            return false;
        }
        if (path.startsWith("artifacts/output/")) {
            path = path.substring("artifacts/output/".length());
        }
        if (path.startsWith("artifacts/attempts/") || path.startsWith("observability/") || path.startsWith("result/")
                || path.startsWith("learning_delta/")) {
            return false;
        }
        if (path.equals("handoff/metadata.json") || path.equals("handoff/summary.md")) {
            return false;
        }
        return !path.endsWith("deliverables/runtime-source-revision.json");
    }

    private List<TaskArtifactRef> buildSourceRevisionArtifacts(long tenantId, long workitemId,
            long selfDispatchId, Long sourceDispatchId, boolean recoverySource) {
        List<TaskArtifactRef> checkpointBaselines = new ArrayList<>();
        List<TaskArtifactRef> deliveryRevisions = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Long currentId = sourceDispatchId;
        boolean direct = true;
        while (currentId != null && currentId != selfDispatchId
                && visited.add(currentId) && visited.size() <= 64) {
            DispatchDO source = dispatchDao.findById(currentId);
            if (source == null || source.getTenantId() == null || source.getTenantId() != tenantId
                    || source.getWorkitemId() == null || source.getWorkitemId() != workitemId
                    || (direct && !recoverySource && !DispatchStatus.SUCCEEDED.equals(source.getStatus()))) {
                break;
            }
            List<ArtifactDO> artifacts = artifactDao.listByDispatch(tenantId, currentId);
            if (artifacts != null) {
                for (ArtifactDO artifact : artifacts) {
                    if (artifact == null || artifact.getTenantId() == null
                            || artifact.getTenantId() != tenantId
                            || artifact.getName() == null
                            || !artifact.getName().replace('\\', '/')
                                    .endsWith("deliverables/runtime-source-revision.json")) {
                        continue;
                    }
                    TaskArtifactRef ref = new TaskArtifactRef();
                    ref.setName(artifact.getName());
                    ref.setOssRef(artifact.getOssRef());
                    deliveryRevisions.add(ref);
                }
            }
            if (recoverySource) {
                try {
                    TaskArtifactRef checkpointRevision = checkpointService.findRepoRevisionArtifact(
                            tenantId, currentId);
                    if (checkpointRevision != null) {
                        checkpointBaselines.add(checkpointRevision);
                    }
                } catch (RuntimeException e) {
                    log.warn("checkpoint repo revision fallback unavailable sourceDispatchId={}",
                            currentId, e);
                }
            }
            currentId = source.getDeliverySourceDispatchId() != null
                    ? source.getDeliverySourceDispatchId()
                    : parseSourceDispatchId(source.getIdempotencyKey());
            direct = false;
        }
        // Recovery must materialize a remote/base commit first; the local-only
        // checkpoint HEAD is restored later from the portable Git bundle.
        checkpointBaselines.addAll(deliveryRevisions);
        return checkpointBaselines;
    }
}
