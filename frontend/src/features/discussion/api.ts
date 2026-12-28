import { apiClient } from '@/shared/api/client';

export type DiscussionLifecycle = 'OPEN' | 'READ_ONLY';

export interface DiscussionCore {
  id: number;
  tenantId: number;
  workitemId: number;
  discussionKey: string;
  lifecycle: DiscussionLifecycle;
  lifecycleVersion: number;
  closedReason: string | null;
  closedAt: number | null;
  createdBy: number;
  createdAt: number | null;
}

export interface DiscussionSummary {
  discussion: DiscussionCore;
  workitemTitle: string | null;
  statusCategory: string | null;
  lastMessage: string | null;
  lastSenderType?: string | null;
  lastSenderId: number | null;
  lastMessageAt: number | null;
  unreadCount: number;
}

export interface DiscussionParticipant {
  userId: number;
  role: string;
}

export interface DiscussionWorkitem {
  workitemId: number;
  title: string;
  contentMd: string | null;
  statusCategory: string | null;
  statusCode: string | null;
  statusName: string | null;
}

export interface DiscussionAgent {
  id: number;
  name: string;
  versionId: number;
}

export interface DiscussionView {
  agents?: DiscussionAgent[];
  discussion: DiscussionCore;
  workitem: DiscussionWorkitem | null;
  participants: DiscussionParticipant[];
  canWrite: boolean;
  sharePath: string;
  lastReadMessageId: number | null;
}

export type MemberMention = { type: 'HUMAN'; id: number; name: string };
export type AgentMention = { type: 'AGENT'; id: number; name: string; versionId: number };
type DiscussionMention = MemberMention | AgentMention | { type: 'CHIEF'; id: number };

export interface DiscussionMessage {
  id: number;
  senderType: 'HUMAN' | 'CHIEF' | 'AGENT' | 'SYSTEM' | 'LOCAL_QODER' | 'LOCAL_CODEX';
  senderId: number;
  kind: string;
  content: string | null;
  replyToId: number | null;
  attachmentRefs: string | null;
  clientMsgId: string;
  createdAt: number | null;
  revoked: boolean;
  mentions?: DiscussionMention[];
  requestId?: string | null;
}

export interface DiscussionSearchResult {
  messages: DiscussionMessage[];
  keyword: string;
  nextCursor?: number | null;
}

export interface DiscussionSearchFilters {
  senderId?: number;
  from?: number;
  to?: number;
  cursor?: number;
}

export interface DiscussionMessageContext {
  messages: DiscussionMessage[];
  beforeCursor: number | null;
  afterCursor: number | null;
}

export type ChiefAction = 'REPLY' | 'SUMMARY' | 'SCOPE' | 'PROPOSE';
const CHIEF_REQUEST_TIMEOUT_MS = 135_000;

export interface CrossDiscussionHit {
  workspaceId?: number;
  discussionKey: string;
  workitemId: number;
  workitemTitle: string | null;
  messageId: number;
  senderId: number;
  senderType: string;
  content: string | null;
  attachmentRefs: string | null;
  createdAt: number | null;
}

export interface DiscussionProposal {
  messageId: number;
  createdAt: number | null;
  proposedTitle: string | null;
  proposedContentMd: string | null;
  currentTitle: string | null;
  currentContentMd: string | null;
}

export interface ApprovalGroup {
  groupKey: string;
  ruleType: string;
  threshold: number;
  requiredUserId: number | null;
  memberIds: number[];
  votes: string[];
}

export interface ApprovalGrant {
  id: number;
  status: string;
  policyVersion: number;
  specDigest: string;
  expiresAt: number | null;
}

export interface ApprovalRound {
  id: number;
  roundNo: number;
  status: string;
  policyVersion: number;
  specId: number;
  groups: ApprovalGroup[];
  grant: ApprovalGrant | null;
  executionSpec?: ExecutionSpec | null;
}

export interface ExecutionSpec {
  id: number;
  specNo: number;
  contentDigest: string;
  payloadJson?: string | null;
  createdAt?: number | null;
}

