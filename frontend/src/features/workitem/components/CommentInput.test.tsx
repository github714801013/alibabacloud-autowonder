import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { act, fireEvent, render as rtlRender, screen, within, waitFor } from '@testing-library/react';
import { message } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { http, HttpResponse } from 'msw';
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import type { ReactElement } from 'react';
import { server } from '@/test/mocks/server';

const { mutateMock, uploadMock, mentionCandidatesMock, mentionQueries, mentionHookStateMock, addCommentPendingMock, accessCommandMock } = vi.hoisted(() => ({
  mutateMock: vi.fn(),
  uploadMock: vi.fn(),
  mentionCandidatesMock: vi.fn(),
  mentionQueries: [] as Array<string | null | undefined>,
  mentionHookStateMock: vi.fn(),
  addCommentPendingMock: vi.fn(() => false),
  accessCommandMock: vi.fn((_required: unknown, _action: string, command: () => unknown) => command()),
}));

vi.mock('../hooks', () => ({
  useAddComment: () => ({ mutate: mutateMock, isPending: addCommentPendingMock() }),
  useUploadRequirementDocuments: () => ({ mutateAsync: uploadMock, isPending: false }),
  useMentionCandidates: (_workitemId: unknown, query: string | null | undefined) => {
    mentionQueries.push(query);
    return mentionHookStateMock(query) ?? { data: mentionCandidatesMock(query) };
  },
}));

vi.mock('@/shared/auth/useAccessCommand', () => ({
  useAccessCommand: () => accessCommandMock,
}));

import { CommentInput } from './CommentInput';
import { commentAttachmentMarkdown } from './CommentAttachment';
import { PartialDocumentUploadError } from '@/shared/lib/documentUpload';
import { MarkdownView } from '@/shared/ui/MarkdownView';
import { ApiError } from '@/shared/types/common';
import type { Artifact, Comment, Participant } from '@/shared/types/workitem';

function render(ui: ReactElement) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } });
  const wrap = (node: ReactElement) => <QueryClientProvider client={queryClient}>{node}</QueryClientProvider>;
  const view = rtlRender(wrap(ui));
  return {
    ...view,
    rerender: (next: ReactElement) => view.rerender(wrap(next)),
  };
}

function buildCandidates(count: number): Participant[] {
  return Array.from({ length: count }, (_, index) => ({
    userId: index + 1,
    name: `成员${index + 1}`,
    role: 'DEV',
    roleName: '开发',
    isAgent: index % 2 === 0,
    online: true,
  }));
}

function openMentionMenu() {
  const textarea = screen.getByPlaceholderText('输入评论，键入 @ 选择成员...') as HTMLTextAreaElement;
  fireEvent.change(textarea, { target: { value: '@', selectionStart: 1 } });
  fireEvent.keyUp(textarea);
  return screen.getByRole('menu');
}

function composer() {
  return screen.getByPlaceholderText('输入评论，键入 @ 选择成员...') as HTMLTextAreaElement;
}

function insertAgentMention() {
  const textarea = composer();
  fireEvent.change(textarea, { target: { value: '@', selectionStart: 1 } });
  fireEvent.keyUp(textarea);
  fireEvent.click(screen.getAllByRole('menuitem')[0]);
}

function clickSend() {
  fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
}

function latestMutationOptions(): { onSuccess: (comment?: Pick<Comment, 'interactionWarnings'>) => void; onError: (error: unknown) => void } {
  const call = mutateMock.mock.calls.at(-1);
  if (!call) throw new Error('mutate was not called');
  return call[1] as { onSuccess: (comment?: Pick<Comment, 'interactionWarnings'>) => void; onError: (error: unknown) => void };
}

describe('CommentInput mention menu', () => {
  beforeEach(() => {
    mentionCandidatesMock.mockReset();
    mentionQueries.length = 0;
  });

  it('limits the popup height and enables scrolling with many candidates', () => {
    mentionCandidatesMock.mockReturnValue(buildCandidates(15));
    render(<CommentInput workitemId="1" />);
    const menu = openMentionMenu();
    const body = menu.querySelector('.aw-mm-body');
    expect(body).not.toBeNull();
    expect(screen.getAllByRole('menuitem')).toHaveLength(15);
  });

  it('still renders every candidate inside the scrollable menu', () => {
    mentionCandidatesMock.mockReturnValue(buildCandidates(15));
    render(<CommentInput workitemId="1" />);
    openMentionMenu();
    expect(screen.getAllByRole('menuitem')).toHaveLength(15);
  });

  it('skips candidates with null names instead of crashing the detail page', () => {
    const candidates: Participant[] = [
      ...buildCandidates(2),
      {
        userId: 40013,
        targetType: 'AGENT',
        name: null as unknown as string,
        displayId: '40013',
        role: 'AGENT',
        roleName: '开发小队成员',
        isAgent: true,
        online: false,
      },
    ];
    mentionCandidatesMock.mockReturnValue(candidates);
    render(<CommentInput workitemId="1" />);
    const menu = openMentionMenu();
    expect(menu).toBeInTheDocument();
    expect(screen.getAllByRole('menuitem')).toHaveLength(2);
  });

  it('groups the current delivery squad first and labels every squad name', () => {
    const candidates: Participant[] = [
      { userId: 42, name: '优化测试-全栈开发工程师', role: 'AGENT', roleName: '全栈', isAgent: true, online: true, squadName: '优化测试', currentSquad: true },
      { userId: 43, name: '优化测试-代码评审', role: 'AGENT', roleName: '评审', isAgent: true, online: true, squadName: '优化测试', currentSquad: true },
      { userId: 44, name: '另一名数字员工', role: 'AGENT', roleName: '开发', isAgent: true, online: true, squadName: '其他小队', currentSquad: false },
    ];
    mentionCandidatesMock.mockReturnValue(candidates);
    render(<CommentInput workitemId="1" />);
    const menu = openMentionMenu();

    expect(menu.querySelector('.aw-mm-group-label')?.textContent).toBe('当前交付小队优化测试');
    expect(within(menu).getByText('其他小队成员')).toBeInTheDocument();

    const items = screen.getAllByRole('menuitem');
    expect(items).toHaveLength(3);
    expect(items[0]).toHaveTextContent('优化测试-全栈开发工程师');
    expect(items[0]).toHaveTextContent('优化测试');
    expect(items[2]).toHaveTextContent('另一名数字员工');
    expect(items[2]).toHaveTextContent('其他小队');

    fireEvent.click(items[0]);
    expect(composer().value).toBe('@优化测试-全栈开发工程师 ');
  });

  it('falls back to a bare current-squad header when the squad name is missing', () => {
    mentionCandidatesMock.mockReturnValue([
      { userId: 42, name: '匿名小队员工', role: 'AGENT', roleName: '开发', isAgent: true, online: true, currentSquad: true, squadName: null },
    ]);
    render(<CommentInput workitemId="1" />);
    const menu = openMentionMenu();
    expect(menu.querySelector('.aw-mm-group-label')?.textContent).toBe('当前交付小队');
    expect(screen.getAllByRole('menuitem')).toHaveLength(1);
  });

  it('keeps the flat menu when candidates carry no squad information', () => {
    mentionCandidatesMock.mockReturnValue(buildCandidates(2));
    render(<CommentInput workitemId="1" />);
    const menu = openMentionMenu();
    expect(within(menu).queryByText(/当前交付小队/)).not.toBeInTheDocument();
    expect(within(menu).queryByText('其他小队成员')).not.toBeInTheDocument();
    expect(screen.getAllByRole('menuitem')).toHaveLength(2);
  });
});

