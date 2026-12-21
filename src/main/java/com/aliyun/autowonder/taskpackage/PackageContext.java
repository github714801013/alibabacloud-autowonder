package com.aliyun.autowonder.taskpackage;

import lombok.Getter;
import lombok.Setter;
import java.util.List;
import java.util.Map;

@Getter
@Setter
public class PackageContext {
    private Long tenantId;
    private Long dispatchId;
    /** Internal proof tying this package's frozen business inputs to final admission. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String approvalSpecDigest;
    /** Direct predecessor selected by handoff/continue idempotency; null for root dispatches. */
    private Long sourceDispatchId;
    private Long deliveryRoundId;
    private String workflowSnapshotSha256;
    private java.util.List<java.util.Map<String, Object>> externalOperations;
    private Long workitemId;
    private Long agentId;
    private Long sdlcStepId;

    private String workitemTitle;
    private String workitemContentMd;
    private String clarificationMd;          // nullable
    private String commentsMd;               // complete shared comment context, nullable
    /** Optional per-comment snapshots for incremental readers; commentsMd remains the legacy fallback. */
    private List<TaskComment> comments;
    /** Relevant SIDE_INTERACTION turns projected into the resumed canonical SDLC session. */
    private String interactionContextMd;     // nullable for canonical interaction rework

    /** identity.json content: name/roleCode/businessBackground/responsibilities */
    private Map<String, Object> identity;

    /** repos.json entries (nullable/empty until repo module lands) */
    private List<Map<String, Object>> repos;
    /** repo-map.json: relations touching the repositories bound to this worker. */
    private Map<String, Object> repoMap;
    /** skills.json entries (nullable/empty) */
    private List<Map<String, Object>> skills;
    /** Stable memory key (mem_id_<memoryId>) -> markdown; each becomes /memory/<key>.md. */
    private Map<String, String> memory;

    /** sdlc.json: agent-internal workflow steps and currentStepId */
    private Map<String, Object> sdlc;

    public boolean isStageTimingEnabled() {
        return sdlc != null && Boolean.TRUE.equals(sdlc.get("stageTimingEnabled"));
    }

    /** Internal serialization policy; false preserves the legacy always-present sdlc.json. */
    private boolean omitSdlcFileWhenAbsent;

    /** direct successful handoff predecessor only (nullable/empty) */
    private List<TeammateOutput> teammates;

    /** Git delivery revision artifacts from the explicit handoff/continue lineage, nearest first. */
    private List<TaskArtifactRef> sourceRevisionArtifacts;

    /** Workitem-level Markdown requirement/design documents uploaded by users or MCP. */
    private List<TaskArtifactRef> requirementDocuments;

    /**
     * Frozen PRD inputs for PRD-driven delivery, or null when the workitem keeps its original
     * delivery path. Resolved and digest-verified before packaging, so this can never point at a
     * version the user did not confirm.
     */
    private PrdDesignPackage prdDesign;

    private Integer attempt;
    private String workType;
	private String taskPatternKey;
	private String sessionRole;
	private String trialId;
	private String trialArm;
    private Long sdlcId;
    private Long agentVersionId;
    private Long executorId;
    /** 执行器级平台服务地址覆盖；null 表示任务包使用全局 MCP 地址。 */
    private String mcpBaseUrl;
    private String roleCode;
    private String roleName;
    private String idempotencyKey;

    /** roster.json content: digital squad teammates + task-related humans */
    private Map<String, Object> roster;

    /** workitem-status.json: current status + all available statuses for the bound template */
    private Map<String, Object> workitemStatus;
}
