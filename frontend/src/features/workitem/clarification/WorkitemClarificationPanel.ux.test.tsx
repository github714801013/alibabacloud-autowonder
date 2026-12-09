import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { http, HttpResponse } from 'msw';
import { server } from '@/test/mocks/server';
import { useAuthStore } from '@/shared/auth/store';
import { pressComposerKey, typeComposer } from './composerTestUtils';
import { selectText, stubRangeRect } from '@/test/selection';
import { WorkitemClarificationPanel, isNearScrollBottom } from './WorkitemClarificationPanel';
import { mockLatestClarificationConversation } from '@/test/mocks/clarificationLatest';
import {
  clearClarificationPrefill,
  writeClarificationPrefill,
} from './prefill';

type RealtimeCallback = (event: { type: string; payload: unknown }) => void;
const realtime = vi.hoisted(() => ({ callback: null as RealtimeCallback | null }));

vi.mock('@/shared/realtime/useRealtime', () => ({
  useRealtime: (_channel: unknown, opts: { onEvent: RealtimeCallback }) => {
    realtime.callback = opts.onEvent;
  },
}));

// 可编辑面板的默认夹具：真实登录态下工作空间有写权限；只读用例在用例内覆盖。
beforeEach(() => {
  useAuthStore.setState({ accessLevel: 'READ_WRITE', readOnlyDomains: [] });
});

function okJson(data: unknown) {
  return HttpResponse.json({ success: true, code: '0', message: '', traceId: null, data });
}

/** 会话轮次实时事件：与 acp 测试同口径，经 useRealtime 的 onEvent 注入（会话 1）。 */
function emitTurnEvent(eventSeq: number, eventType: string, payload: unknown, turnId = 3) {
  act(() => {
    realtime.callback!({
      type: 'CONVERSATION_TURN_EVENT',
      payload: { conversationId: 1, turnId, eventSeq, eventType, payload },
    });
  });
}

interface MockConversation {
  id?: number;
  agentId?: number;
  agentName?: string;
  status?: string;
  processingStatus?: string | null;
  processingTurnId?: number | null;
  cancelSupported?: boolean;
  turns?: Array<{
    id: number;
    direction: string;
    content: string;
    status: string;
    error?: string | null;
    contentHasMore?: boolean;
    attachments?: Array<Record<string, unknown>> | null;
  }>;
}

function conversationPayload(conv: MockConversation) {
  return {
    id: conv.id ?? 1,
    agentId: conv.agentId ?? 42,
    agentName: conv.agentName ?? 'Agent-X',
    channelConversationId: 'ch-1',
    status: conv.status ?? 'ACTIVE',
    executorOnline: true,
    streamingSupported: true,
    cancelSupported: conv.cancelSupported ?? false,
    cliSessionRef: null,
    processingStatus: conv.processingStatus ?? null,
    processingTurnId: conv.processingTurnId ?? null,
    lastTurnAt: null,
    gmtCreate: '2026-01-01T00:00:00',
    turns: (conv.turns ?? []).map((t) => ({
      id: t.id,
      direction: t.direction,
      content: t.content,
      status: t.status,
      error: t.error ?? null,
      contentHasMore: t.contentHasMore ?? false,
      attachments: t.attachments ?? null,
      gmtCreate: '2026-01-01T00:00:00',
    })),
  };
}

function mockConversation(conv: MockConversation | MockConversation[]) {
  const payloads = (Array.isArray(conv) ? conv : [conv]).map(conversationPayload);
  server.use(
    http.get('/api/squads', () =>
      HttpResponse.json({
        success: true, code: '0', message: '', traceId: null,
        data: {
          list: [{ id: 9, name: '交付小队', description: '', memberCount: 1, gmtCreate: '' }],
          total: 1, pageNum: 1, pageSize: 100,
        },
      }),
    ),
    http.get('/api/squads/:squadId/members', () =>
      HttpResponse.json({
        success: true, code: '0', message: '', traceId: null,
        data: [{ agentId: 42, agentName: 'Agent-X', roleCode: 'AW_FS_DEV' }],
      }),
    ),
    http.get('/api/workitems/:workitemId/clarification-conversations', () =>
      HttpResponse.json({ success: true, code: '0', message: '', traceId: null, data: payloads }),
    ),
    http.get('/api/workitems/:workitemId/clarification-conversations/:conversationId', ({ params }) =>
      HttpResponse.json({
        success: true, code: '0', message: '', traceId: null,
        data: payloads.find((item) => String(item.id) === params.conversationId) ?? payloads[0],
      }),
    ),
    http.get('/api/workitems/:workitemId/clarification-conversations/:conversationId/events', () =>
      HttpResponse.json({ success: true, code: '0', message: '', traceId: null, data: [] }),
    ),
  );
  mockLatestClarificationConversation();
}

async function renderPanelWithConversation(conv: MockConversation) {
  writeClarificationPrefill('100', { squadId: 9, agentId: 42 });
  mockConversation(conv);
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const view = render(
    <QueryClientProvider client={queryClient}>
      <WorkitemClarificationPanel workitemId="100" />
    </QueryClientProvider>,
  );
  const textarea = await screen.findByPlaceholderText('输入消息...');
  return { view, textarea, queryClient };
}

