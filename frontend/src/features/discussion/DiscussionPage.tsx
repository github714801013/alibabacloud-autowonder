import { Fragment, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type ClipboardEvent, type ComponentRef } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { useTranslation } from 'react-i18next';
import { Alert, Avatar, Button, Input, Mentions, Popconfirm, Popover, Select, Tabs, Tag, Upload, message } from 'antd';
import { ArrowLeftOutlined, CheckCircleFilled, CloseOutlined, ExclamationCircleFilled, ExportOutlined, FilterFilled,
  FilterOutlined, LoadingOutlined, MinusCircleFilled, QuestionCircleFilled } from '@ant-design/icons';
import type { UploadFile } from 'antd';
import { listExecutors } from '@/features/executor/api';
import { useAuthStore } from '@/shared/auth/store';
import '@/shared/i18n';
import { formatDateTime } from '@/shared/i18n/format';
import { MarkdownView } from '@/shared/ui/MarkdownView';
import { AiIdentity } from '@/shared/ui/AiIdentity';
import { ApiError, ErrorCodes } from '@/shared/types/common';
import { copyTextToClipboard } from '@/shared/lib/clipboard';
import { filesFromClipboard, pastedFileForUpload } from '@/shared/lib/documentUpload';
import {
  approvalApi,
  discussionApi,
  isAiMessage,
  isChiefMessage,
  isHumanMessage,
  isOpenLifecycle,
  isPendingRound,
  isSystemMessage,
  type ApprovalOverview,
  type ChiefAction,
  type DiscussionMessage,
  type DiscussionProposal,
  type DiscussionSearchFilters,
  type DiscussionView,
  type DiscussionWorkitem,
  type MemberMention,
  type AgentMention,
  type VoteDecision,
  type WorkspaceMemberOption,
} from './api';
import { diffProposalLines } from './proposalDiff';
import { discussionPath } from './discussionLinks';
import { useForegroundRefresh } from './useForegroundRefresh';
import { approvalRuleLabel, approvalStatusLabel, discussionMessageLabel, hasCurrentApprovalGrant, localAgentLabel } from './discussionLabels';
import { ExecutionSpecDrawer } from './ExecutionSpecDrawer';
import { inspectRoundExecutionSpec, type RoundSpecInspection } from './executionSpec';
import { discussionAttachmentIds } from './discussionAttachments';
import { OpenDiscussionAttachment } from './OpenDiscussionAttachment';
import { DiscussionFilesPanel } from './DiscussionFilesPanel';
import './DiscussionPage.css';

function newClientMessageId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID().replace(/-/g, '');
  }
  // getRandomValues is also available on HTTP deployments without randomUUID.
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  return Array.from(bytes, (value) => value.toString(16).padStart(2, '0')).join('');
}

const MEMBER_ROLE = 'MEMBER';
const CREATOR_ROLE = 'CREATOR';
const chiefActions = [
  ['SUMMARY', 'chiefSummary'],
  ['SCOPE', 'chiefScope'],
  ['PROPOSE', 'chiefPropose'],
  ['SYNC_COMMENT', 'syncComment'],
] as const;
const PENDING_REPLY_TIMEOUT_MS = 30 * 60_000;
const CHIEF_MESSAGE_KIND: Record<ChiefAction | 'SYNC_COMMENT', string> = {
  REPLY: 'CHIEF_REPLY',
  SUMMARY: 'CHIEF_SUMMARY',
  SCOPE: 'CHIEF_SCOPE',
  PROPOSE: 'CHIEF_PROPOSAL',
  SYNC_COMMENT: 'CHIEF_SUMMARY',
};
type ActiveAgent = AgentMention & { replyTo?: number; expiresAt?: number };
type PendingChief = { action: ChiefAction | 'SYNC_COMMENT'; afterId: number; sourceMessageId?: number; requestId?: string; expiresAt: number };
type ApprovalSubmitStage = 'classify' | 'freeze' | 'openRound' | 'refresh';

const presenceIcons = {
  online: CheckCircleFilled,
  offline: MinusCircleFilled,
  unavailable: ExclamationCircleFilled,
  unknown: QuestionCircleFilled,
};
type AgentPresence = keyof typeof presenceIcons;

function useOnlineAgentIds(workspaceId: number | undefined, enabled: boolean) {
  // A published agent can have multiple executors. Keep presence independent of message loading.
  const { data, isError, refetch } = useQuery({
    queryKey: ['discussion-agent-presence', workspaceId],
    queryFn: async () => new Set((await listExecutors())
      .filter((executor) => executor.status === 'ONLINE').map((executor) => executor.agentId)),
    enabled,
    retry: false,
    refetchOnWindowFocus: false,
    gcTime: 0,
  });
  useForegroundRefresh(async () => {
    if (enabled) await refetch({ cancelRefetch: false });
  }, 10_000);
  return isError ? undefined : data;
}

function mergeMessages(previous: DiscussionMessage[], incoming: DiscussionMessage[]): DiscussionMessage[] {
  return [...new Map([...previous, ...incoming].map((message) => [message.id, message])).values()]
    .sort((a, b) => a.id - b.id);
}

function canRemoveParticipant(isCreator: boolean, role: string): boolean {
  return isCreator && role === MEMBER_ROLE;
}

function hasMention(value: string, name: string) {
  const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return new RegExp(`@${escaped}(?![\\p{L}\\p{N}_#-])`, 'u').test(value);
}

function WorkitemPreview({ item, path }: { item: DiscussionWorkitem; path: string }) {
  const { t } = useTranslation('discussion');
  const [expanded, setExpanded] = useState(false);
  const body = item.contentMd?.trim() || '';
  const preview = body.slice(0, 240).replace(/[\uD800-\uDBFF]$/, '');
  const truncated = preview.length < body.length;
  return (
    <section className="discussion-workitem" aria-label={t('workitemDetails')}>
      <div className="discussion-workitem-head">
        <h2>{t('workitemDetails')}</h2>
        <Link to={path} target="_blank" rel="noopener noreferrer">
          {t('openWorkitem')} <ExportOutlined aria-hidden />
        </Link>
        {item.statusName && <Tag>{item.statusName}</Tag>}
      </div>
      <strong>{t('linkedWorkitemTitle', { id: item.workitemId, title: item.title })}</strong>
      {body ? <div id="discussion-workitem-body">
        {truncated && !expanded ? <p>{t('workitemExcerpt', { preview })}</p> : <MarkdownView content={body} copyCodeBlocks />}
      </div> : <span>{t('noWorkitemContent')}</span>}
      {truncated && <Button size="small" type="link" aria-controls="discussion-workitem-body"
        aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>
        {t(expanded ? 'collapseWorkitem' : 'expandWorkitem')}
      </Button>}
    </section>
  );
}

function ProposalCard({ proposal, busy, disabled, onAdopt }: {
  proposal: DiscussionProposal;
  busy: boolean;
  disabled: boolean;
  onAdopt: (messageId: number) => void;
}) {
  const { t } = useTranslation('discussion');
  const titleChanged = (proposal.currentTitle ?? '') !== (proposal.proposedTitle ?? '');
  const lines = diffProposalLines(proposal.currentContentMd, proposal.proposedContentMd);
  const contentChanged = lines.some((line) => line.type !== 'same');
  return (
    <div className="discussion-proposal">
      <div className="discussion-proposal-title">{proposal.proposedTitle ?? t('proposalUntitled')}</div>
      <div className="discussion-proposal-current">
        <span>{t('proposalCurrentTitle')}</span>
        <span>{proposal.currentTitle ?? t('proposalEmpty')}</span>
        {titleChanged ? <span className="proposal-title-arrow" aria-hidden="true" /> : null}
        {titleChanged ? <span>{proposal.proposedTitle ?? t('proposalEmpty')}</span> : null}
      </div>
      <div className="discussion-proposal-diff-label">{t('proposalDiff')}</div>
      {contentChanged ? (
        <div className="discussion-proposal-diff">
          {lines.map((line, index) => (
            <div key={index} className={`proposal-diff-line proposal-diff-${line.type}`}>
              {line.text}
            </div>
          ))}
        </div>
      ) : (
        <div className="discussion-proposal-unchanged">{t('proposalNoDiff')}</div>
      )}
      <Popconfirm
        title={t('adoptConfirm')}
        okText={t('adoptConfirmOk')}
        cancelText={t('adoptConfirmCancel')}
        onConfirm={() => onAdopt(proposal.messageId)}
      >
        <Button size="small" loading={busy} disabled={disabled}>
          {t('adoptProposal')}
        </Button>
      </Popconfirm>
    </div>
  );
}

