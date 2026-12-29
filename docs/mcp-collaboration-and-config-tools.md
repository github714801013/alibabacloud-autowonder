# MCP 协作与配置工具

工单日常协作与配置能力此前只有页面和 REST 入口。本次把它们开放为内置 `autowonder` MCP server 的通用工具，参数与权限沿用对应页面/接口，不新增 REST 路由，不改变数据库结构。

- Endpoint: `POST <publicBaseUrl>/api/mcp`（JSON-RPC, streamable HTTP）
- Auth: `Authorization: Bearer <token>` 或 `?token=<token>`
- 每个工具都要求 `workspaceId`（可用 `autowonder.list_projects` 获取），权限按 `(workspaceId, userId)` 实时解析成员等级。

## 工具清单与权限

| 域 | 工具 | 最低权限 | 复用服务 |
|---|---|---|---|
| 工单讨论 | `autowonder.join_discussion` | 个人 MCP，READ_WRITE | `LocalDiscussionAgentService` |
| 工单讨论 | `autowonder.read_discussion` | 个人 MCP，READ_WRITE | `LocalDiscussionAgentService` |
| 工单讨论 | `autowonder.post_discussion_message` | 个人 MCP，READ_WRITE | `LocalDiscussionAgentService` |
| 工作项协作 | `autowonder.watch_workitem`（`action=watch\|unwatch`） | READ_ONLY | `WorkitemWatcherService` |
| 工作项协作 | `autowonder.list_workitem_watchers` | READ_ONLY | `WorkitemWatcherService` |
| 工作项协作 | `autowonder.get_workitem_timeline` | READ_ONLY | `WorkitemService.getUnifiedTimeline` + `GuidanceService` |
| 工作项协作 | `autowonder.get_workitem_clarifications` | READ_ONLY | `WorkitemClarificationConversationService.getLatestConversation` |
| 工作项协作 | `autowonder.get_workitem_participants` | READ_ONLY | `WorkitemService.getParticipants` |
| 工作项协作 | `autowonder.get_workitem_delivery_progress` | READ_ONLY | `WorkitemService.getDeliveryProgress` |
| 环境变量 | `autowonder.list_environment_variables` | READ_ONLY | `EnvironmentVariableService.list` |
| 环境变量 | `autowonder.create_environment_variable` | ADMIN | `EnvironmentVariableService.create` |
| 环境变量 | `autowonder.update_environment_variable` | ADMIN | `EnvironmentVariableService.update` |
| 环境变量挂载 | `autowonder.bind_agent_environment_variables` | READ_WRITE | `AgentService.addEnvironmentVariableRef` |
| 环境变量挂载 | `autowonder.unbind_agent_environment_variables` | READ_WRITE | `AgentService.removeEnvironmentVariableRef` |
| 数字员工 | `autowonder.bind_agent_memories` | READ_WRITE | `AgentService.addMemoryRef` |
| 数字员工 | `autowonder.unbind_agent_memories` | READ_WRITE | `AgentService.removeMemoryRef` |
| 团队（小队） | `autowonder.update_squad` | READ_WRITE | `SquadService.update` |
| 能力包 | `autowonder.list_skill_package_files` | READ_ONLY | `SkillPackageService.listPackageFiles` |
| 能力包 | `autowonder.get_skill_package_file` | READ_ONLY | `SkillPackageService.readPackageFile` |
| 能力包 | `autowonder.download_skill_package` | READ_ONLY | `SkillPackageService.loadPackage` / `SkillPackageCliDownloadTokenService.mint` |
| 能力包 | `autowonder.test_skill_connection` | READ_WRITE | `SkillConnectionTestService.test` |
| 执行器 | `autowonder.get_executor_model_upgrade_policy` | READ_ONLY | `ExecutorLaunchConfigService.readStoredConfig` |
| 执行器 | `autowonder.preview_executor_launch_command` | ADMIN | `ExecutorLaunchCommandService.previewForExecutorRedacted` |

`watch_workitem` 与页面一致按 READ_ONLY 放行：关注是调用者自己的个人订阅，不授予工单写权限。

## 用本地助手参与工单讨论

从工单详情选择「发起讨论」或「进入讨论」，在讨论页顶部打开「通过 MCP 参与」。首次使用时，选择「新建 MCP 令牌」，把个人令牌配置在本地 Agent 的默认 AutoWonder MCP 连接 `/api/mcp`。已配置的用户直接选择「复制参与指令」，粘贴给本地 Agent 即可。指令只包含普通讨论链接和操作要求。不要在聊天中粘贴令牌。