describe('WorkitemClarificationPanel 回复体验（R1/R2/R3/R4）', () => {
  afterEach(() => {
    clearClarificationPrefill('100');
    useAuthStore.setState({ accessLevel: null, readOnlyDomains: [] });
    vi.restoreAllMocks();
  });

  it('R1+R2: 回复中展示动态指示，输入与发送仍可用且与终止并存', async () => {
    useAuthStore.setState({ accessLevel: 'READ_WRITE', readOnlyDomains: [] });
    await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: [{ id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' }],
    });

    const indicator = await screen.findByTestId('clarification-replying-indicator');
    expect(indicator.textContent).toContain('Agent-X');

    const textarea = screen.getByPlaceholderText('输入消息...');
    expect(textarea).toBeEnabled();
    expect(screen.getByTestId('clarification-attach')).toBeEnabled();
    // 发送与终止同时可见：发送按钮不因回复中隐藏，也不因回复中禁用
    expect(screen.getByText('终止响应')).toBeInTheDocument();
    await typeComposer('运行中追加需求');
    expect(screen.getByRole('button', { name: '发送消息' })).toBeEnabled();
  });

  it('R1: 排队中（QUEUED）同样展示回复指示，输入可用且不显示终止', async () => {
    await renderPanelWithConversation({
      processingStatus: 'QUEUED',
      processingTurnId: null,
      cancelSupported: true,
      turns: [{ id: 1, direction: 'IN', content: '你好', status: 'SUCCESS' }],
    });

    expect(await screen.findByTestId('clarification-replying-indicator')).toBeInTheDocument();
    expect(screen.getByPlaceholderText('输入消息...')).toBeEnabled();
    // QUEUED 只表示排队，停止只能取消 PROCESSING 的当前轮（C1），不得在这里误撤队头
    expect(screen.queryByText('终止响应')).toBeNull();
  });

  it('PROCESSING 中发送：消息入历史并显示「排队中」徽标与排队计数', async () => {
    useAuthStore.setState({ accessLevel: 'READ_WRITE', readOnlyDomains: [] });
    let queued = false;
    let submitted: { content?: string } | null = null;
    const queuedTurn = { id: 8, direction: 'IN', content: '运行中追加', status: 'QUEUED' };
    const processing = conversationPayload({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: [
        { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '先确认一下目标', status: 'SUCCESS' },
        { id: 7, direction: 'IN', content: '正在处理的追问', status: 'PROCESSING' },
      ],
    });
    const withQueued = conversationPayload({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: [
        { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '先确认一下目标', status: 'SUCCESS' },
        { id: 7, direction: 'IN', content: '正在处理的追问', status: 'PROCESSING' },
        queuedTurn,
      ],
    });
    const { textarea } = await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: [
        { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '先确认一下目标', status: 'SUCCESS' },
        { id: 7, direction: 'IN', content: '正在处理的追问', status: 'PROCESSING' },
      ],
    });
    await screen.findByTestId('clarification-replying-indicator');
    // 处理中的用户轮次徽标显示「执行中」，与排队中的「排队中」区分。
    const processingBubble = screen.getAllByTestId('clarification-user-bubble')
      .find((bubble) => bubble.textContent?.includes('正在处理的追问'));
    expect(processingBubble).toBeDefined();
    expect(within(processingBubble!.closest('.aw-clarify-msg') as HTMLElement)
      .getByText('执行中')).toBeInTheDocument();
    server.use(
      http.get('/api/workitems/:workitemId/clarification-conversations/:conversationId', () =>
        okJson(queued ? withQueued : processing)),
      http.post('/api/workitems/:workitemId/clarification-conversations/:conversationId/turns',
        async ({ request }) => {
          submitted = await request.json() as { content?: string } | null;
          queued = true;
          return okJson(null);
        }),
    );

    expect(textarea).toBeEnabled();
    await typeComposer('运行中追加');
    fireEvent.click(screen.getByRole('button', { name: '发送消息' }));

    await waitFor(() => expect(submitted).toMatchObject({ content: '运行中追加' }));
    await waitFor(() => expect(screen.getByTestId('clarification-queued-count'))
      .toHaveTextContent('1 条排队中'));
    // 排队计数随输入框同列：位于 composer 内、输入壳（.aw-cl-input）正上方。
    const queuedCount = screen.getByTestId('clarification-queued-count');
    expect(screen.getByTestId('clarification-composer')).toContainElement(queuedCount);
    expect(queuedCount.nextElementSibling).toHaveClass('aw-cl-input');
    const bubbles = screen.getAllByTestId('clarification-user-bubble');
    const queuedBubble = bubbles.find((bubble) => bubble.textContent?.includes('运行中追加'));
    expect(queuedBubble).toBeDefined();
    // 徽标在气泡外的同一条消息 meta 行里
    expect(within(queuedBubble!.closest('.aw-clarify-msg') as HTMLElement)
      .getByText('排队中')).toBeInTheDocument();
  });

  it('无排队消息时不显示排队计数', async () => {
    await renderPanelWithConversation({
      turns: [{ id: 1, direction: 'IN', content: '你好', status: 'SUCCESS' }],
    });

    expect(await screen.findByText('你好')).toBeInTheDocument();
    expect(screen.queryByTestId('clarification-queued-count')).toBeNull();
  });

  it('R3: runtime 支持取消时展示「终止响应」按钮，不支持时隐藏', async () => {
    const { view } = await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: [{ id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' }],
    });
    expect(await view.findByText('终止响应')).toBeInTheDocument();
    view.unmount();

    await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: false,
      turns: [{ id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' }],
    });
    // 等待会话详情加载完成（回复指示出现）后仍不应出现终止按钮
    await screen.findByTestId('clarification-replying-indicator');
    expect(screen.queryByText('终止响应')).toBeNull();
  });

  it('R3: 点击终止后调用取消接口，恢复输入并给部分输出打「已终止」标签', async () => {
    writeClarificationPrefill('100', { squadId: 9, agentId: 42 });
    let canceled = false;
    const cancelSpy = vi.fn();

    const processing = conversationPayload({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: [{ id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' }],
    });
    const afterCancel = conversationPayload({
      processingStatus: null,
      processingTurnId: null,
      cancelSupported: true,
      turns: [
        { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '部分内容…', status: 'CANCELED' },
      ],
    });

    server.use(
      http.get('/api/squads', () =>
        HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            list: [{ id: 9, name: '交付小队', description: '', memberCount: 1, gmtCreate: '' }],
            total: 1, pageNum: 1, pageSize: 100,
          },
        }),
      ),
      http.get('/api/squads/:squadId/members', () =>
        HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: [{ agentId: 42, agentName: 'Agent-X', roleCode: 'AW_FS_DEV' }],
        }),
      ),
      http.get('/api/workitems/:workitemId/clarification-conversations', () =>
        HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: [canceled ? afterCancel : processing],
        }),
      ),
      http.get('/api/workitems/:workitemId/clarification-conversations/:conversationId', () =>
        HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: canceled ? afterCancel : processing,
        }),
      ),
      http.get('/api/workitems/:workitemId/clarification-conversations/:conversationId/events', () =>
        HttpResponse.json({ success: true, code: '0', message: '', traceId: null, data: [] }),
      ),
      http.post('/api/workitems/:workitemId/clarification-conversations/:conversationId/turns/:turnId/cancel',
        ({ params }) => {
          cancelSpy(params.turnId);
          canceled = true;
          return HttpResponse.json({ success: true, code: '0', message: '', traceId: null, data: null });
        }),
    );

    mockLatestClarificationConversation();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <WorkitemClarificationPanel workitemId="100" />
      </QueryClientProvider>,
    );

    await screen.findByPlaceholderText('输入消息...');
    // 等待会话详情加载完成（回复指示出现）；处理中不再禁用输入
    await screen.findByTestId('clarification-replying-indicator');
    expect(screen.getByPlaceholderText('输入消息...')).toBeEnabled();

    fireEvent.click(await screen.findByText('终止响应'));

    await waitFor(() => expect(cancelSpy).toHaveBeenCalledWith('7'));
    // 取消成功并重新拉取后：输入恢复、指示消失、部分输出带「已终止」标签、焦点回到输入框
    await waitFor(() => expect(screen.getByPlaceholderText('输入消息...')).toBeEnabled());
    await waitFor(() => expect(screen.queryByTestId('clarification-replying-indicator')).toBeNull());
    expect(screen.getByText('已终止')).toBeInTheDocument();
    expect(screen.getByText(/部分内容/)).toBeInTheDocument();
    await waitFor(() => expect(document.activeElement).toBe(document.querySelector('.ProseMirror')));
  });

  it('R4: 向上滚动离开底部暂停跟随并出现「回到底部」，点击后平滑滚回并恢复跟随', async () => {
    await renderPanelWithConversation({
      turns: [
        { id: 1, direction: 'IN', content: '第一条', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '第二条', status: 'SUCCESS' },
      ],
    });

    const scrollEl = await screen.findByTestId('clarification-message-scroll');
    const scrollToMock = vi.fn();
    (scrollEl as unknown as { scrollTo: unknown }).scrollTo = scrollToMock;
    Object.defineProperty(scrollEl, 'scrollHeight', { configurable: true, value: 1000 });
    Object.defineProperty(scrollEl, 'clientHeight', { configurable: true, value: 300 });
    Object.defineProperty(scrollEl, 'scrollTop', { configurable: true, value: 100 });

    fireEvent.scroll(scrollEl);
    const backToBottom = await screen.findByLabelText('回到底部');

    fireEvent.click(backToBottom);
    expect(scrollToMock).toHaveBeenCalledWith(
      expect.objectContaining({ top: 1000, behavior: 'smooth' }),
    );

    // 滚回底部后按钮消失，自动跟随恢复
    Object.defineProperty(scrollEl, 'scrollTop', { configurable: true, value: 700 });
    fireEvent.scroll(scrollEl);
    await waitFor(() => expect(screen.queryByLabelText('回到底部')).toBeNull());
  });

  it('R4: 渲染 CANCELED 终态时不再有回复指示', async () => {
    await renderPanelWithConversation({
      processingStatus: null,
      turns: [
        { id: 1, direction: 'IN', content: '问题', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '部分回答', status: 'CANCELED' },
      ],
    });

    expect(await screen.findByText('已终止')).toBeInTheDocument();
    expect(screen.queryByTestId('clarification-replying-indicator')).toBeNull();
    expect(screen.getByPlaceholderText('输入消息...')).toBeEnabled();
  });
});

