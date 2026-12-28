import { appendContextBlock, buildQuestionContext } from '@/features/workitem/clarification/continueQuestion';
import { conversationNotice } from '@/features/workitem/clarification/conversationNotice';
import { questionRefreshSignature } from '@/features/workitem/clarification/answerHistory';
import { hiddenFailedOutboundTurnIds } from '@/features/workitem/clarification/hooks';
import { AnswerDeliveryStatus } from "@/features/workitem/clarification/cards/AnswerDeliveryStatus";
import { useTranslation } from 'react-i18next';
import { i18n } from '@/shared/i18n';
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type MouseEvent, type PointerEvent } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Input, Spin, Switch, Tag, message } from 'antd';
import type { TextAreaRef } from 'antd/es/input/TextArea';
import { PictureOutlined, StopOutlined, HolderOutlined, FullscreenOutlined, CompressOutlined, LockOutlined, ReloadOutlined } from '@ant-design/icons';
import { AwStrokeIcon } from '@/shared/ui/AwStrokeIcon';
import { useAuthStore } from '@/shared/auth/store';
import { useDisplayMode } from '@/shared/layout/DisplayModeProvider';
import { isChiefRoute } from '@/shared/layout/chiefRoute';
import { useRealtime } from '@/shared/realtime/useRealtime';
import { useLocale } from '@/shared/i18n/LocaleProvider';
import { AutoConversationTurnContent, ConversationTurnCopyButton, readConversationTurnText } from '@/shared/ui/AutoConversationTurnContent';
import { useConversationTurnHistory } from '@/shared/ui/useConversationTurnHistory';
import { composeQuotedContent } from '@/shared/ui/quote-block';
import { QuoteCard, QuotePill, useTextQuote } from '@/shared/ui/TextQuote';
import { ChiefTurnEvents } from './ChiefTurnEvents';
import { ChiefSetupPanel } from './ChiefSetupPanel';
import { ChiefGuidedSetup } from './ChiefGuidedSetup';
import { ElicitationWizard } from '@/features/workitem/clarification/cards/ElicitationWizard';
import type { ElicitationReply } from '@/features/workitem/clarification/cards/ElicitationCard';
import type { QuestionHistoryEntry } from '@/features/workitem/clarification/answerHistory';
import type { ClarificationElicitation } from '@/features/workitem/clarification/types';
import { ApiError, ErrorCodes } from '@/shared/types/common';
import { buildExecutorLaunchCommand } from '@/features/executor/api';
import { formatDateTime } from '@/shared/i18n/format';
import * as api from './api';
import { platformAgentIssue, usePlatformAgentStatus } from '@/features/agent/usePlatformAgentStatus';
import { ChiefIcon } from './ChiefIcon';
import { ChiefWelcome } from './ChiefWelcome';
import { ChiefActionPlan } from './ChiefActionPlan';
import { GuideStrip } from '@/features/workspaceGuide/GuideStrip';
import { copyTextToClipboard } from '@/shared/lib/clipboard';
import { filesFromClipboard } from '@/shared/lib/documentUpload';
import { IMAGE_ACCEPT, validateImageSelection } from './imageUpload';
import { createUuidV4 } from '@/shared/lib/uuid';
import { chiefDraftCache, type DraftSnapshot, type PendingDraftMessage } from './chiefDrafts';
import {
  emitGuideEvent,
  registerGuideSendPreparation,
  publishChiefPanelOpen,
  subscribeChiefClosePanel,
  subscribeChiefOpenPanel,
  useGuideRuntime,
} from '@/features/workspaceGuide/bridge';
import './chiefOfStaff.css';

interface Preference { conversationId: number | null; x: number; y: number; width: number; height: number; docked: boolean; expanded: boolean; }
const INBOUND = 'IN';
const QUEUED = 'QUEUED';
const CANCELED = 'CANCELED';
const PENDING = 'PENDING';
const pageKeys = {
  workitems: 'pages.workitems', agents: 'pages.agents', sdlcs: 'pages.sdlcs', repos: 'pages.repos',
  skills: 'pages.skills', memories: 'pages.memories', executors: 'pages.executors', overview: 'pages.overview',
  'scheduled-tasks': 'pages.scheduledTasks', 'scheduled-task-runs': 'pages.scheduledTaskRuns',
  executions: 'pages.executions', 'status-templates': 'pages.statusTemplates', integrations: 'pages.integrations',
  evolution: 'pages.evolution', 'audit-logs': 'pages.auditLogs', settings: 'pages.settings', helpCenter: 'pages.help', profile: 'pages.profile',
} as const;
const defaults: Preference = { conversationId: null, x: 20, y: 20, width: 440, height: 620, docked: false, expanded: false };
const DRAG_THRESHOLD = 4;
const PANEL_LAUNCH_GAP = 48;
type DragAxis = 'both' | 'vertical';
function clampPosition(x: number, y: number, docked: boolean, expanded: { width: number; height: number } | null) {
  const maxX = Math.max(0, window.innerWidth - (expanded ? expanded.width : 180));
  const maxY = Math.max(0, window.innerHeight - (expanded ? expanded.height + 64 : 80));
  return { x: docked ? 0 : Math.min(Math.max(0, x), maxX), y: Math.min(Math.max(0, y), maxY) };
}
function sizeBounds(viewport: { width: number; height: number }) {
  return {
    width: Math.max(340, Math.min(Math.round(viewport.width * .9), viewport.width - 24)),
    height: Math.max(400, Math.min(Math.round(viewport.height * .9), viewport.height - 64)),
  };
}
function preference(key: string): Preference {
  try {
    const value = JSON.parse(localStorage.getItem(key) || '{}') as Partial<Preference>;
    const bounds = sizeBounds({ width: window.innerWidth, height: window.innerHeight });
    return { conversationId: typeof value.conversationId === 'number' ? value.conversationId : null,
      x: Number.isFinite(value.x) ? Math.max(0, value.x!) : 20, y: Number.isFinite(value.y) ? Math.max(0, value.y!) : 20,
      width: Number.isFinite(value.width) ? Math.min(bounds.width, Math.max(340, value.width!)) : 440,
      height: Number.isFinite(value.height) ? Math.min(bounds.height, Math.max(400, value.height!)) : 620,
      docked: value.docked === true, expanded: value.expanded === true };
  } catch { return defaults; }
}
export function wideResizeExit(
  rect: { width: number; height: number; right: number; bottom: number },
  baseline: { width: number; height: number } | null,
  viewport: { width: number; height: number },
  docked: boolean,
) {
  const width = Math.round(rect.width); const height = Math.round(rect.height);
  if (!baseline || (Math.abs(width - baseline.width) <= 2 && Math.abs(height - baseline.height) <= 2)) return null;
  const bounds = sizeBounds(viewport);
  const bounded = { width: Math.min(bounds.width, Math.max(340, width)), height: Math.min(bounds.height, Math.max(400, height)) };
  const maxX = Math.max(0, viewport.width - bounded.width);
  const maxY = Math.max(0, viewport.height - bounded.height - 64);
  return { ...bounded,
    x: docked ? 0 : Math.min(Math.max(0, Math.round(viewport.width - rect.right)), maxX),
    // .aw-chief-panel sits 48px above the launcher, so the root offset needs that gap to keep the panel still
    y: Math.min(Math.max(0, Math.round(viewport.height - rect.bottom - PANEL_LAUNCH_GAP)), maxY) };
}
function parseJsonObject(value: unknown) {
  if (typeof value !== 'string') return value ?? {};
  try { return JSON.parse(value || '{}') as unknown; } catch { return {}; }
}
const retryableContinuationStatuses = new Set(['FAILED', 'CANCELED']);
function planOrder(left: api.ActionPlan, right: api.ActionPlan) {
  const a = Number(left.id); const b = Number(right.id);
  if (Number.isFinite(a) && Number.isFinite(b) && a !== b) return a - b;
  return left.id.localeCompare(right.id);
}

