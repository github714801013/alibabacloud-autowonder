import { transitionWarningText } from './runtimeLabels';
import { message } from 'antd';
import { i18n } from '@/shared/i18n';
import { keepPreviousData, useInfiniteQuery, useQuery, useQueries, useMutation, useQueryClient } from '@tanstack/react-query';
import { useMemo, useEffect, useRef } from 'react';
import { isNotFoundError } from '@/shared/api/errors';
import * as api from './api';
import { isTerminalInteractionExecution } from './interactionExecution';
import { showExecutionApprovalRequired, withExecutionApproval } from './executionApproval';
import {
  PartialDocumentUploadError,
  uploadDocumentsInBatches,
  type DocumentUploadProgress,
} from '@/shared/lib/documentUpload';
import type { WorkitemQuery, WorkitemStatusCategory, RecycledWorkitemQuery } from './api';
import type { Artifact, DeliveryProgress, DeliveryProgressSummary, Workitem } from '@/shared/types/workitem';

export function useWorkitemList(query: WorkitemQuery, options?: { enabled?: boolean }) {
  return useQuery({
    queryKey: ['workitems', query],
    queryFn: () => api.listWorkitems(query),
    enabled: options?.enabled ?? true,
  });
}

/** 看板每列的服务端查询结果：total 是该状态的真实总数，与当前加载条数无关。 */
export interface WorkitemKanbanColumnResult {
  key: WorkitemStatusCategory;
  items: Workitem[];
  total: number;
  isLoading: boolean;
  hasMore: boolean;
}

/**
 * 看板按状态列分别向服务端查询：每列自己带 statusCategory 过滤，
 * 因此列内容只取决于该状态下的工单，不会随「全量列表的页码」变化。
 */
export function useWorkitemKanbanColumns(
  base: Omit<WorkitemQuery, 'page' | 'size' | 'statusCategory'>,
  columnKeys: WorkitemStatusCategory[],
  columnSizes: Record<string, number>,
  defaultSize: number,
  enabled: boolean,
): WorkitemKanbanColumnResult[] {
  const results = useQueries({
    queries: columnKeys.map((key) => {
      const query: WorkitemQuery = {
        ...base,
        statusCategory: key,
        page: 1,
        size: columnSizes[key] ?? defaultSize,
      };
      return {
        queryKey: ['workitems', query],
        queryFn: () => api.listWorkitems(query),
        enabled,
        refetchInterval: 5000,
      };
    }),
  });

  return columnKeys.map((key, index) => {
    const result = results[index];
    const items = result?.data?.list ?? [];
    const total = result?.data?.total ?? 0;
    return {
      key,
      items,
      total,
      isLoading: !!result?.isLoading,
      hasMore: items.length > 0 && items.length < total,
    };
  });
}

export function useWorkitem(id: number | string) {
  return useQuery({
    queryKey: ['workitem', id],
    queryFn: () => api.getWorkitem(id),
    enabled: !!id,
    // 后台交付会推进业务状态和负责人，详情自己必须收敛：30s 慢轮询对齐进度周期，查询出错时退避到 60s；资源已不存在则停止轮询
    refetchInterval: (query) => (isNotFoundError(query.state.error) ? false : query.state.status === 'error' ? 60_000 : 30_000),
  });
}

export function useTimeline(workitemId: number | string) {
  return useQuery({
    queryKey: ['workitem', workitemId, 'timeline'],
    queryFn: () => api.getTimeline(workitemId),
    enabled: !!workitemId,
  });
}

export function useComments(workitemId: number | string) {
  return useQuery({
    queryKey: ['workitem', workitemId, 'comments'],
    queryFn: () => api.getComments(workitemId),
    enabled: !!workitemId,
  });
}

export function useCreateWorkitem() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: api.createWorkitem,
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['workitems'] }),
  });
}

