package com.aliyun.autowonder.approval;

import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.json.JSON;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * One discussion per workitem. The authoritative workitem status decides when the
 * discussion becomes read-only; writes re-check that fact before persisting.
 */
@Service
public class DiscussionService {

    public record DiscussionView(DiscussionDao.DiscussionRow discussion, DiscussionDao.WorkitemState workitem,
            List<DiscussionDao.ParticipantRow> participants, boolean canWrite, String sharePath,
            Long lastReadMessageId, List<DiscussionDao.ChatAgent> agents) {}

    public record MessageView(long id, String senderType, long senderId, String kind, String content,
            Long replyToId, String attachmentRefs, String clientMsgId, Long createdAt, boolean revoked,
            List<Mention> mentions, String chiefAction, String requestId) {
        public MessageView(long id, String senderType, long senderId, String kind, String content,
                Long replyToId, String attachmentRefs, String clientMsgId, Long createdAt, boolean revoked) {
            this(id, senderType, senderId, kind, content, replyToId, attachmentRefs, clientMsgId, createdAt,
                    revoked, List.of(), null, null);
        }

        public MessageView(long id, String senderType, long senderId, String kind, String content,
                Long replyToId, String attachmentRefs, String clientMsgId, Long createdAt, boolean revoked,
                List<Mention> mentions, String chiefAction) {
            this(id, senderType, senderId, kind, content, replyToId, attachmentRefs, clientMsgId, createdAt,
                    revoked, mentions, chiefAction, null);
        }
    }

    public record Mention(String type, long id, String name,
            @JsonInclude(JsonInclude.Include.NON_NULL) Long versionId) {
        public Mention(String type, long id, String name) { this(type, id, name, null); }
        public Mention(String type, long id) { this(type, id, null); }
    }

    public record MembersMentioned(long tenantId, String discussionKey, long messageId, long senderId,
            long workitemId, String workitemTitle, List<Long> recipients) {}

    public record SearchResult(List<MessageView> messages, String keyword, Long nextCursor) {}
    public record CrossSearchResult(List<DiscussionDao.CrossDiscussionHit> messages, String keyword, Long nextCursor) {}
    public record MessageContext(List<MessageView> messages, Long beforeCursor, Long afterCursor) {}

    public record PostCommand(String content, String kind, Long replyToId, String attachmentRefs, String clientMsgId,
            List<Mention> mentions, String chiefAction) {
        public PostCommand(String content, String kind, Long replyToId, String attachmentRefs, String clientMsgId) {
            this(content, kind, replyToId, attachmentRefs, clientMsgId, List.of(), null);
        }
    }

    private static final int MAX_MESSAGE_LENGTH = 16000;

    private final DiscussionDao dao;
    private final ApplicationEventPublisher events;
    private final ChiefReadinessService chief;

    public DiscussionService(DiscussionDao dao, ApplicationEventPublisher events, ChiefReadinessService chief) {
        this.dao = dao;
        this.events = events;
        this.chief = chief;
    }

    @Transactional
    public DiscussionDao.DiscussionRow ensure(long tenantId, long workitemId, long creatorId) {
        DiscussionDao.DiscussionRow existing = dao.findByWorkitem(tenantId, workitemId);
        if (existing != null) {
            return existing;
        }
        if (lockWorkitemForChief(tenantId, workitemId) == null) {
            throw problem(ErrorCode.NOT_FOUND, "discussion.error.not_found", "workitem does not exist in this workspace");
        }
        try {
            long id = dao.insertDiscussion(tenantId, workitemId, UUID.randomUUID().toString().replace("-", ""), creatorId);
            dao.addParticipant(id, creatorId, "CREATOR");
            dao.insertMessage(tenantId, id, "SYSTEM", 0L, "SYSTEM", "discussion.created", null, null,
                    "system-created", 1L);
            return dao.findById(id);
        } catch (DuplicateKeyException concurrent) {
            // A locking read sees the committed winner even after an earlier
            // consistent read established a MySQL REPEATABLE READ snapshot.
            return dao.lockByWorkitem(tenantId, workitemId);
        }
    }

    public DiscussionDao.DiscussionRow requireByKey(long tenantId, String discussionKey) {
        DiscussionDao.DiscussionRow row = dao.findByKey(tenantId, discussionKey);
        if (row == null) {
            throw problem(ErrorCode.NOT_FOUND, "discussion.error.not_found_in_workspace", "discussion not found: " + discussionKey);
        }
        return row;
    }

    public DiscussionView view(long tenantId, long userId, String discussionKey) {
        DiscussionDao.DiscussionRow row = refreshLifecycle(requireByKey(tenantId, discussionKey));
        requireParticipant(row, userId);
        DiscussionDao.WorkitemState workitem = dao.workitemState(tenantId, row.workitemId());
        return new DiscussionView(row, workitem, dao.listParticipants(row.id()),
                "OPEN".equals(row.lifecycle()), "/discussions/" + row.discussionKey() + "?workspaceId=" + tenantId,
                dao.lastReadMessageId(row.id(), userId), dao.chatAgents(tenantId));
    }