export interface ChiefReadiness {
  ready: boolean;
  agentId: number | null;
  executorId: number | null;
  reason: string | null;
}

export interface ApprovalPolicy {
  version: number;
  reason: string | null;
  modules: { moduleKey: string; name: string; scopeText: string; includeExamples?: string | null; excludeExamples?: string | null }[];
  groups: {
    groupKey: string;
    ruleType: string;
    threshold: number;
    requiredUserId: number | null;
    fallbackGroup: boolean;
    protectedGroup: boolean;
    memberIds: number[];
  }[];
  chief: ChiefReadiness;
}

export interface ApprovalOverview {
  policy: ApprovalPolicy | null;
  round: ApprovalRound | null;
  classification: { id: number; status: string; resultJson: string | null } | null;
  spec: ExecutionSpec | null;
  grant: ApprovalGrant | null;
  chief: ChiefReadiness;
  discussionKey: string | null;
  canSubmit?: boolean;
  needsChanges?: boolean;
  executionPreflight?: {
    enabled: boolean;
    allowed: boolean;
    reason: string | null;
    discussionKey: string | null;
  };
}

export interface PostMessageBody {
  content?: string;
  kind?: string;
  replyToId?: number | null;
  attachmentRefs?: string | null;
  clientMsgId: string;
  mentions?: DiscussionMention[];
  chiefAction?: ChiefAction;
}

export interface DiscussionFile extends DiscussionAttachment {
  markdown: boolean;
  documentId: number | null;
  synced: boolean;
}

function filesPath(key: string) {
  return `/api/discussions/${encodeURIComponent(key)}/files`;
}

