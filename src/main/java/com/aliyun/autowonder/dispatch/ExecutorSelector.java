package com.aliyun.autowonder.dispatch;

import com.aliyun.autowonder.executor.ExecutorRegistry;
import com.aliyun.autowonder.redis.RedisManager;
import com.aliyun.autowonder.websocket.PresenceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.LinkedHashSet;

@Component
public class ExecutorSelector {

    private static final Logger log = LoggerFactory.getLogger(ExecutorSelector.class);
    private static final long ROUND_ROBIN_TTL_SECONDS = 7 * 24 * 60 * 60L;

    private final RedisManager redisManager;
    private final ExecutorRegistry executorRegistry;
    private final PresenceManager presenceManager;
    private final DispatchDao dispatchDao;
    private com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy bindingPolicy;
    @org.springframework.beans.factory.annotation.Autowired
    public void setBindingPolicy(com.aliyun.autowonder.runtimeinstance.ProviderBindingPolicy value) { bindingPolicy=value; }
    public record TaskRequirements(long agentId, Long preferredExecutorId, String requiredFeature,Set<String> requiredCapabilities) {
        public TaskRequirements { requiredCapabilities=Set.copyOf(requiredCapabilities); }
        public TaskRequirements(long agentId,Long preferredExecutorId,String requiredFeature) { this(agentId,preferredExecutorId,requiredFeature,Set.of("task")); }
    }
    /** Conversation-only admission is queued, so a busy Chief remains ready.
     * Formal task admission and actual selection still enforce remaining capacity. */
    public boolean canStartNewExecution(TaskRequirements task) {
        boolean queuedConversation = task.requiredCapabilities().equals(Set.of("conversation"));
        var members=redisManager.smembers(execsKey(task.agentId()));
        if(members==null) return false;
        for(var member:members) {
            try { long id=Long.parseLong(member);
                if(!isRuntimeAvailable(id,task.requiredCapabilities()) || !supportsFeature(id,task.requiredFeature())) continue;
                var snapshot=executorRegistry.currentDispatchSnapshot(id);
                if(snapshot.isPresent() && snapshot.get().capacity()>0
                        && (!snapshot.get().authoritativeInventory() || snapshot.get().inventoryReady()
                            && snapshot.get().inventoryError()==null)
                        && (queuedConversation || hasRemainingCapacity(id,false))) return true;
            } catch(NumberFormatException ignored) { }
        }
        return false;
    }
    public Long selectNewExecution(TaskRequirements task) {
        return select(task.agentId(),task.preferredExecutorId(),false,task.requiredFeature(),task.requiredCapabilities());
    }
    /** Original session only: never advance the new-work cursor or try another provider. */
    public Long selectContinuation(long agentId,long executorId,String requiredFeature) {
        Set<String> members=redisManager.smembers(execsKey(agentId));
        if(members==null || !members.contains(String.valueOf(executorId))
                || !executorRegistry.isAvailable(executorId) || !bindingEligible(executorId,true,Set.of("conversation"))) return null;
        requireFeature(executorId,requiredFeature);
        return hasRemainingCapacity(executorId,false)?executorId:null;
    }
    private boolean bindingEligible(long executorId,boolean continuation) { return bindingEligible(executorId,continuation,Set.of("task")); }
    private boolean bindingEligible(long executorId,boolean continuation,Set<String> required) {
        if(bindingPolicy==null) return true; // Existing direct legacy constructors; production always injects policy.
        var snapshot=executorRegistry.currentDispatchSnapshot(executorId);
        return snapshot.isPresent() && bindingPolicy.currentWorker(executorId,snapshot.get().workerGeneration())
                && (snapshot.get().workerGeneration()==null || snapshot.get().inventoryReady() && snapshot.get().inventoryError()==null)
                && bindingPolicy.eligible(executorId,continuation,required);
    }

    public ExecutorSelector(RedisManager redisManager, ExecutorRegistry executorRegistry,
            PresenceManager presenceManager, DispatchDao dispatchDao) {
        this.redisManager = redisManager;
        this.executorRegistry = executorRegistry;
        this.presenceManager = presenceManager;
        this.dispatchDao = dispatchDao;
    }

    public static String execsKey(long agentId) {
        return "agent:execs:" + agentId;
    }

    static String roundRobinKey(long agentId) {
        return "agent:executor-round-robin:" + agentId;
    }

    public Long select(long agentId) {
        return select(agentId, null);
    }

    public Long select(long agentId, Long preferredExecutorId) {
        return select(agentId, preferredExecutorId, false, null);
    }