export function useAddComment() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ workitemId, contentMd, targetAgentIds = [], targetHumanIds = [] }: {
      workitemId: number | string; contentMd: string; targetAgentIds?: number[]; targetHumanIds?: number[];
    }) => api.addComment(workitemId, contentMd, targetAgentIds, targetHumanIds),
    onSuccess: (_data, variables) => {
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.workitemId, 'comments'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.workitemId, 'unified-timeline'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.workitemId, 'participants'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.workitemId, 'delivery-progress'] });
    },
  });
}

export function useAssignWorkitem() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, assigneeType = 'AGENT', assigneeRef, sdlcId, squadId, scheduledStartAt, restartToken }: {
      id: number | string;
      assigneeType?: 'AGENT' | 'HUMAN';
      assigneeRef: number;
      sdlcId?: number;
      squadId?: number;
      scheduledStartAt?: string;
      restartToken?: string;
    }) => api.assignWorkitem(id, assigneeType, assigneeRef, sdlcId, squadId, scheduledStartAt, restartToken),
    onSuccess: (_data, variables) => {
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id, 'delivery-progress'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id, 'participants'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id, 'unified-timeline'] });
      queryClient.invalidateQueries({ queryKey: ['workitems'] });
    },
  });
}

function invalidateWorkitemCaches(queryClient: ReturnType<typeof useQueryClient>, id: number | string) {
  queryClient.invalidateQueries({ queryKey: ['workitem', id] });
  queryClient.invalidateQueries({ queryKey: ['workitem', id, 'delivery-progress'] });
  queryClient.invalidateQueries({ queryKey: ['workitem', id, 'unified-timeline'] });
  queryClient.invalidateQueries({ queryKey: ['workitems'] });
}

export function useUpdateScheduledStart(workitemId: number | string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (params: { scheduledStartAt?: string | null; executeNow?: boolean }) =>
      params.executeNow ? withExecutionApproval(workitemId, () => api.updateScheduledStart(workitemId, params))
        : api.updateScheduledStart(workitemId, params),
    onSuccess: (_data, variables) => {
      message.success(variables.executeNow ? i18n.t('workitem:messages.executedNow') : variables.scheduledStartAt ? i18n.t('workitem:messages.scheduledUpdated') : i18n.t('workitem:messages.scheduledCancelled'));
      invalidateWorkitemCaches(queryClient, workitemId);
    },
    onError: (error: Error) => {
      if (!showExecutionApprovalRequired(error)) message.error(error.message);
    },
  });
}

export function useWorkitemTagOptions() {
  return useQuery({
    queryKey: ['workitem-tag-options'],
    queryFn: api.listWorkitemTagOptions,
    staleTime: 60_000,
  });
}

export function useUpdateWorkitemTags(workitemId: number | string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ tags }: { tags: string[] }) => api.updateWorkitemTags(workitemId, tags),
    onSuccess: () => {
      message.success(i18n.t('workitem:messages.tagsUpdated'));
      queryClient.invalidateQueries({ queryKey: ['workitem', workitemId] });
      queryClient.invalidateQueries({ queryKey: ['workitems'] });
      queryClient.invalidateQueries({ queryKey: ['workitem-tag-options'] });
    },
  });
}

export function useUpdateWorkitemContent() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, title, contentMd }: { id: number | string; title: string; contentMd: string }) =>
      api.updateWorkitemContent(id, title, contentMd),
    onSuccess: (data, variables) => {
      message.success(i18n.t('workitem:messages.contentSaved'));
      queryClient.setQueryData(['workitem', variables.id], data);
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id, 'unified-timeline'] });
      queryClient.invalidateQueries({ queryKey: ['workitems'] });
    },
  });
}

