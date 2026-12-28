import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ReactElement } from 'react';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { Link, MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { http, HttpResponse } from 'msw';
import { server } from '@/test/mocks/server';
import {
  AppLayout,
  getWorkspaceDeepLinkId,
} from './AppLayout';
import { useAuthStore } from '@/shared/auth/store';
import { refreshCurrentMembership } from '@/shared/auth/refreshCurrentMembership';
import { DisplayModeProvider, useDisplayMode } from '@/shared/layout/DisplayModeProvider';
import { fireEvent } from '@testing-library/react';

vi.mock('@/shared/ui/NotificationBell', () => ({
  NotificationBell: () => <div data-testid="notification-bell">bell</div>,
}));
// 提醒宿主自带实时订阅与计时，布局用例不关心它；它有自己的组件测试。
vi.mock('@/features/notification/NotificationReminderHost', () => ({
  NotificationReminderHost: () => null,
}));
vi.mock('@/shared/auth/refreshCurrentMembership', () => ({
  refreshCurrentMembership: vi.fn(),
}));

function renderWithQueryClient(ui: ReactElement) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return {
    queryClient,
    ...render(
      <QueryClientProvider client={queryClient}>
        {ui}
      </QueryClientProvider>,
    ),
  };
}

function LocationProbe() {
  const location = useLocation();
  return <div data-testid="location-probe">{location.pathname}{location.search}</div>;
}

function renderLayout(initialEntry: string) {
  return renderWithQueryClient(
    <MemoryRouter initialEntries={[initialEntry]}>
      <Routes>
        <Route element={<AppLayout />}>
          <Route path="*" element={<div data-testid="page-body">页面</div>} />
        </Route>
      </Routes>
    </MemoryRouter>,
  );
}