function parseAttachmentIds(refs: string | null): number[] {
  if (!refs) {
    return [];
  }
  try {
    return discussionAttachmentIds(JSON.parse(refs)) ?? [];
  } catch {
    return [];
  }
}

function initialReadFailure(failure: unknown) {
  if (failure instanceof ApiError) {
    switch (failure.code) {
      case ErrorCodes.NOT_FOUND:
        return 'notFoundInWorkspace';
      case ErrorCodes.NO_PERMISSION:
      case ErrorCodes.WORKSPACE_NOT_MEMBER:
      case ErrorCodes.WORKSPACE_ACCESS_INSUFFICIENT:
      case ErrorCodes.ORG_NOT_FOUND_OR_NO_PERMISSION:
        return 'accessDenied';
    }
  }
  return 'loadFailed';
}

export function DiscussionPage() {
  const { key = '' } = useParams();
  const { t } = useTranslation(['discussion', 'shared']);
  const [copyFeedback, copyFeedbackHolder] = message.useMessage();
  const user = useAuthStore((state) => state.user);
  const workspace = useAuthStore((state) => state.currentWorkspace);
  const workspaceId = workspace?.id;
  const [view, setView] = useState<DiscussionView | null>(null);
  const [joinedScope, setJoinedScope] = useState<string | null>(null);
  const [messages, setMessages] = useState<DiscussionMessage[]>([]);
  const [overview, setOverview] = useState<ApprovalOverview | null>(null);
  const [draft, setDraft] = useState('');
  const [chiefAction, setChiefAction] = useState<ChiefAction | null>(null);
  const composerRef = useRef<ComponentRef<typeof Mentions>>(null);
  const focusAfterSend = useRef(false);
  const [agentMentions, setAgentMentions] = useState<AgentMention[]>([]);
  const [openMentions, setOpenMentions] = useState<{ key: string; value: string; label: string }[] | null>(null);
  const [activeAgents, setActiveAgents] = useState<ActiveAgent[]>([]);
  const [memberMentions, setMemberMentions] = useState<MemberMention[]>([]);
  const nextPasteId = useRef(0);
  const [attachmentFiles, setAttachmentFiles] = useState<UploadFile[]>([]);
  const [keyword, setKeyword] = useState('');
  const [senderFilter, setSenderFilter] = useState('');
  const [filtersOpen, setFiltersOpen] = useState(false);
  const [fromFilter, setFromFilter] = useState('');
  const [toFilter, setToFilter] = useState('');
  const hasFilters = Boolean(senderFilter.trim() || fromFilter || toFilter);
  const [searchHits, setSearchHits] = useState<DiscussionMessage[] | null>(null);
  const [searchCursor, setSearchCursor] = useState<number | null>(null);
  const [searching, setSearching] = useState(false);
  const [followingCursor, setFollowingCursor] = useState<number | null>(null);
  const [hasMore, setHasMore] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [unreadAnchorId, setUnreadAnchorId] = useState<number | null>(null);
  const [members, setMembers] = useState<WorkspaceMemberOption[]>([]);
  const [inviteeId, setInviteeId] = useState<number | null>(null);
  const [proposals, setProposals] = useState<DiscussionProposal[]>([]);
  const [activeChiefAction, setActiveChiefAction] = useState<ChiefAction | 'SYNC_COMMENT' | null>(null);
  const [pendingChief, setPendingChief] = useState<PendingChief | null>(null);
  const chiefBusy = activeChiefAction !== null || pendingChief !== null;
  const [syncResult, setSyncResult] = useState<'synced' | 'alreadySynced' | null>(null);
  const [searchParams, setSearchParams] = useSearchParams();
  const [latestMessages, setLatestMessages] = useState<DiscussionMessage[]>([]);
  const linkedWorkspaceId = Number(searchParams.get('workspaceId') || 0);
  const workspaceReady = !!workspaceId && (!(linkedWorkspaceId > 0) || workspaceId === linkedWorkspaceId);
  const targetMessageId = Number(searchParams.get('message') || 0);
  const targetMessageRef = useRef(targetMessageId);
  targetMessageRef.current = targetMessageId;
  const [error, setError] = useState<string | null>(null);
  const [readFailureKey, setReadFailureKey] = useState<ReturnType<typeof initialReadFailure> | 'refreshFailed' | null>(null);
  const blocked = readFailureKey === 'notFoundInWorkspace' || readFailureKey === 'accessDenied';
  const [busy, setBusy] = useState(false);
  const [approvalStage, setApprovalStage] = useState<ApprovalSubmitStage | null>(null);
  const submitting = approvalStage !== null;
  const [specReview, setSpecReview] = useState<{ roundNo: number; inspection: RoundSpecInspection } | null>(null);
  const [newMessages, setNewMessages] = useState(false);
  const messageListRef = useRef<HTMLOListElement>(null);
  const loadedRef = useRef(false);
  const currentKeyRef = useRef(key);
  currentKeyRef.current = key;
  const scope = `${workspaceId ?? ''}:${key}`;
  const currentScopeRef = useRef(scope);
  currentScopeRef.current = scope;
  const pendingScrollRef = useRef<{ height: number; top: number } | 'bottom' | number | null>(null);
  const refreshPendingRef = useRef<{ scope: string } | null>(null);
  const messagesRef = useRef(messages);
  messagesRef.current = messages;
  const searchRequestRef = useRef<{ keyword: string; filters: DiscussionSearchFilters }>({ keyword: '', filters: {} });

  const load = useCallback(async () => {
    if (!key || !workspaceReady || refreshPendingRef.current?.scope === scope) {
      return;
    }
    const request = { scope };
    refreshPendingRef.current = request;
    try {
      if (!loadedRef.current) {
        await discussionApi.join(key);
        if (currentKeyRef.current !== key || currentScopeRef.current !== scope
          || refreshPendingRef.current !== request) return;
        setJoinedScope(scope);
      }
      const [detail, rows, latestProposals] = await Promise.all([
        discussionApi.get(key), discussionApi.messages(key), discussionApi.proposals(key),
      ]);
      if (currentKeyRef.current !== key || currentScopeRef.current !== scope
        || refreshPendingRef.current !== request) return;
      setReadFailureKey(null);
      const list = messageListRef.current;
      const nearBottom = !list || list.scrollHeight - list.scrollTop - list.clientHeight < 64;
      if (!loadedRef.current && !targetMessageRef.current) {
        setHasMore(rows.length >= 30);
        setUnreadAnchorId(detail.lastReadMessageId == null ? null
          : [...rows].reverse().find((message) => message.id > detail.lastReadMessageId!)?.id ?? null);
        pendingScrollRef.current = 'bottom';
      } else if (nearBottom && !targetMessageRef.current) {
        pendingScrollRef.current = 'bottom';
      }
      setView(detail);
      if (loadedRef.current && (targetMessageRef.current || !nearBottom)
        && rows.some((row) => row.id > (messagesRef.current.at(-1)?.id ?? 0))) setNewMessages(true);
      if (!targetMessageRef.current) setMessages((previous) => mergeMessages(previous, rows));
      else setLatestMessages(rows);
      setProposals(latestProposals);
      loadedRef.current = true;
      const approval = detail.workitem
        ? await approvalApi.overview(detail.workitem.workitemId).catch(() => null) : null;
      if (currentScopeRef.current === scope && refreshPendingRef.current === request) setOverview(approval);
    } catch (failure) {
      if (currentKeyRef.current === key && currentScopeRef.current === scope
        && refreshPendingRef.current === request) {
        setReadFailureKey(loadedRef.current ? 'refreshFailed' : initialReadFailure(failure));
      }
      throw failure;
    } finally {
      if (refreshPendingRef.current === request) refreshPendingRef.current = null;
    }
  }, [key, workspaceReady, scope]);

  const resetSearch = useCallback(() => {
    setKeyword('');
    setSenderFilter('');
    setFromFilter('');
    setToFilter('');
    setFiltersOpen(false);
    setSearchHits(null);
    setSearchCursor(null);
  }, []);

  useEffect(() => {
    loadedRef.current = false;
    setView(null);
    setOverview(null);
    setSyncResult(null);
    setJoinedScope(null);
    setMessages([]);
    resetSearch();
    setDraft('');
    setChiefAction(null);
    setMemberMentions([]);
    setAgentMentions([]);
    setOpenMentions(null);
    setActiveAgents([]);
    focusAfterSend.current = false;
    setActiveChiefAction(null);
    setPendingChief(null);
    setLatestMessages([]);
    setBusy(false);
    setAttachmentFiles([]);
    setNewMessages(false);
    setSpecReview(null);
    setError(null);
    setReadFailureKey(null);
    void load().catch(() => undefined);
    return () => {
      if (refreshPendingRef.current?.scope === scope) refreshPendingRef.current = null;
    };
  }, [load, resetSearch]);

  const pendingObservedMessages = targetMessageId ? latestMessages : messages;

  useEffect(() => {
    if (!pendingChief) return;
    const arrived = pendingObservedMessages.some((message) => message.senderType === 'CHIEF'
      && message.kind === CHIEF_MESSAGE_KIND[pendingChief.action]
      && (pendingChief.requestId
        ? message.requestId === pendingChief.requestId
        : message.id > pendingChief.afterId
          && (pendingChief.action !== 'REPLY' || message.replyToId === pendingChief.sourceMessageId)));
    if (!arrived) return;
    if (pendingChief.action === 'SYNC_COMMENT') setSyncResult('synced');
    setPendingChief(null);
  }, [pendingObservedMessages, pendingChief]);

  useEffect(() => {
    if (!activeAgents.some((agent) => agent.replyTo != null)) return;
    setActiveAgents((current) => {
      const remaining = current.filter((agent) => agent.replyTo == null || !pendingObservedMessages.some((message) =>
        message.kind === 'AGENT_REPLY' && message.senderType === 'AGENT'
        && message.replyToId === agent.replyTo && message.senderId === agent.id));
      return remaining.length === current.length ? current : remaining;
    });
  }, [pendingObservedMessages, activeAgents]);

  useEffect(() => {
    const deadlines = [
      ...(pendingChief ? [pendingChief.expiresAt] : []),
      ...activeAgents.flatMap((agent) => agent.expiresAt != null ? [agent.expiresAt] : []),
    ];
    if (deadlines.length === 0) return;
    const timer = window.setTimeout(() => {
      const now = Date.now();
      setPendingChief((current) => current && current.expiresAt <= now ? null : current);
      setActiveAgents((current) => {
        const remaining = current.filter((agent) => agent.expiresAt == null || agent.expiresAt > now);
        return remaining.length === current.length ? current : remaining;
      });
    }, Math.max(0, Math.min(...deadlines) - Date.now()));
    return () => window.clearTimeout(timer);
  }, [pendingChief, activeAgents]);

  // Upgrade old address-bar links only after the server confirms the discussion's workspace.
  useEffect(() => {
    if (linkedWorkspaceId || !view || view.discussion.discussionKey !== key
      || view.discussion.tenantId !== workspaceId) return;
    const params = new URLSearchParams(searchParams);
    params.set('workspaceId', String(view.discussion.tenantId));
    setSearchParams(params, { replace: true });
  }, [key, linkedWorkspaceId, workspaceId, view, searchParams, setSearchParams]);

  useForegroundRefresh(async () => {
    // Retrying a failed join every five seconds cannot resolve a workspace or access mismatch.
    if (blocked) return;
    await load().catch(() => undefined);
  });

  useLayoutEffect(() => {
    const list = messageListRef.current;
    const pending = pendingScrollRef.current;
    if (!list || pending === null) return;
    if (pending === 'bottom') list.scrollTop = list.scrollHeight;
    else if (typeof pending === 'number') {
      document.getElementById(`message-${pending}`)?.scrollIntoView?.({ block: 'center' });
    } else list.scrollTop = pending.top + list.scrollHeight - pending.height;
    pendingScrollRef.current = null;
  }, [messages, searchHits]);

  useEffect(() => {
    let alive = true;
    setMembers([]);
    if (!workspaceReady) return;
    approvalApi.workspaceMembers().then((rows) => { if (alive) setMembers(rows ?? []); })
      .catch(() => { if (alive) setMembers([]); });
    return () => { alive = false; };
  }, [workspaceId, workspaceReady]);

  useEffect(() => {
    if (!targetMessageId || !workspaceReady || joinedScope !== scope) return;
    let alive = true;
    discussionApi
      .context(key, targetMessageId)
      .then((context) => {
        if (!alive) return;
        pendingScrollRef.current = targetMessageId;
        setMessages(context.messages);
        setHasMore(context.beforeCursor != null);
        setFollowingCursor(context.afterCursor);
        setSearchHits(null);
      })
      .catch(() => { if (alive) setError(t('contextFailed')); });
    return () => { alive = false; };
  }, [targetMessageId, key, t, workspaceReady, workspaceId, joinedScope, scope]);

  const currentUserId = user?.id;
  const workitemId = view?.workitem?.workitemId;
  const chiefReady = Boolean(overview?.chief.ready);
  const chiefOffline = overview?.chief.reason === 'EXECUTOR_OFFLINE';
  const onlineAgentIds = useOnlineAgentIds(workspaceId,
    workspaceReady && joinedScope === scope && Boolean(view?.agents?.length));
  const memberName = useCallback((id: number) => {
    const member = members.find((entry) => entry.userId === id);
    return member?.nickname || member?.username || t('memberLabel', { id });
  }, [members, t]);
  useLayoutEffect(() => {
    if (!busy && focusAfterSend.current) {
      focusAfterSend.current = false;
      composerRef.current?.focus();
    }
  }, [busy]);

  const { agentOptions, mentionOptions } = useMemo(() => {
    const participants = view?.participants ?? [];
    const names = participants.map((participant) => memberName(participant.userId));
    const counts = new Map<string, number>();
    [...names, ...(view?.agents ?? []).map((agent) => agent.name)].forEach((name) => counts.set(name.toLowerCase(), (counts.get(name.toLowerCase()) ?? 0) + 1));
    const usedValues = new Set(['chief']);
    const chiefStatus: AgentPresence = chiefReady ? 'online' : chiefOffline ? 'offline' : 'unavailable';
    const options = [
      ...(overview?.chief.agentId != null
        ? [{ key: 'chief', value: 'Chief', label: t('chiefSender'), status: chiefStatus }] : []),
      ...participants.map((participant, index) => {
        const name = names[index];
        const needsIdentity = /^Chief(?=\s|$)/i.test(name) || (counts.get(name.toLowerCase()) ?? 0) > 1;
        let value = name.replace(/^Chief(?=\s|$)/i, (prefix) => `${prefix}#${participant.userId}`);
        if (needsIdentity && value === name) value = `${name}#${participant.userId}`;
        while (usedValues.has(value.toLowerCase())) value = `${value}#${participant.userId}`;
        usedValues.add(value.toLowerCase());
        return {
          key: `member-${participant.userId}`,
          value,
          label: needsIdentity ? t('mentionMemberLabel', { name, id: participant.userId }) : name,
        };
      }),
      ...(view?.agents ?? []).map(({ id, name }) => {
        const reserved = /^Chief(?=\s|$)/i.test(name);
        const duplicate = (counts.get(name.toLowerCase()) ?? 0) > 1 || usedValues.has(name.toLowerCase());
        const value = reserved ? name.replace(/^Chief/i, (prefix) => `${prefix}#AI${id}`)
          : duplicate ? `${name}#AI${id}` : name;
        usedValues.add(value.toLowerCase());
        const status: AgentPresence = !onlineAgentIds ? 'unknown' : onlineAgentIds.has(id) ? 'online' : 'offline';
        return { key: `agent-${id}`, value, label: t('mentionAgentLabel', { name: value }), status };
      }),
    ];
    return {
      agentOptions: options.filter((option) => 'status' in option),
      mentionOptions: options.filter((option) => !('status' in option) || option.status === 'online'),
    };
  }, [view?.participants, view?.agents, memberName, overview?.chief.agentId, chiefReady, chiefOffline, onlineAgentIds, t]);
  // rc-mentions tracks the highlighted row by index. Keep rows in place while the menu is open.
  const menuOptions = useMemo(() => {
    if (!openMentions) return mentionOptions;
    const current = new Map(mentionOptions.map((option) => [option.key, option]));
    return openMentions.map((option) => {
      const live = current.get(option.key);
      return live?.value === option.value ? live : { ...option, disabled: true };
    });
  }, [mentionOptions, openMentions]);
  const selectAgent = (key: string, value: string) => {
    if (key === 'chief') {
      setChiefAction((action) => action ?? 'REPLY');
      return;
    }
    const agent = view?.agents?.find((entry) => key === `agent-${entry.id}`);
    if (!agent) return;
    const target: AgentMention = { type: 'AGENT', id: agent.id, versionId: agent.versionId, name: value };
    setAgentMentions((current) => [...current.filter((prev) => prev.id !== agent.id), target]);
  };
  const insertAgent = (key: string, value: string) => {
    selectAgent(key, value);
    const present = key === 'chief' ? /(^|\s)@Chief(?=\s|$)/i.test(draft) : hasMention(draft, value);
    if (!present) setDraft(`${draft}${draft && !/\s$/.test(draft) ? ' ' : ''}@${value} `);
    composerRef.current?.focus();
  };
  const canCollaborate = Boolean(view?.canWrite);
  const canUseChief = canCollaborate && chiefReady;
  const unavailableMention = agentMentions.find((agent) =>
    !onlineAgentIds?.has(agent.id) || !view?.agents?.some((current) => current.id === agent.id && current.versionId === agent.versionId));
  const mentionDisabled = (key: string, status: AgentPresence) =>
    !canCollaborate || busy || status !== 'online' || (key === 'chief' && chiefBusy);
  const canSend = canCollaborate && !busy && !unavailableMention && (!chiefAction || (chiefReady && !chiefBusy))
    && (draft.trim().length > 0 || attachmentFiles.length > 0);
  const isCreator = view?.participants.some(
    (participant) => participant.userId === currentUserId && participant.role === CREATOR_ROLE,
  ) ?? false;

  const inviteParticipant = async () => {
    if (!inviteeId) {
      return;
    }
    setBusy(true);
    try {
      const rows = await discussionApi.inviteParticipant(key, inviteeId);
      setView((current) => (current ? { ...current, participants: rows } : current));
      setInviteeId(null);
    } catch {
      setError(t('participantFailed'));
    } finally {
      setBusy(false);
    }
  };

  const removeParticipant = async (userId: number) => {
    setBusy(true);
    try {
      const rows = await discussionApi.removeParticipant(key, userId);
      setView((current) => (current ? { ...current, participants: rows } : current));
    } catch {
      setError(t('participantFailed'));
    } finally {
      setBusy(false);
    }
  };

  const runAgents = async (agents: AgentMention[], messageId: number) => {
    setActiveAgents((current) => [...current, ...agents]);
    await Promise.all(agents.map(async (agent) => {
      let awaitingReply = false;
      try {
        const reply = await discussionApi.agentReply(key, messageId, agent.id);
        if (currentScopeRef.current !== scope) return;
        if (reply) {
          setMessages((current) => mergeMessages(current, [reply]));
        } else {
          awaitingReply = true;
          setActiveAgents((current) => current.map((item) => item === agent
            ? { ...item, replyTo: messageId, expiresAt: Date.now() + PENDING_REPLY_TIMEOUT_MS } : item));
        }
      } catch (failure) {
        if (currentScopeRef.current === scope) setError(failure instanceof ApiError
          ? failure.message : t('agentFailed', { name: agent.name }));
      } finally {
        if (!awaitingReply && currentScopeRef.current === scope) {
          setActiveAgents((current) => current.filter((item) => item !== agent));
        }
      }
    }));
  };

  const runChief = async (action: ChiefAction | 'SYNC_COMMENT', sourceMessageId?: number) => {
    if (!canUseChief || chiefBusy) return;
    const baseline = messagesRef.current.at(-1)?.id ?? 0;
    setActiveChiefAction(action);
    setSyncResult(null);
    setError(null);
    try {
      const result = sourceMessageId ? await discussionApi.chief(key, action, sourceMessageId)
        : await discussionApi.chief(key, action);
      if (currentScopeRef.current !== scope) return;
      if (result.pending) {
        setPendingChief({ action, afterId: baseline, sourceMessageId,
          requestId: result.requestId, expiresAt: Date.now() + PENDING_REPLY_TIMEOUT_MS });
        return;
      }
      if (action === 'SYNC_COMMENT') setSyncResult(result.alreadySynced ? 'alreadySynced' : 'synced');
      await load().catch(() => undefined);
    } catch (failure) {
      if (currentScopeRef.current === scope) setError(failure instanceof ApiError && failure.message.trim()
        ? failure.message : t(action === 'SYNC_COMMENT' ? 'syncFailed' : 'chiefFailed'));
    } finally {
      if (currentScopeRef.current === scope) setActiveChiefAction(null);
    }
  };

  const adoptProposal = async (messageId: number) => {
    if (!canUseChief) return;
    setBusy(true);
    try {
      await discussionApi.adoptProposal(key, messageId);
      await load();
    } catch {
      setError(t('adoptFailed'));
    } finally {
      setBusy(false);
    }
  };

  const copyMessageLink = async (messageId: number) => {
    const url = `${window.location.origin}${discussionPath(key, view!.discussion.tenantId, messageId)}`;
    try {
      await copyTextToClipboard(url);
    } catch {
      // Clipboard availability is optional; the link stays visible in the address bar.
    }
  };

  const pasteImages = (event: ClipboardEvent<HTMLElement>) => {
    if (!canCollaborate || busy) return;
    const images = filesFromClipboard(event.clipboardData).filter((file) => file.type.startsWith('image/'));
    if (images.length === 0) return;
    event.preventDefault();
    const uploads: UploadFile[] = images.map((image) => {
      // Chromium exposes File.lastModifiedDate as a read-only getter. Only add rc-upload's uid.
      const file = Object.assign(pastedFileForUpload(image), { uid: `paste-${++nextPasteId.current}` }) as NonNullable<UploadFile['originFileObj']>;
      return { uid: file.uid, name: file.name, size: file.size, type: file.type, originFileObj: file };
    });
    setAttachmentFiles((current) => [...current, ...uploads]);
  };

  const send = async () => {
    if (!canSend) {
      return;
    }
    setError(null);
    setBusy(true);
    try {
      let attachmentRefs: string | null = null;
      if (attachmentFiles.length > 0) {
        const files = attachmentFiles
          .map((file) => file.originFileObj)
          .filter((file): file is NonNullable<typeof file> => Boolean(file));
        const uploaded = await discussionApi.uploadAttachments(key, files);
        if (currentScopeRef.current !== scope) return;
        if (uploaded.length !== attachmentFiles.length) throw new Error('Incomplete attachment upload');
        attachmentRefs = JSON.stringify(uploaded.map((attachment) => attachment.id));
      }
      const selectedChief = chiefAction && overview?.chief.agentId;
      const agents = agentMentions.filter((agent) => hasMention(draft.trim(), agent.name));
      const mentions = [
        ...agents,
        ...memberMentions.filter((member) => hasMention(draft.trim(), member.name)),
        ...(selectedChief ? [{ type: 'CHIEF' as const, id: selectedChief }] : []),
      ];
      const posted = await discussionApi.post(key, {
        content: draft.trim() || undefined,
        kind: draft.trim() ? 'TEXT' : 'FILE',
        clientMsgId: newClientMessageId(),
        attachmentRefs,
        ...(mentions.length ? { mentions } : {}),
        ...(selectedChief && chiefAction ? { chiefAction } : {}),
      });
      if (currentScopeRef.current !== scope) return;
      focusAfterSend.current = true;
      setDraft('');
      setAgentMentions([]);
      setMemberMentions([]);
      setAttachmentFiles([]);
      setChiefAction(null);
      pendingScrollRef.current = 'bottom';
      setMessages((previous) => mergeMessages(previous, [posted]));
      if (agents.length) void runAgents(agents, posted.id);
      if (selectedChief && chiefAction) void runChief(chiefAction, posted.id);
      else void load().catch(() => undefined);
    } catch (failure) {
      if (currentScopeRef.current === scope) setError(failure instanceof ApiError
        ? failure.message : t(attachmentFiles.length ? 'attachmentFailed' : 'sendFailed'));
    } finally {
      if (currentScopeRef.current === scope) setBusy(false);
    }
  };

  const downloadAttachment = async (artifactId: number) => {
    try {
      const url = await discussionApi.attachmentLink(key, artifactId);
      const anchor = document.createElement('a');
      anchor.href = url;
      anchor.download = '';
      anchor.rel = 'noopener noreferrer';
      anchor.click();
    } catch {
      setError(t('attachmentFailed'));
    }
  };

  const copyAttachmentLink = async (artifactId: number) => {
    try {
      const url = await discussionApi.attachmentLink(key, artifactId);
      if (!(await copyTextToClipboard(url))) setError(t('attachmentFailed'));
    } catch {
      setError(t('attachmentFailed'));
    }
  };

  const runSearch = async (cursor?: number) => {
    if (!cursor && !keyword.trim()) {
      setSearchHits(null);
      setSearchCursor(null);
      return;
    }
    if (!cursor) {
      const senderId = Number(senderFilter);
      const from = fromFilter ? new Date(fromFilter).getTime() : undefined;
      const to = toFilter ? new Date(toFilter).getTime() : undefined;
      if (from != null && to != null && from > to) {
        setFiltersOpen(true);
        setError(t('invalidTimeRange'));
        return;
      }
      searchRequestRef.current = { keyword: keyword.trim(), filters: {
        senderId: Number.isFinite(senderId) && senderId > 0 ? senderId : undefined,
        from: from != null && Number.isFinite(from) ? from : undefined,
        to: to != null && Number.isFinite(to) ? to : undefined,
      } };
    }
    setSearching(true);
    try {
      const query = searchRequestRef.current;
      const result = await discussionApi.search(key, query.keyword, {
        ...query.filters, ...(cursor ? { cursor } : {}),
      });
      if (currentScopeRef.current !== scope) return;
      setSearchHits((previous) => cursor ? [...new Map([...(previous ?? []), ...result.messages]
        .map((message) => [message.id, message])).values()] : result.messages);
      setSearchCursor(result.nextCursor ?? null);
    } catch { setError(t('searchFailed')); }
    finally { setSearching(false); }
  };

  const locateMessage = (messageId: number) => {
    setSearchHits(null);
    const params = new URLSearchParams(searchParams);
    params.set('workspaceId', String(view!.discussion.tenantId));
    params.set('message', String(messageId));
    if (messageId === targetMessageId) {
      pendingScrollRef.current = messageId;
      setMessages((previous) => [...previous]);
    }
    setSearchParams(params);
  };

  const returnToLatest = () => {
    resetSearch();
    setNewMessages(false);
    const params = new URLSearchParams(searchParams);
    params.delete('message');
    setSearchParams(params, { replace: true });
    const wasContext = Boolean(targetMessageRef.current);
    targetMessageRef.current = 0;
    setFollowingCursor(null);
    pendingScrollRef.current = 'bottom';
    if (wasContext) {
      void discussionApi.messages(key).then((rows) => {
        pendingScrollRef.current = 'bottom';
        setMessages([...rows].reverse());
        setHasMore(rows.length >= 30);
      }).catch(() => setError(t('loadFailed')));
    } else setMessages((previous) => [...previous]);
  };

  const loadFollowing = async () => {
    if (!followingCursor || loadingMore) return;
    setLoadingMore(true);
    try {
      const context = await discussionApi.context(key, followingCursor);
      setMessages((previous) => mergeMessages(previous, context.messages));
      setFollowingCursor(context.afterCursor);
    } catch { setError(t('contextFailed')); }
    finally { setLoadingMore(false); }
  };

  const loadEarlier = async () => {
    if (!messages.length || loadingMore) {
      return;
    }
    setLoadingMore(true);
    try {
      const rows = await discussionApi.messages(key, messages[0].id);
      const list = messageListRef.current;
      if (list) pendingScrollRef.current = { height: list.scrollHeight, top: list.scrollTop };
      setMessages((previous) => mergeMessages(previous, rows));
      setHasMore(rows.length >= 30);
    } catch {
      setError(t('loadFailed'));
    } finally {
      setLoadingMore(false);
    }
  };

  const vote = async (roundId: number, groupKey: string, decision: VoteDecision) => {
    if (!workitemId || busy) {
      return;
    }
    setBusy(true);
    setError(null);
    let submitted = false;
    try {
      await approvalApi.vote(roundId, { groupKey, decision });
      submitted = true;
      setOverview(await approvalApi.overview(workitemId));
    } catch (failure) {
      setError(submitted
        ? t('approval.votedRefreshFailed')
        : failure instanceof ApiError && failure.message.trim()
          ? t('approval.voteFailedWithReason', { reason: failure.message })
          : t('approval.voteFailed'));
    } finally {
      setBusy(false);
    }
  };

  const submitApproval = async () => {
    if (!workitemId || !canUseChief || !overview?.policy || submitting) {
      return;
    }
    let stage: ApprovalSubmitStage = 'classify';
    setApprovalStage(stage);
    setError(null);
    try {
      await approvalApi.classify(workitemId);
      stage = 'freeze';
      setApprovalStage(stage);
      await approvalApi.freeze(workitemId);
      stage = 'openRound';
      setApprovalStage(stage);
      await approvalApi.openRound(workitemId);
      stage = 'refresh';
      setApprovalStage(stage);
      setOverview(await approvalApi.overview(workitemId));
    } catch (failure) {
      if (stage === 'refresh') {
        setError(t('approval.submittedRefreshFailed'));
      } else {
        const label = t(`approval.submitStages.${stage}`);
        setError(failure instanceof ApiError && failure.message.trim()
          ? t('approval.submitFailedWithReason', { stage: label, reason: failure.message })
          : t('approval.submitFailed', { stage: label }));
      }
    } finally {
      setApprovalStage(null);
    }
  };

  const copyMessage = async (message: DiscussionMessage) => {
    if (!message.content) {
      return;
    }
    try {
      await copyTextToClipboard(message.content);
    } catch {
      // Clipboard availability is optional; the message stays visible either way.
    }
  };

  const shareUrl = useMemo(
    () => (view ? `${window.location.origin}${discussionPath(key, view.discussion.tenantId)}` : ''),
    [view, key],
  );

  const copyShareLink = async (withInstructions = false) => {
    if (!shareUrl) {
      return;
    }
    const copied = await copyTextToClipboard(withInstructions ? t('mcpGuide.prompt', { url: shareUrl }) : shareUrl);
    void copyFeedback.open({
      key: 'discussion-share-link',
      type: copied ? 'success' : 'error',
      content: copied ? (withInstructions ? t('mcpGuide.copied') : t('shared:copy.linkCopied')) : t('shared:copy.failed'),
    });
  };

  if (!workspaceReady && linkedWorkspaceId > 0) {
    return <div className="discussion-page discussion-page-status">
      <Alert type="info" showIcon message={t('linkedWorkspaceRequired')}
        description={<Link to="/discussions">{t('backToDiscussions')}</Link>} />
    </div>;
  }

  if (!view) {
    if (blocked) {
      const denied = readFailureKey === 'accessDenied';
      return <div className="discussion-page discussion-page-status">
        <Alert type="warning" showIcon
          message={denied ? t('accessDenied') : t('notFoundInWorkspace', { workspace: workspace?.name || String(workspaceId) })}
          description={<>
            <p>{denied ? t('checkAccess') : linkedWorkspaceId ? t('checkLink') : t('checkWorkspace')}</p>
            <Link to="/discussions">{t('backToDiscussions')}</Link>
          </>} />
      </div>;
    }
    const initialError = readFailureKey ? t(readFailureKey) : error;
    return <div className="discussion-page discussion-page-status" aria-busy={!initialError}>
      {initialError ? <Alert type="error" message={initialError} action={<Button onClick={() => {
        void load().catch(() => undefined);
      }}>{t('retry')}</Button>} /> : null}
    </div>;
  }

  const round = overview?.round ?? null;
  const shown = searchHits ?? messages;
  const workitemPath = `/workitems/${view.discussion.workitemId}?workspaceId=${view.discussion.tenantId}`;
  const activeGrant = hasCurrentApprovalGrant(overview, isOpenLifecycle(view.discussion.lifecycle));
  const canSubmit = !overview?.needsChanges && (overview?.canSubmit ?? (!round || (!isPendingRound(round) && !activeGrant)
    || round.policyVersion !== overview?.policy?.version
    || Boolean(overview?.spec && round.specId !== overview.spec.id)));
  const voteLabel = (entry: string) => {
    const match = /^([1-9]\d*):(APPROVE|REJECT|CHANGES_REQUESTED)$/.exec(entry);
    if (!match) return entry;
    const id = Number(match[1]);
    if (!Number.isSafeInteger(id)) return entry;
    const decision = match[2] === 'APPROVE' ? t('approval.approve')
      : match[2] === 'REJECT' ? t('approval.reject') : t('approval.changes');
    return `${memberName(id)} · ${decision}`;
  };

  return (
    <div className="discussion-page discussion-page-detail">
      {copyFeedbackHolder}
      <Link className="discussion-back" to={`/discussions?workspaceId=${view.discussion.tenantId}`}>
        <ArrowLeftOutlined aria-hidden />{t('backToDiscussions')}
      </Link>
      <section className="discussion-main">
        <header className="discussion-header">
          <div>
            <h1>{view.workitem?.title ?? t('workitemLabel', { id: view.discussion.workitemId })}</h1>
            <div className="discussion-header-meta">
              <Tag color={isOpenLifecycle(view.discussion.lifecycle) ? 'blue' : 'default'}>
                {isOpenLifecycle(view.discussion.lifecycle) ? t('status.open') : t('status.readonly')}
              </Tag>
              {workitemId ? <Link to={workitemPath}>{t('openWorkitem')}</Link> : null}
              <Button size="small" onClick={() => void copyShareLink()}>
                {t('copyLink')}
              </Button>
              {canCollaborate && (
                <Popover key={scope} trigger="click" placement="bottomLeft" title={t('mcpGuide.title')} content={
                  <div className="discussion-mcp-guide">
                    <p>{t('mcpGuide.connected')}</p>
                    <Button type="primary" size="small" onClick={() => void copyShareLink(true)}>
                      {t('mcpGuide.copy')}
                    </Button>
                    <p>{t('mcpGuide.setup')}</p>
                    <Link to="/profile/settings?tab=mcp&create=1" target="_blank" rel="noopener noreferrer">
                      {t('mcpGuide.create')} <ExportOutlined aria-hidden />
                    </Link>
                  </div>
                }>
                  <Button size="small">{t('mcpGuide.entry')}</Button>
                </Popover>
              )}
            </div>
          </div>
          <div className="discussion-search-area">
            <Input.Search
              allowClear
              value={keyword}
              placeholder={t('searchPlaceholder')}
              suffix={
                <Button
                  size="small"
                  type="text"
                  aria-label={t('searchFilters')}
                  title={t('searchFilters')}
                  aria-expanded={filtersOpen}
                  aria-controls="discussion-search-filters"
                  icon={hasFilters ? <FilterFilled className="discussion-filter-active" /> : <FilterOutlined />}
                  onClick={() => setFiltersOpen((open) => !open)}
                />
              }
              onChange={(event) => setKeyword(event.target.value)}
              onSearch={(value) => value.trim() ? void runSearch() : resetSearch()}
              loading={searching}
              className="discussion-search"
            />
            <div id="discussion-search-filters" className="discussion-search-filters" hidden={!filtersOpen}>
              <Input
                value={senderFilter}
                placeholder={t('searchSender')}
                aria-label={t('searchSender')}
                onChange={(event) => setSenderFilter(event.target.value)}
                className="discussion-search-sender"
              />
              <Input
                type="datetime-local"
                value={fromFilter}
                placeholder={t('searchFrom')}
                aria-label={t('searchFrom')}
                onChange={(event) => setFromFilter(event.target.value)}
                className="discussion-search-time"
              />
              <Input
                type="datetime-local"
                value={toFilter}
                placeholder={t('searchTo')}
                aria-label={t('searchTo')}
                onChange={(event) => setToFilter(event.target.value)}
                className="discussion-search-time"
              />
              <Button size="small" onClick={() => void runSearch()}>
                {t('applySearch')}
              </Button>
            </div>
          </div>
        </header>

        {error ? <Alert type="error" showIcon closable message={error} onClose={() => setError(null)} /> : null}
        {readFailureKey ? <Alert type="error" showIcon closable message={t(readFailureKey)}
          onClose={() => setReadFailureKey(null)} /> : null}

        {canCollaborate && overview && !overview.chief.ready ? (
          <Alert
            type="warning"
            showIcon
            message={t('chiefNotReady')}
            description={chiefOffline ? t('chiefOfflineHint') : overview.chief.reason ?? t('chiefConfigHint')}
          />
        ) : null}

        {searchHits !== null || targetMessageId || newMessages ? (
          <div className="discussion-search-navigation">
            {searchHits !== null && searchHits.length === 0 ? <span>{t('crossSearchEmpty')}</span> : null}
            <Button size="small" onClick={returnToLatest}>{newMessages ? t('newMessages') : t('returnLatest')}</Button>
            {searchHits !== null && searchCursor ? <Button size="small" loading={searching}
              onClick={() => void runSearch(searchCursor)}>{t('searchMore')}</Button> : null}
          </div>
        ) : null}

        {!searchHits && hasMore ? (
          <Button className="discussion-load-earlier" size="small" loading={loadingMore} onClick={() => void loadEarlier()}>
            {t('loadEarlier')}
          </Button>
        ) : null}
        <ol className="discussion-messages" ref={messageListRef}>
          {shown.map((message) => {
            const divider = !searchHits && unreadAnchorId === message.id ? (
              <li className="discussion-unread-divider">{t('unreadDivider')}</li>
            ) : null;
            if (isSystemMessage(message)) {
              return (
                <Fragment key={message.id}>
                  {divider}
                  <li id={`message-${message.id}`} className="discussion-system">
                    <span>{discussionMessageLabel(message, t)}</span>
                    {message.createdAt ? <time>{formatDateTime(message.createdAt)}</time> : null}
                  </li>
                </Fragment>
              );
            }
            const mine = isHumanMessage(message) && message.senderId === currentUserId;
            const ai = isAiMessage(message);
            const replyTo = ai && !message.revoked ? message.replyToId : null;
            const question = replyTo ? messages.find((entry) => entry.id === replyTo && !entry.revoked) : null;
            return (
              <Fragment key={message.id}>
                {divider}
                <li id={`message-${message.id}`} className={`discussion-row ${mine ? 'discussion-row-mine' : 'discussion-row-other'} ${targetMessageId === message.id ? 'discussion-row-target' : ''}`}>
                  <div className={ai ? 'discussion-bubble discussion-bubble-ai' : 'discussion-bubble'}
                    role={ai ? 'group' : undefined} aria-label={ai ? t('aiReply') : undefined}>
                    <div className="discussion-bubble-meta">
                      {ai ? (
                        <AiIdentity name={isChiefMessage(message) ? t('chiefSender')
                          : localAgentLabel(message.senderType, memberName(message.senderId), t)
                            ?? view.agents?.find((agent) => agent.id === message.senderId)?.name
                            ?? t('agentSender', { id: message.senderId })} aiBadge title={t('aiReply')} />
                      ) : (
                        <span>{mine ? t('meSender') : memberName(message.senderId)}</span>
                      )}
                      {replyTo && <Button size="small" type="link" onClick={() => locateMessage(replyTo)}>
                        {question ? t('replyToMember', { name: memberName(question.senderId) }) : t('viewQuestion')}
                      </Button>}
                      {message.createdAt ? <time>{formatDateTime(message.createdAt)}</time> : null}
                      <span className="discussion-message-actions">
                        {message.content ? (
                          <Button size="small" type="text" onClick={() => void copyMessage(message)}>
                            {t('copyMessage')}
                          </Button>
                        ) : null}
                        <Button size="small" type="text" onClick={() => void copyMessageLink(message.id)}>
                          {t('copyMessageLink')}
                        </Button>
                      </span>
                      {searchHits !== null ? <Button size="small" type="link" onClick={() => locateMessage(message.id)}>
                        {t('locateContext')}
                      </Button> : null}
                    </div>
                    <div className="discussion-bubble-body">
                      {message.revoked ? t('messageRevoked') : message.content ? (
                        <MarkdownView content={message.content} copyCodeBlocks
                          mentionNames={message.mentions?.map((mention) => mention.type === 'CHIEF' ? 'Chief' : mention.name)} />
                      ) : null}
                    </div>
                    {!message.revoked && message.attachmentRefs ? (
                      <div className="discussion-attachments">
                        <span>{t('attachments')}</span>
                        {parseAttachmentIds(message.attachmentRefs).length > 0 ? (
                          parseAttachmentIds(message.attachmentRefs).map((artifactId) => (
                            <span key={artifactId} className="discussion-attachment-item">
                              <Tag>{t('attachmentLabel', { id: artifactId })}</Tag>
                              <OpenDiscussionAttachment discussionKey={key} artifactId={artifactId} />
                              <Button size="small" type="link" onClick={() => void downloadAttachment(artifactId)}>
                                {t('downloadAttachment')}
                              </Button>
                              <Button size="small" type="link" onClick={() => void copyAttachmentLink(artifactId)}>
                                {t('copyAttachmentLink')}
                              </Button>
                            </span>
                          ))
                        ) : (
                          <Tag>{message.attachmentRefs}</Tag>
                        )}
                      </div>
                    ) : null}
                  </div>
                </li>
              </Fragment>
            );
          })}
        </ol>
        {!searchHits && followingCursor ? <Button size="small" className="discussion-load-earlier" loading={loadingMore}
          onClick={() => void loadFollowing()}>{t('loadFollowing')}</Button> : null}

        {activeAgents.length > 0 && <div className="discussion-chief-progress" role="status" aria-live="polite">
          <LoadingOutlined spin aria-hidden />{t('agentWorking', { name: activeAgents.map((a) => a.name).join(', ') })}
        </div>}
        {chiefBusy && <div className="discussion-chief-progress" role="status" aria-live="polite">
          <LoadingOutlined spin aria-hidden />{t('chiefWorking')}
        </div>}
        {view.canWrite ? (
          <footer className="discussion-composer" onPasteCapture={pasteImages}>
            {unavailableMention && <div role="status" className="discussion-mention-warning">
              {t('agentMentionUnavailable', { name: unavailableMention.name })}
            </div>}
            <div className="discussion-composer-attachments">
              <Upload
                multiple
                listType="picture"
                className="discussion-attachment-upload"
                disabled={!canCollaborate || busy}
                beforeUpload={() => false}
                fileList={attachmentFiles}
                onChange={({ fileList }) => setAttachmentFiles(fileList)}
              >
                <Button size="small">{t('addAttachment')}</Button>
              </Upload>
              {memberMentions.map((member) => <Tag color="blue" key={member.id}>{t('mentionedMember', { name: member.name })}</Tag>)}
              {agentOptions.map(({ key: agentKey, value, status }) => (
                <Button size="small" key={agentKey} title={t(`agentPresence.${status}`)}
                  disabled={mentionDisabled(agentKey, status)}
                  onClick={() => insertAgent(agentKey, value)}>
                  {t('mentionShortcut', { name: value })}
                </Button>
              ))}
              {chiefAction ? <>
                <Tag closable onClose={() => setChiefAction(null)}>{t('chiefSender')}</Tag>
                <Select<ChiefAction> size="small" aria-label={t('chiefAction')} value={chiefAction}
                  onChange={setChiefAction} options={[
                    { value: 'REPLY', label: t('chiefReply') },
                    { value: 'SUMMARY', label: t('chiefSummary') },
                    { value: 'SCOPE', label: t('chiefScope') },
                    { value: 'PROPOSE', label: t('chiefPropose') },
                  ]} />
              </> : null}
            </div>
            <Mentions
              ref={composerRef}
              value={draft}
              autoSize={{ minRows: 2, maxRows: 6 }}
              disabled={!canCollaborate || busy}
              placeholder={t('inputPlaceholder')}
              options={menuOptions}
              onSearch={() => setOpenMentions(mentionOptions)}
              onBlur={() => setOpenMentions(null)}
              onSelect={(option) => {
                // Keyboard selection can still call onChange followed by onSelect for a disabled row.
                if (option.disabled) {
                  setDraft(draft);
                  return;
                }
                if (option.key === 'chief' || String(option.key).startsWith('agent-')) {
                  if (option.value) selectAgent(String(option.key), option.value);
                } else {
                  const participant = view.participants.find((entry) => option.key === `member-${entry.userId}`);
                  if (!participant || !option.value) return;
                  const member: MemberMention = { type: 'HUMAN', id: participant.userId, name: option.value };
                  setMemberMentions((current) => [...current.filter((prev) => prev.id !== member.id), member]);
                }
              }}
              onChange={(value) => {
                setOpenMentions(null);
                setDraft(value);
                setAgentMentions((current) => current.filter((agent) => hasMention(value, agent.name)));
                setMemberMentions((current) => current.filter((member) => hasMention(value, member.name)));
                if (!/(^|\s)@Chief(?=\s|$)/i.test(value)) setChiefAction(null);
              }}
              onPressEnter={(event) => {
                if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
                  event.preventDefault();
                  void send();
                }
              }}
            />
            <Button type="primary" loading={busy} disabled={!canSend} onClick={() => void send()}>
              {t('send')}
            </Button>
          </footer>
        ) : (
          <footer className="discussion-readonly">{t('readOnlyNotice')}</footer>
        )}
      </section>

      <aside className="discussion-sidebar">
        {view.workitem && <WorkitemPreview item={view.workitem} path={workitemPath} key={view.workitem.workitemId} />}
        <DiscussionFilesPanel key={scope} discussionKey={key} writable={canCollaborate}
          version={messages.filter(m => m.attachmentRefs || m.kind === 'CHIEF_REPLY').map(m => m.id).join(',')}
          onSaved={load} canAskChief={canUseChief && !chiefBusy && !draft.trim() && !busy}
          onReference={(file, sync) => {
            if (sync) {
              setChiefAction('REPLY');
              setDraft(`@Chief /sync #file:${file.id}`);
            } else {
              const ref = `#file:${file.id}`;
              setDraft(previous => previous.includes(`${ref} `) ? previous
                : `${previous.trimEnd()} ${ref} ${file.name} `.trimStart());
            }
            composerRef.current?.focus();
          }} />
        <section className="discussion-participants" aria-labelledby="discussion-participants-title">
          <h2 id="discussion-participants-title">{t('participantsTitle')}</h2>
          <Tabs key={view.discussion.discussionKey} size="small" defaultActiveKey="people" items={[
            { key: 'people', label: t('peopleTab'), children: <>
              <ul className="discussion-participant-list">
                {view.participants.map((participant) => (
                  <li key={participant.userId} className="discussion-participant">
                    <Avatar size={28}>
                      {Array.from(memberName(participant.userId).trim())[0]}
                    </Avatar>
                    <span className="discussion-participant-name">{memberName(participant.userId)}</span>
                    {participant.role === CREATOR_ROLE ? <Tag>{t('participantCreator')}</Tag> : null}
                    {canRemoveParticipant(isCreator, participant.role) ? (
                      <Button size="small" type="text" icon={<CloseOutlined />}
                        aria-label={t('removeParticipant')} title={t('removeParticipant')} disabled={busy}
                        onClick={() => void removeParticipant(participant.userId)} />
                    ) : null}
                  </li>
                ))}
              </ul>
              {isCreator ? (
                <div className="discussion-invite">
                  <Select<number> size="small" showSearch allowClear optionFilterProp="label"
                    value={inviteeId ?? undefined} disabled={busy}
                    aria-label={t('invitePlaceholder')} placeholder={t('invitePlaceholder')}
                    options={members
                      .filter((member) => !view.participants.some((item) => item.userId === member.userId))
                      .map((member) => ({ value: member.userId, label: memberName(member.userId) }))}
                    onChange={(value) => setInviteeId(value ?? null)} />
                  <Button size="small" disabled={!inviteeId || busy} onClick={() => void inviteParticipant()}>
                    {t('inviteParticipant')}
                  </Button>
                </div>
              ) : null}
            </> },
            { key: 'agents', label: t('agentsTab'), children: agentOptions.length ? (
              <ul className="discussion-participant-list discussion-agents">
                {agentOptions.map(({ key, value, status }) => {
                  const StatusIcon = presenceIcons[status];
                  const statusLabel = t(`agentPresence.${status}`);
                  return (
                    <li key={key}>
                      <Button type="text" className="discussion-agent" data-agent-key={key}
                        aria-label={t('mentionAgent', { name: value })} aria-description={statusLabel} title={statusLabel}
                        disabled={mentionDisabled(key, status)} onClick={() => insertAgent(key, value)}>
                        <span className="discussion-agent-identity">
                          <AiIdentity name={value} title={value} avatar icon />
                          <StatusIcon className="discussion-agent-status" data-status={status} title={statusLabel} aria-hidden />
                        </span>
                        <span aria-hidden="true" className="discussion-agent-at">{t('mentionSymbol')}</span>
                      </Button>
                    </li>
                  );
                })}
              </ul>
            ) : <span className="discussion-agents-empty">{t('noAvailableAgents')}</span> },
          ]} />
        </section>
        {overview?.policy || round || overview?.grant || overview?.spec ? (
        <section className="discussion-approval">
        <h2>{t('approval.title')}</h2>
        {overview?.policy ? (
          <p className="discussion-approval-line">
            {t('approval.policyVersion', { version: overview.policy.version })}
          </p>
        ) : (
          <p className="discussion-approval-line">{t('approval.noPolicy')}</p>
        )}
        {overview?.needsChanges ? <Alert type="warning" showIcon message={t('approval.needsChanges')} /> : null}
        {overview?.grant ? (
          <Alert
            type={activeGrant ? 'success' : 'warning'}
            showIcon
            message={activeGrant
              ? t('approval.grantActive', { status: approvalStatusLabel(overview.grant.status, t) })
              : t('approval.grantNeedsReview')}
            description={
              <>
                {!activeGrant ? <p>{t('approval.grantHistoryStatus', { status: approvalStatusLabel(overview.grant.status, t) })}</p> : null}
                {overview.grant.expiresAt ? t('approval.grantExpires', { time: formatDateTime(overview.grant.expiresAt) }) : null}
              </>
            }
          />
        ) : overview?.policy ? (
          <Alert type="info" showIcon message={t('approval.grantMissing')} />
        ) : null}

        {overview?.policy && canSubmit ? (
          <Button className="discussion-approval-submit" type="primary" loading={submitting} disabled={!canUseChief} onClick={() => void submitApproval()}>
            {approvalStage
              ? t('approval.submitProgress', { stage: t(`approval.submitStages.${approvalStage}`) })
              : round ? t('approval.resubmit') : t('approval.submit')}
          </Button>
        ) : null}
        {round ? (
          <div className="discussion-round">
            <h3>{t('approval.round', { no: round.roundNo, status: approvalStatusLabel(round.status, t) })}</h3>
            <Button size="small" onClick={() => setSpecReview({ roundNo: round.roundNo,
              inspection: inspectRoundExecutionSpec(overview, workitemId) })}>{t('spec.open')}</Button>
            {round.groups.map((group) => (
              <div key={group.groupKey} className="discussion-group">
                <div className="discussion-group-head">
                  <strong>{group.groupKey}</strong>
                  <span>
                    {t('approval.groupRule', {
                      rule: approvalRuleLabel(group.ruleType, t),
                      threshold: group.threshold,
                      members: group.memberIds.length,
                    })}
                  </span>
                </div>
                <p className="discussion-group-members">{t('approval.reviewers', { members: group.memberIds.map(memberName).join(', ') })}</p>
                {group.requiredUserId ? <p>{t('approval.requiredReviewer', { member: memberName(group.requiredUserId) })}</p> : null}
                <div className="discussion-group-votes">
                  {group.votes.map((voteEntry) => (
                    <Tag key={voteEntry}>{voteLabel(voteEntry)}</Tag>
                  ))}
                </div>
                {isPendingRound(round) && view.canWrite && group.memberIds.includes(currentUserId ?? 0) ? (
                  <div className="discussion-group-actions">
                    <Button size="small" type="primary" disabled={busy || !chiefReady} onClick={() => void vote(round.id, group.groupKey, 'APPROVE')}>
                      {t('approval.approve')}
                    </Button>
                    <Button size="small" disabled={busy} onClick={() => void vote(round.id, group.groupKey, 'CHANGES_REQUESTED')}>
                      {t('approval.changes')}
                    </Button>
                    <Button size="small" danger disabled={busy} onClick={() => void vote(round.id, group.groupKey, 'REJECT')}>
                      {t('approval.reject')}
                    </Button>
                  </div>
                ) : null}
              </div>
            ))}
          </div>
        ) : null}
        {overview?.spec ? (
          <p className="discussion-approval-line">
            {t('approval.currentSpec', { no: overview.spec.specNo, digest: overview.spec.contentDigest.slice(0, 12) })}
          </p>
        ) : null}

        </section>
        ) : null}
        <section className="discussion-chief">
        <div className="discussion-chief-actions">
          <h2>{t('chiefTitle')}</h2>
          {chiefActions.map(([action, label]) => (
            <Button key={action} size="small" disabled={!canUseChief || chiefBusy}
              loading={activeChiefAction === action} onClick={() => void runChief(action)}>
              {t(label)}
            </Button>
          ))}
          <span className="discussion-approval-line">{t('syncHint')}</span>
          {syncResult ? <Alert type="success" showIcon closable message={t(syncResult)} onClose={() => setSyncResult(null)} /> : null}
        </div>
        {proposals.length > 0 ? (
          <div className="discussion-proposals">
            <h3>{t('proposals')}</h3>
            {proposals.map((proposal) => (
              <ProposalCard
                key={proposal.messageId}
                proposal={proposal}
                busy={busy}
                disabled={!canUseChief}
                onAdopt={(messageId) => void adoptProposal(messageId)}
              />
            ))}
          </div>
        ) : null}
        </section>
      </aside>
      {specReview ? <ExecutionSpecDrawer inspection={specReview.inspection} roundNo={specReview.roundNo}
        onClose={() => setSpecReview(null)} /> : null}
    </div>
  );
}
