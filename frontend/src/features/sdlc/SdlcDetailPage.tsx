import { useDisplayMode } from '@/shared/layout/DisplayModeProvider';
import { DetailDock, DetailHeaderOverride, DetailTopAction, useConfirmDiscard, useDetailEditor, useMobileEditGuard } from '@/shared/ui/MobileDetail';
import { useLocalizedValidation } from '@/shared/i18n/useLocalizedValidation';
import { formatDateTime, formatNumber } from '@/shared/i18n/format';
import { i18n } from '@/shared/i18n';
import { useTranslation } from 'react-i18next';
import { PageBackButton } from '@/shared/ui/PageBackButton';
import { StatusTag } from '@/shared/ui/StatusTag';
import type { StatusColorKey } from '@/shared/ui/StatusTag';
import { useRef, useState } from 'react';
import type { HTMLAttributes, ReactNode, CSSProperties } from 'react';
import { Select } from '@/shared/ui/AdaptiveSelect';
import './SdlcDetailPage.css';
import {
  Spin, Button, Result, Space, Form, Input, Popconfirm, message, Tooltip, Drawer, Alert, Switch, Empty, Popover, Typography, Tabs } from 'antd';
import { Table } from '@/shared/theme/ThemedTable';
import { StopOutlined } from '@ant-design/icons';
import { AwStrokeIcon } from '@/shared/ui/AwStrokeIcon';
import { EllipsisText } from '@/shared/ui/EllipsisText';
import { useParams, useNavigate } from 'react-router-dom';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import {
  getSdlcTemplate, updateSdlcTemplate, enableSdlcTemplate, disableSdlcTemplate,
  addStep, updateStep, deleteStep, reorderSteps,
} from './api';
import { AiSessionPanel } from '@/shared/ui/AiSessionPanel';
import { SDLC_AI_ENABLED } from './featureFlags';
import type { SdlcId, SdlcStep, CreateStepParams, UpdateStepParams } from './api';
import type { ColumnsType } from 'antd/es/table';
import { useAccessCommand } from '@/shared/auth/useAccessCommand';
import { useAuthStore } from '@/shared/auth/store';
import { allows } from '@/shared/auth/access';
import { SdlcVersionTable } from './components/SdlcVersionTable';
import { StepEditorModal } from './components/step-editor/StepEditorModal';
import {
  isChecklistConfigured, isPolicyConfigured, type StepEditorPayload,
} from './components/step-editor/stepEditorModel';

const kindOptions = [
  { value: 'analysis', key: 'kind.analysis' as const },
  { value: 'implementation', key: 'kind.implementation' as const },
  { value: 'test', key: 'kind.test' as const },
  { value: 'review', key: 'kind.review' as const },
  { value: 'artifact', key: 'kind.artifact' as const },
  { value: 'handoff', key: 'kind.handoff' as const },
  { value: 'cleanup', key: 'kind.cleanup' as const },
];

const statusMeta: Record<string, { colorKey: StatusColorKey; key: 'status.draft' | 'status.enabled' | 'status.disabled' }> = {
  DRAFT: { colorKey: 'gray', key: 'status.draft' as const },
  ENABLED: { colorKey: 'green', key: 'status.enabled' as const },
  DISABLED: { colorKey: 'amber', key: 'status.disabled' as const },
};

// 与步骤总览流程条 getStepKindTone 的着色语义一致：分析=蓝 · 实现=绿 · 测试=琥珀 · 评审=紫 · 其余中性
export const SDLC_KIND_TAG_COLOR: Record<string, StatusColorKey> = {
  analysis: 'blue',
  implementation: 'green',
  test: 'amber',
  review: 'violet',
  artifact: 'gray',
  handoff: 'gray',
  cleanup: 'gray',
};

const MISSING = '-';

