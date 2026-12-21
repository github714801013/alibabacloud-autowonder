import { act, renderHook } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useDeliveryProgress } from './hooks';

vi.mock('./api', () => ({
  getDeliveryProgress: vi.fn(async () => ({ agents: [], executions: [] })),
  getDeliveryProgressSummary: vi.fn(async () => ({ revision: null, active: false, closed: false })),
}));
import { getDeliveryProgress, getDeliveryProgressSummary } from './api';

afterEach(() => { vi.useRealTimers(); vi.clearAllMocks(); });

it('keeps the same progress reference when a poll returns identical content', async () => {
  vi.useFakeTimers();
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const wrapper = ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>;
  const { result, unmount } = renderHook(() => useDeliveryProgress('42', 'IN_PROGRESS'), { wrapper });
  await act(async () => { await vi.advanceTimersByTimeAsync(1); });
  const first = result.current.data;
  expect(first).toBeDefined();
  await act(async () => { await result.current.refetch(); });
  expect(result.current.data).toBe(first);
  unmount(); client.clear();
});

describe('delivery progress polling', () => {
  it.each([
    ['IN_PROGRESS', [], 5000],
    ['DONE', [{ dispatchId: 1, status: 'RUNNING' }], 5000],
    ['DONE', [{ dispatchId: 1, status: 'SUCCEEDED' }], 30000],
  ] as const)('polls %s with executions %j after %i ms', async (status, executions, interval) => {
    vi.useFakeTimers();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    client.setQueryData(['workitem', '42', 'delivery-progress'], { agents: [], executions });
    const wrapper = ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>;
    const { unmount } = renderHook(() => useDeliveryProgress('42', status), { wrapper });
    await act(async () => { await vi.advanceTimersByTimeAsync(1); });
    const initialCalls = vi.mocked(getDeliveryProgress).mock.calls.length;
    act(() => client.setQueryData(['workitem', '42', 'delivery-progress'], { agents: [], executions }));
    await act(async () => { await vi.advanceTimersByTimeAsync(interval - 1); });
    expect(getDeliveryProgress).toHaveBeenCalledTimes(initialCalls);
    await act(async () => { await vi.advanceTimersByTimeAsync(1); });
    expect(getDeliveryProgress).toHaveBeenCalledTimes(initialCalls + 1);
    unmount(); client.clear();
  });
});

it('surfaces 503 immediately, backs off polling, and recovers on explicit retry', async () => {
  vi.useFakeTimers();
  vi.mocked(getDeliveryProgress).mockRejectedValueOnce(new Error('503'));
  const client = new QueryClient();
  const wrapper = ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>;
  const { result, unmount } = renderHook(() => useDeliveryProgress('42', 'IN_PROGRESS'), { wrapper });
  await act(async () => { await vi.advanceTimersByTimeAsync(1); });
  expect(result.current.isError).toBe(true);
  expect(result.current.isLoading).toBe(false);
  await act(async () => { await vi.advanceTimersByTimeAsync(29000); });
  expect(getDeliveryProgress).toHaveBeenCalledTimes(1);
  await act(async () => { await result.current.refetch(); await vi.advanceTimersByTimeAsync(1); });
  expect(result.current.isSuccess).toBe(true);
  expect(getDeliveryProgress).toHaveBeenCalledTimes(2);
  unmount(); client.clear();
});

