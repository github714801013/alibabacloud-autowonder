import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { webcrypto } from 'node:crypto';
import { createRequire } from 'node:module';
import { StrictMode } from 'react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { http, HttpResponse } from 'msw';
import { server } from '@/test/mocks/server';
import { useAuthStore } from '@/shared/auth/store';
import { RuntimeExecutionAgentForm } from './RuntimeExecutionAgentForm';
import type { RuntimeSummary } from './api';
import { i18n } from '@/shared/i18n';
import { apiClient } from '@/shared/api/client';
const ok = (data: unknown) => HttpResponse.json({ success: true, data });
const instance: RuntimeSummary = { runtimeInstanceId: '9', installationId: 'installation-a', displayName: 'Development', lifecycleState: 'READY', admissionState: 'OPEN', managerOnline: true, desiredRelease: null, observedRelease: null, desiredRevision: '1', observedRevision: '1', lastSeen: null };
function show(row = instance) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  const view = render(<QueryClientProvider client={client}><MemoryRouter><RuntimeExecutionAgentForm instance={row} /></MemoryRouter></QueryClientProvider>);
  return { client, ...view };
}
function setupUser() {
  const events = userEvent.setup();
  return {
    ...events,
    click: async (...args: Parameters<typeof events.click>) => { await act(async () => { await events.click(...args); }); },
    type: async (...args: Parameters<typeof events.type>) => { await act(async () => { await events.type(...args); }); },
    clear: async (...args: Parameters<typeof events.clear>) => { await act(async () => { await events.clear(...args); }); },
  };
}
async function select(user: ReturnType<typeof userEvent.setup>, label: string, option: string) {
  await user.click(screen.getByLabelText(label));
  await user.click(await screen.findByText(option, { selector: '.ant-select-item-option-content' }));
}
async function openDraft(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole('button', { name: '创建执行智能体' }));
  await select(user, '数字人', 'Developer');
  await user.type(screen.getByLabelText('执行智能体名称'), 'Build worker');
}
const cloudLabel = 'Qoder Cloud Agent（QCA）';
const patLabel = '个人访问令牌（PAT）';
const fetchLabel = '获取/刷新模型';
async function fetchModels(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole('button', { name: fetchLabel }));
  await waitFor(() => expect(screen.getByRole('button', { name: fetchLabel })).not.toHaveClass('ant-btn-loading'));
  await waitFor(() => expect(screen.getByRole('button', { name: '创建并启动' })).not.toBeDisabled());
}
function retained(client: QueryClient) {
  return JSON.stringify([client.getMutationCache().getAll().map(m => m.state), client.getQueryCache().getAll().map(q => [q.queryKey, q.state])]);
}
beforeEach(() => {
  vi.stubGlobal('isSecureContext', true);
  Object.defineProperty(crypto, 'subtle', { configurable: true, value: webcrypto.subtle });
  useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Space', description: '' }, 'ADMIN');
  server.use(http.get('/api/agents', () => ok([{ id: 2, name: 'Developer' }])), http.get('/api/executor-model-catalogs/qoder', () => ok({ provider: 'qoder', models: [{ id: 'auto', name: 'Auto' }] })),
    http.post('/api/runtime-instances/:runtime/qca-models', () => ok({ models: [{ id: 'auto', name: 'Cloud auto' }, { id: 'ultimate', name: 'Cloud ultimate' }] })));

});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  onlineManager.setOnline(true);
});
describe('RuntimeExecutionAgentForm', () => {
  it('offers both local clients and QCA on the Community runtime creation path', async () => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(<QueryClientProvider client={client}><MemoryRouter><RuntimeExecutionAgentForm instance={instance} /></MemoryRouter></QueryClientProvider>);
    const user = setupUser();
    await openDraft(user);
    await user.click(screen.getByLabelText('客户端类型'));
    const selector = '.ant-select-item-option-content';
    // AntD mounts options before the dropdown finishes positioning.
    await waitFor(() => {
      expect(screen.getByText('Qoder（本地）', { selector })).toBeVisible();
      expect(screen.getByText('Qoder CN（本地）', { selector })).toBeVisible();
    });
    expect(screen.getByText('Claude Code（本地）', { selector })).toBeVisible();
    expect(screen.getByText('Codex CLI（本地）', { selector })).toBeVisible();
    expect(screen.getByText(cloudLabel, { selector })).toBeVisible();
    expect(screen.queryByLabelText(patLabel)).not.toBeInTheDocument();
    await user.click(screen.getByText(cloudLabel, { selector }));
    expect(await screen.findByLabelText(patLabel)).toBeVisible();
    expect(screen.getByRole('button', { name: fetchLabel })).toBeVisible();
  });
  it('keeps QCA visible on insecure pages without accepting or sending a PAT', async () => {
    vi.stubGlobal('isSecureContext', false);
    const calls: string[] = [];
    server.use(http.post('/api/runtime-instances/9/:action', ({ request }) => {
      calls.push(request.url);
      return ok({});
    }));
    show();
    const user = setupUser();
    await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    expect(await screen.findByText(/HTTPS.*localhost/)).toBeVisible();
    const pat = screen.getByLabelText(patLabel);
    expect(pat).toBeDisabled();
    await user.type(pat, 'synthetic-test-value');
    expect(pat).toHaveValue('');
    for (const name of [fetchLabel, '获取/刷新环境', '创建并启动']) {
      const button = screen.getByRole('button', { name });
      expect(button).toBeDisabled();
      await user.click(button);
    }
    await act(async () => { fireEvent.submit(pat.closest('form')!); });
    expect(calls).toEqual([]);
    await select(user, '客户端类型', 'Qoder（本地）');
    expect(screen.queryByText(/HTTPS.*localhost/)).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
  });

  it.each(['PERSONAL_ACCESS_TOKEN', 'SERVICE_ACCOUNT_KEY'])('matches local credential %s by agent and region only', async suffix => {
    server.use(http.get('/api/agents', () => ok([
      { id: 2, name: 'Developer', environmentVariables: [{ name: 'QODER_' + suffix, value: '**' }] },
      { id: 3, name: 'Reviewer', environmentVariables: [{ name: 'QODERCN_' + suffix, value: '**' }] },
      { id: 4, name: 'Writer', environmentVariables: [] },
    ])), http.get('/api/executor-model-catalogs/qodercn', () => ok({ provider: 'qodercn', models: [] })));
    show();
    const user = setupUser();
    const link = () => screen.queryByRole('link', { name: '去挂载环境变量' });
    await openDraft(user);
    expect(link()).toBeNull();
    await select(user, '客户端类型', 'Qoder CN（本地）');
    expect(link()).toHaveAttribute('href', '/agents/2/edit?workspaceId=1#environment');
    expect(screen.getByText(/QODERCN_PERSONAL_ACCESS_TOKEN/)).toHaveTextContent('QODERCN_SERVICE_ACCOUNT_KEY');
    await select(user, '数字人', 'Reviewer');
    expect(link()).toBeNull();
    await select(user, '客户端类型', 'Qoder（本地）');
    expect(link()).toHaveAttribute('href', '/agents/3/edit?workspaceId=1#environment');
    await select(user, '数字人', 'Writer');
    expect(link()).toHaveAttribute('href', '/agents/4/edit?workspaceId=1#environment');
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
    await select(user, '客户端类型', cloudLabel);
    expect(link()).toBeNull();
  });

  it('defaults concurrency to 10 with the widened upper bound', async () => {
    show();
    const user = setupUser();
    await openDraft(user);
    const concurrency = screen.getByLabelText('最大并发任务数') as HTMLInputElement;
    expect(concurrency).toHaveValue('10');
    expect(concurrency.getAttribute('aria-valuemax') ?? concurrency.getAttribute('max')).toBe('9999');
  });

  it('rejects out-of-range concurrency and localizes validation and help copy', async () => {
    show();
    const user = setupUser();
    await openDraft(user);
    const concurrency = screen.getByLabelText('最大并发任务数') as HTMLInputElement;
    expect(screen.getByText('默认 10，范围 1–9999，重启生效。')).toBeInTheDocument();
    fireEvent.change(concurrency, { target: { value: '10000' } });
    fireEvent.blur(concurrency);
    await waitFor(() => expect(concurrency).toHaveValue('9999'));
    await user.clear(concurrency);
    fireEvent.blur(concurrency);
    expect(await screen.findByText('请输入 1 到 9999 的整数')).toBeInTheDocument();
    try {
      await act(async () => { await i18n.changeLanguage('en-US'); });
      expect(await screen.findByText('Enter an integer from 1 to 9999')).toBeInTheDocument();
      expect(screen.getByText('Default: 10. Range: 1–9999. Takes effect after restart.')).toBeInTheDocument();
      expect(screen.getByLabelText('Maximum concurrent tasks')).toBe(concurrency);
    } finally {
      await act(async () => { await i18n.changeLanguage('zh-CN'); });
    }
  });

  it('submits a borrowed tunnel without manual vault selection, preserving exact retries', async () => {
    const calls: Record<string, unknown>[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => {
      calls.push(await request.json() as Record<string, unknown>);
      return HttpResponse.json({ message: 'temporary failure' }, { status: 503 });
    }));
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'synthetic-session-pat');
    await user.type(screen.getByLabelText('Tunnel ID（可选）'), 'tnl-intranet');
    expect(screen.queryByLabelText(/Vault/i)).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    await waitFor(() => expect(screen.getByRole('button', { name: '创建并启动' })).not.toBeDisabled());
    expect(calls[0]).toHaveProperty('providerTunnelId', 'tnl-intranet');
    expect(calls[0]).not.toHaveProperty('providerVaultIds');
    expect(calls[0]).not.toHaveProperty('executor.providerTunnelId');
    expect(calls[0]).not.toHaveProperty('executor.providerVaultIds');
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(2));
    await waitFor(() => expect(screen.getByRole('button', { name: '创建并启动' })).not.toBeDisabled());
    expect(calls[1]).toEqual(calls[0]);
    await user.clear(screen.getByLabelText('Tunnel ID（可选）'));
    await user.type(screen.getByLabelText('Tunnel ID（可选）'), 'tnl-other');
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(3));
    expect(calls[2].requestId).not.toBe(calls[0].requestId);
    expect(retained(client)).not.toContain('synthetic-session-pat');
  });
  it('clears the borrowed tunnel when QCA account changes and validates its ID', async () => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); show(); await openDraft(user); await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'synthetic-session-pat');
    await user.type(screen.getByLabelText('Tunnel ID（可选）'), 'tnl/unsafe');
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    expect(await screen.findByText('ID 只能包含英文字母、数字、下划线或连字符，长度为 1–128。')).toBeInTheDocument();
    expect(calls).toHaveLength(0);
    await user.clear(screen.getByLabelText('Tunnel ID（可选）'));
    await user.type(screen.getByLabelText('Tunnel ID（可选）'), 'tnl-intranet');
    await user.type(screen.getByLabelText(patLabel), '-changed');
    expect(screen.getByLabelText('Tunnel ID（可选）')).toHaveValue('');
    expect(screen.queryByLabelText(/Vault/i)).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).not.toHaveProperty('providerTunnelId');
    expect(calls[0]).not.toHaveProperty('providerVaultIds');
  });
  it.each(['default', 'selected'])('creates QCA with %s auto and valid PAT without fetching catalogs', async mode => {
    const calls: unknown[] = []; let catalogs = 0;
    server.use(http.post('/api/runtime-instances/9/qca-models', () => { catalogs++; return ok({ models: [] }); }),
      http.post('/api/runtime-instances/9/qca-environments', () => { catalogs++; return ok({ environments: [] }); }),
      http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeDisabled();
    expect(screen.getByLabelText('模型').closest('.ant-select')).toHaveClass('ant-select-disabled');
    await user.type(screen.getByLabelText(patLabel), 'synthetic-no-catalog-pat');
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
    expect(screen.getByLabelText('模型').closest('.ant-select')).not.toHaveClass('ant-select-disabled');
    expect(screen.getByText('默认自动选择模型；可选获取模型列表后选择其他模型。')).toBeInTheDocument();
    if (mode === 'selected') await select(user, '模型', '自动（由云服务选择）');
    else expect(screen.getByText('自动（由云服务选择）', { selector: '.ant-select-selection-placeholder' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).toEqual({ requestId: expect.any(String), agentId: 2, executor: { name: 'Build worker', clientKind: 'QODER_CLOUD_AGENT', model: 'auto', memoryMode: 'platform', maxConcurrentDispatches: 10 }, providerPat: 'synthetic-no-catalog-pat', providerRegion: 'international' });
    expect(catalogs).toBe(0);
    expect(retained(client)).not.toContain('synthetic-no-catalog-pat');
  });
  it.each(['empty', 'error'])('creates QCA with default auto after an %s model refresh', async mode => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/qca-models', () => mode === 'empty' ? ok({ models: [] }) : HttpResponse.json({ success: false, message: 'echo synthetic-refresh-default-pat' })),
      http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); const { client } = show(); await openDraft(user); await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'synthetic-refresh-default-pat');
    await user.click(screen.getByRole('button', { name: fetchLabel }));
    await screen.findByText(mode === 'empty' ? '此账号暂无可用的 QCA 模型，请刷新或检查服务配置。' : 'QCA 模型列表获取失败，请检查 PAT 和服务配置后重试。');
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
    expect(screen.getByLabelText('模型').closest('.ant-select')).not.toHaveClass('ant-select-disabled');
    await select(user, '模型', '自动（由云服务选择）');
    expect(screen.queryByText(/echo synthetic-refresh-default-pat/)).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).toHaveProperty('executor.model', 'auto');
    expect(retained(client)).not.toContain('synthetic-refresh-default-pat');
  });
  it('keeps a selected catalog model blocked during refresh until the user chooses default auto', async () => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); show(); await openDraft(user); await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'synthetic-explicit-auto-pat'); await fetchModels(user);
    await select(user, '模型', 'Cloud ultimate');
    let resolve!: (value: { data: { models: { id: string; name: string }[] } }) => void;
    const post = vi.spyOn(apiClient, 'post').mockImplementationOnce(() => new Promise(done => { resolve = done; }));
    await user.click(screen.getByRole('button', { name: fetchLabel }));
    await waitFor(() => expect(post).toHaveBeenCalledTimes(1));
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeDisabled();
    expect(screen.getByText('Cloud ultimate', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    await select(user, '模型', '自动（由云服务选择）');
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).toHaveProperty('executor.model', 'auto');
    await act(async () => { resolve({ data: { models: [{ id: 'stale-live', name: 'Stale live model' }] } }); });
    expect(screen.queryByText('Stale live model')).not.toBeInTheDocument();
  });
  it.each(['empty', 'selected'])('cancels and reopens an %s QCA draft without circular warnings or retained credentials', async draft => {
    server.use(http.post('/api/runtime-instances/9/qca-environments', () => ok({ environments: [{ id: 'env-live', name: 'Live environment' }] })));
    const user = setupUser();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
    // Match main.tsx: StrictMode's simulated field unmount primes the shared-error meta cache.
    const { unmount } = render(<StrictMode><QueryClientProvider client={client}><MemoryRouter><RuntimeExecutionAgentForm instance={instance} /></MemoryRouter></QueryClientProvider></StrictMode>);
    await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    const pat = 'synthetic-circular-cancel-pat';
    if (draft === 'selected') {
      await user.type(screen.getByLabelText(patLabel), pat);
      await fetchModels(user);
      await select(user, '模型', 'Cloud ultimate');
      await user.click(screen.getByRole('button', { name: '获取/刷新环境' }));
      await waitFor(() => expect(screen.getByLabelText('环境（可选）').closest('.ant-select')).not.toHaveClass('ant-select-disabled'));
      await select(user, '环境（可选）', 'Live environment (env-live)');
    }
    // AntD/rc-field-form use CommonJS; reset that exact warningOnce cache, not the ESM copy.
    createRequire(import.meta.url)('rc-util/lib/warning').resetWarned();
    const consoleError = vi.spyOn(console, 'error'); // Call through: never mute framework diagnostics.
    await user.click(screen.getByRole('button', { name: /取\s*消/ }));
    expect(consoleError.mock.calls.filter(([message]) => message === 'Warning: Warning: There may be circular references')).toEqual([]);
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    await user.click(screen.getByRole('button', { name: '创建执行智能体' }));
    expect(screen.getByLabelText(patLabel)).toHaveValue('');
    expect(screen.getByLabelText('模型').closest('.ant-select')!.querySelector('.ant-select-selection-item')).toBeNull();
    expect(screen.getByLabelText('环境（可选）').closest('.ant-select')!.querySelector('.ant-select-selection-item')).toBeNull();
    expect(screen.getByRole('button', { name: fetchLabel })).toBeDisabled();
    expect(screen.getByRole('button', { name: '获取/刷新环境' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeDisabled();
    expect(screen.getByLabelText('执行智能体名称')).toHaveValue('Build worker');
    expect(retained(client)).not.toContain(pat);
    for (const storage of [localStorage, sessionStorage]) {
      expect(Array.from({ length: storage.length }, (_, i) => storage.getItem(storage.key(i)!)).join('')).not.toContain(pat);
    }
    unmount();
    expect(consoleError.mock.calls.filter(([message]) => message === 'Warning: Warning: There may be circular references')).toEqual([]);
  });
  it('switches local agent memory to QCA without circular metadata warnings', async () => {
    const user = setupUser();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
    render(<StrictMode><QueryClientProvider client={client}><MemoryRouter><RuntimeExecutionAgentForm instance={instance} /></MemoryRouter></QueryClientProvider></StrictMode>);
    await openDraft(user);
    await select(user, '记忆模式', '本机 Agent 记忆');
    createRequire(import.meta.url)('rc-util/lib/warning').resetWarned();
    const consoleError = vi.spyOn(console, 'error');
    await select(user, '客户端类型', cloudLabel);
    expect(screen.getByLabelText('记忆模式').closest('.ant-select')!.querySelector('.ant-select-selection-item')).toHaveTextContent('平台记忆（推荐）');
    expect(consoleError.mock.calls.filter(([message]) => message === 'Warning: Warning: There may be circular references')).toEqual([]);
    expect(screen.getByLabelText(patLabel)).toHaveValue('');
    expect(retained(client)).not.toContain('provider-local');
  });
  it('resets QCA PAT validation on cancel without retaining the invalid draft', async () => {
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    fireEvent.change(screen.getByLabelText(patLabel), { target: { value: 'synthetic invalid pat' } });
    fireEvent.blur(screen.getByLabelText(patLabel));
    await screen.findByText('PAT 不能包含空白字符，且长度不能超过 4096 个字符。');
    await user.click(screen.getByRole('button', { name: /取\s*消/ }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    await user.click(screen.getByRole('button', { name: '创建执行智能体' }));
    expect(screen.getByLabelText(patLabel)).toHaveValue('');
    await waitFor(() => expect(screen.queryByText('PAT 不能包含空白字符，且长度不能超过 4096 个字符。')).not.toBeInTheDocument());
    expect(retained(client)).not.toContain('synthetic invalid pat');
    fireEvent.blur(screen.getByLabelText(patLabel));
    expect(await screen.findByText('请输入个人访问令牌（PAT）。')).toBeInTheDocument();
  });
  it('loads environments independently, keeps the default optional and submits Name(id) selection only at root', async () => {
    const calls: unknown[] = []; const catalogs: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/qca-environments', async ({ request }) => {
      catalogs.push(await request.json()); return ok({ environments: [{ id: 'env-live', name: 'Live environment' }] });
    }), http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    expect(screen.getByRole('button', { name: '获取/刷新环境' })).toBeDisabled();
    await user.type(screen.getByLabelText(patLabel), 'synthetic-env-form-pat');
    await user.click(screen.getByRole('button', { name: '获取/刷新环境' }));
    await waitFor(() => expect(screen.getByLabelText('环境（可选）').closest('.ant-select')).not.toHaveClass('ant-select-disabled'));
    expect(catalogs).toEqual([{ providerPat: 'synthetic-env-form-pat', providerRegion: 'international' }]);
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
    await fetchModels(user);
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
    await select(user, '环境（可选）', 'Live environment (env-live)');
    await fetchModels(user); // Model refresh must not invalidate environments.
    expect(screen.getByText('Live environment (env-live)', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).toHaveProperty('providerEnvironmentId', 'env-live');
    expect(calls[0]).not.toHaveProperty('executor.providerEnvironmentId');
    expect(retained(client)).not.toContain('synthetic-env-form-pat');
  });
  it.each(['empty', 'error', 'cleared'])('permits default environment after %s without invalidating models', async mode => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/qca-environments', () => mode === 'error' ? HttpResponse.json({ success: false, message: 'echo synthetic-env-default-pat' }) : ok({ environments: mode === 'empty' ? [] : [{ id: 'env-live', name: 'Live environment' }] })),
      http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); const { client } = show(); await openDraft(user); await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'synthetic-env-default-pat'); await fetchModels(user);
    await user.click(screen.getByRole('button', { name: '获取/刷新环境' }));
    await waitFor(() => expect(screen.getByRole('button', { name: '获取/刷新环境' })).not.toHaveClass('ant-btn-loading'));
    if (mode === 'cleared') {
      await select(user, '环境（可选）', 'Live environment (env-live)');
      fireEvent.mouseDown(screen.getByLabelText('环境（可选）').closest('.ant-select')!.querySelector('.ant-select-clear')!);
    }
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
    expect(screen.queryByText(/echo synthetic-env-default-pat/)).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).not.toHaveProperty('providerEnvironmentId'); expect(retained(client)).not.toContain('synthetic-env-default-pat');
  });
  it.each(['PAT', 'region', 'endpoint', 'kind', 'workspace', 'runtime', 'close', 'unmount'])('resets environment selection and ignores stale responses after %s changes', async change => {
    server.use(http.post('/api/runtime-instances/9/qca-environments', () => ok({ environments: [{ id: 'env-live', name: 'Live environment' }] })));
    const user = setupUser(); const { client, rerender, unmount } = show(); await openDraft(user); await select(user, '客户端类型', cloudLabel);
    await user.click(screen.getByRole('radio', { name: '自定义 endpoint' })); await user.type(screen.getByLabelText('服务地址'), 'https://qca.example.com');
    await user.type(screen.getByLabelText(patLabel), 'synthetic-env-scope-pat'); await fetchModels(user);
    await user.click(screen.getByRole('button', { name: '获取/刷新环境' }));
    await waitFor(() => expect(screen.getByLabelText('环境（可选）').closest('.ant-select')).not.toHaveClass('ant-select-disabled'));
    await select(user, '环境（可选）', 'Live environment (env-live)');
    let resolve!: (value: { data: { environments: { id: string; name: string }[] } }) => void;
    const post = vi.spyOn(apiClient, 'post').mockImplementationOnce(() => new Promise(done => { resolve = done; }));
    await user.click(screen.getByRole('button', { name: '获取/刷新环境' }));
    await waitFor(() => expect(post).toHaveBeenCalledTimes(1));
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeDisabled();
    const signal = post.mock.calls[0][2]?.signal;
    if (change === 'PAT') fireEvent.change(screen.getByLabelText(patLabel), { target: { value: 'synthetic-env-new-pat' } });
    else if (change === 'region') await user.click(screen.getByRole('radio', { name: 'QCA 国内版' }));
    else if (change === 'endpoint') fireEvent.change(screen.getByLabelText('服务地址'), { target: { value: 'https://new.example.com' } });
    else if (change === 'kind') await select(user, '客户端类型', 'Qoder（本地）');
    else if (change === 'workspace') await act(async () => { useAuthStore.getState().setCurrentWorkspace({ id: 3, name: 'Other', description: '' }, 'ADMIN'); });
    else if (change === 'runtime') rerender(<QueryClientProvider client={client}><MemoryRouter><RuntimeExecutionAgentForm instance={{ ...instance, runtimeInstanceId: '10' }} /></MemoryRouter></QueryClientProvider>);
    else if (change === 'close') { await user.click(screen.getByRole('button', { name: /取\s*消/ })); await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument()); await user.click(screen.getByRole('button', { name: '创建执行智能体' })); }
    else unmount();
    expect(signal?.aborted).toBe(true);
    if (change === 'PAT') { await fetchModels(user); await user.click(screen.getByRole('button', { name: '获取/刷新环境' })); await waitFor(() => expect(screen.getByLabelText('环境（可选）').closest('.ant-select')).not.toHaveClass('ant-select-disabled')); await select(user, '环境（可选）', 'Live environment (env-live)'); }
    await act(async () => { resolve({ data: { environments: [{ id: 'stale-env', name: 'Stale environment' }] } }); });
    expect(screen.queryByText('Stale environment (stale-env)')).not.toBeInTheDocument(); expect(retained(client)).not.toContain('synthetic-env-scope-pat');
    if (change !== 'PAT') expect(screen.queryByText('Live environment (env-live)', { selector: '.ant-select-selection-item' })).not.toBeInTheDocument();
  });
  it('guards environment refresh and selection during paused creation and preserves environment retry identity', async () => {
    const calls: { requestId: string; providerEnvironmentId?: string }[] = []; let catalogs = 0;
    server.use(http.post('/api/runtime-instances/9/qca-environments', () => { catalogs++; return ok({ environments: [{ id: 'env-live', name: 'Live environment' }, { id: 'env-next', name: 'Next environment' }] }); }),
      http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json() as typeof calls[number]); return HttpResponse.json({ success: false, message: 'ambiguous' }); }));
    const user = setupUser(); const { client } = show(); await openDraft(user); await select(user, '客户端类型', cloudLabel); await user.type(screen.getByLabelText(patLabel), 'synthetic-env-pending-pat'); await fetchModels(user);
    await user.click(screen.getByRole('button', { name: '获取/刷新环境' })); await waitFor(() => expect(screen.getByLabelText('环境（可选）').closest('.ant-select')).not.toHaveClass('ant-select-disabled')); await select(user, '环境（可选）', 'Live environment (env-live)');
    onlineManager.setOnline(false); await user.click(screen.getByRole('button', { name: '创建并启动' })); await waitFor(() => expect(client.getMutationCache().getAll().some(m => m.state.isPaused)).toBe(true));
    const button = screen.getByRole('button', { name: '获取/刷新环境' }); expect(button).toBeDisabled(); fireEvent.click(button); expect(catalogs).toBe(1);
    expect(screen.getByLabelText('环境（可选）').closest('.ant-select')).toHaveClass('ant-select-disabled');
    await act(async () => { onlineManager.setOnline(true); await client.resumePausedMutations(); }); await screen.findByText('云端执行智能体创建失败，请检查 PAT 和运行时状态后重试。');
    expect(calls[0].providerEnvironmentId).toBe('env-live'); await user.click(screen.getByRole('button', { name: '创建并启动' })); await waitFor(() => expect(calls).toHaveLength(2)); await waitFor(() => expect(button).not.toBeDisabled()); expect(calls[1]).toEqual(calls[0]);
    await select(user, '环境（可选）', 'Next environment (env-next)'); await user.click(screen.getByRole('button', { name: '创建并启动' })); await waitFor(() => expect(calls).toHaveLength(3)); expect(calls[2].requestId).not.toBe(calls[0].requestId); expect(retained(client)).not.toContain('synthetic-env-pending-pat');
  });
  it('preserves explicit auto after a completed optional refresh omits auto', async () => {
    const bindings: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/qca-models', () => ok({ models: [{ id: 'other', name: 'Other model' }] })),
      http.post('/api/runtime-instances/9/bindings', async ({ request }) => { bindings.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); show(); await openDraft(user); await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'synthetic-optional-auto');
    await select(user, '模型', '自动（由云服务选择）');
    await fetchModels(user);
    expect(screen.getByText('自动（由云服务选择）', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(bindings).toHaveLength(1));
    expect(bindings[0]).toHaveProperty('executor.model', 'auto');
  });
  it('loads only the enabled live catalog with exact credentials and sends a dynamic non-auto selection', async () => {
    const catalogs: { url: string; body: unknown }[] = [];
    const bindings: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/qca-models', async ({ request }) => {
      catalogs.push({ url: request.url, body: await request.json() });
      return ok({ models: [{ id: 'live-first', name: 'First live model' }, { id: 'live-second', name: 'Second live model' }] });
    }), http.post('/api/runtime-instances/9/bindings', async ({ request }) => { bindings.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    expect(screen.getByRole('button', { name: fetchLabel })).toBeDisabled();
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeDisabled();
    await user.click(screen.getByRole('radio', { name: '自定义 endpoint' }));
    await user.type(screen.getByLabelText('服务地址'), 'https://qca.example.com/prefix');
    await user.type(screen.getByLabelText(patLabel), 'test-live-catalog-pat');
    expect(catalogs).toHaveLength(0);
    await fetchModels(user);
    expect(catalogs).toEqual([{ url: expect.stringMatching(/\/api\/runtime-instances\/9\/qca-models$/), body: { providerPat: 'test-live-catalog-pat', providerRegion: 'custom', providerEndpoint: 'https://qca.example.com/prefix' } }]);
    expect(screen.getByText('自动（由云服务选择）', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    await user.click(screen.getByLabelText('模型'));
    expect(screen.queryByText('Cloud auto')).not.toBeInTheDocument();
    expect(screen.queryByText('旗舰')).not.toBeInTheDocument();
    await user.click(screen.getByText('Second live model', { selector: '.ant-select-item-option-content' }));
    expect(client.getMutationCache().getAll()).toHaveLength(0);
    expect(retained(client)).not.toContain('test-live-catalog-pat');
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(bindings).toHaveLength(1));
    expect(bindings[0]).toMatchObject({ executor: { model: 'live-second' }, providerPat: 'test-live-catalog-pat', providerRegion: 'custom', providerEndpoint: 'https://qca.example.com/prefix' });
    expect(retained(client)).not.toContain('test-live-catalog-pat');
  });
  it('blocks catalog refresh while cloud creation is paused and keeps its submitted model', async () => {
    let catalogs = 0;
    const bindings: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/qca-models', () => {
      catalogs++;
      return ok({ models: catalogs === 1 ? [{ id: 'auto', name: 'Cloud auto' }, { id: 'ultimate', name: 'Cloud ultimate' }] : [{ id: 'auto', name: 'Cloud auto' }] });
    }), http.post('/api/runtime-instances/9/bindings', async ({ request }) => { bindings.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-paused-refresh-pat');
    await fetchModels(user);
    await select(user, '模型', 'Cloud ultimate');
    onlineManager.setOnline(false);
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(client.getMutationCache().getAll().some(m => m.state.isPaused)).toBe(true));
    const refresh = screen.getByRole('button', { name: fetchLabel });
    expect(refresh).toBeDisabled();
    await user.click(refresh);
    expect(catalogs).toBe(1);
    await act(async () => { onlineManager.setOnline(true); await client.resumePausedMutations(); });
    await waitFor(() => expect(bindings).toHaveLength(1));
    expect(bindings[0]).toHaveProperty('executor.model', 'ultimate');
    expect(retained(client)).not.toContain('test-paused-refresh-pat');
  });
  it('uses one localized auto option, retains an enabled selection on refresh and replaces a removed selection', async () => {
    let models = [{ id: 'dynamic', name: 'Dynamic model' }, { id: 'auto', name: 'Live auto' }];
    server.use(http.post('/api/runtime-instances/9/qca-models', () => ok({ models })));
    const user = setupUser(); show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-refresh-pat');
    await fetchModels(user);
    expect(screen.getByText('自动（由云服务选择）', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    await user.click(screen.getByLabelText('模型'));
    expect(screen.getAllByText('自动（由云服务选择）', { selector: '.ant-select-item-option-content' })).toHaveLength(1);
    expect(screen.queryByText('Live auto')).not.toBeInTheDocument();
    await user.click(screen.getByText('Dynamic model', { selector: '.ant-select-item-option-content' }));
    await fetchModels(user);
    expect(screen.getByText('Dynamic model', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    models = [{ id: 'replacement', name: 'Replacement model' }];
    await fetchModels(user);
    expect(screen.getByText('自动（由云服务选择）', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
  });
  it('keeps default auto available for empty/error catalogs, sanitizes errors and allows localized retry', async () => {
    let attempt = 0;
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/qca-models', () => {
      attempt++;
      if (attempt === 1) return ok({ models: [] });
      if (attempt === 2) return HttpResponse.json({ success: false, code: '10000', message: 'echo test-empty-pat', data: { providerPat: 'test-empty-pat' } });
      return ok({ models: [{ id: 'retry-live', name: 'Retry live model' }] });
    }), http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-empty-pat');
    await user.click(screen.getByRole('button', { name: fetchLabel }));
    expect(await screen.findByText('此账号暂无可用的 QCA 模型，请刷新或检查服务配置。')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
    await user.click(screen.getByRole('button', { name: fetchLabel }));
    expect(await screen.findByText('QCA 模型列表获取失败，请检查 PAT 和服务配置后重试。')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
    expect(screen.queryByText(/echo test-empty-pat/)).not.toBeInTheDocument();
    expect(retained(client)).not.toContain('test-empty-pat');
    expect(calls).toHaveLength(0);
    try {
      await act(async () => { await i18n.changeLanguage('en-US'); });
      expect(screen.getByText('Could not fetch QCA models. Check the PAT and service configuration, then retry.')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Fetch/refresh models' })).toBeEnabled();
      await user.click(screen.getByRole('button', { name: 'Fetch/refresh models' }));
      await waitFor(() => expect(screen.getByRole('button', { name: 'Create and start' })).toBeEnabled());
      expect(screen.queryByText('Could not fetch QCA models. Check the PAT and service configuration, then retry.')).not.toBeInTheDocument();
    } finally { await act(async () => { await i18n.changeLanguage('zh-CN'); }); }
  });
  it.each(['PAT', 'region', 'endpoint', 'kind', 'workspace', 'runtime', 'close', 'unmount'])('clears the live selection and ignores delayed catalog refresh after %s changes', async change => {
    const user = setupUser(); const { client, rerender, unmount } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.click(screen.getByRole('radio', { name: '自定义 endpoint' }));
    await user.type(screen.getByLabelText('服务地址'), 'https://qca.example.com');
    await user.type(screen.getByLabelText(patLabel), 'test-scope-pat');
    await fetchModels(user);
    await select(user, '模型', 'Cloud ultimate');
    let resolve!: (value: { data: { models: { id: string; name: string }[] } }) => void;
    const post = vi.spyOn(apiClient, 'post').mockImplementationOnce(() => new Promise(done => { resolve = done; }));
    await user.click(screen.getByRole('button', { name: fetchLabel }));
    await waitFor(() => expect(post).toHaveBeenCalledTimes(1));
    expect(screen.getByText('正在获取 QCA 模型…')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeDisabled();
    const signal = post.mock.calls[0][2]?.signal;
    if (change === 'PAT') fireEvent.change(screen.getByLabelText(patLabel), { target: { value: 'test-new-pat' } });
    else if (change === 'region') await user.click(screen.getByRole('radio', { name: 'QCA 国内版' }));
    else if (change === 'endpoint') fireEvent.change(screen.getByLabelText('服务地址'), { target: { value: 'https://new.example.com' } });
    else if (change === 'kind') await select(user, '客户端类型', 'Qoder（本地）');
    else if (change === 'workspace') await act(async () => { useAuthStore.getState().setCurrentWorkspace({ id: 3, name: 'Other', description: '' }, 'ADMIN'); });
    else if (change === 'runtime') rerender(<QueryClientProvider client={client}><MemoryRouter><RuntimeExecutionAgentForm instance={{ ...instance, runtimeInstanceId: '10' }} /></MemoryRouter></QueryClientProvider>);
    else if (change === 'close') {
      await user.click(screen.getByRole('button', { name: /取\s*消/ }));
      await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
      await user.click(screen.getByRole('button', { name: '创建执行智能体' }));
    } else unmount();
    expect(signal?.aborted).toBe(true);
    await act(async () => { resolve({ data: { models: [{ id: 'stale-live', name: 'Stale live model' }] } }); });
    expect(screen.queryByText('Stale live model')).not.toBeInTheDocument();
    expect(screen.queryByText('Cloud ultimate', { selector: '.ant-select-selection-item' })).not.toBeInTheDocument();
    expect(retained(client)).not.toContain('test-scope-pat');
    if (change === 'kind') {
      expect(screen.getByText('Auto', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
      await select(user, '客户端类型', cloudLabel);
    }
    if (['PAT', 'region', 'endpoint'].includes(change)) {
      expect(screen.getByLabelText('模型').closest('.ant-select')!.querySelector('.ant-select-selection-item')).toBeNull();
      expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
    } else if (change !== 'unmount') expect(screen.getByRole('button', { name: '创建并启动' })).toBeDisabled();
  });
  it('does not let an older input-scope response overwrite a newer live catalog', async () => {
    const user = setupUser(); show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-old-fetch-pat');
    let resolve!: (value: { data: { models: { id: string; name: string }[] } }) => void;
    vi.spyOn(apiClient, 'post').mockImplementationOnce(() => new Promise(done => { resolve = done; }));
    await user.click(screen.getByRole('button', { name: fetchLabel }));
    fireEvent.change(screen.getByLabelText(patLabel), { target: { value: 'test-new-fetch-pat' } });
    await fetchModels(user);
    await select(user, '模型', 'Cloud ultimate');
    await act(async () => { resolve({ data: { models: [{ id: 'old-live', name: 'Old live model' }] } }); });
    expect(screen.getByText('Cloud ultimate', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeEnabled();
  });
  it('shows localized QCA MCP guidance across regions without changing local provider fields', async () => {
    const chinese = 'QCA 支持原生技能及可从云端访问的远程 MCP；无法挂载 stdio MCP。内网地址须配置网络连通性；SSE 端点需实际连接验证，不能仅凭配置成功判断可用。';
    const english = 'QCA supports native skills and remote MCP accessible from the cloud; it cannot attach stdio MCP. Private network addresses require network connectivity configuration; SSE endpoints must be verified with an actual connection, not assumed usable from successful configuration alone.';
    server.use(http.get('/api/executor-model-catalogs/qodercn', () => ok({ provider: 'qodercn', models: [{ id: 'auto', name: 'Auto' }] })));
    const user = setupUser(); show(); await openDraft(user);
    expect(screen.queryByText(chinese)).not.toBeInTheDocument();
    await select(user, '客户端类型', 'Qoder CN（本地）');
    expect(screen.queryByText(chinese)).not.toBeInTheDocument();
    expect(screen.getByLabelText('Qoder 模型').closest('.ant-select')).toBeVisible();
    await select(user, '客户端类型', cloudLabel);
    expect(await screen.findByText(chinese)).toBeVisible();
    expect(screen.getByText(chinese).closest('.ant-alert')).toHaveClass('ant-alert-info');
    for (const region of ['QCA 国内版', '自定义 endpoint', 'QCA 国际版']) {
      await user.click(screen.getByRole('radio', { name: region }));
      expect(screen.getByText(chinese)).toBeVisible();
    }
    try {
      await act(async () => { await i18n.changeLanguage('en-US'); });
      expect(screen.getByText(english)).toBeVisible();
      expect(screen.getByLabelText('Execution agent name')).toHaveValue('Build worker');
      for (const provider of ['Qoder (local)', 'Qoder CN (local)']) {
        await select(user, i18n.t('executor:clientKind'), provider);
        expect(screen.queryByText(english)).not.toBeInTheDocument();
        expect(screen.getByLabelText(i18n.t('executor:qoderModel')).closest('.ant-select')).toBeVisible();
        expect(screen.getByLabelText(i18n.t('executor:reasoning')).closest('.ant-select')).toBeVisible();
        expect(screen.getByLabelText(i18n.t('executor:context')).closest('.ant-select')).toBeVisible();
      }
    } finally { await act(async () => { await i18n.changeLanguage('zh-CN'); }); }
  });
  it('offers three QCA regions and sends custom endpoint configuration only', async () => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    expect(screen.getByRole('radio', { name: 'QCA 国际版' })).toBeChecked();
    expect(screen.getByRole('radio', { name: 'QCA 国内版' })).toBeInTheDocument();
    expect(screen.getByRole('radio', { name: '自定义 endpoint' })).toBeInTheDocument();
    expect(screen.queryByLabelText('服务地址')).not.toBeInTheDocument();
    await user.click(screen.getByRole('radio', { name: '自定义 endpoint' }));
    await user.type(screen.getByLabelText('服务地址'), 'https://qca.example.com/prefix');
    await user.type(screen.getByLabelText(patLabel), 'test-custom-pat');
    await fetchModels(user);
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).toMatchObject({ providerRegion: 'custom', providerEndpoint: 'https://qca.example.com/prefix', providerPat: 'test-custom-pat' });
    expect(calls[0]).toHaveProperty('executor', { name: 'Build worker', clientKind: 'QODER_CLOUD_AGENT', model: 'auto', memoryMode: 'platform', maxConcurrentDispatches: 10 });
  });
  it('sends China without a stale custom endpoint and keeps local requests unchanged', async () => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.click(screen.getByRole('radio', { name: '自定义 endpoint' }));
    await user.type(screen.getByLabelText('服务地址'), 'https://qca.example.com');
    await user.click(screen.getByRole('radio', { name: 'QCA 国内版' }));
    expect(screen.queryByLabelText('服务地址')).not.toBeInTheDocument();
    await user.type(screen.getByLabelText(patLabel), 'test-china-pat');
    await fetchModels(user);
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).toMatchObject({ providerRegion: 'china' });
    expect(calls[0]).not.toHaveProperty('providerEndpoint');
  });
  it.each(['http://qca.example.com', 'https://user@qca.example.com', 'https://qca.example.com?x=1', 'https://127.0.0.1', 'https://169.254.169.254'])('rejects unsafe custom endpoint %s without sending credentials', async (endpoint) => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.click(screen.getByRole('radio', { name: '自定义 endpoint' }));
    await user.type(screen.getByLabelText('服务地址'), endpoint);
    await user.type(screen.getByLabelText(patLabel), 'test-validation-pat');
    fireEvent.blur(screen.getByLabelText('服务地址'));
    expect(screen.getByRole('button', { name: fetchLabel })).toBeDisabled();
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeDisabled();
    expect(await screen.findByText('请输入安全的 HTTPS 服务地址，不能包含凭证、查询参数或片段，也不能指向本机或元数据地址。')).toBeInTheDocument();
    expect(calls).toHaveLength(0);
  });
  it.each(['QODER_CLI', 'QODER_CN_CLI'])('sends the original validated %s snapshot after offline edits without retaining credentials', async (clientKind) => {
    const calls: unknown[] = [];
    server.use(http.get('/api/executor-model-catalogs/:provider', ({ params }) => ok({ provider: params.provider, models: [{ id: 'auto', name: 'Auto' }, { id: 'ultimate', name: '旗舰' }] })),
      http.post('/api/runtime-instances/9/bindings', async ({ request }) => {
        calls.push(await request.json());
        return HttpResponse.json({ success: false, code: '10000', message: 'local snapshot failure' });
      }));
    const user = setupUser(); const { client } = show(); await openDraft(user);
    // A previous cloud draft must not contribute credentials to a local snapshot.
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-old-cloud-pat');
    await select(user, '客户端类型', clientKind === 'QODER_CN_CLI' ? 'Qoder CN（本地）' : 'Qoder（本地）');
    await select(user, 'Qoder 模型', '旗舰');
    await select(user, '推理强度', '低');
    await select(user, '上下文窗口', '1M');
    await select(user, '记忆模式', '本机 Agent 记忆');
    fireEvent.change(screen.getByLabelText('最大并发任务数'), { target: { value: '7' } });
    const executor = { name: 'Build worker', clientKind, memoryMode: 'provider-local', maxConcurrentDispatches: 7, model: 'ultimate', reasoningEffort: 'low', contextWindow: '1000000' };
    const nameInput = screen.getByLabelText('执行智能体名称');
    onlineManager.setOnline(false);
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(client.getMutationCache().getAll()[0]?.state.isPaused).toBe(true));
    fireEvent.change(nameInput, { target: { value: 'Edited while offline' } });
    fireEvent.change(screen.getByLabelText('最大并发任务数'), { target: { value: '3' } });
    expect(nameInput).toHaveValue('Edited while offline');
    await act(async () => { onlineManager.setOnline(true); await client.resumePausedMutations(); });
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).toEqual({ requestId: expect.any(String), agentId: 2, executor });
    expect(nameInput).not.toBeDisabled();
    expect(client.getMutationCache().getAll()[0].state.variables).toEqual({ type: 'local', values: { agentId: 2, ...executor } });
    expect(JSON.stringify([client.getMutationCache().getAll().map(m => m.state), client.getQueryCache().getAll().map(q => [q.queryKey, q.state])])).not.toContain('test-old-cloud-pat');
    expect(await screen.findByText('local snapshot failure')).toBeInTheDocument();
  });
  it.each([
    ['Claude Code（本地）', 'CLAUDE_CODE'],
    ['Codex CLI（本地）', 'CODEX_CLI'],
  ])('submits %s without Qoder catalog lookup or model fields and retries with the same request ID', async (label, clientKind) => {
    const catalogs: string[] = [];
    const calls: { requestId: string; agentId: number; executor: Record<string, unknown> }[] = [];
    server.use(
      http.get('/api/executor-model-catalogs/:provider', ({ params }) => {
        catalogs.push(String(params.provider));
        return ok({ provider: params.provider, models: [{ id: 'auto', name: 'Auto' }] });
      }),
      http.post('/api/runtime-instances/9/bindings', async ({ request }) => {
        calls.push(await request.json() as { requestId: string; agentId: number; executor: Record<string, unknown> });
        return calls.length === 1
          ? HttpResponse.json({ success: false, code: '10000', message: 'retry binding' })
          : ok({ executorId: '50' });
      }),
    );
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await waitFor(() => expect(catalogs).toEqual(['qoder']));
    await select(user, '客户端类型', label);
    expect(screen.queryByLabelText('Qoder 模型')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('推理强度')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('上下文窗口')).not.toBeInTheDocument();
    const submit = screen.getByRole('button', { name: '创建并启动' });
    await user.click(submit);
    await waitFor(() => expect(calls).toHaveLength(1));
    const executor = { name: 'Build worker', clientKind, memoryMode: 'platform', maxConcurrentDispatches: 10 };
    expect(calls[0]).toEqual({ requestId: expect.any(String), agentId: 2, executor });
    expect(calls[0].executor).not.toHaveProperty('model');
    expect(calls[0].executor).not.toHaveProperty('reasoningEffort');
    expect(calls[0].executor).not.toHaveProperty('contextWindow');
    expect(client.getMutationCache().getAll()[0].state.variables).toEqual({ type: 'local', values: { agentId: 2, ...executor } });
    expect(catalogs).toEqual(['qoder']);

    await screen.findByText('retry binding');
    await waitFor(() => expect(submit).not.toHaveClass('ant-btn-loading'));
    await user.click(submit);
    await waitFor(() => expect(calls).toHaveLength(2));
    expect(calls[1]).toEqual(calls[0]);
    expect(catalogs).toEqual(['qoder']);
  });

  it('localizes Claude Code and Codex CLI provider labels in English and Chinese', async () => {
    const user = setupUser(); show(); await openDraft(user);
    try {
      await act(async () => { await i18n.changeLanguage('en-US'); });
      await select(user, 'Client type', 'Claude Code (local)');
      expect(screen.getByText('Claude Code (local)', { selector: '.ant-select-selection-item' })).toBeVisible();
      await select(user, 'Client type', 'Codex CLI (local)');
      expect(screen.getByText('Codex CLI (local)', { selector: '.ant-select-selection-item' })).toBeVisible();
      await act(async () => { await i18n.changeLanguage('zh-CN'); });
      expect(screen.getByText('Codex CLI（本地）', { selector: '.ant-select-selection-item' })).toBeVisible();
    } finally { await act(async () => { await i18n.changeLanguage('zh-CN'); }); }
  });

  it('keeps local fields editable while a submission is paused', async () => {
    const user = setupUser(); const { client, unmount } = show(); await openDraft(user);
    onlineManager.setOnline(false);
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(client.getMutationCache().getAll()[0]?.state.isPaused).toBe(true));
    expect(screen.getByLabelText('执行智能体名称')).not.toBeDisabled();
    expect(screen.getByLabelText('最大并发任务数')).not.toBeDisabled();
    await user.type(screen.getByLabelText('执行智能体名称'), ' edited');
    expect(screen.getByLabelText('执行智能体名称')).toHaveValue('Build worker edited');
    // Do not resume this local request merely to clean up the editability assertion.
    unmount(); client.clear();
  });
  it('retains the same local request ID after an ambiguous failure, cancel and unchanged draft reopen', async () => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => {
      calls.push(await request.json());
      return calls.length === 1 ? HttpResponse.error() : ok({ executorId: '50' });
    }));
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(client.getMutationCache().getAll()[0]?.state.status).toBe('error'));
    const error = client.getMutationCache().getAll()[0].state.error!;
    expect(await screen.findByText(error.message)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /取\s*消/ }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    await user.click(screen.getByRole('button', { name: '创建执行智能体' }));
    expect(screen.getByLabelText('执行智能体名称')).toHaveValue('Build worker');
    expect(screen.getByText(error.message)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(2));
    expect(calls[1]).toEqual(calls[0]);
  });
  it('retains local errors and retry identity across ordinary local client changes', async () => {
    const calls: unknown[] = [];
    server.use(http.get('/api/executor-model-catalogs/qodercn', () => ok({ provider: 'qodercn', models: [{ id: 'auto', name: 'Auto' }] })),
      http.post('/api/runtime-instances/9/bindings', async ({ request }) => {
        calls.push(await request.json());
        return HttpResponse.json({ success: false, code: '10000', message: 'local binding error' });
      }));
    const user = setupUser(); show(); await openDraft(user);
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await screen.findByText('local binding error');
    await select(user, '客户端类型', 'Qoder CN（本地）');
    expect(screen.getByText('local binding error')).toBeInTheDocument();
    await select(user, '客户端类型', 'Qoder（本地）');
    expect(screen.getByText('local binding error')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(2));
    expect(calls[1]).toEqual(calls[0]);
  });
  it('does not post an offline cloud submission after its form unmounts and connectivity returns', async () => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); const { client, rerender } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-abandoned-pat');
    await fetchModels(user);
    onlineManager.setOnline(false);
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(client.getMutationCache().getAll()[0]?.state.isPaused).toBe(true));
    expect(JSON.stringify(client.getMutationCache().getAll().map(m => m.state))).not.toContain('test-abandoned-pat');
    rerender(<QueryClientProvider client={client}><MemoryRouter /></QueryClientProvider>);
    await act(async () => { onlineManager.setOnline(true); await client.resumePausedMutations(); });
    await waitFor(() => expect(client.getMutationCache().getAll()[0]?.state.status).not.toBe('pending'));
    expect(calls).toHaveLength(0);
    expect(client.getMutationCache().getAll()[0].state.error?.message).toBe('云端执行智能体创建失败，请检查 PAT 和运行时状态后重试。');
  });
  it.each(['unmount', 'workspace', 'runtime'])('does not post captured cloud credentials if %s occurs during a delayed digest', async (change) => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/:runtime/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    let resolveDigest!: (digest: ArrayBuffer) => void;
    const digest = vi.spyOn(crypto.subtle, 'digest').mockImplementationOnce(() => new Promise<ArrayBuffer>(resolve => { resolveDigest = resolve; }));
    const user = setupUser(); const { client, rerender } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-delayed-pat');
    await fetchModels(user);
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(digest).toHaveBeenCalledTimes(1));
    await act(async () => {
      if (change === 'workspace') useAuthStore.getState().setCurrentWorkspace({ id: 3, name: 'Other', description: '' }, 'ADMIN');
      else rerender(<QueryClientProvider client={client}><MemoryRouter>{change === 'runtime' && <RuntimeExecutionAgentForm instance={{ ...instance, runtimeInstanceId: '10' }} />}</MemoryRouter></QueryClientProvider>);
    });
    await act(async () => { resolveDigest(new ArrayBuffer(32)); });
    await waitFor(() => expect(client.getMutationCache().getAll()[0]?.state.status).not.toBe('pending'));
    expect(calls).toHaveLength(0);
    expect(client.getMutationCache().getAll()[0].state.error?.message).toBe('云端执行智能体创建失败，请检查 PAT 和运行时状态后重试。');
    expect(JSON.stringify(client.getMutationCache().getAll().map(m => m.state))).not.toContain('test-delayed-pat');
  });
  it.each(['', 'invalid token', 'x'.repeat(4097)])('revalidates cloud PAT before executing a paused submission (case %#)', async (pat) => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const digest = vi.spyOn(crypto.subtle, 'digest');
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-paused-pat');
    await fetchModels(user);
    onlineManager.setOnline(false);
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(client.getMutationCache().getAll()[0]?.state.isPaused).toBe(true));
    expect(screen.getByLabelText(patLabel)).toBeDisabled();
    expect(screen.getByLabelText('执行智能体名称')).toBeDisabled();
    fireEvent.change(screen.getByLabelText(patLabel), { target: { value: pat } });
    await act(async () => { onlineManager.setOnline(true); await client.resumePausedMutations(); });
    await waitFor(() => expect(client.getMutationCache().getAll()[0]?.state.status).not.toBe('pending'));
    expect(calls).toHaveLength(0);
    expect(digest).not.toHaveBeenCalled();
    expect(await screen.findByText('云端执行智能体创建失败，请检查 PAT 和运行时状态后重试。')).toBeInTheDocument();
  });
  it('submits all original executor configuration and retries the same request without a second startup command', async () => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => {
      calls.push(await request.json());
      return calls.length === 1 ? HttpResponse.json({ success: false, code: '10000', message: 'retry binding' }) : ok({ executorId: '50' });
    }));
    const user = setupUser(); const { client } = show();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await user.click(screen.getByRole('button', { name: '创建执行智能体' }));
    await user.click(screen.getByLabelText('数字人'));
    await user.click(await screen.findByText('Developer'));
    await user.type(screen.getByLabelText('执行智能体名称'), 'Build worker');
    const submit = screen.getByRole('button', { name: '创建并启动' });
    await user.click(submit);
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).toEqual({ requestId: expect.any(String), agentId: 2, executor: { name: 'Build worker', clientKind: 'QODER_CLI', memoryMode: 'platform', maxConcurrentDispatches: 10, model: 'auto', reasoningEffort: 'medium', contextWindow: '260000' } });
    await screen.findByText('retry binding');
    await user.click(submit);
    await waitFor(() => expect(calls).toHaveLength(2));
    expect(calls[1]).toEqual(calls[0]);
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(invalidate.mock.calls).toEqual([[{ queryKey: ['runtime', 1, '9'] }], [{ queryKey: ['executors'] }]]);
    expect(screen.queryByRole('button', { name: '复制启动命令' })).not.toBeInTheDocument();
  });
  it('offers QCA with a password PAT instead of local catalogs or reasoning/context controls', async () => {
    const catalogs: string[] = [];
    server.use(http.get('/api/executor-model-catalogs/:provider', ({ params }) => {
      catalogs.push(String(params.provider));
      return ok({ provider: params.provider, models: [{ id: 'auto', name: 'Auto' }] });
    }));
    const user = setupUser(); show(); await openDraft(user);
    await waitFor(() => expect(catalogs).toEqual(['qoder']));
    await select(user, '客户端类型', cloudLabel);
    expect(screen.getByLabelText(patLabel)).toHaveAttribute('type', 'password');
    expect(screen.queryByLabelText('Qoder 模型')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('推理强度')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('上下文窗口')).not.toBeInTheDocument();
    expect(screen.getByLabelText('模型').closest('.ant-select')).toBeVisible();
    expect(screen.getByRole('button', { name: fetchLabel })).toBeDisabled();
    expect(screen.getByText('自动（由云服务选择）', { selector: '.ant-select-selection-placeholder' })).toBeInTheDocument();
    await user.click(screen.getByLabelText('记忆模式'));
    expect(screen.queryByText('本机 Agent 记忆')).not.toBeInTheDocument();
    expect(await screen.findByText('关闭记忆', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
    expect(catalogs).toEqual(['qoder']);
    expect(screen.getByLabelText('最大并发任务数')).toHaveValue('10');
  });
  it.each(['', '   ', 'invalid token', 'x'.repeat(4097)])('rejects a missing, whitespace or oversized PAT (case %#)', async (pat) => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    fireEvent.change(screen.getByLabelText(patLabel), { target: { value: pat } });
    fireEvent.blur(screen.getByLabelText(patLabel));
    expect(screen.getByRole('button', { name: fetchLabel })).toBeDisabled();
    expect(screen.getByRole('button', { name: '创建并启动' })).toBeDisabled();
    expect(await screen.findByText(pat ? 'PAT 不能包含空白字符，且长度不能超过 4096 个字符。' : '请输入个人访问令牌（PAT）。')).toBeInTheDocument();
    expect(calls).toHaveLength(0);
  });
  it('posts the PAT outside executor with provider auto and no hidden local fields, then clears on success', async () => {
    const calls: unknown[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); const { client } = show(); await openDraft(user);
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-pat-separate');
    await fetchModels(user);
    await select(user, '记忆模式', '关闭记忆');
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).toEqual({ requestId: expect.any(String), agentId: 2, executor: { name: 'Build worker', clientKind: 'QODER_CLOUD_AGENT', model: 'auto', memoryMode: 'none', maxConcurrentDispatches: 10 }, providerPat: 'test-pat-separate', providerRegion: 'international' });
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(JSON.stringify(client.getMutationCache().getAll().map(m => m.state))).not.toContain('test-pat-separate');
    expect(client.getMutationCache().getAll()[0].state.variables).toEqual({ type: 'cloud', workspace: 1, runtimeInstanceId: '9', clientKind: 'QODER_CLOUD_AGENT', scope: expect.any(Number) });
    expect(invalidate.mock.calls).toEqual([[{ queryKey: ['runtime', 1, '9'] }], [{ queryKey: ['executors'] }], [{ queryKey: ['agent-runtime-bindings', 1] }]]);
    await user.click(screen.getByRole('button', { name: '创建执行智能体' }));
    await select(user, '客户端类型', cloudLabel);
    expect(screen.getByLabelText(patLabel)).toHaveValue('');
  });
  it('clears hidden credentials on switch-back while preserving local model/configuration and payload', async () => {
    const calls: unknown[] = [];
    server.use(http.get('/api/executor-model-catalogs/qoder', () => ok({ provider: 'qoder', models: [{ id: 'auto', name: 'Auto' }, { id: 'ultimate', name: '旗舰' }] })),
      http.post('/api/runtime-instances/9/qca-models', () => ok({ models: [{ id: 'cloud-only-id', name: 'Cloud-only model' }] })),
      http.post('/api/runtime-instances/9/qca-environments', () => ok({ environments: [{ id: 'env-live', name: 'Live environment' }] })),
      http.post('/api/runtime-instances/9/bindings', async ({ request }) => { calls.push(await request.json()); return ok({ executorId: '50' }); }));
    const user = setupUser(); show(); await openDraft(user);
    await select(user, 'Qoder 模型', '旗舰');
    await select(user, '推理强度', '低');
    await select(user, '上下文窗口', '1M');
    await select(user, '记忆模式', '本机 Agent 记忆');
    await select(user, '客户端类型', cloudLabel);
    expect(screen.getByText('平台记忆（推荐）', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    await user.type(screen.getByLabelText(patLabel), 'test-hidden-pat');
    await fetchModels(user);
    await select(user, '模型', 'Cloud-only model');
    expect(screen.getByText('Cloud-only model', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '获取/刷新环境' }));
    await waitFor(() => expect(screen.getByLabelText('环境（可选）').closest('.ant-select')).not.toHaveClass('ant-select-disabled'));
    await select(user, '环境（可选）', 'Live environment (env-live)');
    await select(user, '客户端类型', 'Qoder（本地）');
    expect(screen.queryByLabelText(patLabel)).not.toBeInTheDocument();
    expect(screen.getByText('旗舰')).toBeInTheDocument();
    expect(screen.getByText('低')).toBeInTheDocument();
    expect(screen.getByText('1M')).toBeInTheDocument();
    await select(user, '客户端类型', cloudLabel);
    expect(screen.getByLabelText(patLabel)).toHaveValue('');
    await select(user, '客户端类型', 'Qoder（本地）');
    await user.click(screen.getByRole('button', { name: '创建并启动' }));
    await waitFor(() => expect(calls).toHaveLength(1));
    expect(calls[0]).toEqual({ requestId: expect.any(String), agentId: 2, executor: { name: 'Build worker', clientKind: 'QODER_CLI', model: 'ultimate', memoryMode: 'platform', maxConcurrentDispatches: 10, reasoningEffort: 'low', contextWindow: '1000000' } });
    // Budget for the full local/cloud round trip under parallel suite load;
    // individual interaction and waitFor deadlines remain unchanged.
  }, 10_000);
  it('reuses an unchanged credential retry identity, changes it for a new PAT, and keeps caches/errors safe', async () => {
    const calls: { requestId: string }[] = [];
    server.use(http.post('/api/runtime-instances/9/bindings', async ({ request }) => {
      calls.push(await request.json() as { requestId: string });
      return HttpResponse.json({ success: false, code: '10000', message: 'provider echoed test-retry-pat' });
    }));
    const user = setupUser(); const { client } = show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-retry-pat');
    await fetchModels(user);
    const submit = screen.getByRole('button', { name: '创建并启动' });
    await user.click(submit);
    await screen.findByText('云端执行智能体创建失败，请检查 PAT 和运行时状态后重试。');
    expect(screen.queryByText(/provider echoed/)).not.toBeInTheDocument();
    const retained = () => JSON.stringify([client.getMutationCache().getAll().map(m => m.state), client.getQueryCache().getAll().map(q => [q.queryKey, q.state])]);
    expect(retained()).not.toContain('test-retry-pat');
    expect(Array.from({ length: localStorage.length }, (_, i) => localStorage.getItem(localStorage.key(i)!)).join('')).not.toContain('test-retry-pat');
    await user.click(submit);
    await waitFor(() => expect(calls).toHaveLength(2));
    await waitFor(() => expect(submit).not.toHaveClass('ant-btn-loading'));
    expect(calls[1]).toEqual(calls[0]);
    await select(user, '模型', 'Cloud ultimate');
    await user.click(submit);
    await waitFor(() => expect(calls).toHaveLength(3));
    await waitFor(() => expect(submit).not.toHaveClass('ant-btn-loading'));
    expect(calls[2]).toMatchObject({ executor: { model: 'ultimate' } });
    expect(calls[2].requestId).not.toBe(calls[0].requestId);
    await user.clear(screen.getByLabelText(patLabel));
    await user.type(screen.getByLabelText(patLabel), 'test-replaced-pat');
    expect(screen.getByLabelText('模型').closest('.ant-select')!.querySelector('.ant-select-selection-item')).toBeNull();
    expect(submit).toBeEnabled();
    await fetchModels(user);
    await user.click(submit);
    await waitFor(() => expect(calls).toHaveLength(4));
    await waitFor(() => expect(submit).not.toHaveClass('ant-btn-loading'));
    expect(calls[3].requestId).not.toBe(calls[0].requestId);
    expect(calls[3].requestId).not.toBe(calls[2].requestId);
    expect(retained()).not.toContain('test-replaced-pat');
    await user.click(screen.getByRole('button', { name: /取\s*消/ }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    await user.click(screen.getByRole('button', { name: '创建执行智能体' }));
    await select(user, '客户端类型', cloudLabel);
    expect(screen.getByLabelText(patLabel)).toHaveValue('');
    expect(screen.queryByText('云端执行智能体创建失败，请检查 PAT 和运行时状态后重试。')).not.toBeInTheDocument();
  });
  it('translates QCA labels and validation in place in English and Chinese', async () => {
    const user = setupUser(); show(); await openDraft(user);
    await select(user, '客户端类型', cloudLabel);
    fireEvent.blur(screen.getByLabelText(patLabel));
    await screen.findByText('请输入个人访问令牌（PAT）。');
    try {
      await act(async () => { await i18n.changeLanguage('en-US'); });
      expect(await screen.findByText('Enter a personal access token (PAT).')).toBeInTheDocument();
      expect(screen.getByLabelText('Personal access token (PAT)')).toHaveAttribute('type', 'password');
      expect(screen.getByText('Qoder Cloud Agent (QCA)', { selector: '.ant-select-selection-item' })).toBeVisible();
      expect(screen.getByRole('radio', { name: 'QCA international' })).toBeInTheDocument();
      expect(screen.getByRole('radio', { name: 'QCA China' })).toBeInTheDocument();
      expect(screen.getByRole('radio', { name: 'Custom endpoint' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Fetch/refresh models' })).toBeDisabled();
      expect(screen.getByRole('button', { name: 'Fetch/refresh environments' })).toBeDisabled();
      expect(screen.getByLabelText('Environment (optional)').closest('.ant-select')).toBeVisible();
      expect(screen.getByText('Optionally select an existing environment; leave empty to keep the default behavior. Task sessions will use the selected environment ID.')).toBeInTheDocument();
      expect(screen.getByLabelText('Model').closest('.ant-select')).toBeVisible();
      expect(screen.getByText('Automatic model selection is the default; optionally fetch the model list to select another model.')).toBeInTheDocument();
      expect(screen.getByText('Auto (selected by the cloud provider)', { selector: '.ant-select-selection-placeholder' })).toBeInTheDocument();
    } finally { await act(async () => { await i18n.changeLanguage('zh-CN'); }); }
  });
  it('preserves the original local cancel draft behavior while clearing credentials on cloud cancel', async () => {
    const user = setupUser(); show(); await openDraft(user);
    await select(user, '推理强度', '低');
    await select(user, '上下文窗口', '1M');
    await user.click(screen.getByRole('button', { name: /取\s*消/ }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    await user.click(screen.getByRole('button', { name: '创建执行智能体' }));
    expect(screen.getByLabelText('执行智能体名称')).toHaveValue('Build worker');
    expect(screen.getByText('低', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    expect(screen.getByText('1M', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
    await select(user, '客户端类型', cloudLabel);
    await user.type(screen.getByLabelText(patLabel), 'test-cancel-pat');
    await user.click(screen.getByRole('button', { name: /取\s*消/ }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    await user.click(screen.getByRole('button', { name: '创建执行智能体' }));
    expect(screen.getByLabelText(patLabel)).toHaveValue('');
  });
  it('does not create a managed execution agent before runtime readiness', () => {
    show({ ...instance, managerOnline: false });
    expect(screen.getByRole('button', { name: '创建执行智能体' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '创建执行智能体' })).toHaveAccessibleDescription('请先连接运行时，在线后即可创建执行智能体。');
    expect(screen.getByText('请先连接运行时，在线后即可创建执行智能体。')).toBeInTheDocument();
  });
});