describe('WorkitemClarificationPanel 回复结束后的输入焦点（工单 53305）', () => {
  afterEach(() => {
    clearClarificationPrefill('100');
    vi.restoreAllMocks();
  });

  it('Agent 响应结束后自动聚焦输入框，用户可以直接接着打字', async () => {
    const { queryClient } = await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      turns: [{ id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' }],
    });

    await screen.findByTestId('clarification-replying-indicator');
    expect(screen.getByPlaceholderText('输入消息...')).toBeEnabled();
    // 回复中不抢焦点：进入面板的自动聚焦仍等本轮结束才发生
    expect(document.activeElement).not.toBe(document.querySelector('.ProseMirror'));

    // 回复完成落库：等价于终态实时事件触发的会话失效重拉
    mockConversation({
      processingStatus: null,
      processingTurnId: null,
      turns: [
        { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '澄清完成', status: 'COMPLETED' },
      ],
    });
    act(() => {
      queryClient.invalidateQueries({
        queryKey: ['workitem', '100', 'clarification-conversation', 1],
      });
    });

    await waitFor(() => expect(screen.getByPlaceholderText('输入消息...')).toBeEnabled());
    await waitFor(() => expect(screen.queryByTestId('clarification-replying-indicator')).toBeNull());
    await waitFor(() =>
      expect(document.activeElement).toBe(document.querySelector('.ProseMirror')));
  });

  // 焦点只在「本轮回复结束」时归还：面板首次拉取会话时输入框同样经历一次
  // 禁用→可用，回复结束的归还效应不能把这次跃迁误判为回复结束（工单 53305 原始诉求）。
  // 72ca85586 的「进入面板自动聚焦」（FR-001）有意在挂载、输入行可用后经
  // requestAnimationFrame 聚焦一次，所以本场景的终点是焦点落在输入框上；
  // 等待 rAF 落定后再断言，避免与断言赛跑（全量并发下 rAF 可能先于断言执行）。
  it('打开回复早已结束的历史会话时由进入面板的自动聚焦接管焦点', async () => {
    const { textarea } = await renderPanelWithConversation({
      processingStatus: null,
      turns: [
        { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '澄清完成', status: 'COMPLETED' },
      ],
    });

    await waitFor(() => expect(textarea).toBeEnabled());
    expect(screen.queryByTestId('clarification-replying-indicator')).toBeNull();
    await waitFor(() => expect(document.activeElement).toBe(document.querySelector('.ProseMirror')));
  });
});