export function useDeleteWorkitem() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id }: { id: number | string }) => api.deleteWorkitem(id),
    onSuccess: () => {
      message.success(i18n.t('workitem:messages.deleted'));
      queryClient.invalidateQueries({ queryKey: ['workitems'] });
      queryClient.invalidateQueries({ queryKey: ['workitems-recycled'] });
    },
    onError: (error: Error) => {
      message.error(error.message || i18n.t('workitem:messages.deleteFailed'));
    },
  });
}

export function useRecycledWorkitemList(query: RecycledWorkitemQuery, options?: { enabled?: boolean }) {
  return useQuery({
    queryKey: ['workitems-recycled', query],
    queryFn: () => api.listRecycledWorkitems(query),
    enabled: options?.enabled ?? true,
  });
}

export function useRestoreWorkitem() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id }: { id: number | string }) => api.restoreWorkitem(id),
    onSuccess: () => {
      message.success(i18n.t('workitem:messages.restored'));
      queryClient.invalidateQueries({ queryKey: ['workitems-recycled'] });
      queryClient.invalidateQueries({ queryKey: ['workitems'] });
    },
    onError: (error: Error) => {
      message.error(error.message || i18n.t('workitem:messages.restoreFailed'));
    },
  });
}

export function useTransitionWorkitem() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, toNodeId, expected }: {
      id: number | string;
      toNodeId: number;
      expected?: { fromNodeId?: number | string; expectedVersion?: number; reason?: string };
    }) => api.transitionWorkitem(id, toNodeId, expected),
    onSuccess: (data, variables) => {
      message.success(i18n.t('workitem:messages.transitioned'));
      // 越界流转放行但提示（规格 3.3）：警告由服务端在响应中下发。
      if (data?.transitionWarning) {
        message.warning(transitionWarningText(data));
      }
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id, 'delivery-progress'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id, 'unified-timeline'] });
      queryClient.invalidateQueries({ queryKey: ['workitems'] });
    },
  });
}

export function useSyncExternalWorkitem() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id }: { id: number | string }) => api.syncExternalWorkitem(id),
    onSuccess: (result, variables) => {
      message.success(i18n.t('workitem:messages.syncCompleted', { imported: result.imported, updated: result.updated, commentsImported: result.commentsImported }));
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id, 'delivery-progress'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id, 'participants'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id, 'unified-timeline'] });
      queryClient.invalidateQueries({ queryKey: ['workitems'] });
    },
  });
}

export function useUnifiedTimeline(workitemId: number | string, page = 0) {
  const query = useQuery({
    queryKey: ['workitem', workitemId, 'unified-timeline', page],
    queryFn: () => api.getUnifiedTimeline(workitemId, page),
    gcTime: 0,
    enabled: !!workitemId,
    // Fast polling also covers an in-flight cancel and an unconfirmed executor stop, so the card
    // converges without a manual refresh even after the guidance projection is already CANCELED.
    refetchInterval: (query) => page > 0 ? false : query.state.data?.items.some((item) =>
      item.interactions?.some((interaction) => interaction.status === 'QUEUED' || interaction.status === 'DELIVERED'
        || interaction.stopPending === true
        || (interaction.cancelRequested === true
          && !isTerminalInteractionExecution(interaction.executionStatus))))
      ? 2000 : 30000,
  });
  return { ...query, data: query.data?.items, hasMore: query.data?.hasMore ?? false };
}

export function useTimelineHistory(workitemId: number | string) {
  const query = useInfiniteQuery({
    queryKey: ['workitem', workitemId, 'unified-timeline', 'history'],
    queryFn: ({ pageParam }) => api.getUnifiedTimeline(workitemId, pageParam),
    initialPageParam: 0,
    getNextPageParam: (last, pages) => last.hasMore && last.items.length > 0 ? pages.length : undefined,
    enabled: !!workitemId,
    gcTime: 0,
    // Refresh all loaded windows together so an advancing newest page cannot leave gaps.
    refetchInterval: (query) => query.state.data?.pages.some((window) => window.items.some((item) =>
      item.interactions?.some((interaction) => interaction.status === 'QUEUED' || interaction.status === 'DELIVERED'
        || interaction.stopPending === true
        || (interaction.cancelRequested === true && !isTerminalInteractionExecution(interaction.executionStatus)))))
      ? 2000 : 30000,
  });
  const data = useMemo(() => {
    const seen = new Set<string>();
    return query.data?.pages.flatMap((window) => window.items.slice(0, 50)).filter((item) => {
      const key = `${item.type}-${item.id}`;
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    }) ?? [];
  }, [query.data]);
  return { ...query, data, loadedPageCount: query.data?.pages.length ?? 0 };
}

