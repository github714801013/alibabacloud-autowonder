import { describe, it, expect, beforeEach, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { i18n } from '@/shared/i18n';
import * as clipboard from '@/shared/lib/clipboard';
import { ApiError } from '@/shared/types/common';

const { authState } = vi.hoisted(() => ({ authState: { user: { id: 7 }, currentWorkspace: { id: 1 } } }));
const listExecutors = vi.hoisted(() => vi.fn<() => Promise<{ agentId: number; status: string }[]>>());
vi.mock('@/features/executor/api', () => ({ listExecutors }));
vi.mock('@/shared/auth/store', () => ({
  useAuthStore: Object.assign(
    (selector: (state: typeof authState) => unknown) => selector(authState),
    { getState: () => authState, subscribe: vi.fn(() => () => {}) },
  ),
}));

vi.mock('./api', async (importOriginal) => ({
  ...await importOriginal<typeof import('./api')>(),
  discussionApi: {
      get: vi.fn(),
      join: vi.fn(),
      messages: vi.fn(),
      post: vi.fn(),
      search: vi.fn(),
      uploadAttachments: vi.fn(),
      files: vi.fn(),
      previewFile: vi.fn(),
      editFile: vi.fn(),
      syncFile: vi.fn(),
      attachmentLink: vi.fn(),
      inviteParticipant: vi.fn(),
      removeParticipant: vi.fn(),
      message: vi.fn(),
      context: vi.fn(),
      chief: vi.fn(),
      agentReply: vi.fn(),
      summaries: vi.fn(),
      proposals: vi.fn(),
      adoptProposal: vi.fn(),
      searchAll: vi.fn(),
    },
  approvalApi: {
    overview: vi.fn(),
    vote: vi.fn(),
    classify: vi.fn(),
    freeze: vi.fn(),
    openRound: vi.fn(),
    workspaceMembers: vi.fn(),
  },
}));

vi.mock('@/features/workitem/api', () => ({ getArtifactPreviewBlob: vi.fn() }));
import { getArtifactPreviewBlob } from '@/features/workitem/api';
import { DiscussionPage } from './DiscussionPage';
import { discussionApi, approvalApi } from './api';

const openView = {
  discussion: {
    id: 10,
    tenantId: 1,
    workitemId: 100,
    discussionKey: 'key-a',
    lifecycle: 'OPEN' as const,
    lifecycleVersion: 1,
    closedReason: null,
    closedAt: null,
    createdBy: 7,
    createdAt: 1,
  },
  workitem: {
    workitemId: 100,
    title: '工单甲',
    contentMd: '正文',
    statusCategory: 'IN_PROGRESS',
    statusCode: 'doing',
    statusName: '进行中',
  },
  participants: [{ userId: 7, role: 'CREATOR' }],
  canWrite: true,
  sharePath: '/discussions/key-a',
  lastReadMessageId: 1,
};

const messages = [
  {
    id: 2,
    senderType: 'HUMAN' as const,
    senderId: 8,
    kind: 'TEXT',
    content: '他人消息',
    replyToId: null,
    attachmentRefs: null,
    clientMsgId: 'c2',
    createdAt: 1_700_000_000_000,
    revoked: false,
  },
  {
    id: 1,
    senderType: 'HUMAN' as const,
    senderId: 7,
    kind: 'TEXT',
    content: '我的消息',
    replyToId: null,
    attachmentRefs: null,
    clientMsgId: 'c1',
    createdAt: 1_700_000_000_000,
    revoked: false,
  },
];

const overview = {
  policy: null,
  round: null,
  classification: null,
  spec: null,
  grant: null,
  chief: { ready: true, agentId: 3, executorId: 4, reason: null },
  discussionKey: 'key-a',
};

const publishedOverview = {
  ...overview,
  policy: { version: 2, reason: 'init', modules: [], groups: [], chief: overview.chief },
};

const pendingOverview = {
  ...publishedOverview,
  round: {
    id: 20, roundNo: 1, status: 'PENDING', policyVersion: 2, specId: 5,
    groups: [{ groupKey: 'MODULE:auth', ruleType: 'ANY', threshold: 1, requiredUserId: null, memberIds: [7], votes: [] }],
    grant: null,
  },
};

function SearchProbe() {
  return <output data-testid="route-search">{useLocation().search}</output>;
}

function renderPage(entry = '/discussions/key-a') {
  const client = new QueryClient();
  return render(
    <MemoryRouter initialEntries={[entry]}>
      <SearchProbe />
      <Routes>
        <Route path="/discussions/:key" element={<DiscussionPage />} />
      </Routes>
    </MemoryRouter>,
    { wrapper: ({ children }) => <QueryClientProvider client={client}>{children}</QueryClientProvider> },
  );
}

describe('DiscussionPage', () => {
  beforeEach(() => {
    Object.defineProperty(window.URL, 'createObjectURL', {
      configurable: true, writable: true, value: vi.fn(() => 'blob:discussion-preview'),
    });
    Object.defineProperty(window.URL, 'revokeObjectURL', {
      configurable: true, writable: true, value: vi.fn(),
    });
    authState.currentWorkspace = { id: 1 };
    listExecutors.mockReset().mockResolvedValue([{ agentId: 8, status: 'ONLINE' }, { agentId: 9, status: 'ONLINE' }]);
    vi.mocked(discussionApi.get).mockReset().mockResolvedValue(openView);
    vi.mocked(discussionApi.files).mockReset().mockResolvedValue([]);
    vi.mocked(discussionApi.editFile).mockReset();
    vi.mocked(discussionApi.syncFile).mockReset();
    vi.mocked(discussionApi.previewFile).mockReset();
    vi.mocked(discussionApi.join).mockReset().mockResolvedValue(undefined);
    vi.mocked(discussionApi.messages).mockReset().mockResolvedValue(messages);
    vi.mocked(discussionApi.post).mockReset().mockResolvedValue(messages[1]);
    vi.mocked(discussionApi.search).mockReset();
    vi.mocked(getArtifactPreviewBlob).mockReset();
    vi.mocked(approvalApi.overview).mockReset().mockResolvedValue(overview);
    vi.mocked(approvalApi.vote).mockReset();
    vi.mocked(approvalApi.classify).mockReset().mockResolvedValue({});
    vi.mocked(approvalApi.freeze).mockReset().mockResolvedValue({});
    vi.mocked(approvalApi.openRound).mockReset().mockResolvedValue({} as never);
    vi.mocked(discussionApi.uploadAttachments).mockReset().mockResolvedValue([]);
    vi.mocked(discussionApi.attachmentLink).mockReset().mockResolvedValue('https://artifact/1');
    vi.mocked(discussionApi.proposals).mockReset().mockResolvedValue([]);
    vi.mocked(discussionApi.message).mockReset();
    vi.mocked(discussionApi.context).mockReset().mockResolvedValue({ messages: [], beforeCursor: null, afterCursor: null });
    vi.mocked(discussionApi.inviteParticipant).mockReset();
    vi.mocked(discussionApi.removeParticipant).mockReset();
    vi.mocked(discussionApi.chief).mockReset();
    vi.mocked(discussionApi.agentReply).mockReset();
    vi.mocked(discussionApi.adoptProposal).mockReset();
    vi.mocked(approvalApi.workspaceMembers).mockReset().mockResolvedValue([]);
  });

  it('renders my messages on the right and others on the left', async () => {
    renderPage();

    const mine = await screen.findByText('我的消息');
    const other = screen.getByText('他人消息');

    expect(mine.closest('.discussion-row')).toHaveClass('discussion-row-mine');
    expect(other.closest('.discussion-row')).toHaveClass('discussion-row-other');
    expect(screen.getByText('工单甲')).toBeInTheDocument();
  });

  it('marks only Chief replies as AI even when a human has the same name or ID', async () => {
    vi.mocked(approvalApi.workspaceMembers).mockResolvedValue([{ userId: 8, nickname: 'Chief' }]);
    vi.mocked(discussionApi.messages).mockResolvedValue([
      ...messages,
      { ...messages[1], id: 3, senderType: 'CHIEF', content: 'AI summary' },
      { ...messages[0], id: 4, senderType: 'SYSTEM', content: 'discussion.created' },
    ]);
    renderPage();
    const reply = (await screen.findByText('AI summary')).closest('.discussion-bubble')!;
    expect(reply).toHaveClass('discussion-bubble-ai');
    expect(reply.closest('.discussion-row')).toHaveClass('discussion-row-other');
    expect(screen.getByRole('group', { name: 'AI 生成的回复' })).toBe(reply);
    expect(reply).toContainElement(screen.getByText('AI'));
    expect(screen.getByTitle('AI 生成的回复')).toHaveTextContent('Chief');
    expect(screen.getByText('他人消息').closest('.discussion-bubble')).not.toHaveClass('discussion-bubble-ai');
    expect(screen.getByText('我的消息').closest('.discussion-bubble')).not.toHaveClass('discussion-bubble-ai');
  });

  it('joins before reading a shared discussion or its linked message context', async () => {
    let finishJoining!: () => void;
    vi.mocked(discussionApi.join).mockReturnValue(new Promise<void>((resolve) => { finishJoining = resolve; }));
    renderPage('/discussions/key-a?message=99');

    await waitFor(() => expect(discussionApi.join).toHaveBeenCalledWith('key-a'));
    expect(discussionApi.get).not.toHaveBeenCalled();
    expect(discussionApi.messages).not.toHaveBeenCalled();
    expect(discussionApi.proposals).not.toHaveBeenCalled();
    expect(discussionApi.context).not.toHaveBeenCalled();

    await act(async () => finishJoining());

    expect(await screen.findByText('工单甲')).toBeInTheDocument();
    await waitFor(() => expect(discussionApi.context).toHaveBeenCalledWith('key-a', 99));
    fireEvent(window, new Event('focus'));
    await waitFor(() => expect(discussionApi.get).toHaveBeenCalledTimes(2));
    expect(discussionApi.join).toHaveBeenCalledTimes(1);
  });

  it('stops retrying a missing discussion, then restores the bare link in the correct workspace', async () => {
    vi.mocked(discussionApi.join).mockRejectedValueOnce(new ApiError('10404', 'legacy diagnostic', 'trace'));
    authState.currentWorkspace = { id: 2 };
    const entry = '/discussions/key-a?message=99&from=notice';
    const page = renderPage(entry);
    expect(await screen.findByText('在「2」中未找到该讨论')).toBeVisible();
    expect(screen.getByText(/请切换到讨论所在的空间/)).toBeVisible();
    expect(screen.getByRole('link', { name: '返回讨论列表' })).toHaveAttribute('href', '/discussions');
    expect(screen.queryByText('讨论加载失败')).toBeNull();
    fireEvent.focus(window);
    expect(discussionApi.join).toHaveBeenCalledTimes(1);
    expect(discussionApi.get).not.toHaveBeenCalled();
    expect(screen.getByTestId('route-search')).not.toHaveTextContent('workspaceId');

    authState.currentWorkspace = { id: 1 };
    page.rerender(<MemoryRouter initialEntries={[entry]}>
      <SearchProbe />
      <Routes><Route path="/discussions/:key" element={<DiscussionPage />} /></Routes>
    </MemoryRouter>);
    await waitFor(() => expect(screen.getByTestId('route-search')).toHaveTextContent('?message=99&from=notice&workspaceId=1'));
    expect(discussionApi.context).toHaveBeenCalledWith('key-a', 99);
    expect(discussionApi.join).toHaveBeenCalledTimes(2);
  });

  it('distinguishes access denial from a missing link and keeps a pinned link in its workspace', async () => {
    vi.mocked(discussionApi.join).mockRejectedValue(new ApiError('10403', 'untranslated diagnostic', null));
    renderPage('/discussions/key-a?workspaceId=1');
    expect(await screen.findByText('你没有权限查看这条讨论')).toBeVisible();
    expect(screen.queryByText(/未找到该讨论/)).toBeNull();
    expect(discussionApi.messages).not.toHaveBeenCalled();
  });

  it('does not read discussion messages when automatic joining is rejected', async () => {
    vi.mocked(discussionApi.join).mockRejectedValue(new Error('not a workspace member'));
    renderPage('/discussions/key-a?message=99');

    expect(await screen.findByText('讨论加载失败')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /重\s*试/ })).toBeVisible();
    expect(discussionApi.get).not.toHaveBeenCalled();
    expect(discussionApi.messages).not.toHaveBeenCalled();
    expect(discussionApi.context).not.toHaveBeenCalled();
  });

  it('uses Web Crypto for message ids even when randomUUID is unavailable', async () => {
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief');
    const getRandomValues = vi.fn((bytes: Uint8Array) => bytes.fill(0xab));
    vi.stubGlobal('crypto', { getRandomValues });
    try {
      fireEvent.change(input, { target: { value: 'hello' } });
      fireEvent.keyDown(input, { key: 'Enter', code: 'Enter' });
      await waitFor(() => expect(discussionApi.post).toHaveBeenCalled());
      expect(getRandomValues).toHaveBeenCalledWith(expect.any(Uint8Array));
      expect(vi.mocked(discussionApi.post).mock.calls[0][1].clientMsgId).toMatch(/^[a-f0-9]{32}$/);
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('sends on Enter without Shift', async () => {
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief');

    fireEvent.change(input, { target: { value: '你好' } });
    fireEvent.keyDown(input, { key: 'Enter', code: 'Enter', shiftKey: false });

    await waitFor(() =>
      expect(discussionApi.post).toHaveBeenCalledWith('key-a', expect.objectContaining({ content: '你好' })),
    );
    const payload = vi.mocked(discussionApi.post).mock.calls[0][1];
    expect(payload.clientMsgId).toMatch(/^[A-Za-z0-9_-]{1,64}$/);
  });

  it('shows the read-only notice and hides the composer for closed discussions', async () => {
    vi.mocked(discussionApi.get).mockResolvedValue({
      ...openView,
      canWrite: false,
      discussion: { ...openView.discussion, lifecycle: 'READ_ONLY', closedReason: 'WORKITEM_DELIVERED' },
    });
    renderPage();

    expect(await screen.findByText('工单已结束，讨论只读')).toBeInTheDocument();
    expect(screen.queryByPlaceholderText('输入消息，@成员或 @Chief')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '通过 MCP 参与' })).not.toBeInTheDocument();
  });

  it('shows approval round groups and submits a vote', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValue({
      ...overview,
      policy: {
        version: 3,
        reason: 'init',
        modules: [{ moduleKey: 'auth', name: '账号', scopeText: '范围' }],
        groups: [
          {
            groupKey: 'MODULE:auth',
            ruleType: 'ANY',
            threshold: 1,
            requiredUserId: null,
            fallbackGroup: false,
            protectedGroup: false,
            memberIds: [7],
          },
        ],
        chief: overview.chief,
      },
      round: {
        id: 20,
        roundNo: 1,
        status: 'PENDING',
        policyVersion: 3,
        specId: 5,
        groups: [
          {
            groupKey: 'MODULE:auth',
            ruleType: 'ANY',
            threshold: 1,
            requiredUserId: null,
            memberIds: [7],
            votes: [],
          },
        ],
        grant: null,
      },
    });
    vi.mocked(approvalApi.vote).mockResolvedValue({} as never);

    renderPage();
    expect(await screen.findByText('MODULE:auth')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /同\s*意/ }));

    await waitFor(() =>
      expect(approvalApi.vote).toHaveBeenCalledWith(20, { groupKey: 'MODULE:auth', decision: 'APPROVE' }),
    );
  });

  it('classifies, freezes and opens a round when submitting approval', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValue({
      ...overview,
      policy: { version: 2, reason: 'init', modules: [], groups: [], chief: overview.chief },
    });
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '提交审批' }));

    await waitFor(() => expect(approvalApi.classify).toHaveBeenCalledWith(100));
    expect(approvalApi.freeze).toHaveBeenCalledWith(100);
    expect(approvalApi.openRound).toHaveBeenCalledWith(100);
  });

  it.each([
    ['zh-CN', '同 意', '申请人或内容编辑者不能批准自己的变更', '审核操作失败：'],
    ['en-US', 'Approve', 'The approval policy changed. Refresh and try again.', 'Review action failed: '],
  ])('preserves the backend review rejection in %s', async (locale, buttonName, reason, prefix) => {
    await i18n.changeLanguage(locale);
    try {
      vi.mocked(approvalApi.overview).mockResolvedValue(pendingOverview);
      vi.mocked(approvalApi.vote).mockRejectedValue(new ApiError('10409', reason, 'trace-vote'));
      renderPage();

      fireEvent.click(await screen.findByRole('button', { name: buttonName }));

      expect(await screen.findByText(`${prefix}${reason}`)).toBeInTheDocument();
      expect(approvalApi.vote).toHaveBeenCalledWith(20, { groupKey: 'MODULE:auth', decision: 'APPROVE' });
      expect(approvalApi.overview).toHaveBeenCalledTimes(1);
    } finally {
      await act(async () => { await i18n.changeLanguage('zh-CN'); });
    }
  });

  it('uses the translated review fallback for unexpected failures', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValue(pendingOverview);
    vi.mocked(approvalApi.vote).mockRejectedValue(new Error('unexpected failure'));
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /同\s*意/ }));

    expect(await screen.findByText('审核操作失败，请刷新后重试')).toBeInTheDocument();
  });

  it('keeps a successful review distinct from a failed status refresh', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValueOnce(pendingOverview)
      .mockRejectedValueOnce(new ApiError('10000', 'temporary read failure', null));
    vi.mocked(approvalApi.vote).mockResolvedValue({} as never);
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /同\s*意/ }));

    expect(await screen.findByText('审核结果已提交，但最新状态读取失败，请刷新页面查看。')).toBeInTheDocument();
    expect(approvalApi.vote).toHaveBeenCalledTimes(1);
  });

  it.each([
    ['classify', 'Chief 范围判定', '工单材料缺少明确的业务目标、范围或关键引用，请补充后重新进行 Chief 判定，不能直接使用兜底审批。'],
    ['freeze', '执行版本冻结', '执行依据已变化，请重新提交。'],
    ['openRound', '审批提交', '审批规则版本已变化，请重新提交。'],
  ] as const)('shows the actual backend reason when %s fails and stops subsequent steps', async (method, stage, reason) => {
    vi.mocked(approvalApi.overview).mockResolvedValue(publishedOverview);
    vi.mocked(approvalApi[method]).mockRejectedValue(new ApiError('409', reason, 'trace-approval'));
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '提交审批' }));

    expect(await screen.findByText(`${stage}失败：${reason}`)).toBeInTheDocument();
    expect(approvalApi.freeze).toHaveBeenCalledTimes(method === 'classify' ? 0 : 1);
    expect(approvalApi.openRound).toHaveBeenCalledTimes(method === 'openRound' ? 1 : 0);
    expect(screen.getByRole('button', { name: '提交审批' })).toBeEnabled();
  });

  it('uses a translated stage fallback for an unexpected submission error', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValue(publishedOverview);
    vi.mocked(approvalApi.classify).mockRejectedValue(new Error('unexpected failure'));
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '提交审批' }));

    expect(await screen.findByText('Chief 范围判定失败，请重试。')).toBeInTheDocument();
    expect(approvalApi.freeze).not.toHaveBeenCalled();
  });

  it('shows classification progress while waiting for Chief', async () => {
    let complete!: () => void;
    vi.mocked(approvalApi.overview).mockResolvedValue(publishedOverview);
    vi.mocked(approvalApi.classify).mockReturnValue(new Promise<void>((resolve) => { complete = resolve; }));
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '提交审批' }));

    fireEvent.click(await screen.findByRole('button', { name: /正在Chief 范围判定…/ }));
    expect(approvalApi.classify).toHaveBeenCalledTimes(1);
    expect(approvalApi.freeze).not.toHaveBeenCalled();
    await act(async () => complete());
    await waitFor(() => expect(approvalApi.openRound).toHaveBeenCalledWith(100));
  });

  it('reports successful submission separately from a failed status refresh', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValueOnce(publishedOverview)
      .mockRejectedValueOnce(new ApiError('10000', 'temporary read failure', null));
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '提交审批' }));

    expect(await screen.findByText('审批已提交，但最新状态读取失败，请刷新页面查看。')).toBeInTheDocument();
    expect(approvalApi.openRound).toHaveBeenCalledTimes(1);
  });

  it('renders the failure stage in English while preserving the backend reason', async () => {
    await i18n.changeLanguage('en-US');
    try {
      const reason = 'Workitem material is missing business goals or scope.';
      vi.mocked(approvalApi.overview).mockResolvedValue(publishedOverview);
      vi.mocked(approvalApi.classify).mockRejectedValue(new ApiError('409', reason, null));
      renderPage();
      fireEvent.click(await screen.findByRole('button', { name: 'Submit for approval' }));
      expect(await screen.findByText(`Chief scope classification failed: ${reason}`)).toBeInTheDocument();
    } finally {
      await act(async () => { await i18n.changeLanguage('zh-CN'); });
    }
  });

  it('votes reject and request changes on a pending round', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValue({
      ...overview,
      policy: { version: 2, reason: 'init', modules: [], groups: [], chief: overview.chief },
      round: {
        id: 22,
        roundNo: 3,
        status: 'PENDING',
        policyVersion: 2,
        specId: 5,
        groups: [{
          groupKey: 'MODULE:auth',
          ruleType: 'ANY',
          threshold: 1,
          requiredUserId: null,
          memberIds: [7],
          votes: [],
        }],
        grant: null,
      },
    });
    vi.mocked(approvalApi.vote).mockResolvedValue({} as never);
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '要求修改' }));
    await waitFor(() => expect(approvalApi.vote).toHaveBeenCalledWith(
      22, { groupKey: 'MODULE:auth', decision: 'CHANGES_REQUESTED' }));
    fireEvent.click(screen.getByRole('button', { name: /拒\s*绝/ }));
    await waitFor(() => expect(approvalApi.vote).toHaveBeenCalledWith(
      22, { groupKey: 'MODULE:auth', decision: 'REJECT' }));
  });

  it('keeps member chat available without approval or a configured Chief', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValue({
      ...overview,
      chief: { ready: false, agentId: null, executorId: null, reason: 'CONFIGURATION_REQUIRED' },
    });
    renderPage();

    expect(await screen.findByText('Chief 暂不可用，仍可正常讨论')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '整理并同步到工单评论' })).toBeDisabled();
    expect(screen.queryByText('暂无有效批准')).not.toBeInTheDocument();
    const input = screen.getByPlaceholderText('输入消息，@成员或 @Chief');
    fireEvent.change(input, { target: { value: '继续讨论' } });
    fireEvent.keyDown(input, { key: 'Enter' });
    await waitFor(() => expect(discussionApi.post).toHaveBeenCalledWith('key-a',
      expect.objectContaining({ content: '继续讨论' })));
    expect(discussionApi.chief).not.toHaveBeenCalled();
  });

  it('keeps discussion usable if approval overview fails', async () => {
    vi.mocked(approvalApi.overview).mockRejectedValue(new Error('offline'));
    renderPage();
    expect(await screen.findByPlaceholderText('输入消息，@成员或 @Chief')).toBeEnabled();
    expect(screen.getByText('我的消息')).toBeInTheDocument();
    expect(screen.queryByText('讨论加载失败')).not.toBeInTheDocument();
  });

  it('explicitly asks Chief to post a summary without a policy and reports duplicates', async () => {
    vi.mocked(discussionApi.chief).mockResolvedValueOnce({ alreadySynced: false }).mockResolvedValueOnce({ alreadySynced: true });
    renderPage();
    const sync = await screen.findByRole('button', { name: '整理并同步到工单评论' });
    expect(screen.getByText(/Chief 会结合工单已有的需求说明/)).toHaveTextContent('仅将纪要发布到工单评论');
    await waitFor(() => expect(sync).toBeEnabled());
    fireEvent.click(sync);
    expect(await screen.findByText('Chief 已将讨论纪要发布到工单评论。')).toBeInTheDocument();
    expect(discussionApi.chief).toHaveBeenCalledWith('key-a', 'SYNC_COMMENT');
    expect(approvalApi.openRound).not.toHaveBeenCalled();
    await waitFor(() => expect(sync).toBeEnabled());
    fireEvent.click(sync);
    expect(await screen.findByText('这批发言已同步，未重复发布。')).toBeInTheDocument();
  });

  it('searches messages and shows the hits', async () => {
    vi.mocked(discussionApi.search).mockResolvedValue({
      messages: [{ ...messages[0], id: 5, content: '命中的消息' }],
      keyword: '命中',
    });
    renderPage();
    const search = await screen.findByPlaceholderText('搜索消息');

    fireEvent.change(search, { target: { value: '命中' } });
    fireEvent.keyDown(search, { key: 'Enter', code: 'Enter' });

    await waitFor(() => expect(discussionApi.search).toHaveBeenCalledWith('key-a', '命中', {
      senderId: undefined,
      from: undefined,
      to: undefined,
    }));
    expect(await screen.findByText('命中的消息')).toBeInTheDocument();
  });

  it('guides MCP setup next to sharing and copies only instructions and the public discussion address', async () => {
    const copy = vi.spyOn(clipboard, 'copyTextToClipboard').mockResolvedValue(true);
    renderPage();
    try {
      const share = await screen.findByRole('button', { name: '复制链接' });
      const guide = screen.getByRole('button', { name: '通过 MCP 参与' });
      expect(share.nextElementSibling).toBe(guide);
      fireEvent.click(guide);
      const create = await screen.findByRole('link', { name: '新建 MCP 令牌' });
      expect(create).toHaveAttribute('href', '/profile/settings?tab=mcp&create=1');
      fireEvent.click(screen.getByRole('button', { name: '复制参与指令' }));
      const address = window.location.origin + '/discussions/key-a?workspaceId=1';
      expect(copy).toHaveBeenCalledWith(i18n.t('discussion:mcpGuide.prompt', { url: address }));
      expect(copy.mock.calls[0][0]).not.toMatch(/Bearer|awmcp_|awchat_/);
      expect(await screen.findByText('参与指令已复制')).toBeInTheDocument();
    } finally {
      copy.mockRestore();
    }
  });

  it('reports a failed copy without showing success or disabling the link button', async () => {
    const copyText = vi.spyOn(clipboard, 'copyTextToClipboard').mockResolvedValueOnce(false);
    renderPage();
    try {
      const copy = await screen.findByRole('button', { name: '复制链接' });
      fireEvent.click(copy);
      expect(await screen.findByText('复制失败，请检查浏览器剪贴板权限')).toBeVisible();
      expect(screen.queryByText('链接已复制到剪贴板')).not.toBeInTheDocument();
      expect(copy).toBeEnabled();
    } finally {
      copyText.mockRestore();
    }
  });

  it('renders system events, revoked messages, grant and spec details', async () => {
    vi.mocked(discussionApi.messages).mockResolvedValue([
      { ...messages[0], id: 3, senderType: 'SYSTEM', senderId: 0, content: '系统事件消息' },
      { ...messages[1], id: 4, revoked: true, content: null },
      messages[0],
      messages[1],
    ]);
    vi.mocked(approvalApi.overview).mockResolvedValue({
      ...overview,
      policy: { version: 2, reason: 'x', modules: [], groups: [], chief: overview.chief },
      round: {
        id: 21,
        roundNo: 2,
        status: 'APPROVED',
        policyVersion: 2,
        specId: 5,
        groups: [
          {
            groupKey: 'FALLBACK',
            ruleType: 'ANY',
            threshold: 1,
            requiredUserId: null,
            memberIds: [8],
            votes: ['8:APPROVE'],
          },
        ],
        grant: {
          id: 9,
          status: 'ACTIVE',
          policyVersion: 2,
          specDigest: 'abcdef123456',
          expiresAt: 1_700_000_000_000,
        },
      },
      spec: { id: 5, specNo: 3, contentDigest: 'abcdef1234567890' },
      grant: { id: 9, status: 'ACTIVE', policyVersion: 2, specDigest: 'abcdef123456', expiresAt: 1_700_000_000_000 },
    });
    renderPage();

    expect(await screen.findByText('系统事件消息')).toBeInTheDocument();
    expect(screen.getByText('该消息已撤回')).toBeInTheDocument();
    expect(screen.getByText('成员 #8 · 同意')).toBeInTheDocument();
    expect(screen.getByText(/有效期至/)).toBeInTheDocument();
    expect(screen.getByText(/执行版本 V3/)).toBeInTheDocument();
  });

  it('shows the unread divider at the first unread message', async () => {
    renderPage();

    expect(await screen.findByText('未读消息')).toBeInTheDocument();
  });

  it('keeps sender and time filters collapsed by default and resets them when leaving search', async () => {
    vi.mocked(discussionApi.search).mockResolvedValue({ messages: [], keyword: 'hi' });
    renderPage();
    const search = await screen.findByPlaceholderText('搜索消息');
    const toggle = screen.getByRole('button', { name: '按发言人或时间筛选' });
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    for (const field of ['发送人 ID', '开始时间', '结束时间']) {
      expect(screen.getByPlaceholderText(field)).not.toBeVisible();
    }
    fireEvent.change(search, { target: { value: 'hi' } });
    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByPlaceholderText('发送人 ID')).toBeVisible();
    fireEvent.change(screen.getByPlaceholderText('发送人 ID'), { target: { value: '8' } });
    fireEvent.change(screen.getByPlaceholderText('开始时间'), { target: { value: '2026-12-10T10:00' } });
    fireEvent.change(screen.getByPlaceholderText('结束时间'), { target: { value: '2026-12-10T11:00' } });

    fireEvent.click(toggle);
    expect(screen.getByPlaceholderText('发送人 ID')).not.toBeVisible();
    fireEvent.click(toggle);
    expect(discussionApi.search).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: /^筛\s*选$/ }));

    await waitFor(() => expect(discussionApi.search).toHaveBeenCalledWith('key-a', 'hi', {
      senderId: 8,
      from: new Date('2026-12-10T10:00').getTime(),
      to: new Date('2026-12-10T11:00').getTime(),
    }));
    fireEvent.click(await screen.findByText('返回最新消息'));
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    expect(search).toHaveValue('');
    for (const field of ['发送人 ID', '开始时间', '结束时间']) {
      expect(screen.getByPlaceholderText(field)).toHaveValue('');
    }
  });

  it('renders code blocks with copy-code and attachment refs', async () => {
    vi.mocked(discussionApi.messages).mockResolvedValue([
      {
        ...messages[1],
        id: 6,
        content: '```js\nconst a = 1;\n```',
        attachmentRefs: '[1]',
      },
    ]);
    renderPage();

    expect(await screen.findByRole('button', { name: '复制内容' })).toBeInTheDocument();
    expect(screen.getByText('附件')).toBeInTheDocument();
    expect(screen.getByText('附件 #1')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '打开' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '下载' })).toBeInTheDocument();
  });

  it('resolves attachment links through the discussion permission endpoint', async () => {
    vi.mocked(discussionApi.messages).mockResolvedValue([
      { ...messages[1], id: 8, content: '带附件', attachmentRefs: '[77]' },
    ]);
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '复制附件链接' }));

    await waitFor(() => expect(discussionApi.attachmentLink).toHaveBeenCalledWith('key-a', 77));
  });

  it('reads legacy upload-view attachment IDs without trusting their supplied metadata', async () => {
    vi.mocked(discussionApi.messages).mockResolvedValue([
      { ...messages[1], id: 8, content: '历史附件',
        attachmentRefs: '[{"id":77,"name":"untrusted-preview-name","size":999}]' },
    ]);
    renderPage();
    expect(await screen.findByText('附件 #77')).toBeInTheDocument();
    expect(screen.queryByText(/untrusted-preview-name/)).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '复制附件链接' }));
    await waitFor(() => expect(discussionApi.attachmentLink).toHaveBeenCalledWith('key-a', 77));
  });

  it('loads earlier messages with beforeId and prepends them', async () => {
    const many = Array.from({ length: 30 }, (_, index) => ({
      ...messages[1],
      id: 30 - index,
      content: `历史消息 ${30 - index}`,
    }));
    vi.mocked(discussionApi.messages).mockResolvedValue(many);
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '加载更早消息' }));

    await waitFor(() => expect(discussionApi.messages).toHaveBeenCalledWith('key-a', 1));
  });

  it('copies message text and code without requiring clipboard support', async () => {
    vi.mocked(discussionApi.messages).mockResolvedValue([
      { ...messages[1], id: 6, content: '## 讨论摘要\n\n**关键结论**\n\n- 正文\n\n```js\nconst a = 1;\n```' },
    ]);
    renderPage();
    await screen.findByRole('heading', { name: '讨论摘要', level: 2 });
    expect(screen.getByText('关键结论').tagName).toBe('STRONG');
    expect(within(document.getElementById('message-6')!).getByText('正文').tagName).toBe('LI');

    fireEvent.click(screen.getByRole('button', { name: '复制正文' }));
    fireEvent.click(screen.getByRole('button', { name: '复制内容' }));

    expect(screen.getByText('const a = 1;')).toBeInTheDocument();
  });

  it.each(['https://oss.test/paste.PNG?signature=abc', '/api/daemon/local-objects/token'])(
    'previews a discussion image in place and releases its object URL for %s', async (link) => {
      vi.mocked(discussionApi.messages).mockResolvedValue([{ ...messages[1], attachmentRefs: '[77]' }]);
      vi.mocked(discussionApi.attachmentLink).mockResolvedValue(link);
      vi.mocked(getArtifactPreviewBlob).mockResolvedValue(new Blob(['png'], { type: 'image/png' }));
      const open = vi.spyOn(window, 'open').mockReturnValue(null);
      try {
        renderPage();
        const button = await screen.findByRole('button', { name: '打开' });
        expect(getArtifactPreviewBlob).not.toHaveBeenCalled();
        fireEvent.click(button);
        await waitFor(() => expect(document.querySelector('.ant-image-preview-img'))
          .toHaveAttribute('src', 'blob:discussion-preview'));
        expect(discussionApi.attachmentLink).toHaveBeenCalledWith('key-a', 77);
        expect(getArtifactPreviewBlob).toHaveBeenCalledWith(77);
        expect(open).not.toHaveBeenCalled();
        fireEvent.click(document.querySelector('.ant-image-preview-close')!);
        await waitFor(() => expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:discussion-preview'));
      } finally {
        open.mockRestore();
      }
    },
  );

  it('does not fetch a preview when the discussion attachment check fails', async () => {
    vi.mocked(discussionApi.messages).mockResolvedValue([{ ...messages[1], attachmentRefs: '[77]' }]);
    vi.mocked(discussionApi.attachmentLink).mockRejectedValue(new Error('denied'));
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '打开' }));
    expect(await screen.findByText('预览失败，请重试或下载附件')).toBeVisible();
    expect(getArtifactPreviewBlob).not.toHaveBeenCalled();
  });

  it('opens and downloads attachments through the permission endpoint', async () => {
    const open = vi.spyOn(window, 'open').mockReturnValue(null);
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
    vi.mocked(discussionApi.messages).mockResolvedValue([
      { ...messages[1], id: 8, content: '带附件', attachmentRefs: '[77]' },
    ]);
    vi.mocked(discussionApi.attachmentLink).mockResolvedValue('https://artifact/77.pdf');
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '打开' }));
    fireEvent.click(screen.getByRole('button', { name: '下载' }));

    await waitFor(() => expect(discussionApi.attachmentLink).toHaveBeenCalledWith('key-a', 77));
    expect(open).toHaveBeenCalledWith('https://artifact/77.pdf', '_blank', 'noopener,noreferrer');
    expect(getArtifactPreviewBlob).not.toHaveBeenCalled();
    expect(click).toHaveBeenCalled();
    open.mockRestore();
    click.mockRestore();
  });

  it('falls back to raw attachment refs when they are not id arrays', async () => {
    vi.mocked(discussionApi.messages).mockResolvedValue([
      { ...messages[1], id: 10, content: '非数组', attachmentRefs: '5' },
      { ...messages[1], id: 11, content: '非法 JSON', attachmentRefs: 'not-json' },
    ]);
    renderPage();

    expect(await screen.findByText('5')).toBeInTheDocument();
    expect(screen.getByText('not-json')).toBeInTheDocument();
  });

  it('uploads attachments before posting a message', async () => {
    vi.mocked(discussionApi.uploadAttachments).mockResolvedValue([{ id: 77, name: 'a.txt', size: 2 }]);
    renderPage();
    await screen.findByText('工单甲');

    const input = document.querySelector('input[type="file"]') as HTMLInputElement;
    fireEvent.change(input, { target: { files: [new File(['hi'], 'a.txt', { type: 'text/plain' })] } });
    expect((await screen.findAllByText('a.txt')).length).toBeGreaterThan(0);
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));

    await waitFor(() => expect(discussionApi.uploadAttachments).toHaveBeenCalled());
    await waitFor(() => expect(discussionApi.post).toHaveBeenCalledWith('key-a', expect.objectContaining({
      kind: 'FILE',
      attachmentRefs: '[77]',
    })));
  });

  it('renders only an excerpt until the linked workitem is expanded', async () => {
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, workitem: { ...openView.workitem,
      contentMd: 'Long content '.repeat(30) + '**Final section**' } });
    renderPage();
    const panel = within(await screen.findByRole('region', { name: '关联工单详情' }));
    const link = panel.getByRole('link', { name: '查看工单' });
    expect(link).toHaveAttribute('href', '/workitems/100?workspaceId=1');
    expect(link).toHaveAttribute('target', '_blank');
    expect(panel.getByText('#100 工单甲')).toBeVisible();
    expect(panel.queryByText('Final section')).not.toBeInTheDocument();
    fireEvent.click(panel.getByText('展开查看全部'));
    expect(await panel.findByText('Final section')).toBeVisible();
    fireEvent.click(panel.getByText('收起工单详情'));
    expect(panel.queryByText('Final section')).not.toBeInTheDocument();
  });

  it('pastes screenshots when lastModifiedDate is a read-only browser getter', async () => {
    const descriptor = Object.getOwnPropertyDescriptor(File.prototype, 'lastModifiedDate');
    Object.defineProperty(File.prototype, 'lastModifiedDate', { configurable: true, get: () => new Date() });
    try {
      renderPage();
      const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief');
      const screenshot = new File(['png'], 'image.png', { type: 'image/png' });
      fireEvent.paste(input, { clipboardData: { files: [screenshot] } });
      expect(await screen.findByText(/粘贴-.*\.png/)).toBeVisible();
    } finally {
      if (descriptor) Object.defineProperty(File.prototype, 'lastModifiedDate', descriptor);
      else Reflect.deleteProperty(File.prototype, 'lastModifiedDate');
    }
  });

  it.each(['items', 'files'] as const)('pastes a screenshot from clipboard %s and sends it as an attachment', async (source) => {
    vi.mocked(discussionApi.uploadAttachments).mockResolvedValue([{ id: 77, name: 'screen.png', size: 3 }]);
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief');
    const draft = source === 'items' ? '' : '请看这张截图';
    fireEvent.change(input, { target: { value: draft } });
    const image = new File(['png'], 'image.png', { type: 'image/png' });
    const clipboardData = source === 'items'
      ? { items: [{ kind: 'file', type: image.type, getAsFile: () => image }], files: [] }
      : { items: [], files: [image] };

    expect(fireEvent.paste(input, { clipboardData })).toBe(false);
    await screen.findByText(/粘贴-.*\.png/);
    expect(input).toHaveValue(draft);
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));

    await waitFor(() => expect(discussionApi.uploadAttachments).toHaveBeenCalled());
    const files = vi.mocked(discussionApi.uploadAttachments).mock.calls[0][1];
    expect(files).toHaveLength(1);
    expect(files[0].type).toBe('image/png');
    expect(files[0].size).toBe(image.size);
    expect(files[0].name).toMatch(/^粘贴-.*\.png$/);
    await waitFor(() => expect(discussionApi.post).toHaveBeenCalledWith('key-a', expect.objectContaining({
      content: draft || undefined, kind: draft ? 'TEXT' : 'FILE', attachmentRefs: '[77]',
    })));
    await waitFor(() => expect(screen.queryByText(files[0].name)).not.toBeInTheDocument());
  });

  it('keeps repeated screenshots as separate attachments with unique names', async () => {
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief');
    const clock = vi.spyOn(Date, 'now').mockReturnValue(1_700_000_000_000);
    try {
      const image = new File(['png'], 'image.png', { type: 'image/png' });
      const clipboardData = { files: [image] };
      fireEvent.paste(input, { clipboardData });
      fireEvent.paste(input, { clipboardData });
      fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
      await waitFor(() => expect(discussionApi.uploadAttachments).toHaveBeenCalled());
      const files = vi.mocked(discussionApi.uploadAttachments).mock.calls[0][1];
      expect(files).toHaveLength(2);
      expect(new Set(files.map((file) => file.name)).size).toBe(2);
    } finally {
      clock.mockRestore();
    }
  });

  it('leaves normal text pasting to the input', async () => {
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief');
    expect(fireEvent.paste(input, { clipboardData: { items: [{ kind: 'string', type: 'text/plain' }], files: [] } })).toBe(true);
    expect(discussionApi.uploadAttachments).not.toHaveBeenCalled();
  });

  it('shows an error when attachment upload fails', async () => {
    vi.mocked(discussionApi.uploadAttachments).mockRejectedValue(new Error('boom'));
    renderPage();
    await screen.findByText('工单甲');

    const input = document.querySelector('input[type="file"]') as HTMLInputElement;
    fireEvent.change(input, { target: { files: [new File(['hi'], 'a.txt', { type: 'text/plain' })] } });
    expect((await screen.findAllByText('a.txt')).length).toBeGreaterThan(0);
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));

    expect(await screen.findByText('附件操作失败')).toBeInTheDocument();
  });

  it('runs Chief summary and adopts a proposal after showing its diff', async () => {
    vi.mocked(discussionApi.chief).mockResolvedValue({});
    vi.mocked(discussionApi.adoptProposal).mockResolvedValue({});
    vi.mocked(discussionApi.proposals).mockResolvedValue([{
      messageId: 56,
      createdAt: 1,
      proposedTitle: '新标题',
      proposedContentMd: '新正文',
      currentTitle: '旧标题',
      currentContentMd: '旧正文',
    }, {
      messageId: 57,
      createdAt: 1,
      proposedTitle: null,
      proposedContentMd: null,
      currentTitle: '旧标题',
      currentContentMd: '旧正文',
    }]);
    renderPage();

    expect(await screen.findByText('上下文提案')).toBeInTheDocument();
    expect(screen.getByText('未命名提案')).toBeInTheDocument();
    expect(screen.getAllByText('新标题').length).toBeGreaterThan(0);
    expect(screen.getAllByText('旧标题').length).toBeGreaterThan(0);
    expect(document.querySelector('.proposal-diff-removed')?.textContent).toContain('旧正文');
    expect(document.querySelector('.proposal-diff-added')?.textContent).toContain('新正文');

    fireEvent.click(screen.getAllByRole('button', { name: /采\s*用/ })[0]);
    fireEvent.click(await screen.findByRole('button', { name: '确认采用' }));
    await waitFor(() => expect(discussionApi.adoptProposal).toHaveBeenCalledWith('key-a', 56));

    fireEvent.click(screen.getByRole('button', { name: '总结讨论' }));
    await waitFor(() => expect(discussionApi.chief).toHaveBeenCalledWith('key-a', 'SUMMARY'));
  });

  it('shows no diff hint when the proposal matches the current content', async () => {
    vi.mocked(discussionApi.proposals).mockResolvedValue([{
      messageId: 58,
      createdAt: 1,
      proposedTitle: '同名标题',
      proposedContentMd: '正文',
      currentTitle: '同名标题',
      currentContentMd: '正文',
    }]);
    renderPage();

    expect(await screen.findByText('正文无变化')).toBeInTheDocument();
    expect(document.querySelector('.proposal-diff-removed')).toBeNull();
  });

  it('keeps participant invitations available for a read-only discussion', async () => {
    vi.mocked(discussionApi.get).mockResolvedValue({
      ...openView,
      canWrite: false,
      discussion: { ...openView.discussion, lifecycle: 'READ_ONLY', closedReason: 'WORKITEM_DELIVERED' },
    });
    vi.mocked(approvalApi.workspaceMembers).mockResolvedValue([{ userId: 8, nickname: '成员八', username: 'm8' }]);
    renderPage();

    expect(await screen.findByText('工单已结束，讨论只读')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /邀\s*请/ })).toBeInTheDocument();
  });

  it.each(['成员八', 'Chief'])('offers newly invited %s in mentions without triggering Chief', async (name) => {
    vi.mocked(approvalApi.workspaceMembers).mockResolvedValue([
      { userId: 7, nickname: '发起成员', username: 'creator' },
      { userId: 8, nickname: name, username: 'member8' },
      { userId: 9, nickname: '未加入成员', username: 'member9' },
    ]);
    vi.mocked(discussionApi.inviteParticipant).mockResolvedValue([
      ...openView.participants, { userId: 8, role: 'MEMBER' },
    ]);
    renderPage();
    const memberPanel = await screen.findByRole('region', { name: '讨论成员' });
    const inviteSelect = within(memberPanel).getByRole('combobox', { name: '选择要邀请的成员' });
    fireEvent.mouseDown(inviteSelect);
    fireEvent.click(await screen.findByTitle(name));
    fireEvent.click(within(memberPanel).getByRole('button', { name: /邀\s*请/ }));
    await waitFor(() => expect(discussionApi.inviteParticipant).toHaveBeenCalledWith('key-a', 8));
    await waitFor(() => expect(within(memberPanel).getByText(name)).toBeInTheDocument());
    expect(document.querySelector('.discussion-header-meta')).not.toHaveTextContent(name);

    const value = name === 'Chief' ? 'Chief#8' : name;
    const input = screen.getByPlaceholderText('输入消息，@成员或 @Chief') as HTMLTextAreaElement;
    fireEvent.change(input, { target: { value: `@${value}` } });
    input.setSelectionRange(input.value.length, input.value.length);
    fireEvent.keyUp(input, { key: '8', keyCode: 56, which: 56 });
    const label = name === 'Chief' ? 'Chief · 成员 #8' : name;
    expect(await screen.findByRole('menuitem', { name: label })).toBeInTheDocument();
    expect(screen.queryByRole('menuitem', { name: '未加入成员' })).not.toBeInTheDocument();
    fireEvent.keyDown(input, { key: 'Enter', code: 'Enter', keyCode: 13, which: 13 });
    expect(input).toHaveValue(`@${value} `);
    expect(discussionApi.post).not.toHaveBeenCalled();
    expect(screen.queryByLabelText('Chief 处理方式')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(discussionApi.post).toHaveBeenCalledWith('key-a', expect.objectContaining({ content: `@${value}` })));
    expect(vi.mocked(discussionApi.post).mock.calls[0][1].mentions).toEqual([{ type: 'HUMAN', id: 8, name: value }]);
    expect(discussionApi.chief).not.toHaveBeenCalled();
  });

  it('highlights saved mentions using the stored name even after a rename', async () => {
    vi.mocked(discussionApi.messages).mockResolvedValue([{ ...messages[1], content: '@OldName @Chief',
      mentions: [{ type: 'HUMAN', id: 8, name: 'OldName' }, { type: 'CHIEF', id: 3 }] }]);
    renderPage();
    await screen.findByText('@OldName');
    expect(document.querySelectorAll('.discussion-bubble-body [data-type="mention"]')).toHaveLength(2);
  });

  it('removes a member participant from the discussion', async () => {
    vi.mocked(discussionApi.get).mockResolvedValue({
      ...openView,
      participants: [{ userId: 7, role: 'CREATOR' }, { userId: 8, role: 'MEMBER' }],
    });
    vi.mocked(discussionApi.removeParticipant).mockResolvedValue([{ userId: 7, role: 'CREATOR' }]);
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '移除参与者' }));

    await waitFor(() => expect(discussionApi.removeParticipant).toHaveBeenCalledWith('key-a', 8));
  });

  it('loads and locates a message referenced by the link', async () => {
    vi.mocked(discussionApi.context).mockResolvedValue({
      messages: [{ ...messages[1], id: 98, content: '目标前文' },
        { ...messages[1], id: 99, content: '目标消息' }, { ...messages[1], id: 100, content: '目标后文' }],
      beforeCursor: 98, afterCursor: 100,
    });
    renderPage('/discussions/key-a?message=99');

    expect(await screen.findByText('目标消息')).toBeInTheDocument();
    expect(screen.getByText('目标前文')).toBeInTheDocument();
    expect(screen.getByText('目标后文')).toBeInTheDocument();
    expect(discussionApi.context).toHaveBeenCalledWith('key-a', 99);
  });

  it('shows the load failure message', async () => {
    vi.mocked(discussionApi.get).mockRejectedValue(new Error('boom'));
    renderPage();

    expect(await screen.findByText('讨论加载失败')).toBeInTheDocument();
    vi.mocked(discussionApi.get).mockResolvedValue(openView);
    fireEvent.click(screen.getByRole('button', { name: /重\s*试/ }));
    expect(await screen.findByText('我的消息')).toBeInTheDocument();
    expect(screen.queryByText('讨论加载失败')).not.toBeInTheDocument();
  });

  it('clears a recovered refresh failure while retaining the loaded history', async () => {
    renderPage();
    await screen.findByText('我的消息');
    vi.mocked(discussionApi.get).mockRejectedValueOnce(new Error('temporary read failure'));
    fireEvent(window, new Event('focus'));
    await screen.findByText('刷新失败，将自动重试；当前内容仍可查看');
    expect(screen.getByText('我的消息')).toBeInTheDocument();

    vi.mocked(discussionApi.messages).mockResolvedValue([{ ...messages[0], id: 3, content: '恢复后的新消息' }]);
    fireEvent(window, new Event('focus'));
    await screen.findByText('恢复后的新消息');
    expect(screen.queryByText('刷新失败，将自动重试；当前内容仍可查看')).not.toBeInTheDocument();
    expect(screen.getByText('我的消息')).toBeInTheDocument();
  });

  it('keeps an action failure visible after a successful background read', async () => {
    vi.mocked(discussionApi.chief).mockRejectedValue(new Error('action rejected'));
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '总结讨论' }));
    await screen.findByText('Chief 任务失败，请检查就绪状态');
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView,
      workitem: { ...openView.workitem, title: '已成功刷新但保留动作错误' } });
    fireEvent(window, new Event('focus'));
    await screen.findByText('已成功刷新但保留动作错误');
    expect(screen.getByText('Chief 任务失败，请检查就绪状态')).toBeInTheDocument();
  });

  it('ignores an old read failure after switching away and back to the same workspace', async () => {
    let rejectOld!: (reason: Error) => void;
    vi.mocked(discussionApi.get).mockReturnValueOnce(new Promise((_, reject) => { rejectOld = reject; }));
    const page = renderPage();
    await waitFor(() => expect(discussionApi.get).toHaveBeenCalledTimes(1));
    const rerenderPage = () => page.rerender(<MemoryRouter initialEntries={['/discussions/key-a']}>
      <SearchProbe />
      <Routes><Route path="/discussions/:key" element={<DiscussionPage />} /></Routes>
    </MemoryRouter>);
    authState.currentWorkspace = { id: 2 };
    rerenderPage();
    await screen.findByText('我的消息');
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView,
      workitem: { ...openView.workitem, title: '重返当前空间' } });
    authState.currentWorkspace = { id: 1 };
    rerenderPage();
    await screen.findByText('重返当前空间');
    await act(async () => { rejectOld(new Error('old scope')); });
    expect(screen.queryByText('讨论加载失败')).not.toBeInTheDocument();
    expect(screen.queryByText('刷新失败，将自动重试；当前内容仍可查看')).not.toBeInTheDocument();
    expect(screen.getByText('重返当前空间')).toBeInTheDocument();
  });

  it('refreshes another participant message, lifecycle and policy on focus without discarding loaded history', async () => {
    renderPage();
    await screen.findByText('我的消息');
    const list = document.querySelector('.discussion-messages') as HTMLOListElement;
    Object.defineProperties(list, {
      scrollHeight: { configurable: true, value: 1200 },
      clientHeight: { configurable: true, value: 300 },
    });
    list.scrollTop = 200;
    vi.mocked(discussionApi.messages).mockResolvedValue([{ ...messages[0], id: 3, content: '另一个窗口发送' }]);
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, canWrite: false,
      discussion: { ...openView.discussion, lifecycle: 'READ_ONLY' } });
    vi.mocked(approvalApi.overview).mockResolvedValue({ ...overview,
      policy: { version: 9, reason: 'updated', modules: [], groups: [], chief: overview.chief } });

    fireEvent(window, new Event('focus'));

    expect(await screen.findByText('另一个窗口发送')).toBeInTheDocument();
    expect(screen.getByText('我的消息')).toBeInTheDocument();
    expect(screen.getByText('当前规则 V9')).toBeInTheDocument();
    expect(screen.getByText('工单已结束，讨论只读')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '有新消息，回到最新' })).toBeInTheDocument();
    expect(list.scrollTop).toBe(200);
  });

  it('can resubmit a rejected round and disables resubmission while Chief is unavailable', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValue({ ...overview, canSubmit: true,
      policy: { version: 2, reason: 'init', modules: [], groups: [], chief: overview.chief },
      round: { id: 22, roundNo: 1, status: 'REJECTED', policyVersion: 2, specId: 5, groups: [], grant: null } });
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '重新提交审批' }));
    await waitFor(() => expect(approvalApi.openRound).toHaveBeenCalledWith(100));
    vi.mocked(approvalApi.overview).mockResolvedValue({ ...overview, canSubmit: true,
      policy: { version: 3, reason: 'init', modules: [], groups: [], chief: overview.chief },
      chief: { ready: false, agentId: 3, executorId: null, reason: null } });
    fireEvent(window, new Event('focus'));
    expect(await screen.findByRole('button', { name: '提交审批' })).toBeDisabled();
  });

  it('links back to the workspace list and refocuses the composer after a successful send', async () => {
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief');
    expect(screen.getByRole('link', { name: '返回讨论列表' })).toHaveAttribute('href', '/discussions?workspaceId=1');
    fireEvent.change(input, { target: { value: 'hello' } });
    const button = screen.getByRole('button', { name: /发\s*送/ });
    button.focus();
    fireEvent.click(button);
    await waitFor(() => expect(input).toHaveFocus());
    expect(input).toHaveValue('');
  });

  it('labels local replies as a delegated agent even when the author owns the invitation', async () => {
    vi.mocked(discussionApi.messages).mockResolvedValue([{ ...messages[0], senderId: 7,
      senderType: 'LOCAL_CODEX', kind: 'TEXT', content: 'local response' }]);
    renderPage();
    expect(await screen.findByText(/Codex（本地 · /)).toBeInTheDocument();
    expect(screen.getByText('local response')).toBeInTheDocument();
  });

  it('offers all eligible agent shortcuts beside attachments and inserts a structured mention', async () => {
    vi.mocked(discussionApi.agentReply).mockResolvedValue({ ...messages[0], id: 3, senderType: 'AGENT', kind: 'AGENT_REPLY' });
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, agents: [
      { id: 8, name: 'Review QA', versionId: 52 }, { id: 9, name: '澄清员', versionId: 53 },
    ] });
    renderPage();
    const shortcut = await screen.findByRole('button', { name: '@澄清员' });
    await waitFor(() => expect(shortcut).toBeEnabled());
    expect(screen.getByRole('button', { name: '@Review QA' })).toBeEnabled();
    expect(await screen.findByRole('button', { name: '@Chief' })).toBeEnabled();
    fireEvent.click(shortcut);
    fireEvent.click(shortcut);
    expect(screen.getByPlaceholderText('输入消息，@成员或 @Chief')).toHaveValue('@澄清员 ');
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(discussionApi.agentReply).toHaveBeenCalledWith('key-a', 1, 9));
  });

  it('keeps offline workers visible but excludes them from both shortcuts and keyboard mentions', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValue({ ...overview,
      chief: { ...overview.chief, ready: false, reason: 'EXECUTOR_OFFLINE' } });
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, agents: [
      { id: 8, name: 'Review QA', versionId: 52 }, { id: 9, name: 'Review UI', versionId: 53 },
    ] });
    listExecutors.mockResolvedValue([{ agentId: 8, status: 'OFFLINE' }, { agentId: 9, status: 'OFFLINE' },
      { agentId: 9, status: 'ONLINE' }]);
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief') as HTMLTextAreaElement;
    fireEvent.click(screen.getByRole('tab', { name: '数字人' }));
    await waitFor(() => expect(screen.getByRole('button', { name: '@Review UI' })).toBeEnabled());
    for (const name of ['Chief', 'Review QA']) {
      const row = screen.getByRole('button', { name: `提及 ${name}` });
      expect(row).toBeDisabled();
      expect(row.querySelector('.discussion-agent-status')).toHaveAttribute('title', '离线');
      const shortcut = screen.getByRole('button', { name: `@${name}` });
      expect(shortcut).toBeDisabled();
      fireEvent.click(shortcut);
      fireEvent.click(row);
    }
    expect(input).toHaveValue('');
    fireEvent.change(input, { target: { value: '@Re' } });
    input.setSelectionRange(3, 3);
    fireEvent.keyUp(input, { key: 'e', keyCode: 69, which: 69 });
    expect(await screen.findByRole('menuitem', { name: 'Review UI · 数字人' })).toBeInTheDocument();
    expect(screen.queryByRole('menuitem', { name: 'Review QA · 数字人' })).toBeNull();
  });

  it('does not retarget a highlighted keyboard mention when that worker disconnects', async () => {
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, agents: [
      { id: 8, name: 'Review QA', versionId: 52 }, { id: 9, name: 'Review UI', versionId: 53 },
    ] });
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief') as HTMLTextAreaElement;
    await waitFor(() => expect(screen.getByRole('button', { name: '@Review UI' })).toBeEnabled());
    fireEvent.change(input, { target: { value: '@Re' } });
    input.setSelectionRange(3, 3);
    fireEvent.keyUp(input, { key: 'e', keyCode: 69, which: 69 });
    const option = await screen.findByRole('menuitem', { name: 'Review UI · 数字人' });
    fireEvent.keyDown(input, { key: 'ArrowDown', keyCode: 40, which: 40 });
    listExecutors.mockResolvedValue([{ agentId: 8, status: 'ONLINE' }]);
    fireEvent.focus(window);
    await waitFor(() => expect(option).toHaveAttribute('aria-disabled', 'true'));
    fireEvent.keyDown(input, { key: 'Enter', keyCode: 13, which: 13 });
    expect(input).toHaveValue('@Re');
    expect(discussionApi.post).not.toHaveBeenCalled();
  });

  it('protects a selected mention across outages and lets the user send the draft after reconnection', async () => {
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, agents: [{ id: 8, name: 'Review QA', versionId: 52 }] });
    vi.mocked(discussionApi.agentReply).mockResolvedValue({ ...messages[0], id: 20, senderId: 8,
      senderType: 'AGENT', kind: 'AGENT_REPLY', replyToId: 1, content: 'online again' });
    renderPage();
    const shortcut = await screen.findByRole('button', { name: '@Review QA' });
    await waitFor(() => expect(shortcut).toBeEnabled());
    fireEvent.click(shortcut);
    const input = screen.getByPlaceholderText('输入消息，@成员或 @Chief');
    fireEvent.change(input, { target: { value: '@Review QA please check' } });
    listExecutors.mockResolvedValue([]);
    fireEvent.focus(window);
    expect(await screen.findByText(/Review QA 暂时无法回复/)).toBeVisible();
    expect(screen.getByRole('button', { name: /发\s*送/ })).toBeDisabled();
    fireEvent.keyDown(input, { key: 'Enter' });
    expect(discussionApi.post).not.toHaveBeenCalled();
    expect(discussionApi.agentReply).not.toHaveBeenCalled();
    listExecutors.mockResolvedValue([{ agentId: 8, status: 'ONLINE' }]);
    fireEvent.focus(window);
    await waitFor(() => expect(shortcut).toBeEnabled());
    expect(input).toHaveValue('@Review QA please check');
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    expect(await screen.findByText('online again')).toBeVisible();
    expect(discussionApi.agentReply).toHaveBeenCalledWith('key-a', 1, 8);
  });

  it('distinguishes a presence lookup failure from offline and keeps human chat available', async () => {
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, agents: [{ id: 8, name: 'Review QA', versionId: 52 }] });
    listExecutors.mockRejectedValue(new Error('lookup failed'));
    renderPage();
    const shortcut = await screen.findByRole('button', { name: '@Review QA' });
    expect(shortcut).toBeDisabled();
    expect(shortcut).toHaveAttribute('title', '状态未知');
    expect(await screen.findByRole('button', { name: '@Chief' })).toBeEnabled();
    const input = screen.getByPlaceholderText('输入消息，@成员或 @Chief');
    fireEvent.change(input, { target: { value: 'hello everyone' } });
    fireEvent.keyDown(input, { key: 'Enter' });
    await waitFor(() => expect(discussionApi.post).toHaveBeenCalledWith('key-a',
      expect.objectContaining({ content: 'hello everyone' })));
    expect(discussionApi.agentReply).not.toHaveBeenCalled();
  });

  it('previews and edits the latest Markdown draft without publishing it', async () => {
    vi.mocked(discussionApi.files).mockResolvedValue([{ id: 41, name: 'spec.md', size: 10,
      documentId: null, markdown: true, synced: false }]);
    vi.mocked(discussionApi.previewFile).mockResolvedValue('# 首页改版');
    vi.mocked(discussionApi.editFile).mockResolvedValue(42);
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '预览' }));
    const modal = within(await screen.findByRole('dialog'));
    await waitFor(() => expect(modal.getByRole('heading', { name: '首页改版' })).toBeVisible());
    fireEvent.click(modal.getByRole('button', { name: /编\s*辑/ }));
    fireEvent.change(modal.getByRole('textbox'), { target: { value: '# 新版' } });
    fireEvent.click(modal.getByRole('button', { name: '保存新版本' }));
    await waitFor(() => expect(discussionApi.editFile).toHaveBeenCalledWith('key-a', 41, '# 新版'));
    expect(discussionApi.syncFile).not.toHaveBeenCalled();
  });

  it('references a version and confirms replacement before syncing the same name', async () => {
    const file = { id: 41, name: 'spec.md', size: 10, documentId: 57, markdown: true, synced: false };
    vi.mocked(discussionApi.files).mockResolvedValue([file]);
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: /引\s*用/ }));
    expect(screen.getByPlaceholderText('输入消息，@成员或 @Chief')).toHaveValue('#file:41 spec.md ');
    fireEvent.click(screen.getByRole('button', { name: '同步到需求与设计' }));
    expect(discussionApi.syncFile).not.toHaveBeenCalled();
    fireEvent.click(await screen.findByRole('button', { name: /覆\s*盖/ }));
    await waitFor(() => expect(discussionApi.syncFile).toHaveBeenCalledWith('key-a', file));
  });

  it('prepares a Chief sync for the selected file and waits for the human to send it', async () => {
    vi.mocked(discussionApi.files).mockResolvedValue([{ id: 41, name: 'spec.md', size: 10,
      documentId: null, markdown: true, synced: false }]);
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '请 Chief 同步' }));
    expect(screen.getByPlaceholderText('输入消息，@成员或 @Chief')).toHaveValue('@Chief /sync #file:41');
    expect(discussionApi.chief).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(discussionApi.chief).toHaveBeenCalledWith('key-a', 'REPLY', 1));
  });

  it('opens on people, then lists and mentions currently available workers in the same panel', async () => {
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, agents: [{ id: 8, name: 'Review QA', versionId: 52 }] });
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief');
    expect(screen.getByRole('tab', { name: '真人' })).toHaveAttribute('aria-selected', 'true');
    expect(screen.queryByRole('button', { name: '提及 Review QA' })).toBeNull();
    fireEvent.change(input, { target: { value: 'hello' } });
    fireEvent.click(screen.getByRole('tab', { name: '数字人' }));
    expect(await screen.findByRole('button', { name: '提及 Chief' })).toBeEnabled();
    const worker = screen.getByRole('button', { name: '提及 Review QA' });
    await waitFor(() => expect(worker).toBeEnabled());
    fireEvent.click(worker);
    fireEvent.click(worker);
    expect(input).toHaveValue('hello @Review QA ');
    expect(input).toHaveFocus();
    expect(discussionApi.agentReply).not.toHaveBeenCalled();
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, agents: [] });
    fireEvent.focus(window);
    await waitFor(() => expect(screen.queryByRole('button', { name: '提及 Review QA' })).toBeNull());
    expect(screen.getByRole('tab', { name: '数字人' })).toHaveAttribute('aria-selected', 'true');
  });

  it('lets a selected worker answer without Chief and retains the next draft while it replies', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValue({ ...overview, chief: { ...overview.chief, ready: false } });
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, agents: [{ id: 8, name: 'Review QA', versionId: 52 }] });
    let finish!: () => void;
    vi.mocked(discussionApi.agentReply).mockReturnValueOnce(new Promise((resolve) => {
      finish = () => resolve({ ...messages[0], id: 20, senderId: 8, senderType: 'AGENT', kind: 'AGENT_REPLY',
        replyToId: 1, content: 'review answer' });
    }));
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief') as HTMLTextAreaElement;
    await waitFor(() => expect(screen.getByRole('button', { name: '@Review QA' })).toBeEnabled());
    fireEvent.change(input, { target: { value: '@Re' } });
    input.setSelectionRange(3, 3);
    fireEvent.keyUp(input, { key: 'e', keyCode: 69, which: 69 });
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Review QA · 数字人' }));
    fireEvent.change(input, { target: { value: '@Review QA status?' } });
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    expect(await screen.findByText('Review QA 正在回复…')).toBeVisible();
    expect(discussionApi.agentReply).toHaveBeenCalledWith('key-a', 1, 8);
    expect(vi.mocked(discussionApi.post).mock.calls[0][1].mentions).toEqual([
      { type: 'AGENT', id: 8, name: 'Review QA', versionId: 52 },
    ]);
    expect(discussionApi.chief).not.toHaveBeenCalled();
    expect(input).toHaveFocus();
    fireEvent.change(input, { target: { value: 'next draft' } });
    await act(async () => finish());
    const bubble = (await screen.findByText('review answer')).closest('.discussion-bubble')!;
    expect(bubble).toHaveClass('discussion-bubble-ai');
    expect(bubble).toHaveTextContent('Review QA');
    expect(input).toHaveValue('next draft');
  });

  it('sends a selected Chief mention with structured identity and invokes Chief after the message succeeds', async () => {
    let finish!: () => void;
    vi.mocked(discussionApi.chief).mockReturnValueOnce(new Promise((resolve) => { finish = () => resolve({}); }));
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief') as HTMLTextAreaElement;
    fireEvent.change(input, { target: { value: '@Ch' } });
    input.setSelectionRange(3, 3);
    fireEvent.keyUp(input, { key: 'h', keyCode: 72, which: 72 });
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Chief' }));
    fireEvent.change(input, { target: { value: '@Chief 你能派发数字人吗？' } });
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(discussionApi.post).toHaveBeenCalledWith('key-a', expect.objectContaining({
      mentions: [{ type: 'CHIEF', id: 3 }], chiefAction: 'REPLY',
    })));
    await waitFor(() => expect(discussionApi.chief).toHaveBeenCalledWith('key-a', 'REPLY', 1));
    expect(await screen.findByText('Chief 正在处理讨论…')).toBeVisible();
    expect(input).toBeEnabled();
    finish();
    await waitFor(() => expect(screen.queryByText('Chief 正在处理讨论…')).not.toBeInTheDocument());
  });

  it('keeps waiting after a pending Chief response and shows the reply when it arrives', async () => {
    vi.mocked(discussionApi.chief).mockResolvedValueOnce({ pending: true, requestId: 'discussion-chief:100:req1' });
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '总结讨论' }));
    await waitFor(() => expect(discussionApi.chief).toHaveBeenCalledWith('key-a', 'SUMMARY'));
    expect(await screen.findByText('Chief 正在处理讨论…')).toBeVisible();
    expect(screen.queryByText('Chief 任务失败，请检查就绪状态')).not.toBeInTheDocument();

    vi.mocked(discussionApi.messages).mockResolvedValue([
      ...messages,
      { ...messages[0], id: 29, senderType: 'CHIEF', kind: 'CHIEF_SUMMARY', content: '别人的总结',
        requestId: 'discussion-chief:100:other' },
    ]);
    fireEvent(window, new Event('focus'));
    expect(await screen.findByText('别人的总结')).toBeInTheDocument();
    expect(screen.getByText('Chief 正在处理讨论…')).toBeVisible();

    vi.mocked(discussionApi.messages).mockResolvedValue([
      ...messages,
      { ...messages[0], id: 30, senderType: 'CHIEF', kind: 'CHIEF_SUMMARY', content: '迟到的总结',
        requestId: 'discussion-chief:100:req1' },
    ]);
    fireEvent(window, new Event('focus'));
    expect(await screen.findByText('迟到的总结')).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByText('Chief 正在处理讨论…')).not.toBeInTheDocument());
  });

  it('clears a pending Chief reply while viewing a linked message context', async () => {
    vi.mocked(discussionApi.context).mockResolvedValue({
      messages: [{ ...messages[1], id: 50, content: '目标消息' }],
      beforeCursor: null, afterCursor: 50,
    });
    vi.mocked(discussionApi.chief).mockResolvedValueOnce({ pending: true, requestId: 'discussion-chief:100:context' });
    renderPage('/discussions/key-a?message=50');
    expect(await screen.findByText('目标消息')).toBeInTheDocument();
    fireEvent.click(await screen.findByRole('button', { name: '总结讨论' }));
    await waitFor(() => expect(discussionApi.chief).toHaveBeenCalledWith('key-a', 'SUMMARY'));
    expect(await screen.findByText('Chief 正在处理讨论…')).toBeVisible();

    vi.mocked(discussionApi.messages).mockResolvedValue([
      ...messages,
      { ...messages[0], id: 51, senderType: 'CHIEF', kind: 'CHIEF_SUMMARY', content: '迟到总结',
        requestId: 'discussion-chief:100:context' },
    ]);
    fireEvent(window, new Event('focus'));
    await waitFor(() => expect(screen.queryByText('Chief 正在处理讨论…')).not.toBeInTheDocument());
  });

  it('keeps a worker pending after a null reply and clears the progress when the reply arrives', async () => {
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, agents: [{ id: 8, name: 'Review QA', versionId: 52 }] });
    vi.mocked(discussionApi.post).mockResolvedValue({ ...messages[1], id: 10, content: '@Review QA status?' });
    vi.mocked(discussionApi.agentReply).mockResolvedValueOnce(null);
    renderPage();
    const shortcut = await screen.findByRole('button', { name: '@Review QA' });
    await waitFor(() => expect(shortcut).toBeEnabled());
    fireEvent.click(shortcut);
    const input = screen.getByPlaceholderText('输入消息，@成员或 @Chief');
    fireEvent.change(input, { target: { value: '@Review QA status?' } });
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(discussionApi.agentReply).toHaveBeenCalledWith('key-a', 10, 8));
    expect(await screen.findByText('Review QA 正在回复…')).toBeVisible();
    vi.mocked(discussionApi.messages).mockResolvedValue([
      ...messages,
      { ...messages[0], id: 31, senderId: 8, senderType: 'AGENT', kind: 'AGENT_REPLY', replyToId: 10, content: '迟到的回答' },
    ]);
    fireEvent(window, new Event('focus'));
    expect(await screen.findByText('迟到的回答')).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByText('Review QA 正在回复…')).not.toBeInTheDocument());
  });

  it('links a Chief reply to the person and question it answered', async () => {
    vi.mocked(approvalApi.workspaceMembers).mockResolvedValue([{ userId: 8, nickname: 'Alice' }]);
    vi.mocked(discussionApi.messages).mockResolvedValue([
      { ...messages[0], id: 12, senderType: 'CHIEF', kind: 'CHIEF_REPLY', replyToId: 10, content: '直接回答' },
      { ...messages[0], id: 10, senderId: 8, content: '@Chief 提问' },
    ]);
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '回复 Alice' }));
    await waitFor(() => expect(discussionApi.context).toHaveBeenCalledWith('key-a', 10));
  });

  it('keeps a plain unselected @Chief string as human text', async () => {
    renderPage();
    const input = await screen.findByPlaceholderText('输入消息，@成员或 @Chief');
    fireEvent.change(input, { target: { value: '@Chief 是引用的示例' } });
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(discussionApi.post).toHaveBeenCalled());
    expect(vi.mocked(discussionApi.post).mock.calls[0][1].mentions).toBeUndefined();
    expect(discussionApi.chief).not.toHaveBeenCalled();
  });

  it('retains discussion history when Chief fails and blocks Chief writes in read-only mode', async () => {
    vi.mocked(discussionApi.chief).mockRejectedValue(new Error('unavailable'));
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '总结讨论' }));
    expect(await screen.findByText('Chief 任务失败，请检查就绪状态')).toBeInTheDocument();
    expect(screen.getByText('我的消息')).toBeInTheDocument();
    expect(screen.getByText('工单甲')).toBeInTheDocument();
    vi.mocked(discussionApi.get).mockResolvedValue({ ...openView, canWrite: false,
      discussion: { ...openView.discussion, lifecycle: 'READ_ONLY' } });
    fireEvent(window, new Event('focus'));
    await waitFor(() => expect(screen.getByRole('button', { name: '总结讨论' })).toBeDisabled());
  });

  it('paginates search results with the returned cursor and locates surrounding context', async () => {
    vi.mocked(discussionApi.search).mockResolvedValueOnce({
      messages: [{ ...messages[0], id: 55, content: '搜索第一条' }], keyword: '搜索', nextCursor: 55,
    }).mockResolvedValueOnce({
      messages: [{ ...messages[0], id: 40, content: '搜索第二条' }], keyword: '搜索', nextCursor: null,
    });
    vi.mocked(discussionApi.context).mockResolvedValue({ messages: [
      { ...messages[0], id: 39, content: '命中前文' }, { ...messages[0], id: 40, content: '搜索第二条' },
      { ...messages[0], id: 41, content: '命中后文' },
    ], beforeCursor: 39, afterCursor: 41 });
    renderPage();
    const search = await screen.findByPlaceholderText('搜索消息');
    fireEvent.change(search, { target: { value: '搜索' } });
    fireEvent.keyDown(search, { key: 'Enter', code: 'Enter' });
    fireEvent.click(await screen.findByRole('button', { name: '加载更多搜索结果' }));
    expect(await screen.findByText('搜索第二条')).toBeInTheDocument();
    expect(discussionApi.search).toHaveBeenLastCalledWith('key-a', '搜索', expect.objectContaining({ cursor: 55 }));
    fireEvent.click(screen.getAllByRole('button', { name: '查看上下文' })[1]);
    expect(await screen.findByText('命中前文')).toBeInTheDocument();
    expect(screen.getByText('命中后文')).toBeInTheDocument();
    expect(discussionApi.context).toHaveBeenCalledWith('key-a', 40);
  });

  it('includes the workspace in discussion and message share links', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '复制链接' }));
    await waitFor(() => expect(writeText).toHaveBeenCalledWith(`${window.location.origin}/discussions/key-a?workspaceId=1`));
    expect(await screen.findByText('链接已复制到剪贴板')).toBeVisible();
    fireEvent.click(screen.getAllByRole('button', { name: '复制消息链接' })[0]);
    await waitFor(() => expect(writeText).toHaveBeenCalledWith(expect.stringContaining('workspaceId=1&message=1')));
  });

  it('waits for the linked workspace before requesting a shared discussion and its message context', async () => {
    const page = renderPage('/discussions/key-a?workspaceId=42&message=99');
    expect(screen.getByText(/请在链接指定的空间中查看讨论/)).toBeVisible();
    expect(discussionApi.join).not.toHaveBeenCalled();
    expect(discussionApi.get).not.toHaveBeenCalled();
    expect(discussionApi.context).not.toHaveBeenCalled();
    authState.currentWorkspace = { id: 42 };
    page.rerender(<MemoryRouter initialEntries={['/discussions/key-a?workspaceId=42&message=99']}>
      <SearchProbe />
      <Routes><Route path="/discussions/:key" element={<DiscussionPage />} /></Routes>
    </MemoryRouter>);
    await waitFor(() => expect(discussionApi.get).toHaveBeenCalledWith('key-a'));
    await waitFor(() => expect(discussionApi.context).toHaveBeenCalledWith('key-a', 99));
    expect(await screen.findByText('工单甲')).toBeInTheDocument();
  });

  it('translates known system events while retaining human, Chief and unknown system messages', async () => {
    vi.mocked(discussionApi.messages).mockResolvedValue([
      { ...messages[0], id: 5, senderType: 'SYSTEM', content: 'discussion.created' },
      { ...messages[0], id: 4, senderType: 'HUMAN', content: 'discussion.created' },
      { ...messages[0], id: 3, senderType: 'CHIEF', content: 'approval.round.opened' },
      { ...messages[0], id: 2, senderType: 'SYSTEM', content: 'discussion.unknown-event' },
    ]);
    renderPage();
    expect(await screen.findByText('讨论已创建')).toBeInTheDocument();
    expect(screen.getByText('discussion.created')).toBeInTheDocument();
    expect(screen.getByText('approval.round.opened')).toBeInTheDocument();
    expect(screen.getByText('discussion.unknown-event')).toBeInTheDocument();
  });

  it('shows stale ACTIVE approval as history requiring review, retaining votes and expiry', async () => {
    const grant = { id: 9, status: 'ACTIVE', policyVersion: 2, specDigest: 'approved-content', expiresAt: Date.now() + 3600000 };
    vi.mocked(approvalApi.overview).mockResolvedValue({ ...overview, canSubmit: true,
      policy: { version: 2, reason: null, modules: [], groups: [], chief: overview.chief },
      spec: { id: 5, specNo: 1, contentDigest: 'approved-content' }, grant,
      round: { id: 20, roundNo: 1, status: 'APPROVED', policyVersion: 2, specId: 5, grant,
        groups: [{ groupKey: 'FALLBACK', ruleType: 'ANY', threshold: 1, requiredUserId: null, memberIds: [7], votes: ['7:APPROVE'] }] },
    });
    renderPage();
    const stale = await screen.findByText('旧批准已失效，执行前需重新审批');
    expect(stale.closest('.ant-alert')).toHaveClass('ant-alert-warning');
    expect(screen.getByText('审批轮次 #1 · 已通过')).toBeInTheDocument();
    expect(screen.getByText('成员 #7 · 同意')).toBeInTheDocument();
    expect(screen.getByText(/有效期至/)).toBeInTheDocument();
    expect(screen.queryByText('批准有效：已生效')).not.toBeInTheDocument();
  });

  it('shows no approval for an initial pending round, without incorrectly labeling it stale', async () => {
    vi.mocked(approvalApi.overview).mockResolvedValue({ ...overview, canSubmit: false,
      policy: { version: 2, reason: null, modules: [], groups: [], chief: overview.chief },
      round: { id: 20, roundNo: 1, status: 'PENDING', policyVersion: 2, specId: 5, groups: [], grant: null },
    });
    renderPage();
    expect(await screen.findByText('审批轮次 #1 · 待审核')).toBeInTheDocument();
    expect(screen.getByText('暂无有效批准')).toBeInTheDocument();
    expect(screen.queryByText('旧批准已失效，执行前需重新审批')).not.toBeInTheDocument();
  });

  it('opens the round-bound execution basis rather than the current workitem or latest candidate', async () => {
    const bound = { id: 5, specNo: 1, contentDigest: 'round-one-digest', payloadJson: JSON.stringify({
      workitemId: 100, policyVersion: 2, title: '本轮冻结标题', contentMd: 'Frozen body approved for this round',
      clarificationMd: 'Only this approved scope', commentsJson: '[]', requirementDocumentsJson: '[]', attachmentsJson: '[]',
      executionConfig: JSON.stringify({ assigneeType: 'AGENT', assigneeRef: 77, sdlcId: 90, stepBudgets: [] }),
    }) };
    vi.mocked(approvalApi.overview).mockResolvedValue({ ...overview,
      policy: { version: 2, reason: null, modules: [], groups: [], chief: overview.chief },
      round: { id: 20, roundNo: 1, status: 'PENDING', policyVersion: 2, specId: 5, groups: [], grant: null, executionSpec: bound },
      spec: { id: 99, specNo: 2, contentDigest: 'new-candidate-digest', payloadJson: JSON.stringify({ title: 'Latest candidate title', contentMd: 'Unapproved content' }) },
    });
    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: '查看本轮执行依据' }));
    const dialog = within(await screen.findByRole('dialog'));
    expect(dialog.getByText('本轮冻结标题')).toBeInTheDocument();
    expect(dialog.getByText('Frozen body approved for this round')).toBeInTheDocument();
    expect(dialog.queryByText('Latest candidate title')).not.toBeInTheDocument();
    expect(dialog.queryByText('Unapproved content')).not.toBeInTheDocument();
    expect(dialog.queryByText('工单甲')).not.toBeInTheDocument();
    expect(dialog.queryByRole('textbox')).not.toBeInTheDocument();
  });

  it('explains that rejected materials must change before another application and refreshes after edits', async () => {
    const rejected = { ...overview, needsChanges: true, canSubmit: false,
      policy: { version: 2, reason: null, modules: [], groups: [], chief: overview.chief },
      round: { id: 20, roundNo: 1, status: 'REJECTED', policyVersion: 2, specId: 5, groups: [], grant: null },
    };
    vi.mocked(approvalApi.overview).mockResolvedValue(rejected);
    renderPage();
    expect(await screen.findByText('本轮已被否决或要求修改，请先修改执行材料，再重新申请审批。')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '重新提交审批' })).not.toBeInTheDocument();
    expect(approvalApi.openRound).not.toHaveBeenCalled();
    vi.mocked(approvalApi.overview).mockResolvedValue({ ...rejected, needsChanges: false, canSubmit: true });
    fireEvent(window, new Event('focus'));
    expect(await screen.findByRole('button', { name: '重新提交审批' })).toBeEnabled();
    expect(screen.queryByText('本轮已被否决或要求修改，请先修改执行材料，再重新申请审批。')).not.toBeInTheDocument();
    expect(approvalApi.openRound).not.toHaveBeenCalled();
  });

  it.each([
    { locale: 'zh-CN', expected: ['审核甲 · 同意', 'Bob · 拒绝', 'Carol · 要求修改'] },
    { locale: 'en-US', expected: ['审核甲 · Approve', 'Bob · Reject', 'Carol · Request changes'] },
  ])('renders known votes as member names and localized decisions in $locale, preserving unknown values', async ({ locale, expected }) => {
    const known = ['7:APPROVE', '8:REJECT', '9:CHANGES_REQUESTED'];
    const unknown = ['external vote entry', '7:FUTURE', '0:APPROVE', '-1:REJECT', '01:APPROVE', '9007199254740992:APPROVE'];
    vi.mocked(approvalApi.workspaceMembers).mockResolvedValue([
      { userId: 7, nickname: '审核甲', username: 'reviewer7' },
      { userId: 8, nickname: 'Bob', username: 'reviewer8' },
      { userId: 9, nickname: 'Carol', username: 'reviewer9' },
    ]);
    vi.mocked(approvalApi.overview).mockResolvedValue({ ...overview,
      round: { id: 20, roundNo: 1, status: 'REJECTED', policyVersion: 2, specId: 5, grant: null,
        groups: [{ groupKey: 'FALLBACK', ruleType: 'ANY', threshold: 1, requiredUserId: null,
          memberIds: [7, 8, 9], votes: [...known, ...unknown] }] },
    });
    try {
      await act(async () => { await i18n.changeLanguage(locale); });
      renderPage();
      for (const text of expected) expect(await screen.findByText(text)).toBeInTheDocument();
      for (const raw of known) expect(screen.queryByText(raw)).not.toBeInTheDocument();
      for (const raw of unknown) expect(screen.getByText(raw)).toBeInTheDocument();
      expect(approvalApi.vote).not.toHaveBeenCalled();
    } finally { await act(async () => { await i18n.changeLanguage('zh-CN'); }); }
  });
});