describe('AppLayout', () => {
  afterEach(() => { vi.restoreAllMocks(); });
  beforeEach(() => {
    useAuthStore.getState().clear();
    vi.clearAllMocks();
    localStorage.removeItem('autowonder.sidebar.collapsed');
    localStorage.removeItem('autowonder.sidebar.lastSettingsPath');
    localStorage.removeItem('autowonder.ui.layout.user.anonymous');
    localStorage.removeItem('autowonder.ui.layout.user.7');
    localStorage.removeItem('autowonder.mcpSkillEntry.hintSeen');
  });

  it('preserves the routed form while switching navigation presentation', async () => {
    vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue('Mozilla/5.0 (iPhone) Mobile');
    localStorage.setItem('autowonder.ui.layout.user.anonymous', 'desktop');
    function FormPage() {
      const { setMode } = useDisplayMode();
      return <><input aria-label="unsaved form" defaultValue="" /><button onClick={() => setMode('mobile')}>mobile mode</button><button onClick={() => setMode('desktop')}>desktop mode</button></>;
    }
    renderWithQueryClient(<DisplayModeProvider><MemoryRouter initialEntries={['/workitems/new?draft=7']}>
      <Routes><Route element={<AppLayout />}><Route path="/workitems/new" element={<FormPage />} /></Route></Routes>
    </MemoryRouter></DisplayModeProvider>);
    const input = screen.getByRole('textbox', { name: 'unsaved form' });
    fireEvent.change(input, { target: { value: 'keep this draft' } });
    fireEvent.click(screen.getByRole('button', { name: 'mobile mode' }));
    const nav = screen.getByRole('navigation', { name: '主导航' });
    expect(within(nav).getAllByRole('link').map(link => link.getAttribute('href'))).toEqual(['/workbench', '/chief', '/workitems', '/settings']);
    expect(screen.getByRole('textbox', { name: 'unsaved form' })).toBe(input);
    fireEvent.click(screen.getByRole('button', { name: 'desktop mode' }));
    expect(screen.getByRole('textbox', { name: 'unsaved form' })).toBe(input);
    expect(input).toHaveValue('keep this draft');
  });

  it('shows the header switch only in the mobile UI so desktop recovery has a single entry', () => {
    vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue('Mozilla/5.0 (iPhone) Mobile');
    renderWithQueryClient(<DisplayModeProvider><MemoryRouter initialEntries={['/workbench']}>
      <Routes><Route element={<AppLayout />}><Route path="/workbench" element={<div>body</div>} /></Route></Routes>
    </MemoryRouter></DisplayModeProvider>);
    fireEvent.click(screen.getByRole('button', { name: '切换为电脑版' }));
    expect(document.documentElement).toHaveAttribute('data-ui-layout', 'desktop');
    expect(screen.queryByRole('button', { name: '切换为手机版' })).not.toBeInTheDocument();
    expect(document.querySelector('.aw-page-header .aw-display-mode-switch')).toBeNull();
  });

  it.each(['/chief', '/chief/'])('gives %s the Chief full-page space instead of an empty content frame', async path => {
    useAuthStore.getState().setUser({ id: 7, username: 'owner', nickname: 'Owner', email: '' });
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Project', description: '' }, 'ADMIN');
    renderLayout(path);
    expect(await screen.findByRole('region', { name: 'Chief of Staff' })).toBeInTheDocument();
    expect(document.querySelector('main.aw-content')).toHaveAttribute('hidden');
    expect(document.querySelector('.aw-content-frame')).toBeNull();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('keeps the header on public help without platform navigation or workspace refresh', async () => {
    renderWithQueryClient(
      <MemoryRouter initialEntries={['/help?workspaceId=99']}>
        <Routes>
          <Route element={<AppLayout helpCenter />}>
            <Route path="/help" element={<h1>帮助正文</h1>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );
    expect(screen.getByRole('heading', { name: '帮助正文' })).toBeInTheDocument();
    expect(await screen.findByRole('link', { name: /返回工单列表/ })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: '帮助中心' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '打开 Chief' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: /登\s*录/ })).toBeInTheDocument();
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /菜单/ })).not.toBeInTheDocument();
    window.dispatchEvent(new Event('focus'));
    await waitFor(() => expect(refreshCurrentMembership).not.toHaveBeenCalled());
  });

  it.each(['anonymous', 'without-workspace', 'read-only-workspace'] as const)('keeps mobile help navigation within the %s session boundary', async session => {
    vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue('Mozilla/5.0 (iPhone) Mobile');
    if (session !== 'anonymous') useAuthStore.getState().setUser({ id: 7, username: 'owner', nickname: 'Owner', email: '' });
    if (session === 'read-only-workspace') useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'Project', description: '' }, 'READ_ONLY');
    const key = `autowonder.ui.layout.user.${session === 'anonymous' ? 'anonymous' : '7'}`;
    localStorage.setItem(key, 'mobile');
    try {
      renderWithQueryClient(<DisplayModeProvider><MemoryRouter initialEntries={['/help']}>
        <Routes><Route element={<AppLayout helpCenter />}><Route path="/help" element={<h1>帮助正文</h1>} /></Route></Routes>
      </MemoryRouter></DisplayModeProvider>);
      expect(screen.getByRole('heading', { name: '帮助正文' })).toBeInTheDocument();
      const nav = screen.queryByRole('navigation', { name: '主导航' });
      if (session === 'read-only-workspace') {
        expect(nav).toBeInTheDocument();
        expect(within(nav!).getAllByRole('link').map(link => link.getAttribute('href'))).toEqual(['/workbench', '/chief', '/workitems', '/settings']);
      } else expect(nav).not.toBeInTheDocument();
      expect(refreshCurrentMembership).not.toHaveBeenCalled();
    } finally { localStorage.removeItem(key); }
  });

  it('refreshes current membership on mount and when the window regains focus', () => {
    useAuthStore.getState().setCurrentWorkspace(
      { id: 7, name: '星云工坊', description: '' },
      'ADMIN',
    );
    renderWithQueryClient(
      <MemoryRouter initialEntries={['/workitems']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems" element={<div>工单页</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(refreshCurrentMembership).toHaveBeenCalledTimes(1);
    window.dispatchEvent(new Event('focus'));

    expect(refreshCurrentMembership).toHaveBeenCalledTimes(2);
  });

  it.each([
    ['/workitems/new', true],
    ['/workitems/new/', true],
    ['/workitems/recycled', true],
    ['/workitems/42', false],
    ['/workitems/42/', false],
    ['/workitems/42/design', false],
    ['/workitems/42/design/', false],
    ['/scheduled-task-runs/12', false],
    ['/scheduled-task-runs/12/', false],
    ['/scheduled-tasks/7', false],
    ['/scheduled-tasks/7/edit', true],
    ['/scheduled-tasks/new', true],
    ['/insights', false],
    ['/insights/', false],
    ['/agents/42', true],
    ['/settings/members', false],
    ['/agents', false],
    ['/agents/new', false],
    ['/agents/reviews', false],
    ['/executors', false],
    ['/repos', false],
    ['/memories', false],
    ['/skills', false],
    ['/sdlcs', false],
    ['/status-templates', false],
    ['/integrations', false],
    ['/audit-logs', false],
  ])('applies the global frame correctly on %s', (path, framed) => {
    const { container } = renderWithQueryClient(
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="*" element={<div data-testid="page-body">页面</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );
    expect(container.querySelectorAll('.aw-content-frame')).toHaveLength(framed ? 1 : 0);
    if (framed) expect(screen.getByTestId('page-body').closest('.aw-content-frame')).not.toBeNull();
  });

  it('focuses design without changing the navigation preference on other pages', async () => {
    localStorage.setItem('autowonder.sidebar.collapsed', '0');
    const view = renderWithQueryClient(<MemoryRouter initialEntries={['/workitems/42/design']}><Routes>
      <Route element={<AppLayout />}>
        <Route path="/workitems/42/design" element={<Link to="/workitems">leave-design</Link>} />
        <Route path="/workitems" element={<Link to="/workitems/42/design">enter-design</Link>} />
      </Route>
    </Routes></MemoryRouter>);
    expect(view.container.querySelector('.aw-sider')).toHaveClass('collapsed');
    await userEvent.click(screen.getByRole('button', { name: '展开' }));
    expect(view.container.querySelector('.aw-sider')).not.toHaveClass('collapsed');
    await userEvent.click(screen.getByRole('link', { name: 'leave-design' }));
    expect(view.container.querySelector('.aw-sider')).not.toHaveClass('collapsed');
    expect(localStorage.getItem('autowonder.sidebar.collapsed')).toBe('0');
    await userEvent.click(screen.getByRole('link', { name: 'enter-design' }));
    expect(view.container.querySelector('.aw-sider')).toHaveClass('collapsed');
    localStorage.removeItem('autowonder.sidebar.collapsed');
  });

  it('parses the one-shot workspace deep-link parameter', () => {
    expect(getWorkspaceDeepLinkId('?workspaceId=8')).toBe(8);
    expect(getWorkspaceDeepLinkId('?workspaceId=0')).toBeNull();
    expect(getWorkspaceDeepLinkId('?workspaceId=abc')).toBeNull();
  });

  it('aligns the sidebar brand divider with the page header divider', async () => {
    useAuthStore.getState().setCurrentWorkspace(
      { id: 7, name: '星云工坊', description: '' },
      'READ_ONLY',
    );

    renderWithQueryClient(
      <MemoryRouter initialEntries={['/workitems']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems" element={<div>工单页</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    const brand = await screen.findByRole('link', { name: /返回工作台/ });
    expect(brand.parentElement).toHaveClass('aw-brand');
  });

  it('renders workspace context and only a compact user avatar in the header', () => {
    useAuthStore.getState().setUser({
      id: 1,
      username: 'alice',
      nickname: '爱丽丝',
      email: 'alice@example.com',
    });
    useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '研发工作空间' }, 'ADMIN');

    renderWithQueryClient(
      <MemoryRouter initialEntries={['/settings/roles']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/settings/roles" element={<div>角色权限页</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getAllByText('星云工坊')).toHaveLength(1);
    const workspaceInitialMarks = screen.getAllByText('星');
    expect(workspaceInitialMarks).toHaveLength(1);
    workspaceInitialMarks.forEach((mark) => {
      expect(mark).toHaveClass('aw-initial-mark');
    });
    expect(screen.getByRole('button', { name: '用户菜单' })).toHaveTextContent('爱');
    // 配置项收进设置的轨道空间，面板列出设置页（含系统设置）；「设置」入口保持选中。
    expect(screen.getByRole('link', { name: '系统设置' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '成员管理' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '空间设置' })).toHaveAttribute('aria-current', 'true');
    // 设置页由外壳自带画布，不再套全局 .aw-content-frame。
    expect(screen.queryByRole('region', { name: '页面内容' })).not.toBeInTheDocument();
    expect(screen.getByText('角色权限页')).toBeInTheDocument();
    expect(document.querySelector('.aw-page-header-context')?.textContent).toBe('');
    expect(screen.queryByText('爱丽丝')).not.toBeInTheDocument();
    expect(screen.queryByText('alice@example.com')).not.toBeInTheDocument();
  });

  it('navigates to personal settings from user menu', async () => {
    useAuthStore.getState().setUser({
      id: 1,
      username: 'alice',
      nickname: '爱丽丝',
      email: 'alice@example.com',
    });
    useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '研发工作空间' }, 'READ_ONLY');

    renderWithQueryClient(
      <MemoryRouter initialEntries={['/workitems']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems" element={<div>工作项页</div>} />
            <Route path="/profile/settings" element={<div>个人设置页</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    await userEvent.click(screen.getByRole('button', { name: '用户菜单' }));
    await userEvent.click(await screen.findByText('个人设置'));

    expect(await screen.findByText('个人设置页')).toBeInTheDocument();
  });

  it('switches to the deep-linked workitem workspace and keeps the workspace in the url', async () => {
    useAuthStore.getState().setUser({
      id: 1,
      username: 'alice',
      nickname: '爱丽丝',
      email: 'alice@example.com',
    });
    useAuthStore.getState().setAccessToken('workspace-7-token');
    useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '研发工作空间' }, 'READ_ONLY');
    server.use(
      http.get('/api/workspaces/mine', () => HttpResponse.json({
        success: true,
        code: '0',
        message: '',
        traceId: null,
        data: [
          { id: 7, name: '星云工坊', description: '研发工作空间' },
          { id: 8, name: '平台商业化', description: '私有化工作空间' },
        ],
      })),
      http.post('/api/workspaces/8/switch', () => HttpResponse.json({
        success: true,
        code: '0',
        message: '',
        traceId: null,
        data: { accessToken: 'workspace-8-token', accessLevel: 'READ_ONLY' },
      })),
    );

    const { queryClient } = renderWithQueryClient(
      <MemoryRouter initialEntries={['/workitems/42?workspaceId=8']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems/:id" element={<><LocationProbe /><div>工单详情页</div></>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );
    queryClient.setQueryData(['workitems', { page: 1 }], { list: [{ id: 101 }] });
    queryClient.setQueryData(['workitem', '42'], { id: 42, title: '旧工作空间详情缓存' });
    queryClient.setQueryData(['workitem', '42', 'unified-timeline'], [{ id: 1 }]);

    await waitFor(() => {
      expect(useAuthStore.getState().currentWorkspace?.id).toBe(8);
    });
    expect(useAuthStore.getState().accessToken).toBe('workspace-8-token');
    // 地址栏就是用户会复制的分享链接：空间留在 URL 里，复制出去仍能落到同一空间
    await waitFor(() => expect(screen.getByTestId('location-probe')).toHaveTextContent('/workitems/42?workspaceId=8'));
    expect(queryClient.getQueryData(['workitems', { page: 1 }])).toBeUndefined();
    expect(queryClient.getQueryData(['workitem', '42'])).toBeUndefined();
    expect(queryClient.getQueryData(['workitem', '42', 'unified-timeline'])).toBeUndefined();
  });

  it('does not pull the user back to the linked workspace after a manual workspace switch', async () => {
    let switchCalls = 0;
    let mineCalls = 0;
    server.use(
      http.get('/api/workspaces/mine', () => {
        mineCalls += 1;
        return HttpResponse.json({
          success: true,
          code: '0',
          message: '',
          traceId: null,
          data: [
            { id: 7, name: '星云工坊', description: '研发工作空间' },
            { id: 8, name: '平台商业化', description: '私有化工作空间' },
          ],
        });
      }),
      http.post('/api/workspaces/8/switch', () => {
        switchCalls += 1;
        return HttpResponse.json({
          success: true,
          code: '0',
          message: '',
          traceId: null,
          data: { accessToken: 'workspace-8-token', accessLevel: 'READ_ONLY' },
        });
      }),
    );
    useAuthStore.getState().setAccessToken('workspace-8-token');
    useAuthStore.getState().setCurrentWorkspace({ id: 8, name: '平台商业化', description: '' }, 'READ_ONLY');

    renderWithQueryClient(
      <MemoryRouter initialEntries={['/workitems/42?workspaceId=8']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems/:id" element={<><LocationProbe /><div>工单详情页</div></>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );
    // 已在链接指向的空间：不发任何切换请求，地址保持原样
    expect(screen.getByTestId('location-probe')).toHaveTextContent('/workitems/42?workspaceId=8');

    act(() => {
      useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '' }, 'READ_WRITE');
    });

    expect(mineCalls).toBeLessThan(2);
    expect(switchCalls).toBe(0);
    expect(useAuthStore.getState().currentWorkspace?.id).toBe(7);
    expect(screen.getByTestId('location-probe')).toHaveTextContent('/workitems/42?workspaceId=8');
  });

  it('opens workspace dropdown menu from the sidebar workspace chip', async () => {
    useAuthStore.getState().setUser({
      id: 1,
      username: 'alice',
      nickname: '爱丽丝',
      email: 'alice@example.com',
    });
    useAuthStore.getState().setAccessToken('workspace-7-token');
    useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '研发工作空间' }, 'READ_ONLY');
    server.use(
      http.get('/api/workspaces/mine', () => HttpResponse.json({
        success: true,
        code: '0',
        message: '',
        traceId: null,
        data: [
          { id: 7, name: '星云工坊', description: '研发工作空间' },
          { id: 8, name: '平台商业化', description: '私有化工作空间' },
        ],
      })),
    );

    renderWithQueryClient(
      <MemoryRouter initialEntries={['/workitems']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems" element={<div>工单页</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    await screen.findByText('星云工坊');
    await userEvent.click(screen.getByText('星云工坊'));

    expect(await screen.findByText('平台商业化')).toBeInTheDocument();
    expect(await screen.findByText('管理工作空间...')).toBeInTheDocument();
  });

  it.each([
    ['/workitems', '/workitems'],
    ['/runtimes/10241?workspaceId=7', '/runtimes'],
  ])('switches workspace from the sidebar on %s and lands on %s', async (from, to) => {
    useAuthStore.getState().setUser({
      id: 1,
      username: 'alice',
      nickname: '爱丽丝',
      email: 'alice@example.com',
    });
    useAuthStore.getState().setAccessToken('workspace-7-token');
    useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '研发工作空间' }, 'READ_ONLY');
    server.use(
      http.get('/api/workspaces/mine', () => HttpResponse.json({
        success: true,
        code: '0',
        message: '',
        traceId: null,
        data: [
          { id: 7, name: '星云工坊', description: '研发工作空间' },
          { id: 8, name: '平台商业化', description: '私有化工作空间' },
        ],
      })),
      http.post('/api/workspaces/8/switch', () => HttpResponse.json({
        success: true,
        code: '0',
        message: '',
        traceId: null,
        data: { accessToken: 'workspace-8-token', accessLevel: 'READ_ONLY' },
      })),
    );

    const { queryClient } = renderWithQueryClient(
      <MemoryRouter initialEntries={[from]}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems" element={<><LocationProbe /><div>工单页</div></>} />
            <Route path="/runtimes/:id" element={<LocationProbe />} />
            <Route path="/runtimes" element={<LocationProbe />} />
            <Route path="/workspaces" element={<div>工作空间选择页</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    queryClient.setQueryData(['workitems', { page: 1 }], { list: [{ id: 101 }] });
    queryClient.setQueryData(['agents', 1, 10], { list: [{ id: 1, name: 'stale-agent' }] });

    await screen.findByText('星云工坊');
    await userEvent.click(screen.getByText('星云工坊'));
    await userEvent.click(await screen.findByText('平台商业化'));

    await waitFor(() => {
      expect(useAuthStore.getState().currentWorkspace?.id).toBe(8);
    });
    expect(useAuthStore.getState().accessToken).toBe('workspace-8-token');
    await waitFor(() => expect(screen.getByTestId('location-probe').textContent).toBe(to));
    expect(screen.queryByText('工作空间选择页')).not.toBeInTheDocument();
    expect(queryClient.getQueryData(['workitems', { page: 1 }])).toBeUndefined();
    expect(queryClient.getQueryData(['agents', 1, 10])).toBeUndefined();
  });

  it('removes the legacy "切换工作空间" menu item from the user dropdown', async () => {
    useAuthStore.getState().setUser({
      id: 1,
      username: 'alice',
      nickname: '爱丽丝',
      email: 'alice@example.com',
    });
    useAuthStore.getState().setAccessToken('workspace-7-token');
    useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '研发工作空间' }, 'READ_ONLY');

    renderWithQueryClient(
      <MemoryRouter initialEntries={['/workitems']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems" element={<div>工作项页</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    await userEvent.click(screen.getByRole('button', { name: '用户菜单' }));
    expect(screen.queryByText('切换工作空间')).not.toBeInTheDocument();
    expect(screen.getByText('个人设置')).toBeInTheDocument();
    expect(screen.getByText('退出登录')).toBeInTheDocument();
  });

  it('clears auth state and the entire query cache on logout', async () => {
    server.use(http.post('/api/auth/sso/logout',()=>HttpResponse.json({success:true,code:'0',message:'',data:{redirectUrl:'/login'}})));

    useAuthStore.getState().setUser({
      id: 1,
      username: 'alice',
      nickname: '爱丽丝',
      email: 'alice@example.com',
    });
    useAuthStore.getState().setAccessToken('session-token');
    useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '研发工作空间' }, 'ADMIN');

    const { queryClient } = renderWithQueryClient(
      <MemoryRouter initialEntries={['/workitems']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems" element={<div>工作项页</div>} />
          </Route>
          <Route path="/login" element={<div>登录页</div>} />
        </Routes>
      </MemoryRouter>,
    );
    queryClient.setQueryData(['workspaces', 'mine', 1], [{ id: 7, name: '星云工坊', description: '研发工作空间' }]);
    queryClient.setQueryData(['workitems', { page: 1, size: 20 }], { content: [{ id: 101, title: '租户数据' }] });

    await userEvent.click(screen.getByRole('button', { name: '用户菜单' }));
    await userEvent.click(screen.getByText('退出登录'));

    await waitFor(() => {
      expect(screen.getByText('登录页')).toBeInTheDocument();
    });
    expect(useAuthStore.getState().accessToken).toBeNull();
    expect(useAuthStore.getState().currentWorkspace).toBeNull();
    expect(queryClient.getQueryData(['workspaces', 'mine', 1])).toBeUndefined();
    expect(queryClient.getQueryData(['workitems', { page: 1, size: 20 }])).toBeUndefined();
  });

  it('truncates workspace text and hides long user names and email', () => {
    const longWorkspaceName = '超长工作空间名称'.repeat(12);
    const longNickname = '超长昵称'.repeat(12);
    const longEmail = `${'verylong'.repeat(8)}@example.com`;

    useAuthStore.getState().setUser({
      id: 2,
      username: 'long-user',
      nickname: longNickname,
      email: longEmail,
    });
    useAuthStore.getState().setCurrentWorkspace({ id: 8, name: longWorkspaceName, description: '长工作空间' }, 'READ_ONLY');

    renderWithQueryClient(
      <MemoryRouter initialEntries={['/status-templates']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/status-templates" element={<div>状态模版页</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    // The switcher name no longer carries an unconditional native title; the hover tooltip is
    // owned by EllipsisText and only appears when the text actually overflows (no layout in
    // jsdom, so it never appears here). The ellipsis styling itself is still asserted.
    const workspaceText = screen.getByText(longWorkspaceName);
    expect(workspaceText).toHaveStyle({ textOverflow: 'ellipsis', whiteSpace: 'nowrap' });
    expect(screen.queryByTitle(longNickname)).not.toBeInTheDocument();
    expect(screen.queryByTitle(longEmail)).not.toBeInTheDocument();
    const userMenu = screen.getByRole('button', { name: '用户菜单' });
    expect(userMenu).toHaveStyle({ width: '36px', height: '36px' });
    expect(userMenu.querySelector('.aw-initial-mark')).toHaveStyle({ width: '28px', height: '28px', borderRadius: '50%' });
    expect(screen.queryByTitle('状态模版')).not.toBeInTheDocument();
  });

  it('offers the Chief entry left of the help center only when signed in with a workspace', async () => {
    useAuthStore.getState().setUser({ id: 1, username: 'alice', nickname: '爱丽丝', email: 'alice@example.com' });
    useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '' }, 'READ_ONLY');
    renderWithQueryClient(
      <MemoryRouter initialEntries={['/workitems']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems" element={<div>工单页</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    const entry = await screen.findByRole('button', { name: '打开 Chief' });
    const help = screen.getByRole('link', { name: '帮助中心' });
    expect(entry.compareDocumentPosition(help) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('falls back to the expanded rail without matchMedia and with unreadable layout preferences', () => {
    const originalMatchMedia = Object.getOwnPropertyDescriptor(window, 'matchMedia');
    Object.defineProperty(window, 'matchMedia', { writable: true, value: undefined });
    // 产品使用 globalThis.localStorage；替换完整对象以兼容 Node 与 jsdom 的 Storage 实现。
    const originalStorage = Object.getOwnPropertyDescriptor(globalThis, 'localStorage');
    let reads = 0;
    Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: {
      getItem: () => { reads += 1; throw new Error('denied'); },
      setItem: () => { throw new Error('denied'); },
    } });
    try {
      useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '' }, 'ADMIN');
      renderWithQueryClient(
        <MemoryRouter initialEntries={['/workitems']}>
          <Routes>
            <Route element={<AppLayout />}>
              <Route path="/workitems" element={<div>工单页</div>} />
            </Route>
          </Routes>
        </MemoryRouter>,
      );
      expect(screen.getByText('工单页')).toBeInTheDocument();
      expect(document.querySelector('.aw-sider')).not.toHaveClass('collapsed');
      expect(screen.getByRole('link', { name: '工单' })).toBeInTheDocument();
      expect(reads).toBeGreaterThan(0);
    } finally {
      if (originalStorage) Object.defineProperty(globalThis, 'localStorage', originalStorage);
      else delete (globalThis as unknown as Record<string, unknown>).localStorage;
      if (originalMatchMedia) Object.defineProperty(window, 'matchMedia', originalMatchMedia);
      if (originalStorage) Object.defineProperty(window, 'localStorage', originalStorage);
      vi.unstubAllGlobals();
    }
  });

  it('collapses the rail once the compact breakpoint matches', () => {
    const originalMatchMedia = Object.getOwnPropertyDescriptor(window, 'matchMedia');
    Object.defineProperty(window, 'matchMedia', {
      writable: true,
      value: (query: string) => ({
        matches: query === '(max-width: 1080px)', media: query, onchange: null,
        addListener: () => {}, removeListener: () => {},
        addEventListener: () => {}, removeEventListener: () => {}, dispatchEvent: () => false,
      }),
    });
    try {
      useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '' }, 'ADMIN');
      renderWithQueryClient(
        <MemoryRouter initialEntries={['/workitems']}>
          <Routes>
            <Route element={<AppLayout />}>
              <Route path="/workitems" element={<div>工单页</div>} />
            </Route>
          </Routes>
        </MemoryRouter>,
      );
      expect(document.querySelector('.aw-sider')).toHaveClass('collapsed');
      expect(screen.getByTitle('星云工坊')).toBeInTheDocument();
    } finally {
      if (originalMatchMedia) Object.defineProperty(window, 'matchMedia', originalMatchMedia);
    }
  });

  it('auto-collapses the rail on a settings route and keeps the brand name visible', async () => {
    renderLayout('/settings/members');

    // 首帧即为派生值，不存在先展开再收起的二次渲染。
    expect(document.querySelector('.aw-sider')).toHaveClass('collapsed');
    expect(document.querySelector('.aw-panel')).not.toBeNull();
    expect(screen.getByRole('button', { name: '展开' })).toBeInTheDocument();
    const brand = await screen.findByRole('link', { name: /返回工作台/ });
    expect(brand).toHaveTextContent('AutoWonder');
    expect(brand.querySelector('strong')).not.toBeNull();
  });

  it('expands inside settings, writes the manual preference and collapses back', async () => {
    renderLayout('/settings/members');
    const sider = document.querySelector('.aw-sider') as HTMLElement;
    expect(sider).toHaveClass('collapsed');

    await userEvent.click(screen.getByRole('button', { name: '展开' }));
    expect(sider).not.toHaveClass('collapsed');
    expect(localStorage.getItem('autowonder.sidebar.collapsed')).toBe('0');
    expect(document.querySelector('.aw-panel')).not.toBeNull();
    expect(screen.getByRole('button', { name: '收起' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '收起' }));
    expect(sider).toHaveClass('collapsed');
    expect(localStorage.getItem('autowonder.sidebar.collapsed')).toBe('1');
  });

  it('keeps the visit expansion across settings pages and clears it after leaving', async () => {
    renderLayout('/settings/members');
    const sider = document.querySelector('.aw-sider') as HTMLElement;

    await userEvent.click(screen.getByRole('button', { name: '展开' }));
    expect(sider).not.toHaveClass('collapsed');

    // 设置内切换面板页：宽度保持，本次访次展开不丢。
    await userEvent.click(screen.getByRole('link', { name: '小队' }));
    expect(document.querySelector('.aw-panel')).not.toBeNull();
    expect(sider).not.toHaveClass('collapsed');

    await userEvent.click(screen.getByRole('link', { name: '工单' }));
    expect(document.querySelector('.aw-panel')).toBeNull();
    expect(sider).not.toHaveClass('collapsed');

    await userEvent.click(screen.getByRole('button', { name: '空间设置' }));
    expect(document.querySelector('.aw-panel')).not.toBeNull();
    await waitFor(() => expect(sider).toHaveClass('collapsed'));
  });

  it('stays collapsed on entering and leaving settings when the manual preference is collapsed', async () => {
    localStorage.setItem('autowonder.sidebar.collapsed', '1');
    renderLayout('/workitems');
    const sider = document.querySelector('.aw-sider') as HTMLElement;
    expect(sider).toHaveClass('collapsed');
    const brand = await screen.findByRole('link', { name: /返回工作台/ });
    expect(brand.querySelector('strong')).toBeNull();

    await userEvent.click(screen.getByRole('button', { name: '空间设置' }));
    expect(sider).toHaveClass('collapsed');
    expect(document.querySelector('.aw-panel')).not.toBeNull();

    await userEvent.click(screen.getByRole('link', { name: '工单' }));
    expect(sider).toHaveClass('collapsed');
    expect(document.querySelector('.aw-panel')).toBeNull();

    // 设置外的人工键仍走原 toggleCollapsed 并写偏好。
    await userEvent.click(screen.getByRole('button', { name: '展开' }));
    expect(sider).not.toHaveClass('collapsed');
    expect(localStorage.getItem('autowonder.sidebar.collapsed')).toBe('0');
  });

  it('allows a temporary expand from a collapsed preference and restores the new preference on leave', async () => {
    localStorage.setItem('autowonder.sidebar.collapsed', '1');
    renderLayout('/agents');
    const sider = document.querySelector('.aw-sider') as HTMLElement;
    expect(sider).toHaveClass('collapsed');

    await userEvent.click(screen.getByRole('button', { name: '展开' }));
    expect(sider).not.toHaveClass('collapsed');
    expect(localStorage.getItem('autowonder.sidebar.collapsed')).toBe('0');

    await userEvent.click(screen.getByRole('link', { name: '工单' }));
    expect(sider).not.toHaveClass('collapsed');
    expect(document.querySelector('.aw-panel')).toBeNull();
  });

  it('starts a settings deep link or remount collapsed even with an expanded preference', () => {
    localStorage.setItem('autowonder.sidebar.collapsed', '0');
    const first = renderLayout('/settings/members');
    expect(document.querySelector('.aw-sider')).toHaveClass('collapsed');
    expect(document.querySelector('.aw-panel')).not.toBeNull();
    first.unmount();

    renderLayout('/settings/members');
    expect(document.querySelector('.aw-sider')).toHaveClass('collapsed');
  });

  it('closes the settings panel and restores the manual rail on the about page', async () => {
    renderLayout('/settings/members');
    const sider = document.querySelector('.aw-sider') as HTMLElement;
    expect(document.querySelector('.aw-panel')).not.toBeNull();

    await userEvent.click(screen.getByRole('link', { name: '关于平台' }));
    expect(document.querySelector('.aw-panel')).toBeNull();
    expect(sider).not.toHaveClass('collapsed');
  });

  it('keeps the rail icon-only and folds the brand on compact viewports inside settings', async () => {
    const originalMatchMedia = Object.getOwnPropertyDescriptor(window, 'matchMedia');
    Object.defineProperty(window, 'matchMedia', {
      writable: true,
      value: (query: string) => ({
        matches: query === '(max-width: 1080px)', media: query, onchange: null,
        addListener: () => {}, removeListener: () => {},
        addEventListener: () => {}, removeEventListener: () => {}, dispatchEvent: () => false,
      }),
    });
    try {
      renderLayout('/settings/members');
      expect(document.querySelector('.aw-sider')).toHaveClass('collapsed');
      expect(document.querySelector('.aw-panel')).not.toBeNull();
      const brand = await screen.findByRole('link', { name: /返回工作台/ });
      expect(brand.querySelector('strong')).toBeNull();
    } finally {
      if (originalMatchMedia) Object.defineProperty(window, 'matchMedia', originalMatchMedia);
    }
  });

  it('navigates back to the settings hub from a flat mobile settings page', async () => {
    vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue('Mozilla/5.0 (iPhone) Mobile');
    localStorage.setItem('autowonder.ui.layout.user.anonymous', 'mobile');
    const layout = document.documentElement.dataset.uiLayout;
    try {
      renderWithQueryClient(<DisplayModeProvider><MemoryRouter initialEntries={['/squads']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/squads" element={<><LocationProbe /><div>小队页</div></>} />
            <Route path="/settings" element={<><LocationProbe /><div>设置页</div></>} />
          </Route>
        </Routes>
      </MemoryRouter></DisplayModeProvider>);

      expect(screen.getByText('小队页')).toBeInTheDocument();
      expect(screen.getByTestId('location-probe')).toHaveTextContent('/squads');
      await userEvent.click(screen.getByRole('button', { name: '设置' }));
      expect(await screen.findByText('设置页')).toBeInTheDocument();
      expect(screen.getByTestId('location-probe')).toHaveTextContent('/settings');
    } finally {
      if (layout) document.documentElement.dataset.uiLayout = layout;
      else delete document.documentElement.dataset.uiLayout;
    }
  });

  it('shows the MCP+SKILL entry right after Chief on desktop headers when signed in', async () => {
    useAuthStore.getState().setUser({ id: 1, username: 'alice', nickname: '爱丽丝', email: 'alice@example.com' });
    useAuthStore.getState().setCurrentWorkspace({ id: 7, name: '星云工坊', description: '' }, 'READ_ONLY');
    renderWithQueryClient(
      <MemoryRouter initialEntries={['/workitems']}>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/workitems" element={<div>工单页</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    const entry = await screen.findByRole('button', { name: 'MCP+SKILL 配置入口' });
    const chief = screen.getByRole('button', { name: '打开 Chief' });
    const help = screen.getByRole('link', { name: '帮助中心' });
    expect(chief.compareDocumentPosition(entry) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(entry.compareDocumentPosition(help) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('shows the MCP+SKILL entry on the signed-in help center header', async () => {
    useAuthStore.getState().setUser({ id: 1, username: 'alice', nickname: '爱丽丝', email: 'alice@example.com' });
    renderWithQueryClient(
      <MemoryRouter initialEntries={['/help']}>
        <Routes>
          <Route element={<AppLayout helpCenter />}>
            <Route path="/help" element={<h1>帮助正文</h1>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByRole('button', { name: 'MCP+SKILL 配置入口' })).toBeInTheDocument();
  });

  it('hides the MCP+SKILL entry on public help without a signed-in user', async () => {
    renderWithQueryClient(
      <MemoryRouter initialEntries={['/help']}>
        <Routes>
          <Route element={<AppLayout helpCenter />}>
            <Route path="/help" element={<h1>帮助正文</h1>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByRole('heading', { name: '帮助正文' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'MCP+SKILL 配置入口' })).not.toBeInTheDocument();
  });

  it('shows the compact entry in the mobile header but not on mobile detail pages', async () => {
    vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue('Mozilla/5.0 (iPhone) Mobile');
    localStorage.setItem('autowonder.ui.layout.user.7', 'mobile');
    useAuthStore.getState().setUser({ id: 7, username: 'owner', nickname: 'Owner', email: '' });
    try {
      const first = renderWithQueryClient(<DisplayModeProvider><MemoryRouter initialEntries={['/workbench']}>
        <Routes><Route element={<AppLayout />}><Route path="/workbench" element={<div>工作台</div>} /></Route></Routes>
      </MemoryRouter></DisplayModeProvider>);
      const entry = await screen.findByRole('button', { name: 'MCP+SKILL 配置入口' });
      expect(entry).toHaveClass('aw-mcp-entry-compact');
      first.unmount();

      renderWithQueryClient(<DisplayModeProvider><MemoryRouter initialEntries={['/workitems/42']}>
        <Routes><Route element={<AppLayout />}><Route path="/workitems/:id" element={<div>详情正文</div>} /></Route></Routes>
      </MemoryRouter></DisplayModeProvider>);
      expect(await screen.findByText('详情正文')).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: 'MCP+SKILL 配置入口' })).not.toBeInTheDocument();
    } finally {
      localStorage.removeItem('autowonder.ui.layout.user.7');
    }
  });
});
