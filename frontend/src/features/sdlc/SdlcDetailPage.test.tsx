import { i18n } from '@/shared/i18n';
import { message } from 'antd';
import { useRef } from 'react';
import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, it, expect, vi } from 'vitest';
import { act, render, screen, fireEvent, waitFor, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider, MemoryRouter, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { http, HttpResponse } from 'msw';
import { server } from '@/test/mocks/server';
import { SdlcDetailPage } from './SdlcDetailPage';
import { useAuthStore } from '@/shared/auth/store';
import { DisplayModeProvider } from '@/shared/layout/DisplayModeProvider';
import { MobileDetailFrame, detailScreen } from '@/app/mobile/MobileDetailFrame';

function renderPage(initialPath = '/sdlcs/1') {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return {
    queryClient,
    ...render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[initialPath]}>
          <Routes><Route path="/sdlcs/:id" element={<SdlcDetailPage />} /></Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    ),
  };
}

beforeEach(() => {
  server.use(http.get('/api/workspaces/current/members', () => HttpResponse.json({ success: true, data: [] })));
});

describe('SdlcDetailPage', () => {
  beforeEach(() => {
    useAuthStore.getState().clear();
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
  });

  it('updates only stage timing on an enabled flow', async () => {
    const flow = { id: '1', name: 'Delivery', status: 'ENABLED', steps: [], stageTimingEnabled: false };
    const updates: unknown[] = [];
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({ success: true, data: flow })),
      http.put('/api/sdlcs/1', async ({ request }) => {
        const update = await request.json() as { stageTimingEnabled: boolean };
        updates.push(update);
        flow.stageTimingEnabled = update.stageTimingEnabled;
        return HttpResponse.json({ success: true, data: flow });
      }),
    );
    renderPage();
    const toggle = await screen.findByRole('switch', { name: '记录交付阶段耗时' });
    expect(toggle).not.toBeChecked();
    fireEvent.click(toggle);
    await waitFor(() => expect(toggle).toBeChecked());
    fireEvent.click(toggle);
    await waitFor(() => expect(toggle).not.toBeChecked());
    expect(updates).toEqual([{ stageTimingEnabled: true }, { stageTimingEnabled: false }]);
  });

  it('keeps the error page when the first load already fails with 502', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json(
      { success: false, code: '502', message: 'Bad Gateway', traceId: null }, { status: 502 },
    )));
    renderPage();

    expect(await screen.findByText('加载失败')).toBeInTheDocument();
  });

  // 需求：502 后台刷新失败不能把已加载的页面整页换成错误页。
  it('keeps the loaded sdlc when a background refresh fails with 502', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: { id: '1', name: 'raw', status: 'DRAFT', steps: [] },
    })));
    const { queryClient } = renderPage();
    expect(await screen.findByText('raw')).toBeInTheDocument();

    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json(
      { success: false, code: '502', message: 'Bad Gateway', traceId: null }, { status: 502 },
    )));
    void queryClient.invalidateQueries({ queryKey: ['sdlc', '1'] });

    await waitFor(() => expect(
      queryClient.getQueryCache().findAll({ queryKey: ['sdlc', '1'], exact: true })[0]?.state.status,
    ).toBe('error'));
    expect(screen.getByText('raw')).toBeInTheDocument();
    expect(screen.queryByText('加载失败')).not.toBeInTheDocument();
  });

    it('loads human approval without preselecting creator and saves selected members and tags', async () => {
    let saved: Record<string, unknown> | undefined;
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({ success: true, data: {
        id: '1', name: '审批人配置', status: 'DRAFT', steps: [{ id: '10', stepOrder: 1, name: '编写摘要',
          kind: 'analysis', required: true, instructionMd: '编写验收摘要', gatePolicyJson: '{"humanApprovalRequired":true}' }],
      } })),
      http.get('/api/workspaces/current/members', () => HttpResponse.json({ success: true, data: [
        { userId: 2, nickname: '审批成员甲', username: 'reviewer-a', accessLevel: 'READ_WRITE', identityTags: ['验收'] },
        { userId: 3, nickname: '只读成员', username: 'reader', accessLevel: 'READ_ONLY', identityTags: [] },
      ] })),
      http.put('/api/sdlcs/1/steps/10', async ({ request }) => {
        saved = await request.json() as Record<string, unknown>; return HttpResponse.json({ success: true, data: { id: '10' } });
      }),
    );
    const { container } = renderPage();
    await screen.findByText('审批人配置');
    fireEvent.click(container.querySelector('.ant-table-row button[aria-label="编辑步骤"]')!);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).queryByText('工单创建人')).not.toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('button', { name: '＋ 选择成员 / 标签' }));
    expect(await within(dialog).findByRole('checkbox', { name: '审批成员甲' })).toBeInTheDocument();
    expect(within(dialog).queryByRole('checkbox', { name: '只读成员' })).not.toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('checkbox', { name: '工单创建人' }));
    fireEvent.click(within(dialog).getByRole('checkbox', { name: '审批成员甲' }));
    fireEvent.click(within(dialog).getByRole('checkbox', { name: '身份标签 · 验收' }));
    fireEvent.click(within(dialog).getByRole('button', { name: '保存步骤' }));
    await waitFor(() => expect(saved).toBeDefined());
    expect(JSON.parse(saved!.gatePolicyJson as string)).toEqual({ humanApprovalRequired: true,
      humanApprovers: { includeCreator: true, userIds: [2], identityTags: ['验收'] } });
  });

  it('keeps invalid step confirmation inline with the raw instruction and no POST', async () => {
    let posts = 0;
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({ success: true, data: { id: '1', name: 'raw', status: 'DRAFT', steps: [] } })), http.post('/api/sdlcs/1/steps', () => { posts++; return HttpResponse.json({ success: true, data: {} }); }));
    renderPage(); await screen.findByText('raw');
    fireEvent.click(screen.getByRole('button', { name: /添加步骤/ }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByLabelText('执行说明'), { target: { value: '<raw 中文>' } });
    fireEvent.click(within(dialog).getByRole('button', { name: '保存步骤' }));
    expect(await screen.findByText('填写步骤名称')).toBeInTheDocument();
    expect(screen.queryByText('填写执行说明')).not.toBeInTheDocument();
    expect(within(dialog).getByLabelText('执行说明')).toHaveValue('<raw 中文>');
    expect(screen.getByRole('dialog')).toBe(dialog); expect(posts).toBe(0);
  });

  it('renders step chain with editor controls', async () => {
    server.use(
      http.get('/api/sdlcs/1', () => {
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '1', name: '标准流程', description: '标准开发流程', status: 'DRAFT',
            workType: 'REQUIREMENT', isDefault: 0, entryStepId: null, version: 1,
            gmtCreate: '2026-07-01',
            steps: [
              { id: '10', sdlcId: '1', stepOrder: 1, name: '需求分析', kind: 'analysis', instructionMd: '理解需求并判断是否可实现', checklistJson: '["确认边界"]', gatePolicyJson: null, required: true, timeoutSeconds: 600, retryBudget: 1 },
              { id: '11', sdlcId: '1', stepOrder: 2, name: '代码实现', kind: 'implementation', instructionMd: '基于 worktree 完成编码实现', checklistJson: null, gatePolicyJson: null, required: true, timeoutSeconds: null, retryBudget: null },
              { id: '12', sdlcId: '1', stepOrder: 3, name: '测试验证', kind: 'test', instructionMd: '验证交付质量', checklistJson: null, gatePolicyJson: null, required: true, timeoutSeconds: null, retryBudget: null },
            ],
          },
        });
      }),
    );
    const { container } = renderPage();
    expect(await screen.findByText('标准流程')).toBeInTheDocument();
    const fixedStepTable = Array.from(document.querySelectorAll('table')).find((table) => (table as HTMLTableElement).style.tableLayout === 'fixed') as HTMLTableElement | undefined;
    expect(fixedStepTable?.style.width).toBe('1000px');
    expect(document.querySelector('.ant-table-content') ?? document.querySelector('.ant-table-body')).not.toBeNull();
    expect(screen.getAllByText('需求分析').length).toBeGreaterThan(0);
    expect(screen.getAllByText('代码实现').length).toBeGreaterThan(0);
    expect(screen.getByText('步骤总览')).toBeInTheDocument();
    expect(screen.getByLabelText('步骤 1: 需求分析')).toBeInTheDocument();
    expect(screen.getByLabelText('步骤 2: 代码实现')).toBeInTheDocument();
    expect(screen.getByLabelText('步骤 3: 测试验证')).toBeInTheDocument();
    expect(screen.getByTestId('sdlc-step-overview-flow')).toHaveStyle({
      flexWrap: 'wrap',
      overflowX: 'visible',
    });
    // 单面页签页：步骤总览区块为无框 SdlcSection，不再套 SectionCard/aw-card（工单 #74248）
    const sheet = container.querySelector('.aw-detail-canvas > .aw-sdlc-sheet');
    expect(sheet).not.toBeNull();
    expect(container.querySelector('.aw-detail-head-card')).toBeNull();
    const overview = screen.getByTestId('sdlc-step-overview-card');
    expect(overview.className).toContain('aw-sdlc-section');
    expect(overview.className).not.toContain('aw-card');
    expect(container.querySelectorAll('.aw-sdlc-body .aw-card')).toHaveLength(0);
    expect(screen.getAllByLabelText('下一步骤').length).toBe(2);
    expect(screen.getByText('添加步骤')).toBeInTheDocument();
    expect(screen.getByText('步骤编辑')).toBeInTheDocument();
    expect(screen.getAllByText('执行说明').length).toBeGreaterThan(0);
    expect(screen.queryByText('角色码')).not.toBeInTheDocument();
  });

  it('hides the AI-assisted design entry from the detail editor', async () => {
    server.use(
      http.get('/api/sdlcs/1', () => {
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '1', name: '标准流程', description: '标准开发流程', status: 'DRAFT',
            workType: 'REQUIREMENT', isDefault: 0, entryStepId: null, version: 1,
            gmtCreate: '2026-07-01',
            steps: [
              { id: '10', sdlcId: '1', stepOrder: 1, name: '需求分析', kind: 'analysis', instructionMd: '理解需求并判断是否可实现', checklistJson: null, gatePolicyJson: null, required: true, timeoutSeconds: null, retryBudget: null },
            ],
          },
        });
      }),
    );
    renderPage();

    await screen.findByText('标准流程');

    expect(screen.queryByRole('button', { name: /AI 辅助/ })).not.toBeInTheDocument();
    expect(screen.queryByText('AI 辅助设计 SDLC')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /添加步骤/ })).toBeInTheDocument();
  });

  it('shows locked state when ENABLED', async () => {
    server.use(
      http.get('/api/sdlcs/1', () => {
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '1', name: '已上线流程', description: '', status: 'ENABLED',
            workType: null, isDefault: 0, entryStepId: null, version: 2,
            gmtCreate: '2026-07-01',
            steps: [
              { id: '10', sdlcId: '1', stepOrder: 1, name: '开发', kind: 'implementation', instructionMd: '完成开发', checklistJson: null, gatePolicyJson: null, required: true, timeoutSeconds: null, retryBudget: null },
            ],
          },
        });
      }),
    );
    renderPage();
    expect(await screen.findByText('已上线流程')).toBeInTheDocument();
    expect(screen.getByText(/流程已启用/)).toBeInTheDocument();
    // 原型 14：状态 tag 同时出现在页头与「信息」面板，出现两处
    expect(screen.getAllByText('已启用')).toHaveLength(2);
    expect(screen.queryByText('ENABLED')).not.toBeInTheDocument();
  });

  it.each([
    ['DRAFT', '草稿'],
    ['ENABLED', '已启用'],
    ['DISABLED', '已禁用'],
  ])('displays Chinese label "%s" for status "%s"', async (status, label) => {
    server.use(
      http.get('/api/sdlcs/1', () => {
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '1', name: '状态测试流程', description: '', status,
            workType: null, isDefault: 0, entryStepId: null, version: 1,
            gmtCreate: '2026-07-01', steps: [],
          },
        });
      }),
    );
    renderPage();
    expect(await screen.findByText('状态测试流程')).toBeInTheDocument();
    // 原型 14：状态 tag 在页头与「信息」面板各出现一次
    expect(screen.getAllByText(label)).toHaveLength(2);
    expect(screen.queryByText(status)).not.toBeInTheDocument();
  });

  it('keeps large snowflake id exact when loading detail', async () => {
    const largeId = '334208147726012416';
    let requestedPath = '';
    server.use(
      http.get(`/api/sdlcs/${largeId}`, ({ request }) => {
        requestedPath = new URL(request.url).pathname;
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: largeId, name: '大 ID 流程', description: '', status: 'DRAFT',
            workType: 'REQUIREMENT', isDefault: 0, entryStepId: null, version: 1,
            gmtCreate: '2026-07-01', steps: [],
          },
        });
      }),
    );

    renderPage(`/sdlcs/${largeId}`);

    expect(await screen.findByText('大 ID 流程')).toBeInTheDocument();
    expect(requestedPath).toBe(`/api/sdlcs/${largeId}`);
  });

  it('shows an empty overview when the SDLC has no steps', async () => {
    server.use(
      http.get('/api/sdlcs/1', () => {
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '1', name: '空流程', description: '', status: 'DRAFT',
            workType: 'TASK', isDefault: 0, entryStepId: null, version: 1,
            gmtCreate: '2026-07-01', steps: [],
          },
        });
      }),
    );

    renderPage();

    expect(await screen.findByText('空流程')).toBeInTheDocument();
    expect(screen.getByText('暂无步骤，添加后将在这里形成流程概览')).toBeInTheDocument();
  });

  it('surfaces the server error message when saving a step fails', async () => {
    server.use(
      http.get('/api/sdlcs/1', () => {
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '1', name: '错误提示流程', description: '', status: 'DRAFT',
            workType: 'BUG', isDefault: 0, entryStepId: null, version: 1,
            gmtCreate: '2026-07-01',
            steps: [
              { id: '10', sdlcId: '1', stepOrder: 1, name: '需求分析', kind: 'analysis', instructionMd: '理解需求', checklistJson: null, gatePolicyJson: null, required: true, timeoutSeconds: null, retryBudget: null },
            ],
          },
        });
      }),
      http.put('/api/sdlcs/1/steps/10', () => {
        return HttpResponse.json({
          success: false, code: '10001', message: 'checklistJson 不是合法的 JSON',
          traceId: null, data: null,
        }, { status: 400 });
      }),
    );

    const { container } = renderPage();
    expect(await screen.findByText('错误提示流程')).toBeInTheDocument();

    const editButton = container.querySelector('.ant-table-row button[aria-label="编辑步骤"]');
    expect(editButton).toBeTruthy();
    fireEvent.click(editButton!);

    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: '保存步骤' }));

    expect(await screen.findByText('checklistJson 不是合法的 JSON')).toBeInTheDocument();
  });

  it.each([true, false])('sets human approval to %s while preserving other policy and transition fields', async (enabled) => {
    let capturedBody: Record<string, unknown> | null = null;
    server.use(
      http.get('/api/sdlcs/1', () => {
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '1', name: '流转字段流程', description: '', status: 'DRAFT',
            workType: 'BUG', isDefault: 0, entryStepId: null, version: 1,
            gmtCreate: '2026-07-01',
            steps: [
              {
                id: '10', sdlcId: '1', stepOrder: 1, name: '需求分析', kind: 'analysis',
                instructionMd: '理解需求', checklistJson: null,
                gatePolicyJson: JSON.stringify({ evidenceRequired: true, humanApprovalRequired: !enabled }),
                required: true, timeoutSeconds: 600, retryBudget: 2,
                code: 'STEP_1', handlerType: 'AGENT', handlerRoleRef: 'AW_CR',
                statusOnEnterCode: 'aone_172915',
                onSuccess: '{"to":"STEP_2"}', onFail: '{"to":"STOP"}',
              },
            ],
          },
        });
      }),
      http.put('/api/sdlcs/1/steps/10', async ({ request }) => {
        capturedBody = await request.json() as Record<string, unknown>;
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '10', sdlcId: '1', stepOrder: 1, name: '需求分析（已更新）', kind: 'analysis',
            instructionMd: '理解需求', checklistJson: null, gatePolicyJson: null,
            required: true, timeoutSeconds: 600, retryBudget: 2,
          },
        });
      }),
    );

    const { container } = renderPage();
    expect(await screen.findByText('流转字段流程')).toBeInTheDocument();

    const editButton = container.querySelector('.ant-table-row button[aria-label="编辑步骤"]');
    expect(editButton).toBeTruthy();
    fireEvent.click(editButton!);
    const dialog = await screen.findByRole('dialog');

    const approvalSwitch = within(dialog).getByRole('switch', { name: '完成后等人工批准' });
    expect(approvalSwitch).toHaveAttribute('aria-checked', String(!enabled));
    fireEvent.click(approvalSwitch);
    expect(approvalSwitch).toHaveAttribute('aria-checked', String(enabled));

    fireEvent.click(within(dialog).getByRole('button', { name: '保存步骤' }));

    await waitFor(() => expect(capturedBody).not.toBeNull());

    // Only the form-managed columns may travel; an explicit null/undefined for the
    // deprecated columns would make the server overwrite them instead of keeping them.
    expect(capturedBody!.name).toBe('需求分析');
    expect(capturedBody!.timeoutSeconds).toBe(600);
    expect(capturedBody!.retryBudget).toBe(2);
    expect(JSON.parse(capturedBody!.gatePolicyJson as string)).toEqual(
      enabled ? { evidenceRequired: true, humanApprovalRequired: true } : { evidenceRequired: true },
    );
    expect(capturedBody!).not.toHaveProperty('humanApprovalRequired');
    for (const key of ['handlerRoleRef', 'statusOnEnterCode', 'onSuccess', 'onFail']) {
      expect(capturedBody!).not.toHaveProperty(key);
    }
  });

  it('keeps questions opt-in and removes legacy guidance on save', async () => {
    const otherPolicy = { evidenceRequired: true, humanApprovalRequired: true };
    let policy = JSON.stringify({ ...otherPolicy, askWhenUnclearGuidance: '旧引导' });
    const saved: Record<string, unknown>[] = [];
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({
        success: true, data: { id: '1', name: '提问配置流程', status: 'DRAFT', steps: [{
          id: '10', sdlcId: '1', stepOrder: 1, name: '需求分析', kind: 'analysis',
          instructionMd: '理解需求', gatePolicyJson: policy, required: true,
        }] },
      })),
      http.put('/api/sdlcs/1/steps/10', async ({ request }) => {
        const body = await request.json() as Record<string, unknown>;
        saved.push(body);
        policy = body.gatePolicyJson as string;
        return HttpResponse.json({ success: true, data: { id: '10' } });
      }),
    );
    const { container } = renderPage();
    await screen.findByText('提问配置流程');
    const edit = () => fireEvent.click(container.querySelector('.ant-table-row button[aria-label="编辑步骤"]')!);
    edit();
    let dialog = await screen.findByRole('dialog');
    const toggle = within(dialog).getByRole('switch', { name: '允许数字人提问' });
    expect(toggle).toHaveAttribute('aria-checked', 'false');
    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-checked', 'true');
    fireEvent.click(within(dialog).getByRole('button', { name: '保存步骤' }));
    await waitFor(() => expect(saved).toHaveLength(1));
    expect(JSON.parse(policy)).toEqual({ ...otherPolicy, askWhenUnclear: true });
    expect(saved[0]).not.toHaveProperty('askWhenUnclear');
    expect(saved[0]).not.toHaveProperty('askWhenUnclearGuidance');
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    edit();
    dialog = await screen.findByRole('dialog');
    const reopened = within(dialog).getByRole('switch', { name: '允许数字人提问' });
    expect(reopened).toHaveAttribute('aria-checked', 'true');
    fireEvent.click(reopened);
    fireEvent.click(within(dialog).getByRole('button', { name: '保存步骤' }));
    await waitFor(() => expect(saved).toHaveLength(2));
    expect(JSON.parse(policy)).toEqual(otherPolicy);
  });

  it('lets users view checklist and gate policy content via popovers on an ENABLED SDLC', async () => {
    server.use(
      http.get('/api/sdlcs/1', () => {
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '1', name: '可查看配置流程', description: '', status: 'ENABLED',
            workType: null, isDefault: 0, entryStepId: null, version: 1,
            gmtCreate: '2026-07-01',
            steps: [
              {
                id: '10', sdlcId: '1', stepOrder: 1, name: '自测交付', kind: 'test', instructionMd: '运行测试并交付',
                checklistJson: '["运行相关测试全部通过","测试日志已保存到 artifacts/output/evidence/",{"id":"optional","text":"实施分支检查","allowNotApplicable":true,"notApplicableWhen":"只澄清未实施"}]',
                gatePolicyJson: '{"evidenceRequired":true,"requiredArtifacts":"evidence/"}',
                required: true, timeoutSeconds: null, retryBudget: null,
              },
            ],
          },
        });
      }),
    );
    renderPage();
    expect(await screen.findByText('可查看配置流程')).toBeInTheDocument();

    const tags = screen.getAllByText('已配置');
    expect(tags).toHaveLength(2);

    fireEvent.click(tags[0]);
    expect(await screen.findByText('• 运行相关测试全部通过')).toBeInTheDocument();
    expect(screen.getByText('• 测试日志已保存到 artifacts/output/evidence/')).toBeInTheDocument();
    expect(screen.getByText('允许不适用：只澄清未实施')).toBeInTheDocument();

    fireEvent.click(tags[1]);
    expect(await screen.findByText('evidenceRequired: true')).toBeInTheDocument();
    expect(screen.getByText('requiredArtifacts: evidence/')).toBeInTheDocument();
  });

  it('falls back to raw text in popovers when checklist or policy JSON is invalid', async () => {
    server.use(
      http.get('/api/sdlcs/1', () => {
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '1', name: '非法配置流程', description: '', status: 'DISABLED',
            workType: null, isDefault: 0, entryStepId: null, version: 1,
            gmtCreate: '2026-07-01',
            steps: [
              {
                id: '10', sdlcId: '1', stepOrder: 1, name: '异常配置步骤', kind: 'analysis', instructionMd: '查看配置',
                checklistJson: '不是合法JSON',
                gatePolicyJson: '{bad json',
                required: true, timeoutSeconds: null, retryBudget: null,
              },
            ],
          },
        });
      }),
    );
    renderPage();
    expect(await screen.findByText('非法配置流程')).toBeInTheDocument();

    const tags = screen.getAllByText('已配置');
    fireEvent.click(tags[0]);
    expect(await screen.findByText('不是合法JSON')).toBeInTheDocument();

    fireEvent.click(tags[1]);
    expect(await screen.findByText('{bad json')).toBeInTheDocument();
  });

  it('shows advanced timeout and retry inputs in the step editor', async () => {
    server.use(
      http.get('/api/sdlcs/1', () => {
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            id: '1', name: '提示流程', description: '', status: 'DRAFT',
            workType: 'BUG', isDefault: 0, entryStepId: null, version: 1,
            gmtCreate: '2026-07-01',
            steps: [
              { id: '10', sdlcId: '1', stepOrder: 1, name: '需求分析', kind: 'analysis', instructionMd: '理解需求', checklistJson: null, gatePolicyJson: null, required: true, timeoutSeconds: null, retryBudget: null },
            ],
          },
        });
      }),
    );

    const { container } = renderPage();
    expect(await screen.findByText('提示流程')).toBeInTheDocument();

    const editButton = container.querySelector('.ant-table-row button[aria-label="编辑步骤"]');
    fireEvent.click(editButton!);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByLabelText('超时（秒）')).toBeInTheDocument();
    expect(within(dialog).getByLabelText('重试预算')).toBeInTheDocument();
    expect(within(dialog).getAllByText('高级设置').length).toBeGreaterThan(0);
    expect(within(dialog).getByText('原始 JSON')).toBeInTheDocument();
  });

  it('opens enabled steps read-only and unlocks in place after disabling the flow', async () => {
    let status = 'ENABLED';
    let disableCalls = 0;
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({
        success: true, data: {
          id: '1', name: '已上线流程', status, steps: [{
            id: '10', sdlcId: '1', stepOrder: 1, name: '开发', kind: 'implementation',
            instructionMd: '完成开发', checklistJson: '["检查"]', gatePolicyJson: null,
            required: true, timeoutSeconds: null, retryBudget: null,
          }],
        },
      })),
      http.post('/api/sdlcs/1/disable', () => {
        disableCalls += 1;
        status = 'DISABLED';
        return HttpResponse.json({ success: true, data: null });
      }),
    );
    const { container } = renderPage();
    await screen.findByText('已上线流程');
    const editButton = container.querySelector('.ant-table-row button[aria-label="编辑步骤"]') as HTMLButtonElement;
    expect(editButton).not.toBeDisabled();
    fireEvent.click(editButton);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('已启用 · 只读')).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: '保存步骤' })).toBeDisabled();
    fireEvent.click(within(dialog).getByRole('button', { name: '禁用流程' }));
    fireEvent.click(screen.getByRole('button', { name: '禁用并继续编辑' }));
    await waitFor(() => expect(disableCalls).toBe(1));
    await waitFor(() => expect(within(dialog).getByRole('button', { name: '保存步骤' })).not.toBeDisabled());
    expect(within(dialog).queryByText('已启用 · 只读')).not.toBeInTheDocument();
    expect(within(dialog).getByLabelText('步骤名称')).toHaveValue('开发');
    expect(within(dialog).getByLabelText('步骤名称')).not.toBeDisabled();
  });

  it('allows read-only members to view steps without editing or disabling', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_ONLY');
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: {
        id: '1', name: '只读成员流程', status: 'DRAFT', steps: [{
          id: '10', sdlcId: '1', stepOrder: 1, name: '步骤', kind: 'analysis',
          instructionMd: '说明', checklistJson: '["检查"]', gatePolicyJson: null,
          required: true, timeoutSeconds: null, retryBudget: null,
        }],
      },
    })));
    const { container } = renderPage();
    await screen.findByText('只读成员流程');
    fireEvent.click(container.querySelector('.ant-table-row button[aria-label="编辑步骤"]')!);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('只读')).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: '保存步骤' })).toBeDisabled();
    expect(within(dialog).queryByRole('button', { name: '禁用流程' })).not.toBeInTheDocument();
  });

  it('treats an SDLC read-only domain as read-only inside the step editor', async () => {
    useAuthStore.getState().setReadOnlyDomains(['SDLC']);
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: {
        id: '1', name: '域只读流程', status: 'DRAFT', steps: [{
          id: '10', sdlcId: '1', stepOrder: 1, name: '步骤', kind: 'analysis',
          instructionMd: '说明', checklistJson: '["检查"]', gatePolicyJson: null,
          required: true, timeoutSeconds: null, retryBudget: null,
        }],
      },
    })));
    const { container } = renderPage();
    await screen.findByText('域只读流程');
    fireEvent.click(container.querySelector('.ant-table-row button[aria-label="编辑步骤"]')!);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('只读')).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: '保存步骤' })).toBeDisabled();
  });

  it('shows configured tags only for semantically non-empty checklist and policy JSON', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: {
        id: '1', name: '配置语义流程', status: 'DRAFT', steps: [
          { id: '10', sdlcId: '1', stepOrder: 1, name: '空配置', kind: 'analysis', instructionMd: '说明', checklistJson: '[]', gatePolicyJson: '{}', required: true, timeoutSeconds: null, retryBudget: null },
          { id: '11', sdlcId: '1', stepOrder: 2, name: '有配置', kind: 'test', instructionMd: '说明', checklistJson: '[{"id":"a","text":"t"}]', gatePolicyJson: '{"checklistRequired":true}', required: true, timeoutSeconds: null, retryBudget: null },
        ],
      },
    })));
    renderPage();
    await screen.findByText('配置语义流程');
    expect(screen.getAllByText('已配置')).toHaveLength(2);
    const rows = Array.from(document.querySelectorAll('.ant-table-row')) as HTMLElement[];
    expect(rows).toHaveLength(2);
    expect(within(rows[0]).queryByText('已配置')).not.toBeInTheDocument();
    expect(within(rows[0]).getAllByText('-').length).toBeGreaterThanOrEqual(2);
    expect(within(rows[1]).getAllByText('已配置')).toHaveLength(2);
  });

  it('creates a step through the editor modal with stepOrder and []/{} JSON', async () => {
    let savedBody: Record<string, unknown> | undefined;
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({ success: true, data: { id: '1', name: '新流程', status: 'DRAFT', steps: [] } })),
      http.post('/api/sdlcs/1/steps', async ({ request }) => {
        savedBody = await request.json() as Record<string, unknown>;
        return HttpResponse.json({ success: true, data: { id: '20' } });
      }),
    );
    renderPage();
    await screen.findByText('新流程');
    fireEvent.click(screen.getByRole('button', { name: /添加步骤/ }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByLabelText('步骤名称'), { target: { value: '新步骤' } });
    fireEvent.change(within(dialog).getByLabelText('执行说明'), { target: { value: '新说明' } });
    fireEvent.click(within(dialog).getByRole('button', { name: '保存步骤' }));
    await waitFor(() => expect(savedBody).toBeDefined());
    expect(savedBody).toEqual({
      stepOrder: 1, name: '新步骤', kind: 'analysis', required: true, instructionMd: '新说明',
      checklistJson: '[]', gatePolicyJson: '{}',
    });
  });
  it('keeps the step editor read-only and reports the error when disabling fails', async () => {
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({
        success: true, data: {
          id: '1', name: '禁用失败流程', status: 'ENABLED', steps: [{
            id: '10', sdlcId: '1', stepOrder: 1, name: '开发', kind: 'implementation',
            instructionMd: '完成开发', checklistJson: null, gatePolicyJson: null,
            required: true, timeoutSeconds: null, retryBudget: null,
          }],
        },
      })),
      http.post('/api/sdlcs/1/disable', () => HttpResponse.json(
        { success: false, code: '500', message: 'disable boom', traceId: null, data: null },
        { status: 400 },
      )),
    );
    const { container } = renderPage();
    await screen.findByText('禁用失败流程');
    fireEvent.click(container.querySelector('.ant-table-row button[aria-label="编辑步骤"]')!);
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: '禁用流程' }));
    fireEvent.click(screen.getByRole('button', { name: '禁用并继续编辑' }));
    expect(await screen.findByText('disable boom')).toBeInTheDocument();
    expect(within(dialog).getByText('已启用 · 只读')).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: '保存步骤' })).toBeDisabled();
  });

  it('closes the step editor from the cancel button', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: {
        id: '1', name: '取消流程', status: 'DRAFT', steps: [{
          id: '10', sdlcId: '1', stepOrder: 1, name: '步骤', kind: 'analysis',
          instructionMd: '说明', checklistJson: null, gatePolicyJson: null,
          required: true, timeoutSeconds: null, retryBudget: null,
        }],
      },
    })));
    const { container } = renderPage();
    await screen.findByText('取消流程');
    fireEvent.click(container.querySelector('.ant-table-row button[aria-label="编辑步骤"]')!);
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: '取消' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
  });

  it('confirms enable and disable actions from the sheet header', async () => {
    let status = 'DRAFT';
    let enableCalls = 0;
    let disableCalls = 0;
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({
        success: true, data: { id: '1', name: '启停流程', status, steps: [] },
      })),
      http.post('/api/sdlcs/1/enable', () => {
        enableCalls += 1;
        status = 'ENABLED';
        return HttpResponse.json({ success: true, data: { id: '1', name: '启停流程', status, steps: [] } });
      }),
      http.post('/api/sdlcs/1/disable', () => {
        disableCalls += 1;
        status = 'DISABLED';
        return HttpResponse.json({ success: true, data: null });
      }),
    );

    renderPage();
    await screen.findByText('启停流程');

    fireEvent.click(screen.getByRole('button', { name: /启\s*用/ }));
    expect(await screen.findByText('启用后步骤将不可编辑，确认启用？')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /OK|确\s*定/ }));
    await waitFor(() => expect(enableCalls).toBe(1));

    const disableButton = await screen.findByRole('button', { name: /禁\s*用/ });
    fireEvent.click(disableButton);
    expect(await screen.findByText('确认禁用该流程？')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /OK|确\s*定/ }));
    await waitFor(() => expect(disableCalls).toBe(1));
  });
});

