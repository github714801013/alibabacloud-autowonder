package com.aliyun.autowonder.executor.dto;

import lombok.Getter;
import lombok.Setter;

/**
 * Write payload for the executor launch config. {@code version} is the optimistic-lock token the caller last read;
 * a mismatch means someone else saved in between and the write is rejected as a conflict.
 *
 * <p>PUT 为全量替换：本次请求中未出现的可选字段（model / reasoningEffort / contextWindow / memoryMode /
 * extraArgs / prefixCommand）按既有启动配置规则归一化。maxConcurrentDispatches 未传时保留已有值，以兼容旧客户端。
 *
 * <p>Managed QCA 绑定仅支持修改 model 和 maxConcurrentDispatches；未传字段保留原值，
 * 凭据、云端身份及环境不通过本接口修改。
 *
 * <p>clientKind 仅用于历史缺失类型（client_kind 为 NULL/空白）执行器的恢复：此时必填且仅接受
 * QODER_CLI/QODER_CN_CLI，与启动配置一并落库；类型已存在的执行器携带不同的值会被拒绝，绝不静默改写。
 */
@Getter
@Setter
public class UpdateExecutorLaunchConfigRequest {
    private String clientKind;
    private String model;
    private String reasoningEffort;
    private String contextWindow;
    private String memoryMode;
    private Integer maxConcurrentDispatches;
    private String runtimeVersion;
    private String workspaceRoot;
    private String daemonName;
    private Boolean debug;
    private com.aliyun.autowonder.executor.ModelUpgradePolicy modelUpgradePolicy;
    /** 手输的扩展命令参数，追加到启动命令末尾；空白表示不使用扩展参数。 */
    private String extraArgs;
    /** 前置命令，原样放在运行时命令之前；空白表示未配置。 */
    private String prefixCommand;
    /** 执行器级平台服务地址；null 保留原值，空白表示回退全局。 */
    private String serverBaseUrl;
    private Integer version;
}
