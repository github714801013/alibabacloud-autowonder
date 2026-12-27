import { i18n } from '@/shared/i18n';
import { useTranslation } from 'react-i18next';
import { useEffect, useMemo, useRef, useState, type ClipboardEvent, type DragEvent, type CSSProperties, type ChangeEvent, type KeyboardEvent } from 'react';
import { Alert, Button, Input, Select, Space, Spin, message } from 'antd';
import type { TextAreaRef } from 'antd/es/input/TextArea';
import { PaperClipOutlined } from '@ant-design/icons';
import { AwStrokeIcon } from '@/shared/ui/AwStrokeIcon';
import { MentionMenu, type MentionMenuRow, type MentionMenuSection } from '@/shared/ui/MentionMenu';
import { useQuery } from '@tanstack/react-query';
import { useAddComment, useMentionCandidates, useUploadRequirementDocuments } from '../hooks';
import type { Artifact, Comment as WorkitemComment, Participant } from '@/shared/types/workitem';
import { executionApprovalPath } from '../executionApproval';
import { ApiError, ErrorCodes } from '@/shared/types/common';
import { useAccessCommand } from '@/shared/auth/useAccessCommand';
import { getAiCollaborationDefaults } from '@/features/settings/api';
import { readLocalClarifyDefaults } from '@/features/settings/aiDefaults';
import { renderPromptTemplate, resolvePromptTemplates } from '@/features/settings/clarificationPromptTemplates';
import {
  DOCUMENT_ACCEPT_ATTRIBUTE, DOCUMENT_UPLOAD_MESSAGES, PartialDocumentUploadError, documentsFromDataTransfer,
  filesFromClipboard, pastedFileForUpload, transferContainsFiles, validateDocumentSelection,
  type DocumentUploadProgress,
} from '@/shared/lib/documentUpload';
import { CommentAttachment, commentAttachmentMarkdown, type CommentAttachmentDraft } from './CommentAttachment';
import './mobileCommentInput.css';

interface CommentInputProps {
  mobile?: { onTransition: () => void };
  workitemId: string;
  participants?: Participant[];
  documents?: Artifact[];
}

interface WorkitemMentionOption {
  key: string;
  value: string;
  targetId: number;
  targetType: 'AGENT' | 'HUMAN';
  squadName: string | null;
  currentSquad: boolean;
  displayId: string | null;
  online: boolean | null;
}

const MENTION_QUERY_DEBOUNCE_MS = 200;

const composerTextStyle: CSSProperties = {
  fontFamily: 'inherit',
  fontSize: 'var(--aw-fs-body)',
  lineHeight: 'var(--aw-lh-body)',
  letterSpacing: 0,
  whiteSpace: 'pre-wrap',
  overflowWrap: 'break-word',
};

function findActiveMentionQuery(value: string, caretIndex: number): string | null {
  const textBeforeCaret = value.slice(0, caretIndex);
  const mentionStart = textBeforeCaret.lastIndexOf('@');

  if (mentionStart < 0) return null;

  const query = textBeforeCaret.slice(mentionStart + 1);
  if (/\s/.test(query)) return null;

  return query;
}

// 名称边界判重：名称按字面转义，名称后不能紧跟字母/数字/下划线/#/-，避免包含关系误判。
function findMentionMatch(value: string, name: string): RegExpExecArray | null {
  const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return new RegExp(`@${escaped}(?![\\p{L}\\p{N}_#-])`, 'u').exec(value);
}

/** Fills pending drafts with uploaded artifacts in order; already-uploaded drafts stay untouched. */
function mergeUploadedArtifacts(drafts: CommentAttachmentDraft[], uploaded: readonly Artifact[]): CommentAttachmentDraft[] {
  let index = 0;
  return drafts.map((draft) => {
    if (draft.artifact) return draft;
    const artifact = uploaded[index];
    index += 1;
    return artifact ? { ...draft, artifact } : draft;
  });
}