describe('CommentInput mention candidate loading', () => {
  beforeEach(() => {
    mentionCandidatesMock.mockReset();
    mentionQueries.length = 0;
    mentionCandidatesMock.mockReturnValue(buildCandidates(3));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('debounces remote candidate requests and filters the held candidates locally meanwhile', () => {
    vi.useFakeTimers();
    render(<CommentInput workitemId="1" />);
    const textarea = composer();

    fireEvent.change(textarea, { target: { value: '@成员', selectionStart: 3 } });
    expect(screen.getAllByRole('menuitem')).toHaveLength(3);
    expect(mentionQueries.filter((query) => query !== null)).toEqual([]);

    fireEvent.change(textarea, { target: { value: '@成员1', selectionStart: 4 } });
    expect(mentionQueries.filter((query) => query !== null)).toEqual([]);
    expect(screen.getAllByRole('menuitem')).toHaveLength(1);

    act(() => { vi.advanceTimersByTime(199); });
    expect(mentionQueries.filter((query) => query !== null)).toEqual([]);

    act(() => { vi.advanceTimersByTime(1); });
    expect(mentionQueries.filter((query) => query !== null)).toEqual(['成员1']);
  });

  it('coalesces rapid keystrokes into the final query', () => {
    vi.useFakeTimers();
    render(<CommentInput workitemId="1" />);
    const textarea = composer();

    for (const [value, caret] of [['@', 1], ['@成', 2], ['@成员', 3]] as const) {
      fireEvent.change(textarea, { target: { value, selectionStart: caret } });
      act(() => { vi.advanceTimersByTime(120); });
    }
    expect(mentionQueries.filter((query) => query !== null)).toEqual([]);

    act(() => { vi.advanceTimersByTime(200); });
    expect(mentionQueries.filter((query) => query !== null)).toEqual(['成员']);
  });

  it('skips state updates when keyup and click derive the same mention query', () => {
    vi.useFakeTimers();
    render(<CommentInput workitemId="1" />);
    const textarea = composer();

    fireEvent.focus(textarea);
    fireEvent.change(textarea, { target: { value: '@成员', selectionStart: 3 } });
    act(() => { vi.advanceTimersByTime(200); });
    const renderedAfterQuery = mentionQueries.length;

    fireEvent.keyUp(textarea);
    fireEvent.keyUp(textarea);
    fireEvent.click(textarea);

    expect(mentionQueries.length).toBe(renderedAfterQuery);
    expect(screen.getAllByRole('menuitem')).toHaveLength(3);
  });

  it('keeps server-filtered username matches after debounce even when label does not contain the query', () => {
    vi.useFakeTimers();
    mentionCandidatesMock.mockImplementation((query: string | null | undefined) => {
      if (query === 'hzonqquan') {
        return [{
          userId: 10471,
          targetType: 'HUMAN',
          name: '奇阳',
          displayId: '10471',
          role: 'HUMAN',
          roleName: '真人',
          isAgent: false,
          online: false,
        }];
      }
      return buildCandidates(3);
    });
    render(<CommentInput workitemId="1" />);
    const textarea = composer();

    fireEvent.change(textarea, { target: { value: '@hzonqquan', selectionStart: 10 } });
    act(() => { vi.advanceTimersByTime(200); });

    expect(mentionQueries.filter((query) => query !== null)).toContain('hzonqquan');
    expect(within(screen.getByRole('menu')).getByText(/奇阳/)).toBeInTheDocument();
  });

  it('clamps the active mention index when server results shrink', () => {
    vi.useFakeTimers();
    mentionCandidatesMock.mockImplementation((query: string | null | undefined) => (
      query === '成员1' ? buildCandidates(1) : buildCandidates(3)
    ));
    render(<CommentInput workitemId="1" />);
    const textarea = composer();

    fireEvent.change(textarea, { target: { value: '@', selectionStart: 1 } });
    expect(screen.getAllByRole('menuitem')[0]).toHaveAttribute('aria-current', 'true');
    fireEvent.keyDown(textarea, { key: 'ArrowDown' });
    expect(screen.getAllByRole('menuitem')[1]).toHaveAttribute('aria-current', 'true');

    fireEvent.change(textarea, { target: { value: '@成员1', selectionStart: 4 } });
    act(() => { vi.advanceTimersByTime(200); });

    const items = screen.getAllByRole('menuitem');
    expect(items).toHaveLength(1);
    expect(items[0]).toHaveAttribute('aria-current', 'true');
  });

  it('falls back to loaded participants before the first remote candidate result arrives', () => {
    mentionCandidatesMock.mockReturnValue(undefined);
    render(<CommentInput workitemId="1" participants={buildCandidates(2)} />);
    fireEvent.change(composer(), { target: { value: '@成员', selectionStart: 3 } });
    expect(screen.getAllByRole('menuitem')).toHaveLength(2);
  });
});

describe('CommentInput delivery-closed feedback', () => {
  beforeEach(() => {
    mutateMock.mockClear();
  });

  afterEach(() => {
    act(() => {
      message.destroy();
    });
    vi.restoreAllMocks();
  });

  it('keeps saved-comment execution refusals visible without claiming the agent was triggered', () => {
    const success = vi.spyOn(message, 'success').mockImplementation(() => undefined as never);
    vi.spyOn(message, 'warning').mockImplementation(() => undefined as never);
    render(<CommentInput workitemId="1" participants={buildCandidates(2)} />);
    insertAgentMention();
    clickSend();
    act(() => latestMutationOptions().onSuccess({ interactionWarnings: [{
      code: '10409', reason: 'APPROVAL_MISSING', discussionKey: 'approval-key',
      message: '当前执行范围尚未批准，请先完成讨论审批。',
    }] }));
    const alert = screen.getByRole('alert');
    expect(within(alert).getByText('当前执行范围尚未批准，请先完成讨论审批。')).toBeInTheDocument();
    expect(within(alert).getByRole('button', { name: '前往讨论审批' })).toBeInTheDocument();
    expect(composer()).toHaveValue('');
    expect(success).not.toHaveBeenCalled();
  });

  it('explains a closed delivery inline and keeps the draft instead of a generic toast', () => {
    const errorSpy = vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    render(<CommentInput workitemId="1" participants={buildCandidates(2)} />);
    insertAgentMention();
    clickSend();

    expect(mutateMock).toHaveBeenCalledWith(
      { workitemId: '1', contentMd: '@成员1', targetAgentIds: [1], targetHumanIds: [] },
      expect.any(Object),
    );

    act(() => {
      latestMutationOptions().onError(
        new ApiError('13024', '评论未发送：该工单的交付已关闭', null),
      );
    });

    const alert = screen.getByRole('alert');
    expect(within(alert).getByText('评论未发送：交付已关闭')).toBeInTheDocument();
    expect(within(alert).getByText(/请先重新打开交付/)).toBeInTheDocument();
    expect(composer().value).toBe('@成员1 ');
    expect(errorSpy).not.toHaveBeenCalled();
  });

  it('shows the backend reason for other conflicts without the closed-delivery notice', () => {
    const errorSpy = vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    render(<CommentInput workitemId="1" participants={buildCandidates(2)} />);
    insertAgentMention();
    clickSend();

    act(() => {
      latestMutationOptions().onError(
        new ApiError('10409', '该 Worker 正在处理评论交互，请稍后再试', null),
      );
    });

    expect(errorSpy).toHaveBeenCalledWith('该 Worker 正在处理评论交互，请稍后再试');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(composer().value).toBe('@成员1 ');
  });

  it('falls back to the retry hint for unknown failures', () => {
    const errorSpy = vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    render(<CommentInput workitemId="1" participants={buildCandidates(2)} />);
    insertAgentMention();
    clickSend();

    act(() => {
      latestMutationOptions().onError(new Error('network down'));
    });

    expect(errorSpy).toHaveBeenCalledWith('评论发送失败，请重试');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('resubmits after removing the mention and clears the notice on success', () => {
    const errorSpy = vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    const successSpy = vi.spyOn(message, 'success').mockImplementation(() => undefined as never);
    render(<CommentInput workitemId="1" participants={buildCandidates(2)} />);
    insertAgentMention();
    clickSend();
    act(() => {
      latestMutationOptions().onError(new ApiError('13024', '评论未发送：该工单的交付已关闭', null));
    });
    expect(screen.getByRole('alert')).toBeInTheDocument();

    fireEvent.change(composer(), { target: { value: '移除提及后的普通评论', selectionStart: 10 } });
    clickSend();
    expect(mutateMock.mock.calls.at(-1)?.[0]).toMatchObject({
      contentMd: '移除提及后的普通评论',
      targetAgentIds: [],
      targetHumanIds: [],
    });

    act(() => {
      latestMutationOptions().onSuccess();
    });

    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(composer().value).toBe('');
    expect(successSpy).toHaveBeenCalledWith('评论已发送');
    expect(errorSpy).not.toHaveBeenCalled();
  });

  it('clears a previous closed-delivery notice when a later failure is unrelated', () => {
    const errorSpy = vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    render(<CommentInput workitemId="1" participants={buildCandidates(2)} />);
    insertAgentMention();
    clickSend();
    act(() => {
      latestMutationOptions().onError(new ApiError('13024', '评论未发送：该工单的交付已关闭', null));
    });
    expect(screen.getByRole('alert')).toBeInTheDocument();

    clickSend();
    act(() => {
      latestMutationOptions().onError(
        new ApiError('10409', '该 Worker 正在处理评论交互，请稍后再试', null),
      );
    });

    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(errorSpy).toHaveBeenCalledWith('该 Worker 正在处理评论交互，请稍后再试');
    expect(composer().value).toBe('@成员1 ');
  });
});


describe('CommentInput attachments', () => {
  const pendingUploads = new Set<() => void>();
  const file = (name = 'spec.md', type = 'text/markdown') => new File(['test'], name, { type });
  const artifact = (name = 'spec.md', id = 10): Artifact => ({
    id, name: `requirements/${name}`, workitemId: 1, dispatchId: null,
    type: 'REQUIREMENT_DOC', size: 4, gmtCreate: '2026-10-14T00:00:00Z',
  });
  const select = (...files: File[]) => fireEvent.change(screen.getByTestId('comment-file-input'), { target: { files } });
  beforeEach(() => {
    mutateMock.mockReset(); uploadMock.mockReset();
    uploadMock.mockImplementation(async ({ files }: { files: File[] }) => files.map((f, index) => artifact(f.name, index + 10)));
    vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    vi.spyOn(message, 'success').mockImplementation(() => undefined as never);
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:preview'), revokeObjectURL: vi.fn() }));
  });
  afterEach(async () => {
    await act(async () => pendingUploads.forEach((release) => release()));
    pendingUploads.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('stages multiple files without uploading, allows removing them, and sends attachments without text', async () => {
    render(<CommentInput workitemId="1" />);
    select(file(), file('notes.txt', 'text/plain'));
    expect(uploadMock).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: '移除附件 notes.txt' }));
    clickSend();
    await waitFor(() => expect(mutateMock).toHaveBeenCalledTimes(1));
    expect(uploadMock.mock.calls[0][0].files.map((f: File) => f.name)).toEqual(['spec.md']);
    expect(mutateMock.mock.calls[0][0]).toMatchObject({ contentMd: '` requirements/spec.md `', targetAgentIds: [] });
    act(() => latestMutationOptions().onSuccess());
    expect(screen.queryByRole('button', { name: '移除附件 spec.md' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /发\s*送/ })).toBeDisabled();
  });

  it('waits for upload before sending, blocks duplicate sends, and keeps mention targets', async () => {
    let finish!: (value: Artifact[]) => void;
    uploadMock.mockReturnValue(new Promise<Artifact[]>(resolve => { finish = resolve; }));
    render(<CommentInput workitemId="1" participants={buildCandidates(2)} />);
    insertAgentMention(); select(file()); clickSend();
    fireEvent.keyDown(composer(), { key: 'Enter' });
    expect(uploadMock).toHaveBeenCalledTimes(1);
    expect(mutateMock).not.toHaveBeenCalled();
    expect(composer()).toBeDisabled();
    await act(async () => finish([artifact()]));
    expect(mutateMock.mock.calls[0][0]).toEqual({ workitemId: '1', contentMd: '@成员1\n\n` requirements/spec.md `', targetAgentIds: [1], targetHumanIds: [] });
  });

  it('retains a failed upload draft and retries it without sending a broken reference', async () => {
    let reject: ((reason: Error) => void) | undefined;
    uploadMock.mockImplementationOnce(() => new Promise<Artifact[]>((_resolve, rejectUpload) => { reject = rejectUpload; }));
    const release = () => reject?.(new Error('offline'));
    pendingUploads.add(release);
    const { container } = render(<CommentInput workitemId="1" />);
    const page = within(container);
    const textarea = page.getByPlaceholderText('输入评论，键入 @ 选择成员...');
    const send = page.getByRole('button', { name: /发\s*送/ });
    try {
      fireEvent.change(textarea, { target: { value: 'please review' } });
      fireEvent.change(page.getByTestId('comment-file-input'), { target: { files: [file()] } });
      fireEvent.click(send);
      await waitFor(() => expect(uploadMock).toHaveBeenCalledTimes(1));
      expect(textarea).toBeDisabled();
      expect(send).toHaveClass('ant-btn-loading');
      expect(mutateMock).not.toHaveBeenCalled();
      await act(async () => release());
      await waitFor(() => {
        expect(textarea).toBeEnabled();
        expect(send).toBeEnabled();
        expect(send).not.toHaveClass('ant-btn-loading');
      });
      expect(mutateMock).not.toHaveBeenCalled();
      expect(textarea).toHaveValue('please review');
      expect(page.getByRole('button', { name: '移除附件 spec.md' })).toBeInTheDocument();
      fireEvent.click(send);
      await waitFor(() => expect(mutateMock).toHaveBeenCalledTimes(1));
      expect(uploadMock).toHaveBeenCalledTimes(2);
      expect(mutateMock.mock.calls[0][0].contentMd).toBe('please review\n\n` requirements/spec.md `');
    } finally {
      await act(async () => release());
      pendingUploads.delete(release);
    }
  });

  it('reuses uploaded files after comment rejection, even after the document cache refreshes', async () => {
    const { rerender } = render(<CommentInput workitemId="1" />);
    select(file()); clickSend(); await waitFor(() => expect(mutateMock).toHaveBeenCalledTimes(1));
    act(() => latestMutationOptions().onError(new ApiError('13024', 'closed', null)));
    rerender(<CommentInput workitemId="1" documents={[artifact()]} />);
    expect(screen.getByRole('alert')).toBeInTheDocument();
    clickSend(); await waitFor(() => expect(mutateMock).toHaveBeenCalledTimes(2));
    expect(uploadMock).toHaveBeenCalledTimes(1);
    expect(mutateMock.mock.calls[1][0].contentMd).toBe('` requirements/spec.md `');
  });

  it('accepts file drops and clipboard images but leaves ordinary text paste alone', () => {
    const { unmount } = render(<CommentInput workitemId="1" />);
    const zone = screen.getByTestId('comment-attachment-dropzone');
    const transfer = { types: ['Files'], files: [file()] };
    fireEvent.dragEnter(zone, { dataTransfer: transfer });
    expect(zone).toHaveAttribute('data-drag-active', 'true');
    fireEvent.drop(zone, { dataTransfer: transfer });
    expect(zone).toHaveAttribute('data-drag-active', 'false');
    expect(screen.getByText('spec.md')).toBeInTheDocument();
    fireEvent.paste(composer(), { clipboardData: { files: [file('image.png', 'image/png')] } });
    expect(screen.getByRole('img', { name: /^粘贴-/ })).toHaveAttribute('src', 'blob:preview');
    const textPaste = new Event('paste', { bubbles: true, cancelable: true });
    Object.defineProperty(textPaste, 'clipboardData', { value: { types: ['text/plain'], files: [] } });
    fireEvent(composer(), textPaste);
    expect(textPaste.defaultPrevented).toBe(false);
    unmount(); expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:preview');
  });

  it('rejects oversized and duplicate selections but allows adding when ten or more documents exist', () => {
    const errorSpy = vi.mocked(message.error);
    const { rerender } = render(<CommentInput workitemId="1" documents={[artifact('taken.md', 99)]} />);
    select(file('taken.md'));
    expect(errorSpy).toHaveBeenLastCalledWith('附件已存在：taken.md');
    expect(errorSpy).toHaveBeenCalledTimes(1);
    select(file());
    const large = file('large.txt'); Object.defineProperty(large, 'size', { value: 100 * 1024 * 1024 + 1 }); select(large);
    expect(errorSpy).toHaveBeenLastCalledWith('单个附件不能超过平台限制 100 MB');
    expect(errorSpy).toHaveBeenCalledTimes(2);
    rerender(<CommentInput workitemId="1" documents={Array.from({ length: 12 }, (_, index) => artifact(`${index}.md`, index))} />);
    select(file('extra.md'));
    expect(errorSpy).toHaveBeenCalledTimes(2);
    expect(screen.getByRole('button', { name: '移除附件 extra.md' })).toBeInTheDocument();
    expect(uploadMock).not.toHaveBeenCalled();
  });

  it('accepts attachments whose pool already exceeded the old total size limit', () => {
    const errorSpy = vi.mocked(message.error);
    render(<CommentInput workitemId="1" documents={[{ ...artifact(), size: 20 * 1024 * 1024 }]} />);
    select(file('new.md'));
    expect(errorSpy).not.toHaveBeenCalled();
    expect(screen.getByRole('button', { name: '移除附件 new.md' })).toBeInTheDocument();
  });

  it.each(['sheet.xlsx', 'legacy.xls', 'data.csv', 'custom.backup', 'README'])('stages and sends %s as a comment attachment', async (name) => {
    render(<CommentInput workitemId="1" />);
    select(file(name));
    expect(screen.getByRole('button', { name: `移除附件 ${name}` })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(uploadMock).toHaveBeenCalled());
    expect(uploadMock.mock.calls[0][0].files[0].name).toBe(name);
  });

  it('rejects directories and still accepts a selection when the pool already totals over 20 MB', () => {
    render(<CommentInput workitemId="1" documents={[{ ...artifact(), size: 20 * 1024 * 1024 }]} />);
    select(file('new.md'));
    fireEvent.drop(screen.getByTestId('comment-attachment-dropzone'), { dataTransfer: {
      types: ['Files'], items: [{ kind: 'file', webkitGetAsEntry: () => ({ isDirectory: true }) }],
    } });
    expect(message.error).toHaveBeenCalledTimes(1);
    expect(message.error).toHaveBeenCalledWith('不支持上传文件夹，请拖入文件');
    expect(screen.getByRole('button', { name: '移除附件 new.md' })).toBeInTheDocument();
    expect(uploadMock).not.toHaveBeenCalled();
  });

  it('shows batch progress while pending attachments upload', async () => {
    let finish!: (value: Artifact[]) => void;
    uploadMock.mockImplementationOnce(({ onProgress }: {
      files: File[];
      onProgress?: (progress: { uploadedCount: number; totalCount: number; batchIndex: number; totalBatches: number }) => void;
    }) => {
      onProgress?.({ uploadedCount: 12, totalCount: 25, batchIndex: 2, totalBatches: 3 });
      return new Promise<Artifact[]>((resolve) => { finish = resolve; });
    });
    render(<CommentInput workitemId="1" />);
    select(file('spec.md'));
    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));

    expect(await screen.findByText('正在上传附件 第 2/3 批 · 已上传 12/25')).toBeInTheDocument();
    await act(async () => finish([artifact()]));
    await waitFor(() => expect(mutateMock).toHaveBeenCalledTimes(1));
    expect(screen.queryByText(/正在上传附件 第 2\/3 批/)).not.toBeInTheDocument();
  });

  it('keeps uploaded artifact mappings on partial failure and retries only the remaining files in order', async () => {
    const errorSpy = vi.mocked(message.error);
    uploadMock.mockReset();
    uploadMock.mockImplementationOnce(async ({ files }: { files: File[] }) => {
      throw new PartialDocumentUploadError<Artifact>({
        uploaded: [artifact(files[0].name, 10)],
        totalCount: files.length,
        failedBatchIndex: 2,
        totalBatches: 2,
        cause: new Error('storage down'),
      });
    });
    uploadMock.mockImplementationOnce(async ({ files }: { files: File[] }) => files.map((f, index) => artifact(f.name, 20 + index)));
    const { container } = render(<CommentInput workitemId="1" />);
    fireEvent.change(composer(), { target: { value: 'please review' } });
    select(file('a.md'), file('b.md'));
    expect(container.querySelector('.aw-attachment-scroll')).not.toBeNull();

    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(uploadMock).toHaveBeenCalledTimes(1));
    expect(uploadMock.mock.calls[0][0].files.map((f: File) => f.name)).toEqual(['a.md', 'b.md']);
    await waitFor(() => expect(screen.getByRole('button', { name: '移除附件 b.md' })).toBeEnabled());
    // The first batch's artifact is kept, the comment is not sent and the draft survives.
    expect(mutateMock).not.toHaveBeenCalled();
    expect(composer().value).toBe('please review');
    expect(errorSpy).not.toHaveBeenCalled(); // the upload hook owns the error toast

    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(uploadMock).toHaveBeenCalledTimes(2));
    // Only the still-pending file is re-uploaded, preventing duplicates.
    expect(uploadMock.mock.calls[1][0].files.map((f: File) => f.name)).toEqual(['b.md']);
    await waitFor(() => expect(mutateMock).toHaveBeenCalledTimes(1));
    expect(mutateMock.mock.calls[0][0].contentMd).toBe(
      'please review\n\n` requirements/a.md `\n\n` requirements/b.md `',
    );
    act(() => latestMutationOptions().onSuccess());
    expect(screen.queryByRole('button', { name: '移除附件 a.md' })).not.toBeInTheDocument();
  });

  it('backfills artifacts after each successful batch so retry skips already-uploaded files', async () => {
    uploadMock.mockReset();
    uploadMock.mockImplementationOnce(async ({ files, onBatchUploaded }: {
      files: File[];
      onBatchUploaded?: (uploaded: Artifact[]) => void;
    }) => {
      onBatchUploaded?.([artifact(files[0].name, 10)]);
      throw new PartialDocumentUploadError<Artifact>({
        uploaded: [],
        totalCount: files.length,
        failedBatchIndex: 2,
        totalBatches: 2,
        cause: new Error('timeout'),
      });
    });
    uploadMock.mockImplementationOnce(async ({ files }: { files: File[] }) =>
      files.map((item, index) => artifact(item.name, 22 + index)));
    render(<CommentInput workitemId="1" />);
    select(file('a.md'), file('b.md'));

    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(uploadMock).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(screen.getByRole('button', { name: '移除附件 b.md' })).toBeEnabled());

    fireEvent.click(screen.getByRole('button', { name: /发\s*送/ }));
    await waitFor(() => expect(uploadMock).toHaveBeenCalledTimes(2));
    expect(uploadMock.mock.calls[1][0].files.map((f: File) => f.name)).toEqual(['b.md']);
    await waitFor(() => expect(mutateMock).toHaveBeenCalledTimes(1));
  });

  it('renders comment attachments in the shared scroll container instead of an inline style', () => {
    const { container } = render(<CommentInput workitemId="1" />);
    select(file());
    const panel = container.querySelector('.aw-attachment-scroll') as HTMLElement;
    expect(panel).not.toBeNull();
    expect(panel.style.maxHeight).toBe('');
    expect(panel.style.overflowY).toBe('');
  });
});

