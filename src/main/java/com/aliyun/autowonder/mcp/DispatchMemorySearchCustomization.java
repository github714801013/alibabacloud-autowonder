package com.aliyun.autowonder.mcp;

import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.dispatch.DispatchDO;
import com.aliyun.autowonder.dispatch.DispatchDao;
import com.aliyun.autowonder.dispatch.ExecutionSourceType;
import com.aliyun.autowonder.memory.dto.MemoryVO;
import com.aliyun.autowonder.memory.store.MemoryStoreApplicationService;
import com.aliyun.autowonder.memory.store.PersonalMcpMemoryService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 二次开发：让派发凭据的 search_memories 支持 SQUAD/ORG 作用域。
 *
 * <p>上游工具 schema 声明 scope 可为 AGENT/SQUAD/ORG，但派发路径对 SQUAD/ORG 直接返回
 * 27003，数字人因此读不到小队共享记忆。这里在工具入口拦截 SQUAD/ORG 检索，按记忆页的
 * 目录与文档权限返回结果；AGENT、不带 scope 与定时任务派发的调用仍交回上游。上游代码
 * 不引用本类，移除时删除本包新增文件即可。
 */
@Aspect
@Component
@Order(1)
public class DispatchMemorySearchCustomization {

    static final String SEARCH_MEMORIES = "autowonder.search_memories";
    private static final String SCOPE_SQUAD = "SQUAD";
    private static final String SCOPE_ORG = "ORG";

    private final DispatchDao dispatchDao;
    private final PersonalMcpMemoryService memories;

    public DispatchMemorySearchCustomization(DispatchDao dispatchDao, PersonalMcpMemoryService memories) {
        this.dispatchDao = dispatchDao;
        this.memories = memories;
    }

    @Around("execution(* com.aliyun.autowonder.mcp.McpToolService.call(..))")
    public Object searchSharedMemory(ProceedingJoinPoint joinPoint) throws Throwable {
        Object[] args = joinPoint.getArgs();
        if (args == null || args.length != 3 || !SEARCH_MEMORIES.equals(args[1])
                || !(args[0] instanceof McpAccessTokenService.Principal principal)
                || !(args[2] instanceof Map<?, ?> toolArgs)
                || principal.credentialType() != McpAccessTokenService.CredentialType.DISPATCH) {
            return joinPoint.proceed();
        }
        String scope = sharedScope(toolArgs.get("scope"));
        if (scope == null) {
            return joinPoint.proceed();
        }
        DispatchDO dispatch = dispatchDao.findById(-principal.tokenId());
        if (dispatch == null || !Objects.equals(dispatch.getTenantId(), principal.workspaceId())
                || dispatch.getAgentId() == null || dispatch.getAgentId() <= 0) {
            throw new BizException(ErrorCode.NO_PERMISSION);
        }
        if (dispatch.executionSourceType() == ExecutionSourceType.SCHEDULED_TASK_RUN) {
            // shortcut: 定时任务派发保持上游拒绝与 TOOL_CALL 审计；需要放开时在此补齐审计后检索。
            return joinPoint.proceed();
        }
        return search(principal, scope, toolArgs);
    }

    /** SQUAD/ORG 检索走记忆页的目录与文档权限；其他作用域返回 null 交回上游。 */
    static String sharedScope(Object value) {
        if (value == null) {
            return null;
        }
        String normalized = String.valueOf(value).trim().toUpperCase(Locale.ROOT);
        return SCOPE_SQUAD.equals(normalized) || SCOPE_ORG.equals(normalized) ? normalized : null;
    }

    List<MemoryVO> search(McpAccessTokenService.Principal principal, String scope, Map<?, ?> args) {
        try {
            return memories.search(principal.workspaceId(), principal.userId(), false,
                            text(args.get("keyword")), scope, number(args.get("ownerRef")), text(args.get("type")),
                            number(args.get("page"), 1), number(args.get("size"), 20))
                    .stream().map(DispatchMemorySearchCustomization::memory).toList();
        } catch (MemoryStoreApplicationService.MemoryAccessDeniedException error) {
            throw new BizException(ErrorCode.NO_PERMISSION, error);
        }
    }

    private static MemoryVO memory(PersonalMcpMemoryService.MemoryView view) {
        MemoryVO result = new MemoryVO();
        result.setId(view.id());
        result.setScope(view.scope());
        result.setOwnerRef(view.ownerRef());
        result.setType(view.type());
        result.setTitle(view.title());
        result.setContentMd(view.body());
        result.setStatus("ADOPTED");
        result.setSource("MCP_DOCUMENT");
        result.setVersion(view.version());
        return result;
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static Long number(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException error) {
            throw new BizException(ErrorCode.MCP_TOOL_ARGUMENT_INVALID);
        }
    }

    private static int number(Object value, int defaultValue) {
        Long parsed = number(value);
        return parsed == null ? defaultValue : parsed.intValue();
    }
}