export function CommentInput({ mobile, workitemId, participants = [], documents = [] }: CommentInputProps) {
  const { t } = useTranslation('workitem');
  const [content, setContent] = useState('');
  const [selectedTemplateId, setSelectedTemplateId] = useState<string | undefined>();
  const [targetAgentIds, setTargetAgentIds] = useState<number[]>([]);
  const [targetHumanIds, setTargetHumanIds] = useState<number[]>([]);
  const [selectedMentionNames, setSelectedMentionNames] = useState<Map<string, string>>(new Map());
  const [mentionQuery, setMentionQuery] = useState<string | null>(null);
  const mentionQueryRef = useRef<string | null>(null);
  const [debouncedMentionQuery, setDebouncedMentionQuery] = useState<string | null>(null);
  const [activeMentionIndex, setActiveMentionIndex] = useState(0);
  const [isExpanded, setIsExpanded] = useState(false);
  const [deliveryClosed, setDeliveryClosed] = useState(false);
  const [interactionWarnings, setInteractionWarnings] = useState<NonNullable<WorkitemComment['interactionWarnings']>>([]);
  useEffect(() => { setInteractionWarnings([]); }, [workitemId]);
  const textAreaRef = useRef<TextAreaRef>(null);
  const { mutate, isPending } = useAddComment();
  const { data: mentionCandidates, isFetching: candidatesFetching } = useMentionCandidates(workitemId, debouncedMentionQuery);
  // 快捷 @ 独立读取无查询词候选；null 与 '' 共享同一缓存键，且不回退到 participants。
  const {
    data: quickMentionCandidatesData,
    isLoading: quickMentionCandidatesLoading,
    isError: quickMentionCandidatesError,
  } = useMentionCandidates(workitemId, null);
  const accessCommand = useAccessCommand();
  const uploadMutation = useUploadRequirementDocuments(workitemId);
  const [attachments, setAttachments] = useState<CommentAttachmentDraft[]>([]);
  const [uploadProgress, setUploadProgress] = useState<DocumentUploadProgress | null>(null);
  const [sending, setSending] = useState(false);
  const sendLock = useRef(false);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const [dragActive, setDragActive] = useState(false);
  const dragDepth = useRef(0);
  const busy = isPending || sending;

  const aiDefaults = useQuery({
    queryKey: ['ai-collaboration-defaults'],
    queryFn: getAiCollaborationDefaults,
    staleTime: 5 * 60_000,
  });
  // 本地模板覆盖仅对非所有者生效，且需空间配置查询成功后参与解析，与澄清面板保持一致。
  const localClarifyDefaults = useMemo(
    () => (aiDefaults.data?.owner ? {} : readLocalClarifyDefaults()),
    [aiDefaults.data?.owner],
  );
  const builtinTemplateTexts = useMemo(() => ({
    firstName: t('clarification.builtinFirstTemplateName'),
    firstContent: t('clarification.bootstrapPrompt', { workitemId: '{{workitemId}}' }),
    reclarifyName: t('clarification.builtinReclarifyTemplateName'),
    reclarifyContent: t('clarification.reclarifyPrompt', { workitemId: '{{workitemId}}' }),
  }), [t]);
  const spacePromptTemplates = aiDefaults.data?.clarify?.promptTemplates;
  const useLocalTemplateOverrides = aiDefaults.isSuccess && spacePromptTemplates !== undefined;
  const resolvedTemplates = useMemo(
    () => resolvePromptTemplates(
      builtinTemplateTexts,
      spacePromptTemplates,
      useLocalTemplateOverrides ? localClarifyDefaults : {},
    ),
    [builtinTemplateTexts, spacePromptTemplates, useLocalTemplateOverrides, localClarifyDefaults],
  );
  const templateOptions = useMemo(() => {
    const optionsOf = (kind: 'builtin' | 'custom') => resolvedTemplates.templates
      .filter((template) => template.kind === kind)
      .map((template) => ({ value: template.id, label: template.name }));
    const custom = optionsOf('custom');
    return [
      { label: t('comment.builtinTemplateGroup'), options: optionsOf('builtin') },
      ...(custom.length > 0 ? [{ label: t('comment.customTemplateGroup'), options: custom }] : []),
    ];
  }, [resolvedTemplates, t]);

  const selectFiles = (files: File[]) => {
    if (sendLock.current || isPending || files.length === 0) return;
    accessCommand('READ_WRITE', t('comment.attachFiles'), () => {
      // Uploaded attachments may already be in the refreshed document query. Count them once.
      const saved = new Map(documents.map((document) => [String(document.id), document]));
      attachments.forEach(({ artifact }) => { if (artifact) saved.set(String(artifact.id), artifact); });
      const pending = attachments.filter(({ artifact }) => !artifact).map(({ file }) => file);
      const existing = [...saved.values()];
      const verdict = validateDocumentSelection(files, {
        existingNames: [...existing.map((document) => document.name.replace(/^requirements\//, '')), ...pending.map((file) => file.name)],
      });
      if (!verdict.ok) {
        message.error(verdict.message);
        return;
      }
      setAttachments((current) => [...current, ...files.map((file) => ({ file }))]);
    });
  };

  const handlePaste = (event: ClipboardEvent<HTMLDivElement>) => {
    const files = filesFromClipboard(event.clipboardData);
    if (files.length === 0) return;
    event.preventDefault();
    selectFiles(files.map((file) => pastedFileForUpload(file)));
  };

  const handleDrop = (event: DragEvent<HTMLDivElement>) => {
    if (!transferContainsFiles(event.dataTransfer)) return;
    event.preventDefault();
    dragDepth.current = 0;
    setDragActive(false);
    if (busy) return;
    const { files, containsDirectory } = documentsFromDataTransfer(event.dataTransfer);
    if (containsDirectory || files.length === 0) {
      message.error(containsDirectory ? DOCUMENT_UPLOAD_MESSAGES.directory : DOCUMENT_UPLOAD_MESSAGES.noLocalFile);
      return;
    }
    selectFiles(files);
  };

  const finishSending = () => {
    sendLock.current = false;
    setSending(false);
  };

  const allMentionCandidates = useMemo(
    () => mentionCandidates ?? participants,
    [mentionCandidates, participants],
  );

  // 快捷按钮严格使用候选响应中的 online/agentKind；不展示离线、在线未知、Chief 或人类成员。
  const quickMentionCandidates = useMemo<Participant[]>(() => {
    if (quickMentionCandidatesLoading || quickMentionCandidatesError) return [];
    return (quickMentionCandidatesData ?? []).filter((candidate) => (
      candidate.isAgent === true
      && candidate.online === true
      && candidate.agentKind === 'STANDARD'
      && typeof candidate.name === 'string'
      && candidate.name.trim().length > 0
    ));
  }, [quickMentionCandidatesData, quickMentionCandidatesError, quickMentionCandidatesLoading]);

  // 候选人请求按防抖合并；防抖窗口内 mentionOptions 继续用上一批候选人做本地过滤，菜单不会闪空。
  useEffect(() => {
    if (mentionQuery === null) {
      setDebouncedMentionQuery(null);
      return;
    }
    const timer = window.setTimeout(() => setDebouncedMentionQuery(mentionQuery), MENTION_QUERY_DEBOUNCE_MS);
    return () => window.clearTimeout(timer);
  }, [mentionQuery]);

  const participantByTarget = useMemo(() => {
    const byTarget = new Map<string, Participant>();
    [...participants, ...allMentionCandidates].forEach((item) => {
      byTarget.set(`${item.isAgent ? 'AGENT' : 'HUMAN'}:${Number(item.userId)}`, item);
    });
    return byTarget;
  }, [allMentionCandidates, participants]);

  const mentionOptions = useMemo<WorkitemMentionOption[]>(() => {
    const normalizedQuery = mentionQuery?.toLowerCase() ?? '';
    // 请求结果已按当前输入由服务端过滤（含用户名/邮箱等本地不可见的匹配字段），不再按 label 二次过滤。
    const serverFiltered = mentionCandidates !== undefined
      && mentionQuery !== null
      && debouncedMentionQuery === mentionQuery;

    return allMentionCandidates
      .filter((item) => typeof item.name === 'string' && item.name.trim() !== '')
      .filter((item) => serverFiltered
        || item.name.toLowerCase().includes(normalizedQuery)
        || String(item.displayId ?? item.userId).toLowerCase().includes(normalizedQuery))
      .map((item) => {
        const targetType: 'AGENT' | 'HUMAN' = item.isAgent ? 'AGENT' : 'HUMAN';
        const targetId = Number(item.userId);
        return {
          key: `${targetType}:${targetId}`,
          value: item.name,
          targetId,
          targetType,
          squadName: item.squadName ?? null,
          currentSquad: Boolean(item.currentSquad),
          displayId: item.displayId ?? null,
          online: item.online ?? null,
        };
      });
  }, [allMentionCandidates, debouncedMentionQuery, mentionCandidates, mentionQuery]);

  // 只有后端返回小队信息时才插入分组标题；旧数据与降级场景保持原来的平铺菜单。
  const showMentionSquadGroups = useMemo(
    () => mentionOptions.some((option) => option.currentSquad || option.squadName != null),
    [mentionOptions],
  );

  const activeOption = mentionOptions[activeMentionIndex];
  const activeKey = activeOption?.key ?? null;
  const optionsByKey = useMemo(() => new Map(mentionOptions.map((option) => [option.key, option])), [mentionOptions]);

  const toMentionRow = (option: WorkitemMentionOption): MentionMenuRow => ({
    key: option.key,
    name: option.value,
    isAgent: option.targetType === 'AGENT',
    active: option.key === activeKey,
    online: option.online,
    meta: [
      option.targetType === 'AGENT' ? option.squadName : (option.displayId ?? option.squadName),
      option.targetType === 'AGENT' ? t('comment.agent') : t('comment.human'),
    ],
    query: mentionQuery,
  });

  const mentionSections: MentionMenuSection[] = (() => {
    if (!showMentionSquadGroups) {
      return [{ key: 'all', rows: mentionOptions.map(toMentionRow) }];
    }

    const sections: MentionMenuSection[] = [];
    const currentSquadOptions = mentionOptions.filter((option) => option.currentSquad);
    if (currentSquadOptions.length > 0) {
      sections.push({
        key: 'current',
        label: t('comment.mentionGroupCurrentSquadUnknown'),
        squadName: currentSquadOptions[0].squadName,
        rows: currentSquadOptions.map(toMentionRow),
      });
    }
    const otherOptions = mentionOptions.filter((option) => !option.currentSquad);
    if (otherOptions.length > 0) {
      sections.push({
        key: 'others',
        label: t('comment.mentionGroupOthers'),
        rows: otherOptions.map(toMentionRow),
      });
    }
    return sections;
  })();

  // keyup/click 常推导出与当前相同的查询；先比对 ref 直接跳过 setState，避免无意义重渲染。
  const applyMentionQuery = (nextQuery: string | null) => {
    if (mentionQueryRef.current === nextQuery) return;
    mentionQueryRef.current = nextQuery;
    setMentionQuery(nextQuery);
  };

  const updateMentionQuery = (value: string, caretIndex: number) => {
    applyMentionQuery(findActiveMentionQuery(value, caretIndex));
  };

  const clearMentionQuery = () => {
    applyMentionQuery(null);
  };

  useEffect(() => {
    setActiveMentionIndex(0);
  }, [mentionQuery]);

  const activeMentionIndexRef = useRef(activeMentionIndex);
  activeMentionIndexRef.current = activeMentionIndex;
  useEffect(() => {
    const current = activeMentionIndexRef.current;
    const next = mentionOptions.length === 0 ? 0 : Math.min(current, mentionOptions.length - 1);
    if (next !== current) setActiveMentionIndex(next);
  }, [mentionOptions.length]);

  const hasMentionText = (value: string, targetType: 'AGENT' | 'HUMAN', targetId: number) => {
    const key = `${targetType}:${targetId}`;
    const name = selectedMentionNames.get(key) ?? participantByTarget.get(key)?.name;
    return name != null && value.includes(`@${name}`);
  };

  const syncSelectedMentions = (value: string) => {
    // filter 不改变相对顺序，长度不变即结果与原数组等价；返回原引用可避免每次按键都触发一次状态更新。
    setTargetAgentIds((current) => {
      const next = current.filter((agentId) => hasMentionText(value, 'AGENT', agentId));
      return next.length === current.length ? current : next;
    });
    setTargetHumanIds((current) => {
      const next = current.filter((humanId) => hasMentionText(value, 'HUMAN', humanId));
      return next.length === current.length ? current : next;
    });
  };

  // 已存在完整提及时不改正文，但仍登记目标并把光标移到匹配文本（含一个尾随空白）之后。
  const insertQuickMention = (candidate: Participant) => {
    if (busy) return;
    const targetId = Number(candidate.userId);
    const mentionText = `@${candidate.name}`;
    const existing = findMentionMatch(content, candidate.name);
    let nextValue = content;
    let nextCaret: number;
    if (existing) {
      const matchEnd = existing.index + mentionText.length;
      nextCaret = matchEnd + (/\s/.test(content.charAt(matchEnd)) ? 1 : 0);
    } else {
      const separator = content !== '' && !/\s$/.test(content) ? ' ' : '';
      nextValue = `${content}${separator}${mentionText} `;
      nextCaret = nextValue.length;
    }

    setContent(nextValue);
    clearMentionQuery();
    setActiveMentionIndex(0);
    if (Number.isFinite(targetId)) {
      setSelectedMentionNames((current) => {
        const next = new Map(current);
        next.set(`AGENT:${targetId}`, candidate.name);
        return next;
      });
    }
    syncSelectedMentions(nextValue);
    if (Number.isFinite(targetId)) {
      setTargetAgentIds((current) => current.includes(targetId) ? current : [...current, targetId]);
    }

    window.setTimeout(() => {
      const textarea = textAreaRef.current?.resizableTextArea?.textArea;
      textarea?.focus();
      textarea?.setSelectionRange(nextCaret, nextCaret);
    }, 0);
  };

  const quickMentionButtons = quickMentionCandidates.map((candidate) => (
    <Button
      key={candidate.userId}
      size="small"
      className="aw-cm-quick-mention"
      disabled={busy}
      onClick={() => insertQuickMention(candidate)}
    >
      {t('comment.mentionShortcut', { name: candidate.name })}
    </Button>
  ));

  const handleTemplateSelect = (templateId: string) => {
    const template = resolvedTemplates.templates.find((item) => item.id === templateId);
    if (!template) return;
    const nextValue = renderPromptTemplate(template.content, workitemId);
    setSelectedTemplateId(templateId);
    setContent(nextValue);
    syncSelectedMentions(nextValue);
    clearMentionQuery();
    textAreaRef.current?.focus();
  };

  const handleSend = () => {
    const trimmed = content.trim();
    if (sendLock.current || isPending || (!trimmed && attachments.length === 0)) return;

    accessCommand('READ_WRITE', t('comment.sendCommand'), async () => {
      sendLock.current = true;
      setSending(true);
      setUploadProgress(null);
      let prepared = attachments;
      const pending = attachments.filter(({ artifact }) => !artifact);
      if (pending.length > 0) {
        try {
          // The hook splits large selections into request batches and merges results in file order;
          // each finished batch backfills its artifacts so a failure keeps the persisted mappings.
          const uploaded = await uploadMutation.mutateAsync({
            files: pending.map(({ file }) => file),
            onProgress: setUploadProgress,
            onBatchUploaded: (batchUploaded) => setAttachments(mergeUploadedArtifacts(attachments, batchUploaded)),
          });
          prepared = mergeUploadedArtifacts(attachments, uploaded);
          // Keep uploaded identities on comment failure so a retry does not upload duplicates.
          setAttachments(prepared);
        } catch (error) {
          // Earlier batches are already persisted: map their artifacts back so a retry uploads
          // only the remaining files and Markdown references keep the attachment order.
          if (error instanceof PartialDocumentUploadError) {
            const uploaded = (error as PartialDocumentUploadError<Artifact>).uploaded;
            if (uploaded.length > 0) setAttachments(mergeUploadedArtifacts(attachments, uploaded));
          }
          // The upload hook displays the server error; retain the entire draft.
          setUploadProgress(null);
          finishSending();
          return;
        }
        setUploadProgress(null);
      }
      const contentMd = [trimmed, ...prepared.map(({ artifact }) => commentAttachmentMarkdown(artifact!))].filter(Boolean).join('\n\n');
      mutate(
        { workitemId, contentMd, targetAgentIds, targetHumanIds },
        {
          onSuccess: (comment) => {
            finishSending();
            setAttachments([]);
            setDeliveryClosed(false);
            setContent('');
            setSelectedTemplateId(undefined);
            setTargetAgentIds([]);
            setTargetHumanIds([]);
            setSelectedMentionNames(new Map());
            clearMentionQuery();
            setActiveMentionIndex(0);
            setIsExpanded(false);
            const warnings = comment?.interactionWarnings ?? [];
            setInteractionWarnings(warnings);
            if (warnings.length) message.warning(t('executionApproval.commentSaved'));
            else message.success(i18n.t('workitem:comment.sent'));
          },
          onError: (error) => {
            finishSending();
            setInteractionWarnings([]);
            // The whole comment rolled back, so keep the draft and explain the
            // closed delivery inline instead of leaving only a generic conflict.
            if (error instanceof ApiError && error.code === ErrorCodes.WORKITEM_DELIVERY_CLOSED) {
              setDeliveryClosed(true);
              return;
            }
            // 上一次的关闭交付提示不能残留在无关失败上，否则用户会被引导去做无效的重开交付。
            setDeliveryClosed(false);
            message.error(error instanceof ApiError ? error.message : t('comment.sendFailed'));
          },
        },
      );
    });
  };

  const handleChange = (event: ChangeEvent<HTMLTextAreaElement>) => {
    const nextValue = event.target.value;
    const caretIndex = event.target.selectionStart ?? nextValue.length;

    setContent(nextValue);
    syncSelectedMentions(nextValue);
    updateMentionQuery(nextValue, caretIndex);
  };

  const insertMention = (option: { value: string; targetType: 'AGENT' | 'HUMAN'; targetId: number }) => {
    const textarea = textAreaRef.current?.resizableTextArea?.textArea;
    const selectionStart = textarea?.selectionStart ?? content.length;
    const selectionEnd = textarea?.selectionEnd ?? selectionStart;
    // The mobile picker can open without a typed @. Keep earlier mentions intact.
    const query = findActiveMentionQuery(content, selectionStart);
    const replaceStart = query === null ? selectionStart : selectionStart - query.length - 1;
    const mentionText = `@${option.value} `;
    const nextValue = `${content.slice(0, replaceStart)}${mentionText}${content.slice(selectionEnd)}`;
    const nextCaret = replaceStart + mentionText.length;

    setContent(nextValue);
    clearMentionQuery();
    setActiveMentionIndex(0);
    if (Number.isFinite(option.targetId)) {
      setSelectedMentionNames((current) => {
        const next = new Map(current);
        next.set(`${option.targetType}:${option.targetId}`, option.value);
        return next;
      });
    }
    syncSelectedMentions(nextValue);
    if (Number.isFinite(option.targetId)) {
      if (option.targetType === 'AGENT') {
        setTargetAgentIds((current) => current.includes(option.targetId) ? current : [...current, option.targetId]);
      } else {
        setTargetHumanIds((current) => current.includes(option.targetId) ? current : [...current, option.targetId]);
      }
    }

    window.setTimeout(() => {
      textarea?.focus();
      textarea?.setSelectionRange(nextCaret, nextCaret);
    }, 0);
  };

  const selectMentionRow = (row: MentionMenuRow) => {
    const option = optionsByKey.get(row.key);
    if (option) insertMention(option);
  };

  const hoverMentionRow = (row: MentionMenuRow) => {
    const index = mentionOptions.findIndex((option) => option.key === row.key);
    if (index >= 0) setActiveMentionIndex(index);
  };

  const handleKeyDown = (event: KeyboardEvent<HTMLTextAreaElement>) => {
    if (event.nativeEvent.isComposing) return;

    if (mentionQuery !== null) {
      if (event.key === 'Escape') {
        event.preventDefault();
        clearMentionQuery();
        setActiveMentionIndex(0);
        return;
      }

      if (event.key === 'ArrowDown' && mentionOptions.length > 0) {
        event.preventDefault();
        setActiveMentionIndex((current) => (current + 1) % mentionOptions.length);
        return;
      }

      if (event.key === 'ArrowUp' && mentionOptions.length > 0) {
        event.preventDefault();
        setActiveMentionIndex((current) => (current - 1 + mentionOptions.length) % mentionOptions.length);
        return;
      }

      if (event.key === 'Enter' && !event.shiftKey && activeOption) {
        event.preventDefault();
        insertMention(activeOption);
        return;
      }
    }

    if (mobile || event.key !== 'Enter' || event.shiftKey) return;

    event.preventDefault();
    handleSend();
  };

  const handleKeyUp = (event: KeyboardEvent<HTMLTextAreaElement>) => {
    if (['ArrowDown', 'ArrowUp', 'Enter', 'Escape'].includes(event.key)) return;

    updateMentionQuery(content, event.currentTarget.selectionStart ?? content.length);
  };

  const showTransition = !isExpanded && !content && !attachments.length && mentionQuery === null && !busy;
  const openFiles = () => accessCommand('READ_WRITE', t('comment.attachFiles'), () => fileInputRef.current?.click());
  const fileInput = (
    <input ref={fileInputRef} type="file" multiple accept={DOCUMENT_ACCEPT_ATTRIBUTE}
      aria-label={t('comment.attachFiles')} data-testid="comment-file-input" hidden disabled={busy}
      onChange={(event) => { selectFiles(Array.from(event.target.files ?? [])); event.target.value = ''; }} />
  );
  const menu = mentionQuery !== null && (
    <MentionMenu className={mobile ? undefined : 'aw-mm--floating'} sections={mentionSections}
      loading={candidatesFetching} query={mentionQuery} onSelect={selectMentionRow} onHover={hoverMentionRow} />
  );
  const textarea = (
    <Input.TextArea ref={textAreaRef} className="workitem-comment-mentions" variant="borderless" value={content}
      onChange={handleChange}
      onClick={(event) => updateMentionQuery(content, event.currentTarget.selectionStart ?? content.length)}
      onFocus={() => setIsExpanded(true)}
      onBlur={() => { if (!content.trim()) setIsExpanded(false); }}
      onKeyDown={handleKeyDown} onKeyUp={handleKeyUp}
      autoSize={mobile ? { minRows: 1, maxRows: 5 } : { minRows: isExpanded ? 3 : 1, maxRows: 10 }}
      rows={!mobile && isExpanded ? 3 : 1}
      placeholder={mobile ? t('comment.mobilePlaceholder') : t('comment.placeholder')}
      aria-label={mobile ? t('comment.add') : undefined}
      disabled={busy} style={{ width: '100%', padding: 0, ...composerTextStyle }} />
  );
  const files = attachments.length > 0 && (
    <div className="aw-attachment-scroll">
      {attachments.map((attachment, index) => (
        <CommentAttachment key={attachment.file.name} attachment={attachment} disabled={busy}
          onRemove={() => setAttachments((current) => current.filter((_, itemIndex) => itemIndex !== index))} />
      ))}
    </div>
  );
  const uploadProgressText = uploadProgress
    ? t('comment.uploadingAttachmentsProgress', {
        batch: uploadProgress.batchIndex,
        total: uploadProgress.totalBatches,
        uploaded: uploadProgress.uploadedCount,
        totalCount: uploadProgress.totalCount,
      })
    : uploadMutation.isPending ? t('comment.uploadingAttachments') : null;
  const disabled = !content.trim() && !attachments.length;
  const mobileInput = mobile && (
    <>
      {files}
      {uploadProgressText && <div className="aw-cm-input-hint" role="status">{uploadProgressText}</div>}
      {quickMentionCandidates.length > 0 && (
        <div className="aw-wi-quick-mentions">{quickMentionButtons}</div>
      )}
      {menu}
      <div className="aw-wi-comment-line">
        <div className="aw-wi-comment-field">
          <button type="button" aria-label={t('comment.attachFiles')} onClick={openFiles} disabled={busy}>
            <AwStrokeIcon name="paperclip" size={20} />
          </button>
          <button type="button" aria-label={t('comment.mentionMember')} aria-expanded={mentionQuery !== null}
            disabled={busy} onClick={() => {
              applyMentionQuery(mentionQuery === null ? '' : null);
              textAreaRef.current?.focus({ preventScroll: true });
            }}>@</button>
          {textarea}
          {!showTransition && (
            <button type="button" className="aw-wi-comment-send" aria-label={t('comment.send')} aria-busy={busy}
              onClick={handleSend} disabled={busy || disabled}>
              {busy ? <Spin size="small" /> : <AwStrokeIcon name="send" size={18} />}
            </button>
          )}
        </div>
        {showTransition && (
          <button type="button" className="aw-wi-comment-transition" onClick={mobile.onTransition}>
            <AwStrokeIcon name="shuffle" size={16} />{t('detail.transitionTitle')}
          </button>
        )}
      </div>
    </>
  );

  return (
    <Space direction="vertical" size={8} style={{ width: '100%', alignItems: 'stretch' }} data-testid="workitem-comment-input">
      {interactionWarnings.length > 0 ? <Alert type="warning" showIcon message={t('executionApproval.commentSaved')}
        description={<>
          {interactionWarnings.map((warning, index) => <p key={`${warning.code}-${index}`}>{warning.message || t('executionApproval.commentHint')}</p>)}
          <Button onClick={() => {
            void executionApprovalPath(workitemId, interactionWarnings.find((warning) => warning.discussionKey)?.discussionKey)
              .then((path) => window.location.assign(path))
              .catch((error: Error) => message.error(error.message || t('executionApproval.openFailed')));
          }}>{t('executionApproval.review')}</Button>
        </>} /> : null}
      {deliveryClosed && (
        <Alert
          type="warning"
          showIcon
          message={t('comment.deliveryClosedTitle')}
          description={t('comment.deliveryClosedHint')}
        />
      )}
      <div
        data-testid="comment-attachment-dropzone"
        data-drag-active={dragActive ? 'true' : 'false'}
        onPaste={handlePaste}
        onDrop={handleDrop}
        onDragEnter={(event) => {
          if (!transferContainsFiles(event.dataTransfer) || busy) return;
          event.preventDefault();
          dragDepth.current += 1;
          setDragActive(true);
        }}
        onDragOver={(event) => {
          if (!transferContainsFiles(event.dataTransfer)) return;
          event.preventDefault();
          event.dataTransfer.dropEffect = busy ? 'none' : 'copy';
        }}
        onDragLeave={(event) => {
          if (!transferContainsFiles(event.dataTransfer)) return;
          dragDepth.current = Math.max(0, dragDepth.current - 1);
          if (dragDepth.current === 0) setDragActive(false);
        }}
        className={mobile ? 'aw-wi-composer' : 'aw-cm-input'}
        style={dragActive ? { outline: '2px dashed var(--aw-accent)' } : undefined}
      >
        {fileInput}
        {mobileInput ?? (
          <>
            <div style={{ position: 'relative' }}>{menu}{textarea}</div>
            {files}
            <div className="aw-cm-input-row">
              <Select
                size="small"
                data-testid="comment-template-select"
                aria-label={t('comment.insertTemplate')}
                placeholder={t('comment.insertTemplate')}
                value={selectedTemplateId}
                onSelect={handleTemplateSelect}
                options={templateOptions}
                disabled={busy}
                style={{ minWidth: 120, maxWidth: 180 }}
              />
              <Button size="small" className="aw-card-head-btn" icon={<PaperClipOutlined />} disabled={busy}
                onClick={openFiles}>
                {t('comment.attachFiles')}
              </Button>
              {quickMentionButtons}
              <span className="aw-cm-input-hint">
                {uploadProgressText ?? t('comment.attachmentHint')}
              </span>
              <Button
                type="primary"
                size="small"
                className="aw-card-head-btn-primary aw-cm-input-send"
                onClick={handleSend}
                loading={busy}
                disabled={disabled}
              >
                {t('comment.send')}
              </Button>
            </div>
          </>
        )}
      </div>
      {!mobile && attachments.length > 0 && <div style={{ color: 'var(--aw-text-3)', fontSize: 'var(--aw-fs-micro)' }}>{t('comment.attachmentStorageHint')}</div>}
    </Space>
  );
}
