package com.aliyun.autowonder.workitem;

import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.common.error.KeyedIllegalArgumentException;
import com.aliyun.autowonder.common.result.PageResult;
import com.aliyun.autowonder.agent.AgentDO;
import com.aliyun.autowonder.aiusage.AgentConversationUsageDO;
import com.aliyun.autowonder.aiusage.AgentConversationUsageService;
import com.aliyun.autowonder.aiusage.DispatchAiUsageDO;
import com.aliyun.autowonder.aiusage.DispatchAiUsageDao;
import com.aliyun.autowonder.dispatch.AgentSdlcResolver;
import com.aliyun.autowonder.dispatch.DispatchDO;
import com.aliyun.autowonder.dispatch.DispatchDao;
import com.aliyun.autowonder.dispatch.DispatchRuntimeEventDO;
import com.aliyun.autowonder.dispatch.DispatchRuntimeEventDao;
import com.aliyun.autowonder.dispatch.DispatchStatus;
import com.aliyun.autowonder.dispatch.ExecutionAvailabilityService;
import com.aliyun.autowonder.dispatch.WorkitemAssignedEvent;
import com.aliyun.autowonder.executor.ExecutorDO;
import com.aliyun.autowonder.executor.ExecutorDao;
import com.aliyun.autowonder.guidance.GuidanceDao;
import com.aliyun.autowonder.guidance.GuidanceDO;
import com.aliyun.autowonder.integration.common.ExternalWorkitemLinkDO;
import com.aliyun.autowonder.integration.common.ExternalWorkitemLinkDao;
import com.aliyun.autowonder.integration.ExternalWorkitemViewService;
import com.aliyun.autowonder.im.notification.WorkitemHumanAssignedEvent;
import com.aliyun.autowonder.sdlc.SdlcDO;
import com.aliyun.autowonder.sdlc.SdlcStepDO;
import com.aliyun.autowonder.sdlc.SdlcStepDao;
import com.aliyun.autowonder.squad.SquadDO;
import com.aliyun.autowonder.squad.SquadDao;
import com.aliyun.autowonder.squad.SquadMemberDO;
import com.aliyun.autowonder.squad.SquadMemberDao;
import com.aliyun.autowonder.squad.SquadNameResolver;
import com.aliyun.autowonder.statemachine.StatusNodeDO;
import com.aliyun.autowonder.statemachine.StatusNodeDao;
import com.aliyun.autowonder.statemachine.StatusTemplateDO;
import com.aliyun.autowonder.statemachine.StatusTemplateDao;
import com.aliyun.autowonder.statemachine.StatusTransitionDao;
import com.aliyun.autowonder.user.UserDO;
import com.aliyun.autowonder.user.UserDao;
import com.aliyun.autowonder.workspace.WorkspaceMemberDO;
import com.aliyun.autowonder.workspace.WorkspaceMemberDao;
import com.aliyun.autowonder.websocket.PresenceManager;
import com.aliyun.autowonder.workspace.WorkspaceMemberDao;
import com.aliyun.autowonder.workitem.dto.AgentDeliveryProgressVO;
import com.aliyun.autowonder.workitem.dto.CreateWorkitemRequest;
import com.aliyun.autowonder.workitem.dto.DeliveryProgressVO;
import com.aliyun.autowonder.workitem.dto.DeliveryStepVO;
import com.aliyun.autowonder.workitem.dto.DispatchAttemptVO;
import com.aliyun.autowonder.workitem.dto.ParticipantVO;
import com.aliyun.autowonder.workitem.dto.WorkitemVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkitemServiceTest {

    WorkitemDao workitemDao;
    WorkitemCommentDao commentDao;
    WorkitemCommentMentionDao commentMentionDao;
    WorkitemEventDao eventDao;
    StatusTemplateDao templateDao;
    StatusNodeDao nodeDao;
    StatusTransitionDao transitionDao;
    SdlcStepDao sdlcStepDao;
    com.aliyun.autowonder.sdlc.SdlcDao sdlcDao;
    DispatchDao dispatchDao;
    DispatchRuntimeEventDao runtimeEventDao;
    com.aliyun.autowonder.agent.AgentDao agentDao;
    UserDao userDao;
    WorkspaceMemberDao workspaceMemberDao;
    GuidanceDao guidanceDao;
    AgentSdlcResolver sdlcResolver;
    SquadMemberDao squadMemberDao;
    SquadDao squadDao;
    ExecutorDao executorDao;
    PresenceManager presenceManager;
    ExternalWorkitemLinkDao externalWorkitemLinkDao;
    ApplicationEventPublisher eventPublisher;
    WorkitemServiceRestartHandler restartHandler;
    WorkitemService service;

    @BeforeEach
    void setUp() {
        workitemDao = mock(WorkitemDao.class);
        commentDao = mock(WorkitemCommentDao.class);
        commentMentionDao = mock(WorkitemCommentMentionDao.class);
        eventDao = mock(WorkitemEventDao.class);
        templateDao = mock(StatusTemplateDao.class);
        nodeDao = mock(StatusNodeDao.class);
        transitionDao = mock(StatusTransitionDao.class);
        sdlcStepDao = mock(SdlcStepDao.class);
        dispatchDao = mock(DispatchDao.class);
        runtimeEventDao = mock(DispatchRuntimeEventDao.class);
        agentDao = mock(com.aliyun.autowonder.agent.AgentDao.class);
        userDao = mock(UserDao.class);
        workspaceMemberDao = mock(WorkspaceMemberDao.class);
        guidanceDao = mock(GuidanceDao.class);
        sdlcResolver = mock(AgentSdlcResolver.class);
        squadMemberDao = mock(SquadMemberDao.class);
        squadDao = mock(SquadDao.class);
        executorDao = mock(ExecutorDao.class);
        presenceManager = mock(PresenceManager.class);
        externalWorkitemLinkDao = mock(ExternalWorkitemLinkDao.class);
        sdlcDao = mock(com.aliyun.autowonder.sdlc.SdlcDao.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        restartHandler = mock(WorkitemServiceRestartHandler.class);
        service = new WorkitemService(workitemDao, commentDao, commentMentionDao, eventDao,
                templateDao, nodeDao, transitionDao,
                sdlcDao, sdlcStepDao,
                dispatchDao, runtimeEventDao, agentDao,
                sdlcResolver,
                squadMemberDao,
                executorDao,
                userDao,
                workspaceMemberDao,
                guidanceDao,
                presenceManager,
                externalWorkitemLinkDao,
                eventPublisher);
        service.bindRestartHandler(restartHandler);
        service.setSquadNameResolver(new SquadNameResolver(squadDao, squadMemberDao));
        // SDLC-bound fixtures restart from the SDLC entry (300031 = the fixture's first step).
        SdlcStepDO entry = new SdlcStepDO();
        entry.setId(300031L);
        when(sdlcResolver.firstStep(100L, 30003L)).thenReturn(entry);
        for (long agentId : new long[]{40013L, 40014L, 41L}) {
            AgentDO target = new AgentDO(); target.setId(agentId); target.setTenantId(100L);
            when(agentDao.findById(agentId)).thenReturn(target);
            when(sdlcResolver.resolveSdlcId(100L, agentId)).thenReturn(30003L);
        }
    }

    private StatusTemplateDO template(long id) {
        StatusTemplateDO t = new StatusTemplateDO();
        t.setId(id);
        t.setWorkType("REQ");
        return t;
    }

    private StatusNodeDO node(long id, String code) {
        StatusNodeDO n = new StatusNodeDO();
        n.setId(id);
        n.setCode(code);
        n.setCategory("INIT");
        return n;
    }

    private UserDO human(long id, String nickname, String username) {
        UserDO u = new UserDO();
        u.setId(id);
        u.setNickname(nickname);
        u.setUsername(username);
        return u;
    }

    private void stubProgressEvents(List<DispatchRuntimeEventDO> events) {
        doAnswer(invocation -> {
            org.apache.ibatis.session.ResultHandler<DispatchRuntimeEventDO> handler = invocation.getArgument(3);
            var context = new org.apache.ibatis.executor.result.DefaultResultContext<DispatchRuntimeEventDO>();
            for (DispatchRuntimeEventDO event : events) {
                context.nextResultObject(event);
                handler.handleResult(context);
            }
            return null;
        }).when(runtimeEventDao).streamForProgress(eq(7L), eq(100L), anyList(), any());
    }

    @Test
    void production_constructor_is_explicitly_marked_for_spring_injection() {
        boolean foundAutowiredProductionConstructor = false;
        for (java.lang.reflect.Constructor<?> constructor : WorkitemService.class.getDeclaredConstructors()) {
            for (Class<?> parameterType : constructor.getParameterTypes()) {
                if (parameterType.equals(WorkitemCommentMentionDao.class)
                        && constructor.isAnnotationPresent(org.springframework.beans.factory.annotation.Autowired.class)) {
                    foundAutowiredProductionConstructor = true;
                }
            }
        }

        assertTrue(foundAutowiredProductionConstructor);
    }

    @Test
    void create_binds_default_template_and_init_node_and_writes_event() {
        when(templateDao.findDefaultByType("REQ")).thenReturn(template(200L));
        when(nodeDao.findInitNode(200L)).thenReturn(node(300L, "new"));
        UserDO user = new UserDO();
        user.setId(7L);
        user.setNickname("张三");
        user.setUsername("zhangsan");
        when(userDao.findByIdIncludingDeleted(7L)).thenReturn(user);
        doAnswer(inv -> { inv.<WorkitemDO>getArgument(0).setId(10001L); return null; })
                .when(workitemDao).insert(any());
        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("登录需求");
        req.setContentMd("正文");

        WorkitemVO vo = service.create(req, 100L, 7L);

        assertNotNull(vo.getId());
        assertEquals(200L, vo.getTemplateId());
        assertEquals(300L, vo.getStatusNodeId());
        assertEquals("HUMAN", vo.getAssigneeType());
        assertEquals("张三", vo.getCreatorName());
        assertEquals("张三(7)", vo.getCreatorDisplayName());
        assertEquals("张三(7)", vo.getAssigneeDisplayName());
        assertEquals(Integer.valueOf(0), vo.getVersion());
        verify(workitemDao).insert(argThat((WorkitemDO w) ->
                w.getTenantId() == 100L && "REQ".equals(w.getWorkType())
                        && w.getTemplateId() == 200L && w.getStatusNodeId() == 300L
                        && "HUMAN".equals(w.getAssigneeType()) && w.getAssigneeRef() == 7L));
        verify(eventDao).insert(argThat((WorkitemEventDO e) -> "CREATE".equals(e.getEventType())));
    }

    @Test
    void create_invalid_work_type_throws() {
        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("EPIC");
        req.setTitle("x");
        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 7L));
        assertEquals("13001", ex.getCode());
    }

    @Test
    void create_missing_template_throws() {
        when(templateDao.findDefaultByType("REQ")).thenReturn(null);
        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("x");
        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 7L));
        assertEquals("13002", ex.getCode());
    }

    @Test
    void create_with_explicit_human_assignee_delegates_to_assign() {
        when(templateDao.findDefaultByType("REQ")).thenReturn(template(200L));
        when(nodeDao.findInitNode(200L)).thenReturn(node(300L, "new"));
        when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L, "张三", "zhangsan"));
        when(userDao.findByIdIncludingDeleted(99L)).thenReturn(human(99L, "李四", "lisi"));
        doAnswer(inv -> { inv.<WorkitemDO>getArgument(0).setId(10001L); return null; })
                .when(workitemDao).insert(any());
        WorkitemDO inserted = new WorkitemDO();
        inserted.setId(10001L);
        inserted.setTenantId(100L);
        inserted.setVersion(0);
        inserted.setAssigneeType("HUMAN");
        inserted.setAssigneeRef(7L);
        inserted.setCreatorId(7L);
        inserted.setStatusNodeId(300L);
        WorkitemDO reloaded = new WorkitemDO();
        reloaded.setId(10001L);
        reloaded.setTenantId(100L);
        reloaded.setVersion(1);
        reloaded.setAssigneeType("HUMAN");
        reloaded.setAssigneeRef(99L);
        reloaded.setCreatorId(7L);
        reloaded.setStatusNodeId(300L);
        when(workitemDao.findById(10001L)).thenReturn(inserted, reloaded);
        when(workitemDao.updateAssignee(eq(10001L), eq(100L), eq("HUMAN"), eq(99L), anyInt(), eq(7L)))
                .thenReturn(1);

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("指派给李四");
        req.setAssigneeType("HUMAN");
        req.setAssigneeRef(99L);

        WorkitemVO vo = service.create(req, 100L, 7L);

        assertEquals("HUMAN", vo.getAssigneeType());
        assertEquals(Long.valueOf(99L), vo.getAssigneeRef());
        InOrder order = inOrder(workitemDao, eventDao);
        order.verify(workitemDao).insert(argThat((WorkitemDO w) ->
                "HUMAN".equals(w.getAssigneeType()) && w.getAssigneeRef() == 7L));
        order.verify(eventDao).insert(argThat((WorkitemEventDO e) -> "CREATE".equals(e.getEventType())));
        order.verify(workitemDao).updateAssignee(10001L, 100L, "HUMAN", 99L, 0, 7L);
        order.verify(eventDao).insert(argThat((WorkitemEventDO e) -> "ASSIGN".equals(e.getEventType())
                && "7".equals(e.getFromVal()) && "99".equals(e.getToVal())));
    }

    @Test
    void create_with_explicit_agent_assignee_binds_sdlc_and_writes_assign() {
        when(templateDao.findDefaultByType("REQ")).thenReturn(template(200L));
        when(nodeDao.findInitNode(200L)).thenReturn(node(300L, "new"));
        when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L, "张三", "zhangsan"));
        AgentDO dba = new AgentDO();
        dba.setId(12L);
        dba.setTenantId(100L);
        dba.setName("DB运维数字人");
        when(agentDao.findById(12L)).thenReturn(dba);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(8L);
        sdlc.setTenantId(100L);
        sdlc.setName("DB运维流程");
        when(sdlcDao.findById(8L)).thenReturn(sdlc);
        SdlcStepDO firstStep = new SdlcStepDO();
        firstStep.setId(901L);
        when(sdlcResolver.firstStep(100L, 8L)).thenReturn(firstStep);
        doAnswer(inv -> { inv.<WorkitemDO>getArgument(0).setId(10001L); return null; })
                .when(workitemDao).insert(any());
        WorkitemDO inserted = new WorkitemDO();
        inserted.setId(10001L);
        inserted.setTenantId(100L);
        inserted.setVersion(0);
        inserted.setAssigneeType("HUMAN");
        inserted.setAssigneeRef(7L);
        inserted.setCreatorId(7L);
        inserted.setStatusNodeId(300L);
        WorkitemDO bound = new WorkitemDO();
        bound.setId(10001L);
        bound.setTenantId(100L);
        bound.setVersion(1);
        bound.setSdlcId(8L);
        bound.setCurrentStepId(901L);
        bound.setAssigneeType("AGENT");
        bound.setAssigneeRef(12L);
        bound.setCreatorId(7L);
        bound.setStatusNodeId(300L);
        when(workitemDao.findById(10001L)).thenReturn(inserted, bound);
        when(workitemDao.updateAssignee(eq(10001L), eq(100L), eq("AGENT"), eq(12L), anyInt(), eq(7L)))
                .thenReturn(1);
        when(workitemDao.updateSdlcAndStep(eq(10001L), eq(100L), eq(8L), eq(901L), anyInt(), eq(7L)))
                .thenReturn(1);

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("DB运维");
        req.setAssigneeType("AGENT");
        req.setAssigneeRef(12L);
        req.setSdlcId(8L);

        WorkitemVO vo = service.create(req, 100L, 7L);

        assertEquals("AGENT", vo.getAssigneeType());
        assertEquals(Long.valueOf(12L), vo.getAssigneeRef());
        assertEquals(Long.valueOf(8L), vo.getSdlcId());
        InOrder order = inOrder(workitemDao, eventDao);
        order.verify(workitemDao).insert(argThat((WorkitemDO w) ->
                "HUMAN".equals(w.getAssigneeType()) && w.getAssigneeRef() == 7L));
        order.verify(eventDao).insert(argThat((WorkitemEventDO e) -> "CREATE".equals(e.getEventType())));
        order.verify(workitemDao).updateAssignee(10001L, 100L, "AGENT", 12L, 0, 7L);
        order.verify(eventDao).insert(argThat((WorkitemEventDO e) -> "ASSIGN".equals(e.getEventType())
                && "7".equals(e.getFromVal()) && "12".equals(e.getToVal())));
        order.verify(workitemDao).updateSdlcAndStep(10001L, 100L, 8L, 901L, 1, 7L);
    }

    @Test
    void assign_agent_offline_is_rejected_before_any_write() {
        ExecutionAvailabilityService availability = mock(ExecutionAvailabilityService.class);
        service.setExecutionAvailabilityService(availability);
        WorkitemDO w = new WorkitemDO();
        w.setId(500L);
        w.setTenantId(100L);
        w.setWorkType("BUG");
        w.setVersion(2);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        w.setSdlcId(30003L);
        when(workitemDao.findById(500L)).thenReturn(w);
        doThrow(BizException.keyed(ErrorCode.EXECUTION_AGENT_OFFLINE, "execution.agent_offline",
                new Object[0], "offline")).when(availability)
                .requireStartable(eq(100L), eq(41L), eq(30003L));

        BizException failure = assertThrows(BizException.class,
                () -> service.assign(500L, "AGENT", 41L, null, null, 100L, 7L));

        assertEquals(ErrorCode.EXECUTION_AGENT_OFFLINE.getCode(), failure.getCode());
        verify(workitemDao, never()).updateAssignee(any(), any(), any(), any(), any(), any());
        verify(eventDao, never()).insert(any());
    }

    @Test
    void configureDeliverySavesPreparedTargetWithoutStartingOrScheduling() {
        WorkitemDO initial = assignableWorkitem();
        initial.setAssigneeType("HUMAN"); initial.setAssigneeRef(7L);
        initial.setSdlcId(null); initial.setCurrentStepId(null);
        when(workitemDao.findByIdForUpdate(500L, 100L)).thenReturn(initial);
        var flow = new SdlcDO(); flow.setId(30003L); flow.setTenantId(100L);
        when(sdlcDao.findById(30003L)).thenReturn(flow);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 41L, 3, 7L)).thenReturn(1);
        when(workitemDao.updateSdlcAndStep(500L, 100L, 30003L, null, 4, 7L)).thenReturn(1);
        when(workitemDao.updateAssignOperator(500L, 100L, 7L, 5, 7L)).thenReturn(1);
        WorkitemDO prepared = assignableWorkitem(); prepared.setCurrentStepId(null);
        prepared.setAssigneeType("AGENT"); prepared.setAssigneeRef(41L); prepared.setVersion(6);
        when(workitemDao.findById(500L)).thenReturn(prepared);
        var guard = mock(com.aliyun.autowonder.approval.ApprovalAdmissionGuard.class);
        service.setExecutionApprovalGuard(guard);

        var result = service.configureDelivery(500, 41, null, null, 100, 7);

        assertEquals(41L, result.getAssigneeRef());
        assertEquals(30003L, result.getSdlcId());
        assertNull(result.getCurrentStepId());
        assertNull(result.getScheduledStartAt());
        verify(guard).executionConfigurationChanged(100, 500);
        verify(guard, never()).requireExecutionStart(anyLong(), anyLong());
        verifyNoInteractions(eventPublisher, restartHandler);
        verify(workitemDao, never()).updateScheduledStartAt(any(), any(), any(), any(), any());
    }

    @Test
    void savingTheSamePreparedTargetDoesNotInvalidateApprovalOrBumpVersion() {
        WorkitemDO prepared = assignableWorkitem(); prepared.setCurrentStepId(null);
        prepared.setAssigneeType("AGENT"); prepared.setAssigneeRef(41L);
        when(workitemDao.findByIdForUpdate(500L, 100L)).thenReturn(prepared);
        var flow = new SdlcDO(); flow.setId(30003L); flow.setTenantId(100L);
        when(sdlcDao.findById(30003L)).thenReturn(flow);
        var guard = mock(com.aliyun.autowonder.approval.ApprovalAdmissionGuard.class);
        service.setExecutionApprovalGuard(guard);

        assertEquals(3, service.configureDelivery(500, 41, 30003L, null, 100, 7).getVersion());

        verifyNoInteractions(guard, eventPublisher, restartHandler);
        verify(workitemDao, never()).updateAssignee(any(), any(), any(), any(), any(), any());
        verify(workitemDao, never()).updateSdlcAndStep(any(), any(), any(), any(), any(), any());
        verify(workitemDao, never()).updateAssignOperator(any(), any(), any(), any(), any());
    }

    @Test
    void startingPreparedTargetBindsTheEntryWithoutRestartingOrChangingItsApprovedTarget() {
        WorkitemDO prepared = assignableWorkitem(); prepared.setCurrentStepId(null);
        prepared.setAssigneeType("AGENT"); prepared.setAssigneeRef(41L); prepared.setAssignOperatorId(7L);
        WorkitemDO started = assignableWorkitem(); started.setAssigneeType("AGENT");
        started.setAssigneeRef(41L); started.setAssignOperatorId(7L); started.setVersion(4);
        when(workitemDao.findByIdForUpdate(500L, 100L)).thenReturn(prepared);
        when(workitemDao.findById(500L)).thenReturn(started);
        when(workitemDao.updateSdlcAndStep(500L, 100L, 30003L, 300031L, 3, 7L)).thenReturn(1);
        var guard = mock(com.aliyun.autowonder.approval.ApprovalAdmissionGuard.class);
        service.setExecutionApprovalGuard(guard);

        var result = service.assign(500, "AGENT", 41L, null, null, 100, 7);

        assertEquals(300031L, result.getCurrentStepId());
        verify(guard).requireExecutionStart(100L, 500L, 41L, 30003L);
        verify(eventPublisher).publishEvent(isA(WorkitemAssignedEvent.class));
        verify(restartHandler, never()).restartAgentDelivery(anyLong(), anyLong(), anyLong(), any(), any(), any(), anyLong(), any());
        verify(workitemDao, never()).updateAssignee(any(), any(), any(), any(), any(), any());
        verify(workitemDao, never()).updateAssignOperator(any(), any(), any(), any(), any());
    }

    @Test
    void approvalRejectionDoesNotWriteAssignmentOrStartEvents() {
        WorkitemDO prepared = assignableWorkitem(); prepared.setCurrentStepId(null);
        prepared.setAssigneeType("AGENT"); prepared.setAssigneeRef(41L);
        when(workitemDao.findByIdForUpdate(500L, 100L)).thenReturn(prepared);
        var guard = mock(com.aliyun.autowonder.approval.ApprovalAdmissionGuard.class);
        service.setExecutionApprovalGuard(guard);
        var rejection = BizException.keyed(ErrorCode.CONFLICT, "approval.error.execution_blocked", new Object[0], "missing approval");
        doThrow(rejection).when(guard).requireExecutionStart(100L, 500L, 41L, 30003L);

        assertSame(rejection, assertThrows(BizException.class,
                () -> service.assign(500, "AGENT", 41L, null, null, 100, 7)));

        verifyNoInteractions(eventPublisher, eventDao);
        verify(workitemDao, never()).updateAssignee(any(), any(), any(), any(), any(), any());
        verify(workitemDao, never()).updateSdlcAndStep(any(), any(), any(), any(), any(), any());
        verify(restartHandler, never()).restartAgentDelivery(anyLong(), anyLong(), anyLong(), any(), any(), any(), anyLong(), any());
    }

    @Test
    void createWithDesignatedCreatorUsesTargetAsCreatorAndDefaultAssignee() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L))
                .thenReturn(activeMember(99L, "READ_WRITE", null));
        when(userDao.findById(99L)).thenReturn(human(99L, "李四", "lisi"));
        when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L, "张三", "zhangsan"));
        when(userDao.findByIdIncludingDeleted(99L)).thenReturn(human(99L, "李四", "lisi"));
        doAnswer(inv -> { inv.<WorkitemDO>getArgument(0).setId(10001L); return null; })
                .when(workitemDao).insert(any());

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("代创建");
        req.setCreatorId(99L);

        WorkitemVO vo = service.create(req, 100L, 7L);

        assertEquals(Long.valueOf(99L), vo.getCreatorId());
        assertEquals("李四(99)", vo.getCreatorDisplayName());
        assertEquals(Long.valueOf(99L), vo.getAssigneeRef());
        verify(workitemDao).insert(argThat((WorkitemDO w) ->
                Long.valueOf(99L).equals(w.getCreatorId())
                        && w.getAssignOperatorId() == null
                        && "HUMAN".equals(w.getAssigneeType())
                        && Long.valueOf(99L).equals(w.getAssigneeRef())));
        verify(eventDao).insert(argThat((WorkitemEventDO e) -> "CREATE".equals(e.getEventType())
                && "HUMAN".equals(e.getActorType())
                && Long.valueOf(7L).equals(e.getActorRef())));
    }

    @Test
    void createWithDesignatedCreatorAndExplicitAssigneeKeepsCreator() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L))
                .thenReturn(activeMember(99L, "READ_WRITE", null));
        when(userDao.findById(99L)).thenReturn(human(99L, "李四", "lisi"));
        when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L, "张三", "zhangsan"));
        when(userDao.findByIdIncludingDeleted(99L)).thenReturn(human(99L, "李四", "lisi"));
        when(userDao.findByIdIncludingDeleted(88L)).thenReturn(human(88L, "王五", "wangwu"));
        doAnswer(inv -> { inv.<WorkitemDO>getArgument(0).setId(10001L); return null; })
                .when(workitemDao).insert(any());
        WorkitemDO inserted = new WorkitemDO();
        inserted.setId(10001L);
        inserted.setTenantId(100L);
        inserted.setVersion(0);
        inserted.setAssigneeType("HUMAN");
        inserted.setAssigneeRef(99L);
        inserted.setCreatorId(99L);
        inserted.setStatusNodeId(300L);
        WorkitemDO reloaded = new WorkitemDO();
        reloaded.setId(10001L);
        reloaded.setTenantId(100L);
        reloaded.setVersion(1);
        reloaded.setAssigneeType("HUMAN");
        reloaded.setAssigneeRef(88L);
        reloaded.setCreatorId(99L);
        reloaded.setStatusNodeId(300L);
        when(workitemDao.findById(10001L)).thenReturn(inserted, reloaded);
        when(workitemDao.updateAssignee(eq(10001L), eq(100L), eq("HUMAN"), eq(88L), anyInt(), eq(7L)))
                .thenReturn(1);

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("代创建并指派");
        req.setCreatorId(99L);
        req.setAssigneeType("HUMAN");
        req.setAssigneeRef(88L);

        WorkitemVO vo = service.create(req, 100L, 7L);

        assertEquals(Long.valueOf(99L), vo.getCreatorId());
        assertEquals(Long.valueOf(88L), vo.getAssigneeRef());
        InOrder order = inOrder(workitemDao, eventDao);
        order.verify(workitemDao).insert(argThat((WorkitemDO w) ->
                Long.valueOf(99L).equals(w.getCreatorId())
                        && Long.valueOf(99L).equals(w.getAssigneeRef())));
        order.verify(eventDao).insert(argThat((WorkitemEventDO e) -> "CREATE".equals(e.getEventType())
                && Long.valueOf(7L).equals(e.getActorRef())));
        order.verify(workitemDao).updateAssignee(10001L, 100L, "HUMAN", 88L, 0, 7L);
    }

    @Test
    void createWithDesignatedCreatorRejectsNonOwner() {
        when(templateDao.findDefaultByType("REQ")).thenReturn(template(200L));
        when(nodeDao.findInitNode(200L)).thenReturn(node(300L, "new"));
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("越权代创建");
        req.setCreatorId(99L);

        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 8L));

        assertEquals("10403", ex.getCode());
        verify(workitemDao, never()).insert(any());
        verify(eventDao, never()).insert(any());
    }

    @Test
    void assign_agent_with_disabled_sdlc_is_rejected_before_any_write() {
        ExecutionAvailabilityService availability = mock(ExecutionAvailabilityService.class);
        service.setExecutionAvailabilityService(availability);
        WorkitemDO w = new WorkitemDO();
        w.setId(500L);
        w.setTenantId(100L);
        w.setWorkType("BUG");
        w.setVersion(2);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        w.setSdlcId(30004L);
        when(workitemDao.findById(500L)).thenReturn(w);
        doThrow(BizException.keyed(ErrorCode.EXECUTION_SDLC_DISABLED, "execution.sdlc_disabled",
                new Object[0], "disabled")).when(availability)
                .requireStartable(eq(100L), eq(41L), eq(30003L));

        BizException failure = assertThrows(BizException.class,
                () -> service.assign(500L, "AGENT", 41L, 30003L, null, 100L, 7L));

        assertEquals(ErrorCode.EXECUTION_SDLC_DISABLED.getCode(), failure.getCode());
        verify(workitemDao, never()).updateAssignee(any(), any(), any(), any(), any(), any());
        verify(eventDao, never()).insert(any());
        verify(sdlcDao, never()).findById(anyLong());
    }

    @Test
    void explicitReassignmentRestartsAtNewFlowEvenWhenOldFlowIsDisabled() {
        service.setExecutionAvailabilityService(new ExecutionAvailabilityService(agentDao, sdlcDao));
        WorkitemDO old = assignableWorkitem();
        old.setAssigneeType("HUMAN");
        old.setAssigneeRef(7L);
        SdlcDO disabled = new SdlcDO();
        disabled.setTenantId(100L);
        disabled.setStatus("DISABLED");
        when(sdlcDao.findById(30003L)).thenReturn(disabled);
        SdlcDO enabled = new SdlcDO();
        enabled.setTenantId(100L);
        enabled.setStatus("ENABLED");
        when(sdlcDao.findById(777L)).thenReturn(enabled);
        when(sdlcResolver.firstStep(100L, 777L)).thenReturn(step(901L, 777L, 1, "entry"));
        WorkitemDO rebound = assignableWorkitem();
        rebound.setAssigneeType("AGENT");
        rebound.setAssigneeRef(41L);
        rebound.setSdlcId(777L);
        rebound.setCurrentStepId(901L);
        rebound.setVersion(5);
        when(workitemDao.findById(500L)).thenReturn(old, rebound);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 41L, 3, 7L)).thenReturn(1);
        when(workitemDao.updateSdlcAndStep(500L, 100L, 777L, 901L, 4, 7L)).thenReturn(1);

        WorkitemVO assigned = service.assign(500L, "AGENT", 41L, 777L, null, 100L, 7L);

        assertEquals(777L, assigned.getSdlcId());
        verify(workitemDao).updateSdlcAndStep(500L, 100L, 777L, 901L, 4, 7L);
        verify(restartHandler).restartAgentDelivery(eq(500L), eq(100L), eq(41L), eq(901L),
                isNull(), isNull(), eq(7L), isA(AssignmentActor.class));
        verify(eventPublisher, never()).publishEvent(isA(WorkitemAssignedEvent.class));
    }

    @Test
    void assign_agent_with_unbound_workitem_validates_the_resolved_flow() {
        ExecutionAvailabilityService availability = mock(ExecutionAvailabilityService.class);
        service.setExecutionAvailabilityService(availability);
        WorkitemDO w = new WorkitemDO();
        w.setId(500L);
        w.setTenantId(100L);
        w.setWorkType("BUG");
        w.setVersion(2);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        WorkitemDO bound = new WorkitemDO();
        bound.setId(500L);
        bound.setTenantId(100L);
        bound.setWorkType("BUG");
        bound.setVersion(3);
        bound.setSdlcId(777L);
        bound.setCurrentStepId(901L);
        bound.setAssigneeType("AGENT");
        bound.setAssigneeRef(41L);
        when(workitemDao.findById(500L)).thenReturn(w, bound, bound);
        AgentDO agent = new AgentDO();
        agent.setId(41L);
        agent.setTenantId(100L);
        when(agentDao.findById(41L)).thenReturn(agent);
        when(sdlcResolver.resolveSdlcId(100L, 41L)).thenReturn(777L);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(777L);
        sdlc.setTenantId(100L);
        when(sdlcDao.findById(777L)).thenReturn(sdlc);
        SdlcStepDO firstStep = new SdlcStepDO();
        firstStep.setId(901L);
        when(sdlcResolver.firstStep(100L, 777L)).thenReturn(firstStep);
        when(workitemDao.updateAssignee(eq(500L), eq(100L), eq("AGENT"), eq(41L), anyInt(), eq(7L)))
                .thenReturn(1);
        when(workitemDao.updateSdlcAndStep(eq(500L), eq(100L), eq(777L), eq(901L), anyInt(), eq(7L)))
                .thenReturn(1);

        service.assign(500L, "AGENT", 41L, null, null, 100L, 7L);

        verify(availability).requireStartable(100L, 41L, 777L);
    }

    @Test
    void createWithDesignatedCreatorRejectsNonMember() {
        when(templateDao.findDefaultByType("REQ")).thenReturn(template(200L));
        when(nodeDao.findInitNode(200L)).thenReturn(node(300L, "new"));
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L)).thenReturn(null);

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("非成员创建人");
        req.setCreatorId(99L);

        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 7L));

        assertEquals("11001", ex.getCode());
        verify(workitemDao, never()).insert(any());
        verify(eventDao, never()).insert(any());
    }

    @Test
    void createWithSameCreatorIdBehavesLikeOmitted() {
        when(templateDao.findDefaultByType("REQ")).thenReturn(template(200L));
        when(nodeDao.findInitNode(200L)).thenReturn(node(300L, "new"));
        when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L, "张三", "zhangsan"));
        doAnswer(inv -> { inv.<WorkitemDO>getArgument(0).setId(10001L); return null; })
                .when(workitemDao).insert(any());

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("自己创建");
        req.setCreatorId(7L);

        WorkitemVO vo = service.create(req, 100L, 7L);

        assertEquals(Long.valueOf(7L), vo.getCreatorId());
        assertEquals(Long.valueOf(7L), vo.getAssigneeRef());
        verify(workspaceMemberDao, never()).findWorkspaceOwnerId(anyLong());
        verify(workitemDao).insert(argThat((WorkitemDO w) ->
                Long.valueOf(7L).equals(w.getCreatorId())
                        && Long.valueOf(7L).equals(w.getAssigneeRef())));
    }

    @Test
    void createWithNonPositiveCreatorIdIsRejected() {
        stubDesignatedCreatorPrerequisites();

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("非法创建人");
        req.setCreatorId(-1L);

        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 7L));

        assertEquals("10001", ex.getCode());
        verify(workspaceMemberDao, never()).findWorkspaceOwnerId(anyLong());
        verify(workitemDao, never()).insert(any());
    }

    @Test
    void createWithReadOnlyDesignatedCreatorIsRejected() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L))
                .thenReturn(activeMember(99L, "READ_ONLY", null));
        when(userDao.findById(99L)).thenReturn(human(99L, "李四", "lisi"));

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("只读成员创建人");
        req.setCreatorId(99L);

        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 7L));

        assertEquals("12008", ex.getCode());
        verify(workitemDao, never()).insert(any());
        verify(eventDao, never()).insert(any());
    }

    @Test
    void createWithMissingAccessLevelDesignatedCreatorIsRejected() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L))
                .thenReturn(activeMember(99L, null, null));
        when(userDao.findById(99L)).thenReturn(human(99L, "李四", "lisi"));

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("缺失访问级别创建人");
        req.setCreatorId(99L);

        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 7L));

        assertEquals("12008", ex.getCode());
        verify(workitemDao, never()).insert(any());
    }

    @Test
    void createWithWorkitemReadOnlyDesignatedCreatorIsRejected() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L))
                .thenReturn(activeMember(99L, "READ_WRITE", "[\"WORKITEM\"]"));
        when(userDao.findById(99L)).thenReturn(human(99L, "李四", "lisi"));

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("工单域只读创建人");
        req.setCreatorId(99L);

        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 7L));

        assertEquals("12008", ex.getCode());
        verify(workitemDao, never()).insert(any());
    }

    @Test
    void createWithAdminDesignatedCreatorIgnoresWorkitemReadOnly() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L))
                .thenReturn(activeMember(99L, "ADMIN", "[\"WORKITEM\"]"));
        when(userDao.findById(99L)).thenReturn(human(99L, "李四", "lisi"));
        when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L, "张三", "zhangsan"));
        when(userDao.findByIdIncludingDeleted(99L)).thenReturn(human(99L, "李四", "lisi"));
        doAnswer(inv -> { inv.<WorkitemDO>getArgument(0).setId(10001L); return null; })
                .when(workitemDao).insert(any());

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("管理员创建人");
        req.setCreatorId(99L);

        WorkitemVO vo = service.create(req, 100L, 7L);

        assertEquals(Long.valueOf(99L), vo.getCreatorId());
        assertEquals(Long.valueOf(99L), vo.getAssigneeRef());
        verify(workitemDao).insert(any());
    }

    @Test
    void createWithInactiveDesignatedCreatorMembershipIsRejected() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        WorkspaceMemberDO member = activeMember(99L, "READ_WRITE", null);
        member.setStatus(1);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L)).thenReturn(member);

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("停用成员创建人");
        req.setCreatorId(99L);

        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 7L));

        assertEquals("11001", ex.getCode());
        verify(workitemDao, never()).insert(any());
    }

    @Test
    void createWithDeletedDesignatedCreatorUserIsRejected() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L))
                .thenReturn(activeMember(99L, "READ_WRITE", null));
        UserDO deleted = human(99L, "李四", "lisi");
        deleted.setIsDeleted(1);
        when(userDao.findById(99L)).thenReturn(deleted);

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("已删除用户创建人");
        req.setCreatorId(99L);

        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 7L));

        assertEquals("11001", ex.getCode());
        verify(workitemDao, never()).insert(any());
    }

    @Test
    void createWithDisabledDesignatedCreatorUserIsRejected() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L))
                .thenReturn(activeMember(99L, "READ_WRITE", null));
        UserDO disabled = human(99L, "李四", "lisi");
        disabled.setStatus(1);
        when(userDao.findById(99L)).thenReturn(disabled);

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("停用账号创建人");
        req.setCreatorId(99L);

        BizException ex = assertThrows(BizException.class, () -> service.create(req, 100L, 7L));

        assertEquals("11001", ex.getCode());
        verify(workitemDao, never()).insert(any());
    }

    @Test
    void createWithDesignatedCreatorAndExplicitAgentAssigneeKeepsCreator() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L))
                .thenReturn(activeMember(99L, "READ_WRITE", null));
        when(userDao.findById(99L)).thenReturn(human(99L, "李四", "lisi"));
        when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L, "张三", "zhangsan"));
        when(userDao.findByIdIncludingDeleted(99L)).thenReturn(human(99L, "李四", "lisi"));
        AgentDO dba = new AgentDO();
        dba.setId(12L);
        dba.setTenantId(100L);
        dba.setName("DB运维数字人");
        when(agentDao.findById(12L)).thenReturn(dba);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(8L);
        sdlc.setTenantId(100L);
        sdlc.setName("DB运维流程");
        when(sdlcDao.findById(8L)).thenReturn(sdlc);
        SdlcStepDO firstStep = new SdlcStepDO();
        firstStep.setId(901L);
        when(sdlcResolver.firstStep(100L, 8L)).thenReturn(firstStep);
        doAnswer(inv -> { inv.<WorkitemDO>getArgument(0).setId(10001L); return null; })
                .when(workitemDao).insert(any());
        WorkitemDO inserted = new WorkitemDO();
        inserted.setId(10001L);
        inserted.setTenantId(100L);
        inserted.setVersion(0);
        inserted.setAssigneeType("HUMAN");
        inserted.setAssigneeRef(99L);
        inserted.setCreatorId(99L);
        inserted.setStatusNodeId(300L);
        WorkitemDO bound = new WorkitemDO();
        bound.setId(10001L);
        bound.setTenantId(100L);
        bound.setVersion(1);
        bound.setSdlcId(8L);
        bound.setCurrentStepId(901L);
        bound.setAssigneeType("AGENT");
        bound.setAssigneeRef(12L);
        bound.setCreatorId(99L);
        bound.setStatusNodeId(300L);
        when(workitemDao.findById(10001L)).thenReturn(inserted, bound);
        when(workitemDao.updateAssignee(eq(10001L), eq(100L), eq("AGENT"), eq(12L), anyInt(), eq(7L)))
                .thenReturn(1);
        when(workitemDao.updateSdlcAndStep(eq(10001L), eq(100L), eq(8L), eq(901L), anyInt(), eq(7L)))
                .thenReturn(1);

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("代创建并指派数字人");
        req.setCreatorId(99L);
        req.setAssigneeType("AGENT");
        req.setAssigneeRef(12L);
        req.setSdlcId(8L);

        WorkitemVO vo = service.create(req, 100L, 7L);

        assertEquals(Long.valueOf(99L), vo.getCreatorId());
        assertEquals(Long.valueOf(12L), vo.getAssigneeRef());
        InOrder order = inOrder(workitemDao, eventDao);
        order.verify(workitemDao).insert(argThat((WorkitemDO w) ->
                Long.valueOf(99L).equals(w.getCreatorId())
                        && Long.valueOf(99L).equals(w.getAssigneeRef())));
        order.verify(eventDao).insert(argThat((WorkitemEventDO e) -> "CREATE".equals(e.getEventType())
                && Long.valueOf(7L).equals(e.getActorRef())));
        order.verify(workitemDao).updateAssignee(10001L, 100L, "AGENT", 12L, 0, 7L);
    }

    @Test
    void createWithDesignatedCreatorSendsNoCreationNotification() {
        stubDesignatedCreatorPrerequisites();
        when(workspaceMemberDao.findWorkspaceOwnerId(100L)).thenReturn(7L);
        when(workspaceMemberDao.findByWorkspaceAndUser(100L, 99L))
                .thenReturn(activeMember(99L, "READ_WRITE", null));
        when(userDao.findById(99L)).thenReturn(human(99L, "李四", "lisi"));
        when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L, "张三", "zhangsan"));
        when(userDao.findByIdIncludingDeleted(99L)).thenReturn(human(99L, "李四", "lisi"));
        doAnswer(inv -> { inv.<WorkitemDO>getArgument(0).setId(10001L); return null; })
                .when(workitemDao).insert(any());

        CreateWorkitemRequest req = new CreateWorkitemRequest();
        req.setWorkType("REQ");
        req.setTitle("代创建不通知");
        req.setCreatorId(99L);

        service.create(req, 100L, 7L);

        verify(eventPublisher, never()).publishEvent(isA(WorkitemHumanAssignedEvent.class));
        verify(eventPublisher, never()).publishEvent(isA(WorkitemAssignedEvent.class));
    }

    private void stubDesignatedCreatorPrerequisites() {
        when(templateDao.findDefaultByType("REQ")).thenReturn(template(200L));
        when(nodeDao.findInitNode(200L)).thenReturn(node(300L, "new"));
    }

    private WorkspaceMemberDO activeMember(long userId, String accessLevel, String readOnlyDomains) {
        WorkspaceMemberDO member = new WorkspaceMemberDO();
        member.setUserId(userId);
        member.setStatus(0);
        member.setIsDeleted(0);
        member.setAccessLevel(accessLevel);
        member.setReadOnlyDomains(readOnlyDomains);
        return member;
    }

    @Test
    void assign_agent_without_default_sdlc_falls_back_to_worktype_default() {
        WorkitemDO w = new WorkitemDO();
        w.setId(500L);
        w.setTenantId(100L);
        w.setWorkType("BUG");
        w.setVersion(2);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        WorkitemDO bound = new WorkitemDO();
        bound.setId(500L);
        bound.setTenantId(100L);
        bound.setWorkType("BUG");
        bound.setVersion(3);
        bound.setSdlcId(777L);
        bound.setCurrentStepId(901L);
        bound.setAssigneeType("AGENT");
        bound.setAssigneeRef(41L);
        when(workitemDao.findById(500L)).thenReturn(w, bound);
        AgentDO agent = new AgentDO();
        agent.setId(41L);
        agent.setTenantId(100L);
        when(agentDao.findById(41L)).thenReturn(agent);
        when(sdlcResolver.resolveSdlcId(100L, 41L)).thenReturn(null);
        SdlcDO bugDefault = new SdlcDO();
        bugDefault.setId(777L);
        bugDefault.setTenantId(100L);
        when(sdlcDao.findDefault("BUG")).thenReturn(bugDefault);
        when(sdlcDao.findById(777L)).thenReturn(bugDefault);
        SdlcStepDO firstStep = new SdlcStepDO();
        firstStep.setId(901L);
        when(sdlcResolver.firstStep(100L, 777L)).thenReturn(firstStep);
        when(workitemDao.updateAssignee(eq(500L), eq(100L), eq("AGENT"), eq(41L), anyInt(), eq(7L)))
                .thenReturn(1);
        when(workitemDao.updateSdlcAndStep(eq(500L), eq(100L), eq(777L), eq(901L), anyInt(), eq(7L)))
                .thenReturn(1);

        WorkitemVO vo = service.assign(500L, "AGENT", 41L, null, null, 100L, 7L);

        assertEquals(Long.valueOf(777L), vo.getSdlcId());
        verify(sdlcDao).findDefault("BUG");
        verify(workitemDao).updateSdlcAndStep(500L, 100L, 777L, 901L, 3, 7L);
    }

    @Test
    void assign_agent_without_default_sdlc_ignores_foreign_tenant_worktype_default() {
        WorkitemDO w = new WorkitemDO();
        w.setId(500L);
        w.setTenantId(100L);
        w.setWorkType("BUG");
        w.setVersion(2);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        when(workitemDao.findById(500L)).thenReturn(w);
        AgentDO agent = new AgentDO();
        agent.setId(41L);
        agent.setTenantId(100L);
        when(agentDao.findById(41L)).thenReturn(agent);
        when(sdlcResolver.resolveSdlcId(100L, 41L)).thenReturn(null);
        SdlcDO foreignDefault = new SdlcDO();
        foreignDefault.setId(777L);
        foreignDefault.setTenantId(999L);
        when(sdlcDao.findDefault("BUG")).thenReturn(foreignDefault);
        when(workitemDao.updateAssignee(eq(500L), eq(100L), eq("AGENT"), eq(41L), anyInt(), eq(7L)))
                .thenReturn(1);

        BizException ex = assertThrows(BizException.class,
                () -> service.assign(500L, "AGENT", 41L, null, null, 100L, 7L));
        assertEquals(ErrorCode.SDLC_NOT_FOUND.getCode(), ex.getCode());
        verify(workitemDao, never()).updateSdlcAndStep(anyLong(), anyLong(), anyLong(), anyLong(), anyInt(), anyLong());
    }

    @Test
    void get_missing_throws() {
        when(workitemDao.findById(9L)).thenReturn(null);
        BizException ex = assertThrows(BizException.class, () -> service.get(9L));
        assertEquals("13003", ex.getCode());
    }

    @Test
    void get_returns_vo() {
        WorkitemDO w = new WorkitemDO();
        w.setId(9L);
        w.setTenantId(100L);
        w.setTitle("t");
        w.setWorkType("REQ");
        when(workitemDao.findById(9L)).thenReturn(w);
        WorkitemVO vo = service.get(9L);
        assertEquals(9L, vo.getId());
        assertEquals("t", vo.getTitle());
        assertNull(vo.getExecutionStatus());
        assertEquals("NATIVE", vo.getSourceType());
        assertTrue(vo.getDeletable());
        assertNull(vo.getDeletableReason());
    }

    @Test
    void get_marks_external_workitem_not_deletable() {
        WorkitemDO w = new WorkitemDO();
        w.setId(9L);
        w.setTenantId(100L);
        w.setTitle("t");
        w.setWorkType("REQ");
        when(workitemDao.findById(9L)).thenReturn(w);
        when(externalWorkitemLinkDao.listByWorkitem(100L, 9L)).thenReturn(List.of(new ExternalWorkitemLinkDO()));

        WorkitemVO vo = service.get(9L);

        assertEquals("EXTERNAL", vo.getSourceType());
        assertFalse(vo.getDeletable());
        assertEquals("外部平台集成工单不可删除", vo.getDeletableReason());
    }

    @Test
    void get_marks_running_workitem_not_deletable() {
        WorkitemDO w = new WorkitemDO();
        w.setId(9L);
        w.setTenantId(100L);
        w.setTitle("t");
        w.setWorkType("REQ");
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(8L);
        dispatch.setStatus(DispatchStatus.RUNNING);
        DispatchDO previous = new DispatchDO();
        previous.setId(7L);
        previous.setStatus(DispatchStatus.SUCCEEDED);
        when(workitemDao.findById(9L)).thenReturn(w);
        when(externalWorkitemLinkDao.listByWorkitem(100L, 9L)).thenReturn(List.of());
        when(dispatchDao.listByWorkitem(100L, 9L)).thenReturn(List.of(dispatch, previous));

        WorkitemVO vo = service.get(9L);

        assertEquals("NATIVE", vo.getSourceType());
        assertFalse(vo.getDeletable());
        assertEquals("工单正在执行中，请等待完成或结束后再删除", vo.getDeletableReason());
        assertEquals("RUNNING", vo.getExecutionStatus());
    }

    @Test
    void list_maps_to_vos_with_page_metadata() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        when(workitemDao.count(100L, "REQ", null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false)).thenReturn(101L);
        when(workitemDao.list(100L, "REQ", null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 20, 20)).thenReturn(List.of(w));
        PageResult<WorkitemVO> page = service.list("REQ", null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 2, 20);
        assertEquals(101L, page.getTotal());
        assertEquals(2, page.getPageNum());
        assertEquals(20, page.getPageSize());
        assertEquals(1, page.getList().size());
        assertEquals(1L, page.getList().get(0).getId());
        verify(dispatchDao).listLatestByWorkitemIds(100L, List.of(1L));
        verify(dispatchDao).listByWorkitemIds(100L, List.of(1L));
    }

    @Test
    void list_forwards_created_time_bounds_to_count_and_list() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        Date from = Date.from(OffsetDateTime.parse("2026-10-01T00:00:00.000+08:00").toInstant());
        Date to = Date.from(OffsetDateTime.parse("2026-10-10T00:00:00.000+08:00").toInstant());
        when(workitemDao.count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, from, to, null, null, null, false))
                .thenReturn(1L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, from, to, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null,
                null, "2026-10-01T00:00:00.000+08:00", "2026-10-10T00:00:00.000+08:00", null, null, null, false, 1, 20);

        assertEquals(1L, page.getTotal());
        assertEquals(1, page.getList().size());
    }

    @Test
    void list_accepts_single_sided_created_time_bound() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        Date from = Date.from(OffsetDateTime.parse("2026-10-01T00:00:00.000Z").toInstant());
        when(workitemDao.count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, from, null, null, null, null, false))
                .thenReturn(1L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, from, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null,
                null, " 2026-10-01T00:00:00.000Z ", "   ", null, null, null, false, 1, 20);

        assertEquals(1L, page.getTotal());
        assertEquals(1, page.getList().size());
    }

    @Test
    void list_ignores_unparseable_created_time_bounds() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        when(workitemDao.count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false))
                .thenReturn(1L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null,
                null, "not-a-date", "2026-13-45T00:00:00Z", null, null, null, false, 1, 20);

        assertEquals(1L, page.getTotal());
        assertEquals(1, page.getList().size());
    }

    @Test
    void list_forwards_creator_ids_to_count_and_list() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        List<Long> creatorIds = List.of(12L, 34L);
        when(workitemDao.count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, creatorIds, null, null, false))
                .thenReturn(1L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, creatorIds, null, null, false, 0, 20))
                .thenReturn(List.of(w));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null,
                null, null, null, creatorIds, null, null, false, 1, 20);

        assertEquals(1L, page.getTotal());
        assertEquals(1, page.getList().size());
        verify(workitemDao).count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, creatorIds, null, null, false);
        verify(workitemDao).list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, creatorIds, null, null, false, 0, 20);
    }

    @Test
    void list_passes_empty_creator_ids_through_so_sql_skips_the_filter() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        List<Long> creatorIds = List.of();
        when(workitemDao.count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, creatorIds, null, null, false))
                .thenReturn(1L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, creatorIds, null, null, false, 0, 20))
                .thenReturn(List.of(w));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null,
                null, null, null, creatorIds, null, null, false, 1, 20);

        assertEquals(1L, page.getTotal());
        assertEquals(1, page.getList().size());
        verify(workitemDao).count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, creatorIds, null, null, false);
        verify(workitemDao).list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, creatorIds, null, null, false, 0, 20);
    }

    @Test
    void list_forwards_squad_ids_to_count_and_list() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        List<Long> squadIds = List.of(11L, 12L);
        when(workitemDao.count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, squadIds, false))
                .thenReturn(1L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, squadIds, false, 0, 20))
                .thenReturn(List.of(w));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null,
                null, null, null, null, null, " 11,12,11 ", false, 1, 20);

        assertEquals(1L, page.getTotal());
        assertEquals(1, page.getList().size());
        verify(workitemDao).count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, squadIds, false);
        verify(workitemDao).list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, squadIds, false, 0, 20);
    }

    @Test
    void listItems_preserves_squad_filter_and_pagination_without_counting() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L,
                null, null, null, null, null, null, null, null, List.of(11L, 12L), false, 20, 20))
                .thenReturn(List.of(w));

        List<WorkitemVO> items = service.listItems(null, null, null, null, null, false, null,
                100L, 7L, null, null, " 11,12,11 ", false, 2, 20);

        assertEquals(List.of(1L), items.stream().map(WorkitemVO::getId).toList());
        verify(workitemDao).list(100L, null, null, null, null, null, false, null, 7L,
                null, null, null, null, null, null, null, null, List.of(11L, 12L), false, 20, 20);
        assertTrue(org.mockito.Mockito.mockingDetails(workitemDao).getInvocations().stream()
                .noneMatch(invocation -> invocation.getMethod().getName().startsWith("count")));
    }

    @Test
    void list_forwards_unassigned_squad_filter() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        when(workitemDao.count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, true))
                .thenReturn(1L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, true, 0, 20))
                .thenReturn(List.of(w));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null,
                null, null, null, null, null, null, true, 1, 20);

        assertEquals(1L, page.getTotal());
        verify(workitemDao).count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, true);
        verify(workitemDao).list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, true, 0, 20);
    }

    @Test
    void list_treats_blank_squad_ids_as_no_filter() {
        when(workitemDao.count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false))
                .thenReturn(0L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of());

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null,
                null, null, null, null, null, " , ", false, 1, 20);

        assertEquals(0L, page.getTotal());
        verify(workitemDao).count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false);
    }

    @Test
    void list_rejects_invalid_squad_ids() {
        for (String raw : List.of("0", "-3", "abc", "1.5")) {
            BizException ex = assertThrows(BizException.class, () -> service.list(null, null, null, null,
                    null, false, null, 100L, 7L, null, null, null, null, null, null, null, raw, false, 1, 20));
            assertEquals(ErrorCode.PARAM_INVALID.getCode(), ex.getCode());
            assertEquals("workitem.list.squad_filter.invalid", ex.getMessageKey());
        }
        verify(workitemDao, never()).count(any(), any(), any(), any(), any(), any(), anyBoolean(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void list_rejects_unassigned_squad_combined_with_squad_ids() {
        BizException ex = assertThrows(BizException.class, () -> service.list(null, null, null, null,
                null, false, null, 100L, 7L, null, null, null, null, null, null, null, "11", true, 1, 20));

        assertEquals(ErrorCode.PARAM_INVALID.getCode(), ex.getCode());
        assertEquals("workitem.list.squad_filter.exclusive", ex.getMessageKey());
        verify(workitemDao, never()).count(any(), any(), any(), any(), any(), any(), anyBoolean(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void list_commented_scope_backfills_my_last_comment_time_for_each_row() {
        WorkitemDO first = new WorkitemDO();
        first.setId(1L);
        first.setTenantId(100L);
        WorkitemDO second = new WorkitemDO();
        second.setId(2L);
        second.setTenantId(100L);
        when(workitemDao.count(100L, null, null, null, null, null, false, "COMMENTED", 7L, null, null, null, null, null, null, null, null, null, false))
                .thenReturn(2L);
        when(workitemDao.list(100L, null, null, null, null, null, false, "COMMENTED", 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(first, second));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L, 2L))).thenReturn(List.of());
        when(dispatchDao.listByWorkitemIds(eq(100L), any())).thenReturn(List.of());
        Date lastComment = new Date(1735689600000L);
        WorkitemCommentDO participation = new WorkitemCommentDO();
        participation.setWorkitemId(1L);
        participation.setGmtCreate(lastComment);
        when(commentDao.listMyLastCommentTimes(100L, List.of(1L, 2L), 7L)).thenReturn(List.of(participation));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, "COMMENTED",
                100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals(lastComment, page.getList().get(0).getMyLastCommentAt(),
                "COMMENTED scope should expose the current user's latest comment time");
        assertNull(page.getList().get(1).getMyLastCommentAt(),
                "a row without my comment keeps the participation time empty");
    }

    @Test
    void list_commented_scope_with_empty_page_skips_my_last_comment_lookup() {
        when(workitemDao.count(100L, null, null, null, null, null, false, "COMMENTED", 7L, null, null, null, null, null, null, null, null, null, false))
                .thenReturn(0L);
        when(workitemDao.list(100L, null, null, null, null, null, false, "COMMENTED", 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of());

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, "COMMENTED",
                100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertTrue(page.getList().isEmpty());
        assertEquals(0L, page.getTotal());
        verify(commentDao, never()).listMyLastCommentTimes(any(), any(), any());
    }

    @Test
    void list_commented_scope_ignores_null_and_incomplete_comment_rows() {
        WorkitemDO first = new WorkitemDO();
        first.setId(1L);
        first.setTenantId(100L);
        WorkitemDO second = new WorkitemDO();
        second.setId(2L);
        second.setTenantId(100L);
        when(workitemDao.count(100L, null, null, null, null, null, false, "COMMENTED", 7L, null, null, null, null, null, null, null, null, null, false))
                .thenReturn(2L);
        when(workitemDao.list(100L, null, null, null, null, null, false, "COMMENTED", 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(first, second));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L, 2L))).thenReturn(List.of());
        when(dispatchDao.listByWorkitemIds(eq(100L), any())).thenReturn(List.of());

        Date lastComment = new Date(1735689600000L);
        WorkitemCommentDO complete = new WorkitemCommentDO();
        complete.setWorkitemId(1L);
        complete.setGmtCreate(lastComment);
        WorkitemCommentDO missingWorkitemId = new WorkitemCommentDO();
        missingWorkitemId.setGmtCreate(new Date(1735689500000L));
        WorkitemCommentDO missingGmtCreate = new WorkitemCommentDO();
        missingGmtCreate.setWorkitemId(2L);
        when(commentDao.listMyLastCommentTimes(100L, List.of(1L, 2L), 7L))
                .thenReturn(Arrays.asList(complete, null, missingWorkitemId, missingGmtCreate));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, "COMMENTED",
                100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals(lastComment, page.getList().get(0).getMyLastCommentAt(),
                "a complete participation row still backfills its workitem");
        assertNull(page.getList().get(1).getMyLastCommentAt(),
                "null or incomplete participation rows must not backfill any workitem");
    }

    @Test
    void list_other_scopes_never_query_my_last_comment_times() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        when(workitemDao.count(100L, null, null, null, null, null, false, "WATCHED", 7L, null, null, null, null, null, null, null, null, null, false))
                .thenReturn(1L);
        when(workitemDao.list(100L, null, null, null, null, null, false, "WATCHED", 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of());
        when(dispatchDao.listByWorkitemIds(eq(100L), any())).thenReturn(List.of());

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, "WATCHED",
                100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertNull(page.getList().get(0).getMyLastCommentAt(),
                "participation time is only populated for the COMMENTED scope");
        verify(commentDao, never()).listMyLastCommentTimes(any(), any(), any());
    }

    @Test
    void list_exposes_preferred_external_source_link_for_cards() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setWorkType("REQ");
        w.setAssigneeType("EXTERNAL");
        w.setAssigneeRef(0L);
        w.setPriority(2);
        w.setVersion(0);

        ExternalWorkitemLinkDO jira = new ExternalWorkitemLinkDO();
        jira.setId(10L);
        jira.setTenantId(100L);
        jira.setWorkitemId(1L);
        jira.setProvider("JIRA");
        jira.setExternalUrl("https://jira.example.com/browse/REQ-1");
        ExternalWorkitemLinkDO aone = new ExternalWorkitemLinkDO();
        aone.setId(11L);
        aone.setTenantId(100L);
        aone.setWorkitemId(1L);
        aone.setProvider("AONE");
        aone.setExternalUrl("https://project.aone.example.com/req/1");

        when(workitemDao.count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false))
                .thenReturn(1L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of());
        when(externalWorkitemLinkDao.listByWorkitemIds(eq(100L), any())).thenReturn(List.of(jira, aone));
        when(dispatchDao.listByWorkitemIds(eq(100L), any())).thenReturn(List.of());

        WorkitemVO vo = service.list(null, null, null, null, null, false, null,
                100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20).getList().get(0);

        assertEquals("EXTERNAL", vo.getSourceType());
        assertEquals("AONE", vo.getSourceProvider());
        assertEquals("https://project.aone.example.com/req/1", vo.getSourceUrl());
    }

    @Test
    void listExposesQueuedExecutionWithoutChangingBusinessStatus() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setStatusNodeId(30L);
        StatusNodeDO node = new StatusNodeDO();
        node.setId(30L);
        node.setName("开发中");
        node.setCategory("IN_PROGRESS");
        when(nodeDao.listByIds(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(node));
        DispatchDO latest = new DispatchDO();
        latest.setWorkitemId(1L);
        latest.setStatus(DispatchStatus.PENDING);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20)).thenReturn(List.of(w));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(latest));
        var page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);
        assertEquals("PENDING", page.getList().get(0).getExecutionStatus());
        assertEquals("开发中", page.getList().get(0).getStatusName());
        assertEquals(30L, page.getList().get(0).getStatusNodeId());
    }

    @Test
    void listExposesSystemStatusLabelKeyOnlyForSeededNodes() {
        WorkitemDO seeded = new WorkitemDO();
        seeded.setId(1L);
        seeded.setTenantId(100L);
        seeded.setStatusNodeId(30L);
        WorkitemDO custom = new WorkitemDO();
        custom.setId(2L);
        custom.setTenantId(100L);
        custom.setStatusNodeId(31L);
        StatusNodeDO seededNode = new StatusNodeDO();
        seededNode.setId(30L);
        seededNode.setName("开发中");
        seededNode.setCategory("IN_PROGRESS");
        seededNode.setSystemLabelKey(com.aliyun.autowonder.common.i18n.SystemLabelKeys.STATUS_NODE_REQ_DEVELOPING);
        StatusNodeDO customNode = new StatusNodeDO();
        customNode.setId(31L);
        customNode.setName("自定义中");
        customNode.setCategory("IN_PROGRESS");
        when(nodeDao.listByIds(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(seededNode, customNode));
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(seeded, custom));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L, 2L))).thenReturn(List.of());

        var page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals("开发中", page.getList().get(0).getStatusName());
        assertEquals(com.aliyun.autowonder.common.i18n.SystemLabelKeys.STATUS_NODE_REQ_DEVELOPING,
                page.getList().get(0).getStatusLabelKey());
        assertEquals("自定义中", page.getList().get(1).getStatusName());
        assertNull(page.getList().get(1).getStatusLabelKey());
    }

    @Test
    void list_marks_human_assigned_started_delivery_as_pending_decision() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        w.setStatusNodeId(20L);
        StatusNodeDO developing = new StatusNodeDO();
        developing.setId(20L);
        developing.setName("开发中");
        developing.setCategory("IN_PROGRESS");
        DispatchDO succeeded = new DispatchDO();
        succeeded.setWorkitemId(1L);
        succeeded.setStatus(DispatchStatus.SUCCEEDED);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20)).thenReturn(List.of(w));
        when(nodeDao.listByIds(any())).thenReturn(List.of(developing));
        when(dispatchDao.listByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(succeeded));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(succeeded));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals(1, page.getList().size());
        assertTrue(page.getList().get(0).getPendingDecision());
        assertEquals("PENDING_DECISION", page.getList().get(0).getStatusCategory());
    }

    @Test
    void liveApprovalClassifiesAgentWorkitemAsPendingInListAndDetailUntilAnswered() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L); w.setTenantId(100L); w.setAssigneeType("AGENT"); w.setAssigneeRef(8L); w.setStatusNodeId(20L);
        StatusNodeDO node = new StatusNodeDO(); node.setId(20L); node.setCategory("IN_PROGRESS");
        DispatchDO running = new DispatchDO(); running.setWorkitemId(1L); running.setStatus(DispatchStatus.RUNNING);
        when(workitemDao.findById(1L)).thenReturn(w);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20)).thenReturn(List.of(w));
        when(nodeDao.findById(20L)).thenReturn(node);
        when(nodeDao.listByIds(any())).thenReturn(List.of(node));
        when(dispatchDao.listByWorkitem(100L,1L)).thenReturn(List.of(running));
        when(dispatchDao.listByWorkitemIds(100L,List.of(1L))).thenReturn(List.of(running));
        when(dispatchDao.listLatestByWorkitemIds(100L,List.of(1L))).thenReturn(List.of(running));
        for (boolean pending : List.of(true, false)) {
            when(workitemDao.listPendingHumanRequestWorkitemIds(100L,List.of(1L))).thenReturn(pending ? List.of(1L) : List.of());
            var page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);
            assertEquals(pending ? "PENDING_DECISION" : "IN_PROGRESS", page.getList().getFirst().getStatusCategory());
            assertEquals(pending, page.getList().getFirst().getPendingDecision());
            assertEquals("AGENT", page.getList().getFirst().getAssigneeType());
            assertEquals(pending ? "PENDING_DECISION" : "IN_PROGRESS", service.get(1L).getStatusCategory());
            assertEquals(pending, service.get(1L).getPendingDecision());
        }
    }

    @Test
    void list_marks_human_assigned_item_pending_decision_even_after_failed_dispatch() {
        // 历史上成功启动过派发即可（交付流程已启动），不要求最新一次派发成功。
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        w.setStatusNodeId(20L);
        StatusNodeDO init = new StatusNodeDO();
        init.setId(20L);
        init.setName("新建");
        init.setCategory("INIT");
        DispatchDO failed = new DispatchDO();
        failed.setWorkitemId(1L);
        failed.setStatus(DispatchStatus.FAILED);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20)).thenReturn(List.of(w));
        when(nodeDao.listByIds(any())).thenReturn(List.of(init));
        when(dispatchDao.listByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(failed));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertTrue(page.getList().get(0).getPendingDecision());
        assertEquals("PENDING_DECISION", page.getList().get(0).getStatusCategory());
    }

    @Test
    void list_classifies_human_handoff_as_pending_decision_without_hiding_execution_status() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        w.setStatusNodeId(20L);
        StatusNodeDO init = new StatusNodeDO();
        init.setId(20L);
        init.setName("新建");
        init.setCategory("INIT");
        DispatchDO running = new DispatchDO();
        running.setWorkitemId(1L);
        running.setStatus(DispatchStatus.RUNNING);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20)).thenReturn(List.of(w));
        when(nodeDao.listByIds(any())).thenReturn(List.of(init));
        when(dispatchDao.listByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(running));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(running));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertTrue(page.getList().get(0).getPendingDecision());
        assertEquals("PENDING_DECISION", page.getList().get(0).getStatusCategory());
        assertEquals("RUNNING", page.getList().get(0).getExecutionStatus());
    }

    @Test
    void list_keeps_done_workitem_out_of_pending_decision_after_successful_human_handoff() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setStatusNodeId(10L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        StatusNodeDO released = new StatusNodeDO();
        released.setId(10L);
        released.setName("已发布");
        released.setCategory("DONE");
        DispatchDO latest = new DispatchDO();
        latest.setWorkitemId(1L);
        latest.setStatus(DispatchStatus.SUCCEEDED);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20)).thenReturn(List.of(w));
        when(nodeDao.listByIds(any())).thenReturn(List.of(released));
        when(dispatchDao.listByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(latest));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(latest));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals(1, page.getList().size());
        assertEquals("已发布", page.getList().get(0).getStatusName());
        assertFalse(page.getList().get(0).getPendingDecision());
        assertEquals("DONE", page.getList().get(0).getStatusCategory());
    }

    @Test
    void list_ignores_status_name_keywords_when_classifying() {
        // 规格 5.1：状态名称只承担展示职责。名称「Fixed」不再命中任何结束关键词，
        // 分类只看节点类别：IN_PROGRESS + 真人 + 已启动派发 → 待决策。
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setStatusNodeId(10L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        StatusNodeDO fixed = new StatusNodeDO();
        fixed.setId(10L);
        fixed.setName("Fixed");
        fixed.setCategory("IN_PROGRESS");
        DispatchDO latest = new DispatchDO();
        latest.setWorkitemId(1L);
        latest.setStatus(DispatchStatus.SUCCEEDED);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20)).thenReturn(List.of(w));
        when(nodeDao.listByIds(any())).thenReturn(List.of(fixed));
        when(dispatchDao.listByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(latest));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals("Fixed", page.getList().get(0).getStatusName());
        assertTrue(page.getList().get(0).getPendingDecision());
        assertEquals("PENDING_DECISION", page.getList().get(0).getStatusCategory());
    }

    @Test
    void list_does_not_mark_pending_decision_without_started_dispatch_or_human_assignee() {
        WorkitemDO queuedHuman = new WorkitemDO();
        queuedHuman.setId(1L);
        queuedHuman.setTenantId(100L);
        queuedHuman.setAssigneeType("HUMAN");
        queuedHuman.setAssigneeRef(7L);
        queuedHuman.setStatusNodeId(20L);
        WorkitemDO agent = new WorkitemDO();
        agent.setId(2L);
        agent.setTenantId(100L);
        agent.setAssigneeType("AGENT");
        agent.setAssigneeRef(40013L);
        agent.setStatusNodeId(20L);
        StatusNodeDO init = new StatusNodeDO();
        init.setId(20L);
        init.setName("新建");
        init.setCategory("INIT");
        DispatchDO queued = new DispatchDO();
        queued.setWorkitemId(1L);
        queued.setStatus(DispatchStatus.PENDING);
        DispatchDO succeededForAgent = new DispatchDO();
        succeededForAgent.setWorkitemId(2L);
        succeededForAgent.setStatus(DispatchStatus.SUCCEEDED);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(queuedHuman, agent));
        when(nodeDao.listByIds(any())).thenReturn(List.of(init));
        when(dispatchDao.listByWorkitemIds(100L, List.of(1L, 2L)))
                .thenReturn(List.of(queued, succeededForAgent));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L, 2L)))
                .thenReturn(List.of(queued, succeededForAgent));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        // 派发仅在排队中：未成功启动过 → 待处理。
        assertFalse(page.getList().get(0).getPendingDecision());
        assertEquals("NEW", page.getList().get(0).getStatusCategory());
        // 数字人负责：即使派发成功也不是待决策。
        assertFalse(page.getList().get(1).getPendingDecision());
        assertEquals("NEW", page.getList().get(1).getStatusCategory());
    }

    @Test
    void list_classifies_canceled_workitem_as_canceled() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setStatusNodeId(30L);
        StatusNodeDO canceled = new StatusNodeDO();
        canceled.setId(30L);
        canceled.setName("已取消");
        canceled.setCategory("CANCELED");
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20)).thenReturn(List.of(w));
        when(nodeDao.listByIds(any())).thenReturn(List.of(canceled));
        when(dispatchDao.listByWorkitemIds(100L, List.of(1L))).thenReturn(List.of());

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals("CANCELED", page.getList().get(0).getStatusCategory());
        assertFalse(page.getList().get(0).getPendingDecision());
    }

    @Test
    void list_classifies_agent_item_with_running_dispatch_as_in_progress() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40013L);
        w.setStatusNodeId(20L);
        StatusNodeDO init = new StatusNodeDO();
        init.setId(20L);
        init.setName("新建");
        init.setCategory("INIT");
        DispatchDO running = new DispatchDO();
        running.setWorkitemId(1L);
        running.setStatus(DispatchStatus.RUNNING);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20)).thenReturn(List.of(w));
        when(nodeDao.listByIds(any())).thenReturn(List.of(init));
        when(dispatchDao.listByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(running));
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(running));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals("IN_PROGRESS", page.getList().get(0).getStatusCategory());
    }

    @Test
    void list_passes_filters_and_pending_decision_to_dao() {
        when(workitemDao.list(100L, "REQ", null, null, "AGENT", 42L, true, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 100))
                .thenReturn(java.util.List.of());

        service.list("REQ", null, null, "AGENT", 42L, true, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 100);

        verify(workitemDao).count(100L, "REQ", null, null, "AGENT", 42L, true, null, 7L, null, null, null, null, null, null, null, null, null, false);
        verify(workitemDao).list(100L, "REQ", null, null, "AGENT", 42L, true, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 100);
    }

    @Test
    void list_clamps_page_size_to_two_hundred() {
        service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 1000);

        verify(workitemDao).count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false);
        verify(workitemDao).list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 200);
    }

    @Test
    void list_passes_normalized_status_category_to_dao() {
        service.list(null, null, "in_progress", null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        verify(workitemDao).count(100L, null, null, "IN_PROGRESS", null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false);
        verify(workitemDao).list(100L, null, null, "IN_PROGRESS", null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20);
    }

    @Test
    void list_passes_canceled_status_category_to_dao_for_explicit_filter() {
        // 已取消默认隐藏，仅在显式筛选时传递给 DAO。
        service.list(null, null, "canceled", null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        verify(workitemDao).count(100L, null, null, "CANCELED", null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false);
        verify(workitemDao).list(100L, null, null, "CANCELED", null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20);
    }

    @Test
    void list_ignores_unknown_status_category() {
        service.list(null, null, "WHATEVER", null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        verify(workitemDao).count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false);
        verify(workitemDao).list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20);
    }

    @Test
    void list_passes_scheduled_start_filter_to_count_and_list() {
        service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, "ALL", null, null, null, null, null, false, 1, 20);

        verify(workitemDao).count(100L, null, null, null, null, null, false, null, 7L, null, null, null,
                WorkitemScheduledPhase.ALL, null, null, null, null, null, false);
        verify(workitemDao).list(100L, null, null, null, null, null, false, null, 7L, null, null, null,
                WorkitemScheduledPhase.ALL, null, null, null, null, null, false, 0, 20);
    }

    @Test
    void list_normalizes_lowercase_scheduled_start_filter() {
        service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, " pending ", null, null, null, null, null, false, 1, 20);

        verify(workitemDao).count(100L, null, null, null, null, null, false, null, 7L, null, null, null,
                WorkitemScheduledPhase.PENDING, null, null, null, null, null, false);
        verify(workitemDao).list(100L, null, null, null, null, null, false, null, 7L, null, null, null,
                WorkitemScheduledPhase.PENDING, null, null, null, null, null, false, 0, 20);
    }

    @Test
    void list_ignores_unknown_scheduled_start_filter() {
        service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, "WHATEVER", null, null, null, null, null, false, 1, 20);
        service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, "   ", null, null, null, null, null, false, 1, 20);

        verify(workitemDao, times(2)).count(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false);
        verify(workitemDao, times(2)).list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20);
    }

    @Test
    void list_parses_tag_conditions_and_forwards_identical_conditions_to_count_and_list() {
        String raw = "[{\"op\":\" and \",\"tags\":[\" 前端 \",\"P1\",\"前端\",\"  \"]},"
                + "{\"op\":\"or\",\"tags\":[\"废弃\"]},"
                + "{\"op\":\"in\",\"tags\":[\"紧急\"]},"
                + "{\"op\":\"NOT\",\"tags\":[\"历史\"]}]";
        when(workitemDao.list(any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt(), anyInt())).thenReturn(List.of());

        service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, raw, null, false, 1, 20);

        ArgumentCaptor<List<WorkitemTagCondition>> countCaptor = ArgumentCaptor.forClass(List.class);
        verify(workitemDao).count(eq(100L), isNull(), isNull(), isNull(), isNull(), isNull(), eq(false),
                isNull(), eq(7L), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(),
                countCaptor.capture(), isNull(), eq(false));
        ArgumentCaptor<List<WorkitemTagCondition>> listCaptor = ArgumentCaptor.forClass(List.class);
        verify(workitemDao).list(eq(100L), isNull(), isNull(), isNull(), isNull(), isNull(), eq(false),
                isNull(), eq(7L), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(),
                listCaptor.capture(), isNull(), eq(false), eq(0), eq(20));

        for (List<WorkitemTagCondition> conditions : List.of(countCaptor.getValue(), listCaptor.getValue())) {
            assertEquals(4, conditions.size());
            assertEquals("AND", conditions.get(0).getOp());
            assertEquals(List.of("前端", "P1"), conditions.get(0).getTags());
            assertEquals("OR", conditions.get(1).getOp());
            assertEquals(List.of("废弃"), conditions.get(1).getTags());
            assertEquals("IN", conditions.get(2).getOp());
            assertEquals(List.of("紧急"), conditions.get(2).getTags());
            assertEquals("NOT", conditions.get(3).getOp());
            assertEquals(List.of("历史"), conditions.get(3).getTags());
        }
    }

    @Test
    void list_treats_missing_blank_or_empty_tag_conditions_as_no_filter() {
        when(workitemDao.list(any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt(), anyInt())).thenReturn(List.of());

        service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);
        service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, "", null, false, 1, 20);
        service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, "   ", null, false, 1, 20);
        service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, "[]", null, false, 1, 20);

        verify(workitemDao, times(4)).list(eq(100L), isNull(), isNull(), isNull(), isNull(), isNull(), eq(false),
                isNull(), eq(7L), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(),
                isNull(), eq(false), eq(0), eq(20));
    }

    @Test
    void list_rejects_malformed_tag_conditions_with_keyed_invalid_error() {
        for (String raw : List.of("not-json", "{}", "[1]", "[{\"op\":\"XOR\",\"tags\":[\"a\"]}]",
                "[{\"op\":\"AND\"}]", "[{\"op\":\"AND\",\"tags\":\"a\"}]", "[{\"op\":\"AND\",\"tags\":[1]}]")) {
            KeyedIllegalArgumentException ex = assertTagConditionsRejected(raw);
            assertEquals("workitem.list.tag_conditions.invalid", ex.getMessageKey(), raw);
        }
        verifyNoInteractions(workitemDao);
    }

    @Test
    void list_rejects_tag_conditions_that_violate_limits() {
        String condition = "{\"op\":\"AND\",\"tags\":[\"a\"]}";
        String tooMany = "[" + (condition + ",").repeat(30) + condition + "]";
        assertEquals("workitem.list.tag_conditions.too_many", assertTagConditionsRejected(tooMany).getMessageKey());

        assertEquals("workitem.list.tag_conditions.empty",
                assertTagConditionsRejected("[{\"op\":\"AND\",\"tags\":[\"  \"]}]").getMessageKey());

        String longTag = "t".repeat(65);
        assertEquals("workitem.list.tag_conditions.tag_too_long",
                assertTagConditionsRejected("[{\"op\":\"NOT\",\"tags\":[\"" + longTag + "\"]}]").getMessageKey());

        assertEquals("workitem.list.tag_conditions.too_long",
                assertTagConditionsRejected("[" + "x".repeat(4001) + "]").getMessageKey());
        verifyNoInteractions(workitemDao);
    }

    private KeyedIllegalArgumentException assertTagConditionsRejected(String raw) {
        return assertThrows(KeyedIllegalArgumentException.class,
                () -> service.list(null, null, null, null, null, false, null, 100L, 7L, null, null,
                        null, null, null, null, raw, null, false, 1, 20));
    }

    @Test
    void list_derives_pending_phase_when_scheduled_start_is_still_in_the_future() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setScheduledStartAt(new Date(System.currentTimeMillis() + 3_600_000L));
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));
        DispatchDO running = new DispatchDO();
        running.setWorkitemId(1L);
        running.setStatus(DispatchStatus.RUNNING);
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(running));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals(WorkitemScheduledPhase.PENDING, page.getList().get(0).getScheduledPhase());
    }

    @Test
    void list_derives_running_phase_when_triggered_workitem_has_active_dispatch() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setScheduledStartTriggeredAt(new Date(System.currentTimeMillis() - 60_000L));
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));
        DispatchDO running = new DispatchDO();
        running.setWorkitemId(1L);
        running.setStatus(DispatchStatus.RUNNING);
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(running));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals(WorkitemScheduledPhase.RUNNING, page.getList().get(0).getScheduledPhase());
    }

    @Test
    void list_derives_ready_phase_when_triggered_workitem_has_no_active_dispatch() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setScheduledStartTriggeredAt(new Date(System.currentTimeMillis() - 60_000L));
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));
        DispatchDO succeeded = new DispatchDO();
        succeeded.setWorkitemId(1L);
        succeeded.setStatus(DispatchStatus.SUCCEEDED);
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(succeeded));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals(WorkitemScheduledPhase.READY, page.getList().get(0).getScheduledPhase());
    }

    @Test
    void list_derives_done_phase_when_triggered_workitem_reached_done_status() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        w.setStatusNodeId(10L);
        w.setScheduledStartTriggeredAt(new Date(System.currentTimeMillis() - 60_000L));
        StatusNodeDO released = node(10L, "released");
        released.setCategory("DONE");
        released.setName("已发布");
        when(nodeDao.listByIds(any())).thenReturn(List.of(released));
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));
        DispatchDO running = new DispatchDO();
        running.setWorkitemId(1L);
        running.setStatus(DispatchStatus.RUNNING);
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(running));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals(WorkitemScheduledPhase.DONE, page.getList().get(0).getScheduledPhase());
    }

    @Test
    void list_leaves_scheduled_phase_null_for_workitem_that_was_never_scheduled() {
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(100L);
        when(workitemDao.list(100L, null, null, null, null, null, false, null, 7L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));
        DispatchDO running = new DispatchDO();
        running.setWorkitemId(1L);
        running.setStatus(DispatchStatus.RUNNING);
        when(dispatchDao.listLatestByWorkitemIds(100L, List.of(1L))).thenReturn(List.of(running));

        PageResult<WorkitemVO> page = service.list(null, null, null, null, null, false, null, 100L, 7L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertNull(page.getList().get(0).getScheduledPhase());
    }

    @Test
    void delivery_progress_exposes_pending_dispatch_substeps() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(20L);
        when(workitemDao.findById(100L)).thenReturn(w);

        SdlcStepDO step = new SdlcStepDO();
        step.setId(20L);
        step.setName("编码实现");
        step.setStepOrder(1);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(step)));

        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(30L);
        dispatch.setSdlcStepId(20L);
        dispatch.setAgentId(40L);
        dispatch.setStatus(DispatchStatus.PENDING);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(dispatch));

        AgentDO agent = new AgentDO();
        agent.setId(40L);
        agent.setName("worker");
        when(agentDao.findById(40L)).thenReturn(agent);

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertEquals("active", progress.getSteps().get(0).getStatus());
        assertEquals("worker", progress.getSteps().get(0).getAgentName());
        assertEquals("启动交付", progress.getSteps().get(0).getSubSteps().get(0).getName());
        assertEquals("done", progress.getSteps().get(0).getSubSteps().get(0).getStatus());
        assertEquals("等待调度执行", progress.getSteps().get(0).getSubSteps().get(1).getName());
        assertEquals("active", progress.getSteps().get(0).getSubSteps().get(1).getStatus());
    }

    @Test
    void unassignedFailureDoesNotClaimTheClientAcceptedIt() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L); w.setTenantId(7L); w.setSdlcId(10L); w.setCurrentStepId(20L);
        when(workitemDao.findById(100L)).thenReturn(w);
        SdlcStepDO step = new SdlcStepDO();
        step.setId(20L); step.setName("需求分析"); step.setStepOrder(1);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(step)));
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(30L); dispatch.setSdlcStepId(20L); dispatch.setAgentId(40L);
        dispatch.setStatus(DispatchStatus.FAILED); dispatch.setError("AGENT_NOT_PUBLISHED: 未发布");
        dispatch.setExecutorId(null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(dispatch));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var names = progress.getSteps().get(0).getSubSteps().stream().map(item -> item.getName()).toList();
        assertTrue(names.contains("未派发到客户端"));
        assertFalse(names.contains("客户端已接单"));
    }

    @Test
    void assignedFailureDoesNotInventAClientAcknowledgement() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L); w.setTenantId(7L); w.setSdlcId(10L); w.setCurrentStepId(20L);
        when(workitemDao.findById(100L)).thenReturn(w);
        SdlcStepDO step = new SdlcStepDO();
        step.setId(20L); step.setName("需求分析"); step.setStepOrder(1);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(step)));
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(30L); dispatch.setSdlcStepId(20L); dispatch.setAgentId(40L);
        dispatch.setStatus(DispatchStatus.FAILED);
        dispatch.setError("EXECUTOR_PROTOCOL_INCOMPATIBLE: dispatch_inventory_v1 is required");
        dispatch.setExecutorId(10067L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(dispatch));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var names = progress.getSteps().get(0).getSubSteps().stream().map(item -> item.getName()).toList();
        assertTrue(names.contains("已分配执行器"));
        assertFalse(names.contains("客户端已接单"));
    }

    @Test
    void failedHandoffStepExposesLocalizedDetailButKeepsTheRawReasonCode() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L); w.setTenantId(7L); w.setSdlcId(10L); w.setCurrentStepId(20L);
        when(workitemDao.findById(100L)).thenReturn(w);
        SdlcStepDO step = new SdlcStepDO();
        step.setId(20L); step.setName("代码评审"); step.setStepOrder(1);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(step)));
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(30L); dispatch.setTenantId(7L); dispatch.setSdlcStepId(20L); dispatch.setAgentId(40L);
        dispatch.setStatus(DispatchStatus.FAILED); dispatch.setError("HANDOFF_TARGET_AGENT_HAS_NO_SDLC");
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(dispatch));
        AgentDO agent = new AgentDO();
        agent.setId(40L);
        agent.setName("代码评审员");
        when(agentDao.findById(40L)).thenReturn(agent);
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setDispatchId(30L);
        event.setEventType("dispatch.handoff_rejected");
        event.setDetailJson("{\"reasonCode\":\"TARGET_AGENT_HAS_NO_SDLC\",\"targetType\":\"AGENT\","
                + "\"targetRef\":12,\"targetName\":\"FS开发数字人\",\"targetRoleCode\":\"FS_DEV\","
                + "\"missingItems\":[\"AGENT_SDLC_BINDING\"],"
                + "\"suggestionKey\":\"handoff.suggestion.bind_agent_sdlc\",\"candidateCount\":1}");
        when(runtimeEventDao.findLatestByDispatchAndType(7L, 30L, "dispatch.handoff_rejected")).thenReturn(event);

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        DeliveryStepVO stepVO = progress.getSteps().get(0);
        assertEquals("HANDOFF_TARGET_AGENT_HAS_NO_SDLC", stepVO.getError());
        var detail = stepVO.getFailureDetail();
        assertNotNull(detail);
        assertEquals("TARGET_AGENT_HAS_NO_SDLC", detail.getReasonCode());
        assertEquals("FS_DEV", detail.getTargetRoleCode());
        assertEquals(12L, detail.getTargetRef());
        assertEquals("FS开发数字人", detail.getTargetName());
        assertEquals(List.of("AGENT_SDLC_BINDING"), detail.getMissingItems());
        assertEquals("handoff.suggestion.bind_agent_sdlc", detail.getSuggestionKey());
        assertNotNull(detail.getMessage());
        assertTrue(detail.getMessage().contains("FS_DEV"));
        DispatchAttemptVO attempt = stepVO.getAttempts().get(0);
        assertNotNull(attempt.getFailureDetail());
        assertEquals("TARGET_AGENT_HAS_NO_SDLC", attempt.getFailureDetail().getReasonCode());
        assertNotNull(detail.getSuggestion());
        assertTrue(detail.getSuggestion().contains("SDLC"));
        var graphNode = progress.getProcessGraph().getNodes().stream()
                .filter(node -> Long.valueOf(30L).equals(node.getDispatchId())).findFirst().orElse(null);
        assertNotNull(graphNode);
        assertEquals("HANDOFF_TARGET_AGENT_HAS_NO_SDLC", graphNode.getError());
        assertNotNull(graphNode.getFailureMessage());
        assertTrue(graphNode.getFailureMessage().contains("FS_DEV"));
    }

    @Test
    void handoffRejectionSubStepRendersInViewerLanguageFromStreamedDetail() {
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            WorkitemDO w = new WorkitemDO();
            w.setId(100L); w.setTenantId(7L); w.setSdlcId(10L); w.setCurrentStepId(101L);
            w.setAssigneeType("AGENT"); w.setAssigneeRef(41L);
            when(workitemDao.findById(100L)).thenReturn(w);
            when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
            when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(step(101L, 10L, 1, "代码评审"))));
            when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                    dispatch(301L, 101L, 41L, DispatchStatus.FAILED, 1_000L, 301_000L, "HANDOFF_TARGET_AGENT_HAS_NO_SDLC")));
            DispatchRuntimeEventDO handoff = runtimeEvent(1L, 301L, 41L, "dispatch.handoff_rejected", 1, "代码评审",
                    2_000L, "移交失败：落盘中文消息");
            handoff.setError("HANDOFF_TARGET_AGENT_HAS_NO_SDLC");
            handoff.setDetailJson("{\"reasonCode\":\"TARGET_AGENT_HAS_NO_SDLC\",\"targetType\":\"AGENT\","
                    + "\"targetRef\":12,\"targetName\":\"FS Dev\",\"targetRoleCode\":\"FS_DEV\","
                    + "\"missingItems\":[\"AGENT_SDLC_BINDING\"],\"candidateCount\":1}");
            stubProgressEvents(List.of(handoff));
            when(agentDao.findById(41L)).thenReturn(agent(41L, "AW代码评审"));

            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
            DeliveryProgressVO english = service.getDeliveryProgress(100L, 7L);
            DeliveryStepVO englishStep = english.getSteps().get(0);
            var englishNames = englishStep.getSubSteps().stream()
                    .map(com.aliyun.autowonder.workitem.dto.SubStepVO::getName).toList();
            assertTrue(englishNames.stream().anyMatch(name -> name.startsWith("Handoff failed")),
                    "en-US substep must render the handoff failure from the projected detail: " + englishNames);
            assertFalse(englishNames.contains("移交失败：落盘中文消息"),
                    "the write-time Chinese event message must not leak into the English timeline");
            assertEquals("HANDOFF_TARGET_AGENT_HAS_NO_SDLC", englishStep.getError());

            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.CHINA);
            DeliveryProgressVO chinese = service.getDeliveryProgress(100L, 7L);
            var chineseNames = chinese.getSteps().get(0).getSubSteps().stream()
                    .map(com.aliyun.autowonder.workitem.dto.SubStepVO::getName).toList();
            assertTrue(chineseNames.stream().anyMatch(name -> name.startsWith("移交失败：目标数字员工")),
                    "zh-CN substep renders the localized failure: " + chineseNames);
            assertFalse(chineseNames.contains("移交失败：落盘中文消息"));
        } finally { org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous); }
    }

    @Test
    void unreadableHandoffDetailFallsBackToTheRawReasonCode() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L); w.setTenantId(7L); w.setSdlcId(10L); w.setCurrentStepId(20L);
        when(workitemDao.findById(100L)).thenReturn(w);
        SdlcStepDO step = new SdlcStepDO();
        step.setId(20L); step.setName("代码评审"); step.setStepOrder(1);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(step)));
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(30L); dispatch.setTenantId(7L); dispatch.setSdlcStepId(20L); dispatch.setAgentId(40L);
        dispatch.setStatus(DispatchStatus.FAILED); dispatch.setError("HANDOFF_TARGET_AGENT_HAS_NO_SDLC");
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(dispatch));
        AgentDO agent = new AgentDO();
        agent.setId(40L);
        agent.setName("代码评审员");
        when(agentDao.findById(40L)).thenReturn(agent);
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setDispatchId(30L);
        event.setDetailJson("{not-json");
        when(runtimeEventDao.findLatestByDispatchAndType(7L, 30L, "dispatch.handoff_rejected")).thenReturn(event);

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        DeliveryStepVO stepVO = progress.getSteps().get(0);
        assertEquals("HANDOFF_TARGET_AGENT_HAS_NO_SDLC", stepVO.getError());
        assertNull(stepVO.getFailureDetail());
        assertNull(stepVO.getAttempts().get(0).getFailureDetail());
    }

    @Test
    void delivery_progress_keeps_attempt_duration_but_not_step_duration_without_runtime_events() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(20L);
        when(workitemDao.findById(100L)).thenReturn(w);

        SdlcStepDO step = new SdlcStepDO();
        step.setId(20L);
        step.setName("编码实现");
        step.setStepOrder(1);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(step)));

        DispatchDO first = new DispatchDO();
        first.setId(30L);
        first.setSdlcStepId(20L);
        first.setAgentId(40L);
        first.setExecutorId(60L);
        first.setStatus(DispatchStatus.FAILED);
        first.setGmtCreate(new Date(1_000_000L));
        first.setGmtModified(new Date(1_161_000L)); // 161s

        DispatchDO second = new DispatchDO();
        second.setId(31L);
        second.setSdlcStepId(20L);
        second.setAgentId(40L);
        second.setStatus(DispatchStatus.PENDING);
        second.setGmtCreate(new Date(2_000_000L));
        second.setGmtModified(new Date(2_030_000L)); // 30s
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(first, second));

        AgentDO agent = new AgentDO();
        agent.setId(40L);
        agent.setName("worker");
        when(agentDao.findById(40L)).thenReturn(agent);

        ExecutorDO executor = new ExecutorDO();
        executor.setId(60L);
        executor.setName("runner-01");
        when(executorDao.findById(60L)).thenReturn(executor);

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);
        DeliveryStepVO stepVO = progress.getSteps().get(0);

        assertNull(stepVO.getDurationMs());
        assertEquals(2, stepVO.getAttempts().size());
        assertEquals(161_000L, stepVO.getAttempts().get(0).getDurationMs());
        assertEquals("worker", stepVO.getAttempts().get(0).getAgentName());
        assertEquals(60L, stepVO.getAttempts().get(0).getExecutorId());
        assertEquals("runner-01", stepVO.getAttempts().get(0).getExecutorName());
        assertEquals(30_000L, stepVO.getAttempts().get(1).getDurationMs());
        assertNull(stepVO.getAttempts().get(1).getExecutorName());
    }

    @Test
    void assignsEachStepItsOwnDurationWithinASingleDispatch() {
        // 一个 dispatch 覆盖 3 个步骤，runtime 事件给出各自的起止时间。
        // 修复前：只有入口步骤有耗时且等于整个 dispatch 的 wall time，其余为 null。
        // 修复后：三个步骤各自独立且互不相同。
        List<DeliveryStepVO> steps = deliveryStepsForSingleDispatchFixture();

        assertEquals(60_000L, steps.get(0).getDurationMs());
        assertEquals(120_000L, steps.get(1).getDurationMs());
        assertEquals(30_000L, steps.get(2).getDurationMs());
    }

    @Test
    void streamedProgressKeepsUnscopedPausesAndUsesOnlyObservedActivity() {
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(100L);
        workitem.setTenantId(7L);
        workitem.setSdlcId(10L);
        workitem.setAssigneeType("AGENT");
        workitem.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(workitem);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        var stage = step(101L, 10L, 1, "Build");
        when(sdlcStepDao.findById(101L)).thenReturn(stage);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(List.of(stage));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "worker"));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.FAILED, 0L, 100_000L, null)));

        var summary = runtimeEvent(6, 301, 41, "step.timing", 1, "Build", 85_000, null);
        summary.setDetailJson("""
                {"timing":{"version":1,"segmentId":"first","elapsedMs":4000,
                           "externalWaitMs":3000,"processingMs":0,"unknownMs":1000}}
                """);
        // Telemetry such as agent.tool_result is no longer streamed; the open stage reads its last
        // activity from the same full activity set insights uses, scoped to the executions that need it.
        stubProgressEvents(List.of(
                runtimeEvent(1, 301, 41, "step.started", 1, "Build", 1000, null),
                runtimeEvent(2, 301, 41, "session.interrupted", null, null, 4000, null),
                runtimeEvent(3, 301, 41, "session.resumed", null, null, 8000, null),
                summary));
        var ownActivity = runtimeEvent(4, 301, 41, "agent.tool_result", null, null, 11_000, null);
        ownActivity.setEventTime(new Date(11_000));
        var foreignActivity = runtimeEvent(5, 301, 99, "agent.tool_result", null, null, 12_000, null);
        foreignActivity.setEventTime(new Date(12_000));
        when(runtimeEventDao.lastActivityTimes(7L, List.of(301L))).thenReturn(List.of(ownActivity, foreignActivity));

        var progress = service.getDeliveryProgress(100L, 7L);
        var timing = progress.getExecutions().getFirst().getStepTimings().getFirst();
        assertEquals(11_000L, timing.getDurationMs());
        assertEquals(4000L, timing.getOtherWaitMs());
        assertEquals(3000L, timing.getExternalWaitMs());
        assertEquals(88_000L, timing.getUnobservedTailMs());
        assertEquals(10_000L, progress.getAgents().getFirst().getSteps().getFirst().getDurationMs());

        summary.setDetailJson("{\"timing\":{\"version\":99}}");
        var legacy = service.getDeliveryProgress(100L, 7L);
        assertEquals(99_000L, legacy.getExecutions().getFirst().getStepTimings().getFirst().getDurationMs());
        assertEquals(99_000L, legacy.getAgents().getFirst().getSteps().getFirst().getDurationMs());
        verify(runtimeEventDao, times(2)).lastActivityTimes(7L, List.of(301L));
    }

    @Test
    void executionTimingsUseTheHistoricalFlowAndSeparateRetries() {
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(100L); workitem.setTenantId(7L); workitem.setSdlcId(20L);
        workitem.setAssigneeType("AGENT"); workitem.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(workitem);
        // The employee now uses a different SDLC; old dispatches retain the entry step's flow.
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(20L);
        var oldStep = step(101L, 10L, 1, "Historical triage");
        when(sdlcStepDao.findById(101L)).thenReturn(oldStep);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(List.of(oldStep));
        when(sdlcStepDao.listBySdlc(20L)).thenReturn(List.of(step(201L, 20L, 1, "Current flow")));
        var first = dispatch(301L, 101L, 41L, DispatchStatus.FAILED, 0L, 60_000L, null);
        var retry = dispatch(302L, 101L, 41L, DispatchStatus.SUCCEEDED, 100_000L, 130_000L, null);
        var interaction = dispatch(303L, 101L, 41L, DispatchStatus.SUCCEEDED, 140_000L, 150_000L, null);
        interaction.setResumeMode("SIDE_INTERACTION");
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(first, retry, interaction));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 301L, 41L, "step.started", 1, "Historical triage", 10_000L, null),
                runtimeEvent(2L, 301L, 41L, "step.failed", 1, "Historical triage", 60_000L, null),
                runtimeEvent(3L, 302L, 41L, "step.started", 1, "Historical triage", 110_000L, null),
                runtimeEvent(4L, 302L, 41L, "step.completed", 1, "Historical triage", 130_000L, null)));

        var executions = service.getDeliveryProgress(100L, 7L).getExecutions();

        assertEquals(50_000L, executions.get(0).getStepTimings().get(0).getDurationMs());
        assertEquals(20_000L, executions.get(1).getStepTimings().get(0).getDurationMs());
        assertEquals(101L, executions.get(1).getStepTimings().get(0).getStepId());
        assertEquals("Historical triage", executions.get(1).getStepTimings().get(0).getName());
        assertNull(executions.get(2).getStepTimings());
        verify(runtimeEventDao, times(1)).streamForProgress(eq(7L), eq(100L), eq(List.of(301L, 302L, 303L)), any());
        verify(runtimeEventDao, never()).lastActivityTimes(anyLong(), anyList());
        verify(sdlcStepDao, times(1)).listBySdlc(10L);
    }

    @Test
    void leavesStepDurationNullWhenThereAreNoRuntimeEvents() {
        // 老工单：有 dispatch 但没有 runtime 事件。
        // 不得回退到 dispatch 耗时——错的数比没有数更糟。
        List<DeliveryStepVO> steps = deliveryStepsWithoutRuntimeEventsFixture();

        for (DeliveryStepVO step : steps) {
            assertNull(step.getDurationMs());
        }
    }

    private List<DeliveryStepVO> deliveryStepsForSingleDispatchFixture() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与评论"),
                step(102L, 10L, 2, "编码实现"),
                step(103L, 10L, 3, "自测与交付")
        )));
        // 一条 dispatch 横跨整个工作流，wall time 5 分钟
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 0L, 300_000L, null)
        ));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 301L, 41L, "step.started", 1, "需求分析与评论", 1_000L, null),
                runtimeEvent(2L, 301L, 41L, "step.completed", 1, "需求分析与评论", 61_000L, null),
                runtimeEvent(3L, 301L, 41L, "step.started", 2, "编码实现", 62_000L, null),
                runtimeEvent(4L, 301L, 41L, "step.completed", 2, "编码实现", 182_000L, null),
                runtimeEvent(5L, 301L, 41L, "step.started", 3, "自测与交付", 183_000L, null),
                runtimeEvent(6L, 301L, 41L, "step.completed", 3, "自测与交付", 213_000L, null)
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);
        return progress.getAgents().get(0).getSteps();
    }

    @Test
    void totalDurationIsTheSumOfAgentDispatchDurations() {
        // 两条 dispatch：#1 [0, 60s]=60s，#2 [90s, 200s]=110s → 纯 Agent 执行之和 170s
        DeliveryProgressVO progress = deliveryProgressForTwoTerminalDispatchesFixture();

        assertEquals(170_000L, progress.getTotalDurationMs());
    }

    @Test
    void totalDurationExcludesHumanInteractionDispatches() {
        // Agent dispatch 之间夹着一条人工交互 dispatch，其时长不应计入总耗时。
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));

        DispatchDO interaction = dispatch(302L, 101L, 41L, DispatchStatus.SUCCEEDED, 60_000L, 120_000L, null);
        interaction.setResumeMode("CANONICAL_INTERACTION");
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 0L, 60_000L, null),
                interaction,
                dispatch(303L, 101L, 41L, DispatchStatus.SUCCEEDED, 120_000L, 180_000L, null)
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        // 60s + 60s = 120s，人工交互 dispatch 的 60s 被剔除
        assertEquals(120_000L, progress.getTotalDurationMs());
    }

    @Test
    void totalDurationMatchesDisplayedAgentDurationsWhenDispatchStillRunning() {
        // 在途 dispatch 的总耗时必须与各 Agent 展示耗时同口径（gmtModified-gmtCreate），
        // 不能用 now 收口——否则排队/交接间隔被计入，总耗时超过各 Agent 展示耗时之和。
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 0L, 60_000L, null),
                dispatch(302L, 101L, 41L, DispatchStatus.RUNNING, 120_000L, 200_000L, null)
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        // 60s + 80s = 140s（旧实现会用 now 收口在途 dispatch，得到一个远大于展示值之和的数）
        assertEquals(140_000L, progress.getTotalDurationMs());

        long displayedSum = 0L;
        for (AgentDeliveryProgressVO agent : progress.getAgents()) {
            if (agent.getDurationMs() != null) {
                displayedSum += agent.getDurationMs();
            }
        }
        assertEquals(displayedSum, progress.getTotalDurationMs());
    }

    @Test
    void totalDurationIsNullWhenThereAreNoDispatches() {
        DeliveryProgressVO progress = deliveryProgressWithoutDispatchesFixture();

        assertNull(progress.getTotalDurationMs());
    }

    @Test
    void largeProgressHistoryDoesNotReadPresenceForEveryAttempt() {
        deliveryProgressForTwoTerminalDispatchesFixture();
        List<DispatchDO> history = new ArrayList<>();
        for (long id = 1; id <= 500; id++) {
            DispatchDO row = dispatch(id, 101L, 41L, DispatchStatus.CANCELED, 0L, 60_000L, null);
            row.setExecutorId(99L);
            history.add(row);
        }
        DispatchDO active = dispatch(501L, 101L, 41L, DispatchStatus.RUNNING, 0L, 60_000L, null);
        active.setExecutorId(99L);
        history.add(active);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(history);
        when(presenceManager.isExecutorOnline(99L)).thenReturn(true);

        DeliveryProgressVO result = service.getDeliveryProgress(100L, 7L);
        assertEquals(501, result.getExecutions().size());
        assertTrue(result.getAgents().getFirst().getSteps().getFirst().getAttempts().getLast().getCanPause());
        verify(presenceManager, times(1)).isExecutorOnline(99L);
        when(presenceManager.isExecutorOnline(99L)).thenReturn(false);
        DeliveryProgressVO refreshed = service.getDeliveryProgress(100L, 7L);
        assertFalse(refreshed.getAgents().getFirst().getSteps().getFirst().getAttempts().getLast().getCanPause());
        verify(presenceManager, times(2)).isExecutorOnline(99L);
    }

    @Test
    void progressReusesNamesAndGraphStepsButRefreshesThemOnNextRequest() {
        DeliveryProgressVO first = deliveryProgressForTwoTerminalDispatchesFixture();
        assertEquals("AW全栈开发", first.getExecutions().get(0).getAgentName());
        assertEquals("AW全栈开发", first.getProcessGraph().getNodes().get(0).getAgentName());
        verify(agentDao, times(1)).findById(41L);
        verify(sdlcStepDao, times(1)).findById(101L);
        when(agentDao.findById(41L)).thenReturn(agent(41L, "renamed"));
        DeliveryProgressVO second = service.getDeliveryProgress(100L, 7L);
        assertEquals("renamed", second.getExecutions().get(0).getAgentName());
        verify(agentDao, times(2)).findById(41L);
        verify(sdlcStepDao, times(2)).findById(101L);
    }

    @Test
    void progressLoadsSharedSdlcOnceForMultipleAgentsIncludingMissingNames() {
        deliveryProgressForTwoTerminalDispatchesFixture();
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 0L, 60_000L, null),
                dispatch(302L, 101L, 42L, DispatchStatus.RUNNING, 90_000L, 200_000L, null)
        ));
        clearInvocations(agentDao, sdlcStepDao);
        DeliveryProgressVO result = service.getDeliveryProgress(100L, 7L);
        assertEquals(2, result.getAgents().size());
        assertNull(result.getExecutions().get(1).getAgentName());
        verify(agentDao, times(1)).findById(42L);
        verify(sdlcStepDao, times(1)).listBySdlc(10L);
    }

    private DeliveryProgressVO deliveryProgressForTwoTerminalDispatchesFixture() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 0L, 60_000L, null),
                dispatch(302L, 101L, 41L, DispatchStatus.SUCCEEDED, 90_000L, 200_000L, null)
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        return service.getDeliveryProgress(100L, 7L);
    }

    private DeliveryProgressVO deliveryProgressWithoutDispatchesFixture() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of());

        return service.getDeliveryProgress(100L, 7L);
    }

    private List<DeliveryStepVO> deliveryStepsWithoutRuntimeEventsFixture() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与评论"),
                step(102L, 10L, 2, "编码实现"),
                step(103L, 10L, 3, "自测与交付")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 0L, 300_000L, null)
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);
        return progress.getAgents().get(0).getSteps();
    }

    @Test
    void deliveryProgressRetainsExecutionFlowsAfterEmployeeRebinding() {
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(100L); workitem.setTenantId(7L); workitem.setSdlcId(30L);
        when(workitemDao.findById(100L)).thenReturn(workitem);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(30L);
        SdlcStepDO oldStep = step(101L, 10L, 1, "Original review");
        SdlcStepDO newerStep = step(201L, 20L, 1, "New review");
        when(sdlcStepDao.findById(101L)).thenReturn(oldStep);
        when(sdlcStepDao.findById(201L)).thenReturn(newerStep);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(List.of(oldStep));
        when(sdlcStepDao.listBySdlc(20L)).thenReturn(List.of(newerStep));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "Reviewer"));
        DispatchDO old = dispatch(301L, 101L, 41L, DispatchStatus.FAILED, 1_000L, 2_000L, "raw failure");
        DispatchDO newer = dispatch(302L, 201L, 41L, DispatchStatus.SUCCEEDED, 3_000L, 5_000L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(old, newer));

        AgentDeliveryProgressVO result = service.getDeliveryProgress(100L, 7L).getAgents().get(0);

        assertEquals(List.of(201L, 101L), result.getSteps().stream().map(DeliveryStepVO::getStepId).toList());
        assertEquals(List.of(302L, 301L), result.getSteps().stream()
                .flatMap(value -> value.getAttempts().stream()).map(DispatchAttemptVO::getDispatchId).toList());
        assertEquals("failed", result.getSteps().get(1).getStatus());
        assertEquals("raw failure", result.getSteps().get(1).getError());
        assertFalse(result.getSteps().get(1).getAttempts().get(0).getCanContinue());
        assertFalse(result.getSteps().get(1).getAttempts().get(0).getCanPause());
        assertEquals("finished", result.getStatus());
        assertEquals(302L, result.getCurrentDispatchId());
        assertEquals(3_000L, result.getDurationMs());
        verify(sdlcStepDao, never()).listBySdlc(30L);
    }

    @Test
    void deliveryProgressUsesOldFlowEvenWhenNoLongerBound() {
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(100L); workitem.setTenantId(7L); workitem.setSdlcId(30L);
        when(workitemDao.findById(100L)).thenReturn(workitem);
        SdlcStepDO oldStep = step(101L, 10L, 1, "Original QA");
        when(sdlcStepDao.findById(101L)).thenReturn(oldStep);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(List.of(oldStep));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 1_000L, 2_000L, null)));
        AgentDeliveryProgressVO result = service.getDeliveryProgress(100L, 7L).getAgents().get(0);
        assertEquals(101L, result.getSteps().get(0).getStepId());
        assertEquals(301L, result.getSteps().get(0).getAttempts().get(0).getDispatchId());
        verify(sdlcResolver, never()).resolveSdlcId(7L, 41L);
    }

    @Test
    void delivery_progress_groups_by_agent_and_preserves_handoff_history() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(20L);
        w.setCurrentStepId(202L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(42L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 42L)).thenReturn(20L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与建分支"),
                step(102L, 10L, 2, "编码实现")
        )));
        when(sdlcStepDao.listBySdlc(20L)).thenReturn(new ArrayList<>(List.of(
                step(201L, 20L, 1, "Code Review"),
                step(202L, 20L, 2, "修复意见")
        )));

        DispatchDO devDone = dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED,
                1_000L, 121_000L, null);
        DispatchDO crFailed = dispatch(302L, 201L, 42L, DispatchStatus.FAILED,
                200_000L, 240_000L, "execute dispatch: load skills: skill name is required.");
        DispatchDO crRunning = dispatch(303L, 202L, 42L, DispatchStatus.RUNNING,
                250_000L, 550_000L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(devDone, crFailed, crRunning));

        when(agentDao.findById(41L)).thenReturn(agent(41L, "Agent Dev"));
        when(agentDao.findById(42L)).thenReturn(agent(42L, "Agent CR"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertEquals(2, progress.getAgents().size());
        AgentDeliveryProgressVO dev = progress.getAgents().get(0);
        assertEquals(41L, dev.getAgentId());
        assertEquals("Agent Dev", dev.getAgentName());
        assertEquals("finished", dev.getStatus());
        assertEquals("done", dev.getSteps().get(0).getStatus());
        assertNull(dev.getSteps().get(0).getDurationMs());

        AgentDeliveryProgressVO cr = progress.getAgents().get(1);
        assertEquals(42L, cr.getAgentId());
        assertEquals("Agent CR", cr.getAgentName());
        assertEquals("active", cr.getStatus());
        assertEquals("pending", cr.getSteps().get(0).getStatus());
        assertNull(cr.getSteps().get(0).getError());
        assertEquals("execute dispatch: load skills: skill name is required.", cr.getSteps().get(0).getAttempts().get(0).getError());
        assertEquals("active", cr.getSteps().get(1).getStatus());
        assertEquals("Agent CR", cr.getSteps().get(1).getAgentName());
    }

    @Test
    void delivery_progress_builds_graph_from_authoritative_handoff_lineage() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(201L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(42L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 42L)).thenReturn(20L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        when(sdlcStepDao.listBySdlc(20L)).thenReturn(new ArrayList<>(List.of(
                step(201L, 20L, 1, "代码评审")
        )));

        DispatchDO dev = dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED,
                1_000L, 121_000L, null);
        DispatchDO review = dispatch(302L, 201L, 42L, DispatchStatus.RUNNING,
                130_000L, 160_000L, null);
        review.setIdempotencyKey("handoff:301");
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(dev, review));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "开发"));
        when(agentDao.findById(42L)).thenReturn(agent(42L, "评审"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertEquals(2, progress.getProcessGraph().getNodes().size());
        assertEquals(1, progress.getProcessGraph().getEdges().size());
        assertEquals("HANDOFF", progress.getProcessGraph().getEdges().get(0).getType());
        assertEquals(301L, progress.getProcessGraph().getEdges().get(0).getSourceDispatchId());
        assertEquals(302L, progress.getProcessGraph().getEdges().get(0).getTargetDispatchId());
        assertEquals("交接", progress.getProcessGraph().getEdges().get(0).getLabel());
    }

    @Test
    void delivery_progress_builds_comment_rework_self_loop_and_excludes_side_interaction() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));

        DispatchDO original = dispatch(301L, 101L, 41L, DispatchStatus.PAUSED,
                1_000L, 61_000L, null);
        DispatchDO side = dispatch(302L, 101L, 41L, DispatchStatus.SUCCEEDED,
                70_000L, 80_000L, null);
        side.setResumeMode("SIDE_INTERACTION");
        side.setIdempotencyKey("guidance:900");
        DispatchDO rework = dispatch(303L, 101L, 41L, DispatchStatus.RUNNING,
                90_000L, 120_000L, null);
        rework.setResumeMode("COMMENT_REWORK");
        rework.setIdempotencyKey("interaction-rework:302");
        rework.setResumeFromDispatchId(301L);
        rework.setResultSummary("waitForDispatchId=301");
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(original, side, rework));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "开发"));
        GuidanceDO guidance = new GuidanceDO();
        guidance.setId(900L);
        guidance.setDispatchId(302L);
        guidance.setCommentId(11599L);
        when(guidanceDao.listByWorkitem(7L, 100L)).thenReturn(List.of(guidance));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertEquals(List.of(301L, 302L, 303L), progress.getExecutions().stream().map(execution -> execution.getDispatchId()).toList());
        var sideExecution = progress.getExecutions().get(1);
        assertEquals(41L, sideExecution.getAgentId());
        assertEquals("SIDE_INTERACTION", sideExecution.getResumeMode());
        assertEquals(side.getGmtCreate(), sideExecution.getStartedAt());
        assertEquals(side.getGmtModified(), sideExecution.getEndedAt());
        assertNull(progress.getExecutions().get(2).getEndedAt());
        assertFalse(sideExecution.getCanPause());
        assertFalse(sideExecution.getCanContinue());
        assertEquals(List.of(301L, 303L), progress.getProcessGraph().getNodes().stream()
                .map(node -> node.getDispatchId()).toList());
        assertEquals(11599L, progress.getProcessGraph().getNodes().get(1).getTriggerCommentId());
        var edge = progress.getProcessGraph().getEdges().get(0);
        assertEquals("COMMENT_REWORK", edge.getType());
        assertEquals("dispatch:301", edge.getSourceKey());
        assertEquals("dispatch:303", edge.getTargetKey());
        assertEquals(11599L, edge.getCommentId());
        assertEquals("用户返工（评论 #11599）", edge.getLabel());
    }

    @Test
    void delivery_progress_uses_resume_lineage_without_inventing_edges_for_isolated_history() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));

        DispatchDO isolated = dispatch(300L, 101L, 41L, DispatchStatus.SUCCEEDED,
                1_000L, 31_000L, null);
        DispatchDO paused = dispatch(301L, 101L, 41L, DispatchStatus.PAUSED,
                40_000L, 60_000L, null);
        DispatchDO resumed = dispatch(302L, 101L, 41L, DispatchStatus.RUNNING,
                70_000L, 90_000L, null);
        resumed.setResumeFromDispatchId(301L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(isolated, paused, resumed));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertEquals(3, progress.getProcessGraph().getNodes().size());
        assertEquals(1, progress.getProcessGraph().getEdges().size());
        assertEquals("CONTINUE", progress.getProcessGraph().getEdges().get(0).getType());
        assertEquals(301L, progress.getProcessGraph().getEdges().get(0).getSourceDispatchId());
        assertEquals(302L, progress.getProcessGraph().getEdges().get(0).getTargetDispatchId());
    }

    @Test
    void delivery_progress_links_each_human_round_between_formal_dispatches() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(10002L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 40014L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 40030L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));

        DispatchDO conflict = dispatch(21038L, 101L, 40044L, DispatchStatus.SUCCEEDED,
                1_000L, 121_000L, null);
        DispatchDO side = dispatch(21054L, 101L, 40044L, DispatchStatus.SUCCEEDED,
                130_000L, 140_000L, null);
        side.setResumeMode("CANONICAL_INTERACTION");
        DispatchDO rework = dispatch(21055L, 101L, 40014L, DispatchStatus.RUNNING,
                145_000L, 160_000L, null);
        rework.setResumeMode("COMMENT_REWORK");
        rework.setIdempotencyKey("interaction-rework:21054");
        DispatchDO merge = dispatch(21063L, 101L, 40030L, DispatchStatus.SUCCEEDED,
                200_000L, 260_000L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(conflict, side, rework, merge));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        when(agentDao.findById(40014L)).thenReturn(agent(40014L, "代码评审"));
        when(agentDao.findById(40030L)).thenReturn(agent(40030L, "合并发布"));
        GuidanceDO guidance = new GuidanceDO();
        guidance.setId(900L);
        guidance.setDispatchId(21054L);
        guidance.setCommentId(168284L);
        when(guidanceDao.listByWorkitem(7L, 100L)).thenReturn(List.of(guidance));
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                assignEvent(162160L, "40044", "10002", "AGENT", "HUMAN", null, null, 122_000L),
                assignEvent(162218L, "10002", "40014", "HUMAN", "AGENT", null, null, 145_000L),
                assignEvent(162263L, "40030", "10002", "AGENT", "HUMAN", null, null, 261_000L)));
        when(userDao.listByIdsIncludingDeleted(anyCollection())).thenAnswer(invocation -> {
            List<UserDO> users = new ArrayList<>();
            for (Long id : invocation.<java.util.Collection<Long>>getArgument(0)) {
                users.add(human(id, "过载", "guozai"));
            }
            return users;
        });

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(List.of("dispatch:21038", "human:assign:162160", "dispatch:21055",
                        "dispatch:21063", "human:assign:162263"),
                graph.getNodes().stream().map(node -> node.getKey()).toList());
        assertEquals(List.of(21038L, 21055L, 21063L), graph.getNodes().stream()
                .map(node -> node.getDispatchId()).filter(java.util.Objects::nonNull).toList());
        var firstHuman = graph.getNodes().get(1);
        assertEquals("过载", firstHuman.getAgentName());
        assertEquals("HUMAN", firstHuman.getStatus());
        assertEquals(168284L, graph.getNodes().get(2).getTriggerCommentId());

        assertEquals(3, graph.getEdges().size());
        var takeover = graph.getEdges().get(0);
        assertEquals("HUMAN_HANDOFF", takeover.getType());
        assertEquals(21038L, takeover.getSourceDispatchId());
        assertEquals("human:assign:162160", takeover.getTargetKey());
        var handback = graph.getEdges().get(1);
        assertEquals("COMMENT_REWORK", handback.getType());
        assertEquals("human:assign:162160", handback.getSourceKey());
        assertEquals(21055L, handback.getTargetDispatchId());
        assertEquals(168284L, handback.getCommentId());
        var secondTakeover = graph.getEdges().get(2);
        assertEquals("HUMAN_HANDOFF", secondTakeover.getType());
        assertEquals(21063L, secondTakeover.getSourceDispatchId());
        assertEquals("human:assign:162263", secondTakeover.getTargetKey());
        assertTrue(graph.getNodes().stream()
                .noneMatch(node -> node.getDispatchId() != null && node.getDispatchId() >= 21054L
                        && node.getDispatchId() < 21055L));
        assertTrue(graph.getEdges().stream().noneMatch(edge ->
                Long.valueOf(21038L).equals(edge.getSourceDispatchId())
                        && Long.valueOf(21055L).equals(edge.getTargetDispatchId())));
    }

    @Test
    void delivery_progress_prefers_explicit_assign_dispatch_ids_over_legacy_matching() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40014L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 40014L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));

        DispatchDO first = dispatch(301L, 101L, 40044L, DispatchStatus.SUCCEEDED, 1_000L, 2_000L, null);
        DispatchDO newerSameAgent = dispatch(302L, 101L, 40044L, DispatchStatus.SUCCEEDED,
                4_000L, 4_500L, null);
        DispatchDO handback = dispatch(303L, 101L, 40014L, DispatchStatus.RUNNING, 5_900L, 7_000L, null);
        handback.setResumeMode("COMMENT_REWORK");
        handback.setIdempotencyKey("interaction-rework:305");
        DispatchDO otherSameAgent = dispatch(304L, 101L, 40014L, DispatchStatus.SUCCEEDED,
                5_950L, 6_500L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(first, newerSameAgent, handback, otherSameAgent));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        when(agentDao.findById(40014L)).thenReturn(agent(40014L, "代码评审"));
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                assignEvent(1L, "40044", "10002", "AGENT", "HUMAN", 301L, null, 5_000L),
                assignEvent(2L, "10002", "40014", "HUMAN", "AGENT", null, 303L, 6_000L)));
        when(userDao.listByIdsIncludingDeleted(anyCollection())).thenReturn(List.of(human(10002L, "过载", "guozai")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(List.of("dispatch:301", "human:assign:1", "dispatch:302", "dispatch:303", "dispatch:304"),
                graph.getNodes().stream().map(node -> node.getKey()).toList());
        assertEquals(2, graph.getEdges().size());
        assertEquals(301L, graph.getEdges().get(0).getSourceDispatchId());
        assertEquals("human:assign:1", graph.getEdges().get(0).getTargetKey());
        assertEquals("human:assign:1", graph.getEdges().get(1).getSourceKey());
        assertEquals(303L, graph.getEdges().get(1).getTargetDispatchId());
        assertEquals("COMMENT_REWORK", graph.getEdges().get(1).getType());
    }

    @Test
    void delivery_progress_rejects_out_of_workitem_dispatch_ids_from_assignment_detail() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40014L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 40014L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));
        DispatchDO conflict = dispatch(301L, 101L, 40044L, DispatchStatus.SUCCEEDED, 1_000L, 2_000L, null);
        DispatchDO reassigned = dispatch(302L, 101L, 40014L, DispatchStatus.PENDING, 4_100L, 4_100L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(conflict, reassigned));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        when(agentDao.findById(40014L)).thenReturn(agent(40014L, "代码评审"));
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                assignEvent(11L, "40044", "10002", "AGENT", "HUMAN", 999L, null, 3_000L),
                assignEvent(12L, "10002", "40014", "HUMAN", "AGENT", null, 998L, 4_000L)));
        when(userDao.listByIdsIncludingDeleted(anyCollection())).thenReturn(List.of(human(10002L, "过载", "guozai")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(3, graph.getNodes().size());
        assertTrue(graph.getEdges().isEmpty());
    }

    @Test
    void delivery_progress_keeps_the_restart_edge_between_formal_dispatches() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        DispatchDO original = dispatch(301L, 101L, 41L, DispatchStatus.CANCELED, 1_000L, 2_000L, null);
        DispatchDO restarted = dispatch(302L, 101L, 41L, DispatchStatus.RUNNING, 3_000L, 4_000L, null);
        restarted.setIdempotencyKey("restart:100:1");
        restarted.setDeliverySourceDispatchId(301L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(original, restarted));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "交付数字人"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(2, graph.getNodes().size());
        assertEquals(1, graph.getEdges().size());
        assertEquals("RESTART", graph.getEdges().get(0).getType());
        assertEquals(301L, graph.getEdges().get(0).getSourceDispatchId());
        assertEquals(302L, graph.getEdges().get(0).getTargetDispatchId());
    }

    @Test
    void delivery_progress_routes_a_human_handback_over_the_restart_edge() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        DispatchDO original = dispatch(301L, 101L, 41L, DispatchStatus.CANCELED, 1_000L, 2_000L, null);
        DispatchDO restarted = dispatch(302L, 101L, 41L, DispatchStatus.RUNNING, 3_000L, 4_000L, null);
        restarted.setIdempotencyKey("restart:100:1");
        restarted.setDeliverySourceDispatchId(301L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(original, restarted));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "交付数字人"));
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                assignEvent(11L, "41", "10002", "AGENT", "HUMAN", 301L, null, 2_500L),
                assignEvent(12L, "10002", "41", "HUMAN", "AGENT", null, 302L, 3_000L)));
        when(userDao.listByIdsIncludingDeleted(anyCollection())).thenReturn(List.of(human(10002L, "过载", "guozai")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(2, graph.getEdges().size());
        assertEquals("HUMAN_HANDOFF", graph.getEdges().get(0).getType());
        assertEquals("HUMAN_RETURN", graph.getEdges().get(1).getType());
        assertEquals(302L, graph.getEdges().get(1).getTargetDispatchId());
        assertTrue(graph.getEdges().stream().noneMatch(edge -> "RESTART".equals(edge.getType())));
    }

    @Test
    void delivery_progress_draws_manual_human_return_edge_to_the_formal_dispatch() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40014L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 40014L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));
        DispatchDO conflict = dispatch(301L, 101L, 40044L, DispatchStatus.SUCCEEDED, 1_000L, 2_000L, null);
        DispatchDO reassigned = dispatch(302L, 101L, 40014L, DispatchStatus.PENDING, 4_100L, 4_100L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(conflict, reassigned));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        when(agentDao.findById(40014L)).thenReturn(agent(40014L, "代码评审"));
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                assignEvent(11L, "40044", "10002", "AGENT", "HUMAN", 301L, null, 3_000L),
                assignEvent(12L, "10002", "40014", "HUMAN", "AGENT", null, 302L, 4_000L)));
        when(userDao.listByIdsIncludingDeleted(anyCollection())).thenReturn(List.of(human(10002L, "过载", "guozai")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(3, graph.getNodes().size());
        assertEquals(2, graph.getEdges().size());
        var returned = graph.getEdges().get(1);
        assertEquals("HUMAN_RETURN", returned.getType());
        assertEquals("human:assign:11", returned.getSourceKey());
        assertEquals("dispatch:302", returned.getTargetKey());
        assertEquals(302L, returned.getTargetDispatchId());
        assertEquals("交回数字人", returned.getLabel());
    }

    @Test
    void delivery_progress_does_not_guess_ambiguous_legacy_handback_edges() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40014L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 40014L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));
        DispatchDO source = dispatch(301L, 101L, 40044L, DispatchStatus.SUCCEEDED, 1_000L, 2_000L, null);
        DispatchDO candidateA = dispatch(302L, 101L, 40014L, DispatchStatus.SUCCEEDED, 5_000L, 5_500L, null);
        DispatchDO candidateB = dispatch(303L, 101L, 40014L, DispatchStatus.SUCCEEDED, 5_500L, 5_800L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(source, candidateA, candidateB));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        when(agentDao.findById(40014L)).thenReturn(agent(40014L, "代码评审"));
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                assignEvent(1L, null, "40044", null, "AGENT", null, null, 500L),
                assignEvent(2L, "40044", "10002", "AGENT", "HUMAN", null, null, 3_000L),
                assignEvent(3L, "10002", "40014", "HUMAN", "AGENT", null, null, 6_000L)));
        when(userDao.listByIdsIncludingDeleted(anyCollection())).thenReturn(List.of(human(10002L, "过载", "guozai")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(List.of("dispatch:301", "human:assign:2", "dispatch:302", "dispatch:303"),
                graph.getNodes().stream().map(node -> node.getKey()).toList());
        assertEquals(1, graph.getEdges().size());
        assertEquals("HUMAN_HANDOFF", graph.getEdges().get(0).getType());
        assertEquals(301L, graph.getEdges().get(0).getSourceDispatchId());
    }

    @Test
    void delivery_progress_keeps_repeated_same_human_and_human_to_human_rounds_distinct() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(10002L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 40014L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));
        DispatchDO first = dispatch(301L, 101L, 40044L, DispatchStatus.SUCCEEDED, 1_000L, 4_000L, null);
        DispatchDO second = dispatch(302L, 101L, 40014L, DispatchStatus.SUCCEEDED, 6_000L, 7_000L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(first, second));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        when(agentDao.findById(40014L)).thenReturn(agent(40014L, "代码评审"));
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                assignEvent(11L, "40044", "10002", "AGENT", "HUMAN", null, null, 5_000L),
                assignEvent(12L, "10002", "10002", "HUMAN", "HUMAN", null, null, 5_500L),
                assignEvent(13L, "40014", "10002", "AGENT", "HUMAN", null, null, 8_000L)));
        when(userDao.listByIdsIncludingDeleted(anyCollection())).thenReturn(List.of(human(10002L, "过载", "guozai")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(List.of("dispatch:301", "human:assign:11", "human:assign:12", "dispatch:302", "human:assign:13"),
                graph.getNodes().stream().map(node -> node.getKey()).toList());
        assertEquals(3, graph.getNodes().stream().filter(node -> "HUMAN".equals(node.getStatus())).count());
        assertEquals(3, graph.getEdges().size());
        assertEquals("human:assign:11", graph.getEdges().get(1).getSourceKey());
        assertEquals("human:assign:12", graph.getEdges().get(1).getTargetKey());
        assertNotEquals(graph.getNodes().get(1).getKey(), graph.getNodes().get(2).getKey());
    }

    @Test
    void delivery_progress_links_different_humans_taking_over_from_each_other() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40014L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 40014L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));
        DispatchDO first = dispatch(301L, 101L, 40044L, DispatchStatus.SUCCEEDED, 1_000L, 4_000L, null);
        DispatchDO handback = dispatch(302L, 101L, 40014L, DispatchStatus.RUNNING, 7_000L, 8_000L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(first, handback));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        when(agentDao.findById(40014L)).thenReturn(agent(40014L, "代码评审"));
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                assignEvent(11L, "40044", "10002", "AGENT", "HUMAN", 301L, null, 5_000L),
                assignEvent(12L, "10002", "10003", "HUMAN", "HUMAN", null, null, 5_500L),
                assignEvent(13L, "10003", "40014", "HUMAN", "AGENT", null, 302L, 6_000L)));
        when(userDao.listByIdsIncludingDeleted(anyCollection())).thenReturn(List.of(
                human(10002L, "过载", "guozai"), human(10003L, "许仙", "xuxian")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(List.of("dispatch:301", "human:assign:11", "human:assign:12", "dispatch:302"),
                graph.getNodes().stream().map(node -> node.getKey()).toList());
        assertEquals("过载", graph.getNodes().get(1).getAgentName());
        assertEquals("许仙", graph.getNodes().get(2).getAgentName());
        assertNotEquals(graph.getNodes().get(1).getKey(), graph.getNodes().get(2).getKey());
        assertEquals(3, graph.getEdges().size());
        assertEquals("HUMAN_HANDOFF", graph.getEdges().get(0).getType());
        assertEquals(301L, graph.getEdges().get(0).getSourceDispatchId());
        assertEquals("human:assign:11", graph.getEdges().get(1).getSourceKey());
        assertEquals("human:assign:12", graph.getEdges().get(1).getTargetKey());
        assertEquals("HANDOFF", graph.getEdges().get(1).getType());
        assertEquals("human:assign:12", graph.getEdges().get(2).getSourceKey());
        assertEquals(302L, graph.getEdges().get(2).getTargetDispatchId());
        assertEquals("HUMAN_RETURN", graph.getEdges().get(2).getType());
        assertTrue(graph.getEdges().stream().noneMatch(edge ->
                Long.valueOf(301L).equals(edge.getSourceDispatchId())
                        && Long.valueOf(302L).equals(edge.getTargetDispatchId())));
    }

    @Test
    void delivery_progress_distinguishes_a_human_and_an_agent_sharing_one_numeric_id() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40014L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 40014L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));
        DispatchDO conflict = dispatch(301L, 101L, 40044L, DispatchStatus.SUCCEEDED, 1_000L, 4_000L, null);
        DispatchDO sameIdAgentHandback = dispatch(302L, 101L, 40014L, DispatchStatus.RUNNING,
                7_000L, 8_000L, null);
        DispatchDO pureAgentHandoff = dispatch(303L, 101L, 40044L, DispatchStatus.PENDING,
                8_500L, 8_500L, null);
        pureAgentHandoff.setIdempotencyKey("handoff:302");
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                conflict, sameIdAgentHandback, pureAgentHandoff));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        when(agentDao.findById(40014L)).thenReturn(agent(40014L, "数字员工四百一十四"));
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                assignEvent(11L, "40044", "40014", "AGENT", "HUMAN", 301L, null, 5_000L),
                assignEvent(12L, "40014", "40014", "HUMAN", "AGENT", null, 302L, 6_000L)));
        when(userDao.listByIdsIncludingDeleted(anyCollection())).thenReturn(List.of(
                human(40014L, "人类四百一十四", "human414")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(List.of("dispatch:301", "human:assign:11", "dispatch:302", "dispatch:303"),
                graph.getNodes().stream().map(node -> node.getKey()).toList());
        assertEquals("人类四百一十四", graph.getNodes().get(1).getAgentName());
        assertEquals("HUMAN", graph.getNodes().get(1).getStatus());
        assertEquals("数字员工四百一十四", graph.getNodes().get(2).getAgentName());
        assertEquals(3, graph.getEdges().size());
        assertEquals("human:assign:11", graph.getEdges().get(1).getSourceKey());
        assertEquals(302L, graph.getEdges().get(1).getTargetDispatchId());
        assertEquals("HUMAN_RETURN", graph.getEdges().get(1).getType());
        assertEquals("HANDOFF", graph.getEdges().get(2).getType());
        assertEquals(302L, graph.getEdges().get(2).getSourceDispatchId());
        assertEquals(303L, graph.getEdges().get(2).getTargetDispatchId());
    }

    @Test
    void delivery_progress_ignores_untyped_malformed_and_non_assignment_events() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40044L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 40044L, DispatchStatus.SUCCEEDED, 1_000L, 2_000L, null)));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        WorkitemEventDO statusChange = assignEvent(1L, "40044", "10002", "AGENT", "HUMAN", null, null, 500L);
        statusChange.setEventType("STATUS_CHANGE");
        WorkitemEventDO noDetail = assignEvent(2L, "40044", "10002", null, null, null, null, 600L);
        noDetail.setDetailJson(null);
        WorkitemEventDO unknownTypes = assignEvent(3L, "40044", "10002", "ROBOT", "ORACLE", null, null, 700L);
        WorkitemEventDO malformed = assignEvent(4L, "40044", "10002", "AGENT", "HUMAN", null, null, 800L);
        malformed.setDetailJson("{oops");
        WorkitemEventDO unresolvedRef = assignEvent(5L, "not-a-number", "10002", "AGENT", "HUMAN", null, null, 900L);
        WorkitemEventDO malformedId = assignEvent(6L, "40044", "10002", "AGENT", "HUMAN", null, null, 950L);
        malformedId.setDetailJson("{\"fromType\":\"AGENT\",\"toType\":\"HUMAN\",\"fromDispatchId\":\"abc\"}");
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                statusChange, noDetail, unknownTypes, malformed, unresolvedRef, malformedId));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(List.of("dispatch:301"), graph.getNodes().stream().map(node -> node.getKey()).toList());
        assertTrue(graph.getEdges().isEmpty());
    }

    @Test
    void delivery_progress_keeps_a_human_round_without_timestamp_unlinked_and_named_by_fallback() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(10002L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 40044L, DispatchStatus.SUCCEEDED, 1_000L, 2_000L, null)));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        WorkitemEventDO event = assignEvent(11L, "40044", "10002", "AGENT", "HUMAN", null, null, 0L);
        event.setGmtCreate(null);
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(event));
        when(userDao.listByIdsIncludingDeleted(anyCollection())).thenReturn(List.of(human(10002L, null, null)));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(List.of("dispatch:301", "human:assign:11"),
                graph.getNodes().stream().map(node -> node.getKey()).toList());
        var humanNode = graph.getNodes().get(1);
        assertEquals("HUMAN", humanNode.getAgentNameFallback());
        assertEquals("真人", humanNode.getAgentName());
        assertNull(humanNode.getStartedAt());
        assertTrue(graph.getEdges().isEmpty());
    }

    @Test
    void delivery_progress_does_not_turn_creator_assignment_into_a_handoff_round() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(10002L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 40044L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "代码冲突解决")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 40044L, DispatchStatus.SUCCEEDED, 1_000L, 2_000L, null)));
        when(agentDao.findById(40044L)).thenReturn(agent(40044L, "代码冲突解决"));
        when(eventDao.listAssignEventsByWorkitemIds(7L, List.of(100L))).thenReturn(List.of(
                assignEvent(11L, null, "10002", null, "HUMAN", null, null, 500L)));
        when(userDao.findByIdIncludingDeleted(10002L)).thenReturn(human(10002L, "过载", "guozai"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(List.of("dispatch:301", "human:10002"),
                graph.getNodes().stream().map(node -> node.getKey()).toList());
        assertEquals(1, graph.getEdges().size());
    }

    @Test
    void delivery_progress_falls_back_to_tail_human_handoff_without_assign_events() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(11L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 1_000L, 121_000L, null)));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "交付数字人"));
        when(userDao.findByIdIncludingDeleted(11L)).thenReturn(human(11L, "需求方", "requester"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var graph = progress.getProcessGraph();
        assertEquals(2, graph.getNodes().size());
        assertEquals("human:11", graph.getNodes().get(1).getKey());
        assertEquals("HUMAN", graph.getNodes().get(1).getStatus());
        assertEquals(1, graph.getEdges().size());
        assertEquals("HUMAN_HANDOFF", graph.getEdges().get(0).getType());
        assertEquals(301L, graph.getEdges().get(0).getSourceDispatchId());
    }

    @Test
    void interactionReworkAssignmentRecordsTheTargetDispatchId() {
        WorkitemDO reviewerOwned = assignableWorkitem();
        reviewerOwned.setAssigneeType("HUMAN");
        reviewerOwned.setAssigneeRef(77L);
        WorkitemDO stepRebound = assignableWorkitem();
        stepRebound.setVersion(4);
        stepRebound.setSdlcId(810L);
        stepRebound.setCurrentStepId(812L);
        stepRebound.setAssigneeType("HUMAN");
        stepRebound.setAssigneeRef(77L);
        when(workitemDao.findById(500L)).thenReturn(reviewerOwned, stepRebound);
        when(workitemDao.updateSdlcAndStep(500L, 100L, 810L, 812L, 3, 0L)).thenReturn(1);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 40013L, 4, 0L)).thenReturn(1);

        service.rebindForInteractionRework(100L, 500L, 40013L, 810L, 812L, 0L, 9001L);

        verify(eventDao).insert(argThat((WorkitemEventDO event) -> {
            if (!"ASSIGN".equals(event.getEventType()) || event.getDetailJson() == null) {
                return false;
            }
            com.aliyun.autowonder.json.JSONObject detail =
                    com.aliyun.autowonder.json.JSON.parseObject(event.getDetailJson());
            return "HUMAN".equals(detail.getString("fromType"))
                    && "AGENT".equals(detail.getString("toType"))
                    && Long.valueOf(9001L).equals(detail.getLong("toDispatchId"));
        }));
    }

    @Test
    void delivery_progress_marks_agent_internal_sdlc_done_when_dispatch_succeeds() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与建分支"),
                step(102L, 10L, 2, "编码实现"),
                step(103L, 10L, 3, "自测"),
                step(104L, 10L, 4, "推送分支并交接")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 1_000L, 121_000L, null)
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AutoWonder前后端1号开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        AgentDeliveryProgressVO agent = progress.getAgents().get(0);
        assertEquals("finished", agent.getStatus());
        assertEquals(List.of("done", "done", "done", "done"),
                agent.getSteps().stream().map(DeliveryStepVO::getStatus).toList());
    }

    @Test
    void delivery_progress_keeps_future_steps_pending_after_successful_handoff() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(11L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        SdlcStepDO future = step(103L, 10L, 3, "Publication approval");
        future.setGatePolicyJson("{\"humanApprovalRequired\":true}");
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "Generate"),
                step(102L, 10L, 2, "Verify and hand off"), future)));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 1_000L, 121_000L, null)));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 301L, 41L, "step.started", 1, "Generate", 1_000L, "Generate"),
                runtimeEvent(2L, 301L, 41L, "step.completed", 1, "Generate", 61_000L, "Generated"),
                runtimeEvent(3L, 301L, 41L, "step.started", 2, "Verify and hand off", 62_000L, "Verify"),
                runtimeEvent(4L, 301L, 41L, "step.completed", 2, "Verify and hand off", 121_000L, "Handed off")));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "Delivery worker"));

        AgentDeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L).getAgents().get(0);

        assertEquals(List.of("done", "done", "pending"),
                progress.getSteps().stream().map(DeliveryStepVO::getStatus).toList());
        assertTrue(progress.getSteps().get(2).getAttempts().isEmpty());
        assertNull(progress.getSteps().get(2).getDurationMs());
    }

    @Test
    void delivery_progress_keeps_runtime_step_details_after_single_dispatch_succeeds() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与评论"),
                step(102L, 10L, 2, "编码实现"),
                step(103L, 10L, 3, "自测")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 1_000L, 301_000L, null)
        ));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 301L, 41L, "step.started", 1, "需求分析与评论", 1_000L, "读取工单"),
                runtimeEvent(2L, 301L, 41L, "step.completed", 1, "需求分析与评论", 61_000L, "发布分析评论"),
                runtimeEvent(3L, 301L, 41L, "step.started", 2, "编码实现", 62_000L, "开始编码"),
                runtimeEvent(4L, 301L, 41L, "agent.progress", 2, "编码实现", 120_000L, "提交修复代码"),
                runtimeEvent(5L, 301L, 41L, "step.completed", 2, "编码实现", 181_000L, "编码完成"),
                runtimeEvent(6L, 301L, 41L, "step.started", 3, "自测", 182_000L, "运行测试"),
                runtimeEvent(7L, 301L, 41L, "step.completed", 3, "自测", 240_000L, "测试通过")
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        AgentDeliveryProgressVO agent = progress.getAgents().get(0);
        assertEquals("finished", agent.getStatus());
        assertEquals(List.of("done", "done", "done"),
                agent.getSteps().stream().map(DeliveryStepVO::getStatus).toList());
        DeliveryStepVO coding = agent.getSteps().get(1);
        assertEquals("AW全栈开发", coding.getAgentName());
        assertNotNull(coding.getSubSteps());
        assertTrue(coding.getSubSteps().stream().anyMatch(sub -> "提交修复代码".equals(sub.getName())));
        assertTrue(coding.getSubSteps().stream().allMatch(sub -> "done".equals(sub.getStatus())));
    }

    @Test
    void delivery_progress_uses_runtime_step_events_within_single_agent_dispatch() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与建分支"),
                step(102L, 10L, 2, "编码实现"),
                step(103L, 10L, 3, "自测"),
                step(104L, 10L, 4, "推送分支并交接")
        )));
        DispatchDO historical = dispatch(300L, 102L, 41L, DispatchStatus.SUCCEEDED, 500L, 900L, null);
        historical.setExecutorId(59L);
        DispatchDO current = dispatch(301L, 101L, 41L, DispatchStatus.RUNNING, 1_000L, 301_000L, null);
        current.setExecutorId(60L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(historical, current));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 301L, 41L, "step.started", 1, "需求分析与建分支", 1_000L, null),
                runtimeEvent(2L, 301L, 41L, "step.completed", 1, "需求分析与建分支", 61_000L, null),
                runtimeEvent(3L, 301L, 41L, "step.started", 2, "编码实现", 62_000L, null),
                runtimeEvent(4L, 301L, 41L, "step.completed", 2, "编码实现", 181_000L, null),
                runtimeEvent(5L, 301L, 41L, "step.started", 3, "自测", 182_000L, null),
                runtimeEvent(6L, 301L, 41L, "agent.progress", 3, "自测", 240_000L, "运行测试")
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AutoWonder前后端1号开发"));
        ExecutorDO previousRunner = new ExecutorDO();
        previousRunner.setId(59L);
        previousRunner.setName("runner-previous");
        when(executorDao.findById(59L)).thenReturn(previousRunner);
        ExecutorDO currentRunner = new ExecutorDO();
        currentRunner.setId(60L);
        currentRunner.setName("runner-current");
        when(executorDao.findById(60L)).thenReturn(currentRunner);

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        AgentDeliveryProgressVO agent = progress.getAgents().get(0);
        assertEquals("active", agent.getStatus());
        assertEquals("运行测试", agent.getCurrentActivity());
        assertEquals(List.of("done", "done", "active", "pending"),
                agent.getSteps().stream().map(DeliveryStepVO::getStatus).toList());
        assertTrue(agent.getSteps().get(2).getSubSteps().stream()
                .anyMatch(sub -> "运行测试".equals(sub.getName())));
        assertEquals("active", agent.getSteps().get(2).getSubSteps().get(
                agent.getSteps().get(2).getSubSteps().size() - 1).getStatus());
        // 步骤 102 有历史入口 dispatch 300，但运行状态来自 dispatch 301：展示当前执行器
        DeliveryStepVO coding = agent.getSteps().get(1);
        assertEquals(60L, coding.getExecutorId());
        assertEquals("runner-current", coding.getExecutorName());
        // 历史 attempts 保留各自的执行器
        assertEquals("runner-previous", coding.getAttempts().get(0).getExecutorName());
        // 步骤 103 没有入口 dispatch：执行器同样来自 dispatch 301
        DeliveryStepVO selfTest = agent.getSteps().get(2);
        assertEquals(60L, selfTest.getExecutorId());
        assertEquals("runner-current", selfTest.getExecutorName());
    }

    @Test
    void delivery_progress_hides_mojibake_runtime_messages_and_labels_gate_events() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "分析与分支准备")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.RUNNING, 1_000L, 301_000L, null)
        ));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 301L, 41L, "step.started", 1, "分析与分支准备",
                        1_000L, "�Ķ�������ǰ��������׼�������ͷ�֧��"),
                runtimeEvent(2L, 301L, 41L, "step.completion_requested", 1, "分析与分支准备",
                        2_000L, null),
                runtimeEvent(3L, 301L, 41L, "step.gate_started", 1, "分析与分支准备",
                        3_000L, null),
                runtimeEvent(4L, 301L, 41L, "step.gate_finished", 1, "分析与分支准备",
                        4_000L, null),
                runtimeEvent(5L, 301L, 41L, "agent.progress", 1, "分析与分支准备",
                        5_000L, "正常进度")
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var subStepNames = progress.getAgents().get(0).getSteps().get(0).getSubSteps().stream()
                .map(com.aliyun.autowonder.workitem.dto.SubStepVO::getName)
                .toList();
        assertEquals(List.of("开始执行", "请求完成", "开始校验", "校验完成", "正常进度"), subStepNames);
        assertTrue(subStepNames.stream().noneMatch(name -> name.contains("�") || name.startsWith("step.")));
    }

    @Test
    void delivery_progress_hides_mojibake_current_activity() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.RUNNING, 1_000L, 301_000L, null)
        ));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 301L, 41L, "agent.progress", 1, "编码实现",
                        5_000L, "正在运行测试"),
                runtimeEvent(2L, 301L, 41L, "agent.progress", 1, "编码实现",
                        6_000L, "运行测试\uFFFD\uFFFD\uFFFD\uFFFD")
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        AgentDeliveryProgressVO agent = progress.getAgents().get(0);
        assertEquals("正在运行测试", agent.getCurrentActivity());
    }

    @Test
    void delivery_progress_current_activity_null_when_only_mojibake_reported() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.RUNNING, 1_000L, 301_000L, null)
        ));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 301L, 41L, "agent.progress", 1, "编码实现",
                        5_000L, "\uFFFD\uFFFD\uFFFD\uFFFD\u0432\uFFFD\uFFFD\uFFFD"),
                runtimeEvent(2L, 301L, 41L, "agent.progress", 1, "编码实现",
                        6_000L, "\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD")
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        AgentDeliveryProgressVO agent = progress.getAgents().get(0);
        assertNull(agent.getCurrentActivity());
    }

    @Test
    void delivery_progress_marks_rerun_worker_active_even_when_not_current_assignee() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(102L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(9L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与评论"),
                step(102L, 10L, 2, "编码实现")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 102L, 41L, DispatchStatus.RUNNING, 1_000L, 61_000L, null)
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        AgentDeliveryProgressVO agent = progress.getAgents().get(0);
        assertEquals("AW全栈开发", agent.getAgentName());
        assertEquals("active", agent.getStatus());
        assertEquals("active", agent.getSteps().get(1).getStatus());
    }

    @Test
    void delivery_progress_exposes_latest_workflow_plan_without_overwriting_execution_status() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(102L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        SdlcStepDO analysis = step(101L, 10L, 1, "需求分析");
        analysis.setCode("analysis");
        SdlcStepDO coding = step(102L, 10L, 2, "编码实现");
        coding.setCode("coding");
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(analysis, coding)));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 102L, 41L, DispatchStatus.RUNNING, 1_000L, 30_000L, null)
        ));
        DispatchRuntimeEventDO oldPlan = runtimeEvent(1L, 301L, 41L,
                "workflow.plan_applied", null, null, 1_000L, null);
        oldPlan.setDetailJson("{\"revision\":1,\"targetStepId\":\"analysis\"," +
                "\"steps\":[{\"stepKey\":\"analysis\",\"name\":\"需求分析\",\"planStatus\":\"RUN\"}]}");
        DispatchRuntimeEventDO latestPlan = runtimeEvent(2L, 301L, 41L,
                "workflow.plan_applied", null, null, 2_000L, null);
        latestPlan.setDetailJson("{\"revision\":2,\"targetStepId\":\"coding\",\"reason\":\"实现方式变化\"," +
                "\"sourceGuidanceIds\":[184],\"steps\":[" +
                "{\"stepKey\":\"analysis\",\"name\":\"需求分析\",\"planStatus\":\"REUSED\",\"sourceAttempt\":1}," +
                "{\"stepKey\":\"coding\",\"name\":\"编码实现\",\"planStatus\":\"RUN\"}]}");
        stubProgressEvents(List.of(oldPlan, latestPlan,
                runtimeEvent(3L, 301L, 41L, "step.started", 2, "编码实现", 3_000L, null)));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "开发 Dev"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertNotNull(progress.getWorkflowPlan());
        assertEquals(2, progress.getWorkflowPlan().getRevision());
        assertEquals("实现方式变化", progress.getWorkflowPlan().getReason());
        assertEquals(List.of(184L), progress.getWorkflowPlan().getSourceGuidanceIds());
        assertEquals(List.of("REUSED", "RUN"), progress.getWorkflowPlan().getSteps().stream()
                .map(com.aliyun.autowonder.workitem.dto.WorkflowPlanStepVO::getPlanStatus).toList());
        AgentDeliveryProgressVO agent = progress.getAgents().get(0);
        assertEquals("REUSED", agent.getSteps().get(0).getPlanStatus());
        assertEquals(Integer.valueOf(1), agent.getSteps().get(0).getSourceAttempt());
        assertEquals("RUN", agent.getSteps().get(1).getPlanStatus());
        assertEquals("active", agent.getSteps().get(1).getStatus());
    }

    @Test
    void delivery_progress_marks_agent_internal_sdlc_done_after_retry_success() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);

        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与建分支"),
                step(102L, 10L, 2, "编码实现")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.FAILED, 1_000L, 61_000L, "transient"),
                dispatch(302L, 101L, 41L, DispatchStatus.SUCCEEDED, 70_000L, 121_000L, null)
        ));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 301L, 41L, "step.started", 1, "需求分析与建分支", 1_000L, "旧 attempt 开始"),
                runtimeEvent(2L, 301L, 41L, "step.failed", 1, "需求分析与建分支", 61_000L, "旧 attempt 失败"),
                runtimeEvent(3L, 302L, 41L, "step.started", 1, "需求分析与建分支", 70_000L, "重试开始"),
                runtimeEvent(4L, 302L, 41L, "step.completed", 1, "需求分析与建分支", 91_000L, "重试分析完成"),
                runtimeEvent(5L, 302L, 41L, "step.started", 2, "编码实现", 92_000L, "重试编码开始"),
                runtimeEvent(6L, 302L, 41L, "step.completed", 2, "编码实现", 121_000L, "重试编码完成")
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AutoWonder前后端1号开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        AgentDeliveryProgressVO agent = progress.getAgents().get(0);
        assertEquals("finished", agent.getStatus());
        assertEquals(List.of("done", "done"),
                agent.getSteps().stream().map(DeliveryStepVO::getStatus).toList());
        assertEquals(2, agent.getSteps().get(0).getAttempts().size());
        assertTrue(agent.getSteps().get(0).getSubSteps().stream()
                .noneMatch(sub -> "旧 attempt 失败".equals(sub.getName()) || "failed".equals(sub.getStatus())));
        assertTrue(agent.getSteps().get(1).getSubSteps().stream()
                .anyMatch(sub -> "重试编码完成".equals(sub.getName())));
        assertTrue(agent.getSteps().get(1).getSubSteps().stream()
                .allMatch(sub -> "done".equals(sub.getStatus())));
    }

    @Test
    void delivery_progress_uses_latest_running_attempt_instead_of_previous_failure() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与评论"),
                step(102L, 10L, 2, "编码实现")
        )));
        DispatchDO latest = dispatch(302L, 101L, 41L, DispatchStatus.RUNNING,
                70_000L, 90_000L, null);
        latest.setExecutorId(51L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.FAILED, 1_000L, 61_000L, "transient"),
                latest
        ));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 301L, 41L, "step.started", 1, "需求分析与评论", 1_000L, "旧 attempt 开始"),
                runtimeEvent(2L, 301L, 41L, "step.failed", 1, "需求分析与评论", 61_000L, "旧 attempt 失败"),
                runtimeEvent(3L, 302L, 41L, "step.started", 1, "需求分析与评论", 70_000L, "本轮重跑")
        ));
        when(presenceManager.isExecutorOnline(51L)).thenReturn(true);
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        AgentDeliveryProgressVO agent = service.getDeliveryProgress(100L, 7L).getAgents().get(0);

        assertEquals("active", agent.getStatus());
        assertEquals("active", agent.getSteps().get(0).getStatus());
        assertTrue(agent.getSteps().get(0).getSubSteps().stream()
                .noneMatch(sub -> "旧 attempt 失败".equals(sub.getName()) || "failed".equals(sub.getStatus())));
        var attempts = agent.getSteps().get(0).getAttempts();
        assertFalse(attempts.get(0).getCanPause());
        assertTrue(attempts.get(1).getCanPause());
        assertFalse(attempts.get(1).getCanContinue());
    }

    @Test
    void delivery_progress_keeps_requeued_pending_attempt_authoritative_after_runtime_failed_event() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与评论"),
                step(102L, 10L, 2, "编码实现")
        )));
        DispatchDO pending = dispatch(302L, 101L, 41L, DispatchStatus.PENDING,
                70_000L, 90_000L, null);
        pending.setExecutorId(51L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(pending));
        DispatchRuntimeEventDO failover = runtimeEvent(3L, 302L, 41L,
                "dispatch.executor_failover", 1, "需求分析与评论", 90_000L,
                "Runtime 51 失败，正在切换其他 Runtime");
        failover.setError("Runtime 51 · agent_error.provider_quota_limit · quota exhausted");
        stubProgressEvents(List.of(
                runtimeEvent(1L, 302L, 41L, "step.started", 1, "需求分析与评论", 70_000L, "开始"),
                runtimeEvent(2L, 302L, 41L, "agent.message", 1, "需求分析与评论", 80_000L, "准备上下文"),
                failover
        ));
        when(presenceManager.isExecutorOnline(51L)).thenReturn(true);
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        AgentDeliveryProgressVO agent = service.getDeliveryProgress(100L, 7L).getAgents().get(0);

        assertEquals("active", agent.getStatus());
        assertEquals("active", agent.getSteps().get(0).getStatus());
        DispatchAttemptVO attempt = agent.getSteps().get(0).getAttempts().get(0);
        assertEquals(DispatchStatus.PENDING, attempt.getStatus());
        assertEquals("Runtime 51 · agent_error.provider_quota_limit · quota exhausted", attempt.getError());
        assertFalse(attempt.getCanPause());
        assertFalse(attempt.getCanContinue());
    }

    @Test
    void delivery_progress_marks_stuck_running_attempt_failed_when_latest_runtime_event_failed() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与评论")
        )));
        DispatchDO running = dispatch(302L, 101L, 41L, DispatchStatus.RUNNING,
                70_000L, 90_000L, null);
        running.setExecutorId(51L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(running));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 302L, 41L, "step.started", 1, "需求分析与评论", 70_000L, "开始"),
                runtimeEvent(2L, 302L, 41L, "step.failed", 1, "需求分析与评论", 90_000L, "missing completion request"),
                runtimeEvent(3L, 302L, 41L, "step.timing", 1, "需求分析与评论", 91_000L, null),
                runtimeEvent(4L, 302L, 41L, "operation.timing", 1, "需求分析与评论", 92_000L, null)
        ));
        when(presenceManager.isExecutorOnline(51L)).thenReturn(true);
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        AgentDeliveryProgressVO agent = service.getDeliveryProgress(100L, 7L).getAgents().get(0);

        assertEquals("failed", agent.getStatus());
        assertEquals("failed", agent.getSteps().get(0).getStatus());
        DispatchAttemptVO attempt = agent.getSteps().get(0).getAttempts().get(0);
        assertEquals(DispatchStatus.FAILED, attempt.getStatus());
        assertEquals("missing completion request", attempt.getError());
        assertFalse(attempt.getCanPause());
    }

    @Test
    void delivery_progress_clears_previous_executor_failure_after_same_dispatch_failover() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "Analysis"), step(102L, 10L, 2, "Implementation"))));
        DispatchDO running = dispatch(302L, 101L, 41L, DispatchStatus.RUNNING, 1_000L, 90_000L, null);
        running.setExecutorId(52L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(running));
        var failed = runtimeEvent(2L, 302L, 41L, "step.failed", 2, "Implementation", 80_000L, "old failure");
        failed.setError("old executor quota exhausted");
        var failover = runtimeEvent(3L, 302L, 41L, "dispatch.executor_failover", 1, "Analysis", 90_000L, "retrying");
        failover.setError("Runtime 51 quota exhausted");
        stubProgressEvents(List.of(
                runtimeEvent(1L, 302L, 41L, "step.started", 2, "Implementation", 1_000L, "old start"),
                failed, failover));
        when(presenceManager.isExecutorOnline(52L)).thenReturn(true);
        when(agentDao.findById(41L)).thenReturn(agent(41L, "Developer"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        var attempt = progress.getExecutions().get(0);
        assertEquals(DispatchStatus.RUNNING, attempt.getStatus());
        assertNull(attempt.getError());
        assertTrue(attempt.getCanPause());
        var agent = progress.getAgents().get(0);
        assertEquals("active", agent.getStatus());
        assertEquals(List.of("active", "pending"), agent.getSteps().stream().map(DeliveryStepVO::getStatus).toList());
        assertTrue(agent.getSteps().stream().allMatch(s -> s.getError() == null));
        assertTrue(agent.getSteps().stream().filter(s -> s.getSubSteps() != null)
                .flatMap(s -> s.getSubSteps().stream())
                .noneMatch(s -> "failed".equals(s.getStatus())));
    }

    @Test
    void delivery_progress_uses_latest_started_event_after_same_dispatch_restarts() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "获取上下文与评论"),
                step(102L, 10L, 2, "测试验证")
        )));
        DispatchDO running = dispatch(302L, 101L, 41L, DispatchStatus.RUNNING,
                70_000L, 90_000L, null);
        running.setExecutorId(51L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(running));
        stubProgressEvents(List.of(
                runtimeEvent(1L, 302L, 41L, "step.started", 1, "获取上下文与评论", 70_000L, "第一次启动"),
                runtimeEvent(2L, 302L, 41L, "step.failed", 1, "获取上下文与评论", 75_000L, "旧执行失败"),
                runtimeEvent(3L, 302L, 41L, "step.started", 1, "获取上下文与评论", 80_000L, "恢复后重新启动")
        ));
        when(presenceManager.isExecutorOnline(51L)).thenReturn(true);
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW测试工程师"));

        AgentDeliveryProgressVO agent = service.getDeliveryProgress(100L, 7L).getAgents().get(0);

        assertEquals("active", agent.getStatus());
        assertEquals("active", agent.getSteps().get(0).getStatus());
        var subSteps = agent.getSteps().get(0).getSubSteps();
        assertEquals("恢复后重新启动", subSteps.get(subSteps.size() - 1).getName());
        assertEquals("active", subSteps.get(subSteps.size() - 1).getStatus());
    }

    @Test
    void delivery_progress_prefers_latest_paused_dispatch_over_started_runtime_event() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "需求分析与评论"),
                step(102L, 10L, 2, "编码实现")
        )));
        DispatchDO paused = dispatch(302L, 101L, 41L, DispatchStatus.PAUSED,
                70_000L, 90_000L, null);
        paused.setExecutorId(51L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(paused));
        stubProgressEvents(List.of(
                runtimeEvent(3L, 302L, 41L, "step.started", 2, "编码实现", 70_000L, "正在编码")
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AW全栈开发"));

        AgentDeliveryProgressVO agent = service.getDeliveryProgress(100L, 7L).getAgents().get(0);

        assertEquals("paused", agent.getStatus());
        assertEquals("paused", agent.getSteps().get(1).getStatus());
        var attempt = agent.getSteps().get(0).getAttempts().get(0);
        assertFalse(attempt.getCanPause());
        assertTrue(attempt.getCanContinue());

        paused.setStatus(DispatchStatus.FAILED);
        paused.setError("runtime failed after last progress event");
        agent = service.getDeliveryProgress(100L, 7L).getAgents().get(0);

        assertEquals("failed", agent.getStatus());
        assertEquals("failed", agent.getSteps().get(1).getStatus());
        attempt = agent.getSteps().get(0).getAttempts().get(0);
        assertFalse(attempt.getCanPause());
        assertTrue(attempt.getCanContinue());
    }

    @Test
    void delivery_progress_offers_continue_only_for_latest_failed_worker_attempt() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.FAILED, 1_000L, 61_000L, "quota"),
                dispatch(302L, 101L, 41L, DispatchStatus.FAILED, 70_000L, 121_000L, "quota")
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "AutoWonder前后端1号开发"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        List<com.aliyun.autowonder.workitem.dto.DispatchAttemptVO> attempts = progress.getAgents()
                .get(0).getSteps().get(0).getAttempts();
        // Same-step historical attempts forward to the latest formal execution.
        assertTrue(attempts.get(0).getCanContinue());
        assertEquals(302L, attempts.get(0).getControl().getResume().getTargetDispatchId());
        assertTrue(attempts.get(1).getCanContinue());
    }

    @Test
    void delivery_progress_exposes_dispatch_resume_mode_on_attempts() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        DispatchDO interaction = dispatch(303L, 101L, 41L, DispatchStatus.RUNNING,
                1_000L, 61_000L, null);
        interaction.setAgentId(null);
        interaction.setResumeMode("SIDE_INTERACTION");
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(interaction));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertEquals("SIDE_INTERACTION", progress.getSteps().get(0)
                .getAttempts().get(0).getResumeMode());
    }

    @Test
    void delivery_progress_compat_steps_prefer_formal_active_sdlc_over_interaction_active_worker() {
        assertFormalStepWinsOverInteractionActiveWorker(DispatchStatus.RUNNING, "active");
    }

    @Test
    void delivery_progress_compat_steps_prefer_formal_paused_sdlc_over_interaction_active_worker() {
        assertFormalStepWinsOverInteractionActiveWorker(DispatchStatus.PAUSED, "paused");
    }

    @Test
    void delivery_progress_compat_steps_prefer_formal_failed_sdlc_over_interaction_active_worker() {
        assertFormalStepWinsOverInteractionActiveWorker(DispatchStatus.FAILED, "failed");
    }

    private void assertFormalStepWinsOverInteractionActiveWorker(String formalStatus, String expectedStepStatus) {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcResolver.resolveSdlcId(7L, 42L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        DispatchDO interaction = dispatch(303L, 101L, 42L, DispatchStatus.RUNNING,
                70_000L, 121_000L, null);
        interaction.setResumeMode("SIDE_INTERACTION");
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                interaction,
                dispatch(302L, 101L, 41L, formalStatus, 1_000L, 61_000L, null)
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "Formal Worker"));
        when(agentDao.findById(42L)).thenReturn(agent(42L, "Mentioned Worker"));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertEquals("Formal Worker", progress.getSteps().get(0).getAgentName());
        assertEquals(expectedStepStatus, progress.getSteps().get(0).getStatus());
    }

    @Test
    void delivery_progress_keeps_retry_pause_available_while_online() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        DispatchDO pausing = dispatch(301L, 101L, 41L, DispatchStatus.PAUSING,
                1_000L, 61_000L, null);
        pausing.setExecutorId(51L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(pausing));
        when(presenceManager.isExecutorOnline(51L)).thenReturn(true);
        when(agentDao.findById(41L)).thenReturn(agent(41L, "worker"));

        var attempt = service.getDeliveryProgress(100L, 7L).getAgents()
                .get(0).getSteps().get(0).getAttempts().get(0);

        // PAUSING is a status the user can end, not pause again.
        assertFalse(attempt.getCanPause());
        assertFalse(attempt.getCanContinue());
        assertTrue(attempt.getControl().getEnd().isAllowed());

        pausing.setStatus(DispatchStatus.PAUSE_FAILED);
        attempt = service.getDeliveryProgress(100L, 7L).getAgents()
                .get(0).getSteps().get(0).getAttempts().get(0);
        assertTrue(attempt.getCanPause());
        assertFalse(attempt.getCanContinue());
    }

    @Test
    void delivery_progress_does_not_offer_pause_or_continue_for_offline_executor() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(101L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L, 41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(
                step(101L, 10L, 1, "编码实现")
        )));
        DispatchDO pausing = dispatch(301L, 101L, 41L, DispatchStatus.PAUSING,
                1_000L, 61_000L, null);
        pausing.setExecutorId(51L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(pausing));
        when(presenceManager.isExecutorOnline(51L)).thenReturn(false);
        when(agentDao.findById(41L)).thenReturn(agent(41L, "worker"));

        var attempt = service.getDeliveryProgress(100L, 7L).getAgents()
                .get(0).getSteps().get(0).getAttempts().get(0);

        assertFalse(attempt.getCanPause());
        assertFalse(attempt.getCanContinue());
        assertTrue(attempt.getControl().getEnd().isAllowed());

        pausing.setStatus(DispatchStatus.PAUSE_FAILED);
        attempt = service.getDeliveryProgress(100L, 7L).getAgents()
                .get(0).getSteps().get(0).getAttempts().get(0);
        assertFalse(attempt.getCanPause());
        assertFalse(attempt.getCanContinue());
    }

    @Test
    void participants_include_full_squad_members_and_executor_online_state() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(20L);
        w.setCurrentStepId(202L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(42L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcStepDao.listBySdlc(20L)).thenReturn(new ArrayList<>(List.of(step(202L, 20L, 1, "修复意见"))));
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 101L, 41L, DispatchStatus.SUCCEEDED, 1_000L, 121_000L, null),
                dispatch(302L, 202L, 42L, DispatchStatus.RUNNING, 200_000L, 240_000L, null)
        ));

        SquadMemberDO linked = squadMember(501L, 900L, 42L);
        when(squadMemberDao.listByAgent(42L)).thenReturn(List.of(linked));
        when(squadMemberDao.listByAgent(41L)).thenReturn(List.of(linked));
        when(squadMemberDao.listBySquad(900L)).thenReturn(List.of(
                squadMember(501L, 900L, 41L),
                squadMember(502L, 900L, 42L),
                squadMember(503L, 900L, 43L)
        ));
        when(agentDao.findById(41L)).thenReturn(agent(41L, "Agent Dev"));
        when(agentDao.findById(42L)).thenReturn(agent(42L, "Agent CR"));
        when(agentDao.findById(43L)).thenReturn(agent(43L, "Agent Testing"));
        when(executorDao.listByAgent(7L, 41L)).thenReturn(List.of(executor(701L, 41L, "OFFLINE")));
        when(executorDao.listByAgent(7L, 42L)).thenReturn(List.of(executor(702L, 42L, "OFFLINE")));
        when(executorDao.listByAgent(7L, 43L)).thenReturn(List.of(executor(703L, 43L, "BUSY")));
        when(presenceManager.isExecutorOnline(701L)).thenReturn(false);
        when(presenceManager.isExecutorOnline(702L)).thenReturn(true);
        when(presenceManager.isExecutorOnline(703L)).thenReturn(true);

        List<ParticipantVO> participants = service.getParticipants(100L, 7L);

        assertEquals(3, participants.size());
        assertEquals("Agent Dev", participants.get(0).getName());
        assertEquals("41", participants.get(0).getDisplayId());
        assertFalse(participants.get(0).isOnline());
        assertEquals("OFFLINE", participants.get(0).getExecutorStatus());
        assertEquals("Agent CR", participants.get(1).getName());
        assertTrue(participants.get(1).isOnline());
        assertEquals("ONLINE", participants.get(1).getExecutorStatus());
        assertEquals("Agent Testing", participants.get(2).getName());
        assertTrue(participants.get(2).isOnline());
        assertEquals("BUSY", participants.get(2).getExecutorStatus());
    }

    @Test
    void humanParticipantsIncludeCommentersAndRequestRespondersWithoutDuplicates() {
        var workitem = new WorkitemDO(); workitem.setId(100L); workitem.setTenantId(7L); workitem.setCreatorId(9L);
        when(workitemDao.findById(100L)).thenReturn(workitem);
        var comment = new WorkitemCommentDO(); comment.setAuthorType("HUMAN"); comment.setAuthorRef(10L);
        when(commentDao.listByWorkitem(7L, 100L)).thenReturn(List.of(comment));
        when(workitemDao.listHumanRequestActors(7L, 100L)).thenReturn(List.of(9L, 11L));
        assertEquals(List.of(9L, 10L, 11L), service.getHumanParticipantIds(100L, 7L));
    }

    @Test
    void mention_candidates_include_tenant_agents_outside_current_participants() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(20L);
        w.setCurrentStepId(202L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(42L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(302L, 202L, 42L, DispatchStatus.RUNNING, 200_000L, 240_000L, null)
        ));

        SquadMemberDO linked = squadMember(501L, 900L, 42L);
        when(squadMemberDao.listByAgent(42L)).thenReturn(List.of(linked));
        when(squadMemberDao.listBySquad(900L)).thenReturn(List.of(
                squadMember(502L, 900L, 42L),
                squadMember(503L, 900L, 43L)
        ));
        AgentDO agentCr = agent(42L, "Agent CR");
        agentCr.setOnlineVersionId(401L);
        AgentDO conflictResolver = agent(44L, "AW代码冲突解决工程师");
        conflictResolver.setOnlineVersionId(404L);
        AgentDO unnamedAgent = agent(46L, null);
        unnamedAgent.setOnlineVersionId(406L);
        AgentDO draftAgent = agent(45L, "AW未发布员工");
        when(agentDao.listByTenant(7L)).thenReturn(List.of(agentCr, conflictResolver, unnamedAgent, draftAgent));
        when(agentDao.findById(42L)).thenReturn(agent(42L, "Agent CR"));
        when(agentDao.findById(43L)).thenReturn(agent(43L, "Agent Testing"));
        when(agentDao.findById(44L)).thenReturn(agent(44L, "AW代码冲突解决工程师"));
        when(agentDao.findById(46L)).thenReturn(agent(46L, null));

        List<ParticipantVO> candidates = service.getMentionCandidates(100L, 7L);

        assertEquals(List.of("Agent CR", "Agent Testing", "AW代码冲突解决工程师"),
                candidates.stream().map(ParticipantVO::getName).toList());
    }

    @Test
    void mention_candidates_expose_standard_and_platform_agent_kinds_and_human_kind_null() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setCreatorId(9L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of());
        when(workspaceMemberDao.listByTenant(7L)).thenReturn(List.of());

        UserDO creator = human(9L, "张三", "zhangsan");
        creator.setStatus(0);
        when(userDao.findByIdIncludingDeleted(9L)).thenReturn(creator);

        AgentDO standardListed = agent(42L, "标准员工");
        standardListed.setOnlineVersionId(401L);
        AgentDO chiefListed = agent(44L, "Chief of Staff");
        chiefListed.setOnlineVersionId(404L);
        when(agentDao.listByTenant(7L)).thenReturn(List.of(standardListed, chiefListed));

        AgentDO standardDetail = agent(42L, "标准员工");
        standardDetail.setKind("STANDARD");
        AgentDO chiefDetail = agent(44L, "Chief of Staff");
        chiefDetail.setKind("PLATFORM");
        when(agentDao.findById(42L)).thenReturn(standardDetail);
        when(agentDao.findById(44L)).thenReturn(chiefDetail);

        List<ParticipantVO> candidates = service.getMentionCandidates(100L, 7L);

        assertEquals(List.of(9L, 42L, 44L), candidates.stream().map(ParticipantVO::getUserId).toList());
        assertEquals(List.of("HUMAN", "AGENT", "AGENT"),
                candidates.stream().map(ParticipantVO::getTargetType).toList());

        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var humanJson = mapper.valueToTree(candidates.get(0));
        assertTrue(humanJson.has("agentKind"));
        assertTrue(humanJson.get("agentKind").isNull());
        assertEquals("STANDARD", mapper.valueToTree(candidates.get(1)).path("agentKind").asText());
        assertEquals("PLATFORM", mapper.valueToTree(candidates.get(2)).path("agentKind").asText());

        List<ParticipantVO> filtered = service.getMentionCandidates(100L, 7L, "Chief", 100);
        assertEquals(List.of(44L), filtered.stream().map(ParticipantVO::getUserId).toList());
        assertEquals("PLATFORM", mapper.valueToTree(filtered.get(0)).path("agentKind").asText());

        List<ParticipantVO> limited = service.getMentionCandidates(100L, 7L, null, 2);
        assertEquals(List.of(9L, 42L), limited.stream().map(ParticipantVO::getUserId).toList());
        assertEquals("STANDARD", mapper.valueToTree(limited.get(1)).path("agentKind").asText());
    }

    @Test
    void mention_candidates_put_current_delivery_squad_first_and_label_squad_names() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setCreatorId(9L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(42L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(302L, 202L, 42L, DispatchStatus.RUNNING, 200_000L, 240_000L, null)));

        when(squadMemberDao.listByAgent(42L)).thenReturn(List.of(squadMember(501L, 900L, 42L)));
        when(squadMemberDao.listBySquad(900L)).thenReturn(List.of(
                squadMember(502L, 900L, 42L),
                squadMember(503L, 900L, 43L)));
        // 42 同时属于更早创建的小队 850，标注必须优先当前交付小队 900。
        when(squadMemberDao.listByAgentIds(eq(7L), any())).thenReturn(List.of(
                squadMember(504L, 850L, 42L),
                squadMember(501L, 900L, 42L),
                squadMember(503L, 900L, 43L),
                squadMember(505L, 901L, 44L)));
        when(squadDao.listByIds(any())).thenReturn(List.of(
                squad(850L, "旧小队"), squad(900L, "交付一队"), squad(901L, "其他小队")));

        UserDO creator = new UserDO();
        creator.setId(9L);
        creator.setNickname("张三");
        creator.setUsername("zhangsan");
        when(userDao.findByIdIncludingDeleted(9L)).thenReturn(creator);

        AgentDO agentCr = agent(42L, "Agent CR");
        agentCr.setOnlineVersionId(401L);
        AgentDO agentTesting = agent(43L, "Agent Testing");
        agentTesting.setOnlineVersionId(403L);
        AgentDO otherSquad = agent(44L, "其他小队员工");
        otherSquad.setOnlineVersionId(404L);
        AgentDO noSquad = agent(45L, "无小队员工");
        noSquad.setOnlineVersionId(405L);
        when(agentDao.listByTenant(7L)).thenReturn(List.of(agentCr, agentTesting, otherSquad, noSquad));
        when(agentDao.findById(42L)).thenReturn(agent(42L, "Agent CR"));
        when(agentDao.findById(43L)).thenReturn(agent(43L, "Agent Testing"));
        when(agentDao.findById(44L)).thenReturn(agent(44L, "其他小队员工"));
        when(agentDao.findById(45L)).thenReturn(agent(45L, "无小队员工"));

        List<ParticipantVO> candidates = service.getMentionCandidates(100L, 7L);

        assertEquals(List.of(42L, 43L, 9L, 44L, 45L),
                candidates.stream().map(ParticipantVO::getUserId).toList());
        assertEquals("交付一队", candidates.get(0).getSquadName());
        assertTrue(candidates.get(0).isCurrentSquad());
        assertEquals("交付一队", candidates.get(1).getSquadName());
        assertTrue(candidates.get(1).isCurrentSquad());
        assertNull(candidates.get(2).getSquadName());
        assertFalse(candidates.get(2).isCurrentSquad());
        assertEquals("其他小队", candidates.get(3).getSquadName());
        assertFalse(candidates.get(3).isCurrentSquad());
        assertNull(candidates.get(4).getSquadName());

        List<ParticipantVO> limited = service.getMentionCandidates(100L, 7L, null, 2);
        assertEquals(List.of(42L, 43L), limited.stream().map(ParticipantVO::getUserId).toList());

        List<ParticipantVO> participants = service.getParticipants(100L, 7L);
        assertEquals(3, participants.size());
        assertEquals("交付一队", participants.get(1).getSquadName());
        assertTrue(participants.get(1).isCurrentSquad());
    }

    @Test
    void mention_candidates_match_workspace_member_username_email_nickname_and_user_id() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of());
        when(agentDao.listByTenant(7L)).thenReturn(List.of());

        WorkspaceMemberDao workspaceMemberDao = mock(WorkspaceMemberDao.class);
        when(workspaceMemberDao.listByTenant(7L)).thenReturn(List.of(
                workspaceMember(7L, 10471L, 0),
                workspaceMember(7L, 10472L, 1),
                workspaceMember(7L, 10473L, 0)));
        UserDO active = human(10471L, "奇阳", "hzonqquan");
        active.setEmail("qiyang@example.com");
        active.setStatus(0);
        UserDO inactive = human(10472L, "停用账号", "inactiveuser");
        inactive.setStatus(1);
        UserDO fallback = human(10473L, " ", "fallbackuser");
        fallback.setStatus(0);
        when(userDao.findById(10471L)).thenReturn(active);
        when(userDao.findById(10472L)).thenReturn(inactive);
        when(userDao.findById(10473L)).thenReturn(fallback);
        WorkitemService withMembers = serviceWithWorkspaceMembers(workspaceMemberDao);

        List<ParticipantVO> byUsername = withMembers.getMentionCandidates(100L, 7L, "hzonqquan", 100);
        assertEquals(List.of(10471L), byUsername.stream().map(ParticipantVO::getUserId).toList());
        assertEquals("奇阳", byUsername.get(0).getName());
        assertEquals("10471", byUsername.get(0).getDisplayId());

        assertEquals(List.of(10471L), withMembers.getMentionCandidates(100L, 7L, "Qiyang@Example.com", 100)
                .stream().map(ParticipantVO::getUserId).toList());
        assertEquals(List.of(10471L), withMembers.getMentionCandidates(100L, 7L, "奇阳", 100)
                .stream().map(ParticipantVO::getUserId).toList());
        assertEquals(List.of(10471L), withMembers.getMentionCandidates(100L, 7L, "10471", 100)
                .stream().map(ParticipantVO::getUserId).toList());

        assertTrue(withMembers.getMentionCandidates(100L, 7L, "inactiveuser", 100).isEmpty());

        assertEquals(List.of(10471L, 10473L), withMembers.getMentionCandidates(100L, 7L, "真人", 100)
                .stream().map(ParticipantVO::getUserId).toList());
        List<ParticipantVO> byFallbackUsername = withMembers.getMentionCandidates(100L, 7L, "fallbackuser", 100);
        assertEquals(List.of(10473L), byFallbackUsername.stream().map(ParticipantVO::getUserId).toList());
        assertEquals("fallbackuser", byFallbackUsername.get(0).getName());

        List<ParticipantVO> allActive = withMembers.getMentionCandidates(100L, 7L, null, 100);
        assertEquals(List.of(10471L, 10473L), allActive.stream().map(ParticipantVO::getUserId).toList());
    }

    @Test
    void mention_candidates_find_late_joined_member_beyond_first_hundred_by_server_query() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of());
        when(agentDao.listByTenant(7L)).thenReturn(List.of());

        java.util.Map<Long, UserDO> users = new java.util.LinkedHashMap<>();
        List<com.aliyun.autowonder.workspace.WorkspaceMemberDO> members = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            long userId = 10000L + i;
            UserDO user = human(userId, "成员" + i, "member" + i);
            user.setStatus(0);
            users.put(userId, user);
            members.add(workspaceMember(7L, userId, 0));
        }
        UserDO late = human(10471L, "奇阳", "hzonqquan");
        late.setEmail("qiyang@example.com");
        late.setStatus(0);
        users.put(10471L, late);
        members.add(workspaceMember(7L, 10471L, 0));
        when(userDao.findById(anyLong())).thenAnswer(invocation -> users.get(invocation.getArgument(0)));

        WorkspaceMemberDao workspaceMemberDao = mock(WorkspaceMemberDao.class);
        when(workspaceMemberDao.listByTenant(7L)).thenReturn(members);
        WorkitemService withMembers = serviceWithWorkspaceMembers(workspaceMemberDao);

        List<ParticipantVO> unfiltered = withMembers.getMentionCandidates(100L, 7L, null, 100);
        assertEquals(100, unfiltered.size());
        assertTrue(unfiltered.stream().noneMatch(candidate -> Long.valueOf(10471L).equals(candidate.getUserId())));

        for (String query : List.of("hzonqquan", "qiyang@example.com", "奇阳", "10471")) {
            List<ParticipantVO> matched = withMembers.getMentionCandidates(100L, 7L, query, 100);
            assertEquals(List.of(10471L), matched.stream().map(ParticipantVO::getUserId).toList(), query);
        }
    }

    private WorkitemService serviceWithWorkspaceMembers(WorkspaceMemberDao memberDao) {
        WorkitemService withMembers = new WorkitemService(workitemDao, commentDao,
                (WorkitemCommentMentionDao) null, eventDao,
                templateDao, nodeDao, transitionDao, sdlcDao, sdlcStepDao,
                dispatchDao, runtimeEventDao, agentDao, sdlcResolver, squadMemberDao, executorDao,
                userDao, memberDao, guidanceDao, presenceManager, externalWorkitemLinkDao, eventPublisher);
        withMembers.setSquadNameResolver(new SquadNameResolver(squadDao, squadMemberDao));
        return withMembers;
    }

    private com.aliyun.autowonder.workspace.WorkspaceMemberDO workspaceMember(long tenantId, long userId, int status) {
        com.aliyun.autowonder.workspace.WorkspaceMemberDO member = new com.aliyun.autowonder.workspace.WorkspaceMemberDO();
        member.setTenantId(tenantId);
        member.setUserId(userId);
        member.setStatus(status);
        return member;
    }

    private SquadDO squad(long id, String name) {
        SquadDO squad = new SquadDO();
        squad.setId(id);
        squad.setTenantId(7L);
        squad.setName(name);
        return squad;
    }

    private SdlcStepDO step(long id, long sdlcId, int order, String name) {
        SdlcStepDO step = new SdlcStepDO();
        step.setId(id);
        step.setSdlcId(sdlcId);
        step.setStepOrder(order);
        step.setName(name);
        step.setHandlerType("AGENT");
        return step;
    }

    private DispatchDO dispatch(long id, long stepId, long agentId, String status,
                                long createMs, long modifiedMs, String error) {
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(id);
        dispatch.setTenantId(7L);
        dispatch.setWorkitemId(100L);
        dispatch.setSdlcStepId(stepId);
        dispatch.setAgentId(agentId);
        dispatch.setStatus(status);
        dispatch.setGmtCreate(new Date(createMs));
        dispatch.setGmtModified(new Date(modifiedMs));
        dispatch.setError(error);
        return dispatch;
    }

    private WorkitemEventDO assignEvent(long id, String fromVal, String toVal, String fromType, String toType,
                                        Long fromDispatchId, Long toDispatchId, long createMs) {
        WorkitemEventDO event = new WorkitemEventDO();
        event.setId(id);
        event.setTenantId(7L);
        event.setWorkitemId(100L);
        event.setEventType("ASSIGN");
        event.setFromVal(fromVal);
        event.setToVal(toVal);
        java.util.Map<String, Object> detail = new java.util.LinkedHashMap<>();
        if (fromType != null) {
            detail.put("fromType", fromType);
        }
        if (toType != null) {
            detail.put("toType", toType);
        }
        if (fromDispatchId != null) {
            detail.put("fromDispatchId", fromDispatchId);
        }
        if (toDispatchId != null) {
            detail.put("toDispatchId", toDispatchId);
        }
        event.setDetailJson(detail.isEmpty() ? null : com.aliyun.autowonder.json.JSON.toJSONString(detail));
        event.setGmtCreate(new Date(createMs));
        return event;
    }

    private DispatchRuntimeEventDO runtimeEvent(long id, long dispatchId, long agentId, String eventType,
                                                Integer stepOrder, String stepName, long createMs, String message) {
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setId(id);
        event.setTenantId(7L);
        event.setWorkitemId(100L);
        event.setDispatchId(dispatchId);
        event.setAgentId(agentId);
        event.setEventType(eventType);
        event.setStepOrder(stepOrder);
        event.setStepName(stepName);
        event.setMessage(message);
        event.setGmtCreate(new Date(createMs));
        return event;
    }

    private AgentDO agent(long id, String name) {
        AgentDO agent = new AgentDO();
        agent.setId(id);
        agent.setTenantId(7L);
        agent.setName(name);
        return agent;
    }

    private SquadMemberDO squadMember(long id, long squadId, long agentId) {
        SquadMemberDO member = new SquadMemberDO();
        member.setId(id);
        member.setTenantId(7L);
        member.setSquadId(squadId);
        member.setAgentId(agentId);
        return member;
    }

    private ExecutorDO executor(long id, long agentId, String status) {
        ExecutorDO executor = new ExecutorDO();
        executor.setId(id);
        executor.setTenantId(7L);
        executor.setAgentId(agentId);
        executor.setStatus(status);
        return executor;
    }

    private WorkitemDO assignableWorkitem() {
        WorkitemDO w = new WorkitemDO();
        w.setId(500L);
        w.setTenantId(100L);
        w.setVersion(3);
        w.setSdlcId(30003L);        // non-null so assign() skips SDLC binding
        w.setCurrentStepId(300031L);
        return w;
    }

    @Test
    void realUserAssignSetsAssignOperator() {
        when(workitemDao.findById(500L)).thenReturn(assignableWorkitem());
        when(workitemDao.updateAssignee(anyLong(), anyLong(), anyString(), any(), anyInt(), anyLong()))
                .thenReturn(1);

        service.assign(500L, "AGENT", 10002L, 30003L, null, 100L, 42L);

        verify(workitemDao).updateAssignOperator(eq(500L), eq(100L), eq(42L), anyInt(), eq(42L));
    }

    @Test
    void systemAssignDoesNotSetAssignOperator() {
        when(workitemDao.findById(500L)).thenReturn(assignableWorkitem());
        when(workitemDao.updateAssignee(anyLong(), anyLong(), anyString(), any(), anyInt(), anyLong()))
                .thenReturn(1);

        service.assign(500L, "AGENT", 10002L, 30003L, null, 100L, 0L);

        verify(workitemDao, never()).updateAssignOperator(anyLong(), anyLong(), any(), anyInt(), anyLong());
    }

    @Test
    void interactionReworkAtomicallyRebindsSdlcStepAndOwnerWithoutAssignmentDispatchEvent() {
        WorkitemDO reviewerOwned = assignableWorkitem();
        reviewerOwned.setAssigneeType("AGENT");
        reviewerOwned.setAssigneeRef(40014L);
        WorkitemDO stepRebound = assignableWorkitem();
        stepRebound.setVersion(4);
        stepRebound.setSdlcId(810L);
        stepRebound.setCurrentStepId(812L);
        stepRebound.setAssigneeType("AGENT");
        stepRebound.setAssigneeRef(40014L);
        when(workitemDao.findById(500L)).thenReturn(reviewerOwned, stepRebound);
        when(workitemDao.updateSdlcAndStep(500L, 100L, 810L, 812L, 3, 0L)).thenReturn(1);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 40013L, 4, 0L)).thenReturn(1);

        service.rebindForInteractionRework(100L, 500L, 40013L, 810L, 812L, 0L);

        InOrder order = inOrder(workitemDao, eventDao);
        order.verify(workitemDao).updateSdlcAndStep(500L, 100L, 810L, 812L, 3, 0L);
        order.verify(workitemDao).updateAssignee(500L, 100L, "AGENT", 40013L, 4, 0L);
        order.verify(eventDao).insert(argThat((WorkitemEventDO event) -> "ASSIGN".equals(event.getEventType())
                && "40014".equals(event.getFromVal()) && "40013".equals(event.getToVal())
                && "HUMAN".equals(event.getActorType())));
    }

    @Test
    void assigningDifferentHumanPublishesActorAwareHumanNotificationWithEventIdAndRequestId() {
        org.slf4j.MDC.put("requestId", "rid-mdc");
        com.aliyun.autowonder.context.AutoWonderContext.get().setRequestId("rid-context");
        WorkitemDO before = assignableWorkitem();
        before.setTitle("修复线上缺陷");
        before.setAssigneeType("AGENT");
        before.setAssigneeRef(40014L);
        WorkitemDO after = assignableWorkitem();
        after.setTitle("修复线上缺陷");
        after.setVersion(4);
        after.setAssigneeType("HUMAN");
        after.setAssigneeRef(99L);
        when(workitemDao.findById(500L)).thenReturn(before, after);
        when(workitemDao.updateAssignee(500L, 100L, "HUMAN", 99L, 3, 7L)).thenReturn(1);
        doAnswer(inv -> {
            WorkitemEventDO event = inv.getArgument(0);
            event.setId(9001L);
            return null;
        }).when(eventDao).insert(any());

        service.assignAs(500L, "HUMAN", 99L, null, null, 100L, 7L,
                AssignmentActor.agent(40014L, "AW开发数字人"));

        assertEquals("rid-mdc", MDC.get("requestId"));
        ArgumentCaptor<WorkitemEventDO> assignEvent = ArgumentCaptor.forClass(WorkitemEventDO.class);
        verify(eventDao).insert(assignEvent.capture());
        assertEquals("ASSIGN", assignEvent.getValue().getEventType());
        assertEquals("AGENT", assignEvent.getValue().getActorType());
        assertEquals(Long.valueOf(40014L), assignEvent.getValue().getActorRef());
        ArgumentCaptor<WorkitemHumanAssignedEvent> published =
                ArgumentCaptor.forClass(WorkitemHumanAssignedEvent.class);
        verify(eventPublisher).publishEvent(published.capture());
        WorkitemHumanAssignedEvent event = published.getValue();
        assertEquals(100L, event.tenantId());
        assertEquals(500L, event.workitemId());
        assertEquals("修复线上缺陷", event.workitemTitle());
        assertEquals(9001L, event.workitemEventId());
        assertEquals(99L, event.recipientUserId());
        assertEquals("AGENT", event.actorType());
        assertEquals(40014L, event.actorRef());
        assertEquals("AW开发数字人", event.actorDisplayName());
        assertEquals("rid-mdc", event.requestId());
        com.aliyun.autowonder.context.AutoWonderContext.destroy();
        MDC.clear();
    }

    @Test
    void repeatedHumanAssignmentDoesNotUpdateOrPublishNotification() {
        WorkitemDO before = assignableWorkitem();
        before.setAssigneeType("HUMAN");
        before.setAssigneeRef(99L);
        when(workitemDao.findById(500L)).thenReturn(before);

        service.assignAs(500L, "HUMAN", 99L, null, null, 100L, 7L,
                AssignmentActor.human(7L, "张三"));

        verify(workitemDao, never()).updateAssignee(anyLong(), anyLong(), anyString(), any(), anyInt(), anyLong());
        verify(eventDao, never()).insert(any());
        verify(eventPublisher, never()).publishEvent(isA(WorkitemHumanAssignedEvent.class));
    }

    @Test
    void sameAssigneeFromDifferentTenantIsRejectedBeforeNoOpReturn() {
        WorkitemDO foreign = assignableWorkitem();
        foreign.setTenantId(200L);
        foreign.setAssigneeType("HUMAN");
        foreign.setAssigneeRef(99L);
        when(workitemDao.findById(500L)).thenReturn(foreign);

        BizException ex = assertThrows(BizException.class, () ->
                service.assignAs(500L, "HUMAN", 99L, null, null, 100L, 7L,
                        AssignmentActor.human(7L, "张三")));

        assertEquals(ErrorCode.WORKITEM_NOT_FOUND.getCode(), ex.getCode());
        verify(workitemDao, never()).updateAssignee(anyLong(), anyLong(), anyString(), any(), anyInt(), anyLong());
        verify(eventDao, never()).insert(any());
        verify(eventPublisher, never()).publishEvent(isA(WorkitemHumanAssignedEvent.class));
    }

    @Test
    void selfAssignmentAndAgentAssignmentDoNotPublishHumanNotification() {
        WorkitemDO selfBefore = assignableWorkitem();
        selfBefore.setAssigneeType("AGENT");
        selfBefore.setAssigneeRef(40014L);
        WorkitemDO selfAfter = assignableWorkitem();
        selfAfter.setVersion(4);
        selfAfter.setAssigneeType("HUMAN");
        selfAfter.setAssigneeRef(7L);
        when(workitemDao.findById(500L)).thenReturn(selfBefore, selfAfter);
        when(workitemDao.updateAssignee(500L, 100L, "HUMAN", 7L, 3, 7L)).thenReturn(1);

        service.assignAs(500L, "HUMAN", 7L, null, null, 100L, 7L,
                AssignmentActor.human(7L, "张三"));

        verify(eventPublisher, never()).publishEvent(isA(WorkitemHumanAssignedEvent.class));
        reset(workitemDao, eventDao, eventPublisher);

        WorkitemDO agentBefore = assignableWorkitem();
        agentBefore.setAssigneeType("HUMAN");
        agentBefore.setAssigneeRef(7L);
        WorkitemDO agentAfter = assignableWorkitem();
        agentAfter.setVersion(4);
        agentAfter.setAssigneeType("AGENT");
        agentAfter.setAssigneeRef(40014L);
        when(workitemDao.findById(500L)).thenReturn(agentBefore, agentAfter);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 40014L, 3, 7L)).thenReturn(1);

        service.assignAs(500L, "AGENT", 40014L, null, null, 100L, 7L,
                AssignmentActor.human(7L, "张三"));

        verify(eventPublisher, never()).publishEvent(isA(WorkitemHumanAssignedEvent.class));
    }

    @Test
    void list_uses_batch_queries_instead_of_per_row_N_plus_1() {
        long tenantId = 100L;
        WorkitemDO w1 = new WorkitemDO();
        w1.setId(1L);
        w1.setTenantId(tenantId);
        w1.setWorkType("BUG");
        w1.setTitle("bug-1");
        w1.setCreatorId(10L);
        w1.setAssigneeType("HUMAN");
        w1.setAssigneeRef(20L);
        w1.setStatusNodeId(100L);
        w1.setSdlcId(200L);
        w1.setPriority(96);
        w1.setVersion(1);
        w1.setGmtCreate(new Date());

        WorkitemDO w2 = new WorkitemDO();
        w2.setId(2L);
        w2.setTenantId(tenantId);
        w2.setWorkType("BUG");
        w2.setTitle("bug-2");
        w2.setCreatorId(10L);
        w2.setAssigneeType("AGENT");
        w2.setAssigneeRef(300L);
        w2.setStatusNodeId(100L);
        w2.setSdlcId(200L);
        w2.setPriority(95);
        w2.setVersion(0);
        w2.setGmtCreate(new Date());

        when(workitemDao.count(tenantId, "BUG", null, null, null, null, false, null, 10L, null, null, null, null, null, null, null, null, null, false)).thenReturn(2L);
        when(workitemDao.list(tenantId, "BUG", null, null, null, null, false, null, 10L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w1, w2));

        DispatchDO d1 = new DispatchDO();
        d1.setWorkitemId(1L);
        d1.setStatus(DispatchStatus.SUCCEEDED);
        when(dispatchDao.listLatestByWorkitemIds(tenantId, List.of(1L, 2L))).thenReturn(List.of(d1));

        UserDO creator = human(10L, "Alice", "alice");
        UserDO assignee = human(20L, "Bob", "bob");
        when(userDao.listByIdsIncludingDeleted(any())).thenReturn(List.of(creator, assignee));

        AgentDO agent = new AgentDO();
        agent.setId(300L);
        agent.setName("Reviewer");
        when(agentDao.listByIds(eq(tenantId), any())).thenReturn(List.of(agent));

        StatusNodeDO statusNode = node(100L, "open");
        statusNode.setCategory("INIT");
        statusNode.setName("待修复");
        when(nodeDao.listByIds(any())).thenReturn(List.of(statusNode));

        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(200L);
        sdlc.setName("研发SDLC");
        when(sdlcDao.listByIds(any())).thenReturn(List.of(sdlc));

        when(externalWorkitemLinkDao.listByWorkitemIds(eq(tenantId), any())).thenReturn(List.of());
        when(dispatchDao.listByWorkitemIds(eq(tenantId), any())).thenReturn(List.of());

        PageResult<WorkitemVO> result = service.list("BUG", null, null, null, null, false, null,
                tenantId, 10L, null, null, null, null, null, null, null, null, false, 1, 20);

        assertEquals(2, result.getList().size());

        WorkitemVO vo1 = result.getList().get(0);
        assertEquals("Alice", vo1.getCreatorName());
        assertEquals("Alice(10)", vo1.getCreatorDisplayName());
        assertEquals("Bob", vo1.getAssigneeName());
        assertEquals("Bob(20)", vo1.getAssigneeDisplayName());
        assertEquals("待修复", vo1.getStatusName());
        assertEquals("研发SDLC", vo1.getSdlcName());
        assertTrue(vo1.getDeletable());

        WorkitemVO vo2 = result.getList().get(1);
        assertEquals("Reviewer", vo2.getAssigneeName());
        assertEquals("Reviewer(300)", vo2.getAssigneeDisplayName());

        verify(userDao).listByIdsIncludingDeleted(any());
        verify(agentDao).listByIds(eq(tenantId), any());
        verify(nodeDao).listByIds(any());
        verify(sdlcDao).listByIds(any());
        verify(externalWorkitemLinkDao).listByWorkitemIds(eq(tenantId), any());
        verify(dispatchDao).listByWorkitemIds(eq(tenantId), any());

        verify(userDao, never()).findById(anyLong());
        verify(nodeDao, never()).findById(anyLong());
        verify(sdlcDao, never()).findById(anyLong());
        verify(agentDao, never()).findById(anyLong());
        verify(externalWorkitemLinkDao, never()).listByWorkitem(anyLong(), anyLong());
        verify(dispatchDao, never()).listByWorkitem(anyLong(), anyLong());
    }

    @Test
    void list_prefetch_produces_same_fields_as_single_row_enrichment() {
        long tenantId = 100L;
        WorkitemDO w = new WorkitemDO();
        w.setId(10L);
        w.setTenantId(tenantId);
        w.setWorkType("REQ");
        w.setTitle("需求X");
        w.setCreatorId(50L);
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(400L);
        w.setStatusNodeId(100L);
        w.setSdlcId(200L);
        w.setPriority(94);
        w.setVersion(2);
        w.setGmtCreate(new Date());
        w.setGmtModified(new Date());

        when(workitemDao.count(tenantId, "REQ", null, null, null, null, false, null, 50L, null, null, null, null, null, null, null, null, null, false)).thenReturn(1L);
        when(workitemDao.list(tenantId, "REQ", null, null, null, null, false, null, 50L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));
        when(dispatchDao.listLatestByWorkitemIds(tenantId, List.of(10L))).thenReturn(List.of());

        UserDO creator = human(50L, "Creator", "creator");
        when(userDao.listByIdsIncludingDeleted(any())).thenReturn(List.of(creator));

        AgentDO agent = new AgentDO();
        agent.setId(400L);
        agent.setName("DevAgent");
        when(agentDao.listByIds(eq(tenantId), any())).thenReturn(List.of(agent));

        StatusNodeDO statusNode = node(100L, "in_progress");
        statusNode.setCategory("IN_PROGRESS");
        statusNode.setName("进行中");
        when(nodeDao.listByIds(any())).thenReturn(List.of(statusNode));

        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(200L);
        sdlc.setName("SDLC-A");
        when(sdlcDao.listByIds(any())).thenReturn(List.of(sdlc));

        when(externalWorkitemLinkDao.listByWorkitemIds(eq(tenantId), any())).thenReturn(List.of());
        when(dispatchDao.listByWorkitemIds(eq(tenantId), any())).thenReturn(List.of());

        PageResult<WorkitemVO> result = service.list("REQ", null, null, null, null, false, null,
                tenantId, 50L, null, null, null, null, null, null, null, null, false, 1, 20);

        WorkitemVO vo = result.getList().get(0);
        assertEquals(10L, vo.getId());
        assertEquals("REQ", vo.getWorkType());
        assertEquals("需求X", vo.getTitle());
        assertEquals("Creator", vo.getCreatorName());
        assertEquals("Creator(50)", vo.getCreatorDisplayName());
        assertEquals("DevAgent", vo.getAssigneeName());
        assertEquals("DevAgent(400)", vo.getAssigneeDisplayName());
        assertEquals("进行中", vo.getStatusName());
        assertEquals("SDLC-A", vo.getSdlcName());
        assertEquals(Integer.valueOf(94), vo.getPriority());
        assertEquals(Integer.valueOf(2), vo.getVersion());
        assertEquals("NATIVE", vo.getSourceType());
        assertTrue(vo.getDeletable());
        assertNull(vo.getDeletableReason());
        assertFalse(vo.getPendingDecision());
        assertEquals("OK", vo.getHealth());
    }

    @Test
    void list_marks_workitem_not_deletable_when_any_dispatch_is_active_not_just_latest() {
        long tenantId = 100L;
        WorkitemDO w = new WorkitemDO();
        w.setId(1L);
        w.setTenantId(tenantId);
        w.setWorkType("BUG");
        w.setTitle("stuck-dispatch");
        w.setCreatorId(10L);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(10L);
        w.setStatusNodeId(100L);
        w.setSdlcId(200L);
        w.setPriority(96);
        w.setVersion(1);
        w.setGmtCreate(new Date());

        when(workitemDao.count(tenantId, "BUG", null, null, null, null, false, null, 10L, null, null, null, null, null, null, null, null, null, false)).thenReturn(1L);
        when(workitemDao.list(tenantId, "BUG", null, null, null, null, false, null, 10L, null, null, null, null, null, null, null, null, null, false, 0, 20))
                .thenReturn(List.of(w));

        DispatchDO latestSucceeded = new DispatchDO();
        latestSucceeded.setWorkitemId(1L);
        latestSucceeded.setStatus(DispatchStatus.SUCCEEDED);
        when(dispatchDao.listLatestByWorkitemIds(tenantId, List.of(1L))).thenReturn(List.of(latestSucceeded));

        DispatchDO oldStuck = new DispatchDO();
        oldStuck.setWorkitemId(1L);
        oldStuck.setStatus(DispatchStatus.RUNNING);
        when(dispatchDao.listByWorkitemIds(eq(tenantId), any())).thenReturn(List.of(oldStuck, latestSucceeded));

        UserDO creator = human(10L, "Alice", "alice");
        when(userDao.listByIdsIncludingDeleted(any())).thenReturn(List.of(creator));
        StatusNodeDO statusNode = node(100L, "open");
        statusNode.setCategory("INIT");
        statusNode.setName("待修复");
        when(nodeDao.listByIds(any())).thenReturn(List.of(statusNode));
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(200L);
        sdlc.setName("SDLC");
        when(sdlcDao.listByIds(any())).thenReturn(List.of(sdlc));
        when(externalWorkitemLinkDao.listByWorkitemIds(eq(tenantId), any())).thenReturn(List.of());

        PageResult<WorkitemVO> result = service.list("BUG", null, null, null, null, false, null,
                tenantId, 10L, null, null, null, null, null, null, null, null, false, 1, 20);

        WorkitemVO vo = result.getList().get(0);
        assertFalse(vo.getDeletable(), "Workitem with an older RUNNING dispatch must not be deletable");
        assertNotNull(vo.getDeletableReason());
    }

    @Test
    void assignAgentWithFutureScheduledStartPersistsScheduleAndDefersAssignedEvent() {
        WorkitemDO w = assignableWorkitem();
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        WorkitemDO bound = assignableWorkitem();
        bound.setVersion(4);
        bound.setAssigneeType("AGENT");
        bound.setAssigneeRef(40013L);
        WorkitemDO operatorRecorded = assignableWorkitem();
        operatorRecorded.setVersion(5);
        operatorRecorded.setAssigneeType("AGENT");
        operatorRecorded.setAssigneeRef(40013L);
        operatorRecorded.setAssignOperatorId(7L);
        Date future = new Date(System.currentTimeMillis() + 3600_000L);
        WorkitemDO scheduled = assignableWorkitem();
        scheduled.setVersion(6);
        scheduled.setAssigneeType("AGENT");
        scheduled.setAssigneeRef(40013L);
        scheduled.setAssignOperatorId(7L);
        scheduled.setScheduledStartAt(future);
        when(workitemDao.findById(500L)).thenReturn(w, bound, operatorRecorded, scheduled);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 40013L, 3, 7L)).thenReturn(1);
        when(workitemDao.updateAssignOperator(500L, 100L, 7L, 4, 7L)).thenReturn(1);
        when(workitemDao.updateScheduledStartAt(500L, 100L, future, 5, 7L)).thenReturn(1);

        WorkitemVO vo = service.assign(500L, "AGENT", 40013L, null, null, future, 100L, 7L);

        assertEquals(future, vo.getScheduledStartAt());
        verify(workitemDao).updateScheduledStartAt(500L, 100L, future, 5, 7L);
        verify(eventPublisher, never()).publishEvent(isA(WorkitemAssignedEvent.class));
        // The restart round itself is deferred: the handler owns the decision, so the
        // reassignment must hand it the planned time instead of publishing an event here.
        verify(restartHandler).restartAgentDelivery(eq(500L), eq(100L), eq(40013L), eq(300031L), isNull(),
                eq(future), eq(7L), isA(AssignmentActor.class));
    }

    @Test
    void assignAgentWithPastScheduledStartRestartsImmediatelyWithoutSchedule() {
        WorkitemDO w = assignableWorkitem();
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        WorkitemDO bound = assignableWorkitem();
        bound.setVersion(4);
        bound.setAssigneeType("AGENT");
        bound.setAssigneeRef(40013L);
        when(workitemDao.findById(500L)).thenReturn(w, bound);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 40013L, 3, 7L)).thenReturn(1);
        Date past = new Date(System.currentTimeMillis() - 60_000L);

        WorkitemVO vo = service.assign(500L, "AGENT", 40013L, null, null, past, 100L, 7L);

        verify(workitemDao, never()).updateScheduledStartAt(anyLong(), anyLong(), any(), anyInt(), anyLong());
        verify(eventPublisher, never()).publishEvent(isA(WorkitemAssignedEvent.class));
        verify(restartHandler).restartAgentDelivery(eq(500L), eq(100L), eq(40013L), eq(300031L), isNull(),
                eq(past), eq(7L), isA(AssignmentActor.class));
        assertNull(vo.getScheduledStartAt());
    }

    @Test
    void explicitReassignmentWithoutAFlowUsesTheAgentsCurrentDefault() {
        WorkitemDO old = assignableWorkitem(); old.setAssigneeType("AGENT"); old.setAssigneeRef(40013L);
        WorkitemDO next = assignableWorkitem(); next.setAssigneeType("AGENT"); next.setAssigneeRef(40013L);
        next.setSdlcId(900L); next.setCurrentStepId(901L); next.setVersion(4);
        when(workitemDao.findById(500L)).thenReturn(old, next);
        when(sdlcResolver.resolveSdlcId(100L, 40013L)).thenReturn(900L);
        SdlcDO flow = new SdlcDO(); flow.setId(900L); flow.setTenantId(100L);
        when(sdlcDao.findById(900L)).thenReturn(flow);
        SdlcStepDO entry = new SdlcStepDO(); entry.setId(901L); entry.setTenantId(100L);
        when(sdlcResolver.firstStep(100L, 900L)).thenReturn(entry);
        when(workitemDao.updateSdlcAndStep(500L, 100L, 900L, 901L, 3, 7L)).thenReturn(1);

        service.assign(500L, "AGENT", 40013L, null, null, null, 100L, 7L);

        verify(workitemDao).updateSdlcAndStep(500L, 100L, 900L, 901L, 3, 7L);
        verify(restartHandler).restartAgentDelivery(eq(500L), eq(100L), eq(40013L), eq(901L), isNull(),
                isNull(), eq(7L), isA(AssignmentActor.class));
    }

    @Test
    void reassignAgentWithStartedDeliveryRestartsInsteadOfPublishingAssignedEvent() {
        WorkitemDO w = assignableWorkitem();
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        WorkitemDO bound = assignableWorkitem();
        bound.setVersion(4);
        bound.setAssigneeType("AGENT");
        bound.setAssigneeRef(40013L);
        when(workitemDao.findById(500L)).thenReturn(w, bound);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 40013L, 3, 7L)).thenReturn(1);

        service.assign(500L, "AGENT", 40013L, null, null, null, 100L, 7L);

        // A started delivery restarts; the plain assignment event would enqueue a second,
        // uncontrolled dispatch alongside the restart round.
        verify(eventPublisher, never()).publishEvent(isA(WorkitemAssignedEvent.class));
        verify(restartHandler).restartAgentDelivery(eq(500L), eq(100L), eq(40013L), eq(300031L), isNull(),
                isNull(), eq(7L), isA(AssignmentActor.class));
        verify(workitemDao, never()).updateScheduledStartAt(anyLong(), anyLong(), any(), anyInt(), anyLong());
    }

    @Test
    void sameAgentReassignmentWithStartedDeliveryRestartsDelivery() {
        WorkitemDO w = assignableWorkitem();
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40013L);
        when(workitemDao.findById(500L)).thenReturn(w);

        service.assign(500L, "AGENT", 40013L, null, null, null, 100L, 7L);

        // Same-agent reassignment is no longer a silent no-op: it is an explicit restart.
        verify(workitemDao, never()).updateAssignee(anyLong(), anyLong(), anyString(), any(), anyInt(), anyLong());
        verify(eventPublisher, never()).publishEvent(isA(WorkitemAssignedEvent.class));
        verify(restartHandler).restartAgentDelivery(eq(500L), eq(100L), eq(40013L), eq(300031L), isNull(),
                isNull(), eq(7L), isA(AssignmentActor.class));
    }

    @Test
    void sameAgentReassignmentWithoutStartedDeliveryRemainsNoOp() {
        WorkitemDO w = assignableWorkitem();
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40013L);
        w.setSdlcId(null);
        w.setCurrentStepId(null);
        when(workitemDao.findById(500L)).thenReturn(w);

        service.assign(500L, "AGENT", 40013L, null, null, null, 100L, 7L);

        verify(workitemDao, never()).updateAssignee(anyLong(), anyLong(), anyString(), any(), anyInt(), anyLong());
        verify(eventPublisher, never()).publishEvent(any());
        verify(restartHandler, never()).restartAgentDelivery(anyLong(), anyLong(), any(), any(),
                any(), any(), anyLong(), any());
    }

    @Test
    void firstTimeAgentAssignmentStillPublishesAssignedEvent() {
        WorkitemDO w = assignableWorkitem();
        w.setSdlcId(null);
        w.setCurrentStepId(null);
        w.setAssigneeType("HUMAN");
        w.setAssigneeRef(7L);
        WorkitemDO bound = assignableWorkitem();
        bound.setVersion(4);
        bound.setSdlcId(30003L);
        bound.setCurrentStepId(300031L);
        bound.setAssigneeType("AGENT");
        bound.setAssigneeRef(40013L);
        when(workitemDao.findById(500L)).thenReturn(w, bound);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 40013L, 3, 7L)).thenReturn(1);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(30003L);
        sdlc.setTenantId(100L);
        when(sdlcDao.findById(30003L)).thenReturn(sdlc);
        when(workitemDao.updateSdlcAndStep(500L, 100L, 30003L, 300031L, 4, 7L)).thenReturn(1);

        service.assign(500L, "AGENT", 40013L, 30003L, null, null, 100L, 7L);

        ArgumentCaptor<WorkitemAssignedEvent> published = ArgumentCaptor.forClass(WorkitemAssignedEvent.class);
        verify(eventPublisher).publishEvent(published.capture());
        assertEquals(500L, published.getValue().getWorkitemId());
        assertEquals(Long.valueOf(40013L), published.getValue().getAgentId());
        verify(restartHandler, never()).restartAgentDelivery(anyLong(), anyLong(), any(), any(),
                any(), any(), anyLong(), any());
    }

    @Test
    void reassignRestartsFromSdlcEntryAndResetsMidFlightStep() {
        WorkitemDO w = assignableWorkitem();
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40014L);
        w.setCurrentStepId(300035L);
        WorkitemDO restarted = assignableWorkitem();
        restarted.setVersion(4);
        restarted.setAssigneeType("AGENT");
        restarted.setAssigneeRef(40014L);
        restarted.setCurrentStepId(300031L);
        when(workitemDao.findById(500L)).thenReturn(w, restarted);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 40014L, 3, 7L)).thenReturn(1);
        when(workitemDao.updateSdlcAndStep(500L, 100L, 30003L, 300031L, 3, 7L)).thenReturn(1);

        service.assign(500L, "AGENT", 40014L, null, null, null, 100L, 7L);

        // The new round starts from the SDLC entry, not the old checkpoint step.
        verify(workitemDao).updateSdlcAndStep(500L, 100L, 30003L, 300031L, 3, 7L);
        verify(restartHandler).restartAgentDelivery(eq(500L), eq(100L), eq(40014L), eq(300031L), isNull(),
                isNull(), eq(7L), isA(AssignmentActor.class));
        verify(eventPublisher, never()).publishEvent(isA(WorkitemAssignedEvent.class));
    }

    @Test
    void timelineRendersSdlcSwitchWithFlowNames() {
        WorkitemEventDO event = new WorkitemEventDO();
        event.setId(1L);
        event.setWorkitemId(500L);
        event.setTenantId(100L);
        event.setEventType(WorkitemEventType.SDLC_SWITCH.code());
        event.setFromVal("需求澄清流程");
        event.setToVal("标准普通开发");
        event.setActorType("HUMAN");
        event.setActorRef(7L);
        when(workitemDao.findById(500L)).thenReturn(assignableWorkitem());
        when(eventDao.listByWorkitem(500L)).thenReturn(List.of(event));

        assertEquals("交付流程已切换：需求澄清流程 → 标准普通开发",
                service.getUnifiedTimeline(500L).get(0).getContent());
    }

    @Test
    void reassignStepResetConflictAbortsRestart() {
        WorkitemDO w = assignableWorkitem();
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40014L);
        w.setCurrentStepId(300035L);
        when(workitemDao.findById(500L)).thenReturn(w);
        when(workitemDao.updateAssignee(500L, 100L, "AGENT", 40014L, 3, 7L)).thenReturn(1);
        when(workitemDao.updateSdlcAndStep(500L, 100L, 30003L, 300031L, 3, 7L)).thenReturn(0);

        BizException ex = assertThrows(BizException.class,
                () -> service.assign(500L, "AGENT", 40014L, null, null, null, 100L, 7L));
        assertEquals(ErrorCode.WORKITEM_VERSION_CONFLICT.getCode(), ex.getCode());
        verify(restartHandler, never()).restartAgentDelivery(anyLong(), anyLong(), any(), any(),
                any(), any(), anyLong(), any());
    }

    @Test
    void reassignForwardsRestartTokenForIdempotentSubmission() {
        WorkitemDO w = assignableWorkitem();
        w.setAssigneeType("AGENT");
        w.setAssigneeRef(40013L);
        when(workitemDao.findById(500L)).thenReturn(w);

        service.assign(500L, "AGENT", 40013L, null, null, null, "token-abc", 100L, 7L);

        verify(restartHandler).restartAgentDelivery(eq(500L), eq(100L), eq(40013L), eq(300031L),
                eq("token-abc"), isNull(), eq(7L), isA(AssignmentActor.class));
    }

    @Test
    void updateScheduledStartExecuteNowClearsScheduleAndPublishesAssignedEvent() {
        WorkitemDO scheduled = assignableWorkitem();
        scheduled.setAssigneeType("AGENT");
        scheduled.setAssigneeRef(40013L);
        scheduled.setScheduledStartAt(new Date(System.currentTimeMillis() + 3600_000L));
        WorkitemDO cleared = assignableWorkitem();
        cleared.setVersion(4);
        cleared.setAssigneeType("AGENT");
        cleared.setAssigneeRef(40013L);
        when(workitemDao.findById(500L)).thenReturn(scheduled, cleared);
        when(workitemDao.fireScheduledStartAt(500L, 100L, 3)).thenReturn(1);

        service.updateScheduledStart(500L, null, true, 100L, 7L);

        ArgumentCaptor<WorkitemAssignedEvent> published = ArgumentCaptor.forClass(WorkitemAssignedEvent.class);
        verify(eventPublisher).publishEvent(published.capture());
        assertEquals(500L, published.getValue().getWorkitemId());
        assertEquals(Long.valueOf(40013L), published.getValue().getAgentId());
        assertEquals(4, published.getValue().getAssignmentVersion());
        assertEquals(7L, published.getValue().getUserId());
    }

    @Test
    void updateScheduledStartExecuteNowFiresPendingRestartRoundInsteadOfAssignedEvent() {
        WorkitemDO scheduled = assignableWorkitem();
        scheduled.setAssigneeType("AGENT");
        scheduled.setAssigneeRef(40013L);
        scheduled.setScheduledStartAt(new Date(System.currentTimeMillis() + 3600_000L));
        WorkitemDO cleared = assignableWorkitem();
        cleared.setVersion(4);
        cleared.setAssigneeType("AGENT");
        cleared.setAssigneeRef(40013L);
        when(workitemDao.findById(500L)).thenReturn(scheduled, cleared);
        when(workitemDao.fireScheduledStartAt(500L, 100L, 3)).thenReturn(1);
        when(restartHandler.firePendingRestartNow(100L, 500L, 40013L, 300031L, 7L)).thenReturn(true);

        service.updateScheduledStart(500L, null, true, 100L, 7L);

        // A deferred restart round fires as a restart, never as a plain assignment.
        verify(restartHandler).firePendingRestartNow(100L, 500L, 40013L, 300031L, 7L);
        verify(eventPublisher, never()).publishEvent(isA(WorkitemAssignedEvent.class));
    }

    @Test
    void updateScheduledStartClearOnlyDoesNotPublishEvent() {
        WorkitemDO scheduled = assignableWorkitem();
        scheduled.setAssigneeType("AGENT");
        scheduled.setAssigneeRef(40013L);
        scheduled.setScheduledStartAt(new Date(System.currentTimeMillis() + 3600_000L));
        WorkitemDO cleared = assignableWorkitem();
        cleared.setVersion(4);
        cleared.setAssigneeType("AGENT");
        cleared.setAssigneeRef(40013L);
        when(workitemDao.findById(500L)).thenReturn(scheduled, cleared);
        when(workitemDao.clearScheduledStartAt(500L, 100L, 3)).thenReturn(1);

        service.updateScheduledStart(500L, null, false, 100L, 7L);

        verify(eventPublisher, never()).publishEvent(isA(WorkitemAssignedEvent.class));
    }

    @Test
    void updateScheduledStartAlreadyClearedByScannerIsANoOp() {
        WorkitemDO unscheduled = assignableWorkitem();
        unscheduled.setAssigneeType("AGENT");
        unscheduled.setAssigneeRef(40013L);
        when(workitemDao.findById(500L)).thenReturn(unscheduled);
        when(workitemDao.fireScheduledStartAt(500L, 100L, 3)).thenReturn(0);

        service.updateScheduledStart(500L, null, true, 100L, 7L);

        verify(eventPublisher, never()).publishEvent(isA(WorkitemAssignedEvent.class));
    }

    @Test
    void updateScheduledStartRejectsPastTimeAndNonAgentWorkitem() {
        WorkitemDO humanOwned = assignableWorkitem();
        humanOwned.setAssigneeType("HUMAN");
        humanOwned.setAssigneeRef(7L);
        when(workitemDao.findById(500L)).thenReturn(humanOwned);

        assertThrows(BizException.class, () -> service.updateScheduledStart(500L,
                new Date(System.currentTimeMillis() - 1000L), false, 100L, 7L));
        assertThrows(BizException.class, () -> service.updateScheduledStart(500L,
                new Date(System.currentTimeMillis() + 3600_000L), false, 100L, 7L));
        verify(workitemDao, never()).updateScheduledStartAt(anyLong(), anyLong(), any(), anyInt(), anyLong());
    }

    @Test
    void updateTagsPersistsNormalizedJson() {
        WorkitemDO w = assignableWorkitem();
        WorkitemDO updated = assignableWorkitem();
        updated.setVersion(4);
        updated.setTags("[\"发布\",\"线上\"]");
        when(workitemDao.findById(500L)).thenReturn(w, updated);
        when(workitemDao.updateTags(eq(500L), eq(100L), anyString(), eq(3), eq(7L))).thenReturn(1);

        WorkitemVO vo = service.updateTags(500L, Arrays.asList(" 发布 ", "发布", "", null, "线上"), 100L, 7L);

        assertEquals(List.of("发布", "线上"), vo.getTags());
        verify(workitemDao).updateTags(500L, 100L, "[\"发布\",\"线上\"]", 3, 7L);
    }

    @Test
    void updateTagsEmptyListClearsTags() {
        WorkitemDO w = assignableWorkitem();
        w.setTags("[\"old\"]");
        WorkitemDO updated = assignableWorkitem();
        updated.setVersion(4);
        when(workitemDao.findById(500L)).thenReturn(w, updated);
        when(workitemDao.updateTags(500L, 100L, null, 3, 7L)).thenReturn(1);

        service.updateTags(500L, List.of(), 100L, 7L);

        verify(workitemDao).updateTags(500L, 100L, null, 3, 7L);
    }

    @Test
    void updateTagsRejectsOverlongTag() {
        WorkitemDO w = assignableWorkitem();
        when(workitemDao.findById(500L)).thenReturn(w);

        assertThrows(BizException.class, () -> service.updateTags(500L,
                List.of("x".repeat(65)), 100L, 7L));
        verify(workitemDao, never()).updateTags(anyLong(), anyLong(), any(), anyInt(), anyLong());
    }

    @Test
    void updateTagsAcceptsBoundaryLengthAndCount() {
        WorkitemDO w = assignableWorkitem();
        WorkitemDO updated = assignableWorkitem();
        updated.setVersion(4);
        when(workitemDao.findById(500L)).thenReturn(w, updated);
        when(workitemDao.updateTags(eq(500L), eq(100L), anyString(), eq(3), eq(7L))).thenReturn(1);
        List<String> fiftyTags = new ArrayList<>();
        for (int i = 0; i < 49; i++) {
            fiftyTags.add("tag-" + i);
        }
        fiftyTags.add("x".repeat(64));

        service.updateTags(500L, fiftyTags, 100L, 7L);

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(workitemDao).updateTags(eq(500L), eq(100L), json.capture(), eq(3), eq(7L));
        assertTrue(json.getValue().contains("\"" + "x".repeat(64) + "\""));

        List<String> fiftyOneTags = new ArrayList<>(fiftyTags);
        fiftyOneTags.add("overflow");
        assertThrows(BizException.class, () -> service.updateTags(500L, fiftyOneTags, 100L, 7L));
        verify(workitemDao, times(1)).updateTags(eq(500L), eq(100L), any(), eq(3), eq(7L));
    }

    @Test
    void addActionAppendsNewTagsAndKeepsExistingOrder() {
        WorkitemDO w = assignableWorkitem();
        w.setTags("[\"发布\",\"线上\"]");
        WorkitemDO updated = assignableWorkitem();
        updated.setVersion(4);
        updated.setTags("[\"发布\",\"线上\",\"回归\"]");
        when(workitemDao.findById(500L)).thenReturn(w, updated);
        when(workitemDao.updateTags(eq(500L), eq(100L), eq("[\"发布\",\"线上\",\"回归\"]"), eq(3), eq(7L)))
                .thenReturn(1);

        WorkitemVO vo = service.updateTags(500L, "add", List.of(" 回归 ", "发布"), 100L, 7L,
                AssignmentActor.agent(40013L, "DEV"));

        assertEquals(List.of("发布", "线上", "回归"), vo.getTags());
        ArgumentCaptor<WorkitemEventDO> event = ArgumentCaptor.forClass(WorkitemEventDO.class);
        verify(eventDao).insert(event.capture());
        assertEquals("TAG_CHANGE", event.getValue().getEventType());
        assertEquals("回归", event.getValue().getToVal());
        assertNull(event.getValue().getFromVal());
        assertEquals("AGENT", event.getValue().getActorType());
        assertEquals(40013L, event.getValue().getActorRef());
    }

    @Test
    void removeActionDropsTrimmedMatchesAndIgnoresUnknownTags() {
        WorkitemDO w = assignableWorkitem();
        w.setTags("[\"发布\",\"线上\"]");
        WorkitemDO updated = assignableWorkitem();
        updated.setVersion(4);
        updated.setTags("[\"发布\"]");
        when(workitemDao.findById(500L)).thenReturn(w, updated);
        when(workitemDao.updateTags(eq(500L), eq(100L), eq("[\"发布\"]"), eq(3), eq(7L))).thenReturn(1);

        WorkitemVO vo = service.updateTags(500L, "remove", Arrays.asList(" 线上 ", "不存在", null), 100L, 7L,
                AssignmentActor.human(7L, null));

        assertEquals(List.of("发布"), vo.getTags());
        ArgumentCaptor<WorkitemEventDO> event = ArgumentCaptor.forClass(WorkitemEventDO.class);
        verify(eventDao).insert(event.capture());
        assertEquals("线上", event.getValue().getFromVal());
        assertNull(event.getValue().getToVal());
        assertEquals("HUMAN", event.getValue().getActorType());
        assertEquals(7L, event.getValue().getActorRef());
    }

    @Test
    void removeActionWithoutMatchesIsNoOp() {
        WorkitemDO w = assignableWorkitem();
        w.setTags("[\"发布\",\"线上\"]");
        when(workitemDao.findById(500L)).thenReturn(w);

        WorkitemVO vo = service.updateTags(500L, "remove", List.of("不存在"), 100L, 7L,
                AssignmentActor.human(7L, null));

        assertEquals(List.of("发布", "线上"), vo.getTags());
        verify(workitemDao, never()).updateTags(anyLong(), anyLong(), any(), anyInt(), anyLong());
        verify(eventDao, never()).insert(any());
    }

    @Test
    void addActionFailingOverflowRejectsWholeCall() {
        WorkitemDO w = assignableWorkitem();
        List<String> existing = new ArrayList<>();
        for (int i = 0; i < 49; i++) {
            existing.add("tag-" + i);
        }
        w.setTags(com.aliyun.autowonder.json.JSON.toJSONString(existing));
        when(workitemDao.findById(500L)).thenReturn(w);

        assertThrows(BizException.class, () -> service.updateTags(500L, "add",
                List.of("new-a", "new-b"), 100L, 7L, AssignmentActor.human(7L, null)));
        verify(workitemDao, never()).updateTags(anyLong(), anyLong(), any(), anyInt(), anyLong());
        verify(eventDao, never()).insert(any());
    }

    @Test
    void tagOrderOnlyChangeSkipsWriteAndEvent() {
        WorkitemDO w = assignableWorkitem();
        w.setTags("[\"发布\",\"线上\"]");
        when(workitemDao.findById(500L)).thenReturn(w);

        WorkitemVO vo = service.updateTags(500L, "replace", List.of("线上", "发布"), 100L, 7L,
                AssignmentActor.human(7L, null));

        assertEquals(List.of("发布", "线上"), vo.getTags());
        verify(workitemDao, never()).updateTags(anyLong(), anyLong(), any(), anyInt(), anyLong());
        verify(eventDao, never()).insert(any());
    }

    @Test
    void unknownTagActionIsRejectedWithoutWrite() {
        when(workitemDao.findById(500L)).thenReturn(assignableWorkitem());

        assertThrows(BizException.class, () -> service.updateTags(500L, "rename", List.of("x"), 100L, 7L,
                AssignmentActor.human(7L, null)));
        verify(workitemDao, never()).updateTags(anyLong(), anyLong(), any(), anyInt(), anyLong());
        verify(eventDao, never()).insert(any());
    }

    @Test
    void updateTagsRejectsMissingOrForeignWorkitem() {
        when(workitemDao.findById(500L)).thenReturn(null);
        assertThrows(BizException.class, () -> service.updateTags(500L, List.of("x"), 100L, 7L));

        WorkitemDO foreign = assignableWorkitem();
        foreign.setTenantId(200L);
        when(workitemDao.findById(500L)).thenReturn(foreign);
        assertThrows(BizException.class, () -> service.updateTags(500L, List.of("x"), 100L, 7L));
        verify(workitemDao, never()).updateTags(anyLong(), anyLong(), any(), anyInt(), anyLong());
    }

    @Test
    void tagChangeCasConflictSkipsEvent() {
        WorkitemDO w = assignableWorkitem();
        when(workitemDao.findById(500L)).thenReturn(w);
        when(workitemDao.updateTags(eq(500L), eq(100L), anyString(), eq(3), eq(7L))).thenReturn(0);

        assertThrows(BizException.class, () -> service.updateTags(500L, List.of("发布"), 100L, 7L));

        verify(eventDao, never()).insert(any());
    }

    @Test
    void tagChangeEventKeepsFullDiffWhileSummaryStopsAtFive() {
        WorkitemDO w = assignableWorkitem();
        when(workitemDao.findById(500L)).thenReturn(w, assignableWorkitem());
        when(workitemDao.updateTags(eq(500L), eq(100L), anyString(), eq(3), eq(7L))).thenReturn(1);
        List<String> sevenTags = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            sevenTags.add("tag-" + i);
        }

        service.updateTags(500L, "replace", sevenTags, 100L, 7L, AssignmentActor.human(7L, null));

        ArgumentCaptor<WorkitemEventDO> event = ArgumentCaptor.forClass(WorkitemEventDO.class);
        verify(eventDao).insert(event.capture());
        assertEquals("tag-0、tag-1、tag-2、tag-3、tag-4", event.getValue().getToVal());
        assertTrue(event.getValue().getDetailJson().contains("\"tag-6\""));
        assertTrue(event.getValue().getDetailJson().contains("\"removed\":[]"));
    }

    @Test
    void tagChangeSummaryTruncatesToColumnLength() {
        WorkitemDO w = assignableWorkitem();
        when(workitemDao.findById(500L)).thenReturn(w, assignableWorkitem());
        when(workitemDao.updateTags(eq(500L), eq(100L), anyString(), eq(3), eq(7L))).thenReturn(1);
        List<String> longTags = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            longTags.add("t" + i + "x".repeat(62));
        }

        service.updateTags(500L, "replace", longTags, 100L, 7L, AssignmentActor.human(7L, null));

        ArgumentCaptor<WorkitemEventDO> event = ArgumentCaptor.forClass(WorkitemEventDO.class);
        verify(eventDao).insert(event.capture());
        assertEquals(256, event.getValue().getToVal().length());
    }

    @Test
    void listTagOptionsDelegatesWithFixedLimit() {
        when(workitemDao.listTagOptions(100L, 200)).thenReturn(List.of("发布"));

        assertEquals(List.of("发布"), service.listTagOptions(100L));
    }

    @Test
    void delivery_progress_accumulates_credits_across_agent_runs() {
        stubWorkitemWithSingleStep();
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                creditsDispatch(30L, 40L, 1_000L),
                creditsDispatch(31L, 41L, 2_000L),
                creditsDispatch(32L, 40L, 3_000L)));
        stubAgent(40L, "DEV");
        stubAgent(41L, "CR");
        stubUsageDao(List.of(
                usageRow(30L, 40L, "20"), usageRow(31L, 41L, "20"), usageRow(32L, 40L, "30")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertNotNull(progress.getTotalUsage());
        assertEquals(0, new BigDecimal("70").compareTo(progress.getTotalUsage().getCredits()));
        assertTrue(progress.getTotalUsage().getRuns().stream().allMatch(run -> "AGENT_RUN".equals(run.getLabelKind())));
        assertTrue(new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(progress.getAgents()).findValues("labelKind").isEmpty());
        assertEquals(List.of("DEV run-1", "CR run-1", "DEV run-2"),
                progress.getTotalUsage().getRuns().stream()
                        .map(com.aliyun.autowonder.aiusage.dto.WorkitemUsageRunVO::getLabel).toList());
        AgentDeliveryProgressVO dev = progress.getAgents().stream()
                .filter(agent -> Long.valueOf(40L).equals(agent.getAgentId())).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("50").compareTo(dev.getUsage().getCredits()));
    }

    @Test
    void delivery_progress_omits_credits_summary_when_nothing_recorded() {
        stubWorkitemWithSingleStep();
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(creditsDispatch(30L, 40L, 1_000L)));
        stubAgent(40L, "DEV");
        stubUsageDao(List.of());

        assertNull(service.getDeliveryProgress(100L, 7L).getTotalUsage());
    }

    @Test
    void delivery_progress_includes_clarification_credits_without_dispatch_usage() {
        stubWorkitemWithSingleStep();
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(creditsDispatch(30L, 40L, 1_000L)));
        stubAgent(40L, "DEV");
        stubAgent(41L, "CR");
        stubClarificationUsage(List.of(
                clarificationRow(40L, "5.5"), clarificationRow(40L, "1.5"), clarificationRow(41L, "2")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertNotNull(progress.getTotalUsage());
        assertEquals(0, new BigDecimal("9").compareTo(progress.getTotalUsage().getCredits()));
        assertEquals(List.of("CLARIFICATION", "CLARIFICATION"),
                progress.getTotalUsage().getRuns().stream()
                        .map(com.aliyun.autowonder.aiusage.dto.WorkitemUsageRunVO::getLabelKind).toList());
        assertEquals(List.of("DEV", "CR"), progress.getTotalUsage().getRuns().stream()
                .map(com.aliyun.autowonder.aiusage.dto.WorkitemUsageRunVO::getAgentName).toList());
    }

    @Test
    void delivery_progress_adds_clarification_credits_on_top_of_dispatch_runs() {
        stubWorkitemWithSingleStep();
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(creditsDispatch(30L, 40L, 1_000L)));
        stubAgent(40L, "DEV");
        stubAgent(41L, "CR");
        stubUsageDao(List.of(usageRow(30L, 40L, "20")));
        AgentConversationUsageService conversationUsage = stubClarificationUsage(List.of(
                clarificationRow(40L, "5"), clarificationRow(41L, "2")));

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertNotNull(progress.getTotalUsage());
        assertEquals(0, new BigDecimal("27").compareTo(progress.getTotalUsage().getCredits()));
        assertEquals(List.of("AGENT_RUN", "CLARIFICATION", "CLARIFICATION"),
                progress.getTotalUsage().getRuns().stream()
                        .map(com.aliyun.autowonder.aiusage.dto.WorkitemUsageRunVO::getLabelKind).toList());
        // 数字人级 usage 仍只统计派发，需求澄清只进入工单总计。
        AgentDeliveryProgressVO dev = progress.getAgents().stream()
                .filter(agent -> Long.valueOf(40L).equals(agent.getAgentId())).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("20").compareTo(dev.getUsage().getCredits()));
        verify(conversationUsage).listByWorkitem(7L, 100L, "WORKITEM_CLARIFICATION");
    }

    @Test
    void delivery_progress_keeps_dispatch_usage_when_clarification_query_fails() {
        stubWorkitemWithSingleStep();
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(creditsDispatch(30L, 40L, 1_000L)));
        stubAgent(40L, "DEV");
        stubUsageDao(List.of(usageRow(30L, 40L, "20")));
        AgentConversationUsageService conversationUsage = mock(AgentConversationUsageService.class);
        when(conversationUsage.listByWorkitem(eq(7L), eq(100L), eq("WORKITEM_CLARIFICATION")))
                .thenThrow(new RuntimeException("db down"));
        ReflectionTestUtils.setField(service, "agentConversationUsageService", conversationUsage);

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertNotNull(progress.getTotalUsage());
        assertEquals(0, new BigDecimal("20").compareTo(progress.getTotalUsage().getCredits()));
        assertTrue(progress.getTotalUsage().getRuns().stream()
                .allMatch(run -> "AGENT_RUN".equals(run.getLabelKind())));
    }

    @Test
    void delivery_progress_omits_credits_when_only_zero_clarification_credits_exist() {
        stubWorkitemWithSingleStep();
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(creditsDispatch(30L, 40L, 1_000L)));
        stubClarificationUsage(List.of(clarificationRow(40L, "0")));

        assertNull(service.getDeliveryProgress(100L, 7L).getTotalUsage());
    }

    @Test
    void delivery_progress_credits_summary_degrades_to_null_when_usage_query_fails() {
        stubWorkitemWithSingleStep();
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(creditsDispatch(30L, 40L, 1_000L)));
        stubAgent(40L, "DEV");
        DispatchAiUsageDao usageDao = mock(DispatchAiUsageDao.class);
        when(usageDao.listByDispatchIds(eq(7L), anyList())).thenThrow(new RuntimeException("db down"));
        ReflectionTestUtils.setField(service, "dispatchAiUsageDao", usageDao);

        DeliveryProgressVO progress = service.getDeliveryProgress(100L, 7L);

        assertNull(progress.getTotalUsage());
        assertTrue(progress.getAgents().stream().allMatch(agent -> agent.getUsage() == null));
    }

    private void stubWorkitemWithSingleStep() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L);
        w.setTenantId(7L);
        w.setSdlcId(10L);
        w.setCurrentStepId(20L);
        when(workitemDao.findById(100L)).thenReturn(w);

        SdlcStepDO step = new SdlcStepDO();
        step.setId(20L);
        step.setName("编码实现");
        step.setStepOrder(1);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(step)));
    }

    private void stubAgent(long agentId, String name) {
        AgentDO agent = new AgentDO();
        agent.setId(agentId);
        agent.setName(name);
        when(agentDao.findById(agentId)).thenReturn(agent);
    }

    private void stubUsageDao(List<DispatchAiUsageDO> rows) {
        DispatchAiUsageDao usageDao = mock(DispatchAiUsageDao.class);
        when(usageDao.listByDispatchIds(eq(7L), anyList())).thenReturn(rows);
        ReflectionTestUtils.setField(service, "dispatchAiUsageDao", usageDao);
    }

    private AgentConversationUsageService stubClarificationUsage(List<AgentConversationUsageDO> rows) {
        AgentConversationUsageService usageService = mock(AgentConversationUsageService.class);
        when(usageService.listByWorkitem(eq(7L), eq(100L), eq("WORKITEM_CLARIFICATION")))
                .thenReturn(rows);
        ReflectionTestUtils.setField(service, "agentConversationUsageService", usageService);
        return usageService;
    }

    private AgentConversationUsageDO clarificationRow(long agentId, String credits) {
        AgentConversationUsageDO row = new AgentConversationUsageDO();
        row.setWorkitemId(100L);
        row.setAgentId(agentId);
        row.setChannel("WORKITEM_CLARIFICATION");
        row.setCredits(new BigDecimal(credits));
        return row;
    }

    private DispatchDO creditsDispatch(long id, long agentId, long gmtCreate) {
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(id);
        dispatch.setAgentId(agentId);
        dispatch.setSdlcStepId(20L);
        dispatch.setStatus(DispatchStatus.SUCCEEDED);
        dispatch.setGmtCreate(new Date(gmtCreate));
        return dispatch;
    }

    private DispatchAiUsageDO usageRow(long dispatchId, long agentId, String credits) {
        DispatchAiUsageDO row = new DispatchAiUsageDO();
        row.setWorkitemId(100L);
        row.setDispatchId(dispatchId);
        row.setAgentId(agentId);
        row.setStepId("20");
        row.setCredits(new BigDecimal(credits));
        return row;
    }

    @Test
    void currentDeleteAndHealthProjectionIsBilingualWithoutChangingDiagnosticSources() {
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            WorkitemDO w = new WorkitemDO(); w.setId(9L); w.setTenantId(100L); w.setTitle("工单已创建 <b>raw</b>");
            when(workitemDao.findById(9L)).thenReturn(w);
            when(externalWorkitemLinkDao.listByWorkitem(100L, 9L)).thenReturn(List.of(new ExternalWorkitemLinkDO()));
            for (var locale : List.of(java.util.Locale.SIMPLIFIED_CHINESE, java.util.Locale.US)) {
                org.springframework.context.i18n.LocaleContextHolder.setLocale(locale);
                var vo = service.get(9L);
                assertEquals(locale.equals(java.util.Locale.US) ? "Work items integrated from external platforms cannot be deleted" : "外部平台集成工单不可删除", vo.getDeletableReason());
                assertEquals(w.getTitle(), vo.getTitle()); assertFalse(vo.getDeletable());
                when(externalWorkitemLinkDao.listByWorkitem(100L, 9L)).thenReturn(List.of());
                DispatchDO active = new DispatchDO(); active.setStatus(DispatchStatus.RUNNING);
                when(dispatchDao.listByWorkitem(100L, 9L)).thenReturn(List.of(active));
                vo = service.get(9L);
                assertEquals(locale.equals(java.util.Locale.US) ? "Work item is running. Wait for completion or stop it before deleting" : "工单正在执行中，请等待完成或结束后再删除", vo.getDeletableReason());
                w.setStatusNodeId(1L); StatusNodeDO node = node(1L, "raw-status"); node.setCategory("IN_PROGRESS");
                DispatchDO failed = new DispatchDO(); failed.setStatus(DispatchStatus.TIMEOUT);
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(service, "applyHealth", vo, w, failed, 1_000L, java.util.Map.of(1L, node));
                assertEquals(locale.equals(java.util.Locale.US) ? "The latest execution timed out. The workflow has stopped without automatic recovery; intervene manually." : "最近一次执行超时，流程已停止且无自动恢复，请人工介入", vo.getHealthReason());
                when(externalWorkitemLinkDao.listByWorkitem(100L, 9L)).thenReturn(List.of(new ExternalWorkitemLinkDO()));
            }
            assertEquals("外部平台集成工单不可删除", ErrorCode.WORKITEM_EXTERNAL_NO_DELETE.getMessage());
        } finally { org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous); }
    }


    @Test
    void healthStallAndTerminalProjectInEnglishWithRawStatusPreserved() {
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
            WorkitemDO w = new WorkitemDO(); w.setStatusNodeId(1L);
            StatusNodeDO n = node(1L, "raw"); n.setCategory("IN_PROGRESS");
            DispatchDO d = new DispatchDO(); d.setStatus(DispatchStatus.TIMEOUT);
            WorkitemVO vo = new WorkitemVO();
            org.springframework.test.util.ReflectionTestUtils.invokeMethod(service, "applyHealth", vo, w, d, 4_000_000L, java.util.Map.of(1L,n));
            assertEquals("The latest execution timed out. The workflow has stopped without automatic recovery; intervene manually.", vo.getHealthReason());
            assertEquals("TIMEOUT", d.getStatus());
        } finally { org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous); }
    }
    @Test
    void dispatchFallbackSubstepsTranslateWithoutChangingDispatchStatus() {
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
            DispatchDO d = new DispatchDO(); d.setStatus(DispatchStatus.PAUSING);
            List<com.aliyun.autowonder.workitem.dto.SubStepVO> steps = org.springframework.test.util.ReflectionTestUtils.invokeMethod(service, "dispatchSubSteps", d);
            assertEquals("Start delivery", steps.get(0).getName());
            assertEquals("Wait for the current action to end safely", steps.get(2).getName());
            assertEquals("PAUSING", d.getStatus()); assertEquals("active", steps.get(2).getStatus());
        } finally { org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous); }
    }
    @Test
    void missingHumanGraphNameTranslatesButRealSameLookingNameIsRaw() {
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
            WorkitemDO w = new WorkitemDO(); w.setAssigneeType("HUMAN"); w.setAssigneeRef(7L);
            DispatchDO d = new DispatchDO(); d.setId(1L); d.setStatus(DispatchStatus.SUCCEEDED);
            List<com.aliyun.autowonder.workitem.dto.ProcessGraphNodeVO> nodes = new ArrayList<>();
            List<com.aliyun.autowonder.workitem.dto.ProcessGraphEdgeVO> edges = new ArrayList<>();
            org.springframework.test.util.ReflectionTestUtils.invokeMethod(service, "appendHumanHandoff", w, List.of(d), nodes, edges);
            assertEquals("Human", nodes.get(0).getAgentName());
            nodes.clear(); when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L, "真人", "raw"));
            org.springframework.test.util.ReflectionTestUtils.invokeMethod(service, "appendHumanHandoff", w, List.of(d), nodes, edges);
            assertEquals("真人", nodes.get(0).getAgentName());
        } finally { org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous); }
    }
    @Test
    void restartTokenValidationKeepsTypeCodeAndDiagnosticAtEnglishBoundary() {
        WorkitemDO w = new WorkitemDO(); w.setId(9L); w.setTenantId(100L);
        when(workitemDao.findById(9L)).thenReturn(w);
        var ex = assertThrows(BizException.class, () -> service.assignAs(9L, "HUMAN", 7L, null, null, null, "x".repeat(65), 100L, 7L, null));
        assertEquals("restartToken 长度不能超过 64 个字符", ex.getMessage());
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
            assertEquals("restartToken must not exceed 64 characters.", com.aliyun.autowonder.common.result.Result.fail(ex).getMessage());
            assertEquals(ErrorCode.PARAM_INVALID.getCode(), ex.getCode());
        } finally { org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous); }
    }


    @Test
    void listDeleteReasonsUseSourceAndAnyActiveDispatchInBothLocales() {
        WorkitemDO w = new WorkitemDO(); w.setId(1L); w.setTenantId(100L); w.setTitle("raw <b>title</b>");
        when(workitemDao.count(100L,"REQ",null,null,null,null,false,null,7L,null,null,null,null, null, null, null, null, null, false)).thenReturn(1L);
        when(workitemDao.list(100L,"REQ",null,null,null,null,false,null,7L,null,null,null,null, null, null, null, null, null, false, 0,20)).thenReturn(List.of(w));
        DispatchDO latest = new DispatchDO(); latest.setWorkitemId(1L); latest.setStatus(DispatchStatus.SUCCEEDED);
        DispatchDO older = new DispatchDO(); older.setWorkitemId(1L); older.setStatus(DispatchStatus.RUNNING);
        when(dispatchDao.listLatestByWorkitemIds(100L,List.of(1L))).thenReturn(List.of(latest));
        when(dispatchDao.listByWorkitemIds(100L,List.of(1L))).thenReturn(List.of(older,latest));
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            for (var locale : List.of(java.util.Locale.US,java.util.Locale.SIMPLIFIED_CHINESE)) {
                org.springframework.context.i18n.LocaleContextHolder.setLocale(locale);
                when(externalWorkitemLinkDao.listByWorkitemIds(100L,List.of(1L))).thenReturn(List.of());
                var nativeRow = service.list("REQ",null,null,null,null,false,null,100L,7L,null,null,null, null, null, null, null, null, false, 1,20).getList().get(0);
                assertFalse(nativeRow.getDeletable()); assertEquals("SUCCEEDED",nativeRow.getExecutionStatus());
                assertEquals(com.aliyun.autowonder.common.i18n.SystemMessages.render(ErrorCode.WORKITEM_RUNNING_NO_DELETE.getMessageKey(),new Object[0],ErrorCode.WORKITEM_RUNNING_NO_DELETE.getMessage()),nativeRow.getDeletableReason());
                var link = new ExternalWorkitemLinkDO(); link.setWorkitemId(1L);
                when(externalWorkitemLinkDao.listByWorkitemIds(100L,List.of(1L))).thenReturn(List.of(link));
                var externalRow = service.list("REQ",null,null,null,null,false,null,100L,7L,null,null,null, null, null, null, null, null, false, 1,20).getList().get(0);
                assertEquals("EXTERNAL", externalRow.getSourceType()); assertFalse(externalRow.getDeletable());
                assertEquals(com.aliyun.autowonder.common.i18n.SystemMessages.render(ErrorCode.WORKITEM_EXTERNAL_NO_DELETE.getMessageKey(),new Object[0],ErrorCode.WORKITEM_EXTERNAL_NO_DELETE.getMessage()),externalRow.getDeletableReason());
            }
        } finally { org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous); }
    }
    @Test
    void healthMetadataRetainsExactMinutesAndDoesNotCreateWarningsForHealthyCategories() {
        WorkitemDO w = new WorkitemDO(); w.setStatusNodeId(1L); StatusNodeDO node = node(1L,"raw"); node.setCategory("IN_PROGRESS");
        DispatchDO d = new DispatchDO(); d.setStatus(DispatchStatus.RUNNING); d.setGmtModified(new Date(0L)); WorkitemVO vo = new WorkitemVO();
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.US);
            ReflectionTestUtils.invokeMethod(service,"applyHealth",vo,w,d,4_000_000L,java.util.Map.of(1L,node));
            assertEquals(66L,vo.getHealthStalledMinutes());
            assertEquals("Execution has stalled for over 66 minutes without progress; intervene manually.",vo.getHealthReason());
            assertEquals("执行已卡住超过 66 分钟无进展，请人工介入", WorkitemHealthEvaluator.evaluate("IN_PROGRESS",d,4_000_000L,3_600_000L).reason());
            node.setCategory("DONE"); d.setStatus(DispatchStatus.FAILED);
            ReflectionTestUtils.invokeMethod(service,"applyHealth",vo,w,d,4_000_000L,java.util.Map.of(1L,node));
            assertEquals("OK",vo.getHealth()); assertNull(vo.getHealthReason()); assertNull(vo.getHealthStalledMinutes());
        } finally { org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous); }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullSource
    @org.junit.jupiter.params.provider.ValueSource(strings={"", "  "})
    void actualHumanAssignmentCarriesOnlyMissingHumanNameIntentWithoutChangingHistory(String name) {
        if(name!=null)when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L,name,null));
        var before = assignableWorkitem(); before.setTitle("raw title"); before.setAssigneeType("AGENT"); before.setAssigneeRef(40014L);
        var after = assignableWorkitem(); after.setTitle("raw title"); after.setAssigneeType("HUMAN"); after.setAssigneeRef(99L);
        when(workitemDao.findById(500L)).thenReturn(before, after);
        when(workitemDao.updateAssignee(500L, 100L, "HUMAN", 99L, 3, 7L)).thenReturn(1);
        doAnswer(i -> { i.<WorkitemEventDO>getArgument(0).setId(9001L); return null; }).when(eventDao).insert(any());
        service.assign(500L, "HUMAN", 99L, null, null, 100L, 7L);
        var published = ArgumentCaptor.forClass(WorkitemHumanAssignedEvent.class);
        verify(eventPublisher).publishEvent(published.capture());
        assertEquals("用户", published.getValue().actorDisplayName());
        var history = ArgumentCaptor.forClass(WorkitemEventDO.class); verify(eventDao).insert(history.capture());
        assertEquals("HUMAN", history.getValue().getActorType()); assertEquals(7L, history.getValue().getActorRef());
        assertFalse(history.getValue().getDetailJson().contains("actorNameKind"));
        assertEquals("HUMAN_NAME_FALLBACK", new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(published.getValue()).path("actorNameKind").asText());
        assertEquals("User assigned work item “raw title” to raw recipient.",
                com.aliyun.autowonder.notification.RecipientNotificationTestSupport.watchedAssignment(published.getValue(), "\"en-US\"").getContent());
        assertEquals("用户 将「raw title」指派给了 raw recipient",
                com.aliyun.autowonder.notification.RecipientNotificationTestSupport.watchedAssignment(published.getValue(), "\"zh-CN\"").getContent());
    }

    @Test
    void explicitAgentFallbackProvenanceReachesRecipientWhileOldFactoryAndAuthoredNamesStayRaw() {
        var before=assignableWorkitem();before.setTitle("raw");before.setAssigneeType("AGENT");before.setAssigneeRef(40014L);
        var after=assignableWorkitem();after.setTitle("raw");after.setAssigneeType("HUMAN");after.setAssigneeRef(99L);
        when(workitemDao.findById(500L)).thenReturn(before,after);
        when(workitemDao.updateAssignee(500L,100L,"HUMAN",99L,3,7L)).thenReturn(1);
        doAnswer(i->{i.<WorkitemEventDO>getArgument(0).setId(9001L);return null;}).when(eventDao).insert(any());
        service.assignAs(500L,"HUMAN",99L,null,null,100L,7L,
                new AssignmentActor("AGENT",40014L,"数字人",AssignmentActor.AGENT_NAME_FALLBACK));
        var published=ArgumentCaptor.forClass(WorkitemHumanAssignedEvent.class);verify(eventPublisher).publishEvent(published.capture());
        assertEquals("数字人",published.getValue().actorDisplayName());
        assertEquals("Agent assigned work item “raw” to raw recipient.",
                com.aliyun.autowonder.notification.RecipientNotificationTestSupport.watchedAssignment(published.getValue(),"\"en-US\"").getContent());
        for(var actor:java.util.List.of(AssignmentActor.agent(40014L,"数字人"),AssignmentActor.human(7L,"用户"),AssignmentActor.system("系统"))){
            var legacy=new WorkitemHumanAssignedEvent(100,500,"raw",9001,99,actor.type(),actor.ref(),actor.displayName(),null);
            assertEquals(actor.displayName()+" assigned work item “raw” to raw recipient.",
                    com.aliyun.autowonder.notification.RecipientNotificationTestSupport.watchedAssignment(legacy,"\"en-US\"").getContent());
        }
    }

    @Test void actualHumanNameEqualToFallbackRemainsRawAtSourceAndRecipient() {
        var before=assignableWorkitem();before.setTitle("raw");before.setAssigneeType("AGENT");before.setAssigneeRef(40014L);
        var after=assignableWorkitem();after.setTitle("raw");after.setAssigneeType("HUMAN");after.setAssigneeRef(99L);
        when(workitemDao.findById(500L)).thenReturn(before,after);
        when(workitemDao.updateAssignee(500L,100L,"HUMAN",99L,3,7L)).thenReturn(1);
        when(userDao.findByIdIncludingDeleted(7L)).thenReturn(human(7L,"用户",null));
        doAnswer(i->{i.<WorkitemEventDO>getArgument(0).setId(9001L);return null;}).when(eventDao).insert(any());
        service.assign(500L,"HUMAN",99L,null,null,100L,7L);
        var published=ArgumentCaptor.forClass(WorkitemHumanAssignedEvent.class);verify(eventPublisher).publishEvent(published.capture());
        assertNull(published.getValue().actorNameKind());assertEquals("用户",published.getValue().actorDisplayName());
        assertEquals("用户 assigned work item “raw” to raw recipient.",
                com.aliyun.autowonder.notification.RecipientNotificationTestSupport.watchedAssignment(published.getValue(),"\"en-US\"").getContent());
    }


    @Test
    void delivery_progress_summary_is_a_bounded_revision_and_never_streams_the_full_history() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L); w.setTenantId(7L); w.setGmtModified(new Date(170_000L));
        when(workitemDao.findById(100L)).thenReturn(w);
        DispatchDO running = dispatch(301L, 0L, 41L, DispatchStatus.RUNNING, 10_000L, 90_000L, null);
        DispatchDO done = dispatch(302L, 0L, 41L, DispatchStatus.SUCCEEDED, 20_000L, 120_000L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(running, done));
        when(runtimeEventDao.latestProgressEventId(7L, 100L, List.of(301L, 302L))).thenReturn(900L);

        var summary = service.getDeliveryProgressSummary(100L, 7L);

        assertEquals("900:120000:170000", summary.getRevision());
        assertTrue(summary.getActive());
        assertFalse(summary.getClosed());
        verify(runtimeEventDao).latestProgressEventId(7L, 100L, List.of(301L, 302L));
        verify(runtimeEventDao, never()).streamForProgress(anyLong(), anyLong(), anyList(), any());
    }

    @Test
    void delivery_progress_summary_folds_control_flags_and_closed_into_the_revision() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L); w.setTenantId(7L); w.setGmtModified(new Date(170_000L));
        when(workitemDao.findById(100L)).thenReturn(w);
        DispatchDO paused = dispatch(301L, 0L, 41L, DispatchStatus.PAUSING, 10_000L, 90_000L, null);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(paused));
        when(runtimeEventDao.latestProgressEventId(7L, 100L, List.of(301L))).thenReturn(900L);
        var recovery = mock(com.aliyun.autowonder.dispatch.DispatchRecoveryService.class);
        when(recovery.closed(7L, 100L)).thenReturn(true);
        when(recovery.controlStates(7L, List.of(301L))).thenReturn(java.util.Map.of(301L,
                new com.aliyun.autowonder.dispatch.DispatchRecoveryService.ControlState(
                        false, false, false, 5L, null, null)));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "deliveryRecoveryService", recovery);

        var idle = service.getDeliveryProgressSummary(100L, 7L);

        when(recovery.controlStates(7L, List.of(301L))).thenReturn(java.util.Map.of(301L,
                new com.aliyun.autowonder.dispatch.DispatchRecoveryService.ControlState(
                        true, false, false, 5L, null, null)));
        var cancelRequested = service.getDeliveryProgressSummary(100L, 7L);

        assertTrue(idle.getClosed());
        assertTrue(idle.getActive());
        assertTrue(idle.getRevision().startsWith("900:90000:170000:"));
        assertNotEquals(idle.getRevision(), cancelRequested.getRevision());
        assertTrue(cancelRequested.getRevision().startsWith("900:90000:170000:"));

        when(recovery.controlStates(7L, List.of(301L))).thenReturn(java.util.Collections.singletonMap(301L, null));
        assertEquals("900:90000:170000:c", service.getDeliveryProgressSummary(100L, 7L).getRevision());
        when(recovery.controlStates(7L, List.of(301L))).thenReturn(null);
        assertEquals("900:90000:170000:c", service.getDeliveryProgressSummary(100L, 7L).getRevision());
        when(recovery.controlStates(7L, List.of(301L))).thenReturn(java.util.Map.of());
        assertEquals("900:90000:170000:c", service.getDeliveryProgressSummary(100L, 7L).getRevision());

        when(recovery.closed(7L, 100L)).thenReturn(false);
        var reopened = service.getDeliveryProgressSummary(100L, 7L);
        assertEquals("900:90000:170000:o", reopened.getRevision());
        assertFalse(reopened.getClosed());
        assertNotEquals(idle.getRevision(), reopened.getRevision(), "关闭/重开翻转必须改变 revision");
    }

    @Test
    void delivery_progress_summary_without_dispatches_skips_the_event_scan_and_control_lookup() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L); w.setTenantId(7L); w.setGmtModified(new Date(50_000L));
        when(workitemDao.findById(100L)).thenReturn(w);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(null);
        var recovery = mock(com.aliyun.autowonder.dispatch.DispatchRecoveryService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "deliveryRecoveryService", recovery);

        var summary = service.getDeliveryProgressSummary(100L, 7L);

        assertEquals("0:0:50000:o", summary.getRevision());
        assertFalse(summary.getActive());
        assertFalse(summary.getClosed());
        verify(runtimeEventDao, never()).latestProgressEventId(anyLong(), anyLong(), anyList());
        verify(recovery, never()).controlStates(anyLong(), anyList());
    }

    @Test
    void delivery_progress_summary_treats_a_missing_event_row_as_zero() {
        WorkitemDO w = new WorkitemDO();
        w.setId(100L); w.setTenantId(7L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(
                dispatch(301L, 0L, 41L, DispatchStatus.PENDING, 10_000L, 0L, null)));
        when(runtimeEventDao.latestProgressEventId(7L, 100L, List.of(301L))).thenReturn(null);

        var summary = service.getDeliveryProgressSummary(100L, 7L);

        assertEquals("0:0:0", summary.getRevision());
        assertTrue(summary.getActive());
    }

    @Test
    void delivery_progress_summary_requires_an_existing_workitem() {
        when(workitemDao.findById(404L)).thenReturn(null);

        BizException error = assertThrows(BizException.class,
                () -> service.getDeliveryProgressSummary(404L, 7L));

        assertEquals(ErrorCode.WORKITEM_NOT_FOUND.getCode(), error.getCode());
        verify(dispatchDao, never()).listByWorkitem(anyLong(), anyLong());
    }

    @Test
    void queued_handoff_does_not_surface_previous_dispatch_failure_as_current_error() {
        WorkitemDO w = new WorkitemDO(); w.setId(100L); w.setTenantId(7L); w.setSdlcId(10L);
        w.setCurrentStepId(101L); w.setAssigneeType("AGENT"); w.setAssigneeRef(41L);
        when(workitemDao.findById(100L)).thenReturn(w);
        when(sdlcResolver.resolveSdlcId(7L,41L)).thenReturn(10L);
        when(sdlcStepDao.listBySdlc(10L)).thenReturn(new ArrayList<>(List.of(step(101L,10L,1,"分析"),step(102L,10L,2,"实施"))));
        String failure = "step gate: checklist not fully checked: cl_2 remains pending";
        DispatchDO old = dispatch(11664L,102L,41L,DispatchStatus.FAILED,70000L,80000L,failure);
        DispatchDO queued = dispatch(11761L,101L,41L,DispatchStatus.PENDING,90000L,90000L,null);
        when(dispatchDao.listByWorkitem(7L,100L)).thenReturn(List.of(old,queued));
        stubProgressEvents(List.of(runtimeEvent(1L,11664L,41L,"step.failed",2,"实施",80000L,failure)));
        when(agentDao.findById(41L)).thenReturn(agent(41L,"RD"));
        var recovery = mock(com.aliyun.autowonder.dispatch.DispatchRecoveryService.class);
        when(recovery.waitingReasons(7L,List.of(11761L))).thenReturn(Map.of(11761L,"NO_EXECUTOR_CAPACITY"));
        org.springframework.test.util.ReflectionTestUtils.setField(service,"deliveryRecoveryService",recovery);
        var progress = service.getDeliveryProgress(100L,7L); var worker = progress.getAgents().getFirst();
        assertEquals(11761L,worker.getCurrentDispatchId()); assertEquals("PENDING",worker.getExecutionStatus());
        assertEquals("NO_EXECUTOR_CAPACITY",worker.getWaitingReason());
        assertEquals("PENDING",worker.getSteps().getFirst().getExecutionStatus());
        assertNull(worker.getSteps().get(1).getError());
        assertEquals("pending",worker.getSteps().get(1).getStatus());
        assertEquals(failure,worker.getSteps().get(1).getAttempts().getFirst().getError());
        assertEquals("NO_EXECUTOR_CAPACITY",progress.getExecutions().getLast().getWaitingReason());
        queued.setStatus(DispatchStatus.RUNNING);
        var started = service.getDeliveryProgress(100L,7L).getAgents().getFirst();
        assertEquals("RUNNING",started.getExecutionStatus()); assertNull(started.getWaitingReason());
    }

    @Test
    void lifecycleHookObservesTerminalReopenAndOrdinaryTransitions() {
        com.aliyun.autowonder.approval.ApprovalLifecycleHook hook =
                mock(com.aliyun.autowonder.approval.ApprovalLifecycleHook.class);
        service.setApprovalLifecycleHook(hook);
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(200L);
        workitem.setTenantId(100L);
        workitem.setTemplateId(200L);
        workitem.setStatusNodeId(300L);
        workitem.setVersion(0);
        when(workitemDao.findById(200L)).thenReturn(workitem);
        when(templateDao.findById(200L)).thenReturn(template(200L));
        when(nodeDao.findById(300L)).thenReturn(lifecycleNode(300L, "new", "INIT"));
        when(nodeDao.findById(400L)).thenReturn(lifecycleNode(400L, "done", "DONE"));
        when(nodeDao.findById(500L)).thenReturn(lifecycleNode(500L, "canceled", "CANCELED"));
        when(nodeDao.findById(600L)).thenReturn(lifecycleNode(600L, "doing", "IN_PROGRESS"));
        when(workitemDao.updateStatus(anyLong(), anyLong(), anyLong(), any(), any())).thenReturn(1);

        service.transition(200L, 400L, 100L, 7L);
        verify(hook).onTerminal(100L, 200L, "DONE");

        workitem.setStatusNodeId(400L);
        service.transition(200L, 300L, 100L, 7L);
        verify(hook).onReopened(100L, 200L);

        workitem.setStatusNodeId(300L);
        service.transition(200L, 500L, 100L, 7L);
        verify(hook).onTerminal(100L, 200L, "CANCELED");

        reset(hook);
        workitem.setStatusNodeId(300L);
        service.transition(200L, 600L, 100L, 7L);
        verify(hook, never()).onTerminal(anyLong(), anyLong(), anyString());
        verify(hook, never()).onReopened(anyLong(), anyLong());
    }

    private StatusNodeDO lifecycleNode(long id, String code, String category) {
        StatusNodeDO node = new StatusNodeDO();
        node.setId(id);
        node.setTenantId(100L);
        node.setTemplateId(200L);
        node.setCode(code);
        node.setCategory(category);
        return node;
    }

    @Test
    void configure_delivery_validates_workitem_agent_and_sdlc_targets() {
        assertEquals(ErrorCode.WORKITEM_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L)).getCode());

        WorkitemDO foreign = new WorkitemDO();
        foreign.setId(1L);
        foreign.setTenantId(200L);
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(foreign);
        assertEquals(ErrorCode.WORKITEM_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L)).getCode());

        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(1L);
        workitem.setTenantId(100L);
        workitem.setVersion(0);
        workitem.setAssigneeType("AGENT");
        workitem.setAssigneeRef(41L);
        workitem.setSdlcId(30003L);
        workitem.setAssignOperatorId(7L);
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(workitem);

        assertEquals(ErrorCode.PARAM_INVALID.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 0L, 30003L, null, 100L, 7L)).getCode());

        AgentDO foreignAgent = new AgentDO();
        foreignAgent.setId(40013L);
        foreignAgent.setTenantId(200L);
        when(agentDao.findById(40013L)).thenReturn(foreignAgent);
        assertEquals(ErrorCode.AGENT_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L)).getCode());

        AgentDO agent = new AgentDO();
        agent.setId(40013L);
        agent.setTenantId(100L);
        when(agentDao.findById(40013L)).thenReturn(agent);

        when(squadMemberDao.findBySquadAndAgent(55L, 40013L)).thenReturn(null);
        assertEquals(ErrorCode.SQUAD_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, 55L, 100L, 7L)).getCode());

        when(sdlcDao.findById(999L)).thenReturn(null);
        assertEquals(ErrorCode.SDLC_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 999L, null, 100L, 7L)).getCode());
    }

    @Test
    void configure_delivery_rejects_busy_or_scheduled_execution() {        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(1L);
        workitem.setTenantId(100L);
        workitem.setVersion(0);
        workitem.setAssigneeType("AGENT");
        workitem.setAssigneeRef(41L);
        workitem.setSdlcId(30003L);
        workitem.setAssignOperatorId(7L);
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(workitem);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(30003L);
        sdlc.setTenantId(100L);
        when(sdlcDao.findById(30003L)).thenReturn(sdlc);

        DispatchDO running = new DispatchDO();
        running.setStatus("RUNNING");
        when(dispatchDao.listByWorkitem(100L, 1L)).thenReturn(List.of(running));
        BizException busy = assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L));
        assertEquals("workitem.execution_configuration_busy", busy.getMessageKey());

        when(dispatchDao.listByWorkitem(100L, 1L)).thenReturn(List.of());
        workitem.setScheduledStartAt(new Date());
        BizException scheduled = assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L));
        assertEquals("workitem.execution_configuration_busy", scheduled.getMessageKey());
    }

    @Test
    void configure_delivery_rejects_negative_targets_null_agent_and_foreign_sdlc() {
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(1L);
        workitem.setTenantId(100L);
        workitem.setVersion(0);
        workitem.setAssigneeType("AGENT");
        workitem.setAssigneeRef(41L);
        workitem.setSdlcId(30003L);
        workitem.setAssignOperatorId(7L);
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(workitem);

        assertEquals(ErrorCode.PARAM_INVALID.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, -1L, null, 100L, 7L)).getCode());
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, -1L, 100L, 7L)).getCode());

        when(agentDao.findById(40013L)).thenReturn(null);
        assertEquals(ErrorCode.AGENT_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L)).getCode());

        AgentDO agent = new AgentDO();
        agent.setId(40013L);
        agent.setTenantId(100L);
        when(agentDao.findById(40013L)).thenReturn(agent);
        SdlcDO foreignSdlc = new SdlcDO();
        foreignSdlc.setId(30003L);
        foreignSdlc.setTenantId(200L);
        when(sdlcDao.findById(30003L)).thenReturn(foreignSdlc);
        assertEquals(ErrorCode.SDLC_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L)).getCode());
    }

    @Test
    void configure_delivery_updates_targets_and_invalidates_approvals() {
        var guard = mock(com.aliyun.autowonder.approval.ApprovalAdmissionGuard.class);
        service.setExecutionApprovalGuard(guard);
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(1L);
        workitem.setTenantId(100L);
        workitem.setVersion(0);
        workitem.setAssigneeType("HUMAN");
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(workitem);
        AgentDO agent = new AgentDO();
        agent.setId(40013L);
        agent.setTenantId(100L);
        when(agentDao.findById(40013L)).thenReturn(agent);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(30003L);
        sdlc.setTenantId(100L);
        when(sdlcDao.findById(30003L)).thenReturn(sdlc);
        when(dispatchDao.listByWorkitem(100L, 1L)).thenReturn(List.of());
        when(workitemDao.updateAssignee(1L, 100L, "AGENT", 40013L, 0, 7L)).thenReturn(1);
        when(workitemDao.updateSdlcAndStep(1L, 100L, 30003L, null, 1, 7L)).thenReturn(1);
        when(workitemDao.updateAssignOperator(1L, 100L, 7L, 2, 7L)).thenReturn(1);

        WorkitemDO updated = new WorkitemDO();
        updated.setId(1L);
        updated.setTenantId(100L);
        updated.setAssigneeType("AGENT");
        updated.setAssigneeRef(40013L);
        updated.setSdlcId(30003L);
        updated.setVersion(2);
        when(workitemDao.findById(1L)).thenReturn(updated);

        assertNotNull(service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L));
        verify(guard).executionConfigurationChanged(100L, 1L);
    }

    @Test
    void interaction_rebind_returns_false_when_the_guard_denies() {
        var guard = mock(com.aliyun.autowonder.approval.ApprovalAdmissionGuard.class);
        service.setExecutionApprovalGuard(guard);
        when(guard.preflight(100L, 200L, 40013L, 30003L))
                .thenReturn(new com.aliyun.autowonder.approval.ApprovalService.ExecutionPreflight(true, false, "SPEC_CHANGED", null));

        assertFalse(service.tryRebindForInteractionRework(100L, 200L, 40013L, 30003L, 300031L, 7L, null));
    }

    @Test
    void discussion_summary_rejects_missing_or_foreign_workitems() {
        when(workitemDao.findById(1L)).thenReturn(null);
        assertEquals(ErrorCode.WORKITEM_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.addDiscussionSummary(1L, "s", 100L, 3L)).getCode());

        WorkitemDO foreign = new WorkitemDO();
        foreign.setId(1L);
        foreign.setTenantId(200L);
        when(workitemDao.findById(1L)).thenReturn(foreign);
        assertEquals(ErrorCode.WORKITEM_NOT_FOUND.getCode(), assertThrows(BizException.class,
                () -> service.addDiscussionSummary(1L, "s", 100L, 3L)).getCode());
    }

    @Test
    void configure_delivery_returns_unchanged_when_the_target_already_matches() {
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(1L);
        workitem.setTenantId(100L);
        workitem.setVersion(0);
        workitem.setAssigneeType("AGENT");
        workitem.setAssigneeRef(40013L);
        workitem.setSdlcId(30003L);
        workitem.setAssignOperatorId(7L);
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(workitem);
        AgentDO agent = new AgentDO();
        agent.setId(40013L);
        agent.setTenantId(100L);
        when(agentDao.findById(40013L)).thenReturn(agent);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(30003L);
        sdlc.setTenantId(100L);
        when(sdlcDao.findById(30003L)).thenReturn(sdlc);

        assertNotNull(service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L));
        verify(workitemDao, never()).updateAssignee(anyLong(), anyLong(), anyString(), anyLong(), anyInt(), anyLong());
    }

    @Test
    void configure_delivery_checks_availability_and_reports_version_conflicts() {
        var availability = mock(ExecutionAvailabilityService.class);
        service.setExecutionAvailabilityService(availability);
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(1L);
        workitem.setTenantId(100L);
        workitem.setVersion(0);
        workitem.setAssigneeType("HUMAN");
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(workitem);
        AgentDO agent = new AgentDO();
        agent.setId(40013L);
        agent.setTenantId(100L);
        when(agentDao.findById(40013L)).thenReturn(agent);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(30003L);
        sdlc.setTenantId(100L);
        when(sdlcDao.findById(30003L)).thenReturn(sdlc);
        when(dispatchDao.listByWorkitem(100L, 1L)).thenReturn(null);
        when(workitemDao.updateAssignee(1L, 100L, "AGENT", 40013L, 0, 7L)).thenReturn(0);

        assertEquals(ErrorCode.WORKITEM_VERSION_CONFLICT.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L)).getCode());
        verify(availability).requireStartable(100L, 40013L, 30003L);
    }

    @Test
    void configure_delivery_skips_an_unchanged_sdlc_and_reports_sdlc_conflicts() {
        WorkitemDO unchanged = new WorkitemDO();
        unchanged.setId(1L);
        unchanged.setTenantId(100L);
        unchanged.setVersion(0);
        unchanged.setAssigneeType("HUMAN");
        unchanged.setSdlcId(30003L);
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(unchanged);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(30003L);
        sdlc.setTenantId(100L);
        when(sdlcDao.findById(30003L)).thenReturn(sdlc);
        when(dispatchDao.listByWorkitem(100L, 1L)).thenReturn(List.of());
        when(workitemDao.updateAssignee(1L, 100L, "AGENT", 40013L, 0, 7L)).thenReturn(1);
        when(workitemDao.updateAssignOperator(1L, 100L, 7L, 1, 7L)).thenReturn(1);
        WorkitemDO updated = new WorkitemDO();
        updated.setId(1L);
        updated.setTenantId(100L);
        when(workitemDao.findById(1L)).thenReturn(updated);

        assertNotNull(service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L));
        verify(workitemDao, never()).updateSdlcAndStep(anyLong(), anyLong(), anyLong(), any(), anyInt(), anyLong());

        WorkitemDO noSdlc = new WorkitemDO();
        noSdlc.setId(1L);
        noSdlc.setTenantId(100L);
        noSdlc.setVersion(0);
        noSdlc.setAssigneeType("HUMAN");
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(noSdlc);
        when(workitemDao.updateAssignee(1L, 100L, "AGENT", 40013L, 0, 7L)).thenReturn(1);
        when(workitemDao.updateSdlcAndStep(1L, 100L, 30003L, null, 1, 7L)).thenReturn(0);

        assertEquals(ErrorCode.WORKITEM_VERSION_CONFLICT.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L)).getCode());
    }

    @Test
    void configure_delivery_reports_operator_version_conflicts() {
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(1L);
        workitem.setTenantId(100L);
        workitem.setVersion(0);
        workitem.setAssigneeType("HUMAN");
        workitem.setSdlcId(30003L);
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(workitem);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(30003L);
        sdlc.setTenantId(100L);
        when(sdlcDao.findById(30003L)).thenReturn(sdlc);
        when(dispatchDao.listByWorkitem(100L, 1L)).thenReturn(List.of());
        when(workitemDao.updateAssignee(1L, 100L, "AGENT", 40013L, 0, 7L)).thenReturn(1);
        when(workitemDao.updateAssignOperator(1L, 100L, 7L, 1, 7L)).thenReturn(0);

        assertEquals(ErrorCode.WORKITEM_VERSION_CONFLICT.getCode(), assertThrows(BizException.class,
                () -> service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L)).getCode());
    }

    @Test
    void configure_delivery_ignores_paused_dispatches() {
        WorkitemDO workitem = new WorkitemDO();        workitem.setId(1L);
        workitem.setTenantId(100L);
        workitem.setVersion(0);
        workitem.setAssigneeType("AGENT");
        workitem.setAssigneeRef(41L);
        workitem.setSdlcId(30003L);
        workitem.setAssignOperatorId(7L);
        when(workitemDao.findByIdForUpdate(1L, 100L)).thenReturn(workitem);
        SdlcDO sdlc = new SdlcDO();
        sdlc.setId(30003L);
        sdlc.setTenantId(100L);
        when(sdlcDao.findById(30003L)).thenReturn(sdlc);
        DispatchDO paused = new DispatchDO();
        paused.setStatus("PAUSED");
        when(dispatchDao.listByWorkitem(100L, 1L)).thenReturn(List.of(paused));
        when(workitemDao.updateAssignee(1L, 100L, "AGENT", 40013L, 0, 7L)).thenReturn(1);
        when(workitemDao.updateSdlcAndStep(1L, 100L, 30003L, null, 1, 7L)).thenReturn(1);
        when(workitemDao.updateAssignOperator(1L, 100L, 7L, 2, 7L)).thenReturn(1);
        WorkitemDO updated = new WorkitemDO();
        updated.setId(1L);
        updated.setTenantId(100L);
        when(workitemDao.findById(1L)).thenReturn(updated);

        assertNotNull(service.configureDelivery(1L, 40013L, 30003L, null, 100L, 7L));
    }

    @Test
    void scheduled_start_rejects_a_past_timestamp() {
        WorkitemDO workitem = new WorkitemDO();
        workitem.setId(1L);
        workitem.setTenantId(100L);
        workitem.setVersion(0);
        when(workitemDao.findById(1L)).thenReturn(workitem);

        assertEquals(ErrorCode.PARAM_INVALID.getCode(), assertThrows(BizException.class,
                () -> service.updateScheduledStart(1L, new Date(System.currentTimeMillis() - 60_000L), false,
                        100L, 7L)).getCode());
    }
}