describe('WorkitemClarificationPanel 终态先于结算与跨会话隔离（工单 55851）', () => {
  afterEach(() => {
    clearClarificationPrefill('100');
    vi.restoreAllMocks();
  });

  // 现场形态：卡片结束、AI 改文字澄清后本轮已结束（流终态已到），详情却还停在
  // PROCESSING/QUEUED。静默自动补齐详情，仍保留服务端未结算的并发门禁。
  it('流终态先于详情结算时静默自动补齐，结算后输入恢复', async () => {
    let detailCalls = 0;
    let settled = false;
    const submitPaths: string[] = [];
    const processingPayload = conversationPayload({
      processingStatus: 'PROCESSING',
      processingTurnId: 3,
      turns: [{ id: 3, direction: 'IN', content: '请给方案', status: 'PROCESSING' }],
    });
    const settledPayload = conversationPayload({
      turns: [
        { id: 3, direction: 'IN', content: '请给方案', status: 'SUCCESS' },
        { id: 4, direction: 'OUT', content: '这是方案', status: 'COMPLETED' },
      ],
    });
    await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 3,
      turns: [{ id: 3, direction: 'IN', content: '请给方案', status: 'PROCESSING' }],
    });
    server.use(
      http.get('/api/workitems/:workitemId/clarification-conversations/:conversationId', () => {
        detailCalls += 1;
        return okJson(settled ? settledPayload : processingPayload);
      }),
      http.post(
        '/api/workitems/:workitemId/clarification-conversations/:conversationId/turns',
        ({ request }) => {
          submitPaths.push(new URL(request.url).pathname);
          return okJson(null);
        },
      ),
    );
    const textarea = await screen.findByPlaceholderText('输入消息...');
    await waitFor(() => expect(textarea).toBeEnabled());

    emitTurnEvent(1, 'text', { type: 'text', content: '这是方案' }, 3);
    emitTurnEvent(2, 'status', { type: 'status', status: 'completed' }, 3);

    // 不显示正常同步提示；处理中允许继续发送，但不会自动提交任何内容。
    await waitFor(() => expect(screen.queryByTestId('clarification-replying-indicator')).toBeNull());
    expect(screen.queryByTestId('clarification-settling-notice')).toBeNull();
    expect(textarea).toBeEnabled();
    expect(submitPaths).toHaveLength(0);

    // 自动轮询拉到结算后的详情，无需手动重试或退出重进。
    settled = true;
    const before = detailCalls;
    await waitFor(() => expect(detailCalls).toBeGreaterThan(before), { timeout: 4500 });
    await waitFor(() => expect(screen.queryByTestId('clarification-settling-notice')).toBeNull());
    await waitFor(() => expect(screen.getByPlaceholderText('输入消息...')).toBeEnabled());
    expect(await screen.findByText('这是方案')).toBeInTheDocument();
  });

  // 现场形态：旧会话 PROCESSING、旧提交的 POST 一直不返回时，成功新建的空会话必须
  // 可编辑、可发送；旧请求稍后落地只影响它自己，不改变目标会话状态与输入内容。
  it('旧提交未返回时新建会话可编辑可发送，旧请求落地不污染目标会话', async () => {
    writeClarificationPrefill('100', { squadId: 9, agentId: 42 });
    const existing = conversationPayload({
      id: 1,
      turns: [{ id: 1, direction: 'IN', content: '老会话消息', status: 'SUCCESS' }],
    });
    const created = conversationPayload({ id: 2, turns: [] });
    let releaseSubmit: (() => void) | undefined;
    const submitGate = new Promise<void>((resolve) => { releaseSubmit = resolve; });
    const submitPaths: string[] = [];
    server.use(
      http.get('/api/squads', () => okJson({
        list: [{ id: 9, name: '交付小队', description: '', memberCount: 1, gmtCreate: '' }],
        total: 1, pageNum: 1, pageSize: 100,
      })),
      http.get('/api/squads/:squadId/members', () =>
        okJson([{ agentId: 42, agentName: 'Agent-X', roleCode: 'AW_FS_DEV' }])),
      http.get('/api/workitems/:workitemId/clarification-conversations', () =>
        okJson([existing, created])),
      http.get('/api/workitems/:workitemId/clarification-conversations/:conversationId',
        ({ params }) => okJson(Number(params.conversationId) === 2 ? created : existing)),
      http.post('/api/workitems/:workitemId/clarification-conversations', () => okJson(created)),
      http.post(
        '/api/workitems/:workitemId/clarification-conversations/:conversationId/turns',
        async ({ request }) => {
          submitPaths.push(new URL(request.url).pathname);
          // 只有旧会话的提交一直扣着不返回：模拟「旧 HTTP 请求未返回」
          if (request.url.includes('/clarification-conversations/1/')) await submitGate;
          return okJson(null);
        },
      ),
    );
    mockLatestClarificationConversation();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <WorkitemClarificationPanel workitemId="100" />
      </QueryClientProvider>,
    );
    const textarea = await screen.findByPlaceholderText('输入消息...');
    await screen.findByText('老会话消息');

    // 旧会话发出提交且 POST 未返回：旧会话自己的输入保持禁用（同会话并发保护不变）
    await typeComposer('旧会话的待发送内容');
    fireEvent.keyDown(textarea, { key: 'Enter', code: 'Enter', shiftKey: true });
    await waitFor(() => expect(submitPaths).toHaveLength(1));
    expect(submitPaths[0]).toContain('/clarification-conversations/1/turns');
    await waitFor(() => expect(textarea).toBeDisabled());

    // 新建会话：目标空会话必须可编辑，不被旧会话的在飞请求阻塞
    fireEvent.click(screen.getByRole('button', { name: /新对话/ }));
    await waitFor(() =>
      expect(screen.getByTestId('clarification-conversation-select')).toHaveTextContent('会话 #2'));
    await waitFor(() => expect(textarea).toBeEnabled());

    // 目标会话可正常发送，与旧请求互不影响
    await typeComposer('新会话留言');
    fireEvent.keyDown(textarea, { key: 'Enter', code: 'Enter', shiftKey: true });
    await waitFor(() => expect(submitPaths).toHaveLength(2));
    expect(submitPaths[1]).toContain('/clarification-conversations/2/turns');

    // 旧请求落地：目标会话不受影响——输入仍可用、不被旧草稿回填、无错误提示
    releaseSubmit!();
    await waitFor(() => expect(textarea).toBeEnabled());
    expect(textarea).toHaveValue('');
    expect(screen.queryByText('消息发送失败，请重试')).toBeNull();
  });

  // AC-4：下拉项要能同时读到「最近」「创建」两个时间；未发过消息的会话最近时间显示「—」。
  it('会话下拉选项完整展示最近与创建两个时间', async () => {
    writeClarificationPrefill('100', { squadId: 9, agentId: 42 });
    const conversed = {
      ...conversationPayload({
        id: 1,
        turns: [{ id: 11, direction: 'IN', content: '历史消息', status: 'SUCCESS' }],
      }),
      lastTurnAt: '2026-03-01T10:20:30',
      gmtCreate: '2026-02-01T09:00:00',
    };
    const empty = {
      ...conversationPayload({ id: 2, turns: [] }),
      lastTurnAt: null,
      gmtCreate: '2026-03-02T08:00:00',
    };
    server.use(
      http.get('/api/squads', () => okJson({
        list: [{ id: 9, name: '交付小队', description: '', memberCount: 1, gmtCreate: '' }],
        total: 1, pageNum: 1, pageSize: 100,
      })),
      http.get('/api/squads/:squadId/members', () =>
        okJson([{ agentId: 42, agentName: 'Agent-X', roleCode: 'AW_FS_DEV' }])),
      http.get('/api/workitems/:workitemId/clarification-conversations', () =>
        okJson([conversed, empty])),
      http.get('/api/workitems/:workitemId/clarification-conversations/:conversationId',
        ({ params }) => okJson(Number(params.conversationId) === 2 ? empty : conversed)),
      http.get('/api/workitems/:workitemId/clarification-conversations/:conversationId/events',
        () => okJson([])),
    );
    mockLatestClarificationConversation();
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <WorkitemClarificationPanel workitemId="100" />
      </QueryClientProvider>,
    );
    await screen.findByText('历史消息');

    const selector = screen.getByTestId('clarification-conversation-select');
    fireEvent.mouseDown(within(selector).getByRole('combobox'));

    await waitFor(() => {
      const labels = Array.from(document.querySelectorAll('.ant-select-item-option-content'))
        .map((element) => element.textContent ?? '');
      expect(labels).toHaveLength(2);
      expect(labels[0]).toMatch(/会话 #1.*最近 .*\d{2}:\d{2}:\d{2}.*创建 /);
      // 空会话不能拿创建时间冒充「最近」。
      expect(labels[1]).toMatch(/会话 #2.*最近 —.*创建 /);
    });
  });
});