describe('CommentInput composer spacing', () => {
  it('leaves vertical spacing to the sticky composer instead of adding a top margin', () => {
    render(<CommentInput workitemId="1" />);
    const root = screen.getByTestId('workitem-comment-input');
    expect(root.style.marginTop).toBe('');
    expect(root).toHaveStyle({ width: '100%', alignItems: 'stretch' });
  });
});


it('uses 16px composer text on mobile so iOS does not zoom the field', () => {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: query.includes('767.98px'),
    media: query,
    onchange: null,
    addListener: vi.fn(),
    removeListener: vi.fn(),
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
    dispatchEvent: vi.fn(),
  }));
  render(<CommentInput workitemId="1" />);

  expect(composer()).toHaveStyle({ fontSize: '16px' });
  vi.unstubAllGlobals();
});

it.each(['需求 [v2].pdf', 'image.png', 'a`b``c.md', '<img src=x onerror=alert(1)>.txt', 'two words.docx'])(
  'renders an attachment path safely and opens the matching artifact: %s', (name) => {
    const artifact: Artifact = { id: 10, name: `requirements/${name}`, workitemId: 1,
      dispatchId: null, type: 'REQUIREMENT_DOC', size: 4, gmtCreate: '2026-10-14T00:00:00Z' };
    const open = vi.fn();
    const { container } = render(<MarkdownView content={commentAttachmentMarkdown(artifact)} artifacts={[artifact]} onArtifactClick={open} />);
    const link = screen.getByTestId('artifact-inline-link');
    expect(link.textContent).toBe(artifact.name);
    expect(container.querySelector('img')).toBeNull();
    fireEvent.click(link); expect(open).toHaveBeenCalledWith(artifact);
  },
);

