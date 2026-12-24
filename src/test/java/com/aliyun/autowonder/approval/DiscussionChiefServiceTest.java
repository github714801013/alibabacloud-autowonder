package com.aliyun.autowonder.approval;

import com.aliyun.autowonder.access.WorkspaceDomain;
import com.aliyun.autowonder.access.WorkspaceDomainGuard;
import com.aliyun.autowonder.access.WorkspaceDomainReadOnlyException;
import com.aliyun.autowonder.agent.AgentDO;
import com.aliyun.autowonder.agent.AgentDao;
import com.aliyun.autowonder.artifact.RequirementDocumentService;
import com.aliyun.autowonder.artifact.dto.ArtifactVO;
import com.aliyun.autowonder.clarification.ClarificationDO;
import com.aliyun.autowonder.clarification.ClarificationDao;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.conversation.AgentConversationDO;
import com.aliyun.autowonder.conversation.AgentConversationDao;
import com.aliyun.autowonder.conversation.AgentConversationService;
import com.aliyun.autowonder.conversation.AgentConversationTurnDO;
import com.aliyun.autowonder.conversation.AgentConversationTurnDao;
import com.aliyun.autowonder.conversation.ConversationExecutorRouter;
import com.aliyun.autowonder.workitem.WorkitemService;
import com.aliyun.autowonder.workitem.dto.WorkitemVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DiscussionChiefServiceTest {

    private final DiscussionService discussions = mock(DiscussionService.class);
    private final WorkitemService workitems = mock(WorkitemService.class);
    private final ChiefReadinessService readiness = mock(ChiefReadinessService.class);
    private final AgentDao agentDao = mock(AgentDao.class);
    private final AgentConversationDao conversations = mock(AgentConversationDao.class);
    private final AgentConversationTurnDao turns = mock(AgentConversationTurnDao.class);
    private final AgentConversationService conversationService = mock(AgentConversationService.class);
    private final ConversationExecutorRouter executorRouter = mock(ConversationExecutorRouter.class);
    private final WorkspaceDomainGuard domainGuard = mock(WorkspaceDomainGuard.class);
    private final org.springframework.transaction.PlatformTransactionManager transactions =
            mock(org.springframework.transaction.PlatformTransactionManager.class);
    private final com.aliyun.autowonder.branding.PlatformBrandingService branding =
            mock(com.aliyun.autowonder.branding.PlatformBrandingService.class);
    private final ClarificationDao clarifications = mock(ClarificationDao.class);
    private final RequirementDocumentService documents = mock(RequirementDocumentService.class);
    private final DiscussionFiles files = mock(DiscussionFiles.class);
    private final DiscussionChiefService service = new DiscussionChiefService(discussions, workitems, readiness,
            agentDao, conversations, turns, conversationService, executorRouter, domainGuard, transactions, branding,
            new DiscussionSpec(clarifications, documents), files);

    @BeforeEach
    void configuredChiefIdentity() {
        when(branding.effectivePublicBaseUrl()).thenReturn("https://work.example/");
        when(readiness.inspect(1L)).thenReturn(new ChiefReadinessService.Readiness(true, 3L, 4L, null));
    }

    @Test
    void bindsChiefToServerResolvedWorkitemAndWorkspace() {
        stubChiefReply("summary");
        service.ask(1L, 5L, "key-a", "SUMMARY");
        verify(conversationService).submitTurn(eq(1L), eq(3L), eq(DiscussionChiefService.CHANNEL), any(),
                argThat(prompt -> prompt.contains("ID：100") && prompt.contains("https://work.example/workitems/100?workspaceId=1")),
                anyString(), contains("https://work.example/workitems/100?workspaceId=1"), eq(5L));
    }

    private static DiscussionDao.DiscussionRow discussion() {
        return new DiscussionDao.DiscussionRow(10L, 1L, 100L, "key-a", "OPEN", 1L, null, null, 5L,
                new Timestamp(1L));
    }

    private void stubChiefReply(String reply) {
        when(discussions.requireWritable(1L, 5L, "key-a")).thenReturn(discussion());
        when(readiness.requireReady(1L)).thenReturn(new ChiefReadinessService.Readiness(true, 3L, 4L, null));
        when(readiness.inspect(1L)).thenReturn(new ChiefReadinessService.Readiness(true, 3L, 4L, null));
        AgentDO agent = new AgentDO();
        agent.setId(3L);
        agent.setOnlineVersionId(30L);
        when(agentDao.findById(3L)).thenReturn(agent);
        when(discussions.workitemState(1L, 100L)).thenReturn(new DiscussionDao.WorkitemState(100L, "t", "c",
                "IN_PROGRESS", "doing", "进行中", 3L, 7L, 7L));
        when(discussions.lockWorkitemForChief(1L, 100L)).thenReturn(new DiscussionDao.WorkitemState(100L, "t", "c",
                "IN_PROGRESS", "doing", "进行中", 3L, 7L, 7L));
        when(discussions.messages(1L, 5L, "key-a", null, 30)).thenReturn(List.of(
                new DiscussionService.MessageView(1L, "HUMAN", 5L, "TEXT", "hi", null, null, "c1", 1L, false)));
        when(discussions.summaryRound(eq(discussion()), eq(5L), nullable(Long.class), eq(false)))
                .thenReturn(new DiscussionService.SummaryRound(List.of(new DiscussionService.MessageView(
                        1L, "HUMAN", 5L, "TEXT", "hi", null, null, "c1", 1L, false)), List.of(), null));
        when(discussions.summaryRound(discussion(), 5L, null, true))
                .thenReturn(new DiscussionService.SummaryRound(List.of(), List.of(), null));
        when(conversations.findLatestByBizRef(1L, DiscussionChiefService.CHANNEL,
                DiscussionChiefService.BIZ_REF_TYPE, 100L, 3L)).thenReturn(null, conversation());
        when(executorRouter.selectPlatform(1L, 3L, 30L, null)).thenReturn(4L);
        AgentConversationTurnDO inbound = new AgentConversationTurnDO();
        inbound.setId(7L);
        inbound.setStatus("PROCESSING");
        when(turns.findByExternalMsgId(eq(1L), anyString())).thenReturn(inbound);
        AgentConversationTurnDO outbound = new AgentConversationTurnDO();
        outbound.setDirection("OUT");
        outbound.setStatus("SUCCESS");
        outbound.setSourceInboundTurnId(7L);
        outbound.setContent(reply);
        when(turns.listTurnsByConversation(1L, 100L)).thenReturn(List.of(outbound));
    }

    private static AgentConversationDO conversation() {
        AgentConversationDO row = new AgentConversationDO();
        row.setId(100L);
        row.setExecutorId(4L);
        row.setAgentVersionId(30L);
        row.setChannelConversationId("cc");
        return row;
    }

    @Test
    void agentRepliesWithTheSameQuestionAndWorkitemContextWithoutRequiringChief() {
        stubChiefReply("answer");
        var target = new AgentDO();
        target.setId(6L);
        target.setTenantId(1L);
        target.setOnlineVersionId(60L);
        when(agentDao.findById(6L)).thenReturn(target);
        var conversation = conversation();
        conversation.setAgentVersionId(60L);
        conversation.setAgentId(6L);
        when(conversations.findLatestByBizRef(1L, DiscussionChiefService.CHANNEL, "WORKITEM", 100L, 6L))
                .thenReturn(conversation);
        String hash = DiscussionService.contentHash(discussions.workitemState(1L, 100L));
        String request = "discussion-agent:100:20:6";
        var mentions = List.of(new DiscussionService.Mention("AGENT", 6L, "Reviewer", 60L));
        var question = new DiscussionService.MessageView(20, "HUMAN", 5, "TEXT", "@Reviewer status?", null,
                null, "q", 1L, false, mentions, null);
        when(discussions.rawMessage(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionDao.MessageRow(
                20L, 10L, "HUMAN", 5L, "TEXT", question.content(), null, null, "q", new Timestamp(1), null,
                1L, null, null, null, hash));
        when(discussions.message(1L, 5L, "key-a", 20L)).thenReturn(question);
        when(discussions.requireChatAgent(1L, 6L, mentions, false)).thenReturn(new DiscussionDao.ChatAgent(6L, "Reviewer", 60L));
        when(discussions.messages(1L, 5L, "key-a", 20L, 8)).thenReturn(List.of(
                new DiscussionService.MessageView(19, "HUMAN", 8, "TEXT", "previous", null, null, "c", 1L, false)));
        var detail = new WorkitemVO();
        detail.setTitle("server title");
        detail.setContentMd("body excerpt");
        detail.setAssigneeType("HUMAN");
        detail.setAssigneeRef(99L);
        detail.setAssigneeName("owner");
        detail.setStatusCategory("PENDING_DECISION");
        when(workitems.get(100L)).thenReturn(detail);
        var saved = new DiscussionService.MessageView(21, "AGENT", 6, "AGENT_REPLY", "answer", 20L, null, "a", 1L, false);
        when(discussions.appendAgentReply(1L, 5L, discussion(), 6L, 20L, "answer", hash, request)).thenReturn(saved);
        assertSame(saved, service.replyAsAgent(1L, 5L, "key-a", 20L, 6L));
        verify(conversationService).submitTurn(eq(1L), eq(6L), eq(DiscussionChiefService.CHANNEL), eq("cc"),
                argThat(p -> p.contains("https://work.example/workitems/100?workspaceId=1") && p.contains("ID：100")
                        && p.contains("server title") && p.contains("body excerpt") && p.contains("previous")
                        && p.contains("@Reviewer status?") && p.contains("PENDING_DECISION")
                        && p.contains("\"askerUserId\":5") && p.contains("\"askerIsAssignee\":false")
                        && !p.contains("你是工单群聊中的 Chief")), eq(request), contains("\"discussionAgentVersionId\":60"), eq(5L));
        when(discussions.chiefResult(10L, request)).thenReturn(saved);
        assertSame(saved, service.replyAsAgent(1L, 5L, "key-a", 20L, 6L));
        verifyNoMoreInteractions(conversationService);
        verify(readiness, never()).requireReady(anyLong());
    }

    @Test
    void busyNewDiscussionChiefBindsOnlyVerifiedReadyOwner() {
        stubChiefReply("summary");
        when(executorRouter.selectPlatform(1L,3L,30L,null)).thenReturn(null);
        when(executorRouter.canQueueNewPlatformOnOwner(1L,3L,30L,4L)).thenReturn(true);
        service.ask(1L,5L,"key-a","SUMMARY");
        verify(conversations).insert(argThat(row -> Long.valueOf(4L).equals(row.getExecutorId())
                && Long.valueOf(30L).equals(row.getAgentVersionId())));
        verify(executorRouter).canQueueNewPlatformOnOwner(1L,3L,30L,4L);
        verify(executorRouter,never()).select(anyLong(),anyLong(),anyLong(),any());
        verify(executorRouter,never()).canQueueOnOwner(anyLong(),anyLong(),anyLong(),any(),anyBoolean());
    }

    @Test
    void unavailableNewDiscussionChiefOwnerDoesNotCreateAnOrphanConversation() {
        stubChiefReply("summary");
        when(executorRouter.selectPlatform(1L,3L,30L,null)).thenReturn(null);
        when(executorRouter.canQueueNewPlatformOnOwner(1L,3L,30L,4L)).thenReturn(false);
        assertEquals("10409",assertThrows(BizException.class,
                () -> service.ask(1L,5L,"key-a","SUMMARY")).getCode());
        verify(conversations,never()).insert(any());
        verifyNoInteractions(conversationService,turns);
    }

    @Test
    void oldNullOwnerIsRetainedAndReplacedOnlyWithVerifiedNewWorkOwner() {
        stubChiefReply("summary");
        AgentConversationDO orphan = conversation();
        orphan.setId(99L);orphan.setExecutorId(null);orphan.setChannelConversationId("old-orphan");
        when(conversations.findLatestByBizRef(1L,DiscussionChiefService.CHANNEL,
                DiscussionChiefService.BIZ_REF_TYPE,100L,3L)).thenReturn(orphan,conversation());
        when(executorRouter.selectPlatform(1L,3L,30L,null)).thenReturn(null);
        when(executorRouter.canQueueNewPlatformOnOwner(1L,3L,30L,4L)).thenReturn(true);
        service.ask(1L,5L,"key-a","SUMMARY");
        verify(conversations).insert(argThat(row -> Long.valueOf(4L).equals(row.getExecutorId())
                && !"old-orphan".equals(row.getChannelConversationId())));
        assertNull(orphan.getExecutorId());
        assertEquals("old-orphan",orphan.getChannelConversationId());
        verify(executorRouter,never()).canQueueOnOwner(anyLong(),anyLong(),anyLong(),any(),anyBoolean());
    }

    @Test
    void summaryAppendsChiefMessage() {
        stubChiefReply("结论与待确认项");
        DiscussionService.MessageView message = new DiscussionService.MessageView(55L, "CHIEF", 3L,
                "CHIEF_SUMMARY", "结论与待确认项", null, null, "chief-x", 1L, false);
        when(discussions.appendChiefMessage(eq(1L), eq(100L), eq(3L), eq(DiscussionChiefService.KIND_SUMMARY),
                eq("结论与待确认项"), eq(1L), anyString(), anyString()))
                .thenReturn(message);

        Map<String, Object> result = service.ask(1L, 5L, "key-a", "SUMMARY");

        assertSame(message, result.get("message"));
        verify(discussions).appendChiefMessage(eq(1L), eq(100L), eq(3L), eq(DiscussionChiefService.KIND_SUMMARY),
                eq("结论与待确认项"), eq(1L), anyString(), startsWith("discussion-chief:"));
        verifyNoInteractions(workitems);
    }

    private void stubComment(String reply) {
        stubChiefReply(reply);
        when(discussions.lockOpenForWrite(1L, 100L)).thenReturn(discussion());
        when(discussions.summaryRound(discussion(), 5L, null, true)).thenReturn(new DiscussionService.SummaryRound(List.of(
                new DiscussionService.MessageView(1L, "HUMAN", 5L, "TEXT", "原始发言", null, "[42]", "c1", 1L, false)),
                List.of(), null));
    }

    @Test
    void summariesGroundTheLatestTopicInWorkitemClarificationAndSpecOnly() {
        var clarification = new ClarificationDO();
        clarification.setTenantId(1L);
        clarification.setContentMd("首页范围");
        when(clarifications.findByWorkitem(100L)).thenReturn(clarification);
        var file = new ArtifactVO();
        file.setId(10L);
        file.setName("requirements/requirement-spec.md");
        file.setSize(99L);
        var other = new ArtifactVO();
        other.setId(11L);
        other.setName("requirements/notes.md");
        when(documents.list(100L, 1L)).thenReturn(List.of(other, file));
        when(documents.readDocument(100L, 10L, 1L)).thenReturn(new RequirementDocumentService.DocumentContent(
                "requirement-spec.md", "Remove reports".getBytes(java.nio.charset.StandardCharsets.UTF_8), "text/markdown"));
        stubChiefReply("总结");
        service.ask(1L, 5L, "key-a", "SUMMARY");
        stubComment("{\"summaryMd\":\"待确认事项\"}");
        var saved = new DiscussionService.MessageView(55L, "CHIEF", 3L, "CHIEF_SUMMARY", "待确认事项",
                null, null, "chief-x", 1L, false);
        when(discussions.appendChiefMessage(anyLong(), anyLong(), anyLong(), anyString(), anyString(),
                anyLong(), anyString(), anyString())).thenReturn(saved);
        service.ask(1L, 5L, "key-a", "SYNC_COMMENT");
        verify(conversationService, times(2)).submitTurn(eq(1L), eq(3L), eq(DiscussionChiefService.CHANNEL), any(),
                argThat(prompt -> prompt.contains("首页范围") && prompt.contains("Remove reports")
                        && prompt.contains("本轮话题") && !prompt.contains("notes.md")), anyString(), anyString(), eq(5L));
        verify(documents, never()).readDocument(100L, 11L, 1L);
    }

    @Test
    void changedSpecStopsCommentPublication() {
        stubComment("{\"summaryMd\":\"待确认事项\"}");
        var updated = new ClarificationDO();
        updated.setTenantId(1L);
        updated.setContentMd("modified");
        when(clarifications.findByWorkitem(100L)).thenReturn(null, updated);
        assertEquals("discussion.error.chief_result_stale", assertThrows(BizException.class,
                () -> service.ask(1L, 5L, "key-a", "SYNC_COMMENT")).getMessageKey());
        verifyNoInteractions(workitems);
    }

    @Test
    void explicitSyncPostsOnlyTheChiefSummaryAndDeduplicatesTheSnapshot() {
        stubComment("{\"summaryMd\":\"## 纪要\\n结论待定\",\"raw\":\"原始发言\"}");
        String body = "## 纪要\n结论待定";
        var message = new DiscussionService.MessageView(55L, "CHIEF", 3L, "CHIEF_SUMMARY", body,
                null, null, "chief-x", 1L, false);
        when(discussions.appendChiefMessage(eq(1L), eq(100L), eq(3L), eq("CHIEF_SUMMARY"),
                eq(body), eq(1L), anyString(), startsWith("discussion-chief:100:comment:"))).thenReturn(message);
        when(discussions.chiefResult(eq(10L), startsWith("discussion-chief:100:comment:"))).thenReturn(null, null, message);
        assertEquals(false, service.ask(1L, 5L, "key-a", "SYNC_COMMENT").get("alreadySynced"));
        assertEquals(true, service.ask(1L, 5L, "key-a", "SYNC_COMMENT").get("alreadySynced"));
        verify(workitems).addDiscussionSummary(100L, body, 1L, 3L);
        verifyNoMoreInteractions(workitems);
    }

    @Test
    void syncRejectsTranscriptOrUnstructuredReplyWithoutWritingAnything() {
        for (String reply : List.of("原始发言", "{\"summaryMd\":\"原始发言\"}", "{\"summaryMd\":\" \"}")) {
            stubComment(reply);
            assertEquals("discussion.error.summary_invalid", assertThrows(BizException.class,
                    () -> service.ask(1L, 5L, "key-a", "SYNC_COMMENT")).getMessageKey());
        }
        verifyNoInteractions(workitems, transactions);
    }

    @Test
    void staleDiscussionOrRevokedSourcesCannotBePublished() {
        stubComment("{\"summaryMd\":\"结论待定\"}");
        var sources = discussions.summaryRound(discussion(), 5L, null, true);
        when(discussions.summaryRound(discussion(), 5L, null, true)).thenReturn(sources,
                new DiscussionService.SummaryRound(List.of(), List.of(), null));
        assertEquals("discussion.error.chief_result_stale", assertThrows(BizException.class,
                () -> service.ask(1L, 5L, "key-a", "SYNC_COMMENT")).getMessageKey());
        verifyNoInteractions(workitems);
    }

    @Test
    void syncRequiresExplicitActionTextAndWorkitemWriteAccess() {
        stubChiefReply("unused");
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "SYNC_COMMENT", 1L));
        assertEquals("discussion.error.no_comment_sources", assertThrows(BizException.class,
                () -> service.ask(1L, 5L, "key-a", "SYNC_COMMENT")).getMessageKey());
        doThrow(new WorkspaceDomainReadOnlyException(WorkspaceDomain.WORKITEM, "sync", "access.action.sync_discussion_comment"))
                .when(domainGuard).requireWritableDomains(eq(1L), eq(5L), anyString(),
                        eq("access.action.sync_discussion_comment"), eq(WorkspaceDomain.WORKITEM));
        assertThrows(WorkspaceDomainReadOnlyException.class, () -> service.ask(1L, 5L, "key-a", "SYNC_COMMENT"));
        verifyNoInteractions(workitems, conversationService);
    }

    @Test
    void proposalParsesJsonAndCanBeAdopted() {
        stubChiefReply("{\"title\":\"新标题\",\"contentMd\":\"新正文\"}");
        DiscussionService.MessageView message = new DiscussionService.MessageView(56L, "CHIEF", 3L,
                "CHIEF_PROPOSAL", "{\"title\":\"新标题\",\"contentMd\":\"新正文\"}", null, null, "chief-y", 1L, false);
        when(discussions.appendChiefMessage(eq(1L), eq(100L), eq(3L), eq(DiscussionChiefService.KIND_PROPOSAL),
                anyString(), eq(1L), anyString(), anyString())).thenReturn(message);

        Map<String, Object> result = service.ask(1L, 5L, "key-a", "PROPOSE");
        assertEquals("新标题", result.get("proposedTitle"));
        assertEquals("新正文", result.get("proposedContentMd"));

        String sourceHash = DiscussionService.contentHash(discussions.workitemState(1L, 100L));
        when(discussions.rawMessage(1L, 5L, "key-a", 56L)).thenReturn(new DiscussionDao.MessageRow(56L, 10L,
                "CHIEF", 3L, DiscussionChiefService.KIND_PROPOSAL, "{\"title\":\"新标题\",\"contentMd\":\"新正文\"}",
                null, null, "chief-y", new Timestamp(1L), null, 1L, null, null, "discussion-chief:100:test",
                sourceHash));
        service.adopt(1L, 5L, "key-a", 56L);
        verify(workitems).updateContent(100L, "新标题", "新正文", 1L, 5L);
    }

    @Test
    void scopeUsesScopeKind() {
        stubChiefReply("范围结论");
        DiscussionService.MessageView message = new DiscussionService.MessageView(57L, "CHIEF", 3L,
                "CHIEF_SCOPE", "范围结论", null, null, "chief-s", 1L, false);
        when(discussions.appendChiefMessage(eq(1L), eq(100L), eq(3L), eq(DiscussionChiefService.KIND_SCOPE),
                eq("范围结论"), eq(1L), anyString(), anyString()))
                .thenReturn(message);

        assertSame(message, service.ask(1L, 5L, "key-a", "scope").get("message"));
        verify(discussions).appendChiefMessage(eq(1L), eq(100L), eq(3L), eq(DiscussionChiefService.KIND_SCOPE),
                eq("范围结论"), eq(1L), anyString(), anyString());
    }

    @Test
    void proposalReplyFenceIsStripped() {
        stubChiefReply("```json\n{\"title\":\"T\",\"contentMd\":\"C\"}\n```");
        when(discussions.appendChiefMessage(eq(1L), eq(100L), eq(3L), eq(DiscussionChiefService.KIND_PROPOSAL),
                anyString(), eq(1L), anyString(), anyString())).thenReturn(new DiscussionService.MessageView(58L, "CHIEF", 3L,
                "CHIEF_PROPOSAL", "{\"title\":\"T\",\"contentMd\":\"C\"}", null, null, "chief-z", 1L, false));

        Map<String, Object> result = service.ask(1L, 5L, "key-a", "PROPOSE");
        assertEquals("T", result.get("proposedTitle"));
        assertEquals("C", result.get("proposedContentMd"));
    }

    @Test
    void proposalsListHandlesInvalidJsonAndMissingWorkitem() {
        when(readiness.inspect(1L)).thenReturn(new ChiefReadinessService.Readiness(true, 3L, 4L, null));
        when(discussions.requireReadable(1L, 5L, "key-a")).thenReturn(discussion());
        when(discussions.workitemState(1L, 100L)).thenReturn(null);
        when(discussions.messagesByKind(1L, 5L, "key-a", DiscussionChiefService.KIND_PROPOSAL, 50)).thenReturn(List.of(
                new DiscussionService.MessageView(1L, "CHIEF", 3L, "CHIEF_PROPOSAL",
                        "{\"title\":\"T\",\"contentMd\":\"C\"}", null, null, "c1", 1L, false),
                new DiscussionService.MessageView(2L, "CHIEF", 3L, "CHIEF_PROPOSAL",
                        "not-json", null, null, "c2", 1L, false)));

        List<Map<String, Object>> rows = service.proposals(1L, 5L, "key-a");

        assertEquals(2, rows.size());
        assertEquals("T", rows.get(0).get("proposedTitle"));
        assertNull(rows.get(0).get("currentTitle"));
        assertNull(rows.get(1).get("proposedTitle"));
    }

    @Test
    void adoptRejectsMissingNonProposalAndMalformedContent() {
        when(discussions.requireWritable(1L, 5L, "key-a")).thenReturn(discussion());
        when(discussions.rawMessage(1L, 5L, "key-a", 1L)).thenReturn(null);
        assertThrows(BizException.class, () -> service.adopt(1L, 5L, "key-a", 1L));

        when(discussions.rawMessage(1L, 5L, "key-a", 2L)).thenReturn(new DiscussionDao.MessageRow(2L, 10L,
                "CHIEF", 3L, "OTHER", "{}", null, null, "c", new Timestamp(1L), null));
        assertThrows(BizException.class, () -> service.adopt(1L, 5L, "key-a", 2L));

        when(discussions.rawMessage(1L, 5L, "key-a", 3L)).thenReturn(new DiscussionDao.MessageRow(3L, 10L,
                "CHIEF", 3L, DiscussionChiefService.KIND_PROPOSAL, "not-json", null, null, "c",
                new Timestamp(1L), null));
        assertThrows(BizException.class, () -> service.adopt(1L, 5L, "key-a", 3L));
    }

    @Test
    void adoptRejectsEmptyLegacyProposalWithoutAuthenticOrigin() {
        when(discussions.requireWritable(1L, 5L, "key-a")).thenReturn(discussion());
        when(readiness.inspect(1L)).thenReturn(new ChiefReadinessService.Readiness(true, 3L, 4L, null));
        when(discussions.rawMessage(1L, 5L, "key-a", 4L)).thenReturn(new DiscussionDao.MessageRow(4L, 10L,
                "CHIEF", 3L, DiscussionChiefService.KIND_PROPOSAL, "{\"title\":null,\"contentMd\":null}",
                null, null, "c", new Timestamp(1L), null));

        assertThrows(BizException.class, () -> service.adopt(1L, 5L, "key-a", 4L));
        verifyNoInteractions(workitems);
    }

    @Test
    void existingConversationIsReusedAndMissingConversationBlocks() {
        stubChiefReply("总结");
        when(conversations.findLatestByBizRef(1L, DiscussionChiefService.CHANNEL,
                DiscussionChiefService.BIZ_REF_TYPE, 100L, 3L)).thenReturn(conversation());
        when(discussions.appendChiefMessage(anyLong(), anyLong(), anyLong(), anyString(), anyString(), anyLong(), anyString(), anyString()))
                .thenReturn(new DiscussionService.MessageView(1L, "CHIEF", 3L, "CHIEF_SUMMARY", "总结",
                        null, null, "c", 1L, false));
        service.ask(1L, 5L, "key-a", "SUMMARY");
        verify(conversations, never()).insert(any());

        when(conversations.findLatestByBizRef(1L, DiscussionChiefService.CHANNEL,
                DiscussionChiefService.BIZ_REF_TYPE, 100L, 3L)).thenReturn(null, (AgentConversationDO) null);
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "SUMMARY"));
    }

    @Test
    void failedAndNonMatchingTurnsAreHandled() {
        stubChiefReply("总结");
        AgentConversationTurnDO failed = new AgentConversationTurnDO();
        failed.setId(7L);
        failed.setStatus("FAILED");
        when(turns.findByExternalMsgId(eq(1L), anyString())).thenReturn(failed);
        var failure = assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "SUMMARY"));
        assertEquals("discussion.error.chief_failed", failure.getMessageKey());

        AgentConversationTurnDO inbound = new AgentConversationTurnDO();
        inbound.setId(7L);
        inbound.setStatus("PROCESSING");
        AgentConversationTurnDO skipped = new AgentConversationTurnDO();
        skipped.setDirection("IN");
        AgentConversationTurnDO match = new AgentConversationTurnDO();
        match.setDirection("OUT");
        match.setStatus("SUCCESS");
        match.setSourceInboundTurnId(7L);
        match.setContent("总结");
        when(turns.findByExternalMsgId(eq(1L), anyString())).thenReturn(inbound);
        when(turns.listTurnsByConversation(1L, 100L)).thenReturn(List.of(skipped, match));
        when(discussions.appendChiefMessage(anyLong(), anyLong(), anyLong(), anyString(), anyString(), anyLong(), anyString(), anyString()))
                .thenReturn(new DiscussionService.MessageView(1L, "CHIEF", 3L, "CHIEF_SUMMARY", "总结",
                        null, null, "c", 1L, false));

        assertNotNull(service.ask(1L, 5L, "key-a", "SUMMARY").get("message"));
    }

    @Test
    void turnThatOutlivesTheRequestIsPublishedInTheBackground() {
        stubChiefReply("unused");
        AgentConversationTurnDO inbound = new AgentConversationTurnDO();
        inbound.setId(7L);
        inbound.setStatus("PROCESSING");
        when(turns.findByExternalMsgId(eq(1L), anyString())).thenReturn(inbound);
        when(turns.listTurnsByConversation(1L, 100L)).thenReturn(List.of());
        var fastService = fastService(60_000L);

        Map<String, Object> pending = fastService.ask(1L, 5L, "key-a", "SUMMARY");

        assertEquals(true, pending.get("pending"));
        assertTrue(((String) pending.get("requestId")).startsWith("discussion-chief:100:"));
        verify(discussions, never()).appendChiefMessage(anyLong(), anyLong(), anyLong(), anyString(), anyString(),
                anyLong(), anyString(), anyString());

        AgentConversationTurnDO outbound = new AgentConversationTurnDO();
        outbound.setDirection("OUT");
        outbound.setStatus("SUCCESS");
        outbound.setSourceInboundTurnId(7L);
        outbound.setContent("迟到的结论");
        when(turns.listTurnsByConversation(1L, 100L)).thenReturn(List.of(outbound));
        var message = new DiscussionService.MessageView(55L, "CHIEF", 3L, "CHIEF_SUMMARY", "迟到的结论",
                null, null, "chief-x", 1L, false);
        when(discussions.appendChiefMessage(eq(1L), eq(100L), eq(3L), eq(DiscussionChiefService.KIND_SUMMARY),
                eq("迟到的结论"), eq(1L), anyString(), anyString())).thenReturn(message);

        fastService.completePendingReplies();
        fastService.completePendingReplies();

        verify(discussions, times(1)).appendChiefMessage(eq(1L), eq(100L), eq(3L),
                eq(DiscussionChiefService.KIND_SUMMARY), eq("迟到的结论"), eq(1L), anyString(), anyString());
    }

    @Test
    void failedPendingPublicationIsRetriedWithoutLosingTheReply() {
        stubChiefReply("unused");
        AgentConversationTurnDO inbound = new AgentConversationTurnDO();
        inbound.setId(7L);
        inbound.setStatus("PROCESSING");
        when(turns.findByExternalMsgId(eq(1L), anyString())).thenReturn(inbound);
        when(turns.listTurnsByConversation(1L, 100L)).thenReturn(List.of());
        var fastService = fastService(60_000L);
        assertEquals(true, fastService.ask(1L, 5L, "key-a", "SUMMARY").get("pending"));

        AgentConversationTurnDO outbound = new AgentConversationTurnDO();
        outbound.setDirection("OUT");
        outbound.setStatus("SUCCESS");
        outbound.setSourceInboundTurnId(7L);
        outbound.setContent("迟到的结论");
        when(turns.listTurnsByConversation(1L, 100L)).thenReturn(List.of(outbound));
        var message = new DiscussionService.MessageView(55L, "CHIEF", 3L, "CHIEF_SUMMARY", "迟到的结论",
                null, null, "chief-x", 1L, false);
        when(discussions.appendChiefMessage(eq(1L), eq(100L), eq(3L), eq(DiscussionChiefService.KIND_SUMMARY),
                eq("迟到的结论"), eq(1L), anyString(), anyString()))
                .thenThrow(new IllegalStateException("transient")).thenReturn(message);

        fastService.completePendingReplies();
        fastService.completePendingReplies();

        verify(discussions, times(2)).appendChiefMessage(eq(1L), eq(100L), eq(3L),
                eq(DiscussionChiefService.KIND_SUMMARY), eq("迟到的结论"), eq(1L), anyString(), anyString());
    }

    @Test
    void expiredPendingReplyIsDiscarded() throws InterruptedException {
        stubChiefReply("迟到的结论");
        when(turns.listTurnsByConversation(1L, 100L)).thenReturn(List.of());
        var fastService = fastService(20L);
        assertEquals(true, fastService.ask(1L, 5L, "key-a", "SUMMARY").get("pending"));

        Thread.sleep(30L);
        AgentConversationTurnDO outbound = new AgentConversationTurnDO();
        outbound.setDirection("OUT");
        outbound.setStatus("SUCCESS");
        outbound.setSourceInboundTurnId(7L);
        outbound.setContent("迟到的结论");
        when(turns.listTurnsByConversation(1L, 100L)).thenReturn(List.of(outbound));
        fastService.completePendingReplies();

        verify(discussions, never()).appendChiefMessage(anyLong(), anyLong(), anyLong(), anyString(), anyString(),
                anyLong(), anyString(), anyString());
    }

    private DiscussionChiefService fastService(long pendingReplyTimeoutMillis) {
        return new DiscussionChiefService(discussions, workitems, readiness, agentDao, conversations, turns,
                conversationService, executorRouter, domainGuard, transactions, branding,
                new DiscussionSpec(clarifications, documents), files, 1L, 20L, pendingReplyTimeoutMillis);
    }

    @Test
    void missingAgentOnlineVersionBlocksChiefTask() {
        when(discussions.requireWritable(1L, 5L, "key-a")).thenReturn(discussion());
        when(readiness.requireReady(1L)).thenReturn(new ChiefReadinessService.Readiness(true, null, null, null));
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "SUMMARY"));

        when(readiness.requireReady(1L)).thenReturn(new ChiefReadinessService.Readiness(true, 3L, 4L, null));
        when(agentDao.findById(3L)).thenReturn(null);
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "SUMMARY"));

        AgentDO offline = new AgentDO();
        offline.setId(3L);
        when(agentDao.findById(3L)).thenReturn(offline);
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "SUMMARY"));
    }

    @Test
    void missingWorkitemContextRejectsGeneration() {
        stubChiefReply("总结");
        when(discussions.workitemState(1L, 100L)).thenReturn(null);
        when(discussions.messages(1L, 5L, "key-a", null, 30)).thenReturn(List.of(
                new DiscussionService.MessageView(1L, "HUMAN", 5L, "TEXT", "hi", null, null, "c1", 1L, false),
                new DiscussionService.MessageView(2L, "HUMAN", 5L, "TEXT", "revoked", null, null, "c2", 1L, true),
                new DiscussionService.MessageView(3L, "SYSTEM", 0L, "SYSTEM", null, null, null, "c3", 1L, false)));
        when(discussions.appendChiefMessage(anyLong(), anyLong(), anyLong(), anyString(), anyString(), anyLong(), anyString(), anyString()))
                .thenReturn(new DiscussionService.MessageView(4L, "CHIEF", 3L, "CHIEF_SUMMARY", "总结",
                        null, null, "c4", 1L, false));

        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "SUMMARY"));
    }

    @Test
    void malformedProposalIsARecoverableBusinessErrorAndIsNotPublished() {
        stubChiefReply("{\"title\":\"Review\",\"contentMd\":\"Use \"test\" here\"}");
        var failure = assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "PROPOSE"));
        assertEquals("discussion.error.proposal_invalid", failure.getMessageKey());
        assertInstanceOf(com.aliyun.autowonder.json.JSONException.class, failure.getCause());
        verify(discussions, never()).appendChiefMessage(anyLong(), anyLong(), anyLong(), anyString(), anyString(),
                anyLong(), anyString(), anyString());
    }

    @Test
    void emptyProposalPayloadIsRejected() {
        stubChiefReply("null");
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "PROPOSE"));
    }

    @Test
    void proposalTitleCannotExceedTheWorkitemColumnLimit() {
        stubChiefReply("{\"title\":\"" + "x".repeat(257) + "\",\"contentMd\":\"body\"}");
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "PROPOSE"));
        verify(discussions, never()).appendChiefMessage(anyLong(), anyLong(), anyLong(), anyString(), anyString(),
                anyLong(), anyString(), anyString());
    }

    @Test
    void unsupportedActionAndUnreadyChiefAreRejected() {
        when(discussions.requireWritable(1L, 5L, "key-a")).thenReturn(discussion());
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "DANCE"));

        when(readiness.requireReady(1L)).thenThrow(new BizException(
                com.aliyun.autowonder.common.error.ErrorCode.CONFLICT));
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "SUMMARY"));
    }

    @Test
    void adoptRejectsForgedOrStaleProposalOrigins() {
        when(discussions.requireWritable(1L, 5L, "key-a")).thenReturn(discussion());
        DiscussionDao.WorkitemState current = new DiscussionDao.WorkitemState(100L, "t", "c",
                "IN_PROGRESS", "doing", "进行中", 3L, 7L, 7L);
        when(discussions.lockWorkitemForChief(1L, 100L)).thenReturn(current);
        String hash = DiscussionService.contentHash(current);
        List<DiscussionDao.MessageRow> rejected = List.of(
                proposal("HUMAN", 3L, 1L, hash, "discussion-chief:100:request"),
                proposal("CHIEF", 4L, 1L, hash, "discussion-chief:100:request"),
                proposal("CHIEF", 3L, 0L, hash, "discussion-chief:100:request"),
                proposal("CHIEF", 3L, 1L, "0".repeat(64), "discussion-chief:100:request"),
                proposal("CHIEF", 3L, 1L, hash, null));
        for (DiscussionDao.MessageRow row : rejected) {
            when(discussions.rawMessage(1L, 5L, "key-a", 56L)).thenReturn(row);
            assertThrows(BizException.class, () -> service.adopt(1L, 5L, "key-a", 56L));
        }
        verifyNoInteractions(workitems);
    }

    @Test
    void discussionParticipationCannotBypassReadOnlyWorkitemDomain() {
        doThrow(new WorkspaceDomainReadOnlyException(WorkspaceDomain.WORKITEM, "adopt", "access.action.adopt_discussion_proposal"))
                .when(domainGuard).requireWritableDomains(eq(1L), eq(5L), anyString(),
                        eq("access.action.adopt_discussion_proposal"), eq(WorkspaceDomain.WORKITEM));
        assertThrows(WorkspaceDomainReadOnlyException.class, () -> service.adopt(1L, 5L, "key-a", 56L));
        verifyNoInteractions(workitems, discussions);
    }

    @Test
    void onlyAHumanWithTheSameUserIdIsTheAsker() {
        WorkitemVO detail = new WorkitemVO();
        detail.setAssigneeType("HUMAN");
        detail.setAssigneeRef(5L);
        assertTrue(DiscussionChiefService.isAskerAssigned(detail, 5L));
        assertFalse(DiscussionChiefService.isAskerAssigned(detail, 7L));
        detail.setAssigneeType("AGENT");
        assertFalse(DiscussionChiefService.isAskerAssigned(detail, 5L));
        detail.setAssigneeType("EXTERNAL");
        assertFalse(DiscussionChiefService.isAskerAssigned(detail, 5L));
    }

    @Test
    void directReplyUsesExactQuestionAfterSummaryAndDoesNotSummarizeLatestChat() {
        String answer = "我不能直接派发数字人。";
        String question = "@Chief 你能派发数字人吗？";
        stubChiefReply(answer);
        WorkitemVO detail = new WorkitemVO();
        detail.setAssigneeType("HUMAN");
        detail.setAssigneeRef(7L);
        detail.setAssigneeName("测试指派人");
        detail.setStatusName("开发中");
        detail.setStatusCategory("PENDING_DECISION");
        detail.setExecutionStatus("SUCCEEDED");
        when(workitems.get(100L)).thenReturn(detail);
        String hash = DiscussionService.contentHash(discussions.workitemState(1L, 100L));
        String request = "discussion-chief:100:message:20:REPLY";
        when(discussions.rawMessage(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionDao.MessageRow(
                20L, 10L, "HUMAN", 5L, "TEXT", question, null, null, "m20", new Timestamp(1), null,
                1L, null, "REPLY", null, hash));
        when(discussions.message(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionService.MessageView(
                20L, "HUMAN", 5L, "TEXT", question, null, null, "m20", 1L, false,
                List.of(new DiscussionService.Mention("CHIEF", 3L)), "REPLY"));
        when(discussions.messages(1L, 5L, "key-a", 20L, 8)).thenReturn(List.of(
                new DiscussionService.MessageView(19, "CHIEF", 3, "CHIEF_SUMMARY", "old report", null, null, "a", 1L, false),
                new DiscussionService.MessageView(18, "HUMAN", 5, "TEXT", "revoked question", null, null, "b", 1L, true),
                new DiscussionService.MessageView(17, "HUMAN", 5, "TEXT", "prior context", null, null, "c", 1L, false)));
        var saved = new DiscussionService.MessageView(21, "CHIEF", 3, "CHIEF_REPLY", answer, 20L, null, "d", 1L, false);
        when(discussions.appendChiefMessage(1L, 100L, 3L, "CHIEF_REPLY", answer, 1L, hash, request, 20L)).thenReturn(saved);
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "REPLY"));
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "SUMMARY", 20L));
        assertSame(saved, service.ask(1L, 5L, "key-a", null, 20L).get("message"));
        verify(conversationService).submitTurn(eq(1L), eq(3L), eq(DiscussionChiefService.CHANNEL), any(),
                argThat(prompt -> prompt.contains("https://work.example/workitems/100?workspaceId=1")
                        && prompt.contains("一到三句") && prompt.contains(question)
                        && prompt.contains("\"askerUserId\":5") && prompt.contains("\"askerIsAssignee\":false")
                        && prompt.contains("\"assigneeName\":\"测试指派人\"") && prompt.contains("\"latestExecutionStatus\":\"SUCCEEDED\"")
                        && prompt.contains("\"statusCategory\":\"PENDING_DECISION\"")
                        && prompt.contains("prior context") && !prompt.contains("old report")
                        && !prompt.contains("revoked question") && !prompt.contains("总结关键结论")),
                eq(request), anyString(), eq(5L));
        verify(discussions, never()).messages(1L, 5L, "key-a", null, 30);
        verify(workitems, only()).get(100L);
    }

    @Test
    void oldTabSummaryDefaultAnswersTheOriginalQuestionAndKeepsTheOriginalRetryKey() {
        String answer = "I can see the local workitem, not the original thread.";
        String question = "@Chief Can you see Aone comments and another agent's skills?";
        stubChiefReply(answer);
        when(workitems.get(100L)).thenReturn(new WorkitemVO());
        String hash = DiscussionService.contentHash(discussions.workitemState(1L, 100L));
        String request = "discussion-chief:100:message:20:SUMMARY";
        when(discussions.rawMessage(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionDao.MessageRow(
                20L, 10L, "HUMAN", 5L, "TEXT", question, null, null, "m20", new Timestamp(1), null,
                1L, null, "SUMMARY", null, hash));
        when(discussions.message(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionService.MessageView(
                20L, "HUMAN", 5L, "TEXT", question, null, null, "m20", 1L, false,
                List.of(new DiscussionService.Mention("CHIEF", 3L)), "SUMMARY"));
        var saved = new DiscussionService.MessageView(21, "CHIEF", 3, "CHIEF_REPLY", answer, 20L, null, "d", 1L, false);
        when(discussions.appendChiefMessage(1L, 100L, 3L, "CHIEF_REPLY", answer, 1L, hash, request, 20L)).thenReturn(saved);
        assertSame(saved, service.ask(1L, 5L, "key-a", "SUMMARY", 20L).get("message"));
        verify(conversationService).submitTurn(eq(1L), eq(3L), eq(DiscussionChiefService.CHANNEL), any(),
                argThat(prompt -> prompt.contains(question) && prompt.contains("逐一答清")
                        && prompt.contains("未自动读取 Aone 原单或评论") && prompt.contains("能查看配置不表示可以调用")
                        && !prompt.contains("总结关键结论")), eq(request), anyString(), eq(5L));
        when(discussions.chiefResult(10L, request)).thenReturn(saved);
        assertSame(saved, service.ask(1L, 5L, "key-a", "SUMMARY", 20L, true).get("message"));
        verifyNoMoreInteractions(conversationService);
    }

    private void stubFileQuestion(String text) {
        String hash = DiscussionService.contentHash(discussions.workitemState(1L, 100L));
        when(discussions.rawMessage(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionDao.MessageRow(
                20L, 10L, "HUMAN", 5L, "TEXT", text, null, null, "m20", new Timestamp(1), null,
                1L, null, "REPLY", null, hash));
        when(discussions.message(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionService.MessageView(
                20L, "HUMAN", 5L, "TEXT", text, null, null, "m20", 1L, false,
                List.of(new DiscussionService.Mention("CHIEF", 3L)), "REPLY"));
        when(workitems.get(100L)).thenReturn(new WorkitemVO());
        when(discussions.appendChiefMessage(eq(1L), eq(100L), eq(3L), eq("CHIEF_REPLY"), anyString(),
                eq(1L), anyString(), anyString(), eq(20L))).thenReturn(new DiscussionService.MessageView(
                        21L, "CHIEF", 3L, "CHIEF_REPLY", "result", 20L, null, "c", 1L, false));
    }

    @Test void chiefPublishesOnlyTheExplicitlySelectedFileWithoutCallingTheModel() {
        stubChiefReply("unused");
        stubFileQuestion("@Chief /sync #file:41");
        when(files.list(1L, 5L, "key-a")).thenReturn(List.of(
                new DiscussionFiles.File(41L, "spec.md", 12L, true, 30L, false)));
        when(files.publish(1L, 5L, "key-a", 41L, 30L)).thenReturn("spec.md");
        service.ask(1L, 5L, "key-a", "REPLY", 20L);
        verify(files).publish(1L, 5L, "key-a", 41L, 30L);
        verifyNoInteractions(conversationService);
    }

    @Test void chiefDraftIsStoredWithTheReplyAndDoesNotPublishToTheWorkitem() {
        stubChiefReply("{\"discussionFile\":{\"name\":\"spec.md\",\"markdown\":\"# 首页\"}}");
        stubFileQuestion("@Chief 新建一份 spec");
        var attached = new DiscussionService.MessageView(21L, "CHIEF", 3L, "CHIEF_REPLY",
                "saved", 20L, "[41]", "c", 1L, false);
        when(files.attach(eq(discussion()), eq(5L), any(), eq("spec.md"), eq("# 首页"), isNull())).thenReturn(attached);
        assertSame(attached, service.ask(1L, 5L, "key-a", "REPLY", 20L).get("message"));
        verify(files, never()).publish(anyLong(), anyLong(), anyString(), anyLong(), any());
    }

    @Test
    void mentionedChiefRetryReturnsSameResultWithoutAnotherModelTurn() {
        stubChiefReply("summary");
        String hash = DiscussionService.contentHash(discussions.workitemState(1L, 100L));
        when(discussions.rawMessage(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionDao.MessageRow(
                20L, 10L, "HUMAN", 5L, "TEXT", "summarize", null, null, "m20", new Timestamp(1), null,
                1L, "[{\"type\":\"CHIEF\",\"id\":3}]", "SUMMARY", null, hash));
        when(discussions.message(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionService.MessageView(
                20L, "HUMAN", 5L, "TEXT", "summarize", null, null, "m20", 1L, false,
                List.of(new DiscussionService.Mention("CHIEF", 3L)), "SUMMARY"));
        DiscussionService.MessageView saved = new DiscussionService.MessageView(
                21L, "CHIEF", 3L, "CHIEF_SUMMARY", "summary", null, null, "chief-21", 1L, false);
        when(discussions.chiefResult(10L, "discussion-chief:100:message:20:SUMMARY")).thenReturn(saved);

        assertSame(saved, service.ask(1L, 5L, "key-a", "SUMMARY", 20L).get("message"));
        verifyNoInteractions(conversationService);
    }

    @Test
    void oldMentionCannotGenerateAgainstChangedWorkitem() {
        stubChiefReply("summary");
        when(discussions.rawMessage(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionDao.MessageRow(
                20L, 10L, "HUMAN", 5L, "TEXT", "summarize", null, null, "m20", new Timestamp(1), null,
                1L, "[{\"type\":\"CHIEF\",\"id\":3}]", "SUMMARY", null, "0".repeat(64)));
        when(discussions.message(1L, 5L, "key-a", 20L)).thenReturn(new DiscussionService.MessageView(
                20L, "HUMAN", 5L, "TEXT", "summarize", null, null, "m20", 1L, false,
                List.of(new DiscussionService.Mention("CHIEF", 3L)), "SUMMARY"));
        assertThrows(BizException.class, () -> service.ask(1L, 5L, "key-a", "SUMMARY", 20L));
        verifyNoInteractions(conversationService);
    }

    private static DiscussionDao.MessageRow proposal(String senderType, long senderId, long lifecycle,
            String hash, String requestId) {
        return new DiscussionDao.MessageRow(56L, 10L, senderType, senderId, "CHIEF_PROPOSAL",
                "{\"title\":\"new\",\"contentMd\":\"scope\"}", null, null, "chief-56", new Timestamp(1), null,
                lifecycle, null, null, requestId, hash);
    }
}