describe('WorkitemClarificationPanel 排队消息撤回（验收 4 / 验收 5）', () => {
  const CANCEL_PATH =
    '/api/workitems/:workitemId/clarification-conversations/:conversationId/turns/:turnId/cancel';
  const QUEUED_ATTACHMENT = {
    id: 101,
    name: '排队附件.txt',
    contentType: 'text/plain',
    size: 10,
    previewable: false,
    gmtCreate: '2026-01-01T00:00:00',
  };

  function queuedTurns() {
    return [
      { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
      { id: 2, direction: 'OUT', content: '这是可以引用的历史回复', status: 'SUCCESS' },
      { id: 7, direction: 'IN', content: '正在处理的追问', status: 'PROCESSING' },
      { id: 8, direction: 'IN', content: '排队消息A', status: 'QUEUED', attachments: [QUEUED_ATTACHMENT] },
      { id: 9, direction: 'IN', content: '排队消息B', status: 'QUEUED' },
    ];
  }

  function queuedConversation(overrides: Partial<MockConversation> = {}) {
    return conversationPayload({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: queuedTurns(),
      ...overrides,
    });
  }

  function turnContainer(id: number): HTMLElement {
    return document.querySelector(`[data-turn-id="${id}"]`) as HTMLElement;
  }

  afterEach(() => {
    clearClarificationPrefill('100');
    useAuthStore.setState({ accessLevel: null, readOnlyDomains: [] });
    vi.restoreAllMocks();
  });

  it('只有排队中的用户消息显示撤回，处理中消息不显示', async () => {
    useAuthStore.setState({ accessLevel: 'READ_WRITE', readOnlyDomains: [] });
    await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: queuedTurns(),
    });
    await screen.findByText('排队消息A');

    expect(within(turnContainer(7)).queryByRole('button', { name: /撤\s*回/ })).toBeNull();
    expect(within(turnContainer(8)).getByRole('button', { name: /撤\s*回/ })).toBeEnabled();
    expect(within(turnContainer(9)).getByRole('button', { name: /撤\s*回/ })).toBeEnabled();
  });

  it('撤回排队消息只取消该轮，回填文本、清除活动引用并聚焦，不恢复附件', async () => {
    useAuthStore.setState({ accessLevel: 'READ_WRITE', readOnlyDomains: [] });
    stubRangeRect();
    let canceled = false;
    let canceledTurnPath: string | null = null;
    const before = queuedConversation();
    const after = queuedConversation({
      turns: [
        { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '这是可以引用的历史回复', status: 'SUCCESS' },
        { id: 7, direction: 'IN', content: '正在处理的追问', status: 'PROCESSING' },
        { id: 8, direction: 'IN', content: '排队消息A', status: 'CANCELED', attachments: [QUEUED_ATTACHMENT] },
        { id: 9, direction: 'IN', content: '排队消息B', status: 'QUEUED' },
      ],
    });
    await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: queuedTurns(),
    });
    server.use(
      http.get(
        '/api/workitems/:workitemId/clarification-conversations/:conversationId',
        () => okJson(canceled ? after : before),
      ),
      http.post(CANCEL_PATH, ({ params }) => {
        canceledTurnPath = `${params.conversationId as string}/${params.turnId as string}`;
        canceled = true;
        return okJson(null);
      }),
    );
    await screen.findByText('排队消息A');
    expect(screen.getByTestId('clarification-queued-count')).toHaveTextContent('2 条排队中');

    // 输入区先挂一张活动引用卡：撤回回填前必须移除，避免重发时叠加两份引用。
    selectText(screen.getByText('这是可以引用的历史回复'));
    fireEvent.click(await screen.findByRole('button', { name: '引用此内容' }));
    expect(screen.getByText('引用内容')).toBeInTheDocument();

    fireEvent.click(within(turnContainer(8)).getByRole('button', { name: /撤\s*回/ }));

    await waitFor(() => expect(canceledTurnPath).toBe('1/8'));
    await waitFor(() => expect(screen.getByPlaceholderText('输入消息...')).toHaveValue('排队消息A'));
    await waitFor(() => expect(document.activeElement).toBe(document.querySelector('.ProseMirror')));
    expect(screen.queryByText('引用内容')).toBeNull();
    // 附件不回填：输入区不出现待发送附件。
    expect(screen.queryByTestId('clarification-pending-attachments')).toBeNull();
    // 其他排队消息不受影响；计数随详情刷新减少，不做乐观删除。
    await waitFor(() => expect(screen.getByTestId('clarification-queued-count')).toHaveTextContent('1 条排队中'));
    expect(within(turnContainer(9)).getByText('排队中')).toBeInTheDocument();
    expect(within(turnContainer(8)).queryByRole('button', { name: /撤\s*回/ })).toBeNull();
    expect(within(turnContainer(8)).getByText('已撤回')).toBeInTheDocument();
  });

  it('撤回失败时提示可读错误，草稿与消息状态保持不变', async () => {
    useAuthStore.setState({ accessLevel: 'READ_WRITE', readOnlyDomains: [] });
    await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: queuedTurns(),
    });
    server.use(http.post(CANCEL_PATH, () => HttpResponse.json(
      { success: false, code: '10000', message: '服务暂时不可用', traceId: null, data: null },
      { status: 500 },
    )));
    await screen.findByText('排队消息A');
    await typeComposer('正在写的草稿');

    fireEvent.click(within(turnContainer(8)).getByRole('button', { name: /撤\s*回/ }));

    expect(await screen.findByText('撤回失败，请重试')).toBeInTheDocument();
    expect(screen.getByPlaceholderText('输入消息...')).toHaveValue('正在写的草稿');
    expect(within(turnContainer(8)).getByText('排队中')).toBeInTheDocument();
    expect(within(turnContainer(8)).getByRole('button', { name: /撤\s*回/ })).toBeEnabled();
  });

  it('历史快照被截断时撤回回填完整原文', async () => {
    useAuthStore.setState({ accessLevel: 'READ_WRITE', readOnlyDomains: [] });
    server.use(
      http.post(CANCEL_PATH, () => okJson(null)),
      http.get(
        '/api/workitems/:workitemId/clarification-conversations/:conversationId/turns/:turnId/content',
        () => okJson({ content: '完整原文', segmentIndex: 0, nextCursor: null, hasMore: false }),
      ),
    );
    await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: [
        { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
        { id: 7, direction: 'IN', content: '正在处理的追问', status: 'PROCESSING' },
        { id: 8, direction: 'IN', content: '截断的预览', status: 'QUEUED', contentHasMore: true },
      ],
    });
    await screen.findByText('帮我澄清需求');

    fireEvent.click(within(turnContainer(8)).getByRole('button', { name: /撤\s*回/ }));

    await waitFor(() => expect(screen.getByPlaceholderText('输入消息...')).toHaveValue('完整原文'));
  });

  it('撤回响应在切换会话后返回时不回填新会话', async () => {
    useAuthStore.setState({ accessLevel: 'READ_WRITE', readOnlyDomains: [] });
    let releaseCancel: (() => void) | undefined;
    const gate = new Promise<void>((resolve) => { releaseCancel = resolve; });
    server.use(http.post(CANCEL_PATH, async () => { await gate; return okJson(null); }));
    writeClarificationPrefill('100', { squadId: 9, agentId: 42 });
    mockConversation([
      {
        processingStatus: 'PROCESSING',
        processingTurnId: 7,
        cancelSupported: true,
        turns: queuedTurns(),
      },
      { id: 2, turns: [{ id: 20, direction: 'IN', content: '会话二的消息', status: 'SUCCESS' }] },
    ]);
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <WorkitemClarificationPanel workitemId="100" />
      </QueryClientProvider>,
    );
    await screen.findByText('排队消息A');
    fireEvent.click(within(turnContainer(8)).getByRole('button', { name: /撤\s*回/ }));

    const select = screen.getByTestId('clarification-conversation-select');
    fireEvent.mouseDown(within(select).getByRole('combobox'));
    fireEvent.click(await screen.findByText('会话 #2'));
    await screen.findByText('会话二的消息');
    await typeComposer('新会话草稿');

    await act(async () => { releaseCancel?.(); await gate; });

    await waitFor(() => expect(screen.getByPlaceholderText('输入消息...')).toHaveValue('新会话草稿'));
  });

  it('终止响应只取消当前 PROCESSING 轮次，排队消息与撤回入口保留', async () => {
    useAuthStore.setState({ accessLevel: 'READ_WRITE', readOnlyDomains: [] });
    let canceled = false;
    let canceledTurnPath: string | null = null;
    const before = queuedConversation();
    const after = queuedConversation({
      processingStatus: null,
      processingTurnId: null,
      turns: [
        { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '这是可以引用的历史回复', status: 'SUCCESS' },
        { id: 7, direction: 'IN', content: '正在处理的追问', status: 'CANCELED' },
        { id: 8, direction: 'IN', content: '排队消息A', status: 'QUEUED' },
        { id: 9, direction: 'IN', content: '排队消息B', status: 'QUEUED' },
      ],
    });
    await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: queuedTurns(),
    });
    server.use(
      http.get(
        '/api/workitems/:workitemId/clarification-conversations/:conversationId',
        () => okJson(canceled ? after : before),
      ),
      http.post(CANCEL_PATH, ({ params }) => {
        canceledTurnPath = `${params.conversationId as string}/${params.turnId as string}`;
        canceled = true;
        return okJson(null);
      }),
    );

    fireEvent.click(await screen.findByText('终止响应'));

    await waitFor(() => expect(canceledTurnPath).toBe('1/7'));
    await waitFor(() => expect(screen.queryByText('终止响应')).toBeNull());
    await waitFor(() => expect(screen.getByTestId('clarification-queued-count')).toHaveTextContent('2 条排队中'));
    expect(within(turnContainer(8)).getByRole('button', { name: /撤\s*回/ })).toBeEnabled();
    expect(within(turnContainer(9)).getByRole('button', { name: /撤\s*回/ })).toBeEnabled();
  });
});

