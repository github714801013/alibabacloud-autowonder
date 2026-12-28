import { AwStrokeIcon } from '@/shared/ui/AwStrokeIcon';
import { workitemDeleteReason } from './runtimeLabels';
import './workitemDetail.css';
import './mobileWorkitemDetail.css';
import './transitionModal.css';
import { transitionDotColor } from './transition';
import { useTranslation } from 'react-i18next';
import { RecoveryControls } from './components/RecoveryControls';
import { QuickDecisionCard } from './components/QuickDecisionCard';
import { isPendingDecision } from './decisionGrouping';
import { DispatchRequests } from './components/DispatchRequests';
import { useState, useRef, useEffect, useCallback, useMemo } from 'react';
import { Empty, Input, Modal, Spin, Result, Button } from 'antd';
import { useLocation, useParams, useNavigate, useSearchParams } from 'react-router-dom';
import { useQueryClient } from '@tanstack/react-query';
import { useTemplateDetail } from '@/features/statemachine/hooks';
import {
  useWorkitem, useTimelineHistory, useParticipants,
  useDeliveryProgress, useClarification, useArtifacts, useRequirementDocuments, useTransitionWorkitem, useSyncExternalWorkitem,
  useUpdateWorkitemContent, useDeleteWorkitem, useToggleWatch, useUpdateWorkitemTags, useWorkitemTagOptions,
  useExecutionControl,
} from './hooks';
import { WorkitemHeader } from './components/WorkitemHeader';
import { WorkitemMeta } from './components/WorkitemMeta';
import { ScheduledStartControl } from './components/ScheduledStartControl';
import { HumanInterventionAlert } from './components/HumanInterventionBadge';
import { WorkitemActionBar } from './components/WorkitemActionBar';
import { StartDeliveryModal } from './components/StartDeliveryModal';
import { hasStartedDelivery } from './executionControl';
import { ClarifyReminderModal } from './components/ClarifyReminderModal';
import { AssignHumanModal } from './components/AssignHumanModal';
import { OtherWorkspacePrompt } from './components/OtherWorkspacePrompt';
import { readWorkitemOwningWorkspace } from './otherWorkspace';
import { WorkitemContent } from './components/WorkitemContent';
import { MobileTagEditor } from './components/MobileWorkitemTags';
import { WorkitemTagsEditor } from './components/WorkitemTagsEditor';
import { RequirementDocumentsCard } from './components/RequirementDocumentsCard';
import { WorkitemDiscussionCard } from './components/WorkitemDiscussionCard';
import { ClarificationResult } from './components/ClarificationResult';
import { usePrdSummary } from '@/features/prd/hooks';
import { PrdContextPreview } from '@/features/prd/components/PrdContextPreview';
import { UnifiedTimeline } from './components/UnifiedTimeline';
import { InteractionStopControl } from './components/InteractionStopControl';
import type { InteractionStopAction } from './components/InteractionStopControl';
import { CommentInput } from './components/CommentInput';
import { ScrollToEdgeButton } from './components/ScrollToEdgeButton';
import { RightPanel } from './components/RightPanel';
import { DetailDisclosure } from './components/DetailDisclosure';
import { useDisplayMode } from '@/shared/layout/DisplayModeProvider';
import { DetailDock } from '@/shared/ui/MobileDetail';
import { useSystemLabel } from '@/shared/i18n/systemLabels';
import { ResizeHandle } from '@/shared/ui/ResizeHandle';
import { AI_CLARIFICATION_ENABLED } from './featureFlags';
import { isSameClarifyView, readClarifyView, writeClarifyView } from './clarifyView';
import type { ClarifyContext, ClarifyView } from './clarifyView';
import { isClarifyReminderSuppressed, suppressClarifyReminder } from './clarifyReminderPreference';
import { useAccessCommand } from '@/shared/auth/useAccessCommand';
import { allows } from '@/shared/auth/access';
import { useAuthStore } from '@/shared/auth/store';
import { CLARIFICATION_THEME } from './clarification/theme';
import { TRANSITION_REASON_MAX_LENGTH } from './transitionLimits';
import type { Artifact, CommentInteraction, Participant } from '@/shared/types/workitem';

const MOBILE_SECTIONS = ['overview', 'related', 'activity'] as const;
type MobileSection = typeof MOBILE_SECTIONS[number];

export const RAIL_MIN_WIDTH = 320;
const RAIL_MAX_LIMIT = 720;
const MAIN_MIN_WIDTH = 480;
const RAIL_GAP = 16;

export function maxRailWidth(contentWidth: number): number {
  return Math.max(
    RAIL_MIN_WIDTH,
    Math.min(RAIL_MAX_LIMIT, Math.round(contentWidth * 0.65), contentWidth - (MAIN_MIN_WIDTH + RAIL_GAP)),
  );
}

// 模块级空数组：查询数据未就绪时不生成新引用，避免时间线 memo 被空数组默认值击穿。
const EMPTY_PARTICIPANTS: Participant[] = [];
const EMPTY_ARTIFACTS: Artifact[] = [];

