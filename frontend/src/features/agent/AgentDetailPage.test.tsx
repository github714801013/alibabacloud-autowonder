import { afterEach, beforeEach, describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, act, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { http, HttpResponse } from 'msw';
import { server } from '@/test/mocks/server';
import { AgentDetailPage } from './AgentDetailPage';
import { useAuthStore } from '@/shared/auth/store';
import { DisplayModeProvider } from '@/shared/layout/DisplayModeProvider';
import { message } from 'antd';

function ok(data: unknown) {
  return HttpResponse.json({ success: true, code: '0', message: '', traceId: null, data });
}

const WORKITEM_FIXTURES = [
  { id: 100, workType: 'REQ', title: '登录页改版', contentMd: '', templateId: null, statusNodeId: 1, statusName: '开发中', statusCategory: 'IN_PROGRESS', sdlcId: 1, sdlcName: '前端标准流', assigneeType: 'AGENT', assigneeRef: 1, assigneeName: 'Alpha', priority: 2, version: 0, gmtCreate: '2026-07-10', gmtModified: '2026-07-10' },
  { id: 101, workType: 'BUG', title: '下拉框错位', contentMd: '', templateId: null, statusNodeId: 2, statusName: '待决策', statusCategory: 'PENDING_DECISION', sdlcId: 2, sdlcName: 'Bug修复流', assigneeType: 'AGENT', assigneeRef: 1, assigneeName: 'Alpha', priority: 1, version: 0, gmtCreate: '2026-07-11', gmtModified: '2026-07-11' },
  { id: 102, workType: 'TASK', title: '埋点接入', contentMd: '', templateId: null, statusNodeId: 3, statusName: '已发布', statusCategory: 'DONE', sdlcId: 1, sdlcName: '前端标准流', assigneeType: 'AGENT', assigneeRef: 1, assigneeName: 'Alpha', priority: 3, version: 0, gmtCreate: '2026-07-08', gmtModified: '2026-07-08' },
];

/** 任务列表 Tab 走服务端分页（page/size/statusCategory 下推），按查询参数返回对应子集。 */
function mockWorkitemsEndpoint(list = WORKITEM_FIXTURES) {
  server.use(
    http.get('/api/workitems', ({ request }) => {
      const url = new URL(request.url);
      const category = url.searchParams.get('statusCategory');
      const page = Number(url.searchParams.get('page') ?? '1');
      const size = Number(url.searchParams.get('size') ?? '20');
      const filtered = category ? list.filter(w => w.statusCategory === category) : list;
      return ok({
        list: filtered.slice((page - 1) * size, page * size),
        total: filtered.length,
        pageNum: page,
        pageSize: size,
      });
    }),
  );
}

function versionsPage(rows: unknown[], request: Request) {
  const url = new URL(request.url);
  const page = Number(url.searchParams.get('page') ?? '1');
  const size = Number(url.searchParams.get('size') ?? '10');
  return ok({
    list: rows.slice((page - 1) * size, page * size),
    total: rows.length,
    pageNum: page,
    pageSize: size,
  });
}

function makeVersionRows(count: number) {
  return Array.from({ length: count }, (_, index) => {
    const versionNo = count - index;
    return {
      id: 1000 + versionNo,
      versionNo,
      status: versionNo === count ? 'ONLINE' : 'APPROVED',
      roleName: `Role v${versionNo}`,
      roleCode: `ROLE_${versionNo}`,
      gmtCreate: '2026-07-01',
    };
  });
}

function mockAgent(overrides: Record<string, unknown> = {}) {
  server.use(
    http.get('/api/agents/1', () =>
      ok({ id: 1, name: 'Alpha', avatarUrl: null, status: 'ONLINE', onlineVersionId: 5, onlineVersionNo: 2, editingVersionId: null, latestVersionNo: 2, version: 1, gmtCreate: '2026-07-01', ...overrides }),
    ),
    http.get('/api/agents/1/versions', ({ request }) =>
      versionsPage([{ id: 10, versionNo: 2, status: 'ONLINE', roleName: 'Frontend Dev', gmtCreate: '2026-07-01' }], request),
    ),
    http.get('/api/agents/1/versions/2', () =>
      ok({
        id: 10, agentId: 1, versionNo: 2, status: 'ONLINE', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
        businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, evolutionMode: null,
        reviewerId: null, reviewComment: null, reviewedAt: null, version: 1, gmtCreate: '2026-07-01',
        repoPerms: [], skills: [], memoryRefs: [], environmentVariables: [],
      }),
    ),
    http.get('/api/agents/1/memories', () =>
      ok([{ memoryId: 900, source: 'DIRECT' }, { memoryId: 901, source: 'DIRECT' }]),
    ),
  );
  mockWorkitemsEndpoint();
}

function renderPage() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return {
    queryClient,
    ...render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={['/agents/1']}>
          <Routes>
            <Route path="/agents/:id" element={<AgentDetailPage />} />
            <Route path="/agents/:id/edit" element={<div>编辑数字员工路由</div>} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    ),
  };
}