describe('CommentInput attach-files trigger', () => {
  it('opens the hidden file input when the attach-files button is clicked', () => {
    render(<CommentInput workitemId="1" />);
    const input = screen.getByTestId('comment-file-input') as HTMLInputElement;
    const click = vi.spyOn(input, 'click').mockImplementation(() => {});
    try {
      fireEvent.click(screen.getByRole('button', { name: /添加文件或图片/ }));

      expect(click).toHaveBeenCalledTimes(1);
    } finally {
      click.mockRestore();
    }
  });
});

describe('CommentInput 提示词模板', () => {
  beforeEach(() => {
    localStorage.clear();
    mutateMock.mockReset();
    mentionCandidatesMock.mockReset();
  });

  function aiDefaultsResponse(owner: boolean, custom: Array<{ id: string; name: string; content: string }> = []) {
    return HttpResponse.json({
      success: true, code: '0', message: '', traceId: null,
      data: {
        owner,
        clarify: {
          defaultSquadId: null,
          defaultAgentId: null,
          autoSendFirstPrompt: false,
          promptTemplates: { version: 1, builtin: {}, custom, defaults: {} },
          valid: true,
        },
        delivery: { defaultSquadId: null, defaultAgentId: null, valid: true },
      },
    });
  }

  const dropdownOption = '.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option-content';

  async function chooseTemplate(name: string) {
    fireEvent.mouseDown(within(screen.getByTestId('comment-template-select')).getByRole('combobox'));
    fireEvent.click(await screen.findByText(name, { selector: dropdownOption }));
  }

  function templateOptionTexts(): Array<string | null> {
    return Array.from(document.querySelectorAll(dropdownOption)).map((el) => el.textContent);
  }

  it('选择模板替换正文、渲染工单号并清理已选提及', async () => {
    mentionCandidatesMock.mockReturnValue(buildCandidates(2));
    server.use(http.get('/api/workspaces/current/ai-defaults', () => aiDefaultsResponse(false, [
      { id: 'custom-1', name: '模板A', content: '模板A {{workitemId}} {{foo}}' },
    ])));

    render(<CommentInput workitemId="1" />);
    insertAgentMention();
    expect(composer().value).toBe('@成员1 ');

    await chooseTemplate('模板A');
    expect(composer().value).toBe('模板A 1 {{foo}}');
    expect(mutateMock).not.toHaveBeenCalled();

    // 手改正文后再次选择同一模板应重新填充（onChange 同值不触发，需走 onSelect）。
    fireEvent.change(composer(), { target: { value: '手改内容' } });
    await chooseTemplate('模板A');
    expect(composer().value).toBe('模板A 1 {{foo}}');

    clickSend();
    expect(mutateMock).toHaveBeenCalledTimes(1);
    expect(mutateMock.mock.calls[0][0]).toMatchObject({
      workitemId: '1',
      contentMd: '模板A 1 {{foo}}',
      targetAgentIds: [],
    });
  });

  it('ai-defaults 接口失败时只显示两条内置模板且仍可填充（验收 8）', async () => {
    server.use(http.get('/api/workspaces/current/ai-defaults', () => new HttpResponse(null, { status: 500 })));

    render(<CommentInput workitemId="1" />);
    fireEvent.mouseDown(within(screen.getByTestId('comment-template-select')).getByRole('combobox'));
    await screen.findByText('首次澄清', { selector: dropdownOption });

    expect(templateOptionTexts()).toEqual(['首次澄清', '再次澄清']);
    expect(screen.queryByText('自定义模板')).toBeNull();
    expect(screen.queryByRole('alert')).toBeNull();

    fireEvent.click(screen.getByText('首次澄清', { selector: dropdownOption }));
    expect(composer().value).toBe('请通过平台 MCP 读取工单 #1，与我进行需求澄清。');
  });

  it('空正文模板插入后评论框为空且发送不可用（验收 6）', async () => {
    server.use(http.get('/api/workspaces/current/ai-defaults', () => aiDefaultsResponse(false, [
      { id: 'empty-1', name: '空模板验证', content: '' },
    ])));

    render(<CommentInput workitemId="1" />);
    await chooseTemplate('空模板验证');

    expect(composer().value).toBe('');
    expect(screen.getByRole('button', { name: /发\s*送/ })).toBeDisabled();
    expect(mutateMock).not.toHaveBeenCalled();
  });

  it('本地模板覆盖仅对非 owner 生效（验收 12）', async () => {
    localStorage.setItem('aw:clarify-defaults:local', JSON.stringify({
      templateContents: { bootstrap: '本地覆盖正文' },
    }));
    const probe = [{ id: 'probe-1', name: '占位模板', content: '占位正文' }];

    // 以自定义模板出现作为 ai-defaults 已到达的信号，避免在查询返回前选中内置模板。
    server.use(http.get('/api/workspaces/current/ai-defaults', () => aiDefaultsResponse(false, probe)));
    const first = render(<CommentInput workitemId="1" />);
    fireEvent.mouseDown(within(screen.getByTestId('comment-template-select')).getByRole('combobox'));
    await screen.findByText('占位模板', { selector: dropdownOption });
    fireEvent.click(screen.getByText('首次澄清', { selector: dropdownOption }));
    expect(composer().value).toBe('本地覆盖正文');
    first.unmount();

    server.use(http.get('/api/workspaces/current/ai-defaults', () => aiDefaultsResponse(true, probe)));
    render(<CommentInput workitemId="1" />);
    fireEvent.mouseDown(within(screen.getByTestId('comment-template-select')).getByRole('combobox'));
    await screen.findByText('占位模板', { selector: dropdownOption });
    fireEvent.click(screen.getByText('首次澄清', { selector: dropdownOption }));
    expect(composer().value).toBe('请通过平台 MCP 读取工单 #1，与我进行需求澄清。');
  });
});