export function SdlcDetailPage() {
  const { t } = useTranslation('sdlc');
  const { id } = useParams<{ id: string }>();
  const workTypes = new Map<string, string>([['REQUIREMENT', t('workType.requirement')], ['REQ', t('workType.requirement')], ['TASK', t('workType.task')], ['BUG', t('workType.bug')]]);
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const rawAccessCommand = useAccessCommand();
  const accessCommand: typeof rawAccessCommand = (required, action, command) =>
    rawAccessCommand(required, action, command, 'SDLC');
  const rawId = id ?? '';
  const isValidSdlcId = /^\d+$/.test(rawId);
  const sdlcId = isValidSdlcId ? rawId : '';

  const { isMobile } = useDisplayMode();
  const confirmDiscard = useConfirmDiscard();
  const [infoChanged, setInfoChanged] = useState(false);
  const [stepChanged, setStepChanged] = useState(false);
  const editorAnchor = useRef<HTMLDivElement>(null);
  const [editingInfo, setEditingInfo] = useDetailEditor();
  const [activeTab, setActiveTab] = useState('config');
  const [visitedTabs, setVisitedTabs] = useState<Record<string, boolean>>({ config: true });
  const handleTabChange = (key: string) => {
    setActiveTab(key);
    setVisitedTabs(prev => (prev[key] ? prev : { ...prev, [key]: true }));
  };
  const showingConfig = activeTab === 'config';
  const canWrite = useAuthStore(state => allows(state.accessLevel, 'READ_WRITE'));
  const accessLevel = useAuthStore(state => state.accessLevel);
  const readOnlyDomains = useAuthStore(state => state.readOnlyDomains);
  const canWriteSdlc = allows(accessLevel, 'READ_WRITE') && (accessLevel === 'ADMIN' || !readOnlyDomains.includes('SDLC'));
  const [stepModalOpen, setStepModalOpen] = useState(false);
  const mobileEditor = isMobile && editingInfo;
  const dirtyInfo = mobileEditor && infoChanged;
  const dirtyStep = isMobile && stepModalOpen && stepChanged;
  const releaseGuard = useMobileEditGuard(dirtyInfo || dirtyStep);
  const [aiDrawerOpen, setAiDrawerOpen] = useState(false);
  const [editingStep, setEditingStep] = useState<SdlcStep | null>(null);
  const [infoForm] = Form.useForm();

  const { data: sdlc, isLoading, isError, error } = useQuery({
    queryKey: ['sdlc', sdlcId],
    queryFn: () => getSdlcTemplate(sdlcId),
    enabled: isValidSdlcId,
  });

  const invalidate = () => queryClient.invalidateQueries({ queryKey: ['sdlc', sdlcId] });

  const updateInfoMutation = useMutation({
    mutationFn: (data: Parameters<typeof updateSdlcTemplate>[1]) => updateSdlcTemplate(sdlcId, data),
    onSuccess: (updated) => {
      queryClient.setQueryData(['sdlc', sdlcId], updated);
      invalidate(); releaseGuard(); setEditingInfo(false); message.success(i18n.t('sdlc:messages.saved'));
    },
    onError: (error) => message.error(error instanceof Error ? error.message : i18n.t('sdlc:messages.saveFailed')),
  });

  const enableMutation = useMutation({
    mutationFn: () => enableSdlcTemplate(sdlcId),
    onSuccess: () => { invalidate(); message.success(i18n.t('sdlc:status.enabled')); },
  });

  const disableMutation = useMutation({
    mutationFn: () => disableSdlcTemplate(sdlcId),
    onSuccess: () => { invalidate(); message.success(i18n.t('sdlc:status.disabled')); },
    onError: (e) => { message.error(e instanceof Error ? e.message : i18n.t('sdlc:messages.disableFailed')); },
  });

  const addStepMutation = useMutation({
    mutationFn: (data: CreateStepParams) => addStep(sdlcId, data),
    onSuccess: () => { invalidate(); setStepModalOpen(false); setStepChanged(false); message.success(i18n.t('sdlc:messages.stepAdded')); },
    onError: (e) => { message.error(e instanceof Error ? e.message : i18n.t('sdlc:messages.addStepFailed')); },
  });

  const updateStepMutation = useMutation({
    mutationFn: ({ stepId, data }: { stepId: SdlcId; data: UpdateStepParams }) =>
      updateStep(sdlcId, stepId, data),
    onSuccess: () => { invalidate(); setStepModalOpen(false); setEditingStep(null); setStepChanged(false); message.success(i18n.t('sdlc:messages.stepUpdated')); },
    onError: (e) => { message.error(e instanceof Error ? e.message : i18n.t('sdlc:messages.updateStepFailed')); },
  });

  const deleteStepMutation = useMutation({
    mutationFn: (stepId: SdlcId) => deleteStep(sdlcId, stepId),
    onSuccess: () => { invalidate(); message.success(i18n.t('sdlc:messages.stepDeleted')); },
  });

  const reorderMutation = useMutation({
    mutationFn: (stepIds: SdlcId[]) => reorderSteps(sdlcId, stepIds),
    onSuccess: () => { invalidate(); },
  });

  const formReady = isValidSdlcId && !isLoading && !isError && Boolean(sdlc);
  useLocalizedValidation(infoForm, formReady && editingInfo);

  if (!isValidSdlcId) return (
    <Result status="404" title={t('messages.invalidId')} extra={<Button onClick={() => navigate(-1)}>{t('actions.back')}</Button>} />
  );
  if (isLoading) return <Spin size="large" style={{ display: 'block', margin: '100px auto' }} />;
  // 后台刷新失败时保留已加载数据，只有从未加载成功才整页报错（502 不抹数据）。
  if (isError && !sdlc) return (
    <Result status="error" title={t('messages.loadFailed')} subTitle={error?.message || t('messages.retry')}
      extra={<Button onClick={() => navigate(-1)}>{t('actions.back')}</Button>} />
  );
  if (!sdlc) return null;

  const steps = [...(sdlc.steps || [])].sort((a, b) => a.stepOrder - b.stepOrder);
  const isEnabled = sdlc.status === 'ENABLED';

  const handleMoveStep = (index: number, direction: 'up' | 'down') => {
    accessCommand('READ_WRITE', t('commands.reorder'), () => {
      const newSteps = [...steps];
      const swapIdx = direction === 'up' ? index - 1 : index + 1;
      [newSteps[index], newSteps[swapIdx]] = [newSteps[swapIdx], newSteps[index]];
      reorderMutation.mutate(newSteps.map(s => s.id));
    });
  };

  const openAddStep = () => {
    accessCommand('READ_WRITE', t('commands.addStep'), () => {
      setEditingStep(null);
      setStepChanged(false);
      setStepModalOpen(true);
    });
  };

  const openEditStep = (step: SdlcStep) => {
    setEditingStep(step);
    setStepChanged(false);
    setStepModalOpen(true);
  };

  const closeStepModal = () => {
    setStepModalOpen(false);
    setEditingStep(null);
    setStepChanged(false);
  };

  const handleStepSubmit = (payload: StepEditorPayload) => {
    if (editingStep) {
      updateStepMutation.mutate({ stepId: editingStep.id, data: payload });
    } else {
      addStepMutation.mutate({ ...payload, stepOrder: steps.length + 1 });
    }
  };

  const handleDisableFlow = async (): Promise<boolean> => {
    const pending = accessCommand('READ_WRITE', t('commands.disable'), async () => {
      try {
        await disableMutation.mutateAsync();
        return true;
      } catch {
        return false;
      }
    });
    if (pending === undefined) return false;
    return pending;
  };

  const handleInfoSave = async () => {
    const values = await infoForm.validateFields();
    accessCommand('READ_WRITE', t('commands.editInfo'), () => updateInfoMutation.mutate(values));
  };

  const stepColumns: ColumnsType<SdlcStep> = [
    { title: '#', align: 'center', width: 44, render: (_, __, idx) => idx + 1 },
    { title: t('fields.stepName'), dataIndex: 'name', align: 'center', width: 150, render: (v: string) => <EllipsisText tooltip={v} style={{ fontWeight: 600 }}>{v}</EllipsisText> },
    { title: t('fields.kind'), align: 'center', dataIndex: 'kind', width: 110, render: (v: string | null) => {
      const option = kindOptions.find(option => option.value === v);
      return v ? <StatusTag size="sm" label={option ? t(option.key) : v} colorKey={SDLC_KIND_TAG_COLOR[v] ?? 'gray'} /> : MISSING;
    } },
    { title: t('fields.required'), align: 'center', dataIndex: 'required', width: 64, render: (v: boolean) => v === false ? t('messages.no') : t('messages.yes') },
    {
      title: t('fields.instruction'), dataIndex: 'instructionMd',
      render: (v: string | null) => v ? (
        <Popover
          title={t('fields.instruction')}
          trigger={['hover', 'click']}
          overlayStyle={{ maxWidth: 384 }}
          content={<div style={instructionPopoverStyle}>{v}</div>}
        >
          <span style={instructionClampStyle}>{v}</span>
        </Popover>
      ) : MISSING,
    },
    {
      title: t('fields.checklist'), align: 'center', dataIndex: 'checklistJson', width: 92,
      render: (v: string | null) => isChecklistConfigured(v) ? (
        <Popover title={t('fields.checklist')} trigger={['hover', 'click']} content={<ChecklistPreview raw={v ?? ''} />}>
          <StatusTag size="sm" label={t('messages.configured')} colorKey="blue" style={{ cursor: 'pointer' }} />
        </Popover>
      ) : MISSING,
    },
    {
      title: t('fields.policy'), align: 'center', dataIndex: 'gatePolicyJson', width: 92,
      render: (v: string | null) => isPolicyConfigured(v) ? (
        <Popover title={t('fields.policy')} trigger={['hover', 'click']} content={<GatePolicyPreview raw={v ?? ''} />}>
          <StatusTag size="sm" label={t('messages.configured')} colorKey="blue" style={{ cursor: 'pointer' }} />
        </Popover>
      ) : MISSING,
    },
    {
      title: t('fields.actions'), align: 'center', width: 120,
      render: (_, record, idx) => (
        <Space size={4}>
          <Tooltip title={t('actions.moveUp')}>
            <Button type="text" size="small" className="aw-op-btn" aria-label={t('actions.moveUp')} icon={<AwStrokeIcon name="up" />} disabled={idx === 0 || isEnabled}
              onClick={() => handleMoveStep(idx, 'up')} />
          </Tooltip>
          <Tooltip title={t('actions.moveDown')}>
            <Button type="text" size="small" className="aw-op-btn" aria-label={t('actions.moveDown')} icon={<AwStrokeIcon name="down" />} disabled={idx === steps.length - 1 || isEnabled}
              onClick={() => handleMoveStep(idx, 'down')} />
          </Tooltip>
          <Tooltip title={t('actions.edit')}>
            <Button type="text" size="small" className="aw-op-btn" aria-label={t('actions.editStep')} icon={<AwStrokeIcon name="edit" />}
              onClick={() => openEditStep(record)} />
          </Tooltip>
          <Popconfirm title={t('confirm.deleteStep')} onConfirm={() => accessCommand(
            'READ_WRITE',
            t('commands.deleteStep'),
            () => deleteStepMutation.mutate(record.id),
          )}
            disabled={isEnabled}>
            <Tooltip title={t('actions.delete')}>
              <Button type="text" size="small" className="aw-op-btn aw-op-btn--del" aria-label={t('actions.delete')} icon={<AwStrokeIcon name="trash" />} disabled={isEnabled} />
            </Tooltip>
          </Popconfirm>
        </Space>
      ),
    },
  ];

  const cancelInfo = () => {
    if (updateInfoMutation.isPending) return;
    const close = () => {
      infoForm.resetFields();
      releaseGuard(); setEditingInfo(false);
    };
    if (dirtyInfo) confirmDiscard(close);
    else close();
  };
  const editInfo = !editingInfo && !isEnabled ? (
    <Button size={isMobile ? 'middle' : 'small'} icon={<AwStrokeIcon name="edit" />}
      style={isMobile ? undefined : { fontSize: 'var(--aw-fs-table)' }}
      onClick={() => accessCommand('READ_WRITE', t('commands.editInfo'), () => {
        infoForm.setFieldsValue({ name: sdlc.name, description: sdlc.description, workType: sdlc.workType });
        setInfoChanged(false);
        setEditingInfo(true);
      })}>{t('actions.editInfo')}</Button>
  ) : undefined;

  return (
    <div className="aw-detail-canvas aw-sdlc-detail">
      {isMobile && showingConfig && !editingInfo && <DetailDock>
        {editInfo}
        <Button type="primary" onClick={() => editorAnchor.current?.scrollIntoView({ block: 'start' })}>
          {t('actions.viewSteps')}
        </Button>
      </DetailDock>}

      {/* 单面页签页：页头、纯导航页签与页签内容共享同一张白色页面表面 */}
      <section className="aw-sdlc-sheet">
        {!mobileEditor && (
          <header className="aw-sdlc-head">
            <div className="aw-sdlc-head-main">
              <div className="aw-detail-title" style={{ gap: 10 }}>
                <PageBackButton to="/sdlcs" label={t('actions.backList')} />
                <Typography.Title level={5} style={{ margin: 0, fontSize: 'var(--aw-fs-page)', lineHeight: 'var(--aw-lh-page)', minWidth: 0, overflowWrap: 'anywhere' }}>{sdlc.name}</Typography.Title>
                <StatusTag
                  dot
                  size="sm"
                  label={Object.prototype.hasOwnProperty.call(statusMeta, sdlc.status) ? t(statusMeta[sdlc.status].key) : sdlc.status}
                  colorKey={Object.prototype.hasOwnProperty.call(statusMeta, sdlc.status) ? statusMeta[sdlc.status].colorKey : 'gray'}
                />
                <DetailTopAction>
                  <Space style={{ marginLeft: 'auto' }}>
                    {sdlc.status === 'DRAFT' || sdlc.status === 'DISABLED' ? (
                      <Popconfirm title={t('confirm.enableLock')} onConfirm={() => accessCommand(
                        'READ_WRITE',
                        t('commands.enable'),
                        () => enableMutation.mutate(),
                      )}>
                        <Button type={isMobile ? 'text' : 'primary'} icon={isMobile ? undefined : <AwStrokeIcon name="check" />}
                          loading={enableMutation.isPending}>{t('actions.enable')}</Button>
                      </Popconfirm>
                    ) : (
                      <Popconfirm title={t('confirm.disableDetail')} onConfirm={() => accessCommand(
                        'READ_WRITE',
                        t('commands.disable'),
                        () => disableMutation.mutate(),
                      )}>
                        <Button danger type={isMobile ? 'text' : 'default'} icon={isMobile ? undefined : <StopOutlined aria-hidden="true" />}
                          loading={disableMutation.isPending}>{t('actions.disable')}</Button>
                      </Popconfirm>
                    )}
                  </Space>
                </DetailTopAction>
              </div>
              <div style={{ marginLeft: isMobile ? 0 : 42, marginTop: 4, fontSize: 'var(--aw-fs-table)', color: 'var(--aw-text-3)' }}>
                {t('overview.subtitle', { date: formatDateTime(sdlc.gmtCreate) })}
              </div>
            </div>

            <Tabs
              className="aw-sdlc-tabs"
              activeKey={activeTab}
              onChange={handleTabChange}
              items={[
                { key: 'config', label: t('detail.tabConfig') },
                { key: 'versions', label: t('detail.tabVersions') },
              ]}
            />
          </header>
        )}

        <div className="aw-sdlc-body">
          <div className="aw-sdlc-pane" hidden={(mobileEditor ? 'config' : activeTab) !== 'config'}>
            <SdlcSection
              title={t('overview.info')}
              extra={isMobile ? undefined : editInfo}
      >
        {editingInfo ? (
          <Form name="sdlc-info" form={infoForm} layout="vertical" onFinish={handleInfoSave}
            disabled={updateInfoMutation.isPending} onValuesChange={() => setInfoChanged(true)}>
            <Form.Item name="name" label={t('fields.name')} rules={[{ required: true, message: t('validation.name') }]}>
              {isMobile ? <Input.TextArea autoSize={{ maxRows: 6 }} /> : <Input />}
            </Form.Item>
            <Form.Item name="description" label={t('fields.description')}>
              <Input.TextArea rows={2} />
            </Form.Item>
            <Form.Item name="workType" label={t('fields.workType')} style={{ maxWidth: isMobile ? undefined : 240 }}>
              <Select allowClear placeholder={t('placeholder.workType')}
                options={[
                  { value: 'REQUIREMENT', label: t('workType.requirement') },
                  { value: 'TASK', label: t('workType.task') },
                  { value: 'BUG', label: t('workType.bug') },
                ]} />
            </Form.Item>
            {mobileEditor ? <>
              <DetailHeaderOverride title={t('commands.editInfo')} onBack={cancelInfo} backLabel={t('actions.cancel')} />
              <DetailTopAction>
                <Button type="primary" onClick={() => infoForm.submit()} loading={updateInfoMutation.isPending}>{t('actions.save')}</Button>
              </DetailTopAction>
            </> : <Space>
              <Button type="primary" htmlType="submit" loading={updateInfoMutation.isPending}>{t('actions.save')}</Button>
              <Button onClick={cancelInfo}>{t('actions.cancel')}</Button>
            </Space>}
            <div style={{ marginTop: 8, fontSize: 'var(--aw-fs-micro)', color: 'var(--aw-text-3)' }}>{t('help.infoEditingNote')}</div>
          </Form>
        ) : (
          <div className="aw-desc-grid aw-desc-grid--c4">
            <div className="aw-desc-item">
              <div className="aw-dk">{t('fields.status')}</div>
              <div className="aw-dv">
                <StatusTag
                  dot
                  size="sm"
                  label={Object.prototype.hasOwnProperty.call(statusMeta, sdlc.status) ? t(statusMeta[sdlc.status].key) : sdlc.status}
                  colorKey={Object.prototype.hasOwnProperty.call(statusMeta, sdlc.status) ? statusMeta[sdlc.status].colorKey : 'gray'}
                />
              </div>
            </div>
            <div className="aw-desc-item">
              <div className="aw-dk">{t('fields.workType')}</div>
              <div className="aw-dv">{sdlc.workType ? workTypes.get(sdlc.workType) ?? sdlc.workType : t('workType.general')}</div>
            </div>
            <div className="aw-desc-item">
              <div className="aw-dk">{t('fields.contentVersion')}</div>
              <div className="aw-dv aw-desc-mono">{sdlc.contentVersionNo ? t('fields.versionValue', { version: sdlc.contentVersionNo }) : MISSING}</div>
            </div>
            <div className="aw-desc-item">
              <div className="aw-dk">{t('fields.stepCount')}</div>
              <div className="aw-dv">{formatNumber(steps.length)}</div>
            </div>
            <div className="aw-desc-item">
              <div className="aw-dk">{t('fields.stageTiming')}</div>
              <div className="aw-dv">
                <Switch aria-label={t('fields.stageTiming')} checked={sdlc.stageTimingEnabled === true}
                  loading={updateInfoMutation.isPending}
                  onChange={checked => accessCommand('READ_WRITE', t('fields.stageTiming'), () => updateInfoMutation.mutate({ stageTimingEnabled: checked }))} />
              </div>
            </div>
            <div className="aw-desc-item aw-desc-item--full">
              <div className="aw-dk">{t('fields.description')}</div>
              <div className="aw-dv">{sdlc.description || MISSING}</div>
            </div>
          </div>
        )}
            </SdlcSection>

            {!mobileEditor && <>
            <SdlcSection
              title={t('overview.title')}
              data-testid="sdlc-step-overview-card"
        extra={(
          <span style={{ color: 'var(--aw-text-3)', fontSize: 'var(--aw-fs-micro)' }}>
            <span>{t('overview.count', { count: steps.length })}</span>
            {!isMobile && <span style={{ marginLeft: 8 }}>{t('overview.hoverHint')}</span>}
          </span>
        )}
      >
        {steps.length === 0 ? (
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={t('overview.empty')}
            style={{ margin: 0 }}
          />
        ) : (
          <div
            data-testid="sdlc-step-overview-flow"
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: 8,
              flexWrap: isMobile ? 'nowrap' : 'wrap',
              overflowX: isMobile ? 'auto' : 'visible',
              paddingBlock: isMobile ? 6 : undefined,
              rowGap: 12,
            }}
          >
            {steps.map((step, index) => {
              const tone = getStepKindTone(step.kind);
              return (
                <div key={step.id} style={{ display: 'flex', alignItems: 'center', gap: 8, flex: '0 0 auto' }}>
                  <Tooltip overlayInnerStyle={{ fontSize: 'var(--aw-fs-micro)' }} title={<StepOverviewTooltip step={step} />}>
                    <div
                      aria-label={t('overview.step', { index: index + 1, name: step.name })}
                      style={{
                        display: 'flex',
                        alignItems: 'center',
                        gap: 8,
                        minWidth: 0,
                        maxWidth: 180,
                      }}
                    >
                      <span style={{
                        width: 'calc(24px + var(--aw-height-boost))',
                        height: 'calc(24px + var(--aw-height-boost))',
                        borderRadius: '50%',
                        border: `1px solid ${tone.border}`,
                        background: tone.background,
                        color: tone.textColor,
                        display: 'inline-grid',
                        placeItems: 'center',
                        fontSize: 'calc(11px + var(--aw-font-boost))',
                        fontWeight: 600,
                        flex: '0 0 auto',
                      }}>
                        {index + 1}
                      </span>
                      <span style={{
                        color: 'var(--aw-text)',
                        fontSize: 'var(--aw-fs-body)',
                        fontWeight: 600,
                        overflow: 'hidden',
                        textOverflow: 'ellipsis',
                        whiteSpace: 'nowrap',
                        maxWidth: 150,
                      }}>
                        {step.name}
                      </span>
                    </div>
                  </Tooltip>
                  {index < steps.length - 1 && (
                    <span
                      aria-label={t('overview.next')}
                      style={{
                        color: step.kind === 'analysis' ? 'var(--aw-primary)' : 'var(--aw-text-3)',
                        opacity: step.kind === 'analysis' ? 0.55 : undefined,
                        fontSize: 15,
                        fontWeight: 800,
                        lineHeight: 1,
                        flex: '0 0 auto',
                      }}
                    >
                      →
                    </span>
                  )}
                </div>
              );
            })}
          </div>
        )}
            </SdlcSection>

            {isMobile && <div ref={editorAnchor} className="aw-sdlc-editor-anchor" />}
            <SdlcSection
              title={t('overview.editor')}
        extra={
          <Space>
            {SDLC_AI_ENABLED && (
              <Button size="small" icon={<AwStrokeIcon name="bulb" />} style={{ fontSize: 'var(--aw-fs-table)' }}
                onClick={() => accessCommand('READ_WRITE', t('commands.aiAssist'), () => setAiDrawerOpen(true))}>
                {t('actions.aiAssist')}
              </Button>
            )}
            <Button type="primary" size="small" icon={<AwStrokeIcon name="plus" />} style={{ fontSize: 'var(--aw-fs-table)' }} onClick={openAddStep} disabled={isEnabled}>
              {t('actions.addStep')}
            </Button>
          </Space>
        }
      >
        {isEnabled && (
          <Alert className="aw-lock-note" type="warning" showIcon message={t('overview.locked')} />
        )}
        <Table
          rowKey="id"
          columns={stepColumns}
          dataSource={steps}
          pagination={false}
          tableLayout="fixed"
          scroll={{ x: 1000 }}
        />
            </SdlcSection>
            </>}
          </div>

          {visitedTabs.versions && (
            <div className="aw-sdlc-pane" hidden={(mobileEditor ? 'config' : activeTab) !== 'versions'}>
              <section className="aw-sdlc-section">
                <SdlcVersionTable
                  sdlcId={sdlcId}
                  sdlcName={sdlc.name}
                  statusNow={sdlc.status}
                  canWrite={canWrite}
                  onRolledBack={() => { queryClient.invalidateQueries({ queryKey: ['sdlc', sdlcId] }); }}
                />
              </section>
            </div>
          )}
        </div>
      </section>

      <StepEditorModal
        open={stepModalOpen}
        mode={editingStep ? 'edit' : 'create'}
        step={editingStep}
        sdlcStatus={sdlc.status}
        canWriteSdlc={canWriteSdlc}
        saving={addStepMutation.isPending || updateStepMutation.isPending}
        onClose={closeStepModal}
        onDirtyChange={setStepChanged}
        onSubmit={handleStepSubmit}
        onDisableFlow={handleDisableFlow}
      />

      <Drawer
        title={t('commands.aiAssist')}
        open={aiDrawerOpen}
        closable={{ 'aria-label': t('gallery.close') }}
        onClose={() => setAiDrawerOpen(false)}
        width="min(1080px, 92vw)"
        destroyOnClose
      >
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 12 }}
          message={t('ai.assistWarning')}
        />
        <div style={{ height: 'calc(100vh - 170px)', minHeight: 520 }}>
          <AiSessionPanel
            scene="SDLC_GEN"
            bizRefType="SDLC"
            bizRefId={Number(sdlcId)}
            onConfirm={() => {
              queryClient.invalidateQueries({ queryKey: ['sdlcs'] });
              setAiDrawerOpen(false);
            }}
          />
        </div>
      </Drawer>
    </div>
  );
}