it('keeps modal drafts and refreshes validation messages across locale switches', async () => {
  useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
  const id = '334208147726012416';
  const rawJson = '[{"id":"tests-pass","text":"<b>原文</b>"}]';
  let body: unknown;
  server.use(http.get(`/api/sdlcs/${id}`, () => HttpResponse.json({ success: true, data: {
    id, name: '<em>流程</em>', description: '原文说明', status: 'DRAFT', workType: 'TASK', version: 3,
    steps: [{ id: '334208147726012417', sdlcId: id, stepOrder: 1, name: '原步骤', kind: 'analysis', required: true, instructionMd: '执行原文', checklistJson: rawJson, gatePolicyJson: '{"requiredArtifacts":["原产物"]}', timeoutSeconds: 600, retryBudget: 2 }],
  } })), http.put(`/api/sdlcs/${id}/steps/334208147726012417`, async ({ request }) => { body = await request.json(); return HttpResponse.json({ success: true, data: {} }); }));
  render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><RouterProvider router={createMemoryRouter([{ path: '/sdlcs/:id', element: <SdlcDetailPage /> }], { initialEntries: [`/sdlcs/${id}`] })} /></QueryClientProvider>);
  await screen.findByText('<em>流程</em>');
  fireEvent.click(screen.getByRole('button', { name: /编辑信息/ }));
  fireEvent.change(screen.getByLabelText('名称'), { target: { value: '' } });
  await screen.findByText('请输入名称');
  fireEvent.click(screen.getByRole('button', { name: '编辑步骤' }));
  const dialog = await screen.findByRole('dialog');
  fireEvent.change(within(dialog).getByLabelText('步骤名称'), { target: { value: '' } });
  fireEvent.change(within(dialog).getByLabelText('执行说明'), { target: { value: '' } });
  fireEvent.change(within(dialog).getByLabelText('超时（秒）'), { target: { value: '' } });
  fireEvent.change(within(dialog).getByLabelText('重试预算'), { target: { value: '' } });
  fireEvent.click(within(dialog).getByRole('button', { name: '保存步骤' }));
  await screen.findByText('填写步骤名称');
  await act(async () => { await i18n.changeLanguage('en-US'); });
  expect(await screen.findByText('Enter a step name')).toBeInTheDocument();
  expect(screen.getByText('Enter a name')).toBeInTheDocument();
  expect(screen.getByText('Enter execution instructions')).toBeInTheDocument();
  expect(screen.queryByText('Select approvers or identity tags')).not.toBeInTheDocument();
  expect(screen.getByLabelText('Description')).toHaveValue('原文说明');
  expect(within(dialog).getByLabelText('Execution instructions')).toHaveValue('');
  expect(screen.getByLabelText('Step 1: 原步骤')).toBeInTheDocument();
  expect(screen.getByText('1 step')).toBeInTheDocument();
  expect(screen.getAllByText('Analysis')).toHaveLength(2);
  fireEvent.change(within(dialog).getByLabelText('Step name'), { target: { value: '<i>draft</i>' } });
  fireEvent.change(within(dialog).getByLabelText('Execution instructions'), { target: { value: '执行原文' } });
  fireEvent.click(within(dialog).getByRole('button', { name: 'Save step' }));
  await waitFor(() => expect(body).toEqual({
    name: '<i>draft</i>', kind: 'analysis', required: true, instructionMd: '执行原文',
    checklistJson: rawJson, gatePolicyJson: '{"requiredArtifacts":["原产物"]}', timeoutSeconds: null, retryBudget: null,
  }));
  await act(async () => { await i18n.changeLanguage('zh-CN'); });
});