    public Long select(long agentId, Long preferredExecutorId, String requiredFeature) {
        return select(agentId, preferredExecutorId, false, requiredFeature);
    }

    public Long selectForInteraction(long agentId, Long preferredExecutorId) {
        return select(agentId, preferredExecutorId, true, null);
    }

    public Long selectForInteraction(long agentId, Long preferredExecutorId,
            String requiredFeature) {
        return select(agentId, preferredExecutorId, true, requiredFeature);
    }

    /** Explains a failed selection without changing the scheduling cursor. */
    public DispatchWaitingReason unavailableReason(long agentId) {
        try {
            Set<String> members = redisManager.smembers(execsKey(agentId));
            // agent:execs is an online-presence set: graceful disconnect removes the member.
            // Empty therefore means offline, never proof of permanent missing configuration.
            if (members == null || members.isEmpty()) {
                return presenceManager.currentAgentProtocolError(agentId) == null
                        ? DispatchWaitingReason.NO_EXECUTOR_ONLINE
                        : DispatchWaitingReason.RUNTIME_INCOMPATIBLE;
            }
            boolean online = false;
            boolean recovering = false;
            boolean compatible = false;
            for (String member : members) {
                try {
                    long id = Long.parseLong(member);
                    boolean available = executorRegistry.isAvailable(id);
                    if (available || executorRegistry.isOnline(id)) online = true;
                    if (!available) continue;
                    var snapshot = executorRegistry.currentDispatchSnapshot(id);
                    if (snapshot.isEmpty()) recovering = true;
                    else if (snapshot.get().authoritativeInventory()
                            && (!snapshot.get().inventoryReady()
                                    || snapshot.get().inventoryError() != null)) recovering = true;
                    else compatible = true;
                } catch (NumberFormatException ignored) { }
            }
            if (!online) {
                return presenceManager.currentAgentProtocolError(agentId) == null
                        ? DispatchWaitingReason.NO_EXECUTOR_ONLINE
                        : DispatchWaitingReason.RUNTIME_INCOMPATIBLE;
            }
            if (recovering) return DispatchWaitingReason.EXECUTOR_RECOVERING;
            if (!compatible && presenceManager.currentAgentProtocolError(agentId) != null) {
                return DispatchWaitingReason.RUNTIME_INCOMPATIBLE;
            }
            return DispatchWaitingReason.NO_EXECUTOR_CAPACITY;
        } catch (RuntimeException e) {
            log.error("executor selection diagnosis failed agentId={}", agentId, e);
            return DispatchWaitingReason.SELECTION_INTERNAL_ERROR;
        }
    }

    /**
     * A recovery must never infer that a persisted executor id is still usable.
     * Keep that check at the same boundary as normal selection so continuous Runs
     * can wait for their original runtime without exposing Runtime internals.
     */
    public boolean isAvailable(long executorId) {
        return executorRegistry.isAvailable(executorId) && bindingEligible(executorId,true) && hasRemainingCapacity(executorId,false);
    }

    /** Read-only availability probe; does not advance the scheduling cursor or reserve capacity. */
    public boolean hasAvailableExecutor(long agentId) {
        Set<String> members = redisManager.smembers(execsKey(agentId));
        if (members == null) {
            return false;
        }
        for (String member : members) {
            try {
                if (hasCapacity(Long.parseLong(member), false)) {
                    return true;
                }
            } catch (NumberFormatException ignored) {
                // Match selection's handling of malformed members.
            }
        }
        return false;
    }

    /** Select only the requested executor. Continuous native sessions cannot fail over. */
    public Long selectStrict(long agentId, long executorId) {
        return selectStrict(agentId, executorId, null);
    }

    public Long selectStrict(long agentId, long executorId, String requiredFeature) {
        return selectStrict(agentId, executorId, requiredFeature, false);
    }

    public Long selectStrict(long agentId, long executorId, String requiredFeature,
            boolean interaction) {
        Set<String> members = redisManager.smembers(execsKey(agentId));
        if (members == null || !members.contains(String.valueOf(executorId))
                || !executorRegistry.isAvailable(executorId) || !bindingEligible(executorId,true)) {
            return null;
        }
        requireFeature(executorId, requiredFeature);
        return hasRemainingCapacity(executorId, interaction) ? executorId : null;
    }