export const discussionApi = {
  async files(key: string) {
    return (await apiClient.get<DiscussionFile[]>(filesPath(key))).data;
  },
  async previewFile(key: string, id: number) {
    return (await apiClient.get<{ content: string }>(`${filesPath(key)}/${id}`)).data.content;
  },
  async editFile(key: string, id: number, content: string) {
    return (await apiClient.post<number>(`${filesPath(key)}/${id}`, { content })).data;
  },
  async syncFile(key: string, file: DiscussionFile) {
    return (await apiClient.post<string>(`${filesPath(key)}/${file.id}/sync`, { documentId: file.documentId })).data;
  },
  async listMine(): Promise<DiscussionSummary[]> {
    const response = await apiClient.get<DiscussionSummary[]>('/api/discussions');
    return response.data;
  },
  async get(key: string): Promise<DiscussionView> {
    const response = await apiClient.get<DiscussionView>(`/api/discussions/${encodeURIComponent(key)}`);
    return response.data;
  },
  async join(key: string): Promise<void> {
    await apiClient.post(`/api/discussions/${encodeURIComponent(key)}/join`);
  },
  async ensure(workitemId: number): Promise<DiscussionCore> {
    const response = await apiClient.post<DiscussionCore>(`/api/discussions/by-workitem/${workitemId}`);
    return response.data;
  },
  async messages(key: string, beforeId?: number): Promise<DiscussionMessage[]> {
    const response = await apiClient.get<DiscussionMessage[]>(
      `/api/discussions/${encodeURIComponent(key)}/messages`,
      { params: beforeId ? { beforeId } : undefined },
    );
    return response.data;
  },
  async post(key: string, body: PostMessageBody): Promise<DiscussionMessage> {
    const response = await apiClient.post<DiscussionMessage>(
      `/api/discussions/${encodeURIComponent(key)}/messages`,
      body,
    );
    return response.data;
  },
  async revoke(key: string, messageId: number): Promise<boolean> {
    const response = await apiClient.post<boolean>(
      `/api/discussions/${encodeURIComponent(key)}/messages/${messageId}/revoke`,
    );
    return response.data;
  },
  async inviteParticipant(key: string, userId: number): Promise<DiscussionParticipant[]> {
    const response = await apiClient.post<DiscussionParticipant[]>(
      `/api/discussions/${encodeURIComponent(key)}/participants`,
      { userId },
    );
    return response.data;
  },
  async removeParticipant(key: string, userId: number): Promise<DiscussionParticipant[]> {
    const response = await apiClient.delete<DiscussionParticipant[]>(
      `/api/discussions/${encodeURIComponent(key)}/participants/${userId}`,
    );
    return response.data;
  },
  async message(key: string, messageId: number): Promise<DiscussionMessage> {
    const response = await apiClient.get<DiscussionMessage>(
      `/api/discussions/${encodeURIComponent(key)}/messages/${messageId}`,
    );
    return response.data;
  },
  async context(key: string, messageId: number): Promise<DiscussionMessageContext> {
    const response = await apiClient.get<DiscussionMessageContext>(
      `/api/discussions/${encodeURIComponent(key)}/messages/${messageId}/context`,
    );
    return response.data;
  },
  async chief(key: string, action: ChiefAction | 'SYNC_COMMENT', sourceMessageId?: number) {
    const response = await apiClient.post<{ alreadySynced?: boolean; pending?: boolean; requestId?: string }>(`/api/discussions/${encodeURIComponent(key)}/chief`, {
      action,
      ...(sourceMessageId ? { sourceMessageId } : {}),
      // Older tabs also sent SUMMARY for an ordinary mention. Mark deliberate selections.
      ...(sourceMessageId && action === 'SUMMARY' ? { explicitSummary: true } : {}),
    }, { timeout: CHIEF_REQUEST_TIMEOUT_MS });
    return response.data;
  },
  async agentReply(key: string, messageId: number, agentId: number) {
    const response = await apiClient.post<DiscussionMessage | null>(
      `/api/discussions/${encodeURIComponent(key)}/messages/${messageId}/agents/${agentId}/reply`,
      {}, { timeout: CHIEF_REQUEST_TIMEOUT_MS },
    );
    return response.data;
  },
  async summaries(key: string): Promise<DiscussionMessage[]> {
    const response = await apiClient.get<DiscussionMessage[]>(
      `/api/discussions/${encodeURIComponent(key)}/summaries`,
    );
    return response.data;
  },
  async proposals(key: string): Promise<DiscussionProposal[]> {
    const response = await apiClient.get<DiscussionProposal[]>(
      `/api/discussions/${encodeURIComponent(key)}/proposals`,
    );
    return response.data;
  },
  async adoptProposal(key: string, messageId: number) {
    const response = await apiClient.post(
      `/api/discussions/${encodeURIComponent(key)}/proposals/${messageId}/adopt`,
    );
    return response.data;
  },
  async searchAll(
    keyword: string,
    filters?: DiscussionSearchFilters,
  ): Promise<{ messages: CrossDiscussionHit[]; keyword: string; nextCursor?: number | null }> {
    const response = await apiClient.get<{ messages: CrossDiscussionHit[]; keyword: string; nextCursor?: number | null }>('/api/discussions/search', {
      params: {
        q: keyword,
        senderId: filters?.senderId || undefined,
        from: filters?.from || undefined,
        to: filters?.to || undefined,
        cursor: filters?.cursor || undefined,
      },
    });
    return response.data;
  },
  async uploadAttachments(key: string, files: File[]): Promise<DiscussionAttachment[]> {
    const formData = new FormData();
    files.forEach((file) => formData.append('files', file));
    const response = await apiClient.post<DiscussionAttachment[]>(
      `/api/discussions/${encodeURIComponent(key)}/attachments`,
      formData,
      { headers: { 'Content-Type': 'multipart/form-data' } },
    );
    return response.data;
  },
  async attachmentLink(key: string, artifactId: number): Promise<string> {
    const response = await apiClient.get<string>(
      `/api/discussions/${encodeURIComponent(key)}/attachments/${artifactId}/link`,
    );
    return response.data;
  },
  async search(
    key: string,
    keyword: string,
    filters?: DiscussionSearchFilters,
  ): Promise<DiscussionSearchResult> {
    const response = await apiClient.get<DiscussionSearchResult>(
      `/api/discussions/${encodeURIComponent(key)}/search`,
      {
        params: {
          q: keyword,
          senderId: filters?.senderId || undefined,
          from: filters?.from || undefined,
          to: filters?.to || undefined,
          cursor: filters?.cursor || undefined,
        },
      },
    );
    return response.data;
  },
};