it('uses the completion locale for a pending SDLC save', async () => {
  await i18n.changeLanguage('zh-CN');
  useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
  let finish!: () => void;
  const pending = new Promise<void>(resolve => { finish = resolve; });
  let started = false;
  const success = vi.spyOn(message, 'success').mockImplementation(() => undefined as never);
  server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({ success: true, data: { id: '1', name: '原名', status: 'DRAFT', steps: [] } })), http.put('/api/sdlcs/1', async () => { started = true; await pending; return HttpResponse.json({ success: true, data: {} }); }));
  renderPage();
  await screen.findByText('原名');
  fireEvent.click(screen.getByRole('button', { name: /编辑信息/ }));
  fireEvent.click(screen.getByRole('button', { name: /保\s*存/ }));
  await waitFor(() => expect(started).toBe(true));
  await act(async () => { await i18n.changeLanguage('en-US'); });
  finish();
  await waitFor(() => expect(success).toHaveBeenCalledWith('Saved'));
  success.mockRestore();
  await act(async () => { await i18n.changeLanguage('zh-CN'); });
});

afterEach(async () => { await i18n.changeLanguage('zh-CN'); });

it.each([
  ['zh-CN', '草稿', '需求', ['分析', '实现', '测试', '审查', '产物', '交接', '清理'], '共 8 个步骤'],
  ['en-US', 'Draft', 'Requirement', ['Analysis', 'Implementation', 'Test', 'Review', 'Artifact', 'Handoff', 'Cleanup'], '8 steps'],
])('renders every known kind and prototype-like unknown values in %s', async (locale, status, workType, kinds, count) => {
  await i18n.changeLanguage(locale);
  const codes = ['analysis', 'implementation', 'test', 'review', 'artifact', 'handoff', 'cleanup', 'constructor'];
  server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({ success: true, data: { id: '1', name: '原流程', workType: 'REQ', status: 'DRAFT', steps: codes.map((kind, i) => ({ id: String(i), stepOrder: i + 1, name: `raw-${i}`, kind, required: i !== 0, instructionMd: '原执行说明', timeoutSeconds: null, retryBudget: null })) } })));
  renderPage();
  await screen.findByText('原流程');
  // 状态 tag 在页头与「信息」面板各出现一次
  expect(screen.getAllByText(status)).toHaveLength(2);
  expect(screen.getByText(workType)).toBeInTheDocument();
  for (const kind of kinds) expect(screen.getByText(kind)).toBeInTheDocument();
  expect(screen.getByText('constructor')).toBeInTheDocument();
  expect(screen.getByText(count)).toBeInTheDocument();
  const first = screen.getByLabelText(locale === 'en-US' ? 'Step 1: raw-0' : '步骤 1: raw-0');
  fireEvent.mouseEnter(first);
  expect(await screen.findByText(locale === 'en-US' ? 'Timeout: Not configured' : '超时：未配置')).toBeInTheDocument();
  expect(screen.getByText(locale === 'en-US' ? 'Required: No' : '必需：否')).toBeInTheDocument();
});