export function useParticipants(workitemId: number | string) {
  return useQuery({
    queryKey: ['workitem', workitemId, 'participants'],
    queryFn: () => api.getParticipants(workitemId),
    enabled: !!workitemId,
  });
}

export function useMentionCandidates(workitemId: number | string, query?: string | null) {
  return useQuery({
    queryKey: ['workitem', workitemId, 'mention-candidates', query || ''],
    queryFn: () => api.getMentionCandidates(workitemId, query || undefined),
    enabled: !!workitemId,
    // 查询键随输入变化时保留上一批候选人，候选菜单在请求完成前不被清空。
    placeholderData: keepPreviousData,
  });
}

export function useWatchers(workitemId: number | string) {
  return useQuery({
    queryKey: ['workitem', workitemId, 'watchers'],
    queryFn: () => api.getWatchers(workitemId),
    enabled: !!workitemId,
  });
}

/**
 * 关注/取消关注。传入当前关注态 watched：已关注则取消，未关注则关注。
 * 后端幂等，成功后回填详情页、关注人列表与列表页缓存。
 */
export function useToggleWatch() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, watched }: { id: number | string; watched: boolean }) =>
      watched ? api.unwatchWorkitem(id) : api.watchWorkitem(id),
    onSuccess: (state, variables) => {
      message.success(state.watched ? i18n.t('workitem:messages.watched') : i18n.t('workitem:messages.unwatched'));
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id] });
      queryClient.invalidateQueries({ queryKey: ['workitem', variables.id, 'watchers'] });
      queryClient.invalidateQueries({ queryKey: ['workitems'] });
    },
    onError: (error: Error) => {
      message.error(error.message || i18n.t('workitem:messages.operationFailed'));
    },
  });
}

/** 仍在推进交付的执行/坐席状态；其余值视为本轮交付已结束。 */
const ACTIVE_EXECUTION_STATUSES = ['PENDING', 'PACKAGING', 'DISPATCHED', 'ACKED', 'RUNNING', 'PAUSING', 'PAUSE_FAILED', 'WAITING_FOR_PAUSE'];

function hasActiveDelivery(progress: DeliveryProgress | undefined): boolean {
  return Boolean(
    progress?.agents?.some((agent) => agent.status === 'active')
    || progress?.executions?.some((execution) => ACTIVE_EXECUTION_STATUSES.includes(execution.status ?? '')),
  );
}