function SdlcSection({ title, extra, children, className, ...rest }: {
  title: ReactNode;
  extra?: ReactNode;
  children: ReactNode;
} & Omit<HTMLAttributes<HTMLElement>, 'title'>) {
  return (
    <section {...rest} className={className ? `aw-sdlc-section ${className}` : 'aw-sdlc-section'}>
      <div className="aw-sdlc-section-head">
        <span className="aw-card-title">{title}</span>
        {extra != null && <div className="aw-card-extra">{extra}</div>}
      </div>
      {children}
    </section>
  );
}

// 与原型 14 流程条着色一致：分析=主蓝 · 实现=成功绿 · 测试=警示琥珀 · 评审=紫 · 其余中性。
// 全部用 crystal.css 真实存在的令牌（早前引用了不存在的 --aw-info，color-mix 整体失效导致步骤圈无色）。
function getStepKindTone(kind?: string | null) {
  switch (kind) {
    case 'analysis':
      return { border: 'color-mix(in srgb, var(--aw-primary) 45%, transparent)', background: 'var(--aw-primary-weak)', textColor: 'var(--aw-accent-text)' };
    case 'implementation':
      return { border: 'var(--aw-success)', background: 'var(--aw-success-bg)', textColor: 'var(--aw-success-deep)' };
    case 'test':
      return { border: 'var(--aw-warning)', background: 'var(--aw-warning-bg)', textColor: 'var(--aw-warning-deep)' };
    case 'review':
      return { border: 'var(--aw-ai)', background: 'var(--aw-ai-bg)', textColor: 'var(--aw-ai)' };
    default:
      return { border: 'var(--aw-border)', background: 'var(--aw-gray-bg)', textColor: 'var(--aw-text-2)' };
  }
}

