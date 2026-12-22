package com.aliyun.autowonder.runtimeinstance;

import com.aliyun.autowonder.executor.ExecutorDO;
import com.aliyun.autowonder.executor.ExecutorDao;
import com.aliyun.autowonder.conversation.AgentConversationDO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Immutable provider/account/environment identity; ordinary launch options stay mutable per turn.
 * Persisted references are authority only after the managed gate and existing tenant ownership checks.
 */
@Service
public class ProviderBindingPolicy {
    public record BindingId(long tenantId, long executorId) {
        public BindingId { if (tenantId <= 0 || executorId <= 0) throw new IllegalArgumentException("binding required"); }
    }
    public record ProviderConfig(String providerId, String accountScopeRef,
            ManagedProtocol.EnvironmentRef environmentRef, String adapterContractVersion) {
        public ProviderConfig {
            if(providerId==null || providerId.length()>128 || accountScopeRef==null || accountScopeRef.length()>512
                    || adapterContractVersion==null || adapterContractVersion.length()>128 || environmentRef==null
                    || environmentRef.opaqueId()==null || environmentRef.opaqueId().length()>1024
                    || environmentRef.capabilities()==null || environmentRef.capabilities().size()>128
                    || environmentRef.capabilities().stream().anyMatch(value->value==null || value.length()>128)) throw new IllegalArgumentException("invalid provider identity");
            environmentRef=new ManagedProtocol.EnvironmentRef(environmentRef.kind(),environmentRef.opaqueId(),List.copyOf(environmentRef.capabilities()));
            ManagedProtocol.managed("sessionRef/v1",new ManagedProtocol.SessionRef(providerId,accountScopeRef,"validation",environmentRef,adapterContractVersion));
        }
    }
    /** Provider adapters supply an authenticated/versioned descriptor. A DTO alone is not VERIFIED.
     * Until A1 the explicit local catalog is the only production descriptor source. */
    public record Descriptor(String providerId, String contractVersion, Set<String> capabilities, boolean verified) {
        public Descriptor { capabilities = Set.copyOf(capabilities); }
        public boolean supports(Set<String> required) { return verified && capabilities.containsAll(required); }
    }
    public static final class SessionIdentityMismatch extends com.aliyun.autowonder.common.error.BizException {
        public SessionIdentityMismatch() { super(com.aliyun.autowonder.common.error.ErrorCode.SESSION_IDENTITY_MISMATCH); }
    }
    private static final ObjectMapper JSON = new ObjectMapper();
    private List<ProviderDescriptorSource> descriptorSources=List.of();
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    public void setDescriptorSources(List<ProviderDescriptorSource> sources) { descriptorSources=List.copyOf(sources); }
    private com.aliyun.autowonder.websocket.PresenceManager presence;
    @org.springframework.beans.factory.annotation.Autowired
    public void setPresence(com.aliyun.autowonder.websocket.PresenceManager value) { presence=value; }
    private final ExecutorDao executors;
    private final RuntimeInstanceDao instances;
    private final ManagedCompatibilityGate gate;
    private final JdbcTemplate jdbc;
    private final com.aliyun.autowonder.executor.TokenService tokens;
    public ProviderBindingPolicy(ExecutorDao executors, RuntimeInstanceDao instances,
            ManagedCompatibilityGate gate, JdbcTemplate jdbc, com.aliyun.autowonder.executor.TokenService tokens) {
        this.executors=executors; this.instances=instances; this.gate=gate; this.jdbc=jdbc; this.tokens=tokens;
    }
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private RuntimeInstanceOperationDao retirementOperations;
    /** Original actor delete may retire a managed binding only after the real
     * accepted whole-instance STOP proof. Unknown/native/session pins retain it. */
    public void requireRetired(ExecutorDO binding) {
        gate.requireMode("managed");
        if(retirementOperations==null||binding.getRuntimeInstanceId()==null||!"STOPPED".equals(binding.getDesiredState()))throw new com.aliyun.autowonder.common.error.BizException(com.aliyun.autowonder.common.error.ErrorCode.EXECUTOR_BINDING_PINNED);
        var instance=instances.lockById(binding.getTenantId(),binding.getRuntimeInstanceId());
        var proof=retirementOperations.findLatestCommittedStop(binding.getTenantId(),binding.getRuntimeInstanceId());
        if(instance==null||!"STOPPED".equals(instance.getLifecycleState())||instance.getActiveOperationId()!=null||proof==null||proof.getReceipt()==null)throw new com.aliyun.autowonder.common.error.BizException(com.aliyun.autowonder.common.error.ErrorCode.EXECUTOR_BINDING_PINNED);
        try {
            RuntimeInstanceOperationService.StopProof accepted;
            if("qca".equals(binding.getProviderId())) {
                var receipt=JSON.readTree(proof.getReceipt());
                for(var closed:receipt.path("closedWorkers")) {
                    for(var execution:closed.path("source").path("executions")) {
                        if(execution instanceof com.fasterxml.jackson.databind.node.ObjectNode object) {
                            if(object.path("conversationTurnId").isNull()) object.remove("conversationTurnId");
                            if(object.path("dispatchId").isNull()) object.remove("dispatchId");
                        }
                    }
                }
                accepted=JSON.treeToValue(receipt,RuntimeInstanceOperationService.StopProof.class);
            } else {
                accepted=JSON.readValue(proof.getReceipt(),RuntimeInstanceOperationService.StopProof.class);
            }
            boolean found=accepted.closedWorkers()!=null&&accepted.closedWorkers().stream().anyMatch(w->w.source()!=null&&w.source().executorId().value()==binding.getId()&&w.source().generation().value()==binding.getWorkerGeneration()&&w.unitInactive()&&w.nativeProducersClosed()&&w.usageTransferred());
            if(!found||accepted.actualBootRecord()==null||accepted.actualBootRecord().revision().value()!=instance.getCommitRevision())throw new IllegalStateException("retirement proof changed");
        } catch(java.io.IOException|RuntimeException invalid){throw new com.aliyun.autowonder.common.error.BizException(com.aliyun.autowonder.common.error.ErrorCode.EXECUTOR_BINDING_PINNED);}
    }
    /** Unforgeable immutable snapshot of the current binding and its non-expiring retirement owner. */
    public static final class QcaRetirement {
        private final ExecutorDO binding;
        private final Map<String,Object> exact;
        private final String request, requestHash, authority, credential, owner;
        private QcaRetirement(ExecutorDO binding, Map<String,Object> row, Map<String,Object> provision, String owner) {
            this.binding=copy(binding); this.exact=exact(row);
            this.request=row.get("runtime_binding_request_id").toString();
            this.requestHash=row.get("runtime_binding_request_sha256").toString();
            this.authority=provision.get("authority_ref").toString();
            this.credential=provision.get("credential_ref").toString(); this.owner=owner;
        }
        public ExecutorDO binding() { return copy(binding); }
        public String owner() { return owner; }
        String request() { return request; }
        private static ExecutorDO copy(ExecutorDO source) {
            var value=new ExecutorDO(); org.springframework.beans.BeanUtils.copyProperties(source,value); return value;
        }
        private static Map<String,Object> exact(Map<String,Object> row) {
            var value=new HashMap<String,Object>();
            for(String key:List.of("id","tenant_id","agent_id","runtime_instance_id","management_mode","provider_id",
                    "provider_identity","desired_state","worker_generation","config_version","is_deleted","launch_config",
                    "provider_credential_ref","runtime_binding_request_id","runtime_binding_request_sha256")) value.put(key,row.get(key));
            return Collections.unmodifiableMap(value);
        }
        private void requireRows(Map<String,Object> current, Map<String,Object> provision, String stage) {
            if(!exact.equals(exact(current)) || !stage.equals(provision.get("stage")) || !owner.equals(provision.get("claim_owner"))
                    || !requestHash.equals(provision.get("request_sha256")) || !authority.equals(provision.get("authority_ref"))
                    || !credential.equals(provision.get("credential_ref"))) throw QcaBindingService.failure("retire_failed");
        }
        /** No row transaction across SDK I/O. A durable pin, never a TTL, is the authority. */
        void requireCurrent(JdbcTemplate jdbc, String stage) {
            var rows=jdbc.queryForList("SELECT * FROM executor WHERE tenant_id=? AND id=? AND is_deleted=0",binding.getTenantId(),binding.getId());
            var pins=jdbc.queryForList("SELECT * FROM qca_binding_provision WHERE tenant_id=? AND runtime_instance_id=? AND request_id=?",binding.getTenantId(),binding.getRuntimeInstanceId(),request);
            if(rows.size()!=1 || pins.size()!=1) throw QcaBindingService.failure("retire_failed");
            requireRows(rows.get(0),pins.get(0),stage);
        }
        @Override public String toString() { return "QcaRetirement[REDACTED]"; }
    }
    private ExecutorDO lockQcaBinding(long tenant,long executor,long runtime) {
        if(instances.lockById(tenant,runtime)==null) throw QcaBindingService.failure("retire_failed");
        var rows=jdbc.queryForList("SELECT * FROM executor WHERE tenant_id=? AND runtime_instance_id=? AND id=? AND management_mode='managed' AND provider_id='qca' AND is_deleted=0 FOR UPDATE",tenant,runtime,executor);
        if(rows.size()!=1) throw QcaBindingService.failure("retire_failed");
        // JDBC reread avoids a transaction's MyBatis first-level cache returning a pre-lock generation.
        var row=rows.get(0); var binding=new ExecutorDO(); binding.setId(executor); binding.setTenantId(tenant);
        binding.setRuntimeInstanceId(runtime); binding.setManagementMode("managed"); binding.setProviderId("qca"); binding.setIsDeleted(0);
        if(!(row.get("agent_id") instanceof Number agent) || !(row.get("worker_generation") instanceof Number generation)
                || !(row.get("config_version") instanceof Number config) || row.get("provider_identity")==null
                || row.get("desired_state")==null) throw QcaBindingService.failure("retire_failed");
        binding.setAgentId(agent.longValue()); binding.setWorkerGeneration(generation.longValue()); binding.setConfigVersion(config.intValue());
        binding.setProviderIdentity(row.get("provider_identity").toString()); binding.setDesiredState(row.get("desired_state").toString());
        binding.setLaunchConfig(Objects.toString(row.get("launch_config"),null)); return binding;
    }
    /** Invoked through the external policy proxy: instance -> binding -> durable provision row. */
    @Transactional
    public QcaRetirement beginQcaRetirement(BindingId id) {
        if(!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) throw QcaBindingService.failure("retire_failed");
        gate.requireMode("managed");
        var initial=executors.findById(id.executorId());
        if(initial==null || !Objects.equals(initial.getTenantId(),id.tenantId()) || initial.getRuntimeInstanceId()==null)
            throw QcaBindingService.failure("retire_failed");
        var binding=lockQcaBinding(id.tenantId(),id.executorId(),initial.getRuntimeInstanceId());
        requireRetired(binding);
        var row=jdbc.queryForMap("SELECT * FROM executor WHERE tenant_id=? AND id=?",id.tenantId(),id.executorId());
        if(row.get("runtime_binding_request_id")==null || row.get("runtime_binding_request_sha256")==null || row.get("provider_credential_ref")==null)
            throw QcaBindingService.failure("retire_failed");
        var pins=jdbc.queryForList("SELECT * FROM qca_binding_provision WHERE tenant_id=? AND runtime_instance_id=? AND request_id=? FOR UPDATE",id.tenantId(),binding.getRuntimeInstanceId(),row.get("runtime_binding_request_id"));
        if(pins.size()!=1) throw QcaBindingService.failure("retire_failed");
        var pin=pins.get(0); var identity=identity(binding);
        if(!"COMPLETE".equals(pin.get("stage")) || pin.get("claim_owner")!=null || identity==null
                || !Objects.equals(identity.accountScopeRef(),pin.get("authority_ref"))
                || !Objects.equals(row.get("runtime_binding_request_sha256"),pin.get("request_sha256")) || pin.get("credential_ref")==null)
            throw QcaBindingService.failure("retire_failed");
        String owner=UUID.randomUUID().toString();
        if(jdbc.update("UPDATE qca_binding_provision SET stage='RETIRING',claim_owner=?,claim_until=0 WHERE tenant_id=? AND runtime_instance_id=? AND request_id=? AND stage='COMPLETE' AND claim_owner IS NULL",owner,id.tenantId(),binding.getRuntimeInstanceId(),row.get("runtime_binding_request_id"))!=1)
            throw QcaBindingService.failure("retire_failed");
        return new QcaRetirement(binding,row,pin,owner);
    }
    /** Called inside ExecutorService's delete transaction; public delete has no retirement token. */
    public ExecutorDO lockFinalizedQcaRetirement(QcaRetirement retirement,long tenant,long executor) {
        if(!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) throw QcaBindingService.failure("retire_failed");
        if(retirement==null || !Objects.equals(retirement.binding.getTenantId(),tenant) || !Objects.equals(retirement.binding.getId(),executor))
            throw QcaBindingService.failure("retire_failed");
        var binding=lockQcaBinding(tenant,executor,retirement.binding.getRuntimeInstanceId());
        var pins=jdbc.queryForList("SELECT * FROM qca_binding_provision WHERE tenant_id=? AND runtime_instance_id=? AND request_id=? FOR UPDATE",tenant,binding.getRuntimeInstanceId(),retirement.request);
        var row=jdbc.queryForMap("SELECT * FROM executor WHERE tenant_id=? AND id=?",tenant,executor);
        if(pins.size()!=1) throw QcaBindingService.failure("retire_failed");
        retirement.requireRows(row,pins.get(0),"FINALIZED"); requireRetired(binding); return binding;
    }
    public static boolean acceptsNew(ExecutorDO binding) { return binding!=null && "READY".equals(binding.getDesiredState()); }
    /** Runs inside the actor delete transaction after soft delete: the encrypted PAT authority of a
     * retired cloud binding is discarded and its durable provisioning request is closed for good. */
    public void discardFinalizedQcaCredentials(QcaRetirement retirement) {
        if(!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) throw QcaBindingService.failure("retire_failed");
        var binding=retirement.binding;
        var row=jdbc.queryForMap("SELECT * FROM executor WHERE tenant_id=? AND id=?",binding.getTenantId(),binding.getId());
        if(!(row.get("is_deleted") instanceof Number deleted) || deleted.intValue()!=1) throw QcaBindingService.failure("retire_failed");
        row.put("is_deleted",0); // All original identity fields must still match after the one authorized soft delete.
        var pin=jdbc.queryForMap("SELECT * FROM qca_binding_provision WHERE tenant_id=? AND runtime_instance_id=? AND request_id=?",binding.getTenantId(),binding.getRuntimeInstanceId(),retirement.request);
        retirement.requireRows(row,pin,"FINALIZED");
        if(jdbc.update("UPDATE qca_binding_provision SET credential_ref='retired',stage='RETIRED',claim_owner=NULL,claim_until=0 WHERE tenant_id=? AND runtime_instance_id=? AND request_id=? AND stage='FINALIZED' AND claim_owner=?",binding.getTenantId(),binding.getRuntimeInstanceId(),retirement.request,retirement.owner)!=1)
            throw QcaBindingService.failure("retire_failed");
        if(jdbc.update("UPDATE executor SET provider_credential_ref=NULL WHERE tenant_id=? AND id=? AND management_mode='managed' AND provider_id='qca' AND is_deleted=1",binding.getTenantId(),binding.getId())!=1)
            throw QcaBindingService.failure("retire_failed");
    }
    public static boolean acceptsContinuation(ExecutorDO binding) {
        return binding!=null && Set.of("READY","NO_NEW_ASSIGNMENTS").contains(Objects.toString(binding.getDesiredState(),""));
    }
    public static ProviderConfig identity(ExecutorDO binding) {
        if(binding==null || binding.getProviderIdentity()==null) return null;
        try { return JSON.readValue(binding.getProviderIdentity(),ProviderConfig.class); }
        catch(java.io.IOException invalid) { throw new SessionIdentityMismatch(); }
    }
    public static void requireIdentity(ManagedProtocol.SessionRef session, ProviderConfig config) {
        if(session==null || config==null || !Objects.equals(session.providerId(),config.providerId())
                || !Objects.equals(session.accountScopeRef(),config.accountScopeRef())
                || !Objects.equals(session.environmentRef(),config.environmentRef())
                || !Objects.equals(session.adapterContractVersion(),config.adapterContractVersion())) throw new SessionIdentityMismatch();
    }
    public boolean managed(long tenant, Long executor) {
        if(executor==null) return false;
        var row=executors.findById(executor);
        if(row!=null) return Objects.equals(row.getTenantId(),tenant) && "managed".equals(row.getManagementMode());
        // Historical tombstones retain identity. Missing live-row lookup is never migration permission.
        // SELECT * keeps this lookup valid on a legacy schema without managed columns.
        var historical=jdbc.queryForList("SELECT * FROM executor WHERE tenant_id=? AND id=?",tenant,executor);
        return historical.size()==1 && "managed".equals(historical.get(0).get("management_mode"));
    }
    public boolean currentWorker(long executor,Long reportedGeneration) {
        var row=executors.findById(executor);
        return row!=null && (!"managed".equals(row.getManagementMode())
                || reportedGeneration!=null && Objects.equals(reportedGeneration,row.getWorkerGeneration()));
    }
    /** Task-only QCA bindings do not reserve an interaction slot. */
    public boolean usesFullDispatchCapacity(long executor) {
        var row=executors.findById(executor);
        if(row==null || !"managed".equals(row.getManagementMode()) || !"qca".equals(row.getProviderId())) return false;
        var config=identity(row);
        return config==null || !config.environmentRef().capabilities().contains("conversation");
    }
    public boolean verified(ProviderConfig config) {
        return descriptor(config).supports("qca".equals(config.providerId()) ? Set.of("task") : Set.of("task","conversation"));
    }
    /** Runtime admission shared by routing and read-side availability: lifecycle READY, admission OPEN and a live manager. */
    public static boolean runtimeAdmits(RuntimeInstanceDO instance, boolean managerOnline) {
        return instance!=null && "READY".equals(instance.getLifecycleState())
                && "OPEN".equals(instance.getAdmissionState()) && managerOnline;
    }
    public boolean eligible(long executor, boolean continuation, Set<String> required) {
        var row=executors.findById(executor);
        if(row==null) return false;
        if(!"managed".equals(row.getManagementMode())) return Set.of("task","conversation").containsAll(required);
        gate.requireMode("managed");
        if(!(continuation?acceptsContinuation(row):acceptsNew(row)) || row.getRuntimeInstanceId()==null) return false;
        var instance=instances.findById(row.getTenantId(),row.getRuntimeInstanceId());
        if(instance==null
                || row.getWorkerGeneration()==null || row.getWorkerGeneration()<=0
                || row.getConfigVersion()==null || !Objects.equals(row.getObservedConfigVersion(),Long.valueOf(row.getConfigVersion()))) return false;
        boolean managerOnline = continuation || presence==null || presence.runtimeManagerOnline(row.getTenantId(),row.getRuntimeInstanceId());
        if(!runtimeAdmits(instance, managerOnline)) return false;
        if("qca".equals(row.getProviderId()) && required.contains("conversation")
                && (presence==null || !presence.supportsProtocolFeature(executor,"QCA_CONVERSATION_V1"))) return false;
        ProviderConfig config=identity(row);
        return config!=null && Objects.equals(row.getProviderId(),config.providerId()) && descriptor(config).supports(required);
    }
    /** Static verified local capability subset; no fake/cloud provider is a production option.
     * Wire protocol requirements remain independently checked against the current Worker heartbeat. */
    private Descriptor descriptor(ProviderConfig config) {
        for(var source:descriptorSources) {
            var value=source.descriptor(config);
            if(value!=null) {
                if(!Objects.equals(value.providerId(),config.providerId())
                        || !Objects.equals(value.contractVersion(),config.adapterContractVersion()))
                    return new Descriptor(config.providerId(),config.adapterContractVersion(),Set.of(),false);
                return value; // An explicit unverified descriptor must not fall back to static VERIFIED.
            }
        }
        boolean local="local".equals(config.environmentRef().kind()) && "v1".equals(config.adapterContractVersion())
                && Set.of("qoder","qodercn","claude","codex").contains(config.providerId());
        return new Descriptor(config.providerId(),config.adapterContractVersion(),Set.of("task","conversation"),local);
    }
    public Long continuationOwner(AgentConversationDO conversation) {
        if(conversation.getSessionRef()!=null || managed(conversation.getTenantId(),conversation.getExecutorId())) {
            if(conversation.getExecutorId()==null) throw new SessionIdentityMismatch();
            var binding=executors.findById(conversation.getExecutorId());
            var session=resolveSession(conversation);
            if(session!=null) requireIdentity(session,identity(binding));
            else if(conversation.getCliSessionRef()!=null && !conversation.getCliSessionRef().isBlank())
                throw new SessionIdentityMismatch(); // Unknown historical native identity must never be guessed.
            return conversation.getExecutorId();
        }
        return null; // Legacy remains on its original route until trusted identity/rebuild exists.
    }
    public ManagedProtocol.SessionRef resolveSession(AgentConversationDO conversation) {
        if(!managed(conversation.getTenantId(),conversation.getExecutorId()) && conversation.getSessionRef()==null) return null;
        gate.requireMode("managed");
        if(conversation.getSessionRef()==null) {
            var rows=jdbc.queryForList("SELECT session_ref FROM agent_conversation WHERE tenant_id=? AND id=?",conversation.getTenantId(),conversation.getId());
            if(rows.size()!=1 || rows.get(0).get("session_ref")==null) return null;
            conversation.setSessionRef(rows.get(0).get("session_ref").toString());
        }
        var envelope=ManagedProtocol.decode(conversation.getSessionRef());
        if(envelope.mode()!=ManagedProtocol.Mode.MANAGED || !(envelope.payload() instanceof ManagedProtocol.SessionRef ref)) throw new SessionIdentityMismatch();
        if(!Objects.equals(ref.sessionId(),conversation.getCliSessionRef())) throw new SessionIdentityMismatch();
        return ref;
    }
    /** Only the admitted turn's immutable provider snapshot may establish a native session identity. */
    @Transactional
    public boolean recordSession(long tenant,long conversation,long turn,String nativeId) {
        var rows=jdbc.queryForList("SELECT c.executor_id,t.owner_executor_id,t.provider_config_snapshot FROM agent_conversation c JOIN agent_conversation_turn t ON t.tenant_id=c.tenant_id AND t.conversation_id=c.id WHERE c.tenant_id=? AND c.id=? AND t.id=?",tenant,conversation,turn);
        if(rows.size()!=1) throw new SessionIdentityMismatch();
        var row=rows.get(0); long executor=((Number)row.get("executor_id")).longValue();
        if(!managed(tenant,executor)) return false;
        gate.requireMode("managed");
        if(!Objects.equals(row.get("executor_id"),row.get("owner_executor_id")) || nativeId==null || nativeId.isBlank()) throw new SessionIdentityMismatch();
        try {
            var snapshot=JSON.readTree(Objects.toString(row.get("provider_config_snapshot"),"{}"));
            var config=JSON.treeToValue(snapshot.get("providerIdentity"),ProviderConfig.class);
            if(config==null) throw new SessionIdentityMismatch();
            requireIdentity(new ManagedProtocol.SessionRef(config.providerId(),config.accountScopeRef(),nativeId,config.environmentRef(),config.adapterContractVersion()),identity(executors.findById(executor)));
            var session=new ManagedProtocol.SessionRef(config.providerId(),config.accountScopeRef(),nativeId,config.environmentRef(),config.adapterContractVersion());
            return jdbc.update("UPDATE agent_conversation SET cli_session_ref=?,session_ref=?,session_ref_version=1,session_config_revision=?,version=version+1 WHERE tenant_id=? AND id=? AND executor_id=?",nativeId,ManagedProtocol.encode(ManagedProtocol.managed("sessionRef/v1",session)),snapshot.path("config_version").asLong(),tenant,conversation,executor)==1;
        } catch(java.io.IOException invalid) { throw new SessionIdentityMismatch(); }
    }
    public com.fasterxml.jackson.databind.JsonNode turnSnapshot(long tenant,long conversation,long turn,long executor) {
        gate.requireMode("managed");
        var rows=jdbc.queryForList("SELECT owner_executor_id,provider_config_snapshot FROM agent_conversation_turn WHERE tenant_id=? AND conversation_id=? AND id=?",tenant,conversation,turn);
        if(rows.size()!=1 || !(rows.get(0).get("owner_executor_id") instanceof Number owner) || owner.longValue()!=executor) throw new SessionIdentityMismatch();
        try {
            var value=JSON.readTree(Objects.toString(rows.get(0).get("provider_config_snapshot"),"{}"));
            var identity=JSON.treeToValue(value.get("providerIdentity"),ProviderConfig.class);
            if(identity==null || !Objects.equals(identity,identity(executors.findById(executor)))) throw new SessionIdentityMismatch();
            return value;
        } catch(java.io.IOException invalid) { throw new SessionIdentityMismatch(); }
    }
    /** Replace immutable identity by creating a NEW binding; original credentials/session pins survive.
     * Caller is the authorized Executor service, not a Manager/Worker identity credential. */
    @Transactional
    public BindingId replaceProvider(BindingId id, ProviderConfig config, long expectedRevision) {
        gate.requireMode("managed");
        if("qca".equals(config.providerId())) throw QcaBindingService.failure("config_invalid");
        var initial=executors.findById(id.executorId());
        if(initial==null || !Objects.equals(initial.getTenantId(),id.tenantId()) || !"managed".equals(initial.getManagementMode())) throw new SecurityException("managed binding required");
        if("qca".equals(initial.getProviderId())) throw QcaBindingService.failure("config_invalid");
        var instance=instances.lockById(id.tenantId(),initial.getRuntimeInstanceId());
        var rows=jdbc.queryForList("SELECT id FROM executor WHERE tenant_id=? AND id=? AND config_version=? AND desired_state='READY' AND is_deleted=0 FOR UPDATE",id.tenantId(),id.executorId(),expectedRevision);
        if(instance==null || rows.size()!=1) throw new IllegalStateException("binding revision changed");
        if(Objects.equals(identity(initial),config)) return id;
        String encoded;
        try { encoded=JSON.writeValueAsString(config); } catch(java.io.IOException invalid) { throw new IllegalArgumentException("invalid provider identity",invalid); }
        if(encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>8192) throw new IllegalArgumentException("provider identity too large");
        jdbc.update("INSERT INTO executor (tenant_id,agent_id,name,token_ref,status,client_kind,launch_config,creator_id,is_deleted,runtime_instance_id,management_mode,provider_id,provider_identity,desired_state,worker_generation) SELECT tenant_id,agent_id,name,NULL,'OFFLINE',client_kind,launch_config,creator_id,0,runtime_instance_id,'managed',?,?,'READY',1 FROM executor WHERE tenant_id=? AND id=? AND config_version=? AND is_deleted=0",config.providerId(),encoded,id.tenantId(),id.executorId(),expectedRevision);
        long next=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        var token=tokens.issue(next);
        if(executors.updateTokenRef(next,token.getTokenRef())!=1) throw new IllegalStateException("new binding credential unavailable");
        if(jdbc.update("UPDATE executor SET desired_state='NO_NEW_ASSIGNMENTS' WHERE tenant_id=? AND id=? AND config_version=?",id.tenantId(),id.executorId(),expectedRevision)!=1) throw new IllegalStateException("binding revision changed");
        instance.setDesiredRevision(Math.addExact(instance.getDesiredRevision(),1));
        instance.setAdmissionState("CLOSED");
        if(instances.updateState(instance,instance.getManagerEpoch(),instance.getDesiredRevision()-1)!=1) throw new IllegalStateException("instance revision changed");
        return new BindingId(id.tenantId(),next);
    }
}
