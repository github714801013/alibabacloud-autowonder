<p align="left">
  <strong>English</strong> · <a href="README.zh-CN.md">简体中文</a>
</p>

<p align="center">
  <br>
  <img src="docs/images/autowonder-logo.png" alt="Alibaba Cloud AutoWonder" width="490">
</p>

[Website (Chinese)](https://aliyun.github.io/alibabacloud-autowonder/)

AutoWonder is an end-to-end software delivery platform for organizations, where
people and teams of AI agents collaborate through deterministic workflows.

Built on Alibaba Cloud's internal AI-native engineering practices, **AutoWonder
shifts software delivery from a human-driven process to one driven by tasks and
coordinated AI agents.**

The project was first open-sourced on August 4, 2026
([Alibaba Cloud Landing Zone](https://github.com/aliyun/alibabacloud-landing-zone/tree/master/ai-sdlc/auto-wonder))
and has since been deployed by more than 100 customers across industries.

Enterprises and organizations can fully self-host AutoWonder on their own
infrastructure and connect it to their internal office and production networks.
They can also deploy it in a cloud VPC.

## Quick Start

### Local deployment

To get AutoWonder running locally with Docker Compose, follow the
[Local Deployment Quickstart](local-deploy-quickstart.md) or copy the prompt
below into your local agent: qoder/qwenwork/codex/claude code ...

```text
In a clean temporary directory, run `git clone https://github.com/aliyun/alibabacloud-autowonder.git`.
Use only the root-level `local-deploy-quickstart.md` to build and start the cloned
version of AutoWonder with a dedicated Compose project and available ports.

Confirm that AutoWonder, MySQL, Redis, and the local RustFS service are healthy.
In AutoWonder, upload, preview, and download an attachment, then verify that
the downloaded content matches the original.

Report the access URL, total elapsed time, and verification results. Flag any
missing, unclear, or unusable steps in the guide and include relevant
redacted error messages.
```

### Alibaba Cloud deployment

For a standardized deployment on Alibaba Cloud, use our
[deployment and upgrade Skill](skills/deploying-autowonder-on-alibaba-cloud/SKILL.md).
You can also copy the prompt below into your local agent: qoder/qwenwork/codex/claude code ...

```text
Clone https://github.com/aliyun/alibabacloud-autowonder.git and use the Alibaba
Cloud deployment skill at skills/deploying-autowonder-on-alibaba-cloud/SKILL.md
to collect the required information for a new deployment. Once I confirm the
deployment plan and estimated cost, deploy and verify AutoWonder Community on
Alibaba Cloud, then report the access URL and verification results.
```

For more deployment details, see the [community runtime guide](docs/community/README.md).

## Collaboration Model

Users can collaborate through the native work item platform, supported IM
channels such as DingTalk and Feishu group chats, or a personal Agent client
connected through AutoWonder MCP.

<p align="center">
  <a href="docs/images/autowonder-collaboration-model.png">
    <img src="docs/images/autowonder-collaboration-model.png" alt="AutoWonder collaboration model" width="1048">
  </a>
</p>

## Recommended Deployment

The recommended topology is a multi-zone HA deployment with two application
nodes and private data services.

<p align="center">
  <a href="docs/images/autowonder-deployment-architecture.png">
    <img src="docs/images/autowonder-deployment-architecture.png" alt="AutoWonder recommended deployment architecture" width="1048">
  </a>
</p>

## Model Guidance

| Digital workers | Recommended model | Context |
| --- | --- | --- |
| Development, Testing, Code Review | `Qwen4-Max` | 1M |
| DBA, Conflict Resolution, Requirements Clarification | `Qwen4-Max` | 1M |

Use the equivalent model name provided by the selected executor.

## Getting Started

<p align="center">
  <a href="docs/images/autowonder-getting-started.png">
    <img src="docs/images/autowonder-getting-started.png" alt="Get started with AutoWonder" width="1048">
  </a>
</p>

To connect an executor, follow the [client Runtime guide (Chinese)](docs/runtime-usage.md).

See the [changelog](CHANGELOG.md) for release highlights and upgrade notes.

## License

AutoWonder Community's original code and documentation are distributed under the
[MIT License](LICENSE). Third-party components are subject to their respective
licenses. See [Third-Party Notices](docs/THIRD-PARTY-NOTICES.md) and the notices
included with individual components.