export function useDeliveryProgress(workitemId: number | string, statusCategory?: string | null) {
  const queryClient = useQueryClient();
  const progressQueryKey = ['workitem', workitemId, 'delivery-progress'];
  const summaryQueryKey = ['workitem', workitemId, 'delivery-progress', 'summary'];

  const summaryQuery = useQuery({
    queryKey: summaryQueryKey,
    queryFn: () => api.getDeliveryProgressSummary(workitemId),
    retry: false,
    enabled: !!workitemId,
    // 默认只跟踪实际读取的 result 字段；error 必须显式订阅，否则 warm-cache 刷新失败不会触发重算。
    notifyOnChangeProps: ['data', 'error'],
    refetchInterval: (query) => {
      // error 同时覆盖首载失败与带缓存的后台刷新失败；后者 v5 仍保留 data。
      if (query.state.error) return 30000;
      const summary = query.state.data;
      if (!progressSummaryRevision(summary)) {
        const progressState = queryClient.getQueryState<DeliveryProgress>(progressQueryKey);
        return legacyProgressInterval(progressState?.status, queryClient.getQueryData<DeliveryProgress>(progressQueryKey), statusCategory);
      }
      return summary?.active || statusCategory === 'IN_PROGRESS' ? 5000 : 30000;
    },
  });

  // 摘要通道失败（含首次加载失败与 warm-cache 后台刷新失败）时退回原有全量轮询节奏。
  const summaryFailed = summaryQuery.error != null;
  const progressQuery = useQuery({
    queryKey: progressQueryKey,
    queryFn: () => api.getDeliveryProgress(workitemId),
    retry: false,
    enabled: !!workitemId,
    refetchInterval: (query) => {
      if (isNotFoundError(query.state.error)) return false;
      const summary = summaryQuery.data;
      if (summaryFailed || !progressSummaryRevision(summary)) {
        return legacyProgressInterval(query.state.status, query.state.data, statusCategory);
      }
      // 活跃执行保留 30s 有界全量刷新：耗时为服务端按请求时刻计算、用量随执行写入，只有全量请求才会推进。
      return summary?.active ? 30000 : false;
    },
  });

  const revision = progressSummaryRevision(summaryQuery.data);
  const lastRevisionRef = useRef<{ workitemId: number | string; revision: string } | null>(null);
  useEffect(() => {
    if (!revision) return;
    const last = lastRevisionRef.current;
    lastRevisionRef.current = { workitemId, revision };
    // 该 effect 只在 revision 变化时重跑；同一工单下走到这里即为新数据，切工单只重建基线。
    if (!last || last.workitemId !== workitemId) return;
    void queryClient.invalidateQueries({ queryKey: progressQueryKey, exact: true });
  }, [revision, workitemId, queryClient]);

  return progressQuery;
}

function progressSummaryRevision(summary: DeliveryProgressSummary | undefined): string | null {
  return summary?.revision ? summary.revision : null;
}

function legacyProgressInterval(
  status: 'pending' | 'error' | 'success' | undefined,
  progress: DeliveryProgress | undefined,
  statusCategory?: string | null,
): number {
  if (status === 'error') return 30000;
  return hasActiveDelivery(progress) || statusCategory === 'IN_PROGRESS' ? 5000 : 30000;
}

export function useContinueDispatch(workitemId: number | string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ dispatchId }: { dispatchId: number }) => withExecutionApproval(workitemId, () => api.continueDispatch(workitemId, dispatchId)),
    onSuccess: () => {
      message.success(i18n.t('workitem:messages.continued'));
      queryClient.invalidateQueries({ queryKey: ['workitem', workitemId, 'delivery-progress'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', workitemId, 'unified-timeline'] });
    },
    onError: (error: Error) => { if (!showExecutionApprovalRequired(error)) message.error(error.message); },
  });
}

export function usePauseDispatch(workitemId: number | string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ dispatchId }: { dispatchId: number }) => api.pauseDispatch(workitemId, dispatchId),
    onSuccess: () => {
      message.success(i18n.t('workitem:messages.pauseRequested'));
      queryClient.invalidateQueries({ queryKey: ['workitem', workitemId, 'delivery-progress'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', workitemId, 'unified-timeline'] });
    },
  });
}

export type ExecutionActionKind = 'pause' | 'end' | 'forceEnd' | 'resume' | 'restartLatest';

