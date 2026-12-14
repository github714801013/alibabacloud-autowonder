<p align="left">
  <a href="README.md">English</a> · <strong>简体中文</strong>
</p>

<p align="center">
  <br>
  <img src="docs/images/autowonder-logo.png" alt="阿里云 AutoWonder" width="490">
</p>

[访问 AutoWonder 门户](https://aliyun.github.io/alibabacloud-autowonder/)

AutoWonder 是面向组织级软件交付的端到端平台。团队成员与多个 AI 数字人通过确定性的工作流协同交付。

AutoWonder 源于阿里云内部的 AI 原生工程实践，**推动软件交付从人工主导转向任务驱动、多数字人协同的模式。**

项目于 2026 年 8 月 4 日首次开源
（[Alibaba Cloud Landing Zone](https://github.com/aliyun/alibabacloud-landing-zone/tree/master/ai-sdlc/auto-wonder)），现已在多个行业的上百家客户中落地。

企业和组织可在自有基础设施上自主完成全私有化部署，接入内部办公网和生产网，也可将 AutoWonder 部署在云上 VPC 中。

## 快速开始

### 本地部署

要用 Docker Compose 快速在本地启动 AutoWonder，可以参阅[本地部署快速指南](local-deploy-quickstart.md)，
也可以把下面的提示词复制给你的本地 Agent：qoder/qwenwork/codex/claude code ...

```text
请在一个干净的临时目录中运行 `git clone https://github.com/aliyun/alibabacloud-autowonder.git`。
只依据仓库根目录的 `local-deploy-quickstart.md`，使用独立的 Compose 项目和可用端口，
构建并启动当前克隆的 AutoWonder。

确认 AutoWonder、MySQL、Redis 和本地 RustFS 均健康。
再通过 AutoWonder 实际上传、预览和下载一个附件，核对下载内容与原文件一致。

最后报告访问地址、总耗时和验证结果，并指出指南中缺失、不清楚或无法直接执行的步骤，
附上相关的脱敏错误信息。
```

### 阿里云部署

如果您想标准化部署到阿里云上，我们提供了[标准化的部署和升级 Skill](skills/deploying-autowonder-on-alibaba-cloud/SKILL.md)。
您也可以把下面的提示词发送给您的本地 Agent：qoder/qwenwork/codex/claude code ...

```text
请克隆 https://github.com/aliyun/alibabacloud-autowonder.git，使用仓库内的阿里云部署 Skill
（skills/deploying-autowonder-on-alibaba-cloud/SKILL.md），按新部署流程向我收集必要信息，
待我确认部署方案和预估费用后，在阿里云上部署并验收 AutoWonder 社区版，最后提供访问地址和验收结果。
```

更多部署详情请参阅[社区运行指南](docs/community/README.md)。

## 三端协作

用户可通过 AutoWonder 原生工单平台、钉钉和飞书群聊等受支持的即时通讯（IM）渠道，
或通过 AutoWonder MCP 接入的个人 Agent 客户端协作。

<p align="center">
  <a href="docs/images/autowonder-collaboration-model.png">
    <img src="docs/images/autowonder-collaboration-model.png" alt="AutoWonder 三端协作模式" width="1048">
  </a>
</p>

## 推荐部署架构

推荐采用跨可用区高可用部署，使用两个应用节点和私网数据服务。

<p align="center">
  <a href="docs/images/autowonder-deployment-architecture.png">
    <img src="docs/images/autowonder-deployment-architecture.png" alt="AutoWonder 推荐部署架构" width="1048">
  </a>
</p>

## 模型建议

| 数字人角色 | 推荐模型 | 上下文长度 |
| --- | --- | --- |
| 开发、测试、代码评审 | `Qwen4-Max` | 1M |
| DBA、冲突解决、需求澄清 | `Qwen4-Max` | 1M |

请使用所选执行器提供的对应模型名称。

## 快速上手

<p align="center">
  <a href="docs/images/autowonder-getting-started.png">
    <img src="docs/images/autowonder-getting-started.png" alt="AutoWonder 快速上手" width="1048">
  </a>
</p>

接入执行器请参阅[客户端 Runtime 使用指南](docs/runtime-usage.md)。

版本亮点和升级注意事项请参阅[变更日志](CHANGELOG.md)。

## 开源许可证

AutoWonder 社区版的原创代码和文档按 [MIT 许可证](LICENSE) 分发。
第三方组件适用各自的许可证，详见[第三方声明](docs/THIRD-PARTY-NOTICES.md)及各组件附带的声明。