export type VoteDecision = 'APPROVE' | 'REJECT' | 'CHANGES_REQUESTED';

export interface DiscussionAttachment {
  id: number;
  name: string;
  size: number;
}

export interface ApprovalPolicyValidation {
  valid: boolean;
  errors: string[];
  uncoveredModules: string[];
  orphanGroups: string[];
  invalidMemberIds: number[];
}

export interface WorkspaceMemberOption {
  userId: number;
  nickname?: string | null;
  username?: string | null;
}

export interface ApprovalPolicyBody {
  reason?: string;
  modules: { moduleKey: string; name: string; scopeText: string; includeExamples?: string; excludeExamples?: string }[];
  groups: {
    groupKey: string;
    ruleType: string;
    threshold: number;
    requiredUserId?: number | null;
    fallbackGroup?: boolean;
    protectedGroup?: boolean;
    memberIds: number[];
  }[];
}

export const approvalApi = {
  async classify(workitemId: number) {
    const response = await apiClient.post('/api/workitem-approval/classify', null, {
      params: { workitemId },
      timeout: CHIEF_REQUEST_TIMEOUT_MS,
    });
    return response.data;
  },
  async policy(): Promise<ApprovalPolicy | null> {
    const response = await apiClient.get<ApprovalPolicy | null>('/api/workitem-approval/policy');
    return response.data;
  },
  async publishPolicy(body: ApprovalPolicyBody) {
    const response = await apiClient.post<ApprovalPolicy>('/api/workitem-approval/policy/publish', body);
    return response.data;
  },
  async validatePolicy(body: ApprovalPolicyBody): Promise<ApprovalPolicyValidation> {
    const response = await apiClient.post<ApprovalPolicyValidation>(
      '/api/workitem-approval/policy/validate',
      body,
    );
    return response.data;
  },
  async workspaceMembers(): Promise<WorkspaceMemberOption[]> {
    const response = await apiClient.get<WorkspaceMemberOption[]>('/api/workspaces/current/members');
    return response.data;
  },
  async overview(workitemId: number): Promise<ApprovalOverview> {
    const response = await apiClient.get<ApprovalOverview>('/api/workitem-approval/overview', {
      params: { workitemId },
    });
    return response.data;
  },
  async freeze(workitemId: number) {
    const response = await apiClient.post('/api/workitem-approval/spec/freeze', null, {
      params: { workitemId },
    });
    return response.data;
  },
  async openRound(workitemId: number) {
    const response = await apiClient.post<ApprovalRound>('/api/workitem-approval/rounds', null, {
      params: { workitemId },
    });
    return response.data;
  },
  async vote(roundId: number, body: { groupKey: string; decision: VoteDecision; reason?: string }) {
    const response = await apiClient.post<ApprovalRound>(
      `/api/workitem-approval/rounds/${roundId}/votes`,
      body,
    );
    return response.data;
  },
  async revokeGrant(grantId: number, reason?: string) {
    const response = await apiClient.post('/api/workitem-approval/grants/' + grantId + '/revoke', { reason });
    return response.data;
  },
};


export const isOpenLifecycle = (lifecycle: string | null | undefined): boolean => lifecycle === 'OPEN';
export const isSystemMessage = (message: DiscussionMessage): boolean => message.senderType === 'SYSTEM';
export const isHumanMessage = (message: DiscussionMessage): boolean => message.senderType === 'HUMAN';
export const isChiefMessage = (message: { senderType: string }): boolean => message.senderType === 'CHIEF';
export const isAiMessage = (message: { senderType: string }): boolean =>
  isChiefMessage(message) || message.senderType === 'AGENT'
    || message.senderType === 'LOCAL_CODEX' || message.senderType === 'LOCAL_QODER';
export const isPendingRound = (round: { status: string } | null | undefined): boolean =>
  round?.status === 'PENDING';
