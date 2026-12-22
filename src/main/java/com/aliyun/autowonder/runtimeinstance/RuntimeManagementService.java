package com.aliyun.autowonder.runtimeinstance;

import com.aliyun.autowonder.executor.*;
import com.aliyun.autowonder.executor.dto.CreateExecutorRequest;
import com.aliyun.autowonder.agent.AgentDao;
import com.aliyun.autowonder.websocket.PresenceManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;

/** Actor read model. Never exposes machine credentials, frozen deployment configuration or receipts. */
@Service
public class RuntimeManagementService {
    private final RuntimeInstanceService service;
    private final RuntimeInstanceDao instances;
    private final RuntimeInstanceOperationDao operations;
    private final ExecutorDao executors;
    private final PresenceManager presence;
    private final AgentDao agents;
    private final ExecutorService executorService;
    private final ProviderBindingPolicy providers;
    private final JdbcTemplate jdbc;
    public RuntimeManagementService(RuntimeInstanceService service, RuntimeInstanceDao instances,
            RuntimeInstanceOperationDao operations, ExecutorDao executors, PresenceManager presence,
            AgentDao agents, ExecutorService executorService, ProviderBindingPolicy providers, JdbcTemplate jdbc) {
        this.service=service; this.instances=instances; this.operations=operations; this.executors=executors;
        this.presence=presence; this.agents=agents; this.executorService=executorService; this.providers=providers; this.jdbc=jdbc;
    }
    private RuntimeQualificationCatalog qualificationCatalog;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    public void setQualificationCatalog(RuntimeQualificationCatalog value) { qualificationCatalog=value; }
    private com.aliyun.autowonder.executor.ExecutorConcurrencyPolicy concurrencyPolicy;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    public void setConcurrencyPolicy(com.aliyun.autowonder.executor.ExecutorConcurrencyPolicy value) { concurrencyPolicy=value; }
    public record Qualification(boolean enabled, String reason) {}
    public record OnboardingProducer(boolean available,String producerVersion,String executable,List<String> supportedOs,String requestSchema,String credentialMode,String trustMode) {}
    public record InstallationContract(Qualification newManagedInstall, Qualification legacyMigration,
            Qualification neutralProviderPath,OnboardingProducer onboarding) {}
    public InstallationContract installationContract() { return installationContract(null); }
    private InstallationContract installationContract(RuntimeInstanceDO instance) {
        Set<String> groups=qualificationCatalog==null?Set.of():qualificationCatalog.qualifiedGroups(instance);
        return new InstallationContract(new Qualification(groups.contains("defaultLocalLifecycle"),groups.contains("defaultLocalLifecycle")?(instance==null?"QUALIFIED_FINITE_TESTED_PROFILE_SET":"QUALIFIED_CANDIDATE_PROFILE_SET"):"NATIVE_OPEN_NOT_QUALIFIED"),
                new Qualification(groups.contains("explicitMigrationProfile"),groups.contains("explicitMigrationProfile")?"QUALIFIED_EXPLICIT_PROFILE_SET":"MIGRATION_NOT_QUALIFIED"),new Qualification(groups.contains("defaultNeutralPath"),groups.contains("defaultNeutralPath")?(instance==null?"QUALIFIED_FINITE_TESTED_PROFILE_SET":"QUALIFIED_CANDIDATE_PROFILE_SET"):"PROVIDER_PATH_NOT_QUALIFIED"),
                new OnboardingProducer(true,"managed-install/v1","autowonder",List.of("linux"),"managed-install/v1","PRIVATE_FILE","INSTALLED_ED25519_KEY"));
    }
    /** Complete storage.HandoffRequest transport. Local filesystem facts remain native authority. */
    public record HandoffEnvironment(String qoderConfig,String user,String home,String qoderCN,String cli,String git,String ssh,String proxy) {
        @com.fasterxml.jackson.annotation.JsonAnySetter public void unknown(String key,Object value) { throw new IllegalArgumentException("unknown migration environment field"); }
    }
    public record MigrationHandoffRequest(String handoffId,String executorId,String canonicalDataRoot,String storageRevision,
            String expectedMode,String targetMode,HandoffEnvironment source,HandoffEnvironment target,List<String> consumers) {
        @com.fasterxml.jackson.annotation.JsonAnySetter public void unknown(String key,Object value) { throw new IllegalArgumentException("unknown migration request field"); }
        public MigrationHandoffRequest { if(consumers!=null) consumers=Collections.unmodifiableList(new ArrayList<>(consumers)); }
    }
    public record OnboardingMigration(String home,String handoffDirectory,String originalConfig,MigrationHandoffRequest request) {
        @com.fasterxml.jackson.annotation.JsonAnySetter public void unknown(String key,Object value) { throw new IllegalArgumentException("unknown migration field"); }
    }
    public record OnboardingInstall(String user,String stateRoot,String publicKey,String keyId,String nodePath,String qoderPath,String qoderProvider,String helperRoot,String caPath,OnboardingMigration migration) {
        public OnboardingInstall(String user,String stateRoot,String publicKey,String keyId,String nodePath,String qoderPath,String qoderProvider,String helperRoot,String caPath) {
            this(user,stateRoot,publicKey,keyId,nodePath,qoderPath,qoderProvider,helperRoot,caPath,null);
        }
    }
    public record OnboardingRequest(String requestId,String displayName,String endpoint,String privateDirectory,OnboardingInstall install) {}
    public record OnboardingBundle(RuntimeInstanceService.InstanceRegistration registration,String credentialFilename,String requestFilename,Map<String,Object> request,List<String> commandArguments,InstallationContract qualification) {
        @Override public String toString(){return "OnboardingBundle[REDACTED]";}
    }
    @Transactional
    public OnboardingBundle onboarding(RuntimeInstanceService.AuthenticatedPrincipal actor,OnboardingRequest request) {
        if(request==null||request.install()==null||request.requestId()==null||!request.requestId().matches("[A-Za-z0-9_-]{1,64}"))throw new IllegalArgumentException("stable onboarding request required");
        var c=request.install();if(c.user()==null||!c.user().matches("[a-z_][a-z0-9_-]{0,30}")||"root".equals(c.user())||!Set.of("qoder","qodercn").contains(Objects.toString(c.qoderProvider(),""))||c.keyId()==null||!c.keyId().matches("[A-Za-z0-9_-]{1,128}"))throw new IllegalArgumentException("dedicated identity and installed trust required");
        for(var path:Arrays.asList(request.privateDirectory(),c.stateRoot(),c.publicKey(),c.nodePath(),c.qoderPath(),c.helperRoot(),c.caPath()))if(path==null||!path.startsWith("/")||path.contains("/../")||path.contains("/./")||path.matches(".*[\\\"%\r\n].*"))throw new IllegalArgumentException("absolute local paths required");
        String endpoint=request.endpoint();try{var u=java.net.URI.create(endpoint);if(u.getHost()==null||u.getRawUserInfo()!=null||u.getRawQuery()!=null||u.getRawFragment()!=null||!(u.getPath().isEmpty()||u.getPath().equals("/"))||!(u.getScheme().equals("https")||u.getScheme().equals("http")&&Set.of("127.0.0.1","[::1]","::1").contains(u.getHost())))throw new IllegalArgumentException();endpoint=endpoint.replaceAll("/$","");}catch(RuntimeException invalid){throw new IllegalArgumentException("HTTPS API origin required");}
        if(c.migration()!=null) validateMigration(actor,c);
        String installation="onboard-"+actor.tenantId()+"-"+actor.workspaceId()+"-"+request.requestId();
        if(installation.length()>64) {
            if(instances.findByInstallation(actor.tenantId(),installation)!=null)throw new IllegalStateException("previous oversized installation is unusable; original registration retained");
            try {installation="onboard-"+HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(installation.getBytes(java.nio.charset.StandardCharsets.UTF_8))).substring(0,56);}
            catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
        }
        var registration=service.registerOnboarding(new RuntimeInstanceService.RegistrationRequest(installation,request.displayName()),actor,request.requestId());
        String credentialName=installation+".registration",requestName=installation+".install.json";String directory=request.privateDirectory().replaceAll("/$","");
        var config=new LinkedHashMap<String,Object>();config.put("installationId",installation);config.put("runId",request.requestId());config.put("user",c.user());config.put("home",c.migration()==null?"/home/"+c.user():c.migration().home());config.put("stateRoot",c.stateRoot());config.put("publicKey",c.publicKey());config.put("keyId",c.keyId());config.put("nodePath",c.nodePath());config.put("qoderPath",c.qoderPath());config.put("qoderProvider",c.qoderProvider());config.put("helperRoot",c.helperRoot());config.put("caPath",c.caPath());
        if(c.migration()!=null)config.put("migration",c.migration());
        var nativeRequest=Map.<String,Object>of("endpoint",endpoint,"requestId",request.requestId(),"registrationCredentialFile",directory+"/"+credentialName,"install",config);
        return new OnboardingBundle(registration,credentialName,requestName,nativeRequest,List.of("runtime","install",directory+"/"+requestName),installationContract());
    }
    private static void migrationPath(String path) {
        if(path==null||path.length()>4096||!path.startsWith("/")||path.equals("/")
                ||path.chars().anyMatch(ch->ch<32||ch==127||ch==92||ch==34||ch==37)||!java.nio.file.Path.of(path).normalize().toString().equals(path))
            throw new IllegalArgumentException("canonical migration paths required");
    }
    private static long positiveDecimal(String value) {
        if(value==null||!value.matches("[1-9][0-9]{0,18}"))throw new IllegalArgumentException("canonical migration identity required");
        try{return Long.parseLong(value);}catch(NumberFormatException invalid){throw new IllegalArgumentException("canonical migration identity required");}
    }
    private void validateMigration(RuntimeInstanceService.AuthenticatedPrincipal actor,OnboardingInstall install) {
        var migration=install.migration();var r=migration.request();
        if(r==null||r.handoffId()==null||!r.handoffId().matches("[A-Za-z0-9_-]{1,128}")
                ||!"legacy".equals(r.expectedMode())||!"managed".equals(r.targetMode())
                ||r.source()==null||!r.source().equals(r.target())||!install.user().equals(r.source().user())
                ||!Objects.equals(migration.home(),r.source().home())||!Objects.equals(install.qoderPath(),r.source().cli()))
            throw new IllegalArgumentException("complete matching migration context required");
        long executorId=positiveDecimal(r.executorId());positiveDecimal(r.storageRevision());
        if(!List.of(r.executorId()).equals(r.consumers()))throw new IllegalArgumentException("exclusive migration consumer required");
        var e=r.source();
        for(var path:Arrays.asList(migration.home(),migration.handoffDirectory(),migration.originalConfig(),r.canonicalDataRoot(),e.qoderConfig(),e.qoderCN(),e.cli(),e.git(),e.ssh(),e.proxy()))migrationPath(path);
        migrationPath(install.stateRoot());
        var state=java.nio.file.Path.of(install.stateRoot());
        for(var path:List.of(migration.home(),migration.handoffDirectory(),migration.originalConfig(),r.canonicalDataRoot(),e.proxy())) {
            var original=java.nio.file.Path.of(path);
            if(state.startsWith(original)||original.startsWith(state))throw new IllegalArgumentException("separate migration state root required");
        }
        // Existing actor APIs use the workspace as the executor tenant. Enrollment is intent only;
        // original credentials and frozen stop/closure facts are checked by the real handoff CAS.
        if(actor.tenantId()!=actor.workspaceId())throw new SecurityException("migration workspace not authorized");
        var binding=executors.findById(executorId);
        String expectedProvider=switch(install.qoderProvider()){case "qoder"->"QODER_CLI";case "qodercn"->"QODER_CN_CLI";default->"";};
        if(binding==null||!Objects.equals(binding.getId(),executorId)||!Objects.equals(binding.getTenantId(),actor.workspaceId())
                ||!Integer.valueOf(0).equals(binding.getIsDeleted())||binding.getRuntimeInstanceId()!=null
                ||!(binding.getManagementMode()==null||"legacy".equals(binding.getManagementMode()))
                ||!expectedProvider.equals(binding.getClientKind()))throw new SecurityException("legacy migration executor not authorized");
    }
    public record Summary(String runtimeInstanceId, String installationId, String displayName,
            String lifecycleState, String admissionState, boolean managerOnline, String desiredRelease,
            String observedRelease, String desiredRevision, String observedRevision, Date lastSeen, String reasonCode, String reasonStage,
            String os, String hostname, Long bindingCount, Boolean registrationExchanged) {
        public Summary(String id,String installation,String name,String lifecycle,String admission,boolean online,String desired,String observed,String desiredRevision,String observedRevision,Date seen,String reason,String stage,String os,String hostname,Long bindingCount) {
            this(id,installation,name,lifecycle,admission,online,desired,observed,desiredRevision,observedRevision,seen,reason,stage,os,hostname,bindingCount,null);
        }
        public Summary(String id,String installation,String name,String lifecycle,String admission,boolean online,String desired,String observed,String desiredRevision,String observedRevision,Date seen,String reason,String stage) {
            this(id,installation,name,lifecycle,admission,online,desired,observed,desiredRevision,observedRevision,seen,reason,stage,null,null,null);
        }
    }
    public Summary summary(RuntimeInstanceDO row) {
        Long count=jdbc.queryForObject("SELECT COUNT(*) FROM executor WHERE tenant_id=? AND runtime_instance_id=? AND management_mode='managed' AND is_deleted=0",Long.class,row.getTenantId(),row.getId());
        return summary(row,count==null?0L:count);
    }
    private Summary summary(RuntimeInstanceDO row,long count) {
        return new Summary(row.getId().toString(),row.getInstallationId(),row.getDisplayName(),row.getLifecycleState(),
                row.getAdmissionState(),presence.runtimeManagerOnline(row.getTenantId(),row.getId()),
                row.getDesiredRelease(),row.getObservedRelease(),String.valueOf(row.getDesiredRevision()),
                String.valueOf(row.getObservedRevision()),row.getLastSeen(),observedReason(row),observedRecoveryStage(row),observedOs(row),observedHostname(row),count,registrationExchanged(row));
    }
    public List<Summary> summaries(List<RuntimeInstanceDO> rows) {
        if(rows.isEmpty()) return List.of();
        long tenant=rows.getFirst().getTenantId();
        if(rows.size()>100 || rows.stream().anyMatch(r->!Objects.equals(r.getTenantId(),tenant))) throw new SecurityException("mixed runtime summary scope");
        var args=new ArrayList<Object>();args.add(tenant);rows.forEach(r->args.add(r.getId()));
        var counts=new HashMap<Long,Long>();
        String placeholders=String.join(",",Collections.nCopies(rows.size(),"?"));
        for(var result:jdbc.queryForList("SELECT runtime_instance_id,COUNT(*) AS binding_count FROM executor WHERE tenant_id=? AND management_mode='managed' AND is_deleted=0 AND runtime_instance_id IN ("+placeholders+") GROUP BY runtime_instance_id",args.toArray())) {
            if(result.get("runtime_instance_id") instanceof Number id && result.get("binding_count") instanceof Number count) counts.put(id.longValue(),count.longValue());
        }
        return rows.stream().map(r->summary(r,counts.getOrDefault(r.getId(),0L))).toList();
    }
    private Boolean registrationExchanged(RuntimeInstanceDO row) {
        if(row.getRegistrationExchanged()!=null) return row.getRegistrationExchanged();
        return service.registrationExchanged(row);
    }
    private String observedOs(RuntimeInstanceDO row) {
        try {
            var mapper=new ObjectMapper();
            String value=Objects.toString(row.getTargetOs(), "");
            if(value.isBlank()) value=mapper.readTree(Objects.toString(row.getBootstrapManifest(),"{}")).path("os").asText("");
            if(value.isBlank()) {
                var summary=mapper.readTree(Objects.toString(row.getResourceSummary(),"{}"));
                value=summary.path("machine").path("os").asText(summary.path("bootstrapOs").asText(""));
            }
            return switch(value) { case "darwin","macos"->"macos";case "linux","windows"->value;default->null; };
        } catch(java.io.IOException invalid) { return null; }
    }
    private String observedHostname(RuntimeInstanceDO row) {
        try {
            String value=new ObjectMapper().readTree(Objects.toString(row.getResourceSummary(),"{}")).path("machine").path("hostname").asText("");
            return value.matches("[\\p{L}\\p{N}._-]{1,253}")?value:null;
        } catch(java.io.IOException invalid) { return null; }
    }
    private String observedReason(RuntimeInstanceDO row) {
        try {
            var summary=new ObjectMapper().readTree(Objects.toString(row.getResourceSummary(),"{}"));
            String code=summary.path("reasonCode").asText(summary.path("blocked").path("code").asText(""));
            return Set.of("WAITING_RESOURCE","CAPACITY_EXHAUSTED","CAPABILITY_MISSING","PROVISIONING_ERROR","REPAIR_REQUIRED","INVENTORY_UNAVAILABLE","RESOURCE_INDEX_UNAVAILABLE","UNKNOWN_OWNER","BOOT_RECORD_UNTRUSTED").contains(code)?code:null;
        } catch(java.io.IOException invalid) { return null; }
    }
    // Public recovery stages are a finite vocabulary. Never expose arbitrary
    // resource summaries, private paths, provider errors or credentials.
    private String observedRecoveryStage(RuntimeInstanceDO row) {
        try {
            var summary=new ObjectMapper().readTree(Objects.toString(row.getResourceSummary(),"{}"));
            String stage=summary.path("blocked").path("failureStage").asText("");
            return Set.of("RESOURCE_CATALOG_REPAIR","PROXY_RESTORE","WORKER_STOP_RECOVERY","WORKER_START_RECOVERY",
                    "WORKER_STOP_VERIFY","WORKER_SNAPSHOT","WORKER_UNIT_LIST","WORKER_SNAPSHOT_IDENTITY",
                    "WORKER_UNIT_VERIFY","WORKER_SNAPSHOT_VERIFY","WORKER_OWNERSHIP","WORKER_OCCUPANCY",
                    "WORKER_PROCESS_VERIFY","RESOURCE_INVENTORY","RECOVERY_PERSIST","WORKER_ATTACH",
                    "MANAGER_READINESS","READINESS_BOOT_RECORD","READINESS_PROXY").contains(stage)?stage:null;
        } catch(java.io.IOException invalid) { return null; }
    }
    public RuntimeInstanceDO require(RuntimeInstanceService.AuthenticatedPrincipal actor,long id) {
        service.enabled();
        var row=instances.findById(actor.tenantId(),id);
        if(row==null || "DELETED".equals(row.getLifecycleState()) || !Objects.equals(row.getWorkspaceAuthorization(),Long.toString(actor.workspaceId())))
            throw new SecurityException("instance not authorized");
        return row;
    }
    @Transactional
    public void delete(RuntimeInstanceService.AuthenticatedPrincipal actor,long id) {
        service.enabled();
        var row=instances.lockById(actor.tenantId(),id);
        if(row==null || !Objects.equals(row.getWorkspaceAuthorization(),Long.toString(actor.workspaceId())))
            throw new SecurityException("instance not authorized");
        if("DELETED".equals(row.getLifecycleState())) return;
        Long userId = com.aliyun.autowonder.context.AutoWonderContext.get().getUserId();
        for (long executorId : jdbc.queryForList("SELECT id FROM executor WHERE tenant_id=? AND runtime_instance_id=? AND is_deleted=0 ORDER BY id FOR UPDATE",Long.class,actor.tenantId(),id)) {
            executorService.delete(executorId, actor.tenantId(), Objects.requireNonNull(userId, "deletion actor required"));
        }
        row=instances.lockById(actor.tenantId(),id);
        row.setLifecycleState("DELETED");row.setCredentialRef(null);row.setAdmissionState("CLOSED");service.save(row);
    }
    public record Binding(String executorId, String agentId, String name, String providerId,
            String desiredState, String configVersion, String observedConfigVersion, boolean online, String workerVersion,
            String agentName, String model, Integer maxConcurrentDispatches,
            Integer maxConcurrentDispatchesCeiling, String providerRegion, String providerEndpointHost) {}
    public record Operation(String requestId,String operationType,String phase,String targetRelease,Date updatedAt) {}
    public record Detail(Summary instance,List<Binding> bindings,String nextBindingCursor,List<Operation> operations,
            String nextOperationCursor, InstallationContract qualification, Operation activeOperation) {}
    public Detail detail(RuntimeInstanceService.AuthenticatedPrincipal actor,long id,long afterBinding,long afterOperation) {
        if(afterBinding<0 || afterOperation<0) throw new IllegalArgumentException("invalid cursor");
        var row=require(actor,id);
        var bindings=executors.listManagedByInstance(actor.tenantId(),id,afterBinding,100);
        var ops=operations.listByInstance(actor.tenantId(),id,afterOperation,100);
        var active = row.getActiveOperationId() == null ? null
                : operations.findById(actor.tenantId(), id, row.getActiveOperationId());
        // One tenant-scoped batch read for the page's display names (user-authored, returned verbatim).
        var agentNames=new HashMap<Long,String>();
        if(!bindings.isEmpty()) for(var agent:agents.listByIds(actor.tenantId(),bindings.stream().map(ExecutorDO::getAgentId).filter(Objects::nonNull).distinct().toList()))
            if(agent!=null && agent.getId()!=null && Objects.equals(agent.getTenantId(),actor.tenantId())) agentNames.put(agent.getId(),agent.getName());
        return new Detail(summary(row),bindings.stream().map(e->{var launch=ExecutorLaunchConfigService.parse(e.getLaunchConfig());
                return new Binding(e.getId().toString(),e.getAgentId().toString(),
                e.getName(),e.getProviderId(),e.getDesiredState(),String.valueOf(e.getConfigVersion()),
                e.getObservedConfigVersion()==null?null:e.getObservedConfigVersion().toString(),presence.isExecutorOnline(e.getId()),Optional.ofNullable(presence.presenceState(e.getId())).map(PresenceManager.ExecutorPresence::version).orElse(null),
                agentNames.getOrDefault(e.getAgentId(),e.getAgentName()),launch.model,launch.maxConcurrentDispatches,
                // Same frozen ceiling the protected configuration uses; a re-save advances it.
                concurrencyPolicy==null?null:concurrencyPolicy.frozenManagedCeiling(e),
                // Non-secret display fields from launch_config; QCA bindings predating region choice were international.
                "qca".equals(e.getProviderId())?(launch.qcaRegion==null?"international":launch.qcaRegion):null,
                "qca".equals(e.getProviderId())?launch.qcaEndpointHost:null);}).toList(),
                bindings.size()==100?bindings.get(99).getId().toString():null,
                ops.stream().map(o->new Operation(o.getRequestId(),o.getOperationType(),o.getPhase(),o.getTargetRelease(),o.getGmtModified())).toList(),
                ops.size()==100?ops.get(99).getId().toString():null,installationContract(row),
                active == null ? null : new Operation(active.getRequestId(), active.getOperationType(),
                        active.getPhase(), active.getTargetRelease(), active.getGmtModified()));
    }
    public record CreateBinding(String requestId,long agentId,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using=ManagedBindingExecutorDeserializer.class) CreateExecutorRequest executor,
            @com.fasterxml.jackson.annotation.JsonProperty(access=com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY) String providerPat,
            String providerRegion, String providerEndpoint, String providerEnvironmentId, String providerTunnelId, List<String> providerVaultIds) {
        public CreateBinding {
            providerVaultIds = providerVaultIds == null ? null : Collections.unmodifiableList(new ArrayList<>(providerVaultIds));
        }
        public CreateBinding(String requestId,long agentId,CreateExecutorRequest executor) { this(requestId,agentId,executor,null); }
        public CreateBinding(String requestId,long agentId,CreateExecutorRequest executor,String providerPat) { this(requestId,agentId,executor,providerPat,null,null,null,null,null); }
        public CreateBinding(String requestId,long agentId,CreateExecutorRequest executor,String providerPat,String providerRegion,String providerEndpoint,String providerEnvironmentId) {
            this(requestId,agentId,executor,providerPat,providerRegion,providerEndpoint,providerEnvironmentId,null,null);
        }
        @Override public String toString() { return "CreateBinding[REDACTED]"; }
    }
    private QcaBindingService qca;
    private org.springframework.transaction.support.TransactionTemplate bindingTransactions;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    public void configureQca(QcaBindingService qca, org.springframework.transaction.PlatformTransactionManager transactions) {
        this.qca=qca; this.bindingTransactions=new org.springframework.transaction.support.TransactionTemplate(transactions);
    }

    public List<QcaBindingService.ModelChoice> qcaModels(RuntimeInstanceService.AuthenticatedPrincipal actor, long id,
            QcaBindingService.ModelCatalogRequest request) {
        require(actor, id);
        if (actor.tenantId() != actor.workspaceId()) throw new SecurityException("instance not authorized");
        if (request == null) throw QcaBindingService.failure("config_invalid");
        if (qca == null) throw QcaBindingService.failure("provision_failed");
        return qca.availableModels(request.providerPat(), request.providerRegion(), request.providerEndpoint());
    }

    public List<QcaBindingService.EnvironmentChoice> qcaEnvironments(RuntimeInstanceService.AuthenticatedPrincipal actor, long id,
            QcaBindingService.ModelCatalogRequest request) {
        require(actor, id);
        if (actor.tenantId() != actor.workspaceId()) throw new SecurityException("instance not authorized");
        if (request == null) throw QcaBindingService.failure("config_invalid");
        if (qca == null) throw QcaBindingService.failure("provision_failed");
        return qca.availableEnvironments(request.providerPat(), request.providerRegion(), request.providerEndpoint());
    }

    /** Cloud-only authenticated preflight/network/finalize phases; no runtime lock during SDK calls. */
    public Map<String,String> createRuntimeBinding(RuntimeInstanceService.AuthenticatedPrincipal actor,long id,long user,CreateBinding request) {
        return createRuntimeBinding(actor,id,user,request,null);
    }
    /** Personal ADMIN MCP entry: reuse an active binding's authority without returning its PAT. */
    public Map<String,String> createQcaBindingFromExisting(RuntimeInstanceService.AuthenticatedPrincipal actor,long id,long user,
            long sourceExecutorId,CreateBinding request) {
        require(actor,id);
        if(request==null || request.executor()==null || request.providerPat()!=null || request.providerRegion()!=null
                || request.providerEndpoint()!=null || request.providerEnvironmentId()!=null || request.providerTunnelId()!=null || request.providerVaultIds()!=null
                || !"QODER_CLOUD_AGENT".equals(request.executor().getClientKind())) throw QcaBindingService.failure("config_invalid");
        var agent=agents.findById(request.agentId());
        if(actor.tenantId()!=actor.workspaceId() || agent==null || !Objects.equals(agent.getTenantId(),actor.workspaceId()))
            throw new SecurityException("agent not authorized");
        var source=executors.findById(sourceExecutorId);
        requireQcaSource(actor,id,source);
        if(qca==null) throw QcaBindingService.failure("provision_failed");
        var credentials=qca.credentialsForBinding(source,ProviderBindingPolicy.identity(source));
        var launch=ExecutorLaunchConfigService.parse(source.getLaunchConfig());
        var config=request.executor();
        if(config.getModel()==null) config.setModel(launch.model);
        if(config.getMemoryMode()==null) config.setMemoryMode(launch.memoryMode);
        if(config.getMaxConcurrentDispatches()==null) config.setMaxConcurrentDispatches(launch.maxConcurrentDispatches);
        String region=launch.qcaRegion==null?"international":launch.qcaRegion;
        var endpoint=QcaBindingService.endpoint(region,"custom".equals(region)?credentials.apiBaseURL():null);
        if(!endpoint.apiBaseURL().equals(credentials.apiBaseURL())) throw QcaBindingService.failure("recovery_required");
        return createRuntimeBinding(actor,id,user,new CreateBinding(request.requestId(),request.agentId(),config,
                credentials.pat(),region,"custom".equals(region)?endpoint.apiBaseURL():null,credentials.selectedEnvironmentId(),credentials.selectedTunnelId(),credentials.selectedVaultIds()),source);
    }
    private void requireQcaSource(RuntimeInstanceService.AuthenticatedPrincipal actor,long runtime,ExecutorDO source) {
        if(source==null || !Objects.equals(source.getTenantId(),actor.workspaceId())
                || !Objects.equals(source.getRuntimeInstanceId(),runtime) || !Integer.valueOf(0).equals(source.getIsDeleted())
                || !"managed".equals(source.getManagementMode()) || !"qca".equals(source.getProviderId())
                || !"QODER_CLOUD_AGENT".equals(source.getClientKind()) || !"READY".equals(source.getDesiredState()))
            throw new SecurityException("source executor not authorized");
    }
    private Map<String,String> createRuntimeBinding(RuntimeInstanceService.AuthenticatedPrincipal actor,long id,long user,
            CreateBinding request,ExecutorDO source) {
        if(request==null || request.executor()==null || !"QODER_CLOUD_AGENT".equals(request.executor().getClientKind()))
            throw QcaBindingService.failure("config_invalid");
        require(actor,id);
        var agent=agents.findById(request.agentId());
        if(actor.tenantId()!=actor.workspaceId() || agent==null || !Objects.equals(agent.getTenantId(),actor.workspaceId())) throw new SecurityException("agent not authorized");
        ExecutorLaunchConfigService.resolveManagedQca(request.executor());
        if(qca==null || bindingTransactions==null) throw QcaBindingService.failure("provision_failed");
        // Configuration only: validates PAT + endpoint read-only; the runtime creates cloud resources per dispatch.
        var provisioned=qca.provision(actor.tenantId(),id,request.agentId(),request.requestId(),request.executor(),request.providerPat(),
                request.providerRegion(),request.providerEndpoint(),request.providerEnvironmentId(),request.providerTunnelId(),request.providerVaultIds());
        return bindingTransactions.execute(status -> {
            require(actor,id);
            var currentAgent=agents.findById(request.agentId());
            if(currentAgent==null || !Objects.equals(currentAgent.getTenantId(),actor.workspaceId())) throw new SecurityException("agent not authorized");
            var row=instances.lockById(actor.tenantId(),id);
            if(row==null || "DELETED".equals(row.getLifecycleState()) || !Objects.equals(row.getWorkspaceAuthorization(),Long.toString(actor.workspaceId()))) throw new SecurityException("instance not authorized");
            if(source!=null) {
                var current=executors.findById(source.getId());
                requireQcaSource(actor,id,current);
                if(!Objects.equals(current.getConfigVersion(),source.getConfigVersion())
                        || !Objects.equals(current.getWorkerGeneration(),source.getWorkerGeneration())
                        || !Objects.equals(current.getProviderIdentity(),source.getProviderIdentity()))
                    throw QcaBindingService.failure("recovery_required");
                QcaBindingService.requireActiveForUpdate(jdbc,current);
                var liveCredentials=qca.credentialsForBinding(current,ProviderBindingPolicy.identity(current));
                if(!Objects.equals(liveCredentials.pat(),request.providerPat())
                        || !Objects.equals(liveCredentials.selectedEnvironmentId(),request.providerEnvironmentId())
                        || !Objects.equals(liveCredentials.selectedTunnelId(),request.providerTunnelId())
                        || !Objects.equals(liveCredentials.selectedVaultIds(),request.providerVaultIds())
                        || !Objects.equals(liveCredentials.apiBaseURL(),provisioned.endpoint().apiBaseURL()))
                    throw QcaBindingService.failure("recovery_required");
            }
            var existing=jdbc.queryForList("SELECT id,agent_id,runtime_binding_request_sha256 FROM executor WHERE tenant_id=? AND runtime_instance_id=? AND runtime_binding_request_id=?",actor.tenantId(),id,request.requestId());
            if(!existing.isEmpty()) {
                var old=existing.get(0);
                if(!Objects.equals(old.get("runtime_binding_request_sha256"),provisioned.requestSha256()) || ((Number)old.get("agent_id")).longValue()!=request.agentId()) throw QcaBindingService.failure("request_changed");
                return Map.of("executorId",old.get("id").toString());
            }
            if(!providers.verified(provisioned.providerIdentity())) throw QcaBindingService.failure("provision_failed");
            // Do not change the caller's original auto request, whose bytes define retry identity.
            var config=request.executor();
            var actual=new CreateExecutorRequest();actual.setName(config.getName());actual.setClientKind(config.getClientKind());
            actual.setMemoryMode(config.getMemoryMode());actual.setMaxConcurrentDispatches(config.getMaxConcurrentDispatches());actual.setModel(provisioned.model());
            var created=executorService.createManaged(request.agentId(),actual,actor.tenantId(),user,
                    provisioned.endpoint().region(),provisioned.endpoint().host());
            String identity;
            try { identity=new ObjectMapper().writeValueAsString(provisioned.providerIdentity()); } catch(java.io.IOException invalid) { throw QcaBindingService.failure("provision_failed"); }
            if(jdbc.update("UPDATE executor SET runtime_instance_id=?,management_mode='managed',provider_id='qca',provider_identity=?,provider_credential_ref=?,desired_state='READY',worker_generation=1,runtime_binding_request_id=?,runtime_binding_request_sha256=? WHERE tenant_id=? AND id=?",id,identity,provisioned.credentialRef(),request.requestId(),provisioned.requestSha256(),actor.tenantId(),created.getId())!=1) throw QcaBindingService.failure("provision_failed");
            freezeManagedLaunchConfig(actor.tenantId(),created.getId(),row,true);
            bindingAdded(row);
            return Map.of("executorId",created.getId().toString());
        });
    }
    @Transactional
    public Map<String,String> createBinding(RuntimeInstanceService.AuthenticatedPrincipal actor,long id,long user,CreateBinding request) {
        require(actor,id);
        if(request==null || request.requestId()==null || !request.requestId().matches("[A-Za-z0-9_-]{1,128}") || request.executor()==null || request.executor().getName()==null || request.executor().getName().isBlank())
            throw new IllegalArgumentException("binding request required");
        var agent=agents.findById(request.agentId());
        if(agent==null || !Objects.equals(agent.getTenantId(),actor.tenantId())) throw new SecurityException("agent not authorized");
        var row=instances.lockById(actor.tenantId(),id);
        if(row==null || "DELETED".equals(row.getLifecycleState()) || !Objects.equals(row.getWorkspaceAuthorization(),Long.toString(actor.workspaceId()))) throw new SecurityException("instance not authorized");
        String kind=ExecutorLaunchOptionsService.requireCreatableClientKind(request.executor().getClientKind(),com.aliyun.autowonder.common.error.ErrorCode.EXECUTOR_CLIENT_KIND_INVALID);
        request.executor().setClientKind(kind);
        String requestHash;
        try { requestHash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(new ObjectMapper().writeValueAsBytes(request.executor()))); } catch(java.io.IOException | java.security.GeneralSecurityException e) { throw new IllegalArgumentException("invalid binding request",e); }
        String provider=switch(kind) {case "QODER_CLI" -> "qoder";case "QODER_CN_CLI" -> "qodercn";case "CLAUDE_CODE" -> "claude";case "CODEX_CLI" -> "codex";default -> throw new IllegalArgumentException("verified local provider required");};
        var existing=jdbc.queryForList("SELECT id,agent_id,name,client_kind,runtime_binding_request_sha256 FROM executor WHERE tenant_id=? AND runtime_instance_id=? AND runtime_binding_request_id=?",actor.tenantId(),id,request.requestId());
        if(!existing.isEmpty()) {
            var old=existing.get(0);
            if(!Objects.equals(old.get("runtime_binding_request_sha256"),requestHash) || ((Number)old.get("agent_id")).longValue()!=request.agentId() || !Objects.equals(old.get("name"),request.executor().getName().trim()) || !Objects.equals(old.get("client_kind"),kind)) throw new IllegalStateException("binding request changed");
            return Map.of("executorId",old.get("id").toString());
        }
        var config=new ProviderBindingPolicy.ProviderConfig(provider,"installation:"+row.getInstallationId(),
                new ManagedProtocol.EnvironmentRef("local",row.getInstallationId(),List.of("task","conversation")),"v1");
        if(!providers.verified(config)) throw new IllegalArgumentException("verified local provider required");
        // Existing validator/defaults and token issuer are reused; plaintext never reaches the actor.
        var created=executorService.create(request.agentId(),request.executor(),actor.tenantId(),user);
        String identity;
        try { identity=new ObjectMapper().writeValueAsString(config); } catch(java.io.IOException e) { throw new IllegalStateException("invalid identity",e); }
        if(jdbc.update("UPDATE executor SET runtime_instance_id=?,management_mode='managed',provider_id=?,provider_identity=?,desired_state='READY',worker_generation=1,runtime_binding_request_id=?,runtime_binding_request_sha256=? WHERE tenant_id=? AND id=?",id,provider,identity,request.requestId(),requestHash,actor.tenantId(),created.getId())!=1) throw new IllegalStateException("binding create lost");
        freezeManagedLaunchConfig(actor.tenantId(),created.getId(),row,false);
        bindingAdded(row);
        return Map.of("executorId",created.getId().toString());
    }

    /**
     * Freeze the concurrency ceiling into the freshly created binding so its protected configuration is stable
     * for this config version even if the instance later upgrades its release.
     */
    void freezeManagedLaunchConfig(long tenantId, long executorId, RuntimeInstanceDO instance, boolean qca) {
        ExecutorDO binding = executors.findById(executorId);
        if (binding == null || !Objects.equals(binding.getTenantId(), tenantId)) return;
        int ceiling;
        if (qca) ceiling = ExecutorConcurrencyPolicy.MAX_CONCURRENT_DISPATCHES;
        else if (concurrencyPolicy == null) ceiling = ExecutorConcurrencyPolicy.LEGACY_MAX_CONCURRENT_DISPATCHES;
        else {
            String release = instance == null ? null
                    : instance.getObservedRelease() == null ? instance.getDesiredRelease() : instance.getObservedRelease();
            ceiling = concurrencyPolicy.managedCeiling(binding, release);
        }
        String merged = ManagedBindingConfiguration.withFrozenCeiling(binding.getLaunchConfig(), ceiling);
        if (merged == null || merged.equals(binding.getLaunchConfig())) return;
        jdbc.update("UPDATE executor SET launch_config=? WHERE tenant_id=? AND id=? AND management_mode='managed' "
                + "AND config_version=1 AND is_deleted=0", merged, tenantId, executorId);
    }

    // A pure append can't change any existing worker's control fence. Older
    // managers require a new revision for every change to the desired list.
    private void bindingAdded(RuntimeInstanceDO row) {
        if ("READY".equals(row.getLifecycleState()) && "OPEN".equals(row.getAdmissionState())
                && row.getActiveOperationId() == null
                && Objects.equals(row.getObservedRevision(), row.getDesiredRevision())
                && RuntimeReadinessVerifier.independentStartup(row)) return;

        long revision = row.getDesiredRevision();
        row.setDesiredRevision(Math.addExact(revision, 1));
        row.setAdmissionState("CLOSED");
        if (instances.updateState(row, row.getManagerEpoch(), revision) != 1)
            throw new IllegalStateException("instance changed");
    }
}
