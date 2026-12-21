package com.aliyun.autowonder.mcp;

import com.aliyun.autowonder.access.WorkspaceAccessLevel;
import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.dispatch.DispatchDO;
import com.aliyun.autowonder.dispatch.DispatchDao;
import com.aliyun.autowonder.memory.dto.MemoryVO;
import com.aliyun.autowonder.memory.store.MemoryStoreApplicationService;
import com.aliyun.autowonder.memory.store.PersonalMcpMemoryService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DispatchMemorySearchCustomizationTest {

    private static final long WORKSPACE_ID = 10005L;
    private static final long USER_ID = 7L;
    private static final long DISPATCH_ID = 30570L;
    private static final long AGENT_ID = 10039L;

    @Test
    void squadScopeSearchesSquadStoreInsteadOfFailing() throws Throwable {
        DispatchDao dispatchDao = mock(DispatchDao.class);
        PersonalMcpMemoryService memories = mock(PersonalMcpMemoryService.class);
        when(dispatchDao.findById(DISPATCH_ID)).thenReturn(dispatch("WORKITEM"));
        when(memories.search(WORKSPACE_ID, USER_ID, false, "GB", "SQUAD", 10010L, null, 1, 20))
                .thenReturn(List.of(view("SQUAD", 10010L)));
        ProceedingJoinPoint joinPoint = joinPoint(Map.of(
                "keyword", "GB", "scope", "squad", "ownerRef", 10010));

        @SuppressWarnings("unchecked")
        List<MemoryVO> result = (List<MemoryVO>) customization(dispatchDao, memories)
                .searchSharedMemory(joinPoint);

        assertEquals(1, result.size());
        assertEquals("SQUAD", result.get(0).getScope());
        assertEquals(10010L, result.get(0).getOwnerRef());
        assertEquals("共用规则正文", result.get(0).getContentMd());
        assertEquals("ADOPTED", result.get(0).getStatus());
        verify(joinPoint, never()).proceed();
    }

    @Test
    void orgScopePassesPagingAndTypeFilters() throws Throwable {
        DispatchDao dispatchDao = mock(DispatchDao.class);
        PersonalMcpMemoryService memories = mock(PersonalMcpMemoryService.class);
        when(dispatchDao.findById(DISPATCH_ID)).thenReturn(dispatch("WORKITEM"));
        when(memories.search(WORKSPACE_ID, USER_ID, false, null, "ORG", 0L, "reference", 2, 10))
                .thenReturn(List.of(view("ORG", 0L)));
        ProceedingJoinPoint joinPoint = joinPoint(Map.of(
                "scope", "ORG", "ownerRef", "0", "type", "reference", "page", 2, "size", 10));

        Object result = customization(dispatchDao, memories).searchSharedMemory(joinPoint);

        assertTrue(result instanceof List<?>);
        verify(joinPoint, never()).proceed();
    }

    @Test
    void agentOrUnknownScopeFallsBackToUpstream() throws Throwable {
        DispatchDao dispatchDao = mock(DispatchDao.class);
        PersonalMcpMemoryService memories = mock(PersonalMcpMemoryService.class);
        DispatchMemorySearchCustomization customization =
                customization(dispatchDao, memories);

        assertEquals("upstream", customization.searchSharedMemory(joinPoint(Map.of())));
        assertEquals("upstream", customization.searchSharedMemory(joinPoint(Map.of("scope", "AGENT"))));
        assertEquals("upstream", customization.searchSharedMemory(joinPoint(Map.of("scope", "TEAM"))));
        verifyNoInteractions(dispatchDao, memories);
    }

    @Test
    void personalCredentialFallsBackToUpstream() throws Throwable {
        DispatchDao dispatchDao = mock(DispatchDao.class);
        PersonalMcpMemoryService memories = mock(PersonalMcpMemoryService.class);
        McpAccessTokenService.Principal personal = McpAccessTokenService.Principal.personal(USER_ID, 9L);
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        when(joinPoint.getArgs()).thenReturn(new Object[]{
                personal, DispatchMemorySearchCustomization.SEARCH_MEMORIES, Map.of("scope", "SQUAD")});
        when(joinPoint.proceed()).thenReturn("upstream");

        assertEquals("upstream", customization(dispatchDao, memories).searchSharedMemory(joinPoint));
        verifyNoInteractions(dispatchDao, memories);
    }

    @Test
    void unknownDispatchFailsClosed() {
        DispatchDao dispatchDao = mock(DispatchDao.class);
        PersonalMcpMemoryService memories = mock(PersonalMcpMemoryService.class);
        when(dispatchDao.findById(DISPATCH_ID)).thenReturn(null);

        BizException error = assertThrows(BizException.class,
                () -> customization(dispatchDao, memories).searchSharedMemory(joinPoint(Map.of("scope", "SQUAD"))));

        assertEquals(ErrorCode.NO_PERMISSION.getCode(), error.getCode());
        verifyNoInteractions(memories);
    }

    @Test
    void accessDeniedMapsToNoPermission() {
        DispatchDao dispatchDao = mock(DispatchDao.class);
        PersonalMcpMemoryService memories = mock(PersonalMcpMemoryService.class);
        when(dispatchDao.findById(DISPATCH_ID)).thenReturn(dispatch("WORKITEM"));
        when(memories.search(WORKSPACE_ID, USER_ID, false, null, "SQUAD", null, null, 1, 20))
                .thenThrow(new MemoryStoreApplicationService.MemoryAccessDeniedException());

        BizException error = assertThrows(BizException.class,
                () -> customization(dispatchDao, memories).search(DISPATCH_PRINCIPAL, "SQUAD", Map.of()));

        assertEquals(ErrorCode.NO_PERMISSION.getCode(), error.getCode());
    }

    @Test
    void scheduledRunFallsBackToUpstream() throws Throwable {
        DispatchDao dispatchDao = mock(DispatchDao.class);
        PersonalMcpMemoryService memories = mock(PersonalMcpMemoryService.class);
        when(dispatchDao.findById(DISPATCH_ID)).thenReturn(dispatch("SCHEDULED_TASK_RUN"));

        assertEquals("upstream", customization(dispatchDao, memories)
                .searchSharedMemory(joinPoint(Map.of("scope", "SQUAD"))));
        verifyNoInteractions(memories);
    }

    private static final McpAccessTokenService.Principal DISPATCH_PRINCIPAL =
            new McpAccessTokenService.Principal(WORKSPACE_ID, USER_ID, -DISPATCH_ID,
                    WorkspaceAccessLevel.READ_WRITE, McpAccessTokenService.CredentialType.DISPATCH);

    private static DispatchMemorySearchCustomization customization(DispatchDao dispatchDao,
                                                                   PersonalMcpMemoryService memories) {
        return new DispatchMemorySearchCustomization(dispatchDao, memories);
    }

    private static ProceedingJoinPoint joinPoint(Map<String, Object> args) throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        when(joinPoint.getArgs()).thenReturn(new Object[]{
                DISPATCH_PRINCIPAL, DispatchMemorySearchCustomization.SEARCH_MEMORIES, args});
        when(joinPoint.proceed()).thenReturn("upstream");
        return joinPoint;
    }

    private static DispatchDO dispatch(String sourceType) {
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(DISPATCH_ID);
        dispatch.setTenantId(WORKSPACE_ID);
        dispatch.setAgentId(AGENT_ID);
        dispatch.setSourceType(sourceType);
        return dispatch;
    }

    private static PersonalMcpMemoryService.MemoryView view(String scope, long ownerRef) {
        return new PersonalMcpMemoryService.MemoryView(14000L, 10039L, scope, ownerRef,
                "manual_55d92515344a06b1a550.md", "reference", "标准自动化交付共用规则",
                "小队共享记忆", null, "---\ntype: reference\n---\n\n共用规则正文", "共用规则正文", 15);
    }
}