describe('delivery progress summary channel', () => {
  const progressKey = ['workitem', '42', 'delivery-progress'] as const;

  function renderProgress(executions: unknown[], statusCategory: string) {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    client.setQueryData(progressKey, { agents: [], executions });
    const wrapper = ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>;
    const view = renderHook(() => useDeliveryProgress('42', statusCategory), { wrapper });
    return { client, ...view };
  }

  it('refreshes the full payload when the revision changes', async () => {
    vi.useFakeTimers();
    vi.mocked(getDeliveryProgressSummary).mockResolvedValue({ revision: 'r1', active: true });
    const { client, unmount } = renderProgress([{ dispatchId: 1, status: 'RUNNING' }], 'IN_PROGRESS');
    await act(async () => { await vi.advanceTimersByTimeAsync(1); });
    expect(getDeliveryProgressSummary).toHaveBeenCalledTimes(1);
    expect(getDeliveryProgress).toHaveBeenCalledTimes(1);

    await act(async () => { await vi.advanceTimersByTimeAsync(5000); });
    expect(getDeliveryProgressSummary).toHaveBeenCalledTimes(2);
    expect(getDeliveryProgress).toHaveBeenCalledTimes(1);

    vi.mocked(getDeliveryProgressSummary).mockResolvedValue({ revision: 'r2', active: true });
    await act(async () => { await vi.advanceTimersByTimeAsync(5000); });
    expect(getDeliveryProgressSummary).toHaveBeenCalledTimes(3);
    expect(getDeliveryProgress).toHaveBeenCalledTimes(2);

    unmount(); client.clear();
  });

  it.each([
    ['an active execution', true, 'DONE', 5000],
    ['an idle delivery', false, 'DONE', 30000],
    ['an in-progress workitem', false, 'IN_PROGRESS', 5000],
  ] as const)('polls the summary at the expected cadence for %s', async (_label, active, statusCategory, interval) => {
    vi.useFakeTimers();
    vi.mocked(getDeliveryProgressSummary).mockResolvedValue({ revision: 'r1', active });
    const { client, unmount } = renderProgress([], statusCategory);
    await act(async () => { await vi.advanceTimersByTimeAsync(1); });
    const initialCalls = vi.mocked(getDeliveryProgressSummary).mock.calls.length;

    await act(async () => { await vi.advanceTimersByTimeAsync(interval); });
    expect(getDeliveryProgressSummary).toHaveBeenCalledTimes(initialCalls + 1);

    unmount(); client.clear();
  });

  it('keeps a bounded 30s full refresh while an execution is active', async () => {
    vi.useFakeTimers();
    vi.mocked(getDeliveryProgressSummary).mockResolvedValue({ revision: 'r1', active: true });
    const { client, unmount } = renderProgress([{ dispatchId: 1, status: 'RUNNING' }], 'IN_PROGRESS');
    await act(async () => { await vi.advanceTimersByTimeAsync(1); });
    expect(getDeliveryProgress).toHaveBeenCalledTimes(1);

    // 耗时由服务端按请求时刻计算、用量随执行写入，active 时必须周期性重算整单。
    await act(async () => { await vi.advanceTimersByTimeAsync(30000); });
    expect(getDeliveryProgress).toHaveBeenCalledTimes(2);

    unmount(); client.clear();
  });

  it('stops the full refresh while the summary reports an idle delivery', async () => {
    vi.useFakeTimers();
    vi.mocked(getDeliveryProgressSummary).mockResolvedValue({ revision: 'r1', active: false });
    const { client, unmount } = renderProgress([], 'DONE');
    await act(async () => { await vi.advanceTimersByTimeAsync(1); });
    expect(getDeliveryProgress).toHaveBeenCalledTimes(1);

    await act(async () => { await vi.advanceTimersByTimeAsync(60000); });
    expect(getDeliveryProgress).toHaveBeenCalledTimes(1);

    unmount(); client.clear();
  });

  it('falls back to the legacy full cadence when the summary fails after a success', async () => {
    vi.useFakeTimers();
    vi.mocked(getDeliveryProgressSummary).mockResolvedValue({ revision: 'r1', active: false });
    const { client, unmount } = renderProgress([], 'IN_PROGRESS');
    await act(async () => { await vi.advanceTimersByTimeAsync(1); });
    expect(getDeliveryProgress).toHaveBeenCalledTimes(1);
    expect(getDeliveryProgressSummary).toHaveBeenCalledTimes(1);

    vi.mocked(getDeliveryProgressSummary).mockRejectedValue(new Error('500'));
    await act(async () => { await vi.advanceTimersByTimeAsync(5000); });
    expect(getDeliveryProgressSummary).toHaveBeenCalledTimes(2);

    // warm cache 仍保留 revision，但摘要已失败，全量必须退回 legacy 5s 节奏。
    await act(async () => { await vi.advanceTimersByTimeAsync(5000); });
    expect(getDeliveryProgress).toHaveBeenCalledTimes(2);

    unmount(); client.clear();
  });

  it('re-baselines the revision when the workitem changes', async () => {
    vi.useFakeTimers();
    vi.mocked(getDeliveryProgressSummary).mockImplementation(async (id: number | string) => ({ revision: `r-${id}`, active: true }));
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const wrapper = ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>;
    const { rerender, unmount } = renderHook(
      ({ id }: { id: string }) => useDeliveryProgress(id, 'IN_PROGRESS'),
      { wrapper, initialProps: { id: '42' } },
    );
    await act(async () => { await vi.advanceTimersByTimeAsync(1); });
    expect(getDeliveryProgressSummary).toHaveBeenLastCalledWith('42');

    rerender({ id: '43' });
    await act(async () => { await vi.advanceTimersByTimeAsync(1); });
    expect(getDeliveryProgressSummary).toHaveBeenLastCalledWith('43');
    await act(async () => { await vi.advanceTimersByTimeAsync(5000); });
    expect(getDeliveryProgressSummary).toHaveBeenLastCalledWith('43');

    unmount(); client.clear();
  });

  it('backs the summary channel off to 30s when it fails', async () => {
    vi.useFakeTimers();
    vi.mocked(getDeliveryProgressSummary).mockRejectedValue(new Error('404'));
    const { client, unmount } = renderProgress([], 'DONE');
    await act(async () => { await vi.advanceTimersByTimeAsync(1); });
    expect(getDeliveryProgressSummary).toHaveBeenCalledTimes(1);

    await act(async () => { await vi.advanceTimersByTimeAsync(29000); });
    expect(getDeliveryProgressSummary).toHaveBeenCalledTimes(1);
    await act(async () => { await vi.advanceTimersByTimeAsync(1000); });
    expect(getDeliveryProgressSummary).toHaveBeenCalledTimes(2);

    unmount(); client.clear();
  });
});
