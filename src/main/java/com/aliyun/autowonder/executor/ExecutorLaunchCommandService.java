package com.aliyun.autowonder.executor;

import com.aliyun.autowonder.common.RuntimeNpmPackage;

import com.aliyun.autowonder.branding.PlatformBrandingService;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.executor.dto.ExecutorLaunchCommandVO;
import com.aliyun.autowonder.executor.dto.ExecutorLaunchConfigVO;
import com.aliyun.autowonder.executor.dto.ExecutorVO;
import com.aliyun.autowonder.executor.dto.UpdateExecutorLaunchCommandRequest;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The one launch-command generator. The executor page's 启动命令 dialog and the MCP
 * build_executor_launch_command tool both call {@link #buildForExecutor}, so an operator gets byte-identical
 * commands whichever entry they use, including shell quoting and the PowerShell UTF-16LE encoded-command wrapper.
 * The canonical entry uses persisted config; the read-only preview validates an unsaved draft through the same
 * rules and formatter. Neither command-generation path writes the config back.
 */
@Service
public class ExecutorLaunchCommandService {

    public static final String OS_POSIX = "posix";
    public static final String OS_WINDOWS = "windows";
    public static final String SHELL_BASH = "bash";
    public static final String SHELL_POWERSHELL = "powershell";
    /** Stand-in for the connection token in previews handed to MCP callers; obviously not a secret. */
    public static final String REDACTED_TOKEN_PLACEHOLDER = "<executor-token>";

    private static final String WS_PATH = "/ws/executor";
    private static final Pattern SAFE_SHELL_ARG = Pattern.compile("^[A-Za-z0-9_@%+=:,./-]+$");
    private static final String POWERSHELL_UTF8_PREAMBLE =
            "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; "
                    + "$OutputEncoding = [System.Text.Encoding]::UTF8; ";

    private final PlatformBrandingService brandingService;
    private final ExecutorService executorService;
    private final ExecutorLaunchConfigService launchConfigService;

    public ExecutorLaunchCommandService(PlatformBrandingService brandingService, ExecutorService executorService,
            ExecutorLaunchConfigService launchConfigService) {
        this.brandingService = brandingService;
        this.executorService = executorService;
        this.launchConfigService = launchConfigService;
    }

    /**
     * Generates the command for one executor from what the database holds. An executor that does not exist in this
     * workspace, whose config was never saved, or whose saved model has rotated out is refused with the reason, so a
     * misleading command is never handed to an operator to copy.
     */
    public ExecutorLaunchCommandVO buildForExecutor(long executorId, long tenantId, String os, boolean debug,
            String shell) {
        ExecutorService executors = requireDependency(executorService);
        ExecutorLaunchConfigService configs = requireDependency(launchConfigService);
        ExecutorVO executor = executors.getDetail(executorId, tenantId);
        String token = executors.getToken(executorId, tenantId);
        ExecutorLaunchConfigService.LaunchConfig config = configs.requireCompleteConfig(executorId, tenantId);
        applyCeiling(config, executor.getMaxConcurrentDispatchesCeiling());
        return buildAt(token, executorId, executor.getClientKind(), config, os, debug, shell);
    }

    /** The command carries the effective value: a saved value above the executor's ceiling is capped. */
    private static void applyCeiling(ExecutorLaunchConfigService.LaunchConfig config, Integer ceiling) {
        int saved = ExecutorLaunchConfigService.resolveMaxConcurrentDispatches(config.maxConcurrentDispatches);
        config.maxConcurrentDispatches = ceiling == null ? saved : Math.min(saved, ceiling);
    }

    public ExecutorLaunchConfigVO saveCommand(long executorId, long tenantId, long userId,
            UpdateExecutorLaunchCommandRequest request) {
        if (request == null || request.getVersion() == null) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.config.version_required", null, "缺少启动配置版本号");
        }
        String baseline = buildForExecutor(executorId, tenantId, OS_POSIX, false, null).getCommand();
        return launchConfigService.updateConfig(executorId, tenantId,
                ExecutorLaunchCommandParser.parse(request.getCommand(), baseline, request.getVersion()), userId);
    }

    public ExecutorLaunchCommandVO previewForExecutor(long executorId, long tenantId,
            com.aliyun.autowonder.executor.dto.ExecutorLaunchCommandPreviewRequest request) {
        ExecutorVO executor = executorService.getDetail(executorId, tenantId);
        ExecutorLaunchConfigService.LaunchConfig config = launchConfigService.previewConfig(executorId, tenantId,
                request.getConfig());
        applyCeiling(config, executor.getMaxConcurrentDispatchesCeiling());
        String token = executorService.getToken(executorId, tenantId);
        return buildAt(token, executorId, executor.getClientKind(), config, request.getOs(),
                Boolean.TRUE.equals(request.getDebug()), request.getShell());
    }

    /**
     * The same preview rendered with a placeholder token. MCP callers must never receive a credential, and the
     * token is embedded in the command itself (including inside the encoded PowerShell form), so redacting the
     * generated string is not reliable: the command is built from the placeholder instead.
     */
    public ExecutorLaunchCommandVO previewForExecutorRedacted(long executorId, long tenantId,
            com.aliyun.autowonder.executor.dto.ExecutorLaunchCommandPreviewRequest request) {
        ExecutorVO executor = executorService.getDetail(executorId, tenantId);
        ExecutorLaunchConfigService.LaunchConfig config = launchConfigService.previewConfig(executorId, tenantId,
                request.getConfig());
        applyCeiling(config, executor.getMaxConcurrentDispatchesCeiling());
        return buildAt(REDACTED_TOKEN_PLACEHOLDER, executorId, executor.getClientKind(), config, request.getOs(),
                Boolean.TRUE.equals(request.getDebug()), request.getShell());
    }

    /** 平台自己生成的一个启动参数；{@code value} 为 null 表示裸旗标（例如 --token-aware-enable）。 */
    private record LaunchArg(String flag, String value) {
        static LaunchArg of(String flag, String value) {
            return new LaunchArg(flag, value);
        }

        static LaunchArg bare(String flag) {
            return new LaunchArg(flag, null);
        }
    }

    private static <T> T requireDependency(T dependency) {
        if (dependency == null) {
            throw BizException.keyed(ErrorCode.SYSTEM_ERROR, "executor.capabilities_unavailable", null, "执行器能力不可用");
        }
        return dependency;
    }

    public ExecutorLaunchCommandVO build(String token, long executorId, String clientKind, String memoryMode,
            String model, String reasoningEffort, String contextWindow, String os, boolean debug, String shell) {
        return buildAt(token, executorId, clientKind, memoryMode, model, reasoningEffort, contextWindow,
                os, debug, shell, ExecutorLaunchConfigService.DEFAULT_MAX_CONCURRENT_DISPATCHES);
    }

    ExecutorLaunchCommandVO buildAt(String token, long executorId, String clientKind, String memoryMode,
            String model, String reasoningEffort, String contextWindow, String os, boolean debug, String shell) {
        return buildAt(token, executorId, clientKind, memoryMode, model, reasoningEffort, contextWindow,
                os, debug, shell, ExecutorLaunchConfigService.DEFAULT_MAX_CONCURRENT_DISPATCHES);
    }

    ExecutorLaunchCommandVO buildAt(String token, long executorId, String clientKind, String memoryMode,
            String model, String reasoningEffort, String contextWindow, String os, boolean debug, String shell,
            int maxConcurrentDispatches) {
        var config = new ExecutorLaunchConfigService.LaunchConfig();
        config.memoryMode = memoryMode;
        config.model = model;
        config.reasoningEffort = reasoningEffort;
        config.contextWindow = contextWindow;
        config.maxConcurrentDispatches = maxConcurrentDispatches;
        return buildAt(token, executorId, clientKind, config, os, debug, shell);
    }

    ExecutorLaunchCommandVO buildAt(String token, long executorId, String clientKind,
            ExecutorLaunchConfigService.LaunchConfig config, String os, boolean debug, String shell) {
        String memoryMode = config.memoryMode;
        String model = config.model;
        String reasoningEffort = config.reasoningEffort;
        String contextWindow = config.contextWindow;
        int maxConcurrentDispatches = ExecutorLaunchConfigService.resolveMaxConcurrentDispatches(config.maxConcurrentDispatches);
        // 缺类型的执行器（历史数据）若放行会被 resolveProvider 静默解释成 claude，宁可明确拒绝。
        if (clientKind == null || clientKind.isBlank()) {
            throw new BizException(ErrorCode.EXECUTOR_CLIENT_KIND_MISSING);
        }
        ExecutorLaunchConfigService.resolveMaxConcurrentDispatches(maxConcurrentDispatches);
        if (token == null || token.isBlank()) {
            throw BizException.keyed(ErrorCode.MCP_TOOL_ARGUMENT_INVALID, "executor.token_required", null, "token 不能为空");
        }
        String resolvedOs = resolveOs(os);
        String resolvedShell = debug ? resolveShell(shell, resolvedOs) : null;
        // buildWsUrl keeps only scheme/host/port, so the effective platform base URL yields
        // the page's ws URL, following a domain saved in the brand settings immediately.
        // 执行器配置了平台服务地址时优先使用，未配置（null/空白）回退全局品牌地址。
        String publicBaseUrl = config.serverBaseUrl == null || config.serverBaseUrl.isBlank()
                ? brandingService.effectivePublicBaseUrl()
                : config.serverBaseUrl;
        if (publicBaseUrl == null || publicBaseUrl.isBlank()) {
            throw BizException.keyed(ErrorCode.SYSTEM_ERROR, "executor.mcp_address_missing", null, "平台 MCP 地址未配置，无法生成执行器启动命令");
        }
        // 只有明确保存的新固定版本生效；历史残留值继续跟随平台推荐版本。
        String runtimeVersion = Boolean.TRUE.equals(config.runtimeVersionPinned) && config.runtimeVersion != null
                ? config.runtimeVersion : brandingService.recommendedRuntimeVersion();
        String wsUrl = buildWsUrl(publicBaseUrl);
        String provider = ExecutorLaunchOptionsService.resolveProvider(clientKind);
        boolean qoderFamily = ExecutorLaunchOptionsService.isQoderFamily(provider);

        List<LaunchArg> launchArgs = new ArrayList<>(List.of(
                LaunchArg.of("--ws-url", wsUrl),
                LaunchArg.of("--token", token),
                LaunchArg.of("--executor-id", String.valueOf(executorId)),
                LaunchArg.of("--provider", provider),
                LaunchArg.of("--memory-mode", memoryMode),
                LaunchArg.of("--max-tasks", String.valueOf(maxConcurrentDispatches))));
        if (qoderFamily && model != null) {
            launchArgs.add(LaunchArg.of("--model", model));
            launchArgs.add(LaunchArg.of("--reasoning-effort", reasoningEffort));
            launchArgs.add(LaunchArg.of("--context-window", contextWindow));
        }
        if (qoderFamily) {
            launchArgs.add(LaunchArg.bare("--token-aware-enable"));
        }
        // 工作空间根目录与守护进程名同样是平台参数，一起参与扩展参数的同名覆盖。
        if (config.workspaceRoot != null) {
            launchArgs.add(LaunchArg.of("--workspace-root", config.workspaceRoot));
        }
        if (config.daemonName != null) {
            launchArgs.add(LaunchArg.of("--name", config.daemonName));
        }

        List<String> extraArgv = config.extraArgs == null ? List.of() : ExecutorLaunchExtraArgs.tokenize(config.extraArgs);
        // 被扩展参数同名的平台参数连同取值一起丢掉，命令里只留覆盖后的那一份，不再两处并列。
        Set<String> overridden = ExecutorLaunchExtraArgs.flagNames(extraArgv);
        List<String> argv = new ArrayList<>(List.of("npx", "-y", RuntimeNpmPackage.spec(runtimeVersion), "connect"));
        for (LaunchArg arg : launchArgs) {
            if (overridden.contains(arg.flag())) {
                continue;
            }
            argv.add(arg.flag());
            if (arg.value() != null) {
                argv.add(arg.value());
            }
        }
        // 扩展参数排在平台参数之后、--debug 之前，逐项走同一套转义。
        argv.addAll(extraArgv);
        if (debug || Boolean.TRUE.equals(config.debug)) argv.add("--debug");

        String prefix = config.prefixCommand == null || config.prefixCommand.isBlank() ? null : config.prefixCommand;

        String command;
        if (debug) {
            // --debug turns on the runtime's own diagnostic log and keeps streaming the console; the
            // command must not tee stdout/stderr into a second, unmanaged file.
            command = SHELL_POWERSHELL.equals(resolvedShell)
                    ? encodedPowerShell(withPrefix(prefix, joinPowerShell(argv)))
                    : withPrefix(prefix, joinPosix(argv));
        } else if (OS_WINDOWS.equals(resolvedOs)) {
            // Session-level UTF-8 console so Chinese progress output is not mangled on CP936 systems.
            command = encodedPowerShell(withPrefix(prefix, joinPowerShell(argv)));
        } else {
            command = withPrefix(prefix, joinPosix(argv));
        }

        ExecutorLaunchCommandVO vo = new ExecutorLaunchCommandVO();
        vo.setExecutorId(executorId);
        vo.setClientKind(clientKind);
        vo.setProvider(provider);
        vo.setMemoryMode(memoryMode);
        vo.setMaxConcurrentDispatches(maxConcurrentDispatches);
        vo.setModel(qoderFamily ? model : null);
        vo.setReasoningEffort(qoderFamily ? reasoningEffort : null);
        vo.setContextWindow(qoderFamily ? contextWindow : null);
        vo.setWsUrl(wsUrl);
        vo.setRuntimeVersion(runtimeVersion);
        vo.setWorkspaceRoot(config.workspaceRoot);
        vo.setDaemonName(config.daemonName);
        vo.setOs(resolvedOs);
        vo.setDebug(debug || Boolean.TRUE.equals(config.debug));
        vo.setShell(resolvedShell);
        vo.setCommand(command);
        return vo;
    }

    /** Mirrors buildWsUrl(): https becomes wss, everything else ws, and the port is preserved. */
    public static String buildWsUrl(String mcpBaseUrl) {
        URI uri;
        try {
            uri = new URI(mcpBaseUrl.trim());
        } catch (URISyntaxException | IllegalArgumentException exception) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.mcp_address_invalid", null, "MCP 地址格式不合法");
        }
        String scheme = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.mcp_address_invalid", null, "MCP 地址格式不合法");
        }
        if (host == null) {
            throw BizException.keyed(ErrorCode.PARAM_INVALID, "executor.mcp_address_invalid", null, "MCP 地址格式不合法");
        }
        boolean secure = "https".equals(scheme);
        int port = uri.getPort();
        String authority = host;
        if (port > 0 && port != (secure ? 443 : 80)) {
            authority = host + ":" + port;
        }
        return (secure ? "wss://" : "ws://") + authority + WS_PATH;
    }

    private static String resolveOs(String os) {
        if (os == null || os.isBlank()) {
            return OS_POSIX;
        }
        String value = os.trim().toLowerCase(Locale.ROOT);
        if (OS_POSIX.equals(value) || OS_WINDOWS.equals(value)) {
            return value;
        }
        throw BizException.keyed(ErrorCode.MCP_TOOL_ARGUMENT_INVALID, "executor.option.only_supported",
                new Object[]{"os", OS_POSIX + "/" + OS_WINDOWS}, "os 仅支持 " + OS_POSIX + "/" + OS_WINDOWS);
    }

    private static String resolveShell(String shell, String os) {
        if (shell == null || shell.isBlank()) {
            return OS_WINDOWS.equals(os) ? SHELL_POWERSHELL : SHELL_BASH;
        }
        String value = shell.trim().toLowerCase(Locale.ROOT);
        if (SHELL_BASH.equals(value) || SHELL_POWERSHELL.equals(value)) {
            return value;
        }
        throw BizException.keyed(ErrorCode.MCP_TOOL_ARGUMENT_INVALID, "executor.option.only_supported",
                new Object[]{"shell", SHELL_BASH + "/" + SHELL_POWERSHELL},
                "shell 仅支持 " + SHELL_BASH + "/" + SHELL_POWERSHELL);
    }

    /** 前置命令原样放在整条命令最前；不解析、不改写，也不补分隔符。 */
    private static String withPrefix(String prefixCommand, String command) {
        return prefixCommand == null ? command : prefixCommand + " " + command;
    }

    private static String joinPosix(List<String> argv) {
        return "NODE_USE_SYSTEM_CA=1 "
                + String.join(" ", argv.stream().map(ExecutorLaunchCommandService::quotePosixArg).toList());
    }

    private static String joinPowerShell(List<String> argv) {
        return String.join(" ", argv.stream().map(ExecutorLaunchCommandService::quotePowerShellArg).toList());
    }

    private static String quotePosixArg(String value) {
        if (SAFE_SHELL_ARG.matcher(value).matches()) {
            return value;
        }
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static String quotePowerShellArg(String value) {
        if (SAFE_SHELL_ARG.matcher(value).matches()) {
            return value;
        }
        return "'" + value.replace("'", "''") + "'";
    }

    private static String encodedPowerShell(String command) {
        String script = POWERSHELL_UTF8_PREAMBLE + "$env:NODE_USE_SYSTEM_CA='1'; " + command;
        byte[] utf16Le = script.getBytes(StandardCharsets.UTF_16LE);
        return "powershell -NoProfile -EncodedCommand " + Base64.getEncoder().encodeToString(utf16Le);
    }
}
