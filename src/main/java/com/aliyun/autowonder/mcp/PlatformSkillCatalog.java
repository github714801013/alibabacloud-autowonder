package com.aliyun.autowonder.mcp;

import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.mcp.dto.PlatformSkillVO;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class PlatformSkillCatalog {
    public static final String ONBOARDING_SKILL_ID = "initialize-autowonder-workspace";
    public static final String OPTIMIZER_SKILL_ID = "optimize-squad-workflow";
    public static final String USER_DIRECTORY_SKILL_ID = "autowonder-user-directory";
    public static final String CONFIGURATION_GUIDE_SKILL_ID = "autowonder-configuration-guide";
    public static final String WORKBENCH_CREATE_SKILL_ID = "autowonder-workbench-create-workitem";
    public static final String EXECUTION_APPROVAL_SKILL_ID = "autowonder-execution-approval-manager";
    /**
     * 平台官方 Skill 的标准业务类型。installSpec 内的 kind=codex-skill 属于执行器协议字段，
     * 与落库的业务类型不是同一字段，不能混用。
     */
    public static final String PLATFORM_SKILL_TYPE = "SKILL";
    /** 历史遗留的落库类型，仅用于识别并复用客户已有记录；新安装一律写入 PLATFORM_SKILL_TYPE。 */
    public static final String LEGACY_PLATFORM_SKILL_TYPE = "CODEX_SKILL";
    private final List<PlatformSkillVO> skills = List.of(
            skill("autowonder-workitem-operator", PLATFORM_SKILL_TYPE, "AutoWonder Workitem Operator",
                    "Create, inspect, update, assign, comment, watch, pause, resume and transition AutoWonder workitems "
                            + "through MCP tools, including timeline, participant and delivery-progress reads.",
                    List.of("autowonder.create_workitem", "autowonder.list_workitems",
                            "autowonder.get_workitem", "autowonder.add_workitem_comment",
                            "autowonder.list_workitem_comments", "autowonder.update_workitem",
                            "autowonder.update_workitem_tags",
                            "autowonder.delete_workitem", "autowonder.configure_workitem_delivery", "autowonder.assign_workitem",
                            "autowonder.transition_workitem", "autowonder.pause_workitem",
                            "autowonder.resume_workitem", "autowonder.workitem_cli_upload_token",
                            "autowonder.workitem_cli_download_token",
                            "autowonder.start_workitem_clarification", "autowonder.watch_workitem",
                            "autowonder.list_workitem_watchers", "autowonder.get_workitem_timeline",
                            "autowonder.get_workitem_clarifications",
                            "autowonder.get_workitem_participants",
                            "autowonder.get_workitem_delivery_progress")),
            skill(EXECUTION_APPROVAL_SKILL_ID, PLATFORM_SKILL_TYPE, "AutoWonder 执行审批规则配置",
                    "配置当前空间工单执行前的审批规则：自然语言模块、审核成员、任意一人/至少N票/全部通过和兜底组。"
                            + "先读取与预检，再生成冻结发布计划由会话本人确认；不属于 SDLC 步骤 gatePolicy。",
                    List.of("autowonder.get_execution_approval_policy", "autowonder.list_workspace_members",
                            "autowonder.validate_execution_approval_policy", "autowonder.publish_execution_approval_policy")),
            skill("autowonder-sdlc-manager", PLATFORM_SKILL_TYPE, "AutoWonder SDLC Manager",
                    "Manage AutoWonder SDLC flows, steps, enablement and workitem status templates. "
                            + "数字人工作SOP (Digital Worker SOP) is the console product name for these SDLC flows.",
                    List.of("autowonder.create_sdlc", "autowonder.list_sdlcs", "autowonder.get_sdlc",
                            "autowonder.update_sdlc", "autowonder.delete_sdlc", "autowonder.add_sdlc_step",
                            "autowonder.update_sdlc_step", "autowonder.delete_sdlc_step",
                            "autowonder.reorder_sdlc_steps", "autowonder.enable_sdlc",
                            "autowonder.disable_sdlc", "autowonder.list_status_templates",
                            "autowonder.get_status_template")),
            skill("autowonder-agent-manager", PLATFORM_SKILL_TYPE, "AutoWonder Digital Worker Manager",
                    "Create, update, list and inspect AutoWonder digital workers from MCP clients, including memory and "
                            + "environment-variable bindings on the editing draft.",
                    List.of("autowonder.create_agent", "autowonder.update_agent",
                            "autowonder.list_agents", "autowonder.get_agent",
                            "autowonder.list_runtimes", "autowonder.create_managed_executor",
                            "autowonder.get_runtime", "autowonder.create_runtime_install_command",
                            "autowonder.build_runtime_install_command", "autowonder.build_runtime_reinstallation_command",
                            "autowonder.get_runtime_client_maintenance", "autowonder.upgrade_runtime", "autowonder.upgrade_runtime_from_package",
                            "autowonder.restart_executor", "autowonder.apply_executor_launch_config",
                            "autowonder.bind_agent_memories", "autowonder.unbind_agent_memories",
                            "autowonder.bind_agent_environment_variables",
                            "autowonder.unbind_agent_environment_variables")),
            skill("autowonder-project-navigator", PLATFORM_SKILL_TYPE, "AutoWonder Project Navigator",
                    "Discover and manage AutoWonder workspaces through MCP: list accessible projects, read "
                            + "workspace detail, create, update, soft-delete, browse the recycle bin and restore.",
                    List.of("autowonder.list_projects", "autowonder.get_workspace",
                            "autowonder.create_workspace", "autowonder.update_workspace",
                            "autowonder.delete_workspace", "autowonder.list_workspace_recycle_bin",
                            "autowonder.restore_workspace")),
            skill(USER_DIRECTORY_SKILL_ID, PLATFORM_SKILL_TYPE, "AutoWonder 用户与成员信息",
                    "Query the token owner's personal profile and workspace membership, and list the human "
                            + "members of a workspace through MCP tools.",
                    List.of("autowonder.get_current_user", "autowonder.get_workspace_membership",
                            "autowonder.list_workspace_members")),
            skill("autowonder-skill-manager", PLATFORM_SKILL_TYPE, "AutoWonder Skill Manager",
                    "Manage skills, MCP server records and plugin records, upload Skill packages, browse and download "
                            + "package files, test MCP connections, install reusable AutoWonder platform skills, and "
                            + "organize skills with project-level categories.",
                    List.of("autowonder.list_platform_skills", "autowonder.install_platform_skill",
                            "autowonder.create_skill", "autowonder.list_skills", "autowonder.get_skill",
                            "autowonder.update_skill", "autowonder.delete_skill",
                            "autowonder.inspect_skill_package", "autowonder.upload_skill_package",
                            "autowonder.create_skill_from_package", "autowonder.update_skill_package",
                            "autowonder.list_skill_package_files", "autowonder.get_skill_package_file",
                            "autowonder.download_skill_package", "autowonder.test_skill_connection",
                            "autowonder.list_categories", "autowonder.get_category",
                            "autowonder.create_category", "autowonder.update_category",
                            "autowonder.delete_category", "autowonder.set_skill_category",
                            "autowonder.batch_set_skill_category")),
            skill("autowonder-scheduled-task-operator", PLATFORM_SKILL_TYPE, "AutoWonder Scheduled Task Operator",
                    "Create, inspect, update, delete and transition 7x24 scheduled tasks and their runs through MCP tools.",
                    List.of("autowonder.create_scheduled_task", "autowonder.list_scheduled_tasks",
                            "autowonder.get_scheduled_task", "autowonder.update_scheduled_task",
                            "autowonder.transition_scheduled_task", "autowonder.delete_scheduled_task",
                            "autowonder.get_scheduled_task_run", "autowonder.list_scheduled_task_runs",
                            "autowonder.add_scheduled_task_run_comment")),
            skill(WORKBENCH_CREATE_SKILL_ID, PLATFORM_SKILL_TYPE, "AutoWonder 工作台智能新建工单",
                    "在个人工作台通过 Chief 对话完成工单创建：收集目标、检索并查重、按需核对代码、生成草稿，"
                            + "经一次冻结参数确认后按既有 create_workitem 能力创建并可选指派与启动。",
                    List.of("autowonder.create_workitem", "autowonder.list_workitems",
                            "autowonder.get_workitem", "autowonder.list_workitem_comments",
                            "autowonder.add_workitem_comment", "autowonder.configure_workitem_delivery", "autowonder.assign_workitem",
                            "autowonder.list_squads", "autowonder.get_squad",
                            "autowonder.list_agents", "autowonder.get_agent",
                            "autowonder.list_repos", "autowonder.get_repo")),
            skill(CONFIGURATION_GUIDE_SKILL_ID, PLATFORM_SKILL_TYPE, "AutoWonder 配置指南",
                    "创建或调整数字人小队、划分角色职责、配置或审查 SDLC 工作流时使用，覆盖仓库、能力绑定、产物、质量门禁与交接。",
                    List.of("autowonder.list_squads", "autowonder.get_squad", "autowonder.list_agents",
                            "autowonder.get_agent", "autowonder.get_agent_version_status", "autowonder.get_agent_version",
                            "autowonder.list_sdlcs", "autowonder.get_sdlc", "autowonder.list_status_templates",
                            "autowonder.list_repos", "autowonder.get_repo", "autowonder.list_skills",
                            "autowonder.get_skill", "autowonder.list_executors", "autowonder.list_workspace_members")),
            skill(OPTIMIZER_SKILL_ID, PLATFORM_SKILL_TYPE, "AutoWonder 小队效率与成本优化",
                    "Use when optimizing squad workflow efficiency, credits cost, repeated failures, conflicting configuration or stale memory. 小队效率、成本与异常优化。",
                    List.of("autowonder.list_squads", "autowonder.get_squad", "autowonder.list_workitems",
                            "autowonder.get_workitem", "autowonder.get_delivery_recovery",
                            "autowonder.get_dispatch_activities", "autowonder.get_dispatch_runtime_trace",
                            "autowonder.get_dispatch_turn", "autowonder.get_dispatch_observation",
                            "autowonder.get_dispatch_diagnostics", "autowonder.read_dispatch_diagnostic",
                            "autowonder.get_agent", "autowonder.get_agent_version_status", "autowonder.get_agent_version",
                            "autowonder.get_sdlc", "autowonder.get_skill", "autowonder.inspect_skill_package",
                            "autowonder.search_memories", "autowonder.get_memory",
                            "autowonder.get_workitem_delivery_progress", "autowonder.get_workitem_timeline",
                            "autowonder.get_workitem_participants",
                            "autowonder.get_executor_model_upgrade_policy")),
            skill(ONBOARDING_SKILL_ID, PLATFORM_SKILL_TYPE, "AutoWonder 工作空间初始化",
                    "在 AutoWonder Chief 中完成当前工作空间的初始化配置：初始化交付模板，引导配置项目变量、部署 Skill、"
                            + "仓库权限及执行器，直到具备创建工单交付的条件。",
                    List.of("autowonder.list_harness_templates", "autowonder.get_harness_template",
                            "autowonder.prepare_workspace_onboarding", "autowonder.get_workspace_onboarding",
                            "autowonder.preview_workspace_initialization", "autowonder.initialize_workspace",
                            "autowonder.get_workspace_initialization", "autowonder.resume_workspace_initialization",
                            "autowonder.preview_harness_initialization", "autowonder.initialize_harness",
                            "autowonder.get_harness_initialization", "autowonder.resume_harness_initialization",
                            "autowonder.preview_workspace_configuration",
                            "autowonder.apply_workspace_configuration",
                            "autowonder.get_workspace_configuration", "autowonder.resume_workspace_configuration",
                            "autowonder.check_workspace_readiness"))
    );

    /** 官方多文件 Skill 的包资源由服务端资源目录提供，安装时走现有包上传能力。 */
    private static final Set<String> BUNDLED_PACKAGE_SKILLS = Set.of(ONBOARDING_SKILL_ID);

    public static boolean hasBundledPackage(String id) {
        return BUNDLED_PACKAGE_SKILLS.contains(id);
    }

    /** Same source documents are embedded into Chief's generated skill; no local links are left unresolved. */
    private static String optimizerInstructions() {
        StringBuilder instructions = new StringBuilder("本 Skill 的完整正文及引用文档如下。\n");
        for (String path : List.of("SKILL.md", "references/collect.md", "references/analyze.md",
                "references/report-and-apply.md")) {
            try (var input = new org.springframework.core.io.ClassPathResource(
                    "skills/optimize-squad-workflow/" + path).getInputStream()) {
                instructions.append("\n## 内嵌文档：").append(path).append("\n\n")
                        .append(new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            } catch (java.io.IOException failure) {
                throw new IllegalStateException("Chief optimizer instructions unavailable: " + path, failure);
            }
        }
        return instructions.toString();
    }

    private static String configurationGuideInstructions() {
        StringBuilder instructions = new StringBuilder(
                "相对链接对应下方同名内嵌文档，无需读取本地文件。在 Chief 会话中仅操作当前空间，"
                        + "配置变更通过 autowonder.propose_platform_actions 提交行动计划，由用户在平台确认后执行。\n");
        for (String path : List.of("SKILL.md", "references/01-platform-and-concepts.md", "references/02-first-squad.md",
                "references/03-agent-soul-and-capabilities.md", "references/04-sdlc-contracts.md",
                "references/05-worked-example.md", "references/06-preflight-and-badcases.md",
                "references/07-sdlc-examples.md")) {
            try (var input = new org.springframework.core.io.ClassPathResource(
                    "skills/" + CONFIGURATION_GUIDE_SKILL_ID + "/" + path).getInputStream()) {
                instructions.append("\n## 内嵌文档：").append(path).append("\n\n")
                        .append(new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            } catch (java.io.IOException failure) {
                throw new IllegalStateException("Chief configuration guide instructions unavailable: " + path, failure);
            }
        }
        return instructions.toString();
    }

    public List<PlatformSkillVO> list() {
        return skills;
    }

    public PlatformSkillVO get(String id) {
        return skills.stream()
                .filter(skill -> skill.getId().equals(id))
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.SKILL_NOT_FOUND));
    }

    /** Chief 的官方能力直接生成 Skill；必须携带正文，不能只下发目录简介。 */
    private static String onboardingInstructions() {
        StringBuilder instructions = new StringBuilder(
                "本 Skill 的规则及引用文档全文如下。相对文档链接对应下方同名章节，无需从本地另行读取。\n");
        for (String path : List.of("SKILL.md", "var.md", "references/repository-intake.md",
                "references/platform-contract.md")) {
            try (var input = new org.springframework.core.io.ClassPathResource("harness/skill/" + path)
                    .getInputStream()) {
                instructions.append("\n## 内嵌文档：").append(path).append("\n\n")
                        .append(new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            } catch (java.io.IOException failure) {
                throw new IllegalStateException("Chief onboarding instructions unavailable: " + path, failure);
            }
        }
        return instructions.toString();
    }

    /** 工作台智能新建正文：只做有边界的检索与确认，写操作全部复用现有 MCP 工具。 */
    private static String workbenchCreateInstructions() {
        try (var input = new org.springframework.core.io.ClassPathResource(
                "skills/autowonder-workbench-create-workitem/SKILL.md").getInputStream()) {
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Chief workbench create instructions unavailable", failure);
        }
    }

    /** 执行审批规则配置的完整操作边界随官方能力包下发，不要求安装空间副本。 */
    private static String executionApprovalInstructions() {
        try (var input = new org.springframework.core.io.ClassPathResource(
                "skills/autowonder-execution-approval-manager/SKILL.md").getInputStream()) {
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Chief execution approval instructions unavailable", failure);
        }
    }

    private static PlatformSkillVO skill(String id, String type, String name, String description, List<String> tools) {
        String spec = JSON.toJSONString(Map.of(
                "kind", "codex-skill",
                "id", id,
                "mcpServer", "autowonder",
                "tools", tools,
                "instructions", WORKBENCH_CREATE_SKILL_ID.equals(id) ? workbenchCreateInstructions()
                        : EXECUTION_APPROVAL_SKILL_ID.equals(id) ? executionApprovalInstructions()
                        : ONBOARDING_SKILL_ID.equals(id) ? onboardingInstructions()
                        : CONFIGURATION_GUIDE_SKILL_ID.equals(id) ? configurationGuideInstructions()
                        : OPTIMIZER_SKILL_ID.equals(id) ? optimizerInstructions() : description));
        return new PlatformSkillVO(id, type, name, description, spec);
    }
}