export function ChiefOfStaff({ hideLauncher = false }: { hideLauncher?: boolean }) {
  const userId = useAuthStore(s => s.user?.id);
  const workspaceId = useAuthStore(s => s.currentWorkspace?.id);
  if (!userId || !workspaceId) return null;
  return <Assistant key={`${userId}:${workspaceId}`} userId={userId} workspaceId={workspaceId} hideLauncher={hideLauncher} draftCache={chiefDraftCache(userId)} />;
}
function Assistant({ userId, workspaceId, hideLauncher, draftCache }: { userId: number; workspaceId: number; hideLauncher: boolean; draftCache: Map<number, DraftSnapshot> }) {
  const { t } = useTranslation('chiefOfStaff');
  const { t: workitemT } = useTranslation('workitem');
  const location = useLocation();
  const navigate = useNavigate();
  const { isMobile } = useDisplayMode();
  const fullPage = isChiefRoute(location.pathname);
  const contextPathRef = useRef(draftCache.get(workspaceId)?.contextPath ?? location.pathname);
  if (!fullPage) contextPathRef.current = location.pathname;
  const contextPath = contextPathRef.current;
  const presentation = useRef({ isMobile, fullPage, location, navigate });
  presentation.current = { isMobile, fullPage, location, navigate };
  const queryClient = useQueryClient();
  const admin = useAuthStore(s => s.hasAccess('ADMIN'));
  const canWrite = useAuthStore(s => s.hasAccess('READ_WRITE'));
  // 浮标与面板头部共用执行器状态：未就绪时角标变琥珀色并写明原因。
  const statusIssue = platformAgentIssue(usePlatformAgentStatus().data?.state);
  const preferenceKey = `chief-of-staff:${userId}:${workspaceId}`;
  const [prefs, setPrefs] = useState(() => preference(preferenceKey));
  // 入口策略 B：顶栏入口与右下浮标双入口常驻（原型 35 五节已选定）。
  const [narrow, setNarrow] = useState(() => typeof window.matchMedia === 'function' && window.matchMedia('(max-width: 600px)').matches);
  const [images, setImages] = useState<api.ConversationImage[]>(() => draftCache.get(workspaceId)?.images ?? []);
  const filePicker = useRef<HTMLInputElement>(null);
  const [floatingOpen, setOpen] = useState(false);
  const open = fullPage || (!isMobile && floatingOpen);
  // 顶栏入口的主色弱底只在面板打开时出现（原型 35 一节）。
  useEffect(() => { publishChiefPanelOpen(open); return () => publishChiefPanelOpen(false); }, [open]);
  const [floatingHistory, setFloatingHistory] = useState(false);
  const history = fullPage ? (location.state as { chiefHistory?: boolean } | null)?.chiefHistory === true : floatingHistory;
  function setHistory(next: boolean) {
    const current = presentation.current;
    if (current.fullPage) {
      if (!next && !(current.location.state as { chiefHistory?: boolean } | null)?.chiefHistory) return;
      current.navigate({ pathname: current.location.pathname, search: current.location.search, hash: current.location.hash }, {
        replace: !next, state: { ...current.location.state, chiefHistory: next },
      });
    } else setFloatingHistory(next);
  }
  const [archived, setArchived] = useState(false);
  const [historyPage, setHistoryPage] = useState(1);
  const [context, setContext] = useState(draftCache.get(workspaceId)?.context ?? true);
  const [draft, setDraft] = useState(() => draftCache.get(workspaceId)?.draft ?? '');
  const [rename, setRename] = useState<string | null>(null);
  const [clientKind, setClientKind] = useState('QODER_CLI');
  const [command, setCommand] = useState<string | null>(null);
  const [os, setOs] = useState<'posix' | 'windows'>('posix');
  const pendingMessage = useRef<PendingDraftMessage | null>(draftCache.get(workspaceId)?.pendingMessage ?? null);
  const scenarioSending = useRef(false);
  // 双击或回车连发会在 isPending 回渲染前再次进入发送，用同步锁保证一次只提交一条。
  const sendLock = useRef(false);
  // 引导发送前预留的去重标识；同一次发送的重试必须复用它，成功后清空。
  const reservedClientMessageId = useRef<string | null>(draftCache.get(workspaceId)?.reservedClientMessageId ?? null);
  // 引导已创建的会话：重复准备发送时复用，不新建第二个初始化对话。
  const reservedConversationId = useRef<number | null>(draftCache.get(workspaceId)?.reservedConversationId ?? null);
  // Keep retry identity with the in-memory draft; restoring text alone could submit a second message.
  useLayoutEffect(() => {
    draftCache.set(workspaceId, { draft, images, pendingMessage: pendingMessage.current,
      reservedClientMessageId: reservedClientMessageId.current, reservedConversationId: reservedConversationId.current, contextPath, context });
  });
  const draftRef = useRef(draft);
  const imagesRef = useRef<api.ConversationImage[]>(images);
  const prefillRef = useRef<{ defaultText: string } | null>(null);
  const setupRef = useRef<api.SetupStatus | undefined>(undefined);
  const guideRuntime = useGuideRuntime();
  const guided = guideRuntime.active && guideRuntime.workspaceId === workspaceId;
  const guideConfiguring = guided && guideRuntime.stage === 1;
  const guidedRef = useRef(false);
  guidedRef.current = guided;
  const [waitEpoch, setWaitEpoch] = useState(0);
  const [waitExpired, setWaitExpired] = useState(false);
  const waitStartedAt = useRef<number | null>(null);
  const guidedWaiting = guided && guideRuntime.stage === 1 && guideRuntime.substep === 1;
  const { locale } = useLocale();
  const { t: guideT } = useTranslation('workspaceGuide');
  const panel = useRef<HTMLDivElement>(null);
  const wideBaseline = useRef<{ width: number; height: number } | null>(null);
  const suppressResizeUntil = useRef(0);
  const pendingResize = useRef(false);
  const followLatest = useRef(true);
  const scroll = useRef<HTMLDivElement>(null);
  const inputRef = useRef<TextAreaRef>(null);
  const planNodes = useRef(new Map<string, HTMLElement>());
  const followContent = useCallback(() => {
    const element = scroll.current;
    if (element && followLatest.current) element.scrollTop = element.scrollHeight;
  }, []);
  const suppressClick = useRef(false);
  const dragPointer = useRef<number | null>(null);
  const scopedKey = useMemo(() => ['chiefOfStaff', userId, workspaceId], [userId, workspaceId]);
  const conversationKey = [...scopedKey, 'conversation', prefs.conversationId];
  const listKey = [...scopedKey, 'list', archived, historyPage];
  const plansKey = [...scopedKey, 'plans', prefs.conversationId];
  const setup = useQuery({
    queryKey: [...scopedKey, 'setup'],
    queryFn: api.setupStatus,
    enabled: open,
    refetchInterval: open ? (guidedWaiting && waitExpired ? false : 5000) : false,
  });
  const conversations = useQuery({ queryKey: listKey, queryFn: () => api.listConversations(archived, historyPage), enabled: open && history });
  const conversation = useQuery({ queryKey: conversationKey, queryFn: () => api.getConversation(prefs.conversationId!), enabled: open && prefs.conversationId !== null, retry: false, refetchInterval: open ? 3000 : false });
  const turnHistory = useConversationTurnHistory({ base: `/api/platform/conversations/${prefs.conversationId}`, conversationId: prefs.conversationId, snapshot: conversation.data, enabled: open });
  const { t: sharedT } = useTranslation('shared');
  const historyLatestLabel = sharedT('conversationContent.latest');
  const plans = useQuery({ queryKey: plansKey, queryFn: () => api.getPlans(prefs.conversationId!), enabled: open && prefs.conversationId !== null, refetchInterval: open ? 2500 : false });
  const currentConversationId = useRef(prefs.conversationId);
  currentConversationId.current = prefs.conversationId;
  const [liveSettledQuestions, setLiveSettledQuestions] = useState(() => ({
    conversationId: prefs.conversationId, turns: new Map<number, ReadonlySet<string>>(),
  }));
  // 渲染期不写 state：换会话后旧轮次的结算集合直接按会话 id 作废，下一次上报会重建。
  const recordSettledQuestions = useCallback((conversationId: number, turnId: number, requestIds: readonly string[]) => {
    if (currentConversationId.current !== conversationId) return;
    setLiveSettledQuestions(previous => {
      if (currentConversationId.current !== conversationId) return previous;
      const identities = new Set(requestIds);
      const existing = previous.conversationId === conversationId ? previous.turns.get(turnId) : undefined;
      if ((!existing && identities.size === 0) || (existing?.size === identities.size
          && [...identities].every(identity => existing.has(identity)))) return previous;
      // Replace this turn's derived window; never accumulate a second copy of event history.
      const turns = new Map(previous.conversationId === conversationId ? previous.turns : []);
      if (identities.size) turns.set(turnId, identities); else turns.delete(turnId);
      return { conversationId, turns };
    });
  }, []);
  const processing = conversation.data?.processingStatus === 'PROCESSING' || conversation.data?.processingStatus === 'QUEUED';
  // 只读成员与非 owner 不可操作；owner 未加载时不误判。
  const canOperateConversation = canWrite && conversation.data?.owner !== false;
  // 停止只撤当前 PROCESSING 轮次；QUEUED 时撤队头会误删排队消息。
  const stoppable = canOperateConversation && conversation.data?.processingStatus === 'PROCESSING'
    && conversation.data?.cancelSupported === true && conversation.data?.processingTurnId != null;
  // 计数取最新详情快照，避免历史分页窗口变化导致数量漂移。
  const queuedCount = (conversation.data?.turns ?? [])
    .filter(turn => turn.direction === INBOUND && turn.status === QUEUED).length;
  const refresh = useCallback(() => {
    void queryClient.invalidateQueries({ queryKey: scopedKey, predicate: query => query.queryKey[3] !== 'turnEvents' });
  }, [queryClient, scopedKey]);
  const seenPendingQuestions = useRef(new Map<string, ClarificationElicitation>());
  useEffect(() => {
    // 切换会话后重新开始：旧会话的卡片只能从历史里「继续回答」，不能再次自动弹出。
    seenPendingQuestions.current = new Map();
  }, [prefs.conversationId]);
  useEffect(() => {
    if (prefs.conversationId === null) return;
    for (const card of conversation.data?.pendingElicitations ?? []) {
      seenPendingQuestions.current.set(`${prefs.conversationId}:${card.requestId}`, card);
    }
  }, [conversation.data?.pendingElicitations, prefs.conversationId]);
  const [expiredQuestions, setExpiredQuestions] = useState(() => ({
    conversationId: prefs.conversationId,
    cards: [] as ClarificationElicitation[],
    dismissed: new Set<string>(),
  }));
  if (expiredQuestions.conversationId !== prefs.conversationId) {
    setExpiredQuestions({ conversationId: prefs.conversationId, cards: [], dismissed: new Set() });
  }
  const recordExpiredQuestions = useCallback((conversationId: number, _turnId: number, requestIds: readonly string[]) => {
    if (currentConversationId.current !== conversationId || requestIds.length === 0) return;
    setExpiredQuestions(previous => {
      if (previous.conversationId !== conversationId) return previous;
      const cards = [...previous.cards];
      for (const requestId of requestIds) {
        if (previous.dismissed.has(requestId) || cards.some(card => card.requestId === requestId)) continue;
        // 只保留本次会话亲眼见过的待答卡片：历史里早已过期的卡片由「继续回答」入口承担。
        const card = seenPendingQuestions.current.get(`${conversationId}:${requestId}`);
        if (card) cards.push(card);
      }
      return cards.length === previous.cards.length ? previous : { ...previous, cards };
    });
  }, []);
  const dismissExpiredQuestion = useCallback((conversationId: number, requestId: string) => {
    setExpiredQuestions(previous => {
      if (previous.conversationId !== conversationId
          || (previous.dismissed.has(requestId)
            && !previous.cards.some(card => card.requestId === requestId))) return previous;
      const dismissed = new Set(previous.dismissed);
      dismissed.add(requestId);
      return {
        ...previous,
        cards: previous.cards.filter(card => card.requestId !== requestId),
        dismissed,
      };
    });
  }, []);
  const [sendingQuestionId, setSendingQuestionId] = useState<string | null>(null);
  const sendQuestionText = useCallback(async (conversationId: number, requestId: string, text: string) => {
    if (!text.trim()) return false;
    setSendingQuestionId(requestId);
    try {
      await api.sendMessage(conversationId, text, createUuidV4(), null);
      dismissExpiredQuestion(conversationId, requestId);
      refresh();
      return true;
    } catch (error) {
      void message.error(error instanceof Error ? error.message : String(error));
      return false;
    } finally {
      setSendingQuestionId(null);
    }
  }, [dismissExpiredQuestion, refresh]);
  const replyQuestion = useMutation({
    mutationFn: ({ conversationId, requestId, reply }: {
      conversationId: number; requestId: string; reply: ElicitationReply;
    }) => api.replyElicitation(conversationId, requestId, reply.action, reply.content),
    onSuccess: refresh,
    onError: (error: Error, variables) => {
      if (error instanceof ApiError && error.code === ErrorCodes.CONFLICT
          && variables.reply.action === 'accept' && variables.reply.text) {
        void sendQuestionText(variables.conversationId, variables.requestId, variables.reply.text);
        return;
      }
      void message.error(error.message);
    },
  });
  const [historyQuestion, setHistoryQuestion] = useState<QuestionHistoryEntry | null>(null);
  useEffect(() => { setHistoryQuestion(null); }, [prefs.conversationId]);
  const refreshTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const scheduleRefresh = useCallback(() => {
    if (refreshTimer.current !== null) return;
    refreshTimer.current = setTimeout(() => { refreshTimer.current = null; refresh(); }, 300);
  }, [refresh]);
  useEffect(() => () => { if (refreshTimer.current !== null) clearTimeout(refreshTimer.current); }, []);
  useRealtime(prefs.conversationId ? `conversation:${prefs.conversationId}` : null, { enabled: open, onEvent: scheduleRefresh, onReconnect: refresh });
  useEffect(() => { try { localStorage.setItem(preferenceKey, JSON.stringify(prefs)); } catch { /* preference storage is optional */ } }, [prefs, preferenceKey]);

  useEffect(() => { draftRef.current = draft; }, [draft]);
  useEffect(() => { imagesRef.current = images; }, [images]);
  useEffect(() => { setupRef.current = setup.data; }, [setup.data]);

  // 引导打开 Chief：同一实例，按请求切换 expanded、复用引导会话并按需预填提示词。
  useEffect(() => subscribeChiefOpenPanel(request => {
    // 引导期间忽略用户入口：顶栏/浮标打开的是同一个 Chief，但会与引导阶段面板抢表面。
    if (request.source === 'user' && guidedRef.current) return;
    if (presentation.current.isMobile && !presentation.current.fullPage) presentation.current.navigate('/chief');
    setOpen(true);
    setHistory(false);
    // 引导不接管展开态：沿用用户自己的窗口位置与尺寸，需要全屏由用户自行切换。
    if (request.source !== 'guide' && request.expanded) setPrefs(current => ({ ...current, expanded: true }));
    // 引导阶段 1 不带会话：清掉上次残留的会话，避免打开时请求已删除的会话报「会话不存在或无权访问」。
    if (request.conversationId !== null) setPrefs(current => ({ ...current, conversationId: request.conversationId }));
    else if (request.prefill !== null || request.source === 'guide') setPrefs(current => ({ ...current, conversationId: null }));
    if (request.clientMessageId !== null) reservedClientMessageId.current = request.clientMessageId;
    if (request.prefill !== null) {
      const accepted = draftRef.current.trim() === '' && imagesRef.current.length === 0;
      if (accepted) {
        setDraft(request.prefill);
        prefillRef.current = { defaultText: request.prefill };
      }
      request.onPrefillResult?.(accepted);
    }
  }), []);

  useEffect(() => subscribeChiefClosePanel(() => {
    setOpen(false);
    setPrefs(current => ({ ...current, expanded: false }));
  }), []);

  // 切换语言只替换尚未编辑的默认提示词；用户编辑过的草稿保持原样。
  useEffect(() => {
    const prefill = prefillRef.current;
    if (!prefill || draftRef.current !== prefill.defaultText) return;
    const next = guideT('prompt.initial');
    if (next !== prefill.defaultText) {
      prefillRef.current = { defaultText: next };
      setDraft(next);
    }
  }, [locale, guideT]);

  useEffect(() => {
    registerGuideSendPreparation(async existingConversationId => {
      // 刷新后直接恢复阶段 3 时 setup 查询可能尚未加载，按需现取一次再创建会话。
      const setupData = setupRef.current ?? await api.setupStatus();
      const agentId = setupData?.agentId;
      if (!agentId) throw new Error('Chief is not configured');
      let conversationId: number;
      if (existingConversationId !== null) {
        conversationId = existingConversationId;
        reservedConversationId.current = conversationId;
      } else if (reservedConversationId.current !== null) {
        conversationId = reservedConversationId.current;
      } else {
        const created = await api.createConversation(agentId);
        const current = useAuthStore.getState();
        if (current.user?.id !== userId || current.currentWorkspace?.id !== workspaceId) {
          throw new Error('workspace changed');
        }
        conversationId = created.id;
        reservedConversationId.current = conversationId;
      }
      const messageId = reservedClientMessageId.current ?? createUuidV4();
      reservedClientMessageId.current = messageId;
      setPrefs(current => ({ ...current, conversationId }));
      return { conversationId, clientMessageId: messageId };
    });
    return () => registerGuideSendPreparation(null);
  }, [userId, workspaceId]);

  // 阶段 1 只在真实 setup.ready 后通知引导进入初始化阶段；点击“我已启动”本身不推进。
  useEffect(() => {
    if (guided && guideRuntime.stage === 1 && setup.data?.ready) {
      emitGuideEvent({ type: 'setup-ready' });
    }
  }, [guided, guideRuntime.stage, setup.data?.ready]);

  // 等待在线：5 秒刷新由 setup 查询负责，2 分钟后停止自动刷新并提示手动重试。
  useEffect(() => {
    if (!guidedWaiting) {
      waitStartedAt.current = null;
      setWaitExpired(false);
      return;
    }
    waitStartedAt.current = Date.now();
    setWaitExpired(false);
    const timer = window.setInterval(() => {
      if (waitStartedAt.current !== null && Date.now() - waitStartedAt.current >= 120000) {
        setWaitExpired(true);
      }
    }, 5000);
    return () => window.clearInterval(timer);
  }, [guidedWaiting, waitEpoch]);
  const clampPrefs = useCallback((x: number, y: number, docked: boolean) =>
    clampPosition(x, y, docked, open ? { width: prefs.width, height: prefs.height } : null), [open, prefs.width, prefs.height]);
  useEffect(() => {
    if (typeof window.matchMedia !== 'function') return;
    const query = window.matchMedia('(max-width: 600px)');
    const update = (event: MediaQueryListEvent) => setNarrow(event.matches);
    setNarrow(query.matches);
    query.addEventListener('change', update);
    return () => query.removeEventListener('change', update);
  }, []);
  useEffect(() => {
    if (fullPage) return;
    const clamp = () => {
      pendingResize.current = false;
      suppressResizeUntil.current = Date.now() + 150;
      setPrefs(p => ({ ...p, ...clampPrefs(p.x, p.y, p.docked) }));
    };
    clamp(); window.addEventListener('resize', clamp); return () => window.removeEventListener('resize', clamp);
  }, [clampPrefs, fullPage]);
  useEffect(() => {
    if (fullPage || !open || !panel.current || typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(entries => {
      const rect = entries[0]?.target.getBoundingClientRect(); if (!rect) return;
      if (!prefs.expanded) {
        setPrefs(p => ({ ...p, width: Math.round(rect.width), height: Math.round(rect.height) }));
        return;
      }
      if (Date.now() < suppressResizeUntil.current) {
        wideBaseline.current = { width: Math.round(rect.width), height: Math.round(rect.height) };
        return;
      }
      const exit = wideResizeExit(rect, wideBaseline.current, { width: window.innerWidth, height: window.innerHeight }, prefs.docked);
      if (!exit) {
        if (!wideBaseline.current) wideBaseline.current = { width: Math.round(rect.width), height: Math.round(rect.height) };
        return;
      }
      // 拖拽期间的尺寸每帧都在变，等指针抬起后再按最终几何退出宽屏
      pendingResize.current = true;
    });
    observer.observe(panel.current); return () => observer.disconnect();
  }, [open, prefs.expanded, prefs.docked, fullPage]);
  useEffect(() => {
    if (fullPage || !open || !prefs.expanded) return;
    const finish = () => {
      if (!pendingResize.current || !panel.current) return;
      pendingResize.current = false;
      const rect = panel.current.getBoundingClientRect();
      const exit = wideResizeExit(rect, wideBaseline.current, { width: window.innerWidth, height: window.innerHeight }, prefs.docked);
      if (!exit) return;
      wideBaseline.current = null;
      setPrefs(p => ({ ...p, ...exit, expanded: false }));
    };
    window.addEventListener('pointerup', finish, true);
    window.addEventListener('pointercancel', finish, true);
    return () => { window.removeEventListener('pointerup', finish, true); window.removeEventListener('pointercancel', finish, true); };
  }, [open, prefs.expanded, prefs.docked, fullPage]);
  useLayoutEffect(() => {
    pendingResize.current = false;
    if (fullPage || !open || !prefs.expanded || !panel.current) return;
    const rect = panel.current.getBoundingClientRect();
    wideBaseline.current = { width: Math.round(rect.width), height: Math.round(rect.height) };
    suppressResizeUntil.current = Date.now() + 200;
  }, [open, prefs.expanded, fullPage]);
  useEffect(() => {
    if (fullPage || !open || !prefs.expanded) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'Escape' || event.defaultPrevented || event.isComposing || event.keyCode === 229) return;
      // 引导进行中时 Escape 由引导层处理，不能顺手退出 Chief 全屏。
      if (guidedRef.current) return;
      const inside = event.target instanceof Node && !!panel.current?.contains(event.target);
      if (!inside && document.activeElement !== document.body) return;
      setPrefs(p => ({ ...p, expanded: false }));
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [open, prefs.expanded, fullPage]);
  // 引导面板是唯一表面：Tab 循环留在面板内，避免焦点跑到蒙版下的页面。
  useEffect(() => {
    if (!guided || !open) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'Tab' || !panel.current) return;
      const focusables = Array.from(panel.current.querySelectorAll<HTMLElement>(
        'a[href], button:not([disabled]), textarea:not([disabled]), input:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])',
      ));
      if (!focusables.length) {
        event.preventDefault();
        return;
      }
      const first = focusables[0];
      const last = focusables[focusables.length - 1];
      const active = document.activeElement;
      const outside = !(active instanceof Node) || !panel.current.contains(active);
      if (!event.shiftKey && (outside || active === last)) {
        event.preventDefault();
        first.focus();
      } else if (event.shiftKey && (outside || active === first)) {
        event.preventDefault();
        last.focus();
      }
    };
    window.addEventListener('keydown', onKeyDown, true);
    return () => window.removeEventListener('keydown', onKeyDown, true);
  }, [guided, open]);
  useLayoutEffect(() => {
    if (open) followLatest.current = true;
  }, [open]);
  useLayoutEffect(() => {
    followContent();
  }, [conversation.data, plans.data, open, followContent]);
  useEffect(() => { followLatest.current = true; }, [prefs.conversationId]);
  const perform = useMutation({ mutationFn: async (action: () => Promise<unknown>) => action(), onSuccess: refresh,
    onError: (error: Error) => { void message.error(error.message); } });
  const canUseConversation = prefs.conversationId ? (conversation.data?.canContinue ?? setup.data?.ready ?? false) : !!setup.data?.ready;
  // 撤回排队轮次：文本（含已序列化的引用块）原样回填，附件不恢复。
  const withdraw = useMutation({
    mutationFn: (turn: { conversationId: number; id: number; content: string; contentHasMore?: boolean }) =>
      api.cancelTurn(turn.conversationId, turn.id),
    onSuccess: async (_result, turn) => {
      refresh();
      // 切换会话后不得把旧会话的撤回结果回填到新会话。
      if (currentConversationId.current !== turn.conversationId) return;
      // 历史快照超长会截断；撤回要回填完整原文，按轮次内容接口补齐。
      const content = turn.contentHasMore
        ? await readConversationTurnText(`/api/platform/conversations/${turn.conversationId}`,
          turn.conversationId, turn.id, new AbortController().signal).catch(() => turn.content)
        : turn.content;
      if (currentConversationId.current !== turn.conversationId) return;
      // 先清活动引用卡，避免回填文本里的序列化引用与旧引用叠加成两份。
      removeQuote();
      setDraft(content);
      inputRef.current?.focus();
    },
    onError: (_error, turn) => {
      if (currentConversationId.current === turn.conversationId) void message.error(t('withdrawFailed'));
    },
  });
  const submit = useMutation({ mutationFn: async (preset: string | void) => {
    const text = preset ?? draft;
    const body = text.trim();
    if (!canWrite || (!prefs.conversationId && !setup.data?.agentId) || !canUseConversation || (!body && !images.length && !quote)) return;
    if (preset !== undefined) setDraft(preset);
    let id = prefs.conversationId;
    if (id === null) {
      id = (await api.createConversation(setup.data!.agentId!)).id;
      const current = useAuthStore.getState();
      if (current.user?.id !== userId || current.currentWorkspace?.id !== workspaceId) return;
      setPrefs(p => ({ ...p, conversationId: id }));
    }
    // 引用块与正文用空行分隔，保证渲染成独立引用段落；失败路径不清引用，可直接重试。
    const content = composeQuotedContent(quote, body) || t('imageOnlyMessage');
    if (!pendingMessage.current || pendingMessage.current.content !== content || JSON.stringify(pendingMessage.current.imageIds) !== JSON.stringify(images.map(image => image.id))) pendingMessage.current = { content, id: reservedClientMessageId.current ?? createUuidV4(), path: context ? contextPath : null, imageIds: images.map(image => image.id) };
    followLatest.current = true;
    turnHistory.returnLatest();
    const pending = pendingMessage.current;
    if (pending.imageIds.length) await api.sendMessage(id, pending.content, pending.id, pending.path, pending.imageIds);
    else await api.sendMessage(id, pending.content, pending.id, pending.path);
    const sent = { conversationId: id, clientMessageId: pending.id };
    pendingMessage.current = null; reservedClientMessageId.current = null; setDraft(''); setImages([]); removeQuote(); setHistory(false); refresh();
    emitGuideEvent({ type: 'send-succeeded', ...sent });
  }, onError: (error: Error) => { void message.error(error.message); emitGuideEvent({ type: 'send-failed' }); },
    onSettled: () => { scenarioSending.current = false; sendLock.current = false; } });
  const upload = useMutation({ mutationFn: async (files: File[]) => {
    if (!canWrite || !canUseConversation || conversation.data?.archivedAt || conversation.error) return;
    const verdict = validateImageSelection(files, { existingCount: images.length, existingTotalBytes: images.reduce((sum, image) => sum + image.size, 0) });
    if (!verdict.ok) throw new Error(verdict.message);
    let id = prefs.conversationId;
    if (id === null) {
      id = (await api.createConversation(setup.data!.agentId!)).id;
      const current = useAuthStore.getState();
      if (current.user?.id !== userId || current.currentWorkspace?.id !== workspaceId) return;
      setPrefs(p => ({ ...p, conversationId: id }));
    }
    for (const file of files) {
      const image = await api.uploadImage(id, file);
      setImages(current => [...current, image]);
    }
  }, onError: (error: Error) => { void message.error(error.message); } });
  function sendNow() {
    if (sendLock.current || inputDisabled) return;
    sendLock.current = true;
    submit.mutate();
  }
  function toggleDock(event: MouseEvent<HTMLButtonElement>) {
    if (suppressClick.current) { suppressClick.current = false; return; }
    const docking = !prefs.docked;
    setPrefs(previous => ({ ...previous, docked: !previous.docked, x: previous.docked ? previous.x : 0 }));
    // 收起后释放按钮焦点，否则 :focus-within 探出规则会钉住收起态（Chrome 点击/触屏激活保留焦点）
    if (docking) event.currentTarget.blur();
  }
  function togglePuck() {
    if (suppressClick.current) { suppressClick.current = false; return; }
    setOpen(value => !value);
  }
  function beginDrag(event: PointerEvent<HTMLElement>, axis: DragAxis) {
    if (fullPage || prefs.expanded || guidedRef.current) return;
    if (event.button !== 0 || dragPointer.current !== null) return;
    const button = (event.target as HTMLElement).closest('button');
    if (button && button !== event.currentTarget) return;
    const element = event.currentTarget;
    const pointerId = event.pointerId;
    const start = { clientX: event.clientX, clientY: event.clientY, x: prefs.x, y: prefs.y, moved: false };
    dragPointer.current = pointerId;
    element.setPointerCapture(pointerId);
    const move = (e: globalThis.PointerEvent) => {
      if (e.pointerId !== pointerId) return;
      const dx = e.clientX - start.clientX;
      const dy = e.clientY - start.clientY;
      if (!start.moved && Math.hypot(dx, dy) <= DRAG_THRESHOLD) return;
      start.moved = true;
      suppressClick.current = true;
      const next = clampPosition(axis === 'vertical' ? 0 : start.x - dx, start.y - dy, prefs.docked, open ? { width: prefs.width, height: prefs.height } : null);
      setPrefs(p => ({ ...p, x: next.x, y: next.y }));
    };
    const stop = (e: globalThis.PointerEvent) => {
      if (e.pointerId !== pointerId) return;
      element.removeEventListener('pointermove', move);
      element.removeEventListener('pointerup', stop);
      element.removeEventListener('pointercancel', stop);
      try { element.releasePointerCapture(pointerId); } catch { /* pointer capture may already be released */ }
      dragPointer.current = null;
      if (start.moved) window.setTimeout(() => { suppressClick.current = false; }, 0);
    };
    element.addEventListener('pointermove', move);
    element.addEventListener('pointerup', stop);
    element.addEventListener('pointercancel', stop);
  }
  const contextMatch = contextPath.match(/^\/([^/]+)\/(\d+)/);
  const routeKind = contextPath.split('/')[1];
  const pageKey = pageKeys[(routeKind === 'help' ? 'helpCenter' : routeKind) as keyof typeof pageKeys];
  const pageLabel = t(pageKey || 'pages.other');
  const contextLabel = contextMatch ? t('resourceContext', { resource: pageLabel, id: contextMatch[2] }) : pageLabel;
  const canContinue = canWrite && !processing && !submit.isPending && !upload.isPending && !perform.isPending
    && !replyQuestion.isPending && sendingQuestionId === null
    && canUseConversation && !conversation.data?.archivedAt && !conversation.error;
  const [retryingInboundId, setRetryingInboundId] = useState<number | null>(null);
  const hiddenFailedOutbound = useMemo(
    () => hiddenFailedOutboundTurnIds(conversation.data?.turns ?? [], retryingInboundId),
    [conversation.data?.turns, retryingInboundId],
  );
  // 只给最新一条失败的用户消息提供重试，且只有会话 Owner 能操作。
  const latestInbound = [...(conversation.data?.turns ?? [])].reverse()
    .find(turn => turn.direction === INBOUND);
  const retryableTurnId = latestInbound && canWrite && conversation.data?.owner === true
    && !processing && canUseConversation && !conversation.data?.archivedAt && !conversation.error
    && (latestInbound.status ?? '').toUpperCase() === 'FAILED'
    && !(conversation.data?.turns ?? []).some(turn => turn.direction === INBOUND
      && (turn.status === 'PROCESSING' || turn.status === 'QUEUED'))
    ? latestInbound.id : null;
  const settledQuestions = new Set([...(conversation.data?.answerDeliveries ?? []), ...(conversation.data?.questionHistory ?? [])].map(card => card.requestId));
  const expiredQuestionIds = new Set(expiredQuestions.cards.map(card => card.requestId));
  const currentQuestionTurnId = conversation.data?.processingTurnId ?? [...(conversation.data?.turns ?? [])].reverse().find(turn => turn.direction === INBOUND)?.id;
  const turnNotices = new Map(turnHistory.turns.map(turn => [turn.id, [
    conversationNotice(turn.display?.content, 'content', workitemT),
    conversationNotice(turn.display?.error, 'error', workitemT),
  ]]));
  // 计划归属于产生它的入站轮次；渲染锚点取该轮次之后、下一个入站轮次之前的最后一条回复轮次。
  const planLayout = useMemo(() => {
    const turns = conversation.data?.turns ?? [];
    const directionOf = new Map<number, string>();
    const outboundAnchor = new Map<number, number>();
    let currentInbound: number | null = null;
    for (const turn of turns) {
      directionOf.set(turn.id, turn.direction);
      if (turn.direction === INBOUND) {
        currentInbound = turn.id;
        outboundAnchor.set(turn.id, turn.id);
      } else if (currentInbound !== null) {
        outboundAnchor.set(currentInbound, turn.id);
      }
    }
    const anchoredPlans = new Map<number, api.ActionPlan[]>();
    const orphanPlans: api.ActionPlan[] = [];
    for (const plan of [...(plans.data ?? [])].sort(planOrder)) {
      const direction = directionOf.get(plan.turnId);
      const anchor = direction === INBOUND ? outboundAnchor.get(plan.turnId) ?? plan.turnId : direction === undefined ? null : plan.turnId;
      if (anchor === null) { orphanPlans.push(plan); continue; }
      const group = anchoredPlans.get(anchor);
      if (group) group.push(plan); else anchoredPlans.set(anchor, [plan]);
    }
    return { anchoredPlans, orphanPlans };
  }, [conversation.data?.turns, plans.data]);
  const pendingPlans = useMemo(() => (plans.data ?? []).filter(plan => plan.status === PENDING).sort(planOrder), [plans.data]);
  const composerVisible = !history && !guideConfiguring;
  // 轮询重取会短暂清空 error，导致输入区闪回可输入；按会话 id 锁存失败态，直到取到数据或换会话。
  const [failedConversation, setFailedConversation] = useState<{ id: number | null; failed: boolean }>({ id: null, failed: false });
  // 轮询会短暂清空 error；失败态锁存放到提交后执行，避免渲染期更新 state。
  useEffect(() => {
    setFailedConversation(previous => {
      if (conversation.error) {
        return previous.failed && previous.id === prefs.conversationId
          ? previous : { id: prefs.conversationId, failed: true };
      }
      if (conversation.data && previous.failed) return { id: prefs.conversationId, failed: false };
      return previous;
    });
  }, [conversation.error, conversation.data, prefs.conversationId]);
  const conversationFailed = !!conversation.error || (failedConversation.failed && failedConversation.id === prefs.conversationId);
  // 输入区两态（原型 35 ⑧）：不可输入时下沉底色并给出原因，不能只靠 antd 的 disabled 文字色区分。
  const inputDisabledReason = conversationFailed
    ? t('composerDisabledError')
    : conversation.data?.archivedAt
      ? t('composerDisabledArchived')
      : !canWrite
        ? t('composerDisabledReadOnly')
      : !canUseConversation
        ? t('composerDisabledSetup')
        : conversation.data?.owner === false
          ? t('composerDisabledNotOwner')
          : null;
  const inputDisabled = inputDisabledReason !== null;
  const { quote, truncated, pill, acceptPill, removeQuote } = useTextQuote({
    containerRef: scroll,
    enabled: open && composerVisible && !!setup.data?.ready && !conversation.data?.archivedAt && !conversation.error
      && canOperateConversation && !submit.isPending && !upload.isPending,
    resetKey: prefs.conversationId,
    onAccept: () => inputRef.current?.focus(),
  });
  const pendingNoticeVisible = composerVisible && pendingPlans.length > 0 && !conversation.data?.archivedAt;
  function copyMessage(content: string) {
    void copyTextToClipboard(content).then(ok => {
      if (ok) void message.success(t('copied'));
      else void message.error(t('copyFailed'));
    });
  }
  function revealPendingPlan() {
    const target = pendingPlans[0];
    const node = target ? planNodes.current.get(target.id) : undefined;
    if (!node) return;
    followLatest.current = false;
    node.scrollIntoView({ block: 'center', behavior: 'smooth' });
    node.querySelector<HTMLElement>('.aw-chief-plan-toggle')?.focus();
  }
  function renderPlan(plan: api.ActionPlan) {
    const continuation = api.initializationContinuation(plan);
    const continuationTurn = continuation
      ? conversation.data?.turns.filter(turn => turn.direction === INBOUND && turn.content === continuation).at(-1)
      : undefined;
    const canRetry = !continuationTurn || retryableContinuationStatuses.has(continuationTurn.status);
    return <div key={plan.id} className="aw-chief-plan-anchor" data-plan-id={plan.id}
      ref={node => { if (node) planNodes.current.set(plan.id, node); else planNodes.current.delete(plan.id); }}>
      <ChiefActionPlan plan={plan}>
        {plan.status === PENDING && <div className="aw-chief-actions aw-chief-plan-actions"><Button type="primary" disabled={!canWrite || processing || !!conversation.data?.archivedAt || Date.parse(plan.expiresAt) < Date.now()} loading={perform.isPending} onClick={() => perform.mutate(async () => {
          const id = prefs.conversationId!;
          const completed = await api.resolvePlan(id, plan.id, plan.payloadHash, true);
          const next = api.initializationContinuation(completed);
          if (next) {
            try { await api.continueInitialization(id, plan.id, next); }
            finally { refresh(); }
          }
        })}>{t('confirm')}</Button><Button disabled={!canWrite || !!conversation.data?.archivedAt} onClick={() => perform.mutate(() => api.resolvePlan(prefs.conversationId!, plan.id, plan.payloadHash, false))}>{t('decline')}</Button></div>}
        {continuation && canRetry && <Button disabled={!canWrite || processing || !!conversation.data?.archivedAt} loading={perform.isPending}
          onClick={() => perform.mutate(() => api.continueInitialization(prefs.conversationId!, plan.id, continuation, continuationTurn?.id))}>
          {t('retryInitializationContinuation')}
        </Button>}
      </ChiefActionPlan>
    </div>;
  }
  const error = upload.error || perform.error || setup.error || conversation.error || plans.error || conversations.error;
  const puckTitle = statusIssue
    ? `${t('open')} · ${t(statusIssue === 'NOT_CONFIGURED' ? 'statusNotConfigured' : 'statusOffline')}`
    : t('open');
  return <div className={`aw-chief${fullPage ? ' aw-chief-page' : ''}${open ? ' aw-chief-open' : ''}${guided ? ' aw-chief-guide' : ''}${guided && !guideRuntime.pending ? ' aw-chief-guide-focus' : ''}`} style={fullPage ? undefined : { right: prefs.x, bottom: prefs.y }}>
    {open && <div ref={panel} className={`aw-chief-panel${fullPage ? ' aw-chief-page-panel' : prefs.expanded ? ' aw-chief-expanded' : ''}${guided ? ' aw-chief-guide-panel' : ''}`} role={fullPage ? 'region' : 'dialog'} aria-label={t('name')}
      style={fullPage || prefs.expanded ? undefined : { width: prefs.width, height: prefs.height }}>
      <header className="aw-chief-header" onPointerDown={event => { if (!fullPage && !prefs.expanded && !guided) beginDrag(event, prefs.docked ? 'vertical' : 'both'); }}>
        <ChiefIcon size={24} /><div><strong>{t('name')}</strong><div className="aw-chief-secondary">{setup.data?.ready ? t('ready') : (statusIssue ? t(statusIssue === 'NOT_CONFIGURED' ? 'statusNotConfigured' : 'statusOffline') : t('notReady'))}</div></div>
        <div className="aw-chief-tools">
          {!fullPage && !narrow && <Button type="text" icon={prefs.expanded ? <CompressOutlined aria-hidden="true" /> : <FullscreenOutlined aria-hidden="true" />} aria-label={prefs.expanded ? t('exitWide') : t('expandWide')} aria-pressed={prefs.expanded} onClick={() => setPrefs(p => ({ ...p, expanded: !p.expanded }))} />}
          {!guided && <>
            <Button type="text" icon={<AwStrokeIcon name="history" />} aria-label={t('history')} aria-pressed={history} disabled={submit.isPending || upload.isPending} onClick={() => fullPage && history ? navigate(-1) : setHistory(!history)} />
            <Button type="text" icon={<AwStrokeIcon name="plus" />} aria-label={t('newConversation')} disabled={submit.isPending || upload.isPending} onClick={() => { setPrefs(p => ({ ...p, conversationId: null })); setDraft(''); setImages([]); setRename(null); pendingMessage.current = null; setHistory(false); }} />
            <Button type="text" icon={<AwStrokeIcon name={fullPage ? 'chev-l' : 'x'} />} aria-label={fullPage ? history ? t('backToChat') : t('backToWorkbench') : t('collapse')} onClick={() => { if (fullPage) { if (history) navigate(-1); else navigate('/workbench'); } else { setOpen(false); setCommand(null); } }} />
          </>}
        </div>
      </header>
      {guided && <GuideStrip />}
      <QuotePill pill={pill} label={i18n.t('shared:quote.pill')} onAccept={acceptPill} />
      {!guided && <div className="aw-chief-context"><span>{t('contextHeader', { page: contextLabel })}</span><Switch size="small" checked={context} onChange={setContext} aria-label={t('pageContext')} /></div>}
      <div ref={scroll} onScroll={() => { const el = scroll.current; if (el) { followLatest.current = el.scrollHeight - el.scrollTop - el.clientHeight < 100; turnHistory.onScroll(el); } }} className="aw-chief-body" aria-live="polite">
        <div className="aw-chief-body-inner">
        {error && <Alert type="error" message={error.message} action={<Button onClick={refresh}>{t('retry')}</Button>} />}
        {setup.isLoading && <Spin />}
        {history ? <><h3>{t('history')}</h3><Switch checked={archived} onChange={value => { setArchived(value); setHistoryPage(1); }} checkedChildren={t('archived')} unCheckedChildren={t('active')} />
          {conversations.data?.map(item => <Button block key={item.id} className="aw-chief-history" onClick={() => { setPrefs(p => ({ ...p, conversationId: item.id })); setHistory(false); pendingMessage.current = null; setDraft(''); setImages([]); setRename(null); }}>
            <span>{item.title || t('untitled')}</span><span className="aw-chief-secondary">{item.lastTurnAt ? formatDateTime(item.lastTurnAt) : ''}</span></Button>)}
          {conversations.data?.length === 0 && <p>{t('emptyHistory')}</p>}<div className="aw-chief-actions"><Button disabled={historyPage === 1} onClick={() => setHistoryPage(p => p - 1)}>{t('previous')}</Button><Button disabled={(conversations.data?.length || 0) < 50} onClick={() => setHistoryPage(p => p + 1)}>{t('next')}</Button></div></>
        : guideConfiguring ? <>
          {setup.data
            ? <ChiefGuidedSetup setup={setup.data} substep={guideRuntime.substep}
              clientKind={clientKind} onClientKindChange={setClientKind}
              os={os} onOsChange={value => { setOs(value); setCommand(null); }}
              command={command} onCommandChange={setCommand}
              onAdvance={() => emitGuideEvent({ type: 'substep-completed' })}
              onSetupCompleted={async updated => {
                const queryKey = [...scopedKey, 'setup'];
                await queryClient.cancelQueries({ queryKey, exact: true });
                queryClient.setQueryData(queryKey, updated);
              }}
              onSetupError={message => emitGuideEvent({ type: 'setup-error', substep: guideRuntime.substep, message })}
              onCheckStatus={() => { void setup.refetch(); }}
              onResetWait={() => { setWaitEpoch(value => value + 1); void setup.refetch(); }}
              waitExpired={waitExpired} />
            : <Spin />}
        </> : <>
          {setup.data && !setup.data.ready && <ChiefSetupPanel
            setup={setup.data}
            admin={admin}
            clientKind={clientKind}
            onClientKindChange={setClientKind}
            os={os}
            onOsChange={value => { setOs(value); setCommand(null); }}
            command={command}
            busy={perform.isPending}
            onComplete={() => perform.mutate(() => api.completeSetup(clientKind))}
            onGenerate={() => perform.mutate(async () => { const result = await buildExecutorLaunchCommand(setup.data!.executorId!, { os }); setCommand(result.command); })}
            onNavigateAgent={() => navigate(`/agents/${setup.data!.agentId}`)}
            onNavigateExecutors={() => navigate('/executors')}
          />}
          {!prefs.conversationId && setup.data?.ready && <ChiefWelcome
              disabled={!canContinue || !!draft.trim() || images.length > 0 || !!quote}
              onOptimize={() => {
                if (scenarioSending.current || !canContinue || draftRef.current.trim() || imagesRef.current.length || quote) return;
                scenarioSending.current = true;
                submit.mutate(t('scenarios.optimizePrompt'));
              }}
              onInitialize={() => {
                if (scenarioSending.current || !canContinue || draftRef.current.trim() || imagesRef.current.length || quote) return;
                scenarioSending.current = true;
                submit.mutate(guideT('prompt.initial'));
              }} />}
          {conversation.data && <div className="aw-chief-conversation-title">
            {rename === null ? <><span>{conversation.data.title || t('untitled')}</span><Button size="small" onClick={() => setRename(conversation.data?.title || '')}>{t('rename')}</Button></>
              : <><Input aria-label={t('rename')} value={rename} onChange={e => setRename(e.target.value)} maxLength={255} /><Button disabled={!rename.trim()} onClick={() => perform.mutate(async () => { await api.patchConversation(prefs.conversationId!, { title: rename }); setRename(null); })}>{t('save')}</Button></>}
            <Button size="small" onClick={() => perform.mutate(() => api.patchConversation(prefs.conversationId!, { archived: !conversation.data!.archivedAt }))}>{conversation.data.archivedAt ? t('restore') : t('archive')}</Button>
          </div>}
          {turnHistory.turns.filter(turn => !hiddenFailedOutbound.has(turn.id)).map(turn => <section key={turn.id} data-turn-id={turn.id} data-quote-message className={`aw-chief-message ${turn.direction === INBOUND ? 'aw-chief-user' : ''}`}>
            <div className="aw-chief-message-heading" data-quote-ignore>
              {turn.direction !== INBOUND && <div className="aw-chief-secondary">{t('name')}</div>}
              {turn.direction === INBOUND && turn.status === QUEUED && <Tag>{t('queued')}</Tag>}
              {turn.direction === INBOUND && turn.status === CANCELED && <Tag>{t('withdrawn')}</Tag>}
              <div className="aw-chief-message-actions">{turn.direction === INBOUND && turn.status === QUEUED && canOperateConversation && <Button type="text" size="small" disabled={withdraw.isPending} loading={withdraw.isPending && withdraw.variables?.id === turn.id} onClick={() => withdraw.mutate({ conversationId: prefs.conversationId!, id: turn.id, content: turn.content, contentHasMore: turn.contentHasMore })}>{t('withdraw')}</Button>}{turn.contentHasMore ? <ConversationTurnCopyButton base={`/api/platform/conversations/${prefs.conversationId}`} conversationId={prefs.conversationId!} turn={turn} label={t('copyMessage')} /> : <Button type="text" size="small" icon={<AwStrokeIcon name="copy" />} aria-label={t('copyMessage')} title={t('copyMessage')} onClick={() => copyMessage(turn.content)} />}</div>
            </div>
            {turn.direction === INBOUND ? <><AutoConversationTurnContent base={`/api/platform/conversations/${prefs.conversationId}`} conversationId={prefs.conversationId!} turn={turn} enabled={open} /><div data-quote-ignore><ChiefTurnEvents key={`${prefs.conversationId}:${turn.id}`} onContentChange={followContent} onSettledQuestions={recordSettledQuestions} onExpiredQuestions={recordExpiredQuestions} scope={scopedKey} conversationId={prefs.conversationId!} turnId={turn.id} processing={processing && turn.id === conversation.data?.processingTurnId}
                questionHistory={conversation.data?.questionHistory ?? conversation.data?.answerDeliveries}
                questionHistoryPaged={conversation.data?.questionHistoryPaged}
                questionRefreshKey={questionRefreshSignature([...(conversation.data?.pendingElicitations ?? []), ...(conversation.data?.answerDeliveries ?? [])], turn.id)}
                answerDeliveries={conversation.data?.answerDeliveries}
                canContinue={canContinue} onContinue={entry => {
                  if (!canContinue) return;
                  // 超时/取消/跳过的题保留表单，走本地向导按文本补答；其余按官方拼回输入区。
                  if (entry.status === 'EXPIRED' || entry.status === 'CANCELED' || entry.status === 'DECLINED'
                    || entry.action === 'cancel' || entry.action === 'decline') {
                    setHistoryQuestion(entry);
                  } else {
                    const { block } = buildQuestionContext(turn.content, entry);
                    setDraft(current => appendContextBlock(current, block));
                  }
                }} /></div></>
              : turnNotices.get(turn.id)?.[0] ?? <AutoConversationTurnContent base={`/api/platform/conversations/${prefs.conversationId}`} conversationId={prefs.conversationId!} turn={turn} enabled={open} copyCodeBlocks />}
            {!!turn.images?.length && <div className="aw-chief-images">{turn.images.map(image => <a key={image.id} href={image.url} target="_blank" rel="noreferrer"><img src={image.url} alt={image.name} /></a>)}</div>}
            <div className="aw-chief-message-actions">{turn.contentHasMore ? <ConversationTurnCopyButton base={`/api/platform/conversations/${prefs.conversationId}`} conversationId={prefs.conversationId!} turn={turn} label={t('copyMessage')} /> : <Button type="text" size="small" icon={<AwStrokeIcon name="copy" />} aria-label={t('copyMessage')} title={t('copyMessage')} onClick={() => copyMessage(turn.content)} />}</div>
            {turn.error && <Alert type="error" message={turnNotices.get(turn.id)?.[1] ?? turn.error} />}
            {turn.direction === INBOUND && turn.id === retryableTurnId &&
              <div className="aw-chief-actions"><Button size="small" icon={<ReloadOutlined />} loading={perform.isPending}
                onClick={() => perform.mutate(() => api.retryTurn(prefs.conversationId!, turn.id),
                  { onSuccess: () => setRetryingInboundId(turn.id) })}>{t('retry')}</Button></div>}
            {planLayout.anchoredPlans.get(turn.id)?.map(renderPlan)}
          </section>)}
          {turnHistory.browsingHistory && <Button onClick={() => { turnHistory.returnLatest(); followLatest.current = true; requestAnimationFrame(followContent); }}>{historyLatestLabel}</Button>}
          {processing && <><Tag>{t('processing')}</Tag>
</>}
          {planLayout.orphanPlans.length > 0 && <div className="aw-chief-plan-orphans" data-testid="chief-orphan-plans">
            {planLayout.orphanPlans.map(renderPlan)}
          </div>}
          <AnswerDeliveryStatus cards={conversation.data?.answerDeliveries} currentTurnId={currentQuestionTurnId} />
          {[...(conversation.data?.pendingElicitations ?? []).filter(card => !expiredQuestionIds.has(card.requestId)
            && !expiredQuestions.dismissed.has(card.requestId)
            && !settledQuestions.has(card.requestId)
            && !(liveSettledQuestions.conversationId === prefs.conversationId
              && liveSettledQuestions.turns.get(card.turnId)?.has(card.requestId))),
          ...expiredQuestions.cards].map(card => {
            const expired = expiredQuestionIds.has(card.requestId);
            return <ElicitationWizard key={card.requestId} requestId={card.requestId}
              message={card.message || undefined} schema={parseJsonObject(card.requestedSchema)}
              submitting={perform.isPending || replyQuestion.isPending || sendingQuestionId === card.requestId}
              expired={expired}
              canSubmit={!expired || canWrite}
              readOnlyHint={expired && !canWrite ? workitemT('dispatchRequests.writersCanReply') : undefined}
              onReply={reply => {
                const conversationId = prefs.conversationId;
                if (conversationId !== null) {
                  replyQuestion.mutate({ conversationId, requestId: card.requestId, reply });
                }
              }}
              onReplyText={text => {
                const conversationId = prefs.conversationId;
                if (conversationId !== null) void sendQuestionText(conversationId, card.requestId, text);
              }}
              onSkip={() => {
                const conversationId = prefs.conversationId;
                if (conversationId !== null) dismissExpiredQuestion(conversationId, card.requestId);
              }} />;
          })}
        </>}
        {processing && conversation.data?.processingTurnId != null
          && (history || guideConfiguring || !turnHistory.turns.some(turn => turn.id === conversation.data?.processingTurnId && turn.direction === INBOUND))
          && <div style={history || guideConfiguring ? { display: 'none' } : undefined}>
            <ChiefTurnEvents key={`${prefs.conversationId}:${conversation.data.processingTurnId}:active`} scope={scopedKey}
              conversationId={prefs.conversationId!} turnId={conversation.data.processingTurnId} processing
              onContentChange={followContent} onSettledQuestions={recordSettledQuestions}
              questionHistory={conversation.data.questionHistory ?? conversation.data.answerDeliveries}
              questionHistoryPaged={conversation.data.questionHistoryPaged}
              questionRefreshKey={questionRefreshSignature([...(conversation.data.pendingElicitations ?? []), ...(conversation.data.answerDeliveries ?? [])], conversation.data?.processingTurnId)}
              answerDeliveries={conversation.data.answerDeliveries}
              canContinue={false} />
          </div>}
        </div>
      </div>
      {pendingNoticeVisible &&
        <div className="aw-chief-pending-notice" role="status">
          <span>{t('pendingPlansNotice', { count: pendingPlans.length })}</span>
          <Button type="link" size="small" onClick={revealPendingPlan}>{t('pendingPlansView')}</Button>
        </div>}
      {composerVisible && <footer className="aw-chief-composer"
        data-guide-spot={guided && guideRuntime.stage === 3 ? 'send' : undefined}>
        <div className="aw-chief-composer-inner">
        {historyQuestion && <ElicitationWizard
          key={`history-${historyQuestion.requestId}`}
          requestId={historyQuestion.requestId}
          message={historyQuestion.message}
          schema={parseJsonObject(historyQuestion.requestedSchema)}
          submitting={replyQuestion.isPending || sendingQuestionId === historyQuestion.requestId}
          expired
          onReply={() => setHistoryQuestion(null)}
          onReplyText={text => {
            const entry = historyQuestion;
            const conversationId = prefs.conversationId;
            if (conversationId !== null) {
              void sendQuestionText(conversationId, entry.requestId, text).then(sent => {
                if (sent) setHistoryQuestion(null);
              });
            }
          }}
          onSkip={() => setHistoryQuestion(null)}
        />}
        {quote && (
          <div style={{ marginBottom: 8 }}>
            <QuoteCard
              quote={quote}
              truncated={truncated}
              label={i18n.t('shared:quote.cardLabel')}
              removeLabel={i18n.t('shared:quote.remove')}
              truncatedLabel={i18n.t('shared:quote.truncated')}
              onRemove={removeQuote}
            />
          </div>
        )}
        {queuedCount > 0 && <div className="aw-chief-secondary" role="status" aria-live="polite" style={{ marginBottom: 8 }}>{t('queuedCount', { count: queuedCount })}</div>}
        <div className={`aw-chief-input-shell${inputDisabled ? ' aw-chief-input-disabled' : ''}`} onPaste={event => { const files = filesFromClipboard(event.clipboardData).filter(file => file.type.startsWith('image/')); if (files.length && !inputDisabled && !upload.isPending && !submit.isPending) { event.preventDefault(); upload.mutate(files); } }}>
          {!!images.length && <div className="aw-chief-images">{images.map(image => <div className="aw-chief-image-draft" key={image.id}><img src={image.url} alt={image.name} /><Button type="text" size="small" icon={<AwStrokeIcon name="x" />} aria-label={t('removeImage', { name: image.name })} onClick={() => setImages(current => current.filter(item => item.id !== image.id))} /></div>)}</div>}
          <Input.TextArea ref={inputRef} id="aw-chief-composer-input" aria-label={t('input')} aria-describedby={inputDisabled ? 'aw-chief-composer-note' : undefined} value={draft} onChange={e => setDraft(e.target.value)} onKeyDown={e => { if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing && e.keyCode !== 229) { e.preventDefault(); if ((draft.trim() || images.length || quote) && !submit.isPending && !upload.isPending && !inputDisabled) sendNow(); } }} placeholder={t('placeholder')} autoSize={{ minRows: 2, maxRows: 5 }} disabled={inputDisabled} />
          <div className="aw-chief-input-tools">
            <input ref={filePicker} type="file" accept={IMAGE_ACCEPT} multiple hidden aria-label={t('uploadImage')} onChange={e => { const files = Array.from(e.target.files || []); e.target.value = ''; if (files.length && !inputDisabled) upload.mutate(files); }} />
            <Button type="text" size="small" icon={<PictureOutlined />} aria-label={t('uploadImage')} loading={upload.isPending} disabled={inputDisabled || submit.isPending || upload.isPending} onClick={() => filePicker.current?.click()} />
            {inputDisabled
              ? <span className="aw-chief-composer-note" id="aw-chief-composer-note"><LockOutlined aria-hidden="true" />{inputDisabledReason}</span>
              : <span className="aw-chief-secondary">{t('privateSaved')}</span>}
            {stoppable && <Button className="aw-chief-send" type="text" shape="circle" size="small" icon={<StopOutlined />} aria-label={t('stop')} loading={perform.isPending} onClick={() => perform.mutate(() => api.cancelTurn(prefs.conversationId!, conversation.data!.processingTurnId!))} />}
            <Button className="aw-chief-send" type="primary" shape="circle" size="small" aria-label={t('send')} icon={<AwStrokeIcon name="up" />} loading={submit.isPending} disabled={(!draft.trim() && !images.length && !quote) || upload.isPending || inputDisabled} style={stoppable ? { marginLeft: 0 } : undefined} onClick={sendNow} />
          </div>
        </div>
        </div>
      </footer>}
    </div>}
    {!fullPage && !isMobile && !hideLauncher && !(open && prefs.expanded) && <div className={`aw-chief-launch${prefs.docked && !open ? ' aw-chief-tucked' : ''}`}>
      {!prefs.docked && <span onPointerDown={event => beginDrag(event, 'both')} className="aw-chief-grip" aria-hidden="true"><HolderOutlined /></span>}
      <button type="button" className="aw-chief-puck" aria-label={t('open')} title={puckTitle} onPointerDown={event => beginDrag(event, prefs.docked ? 'vertical' : 'both')} onClick={togglePuck}><ChiefIcon size={22} />{statusIssue && <span className="aw-chief-status-dot" aria-hidden="true" />}</button>
      <button type="button" className="aw-chief-dock" aria-label={prefs.docked ? t('undock') : t('dock')} title={prefs.docked ? t('undock') : t('dock')} aria-expanded={!prefs.docked} onPointerDown={prefs.docked ? event => beginDrag(event, 'vertical') : undefined} onClick={toggleDock}>{prefs.docked ? <AwStrokeIcon name="chev-r" /> : <AwStrokeIcon name="chev-l" />}</button>
    </div>}
  </div>;
}
