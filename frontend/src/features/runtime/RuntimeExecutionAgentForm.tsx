import { useDisplayMode } from '@/shared/layout/DisplayModeProvider';
import { useConfirmDiscard, useMobileEditGuard } from '@/shared/ui/MobileDetail';
import { useEffect, useId, useRef, useState } from 'react';
import { Select } from '@/shared/ui/AdaptiveSelect';
import { Alert, Button, Form, Input, InputNumber, Modal, Radio, Typography } from 'antd';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router-dom';
import { useAuthStore } from '@/shared/auth/store';
import { useAccessCommand } from '@/shared/auth/useAccessCommand';
import { useLocalizedValidation } from '@/shared/i18n/useLocalizedValidation';
import { QODER_PAT_PRESETS } from '@/features/environmentVariables/presets';
import { listAllAgents } from '@/features/agent/api';
import { getExecutorModelCatalog, type CreateExecutorRequest } from '@/features/executor/api';
import { chooseQoderModel, qoderOptionsForModel, qoderProviderForClientKind, resolveQoderModelOptions, resolveQoderLaunchOptions } from '@/features/executor/qoderOptions';
import { createRuntimeBinding, fetchQcaModels, fetchQcaEnvironments, isValidQcaEndpoint, runtimeReady, type QcaEndpointConfig, type QcaModelCatalog, type QcaEnvironmentCatalog, type RuntimeSummary } from './api';