export function WorkitemDetailPage() {
  const { isMobile } = useDisplayMode();
  const systemLabel = useSystemLabel();
  const { t } = useTranslation('workitem');
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const accessCommand = useAccessCommand();
  const accessLevel = useAuthStore((state) => state.accessLevel);
  const readOnlyDomains = useAuthStore((state) => state.readOnlyDomains);
  // 与后端一致：读写级即可编辑，角色勾选「工单」只读后收回入口。
  const canWrite = accessLevel !== null && allows(accessLevel, 'READ_WRITE')
    && (accessLevel === 'ADMIN' || !readOnlyDomains.includes('WORKITEM'));

  const executionControl = useExecutionControl(id || '');
  const [interactionPending, setInteractionPending] = useState<Record<number, InteractionStopAction>>({});
  const [deliveryOpen, setDeliveryOpen] = useState(false);
  const [clarifyReminderOpen, setClarifyReminderOpen] = useState(false);
  // localStorage 不是响应式的：挂载时读一次进 state，本次会话内勾选后立刻生效，不必刷新页面
  const [clarifyReminderSuppressed, setClarifyReminderSuppressed] = useState(isClarifyReminderSuppressed);
  const [assignHumanOpen, setAssignHumanOpen] = useState(false);
  const [transitionOpen, setTransitionOpen] = useState(false);
  const [transitionTarget, setTransitionTarget] = useState<number | null>(null);
  const [transitionReason, setTransitionReason] = useState('');
  const [transitionExpected, setTransitionExpected] = useState<{ fromNodeId?: number | string; expectedVersion?: number }>({});
  const transitionSubmitting = useRef(false);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [tagsOpen, setTagsOpen] = useState(false);
  const leftScrollRef = useRef<HTMLDivElement>(null);
  const commentRef = useRef<HTMLDivElement>(null);
  const [searchParams, setSearchParams] = useSearchParams();
  // Router 导航可以延后提交。同帧的全屏/会话上报必须累积到尚未提交的 URL，
  // 否则后一次上报会用旧 searchParams 覆盖前一次变更。
  const clarifySearchRef = useRef({ committed: searchParams, pending: searchParams });
  if (clarifySearchRef.current.committed !== searchParams) {
    clarifySearchRef.current = { committed: searchParams, pending: searchParams };
  }
  // 澄清视图状态挂在 URL 上：刷新后仍停在原工单的原澄清会话并恢复全屏态（工单 53035）
  const clarifyView = readClarifyView(searchParams);
  const panelMode = clarifyView.mode;
  const [section, setSection] = useState<MobileSection>(panelMode === 'clarify' ? 'related' : 'overview');
  const location = useLocation();
  const inEditEntry = Boolean(id && location.state?.editingWorkitem === id);
  const [inlineEdit, setInlineEdit] = useState<string>();
  const editing = inEditEntry || Boolean(id && inlineEdit === id);
  // Only entry into the full-page editor adds history. System Back and Cancel share the shell guard.
  const openEditor = useCallback(() => {
    navigate({ pathname: location.pathname, search: location.search, hash: location.hash },
      { state: { ...location.state, editingWorkitem: id } });
  }, [id, location, navigate]);
  const changeEditor = (open: boolean) => {
    if (!open && inEditEntry) navigate(-1);
    else if (open && isMobile) openEditor();
    else setInlineEdit(open ? id : undefined);
  };
  useEffect(() => {
    if (isMobile && id && inlineEdit === id && !inEditEntry) openEditor();
    if (inEditEntry || inlineEdit !== id) setInlineEdit(undefined);
  }, [id, inEditEntry, inlineEdit, isMobile, openEditor]);
  const previousId = useRef(id);
  useEffect(() => {
    if (previousId.current !== id || panelMode === 'clarify') {
      setSection(panelMode === 'clarify' ? 'related' : 'overview');
      previousId.current = id;
    }
  }, [id, panelMode]);
  useEffect(() => {
    if (isMobile && editing) leftScrollRef.current?.scrollIntoView?.({ block: 'start' });
  }, [isMobile, editing]);
  const rightPanelRef = useRef<HTMLDetailsElement>(null);
  const [auxiliaryRevealRequest, setAuxiliaryRevealRequest] = useState(0);
  const [railWidth, setRailWidth] = useState<number | null>(null);
  const [detailWidth, setDetailWidth] = useState(0);
  const [measuredRailWidth, setMeasuredRailWidth] = useState(0);
  const detailPageRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    setRailWidth(null);
    setMeasuredRailWidth(0);
    setTransitionOpen(false);
    setTransitionTarget(null);
    setTransitionReason('');
  }, [id]);

  // 依赖 react-router 按 location.search 记忆化的 searchParams：交付进度在轮询，
  // 但轮询不改 search，回调标识因此稳定，澄清面板的上下文上报 effect 不会被无谓地反复触发。
  const updateClarifyView = useCallback((patch: Partial<ClarifyView>) => {
    // Explicit entry/fullscreen intents also reveal a manually folded mobile section, even if
    // its URL is already in clarify mode. Context-only updates must not override manual folding.
    if (inEditEntry) return;
    if (patch.mode === 'clarify' || patch.fullscreen === true) {
      setSection('related');
      setAuxiliaryRevealRequest(value => value + 1);
    }
    const current = clarifySearchRef.current.pending;
    const next = writeClarifyView(current, patch);
    if (isSameClarifyView(readClarifyView(next), readClarifyView(current))) return;
    clarifySearchRef.current.pending = next;
    // replace：刷新能恢复即可，不该让每次进出澄清都往浏览历史里塞一条
    setSearchParams(next, { replace: true, state: location.state });
  }, [inEditEntry, location.state, setSearchParams]);
  const handleClarifyContextChange = useCallback(
    (context: Partial<ClarifyContext>) => updateClarifyView(context),
    [updateClarifyView],
  );

  const { data: workitem, isLoading, isError, error } = useWorkitem(id || '');
  const detailReady = !isLoading && !isError && Boolean(workitem);
  useEffect(() => {
    if (!detailReady || isMobile) return undefined;
    const pageEl = detailPageRef.current;
    const panelEl = rightPanelRef.current;
    const applyMeasurements = (pageWidth?: number, railMeasuredWidth?: number) => {
      if (pageWidth != null && pageWidth > 0) {
        setDetailWidth(pageWidth);
        const nextMax = maxRailWidth(pageWidth);
        setRailWidth((current) => (
          current == null ? current : Math.min(Math.max(current, RAIL_MIN_WIDTH), nextMax)
        ));
      }
      if (railMeasuredWidth != null && railMeasuredWidth > 0) {
        setMeasuredRailWidth(railMeasuredWidth);
      }
    };
    applyMeasurements(
      pageEl?.getBoundingClientRect().width,
      panelEl?.getBoundingClientRect().width,
    );
    if (typeof ResizeObserver === 'undefined' || (!pageEl && !panelEl)) return undefined;
    const observer = new ResizeObserver((entries) => {
      let pageWidth: number | undefined;
      let railMeasuredWidth: number | undefined;
      for (const entry of entries) {
        const width = entry.contentRect?.width ?? 0;
        if (!(width > 0)) continue;
        if (entry.target === pageEl) pageWidth = width;
        else if (entry.target === panelEl) railMeasuredWidth = width;
      }
      applyMeasurements(pageWidth, railMeasuredWidth);
    });
    if (pageEl) observer.observe(pageEl);
    if (panelEl) observer.observe(panelEl);
    return () => observer.disconnect();
  }, [id, detailReady, isMobile]);
  const workspaceId = useAuthStore((state) => state.currentWorkspace?.id ?? null);
  // 地址栏就是用户会直接复制的分享链接：工单在当前空间加载成功后把空间记进去，
  // 复制出去的链接才能像通知链接一样先切到归属空间。加载失败时不动地址栏，
  // 以免把跨项目交接前的错误空间写进链接。
  useEffect(() => {
    if (!workitem || workspaceId == null || inEditEntry) return;
    if (searchParams.get('workspaceId') === String(workspaceId)) return;
    const next = new URLSearchParams(searchParams);
    next.set('workspaceId', String(workspaceId));
    setSearchParams(next, { replace: true, state: location.state });
  }, [inEditEntry, location.state, searchParams, setSearchParams, workspaceId, workitem]);
  // 当前项目查不到不等于工单不存在：服务端确认用户对归属项目有权限时才下发 13023（单 55699）
  const owningWorkspace = readWorkitemOwningWorkspace(error);
  const templateId = workitem?.templateId != null ? Number(workitem.templateId) : null;
  const validTemplateId = templateId != null && Number.isFinite(templateId) ? templateId : null;
  const currentStatusNodeId = workitem?.statusNodeId != null ? Number(workitem.statusNodeId) : null;
  const { data: templateDetail, isLoading: templateLoading } = useTemplateDetail(validTemplateId);
  const updateContentMutation = useUpdateWorkitemContent();
  const transitionMutation = useTransitionWorkitem();
  const externalSyncMutation = useSyncExternalWorkitem();
  const deleteMutation = useDeleteWorkitem();
  const watchMutation = useToggleWatch();
  const tagsMutation = useUpdateWorkitemTags(id || '');
  const { data: tagOptions } = useWorkitemTagOptions();
  const { data: timeline, hasNextPage: timelineHasMore, isLoading: timelineLoading, isFetching: timelineFetching, loadedPageCount, fetchNextPage, refetch: refetchTimeline } = useTimelineHistory(id || '');
  const { data: participantsData, isLoading: participantsLoading } = useParticipants(id || '');
  const participants = participantsData ?? EMPTY_PARTICIPANTS;
  const { data: progress, isLoading: progressLoading, isError: progressError, refetch: retryProgress } = useDeliveryProgress(id || '', workitem?.statusCategory);
  const { data: clarification } = useClarification(id || '');
  const { data: prdSummary } = usePrdSummary(id || '');
  const { data: artifactsData, isLoading: artifactsLoading } = useArtifacts(id || '');
  const artifacts = artifactsData ?? EMPTY_ARTIFACTS;
  const { data: requirementDocumentsData, isLoading: requirementDocumentsLoading } = useRequirementDocuments(id || '');
  const requirementDocuments = requirementDocumentsData ?? EMPTY_ARTIFACTS;
  const timelineArtifacts = useMemo(
    () => [...artifacts, ...requirementDocuments],
    [artifacts, requirementDocuments],
  );

  // 每条交互只携带自己的 dispatchId：确认框、loading 和失败都按 dispatch 隔离。
  const runInteractionAction = useCallback(async (dispatchId: number, action: InteractionStopAction) => {
    await accessCommand('READ_WRITE', t('delivery.endExecution'), async () => {
      setInteractionPending((current) => ({ ...current, [dispatchId]: action }));
      try {
        await executionControl.mutateAsync({ dispatchId, action });
      } finally {
        setInteractionPending((current) => {
          const next = { ...current };
          delete next[dispatchId];
          return next;
        });
      }
    });
  }, [accessCommand, executionControl, t]);

  const renderInteractionActions = useCallback((interaction: CommentInteraction) => {
    const dispatchId = interaction.dispatchId;
    if (!canWrite || !dispatchId) return null;
    return (
      <InteractionStopControl
        interaction={interaction}
        pending={interactionPending[dispatchId] ?? null}
        onAction={(action) => runInteractionAction(dispatchId, action)}
        onRefresh={() => { void refetchTimeline(); }}
      />
    );
  }, [canWrite, interactionPending, refetchTimeline, runInteractionAction]);

  // 流转候选（规格 3.3）：当前模板内除当前节点外的全部节点；推荐边只决定排序与推荐标记，不拦截。
  // 必须放在下方 loading/error 早返回之前：渲染间 hook 数量不得变化。
  const recommendedNodeIds = useMemo(() => new Set((templateDetail?.transitions ?? [])
    .filter((transition) => Number(transition.fromNodeId) === currentStatusNodeId)
    .map((transition) => Number(transition.toNodeId))), [templateDetail, currentStatusNodeId]);
  const transitionCandidates = useMemo(() => (templateDetail?.nodes ?? [])
    .filter((node) => Number(node.id) !== currentStatusNodeId)
    .sort((a, b) => Number(recommendedNodeIds.has(Number(b.id))) - Number(recommendedNodeIds.has(Number(a.id)))),
  [templateDetail, currentStatusNodeId, recommendedNodeIds]);
  const firstRecommendedId = useMemo(() => {
    const first = transitionCandidates.find((node) => recommendedNodeIds.has(Number(node.id)));
    return first ? Number(first.id) : null;
  }, [transitionCandidates, recommendedNodeIds]);
  // 打开即落在首个推荐项：模板异步到达时补选，用户已选过则不覆盖。
  useEffect(() => {
    if (!transitionOpen || transitionTarget != null || firstRecommendedId == null) return;
    setTransitionTarget(firstRecommendedId);
  }, [transitionOpen, transitionTarget, firstRecommendedId]);

  if (!id) return <div style={{ height: '100%', display: 'flex', alignItems: 'center', justifyContent: 'center', textAlign: 'center' }}><Result status="404" title={t('detail.invalidId')} extra={<Button onClick={() => navigate(-1)}>{t('detail.back')}</Button>} /></div>;
  if (isLoading) return <Spin size="large" style={{ display: 'block', margin: '100px auto' }} />;
  if (isError) return (
    <div style={{ height: '100%', display: 'flex', alignItems: 'center', justifyContent: 'center', textAlign: 'center' }}>
      {owningWorkspace ? (
        <OtherWorkspacePrompt owning={owningWorkspace} />
      ) : (
        <Result status="error" title={t('detail.loadFailed')} subTitle={error?.message || t('detail.retryLater')}
          extra={<Button onClick={() => navigate(-1)}>{t('detail.back')}</Button>} />
      )}
    </div>
  );
  if (!workitem) return null;

  const handleClarifyConfirm = () => {
    queryClient.invalidateQueries({ queryKey: ['workitem', id, 'clarification'] });
  };
  const deliveryStarted = hasStartedDelivery(workitem, progress);
  // 绑定信息反映实际配置的 SDLC；启动/改派按是否已真正启动交付判断。
  const boundSdlc = workitem.sdlcId != null;
  // 澄清材料就是左栏「澄清材料 (AI 生成)」卡片的数据源：有内容即视为已完成澄清
  const clarificationDone = Boolean(clarification?.contentMd?.trim());
  // 需求文档已经就位，说明需求信息不缺，没必要再引导去澄清（工单 54819）
  const hasRequirementDocuments = requirementDocuments.length > 0;
  // 只在「首次启动交付 + 尚未完成澄清 + 没有需求文档 + 用户没说过别再提醒」时引导（工单 53315 / 54819）；
  // 按钮已变成「重新指派」说明不是首次
  const shouldRemindClarify = AI_CLARIFICATION_ENABLED
    && !deliveryStarted && !clarificationDone && !hasRequirementDocuments && !clarifyReminderSuppressed;
  const handleStartDeliveryClick = () => accessCommand(
    'READ_WRITE',
    deliveryStarted ? t('detail.reassignCommand') : t('detail.startDeliveryCommand'),
    // 引导弹窗只是插在原流程前面：跳过就照旧打开启动交付弹窗
    () => (shouldRemindClarify ? setClarifyReminderOpen(true) : setDeliveryOpen(true)),
  );
  // 只有跳过和去澄清算用户做了决定，关闭图标不算，所以落偏好收在这一个入口（工单 54819）
  const rememberClarifyReminderChoice = (rememberChoice: boolean) => {
    if (!rememberChoice) return;
    suppressClarifyReminder();
    setClarifyReminderSuppressed(true);
  };
  const handleGoClarify = (rememberChoice: boolean) => {
    rememberClarifyReminderChoice(rememberChoice);
    setClarifyReminderOpen(false);
    accessCommand('READ_WRITE', t('detail.clarifyCommand'), () => updateClarifyView({ mode: 'clarify' }));
  };
  const handleSkipClarifyReminder = (rememberChoice: boolean) => {
    rememberClarifyReminderChoice(rememberChoice);
    setClarifyReminderOpen(false);
    setDeliveryOpen(true);
  };
  const openTransition = () => accessCommand('READ_WRITE', t('actions.transition'), () => {
    setTransitionTarget(null);
    setTransitionReason('');
    setTransitionExpected({ fromNodeId: workitem.statusNodeId ?? undefined, expectedVersion: workitem.version });
    setTransitionOpen(true);
  });
  const handleTransition = () => {
    if (transitionTarget == null || transitionSubmitting.current) return;
    accessCommand('READ_WRITE', t('actions.transition'), () => {
      transitionSubmitting.current = true;
      transitionMutation.mutate(
        {
          id,
          toNodeId: transitionTarget,
          expected: {
            ...transitionExpected,
            reason: transitionReason.trim() ? transitionReason : undefined,
          },
        },
        {
          onSuccess: () => setTransitionOpen(false),
          onSettled: () => { transitionSubmitting.current = false; },
        },
      );
    });
  };
  const handleSaveContent = async (values: { title: string; contentMd: string }) => {
    await accessCommand(
      'READ_WRITE',
      t('detail.editCommand'),
      () => updateContentMutation.mutateAsync({ id, ...values }),
    );
  };
  const handleDelete = () => {
    accessCommand('READ_WRITE', t('actions.delete'), () => {
      deleteMutation.mutate(
        { id },
        { onSuccess: () => navigate('/workitems') },
      );
    });
  };

  const pendingDecision = isPendingDecision(workitem);
  const progressActionable = !pendingDecision
    && workitem.statusCategory === 'IN_PROGRESS'
    && workitem.progressAvailable === true;
  const showQuickDecision = pendingDecision || progressActionable;

  const contentWidthForLimit = () => detailPageRef.current?.getBoundingClientRect().width
    || detailWidth
    || window.innerWidth;

  const fullPage = isMobile && editing && canWrite && !workitem.externalCollaboration;
  const overview = !isMobile || (!fullPage && section === 'overview');
  const activity = isMobile && !fullPage && section === 'activity';
  const focusComment = () => {
    const focus = () => commentRef.current?.querySelector('textarea')?.focus();
    if (!isMobile) return focus();
    setSection('activity');
    requestAnimationFrame(focus);
  };
  const composer = (
    <div ref={commentRef} data-testid="workitem-sticky-comment" hidden={isMobile && !activity}>
      <CommentInput key={id} workitemId={id} documents={requirementDocuments} participants={participants}
        mobile={isMobile ? { onTransition: openTransition } : undefined} />
    </div>
  );
  const TagEditor = isMobile ? MobileTagEditor : WorkitemTagsEditor;
  const metadata = (
    <>
      <WorkitemMeta
        workitemId={isMobile ? undefined : workitem.id}
        assigneeName={workitem.assigneeName ?? null}
        assigneeDisplayName={workitem.assigneeDisplayName ?? null}
        assigneeNameFallback={workitem.assigneeNameFallback}
        assigneeType={workitem.assigneeType}
        creatorDisplayName={isMobile ? undefined : workitem.creatorDisplayName ?? null}
        deliveryLabel={isMobile ? !boundSdlc ? t('detail.unbound') : workitem.scheduledStartAt ? t('detail.deferred') : t('detail.bound') : undefined}
        sdlcName={workitem.sdlcName ?? null}
        tags={workitem.tags}
        tagsEditable={canWrite}
        onEditTags={() => accessCommand(
          'READ_WRITE',
          t('tags.editCommand'),
          () => setTagsOpen(true),
          'WORKITEM',
        )}
      />
      <ScheduledStartControl
        workitemId={workitem.id}
        assigneeType={workitem.assigneeType}
        scheduledStartAt={workitem.scheduledStartAt}
      />
    </>
  );

  const header = (
    <>
      <section className="aw-detail-head-card" data-testid="workitem-head-card">
        {!isMobile && <WorkitemHeader
          title={workitem.title}
          workitemId={workitem.id}
          origin={workitem.origin}
          scheduledStartAt={workitem.scheduledStartAt}
          scheduledStartTriggeredAt={workitem.scheduledStartTriggeredAt}
          gmtCreate={workitem.gmtCreate}
        />}
        {!isMobile && metadata}
        <RecoveryControls workitemId={id} renderActions={(deliveryControl) => <WorkitemActionBar
          mobile={isMobile ? {
            item: workitem,
            activity,
            readOnly: !canWrite,
            onEdit: workitem.externalCollaboration ? undefined : () => accessCommand(
              'READ_WRITE', t('detail.editCommand'), openEditor, 'WORKITEM',
            ),
          } : undefined}
          deliveryControl={deliveryControl}
          workType={workitem.workType}
          statusName={workitem.statusName ?? null}
          statusLabelKey={workitem.statusLabelKey ?? null}
          statusCategory={workitem.statusCategory}
          priority={workitem.priority}
          hasSdlc={deliveryStarted}
          watched={!!workitem.watched}
          onToggleWatch={() => watchMutation.mutate({ id, watched: !!workitem.watched })}
          watchLoading={watchMutation.isPending}
          onStartDelivery={handleStartDeliveryClick}
          onAssignHuman={() => accessCommand(
            'READ_WRITE',
            t('detail.assignHumanCommand'),
            () => setAssignHumanOpen(true),
          )}
          onTransition={openTransition}
          onAddComment={focusComment}
          onSyncExternal={() => accessCommand(
            'READ_WRITE',
            t('detail.syncCommand'),
            () => externalSyncMutation.mutate({ id }),
          )}
          onDelete={() => accessCommand('READ_WRITE', t('actions.delete'), () => setDeleteOpen(true))}
          syncExternalLoading={externalSyncMutation.isPending}
          deleteLoading={deleteMutation.isPending}
          deleteDisabled={workitem.deletable === false}
          deleteDisabledReason={workitemDeleteReason(workitem)}
        />} />
      </section>
      {isMobile && (
        <div className="aw-wi-nav" role="group" aria-label={t('detail.taskInfo')}>
          {MOBILE_SECTIONS.map(key => (
            <button type="button" key={key} aria-pressed={section === key} onClick={() => {
              setSection(key);
              detailPageRef.current?.scrollIntoView?.({ block: 'start' });
            }}>
              {t(`detail.${key}`)}
            </button>
          ))}
        </div>
      )}
    </>
  );

  return (
    <div ref={detailPageRef} className="aw-detail-page" data-wi-view={isMobile ? (fullPage ? 'edit' : section) : undefined} style={{ height: '100%' }}>
      {isMobile && !fullPage && header}
      {isMobile && canWrite && <DetailDock>{composer}</DetailDock>}
      {/* Left Panel：原型 05c 主栏为画布上的并列白卡（头部 / 需求与设计 / 评论&时间线） */}
      <section className="aw-detail-main aw-wi-main">
        <div
          data-testid="workitem-scroll-region"
          style={{ position: 'relative', flex: 1, minHeight: 0, overflow: 'visible', display: 'flex' }}
        >
          <div ref={leftScrollRef} data-testid="workitem-left-scroll" className="aw-detail-canvas" style={{ flex: 1, minWidth: 0, minHeight: 0, overflowY: 'auto' }}>
          {!isMobile && header}
          <div className="aw-wi-flow" hidden={!overview}>
            <HumanInterventionAlert item={workitem} />
            <WorkitemDiscussionCard workitemId={id} statusCategory={workitem.statusCategory} />
            {showQuickDecision && <QuickDecisionCard id={id} title={workitem.title} progress={progressActionable} />}
            <DispatchRequests workitemId={id} artifacts={artifacts} />
          </div>
          <WorkitemContent
            key={id}
            hidden={!overview && !fullPage}
            editor={{ open: (isMobile ? fullPage : editing) && !workitem.externalCollaboration, onChange: changeEditor }}
            title={workitem.title}
            contentMd={workitem.contentMd}
            workitemId={id}
            saving={updateContentMutation.isPending}
            readOnly={Boolean(workitem.externalCollaboration)}
            onSave={handleSaveContent}
          >
            <RequirementDocumentsCard
              workitemId={id}
              documents={requirementDocuments}
              loading={requirementDocumentsLoading}
              hasGeneratedContext={Boolean(clarification?.contentMd || prdSummary?.latestVersionNo)}
            >
              {AI_CLARIFICATION_ENABLED ? <ClarificationResult clarification={clarification} /> : null}
              {Boolean(prdSummary?.latestVersionNo) && <PrdContextPreview workitemId={id} />}
            </RequirementDocumentsCard>
          </WorkitemContent>
          {isMobile && <section className="aw-wi-facts" hidden={!overview}>{metadata}</section>}
            <UnifiedTimeline
              key={'activity-' + id}
              hidden={isMobile && !activity}
              mobile={isMobile}
              items={timeline}
              participants={participants}
              artifacts={timelineArtifacts}
              loading={timelineLoading}
              hasMore={timelineHasMore}
              loadingMore={timelineFetching}
              onLoadMore={() => { if (!timelineFetching) void fetchNextPage({ cancelRefetch: false }); }}
              scrollContainerRef={leftScrollRef}
              loadedPageCount={loadedPageCount}
              renderInteractionActions={renderInteractionActions}
              composer={isMobile ? undefined : composer}
            />
          </div>
          {!isMobile && <ScrollToEdgeButton containerRef={leftScrollRef} />}
        </div>
      </section>

      {!isMobile && (
        <div className="aw-detail-rail-slot" data-testid="workitem-rail-slot">
          {!clarifyView.fullscreen && (
            <ResizeHandle
              direction="horizontal"
              value={railWidth ?? measuredRailWidth}
              measureValue={() => rightPanelRef.current?.getBoundingClientRect().width ?? 0}
              measureMax={() => maxRailWidth(contentWidthForLimit())}
              min={RAIL_MIN_WIDTH}
              max={maxRailWidth(detailWidth || window.innerWidth)}
              onChange={setRailWidth}
              onDoubleClick={() => setRailWidth(null)}
              aria-label={t(panelMode === 'clarify' ? 'detail.resizeClarification' : 'detail.resizeSidePanel')}
            />
          )}
        </div>
      )}

      {/* Right Panel：原型 05 右栏轨道，宽度由 CSS 按内容区百分比给出（折叠 26.5% / 展开 29.1%，320–480）；
          普通/澄清共用内联像素宽（railWidth），仅在用户拖拽后写入；恢复面板底色 */}
      <DetailDisclosure
        mobile={isMobile}
        revealRequest={auxiliaryRevealRequest}
        title={t('detail.aiClarification')}
        ref={rightPanelRef}
        data-testid="workitem-right-panel"
        hidden={isMobile && (fullPage || section !== 'related')}
        className={[
          'aw-detail-aside',
          panelMode === 'clarify' ? 'aw-detail-aside-clarify' : '',
          !isMobile && railWidth != null ? 'is-resized' : '',
        ].filter(Boolean).join(' ')}
        style={{
          width: !isMobile && railWidth != null ? `${railWidth}px` : undefined,
          flexShrink: 0,
          overflowY: 'auto',
          position: 'relative',
          display: panelMode === 'clarify' ? 'flex' : 'block',
          flexDirection: panelMode === 'clarify' ? 'column' : undefined,
          background: panelMode === 'clarify' ? CLARIFICATION_THEME.surface : undefined,
          borderLeft: panelMode === 'clarify' ? `1px solid ${CLARIFICATION_THEME.hairline}` : undefined,
        }}
      >
        <RightPanel
          key={id}
          mobile={isMobile}
          workitemId={id}
          workitemTitle={workitem.title}
          timeline={timeline}
          participants={participants}
          participantsLoading={participantsLoading}
          externalCollaboration={workitem.externalCollaboration}
          steps={progress?.steps || []}
          progress={progress}
          stepsLoading={progressLoading}
          progressError={progressError}
          onRetryProgress={() => { void retryProgress(); }}
          terminalStatus={workitem.statusCategory ?? workitem.statusName}
          artifacts={artifacts}
          clarificationArtifacts={timelineArtifacts}
          artifactsLoading={artifactsLoading}
          onClarifyConfirm={handleClarifyConfirm}
          initialMode={panelMode}
          initialFullscreen={clarifyView.fullscreen}
          clarifyContext={clarifyView}
          onModeChange={(next) => {
            updateClarifyView({ mode: next });
          }}
          onFullscreenChange={(fullscreen) => updateClarifyView({ fullscreen })}
          onClarifyContextChange={handleClarifyContextChange}
        />
      </DetailDisclosure>

      <ClarifyReminderModal
        open={clarifyReminderOpen}
        onConfirm={handleGoClarify}
        onSkip={handleSkipClarifyReminder}
        onClose={() => setClarifyReminderOpen(false)}
      />
      <StartDeliveryModal
        mobile={isMobile}
        open={deliveryOpen}
        workitemId={id}
        hasSdlc={deliveryStarted}
        currentWorkitem={workitem}
        onReviewApproval={(path) => navigate(path)}
        onClose={() => setDeliveryOpen(false)}
      />
      <AssignHumanModal
        open={assignHumanOpen}
        workitemId={id}
        onClose={() => setAssignHumanOpen(false)}
      />
      <Modal
        rootClassName={isMobile ? "aw-wi-transition-sheet" : undefined}
        className="aw-transition-modal"
        width={420}
        closeIcon={<AwStrokeIcon name="x" size={14} />}
        closable={{ 'aria-label': t('projection.close') }}
        title={isMobile ? t('detail.transitionTitle') : <span className="aw-transition-title"><AwStrokeIcon name="branch" size={14} />{t('detail.transitionTitle')}</span>}
        open={transitionOpen}
        okText={t('transition.confirm')}
        cancelText={t('detail.cancel')}
        confirmLoading={transitionMutation.isPending}
        okButtonProps={{ size: 'small', disabled: transitionTarget == null || templateLoading || transitionMutation.isPending }}
        cancelButtonProps={{ size: 'small', disabled: transitionMutation.isPending }}
        maskClosable={!transitionMutation.isPending}
        keyboard={!transitionMutation.isPending}
        onOk={handleTransition}
        onCancel={() => { if (!transitionSubmitting.current) setTransitionOpen(false); }}
      >
        {!validTemplateId ? (
          <Empty description={t('detail.noTemplate')} />
        ) : templateLoading ? (
          <Spin style={{ display: 'block', margin: '32px auto' }} />
        ) : transitionCandidates.length === 0 ? (
          <Empty description={t('detail.noTransitions')} />
        ) : (
          <>
            {isMobile && <>
              <div className="aw-wi-current"><span>{t('detail.mobileCurrent')}</span>
                <strong>{workitem.statusName ? systemLabel(workitem.statusLabelKey, workitem.statusName) : t('status.unknown')}</strong>
              </div>
              <strong>{t('transition.choose')}</strong>
            </>}
            <div className="aw-state-opts" role="radiogroup" aria-label={t('transition.choose')} aria-disabled={transitionMutation.isPending}
              onKeyDown={(event) => {
                const step = event.key === 'ArrowDown' || event.key === 'ArrowRight' ? 1 : event.key === 'ArrowUp' || event.key === 'ArrowLeft' ? -1 : 0;
                if (!step || transitionMutation.isPending) return;
                event.preventDefault();
                const current = transitionCandidates.findIndex((node) => Number(node.id) === transitionTarget);
                const next = (current + step + transitionCandidates.length) % transitionCandidates.length;
                setTransitionTarget(Number(transitionCandidates[next].id));
                event.currentTarget.querySelectorAll<HTMLButtonElement>('[role="radio"]')[next]?.focus();
              }}>
              {transitionCandidates.map((node, index) => {
                const checked = transitionTarget === Number(node.id);
                const recommended = recommendedNodeIds.has(Number(node.id));
                const focusable = transitionTarget == null ? index === 0 : checked;
                return (
                  <button key={node.id} type="button" role="radio" aria-checked={checked} aria-label={node.name}
                    className={`aw-state-opt${recommended ? ' is-rec' : ''}${checked ? ' is-on' : ''}`} tabIndex={focusable ? 0 : -1}
                    disabled={transitionMutation.isPending} onClick={() => setTransitionTarget(Number(node.id))}>
                    <span className={`aw-state-dot is-${transitionDotColor(node)}`} aria-hidden="true" />
                    <span className="aw-state-opt-name">{node.name}</span>
                    {recommended ? <span className="aw-state-rec-badge" aria-hidden="true">{t('detail.recommendedBadge')}</span> : null}
                    {!isMobile && <span className="aw-state-desc">
                      {recommended ? t('detail.recommended') : t('detail.notRecommended')}
                    </span>}
                  </button>
                );
              })}
            </div>
            <div className="aw-transition-reason">
              <Input.TextArea
                id="workitem-transition-reason"
                variant="borderless"
                aria-label={t('transition.reason')}
                placeholder={t('transition.reasonPlaceholder')}
                value={transitionReason}
                disabled={transitionMutation.isPending}
                onChange={(event) => setTransitionReason(event.target.value)}
                maxLength={TRANSITION_REASON_MAX_LENGTH}
                showCount
                rows={3}
              />
            </div>
          </>
        )}
      </Modal>
      <Modal
        closeIcon={<AwStrokeIcon name="x" />}
        closable={{ 'aria-label': t('projection.close') }}
        title={t('actions.delete')}
        open={deleteOpen}
        okText={t('detail.delete')}
        okButtonProps={{ danger: true, loading: deleteMutation.isPending }}
        cancelText={t('detail.cancel')}
        onOk={handleDelete}
        onCancel={() => setDeleteOpen(false)}
      >
        {t('detail.deleteDescription')}
      </Modal>
      <Modal
        closeIcon={<AwStrokeIcon name="x" />}
        closable={{ 'aria-label': t('projection.close') }}
        title={t('tags.edit')}
        rootClassName={isMobile ? 'aw-wi-tag-sheet' : undefined}
        open={tagsOpen && canWrite}
        maskClosable={!tagsMutation.isPending}
        keyboard={!tagsMutation.isPending}
        footer={null}
        destroyOnHidden
        onCancel={() => { if (!tagsMutation.isPending) setTagsOpen(false); }}
      >
        <TagEditor key={id}
          initialTags={workitem.tags ?? []}
          options={tagOptions ?? []}
          saving={tagsMutation.isPending}
          onSave={async (tags) => {
            await tagsMutation.mutateAsync({ tags });
            setTagsOpen(false);
          }}
          onCancel={() => setTagsOpen(false)}
          autoFocus
        />
      </Modal>
    </div>
  );
}