interface ShortcutCandidateInput {
  userId: number;
  name: string | null;
  isAgent: boolean;
  online?: unknown;
  targetType?: string;
  displayId?: string;
  role?: string;
  roleName?: string;
  status?: string | null;
  executorStatus?: string | null;
  squadName?: string | null;
  currentSquad?: boolean | null;
  agentKind?: unknown;
}

function shortcutCandidate(input: ShortcutCandidateInput): Participant {
  return {
    targetType: input.isAgent ? 'AGENT' : 'HUMAN',
    role: input.isAgent ? 'AGENT' : 'HUMAN',
    roleName: input.isAgent ? '开发小队成员' : '真人',
    ...input,
  } as unknown as Participant;
}

function mixedShortcutCandidates(): Participant[] {
  return [
    shortcutCandidate({
      userId: 10036, name: '项目经理', isAgent: true, online: true, agentKind: 'STANDARD',
      squadName: '标准自动化交付', currentSquad: true,
    }),
    shortcutCandidate({ userId: 10035, name: '离线标准员工', isAgent: true, online: false, agentKind: 'STANDARD' }),
    shortcutCandidate({ userId: 10037, name: '在线未知标准员工', isAgent: true, online: null, agentKind: 'STANDARD' }),
    shortcutCandidate({
      userId: 10038, name: '代码评审工程师', isAgent: true, online: true, agentKind: 'STANDARD',
      squadName: '其他小队', currentSquad: false,
    }),
    shortcutCandidate({ userId: 10032, name: 'Chief', isAgent: true, online: true, agentKind: 'PLATFORM' }),
    shortcutCandidate({ userId: 10039, name: '缺类型员工', isAgent: true, online: true }),
    shortcutCandidate({ userId: 10040, name: '未知类型员工', isAgent: true, online: true, agentKind: 'OTHER' }),
    shortcutCandidate({ userId: 10041, name: '   ', isAgent: true, online: true, agentKind: 'STANDARD' }),
    shortcutCandidate({ userId: 10042, name: '缺在线状态员工', isAgent: true, agentKind: 'STANDARD' }),
    shortcutCandidate({ userId: 9, name: '张三', isAgent: false, online: true, agentKind: null }),
  ];
}

