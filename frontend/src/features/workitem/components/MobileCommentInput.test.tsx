import { act, fireEvent, render as rtlRender, screen, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { message } from 'antd';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ReactElement } from 'react';
import { CommentInput } from './CommentInput';
import { PartialDocumentUploadError } from '@/shared/lib/documentUpload';
import type { Artifact } from '@/shared/types/workitem';

const { mutate, upload, mentionCandidates } = vi.hoisted(() => ({
  mutate: vi.fn(),
  upload: vi.fn(),
  mentionCandidates: vi.fn(),
}));

vi.mock('../hooks', () => ({
  useAddComment: () => ({ mutate, isPending: false }),
  useUploadRequirementDocuments: () => ({ mutateAsync: upload, isPending: false }),
  useMentionCandidates: () => ({ data: mentionCandidates() }),
}));
vi.mock('@/shared/auth/useAccessCommand', () => ({
  useAccessCommand: () => (_required: unknown, _action: string, command: () => unknown) => command(),
}));

function renderInput(ui: ReactElement) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } });
  return rtlRender(<QueryClientProvider client={queryClient}>{ui}</QueryClientProvider>);
}

function setup() {
  const onTransition = vi.fn();
  renderInput(<CommentInput workitemId="43" mobile={{ onTransition }} participants={[
    { userId: 7, name: '成员甲', role: 'DEV', roleName: '开发', isAgent: false, online: true },
    { userId: 9, name: '测试助手', role: 'QA', roleName: '测试', isAgent: true, online: true },
  ]} />);
  return { onTransition, field: screen.getByRole('textbox') as HTMLTextAreaElement };
}

const button = (name: string) => screen.getByRole('button', { name });
const artifact = (name: string, id = 11): Artifact => ({
  id, name: `requirements/${name}`, workitemId: 43, dispatchId: null,
  type: 'REQUIREMENT_DOC', size: 4, gmtCreate: '2026-12-17T00:00:00Z',
});