    /**
     * Admission of a durable queued web turn on its current owner only. This is not
     * dispatch selection: it deliberately ignores occupied slots, but preserves
     * membership, current-session availability, inventory readiness and protocol checks.
     * It neither reserves capacity nor changes the selection cursor or owner.
     */
    public boolean canQueueOnOwner(long agentId, Long executorId, String requiredFeature) {
        return canQueueOnOwner(agentId, executorId, requiredFeature, true);
    }

    /** A new server Chief conversation may wait, but cannot borrow continuation-only eligibility. */
    public boolean canQueueNewOnOwner(long agentId, Long executorId, String requiredFeature) {
        return canQueueOnOwner(agentId, executorId, requiredFeature, false);
    }

    private boolean canQueueOnOwner(long agentId, Long executorId, String requiredFeature, boolean continuation) {
        if (executorId == null) return false;
        Set<String> members = redisManager.smembers(execsKey(agentId));
        if (members == null || !members.contains(String.valueOf(executorId))
                || !executorRegistry.isAvailable(executorId)
                || !bindingEligible(executorId,continuation,Set.of("conversation"))) return false;
        var snapshot = executorRegistry.currentDispatchSnapshot(executorId);
        if (snapshot.isEmpty() || snapshot.get().capacity() <= 0
                || (snapshot.get().authoritativeInventory() && (!snapshot.get().inventoryReady()
                    || snapshot.get().inventoryError() != null))) return false;
        if (!continuation) return supportsFeature(executorId, requiredFeature);
        requireFeature(executorId, requiredFeature);
        return true;
    }

    private Long select(long agentId, Long preferredExecutorId, boolean interaction,String requiredFeature) {
        return select(agentId,preferredExecutorId,interaction,requiredFeature,Set.of("task"));
    }