it.each([[0, '0 steps'], [1, '1 step'], [3, '3 steps']])('renders a numeric overview plural with %s steps', async (count, expected) => {
  await i18n.changeLanguage('en-US');
  server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({ success: true, data: { id: '1', name: 'Raw', workType: 'constructor', status: 'constructor', steps: Array.from({ length: count as number }, (_, i) => ({ id: String(i), stepOrder: i + 1, name: `step-${i}` })) } })));
  renderPage();
  await screen.findByText('Raw');
  expect(screen.getByText(expected)).toBeInTheDocument();
  // constructor：页头状态 tag（未知值原样）+「信息」面板状态 + 表格类型列
  expect(screen.getAllByText('constructor')).toHaveLength(3);
});

it('refreshes modal labels when the locale changes', async () => {
  useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
  server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({ success: true, data: { id: '1', name: 'Raw', status: 'DRAFT', steps: [] } })));
  renderPage();
  await screen.findByText('Raw');
  fireEvent.click(screen.getByRole('button', { name: '添加步骤' }));
  const dialog = await screen.findByRole('dialog');
  expect(within(dialog).getAllByText('步骤规则').length).toBeGreaterThan(0);
  await act(async () => { await i18n.changeLanguage('en-US'); });
  expect(await within(dialog).findAllByText('Step rules')).not.toHaveLength(0);
  expect(within(dialog).getAllByText('Raw JSON').length).toBeGreaterThan(0);
  expect(within(dialog).getByLabelText('Step name')).toBeInTheDocument();
  expect(within(dialog).getByRole('button', { name: 'Close step editor' })).toBeInTheDocument();
  await act(async () => { await i18n.changeLanguage('zh-CN'); });
});