function StepOverviewTooltip({ step }: { step: SdlcStep }) {
  const { t } = useTranslation('sdlc');
  const kind = kindOptions.find(option => option.value === step.kind);
  let policy: Record<string, unknown> = {};
  try {
    const parsed = JSON.parse(step.gatePolicyJson || '{}');
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) policy = parsed as Record<string, unknown>;
  } catch { policy = {}; }
  const needsApproval = policy.humanApprovalRequired === true;
  const approvers = needsApproval ? policy.humanApprovers as Record<string, unknown> | undefined : undefined;
  const approverNames = approvers ? [
    ...(approvers.includeCreator === true ? [t('approval.creator')] : []),
    ...((approvers.userIds as number[] | undefined) ?? []).map((id) => `user:${id}`),
    ...((approvers.identityTags as string[] | undefined) ?? []).map((tag) => `tag:${tag}`),
  ] : [];
  const approval = !needsApproval
    ? t('overview.approvalNotNeeded')
    : approverNames.length > 0 ? t('overview.approvalNeededWith', { names: approverNames.join(' + ') }) : t('overview.approvalNeeded');
  return (
    <div style={{ display: 'grid', gap: 4, maxWidth: 260 }}>
      <div style={{ fontWeight: 700 }}>{step.name}</div>
      <div>{t('overview.kind', { kind: kind ? t(kind.key) : step.kind || t('messages.unconfigured') })}</div>
      <div>{t('overview.required', { required: step.required === false ? t('messages.no') : t('messages.yes') })}</div>
      <div>{t('overview.approval', { approval })}</div>
      <div>{t('overview.timeout', { timeout: step.timeoutSeconds ? t('overview.seconds', { count: step.timeoutSeconds }) : t('messages.unconfigured') })}</div>
      <div>{t('overview.retry', { retry: step.retryBudget == null ? t('messages.unconfigured') : formatNumber(step.retryBudget) })}</div>
    </div>
  );
}