describe('CommentInput quick mention shortcuts', () => {
  beforeEach(() => {
    mutateMock.mockReset();
    uploadMock.mockReset();
    mentionCandidatesMock.mockReset();
    mentionHookStateMock.mockReset();
    mentionQueries.length = 0;
  });

  afterEach(() => {
    mentionHookStateMock.mockReset();
  });

  it('shows only online standard agents in API order on desktop and keeps the manual menu complete', () => {
    mentionCandidatesMock.mockReturnValue(mixedShortcutCandidates());
    const { container } = render(<CommentInput workitemId="1" />);

    const quickButtons = Array.from(container.querySelectorAll<HTMLButtonElement>('.aw-cm-quick-mention'));
    expect(quickButtons.map((button) => button.textContent?.trim())).toEqual(['@项目经理', '@代码评审工程师']);
    expect(quickButtons.every((button) => !button.disabled)).toBe(true);
    for (const excluded of [
      '@Chief', '@离线标准员工', '@在线未知标准员工', '@缺类型员工', '@未知类型员工', '@缺在线状态员工', '@张三', '@',
    ]) {
      expect(screen.queryByRole('button', { name: excluded })).toBeNull();
    }

    const menu = openMentionMenu();
    const menuTexts = screen.getAllByRole('menuitem').map((item) => item.textContent ?? '');
    expect(menuTexts).toHaveLength(9);
    expect(menuTexts.some((text) => text.includes('Chief'))).toBe(true);
    expect(menuTexts.some((text) => text.includes('张三'))).toBe(true);
    expect(menuTexts.some((text) => text.includes('离线标准员工'))).toBe(true);
    expect(within(menu).getByText(/项目经\s*理/)).toBeInTheDocument();
  });

  it('places desktop shortcut buttons after the attach action and before the hint', () => {
    mentionCandidatesMock.mockReturnValue([
      shortcutCandidate({ userId: 10036, name: '项目经理', isAgent: true, online: true, agentKind: 'STANDARD' }),
    ]);
    const { container } = render(<CommentInput workitemId="1" />);

    const row = container.querySelector('.aw-cm-input-row') as HTMLElement;
    const attach = screen.getByRole('button', { name: /添加文件或图片/ });
    const quick = container.querySelector('.aw-cm-quick-mention') as HTMLElement;
    const hint = container.querySelector('.aw-cm-input-hint') as HTMLElement;
    expect(row.contains(quick)).toBe(true);
    expect(attach.compareDocumentPosition(quick) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(quick.compareDocumentPosition(hint) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('hides shortcut buttons when candidates are empty, loading or failed', () => {
    mentionCandidatesMock.mockReturnValue([]);
    const empty = render(<CommentInput workitemId="1" />);
    expect(empty.container.querySelector('.aw-cm-quick-mention')).toBeNull();
    empty.unmount();

    mentionHookStateMock.mockReturnValue({ data: undefined });
    const missing = render(<CommentInput workitemId="1" />);
    expect(missing.container.querySelector('.aw-cm-quick-mention')).toBeNull();
    missing.unmount();

    const standard = shortcutCandidate({
      userId: 10036, name: '项目经理', isAgent: true, online: true, agentKind: 'STANDARD',
    });
    mentionHookStateMock.mockReturnValue({ data: [standard], isLoading: true });
    const loading = render(<CommentInput workitemId="1" />);
    expect(loading.container.querySelector('.aw-cm-quick-mention')).toBeNull();
    loading.unmount();

    mentionHookStateMock.mockReturnValue({ data: [standard], isError: true });
    const failed = render(<CommentInput workitemId="1" />);
    expect(failed.container.querySelector('.aw-cm-quick-mention')).toBeNull();
    failed.unmount();
  });

  it('hides shortcut buttons for legacy candidates without agentKind', () => {
    mentionCandidatesMock.mockReturnValue(buildCandidates(3));
    const { container } = render(<CommentInput workitemId="1" />);
    expect(container.querySelector('.aw-cm-quick-mention')).toBeNull();
    expect(screen.getByTestId('workitem-comment-input')).toBeInTheDocument();
  });

  it('renders the mobile shortcut row before the manual menu and comment line with the shared class', () => {
    mentionCandidatesMock.mockReturnValue(mixedShortcutCandidates());
    const { container } = render(<CommentInput workitemId="1" mobile={{ onTransition: vi.fn() }} />);

    const row = container.querySelector('.aw-wi-quick-mentions') as HTMLElement;
    expect(row).not.toBeNull();
    const quickButtons = Array.from(row.querySelectorAll<HTMLButtonElement>('.aw-cm-quick-mention'));
    expect(quickButtons.map((button) => button.textContent?.trim())).toEqual(['@项目经理', '@代码评审工程师']);
    const line = container.querySelector('.aw-wi-comment-line') as HTMLElement;
    expect(row.compareDocumentPosition(line) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: '提及成员' }));
    const menu = screen.getByRole('menu');
    expect(row.compareDocumentPosition(menu) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(menu.compareDocumentPosition(line) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('places the mobile shortcut row after attachments and upload progress and disables buttons while busy', async () => {
    mentionCandidatesMock.mockReturnValue(mixedShortcutCandidates());
    let finish!: (artifacts: Artifact[]) => void;
    uploadMock.mockImplementationOnce(({ onProgress }: {
      files: File[];
      onProgress?: (progress: { uploadedCount: number; totalCount: number; batchIndex: number; totalBatches: number }) => void;
    }) => {
      onProgress?.({ uploadedCount: 1, totalCount: 2, batchIndex: 1, totalBatches: 2 });
      return new Promise<Artifact[]>((resolve) => { finish = resolve; });
    });
    const { container } = render(<CommentInput workitemId="1" mobile={{ onTransition: vi.fn() }} />);
    const file = new File(['spec'], 'spec.md', { type: 'text/markdown' });
    fireEvent.change(screen.getByTestId('comment-file-input'), { target: { files: [file] } });
    fireEvent.click(screen.getByRole('button', { name: '发送' }));

    expect(await screen.findByText('正在上传附件 第 1/2 批 · 已上传 1/2')).toBeInTheDocument();
    const files = container.querySelector('.aw-attachment-scroll') as HTMLElement;
    const progress = container.querySelector('.aw-cm-input-hint[role="status"]') as HTMLElement;
    const row = container.querySelector('.aw-wi-quick-mentions') as HTMLElement;
    const line = container.querySelector('.aw-wi-comment-line') as HTMLElement;
    expect(files.compareDocumentPosition(progress) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(progress.compareDocumentPosition(row) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(row.compareDocumentPosition(line) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    const quickButtons = Array.from(row.querySelectorAll<HTMLButtonElement>('.aw-cm-quick-mention'));
    expect(quickButtons.every((button) => button.disabled)).toBe(true);

    await act(async () => finish([{
      id: 10, name: 'requirements/spec.md', workitemId: 1, dispatchId: null,
      type: 'REQUIREMENT_DOC', size: 4, gmtCreate: '2026-12-17T00:00:00Z',
    }]));
    await waitFor(() => expect(mutateMock).toHaveBeenCalledTimes(1));
  });

  it('hides the mobile shortcut row when there are no candidates while keeping the composer', () => {
    mentionCandidatesMock.mockReturnValue([]);
    const { container } = render(<CommentInput workitemId="1" mobile={{ onTransition: vi.fn() }} />);
    expect(container.querySelector('.aw-wi-quick-mentions')).toBeNull();
    expect(container.querySelector('.aw-wi-comment-line')).not.toBeNull();
    expect(screen.getByRole('button', { name: '添加文件或图片' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '提及成员' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '流转状态' })).toBeInTheDocument();
  });
});

describe('CommentInput quick mention insert and submit', () => {
  const candidateA = shortcutCandidate({
    userId: 10036, name: '项目经理', isAgent: true, online: true, agentKind: 'STANDARD',
  });
  const candidateB = shortcutCandidate({
    userId: 10038, name: '代码评审工程师', isAgent: true, online: true, agentKind: 'STANDARD',
  });
  const specialCandidate = (name: string, userId = 10100) => shortcutCandidate({
    userId, name, isAgent: true, online: true, agentKind: 'STANDARD',
  });
  const quickButtons = () => Array.from(document.querySelectorAll<HTMLButtonElement>('.aw-cm-quick-mention'));
  const shortcutButton = (label: string) => {
    const button = quickButtons().find((item) => item.textContent?.trim() === label);
    if (!button) throw new Error(`shortcut button ${label} not found`);
    return button;
  };

  beforeEach(() => {
    mutateMock.mockReset();
    uploadMock.mockReset();
    mentionCandidatesMock.mockReset();
    mentionHookStateMock.mockReset();
    mentionQueries.length = 0;
    addCommentPendingMock.mockReset();
    addCommentPendingMock.mockReturnValue(false);
    accessCommandMock.mockReset();
    accessCommandMock.mockImplementation((_required: unknown, _action: string, command: () => unknown) => command());
    vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    vi.spyOn(message, 'success').mockImplementation(() => undefined as never);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    mentionHookStateMock.mockReset();
    addCommentPendingMock.mockReturnValue(false);
    accessCommandMock.mockReset();
    accessCommandMock.mockImplementation((_required: unknown, _action: string, command: () => unknown) => command());
  });

  it.each([
    ['', '@项目经理 '],
    ['请看', '请看 @项目经理 '],
    ['请看 ', '请看 @项目经理 '],
    ['请看\n', '请看\n@项目经理 '],
  ])('inserts the shortcut mention at the tail for draft %j', (initial, expected) => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    render(<CommentInput workitemId="1" />);
    if (initial) fireEvent.change(composer(), { target: { value: initial, selectionStart: initial.length } });

    fireEvent.click(shortcutButton('@项目经理'));

    expect(composer().value).toBe(expected);
    expect(mutateMock).not.toHaveBeenCalled();
  });

  it('does not duplicate an existing exact mention', () => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    render(<CommentInput workitemId="1" />);
    const initial = '已有 @项目经理 请查看';
    fireEvent.change(composer(), { target: { value: initial, selectionStart: initial.length } });

    fireEvent.click(shortcutButton('@项目经理'));

    expect(composer().value).toBe(initial);
  });

  it('does not treat a longer name containing the candidate name as an existing mention', () => {
    mentionCandidatesMock.mockReturnValue([specialCandidate('数字人A', 10201)]);
    render(<CommentInput workitemId="1" />);
    const initial = '@数字人A组 ';
    fireEvent.change(composer(), { target: { value: initial, selectionStart: initial.length } });

    fireEvent.click(shortcutButton('@数字人A'));

    expect(composer().value).toBe('@数字人A组 @数字人A ');
  });

  it('inserts a longer candidate when only its prefix mention exists', () => {
    mentionCandidatesMock.mockReturnValue([specialCandidate('数字人A组', 10202)]);
    render(<CommentInput workitemId="1" />);
    const initial = '@数字人A ';
    fireEvent.change(composer(), { target: { value: initial, selectionStart: initial.length } });

    fireEvent.click(shortcutButton('@数字人A组'));

    expect(composer().value).toBe('@数字人A @数字人A组 ');
  });

  it.each([
    ['Agent.A', '@AgentXA '],
    ['数字人(A+B).', '@数字人(A+B)X '],
  ])('treats regex characters in %s literally for dedup', (name, nearMiss) => {
    mentionCandidatesMock.mockReturnValue([specialCandidate(name)]);
    const first = render(<CommentInput workitemId="1" />);
    const exact = `已有 @${name} 请查看`;
    fireEvent.change(composer(), { target: { value: exact, selectionStart: exact.length } });
    fireEvent.click(shortcutButton(`@${name}`));
    expect(composer().value).toBe(exact);
    first.unmount();

    render(<CommentInput workitemId="1" />);
    fireEvent.change(composer(), { target: { value: nearMiss, selectionStart: nearMiss.length } });
    fireEvent.click(shortcutButton(`@${name}`));
    expect(composer().value).toBe(`${nearMiss}@${name} `);
  });

  it('appends consecutive shortcut clicks in click order', () => {
    mentionCandidatesMock.mockReturnValue([candidateA, candidateB]);
    render(<CommentInput workitemId="1" />);

    fireEvent.click(shortcutButton('@项目经理'));
    fireEvent.click(shortcutButton('@代码评审工程师'));
    expect(composer().value).toBe('@项目经理 @代码评审工程师 ');

    fireEvent.click(shortcutButton('@项目经理'));
    expect(composer().value).toBe('@项目经理 @代码评审工程师 ');
  });

  it('registers pasted mentions and unique targets without submitting until send', () => {
    mentionCandidatesMock.mockReturnValue([candidateA, candidateB]);
    render(<CommentInput workitemId="1" />);
    const pasted = '@项目经理 ';
    fireEvent.change(composer(), { target: { value: pasted, selectionStart: pasted.length } });

    fireEvent.click(shortcutButton('@项目经理'));
    fireEvent.click(shortcutButton('@项目经理'));
    expect(composer().value).toBe(pasted);

    fireEvent.click(shortcutButton('@代码评审工程师'));
    expect(composer().value).toBe('@项目经理 @代码评审工程师 ');
    expect(mutateMock).not.toHaveBeenCalled();

    clickSend();
    expect(mutateMock).toHaveBeenCalledTimes(1);
    expect(mutateMock).toHaveBeenCalledWith({
      workitemId: '1',
      contentMd: '@项目经理 @代码评审工程师',
      targetAgentIds: [10036, 10038],
      targetHumanIds: [],
    }, expect.any(Object));
  });

  it('clears the shortcut draft and target after a successful send', () => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    render(<CommentInput workitemId="1" />);
    fireEvent.click(shortcutButton('@项目经理'));
    clickSend();

    act(() => latestMutationOptions().onSuccess());

    expect(composer().value).toBe('');
    fireEvent.change(composer(), { target: { value: '普通评论', selectionStart: 4 } });
    clickSend();
    expect(mutateMock.mock.calls[1][0]).toMatchObject({ contentMd: '普通评论', targetAgentIds: [] });
  });

  it('focuses the composer and places the caret after the inserted trailing space', async () => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    render(<CommentInput workitemId="1" />);

    fireEvent.click(shortcutButton('@项目经理'));

    await waitFor(() => {
      const textarea = composer();
      expect(document.activeElement).toBe(textarea);
      expect(textarea.selectionStart).toBe('@项目经理 '.length);
      expect(textarea.selectionEnd).toBe('@项目经理 '.length);
    });
  });

  it.each([
    ['@项目经理', '@项目经理'.length],
    ['@项目经理 请查看', '@项目经理 '.length],
    ['@项目经理  请查看', '@项目经理 '.length],
    ['@项目经理\n后续', '@项目经理\n'.length],
    ['前缀@项目经理，后续', '前缀@项目经理'.length],
  ])('focuses the composer and places the caret after an existing mention in %j', async (draft, expectedCaret) => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    render(<CommentInput workitemId="1" />);
    fireEvent.change(composer(), { target: { value: draft, selectionStart: draft.length } });

    fireEvent.click(shortcutButton('@项目经理'));

    expect(composer().value).toBe(draft);
    await waitFor(() => {
      const textarea = composer();
      expect(document.activeElement).toBe(textarea);
      expect(textarea.selectionStart).toBe(expectedCaret);
      expect(textarea.selectionEnd).toBe(expectedCaret);
    });
  });

  it('closes the manual mention menu after a shortcut click', () => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    render(<CommentInput workitemId="1" />);
    fireEvent.change(composer(), { target: { value: '请 @', selectionStart: 3 } });
    expect(screen.getByRole('menu')).toBeInTheDocument();

    fireEvent.click(shortcutButton('@项目经理'));

    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
    expect(composer().value).toBe('请 @ @项目经理 ');
  });

  it('disables shortcut buttons and ignores clicks while sending is pending', () => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    addCommentPendingMock.mockReturnValue(true);
    render(<CommentInput workitemId="1" />);
    const button = shortcutButton('@项目经理');

    expect(button).toBeDisabled();
    fireEvent.click(button);
    expect(composer().value).toBe('');
    expect(mutateMock).not.toHaveBeenCalled();
  });

  it('disables shortcut buttons and ignores clicks while attachments upload', async () => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    let finish!: (artifacts: Artifact[]) => void;
    uploadMock.mockImplementationOnce(() => new Promise<Artifact[]>((resolve) => { finish = resolve; }));
    render(<CommentInput workitemId="1" />);
    fireEvent.change(composer(), { target: { value: '已有草稿', selectionStart: 4 } });
    const file = new File(['spec'], 'spec.md', { type: 'text/markdown' });
    fireEvent.change(screen.getByTestId('comment-file-input'), { target: { files: [file] } });

    clickSend();
    await waitFor(() => expect(uploadMock).toHaveBeenCalledTimes(1));
    const button = shortcutButton('@项目经理');
    expect(button).toBeDisabled();
    fireEvent.click(button);
    expect(composer().value).toBe('已有草稿');

    await act(async () => finish([{
      id: 10, name: 'requirements/spec.md', workitemId: 1, dispatchId: null,
      type: 'REQUIREMENT_DOC', size: 4, gmtCreate: '2026-12-17T00:00:00Z',
    }]));
    await waitFor(() => expect(mutateMock).toHaveBeenCalledTimes(1));
    expect(mutateMock.mock.calls[0][0].contentMd).toContain('已有草稿');
    expect(mutateMock.mock.calls[0][0]).toMatchObject({ targetAgentIds: [] });
  });

  it('keeps the shortcut draft and target when delivery is closed', () => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    const errorSpy = vi.mocked(message.error);
    render(<CommentInput workitemId="1" />);
    fireEvent.click(shortcutButton('@项目经理'));
    clickSend();
    expect(mutateMock.mock.calls[0][0]).toMatchObject({ contentMd: '@项目经理', targetAgentIds: [10036] });

    act(() => latestMutationOptions().onError(new ApiError('13024', '评论未发送：该工单的交付已关闭', null)));

    const alert = screen.getByRole('alert');
    expect(within(alert).getByText('评论未发送：交付已关闭')).toBeInTheDocument();
    expect(composer().value).toBe('@项目经理 ');
    expect(errorSpy).not.toHaveBeenCalled();
    clickSend();
    expect(mutateMock).toHaveBeenCalledTimes(2);
    expect(mutateMock.mock.calls[1][0]).toMatchObject({ contentMd: '@项目经理', targetAgentIds: [10036] });
  });

  it('keeps the shortcut draft and target on a generic send failure', () => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    const errorSpy = vi.mocked(message.error);
    render(<CommentInput workitemId="1" />);
    fireEvent.click(shortcutButton('@项目经理'));
    clickSend();

    act(() => latestMutationOptions().onError(new ApiError('10409', '该 Worker 正在处理评论交互，请稍后再试', null)));

    expect(errorSpy).toHaveBeenCalledWith('该 Worker 正在处理评论交互，请稍后再试');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(composer().value).toBe('@项目经理 ');
    clickSend();
    expect(mutateMock).toHaveBeenCalledTimes(2);
    expect(mutateMock.mock.calls[1][0]).toMatchObject({ contentMd: '@项目经理', targetAgentIds: [10036] });
  });

  it('drops a removed shortcut mention target on the next send', () => {
    mentionCandidatesMock.mockReturnValue([candidateA, candidateB]);
    render(<CommentInput workitemId="1" />);
    fireEvent.click(shortcutButton('@项目经理'));
    fireEvent.click(shortcutButton('@代码评审工程师'));

    fireEvent.change(composer(), { target: { value: '@项目经理 请查看', selectionStart: 11 } });
    clickSend();

    expect(mutateMock.mock.calls[0][0]).toMatchObject({
      contentMd: '@项目经理 请查看',
      targetAgentIds: [10036],
    });
  });

  it('removes all targets when every shortcut mention is deleted', () => {
    mentionCandidatesMock.mockReturnValue([candidateA, candidateB]);
    render(<CommentInput workitemId="1" />);
    fireEvent.click(shortcutButton('@项目经理'));
    fireEvent.click(shortcutButton('@代码评审工程师'));

    fireEvent.change(composer(), { target: { value: '普通评论', selectionStart: 4 } });
    clickSend();

    expect(mutateMock.mock.calls[0][0]).toMatchObject({ contentMd: '普通评论', targetAgentIds: [] });
  });

  it('behaves the same on mobile and only sends on an explicit send', async () => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    const { container } = render(<CommentInput workitemId="1" mobile={{ onTransition: vi.fn() }} />);
    const row = container.querySelector('.aw-wi-quick-mentions') as HTMLElement;
    const button = Array.from(row.querySelectorAll<HTMLButtonElement>('.aw-cm-quick-mention'))
      .find((item) => item.textContent?.trim() === '@项目经理') as HTMLButtonElement;

    fireEvent.click(button);

    const textarea = screen.getByRole('textbox') as HTMLTextAreaElement;
    expect(textarea.value).toBe('@项目经理 ');
    expect(mutateMock).not.toHaveBeenCalled();
    await waitFor(() => expect(textarea.selectionStart).toBe('@项目经理 '.length));

    fireEvent.click(screen.getByRole('button', { name: '发送' }));
    expect(mutateMock).toHaveBeenCalledWith({
      workitemId: '1',
      contentMd: '@项目经理',
      targetAgentIds: [10036],
      targetHumanIds: [],
    }, expect.any(Object));
  });

  it('keeps local shortcut edits editable while the READ_WRITE guard blocks sending', () => {
    mentionCandidatesMock.mockReturnValue([candidateA]);
    accessCommandMock.mockImplementation(() => undefined);
    render(<CommentInput workitemId="1" />);

    fireEvent.click(shortcutButton('@项目经理'));
    expect(composer().value).toBe('@项目经理 ');

    clickSend();
    expect(accessCommandMock).toHaveBeenCalledWith('READ_WRITE', '发表评论', expect.any(Function));
    expect(mutateMock).not.toHaveBeenCalled();
    expect(composer().value).toBe('@项目经理 ');
  });
});