describe('SdlcDetailPage version history', () => {
  beforeEach(() => {
    useAuthStore.getState().clear();
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    server.use(http.get('/api/workspaces/current/members', () => HttpResponse.json({ success: true, data: [] })));
  });

  it('shows the content version and loads versions in the second tab', async () => {
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({
        success: true, data: { id: '1', name: 'E2E流程', status: 'ENABLED', contentVersionNo: 5, steps: [] },
      })),
      http.get('/api/sdlcs/1/versions', () => HttpResponse.json({
        success: true, code: '0', message: '', traceId: null,
        data: {
          list: [{
            id: 1005, versionNo: 5, changeType: 'UPDATE_STEP', changeSummary: '修改步骤「代码评审」',
            statusAtCapture: 'ENABLED', creatorId: 7, creatorName: 'yaofang',
            gmtCreate: '2026-12-07T10:00:00.000Z', current: true,
          }],
          total: 1, pageNum: 1, pageSize: 10,
        },
      })),
    );

    renderPage();
    expect(await screen.findByText('内容版本')).toBeInTheDocument();
    expect(screen.getByText('v5')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: '版本记录' }));

    expect(await screen.findByText('修改步骤「代码评审」')).toBeInTheDocument();
    expect(screen.getByText('当前')).toBeInTheDocument();
  });

  it('refreshes the flow detail and version list after rolling back from the versions tab', async () => {
    let flowCalls = 0;
    let versionCalls = 0;
    server.use(
      http.get('/api/sdlcs/1', () => {
        flowCalls += 1;
        return HttpResponse.json({
          success: true,
          data: { id: '1', name: 'E2E流程', status: 'ENABLED', contentVersionNo: flowCalls > 1 ? 6 : 5, steps: [] },
        });
      }),
      http.get('/api/sdlcs/1/versions', () => {
        versionCalls += 1;
        return HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            list: [
              {
                id: 1005, versionNo: 5, changeType: 'UPDATE_STEP', changeSummary: '修改步骤「代码评审」',
                statusAtCapture: 'ENABLED', creatorId: 7, creatorName: 'yaofang',
                gmtCreate: '2026-12-07T10:00:00.000Z', current: true,
              },
              {
                id: 1004, versionNo: 4, changeType: 'ADD_STEP', changeSummary: '新增步骤「编码实现」',
                statusAtCapture: 'ENABLED', creatorId: 7, creatorName: 'yaofang',
                gmtCreate: '2026-12-06T10:00:00.000Z', current: false,
              },
            ],
            total: 2, pageNum: 1, pageSize: 10,
          },
        });
      }),
      http.post('/api/sdlcs/1/rollback', () => HttpResponse.json({
        success: true,
        data: { id: '1', name: 'E2E流程', status: 'ENABLED', steps: [], contentVersionNo: 6 },
      })),
    );

    renderPage();
    expect(await screen.findByText('v5')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: '版本记录' }));
    expect(await screen.findByText('v4')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '回退' }));
    fireEvent.click(await screen.findByRole('button', { name: /OK|确\s*定/ }));

    expect(await screen.findByText('v6')).toBeInTheDocument();
    await waitFor(() => expect(flowCalls).toBeGreaterThanOrEqual(2));
    await waitFor(() => expect(versionCalls).toBeGreaterThanOrEqual(2));
  });

  it('falls back to a dash before any content version exists', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: { id: '1', name: '无版本流程', status: 'DRAFT', steps: [] },
    })));

    renderPage();
    await screen.findByText('无版本流程');
    const item = screen.getByText('内容版本').closest('.aw-desc-item');
    expect(item).not.toBeNull();
    expect(within(item as HTMLElement).getByText('-')).toBeInTheDocument();
  });

  it('renders a single sheet with navigation-only tabs and no duplicated versions title', async () => {
    let versionCalls = 0;
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({
        success: true, data: { id: '1', name: '单面页签流程', status: 'DRAFT', steps: [] },
      })),
      http.get('/api/sdlcs/1/versions', () => {
        versionCalls += 1;
        return HttpResponse.json({
          success: true, data: { list: [], total: 0, pageNum: 1, pageSize: 10 },
        });
      }),
    );

    const { container } = renderPage();
    await screen.findByText('单面页签流程');

    const sheet = container.querySelector('.aw-detail-canvas > .aw-sdlc-sheet');
    expect(sheet).not.toBeNull();
    expect(sheet!.querySelector('.aw-sdlc-head')).not.toBeNull();
    expect(sheet!.querySelector('.aw-sdlc-body')).not.toBeNull();
    expect(sheet!.querySelector('.aw-sdlc-head .aw-sdlc-tabs')).not.toBeNull();
    expect(container.querySelector('.aw-detail-head-card')).toBeNull();
    expect(container.querySelectorAll('.aw-sdlc-body .aw-card')).toHaveLength(0);
    expect(screen.getByRole('tab', { name: '流程配置' })).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByRole('tab', { name: '版本记录' })).toHaveAttribute('aria-selected', 'false');
    expect(versionCalls).toBe(0);
    expect(screen.getAllByText('版本记录')).toHaveLength(1);

    fireEvent.click(screen.getByRole('tab', { name: '版本记录' }));
    expect(await screen.findByTestId('sdlc-version-table')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole('tab', { name: '版本记录' })).toHaveAttribute('aria-selected', 'true'));
    expect(versionCalls).toBeGreaterThanOrEqual(1);
    // 版本记录文案只剩页签 label 一处；内容区无重复标题、无 aw-card
    expect(screen.getAllByText('版本记录')).toHaveLength(1);
    const body = container.querySelector('.aw-sdlc-body') as HTMLElement;
    expect(within(body).queryByText('版本记录')).toBeNull();
    expect(container.querySelectorAll('.aw-sdlc-body .aw-card')).toHaveLength(0);
    expect(within(body).getByRole('button', { name: /导\s*出/ })).toBeInTheDocument();
    const holder = container.querySelector('.ant-tabs-content-holder');
    expect(holder?.textContent ?? '').toBe('');
    expect(container.querySelectorAll('.aw-sdlc-body .ant-tabs-tabpane')).toHaveLength(0);
  });

  it('keeps visited tabs mounted so form drafts and version pagination survive tab switches', async () => {
    let versionCalls = 0;
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({
        success: true, data: { id: '1', name: '状态保持流程', status: 'DRAFT', steps: [] },
      })),
      http.get('/api/sdlcs/1/versions', ({ request }) => {
        versionCalls += 1;
        const page = Number(new URL(request.url).searchParams.get('page') ?? '1');
        const list = page === 2
          ? [{ id: 1001, versionNo: 1, changeType: 'CREATE', changeSource: 'MANUAL', changeSummary: '第二页版本', statusAtCapture: 'DRAFT', creatorId: 7, creatorName: 'owner', gmtCreate: '2026-12-01T10:00:00.000Z', current: false }]
          : [{ id: 1012, versionNo: 12, changeType: 'UPDATE_STEP', changeSource: 'MANUAL', changeSummary: '第一页版本', statusAtCapture: 'DRAFT', creatorId: 7, creatorName: 'owner', gmtCreate: '2026-12-12T10:00:00.000Z', current: true }];
        return HttpResponse.json({
          success: true, data: { list, total: 12, pageNum: page, pageSize: 10 },
        });
      }),
    );

    renderPage();
    await screen.findByText('状态保持流程');
    expect(versionCalls).toBe(0);

    fireEvent.click(screen.getByRole('button', { name: /编辑信息/ }));
    const nameInput = screen.getByLabelText('名称');
    fireEvent.change(nameInput, { target: { value: '未保存草稿' } });
    const configPane = nameInput.closest('.aw-sdlc-pane');

    fireEvent.click(screen.getByRole('tab', { name: '版本记录' }));
    expect(await screen.findByText('第一页版本')).toBeInTheDocument();
    expect(versionCalls).toBe(1);
    expect(configPane).toHaveAttribute('hidden');

    fireEvent.click(document.querySelector('.ant-pagination-item-2')!);
    expect(await screen.findByText('第二页版本')).toBeInTheDocument();
    expect(versionCalls).toBe(2);

    fireEvent.click(screen.getByRole('tab', { name: '流程配置' }));
    expect(configPane).not.toHaveAttribute('hidden');
    expect(screen.getByLabelText('名称')).toHaveValue('未保存草稿');
    expect(versionCalls).toBe(2);

    fireEvent.click(screen.getByRole('tab', { name: '版本记录' }));
    expect(await screen.findByText('第二页版本')).toBeInTheDocument();
    expect(document.querySelector('.ant-pagination-item-2')).toHaveClass('ant-pagination-item-active');
    expect(versionCalls).toBe(2);
  });
});