const previewStyle: CSSProperties = { maxWidth: 360, whiteSpace: 'pre-wrap', wordBreak: 'break-all', margin: 0 };

// 说明列十六轮定稿：20 行截断（约 360px = 20×18px），hover Popover 全文滚动查看
const instructionClampStyle: CSSProperties = {
  display: '-webkit-box',
  WebkitLineClamp: 20,
  WebkitBoxOrient: 'vertical',
  overflow: 'hidden',
  whiteSpace: 'pre-wrap',
  fontSize: 'var(--aw-fs-table)',
  color: 'var(--aw-text-2)',
  cursor: 'pointer',
};

const instructionPopoverStyle: CSSProperties = {
  maxWidth: 360,
  maxHeight: 240,
  overflow: 'auto',
  whiteSpace: 'pre-wrap',
  wordBreak: 'break-word',
  fontSize: 'var(--aw-fs-table)',
  lineHeight: 1.7,
  color: 'var(--aw-text-2)',
};

function ChecklistPreview({ raw }: { raw: string }) {
  const { t } = useTranslation('sdlc');
  let parsed: unknown;
  try { parsed = JSON.parse(raw); } catch { parsed = null; }
  if (Array.isArray(parsed) && parsed.length > 0) {
    return (
      <div style={{ display: 'grid', gap: 4, maxWidth: 360 }}>
        {parsed.map((item, idx) => (
          <div key={idx}>
            • {typeof item === 'string' ? item : typeof item?.text === 'string' ? item.text : JSON.stringify(item)}
            {item && typeof item === 'object' && item.allowNotApplicable === true && (
              <div style={{ color: 'var(--aw-muted)' }}>{t('help.allowedNotApplicable', { condition: typeof item.notApplicableWhen === 'string' ? item.notApplicableWhen : t('help.invalidCondition') })}</div>
            )}
          </div>
        ))}
      </div>
    );
  }
  return <pre style={previewStyle}>{raw}</pre>;
}

function GatePolicyPreview({ raw }: { raw: string }) {
  let parsed: unknown;
  try { parsed = JSON.parse(raw); } catch { parsed = null; }
  if (parsed && typeof parsed === 'object' && !Array.isArray(parsed) && Object.keys(parsed).length > 0) {
    return (
      <div style={{ display: 'grid', gap: 4, maxWidth: 360 }}>
        {Object.entries(parsed as Record<string, unknown>).map(([key, value]) => (
          <div key={key}>{key}: {typeof value === 'string' ? value : JSON.stringify(value)}</div>
        ))}
      </div>
    );
  }
  return <pre style={previewStyle}>{raw}</pre>;
}
import './sdlcMobile.css';