    /**
     * 新建会话的候选执行器（本地二次开发）：沿用可用性、容量与协议特性过滤，
     * 供会话均衡选机在候选集合上做排除与排序，不移动轮询游标。
     */
    public List<Long> eligibleExecutors(long agentId, String requiredFeature) {
        Set<String> members = redisManager.smembers(execsKey(agentId));
        if (members == null || members.isEmpty()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (String m : members) {
            try {
                ids.add(Long.parseLong(m));
            } catch (NumberFormatException ignore) {
                // Match selection's handling of malformed members.
            }
        }
        Collections.sort(ids);
        List<Long> eligible = new ArrayList<>();
        boolean supportingRuntimeExists = false;
        boolean unsupportedWithCapacity = false;
        for (Long id : ids) {
            if (!isRuntimeAvailable(id)) {
                continue;
            }
            boolean supports = supportsFeature(id, requiredFeature);
            supportingRuntimeExists |= supports;
            if (!hasRemainingCapacity(id, false)) {
                continue;
            }
            if (!supports) {
                unsupportedWithCapacity = true;
                continue;
            }
            eligible.add(id);
        }
        if (eligible.isEmpty() && !supportingRuntimeExists && unsupportedWithCapacity) {
            throw new ExecutorProtocolCompatibilityException(requiredFeature);
        }
        return eligible;
    }

    /** 从给定候选中按现有轮询游标选一台（本地二次开发：会话均衡的平局打破）。 */
    public Long selectRoundRobin(long agentId, List<Long> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        long sequence;
        try {
            sequence = redisManager.exIncrBy(roundRobinKey(agentId), 1L, ROUND_ROBIN_TTL_SECONDS);
        } catch (RuntimeException e) {
            log.warn("executor round-robin cursor unavailable agentId={}; using first candidate", agentId, e);
            sequence = 1L;
        }
        int index = sequence > 0 ? (int) ((sequence - 1) % candidates.size()) : 0;
        return candidates.get(index);
    }

    private Long select(long agentId, Long preferredExecutorId, boolean interaction,
            String requiredFeature,Set<String> requiredCapabilities) {
        Set<String> members = redisManager.smembers(execsKey(agentId));
        if (members == null || members.isEmpty()) {
            log.info("executor select none agentId={} (no members)", agentId);
            return null;
        }
        List<Long> ids = new ArrayList<>();
        for (String m : members) {
            try {
                ids.add(Long.parseLong(m));
            } catch (NumberFormatException ignore) {
                // skip malformed member
            }
        }
        log.info("executor select agentId={} candidates={}", agentId, ids.size());
        Collections.sort(ids);
        boolean supportingRuntimeExists = false;
        boolean unsupportedWithCapacity = false;
        if (preferredExecutorId != null && ids.contains(preferredExecutorId)
                && isRuntimeAvailable(preferredExecutorId,requiredCapabilities)) {
            boolean supports = supportsFeature(preferredExecutorId, requiredFeature);
            boolean hasCapacity = hasRemainingCapacity(preferredExecutorId, interaction);
            supportingRuntimeExists = supports;
            if (hasCapacity && supports) {
                log.info("executor selected preferred agentId={} executorId={}",
                        agentId, preferredExecutorId);
                return preferredExecutorId;
            }
            unsupportedWithCapacity = !supports && hasCapacity;
        }
        List<Long> eligible = new ArrayList<>();
        for (Long id : ids) {
            if (id.equals(preferredExecutorId)) {
                continue;
            }
            if (!isRuntimeAvailable(id,requiredCapabilities)) {
                continue;
            }
            boolean supports = supportsFeature(id, requiredFeature);
            supportingRuntimeExists |= supports;
            if (!hasRemainingCapacity(id, interaction)) {
                continue;
            }
            if (!supports) {
                unsupportedWithCapacity = true;
                continue;
            }
            eligible.add(id);
        }
        if (!eligible.isEmpty()) {
            long sequence;
            try {
                sequence = redisManager.exIncrBy(roundRobinKey(agentId), 1L, ROUND_ROBIN_TTL_SECONDS);
            } catch (RuntimeException e) {
                log.warn("executor round-robin cursor unavailable agentId={}; using first eligible", agentId, e);
                sequence = 1L;
            }
            int index = sequence > 0 ? (int) ((sequence - 1) % eligible.size()) : 0;
            Long selected = eligible.get(index);
            log.info("executor selected round-robin agentId={} executorId={} sequence={} eligible={}",
                    agentId, selected, sequence, eligible.size());
            return selected;
        }
        if (!supportingRuntimeExists && unsupportedWithCapacity) {
            throw new ExecutorProtocolCompatibilityException(requiredFeature);
        }
        log.info("executor select none agentId={} (none online)", agentId);
        return null;
    }

    private boolean supportsFeature(long executorId, String requiredFeature) {
        return requiredFeature == null
                || java.util.Arrays.stream(requiredFeature.split(","))
                    .allMatch(feature -> presenceManager.supportsProtocolFeature(executorId, feature));
    }

    private void requireFeature(long executorId, String requiredFeature) {
        if (!supportsFeature(executorId, requiredFeature)) {
            throw new ExecutorProtocolCompatibilityException(requiredFeature);
        }
    }

    private boolean hasCapacity(long executorId, boolean interaction) {
        if (!isRuntimeAvailable(executorId)) {
            return false;
        }
        return hasRemainingCapacity(executorId, interaction);
    }

    private boolean isRuntimeAvailable(long executorId) { return isRuntimeAvailable(executorId,Set.of("task")); }
    private boolean isRuntimeAvailable(long executorId,Set<String> required) {
        return executorRegistry.isAvailable(executorId) && bindingEligible(executorId,false,required);
    }

    private boolean hasRemainingCapacity(long executorId, boolean interaction) {
        var snapshot = executorRegistry.currentDispatchSnapshot(executorId);
        if (snapshot.isEmpty()) {
            return false;
        }
        if (snapshot.get().authoritativeInventory() && (!snapshot.get().inventoryReady()
                || snapshot.get().inventoryError() != null)) {
            return false;
        }
        int capacity = snapshot.get().capacity();
        int capacityLimit = capacityLimit(capacity, interaction || capacity > 1 && fullDispatchCapacity(executorId));
        long active = usedCapacity(executorId, snapshot.get());
        return capacityLimit > 0 && active < capacityLimit;
    }

    private long usedCapacity(long executorId,
            com.aliyun.autowonder.executor.ExecutorDispatchSnapshot snapshot) {
        Set<Long> occupied = new LinkedHashSet<>();
        List<Long> persisted = dispatchDao.listCapacityOccupyingIds(executorId);
        if (persisted != null) {
            occupied.addAll(persisted);
        }
        occupied.addAll(snapshot.runningDispatchIds());
        return occupied.size() + snapshot.capacityConversationTurnIds().size();
    }

    /** Managed QCA: configured concurrency is exactly the formal dispatch limit (no interaction reservation). */
    private boolean fullDispatchCapacity(long executorId) {
        return bindingPolicy != null && bindingPolicy.usesFullDispatchCapacity(executorId);
    }

    private int capacityLimit(int capacity, boolean interaction) {
        if (interaction || capacity <= 1) {
            return capacity;
        }
        return capacity - 1;
    }
}