    /** Visiting a share link joins an active workspace member without changing existing roles. */
    @Transactional
    public void join(long tenantId, long userId, String discussionKey) {
        DiscussionDao.DiscussionRow row = requireByKey(tenantId, discussionKey);
        if (!dao.isWorkspaceMember(tenantId, userId)) {
            throw problem(ErrorCode.NO_PERMISSION, "discussion.error.forbidden", "not an active workspace member");
        }
        if (dao.isParticipant(row.id(), userId)) {
            return;
        }
        // Match the workitem -> discussion -> participant locking order used by approval writes.
        lockWorkitemForChief(tenantId, row.workitemId());
        if (dao.lockById(row.id()) == null) {
            throw problem(ErrorCode.NOT_FOUND, "discussion.error.not_found", "discussion no longer exists");
        }
        dao.addParticipant(row.id(), userId, "MEMBER");
    }

    public List<DiscussionDao.DiscussionSummary> listMine(long tenantId, long userId, int limit) {
        int bounded = Math.min(Math.max(limit, 1), 100);
        List<DiscussionDao.DiscussionSummary> rows = dao.listMine(tenantId, userId, bounded);
        List<DiscussionDao.DiscussionSummary> refreshed = new ArrayList<>(rows.size());
        for (DiscussionDao.DiscussionSummary summary : rows) {
            DiscussionDao.DiscussionRow row = refreshLifecycle(summary.discussion());
            refreshed.add(new DiscussionDao.DiscussionSummary(row, summary.workitemTitle(), summary.statusCategory(),
                    summary.lastMessage(), summary.lastSenderId(), summary.lastMessageAt(), summary.unreadCount(),
                    summary.lastSenderType()));
        }
        return refreshed;
    }