describe('mobile activity composer', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mentionCandidates.mockReset();
    vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    vi.spyOn(message, 'success').mockImplementation(() => undefined as never);
  });
  afterEach(() => { vi.restoreAllMocks(); });

  it('exchanges the idle shortcut for a send action during input without sending on a mobile return key', () => {
    const { field, onTransition } = setup();
    fireEvent.click(button('流转状态'));
    expect(onTransition).toHaveBeenCalledOnce();
    expect(field).toHaveAttribute('placeholder', '写评论…');
    fireEvent.focus(field);
    expect(screen.queryByRole('button', { name: '流转状态' })).toBeNull();
    expect(button('发送')).toBeDisabled();
    fireEvent.change(field, { target: { value: '草稿' } });
    fireEvent.keyDown(field, { key: 'Enter' });
    fireEvent.blur(field);
    expect(field).toHaveValue('草稿');
    expect(mutate).not.toHaveBeenCalled();
    fireEvent.click(button('发送'));
    expect(mutate.mock.calls[0][0]).toMatchObject({ workitemId: '43', contentMd: '草稿' });
    act(() => mutate.mock.calls[0][1].onSuccess());
    expect(field).toHaveValue('');
    expect(button('流转状态')).toBeVisible();
  });

  it('inserts a second toolbar mention at the caret without replacing the earlier recipient', () => {
    const { field } = setup();
    fireEvent.click(button('提及成员'));
    fireEvent.click(screen.getAllByRole('menuitem')[0]);
    expect(field).toHaveValue('@成员甲 ');
    const text = '@成员甲 请联系同事处理';
    fireEvent.change(field, { target: { value: text } });
    field.setSelectionRange(text.indexOf('同事'), text.indexOf('处理'));
    fireEvent.click(button('提及成员'));
    fireEvent.click(screen.getAllByRole('menuitem')[1]);
    expect(field).toHaveValue('@成员甲 请联系@测试助手 处理');
    fireEvent.click(button('发送'));
    expect(mutate.mock.calls[0][0]).toMatchObject({ targetHumanIds: [7], targetAgentIds: [9] });
  });

  it('accepts an attachment alone and reuses it on retry without showing attachment instructions', async () => {
    setup();
    const picker = screen.getByTestId('comment-file-input');
    const file = new File(['draft'], 'draft.txt', { type: 'text/plain' });
    const attach = () => fireEvent.change(picker, { target: { files: [file] } });
    attach();
    expect(screen.queryByText(/平台限制 100 MB|发送时上传/)).toBeNull();
    fireEvent.click(button('移除附件 draft.txt'));
    expect(button('流转状态')).toBeVisible();
    attach();
    upload.mockResolvedValueOnce([{ id: 10, name: 'requirements/draft.txt' }]);
    fireEvent.click(button('发送'));
    await waitFor(() => expect(mutate).toHaveBeenCalledTimes(1));
    expect(mutate.mock.calls[0][0].contentMd).toContain('requirements/draft.txt');
    act(() => mutate.mock.calls[0][1].onError(new Error('unavailable')));
    expect(screen.getByText('draft.txt')).toBeVisible();
    fireEvent.click(button('发送'));
    expect(upload).toHaveBeenCalledOnce();
    expect(mutate).toHaveBeenCalledTimes(2);
    expect(mutate.mock.calls[1][0]).toEqual(mutate.mock.calls[0][0]);
  });

  it('keeps the full composer and keyboard submission without mobile controls', () => {
    renderInput(<CommentInput workitemId="43" />);
    expect(screen.getByText(/平台限制 100 MB/)).toBeVisible();
    expect(screen.queryByRole('button', { name: '流转状态' })).toBeNull();
    const field = screen.getByRole('textbox');
    fireEvent.change(field, { target: { value: 'desktop' } });
    fireEvent.keyDown(field, { key: 'Enter' });
    expect(mutate.mock.calls[0][0].contentMd).toBe('desktop');
  });

  it('shows batch progress in the mobile composer and uses the shared attachment scroll container', async () => {
    setup();
    const picker = screen.getByTestId('comment-file-input');
    const file = new File(['spec'], 'spec.md', { type: 'text/markdown' });
    fireEvent.change(picker, { target: { files: [file] } });
    expect(document.querySelector('.aw-attachment-scroll')).not.toBeNull();
    expect(document.querySelector('.aw-wi-composer-files')).toBeNull();
    let finish!: (value: Artifact[]) => void;
    upload.mockImplementationOnce(({ onProgress }: {
      files: File[];
      onProgress?: (progress: { uploadedCount: number; totalCount: number; batchIndex: number; totalBatches: number }) => void;
    }) => {
      onProgress?.({ uploadedCount: 12, totalCount: 25, batchIndex: 2, totalBatches: 3 });
      return new Promise<Artifact[]>((resolve) => { finish = resolve; });
    });
    fireEvent.click(button('发送'));

    expect(await screen.findByText('正在上传附件 第 2/3 批 · 已上传 12/25')).toBeVisible();
    await act(async () => finish([artifact('spec.md', 11)]));
    await waitFor(() => expect(mutate).toHaveBeenCalledTimes(1));
    expect(mutate.mock.calls[0][0].contentMd).toContain('requirements/spec.md');
    expect(screen.queryByText(/正在上传附件 第 2\/3 批/)).toBeNull();
  });

  it('keeps uploaded mobile attachments on partial failure and retries only the remaining files', async () => {
    const { field } = setup();
    const picker = screen.getByTestId('comment-file-input');
    const first = new File(['a'], 'a.md', { type: 'text/markdown' });
    const second = new File(['b'], 'b.md', { type: 'text/markdown' });
    fireEvent.change(picker, { target: { files: [first, second] } });
    fireEvent.change(field, { target: { value: 'see attachments' } });
    upload.mockReset();
    upload.mockImplementationOnce(async ({ files, onBatchUploaded }: {
      files: File[];
      onBatchUploaded?: (uploaded: Artifact[]) => void;
    }) => {
      const uploaded = [artifact(files[0].name, 10)];
      onBatchUploaded?.(uploaded);
      throw new PartialDocumentUploadError<Artifact>({
        uploaded,
        totalCount: files.length,
        failedBatchIndex: 2,
        totalBatches: 2,
        cause: new Error('timeout'),
      });
    });
    upload.mockImplementationOnce(async ({ files }: { files: File[] }) =>
      files.map((file, index) => artifact(file.name, 20 + index)));

    fireEvent.click(button('发送'));
    await waitFor(() => expect(upload).toHaveBeenCalledTimes(1));
    expect(upload.mock.calls[0][0].files.map((file: File) => file.name)).toEqual(['a.md', 'b.md']);
    await waitFor(() => expect(button('移除附件 b.md')).toBeEnabled());
    expect(mutate).not.toHaveBeenCalled();
    expect(field).toHaveValue('see attachments');

    fireEvent.click(button('发送'));
    await waitFor(() => expect(upload).toHaveBeenCalledTimes(2));
    expect(upload.mock.calls[1][0].files.map((file: File) => file.name)).toEqual(['b.md']);
    await waitFor(() => expect(mutate).toHaveBeenCalledTimes(1));
    expect(mutate.mock.calls[0][0].contentMd).toBe(
      'see attachments\n\n` requirements/a.md `\n\n` requirements/b.md `',
    );
  });

  it('inserts and registers a shortcut mention on mobile without auto-sending', async () => {
    mentionCandidates.mockReturnValue([{
      userId: 10036,
      targetType: 'AGENT',
      name: '项目经理',
      role: 'AGENT',
      roleName: '开发小队成员',
      isAgent: true,
      online: true,
      agentKind: 'STANDARD',
    }]);
    const { field } = setup();

    fireEvent.click(button('@项目经理'));

    expect(field).toHaveValue('@项目经理 ');
    expect(mutate).not.toHaveBeenCalled();
    await waitFor(() => expect(field.selectionStart).toBe('@项目经理 '.length));

    fireEvent.click(button('发送'));
    expect(mutate.mock.calls[0][0]).toMatchObject({
      workitemId: '43',
      contentMd: '@项目经理',
      targetAgentIds: [10036],
    });
  });
});