describe('WorkitemClarificationPanel 权限与边界（验收 9 / 12）', () => {
  function turnContainer(id: number): HTMLElement {
    return document.querySelector(`[data-turn-id="${id}"]`) as HTMLElement;
  }

  afterEach(() => {
    clearClarificationPrefill('100');
    useAuthStore.setState({ accessLevel: null, readOnlyDomains: [] });
    vi.restoreAllMocks();
  });

  it('只读成员不能输入、发送、附件、引用、停止或撤回，并显示原因', async () => {
    useAuthStore.setState({ accessLevel: 'READ_ONLY', readOnlyDomains: [] });
    stubRangeRect();
    await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      cancelSupported: true,
      turns: [
        { id: 1, direction: 'IN', content: '帮我澄清需求', status: 'SUCCESS' },
        { id: 2, direction: 'OUT', content: '这是可以引用的历史回复', status: 'SUCCESS' },
        { id: 7, direction: 'IN', content: '正在处理的追问', status: 'PROCESSING' },
        { id: 8, direction: 'IN', content: '排队消息A', status: 'QUEUED' },
      ],
    });

    await screen.findByText('排队消息A');
    expect(screen.getByPlaceholderText('输入消息...')).toBeDisabled();
    expect(screen.getByTestId('clarification-read-only-hint'))
      .toHaveTextContent('当前工作空间为只读，无法发送消息');
    expect(screen.getByTestId('clarification-attach')).toBeDisabled();
    expect(screen.getByRole('button', { name: '发送消息' })).toBeDisabled();
    expect(screen.queryByText('终止响应')).toBeNull();
    expect(within(turnContainer(8)).queryByRole('button', { name: /撤\s*回/ })).toBeNull();

    // 引用也不可用：选中历史回复不出现引用操作。
    selectText(screen.getByText('这是可以引用的历史回复'));
    expect(screen.queryByRole('button', { name: '引用此内容' })).toBeNull();
  });

  it('只读成员触发 Enter 也不会发出消息', async () => {
    useAuthStore.setState({ accessLevel: 'READ_ONLY', readOnlyDomains: [] });
    let turnCalls = 0;
    server.use(http.post(
      '/api/workitems/:workitemId/clarification-conversations/:conversationId/turns',
      () => {
        turnCalls += 1;
        return okJson(null);
      },
    ));
    await renderPanelWithConversation({
      turns: [{ id: 1, direction: 'IN', content: '你好', status: 'SUCCESS' }],
    });
    await screen.findByText('你好');

    await typeComposer('只读也要拦截');
    pressComposerKey({ key: 'Enter' });
    await act(async () => {});

    expect(turnCalls).toBe(0);
    expect(screen.getByRole('button', { name: '发送消息' })).toBeDisabled();
  });

  it('空内容或仅空白时发送键禁用且 Enter 不发送', async () => {
    let turnCalls = 0;
    server.use(http.post(
      '/api/workitems/:workitemId/clarification-conversations/:conversationId/turns',
      () => {
        turnCalls += 1;
        return okJson(null);
      },
    ));
    await renderPanelWithConversation({
      turns: [{ id: 1, direction: 'IN', content: '你好', status: 'SUCCESS' }],
    });
    await screen.findByText('你好');

    const send = screen.getByRole('button', { name: '发送消息' });
    expect(send).toBeDisabled();
    await typeComposer('   ');
    expect(send).toBeDisabled();
    pressComposerKey({ key: 'Enter' });
    await act(async () => {});

    expect(turnCalls).toBe(0);
  });

  it('队头开始执行后徽标切换为执行中并隐藏计数，消息只渲染一次', async () => {
    const { queryClient } = await renderPanelWithConversation({
      processingStatus: 'PROCESSING',
      processingTurnId: 7,
      turns: [
        { id: 1, direction: 'IN', content: '你好', status: 'SUCCESS' },
        { id: 8, direction: 'IN', content: '排队消息A', status: 'QUEUED' },
      ],
    });
    await screen.findByText('排队消息A');
    expect(screen.getByTestId('clarification-queued-count')).toHaveTextContent('1 条排队中');
    expect(within(turnContainer(8)).getByText('排队中')).toBeInTheDocument();
    expect(screen.getAllByText('排队消息A')).toHaveLength(1);

    const query = queryClient.getQueryCache().findAll().find(
      (entry) => Array.isArray((entry.state.data as MockConversation | undefined)?.turns),
    )!;
    act(() => {
      queryClient.setQueryData(query.queryKey, {
        ...(query.state.data as Record<string, unknown>),
        processingTurnId: 8,
        turns: [
          { id: 1, direction: 'IN', content: '你好', status: 'SUCCESS' },
          { id: 8, direction: 'IN', content: '排队消息A', status: 'PROCESSING' },
        ],
      });
    });

    await waitFor(() => expect(screen.queryByTestId('clarification-queued-count')).toBeNull());
    expect(screen.queryByText('排队中')).toBeNull();
    // 派发后同一位置切换为「执行中」，消息仍只渲染一次。
    expect(within(turnContainer(8)).getByText('执行中')).toBeInTheDocument();
    expect(screen.getAllByText('排队消息A')).toHaveLength(1);
  });
});

describe('isNearScrollBottom', () => {
  it('treats the bottom threshold inclusively', () => {
    expect(isNearScrollBottom({ scrollTop: 692, clientHeight: 300, scrollHeight: 1000 })).toBe(true);
    expect(isNearScrollBottom({ scrollTop: 700, clientHeight: 300, scrollHeight: 1000 })).toBe(true);
    expect(isNearScrollBottom({ scrollTop: 100, clientHeight: 300, scrollHeight: 1000 })).toBe(false);
    expect(isNearScrollBottom({ scrollTop: 0, clientHeight: 0, scrollHeight: 0 })).toBe(true);
  });
});