type Values = Omit<CreateExecutorRequest, 'model' | 'reasoningEffort' | 'contextWindow'> & Partial<QcaEndpointConfig> & { agentId: number; model?: string; reasoningEffort?: string; contextWindow?: string; providerPat?: string; cloudModel?: string; providerEnvironmentId?: string; providerTunnelId?: string };
type LiveCloudCatalog = QcaModelCatalog & { workspace: number | undefined; runtimeInstanceId: string; generation: number };
type LiveEnvironmentCatalog = QcaEnvironmentCatalog & { workspace: number | undefined; runtimeInstanceId: string; generation: number };
type CloudSubmissionIntent = { type: 'cloud'; workspace: number | undefined; runtimeInstanceId: string; clientKind: 'QODER_CLOUD_AGENT'; scope: number };
type Submission = { type: 'local'; values: Omit<Values, 'providerPat' | 'providerRegion' | 'providerEndpoint' | 'cloudModel' | 'providerEnvironmentId' | 'providerTunnelId'> } | CloudSubmissionIntent;
export function RuntimeExecutionAgentForm({ instance }: { instance: RuntimeSummary }) {
  const { t } = useTranslation(['runtime', 'executor']);
  const connectHintId = useId();
  const workspace = useAuthStore(s => s.currentWorkspace?.id);
  const access = useAccessCommand();
  const client = useQueryClient();
  const [open, setOpen] = useState(false);
  const { isMobile } = useDisplayMode();
  const confirmDiscard = useConfirmDiscard();
  const [changed, setChanged] = useState(false);
  const dirty = open && isMobile && changed;
  useMobileEditGuard(dirty);
  const [form] = Form.useForm<Values>();
  useLocalizedValidation(form, open);
  const kind = Form.useWatch('clientKind', form) ?? 'QODER_CLI';
  const model = Form.useWatch('model', form) ?? 'auto';
  const clientOptions = [
    { value: 'QODER_CLI', label: t('providers.qoder') },
    { value: 'QODER_CN_CLI', label: t('providers.qodercn') },
    { value: 'QODER_CLOUD_AGENT', label: t('providers.qca') },
    { value: 'CLAUDE_CODE', label: t('providers.claude') },
    { value: 'CODEX_CLI', label: t('providers.codex') },
  ];
  const cloud = kind === 'QODER_CLOUD_AGENT';
  // Catalog requests send the PAT before creation uses Web Crypto.
  const secureCloudContext = window.isSecureContext === true &&
    typeof globalThis.crypto?.subtle?.digest === 'function' && typeof globalThis.crypto?.randomUUID === 'function';
  const region = Form.useWatch('providerRegion', form) ?? 'international';
  const customEndpoint = region === 'custom';
  const cloudModel = Form.useWatch('cloudModel', form);
  const [cloudModels, setCloudModels] = useState<QcaModelCatalog['models']>([]);
  const [cloudCatalogStatus, setCloudCatalogStatus] = useState<'idle' | 'loading' | 'loaded' | 'error'>('idle');
  const [cloudInputsValid, setCloudInputsValid] = useState(false);
  const cloudGeneration = useRef(0);
  const cloudAbort = useRef<AbortController>();
  const liveCloudCatalog = useRef<LiveCloudCatalog>();
  const selectedEnvironment = Form.useWatch('providerEnvironmentId', form);
  const [cloudEnvironments, setCloudEnvironments] = useState<QcaEnvironmentCatalog['environments']>([]);
  const [environmentStatus, setEnvironmentStatus] = useState<'idle' | 'loading' | 'loaded' | 'error'>('idle');
  const environmentGeneration = useRef(0);
  const environmentAbort = useRef<AbortController>();
  const liveEnvironmentCatalog = useRef<LiveEnvironmentCatalog>();
  function clearEnvironmentCatalog() {
    environmentGeneration.current++;
    environmentAbort.current?.abort();
    environmentAbort.current = undefined;
    liveEnvironmentCatalog.current = undefined;
    setCloudEnvironments([]);
    setEnvironmentStatus('idle');
    // Explicit undefined resets QCA validation to rc-field-form's shared empty arrays without false circular-meta warnings.
    form.setFields([{ name: 'providerEnvironmentId', value: undefined, errors: undefined, warnings: undefined }]);
  }
  function validEnvironmentSelection(selected = form.getFieldValue('providerEnvironmentId')) {
    if (selected === undefined || selected === null || selected === '') return true;
    const live = liveEnvironmentCatalog.current;
    return !!live && live.generation === environmentGeneration.current && live.workspace === workspace &&
      live.runtimeInstanceId === instance.runtimeInstanceId && live.environments.some(item => item.id === selected);
  }
  async function loadCloudEnvironments() {
    if (!open || !cloud || mutation.isPending || environmentAbort.current || !validCloudInputs()) return;
    const generation = ++environmentGeneration.current;
    const controller = new AbortController();
    environmentAbort.current = controller;
    liveEnvironmentCatalog.current = undefined;
    setEnvironmentStatus('loading');
    const isCurrent = () => generation === environmentGeneration.current && !controller.signal.aborted &&
      currentScope.current?.workspace === workspace && currentScope.current?.runtimeInstanceId === instance.runtimeInstanceId &&
      useAuthStore.getState().currentWorkspace?.id === workspace && form.getFieldValue('clientKind') === 'QODER_CLOUD_AGENT';
    try {
      const providerRegion = form.getFieldValue('providerRegion') ?? 'international';
      const result = await fetchQcaEnvironments(instance.runtimeInstanceId, form.getFieldValue('providerPat'), {
        providerRegion, ...(providerRegion === 'custom' ? { providerEndpoint: form.getFieldValue('providerEndpoint') } : {}),
      }, controller.signal);
      if (!isCurrent()) return;
      const selected = form.getFieldValue('providerEnvironmentId');
      liveEnvironmentCatalog.current = { ...result, workspace, runtimeInstanceId: instance.runtimeInstanceId, generation };
      setCloudEnvironments(result.environments);
      form.setFields([{ name: 'providerEnvironmentId', value: result.environments.find(item => item.id === selected)?.id, errors: undefined, warnings: undefined }]);
      setEnvironmentStatus('loaded');
    } catch {
      if (!isCurrent()) return;
      liveEnvironmentCatalog.current = undefined;
      setCloudEnvironments([]);
      form.setFields([{ name: 'providerEnvironmentId', value: undefined, errors: undefined, warnings: undefined }]);
      setEnvironmentStatus('error');
    } finally {
      if (isCurrent()) environmentAbort.current = undefined;
    }
  }
  function validCloudInputs() {
    if (!secureCloudContext) return false;
    // Only validation booleans leave the form; never watch or retain the PAT.
    const pat = form.getFieldValue('providerPat');
    const currentRegion = form.getFieldValue('providerRegion') ?? 'international';
    return typeof pat === 'string' && /^\S+$/.test(pat) && pat.length <= 4096 &&
      ['international', 'china', 'custom'].includes(currentRegion) &&
      (currentRegion !== 'custom' || isValidQcaEndpoint(form.getFieldValue('providerEndpoint')));
  }
  function clearCloudCatalog() {
    cloudGeneration.current++;
    cloudAbort.current?.abort();
    cloudAbort.current = undefined;
    liveCloudCatalog.current = undefined;
    setCloudModels([]);
    setCloudCatalogStatus('idle');
    form.setFields([{ name: 'cloudModel', value: undefined, errors: undefined, warnings: undefined }]);
    setCloudInputsValid(validCloudInputs());
  }
  function validCloudSelection(selected = form.getFieldValue('cloudModel')) {
    if (!validCloudInputs()) return false;
    if (selected === undefined || selected === 'auto') return true;
    const live = liveCloudCatalog.current;
    return !!live && live.generation === cloudGeneration.current && live.workspace === workspace &&
      live.runtimeInstanceId === instance.runtimeInstanceId &&
      live.models.some(item => item.id === selected);
  }
  async function loadCloudModels() {
    if (!open || !cloud || mutation.isPending || !validCloudInputs()) return;
    const generation = ++cloudGeneration.current;
    cloudAbort.current?.abort();
    const controller = new AbortController();
    cloudAbort.current = controller;
    liveCloudCatalog.current = undefined;
    setCloudCatalogStatus('loading');
    const isCurrent = () => generation === cloudGeneration.current && !controller.signal.aborted &&
      currentScope.current?.workspace === workspace && currentScope.current?.runtimeInstanceId === instance.runtimeInstanceId &&
      useAuthStore.getState().currentWorkspace?.id === workspace && form.getFieldValue('clientKind') === 'QODER_CLOUD_AGENT';
    try {
      const providerRegion = form.getFieldValue('providerRegion') ?? 'international';
      const result = await fetchQcaModels(instance.runtimeInstanceId, form.getFieldValue('providerPat'), {
        providerRegion, ...(providerRegion === 'custom' ? { providerEndpoint: form.getFieldValue('providerEndpoint') } : {}),
      }, controller.signal);
      if (!isCurrent()) return;
      const selected = form.getFieldValue('cloudModel');
      const next = selected === undefined || selected === 'auto' ? 'auto' : result.models.find(item => item.id === selected)?.id ?? 'auto';
      liveCloudCatalog.current = { ...result, workspace, runtimeInstanceId: instance.runtimeInstanceId, generation };
      setCloudModels(result.models);
      form.setFields([{ name: 'cloudModel', value: next, errors: undefined, warnings: undefined }]);
      setCloudCatalogStatus('loaded');
    } catch {
      if (!isCurrent()) return;
      liveCloudCatalog.current = undefined;
      setCloudModels([]);
      form.setFields([{ name: 'cloudModel', value: undefined, errors: undefined, warnings: undefined }]);
      // Store only status; render the generic error in the current locale.
      setCloudCatalogStatus('error');
    } finally {
      if (isCurrent()) cloudAbort.current = undefined;
    }
  }
  const provider = qoderProviderForClientKind(kind);
  const agentId = Form.useWatch('agentId', form);
  const agents = useQuery({
    queryKey: ['runtime-agent-options', workspace], queryFn: () => listAllAgents({}), enabled: open,
    // Reload masked bindings when returning from the agent editor.
    refetchOnWindowFocus: provider && agentId ? 'always' : false,
  });
  const selectedAgent = agents.data?.find(agent => agent.id === agentId);
  const pat = QODER_PAT_PRESETS.find(preset => preset.key === provider)?.name;
  const saKey = provider === 'qodercn' ? 'QODERCN_SERVICE_ACCOUNT_KEY' : 'QODER_SERVICE_ACCOUNT_KEY';
  const missingCredential = pat && selectedAgent && !agents.isError
    && !selectedAgent.environmentVariables?.some(({ name }) => name === pat || name === saKey);
  const catalog = useQuery({ queryKey: ['executor-model-catalog', provider], queryFn: () => getExecutorModelCatalog(provider!), enabled: open && !!provider });
  const modelOptions = resolveQoderModelOptions(catalog.data?.models);
  const optionKey = modelOptions.map(o => o.value).join(',');
  useEffect(() => {
    if (!open || !provider) return;
    const next = chooseQoderModel(modelOptions, form.getFieldValue('model'));
    if (next !== form.getFieldValue('model')) form.setFieldsValue(resolveQoderLaunchOptions(next, form.getFieldsValue()));
  // The stable values, not freshly allocated option objects, define this effect.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, provider, optionKey, form]);
  const request = useRef<{ fingerprint: string; id: string }>();
  const submitScope = useRef(0);
  const currentScope = useRef<Pick<CloudSubmissionIntent, 'workspace' | 'runtimeInstanceId'>>();
  useEffect(() => {
    currentScope.current = { workspace, runtimeInstanceId: instance.runtimeInstanceId };
    clearCloudCatalog();
    clearEnvironmentCatalog();
    return () => {
      currentScope.current = undefined;
      submitScope.current++;
      cloudGeneration.current++;
      cloudAbort.current?.abort();
      cloudAbort.current = undefined;
      liveCloudCatalog.current = undefined;
      environmentGeneration.current++;
      environmentAbort.current?.abort();
      environmentAbort.current = undefined;
      liveEnvironmentCatalog.current = undefined;
      form.setFields([{ name: 'providerEnvironmentId', value: undefined, errors: undefined, warnings: undefined }]);
      form.setFields([{ name: 'providerPat', value: undefined, errors: undefined, warnings: undefined }]);
      form.setFields([{ name: 'cloudModel', value: undefined, errors: undefined, warnings: undefined }]);
    };
  // Scope changes clear catalog state; credentials never participate in effect dependencies.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [form, workspace, instance.runtimeInstanceId]);
  useEffect(() => () => { request.current = undefined; }, [form]);
  const mutation = useMutation({ mutationFn: async (submission: Submission) => {
    if (submission.type === 'local') {
      // Preserve the validated local snapshot and its original retry fingerprint.
      const { agentId, ...executor } = submission.values;
      const fingerprint = JSON.stringify([workspace, instance.runtimeInstanceId, agentId, executor]);
      if (request.current?.fingerprint !== fingerprint) request.current = { fingerprint, id: crypto.randomUUID() };
      return createRuntimeBinding(instance.runtimeInstanceId, request.current.id, agentId, executor);
    }
    const intent = submission;
    const catalogGeneration = cloudGeneration.current;
    const selectedEnvironmentGeneration = environmentGeneration.current;
    const environmentId = form.getFieldValue('providerEnvironmentId') || undefined;
    const tunnelId = form.getFieldValue('providerTunnelId') || undefined;
    // Paused mutations outlive their form; only a live, unchanged cloud intent may read or send credentials.
    function validateCloudIntent() {
      if (!currentScope.current || intent.scope !== submitScope.current ||
        intent.workspace !== currentScope.current.workspace || intent.runtimeInstanceId !== currentScope.current.runtimeInstanceId ||
        form.getFieldValue('clientKind') !== intent.clientKind || catalogGeneration !== cloudGeneration.current || !validCloudSelection() ||
        selectedEnvironmentGeneration !== environmentGeneration.current || environmentId !== (form.getFieldValue('providerEnvironmentId') || undefined) || !validEnvironmentSelection() ||
        tunnelId !== (form.getFieldValue('providerTunnelId') || undefined)) {
        throw new Error(t('execution.cloudCreateError'));
      }
    }
    validateCloudIntent();
    // Read credentials only inside this call, never into React Query variables.
    const { agentId, providerPat, providerRegion = 'international', providerEndpoint, ...cloudExecutor } = form.getFieldsValue(true);
    if (!['international', 'china', 'custom'].includes(providerRegion) || providerRegion === 'custom' && !isValidQcaEndpoint(providerEndpoint)) {
      throw new Error(t('execution.cloudCreateError'));
    }
    const endpoint: QcaEndpointConfig = { providerRegion, ...(providerRegion === 'custom' ? { providerEndpoint } : {}) };
    if (typeof providerPat !== 'string' || !/^\S+$/.test(providerPat) || providerPat.length > 4096) {
      throw new Error(t('execution.cloudCreateError'));
    }
    const executor: CreateExecutorRequest = {
      name: cloudExecutor.name, clientKind: intent.clientKind, model: cloudExecutor.cloudModel ?? 'auto',
      memoryMode: cloudExecutor.memoryMode, maxConcurrentDispatches: cloudExecutor.maxConcurrentDispatches,
    };
    let credentialHash: string;
    try {
      const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(providerPat));
      credentialHash = Array.from(new Uint8Array(digest), byte => byte.toString(16).padStart(2, '0')).join('');
    } catch {
      throw new Error(t('execution.cloudCreateError'));
    }
    validateCloudIntent();
    const fingerprint = JSON.stringify([workspace, instance.runtimeInstanceId, agentId, executor, endpoint, credentialHash, environmentId, tunnelId]);
    if (request.current?.fingerprint !== fingerprint) request.current = { fingerprint, id: crypto.randomUUID() };
    return createRuntimeBinding(instance.runtimeInstanceId, request.current.id, agentId, executor, providerPat, {
      ...endpoint, providerEnvironmentId: environmentId, providerTunnelId: tunnelId,
    });
  }, onSuccess: (_data, intent) => {
    close();
    void client.invalidateQueries({ queryKey: ['runtime', workspace, instance.runtimeInstanceId] });
    void client.invalidateQueries({ queryKey: ['executors'] });
    if (intent.type === 'cloud') void client.invalidateQueries({ queryKey: ['agent-runtime-bindings', workspace] });
  } });
  function close(reset = true) {
    const isCloud = form.getFieldValue('clientKind') === 'QODER_CLOUD_AGENT';
    setOpen(false);
    setChanged(false);
    submitScope.current++;
    if (reset || isCloud) request.current = undefined;
    if (reset) form.resetFields();
    else form.setFields([{ name: 'providerPat', value: undefined, errors: undefined, warnings: undefined }]);
    clearCloudCatalog();
    clearEnvironmentCatalog();
    if (isCloud) mutation.reset();
  }
  function cancel() {
    if (mutation.isPending) return;
    if (dirty) confirmDiscard(() => close());
    else close(false);
  }
  function changeKind(next: string) {
    submitScope.current++;
    form.setFields([{ name: 'providerPat', value: undefined, errors: undefined, warnings: undefined }]);
    clearCloudCatalog();
    clearEnvironmentCatalog();
    if (next === 'QODER_CLOUD_AGENT' && form.getFieldValue('memoryMode') === 'provider-local') form.setFieldValue('memoryMode', 'platform');
    if (next === 'QODER_CLOUD_AGENT' || cloud) mutation.reset();
  }
  const ready = runtimeReady(instance);
  const options = qoderOptionsForModel(model);
  const cloudCatalogLoading = cloudCatalogStatus === 'loading';
  const cloudCatalogError = cloudCatalogStatus === 'error';
  const cloudCatalogLoaded = cloudCatalogStatus === 'loaded';
  const environmentLoading = environmentStatus === 'loading';
  const environmentError = environmentStatus === 'error';
  const environmentLoaded = environmentStatus === 'loaded';
  return <>
    <div className="aw-runtime-create-action">
      <Button type="primary" disabled={!ready} aria-describedby={!ready ? connectHintId : undefined} onClick={() => access('ADMIN', t('execution.create'), () => setOpen(true))}>{t('execution.create')}</Button>
      {!ready && <Typography.Text id={connectHintId} type="secondary" className="aw-runtime-create-note">{t('execution.connectFirst')}</Typography.Text>}
    </div>
    <Modal className="aw-mobile-edit-modal" title={t('execution.create')} open={open} width={640} okText={t('execution.submit')} cancelText={t('cancel')}
      confirmLoading={mutation.isPending} okButtonProps={{ disabled: !ready || agents.isError || cloud && (!validCloudSelection(cloudModel) || !validEnvironmentSelection(selectedEnvironment)) }}
      onOk={() => form.submit()} onCancel={cancel} maskClosable={false} closable={!mutation.isPending}>
      <Typography.Paragraph>{t('execution.runtime', { name: instance.displayName })}</Typography.Paragraph>
      {instance.previewOnly && <Alert type="info" showIcon message={t('preview.title')} description={t('preview.description')} style={{ marginBottom: 16 }} />}
      <Form form={form} layout="vertical" initialValues={{ clientKind: 'QODER_CLI', name: '', memoryMode: 'platform', maxConcurrentDispatches: 10,
        providerRegion: 'international', model: 'auto', reasoningEffort: qoderOptionsForModel('auto').defaultReasoningEffort, contextWindow: qoderOptionsForModel('auto').defaultContextWindow }}
        disabled={cloud && mutation.isPending} onValuesChange={changed => {
          setChanged(true);
          if (['providerPat', 'providerRegion', 'providerEndpoint', 'clientKind'].some(field => Object.prototype.hasOwnProperty.call(changed, field))) {
            clearCloudCatalog();
            clearEnvironmentCatalog();
            form.setFieldsValue({ providerTunnelId: undefined });
          }
        }} onFinish={values => {
          if (!clientOptions.some(option => option.value === values.clientKind)) return;
          if (ready && (values.clientKind !== 'QODER_CLOUD_AGENT' || !mutation.isPending && validCloudSelection() && validEnvironmentSelection())) access('ADMIN', t('execution.submit'), () => {
            if (values.clientKind === 'QODER_CLOUD_AGENT') mutation.mutate({
              type: 'cloud', workspace, runtimeInstanceId: instance.runtimeInstanceId, clientKind: values.clientKind, scope: ++submitScope.current,
            });
            else {
              // Only snapshot local launch fields. Cloud credentials must never enter the mutation cache.
              const { agentId, name, clientKind, model, reasoningEffort, contextWindow, memoryMode, maxConcurrentDispatches } = values;
              const executor = qoderProviderForClientKind(clientKind)
                ? { agentId, name, clientKind, model, reasoningEffort, contextWindow, memoryMode, maxConcurrentDispatches }
                : { agentId, name, clientKind, memoryMode, maxConcurrentDispatches };
              mutation.mutate({ type: 'local', values: executor });
            }
          });
        }}>
        <Form.Item name="agentId" label={t('execution.person')} rules={[{ required: true, message: t('executor:selectOwningAgent') }]}>
          <Select showSearch optionFilterProp="label" loading={agents.isLoading} placeholder={t('executor:selectAgent')} options={agents.data?.map(a => ({ value: a.id, label: a.name }))} />
        </Form.Item>
        {agents.data?.length === 0 && <Typography.Paragraph><Link to="/agents/new">{t('execution.createPerson')}</Link></Typography.Paragraph>}
        {agents.isError && <Alert type="error" message={t('execution.agentsError')} action={<Button onClick={() => void agents.refetch()}>{t('refresh')}</Button>} />}
        <Form.Item name="name" label={t('execution.name')} rules={[{ required: true, whitespace: true, message: t('executor:enterName') }]}><Input maxLength={128} placeholder={t('executor:nameExample')} /></Form.Item>
        <Form.Item name="clientKind" label={t('executor:clientKind')} rules={[{ required: true, message: t('executor:selectType') }]}><Select onChange={changeKind} options={clientOptions} /></Form.Item>
        {missingCredential && workspace && (
          <Alert type="warning" showIcon style={{ marginBottom: 16, overflowWrap: 'anywhere' }}
            message={t('execution.localCredentialHint', { pat, saKey })}
            description={<Link to={`/agents/${agentId}/edit?workspaceId=${workspace}#environment`} target="_blank" rel="noopener noreferrer">
              {t('execution.bindCredential')}
            </Link>} />
        )}
        {cloud ? <>
          {!secureCloudContext && <Alert type="warning" showIcon message={t('execution.secureContextRequired')} style={{ marginBottom: 16 }} />}
          <Alert type="info" showIcon message={t('execution.cloudMcpHelp')} style={{ marginBottom: 16 }} />
          <Form.Item name="providerRegion" label={t('execution.region')} rules={[{ required: true, message: t('executor:required') }]}>
            <Radio.Group options={[
              { value: 'international', label: t('execution.regionInternational') },
              { value: 'china', label: t('execution.regionChina') },
              { value: 'custom', label: t('execution.regionCustom') },
            ]} />
          </Form.Item>
          {customEndpoint && <Form.Item name="providerEndpoint" label={t('execution.endpoint')} preserve={false} validateTrigger={['onChange', 'onBlur']}
            extra={t('execution.endpointHelp')} rules={[{ validator: (_rule, value) => isValidQcaEndpoint(value) ? Promise.resolve() : Promise.reject(new Error(t('execution.endpointInvalid'))) }]}>
            <Input maxLength={2048} autoComplete="off" />
          </Form.Item>}
          <Form.Item name="providerPat" label={t('execution.providerPat')} preserve={false} validateTrigger={['onChange', 'onBlur']} extra={t('execution.providerPatHelp')}
            rules={[{ required: true, message: t('execution.providerPatRequired') }, { type: 'string', pattern: /^\S+$/, max: 4096, message: t('execution.providerPatInvalid') }]}>
            <Input.Password disabled={!secureCloudContext || mutation.isPending} maxLength={4096} autoComplete="off" />
          </Form.Item>
          <Form.Item>
            <Button size="small" loading={environmentLoading} disabled={!cloudInputsValid || environmentStatus === 'loading' || mutation.isPending}
              onClick={() => access('ADMIN', t('execution.cloudEnvironmentFetch'), () => void loadCloudEnvironments())}>{t('execution.cloudEnvironmentFetch')}</Button>
          </Form.Item>
          {environmentLoading && <Typography.Paragraph type="secondary">{t('execution.cloudEnvironmentLoading')}</Typography.Paragraph>}
          {environmentError && <Alert type="warning" message={t('execution.cloudEnvironmentCatalogError')} style={{ marginBottom: 16 }} />}
          {environmentLoaded && cloudEnvironments.length === 0 && <Alert type="info" message={t('execution.cloudEnvironmentEmpty')} style={{ marginBottom: 16 }} />}
          <Form.Item name="providerEnvironmentId" label={t('execution.cloudEnvironment')} preserve={false} extra={t('execution.cloudEnvironmentHelp')}
            rules={[{ validator: () => validEnvironmentSelection() ? Promise.resolve() : Promise.reject(new Error(t('execution.cloudEnvironmentRequired'))) }]}>
            <Select allowClear showSearch optionFilterProp="label" disabled={environmentStatus !== 'loaded' || cloudEnvironments.length === 0 || mutation.isPending} loading={environmentStatus === 'loading'}
              options={cloudEnvironments.map(item => ({ value: item.id, label: t('execution.cloudEnvironmentOption', { name: item.name, id: item.id }) }))} />
          </Form.Item>
          <Form.Item name="providerTunnelId" label={t('execution.cloudTunnel')} preserve={false} extra={t('execution.cloudTunnelHelp')}
            rules={[{ pattern: /^[A-Za-z0-9_-]{1,128}$/, message: t('execution.cloudResourceIdInvalid') }]}>
            <Input maxLength={128} autoComplete="off" />
          </Form.Item>
          <Form.Item>
            <Button size="small" loading={cloudCatalogLoading} disabled={!cloudInputsValid || cloudCatalogLoading || mutation.isPending}
              onClick={() => access('ADMIN', t('execution.cloudModelFetch'), () => void loadCloudModels())}>{t('execution.cloudModelFetch')}</Button>
          </Form.Item>
          {cloudCatalogLoading && <Typography.Paragraph type="secondary">{t('execution.cloudModelLoading')}</Typography.Paragraph>}
          {cloudCatalogError && <Alert type="error" message={t('execution.cloudModelCatalogError')} style={{ marginBottom: 16 }} />}
          {cloudCatalogLoaded && cloudModels.length === 0 && <Alert type="warning" message={t('execution.cloudModelEmpty')} style={{ marginBottom: 16 }} />}
          <Form.Item name="cloudModel" label={t('execution.model')} preserve={false} extra={t('execution.cloudModelHelp')}
            rules={[{ validator: () => validCloudSelection() ? Promise.resolve() : Promise.reject(new Error(t('execution.cloudModelRequired'))) }]}>
            <Select disabled={!cloudInputsValid || mutation.isPending} loading={cloudCatalogLoading} placeholder={t('execution.cloudAutoModel')}
              options={[{ value: 'auto', label: t('execution.cloudAutoModel') }, ...cloudModels.filter(item => item.id !== 'auto').map(item => ({ value: item.id, label: item.name }))]} />
          </Form.Item>
        </> : provider ? <>
          <Form.Item name="model" label={t('executor:qoderModel')} rules={[{ required: true, message: t('executor:selectModel') }]}><Select<string> options={modelOptions} onChange={v => form.setFieldsValue(resolveQoderLaunchOptions(v, form.getFieldsValue()))} /></Form.Item>
          <Form.Item name="reasoningEffort" label={t('executor:reasoning')} rules={[{ required: true, message: t('executor:required') }]}><Select options={options.reasoningEfforts} /></Form.Item>
          <Form.Item name="contextWindow" label={t('executor:context')} rules={[{ required: true, message: t('executor:required') }]}><Select options={options.contextWindows} /></Form.Item>
        </> : null}
        <Form.Item name="memoryMode" label={t('executor:memoryMode')} rules={[{ required: true, message: t('executor:selectMemory') }]}><Select options={[{ value: 'platform', label: t('executor:platformMemory') }, ...(!cloud ? [{ value: 'provider-local', label: t('executor:localMemory') }] : []), { value: 'none', label: t('executor:noMemory') }]} /></Form.Item>
        <Form.Item name="maxConcurrentDispatches" label={t('executor:maxConcurrent')} rules={[{ required: true, type: 'integer', min: 1, max: 9999, message: t('executor:concurrentValidation') }]} extra={cloud ? t('execution.cloudConcurrencyHelp') : t('executor:concurrentHelp')}><InputNumber controls={false} min={1} max={9999} precision={0} style={{ width: '100%' }} /></Form.Item>
      </Form>
      <Typography.Paragraph type="secondary">{cloud ? t('execution.cloudConfigOnly') : t('execution.automatic')}</Typography.Paragraph>
      {mutation.error && <Alert type="error" message={mutation.error.message || t('actionError')} />}
    </Modal>
  </>;
}
