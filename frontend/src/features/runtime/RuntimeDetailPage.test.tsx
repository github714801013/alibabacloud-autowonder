import { afterEach, beforeEach, describe, it, expect, vi } from 'vitest';
import { webcrypto } from 'node:crypto';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { http, HttpResponse } from 'msw';
import { server } from '@/test/mocks/server';
import { useAuthStore } from '@/shared/auth/store';
import * as refresh from './useRuntimeRefresh';
import { RuntimeDetailPage } from './RuntimeDetailPage';
import { RuntimeListPage } from './RuntimeListPage';
describe('RuntimeDetailPage', () => {
  afterEach(() => { vi.unstubAllGlobals(); });
  it.each(['REGISTERED', 'READY', 'OFFLINE', 'WAITING_RESOURCE', 'STOPPED'])('keeps read-only connection information available in %s without signing a command', async lifecycleState => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
    const posts: string[] = [];
    server.use(
      http.get('/api/runtime-instances/9', () => HttpResponse.json({ success: true, data: {
        instance: { runtimeInstanceId: '9', displayName: 'Alpha', installationId: 'existing-detail-installation', lifecycleState, admissionState: lifecycleState === 'READY' ? 'OPEN' : 'CLOSED', managerOnline: ['READY', 'WAITING_RESOURCE'].includes(lifecycleState) },
        bindings: [], operations: [], qualification: {},
      } })),
      http.get('/api/runtime-instances/installation-contract', () => HttpResponse.json({ success: true, data: { newManagedInstall: { enabled: false, reason: 'INSTALLER_NOT_AVAILABLE' } } })),
      http.post('*', ({ request }) => { posts.push(request.url); return new HttpResponse(null, { status: 418 }); }),
    );
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage />} /></Routes></MemoryRouter></QueryClientProvider>);
    await userEvent.setup().click(await screen.findByRole('button', { name: '连接信息' }));
    expect(await screen.findByRole('dialog', { name: '连接信息' })).toHaveTextContent('existing-detail-installation');
    expect(posts).toEqual([]);
  });
  it('keeps disconnected guidance accessible from the compact detail status and explains disabled creation', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
    server.use(http.get('/api/runtime-instances/9', () => HttpResponse.json({ success: true, data: {
      instance: { runtimeInstanceId: '9', displayName: 'Alpha', installationId: 'a', lifecycleState: 'OFFLINE', admissionState: 'CLOSED', managerOnline: false },
      bindings: [], operations: [], qualification: {},
    } })));
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage />} /></Routes></MemoryRouter></QueryClientProvider>);
    const status = await screen.findByText('管理连接已断开');
    expect(screen.getByRole('heading', { level: 1 })).toContainElement(status);
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(status).toHaveAttribute('tabindex', '0');
    act(() => { status.focus(); });
    expect(await screen.findByRole('tooltip')).toHaveTextContent('已运行的任务继续执行；管理恢复前不能派发新任务。');
    const create = screen.getByRole('button', { name: '创建执行智能体' });
    expect(create).toBeDisabled();
    expect(create).toHaveAccessibleDescription('请先连接运行时，在线后即可创建执行智能体。');
  });
  it('refreshes the returned QCA binding using real async status, not a fabricated ready state', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
    vi.stubGlobal('isSecureContext', true);
    Object.defineProperty(crypto, 'subtle', { configurable: true, value: webcrypto.subtle });
    let created = false;
    server.use(
      http.get('/api/agents', () => HttpResponse.json({ success: true, data: [{ id: 2, name: 'Developer' }] })),
      http.get('/api/executor-model-catalogs/qoder', () => HttpResponse.json({ success: true, data: { models: [{ id: 'auto', name: 'Auto' }] } })),
      http.get('/api/runtime-instances/9', () => HttpResponse.json({ success: true, data: {
        instance: { runtimeInstanceId: '9', displayName: 'Alpha', installationId: 'a', lifecycleState: 'READY', admissionState: 'OPEN', managerOnline: true },
        bindings: created ? [{ executorId: '50', agentId: '2', agentName: 'Developer', name: 'Cloud worker', model: 'auto', maxConcurrentDispatches: 5, providerId: 'qca', desiredState: 'ACTIVE', online: false, configVersion: '1', observedConfigVersion: null }] : [],
        operations: [], qualification: {},
      } })),
      http.post('/api/runtime-instances/9/qca-models', () => HttpResponse.json({ success: true, data: { models: [{ id: 'auto', name: 'Cloud auto' }] } })),
      http.post('/api/runtime-instances/9/bindings', () => { created = true; return HttpResponse.json({ success: true, data: { executorId: '50' } }); }),
    );
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage />} /></Routes></MemoryRouter></QueryClientProvider>);
    const events = userEvent.setup();
    const user = {
      click: async (element: Element) => { await act(async () => { await events.click(element); }); },
      type: async (element: HTMLElement, value: string) => { await act(async () => { await events.type(element, value); }); },
    };
    await user.click(await screen.findByRole('button', { name: '创建执行智能体' }));
    await user.click(screen.getByLabelText('数字人'));
    await user.click(await screen.findByText('Developer'));
    await user.type(screen.getByLabelText('执行智能体名称'), 'Cloud worker');
    await user.click(screen.getByLabelText('客户端类型'));
    await user.click(await screen.findByText('Qoder Cloud Agent（QCA）', { selector: '.ant-select-item-option-content' }));
    await user.type(screen.getByLabelText('个人访问令牌（PAT）'), 'test-detail-pat');
    await user.click(screen.getByRole('button', { name: '获取/刷新模型' }));
    await waitFor(() => expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled());
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    expect(await screen.findByText('Cloud worker')).toBeInTheDocument();
    expect(screen.getByText('Qoder Cloud Agent（国际版）')).toBeInTheDocument();
    expect(screen.getByText('执行器离线')).toBeInTheDocument();
    expect(screen.queryByText('配置已应用')).not.toBeInTheDocument();
  });
  it('shows the actual QCA region and custom host without reading credentials', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
    server.use(http.get('/api/runtime-instances/9', () => HttpResponse.json({ success: true, data: {
      instance: { runtimeInstanceId: '9', displayName: 'Alpha', lifecycleState: 'READY', admissionState: 'OPEN', managerOnline: true },
      bindings: [
        { executorId: '50', agentId: '2', name: 'China worker', providerId: 'qca', providerRegion: 'china' },
        { executorId: '51', agentId: '2', name: 'Private worker', providerId: 'qca', providerRegion: 'custom', providerEndpointHost: 'qca.example.com:8443' },
      ], operations: [], qualification: {},
    } })));
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage />} /></Routes></MemoryRouter></QueryClientProvider>);
    expect((await screen.findByText('China worker')).closest('tr')).toHaveTextContent('Qoder Cloud Agent（国内版）');
    expect(screen.getByText('Private worker').closest('tr')).toHaveTextContent('Qoder Cloud Agent（自定义：qca.example.com:8443）');
  });
  it('does not drain or upgrade until explicit confirmation and allows cancellation', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
    const requests: unknown[] = [];
    server.use(
      http.get('/api/runtime-instances/9', () => HttpResponse.json({ success: true, data: { instance: { runtimeInstanceId: '9', displayName: 'Alpha', installationId: 'a', lifecycleState: 'READY', admissionState: 'OPEN', managerOnline: true }, bindings: [], operations: [], qualification: {} } })),
      http.get('/api/runtime-instances/9/client-maintenance', () => HttpResponse.json({ success: true, data: { runtimeInstanceId: '9', installationId: 'a', currentVersion: '0.4.1', recommendedVersion: '0.4.2', targetVersion: '0.4.2', targetDigest: 'b'.repeat(64), action: 'UPGRADE', managerOnline: true, activeOperation: null, command: 'maintenance-command', endpoint: 'https://runtime.example' } })),
      http.post('/api/runtime-instances/9/operations', async ({ request }) => { requests.push(await request.json()); return HttpResponse.json({ success: true, data: {} }); }),
    );
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage />} /></Routes></MemoryRouter></QueryClientProvider>);
    const user = userEvent.setup(); const upgrade = await screen.findByRole('button', { name: '启动／重新连接' });
    await user.click(upgrade);
    expect(requests).toHaveLength(0);
    await user.click(await screen.findByRole('button', { name: /关\s*闭/ }));
    expect(requests).toHaveLength(0);
    await user.click(upgrade);
    await user.click((await screen.findAllByRole('button', { name: '排空并升级实例' })).at(-1)!);
    await waitFor(() => expect(requests).toHaveLength(1));
    expect(requests[0]).toMatchObject({ operationType: 'UPGRADE', requestId: expect.any(String), targetRelease: '0.4.2', targetDigest: 'b'.repeat(64) });
  });
  it('uses observed version and real waiting operation without exposing shell restart', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
    server.use(http.get('/api/runtime-instances/9', () => HttpResponse.json({ success: true, data: {
      instance: { runtimeInstanceId: '9', installationId: 'alpha', displayName: 'Alpha', lifecycleState: 'WAITING_RESOURCE', admissionState: 'CLOSED', managerOnline: true, observedRelease: 'running-A', desiredRelease: 'target-B', desiredRevision: '8', observedRevision: '7' },
      bindings: [{ executorId: '5', agentId: '2', name: 'original', providerId: 'qoder', desiredState: 'NO_NEW_ASSIGNMENTS', configVersion: '4', observedConfigVersion: '3' }],
      operations: [{ requestId: 'upgrade-1', operationType: 'UPGRADE', phase: 'WAITING_RESOURCE', targetRelease: 'target-B' }], nextBindingCursor: null, nextOperationCursor: null, qualification: {},
    } })));
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage />} /></Routes></MemoryRouter></QueryClientProvider>);
    const user = userEvent.setup();
    expect(await screen.findByRole('status')).toHaveTextContent('等待可用资源');
    expect(screen.queryByText('维护进度')).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '更多' }));
    await user.click(await screen.findByText('运行时信息'));
    expect(await screen.findByText('running-A')).toBeInTheDocument();
    expect(screen.getByText('7 / 8')).toBeInTheDocument();
    expect(screen.getByText('仅继续已有任务')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '停止整个实例' })).toBeInTheDocument();
    expect(screen.queryByText('重启 Shell')).not.toBeInTheDocument();
    expect(screen.queryByText('可接收新任务')).not.toBeInTheDocument();
  });
  it('keeps completed history out of the main page and opens it from More', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
    server.use(http.get('/api/runtime-instances/9', () => HttpResponse.json({ success: true, data: {
      instance: { runtimeInstanceId: '9', displayName: 'Alpha', installationId: 'a', lifecycleState: 'READY', admissionState: 'OPEN', managerOnline: true },
      bindings: [], operations: [{ requestId: 'old-upgrade', operationType: 'UPGRADE', phase: 'COMMITTED', targetRelease: 'historical-version' }], qualification: {},
    } })));
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage />} /></Routes></MemoryRouter></QueryClientProvider>);
    const user = userEvent.setup();
    await screen.findByRole('button', { name: '创建执行智能体' });
    expect(screen.queryByText('维护进度')).not.toBeInTheDocument();
    expect(screen.queryByText('historical-version')).not.toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '更多' }));
    await user.click(await screen.findByText('操作记录'));
    expect(await screen.findByText('historical-version')).toBeInTheDocument();
    expect(screen.getByText('已完成')).toBeInTheDocument();
  });

  it('shows the exact active operation even when absent from the history page', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
    server.use(http.get('/api/runtime-instances/9', () => HttpResponse.json({ success: true, data: {
      instance: { runtimeInstanceId: '9', displayName: 'Alpha', installationId: 'a', lifecycleState: 'READY', admissionState: 'OPEN', managerOnline: true },
      bindings: [], operations: [], activeOperation: { requestId: 'latest', operationType: 'UPGRADE', phase: 'WAITING_RESOURCE' }, qualification: {},
    } })));
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage />} /></Routes></MemoryRouter></QueryClientProvider>);
    expect(await screen.findByRole('status')).toHaveTextContent('等待可用资源');
  });
  it('renders reported agent name, model and concurrency, localizing only the QCA auto model', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
    server.use(http.get('/api/runtime-instances/9', () => HttpResponse.json({ success: true, data: {
      instance: { runtimeInstanceId: '9', displayName: 'Alpha', installationId: 'a', lifecycleState: 'READY', admissionState: 'OPEN', managerOnline: true },
      bindings: [
        { executorId: '50', agentId: '2', agentName: 'Cloud Dev', name: 'Cloud worker', model: 'auto', maxConcurrentDispatches: 3, providerId: 'qca', desiredState: 'READY', online: true, configVersion: '1', observedConfigVersion: '1' },
        { executorId: '51', agentId: '4', agentName: 'Local Dev', name: 'Local worker', model: 'auto', maxConcurrentDispatches: 7, providerId: 'qoder', desiredState: 'READY', online: true, configVersion: '1', observedConfigVersion: '1' },
        { executorId: '52', agentId: '6', agentName: null, name: 'Bare worker', model: null, maxConcurrentDispatches: null, providerId: 'qoder', desiredState: 'READY', online: true, configVersion: '1', observedConfigVersion: '1' },
      ],
      operations: [], qualification: {},
    } })));
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage />} /></Routes></MemoryRouter></QueryClientProvider>);
    const cloud = (await screen.findByText('Cloud worker')).closest('tr')!;
    expect(cloud).toHaveTextContent('Cloud Dev');
    expect(cloud).toHaveTextContent('自动（由云服务选择）');
    expect(cloud).toHaveTextContent('3');
    const local = screen.getByText('Local worker').closest('tr')!;
    expect(local).toHaveTextContent('Local Dev');
    expect(local).toHaveTextContent('auto');
    expect(local).not.toHaveTextContent('自动（由云服务选择）');
    expect(local).toHaveTextContent('7');
    const bare = screen.getByText('Bare worker').closest('tr')!;
    expect(bare).toHaveTextContent('6');
  });

  it('renders Claude Code and Codex CLI bindings with provider and version but no edit action', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
    server.use(http.get('/api/runtime-instances/9', () => HttpResponse.json({ success: true, data: {
      instance: { runtimeInstanceId: '9', displayName: 'Alpha', installationId: 'a', lifecycleState: 'READY', admissionState: 'OPEN', managerOnline: true },
      bindings: [
        { executorId: '50', agentId: '2', agentName: 'Claude Dev', name: 'Claude worker', model: null, maxConcurrentDispatches: 4, providerId: 'claude', desiredState: 'READY', online: true, configVersion: '1', observedConfigVersion: '1', workerVersion: '0.4.15-1' },
        { executorId: '51', agentId: '3', agentName: 'Codex Dev', name: 'Codex worker', model: null, maxConcurrentDispatches: 5, providerId: 'codex', desiredState: 'READY', online: true, configVersion: '1', observedConfigVersion: '1', workerVersion: '0.4.15-1' },
      ],
      operations: [], qualification: {},
    } })));
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage />} /></Routes></MemoryRouter></QueryClientProvider>);
    for (const [name, agent, provider] of [
      ['Claude worker', 'Claude Dev', 'claude'],
      ['Codex worker', 'Codex Dev', 'codex'],
    ]) {
      const row = (await screen.findByText(name)).closest('tr')!;
      expect(row).toHaveTextContent(agent);
      expect(row).toHaveTextContent(provider);
      expect(row).toHaveTextContent('0.4.15-1');
      expect(row).toHaveTextContent('尚未上报');
      expect(within(row).queryByRole('button', { name: '编辑配置' })).not.toBeInTheDocument();
      expect(within(row).getByRole('button', { name: '删除执行智能体' })).toBeEnabled();
    }
  });

  describe('logical deletion', () => {
    afterEach(() => { vi.restoreAllMocks(); });
    const ok = (data: unknown) => HttpResponse.json({ success: true, data });
    const instance = { runtimeInstanceId: '9', displayName: 'Alpha', installationId: 'a', lifecycleState: 'READY', admissionState: 'OPEN', managerOnline: true };
    const bindings = [
      { executorId: '50', agentId: '2', name: 'First worker', providerId: 'qca', desiredState: 'ACTIVE', online: true, configVersion: '1', observedConfigVersion: '1' },
      { executorId: '51', agentId: '2', name: 'Sibling worker', providerId: 'qoder', desiredState: 'ACTIVE', online: true, configVersion: '1', observedConfigVersion: '1' },
    ];
    const relatedKeys = [['runtimes', 1, '0'], ['executors', 2], ['agents', 'inventory'], ['agent-runtime-bindings', 1, 2]];
    function showDeletion() {
      const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
      relatedKeys.forEach(key => client.setQueryData(key, []));
      const invalidate = vi.spyOn(client, 'invalidateQueries');
      render(<QueryClientProvider client={client}><MemoryRouter initialEntries={['/runtimes/9']}><Routes>
        <Route path="/runtimes/:id" element={<RuntimeDetailPage />} />
        <Route path="/runtimes" element={<RuntimeListPage />} />
      </Routes></MemoryRouter></QueryClientProvider>);
      return { client, invalidate };
    }
    beforeEach(() => {
      useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
      server.use(http.get('/api/runtime-instances/installation-contract', () => ok({ newManagedInstall: { enabled: false } })));
    });
    it.each(['READY', 'OFFLINE', 'STOP_REQUESTED', 'STOPPED'])('deletes the instance in %s even during an active operation, then refreshes and navigates', async lifecycleState => {
      const deletes: { path: string; body: string }[] = [];
      const posts: string[] = [];
      let listReads = 0;
      server.use(
        http.get('/api/runtime-instances/9', () => ok({ instance: { ...instance, lifecycleState, managerOnline: lifecycleState === 'READY' }, bindings, operations: [], activeOperation: { requestId: 'running', operationType: 'UPGRADE', phase: 'WAITING_RESOURCE' }, qualification: {} })),
        http.get('/api/runtime-instances', () => { listReads++; return ok([]); }),
        http.delete('*', async ({ request }) => { deletes.push({ path: new URL(request.url).pathname, body: await request.text() }); return ok(null); }),
        http.post('*', ({ request }) => { posts.push(request.url); return ok(null); }),
      );
      const { invalidate } = showDeletion();
      const user = userEvent.setup();
      const button = await screen.findByRole('button', { name: '删除运行时' });
      expect(button).toBeEnabled();
      await user.click(button);
      expect(await screen.findByText('确认删除运行时「Alpha」？')).toBeInTheDocument();
      expect(screen.getByText('删除后，此运行时及其全部执行智能体将立即失效。')).toBeInTheDocument();
      expect(deletes).toEqual([]);
      await user.click(screen.getByRole('button', { name: '确认删除' }));
      expect(await screen.findByRole('heading', { name: '运行时', level: 1 })).toBeInTheDocument();
      await waitFor(() => expect(listReads).toBe(1));
      expect(screen.queryByText('Alpha')).not.toBeInTheDocument();
      expect(screen.queryByText('First worker')).not.toBeInTheDocument();
      expect(deletes).toEqual([{ path: '/api/runtime-instances/9', body: '' }]);
      expect(posts).toEqual([]);
      for (const queryKey of [['runtime', 1, '9'], ['runtimes', 1], ['executors'], ['agents'], ['agent-runtime-bindings', 1]]) {
        expect(invalidate).toHaveBeenCalledWith(expect.objectContaining({ queryKey }));
      }
    });
    it.each(['instance', 'binding'])('cancels %s deletion without sending a request or refreshing', async target => {
      const deletes: string[] = [];
      let reads = 0;
      server.use(
        http.get('/api/runtime-instances/9', () => { reads++; return ok({ instance, bindings, operations: [], qualification: {} }); }),
        http.delete('*', ({ request }) => { deletes.push(request.url); return ok(null); }),
      );
      const { invalidate } = showDeletion();
      const user = userEvent.setup();
      await screen.findByText('First worker');
      const button = target === 'instance' ? screen.getByRole('button', { name: '删除运行时' }) : within(screen.getByText('First worker').closest('tr')!).getByRole('button', { name: '删除执行智能体' });
      await user.click(button);
      await user.click(screen.getByRole('button', { name: /取\s*消/ }));
      expect(deletes).toEqual([]);
      expect(reads).toBe(1);
      expect(invalidate).not.toHaveBeenCalled();
      expect(screen.getByText('Alpha')).toBeInTheDocument();
      expect(screen.getByText('First worker')).toBeInTheDocument();
      expect(screen.getByText('Sibling worker')).toBeInTheDocument();
    });
    it.each(['instance', 'binding'])('shows the actual failed %s DELETE, keeping the runtime and both bindings', async target => {
      const deletes: string[] = [];
      let reads = 0;
      server.use(
        http.get('/api/runtime-instances/9', () => { reads++; return ok({ instance, bindings, operations: [], qualification: {} }); }),
        http.delete('*', ({ request }) => { deletes.push(new URL(request.url).pathname); return HttpResponse.json({ success: false, code: '10000', message: 'Cannot delete this inventory record' }, { status: 409 }); }),
      );
      const { invalidate } = showDeletion();
      const user = userEvent.setup();
      await screen.findByText('First worker');
      const button = target === 'instance' ? screen.getByRole('button', { name: '删除运行时' }) : within(screen.getByText('First worker').closest('tr')!).getByRole('button', { name: '删除执行智能体' });
      await user.click(button);
      await user.click(screen.getByRole('button', { name: '确认删除' }));
      expect(await screen.findByRole('alert')).toHaveTextContent('Cannot delete this inventory record');
      expect(screen.getByText('Alpha')).toBeInTheDocument();
      expect(screen.getByText('First worker')).toBeInTheDocument();
      expect(screen.getByText('Sibling worker')).toBeInTheDocument();
      expect(button).toBeEnabled();
      expect(deletes).toEqual([target === 'instance' ? '/api/runtime-instances/9' : '/api/executors/50']);
      expect(reads).toBe(1);
      expect(invalidate).not.toHaveBeenCalled();
    });
    it.each([
      ['qca', 'READY'], ['qoder', 'OFFLINE'], ['qca', 'STOP_REQUESTED'],
    ])('independently deletes the %s binding in %s during an active operation and leaves its sibling and runtime', async (providerId, lifecycleState) => {
      // Count only the initial read and deletion invalidation, independent of the 1s background poll.
      vi.spyOn(refresh, 'useRuntimeRefresh').mockReturnValue(() => Infinity);
      let deleted = false;
      let reads = 0;
      const deletes: { path: string; body: string }[] = [];
      const posts: string[] = [];
      server.use(
        http.get('/api/runtime-instances/9', () => { reads++; return ok({ instance: { ...instance, lifecycleState, managerOnline: lifecycleState === 'READY' }, bindings: deleted ? [bindings[1]] : [{ ...bindings[0], providerId, online: lifecycleState === 'READY' }, bindings[1]], operations: [], activeOperation: { requestId: 'stopping', operationType: 'STOP', phase: 'DRAINING' }, qualification: {} }); }),
        http.delete('*', async ({ request }) => { deletes.push({ path: new URL(request.url).pathname, body: await request.text() }); deleted = true; return ok(null); }),
        http.post('*', ({ request }) => { posts.push(request.url); return ok(null); }),
      );
      const { client } = showDeletion();
      const user = userEvent.setup();
      const row = within((await screen.findByText('First worker')).closest('tr')!);
      expect(row.getByRole('button', { name: '删除执行智能体' })).toBeEnabled();
      await user.click(row.getByRole('button', { name: '删除执行智能体' }));
      expect(await screen.findByText('确认删除执行智能体「First worker」？')).toBeInTheDocument();
      expect(screen.getByText('删除后，此执行智能体将立即失效；其他执行智能体不受影响。')).toBeInTheDocument();
      expect(deletes).toEqual([]);
      await user.click(screen.getByRole('button', { name: '确认删除' }));
      await waitFor(() => expect(screen.queryByText('First worker')).not.toBeInTheDocument());
      expect(screen.getByText('Alpha')).toBeInTheDocument();
      expect(screen.getByText('Sibling worker')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: '删除运行时' })).toBeInTheDocument();
      expect(reads).toBe(2);
      expect(deletes).toEqual([{ path: '/api/executors/50', body: '' }]);
      expect(posts).toEqual([]);
      relatedKeys.forEach(key => expect(client.getQueryState(key)?.isInvalidated).toBe(true));
    });
    it.each(['instance', 'binding'])('disables only duplicate %s deletion while its request is pending', async target => {
      let finish!: () => void;
      const pending = new Promise<void>(resolve => { finish = resolve; });
      const deletes: string[] = [];
      server.use(
        http.get('/api/runtime-instances/9', () => ok({ instance, bindings, operations: [], qualification: {} })),
        http.delete('*', async ({ request }) => { deletes.push(new URL(request.url).pathname); await pending; return ok(null); }),
        http.get('/api/runtime-instances', () => ok([])),
      );
      showDeletion();
      const user = userEvent.setup();
      await screen.findByText('First worker');
      const instanceButton = screen.getByRole('button', { name: '删除运行时' });
      const firstButton = within(screen.getByText('First worker').closest('tr')!).getByRole('button', { name: '删除执行智能体' });
      const button = target === 'instance' ? instanceButton : firstButton;
      await user.click(button);
      await user.click(screen.getByRole('button', { name: '确认删除' }));
      try {
        await waitFor(() => expect(deletes).toHaveLength(1));
        expect(button).toBeDisabled();
        expect(target === 'instance' ? firstButton : instanceButton).toBeEnabled();
        expect(within(screen.getByText('Sibling worker').closest('tr')!).getByRole('button', { name: '删除执行智能体' })).toBeEnabled();
        await user.click(button);
        expect(deletes).toHaveLength(1);
      } finally { await act(async () => { finish(); }); }
      if (target === 'instance') await screen.findByRole('heading', { name: '运行时', level: 1 });
      else await waitFor(() => expect(button).toBeEnabled());
    });
  });
  it('provides reinstallation when registration exchanged but local installation never reported ready', async () => {
    useAuthStore.getState().setCurrentWorkspace({id:1,name:'Space',description:''},'ADMIN');
    let installs=0;
    server.use(
      http.get('/api/runtime-instances/9',()=>HttpResponse.json({success:true,data:{instance:{runtimeInstanceId:'9',displayName:'Incomplete',installationId:'fresh',lifecycleState:'REGISTERED',registrationExchanged:true,admissionState:'CLOSED',managerOnline:false,observedRelease:null,observedRevision:'0'},bindings:[],operations:[],qualification:{}}})),
      http.post('/api/runtime-instances/9/reinstallation-command',()=>{installs++;return HttpResponse.json({success:true,data:{runtimeInstanceId:'9',os:'macos',displayName:'Incomplete',command:'recover with correct directory',executable:true}});}),
    );
    render(<QueryClientProvider client={new QueryClient({defaultOptions:{queries:{retry:false}}})}><MemoryRouter initialEntries={['/runtimes/9']}><Routes><Route path="/runtimes/:id" element={<RuntimeDetailPage/>}/></Routes></MemoryRouter></QueryClientProvider>);
    const user=userEvent.setup();const button=await screen.findByRole('button',{name:'重新初始化（重新安装）'});
    expect(screen.getByText('运行时 ID：9')).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('平台注册已完成，但本机安装尚未完成');expect(screen.queryByRole('button',{name:'启动命令'})).toBeNull();
    await user.click(button);expect(installs).toBe(0);await user.click(screen.getByRole('button',{name:'生成初始化命令'}));
    await screen.findByText('recover with correct directory');expect(installs).toBe(1);
  });

});