describe('SdlcDetailPage status confirmations', () => {
  beforeEach(() => {
    useAuthStore.getState().clear();
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    message.destroy();
  });

  afterEach(() => {
    message.destroy();
  });

  it('enables a draft flow after confirming the Popconfirm', async () => {
    let enableCalls = 0;
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({
        success: true, data: { id: '1', name: '待启用流程', status: 'DRAFT', steps: [] },
      })),
      http.post('/api/sdlcs/1/enable', () => {
        enableCalls += 1;
        return HttpResponse.json({
          success: true, data: { id: '1', name: '待启用流程', status: 'ENABLED', steps: [] },
        });
      }),
    );

    renderPage();
    expect(await screen.findByText('待启用流程')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /启\s*用/ }));
    expect(await screen.findByText('启用后步骤将不可编辑，确认启用？')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /OK|确\s*定/ }));

    await waitFor(() => expect(enableCalls).toBe(1));
  });

  it('disables an enabled flow after confirming the Popconfirm', async () => {
    let disableCalls = 0;
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({
        success: true, data: { id: '1', name: '已启用流程', status: 'ENABLED', steps: [] },
      })),
      http.post('/api/sdlcs/1/disable', () => {
        disableCalls += 1;
        return HttpResponse.json({ success: true, data: null });
      }),
    );

    renderPage();
    expect(await screen.findByText('已启用流程')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /禁\s*用/ }));
    expect(await screen.findByText('确认禁用该流程？')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /OK|确\s*定/ }));

    await waitFor(() => expect(disableCalls).toBe(1));
  });
});