describe('AgentDetailPage', () => {
  beforeEach(() => {
    useAuthStore.getState().clear();
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
  });

  it('renders header name, status and version', async () => {
    mockAgent();
    renderPage();
    expect(await screen.findByText('Alpha')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /编辑配置/ })).toBeInTheDocument();
    expect(screen.getAllByText(/v2/).length).toBeGreaterThanOrEqual(1);
  });

  it('keeps the error page when the first load already fails with 502', async () => {
    mockAgent();
    server.use(http.get('/api/agents/1', () => HttpResponse.json(
      { success: false, code: '502', message: 'Bad Gateway', traceId: null }, { status: 502 },
    )));
    renderPage();

    expect(await screen.findByText('加载失败')).toBeInTheDocument();
  });

  // 需求：502 后台刷新失败不能把已加载的页面整页换成错误页。
  it('keeps the loaded agent when a background refresh fails with 502', async () => {
    mockAgent();
    const { queryClient } = renderPage();
    expect(await screen.findByText('Alpha')).toBeInTheDocument();

    server.use(http.get('/api/agents/1', () => HttpResponse.json(
      { success: false, code: '502', message: 'Bad Gateway', traceId: null }, { status: 502 },
    )));
    void queryClient.invalidateQueries({ queryKey: ['agent', 1, 'detail'] });

    await waitFor(() => expect(
      queryClient.getQueryCache().findAll({ queryKey: ['agent', 1, 'detail'] })[0]?.state.status,
    ).toBe('error'));
    expect(screen.getByText('Alpha')).toBeInTheDocument();
    expect(screen.queryByText('加载失败')).not.toBeInTheDocument();
  });

  it('shows current release identity and stable official capability names', async () => {
    mockAgent({ kind: 'PLATFORM', businessBackground: 'legacy soul', responsibilities: 'legacy agent',
      officialConfiguration: { responsibilities: 'current official agent', businessBackground: 'current official soul',
        fingerprint: 'release', capabilities: [{ id: 'official:workitem', name: 'workitem-operator', type: 'SKILL' }] } });
    renderPage();
    expect(await screen.findByText('current official agent')).toBeInTheDocument();
    expect(screen.getByText('current official soul')).toBeInTheDocument();
    expect(screen.getByText('workitem-operator')).toBeInTheDocument();
    expect(screen.queryByText('legacy agent')).not.toBeInTheDocument();
  });

  it('renders business background and responsibilities from agent detail', async () => {
    mockAgent({
      roleName: '项目管理员',
      roleCode: 'PROJECT_MANAGER',
      businessBackground: '负责在钉钉群里作为项目接口人参与沟通。',
      responsibilities: '推动工单流转、任务指派和进度汇报，不直接开发代码。',
    });

    renderPage();

    expect(await screen.findByText('SOUL.md')).toBeInTheDocument();
    expect(screen.getByText('负责在钉钉群里作为项目接口人参与沟通。')).toBeInTheDocument();
    expect(screen.getByText('AGENT.md')).toBeInTheDocument();
    expect(screen.getByText('推动工单流转、任务指派和进度汇报，不直接开发代码。')).toBeInTheDocument();
  });

  it('stacks full-width identity documents in SOUL/AGENT order and preserves rich Markdown', async () => {
    mockAgent({
      businessBackground: '# Soul heading\n\n- Context item\n\n[Reference](https://example.com/guide)\n\n```text\nsoul code\n```',
      responsibilities: '## Agent heading\n\n| Task | Owner |\n| --- | --- |\n| Review | Agent |\n\n**Complete responsibility**',
    });
    renderPage();
    const soul = (await screen.findByText('SOUL.md')).parentElement as HTMLElement;
    const agentDoc = screen.getByText('AGENT.md').parentElement as HTMLElement;
    expect(soul.parentElement).toBe(agentDoc.parentElement);
    expect(soul.parentElement?.classList.contains('aw-agent-sec')).toBe(true);
    expect(soul).toHaveStyle({ width: '100%', minWidth: 0 });
    expect(agentDoc).toHaveStyle({ width: '100%', minWidth: 0 });
    expect(soul.nextElementSibling).toBe(agentDoc);
    expect(within(soul).getByRole('heading', { name: 'Soul heading', level: 1 })).toBeInTheDocument();
    expect(within(soul).getByRole('listitem')).toHaveTextContent('Context item');
    expect(within(soul).getByRole('link', { name: 'Reference' })).toHaveAttribute('href', 'https://example.com/guide');
    expect(within(soul).getByText('soul code').closest('pre')).not.toBeNull();
    expect(within(agentDoc).getByRole('table')).toHaveTextContent('Review');
    expect(within(agentDoc).getByText('Complete responsibility').tagName).toBe('STRONG');
  });

  it('does not replace empty official documents with legacy content', async () => {
    mockAgent({
      kind: 'PLATFORM', businessBackground: 'Legacy soul', responsibilities: 'Legacy agent',
      officialConfiguration: { businessBackground: '', responsibilities: '', fingerprint: 'release', capabilities: [] },
    });
    renderPage();
    const soul = (await screen.findByText('SOUL.md')).parentElement as HTMLElement;
    const agentDoc = screen.getByText('AGENT.md').parentElement as HTMLElement;
    expect(within(soul).getByText('暂未配置')).toBeInTheDocument();
    expect(within(agentDoc).getByText('暂未配置')).toBeInTheDocument();
    expect(screen.queryByText('Legacy soul')).not.toBeInTheDocument();
    expect(screen.queryByText('Legacy agent')).not.toBeInTheDocument();
  });

  it('keeps draft-agent document content from agent detail rather than version bindings', async () => {
    mockAgent({ status: 'DRAFT', onlineVersionId: null, onlineVersionNo: null, businessBackground: '# Draft soul', responsibilities: '- Draft duty' });
    renderPage();
    const soul = (await screen.findByText('SOUL.md')).parentElement as HTMLElement;
    const agentDoc = screen.getByText('AGENT.md').parentElement as HTMLElement;
    expect(within(soul).getByRole('heading', { name: 'Draft soul' })).toBeInTheDocument();
    expect(within(agentDoc).getByRole('listitem')).toHaveTextContent('Draft duty');
    expect(screen.getByText('数字员工尚未提交审核')).toBeInTheDocument();
  });

  it('guides draft agents to edit configuration and submit for review', async () => {
    mockAgent({ status: 'DRAFT' });
    renderPage();

    expect(await screen.findByText('数字员工尚未提交审核')).toBeInTheDocument();
    expect(screen.getByText('请先编辑配置，完成 SOUL.md 和 AGENT.md 后提交审核。')).toBeInTheDocument();
  });

  it('does not show draft guidance for a non-draft agent', async () => {
    mockAgent({ status: 'ONLINE' });
    renderPage();

    await screen.findByText('Alpha');
    expect(screen.queryByText('数字员工尚未提交审核')).not.toBeInTheDocument();
  });

  it('computes four business stats in the borderless strip with labels above values and keeps the warning tone', async () => {
    mockAgent();
    const { container } = renderPage();
    await screen.findByText('记忆数');
    const stats = [...container.querySelectorAll('.aw-agent-stats .aw-agent-stat')];
    expect(stats).toHaveLength(4);
    expect(stats.map(stat => stat.querySelector('.aw-agent-stat-k')?.textContent))
      .toEqual(['执行中', '待决策', '已完成', '记忆数']);
    await waitFor(() => expect(stats.map(stat => stat.querySelector('.aw-agent-stat-v')?.textContent))
      .toEqual(['1', '1', '1', '2']));
    for (const stat of stats) {
      expect(stat.firstElementChild).toHaveClass('aw-agent-stat-k');
      expect(stat.children[1]).toHaveClass('aw-agent-stat-v');
    }
    expect(stats[1].querySelector('.aw-agent-stat-v')).toHaveClass('aw-agent-stat-v--warn');
    expect(container.querySelector('.aw-stat-card')).toBeNull();
  });

  it('renders task list rows and filters by status', async () => {
    mockAgent();
    renderPage();
    expect(await screen.findByText('登录页改版')).toBeInTheDocument();
    expect(screen.getByText('下拉框错位')).toBeInTheDocument();
    // 筛选已下推服务端：切换后需等新查询返回
    fireEvent.click(await screen.findByText(/待决策 1/));
    expect(await screen.findByText('下拉框错位')).toBeInTheDocument();
    expect(screen.queryByText('登录页改版')).not.toBeInTheDocument();
  });

  it('switches to 版本记录 tab', async () => {
    mockAgent();
    renderPage();
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('tab', { name: /版本记录/ }));
    expect(await screen.findByText('Frontend Dev')).toBeInTheDocument();
  });

  it('shows empty state when no workitems', async () => {
    server.use(
      http.get('/api/agents/1', () => ok({ id: 1, name: 'Alpha', avatarUrl: null, status: 'ONLINE', onlineVersionId: 5, onlineVersionNo: 2, editingVersionId: null, latestVersionNo: 2, version: 1, gmtCreate: '2026-07-01' })),
      http.get('/api/agents/1/versions', ({ request }) => versionsPage([], request)),
      http.get('/api/agents/1/versions/2', () =>
        ok({ id: 10, agentId: 1, versionNo: 2, status: 'ONLINE', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV', businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, evolutionMode: null, reviewerId: null, reviewComment: null, reviewedAt: null, version: 1, gmtCreate: '2026-07-01', repoPerms: [], skills: [], memoryRefs: [], environmentVariables: [] })),
      http.get('/api/agents/1/memories', () => ok([])),
      http.get('/api/workitems', () => ok({ list: [], total: 0, pageNum: 1, pageSize: 100 })),
    );
    renderPage();
    expect(await screen.findByText('该员工暂无关联工单')).toBeInTheDocument();
  });

  it('shows persistent rollback feedback after confirming rollback', async () => {
    mockAgent();
    server.use(
      http.post('/api/agents/1/rollback', async ({ request }) => {
        const body = await request.json() as Record<string, unknown>;
        expect(body.versionNo).toBe(2);
        return ok({ id: 1, name: 'Alpha', avatarUrl: null, status: 'ONLINE', onlineVersionId: 5, editingVersionId: 12, latestVersionNo: 2, version: 2, gmtCreate: '2026-07-01' });
      }),
    );

    renderPage();
    await screen.findByText('Alpha');
    await userEvent.click(screen.getByRole('tab', { name: /版本记录/ }));
    await userEvent.click(await screen.findByRole('button', { name: /回退/ }));
    await userEvent.click(await screen.findByRole('button', { name: /确定回退/ }));

    expect(await screen.findByText(/已回退到 v2/)).toBeInTheDocument();
    expect(screen.getByText(/当前草稿可继续编辑或重新提交审核/)).toBeInTheDocument();
  });

  it('shows 404 for invalid id', async () => {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={['/agents/abc']}>
          <Routes><Route path="/agents/:id" element={<AgentDetailPage />} /></Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );
    expect(await screen.findByText('无效的 ID')).toBeInTheDocument();
  });

  it('hides delete button for online agent and shows offline instead', async () => {
    mockAgent();
    renderPage();
    await screen.findByText('Alpha');
    expect(screen.queryByRole('button', { name: /删除/ })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /下线/ })).toBeInTheDocument();
  });

  it('shows online button for an offline agent and re-activates it', async () => {
    mockAgent({ status: 'OFFLINE', onlineVersionId: null, onlineVersionNo: null });
    server.use(
      http.post('/api/agents/1/online', () =>
        ok({ id: 1, name: 'Alpha', avatarUrl: null, status: 'ONLINE', onlineVersionId: 5, onlineVersionNo: 2, editingVersionId: null, latestVersionNo: 2, version: 2, gmtCreate: '2026-07-01' }),
      ),
    );
    renderPage();
    await screen.findByText('Alpha');
    await userEvent.click(screen.getByRole('button', { name: /上线/ }));
    await userEvent.click(await screen.findByRole('button', { name: /确定上线/ }));
    expect(await screen.findByText('已上线')).toBeInTheDocument();
  });

  it('still shows delete button for an offline agent alongside online', async () => {
    mockAgent({ status: 'OFFLINE', onlineVersionId: null, onlineVersionNo: null });
    renderPage();
    await screen.findByText('Alpha');
    expect(screen.getByRole('button', { name: /上线/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /删除/ })).toBeInTheDocument();
  });

  it('deletes a non-online agent and navigates to the list', async () => {
    mockAgent({ status: 'DRAFT', onlineVersionId: null, onlineVersionNo: null });
    const deleteCalls: number[] = [];
    server.use(
      http.delete('/api/agents/1', () => { deleteCalls.push(1); return ok(null); }),
    );
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={['/agents/1']}>
          <Routes>
            <Route path="/agents" element={<div>数字员工列表</div>} />
            <Route path="/agents/:id" element={<AgentDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );
    await screen.findByText('Alpha');
    await userEvent.click(screen.getByRole('button', { name: /删除/ }));
    await userEvent.click(await screen.findByRole('button', { name: /确定删除/ }));
    expect(await screen.findByText('数字员工列表')).toBeInTheDocument();
    expect(deleteCalls).toHaveLength(1);
  });

  it('keeps delete visible but does not open confirmation for a read-only member', async () => {
    const error = vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_ONLY');
    mockAgent({ status: 'DRAFT', onlineVersionId: null, onlineVersionNo: null });

    renderPage();
    await userEvent.click(await screen.findByRole('button', { name: /删除/ }));

    await waitFor(() => {
      expect(error).toHaveBeenCalledWith('当前为只读权限，删除数字员工需要读写权限');
    });
    expect(screen.queryByText('确定删除该数字员工？删除后不可恢复。')).not.toBeInTheDocument();
  });

  it('hides delete and offline actions for platform agents and shows the platform badge', async () => {
    mockAgent({ kind: 'PLATFORM', name: 'Chief of Staff', status: 'ONLINE' });

    renderPage();

    expect(await screen.findByText('Chief of Staff')).toBeInTheDocument();
    expect(screen.getByText('平台')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /下线/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /删除/ })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /编辑配置/ })).toBeInTheDocument();
    expect(screen.getByText(/无需配置平台智能体的仓库配置/)).toBeInTheDocument();
    expect(screen.getByText(/其默认拥有平台所有的仓库的读取权限，进行平台智能的管理。/)).toBeInTheDocument();
  });

  it('shows named identity attributes with the sdlc workflow link and evolution mode', async () => {
    mockAgent({ roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV', sdlcId: 7, evolutionMode: 'AUTO_PROPOSAL' });
    server.use(
      http.get('/api/sdlcs/7', () =>
        ok({ id: 7, name: '标准需求开发流程', description: '', workType: null, status: 'ENABLED', isDefault: 0, entryStepId: null, version: 1 })),
    );

    renderPage();

    const attributes = await screen.findByTestId('agent-attributes');
    expect(within(attributes).getByText('角色名称')).toBeInTheDocument();
    expect(within(attributes).getByText('前端开发工程师')).toBeInTheDocument();
    expect(within(attributes).getByText('角色码')).toBeInTheDocument();
    expect(within(attributes).getByText('FRONTEND_DEV')).toBeInTheDocument();
    expect(within(attributes).getByText('自进化模式')).toBeInTheDocument();
    expect(within(attributes).getByText('自动生成候选')).toBeInTheDocument();
    expect(within(attributes).getByText('SDLC流程')).toBeInTheDocument();
    const sdlcLink = await within(attributes).findByRole('link', { name: '标准需求开发流程' });
    expect(sdlcLink).toHaveAttribute('href', '/sdlcs/7');
    expect(within(attributes).getByText('执行器')).toBeInTheDocument();
  });

  it('places the named attributes above SOUL.md and AGENT.md with sdlc and executor adjacent', async () => {
    mockAgent({ roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV', sdlcId: 7, executorOnlineCount: 1, executorTotalCount: 3 });
    server.use(
      http.get('/api/sdlcs/7', () =>
        ok({ id: 7, name: '标准需求开发流程', description: '', workType: null, status: 'ENABLED', isDefault: 0, entryStepId: null, version: 1 })),
    );

    renderPage();

    const attributes = await screen.findByTestId('agent-attributes');
    const soulHeading = screen.getByText('SOUL.md');
    // 属性区在文档正文之前：compareDocumentPosition 返回 DOCUMENT_POSITION_FOLLOWING。
    expect(attributes.compareDocumentPosition(soulHeading) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    const labels = within(attributes).getAllByText(/^(角色名称|角色码|自进化模式|SDLC流程|执行器)$/).map(node => node.textContent);
    expect(labels).toEqual(['角色名称', '角色码', '自进化模式', 'SDLC流程', '执行器']);
  });

  it('links the executor attribute to the scoped executor list only when executors exist', async () => {
    mockAgent({ executorOnlineCount: 1, executorTotalCount: 3 });
    renderPage();

    const attributes = await screen.findByTestId('agent-attributes');
    const link = await within(attributes).findByRole('link', { name: '1/3 在线' });
    expect(link).toHaveAttribute('href', '/executors?agentId=1&view=agent');
  });

  it('shows zero online within a non-zero executor total when the online count is missing', async () => {
    mockAgent({ executorOnlineCount: null, executorTotalCount: 2 });
    renderPage();

    const attributes = await screen.findByTestId('agent-attributes');
    const link = await within(attributes).findByRole('link', { name: '0/2 在线' });
    expect(link).toHaveAttribute('href', '/executors?agentId=1&view=agent');
  });

  it('renders a zero executor count without a link', async () => {
    mockAgent({ executorOnlineCount: 0, executorTotalCount: 0 });
    renderPage();

    const attributes = await screen.findByTestId('agent-attributes');
    expect(await within(attributes).findByText('0 台执行器')).toBeInTheDocument();
    expect(within(attributes).queryByRole('link')).not.toBeInTheDocument();
  });

  it('keeps an unknown executor count unknown instead of faking zero', async () => {
    mockAgent({ executorOnlineCount: undefined, executorTotalCount: undefined });
    renderPage();

    const attributes = await screen.findByTestId('agent-attributes');
    expect(await within(attributes).findByText('暂无信息')).toBeInTheDocument();
    expect(within(attributes).queryByText('0 台执行器')).not.toBeInTheDocument();
    expect(within(attributes).queryByRole('link')).not.toBeInTheDocument();
  });

  it('falls back to the sdlc id while keeping the link when the name is unavailable', async () => {
    mockAgent({ roleName: 'Frontend Dev', sdlcId: 7 });
    // 名称接口挂掉时退回 #id 展示，而不是空白
    server.use(
      http.get('/api/sdlcs/7', () => HttpResponse.json({ success: false, code: '500', message: 'boom' }, { status: 500 })),
    );

    renderPage();

    const attributes = await screen.findByTestId('agent-attributes');
    expect(await within(attributes).findByRole('link', { name: '#7' })).toHaveAttribute('href', '/sdlcs/7');
  });

  it('falls back to unbound when the sdlc binding is missing', async () => {
    mockAgent();

    renderPage();

    const attributes = await screen.findByTestId('agent-attributes');
    expect(await within(attributes).findByText('未绑定')).toBeInTheDocument();
    expect(within(attributes).queryByRole('link')).not.toBeInTheDocument();
    expect(within(attributes).getByText('未设置')).toBeInTheDocument();
  });

  it('shows repo permissions, skills and environment variables from the online version', async () => {
    mockAgent({
      environmentVariables: [{ id: 1, name: 'API_KEY', description: '接口凭证', value: '**' }],
      squadNames: ['交付小队'],
      executorOnlineCount: 2,
      executorTotalCount: 3,
    });
    server.use(
      http.get('/api/agents/1/versions/2', () =>
        ok({
          id: 10, agentId: 1, versionNo: 2, status: 'ONLINE', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 1, gmtCreate: '2026-07-01',
          repoPerms: [
            { repoId: 30, repoName: 'frontend-app', permLevel: 'WRITE', allowedBranchPatterns: ['feature/*'] },
            { repoId: 31, repoName: 'shared-lib', permLevel: 'READ', allowedBranchPatterns: [] },
          ],
          skills: [{ skillId: 40, skillName: '代码评审' }],
          memoryRefs: [], environmentVariables: [],
        })),
    );

    renderPage();

    expect(await screen.findByText('交付小队')).toBeInTheDocument();
    expect(screen.getByText(/2\/3 在线/)).toBeInTheDocument();
    // 仓库/能力/环境变量合并在「配置」Tab 内平铺为三个分区，分区标题带数量
    fireEvent.click(await screen.findByRole('tab', { name: '配置' }));
    expect(await screen.findByText('frontend-app')).toBeInTheDocument();
    expect(screen.getByText('feature/*')).toBeInTheDocument();
    expect(screen.getByText('不限制')).toBeInTheDocument();
    expect(screen.getByText('代码评审')).toBeInTheDocument();
    expect(screen.getByText('API_KEY')).toBeInTheDocument();
    expect(screen.getByText('接口凭证')).toBeInTheDocument();
    const sectionCount = (sec: string) => document.querySelector(`[data-sec="${sec}"] .aw-agent-sec-count`)?.textContent;
    expect(sectionCount('repo')).toBe('2');
    expect(sectionCount('capability')).toBe('1');
    expect(sectionCount('env')).toBe('1');
  });

  it('marks draft-pending environment bindings and warns before publishing', async () => {
    mockAgent({
      environmentVariables: [{ id: 1, name: 'API_KEY', description: '接口凭证', value: '**' }],
      hasDraft: true,
      draftVersionNo: 3,
      latestVersionNo: 3,
    });
    server.use(
      http.get('/api/agents/1/versions/3', () =>
        ok({
          id: 13, agentId: 1, versionNo: 3, status: 'DRAFT', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 0, gmtCreate: '2026-07-02',
          repoPerms: [], skills: [], memoryRefs: [],
          environmentVariables: [
            { id: 1, name: 'API_KEY', description: '接口凭证', value: '**' },
            { id: 2, name: 'NEW_TOKEN', description: '待发布凭证', value: '**' },
          ],
        })),
    );

    renderPage();
    fireEvent.click(await screen.findByRole('tab', { name: '配置' }));

    const envCard = document.querySelector('[data-sec="env"]') as HTMLElement;
    expect(await within(envCard).findByText('NEW_TOKEN')).toBeInTheDocument();
    expect(within(envCard).getByText('API_KEY')).toBeInTheDocument();
    expect(within(envCard).getByText('待发布')).toBeInTheDocument();
    expect(within(envCard).getByText('已发布')).toBeInTheDocument();
    expect(within(envCard).getByText('存在未发布的环境变量绑定变更')).toBeInTheDocument();
    expect(envCard.querySelector('.aw-agent-sec-count')?.textContent).toBe('2');
  });

  it('navigates to the edit page from the unpublished-binding warning', async () => {
    mockAgent({
      environmentVariables: [{ id: 1, name: 'API_KEY', description: '接口凭证', value: '**' }],
      hasDraft: true,
      draftVersionNo: 3,
      latestVersionNo: 3,
    });
    server.use(
      http.get('/api/agents/1/versions/3', () =>
        ok({
          id: 13, agentId: 1, versionNo: 3, status: 'DRAFT', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 0, gmtCreate: '2026-07-02',
          repoPerms: [], skills: [], memoryRefs: [],
          environmentVariables: [
            { id: 1, name: 'API_KEY', description: '接口凭证', value: '**' },
            { id: 2, name: 'NEW_TOKEN', description: '待发布凭证', value: '**' },
          ],
        })),
    );

    renderPage();
    fireEvent.click(await screen.findByRole('tab', { name: '配置' }));
    const envCard = document.querySelector('[data-sec="env"]') as HTMLElement;
    await userEvent.click(await within(envCard).findByRole('button', { name: '编辑草稿' }));

    expect(await screen.findByText('编辑数字员工路由')).toBeInTheDocument();
  });

  it('keeps the unpublished-binding edit entry read-only for read-only members', async () => {
    const error = vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_ONLY');
    mockAgent({
      environmentVariables: [{ id: 1, name: 'API_KEY', description: '接口凭证', value: '**' }],
      hasDraft: true,
      draftVersionNo: 3,
      latestVersionNo: 3,
    });
    server.use(
      http.get('/api/agents/1/versions/3', () =>
        ok({
          id: 13, agentId: 1, versionNo: 3, status: 'DRAFT', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 0, gmtCreate: '2026-07-02',
          repoPerms: [], skills: [], memoryRefs: [],
          environmentVariables: [
            { id: 1, name: 'API_KEY', description: '接口凭证', value: '**' },
            { id: 2, name: 'NEW_TOKEN', description: '待发布凭证', value: '**' },
          ],
        })),
    );

    renderPage();
    fireEvent.click(await screen.findByRole('tab', { name: '配置' }));
    const envCard = document.querySelector('[data-sec="env"]') as HTMLElement;
    await userEvent.click(await within(envCard).findByRole('button', { name: '编辑草稿' }));

    await waitFor(() => {
      expect(error).toHaveBeenCalledWith('当前为只读权限，编辑数字员工需要读写权限');
    });
    expect(screen.queryByText('编辑数字员工路由')).not.toBeInTheDocument();
  });

  it('treats every environment binding as pending for an agent that was never published', async () => {
    mockAgent({
      status: 'DRAFT',
      onlineVersionId: null,
      hasDraft: true,
      draftVersionNo: 1,
      latestVersionNo: 1,
      environmentVariables: [{ id: 1, name: 'API_KEY', description: '接口凭证', value: '**' }],
    });
    server.use(
      http.get('/api/agents/1/versions/1', () =>
        ok({
          id: 11, agentId: 1, versionNo: 1, status: 'DRAFT', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 0, gmtCreate: '2026-07-02',
          repoPerms: [], skills: [], memoryRefs: [],
          environmentVariables: [{ id: 1, name: 'API_KEY', description: '接口凭证', value: '**' }],
        })),
    );

    renderPage();
    fireEvent.click(await screen.findByRole('tab', { name: '配置' }));

    const envCard = document.querySelector('[data-sec="env"]') as HTMLElement;
    expect(await within(envCard).findByText('API_KEY')).toBeInTheDocument();
    expect(within(envCard).getByText('待发布')).toBeInTheDocument();
    expect(within(envCard).queryByText('已发布')).not.toBeInTheDocument();
  });

  it('treats a never-published pending-review version as unpublished bindings', async () => {
    mockAgent({
      status: 'PENDING_REVIEW',
      onlineVersionId: null,
      hasDraft: false,
      draftVersionNo: null,
      latestVersionNo: 2,
      environmentVariables: [{ id: 1, name: 'API_KEY', description: '接口凭证', value: '**' }],
    });
    server.use(
      http.get('/api/agents/1/versions/2', () =>
        ok({
          id: 10, agentId: 1, versionNo: 2, status: 'PENDING_REVIEW', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 1, gmtCreate: '2026-07-01',
          repoPerms: [], skills: [], memoryRefs: [],
          environmentVariables: [{ id: 1, name: 'API_KEY', description: '接口凭证', value: '**' }],
        })),
    );

    renderPage();
    fireEvent.click(await screen.findByRole('tab', { name: '配置' }));

    const envCard = document.querySelector('[data-sec="env"]') as HTMLElement;
    expect(await within(envCard).findByText('API_KEY')).toBeInTheDocument();
    expect(within(envCard).getByText('待发布')).toBeInTheDocument();
    expect(within(envCard).queryByText('已发布')).not.toBeInTheDocument();
    expect(within(envCard).getByText('存在未发布的环境变量绑定变更')).toBeInTheDocument();
    expect(within(envCard).getByText(/正在审核/)).toBeInTheDocument();
    expect(within(envCard).queryByRole('button', { name: /编辑草稿/ })).not.toBeInTheDocument();
  });

  it('marks pending-review changes against the published bindings', async () => {
    mockAgent({
      status: 'PENDING_REVIEW',
      onlineVersionId: 5,
      hasDraft: false,
      draftVersionNo: null,
      latestVersionNo: 2,
      environmentVariables: [{ id: 1, name: 'API_KEY', description: '接口凭证', value: '**' }],
    });
    server.use(
      http.get('/api/agents/1/versions/2', () =>
        ok({
          id: 10, agentId: 1, versionNo: 2, status: 'PENDING_REVIEW', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 1, gmtCreate: '2026-07-01',
          repoPerms: [], skills: [], memoryRefs: [],
          environmentVariables: [
            { id: 1, name: 'API_KEY', description: '接口凭证', value: '**' },
            { id: 2, name: 'NEW_TOKEN', description: '待发布凭证', value: '**' },
          ],
        })),
    );

    renderPage();
    fireEvent.click(await screen.findByRole('tab', { name: '配置' }));

    const envCard = document.querySelector('[data-sec="env"]') as HTMLElement;
    expect(await within(envCard).findByText('NEW_TOKEN')).toBeInTheDocument();
    expect(within(envCard).getByText('已发布')).toBeInTheDocument();
    expect(within(envCard).getByText('待发布')).toBeInTheDocument();
    expect(within(envCard).getByText('存在未发布的环境变量绑定变更')).toBeInTheDocument();
    expect(envCard.querySelector('.aw-agent-sec-count')?.textContent).toBe('2');
  });

  it('renders each published environment binding once', async () => {
    mockAgent({
      environmentVariables: [
        { id: 1, name: 'API_KEY', description: '接口凭证', value: '**' },
        { id: 1, name: 'API_KEY', description: '接口凭证', value: '**' },
      ],
    });

    renderPage();
    fireEvent.click(await screen.findByRole('tab', { name: '配置' }));

    const envCard = document.querySelector('[data-sec="env"]') as HTMLElement;
    expect(await within(envCard).findByText('API_KEY')).toBeInTheDocument();
    expect(within(envCard).getAllByText('API_KEY')).toHaveLength(1);
    expect(envCard.querySelector('.aw-agent-sec-count')?.textContent).toBe('1');
  });

  it('falls back to the repo id when the version detail has no repository name', async () => {
    mockAgent();
    server.use(
      http.get('/api/agents/1/versions/2', () =>
        ok({
          id: 10, agentId: 1, versionNo: 2, status: 'ONLINE', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 1, gmtCreate: '2026-07-01',
          repoPerms: [
            { repoId: 31, permLevel: 'READ', allowedBranchPatterns: [] },
          ],
          skills: [], memoryRefs: [], environmentVariables: [],
        })),
    );

    renderPage();

    // 仓库已删除或跨租户时后端不返回名称，列表回退展示 #id
    fireEvent.click(await screen.findByRole('tab', { name: '配置' }));
    expect(await screen.findByText('#31')).toBeInTheDocument();
  });

  it('warns about an unpublished draft and compares it with the effective config', async () => {
    mockAgent({ roleName: 'Frontend Dev', evolutionMode: 'ASSISTED', hasDraft: true, draftVersionNo: 3 });
    server.use(
      http.get('/api/agents/1/versions/3', () =>
        ok({
          id: 13, agentId: 1, versionNo: 3, status: 'DRAFT',
          roleName: '后端开发', roleCode: 'BE_DEV',
          businessBackground: '草稿业务背景', responsibilities: '草稿职责',
          sdlcId: 9, identityJson: '{"evolutionMode":"MANUAL"}', evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null,
          version: 0, gmtCreate: '2026-07-02',
        }),
      ),
    );

    renderPage();

    expect(await screen.findByText('存在未发布的草稿 v3')).toBeInTheDocument();
    expect(screen.getByText('下方展示的是当前生效的配置；草稿里的修改要提交审核并通过后才会生效。')).toBeInTheDocument();
    // Published values stay authoritative on the detail page.
    expect(screen.getByText('Frontend Dev')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /查看草稿差异/ }));

    expect(await screen.findByText('当前生效 vs 草稿 v3')).toBeInTheDocument();
    expect(await screen.findByText(/后端开发/)).toBeInTheDocument();
    expect(screen.getByText('草稿业务背景')).toBeInTheDocument();
    expect(screen.getByText(/纯手动/)).toBeInTheDocument();
    expect(screen.getByText(/#9/)).toBeInTheDocument();
  });

  it('does not fetch the draft version until the comparison is opened', async () => {
    const draftRequests: string[] = [];
    mockAgent({ hasDraft: true, draftVersionNo: 3 });
    server.use(
      http.get('/api/agents/1/versions/3', () => {
        draftRequests.push('v3');
        return ok({ id: 13, agentId: 1, versionNo: 3, status: 'DRAFT', roleName: '后端开发', roleCode: 'BE_DEV', businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null, reviewerId: null, reviewComment: null, reviewedAt: null, version: 0, gmtCreate: '2026-07-02' });
      }),
    );

    renderPage();
    expect(await screen.findByText('存在未发布的草稿 v3')).toBeInTheDocument();
    expect(draftRequests).toHaveLength(0);

    await userEvent.click(screen.getByRole('button', { name: /查看草稿差异/ }));
    await waitFor(() => expect(draftRequests).toHaveLength(1));

    await userEvent.click(screen.getByRole('button', { name: /收起差异/ }));
    expect(screen.queryByText('当前生效 vs 草稿 v3')).not.toBeInTheDocument();
  });

  it('does not warn about a draft when none exists', async () => {
    mockAgent();

    renderPage();

    await screen.findByText('Alpha');
    expect(screen.queryByText(/存在未发布的草稿/)).not.toBeInTheDocument();
  });

  it('compares the draft with the resolved online baseline', async () => {
    mockAgent({ hasDraft: true, draftVersionNo: 3 });
    server.use(
      http.get('/api/agents/1/versions', ({ request }) =>
        versionsPage([{ id: 5, versionNo: 2, status: 'ONLINE', roleName: 'Frontend Dev', gmtCreate: '2026-07-01' }], request)),
      http.get('/api/agents/1/versions/3', () =>
        ok({
          id: 13, agentId: 1, versionNo: 3, status: 'DRAFT', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: 'draft soul', responsibilities: 'agent line',
          sdlcId: null, identityJson: '{"evolutionMode":"ASSISTED"}', evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 0, gmtCreate: '2026-07-02',
        })),
    );

    renderPage();
    await screen.findByText('存在未发布的草稿 v3');
    await userEvent.click(screen.getByRole('button', { name: /查看草稿差异/ }));

    expect((await screen.findAllByText('在线版本 v2')).length).toBeGreaterThan(0);
    expect(await screen.findByText('draft soul')).toBeInTheDocument();
    expect(screen.queryByText(/该数字员工尚无在线版本/)).not.toBeInTheDocument();
  });

  it('uses the no-baseline view for a draft when the agent was never online', async () => {
    mockAgent({ status: 'ONLINE', onlineVersionId: null, onlineVersionNo: null, hasDraft: true, draftVersionNo: 3 });
    server.use(
      http.get('/api/agents/1/versions', ({ request }) => versionsPage([], request)),
      http.get('/api/agents/1/versions/3', () =>
        ok({
          id: 13, agentId: 1, versionNo: 3, status: 'DRAFT', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: 'first soul', responsibilities: '',
          sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 0, gmtCreate: '2026-07-02',
        })),
    );

    renderPage();
    await screen.findByText('存在未发布的草稿 v3');
    await userEvent.click(screen.getByRole('button', { name: /查看草稿差异/ }));

    expect(await screen.findByText(/该数字员工尚无在线版本/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '上一处' })).not.toBeInTheDocument();
  });

  it('shows the submit note in the version history', async () => {
    mockAgent();
    server.use(
      http.get('/api/agents/1/versions', ({ request }) =>
        versionsPage([{ id: 10, versionNo: 2, status: 'ONLINE', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV', submitNote: '补充性能预算', gmtCreate: '2026-07-01' }], request)),
    );

    renderPage();
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('tab', { name: /版本记录/ }));

    expect(await screen.findByText('补充性能预算')).toBeInTheDocument();
  });

  it('keeps the review guidance instead of the draft warning for a draft agent', async () => {
    mockAgent({ status: 'DRAFT', onlineVersionId: null, onlineVersionNo: null, hasDraft: true, draftVersionNo: 1 });

    renderPage();

    expect(await screen.findByText('数字员工尚未提交审核')).toBeInTheDocument();
    expect(screen.queryByText(/存在未发布的草稿/)).not.toBeInTheDocument();
  });

  it('resolves the draft baseline from onlineVersionNo even while the version list is loading', async () => {
    let release!: () => void;
    const gate = new Promise<void>((resolve) => { release = resolve; });
    mockAgent({ hasDraft: true, draftVersionNo: 3 });
    server.use(
      http.get('/api/agents/1/versions', async ({ request }) => {
        await gate;
        return versionsPage([{ id: 5, versionNo: 2, status: 'ONLINE', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV', gmtCreate: '2026-07-01' }], request);
      }),
      http.get('/api/agents/1/versions/3', () =>
        ok({
          id: 13, agentId: 1, versionNo: 3, status: 'DRAFT', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: 'draft soul', responsibilities: 'agent line',
          sdlcId: null, identityJson: '{"evolutionMode":"ASSISTED"}', evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 0, gmtCreate: '2026-07-02',
        })),
    );

    renderPage();
    await screen.findByText('存在未发布的草稿 v3');
    await userEvent.click(screen.getByRole('button', { name: /查看草稿差异/ }));

    expect(await screen.findByText('draft soul')).toBeInTheDocument();
    expect(screen.queryByText(/基线版本已不可用/)).not.toBeInTheDocument();

    await act(async () => { release(); });
    expect((await screen.findAllByText('在线版本 v2')).length).toBeGreaterThan(0);
  });

  it('keeps the draft baseline available when the version list fails', async () => {
    mockAgent({ hasDraft: true, draftVersionNo: 3 });
    server.use(
      http.get('/api/agents/1/versions', () => HttpResponse.json(
        { success: false, code: '14001', message: '版本列表读取失败', traceId: null, data: null },
        { status: 500 },
      )),
      http.get('/api/agents/1/versions/3', () =>
        ok({
          id: 13, agentId: 1, versionNo: 3, status: 'DRAFT', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: 'draft soul', responsibilities: 'agent line',
          sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 0, gmtCreate: '2026-07-02',
        })),
    );

    renderPage();
    await screen.findByText('存在未发布的草稿 v3');
    await userEvent.click(screen.getByRole('button', { name: /查看草稿差异/ }));

    expect((await screen.findAllByText('在线版本 v2')).length).toBeGreaterThan(0);
    expect(screen.queryByText(/基线版本已不可用/)).not.toBeInTheDocument();
  });

  it('treats a failed baseline snapshot as unavailable', async () => {
    mockAgent({ hasDraft: true, draftVersionNo: 3 });
    server.use(
      http.get('/api/agents/1/versions', ({ request }) =>
        versionsPage([{ id: 5, versionNo: 2, status: 'ONLINE', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV', gmtCreate: '2026-07-01' }], request)),
      http.get('/api/agents/1/versions/2', () => HttpResponse.json(
        { success: false, code: '14001', message: '版本读取失败', traceId: null, data: null },
        { status: 500 },
      )),
      http.get('/api/agents/1/versions/3', () =>
        ok({
          id: 13, agentId: 1, versionNo: 3, status: 'DRAFT', roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
          businessBackground: 'draft soul', responsibilities: 'agent line',
          sdlcId: null, identityJson: null, evolutionMode: null,
          reviewerId: null, reviewComment: null, reviewedAt: null, version: 0, gmtCreate: '2026-07-02',
        })),
    );

    renderPage();
    await screen.findByText('存在未发布的草稿 v3');
    await userEvent.click(screen.getByRole('button', { name: /查看草稿差异/ }));

    expect(await screen.findByText(/基线版本已不可用/)).toBeInTheDocument();
  });
});

describe('AgentDetailPage 版本记录分页', () => {
  const versionRows = () => Array.from(
    document.querySelectorAll('.ant-tabs-tabpane-active tbody tr.ant-table-row'),
  ).map((row) => row.querySelector('td .aw-mobile-cell-value')?.textContent?.trim());

  function detailVersion(versionNo: number, overrides: Record<string, unknown> = {}) {
    return ok({
      id: 1000 + versionNo, agentId: 1, versionNo, status: 'ONLINE',
      roleName: 'Frontend Dev', roleCode: 'FRONTEND_DEV',
      businessBackground: '', responsibilities: '', sdlcId: null, identityJson: null,
      evolutionMode: null, reviewerId: null, reviewComment: null, reviewedAt: null,
      version: 1, gmtCreate: '2026-07-01', repoPerms: [], skills: [], memoryRefs: [],
      environmentVariables: [], ...overrides,
    });
  }

  function renderDetail() {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    return {
      queryClient,
      ...render(
        <QueryClientProvider client={queryClient}>
          <MemoryRouter initialEntries={['/agents/1']}>
            <Routes><Route path="/agents/:id" element={<AgentDetailPage />} /></Routes>
          </MemoryRouter>
        </QueryClientProvider>,
      ),
    };
  }

  beforeEach(() => {
    useAuthStore.getState().clear();
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    window.localStorage.removeItem('autowonder.agentDetail.versions.pageSize');
  });

  async function pickPageSize(size: number) {
    const pane = document.querySelector('.ant-tabs-tabpane-active') as HTMLElement;
    const selector = pane.querySelector('.ant-pagination-options .ant-select-selector') as HTMLElement;
    await userEvent.click(selector);
    const option = await waitFor(() => {
      const target = Array.from(pane.querySelectorAll('.ant-select-item-option-content'))
        .find((el) => new RegExp(`^${size}\\s*(/\\s*page|条/页)`).test(el.textContent?.trim() ?? ''));
      expect(target).toBeTruthy();
      return target as HTMLElement;
    });
    await userEvent.click(option);
  }

  it('paginates version history from the server and shows the total count', async () => {
    const all = makeVersionRows(25);
    const requests: Array<{ page: number; size: number }> = [];
    mockAgent({ latestVersionNo: 25, onlineVersionId: 1025, onlineVersionNo: 25 });
    server.use(
      http.get('/api/agents/1/versions', ({ request }) => {
        const url = new URL(request.url);
        const page = Number(url.searchParams.get('page') ?? '1');
        const size = Number(url.searchParams.get('size') ?? '10');
        requests.push({ page, size });
        return ok({ list: all.slice((page - 1) * size, page * size), total: all.length, pageNum: page, pageSize: size });
      }),
      http.get('/api/agents/1/versions/:versionNo', ({ params }) => detailVersion(Number(params.versionNo))),
    );

    renderDetail();
    await screen.findByText('Alpha');
    await userEvent.click(screen.getByRole('tab', { name: /版本记录/ }));

    await waitFor(() => expect(versionRows()).toEqual([
      'v25', 'v24', 'v23', 'v22', 'v21', 'v20', 'v19', 'v18', 'v17', 'v16',
    ]));
    expect(screen.getByText('共 25 条')).toBeInTheDocument();
    expect(requests).toContainEqual({ page: 1, size: 10 });

    await userEvent.click(screen.getByTitle('2'));
    await waitFor(() => expect(versionRows()).toEqual([
      'v15', 'v14', 'v13', 'v12', 'v11', 'v10', 'v9', 'v8', 'v7', 'v6',
    ]));
    expect(requests).toContainEqual({ page: 2, size: 10 });

    await userEvent.click(screen.getByTitle('3'));
    await waitFor(() => expect(versionRows()).toEqual(['v5', 'v4', 'v3', 'v2', 'v1']));
    expect(requests).toContainEqual({ page: 3, size: 10 });
  });

  it('resets to the first page and persists the size preference when changing page size', async () => {
    const all = makeVersionRows(25);
    const requests: Array<{ page: number; size: number }> = [];
    mockAgent({ latestVersionNo: 25, onlineVersionId: 1025, onlineVersionNo: 25 });
    server.use(
      http.get('/api/agents/1/versions', ({ request }) => {
        const url = new URL(request.url);
        const page = Number(url.searchParams.get('page') ?? '1');
        const size = Number(url.searchParams.get('size') ?? '10');
        requests.push({ page, size });
        return ok({ list: all.slice((page - 1) * size, page * size), total: all.length, pageNum: page, pageSize: size });
      }),
      http.get('/api/agents/1/versions/:versionNo', ({ params }) => detailVersion(Number(params.versionNo))),
    );

    renderDetail();
    await screen.findByText('Alpha');
    await userEvent.click(screen.getByRole('tab', { name: /版本记录/ }));
    await waitFor(() => expect(versionRows()).toHaveLength(10));

    await userEvent.click(screen.getByTitle('2'));
    await waitFor(() => expect(versionRows()[0]).toBe('v15'));

    await pickPageSize(20);
    await waitFor(() => expect(versionRows()).toEqual(all.slice(0, 20).map((row) => `v${row.versionNo}`)));
    expect(requests[requests.length - 1]).toEqual({ page: 1, size: 20 });
    expect(window.localStorage.getItem('autowonder.agentDetail.versions.pageSize')).toBe('20');

    await userEvent.click(screen.getByTitle('2'));
    await waitFor(() => expect(versionRows()).toEqual(['v5', 'v4', 'v3', 'v2', 'v1']));
    expect(requests[requests.length - 1]).toEqual({ page: 2, size: 20 });
  });

  it('converges to the last page when total shrinks and returns to page 1 when empty', async () => {
    let all = makeVersionRows(25);
    const requests: Array<{ page: number; size: number }> = [];
    mockAgent({ latestVersionNo: 25, onlineVersionId: 1025, onlineVersionNo: 25 });
    server.use(
      http.get('/api/agents/1/versions', ({ request }) => {
        const url = new URL(request.url);
        const page = Number(url.searchParams.get('page') ?? '1');
        const size = Number(url.searchParams.get('size') ?? '10');
        requests.push({ page, size });
        return ok({ list: all.slice((page - 1) * size, page * size), total: all.length, pageNum: page, pageSize: size });
      }),
      http.get('/api/agents/1/versions/:versionNo', ({ params }) => detailVersion(Number(params.versionNo))),
    );

    const { queryClient } = renderDetail();
    await screen.findByText('Alpha');
    await userEvent.click(screen.getByRole('tab', { name: /版本记录/ }));
    await waitFor(() => expect(versionRows()).toHaveLength(10));

    await userEvent.click(screen.getByTitle('3'));
    await waitFor(() => expect(versionRows()).toEqual(['v5', 'v4', 'v3', 'v2', 'v1']));

    all = makeVersionRows(12);
    await act(async () => {
      await queryClient.invalidateQueries({ queryKey: ['agent', 1, 'versions'] });
    });
    await waitFor(() => expect(versionRows()).toEqual(['v2', 'v1']));
    await waitFor(() => expect(requests[requests.length - 1]).toEqual({ page: 2, size: 10 }));

    all = [];
    await act(async () => {
      await queryClient.invalidateQueries({ queryKey: ['agent', 1, 'versions'] });
    });
    await waitFor(() => expect(requests[requests.length - 1]).toEqual({ page: 1, size: 10 }));
    await waitFor(() => expect(versionRows()).toEqual([]));
  });

  it('resolves the draft baseline from onlineVersionNo when the online version is not on the current page', async () => {
    const all = makeVersionRows(25);
    mockAgent({
      latestVersionNo: 25, onlineVersionId: 1002, onlineVersionNo: 2,
      hasDraft: true, draftVersionNo: 26,
    });
    server.use(
      http.get('/api/agents/1/versions', ({ request }) => versionsPage(all, request)),
      http.get('/api/agents/1/versions/25', () => detailVersion(25)),
      http.get('/api/agents/1/versions/2', () =>
        detailVersion(2, { status: 'ONLINE', businessBackground: 'online soul' })),
      http.get('/api/agents/1/versions/26', () =>
        detailVersion(26, { status: 'DRAFT', businessBackground: 'draft soul' })),
    );

    renderDetail();
    await screen.findByText('存在未发布的草稿 v26');
    await userEvent.click(screen.getByRole('button', { name: /查看草稿差异/ }));

    expect((await screen.findAllByText('在线版本 v2')).length).toBeGreaterThan(0);
    expect(await screen.findByText('draft soul')).toBeInTheDocument();
    expect(screen.queryByText(/基线版本已不可用/)).not.toBeInTheDocument();
  });

  it('shows the degraded baseline notice when onlineVersionNo is missing', async () => {
    const all = makeVersionRows(25);
    mockAgent({
      latestVersionNo: 25, onlineVersionId: 1002, onlineVersionNo: null,
      hasDraft: true, draftVersionNo: 26,
    });
    server.use(
      http.get('/api/agents/1/versions', ({ request }) => versionsPage(all, request)),
      http.get('/api/agents/1/versions/25', () => detailVersion(25)),
      http.get('/api/agents/1/versions/26', () =>
        detailVersion(26, { status: 'DRAFT', businessBackground: 'draft soul' })),
    );

    renderDetail();
    await screen.findByText('存在未发布的草稿 v26');
    await userEvent.click(screen.getByRole('button', { name: /查看草稿差异/ }));

    expect(await screen.findByText(/基线版本已不可用/)).toBeInTheDocument();
  });
});

describe('AgentDetailPage tags', () => {
  beforeEach(() => {
    useAuthStore.getState().clear();
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
  });

  it('mirrors the agent tags read-only under the identity grid', async () => {
    mockAgent({ systemTags: ['REQ_CLARIFY', 'PROTOTYPE_DESIGN'], customTags: ['报表'] });
    renderPage();

    const row = await screen.findByTestId('agent-detail-tags');
    expect(within(row).getByText('需求澄清')).toBeInTheDocument();
    expect(within(row).getByText('原型设计')).toBeInTheDocument();
    expect(within(row).getByText('报表')).toBeInTheDocument();
    expect(screen.getByTestId('agent-detail-tags-row')).toHaveTextContent('标签');
    // The detail page never offers a tag edit entry; editing stays inline in the list.
    expect(screen.queryByRole('button', { name: /编辑 .*的标签/ })).not.toBeInTheDocument();
  });

  it('shows the empty hint for an untagged agent', async () => {
    mockAgent({ systemTags: [], customTags: [] });
    renderPage();

    const row = await screen.findByTestId('agent-detail-tags');
    expect(row).toHaveTextContent('暂无标签');
  });
});

describe('AgentDetailPage mobile actions', () => {
  let scrollSpy: ReturnType<typeof vi.fn> = vi.fn();
  let savedScrollIntoView: typeof Element.prototype.scrollIntoView | undefined;
  let hadScrollIntoView = false;

  function renderMobilePage() {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    return render(
      <DisplayModeProvider>
        <QueryClientProvider client={queryClient}>
          <MemoryRouter initialEntries={['/agents/1']}>
            <Routes>
              <Route path="/agents" element={<div>数字员工列表</div>} />
              <Route path="/agents/:id/edit" element={<div>编辑数字员工路由</div>} />
              <Route path="/agents/:id" element={<AgentDetailPage />} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>
      </DisplayModeProvider>,
    );
  }

  beforeEach(() => {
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
  });

  it('navigates to the edit page from the mobile edit config button', async () => {
    mockAgent();
    renderMobilePage();

    await screen.findByText('Alpha');
    await userEvent.click(screen.getByRole('button', { name: '编辑配置' }));

    expect(await screen.findByText('编辑数字员工路由')).toBeInTheDocument();
  });

  it('switches back to the workitems tab and scrolls the anchor from the mobile dock button', async () => {
    mockAgent();
    renderMobilePage();

    await screen.findByText('Alpha');
    await userEvent.click(screen.getByRole('tab', { name: '配置' }));
    expect(screen.getByRole('tab', { name: '配置' })).toHaveAttribute('aria-selected', 'true');

    await userEvent.click(screen.getByRole('button', { name: '任务列表' }));

    expect(screen.getByRole('tab', { name: '任务列表' })).toHaveAttribute('aria-selected', 'true');
    expect(await screen.findByText('登录页改版')).toBeInTheDocument();
    expect(scrollSpy).toHaveBeenCalledWith({ block: 'start' });
  });

  it('closes the mobile action confirmation without running the action on cancel', async () => {
    mockAgent();
    const offlineCalls: number[] = [];
    server.use(http.post('/api/agents/1/offline', () => { offlineCalls.push(1); return ok(null); }));
    renderMobilePage();

    await screen.findByText('Alpha');
    await userEvent.click(screen.getByRole('button', { name: '更多操作' }));
    await userEvent.click(await screen.findByRole('menuitem', { name: /下线/ }));

    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('确定下线该数字员工？')).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole('button', { name: /取\s*消/ }));

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(offlineCalls).toHaveLength(0);
  });

  it('runs the action from the mobile action confirmation on ok', async () => {
    mockAgent();
    const offlineCalls: number[] = [];
    server.use(http.post('/api/agents/1/offline', () => {
      offlineCalls.push(1);
      return ok({ id: 1, name: 'Alpha', avatarUrl: null, status: 'OFFLINE', onlineVersionId: null, latestVersionNo: 2, version: 1, gmtCreate: '2026-07-01' });
    }));
    renderMobilePage();

    await screen.findByText('Alpha');
    await userEvent.click(screen.getByRole('button', { name: '更多操作' }));
    await userEvent.click(await screen.findByRole('menuitem', { name: /下线/ }));

    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: /下\s*线/ }));

    await waitFor(() => expect(offlineCalls).toHaveLength(1));
  });
});
