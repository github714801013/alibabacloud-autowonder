package com.aliyun.autowonder.conversation;

import com.aliyun.autowonder.agent.AgentEnvironmentVariableRefDao;
import com.aliyun.autowonder.dispatch.ExecutorProtocolCompatibilityException;
import com.aliyun.autowonder.dispatch.ExecutorProtocolFeatures;
import com.aliyun.autowonder.dispatch.ExecutorSelector;
import org.springframework.stereotype.Component;

/** Applies agent-version wire requirements before a conversation selects its executor. */
@Component
public class ConversationExecutorRouter {
    private final AgentEnvironmentVariableRefDao refs;
    private final ExecutorSelector selector;
    private com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy bindingPolicy;
    @org.springframework.beans.factory.annotation.Autowired
    public void setBindingPolicy(com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy value) { bindingPolicy=value; }
    public boolean isManagedContinuation(AgentConversationDO conversation) {
        return bindingPolicy!=null && bindingPolicy.continuationOwner(conversation)!=null;
    }
    public Long selectContinuation(AgentConversationDO conversation, boolean platform) {
        if(bindingPolicy==null) throw new IllegalStateException("provider policy unavailable");
        Long owner=bindingPolicy.continuationOwner(conversation);
        if(owner==null) throw new IllegalStateException("managed continuation required");
        var bindings=refs.listByVersion(conversation.getTenantId(),conversation.getAgentVersionId());
        String required=platform?ConversationProtocolFeatures.TURN_EVENT:null;
        if(bindings!=null && !bindings.isEmpty()) required=required==null?ExecutorProtocolFeatures.AGENT_ENVIRONMENT_VARIABLES_V1:required+","+ExecutorProtocolFeatures.AGENT_ENVIRONMENT_VARIABLES_V1;
        return selector.selectContinuation(conversation.getAgentId(),owner,required);
    }


    public ConversationExecutorRouter(AgentEnvironmentVariableRefDao refs,
            ExecutorSelector selector) {
        this.refs = refs;
        this.selector = selector;
    }

    public Long select(long tenantId, long agentId, long agentVersionId,
            Long preferredExecutorId) {
        var bindings = refs.listByVersion(tenantId, agentVersionId);
        String required=bindings==null || bindings.isEmpty()?null:ExecutorProtocolFeatures.AGENT_ENVIRONMENT_VARIABLES_V1;
        if(bindingPolicy!=null) return selector.selectNewExecution(new ExecutorSelector.TaskRequirements(agentId,preferredExecutorId,required,java.util.Set.of("conversation")));
        return required==null?selector.select(agentId,preferredExecutorId):selector.select(agentId,preferredExecutorId,required);
    }
    /** 严格使用指定执行器：绑定机器不可用（离线/满容量/缺特性）时返回 null，不回落到其他机器。 */
    public Long selectStrict(long tenantId, long agentId, long agentVersionId, long executorId) {
        String required = requiredFeatures(tenantId, agentVersionId, false);
        try {
            return required == null
                    ? selector.selectStrict(agentId, executorId)
                    : selector.selectStrict(agentId, executorId, required);
        } catch (ExecutorProtocolCompatibilityException incompatible) {
            return null;
        }
    }

    public Long selectPlatform(long tenantId, long agentId, long agentVersionId, Long preferredExecutorId) {
        String required = requiredFeatures(tenantId, agentVersionId, true);
        if (bindingPolicy != null) {
            return selector.selectNewExecution(new ExecutorSelector.TaskRequirements(
                    agentId, preferredExecutorId, required, java.util.Set.of("conversation")));
        }
        return selector.select(agentId, preferredExecutorId, required);
    }

    public boolean canStartPlatform(long tenant, long agent, long version) {
        String required = requiredFeatures(tenant, version, true);
        return selector.canStartNewExecution(new ExecutorSelector.TaskRequirements(
                agent, null, required, java.util.Set.of("conversation")));
    }

    /** Same route requirements as selection, without permission to dispatch. */
    public boolean canQueueOnOwner(long tenantId, long agentId, long agentVersionId,
            Long ownerExecutorId, boolean platform) {
        return selector.canQueueOnOwner(agentId, ownerExecutorId,
                requiredFeatures(tenantId, agentVersionId, platform));
    }

    /** 选机所需的协议特性（本地二次开发：会话均衡选机复用同一套路由要求）。 */
    public String requiredFeatures(long tenantId, long agentVersionId, boolean platform) {
        var bindings = refs.listByVersion(tenantId, agentVersionId);
        String required = platform ? ConversationProtocolFeatures.TURN_EVENT : null;
        if (bindings != null && !bindings.isEmpty()) {
            required = required == null ? ExecutorProtocolFeatures.AGENT_ENVIRONMENT_VARIABLES_V1
                    : required + "," + ExecutorProtocolFeatures.AGENT_ENVIRONMENT_VARIABLES_V1;
        }
        return required;
    }

    /** Establish a new restricted Chief owner without granting continuation-only permissions. */
    public boolean canQueueNewPlatformOnOwner(long tenantId, long agentId, long agentVersionId,
            Long executorId) {
        var bindings = refs.listByVersion(tenantId, agentVersionId);
        String required = ConversationProtocolFeatures.TURN_EVENT;
        if (bindings != null && !bindings.isEmpty()) {
            required += "," + ExecutorProtocolFeatures.AGENT_ENVIRONMENT_VARIABLES_V1;
        }
        return selector.canQueueNewOnOwner(agentId, executorId, required);
    }

}
