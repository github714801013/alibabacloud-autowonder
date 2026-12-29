package com.aliyun.autowonder.mcp;

import com.aliyun.autowonder.dispatch.RuntimeTraceService;
import com.aliyun.autowonder.dispatch.RuntimeTraceArtifactService;
import com.aliyun.autowonder.dispatch.dto.RuntimeTraceVO;
import com.aliyun.autowonder.dispatch.dto.RuntimeActivityTimelineVO;
import com.aliyun.autowonder.access.WorkspaceAccessLevel;
import com.aliyun.autowonder.access.WorkspaceDomain;
import com.aliyun.autowonder.auth.jwt.JwtProperties;
import com.aliyun.autowonder.auth.jwt.JwtService;
import com.aliyun.autowonder.branding.PlatformBrandingDao;
import com.aliyun.autowonder.branding.PlatformBrandingService;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.approval.ApprovalService;
import com.aliyun.autowonder.approval.ChiefReadinessService;
import com.aliyun.autowonder.mcp.dto.PlatformSkillVO;
import com.aliyun.autowonder.mcp.dto.WorkitemCliUploadTokenVO;
import com.aliyun.autowonder.storage.InMemoryObjectStorage;
import com.aliyun.autowonder.storage.OssProperties;
import com.aliyun.autowonder.workitem.WorkitemDO;
import com.aliyun.autowonder.workitem.WorkitemDao;
import com.aliyun.autowonder.workspace.WorkspaceMemberDO;
import com.aliyun.autowonder.workspace.WorkspaceMemberDao;
import com.aliyun.autowonder.context.AutoWonderContext;
import com.aliyun.autowonder.common.result.PageResult;
import com.aliyun.autowonder.agent.AgentService;
import com.aliyun.autowonder.agent.dto.AgentVO;
import com.aliyun.autowonder.agent.dto.AgentVersionSummaryVO;
import com.aliyun.autowonder.agent.dto.AgentVersionVO;
import com.aliyun.autowonder.agent.dto.MemoryRefRequest;
import com.aliyun.autowonder.agent.dto.UpdateConfigRequest;
import com.aliyun.autowonder.conversation.WorkitemClarificationConversationService;
import com.aliyun.autowonder.conversation.WorkitemClarificationLaunchService;
import com.aliyun.autowonder.conversation.dto.ClarificationConversationVO;
import com.aliyun.autowonder.conversation.dto.ClarificationLaunchVO;
import com.aliyun.autowonder.squad.dto.CreateSquadRequest;
import com.aliyun.autowonder.artifact.RequirementDocumentService;
import com.aliyun.autowonder.artifact.ArtifactOwnerRef;
import com.aliyun.autowonder.artifact.dto.ArtifactVO;
import com.aliyun.autowonder.guidance.GuidanceService;
import com.aliyun.autowonder.dispatch.DispatchDO;
import com.aliyun.autowonder.dispatch.DispatchDao;
import com.aliyun.autowonder.dispatch.DispatchPauseService;
import com.aliyun.autowonder.executor.ExecutorLaunchCommandService;
import com.aliyun.autowonder.executor.ExecutorLaunchConfigService;
import com.aliyun.autowonder.executor.ExecutorLaunchOptionsService;
import com.aliyun.autowonder.executor.ExecutorService;
import com.aliyun.autowonder.executor.ProviderModelCatalogService;
import com.aliyun.autowonder.executor.dto.CreateExecutorRequest;
import com.aliyun.autowonder.executor.dto.CreatedExecutorVO;
import com.aliyun.autowonder.executor.dto.ExecutorLaunchCommandVO;
import com.aliyun.autowonder.executor.dto.ExecutorLaunchConfigVO;
import com.aliyun.autowonder.executor.dto.ExecutorLaunchOptionsVO;
import com.aliyun.autowonder.executor.dto.ExecutorVO;
import com.aliyun.autowonder.executor.dto.IssuedExecutorVO;
import com.aliyun.autowonder.executor.dto.ProviderModelCatalogItemVO;
import com.aliyun.autowonder.executor.dto.ProviderModelCatalogVO;
import com.aliyun.autowonder.executor.dto.SelectOptionVO;
import com.aliyun.autowonder.executor.dto.UpdateExecutorLaunchConfigRequest;
import com.aliyun.autowonder.mcp.dto.McpToolVO;
import com.aliyun.autowonder.memory.store.McpMemoryDocumentAdapter;
import com.aliyun.autowonder.memory.dto.CreateMemoryRequest;
import com.aliyun.autowonder.memory.dto.MemoryVO;
import com.aliyun.autowonder.memory.dto.UpdateMemoryRequest;
import com.aliyun.autowonder.workspace.WorkspaceService;
import com.aliyun.autowonder.workspace.dto.CreateWorkspaceRequest;
import com.aliyun.autowonder.workspace.dto.RecycleBinItemVO;
import com.aliyun.autowonder.workspace.dto.RestoreWorkspaceRequest;
import com.aliyun.autowonder.workspace.dto.WorkspaceUpdateRequest;
import com.aliyun.autowonder.workspace.dto.MemberVO;
import com.aliyun.autowonder.workspace.dto.WorkspaceVO;
import com.aliyun.autowonder.user.UserDO;
import com.aliyun.autowonder.user.UserDao;
import com.aliyun.autowonder.repo.RepoService;
import com.aliyun.autowonder.repo.dto.CreateRelationRequest;
import com.aliyun.autowonder.repo.dto.CreateRepoRequest;
import com.aliyun.autowonder.repo.dto.UpdateRepoRequest;
import com.aliyun.autowonder.repo.dto.RepoRelationVO;
import com.aliyun.autowonder.repo.dto.RepoVO;
import com.aliyun.autowonder.sdlc.SdlcService;
import com.aliyun.autowonder.sdlc.dto.SdlcVO;
import com.aliyun.autowonder.sdlc.dto.StepVO;
import com.aliyun.autowonder.category.CategoryService;
import com.aliyun.autowonder.category.dto.BatchSkillCategoryResultVO;
import com.aliyun.autowonder.category.dto.CategoryVO;
import com.aliyun.autowonder.squad.SquadService;
import com.aliyun.autowonder.squad.dto.SquadVO;
import com.aliyun.autowonder.squad.dto.UpdateSquadRequest;
import com.aliyun.autowonder.skill.SkillConnectionTestService;
import com.aliyun.autowonder.skill.SkillPackageService;
import com.aliyun.autowonder.skill.SkillService;
import com.aliyun.autowonder.skill.dto.SkillPackageFileContentVO;
import com.aliyun.autowonder.skill.dto.SkillPackageFileVO;
import com.aliyun.autowonder.skill.dto.SkillPackageFilesVO;
import com.aliyun.autowonder.skill.dto.SkillPackageInspectVO;
import com.aliyun.autowonder.skill.dto.SkillVO;
import com.aliyun.autowonder.statemachine.StatusTemplateService;
import com.aliyun.autowonder.workitem.WorkitemService;
import com.aliyun.autowonder.workitem.AssignmentActor;
import com.aliyun.autowonder.workitem.dto.CommentInteractionVO;
import com.aliyun.autowonder.workitem.dto.CommentVO;
import com.aliyun.autowonder.workitem.dto.CreateWorkitemRequest;
import com.aliyun.autowonder.workitem.dto.ParticipantVO;
import com.aliyun.autowonder.workitem.dto.TimelineItemVO;
import com.aliyun.autowonder.configuration.JacksonConfig;
import com.aliyun.autowonder.workitem.dto.WorkitemVO;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskRunCommentService;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskService;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskRunDao;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskRunDO;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskRunService;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskTriggerService;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskRunOrchestrator;
import com.aliyun.autowonder.scheduledtask.ScheduledTaskRunDispatchControlService;
import com.aliyun.autowonder.scheduledtask.dto.CreateScheduledTaskRequest;
import com.aliyun.autowonder.scheduledtask.dto.UpdateScheduledTaskRequest;
import com.aliyun.autowonder.scheduledtask.dto.ScheduledTaskVO;
import com.aliyun.autowonder.artifact.ArtifactService;
import com.aliyun.autowonder.dispatch.ExecutionSourceType;
import com.aliyun.autowonder.environment.CreateEnvironmentVariableRequest;
import com.aliyun.autowonder.environment.EnvironmentVariableService;
import com.aliyun.autowonder.environment.EnvironmentVariableVO;
import com.aliyun.autowonder.environment.UpdateEnvironmentVariableRequest;
import com.aliyun.autowonder.scheduledtask.compat.ScheduledTaskCapabilityGuard;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.Environment;

import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.aliyun.autowonder.approval.LocalDiscussionAgentService;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class McpToolServiceTest {
    private RuntimeTraceService traceService;
    private RuntimeTraceArtifactService traceArtifacts;
    private static final List<String> TRACE_TOOLS = List.of(
            "autowonder.get_dispatch_runtime_trace", "autowonder.get_dispatch_activities",
            "autowonder.get_dispatch_turn", "autowonder.get_dispatch_observation");
    private static final Set<String> WORKSPACE_LIFECYCLE_TOOLS = Set.of(
            "autowonder.get_workspace", "autowonder.create_workspace",
            "autowonder.update_workspace", "autowonder.delete_workspace",
            "autowonder.list_workspace_recycle_bin", "autowonder.restore_workspace");
    private static final Set<String> RUNTIME_OPERATOR_TOOLS = Set.of(
            "autowonder.get_runtime", "autowonder.create_runtime_install_command",
            "autowonder.build_runtime_install_command", "autowonder.build_runtime_reinstallation_command",
            "autowonder.get_runtime_client_maintenance", "autowonder.upgrade_runtime", "autowonder.upgrade_runtime_from_package",
            "autowonder.restart_executor", "autowonder.apply_executor_launch_config");
    private static final long WORKSPACE_ID = 100L;
    private static final long USER_ID = 7L;
    private static final String GET_APPROVAL_POLICY = "autowonder.get_execution_approval_policy";
    private static final String VALIDATE_APPROVAL_POLICY = "autowonder.validate_execution_approval_policy";
    private static final String PUBLISH_APPROVAL_POLICY = "autowonder.publish_execution_approval_policy";
    private static final List<String> APPROVAL_POLICY_TOOLS = List.of(
            GET_APPROVAL_POLICY, VALIDATE_APPROVAL_POLICY, PUBLISH_APPROVAL_POLICY);

    WorkspaceService workspaceService;
    WorkitemService workitemService;
    com.aliyun.autowonder.taskdata.TaskDataService taskDataService;
    WorkitemDao taskDataOwners;
    GuidanceService guidanceService;
    SkillService skillService;
    SkillPackageService skillPackageService;
    com.aliyun.autowonder.skill.SkillPackageCliUploadTokenService skillPackageCliUploadTokenService;
    com.aliyun.autowonder.skill.SkillPackageCliDownloadTokenService skillPackageCliDownloadTokenService;
    SdlcService sdlcService;
    AgentService agentService;
    StatusTemplateService statusTemplateService;
    DispatchDao dispatchDao;
    RequirementDocumentService requirementDocumentService;
    WorkitemCliUploadTokenService workitemCliUploadTokenService;
    WorkitemCliDownloadTokenService workitemCliDownloadTokenService;
    McpMemoryDocumentAdapter mcpMemoryDocumentAdapter;
    RepoService repoService;
    SquadService squadService;
    DispatchPauseService dispatchPauseService;
    CategoryService categoryService;
    ExecutorService executorService;
    ProviderModelCatalogService providerModelCatalogService;
    ExecutorLaunchConfigService executorLaunchConfigService;
    PlatformBrandingService launchBrandingService;
    McpToolService service;
    McpAccessTokenService.Principal principal;
    ScheduledTaskCapabilityGuard capabilityGuard;

    @BeforeEach
    void setUp() {
        workspaceService = mock(WorkspaceService.class);
        workitemService = mock(WorkitemService.class);
        guidanceService = mock(GuidanceService.class);
        skillService = mock(SkillService.class);
        skillPackageService = mock(SkillPackageService.class);
        skillPackageCliUploadTokenService =
                mock(com.aliyun.autowonder.skill.SkillPackageCliUploadTokenService.class);
        skillPackageCliDownloadTokenService =
                mock(com.aliyun.autowonder.skill.SkillPackageCliDownloadTokenService.class);
        sdlcService = mock(SdlcService.class);
        agentService = mock(AgentService.class);
        statusTemplateService = mock(StatusTemplateService.class);
        dispatchDao = mock(DispatchDao.class);
        requirementDocumentService = mock(RequirementDocumentService.class);
        workitemCliUploadTokenService = mock(WorkitemCliUploadTokenService.class);
        when(workitemCliUploadTokenService.commandTemplate()).thenReturn(
                "npx -y autowonder@0.2.130 workitem upload --server-url https://daily.auto-wonder.example.com"
                        + " --workitem-id <workitem-id>"
                        + " --file <filepath-1> --file <filepath-2> --file <images-1> --json");
        when(workitemCliUploadTokenService.tokenEnvHint()).thenReturn(
                "export AUTOWONDER_UPLOAD_TOKEN='<token returned by autowonder.workitem_cli_upload_token>'");
        when(workitemCliUploadTokenService.scheduledTaskCommandTemplate()).thenReturn(
                "npx -y autowonder@0.2.130 scheduled-task upload --server-url https://daily.auto-wonder.example.com"
                        + " --scheduled-task-id <scheduled-task-id>"
                        + " --file <filepath-1> --file <filepath-2> --file <images-1> --json");
        workitemCliDownloadTokenService = mock(WorkitemCliDownloadTokenService.class);
        when(workitemCliDownloadTokenService.commandTemplate()).thenReturn(
                "npx -y autowonder@0.2.130 workitem download --server-url https://daily.auto-wonder.example.com"
                        + " --workitem-id <workitem-id> --file <name-or-id> --output-dir <dir> --json");
        mcpMemoryDocumentAdapter = mock(McpMemoryDocumentAdapter.class);
        repoService = mock(RepoService.class);
        squadService = mock(SquadService.class);
        dispatchPauseService = mock(DispatchPauseService.class);
        executorService = mock(ExecutorService.class);
        providerModelCatalogService = mock(ProviderModelCatalogService.class);
        launchBrandingService = mock(PlatformBrandingService.class);
        when(launchBrandingService.effectivePublicBaseUrl()).thenReturn("https://auto-wonder.example.com");
        when(launchBrandingService.recommendedRuntimeVersion()).thenReturn("0.2.152");
        capabilityGuard = mock(ScheduledTaskCapabilityGuard.class);
        categoryService = mock(CategoryService.class);
        service = new McpToolService(workspaceService, workitemService, guidanceService, skillService,
                skillPackageService, sdlcService, agentService, statusTemplateService,
                new PlatformSkillCatalog(), dispatchDao, requirementDocumentService,
                workitemCliUploadTokenService, workitemCliDownloadTokenService, repoService,
                squadService, dispatchPauseService, categoryService);
        ReflectionTestUtils.setField(service, "capabilityGuard", capabilityGuard);
        ReflectionTestUtils.setField(service, "skillPackageCliUploadTokenService", skillPackageCliUploadTokenService);
        ReflectionTestUtils.setField(service, "skillPackageCliDownloadTokenService", skillPackageCliDownloadTokenService);
        taskDataService = mock(com.aliyun.autowonder.taskdata.TaskDataService.class);
        ReflectionTestUtils.setField(service, "taskDataService", taskDataService);
        taskDataOwners = mock(WorkitemDao.class);
        var taskDataOwner = new WorkitemDO();
        taskDataOwner.setId(128L);
        taskDataOwner.setTenantId(WORKSPACE_ID);
        when(taskDataOwners.findById(128L)).thenReturn(taskDataOwner);
        ReflectionTestUtils.setField(service, "taskDataOwners", taskDataOwners);
        ReflectionTestUtils.setField(service, "executorService", executorService);
        ReflectionTestUtils.setField(service, "executorLaunchOptionsService",
                new ExecutorLaunchOptionsService(providerModelCatalogService));
        executorLaunchConfigService = mock(ExecutorLaunchConfigService.class);
        ReflectionTestUtils.setField(service, "executorLaunchConfigService", executorLaunchConfigService);
        // 命令生成只读数据库配置，所以生成器必须拿到执行器与启动配置两个依赖
        ReflectionTestUtils.setField(service, "executorLaunchCommandService",
                new ExecutorLaunchCommandService(launchBrandingService, executorService,
                        executorLaunchConfigService));
        traceService = mock(RuntimeTraceService.class);
        traceArtifacts = mock(RuntimeTraceArtifactService.class);
        ReflectionTestUtils.setField(service, "runtimeTraceService", traceService);
        ReflectionTestUtils.setField(service, "runtimeTraceArtifactService", traceArtifacts);
        ReflectionTestUtils.setField(service, "mcpMemoryDocumentAdapter", mcpMemoryDocumentAdapter);
        var transactionManager = mock(org.springframework.transaction.PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(mock(org.springframework.transaction.TransactionStatus.class));
        ReflectionTestUtils.setField(service, "transactionManager", transactionManager);
        ReflectionTestUtils.setField(service, "auditLogService", mock(com.aliyun.autowonder.audit.AuditLogService.class));
        principal = principal(WorkspaceAccessLevel.READ_WRITE);
    }

    @Test
    void discussionToolsUsePersonalIdentityAndNeverTaskCredentials() {
        var agents = mock(LocalDiscussionAgentService.class);
        ReflectionTestUtils.setField(service, "localDiscussionAgents", agents);
        var key = "a".repeat(32);
        var client = LocalDiscussionAgentService.Client.CODEX;
        Map<String, Object> args = Map.of("workspaceId", WORKSPACE_ID, "discussionKey", key, "client", "CODEX");
        var names = Set.of("autowonder.join_discussion", "autowonder.read_discussion", "autowonder.post_discussion_message");
        assertTrue(service.listTools(principal).stream().map(McpToolVO::getName).toList().containsAll(names));
        assertTrue(service.listWorkitemReaderTools(principal).stream().noneMatch(tool -> names.contains(tool.getName())));
        for (var name : names) {
            assertThrows(BizException.class, () -> service.callWorkitemReaderTool(principal, name, args));
        }
        for (var scoped : List.of(dispatchPrincipal(), scopedPrincipal(WorkspaceAccessLevel.ADMIN))) {
            assertTrue(service.listTools(scoped).stream().noneMatch(tool -> names.contains(tool.getName())));
            for (var name : names) assertThrows(BizException.class, () -> service.call(scoped, name, args));
        }
        var invalid = new java.util.HashMap<>(args);
        invalid.put("userId", 555);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.join_discussion", invalid));
        verifyNoInteractions(agents);
        service.call(principal, "autowonder.join_discussion", args);
        verify(agents).joinMcp(WORKSPACE_ID, USER_ID, principal.tokenId(), key, client);
        var read = new java.util.HashMap<>(args);
        read.put("afterId", 1.2);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.read_discussion", read));
        read.put("afterId", 42);
        service.call(principal, "autowonder.read_discussion", read);
        verify(agents).readMcp(WORKSPACE_ID, USER_ID, principal.tokenId(), key, client, 42L);
        var post = new java.util.HashMap<>(args);
        post.put("content", "hello");
        post.put("clientMsgId", "msg-1");
        post.put("replyToId", 42);
        service.call(principal, "autowonder.post_discussion_message", post);
        verify(agents).postMcp(WORKSPACE_ID, USER_ID, principal.tokenId(), key, client,
                new LocalDiscussionAgentService.Post("hello", 42L, "msg-1"));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.join_discussion", args));
        verifyNoMoreInteractions(agents);
    }

    @Test
    void runtimeOperatorToolsReusePageServicesAndOriginalActor() {
        var executorOutput = service.listTools().stream().filter(t -> "autowonder.get_executor".equals(t.getName())).findFirst().orElseThrow().getOutputSchema();
        assertTrue(((Map<?,?>) executorOutput.get("properties")).keySet().containsAll(Set.of("restart", "lastStartedAt", "runtimeInstanceId")));
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var actor = new com.aliyun.autowonder.runtimeinstance.RuntimeInstanceService.AuthenticatedPrincipal(WORKSPACE_ID, WORKSPACE_ID);
        var bootstrap = mock(com.aliyun.autowonder.runtimeinstance.RuntimeBootstrapService.class);
        var management = mock(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.class);
        var maintenance = mock(com.aliyun.autowonder.runtimeinstance.RuntimeClientMaintenanceService.class);
        var localPackages = mock(com.aliyun.autowonder.runtimeinstance.RuntimeLocalPackageUpgradeService.class);
        var restart = mock(com.aliyun.autowonder.executor.ExecutorRestartService.class);
        ReflectionTestUtils.setField(service, "runtimeBootstrap", bootstrap);
        ReflectionTestUtils.setField(service, "runtimeManagement", management);
        ReflectionTestUtils.setField(service, "runtimeClientMaintenance", maintenance);
        ReflectionTestUtils.setField(service, "runtimeLocalPackages", localPackages);
        ReflectionTestUtils.setField(service, "executorRestartService", restart);
        var detail = new com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.Detail(null, List.of(), null, List.of(), null, null, null);
        when(management.detail(actor, 91, 2, 3)).thenReturn(detail);
        assertSame(detail, call(admin, "autowonder.get_runtime", Map.of("id", "91", "afterBinding", "2", "afterOperation", "3")));
        var command = new com.aliyun.autowonder.runtimeinstance.RuntimeBootstrapService.Command("91", "client", "macos", "private-command", true, "expires", null);
        var renew = new com.aliyun.autowonder.runtimeinstance.RuntimeBootstrapService.Renew("debug-1", "macos", "/local/daemon", "/local/package.tgz");
        var args = Map.<String,Object>of("id", "91", "requestId", "debug-1", "os", "macos", "launcherPath", "/local/daemon", "packageFile", "/local/package.tgz");
        when(bootstrap.command(actor, 91, renew)).thenReturn(command);
        when(bootstrap.reinstallationCommand(actor, 91, renew)).thenReturn(command);
        assertSame(command, call(admin, "autowonder.build_runtime_install_command", args));
        assertSame(command, call(admin, "autowonder.build_runtime_reinstallation_command", args));
        var create = new com.aliyun.autowonder.runtimeinstance.RuntimeBootstrapService.Create("debug-1", "client", "macos", "/local/daemon", "/local/package.tgz");
        when(bootstrap.create(actor, create)).thenReturn(command);
        var createArgs = new HashMap<>(args); createArgs.remove("id"); createArgs.put("displayName", "client");
        assertSame(command, call(admin, "autowonder.create_runtime_install_command", createArgs));
        var plan = new com.aliyun.autowonder.runtimeinstance.RuntimeClientMaintenanceService.Plan("91", "install", "https://example.test", "darwin", "0.4.2", "0.4.3", "0.4.3", "a".repeat(64), "UPGRADE", null, true, "1", "READY", null, null, "maintenance", null);
        when(maintenance.plan(actor, 91)).thenReturn(plan);
        assertSame(plan, call(admin, "autowonder.get_runtime_client_maintenance", Map.of("id", "91")));
        var upgrade = new com.aliyun.autowonder.runtimeinstance.RuntimeClientMaintenanceService.Upgrade("upgrade-1", "0.4.3", "a".repeat(64));
        var operation = new com.aliyun.autowonder.runtimeinstance.RuntimeInstanceOperationDO();
        operation.setId(20L); operation.setRuntimeInstanceId(91L); operation.setRequestId("upgrade-1"); operation.setOperationType("UPGRADE");
        operation.setPhase("REQUESTED"); operation.setOpVersion(1L); operation.setTargetRelease("0.4.3"); operation.setTargetDigest("a".repeat(64));
        operation.setFrozenInventory("private-machine-evidence");
        when(maintenance.upgrade(actor, 91, upgrade)).thenReturn(operation);
        var result = (Map<?,?>) call(admin, "autowonder.upgrade_runtime", Map.of("id", "91", "requestId", "upgrade-1", "targetRelease", "0.4.3", "targetDigest", "a".repeat(64)));
        assertEquals("20", result.get("operationId")); assertFalse(result.containsKey("frozenInventory"));
        var uploadRequest = new com.aliyun.autowonder.runtimeinstance.RuntimeLocalPackageUpgradeService.Request(
                "local-1", null, null, 0L, null);
        var upload = new com.aliyun.autowonder.runtimeinstance.RuntimeLocalPackageUpgradeService.Upload(
                "0.4.3-local", "source", null, 128 * 1024 * 1024);
        when(localPackages.prepare(actor, 91L, uploadRequest)).thenReturn(upload);
        assertSame(upload, call(admin, "autowonder.upgrade_runtime_from_package",
                Map.of("id", "91", "requestId", "local-1", "action", "prepare")));
        var accepted = new com.aliyun.autowonder.json.JSONObject(); accepted.put("status", "REQUESTED");
        when(restart.request(92, WORKSPACE_ID, USER_ID, false)).thenReturn(accepted);
        when(restart.request(92, WORKSPACE_ID, USER_ID, true)).thenReturn(accepted);
        when(restart.applyLaunchCommand(92, WORKSPACE_ID, USER_ID, 4, "WHEN_IDLE")).thenReturn(accepted);
        assertSame(accepted, call(admin, "autowonder.restart_executor", Map.of("id", 92)));
        assertSame(accepted, call(admin, "autowonder.restart_executor", Map.of("id", 92, "update", true)));
        assertSame(accepted, call(admin, "autowonder.apply_executor_launch_config", Map.of("id", 92, "version", 4)));
        for (String tool : RUNTIME_OPERATOR_TOOLS) {
            assertFalse(service.listTools(scopedPrincipal(WorkspaceAccessLevel.ADMIN)).stream().anyMatch(t -> t.getName().equals(tool)));
            assertThrows(BizException.class, () -> call(scopedPrincipal(WorkspaceAccessLevel.ADMIN), tool, args));
            assertThrows(BizException.class, () -> call(dispatchPrincipal(-90L), tool, args));
        }
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.EXECUTOR));
        for (String tool : RUNTIME_OPERATOR_TOOLS) assertThrows(BizException.class, () -> call(admin, tool, args));
        verify(bootstrap, times(1)).reinstallationCommand(any(), anyLong(), any());
        verify(restart, times(1)).applyLaunchCommand(anyLong(), anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    void runtimeOperatorToolsRejectInvalidInputAndPropagatePageFailures() {
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var restart = mock(com.aliyun.autowonder.executor.ExecutorRestartService.class);
        ReflectionTestUtils.setField(service, "executorRestartService", restart);
        ReflectionTestUtils.setField(service, "runtimeManagement", mock(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.class));
        for (var args : List.of(Map.<String,Object>of("id", 0), Map.<String,Object>of("id", 92, "version", 0),
                Map.<String,Object>of("id", 92, "version", 1, "restartMode", "INVALID"))) {
            assertThrows(BizException.class, () -> call(admin, "autowonder.apply_executor_launch_config", args));
        }
        assertThrows(BizException.class, () -> call(admin, "autowonder.get_runtime", Map.of("id", "91", "afterBinding", "-1")));
        assertThrows(BizException.class, () -> call(principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.restart_executor", Map.of("id", 92)));
        principal(WorkspaceAccessLevel.READ_WRITE);
        var busy = new BizException(ErrorCode.NO_PERMISSION);
        when(restart.request(92, WORKSPACE_ID, USER_ID, false)).thenThrow(busy);
        assertSame(busy, assertThrows(BizException.class, () -> call(principal(WorkspaceAccessLevel.READ_WRITE), "autowonder.restart_executor", Map.of("id", 92))));
        verify(restart, never()).applyLaunchCommand(anyLong(), anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    void managedRuntimeToolsUseExplicitActorWorkspaceAndNeverReturnCredentials() {
        var runtime = mock(com.aliyun.autowonder.runtimeinstance.RuntimeInstanceService.class);
        var management = mock(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.class);
        ReflectionTestUtils.setField(service, "runtimeInstances", runtime);
        ReflectionTestUtils.setField(service, "runtimeManagement", management);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var actor = new com.aliyun.autowonder.runtimeinstance.RuntimeInstanceService.AuthenticatedPrincipal(WORKSPACE_ID, WORKSPACE_ID);
        when(runtime.list(actor, 0L)).thenReturn(List.of());
        assertEquals(List.of(), call(admin, "autowonder.list_runtimes", Map.of()));
        when(management.createBinding(eq(actor), eq(91L), eq(USER_ID), any())).thenReturn(Map.of("executorId", "92"));
        var args = Map.<String,Object>of("runtimeInstanceId", "91", "agentId", 5L,
                "requestId", "bind-request-1", "provider", "qoder", "config", Map.of("name", "managed"));
        assertEquals(Map.of("executorId", "92"), call(admin, "autowonder.create_managed_executor", args));
        var request = ArgumentCaptor.forClass(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.CreateBinding.class);
        verify(management).createBinding(eq(actor), eq(91L), eq(USER_ID), request.capture());
        assertEquals(5L, request.getValue().agentId());
        assertEquals("bind-request-1", request.getValue().requestId());
        assertEquals("QODER_CLI", request.getValue().executor().getClientKind());
        assertNull(request.getValue().executor().getModel(), "Existing service must resolve launch defaults");
        verifyNoInteractions(executorService);
        for (var tool : List.of("autowonder.list_runtimes", "autowonder.create_managed_executor")) {
            assertThrows(BizException.class, () -> call(principal(WorkspaceAccessLevel.READ_WRITE), tool, args));
            assertThrows(BizException.class, () -> call(dispatchPrincipal(-90L), tool, args));
            assertThrows(BizException.class, () -> call(scopedPrincipal(WorkspaceAccessLevel.ADMIN), tool,
                    Map.of("workspaceId", WORKSPACE_ID + 1)));
        }
        principal(WorkspaceAccessLevel.ADMIN);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.EXECUTOR));
        for (var tool : List.of("autowonder.list_runtimes", "autowonder.create_managed_executor"))
            assertThrows(BizException.class, () -> call(admin, tool, args));
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of());
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> call(admin, "autowonder.create_managed_executor", args), "Live membership revocation must win over old token");
        verify(runtime, times(1)).list(any(), anyLong());
        verify(management, times(1)).createBinding(any(), anyLong(), anyLong(), any());
    }

    @Test
    void runtimeListUsesBoundedCredentialFreeManagementProjectionAndClosedGate() {
        var runtime = mock(com.aliyun.autowonder.runtimeinstance.RuntimeInstanceService.class);
        var management = mock(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.class);
        ReflectionTestUtils.setField(service, "runtimeInstances", runtime);
        ReflectionTestUtils.setField(service, "runtimeManagement", management);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var actor = new com.aliyun.autowonder.runtimeinstance.RuntimeInstanceService.AuthenticatedPrincipal(WORKSPACE_ID, WORKSPACE_ID);
        var row = new com.aliyun.autowonder.runtimeinstance.RuntimeInstanceDO();
        row.setId(91L); row.setCredentialRef("private-machine-credential"); row.setResourceSummary("private-runtime-evidence");
        var summary = new com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.Summary("91", "installation", "runtime", "READY", "OPEN", true, null, null, "1", "1", null, null, null);
        when(runtime.list(actor, 90L)).thenReturn(List.of(row)); when(management.summaries(List.of(row))).thenReturn(List.of(summary));
        var result = call(admin, "autowonder.list_runtimes", Map.of("afterId", "90"));
        assertEquals(List.of(summary), result);
        var wire = com.aliyun.autowonder.json.JSON.toJSONString(result);
        assertFalse(wire.contains("private-machine-credential")); assertFalse(wire.contains("private-runtime-evidence"));
        when(runtime.list(actor, 90L)).thenThrow(new IllegalStateException("managed runtime disabled"));
        assertThrows(IllegalStateException.class, () -> call(admin, "autowonder.list_runtimes", Map.of("afterId", "90")));
        assertThrows(BizException.class, () -> call(admin, "autowonder.list_runtimes", Map.of("afterId", "-1")));
    }

    @Test
    void qcaManagedCreationReusesSameRuntimeSourceWithoutAcceptingOrReturningCredentials() {
        var management=mock(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.class);
        ReflectionTestUtils.setField(service,"runtimeManagement",management);
        var admin=principal(WorkspaceAccessLevel.ADMIN);
        var actor=new com.aliyun.autowonder.runtimeinstance.RuntimeInstanceService.AuthenticatedPrincipal(WORKSPACE_ID,WORKSPACE_ID);
        when(management.createQcaBindingFromExisting(eq(actor),eq(91L),eq(USER_ID),eq(17L),any()))
                .thenReturn(Map.of("executorId","92"));
        var args=Map.<String,Object>of("runtimeInstanceId","91","agentId",5L,"requestId","qca-reuse-1",
                "provider","qca","sourceExecutorId",17L,"config",Map.of("name","qa"));
        assertEquals(Map.of("executorId","92"),call(admin,"autowonder.create_managed_executor",args));
        var capture=ArgumentCaptor.forClass(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.CreateBinding.class);
        verify(management).createQcaBindingFromExisting(eq(actor),eq(91L),eq(USER_ID),eq(17L),capture.capture());
        assertEquals("QODER_CLOUD_AGENT",capture.getValue().executor().getClientKind());
        assertNull(capture.getValue().providerPat());assertNull(capture.getValue().executor().getModel());
        assertNull(capture.getValue().executor().getMaxConcurrentDispatches());
        for(var denied:List.of(principal(WorkspaceAccessLevel.READ_WRITE),dispatchPrincipal(-90L)))
            assertThrows(BizException.class,()->call(denied,"autowonder.create_managed_executor",args));
        verify(management,never()).createBinding(any(),anyLong(),anyLong(),any());
    }

    @Test
    void qcaManagedCreationRejectsMissingSourceAndLocalOnlyOptionsBeforeServiceCalls() {
        var management=mock(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.class);
        ReflectionTestUtils.setField(service,"runtimeManagement",management);
        var admin=principal(WorkspaceAccessLevel.ADMIN);
        var base=Map.<String,Object>of("runtimeInstanceId","91","agentId",5L,"requestId","qca-reuse-1",
                "provider","qca","sourceExecutorId",17L,"config",Map.of("name","qa"));
        for(var config:List.of(Map.of("name","qa","reasoningEffort","high"),Map.of("name","qa","contextWindow","1000000"),
                Map.of("name","qa","providerPat","must-not-be-accepted"))) {
            var args=new HashMap<String,Object>(base);args.put("config",config);
            assertThrows(BizException.class,()->call(admin,"autowonder.create_managed_executor",args));
        }
        for(var source:List.of(0L,-1L)) {
            var args=new HashMap<String,Object>(base);args.put("sourceExecutorId",source);
            assertThrows(BizException.class,()->call(admin,"autowonder.create_managed_executor",args));
        }
        var local=new HashMap<String,Object>(base);local.put("provider","qoder");
        assertThrows(BizException.class,()->call(admin,"autowonder.create_managed_executor",local));
        verifyNoInteractions(management);
    }

    @Test
    void managedCreationSupportsClaudeAndCodexWithoutModelConfiguration() {
        var management = mock(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.class);
        ReflectionTestUtils.setField(service, "runtimeManagement", management);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var actor = new com.aliyun.autowonder.runtimeinstance.RuntimeInstanceService.AuthenticatedPrincipal(WORKSPACE_ID, WORKSPACE_ID);
        for (String[] pair : new String[][]{{"claude", "CLAUDE_CODE"}, {"codex", "CODEX_CLI"}}) {
            when(management.createBinding(eq(actor), eq(91L), eq(USER_ID), any())).thenReturn(Map.of("executorId", "92"));
            var args = Map.<String,Object>of("runtimeInstanceId", "91", "agentId", 5L, "requestId", "bind-" + pair[0],
                    "provider", pair[0], "config", Map.of("name", "managed", "memoryMode", "provider-local",
                            "maxConcurrentDispatches", 7));
            assertEquals(Map.of("executorId", "92"), call(admin, "autowonder.create_managed_executor", args));
            var capture = ArgumentCaptor.forClass(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.CreateBinding.class);
            verify(management).createBinding(eq(actor), eq(91L), eq(USER_ID), capture.capture());
            assertEquals(pair[1], capture.getValue().executor().getClientKind());
            assertEquals("managed", capture.getValue().executor().getName());
            assertEquals("provider-local", capture.getValue().executor().getMemoryMode());
            assertEquals(7, capture.getValue().executor().getMaxConcurrentDispatches());
            assertNull(capture.getValue().executor().getModel());
            assertNull(capture.getValue().executor().getReasoningEffort());
            assertNull(capture.getValue().executor().getContextWindow());
            org.mockito.Mockito.clearInvocations(management);
        }
        verifyNoInteractions(executorService);
    }

    @Test
    void managedCreationRejectsModelFieldsForClaudeAndCodexBeforeServiceCalls() {
        var management = mock(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.class);
        ReflectionTestUtils.setField(service, "runtimeManagement", management);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        for (String provider : List.of("claude", "codex")) {
            for (String field : List.of("model", "reasoningEffort", "contextWindow")) {
                var config = new HashMap<String,Object>();
                config.put("name", "managed"); config.put(field, "value");
                var args = Map.<String,Object>of("runtimeInstanceId", "91", "agentId", 5L, "requestId", "bind-bad",
                        "provider", provider, "config", config);
                BizException error = assertThrows(BizException.class,
                        () -> call(admin, "autowonder.create_managed_executor", args), provider + "/" + field);
                assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), error.getCode(), provider + "/" + field);
            }
            var withSource = Map.<String,Object>of("runtimeInstanceId", "91", "agentId", 5L, "requestId", "bind-src",
                    "provider", provider, "sourceExecutorId", 17L, "config", Map.of("name", "managed"));
            assertThrows(BizException.class, () -> call(admin, "autowonder.create_managed_executor", withSource));
        }
        verifyNoInteractions(management);
    }

    @Test
    void managedRuntimeToolsRejectUnavailableProvidersAndPropagateClosedGate() {
        var management = mock(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.class);
        ReflectionTestUtils.setField(service, "runtimeManagement", management);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        for (var provider : List.of("cloud", "qca", "QODER_CLI", "")) {
            assertThrows(BizException.class, () -> call(admin, "autowonder.create_managed_executor",
                    Map.of("runtimeInstanceId", "91", "agentId", 5L, "requestId", "req",
                            "provider", provider, "config", Map.of("name", "managed"))));
        }
        assertThrows(BizException.class, () -> call(admin, "autowonder.create_managed_executor",
                Map.of("runtimeInstanceId", "91", "agentId", 5L, "requestId", "req", "provider", "qoder",
                        "config", Map.of("name", "managed", "clientKind", "CLAUDE_CODE"))));
        verifyNoInteractions(management);
        when(management.createBinding(any(), anyLong(), anyLong(), any())).thenThrow(new IllegalStateException("managed runtime disabled"));
        assertThrows(IllegalStateException.class, () -> call(admin, "autowonder.create_managed_executor",
                Map.of("runtimeInstanceId", "91", "agentId", 5L, "requestId", "req", "provider", "qodercn",
                        "config", Map.of("name", "managed"))));
    }

    @Test
    void workitemRetryHttpEntryUsesTrustedActorAndReturnsOnlyExecutionSummary() throws Exception {
        var retry = mock(com.aliyun.autowonder.dispatch.DispatchService.class);
        ReflectionTestUtils.setField(service, "recoveryDispatchService", retry);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        var dispatch = new DispatchDO();
        dispatch.setId(56L);
        dispatch.setStatus("PENDING");
        dispatch.setAttempt(2);
        dispatch.setError("private diagnostic");
        when(retry.continueDispatch(WORKSPACE_ID, 200L, 55L, USER_ID)).thenReturn(dispatch);
        var tokens = mock(McpAccessTokenService.class);
        when(tokens.authenticate("Bearer fixture", null)).thenReturn(McpAccessTokenService.Principal.personal(USER_ID, 99L));
        var mvc = MockMvcBuilders.standaloneSetup(new McpController(tokens, service, mock(McpSseService.class))).build();
        mvc.perform(post("/api/mcp/views/workitems").header("Authorization", "Bearer fixture")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("""
                                {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{
                                  "name":"autowonder.retry_workitem_execution",
                                  "arguments":{"workspaceId":100,"workitemId":200,"dispatchId":55,"userId":999}}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.dispatchId").value(56))
                .andExpect(jsonPath("$.result.structuredContent.sourceDispatchId").value(55))
                .andExpect(jsonPath("$.result.structuredContent.workitemId").value(200))
                .andExpect(jsonPath("$.result.structuredContent.attempt").value(2))
                .andExpect(jsonPath("$.result.structuredContent.status").value("PENDING"))
                .andExpect(jsonPath("$.result.structuredContent.error").doesNotExist());
        verify(retry).continueDispatch(WORKSPACE_ID, 200L, 55L, USER_ID);
    }

    @Test
    void firstStartHttpEntryUsesPersonalIdentityAndPageWritePermissions() throws Exception {
        var starter = mock(WorkitemStartService.class);
        ReflectionTestUtils.setField(service, "workitemStartService", starter);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        var item = new WorkitemVO(); item.setId(200L); item.setAssigneeType("AGENT"); item.setAssigneeRef(42L);
        when(starter.start(WORKSPACE_ID, 200L, 9L, 42L, USER_ID))
                .thenReturn(new WorkitemStartService.StartResult(true, "START_REQUESTED", item));
        var tokens = mock(McpAccessTokenService.class);
        when(tokens.authenticate("Bearer fixture", null)).thenReturn(McpAccessTokenService.Principal.personal(USER_ID, 99L));
        var mvc = MockMvcBuilders.standaloneSetup(new McpController(tokens, service, mock(McpSseService.class))).build();
        mvc.perform(post("/api/mcp/views/workitems").header("Authorization", "Bearer fixture")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("""
                        {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{
                          "name":"autowonder.start_workitem_delivery",
                          "arguments":{"workspaceId":100,"workitemId":200,"squadId":9,"agentId":42,"userId":999}}}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.started").value(true))
                .andExpect(jsonPath("$.result.structuredContent.workitem.assigneeRef").value(42));
        verify(starter).start(WORKSPACE_ID, 200L, 9L, 42L, USER_ID);
        clearInvocations(starter);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "workitemId", 200L, "squadId", 9L, "agentId", 42L);
        var actor = McpAccessTokenService.Principal.personal(USER_ID, 99L);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.start_workitem_delivery", args));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.WORKITEM));
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.start_workitem_delivery", args));
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of());
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenThrow(new BizException(ErrorCode.NO_PERMISSION));
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.start_workitem_delivery", args));
        verifyNoInteractions(starter);
    }

    @Test
    void quickDecisionToolsExposeValidSchemasAndRouteThroughWorkitemView() throws Exception {
        var quickDecision = mock(com.aliyun.autowonder.workitem.decision.QuickDecisionService.class);
        ReflectionTestUtils.setField(service, "quickDecisionService", quickDecision);
        var actor = McpAccessTokenService.Principal.personal(USER_ID, 99L);
        when(workspaceService.listByUserWithAccess(USER_ID))
                .thenReturn(List.of(workspace(WORKSPACE_ID, "Terraform", WorkspaceAccessLevel.READ_WRITE)));
        var readerTools = service.listWorkitemReaderTools(actor);
        McpSchemaAssertions.assertCatalog("workitem-reader", readerTools);
        var getTool = readerTools.stream()
                .filter(t -> "autowonder.get_workitem_quick_decision".equals(t.getName())).findFirst().orElseThrow();
        var applyTool = readerTools.stream()
                .filter(t -> "autowonder.apply_workitem_quick_decision".equals(t.getName())).findFirst().orElseThrow();

        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of());
        var readyCard = new com.aliyun.autowonder.workitem.decision.QuickDecisionService.Card(
                18L, 2, "READY", "HANDOFF",
                "进展：MR 已通过。\n卡点：待确定是否交 QA。\n决策：是否交 QA 验收？",
                List.of(
                        new com.aliyun.autowonder.workitem.decision.DecisionSuggestions.Option(
                                "交 QA 独立验收", "请验收 MR #88。", "依据：CI 通过。\n取舍：直接推进。", null, 9L, "Terraform QA 数字员工", "AGENT"),
                        new com.aliyun.autowonder.workitem.decision.DecisionSuggestions.Option(
                                "先人工协调环境", "我先协调测试账号。", "依据：账号配额满。\n取舍：不空跑数字员工。", null, null, null, "HUMAN")),
                true,
                new com.aliyun.autowonder.workitem.decision.QuickDecisionService.Worker(4L, "Terraform RD 数字员工"),
                null, null,
                "HUMAN_DECISION", false, 0, "缺少人工正式上线回执，需真人确认后方可授权 QA 复验");
        when(quickDecision.card(WORKSPACE_ID, 200L, USER_ID, (Boolean) null, false)).thenReturn(readyCard);
        when(quickDecision.card(WORKSPACE_ID, 201L, USER_ID, Boolean.TRUE, true)).thenReturn(null);

        var tokens = mock(McpAccessTokenService.class);
        when(tokens.authenticate("Bearer fixture", null)).thenReturn(actor);
        var mvc = MockMvcBuilders.standaloneSetup(new McpController(tokens, service, mock(McpSseService.class))).build();
        mvc.perform(post("/api/mcp/views/workitems").header("Authorization", "Bearer fixture")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("""
                        {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{
                          "name":"autowonder.get_workitem_quick_decision",
                          "arguments":{"workspaceId":100,"workitemId":200}}}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.available").value(true))
                .andExpect(jsonPath("$.result.structuredContent.decisionId").value(18))
                .andExpect(jsonPath("$.result.structuredContent.state").value("READY"))
                .andExpect(jsonPath("$.result.structuredContent.nextOwner").value("HUMAN_DECISION"))
                .andExpect(jsonPath("$.result.structuredContent.autoExecutable").value(false))
                .andExpect(jsonPath("$.result.structuredContent.recommendedOptionIndex").value(0))
                .andExpect(jsonPath("$.result.structuredContent.autoBlockReason").value("缺少人工正式上线回执，需真人确认后方可授权 QA 复验"))
                .andExpect(jsonPath("$.result.structuredContent.options[0].index").value(0))
                .andExpect(jsonPath("$.result.structuredContent.options[0].actor").value("AGENT"))
                .andExpect(jsonPath("$.result.structuredContent.options[0].targetAgentId").value(9))
                .andExpect(jsonPath("$.result.structuredContent.options[1].actor").value("HUMAN"));

        var readyResult = service.callWorkitemReaderTool(actor, "autowonder.get_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 200L));
        McpSchemaAssertions.assertInstanceValid(getTool.getOutputSchema(), readyResult, "ready quick decision card");

        var unavailableResult = service.callWorkitemReaderTool(actor, "autowonder.get_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 201L, "mode", "PROGRESS", "peek", true));
        McpSchemaAssertions.assertInstanceValid(getTool.getOutputSchema(), unavailableResult, "unavailable quick decision card");
        assertEquals(false, ((Map<?, ?>) unavailableResult).get("available"));
        assertEquals("NONE", ((Map<?, ?>) unavailableResult).get("state"));
        assertNull(((Map<?, ?>) unavailableResult).get("nextOwner"));
        assertEquals(false, ((Map<?, ?>) unavailableResult).get("autoExecutable"));
        assertNull(((Map<?, ?>) unavailableResult).get("recommendedOptionIndex"));
        assertNull(((Map<?, ?>) unavailableResult).get("autoBlockReason"));

        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.get_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 200L, "mode", "INVALID")));

        mvc.perform(post("/api/mcp/views/workitems").header("Authorization", "Bearer fixture")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("""
                        {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{
                          "name":"autowonder.apply_workitem_quick_decision",
                          "arguments":{"workspaceId":100,"workitemId":200,"decisionId":18,"revision":2,"action":"option","option":0}}}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.status").value("APPLIED"));
        verify(quickDecision).act(WORKSPACE_ID, 200L, USER_ID,
                new com.aliyun.autowonder.workitem.decision.QuickDecisionService.Command(18L, 2, "option", 0, null, null, null));

        var clarifyResult = service.callWorkitemReaderTool(actor, "autowonder.apply_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 200L, "decisionId", 18L, "revision", 2,
                        "action", "clarify", "text", "请说明测试影响范围"));
        McpSchemaAssertions.assertInstanceValid(applyTool.getOutputSchema(), clarifyResult, "clarify quick decision result");
        assertEquals("CLARIFICATION_REQUESTED", ((Map<?, ?>) clarifyResult).get("status"));

        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.apply_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 200L, "decisionId", 18L, "revision", 2, "action", "option")));

        clearInvocations(quickDecision);
        var applyArgs = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "workitemId", 200L,
                "decisionId", 18L, "revision", 2, "action", "option", "option", 0);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.apply_workitem_quick_decision", applyArgs));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.DISPATCH));
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.apply_workitem_quick_decision", applyArgs));
        verifyNoInteractions(quickDecision);
    }

    @Test
    void workitemRetryEnforcesWorkspaceAndDispatchWritePermissionsBeforeRetrying() {
        var retry = mock(com.aliyun.autowonder.dispatch.DispatchService.class);
        ReflectionTestUtils.setField(service, "recoveryDispatchService", retry);
        var actor = McpAccessTokenService.Principal.personal(USER_ID, 99L);
        var arguments = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "workitemId", 200L, "dispatchId", 55L);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.retry_workitem_execution", arguments));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.DISPATCH));
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.retry_workitem_execution", arguments));
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of());
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenThrow(new BizException(ErrorCode.NO_PERMISSION));
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.retry_workitem_execution", arguments));
        verifyNoInteractions(retry);
    }

    @Test
    void workitemRetryPreservesDomainRejectionAndRequiresTheExecutionId() {
        var retry = mock(com.aliyun.autowonder.dispatch.DispatchService.class);
        ReflectionTestUtils.setField(service, "recoveryDispatchService", retry);
        var actor = McpAccessTokenService.Principal.personal(USER_ID, 99L);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.retry_workitem_execution",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 200L)));
        verifyNoInteractions(retry);
        var rejected = new BizException(ErrorCode.DISPATCH_NOT_FOUND);
        when(retry.continueDispatch(WORKSPACE_ID, 200L, 55L, USER_ID)).thenThrow(rejected);
        assertSame(rejected, assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor,
                "autowonder.retry_workitem_execution",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 200L, "dispatchId", 55L))));
    }

    @Test
    void scopedReadAndPermissionDenialAuditTrustedActorWithoutRawArguments() {
        var audit = mock(com.aliyun.autowonder.audit.AuditLogService.class);
        ReflectionTestUtils.setField(service, "auditLogService", audit);
        var scope = new McpAccessTokenService.ExecutionScope(11, 12, 3, 14, 15, 16);
        var actor = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 11,
                WorkspaceAccessLevel.READ_WRITE, McpAccessTokenService.CredentialType.CONVERSATION, scope);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        service.call(actor, "autowonder.get_workitem", Map.of("id", 25L, "private-text", "secret-value"));
        assertThrows(BizException.class, () -> service.call(actor, "autowonder.create_workitem",
                Map.of("title", "private-title", "executingAgentId", 999L)));
        var records = ArgumentCaptor.forClass(com.aliyun.autowonder.audit.AuditLogRecord.class);
        verify(audit, times(2)).record(records.capture());
        for (var record : records.getAllValues()) {
            assertEquals(USER_ID, record.getActorId()); assertEquals("HUMAN", record.getActorType());
            assertEquals(15L, record.getDetail().get("executingAgentId"));
            assertEquals(12L, record.getDetail().get("turnId")); assertEquals(3, record.getDetail().get("dispatchAttempt"));
            assertFalse(record.getDetail().toString().contains("private"));
            assertFalse(record.getDetail().toString().contains("secret-value"));
        }
        assertEquals(true, records.getAllValues().get(0).getDetail().get("success"));
        assertEquals(false, records.getAllValues().get(1).getDetail().get("success"));
    }

    @Test
    void personalWorkitemScopesUseAuthenticatedIdentityAndExposeWatchState() {
        var watchers=mock(com.aliyun.autowonder.workitem.WorkitemWatcherService.class);
        ReflectionTestUtils.setField(service,"workitemWatchers",watchers);
        var tool=service.listTools().stream().filter(t->t.getName().equals("autowonder.list_workitems")).findFirst().orElseThrow();
        assertTrue(((Map<?,?>)tool.getInputSchema().get("properties")).containsKey("mineScope"));
        for(String scope:List.of("CREATED","ASSIGNED","WATCHED","COMMENTED")) {
            List<WorkitemVO> result = List.of();
            when(workitemService.listItems(null, null, null, null, null, false, scope, WORKSPACE_ID, USER_ID, null, null, null, false, 1, 20)).thenReturn(result);
            service.call(principal,"autowonder.list_workitems",Map.of("mineScope",scope,"workspaceId",WORKSPACE_ID));
            verify(workitemService).listItems(null, null, null, null, null, false, scope, WORKSPACE_ID, USER_ID, null, null, null, false, 1, 20);
        }
        verify(watchers,times(4)).applyWatchState(anyList(),eq(WORKSPACE_ID),eq(USER_ID));
        assertThrows(BizException.class,()->service.call(principal,"autowonder.list_workitems",Map.of("mineScope","OTHER_USER","workspaceId",WORKSPACE_ID)));
    }

    @Test
    void watcherManagementToolsDelegateToSharedServiceAndStayAdminOnly() {
        var management = mock(com.aliyun.autowonder.workitem.WorkitemWatcherManagementService.class);
        ReflectionTestUtils.setField(service, "watcherManagement", management);
        var watchers = mock(com.aliyun.autowonder.workitem.WorkitemWatcherService.class);
        ReflectionTestUtils.setField(service, "workitemWatchers", watchers);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var state = new com.aliyun.autowonder.workitem.dto.WatchStateVO(128L, true, 2);
        when(management.addWatcher(128L, WORKSPACE_ID, 77L, USER_ID)).thenReturn(state);
        assertEquals(state, call(admin, "autowonder.add_workitem_watcher", Map.of("id", 128L, "userId", 77L)));
        when(management.removeWatcher(128L, WORKSPACE_ID, 77L, USER_ID)).thenReturn(state);
        assertEquals(state, call(admin, "autowonder.remove_workitem_watcher", Map.of("id", 128L, "userId", 77L)));
        when(watchers.listWatchers(128L, WORKSPACE_ID)).thenReturn(List.of());
        assertEquals(List.of(), call(admin, "autowonder.list_workitem_watchers", Map.of("id", 128L)));
        // 层级不足的个人令牌在授权层即拒绝，不触达共享服务；actor 只取可信上下文
        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> call(readOnly, "autowonder.add_workitem_watcher",
                Map.of("id", 128L, "userId", 77L)));
        assertThrows(BizException.class, () -> call(readOnly, "autowonder.remove_workitem_watcher",
                Map.of("id", 128L, "userId", 77L)));
        verify(management, times(1)).addWatcher(128L, WORKSPACE_ID, 77L, USER_ID);
        verify(management, times(1)).removeWatcher(128L, WORKSPACE_ID, 77L, USER_ID);
    }

    @Test
    void batchWatcherToolsDelegateWholeBatchCallsToSharedService() {
        var management = mock(com.aliyun.autowonder.workitem.WorkitemWatcherManagementService.class);
        ReflectionTestUtils.setField(service, "watcherManagement", management);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var result = new com.aliyun.autowonder.workitem.dto.WatchBatchResultVO(128L, List.of(77L, 78L), true, 2);
        when(management.batchAddWatchers(128L, WORKSPACE_ID, List.of(77L, 78L), USER_ID)).thenReturn(result);
        assertEquals(result, call(admin, "autowonder.batch_add_workitem_watchers",
                Map.of("id", 128L, "userIds", List.of(77L, 78L))));
        when(management.batchRemoveWatchers(128L, WORKSPACE_ID, List.of(77L), USER_ID)).thenReturn(result);
        assertEquals(result, call(admin, "autowonder.batch_remove_workitem_watchers",
                Map.of("id", 128L, "userIds", List.of(77L))));
        // 整批校验在共享服务内完成，MCP 层只负责传可信 actor；权限不足的个人令牌不触达服务
        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> call(readOnly, "autowonder.batch_add_workitem_watchers",
                Map.of("id", 128L, "userIds", List.of(77L))));
        verify(management, times(1)).batchAddWatchers(128L, WORKSPACE_ID, List.of(77L, 78L), USER_ID);
        verify(management, times(1)).batchRemoveWatchers(128L, WORKSPACE_ID, List.of(77L), USER_ID);
    }

    @Test
    void batchWatcherToolsPassRawUserIdsWithoutJsonCoercion() {
        var management = mock(com.aliyun.autowonder.workitem.WorkitemWatcherManagementService.class);
        ReflectionTestUtils.setField(service, "watcherManagement", management);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        // 批量分支直接把 args 的原始 userIds 交给共享服务：小数/数字字符串/布尔/越界整数不在 MCP 层
        // 被截断或强转（旧 toBean 通道会把 77.9→77、"77"→77），拒绝由服务侧严格校验统一给出
        var raw = new java.util.ArrayList<Object>();
        raw.add(77.9);
        raw.add("78");
        raw.add(true);
        raw.add(new java.math.BigInteger("99999999999999999999"));
        call(admin, "autowonder.batch_add_workitem_watchers", Map.of("id", 128L, "userIds", raw));
        verify(management).batchAddWatchers(128L, WORKSPACE_ID, raw, USER_ID);
        call(admin, "autowonder.batch_remove_workitem_watchers", Map.of("id", 128L, "userIds", raw));
        verify(management).batchRemoveWatchers(128L, WORKSPACE_ID, raw, USER_ID);
    }

    @Test
    void batchWatcherToolsRejectNonNativeWorkitemIdWithoutCallingService() {
        var management = mock(com.aliyun.autowonder.workitem.WorkitemWatcherManagementService.class);
        ReflectionTestUtils.setField(service, "watcherManagement", management);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        // 批量分支的工单 id 在原始值上严格取正原生整数：128.9 不得经全局 lng 截断成 128 后操作错误工单；
        // 数字字符串/布尔/越界整数/非正数（0、-1、BigInteger.ZERO）同样拒绝，错误码沿用本地既有契约
        // 27003（MCP 参数不合法），且一律不触达共享服务
        for (Object badId : List.of(128.9, "128", true, new java.math.BigInteger("99999999999999999999"),
                0L, -1L, java.math.BigInteger.ZERO)) {
            BizException failure = assertThrows(BizException.class,
                    () -> call(admin, "autowonder.batch_add_workitem_watchers",
                            Map.of("id", badId, "userIds", List.of(77L))));
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), failure.getCode());
            BizException removeFailure = assertThrows(BizException.class,
                    () -> call(admin, "autowonder.batch_remove_workitem_watchers",
                            Map.of("id", badId, "userIds", List.of(77L))));
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), removeFailure.getCode());
        }
        verifyNoInteractions(management);
    }

    @Test
    void singleWatcherToolsRejectNonNativeIdsWithoutCallingService() {
        var management = mock(com.aliyun.autowonder.workitem.WorkitemWatcherManagementService.class);
        ReflectionTestUtils.setField(service, "watcherManagement", management);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        // 单人工具的 id 与 userId 同样只收原生正整数：128.9 不得截断成 128 后操作错误的工单或错的人，
        // 数字字符串/布尔/越界/非正数统一按 27003 拒绝，且一律不触达共享服务
        for (Object bad : List.of(128.9, "128", true, new java.math.BigInteger("99999999999999999999"), 0L, -1L)) {
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                    () -> call(admin, "autowonder.add_workitem_watcher",
                            Map.of("id", bad, "userId", 77L))).getCode());
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                    () -> call(admin, "autowonder.add_workitem_watcher",
                            Map.of("id", 128L, "userId", bad))).getCode());
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                    () -> call(admin, "autowonder.remove_workitem_watcher",
                            Map.of("id", 128L, "userId", bad))).getCode());
        }
        verifyNoInteractions(management);
    }

    @Test
    void chiefPlansNeverGrantDirectWriteOrCrossWorkspaceAccess() {
        var plans=mock(com.aliyun.autowonder.conversation.PlatformActionPlanService.class);
        ReflectionTestUtils.setField(service,"platformPlans",plans);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID,USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var principal=new McpAccessTokenService.Principal(WORKSPACE_ID,USER_ID,88L,
                WorkspaceAccessLevel.READ_ONLY,McpAccessTokenService.CredentialType.CONVERSATION);
        assertThrows(BizException.class,()->service.call(principal,"autowonder.update_workitem",Map.of("id",128L,"title","Change")));
        assertThrows(BizException.class,()->service.call(principal,"autowonder.propose_platform_actions",Map.of("actions",List.of(
                Map.of("tool","autowonder.update_workitem","arguments",Map.of("workspaceId",WORKSPACE_ID+1,"id",128L,"title","Change"))))));
        verify(plans,never()).propose(anyLong(),anyLong(),anyLong(),any());
        service.call(principal,"autowonder.propose_platform_actions",Map.of("actions",List.of(
                Map.of("tool","autowonder.update_workitem","arguments",Map.of("id",128L,"title","Change")))));
        verify(plans).propose(eq(WORKSPACE_ID),eq(USER_ID),eq(88L),any());
        verify(workitemService,never()).updateContent(anyLong(),any(),any(),anyLong(),anyLong());
        when(workspaceService.activeAccessLevel(WORKSPACE_ID,USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class,()->service.callConfirmedPlatformAction(WORKSPACE_ID,USER_ID,88L,
                new com.aliyun.autowonder.conversation.PlatformActionPlanService.Action("autowonder.update_workitem",Map.of("id",128L,"title","Change"))));
    }

    @Test
    void personalSdlcStepMutationAuditsOwnerAndParentWithoutPrivateContent() {
        var auditService = mock(com.aliyun.autowonder.audit.AuditLogService.class);
        ReflectionTestUtils.setField(service, "auditLogService", auditService);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var step = new StepVO();
        step.setId(10115L);
        when(sdlcService.updateStep(eq(10033L), eq(10115L), any(), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(step);
        service.call(McpAccessTokenService.Principal.personal(USER_ID, 42L), "autowonder.update_sdlc_step",
                Map.of("workspaceId", WORKSPACE_ID, "sdlcId", 10033L, "stepId", 10115L,
                        "instructionMd", "private original content"));
        var captor = ArgumentCaptor.forClass(com.aliyun.autowonder.audit.AuditLogRecord.class);
        verify(auditService).recordRequired(captor.capture());
        var audit = captor.getValue();
        assertEquals(USER_ID, audit.getActorId());
        assertEquals("HUMAN", audit.getActorType());
        assertEquals("MCP", audit.getTriggerSource());
        assertEquals("sdlcs", audit.getTargetType());
        assertEquals(10033L, audit.getTargetId());
        assertEquals(42L, audit.getDetail().get("tokenId"));
        assertEquals(USER_ID, audit.getDetail().get("ownerUserId"));
        assertEquals(10115L, audit.getDetail().get("stepId"));
        assertEquals(true, audit.getDetail().get("success"));
        assertFalse(audit.getDetail().toString().contains("private original content"));
    }

    @Test
    void sdlcAuditFailureRollsBackAndDoesNotReturnSuccess() {
        var auditService = mock(com.aliyun.autowonder.audit.AuditLogService.class);
        ReflectionTestUtils.setField(service, "auditLogService", auditService);
        var manager = mock(org.springframework.transaction.PlatformTransactionManager.class);
        var status = mock(org.springframework.transaction.TransactionStatus.class);
        when(manager.getTransaction(any())).thenReturn(status);
        ReflectionTestUtils.setField(service, "transactionManager", manager);
        var failure = new IllegalStateException("audit unavailable");
        doThrow(failure).when(auditService).recordRequired(any());
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> service.call(principal, "autowonder.delete_sdlc", Map.of("workspaceId", WORKSPACE_ID, "id", 10033L))));
        verify(sdlcService).delete(10033L, WORKSPACE_ID, USER_ID);
        verify(manager).rollback(status);
        verify(manager, never()).commit(any());
        var captor = ArgumentCaptor.forClass(com.aliyun.autowonder.audit.AuditLogRecord.class);
        verify(auditService).record(captor.capture());
        assertEquals(false, captor.getValue().getDetail().get("success"));
    }

    @Test
    void addStepTransactionUsesReadCommittedAndKeepsAuditAtomic() {
        var source = new org.springframework.jdbc.datasource.DriverManagerDataSource(
                "jdbc:h2:mem:mcp_add_" + java.util.UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "") {
            @Override public java.sql.Connection getConnection() throws java.sql.SQLException {
                var connection = super.getConnection();
                connection.setTransactionIsolation(java.sql.Connection.TRANSACTION_REPEATABLE_READ);
                return connection;
            }
        };
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(source);
        jdbc.execute("CREATE TABLE steps (id BIGINT)");
        jdbc.execute("CREATE TABLE audit (target_id BIGINT)");
        ReflectionTestUtils.setField(service, "transactionManager",
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
        var audit = mock(com.aliyun.autowonder.audit.AuditLogService.class);
        ReflectionTestUtils.setField(service, "auditLogService", audit);
        var failAudit = new java.util.concurrent.atomic.AtomicBoolean(false);
        doAnswer(invocation -> {
            jdbc.update("INSERT INTO audit VALUES (10033)");
            if (failAudit.get()) throw new IllegalStateException("audit unavailable");
            return null;
        }).when(audit).recordRequired(any());
        doAnswer(invocation -> {
            assertEquals(java.sql.Connection.TRANSACTION_READ_COMMITTED,
                    jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Integer>) java.sql.Connection::getTransactionIsolation));
            jdbc.update("INSERT INTO steps VALUES (10115)");
            var step = new StepVO(); step.setId(10115L); return step;
        }).when(sdlcService).addStep(eq(10033L), any(), eq(WORKSPACE_ID), eq(USER_ID));
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "sdlcId", 10033L, "name", "first");
        service.call(principal, "autowonder.add_sdlc_step", args);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM steps", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM audit", Integer.class));
        failAudit.set(true);
        assertThrows(IllegalStateException.class, () -> service.call(principal, "autowonder.add_sdlc_step", args));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM steps", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM audit", Integer.class));
    }

    @Test
    void actualDatabaseMutationAndAuditShareCommitAndRollback() {
        var source = new org.springframework.jdbc.datasource.DriverManagerDataSource(
                "jdbc:h2:mem:mcp_audit_" + java.util.UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(source);
        jdbc.execute("CREATE TABLE flow (id BIGINT PRIMARY KEY, version INT)");
        jdbc.execute("CREATE TABLE audit (target_id BIGINT, owner_id BIGINT)");
        jdbc.update("INSERT INTO flow VALUES (10033, 3)");
        ReflectionTestUtils.setField(service, "transactionManager",
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
        var auditService = mock(com.aliyun.autowonder.audit.AuditLogService.class);
        ReflectionTestUtils.setField(service, "auditLogService", auditService);
        var failAudit = new java.util.concurrent.atomic.AtomicBoolean(false);
        doAnswer(invocation -> {
            var record = invocation.getArgument(0, com.aliyun.autowonder.audit.AuditLogRecord.class);
            jdbc.update("INSERT INTO audit VALUES (?, ?)", record.getTargetId(), record.getActorId());
            if (failAudit.get()) throw new IllegalStateException("audit storage failed");
            return null;
        }).when(auditService).recordRequired(any());
        doAnswer(invocation -> {
            jdbc.update("UPDATE flow SET version = version + 1 WHERE id = 10033");
            return null;
        }).when(sdlcService).disable(10033L, WORKSPACE_ID, USER_ID);
        service.call(principal, "autowonder.disable_sdlc", Map.of("workspaceId", WORKSPACE_ID, "id", 10033L));
        assertEquals(4, jdbc.queryForObject("SELECT version FROM flow", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM audit", Integer.class));
        failAudit.set(true);
        assertThrows(IllegalStateException.class,
                () -> service.call(principal, "autowonder.disable_sdlc", Map.of("workspaceId", WORKSPACE_ID, "id", 10033L)));
        assertEquals(4, jdbc.queryForObject("SELECT version FROM flow", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM audit", Integer.class));
    }

    @Test
    void conversationSdlcCreateAuditsReturnedIdAndReadDoesNotAudit() {
        var auditService = mock(com.aliyun.autowonder.audit.AuditLogService.class);
        ReflectionTestUtils.setField(service, "auditLogService", auditService);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var flow = new SdlcVO();
        flow.setId(10033L);
        flow.setVersion(3);
        when(sdlcService.create(any(), eq(WORKSPACE_ID), eq(USER_ID))).thenReturn(flow);
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);
        service.call(conversation, "autowonder.create_sdlc", Map.of("name", "user authored name"));
        var captor = ArgumentCaptor.forClass(com.aliyun.autowonder.audit.AuditLogRecord.class);
        verify(auditService).recordRequired(captor.capture());
        assertEquals(10033L, captor.getValue().getTargetId());
        assertEquals(3, captor.getValue().getDetail().get("resultVersion"));
        assertEquals("CONVERSATION", captor.getValue().getDetail().get("credentialType"));
        clearInvocations(auditService);
        service.call(conversation, "autowonder.get_sdlc", Map.of("workspaceId", WORKSPACE_ID, "id", 10033L));
        verifyNoInteractions(auditService);
    }

    @Test
    void nonSdlcMutationAlsoAuditsAndInvalidTargetDoesNotMaskFailure() {
        var auditService = mock(com.aliyun.autowonder.audit.AuditLogService.class);
        ReflectionTestUtils.setField(service, "auditLogService", auditService);
        service.call(principal, "autowonder.delete_workitem", Map.of("workspaceId", WORKSPACE_ID, "id", 123L));
        var captor = ArgumentCaptor.forClass(com.aliyun.autowonder.audit.AuditLogRecord.class);
        verify(auditService).record(captor.capture());
        assertEquals("DELETE_WORKITEM", captor.getValue().getAction());
        assertEquals(123L, captor.getValue().getTargetId());
        clearInvocations(auditService);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.delete_sdlc", Map.of("workspaceId", WORKSPACE_ID, "id", "bad")));
        verify(auditService).record(captor.capture());
        assertEquals(false, captor.getValue().getDetail().get("success"));
        assertNull(captor.getValue().getTargetId());
    }

    @Test
    void dispatchSdlcMutationKeepsAgentAndCredentialOwnerDistinct() {
        var auditService = mock(com.aliyun.autowonder.audit.AuditLogService.class);
        ReflectionTestUtils.setField(service, "auditLogService", auditService);
        service.call(dispatchPrincipal(-321L), "autowonder.update_sdlc_step",
                Map.of("sdlcId", 10033L, "stepId", 10115L));
        var captor = ArgumentCaptor.forClass(com.aliyun.autowonder.audit.AuditLogRecord.class);
        verify(auditService).recordRequired(captor.capture());
        var audit = captor.getValue();
        assertEquals("AGENT", audit.getActorType());
        assertEquals(40014L, audit.getActorId());
        assertEquals(USER_ID, audit.getDetail().get("ownerUserId"));
        assertEquals(321L, audit.getDetail().get("dispatchId"));
        assertEquals("DISPATCH", audit.getDetail().get("credentialType"));
    }

    @Test
    void traceCursorsRejectFractionsAndOverflow() {
        when(dispatchDao.findById(10490L)).thenReturn(dispatch(10490L, WORKSPACE_ID, 99L, 40014L));
        for (String key : List.of("afterSeq", "beforeId")) {
            for (Number value : List.of(12.7D, new java.math.BigInteger("9223372036854775808"))) {
                var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L, key, value);
                assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                        () -> service.call(principal(WorkspaceAccessLevel.READ_ONLY), TRACE_TOOLS.get(0), args)).getCode());
            }
        }
        verifyNoInteractions(traceService, traceArtifacts);
    }

    @Test
    void traceReadsPreferArchiveAndFallBackToLiveWithCursor() {
        when(dispatchDao.findById(10490L)).thenReturn(dispatch(10490L, WORKSPACE_ID, 99L, 40014L));
        var archived = new RuntimeTraceVO();
        when(traceArtifacts.loadOutlineIfPresent(WORKSPACE_ID, 10490L)).thenReturn(archived);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L, "afterSeq", 8L);
        assertSame(archived, service.call(principal(WorkspaceAccessLevel.READ_ONLY), TRACE_TOOLS.get(0), args));
        verifyNoInteractions(traceService);
        when(traceArtifacts.loadOutlineIfPresent(WORKSPACE_ID, 10490L)).thenReturn(null);
        var live = new RuntimeTraceVO();
        when(traceService.get(WORKSPACE_ID, 10490L, 8L, null)).thenReturn(live);
        assertSame(live, service.call(principal, TRACE_TOOLS.get(0), args));
        assertEquals("LIVE", live.getSource());
        when(traceArtifacts.loadOutlineIfPresent(WORKSPACE_ID, 10490L)).thenReturn(archived);
        when(traceService.get(WORKSPACE_ID, 10490L, null, null)).thenReturn(live);
        assertSame(live, service.call(principal, TRACE_TOOLS.get(0),
                Map.of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L, "liveOnly", true)));
        Map<String, Object> usageSchema = (Map<String, Object>) properties(outputSchemaFor(TRACE_TOOLS.get(0))).get("dispatchTokenUsage");
        assertEquals(List.of("object", "null"), usageSchema.get("type"));
        when(traceService.get(WORKSPACE_ID, 10490L, null, 75L)).thenReturn(live);
        assertSame(live, service.call(principal, TRACE_TOOLS.get(0),
                Map.of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L, "beforeId", 75L)));
    }

    @Test
    void chiefOptimizerToolsAreDiscoverableAndTraceReadsWorkWithoutAdminScanPermission() {
        var plans = mock(com.aliyun.autowonder.conversation.PlatformActionPlanService.class);
        ReflectionTestUtils.setField(service, "platformPlans", plans);
        var chief = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(true);
        var available = service.listTools(chief).stream().map(t -> t.getName()).toList();
        var optimizer = com.aliyun.autowonder.json.JSON.parseObject(new PlatformSkillCatalog().get("optimize-squad-workflow").getInstallSpec());
        for (Object tool : optimizer.getJSONArray("tools")) assertTrue(available.contains(tool), tool.toString());
        when(dispatchDao.findById(10490L)).thenReturn(dispatch(10490L, WORKSPACE_ID, 99L, 40014L));
        var outline = new RuntimeTraceVO();
        var turn = new RuntimeTraceVO.Turn();
        var observation = new RuntimeTraceVO.Observation();
        when(traceArtifacts.loadOutlineIfPresent(WORKSPACE_ID, 10490L)).thenReturn(outline);
        when(traceArtifacts.loadTurn(WORKSPACE_ID, 10490L, "turn:1")).thenReturn(turn);
        when(traceArtifacts.loadObservation(WORKSPACE_ID, 10490L, "tool:1")).thenReturn(observation);
        var args = Map.<String, Object>of("dispatchId", 10490L, "traceId", "turn:1", "observationId", "tool:1");
        assertSame(outline, service.call(chief, "autowonder.get_dispatch_runtime_trace", args));
        assertSame(turn, service.call(chief, "autowonder.get_dispatch_turn", args));
        assertSame(observation, service.call(chief, "autowonder.get_dispatch_observation", args));
        assertThrows(BizException.class, () -> service.call(chief, "autowonder.list_workitem_executions",
                Map.of("createdFrom", "2026-11-02T00:00:00Z", "createdTo", "2026-11-05T00:00:00Z")));
    }

    @Test
    void traceDetailReadsReturnOriginalPayloadsAndMissingArtifactErrors() {
        when(dispatchDao.findById(10490L)).thenReturn(dispatch(10490L, WORKSPACE_ID, 99L, 40014L));
        var turn = new RuntimeTraceVO.Turn();
        turn.setOutput("完整回复");
        var observation = new RuntimeTraceVO.Observation();
        observation.setInput(Map.of("command", "git status"));
        observation.setOutput("clean");
        var activities = new RuntimeActivityTimelineVO();
        when(traceArtifacts.loadTurn(WORKSPACE_ID, 10490L, "turn:1")).thenReturn(turn);
        when(traceArtifacts.loadObservation(WORKSPACE_ID, 10490L, "tool:1")).thenReturn(observation);
        when(traceService.getActivities(WORKSPACE_ID, 10490L, null)).thenReturn(activities);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L,
                "traceId", "turn:1", "observationId", "tool:1");
        assertSame(turn, service.call(principal, TRACE_TOOLS.get(2), args));
        assertSame(observation, service.call(principal, TRACE_TOOLS.get(3), args));
        assertSame(activities, service.call(principal, TRACE_TOOLS.get(1), args));
        when(traceArtifacts.loadTurn(WORKSPACE_ID, 10490L, "turn:1"))
                .thenThrow(new BizException(ErrorCode.ARTIFACT_NOT_FOUND));
        assertEquals(ErrorCode.ARTIFACT_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.call(principal, TRACE_TOOLS.get(2), args)).getCode());
    }

    @Test
    void allTraceToolsRejectMissingDispatchAndOtherWorkspaceBeforeReadingStorage() {
        for (String tool : TRACE_TOOLS) {
            var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L);
            when(dispatchDao.findById(10490L)).thenReturn(null);
            assertEquals(ErrorCode.DISPATCH_NOT_FOUND.getCode(), assertThrows(BizException.class,
                    () -> service.call(principal, tool, args)).getCode());
            when(dispatchDao.findById(10490L)).thenReturn(dispatch(10490L, WORKSPACE_ID + 1, 99L, 40014L));
            assertEquals(ErrorCode.DISPATCH_NOT_FOUND.getCode(), assertThrows(BizException.class,
                    () -> service.call(principal, tool, args)).getCode());
        }
        verifyNoInteractions(traceService, traceArtifacts);
    }

    @Test
    void traceReadsCheckLiveMembershipAndScopedWorkspace() {
        var scoped = scopedPrincipal(WorkspaceAccessLevel.READ_ONLY);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenThrow(new BizException(ErrorCode.WORKSPACE_NOT_MEMBER));
        for (String tool : TRACE_TOOLS) {
            var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L);
            assertThrows(BizException.class, () -> service.call(principal, tool, args));
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                    () -> service.call(scoped, tool, Map.of("workspaceId", WORKSPACE_ID + 1,
                            "dispatchId", 10490L))).getCode());
        }
        verifyNoInteractions(traceService, traceArtifacts);
    }

    @Test
    void dispatchCredentialCanReadHistoryOfSameSubjectButCannotCrossSubjectOrSource() {
        var caller = dispatchPrincipal(-321L);
        when(dispatchDao.findById(10490L)).thenReturn(dispatch(10490L, WORKSPACE_ID, 99L, 40015L));
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L,
                "traceId", "turn:1", "observationId", "tool:1");
        when(traceService.get(WORKSPACE_ID, 10490L, null, null)).thenReturn(new RuntimeTraceVO());
        for (String tool : TRACE_TOOLS) service.call(caller, tool, args);
        clearInvocations(traceService, traceArtifacts);
        for (String tool : TRACE_TOOLS) {
            when(dispatchDao.findById(10490L)).thenReturn(dispatch(10490L, WORKSPACE_ID, 100L, 40015L));
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                    () -> service.call(caller, tool, args)).getCode());
            var runDispatch = dispatch(10490L, WORKSPACE_ID, 99L, 40015L);
            runDispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
            when(dispatchDao.findById(10490L)).thenReturn(runDispatch);
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                    () -> service.call(caller, tool, args)).getCode());
        }
        verifyNoInteractions(traceService, traceArtifacts);
    }

    @Test
    void workspaceAdminScheduledRunCanReadWorkitemTraceButOrdinaryRunCannot() {
        var caller = dispatchPrincipal(-321L);
        var scheduled = dispatch(321L, WORKSPACE_ID, 77L, 40014L);
        scheduled.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(scheduled);
        when(dispatchDao.findById(10490L)).thenReturn(dispatch(10490L, WORKSPACE_ID, 99L, 40015L));
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.call(caller, "autowonder.get_dispatch_activities", args)).getCode());
        var adminCaller = new McpAccessTokenService.Principal(
                WORKSPACE_ID, USER_ID, -321L, WorkspaceAccessLevel.ADMIN,
                McpAccessTokenService.CredentialType.DISPATCH);
        service.call(adminCaller, "autowonder.get_dispatch_activities", args);
        verify(traceService).getActivities(WORKSPACE_ID, 10490L, null);
        var otherSource = dispatch(10490L, WORKSPACE_ID, 99L, 40015L);
        otherSource.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(10490L)).thenReturn(otherSource);
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.call(adminCaller, "autowonder.get_dispatch_activities", args)).getCode());
    }

    @Test
    void taskDataAdminWritesUseRealWorkspaceOwnerAndRequiredPrivateSafeAudit() {
        var caller = principal(WorkspaceAccessLevel.ADMIN);
        var record = new com.aliyun.autowonder.taskdata.dto.TaskDataRecordVO();
        record.setId(905L);
        record.setVersion(0);
        var args = taskDataArgs();
        when(taskDataService.put(WORKSPACE_ID, "links", "workitem:128", 128L,
                args.get("value"), 0, USER_ID)).thenReturn(record);
        assertSame(record, service.call(caller, "autowonder.put_task_data", args));
        verify(taskDataOwners).findById(128L);
        verifyNoInteractions(workitemService);
        verifyNoInteractions(dispatchDao);
        var audit = (com.aliyun.autowonder.audit.AuditLogService)
                ReflectionTestUtils.getField(service, "auditLogService");
        var captor = ArgumentCaptor.forClass(com.aliyun.autowonder.audit.AuditLogRecord.class);
        verify(audit).recordRequired(captor.capture());
        var saved = captor.getValue();
        assertEquals("HUMAN", saved.getActorType());
        assertEquals(USER_ID, saved.getActorId());
        assertEquals(905L, saved.getTargetId());
        assertEquals("task_data_record", saved.getTargetType());
        assertEquals(128L, saved.getDetail().get("ownerWorkitemId"));
        assertFalse(saved.getDetail().toString().contains("private payload"));
    }

    @Test
    void taskDataMaintenanceRechecksAdminAndRejectsMachineAndConversationCredentials() {
        var args = taskDataArgs();
        for (var level : List.of(WorkspaceAccessLevel.READ_ONLY, WorkspaceAccessLevel.READ_WRITE)) {
            var caller = principal(level);
            for (String tool : List.of("autowonder.list_task_data", "autowonder.put_task_data")) {
                assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                        () -> service.call(caller, tool, args)).getCode());
            }
        }
        principal(WorkspaceAccessLevel.ADMIN);
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, WORKSPACE_ID, 99L, 128L));
        for (var type : List.of(McpAccessTokenService.CredentialType.DISPATCH,
                McpAccessTokenService.CredentialType.CONVERSATION)) {
            var caller = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, -321L,
                    WorkspaceAccessLevel.ADMIN, type);
            for (String tool : List.of("autowonder.list_task_data", "autowonder.put_task_data")) {
                assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                        () -> service.call(caller, tool, args)).getCode());
            }
        }
        verifyNoInteractions(taskDataService);
    }

    @Test
    void taskDataAdminReadsDelegateNamespaceCursorWithoutChangingOwnership() {
        var caller = principal(WorkspaceAccessLevel.ADMIN);
        var page = new com.aliyun.autowonder.taskdata.dto.TaskDataPageVO();
        page.setNextAfterId(90L);
        when(taskDataService.list(WORKSPACE_ID, "links", 80L, 1)).thenReturn(page);
        assertSame(page, service.call(caller, "autowonder.list_task_data", Map.of(
                "workspaceId", WORKSPACE_ID, "namespace", "links", "afterId", 80L, "limit", 1)));
        verifyNoInteractions(workitemService);
    }

    @Test
    void taskDataAdminRejectsFractionsOverflowMissingVersionAndReadonlyDomain() {
        var caller = principal(WorkspaceAccessLevel.ADMIN);
        for (String key : List.of("workspaceId", "ownerWorkitemId", "expectedVersion")) {
            for (Object invalid : List.of(new java.math.BigDecimal("1.5"),
                    new java.math.BigInteger("999999999999999999999"), -1L)) {
                var args = taskDataArgs();
                args.put(key, invalid);
                if (key.equals("workspaceId")) {
                    // Membership is checked before numeric argument validation.
                    when(workspaceService.activeAccessLevel(anyLong(), eq(USER_ID)))
                            .thenReturn(WorkspaceAccessLevel.ADMIN);
                }
                assertThrows(BizException.class, () -> service.call(caller, "autowonder.put_task_data", args));
            }
        }
        var missing = taskDataArgs();
        missing.remove("expectedVersion");
        assertThrows(BizException.class, () -> service.call(caller, "autowonder.put_task_data", missing));
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(Set.of(WorkspaceDomain.WORKITEM));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.call(caller, "autowonder.put_task_data", taskDataArgs())).getCode());
        verifyNoInteractions(taskDataService);
    }

    @Test
    void taskDataAdminDoesNotWriteWhenOwnerIsNotInWorkspace() {
        var caller = principal(WorkspaceAccessLevel.ADMIN);
        var foreign = new WorkitemDO();
        foreign.setTenantId(WORKSPACE_ID + 1);
        when(taskDataOwners.findById(128L)).thenReturn(foreign);
        assertEquals(ErrorCode.WORKITEM_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.call(caller, "autowonder.put_task_data", taskDataArgs())).getCode());
        var deleted = new WorkitemDO();
        deleted.setTenantId(WORKSPACE_ID);
        deleted.setDeletedAt(new Date());
        when(taskDataOwners.findById(128L)).thenReturn(deleted);
        assertThrows(BizException.class, () -> service.call(caller, "autowonder.put_task_data", taskDataArgs()));
        when(taskDataOwners.findById(128L)).thenReturn(null);
        assertThrows(BizException.class, () -> service.call(caller, "autowonder.put_task_data", taskDataArgs()));
        verifyNoInteractions(taskDataService);
    }

    @Test
    void taskDataAdminPreservesConflictOwnershipAndValidationFailures() {
        var caller = principal(WorkspaceAccessLevel.ADMIN);
        var failures = List.of(new com.aliyun.autowonder.taskdata.TaskDataConflictException("record version changed", null),
                new SecurityException("owner changed"), new IllegalArgumentException("invalid JSON"));
        var codes = List.of(ErrorCode.CONFLICT, ErrorCode.NO_PERMISSION, ErrorCode.MCP_TOOL_ARGUMENT_INVALID);
        for (int index = 0; index < failures.size(); index++) {
            doThrow(failures.get(index)).when(taskDataService)
                    .put(anyLong(), anyString(), anyString(), anyLong(), any(), anyInt(), anyLong());
            assertEquals(codes.get(index).getCode(), assertThrows(BizException.class,
                    () -> service.call(caller, "autowonder.put_task_data", taskDataArgs())).getCode());
        }
    }

    @Test
    void taskDataAdminAuditFailureRollsBackTheWriteTransaction() {
        var caller = principal(WorkspaceAccessLevel.ADMIN);
        var audit = (com.aliyun.autowonder.audit.AuditLogService)
                ReflectionTestUtils.getField(service, "auditLogService");
        doThrow(new IllegalStateException("audit unavailable")).when(audit).recordRequired(any());
        assertThrows(IllegalStateException.class,
                () -> service.call(caller, "autowonder.put_task_data", taskDataArgs()));
        var manager = (org.springframework.transaction.PlatformTransactionManager)
                ReflectionTestUtils.getField(service, "transactionManager");
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
    }

    private Map<String, Object> taskDataArgs() {
        return new HashMap<>(Map.of("workspaceId", WORKSPACE_ID, "namespace", "links",
                "key", "workitem:128", "ownerWorkitemId", 128L,
                "value", Map.of("note", "private payload"), "expectedVersion", 0));
    }

    @Test
    void workitemExecutionWindowUsesStableCursorAndIncludesRunningRows() {
        var caller = principal(WorkspaceAccessLevel.ADMIN);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID,
                "createdFrom", "2026-10-11T16:00:00Z", "createdTo", "2026-10-12T16:00:00Z", "size", 1);
        var first = dispatch(12L, WORKSPACE_ID, 10L, 40014L);
        first.setGmtCreate(java.util.Date.from(java.time.Instant.parse("2026-10-12T01:00:00Z")));
        first.setStatus("RUNNING");
        var second = dispatch(11L, WORKSPACE_ID, 9L, 40014L);
        second.setGmtCreate(first.getGmtCreate());
        second.setStatus("SUCCEEDED");
        when(dispatchDao.listWorkitemExecutionsCreatedBetween(eq(WORKSPACE_ID), any(), any(), isNull(), isNull(), eq(2)))
                .thenReturn(List.of(first, second));
        Map<?, ?> page = (Map<?, ?>) service.call(caller, "autowonder.list_workitem_executions", args);
        assertEquals("RUNNING", ((Map<?, ?>) ((List<?>) page.get("items")).get(0)).get("status"));
        assertEquals(first.getGmtCreate().getTime() + ":12", page.get("nextCursor"));
        var nextArgs = new java.util.HashMap<String, Object>(args);
        nextArgs.put("cursor", page.get("nextCursor"));
        when(dispatchDao.listWorkitemExecutionsCreatedBetween(eq(WORKSPACE_ID), any(), any(),
                eq(first.getGmtCreate()), eq(12L), eq(2))).thenReturn(List.of(second));
        Map<?, ?> lastPage = (Map<?, ?>) service.call(caller, "autowonder.list_workitem_executions", nextArgs);
        assertEquals(11L, ((Map<?, ?>) ((List<?>) lastPage.get("items")).get(0)).get("dispatchId"));
        assertNull(lastPage.get("nextCursor"));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.call(principal(WorkspaceAccessLevel.READ_WRITE),
                        "autowonder.list_workitem_executions", args)).getCode());
    }

    @Test
    void workitemExecutionScanReturnsStoredResumeModeVerbatim() {
        var caller = principal(WorkspaceAccessLevel.ADMIN);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID,
                "createdFrom", "2026-10-11T16:00:00Z", "createdTo", "2026-10-12T16:00:00Z");
        String[] modes = {"SIDE_INTERACTION", "CANONICAL_INTERACTION", "COMMENT_INTERACTION",
                "COMMENT_REWORK", "RECOVERY", null, "FUTURE_MODE"};
        List<DispatchDO> rows = new ArrayList<>();
        for (int index = 0; index < modes.length; index++) {
            var row = dispatch(20L - index, WORKSPACE_ID, 10L, 40014L);
            row.setGmtCreate(Date.from(Instant.parse("2026-10-12T01:00:00Z")));
            row.setStatus("SUCCEEDED");
            row.setResumeMode(modes[index]);
            rows.add(row);
        }
        when(dispatchDao.listWorkitemExecutionsCreatedBetween(eq(WORKSPACE_ID), any(), any(),
                isNull(), isNull(), eq(101))).thenReturn(rows);

        Map<?, ?> page = (Map<?, ?>) service.call(caller, "autowonder.list_workitem_executions", args);

        List<?> items = (List<?>) page.get("items");
        assertEquals(modes.length, items.size());
        for (int index = 0; index < modes.length; index++) {
            Map<?, ?> item = (Map<?, ?>) items.get(index);
            assertTrue(item.containsKey("resumeMode"), "resumeMode must always be present");
            assertEquals(modes[index], item.get("resumeMode"));
            assertEquals(20L - index, item.get("dispatchId"));
            assertEquals("SUCCEEDED", item.get("status"));
        }
        assertNull(page.get("nextCursor"));
    }

    @Test
    void deliveryRecoveryReturnsStoredResumeModeOnEveryExecution() throws Exception {
        var recoveryService = mock(com.aliyun.autowonder.dispatch.DispatchRecoveryService.class);
        ReflectionTestUtils.setField(service, "recoveryService", recoveryService);
        var interaction = new java.util.LinkedHashMap<String, Object>();
        interaction.put("dispatchId", 12L);
        interaction.put("status", "SUCCEEDED");
        interaction.put("resumeMode", "SIDE_INTERACTION");
        var plain = new java.util.LinkedHashMap<String, Object>();
        plain.put("dispatchId", 11L);
        plain.put("status", "SUCCEEDED");
        plain.put("resumeMode", null);
        var state = new java.util.LinkedHashMap<String, Object>();
        state.put("closed", false);
        state.put("executions", List.of(interaction, plain));
        state.put("restarts", List.of());
        state.put("canReopen", false);
        state.put("reopenReasonKey", "dispatch.recovery.cancel_pending");
        when(recoveryService.state(WORKSPACE_ID, 10L)).thenReturn(state);

        Map<?, ?> result = (Map<?, ?>) service.call(principal, "autowonder.get_delivery_recovery",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 10L));

        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        ReflectionTestUtils.setField(service, "objectMapper", mapper);
        var packed = (Map<?, ?>) service.call(principal, "autowonder.get_delivery_recovery",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 10L, "compressed", true));
        assertEquals(10L, packed.get("workitemId"));
        assertEquals("gzip+base64", packed.get("encoding"));
        byte[] compressed = java.util.Base64.getDecoder().decode((String) packed.get("contentBase64"));
        try (var gzip = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(compressed))) {
            byte[] bytes = gzip.readAllBytes();
            assertEquals(bytes.length, packed.get("sizeBytes"));
            assertEquals(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(bytes)), packed.get("sha256"));
            org.junit.jupiter.api.Assertions.assertArrayEquals(mapper.writeValueAsBytes(result), bytes);
        }

        List<?> executions = (List<?>) result.get("executions");
        assertEquals("SIDE_INTERACTION", ((Map<?, ?>) executions.get(0)).get("resumeMode"));
        assertTrue(((Map<?, ?>) executions.get(1)).containsKey("resumeMode"));
        assertNull(((Map<?, ?>) executions.get(1)).get("resumeMode"));
        assertEquals(Boolean.FALSE, result.get("closed"));
        assertEquals("dispatch.recovery.cancel_pending", result.get("reopenReasonKey"));
    }

    @Test
    void compressedDeliveryRecoveryWrapsSerializationFailure() {
        var recoveryService = mock(com.aliyun.autowonder.dispatch.DispatchRecoveryService.class);
        ReflectionTestUtils.setField(service, "recoveryService", recoveryService);
        var state = new java.util.LinkedHashMap<String, Object>();
        state.put("closed", false);
        when(recoveryService.state(WORKSPACE_ID, 10L)).thenReturn(state);
        var failing = new com.fasterxml.jackson.databind.ObjectMapper() {
            @Override
            public byte[] writeValueAsBytes(Object value) throws com.fasterxml.jackson.core.JsonProcessingException {
                throw new com.fasterxml.jackson.databind.JsonMappingException(
                        (java.io.Closeable) null, "serialization failed");
            }
        };
        ReflectionTestUtils.setField(service, "objectMapper", failing);

        assertThrows(java.io.UncheckedIOException.class, () -> service.call(principal,
                "autowonder.get_delivery_recovery",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 10L, "compressed", true)));
    }

    @Test
    void explicitCheckpointRestoreRequiresPersonalRetryAndDelegatesTheExactSource() {
        var recovery = mock(com.aliyun.autowonder.dispatch.DispatchRecoveryService.class);
        var dispatches = mock(com.aliyun.autowonder.dispatch.DispatchService.class);
        ReflectionTestUtils.setField(service, "recoveryService", recovery);
        ReflectionTestUtils.setField(service, "recoveryDispatchService", dispatches);
        var args = new java.util.HashMap<String, Object>(Map.of("workspaceId", WORKSPACE_ID,
                "workitemId", 10L, "dispatchId", 58L, "restoreFromDispatchId", 55L, "action", "retry"));
        service.call(principal, "autowonder.control_delivery", args);
        verify(dispatches).restoreFromDispatch(WORKSPACE_ID, 10L, 58L, 55L, USER_ID);
        verify(dispatches, never()).continueDispatch(anyLong(), anyLong(), anyLong(), anyLong());
        clearInvocations(dispatches, recovery);
        args.put("force", true);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.control_delivery", args));
        args.remove("force"); args.put("action", "cancel");
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.control_delivery", args));
        verifyNoInteractions(dispatches, recovery);
    }

    @Test
    void reconstructedCheckpointRequiresLivePersonalAdminAndNeverFallsBackToOrdinaryRetry() {
        var recovery=mock(com.aliyun.autowonder.dispatch.DispatchRecoveryService.class);
        var dispatches=mock(com.aliyun.autowonder.dispatch.DispatchService.class);
        ReflectionTestUtils.setField(service,"recoveryService",recovery);
        ReflectionTestUtils.setField(service,"recoveryDispatchService",dispatches);
        var args=new java.util.HashMap<String,Object>(Map.of("workspaceId",WORKSPACE_ID,"workitemId",10L,
                "dispatchId",58L,"restoreFromDispatchId",55L,"action","retry",
                "reconstructedCheckpointBase64","AQID","reconstructedCheckpointSha256","a".repeat(64)));
        assertThrows(BizException.class,()->service.call(principal,"autowonder.control_delivery",args));
        verifyNoInteractions(dispatches,recovery);
        var admin=principal(WorkspaceAccessLevel.ADMIN);
        service.call(admin,"autowonder.control_delivery",args);
        verify(dispatches).restoreFromReconstructedCheckpoint(eq(WORKSPACE_ID),eq(10L),eq(58L),eq(55L),eq(USER_ID),
                argThat(bytes->java.util.Arrays.equals(bytes,new byte[]{1,2,3})),eq("a".repeat(64)));
        verify(dispatches,never()).continueDispatch(anyLong(),anyLong(),anyLong(),anyLong());
        clearInvocations(dispatches,recovery);args.put("force",true);
        assertThrows(BizException.class,()->service.call(admin,"autowonder.control_delivery",args));
        args.remove("force");args.remove("restoreFromDispatchId");
        assertThrows(BizException.class,()->service.call(admin,"autowonder.control_delivery",args));
        verifyNoInteractions(dispatches,recovery);
    }

    @Test
    @SuppressWarnings("unchecked")
    void executionQuerySchemasDeclareAlwaysPresentNullableResumeMode() {
        Map<String, Object> scanItem = (Map<String, Object>) property(
                outputSchemaFor("autowonder.list_workitem_executions"), "items").get("items");
        assertEquals(List.of("string", "null"), property(scanItem, "resumeMode").get("type"));
        assertTrue(((List<?>) scanItem.get("required")).contains("resumeMode"));

        var shapes = (List<Map<String, Object>>) outputSchemaFor("autowonder.get_delivery_recovery").get("oneOf");
        Map<String, Object> recovery = shapes.get(0);
        assertTrue(((List<?>) shapes.get(1).get("required")).contains("sha256"));
        assertEquals(Set.of("closed", "executions", "restarts", "canReopen", "reopenReasonKey"),
                Set.copyOf((List<?>) recovery.get("required")));
        Map<String, Object> execution = (Map<String, Object>) property(recovery, "executions").get("items");
        assertEquals(List.of("string", "null"), property(execution, "resumeMode").get("type"));
        assertTrue(((List<?>) execution.get("required")).contains("resumeMode"));

        for (String tool : List.of("autowonder.list_workitem_executions", "autowonder.get_delivery_recovery")) {
            var described = service.listTools().stream()
                    .filter(item -> item.getName().equals(tool)).findFirst().orElseThrow();
            assertTrue(described.getDescription().contains("resumeMode"), tool);
        }
    }

    @Test
    void traceReadsHonorScheduledTaskCapabilityGate() {
        var target = dispatch(10490L, WORKSPACE_ID, 99L, 40014L);
        target.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(10490L)).thenReturn(target);
        doThrow(new BizException(ErrorCode.SCHEDULED_TASK_SCHEMA_NOT_READY))
                .when(capabilityGuard).requireAvailable("mcp");
        for (String tool : TRACE_TOOLS) {
            assertEquals(ErrorCode.SCHEDULED_TASK_SCHEMA_NOT_READY.getCode(), assertThrows(BizException.class,
                    () -> service.call(principal, tool,
                            Map.of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L))).getCode());
        }
        verifyNoInteractions(traceService, traceArtifacts);
    }

    @Test
    void traceArgumentsRejectNonPositiveIdNegativeCursorAndMissingDetailId() {
        for (String tool : TRACE_TOOLS) {
            for (long id : List.of(0L, -1L)) {
                assertThrows(BizException.class, () -> service.call(principal, tool,
                        Map.of("workspaceId", WORKSPACE_ID, "dispatchId", id)));
            }
        }
        when(dispatchDao.findById(10490L)).thenReturn(dispatch(10490L, WORKSPACE_ID, 99L, 40014L));
        assertThrows(BizException.class, () -> service.call(principal, TRACE_TOOLS.get(0),
                Map.of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L, "afterSeq", -1L)));
        for (String tool : TRACE_TOOLS.subList(2, 4)) {
            assertThrows(BizException.class, () -> service.call(principal, tool,
                    Map.of("workspaceId", WORKSPACE_ID, "dispatchId", 10490L)));
        }
        verifyNoInteractions(traceService, traceArtifacts);
    }

    @Test
    void readOnlyCatalogContainsEveryAndOnlyQueryTool() {
        Set<String> expectedReadOnly = Set.of(
                "autowonder.get_dispatch_runtime_trace",
                "autowonder.get_dispatch_activities",
                "autowonder.get_dispatch_turn",
                "autowonder.get_dispatch_observation",
                "autowonder.list_projects",
                "autowonder.get_current_user",
                "autowonder.get_workspace_membership",
                "autowonder.list_workspace_members",
                "autowonder.list_workitems",
                "autowonder.get_workitem",
                "autowonder.get_workitem_metadata",
                "autowonder.list_workitem_comments",
                "autowonder.list_workitem_watchers",
                "autowonder.list_workitem_documents",
                "autowonder.list_status_templates",
                "autowonder.get_status_template",
                "autowonder.list_sdlcs",
                "autowonder.get_sdlc",
                "autowonder.list_agents",
                "autowonder.get_agent",
                "autowonder.get_agent_version",
                "autowonder.get_agent_version_status",
                "autowonder.list_skills",
                "autowonder.get_skill",
                "autowonder.inspect_skill_package",
                "autowonder.list_platform_skills",
                "autowonder.list_categories",
                "autowonder.get_category",
                "autowonder.search_memories",
                "autowonder.get_memory",
                "autowonder.list_repos",
                "autowonder.get_repo",
                "autowonder.list_repo_relations",
                "autowonder.list_squads",
                "autowonder.get_squad",
                "autowonder.list_scheduled_tasks",
                "autowonder.get_scheduled_task",
                "autowonder.get_scheduled_task_run",
                "autowonder.list_scheduled_task_runs",
                "autowonder.list_executors",
                "autowonder.get_executor",
                "autowonder.list_executor_client_kinds",
                "autowonder.get_executor_launch_options",
                "autowonder.get_executor_launch_config",
                "autowonder.get_delivery_recovery",
                "autowonder.get_dispatch_diagnostics",
                "autowonder.read_dispatch_diagnostic",
                "autowonder.list_harness_templates",
                "autowonder.get_harness_template",
                "autowonder.get_workspace_onboarding",
                "autowonder.get_harness_initialization",
                "autowonder.get_workspace_configuration",
                "autowonder.get_workspace_initialization",
                "autowonder.check_workspace_readiness",
                "autowonder.workitem_cli_download_token",
                "autowonder.watch_workitem",
                "autowonder.get_workitem_timeline",
                "autowonder.get_workitem_clarifications",
                "autowonder.get_workitem_participants",
                "autowonder.get_workitem_delivery_progress",
                "autowonder.list_environment_variables",
                "autowonder.get_insights_work_hours",
                "autowonder.list_skill_package_files",
                "autowonder.get_skill_package_file",
                "autowonder.download_skill_package",
                "autowonder.get_executor_model_upgrade_policy");
        Set<String> fullCatalog = service.listTools().stream()
                .map(McpToolVO::getName)
                .collect(java.util.stream.Collectors.toSet());
        Set<String> readOnlyCatalog =
                service.listTools(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY)).stream()
                        .map(McpToolVO::getName)
                        .collect(java.util.stream.Collectors.toSet());

        assertEquals(expectedReadOnly, readOnlyCatalog);
        Set<String> readWriteCatalog =
                service.listTools(scopedPrincipal(WorkspaceAccessLevel.READ_WRITE)).stream()
                        .map(McpToolVO::getName)
                        .collect(java.util.stream.Collectors.toSet());
        Set<String> adminCatalog =
                service.listTools(scopedPrincipal(WorkspaceAccessLevel.ADMIN)).stream()
                        .map(McpToolVO::getName)
                        .collect(java.util.stream.Collectors.toSet());

        // 执行器运维工具随角色只读域治理（READ_WRITE）；令牌与启动命令携带凭证语义，仍要求 ADMIN；
        // 项目分类维护要求 ADMIN；代管他人关注（添加/移除）同样收在管理员边界内。
        Set<String> adminOnlyTools = Set.of(
                "autowonder.list_task_data", "autowonder.put_task_data",
                "autowonder.list_workitem_executions",
                "autowonder.add_workitem_watcher", "autowonder.remove_workitem_watcher",
                "autowonder.batch_add_workitem_watchers", "autowonder.batch_remove_workitem_watchers",
                "autowonder.create_category", "autowonder.update_category", "autowonder.delete_category",
                "autowonder.get_executor_token",
                "autowonder.build_executor_launch_command",
                "autowonder.list_runtimes", "autowonder.create_managed_executor",
                "autowonder.create_environment_variable", "autowonder.update_environment_variable",
                "autowonder.update_insights_work_hours",
                "autowonder.preview_executor_launch_command");
        // 普通会话不展示空间生命周期或审批配置；可信平台 Chief 的补充目录单独验证。
        Set<String> hiddenFromOrdinaryConversations = new java.util.HashSet<>(WORKSPACE_LIFECYCLE_TOOLS);
        hiddenFromOrdinaryConversations.addAll(APPROVAL_POLICY_TOOLS);
        hiddenFromOrdinaryConversations.addAll(Set.of("autowonder.join_discussion", "autowonder.read_discussion",
                "autowonder.post_discussion_message"));
        Set<String> hiddenFromReadWrite = new java.util.HashSet<>(fullCatalog);
        hiddenFromReadWrite.removeAll(readWriteCatalog);
        Set<String> expectedHidden = new java.util.HashSet<>(adminOnlyTools);
        expectedHidden.addAll(hiddenFromOrdinaryConversations);
        expectedHidden.addAll(RUNTIME_OPERATOR_TOOLS);
        assertEquals(expectedHidden, hiddenFromReadWrite);
        Set<String> expectedAdmin = new java.util.HashSet<>(fullCatalog);
        expectedAdmin.removeAll(hiddenFromOrdinaryConversations);
        expectedAdmin.removeAll(RUNTIME_OPERATOR_TOOLS);
        assertEquals(expectedAdmin, adminCatalog);
        assertEquals(184, fullCatalog.size());
        assertEquals(149, readWriteCatalog.size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void currentUserReportsOwnerProfileAndCredentialScope() {
        var userService = mock(com.aliyun.autowonder.user.UserService.class);
        var profile = new com.aliyun.autowonder.user.dto.UserProfileVO();
        profile.setId(USER_ID);
        profile.setUsername("alice");
        profile.setNickname("Alice");
        profile.setEmail("alice@example.com");
        profile.setPhone("13800000000");
        profile.setCanCreateWorkspace(true);
        when(userService.getProfile(USER_ID)).thenReturn(profile);
        ReflectionTestUtils.setField(service, "userService", userService);

        Map<String, Object> personal = (Map<String, Object>) call(principal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.get_current_user", Map.of());
        assertEquals(USER_ID, personal.get("id"));
        assertEquals("alice", personal.get("username"));
        assertEquals("Alice", personal.get("nickname"));
        assertEquals("alice@example.com", personal.get("email"));
        assertEquals("13800000000", personal.get("phone"));
        assertEquals(true, personal.get("canCreateWorkspace"));
        assertEquals("LONG_LIVED", personal.get("credentialType"));
        assertNull(personal.get("workspaceId"));
        assertNull(personal.get("accessLevel"));

        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_WRITE);
        Map<String, Object> scoped = (Map<String, Object>) call(
                scopedPrincipal(WorkspaceAccessLevel.READ_WRITE), "autowonder.get_current_user", Map.of());
        assertEquals(WORKSPACE_ID, scoped.get("workspaceId"));
        assertEquals("READ_WRITE", scoped.get("accessLevel"));
        assertEquals("CONVERSATION", scoped.get("credentialType"));
        verify(userService, times(2)).getProfile(USER_ID);
    }

    @Test
    @SuppressWarnings("unchecked")
    void workspaceMemberToolsReadMembershipAndDirectory() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_ONLY);
        var membership = new com.aliyun.autowonder.workspace.dto.CurrentMembershipVO();
        membership.setUserId(USER_ID);
        membership.setAccessLevel(WorkspaceAccessLevel.READ_ONLY);
        membership.setRoleCode("READ_ONLY");
        when(workspaceService.currentMembership(WORKSPACE_ID, USER_ID)).thenReturn(membership);
        var member = new com.aliyun.autowonder.workspace.dto.MemberVO();
        member.setUserId(8L);
        member.setUsername("alice");
        when(workspaceService.listMembers(WORKSPACE_ID, "ali", 8L, 2, 5))
                .thenReturn(new PageResult<>(List.of(member), 3, 2, 5));

        var caller = scopedPrincipal(WorkspaceAccessLevel.READ_ONLY);
        assertSame(membership, call(caller, "autowonder.get_workspace_membership", Map.of()));

        Map<String, Object> directory = (Map<String, Object>) call(caller,
                "autowonder.list_workspace_members",
                Map.of("keyword", "ali", "userId", 8L, "page", 2, "size", 5));
        assertEquals(List.of(member), directory.get("items"));
        assertEquals(2, directory.get("page"));
        assertEquals(5, directory.get("size"));
        assertEquals(3L, directory.get("total"));
    }

    @Test
    void workspaceMemberToolsRejectInvalidFiltersAndNonMembers() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_ONLY);
        var caller = scopedPrincipal(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> call(caller, "autowonder.list_workspace_members",
                Map.of("page", 0)));
        assertThrows(BizException.class, () -> call(caller, "autowonder.list_workspace_members",
                Map.of("size", 0)));
        assertThrows(BizException.class, () -> call(caller, "autowonder.list_workspace_members",
                Map.of("size", 101)));
        assertThrows(BizException.class, () -> call(caller, "autowonder.list_workspace_members",
                Map.of("userId", 0L)));
        verify(workspaceService, never()).listMembers(anyLong(), any(), any(), anyInt(), anyInt());

        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenThrow(new BizException(ErrorCode.WORKSPACE_NOT_MEMBER));
        assertThrows(BizException.class, () -> call(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.get_workspace_membership", Map.of()));
        assertThrows(BizException.class, () -> call(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.list_workspace_members", Map.of()));
    }

    @Test
    void dispatchMemberDirectoryStopsReadingWhenTheCallerLosesMembership() {
        var dispatch = dispatchPrincipal(-321L);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_ONLY);
        when(workspaceService.listMembers(WORKSPACE_ID, null, null, 1, 20))
                .thenReturn(new PageResult<>(List.of(), 0, 1, 20));
        assertNotNull(call(dispatch, "autowonder.list_workspace_members", Map.of()));

        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenThrow(new BizException(ErrorCode.WORKSPACE_NOT_MEMBER));
        assertEquals(ErrorCode.WORKSPACE_NOT_MEMBER.getCode(), assertThrows(BizException.class,
                () -> call(dispatch, "autowonder.list_workspace_members", Map.of())).getCode());
        verify(workspaceService, times(1)).listMembers(WORKSPACE_ID, null, null, 1, 20);
    }

    @Test
    void userMemberToolsDeclareObjectSchemasAndSitInTheCapabilityCatalog() {
        assertEquals("object", outputSchemaFor("autowonder.get_current_user").get("type"));
        assertEquals("object", outputSchemaFor("autowonder.get_workspace_membership").get("type"));
        Map<String, Object> members = properties(outputSchemaFor("autowonder.list_workspace_members"));
        assertTrue(Set.of("items", "page", "size", "total").stream().allMatch(members::containsKey));
        assertTrue(properties(outputSchemaFor("autowonder.get_current_user"))
                .containsKey("credentialType"));

        var memberTool = service.listTools().stream()
                .filter(tool -> "autowonder.list_workspace_members".equals(tool.getName()))
                .findFirst().orElseThrow();
        assertTrue(((List<?>) memberTool.getInputSchema().get("required")).contains("workspaceId"));

        var group = new PlatformSkillCatalog().get("autowonder-user-directory");
        var tools = com.aliyun.autowonder.json.JSON.parseObject(group.getInstallSpec())
                .getJSONArray("tools");
        Set<String> names = new java.util.LinkedHashSet<>();
        tools.forEach(tool -> names.add(String.valueOf(tool)));
        assertEquals(Set.of("autowonder.get_current_user", "autowonder.get_workspace_membership",
                "autowonder.list_workspace_members"), names);
        Set<String> catalogNames = service.listTools().stream()
                .map(McpToolVO::getName)
                .collect(java.util.stream.Collectors.toSet());
        assertTrue(catalogNames.containsAll(names));
    }

    @Test
    void harnessExecutionToolsRequireConversationCredential() {
        var harness = mock(com.aliyun.autowonder.harness.HarnessToolService.class);
        when(harness.initialize(anyLong(), anyLong(), any())).thenReturn(Map.of("status", "SUCCEEDED"));
        ReflectionTestUtils.setField(service, "harnessToolService", harness);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "snapshotId", "1", "snapshotHash", "h");

        var longLived = new McpAccessTokenService.Principal(null, USER_ID, 55L,
                null, McpAccessTokenService.CredentialType.LONG_LIVED);
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.call(longLived, "autowonder.initialize_harness", args)).getCode());
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.call(longLived, "autowonder.apply_workspace_configuration", args)).getCode());

        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);
        assertEquals("SUCCEEDED", ((Map<?, ?>) service.call(conversation,
                "autowonder.initialize_harness", args)).get("status"));
        verify(harness).initialize(anyLong(), anyLong(), any());
    }

    @Test
    void questionToolIsListedOnlyWhenServiceReportsAvailable() {
        var questionTool = mock(com.aliyun.autowonder.conversation.ConversationQuestionToolService.class);
        ReflectionTestUtils.setField(service, "questionTool", questionTool);
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_WRITE, McpAccessTokenService.CredentialType.CONVERSATION,
                new McpAccessTokenService.ExecutionScope(11, 12, 3, 14, 15, 16));

        when(questionTool.isAvailable(conversation)).thenReturn(true);
        assertTrue(service.listTools(conversation).stream()
                .map(McpToolVO::getName).anyMatch("autowonder.ask_user_question"::equals));

        when(questionTool.isAvailable(conversation)).thenReturn(false);
        assertFalse(service.listTools(conversation).stream()
                .map(McpToolVO::getName).anyMatch("autowonder.ask_user_question"::equals));
    }

    @Test
    void questionToolCallDelegatesToAskService() {
        var questionTool = mock(com.aliyun.autowonder.conversation.ConversationQuestionToolService.class);
        ReflectionTestUtils.setField(service, "questionTool", questionTool);
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_WRITE, McpAccessTokenService.CredentialType.CONVERSATION,
                new McpAccessTokenService.ExecutionScope(11, 12, 3, 14, 15, 16));
        Map<String, Object> args = Map.of("questions", List.of(Map.of("question", "选哪个",
                "options", List.of(Map.of("label", "A"), Map.of("label", "B")))));
        Map<String, Object> answer = Map.of("status", "answered", "answers", Map.of("q1", "A"));
        when(questionTool.ask(conversation, args)).thenReturn(answer);

        assertEquals(answer, service.call(conversation, "autowonder.ask_user_question", args));
    }

    @Test
    void questionToolCallFailsClosedWhenServiceMissing() {
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_WRITE, McpAccessTokenService.CredentialType.CONVERSATION,
                new McpAccessTokenService.ExecutionScope(11, 12, 3, 14, 15, 16));

        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.call(conversation, "autowonder.ask_user_question", Map.of())).getCode());
    }

    @Test
    void installBundledOnboardingSkillReusesExisting() {
        var harness = mock(com.aliyun.autowonder.harness.HarnessToolService.class);
        ReflectionTestUtils.setField(service, "harnessToolService", harness);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var existing = new com.aliyun.autowonder.skill.dto.SkillVO();
        existing.setId(777L);
        existing.setName("AutoWonder 工作空间初始化");
        when(skillService.findByTypeAndName(WORKSPACE_ID, "SKILL", "AutoWonder 工作空间初始化"))
                .thenReturn(existing);
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);

        Object result = service.call(conversation, "autowonder.install_platform_skill",
                Map.of("workspaceId", WORKSPACE_ID, "skillId", "initialize-autowonder-workspace"));

        assertEquals(777L, ((com.aliyun.autowonder.skill.dto.SkillVO) result).getId());
        verify(skillPackageService, org.mockito.Mockito.never()).packDirectory(any());
        verify(skillService, org.mockito.Mockito.never()).list(anyLong(), anyString(), anyInt(), anyInt());
    }

    @Test
    void installBundledOnboardingSkillReusesRecordNamedAfterPackage() {
        var harness = mock(com.aliyun.autowonder.harness.HarnessToolService.class);
        ReflectionTestUtils.setField(service, "harnessToolService", harness);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var existing = new com.aliyun.autowonder.skill.dto.SkillVO();
        existing.setId(779L);
        existing.setName("initialize-autowonder-workspace");
        // 包安装后的记录名取自 SKILL.md 清单，按目录 id 才能命中
        when(skillService.findByTypeAndName(WORKSPACE_ID, "SKILL", "initialize-autowonder-workspace"))
                .thenReturn(existing);
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);

        Object result = service.call(conversation, "autowonder.install_platform_skill",
                Map.of("workspaceId", WORKSPACE_ID, "skillId", "initialize-autowonder-workspace"));

        assertEquals(779L, ((com.aliyun.autowonder.skill.dto.SkillVO) result).getId());
        verify(skillPackageService, org.mockito.Mockito.never()).packDirectory(any());
        verify(skillPackageService, org.mockito.Mockito.never()).uploadMcpPackage(any(), any(), any(), any(),
                any(), any(), any(), anyLong());
    }

    @Test
    void installBundledOnboardingSkillReusesLegacyCodexRecord() {
        var harness = mock(com.aliyun.autowonder.harness.HarnessToolService.class);
        ReflectionTestUtils.setField(service, "harnessToolService", harness);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var legacy = new com.aliyun.autowonder.skill.dto.SkillVO();
        legacy.setId(776L);
        legacy.setName("AutoWonder 工作空间初始化");
        legacy.setType(PlatformSkillCatalog.LEGACY_PLATFORM_SKILL_TYPE);
        when(skillService.findByTypeAndName(WORKSPACE_ID, PlatformSkillCatalog.LEGACY_PLATFORM_SKILL_TYPE,
                "AutoWonder 工作空间初始化")).thenReturn(legacy);
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);

        Object result = service.call(conversation, "autowonder.install_platform_skill",
                Map.of("workspaceId", WORKSPACE_ID, "skillId", "initialize-autowonder-workspace"));

        assertEquals(776L, ((com.aliyun.autowonder.skill.dto.SkillVO) result).getId());
        verify(skillPackageService, org.mockito.Mockito.never()).packDirectory(any());
        verify(skillPackageService, org.mockito.Mockito.never()).createFromUploadedPackage(any(), any(), any(),
                any(), any(), any(), any(), anyLong(), anyLong());
    }

    @Test
    void installBundledOnboardingSkillCreatesPackage() {
        var harness = mock(com.aliyun.autowonder.harness.HarnessToolService.class);
        when(harness.onboardingSkillFiles()).thenReturn(Map.of("SKILL.md", "# skill"));
        ReflectionTestUtils.setField(service, "harnessToolService", harness);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        when(skillPackageService.packDirectory(any())).thenReturn(new byte[]{1, 2});
        when(skillPackageService.uploadMcpPackage(any(), any(), any(), any(), any(), any(), any(), anyLong()))
                .thenReturn(new com.aliyun.autowonder.skill.SkillPackageService.UploadedPackage(
                        "oss://pkg", "pkg.zip", 2L, "md5", "sha", "SKILL", "name", "desc"));
        var created = new com.aliyun.autowonder.skill.dto.SkillVO();
        created.setId(778L);
        when(skillPackageService.createFromUploadedPackage(any(), any(), any(), any(), any(), any(), any(),
                anyLong(), anyLong())).thenReturn(created);
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);

        Object result = service.call(conversation, "autowonder.install_platform_skill",
                Map.of("workspaceId", WORKSPACE_ID, "skillId", "initialize-autowonder-workspace"));

        assertEquals(778L, ((com.aliyun.autowonder.skill.dto.SkillVO) result).getId());
        verify(skillPackageService).uploadMcpPackage(org.mockito.ArgumentMatchers.contains(".zip"), any(),
                org.mockito.ArgumentMatchers.eq("SKILL"), any(), any(), any(), any(), anyLong());
    }

    @Test
    void installPlatformSkillCreatesCanonicalTypeRecord() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var created = new com.aliyun.autowonder.skill.dto.SkillVO();
        created.setId(901L);
        created.setType("SKILL");
        when(skillService.create(any(), eq(WORKSPACE_ID), eq(USER_ID))).thenReturn(created);
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);

        Object result = service.call(conversation, "autowonder.install_platform_skill",
                Map.of("workspaceId", WORKSPACE_ID, "skillId", "autowonder-workitem-operator"));

        assertEquals(901L, ((com.aliyun.autowonder.skill.dto.SkillVO) result).getId());
        var request = ArgumentCaptor.forClass(com.aliyun.autowonder.skill.dto.CreateSkillRequest.class);
        verify(skillService).create(request.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals("SKILL", request.getValue().getType());
        assertEquals("AutoWonder Workitem Operator", request.getValue().getName());
        verify(skillService).findByTypeAndName(WORKSPACE_ID, "SKILL", "AutoWonder Workitem Operator");
        verify(skillService).findByTypeAndName(WORKSPACE_ID, PlatformSkillCatalog.LEGACY_PLATFORM_SKILL_TYPE,
                "AutoWonder Workitem Operator");
        verify(skillService, org.mockito.Mockito.never()).list(anyLong(), anyString(), anyInt(), anyInt());
    }

    @Test
    void installPlatformSkillReusesLegacyCodexRecord() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var legacy = new com.aliyun.autowonder.skill.dto.SkillVO();
        legacy.setId(902L);
        legacy.setName("AutoWonder Workitem Operator");
        legacy.setType(PlatformSkillCatalog.LEGACY_PLATFORM_SKILL_TYPE);
        when(skillService.findByTypeAndName(WORKSPACE_ID, PlatformSkillCatalog.LEGACY_PLATFORM_SKILL_TYPE,
                "AutoWonder Workitem Operator")).thenReturn(legacy);
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);

        Object result = service.call(conversation, "autowonder.install_platform_skill",
                Map.of("workspaceId", WORKSPACE_ID, "skillId", "autowonder-workitem-operator"));

        assertEquals(902L, ((com.aliyun.autowonder.skill.dto.SkillVO) result).getId());
        verify(skillService, org.mockito.Mockito.never()).create(any(), anyLong(), anyLong());
    }

    @Test
    void installPlatformSkillDuplicateWithoutExistingRecordRethrows() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        when(skillService.create(any(), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenThrow(new BizException(ErrorCode.SKILL_DUPLICATE_NAME));
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);

        BizException failure = assertThrows(BizException.class, () -> service.call(conversation,
                "autowonder.install_platform_skill", Map.of("workspaceId", WORKSPACE_ID,
                        "skillId", "autowonder-workitem-operator")));

        assertEquals(ErrorCode.SKILL_DUPLICATE_NAME.getCode(), failure.getCode());
    }

    @Test
    void installPlatformSkillPropagatesCreationFailureOtherThanDuplicate() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        when(skillService.create(any(), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenThrow(new BizException(ErrorCode.SKILL_TYPE_REQUIRED));
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);

        BizException failure = assertThrows(BizException.class, () -> service.call(conversation,
                "autowonder.install_platform_skill", Map.of("workspaceId", WORKSPACE_ID,
                        "skillId", "autowonder-workitem-operator")));

        assertEquals(ErrorCode.SKILL_TYPE_REQUIRED.getCode(), failure.getCode());
    }

    @Test
    void resumeHarnessToolsRejectMachineCredentials() {
        var harness = mock(com.aliyun.autowonder.harness.HarnessToolService.class);
        ReflectionTestUtils.setField(service, "harnessToolService", harness);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var longLived = new McpAccessTokenService.Principal(null, USER_ID, 55L,
                null, McpAccessTokenService.CredentialType.LONG_LIVED);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "runId", "1");
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.call(longLived, "autowonder.resume_harness_initialization", args)).getCode());
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.call(longLived, "autowonder.resume_workspace_configuration", args)).getCode());
    }

    @Test
    void missingHarnessDependencyReturnsTemplateUnavailable() {
        ReflectionTestUtils.setField(service, "harnessToolService", null);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var conversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.CONVERSATION);
        BizException failure = assertThrows(BizException.class, () -> service.call(conversation,
                "autowonder.list_harness_templates", Map.of("workspaceId", WORKSPACE_ID)));
        assertEquals(ErrorCode.HARNESS_TEMPLATE_UNAVAILABLE.getCode(), failure.getCode());
    }

    @Test
    void chiefOwnerCanDirectlyInitializeButOtherWritesAndUnauthorizedScopesStayBlocked() {
        var harness = mock(com.aliyun.autowonder.harness.HarnessToolService.class);
        var plans = mock(com.aliyun.autowonder.conversation.PlatformActionPlanService.class);
        ReflectionTestUtils.setField(service, "harnessToolService", harness);
        ReflectionTestUtils.setField(service, "platformPlans", plans);
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(true);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var principal = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "snapshotId", "1", "snapshotHash", "hash");
        when(harness.initialize(WORKSPACE_ID, USER_ID, args)).thenReturn(Map.of("status", "SUCCEEDED"));
        assertEquals(Map.of("status", "SUCCEEDED"), service.call(principal, "autowonder.initialize_harness", args));
        verify(harness).initialize(WORKSPACE_ID, USER_ID, args);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.apply_workspace_configuration", args));
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.initialize_harness",
                Map.of("workspaceId", WORKSPACE_ID + 1, "snapshotId", "1", "snapshotHash", "hash")));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.initialize_harness", args));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(java.util.Set.of(WorkspaceDomain.CONVERSATION));
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.initialize_harness", args));
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(java.util.Set.of());
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(false);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.initialize_harness", args));
        verifyNoMoreInteractions(harness);
    }

    @Test
    void chiefActionPlanDescriptionPreservesUnifiedInitializationException() {
        var plans = mock(com.aliyun.autowonder.conversation.PlatformActionPlanService.class);
        ReflectionTestUtils.setField(service, "platformPlans", plans);
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(true);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var principal = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);
        String description = service.listTools(principal).stream()
                .filter(tool -> tool.getName().equals(com.aliyun.autowonder.conversation.PlatformActionPlanService.PROPOSE_TOOL))
                .findFirst().orElseThrow().getDescription();

        assertTrue(description.contains("autowonder.initialize_workspace"));
        assertTrue(description.contains("autowonder.resume_workspace_initialization"));
        assertTrue(description.contains("autowonder.build_executor_launch_command"));
        assertTrue(description.contains("live permission and scope checks"));
        assertTrue(description.contains("Other writes require owner confirmation in the platform UI"));
        assertFalse(description.contains("never execute writes yourself"));
    }

    @Test
    void chiefOwnerCanInitializeWorkspaceWithLivePermissionAndPreservedScopeChecks() {
        var harness = mock(com.aliyun.autowonder.harness.HarnessWorkspaceInitializationService.class);
        var plans = mock(com.aliyun.autowonder.conversation.PlatformActionPlanService.class);
        ReflectionTestUtils.setField(service, "workspaceInitializationService", harness);
        ReflectionTestUtils.setField(service, "platformPlans", plans);
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(true);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var principal = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "snapshotId", "1", "snapshotHash", "hash");
        when(harness.initialize(WORKSPACE_ID, USER_ID, args)).thenReturn(Map.of("status", "SUCCEEDED"));
        assertEquals(Map.of("status", "SUCCEEDED"), service.call(principal, "autowonder.initialize_workspace", args));
        verify(harness).initialize(WORKSPACE_ID, USER_ID, args);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.apply_workspace_configuration", args));
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.initialize_workspace",
                Map.of("workspaceId", WORKSPACE_ID + 1, "snapshotId", "1", "snapshotHash", "hash")));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.initialize_workspace", args));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(java.util.Set.of(WorkspaceDomain.CONVERSATION));
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.initialize_workspace", args));
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(java.util.Set.of());
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(false);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.initialize_workspace", args));
        verifyNoMoreInteractions(harness);
    }

    @Test
    void chiefOwnerCanReadLaunchCommandWithLiveAdminPermissionButCannotBypassScopeOrDomain() {
        var plans = mock(com.aliyun.autowonder.conversation.PlatformActionPlanService.class);
        ReflectionTestUtils.setField(service, "platformPlans", plans);
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(true);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var principal = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "id", 9L);
        when(executorService.getDetail(9L, WORKSPACE_ID)).thenReturn(executor(9L, 5L, "QODER_CLI"));
        when(executorService.getToken(9L, WORKSPACE_ID)).thenReturn("awexec_plain");
        stubPersistedLaunchConfig("qmodel_latest", "platform", "medium", "260000");

        ExecutorLaunchCommandVO command = (ExecutorLaunchCommandVO) service.call(principal,
                "autowonder.build_executor_launch_command", args);
        assertEquals(9L, command.getExecutorId());
        assertTrue(command.getCommand().contains("--token awexec_plain"));
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.get_executor_token", args));
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.delete_executor", args));
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.build_executor_launch_command",
                Map.of("workspaceId", WORKSPACE_ID + 1, "id", 9L)));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.build_executor_launch_command", args));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(java.util.Set.of(WorkspaceDomain.EXECUTOR));
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.build_executor_launch_command", args));
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(java.util.Set.of());
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(false);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.build_executor_launch_command", args));
        verify(executorService, times(1)).getToken(9L, WORKSPACE_ID);
        verify(executorService, never()).delete(anyLong(), anyLong(), anyLong());
    }

    @Test
    void chiefOwnerCanResumeWorkspaceWithLivePermissionAndPreservedScopeChecks() {
        var harness = mock(com.aliyun.autowonder.harness.HarnessWorkspaceInitializationService.class);
        var plans = mock(com.aliyun.autowonder.conversation.PlatformActionPlanService.class);
        ReflectionTestUtils.setField(service, "workspaceInitializationService", harness);
        ReflectionTestUtils.setField(service, "platformPlans", plans);
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(true);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var principal = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "runId", "1");
        when(harness.resume(WORKSPACE_ID, USER_ID, args)).thenReturn(Map.of("status", "SUCCEEDED"));
        assertEquals(Map.of("status", "SUCCEEDED"), service.call(principal, "autowonder.resume_workspace_initialization", args));
        verify(harness).resume(WORKSPACE_ID, USER_ID, args);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.apply_workspace_configuration", args));
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.resume_workspace_initialization",
                Map.of("workspaceId", WORKSPACE_ID + 1, "runId", "1")));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.resume_workspace_initialization", args));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(java.util.Set.of(WorkspaceDomain.CONVERSATION));
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.resume_workspace_initialization", args));
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(java.util.Set.of());
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(false);
        assertThrows(BizException.class, () -> service.call(principal, "autowonder.resume_workspace_initialization", args));
        verifyNoMoreInteractions(harness);
    }

    @Test
    void restrictedPreparationToolsAllowReadOnlyConversationButExecutionToolsDoNot() {
        var harness = mock(com.aliyun.autowonder.harness.HarnessToolService.class);
        when(harness.prepare(anyLong(), anyLong(), any())).thenReturn(Map.of("prepared", true));
        when(harness.previewInitialization(anyLong(), anyLong(), any())).thenReturn(Map.of("preview", true));
        when(harness.previewConfiguration(anyLong(), anyLong(), any())).thenReturn(Map.of("configPreview", true));
        ReflectionTestUtils.setField(service, "harnessToolService", harness);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(java.util.Set.of(WorkspaceDomain.CONVERSATION));
        var readOnlyConversation = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);

        assertEquals(true, ((Map<?, ?>) service.call(readOnlyConversation,
                "autowonder.prepare_workspace_onboarding", Map.of("workspaceId", WORKSPACE_ID,
                        "draft", Map.of()))).get("prepared"));
        assertEquals(true, ((Map<?, ?>) service.call(readOnlyConversation,
                "autowonder.preview_harness_initialization", Map.of("workspaceId", WORKSPACE_ID,
                        "onboardingId", 1, "expectedVersion", 0, "clientKind", "QODER_CLI"))).get("preview"));
        assertEquals(true, ((Map<?, ?>) service.call(readOnlyConversation,
                "autowonder.preview_workspace_configuration", Map.of("workspaceId", WORKSPACE_ID,
                        "onboardingId", 1, "expectedVersion", 0, "changes", Map.of()))).get("configPreview"));
        verify(harness).prepare(anyLong(), anyLong(), any());
        verify(harness).previewInitialization(anyLong(), anyLong(), any());
        verify(harness).previewConfiguration(anyLong(), anyLong(), any());

        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.call(readOnlyConversation, "autowonder.initialize_harness",
                        Map.of("workspaceId", WORKSPACE_ID, "snapshotId", "1", "snapshotHash", "h"))).getCode());

        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenThrow(new BizException(ErrorCode.WORKSPACE_NOT_MEMBER));
        assertThrows(BizException.class, () -> service.call(readOnlyConversation,
                "autowonder.prepare_workspace_onboarding", Map.of("workspaceId", WORKSPACE_ID,
                        "draft", Map.of())));
    }

    @Test
    void externalWaitToolsAreNoLongerListedOrCallable() {
        Set<String> fullCatalog = service.listTools().stream()
                .map(McpToolVO::getName)
                .collect(java.util.stream.Collectors.toSet());
        for (String tool : List.of("autowonder.create_external_wait", "autowonder.suspend_external_wait",
                "autowonder.cancel_external_wait")) {
            assertFalse(fullCatalog.contains(tool));
            assertThrows(BizException.class, () -> call(dispatchPrincipal(-321L), tool, Map.of("id", 19L)));
        }
    }

    @Test
    void agentBindingToolsDeduplicateIdsAndDelegateToAgentService() {
        assertEquals(Map.of("repoIds", List.of(11L, 12L)),
                service.call(principal, "autowonder.bind_agent_repos",
                        Map.of("workspaceId", WORKSPACE_ID, "agentId", 5L,
                                "repoIds", List.of(11L, 11L, 12L), "permLevel", "WRITE")));
        assertEquals(Map.of("skillIds", List.of(21L, 22L)),
                service.call(principal, "autowonder.bind_agent_skills",
                        Map.of("workspaceId", WORKSPACE_ID, "agentId", 5L,
                                "skillIds", List.of(21L, 21L, 22L))));

        verify(agentService, times(2)).addRepoPerm(eq(5L), any(), eq(WORKSPACE_ID), eq(USER_ID));
        verify(agentService, times(2)).addSkill(eq(5L), any(), eq(WORKSPACE_ID), eq(USER_ID));

        assertEquals("array", ((Map<?, ?>) outputProperties(toolByName("autowonder.bind_agent_repos"))
                .get("repoIds")).get("type"));
        assertEquals("array", ((Map<?, ?>) outputProperties(toolByName("autowonder.bind_agent_skills"))
                .get("skillIds")).get("type"));
        assertTrue(service.listTools().stream().map(McpToolVO::getName)
                .anyMatch("autowonder.bind_agent_memories"::equals));
    }

    @Test
    void agentUnbindingToolsDeduplicateIdsAndDelegateToAgentService() {
        assertEquals(Map.of("repoIds", List.of(11L, 12L)),
                service.call(principal, "autowonder.unbind_agent_repos",
                        Map.of("workspaceId", WORKSPACE_ID, "agentId", 5L,
                                "repoIds", List.of(11L, 11L, 12L))));
        assertEquals(Map.of("skillIds", List.of(21L, 22L)),
                service.call(principal, "autowonder.unbind_agent_skills",
                        Map.of("workspaceId", WORKSPACE_ID, "agentId", 5L,
                                "skillIds", List.of(21L, 21L, 22L))));

        verify(agentService).removeRepoPerm(5L, 11L, WORKSPACE_ID, USER_ID);
        verify(agentService).removeRepoPerm(5L, 12L, WORKSPACE_ID, USER_ID);
        verify(agentService).removeSkill(5L, 21L, WORKSPACE_ID, USER_ID);
        verify(agentService).removeSkill(5L, 22L, WORKSPACE_ID, USER_ID);
        assertTrue(service.listTools().stream().map(McpToolVO::getName)
                .anyMatch("autowonder.unbind_agent_memories"::equals));
    }

    @Test
    void squadToolsDelegateToSquadServiceAndExposePrimitiveMemberIds() {
        SquadVO squad = new SquadVO();
        when(squadService.get(42L)).thenReturn(squad);

        assertEquals(squad, service.call(principal, "autowonder.get_squad", Map.of("workspaceId", WORKSPACE_ID, "id", 42L)));
        assertEquals(Map.of("added", true), service.call(principal, "autowonder.add_agent_to_squad",
                Map.of("workspaceId", WORKSPACE_ID, "squadId", 42L, "agentId", 5L)));
        verify(squadService).addMembers(42L, List.of(5L), WORKSPACE_ID);

        Map<String, Object> properties = outputProperties(toolByName("autowonder.get_squad"));
        @SuppressWarnings("unchecked")
        Map<String, Object> memberIds = (Map<String, Object>) properties.get("memberAgentIds");
        @SuppressWarnings("unchecked")
        Map<String, Object> items = (Map<String, Object>) memberIds.get("items");
        assertEquals("integer", items.get("type"));
    }

    @Test
    void repoMapToolsReadAndMaintainTenantScopedRelations() {
        RepoVO repo = new RepoVO();
        repo.setId(10L);
        repo.setName("service");
        when(repoService.list(WORKSPACE_ID, 1, 100)).thenReturn(List.of(repo));
        RepoRelationVO relation = new RepoRelationVO();
        relation.setId(91L);
        relation.setFromRepoId(10L);
        relation.setToRepoId(11L);
        relation.setRelationType("DEPENDS_ON");
        when(repoService.listRelationsByRepoId(WORKSPACE_ID, 10L)).thenReturn(List.of(relation));
        when(repoService.createRelation(any(CreateRelationRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(relation);

        assertEquals(List.of(repo), service.call(principal, "autowonder.list_repos",
                Map.of("workspaceId", WORKSPACE_ID)));
        assertEquals(List.of(relation), service.call(principal, "autowonder.list_repo_relations",
                Map.of("workspaceId", WORKSPACE_ID, "repoId", 10L)));
        assertEquals(relation, service.call(principal, "autowonder.create_repo_relation",
                Map.of("workspaceId", WORKSPACE_ID, "fromRepoId", 10L, "toRepoId", 11L,
                        "relationType", "DEPENDS_ON")));
        service.call(principal, "autowonder.delete_repo_relation",
                Map.of("workspaceId", WORKSPACE_ID, "id", 91L));

        verify(repoService).get(10L, WORKSPACE_ID);
        verify(repoService).deleteRelation(91L, WORKSPACE_ID);
    }

    @Test
    void createRepoDelegatesToRepoService() {
        RepoVO created = new RepoVO();
        created.setId(20L);
        created.setName("new-repo");
        when(repoService.create(any(CreateRepoRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(created);

        Object result = call(principal, "autowonder.create_repo",
                Map.of("name", "new-repo", "url", "git@github.com:group/new-repo.git",
                        "defaultBranch", "main", "description", "A new repo"));

        assertSame(created, result);
        verify(repoService).create(argThat(req ->
                "new-repo".equals(req.getName())
                        && "git@github.com:group/new-repo.git".equals(req.getUrl())
                        && "main".equals(req.getDefaultBranch())
                        && "A new repo".equals(req.getDescription())),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void createRepoSchemaRequiresNameAndUrl() {
        Map<String, Object> schema = schemaFor("autowonder.create_repo");
        assertEquals(List.of("workspaceId", "name", "url"), schema.get("required"));
        assertTrue(properties(schema).keySet().containsAll(
                List.of("name", "url", "defaultBranch", "description")));
    }

    @Test
    void updateRepoDelegatesToRepoService() {
        RepoVO updated = new RepoVO();
        updated.setId(20L);
        updated.setName("renamed-repo");
        when(repoService.update(eq(20L), any(UpdateRepoRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(updated);

        Object result = call(principal, "autowonder.update_repo",
                Map.of("id", 20L, "name", "renamed-repo", "description", "Updated description"));

        assertSame(updated, result);
        verify(repoService).update(eq(20L), argThat(req ->
                "renamed-repo".equals(req.getName())
                        && req.isNamePresent()
                        && "Updated description".equals(req.getDescription())
                        && req.isDescriptionPresent()
                        && !req.isUrlPresent()
                        && !req.isDefaultBranchPresent()),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void updateRepoTreatsExplicitNullAsClearWhileOmittedFieldsStayAbsent() {
        RepoVO updated = new RepoVO();
        updated.setId(20L);
        when(repoService.update(eq(20L), any(UpdateRepoRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(updated);

        Map<String, Object> args = new HashMap<>();
        args.put("id", 20L);
        args.put("description", null);

        call(principal, "autowonder.update_repo", args);

        verify(repoService).update(eq(20L), argThat(req ->
                req.isDescriptionPresent()
                        && req.getDescription() == null
                        && !req.isNamePresent()
                        && !req.isUrlPresent()
                        && !req.isDefaultBranchPresent()),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void updateRepoSchemaRequiresIdAndMakesOtherFieldsOptional() {
        Map<String, Object> schema = schemaFor("autowonder.update_repo");
        assertEquals(List.of("workspaceId", "id"), schema.get("required"));
        assertTrue(properties(schema).keySet().containsAll(
                List.of("id", "name", "url", "defaultBranch", "description")));
    }

    @Test
    void deleteRepoDelegatesToRepoService() {
        Object result = call(principal, "autowonder.delete_repo",
                Map.of("id", 20L));

        assertEquals(Map.of("deleted", true), result);
        verify(repoService).delete(20L, WORKSPACE_ID, USER_ID);
    }

    @Test
    void deleteRepoSchemaRequiresOnlyId() {
        Map<String, Object> schema = schemaFor("autowonder.delete_repo");
        assertEquals(List.of("workspaceId", "id"), schema.get("required"));
        assertTrue(properties(schema).containsKey("id"));
    }

    @Test
    void repoCrudOutputSchemasReturnRepoOrDeletedFlag() {
        Map<String, Object> createOutput = properties(outputSchemaFor("autowonder.create_repo"));
        assertTrue(createOutput.keySet().containsAll(List.of("id", "name", "url")));

        Map<String, Object> updateOutput = properties(outputSchemaFor("autowonder.update_repo"));
        assertTrue(updateOutput.keySet().containsAll(List.of("id", "name", "url")));

        Map<String, Object> deleteOutput = properties(outputSchemaFor("autowonder.delete_repo"));
        assertTrue(deleteOutput.containsKey("deleted"));
    }

    @Test
    void everyFilteredMutationIsIndependentlyRejectedBeforeDispatch() {
        Set<String> readOnlyNames =
                service.listTools(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY)).stream()
                        .map(McpToolVO::getName)
                        .collect(java.util.stream.Collectors.toSet());

        for (McpToolVO tool : service.listTools()) {
            if (APPROVAL_POLICY_TOOLS.contains(tool.getName())) {
                assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class, () ->
                        call(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY), tool.getName(), Map.of())).getCode(),
                        tool.getName() + " rejects ordinary conversations regardless of their read/write level");
                continue;
            }
            // Personal-only workspace lifecycle entries have their own credential boundary test.
            if (!readOnlyNames.contains(tool.getName())
                    && !WORKSPACE_LIFECYCLE_TOOLS.contains(tool.getName())) {
                BizException exception = assertThrows(BizException.class, () ->
                        call(principal(WorkspaceAccessLevel.READ_ONLY),
                                tool.getName(), Map.of()));
                assertEquals("10403", exception.getCode(), tool.getName());
            }
        }
    }

    @Test
    void startWorkitemClarificationIsRegisteredAsWorkitemWrite() {
        McpToolVO tool = toolByName("autowonder.start_workitem_clarification");

        assertEquals(List.of("workspaceId", "id", "agentId"), tool.getInputSchema().get("required"));
        assertTrue(properties(tool.getInputSchema()).containsKey("content"));
        assertTrue(properties(tool.getInputSchema()).containsKey("clientMessageId"));
        assertEquals("array", ((Map<?, ?>) property(tool.getInputSchema(), "attachmentIds")).get("type"));
        assertTrue(tool.getDescription().contains("clientMessageId"));

        Map<String, Object> output = tool.getOutputSchema();
        assertEquals("object", output.get("type"));
        assertTrue(((List<?>) output.get("required")).containsAll(List.of(
                "conversationId", "status", "executorOnline", "turnSubmitted")));
        assertEquals(List.of("string", "null"), property(output, "agentName").get("type"));

        // 写工具：只读成员在参数校验前就被拒绝，不能借空参数走到服务层。
        assertEquals("10403", assertThrows(BizException.class, () -> call(
                principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.start_workitem_clarification",
                Map.of("id", 501L, "agentId", 5L))).getCode());
    }

    @Test
    void startWorkitemClarificationDelegatesFirstMessageToLaunchService() {
        var launch = mock(WorkitemClarificationLaunchService.class);
        ReflectionTestUtils.setField(service, "workitemClarificationLaunchService", launch);
        var launched = ClarificationLaunchVO.builder().conversationId(77L).agentId(5L).agentName("Bot")
                .status("ACTIVE").executorOnline(true).turnSubmitted(true).build();
        when(launch.start(WORKSPACE_ID, 501L, 5L, USER_ID, "read the repo first",
                "nightly-1", List.of(9L))).thenReturn(launched);

        Object result = call(principal, "autowonder.start_workitem_clarification",
                Map.of("id", 501L, "agentId", 5L, "content", "read the repo first",
                        "clientMessageId", "nightly-1", "attachmentIds", List.of(9L)));

        assertSame(launched, result);
    }

    @Test
    void startWorkitemClarificationWithoutMessageOnlyEnsuresConversation() {
        var launch = mock(WorkitemClarificationLaunchService.class);
        ReflectionTestUtils.setField(service, "workitemClarificationLaunchService", launch);
        var launched = ClarificationLaunchVO.builder().conversationId(78L).agentId(5L).agentName("Bot")
                .status("ACTIVE").executorOnline(false).turnSubmitted(false).build();
        when(launch.start(WORKSPACE_ID, 502L, 5L, USER_ID, null, null, null)).thenReturn(launched);

        Object result = call(principal, "autowonder.start_workitem_clarification",
                Map.of("id", 502L, "agentId", 5L));

        assertSame(launched, result);
    }

    @Test
    void startWorkitemClarificationRejectsDispatchCredentialAndMissingCollaborator() {
        var launch = mock(WorkitemClarificationLaunchService.class);
        ReflectionTestUtils.setField(service, "workitemClarificationLaunchService", launch);

        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(dispatchPrincipal(), "autowonder.start_workitem_clarification",
                        Map.of("id", 501L, "agentId", 5L))).getCode());
        verifyNoInteractions(launch);

        ReflectionTestUtils.setField(service, "workitemClarificationLaunchService", null);
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.start_workitem_clarification",
                        Map.of("id", 501L, "agentId", 5L))).getCode());
    }

    @Test
    void startWorkitemClarificationAllowsScheduledTaskRunWithWorkitemCreatorInitiator() {
        var launch = mock(WorkitemClarificationLaunchService.class);
        ReflectionTestUtils.setField(service, "workitemClarificationLaunchService", launch);
        var scheduled = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        scheduled.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(scheduled);
        var workitem = new WorkitemDO();
        workitem.setId(503L);
        workitem.setTenantId(WORKSPACE_ID);
        workitem.setCreatorId(42L);
        when(taskDataOwners.findById(503L)).thenReturn(workitem);
        var caller = new McpAccessTokenService.Principal(
                WORKSPACE_ID, USER_ID, -321L, WorkspaceAccessLevel.READ_WRITE,
                McpAccessTokenService.CredentialType.DISPATCH);
        var launched = ClarificationLaunchVO.builder().conversationId(79L).agentId(5L).agentName("Bot")
                .status("ACTIVE").executorOnline(true).turnSubmitted(true).build();
        when(launch.start(WORKSPACE_ID, 503L, 5L, 42L, "nightly prompt",
                "small-clarify-503-5", null)).thenReturn(launched);

        Object result = call(caller, "autowonder.start_workitem_clarification",
                Map.of("id", 503L, "agentId", 5L, "content", "nightly prompt",
                        "clientMessageId", "small-clarify-503-5"));

        assertSame(launched, result);
        verify(launch).start(WORKSPACE_ID, 503L, 5L, 42L, "nightly prompt",
                "small-clarify-503-5", null);
    }

    @Test
    void startWorkitemClarificationScheduledTaskRunFallsBackToTaskOwnerWhenCreatorIsUnavailable() {
        var launch = mock(WorkitemClarificationLaunchService.class);
        ReflectionTestUtils.setField(service, "workitemClarificationLaunchService", launch);
        var scheduled = dispatch(322L, WORKSPACE_ID, 99L, 40014L);
        scheduled.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(322L)).thenReturn(scheduled);
        var workitem = new WorkitemDO();
        workitem.setId(504L);
        workitem.setTenantId(WORKSPACE_ID);
        when(taskDataOwners.findById(504L)).thenReturn(workitem);
        var caller = new McpAccessTokenService.Principal(
                WORKSPACE_ID, USER_ID, -322L, WorkspaceAccessLevel.READ_WRITE,
                McpAccessTokenService.CredentialType.DISPATCH);
        var launched = ClarificationLaunchVO.builder().conversationId(80L).agentId(5L).agentName("Bot")
                .status("ACTIVE").executorOnline(true).turnSubmitted(true).build();
        when(launch.start(WORKSPACE_ID, 504L, 5L, USER_ID, "nightly prompt",
                "small-clarify-504-5", null)).thenReturn(launched);

        Object result = call(caller, "autowonder.start_workitem_clarification",
                Map.of("id", 504L, "agentId", 5L, "content", "nightly prompt",
                        "clientMessageId", "small-clarify-504-5"));

        assertSame(launched, result);
        verify(launch).start(WORKSPACE_ID, 504L, 5L, USER_ID, "nightly prompt",
                "small-clarify-504-5", null);
    }

    @Test
    void startWorkitemClarificationRejectsMalformedArgumentsBeforeLaunch() {
        var launch = mock(WorkitemClarificationLaunchService.class);
        ReflectionTestUtils.setField(service, "workitemClarificationLaunchService", launch);

        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.start_workitem_clarification", Map.of("id", 501L))).getCode());
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.start_workitem_clarification", Map.of(
                        "id", 501L, "agentId", 5L, "attachmentIds", "9"))).getCode());
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.start_workitem_clarification", Map.of(
                        "id", 501L, "agentId", 5L, "attachmentIds", List.of(-9L)))).getCode());
        verifyNoInteractions(launch);
    }

    @Test
    void listToolsIncludesCoreOperations() {
        assertTrue(service.listTools().stream()
                .anyMatch(tool -> "autowonder.create_workitem".equals(tool.getName())));
        assertTrue(service.listTools().stream()
                .anyMatch(tool -> "autowonder.assign_workitem".equals(tool.getName())));
        assertTrue(service.listTools().stream()
                .anyMatch(tool -> "autowonder.create_sdlc".equals(tool.getName())));
        assertTrue(service.listTools().stream()
                .anyMatch(tool -> "autowonder.list_agents".equals(tool.getName())));
        assertTrue(service.listTools().stream()
                .anyMatch(tool -> "autowonder.install_platform_skill".equals(tool.getName())));
        assertTrue(service.listTools().stream()
                .anyMatch(tool -> "autowonder.upload_workitem_document".equals(tool.getName())));
        assertTrue(service.listTools().stream()
                .anyMatch(tool -> "autowonder.upload_skill_package".equals(tool.getName())));
        assertTrue(service.listTools().stream()
                .anyMatch(tool -> "autowonder.create_skill_from_package".equals(tool.getName())));
        assertTrue(service.listTools().stream()
                .anyMatch(tool -> "autowonder.update_skill_package".equals(tool.getName())));
    }

    @Test
    void workitemCliUploadTokenToolIsRegisteredWithIdRequired() {
        McpToolVO tool = toolByName("autowonder.workitem_cli_upload_token");

        Map<String, Object> schema = tool.getInputSchema();
        assertEquals(List.of("workspaceId", "id"), schema.get("required"));
        assertTrue(properties(schema).containsKey("id"));
        assertTrue(tool.getDescription().contains(
                "npx -y autowonder@0.2.130 workitem upload --server-url https://daily.auto-wonder.example.com"));
        assertTrue(tool.getDescription().contains(
                "--file <filepath-1> --file <filepath-2> --file <images-1> --json"));

        Map<String, Object> output = outputProperties(tool);
        assertTrue(output.keySet().containsAll(List.of("token", "tokenType", "expiresInSeconds", "expiresAt",
                "serverUrl", "runtimeVersion", "tokenEnvName", "command", "powershellCommand",
                "supportedExtensions", "maxFiles", "maxFileSizeBytes", "maxTotalSizeBytes")));
        assertEquals("array", ((Map<?, ?>) output.get("supportedExtensions")).get("type"));
    }

    @Test
    void uploadWorkitemDocumentDescriptionIsDeprecatedAndPointsToCli() {
        McpToolVO tool = toolByName("autowonder.upload_workitem_document");

        assertTrue(tool.getDescription().startsWith(
                "DEPRECATED: Do not send file content or Base64 through MCP."));
        assertTrue(tool.getDescription().contains("autowonder.workitem_cli_upload_token"));
        assertTrue(tool.getDescription().contains(
                "npx -y autowonder@0.2.130 workitem upload --server-url https://daily.auto-wonder.example.com"
                        + " --workitem-id <workitem-id>"
                        + " --file <filepath-1> --file <filepath-2> --file <images-1> --json"));
        assertTrue(tool.getDescription().contains("No attachment count limit per workitem"));
        assertTrue(tool.getDescription().contains("100MB per file and 200MB per request"));
        assertFalse(tool.getDescription().contains("At most 10 attachments"));
    }

    @Test
    void workitemCliUploadTokenInvocationDelegatesForPersonalCredential() {
        WorkitemCliUploadTokenVO vo = new WorkitemCliUploadTokenVO();
        vo.setToken("awupload_xyz");
        when(workitemCliUploadTokenService.mint(
                McpAccessTokenService.CredentialType.LONG_LIVED, USER_ID, 50063L))
                .thenReturn(vo);

        Object result = call(principal, "autowonder.workitem_cli_upload_token", Map.of("id", 50063L));

        assertSame(vo, result);
        verify(workitemCliUploadTokenService).mint(
                McpAccessTokenService.CredentialType.LONG_LIVED, USER_ID, 50063L);
    }

    @Test
    void workitemCliUploadTokenInvocationPropagatesScopedCredentialTypes() {
        when(workitemCliUploadTokenService.mint(
                argThat(type -> type != McpAccessTokenService.CredentialType.LONG_LIVED),
                anyLong(), anyLong()))
                .thenThrow(new BizException(ErrorCode.NO_PERMISSION,
                        "仅长期个人 MCP 凭证可以签发上传令牌"));

        for (McpAccessTokenService.Principal caller : new McpAccessTokenService.Principal[]{
                dispatchPrincipal(5L), scopedPrincipal(WorkspaceAccessLevel.ADMIN)}) {
            BizException exception = assertThrows(BizException.class, () ->
                    call(caller, "autowonder.workitem_cli_upload_token", Map.of("id", 50063L)));
            assertEquals("10403", exception.getCode());
        }
        verify(workitemCliUploadTokenService).mint(
                McpAccessTokenService.CredentialType.DISPATCH, USER_ID, 50063L);
        verify(workitemCliUploadTokenService).mint(
                McpAccessTokenService.CredentialType.CONVERSATION, USER_ID, 50063L);
    }

    @Test
    void exposeWorkitemArtifactDelegatesForPersonalCredential() {
        var share = mock(com.aliyun.autowonder.artifact.ExternalArtifactShareService.class);
        ReflectionTestUtils.setField(service, "externalArtifactShareService", share);
        Map<String, Object> exposed = Map.of(
                "artifactId", 301L, "name", "deliverables/closure-report.md",
                "artifactUrl", "https://auto-wonder.example.com/api/share/workitems/awshare_x/artifacts/301",
                "directoryUrl", "https://auto-wonder.example.com/api/share/workitems/awshare_x");
        when(share.expose(WORKSPACE_ID, 16904L, null, 301L, null)).thenReturn(exposed);

        Object result = call(principal, "autowonder.expose_workitem_artifact",
                Map.of("id", 16904L, "artifactId", 301L));

        assertSame(exposed, result);
        verify(share).expose(WORKSPACE_ID, 16904L, null, 301L, null);
    }

    @Test
    void exposeWorkitemArtifactPinsDispatchCredentialToOwnDispatch() {
        var requests = mock(com.aliyun.autowonder.artifact.ArtifactShareRequestService.class);
        ReflectionTestUtils.setField(service, "artifactShareRequestService", requests);
        var caller = dispatchPrincipal(-6L);
        assertThrows(BizException.class, () -> call(caller,
                "autowonder.expose_workitem_artifact", Map.of("id", 16904L, "name", "x.md")));
        assertThrows(BizException.class, () -> call(caller,
                "autowonder.expose_workitem_artifact",
                Map.of("id", 99L, "name", "x.md", "dispatchId", 10522L)));
        String digest = "a".repeat(64);
        call(caller, "autowonder.expose_workitem_artifact",
                Map.of("id", 99L, "name", "deliverables/closure-report.md", "sha256", digest));
        verify(requests).request(WORKSPACE_ID, 99L, 6L, null, "deliverables/closure-report.md", digest);
        assertFalse(toolByName("autowonder.expose_workitem_artifact").getDescription().contains("externalShareRefs"));
    }

    @Test
    void exposeWorkitemArtifactRequiresWriteAccess() {
        var share = mock(com.aliyun.autowonder.artifact.ExternalArtifactShareService.class);
        ReflectionTestUtils.setField(service, "externalArtifactShareService", share);
        assertThrows(BizException.class, () -> call(principal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.expose_workitem_artifact", Map.of("id", 16904L, "name", "x.md")));
        verifyNoInteractions(share);
    }

    @Test
    void privateDeploymentDescriptionsAndResultsNeverExposeDefaults() {
        WorkitemCliUploadTokenService realTokenService = realTokenService(
                "http://autowonder.internal.example.com:8080", "0.9.9-rc.1");
        WorkitemCliDownloadTokenService realDownloadTokenService = realDownloadTokenService(
                "http://autowonder.internal.example.com:8080", "0.9.9-rc.1");
        McpToolService privateService = new McpToolService(workspaceService, workitemService, guidanceService,
                skillService, skillPackageService, sdlcService, agentService, statusTemplateService,
                new PlatformSkillCatalog(), dispatchDao, requirementDocumentService,
                realTokenService, realDownloadTokenService, repoService, squadService,
                dispatchPauseService, categoryService);

        List<McpToolVO> tools = privateService.listTools();
        String tokenDescription = tools.stream()
                .filter(tool -> "autowonder.workitem_cli_upload_token".equals(tool.getName()))
                .findFirst().orElseThrow().getDescription();
        String uploadDescription = tools.stream()
                .filter(tool -> "autowonder.upload_workitem_document".equals(tool.getName()))
                .findFirst().orElseThrow().getDescription();

        for (String description : new String[]{tokenDescription, uploadDescription}) {
            assertTrue(description.contains("@alicloud/autowonder@0.9.9-rc.1"), description);
            assertTrue(description.contains("http://autowonder.internal.example.com:8080"), description);
            assertFalse(description.contains("autowonder@latest"), description);
            assertFalse(description.contains("community.example"), description);
        }

        WorkitemCliUploadTokenVO vo = (WorkitemCliUploadTokenVO) privateService.call(principal,
                "autowonder.workitem_cli_upload_token", withWorkspaceId(Map.of("id", 50063L)));
        assertEquals("http://autowonder.internal.example.com:8080", vo.getServerUrl());
        assertEquals("0.9.9-rc.1", vo.getRuntimeVersion());
        assertFalse(vo.getCommand().contains("autowonder@latest"));
        assertFalse(vo.getCommand().contains("community.example"));
        assertFalse(vo.getPowershellCommand().contains("community.example"));
    }

    @Test
    void listToolsExposeOutputSchemasForOpenPlatform() {
        Map<String, Object> createWorkitem = outputSchemaFor("autowonder.create_workitem");
        Map<String, Object> createWorkitemProperties = properties(createWorkitem);

        assertTrue(createWorkitemProperties.keySet().containsAll(List.of("id", "workType", "title", "statusNodeId",
                "assigneeType", "creatorId", "gmtCreate")));
        assertFalse(createWorkitemProperties.containsKey("data"));

        Map<String, Object> listWorkitems = outputSchemaFor("autowonder.list_workitems");
        assertListOutputSchema(listWorkitems);
        Map<String, Object> itemProperties = properties(itemSchema(property(listWorkitems, "items")));
        assertTrue(itemProperties.keySet().containsAll(List.of("id", "title", "statusName")));

        Map<String, Object> sdlc = outputSchemaFor("autowonder.get_sdlc");
        Map<String, Object> steps = property(sdlc, "steps");
        assertEquals(List.of("array", "null"), steps.get("type"));
        assertTrue(properties(itemSchema(steps)).keySet().containsAll(List.of("id", "stepOrder", "name", "kind")));
        assertNullableField(properties(itemSchema(steps)), "kind", "string");
    }

    @Test
    void workitemOutputSchemasDeclareNullableFields() {
        for (String tool : List.of("autowonder.create_workitem", "autowonder.get_workitem",
                "autowonder.update_workitem", "autowonder.update_workitem_tags",
                "autowonder.assign_workitem",
                "autowonder.transition_workitem", "autowonder.pause_workitem",
                "autowonder.resume_workitem")) {
            Map<String, Object> workitem = properties(outputSchemaFor(tool));
            assertNullableField(workitem, "sdlcId", "integer");
            assertNullableField(workitem, "sdlcName", "string");
            assertNullableField(workitem, "gmtCreate", "string");
            assertNullableField(workitem, "gmtModified", "string");
            assertNullableField(workitem, "health", "string");
            assertNullableField(workitem, "healthReason", "string");
            assertNullableField(workitem, "deletableReason", "string");
            assertWorkitemNullableActorFields(workitem);
        }

        Map<String, Object> listWorkitems = outputSchemaFor("autowonder.list_workitems");
        Map<String, Object> listItemProperties = properties(itemSchema(property(listWorkitems, "items")));
        assertNullableField(listItemProperties, "sdlcId", "integer");
        assertNullableField(listItemProperties, "sdlcName", "string");
        assertNullableField(listItemProperties, "gmtCreate", "string");
        assertNullableField(listItemProperties, "gmtModified", "string");
        assertNullableField(listItemProperties, "health", "string");
        assertNullableField(listItemProperties, "healthReason", "string");
        assertNullableField(listItemProperties, "deletableReason", "string");
        assertWorkitemNullableActorFields(listItemProperties);

        Map<String, Object> runDetail = outputSchemaFor("autowonder.get_scheduled_task_run");
        assertWorkitemNullableActorFields(properties(itemSchema(property(runDetail, "derivedWorkitems"))));

        Map<String, Object> comment = properties(itemSchema(
                property(outputSchemaFor("autowonder.list_workitem_comments"), "items")));
        assertNullableField(comment, "gmtCreate", "string");

        Map<String, Object> document = properties(itemSchema(
                property(outputSchemaFor("autowonder.list_workitem_documents"), "items")));
        assertNullableField(document, "gmtCreate", "string");
    }

    /** Workitem columns that are DEFAULT NULL, plus actor names that stay unresolved for deleted agents or users. */
    private void assertWorkitemNullableActorFields(Map<String, Object> workitem) {
        assertNullableField(workitem, "contentMd", "string");
        assertNullableField(workitem, "templateId", "integer");
        assertNullableField(workitem, "statusNodeId", "integer");
        assertNullableField(workitem, "statusName", "string");
        assertNullableField(workitem, "statusCategory", "string");
        assertNullableField(workitem, "transitionWarning", "string");
        assertNullableField(workitem, "assigneeType", "string");
        assertNullableField(workitem, "assigneeRef", "integer");
        assertNullableField(workitem, "assigneeName", "string");
        assertNullableField(workitem, "assigneeDisplayName", "string");
        assertNullableField(workitem, "creatorId", "integer");
        assertNullableField(workitem, "creatorName", "string");
        assertNullableField(workitem, "creatorDisplayName", "string");
    }

    @Test
    void agentOutputSchemasMatchNullableFieldsAndSerializedDateTypes() {
        for (String tool : List.of("autowonder.get_agent", "autowonder.update_agent")) {
            Map<String, Object> agent = properties(outputSchemaFor(tool));
            assertNullableField(agent, "avatarUrl", "string");
            assertNullableField(agent, "onlineVersionId", "integer");
            assertNullableField(agent, "editingVersionId", "integer");
            assertNullableField(agent, "latestVersionNo", "integer");
            assertNullableField(agent, "gmtCreate", "string");
            assertNullableField(agent, "roleName", "string");
            assertNullableField(agent, "roleCode", "string");
            assertNullableField(agent, "businessBackground", "string");
            assertNullableField(agent, "responsibilities", "string");
        }

        Map<String, Object> versionStatus = outputSchemaFor("autowonder.get_agent_version_status");
        Map<String, Object> nestedAgent = properties(property(versionStatus, "agent"));
        assertNullableField(nestedAgent, "avatarUrl", "string");
        assertNullableField(nestedAgent, "gmtCreate", "string");
        Map<String, Object> version = properties(itemSchema(property(versionStatus, "versions")));
        assertNullableField(version, "roleName", "string");
        assertNullableField(version, "gmtCreate", "string");
    }

    @Test
    void serializedTimestampMatchesDeclaredOutputSchemaType() {
        // Faithful reproduction of the client-side failure. The MCP tools/call response serializes
        // structuredContent with the app's real ObjectMapper bean (JacksonConfig). Spring Boot's
        // JacksonAutoConfiguration disables WRITE_DATES_AS_TIMESTAMPS, so java.util.Date renders as an
        // ISO-8601 string, not epoch millis. If outputSchema declares the field as integer, qodercli
        // rejects the response with "data/gmtCreate must be integer,null". Build the mapper the same way
        // the running app does so this mismatch is caught here rather than by digital workers.
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withUserConfiguration(JacksonConfig.class)
                .run(context -> {
                    ObjectMapper appMapper = context.getBean(ObjectMapper.class);

                    WorkitemVO vo = new WorkitemVO();
                    vo.setGmtCreate(new Date());
                    vo.setGmtModified(new Date());
                    JsonNode serialized = appMapper.readTree(appMapper.writeValueAsString(vo));

                    Map<String, Object> workitem = properties(outputSchemaFor("autowonder.create_workitem"));
                    assertSerializedTypeAllowedBySchema(serialized, workitem, "gmtCreate");
                    assertSerializedTypeAllowedBySchema(serialized, workitem, "gmtModified");
                });
    }

    @SuppressWarnings("unchecked")
    private void assertSerializedTypeAllowedBySchema(JsonNode serialized, Map<String, Object> properties,
                                                     String field) {
        JsonNode value = serialized.get(field);
        assertNotNull(value, "serialized VO is missing field " + field);
        String jsonType = value.isTextual() ? "string"
                : value.isIntegralNumber() ? "integer"
                : value.isNumber() ? "number"
                : value.isBoolean() ? "boolean"
                : value.isNull() ? "null"
                : "object";
        Object declared = ((Map<String, Object>) properties.get(field)).get("type");
        List<String> allowed = declared instanceof List
                ? (List<String>) declared
                : List.of(String.valueOf(declared));
        assertTrue(allowed.contains(jsonType),
                "outputSchema declares " + field + " as " + allowed
                        + " but the Spring Jackson serializer emits a " + jsonType);
    }

    @Test
    void listToolOutputSchemasUseMcpCompatibleObjectEnvelope() {
        assertListOutputSchema(outputSchemaFor("autowonder.list_projects"), "id", "name");
        assertListOutputSchema(outputSchemaFor("autowonder.list_workitems"), "id", "title", "statusName");
        assertListOutputSchema(outputSchemaFor("autowonder.list_workitem_comments"), "id", "contentMd");
        assertListOutputSchema(outputSchemaFor("autowonder.list_status_templates"), "id", "name");
        assertListOutputSchema(outputSchemaFor("autowonder.list_sdlcs"), "id", "name", "status");
        assertListOutputSchema(outputSchemaFor("autowonder.list_agents"), "id", "name", "status");
        assertListOutputSchema(outputSchemaFor("autowonder.list_skills"), "id", "type", "name");
        assertListOutputSchema(outputSchemaFor("autowonder.list_categories"), "id", "parentId", "name");
        assertListOutputSchema(outputSchemaFor("autowonder.list_platform_skills"), "id", "name");

        assertTrue(service.listTools().stream()
                .allMatch(tool -> "object".equals(tool.getOutputSchema().get("type"))));
    }

    @Test
    void listToolCallsReturnPlainLists() {
        WorkitemVO workitem = new WorkitemVO();
        workitem.setId(1L);
        when(workitemService.listItems(null, null, null, null, null, false, null, 100L, 7L, null, null, null, false, 1, 20))
                .thenReturn(List.of(workitem));

        SdlcVO sdlc = new SdlcVO();
        sdlc.setId(2L);
        when(sdlcService.list(100L, null, null, null, 1, 20)).thenReturn(List.of(sdlc));

        AgentVO agent = new AgentVO();
        agent.setId(3L);
        when(agentService.list(100L, null, null, null, 1, 20)).thenReturn(List.of(agent));

        SkillVO skill = new SkillVO();
        skill.setId(4L);
        when(skillService.list(100L, null, null, true, false, 1, 20)).thenReturn(List.of(skill));

        assertEquals(List.of(workitem), call(principal, "autowonder.list_workitems", Map.of()));
        assertEquals(List.of(sdlc), call(principal, "autowonder.list_sdlcs", Map.of()));
        assertEquals(List.of(agent), call(principal, "autowonder.list_agents", Map.of()));
        assertEquals(List.of(skill), call(principal, "autowonder.list_skills", Map.of()));
    }

    @Test
    void listWorkitemsExposesSquadFilterSchemaAndAttributionDescription() {
        Map<String, Object> schema = schemaFor("autowonder.list_workitems");
        Map<String, Object> squadIds = property(schema, "squadIds");
        assertEquals("array", squadIds.get("type"));
        assertEquals(Map.of("type", "integer"), squadIds.get("items"));
        String squadDescription = (String) squadIds.get("description");
        assertTrue(squadDescription.contains("current"));
        assertTrue(squadDescription.contains("Mutually exclusive with unassignedSquad"));

        Map<String, Object> unassigned = property(schema, "unassignedSquad");
        assertEquals("boolean", unassigned.get("type"));
        String unassignedDescription = (String) unassigned.get("description");
        assertTrue(unassignedDescription.contains("never executed"));
        assertTrue(unassignedDescription.contains("Mutually exclusive with squadIds"));

        String description = toolFor("autowonder.list_workitems").getDescription();
        assertTrue(description.contains("current squad membership"));
        assertTrue(description.contains("WORKITEM_CLARIFICATION"));
        assertTrue(description.contains("regardless of workitem status"));
        assertTrue(description.contains("no dispatch or"));
    }

    @Test
    void listWorkitemsForwardsSquadFiltersAndRejectsInvalidCombinations() {
        List<WorkitemVO> page = List.of();
        when(workitemService.listItems(null, null, null, null, null, false, null, WORKSPACE_ID, USER_ID, null, null, "11,12", false, 1, 20)).thenReturn(page);
        assertEquals(List.of(), call(principal, "autowonder.list_workitems", Map.of("squadIds", List.of(11, 12))));
        verify(workitemService).listItems(null, null, null, null, null, false, null, WORKSPACE_ID, USER_ID, null, null, "11,12", false, 1, 20);

        when(workitemService.listItems(null, null, null, null, null, false, null, WORKSPACE_ID, USER_ID, null, null, null, true, 1, 20)).thenReturn(page);
        assertEquals(List.of(), call(principal, "autowonder.list_workitems", Map.of("unassignedSquad", true)));
        verify(workitemService).listItems(null, null, null, null, null, false, null, WORKSPACE_ID, USER_ID, null, null, null, true, 1, 20);

        BizException exclusive = assertThrows(BizException.class,
                () -> call(principal, "autowonder.list_workitems",
                        Map.of("squadIds", List.of(11L), "unassignedSquad", true)));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), exclusive.getCode());

        for (Object invalid : List.of(List.of(0L), List.of(-3L), List.of("abc"), List.of("11"),
                List.of(1.5), List.of(11.0), List.of(java.math.BigInteger.valueOf(Long.MAX_VALUE).add(
                        java.math.BigInteger.ONE)))) {
            BizException failure = assertThrows(BizException.class,
                    () -> call(principal, "autowonder.list_workitems", Map.of("squadIds", invalid)));
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), failure.getCode());
        }
    }

    @Test
    void squadScopedListToolsExposeAnOptionalSquadIdFilter() {
        for (String tool : List.of("autowonder.list_sdlcs", "autowonder.list_agents",
                "autowonder.list_executors")) {
            Map<String, Object> schema = schemaFor(tool);
            Map<String, Object> squadId = property(schema, "squadId");
            assertNotNull(squadId, tool + " must declare a squadId filter");
            assertEquals("integer", squadId.get("type"), tool);
            assertNotNull(squadId.get("description"), tool);
            // Existing callers pass no squadId, so it must never become required.
            assertFalse(String.valueOf(schema.get("required")).contains("squadId"), tool);
        }
    }

    @Test
    void squadScopedListToolsExposeDerivedSquadAttribution() {
        for (String tool : List.of("autowonder.list_sdlcs", "autowonder.list_agents",
                "autowonder.list_executors")) {
            Map<String, Object> items = properties(itemsSchema(outputSchemaFor(tool)));
            assertNullableArray(items, "squadIds", "integer", tool);
            assertNullableArray(items, "squadNames", "string", tool);
        }

        Map<String, Object> squad = outputProperties(toolByName("autowonder.get_squad"));
        assertNullableArray(squad, "sdlcs", "object", "autowonder.get_squad");
        assertNullableArray(squad, "executors", "object", "autowonder.get_squad");
        assertTrue(properties(itemSchema((Map<String, Object>) squad.get("sdlcs")))
                .keySet().containsAll(List.of("id", "name", "workType", "status")));
        assertTrue(properties(itemSchema((Map<String, Object>) squad.get("executors")))
                .keySet().containsAll(List.of("id", "agentId", "agentName", "name", "status", "clientKind")));
    }

    @Test
    void serializedSquadAttributionNullsAreDeclaredNullableInOutputSchema() {
        // Squad attribution is derived, so callers that never ask for it get nulls. Only
        // mcp/dto/McpRpcResponse is @JsonInclude(NON_NULL); the nested VOs serialize their nulls into
        // structuredContent, and a strict MCP client rejects the whole tools/call response when the
        // declared outputSchema does not allow null. Serialize with the app's real mapper so that
        // mismatch is caught here rather than by digital workers.
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withUserConfiguration(JacksonConfig.class)
                .run(context -> {
                    ObjectMapper appMapper = context.getBean(ObjectMapper.class);

                    AgentVO agent = new AgentVO();
                    agent.setId(3L);
                    agent.setName("全栈开发");
                    JsonNode serializedAgent = appMapper.readTree(appMapper.writeValueAsString(agent));
                    assertAttributionNullsAreNullable(serializedAgent,
                            properties(outputSchemaFor("autowonder.get_agent")), "squadIds", "squadNames");
                    assertAttributionNullsAreNullable(serializedAgent,
                            properties(itemsSchema(outputSchemaFor("autowonder.list_agents"))),
                            "squadIds", "squadNames");

                    SdlcVO sdlc = new SdlcVO();
                    sdlc.setId(2L);
                    sdlc.setName("全栈交付");
                    JsonNode serializedSdlc = appMapper.readTree(appMapper.writeValueAsString(sdlc));
                    assertAttributionNullsAreNullable(serializedSdlc,
                            properties(outputSchemaFor("autowonder.get_sdlc")), "squadIds", "squadNames");
                    assertAttributionNullsAreNullable(serializedSdlc,
                            properties(itemsSchema(outputSchemaFor("autowonder.list_sdlcs"))),
                            "squadIds", "squadNames");

                    JsonNode serializedExecutor = appMapper.readTree(
                            appMapper.writeValueAsString(executor(9L, 5L, "QODER_CLI")));
                    assertAttributionNullsAreNullable(serializedExecutor,
                            properties(outputSchemaFor("autowonder.get_executor")), "squadIds", "squadNames");
                    assertAttributionNullsAreNullable(serializedExecutor,
                            properties(itemsSchema(outputSchemaFor("autowonder.list_executors"))),
                            "squadIds", "squadNames");

                    SquadVO squad = new SquadVO();
                    squad.setId(7L);
                    squad.setName("测试小队");
                    JsonNode serializedSquad = appMapper.readTree(appMapper.writeValueAsString(squad));
                    assertAttributionNullsAreNullable(serializedSquad,
                            outputProperties(toolByName("autowonder.get_squad")), "sdlcs", "executors");
                    assertAttributionNullsAreNullable(serializedSquad,
                            properties(itemsSchema(outputSchemaFor("autowonder.list_squads"))),
                            "sdlcs", "executors");
                });
    }

    @Test
    void serializedExecutorClientKindNullIsDeclaredNullableInOutputSchema() {
        // 存量数据里 clientKind 可为 null；用应用真实的 ObjectMapper 序列化，确认 list/get 的
        // 输出 Schema 都允许 null，而不是只在声明层测试。
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withUserConfiguration(JacksonConfig.class)
                .run(context -> {
                    ObjectMapper appMapper = context.getBean(ObjectMapper.class);

                    JsonNode serializedExecutor = appMapper.readTree(
                            appMapper.writeValueAsString(executor(9L, 5L, null)));
                    assertTrue(serializedExecutor.has("clientKind"), "clientKind was dropped by the serializer");
                    assertTrue(serializedExecutor.get("clientKind").isNull(),
                            "clientKind did not serialize as null");
                    assertAttributionNullsAreNullable(serializedExecutor,
                            properties(outputSchemaFor("autowonder.get_executor")), "clientKind");
                    assertAttributionNullsAreNullable(serializedExecutor,
                            properties(itemsSchema(outputSchemaFor("autowonder.list_executors"))),
                            "clientKind");
                });
    }

    @Test
    void listSdlcsAndListAgentsPushTheSquadFilterDownToTheServices() {
        SdlcVO sdlc = new SdlcVO();
        sdlc.setId(2L);
        when(sdlcService.list(100L, null, null, List.of(7L), 1, 20)).thenReturn(List.of(sdlc));
        when(sdlcService.listWithDetails(100L, null, null, List.of(7L), 1, 20)).thenReturn(List.of(sdlc));

        AgentVO agent = new AgentVO();
        agent.setId(3L);
        when(agentService.list(100L, null, null, List.of(7L), 1, 20)).thenReturn(List.of(agent));
        when(agentService.listWithDetails(100L, null, null, List.of(7L), 1, 20)).thenReturn(List.of(agent));

        assertEquals(List.of(sdlc), call(principal, "autowonder.list_sdlcs", Map.of("squadId", 7L)));
        assertEquals(List.of(agent), call(principal, "autowonder.list_agents", Map.of("squadId", 7L)));

        verify(sdlcService).list(100L, null, null, List.of(7L), 1, 20);
        verify(agentService).list(100L, null, null, List.of(7L), 1, 20);

        assertEquals(List.of(sdlc), call(principal, "autowonder.list_sdlcs",
                Map.of("squadId", 7L, "includeDetails", true)));
        assertEquals(List.of(agent), call(principal, "autowonder.list_agents",
                Map.of("squadId", 7L, "includeDetails", true)));
        verify(sdlcService).listWithDetails(100L, null, null, List.of(7L), 1, 20);
        verify(agentService).listWithDetails(100L, null, null, List.of(7L), 1, 20);
    }

    @Test
    void expandedListAndVersionSchemasDocumentReturnedFields() {
        Map<String, Object> versionStatus = outputSchemaFor("autowonder.get_agent_version_status");
        Map<String, Object> versionSummary = arrayItemSchema(property(versionStatus, "versions"));
        assertTrue(properties(versionSummary).containsKey("roleCode"));
        assertTrue(properties(versionSummary).containsKey("submitNote"));

        Map<String, Object> agentItem = itemsSchema(outputSchemaFor("autowonder.list_agents"));
        Map<String, Object> effectiveVersion = property(agentItem, "effectiveVersion");
        assertTrue(properties(effectiveVersion).containsKey("roleCode"));
        assertTrue(property(agentItem, "versions").get("items") != null);

        Map<String, Object> sdlcItem = itemsSchema(outputSchemaFor("autowonder.list_sdlcs"));
        assertTrue(String.valueOf(properties(sdlcItem).get("stepCount")).contains("includeDetails=true"));
    }

    @Test
    void listExecutorsFiltersBySquadOnBothTheWorkspaceAndTheAgentScope() {
        ExecutorVO agentFive = executor(9L, 5L, "QODER_CLI");
        ExecutorVO agentSix = executor(13L, 6L, "QODER_CLI");
        when(executorService.listAll(WORKSPACE_ID, List.of(7L))).thenReturn(List.of(agentFive, agentSix));

        assertEquals(List.of(agentFive, agentSix),
                call(principal, "autowonder.list_executors", Map.of("squadId", 7L)));
        assertEquals(List.of(agentFive), call(principal, "autowonder.list_executors",
                Map.of("agentId", 5L, "squadId", 7L)));

        verify(executorService, times(2)).listAll(WORKSPACE_ID, List.of(7L));
        // squadId is pushed into SQL on both scopes; only the agentId column is narrowed in memory.
        verify(executorService, never()).listAll(eq(WORKSPACE_ID), isNull());
        verify(executorService, never()).listByAgent(anyLong(), anyLong());
    }

    @Test
    void listExecutorsAgentScopeKeepsSquadFilteringWhenAttributionIsNotWired() {
        // squadIds stays null on every row, exactly as it does when the optional attribution bean
        // is absent; narrowing on it used to silently return an empty list.
        ExecutorVO inScope = executor(9L, 5L, "QODER_CLI");
        ExecutorVO otherAgent = executor(13L, 6L, "QODER_CLI");
        when(executorService.listAll(WORKSPACE_ID, List.of(7L))).thenReturn(List.of(inScope, otherAgent));

        assertEquals(List.of(inScope), call(principal, "autowonder.list_executors",
                Map.of("agentId", 5L, "squadId", 7L)));
    }

    @SuppressWarnings("unchecked")
    private void assertNullableArray(Map<String, Object> properties, String name, String itemType,
            String tool) {
        Map<String, Object> property = (Map<String, Object>) properties.get(name);
        assertNotNull(property, tool + " must declare " + name);
        assertEquals(List.of("array", "null"), property.get("type"), tool + "." + name);
        assertEquals(itemType, ((Map<String, Object>) property.get("items")).get("type"),
                tool + "." + name);
    }

    @Test
    void addSdlcStepSchemaIncludesSupportedCreateFields() {
        Map<String, Object> schema = schemaFor("autowonder.add_sdlc_step");
        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");

        assertTrue(properties.keySet().containsAll(List.of("sdlcId", "stepOrder", "name", "kind",
                "instructionMd", "checklistJson", "gatePolicyJson", "required", "timeoutSeconds",
                "retryBudget", "code", "handlerType", "handlerRoleRef", "statusOnEnterCode",
                "onSuccess", "onFail")));
        assertEquals(List.of("workspaceId", "sdlcId"), schema.get("required"));
    }

    @Test
    void updateSdlcStepSchemaOnlyIncludesSupportedUpdateFields() {
        Map<String, Object> schema = schemaFor("autowonder.update_sdlc_step");
        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");

        assertTrue(properties.keySet().containsAll(List.of("sdlcId", "stepId", "name", "kind",
                "instructionMd", "checklistJson", "gatePolicyJson", "required", "timeoutSeconds",
                "retryBudget", "code", "handlerType", "handlerRoleRef", "statusOnEnterCode",
                "onSuccess", "onFail")));
        assertFalse(properties.containsKey("stepOrder"));
        assertEquals(List.of("workspaceId", "sdlcId", "stepId"), schema.get("required"));
    }

    @Test
    void sdlcMutationToolsAdvertiseEnabledLifecycle() {
        for (String name : List.of("autowonder.update_sdlc", "autowonder.add_sdlc_step",
                "autowonder.update_sdlc_step", "autowonder.delete_sdlc_step",
                "autowonder.reorder_sdlc_steps")) {
            assertTrue(toolFor(name).getDescription().contains("including enabled"), name);
        }
    }

    @Test
    void sdlcFlowCapabilitiesAdvertiseTheDigitalWorkerSopAlias() {
        for (String name : List.of("autowonder.create_sdlc", "autowonder.list_sdlcs",
                "autowonder.get_sdlc", "autowonder.update_sdlc", "autowonder.delete_sdlc",
                "autowonder.add_sdlc_step", "autowonder.update_sdlc_step",
                "autowonder.delete_sdlc_step", "autowonder.reorder_sdlc_steps",
                "autowonder.enable_sdlc", "autowonder.disable_sdlc")) {
            assertTrue(toolFor(name).getDescription().contains("数字人工作SOP"), name);
        }
        PlatformSkillVO sdlcManager = new PlatformSkillCatalog().list().stream()
                .filter(skill -> "autowonder-sdlc-manager".equals(skill.getId()))
                .findFirst().orElseThrow();
        assertTrue(sdlcManager.getDescription().contains("数字人工作SOP"), sdlcManager.getDescription());
    }

    @Test
    void updateSdlcStepAdvertisesActiveFlowContentEdits() {
        String description = toolFor("autowonder.update_sdlc_step").getDescription();
        assertTrue(description.contains("active flows"), description);
        assertTrue(description.contains("checklistJson"), description);
    }

    @Test
    void sdlcStepToolsDocumentChecklistAndGatePolicyExamples() {
        for (String name : List.of("autowonder.add_sdlc_step", "autowonder.update_sdlc_step")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> properties =
                    (Map<String, Object>) schemaFor(name).get("properties");
            @SuppressWarnings("unchecked")
            Map<String, Object> checklist = (Map<String, Object>) properties.get("checklistJson");
            @SuppressWarnings("unchecked")
            Map<String, Object> gatePolicy = (Map<String, Object>) properties.get("gatePolicyJson");
            assertTrue(String.valueOf(checklist.get("description")).contains("e.g."), name);
            assertTrue(String.valueOf(gatePolicy.get("description")).contains("passCriteria"), name);
        }
    }

    @Test
    void listProjectsOutputSchemaExposesTheAccessLevel() {
        Map<String, Object> itemSchema = itemsSchema(
                outputSchemaFor("autowonder.list_projects"));

        assertTrue(properties(itemSchema).containsKey("accessLevel"));
        assertTrue(properties(itemSchema).containsKey("id"));
    }

    @Test
    void listProjectsOutputSchemaAllowsAnUnsetDescription() {
        Map<String, Object> itemSchema = itemsSchema(outputSchemaFor("autowonder.list_projects"));
        assertEquals(List.of("string", "null"), ((Map<?, ?>) properties(itemSchema).get("description")).get("type"));
    }

    @Test
    void listProjectsDiscoversEveryAccessibleWorkspaceWithItsAccessLevel() {
        WorkspaceVO first = new WorkspaceVO();
        first.setId(100L);
        first.setName("token-workspace");
        first.setAccessLevel(WorkspaceAccessLevel.ADMIN);
        WorkspaceVO second = new WorkspaceVO();
        second.setId(200L);
        second.setName("other-workspace");
        second.setAccessLevel(WorkspaceAccessLevel.READ_ONLY);
        when(workspaceService.listByUserWithAccess(USER_ID)).thenReturn(List.of(first, second));

        Object result = service.call(
                McpAccessTokenService.Principal.personal(USER_ID, 1L),
                "autowonder.list_projects", Map.of());

        assertEquals(List.of(first, second), result);
        verify(workspaceService).listByUserWithAccess(USER_ID);
        verify(workspaceService, never()).getCurrent(anyLong());
    }

    @Test
    void taskScopedTokenListsOnlyItsOwnWorkspace() {
        WorkspaceVO pinned = new WorkspaceVO();
        pinned.setId(WORKSPACE_ID);
        when(workspaceService.scopedWorkspace(WORKSPACE_ID, WorkspaceAccessLevel.READ_WRITE)).thenReturn(pinned);

        Object result = service.call(dispatchPrincipal(-321L),
                "autowonder.list_projects", Map.of());

        assertEquals(List.of(pinned), result);
        verify(workspaceService, never()).listByUserWithAccess(anyLong());
    }

    @Test
    void listProjectsNeedsNoWorkspaceIdAndNoMembershipResolution() {
        when(workspaceService.listByUserWithAccess(USER_ID)).thenReturn(List.of());

        service.call(McpAccessTokenService.Principal.personal(USER_ID, 1L),
                "autowonder.list_projects", Map.of());

        verify(workspaceService, never()).activeAccessLevel(anyLong(), anyLong());
    }

    @Test
    void createWorkitemChecksPermissionAndDelegates() {
        WorkitemVO created = new WorkitemVO();
        created.setId(99L);
        when(workitemService.create(any(CreateWorkitemRequest.class), eq(100L), eq(7L))).thenReturn(created);

        Object result = call(principal, "autowonder.create_workitem",
                Map.of("workType", "REQ", "title", "MCP create", "contentMd", "body"));

        assertSame(created, result);
        verify(workitemService).create(argThat(req ->
                "REQ".equals(req.getWorkType()) && "MCP create".equals(req.getTitle())), eq(100L), eq(7L));
    }

    @Test
    void createWorkitemSchemaExposesOptionalAssigneeFields() {
        Map<String, Object> schema = schemaFor("autowonder.create_workitem");
        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");

        assertTrue(properties.keySet().containsAll(List.of("workType", "title", "contentMd",
                "priority", "assigneeType", "assigneeRef", "sdlcId", "squadId", "scheduledStartAt")));
        // Assignee fields are optional so existing callers keep working; only
        // workType and title remain required.
        assertEquals(List.of("workspaceId", "workType", "title"), schema.get("required"));
    }

    @Test
    void createWorkitemDelegatesAssigneeFieldsToService() {
        WorkitemVO created = new WorkitemVO();
        created.setId(99L);
        when(workitemService.create(any(CreateWorkitemRequest.class), eq(100L), eq(7L))).thenReturn(created);

        Object result = call(principal, "autowonder.create_workitem",
                Map.of("workType", "REQ", "title", "MCP create", "assigneeType", "AGENT",
                        "assigneeRef", 12L, "sdlcId", 8L, "squadId", 4L));

        assertSame(created, result);
        verify(workitemService).create(argThat(req -> "REQ".equals(req.getWorkType())
                && "AGENT".equals(req.getAssigneeType())
                && Long.valueOf(12L).equals(req.getAssigneeRef())
                && Long.valueOf(8L).equals(req.getSdlcId())
                && Long.valueOf(4L).equals(req.getSquadId())), eq(100L), eq(7L));
    }

    @Test
    void createWorkitemSchemaExposesOptionalCreatorId() {
        Map<String, Object> schema = schemaFor("autowonder.create_workitem");
        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");

        assertTrue(properties.containsKey("creatorId"));
        assertEquals("integer", ((Map<?, ?>) properties.get("creatorId")).get("type"));
        assertEquals(List.of("workspaceId", "workType", "title"), schema.get("required"));
    }

    @Test
    void createWorkitemDescriptionDocumentsOwnerOnlyCreator() {
        String description = toolFor("autowonder.create_workitem").getDescription();

        assertTrue(description.contains("creatorId"));
        assertTrue(description.contains("owner"));
        assertTrue(description.contains("READ_WRITE"));
    }

    @Test
    void createWorkitemDelegatesCreatorIdToService() {
        WorkitemVO created = new WorkitemVO();
        created.setId(99L);
        when(workitemService.create(any(CreateWorkitemRequest.class), eq(100L), eq(7L))).thenReturn(created);

        Object result = call(principal, "autowonder.create_workitem",
                Map.of("workType", "REQ", "title", "MCP create", "creatorId", 88L));

        assertSame(created, result);
        verify(workitemService).create(argThat(req -> "REQ".equals(req.getWorkType())
                && Long.valueOf(88L).equals(req.getCreatorId())), eq(100L), eq(7L));
    }

    @Test
    void updateWorkitemTagsPassesHumanActorForPersonalCredential() {
        WorkitemVO updated = new WorkitemVO();
        updated.setId(99L);
        updated.setTags(List.of("发布"));
        when(workitemService.updateTags(eq(99L), eq("replace"), eq(List.of("发布")), eq(100L), eq(7L),
                any(AssignmentActor.class))).thenReturn(updated);

        Object result = call(principal, "autowonder.update_workitem_tags",
                Map.of("id", 99L, "action", "replace", "tags", List.of("发布")));

        assertSame(updated, result);
        ArgumentCaptor<AssignmentActor> actor = ArgumentCaptor.forClass(AssignmentActor.class);
        verify(workitemService).updateTags(eq(99L), eq("replace"), eq(List.of("发布")), eq(100L), eq(7L),
                actor.capture());
        assertEquals("HUMAN", actor.getValue().type());
        assertEquals(7L, actor.getValue().ref());
    }

    @Test
    void managedPrincipalReachesDomainAndIsClearedAfterFailure() {
        var writes = new com.aliyun.autowonder.dispatch.ManagedWriteGuard(null);
        ReflectionTestUtils.setField(service, "managedWrites", writes);
        var instance = new com.aliyun.autowonder.runtimeinstance.ManagedProtocol.InstanceRef("installation",
                com.aliyun.autowonder.runtimeinstance.ManagedProtocol.Decimal.of(10),
                com.aliyun.autowonder.runtimeinstance.ManagedProtocol.Decimal.of(100),
                com.aliyun.autowonder.runtimeinstance.ManagedProtocol.Decimal.of(100));
        var fence = new com.aliyun.autowonder.runtimeinstance.ManagedProtocol.ExecutionFence(
                com.aliyun.autowonder.runtimeinstance.ManagedProtocol.Decimal.of(20),
                com.aliyun.autowonder.runtimeinstance.ManagedProtocol.Decimal.of(3),
                com.aliyun.autowonder.runtimeinstance.ManagedProtocol.Decimal.of(5),
                com.aliyun.autowonder.runtimeinstance.ManagedProtocol.Decimal.of(321), null,
                com.aliyun.autowonder.runtimeinstance.ManagedProtocol.Decimal.of(1));
        dispatchPrincipal(-321L); // Existing dispatch-boundary authorization fixture.
        var actor = new McpAccessTokenService.Principal(100L, 7, -321,
                WorkspaceAccessLevel.READ_WRITE, McpAccessTokenService.CredentialType.DISPATCH,
                null, new McpAccessTokenService.ManagedExecution(instance, fence));
        when(workitemService.updateTags(eq(99L), eq("add"), eq(List.of("x")), eq(100L), eq(7L),
                any(AssignmentActor.class))).thenAnswer(invocation -> {
                    // The domain must see the authenticated context even though this fixture has no DB transaction.
                    writes.verifyForCommit(100);
                    return null;
                });
        assertThrows(IllegalStateException.class, () -> call(actor, "autowonder.update_workitem_tags",
                Map.of("id", 99L, "action", "add", "tags", List.of("x"))));
        assertDoesNotThrow(() -> writes.verifyForCommit(100));
        assertDoesNotThrow(() -> call(principal, "autowonder.update_workitem_tags",
                Map.of("id", 99L, "action", "add", "tags", List.of("x"))));
    }

    @Test
    void updateWorkitemTagsUsesDispatchOwnerAgentActor() {
        WorkitemVO updated = new WorkitemVO();
        updated.setId(99L);
        when(workitemService.updateTags(eq(99L), eq("add"), eq(List.of("线上")), eq(100L), eq(7L),
                any(AssignmentActor.class))).thenReturn(updated);

        Object result = call(dispatchPrincipal(-321L), "autowonder.update_workitem_tags",
                Map.of("id", 99L, "action", "add", "tags", List.of("线上")));

        assertSame(updated, result);
        ArgumentCaptor<AssignmentActor> actor = ArgumentCaptor.forClass(AssignmentActor.class);
        verify(workitemService).updateTags(eq(99L), eq("add"), eq(List.of("线上")), eq(100L), eq(7L),
                actor.capture());
        assertEquals("AGENT", actor.getValue().type());
        assertEquals(40014L, actor.getValue().ref());
    }

    @Test
    void updateWorkitemTagsRejectsUnknownActionAndNonStringTags() {
        for (Map<String, Object> args : List.of(
                Map.<String, Object>of("id", 99L, "action", "rename", "tags", List.of("x")),
                Map.<String, Object>of("id", 99L, "action", "replace", "tags", "x"),
                Map.<String, Object>of("id", 99L, "action", "replace", "tags", List.of(1)))) {
            assertThrows(BizException.class,
                    () -> call(principal, "autowonder.update_workitem_tags", args));
        }

        verifyNoInteractions(workitemService);
    }

    @Test
    void updateWorkitemTagsToolDeclaresActionEnumAndTagArray() {
        Map<String, Object> schema = schemaFor("autowonder.update_workitem_tags");

        assertEquals(List.of("workspaceId", "id", "action", "tags"), schema.get("required"));
        assertEquals(List.of("replace", "add", "remove"), property(schema, "action").get("enum"));
        assertEquals("array", property(schema, "tags").get("type"));
        assertEquals(Map.of("type", "string"), property(schema, "tags").get("items"));
    }

    @Test
    void configureWorkitemDeliverySavesConfigurationWithoutStartingDelivery() {
        WorkitemVO prepared = new WorkitemVO();
        prepared.setId(99L);
        when(workitemService.configureDelivery(99L, 12L, 8L, 4L, 100L, 7L)).thenReturn(prepared);

        assertSame(prepared, call(principal, "autowonder.configure_workitem_delivery",
                Map.of("id", 99L, "agentId", 12L, "sdlcId", 8L, "squadId", 4L)));
        verify(workitemService).configureDelivery(99L, 12L, 8L, 4L, 100L, 7L);
        verify(workitemService, never()).assign(anyLong(), anyString(), any(), any(), any(), any(), anyLong(), anyLong());
        assertTrue(properties(outputSchemaFor("autowonder.configure_workitem_delivery")).containsKey("sdlcId"));
    }

    @Test
    void workitemViewCanPrepareButReadOnlyAndDispatchCredentialsCannot() {
        WorkitemVO prepared = new WorkitemVO();
        when(workitemService.configureDelivery(99L, 12L, null, null, 100L, 7L)).thenReturn(prepared);
        Map<String, Object> args = Map.of("workspaceId", WORKSPACE_ID, "id", 99L, "agentId", 12L);
        assertSame(prepared, service.callWorkitemReaderTool(principal, "autowonder.configure_workitem_delivery", args));
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(
                scopedPrincipal(WorkspaceAccessLevel.READ_ONLY), "autowonder.configure_workitem_delivery", args));
        assertThrows(BizException.class, () -> call(dispatchPrincipal(-321L),
                "autowonder.configure_workitem_delivery", args));
        verify(workitemService, times(1)).configureDelivery(anyLong(), anyLong(), any(), any(), anyLong(), anyLong());
        assertTrue(service.listTools(dispatchPrincipal(-321L)).stream()
                .noneMatch(tool -> "autowonder.configure_workitem_delivery".equals(tool.getName())));
    }

    @Test
    void assignWorkitemReturnsEarlyApprovalRejectionInsteadOfReportingAStart() {
        var denied = BizException.keyed(ErrorCode.CONFLICT, "approval.error.execution_blocked",
                new Object[]{"APPROVAL_MISSING"}, "approval missing");
        when(workitemService.assign(99L, "AGENT", 12L, null, null, null, 100L, 7L)).thenThrow(denied);
        assertSame(denied, assertThrows(BizException.class, () -> call(principal, "autowonder.assign_workitem",
                Map.of("id", 99L, "assigneeType", "AGENT", "assigneeRef", 12L))));
    }

    @Test
    void commentWarningsRemainPartOfTheMcpResponseContract() {
        Map<String, Object> warning = itemSchema(property(outputSchemaFor("autowonder.add_workitem_comment"),
                "interactionWarnings"));
        assertTrue(properties(warning).keySet().containsAll(List.of("code", "reason", "discussionKey", "message")));
        assertNullableField(properties(warning), "discussionKey", "string");
    }

    @Test
    void assignWorkitemDelegatesWithDeliveryOptions() {
        WorkitemVO assigned = new WorkitemVO();
        assigned.setId(99L);
        when(workitemService.assign(99L, "AGENT", 12L, 8L, 4L, null, 100L, 7L)).thenReturn(assigned);

        Object result = call(principal, "autowonder.assign_workitem",
                Map.of("id", 99L, "assigneeType", "AGENT", "assigneeRef", 12L, "sdlcId", 8L, "squadId", 4L));

        assertSame(assigned, result);
    }

    @Test
    void assignWorkitemParsesScheduledStartAtIsoInstant() {
        WorkitemVO assigned = new WorkitemVO();
        assigned.setId(99L);
        java.util.Date scheduled = java.util.Date.from(java.time.Instant.parse("2026-09-01T02:00:00Z"));
        when(workitemService.assign(99L, "AGENT", 12L, null, null, scheduled, 100L, 7L)).thenReturn(assigned);

        Object result = call(principal, "autowonder.assign_workitem",
                Map.of("id", 99L, "assigneeType", "AGENT", "assigneeRef", 12L,
                        "scheduledStartAt", "2026-09-01T02:00:00Z"));

        assertSame(assigned, result);
    }

    @Test
    void assignWorkitemRejectsInvalidScheduledStartAt() {
        assertThrows(BizException.class, () -> call(principal, "autowonder.assign_workitem",
                Map.of("id", 99L, "assigneeType", "AGENT", "assigneeRef", 12L,
                        "scheduledStartAt", "not-a-time")));

        verify(workitemService, never()).assign(anyLong(), anyString(), any(), any(), any(),
                any(java.util.Date.class), anyLong(), anyLong());
    }

    @Test
    void assignWorkitemSchemaExposesScheduledStartAt() {
        Map<String, Object> assignProperties = property(schemaFor("autowonder.assign_workitem"), "scheduledStartAt");
        assertEquals("string", assignProperties.get("type"));
        Map<String, Object> createProperties = property(schemaFor("autowonder.create_workitem"), "scheduledStartAt");
        assertEquals("string", createProperties.get("type"));
        Map<String, Object> tagProperties = property(schemaFor("autowonder.list_workitems"), "tag");
        assertEquals("string", tagProperties.get("type"));
    }

    @Test
    void scheduledStartAtDescriptionWarnsNotToFillWithoutExplicitUserRequest() {
        for (String toolName : new String[] { "autowonder.create_workitem", "autowonder.assign_workitem" }) {
            Map<String, Object> props = property(schemaFor(toolName), "scheduledStartAt");
            String description = (String) props.get("description");
            assertNotNull(description, toolName + " scheduledStartAt description missing");
            assertTrue(description.startsWith("Optional."), toolName + " must state the parameter is optional");
            assertTrue(description.contains("ISO-8601 instant"), toolName + " must state the time format");
            assertTrue(description.contains("Do not fill this parameter unless the user explicitly "
                    + "requests scheduled execution"),
                    toolName + " must instruct not to fill without an explicit user request");
        }
    }

    @Test
    void dispatchTokenAssignmentUsesDispatchAgentAsActorAndKeepsDispatchScope() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, 100L, 99L, 40014L);
        AgentVO agent = new AgentVO();
        agent.setId(40014L);
        agent.setName("AW开发数字人");
        WorkitemVO assigned = new WorkitemVO();
        assigned.setId(99L);
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        when(agentService.get(40014L, WORKSPACE_ID)).thenReturn(agent);
        when(workitemService.assignAs(99L, "HUMAN", 77L, null, 4L, null, 100L, 7L,
                AssignmentActor.agent(40014L, "AW开发数字人"))).thenReturn(assigned);

        Object result = call(dispatchPrincipal, "autowonder.assign_workitem",
                Map.of("id", 99L, "assigneeType", "HUMAN", "assigneeRef", 77L, "squadId", 4L));

        assertSame(assigned, result);
        verify(workitemService).assignAs(99L, "HUMAN", 77L, null, 4L, null, 100L, 7L,
                AssignmentActor.agent(40014L, "AW开发数字人"));
        verify(workitemService, never()).assign(anyLong(), anyString(), any(), any(), any(), any(), anyLong(), anyLong());
    }

    @Test
    void dispatchTokenCannotAssignAnotherWorkitem() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 98L, 40014L));

        assertThrows(BizException.class, () -> call(dispatchPrincipal,
                "autowonder.assign_workitem",
                Map.of("id", 99L, "assigneeType", "HUMAN", "assigneeRef", 77L)));

        verify(workitemService, never()).assignAs(anyLong(), anyString(), any(), any(), any(), any(), anyLong(), anyLong(), any());
        verify(workitemService, never()).assign(anyLong(), anyString(), any(), any(), any(), any(), anyLong(), anyLong());
    }

    @Test
    void scheduledTaskRunDispatchCanAssignAnyWorkitemInWorkspace() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO runDispatch = dispatch(321L, WORKSPACE_ID, 20331L, 40014L);
        runDispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        AgentVO agent = new AgentVO();
        agent.setId(40014L);
        agent.setName("AW开发数字人");
        WorkitemVO assigned = new WorkitemVO();
        assigned.setId(10988L);
        when(dispatchDao.findById(321L)).thenReturn(runDispatch);
        when(agentService.get(40014L, WORKSPACE_ID)).thenReturn(agent);
        when(workitemService.assignAs(10988L, "AGENT", 10036L, null, null, null, 100L, 7L,
                AssignmentActor.agent(40014L, "AW开发数字人"))).thenReturn(assigned);

        Object result = call(dispatchPrincipal, "autowonder.assign_workitem",
                Map.of("id", 10988L, "assigneeType", "AGENT", "assigneeRef", 10036L));

        assertSame(assigned, result);
        verify(workitemService).assignAs(10988L, "AGENT", 10036L, null, null, null, 100L, 7L,
                AssignmentActor.agent(40014L, "AW开发数字人"));
    }

    @Test
    void scheduledTaskRunDispatchRejectsMissingWorkitemId() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);

        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(dispatchPrincipal, "autowonder.assign_workitem",
                        Map.of("assigneeType", "AGENT", "assigneeRef", 10036L))).getCode());
        verify(workitemService, never()).assignAs(anyLong(), anyString(), any(), any(), any(), any(), anyLong(), anyLong(), any());
    }

    @Test
    void readOnlyDispatchCredentialCannotAssignWorkitem() {
        var readOnlyDispatch = new McpAccessTokenService.Principal(
                WORKSPACE_ID, USER_ID, -321L, WorkspaceAccessLevel.READ_ONLY,
                McpAccessTokenService.CredentialType.DISPATCH);

        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(readOnlyDispatch, "autowonder.assign_workitem",
                        Map.of("id", 10988L, "assigneeType", "AGENT", "assigneeRef", 10036L))).getCode());
        verify(workitemService, never()).assignAs(anyLong(), anyString(), any(), any(), any(), any(), anyLong(), anyLong(), any());
    }

    @Test
    void addWorkitemCommentSchemaExposesTargetAgentIds() {
        Map<String, Object> targetAgentIds = property(
                schemaFor("autowonder.add_workitem_comment"), "targetAgentIds");
        Map<String, Object> targetHumanIds = property(
                schemaFor("autowonder.add_workitem_comment"), "targetHumanIds");

        assertEquals("array", targetAgentIds.get("type"));
        assertEquals("integer", itemSchema(targetAgentIds).get("type"));
        assertEquals("array", targetHumanIds.get("type"));
        assertEquals("integer", itemSchema(targetHumanIds).get("type"));
    }

    @Test
    void workitemViewPostsAsCredentialOwnerWithOriginalContentAndTargets() {
        String text = "继续处理 **original**";
        Map<String, Object> args = withWorkspaceId(Map.of("id", 99L, "contentMd", text,
                "targetHumanIds", List.of(8L), "targetAgentIds", List.of(12L)));
        CommentVO result = new CommentVO();
        when(guidanceService.addCommentWithInteraction(WORKSPACE_ID, 99L, text, List.of(8L), List.of(12L), USER_ID))
                .thenReturn(result);
        assertSame(result, service.callWorkitemReaderTool(principal, "autowonder.add_workitem_comment", args));
        verify(guidanceService).addCommentWithInteraction(WORKSPACE_ID, 99L, text, List.of(8L), List.of(12L), USER_ID);

        var viewer = principal(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(viewer, "autowonder.add_workitem_comment", args));
        verifyNoMoreInteractions(guidanceService);
    }

    @Test
    void workitemViewNeverWritesAScheduledRunCommentWithTheSameId() {
        var caller = dispatchPrincipal(-321L);
        var dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        var runComments = mock(ScheduledTaskRunCommentService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);
        var args = withWorkspaceId(Map.of("id", 99L, "contentMd", "工单评论"));
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(caller, "autowonder.add_workitem_comment", args));
        verifyNoInteractions(runComments, guidanceService);
    }

    @Test
    void addWorkitemCommentCreatesDistinctTargetInteractions() {
        CommentVO comment = new CommentVO();
        comment.setId(55L);
        when(guidanceService.addCommentWithInteraction(100L, 99L, "@workers please review",
                java.util.Arrays.asList(9L, null, 9L), java.util.Arrays.asList(12L, null, 12L, 13L), 7L))
                .thenReturn(comment);

        Object result = call(principal, "autowonder.add_workitem_comment",
                Map.of("id", 99L, "contentMd", "@workers please review",
                        "targetAgentIds", java.util.Arrays.asList(12L, null, 12L, 13L),
                        "targetHumanIds", java.util.Arrays.asList(9L, null, 9L)));

        assertSame(comment, result);
        // 评论与其交互必须由同一个事务入口落库，散写会让关闭交付时的整笔回滚失效。
        verify(guidanceService).addCommentWithInteraction(100L, 99L, "@workers please review",
                java.util.Arrays.asList(9L, null, 9L), java.util.Arrays.asList(12L, null, 12L, 13L), 7L);
        verify(workitemService, never()).addComment(anyLong(), anyString(), anyList(), anyLong(), anyLong());
        verifyNoMoreInteractions(guidanceService);
    }

    @Test
    void addWorkitemCommentPropagatesClosedDeliveryFailureUntouched() {
        BizException closed = BizException.keyed(ErrorCode.WORKITEM_DELIVERY_CLOSED,
                "workitem.comment.delivery_closed", new Object[0], "交付已关闭，评论未发送，无法启动数字员工");
        // targetHumanIds 未传时为 null，必须用 isNull() 匹配，anyList() 不匹配 null。
        when(guidanceService.addCommentWithInteraction(eq(100L), eq(99L), anyString(), isNull(),
                eq(List.of(40013L)), eq(7L))).thenThrow(closed);

        BizException failure = assertThrows(BizException.class, () -> call(principal,
                "autowonder.add_workitem_comment", Map.of("id", 99L, "contentMd", "@AW全栈开发 看下",
                        "targetAgentIds", List.of(40013L))));

        assertEquals("13024", failure.getCode());
        assertEquals("workitem.comment.delivery_closed", failure.getMessageKey());
        verify(workitemService, never()).addComment(anyLong(), anyString(), anyList(), anyLong(), anyLong());
    }

    @Test
    void dispatchTokenAddsCommentAsDispatchAgent() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, 100L, 99L, 40014L);
        CommentVO comment = new CommentVO();
        comment.setId(56L);
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        when(guidanceService.addAgentCommentWithInteraction(eq(100L), eq(99L), eq(40014L), eq(7L),
                eq("review finished"), eq(List.of(77L)), isNull())).thenReturn(comment);

        Object result = call(dispatchPrincipal, "autowonder.add_workitem_comment",
                Map.of("id", 99L, "contentMd", "review finished", "targetHumanIds", List.of(77L)));

        assertSame(comment, result);
        verify(guidanceService).addAgentCommentWithInteraction(eq(100L), eq(99L), eq(40014L), eq(7L),
                eq("review finished"), eq(List.of(77L)), isNull());
        verify(workitemService, never()).addAgentComment(anyLong(), anyString(), anyList(), anyLong(), anyLong(), any());
        verify(workitemService, never()).addComment(anyLong(), anyString(), anyList(), anyLong(), anyLong());
        verifyNoInteractions(capabilityGuard);
    }

    @Test
    void dispatchTokenCannotAddCommentToAnotherWorkitem() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 98L, 40014L));

        assertThrows(BizException.class, () -> call(dispatchPrincipal,
                "autowonder.add_workitem_comment", Map.of("id", 99L, "contentMd", "wrong scope")));

        verify(workitemService, never()).addAgentComment(anyLong(), anyString(), anyList(), anyLong(), anyLong(), any());
        verify(workitemService, never()).addComment(anyLong(), anyString(), anyList(), anyLong(), anyLong());
    }

    @Test
    void scheduledRunDispatchCommentNeverFallsThroughToEqualNumberedWorkitem() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, 100L, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        ScheduledTaskRunCommentService runComments = mock(ScheduledTaskRunCommentService.class);
        CommentVO comment = new CommentVO(); comment.setId(56L);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        when(runComments.addAgentComment(100L, 99L, 40014L, "run-only", List.of(), List.of())).thenReturn(comment);

        assertSame(comment, call(dispatchPrincipal, "autowonder.add_workitem_comment",
                Map.of("id", 99L, "contentMd", "run-only")));

        verify(runComments).addAgentComment(100L, 99L, 40014L, "run-only", List.of(), List.of());
        verifyNoInteractions(workitemService, guidanceService);
    }

    @Test
    void unavailableScheduledDispatchFailsBeforeRunCommentOrEqualNumberedWorkitem() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, 100L, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        ScheduledTaskRunCommentService runComments = mock(ScheduledTaskRunCommentService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        doThrow(new BizException(ErrorCode.SCHEDULED_TASK_SCHEMA_NOT_READY))
                .when(capabilityGuard).requireAvailable("mcp");

        BizException failure = assertThrows(BizException.class, () -> call(dispatchPrincipal,
                "autowonder.add_workitem_comment", Map.of("id", 99L, "contentMd", "run-only")));

        assertEquals("30006", failure.getCode());
        verifyNoInteractions(runComments, workitemService, guidanceService);
    }

    @Test
    void unavailableScheduledDispatchRejectsGenericMutationBeforeWorkitemService() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, 100L, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        doThrow(new BizException(ErrorCode.SCHEDULED_TASK_SCHEMA_NOT_READY))
                .when(capabilityGuard).requireAvailable("mcp");

        BizException failure = assertThrows(BizException.class, () -> call(dispatchPrincipal,
                "autowonder.update_workitem", Map.of("id", 99L, "title", "must-not-mutate")));

        assertEquals("30006", failure.getCode());
        verifyNoInteractions(workitemService);
    }

    @Test
    void scheduledRunDispatchCommentForwardsExplicitGuidanceTargets() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, 100L, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        ScheduledTaskRunCommentService runComments = mock(ScheduledTaskRunCommentService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        when(runComments.addAgentComment(100L, 99L, 40014L, "@tester", List.of(40015L), List.of()))
                .thenReturn(new CommentVO());

        service.call(dispatchPrincipal, "autowonder.add_workitem_comment",
                Map.of("id", 99L, "contentMd", "@tester", "targetAgentIds", List.of(40015L)));

        verify(runComments).addAgentComment(100L, 99L, 40014L, "@tester", List.of(40015L), List.of());
        verifyNoInteractions(workitemService, guidanceService);
    }

    @Test
    void scheduledRunDispatchCommentForwardsExplicitHumanTargets() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, 100L, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        ScheduledTaskRunCommentService runComments = mock(ScheduledTaskRunCommentService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        when(runComments.addAgentComment(100L, 99L, 40014L, "分析完成 @蔡何", List.of(), List.of(10000L)))
                .thenReturn(new CommentVO());

        service.call(dispatchPrincipal, "autowonder.add_workitem_comment",
                Map.of("id", 99L, "contentMd", "分析完成 @蔡何", "targetHumanIds", List.of(10000L)));

        verify(runComments).addAgentComment(100L, 99L, 40014L, "分析完成 @蔡何", List.of(), List.of(10000L));
        verifyNoInteractions(workitemService, guidanceService);
    }

    @Test
    void workitemDispatchTokenDoesNotImposeUniversalWorkitemScopeOnOtherTools() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        WorkitemVO workitem = new WorkitemVO();
        workitem.setId(123L);
        when(workitemService.get(123L)).thenReturn(workitem);

        Object result = call(
                dispatchPrincipal, "autowonder.get_workitem", Map.of("id", 123L));

        assertSame(workitem, result);
        verify(workitemService).get(123L);
        verify(dispatchDao).findById(321L);
        verifyNoInteractions(capabilityGuard);
    }

    @Test
    void batchMetadataRetainsAuthoritativeBindingAndReportsMissingIdsWithoutBodies() {
        WorkitemVO item = new WorkitemVO();
        item.setId(123L);
        item.setWorkType("TASK");
        item.setTitle("original title");
        item.setContentMd("large body".repeat(10000));
        item.setVersion(8);
        item.setStatusNodeId(22L);
        item.setStatusCategory("PENDING_DECISION");
        item.setPendingDecision(true);
        item.setAssigneeRef(72L);
        var external = new com.aliyun.autowonder.workitem.dto.ExternalCollaborationVO();
        external.setProvider("AONE");
        external.setExternalProjectId("project-1");
        external.setExternalWorkitemId("business-1");
        external.setExternalUrl("large-source-only-url");
        item.setExternalCollaboration(external);
        when(workitemService.get(123L)).thenAnswer(invocation -> {
            assertEquals(WORKSPACE_ID, AutoWonderContext.get().getCurrentWorkspaceId());
            return item;
        });
        when(workitemService.get(124L)).thenThrow(new BizException(ErrorCode.WORKITEM_NOT_FOUND));

        Map<?, ?> result = (Map<?, ?>) call(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.get_workitem_metadata", Map.of("ids", List.of(123L, 124L)));
        List<?> items = (List<?>) result.get("items");
        assertEquals(List.of(124L), result.get("missingIds"));
        assertEquals(1, items.size());
        Map<?, ?> metadata = (Map<?, ?>) items.get(0);
        assertEquals(8, metadata.get("version"));
        assertEquals(72L, metadata.get("assigneeRef"));
        assertEquals("PENDING_DECISION", metadata.get("statusCategory"));
        assertEquals(true, metadata.get("pendingDecision"));
        assertFalse(metadata.containsKey("contentMd"));
        Map<?, ?> binding = (Map<?, ?>) metadata.get("externalCollaboration");
        assertEquals("business-1", binding.get("externalWorkitemId"));
        assertEquals("project-1", binding.get("externalProjectId"));
        assertFalse(binding.containsKey("externalUrl"));
        assertEquals(100000, item.getContentMd().length());
        assertSame(external, item.getExternalCollaboration());
        assertFalse(properties(itemSchema(property(outputSchemaFor("autowonder.get_workitem_metadata"),
                "items"))).containsKey("contentMd"));
        assertTrue(properties(itemSchema(property(outputSchemaFor("autowonder.get_workitem_metadata"),
                "items"))).containsKey("externalCollaboration"));
    }

    @Test
    void batchWorkitemClarificationsReturnsMinimalLatestConversationMetadata() {
        var conversations = mock(WorkitemClarificationConversationService.class);
        ReflectionTestUtils.setField(service, "workitemClarificationConversationService", conversations);
        when(workitemService.get(501L)).thenReturn(new WorkitemVO());
        when(workitemService.get(502L)).thenReturn(new WorkitemVO());
        when(workitemService.get(503L)).thenThrow(new BizException(ErrorCode.WORKITEM_NOT_FOUND));
        var conversation = ClarificationConversationVO.builder()
                .id(77L).agentId(5L).agentName("Bot").status("ACTIVE")
                .lastTurnAt(new java.util.Date(1_700_000_000_000L))
                .gmtCreate(new java.util.Date(1_699_000_000_000L))
                .turns(List.of()).build();
        when(conversations.getLatestConversation(WORKSPACE_ID, 501L)).thenReturn(conversation);
        when(conversations.getLatestConversation(WORKSPACE_ID, 502L)).thenReturn(null);

        Map<?, ?> result = (Map<?, ?>) call(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.get_workitem_clarifications", Map.of("ids", List.of(501L, 502L, 503L)));

        List<?> items = (List<?>) result.get("items");
        assertEquals(List.of(503L), result.get("missingIds"));
        assertEquals(2, items.size());
        Map<?, ?> existing = (Map<?, ?>) items.get(0);
        assertEquals(501L, existing.get("workitemId"));
        assertEquals(true, existing.get("hasConversation"));
        assertEquals(77L, existing.get("conversationId"));
        assertEquals(5L, existing.get("agentId"));
        assertEquals("ACTIVE", existing.get("status"));
        assertFalse(existing.containsKey("turns"));
        assertFalse(existing.containsKey("cliSessionRef"));
        assertFalse(existing.containsKey("channelConversationId"));
        Map<?, ?> none = (Map<?, ?>) items.get(1);
        assertEquals(502L, none.get("workitemId"));
        assertEquals(false, none.get("hasConversation"));
        assertNull(none.get("conversationId"));

        for (Object ids : List.of(List.of(), List.of(1L, 1L), List.of(0L), List.of(1.5),
                java.util.stream.LongStream.rangeClosed(1, 51).boxed().toList())) {
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                    () -> call(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY),
                            "autowonder.get_workitem_clarifications", Map.of("ids", ids))).getCode());
        }
    }

    @Test
    void scheduledDispatchCanReadBatchClarificationSessionsInOwnWorkspace() {
        var conversations = mock(WorkitemClarificationConversationService.class);
        ReflectionTestUtils.setField(service, "workitemClarificationConversationService", conversations);
        var caller = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        when(workitemService.get(123L)).thenReturn(new WorkitemVO());
        when(conversations.getLatestConversation(WORKSPACE_ID, 123L)).thenReturn(null);

        Map<?, ?> result = (Map<?, ?>) call(caller, "autowonder.get_workitem_clarifications",
                Map.of("ids", List.of(123L)));

        assertEquals(1, ((List<?>) result.get("items")).size());
        verify(capabilityGuard).requireAvailable("mcp");
        verify(conversations).getLatestConversation(WORKSPACE_ID, 123L);
    }

    @Test
    void batchMetadataRejectsInvalidOrUnboundedSelectionsBeforeReadingAnyItem() {
        for (Object ids : List.of(List.of(), List.of(1L, 1L), List.of(0L), List.of(-1L),
                List.of(1.5), List.of("1"), "1", java.util.stream.LongStream.rangeClosed(1, 51).boxed().toList())) {
            BizException failure = assertThrows(BizException.class, () -> call(
                    scopedPrincipal(WorkspaceAccessLevel.READ_ONLY), "autowonder.get_workitem_metadata", Map.of("ids", ids)));
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), failure.getCode());
        }
        verifyNoInteractions(workitemService);
    }

    @Test
    void batchMetadataDoesNotHideReadFailuresOrBypassWorkspaceAuthorization() {
        when(workitemService.get(123L)).thenThrow(new BizException(ErrorCode.NO_PERMISSION));
        BizException denied = assertThrows(BizException.class, () -> call(
                scopedPrincipal(WorkspaceAccessLevel.READ_ONLY), "autowonder.get_workitem_metadata",
                Map.of("ids", List.of(123L))));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), denied.getCode());
        clearInvocations(workitemService);
        assertThrows(BizException.class, () -> service.call(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.get_workitem_metadata", Map.of("workspaceId", 200L, "ids", List.of(123L))));
        verifyNoInteractions(workitemService);
    }

    @Test
    void scheduledDispatchCanReadBatchMetadataInItsOwnWorkspace() {
        var caller = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        WorkitemVO item = new WorkitemVO();
        item.setId(123L);
        when(workitemService.get(123L)).thenReturn(item);
        Map<?, ?> result = (Map<?, ?>) call(caller, "autowonder.get_workitem_metadata",
                Map.of("ids", List.of(123L)));
        assertEquals(1, ((List<?>) result.get("items")).size());
        verify(capabilityGuard).requireAvailable("mcp");
        verify(workitemService).get(123L);
    }

    @Test
    void scheduledTaskToolsAreRegisteredWithRequiredArgumentsAndEnums() {
        Map<String, Object> create = toolByName("autowonder.create_scheduled_task").getInputSchema();
        assertEquals(List.of("workspaceId", "name", "instructionMd", "squadId", "initialAgentId",
                "scheduleType", "timezone"), create.get("required"));
        assertEquals(List.of("CRON", "ONCE"),
                ((Map<?, ?>) properties(create).get("scheduleType")).get("enum"));

        Map<String, Object> update = toolByName("autowonder.update_scheduled_task").getInputSchema();
        assertEquals(List.of("workspaceId", "id", "version"), update.get("required"));

        Map<String, Object> transition = toolByName("autowonder.transition_scheduled_task").getInputSchema();
        assertEquals(List.of("workspaceId", "id", "action", "version"), transition.get("required"));
        assertEquals(List.of("enable", "pause", "archive", "run-now", "pause-run", "resume-run", "cancel-run"),
                ((Map<?, ?>) properties(transition).get("action")).get("enum"));

        assertEquals(List.of("ACTIVE", "PAUSED", "EXHAUSTED", "ARCHIVED"),
                ((Map<?, ?>) properties(toolByName("autowonder.list_scheduled_tasks").getInputSchema())
                        .get("status")).get("enum"));
        assertEquals(List.of("workspaceId", "runId"),
                toolByName("autowonder.get_scheduled_task_run").getInputSchema().get("required"));
        assertEquals(List.of("workspaceId", "runId", "contentMd"),
                toolByName("autowonder.add_scheduled_task_run_comment").getInputSchema().get("required"));
        assertEquals(List.of("workspaceId", "id"),
                toolByName("autowonder.list_scheduled_task_runs").getInputSchema().get("required"));
        assertEquals(List.of("workspaceId", "id", "version"),
                toolByName("autowonder.delete_scheduled_task").getInputSchema().get("required"));

        assertNotNull(toolByName("autowonder.get_scheduled_task").getOutputSchema());
        assertTrue(outputProperties(toolByName("autowonder.list_scheduled_tasks")).containsKey("list"));
        assertTrue(outputProperties(toolByName("autowonder.list_scheduled_tasks")).containsKey("total"));
        assertNotNull(toolByName("autowonder.transition_scheduled_task").getOutputSchema().get("anyOf"));
    }

    @Test
    void scheduledTaskSchemasAlignWithValidatorEnumsAndExposeTimeoutFields() {
        // MCP schema 必须使用校验器认的枚举值，否则按 schema 传参必被拒。
        Map<String, Object> create = properties(toolByName("autowonder.create_scheduled_task").getInputSchema());
        assertEquals(List.of("ISOLATED", "CONTINUOUS"), ((Map<?, ?>) create.get("sessionMode")).get("enum"));
        assertEquals(List.of("SKIP", "QUEUE", "ALLOW"), ((Map<?, ?>) create.get("overlapPolicy")).get("enum"));
        assertEquals(List.of("FIRE_LATEST", "FIRE_ALL", "SKIP_ALL"),
                ((Map<?, ?>) create.get("misfirePolicy")).get("enum"));

        Map<String, Object> update = properties(toolByName("autowonder.update_scheduled_task").getInputSchema());
        assertEquals(List.of("ISOLATED", "CONTINUOUS"), ((Map<?, ?>) update.get("sessionMode")).get("enum"));
        assertEquals(List.of("SKIP", "QUEUE", "ALLOW"), ((Map<?, ?>) update.get("overlapPolicy")).get("enum"));
        assertEquals(List.of("FIRE_LATEST", "FIRE_ALL", "SKIP_ALL"),
                ((Map<?, ?>) update.get("misfirePolicy")).get("enum"));
        assertTrue(update.containsKey("startDeadlineSeconds"));
        assertTrue(update.containsKey("affinityTimeoutSeconds"));
    }

    @Test
    void listScheduledTaskRunsOutputSchemaOmitsTotalAndUsesRunShape() {
        McpToolVO tool = toolByName("autowonder.list_scheduled_task_runs");
        assertEquals(List.of("list"), tool.getOutputSchema().get("required"));
        Map<String, Object> properties = outputProperties(tool);
        assertEquals(Set.of("list", "offset", "size"), properties.keySet());
        assertEquals("integer",
                ((Map<?, ?>) properties.get("offset")).get("type"));
        assertEquals("array", ((Map<?, ?>) properties.get("list")).get("type"));
    }

    @Test
    void deleteScheduledTaskOutputSchemaReportsDeleted() {
        assertTrue(outputProperties(toolByName("autowonder.delete_scheduled_task")).containsKey("deleted"));
    }

    @Test
    void scheduledTaskToolDescriptionsGuideDocumentUploadThroughCli() {
        String getDescription = toolByName("autowonder.get_scheduled_task").getDescription();
        assertTrue(getDescription.contains("autowonder.workitem_cli_upload_token"));
        assertTrue(getDescription.contains("scheduled-task upload"));
        assertTrue(getDescription.contains("--scheduled-task-id"));
        assertTrue(getDescription.contains("AUTOWONDER_UPLOAD_TOKEN"));

        String createDescription = toolByName("autowonder.create_scheduled_task").getDescription();
        assertTrue(createDescription.contains("scheduled-task upload")
                || createDescription.contains("get_scheduled_task"));
    }

    @Test
    void dispatchCredentialCannotCallScheduledTaskManagementTools() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        for (String tool : List.of("autowonder.create_scheduled_task", "autowonder.list_scheduled_tasks",
                "autowonder.update_scheduled_task", "autowonder.transition_scheduled_task",
                "autowonder.delete_scheduled_task")) {
            BizException exception = assertThrows(BizException.class,
                    () -> call(dispatchPrincipal, tool, Map.of()));
            assertEquals("10403", exception.getCode(), tool);
        }
    }

    @Test
    void scheduledTaskToolsFailClosedWhenCapabilityUnavailable() {
        doThrow(new BizException(ErrorCode.SCHEDULED_TASK_SCHEMA_NOT_READY))
                .when(capabilityGuard).requireAvailable("mcp");

        BizException exception = assertThrows(BizException.class,
                () -> call(principal, "autowonder.list_scheduled_tasks", Map.of()));
        assertEquals("30006", exception.getCode());
    }

    @Test
    void scheduledTaskToolsFailClosedWhenDependencyMissing() {
        BizException exception = assertThrows(BizException.class,
                () -> call(principal, "autowonder.list_scheduled_tasks", Map.of()));
        assertEquals("30006", exception.getCode());
    }

    @Test
    void listScheduledTasksDelegatesAndReturnsPagedEnvelope() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ScheduledTaskVO task = new ScheduledTaskVO();
        task.setId(11L);
        task.setName("nightly");
        task.setStatus("ACTIVE");
        task.setVersion(3);
        when(taskService.list(WORKSPACE_ID, "ACTIVE", null, null, null, 20, 0))
                .thenReturn(new PageResult<>(List.of(task), 1L, 1, 20));

        Map<?, ?> result = (Map<?, ?>) call(principal, "autowonder.list_scheduled_tasks",
                Map.of("status", "active"));

        assertEquals(1L, ((Number) result.get("total")).longValue());
        assertEquals(0, ((Number) result.get("offset")).intValue());
        assertEquals(20, ((Number) result.get("size")).intValue());
        assertEquals(11L, ((Number) ((Map<?, ?>) ((List<?>) result.get("list")).get(0)).get("id")).longValue());

        BizException badStatus = assertThrows(BizException.class,
                () -> call(principal, "autowonder.list_scheduled_tasks", Map.of("status", "RUNNING")));
        assertEquals("27003", badStatus.getCode());
        BizException badSize = assertThrows(BizException.class,
                () -> call(principal, "autowonder.list_scheduled_tasks", Map.of("size", 101)));
        assertEquals("27003", badSize.getCode());
    }

    @Test
    void createScheduledTaskDelegatesWithParsedArgumentsAndFirePreviews() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ScheduledTaskVO created = new ScheduledTaskVO();
        created.setId(77L);
        created.setScheduleType("CRON");
        created.setCronExpression("0 0 2 * * *");
        created.setTimezone("Asia/Shanghai");
        when(taskService.create(any(CreateScheduledTaskRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(created);
        when(taskService.preview("0 0 2 * * *", "Asia/Shanghai", 5))
                .thenReturn(List.of(Instant.parse("2026-08-26T18:00:00Z")));

        Map<?, ?> result = (Map<?, ?>) call(principal, "autowonder.create_scheduled_task", Map.of(
                "name", "nightly", "instructionMd", "run it", "squadId", 42L, "initialAgentId", 9L,
                "scheduleType", "CRON", "cronExpression", "0 0 2 * * *", "timezone", "Asia/Shanghai"));

        ArgumentCaptor<CreateScheduledTaskRequest> captor =
                ArgumentCaptor.forClass(CreateScheduledTaskRequest.class);
        verify(taskService).create(captor.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals("nightly", captor.getValue().getName());
        assertEquals(42L, captor.getValue().getSquadId());
        assertEquals("0 0 2 * * *", captor.getValue().getCronExpression());
        assertEquals(List.of("2026-08-26T18:00:00Z"), result.get("nextFirePreviews"));

        BizException badRunAt = assertThrows(BizException.class,
                () -> call(principal, "autowonder.create_scheduled_task", Map.of(
                        "name", "once", "instructionMd", "run", "squadId", 42L, "initialAgentId", 9L,
                        "scheduleType", "ONCE", "timezone", "Asia/Shanghai", "runAt", "not-a-time")));
        assertEquals("27003", badRunAt.getCode());
    }

    @Test
    void updateScheduledTaskRequiresOwnerOrAdminAndValidVersion() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ScheduledTaskVO existing = new ScheduledTaskVO();
        existing.setId(11L);
        existing.setCreatorId(8L);
        existing.setVersion(3);
        when(taskService.get(11L, WORKSPACE_ID)).thenReturn(existing);

        BizException notOwner = assertThrows(BizException.class,
                () -> call(principal, "autowonder.update_scheduled_task",
                        Map.of("id", 11L, "version", 3L, "name", "renamed")));
        assertEquals("10403", notOwner.getCode());

        BizException missingVersion = assertThrows(BizException.class,
                () -> call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.update_scheduled_task",
                        Map.of("id", 11L, "name", "renamed")));
        assertEquals("27003", missingVersion.getCode());

        ScheduledTaskVO updated = new ScheduledTaskVO();
        updated.setId(11L);
        updated.setName("renamed");
        updated.setVersion(4);
        when(taskService.update(eq(11L), any(), eq(WORKSPACE_ID), eq(USER_ID))).thenReturn(updated);

        Map<?, ?> result = (Map<?, ?>) call(principal(WorkspaceAccessLevel.ADMIN),
                "autowonder.update_scheduled_task", Map.of("id", 11L, "version", 3L, "name", "renamed"));
        assertEquals("renamed", result.get("name"));
        assertEquals(4L, ((Number) result.get("version")).longValue());
    }

    @Test
    void updateScheduledTaskBackfillsOmittedFieldsFromCurrentTask() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ScheduledTaskVO existing = scheduledTask("CRON");
        when(taskService.get(11L, WORKSPACE_ID)).thenReturn(existing);
        when(taskService.update(eq(11L), any(UpdateScheduledTaskRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(existing);

        Map<?, ?> result = (Map<?, ?>) call(principal, "autowonder.update_scheduled_task",
                Map.of("id", 11L, "version", 3L, "name", "renamed"));

        ArgumentCaptor<UpdateScheduledTaskRequest> captor =
                ArgumentCaptor.forClass(UpdateScheduledTaskRequest.class);
        verify(taskService).update(eq(11L), captor.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        UpdateScheduledTaskRequest request = captor.getValue();
        assertEquals(3, request.getVersion().intValue());
        assertEquals("renamed", request.getName());
        assertEquals("run it", request.getInstructionMd());
        assertEquals(42L, request.getSquadId());
        assertEquals(9L, request.getInitialAgentId());
        assertEquals("CRON", request.getScheduleType());
        assertEquals("0 0 2 * * *", request.getCronExpression());
        assertEquals("Asia/Shanghai", request.getTimezone());
        assertEquals("ISOLATED", request.getSessionMode());
        assertEquals("SKIP", request.getOverlapPolicy());
        assertEquals("FIRE_LATEST", request.getMisfirePolicy());
        assertEquals(21_600, request.getStartDeadlineSeconds().intValue());
        assertEquals(1_800, request.getAffinityTimeoutSeconds().intValue());
        assertNull(request.getRunAt());
        // 响应回传服务端结果，回填后的超时字段必须仍在。
        assertEquals(21_600, ((Number) result.get("startDeadlineSeconds")).intValue());
        assertEquals(1_800, ((Number) result.get("affinityTimeoutSeconds")).intValue());
    }

    @Test
    void updateScheduledTaskForwardsExplicitTimeoutAndModeFields() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ScheduledTaskVO existing = scheduledTask("CRON");
        when(taskService.get(11L, WORKSPACE_ID)).thenReturn(existing);
        when(taskService.update(eq(11L), any(UpdateScheduledTaskRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(existing);

        call(principal, "autowonder.update_scheduled_task", Map.of(
                "id", 11L, "version", 3L, "startDeadlineSeconds", 90, "affinityTimeoutSeconds", 45,
                "sessionMode", "CONTINUOUS", "overlapPolicy", "QUEUE", "misfirePolicy", "SKIP_ALL"));

        ArgumentCaptor<UpdateScheduledTaskRequest> captor =
                ArgumentCaptor.forClass(UpdateScheduledTaskRequest.class);
        verify(taskService).update(eq(11L), captor.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals(90, captor.getValue().getStartDeadlineSeconds().intValue());
        assertEquals(45, captor.getValue().getAffinityTimeoutSeconds().intValue());
        assertEquals("CONTINUOUS", captor.getValue().getSessionMode());
        assertEquals("QUEUE", captor.getValue().getOverlapPolicy());
        assertEquals("SKIP_ALL", captor.getValue().getMisfirePolicy());
    }

    @Test
    void updateScheduledTaskClearsCounterpartFieldOnlyOnScheduleTypeSwitch() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ScheduledTaskVO existing = scheduledTask("CRON");
        when(taskService.get(11L, WORKSPACE_ID)).thenReturn(existing);
        when(taskService.update(eq(11L), any(UpdateScheduledTaskRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(existing);

        call(principal, "autowonder.update_scheduled_task", Map.of(
                "id", 11L, "version", 3L, "scheduleType", "ONCE", "runAt", "2026-09-01T00:00:00Z"));

        ArgumentCaptor<UpdateScheduledTaskRequest> first =
                ArgumentCaptor.forClass(UpdateScheduledTaskRequest.class);
        verify(taskService).update(eq(11L), first.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals("ONCE", first.getValue().getScheduleType());
        assertEquals(Date.from(Instant.parse("2026-09-01T00:00:00Z")), first.getValue().getRunAt());
        assertNull(first.getValue().getCronExpression());

        existing.setScheduleType("ONCE");
        existing.setRunAt(Date.from(Instant.parse("2026-09-01T00:00:00Z")));
        existing.setCronExpression(null);
        call(principal, "autowonder.update_scheduled_task", Map.of(
                "id", 11L, "version", 3L, "scheduleType", "CRON", "cronExpression", "0 0 3 * * *"));

        ArgumentCaptor<UpdateScheduledTaskRequest> second =
                ArgumentCaptor.forClass(UpdateScheduledTaskRequest.class);
        verify(taskService, times(2)).update(eq(11L), second.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals("CRON", second.getValue().getScheduleType());
        assertEquals("0 0 3 * * *", second.getValue().getCronExpression());
        assertNull(second.getValue().getRunAt());
    }

    @Test
    void listScheduledTaskRunsReturnsPagedEnvelopeWithoutTotal() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ScheduledTaskRunDao runDao = mock(ScheduledTaskRunDao.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ReflectionTestUtils.setField(service, "scheduledTaskRunDao", runDao);
        ScheduledTaskVO task = new ScheduledTaskVO();
        task.setId(11L);
        task.setCreatorId(USER_ID);
        task.setVersion(1);
        when(taskService.get(11L, WORKSPACE_ID)).thenReturn(task);
        ScheduledTaskRunDO run = new ScheduledTaskRunDO();
        run.setId(99L);
        run.setWorkspaceId(WORKSPACE_ID);
        run.setScheduledTaskId(11L);
        run.setStatus("SUCCEEDED");
        run.setVersion(2);
        when(runDao.listByTask(WORKSPACE_ID, 11L, 2, 4)).thenReturn(List.of(run));

        Map<?, ?> result = (Map<?, ?>) call(principal, "autowonder.list_scheduled_task_runs",
                Map.of("id", 11L, "size", 2, "offset", 4));

        assertEquals(2, ((Number) result.get("size")).intValue());
        assertEquals(4, ((Number) result.get("offset")).intValue());
        assertFalse(result.containsKey("total"));
        assertEquals(99L, ((Number) ((Map<?, ?>) ((List<?>) result.get("list")).get(0)).get("id")).longValue());

        for (Map<String, Object> invalid : List.<Map<String, Object>>of(Map.of("id", 11L, "size", 0),
                Map.of("id", 11L, "size", 101), Map.of("id", 11L, "offset", -1))) {
            BizException exception = assertThrows(BizException.class,
                    () -> call(principal, "autowonder.list_scheduled_task_runs", invalid));
            assertEquals("27003", exception.getCode());
        }
    }

    @Test
    void listScheduledTaskRunsRequiresExistingTaskAndOwnershipForDispatch() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ScheduledTaskRunDao runDao = mock(ScheduledTaskRunDao.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ReflectionTestUtils.setField(service, "scheduledTaskRunDao", runDao);
        when(taskService.get(12L, WORKSPACE_ID))
                .thenThrow(new BizException(ErrorCode.SCHEDULED_TASK_NOT_FOUND));
        BizException missingTask = assertThrows(BizException.class,
                () -> call(principal, "autowonder.list_scheduled_task_runs", Map.of("id", 12L)));
        assertEquals("30001", missingTask.getCode());

        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        ScheduledTaskRunDO run = new ScheduledTaskRunDO();
        run.setId(99L);
        run.setWorkspaceId(WORKSPACE_ID);
        run.setScheduledTaskId(11L);
        when(runDao.findById(WORKSPACE_ID, 99L)).thenReturn(run);
        ScheduledTaskVO task = new ScheduledTaskVO();
        task.setId(11L);
        task.setCreatorId(40014L);
        task.setVersion(1);
        when(taskService.get(11L, WORKSPACE_ID)).thenReturn(task);
        when(runDao.listByTask(WORKSPACE_ID, 11L, 20, 0)).thenReturn(List.of());

        Map<?, ?> ownTask = (Map<?, ?>) call(dispatchPrincipal, "autowonder.list_scheduled_task_runs",
                Map.of("id", 11L));
        assertEquals(0, ((List<?>) ownTask.get("list")).size());

        BizException foreignTask = assertThrows(BizException.class,
                () -> call(dispatchPrincipal, "autowonder.list_scheduled_task_runs", Map.of("id", 12L)));
        assertEquals("10403", foreignTask.getCode());
    }

    @Test
    void deleteScheduledTaskRequiresOwnerOrAdminAndDelegates() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ScheduledTaskVO existing = new ScheduledTaskVO();
        existing.setId(11L);
        existing.setCreatorId(8L);
        existing.setVersion(3);
        when(taskService.get(11L, WORKSPACE_ID)).thenReturn(existing);

        BizException notOwner = assertThrows(BizException.class,
                () -> call(principal, "autowonder.delete_scheduled_task", Map.of("id", 11L, "version", 3L)));
        assertEquals("10403", notOwner.getCode());
        verify(taskService, never()).delete(anyLong(), any(), anyLong(), anyLong());

        BizException missingVersion = assertThrows(BizException.class,
                () -> call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.delete_scheduled_task",
                        Map.of("id", 11L)));
        assertEquals("27003", missingVersion.getCode());

        assertEquals(Map.of("deleted", true), call(principal(WorkspaceAccessLevel.ADMIN),
                "autowonder.delete_scheduled_task", Map.of("id", 11L, "version", 3L)));
        verify(taskService).delete(11L, 3, WORKSPACE_ID, USER_ID);
    }

    @Test
    void scheduledTaskDocumentSourceTypeRoutesToOwnerOverload() {
        ArtifactOwnerRef owner = new ArtifactOwnerRef(ExecutionSourceType.SCHEDULED_TASK, 11L);
        ArtifactVO artifact = new ArtifactVO();
        artifact.setId(77L);
        when(requirementDocumentService.uploadMcp(eq(owner), eq("plan.md"), any(byte[].class),
                eq(WORKSPACE_ID), eq(USER_ID), isNull())).thenReturn(artifact);
        when(requirementDocumentService.list(eq(owner), eq(WORKSPACE_ID))).thenReturn(List.of(artifact));

        assertSame(artifact, call(principal, "autowonder.upload_workitem_document", Map.of(
                "id", 11L, "sourceType", "SCHEDULED_TASK", "filename", "plan.md", "contentMd", "# Plan")));
        assertEquals(List.of(artifact), call(principal, "autowonder.list_workitem_documents",
                Map.of("id", 11L, "sourceType", "scheduled_task")));
        assertEquals(Map.of("deleted", true), call(principal, "autowonder.delete_workitem_document",
                Map.of("id", 11L, "artifactId", 77L, "sourceType", " SCHEDULED_TASK ")));

        verify(requirementDocumentService).list(eq(owner), eq(WORKSPACE_ID));
        verify(requirementDocumentService).delete(eq(owner), eq(77L), eq(WORKSPACE_ID), eq(USER_ID));
        verify(requirementDocumentService, never()).list(anyLong(), anyLong());
        verify(requirementDocumentService, never()).delete(anyLong(), anyLong(), anyLong(), anyLong());

        // 显式 WORKITEM 与缺省一样走旧工单重载，行为零回归。
        when(requirementDocumentService.list(11L, WORKSPACE_ID)).thenReturn(List.of());
        assertEquals(List.of(), call(principal, "autowonder.list_workitem_documents",
                Map.of("id", 11L, "sourceType", "WORKITEM")));
        verify(requirementDocumentService).list(11L, WORKSPACE_ID);
    }

    @Test
    void scheduledTaskDocumentSourceTypeRejectsUnknownValueAndRequiresCapability() {
        BizException unknown = assertThrows(BizException.class,
                () -> call(principal, "autowonder.list_workitem_documents",
                        Map.of("id", 11L, "sourceType", "WORKFLOW")));
        assertEquals("27003", unknown.getCode());

        doThrow(new BizException(ErrorCode.SCHEDULED_TASK_SCHEMA_NOT_READY))
                .when(capabilityGuard).requireAvailable("mcp");
        for (String tool : List.of("autowonder.upload_workitem_document",
                "autowonder.list_workitem_documents", "autowonder.delete_workitem_document")) {
            BizException gated = assertThrows(BizException.class,
                    () -> call(principal, tool, Map.of("id", 11L, "sourceType", "SCHEDULED_TASK",
                            "filename", "plan.md", "artifactId", 77L)));
            assertEquals("30006", gated.getCode(), tool);
        }
    }

    @Test
    void dispatchCredentialCannotMutateScheduledTaskDocumentsAndListsOnlyItsOwnTask() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        ScheduledTaskRunDao runDao = mock(ScheduledTaskRunDao.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunDao", runDao);
        ScheduledTaskRunDO run = new ScheduledTaskRunDO();
        run.setId(99L);
        run.setWorkspaceId(WORKSPACE_ID);
        run.setScheduledTaskId(11L);
        when(runDao.findById(WORKSPACE_ID, 99L)).thenReturn(run);

        BizException uploadDenied = assertThrows(BizException.class,
                () -> call(dispatchPrincipal, "autowonder.upload_workitem_document", Map.of(
                        "id", 11L, "sourceType", "SCHEDULED_TASK", "filename", "plan.md",
                        "contentMd", "# Plan")));
        assertEquals("10403", uploadDenied.getCode());
        BizException deleteDenied = assertThrows(BizException.class,
                () -> call(dispatchPrincipal, "autowonder.delete_workitem_document", Map.of(
                        "id", 11L, "artifactId", 77L, "sourceType", "SCHEDULED_TASK")));
        assertEquals("10403", deleteDenied.getCode());
        verify(requirementDocumentService, never()).uploadMcp(any(ArtifactOwnerRef.class), anyString(),
                any(byte[].class), anyLong(), anyLong(), any());
        verify(requirementDocumentService, never()).delete(any(ArtifactOwnerRef.class), anyLong(),
                anyLong(), anyLong());

        when(requirementDocumentService.list(
                eq(new ArtifactOwnerRef(ExecutionSourceType.SCHEDULED_TASK, 11L)), eq(WORKSPACE_ID)))
                .thenReturn(List.of());
        assertEquals(List.of(), call(dispatchPrincipal, "autowonder.list_workitem_documents",
                Map.of("id", 11L, "sourceType", "SCHEDULED_TASK")));

        BizException foreignTask = assertThrows(BizException.class,
                () -> call(dispatchPrincipal, "autowonder.list_workitem_documents",
                        Map.of("id", 12L, "sourceType", "SCHEDULED_TASK")));
        assertEquals("10403", foreignTask.getCode());
    }

    private ScheduledTaskVO scheduledTask(String scheduleType) {
        ScheduledTaskVO task = new ScheduledTaskVO();
        task.setId(11L);
        task.setCreatorId(USER_ID);
        task.setVersion(3);
        task.setName("nightly");
        task.setInstructionMd("run it");
        task.setSquadId(42L);
        task.setInitialAgentId(9L);
        task.setScheduleType(scheduleType);
        task.setCronExpression("CRON".equals(scheduleType) ? "0 0 2 * * *" : null);
        task.setTimezone("Asia/Shanghai");
        task.setSessionMode("ISOLATED");
        task.setOverlapPolicy("SKIP");
        task.setMisfirePolicy("FIRE_LATEST");
        task.setStartDeadlineSeconds(21_600);
        task.setAffinityTimeoutSeconds(1_800);
        return task;
    }

    @Test
    void transitionScheduledTaskTaskLevelActionsAndRunNowDelegate() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ScheduledTaskTriggerService triggerService = mock(ScheduledTaskTriggerService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ReflectionTestUtils.setField(service, "scheduledTaskTriggerService", triggerService);
        ScheduledTaskVO existing = new ScheduledTaskVO();
        existing.setId(11L);
        existing.setCreatorId(USER_ID);
        existing.setStatus("PAUSED");
        existing.setVersion(3);
        when(taskService.get(11L, WORKSPACE_ID)).thenReturn(existing);

        ScheduledTaskVO enabled = new ScheduledTaskVO();
        enabled.setId(11L);
        enabled.setStatus("ACTIVE");
        enabled.setVersion(4);
        when(taskService.enable(11L, 3, WORKSPACE_ID, USER_ID)).thenReturn(enabled);
        Map<?, ?> result = (Map<?, ?>) call(principal, "autowonder.transition_scheduled_task",
                Map.of("id", 11L, "action", "enable", "version", 3L));
        assertEquals("ACTIVE", result.get("status"));

        BizException badAction = assertThrows(BizException.class,
                () -> call(principal, "autowonder.transition_scheduled_task",
                        Map.of("id", 11L, "action", "delete", "version", 3L)));
        assertEquals("27003", badAction.getCode());

        BizException missingRequestId = assertThrows(BizException.class,
                () -> call(principal, "autowonder.transition_scheduled_task",
                        Map.of("id", 11L, "action", "run-now", "version", 3L)));
        assertEquals("27003", missingRequestId.getCode());

        existing.setVersion(4);
        BizException staleVersion = assertThrows(BizException.class,
                () -> call(principal, "autowonder.transition_scheduled_task",
                        Map.of("id", 11L, "action", "run-now", "version", 3L, "requestId", "req-1")));
        assertEquals("30002", staleVersion.getCode());

        ScheduledTaskRunDO fired = new ScheduledTaskRunDO();
        fired.setId(99L);
        fired.setWorkspaceId(WORKSPACE_ID);
        fired.setScheduledTaskId(11L);
        fired.setStatus("QUEUED");
        fired.setVersion(0);
        when(triggerService.fireManual(WORKSPACE_ID, 11L, "req-1")).thenReturn(fired);
        Map<?, ?> runResult = (Map<?, ?>) call(principal, "autowonder.transition_scheduled_task",
                Map.of("id", 11L, "action", "run-now", "version", 4L, "requestId", "req-1"));
        assertEquals(99L, ((Number) runResult.get("id")).longValue());
        assertEquals("QUEUED", runResult.get("status"));
    }

    @Test
    void transitionScheduledTaskRunActionsReplicateRestControllerSemantics() {
        ScheduledTaskRunDao runDao = mock(ScheduledTaskRunDao.class);
        ScheduledTaskRunService runService = mock(ScheduledTaskRunService.class);
        ScheduledTaskRunDispatchControlService control = mock(ScheduledTaskRunDispatchControlService.class);
        ScheduledTaskRunOrchestrator orchestrator = mock(ScheduledTaskRunOrchestrator.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunDao", runDao);
        ReflectionTestUtils.setField(service, "scheduledTaskRunService", runService);
        ReflectionTestUtils.setField(service, "scheduledTaskRunDispatchControlService", control);
        ReflectionTestUtils.setField(service, "scheduledTaskRunOrchestrator", orchestrator);
        ScheduledTaskRunDO run = new ScheduledTaskRunDO();
        run.setId(99L);
        run.setWorkspaceId(WORKSPACE_ID);
        run.setScheduledTaskId(11L);
        run.setOwnerId(USER_ID);
        run.setStatus("RUNNING");
        run.setVersion(5);
        when(runDao.findById(WORKSPACE_ID, 99L)).thenReturn(run);

        ScheduledTaskRunDO paused = new ScheduledTaskRunDO();
        paused.setId(99L);
        paused.setWorkspaceId(WORKSPACE_ID);
        paused.setStatus("PAUSED");
        paused.setVersion(6);
        when(runService.transition(WORKSPACE_ID, 99L, 5, "PAUSED", USER_ID)).thenReturn(paused);
        Map<?, ?> pauseResult = (Map<?, ?>) call(principal, "autowonder.transition_scheduled_task",
                Map.of("id", 11L, "action", "pause-run", "version", 5L, "runId", 99L));
        assertEquals("PAUSED", pauseResult.get("status"));
        verify(control).pauseActive(WORKSPACE_ID, 99L, USER_ID, false);

        when(runService.transition(WORKSPACE_ID, 99L, 6, "QUEUED", USER_ID)).thenReturn(run);
        when(orchestrator.resumePaused(WORKSPACE_ID, 99L, USER_ID)).thenReturn(true);
        ScheduledTaskRunDO resumed = new ScheduledTaskRunDO();
        resumed.setId(99L);
        resumed.setWorkspaceId(WORKSPACE_ID);
        resumed.setStatus("RUNNING");
        resumed.setVersion(7);
        when(runDao.findById(WORKSPACE_ID, 99L)).thenReturn(run, resumed);
        Map<?, ?> resumeResult = (Map<?, ?>) call(principal, "autowonder.transition_scheduled_task",
                Map.of("id", 11L, "action", "resume-run", "version", 6L, "runId", 99L));
        assertEquals("RUNNING", resumeResult.get("status"));

        ScheduledTaskRunDO ownedBySomeoneElse = new ScheduledTaskRunDO();
        ownedBySomeoneElse.setId(100L);
        ownedBySomeoneElse.setWorkspaceId(WORKSPACE_ID);
        ownedBySomeoneElse.setOwnerId(8L);
        ownedBySomeoneElse.setVersion(1);
        when(runDao.findById(WORKSPACE_ID, 100L)).thenReturn(ownedBySomeoneElse);
        BizException notOwner = assertThrows(BizException.class,
                () -> call(principal, "autowonder.transition_scheduled_task",
                        Map.of("id", 11L, "action", "cancel-run", "version", 1L, "runId", 100L)));
        assertEquals("10403", notOwner.getCode());

        when(runDao.findById(WORKSPACE_ID, 99L)).thenReturn(run);
        when(runService.markCancelIntent(run, USER_ID)).thenReturn(true);
        ScheduledTaskRunDO canceled = new ScheduledTaskRunDO();
        canceled.setId(99L);
        canceled.setWorkspaceId(WORKSPACE_ID);
        canceled.setStatus("CANCELED");
        canceled.setVersion(8);
        when(runDao.findById(WORKSPACE_ID, 99L)).thenReturn(run, canceled);
        Map<?, ?> cancelResult = (Map<?, ?>) call(principal, "autowonder.transition_scheduled_task",
                Map.of("id", 11L, "action", "cancel-run", "version", 5L, "runId", 99L));
        assertEquals("CANCELED", cancelResult.get("status"));
        verify(control).pauseActive(WORKSPACE_ID, 99L, USER_ID, true);
    }

    @Test
    void dispatchTokenScheduledTaskReadsAreLimitedToItsOwnRun() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        ScheduledTaskRunDao runDao = mock(ScheduledTaskRunDao.class);
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunDao", runDao);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ScheduledTaskRunDO run = new ScheduledTaskRunDO();
        run.setId(99L);
        run.setWorkspaceId(WORKSPACE_ID);
        run.setScheduledTaskId(11L);
        run.setOwnerId(40014L);
        run.setStatus("RUNNING");
        run.setVersion(2);
        when(runDao.findById(WORKSPACE_ID, 99L)).thenReturn(run);

        ScheduledTaskVO task = new ScheduledTaskVO();
        task.setId(11L);
        task.setCreatorId(40014L);
        task.setVersion(1);
        when(taskService.get(11L, WORKSPACE_ID)).thenReturn(task);
        Map<?, ?> taskResult = (Map<?, ?>) call(dispatchPrincipal,
                "autowonder.get_scheduled_task", Map.of("id", 11L, "includeRuns", false));
        assertEquals(11L, ((Number) taskResult.get("id")).longValue());

        BizException otherTask = assertThrows(BizException.class,
                () -> call(dispatchPrincipal, "autowonder.get_scheduled_task", Map.of("id", 12L)));
        assertEquals("10403", otherTask.getCode());

        Map<?, ?> runResult = (Map<?, ?>) call(dispatchPrincipal, "autowonder.get_scheduled_task_run",
                Map.of("runId", 99L, "includeEvents", false, "includeArtifacts", false,
                        "includeComments", false));
        assertEquals(99L, ((Number) runResult.get("id")).longValue());

        BizException otherRun = assertThrows(BizException.class,
                () -> call(dispatchPrincipal, "autowonder.get_scheduled_task_run", Map.of("runId", 100L)));
        assertEquals("10403", otherRun.getCode());
    }

    @Test
    void scheduledTaskRunCommentRoutesDispatchAndHumanPathsDifferently() {
        ScheduledTaskRunCommentService runComments = mock(ScheduledTaskRunCommentService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);
        CommentVO comment = new CommentVO();
        comment.setId(56L);
        when(runComments.addHumanComment(WORKSPACE_ID, 99L, USER_ID, "check logs")).thenReturn(comment);
        assertSame(comment, call(principal, "autowonder.add_scheduled_task_run_comment",
                Map.of("runId", 99L, "contentMd", "check logs")));

        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        CommentVO agentComment = new CommentVO();
        agentComment.setId(57L);
        when(runComments.addAgentComment(WORKSPACE_ID, 99L, 40014L, "need guidance", List.of(), List.of()))
                .thenReturn(agentComment);
        assertSame(agentComment, call(dispatchPrincipal, "autowonder.add_scheduled_task_run_comment",
                Map.of("runId", 99L, "contentMd", "need guidance")));

        BizException otherRun = assertThrows(BizException.class,
                () -> call(dispatchPrincipal, "autowonder.add_scheduled_task_run_comment",
                        Map.of("runId", 100L, "contentMd", "not mine")));
        assertEquals("10403", otherRun.getCode());
    }

    @Test
    void getScheduledTaskAggregatesRunsHealthAndDocuments() {
        ScheduledTaskService taskService = mock(ScheduledTaskService.class);
        ScheduledTaskRunDao runDao = mock(ScheduledTaskRunDao.class);
        ArtifactService artifactService = mock(ArtifactService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskService", taskService);
        ReflectionTestUtils.setField(service, "scheduledTaskRunDao", runDao);
        ReflectionTestUtils.setField(service, "artifactService", artifactService);
        ScheduledTaskVO task = new ScheduledTaskVO();
        task.setId(11L);
        task.setCreatorId(USER_ID);
        task.setVersion(1);
        when(taskService.get(11L, WORKSPACE_ID)).thenReturn(task);
        ScheduledTaskRunDO run = new ScheduledTaskRunDO();
        run.setId(99L);
        run.setWorkspaceId(WORKSPACE_ID);
        run.setScheduledTaskId(11L);
        run.setStatus("SUCCEEDED");
        run.setVersion(3);
        when(runDao.listByTask(WORKSPACE_ID, 11L, 10, 0)).thenReturn(List.of(run));
        when(runDao.countCompletedByTaskSince(eq(WORKSPACE_ID), eq(11L), any(Date.class))).thenReturn(4L);
        when(runDao.countSucceededByTaskSince(eq(WORKSPACE_ID), eq(11L), any(Date.class))).thenReturn(3L);
        when(requirementDocumentService.list(any(com.aliyun.autowonder.artifact.ArtifactOwnerRef.class),
                eq(WORKSPACE_ID))).thenReturn(List.of());

        Map<?, ?> result = (Map<?, ?>) call(principal, "autowonder.get_scheduled_task",
                Map.of("id", 11L, "includeDocuments", true));

        assertEquals(1, ((List<?>) result.get("recentRuns")).size());
        assertEquals(4L, ((Number) ((Map<?, ?>) result.get("health")).get("completed30d")).longValue());
        assertEquals(3L, ((Number) ((Map<?, ?>) result.get("health")).get("success30d")).longValue());
        assertNotNull(result.get("documents"));
        assertFalse(result.containsKey("nextFirePreviews"));
        verify(artifactService, never()).listByOwner(any(), anyLong());
    }

    @Test
    void pauseDispatchDelegatesToPauseServiceAndReturnsStatusMap() {
        DispatchDO paused = new DispatchDO();
        paused.setId(555L);
        paused.setStatus("PAUSING");
        when(dispatchPauseService.requestPause(WORKSPACE_ID, 99L, 555L, USER_ID)).thenReturn(paused);

        Object result = call(principal, "autowonder.pause_dispatch",
                Map.of("workitemId", 99L, "dispatchId", 555L));

        assertEquals(Map.of("dispatchId", 555L, "status", "PAUSING"), result);
        verify(dispatchPauseService).requestPause(WORKSPACE_ID, 99L, 555L, USER_ID);
    }

    @Test
    void listCommentsRequiresReadPermission() {
        call(principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.list_workitem_comments", Map.of("id", 99L));

        verify(workitemService).listComments(99L);
    }

    @Test
    void commentReadSchemaMakesOwnerTypeExplicitAndOptional() {
        Map<String, Object> schema = schemaFor("autowonder.list_workitem_comments");
        assertEquals(List.of("workspaceId", "id"), schema.get("required"));
        assertEquals(List.of("WORKITEM", "SCHEDULED_TASK_RUN"),
                ((Map<?, ?>) properties(schema).get("sourceType")).get("enum"));
        assertTrue(toolFor("autowonder.list_workitem_comments").getDescription().contains("sourceType=WORKITEM"));
        assertTrue(properties(schema).keySet().containsAll(List.of("limit", "beforeId", "snapshotMaxId")));
    }

    @Test
    void commentPagesRetainFullBodiesAndExcludeNewerInsertions() {
        List<CommentVO> all = new ArrayList<>();
        for (long id = 1; id <= 87; id++) {
            CommentVO comment = new CommentVO();
            comment.setId(id);
            comment.setWorkitemId(99L);
            comment.setContentMd("完整评论".repeat(600));
            all.add(comment);
        }
        when(workitemService.listComments(99L)).thenReturn(all);
        Map<String, Object> args = new HashMap<>(Map.of("id", 99L, "sourceType", "WORKITEM", "limit", 3));
        List<Long> ids = new ArrayList<>();
        do {
            Map<?, ?> page = (Map<?, ?>) call(principal, "autowonder.list_workitem_comments", args);
            assertEquals(87L, page.get("snapshotMaxId"));
            List<CommentVO> items = (List<CommentVO>) page.get("items");
            assertTrue(items.size() <= 3);
            items.forEach(c -> {
                assertEquals("完整评论".repeat(600), c.getContentMd());
                ids.add(c.getId());
            });
            CommentVO newer = new CommentVO();
            newer.setId(100L + ids.size());
            all.add(newer);
            if (page.get("nextBeforeId") == null) break;
            args.put("beforeId", page.get("nextBeforeId"));
            args.put("snapshotMaxId", page.get("snapshotMaxId"));
        } while (true);
        assertEquals(java.util.stream.LongStream.iterate(87, n -> n - 1).limit(87).boxed().toList(), ids);
    }

    @Test
    void invalidCommentPageArgumentsAreRejectedAndEmptyPagesTerminate() {
        when(workitemService.listComments(99L)).thenReturn(List.of());
        for (Map<String, Object> pagination : List.<Map<String, Object>>of(
                Map.of("limit", 0), Map.of("limit", 11), Map.of("limit", 1.5),
                Map.of("beforeId", 3), Map.of("limit", 3, "beforeId", 2),
                Map.of("limit", 3, "beforeId", 4, "snapshotMaxId", 3),
                Map.of("limit", 3, "snapshotMaxId", -1))) {
            Map<String, Object> args = new HashMap<>(pagination);
            args.put("id", 99L);
            BizException failure = assertThrows(BizException.class,
                    () -> call(principal, "autowonder.list_workitem_comments", args));
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), failure.getCode());
        }
        Map<?, ?> empty = (Map<?, ?>) call(principal, "autowonder.list_workitem_comments", Map.of("id", 99L, "limit", 3));
        assertEquals(List.of(), empty.get("items"));
        assertNull(empty.get("snapshotMaxId"));
        assertNull(empty.get("nextBeforeId"));
    }

    @Test
    void pagedScheduledCommentsPreserveOwnerAndWorkspacePermissions() {
        var caller = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        var runComments = mock(ScheduledTaskRunCommentService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);
        when(runComments.list(WORKSPACE_ID, 99L)).thenReturn(List.of());
        when(workitemService.listComments(123L)).thenReturn(List.of());
        assertNotNull(call(caller, "autowonder.list_workitem_comments", Map.of("id", 99L, "limit", 3)));
        assertNotNull(call(caller, "autowonder.list_workitem_comments",
                Map.of("id", 123L, "sourceType", "WORKITEM", "limit", 3)));
        assertThrows(BizException.class, () -> call(caller, "autowonder.list_workitem_comments",
                Map.of("id", 123L, "sourceType", "SCHEDULED_TASK_RUN", "limit", 3)));
        assertThrows(BizException.class, () -> service.call(caller, "autowonder.list_workitem_comments",
                Map.of("id", 123L, "workspaceId", WORKSPACE_ID + 1, "sourceType", "WORKITEM", "limit", 3)));
        verify(runComments).list(WORKSPACE_ID, 99L);
        verify(workitemService).listComments(123L);
    }

    @Test
    void scheduledDispatchCanExplicitlyReadBusinessCommentsIncludingEqualNumberedWorkitem() {
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        var readOnly = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, -321L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.DISPATCH);
        var runComments = mock(ScheduledTaskRunCommentService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);
        for (long id : List.of(99L, 123L)) {
            var comments = List.of(new CommentVO());
            when(workitemService.listComments(id)).thenAnswer(invocation -> {
                assertEquals(WORKSPACE_ID, AutoWonderContext.get().getCurrentWorkspaceId());
                return comments;
            });
            assertSame(comments, call(readOnly, "autowonder.list_workitem_comments",
                    Map.of("id", id, "sourceType", "WORKITEM")));
            verify(workitemService).listComments(id);
        }
        verifyNoInteractions(runComments);
    }

    @Test
    void scheduledDispatchReadsOnlyOwnRunForLegacyAndExplicitRunSource() {
        var caller = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        var runComments = mock(ScheduledTaskRunCommentService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);
        var comments = List.of(new CommentVO());
        when(runComments.list(WORKSPACE_ID, 99L)).thenReturn(comments);

        for (Map<String, Object> args : List.<Map<String, Object>>of(
                Map.of("id", 99L), Map.of("id", 99L, "sourceType", "SCHEDULED_TASK_RUN"))) {
            assertSame(comments, call(caller, "autowonder.list_workitem_comments", args));
            var wrongRun = new HashMap<>(args);
            wrongRun.put("id", 123L);
            BizException failure = assertThrows(BizException.class, () -> call(caller,
                    "autowonder.list_workitem_comments", wrongRun));
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), failure.getCode());
        }
        verify(runComments, times(2)).list(WORKSPACE_ID, 99L);
        verifyNoMoreInteractions(runComments);
        verifyNoInteractions(workitemService);
    }

    @Test
    void workitemDispatchCannotReadEqualNumberedScheduledRun() {
        var caller = dispatchPrincipal(-321L);
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, WORKSPACE_ID, 99L, 40014L));
        var runComments = mock(ScheduledTaskRunCommentService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);

        BizException failure = assertThrows(BizException.class, () -> call(caller,
                "autowonder.list_workitem_comments", Map.of("id", 99L, "sourceType", "SCHEDULED_TASK_RUN")));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), failure.getCode());
        verifyNoInteractions(runComments, workitemService);
        call(caller, "autowonder.list_workitem_comments", Map.of("id", 123L));
        call(caller, "autowonder.list_workitem_comments",
                Map.of("id", 123L, "sourceType", "WORKITEM"));
        verify(workitemService, times(2)).listComments(123L);
    }

    @Test
    void commentSourceDoesNotAllowDispatchToChangeWorkspace() {
        for (String sourceType : List.of("WORKITEM", "SCHEDULED_TASK_RUN")) {
            BizException failure = assertThrows(BizException.class, () -> service.call(dispatchPrincipal(-321L),
                    "autowonder.list_workitem_comments",
                    Map.of("id", 99L, "workspaceId", WORKSPACE_ID + 1, "sourceType", sourceType)));
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), failure.getCode());
        }
        verifyNoInteractions(workitemService);
    }

    @Test
    void explicitWorkitemCommentsPreserveTenantLookupFailure() {
        var caller = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        when(workitemService.listComments(123L)).thenThrow(new BizException(ErrorCode.WORKITEM_NOT_FOUND));

        BizException failure = assertThrows(BizException.class, () -> call(caller,
                "autowonder.list_workitem_comments", Map.of("id", 123L, "sourceType", "WORKITEM")));
        assertEquals(ErrorCode.WORKITEM_NOT_FOUND.getCode(), failure.getCode());
    }

    @Test
    void personalReadOnlyCredentialCanExplicitlyReadWorkspaceRunComments() {
        var runComments = mock(ScheduledTaskRunCommentService.class);
        ReflectionTestUtils.setField(service, "scheduledTaskRunCommentService", runComments);
        var comments = List.of(new CommentVO());
        when(runComments.list(WORKSPACE_ID, 99L)).thenReturn(comments);
        assertSame(comments, call(principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.list_workitem_comments",
                Map.of("id", 99L, "sourceType", "SCHEDULED_TASK_RUN")));
        verify(capabilityGuard).requireAvailable("mcp");
        verifyNoInteractions(workitemService);
    }

    @Test
    void invalidCommentSourceFailsBeforeReadingComments() {
        for (Object sourceType : List.of("SCHEDULED_TASK", "workitem", "", 123L)) {
            BizException failure = assertThrows(BizException.class, () -> call(principal,
                    "autowonder.list_workitem_comments", Map.of("id", 99L, "sourceType", sourceType)));
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), failure.getCode());
        }
        verifyNoInteractions(workitemService);
    }

    @Test
    void unavailableScheduledCommentsNeverFallBackToBusinessComments() {
        var caller = dispatchPrincipal(-321L);
        DispatchDO dispatch = dispatch(321L, WORKSPACE_ID, 99L, 40014L);
        dispatch.setSourceType(ExecutionSourceType.SCHEDULED_TASK_RUN.name());
        when(dispatchDao.findById(321L)).thenReturn(dispatch);
        BizException missing = assertThrows(BizException.class, () -> call(caller,
                "autowonder.list_workitem_comments", Map.of("id", 99L, "sourceType", "SCHEDULED_TASK_RUN")));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), missing.getCode());

        doThrow(new BizException(ErrorCode.SCHEDULED_TASK_SCHEMA_NOT_READY))
                .when(capabilityGuard).requireAvailable("mcp");
        BizException unavailable = assertThrows(BizException.class, () -> call(caller,
                "autowonder.list_workitem_comments", Map.of("id", 123L, "sourceType", "WORKITEM")));
        assertEquals(ErrorCode.SCHEDULED_TASK_SCHEMA_NOT_READY.getCode(), unavailable.getCode());
        verifyNoInteractions(workitemService);
    }

    @Test
    void workitemDocumentSchemasExposeExpectedFields() {
        Map<String, Object> uploadSchema = schemaFor("autowonder.upload_workitem_document");
        assertEquals(List.of("workspaceId", "id", "filename"), uploadSchema.get("required"));
        assertTrue(properties(uploadSchema).keySet().containsAll(List.of(
                "id", "filename", "contentMd", "contentBase64", "sourcePath")));

        // upload_workitem_document ordering: upload before assign
        McpToolVO upload = toolFor("autowonder.upload_workitem_document");
        assertTrue(upload.getDescription().contains("assign_workitem"));
        assertTrue(upload.getDescription().contains("first dispatch"));
        assertTrue(upload.getDescription().contains("any file type"));
        assertTrue(upload.getDescription().contains("spreadsheets"));
        assertTrue(upload.getDescription().contains("without an extension"));
        assertTrue(upload.getDescription().contains("contentBase64"));
        assertTrue(upload.getDescription().contains("contentMd"));

        assertTrue(toolFor("autowonder.list_workitem_documents").getDescription()
                .contains("requirement/design context attachment"));
        assertTrue(toolFor("autowonder.delete_workitem_document").getDescription()
                .contains("requirement/design context attachment"));

        Map<String, Object> output = outputSchemaFor("autowonder.upload_workitem_document");
        assertTrue(properties(output).keySet().containsAll(List.of("id", "workitemId", "name", "type", "size")));
        assertEquals(List.of("integer", "null"), property(output, "dispatchId").get("type"));
        assertEquals(List.of("string", "null"), property(output, "gmtCreate").get("type"));
        assertListOutputSchema(outputSchemaFor("autowonder.list_workitem_documents"), "id", "name", "type");
    }

    @Test
    void uploadWorkitemDocumentDelegatesBase64ContentToRequirementDocumentService() {
        ArtifactVO artifact = new ArtifactVO();
        artifact.setId(77L);
        when(requirementDocumentService.uploadMcp(eq(99L), eq("spec.md"), any(byte[].class),
                eq(100L), eq(7L), eq("/tmp/spec.md"))).thenReturn(artifact);

        Object result = call(principal, "autowonder.upload_workitem_document",
                Map.of("id", 99L, "filename", "spec.md", "contentMd", "ignored",
                        "contentBase64", java.util.Base64.getEncoder().encodeToString("# Spec".getBytes()),
                        "sourcePath", "/tmp/spec.md"));

        assertSame(artifact, result);
        verify(requirementDocumentService).uploadMcp(eq(99L), eq("spec.md"),
                argThat(bytes -> "# Spec".equals(new String(bytes))), eq(100L), eq(7L), eq("/tmp/spec.md"));
    }

    @Test
    void uploadWorkitemDocumentDelegatesBase64VisualContentToRequirementDocumentService() {
        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        ArtifactVO artifact = new ArtifactVO();
        when(requirementDocumentService.uploadMcp(eq(99L), eq("screen.png"), any(byte[].class),
                eq(100L), eq(7L), isNull())).thenReturn(artifact);

        call(principal, "autowonder.upload_workitem_document", Map.of(
                "id", 99L, "filename", "screen.png",
                "contentBase64", java.util.Base64.getEncoder().encodeToString(png)));

        verify(requirementDocumentService).uploadMcp(eq(99L), eq("screen.png"),
                argThat(bytes -> java.util.Arrays.equals(png, bytes)), eq(100L), eq(7L), isNull());
    }

    @Test
    void clarificationConversationCanUploadConfirmedSpecOrPlanDocuments() {
        ArtifactVO artifact = new ArtifactVO();
        artifact.setId(77L);
        when(requirementDocumentService.uploadMcp(eq(99L), eq("draft.md"), any(byte[].class),
                eq(WORKSPACE_ID), eq(USER_ID), isNull())).thenReturn(artifact);
        McpAccessTokenService.Principal clarificationPrincipal = new McpAccessTokenService.Principal(
                WORKSPACE_ID, USER_ID, 88L, WorkspaceAccessLevel.READ_WRITE,
                McpAccessTokenService.CredentialType.CONVERSATION);

        assertSame(artifact, call(clarificationPrincipal,
                "autowonder.upload_workitem_document", Map.of("id", 99L, "filename", "draft.md",
                        "contentMd", "# Confirmed spec")));
        verify(requirementDocumentService).uploadMcp(eq(99L), eq("draft.md"),
                argThat(bytes -> "# Confirmed spec".equals(new String(bytes))), eq(WORKSPACE_ID), eq(USER_ID), isNull());
        assertFalse(service.listTools().stream()
                .anyMatch(tool -> "autowonder.save_workitem_clarification".equals(tool.getName())));
    }

    @Test
    void listAndDeleteWorkitemDocumentsDelegateToRequirementDocumentService() {
        ArtifactVO artifact = new ArtifactVO();
        artifact.setId(77L);
        when(requirementDocumentService.list(99L, 100L)).thenReturn(List.of(artifact));

        assertEquals(List.of(artifact), call(principal,
                "autowonder.list_workitem_documents", Map.of("id", 99L)));
        assertEquals(Map.of("deleted", true), call(principal,
                "autowonder.delete_workitem_document", Map.of("id", 99L, "artifactId", 77L)));

        verify(requirementDocumentService).list(99L, 100L);
        verify(requirementDocumentService).delete(99L, 77L, 100L, 7L);
    }

    @Test
    void skillPackageSchemasExposeUploadCreateAndUpdateFlow() {
        Map<String, Object> uploadSchema = schemaFor("autowonder.upload_skill_package");
        assertEquals(List.of("workspaceId"), uploadSchema.get("required"));
        assertEquals(3, ((List<?>) uploadSchema.get("oneOf")).size());
        assertTrue(properties(uploadSchema).keySet().containsAll(List.of(
                "fileName", "contentBase64", "files", "mintUploadToken", "type", "expectedMd5")));

        Map<String, Object> createSchema = schemaFor("autowonder.create_skill_from_package");
        assertEquals(List.of("workspaceId", "packageOssRef"), createSchema.get("required"));
        assertTrue(properties(createSchema).keySet().containsAll(List.of(
                "packageOssRef", "idempotencyKey", "expectedMd5")));

        Map<String, Object> updateSchema = schemaFor("autowonder.update_skill_package");
        assertEquals(List.of("workspaceId", "id", "packageOssRef"), updateSchema.get("required"));
        assertTrue(properties(updateSchema).keySet().containsAll(List.of(
                "id", "packageOssRef", "expectedMd5", "idempotencyKey")));

        assertTrue(properties(outputSchemaFor("autowonder.upload_skill_package")).keySet().containsAll(List.of(
                "packageOssRef", "packageMd5", "packageSha256", "fileName")));
    }

    @Test
    void inspectSkillPackageDelegatesDecodedBytesToService() {
        SkillPackageInspectVO inspect = new SkillPackageInspectVO();
        inspect.setName("demo");
        when(skillPackageService.inspect(eq("demo.zip"), any(byte[].class))).thenReturn(inspect);

        Object result = call(principal, "autowonder.inspect_skill_package",
                Map.of("fileName", "demo.zip", "contentBase64",
                        java.util.Base64.getEncoder().encodeToString("zip".getBytes())));

        assertSame(inspect, result);
        verify(skillPackageService).inspect(eq("demo.zip"), argThat(bytes -> "zip".equals(new String(bytes))));
    }

    @Test
    void directoryInputWorksForInspectAndUploadAndRejectsAmbiguousInput() {
        Map<String, String> files = Map.of("SKILL.md", "ZGVtbw==");
        byte[] archive = new byte[]{1, 2, 3};
        when(skillPackageService.packDirectory(files)).thenReturn(archive);
        SkillPackageInspectVO inspect = new SkillPackageInspectVO();
        when(skillPackageService.inspect("directory.zip", archive)).thenReturn(inspect);
        assertSame(inspect, call(principal, "autowonder.inspect_skill_package", Map.of("files", files)));
        when(skillPackageService.uploadMcpPackage(eq("directory.zip"), eq(archive), isNull(), isNull(),
                isNull(), isNull(), isNull(), eq(100L)))
                .thenReturn(new SkillPackageService.UploadedPackage("bucket/demo.zip", "demo.zip",
                        3L, "md5", "sha", "SKILL", "demo", "Demo"));
        Map<?, ?> result = (Map<?, ?>) call(principal, "autowonder.upload_skill_package", Map.of("files", files));
        assertEquals("bucket/demo.zip", result.get("packageOssRef"));
        for (Map<String, Object> args : List.<Map<String, Object>>of(
                Map.of("files", files, "contentBase64", "ZGVtbw=="),
                Map.of("files", files, "fileName", "demo.tar.gz"),
                Map.of("files", Map.of("SKILL.md", 123)),
                Map.of("files", "local/path"))) {
            BizException ex = assertThrows(BizException.class,
                    () -> call(principal, "autowonder.inspect_skill_package", args));
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), ex.getCode());
        }
    }

    @Test
    void uploadSkillPackageReturnsPackageReferenceMetadata() {
        when(skillPackageService.uploadMcpPackage(eq("demo.zip"), any(byte[].class), eq("SKILL"), isNull(),
                isNull(), isNull(), eq("md5"), eq(100L)))
                .thenReturn(new SkillPackageService.UploadedPackage("bucket/key/demo.zip", "demo.zip",
                        3L, "md5", "sha", "SKILL", "demo", "Demo skill"));

        Object result = call(principal, "autowonder.upload_skill_package",
                Map.of("fileName", "demo.zip", "contentBase64",
                        java.util.Base64.getEncoder().encodeToString("zip".getBytes()),
                        "type", "SKILL", "expectedMd5", "md5"));

        assertTrue(result instanceof Map<?, ?>);
        Map<?, ?> map = (Map<?, ?>) result;
        assertEquals("bucket/key/demo.zip", map.get("packageOssRef"));
        assertEquals("md5", map.get("packageMd5"));
        assertEquals("sha", map.get("packageSha256"));
    }

    @Test
    void uploadSkillPackageMintTokenModeIssuesShortLivedCredentialWithoutInlineBytes() {
        com.aliyun.autowonder.skill.dto.SkillPackageUploadTokenVO token =
                new com.aliyun.autowonder.skill.dto.SkillPackageUploadTokenVO();
        token.setToken("awupload_jwt");
        token.setUploadUrl("https://auto-wonder.example.com/api/cli/workspaces/100/skill-packages");
        when(skillPackageCliUploadTokenService.mint(any(), eq(USER_ID), eq(WORKSPACE_ID))).thenReturn(token);

        Object result = call(principal, "autowonder.upload_skill_package", Map.of("mintUploadToken", true));

        assertSame(token, result);
        verify(skillPackageCliUploadTokenService)
                .mint(McpAccessTokenService.CredentialType.LONG_LIVED, USER_ID, WORKSPACE_ID);
        verify(skillPackageService, never()).uploadMcpPackage(any(), any(), any(), any(), any(), any(), any(), anyLong());

        for (Map<String, Object> mixed : List.<Map<String, Object>>of(
                Map.of("mintUploadToken", true, "contentBase64", "ZGVtbw=="),
                Map.of("mintUploadToken", true, "files", Map.of("SKILL.md", "ZGVtbw==")))) {
            BizException ex = assertThrows(BizException.class,
                    () -> call(principal, "autowonder.upload_skill_package", mixed));
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), ex.getCode());
        }
    }

    @Test
    void uploadSkillPackageMintTokenModeFailsClosedWithoutTokenService() {
        ReflectionTestUtils.setField(service, "skillPackageCliUploadTokenService", null);

        BizException failure = assertThrows(BizException.class,
                () -> call(principal, "autowonder.upload_skill_package", Map.of("mintUploadToken", true)));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), failure.getCode());
        verify(skillPackageService, never()).uploadMcpPackage(any(), any(), any(), any(), any(), any(), any(), anyLong());
    }

    @Test
    void createAndUpdateSkillPackageDelegatePackageReferences() {
        SkillVO created = new SkillVO();
        created.setId(5L);
        when(skillPackageService.createFromUploadedPackage("bucket/key/demo.zip", "SKILL", null, null,
                null, "md5", "idem", 100L, 7L)).thenReturn(created);
        SkillVO updated = new SkillVO();
        updated.setId(5L);
        when(skillPackageService.updateUploadedPackage(5L, "bucket/key/demo.zip", null, null,
                null, "md5", "idem", 100L, 7L)).thenReturn(updated);

        assertSame(created, call(principal, "autowonder.create_skill_from_package",
                Map.of("packageOssRef", "bucket/key/demo.zip", "type", "SKILL",
                        "expectedMd5", "md5", "idempotencyKey", "idem")));
        assertSame(updated, call(principal, "autowonder.update_skill_package",
                Map.of("id", 5L, "packageOssRef", "bucket/key/demo.zip",
                        "expectedMd5", "md5", "idempotencyKey", "idem")));
    }

    @Test
    void createAndUpdateSkillSchemasKeepLegacyModeAndPermitDirectoryMode() {
        Map<String, Object> create = schemaFor("autowonder.create_skill");
        assertTrue(properties(create).keySet().containsAll(List.of(
                "type", "name", "files", "installSpec", "description")));
        Map<String, Object> files = property(create, "files");
        assertEquals("object", files.get("type"));
        assertEquals(1, files.get("minProperties"));
        assertEquals(500, files.get("maxProperties"));
        assertEquals("string", ((Map<?, ?>) files.get("additionalProperties")).get("type"));
        assertEquals(2, ((List<?>) create.get("anyOf")).size());
        assertTrue(McpSchemaAssertions.isValidInstance(create,
                Map.of("workspaceId", WORKSPACE_ID, "type", "SKILL",
                        "files", Map.of("SKILL.md", "ZGVtbw=="))));
        assertTrue(McpSchemaAssertions.isValidInstance(create,
                Map.of("workspaceId", WORKSPACE_ID, "type", "SKILL", "name", "plain")));
        assertFalse(McpSchemaAssertions.isValidInstance(create,
                Map.of("workspaceId", WORKSPACE_ID, "type", "SKILL")));

        Map<String, Object> update = schemaFor("autowonder.update_skill");
        assertTrue(properties(update).keySet().containsAll(List.of("id", "files", "name", "installSpec")));
        assertEquals("object", property(update, "files").get("type"));
        assertTrue(McpSchemaAssertions.isValidInstance(update,
                Map.of("workspaceId", WORKSPACE_ID, "id", 5, "files", Map.of("SKILL.md", "ZGVtbw=="))));
    }

    @Test
    @SuppressWarnings("unchecked")
    void createAndUpdateSkillWithFilesDelegateWholeDirectoryInOneCall() {
        SkillVO created = new SkillVO();
        created.setId(9L);
        when(skillPackageService.createFromDirectory(anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID))).thenReturn(created);
        Map<String, Object> createArgs = new java.util.LinkedHashMap<>();
        createArgs.put("type", "SKILL");
        createArgs.put("name", "demo");
        createArgs.put("files", Map.of("SKILL.md", "ZGVtbw==", "references/a.md", "YQ=="));

        assertSame(created, call(principal, "autowonder.create_skill", createArgs));

        ArgumentCaptor<Map<String, String>> createdFiles = ArgumentCaptor.forClass(Map.class);
        verify(skillPackageService).createFromDirectory(createdFiles.capture(), eq("SKILL"), eq("demo"),
                isNull(), eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals(Map.of("SKILL.md", "ZGVtbw==", "references/a.md", "YQ=="), createdFiles.getValue());
        verify(skillService, never()).create(any(), anyLong(), anyLong());

        SkillVO updated = new SkillVO();
        updated.setId(9L);
        when(skillPackageService.updateFromDirectory(eq(9L), anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID))).thenReturn(updated);

        assertSame(updated, call(principal, "autowonder.update_skill",
                Map.of("id", 9L, "type", "SKILL", "name", "demo",
                        "files", Map.of("SKILL.md", "ZGVtbw=="))));
        verify(skillService, never()).update(anyLong(), any(), anyLong(), anyLong());
    }

    @Test
    void skillDirectoryWritesRetryAfterDatabaseLockRace() {
        SkillVO created = new SkillVO();
        created.setId(9L);
        when(skillPackageService.createFromDirectory(anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID)))
                .thenThrow(new org.springframework.dao.DeadlockLoserDataAccessException("deadlock", null))
                .thenReturn(created);

        assertSame(created, call(principal, "autowonder.create_skill",
                Map.of("type", "SKILL", "name", "demo", "files", Map.of("SKILL.md", "ZGVtbw=="))));
        verify(skillPackageService, times(2)).createFromDirectory(anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID));

        SkillVO updated = new SkillVO();
        updated.setId(9L);
        when(skillPackageService.updateFromDirectory(eq(9L), anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID)))
                .thenThrow(new org.springframework.dao.CannotAcquireLockException("lock wait timeout"))
                .thenReturn(updated);

        assertSame(updated, call(principal, "autowonder.update_skill",
                Map.of("id", 9L, "type", "SKILL", "name", "demo", "files", Map.of("SKILL.md", "ZGVtbw=="))));
        verify(skillPackageService, times(2)).updateFromDirectory(eq(9L), anyMap(), eq("SKILL"), eq("demo"),
                isNull(), eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void skillDirectoryWriteMapsExhaustedLockRaceToConflict() {
        when(skillPackageService.createFromDirectory(anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID)))
                .thenThrow(new org.springframework.dao.DeadlockLoserDataAccessException("deadlock", null));

        BizException ex = assertThrows(BizException.class, () -> call(principal, "autowonder.create_skill",
                Map.of("type", "SKILL", "name", "demo", "files", Map.of("SKILL.md", "ZGVtbw=="))));

        assertEquals(ErrorCode.CONFLICT.getCode(), ex.getCode());
        verify(skillPackageService, times(3)).createFromDirectory(anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void skillDirectoryWriteStopsRetryingWhenInterrupted() {
        when(skillPackageService.createFromDirectory(anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID)))
                .thenThrow(new org.springframework.dao.DeadlockLoserDataAccessException("deadlock", null));
        try {
            Thread.currentThread().interrupt();

            BizException ex = assertThrows(BizException.class, () -> call(principal, "autowonder.create_skill",
                    Map.of("type", "SKILL", "name", "demo", "files", Map.of("SKILL.md", "ZGVtbw=="))));

            assertEquals(ErrorCode.CONFLICT.getCode(), ex.getCode());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        verify(skillPackageService, times(1)).createFromDirectory(anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void skillDirectoryWriteDoesNotRetryBusinessFailure() {
        when(skillPackageService.createFromDirectory(anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID)))
                .thenThrow(new BizException(ErrorCode.SKILL_DUPLICATE_NAME));

        BizException ex = assertThrows(BizException.class, () -> call(principal, "autowonder.create_skill",
                Map.of("type", "SKILL", "name", "demo", "files", Map.of("SKILL.md", "ZGVtbw=="))));

        assertEquals(ErrorCode.SKILL_DUPLICATE_NAME.getCode(), ex.getCode());
        verify(skillPackageService, times(1)).createFromDirectory(anyMap(), eq("SKILL"), eq("demo"), isNull(),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void createAndUpdateSkillWithoutFilesKeepLegacyRouting() {
        SkillVO created = new SkillVO();
        when(skillService.create(any(), eq(WORKSPACE_ID), eq(USER_ID))).thenReturn(created);
        assertSame(created, call(principal, "autowonder.create_skill",
                Map.of("type", "SKILL", "name", "plain")));
        verify(skillPackageService, never()).createFromDirectory(any(), any(), any(), any(), anyLong(), anyLong());

        SkillVO updated = new SkillVO();
        when(skillService.update(eq(9L), any(), eq(WORKSPACE_ID), eq(USER_ID))).thenReturn(updated);
        assertSame(updated, call(principal, "autowonder.update_skill", Map.of("id", 9L, "name", "renamed")));
        verify(skillPackageService, never()).updateFromDirectory(anyLong(), any(), any(), any(), any(),
                anyLong(), anyLong());
    }

    @Test
    void skillDirectoryModeRejectsAmbiguousInputBeforeCallingServices() {
        Map<String, String> files = Map.of("SKILL.md", "ZGVtbw==");
        for (Map<String, Object> args : List.<Map<String, Object>>of(
                Map.of("type", "SKILL", "name", "demo", "files", files, "installSpec", "{}"),
                Map.of("type", "SKILL", "name", "demo", "files", Map.of()),
                Map.of("type", "SKILL", "name", "demo", "files", "local/path"),
                Map.of("type", "SKILL", "name", "demo", "files", Map.of("SKILL.md", 12)))) {
            BizException ex = assertThrows(BizException.class,
                    () -> call(principal, "autowonder.create_skill", args));
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), ex.getCode());
        }
        BizException updateEx = assertThrows(BizException.class, () -> call(principal,
                "autowonder.update_skill", Map.of("id", 9L, "files", files, "installSpec", "{}")));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), updateEx.getCode());
        verify(skillPackageService, never()).createFromDirectory(any(), any(), any(), any(), anyLong(), anyLong());
        verify(skillPackageService, never()).updateFromDirectory(anyLong(), any(), any(), any(), any(),
                anyLong(), anyLong());
        verify(skillService, never()).create(any(), anyLong(), anyLong());
        verify(skillService, never()).update(anyLong(), any(), anyLong(), anyLong());
    }


    @Test
    void dispatchCredentialCreateMemoryDerivesProvenanceAndForcesAgentOwnership() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));
        MemoryVO created = memory(500L, "AGENT", 40014L);
        when(mcpMemoryDocumentAdapter.create(any(CreateMemoryRequest.class), eq(100L), eq(321L),
                eq(99L), eq(40014L), eq(7L), anyString())).thenReturn(created);

        Object result = service.call(dispatchPrincipal, "autowonder.create_memory",
                Map.of("title", "MyBatis keyword 检索", "contentMd", "用参数化 LIKE",
                        "type", "feedback", "ownerRef", 99999L));

        assertSame(created, result);
        verify(mcpMemoryDocumentAdapter).create(argThat(req -> "AGENT".equals(req.getScope())
                        && Long.valueOf(40014L).equals(req.getOwnerRef())
                        && "MyBatis keyword 检索".equals(req.getTitle())),
                eq(100L), eq(321L), eq(99L), eq(40014L), eq(7L),
                argThat(key -> key.startsWith("dispatch:321:mcp:")));
    }

    @Test
    void dispatchCredentialCreateMemoryUsesCallerIdempotencyKey() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));

        service.call(dispatchPrincipal, "autowonder.create_memory",
                Map.of("title", "标题", "contentMd", "正文", "idempotencyKey", "step-400165"));

        verify(mcpMemoryDocumentAdapter).create(any(CreateMemoryRequest.class), eq(100L), eq(321L),
                eq(99L), eq(40014L), eq(7L), eq("dispatch:321:mcp:step-400165"));
    }

    @Test
    void createMemoryRejectsUnknownScope() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));

        BizException ex = assertThrows(BizException.class, () -> service.call(dispatchPrincipal,
                "autowonder.create_memory", Map.of("title", "标题", "scope", "GLOBAL")));

        assertEquals("27003", ex.getCode());
    }

    @Test
    void dispatchCredentialCannotCreateSquadOrWorkspaceScopedMemory() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));

        for (String scope : List.of("SQUAD", "ORG", "squad", "org")) {
            BizException ex = assertThrows(BizException.class, () -> service.call(dispatchPrincipal,
                    "autowonder.create_memory", Map.of("title", "标题", "scope", scope)));
            assertEquals("27003", ex.getCode(), scope);
        }

    }

    @Test
    void searchMemoriesDefaultsToAdoptedAndPushesVisibilityDownToSql() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));
        MemoryVO own = memory(500L, "AGENT", 40014L);
        when(mcpMemoryDocumentAdapter.search(100L, 40014L, 7L, "MyBatis", 1, 20))
                .thenReturn(List.of(own));

        Object result = service.call(dispatchPrincipal, "autowonder.search_memories",
                Map.of("keyword", "MyBatis", "scope", "agent", "ownerRef", 99999L));

        assertEquals(List.of(own), result);
        verify(mcpMemoryDocumentAdapter).search(100L, 40014L, 7L, "MyBatis", 1, 20);
    }

    @Test
    void searchMemoriesAlwaysPushesVisibleAgentRefRegardlessOfRequestedScope() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));

        service.call(dispatchPrincipal, "autowonder.search_memories", Map.of());
        service.call(dispatchPrincipal, "autowonder.search_memories", Map.of("scope", "AGENT"));
        assertThrows(BizException.class, () -> service.call(dispatchPrincipal,
                "autowonder.search_memories", Map.of("scope", "SQUAD")));
        assertThrows(BizException.class, () -> service.call(dispatchPrincipal,
                "autowonder.search_memories", Map.of("scope", "ORG")));

        verify(mcpMemoryDocumentAdapter, times(2)).search(100L, 40014L, 7L, null, 1, 20);
    }

    @Test
    void conversationTokenReadsMemoryThroughThePagePath() {
        var personalMemories = mock(com.aliyun.autowonder.memory.store.PersonalMcpMemoryService.class);
        ReflectionTestUtils.setField(service, "personalMcpMemories", personalMemories);
        when(personalMemories.search(WORKSPACE_ID, USER_ID, false, "MyBatis", null, null, null, 1, 20))
                .thenReturn(List.of());

        assertEquals(List.of(), call(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.search_memories", Map.of("keyword", "MyBatis")));

        verify(personalMemories).search(WORKSPACE_ID, USER_ID, false, "MyBatis", null, null, null, 1, 20);
        verifyNoInteractions(mcpMemoryDocumentAdapter, dispatchDao);
    }

    @Test
    void searchMemoriesHidesAgentScopedMemoriesOwnedByAnotherAgent() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));
        MemoryVO own = memory(500L, "AGENT", 40014L);
        when(mcpMemoryDocumentAdapter.search(100L, 40014L, 7L, null, 1, 20))
                .thenReturn(List.of(own));

        Object result = service.call(dispatchPrincipal, "autowonder.search_memories", Map.of());

        assertEquals(List.of(own), result);
    }

    @Test
    void getMemoryRejectsAgentScopedMemoryOwnedByAnotherAgent() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));
        when(mcpMemoryDocumentAdapter.get(100L, 40014L, 7L, 502L))
                .thenThrow(new BizException(ErrorCode.NO_PERMISSION));

        BizException ex = assertThrows(BizException.class, () -> service.call(dispatchPrincipal,
                "autowonder.get_memory", Map.of("id", 502L)));

        assertEquals("10403", ex.getCode());
    }

    @Test
    void getMemoryReturnsSharedScopeMemory() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));
        MemoryVO shared = memory(501L, "AGENT", 40014L);
        when(mcpMemoryDocumentAdapter.get(100L, 40014L, 7L, 501L)).thenReturn(shared);

        assertSame(shared, service.call(dispatchPrincipal, "autowonder.get_memory", Map.of("id", 501L)));
    }

    @Test
    void memoryMutationsRejectMemoriesNotOwnedByCallingAgent() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));
        doThrow(new BizException(ErrorCode.NO_PERMISSION)).when(mcpMemoryDocumentAdapter)
                .delete(eq(100L), eq(321L), eq(40014L), eq(7L), anyLong(), anyString());
        when(mcpMemoryDocumentAdapter.update(eq(100L), eq(321L), eq(40014L), eq(7L), anyLong(),
                any(UpdateMemoryRequest.class), anyString())).thenThrow(new BizException(ErrorCode.NO_PERMISSION));

        for (String tool : List.of("autowonder.update_memory", "autowonder.deprecate_memory",
                "autowonder.delete_memory")) {
            assertEquals("10403", assertThrows(BizException.class, () -> service.call(
                    dispatchPrincipal, tool, Map.of("id", 502L))).getCode(), tool);
            assertEquals("10403", assertThrows(BizException.class, () -> service.call(
                    dispatchPrincipal, tool, Map.of("id", 501L))).getCode(), tool);
        }

    }

    @Test
    void memoryMutationsDelegateForOwnedAgentMemory() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal();
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, 100L, 99L, 40014L));
        MemoryVO updated = memory(500L, "AGENT", 40014L);
        when(mcpMemoryDocumentAdapter.update(eq(100L), eq(321L), eq(40014L), eq(7L), eq(500L),
                any(UpdateMemoryRequest.class), anyString()))
                .thenReturn(updated);

        assertSame(updated, service.call(dispatchPrincipal, "autowonder.update_memory",
                Map.of("id", 500L, "title", "新标题")));
        assertEquals(Map.of("deprecated", true), service.call(dispatchPrincipal, "autowonder.deprecate_memory",
                Map.of("id", 500L, "comment", "已过时")));
        assertEquals(Map.of("deleted", true), service.call(dispatchPrincipal,
                "autowonder.delete_memory", Map.of("id", 500L)));

        verify(mcpMemoryDocumentAdapter).update(eq(100L), eq(321L), eq(40014L), eq(7L), eq(500L),
                argThat(req -> "新标题".equals(req.getTitle())), anyString());
        verify(mcpMemoryDocumentAdapter, times(2)).delete(eq(100L), eq(321L), eq(40014L), eq(7L),
                eq(500L), anyString());
    }

    @Test
    void personalMemorySearchDoesNotRequireAnAgentTaskCredential() {
        var reader = principal(WorkspaceAccessLevel.READ_ONLY);
        var personalMemories = mock(com.aliyun.autowonder.memory.store.PersonalMcpMemoryService.class);
        ReflectionTestUtils.setField(service, "personalMcpMemories", personalMemories);
        when(personalMemories.search(WORKSPACE_ID, USER_ID, false, null, null, null, null, 1, 20))
                .thenReturn(List.of());
        assertEquals(List.of(), call(reader, "autowonder.search_memories", Map.of()));
        verify(personalMemories).search(WORKSPACE_ID, USER_ID, false, null, null, null, null, 1, 20);
        verifyNoInteractions(mcpMemoryDocumentAdapter, dispatchDao);
    }

    @Test
    void personalAdminMemoryCreateUsesThePageUserPath() {
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var personalMemories = mock(com.aliyun.autowonder.memory.store.PersonalMcpMemoryService.class);
        ReflectionTestUtils.setField(service, "personalMcpMemories", personalMemories);
        assertDoesNotThrow(() -> call(admin, "autowonder.create_memory", Map.of(
                "scope", "ORG", "ownerRef", 0L, "type", "reference", "title", "Manual topic",
                "description", "Topic lookup", "contentMd", "User supplied text", "idempotencyKey", "human-mcp-1")));
        verify(personalMemories).create(eq(WORKSPACE_ID), eq(USER_ID), eq(true), eq("ORG"), eq(0L),
                argThat(req -> "human-mcp-1".equals(req.idempotencyKey()) && req.expectedVersion() == null));
        verifyNoInteractions(mcpMemoryDocumentAdapter, dispatchDao);
    }

    @Test
    void personalCatalogMatchesPageContractsWithoutChangingTaskSchemas() {
        var personal = service.listPersonalTools().stream().filter(t -> t.getName().equals("autowonder.update_memory"))
                .findFirst().orElseThrow();
        assertTrue(((List<?>) personal.getInputSchema().get("required")).containsAll(
                List.of("workspaceId", "id", "contentMd", "expectedVersion", "idempotencyKey")));
        assertTrue(properties(personal.getOutputSchema()).containsKey("version"));
        assertFalse(properties(personal.getOutputSchema()).containsKey("status"));
        assertEquals(List.of("workspaceId", "id"), schemaFor("autowonder.update_memory").get("required"));
        assertEquals(service.listPersonalTools().size(), service.listTools().size());
        for (String name : List.of("autowonder.create_memory", "autowonder.search_memories", "autowonder.update_memory")) {
            assertEquals(1L, service.listPersonalTools().stream().filter(tool -> name.equals(tool.getName())).count());
        }
    }

    @Test
    void personalMemberWriteReachesStoreAclCheckWithoutBecomingAdministrator() {
        var member = principal(WorkspaceAccessLevel.READ_WRITE);
        var personal = mock(com.aliyun.autowonder.memory.store.PersonalMcpMemoryService.class);
        ReflectionTestUtils.setField(service, "personalMcpMemories", personal);
        Map<String, Object> request = Map.of("id", 9L, "expectedVersion", 3, "idempotencyKey", "member-edit",
                "type", "reference", "title", "Original title", "description", "Lookup", "contentMd", "Raw body");
        call(member, "autowonder.update_memory", request);
        verify(personal).update(eq(WORKSPACE_ID), eq(USER_ID), eq(false), eq(9L),
                argThat(r -> r.expectedVersion() == 3 && "Raw body".equals(r.contentMd())));
        when(personal.update(anyLong(), anyLong(), eq(false), anyLong(), any()))
                .thenThrow(new com.aliyun.autowonder.memory.store.MemoryStoreApplicationService.MemoryAccessDeniedException());
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(member, "autowonder.update_memory", request)).getCode());
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        assertThrows(BizException.class, () -> call(member, "autowonder.update_memory", request));
        verify(personal, times(2)).update(anyLong(), anyLong(), anyBoolean(), anyLong(), any());
        verifyNoInteractions(mcpMemoryDocumentAdapter, dispatchDao);
    }

    @Test
    void personalWritesRequireCallerVersionAndReportRefreshableConflicts() {
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var personal = mock(com.aliyun.autowonder.memory.store.PersonalMcpMemoryService.class);
        ReflectionTestUtils.setField(service, "personalMcpMemories", personal);
        for (String name : List.of("autowonder.update_memory", "autowonder.delete_memory", "autowonder.deprecate_memory")) {
            assertThrows(BizException.class, () -> call(admin, name, Map.of("id", 9L, "idempotencyKey", "key")));
            assertThrows(BizException.class, () -> call(admin, name, Map.of("id", 9L, "expectedVersion", 3)));
        }
        verifyNoInteractions(personal);
        doThrow(new com.aliyun.autowonder.memory.store.MemoryDocumentService.MemoryConflictException("stale"))
                .when(personal).delete(WORKSPACE_ID, USER_ID, true, 9L, 3, "key");
        var failure = assertThrows(BizException.class, () -> call(admin, "autowonder.delete_memory",
                Map.of("id", 9L, "expectedVersion", 3, "idempotencyKey", "key")));
        assertEquals(ErrorCode.CONFLICT.getCode(), failure.getCode());
        assertEquals("memory.topic.conflict_refresh", failure.getMessageKey());
    }

    @Test
    void personalMemoryIdentifiersAndVersionsMustBeExactIntegers() {
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var personal = mock(com.aliyun.autowonder.memory.store.PersonalMcpMemoryService.class);
        ReflectionTestUtils.setField(service, "personalMcpMemories", personal);
        for (Object invalid : List.of(3.9, "invalid", "99999999999999999999999")) {
            assertThrows(BizException.class, () -> call(admin, "autowonder.delete_memory",
                    Map.of("id", invalid, "expectedVersion", 3, "idempotencyKey", "key")));
            assertThrows(BizException.class, () -> call(admin, "autowonder.delete_memory",
                    Map.of("id", 9L, "expectedVersion", invalid, "idempotencyKey", "key")));
            assertThrows(BizException.class, () -> call(admin, "autowonder.create_memory",
                    Map.of("scope", "AGENT", "ownerRef", invalid, "idempotencyKey", "key")));
        }
        assertThrows(BizException.class, () -> call(admin, "autowonder.delete_memory",
                Map.of("id", 9L, "expectedVersion", 2147483648L, "idempotencyKey", "key")));
        verifyNoInteractions(personal);
    }

    @Test
    void longLivedTokenCreateMemoryCannotUseDeprecatedManualPath() {
        BizException ex = assertThrows(BizException.class, () -> call(principal,
                "autowonder.create_memory", Map.of("title", "标题")));
        assertEquals("27003", ex.getCode());

        assertThrows(BizException.class, () -> call(principal, "autowonder.create_memory",
                Map.of("title", "标题", "scope", "org")));
        verifyNoInteractions(dispatchDao);
    }

    @Test
    void memoryToolSchemasExposeExpectedFields() {
        Map<String, Object> createSchema = schemaFor("autowonder.create_memory");
        assertEquals(List.of("workspaceId", "title"), createSchema.get("required"));
        assertTrue(properties(createSchema).keySet().containsAll(List.of(
                "workspaceId", "title", "contentMd", "type", "scope", "ownerRef", "idempotencyKey")));
        assertEquals(List.of("user", "feedback", "project", "reference"),
                ((Map<?, ?>) properties(createSchema).get("type")).get("enum"));
        assertEquals(List.of("user", "feedback", "project", "reference"),
                ((Map<?, ?>) properties(schemaFor("autowonder.update_memory")).get("type")).get("enum"));

        Map<String, Object> searchSchema = schemaFor("autowonder.search_memories");
        assertEquals(List.of("workspaceId"), searchSchema.get("required"));
        assertTrue(properties(searchSchema).keySet().containsAll(List.of(
                "workspaceId", "keyword", "scope", "ownerRef", "type", "status", "page", "size")));

        assertEquals(List.of("workspaceId", "id"), schemaFor("autowonder.update_memory").get("required"));
        assertTrue(properties(schemaFor("autowonder.deprecate_memory")).containsKey("comment"));

        assertTrue(properties(outputSchemaFor("autowonder.create_memory")).keySet().containsAll(List.of(
                "id", "scope", "ownerRef", "title", "status", "source", "sourceRef",
                "gmtCreate", "gmtModified")));
        assertListOutputSchema(outputSchemaFor("autowonder.search_memories"), "id", "title", "status");
        assertEquals(Map.of("deleted", true).keySet(),
                properties(outputSchemaFor("autowonder.delete_memory")).keySet());
    }

    @Test
    void memoryToolDescriptionsSeparateExplicitPersistenceFromOpportunisticLearning() {
        McpToolVO create = toolFor("autowonder.create_memory");
        assertTrue(create.getDescription().contains("explicit user request"));
        assertTrue(create.getDescription().contains("persistence acknowledgement"));
        assertTrue(create.getDescription().contains("Opportunistic learning"));
        assertTrue(toolFor("autowonder.search_memories").getDescription().contains("canonical memory topics"));
        assertTrue(toolFor("autowonder.deprecate_memory").getDescription().contains("audit history"));
    }

    @Test
    void createSquadDelegatesToSquadService() {
        SquadVO created = new SquadVO();
        created.setId(50L);
        created.setName("新小队");
        when(squadService.create(any(CreateSquadRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(created);

        Object result = call(principal, "autowonder.create_squad",
                Map.of("name", "新小队", "description", "测试小队"));

        assertSame(created, result);
        verify(squadService).create(argThat(req ->
                "新小队".equals(req.getName()) && "测试小队".equals(req.getDescription())),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void createSquadSchemaRequiresName() {
        Map<String, Object> schema = schemaFor("autowonder.create_squad");
        assertEquals(List.of("workspaceId", "name"), schema.get("required"));
        assertTrue(properties(schema).keySet().containsAll(List.of("name", "description", "agentIds")));
    }

    @Test
    void createSquadPassesDistinctAgentIdsInSubmissionOrder() {
        SquadVO created = new SquadVO();
        when(squadService.create(any(CreateSquadRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(created);

        Object result = call(principal, "autowonder.create_squad",
                Map.of("name", "新小队", "agentIds", List.of(3, 1, 3)));

        assertSame(created, result);
        verify(squadService).create(argThat(req -> List.of(3L, 1L).equals(req.getAgentIds())),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void createSquadWithoutAgentIdsLeavesItNull() {
        SquadVO created = new SquadVO();
        when(squadService.create(any(CreateSquadRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(created);

        call(principal, "autowonder.create_squad", Map.of("name", "新小队"));

        verify(squadService).create(argThat(req -> req.getAgentIds() == null),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void createSquadWithoutPermissionFails() {
        McpAccessTokenService.Principal readOnly = principal(WorkspaceAccessLevel.READ_ONLY);

        BizException ex = assertThrows(BizException.class,
                () -> call(readOnly, "autowonder.create_squad",
                        Map.of("name", "新小队")));

        assertEquals("10403", ex.getCode());
        verifyNoInteractions(squadService);
    }

    @Test
    void createSquadOutputSchemaReturnsSquad() {
        Map<String, Object> output = outputSchemaFor("autowonder.create_squad");
        assertTrue(properties(output).keySet().containsAll(List.of("id", "name", "version")));
    }

    @Test
    void setAgentDefaultSdlcPreservesExistingConfigAndSetsSdlcId() {
        AgentVO agent = new AgentVO();
        agent.setId(10L);
        agent.setRoleName("开发");
        agent.setRoleCode("DEV");
        agent.setBusinessBackground("soul content");
        agent.setResponsibilities("agent content");
        when(agentService.get(10L, WORKSPACE_ID)).thenReturn(agent);
        AgentVersionVO versionVO = new AgentVersionVO();
        versionVO.setId(200L);
        versionVO.setAgentId(10L);
        versionVO.setSdlcId(40103L);
        when(agentService.editConfig(eq(10L), any(UpdateConfigRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(versionVO);

        Object result = call(principal, "autowonder.set_agent_default_sdlc",
                Map.of("agentId", 10L, "sdlcId", 40103L));

        assertTrue(result instanceof Map<?, ?>);
        Map<?, ?> map = (Map<?, ?>) result;
        assertEquals(10L, map.get("agentId"));
        assertEquals(200L, map.get("editingVersionId"));
        assertEquals(40103L, map.get("sdlcId"));
        verify(agentService).editConfig(eq(10L), argThat(req ->
                "开发".equals(req.getRoleName())
                        && "DEV".equals(req.getRoleCode())
                        && "soul content".equals(req.getBusinessBackground())
                        && "agent content".equals(req.getResponsibilities())
                        && Long.valueOf(40103L).equals(req.getSdlcId())),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void setAgentDefaultSdlcSchemaRequiresAgentIdAndSdlcId() {
        Map<String, Object> schema = schemaFor("autowonder.set_agent_default_sdlc");
        assertEquals(List.of("workspaceId", "agentId", "sdlcId"), schema.get("required"));
        assertTrue(properties(schema).keySet().containsAll(List.of("agentId", "sdlcId")));
    }

    @Test
    void setAgentDefaultSdlcWithoutPermissionFails() {
        McpAccessTokenService.Principal readOnly = principal(WorkspaceAccessLevel.READ_ONLY);

        BizException ex = assertThrows(BizException.class,
                () -> call(readOnly, "autowonder.set_agent_default_sdlc",
                        Map.of("agentId", 10L, "sdlcId", 40103L)));

        assertEquals("10403", ex.getCode());
        verifyNoInteractions(agentService);
    }

    @Test
    void setAgentDefaultSdlcOutputSchemaExposesExpectedFields() {
        Map<String, Object> output = outputSchemaFor("autowonder.set_agent_default_sdlc");
        assertTrue(properties(output).keySet().containsAll(
                List.of("agentId", "editingVersionId", "sdlcId")));
    }

    @Test
    void setAgentDefaultSdlcDescriptionMentionsReviewAndPublish() {
        McpToolVO tool = toolFor("autowonder.set_agent_default_sdlc");
        assertTrue(tool.getDescription().contains("submit_agent_for_review"));
        assertTrue(tool.getDescription().contains("publish_agent"));
    }

    @Test
    void createSquadAndSetAgentDefaultSdlcAreRegisteredInCatalog() {
        Set<String> names = service.listTools().stream()
                .map(McpToolVO::getName)
                .collect(java.util.stream.Collectors.toSet());
        assertTrue(names.contains("autowonder.create_squad"));
        assertTrue(names.contains("autowonder.set_agent_default_sdlc"));
    }

    private McpAccessTokenService.Principal dispatchPrincipal() {
        return dispatchPrincipal(-321L);
    }

    @Test
    void dispatchCredentialUsesOriginalGenericTransitionForEveryWorkitemStatusTool() {
        for (String tool : List.of("autowonder.transition_workitem",
                "autowonder.pause_workitem", "autowonder.resume_workitem")) {
            call(dispatchPrincipal(), tool, Map.of("id", 55L, "toNodeId", 99L));
        }

        verify(workitemService, times(3)).transition(55L, 99L, WORKSPACE_ID, USER_ID);
    }

    @Test
    void personalCredentialKeepsHumanWorkitemTransition() {
        call(principal, "autowonder.transition_workitem", Map.of("id", 55L, "toNodeId", 99L));

        verify(workitemService).transition(55L, 99L, WORKSPACE_ID, USER_ID);
        verify(workitemService, never()).agentTransition(anyLong(), anyString(), anyLong(), anyLong());
    }

    @Test
    void conversationCredentialUsesOriginalGenericTransition() {
        McpAccessTokenService.Principal conversationPrincipal = new McpAccessTokenService.Principal(
                WORKSPACE_ID, USER_ID, 88L, WorkspaceAccessLevel.READ_WRITE,
                McpAccessTokenService.CredentialType.CONVERSATION);

        call(conversationPrincipal, "autowonder.transition_workitem",
                Map.of("id", 55L, "toNodeId", 99L));

        verify(workitemService).transition(55L, 99L, WORKSPACE_ID, USER_ID);
    }

    private MemoryVO memory(long id, String scope, Long ownerRef) {
        MemoryVO memory = new MemoryVO();
        memory.setId(id);
        memory.setScope(scope);
        memory.setOwnerRef(ownerRef);
        memory.setStatus("ADOPTED");
        return memory;
    }

    private DispatchDO dispatch(long id, long tenantId, long workitemId, long agentId) {
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(id);
        dispatch.setTenantId(tenantId);
        dispatch.setWorkitemId(workitemId);
        dispatch.setAgentId(agentId);
        return dispatch;
    }

    private CategoryVO category(long id, Long parentId, String name) {
        CategoryVO vo = new CategoryVO();
        vo.setId(id);
        vo.setParentId(parentId);
        vo.setName(name);
        vo.setPath(name);
        vo.setVersion(0);
        return vo;
    }

    @Test
    void createSdlcDelegatesToSdlcService() {
        SdlcVO sdlc = new SdlcVO();
        sdlc.setId(3L);
        when(sdlcService.create(any(), eq(100L), eq(7L))).thenReturn(sdlc);

        Object result = call(principal, "autowonder.create_sdlc",
                Map.of("name", "研发流程", "workType", "REQ", "stageTimingEnabled", true));

        assertSame(sdlc, result);
        verify(sdlcService).create(argThat(req -> "研发流程".equals(req.getName()) && req.isStageTimingEnabled()), eq(100L), eq(7L));
    }

    @Test
    void updateSkillCanManagePluginRecords() {
        SkillVO skill = new SkillVO();
        skill.setId(5L);
        skill.setType("PLUGIN");
        when(skillService.update(eq(5L), any(), eq(100L), eq(7L))).thenReturn(skill);

        Object result = call(principal, "autowonder.update_skill",
                Map.of("id", 5L, "type", "PLUGIN", "name", "GitHub"));

        assertSame(skill, result);
        verify(skillService).update(eq(5L), argThat(req -> "PLUGIN".equals(req.getType())), eq(100L), eq(7L));
    }

    @Test
    void listCategoriesDelegatesAndFiltersByKeywordOnNameOrPath() {
        CategoryVO front = category(1L, null, "前端");
        CategoryVO backend = category(2L, null, "后端 → 数据库");
        when(categoryService.list(100L)).thenReturn(List.of(front, backend));

        assertEquals(List.of(front, backend), call(principal, "autowonder.list_categories", Map.of()));
        assertEquals(List.of(front), call(principal, "autowonder.list_categories", Map.of("keyword", "前端")));
        // keyword 命中 path 也要保留该节点
        assertEquals(List.of(backend), call(principal, "autowonder.list_categories", Map.of("keyword", "数据库")));
        assertEquals(List.of(), call(principal, "autowonder.list_categories", Map.of("keyword", "不存在")));
    }

    @Test
    void getCategoryDelegatesAndRequiresId() {
        CategoryVO vo = category(3L, null, "编码");
        when(categoryService.get(3L, 100L)).thenReturn(vo);

        assertSame(vo, call(principal, "autowonder.get_category", Map.of("id", 3L)));

        BizException missing = assertThrows(BizException.class,
                () -> call(principal, "autowonder.get_category", Map.of()));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), missing.getCode());
    }

    @Test
    void createCategoryDelegatesAndRequiresName() {
        BizException missing = assertThrows(BizException.class,
                () -> call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.create_category", Map.of("parentId", 2L)));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), missing.getCode());
        verify(categoryService, never()).create(any(), anyLong(), anyLong());

        CategoryVO vo = category(9L, 2L, "前端");
        when(categoryService.create(any(), eq(100L), eq(7L))).thenReturn(vo);

        assertSame(vo, call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.create_category",
                Map.of("name", "前端", "parentId", 2L, "description", "页面开发")));

        verify(categoryService).create(argThat(req -> "前端".equals(req.getName())
                && Long.valueOf(2L).equals(req.getParentId())
                && "页面开发".equals(req.getDescription())), eq(100L), eq(7L));
    }

    @Test
    void updateCategoryMapsOnlyPresentFields() {
        CategoryVO vo = category(4L, null, "新名");
        when(categoryService.update(eq(4L), any(), eq(100L), eq(7L))).thenReturn(vo);

        assertSame(vo, call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.update_category", Map.of("id", 4L, "name", "新名")));

        verify(categoryService).update(eq(4L), argThat(req -> req.isNamePresent()
                && "新名".equals(req.getName())
                && !req.isParentIdPresent() && !req.isDescriptionPresent()),
                eq(100L), eq(7L));
    }

    @Test
    void updateCategoryTreatsExplicitNullParentAsMoveToRoot() {
        when(categoryService.update(eq(4L), any(), eq(100L), eq(7L))).thenReturn(category(4L, null, "编码"));

        Map<String, Object> moveToRoot = new HashMap<>();
        moveToRoot.put("id", 4L);
        moveToRoot.put("parentId", null);

        call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.update_category", moveToRoot);

        verify(categoryService).update(eq(4L), argThat(req -> req.isParentIdPresent()
                && req.getParentId() == null && !req.isNamePresent()), eq(100L), eq(7L));
    }

    @Test
    void deleteCategoryDelegatesAndReturnsDeletedFlag() {
        assertEquals(Map.of("deleted", true),
                call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.delete_category", Map.of("id", 4L)));

        verify(categoryService).delete(4L, 100L, 7L);
    }

    @Test
    void setSkillCategoryRequiresExplicitCategoryIdArgument() {
        BizException missing = assertThrows(BizException.class,
                () -> call(principal, "autowonder.set_skill_category", Map.of("skillId", 5L)));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), missing.getCode());
        verify(categoryService, never()).setSkillCategory(anyLong(), any(), anyLong(), anyLong());
    }

    @Test
    void setSkillCategoryTagsWithNumberAndClearsWithExplicitNull() {
        when(categoryService.setSkillCategory(5L, 9L, 100L, 7L)).thenReturn(9L);

        assertEquals(Map.of("categoryId", 9L),
                call(principal, "autowonder.set_skill_category", Map.of("skillId", 5L, "categoryId", 9L)));

        when(categoryService.setSkillCategory(5L, null, 100L, 7L)).thenReturn(null);
        Map<String, Object> clear = new HashMap<>();
        clear.put("skillId", 5L);
        clear.put("categoryId", null);

        // 取消打标返回的 categoryId 是 null，结果体也必须允许 null 值
        assertEquals(java.util.Collections.singletonMap("categoryId", null),
                call(principal, "autowonder.set_skill_category", clear));

        verify(categoryService).setSkillCategory(5L, 9L, 100L, 7L);
        verify(categoryService).setSkillCategory(5L, null, 100L, 7L);
    }

    @Test
    void batchSetSkillCategoryDelegatesWithNullableCategoryAndPerItemResults() {
        BatchSkillCategoryResultVO ok = new BatchSkillCategoryResultVO();
        ok.setSkillId(5L);
        ok.setSuccess(true);
        ok.setMessage("已设置分类");
        BatchSkillCategoryResultVO failed = new BatchSkillCategoryResultVO();
        failed.setSkillId(6L);
        failed.setSuccess(false);
        failed.setMessage("技能不存在");
        when(categoryService.batchSetSkillCategory(List.of(5L, 6L), 9L, 100L, 7L))
                .thenReturn(List.of(ok, failed));

        assertEquals(List.of(ok, failed), call(principal, "autowonder.batch_set_skill_category",
                Map.of("skillIds", List.of(5L, 6L), "categoryId", 9L)));

        Map<String, Object> clearAll = new HashMap<>();
        clearAll.put("skillIds", List.of(5L));
        clearAll.put("categoryId", null);
        when(categoryService.batchSetSkillCategory(List.of(5L), null, 100L, 7L)).thenReturn(List.of(ok));

        assertEquals(List.of(ok), call(principal, "autowonder.batch_set_skill_category", clearAll));

        BizException missing = assertThrows(BizException.class,
                () -> call(principal, "autowonder.batch_set_skill_category", Map.of("skillIds", List.of(5L))));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), missing.getCode());
    }

    @Test
    void categoryMaintenanceRejectsEditorsButTaggingRemainsAllowed() {
        var editor = principal(WorkspaceAccessLevel.READ_WRITE);
        for (String tool : List.of("autowonder.create_category", "autowonder.update_category", "autowonder.delete_category")) {
            BizException ex = assertThrows(BizException.class,
                    () -> call(editor, tool, Map.of("id", 1L, "name", "test")));
            assertEquals("10403", ex.getCode());
        }
        call(editor, "autowonder.set_skill_category", Map.of("skillId", 1L, "categoryId", 2L));
        verify(categoryService).setSkillCategory(1L, 2L, 100L, 7L);
    }

    @Test
    void categoryToolsRejectInvalidIdsBeforeCallingService() {
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        for (Object id : List.of(10000.9, new java.math.BigInteger("9223372036854775808"), "10000", true, 0L, -1L)) {
            assertThrows(BizException.class, () -> call(admin, "autowonder.set_skill_category", Map.of("skillId", 1L, "categoryId", id)));
            assertThrows(BizException.class, () -> call(admin, "autowonder.batch_set_skill_category", Map.of("skillIds", List.of(id), "categoryId", 2L)));
            assertThrows(BizException.class, () -> call(admin, "autowonder.create_category", Map.of("name", "test", "parentId", id)));
            assertThrows(BizException.class, () -> call(admin, "autowonder.update_category", Map.of("id", 1L, "parentId", id)));
            assertThrows(BizException.class, () -> call(admin, "autowonder.delete_category", Map.of("id", id)));
        }
        verifyNoInteractions(categoryService);
    }

    @Test
    void categoryMaintenanceAndTaggingToolsRequireReadWrite() {
        McpAccessTokenService.Principal readOnly = principal(WorkspaceAccessLevel.READ_ONLY);

        for (String tool : List.of("autowonder.create_category", "autowonder.update_category",
                "autowonder.delete_category", "autowonder.set_skill_category",
                "autowonder.batch_set_skill_category")) {
            BizException ex = assertThrows(BizException.class,
                    () -> call(readOnly, tool, Map.of("id", 1L, "name", "x", "skillId", 1L,
                            "skillIds", List.of(1L), "categoryId", 1L)),
                    tool + " 必须拒绝 READ_ONLY 调用");
            assertEquals("10403", ex.getCode(), tool);
        }

        // 查询类分类工具对只读成员保持可用
        when(categoryService.list(100L)).thenReturn(List.of(category(1L, null, "编码")));
        assertEquals(1, ((List<?>) call(readOnly, "autowonder.list_categories", Map.of())).size());
        when(categoryService.get(1L, 100L)).thenReturn(category(1L, null, "编码"));
        assertNotNull(call(readOnly, "autowonder.get_category", Map.of("id", 1L)));
    }

    @Test
    void listSkillsForwardsCategoryFiltersWithDefaults() {
        SkillVO skill = new SkillVO();
        skill.setId(4L);
        when(skillService.list(100L, "SKILL", 3L, false, true, 1, 20)).thenReturn(List.of(skill));

        assertEquals(List.of(skill), call(principal, "autowonder.list_skills",
                Map.of("type", "SKILL", "categoryId", 3L, "includeDescendants", false,
                        "uncategorized", true, "page", 1, "size", 20)));
        verify(skillService).list(100L, "SKILL", 3L, false, true, 1, 20);

        // 不传分类参数时保持既有调用契约（includeDescendants 默认 true、uncategorized 默认 false）
        when(skillService.list(100L, null, null, true, false, 1, 20)).thenReturn(List.of());
        assertEquals(List.of(), call(principal, "autowonder.list_skills", Map.of()));
        verify(skillService).list(100L, null, null, true, false, 1, 20);
    }

    @Test
    void categoryToolSchemasExposeRequiredKeysAndNullableCategoryId() {
        Map<String, Object> setSchema = schemaFor("autowonder.set_skill_category");
        assertTrue(((List<?>) setSchema.get("required")).containsAll(List.of("skillId", "categoryId")));
        assertEquals("integer", property(setSchema, "skillId").get("type"));
        // 声明 integer 的同时必须允许 null：显式 null 是唯一合法的取消打标方式
        assertEquals(List.of("integer", "null"), property(setSchema, "categoryId").get("type"));

        Map<String, Object> batchSchema = schemaFor("autowonder.batch_set_skill_category");
        assertTrue(((List<?>) batchSchema.get("required")).containsAll(List.of("skillIds", "categoryId")));
        assertEquals(List.of("integer", "null"), property(batchSchema, "categoryId").get("type"));

        for (String tool : List.of("autowonder.get_category", "autowonder.update_category",
                "autowonder.delete_category")) {
            assertTrue(((List<?>) schemaFor(tool).get("required")).contains("id"), tool);
        }
        assertFalse(((List<?>) schemaFor("autowonder.create_category").get("required")).contains("parentId"),
                "parentId 可省略表示顶级分类");
        assertTrue(((List<?>) schemaFor("autowonder.create_category").get("required")).contains("name"));
        assertEquals(List.of("integer", "null"),
                property(schemaFor("autowonder.update_category"), "parentId").get("type"),
                "parentId 显式 null 表示移动到顶级分类");
    }

    @Test
    void createWorkitemWithoutPermissionFails() {
        McpAccessTokenService.Principal readOnly =
                principal(WorkspaceAccessLevel.READ_ONLY);

        BizException ex = assertThrows(BizException.class,
                () -> call(readOnly, "autowonder.create_workitem",
                        Map.of("workType", "REQ")));

        assertEquals("10403", ex.getCode());
        verifyNoInteractions(workitemService);
    }

    @Test
    void installPlatformSkillIsIdempotentOnDuplicate() {
        when(skillService.create(any(), eq(100L), eq(7L)))
                .thenThrow(new BizException(com.aliyun.autowonder.common.error.ErrorCode.SKILL_DUPLICATE_NAME));
        SkillVO existing = new SkillVO();
        existing.setId(5L);
        existing.setName("AutoWonder Workitem Operator");
        // 首次预查为空（并发窗口内暂未可见），创建撞唯一键后再查即命中已存在记录
        when(skillService.findByTypeAndName(100L, "SKILL", "AutoWonder Workitem Operator"))
                .thenReturn(null, existing);

        Object result = call(principal, "autowonder.install_platform_skill",
                Map.of("skillId", "autowonder-workitem-operator"));

        assertSame(existing, result);
    }

    @Test
    void unknownToolFails() {
        BizException ex = assertThrows(BizException.class,
                () -> call(principal, "missing", Map.of()));
        assertEquals("27002", ex.getCode());
    }

    @Test
    void deleteAgentSchemaDeclaresIdOnly() {
        Map<String, Object> schema = schemaFor("autowonder.delete_agent");
        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
        assertTrue(properties.containsKey("id"));
        assertEquals(List.of("workspaceId", "id"), schema.get("required"));
    }

    @Test
    void deleteAgentDeletesWhenPermitted() {

        Object result = call(principal, "autowonder.delete_agent", Map.of("id", 5L));

        assertEquals(Map.of("deleted", true), result);
        verify(agentService).delete(5L, 100L, 7L);
    }

    @Test
    void deleteAgentWithoutPermissionFails() {
        McpAccessTokenService.Principal readOnly =
                principal(WorkspaceAccessLevel.READ_ONLY);

        BizException ex = assertThrows(BizException.class,
                () -> call(readOnly, "autowonder.delete_agent",
                        Map.of("id", 5L)));

        assertEquals("10403", ex.getCode());
        verifyNoInteractions(agentService);
    }

    @Test
    void submitAgentForReviewDelegatesToAgentService() {
        AgentVO submitted = new AgentVO();
        submitted.setId(10L);
        submitted.setStatus("PENDING_REVIEW");
        when(agentService.submit(10L, 100L, 7L)).thenReturn(submitted);

        Object result = call(principal, "autowonder.submit_agent_for_review",
                Map.of("id", 10L));

        assertSame(submitted, result);
        verify(agentService).submit(10L, 100L, 7L);
    }

    @Test
    void submitAgentForReviewSchemaDeclaresIdAndOptionalComment() {
        Map<String, Object> schema = schemaFor("autowonder.submit_agent_for_review");
        assertEquals(List.of("workspaceId", "id"), schema.get("required"));
        assertTrue(properties(schema).keySet().containsAll(List.of("id", "comment")));
    }

    @Test
    void publishAgentDelegatesToAgentServiceApprove() {
        AgentVO published = new AgentVO();
        published.setId(10L);
        published.setStatus("ONLINE");
        when(agentService.approve(10L, 100L, 7L, null)).thenReturn(published);

        Object result = call(principal, "autowonder.publish_agent",
                Map.of("id", 10L));

        assertSame(published, result);
        verify(agentService).approve(10L, 100L, 7L, null);
    }

    @Test
    void publishAgentSchemaDeclaresOnlyIdRequired() {
        Map<String, Object> schema = schemaFor("autowonder.publish_agent");
        assertEquals(List.of("workspaceId", "id"), schema.get("required"));
        assertTrue(properties(schema).containsKey("id"));
    }

    @Test
    void getAgentVersionStatusReturnsAgentAndVersions() {
        AgentVO agent = new AgentVO();
        agent.setId(10L);
        agent.setStatus("ONLINE");
        AgentVersionSummaryVO v1 = new AgentVersionSummaryVO();
        AgentVersionSummaryVO v2 = new AgentVersionSummaryVO();
        when(agentService.get(10L, WORKSPACE_ID)).thenReturn(agent);
        when(agentService.listVersions(10L, WORKSPACE_ID)).thenReturn(List.of(v1, v2));

        Object result = call(principal, "autowonder.get_agent_version_status",
                Map.of("id", 10L));

        assertTrue(result instanceof Map<?, ?>);
        Map<?, ?> map = (Map<?, ?>) result;
        assertSame(agent, map.get("agent"));
        assertEquals(List.of(v1, v2), map.get("versions"));
        verify(agentService).get(10L, WORKSPACE_ID);
        verify(agentService).listVersions(10L, WORKSPACE_ID);
    }

    @Test
    void getAgentCannotReturnAnotherWorkspacesAgent() {
        when(agentService.get(10L, WORKSPACE_ID)).thenThrow(new BizException(ErrorCode.AGENT_NOT_FOUND));

        BizException error = assertThrows(BizException.class,
                () -> call(principal, "autowonder.get_agent", Map.of("id", 10L)));

        assertEquals("14001", error.getCode());
        verify(agentService).get(10L, WORKSPACE_ID);
        verifyNoMoreInteractions(agentService);
    }

    @Test
    void getAgentVersionStatusCannotEnumerateAnotherWorkspacesAgent() {
        when(agentService.get(10L, WORKSPACE_ID)).thenThrow(new BizException(ErrorCode.AGENT_NOT_FOUND));

        BizException error = assertThrows(BizException.class,
                () -> call(principal, "autowonder.get_agent_version_status", Map.of("id", 10L)));

        assertEquals("14001", error.getCode());
        verify(agentService, never()).listVersions(anyLong(), anyLong());
    }

    @Test
    void getAgentVersionReturnsFullEditingVersion() {
        AgentVersionVO version = new AgentVersionVO();
        version.setAgentId(10L);
        version.setVersionNo(6);
        when(agentService.getVersion(10L, 6, WORKSPACE_ID)).thenReturn(version);

        Object result = call(principal, "autowonder.get_agent_version",
                Map.of("agentId", 10L, "versionNo", 6));

        assertSame(version, result);
        verify(agentService).getVersion(10L, 6, WORKSPACE_ID);
    }

    @Test
    void updateAgentConfigMapsMarkdownAndSdlcToExistingService() {
        AgentVersionVO version = new AgentVersionVO();
        version.setAgentId(10L);
        when(agentService.editConfig(eq(10L), any(UpdateConfigRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(version);

        Object result = call(principal, "autowonder.update_agent_config", Map.of(
                "agentId", 10L,
                "roleName", "Terraform engineer",
                "roleCode", "jarvis-terraform",
                "soulMd", "SOUL",
                "agentMd", "AGENT",
                "sdlcId", 88L,
                "evolutionMode", "MANUAL"));

        assertSame(version, result);
        verify(agentService).editConfig(eq(10L), argThat(request ->
                        "Terraform engineer".equals(request.getRoleName())
                                && "jarvis-terraform".equals(request.getRoleCode())
                                && "SOUL".equals(request.getBusinessBackground())
                                && "AGENT".equals(request.getResponsibilities())
                                && Long.valueOf(88L).equals(request.getSdlcId())
                                && "MANUAL".equals(request.getEvolutionMode())
                                && request.getProvidedFields() != null
                                && request.getProvidedFields().containsAll(java.util.Set.of(
                                        "roleName", "roleCode", "businessBackground",
                                        "responsibilities", "sdlcId", "evolutionMode"))),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void agentVersionMcpSchemasExposeConfigAndExactBindings() {
        Map<String, Object> getInput = schemaFor("autowonder.get_agent_version");
        assertEquals(List.of("workspaceId", "agentId", "versionNo"), getInput.get("required"));

        Map<String, Object> updateInput = properties(schemaFor("autowonder.update_agent_config"));
        assertTrue(updateInput.keySet().containsAll(List.of(
                "agentId", "roleName", "roleCode", "soulMd", "agentMd", "sdlcId", "evolutionMode")));

        Map<String, Object> output = properties(outputSchemaFor("autowonder.get_agent_version"));
        assertTrue(output.keySet().containsAll(List.of(
                "agentId", "versionNo", "status", "sdlcId", "repoPerms", "skills", "memoryRefs")));
        assertEquals("array", output.get("repoPerms") instanceof Map<?, ?> repoPerms
                ? repoPerms.get("type") : null);

        Map<String, Object> skillItem = properties(itemSchema(property(
                outputSchemaFor("autowonder.get_agent_version"), "skills")));
        assertTrue(skillItem.keySet().containsAll(List.of("skillId", "skillName")));
        assertNullableField(skillItem, "skillName", "string");

        Map<String, Object> repoPermItem = properties(itemSchema(property(
                outputSchemaFor("autowonder.get_agent_version"), "repoPerms")));
        assertTrue(repoPermItem.keySet().containsAll(List.of("repoId", "repoName", "permLevel")));
        assertNullableField(repoPermItem, "repoName", "string");
    }

    @Test
    void getAgentVersionStatusOutputSchemaExposesAgentAndVersions() {
        Map<String, Object> output = outputSchemaFor("autowonder.get_agent_version_status");
        assertTrue(properties(output).keySet().containsAll(List.of("agent", "versions")));
        Map<String, Object> versions = property(output, "versions");
        assertEquals("array", versions.get("type"));
    }

    @Test
    void agentLifecycleToolsAreRegisteredInCatalog() {
        Set<String> names = service.listTools().stream()
                .map(McpToolVO::getName)
                .collect(java.util.stream.Collectors.toSet());
        assertTrue(names.contains("autowonder.submit_agent_for_review"));
        assertTrue(names.contains("autowonder.publish_agent"));
        assertTrue(names.contains("autowonder.get_agent_version"));
        assertTrue(names.contains("autowonder.update_agent_config"));
        assertTrue(names.contains("autowonder.get_agent_version_status"));
        assertTrue(names.contains("autowonder.unbind_agent_repos"));
        assertTrue(names.contains("autowonder.unbind_agent_skills"));
        assertTrue(names.contains("autowonder.unbind_agent_memories"));
    }

    @Test
    void agentIdentityInputSchemasExposeSoulAndAgentMarkdownOnly() {
        for (String toolName : List.of("autowonder.create_agent", "autowonder.update_agent")) {
            Map<String, Object> inputProperties = properties(schemaFor(toolName));

            assertTrue(inputProperties.containsKey("soulMd"), toolName);
            assertTrue(inputProperties.containsKey("agentMd"), toolName);
            assertFalse(inputProperties.containsKey("businessBackground"), toolName);
            assertFalse(inputProperties.containsKey("responsibilities"), toolName);
        }
        // create_agent always writes content; update_agent follows the receiver's null-clears contract.
        Map<String, Object> createProperties = properties(schemaFor("autowonder.create_agent"));
        assertSchemaProperty(createProperties, "soulMd", "string",
                "SOUL.md Markdown content for the digital worker.");
        assertSchemaProperty(createProperties, "agentMd", "string",
                "AGENT.md Markdown content for the digital worker.");

        Map<String, Object> createSchema = schemaFor("autowonder.create_agent");
        assertEquals(List.of("MANUAL", "ASSISTED", "AUTO_PROPOSAL"),
                property(createSchema, "evolutionMode").get("enum"));
        assertEquals("array", property(createSchema, "skillIds").get("type"));
        assertEquals("integer", itemType(property(createSchema, "skillIds")));
        assertEquals("array", property(createSchema, "environmentVariableIds").get("type"));
        assertEquals("integer", itemType(property(createSchema, "environmentVariableIds")));
        Map<String, Object> repoPermsProperty = property(createSchema, "repoPerms");
        assertEquals("array", repoPermsProperty.get("type"));
        Map<String, Object> repoPermItem = arrayItemSchema(repoPermsProperty);
        assertEquals(List.of("repoId"), repoPermItem.get("required"));
        assertEquals("integer", property(repoPermItem, "repoId").get("type"));
        assertEquals(List.of("READ", "WRITE", "ADMIN"), property(repoPermItem, "permLevel").get("enum"));
        assertEquals("array", property(repoPermItem, "allowedBranchPatterns").get("type"));
        assertEquals("string", itemType(property(repoPermItem, "allowedBranchPatterns")));

        Map<String, Object> updateSchema = schemaFor("autowonder.update_agent");
        assertTrue(declaresNullType(property(updateSchema, "soulMd")));
        assertTrue(declaresNullType(property(updateSchema, "agentMd")));
        assertEquals("SOUL.md Markdown content for the digital worker; pass null to clear it.",
                property(updateSchema, "soulMd").get("description"));
        assertEquals("AGENT.md Markdown content for the digital worker; pass null to clear it.",
                property(updateSchema, "agentMd").get("description"));
    }

    @Test
    void createAgentMapsSoulAndAgentMarkdownToStableRequestFields() {
        call(principal, "autowonder.create_agent", Map.of(
                "name", "Writer", "soulMd", "new soul", "agentMd", "new agent"));

        verify(agentService).create(argThat(request ->
                        "new soul".equals(request.getBusinessBackground())
                                && "new agent".equals(request.getResponsibilities())),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void createAgentMapsInitialBindingArgumentsToRequest() {
        java.util.Map<String, Object> repoPerm = new java.util.LinkedHashMap<>();
        repoPerm.put("repoId", 11);
        repoPerm.put("permLevel", "WRITE");
        repoPerm.put("allowedBranchPatterns", List.of("master", "release/*"));

        call(principal, "autowonder.create_agent", Map.of(
                "name", "Writer",
                "evolutionMode", "AUTO_PROPOSAL",
                "repoPerms", List.of(repoPerm),
                "skillIds", List.of(3, 5),
                "environmentVariableIds", List.of(9)));

        verify(agentService).create(argThat(request ->
                        "AUTO_PROPOSAL".equals(request.getEvolutionMode())
                                && request.getRepoPerms() != null
                                && request.getRepoPerms().size() == 1
                                && Long.valueOf(11L).equals(request.getRepoPerms().get(0).getRepoId())
                                && "WRITE".equals(request.getRepoPerms().get(0).getPermLevel())
                                && List.of("master", "release/*").equals(
                                        request.getRepoPerms().get(0).getAllowedBranchPatterns())
                                && List.of(3L, 5L).equals(request.getSkillIds())
                                && List.of(9L).equals(request.getEnvironmentVariableIds())),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void updateAgentMapsSoulAndAgentMarkdownToStableRequestFields() {
        call(principal, "autowonder.update_agent", Map.of(
                "id", 12L, "roleName", "Writer", "roleCode", "writer",
                "soulMd", "new soul", "agentMd", "new agent"));

        verify(agentService).updateAgent(argThat(request ->
                        request.getId() == 12L
                                && "new soul".equals(request.getBusinessBackground())
                                && "new agent".equals(request.getResponsibilities())),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void createAndUpdateAgentAcceptHiddenLegacyIdentityArguments() {
        call(principal, "autowonder.create_agent", Map.of(
                "name", "Writer", "businessBackground", "legacy soul",
                "responsibilities", "legacy agent"));
        call(principal, "autowonder.update_agent", Map.of(
                "id", 12L, "roleName", "Writer", "roleCode", "writer",
                "businessBackground", "legacy soul",
                "responsibilities", "legacy agent"));

        verify(agentService).create(argThat(request ->
                        "legacy soul".equals(request.getBusinessBackground())
                                && "legacy agent".equals(request.getResponsibilities())),
                eq(WORKSPACE_ID), eq(USER_ID));
        verify(agentService).updateAgent(argThat(request ->
                        "legacy soul".equals(request.getBusinessBackground())
                                && "legacy agent".equals(request.getResponsibilities())),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void newAgentIdentityArgumentsOverrideLegacyArguments() {
        call(principal, "autowonder.create_agent", Map.of(
                "name", "Writer", "businessBackground", "legacy soul",
                "responsibilities", "legacy agent", "soulMd", "new soul", "agentMd", "new agent"));
        call(principal, "autowonder.update_agent", Map.of(
                "id", 12L, "roleName", "Writer", "roleCode", "writer",
                "businessBackground", "legacy soul",
                "responsibilities", "legacy agent", "soulMd", "new soul", "agentMd", "new agent"));

        verify(agentService).create(argThat(request ->
                        "new soul".equals(request.getBusinessBackground())
                                && "new agent".equals(request.getResponsibilities())),
                eq(WORKSPACE_ID), eq(USER_ID));
        verify(agentService).updateAgent(argThat(request ->
                        "new soul".equals(request.getBusinessBackground())
                                && "new agent".equals(request.getResponsibilities())),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void nullNewAgentIdentityArgumentsOverrideLegacyArguments() {
        Map<String, Object> createArgs = new java.util.LinkedHashMap<>();
        createArgs.put("name", "Writer");
        createArgs.put("businessBackground", "legacy soul");
        createArgs.put("responsibilities", "legacy agent");
        createArgs.put("soulMd", null);
        createArgs.put("agentMd", "new agent");
        call(principal, "autowonder.create_agent", createArgs);

        Map<String, Object> updateArgs = new java.util.LinkedHashMap<>();
        updateArgs.put("id", 12L);
        updateArgs.put("roleName", "Writer");
        updateArgs.put("roleCode", "writer");
        updateArgs.put("businessBackground", "legacy soul");
        updateArgs.put("responsibilities", "legacy agent");
        updateArgs.put("soulMd", "new soul");
        updateArgs.put("agentMd", null);
        call(principal, "autowonder.update_agent", updateArgs);

        verify(agentService).create(argThat(request ->
                        request.getBusinessBackground() == null
                                && "new agent".equals(request.getResponsibilities())),
                eq(WORKSPACE_ID), eq(USER_ID));
        verify(agentService).updateAgent(argThat(request ->
                        "new soul".equals(request.getBusinessBackground())
                                && request.getResponsibilities() == null),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void updateAgentConfigOnlyMarksProvidedFieldsForPartialUpdates() {
        call(principal, "autowonder.update_agent_config", Map.of(
                "agentId", 10L,
                "roleName", "Writer",
                "roleCode", "writer",
                "agentMd", "AGENT only"));

        verify(agentService).editConfig(eq(10L), argThat(request ->
                        "AGENT only".equals(request.getResponsibilities())
                                && request.getProvidedFields() != null
                                && request.getProvidedFields().equals(java.util.Set.of(
                                        "roleName", "roleCode", "responsibilities"))),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void updateAgentMarksExplicitNullFieldsAsProvidedAndSkipsOmittedOnes() {
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("id", 12L);
        args.put("roleName", "Writer");
        args.put("roleCode", "writer");
        args.put("soulMd", null);
        call(principal, "autowonder.update_agent", args);

        verify(agentService).updateAgent(argThat(request ->
                        request.getBusinessBackground() == null
                                && request.getProvidedFields() != null
                                && request.getProvidedFields().contains("businessBackground")
                                && request.getProvidedFields().contains("roleName")
                                && request.getProvidedFields().contains("roleCode")
                                && !request.getProvidedFields().contains("responsibilities")),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void agentUpdateToolDescriptionsExplainPartialUpdateSemantics() {
        for (String toolName : List.of("autowonder.update_agent", "autowonder.update_agent_config")) {
            String description = toolFor(toolName).getDescription();
            assertTrue(description.contains("omit"), toolName);
            assertTrue(description.contains("keep its current value"), toolName);
            assertTrue(description.contains("pass null to clear"), toolName);
        }
    }

    @Test
    void agentEditToolsRequireRoleIdentityAndExplainReadBackfill() {
        for (String toolName : List.of("autowonder.update_agent", "autowonder.update_agent_config")) {
            String description = toolFor(toolName).getDescription();
            assertTrue(description.contains("get_agent"), toolName);
            assertTrue(description.contains("get_agent_version"), toolName);
            assertTrue(description.contains("required"), toolName);
            assertTrue(description.contains("send") && description.contains("back"), toolName);
        }

        Map<String, Object> configSchema = schemaFor("autowonder.update_agent_config");
        assertEquals(List.of("workspaceId", "agentId", "roleName", "roleCode"),
                configSchema.get("required"));
        assertFalse(declaresNullType(property(configSchema, "roleName")));
        assertFalse(declaresNullType(property(configSchema, "roleCode")));

        Map<String, Object> agentSchema = schemaFor("autowonder.update_agent");
        assertEquals(List.of("workspaceId", "id"), agentSchema.get("required"));
        assertEquals(List.of(Map.of("required", List.of("roleName", "roleCode")),
                        Map.of("required", List.of("lifecycleAction"))),
                agentSchema.get("oneOf"));
    }

    @Test
    void agentEditToolsRejectMissingOrBlankRoleIdentityWithLocalizedPrompt() {
        Map<String, Object> missingRoleCode = new java.util.LinkedHashMap<>();
        missingRoleCode.put("agentId", 10L);
        missingRoleCode.put("roleName", "Writer");
        BizException missing = assertThrows(BizException.class,
                () -> call(principal, "autowonder.update_agent_config", missingRoleCode));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), missing.getCode());
        assertEquals("Editing a digital worker requires a non-blank roleCode", missing.getMessage());
        verify(agentService, never()).editConfig(anyLong(), any(UpdateConfigRequest.class),
                anyLong(), anyLong());

        Map<String, Object> blankRoleName = new java.util.LinkedHashMap<>();
        blankRoleName.put("agentId", 10L);
        blankRoleName.put("roleName", "   ");
        blankRoleName.put("roleCode", "writer");
        BizException blank = assertThrows(BizException.class,
                () -> call(principal, "autowonder.update_agent_config", blankRoleName));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), blank.getCode());

        org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.CHINA);
        try {
            assertEquals("编辑数字人时 roleName 为必填，请先读取数字人详情并回填现有角色信息",
                    com.aliyun.autowonder.common.result.Result.fail(blank).getMessage());
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        }
        org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
        try {
            assertEquals("roleName is required when editing a digital worker. "
                            + "Read the agent first and send the current role information back",
                    com.aliyun.autowonder.common.result.Result.fail(blank).getMessage());
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        }

        Map<String, Object> updateWithoutRoles = new java.util.LinkedHashMap<>();
        updateWithoutRoles.put("id", 12L);
        updateWithoutRoles.put("soulMd", "SOUL");
        BizException missingOnAgent = assertThrows(BizException.class,
                () -> call(principal, "autowonder.update_agent", updateWithoutRoles));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), missingOnAgent.getCode());
        verify(agentService, never()).updateAgent(
                any(com.aliyun.autowonder.agent.dto.UpdateAgentRequest.class), anyLong(), anyLong());
    }

    @Test
    void agentConfigEditWithBackfilledRoleKeepsUnchangedFieldsOutOfTheUpdate() {
        when(agentService.editConfig(eq(10L), any(UpdateConfigRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(new AgentVersionVO());

        call(principal, "autowonder.update_agent_config", Map.of(
                "agentId", 10L,
                "roleName", "Writer",
                "roleCode", "writer",
                "sdlcId", 88L));

        verify(agentService).editConfig(eq(10L), argThat(request ->
                        "Writer".equals(request.getRoleName())
                                && "writer".equals(request.getRoleCode())
                                && Long.valueOf(88L).equals(request.getSdlcId())
                                && request.getBusinessBackground() == null
                                && request.getResponsibilities() == null
                                && request.getEvolutionMode() == null
                                && request.getProvidedFields().equals(java.util.Set.of(
                                        "roleName", "roleCode", "sdlcId"))),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void agentLifecycleActionStillWorksWithoutRoleIdentity() {
        AgentVO offline = new AgentVO();
        offline.setId(12L);
        when(agentService.offline(12L, WORKSPACE_ID, USER_ID)).thenReturn(offline);

        Object result = call(principal, "autowonder.update_agent",
                Map.of("id", 12L, "lifecycleAction", "offline"));

        assertSame(offline, result);
        verify(agentService).offline(12L, WORKSPACE_ID, USER_ID);
        verify(agentService, never()).updateAgent(
                any(com.aliyun.autowonder.agent.dto.UpdateAgentRequest.class), anyLong(), anyLong());
    }

    @Test
    void workitemToolDescriptionsExposeEnumsDefaultsSideEffectsAndExamples() {
        // create_workitem: enums, default-to-creator, scheduling side effect, and the
        // "create and assign to a digital worker" example.
        McpToolVO create = toolFor("autowonder.create_workitem");
        assertTrue(create.getDescription().contains("REQ"));
        assertTrue(create.getDescription().contains("BUG"));
        assertTrue(create.getDescription().contains("TASK"));
        assertTrue(create.getDescription().contains("assigned to the creator"));
        assertTrue(create.getDescription().contains("scheduling"));
        assertTrue(create.getDescription().contains("\"assigneeType\":\"AGENT\""));
        assertTrue(create.getDescription().contains("\"assigneeRef\":40013"));
        assertFalse(create.getDescription().contains("\"sdlcId\":40014"));
        // SDLC binding is server-resolved; clients must not be steered to pick one.
        assertTrue(create.getDescription().contains("resolved automatically by the server"));
        assertTrue(create.getDescription().contains("do NOT ask the user to choose an SDLC"));
        // create_workitem ordering: create -> upload -> assign
        assertTrue(create.getDescription().contains("upload_workitem_document"));
        assertTrue(create.getDescription().contains("assign_workitem"));
        assertTrue(create.getDescription().contains("correct order"));
        // create_workitem quality guidance: discourage vague requests, require context
        assertTrue(create.getDescription().contains("clarifying questions"));
        assertTrue(create.getDescription().contains("vague one-line request"));
        assertTrue(create.getDescription().contains("acceptance criteria"));
        assertTrue(create.getDescription().contains("non-goals"));
        assertTrue(create.getDescription().contains("constraints"));
        assertTrue(create.getDescription().contains("AGENT assignment"));

        // assign_workitem: agentId semantics, no status change, and the "reassign an
        // existing workitem to a digital worker" example.
        McpToolVO assign = toolFor("autowonder.assign_workitem");
        assertTrue(assign.getDescription().contains("agentId"));
        assertTrue(assign.getDescription().contains("does NOT change the workitem status node"));
        assertTrue(assign.getDescription().contains("\"id\":10042"));
        assertTrue(assign.getDescription().contains("\"assigneeRef\":40013"));
        assertFalse(assign.getDescription().contains("\"sdlcId\""));
        assertFalse(assign.getDescription().contains("optionally sdlcId"));
        assertTrue(assign.getDescription().contains("resolved automatically by the server"));
        assertTrue(assign.getDescription().contains("Do NOT ask the user to choose an SDLC"));
        assertTrue(assign.getDescription().contains("omit sdlcId"));
        // assign_workitem ordering: documents must be uploaded before assign
        assertTrue(assign.getDescription().contains("upload_workitem_document"));
        assertTrue(assign.getDescription().contains("dispatch scheduling"));

        // list_workitems: business query tool, not for enum discovery, page/size defaults.
        McpToolVO list = toolFor("autowonder.list_workitems");
        assertTrue(list.getDescription().contains("business query"));
        assertTrue(list.getDescription().contains("page=1"));
        assertTrue(list.getDescription().contains("size=20"));

        // list_status_templates: returns templates not SDLC, and no longer steers clients
        // to pick an sdlcId via list_sdlcs.
        McpToolVO templates = toolFor("autowonder.list_status_templates");
        assertTrue(templates.getDescription().contains("NOT SDLC"));
        assertFalse(templates.getDescription().contains("list_sdlcs"));
        assertTrue(templates.getDescription().contains("auto-resolves the correct SDLC"));
    }

    @Test
    void workitemToolPropertiesExposePerFieldDescriptions() {
        // create_workitem per-field descriptions cover the enum and agent/user id split.
        Map<String, Object> createWorkType = property(schemaFor("autowonder.create_workitem"), "workType");
        assertNotNull(createWorkType.get("description"));
        assertTrue(((String) createWorkType.get("description")).contains("REQ"));
        Map<String, Object> createAssigneeRef = property(schemaFor("autowonder.create_workitem"), "assigneeRef");
        assertNotNull(createAssigneeRef.get("description"));
        assertTrue(((String) createAssigneeRef.get("description")).contains("agentId"));
        assertTrue(((String) createAssigneeRef.get("description")).contains("userId"));
        // create_workitem contentMd field: quality guidance for executable workitems
        Map<String, Object> createContentMd = property(schemaFor("autowonder.create_workitem"), "contentMd");
        assertNotNull(createContentMd.get("description"));
        assertTrue(((String) createContentMd.get("description")).contains("background/problem"));
        assertTrue(((String) createContentMd.get("description")).contains("acceptance criteria"));
        assertTrue(((String) createContentMd.get("description")).contains("boundaries"));
        assertTrue(((String) createContentMd.get("description")).contains("ask the user"));

        // assign_workitem assigneeRef spells out agentId/userId.
        Map<String, Object> assignAssigneeRef = property(schemaFor("autowonder.assign_workitem"), "assigneeRef");
        assertNotNull(assignAssigneeRef.get("description"));
        assertTrue(((String) assignAssigneeRef.get("description")).contains("agentId"));
        Map<String, Object> assignSdlcId = property(schemaFor("autowonder.assign_workitem"), "sdlcId");
        assertNotNull(assignSdlcId.get("description"));
        assertTrue(((String) assignSdlcId.get("description")).contains("explicitly specifies"));
        assertTrue(properties(schemaFor("autowonder.create_workitem")).containsKey("sdlcId"));

        // list_workitems and list_status_templates expose per-field descriptions.
        assertNotNull(property(schemaFor("autowonder.list_workitems"), "workType").get("description"));
        Map<String, Object> tmplWorkType = property(schemaFor("autowonder.list_status_templates"), "workType");
        assertNotNull(tmplWorkType.get("description"));
        assertTrue(((String) tmplWorkType.get("description")).contains("REQ"));
    }

    @Test
    void executorConcurrencyMcpToolsDeclareAndEnforceTheWidenedRange() {
        assertEquals("Optional concurrency from 1 to 9999; defaults to 10.",
                property(property(schemaFor("autowonder.create_managed_executor"), "config"),
                        "maxConcurrentDispatches").get("description"));
        String launchDescription = "Optional. Integer from 1 to 9999. Defaults to 10 on create; omitted updates preserve the current value. Use the new launch command to apply.";
        assertEquals(launchDescription,
                property(schemaFor("autowonder.create_executor"), "maxConcurrentDispatches").get("description"));
        assertEquals(launchDescription,
                property(schemaFor("autowonder.update_executor_launch_config"), "maxConcurrentDispatches").get("description"));

        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorService.create(eq(5L), any(CreateExecutorRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(issued(9L, 5L, "dev-machine-01", "awexec_plain"));
        call(admin, "autowonder.create_executor", Map.of("agentId", 5L, "name", "dev-machine-01",
                "clientKind", "QODER_CLI", "maxConcurrentDispatches", 9999));
        ArgumentCaptor<CreateExecutorRequest> createdCaptor = ArgumentCaptor.forClass(CreateExecutorRequest.class);
        verify(executorService).create(eq(5L), createdCaptor.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals(9999, createdCaptor.getValue().getMaxConcurrentDispatches());

        ExecutorLaunchConfigVO saved = storedConfig(4, "lite", "provider-local", "low", "400000");
        when(executorLaunchConfigService.updateConfig(eq(9L), eq(WORKSPACE_ID),
                any(UpdateExecutorLaunchConfigRequest.class), eq(USER_ID))).thenReturn(saved);
        call(admin, "autowonder.update_executor_launch_config", Map.of("id", 9L, "version", 3,
                "maxConcurrentDispatches", 9999));
        ArgumentCaptor<UpdateExecutorLaunchConfigRequest> updateCaptor =
                ArgumentCaptor.forClass(UpdateExecutorLaunchConfigRequest.class);
        verify(executorLaunchConfigService).updateConfig(eq(9L), eq(WORKSPACE_ID), updateCaptor.capture(), eq(USER_ID));
        assertEquals(9999, updateCaptor.getValue().getMaxConcurrentDispatches());

        var management = mock(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.class);
        ReflectionTestUtils.setField(service, "runtimeManagement", management);
        var actor = new com.aliyun.autowonder.runtimeinstance.RuntimeInstanceService.AuthenticatedPrincipal(
                WORKSPACE_ID, WORKSPACE_ID);
        when(management.createBinding(eq(actor), eq(91L), eq(USER_ID), any())).thenReturn(Map.of("executorId", "92"));
        call(admin, "autowonder.create_managed_executor", Map.of("runtimeInstanceId", "91", "agentId", 5L,
                "requestId", "bind-wide-1", "provider", "qoder",
                "config", Map.of("name", "managed", "maxConcurrentDispatches", 9999)));
        ArgumentCaptor<com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.CreateBinding> bindingCaptor =
                ArgumentCaptor.forClass(com.aliyun.autowonder.runtimeinstance.RuntimeManagementService.CreateBinding.class);
        verify(management).createBinding(eq(actor), eq(91L), eq(USER_ID), bindingCaptor.capture());
        assertEquals(9999, bindingCaptor.getValue().executor().getMaxConcurrentDispatches());

        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
            BizException createRejected = assertThrows(BizException.class, () -> call(admin,
                    "autowonder.create_executor", Map.of("agentId", 5L, "name", "dev-machine-01",
                            "clientKind", "QODER_CLI", "maxConcurrentDispatches", 10000)));
            assertEquals("10001", createRejected.getCode());
            assertTrue(createRejected.getMessage().contains("1 到 9999"));
            assertTrue(com.aliyun.autowonder.common.result.Result.fail(createRejected).getMessage()
                    .contains("1 to 9999"));
            BizException updateRejected = assertThrows(BizException.class, () -> call(admin,
                    "autowonder.update_executor_launch_config", Map.of("id", 9L, "version", 3,
                            "maxConcurrentDispatches", 10000)));
            assertEquals("10001", updateRejected.getCode());
            BizException managedRejected = assertThrows(BizException.class, () -> call(admin,
                    "autowonder.create_managed_executor", Map.of("runtimeInstanceId", "91", "agentId", 5L,
                            "requestId", "bind-wide-2", "provider", "qoder",
                            "config", Map.of("name", "managed", "maxConcurrentDispatches", 10000))));
            assertEquals("10001", managedRejected.getCode());
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        }
    }

    @Test
    void workitemTimelineOutputSchemaRequiresInteractionsArrayAndValidatesSerializedItems() {
        Map<String, Object> output = outputSchemaFor("autowonder.get_workitem_timeline");
        assertEquals("object", output.get("type"));
        Map<String, Object> items = property(output, "items");
        assertEquals("array", items.get("type"));
        Map<String, Object> item = itemSchema(items);
        assertEquals("object", item.get("type"));
        Map<String, Object> interactions = property(item, "interactions");
        assertEquals("array", interactions.get("type"));
        assertEquals("object", ((Map<?, ?>) interactions.get("items")).get("type"));

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withUserConfiguration(JacksonConfig.class)
                .run(context -> {
                    ObjectMapper appMapper = context.getBean(ObjectMapper.class);
                    com.aliyun.autowonder.workitem.dto.TimelineItemVO system =
                            new com.aliyun.autowonder.workitem.dto.TimelineItemVO();
                    system.setId(1L);
                    system.setType("system");
                    system.setEventType("CREATE");
                    system.setContent("created");
                    JsonNode systemNode = appMapper.valueToTree(system);
                    assertTrue(systemNode.has("interactions"));
                    assertTrue(systemNode.get("interactions").isArray());
                    assertEquals(0, systemNode.get("interactions").size());
                    McpSchemaAssertions.assertInstanceValid(output,
                            Map.of("items", appMapper.convertValue(List.of(system), List.class)),
                            "timeline with default system event");

                    com.aliyun.autowonder.workitem.dto.TimelineItemVO comment =
                            new com.aliyun.autowonder.workitem.dto.TimelineItemVO();
                    comment.setId(600L);
                    comment.setType("comment");
                    comment.setContent("question");
                    com.aliyun.autowonder.workitem.dto.CommentInteractionVO interaction =
                            new com.aliyun.autowonder.workitem.dto.CommentInteractionVO();
                    interaction.setGuidanceId(701L);
                    interaction.setDispatchId(91L);
                    interaction.setExecutionStatus("RUNNING");
                    interaction.setTargetAgentId(40013L);
                    interaction.setTargetAgentName("AW全栈开发");
                    interaction.setStatus("DELIVERED");
                    interaction.setError("none");
                    interaction.setReplyCommentId(900L);
                    interaction.setReplyContent("reply");
                    interaction.setRepliedAt(new Date(1234L));
                    interaction.setControlEligible(true);
                    interaction.setCancelRequested(true);
                    interaction.setStopPending(true);
                    interaction.setControl(
                            com.aliyun.autowonder.workitem.DispatchEndControlPolicy.endCapabilities(false, true));
                    comment.getInteractions().add(interaction);
                    JsonNode commentNode = appMapper.valueToTree(comment);
                    assertTrue(commentNode.path("interactions").isArray());
                    assertEquals(1, commentNode.get("interactions").size());
                    assertEquals(701L, commentNode.get("interactions").get(0).path("guidanceId").asLong());
                    assertEquals(900L, commentNode.get("interactions").get(0).path("replyCommentId").asLong());
                    assertEquals("reply", commentNode.get("interactions").get(0).path("replyContent").asText());
                    McpSchemaAssertions.assertInstanceValid(output,
                            Map.of("items", appMapper.convertValue(List.of(comment), List.class)),
                            "timeline with populated comment interaction");

                    com.aliyun.autowonder.workitem.dto.TimelineItemVO nullInteraction =
                            new com.aliyun.autowonder.workitem.dto.TimelineItemVO();
                    nullInteraction.setId(2L);
                    nullInteraction.setType("system");
                    nullInteraction.setInteractions(null);
                    McpSchemaAssertions.assertInstanceInvalid(output,
                            Map.of("items", List.of(appMapper.convertValue(nullInteraction, Map.class))),
                            "timeline item with null interactions");
                });
    }

    private Map<String, Object> schemaFor(String name) {
        return toolFor(name).getInputSchema();
    }

    private Map<String, Object> outputSchemaFor(String name) {
        return toolFor(name).getOutputSchema();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> itemsSchema(Map<String, Object> listSchema) {
        return (Map<String, Object>) property(listSchema, "items").get("items");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> arrayItemSchema(Map<String, Object> arrayProperty) {
        return (Map<String, Object>) arrayProperty.get("items");
    }

    private String itemType(Map<String, Object> arrayProperty) {
        return (String) arrayItemSchema(arrayProperty).get("type");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> properties(Map<String, Object> schema) {
        return (Map<String, Object>) schema.get("properties");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> property(Map<String, Object> schema, String name) {
        return (Map<String, Object>) properties(schema).get(name);
    }

    @SuppressWarnings("unchecked")
    private void assertSchemaProperty(Map<String, Object> properties, String name, String type,
            String description) {
        Map<String, Object> schemaProperty = (Map<String, Object>) properties.get(name);
        assertEquals(type, schemaProperty.get("type"), name);
        assertEquals(description, schemaProperty.get("description"), name);
    }

    private void assertListOutputSchema(Map<String, Object> schema, String... itemPropertyNames) {
        assertListOutputSchema(schema);
        Map<String, Object> itemProperties = properties(itemSchema(property(schema, "items")));
        assertTrue(itemProperties.keySet().containsAll(List.of(itemPropertyNames)));
    }

    private void assertListOutputSchema(Map<String, Object> schema) {
        assertEquals("object", schema.get("type"));
        Map<String, Object> items = property(schema, "items");
        assertEquals("array", items.get("type"));
        assertTrue(items.containsKey("items"));
    }

    @SuppressWarnings("unchecked")
    private void assertNullableField(Map<String, Object> properties, String name, String type) {
        Map<String, Object> property = (Map<String, Object>) properties.get(name);
        assertEquals(List.of(type, "null"), property.get("type"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> itemSchema(Map<String, Object> arrayProperty) {
        return (Map<String, Object>) arrayProperty.get("items");
    }

    private McpToolVO toolFor(String name) {
        return service.listTools().stream()
                .filter(candidate -> name.equals(candidate.getName()))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void personalTokenSeesTheWholeCatalogBecausePermissionIsCheckedPerCall() {
        assertEquals(service.listTools().size(),
                service.listTools(McpAccessTokenService.Principal.personal(USER_ID, 1L)).size());
    }

    @Test
    void personalTokenReachesEveryWorkspaceTheOwnerBelongsTo() {
        WorkitemVO first = new WorkitemVO();
        WorkitemVO second = new WorkitemVO();
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_ONLY);
        when(workspaceService.activeAccessLevel(200L, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workitemService.get(11L)).thenReturn(first);
        when(workitemService.get(22L)).thenReturn(second);
        McpAccessTokenService.Principal personal =
                McpAccessTokenService.Principal.personal(USER_ID, 1L);

        assertSame(first, service.call(personal, "autowonder.get_workitem",
                Map.of("workspaceId", WORKSPACE_ID, "id", 11L)));
        assertSame(second, service.call(personal, "autowonder.get_workitem",
                Map.of("workspaceId", 200L, "id", 22L)));
    }

    @Test
    void personalTokenMustPassWorkspaceIdForWorkspaceScopedTools() {
        BizException thrown = assertThrows(BizException.class,
                () -> service.call(McpAccessTokenService.Principal.personal(USER_ID, 1L),
                        "autowonder.get_workitem", Map.of("id", 11L)));

        assertEquals("10001", thrown.getCode());
        verifyNoInteractions(workitemService);
    }

    @Test
    void personalTokenRejectsNonPositiveWorkspaceId() {
        McpAccessTokenService.Principal personal =
                McpAccessTokenService.Principal.personal(USER_ID, 1L);

        for (Object invalid : List.of(0L, -1L)) {
            BizException thrown = assertThrows(BizException.class,
                    () -> service.call(personal, "autowonder.get_workitem",
                            Map.of("workspaceId", invalid, "id", 11L)));
            assertEquals("10001", thrown.getCode());
        }
        verifyNoInteractions(workitemService);
    }

    @Test
    void personalTokenCannotReachAnWorkspaceTheOwnerLeft() {
        when(workspaceService.activeAccessLevel(200L, USER_ID))
                .thenThrow(new BizException(ErrorCode.WORKSPACE_NOT_MEMBER));

        BizException thrown = assertThrows(BizException.class,
                () -> service.call(McpAccessTokenService.Principal.personal(USER_ID, 1L),
                        "autowonder.get_workitem", Map.of("workspaceId", 200L, "id", 11L)));

        assertEquals("11001", thrown.getCode());
        verifyNoInteractions(workitemService);
    }

    @Test
    void readOnlyMembershipReadsButCannotWriteInTheTargetWorkspace() {
        WorkitemVO workitem = new WorkitemVO();
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_ONLY);
        when(workitemService.get(11L)).thenReturn(workitem);
        McpAccessTokenService.Principal personal =
                McpAccessTokenService.Principal.personal(USER_ID, 1L);

        assertSame(workitem, service.call(personal, "autowonder.get_workitem",
                Map.of("workspaceId", WORKSPACE_ID, "id", 11L)));

        BizException thrown = assertThrows(BizException.class,
                () -> service.call(personal, "autowonder.delete_workitem",
                        Map.of("workspaceId", WORKSPACE_ID, "id", 11L)));
        assertEquals("10403", thrown.getCode());
        verify(workitemService, never()).delete(anyLong(), anyLong(), anyLong());
    }

    @Test
    void personalTokenIsBlockedWhenRoleMarksReadOnlyTheToolDomain() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(Set.of(WorkspaceDomain.SDLC, WorkspaceDomain.MCP));
        McpAccessTokenService.Principal personal =
                McpAccessTokenService.Principal.personal(USER_ID, 1L);

        BizException thrown = assertThrows(BizException.class,
                () -> service.call(personal, "autowonder.delete_sdlc",
                        Map.of("workspaceId", WORKSPACE_ID, "id", 11L)));
        assertEquals("10403", thrown.getCode());
        verify(sdlcService, never()).delete(anyLong(), anyLong(), anyLong());

        WorkitemVO workitem = new WorkitemVO();
        when(workitemService.get(11L)).thenReturn(workitem);
        assertSame(workitem, service.call(personal, "autowonder.get_workitem",
                Map.of("workspaceId", WORKSPACE_ID, "id", 11L)));
    }

    @Test
    void executorWriteToolsFollowTheRoleExecutorReadOnlyDomain() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(Set.of(WorkspaceDomain.EXECUTOR));
        McpAccessTokenService.Principal personal =
                McpAccessTokenService.Principal.personal(USER_ID, 1L);

        // 角色把 EXECUTOR 标为只读后，读写成员的个人令牌不能创建执行器；
        // 拒绝发生在依赖解析前，不触达执行器服务。
        BizException thrown = assertThrows(BizException.class,
                () -> service.call(personal, "autowonder.create_executor",
                        Map.of("workspaceId", WORKSPACE_ID, "agentId", 5L, "name", "blocked",
                                "clientKind", "QODER_CLI")));
        assertEquals("10403", thrown.getCode());
        verify(executorService, never()).create(anyLong(), any(), anyLong(), anyLong());

        WorkitemVO workitem = new WorkitemVO();
        when(workitemService.get(11L)).thenReturn(workitem);
        assertSame(workitem, service.call(personal, "autowonder.get_workitem",
                Map.of("workspaceId", WORKSPACE_ID, "id", 11L)));
    }

    @Test
    void executorCreationDropsThePlaintextTokenForNonAdministratorCredentials() {
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of());
        when(executorService.create(eq(5L), any(CreateExecutorRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(issued(9L, 5L, "dev-machine-01", "awexec_plain"));
        Map<String, Object> args = Map.of("workspaceId", WORKSPACE_ID, "agentId", 5L,
                "name", "dev-machine-01", "clientKind", "QODER_CLI");
        var caller = McpAccessTokenService.Principal.personal(USER_ID, 1L);

        // 读写成员创建执行器只拿到记录，明文凭据由管理员经令牌工具单独获取。
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_WRITE);
        CreatedExecutorVO memberCreated = (CreatedExecutorVO) service.call(
                caller, "autowonder.create_executor", args);
        assertNull(memberCreated.getToken());
        assertEquals(9L, memberCreated.getId());

        // 输出 schema 必须接受 token=null，否则严格客户端会把已落库的创建判为失败。
        McpToolVO executorTool = toolByName("autowonder.create_executor");
        @SuppressWarnings("unchecked")
        Map<String, Object> declaredToken = (Map<String, Object>) outputProperties(executorTool).get("token");
        assertTrue(((List<?>) declaredToken.get("type")).contains("null"));
        assertFalse(((List<?>) executorTool.getOutputSchema().get("required")).contains("token"));
        JsonNode serialized = new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(memberCreated);
        assertTrue(serialized.get("token").isNull());

        // 管理员仍可一次性取得明文令牌。
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.ADMIN);
        CreatedExecutorVO adminCreated = (CreatedExecutorVO) service.call(
                caller, "autowonder.create_executor", args);
        assertEquals("awexec_plain", adminCreated.getToken());
    }

    @Test
    void conversationCredentialIsBlockedWhenRoleMarksReadOnlyTheToolDomain() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(Set.of(WorkspaceDomain.WORKITEM));

        BizException thrown = assertThrows(BizException.class,
                () -> service.call(scopedPrincipal(WorkspaceAccessLevel.ADMIN),
                        "autowonder.delete_workitem", Map.of("id", 11L)));

        assertEquals("10403", thrown.getCode());
        verify(workitemService, never()).delete(anyLong(), anyLong(), anyLong());
    }

    @Test
    void dispatchCredentialSkipsMemberForbiddenDomains() {
        Object result = service.call(dispatchPrincipal(-321L),
                "autowonder.delete_sdlc", Map.of("id", 11L));

        assertEquals(Map.of("deleted", true), result);
        verify(sdlcService).delete(11L, WORKSPACE_ID, USER_ID);
        verify(workspaceService, never()).activeReadOnlyDomains(anyLong(), anyLong());
    }

    @Test
    void documentToolsResolveDomainBySourceTypeLikeTheRestEntries() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_WRITE);
        McpAccessTokenService.Principal personal =
                McpAccessTokenService.Principal.personal(USER_ID, 1L);

        // 仅禁 ARTIFACT：工单文档（与 ArtifactController 同域）被拒绝，定时任务文档放行。
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(Set.of(WorkspaceDomain.ARTIFACT));
        BizException workitemDoc = assertThrows(BizException.class,
                () -> service.call(personal, "autowonder.delete_workitem_document",
                        Map.of("workspaceId", WORKSPACE_ID, "id", 11L, "artifactId", 5L)));
        assertEquals("10403", workitemDoc.getCode());

        Object taskDoc = service.call(personal, "autowonder.delete_workitem_document",
                Map.of("workspaceId", WORKSPACE_ID, "id", 21L, "artifactId", 5L,
                        "sourceType", "SCHEDULED_TASK"));
        assertEquals(Map.of("deleted", true), taskDoc);

        // 仅禁 SCHEDULEDTASK：定时任务文档（与 ScheduledTaskDocumentController 同域）被拒绝。
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(Set.of(WorkspaceDomain.SCHEDULEDTASK));
        BizException forbiddenTaskDoc = assertThrows(BizException.class,
                () -> service.call(personal, "autowonder.delete_workitem_document",
                        Map.of("workspaceId", WORKSPACE_ID, "id", 21L, "artifactId", 5L,
                                "sourceType", "SCHEDULED_TASK")));
        assertEquals("10403", forbiddenTaskDoc.getCode());

        // 仅禁 WORKITEM 不再误伤文档工具（域已按实际资源修正为 ARTIFACT/SCHEDULEDTASK）。
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(Set.of(WorkspaceDomain.WORKITEM));
        Object result = service.call(personal, "autowonder.delete_workitem_document",
                Map.of("workspaceId", WORKSPACE_ID, "id", 11L, "artifactId", 5L));
        assertEquals(Map.of("deleted", true), result);
    }

    @Test
    void readOnlyDomainDoesNotBlockPersonalTokenReads() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.WORKITEM));
        WorkitemVO workitem = new WorkitemVO();
        when(workitemService.get(11L)).thenReturn(workitem);
        var personal = McpAccessTokenService.Principal.personal(USER_ID, 1L);
        assertSame(workitem, service.call(personal, "autowonder.get_workitem", Map.of("workspaceId", WORKSPACE_ID, "id", 11L)));
        verify(workspaceService, never()).activeReadOnlyDomains(anyLong(), anyLong());
        assertThrows(BizException.class, () -> service.call(personal, "autowonder.delete_workitem", Map.of("workspaceId", WORKSPACE_ID, "id", 11L)));
        verify(workitemService, never()).delete(anyLong(), anyLong(), anyLong());
    }

    @Test
    void collaboratorDomainChangesApplyToTheSamePersonalCredentialOnEveryWrite() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID))
                .thenReturn(Set.of(), Set.of(WorkspaceDomain.WORKITEM), Set.of());
        var personal = McpAccessTokenService.Principal.personal(USER_ID, 1L);
        var args = Map.<String, Object>of("workspaceId", WORKSPACE_ID, "id", 11L);

        service.call(personal, "autowonder.delete_workitem", args);
        assertThrows(BizException.class, () -> service.call(personal, "autowonder.delete_workitem", args));
        service.call(personal, "autowonder.delete_workitem", args);

        verify(workitemService, times(2)).delete(11L, WORKSPACE_ID, USER_ID);
        verify(workspaceService, times(3)).activeReadOnlyDomains(WORKSPACE_ID, USER_ID);
    }

    @Test
    void membershipIsResolvedOnEveryCallSoDowngradesTakeEffectImmediately() {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_WRITE, WorkspaceAccessLevel.READ_ONLY);
        McpAccessTokenService.Principal personal =
                McpAccessTokenService.Principal.personal(USER_ID, 1L);

        service.call(personal, "autowonder.delete_workitem", Map.of("workspaceId", WORKSPACE_ID, "id", 11L));
        assertThrows(BizException.class,
                () -> service.call(personal, "autowonder.delete_workitem",
                        Map.of("workspaceId", WORKSPACE_ID, "id", 11L)));

        verify(workspaceService, times(2)).activeAccessLevel(WORKSPACE_ID, USER_ID);
    }

    @Test
    void taskScopedTokenAcceptsOmittedOrMatchingWorkspaceIdButRejectsAnother() {
        WorkitemVO workitem = new WorkitemVO();
        when(workitemService.get(11L)).thenReturn(workitem);
        McpAccessTokenService.Principal scoped = scopedPrincipal(WorkspaceAccessLevel.READ_WRITE);

        assertSame(workitem, service.call(scoped, "autowonder.get_workitem", Map.of("id", 11L)));
        assertSame(workitem, service.call(scoped, "autowonder.get_workitem",
                Map.of("workspaceId", WORKSPACE_ID, "id", 11L)));

        BizException thrown = assertThrows(BizException.class,
                () -> service.call(scoped, "autowonder.get_workitem",
                        Map.of("workspaceId", 200L, "id", 11L)));
        assertEquals("10403", thrown.getCode());
        verify(workspaceService, never()).activeAccessLevel(200L, USER_ID);
    }

    @Test
    void dispatchTokenCannotCrossIntoAnotherWorkspace() {
        McpAccessTokenService.Principal dispatchPrincipal = dispatchPrincipal(-321L);

        BizException thrown = assertThrows(BizException.class,
                () -> service.call(dispatchPrincipal, "autowonder.get_workitem",
                        Map.of("workspaceId", 200L, "id", 11L)));

        assertEquals("10403", thrown.getCode());
        verifyNoInteractions(workspaceService);
        verifyNoInteractions(workitemService);
    }

    @Test
    void ambientWorkspaceContextIsRestoredAfterEveryCall() {
        AutoWonderContext ambient = AutoWonderContext.get();
        ambient.setCurrentWorkspaceId(900L);
        ambient.setWorkspaceAccessLevel(WorkspaceAccessLevel.READ_ONLY);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        try {
            service.call(McpAccessTokenService.Principal.personal(USER_ID, 1L),
                    "autowonder.delete_workitem", Map.of("workspaceId", WORKSPACE_ID, "id", 11L));

            assertEquals(900L, ambient.getCurrentWorkspaceId());
            assertEquals(WorkspaceAccessLevel.READ_ONLY, ambient.getWorkspaceAccessLevel());
        } finally {
            AutoWonderContext.destroy();
        }
    }

    @Test
    void workspaceScopedToolsAllRequireWorkspaceIdWhileGlobalToolsDoNot() {
        Set<String> globalTools = Set.of(
                "autowonder.list_projects",
                "autowonder.get_current_user",
                "autowonder.inspect_skill_package",
                "autowonder.list_platform_skills",
                // Account-level lifecycle entries; these two resolve no target workspace.
                "autowonder.create_workspace",
                "autowonder.list_workspace_recycle_bin");

        for (McpToolVO tool : service.listTools()) {
            Object required = tool.getInputSchema().get("required");
            boolean requiresWorkspaceId = required instanceof List<?> names
                    && names.contains("workspaceId");
            if (globalTools.contains(tool.getName())) {
                assertFalse(requiresWorkspaceId, tool.getName() + " must not require workspaceId");
                assertFalse(properties(tool.getInputSchema()).containsKey("workspaceId"),
                        tool.getName() + " must not declare workspaceId");
            } else {
                assertTrue(requiresWorkspaceId, tool.getName() + " must require workspaceId");
                assertEquals("integer",
                        ((Map<?, ?>) properties(tool.getInputSchema()).get("workspaceId")).get("type"),
                        tool.getName() + " workspaceId must be an integer");
            }
        }
    }

    @Test
    void personalTokenQueriesWorkspacesOnceAndGeneratesDifferentDescriptions() {
        WorkspaceVO orgA = new WorkspaceVO();
        orgA.setId(10002L);
        orgA.setName("AutoWonder自迭代");
        orgA.setAccessLevel(WorkspaceAccessLevel.READ_ONLY);

        WorkspaceVO orgB = new WorkspaceVO();
        orgB.setId(10003L);
        orgB.setName("AutoWonder产研项目组");
        orgB.setAccessLevel(WorkspaceAccessLevel.READ_WRITE);

        when(workspaceService.listByUserWithAccess(USER_ID)).thenReturn(List.of(orgA, orgB));

        McpAccessTokenService.Principal personal = McpAccessTokenService.Principal.personal(USER_ID, 1L);
        List<McpToolVO> tools = service.listTools(personal);

        verify(workspaceService, times(1)).listByUserWithAccess(USER_ID);

        String expectedRead = "Workspace: 10002=AutoWonder自迭代;10003=AutoWonder产研项目组";
        String expectedWrite = "Workspace: 10003=AutoWonder产研项目组";

        for (McpToolVO tool : tools) {
            Map<String, Object> props = properties(tool.getInputSchema());
            if (props != null && props.containsKey("workspaceId")) {
                Map<String, Object> workspaceIdProp = (Map<String, Object>) props.get("workspaceId");
                String desc = (String) workspaceIdProp.get("description");
                String toolName = tool.getName();
                McpToolService toolServiceSpy = service;
                // determine if this is a read-only or write tool
                // read-only tools get the full (read) description, write tools get the write description
                assertNotNull(desc, toolName + " must have an workspaceId description");
                assertTrue(desc.startsWith("Workspace:"), toolName + " description must start with 'Workspace:'");
                assertTrue(desc.equals(expectedRead) || desc.equals(expectedWrite),
                        toolName + " has unexpected description: " + desc);
            }
        }

        // verify list_projects (global) has no workspaceId
        McpToolVO listProjects = tools.stream()
                .filter(t -> "autowonder.list_projects".equals(t.getName()))
                .findFirst().orElseThrow();
        assertFalse(properties(listProjects.getInputSchema()).containsKey("workspaceId"),
                "list_projects must not have workspaceId");
    }

    @Test
    void taskScopedTokenShowsOnlyBoundWorkspace() {
        WorkspaceVO scoped = new WorkspaceVO();
        scoped.setId(WORKSPACE_ID);
        scoped.setName("TestWorkspace");
        when(workspaceService.getCurrent(WORKSPACE_ID)).thenReturn(scoped);

        McpAccessTokenService.Principal conversation = scopedPrincipal(WorkspaceAccessLevel.READ_WRITE);
        List<McpToolVO> tools = service.listTools(conversation);

        verify(workspaceService, never()).listByUserWithAccess(anyLong());

        String expected = "Workspace: " + WORKSPACE_ID + "=TestWorkspace";
        for (McpToolVO tool : tools) {
            Map<String, Object> props = properties(tool.getInputSchema());
            if (props != null && props.containsKey("workspaceId")) {
                Map<String, Object> workspaceIdProp = (Map<String, Object>) props.get("workspaceId");
                assertEquals(expected, workspaceIdProp.get("description"),
                        tool.getName() + " must show only the bound workspace");
            }
        }
    }

    @Test
    void globalToolsUnchangedAfterDescriptionInjection() {
        when(workspaceService.listByUserWithAccess(USER_ID)).thenReturn(List.of());

        McpAccessTokenService.Principal personal = McpAccessTokenService.Principal.personal(USER_ID, 1L);
        List<McpToolVO> tools = service.listTools(personal);

        Set<String> globalToolNames = Set.of(
                "autowonder.list_projects",
                "autowonder.get_current_user",
                "autowonder.inspect_skill_package",
                "autowonder.list_platform_skills");

        for (McpToolVO tool : tools) {
            if (globalToolNames.contains(tool.getName())) {
                Map<String, Object> props = properties(tool.getInputSchema());
                assertFalse(props.containsKey("workspaceId"),
                        tool.getName() + " must not gain workspaceId after injection");
            }
        }
    }

    @Test
    void workspaceIdRemainsIntegerAndRequiredOrderUnchanged() {
        WorkspaceVO workspace = new WorkspaceVO();
        workspace.setId(100L);
        workspace.setName("Workspace");
        workspace.setAccessLevel(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.listByUserWithAccess(USER_ID)).thenReturn(List.of(workspace));

        McpAccessTokenService.Principal personal = McpAccessTokenService.Principal.personal(USER_ID, 1L);
        List<McpToolVO> tools = service.listTools(personal);

        for (McpToolVO tool : tools) {
            Map<String, Object> props = properties(tool.getInputSchema());
            if (props != null && props.containsKey("workspaceId")) {
                Map<String, Object> workspaceIdProp = (Map<String, Object>) props.get("workspaceId");
                assertEquals("integer", workspaceIdProp.get("type"),
                        tool.getName() + " workspaceId must remain integer type");

                @SuppressWarnings("unchecked")
                List<String> required = (List<String>) tool.getInputSchema().get("required");
                assertEquals("workspaceId", required.get(0),
                        tool.getName() + " workspaceId must be first in required list");
            }
        }
    }

    @Test
    void emptyWorkspacesProducesNoDescriptionChangeForPersonalToken() {
        when(workspaceService.listByUserWithAccess(USER_ID)).thenReturn(List.of());

        McpAccessTokenService.Principal personal = McpAccessTokenService.Principal.personal(USER_ID, 1L);
        List<McpToolVO> tools = service.listTools(personal);

        // When there are no workspaces, the original static description should remain
        for (McpToolVO tool : tools) {
            Map<String, Object> props = properties(tool.getInputSchema());
            if (props != null && props.containsKey("workspaceId")) {
                Map<String, Object> workspaceIdProp = (Map<String, Object>) props.get("workspaceId");
                String desc = (String) workspaceIdProp.get("description");
                // Should still have the original static description
                assertTrue(desc.contains("autowonder.list_projects"),
                        tool.getName() + " should retain original description when no workspaces");
            }
        }
    }

    @Test
    void compactDescriptionSortsByWorkspaceIdAscending() {
        WorkspaceVO org3 = new WorkspaceVO();
        org3.setId(300L);
        org3.setName("Zeta");
        org3.setAccessLevel(WorkspaceAccessLevel.READ_WRITE);

        WorkspaceVO org1 = new WorkspaceVO();
        org1.setId(100L);
        org1.setName("Alpha");
        org1.setAccessLevel(WorkspaceAccessLevel.READ_WRITE);

        WorkspaceVO org2 = new WorkspaceVO();
        org2.setId(200L);
        org2.setName("中文工作空间");
        org2.setAccessLevel(WorkspaceAccessLevel.READ_ONLY);

        when(workspaceService.listByUserWithAccess(USER_ID)).thenReturn(List.of(org3, org1, org2));

        McpAccessTokenService.Principal personal = McpAccessTokenService.Principal.personal(USER_ID, 1L);
        List<McpToolVO> tools = service.listTools(personal);

        // Find a read-only tool to check the full description
        McpToolVO readTool = tools.stream()
                .filter(t -> "autowonder.list_workitems".equals(t.getName()))
                .findFirst().orElseThrow();
        Map<String, Object> props = properties(readTool.getInputSchema());
        Map<String, Object> workspaceIdProp = (Map<String, Object>) props.get("workspaceId");
        String desc = (String) workspaceIdProp.get("description");

        // Should be sorted by workspaceId ascending: 100, 200, 300
        assertEquals("Workspace: 100=Alpha;200=中文工作空间;300=Zeta", desc);

        // Find a write tool to check the write-only description
        McpToolVO writeTool = tools.stream()
                .filter(t -> "autowonder.create_workitem".equals(t.getName()))
                .findFirst().orElseThrow();
        props = properties(writeTool.getInputSchema());
        workspaceIdProp = (Map<String, Object>) props.get("workspaceId");
        desc = (String) workspaceIdProp.get("description");

        // Only READ_WRITE and ADMIN workspaces: 100(READ_WRITE) and 300(READ_WRITE)
        assertEquals("Workspace: 100=Alpha;300=Zeta", desc);
    }

    @Test
    void executorOwnedLaunchValidationsCarryMetadataWhileMcpDiagnosticsStayRaw() {
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
            BizException override = assertThrows(BizException.class, () -> call(admin,
                    "autowonder.build_executor_launch_command", Map.of("id", 9L, "model", "<b>raw</b>")));
            assertEquals("17008", override.getCode());
            assertEquals("model 不支持在生成启动命令时临时覆盖，请先调用 autowonder.update_executor_launch_config 修改启动配置", override.getMessage());
            assertEquals("model cannot be overridden when generating a startup command. Call autowonder.update_executor_launch_config to update startup configuration first.", com.aliyun.autowonder.common.result.Result.fail(override).getMessage());
            BizException version = assertThrows(BizException.class, () -> call(admin,
                    "autowonder.update_executor_launch_config", Map.of("id", 9L)));
            assertEquals("27003", version.getCode());
            assertEquals("version is required. Read it from autowonder.get_executor_launch_config.", com.aliyun.autowonder.common.result.Result.fail(version).getMessage());
            BizException concurrency = assertThrows(BizException.class, () -> call(admin,
                    "autowonder.create_executor", Map.of("agentId", 5L, "name", "raw", "clientKind", "QODER_CLI", "maxConcurrentDispatches", "1.5")));
            assertEquals("27003", concurrency.getCode());
            assertEquals("maxConcurrentDispatches 必须为 1 到 9999 的整数", concurrency.getMessage());
            assertEquals("maxConcurrentDispatches must be an integer from 1 to 9999.", com.aliyun.autowonder.common.result.Result.fail(concurrency).getMessage());
            ReflectionTestUtils.setField(service, "executorService", null);
            BizException missing = assertThrows(BizException.class, () -> call(admin, "autowonder.get_executor", Map.of("id", 9L)));
            assertEquals("10000", missing.getCode());
            assertEquals("Executor capabilities are unavailable.", com.aliyun.autowonder.common.result.Result.fail(missing).getMessage());
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.CHINA);
            for (var error : List.of(override, version, concurrency, missing)) {
                assertEquals(BizException.class, error.getClass()); assertNull(error.getCause());
                assertEquals(error.getMessage(), com.aliyun.autowonder.common.result.Result.fail(error).getMessage());
            }
            verify(executorLaunchConfigService, never()).updateConfig(anyLong(), anyLong(), any(), anyLong());
        } finally { org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext(); AutoWonderContext.destroy(); }
    }

    @Test
    void executorToolsAreRegisteredWithPageParityInputSchemas() {
        assertEquals(List.of("workspaceId"), schemaFor("autowonder.list_executors").get("required"));
        assertEquals(List.of("workspaceId"),
                schemaFor("autowonder.list_executor_client_kinds").get("required"));
        for (String tool : List.of("autowonder.get_executor", "autowonder.get_executor_token",
                "autowonder.delete_executor", "autowonder.build_executor_launch_command",
                "autowonder.get_executor_launch_config")) {
            assertEquals(List.of("workspaceId", "id"), schemaFor(tool).get("required"), tool);
        }
        assertEquals(List.of("workspaceId", "id", "version"),
                schemaFor("autowonder.update_executor_launch_config").get("required"));
        assertEquals(List.of("workspaceId", "clientKind"),
                schemaFor("autowonder.get_executor_launch_options").get("required"));
        assertEquals(List.of("workspaceId", "agentId", "name", "clientKind"),
                schemaFor("autowonder.create_executor").get("required"));

        List<String> clientKinds = List.of("QODER_CLI", "QODER_CN_CLI", "CLAUDE_CODE", "CODEX_CLI");
        assertEquals(clientKinds, enumValues("autowonder.create_executor", "clientKind"));
        assertEquals(clientKinds, enumValues("autowonder.get_executor_launch_options", "clientKind"));
        // 历史缺类型执行器的恢复入口与创建入口共用同一套可创建类型枚举
        assertEquals(clientKinds, enumValues("autowonder.update_executor_launch_config", "clientKind"));
        List<String> memoryModes = List.of("platform", "provider-local", "none");
        for (String tool : List.of("autowonder.create_executor",
                "autowonder.update_executor_launch_config")) {
            assertEquals(memoryModes, enumValues(tool, "memoryMode"), tool);
            assertEquals(List.of("max", "xhigh", "high", "medium", "low", "none"),
                    enumValues(tool, "reasoningEffort"), tool);
            assertEquals(List.of("1000000", "400000", "260000"),
                    enumValues(tool, "contextWindow"), tool);
        }
        // 生成命令只保留输出格式选项：启动值一律来自数据库配置，不接受入参覆盖
        Map<String, Object> buildProperties = properties(schemaFor("autowonder.build_executor_launch_command"));
        assertEquals(Set.of("workspaceId", "id", "os", "debug", "shell"), buildProperties.keySet());
        assertEquals(List.of("posix", "windows"),
                enumValues("autowonder.build_executor_launch_command", "os"));
        assertEquals(List.of("bash", "powershell"),
                enumValues("autowonder.build_executor_launch_command", "shell"));
    }

    @Test
    void executorModelDescriptionPublishesTheWorkspaceScopedCredentialIds() {
        var scoped = scopedPrincipal(WorkspaceAccessLevel.READ_WRITE);
        when(providerModelCatalogService.read(WORKSPACE_ID, "qoder")).thenReturn(new ProviderModelCatalogVO("qoder",
                List.of(new ProviderModelCatalogItemVO("auto", "Auto (default)"),
                        new ProviderModelCatalogItemVO("ultimate", "Ultimate")), new Date()));
        when(providerModelCatalogService.read(WORKSPACE_ID, "qodercn")).thenReturn(
                new ProviderModelCatalogVO("qodercn",
                        List.of(new ProviderModelCatalogItemVO("qmodel_latest", "Qwen3.7-Max")), new Date()));

        for (String tool : List.of("autowonder.create_executor", "autowonder.update_executor_launch_config")) {
            String description = modelDescription(tool, scoped);
            assertTrue(description.contains("Current ids — qoder: auto, ultimate; qodercn: qmodel_latest."),
                    tool + " must publish the live ids: " + description);
            assertTrue(description.contains("assembled server-side"), tool);
            assertFalse(description.contains("launch dialog pre-fills"), tool);
        }
    }

    @Test
    void executorModelDescriptionListsOnlyTheProvidersTheWorkspaceCatalogActuallyHolds() {
        var scoped = scopedPrincipal(WorkspaceAccessLevel.READ_WRITE);
        when(providerModelCatalogService.read(WORKSPACE_ID, "qoder")).thenReturn(
                new ProviderModelCatalogVO("qoder",
                        List.of(new ProviderModelCatalogItemVO("auto", "Auto (default)")), new Date()));
        when(providerModelCatalogService.read(WORKSPACE_ID, "qodercn")).thenReturn(
                new ProviderModelCatalogVO("qodercn", List.of(), null));

        String description = modelDescription("autowonder.create_executor", scoped);

        assertTrue(description.contains("Current ids — qoder: auto."), description);
        assertFalse(description.contains("qodercn"), description);
    }

    @Test
    void executorModelDescriptionFallsBackToTheStaticWordingWithoutALiveCatalog() {
        var scoped = scopedPrincipal(WorkspaceAccessLevel.READ_WRITE);
        when(providerModelCatalogService.read(WORKSPACE_ID, "qoder")).thenReturn(
                new ProviderModelCatalogVO("qoder", List.of(), null));

        String description = modelDescription("autowonder.create_executor", scoped);

        assertTrue(description.contains("assembled server-side"), description);
        assertTrue(description.contains("never hardcode one"), description);
        assertTrue(description.contains("autowonder.get_executor_launch_options"), description);
        assertFalse(description.contains("Current ids"), description);
        assertFalse(description.contains("launch dialog pre-fills"), description);
    }

    @Test
    void executorModelDescriptionSurvivesAMissingOptionsBeanAndAnUnavailableCatalogStore() {
        var scoped = scopedPrincipal(WorkspaceAccessLevel.READ_WRITE);
        String withoutBean;
        ReflectionTestUtils.setField(service, "executorLaunchOptionsService", null);
        try {
            withoutBean = modelDescription("autowonder.update_executor_launch_config", scoped);
        } finally {
            ReflectionTestUtils.setField(service, "executorLaunchOptionsService",
                    new ExecutorLaunchOptionsService(providerModelCatalogService));
        }
        assertTrue(withoutBean.contains("assembled server-side"), withoutBean);
        assertFalse(withoutBean.contains("Current ids"), withoutBean);

        when(providerModelCatalogService.read(anyLong(), anyString()))
                .thenThrow(new IllegalStateException("redis down"));

        String withFailingStore = modelDescription("autowonder.update_executor_launch_config", scoped);
        assertTrue(withFailingStore.contains("assembled server-side"), withFailingStore);
        assertFalse(withFailingStore.contains("Current ids"), withFailingStore);
    }

    @Test
    void personalMultiWorkspaceDiscoveryKeepsTheGenericWordingAndReadsNoCatalog() {
        // A personal credential can reach several workspaces, so no single live list may be published.
        String description = modelDescription("autowonder.create_executor", principal);

        assertTrue(description.contains("assembled server-side"), description);
        assertTrue(description.contains("autowonder.get_executor_launch_options"), description);
        assertFalse(description.contains("Current ids"), description);
        verify(providerModelCatalogService, never()).read(anyLong(), anyString());
    }

    @Test
    void launchOptionsToolReadsTheRequestedWorkspaceCatalogOnly() {
        when(workspaceService.activeAccessLevel(200L, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(providerModelCatalogService.read(WORKSPACE_ID, "qoder")).thenReturn(
                new ProviderModelCatalogVO("qoder",
                        List.of(new ProviderModelCatalogItemVO("auto", "Auto (default)")), new Date()));
        when(providerModelCatalogService.read(200L, "qoder")).thenReturn(
                new ProviderModelCatalogVO("qoder",
                        List.of(new ProviderModelCatalogItemVO("auto", "Auto (default)"),
                                new ProviderModelCatalogItemVO("ultimate", "Ultimate")), new Date()));

        ExecutorLaunchOptionsVO forCurrent = (ExecutorLaunchOptionsVO) call(principal,
                "autowonder.get_executor_launch_options", Map.of("clientKind", "QODER_CLI"));
        ExecutorLaunchOptionsVO forOther = (ExecutorLaunchOptionsVO) call(principal,
                "autowonder.get_executor_launch_options",
                Map.of("clientKind", "QODER_CLI", "workspaceId", 200L));

        assertEquals(List.of("auto"),
                forCurrent.getModels().stream().map(SelectOptionVO::getValue).toList());
        assertEquals(List.of("auto", "ultimate"),
                forOther.getModels().stream().map(SelectOptionVO::getValue).toList());
        verify(providerModelCatalogService).read(WORKSPACE_ID, "qoder");
        verify(providerModelCatalogService).read(200L, "qoder");
    }

    @Test
    void thePrincipalLessCatalogNeverReadsRedisForTheModelDescription() {
        when(providerModelCatalogService.read(WORKSPACE_ID, "qoder")).thenReturn(new ProviderModelCatalogVO("qoder",
                List.of(new ProviderModelCatalogItemVO("auto", "Auto (default)")), new Date()));

        List<McpToolVO> tools = service.listTools();

        for (McpToolVO tool : tools) {
            Map<String, Object> props = properties(tool.getInputSchema());
            if (props != null && props.containsKey("model")) {
                assertFalse(String.valueOf(((Map<?, ?>) props.get("model")).get("description"))
                        .contains("Current ids"), tool.getName() + " must not read Redis");
            }
        }
        verify(providerModelCatalogService, never()).read(anyLong(), anyString());
    }

    private String modelDescription(String tool, McpAccessTokenService.Principal caller) {
        McpToolVO found = service.listTools(caller).stream()
                .filter(candidate -> tool.equals(candidate.getName()))
                .findFirst().orElseThrow();
        return (String) property(found.getInputSchema(), "model").get("description");
    }

    @Test
    void executorOutputSchemasUseObjectEnvelopesAndDeclareNullableFields() {
        assertListOutputSchema(outputSchemaFor("autowonder.list_executors"),
                "id", "agentId", "name", "clientKind", "status", "lastHeartbeat", "gmtCreate");
        Map<String, Object> executorItem = properties(itemSchema(
                property(outputSchemaFor("autowonder.list_executors"), "items")));
        assertNullableField(executorItem, "agentName", "string");
        // 历史执行器的 clientKind 可为 null，Schema 必须允许 null，否则严格校验客户端拒绝整个列表/详情响应
        assertNullableField(executorItem, "clientKind", "string");
        assertNullableField(executorItem, "lastConnectIp", "string");
        assertNullableField(executorItem, "lastConnectHostname", "string");
        assertNullableField(executorItem, "lastHeartbeat", "string");
        assertNullableField(executorItem, "gmtCreate", "string");
        assertNullableField(properties(outputSchemaFor("autowonder.get_executor")), "clientKind", "string");

        assertListOutputSchema(outputSchemaFor("autowonder.list_executor_client_kinds"), "value", "label");

        Map<String, Object> optionsSchema = outputSchemaFor("autowonder.get_executor_launch_options");
        Map<String, Object> options = properties(optionsSchema);
        assertTrue(options.keySet().containsAll(List.of("clientKind", "provider", "models", "reasoningEfforts",
                "contextWindows", "memoryModes", "defaultModel", "defaultCreateModel", "defaultReasoningEffort",
                "defaultContextWindow", "defaultMemoryMode")));
        assertNullableField(options, "modelCatalogLastSuccessfulAt", "string");
        Map<String, Object> models = property(optionsSchema, "models");
        assertEquals("array", models.get("type"));
        assertTrue(properties(itemSchema(models)).keySet().containsAll(List.of("value", "label")));

        assertTrue(properties(outputSchemaFor("autowonder.create_executor")).keySet().containsAll(
                List.of("id", "agentId", "name", "token", "clientKind", "memoryMode", "model",
                        "reasoningEffort", "contextWindow")));
        assertTrue(properties(outputSchemaFor("autowonder.get_executor_token")).keySet()
                .containsAll(List.of("id", "token")));
        assertTrue(properties(outputSchemaFor("autowonder.delete_executor")).containsKey("deleted"));

        // 启动配置的读与写共用一个输出契约：启动值可为 null（从未配置的执行器如实报告），version 是必填的乐观锁
        for (String tool : List.of("autowonder.get_executor_launch_config",
                "autowonder.update_executor_launch_config")) {
            Map<String, Object> schema = outputSchemaFor(tool);
            Map<String, Object> config = properties(schema);
            assertNullableField(config, "model", "string");
            assertNullableField(config, "reasoningEffort", "string");
            assertNullableField(config, "contextWindow", "string");
            assertNullableField(config, "memoryMode", "string");
            assertNullableField(config, "runtimeVersionPinned", "boolean");
            assertEquals("integer", property(schema, "version").get("type"), tool);
            assertEquals(List.of("version"), schema.get("required"), tool);
        }

        Map<String, Object> command = properties(outputSchemaFor("autowonder.build_executor_launch_command"));
        assertTrue(command.keySet().containsAll(List.of("executorId", "clientKind", "provider", "memoryMode",
                "wsUrl", "runtimeVersion", "os", "debug", "command")));
        assertNullableField(command, "model", "string");
        assertNullableField(command, "reasoningEffort", "string");
        assertNullableField(command, "contextWindow", "string");
        assertNullableField(command, "shell", "string");
    }

    @Test
    void listExecutorsDelegatesWithAndWithoutTheAgentFilter() {
        ExecutorVO every = executor(9L, 5L, "QODER_CLI");
        ExecutorVO scoped = executor(10L, 5L, "QODER_CN_CLI");
        when(executorService.listAll(WORKSPACE_ID, null)).thenReturn(List.of(every));
        when(executorService.listByAgent(5L, WORKSPACE_ID)).thenReturn(List.of(scoped));

        assertEquals(List.of(every), call(principal, "autowonder.list_executors", Map.of()));
        assertEquals(List.of(scoped),
                call(principal, "autowonder.list_executors", Map.of("agentId", 5L)));

        verify(executorService).listAll(WORKSPACE_ID, null);
        verify(executorService).listByAgent(5L, WORKSPACE_ID);
    }

    @Test
    void getExecutorTokenAndDeleteDelegateToExecutorService() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        ExecutorVO executor = executor(9L, 5L, "QODER_CLI");
        when(executorService.getDetail(9L, WORKSPACE_ID)).thenReturn(executor);
        when(executorService.getToken(9L, WORKSPACE_ID)).thenReturn("awexec_plain");

        assertSame(executor, call(admin, "autowonder.get_executor", Map.of("id", 9L)));
        assertEquals(Map.of("id", 9L, "token", "awexec_plain"),
                call(admin, "autowonder.get_executor_token", Map.of("id", 9L)));
        assertEquals(Map.of("deleted", true),
                call(admin, "autowonder.delete_executor", Map.of("id", 9L)));

        verify(executorService).delete(9L, WORKSPACE_ID, USER_ID);
    }

    @Test
    void getExecutorTokenSurfacesAnUnreadableCredential() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorService.getToken(9L, WORKSPACE_ID))
                .thenThrow(new BizException(ErrorCode.EXECUTOR_TOKEN_NOT_RETRIEVABLE));

        BizException exception = assertThrows(BizException.class,
                () -> call(admin, "autowonder.get_executor_token", Map.of("id", 9L)));

        assertEquals("17004", exception.getCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void listExecutorClientKindsOffersTheFourCreatableKinds() {
        List<SelectOptionVO> kinds =
                (List<SelectOptionVO>) call(principal, "autowonder.list_executor_client_kinds", Map.of());

        assertEquals(List.of("QODER_CLI", "QODER_CN_CLI", "CLAUDE_CODE", "CODEX_CLI"),
                kinds.stream().map(SelectOptionVO::getValue).toList());
        assertEquals(List.of("Qoder CLI", "Qoder CLI CN", "Claude Code", "Codex CLI"),
                kinds.stream().map(SelectOptionVO::getLabel).toList());
        assertEquals(List.of("国际版 Qoder CLI 执行器", "国内版 Qoder CLI 执行器", "Claude Code 执行器", "Codex CLI 执行器"),
                kinds.stream().map(SelectOptionVO::getDescription).toList());
        verifyNoInteractions(executorService);
    }

    @Test
    void getExecutorLaunchOptionsAssemblesValuesServerSide() {
        Date catalogAt = new Date();
        when(providerModelCatalogService.read(WORKSPACE_ID, "qodercn")).thenReturn(new ProviderModelCatalogVO("qodercn",
                List.of(new ProviderModelCatalogItemVO("qmodel_latest", "Qwen3.7-Max"),
                        new ProviderModelCatalogItemVO("auto", "Auto"),
                        new ProviderModelCatalogItemVO("lite", null)),
                catalogAt));

        ExecutorLaunchOptionsVO options = (ExecutorLaunchOptionsVO) call(principal,
                "autowonder.get_executor_launch_options", Map.of("clientKind", "qoder_cn_cli"));

        assertEquals("QODER_CN_CLI", options.getClientKind());
        assertEquals("qodercn", options.getProvider());
        assertEquals(List.of("qmodel_latest", "auto", "lite"),
                options.getModels().stream().map(SelectOptionVO::getValue).toList());
        assertEquals(List.of("Qwen3.7-Max", "Auto", "lite"),
                options.getModels().stream().map(SelectOptionVO::getLabel).toList());
        assertEquals("qmodel_latest", options.getDefaultModel());
        assertEquals("auto", options.getDefaultCreateModel());
        assertEquals("medium", options.getDefaultReasoningEffort());
        assertEquals("260000", options.getDefaultContextWindow());
        assertEquals("platform", options.getDefaultMemoryMode());
        assertEquals(catalogAt, options.getModelCatalogLastSuccessfulAt());
    }

    @Test
    void getExecutorLaunchOptionsSupportsClaudeAndCodexWithoutCatalogLookup() {
        for (String[] pair : new String[][]{{"CLAUDE_CODE", "claude"}, {"codex_cli", "codex"}}) {
            ExecutorLaunchOptionsVO options = (ExecutorLaunchOptionsVO) call(principal,
                    "autowonder.get_executor_launch_options", Map.of("clientKind", pair[0]));

            assertEquals(pair[0].toUpperCase(), options.getClientKind());
            assertEquals(pair[1], options.getProvider());
            assertEquals(List.of(), options.getModels());
            assertEquals(List.of(), options.getReasoningEfforts());
            assertEquals(List.of(), options.getContextWindows());
            assertNull(options.getDefaultModel());
            assertNull(options.getDefaultCreateModel());
            assertNull(options.getDefaultReasoningEffort());
            assertNull(options.getDefaultContextWindow());
            assertEquals("platform", options.getDefaultMemoryMode());
        }
        verifyNoInteractions(providerModelCatalogService);
    }

    @Test
    void getExecutorLaunchOptionsRejectsClientKindsThePageHides() {
        for (String kind : List.of("CURSOR_CLI", "QODER_CLOUD_AGENT")) {
            BizException exception = assertThrows(BizException.class, () -> call(principal,
                    "autowonder.get_executor_launch_options", Map.of("clientKind", kind)), kind);

            assertEquals("27003", exception.getCode(), kind);
            assertTrue(exception.getMessage().contains("clientKind 仅支持 QODER_CLI/QODER_CN_CLI/CLAUDE_CODE/CODEX_CLI"),
                    exception.getMessage());
        }
        verifyNoInteractions(providerModelCatalogService);
    }

    @Test
    void createExecutorForwardsEveryLaunchValueToThePersistingService() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorService.create(eq(5L), any(CreateExecutorRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(issued(9L, 5L, "dev-machine-01", "awexec_plain", "QODER_CN_CLI",
                        "none", "lite", "low", "400000"));

        CreatedExecutorVO created = (CreatedExecutorVO) call(admin, "autowonder.create_executor",
                Map.of("agentId", 5L, "name", "dev-machine-01", "clientKind", "qoder_cn_cli",
                        "memoryMode", "none", "model", "lite", "reasoningEffort", "low",
                        "contextWindow", "400000"));

        assertEquals(9L, created.getId());
        assertEquals(5L, created.getAgentId());
        assertEquals("awexec_plain", created.getToken());
        assertEquals("QODER_CN_CLI", created.getClientKind());
        // 响应回显数据库里已保存的启动值，而不是本次调用内部临时算出来的值
        assertEquals("none", created.getMemoryMode());
        assertEquals("lite", created.getModel());
        assertEquals("low", created.getReasoningEffort());
        assertEquals("400000", created.getContextWindow());

        ArgumentCaptor<CreateExecutorRequest> captor = ArgumentCaptor.forClass(CreateExecutorRequest.class);
        verify(executorService).create(eq(5L), captor.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals("dev-machine-01", captor.getValue().getName());
        assertEquals("QODER_CN_CLI", captor.getValue().getClientKind());
        assertEquals("none", captor.getValue().getMemoryMode());
        assertEquals("lite", captor.getValue().getModel());
        assertEquals("low", captor.getValue().getReasoningEffort());
        assertEquals("400000", captor.getValue().getContextWindow());
    }

    @Test
    void createExecutorAcceptsClaudeAndCodexAndForwardsLaunchValues() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        for (String[] pair : new String[][]{{"CLAUDE_CODE", "claude"}, {"CODEX_CLI", "codex"}}) {
            String clientKind = pair[0];
            String name = pair[1] + "-executor";
            when(executorService.create(eq(5L), any(CreateExecutorRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                    .thenReturn(issued(9L, 5L, name, "awexec_plain", clientKind,
                            "provider-local", null, null, null));

            CreatedExecutorVO created = (CreatedExecutorVO) call(admin, "autowonder.create_executor",
                    Map.of("agentId", 5L, "name", name, "clientKind", clientKind,
                            "memoryMode", "provider-local", "maxConcurrentDispatches", 7,
                            "extraArgs", "--debug", "prefixCommand", "SHELL=/bin/bash"));

            assertEquals(clientKind, created.getClientKind());
            assertEquals("provider-local", created.getMemoryMode());
            ArgumentCaptor<CreateExecutorRequest> captor = ArgumentCaptor.forClass(CreateExecutorRequest.class);
            verify(executorService).create(eq(5L), captor.capture(), eq(WORKSPACE_ID), eq(USER_ID));
            assertEquals(name, captor.getValue().getName());
            assertEquals(clientKind, captor.getValue().getClientKind());
            assertEquals("provider-local", captor.getValue().getMemoryMode());
            assertEquals(7, captor.getValue().getMaxConcurrentDispatches());
            assertEquals("--debug", captor.getValue().getExtraArgs());
            assertEquals("SHELL=/bin/bash", captor.getValue().getPrefixCommand());
            // claude/codex 不是 Qoder 家族，不传模型三字段，转发时也必须为空
            assertNull(captor.getValue().getModel());
            assertNull(captor.getValue().getReasoningEffort());
            assertNull(captor.getValue().getContextWindow());
            clearInvocations(executorService);
        }
    }

    @Test
    void createExecutorPassesThePrefixCommandToTheService() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorService.create(eq(5L), any(CreateExecutorRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(issued(9L, 5L, "dev-machine-01", "awexec_plain"));

        call(admin, "autowonder.create_executor", Map.of("agentId", 5L, "name", "dev-machine-01",
                "clientKind", "QODER_CLI", "prefixCommand", "SHELL=/bin/bash"));

        ArgumentCaptor<CreateExecutorRequest> captor = ArgumentCaptor.forClass(CreateExecutorRequest.class);
        verify(executorService).create(eq(5L), captor.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals("SHELL=/bin/bash", captor.getValue().getPrefixCommand());
    }

    @Test
    void createExecutorLeavesOmittedLaunchValuesForTheServiceToResolve() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorService.create(eq(5L), any(CreateExecutorRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(issued(9L, 5L, "dev-machine-01", "awexec_plain"));

        CreatedExecutorVO created = (CreatedExecutorVO) call(admin, "autowonder.create_executor",
                Map.of("agentId", 5L, "name", "dev-machine-01", "clientKind", "QODER_CLI"));

        ArgumentCaptor<CreateExecutorRequest> captor = ArgumentCaptor.forClass(CreateExecutorRequest.class);
        verify(executorService).create(eq(5L), captor.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        // MCP 不自己填默认值：缺省的启动值由服务端解析后与执行器一并落库，避免两个入口的默认值分叉
        assertNull(captor.getValue().getMemoryMode());
        assertNull(captor.getValue().getModel());
        assertNull(captor.getValue().getReasoningEffort());
        assertNull(captor.getValue().getContextWindow());

        assertEquals("platform", created.getMemoryMode());
        assertEquals("auto", created.getModel());
        assertEquals("medium", created.getReasoningEffort());
        assertEquals("260000", created.getContextWindow());
        verifyNoInteractions(providerModelCatalogService);
    }

    @Test
    void createExecutorRejectsNonCreatableClientKinds() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        List<Map<String, Object>> cases = List.of(
                Map.of("agentId", 5L, "name", "n", "clientKind", "CURSOR_CLI"),
                Map.of("agentId", 5L, "name", "n", "clientKind", "QODER_CLOUD_AGENT"));

        for (Map<String, Object> args : cases) {
            BizException exception = assertThrows(BizException.class,
                    () -> call(admin, "autowonder.create_executor", args));
            assertEquals("27003", exception.getCode(), String.valueOf(args));
            assertTrue(exception.getMessage().contains("clientKind 仅支持"), String.valueOf(args));
        }

        // 客户端类型不合法时不能留下一个已创建的执行器和一个已签发的 Token
        verify(executorService, never()).create(anyLong(), any(), anyLong(), anyLong());
        verifyNoInteractions(providerModelCatalogService);
    }

    @Test
    void createExecutorSurfacesTheServicesRefusalOfAnUnavailableModel() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorService.create(eq(5L), any(CreateExecutorRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenThrow(new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_MODEL_INVALID,
                        "模型 removed-model 已不可用，请重新选择"));

        BizException exception = assertThrows(BizException.class, () -> call(admin, "autowonder.create_executor",
                Map.of("agentId", 5L, "name", "dev-machine-01", "clientKind", "QODER_CLI",
                        "model", "removed-model")));

        // 启动值的校验与落库在服务端同一处完成，MCP 不再读 Redis 目录把过期模型悄悄换成别的
        assertEquals("17006", exception.getCode());
        assertTrue(exception.getMessage().contains("removed-model"), exception.getMessage());
        verifyNoInteractions(providerModelCatalogService);
    }

    @Test
    void createExecutorRejectsMissingRequiredArguments() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        List<Map<String, Object>> cases = List.of(
                Map.of("name", "n", "clientKind", "QODER_CLI"),
                Map.of("agentId", 5L, "clientKind", "QODER_CLI"),
                Map.of("agentId", 5L, "name", "n"));

        for (Map<String, Object> args : cases) {
            BizException exception = assertThrows(BizException.class,
                    () -> call(admin, "autowonder.create_executor", args));
            assertEquals("27003", exception.getCode(), String.valueOf(args));
        }

        verify(executorService, never()).create(anyLong(), any(), anyLong(), anyLong());
    }

    @Test
    void buildExecutorLaunchCommandGeneratesThePageIdenticalCommandFromTheStoredConfig() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorService.getDetail(9L, WORKSPACE_ID)).thenReturn(executor(9L, 5L, "QODER_CLI"));
        when(executorService.getToken(9L, WORKSPACE_ID)).thenReturn("awexec_plain");
        stubPersistedLaunchConfig("qmodel_latest", "platform", "medium", "260000");

        ExecutorLaunchCommandVO command = (ExecutorLaunchCommandVO) call(admin,
                "autowonder.build_executor_launch_command", Map.of("id", 9L));

        assertEquals("NODE_USE_SYSTEM_CA=1 npx -y autowonder@0.2.152 connect "
                + "--ws-url wss://auto-wonder.example.com/ws/executor "
                + "--token awexec_plain --executor-id 9 --provider qoder --memory-mode platform --max-tasks 10 "
                + "--model qmodel_latest --reasoning-effort medium --context-window 260000", command.getCommand());
        assertEquals(9L, command.getExecutorId());
        assertEquals("qoder", command.getProvider());
        assertEquals("platform", command.getMemoryMode());
        assertEquals("qmodel_latest", command.getModel());
        assertEquals("medium", command.getReasoningEffort());
        assertEquals("260000", command.getContextWindow());
        assertEquals("wss://auto-wonder.example.com/ws/executor", command.getWsUrl());
        assertEquals("0.2.152", command.getRuntimeVersion());
        assertEquals("posix", command.getOs());
        assertFalse(command.isDebug());
        assertNull(command.getShell());
        // 生成命令只读数据库：既不回写配置，也不读 Redis 模型目录
        verify(executorLaunchConfigService, never()).updateConfig(anyLong(), anyLong(), any(), anyLong());
        verifyNoInteractions(providerModelCatalogService);
    }

    @Test
    void buildExecutorLaunchCommandRejectsEveryLaunchOverride() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        Map<String, Object> overrides = Map.of("memoryMode", "none", "model", "qmodel_latest",
                "reasoningEffort", "high", "contextWindow", "1000000");

        for (Map.Entry<String, Object> override : overrides.entrySet()) {
            BizException exception = assertThrows(BizException.class, () -> call(admin,
                    "autowonder.build_executor_launch_command",
                    Map.of("id", 9L, override.getKey(), override.getValue())), override.getKey());
            assertEquals("17008", exception.getCode(), override.getKey());
            // 老脚本要被指到正确的修改入口，而不是拿到一条与数据库不符的命令
            assertTrue(exception.getMessage().contains(override.getKey()), exception.getMessage());
            assertTrue(exception.getMessage().contains("autowonder.update_executor_launch_config"),
                    exception.getMessage());
        }

        verifyNoInteractions(executorService);
        verifyNoInteractions(executorLaunchConfigService);

        when(executorService.getDetail(9L, WORKSPACE_ID)).thenReturn(executor(9L, 5L, "QODER_CLI"));
        when(executorService.getToken(9L, WORKSPACE_ID)).thenReturn("awexec_plain");
        stubPersistedLaunchConfig("qmodel_latest", "platform", "medium", "260000");

        // 空串等同于未传：老脚本里留下的空占位不会误报成覆盖
        ExecutorLaunchCommandVO blank = (ExecutorLaunchCommandVO) call(admin,
                "autowonder.build_executor_launch_command", Map.of("id", 9L, "model", "  "));
        assertEquals("qmodel_latest", blank.getModel());
    }

    @Test
    void buildExecutorLaunchCommandAppliesOutputOptionsWithoutTouchingTheStoredConfig() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorService.getDetail(9L, WORKSPACE_ID)).thenReturn(executor(9L, 5L, "QODER_CLI"));
        when(executorService.getToken(9L, WORKSPACE_ID)).thenReturn("awexec_plain");
        stubPersistedLaunchConfig("qmodel_latest", "platform", "medium", "260000");

        ExecutorLaunchCommandVO command = (ExecutorLaunchCommandVO) call(admin,
                "autowonder.build_executor_launch_command",
                Map.of("id", 9L, "os", "windows", "debug", true));

        assertEquals("windows", command.getOs());
        assertTrue(command.isDebug());
        assertEquals("powershell", command.getShell());
        assertTrue(command.getCommand().startsWith("powershell -NoProfile -EncodedCommand "));
        // debug 只加 --debug：命令里不能再有第二条把控制台输出抄进文件的管道
        String decoded = new String(java.util.Base64.getDecoder().decode(
                command.getCommand().substring("powershell -NoProfile -EncodedCommand ".length())),
                java.nio.charset.StandardCharsets.UTF_16LE);
        assertTrue(decoded.endsWith("--debug"), decoded);
        assertFalse(decoded.contains("Tee-Object"), decoded);
        // os/debug/shell 只决定输出格式，绝不能被写回启动配置
        verify(executorLaunchConfigService, never()).updateConfig(anyLong(), anyLong(), any(), anyLong());
    }

    @Test
    void buildExecutorLaunchCommandOmitsQoderFlagsForLegacyExecutors() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorService.getDetail(9L, WORKSPACE_ID)).thenReturn(executor(9L, 5L, "CLAUDE_CODE"));
        when(executorService.getToken(9L, WORKSPACE_ID)).thenReturn("awexec_plain");
        stubPersistedLaunchConfig(null, "provider-local", null, null);

        ExecutorLaunchCommandVO command = (ExecutorLaunchCommandVO) call(admin,
                "autowonder.build_executor_launch_command", Map.of("id", 9L));

        assertEquals("claude", command.getProvider());
        assertNull(command.getModel());
        assertNull(command.getReasoningEffort());
        assertNull(command.getContextWindow());
        assertTrue(command.getCommand().contains("--memory-mode provider-local"), command.getCommand());
        assertFalse(command.getCommand().contains("--token-aware-enable"));
        assertFalse(command.getCommand().contains("--model"));
        verifyNoInteractions(providerModelCatalogService);
    }

    @Test
    void buildExecutorLaunchCommandSurfacesAnUnusableStoredConfig() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorService.getDetail(9L, WORKSPACE_ID)).thenReturn(executor(9L, 5L, "QODER_CLI"));
        when(executorService.getToken(9L, WORKSPACE_ID)).thenReturn("awexec_plain");

        // 从未保存过启动配置的执行器只能如实报错，不能用系统默认值拼出一条看着能跑的命令
        // doThrow 形式：requireCompleteConfig 已被打桩成抛异常，when(...) 再调一次会把异常抛到断言之外
        doThrow(new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_INCOMPLETE))
                .when(executorLaunchConfigService).requireCompleteConfig(9L, WORKSPACE_ID);
        BizException incomplete = assertThrows(BizException.class, () -> call(admin,
                "autowonder.build_executor_launch_command", Map.of("id", 9L)));
        assertEquals("17007", incomplete.getCode());

        // 已保存的模型被目录下架时点名该模型，操作者才知道要重新保存什么
        doThrow(new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_MODEL_INVALID,
                "已保存的模型 removed-model 已不可用，请重新选择并保存启动配置"))
                .when(executorLaunchConfigService).requireCompleteConfig(9L, WORKSPACE_ID);
        BizException rotated = assertThrows(BizException.class, () -> call(admin,
                "autowonder.build_executor_launch_command", Map.of("id", 9L)));
        assertEquals("17006", rotated.getCode());
        assertTrue(rotated.getMessage().contains("removed-model"), rotated.getMessage());

        verify(executorLaunchConfigService, never()).updateConfig(anyLong(), anyLong(), any(), anyLong());
        verifyNoInteractions(providerModelCatalogService);
    }

    @Test
    void getExecutorLaunchConfigReturnsTheStoredRowVerbatim() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        ExecutorLaunchConfigVO neverConfigured = storedConfig(1, null, null, null, null);
        when(executorLaunchConfigService.readStoredConfig(9L, WORKSPACE_ID)).thenReturn(neverConfigured);

        assertSame(neverConfigured, call(admin, "autowonder.get_executor_launch_config", Map.of("id", 9L)));

        // 只读工具不补默认值、不修复被下架的模型、不回写这一行
        verify(executorLaunchConfigService, never()).updateConfig(anyLong(), anyLong(), any(), anyLong());
        verifyNoInteractions(providerModelCatalogService);
        verifyNoInteractions(executorService);
    }

    @Test
    void getExecutorLaunchConfigSurfacesAMissingExecutor() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorLaunchConfigService.readStoredConfig(9L, WORKSPACE_ID))
                .thenThrow(new BizException(ErrorCode.EXECUTOR_NOT_FOUND));

        BizException exception = assertThrows(BizException.class,
                () -> call(admin, "autowonder.get_executor_launch_config", Map.of("id", 9L)));

        assertEquals("17001", exception.getCode());
    }

    @Test
    void updateExecutorLaunchConfigReturnsWhatTheDatabaseNowHolds() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        ExecutorLaunchConfigVO saved = storedConfig(4, "lite", "provider-local", "low", "400000");
        when(executorLaunchConfigService.updateConfig(eq(9L), eq(WORKSPACE_ID),
                any(UpdateExecutorLaunchConfigRequest.class), eq(USER_ID))).thenReturn(saved);

        Object result = call(admin, "autowonder.update_executor_launch_config",
                Map.of("id", 9L, "version", 3, "memoryMode", "provider-local", "model", "lite",
                        "reasoningEffort", "low", "contextWindow", "400000", "maxConcurrentDispatches", 5, "modelUpgradePolicy",
                        Map.of("enabled", true, "levels", List.of(Map.of("entryCount", 3, "model", "best")))));

        assertSame(saved, result);

        ArgumentCaptor<UpdateExecutorLaunchConfigRequest> captor =
                ArgumentCaptor.forClass(UpdateExecutorLaunchConfigRequest.class);
        verify(executorLaunchConfigService).updateConfig(eq(9L), eq(WORKSPACE_ID), captor.capture(), eq(USER_ID));
        assertEquals(3, captor.getValue().getVersion());
        assertEquals(5, captor.getValue().getMaxConcurrentDispatches());
        assertEquals("provider-local", captor.getValue().getMemoryMode());
        assertEquals("lite", captor.getValue().getModel());
        assertEquals("low", captor.getValue().getReasoningEffort());
        assertEquals("400000", captor.getValue().getContextWindow());
        assertTrue(captor.getValue().getModelUpgradePolicy().isEnabled());
        assertEquals(3, captor.getValue().getModelUpgradePolicy().getLevels().get(0).getEntryCount());
        assertEquals("best", captor.getValue().getModelUpgradePolicy().getLevels().get(0).getModel());
        verifyNoInteractions(providerModelCatalogService);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"0.3.38", ""})
    void updateExecutorLaunchConfigForwardsVersionPinsAndExplicitUnpinAlongsideModelPolicy(String version) {
        Map<String, Object> input = new HashMap<>();
        input.put("id", 9L);
        input.put("version", 3);
        input.put("runtimeVersion", version);
        input.put("modelUpgradePolicy", Map.of("enabled", false, "levels", List.of()));
        call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.update_executor_launch_config", input);

        ArgumentCaptor<UpdateExecutorLaunchConfigRequest> captor =
                ArgumentCaptor.forClass(UpdateExecutorLaunchConfigRequest.class);
        verify(executorLaunchConfigService).updateConfig(eq(9L), eq(WORKSPACE_ID), captor.capture(), eq(USER_ID));
        assertEquals(version, captor.getValue().getRuntimeVersion());
        verify(executorLaunchConfigService, never()).updateModelUpgradePolicy(anyLong(), anyLong(), any(), anyLong());
        McpToolVO tool = service.listTools().stream()
                .filter(value -> value.getName().equals("autowonder.update_executor_launch_config"))
                .findFirst().orElseThrow();
        assertEquals("string", property(tool.getInputSchema(), "runtimeVersion").get("type"));
    }

    @Test
    void updateExecutorLaunchConfigForwardsTheLegacyRecoveryClientKind() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        ExecutorLaunchConfigVO saved = storedConfig(4, "auto", "platform", "medium", "260000");
        when(executorLaunchConfigService.updateConfig(eq(9L), eq(WORKSPACE_ID),
                any(UpdateExecutorLaunchConfigRequest.class), eq(USER_ID))).thenReturn(saved);

        Object result = call(admin, "autowonder.update_executor_launch_config",
                Map.of("id", 9L, "version", 3, "clientKind", "QODER_CN_CLI"));

        assertSame(saved, result);

        // 历史缺类型执行器的恢复入口：补选的类型要随启动配置一并透传到服务层
        ArgumentCaptor<UpdateExecutorLaunchConfigRequest> captor =
                ArgumentCaptor.forClass(UpdateExecutorLaunchConfigRequest.class);
        verify(executorLaunchConfigService).updateConfig(eq(9L), eq(WORKSPACE_ID), captor.capture(), eq(USER_ID));
        assertEquals("QODER_CN_CLI", captor.getValue().getClientKind());
    }

    @Test
    void updateExecutorLaunchConfigNamesTheToolToReadTheVersionFrom() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);

        BizException exception = assertThrows(BizException.class, () -> call(admin,
                "autowonder.update_executor_launch_config", Map.of("id", 9L, "model", "auto")));

        assertEquals("27003", exception.getCode());
        assertTrue(exception.getMessage().contains("autowonder.get_executor_launch_config"),
                exception.getMessage());
        // 缺版本号就是一次盲写，连启动配置服务都不该被触达
        verifyNoInteractions(executorLaunchConfigService);
    }

    @Test
    void updateExecutorLaunchConfigSurfacesAStaleVersionAndAnInvalidValue() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorLaunchConfigService.updateConfig(eq(9L), eq(WORKSPACE_ID),
                any(UpdateExecutorLaunchConfigRequest.class), eq(USER_ID)))
                .thenThrow(new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_VERSION_CONFLICT))
                .thenThrow(new BizException(ErrorCode.EXECUTOR_LAUNCH_CONFIG_MODEL_INVALID,
                        "模型 removed-model 已不可用，请重新选择"));

        // 并发保存冲突与非法取值都要显式报错，不能悄悄换成别的值后返回成功
        assertEquals("17005", assertThrows(BizException.class, () -> call(admin,
                "autowonder.update_executor_launch_config", Map.of("id", 9L, "version", 3))).getCode());

        BizException invalid = assertThrows(BizException.class, () -> call(admin,
                "autowonder.update_executor_launch_config",
                Map.of("id", 9L, "version", 3, "model", "removed-model")));
        assertEquals("17006", invalid.getCode());
        assertTrue(invalid.getMessage().contains("removed-model"), invalid.getMessage());
        verifyNoInteractions(providerModelCatalogService);
    }

    @Test
    void updateExecutorLaunchConfigPassesExtraArgsToTheService() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorLaunchConfigService.updateConfig(eq(9L), eq(WORKSPACE_ID),
                any(UpdateExecutorLaunchConfigRequest.class), eq(USER_ID)))
                .thenReturn(storedConfig(4, "qfmodel", "platform", "medium", "260000"));

        call(admin, "autowonder.update_executor_launch_config",
                Map.of("id", 9L, "version", 3, "extraArgs", "--model my-model"));

        // 扩展参数是启动配置的一部分，MCP 写入必须与页面走同一条落库路径
        ArgumentCaptor<UpdateExecutorLaunchConfigRequest> captor =
                ArgumentCaptor.forClass(UpdateExecutorLaunchConfigRequest.class);
        verify(executorLaunchConfigService).updateConfig(eq(9L), eq(WORKSPACE_ID), captor.capture(), eq(USER_ID));
        assertEquals("--model my-model", captor.getValue().getExtraArgs());
    }

    @Test
    void updateExecutorLaunchConfigPassesThePrefixCommandToTheService() {
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        when(executorLaunchConfigService.updateConfig(eq(9L), eq(WORKSPACE_ID),
                any(UpdateExecutorLaunchConfigRequest.class), eq(USER_ID)))
                .thenReturn(storedConfig(4, "qfmodel", "platform", "medium", "260000"));

        call(admin, "autowonder.update_executor_launch_config",
                Map.of("id", 9L, "version", 3, "prefixCommand", "SHELL=/bin/bash"));

        ArgumentCaptor<UpdateExecutorLaunchConfigRequest> captor =
                ArgumentCaptor.forClass(UpdateExecutorLaunchConfigRequest.class);
        verify(executorLaunchConfigService).updateConfig(eq(9L), eq(WORKSPACE_ID), captor.capture(), eq(USER_ID));
        assertEquals("SHELL=/bin/bash", captor.getValue().getPrefixCommand());
    }

    private ExecutorLaunchConfigVO storedConfig(int version, String model, String memoryMode,
            String reasoningEffort, String contextWindow) {
        ExecutorLaunchConfigVO vo = new ExecutorLaunchConfigVO();
        vo.setModel(model);
        vo.setMemoryMode(memoryMode);
        vo.setReasoningEffort(reasoningEffort);
        vo.setContextWindow(contextWindow);
        vo.setVersion(version);
        return vo;
    }

    /** Stubs the persisted row the command generator reads, so no launch value can come from the caller. */
    private void stubPersistedLaunchConfig(String model, String memoryMode, String reasoningEffort,
            String contextWindow) {
        ExecutorLaunchConfigService.LaunchConfig config = new ExecutorLaunchConfigService.LaunchConfig();
        config.model = model;
        config.memoryMode = memoryMode;
        config.reasoningEffort = reasoningEffort;
        config.contextWindow = contextWindow;
        when(executorLaunchConfigService.requireCompleteConfig(9L, WORKSPACE_ID)).thenReturn(config);
    }

    @Test
    void dispatchCredentialCannotManageExecutorsEvenWithAdminWorkspaceAccess() {
        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, WORKSPACE_ID, 99L, 40014L));
        McpAccessTokenService.Principal dispatchAdmin = new McpAccessTokenService.Principal(
                WORKSPACE_ID, USER_ID, -321L, WorkspaceAccessLevel.ADMIN,
                McpAccessTokenService.CredentialType.DISPATCH);
        Map<String, Object> args =
                Map.of("id", 9L, "agentId", 5L, "name", "n", "clientKind", "QODER_CLI", "version", 1);

        // 启动配置是页面维护的操作者状态，派发凭证只能看到执行器列表
        for (String tool : List.of("autowonder.create_executor", "autowonder.get_executor_token",
                "autowonder.delete_executor", "autowonder.build_executor_launch_command",
                "autowonder.get_executor_launch_config", "autowonder.update_executor_launch_config")) {
            BizException exception = assertThrows(BizException.class, () -> call(dispatchAdmin, tool, args));
            assertEquals("10403", exception.getCode(), tool);
        }

        verifyNoInteractions(executorService);
        verifyNoInteractions(executorLaunchConfigService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void dispatchCredentialKeepsReadOnlyExecutorVisibility() {
        when(executorService.listAll(WORKSPACE_ID, null)).thenReturn(List.of(executor(9L, 5L, "QODER_CLI")));

        List<ExecutorVO> executors =
                (List<ExecutorVO>) call(dispatchPrincipal(), "autowonder.list_executors", Map.of());

        assertEquals(1, executors.size());
        assertEquals(9L, executors.get(0).getId());
    }

    @Test
    @SuppressWarnings("unchecked")
    void executorToolsFailClosedWhenDependenciesAreUnavailable() {
        ReflectionTestUtils.setField(service, "executorService", null);
        ReflectionTestUtils.setField(service, "executorLaunchOptionsService", null);
        ReflectionTestUtils.setField(service, "executorLaunchCommandService", null);
        ReflectionTestUtils.setField(service, "executorLaunchConfigService", null);
        McpAccessTokenService.Principal admin = principal(WorkspaceAccessLevel.ADMIN);
        Map<String, Object> args =
                Map.of("id", 9L, "agentId", 5L, "name", "n", "clientKind", "QODER_CLI", "version", 1);

        for (String tool : List.of("autowonder.list_executors", "autowonder.get_executor",
                "autowonder.get_executor_launch_options", "autowonder.create_executor",
                "autowonder.get_executor_token", "autowonder.delete_executor",
                "autowonder.build_executor_launch_command", "autowonder.get_executor_launch_config",
                "autowonder.update_executor_launch_config")) {
            BizException exception = assertThrows(BizException.class, () -> call(admin, tool, args));
            assertEquals("10000", exception.getCode(), tool);
        }

        List<SelectOptionVO> kinds =
                (List<SelectOptionVO>) call(admin, "autowonder.list_executor_client_kinds", Map.of());
        assertEquals(List.of("QODER_CLI", "QODER_CN_CLI", "CLAUDE_CODE", "CODEX_CLI"),
                kinds.stream().map(SelectOptionVO::getValue).toList());
    }

    @SuppressWarnings("unchecked")
    private List<String> enumValues(String tool, String propertyName) {
        return (List<String>) property(schemaFor(tool), propertyName).get("enum");
    }

    private ExecutorVO executor(long id, long agentId, String clientKind) {
        ExecutorVO vo = new ExecutorVO();
        vo.setId(id);
        vo.setAgentId(agentId);
        vo.setAgentName("Alpha");
        vo.setName("executor-" + id);
        vo.setClientKind(clientKind);
        vo.setStatus("ONLINE");
        return vo;
    }

    private IssuedExecutorVO issued(long id, long agentId, String name, String token) {
        return issued(id, agentId, name, token, "QODER_CLI", "platform", "auto", "medium", "260000");
    }

    /** The create response echoes the persisted row, so the stub has to carry the launch values it saved. */
    private IssuedExecutorVO issued(long id, long agentId, String name, String token, String clientKind,
            String memoryMode, String model, String reasoningEffort, String contextWindow) {
        IssuedExecutorVO vo = new IssuedExecutorVO();
        vo.setId(id);
        vo.setAgentId(agentId);
        vo.setName(name);
        vo.setToken(token);
        vo.setClientKind(clientKind);
        vo.setMemoryMode(memoryMode);
        vo.setModel(model);
        vo.setReasoningEffort(reasoningEffort);
        vo.setContextWindow(contextWindow);
        vo.setConfigVersion(1);
        return vo;
    }

    @Test
    void workflowConversationOnlySeesTheSubmissionTool() {
        var guard = mock(com.aliyun.autowonder.squad.workflow.SquadWorkflowSubmissionGuard.class);
        ReflectionTestUtils.setField(service, "squadWorkflowGuard", guard);
        when(guard.isWorkflowConversation(WORKSPACE_ID, 500L)).thenReturn(true);
        var caller = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 500L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);

        var tools = service.listTools(caller);

        assertEquals(List.of("autowonder.submit_squad_workflow"),
                tools.stream().map(McpToolVO::getName).toList());
        McpToolVO tool = tools.get(0);
        assertEquals(List.of("generationId", "attemptId", "submissionId", "payloadJson"),
                tool.getInputSchema().get("required"));
        assertTrue(properties(tool.getOutputSchema()).keySet().containsAll(List.of(
                "schemaVersion", "generationId", "attemptId", "retryable",
                "remainingRepairAttempts", "errorsTruncated", "repairInstruction", "graph", "errors")));
        // 隔离会话不解析工作空间描述，也不暴露任何项目读写工具。
        verifyNoInteractions(workspaceService);
    }

    @Test
    void workflowConversationCannotCallProjectToolsEvenIfItKnowsTheirNames() {
        var guard = mock(com.aliyun.autowonder.squad.workflow.SquadWorkflowSubmissionGuard.class);
        ReflectionTestUtils.setField(service, "squadWorkflowGuard", guard);
        when(guard.isWorkflowConversation(WORKSPACE_ID, 500L)).thenReturn(true);
        var caller = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 500L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);

        BizException failure = assertThrows(BizException.class,
                () -> service.call(caller, "autowonder.list_workitems", Map.of()));

        assertEquals(ErrorCode.NO_PERMISSION.getCode(), failure.getCode());
        verify(guard, never()).submit(any(), any());
        verifyNoInteractions(workspaceService);
    }

    @Test
    void conversationCredentialsOutsideTheWorkflowChannelKeepTheirNormalCatalog() {
        var guard = mock(com.aliyun.autowonder.squad.workflow.SquadWorkflowSubmissionGuard.class);
        ReflectionTestUtils.setField(service, "squadWorkflowGuard", guard);
        when(guard.isWorkflowConversation(anyLong(), anyLong())).thenReturn(false);

        var tools = service.listTools(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY));

        assertFalse(tools.isEmpty());
        assertTrue(tools.stream().noneMatch(tool ->
                "autowonder.submit_squad_workflow".equals(tool.getName())));
    }

    @Test
    void duplicateIntentConversationSeesNoToolsAtAll() {
        var duplicateService = mock(com.aliyun.autowonder.workitem.duplicate.WorkitemDuplicateService.class);
        ReflectionTestUtils.setField(service, "workitemDuplicateService", duplicateService);
        when(duplicateService.isIntentConversation(WORKSPACE_ID, 500L)).thenReturn(true);
        var caller = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 500L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);

        assertTrue(service.listTools(caller).isEmpty());
        verifyNoInteractions(workspaceService);
    }

    @Test
    void duplicateIntentConversationCannotCallAnyToolEvenByName() {
        var duplicateService = mock(com.aliyun.autowonder.workitem.duplicate.WorkitemDuplicateService.class);
        ReflectionTestUtils.setField(service, "workitemDuplicateService", duplicateService);
        when(duplicateService.isIntentConversation(WORKSPACE_ID, 500L)).thenReturn(true);
        var caller = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 500L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);

        for (String tool : List.of("autowonder.get_workitem", "autowonder.list_workitems",
                "autowonder.list_workitem_documents")) {
            BizException failure = assertThrows(BizException.class,
                    () -> service.call(caller, tool, Map.of()));
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), failure.getCode());
        }
        verifyNoInteractions(workspaceService);
    }

    @Test
    void conversationsOutsideDuplicateDetectionKeepTheirNormalCatalog() {
        var duplicateService = mock(com.aliyun.autowonder.workitem.duplicate.WorkitemDuplicateService.class);
        ReflectionTestUtils.setField(service, "workitemDuplicateService", duplicateService);
        when(duplicateService.isIntentConversation(anyLong(), anyLong())).thenReturn(false);

        var tools = service.listTools(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY));

        assertFalse(tools.isEmpty());
    }

    @Test
    void submissionToolRoutesToTheWorkflowGuardBeforeAnyGenericAccessCheck() {
        var guard = mock(com.aliyun.autowonder.squad.workflow.SquadWorkflowSubmissionGuard.class);
        ReflectionTestUtils.setField(service, "squadWorkflowGuard", guard);
        var caller = scopedPrincipal(WorkspaceAccessLevel.READ_ONLY);
        var feedback = new com.aliyun.autowonder.squad.workflow.WorkflowFeedback(
                "ACCEPTED", "sub-1", List.of(), "ok", null);
        Map<String, Object> args = Map.of("generationId", "321", "attemptId", "attempt-1",
                "submissionId", "sub-1", "payloadJson", "{}");
        when(guard.submit(caller, args)).thenReturn(feedback);

        assertSame(feedback, service.call(caller, "autowonder.submit_squad_workflow", args));
        verify(guard).submit(caller, args);
        verifyNoInteractions(workspaceService);
    }

    @Test
    void submissionToolOutputSchemaMatchesEveryFeedbackShapeTheServiceEmits() {
        var guard = mock(com.aliyun.autowonder.squad.workflow.SquadWorkflowSubmissionGuard.class);
        ReflectionTestUtils.setField(service, "squadWorkflowGuard", guard);
        when(guard.isWorkflowConversation(WORKSPACE_ID, 500L)).thenReturn(true);
        var caller = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 500L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);

        Map<String, Object> output = service.listTools(caller).get(0).getOutputSchema();
        Map<String, Object> props = properties(output);

        // A strict MCP client rejected the whole REJECTED feedback with
        // "-32602 data/submissionId must be string" because validator-local feedback carried a null
        // id. Both outcomes now fill every non-nullable field, so the serialized record must match
        // the declared schema; only graph may be null (it is declared nullable).
        var rejected = new com.aliyun.autowonder.squad.workflow.WorkflowFeedback(
                com.aliyun.autowonder.squad.workflow.WorkflowFeedback.REJECTED, "sub-1",
                List.of(new com.aliyun.autowonder.squad.workflow.WorkflowValidationError(
                        "TYPE_MISMATCH", "", "result must be a JSON object", "a JSON object")),
                "bad", null)
                .contextual("321", "attempt-1", 2, true, false, "repair-v1: fix the errors");
        var accepted = new com.aliyun.autowonder.squad.workflow.WorkflowFeedback(
                com.aliyun.autowonder.squad.workflow.WorkflowFeedback.ACCEPTED, "sub-2",
                List.of(), "ok", new ObjectMapper().createObjectNode())
                .contextual("321", "attempt-1", 0, false, false, "repair-v1: no repair needed");

        ObjectMapper mapper = new ObjectMapper();
        for (var feedback : List.of(rejected, accepted)) {
            JsonNode serialized = mapper.valueToTree(feedback);
            for (String field : List.of("schemaVersion", "status", "generationId", "attemptId",
                    "submissionId", "summary", "retryable", "remainingRepairAttempts",
                    "errorsTruncated", "repairInstruction", "graph")) {
                assertSerializedTypeAllowedBySchema(serialized, props, field);
            }
            assertTrue(serialized.get("errors").isArray(), "errors must serialize as an array");
        }
    }

    @Test
    void submissionToolIsDeniedWhenNoGuardIsWired() {
        var caller = scopedPrincipal(WorkspaceAccessLevel.ADMIN);

        BizException failure = assertThrows(BizException.class, () ->
                service.call(caller, "autowonder.submit_squad_workflow", Map.of()));

        assertEquals(ErrorCode.NO_PERMISSION.getCode(), failure.getCode());
    }

    private McpToolVO toolByName(String name) {
        return service.listTools().stream()
                .filter(tool -> name.equals(tool.getName()))
                .findFirst()
                .orElseThrow();
    }

    /** Only the derived attribution fields are in scope; the rest of the schema keeps its existing strictness. */
    @SuppressWarnings("unchecked")
    private void assertAttributionNullsAreNullable(JsonNode serialized,
            Map<String, Object> declaredProperties, String... fields) {
        List<String> violations = new ArrayList<>();
        for (String field : fields) {
            JsonNode value = serialized.get(field);
            if (value == null) {
                violations.add(field + " was dropped by the serializer");
                continue;
            }
            if (!value.isNull()) {
                violations.add(field + " did not serialize as null");
                continue;
            }
            Map<String, Object> declared = (Map<String, Object>) declaredProperties.get(field);
            if (declared == null) {
                violations.add(field + " is not declared in the outputSchema");
                continue;
            }
            Object type = declared.get("type");
            List<String> allowed = type instanceof List
                    ? (List<String>) type
                    : List.of(String.valueOf(type));
            if (!allowed.contains("null")) {
                violations.add(field + " declared as " + allowed);
            }
        }
        assertTrue(violations.isEmpty(),
                "outputSchema rejects the serialized squad attribution nulls: " + violations);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> outputProperties(McpToolVO tool) {
        return (Map<String, Object>) tool.getOutputSchema().get("properties");
    }

    /** Also stubs the membership lookup, since a personal token resolves its level per call. */
    @Test
    void createWorkitemReturnsExactTitleWarningsWithoutChangingTheWrite() {
        var duplicateService = mock(com.aliyun.autowonder.workitem.duplicate.WorkitemDuplicateService.class);
        ReflectionTestUtils.setField(service, "workitemDuplicateService", duplicateService);
        var created = new com.aliyun.autowonder.workitem.dto.WorkitemVO();
        created.setId(501L);
        created.setTitle("dup title");
        when(workitemService.create(any(), anyLong(), anyLong())).thenReturn(created);
        var warning = new com.aliyun.autowonder.workitem.duplicate.DuplicateMatchVO();
        warning.setId(44L);
        warning.setTitle("dup title");
        warning.setMatchType("EXACT_TITLE");
        when(duplicateService.exactWarnings(WORKSPACE_ID, "dup title", 501L)).thenReturn(
                new com.aliyun.autowonder.workitem.duplicate.WorkitemDuplicateService.ExactMatches(
                        List.of(warning), 60L, true));

        Object result = service.call(principal, "autowonder.create_workitem",
                Map.of("workspaceId", WORKSPACE_ID, "workType", "REQ", "title", "dup title",
                        "contentMd", "body"));

        var vo = (com.aliyun.autowonder.workitem.dto.WorkitemVO) result;
        assertEquals(List.of(warning), vo.getDuplicateWarnings());
        assertEquals(Long.valueOf(60), vo.getDuplicateWarningTotal());
        assertEquals(Boolean.TRUE, vo.getDuplicateWarningTruncated());
    }

    @Test
    void updateWorkitemWithoutTitleLeavesTitleChangeDetectionToTheService() {
        var duplicateService = mock(com.aliyun.autowonder.workitem.duplicate.WorkitemDuplicateService.class);
        ReflectionTestUtils.setField(service, "workitemDuplicateService", duplicateService);
        var updated = new com.aliyun.autowonder.workitem.dto.WorkitemVO();
        updated.setId(503L);
        updated.setTitle("unchanged title");
        when(workitemService.updateContent(eq(503L), isNull(), eq("new body"), anyLong(), anyLong()))
                .thenReturn(updated);
        when(duplicateService.exactWarnings(WORKSPACE_ID, "unchanged title", 503L))
                .thenReturn(new com.aliyun.autowonder.workitem.duplicate.WorkitemDuplicateService.ExactMatches(
                        List.of(), 0L, false));

        Object result = service.call(principal, "autowonder.update_workitem",
                Map.of("workspaceId", WORKSPACE_ID, "id", 503L, "contentMd", "new body"));

        // 只改正文时 title 保持 null：标题是否变化由 WorkitemService 判定，监听器据此跳过模型调用。
        verify(workitemService).updateContent(eq(503L), isNull(), eq("new body"), anyLong(), anyLong());
        assertEquals(List.of(), ((com.aliyun.autowonder.workitem.dto.WorkitemVO) result).getDuplicateWarnings());
    }

    @Test
    void updateWorkitemStillSucceedsWhenDuplicateLookupFails() {        var duplicateService = mock(com.aliyun.autowonder.workitem.duplicate.WorkitemDuplicateService.class);
        ReflectionTestUtils.setField(service, "workitemDuplicateService", duplicateService);
        var updated = new com.aliyun.autowonder.workitem.dto.WorkitemVO();
        updated.setId(502L);
        updated.setTitle("dup title");
        when(workitemService.updateContent(anyLong(), any(), any(), anyLong(), anyLong())).thenReturn(updated);
        when(duplicateService.exactWarnings(WORKSPACE_ID, "dup title", 502L))
                .thenThrow(new IllegalStateException("lookup failed"));

        Object result = service.call(principal, "autowonder.update_workitem",
                Map.of("workspaceId", WORKSPACE_ID, "id", 502L, "title", "dup title"));

        var vo = (com.aliyun.autowonder.workitem.dto.WorkitemVO) result;
        assertEquals(Long.valueOf(502), vo.getId());
        assertNull(vo.getDuplicateWarnings());
    }

    // ------------------------------------------------- workspace lifecycle tools

    @Test
    void personalWorkspaceLifecycleToolsAreOnlyInThePersonalCatalog() {
        Set<String> personalCatalog = service.listTools(McpAccessTokenService.Principal.personal(USER_ID, 1L))
                .stream().map(McpToolVO::getName).collect(java.util.stream.Collectors.toSet());
        assertTrue(personalCatalog.containsAll(WORKSPACE_LIFECYCLE_TOOLS));

        Set<String> conversationCatalog = service.listTools(scopedPrincipal(WorkspaceAccessLevel.ADMIN))
                .stream().map(McpToolVO::getName).collect(java.util.stream.Collectors.toSet());
        Set<String> dispatchCatalog = service.listTools(dispatchPrincipal(-321L))
                .stream().map(McpToolVO::getName).collect(java.util.stream.Collectors.toSet());
        for (String tool : WORKSPACE_LIFECYCLE_TOOLS) {
            assertFalse(conversationCatalog.contains(tool), tool);
            assertFalse(dispatchCatalog.contains(tool), tool);
        }
    }

    @Test
    void workspaceLifecycleToolsRejectTaskScopedCredentialsBeforeTouchingTheService() {
        BizException conversationFailure = assertThrows(BizException.class, () -> service.call(
                scopedPrincipal(WorkspaceAccessLevel.ADMIN), "autowonder.get_workspace",
                Map.of("workspaceId", WORKSPACE_ID)));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), conversationFailure.getCode());

        BizException dispatchFailure = assertThrows(BizException.class, () -> service.call(
                dispatchPrincipal(-321L), "autowonder.delete_workspace",
                Map.of("workspaceId", WORKSPACE_ID)));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), dispatchFailure.getCode());

        verify(workspaceService, never()).describeWorkspace(anyLong(), anyLong());
        verify(workspaceService, never()).deleteWorkspace(anyLong(), anyLong());
    }

    @Test
    void getWorkspaceReturnsDetailForThePersonalTokenOwner() {
        WorkspaceVO detail = new WorkspaceVO();
        detail.setId(WORKSPACE_ID);
        detail.setName("Acme");
        detail.setDescription("desc");
        detail.setBackground("bg");
        detail.setVersion(3);
        when(workspaceService.describeWorkspace(WORKSPACE_ID, USER_ID)).thenReturn(detail);

        Object result = call(principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.get_workspace",
                Map.of("workspaceId", WORKSPACE_ID));

        assertSame(detail, result);
        verify(workspaceService).describeWorkspace(WORKSPACE_ID, USER_ID);
    }

    @Test
    void getWorkspaceRejectsMissingAndInvalidWorkspaceIds() {
        var caller = principal(WorkspaceAccessLevel.READ_ONLY);
        BizException missing = assertThrows(BizException.class,
                () -> service.call(caller, "autowonder.get_workspace", Map.of()));
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), missing.getCode());

        for (Object invalid : List.of(0, -5)) {
            BizException failure = assertThrows(BizException.class,
                    () -> service.call(caller, "autowonder.get_workspace", Map.of("workspaceId", invalid)));
            assertEquals(ErrorCode.PARAM_INVALID.getCode(), failure.getCode());
        }
        BizException notANumber = assertThrows(BizException.class,
                () -> service.call(caller, "autowonder.get_workspace", Map.of("workspaceId", "abc")));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), notANumber.getCode());
        verify(workspaceService, never()).describeWorkspace(anyLong(), anyLong());
    }

    @Test
    void getWorkspacePropagatesMembershipAndUsabilityErrors() {
        var caller = principal(WorkspaceAccessLevel.READ_ONLY);
        when(workspaceService.describeWorkspace(WORKSPACE_ID, USER_ID))
                .thenThrow(new BizException(ErrorCode.WORKSPACE_NOT_MEMBER));
        assertEquals(ErrorCode.WORKSPACE_NOT_MEMBER.getCode(),
                assertThrows(BizException.class, () -> call(caller, "autowonder.get_workspace",
                        Map.of("workspaceId", WORKSPACE_ID))).getCode());

        doThrow(new BizException(ErrorCode.ORG_DELETED_OR_DISABLED))
                .when(workspaceService).describeWorkspace(WORKSPACE_ID, USER_ID);
        assertEquals(ErrorCode.ORG_DELETED_OR_DISABLED.getCode(),
                assertThrows(BizException.class, () -> call(caller, "autowonder.get_workspace",
                        Map.of("workspaceId", WORKSPACE_ID))).getCode());
    }

    @Test
    void createWorkspacePassesRawFormFieldsAndReturnsTheCreatedRow() {
        WorkspaceVO created = new WorkspaceVO();
        created.setId(501L);
        created.setName(" New Spot ");
        created.setVersion(0);
        when(workspaceService.create(any(CreateWorkspaceRequest.class), eq(USER_ID))).thenReturn(created);

        Object result = call(principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.create_workspace",
                Map.of("name", " New Spot ", "description", " 描述 ", "background", "bg"));

        assertSame(created, result);
        ArgumentCaptor<CreateWorkspaceRequest> request = ArgumentCaptor.forClass(CreateWorkspaceRequest.class);
        verify(workspaceService).create(request.capture(), eq(USER_ID));
        assertEquals(" New Spot ", request.getValue().getName());
        assertEquals(" 描述 ", request.getValue().getDescription());
        assertEquals("bg", request.getValue().getBackground());
    }

    @Test
    void createWorkspaceRequiresNameAndPropagatesEligibilityErrors() {
        var caller = principal(WorkspaceAccessLevel.READ_ONLY);
        BizException missingName = assertThrows(BizException.class,
                () -> service.call(caller, "autowonder.create_workspace", Map.of()));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), missingName.getCode());
        verify(workspaceService, never()).create(any(), anyLong());

        when(workspaceService.create(any(CreateWorkspaceRequest.class), eq(USER_ID)))
                .thenThrow(new BizException(ErrorCode.NO_PERMISSION));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(),
                assertThrows(BizException.class, () -> call(caller, "autowonder.create_workspace",
                        Map.of("name", "Acme"))).getCode());
    }

    @Test
    void updateWorkspaceSendsTheOptimisticVersionAndClearsOmittedFields() {
        WorkspaceVO updated = new WorkspaceVO();
        updated.setId(WORKSPACE_ID);
        updated.setVersion(4);
        when(workspaceService.updateWorkspace(eq(WORKSPACE_ID), any(WorkspaceUpdateRequest.class), eq(USER_ID)))
                .thenReturn(updated);

        Object result = call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.update_workspace",
                Map.of("workspaceId", WORKSPACE_ID, "name", "Renamed", "version", 3));

        assertSame(updated, result);
        ArgumentCaptor<WorkspaceUpdateRequest> request = ArgumentCaptor.forClass(WorkspaceUpdateRequest.class);
        verify(workspaceService).updateWorkspace(eq(WORKSPACE_ID), request.capture(), eq(USER_ID));
        assertEquals("Renamed", request.getValue().getName());
        assertEquals(3, request.getValue().getVersion());
        assertNull(request.getValue().getDescription());
        assertNull(request.getValue().getBackground());
    }

    @Test
    void updateWorkspaceRejectsMissingAndNonIntegerVersions() {
        var caller = principal(WorkspaceAccessLevel.ADMIN);
        BizException missing = assertThrows(BizException.class, () -> service.call(caller,
                "autowonder.update_workspace", Map.of("workspaceId", WORKSPACE_ID, "name", "Renamed")));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), missing.getCode());

        for (Object invalid : List.of("abc", 1.5, new java.math.BigInteger("99999999999"))) {
            BizException failure = assertThrows(BizException.class, () -> service.call(caller,
                    "autowonder.update_workspace",
                    Map.of("workspaceId", WORKSPACE_ID, "name", "Renamed", "version", invalid)));
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), failure.getCode());
        }
        verify(workspaceService, never()).updateWorkspace(anyLong(), any(), anyLong());
    }

    @Test
    void updateWorkspacePropagatesTheVersionConflictUnchanged() {
        when(workspaceService.updateWorkspace(eq(WORKSPACE_ID), any(WorkspaceUpdateRequest.class), eq(USER_ID)))
                .thenThrow(new BizException(ErrorCode.ORG_VERSION_CONFLICT));

        assertEquals(ErrorCode.ORG_VERSION_CONFLICT.getCode(),
                assertThrows(BizException.class, () -> call(principal(WorkspaceAccessLevel.ADMIN),
                        "autowonder.update_workspace",
                        Map.of("workspaceId", WORKSPACE_ID, "name", "Renamed", "version", 1))).getCode());
    }

    @Test
    void deleteWorkspaceReturnsTheDeletedRowAndPropagatesDeniedOrMissingTargets() {
        WorkspaceVO deleted = new WorkspaceVO();
        deleted.setId(WORKSPACE_ID);
        deleted.setName("Acme");
        when(workspaceService.deleteWorkspace(WORKSPACE_ID, USER_ID)).thenReturn(deleted);

        Object result = call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.delete_workspace",
                Map.of("workspaceId", WORKSPACE_ID));
        assertSame(deleted, result);

        when(workspaceService.deleteWorkspace(WORKSPACE_ID, USER_ID))
                .thenThrow(new BizException(ErrorCode.ORG_NOT_FOUND_OR_NO_PERMISSION));
        assertEquals(ErrorCode.ORG_NOT_FOUND_OR_NO_PERMISSION.getCode(),
                assertThrows(BizException.class, () -> call(principal(WorkspaceAccessLevel.ADMIN),
                        "autowonder.delete_workspace", Map.of("workspaceId", WORKSPACE_ID))).getCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void listWorkspaceRecycleBinMapsTheServicePageWithDefaults() {
        RecycleBinItemVO item = new RecycleBinItemVO();
        item.setId(900L);
        item.setName("Old");
        item.setRestorable(false);
        when(workspaceService.pageRecycleBin(null, 1, 20, USER_ID))
                .thenReturn(new PageResult<>(List.of(item), 1L, 1, 20));

        Map<String, Object> result = (Map<String, Object>) call(principal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.list_workspace_recycle_bin", Map.of());

        assertEquals(List.of(item), result.get("items"));
        assertEquals(1, result.get("page"));
        assertEquals(20, result.get("size"));
        assertEquals(1L, result.get("total"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void listWorkspaceRecycleBinForwardsKeywordAndPaging() {
        when(workspaceService.pageRecycleBin("old", 2, 5, USER_ID))
                .thenReturn(new PageResult<>(List.of(), 0L, 2, 5));

        Map<String, Object> result = (Map<String, Object>) call(principal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.list_workspace_recycle_bin", Map.of("keyword", "old", "page", 2, "size", 5));

        assertEquals(List.of(), result.get("items"));
        assertEquals(2, result.get("page"));
        assertEquals(5, result.get("size"));
        assertEquals(0L, result.get("total"));
        verify(workspaceService).pageRecycleBin("old", 2, 5, USER_ID);
    }

    @Test
    void restoreWorkspaceForwardsTheOptionalRename() {
        WorkspaceVO restored = new WorkspaceVO();
        restored.setId(WORKSPACE_ID);
        restored.setName("New Name");
        when(workspaceService.restoreWorkspace(eq(WORKSPACE_ID), any(RestoreWorkspaceRequest.class), eq(USER_ID)))
                .thenReturn(restored);

        Object result = call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.restore_workspace",
                Map.of("workspaceId", WORKSPACE_ID, "newName", "New Name"));

        assertSame(restored, result);
        ArgumentCaptor<RestoreWorkspaceRequest> request = ArgumentCaptor.forClass(RestoreWorkspaceRequest.class);
        verify(workspaceService).restoreWorkspace(eq(WORKSPACE_ID), request.capture(), eq(USER_ID));
        assertEquals("New Name", request.getValue().getNewName());
    }

    @Test
    void restoreWorkspaceWithoutRenameSendsNullAndPropagatesNameConflicts() {
        when(workspaceService.restoreWorkspace(eq(WORKSPACE_ID), any(RestoreWorkspaceRequest.class), eq(USER_ID)))
                .thenReturn(new WorkspaceVO());
        call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.restore_workspace",
                Map.of("workspaceId", WORKSPACE_ID));
        ArgumentCaptor<RestoreWorkspaceRequest> request = ArgumentCaptor.forClass(RestoreWorkspaceRequest.class);
        verify(workspaceService).restoreWorkspace(eq(WORKSPACE_ID), request.capture(), eq(USER_ID));
        assertNull(request.getValue().getNewName());

        when(workspaceService.restoreWorkspace(eq(WORKSPACE_ID), any(RestoreWorkspaceRequest.class), eq(USER_ID)))
                .thenThrow(new BizException(ErrorCode.ORG_RESTORE_NAME_CONFLICT));
        assertEquals(ErrorCode.ORG_RESTORE_NAME_CONFLICT.getCode(),
                assertThrows(BizException.class, () -> call(principal(WorkspaceAccessLevel.ADMIN),
                        "autowonder.restore_workspace", Map.of("workspaceId", WORKSPACE_ID))).getCode());
    }

    @Test
    void workspaceLifecycleToolsEnforceLiveAccountState() {
        UserDao users = mock(UserDao.class);
        ReflectionTestUtils.setField(service, "userDao", users);
        var caller = principal(WorkspaceAccessLevel.READ_ONLY);

        UserDO pending = new UserDO();
        pending.setId(USER_ID);
        pending.setStatus(2);
        when(users.findById(USER_ID)).thenReturn(pending);
        assertEquals(ErrorCode.USER_REGISTRATION_PENDING_REVIEW.getCode(),
                assertThrows(BizException.class, () -> call(caller, "autowonder.create_workspace",
                        Map.of("name", "Acme"))).getCode());

        UserDO deactivated = new UserDO();
        deactivated.setId(USER_ID);
        deactivated.setStatus(1);
        deactivated.setPasswordHash(null);
        when(users.findById(USER_ID)).thenReturn(deactivated);
        assertEquals(ErrorCode.DEACTIVATION_ACCOUNT_DISABLED.getCode(),
                assertThrows(BizException.class, () -> call(caller,
                        "autowonder.list_workspace_recycle_bin", Map.of())).getCode());

        when(users.findById(USER_ID)).thenReturn(null);
        assertEquals(ErrorCode.UNAUTHORIZED.getCode(),
                assertThrows(BizException.class, () -> call(caller, "autowonder.get_workspace",
                        Map.of("workspaceId", WORKSPACE_ID))).getCode());

        verify(workspaceService, never()).create(any(), anyLong());
        verify(workspaceService, never()).pageRecycleBin(any(), anyInt(), anyInt(), anyLong());
        verify(workspaceService, never()).describeWorkspace(anyLong(), anyLong());

        UserDO active = new UserDO();
        active.setId(USER_ID);
        active.setStatus(0);
        when(users.findById(USER_ID)).thenReturn(active);
        when(workspaceService.describeWorkspace(WORKSPACE_ID, USER_ID)).thenReturn(new WorkspaceVO());
        assertNotNull(call(caller, "autowonder.get_workspace", Map.of("workspaceId", WORKSPACE_ID)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void personalCatalogKeepsStaticHintsForWriteToolsWhenOnlyReadableWorkspacesExist() {
        WorkspaceVO readOnly = new WorkspaceVO();
        readOnly.setId(10002L);
        readOnly.setName("ReadOnlySpace");
        readOnly.setAccessLevel(WorkspaceAccessLevel.READ_ONLY);
        when(workspaceService.listByUserWithAccess(USER_ID)).thenReturn(List.of(readOnly));

        List<McpToolVO> tools = service.listTools(McpAccessTokenService.Principal.personal(USER_ID, 1L));
        String expectedRead = "Workspace: 10002=ReadOnlySpace";

        McpToolVO get = tools.stream().filter(t -> "autowonder.get_workspace".equals(t.getName()))
                .findFirst().orElseThrow();
        assertEquals(expectedRead, ((Map<String, Object>) properties(get.getInputSchema())
                .get("workspaceId")).get("description"));

        McpToolVO update = tools.stream().filter(t -> "autowonder.update_workspace".equals(t.getName()))
                .findFirst().orElseThrow();
        String updateDescription = (String) ((Map<String, Object>) properties(update.getInputSchema())
                .get("workspaceId")).get("description");
        assertTrue(updateDescription.contains("autowonder.list_projects"), updateDescription);

        McpToolVO createWorkitem = tools.stream()
                .filter(t -> "autowonder.create_workitem".equals(t.getName())).findFirst().orElseThrow();
        assertEquals("Workspace: none", ((Map<String, Object>) properties(createWorkitem.getInputSchema())
                .get("workspaceId")).get("description"));
    }

    @Test
    void workspaceLifecycleToolsFailClosedWithoutAPrincipal() {
        BizException failure = assertThrows(BizException.class,
                () -> service.call(null, "autowonder.get_workspace", Map.of("workspaceId", WORKSPACE_ID)));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), failure.getCode());
        verify(workspaceService, never()).describeWorkspace(anyLong(), anyLong());
    }

    @Test
    @SuppressWarnings("unchecked")
    void workspaceLifecycleSchemasDeclareWorkspaceIdsAndPagedOutput() {
        Map<String, McpToolVO> catalog = service.listTools().stream()
                .collect(java.util.stream.Collectors.toMap(McpToolVO::getName, tool -> tool));
        Set<String> withWorkspaceId = Set.of("autowonder.get_workspace", "autowonder.update_workspace",
                "autowonder.delete_workspace", "autowonder.restore_workspace");
        for (String name : WORKSPACE_LIFECYCLE_TOOLS) {
            McpToolVO tool = catalog.get(name);
            assertNotNull(tool, name);
            Map<String, Object> properties = (Map<String, Object>) tool.getInputSchema().get("properties");
            assertEquals(withWorkspaceId.contains(name), properties.containsKey("workspaceId"), name);
            assertEquals("object", tool.getOutputSchema().get("type"), name);
        }
        McpToolVO update = catalog.get("autowonder.update_workspace");
        assertEquals(List.of("workspaceId", "name", "version"), update.getInputSchema().get("required"));
        McpToolVO recycle = catalog.get("autowonder.list_workspace_recycle_bin");
        Map<String, Object> outputProperties =
                (Map<String, Object>) recycle.getOutputSchema().get("properties");
        assertTrue(outputProperties.keySet().containsAll(List.of("items", "page", "size", "total")));
    }

    @Test
    void executionApprovalPolicySchemasDescribeStrictDraftsAndCompleteResults() {
        McpSchemaAssertions.assertCatalog("execution-approval-policy", APPROVAL_POLICY_TOOLS.stream()
                .map(this::toolFor).toList());
        assertEquals(Set.of("workspaceId"), Set.copyOf((List<?>) schemaFor(GET_APPROVAL_POLICY).get("required")));
        assertEquals(Set.of("workspaceId"), properties(schemaFor(GET_APPROVAL_POLICY)).keySet());
        for (String tool : List.of(VALIDATE_APPROVAL_POLICY, PUBLISH_APPROVAL_POLICY)) {
            Map<String, Object> input = schemaFor(tool);
            assertEquals(Set.of("workspaceId", "modules", "groups"), Set.copyOf((List<?>) input.get("required")));
            assertEquals(Set.of("workspaceId", "reason", "modules", "groups"), properties(input).keySet());
            assertEquals(false, input.get("additionalProperties"));
            assertEquals("integer", property(input, "workspaceId").get("type"));
            assertNullableField(properties(input), "reason", "string");
            Map<String, Object> module = itemSchema(property(input, "modules"));
            assertEquals(Set.of("moduleKey", "name", "scopeText", "includeExamples", "excludeExamples"),
                    properties(module).keySet());
            assertEquals(Set.of("moduleKey", "name", "scopeText"), Set.copyOf((List<?>) module.get("required")));
            assertEquals(false, module.get("additionalProperties"));
            for (String field : List.of("moduleKey", "name", "scopeText")) {
                assertEquals("string", property(module, field).get("type"));
            }
            assertNullableField(properties(module), "includeExamples", "string");
            assertNullableField(properties(module), "excludeExamples", "string");
            Map<String, Object> group = itemSchema(property(input, "groups"));
            assertEquals(Set.of("groupKey", "ruleType", "threshold", "requiredUserId", "fallbackGroup",
                    "protectedGroup", "memberIds"), properties(group).keySet());
            assertEquals(Set.of("groupKey", "ruleType", "threshold", "fallbackGroup", "protectedGroup", "memberIds"),
                    Set.copyOf((List<?>) group.get("required")));
            assertEquals(false, group.get("additionalProperties"));
            assertEquals("string", property(group, "groupKey").get("type"));
            assertEquals(Set.of("ANY", "N_OF_M", "ALL"), Set.copyOf((List<?>) property(group, "ruleType").get("enum")));
            assertEquals("integer", property(group, "threshold").get("type"));
            assertNullableField(properties(group), "requiredUserId", "integer");
            assertEquals("boolean", property(group, "fallbackGroup").get("type"));
            assertEquals("boolean", property(group, "protectedGroup").get("type"));
            assertEquals("integer", itemType(property(group, "memberIds")));
            McpSchemaAssertions.assertInstanceValid(input, withWorkspaceId(approvalPolicyArguments()), tool);
            var badRule = approvalPolicyArguments("groups", "ruleType", "AUTO_APPROVE");
            McpSchemaAssertions.assertInstanceInvalid(input, withWorkspaceId(badRule), tool + " unknown approval rule");
            var omittedThreshold = approvalPolicyArguments("groups", "threshold", null);
            McpSchemaAssertions.assertInstanceInvalid(input, withWorkspaceId(omittedThreshold), tool + " null threshold");
        }
        Map<String, Object> getOutput = outputSchemaFor(GET_APPROVAL_POLICY);
        assertEquals(List.of("policy"), getOutput.get("required"));
        assertEquals(Set.of("policy"), properties(getOutput).keySet());
        Map<String, Object> policy = property(getOutput, "policy");
        assertEquals(List.of("object", "null"), policy.get("type"));
        for (Map<String, Object> schema : List.of(policy, outputSchemaFor(PUBLISH_APPROVAL_POLICY))) {
            assertEquals(Set.of("version", "reason", "publishedAt", "modules", "groups", "chief"),
                    properties(schema).keySet());
            assertEquals(properties(schema).keySet(), Set.copyOf((List<?>) schema.get("required")));
            assertEquals("integer", property(schema, "version").get("type"));
            assertEquals("string", property(schema, "reason").get("type"));
            assertEquals("date-time", property(schema, "publishedAt").get("format"));
            assertEquals(itemSchema(property(schemaFor(PUBLISH_APPROVAL_POLICY), "modules")),
                    itemSchema(property(schema, "modules")));
            assertEquals(itemSchema(property(schemaFor(PUBLISH_APPROVAL_POLICY), "groups")),
                    itemSchema(property(schema, "groups")));
            Map<String, Object> chief = property(schema, "chief");
            assertEquals(Set.of("ready", "agentId", "executorId", "reason", "chiefAgentVersionId"), properties(chief).keySet());
            assertEquals("boolean", property(chief, "ready").get("type"));
            assertTrue(((List<?>) chief.get("required")).contains("ready"));
            for (String id : List.of("agentId", "executorId", "chiefAgentVersionId")) {
                assertNullableField(properties(chief), id, "integer");
            }
            assertNullableField(properties(chief), "reason", "string");
        }
        Map<String, Object> validation = outputSchemaFor(VALIDATE_APPROVAL_POLICY);
        assertEquals(Set.of("valid", "errors", "uncoveredModules", "orphanGroups", "invalidMemberIds"),
                properties(validation).keySet());
        assertEquals(properties(validation).keySet(), Set.copyOf((List<?>) validation.get("required")));
        assertEquals("boolean", property(validation, "valid").get("type"));
        for (String field : List.of("errors", "uncoveredModules", "orphanGroups")) {
            assertEquals("string", itemType(property(validation, field)));
        }
        assertEquals("integer", itemType(property(validation, "invalidMemberIds")));
        ObjectMapper mapper = new ObjectMapper().disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        McpSchemaAssertions.assertInstanceValid(outputSchemaFor(PUBLISH_APPROVAL_POLICY), mapper.valueToTree(approvalPolicyView()),
                "published policy DTO");
        var empty = new HashMap<String, Object>(); empty.put("policy", null);
        McpSchemaAssertions.assertInstanceValid(getOutput, empty, "no published policy");
        McpSchemaAssertions.assertInstanceValid(getOutput, Map.of("policy", mapper.valueToTree(approvalPolicyView())), "current policy DTO");
        McpSchemaAssertions.assertInstanceInvalid(getOutput, Map.of(), "policy must remain explicit when unconfigured");
        McpSchemaAssertions.assertInstanceValid(validation, new ApprovalService.PolicyValidation(false,
                List.of("raw validation detail"), List.of("billing"), List.of("MODULE:orphan"), List.of(91L)), "validation DTO");
    }

    @Test
    void executionApprovalPolicyGetPreservesUnconfiguredNullAcrossRpcAndJson() throws Exception {
        var approvals = mock(ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var reader = principal(WorkspaceAccessLevel.READ_ONLY);
        when(approvals.currentPolicy(WORKSPACE_ID)).thenReturn(java.util.Optional.empty());
        Object result = call(reader, GET_APPROVAL_POLICY, Map.of());
        JsonNode serialized = new ObjectMapper().readTree(com.aliyun.autowonder.json.JSON.toJSONString(result));
        assertTrue(serialized.isObject());
        assertTrue(serialized.has("policy"));
        assertTrue(serialized.get("policy").isNull());
        var tokens = mock(McpAccessTokenService.class);
        when(tokens.authenticate("Bearer fixture", null)).thenReturn(reader);
        var mvc = MockMvcBuilders.standaloneSetup(new McpController(tokens, service, mock(McpSseService.class))).build();
        String response = mvc.perform(post("/api/mcp/rpc").header("Authorization", "Bearer fixture")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("""
                        {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{
                          "name":"autowonder.get_execution_approval_policy","arguments":{"workspaceId":100}}}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.error").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        JsonNode rpc = new ObjectMapper().readTree(response).get("result");
        assertTrue(rpc.get("structuredContent").has("policy"));
        assertTrue(rpc.get("structuredContent").get("policy").isNull());
        assertEquals(serialized, new ObjectMapper().readTree(rpc.get("content").get(0).get("text").asText()));
        verify(approvals, times(2)).currentPolicy(WORKSPACE_ID);
        verifyNoMoreInteractions(approvals);
    }

    @Test
    void executionApprovalPolicyReadsAndDryRunsUseSelectedWorkspaceWithoutPublishing() throws Exception {
        var approvals = mock(ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var reader = principal(WorkspaceAccessLevel.READ_ONLY);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.APPROVAL));
        var published = approvalPolicyView();
        when(approvals.currentPolicy(WORKSPACE_ID)).thenReturn(java.util.Optional.of(published));
        ObjectMapper mapper = new ObjectMapper().disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        Object result = call(reader, GET_APPROVAL_POLICY, Map.of());
        JsonNode returned = mapper.readTree(mapper.writeValueAsString(result));
        JsonNode expected = mapper.readTree(mapper.writeValueAsString(published));
        ((com.fasterxml.jackson.databind.node.ObjectNode) expected).put("publishedAt", published.publishedAt().toInstant().toString());
        assertEquals(expected, returned.get("policy"));
        assertEquals(returned, mapper.readTree(com.aliyun.autowonder.json.JSON.toJSONString(result)),
                "MCP text and HTTP structured content must preserve the same nullable configuration fields");
        McpSchemaAssertions.assertInstanceValid(outputSchemaFor(GET_APPROVAL_POLICY), returned, "current policy result");
        var validation = new ApprovalService.PolicyValidation(false, List.of("原始业务校验 raw error"),
                List.of("billing"), List.of("MODULE:orphan"), List.of(901L));
        when(approvals.validatePolicyDraft(eq(WORKSPACE_ID), any())).thenReturn(validation);
        assertSame(validation, call(reader, VALIDATE_APPROVAL_POLICY, approvalPolicyArguments()));
        var draft = ArgumentCaptor.forClass(ApprovalService.PublishPolicyRequest.class);
        verify(approvals).validatePolicyDraft(eq(WORKSPACE_ID), draft.capture());
        assertEquals(approvalPolicyDraft(), draft.getValue());
        verify(approvals).currentPolicy(WORKSPACE_ID);
        verifyNoMoreInteractions(approvals);
        verify(workspaceService, never()).activeReadOnlyDomains(anyLong(), anyLong());
    }

    @Test
    void executionApprovalPolicyPublishKeepsHumanActorRawDraftAndAuditMetadata() throws Exception {
        var approvals = mock(ApprovalService.class);
        var audit = mock(com.aliyun.autowonder.audit.AuditLogService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        ReflectionTestUtils.setField(service, "auditLogService", audit);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        when(workspaceService.activeAccessLevel(200L, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var published = approvalPolicyView();
        when(approvals.publish(eq(200L), eq(USER_ID), any())).thenReturn(published);
        var args = approvalPolicyArguments(); args.put("workspaceId", 200L);
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
        try {
            Object result = call(admin, PUBLISH_APPROVAL_POLICY, args);
            ObjectMapper mapper = new ObjectMapper();
            JsonNode returned = mapper.readTree(mapper.writeValueAsString(result));
            JsonNode expected = mapper.readTree(mapper.writeValueAsString(published));
            ((com.fasterxml.jackson.databind.node.ObjectNode) expected).put("publishedAt", published.publishedAt().toInstant().toString());
            assertEquals(expected, returned);
            McpSchemaAssertions.assertInstanceValid(outputSchemaFor(PUBLISH_APPROVAL_POLICY), returned, "published policy result");
            JsonNode textContent = mapper.readTree(com.aliyun.autowonder.json.JSON.toJSONString(result));
            assertEquals(returned, textContent, "publish must preserve null examples, required reviewers and Chief details in both transports");
            McpSchemaAssertions.assertInstanceValid(outputSchemaFor(PUBLISH_APPROVAL_POLICY), textContent, "published policy MCP text content");
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous);
        }
        var draft = ArgumentCaptor.forClass(ApprovalService.PublishPolicyRequest.class);
        verify(approvals).publish(eq(200L), eq(USER_ID), draft.capture());
        assertEquals(approvalPolicyDraft(), draft.getValue(), "MCP must preserve user names, scopes, examples and reason");
        verifyNoMoreInteractions(approvals);
        var records = ArgumentCaptor.forClass(com.aliyun.autowonder.audit.AuditLogRecord.class);
        verify(audit).record(records.capture());
        var record = records.getValue();
        assertEquals(200L, record.getTenantId());
        assertEquals(USER_ID, record.getActorId());
        assertEquals("HUMAN", record.getActorType());
        assertEquals("MCP", record.getTriggerSource());
        assertEquals("PUBLISH_EXECUTION_APPROVAL_POLICY", record.getAction());
        assertEquals(published.version(), record.getDetail().get("resultVersion"));
        assertEquals(true, record.getDetail().get("success"));
        String serializedAudit = com.aliyun.autowonder.json.JSON.toJSONString(record);
        for (String raw : List.of("审批理由 raw reason", "原始模块名称", "收费范围 raw scope", "包含示例 raw include")) {
            assertFalse(serializedAudit.contains(raw), "generic MCP audit must omit private policy content");
        }
    }

    @Test
    void executionApprovalPolicyPublishRequiresLiveAdminAndWritableApprovalDomain() {
        var approvals = mock(ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        for (WorkspaceAccessLevel level : List.of(WorkspaceAccessLevel.READ_WRITE, WorkspaceAccessLevel.READ_ONLY)) {
            when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(level);
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                    () -> call(admin, PUBLISH_APPROVAL_POLICY, approvalPolicyArguments())).getCode());
        }
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.APPROVAL));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(admin, PUBLISH_APPROVAL_POLICY, approvalPolicyArguments())).getCode());
        var notMember = new BizException(ErrorCode.WORKSPACE_NOT_MEMBER);
        when(workspaceService.activeAccessLevel(200L, USER_ID)).thenThrow(notMember);
        for (String tool : APPROVAL_POLICY_TOOLS) {
            var args = tool.equals(GET_APPROVAL_POLICY) ? new HashMap<String, Object>() : approvalPolicyArguments();
            args.put("workspaceId", 200L);
            assertSame(notMember, assertThrows(BizException.class, () -> call(admin, tool, args)));
        }
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of());
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenThrow(notMember);
        assertSame(notMember, assertThrows(BizException.class,
                () -> call(admin, PUBLISH_APPROVAL_POLICY, approvalPolicyArguments())), "revoked membership invalidates an old admin credential");
        verifyNoInteractions(approvals);
    }

    @Test
    void executionApprovalPolicyToolsRejectDispatchAndOrdinaryConversations() {
        var approvals = mock(ApprovalService.class);
        var plans = mock(com.aliyun.autowonder.conversation.PlatformActionPlanService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        ReflectionTestUtils.setField(service, "platformPlans", plans);
        var personal = principal(WorkspaceAccessLevel.ADMIN);
        var task = dispatchPrincipal(-321L);
        var conversation = scopedPrincipal(WorkspaceAccessLevel.ADMIN);
        assertTrue(service.listTools(personal).stream().map(McpToolVO::getName).toList().containsAll(APPROVAL_POLICY_TOOLS));
        for (var caller : List.of(task, conversation, scopedPrincipal(WorkspaceAccessLevel.READ_ONLY))) {
            Set<String> catalog = service.listTools(caller).stream().map(McpToolVO::getName).collect(java.util.stream.Collectors.toSet());
            assertTrue(APPROVAL_POLICY_TOOLS.stream().noneMatch(catalog::contains));
            for (String tool : APPROVAL_POLICY_TOOLS) {
                var args = tool.equals(GET_APPROVAL_POLICY) ? Map.<String, Object>of() : approvalPolicyArguments();
                assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                        () -> call(caller, tool, args)).getCode(), caller.credentialType() + " / " + tool);
            }
        }
        for (String tool : APPROVAL_POLICY_TOOLS) {
            var args = withWorkspaceId(tool.equals(GET_APPROVAL_POLICY) ? Map.of() : approvalPolicyArguments());
            var action = new com.aliyun.autowonder.conversation.PlatformActionPlanService.Action(tool, args);
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                    () -> service.callConfirmedPlatformAction(WORKSPACE_ID, USER_ID, 1L, action)).getCode());
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                    () -> call(conversation, "autowonder.propose_platform_actions", Map.of("actions", List.of(
                            Map.of("tool", tool, "arguments", args))))).getCode());
        }
        verify(plans, never()).propose(anyLong(), anyLong(), anyLong(), any());
        verifyNoInteractions(approvals);
    }

    @Test
    void chiefOwnerApprovalPolicyReadsAndDryRunsRemainReadOnlyAndPreserveConfiguration() throws Exception {
        var approvals = mock(ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        approvalPolicyPlans();
        principal(WorkspaceAccessLevel.READ_ONLY);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.APPROVAL));
        var chief = approvalPolicyChief(WorkspaceAccessLevel.READ_ONLY);
        var published = approvalPolicyView();
        when(approvals.currentPolicy(WORKSPACE_ID)).thenReturn(java.util.Optional.empty(), java.util.Optional.of(published));
        var mapper = new ObjectMapper();
        JsonNode empty = mapper.readTree(com.aliyun.autowonder.json.JSON.toJSONString(call(chief, GET_APPROVAL_POLICY, Map.of())));
        assertTrue(empty.has("policy"));
        assertTrue(empty.get("policy").isNull());
        Object current = call(chief, GET_APPROVAL_POLICY, Map.of());
        JsonNode wire = mapper.readTree(mapper.writeValueAsString(current));
        assertEquals(wire, mapper.readTree(com.aliyun.autowonder.json.JSON.toJSONString(current)));
        assertEquals(published.reason(), wire.get("policy").get("reason").asText());
        assertEquals(published.modules().get(0).scopeText(), wire.get("policy").get("modules").get(0).get("scopeText").asText());
        assertTrue(wire.get("policy").get("groups").get(0).get("requiredUserId").isNull());
        var validation = new ApprovalService.PolicyValidation(false, List.of("原始业务校验 raw error"),
                List.of("billing"), List.of("MODULE:orphan"), List.of(901L));
        when(approvals.validatePolicyDraft(eq(WORKSPACE_ID), any())).thenReturn(validation);
        assertSame(validation, call(chief, VALIDATE_APPROVAL_POLICY, approvalPolicyArguments()));
        verify(approvals, times(2)).currentPolicy(WORKSPACE_ID);
        verify(approvals).validatePolicyDraft(WORKSPACE_ID, approvalPolicyDraft());
        for (String tool : List.of(GET_APPROVAL_POLICY, VALIDATE_APPROVAL_POLICY)) {
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                    () -> service.call(chief, tool, tool.equals(GET_APPROVAL_POLICY) ? Map.of() : approvalPolicyArguments())).getCode(),
                    "Chief configuration calls must still supply an explicit workspaceId");
        }
        verifyNoMoreInteractions(approvals);
    }

    @Test
    void chiefOwnerApprovalPolicyPlanningCatalogReflectsLiveAdminAndWritableDomain() {
        approvalPolicyPlans();
        var chief = approvalPolicyChief(WorkspaceAccessLevel.READ_ONLY);
        principal(WorkspaceAccessLevel.ADMIN);
        List<McpToolVO> tools = service.listTools(chief);
        assertTrue(tools.stream().map(McpToolVO::getName).toList().containsAll(APPROVAL_POLICY_TOOLS));
        McpSchemaAssertions.assertCatalog("chief-approval-planning", tools);
        for (WorkspaceAccessLevel level : List.of(WorkspaceAccessLevel.READ_ONLY, WorkspaceAccessLevel.READ_WRITE)) {
            when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(level);
            var names = service.listTools(chief).stream().map(McpToolVO::getName).toList();
            assertTrue(names.containsAll(List.of(GET_APPROVAL_POLICY, VALIDATE_APPROVAL_POLICY)));
            assertFalse(names.contains(PUBLISH_APPROVAL_POLICY), "a non-admin Owner cannot plan publication");
        }
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.APPROVAL));
        var names = service.listTools(chief).stream().map(McpToolVO::getName).toList();
        assertTrue(names.containsAll(List.of(GET_APPROVAL_POLICY, VALIDATE_APPROVAL_POLICY)));
        assertFalse(names.contains(PUBLISH_APPROVAL_POLICY), "the planning catalog must honor the read-only approval domain");
    }

    @Test
    void chiefOwnerApprovalPolicyPublicationRequiresFrozenPlanAndHumanConfirmation() throws Exception {
        var approvals = mock(ApprovalService.class);
        var audit = mock(com.aliyun.autowonder.audit.AuditLogService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        ReflectionTestUtils.setField(service, "auditLogService", audit);
        var plans = approvalPolicyPlans();
        principal(WorkspaceAccessLevel.ADMIN);
        var chief = approvalPolicyChief(WorkspaceAccessLevel.READ_ONLY);
        var args = withWorkspaceId(approvalPolicyArguments());
        var action = new com.aliyun.autowonder.conversation.PlatformActionPlanService.Action(PUBLISH_APPROVAL_POLICY, args);
        var pending = new com.aliyun.autowonder.conversation.PlatformActionPlanService.Plan("91", 92L,
                "frozen approval draft", "payload-hash", "PENDING", null, "2099-01-01T00:00:00Z");
        when(plans.propose(eq(WORKSPACE_ID), eq(USER_ID), eq(88L), any())).thenReturn(pending);
        assertSame(pending, call(chief, "autowonder.propose_platform_actions", approvalPolicyProposal(args)));
        var actions = ArgumentCaptor.forClass(List.class);
        verify(plans).propose(eq(WORKSPACE_ID), eq(USER_ID), eq(88L), actions.capture());
        assertEquals(1, actions.getValue().size());
        var proposedAction = (com.aliyun.autowonder.conversation.PlatformActionPlanService.Action) actions.getValue().get(0);
        assertEquals(PUBLISH_APPROVAL_POLICY, proposedAction.tool());
        var mapper = new ObjectMapper();
        assertEquals(mapper.readTree(com.aliyun.autowonder.json.JSON.toJSONString(args)),
                mapper.readTree(com.aliyun.autowonder.json.JSON.toJSONString(proposedAction.arguments())));
        verifyNoInteractions(approvals);
        for (var caller : List.of(chief, approvalPolicyChief(WorkspaceAccessLevel.ADMIN))) {
            var denied = assertThrows(BizException.class, () -> call(caller, PUBLISH_APPROVAL_POLICY, args));
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), denied.getCode(), "direct calls cannot borrow a confirmed invocation");
            assertEquals("mcp.execution_approval_policy.confirmation_required", denied.getMessageKey());
            for (var locale : List.of(java.util.Locale.CHINA, java.util.Locale.US)) {
                assertTrue(com.aliyun.autowonder.common.i18n.SystemMessages.render(denied.getMessageKey(),
                        denied.getMessageArgs(), denied.getMessage(), locale).contains("autowonder.propose_platform_actions"));
            }
        }
        when(approvals.publish(eq(WORKSPACE_ID), eq(USER_ID), any())).thenReturn(approvalPolicyView());
        JsonNode published = mapper.readTree(mapper.writeValueAsString(
                service.callConfirmedPlatformAction(WORKSPACE_ID, USER_ID, 88L, action)));
        assertEquals(4, published.get("version").asInt());
        assertEquals(approvalPolicyDraft().reason(), published.get("reason").asText());
        verify(approvals).publish(WORKSPACE_ID, USER_ID, approvalPolicyDraft());
        for (var caller : List.of(chief, approvalPolicyChief(WorkspaceAccessLevel.ADMIN))) {
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                    () -> call(caller, PUBLISH_APPROVAL_POLICY, args)).getCode(), "confirmation does not authorize a later direct call");
        }
        verifyNoMoreInteractions(approvals);
        var records = ArgumentCaptor.forClass(com.aliyun.autowonder.audit.AuditLogRecord.class);
        verify(audit).record(records.capture());
        assertEquals(USER_ID, records.getValue().getActorId());
        assertEquals("HUMAN", records.getValue().getActorType());
        assertEquals("CONVERSATION", records.getValue().getDetail().get("credentialType"));
        assertEquals(4, records.getValue().getDetail().get("resultVersion"));
        String auditJson = com.aliyun.autowonder.json.JSON.toJSONString(records.getValue());
        assertFalse(auditJson.contains("审批理由 raw reason"));
        assertFalse(auditJson.contains("收费范围 raw scope"));
    }

    @Test
    void chiefOwnerApprovalPolicyPlansAndConfirmationsRecheckOwnerMembershipRoleDomainAndScope() {
        var approvals = mock(ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var plans = approvalPolicyPlans();
        var chief = approvalPolicyChief(WorkspaceAccessLevel.READ_ONLY);
        var args = withWorkspaceId(approvalPolicyArguments());
        var action = new com.aliyun.autowonder.conversation.PlatformActionPlanService.Action(PUBLISH_APPROVAL_POLICY, args);
        List<org.junit.jupiter.api.function.Executable> attempts = List.of(
                () -> call(chief, "autowonder.propose_platform_actions", approvalPolicyProposal(args)),
                () -> service.callConfirmedPlatformAction(WORKSPACE_ID, USER_ID, 88L, action));
        for (WorkspaceAccessLevel level : List.of(WorkspaceAccessLevel.READ_ONLY, WorkspaceAccessLevel.READ_WRITE)) {
            when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(level);
            for (var attempt : attempts) assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class, attempt).getCode());
        }
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of(WorkspaceDomain.APPROVAL));
        for (var attempt : attempts) assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class, attempt).getCode());
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of());
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(false);
        for (var attempt : attempts) assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class, attempt).getCode());
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(true);
        var foreign = new java.util.LinkedHashMap<>(args); foreign.put("workspaceId", WORKSPACE_ID + 1);
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(chief, "autowonder.propose_platform_actions", approvalPolicyProposal(foreign))).getCode());
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> service.callConfirmedPlatformAction(WORKSPACE_ID, USER_ID, 88L,
                        new com.aliyun.autowonder.conversation.PlatformActionPlanService.Action(PUBLISH_APPROVAL_POLICY, foreign))).getCode());
        for (String tool : List.of(GET_APPROVAL_POLICY, VALIDATE_APPROVAL_POLICY)) {
            var readArgs = tool.equals(GET_APPROVAL_POLICY) ? new HashMap<String, Object>() : approvalPolicyArguments();
            readArgs.put("workspaceId", WORKSPACE_ID + 1);
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class, () -> call(chief, tool, readArgs)).getCode());
        }
        var revoked = new BizException(ErrorCode.WORKSPACE_NOT_MEMBER);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenThrow(revoked);
        for (var attempt : attempts) assertSame(revoked, assertThrows(BizException.class, attempt));
        assertSame(revoked, assertThrows(BizException.class, () -> call(chief, GET_APPROVAL_POLICY, Map.of())));
        assertSame(revoked, assertThrows(BizException.class, () -> call(chief, VALIDATE_APPROVAL_POLICY, approvalPolicyArguments())));
        verify(plans, never()).propose(anyLong(), anyLong(), anyLong(), any());
        verifyNoInteractions(approvals);
    }

    @Test
    void chiefOwnerApprovalPolicyInvocationPurposeCannotBeForgedInArguments() {
        var approvals = mock(ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        approvalPolicyPlans();
        principal(WorkspaceAccessLevel.ADMIN);
        var chief = approvalPolicyChief(WorkspaceAccessLevel.ADMIN);
        for (String field : List.of("confirmed", "purpose", "phase", "invocationPurpose", "platformOwner", "force")) {
            for (Object value : java.util.Arrays.asList("CONFIRMED", true, null)) {
                var args = withWorkspaceId(approvalPolicyArguments()); args.put(field, value);
                assertThrows(BizException.class, () -> call(chief, PUBLISH_APPROVAL_POLICY, args));
                assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                        () -> call(chief, VALIDATE_APPROVAL_POLICY, args)).getCode());
                assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                        () -> call(chief, "autowonder.propose_platform_actions", approvalPolicyProposal(args))).getCode(),
                        "raw planning arguments must reject unknown fields even when JSON serialization would omit their null value");
                assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                        () -> service.callConfirmedPlatformAction(WORKSPACE_ID, USER_ID, 88L,
                                new com.aliyun.autowonder.conversation.PlatformActionPlanService.Action(PUBLISH_APPROVAL_POLICY, args))).getCode());
            }
        }
        verifyNoInteractions(approvals);
    }

    @Test
    void executionApprovalPolicyRejectsLossyNumbersBooleanStringsAndNullItemsBeforeDomainCalls() {
        var approvals = mock(ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var invalidDrafts = new ArrayList<Map<String, Object>>();
        for (Object value : List.of(1.5D, 2147483648L, new java.math.BigDecimal("1.0"), "1", true)) {
            invalidDrafts.add(approvalPolicyArguments("groups", "threshold", value));
        }
        for (Object value : List.of(1.5D, new java.math.BigInteger("9223372036854775808"), "7", true, 0L, -1L)) {
            invalidDrafts.add(approvalPolicyArguments("groups", "requiredUserId", value));
            invalidDrafts.add(approvalPolicyArguments("groups", "memberIds", List.of(value)));
            var workspace = approvalPolicyArguments(); workspace.put("workspaceId", value); invalidDrafts.add(workspace);
        }
        invalidDrafts.add(approvalPolicyArguments("groups", "fallbackGroup", "false"));
        invalidDrafts.add(approvalPolicyArguments("groups", "protectedGroup", "true"));
        invalidDrafts.add(approvalPolicyArguments("groups", "memberIds", java.util.Arrays.asList(USER_ID, null)));
        for (String collection : List.of("modules", "groups")) {
            var args = approvalPolicyArguments(); args.put(collection, java.util.Collections.singletonList(null)); invalidDrafts.add(args);
        }
        for (String tool : List.of(VALIDATE_APPROVAL_POLICY, PUBLISH_APPROVAL_POLICY)) {
            for (Map<String, Object> args : invalidDrafts) {
                assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                        () -> call(admin, tool, args)).getCode(), tool + " must reject malformed JSON before validating or publishing");
            }
        }
        for (Object value : List.of(100.5D, new java.math.BigInteger("9223372036854775808"), "100", true)) {
            assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                    () -> call(admin, GET_APPROVAL_POLICY, Map.of("workspaceId", value))).getCode());
        }
        verifyNoInteractions(approvals);
    }

    @Test
    void executionApprovalPolicyRejectsForgedIdentityVersionClassificationAndGrantOverrides() {
        var approvals = mock(ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        for (String override : List.of("userId", "tenantId", "version", "chief", "classification", "executionAllowed",
                "businessApprovalGranted", "confirmed", "invocationPurpose", "platformOwner")) {
            for (String tool : APPROVAL_POLICY_TOOLS) {
                var args = tool.equals(GET_APPROVAL_POLICY) ? new HashMap<String, Object>() : approvalPolicyArguments();
                args.put(override, true);
                assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                        () -> call(admin, tool, args)).getCode(), tool + " / " + override);
            }
        }
        for (String tool : List.of(VALIDATE_APPROVAL_POLICY, PUBLISH_APPROVAL_POLICY)) {
            for (String collection : List.of("modules", "groups")) {
                var args = approvalPolicyArguments(collection, "forceApprove", true);
                assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                        () -> call(admin, tool, args)).getCode(), tool + " / " + collection);
                McpSchemaAssertions.assertInstanceInvalid(schemaFor(tool), withWorkspaceId(args), "nested override");
            }
        }
        verifyNoInteractions(approvals);
    }

    @Test
    void executionApprovalPolicyPropagatesMemberAndChiefRejectionsWithoutLosingBilingualMetadata() {
        var approvals = mock(ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        approvalPolicyPlans();
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            for (String key : List.of("approval.error.policy_invalid", "approval.error.chief_not_ready")) {
                String diagnostic = key.endsWith("policy_invalid") ? "inactive reviewer 901 原始诊断" : "Chief is not ready: CHIEF_VERSION_MISSING";
                var cause = new IllegalStateException("raw private cause");
                var rejection = BizException.keyed(ErrorCode.CONFLICT, key, new Object[0], diagnostic, cause);
                doThrow(rejection).when(approvals).publish(eq(WORKSPACE_ID), eq(USER_ID), any());
                for (java.util.Locale locale : List.of(java.util.Locale.CHINA, java.util.Locale.US)) {
                    org.springframework.context.i18n.LocaleContextHolder.setLocale(locale);
                    String expected = key.endsWith("policy_invalid")
                            ? locale.equals(java.util.Locale.US)
                                    ? "The execution approval policy is incomplete or unreachable; check modules, groups, thresholds and fallback"
                                    : "执行审批规则不完整或不可达，请检查模块、审批组、票数与兜底配置"
                            : locale.equals(java.util.Locale.US)
                                    ? "No ready Chief is configured for this workspace, so discussions and module approval cannot run"
                                    : "当前空间没有可用的 Chief，讨论与模块审批不能执行";
                    List<org.junit.jupiter.api.function.Executable> attempts = List.of(
                            () -> call(admin, PUBLISH_APPROVAL_POLICY, approvalPolicyArguments()),
                            () -> service.callConfirmedPlatformAction(WORKSPACE_ID, USER_ID, 88L,
                                    new com.aliyun.autowonder.conversation.PlatformActionPlanService.Action(
                                            PUBLISH_APPROVAL_POLICY, withWorkspaceId(approvalPolicyArguments()))));
                    for (var attempt : attempts) {
                        BizException returned = assertThrows(BizException.class, attempt);
                        assertSame(rejection, returned);
                        assertSame(cause, returned.getCause());
                        assertEquals(ErrorCode.CONFLICT.getCode(), returned.getCode());
                        assertEquals(key, returned.getMessageKey());
                        assertArrayEquals(new Object[0], returned.getMessageArgs());
                        assertEquals(diagnostic, returned.getMessage());
                        assertEquals(diagnostic, returned.getLocalizedMessage());
                        assertEquals(expected, com.aliyun.autowonder.common.result.Result.fail(returned).getMessage());
                    }
                }
            }
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous);
        }
        verify(approvals, times(8)).publish(eq(WORKSPACE_ID), eq(USER_ID), eq(approvalPolicyDraft()));
        verifyNoMoreInteractions(approvals);
    }

    private com.aliyun.autowonder.conversation.PlatformActionPlanService approvalPolicyPlans() {
        var plans = mock(com.aliyun.autowonder.conversation.PlatformActionPlanService.class);
        ReflectionTestUtils.setField(service, "platformPlans", plans);
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(true);
        return plans;
    }

    private McpAccessTokenService.Principal approvalPolicyChief(WorkspaceAccessLevel level) {
        return new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L, level,
                McpAccessTokenService.CredentialType.CONVERSATION);
    }

    private Map<String, Object> approvalPolicyProposal(Map<String, Object> args) {
        return Map.of("actions", List.of(Map.of("tool", PUBLISH_APPROVAL_POLICY, "arguments", args)));
    }

    private ApprovalService.PublishPolicyRequest approvalPolicyDraft() {
        return new ApprovalService.PublishPolicyRequest(" 审批理由 raw reason ",
                List.of(new ApprovalService.ModuleSpec("billing", " 原始模块名称 ", " 收费范围 raw scope\n保留格式 ",
                        " 包含示例 raw include ", null)),
                List.of(new ApprovalService.GroupSpec("MODULE:billing", "N_OF_M", 1, null,
                        true, false, List.of(USER_ID, 91L))));
    }

    private ApprovalService.PolicyView approvalPolicyView() {
        var draft = approvalPolicyDraft();
        return new ApprovalService.PolicyView(4, draft.reason(), java.sql.Timestamp.from(Instant.parse("2026-12-12T00:00:00Z")),
                draft.modules(), draft.groups(), new ChiefReadinessService.Readiness(true, 41L, 42L, null, 43L));
    }

    private Map<String, Object> approvalPolicyArguments() {
        var draft = approvalPolicyDraft();
        var module = draft.modules().get(0);
        var moduleArgs = new java.util.LinkedHashMap<String, Object>();
        moduleArgs.put("moduleKey", module.moduleKey()); moduleArgs.put("name", module.name());
        moduleArgs.put("scopeText", module.scopeText()); moduleArgs.put("includeExamples", module.includeExamples());
        moduleArgs.put("excludeExamples", module.excludeExamples());
        var group = draft.groups().get(0);
        var groupArgs = new java.util.LinkedHashMap<String, Object>();
        groupArgs.put("groupKey", group.groupKey()); groupArgs.put("ruleType", group.ruleType());
        groupArgs.put("threshold", group.threshold()); groupArgs.put("requiredUserId", group.requiredUserId());
        groupArgs.put("fallbackGroup", group.fallbackGroup()); groupArgs.put("protectedGroup", group.protectedGroup());
        groupArgs.put("memberIds", group.memberIds());
        var args = new java.util.LinkedHashMap<String, Object>();
        args.put("reason", draft.reason()); args.put("modules", List.of(moduleArgs)); args.put("groups", List.of(groupArgs));
        return args;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> approvalPolicyArguments(String collection, String field, Object value) {
        var args = approvalPolicyArguments();
        ((Map<String, Object>) ((List<?>) args.get(collection)).get(0)).put(field, value);
        return args;
    }

    private McpAccessTokenService.Principal principal(WorkspaceAccessLevel accessLevel) {
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(accessLevel);
        return McpAccessTokenService.Principal.personal(USER_ID, 1L);
    }

    private McpAccessTokenService.Principal dispatchPrincipal(long tokenId) {
        when(dispatchDao.findById(-tokenId)).thenReturn(dispatch(-tokenId, WORKSPACE_ID, 99L, 40014L));
        return new McpAccessTokenService.Principal(
                WORKSPACE_ID, USER_ID, tokenId, WorkspaceAccessLevel.READ_WRITE,
                McpAccessTokenService.CredentialType.DISPATCH);
    }

    @Test
    void dispatchInputReadsPassTheOriginalTrustedSourceThroughApprovalBeforeTheGetter() {
        var approvals = mock(com.aliyun.autowonder.approval.ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var caller = dispatchPrincipal(-321L);
        DispatchDO source = dispatchDao.findById(321L);
        when(approvals.withApprovedExecutionInputRead(eq(source), eq(List.of(99L)), eq(false), any()))
                .thenAnswer(invocation -> {
                    assertTrue(com.aliyun.autowonder.artifact.ArtifactReadActor.isDispatchActor());
                    verify(workitemService, never()).listComments(anyLong());
                    return ((java.util.function.Supplier<?>) invocation.getArgument(3)).get();
                });
        when(workitemService.listComments(99L)).thenReturn(List.of());
        assertNotNull(call(caller, "autowonder.list_workitem_comments", Map.of("id", 99L)));
        verify(approvals).withApprovedExecutionInputRead(eq(source), eq(List.of(99L)), eq(false), any());
        verify(workitemService).listComments(99L);
        assertFalse(com.aliyun.autowonder.artifact.ArtifactReadActor.isDispatchActor());
    }

    @Test
    void governedDispatchCommentReadsAndPaginationExcludePostApprovalConversation() {
        var approvals = mock(com.aliyun.autowonder.approval.ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var caller = dispatchPrincipal(-321L);
        when(approvals.withApprovedExecutionInputRead(any(), eq(List.of(99L)), eq(false), any()))
                .thenAnswer(invocation -> ((java.util.function.Supplier<?>) invocation.getArgument(3)).get());
        when(approvals.approvedCommentIdsForRead(WORKSPACE_ID, 99L)).thenReturn(java.util.Optional.of(java.util.Set.of(7L)));
        var approved = new com.aliyun.autowonder.workitem.dto.CommentVO();
        approved.setId(7L); approved.setContentMd("approved instruction");
        var conversation = new com.aliyun.autowonder.workitem.dto.CommentVO();
        conversation.setId(8L); conversation.setContentMd("later conversation");
        when(workitemService.listComments(99L)).thenReturn(List.of(approved, conversation));

        assertEquals(List.of(approved), call(caller, "autowonder.list_workitem_comments", Map.of("id", 99L)));
        var page = (Map<?, ?>) call(caller, "autowonder.list_workitem_comments", Map.of("id", 99L, "limit", 1));
        assertEquals(List.of(approved), page.get("items"));
        assertEquals(7L, page.get("snapshotMaxId"));
        assertNull(page.get("nextBeforeId"));
        assertEquals(List.of(approved, conversation), call(principal(WorkspaceAccessLevel.READ_ONLY),
                "autowonder.list_workitem_comments", Map.of("id", 99L)));
    }

    @Test
    void controlledDownloadDelegationIsDeniedBeforeMintingAnyUserPurposeTicket() {
        var approvals = mock(com.aliyun.autowonder.approval.ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var caller = dispatchPrincipal(-321L);
        when(approvals.withApprovedExecutionInputRead(any(), eq(List.of(99L)), eq(true), any()))
                .thenThrow(new BizException(ErrorCode.NO_PERMISSION));
        assertThrows(BizException.class, () -> call(caller, "autowonder.workitem_cli_download_token", Map.of("id", 99L)));
        verify(workitemCliDownloadTokenService, never()).mint(any(McpAccessTokenService.CredentialType.class), anyLong(), anyLong());
        verify(workitemCliDownloadTokenService, never()).mint(any(McpAccessTokenService.Principal.class), anyLong());
        assertFalse(com.aliyun.autowonder.artifact.ArtifactReadActor.isDispatchActor());
    }

    @Test
    void governedConfigurationReadsCannotFetchNewLiveInstructionsFromAnotherObject() {
        var approvals = mock(com.aliyun.autowonder.approval.ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        var caller = dispatchPrincipal(-321L);
        when(approvals.withApprovedExecutionInputRead(any(), eq(List.of(99L)), eq(true), any()))
                .thenThrow(new BizException(ErrorCode.NO_PERMISSION));
        for (String tool : List.of("autowonder.get_sdlc", "autowonder.get_agent_version", "autowonder.get_repo", "autowonder.get_skill",
                "autowonder.get_memory", "autowonder.search_memories")) {
            assertThrows(BizException.class, () -> call(caller, tool, Map.of("id", 777L)));
        }
        verifyNoInteractions(sdlcService, agentService, repoService, skillService);
    }

    @Test
    void ordinaryConversationConfigurationReadsKeepTheirExistingLiveAccess() {
        var approvals = mock(com.aliyun.autowonder.approval.ApprovalService.class);
        ReflectionTestUtils.setField(service, "executionApprovals", approvals);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_ONLY);
        var workflow = new com.aliyun.autowonder.sdlc.dto.SdlcVO();
        when(sdlcService.get(777L)).thenReturn(workflow);
        assertSame(workflow, call(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY), "autowonder.get_sdlc", Map.of("id", 777L)));
        verifyNoInteractions(approvals);
        assertFalse(com.aliyun.autowonder.artifact.ArtifactReadActor.isDispatchActor());
    }

    private McpAccessTokenService.Principal scopedPrincipal(WorkspaceAccessLevel accessLevel) {
        return new McpAccessTokenService.Principal(
                WORKSPACE_ID, USER_ID, 1L, accessLevel,
                McpAccessTokenService.CredentialType.CONVERSATION);
    }

    private Object call(McpAccessTokenService.Principal caller, String tool,
                        Map<String, Object> args) {
        return service.call(caller, tool, withWorkspaceId(args));
    }

    private Map<String, Object> withWorkspaceId(Map<String, Object> args) {
        if (args.containsKey("workspaceId")) {
            return args;
        }
        Map<String, Object> merged = new java.util.LinkedHashMap<>(args);
        merged.put("workspaceId", WORKSPACE_ID);
        return merged;
    }

    private WorkitemCliUploadTokenService realTokenService(String baseUrl, String runtimeVersion) {
        WorkitemDao workitemDao = mock(WorkitemDao.class);
        WorkspaceMemberDao memberDao = mock(WorkspaceMemberDao.class);
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(50063L);
        workitem.setTenantId(WORKSPACE_ID);
        when(workitemDao.findById(50063L)).thenReturn(workitem);
        WorkspaceMemberDO member = new WorkspaceMemberDO();
        member.setTenantId(WORKSPACE_ID);
        member.setUserId(USER_ID);
        member.setAccessLevel("READ_WRITE");
        member.setStatus(0);
        member.setIsDeleted(0);
        when(memberDao.findByWorkspaceAndUser(WORKSPACE_ID, USER_ID)).thenReturn(member);
        Environment env = mock(Environment.class);
        when(env.getActiveProfiles()).thenReturn(new String[]{"daily"});
        JwtProperties props = new JwtProperties(env);
        props.setSecret("test-secret-key-that-is-long-enough-32bytes!");
        props.setAccessTtlSeconds(3600);
        props.setRefreshTtlSeconds(7200);
        PlatformBrandingService branding = new PlatformBrandingService(
                mock(PlatformBrandingDao.class), new InMemoryObjectStorage(), new OssProperties(),
                baseUrl, runtimeVersion, "x.x.x", false);
        return new WorkitemCliUploadTokenService(new JwtService(props), workitemDao, memberDao, branding);
    }

    private WorkitemCliDownloadTokenService realDownloadTokenService(String baseUrl, String runtimeVersion) {
        WorkitemDao workitemDao = mock(WorkitemDao.class);
        WorkspaceMemberDao memberDao = mock(WorkspaceMemberDao.class);
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(50063L);
        workitem.setTenantId(WORKSPACE_ID);
        when(workitemDao.findById(50063L)).thenReturn(workitem);
        WorkspaceMemberDO member = new WorkspaceMemberDO();
        member.setTenantId(WORKSPACE_ID);
        member.setUserId(USER_ID);
        member.setAccessLevel("READ_ONLY");
        member.setStatus(0);
        member.setIsDeleted(0);
        when(memberDao.findByWorkspaceAndUser(WORKSPACE_ID, USER_ID)).thenReturn(member);
        Environment env = mock(Environment.class);
        when(env.getActiveProfiles()).thenReturn(new String[]{"daily"});
        JwtProperties props = new JwtProperties(env);
        props.setSecret("test-secret-key-that-is-long-enough-32bytes!");
        props.setAccessTtlSeconds(3600);
        props.setRefreshTtlSeconds(7200);
        PlatformBrandingService branding = new PlatformBrandingService(
                mock(PlatformBrandingDao.class), new InMemoryObjectStorage(), new OssProperties(),
                baseUrl, runtimeVersion, "x.x.x", false);
        return new WorkitemCliDownloadTokenService(new JwtService(props), workitemDao, memberDao, branding);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"zh-CN,scope",
            "en-US,scope",
            "zh-CN,workspace",
            "en-US,workspace",
            "zh-CN,positive",
            "en-US,positive",
            "zh-CN,pending",
            "en-US,pending",
            "zh-CN,lifecycleFields",
            "en-US,lifecycleFields",
            "zh-CN,lifecycleAction",
            "en-US,lifecycleAction",
            "zh-CN,recovery",
            "en-US,recovery",
            "zh-CN,iso",
            "en-US,iso",
            "zh-CN,version",
            "en-US,version",
            "zh-CN,range",
            "en-US,range",
            "zh-CN,source",
            "en-US,source",
            "zh-CN,status",
            "en-US,status",
            "zh-CN,page",
            "en-US,page",
            "zh-CN,runPage",
            "en-US,runPage",
            "zh-CN,action",
            "en-US,action"})
    void ownedToolValidatorsCarryExplicitIntentWithoutChangingRawContracts(String language,String problem) {
        var args=new java.util.LinkedHashMap<String,Object>(); args.put("workspaceId",WORKSPACE_ID);args.put("id",99L);
        String tool=switch(problem) {
            case "scope", "workspace", "positive" -> "autowonder.get_workitem";
            case "pending" -> "autowonder.expose_workitem_artifact";
            case "lifecycleFields", "lifecycleAction" -> "autowonder.update_agent";
            case "recovery" -> "autowonder.control_delivery";
            case "iso" -> "autowonder.create_scheduled_task";
            case "version" -> "autowonder.delete_scheduled_task";
            case "range" -> "autowonder.update_scheduled_task";
            case "source" -> "autowonder.list_workitem_documents";
            case "status", "page" -> "autowonder.list_scheduled_tasks";
            case "runPage" -> "autowonder.list_scheduled_task_runs";
            case "action" -> "autowonder.transition_scheduled_task";
            default -> "autowonder.search_memories";
        };
        switch(problem) {
            case "scope" -> args.put("workspaceId",WORKSPACE_ID+1);
            case "workspace" -> args.remove("workspaceId");
            case "positive" -> args.put("workspaceId",0);
            case "pending" -> args.put("sha256","raw-digest");
            case "lifecycleFields" -> {args.put("lifecycleAction","offline");args.put("name","raw用户名");}
            case "lifecycleAction" -> args.put("lifecycleAction","unknown");
            case "recovery" -> {args.put("workitemId",99L);args.put("action","unknown");}
            case "iso" -> {args.put("name","rawname");args.put("instructionMd","raw AI instruction");args.put("squadId",1L);args.put("initialAgentId",1L);args.put("scheduleType","ONCE");args.put("timezone","UTC");args.put("runAt","<bad-date>");}
            case "range" -> {args.put("version",0);args.put("startDeadlineSeconds",2147483648L);var taskService=mock(ScheduledTaskService.class);var task=new ScheduledTaskVO();task.setCreatorId(USER_ID);when(taskService.get(99L,WORKSPACE_ID)).thenReturn(task);ReflectionTestUtils.setField(service,"scheduledTaskService",taskService);}
            case "source" -> args.put("sourceType","UNKNOWN");
            case "status" -> args.put("status","UNKNOWN");
            case "page", "runPage" -> args.put("size",101);
            case "action" -> args.put("action","UNKNOWN");
            default -> { }
        }
        String diagnostic=switch(problem) {
            case "scope" -> "任务作用域令牌不能访问其他工作空间";
            case "workspace" -> "工作空间域工具必须传入 workspaceId，可通过 autowonder.list_projects 获取";
            case "positive" -> "workspaceId 必须是正整数";
            case "pending" -> "pending 分享需要有效的 dispatchId";
            case "lifecycleFields" -> "lifecycleAction 与字段更新参数互斥，请只传其中一类";
            case "lifecycleAction" -> "lifecycleAction 仅支持 offline/online";
            case "recovery" -> "不支持的恢复操作";
            case "iso" -> "runAt 必须是 ISO-8601 时间";
            case "version" -> "version 必须提供且不能为负数";
            case "range" -> "startDeadlineSeconds 超出整数范围";
            case "source" -> "sourceType 仅支持 WORKITEM/SCHEDULED_TASK";
            case "status" -> "status 仅支持 ACTIVE/PAUSED/EXHAUSTED/ARCHIVED";
            case "page", "runPage" -> "size 必须在 1-100 之间且 offset 不能为负数";
            case "action" -> "action 仅支持 enable/pause/archive/run-now/pause-run/resume-run/cancel-run";
            default -> "持久记忆只能由数字人任务维护；人工管理请使用 memory-stores API";
        };
        String english=switch(problem) {
            case "scope" -> "A task-scoped token cannot access another workspace";
            case "workspace" -> "Workspace-scoped tools require workspaceId. Obtain it with autowonder.list_projects";
            case "positive" -> "workspaceId must be a positive integer";
            case "pending" -> "A pending share requires a valid dispatchId";
            case "lifecycleFields" -> "lifecycleAction and field updates are mutually exclusive. Provide only one of them";
            case "lifecycleAction" -> "lifecycleAction supports only offline/online";
            case "recovery" -> "Unsupported recovery action";
            case "iso" -> "runAt must be an ISO-8601 timestamp";
            case "version" -> "version is required and must not be negative";
            case "range" -> "startDeadlineSeconds is outside the integer range";
            case "source" -> "sourceType supports only WORKITEM/SCHEDULED_TASK";
            case "status" -> "status supports only ACTIVE/PAUSED/EXHAUSTED/ARCHIVED";
            case "page", "runPage" -> "size must be between 1 and 100 and offset must not be negative";
            case "action" -> "action supports only enable/pause/archive/run-now/pause-run/resume-run/cancel-run";
            default -> "Persistent memory can only be maintained by Agent tasks. Use the memory-stores API for manual management";
        };
        var caller=problem.equals("scope") ? scopedPrincipal(WorkspaceAccessLevel.READ_WRITE) : principal;
        var error=assertThrows(BizException.class,()->service.call(caller,tool,args));
        assertEquals(problem.equals("scope") ? ErrorCode.NO_PERMISSION.getCode() : java.util.Set.of("workspace","positive","pending").contains(problem) ? ErrorCode.PARAM_INVALID.getCode() : problem.equals("recovery") ? ErrorCode.CONFLICT.getCode() : ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(),error.getCode());
        assertEquals(diagnostic,error.getMessage());assertEquals(diagnostic,error.getLocalizedMessage());assertNull(error.getCause());
        assertEquals(99L,args.get("id"));
        org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.forLanguageTag(language));
        try { assertEquals(language.equals("en-US") ? english : diagnostic,com.aliyun.autowonder.common.result.Result.fail(error).getMessage()); }
        finally { org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext(); }
    }


    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"zh","en"})
    void actualCategoryBatchProducerReachesMcpWithoutEnvelopeOrRawIntentInference(String language) {
        var skills=mock(com.aliyun.autowonder.skill.SkillDao.class);
        var categories=mock(com.aliyun.autowonder.category.CategoryDao.class);
        var refs=mock(com.aliyun.autowonder.category.SkillCategoryRefDao.class);
        var actual=new CategoryService(categories,refs,skills);
        var cause=new IllegalStateException("raw cause");
        var raw=new BizException(ErrorCode.SKILL_NOT_FOUND,"技能不存在");
        when(skills.findByIdForUpdate(5L)).thenThrow(raw);
        var unknown=BizException.keyed(ErrorCode.SKILL_NOT_FOUND,"unknown.task23c",new Object[]{},"<b>raw</b>{0}",cause);
        when(skills.findByIdForUpdate(6L)).thenThrow(unknown);
        when(categoryService.batchSetSkillCategory(anyList(),any(),eq(100L),eq(7L))).thenAnswer(inv ->
            actual.batchSetSkillCategory(inv.getArgument(0),inv.getArgument(1),100L,7L));
        org.springframework.context.i18n.LocaleContextHolder.setLocale(language.equals("en")?java.util.Locale.US:java.util.Locale.CHINA);
        try {
            var items=(List<BatchSkillCategoryResultVO>)call(principal,"autowonder.batch_set_skill_category",
                Map.of("skillIds",List.of(5L,6L,7L,5L),"categoryId",9L));
            assertEquals(List.of(5L,6L,7L),items.stream().map(BatchSkillCategoryResultVO::getSkillId).toList());
            assertTrue(items.stream().noneMatch(BatchSkillCategoryResultVO::isSuccess));
            assertEquals("技能不存在",items.get(0).getMessage());assertEquals("<b>raw</b>{0}",items.get(1).getMessage());
            assertSame(cause,unknown.getCause());assertEquals("技能不存在",raw.getMessage());verifyNoInteractions(categories,refs);
            assertEquals(language.equals("en")?"Skill not found":"技能不存在",items.get(2).getMessage());
        } finally {org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();}
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullSource
    @org.junit.jupiter.params.provider.ValueSource(strings={"", "  "})
    void missingDispatchAgentNameCarriesSourceIntentWithoutInferringAuthoredSameLookingName(String name) {
        if(name!=null){var source=new AgentVO();source.setName(name);when(agentService.get(40014L,WORKSPACE_ID)).thenReturn(source);}
        var d = dispatch(321L, 100L, 99L, 40014L);
        when(dispatchDao.findById(321L)).thenReturn(d);
        var assigned = new WorkitemVO(); assigned.setId(99L);
        when(workitemService.assignAs(eq(99L), eq("HUMAN"), eq(77L), isNull(), isNull(), isNull(), eq(100L), eq(7L), any())).thenReturn(assigned);
        var actor = ArgumentCaptor.forClass(AssignmentActor.class);
        call(dispatchPrincipal(-321L), "autowonder.assign_workitem", Map.of("id", 99L, "assigneeType", "HUMAN", "assigneeRef", 77L));
        verify(workitemService).assignAs(eq(99L), eq("HUMAN"), eq(77L), isNull(), isNull(), isNull(), eq(100L), eq(7L), actor.capture());
        verify(agentService, times(1)).get(40014L, WORKSPACE_ID);
        assertEquals("AGENT", actor.getValue().type()); assertEquals(40014L, actor.getValue().ref());
        assertEquals("数字人", actor.getValue().displayName());
        assertEquals("AGENT_NAME_FALLBACK", new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(actor.getValue()).path("actorNameKind").asText());
    }

    @Test void dispatchAgentNameEqualToFallbackStaysRawWithoutAnAdditionalLookup() {
        var d=dispatch(321L,100L,99L,40014L);when(dispatchDao.findById(321L)).thenReturn(d);
        var source=new AgentVO();source.setName("数字人");when(agentService.get(40014L,WORKSPACE_ID)).thenReturn(source);
        var assigned=new WorkitemVO();assigned.setId(99L);
        when(workitemService.assignAs(eq(99L),eq("HUMAN"),eq(77L),isNull(),isNull(),isNull(),eq(100L),eq(7L),any())).thenReturn(assigned);
        call(dispatchPrincipal(-321L),"autowonder.assign_workitem",Map.of("id",99L,"assigneeType","HUMAN","assigneeRef",77L));
        var actor=ArgumentCaptor.forClass(AssignmentActor.class);
        verify(workitemService).assignAs(eq(99L),eq("HUMAN"),eq(77L),isNull(),isNull(),isNull(),eq(100L),eq(7L),actor.capture());
        assertEquals("数字人",actor.getValue().displayName());assertNull(actor.getValue().actorNameKind());
        verify(agentService,times(1)).get(40014L,WORKSPACE_ID);
    }


    @Test void policyOnlyMcpUpdatePreservesLaunchSettings() {
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var saved = storedConfig(4,"auto","platform","medium","260000");
        when(executorLaunchConfigService.updateModelUpgradePolicy(eq(9L),eq(WORKSPACE_ID),any(),eq(USER_ID))).thenReturn(saved);
        assertSame(saved, call(admin,"autowonder.update_executor_launch_config",Map.of("id",9L,"version",3,
                "modelUpgradePolicy",Map.of("enabled",true,"levels",List.of(Map.of("entryCount",2,"model","best"))))));
        ArgumentCaptor<UpdateExecutorLaunchConfigRequest> request = ArgumentCaptor.forClass(UpdateExecutorLaunchConfigRequest.class);
        verify(executorLaunchConfigService).updateModelUpgradePolicy(eq(9L),eq(WORKSPACE_ID),request.capture(),eq(USER_ID));
        assertEquals(2,request.getValue().getModelUpgradePolicy().getLevels().get(0).getEntryCount());
        verify(executorLaunchConfigService,never()).updateConfig(anyLong(),anyLong(),any(),anyLong());
    }

    @Test
    void workitemCollaborationToolsDelegateAndStayReadOnly() {
        var watchers = mock(com.aliyun.autowonder.workitem.WorkitemWatcherService.class);
        ReflectionTestUtils.setField(service, "workitemWatchers", watchers);
        when(watchers.follow(99L, WORKSPACE_ID, USER_ID))
                .thenReturn(new com.aliyun.autowonder.workitem.dto.WatchStateVO(99L, true, 3));
        when(watchers.unfollow(99L, WORKSPACE_ID, USER_ID))
                .thenReturn(new com.aliyun.autowonder.workitem.dto.WatchStateVO(99L, false, 2));
        var participant = new com.aliyun.autowonder.workitem.dto.ParticipantVO();
        participant.setUserId(USER_ID);
        participant.setName("Watcher");
        when(watchers.listWatchers(99L, WORKSPACE_ID)).thenReturn(List.of(participant));
        var timeline = new ArrayList<com.aliyun.autowonder.workitem.dto.TimelineItemVO>();
        when(workitemService.getUnifiedTimeline(99L)).thenReturn(timeline);
        when(workitemService.getParticipants(99L, WORKSPACE_ID)).thenReturn(List.of(participant));
        var progress = new com.aliyun.autowonder.workitem.dto.DeliveryProgressVO();
        when(workitemService.getDeliveryProgress(99L, WORKSPACE_ID)).thenReturn(progress);

        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);
        assertEquals(Map.of("workitemId", 99L, "watched", true, "watcherCount", 3),
                call(readOnly, "autowonder.watch_workitem", Map.of("id", 99L, "action", "watch")));
        assertEquals(Map.of("workitemId", 99L, "watched", false, "watcherCount", 2),
                call(readOnly, "autowonder.watch_workitem", Map.of("id", 99L, "action", "unwatch")));
        assertEquals(List.of(participant), call(readOnly, "autowonder.list_workitem_watchers", Map.of("id", 99L)));
        assertSame(timeline, call(readOnly, "autowonder.get_workitem_timeline", Map.of("id", 99L)));
        assertEquals(List.of(participant), call(readOnly, "autowonder.get_workitem_participants", Map.of("id", 99L)));
        assertSame(progress, call(readOnly, "autowonder.get_workitem_delivery_progress", Map.of("id", 99L)));
        verify(guidanceService).attachInteractionStatuses(WORKSPACE_ID, 99L, timeline);

        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(readOnly, "autowonder.watch_workitem", Map.of("id", 99L, "action", "follow"))).getCode());

        ReflectionTestUtils.setField(service, "workitemWatchers", null);
        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), assertThrows(BizException.class,
                () -> call(readOnly, "autowonder.list_workitem_watchers", Map.of("id", 99L))).getCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void workitemTimelineNormalizesMissingInteractionsAgainstPublishedSchema() {
        var create = new TimelineItemVO();
        create.setId(1L); create.setType("system"); create.setEventType("CREATE");
        create.setContent("Work item created"); create.setGmtCreate(new Date());
        var plain = new TimelineItemVO();
        plain.setId(2L); plain.setType("comment"); plain.setContent("plain comment");
        plain.setGmtCreate(new Date());
        var answered = new TimelineItemVO();
        answered.setId(3L); answered.setType("comment"); answered.setContent("question");
        answered.setGmtCreate(new Date());
        var nestedReply = new TimelineItemVO();
        nestedReply.setId(4L); nestedReply.setType("comment"); nestedReply.setContent("reply");
        nestedReply.setGmtCreate(new Date());
        var timeline = new ArrayList<>(List.of(create, plain, answered, nestedReply));
        when(workitemService.getUnifiedTimeline(99L)).thenReturn(timeline);
        doAnswer(invocation -> {
            var interaction = new CommentInteractionVO();
            interaction.setGuidanceId(701L);
            interaction.setTargetAgentId(40013L);
            interaction.setTargetAgentName("AW全栈开发");
            interaction.setStatus("APPLIED");
            interaction.setReplyCommentId(4L);
            interaction.setReplyContent("reply");
            answered.setInteractions(new ArrayList<>(List.of(interaction)));
            timeline.remove(nestedReply);
            return null;
        }).when(guidanceService).attachInteractionStatuses(WORKSPACE_ID, 99L, timeline);

        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);
        var result = (List<TimelineItemVO>) call(readOnly, "autowonder.get_workitem_timeline", Map.of("id", 99L));

        assertEquals(3, result.size());
        assertTrue(create.getInteractions().isEmpty());
        assertTrue(plain.getInteractions().isEmpty());
        assertNotSame(create.getInteractions(), plain.getInteractions());
        assertEquals(1, answered.getInteractions().size());
        assertEquals(701L, answered.getInteractions().get(0).getGuidanceId());
        assertEquals("APPLIED", answered.getInteractions().get(0).getStatus());
        assertEquals(4L, answered.getInteractions().get(0).getReplyCommentId());
        assertEquals(List.of(1L, 2L, 3L), result.stream().map(TimelineItemVO::getId).toList());

        var repeated = (List<TimelineItemVO>) call(readOnly, "autowonder.get_workitem_timeline", Map.of("id", 99L));
        assertEquals(result.stream().map(TimelineItemVO::getId).toList(),
                repeated.stream().map(TimelineItemVO::getId).toList());
        assertTrue(create.getInteractions().isEmpty());
        assertEquals(1, answered.getInteractions().size());
        verify(guidanceService, times(2)).attachInteractionStatuses(WORKSPACE_ID, 99L, timeline);

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withUserConfiguration(JacksonConfig.class)
                .run(context -> {
                    ObjectMapper appMapper = context.getBean(ObjectMapper.class);
                    Map<String, Object> schema = outputSchemaFor("autowonder.get_workitem_timeline");
                    Map<String, Object> structured = appMapper.convertValue(Map.of("items", result), Map.class);
                    assertTrue(validateOutputSchema(appMapper, schema, structured).isEmpty(),
                            "normalized timeline must satisfy the published outputSchema");
                    TimelineItemVO raw = new TimelineItemVO();
                    raw.setId(9L); raw.setType("system");
                    raw.setInteractions(null);
                    Map<String, Object> invalid = appMapper.convertValue(Map.of("items", List.of(raw)), Map.class);
                    var errors = validateOutputSchema(appMapper, schema, invalid);
                    assertFalse(errors.isEmpty());
                    assertTrue(errors.toString().contains("interactions"));
                });
    }

    @Test
    void workitemTimelineEmptyListStaysEmpty() {
        when(workitemService.getUnifiedTimeline(98L)).thenReturn(new ArrayList<>());
        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);
        var result = (List<?>) call(readOnly, "autowonder.get_workitem_timeline", Map.of("id", 98L));

        assertTrue(result.isEmpty());
        verify(guidanceService).attachInteractionStatuses(eq(WORKSPACE_ID), eq(98L), anyList());
    }

    @Test
    void workitemTimelineHttpCallKeepsStructuredAndTextJsonAligned() throws Exception {
        var create = new TimelineItemVO();
        create.setId(1L); create.setType("system"); create.setEventType("CREATE");
        create.setContent("Work item created");
        when(workitemService.getUnifiedTimeline(99L)).thenReturn(new ArrayList<>(List.of(create)));
        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);
        var tokens = mock(McpAccessTokenService.class);
        when(tokens.authenticate("Bearer fixture", null)).thenReturn(readOnly);
        var mvc = MockMvcBuilders.standaloneSetup(new McpController(tokens, service, mock(McpSseService.class))).build();

        String body = mvc.perform(post("/api/mcp").header("Authorization", "Bearer fixture")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\","
                                + "\"params\":{\"name\":\"autowonder.get_workitem_timeline\","
                                + "\"arguments\":{\"workspaceId\":100,\"id\":99}}}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var response = new ObjectMapper().readTree(body);
        var structured = response.at("/result/structuredContent");
        assertTrue(structured.at("/items/0/interactions").isArray());
        assertEquals(0, structured.at("/items/0/interactions").size());
        var textJson = new ObjectMapper().readTree(response.at("/result/content/0/text").asText());
        assertEquals(structured.at("/items/0/id"), textJson.at("/items/0/id"));
        assertEquals(structured.at("/items/0/type"), textJson.at("/items/0/type"));
        assertTrue(textJson.at("/items/0/interactions").isArray());
        assertEquals(0, textJson.at("/items/0/interactions").size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void workitemParticipantsFillStableNamesForDeletedAgentsAgainstPublishedSchema() {
        var deletedAgent = new ParticipantVO();
        deletedAgent.setUserId(42L); deletedAgent.setTargetType("AGENT"); deletedAgent.setDisplayId("42");
        deletedAgent.setAgent(true); deletedAgent.setRole("AGENT"); deletedAgent.setRoleName("开发小队成员");
        deletedAgent.setExecutorStatus("OFFLINE");
        var blankNamed = new ParticipantVO();
        blankNamed.setUserId(43L); blankNamed.setTargetType("AGENT"); blankNamed.setDisplayId(" ");
        blankNamed.setAgent(true); blankNamed.setName("   "); blankNamed.setExecutorStatus("OFFLINE");
        var normalAgent = new ParticipantVO();
        normalAgent.setUserId(44L); normalAgent.setTargetType("AGENT"); normalAgent.setDisplayId("44");
        normalAgent.setAgent(true); normalAgent.setName("Agent  Dev"); normalAgent.setOnline(true);
        normalAgent.setExecutorStatus("ONLINE");
        var human = new ParticipantVO();
        human.setUserId(7L); human.setTargetType("HUMAN"); human.setDisplayId("7");
        human.setName("蔡何"); human.setExecutorStatus("OFFLINE");
        var participants = new ArrayList<>(List.of(human, deletedAgent, blankNamed, normalAgent));
        when(workitemService.getParticipants(99L, WORKSPACE_ID)).thenReturn(participants);

        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);
        var first = (List<ParticipantVO>) call(readOnly, "autowonder.get_workitem_participants", Map.of("id", 99L));

        assertEquals("42", deletedAgent.getName());
        assertEquals("43", blankNamed.getName());
        assertEquals("Agent  Dev", normalAgent.getName());
        assertEquals("蔡何", human.getName());
        assertEquals("42", deletedAgent.getDisplayId());
        assertEquals(42L, deletedAgent.getUserId());
        assertEquals("OFFLINE", deletedAgent.getExecutorStatus());
        assertTrue(deletedAgent.isAgent());
        assertEquals(List.of("蔡何", "42", "43", "Agent  Dev"),
                first.stream().map(ParticipantVO::getName).toList());

        var second = (List<ParticipantVO>) call(readOnly, "autowonder.get_workitem_participants", Map.of("id", 99L));
        assertEquals(first.stream().map(ParticipantVO::getName).toList(),
                second.stream().map(ParticipantVO::getName).toList());
        verify(workitemService, times(2)).getParticipants(99L, WORKSPACE_ID);
        verifyNoInteractions(guidanceService);

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withUserConfiguration(JacksonConfig.class)
                .run(context -> {
                    ObjectMapper appMapper = context.getBean(ObjectMapper.class);
                    Map<String, Object> schema = outputSchemaFor("autowonder.get_workitem_participants");
                    Map<String, Object> structured = appMapper.convertValue(Map.of("items", first), Map.class);
                    assertTrue(validateOutputSchema(appMapper, schema, structured).isEmpty(),
                            "participants must satisfy the published outputSchema");
                    var raw = new ParticipantVO();
                    raw.setUserId(42L); raw.setTargetType("AGENT"); raw.setDisplayId("42");
                    raw.setAgent(true); raw.setRole("AGENT"); raw.setRoleName("开发小队成员");
                    raw.setExecutorStatus("OFFLINE");
                    Map<String, Object> invalid = appMapper.convertValue(Map.of("items", List.of(raw)), Map.class);
                    var errors = validateOutputSchema(appMapper, schema, invalid);
                    assertFalse(errors.isEmpty());
                    assertTrue(errors.toString().contains("name"));
                });
    }

    @Test
    void workitemParticipantsLeaveAgentWithoutDisplayIdOrUserIdUntouched() {
        var unidentified = new ParticipantVO();
        unidentified.setTargetType("AGENT");
        unidentified.setAgent(true);
        unidentified.setDisplayId("   ");
        when(workitemService.getParticipants(99L, WORKSPACE_ID))
                .thenReturn(new ArrayList<>(List.of(unidentified)));
        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);

        call(readOnly, "autowonder.get_workitem_participants", Map.of("id", 99L));

        assertNull(unidentified.getName());
        assertNull(unidentified.getUserId());
        assertEquals("   ", unidentified.getDisplayId());
    }

    @Test
    @SuppressWarnings("unchecked")
    void workitemCollaborationControlsKeepNullableExecutorAgentNameAndWatcherSchema() {
        var watchers = mock(com.aliyun.autowonder.workitem.WorkitemWatcherService.class);
        ReflectionTestUtils.setField(service, "workitemWatchers", watchers);
        var watcher = new ParticipantVO();
        watcher.setUserId(7L); watcher.setTargetType("HUMAN"); watcher.setDisplayId("7"); watcher.setName("Watcher");
        when(watchers.listWatchers(99L, WORKSPACE_ID)).thenReturn(List.of(watcher));
        var executor = executor(9L, 5L, "QODER_CLI");
        executor.setAgentName(null);
        when(executorService.listAll(WORKSPACE_ID, null)).thenReturn(List.of(executor));

        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);
        var watchersResult = (List<ParticipantVO>) call(readOnly, "autowonder.list_workitem_watchers", Map.of("id", 99L));
        var executorsResult = (List<com.aliyun.autowonder.executor.dto.ExecutorVO>) call(
                readOnly, "autowonder.list_executors", Map.of());
        assertEquals("Watcher", watchersResult.get(0).getName());
        assertNull(executorsResult.get(0).getAgentName());

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withUserConfiguration(JacksonConfig.class)
                .run(context -> {
                    ObjectMapper appMapper = context.getBean(ObjectMapper.class);
                    Map<String, Object> watcherPayload = appMapper.convertValue(Map.of("items", watchersResult), Map.class);
                    assertTrue(validateOutputSchema(appMapper, outputSchemaFor("autowonder.list_workitem_watchers"),
                            watcherPayload).isEmpty());
                    Map<String, Object> executorPayload = appMapper.convertValue(Map.of("items", executorsResult), Map.class);
                    assertTrue(validateOutputSchema(appMapper, outputSchemaFor("autowonder.list_executors"),
                            executorPayload).isEmpty(), "null executor agentName must remain accepted");
                });
    }

    @Test
    void workitemTimelineAndParticipantsKeepPermissionAndWorkspaceIsolation() {
        var scoped = scopedPrincipal(WorkspaceAccessLevel.READ_ONLY);
        for (String tool : List.of("autowonder.get_workitem_timeline", "autowonder.get_workitem_participants")) {
            assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                    () -> service.call(scoped, tool,
                            Map.of("workspaceId", WORKSPACE_ID + 1, "id", 99L))).getCode());
        }
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenThrow(new BizException(ErrorCode.WORKSPACE_NOT_MEMBER));
        for (String tool : List.of("autowonder.get_workitem_timeline", "autowonder.get_workitem_participants")) {
            assertEquals(ErrorCode.WORKSPACE_NOT_MEMBER.getCode(), assertThrows(BizException.class,
                    () -> call(McpAccessTokenService.Principal.personal(USER_ID, 1L), tool,
                            Map.of("id", 99L))).getCode());
        }
        verifyNoInteractions(workitemService);
    }

    @Test
    void workitemTimelineAndParticipantsPropagateWorkitemNotFound() {
        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);
        when(workitemService.getUnifiedTimeline(99L)).thenThrow(new BizException(ErrorCode.WORKITEM_NOT_FOUND));
        when(workitemService.getParticipants(99L, WORKSPACE_ID))
                .thenThrow(new BizException(ErrorCode.WORKITEM_NOT_FOUND));
        for (String tool : List.of("autowonder.get_workitem_timeline", "autowonder.get_workitem_participants")) {
            assertEquals(ErrorCode.WORKITEM_NOT_FOUND.getCode(), assertThrows(BizException.class,
                    () -> call(readOnly, tool, Map.of("id", 99L))).getCode());
        }
        verify(guidanceService, never()).attachInteractionStatuses(anyLong(), anyLong(), anyList());
    }

    @Test
    void timelineToolDescriptionSchemaAndDocsDescribeActualSources() throws Exception {
        var tool = toolByName("autowonder.get_workitem_timeline");
        String description = tool.getDescription();
        assertTrue(description.contains("system events"));
        assertTrue(description.contains("comments"));
        assertTrue(description.contains("interaction statuses"));
        assertTrue(description.contains("get_workitem_delivery_progress"));
        assertFalse(description.contains("clarification turns"));
        Map<String, Object> itemSchema = itemsSchema(outputSchemaFor("autowonder.get_workitem_timeline"));
        String typeDescription = String.valueOf(property(itemSchema, "type").get("description"));
        assertTrue(typeDescription.contains("system"));
        assertTrue(typeDescription.contains("comment"));
        assertFalse(typeDescription.toLowerCase().contains("clarification"));
        String docs = java.nio.file.Files.readString(
                java.nio.file.Path.of("docs/mcp-collaboration-and-config-tools.md"));
        assertTrue(docs.contains("系统事件、评论及评论交互状态"));
        assertTrue(docs.contains("不返回完整澄清对话"));
        assertTrue(docs.contains("get_workitem_delivery_progress"));
    }

    @Test
    void insightsWorkHoursToolsRespectReadOnlyAndAdminAccessAndDelegateToService() {
        var workHours = mock(com.aliyun.autowonder.insights.workhours.InsightsWorkHoursService.class);
        ReflectionTestUtils.setField(service, "insightsWorkHoursService", workHours);
        var summary = new com.aliyun.autowonder.insights.dto.InsightsWorkHoursVO(
                "08:30", "17:30", "Asia/Shanghai", "CALENDAR_2026");
        when(workHours.getSummary(WORKSPACE_ID)).thenReturn(summary);
        when(workHours.updateWorkHours(WORKSPACE_ID, "08:30", "17:30", USER_ID, "MCP", null)).thenReturn(summary);
        when(workHours.updateWorkHours(WORKSPACE_ID, "08:30", "17:30", USER_ID, "MCP", "Asia/Tokyo"))
                .thenReturn(summary);

        assertSame(summary, call(principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.get_insights_work_hours", Map.of()));
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.update_insights_work_hours",
                        Map.of("workStart", "08:30", "workEnd", "17:30"))).getCode());
        assertSame(summary, call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.update_insights_work_hours",
                Map.of("workStart", "08:30", "workEnd", "17:30")));
        verify(workHours).updateWorkHours(WORKSPACE_ID, "08:30", "17:30", USER_ID, "MCP", null);
        assertSame(summary, call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.update_insights_work_hours",
                Map.of("workStart", "08:30", "workEnd", "17:30", "timezone", "Asia/Tokyo")));
        verify(workHours).updateWorkHours(WORKSPACE_ID, "08:30", "17:30", USER_ID, "MCP", "Asia/Tokyo");
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.update_insights_work_hours",
                        Map.of("workStart", "08:30", "workEnd", "17:30", "timezone", 7))).getCode());
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal(WorkspaceAccessLevel.ADMIN), "autowonder.update_insights_work_hours",
                        Map.of("workStart", "08:30"))).getCode());
        ReflectionTestUtils.setField(service, "insightsWorkHoursService", null);
        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), assertThrows(BizException.class,
                () -> call(principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.get_insights_work_hours", Map.of())).getCode());
    }

    @Test
    void environmentVariableToolsMaskValuesAndKeepAdminWrites() {
        var variables = mock(EnvironmentVariableService.class);
        ReflectionTestUtils.setField(service, "environmentVariableService", variables);
        var masked = new EnvironmentVariableVO(5L, "API_TOKEN", "**", "SECRET", "desc", null,
                new Date(), new Date(), 2, 1, 0);
        when(variables.list(WORKSPACE_ID)).thenReturn(List.of(masked));
        when(variables.create(eq(WORKSPACE_ID), eq(USER_ID), any())).thenReturn(masked);
        when(variables.update(eq(WORKSPACE_ID), eq(USER_ID), eq(5L), any())).thenReturn(masked);

        var readOnly = principal(WorkspaceAccessLevel.READ_ONLY);
        var listed = (List<?>) call(readOnly, "autowonder.list_environment_variables", Map.of());
        assertEquals(List.of(masked), listed);
        assertEquals("**", ((EnvironmentVariableVO) listed.get(0)).getValue());

        var admin = principal(WorkspaceAccessLevel.ADMIN);
        assertSame(masked, call(admin, "autowonder.create_environment_variable",
                Map.of("name", "API_TOKEN", "value", "plain-secret", "description", "desc")));
        var createRequest = ArgumentCaptor.forClass(CreateEnvironmentVariableRequest.class);
        verify(variables).create(eq(WORKSPACE_ID), eq(USER_ID), createRequest.capture());
        assertEquals("plain-secret", createRequest.getValue().getValue());

        assertSame(masked, call(admin, "autowonder.update_environment_variable",
                Map.of("id", 5L, "name", "API_TOKEN", "updateValue", false)));
        var updateRequest = ArgumentCaptor.forClass(UpdateEnvironmentVariableRequest.class);
        verify(variables).update(eq(WORKSPACE_ID), eq(USER_ID), eq(5L), updateRequest.capture());
        assertNull(updateRequest.getValue().getValue());
        assertEquals(Boolean.FALSE, updateRequest.getValue().isUpdateValue());

        assertSame(masked, call(admin, "autowonder.update_environment_variable",
                Map.of("id", 5L, "name", "API_TOKEN", "updateValue", true, "value", "rotated-secret")));
        var rotateRequest = ArgumentCaptor.forClass(UpdateEnvironmentVariableRequest.class);
        verify(variables, times(2)).update(eq(WORKSPACE_ID), eq(USER_ID), eq(5L), rotateRequest.capture());
        assertEquals("rotated-secret", rotateRequest.getAllValues().get(1).getValue());
        assertEquals(Boolean.TRUE, rotateRequest.getAllValues().get(1).isUpdateValue());

        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(admin, "autowonder.create_environment_variable", Map.of("name", "N"))).getCode());
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(admin, "autowonder.update_environment_variable",
                        Map.of("id", 5L, "name", "API_TOKEN", "updateValue", true))).getCode());
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(admin, "autowonder.update_environment_variable",
                        Map.of("id", 5L, "name", "API_TOKEN", "updateValue", "yes"))).getCode());
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(principal(WorkspaceAccessLevel.READ_WRITE), "autowonder.create_environment_variable",
                        Map.of("name", "N", "value", "v"))).getCode());
        ReflectionTestUtils.setField(service, "environmentVariableService", null);
        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), assertThrows(BizException.class,
                () -> call(admin, "autowonder.list_environment_variables", Map.of())).getCode());
    }

    @Test
    void agentCollabBindingsDeduplicateAndNeverReadValues() {
        var variables = mock(EnvironmentVariableService.class);
        ReflectionTestUtils.setField(service, "environmentVariableService", variables);

        assertEquals(Map.of("environmentVariableIds", List.of(11L, 12L)), call(principal,
                "autowonder.bind_agent_environment_variables",
                Map.of("agentId", 5L, "environmentVariableIds", List.of(11L, 11L, 12L))));
        verify(agentService).addEnvironmentVariableRef(5L, 11L, WORKSPACE_ID, USER_ID);
        verify(agentService).addEnvironmentVariableRef(5L, 12L, WORKSPACE_ID, USER_ID);

        assertEquals(Map.of("environmentVariableIds", List.of(11L)), call(principal,
                "autowonder.unbind_agent_environment_variables",
                Map.of("agentId", 5L, "environmentVariableIds", List.of(11L))));
        verify(agentService).removeEnvironmentVariableRef(5L, 11L, WORKSPACE_ID, USER_ID);
        verifyNoInteractions(variables);

        assertEquals(Map.of("memoryIds", List.of(21L, 22L)), call(principal,
                "autowonder.bind_agent_memories",
                Map.of("agentId", 5L, "memoryIds", List.of(21L, 21L, 22L), "source", "DISPATCH")));
        var memoryRequest = ArgumentCaptor.forClass(MemoryRefRequest.class);
        verify(agentService, times(2)).addMemoryRef(eq(5L), memoryRequest.capture(),
                eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals(List.of(21L, 22L), memoryRequest.getAllValues().stream()
                .map(MemoryRefRequest::getMemoryId).toList());
        assertTrue(memoryRequest.getAllValues().stream().allMatch(r -> "DISPATCH".equals(r.getSource())));

        assertEquals(Map.of("memoryIds", List.of(22L)), call(principal,
                "autowonder.unbind_agent_memories", Map.of("agentId", 5L, "memoryIds", List.of(22L))));
        verify(agentService).removeMemoryRef(5L, 22L, WORKSPACE_ID, USER_ID);

        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.bind_agent_memories",
                        Map.of("agentId", 5L, "memoryIds", List.of()))).getCode());
    }

    @Test
    void updateSquadFillsOmittedFieldsFromCurrentRecord() {
        var current = new SquadVO();
        current.setId(42L);
        current.setName("Core");
        current.setDescription("old description");
        current.setOwnerId(77L);
        current.setDebugLogEnabled(true);
        when(squadService.get(42L)).thenReturn(current);
        when(squadService.update(eq(42L), any(), eq(WORKSPACE_ID), eq(USER_ID))).thenReturn(current);

        assertSame(current, call(principal, "autowonder.update_squad", Map.of("id", 42L, "name", "Renamed")));
        var request = ArgumentCaptor.forClass(UpdateSquadRequest.class);
        verify(squadService).update(eq(42L), request.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        assertEquals("Renamed", request.getValue().getName());
        assertEquals("old description", request.getValue().getDescription());
        assertEquals(77L, request.getValue().getOwnerId());
        assertEquals(Boolean.TRUE, request.getValue().getDebugLogEnabled());

        call(principal, "autowonder.update_squad",
                Map.of("id", 42L, "description", "new description", "ownerId", 88L, "debugLogEnabled", false));
        var fullRequest = ArgumentCaptor.forClass(UpdateSquadRequest.class);
        verify(squadService, times(2)).update(eq(42L), fullRequest.capture(), eq(WORKSPACE_ID), eq(USER_ID));
        var second = fullRequest.getAllValues().get(1);
        assertEquals("Core", second.getName());
        assertEquals("new description", second.getDescription());
        assertEquals(88L, second.getOwnerId());
        assertEquals(Boolean.FALSE, second.getDebugLogEnabled());

        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.update_squad", Map.of("id", 42L))).getCode());
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.update_squad",
                        Map.of("id", 42L, "debugLogEnabled", "on"))).getCode());
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.update_squad",
                        Map.of("id", 42L, "name", "Renamed"))).getCode());
    }

    @Test
    void skillPackageToolsReturnMetadataAndRefuseSecretsOrOversizedPayloads() {
        var skill = new SkillVO();
        skill.setId(7L);
        when(skillService.get(7L)).thenReturn(skill);
        var textFile = new SkillPackageFileVO("SKILL.md", "SKILL.md", false, 10L, SkillPackageService.KIND_TEXT);
        var binaryFile = new SkillPackageFileVO("logo.png", "logo.png", false, 10L, "IMAGE");
        var directory = new SkillPackageFileVO("references", "references", true, 0L, "DIR");
        var listing = new SkillPackageFilesVO(List.of(textFile, binaryFile, directory), "zip");
        when(skillPackageService.listPackageFiles(skill)).thenReturn(listing);

        assertEquals(listing, call(principal, "autowonder.list_skill_package_files", Map.of("id", 7L)));

        var file = new SkillPackageFileContentVO("SKILL.md", "SKILL.md", "# Skill");
        when(skillPackageService.readPackageFile(skill, "SKILL.md")).thenReturn(file);
        assertSame(file, call(principal, "autowonder.get_skill_package_file",
                Map.of("id", 7L, "path", "SKILL.md")));

        when(skillPackageService.readPackageFile(skill, "SKILL.md"))
                .thenReturn(new SkillPackageFileContentVO("SKILL.md", "SKILL.md", "password=supersecret"));
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.get_skill_package_file",
                        Map.of("id", 7L, "path", "SKILL.md"))).getCode());

        when(skillPackageService.readPackageFile(skill, "SKILL.md"))
                .thenReturn(new SkillPackageFileContentVO("SKILL.md", "SKILL.md", "x".repeat(300_000)));
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.get_skill_package_file",
                        Map.of("id", 7L, "path", "SKILL.md"))).getCode());

        byte[] small = "package-bytes".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var packageDownload = new SkillPackageService.PackageDownload("pkg.zip", "zip", small);
        when(skillPackageService.loadPackage(skill)).thenReturn(packageDownload);
        clearInvocations(skillPackageService);
        doAnswer(invocation -> {
            SkillPackageService.TextEntryConsumer consumer = invocation.getArgument(1);
            consumer.accept("SKILL.md", "# Skill");
            return null;
        }).when(skillPackageService).forEachTextEntry(eq(packageDownload), any());

        var download = (Map<?, ?>) call(principal, "autowonder.download_skill_package", Map.of("id", 7L));
        assertEquals("pkg.zip", download.get("fileName"));
        assertEquals((long) small.length, download.get("sizeBytes"));
        assertEquals(java.util.Base64.getEncoder().encodeToString(small), download.get("contentBase64"));
        assertEquals(64, ((String) download.get("sha256")).length());
        // Inline mode reuses the bytes already fetched by loadPackage: no listing and no per-file re-read.
        verify(skillPackageService).forEachTextEntry(eq(packageDownload), any());
        verify(skillPackageService, never()).listPackageFiles(any());
        verify(skillPackageService, never()).readPackageFile(any(), any());

        doAnswer(invocation -> {
            SkillPackageService.TextEntryConsumer consumer = invocation.getArgument(1);
            consumer.accept("SKILL.md", "token=abcd1234");
            return null;
        }).when(skillPackageService).forEachTextEntry(any(), any());
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.download_skill_package", Map.of("id", 7L))).getCode());

        doAnswer(invocation -> {
            SkillPackageService.TextEntryConsumer consumer = invocation.getArgument(1);
            consumer.accept("a.md", "x".repeat(1024 * 1024 + 1));
            return null;
        }).when(skillPackageService).forEachTextEntry(any(), any());
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.download_skill_package", Map.of("id", 7L))).getCode());

        when(skillPackageService.loadPackage(skill)).thenReturn(new SkillPackageService.PackageDownload(
                "huge.zip", "zip", new byte[1024 * 1024 + 1]));
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.download_skill_package", Map.of("id", 7L))).getCode());
    }

    @Test
    void downloadSkillPackageMintModeReturnsCliCredentialWithoutReadingThePackage() {
        var scopedSkill = new SkillVO();
        scopedSkill.setId(7L);
        when(skillService.getInTenant(7L, WORKSPACE_ID)).thenReturn(scopedSkill);
        var minted = new com.aliyun.autowonder.skill.dto.SkillPackageDownloadTokenVO();
        minted.setSkillId(7L);
        minted.setToken("awdownload_token");
        minted.setExpiresInSeconds(1800);
        minted.setDownloadUrl("https://auto-wonder.example.com/api/cli/workspaces/100/skills/7/package");
        when(skillPackageCliDownloadTokenService.mint(any(), eq(USER_ID), eq(WORKSPACE_ID), eq(scopedSkill)))
                .thenReturn(minted);

        assertSame(minted, call(principal, "autowonder.download_skill_package",
                Map.of("id", 7L, "mintDownloadToken", true)));
        verify(skillPackageService, never()).loadPackage(any());
        verify(skillPackageService, never()).forEachTextEntry(any(), any());

        ReflectionTestUtils.setField(service, "skillPackageCliDownloadTokenService", null);
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.download_skill_package",
                        Map.of("id", 7L, "mintDownloadToken", true))).getCode());
        ReflectionTestUtils.setField(service, "skillPackageCliDownloadTokenService", skillPackageCliDownloadTokenService);
    }

    @Test
    void skillConnectionTestSanitizesDiagnosticsAndRequiresCapability() {
        var connectionTests = mock(SkillConnectionTestService.class);
        ReflectionTestUtils.setField(service, "skillConnectionTestService", connectionTests);
        var result = new com.aliyun.autowonder.skill.dto.SkillConnectionTestVO();
        result.setSuccess(false);
        result.setMessage("connect failed: Authorization: Bearer abcdefgh12345678");
        result.setDurationMs(12L);
        result.setTools(List.<Map<String, Object>>of(
                Map.<String, Object>of("name", "search", "description", "uses token=abcd1234")));
        when(connectionTests.test(7L, WORKSPACE_ID, null)).thenReturn(result);

        var response = (Map<?, ?>) call(principal, "autowonder.test_skill_connection", Map.of("id", 7L));
        assertEquals(false, response.get("success"));
        assertEquals(12L, response.get("durationMs"));
        assertFalse(String.valueOf(response.get("message")).contains("abcdefgh12345678"));
        assertTrue(String.valueOf(response.get("message")).contains("[REDACTED]"));
        var tools = (List<?>) response.get("tools");
        assertEquals(1, tools.size());
        assertFalse(String.valueOf(((Map<?, ?>) tools.get(0)).get("description")).contains("abcd1234"));

        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(principal(WorkspaceAccessLevel.READ_ONLY), "autowonder.test_skill_connection",
                        Map.of("id", 7L))).getCode());
        ReflectionTestUtils.setField(service, "skillConnectionTestService", null);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID))
                .thenReturn(WorkspaceAccessLevel.READ_WRITE);
        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), assertThrows(BizException.class,
                () -> call(principal, "autowonder.test_skill_connection", Map.of("id", 7L))).getCode());
    }

    @Test
    void executorReadOnlyConfigToolsExposePolicyAndRedactedPreview() {
        var admin = principal(WorkspaceAccessLevel.ADMIN);
        var config = new ExecutorLaunchConfigVO();
        config.setVersion(3);
        config.setModel("auto");
        config.setMemoryMode("platform");
        var policy = new com.aliyun.autowonder.executor.ModelUpgradePolicy();
        policy.setEnabled(true);
        var level = new com.aliyun.autowonder.executor.ModelUpgradePolicy.Level();
        level.setEntryCount(3);
        level.setModel("best");
        policy.setLevels(List.of(level));
        config.setModelUpgradePolicy(policy);
        when(executorLaunchConfigService.readStoredConfig(9L, WORKSPACE_ID)).thenReturn(config);
        var executor = new ExecutorVO();
        executor.setId(9L);
        executor.setClientKind("QODER_CLI");
        when(executorService.getDetail(9L, WORKSPACE_ID)).thenReturn(executor);

        var policyView = (Map<?, ?>) call(admin, "autowonder.get_executor_model_upgrade_policy", Map.of("id", 9L));
        assertEquals(9L, policyView.get("executorId"));
        assertEquals(3, policyView.get("version"));
        assertEquals("QODER_CLI", policyView.get("clientKind"));
        assertSame(policy, policyView.get("modelUpgradePolicy"));

        var launchConfig = new ExecutorLaunchConfigService.LaunchConfig();
        launchConfig.memoryMode = "platform";
        launchConfig.model = "auto";
        launchConfig.reasoningEffort = "medium";
        launchConfig.contextWindow = "260000";
        launchConfig.maxConcurrentDispatches = 5;
        when(executorLaunchConfigService.previewConfig(eq(9L), eq(WORKSPACE_ID), any())).thenReturn(launchConfig);

        var preview = (ExecutorLaunchCommandVO) call(admin, "autowonder.preview_executor_launch_command",
                Map.of("id", 9L, "config", Map.of("version", 3, "model", "auto"), "os", "posix"));
        assertTrue(preview.getCommand().contains("executor-token"));
        verify(executorService, never()).getToken(anyLong(), anyLong());

        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(admin, "autowonder.preview_executor_launch_command",
                        Map.of("id", 9L, "config", Map.of("model", "auto")))).getCode());
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(admin, "autowonder.preview_executor_launch_command",
                        Map.of("id", 9L, "config", Map.of("version", "not-a-number")))).getCode());
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), assertThrows(BizException.class,
                () -> call(admin, "autowonder.preview_executor_launch_command", Map.of("id", 9L))).getCode());

        when(dispatchDao.findById(321L)).thenReturn(dispatch(321L, WORKSPACE_ID, 99L, 40014L));
        var dispatchAdmin = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, -321L,
                WorkspaceAccessLevel.ADMIN, McpAccessTokenService.CredentialType.DISPATCH);
        assertEquals(ErrorCode.NO_PERMISSION.getCode(), assertThrows(BizException.class,
                () -> call(dispatchAdmin, "autowonder.preview_executor_launch_command",
                        Map.of("id", 9L, "config", Map.of("version", 3)))).getCode());
    }

    @Test
    void collaborationToolsExposeObjectSchemasAndDocumentRedaction() {
        for (String name : List.of("autowonder.watch_workitem", "autowonder.list_workitem_watchers",
                "autowonder.get_workitem_timeline", "autowonder.get_workitem_clarifications",
                "autowonder.get_workitem_participants",
                "autowonder.get_workitem_delivery_progress", "autowonder.list_environment_variables",
                "autowonder.create_environment_variable", "autowonder.update_environment_variable",
                "autowonder.bind_agent_environment_variables", "autowonder.unbind_agent_environment_variables",
                "autowonder.bind_agent_memories", "autowonder.unbind_agent_memories",
                "autowonder.update_squad", "autowonder.list_skill_package_files",
                "autowonder.get_skill_package_file", "autowonder.download_skill_package",
                "autowonder.test_skill_connection", "autowonder.get_executor_model_upgrade_policy",
                "autowonder.preview_executor_launch_command")) {
            assertEquals("object", toolByName(name).getInputSchema().get("type"), name);
            assertEquals("object", toolByName(name).getOutputSchema().get("type"), name);
        }
        assertTrue(toolByName("autowonder.list_environment_variables").getDescription().contains("masked"));
        assertTrue(toolByName("autowonder.download_skill_package").getDescription().contains("1 MiB"));
        assertTrue(toolByName("autowonder.preview_executor_launch_command").getDescription()
                .contains("<executor-token>"));
        assertEquals(List.of("workspaceId", "id", "config"),
                schemaFor("autowonder.preview_executor_launch_command").get("required"));
        assertEquals(List.of("workspaceId", "id", "action"),
                schemaFor("autowonder.watch_workitem").get("required"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void skillPackageNegationsDeclareObjectTypeOnEveryMode() {
        for (Map.Entry<String, Integer> tool : Map.of(
                "autowonder.inspect_skill_package", 2,
                "autowonder.upload_skill_package", 3).entrySet()) {
            String toolName = tool.getKey();
            Map<String, Object> input = schemaFor(toolName);
            List<Map<String, Object>> branches = (List<Map<String, Object>>) input.get("oneOf");
            assertEquals(tool.getValue(), branches.size(), toolName);
            for (int i = 0; i < branches.size(); i++) {
                Map<String, Object> not = (Map<String, Object>) branches.get(i).get("not");
                assertEquals("object", not.get("type"),
                        toolName + " /inputSchema/oneOf/" + i + "/not/type");
            }
            assertTrue(McpSchemaAssertions.checkSchemaDocument("unit", toolName, "input", input).isEmpty(),
                    toolName + " must pass the catalog gate");
        }
    }

    @Test
    void skillPackageInputModesMatchTheAcceptedTruthTable() {
        for (String toolName : List.of("autowonder.inspect_skill_package",
                "autowonder.upload_skill_package")) {
            Map<String, Object> schema = schemaFor(toolName);
            // inspect is a global tool (no workspaceId); upload is workspace-scoped and requires it.
            Object required = schema.get("required");
            boolean workspaceScoped = required instanceof List<?> names && names.contains("workspaceId");
            assertEquals("autowonder.upload_skill_package".equals(toolName), workspaceScoped, toolName);
            for (Map.Entry<List<String>, Boolean> row : skillPackageTruthTable(workspaceScoped).entrySet()) {
                Map<String, Object> args = workspaceScoped
                        ? skillPackageArgs(WORKSPACE_ID, row.getKey())
                        : skillPackageArgsWithoutWorkspace(row.getKey());
                assertEquals(row.getValue(), McpSchemaAssertions.isValidInstance(schema, args),
                        toolName + " fields=" + row.getKey());
            }
            if (workspaceScoped) {
                assertFalse(McpSchemaAssertions.isValidInstance(schema,
                        skillPackageArgsWithoutWorkspace(List.of("files"))), toolName);
                Map<String, Object> wrongWorkspaceType = skillPackageArgs(WORKSPACE_ID, List.of("files"));
                wrongWorkspaceType.put("workspaceId", String.valueOf(WORKSPACE_ID));
                assertFalse(McpSchemaAssertions.isValidInstance(schema, wrongWorkspaceType), toolName);
            }
        }
    }

    @Test
    void skillPackageSchemaAndCallBoundaryStaySeparatelyEnforced() {
        Map<String, Object> schema = schemaFor("autowonder.inspect_skill_package");
        assertFalse(McpSchemaAssertions.isValidInstance(schema, skillPackageArgs(WORKSPACE_ID, List.of())),
                "oneOf requires exactly one input mode");
        assertFalse(McpSchemaAssertions.isValidInstance(schema,
                Map.of("workspaceId", WORKSPACE_ID, "files", Map.of())),
                "an empty directory map violates minProperties");
        // Schema-valid content is still rejected by the call boundary when it breaks business rules.
        Map<String, Object> invalidBase64 = skillPackageArgs(WORKSPACE_ID,
                List.of("fileName", "contentBase64"));
        invalidBase64.put("contentBase64", "not-base64!");
        assertTrue(McpSchemaAssertions.isValidInstance(schema, invalidBase64));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(),
                assertThrows(BizException.class, () -> call(principal,
                        "autowonder.inspect_skill_package", Map.of("contentBase64", "not-base64!")))
                        .getCode());
    }

    @Test
    void nullableUpdateContractsAcceptNullOnlyWhereTheServiceClears() {
        Map<String, Object> updateAgent = schemaFor("autowonder.update_agent");
        assertFalse(declaresNullType(property(updateAgent, "roleCode")));
        assertFalse(declaresNullType(property(updateAgent, "roleName")));
        assertTrue(declaresNullType(property(updateAgent, "soulMd")));
        assertTrue(declaresNullType(property(updateAgent, "agentMd")));
        assertFalse(declaresNullType(property(updateAgent, "name")));

        Map<String, Object> updateConfig = schemaFor("autowonder.update_agent_config");
        assertFalse(declaresNullType(property(updateConfig, "roleCode")));
        assertFalse(declaresNullType(property(updateConfig, "roleName")));
        assertTrue(declaresNullType(property(updateConfig, "soulMd")));
        assertTrue(declaresNullType(property(updateConfig, "agentMd")));
        assertTrue(declaresNullType(property(updateConfig, "sdlcId")));
        assertEquals(List.of("workspaceId", "agentId", "roleName", "roleCode"),
                updateConfig.get("required"));

        Map<String, Object> updateRepo = schemaFor("autowonder.update_repo");
        assertTrue(declaresNullType(property(updateRepo, "defaultBranch")));
        assertTrue(declaresNullType(property(updateRepo, "description")));
        assertFalse(declaresNullType(property(updateRepo, "name")));
        assertFalse(declaresNullType(property(updateRepo, "url")));

        // Field edits must carry both role fields; lifecycle actions stay role-free.
        assertTrue(McpSchemaAssertions.isValidInstance(updateAgent,
                Map.of("workspaceId", WORKSPACE_ID, "id", 5L,
                        "roleName", "Writer", "roleCode", "jarvis")));
        assertFalse(McpSchemaAssertions.isValidInstance(updateAgent,
                Map.of("workspaceId", WORKSPACE_ID, "id", 5L, "roleCode", "jarvis")));
        assertTrue(McpSchemaAssertions.isValidInstance(updateAgent,
                Map.of("workspaceId", WORKSPACE_ID, "id", 5L, "lifecycleAction", "offline")));
        assertTrue(McpSchemaAssertions.isValidInstance(updateAgent,
                withNullFields(Map.of("workspaceId", WORKSPACE_ID, "id", 5L,
                        "roleName", "Writer", "roleCode", "jarvis"), "soulMd", "agentMd")));
        assertFalse(McpSchemaAssertions.isValidInstance(updateAgent,
                withNullFields(Map.of("workspaceId", WORKSPACE_ID, "id", 5L),
                        "roleCode", "roleName", "soulMd", "agentMd")));
        assertTrue(McpSchemaAssertions.isValidInstance(updateConfig,
                withNullFields(Map.of("workspaceId", WORKSPACE_ID, "agentId", 5L,
                        "roleName", "Writer", "roleCode", "jarvis"), "soulMd", "agentMd", "sdlcId")));
        assertFalse(McpSchemaAssertions.isValidInstance(updateConfig,
                withNullFields(Map.of("workspaceId", WORKSPACE_ID, "agentId", 5L),
                        "roleCode", "roleName")));
        assertFalse(McpSchemaAssertions.isValidInstance(updateConfig,
                Map.of("workspaceId", WORKSPACE_ID, "agentId", 5L, "sdlcId", "8")));
        assertTrue(McpSchemaAssertions.isValidInstance(updateRepo,
                withNullFields(Map.of("workspaceId", WORKSPACE_ID, "id", 20L),
                        "defaultBranch", "description")));
        assertFalse(McpSchemaAssertions.isValidInstance(updateRepo,
                withNullFields(Map.of("workspaceId", WORKSPACE_ID, "id", 20L), "name")));
        assertFalse(McpSchemaAssertions.isValidInstance(updateRepo,
                withNullFields(Map.of("workspaceId", WORKSPACE_ID, "id", 20L), "url")));
    }

    @Test
    void explicitNullClearsOnlyTheFieldsTheReceiverTreatsAsClearable() {
        Map<String, Object> agentArgs = new java.util.LinkedHashMap<>();
        agentArgs.put("id", 5L);
        agentArgs.put("roleCode", null);
        BizException rejected = assertThrows(BizException.class,
                () -> call(principal, "autowonder.update_agent", agentArgs));
        assertEquals(ErrorCode.MCP_TOOL_ARGUMENT_INVALID.getCode(), rejected.getCode());
        verify(agentService, never()).updateAgent(
                any(com.aliyun.autowonder.agent.dto.UpdateAgentRequest.class), anyLong(), anyLong());

        when(agentService.editConfig(eq(5L), any(UpdateConfigRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(new AgentVersionVO());
        Map<String, Object> configArgs = new java.util.LinkedHashMap<>();
        configArgs.put("agentId", 5L);
        configArgs.put("roleName", "Writer");
        configArgs.put("roleCode", "writer");
        configArgs.put("sdlcId", null);
        call(principal, "autowonder.update_agent_config", configArgs);
        verify(agentService).editConfig(eq(5L), argThat(request -> request.getSdlcId() == null
                        && "Writer".equals(request.getRoleName())
                        && request.getProvidedFields() != null
                        && request.getProvidedFields().contains("sdlcId")
                        && !request.getProvidedFields().contains("soulMd")),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void explicitNullClearsMarkdownIdentityOnBothAgentUpdateTools() {
        AgentVO agent = new AgentVO();
        agent.setId(6L);
        when(agentService.updateAgent(any(com.aliyun.autowonder.agent.dto.UpdateAgentRequest.class),
                eq(WORKSPACE_ID), eq(USER_ID))).thenReturn(agent);
        Map<String, Object> agentArgs = new java.util.LinkedHashMap<>();
        agentArgs.put("id", 6L);
        agentArgs.put("roleName", "Writer");
        agentArgs.put("roleCode", "writer");
        agentArgs.put("soulMd", null);
        agentArgs.put("agentMd", null);
        call(principal, "autowonder.update_agent", agentArgs);
        verify(agentService).updateAgent(argThat(request -> request.getBusinessBackground() == null
                        && request.getResponsibilities() == null
                        && request.getProvidedFields() != null
                        && request.getProvidedFields().containsAll(
                                java.util.Set.of("businessBackground", "responsibilities"))),
                eq(WORKSPACE_ID), eq(USER_ID));

        when(agentService.editConfig(eq(6L), any(UpdateConfigRequest.class), eq(WORKSPACE_ID), eq(USER_ID)))
                .thenReturn(new AgentVersionVO());
        Map<String, Object> configArgs = new java.util.LinkedHashMap<>();
        configArgs.put("agentId", 6L);
        configArgs.put("roleName", "Writer");
        configArgs.put("roleCode", "writer");
        configArgs.put("soulMd", null);
        configArgs.put("agentMd", null);
        call(principal, "autowonder.update_agent_config", configArgs);
        verify(agentService).editConfig(eq(6L), argThat(request -> request.getBusinessBackground() == null
                        && request.getResponsibilities() == null
                        && request.getProvidedFields() != null
                        && request.getProvidedFields().containsAll(
                                java.util.Set.of("businessBackground", "responsibilities"))),
                eq(WORKSPACE_ID), eq(USER_ID));
    }

    @Test
    void deliveryProgressOutputDeclaresNullablePlanAndObjectArrayItems() {
        Map<String, Object> output = outputSchemaFor("autowonder.get_workitem_delivery_progress");
        assertEquals(List.of("object", "null"), property(output, "workflowPlan").get("type"));
        for (String field : List.of("executions", "steps", "agents")) {
            Map<String, Object> declaration = property(output, field);
            assertEquals("array", declaration.get("type"), field);
            assertEquals("object", ((Map<?, ?>) declaration.get("items")).get("type"), field);
        }

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withUserConfiguration(JacksonConfig.class)
                .run(context -> {
                    ObjectMapper appMapper = context.getBean(ObjectMapper.class);

                    com.aliyun.autowonder.workitem.dto.DeliveryProgressVO empty =
                            new com.aliyun.autowonder.workitem.dto.DeliveryProgressVO();
                    empty.setExecutions(List.of());
                    empty.setSteps(List.of());
                    empty.setAgents(List.of());
                    empty.setWorkflowPlan(null);
                    empty.setProcessGraph(new com.aliyun.autowonder.workitem.dto.ProcessGraphVO());
                    empty.setReopenReasonArgs(List.of());
                    McpSchemaAssertions.assertInstanceValid(output,
                            appMapper.convertValue(empty, Map.class), "delivery progress without a plan");

                    com.aliyun.autowonder.workitem.dto.DeliveryProgressVO planned =
                            new com.aliyun.autowonder.workitem.dto.DeliveryProgressVO();
                    planned.setExecutions(List.of(new com.aliyun.autowonder.workitem.dto.DispatchAttemptVO()));
                    planned.setSteps(List.of(new com.aliyun.autowonder.workitem.dto.DeliveryStepVO()));
                    planned.setAgents(List.of(new com.aliyun.autowonder.workitem.dto.AgentDeliveryProgressVO()));
                    com.aliyun.autowonder.workitem.dto.WorkflowPlanVO plan =
                            new com.aliyun.autowonder.workitem.dto.WorkflowPlanVO();
                    plan.setRevision(2);
                    plan.setAgentId(5L);
                    plan.setTargetStepId("10115");
                    plan.setReason("repair");
                    plan.setSourceGuidanceIds(List.of());
                    plan.setSteps(List.of());
                    planned.setWorkflowPlan(plan);
                    planned.setProcessGraph(new com.aliyun.autowonder.workitem.dto.ProcessGraphVO());
                    planned.setReopenReasonArgs(List.of());
                    McpSchemaAssertions.assertInstanceValid(output,
                            appMapper.convertValue(planned, Map.class), "delivery progress with a plan");
                });
    }

    @Test
    void reorderAndPackageArraysDeclareTheirElementTypes() {
        Map<String, Object> reorder = schemaFor("autowonder.reorder_sdlc_steps");
        assertEquals("integer", ((Map<?, ?>) property(reorder, "stepIds").get("items")).get("type"));
        for (String toolName : List.of("autowonder.inspect_skill_package", "autowonder.upload_skill_package",
                "autowonder.create_skill_from_package", "autowonder.update_skill_package")) {
            Map<String, Object> providers = property(schemaFor(toolName), "providers");
            assertEquals("array", providers.get("type"), toolName);
            assertEquals("string", ((Map<?, ?>) providers.get("items")).get("type"), toolName);
        }
    }

    @Test
    void everyGeneratedCatalogProfilePassesTheSchemaGate() {
        McpSchemaAssertions.assertCatalog("registry", service.listTools());
        McpSchemaAssertions.assertCatalog("read-only",
                service.listTools(scopedPrincipal(WorkspaceAccessLevel.READ_ONLY)));
        McpSchemaAssertions.assertCatalog("read-write",
                service.listTools(scopedPrincipal(WorkspaceAccessLevel.READ_WRITE)));
        McpSchemaAssertions.assertCatalog("admin",
                service.listTools(scopedPrincipal(WorkspaceAccessLevel.ADMIN)));
        McpSchemaAssertions.assertCatalog("dispatch", service.listTools(dispatchPrincipal(-321L)));

        when(workspaceService.listByUserWithAccess(USER_ID)).thenReturn(List.of(
                workspace(WORKSPACE_ID, "alpha", WorkspaceAccessLevel.READ_WRITE),
                workspace(200L, "beta", WorkspaceAccessLevel.ADMIN)));
        McpSchemaAssertions.assertCatalog("long-lived-multi-workspace",
                service.listTools(McpAccessTokenService.Principal.personal(USER_ID, 1L)));

        when(workspaceService.listByUserWithAccess(USER_ID)).thenReturn(List.of());
        McpSchemaAssertions.assertCatalog("long-lived-no-workspace",
                service.listTools(McpAccessTokenService.Principal.personal(USER_ID, 1L)));

        var plans = mock(com.aliyun.autowonder.conversation.PlatformActionPlanService.class);
        ReflectionTestUtils.setField(service, "platformPlans", plans);
        when(plans.isPlatformOwner(WORKSPACE_ID, USER_ID, 88L)).thenReturn(true);
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.ADMIN);
        var chief = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 88L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);
        var chiefTools = service.listTools(chief);
        assertTrue(chiefTools.stream().anyMatch(tool -> tool.getName()
                .equals(com.aliyun.autowonder.conversation.PlatformActionPlanService.PROPOSE_TOOL)));
        McpSchemaAssertions.assertCatalog("chief", chiefTools);

        var guard = mock(com.aliyun.autowonder.squad.workflow.SquadWorkflowSubmissionGuard.class);
        ReflectionTestUtils.setField(service, "squadWorkflowGuard", guard);
        when(guard.isWorkflowConversation(WORKSPACE_ID, 500L)).thenReturn(true);
        var workflow = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 500L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);
        var workflowTools = service.listTools(workflow);
        assertEquals(1, workflowTools.size());
        McpSchemaAssertions.assertCatalog("workflow", workflowTools);

        var duplicateService = mock(com.aliyun.autowonder.workitem.duplicate.WorkitemDuplicateService.class);
        ReflectionTestUtils.setField(service, "workitemDuplicateService", duplicateService);
        when(duplicateService.isIntentConversation(WORKSPACE_ID, 501L)).thenReturn(true);
        var intent = new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, 501L,
                WorkspaceAccessLevel.READ_ONLY, McpAccessTokenService.CredentialType.CONVERSATION);
        assertTrue(service.listTools(intent).isEmpty(),
                "the intent-detection catalog is deliberately empty and asserted separately");
    }

    @Test
    void consecutiveAndParallelCatalogGenerationStayIsolated() throws Exception {
        Map<String, JsonNode> registryBefore = schemaSnapshot(service.listTools());
        var scoped = scopedPrincipal(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.getCurrent(WORKSPACE_ID))
                .thenReturn(workspace(WORKSPACE_ID, "alpha", WorkspaceAccessLevel.READ_WRITE));

        Map<String, JsonNode> first = schemaSnapshot(service.listTools(scoped));
        when(workspaceService.getCurrent(WORKSPACE_ID))
                .thenReturn(workspace(WORKSPACE_ID, "beta", WorkspaceAccessLevel.READ_WRITE));
        Map<String, JsonNode> second = schemaSnapshot(service.listTools(scoped));
        when(workspaceService.getCurrent(WORKSPACE_ID))
                .thenReturn(workspace(WORKSPACE_ID, "alpha", WorkspaceAccessLevel.READ_WRITE));
        Map<String, JsonNode> third = schemaSnapshot(service.listTools(scoped));

        assertEquals(first, third, "the same workspace must regenerate an identical catalog");
        assertNotEquals(first, second, "a different workspace description must not leak between calls");
        assertTrue(first.toString().contains("=alpha"), "first catalog carries its own description");
        assertFalse(first.toString().contains("=beta"), "first catalog keeps no other workspace's description");
        assertFalse(second.toString().contains("=alpha"), "second catalog keeps no other workspace's description");
        assertEquals(registryBefore, schemaSnapshot(service.listTools()),
                "generating profile catalogs must not mutate the registry schemas");

        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var left = pool.submit(() -> schemaSnapshot(service.listTools(scoped)));
            var right = pool.submit(() -> schemaSnapshot(service.listTools(scoped)));
            assertEquals(left.get(), right.get());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(registryBefore, schemaSnapshot(service.listTools()));
    }

    @Test
    void wireSerializedCatalogKeepsEverySchemaContract() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withUserConfiguration(JacksonConfig.class)
                .run(context -> {
                    ObjectMapper appMapper = context.getBean(ObjectMapper.class);
                    List<McpToolVO> tools = service.listTools();
                    JsonNode wire = appMapper.valueToTree(Map.of("tools", tools));
                    List<McpToolVO> parsed = new ArrayList<>();
                    for (JsonNode node : wire.get("tools")) {
                        Map<String, Object> input = appMapper.convertValue(node.get("inputSchema"), Map.class);
                        McpToolVO tool = new McpToolVO(node.get("name").asText(),
                                node.path("description").asText(), input);
                        if (node.has("outputSchema")) {
                            tool.setOutputSchema(appMapper.convertValue(node.get("outputSchema"), Map.class));
                        }
                        parsed.add(tool);
                    }
                    assertEquals(tools.size(), parsed.size());
                    McpSchemaAssertions.assertCatalog("registry-wire", parsed);
                });
    }

    private static Map<List<String>, Boolean> skillPackageTruthTable(boolean includeMintUploadToken) {
        Map<List<String>, Boolean> rows = new java.util.LinkedHashMap<>();
        rows.put(List.of(), false);
        rows.put(List.of("fileName"), false);
        rows.put(List.of("contentBase64"), false);
        rows.put(List.of("fileName", "contentBase64"), true);
        rows.put(List.of("files"), true);
        rows.put(List.of("fileName", "files"), true);
        rows.put(List.of("contentBase64", "files"), false);
        rows.put(List.of("fileName", "contentBase64", "files"), false);
        if (includeMintUploadToken) {
            rows.put(List.of("mintUploadToken"), true);
            rows.put(List.of("fileName", "mintUploadToken"), true);
            rows.put(List.of("mintUploadToken", "contentBase64"), false);
            rows.put(List.of("mintUploadToken", "files"), false);
            rows.put(List.of("fileName", "contentBase64", "mintUploadToken"), false);
            rows.put(List.of("mintUploadToken", "contentBase64", "files"), false);
        }
        return rows;
    }

    private static Map<String, Object> skillPackageArgs(long workspaceId, List<String> fields) {
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("workspaceId", workspaceId);
        for (String field : fields) {
            args.put(field, skillPackageFieldValue(field));
        }
        return args;
    }

    private static Map<String, Object> skillPackageArgsWithoutWorkspace(List<String> fields) {
        Map<String, Object> args = new java.util.LinkedHashMap<>();
        for (String field : fields) {
            args.put(field, skillPackageFieldValue(field));
        }
        return args;
    }

    private static Object skillPackageFieldValue(String field) {
        if ("files".equals(field)) {
            return Map.of("SKILL.md", "ZGVtbw==");
        }
        if ("mintUploadToken".equals(field)) {
            return true;
        }
        return "ZGVtbw==";
    }

    private static Map<String, Object> withNullFields(Map<String, Object> base, String... keys) {
        Map<String, Object> args = new java.util.LinkedHashMap<>(base);
        for (String key : keys) {
            args.put(key, null);
        }
        return args;
    }

    private static boolean declaresNullType(Map<String, Object> property) {
        Object type = property.get("type");
        return type instanceof List<?> values && values.contains("null");
    }

    private static WorkspaceVO workspace(long id, String name, WorkspaceAccessLevel level) {
        WorkspaceVO workspace = new WorkspaceVO();
        workspace.setId(id);
        workspace.setName(name);
        workspace.setAccessLevel(level);
        return workspace;
    }

    private static Map<String, JsonNode> schemaSnapshot(List<McpToolVO> tools) {
        ObjectMapper mapper = new ObjectMapper();
        Map<String, JsonNode> snapshot = new java.util.LinkedHashMap<>();
        for (McpToolVO tool : tools) {
            Map<String, Object> entry = new java.util.LinkedHashMap<>();
            entry.put("input", tool.getInputSchema());
            entry.put("output", tool.getOutputSchema());
            snapshot.put(tool.getName(), mapper.valueToTree(entry));
        }
        return snapshot;
    }

    private static Set<com.networknt.schema.ValidationMessage> validateOutputSchema(
            ObjectMapper appMapper, Map<String, Object> schema, Object payload) {
        var compiled = com.networknt.schema.JsonSchemaFactory
                .getInstance(com.networknt.schema.SpecVersion.VersionFlag.V202012)
                .getSchema(appMapper.valueToTree(schema));
        return compiled.validate(appMapper.valueToTree(payload));
    }

    @Test
    void quickDecisionToolsCoverValidationAndReceiverBranches() {
        ReflectionTestUtils.setField(service, "quickDecisionService", null);
        var actor = McpAccessTokenService.Principal.personal(USER_ID, 99L);
        when(workspaceService.listByUserWithAccess(USER_ID))
                .thenReturn(List.of(workspace(WORKSPACE_ID, "Terraform", WorkspaceAccessLevel.READ_WRITE)));
        when(workspaceService.activeAccessLevel(WORKSPACE_ID, USER_ID)).thenReturn(WorkspaceAccessLevel.READ_WRITE);
        when(workspaceService.activeReadOnlyDomains(WORKSPACE_ID, USER_ID)).thenReturn(Set.of());
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.get_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 200L)));
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.apply_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 200L, "decisionId", 18L, "revision", 2, "action", "clarify")));

        var quickDecision = mock(com.aliyun.autowonder.workitem.decision.QuickDecisionService.class);
        ReflectionTestUtils.setField(service, "quickDecisionService", quickDecision);
        var card = new com.aliyun.autowonder.workitem.decision.QuickDecisionService.Card(
                30L, 1, "READY", "PROGRESS", "q",
                List.of(new com.aliyun.autowonder.workitem.decision.DecisionSuggestions.Option(
                        "Approve", "do", "fast", null, null, null, "HUMAN")),
                true, null, null, null, "AUTO_AGENT", true, 0, null);
        when(quickDecision.card(WORKSPACE_ID, 202L, USER_ID, Boolean.FALSE, false)).thenReturn(card);
        when(quickDecision.card(WORKSPACE_ID, 203L, USER_ID, null, false)).thenReturn(card);
        var decisionResult = service.callWorkitemReaderTool(actor, "autowonder.get_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 202L, "mode", "DECISION"));
        assertEquals(true, ((Map<?, ?>) decisionResult).get("autoExecutable"));
        assertNull(((Map<?, ?>) decisionResult).get("receiver"));
        service.callWorkitemReaderTool(actor, "autowonder.get_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 203L, "mode", "AUTO"));

        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.apply_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 202L, "decisionId", 30L, "revision", 1, "action", "bogus")));
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.apply_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 202L, "decisionId", 30L, "revision", 1, "action", "standard")));
        assertThrows(BizException.class, () -> service.callWorkitemReaderTool(actor, "autowonder.apply_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 202L, "decisionId", 30L, "revision", 1, "action", "approve", "answer", "not-map")));
        service.callWorkitemReaderTool(actor, "autowonder.apply_workitem_quick_decision",
                Map.of("workspaceId", WORKSPACE_ID, "workitemId", 202L, "decisionId", 30L, "revision", 1, "action", "approve",
                        "answer", Map.of("note", "ok")));
        verify(quickDecision).act(eq(WORKSPACE_ID), eq(202L), eq(USER_ID),
                argThat(cmd -> cmd.answer() != null && "ok".equals(cmd.answer().getString("note"))));
    }
}
