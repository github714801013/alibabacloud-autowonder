package com.aliyun.autowonder.mcp;

import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.access.WorkspaceAccessLevel;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PlatformSkillCatalogTest {
    @Test
    void executionApprovalSkillIncludesTheCompleteConfirmedPublicationWorkflow() throws Exception {
        var skill = new PlatformSkillCatalog().get(PlatformSkillCatalog.EXECUTION_APPROVAL_SKILL_ID);
        var config = (Map<?, ?>) JSON.parse(skill.getInstallSpec());
        assertEquals(PlatformSkillCatalog.PLATFORM_SKILL_TYPE, skill.getType());
        assertEquals(List.of("autowonder.get_execution_approval_policy", "autowonder.list_workspace_members",
                "autowonder.validate_execution_approval_policy", "autowonder.publish_execution_approval_policy"),
                config.get("tools"));
        String instructions;
        try (var input = getClass().getResourceAsStream(
                "/skills/autowonder-execution-approval-manager/SKILL.md")) {
            assertNotNull(input);
            instructions = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        assertEquals(instructions, config.get("instructions"), "Official capability must include its full workflow");
        assertTrue(instructions.contains("autowonder.propose_platform_actions"));
        assertTrue(instructions.contains("禁止在 Chief 对话中直接调用发布工具"));
        assertTrue(instructions.contains("会话本人在平台界面确认"));
        assertTrue(instructions.contains("不是 SDLC 步骤完成时的 `gatePolicy.humanApprovalRequired`"));
        assertTrue(instructions.contains("尚未执行的旧批准和未结束的审批轮次失效"));
        assertFalse(((List<?>) config.get("tools")).contains("autowonder.update_sdlc_step"));
    }

    @Test void catalogReferencesHaveRegisteredDispatchAndPermissionContracts() {
        var service = new McpToolServiceTest(); service.setUp();
        var tools = service.service.listTools();
        var byName = new HashMap<String, com.aliyun.autowonder.mcp.dto.McpToolVO>();
        for (var tool : tools) assertNull(byName.put(tool.getName(), tool), tool.getName());
        var access = (Map<?,?>) ReflectionTestUtils.getField(McpToolService.class, "TOOL_ACCESS");
        var domains = (Map<?,?>) ReflectionTestUtils.getField(McpToolService.class, "TOOL_DOMAINS");
        for (var skill : new PlatformSkillCatalog().list()) {
            var config = (Map<?,?>) JSON.parse(skill.getInstallSpec());
            for (var name : (List<?>) config.get("tools")) {
                assertTrue(byName.containsKey(name), name.toString());
                assertTrue(access.containsKey(name), name.toString());
                assertNotNull(byName.get(name).getInputSchema());
                assertNotNull(byName.get(name).getOutputSchema());
            }
        }
        var agent = (Map<?,?>) JSON.parse(new PlatformSkillCatalog().get("autowonder-agent-manager").getInstallSpec());
        assertTrue(((List<?>)agent.get("tools")).containsAll(List.of("autowonder.list_runtimes", "autowonder.create_managed_executor",
                "autowonder.get_runtime", "autowonder.create_runtime_install_command", "autowonder.build_runtime_install_command",
                "autowonder.build_runtime_reinstallation_command", "autowonder.get_runtime_client_maintenance", "autowonder.upgrade_runtime",
                "autowonder.restart_executor", "autowonder.apply_executor_launch_config")));
        for (var name : List.of("autowonder.list_runtimes", "autowonder.create_managed_executor")) {
            var entry = access.get(name);
            assertEquals(WorkspaceAccessLevel.ADMIN, ReflectionTestUtils.invokeMethod(entry, "level"));
            assertEquals(true, ReflectionTestUtils.invokeMethod(entry, "workspaceScoped"));
            assertEquals(com.aliyun.autowonder.access.WorkspaceDomain.EXECUTOR, domains.get(name));
            assertTrue(((List<?>)byName.get(name).getInputSchema().get("required")).contains("workspaceId"));
        }
        var managed = byName.get("autowonder.create_managed_executor").getInputSchema();
        assertTrue(((List<?>)managed.get("required")).containsAll(List.of("runtimeInstanceId", "agentId", "provider", "config", "requestId")));
        assertEquals(List.of("qoder", "qodercn", "qca", "claude", "codex"), ((Map<?,?>)((Map<?,?>)managed.get("properties")).get("provider")).get("enum"));
        assertEquals(List.of("executorId"), byName.get("autowonder.create_managed_executor").getOutputSchema().get("required"));
    }
}