export function useExecutionControl(workitemId: number | string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async ({ dispatchId, action }: { dispatchId: number; action: ExecutionActionKind }) => {
      if (action === 'pause') return api.pauseDispatch(workitemId, dispatchId);
      if (action === 'resume') return withExecutionApproval(workitemId, () => api.continueDispatch(workitemId, dispatchId));
      if (action === 'restartLatest') return withExecutionApproval(workitemId, () => api.restartLatestWorkflow(workitemId, dispatchId));
      return api.cancelDispatch(workitemId, dispatchId, action === 'forceEnd');
    },
    onSuccess: (_data, variables) => {
      const successMessage = variables.action === 'restartLatest' ? i18n.t('workitem:messages.executionRestartLatestRequested')
        : i18n.t(`workitem:messages.execution${variables.action === 'end' ? 'EndRequested' : variables.action === 'forceEnd' ? 'ForceEndRequested' : variables.action === 'pause' ? 'PauseRequested' : 'ResumeRequested'}`);
      message.success(successMessage);
      queryClient.invalidateQueries({ queryKey: ['workitem', workitemId, 'delivery-progress'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', workitemId, 'unified-timeline'] });
      queryClient.invalidateQueries({ queryKey: ['workitem-recovery', workitemId] });
    },
    onError: (error: Error) => {
      if (!showExecutionApprovalRequired(error)) message.error(error.message || i18n.t('workitem:messages.executionFailed'));
      queryClient.invalidateQueries({ queryKey: ['workitem', workitemId, 'delivery-progress'] });
      queryClient.invalidateQueries({ queryKey: ['workitem', workitemId, 'unified-timeline'] });
      queryClient.invalidateQueries({ queryKey: ['workitem-recovery', workitemId] });
    },
  });
}

export function useClarification(workitemId: number | string) {
  return useQuery({
    queryKey: ['workitem', workitemId, 'clarification'],
    queryFn: () => api.getClarification(workitemId),
    enabled: !!workitemId,
  });
}

export function useArtifacts(workitemId: number | string) {
  return useQuery({
    queryKey: ['workitem', workitemId, 'artifacts'],
    queryFn: () => api.getArtifacts(workitemId),
    enabled: !!workitemId,
  });
}

export function useRequirementDocuments(workitemId: number | string) {
  return useQuery({
    queryKey: ['workitem', workitemId, 'requirement-documents'],
    queryFn: () => api.getRequirementDocuments(workitemId),
    enabled: !!workitemId,
  });
}

export interface UploadRequirementDocumentsVariables {
  files: File[];
  onProgress?: (progress: DocumentUploadProgress) => void;
  /** Called after each successful batch with all artifacts uploaded so far, in original file order. */
  onBatchUploaded?: (uploaded: Artifact[]) => void;
}

export function useUploadRequirementDocuments(workitemId: number | string) {
  const queryClient = useQueryClient();
  const invalidateDocuments = () => queryClient.invalidateQueries({ queryKey: ['workitem', workitemId, 'requirement-documents'] });
  return useMutation({
    mutationFn: ({ files, onProgress, onBatchUploaded }: UploadRequirementDocumentsVariables) => uploadDocumentsInBatches(
      files,
      (batch) => api.uploadRequirementDocuments(workitemId, batch),
      { onProgress, onBatchUploaded },
    ),
    onSuccess: () => {
      message.success(i18n.t('workitem:messages.documentsUploaded'));
      invalidateDocuments();
    },
    onError: (error: Error) => {
      message.error(error.message || i18n.t('workitem:messages.documentUploadFailed'));
      // Earlier batches may already be persisted; refresh so they show up despite the failed batch.
      if (error instanceof PartialDocumentUploadError && error.uploaded.length > 0) invalidateDocuments();
    },
  });
}

export function useDeleteRequirementDocument(workitemId: number | string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ artifactId }: { artifactId: number | string }) => api.deleteRequirementDocument(workitemId, artifactId),
    onSuccess: () => {
      message.success(i18n.t('workitem:messages.documentDeleted'));
      queryClient.invalidateQueries({ queryKey: ['workitem', workitemId, 'requirement-documents'] });
    },
    onError: (error: Error) => {
      message.error(error.message || i18n.t('workitem:messages.documentDeleteFailed'));
    },
  });
}