    @Transactional
    public MessageView post(long tenantId, long userId, String discussionKey, PostCommand command) {
        DiscussionDao.DiscussionRow row = requireByKey(tenantId, discussionKey);
        requireParticipant(row, userId);
        DiscussionDao.WorkitemState workitem = lockWorkitemForChief(tenantId, row.workitemId());
        DiscussionDao.DiscussionRow locked = dao.lockById(row.id());
        row = refreshLifecycle(locked == null ? row : locked);
        requireOpen(row);
        String kind = command.kind() == null || command.kind().isBlank() ? "TEXT"
                : command.kind().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("TEXT", "FILE").contains(kind)) {
            throw problem(ErrorCode.PARAM_INVALID, "discussion.error.message_invalid", "human message kind is reserved");
        }
        List<Mention> mentions = new ArrayList<>();
        Set<Long> agents = new HashSet<>();
        Set<Long> recipients = new LinkedHashSet<>();
        Mention chiefMention = null;
        for (Mention mention : command.mentions() == null ? List.<Mention>of() : command.mentions()) {
            if (mention != null && "AGENT".equals(mention.type())) {
                var agent = dao.chatAgent(tenantId, mention.id(), true);
                if (agent == null || !agents.add(mention.id())
                        || (mention.versionId() != null && mention.versionId() != agent.versionId())
                        || !validAgentMention(agent, mention, command.content())) {
                    throw problem(ErrorCode.CONFLICT, "discussion.error.agent_unavailable", "invalid or stale discussion agent");
                }
                mentions.add(new Mention("AGENT", agent.id(), mention.name(), agent.versionId()));
                continue;
            }
            if (mention != null && "HUMAN".equals(mention.type())) {
                if (!recipients.add(mention.id()) || !validMemberMention(row, mention, command.content())) {
                    throw problem(ErrorCode.PARAM_INVALID, "discussion.error.mention_invalid", "invalid discussion participant mention");
                }
            } else if (mention != null && "CHIEF".equals(mention.type()) && chiefMention == null && mention.name() == null) {
                chiefMention = mention;
            } else {
                throw problem(ErrorCode.PARAM_INVALID, "discussion.error.message_invalid", "invalid structured mention");
            }
            mentions.add(new Mention(mention.type(), mention.id(), mention.name()));
        }
        String chiefAction = null;
        if (chiefMention != null) {
            ChiefReadinessService.Readiness configured = chief.inspect(tenantId);
            if (!configured.ready()) {
                throw problem(ErrorCode.CONFLICT, "discussion.error.chief_not_ready", "Chief mention requires a ready Chief");
            }
            if (!Objects.equals(configured.agentId(), chiefMention.id())) {
                throw problem(ErrorCode.PARAM_INVALID, "discussion.error.message_invalid", "invalid structured Chief mention");
            }
            chiefAction = command.chiefAction() == null ? DiscussionChiefService.REPLY : command.chiefAction().trim().toUpperCase(Locale.ROOT);
            if (!Set.of(DiscussionChiefService.REPLY, "SUMMARY", "SCOPE", "PROPOSE").contains(chiefAction)) {
                throw problem(ErrorCode.PARAM_INVALID, "discussion.error.chief_action_invalid", "invalid mentioned Chief action");
            }
        } else if (command.chiefAction() != null) {
            throw problem(ErrorCode.PARAM_INVALID, "discussion.error.message_invalid", "Chief action requires a structured mention");
        }
        String clientMsgId = command.clientMsgId();
        if (clientMsgId == null || !clientMsgId.matches("[A-Za-z0-9_-]{1,64}")) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.message_invalid", "invalid client message id");
        }
        String content = command.content();
        String attachments = command.attachmentRefs();
        boolean hasContent = content != null && !content.isBlank();
        boolean hasAttachments = attachments != null && !attachments.isBlank();
        if (!hasContent && !hasAttachments) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.message_invalid", "empty message");
        }
        if (content != null && content.length() > MAX_MESSAGE_LENGTH) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.message_invalid", "message too long");
        }
        if (command.replyToId() != null) {
            DiscussionDao.MessageRow reply = dao.findMessage(command.replyToId());
            if (reply == null || reply.discussionId() != row.id()) {
                throw problem(ErrorCode.NOT_FOUND, "discussion.error.not_found", "reply target not found");
            }
        }
        try {
            int inserted = mentions.isEmpty()
                    ? dao.insertMessageIfOpen(tenantId, row.id(), "HUMAN", userId, kind,
                            content, command.replyToId(), attachments, clientMsgId, row.lifecycleVersion())
                    : dao.insertBoundMessageIfOpen(tenantId, row.id(), "HUMAN", userId, kind,
                            content, command.replyToId(), attachments, clientMsgId, row.lifecycleVersion(),
                            JSON.toJSONString(mentions), chiefAction, null,
                            contentHash(workitem));
            if (inserted == 0) {
                // The discussion closed (or reopened) between the read and the conditional insert.
                throw problem(ErrorCode.CONFLICT, "discussion.error.read_only", "discussion is read-only");
            }
            DiscussionDao.MessageRow saved = dao.findMessageByClientId(row.id(), clientMsgId);
            if (saved == null) {
                throw new IllegalStateException("posted message was not persisted");
            }
            dao.touchRead(row.id(), userId, saved.id());
            recipients.remove(userId);
            if (!recipients.isEmpty()) {
                events.publishEvent(new MembersMentioned(tenantId, row.discussionKey(), saved.id(), userId,
                        row.workitemId(), workitem.title(), List.copyOf(recipients)));
            }
            return toView(saved);
        } catch (DuplicateKeyException retry) {
            DiscussionDao.MessageRow existing = dao.findMessageByClientId(row.id(), clientMsgId);
            if (existing == null) {
                throw retry;
            }
            if (!"HUMAN".equals(existing.senderType()) || existing.senderId() != userId
                    || !Objects.equals(existing.content(), content) || !Objects.equals(existing.kind(), kind)
                    || !Objects.equals(existing.replyToId(), command.replyToId())
                    || !Objects.equals(existing.attachmentRefs(), attachments)
                    || !Objects.equals(parseMentions(existing.mentions()), mentions)
                    || !Objects.equals(existing.chiefAction(), chiefAction)) {
                throw problem(ErrorCode.CONFLICT, "discussion.error.message_invalid", "client message id belongs to another payload");
            }
            return toView(existing);
        }
    }

    @Transactional
    public void revoke(long tenantId, long userId, String discussionKey, long messageId) {
        DiscussionDao.DiscussionRow row = requireByKey(tenantId, discussionKey);
        requireParticipant(row, userId);
        lockWorkitemForChief(tenantId, row.workitemId());
        DiscussionDao.DiscussionRow locked = dao.lockById(row.id());
        row = refreshLifecycle(locked == null ? row : locked);
        requireOpen(row);
        if (dao.revokeMessage(row.id(), messageId, userId) != 1) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.message_not_sender", "cannot revoke message " + messageId);
        }
    }

    public List<MessageView> messages(long tenantId, long userId, String discussionKey, Long beforeId, int size) {
        DiscussionDao.DiscussionRow row = refreshLifecycle(requireByKey(tenantId, discussionKey));
        requireParticipant(row, userId);
        int bounded = Math.min(Math.max(size, 1), 100);
        List<DiscussionDao.MessageRow> rows = dao.listMessages(row.id(), beforeId, bounded);
        List<MessageView> views = new ArrayList<>(rows.size());
        for (DiscussionDao.MessageRow message : rows) {
            views.add(toView(message));
        }
        if (!views.isEmpty() && beforeId == null) {
            dao.touchRead(row.id(), userId, views.get(0).id());
        }
        return views;
    }

    public SearchResult search(long tenantId, long userId, String discussionKey, String keyword, Long senderId,
            java.sql.Timestamp from, java.sql.Timestamp to, int limit) {
        return search(tenantId, userId, discussionKey, keyword, senderId, from, to, null, limit);
    }

    public SearchResult search(long tenantId, long userId, String discussionKey, String keyword, Long senderId,
            java.sql.Timestamp from, java.sql.Timestamp to, Long cursor, int limit) {
        DiscussionDao.DiscussionRow row = refreshLifecycle(requireByKey(tenantId, discussionKey));
        requireParticipant(row, userId);
        if (keyword == null || keyword.isBlank() || keyword.length() > 200) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.search_invalid", "keyword is required");
        }
        int bounded = Math.min(Math.max(limit, 1), 100);
        validateSearchRange(from, to, cursor);
        List<MessageView> views = new ArrayList<>();
        List<DiscussionDao.MessageRow> hits = cursor == null
                ? dao.searchMessages(row.id(), keyword.trim(), senderId, from, to, bounded + 1)
                : dao.searchMessages(row.id(), keyword.trim(), senderId, from, to, cursor, bounded + 1);
        for (DiscussionDao.MessageRow message : hits.stream().limit(bounded).toList()) {
            views.add(toView(message));
        }
        return new SearchResult(views, keyword.trim(), hits.size() > bounded ? views.getLast().id() : null);
    }

    @Transactional
    public List<DiscussionDao.ParticipantRow> inviteParticipant(long tenantId, long actorId, String discussionKey,
            long inviteeUserId) {
        DiscussionDao.DiscussionRow row = requireParticipantManager(tenantId, actorId, discussionKey);
        String actorRole = dao.participantRole(row.id(), actorId);
        if (!"CREATOR".equals(actorRole) && !"APPROVER".equals(actorRole)) {
            throw problem(ErrorCode.NO_PERMISSION, "discussion.error.forbidden",
                    "only participant managers may invite members");
        }
        if (!dao.isWorkspaceMember(tenantId, inviteeUserId)) {
            throw problem(ErrorCode.PARAM_INVALID, "discussion.error.participant_invalid",
                    "invitee is not an active workspace member");
        }
        dao.addParticipant(row.id(), inviteeUserId, "MEMBER");
        appendSystemEvent(tenantId, row.workitemId(), actorId, "discussion.participant.invited");
        return dao.listParticipants(row.id());
    }

    @Transactional
    public List<DiscussionDao.ParticipantRow> removeParticipant(long tenantId, long actorId, String discussionKey,
            long targetUserId) {
        DiscussionDao.DiscussionRow row = requireParticipantManager(tenantId, actorId, discussionKey);
        if (!"CREATOR".equals(dao.participantRole(row.id(), actorId))) {
            throw problem(ErrorCode.NO_PERMISSION, "discussion.error.forbidden",
                    "only the discussion creator may remove participants");
        }
        String targetRole = dao.participantRole(row.id(), targetUserId);
        if ("CREATOR".equals(targetRole) || "APPROVER".equals(targetRole)) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.participant_required",
                    "creator and required approvers cannot be removed");
        }
        if (dao.removeParticipant(row.id(), targetUserId) != 1) {
            throw problem(ErrorCode.NOT_FOUND, "discussion.error.not_found", "participant not found");
        }
        appendSystemEvent(tenantId, row.workitemId(), actorId, "discussion.participant.removed");
        return dao.listParticipants(row.id());
    }

    public List<DiscussionDao.CrossDiscussionHit> searchMine(long tenantId, long userId, String keyword,
            Long senderId, java.sql.Timestamp from, java.sql.Timestamp to, int limit) {
        if (keyword == null || keyword.isBlank() || keyword.length() > 200) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.search_invalid", "keyword is required");
        }
        int bounded = Math.min(Math.max(limit, 1), 100);
        return dao.searchAcrossDiscussions(tenantId, userId, keyword.trim(), senderId, from, to, bounded);
    }

    public CrossSearchResult searchMine(long tenantId, long userId, String keyword,
            Long senderId, java.sql.Timestamp from, java.sql.Timestamp to, Long cursor, int limit) {
        if (keyword == null || keyword.isBlank() || keyword.length() > 200) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.search_invalid", "keyword is required");
        }
        validateSearchRange(from, to, cursor);
        int bounded = Math.min(Math.max(limit, 1), 100);
        List<DiscussionDao.CrossDiscussionHit> rows = dao.searchAcrossDiscussions(tenantId, userId,
                keyword.trim(), senderId, from, to, cursor, bounded + 1);
        List<DiscussionDao.CrossDiscussionHit> hits = rows.stream().limit(bounded).toList();
        return new CrossSearchResult(hits, keyword.trim(), rows.size() > bounded ? hits.getLast().messageId() : null);
    }

    public MessageContext context(long tenantId, long userId, String discussionKey, long messageId, int limit) {
        DiscussionDao.DiscussionRow row = requireReadable(tenantId, userId, discussionKey);
        DiscussionDao.MessageRow target = dao.findMessageInDiscussion(row.id(), messageId);
        if (target == null) {
            throw problem(ErrorCode.NOT_FOUND, "discussion.error.not_found", "message context target not found");
        }
        int bounded = Math.min(Math.max(limit, 1), 50);
        List<DiscussionDao.MessageRow> before = dao.listMessages(row.id(), messageId, bounded + 1);
        List<DiscussionDao.MessageRow> after = dao.listMessagesAfter(row.id(), messageId, bounded + 1);
        List<MessageView> messages = new ArrayList<>(before.stream().limit(bounded).map(this::toView).toList());
        Collections.reverse(messages);
        Long beforeCursor = before.size() > bounded ? messages.getFirst().id() : null;
        messages.add(toView(target));
        messages.addAll(after.stream().limit(bounded).map(this::toView).toList());
        return new MessageContext(messages, beforeCursor,
                after.size() > bounded ? messages.getLast().id() : null);
    }

    public DiscussionDao.MessageRow rawMessage(long tenantId, long userId, String discussionKey, long messageId) {
        DiscussionDao.DiscussionRow row = requireReadable(tenantId, userId, discussionKey);
        return dao.findMessageInDiscussion(row.id(), messageId);
    }

    public MessageView message(long tenantId, long userId, String discussionKey, long messageId) {
        DiscussionDao.DiscussionRow row = requireReadable(tenantId, userId, discussionKey);
        DiscussionDao.MessageRow message = dao.findMessageInDiscussion(row.id(), messageId);
        if (message == null) {
            throw problem(ErrorCode.NOT_FOUND, "discussion.error.not_found", "message not found");
        }
        return toView(message);
    }

    public List<MessageView> messagesByKind(long tenantId, long userId, String discussionKey, String kind,
            int limit) {
        DiscussionDao.DiscussionRow row = requireReadable(tenantId, userId, discussionKey);
        List<MessageView> views = new ArrayList<>();
        for (DiscussionDao.MessageRow message : dao.listMessagesByKind(row.id(), kind, Math.min(Math.max(limit, 1), 100))) {
            views.add(toView(message));
        }
        return views;
    }

    /** Append only to the exact lifecycle and workitem revision used by the model request. */
    @Transactional
    public MessageView appendChiefMessage(long tenantId, long workitemId, long chiefAgentId, String kind,
            String content, long expectedLifecycleVersion, String sourceHash, String requestId) {
        return appendChiefMessage(tenantId, workitemId, chiefAgentId, kind, content, expectedLifecycleVersion,
                sourceHash, requestId, null);
    }

    @Transactional
    public MessageView appendChiefMessage(long tenantId, long workitemId, long chiefAgentId, String kind,
            String content, long expectedLifecycleVersion, String sourceHash, String requestId, Long replyToId) {
        dao.lockWorkitem(tenantId, workitemId);
        DiscussionDao.DiscussionRow row = refreshLifecycle(dao.lockByWorkitem(tenantId, workitemId));
        if (row == null) {
            throw problem(ErrorCode.NOT_FOUND, "discussion.error.not_found", "discussion not found");
        }
        requireOpen(row);
        DiscussionDao.WorkitemState workitem = lockWorkitemForChief(tenantId, workitemId);
        if (sourceHash == null || requestId == null || !requestId.startsWith("discussion-chief:")
                || !Set.of("CHIEF_SUMMARY", "CHIEF_SCOPE", "CHIEF_PROPOSAL", DiscussionChiefService.KIND_REPLY).contains(kind)
                || DiscussionChiefService.KIND_REPLY.equals(kind) != (replyToId != null)
                || row.lifecycleVersion() != expectedLifecycleVersion
                || !Objects.equals(sourceHash, contentHash(workitem))
                || !Objects.equals(chief.inspect(tenantId).agentId(), chiefAgentId)) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.chief_result_stale", "Chief result source changed");
        }
        if (replyToId != null) {
            var question = dao.findMessageInDiscussion(row.id(), replyToId);
            if (question == null || question.revokedAt() != null || !"HUMAN".equals(question.senderType())
                    || !(DiscussionChiefService.REPLY.equals(question.chiefAction())
                        || DiscussionChiefService.SUMMARY.equals(question.chiefAction()))
                    || question.lifecycleVersion() != expectedLifecycleVersion
                    || !Objects.equals(question.sourceContentHash(), sourceHash)) {
                throw problem(ErrorCode.CONFLICT, "discussion.error.chief_result_stale", "Chief question is no longer current");
            }
        }
        DiscussionDao.MessageRow existing = dao.findChiefResult(row.id(), requestId);
        if (existing != null) {
            return toView(existing);
        }
        String clientMsgId = "chief-" + UUID.randomUUID().toString().replace("-", "");
        if (dao.insertBoundMessageIfOpen(tenantId, row.id(), "CHIEF", chiefAgentId, kind, content,
                replyToId, null, clientMsgId, expectedLifecycleVersion, null, null, requestId, sourceHash) == 0) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.read_only", "discussion changed before Chief append");
        }
        DiscussionDao.MessageRow saved = dao.findMessageByClientId(row.id(), clientMsgId);
        if (saved == null) {
            throw new IllegalStateException("Chief result was not persisted");
        }
        return toView(saved);
    }

    @Transactional
    public MessageView appendAgentReply(long tenantId, long userId, DiscussionDao.DiscussionRow discussion,
            long agentId, long questionId, String content, String sourceHash, String requestId) {
        dao.lockWorkitem(tenantId, discussion.workitemId());
        var row = refreshLifecycle(dao.lockByWorkitem(tenantId, discussion.workitemId()));
        if (row == null || !dao.isWorkspaceMember(tenantId, userId)) {
            throw problem(ErrorCode.NO_PERMISSION, "discussion.error.forbidden", "discussion membership changed");
        }
        requireOpen(row);
        requireParticipant(row, userId);
        var question = dao.findMessageInDiscussion(row.id(), questionId);
        if (row.id() != discussion.id() || row.lifecycleVersion() != discussion.lifecycleVersion()
                || question == null || question.revokedAt() != null || !"HUMAN".equals(question.senderType())
                || question.senderId() != userId || question.lifecycleVersion() != row.lifecycleVersion()
                || sourceHash == null || !sourceHash.equals(question.sourceContentHash())
                || !sourceHash.equals(contentHash(lockWorkitemForChief(tenantId, row.workitemId())))) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.agent_stale", "discussion agent question changed");
        }
        requireChatAgent(tenantId, agentId, parseMentions(question.mentions()), true);
        var existing = dao.findChiefResult(row.id(), requestId);
        if (existing != null) return toView(existing);
        String clientId = "agent-" + UUID.randomUUID();
        if (dao.insertBoundMessageIfOpen(tenantId, row.id(), "AGENT", agentId, "AGENT_REPLY", content,
                questionId, null, clientId, row.lifecycleVersion(), null, null, requestId, sourceHash) == 0) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.read_only", "discussion changed before agent append");
        }
        return toView(dao.findMessageByClientId(row.id(), clientId));
    }

    public MessageView chiefResult(long discussionId, String requestId) {
        DiscussionDao.MessageRow row = dao.findChiefResult(discussionId, requestId);
        return row == null ? null : toView(row);
    }

    /** The caller's transaction holds this workitem lock until proposal adoption completes. */
    public DiscussionDao.WorkitemState lockWorkitemForChief(long tenantId, long workitemId) {
        dao.lockWorkitem(tenantId, workitemId);
        return TransactionSynchronizationManager.isActualTransactionActive()
                ? dao.workitemStateForUpdate(tenantId, workitemId) : dao.workitemState(tenantId, workitemId);
    }

    public static String contentHash(DiscussionDao.WorkitemState workitem) {
        if (workitem == null) {
            return null;
        }
        String source = JSON.toJSONString(Arrays.asList(workitem.workitemId(), workitem.title(), workitem.contentMd(),
                workitem.statusCategory(), workitem.statusCode(), workitem.sdlcId(), workitem.assigneeRef(),
                workitem.assignOperatorId()));
        return sha256(source);
    }

    static String sha256(String source) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public void addApprover(long tenantId, long workitemId, long userId) {
        DiscussionDao.DiscussionRow row = ensure(tenantId, workitemId, userId);
        dao.addParticipant(row.id(), userId, "APPROVER");
    }

    public DiscussionDao.DiscussionRow findByWorkitemOrNull(long tenantId, long workitemId) {
        return dao.findByWorkitem(tenantId, workitemId);
    }

    /** Approval evidence inherits the existing discussion's participant boundary. */
    public DiscussionDao.DiscussionRow requireParticipantIfDiscussionExists(long tenantId, long userId, long workitemId) {
        DiscussionDao.DiscussionRow row = dao.findByWorkitem(tenantId, workitemId);
        if (row == null) {
            return null;
        }
        boolean participant = TransactionSynchronizationManager.isActualTransactionActive()
                ? dao.isParticipantForUpdate(row.id(), userId) : dao.isParticipant(row.id(), userId);
        if (!participant) {
            throw problem(ErrorCode.NO_PERMISSION, "discussion.error.forbidden", "not a discussion participant");
        }
        return row;
    }

    public DiscussionDao.WorkitemState workitemState(long tenantId, long workitemId) {
        return dao.workitemState(tenantId, workitemId);
    }

    /** Current read for callers that already follow the workitem-first transaction lock order. */
    public DiscussionDao.WorkitemState workitemStateForUpdate(long tenantId, long workitemId) {
        return dao.workitemStateForUpdate(tenantId, workitemId);
    }

    public void appendSystemEvent(long tenantId, long workitemId, long actorId, String text) {
        DiscussionDao.DiscussionRow row = ensure(tenantId, workitemId, actorId);
        dao.insertMessage(tenantId, row.id(), "SYSTEM", 0L, "SYSTEM", text, null, null,
                "sys-" + UUID.randomUUID().toString().replace("-", ""), row.lifecycleVersion());
    }

    /** Validates participant + open lifecycle before an attachment write. */
    @Transactional
    public DiscussionDao.DiscussionRow requireWritable(long tenantId, long userId, String discussionKey) {
        DiscussionDao.DiscussionRow row = requireByKey(tenantId, discussionKey);
        requireParticipant(row, userId);
        lockWorkitemForChief(tenantId, row.workitemId());
        DiscussionDao.DiscussionRow locked = dao.lockById(row.id());
        row = refreshLifecycle(locked == null ? row : locked);
        requireOpen(row);
        return row;
    }

    /**
     * Participant management stays available after the workitem closed so authorised members can
     * still invite history readers or revoke someone's access; only message and vote writes are frozen.
     */
    @Transactional
    public DiscussionDao.DiscussionRow requireParticipantManager(long tenantId, long userId, String discussionKey) {
        DiscussionDao.DiscussionRow row = requireByKey(tenantId, discussionKey);
        requireParticipant(row, userId);
        lockWorkitemForChief(tenantId, row.workitemId());
        DiscussionDao.DiscussionRow locked = dao.lockById(row.id());
        return refreshLifecycle(locked == null ? row : locked);
    }

    /** Validates participant access before reading an attachment link. */
    public DiscussionDao.DiscussionRow requireReadable(long tenantId, long userId, String discussionKey) {
        DiscussionDao.DiscussionRow row = refreshLifecycle(requireByKey(tenantId, discussionKey));
        requireParticipant(row, userId);
        return row;
    }

    /** Locks the discussion row and re-checks the workitem fact before approval writes. */
    public DiscussionDao.DiscussionRow lockOpenForWrite(long tenantId, long workitemId) {
        dao.lockWorkitem(tenantId, workitemId);
        DiscussionDao.DiscussionRow row = dao.lockByWorkitem(tenantId, workitemId);
        if (row == null) {
            return null;
        }
        row = refreshLifecycle(row);
        requireOpen(row);
        return row;
    }

    record SummaryRound(List<MessageView> messages, List<MessageView> references, MessageView alreadySynced) {}

    private static final int SUMMARY_PAGE_SIZE = 64;
    private static final int SUMMARY_TEXT_BUDGET = 24_000;
    private static final long MIN_PAUSE_MS = java.time.Duration.ofMinutes(20).toMillis();
    private static final long MAX_PAUSE_MS = java.time.Duration.ofHours(8).toMillis();

    /** Treat a break much longer than this conversation's cadence as a possible topic boundary. */
    private static boolean startsEarlierTopic(List<MessageView> recent, MessageView older) {
        var newer = recent.getLast();
        if (older.createdAt() == null || newer.createdAt() == null) return false;
        if (Objects.equals(newer.replyToId(), older.id())) return false;
        // An isolated @Chief request may ask for the previous session after a long pause.
        if (recent.size() == 1 && newer.chiefAction() != null) return false;
        long gap = newer.createdAt() - older.createdAt();
        if (gap < MIN_PAUSE_MS) return false;
        if (gap >= MAX_PAUSE_MS) return true;
        var intervals = new ArrayList<Long>();
        for (int i = recent.size() - 1; i > 0 && intervals.size() < 12; i--) {
            Long a = recent.get(i - 1).createdAt();
            Long b = recent.get(i).createdAt();
            if (a != null && b != null && a > b) intervals.add(a - b);
        }
        // Sparse discussions need more context before a gap is meaningful.
        if (intervals.size() < 3) return false;
        intervals.sort(Long::compare);
        return gap >= 6 * intervals.get(intervals.size() / 2);
    }

    /** Read backwards from the triggering message, not from a moving head. Page size is only an I/O bound. */
    SummaryRound summaryRound(DiscussionDao.DiscussionRow row, long userId, Long throughId, boolean sync) {
        if (!dao.isWorkspaceMember(row.tenantId(), userId) || !dao.isParticipant(row.id(), userId)) {
            throw problem(ErrorCode.NO_PERMISSION, "discussion.error.forbidden", "not an active discussion participant");
        }
        long cursor = throughId == null ? Long.MAX_VALUE : throughId;
        List<MessageView> recent = new ArrayList<>();
        Set<Long> included = new HashSet<>();
        int remaining = SUMMARY_TEXT_BUDGET;
        scan: while (remaining > 0) {
            var page = dao.summaryPage(row, cursor, sync, SUMMARY_PAGE_SIZE);
            for (var source : page) {
                if ("CHIEF_SUMMARY".equals(source.kind())) {
                    if (!sync) continue;
                    if (recent.isEmpty()) return new SummaryRound(List.of(), List.of(), toView(source));
                    break scan;
                }
                MessageView message = toView(source);
                if (!recent.isEmpty() && (message.content().length() > remaining
                        || startsEarlierTopic(recent, message))) break scan;
                recent.add(message);
                included.add(message.id());
                remaining -= message.content().length() + 64;
            }
            if (page.size() < SUMMARY_PAGE_SIZE) break;
            cursor = page.getLast().id() - 1;
        }
        // Fetch only the missing parents of explicit replies, even across a pause or previous publication.
        List<MessageView> references = new ArrayList<>();
        int lookups = 0;
        for (var message : recent) {
            Long parentId = message.replyToId();
            if (parentId == null || parentId >= message.id() || !included.add(parentId)) continue;
            if (++lookups > 8) break;
            var parent = dao.findMessageInDiscussion(row.id(), parentId);
            if (parent == null || parent.lifecycleVersion() != row.lifecycleVersion() || parent.revokedAt() != null
                    || parent.content() == null || parent.content().isBlank()) continue;
            if ("HUMAN".equals(parent.senderType()) || (!sync && (Set.of("CHIEF_REPLY", "AGENT_REPLY").contains(parent.kind())
                    || LocalDiscussionAgentService.isLocal(parent.senderType())))) {
                references.add(toView(parent));
            }
        }
        return new SummaryRound(List.copyOf(recent.reversed()), List.copyOf(references), null);
    }

    @Transactional
    public DiscussionDao.DiscussionRow reopen(long tenantId, long userId, String discussionKey) {
        DiscussionDao.DiscussionRow row = requireByKey(tenantId, discussionKey);
        requireParticipant(row, userId);
        DiscussionDao.WorkitemState state = lockWorkitemForChief(tenantId, row.workitemId());
        DiscussionDao.DiscussionRow locked = dao.lockById(row.id());
        if (locked != null) {
            row = locked;
        }
        if (isTerminal(state)) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.read_only", "workitem is already terminal");
        }
        return "OPEN".equals(row.lifecycle()) ? row : dao.updateLifecycle(row.id(), "OPEN", null);
    }

    public DiscussionDao.DiscussionRow refreshLifecycle(DiscussionDao.DiscussionRow row) {
        if (row == null) {
            return null;
        }
        boolean transactional = TransactionSynchronizationManager.isActualTransactionActive();
        DiscussionDao.WorkitemState state;
        if (transactional) {
            // Current locking reads avoid a stale REPEATABLE READ snapshot. Every
            // transactional lifecycle check uses the same workitem -> discussion order.
            state = dao.workitemStateForUpdate(row.tenantId(), row.workitemId());
            DiscussionDao.DiscussionRow locked = dao.lockById(row.id());
            if (locked != null) {
                row = locked;
            }
        } else {
            state = dao.workitemState(row.tenantId(), row.workitemId());
        }
        if (!"OPEN".equals(row.lifecycle())) {
            return row;
        }
        if (!isTerminal(state)) {
            return row;
        }
        String reason = "CANCELED".equals(state.statusCategory()) ? "WORKITEM_CANCELED" : "WORKITEM_DELIVERED";
        DiscussionDao.DiscussionRow closed = dao.updateLifecycle(row.id(), "READ_ONLY", reason);
        events.publishEvent(new DiscussionClosedEvent(row.tenantId(), row.workitemId(), reason, closed.lifecycleVersion()));
        return closed;
    }

    private boolean isTerminal(DiscussionDao.WorkitemState state) {
        return state != null && ("DONE".equals(state.statusCategory()) || "CANCELED".equals(state.statusCategory()));
    }

    private void requireParticipant(DiscussionDao.DiscussionRow row, long userId) {
        if (!dao.isParticipant(row.id(), userId)) {
            throw problem(ErrorCode.NO_PERMISSION, "discussion.error.forbidden", "not a discussion participant");
        }
    }

    private void requireOpen(DiscussionDao.DiscussionRow row) {
        if (!"OPEN".equals(row.lifecycle())) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.read_only", "discussion is read-only");
        }
    }

    MessageView toView(DiscussionDao.MessageRow message) {
        boolean revoked = message.revokedAt() != null;
        return new MessageView(message.id(), message.senderType(), message.senderId(), message.kind(),
                revoked ? null : message.content(), message.replyToId(), revoked ? null : message.attachmentRefs(),
                message.clientMsgId(), message.createdAt() == null ? null : message.createdAt().getTime(), revoked,
                revoked ? List.of() : parseMentions(message.mentions()), revoked ? null : message.chiefAction(),
                message.chiefRequestId());
    }

    private boolean validAgentMention(DiscussionDao.ChatAgent agent, Mention mention, String content) {
        String name = agent.name();
        String token = mention.name();
        if (name == null || name.isBlank() || token == null || content == null) return false;
        String suffix = "#AI" + agent.id();
        boolean reserved = name.matches("(?is)^Chief(?:\\s.*)?$");
        String disambiguated = reserved ? name.substring(0, 5) + suffix + name.substring(5) : name + suffix;
        return ((!reserved && token.equals(name)) || token.equals(disambiguated))
                && java.util.regex.Pattern.compile("@" + java.util.regex.Pattern.quote(token) + "(?![\\p{L}\\p{N}_#-])")
                    .matcher(content).find();
    }

    DiscussionDao.ChatAgent requireChatAgent(long tenantId, long agentId, List<Mention> mentions, boolean lock) {
        var target = dao.chatAgent(tenantId, agentId, lock);
        if (target == null || mentions.stream().noneMatch(m -> "AGENT".equals(m.type()) && m.id() == agentId
                && Objects.equals(m.versionId(), target.versionId()))) {
            throw problem(ErrorCode.CONFLICT, "discussion.error.agent_unavailable", "missing or changed discussion agent");
        }
        return target;
    }

    private boolean validMemberMention(DiscussionDao.DiscussionRow row, Mention mention, String content) {
        String token = mention.name();
        if (token == null || token.isBlank() || content == null || !content.contains("@" + token)) return false;
        String name = dao.mentionName(row.tenantId(), row.id(), mention.id());
        if (name == null) return false;
        // The picker disambiguates identical names and human participants named Chief with #id.
        String suffix = "#" + mention.id();
        return token.equals(name) || token.equals(name + suffix)
                || token.equals(name.replaceFirst("(?i)^Chief(?=\\s|$)", "$0" + suffix));
    }

    private static List<Mention> parseMentions(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            return JSON.parseArray(value, Mention.class);
        } catch (RuntimeException invalid) {
            return List.of();
        }
    }

    private void validateSearchRange(java.sql.Timestamp from, java.sql.Timestamp to, Long cursor) {
        if ((from != null && to != null && from.after(to)) || (cursor != null && cursor <= 0)) {
            throw problem(ErrorCode.PARAM_INVALID, "discussion.error.search_invalid", "invalid search range or cursor");
        }
    }

    private BizException problem(ErrorCode code, String key, String diagnostic) {
        return BizException.keyed(code, key, new Object[0], diagnostic);
    }
}
