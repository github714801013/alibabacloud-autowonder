import { describe, it, expect, beforeEach, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Form, Modal, message } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { http, HttpResponse } from 'msw';
import { server } from '@/test/mocks/server';
import { useAuthStore } from '@/shared/auth/store';
import { i18n } from '@/shared/i18n';
import { ApiError } from '@/shared/types/common';
import type { Workitem } from '@/shared/types/workitem';
import { StartDeliveryModal } from './StartDeliveryModal';
import {
  readClarificationPrefill,
  readDeliveryPrefill,
  writeClarificationPrefill,
  writeDeliveryPrefill,
} from '../clarification/prefill';

const { mutateAsync } = vi.hoisted(() => ({ mutateAsync: vi.fn() }));

vi.mock('../hooks', () => ({
  useAssignWorkitem: () => ({ mutateAsync, isPending: false }),
}));

function renderModal(hasSdlc = false, workitemId: number | string = 10000) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <StartDeliveryModal
        open
        workitemId={workitemId}
        hasSdlc={hasSdlc}
        onClose={() => {}}
      />
    </QueryClientProvider>,
  );
}

describe('StartDeliveryModal', () => {
  beforeEach(() => {
    window.localStorage.clear();
    mutateAsync.mockReset();
    Modal.destroyAll();
  });

  it('keeps invalid delivery confirmation inline without assignment or closing', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    const close = vi.fn();
    render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}><StartDeliveryModal open workitemId={10000} onClose={close} /></QueryClientProvider>);
    await userEvent.click(screen.getByRole('button', { name: /启\s*动\s*交\s*付/ }));
    expect(await screen.findByText('请选择小队')).toBeInTheDocument();
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(mutateAsync).not.toHaveBeenCalled(); expect(close).not.toHaveBeenCalled();
  });

  it('loads squads instead of online agents and hides SDLC selection', async () => {
    const requestedAgentUrls: string[] = [];
    let squadsRequested = false;

    server.use(
      http.get('/api/squads', () => {
        squadsRequested = true;
        return HttpResponse.json({
          success: true,
          code: '0',
          message: '',
          traceId: null,
          data: { list: [{ id: 1, name: '交付小队', description: '', memberCount: 2, gmtCreate: '' }], total: 1, pageNum: 1, pageSize: 100 },
        });
      }),
      http.get('/api/agents', ({ request }) => {
        requestedAgentUrls.push(request.url);
        return HttpResponse.json({ success: true, code: '0', message: '', traceId: null, data: [] });
      }),
    );

    renderModal();

    expect(screen.queryByLabelText('SDLC 流程')).not.toBeInTheDocument();
    expect(await screen.findByLabelText('小队')).toBeInTheDocument();
    expect(screen.getByLabelText('首步执行 Agent')).toBeInTheDocument();
    await waitFor(() => expect(squadsRequested).toBe(true));
    expect(requestedAgentUrls.some((url) => url.includes('status=ONLINE'))).toBe(false);
  });

  it('prefills from delivery localStorage for a fresh delivery', async () => {
    writeDeliveryPrefill('10000', { squadId: 1, agentId: 77 });
    server.use(
      http.get('/api/squads', () =>
        HttpResponse.json({
          success: true,
          code: '0',
          message: '',
          traceId: null,
          data: { list: [{ id: 1, name: '交付小队', description: '', memberCount: 1, gmtCreate: '' }], total: 1, pageNum: 1, pageSize: 100 },
        }),
      ),
      http.get('/api/squads/:squadId/members', () =>
        HttpResponse.json({
          success: true,
          code: '0',
          message: '',
          traceId: null,
          data: [{ agentId: 77, agentName: 'Agent-77', roleCode: 'AW_FS_DEV' }],
        }),
      ),
    );

    renderModal(false, '10000');
    expect(await screen.findByText('交付小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
  });

  it('ignores clarification localStorage for a fresh delivery', async () => {
    writeClarificationPrefill('10000', { squadId: 1, agentId: 77 });
    server.use(
      http.get('/api/squads', () =>
        HttpResponse.json({
          success: true,
          code: '0',
          message: '',
          traceId: null,
          data: { list: [{ id: 1, name: '交付小队', description: '', memberCount: 1, gmtCreate: '' }], total: 1, pageNum: 1, pageSize: 100 },
        }),
      ),
      http.get('/api/squads/:squadId/members', () =>
        HttpResponse.json({
          success: true,
          code: '0',
          message: '',
          traceId: null,
          data: [{ agentId: 77, agentName: 'Agent-77', roleCode: 'AW_FS_DEV' }],
        }),
      ),
    );

    renderModal(false, '10000');
    expect(await screen.findByText('选择交付小队')).toBeInTheDocument();
    expect(screen.queryByText('交付小队')).not.toBeInTheDocument();
  });

  it('prefills the delivery memory when reassigning an existing delivery', async () => {
    writeDeliveryPrefill('10000', { squadId: 2, agentId: 88 });
    server.use(
      http.get('/api/squads', () =>
        HttpResponse.json({
          success: true,
          code: '0',
          message: '',
          traceId: null,
          data: { list: [{ id: 2, name: '本地小队', description: '', memberCount: 1, gmtCreate: '' }], total: 1, pageNum: 1, pageSize: 100 },
        }),
      ),
      http.get('/api/squads/:squadId/members', () =>
        HttpResponse.json({
          success: true,
          code: '0',
          message: '',
          traceId: null,
          data: [{ agentId: 88, agentName: 'Agent-88', roleCode: 'AW_FS_DEV' }],
        }),
      ),
    );

    renderModal(true, '10000');
    // 重新指派与首次交付共用同一条默认链，打开即按交付记忆预选。
    expect(await screen.findByText('本地小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-88 (AW_FS_DEV)')).toBeInTheDocument();
  });

  it('exposes an optional scheduled start time picker', async () => {
    server.use(
      http.get('/api/squads', () =>
        HttpResponse.json({
          success: true,
          code: '0',
          message: '',
          traceId: null,
          data: { list: [{ id: 1, name: '交付小队', description: '', memberCount: 1, gmtCreate: '' }], total: 1, pageNum: 1, pageSize: 100 },
        }),
      ),
    );

    renderModal();

    const field = await screen.findByLabelText('计划执行时间（可选）');
    expect(field).toBeInTheDocument();
    expect(screen.getByPlaceholderText('留空则立即执行')).toBeInTheDocument();
  });

  const squadHandlers = [
    http.get('/api/squads', () =>
      HttpResponse.json({
        success: true, code: '0', message: '', traceId: null,
        data: { list: [{ id: 1, name: 'AW交付组', description: '', memberCount: 1, gmtCreate: '' }], total: 1, pageNum: 1, pageSize: 100 },
      }),
    ),
    http.get('/api/squads/:squadId/members', () =>
      HttpResponse.json({
        success: true, code: '0', message: '', traceId: null,
        data: [{ agentId: 77, agentName: 'Agent-77', roleCode: 'AW_FS_DEV' }],
      }),
    ),
  ];

  async function pickSquadAndAgent() {
    await userEvent.click(screen.getByLabelText('小队'));
    await userEvent.click(await screen.findByText('AW交付组'));
    await userEvent.click(await screen.findByLabelText('首步执行 Agent'));
    await userEvent.click(await screen.findByText('Agent-77 (AW_FS_DEV)'));
  }

  it('delivers immediately without a scheduled time when left blank', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const success = vi.spyOn(message, 'success').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.success>,
    );
    server.use(...squadHandlers);
    const onClose = vi.fn();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <StartDeliveryModal open workitemId={10000} onClose={onClose} />
      </QueryClientProvider>,
    );
    await pickSquadAndAgent();

    await userEvent.click(screen.getByRole('button', { name: /启\s*动\s*交\s*付/ }));

    await waitFor(() => {
      expect(mutateAsync).toHaveBeenCalledWith(
        expect.objectContaining({ assigneeRef: 77, squadId: 1, scheduledStartAt: undefined }),
      );
    });
    expect(success).toHaveBeenCalledWith('已提交交付启动请求');
    expect(onClose).toHaveBeenCalled();
    success.mockRestore();
  });

  it('clears only the delivery memory after a successful start', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const success = vi.spyOn(message, 'success').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.success>,
    );
    server.use(...squadHandlers);
    writeDeliveryPrefill('10000', { squadId: 1, agentId: 77 });
    writeClarificationPrefill('10000', { squadId: 9, agentId: 42 });

    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <StartDeliveryModal open workitemId={10000} onClose={() => {}} />
      </QueryClientProvider>,
    );
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /启\s*动\s*交\s*付/ }));

    await waitFor(() => expect(mutateAsync).toHaveBeenCalled());
    expect(readDeliveryPrefill('10000')).toBeNull();
    expect(readClarificationPrefill('10000')).toMatchObject({ squadId: 9, agentId: 42 });
    success.mockRestore();
  });

  it('surfaces the backend error message when assignment fails', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockRejectedValue(new ApiError('10001', '参数不合法', 'trace'));
    const error = vi.spyOn(message, 'error').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.error>,
    );
    server.use(...squadHandlers);
    const onClose = vi.fn();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <StartDeliveryModal open workitemId={10000} onClose={onClose} />
      </QueryClientProvider>,
    );
    await pickSquadAndAgent();

    await userEvent.click(screen.getByRole('button', { name: /启\s*动\s*交\s*付/ }));

    await waitFor(() => expect(error).toHaveBeenCalledWith('参数不合法'));
    expect(onClose).not.toHaveBeenCalled();
    error.mockRestore();
  });

  it('shows a fallback message when the failure is not an ApiError', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockRejectedValue(new Error('boom'));
    const error = vi.spyOn(message, 'error').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.error>,
    );
    server.use(...squadHandlers);
    const onClose = vi.fn();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <StartDeliveryModal open workitemId={10000} onClose={onClose} />
      </QueryClientProvider>,
    );
    await pickSquadAndAgent();

    await userEvent.click(screen.getByRole('button', { name: /启\s*动\s*交\s*付/ }));

    await waitFor(() => expect(error).toHaveBeenCalledWith('启动交付失败，请稍后重试'));
    expect(onClose).not.toHaveBeenCalled();
    error.mockRestore();
  });

  it('excludes platform agents from first-step executor options', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    server.use(
      http.get('/api/squads', () =>
        HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: { list: [{ id: 1, name: 'AW交付组', description: '', memberCount: 2, gmtCreate: '' }], total: 1, pageNum: 1, pageSize: 100 },
        }),
      ),
      http.get('/api/squads/:squadId/members', () =>
        HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: [
            { agentId: 77, agentName: 'Agent-77', roleCode: 'AW_FS_DEV', agentKind: 'STANDARD' },
            { agentId: 9, agentName: 'Chief of Staff', roleCode: 'chief_of_staff', agentKind: 'PLATFORM' },
          ],
        }),
      ),
    );

    renderModal();

    await userEvent.click(await screen.findByLabelText('小队'));
    await userEvent.click(await screen.findByText('AW交付组'));
    await userEvent.click(await screen.findByLabelText('首步执行 Agent'));
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText(/Chief of Staff/)).not.toBeInTheDocument();
  });

  it('sends a restart token and restart-aware message when reassigning immediately', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const success = vi.spyOn(message, 'success').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.success>,
    );
    server.use(...squadHandlers);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <StartDeliveryModal open workitemId={10000} hasSdlc onClose={() => {}} />
      </QueryClientProvider>,
    );
    await pickSquadAndAgent();

    await userEvent.click(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ }));

    await waitFor(() => {
      expect(mutateAsync).toHaveBeenCalledWith(
        expect.objectContaining({
          assigneeRef: 77,
          squadId: 1,
          scheduledStartAt: undefined,
          restartToken: expect.any(String),
        }),
      );
    });
    expect(success).toHaveBeenCalledWith('已重新指派，正在重启交付');
    success.mockRestore();
  });

  it('announces a deferred restart when reassigning with a scheduled start time', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const success = vi.spyOn(message, 'success').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.success>,
    );
    server.use(...squadHandlers);
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <StartDeliveryModal open workitemId={10000} hasSdlc onClose={() => {}} />
      </QueryClientProvider>,
    );
    await pickSquadAndAgent();

    const tomorrow = new Date(Date.now() + 86_400_000);
    const pad = (n: number) => String(n).padStart(2, '0');
    const planned = `${tomorrow.getFullYear()}-${pad(tomorrow.getMonth() + 1)}-${pad(tomorrow.getDate())} 23:59:00`;
    const dateInput = screen.getByPlaceholderText('留空则立即执行');
    await userEvent.type(dateInput, planned);
    await userEvent.keyboard('{Enter}');

    await userEvent.click(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ }));

    await waitFor(() => {
      expect(mutateAsync).toHaveBeenCalledWith(
        expect.objectContaining({ scheduledStartAt: expect.any(String) }),
      );
    });
    expect(success).toHaveBeenCalledWith('已重新指派，将在计划时间重启交付');
    success.mockRestore();
  });

  function mockDeliveryDefaults(options: {
    space: { squadId: number | null; agentId: number | null; valid?: boolean };
    clarify?: { squadId: number | null; agentId: number | null };
    onMembersRequest?: () => void;
  }) {
    server.use(
      http.get('/api/workspaces/current/ai-defaults', () => HttpResponse.json({
        success: true, code: '0', message: '', traceId: null,
        data: {
          owner: false,
          clarify: {
            defaultSquadId: options.clarify?.squadId ?? null,
            defaultAgentId: options.clarify?.agentId ?? null,
            autoSendFirstPrompt: true,
            valid: true,
          },
          delivery: {
            defaultSquadId: options.space.squadId,
            defaultAgentId: options.space.agentId,
            valid: options.space.valid ?? true,
          },
        },
      })),
      http.get('/api/squads', () =>
        HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: {
            list: [
              { id: 1, name: '交付小队', description: '', memberCount: 2, gmtCreate: '' },
              { id: 2, name: '本地小队', description: '', memberCount: 1, gmtCreate: '' },
              { id: 9, name: '澄清小队', description: '', memberCount: 1, gmtCreate: '' },
            ],
            total: 3,
            pageNum: 1,
            pageSize: 100,
          },
        })),
      http.get('/api/squads/:squadId/members', ({ params }) => {
        options.onMembersRequest?.();
        const id = String(params.squadId);
        const members = id === '2'
          ? [
            { agentId: 88, agentName: 'Agent-88', roleCode: 'AW_FS_DEV', agentKind: 'STANDARD' },
            { agentId: 9, agentName: 'Chief of Staff', roleCode: 'chief_of_staff', agentKind: 'PLATFORM' },
          ]
          : id === '9'
            ? [{ agentId: 42, agentName: 'Agent-42', roleCode: 'AW_FS_DEV', agentKind: 'STANDARD' }]
            : [
              { agentId: 77, agentName: 'Agent-77', roleCode: 'AW_FS_DEV', agentKind: 'STANDARD' },
              { agentId: 9, agentName: 'Chief of Staff', roleCode: 'chief_of_staff', agentKind: 'PLATFORM' },
            ];
        return HttpResponse.json({ success: true, code: '0', message: '', traceId: null, data: members });
      }),
    );
  }

  it('prefills the delivery defaults independently from clarification defaults', async () => {
    mockDeliveryDefaults({
      space: { squadId: 1, agentId: 77 },
      clarify: { squadId: 9, agentId: 42 },
    });

    renderModal();

    expect(await screen.findByText('交付小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('澄清小队')).not.toBeInTheDocument();
  });

  it('applies the delivery default even when a clarification memory exists', async () => {
    writeClarificationPrefill('10000', { squadId: 9, agentId: 42 });
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal();

    expect(await screen.findByText('交付小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('澄清小队')).not.toBeInTheDocument();
  });

  it('uses the delivery memory before the delivery default', async () => {
    writeDeliveryPrefill('10000', { squadId: 2, agentId: 88 });
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal();

    expect(await screen.findByText('本地小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-88 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('交付小队')).not.toBeInTheDocument();
  });

  it('uses the local delivery override before the space delivery default', async () => {
    window.localStorage.setItem('aw:delivery-defaults:local', JSON.stringify({
      defaultSquadId: 2,
      defaultAgentId: 88,
    }));
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal();

    expect(await screen.findByText('本地小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-88 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('交付小队')).not.toBeInTheDocument();
  });

  it('skips a delivery default the server marked invalid without blocking the modal', async () => {
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 99, valid: false } });

    renderModal();

    expect(await screen.findByText('选择交付小队')).toBeInTheDocument();
    expect(screen.queryByText('交付小队')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /启\s*动\s*交\s*付/ })).toBeInTheDocument();
  });

  it('falls back to the space delivery default when the local pair is invalid', async () => {
    window.localStorage.setItem('aw:delivery-defaults:local', JSON.stringify({
      defaultSquadId: 2,
      defaultAgentId: 99,
    }));
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal();

    expect(await screen.findByText('交付小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('本地小队')).not.toBeInTheDocument();
  });

  it('ignores stale local delivery defaults for the space owner', async () => {
    window.localStorage.setItem('aw:delivery-defaults:local', JSON.stringify({
      defaultSquadId: 2,
      defaultAgentId: 88,
    }));
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });
    server.use(
      http.get('/api/workspaces/current/ai-defaults', () => HttpResponse.json({
        success: true, code: '0', message: '', traceId: null,
        data: {
          owner: true,
          clarify: {
            defaultSquadId: null, defaultAgentId: null, autoSendFirstPrompt: false, valid: true,
          },
          delivery: { defaultSquadId: 1, defaultAgentId: 77, valid: true },
        },
      })),
    );

    renderModal();

    expect(await screen.findByText('交付小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('本地小队')).not.toBeInTheDocument();
  });

  it('does not use clarification defaults when delivery defaults are unset', async () => {
    mockDeliveryDefaults({
      space: { squadId: null, agentId: null },
      clarify: { squadId: 1, agentId: 77 },
    });

    renderModal();

    expect(await screen.findByText('选择交付小队')).toBeInTheDocument();
    expect(screen.queryByText('交付小队')).not.toBeInTheDocument();
  });

  it('prefills the space delivery default when reassigning an existing delivery', async () => {
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal(true, '10000');

    expect(await screen.findByText('交付小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
  });

  it('prefers the local delivery default when reassigning an existing delivery', async () => {
    window.localStorage.setItem('aw:delivery-defaults:local', JSON.stringify({
      defaultSquadId: 2,
      defaultAgentId: 88,
    }));
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal(true, '10000');

    expect(await screen.findByText('本地小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-88 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('交付小队')).not.toBeInTheDocument();
  });

  it('keeps the delivery memory after a successful reassign', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const success = vi.spyOn(message, 'success').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.success>,
    );
    writeDeliveryPrefill('10000', { squadId: 2, agentId: 88 });
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal(true, '10000');
    expect(await screen.findByText('Agent-88 (AW_FS_DEV)')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ }));

    await waitFor(() => expect(mutateAsync).toHaveBeenCalled());
    expect(readDeliveryPrefill('10000')).toMatchObject({ squadId: 2, agentId: 88 });
    success.mockRestore();
  });

  it('falls back to the space delivery default when the reassign local pair is invalid', async () => {
    window.localStorage.setItem('aw:delivery-defaults:local', JSON.stringify({
      defaultSquadId: 2,
      defaultAgentId: 99,
    }));
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal(true, '10000');

    expect(await screen.findByText('交付小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('本地小队')).not.toBeInTheDocument();
  });

  it('keeps the reassign form empty when the space delivery default is invalid', async () => {
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 99, valid: false } });

    renderModal(true, '10000');

    expect(await screen.findByText('选择交付小队')).toBeInTheDocument();
    expect(screen.queryByText('交付小队')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ })).toBeInTheDocument();
  });

  it('keeps the delivery memory when a reassign fails', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockRejectedValue(new ApiError('10001', '参数不合法', 'trace'));
    const error = vi.spyOn(message, 'error').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.error>,
    );
    writeDeliveryPrefill('10000', { squadId: 2, agentId: 88 });
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal(true, '10000');
    expect(await screen.findByText('Agent-88 (AW_FS_DEV)')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ }));

    await waitFor(() => expect(mutateAsync).toHaveBeenCalled());
    expect(readDeliveryPrefill('10000')).toMatchObject({ squadId: 2, agentId: 88 });
    error.mockRestore();
  });

  it('keeps the delivery memory ahead of delivery defaults when reassigning', async () => {
    writeDeliveryPrefill('10000', { squadId: 2, agentId: 88 });
    window.localStorage.setItem('aw:delivery-defaults:local', JSON.stringify({
      defaultSquadId: 1,
      defaultAgentId: 77,
    }));
    let memberRequests = 0;
    mockDeliveryDefaults({
      space: { squadId: 1, agentId: 77 },
      onMembersRequest: () => { memberRequests += 1; },
    });

    renderModal(true, '10000');

    expect(await screen.findByText('本地小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-88 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('交付小队')).not.toBeInTheDocument();
    // 仅换绑提示按预选小队查询一次成员；命中记忆时不发起本地默认校验。
    await waitFor(() => expect(memberRequests).toBe(1));
  });

  it('falls back to the space default when the reassign local default is a platform agent', async () => {
    window.localStorage.setItem('aw:delivery-defaults:local', JSON.stringify({
      defaultSquadId: 2,
      defaultAgentId: 9,
    }));
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal(true, '10000');

    expect(await screen.findByText('交付小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('本地小队')).not.toBeInTheDocument();
  });

  it('falls back to the space default when the reassign local default is half configured', async () => {
    window.localStorage.setItem('aw:delivery-defaults:local', JSON.stringify({
      defaultSquadId: 2,
    }));
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal(true, '10000');

    expect(await screen.findByText('交付小队')).toBeInTheDocument();
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
    expect(screen.queryByText('本地小队')).not.toBeInTheDocument();
  });

  it('keeps the reassign form empty when the space default is half configured', async () => {
    mockDeliveryDefaults({ space: { squadId: 1, agentId: null } });

    renderModal(true, '10000');

    expect(await screen.findByText('选择交付小队')).toBeInTheDocument();
    expect(screen.queryByText('交付小队')).not.toBeInTheDocument();
  });

  it('keeps the delivery memory when a reassign is cancelled', async () => {
    writeDeliveryPrefill('10000', { squadId: 2, agentId: 88 });
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal(true, '10000');
    expect(await screen.findByText('Agent-88 (AW_FS_DEV)')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /取\s*消/ }));

    expect(readDeliveryPrefill('10000')).toMatchObject({ squadId: 2, agentId: 88 });
  });

  it('does not create a delivery memory when a reassign succeeds without one', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const success = vi.spyOn(message, 'success').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.success>,
    );
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal(true, '10000');
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ }));

    await waitFor(() => expect(mutateAsync).toHaveBeenCalled());
    expect(readDeliveryPrefill('10000')).toBeNull();
    success.mockRestore();
  });

  it('writes the user override into the delivery memory when reassigning', async () => {
    writeClarificationPrefill('10000', { squadId: 9, agentId: 42 });
    mockDeliveryDefaults({ space: { squadId: 1, agentId: 77 } });

    renderModal(true, '10000');
    expect(await screen.findByText('Agent-77 (AW_FS_DEV)')).toBeInTheDocument();

    await userEvent.click(screen.getByLabelText('小队'));
    await userEvent.click(await screen.findByText('本地小队'));
    await userEvent.click(screen.getByLabelText('首步执行 Agent'));
    await userEvent.click(await screen.findByText('Agent-88 (AW_FS_DEV)'));

    expect(readDeliveryPrefill('10000')).toMatchObject({ squadId: 2, agentId: 88 });
    expect(readClarificationPrefill('10000')).toMatchObject({ squadId: 9, agentId: 42 });
  });

  it('writes the picked pair into the delivery memory without touching clarification memory', async () => {
    writeClarificationPrefill('10000', { squadId: 9, agentId: 42 });
    server.use(...squadHandlers);

    renderModal();
    await pickSquadAndAgent();

    expect(readDeliveryPrefill('10000')).toMatchObject({ squadId: 1, agentId: 77 });
    expect(readClarificationPrefill('10000')).toMatchObject({ squadId: 9, agentId: 42 });
  });

  it('allocates a fresh restart token per modal session for explicit new rounds', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    server.use(...squadHandlers);
    const tokens: string[] = [];

    for (let session = 0; session < 2; session++) {
      // 每次会话从无交付记忆开始，避免上一次手动选择在重开时预填、影响下拉选择交互。
      window.localStorage.removeItem('aw:delivery-prefill:10000');
      const view = render(
        <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
          <StartDeliveryModal open workitemId={10000} hasSdlc onClose={() => {}} />
        </QueryClientProvider>,
      );
      await pickSquadAndAgent();
      await userEvent.click(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ }));
      await waitFor(() => expect(mutateAsync).toHaveBeenCalledTimes(session + 1));
      tokens.push(mutateAsync.mock.calls[session][0].restartToken);
      view.unmount();
    }

    expect(tokens[0]).toEqual(expect.any(String));
    expect(tokens[1]).not.toBe(tokens[0]);
  });

  const savedTarget = {
    assigneeType: 'AGENT' as const, assigneeRef: 77, assigneeDisplayName: 'Saved Agent',
    assigneeName: 'Saved Agent', sdlcId: 9, sdlcName: 'Saved Flow',
  };
  function approvalResponse(allowed: boolean, enabled = true, reason: string | null = allowed ? null : 'APPROVAL_MISSING') {
    return HttpResponse.json({ success: true, code: '0', data: {
      policy: null, round: null, classification: null, spec: null, grant: null,
      chief: { ready: true }, discussionKey: 'approval-key',
      executionPreflight: { enabled, allowed, reason, discussionKey: 'approval-key' },
    } });
  }
  function renderApprovalModal(currentWorkitem?: Pick<Workitem, 'assigneeType' | 'assigneeRef' | 'assigneeDisplayName' | 'assigneeName' | 'sdlcId' | 'sdlcName'>) {
    const review = vi.fn();
    const close = vi.fn();
    const view = render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <StartDeliveryModal open workitemId={10000} currentWorkitem={currentWorkitem} onClose={close} onReviewApproval={review} />
    </QueryClientProvider>);
    return { review, close, view };
  }

  it('saves a controlled target and opens approval without starting delivery', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    const saved: unknown[] = [];
    const info = vi.spyOn(message, 'info');
    server.use(...squadHandlers,
      http.get('/api/workitem-approval/overview', () => approvalResponse(false, true, 'CHIEF_NOT_READY')),
      http.put('/api/workitems/:id/execution-config', async ({ request }) => {
        saved.push(await request.json());
        return HttpResponse.json({ success: true, code: '0', data: { id: 10000, ...savedTarget } });
      }),
    );
    const { review, close } = renderApprovalModal();
    await screen.findByRole('button', { name: '保存配置并前往审批' });
    await pickSquadAndAgent();
    await userEvent.click(screen.getByRole('button', { name: '保存配置并前往审批' }));
    await waitFor(() => expect(review).toHaveBeenCalledWith(expect.stringContaining('approval-key')));
    expect(saved).toEqual([{ agentId: 77, squadId: 1 }]);
    expect(mutateAsync).not.toHaveBeenCalled();
    expect(close).toHaveBeenCalledOnce();
    expect(info).toHaveBeenCalledWith(expect.stringContaining('当前空间的 Chief 尚未就绪'));
    info.mockRestore();
  });

  it('preloads an approved saved target and performs one fresh preflight before starting', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    let reads = 0;
    let saves = 0;
    server.use(
      http.get('/api/workitem-approval/overview', () => { reads++; return approvalResponse(true); }),
      http.put('/api/workitems/:id/execution-config', () => { saves++; return HttpResponse.json({ success: true, data: savedTarget }); }),
    );
    const { close } = renderApprovalModal(savedTarget);
    await screen.findByRole('button', { name: '启动已批准交付' });
    expect(screen.getByText(/Saved Agent/)).toHaveTextContent('Saved Flow');
    expect(screen.queryByLabelText('小队')).not.toBeInTheDocument();
    const before = reads;
    await userEvent.click(screen.getByRole('button', { name: '启动已批准交付' }));
    await waitFor(() => expect(close).toHaveBeenCalledOnce());
    expect(mutateAsync).toHaveBeenCalledWith(expect.objectContaining({ assigneeRef: 77, sdlcId: 9 }));
    expect(reads - before).toBe(1);
    expect(saves).toBe(0);
  });

  it('honors a fresh revoked approval instead of starting from the displayed grant', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    let allowed = true;
    server.use(http.get('/api/workitem-approval/overview', () => approvalResponse(allowed)));
    const { review } = renderApprovalModal(savedTarget);
    await screen.findByRole('button', { name: '启动已批准交付' });
    allowed = false;
    await userEvent.click(screen.getByRole('button', { name: '启动已批准交付' }));
    await waitFor(() => expect(review).toHaveBeenCalled());
    expect(mutateAsync).not.toHaveBeenCalled();
  });

  it('never turns a review click into execution when the workspace disables approval', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    let enabled = true;
    server.use(http.get('/api/workitem-approval/overview', () => approvalResponse(!enabled, enabled)));
    const { review, close } = renderApprovalModal(savedTarget);
    await screen.findByRole('button', { name: '前往讨论审批' });
    enabled = false;
    await userEvent.click(screen.getByRole('button', { name: '前往讨论审批' }));
    await waitFor(() => expect(screen.getByRole('button', { name: /启\s*动\s*交\s*付/ })).toBeInTheDocument());
    expect(mutateAsync).not.toHaveBeenCalled();
    expect(review).not.toHaveBeenCalled();
    expect(close).not.toHaveBeenCalled();
  });

  function renderMobileApproval() {
    const review = vi.fn();
    const close = vi.fn();
    const view = render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <StartDeliveryModal mobile open workitemId={10000} onClose={close} onReviewApproval={review} />
    </QueryClientProvider>);
    return { review, close, view };
  }

  async function pickMobileTarget() {
    await screen.findByText('AW交付组');
    fireEvent.change(screen.getByLabelText('交付小队'), { target: { value: '1' } });
    await screen.findByText('Agent-77 (AW_FS_DEV)');
    fireEvent.change(screen.getByLabelText('首步执行 Agent'), { target: { value: '77' } });
    await waitFor(() => expect(screen.getByRole('button', { name: '启动交付' })).toBeEnabled());
  }

  it('routes a mobile delivery through the shared approval preflight and review', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    const saved: unknown[] = [];
    const info = vi.spyOn(message, 'info').mockImplementation(() => undefined as never);
    server.use(...squadHandlers,
      http.get('/api/workitem-approval/overview', () => approvalResponse(false, true, 'CHIEF_NOT_READY')),
      http.put('/api/workitems/:id/execution-config', async ({ request }) => {
        saved.push(await request.json());
        return HttpResponse.json({ success: true, code: '0', data: { id: 10000, ...savedTarget } });
      }),
    );
    const { review, close } = renderMobileApproval();
    await pickMobileTarget();
    fireEvent.click(screen.getByRole('button', { name: '启动交付' }));

    await waitFor(() => expect(review).toHaveBeenCalledWith(expect.stringContaining('approval-key')));
    expect(saved).toEqual([{ agentId: 77, squadId: 1 }]);
    expect(mutateAsync).not.toHaveBeenCalled();
    expect(close).toHaveBeenCalledOnce();
    info.mockRestore();
  });

  it('executes a mobile submission only after an approved preflight matches the saved target', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const info = vi.spyOn(message, 'info').mockImplementation(() => undefined as never);
    const success = vi.spyOn(message, 'success').mockImplementation(() => undefined as never);
    let saves = 0;
    server.use(...squadHandlers,
      http.get('/api/workitem-approval/overview', () => approvalResponse(true, true)),
      http.put('/api/workitems/:id/execution-config', () => {
        saves += 1;
        return HttpResponse.json({ success: true, code: '0', data: { id: 10000, ...savedTarget } });
      }),
    );
    const { close } = renderMobileApproval();
    await pickMobileTarget();
    fireEvent.click(screen.getByRole('button', { name: '启动交付' }));

    await waitFor(() => expect(info).toHaveBeenCalled());
    expect(mutateAsync).not.toHaveBeenCalled();
    expect(saves).toBe(1);
    expect(close).not.toHaveBeenCalled();

    await waitFor(() => expect(screen.getByRole('button', { name: '启动交付' })).toBeEnabled());
    fireEvent.click(screen.getByRole('button', { name: '启动交付' }));

    await waitFor(() => expect(mutateAsync).toHaveBeenCalledWith(expect.objectContaining({ assigneeRef: 77, squadId: 1 })));
    expect(saves).toBe(1);
    expect(close).toHaveBeenCalled();
    info.mockRestore();
    success.mockRestore();
  });

  it('shows fallback placeholders for an unnamed saved target', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    server.use(http.get('/api/workitem-approval/overview', () => approvalResponse(true, true)));
    const first = renderApprovalModal({ ...savedTarget, assigneeDisplayName: null });
    const firstAlert = await waitFor(() => {
      const alert = document.querySelector('.aw-start-delivery-saved-target');
      expect(alert).not.toBeNull();
      return alert!;
    });
    expect(firstAlert).toHaveTextContent('Saved Agent');
    first.view.unmount();

    renderApprovalModal({ ...savedTarget, assigneeDisplayName: null, assigneeName: null, sdlcName: null });
    const secondAlert = await waitFor(() => {
      const alert = document.querySelector('.aw-start-delivery-saved-target');
      expect(alert).not.toBeNull();
      return alert!;
    });
    expect(secondAlert).toHaveTextContent('—');
  });

  it('announces a scheduled start for an approved saved target', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const success = vi.spyOn(message, 'success').mockImplementation(() => undefined as never);
    server.use(http.get('/api/workitem-approval/overview', () => approvalResponse(true, true)));
    const { close } = renderApprovalModal(savedTarget);
    await screen.findByRole('button', { name: '启动已批准交付' });
    const tomorrow = new Date(Date.now() + 86_400_000);
    const pad = (n: number) => String(n).padStart(2, '0');
    const planned = `${tomorrow.getFullYear()}-${pad(tomorrow.getMonth() + 1)}-${pad(tomorrow.getDate())} 23:59:00`;
    await userEvent.type(screen.getByPlaceholderText('留空则立即执行'), planned);
    await userEvent.keyboard('{Enter}');
    await userEvent.click(screen.getByRole('button', { name: '启动已批准交付' }));

    await waitFor(() => expect(mutateAsync).toHaveBeenCalledWith(
      expect.objectContaining({ assigneeRef: 77, sdlcId: 9, scheduledStartAt: expect.any(String) }),
    ));
    expect(success).toHaveBeenCalledWith('已安排交付，执行时将再次核验批准');
    expect(close).toHaveBeenCalled();
    success.mockRestore();
  });

  it('saves configuration for review when the initial approval read failed', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    const saved: unknown[] = [];
    const info = vi.spyOn(message, 'info').mockImplementation(() => undefined as never);
    let reads = 0;
    server.use(...squadHandlers,
      http.get('/api/workitem-approval/overview', () => {
        reads += 1;
        return reads === 1
          ? new HttpResponse(null, { status: 500 })
          : approvalResponse(false, true, 'CHIEF_NOT_READY');
      }),
      http.put('/api/workitems/:id/execution-config', async ({ request }) => {
        saved.push(await request.json());
        return HttpResponse.json({ success: true, code: '0', data: { id: 10000, ...savedTarget } });
      }),
    );
    const { review, close } = renderApprovalModal();
    expect(await screen.findByText('无法确认当前执行审批状态，请重试')).toBeInTheDocument();
    await pickSquadAndAgent();
    await userEvent.click(screen.getByRole('button', { name: /启\s*动\s*交\s*付/ }));

    await waitFor(() => expect(review).toHaveBeenCalledWith(expect.stringContaining('approval-key')));
    expect(saved).toEqual([{ agentId: 77, squadId: 1 }]);
    expect(mutateAsync).not.toHaveBeenCalled();
    expect(close).toHaveBeenCalledOnce();
    info.mockRestore();
  });

  it('navigates to the discussion when no in-app review callback is provided', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    const info = vi.spyOn(message, 'info').mockImplementation(() => undefined as never);
    const originalLocation = window.location;
    const assign = vi.fn();
    Object.defineProperty(window, 'location', {
      configurable: true,
      value: {
        href: originalLocation.href, origin: originalLocation.origin, pathname: originalLocation.pathname,
        search: originalLocation.search, hash: originalLocation.hash, assign,
      },
    });
    try {
      server.use(...squadHandlers,
        http.get('/api/workitem-approval/overview', () => approvalResponse(false, true, 'CHIEF_NOT_READY')),
        http.put('/api/workitems/:id/execution-config', () => HttpResponse.json({
          success: true, code: '0', data: { id: 10000, ...savedTarget },
        })),
      );
      const close = vi.fn();
      render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <StartDeliveryModal open workitemId={10000} onClose={close} />
      </QueryClientProvider>);
      await pickSquadAndAgent();
      await userEvent.click(await screen.findByRole('button', { name: '保存配置并前往审批' }));

      await waitFor(() => expect(assign).toHaveBeenCalledWith(expect.stringContaining('approval-key')));
      expect(mutateAsync).not.toHaveBeenCalled();
      expect(close).toHaveBeenCalledOnce();
    } finally {
      Object.defineProperty(window, 'location', { configurable: true, value: originalLocation });
      info.mockRestore();
    }
  });

  it('keeps a desktop execution from starting when the grant is revoked during the request', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    const error = vi.spyOn(message, 'error').mockImplementation(() => undefined as never);
    mutateAsync.mockRejectedValueOnce(new Error('revoked'));
    let reads = 0;
    server.use(http.get('/api/workitem-approval/overview', () => {
      reads += 1;
      return reads <= 2 ? approvalResponse(true, true) : approvalResponse(false, true, 'APPROVAL_STALE');
    }));
    const { close } = renderApprovalModal(savedTarget);
    await screen.findByRole('button', { name: '启动已批准交付' });
    await userEvent.click(screen.getByRole('button', { name: '启动已批准交付' }));

    await waitFor(() => expect(mutateAsync).toHaveBeenCalled());
    expect(await screen.findByText(/当前执行范围尚未获批/)).toBeInTheDocument();
    expect(error).not.toHaveBeenCalled();
    expect(close).not.toHaveBeenCalled();
    error.mockRestore();
  });

  it('warns without a sheet error when a mobile execution loses its approval grant', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    const info = vi.spyOn(message, 'info').mockImplementation(() => undefined as never);
    mutateAsync.mockRejectedValueOnce(new Error('revoked'));
    let reads = 0;
    server.use(...squadHandlers,
      http.get('/api/workitem-approval/overview', () => {
        reads += 1;
        return reads <= 3 ? approvalResponse(true, true) : approvalResponse(false, true, 'APPROVAL_STALE');
      }),
      http.put('/api/workitems/:id/execution-config', () => HttpResponse.json({
        success: true, code: '0', data: { id: 10000, ...savedTarget },
      })),
    );
    const { close } = renderMobileApproval();
    await pickMobileTarget();
    fireEvent.click(screen.getByRole('button', { name: '启动交付' }));
    await waitFor(() => expect(info).toHaveBeenCalled());
    await waitFor(() => expect(screen.getByRole('button', { name: '启动交付' })).toBeEnabled());
    fireEvent.click(screen.getByRole('button', { name: '启动交付' }));

    await waitFor(() => expect(mutateAsync).toHaveBeenCalled());
    expect(await screen.findByText(/当前执行范围尚未获批/)).toBeInTheDocument();
    expect(close).not.toHaveBeenCalled();
    info.mockRestore();
  });

  const sdlcSquadHandlers = [
    http.get('/api/squads', () =>
      HttpResponse.json({
        success: true, code: '0', message: '', traceId: null,
        data: { list: [{ id: 1, name: 'AW交付组', description: '', memberCount: 2, gmtCreate: '' }], total: 1, pageNum: 1, pageSize: 100 },
      }),
    ),
    http.get('/api/squads/:squadId/members', () =>
      HttpResponse.json({
        success: true, code: '0', message: '', traceId: null,
        data: [
          { agentId: 77, agentName: 'Agent-77', roleCode: 'AW_FS_DEV', sdlcId: 30004, sdlcName: '标准普通开发' },
          { agentId: 88, agentName: 'Agent-88', roleCode: 'AW_FS_DEV', sdlcId: 30003, sdlcName: '需求澄清流程' },
        ],
      }),
    ),
  ];

  function renderReassign(close = () => {}) {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    return render(
      <QueryClientProvider client={queryClient}>
        <StartDeliveryModal
          open
          workitemId={10000}
          hasSdlc
          currentAgentId={88}
          currentSdlcId={30003}
          onClose={close}
        />
      </QueryClientProvider>,
    );
  }

  it('shows the switch hint immediately from the reassign prefill', async () => {
    writeDeliveryPrefill('10000', { squadId: 1, agentId: 77 });
    server.use(...sdlcSquadHandlers);
    renderReassign();

    // 预填 Agent-77（标准普通开发）与当前流程 30003 不同，无需用户再操作即提示。
    expect(await screen.findByText('将切换到「标准普通开发」并从首步重新开始交付')).toBeInTheDocument();
  });

  it('shows the target flow and first-step restart hint for another agent', async () => {
    server.use(...sdlcSquadHandlers);
    renderReassign();
    await pickSquadAndAgent();

    expect(await screen.findByText('将切换到「标准普通开发」并从首步重新开始交付')).toBeInTheDocument();
    expect(screen.queryByLabelText('SDLC 流程')).not.toBeInTheDocument();
  });

  it('localizes the switch hint without remounting the modal', async () => {
    server.use(...sdlcSquadHandlers);
    renderReassign();
    await pickSquadAndAgent();

    await act(async () => { await i18n.changeLanguage('en-US'); });
    try {
      expect(await screen.findByText('Switches to "标准普通开发" and restarts delivery from its first step')).toBeInTheDocument();
    } finally {
      await act(async () => { await i18n.changeLanguage('zh-CN'); });
    }
  });

  it('requires confirmation before switching to a different flow', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const success = vi.spyOn(message, 'success').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.success>,
    );
    server.use(...sdlcSquadHandlers);
    renderReassign();
    await pickSquadAndAgent();
    expect(await screen.findByText('将切换到「标准普通开发」并从首步重新开始交付')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ }));
    const confirmTitle = (await screen.findAllByText('切换交付流程？'))[0];
    const confirmDialog = confirmTitle.closest('.ant-modal') as HTMLElement;
    await userEvent.click(within(confirmDialog).getByRole('button', { name: /^取\s*消$/ }));
    await waitFor(() => expect(screen.queryAllByText('切换交付流程？')).toHaveLength(0));
    expect(mutateAsync).not.toHaveBeenCalled();

    await userEvent.click(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ }));
    await screen.findAllByText('切换交付流程？');
    await userEvent.click(screen.getByRole('button', { name: /确\s*认\s*切\s*换/ }));

    await waitFor(() => expect(mutateAsync).toHaveBeenCalledTimes(1));
    const body = mutateAsync.mock.calls[0][0];
    expect(body).toMatchObject({ assigneeRef: 77, squadId: 1 });
    expect(body).not.toHaveProperty('sdlcId');
    success.mockRestore();
  });

  it('reports the new flow in the success message after a switch', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const success = vi.spyOn(message, 'success').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.success>,
    );
    server.use(...sdlcSquadHandlers);
    renderReassign();
    await pickSquadAndAgent();

    await userEvent.click(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ }));
    await screen.findAllByText('切换交付流程？');
    await userEvent.click(screen.getByRole('button', { name: /确\s*认\s*切\s*换/ }));

    await waitFor(() => expect(success).toHaveBeenCalledWith('已重新指派，正在按新流程重启交付'));
    success.mockRestore();
  });

  it('treats the same agent as an unchanged flow without confirmation', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    const success = vi.spyOn(message, 'success').mockImplementation(
      () => undefined as unknown as ReturnType<typeof message.success>,
    );
    server.use(...sdlcSquadHandlers);
    renderReassign();
    await userEvent.click(screen.getByLabelText('小队'));
    await userEvent.click(await screen.findByText('AW交付组'));
    await userEvent.click(await screen.findByLabelText('首步执行 Agent'));
    await userEvent.click(await screen.findByText('Agent-88 (AW_FS_DEV)'));

    expect(await screen.findByText('同一数字人，流程不变')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /重\s*新\s*指\s*派/ }));

    await waitFor(() => expect(mutateAsync).toHaveBeenCalledTimes(1));
    expect(screen.queryAllByText('切换交付流程？')).toHaveLength(0);
    success.mockRestore();
  });

  it('explains the default-flow fallback when the selected member has no flow', async () => {
    server.use(
      http.get('/api/squads', () =>
        HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: { list: [{ id: 1, name: 'AW交付组', description: '', memberCount: 1, gmtCreate: '' }], total: 1, pageNum: 1, pageSize: 100 },
        }),
      ),
      http.get('/api/squads/:squadId/members', () =>
        HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: [{ agentId: 77, agentName: 'Agent-77', roleCode: 'AW_FS_DEV' }],
        }),
      ),
    );
    renderReassign();
    await pickSquadAndAgent();

    expect(await screen.findByText('目标数字人未配置交付流程，将按平台默认流程处理；无默认流程时沿用当前流程')).toBeInTheDocument();
    expect(screen.queryByText(/将切换到/)).not.toBeInTheDocument();
  });

  it('does not show reassign hints for a first delivery', async () => {
    server.use(...sdlcSquadHandlers);
    renderModal();
    await pickSquadAndAgent();

    expect(screen.queryByText(/将切换到/)).not.toBeInTheDocument();
    expect(screen.queryByText('同一数字人，流程不变')).not.toBeInTheDocument();
  });

  it('keeps submission working without a flow name when members fail to load', async () => {
    useAuthStore.getState().setCurrentWorkspace({ id: 1, name: 'O', description: '' }, 'READ_WRITE');
    mutateAsync.mockResolvedValue({ id: 10000 });
    let memberRequests = 0;
    server.use(
      http.get('/api/squads', () =>
        HttpResponse.json({
          success: true, code: '0', message: '', traceId: null,
          data: { list: [{ id: 1, name: 'AW交付组', description: '', memberCount: 1, gmtCreate: '' }], total: 1, pageNum: 1, pageSize: 100 },
        }),
      ),
      http.get('/api/squads/:squadId/members', () => {
        memberRequests += 1;
        return HttpResponse.json({ success: false, code: '50000', message: 'boom', traceId: null, data: null }, { status: 500 });
      }),
    );
    const useForm = Form.useForm;
    let form: ReturnType<typeof Form.useForm>[0];
    const formSpy = vi.spyOn(Form, 'useForm').mockImplementation((instance) => {
      const result = useForm(instance);
      form = result[0];
      return result;
    });
    renderReassign();

    await screen.findByLabelText('小队');
    await act(async () => { form!.setFieldsValue({ squadId: 1, agentId: 77 }); });
    await waitFor(() => expect(memberRequests).toBe(1));
    expect(screen.queryByText(/将切换到/)).not.toBeInTheDocument();
    const submit = screen.getByRole('button', { name: /重\s*新\s*指\s*派/ });
    expect(submit).toBeEnabled();

    await userEvent.click(submit);

    await waitFor(() => expect(mutateAsync).toHaveBeenCalledWith(
      expect.objectContaining({ assigneeRef: 77, squadId: 1 }),
    ));
    formSpy.mockRestore();
  });
});