describe('CommentInput quick mention styles', () => {
  const componentDir = dirname(fileURLToPath(import.meta.url));
  const detailCss = readFileSync(resolve(componentDir, '../workitemDetail.css'), 'utf8');
  const mobileCss = readFileSync(resolve(componentDir, './mobileCommentInput.css'), 'utf8');

  it('keeps desktop shortcut labels on one line without changing the input row wrap', () => {
    const rule = detailCss.match(/\.aw-cm-quick-mention\s*\{([^}]*)\}/)?.[1] ?? '';
    expect(rule).toContain('white-space: nowrap');
    expect(rule).toContain('flex: none');
    expect(detailCss).toMatch(/\.aw-cm-input-row\s*\{[^}]*flex-wrap:\s*wrap/);
  });

  it('renders the mobile shortcut row as a single horizontally scrollable line with touch-sized buttons', () => {
    const rowRule = mobileCss.match(/\.aw-wi-quick-mentions\s*\{([^}]*)\}/)?.[1] ?? '';
    expect(rowRule).toContain('display: flex');
    expect(rowRule).toContain('flex-wrap: nowrap');
    expect(rowRule).toContain('overflow-x: auto');
    expect(rowRule).toContain('white-space: nowrap');
    const buttonRule = mobileCss.match(/\.aw-wi-quick-mentions\s+\.aw-cm-quick-mention\.ant-btn\s*\{([^}]*)\}/)?.[1] ?? '';
    expect(buttonRule).toContain('flex: none');
    expect(buttonRule).toContain('white-space: nowrap');
    expect(buttonRule).not.toMatch(/(?:^|;)\s*(?:height|min-height)\s*:/);
    expect(`${rowRule}${buttonRule}`).not.toContain('outline');
    expect(`${rowRule}${buttonRule}`).not.toContain('touch-action');
  });
});