1. 从链接 `/discussions/<discussionKey>?workspaceId=<workspaceId>` 取出讨论标识和空间编号。以下调用都带上这两个参数和 `client`（`CODEX` 或 `QODER`）。
2. 调用 `join_discussion` 加入已有讨论，返回关联工单编号和到期时间 `expiresAt`（毫秒时间戳）。重复加入不会延长当前 72 小时的有效期。到期后由用户决定是否重新加入。
3. 调用 `read_discussion` 获取最近一页文字消息。之后将上次的 `nextAfterId` 作为 `afterId` 传入，按顺序读取新消息。`hasMore` 为真时继续读取。此工具按调用拉取消息，关闭客户端后不会自动监听。
4. 用户要求发言时调用 `post_discussion_message`，传入 `content` 和唯一的 `clientMsgId`，可用 `replyToId` 指定当前讨论内的回复对象。重试同一条消息时沿用原编号。发言以本地助手身份出现在讨论中，不触发交付。

讨论链接本身不授予访问权限。每次调用按当前账号检查空间写权限、审批域权限和讨论状态。授权按个人令牌、讨论和客户端标签隔离，撤销个人令牌后该连接失效。客户端标签由调用方声明，若要分别管理两台设备，请分别配置个人令牌。执行器任务凭证、平台会话凭证和工单精简视图均不开放上述工具。此前签发的临时凭证失效后，请从讨论页通过 MCP 参与。

## 私密信息边界

| 工具 | 处理 |
|---|---|
| `list_environment_variables` / `create_environment_variable` / `update_environment_variable` | 服务层 VO 的 `value` 恒为 `**`。明文只在请求方向出现，落库前加密；MCP 不会回显明文。写操作沿用服务层审计。 |
| `get_skill_package_file` | 仅返回包内文本文件（二进制由包服务拒绝）。内容经 `RuntimeActionSanitizer.looksSensitive` 检查，仍含可识别凭证则拒绝；单文件上限 256K 字符。 |
| `download_skill_package` | 内联模式包体积上限 1 MiB，超限拒绝；返回前用同一次 `loadPackage` 字节做单次解压遍历逐条扫描文本条目，命中凭证或超出 1 MiB 校验预算即整体拒绝；返回 base64 与 SHA-256，不返回签名 URL。`mintDownloadToken=true` 时返回 30 分钟、绑定 user+workspace+skill 的 `awdownload_` 只读令牌与本地 curl 命令（原包最大 100 MiB，流式落盘，不经 base64 与模型上下文）；`GET /api/cli/workspaces/{workspaceId}/skills/{id}/package` 每次请求复核令牌作用域与实时 SKILL 读成员，错误响应不回显令牌。 |
| `test_skill_connection` | `message` 与发现工具的名称/描述都经 `RuntimeActionSanitizer.sanitizeFull` 脱敏，不返回请求头或令牌。 |
| `preview_executor_launch_command` | 命令由服务层用占位令牌 `<executor-token>` 生成，任何分支（含 PowerShell 编码）都不包含真实执行器令牌；真实令牌仍只能由管理员通过 `get_executor_token` 或页面获取。该工具同时属于 dispatch 凭据禁用集合。 |

## 行为说明

- 环境变量挂载/解除挂载、记忆绑定/解绑都写入数字员工的**编辑草稿**，只有走完既有的提交评审与发布流程后才对在线版本生效。重复 id 会去重，已存在/不存在的绑定都是幂等 no-op。
- `update_squad` 采用读改写：只传需要修改的字段，未传字段沿用当前值，避免小队更新 SQL 整体覆盖造成意外清空；至少需要提供一个字段。
- `update_environment_variable` 与页面一致必须显式传 `updateValue`：`true` 时 `value` 必填，`false` 时只更新名称与说明（`description` 是完整表单字段，省略即清空）。
- `get_workitem_timeline` 返回详情页的统一时间线：系统事件、评论及评论交互状态；不返回完整澄清对话，需要澄清详情请使用澄清会话入口。交付步骤与数字人进度请用 `get_workitem_delivery_progress`。
- `get_workitem_clarifications` 批量返回 1-50 张工单是否已有专用澄清会话及最新会话的最小元数据（会话 id、数字人 id、状态、时间），不返回消息正文或会话密钥；不存在于当前空间的工单进入 `missingIds`。
- `preview_executor_launch_command` 不落库：`config` 中的 `version` 必须是当前启动配置版本，校验规则与 `update_executor_launch_config` 完全一致。

## 测试

`McpToolServiceTest` 覆盖：工具目录集合与计数、只读/写/管理员权限边界、跨空间与依赖缺失（fail closed）、敏感内容与超限拒绝、命令预览不含令牌、dispatch 凭据禁用、参数校验分支。运行方式见仓库根 `AGENTS.md` 的后端测试命令。
## 客户端安装与调试

个人 MCP 令牌可直接使用页面已有的客户端运维能力。安装、重新安装、客户端详情、维护计划和升级要求工作空间 ADMIN；执行器重启、在线应用已保存配置要求 READ_WRITE。所有调用实时复核成员身份和执行器功能域权限，派发令牌和会话令牌不能调用这些工具。返回的安装命令含短效票据，应按凭证保管。