describe('SdlcDetailPage mobile editor', () => {
  let scrollSpy = vi.fn();
  let savedScrollIntoView: typeof Element.prototype.scrollIntoView | undefined;
  let hadScrollIntoView = false;

  function MobileDetailShell({ children }: { children: ReactNode }) {
    const scrollRef = useRef<HTMLElement>(null);
    return (
      <MobileDetailFrame workspace={1} screen={detailScreen('/sdlcs/1')} scrollRef={scrollRef} header={<header>流程列表</header>}>
        <main ref={scrollRef}>{children}</main>
      </MobileDetailFrame>
    );
  }

  function renderMobilePage(initialEntries: string[] = ['/sdlcs/1']) {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const router = createMemoryRouter([
      { path: '/sdlcs/:id', element: <MobileDetailShell><SdlcDetailPage /></MobileDetailShell> },
      { path: '/sdlcs', element: <div>流程列表路由</div> },
    ], { initialEntries });
    const { container } = render(
      <DisplayModeProvider>
        <QueryClientProvider client={queryClient}>
          <RouterProvider router={router} />
        </QueryClientProvider>
      </DisplayModeProvider>,
    );
    return { router, container };
  }

  beforeEach(() => {
    vi.restoreAllMocks();
    useAuthStore.getState().clear();
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue('Mozilla/5.0 (iPhone) Mobile');
    hadScrollIntoView = 'scrollIntoView' in Element.prototype;
    savedScrollIntoView = Element.prototype.scrollIntoView;
    scrollSpy = vi.fn();
    Element.prototype.scrollIntoView = scrollSpy as unknown as typeof Element.prototype.scrollIntoView;
    message.destroy();
  });

  afterEach(() => {
    if (hadScrollIntoView && savedScrollIntoView) Element.prototype.scrollIntoView = savedScrollIntoView;
    else delete (Element.prototype as { scrollIntoView?: unknown }).scrollIntoView;
    message.destroy();
    vi.restoreAllMocks();
    window.localStorage.clear();
  });

  it('scrolls to the step editor from the mobile view steps button', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: { id: '1', name: '步骤滚动流程', status: 'DRAFT', steps: [] },
    })));

    renderMobilePage();
    expect(await screen.findByText('步骤滚动流程')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /查看步骤/ }));

    expect(scrollSpy).toHaveBeenCalledWith({ block: 'start' });
  });

  it('hides the tab bar while editing mobile info and cancels back to detail', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: { id: '1', name: '移动编辑流程', description: '原描述', status: 'DRAFT', workType: 'TASK', steps: [] },
    })));

    renderMobilePage();
    expect(await screen.findByText('移动编辑流程')).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: '流程配置' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /编辑信息/ }));

    expect(await screen.findByRole('button', { name: /保\s*存/ })).toBeInTheDocument();
    expect(await screen.findByText('编辑 SDLC 信息')).toBeInTheDocument();
    expect(screen.queryByRole('tab')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '取消' }));

    await waitFor(() => expect(screen.queryByRole('button', { name: /保\s*存/ })).not.toBeInTheDocument());
    expect(await screen.findByRole('button', { name: /编辑信息/ })).toBeInTheDocument();
  });

  it('submits the mobile info form through the mobile save button', async () => {
    let saved: Record<string, unknown> | undefined;
    const flow = { id: '1', name: '移动保存流程', description: '原描述', status: 'DRAFT', workType: 'TASK', steps: [] };
    server.use(
      http.get('/api/sdlcs/1', () => HttpResponse.json({ success: true, data: flow })),
      http.put('/api/sdlcs/1', async ({ request }) => {
        saved = await request.json() as Record<string, unknown>;
        return HttpResponse.json({ success: true, data: { ...flow, ...saved } });
      }),
    );

    renderMobilePage();
    expect(await screen.findByText('移动保存流程')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /编辑信息/ }));
    const nameInput = await screen.findByLabelText('名称');
    expect(nameInput).toHaveValue('移动保存流程');
    fireEvent.change(nameInput, { target: { value: '改名后流程' } });
    fireEvent.click(screen.getByRole('button', { name: /保\s*存/ }));

    await waitFor(() => expect(saved).toBeDefined());
    expect(saved).toMatchObject({ name: '改名后流程', description: '原描述', workType: 'TASK' });
  });

  it('cancels the mobile step modal from its cancel button', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: { id: '1', name: '步骤取消流程', status: 'DRAFT', steps: [] },
    })));

    renderMobilePage();
    expect(await screen.findByText('步骤取消流程')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /添加步骤/ }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: /Cancel|取\s*消/ }));

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
  });

  it('guards mobile back with the new step editor dirty state and discards once', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: {
        id: '1', name: '移动脏状态流程', status: 'DRAFT', steps: [{
          id: '10', sdlcId: '1', stepOrder: 1, name: '原步骤', kind: 'analysis',
          instructionMd: '说明', checklistJson: null, gatePolicyJson: null,
          required: true, timeoutSeconds: null, retryBudget: null,
        }],
      },
    })));

    const { router } = renderMobilePage(['/sdlcs', '/sdlcs/1']);
    await screen.findByText('移动脏状态流程');
    fireEvent.click(document.querySelector('.ant-table-row button[aria-label="编辑步骤"]')!);
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByLabelText('步骤名称'), { target: { value: '改了步骤名' } });

    await act(async () => { await router.navigate(-1); });
    expect(screen.getAllByText('放弃未保存的修改？')).toHaveLength(1);
    fireEvent.click(screen.getByRole('button', { name: '继续编辑' }));
    expect(router.state.location.pathname).toBe('/sdlcs/1');
    expect(within(dialog).getByLabelText('步骤名称')).toHaveValue('改了步骤名');

    await act(async () => { await router.navigate(-1); });
    fireEvent.click(await screen.findByRole('button', { name: '放弃修改' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/sdlcs'));
    expect(screen.queryByText('放弃未保存的修改？')).not.toBeInTheDocument();
  });

  it('closes a dirty mobile step editor after one discard confirmation', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: {
        id: '1', name: '单次确认流程', status: 'DRAFT', steps: [{
          id: '10', sdlcId: '1', stepOrder: 1, name: '原步骤', kind: 'analysis',
          instructionMd: '说明', checklistJson: null, gatePolicyJson: null,
          required: true, timeoutSeconds: null, retryBudget: null,
        }],
      },
    })));

    renderMobilePage();
    await screen.findByText('单次确认流程');
    fireEvent.click(document.querySelector('.ant-table-row button[aria-label="编辑步骤"]')!);
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByLabelText('步骤名称'), { target: { value: '改了步骤名' } });
    fireEvent.click(within(dialog).getByRole('button', { name: '取消' }));

    expect(screen.getAllByText('放弃未保存的修改？')).toHaveLength(1);
    fireEvent.click(screen.getByRole('button', { name: '放弃修改' }));

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(screen.queryByText('放弃未保存的修改？')).not.toBeInTheDocument();
  });

  it('keeps the mobile step editor viewable but read-only for members without write access', async () => {
    useAuthStore.getState().clear();
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_ONLY');
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: {
        id: '1', name: '只读流程', status: 'DRAFT', steps: [{
          id: '10', sdlcId: '1', stepOrder: 1, name: '只读步骤', kind: 'analysis',
          instructionMd: '说明', checklistJson: null, gatePolicyJson: null,
          required: true, timeoutSeconds: null, retryBudget: null,
        }],
      },
    })));

    renderMobilePage();
    await screen.findByText('只读流程');
    fireEvent.click(screen.getByRole('button', { name: /添加步骤/ }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    fireEvent.click(document.querySelector('.ant-table-row button[aria-label="编辑步骤"]')!);
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('只读')).toBeInTheDocument();
    expect(within(dialog).queryByRole('button', { name: '禁用流程' })).not.toBeInTheDocument();
    expect(within(dialog).getByLabelText('步骤名称')).toBeDisabled();
    expect(within(dialog).getByRole('button', { name: '保存步骤' })).toBeDisabled();
  });

  it('keeps the single-sheet structure on mobile and hides head, tabs and step sections while editing', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: { id: '1', name: '移动单面流程', description: '原描述', status: 'DRAFT', workType: 'TASK', steps: [] },
    })));

    const { container } = renderMobilePage();
    expect(await screen.findByText('移动单面流程')).toBeInTheDocument();
    expect(container.querySelector('.aw-detail-canvas > .aw-sdlc-sheet')).not.toBeNull();
    expect(container.querySelector('.aw-sdlc-head .aw-sdlc-tabs')).not.toBeNull();
    expect(screen.getByTestId('sdlc-step-overview-card')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /编辑信息/ }));

    expect(await screen.findByRole('button', { name: /保\s*存/ })).toBeInTheDocument();
    expect(container.querySelector('.aw-sdlc-head')).toBeNull();
    expect(screen.queryByRole('tab')).not.toBeInTheDocument();
    expect(screen.queryByTestId('sdlc-step-overview-card')).not.toBeInTheDocument();
    expect(container.querySelector('.aw-sdlc-body .aw-sdlc-section .aw-card-title')?.textContent).toBe('信息');

    fireEvent.click(screen.getByRole('button', { name: /取\s*消/ }));

    await waitFor(() => expect(container.querySelector('.aw-sdlc-head')).not.toBeNull());
    expect(screen.getByRole('tab', { name: '流程配置' })).toBeInTheDocument();
    expect(screen.getByTestId('sdlc-step-overview-card')).toBeInTheDocument();
    expect(container.querySelector('.aw-sdlc-editor-anchor')).not.toBeNull();
  });

  it('asks for confirmation before discarding dirty mobile info edits', async () => {
    server.use(http.get('/api/sdlcs/1', () => HttpResponse.json({
      success: true, data: { id: '1', name: '移动丢弃流程', description: '原描述', status: 'DRAFT', workType: 'TASK', steps: [] },
    })));

    renderMobilePage();
    expect(await screen.findByText('移动丢弃流程')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /编辑信息/ }));
    const nameInput = await screen.findByLabelText('名称');
    fireEvent.change(nameInput, { target: { value: '未保存改动' } });

    fireEvent.click(screen.getByRole('button', { name: /取\s*消/ }));
    expect((await screen.findAllByText('放弃未保存的修改？')).length).toBeGreaterThan(0);
    fireEvent.click(screen.getByRole('button', { name: '继续编辑' }));

    expect(await screen.findByRole('button', { name: /保\s*存/ })).toBeInTheDocument();
    expect(screen.getByLabelText('名称')).toHaveValue('未保存改动');

    fireEvent.click(screen.getByRole('button', { name: /取\s*消/ }));
    expect((await screen.findAllByText('放弃未保存的修改？')).length).toBeGreaterThan(0);
    fireEvent.click(screen.getByRole('button', { name: '放弃修改' }));

    await waitFor(() => expect(screen.queryByRole('button', { name: /保\s*存/ })).not.toBeInTheDocument());
    expect(await screen.findByRole('button', { name: /编辑信息/ })).toBeInTheDocument();
  });
});