| 工具 | 用途 |
| --- | --- |
| `autowonder.create_runtime_install_command` | 创建客户端并生成安装命令，传 `requestId`、`displayName`、`os` |
| `autowonder.get_runtime` | 按 `id` 查看客户端、执行器绑定及运维进度；支持 `afterBinding`、`afterOperation` 分页 |
| `autowonder.build_runtime_install_command` | 为已有客户端生成安装或重连命令，传 `id`、`requestId`、`os` |
| `autowonder.build_runtime_reinstallation_command` | 为已安装客户端签发替换安装命令，保留客户端 ID 和绑定 |
| `autowonder.get_runtime_client_maintenance` | 查看当前版本、推荐版本、升级目标、Manager 在线状态和维护命令 |
| `autowonder.upgrade_runtime` | 按维护计划中的 `targetVersion`、`targetDigest` 传入 `targetRelease`、`targetDigest`，再带 `id`、`requestId` 请求升级 |
| `autowonder.restart_executor` | 传执行器 `id` 请求重启；可显式传 `update: true` 使用既有更新并重启流程 |
| `autowonder.apply_executor_launch_config` | 应用已保存的启动配置，传执行器 `id`、配置 `version`；`restartMode` 默认 `WHEN_IDLE`，显式 `FORCE` 会停止当前执行 |

每个工具都需要 `workspaceId`。安装、重新安装和升级的 `requestId` 应在同一次请求重试时复用。生成安装命令不会立即安装；客户端须执行返回命令。重启或升级返回请求已受理后，用 `get_runtime` 或 `get_executor` 检查最终状态，不能将受理当成成功。

macOS/Linux 本地调试可在三个安装命令工具中同时提供 `launcherPath` 和 `packageFile`，分别指向本机已有的原生 `autowonder-daemon` 和所选平台 npm `.tgz` 包，均使用规范绝对路径。命令通过标准输入交付票据，直接调用 `runtime enroll --package-file`；本地启动程序继续校验包、签名和平台登记。路径不上传文件，也不会选择或发布 npm 版本。

```json
{
  "workspaceId": 100,
  "id": "91",
  "requestId": "local-debug-1",
  "os": "macos",
  "launcherPath": "/opt/example/build/autowonder-daemon",
  "packageFile": "/opt/example/build/alicloud-autowonder-managed-darwin-arm64-0.4.3.tgz"
}
```

重新安装只在新安装交换登记时替换原安装；原安装的执行须先结束或确认停止。既有本地安装状态也由启动程序管理，MCP 不改写 boot record、执行归属或停止证明。

### 为同一客户端新增 QCA 数字人执行器

`autowonder.create_managed_executor` 支持 `provider: "qca"`，必须提供同一工作空间、同一客户端上现有的 `sourceExecutorId`。来源须为未删除且期望状态为 READY 的托管 QCA 执行器；来源的连接凭据只在服务端解密和复核，不通过 MCP 请求或响应传递。新执行器拥有独立的绑定、执行器令牌和运行代次，不复用来源的运行中任务或云资源。

```json
{
  "workspaceId": 10001,
  "runtimeInstanceId": "10078",
  "agentId": 43209,
  "sourceExecutorId": 12821,
  "requestId": "cli-qa-binding-20261204",
  "provider": "qca",
  "config": { "name": "cli-qa", "maxConcurrentDispatches": 1 }
}
```

省略的 model、memoryMode 和并发值沿用来源当前保存的配置；连接区域、自定义端点和选定环境保留。QCA 不接受 reasoningEffort 或 contextWindow。权限仍要求个人 ADMIN 和执行器域写权限，派发令牌不能调用。相同有效参数重试须复用 requestId；配置已变化时不要盲目重试。云端配置校验结束后、落库前再次复核来源的配置、代次和凭据权限，来源被停用或回收时拒绝创建。

返回 executorId 表示绑定已创建，随后由正在运行的 Manager 启动进程。用 get_executor 和 get_runtime 确认 ONLINE、READY/OPEN 后再派发任务。

## 数据洞察工作时间段工具（工单 #72914）

- `autowonder.get_insights_work_hours`（workspace 级，`READ_ONLY`）：返回当前空间生效的 `workStart`/`workEnd`（`HH:mm`）、`timezone` 与 `calendarScope`（`CALENDAR_2026` 或 `WEEKEND_ONLY`），与 `GET /api/insights/work-hours` 同源。
- `autowonder.update_insights_work_hours`（workspace 级，`ADMIN`）：入参 `workspaceId`、`workStart`、`workEnd`（`HH:mm`，`00:00–23:59`，且 `workStart < workEnd`）；校验失败返回参数错误语义，成功写入 `system_setting.INSIGHTS_WORK_HOURS`（JSON 字符串存储、读取还原原始 `HH:mm`）、记录审计 old/new/timezone/triggerSource 并失效该租户人机协作快照触发全量重算；与 `PUT /api/settings/INSIGHTS_WORK_HOURS` 共用同一服务路径与权限边界。
