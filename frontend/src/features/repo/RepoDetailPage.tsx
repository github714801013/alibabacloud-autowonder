import { useDisplayMode } from '@/shared/layout/DisplayModeProvider';
import { DetailDock, DetailHeaderOverride, DetailTopAction, useConfirmDiscard, useDetailEditor, useMobileEditGuard } from '@/shared/ui/MobileDetail';
import { useLocalizedValidation } from '@/shared/i18n/useLocalizedValidation';
import { formatDateTime } from '@/shared/i18n/format';
import { useTranslation } from 'react-i18next';
import { i18n } from '@/shared/i18n';
import { PageBackButton } from '@/shared/ui/PageBackButton';
import { StatusTag } from '@/shared/ui/StatusTag';
import { useState } from 'react';
import { Select } from '@/shared/ui/AdaptiveSelect';
import {
  Card, Descriptions, Button, Spin, Result, message, Tabs, Form, Input, Space,
  Tag, Modal, Popconfirm, Drawer } from 'antd';
import { Table } from '@/shared/theme/ThemedTable';
import { ScanOutlined, CloseCircleFilled } from '@ant-design/icons';
import { AwStrokeIcon } from '@/shared/ui/AwStrokeIcon';
import { Link, useParams, useNavigate } from 'react-router-dom';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import {
  getRepo, getConclusion, updateConclusion, listRelations, listRepos,
  createRelation, deleteRelation, deleteRepo, updateRepo, RELATION_TYPES, RELATION_TAG_COLORS,
  relationHintKey,
} from './api';
import type { RepoRelation, CreateRelationRequest, UpdateRepoRequest } from './api';
import type { ColumnsType } from 'antd/es/table';
import { isValidRepoAccessToken, isValidRepoName, repoNameInvalidMessage } from './repoNameValidation';
import { MarkdownView } from '@/shared/ui/MarkdownView';
import { EllipsisText } from '@/shared/ui/EllipsisText';
import { AiSessionPanel } from '@/shared/ui/AiSessionPanel';
import { useAccessCommand } from '@/shared/auth/useAccessCommand';
import './RepoDetailPage.css';
import { RepoAccessTokenModal } from './RepoAccessTokenModal';

const { TextArea } = Input;

// 临时隐藏仓库扫描入口(发起扫描按钮/扫描结论页签/扫描状态字段),置回 true 即可恢复
const REPO_SCAN_ENABLED: boolean = false;

const MISSING = '-';

export function RepoDetailPage() {
  const { t } = useTranslation('repo');
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const runWithAccess = useAccessCommand();
  const repoId = id ?? '';
  const hasValidRepoId = /^\d+$/.test(repoId);

  const { isMobile } = useDisplayMode();
  const confirmDiscard = useConfirmDiscard();
  const [repoChanged, setRepoChanged] = useState(false);
  const [relationChanged, setRelationChanged] = useState(false);
  const [editingRepo, setEditingRepo] = useDetailEditor();
  const [tokenModalOpen, setTokenModalOpen] = useState(false);
  const [tokenAction, setTokenAction] = useState<'keep' | 'replace' | 'clear'>('keep');
  const replacingToken = tokenAction === 'replace';
  const clearingToken = tokenAction === 'clear';
  const [editingConclusion, setEditingConclusion] = useState(false);
  const [addRelationOpen, setAddRelationOpen] = useState(false);
  const mobileEditor = isMobile && editingRepo;
  const dirtyRepo = mobileEditor && (repoChanged || tokenAction !== 'keep');
  const dirtyRelation = isMobile && addRelationOpen && relationChanged;
  const releaseGuard = useMobileEditGuard(dirtyRepo || dirtyRelation);
  const [aiScanOpen, setAiScanOpen] = useState(false);
  const [deleteRepoOpen, setDeleteRepoOpen] = useState(false);
  const [activeTab, setActiveTab] = useState('info');
  const relationsTab = 'relations';
  const [pendingRelationDeleteId, setPendingRelationDeleteId] = useState<string | number | null>(null);
  const [repoForm] = Form.useForm();
  const [conclusionForm] = Form.useForm();
  const [relationForm] = Form.useForm();
  const relationTypeValue = Form.useWatch('relationType', relationForm);
  const relationTargetValue = Form.useWatch('toRepoId', relationForm);

  const { data: repo, isLoading, isError, error } = useQuery({
    queryKey: ['repo', repoId],
    queryFn: () => getRepo(repoId),
    enabled: hasValidRepoId,
  });

  const { data: conclusion } = useQuery({
    queryKey: ['repo-conclusion', repoId],
    queryFn: () => getConclusion(repoId),
    enabled: hasValidRepoId,
  });

  const { data: repoRelations = [] } = useQuery({
    queryKey: ['repo-relations', repoId],
    queryFn: () => listRelations(repoId),
    enabled: hasValidRepoId,
  });

  const { data: allReposPage } = useQuery({
    queryKey: ['repos', 1, 100],
    queryFn: () => listRepos({ page: 1, size: 100 }),
  });
  const allRepos = allReposPage?.list ?? [];

  const updateRepoMut = useMutation({
    mutationFn: (data: UpdateRepoRequest) => updateRepo(repoId, data),
    onSuccess: () => {
      message.success(i18n.t('repo:feedback.repoSaved'));
      releaseGuard();
      setEditingRepo(false);
      queryClient.invalidateQueries({ queryKey: ['repo', repoId] });
      queryClient.invalidateQueries({ queryKey: ['repos'] });
    },
    onError: (e: Error) => message.error(e.message || i18n.t('repo:errors.save')),
  });

  const updateConclusionMut = useMutation({
    mutationFn: (data: Parameters<typeof updateConclusion>[1]) => updateConclusion(repoId, data),
    onSuccess: () => {
      message.success(i18n.t('repo:feedback.conclusionSaved'));
      setEditingConclusion(false);
      queryClient.invalidateQueries({ queryKey: ['repo-conclusion', repoId] });
    },
    onError: (e: Error) => message.error(e.message || i18n.t('repo:errors.save')),
  });

  const createRelationMut = useMutation({
    mutationFn: (data: CreateRelationRequest) => createRelation(data),
    onSuccess: () => {
      message.success(i18n.t('repo:feedback.relationCreated'));
      setAddRelationOpen(false);
      setRelationChanged(false);
      relationForm.resetFields();
      queryClient.invalidateQueries({ queryKey: ['repo-relations'] });
    },
    onError: (e: Error) => message.error(e.message || i18n.t('repo:errors.create')),
  });

  const deleteRelationMut = useMutation({
    mutationFn: deleteRelation,
    onSuccess: () => {
      message.success(i18n.t('repo:feedback.relationDeleted'));
      setPendingRelationDeleteId(null);
      queryClient.invalidateQueries({ queryKey: ['repo-relations'] });
    },
  });

  const deleteRepoMut = useMutation({
    mutationFn: () => deleteRepo(repoId),
    onSuccess: () => {
      message.success(i18n.t('repo:feedback.deleted'));
      setDeleteRepoOpen(false);
      queryClient.invalidateQueries({ queryKey: ['repos'] });
      queryClient.invalidateQueries({ queryKey: ['repo-relations'] });
      navigate('/repos');
    },
    onError: (e: Error) => {
      setDeleteRepoOpen(false);
      message.error(e.message || i18n.t('repo:errors.deleteRepo'));
    },
  });

  const formReady = hasValidRepoId && !isLoading && !isError && Boolean(repo);
  useLocalizedValidation(repoForm, formReady && editingRepo);
  useLocalizedValidation(conclusionForm, REPO_SCAN_ENABLED && formReady && editingConclusion);
  useLocalizedValidation(relationForm, formReady && addRelationOpen);

  if (!hasValidRepoId) return (
    <Result status="404" title={t('errors.invalidId')} extra={<Button onClick={() => navigate(-1)}>{t('actions.back')}</Button>} />
  );
  if (isLoading) return <Spin size="large" style={{ display: 'block', margin: '100px auto' }} />;
  // 后台刷新失败时保留已加载数据，只有从未加载成功才整页报错（502 不抹数据）。
  if (isError && !repo) return (
    <Result status="error" title={t('errors.load')} subTitle={error?.message || t('errors.retry')}
      extra={<Button onClick={() => navigate(-1)}>{t('actions.back')}</Button>} />
  );
  if (!repo) return null;

  const repoNameMap = new Map(allRepos.map(r => [String(r.id), r.name]));

  const relationHintOf = (value: string, source: string, target: string) => {
    const key = relationHintKey(value);
    return key ? t(key, { source, target }) : '';
  };
  const relationTargetName = allRepos.find(r => String(r.id) === String(relationTargetValue))?.name;
  const relationHintVars = relationTargetName
    ? { source: repo.name, target: relationTargetName }
    : { source: t('fields.source'), target: t('fields.target') };

  const handleSaveConclusion = async () => {
    await runWithAccess('READ_WRITE', t('actions.saveConclusion'), async () => {
      const values = await conclusionForm.validateFields();
      updateConclusionMut.mutate(values);
    });
  };

  const handleStartRepoEdit = () => {
    runWithAccess('READ_WRITE', t('actions.editRepo'), () => {
      if (!isMobile) setActiveTab('info');
      setRepoChanged(false);
      repoForm.setFieldsValue({
        name: repo?.name || '',
        url: repo?.url || '',
        defaultBranch: repo?.defaultBranch || '',
        description: repo?.description || '',
      });
      repoForm.setFieldValue('accessToken', undefined);
      setTokenAction('keep');
      setEditingRepo(true);
    });
  };

  const cancelRepo = () => {
    if (updateRepoMut.isPending) return;
    const close = () => {
      repoForm.resetFields();
      setTokenAction('keep');
      releaseGuard();
      setEditingRepo(false);
    };
    if (dirtyRepo) confirmDiscard(close);
    else close();
  };

  const cancelRelation = () => {
    if (createRelationMut.isPending) return;
    const close = () => {
      if (isMobile) {
        relationForm.resetFields();
        setRelationChanged(false);
      }
      setAddRelationOpen(false);
    };
    if (dirtyRelation) confirmDiscard(close);
    else close();
  };

  const handleSaveRepo = async () => {
    await runWithAccess('READ_WRITE', t('actions.saveRepo'), async () => {
      // 校验失败时 antd 已在表单项下方展示错误信息，这里吞掉拒绝避免未处理 Promise。
      const values = await repoForm.validateFields().catch(() => null);
      if (!values) {
        return;
      }
      updateRepoMut.mutate({
        name: values.name.trim(),
        url: values.url.trim(),
        defaultBranch: values.defaultBranch?.trim() ? values.defaultBranch.trim() : null,
        description: values.description?.trim() ? values.description.trim() : null,
        ...(tokenAction === 'clear' ? { accessToken: null } : values.accessToken ? { accessToken: values.accessToken } : {}),
      });
    });
  };

  const handleStartEdit = () => {
    runWithAccess('READ_WRITE', t('actions.editConclusion'), () => {
      conclusionForm.setFieldsValue({
        purpose: conclusion?.purpose || '',
        keyBusiness: conclusion?.keyBusiness || '',
        upstreams: conclusion?.upstreams || '',
        downstreams: conclusion?.downstreams || '',
        summaryMd: conclusion?.summaryMd || '',
      });
      setEditingConclusion(true);
    });
  };

  const handleAddRelation = async () => {
    await runWithAccess('READ_WRITE', t('actions.addRepoRelation'), async () => {
      const values = await relationForm.validateFields().catch(() => null);
      if (values) createRelationMut.mutate({ ...values, fromRepoId: repo.id });
    });
  };

  const openAiScan = () => {
    runWithAccess('READ_WRITE', t('actions.startScan'), () => setAiScanOpen(true));
  };

  const relationColumns: ColumnsType<RepoRelation> = [
    {
      title: t('fields.peer'), key: 'peer', width: 280, ellipsis: { showTitle: false },
      render: (_: unknown, r: RepoRelation) => {
        const fromRepoId = String(r.fromRepoId);
        const toRepoId = String(r.toRepoId);
        const peerId = fromRepoId === repoId ? toRepoId : fromRepoId;
        const direction = fromRepoId === repoId ? '→' : '←';
        const peerName = repoNameMap.get(peerId) || `#${peerId}`;
        return (
          <EllipsisText tooltip={peerName}>
            <span style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
              <span style={{ fontWeight: 600, color: 'var(--aw-primary)' }}>{direction}</span>
              <Link to={`/repos/${peerId}`}>{peerName}</Link>
            </span>
          </EllipsisText>
        );
      },
    },
    {
      // 固定 150px 容纳「客户端-服务端」等最长标签；再短会挤成省略号
      title: t('fields.relationType'), align: 'center', dataIndex: 'relationType', width: 150, ellipsis: { showTitle: false },
      render: (value: string) => {
        const label = RELATION_TYPES.find(rt => rt.value === value)?.label || value;
        const tone = RELATION_TAG_COLORS[value];
        return (
          <EllipsisText tooltip={label}>
            <StatusTag label={label} colorKey="gray" style={tone ? { background: tone.bg, color: tone.fg } : undefined} />
          </EllipsisText>
        );
      },
    },
    {
      title: t('fields.description'), dataIndex: 'description', align: 'left', ellipsis: { showTitle: false },
      render: (v: string | null) => (v ? <EllipsisText>{v}</EllipsisText> : MISSING),
    },
    {
      title: t('fields.actions'), align: 'center', width: 72,
      render: (_: unknown, r: RepoRelation) => (
        <Popconfirm
          title={t('confirm.deleteRelation')}
          open={pendingRelationDeleteId === r.id}
          onOpenChange={(open) => {
            if (!open) setPendingRelationDeleteId(null);
          }}
          onConfirm={() => runWithAccess(
            'READ_WRITE',
            t('actions.deleteRepoRelation'),
            () => deleteRelationMut.mutate(r.id),
          )}
        >
          <Button
            type="text"
            size="small"
            className="aw-op-btn aw-op-btn--del"
            aria-label={t('actions.deleteRepoRelation')}
            title={t('actions.deleteRepoRelation')}
            icon={<AwStrokeIcon name="trash" />}
            onClick={() => runWithAccess(
              'READ_WRITE',
              t('actions.deleteRepoRelation'),
              () => setPendingRelationDeleteId(r.id),
            )}
          />
        </Popconfirm>
      ),
    },
  ];

  const addRelationButton = (
    <Button size={isMobile ? 'middle' : 'small'} type={isMobile ? 'primary' : 'default'}
      icon={<AwStrokeIcon name="plus" />}
      onClick={() => runWithAccess('READ_WRITE', t('actions.addRepoRelation'), () => setAddRelationOpen(true))}>
      {t('actions.addRelation')}
    </Button>
  );

  const tabItems = [
    {
      key: 'info',
      label: t('tabs.info'),
      children: editingRepo ? (
        <Form form={repoForm} layout="vertical" className="aw-repo-form" onValuesChange={() => setRepoChanged(true)} disabled={updateRepoMut.isPending}>
          <Form.Item label={t('fields.repoName')} name="name"
            rules={[
              { required: true, message: t('validation.nameRequired') },
              {
                validator: (_, value) => (
                  isValidRepoName(value)
                    ? Promise.resolve()
                    : Promise.reject(new Error(repoNameInvalidMessage()))
                ),
              },
            ]}>
            {isMobile ? <Input.TextArea autoSize={{ maxRows: 6 }} placeholder={t('fields.repoName')} /> : <Input placeholder={t('fields.repoName')} />}
          </Form.Item>
          <Form.Item label={t('fields.url')} name="url" dependencies={['accessToken']}
            rules={[{ required: true, message: t('validation.urlRequired') },
              ({ getFieldValue }) => ({ validator: (_, value) => (
                tokenAction === 'clear' || (!repo.hasAccessToken && !getFieldValue('accessToken')) || /^https:\/\//i.test(value?.trim() || '')
                  ? Promise.resolve() : Promise.reject(new Error(t('token.httpsRequired')))
              ) }),
            ]}>
            <Input placeholder={t('placeholders.repoUrl')} />
          </Form.Item>
          <Form.Item label={t('fields.branch')} name="defaultBranch">
            <Input placeholder={t('placeholders.clearBranch')} allowClear={{ clearIcon: <CloseCircleFilled aria-label={t('actions.clearBranch')} /> }} />
          </Form.Item>
          <Form.Item label={t('token.label')} extra={t('token.help')}>
            {!repo.hasAccessToken || replacingToken ? (
              <>
                <Form.Item name="accessToken" noStyle preserve={false}
                  rules={[{ validator: (_, value) => (isValidRepoAccessToken(value))
                    ? Promise.resolve() : Promise.reject(new Error(t('token.invalid'))) }]}>
                  <Input.Password autoComplete="new-password" aria-label={t('token.label')}
                    placeholder={t(repo.hasAccessToken ? 'token.replacementPlaceholder' : 'token.placeholder')} />
                </Form.Item>
                {repo.hasAccessToken && <Button type="link" onClick={() => { repoForm.setFieldValue('accessToken', undefined); setTokenAction('keep'); }}>{t('token.cancelReplacement')}</Button>}
              </>
            ) : clearingToken ? (
              <Space wrap><Tag color="warning">{t('token.pendingClear')}</Tag><span>{t('token.clearHelp')}</span>
                <Button type="link" onClick={() => setTokenAction('keep')}>{t('token.undo')}</Button></Space>
            ) : (
              <Space wrap><Tag color="success">{t('token.configured')}</Tag>
                {repo.accessTokenUpdatedAt && <span>{t('token.updated', { time: formatDateTime(repo.accessTokenUpdatedAt) })}</span>}
                <Button type="link" onClick={() => setTokenAction('replace')}>{t('token.replace')}</Button>
                <Button type="link" danger onClick={() => setTokenAction('clear')}>{t('token.clear')}</Button>
              </Space>
            )}
          </Form.Item>
          <Form.Item label={t('fields.description')} name="description">
            <TextArea rows={3} placeholder={t('placeholders.clearDescription')} allowClear={{ clearIcon: <CloseCircleFilled aria-label={t('actions.clearDescription')} /> }} />
          </Form.Item>
          {mobileEditor ? <>
            <DetailHeaderOverride title={t('actions.editRepo')} backLabel={t('actions.cancel')} onBack={cancelRepo} />
            <DetailTopAction>
              <Button type="primary" onClick={handleSaveRepo} loading={updateRepoMut.isPending}>{t('actions.save')}</Button>
            </DetailTopAction>
          </> : <Space>
            <Button type="primary" icon={<AwStrokeIcon name="check" />} onClick={handleSaveRepo}
              loading={updateRepoMut.isPending}>{t('actions.save')}</Button>
            <Button onClick={cancelRepo}>{t('actions.cancel')}</Button>
          </Space>}
        </Form>
      ) : (
        <div className="aw-repo-meta">
          {!isMobile && <div className="aw-repo-meta-item">
            <div className="aw-repo-meta-label">{t('fields.repoName')}</div>
            <div className="aw-repo-meta-value">{repo.name}</div>
          </div>}
          <div className="aw-repo-meta-item">
            <div className="aw-repo-meta-label">{t('fields.branch')}</div>
            <div className="aw-repo-meta-value aw-repo-meta-value--mono">{repo.defaultBranch || MISSING}</div>
          </div>
          <div className="aw-repo-meta-item">
            <div className="aw-repo-meta-label">{t('fields.id')}</div>
            <div className="aw-repo-meta-value aw-repo-meta-value--mono">{repo.id}</div>
          </div>
          <div className="aw-repo-meta-item">
            <div className="aw-repo-meta-label">{t('fields.created')}</div>
            <div className="aw-repo-meta-value">{formatDateTime(repo.gmtCreate)}</div>
          </div>
          {REPO_SCAN_ENABLED && (
            <div className="aw-repo-meta-item">
              <div className="aw-repo-meta-label">{t('scan.status')}</div>
              <div className="aw-repo-meta-value">
                {conclusion
                  ? <StatusTag dot label={t('scan.complete')} colorKey="green" />
                  : <StatusTag label={t('scan.notScanned')} colorKey="gray" />}
              </div>
            </div>
          )}
          {REPO_SCAN_ENABLED && conclusion && (
            <div className="aw-repo-meta-item">
              <div className="aw-repo-meta-label">{t('scan.lastTime')}</div>
              <div className="aw-repo-meta-value">{formatDateTime(conclusion.gmtCreate)}</div>
            </div>
          )}
          <div className="aw-repo-meta-item aw-repo-meta-item--wide">
            <div className="aw-repo-meta-label">{t('token.detailLabel')}</div>
            <div className="aw-repo-meta-value">
              <Space wrap>
                <StatusTag label={t(repo.hasAccessToken ? 'token.configured' : 'token.notConfigured')} colorKey={repo.hasAccessToken ? 'green' : 'gray'} />
                {repo.hasAccessToken && repo.accessTokenUpdatedAt ? t('token.updated', { time: formatDateTime(repo.accessTokenUpdatedAt) }) : !repo.hasAccessToken ? t('token.publicOnly') : null}
                <Button type="link" size="small" onClick={() => runWithAccess(
                  'READ_WRITE', t(repo.hasAccessToken ? 'token.manageAction' : 'token.configureAction'),
                  () => setTokenModalOpen(true),
                )}>{t(repo.hasAccessToken ? 'token.manageAction' : 'token.configureAction')}</Button>
              </Space>
            </div>
          </div>
          <div className="aw-repo-meta-item aw-repo-meta-item--wide">
            <div className="aw-repo-meta-label">{t('fields.url')}</div>
            <div className="aw-repo-meta-value aw-repo-meta-value--mono aw-repo-meta-value--url">{repo.url}</div>
          </div>
          <div className="aw-repo-meta-item aw-repo-meta-item--wide">
            <div className="aw-repo-meta-label">{t('fields.description')}</div>
            <div className="aw-repo-meta-value">{repo.description || MISSING}</div>
          </div>
        </div>
      ),
    },
    ...(REPO_SCAN_ENABLED ? [{
      key: 'conclusion',
      label: t('tabs.conclusion'),
      children: editingConclusion ? (
        <Form form={conclusionForm} layout="vertical">
          <Form.Item label={t('scan.purpose')} name="purpose">
            <Input placeholder={t('scan.purposePlaceholder')} />
          </Form.Item>
          <Form.Item label={t('scan.business')} name="keyBusiness">
            <Input placeholder={t('scan.businessPlaceholder')} />
          </Form.Item>
          <Form.Item label={t('scan.upstreams')} name="upstreams">
            <TextArea rows={2} placeholder={t('scan.upstreamsPlaceholder')} />
          </Form.Item>
          <Form.Item label={t('scan.downstreams')} name="downstreams">
            <TextArea rows={2} placeholder={t('scan.downstreamsPlaceholder')} />
          </Form.Item>
          <Form.Item label={t('scan.markdown')} name="summaryMd">
            <TextArea rows={8} placeholder={t('scan.summaryPlaceholder')} />
          </Form.Item>
          <Space>
            <Button type="primary" icon={<AwStrokeIcon name="check" />} onClick={handleSaveConclusion}
              loading={updateConclusionMut.isPending}>{t('actions.save')}</Button>
            <Button onClick={() => setEditingConclusion(false)}>{t('actions.cancel')}</Button>
          </Space>
        </Form>
      ) : (
        <div>
          {conclusion ? (
            <>
              <Descriptions column={2} style={{ marginBottom: 16 }}>
                <Descriptions.Item label={t('scan.purpose')}>{conclusion.purpose || '-'}</Descriptions.Item>
                <Descriptions.Item label={t('scan.business')}>{conclusion.keyBusiness || '-'}</Descriptions.Item>
                <Descriptions.Item label={t('scan.upstreams')}>{conclusion.upstreams || '-'}</Descriptions.Item>
                <Descriptions.Item label={t('scan.downstreams')}>{conclusion.downstreams || '-'}</Descriptions.Item>
              </Descriptions>
              {conclusion.summaryMd && (
                <Card size="small" title={t('scan.summary')}>
                  <MarkdownView content={conclusion.summaryMd} />
                </Card>
              )}
            </>
          ) : (
            <Result status="info" title={t('scan.empty')} subTitle={t('scan.emptyHint')} />
          )}
          <Button icon={<AwStrokeIcon name="edit" />} onClick={handleStartEdit} style={{ marginTop: 16 }}>
            {t('actions.editConclusionButton')}
          </Button>
        </div>
      ),
    }] : []),
    {
      key: 'relations',
      label: t('tabs.relations'),
      children: (
        <div>
          {!isMobile && <div style={{ marginBottom: 12, textAlign: 'right' }}>{addRelationButton}</div>}
          <Table rowKey="id" columns={relationColumns} dataSource={repoRelations} pagination={false} size="small" scroll={{ x: 760 }} />
        </div>
      ),
    },
  ];

  return (
    <div className="aw-repo-detail">
      {tokenModalOpen && <RepoAccessTokenModal repo={repo} onClose={() => setTokenModalOpen(false)} />}

      {!mobileEditor && <div className="aw-repo-head">
        <div className="aw-detail-title" style={{ gap: 10 }}>
          <PageBackButton to="/repos" label={t('actions.backList')} />
          <span className="aw-repo-title">{repo.name}</span>
        </div>
        <Space wrap>
          {REPO_SCAN_ENABLED && (
            <Button size="small" icon={<ScanOutlined aria-hidden="true" />} onClick={openAiScan}>
              {t('actions.scan')}
            </Button>
          )}
          {!editingRepo && <DetailDock>
            <Button size={isMobile ? 'middle' : 'small'} icon={<AwStrokeIcon name="edit" />} onClick={handleStartRepoEdit}>
              {t('actions.edit')}
            </Button>
            {isMobile && (activeTab === relationsTab ? addRelationButton :
              <Button type="primary" onClick={() => setActiveTab(relationsTab)}>{t('actions.viewRelations')}</Button>)}
          </DetailDock>}
          <DetailTopAction>
            <Popconfirm
              title={t('confirm.deleteRepo', { name: repo.name })}
              description={t('confirm.deleteHint')}
              open={deleteRepoOpen}
              onOpenChange={(open) => setDeleteRepoOpen(open)}
              onConfirm={() => runWithAccess(
                'READ_WRITE',
                t('actions.deleteRepo'),
                () => deleteRepoMut.mutate(),
              )}
              okText={t('actions.delete')}
              okButtonProps={{ danger: true, loading: deleteRepoMut.isPending }}
              cancelText={t('actions.cancel')}
            >
              <Button
                size="small"
                danger
                type={isMobile ? 'text' : 'default'}
                aria-label={t('actions.delete')}
                icon={<AwStrokeIcon name="trash" />}
                onClick={() => runWithAccess(
                  'READ_WRITE',
                  t('actions.deleteRepo'),
                  () => setDeleteRepoOpen(true),
                )}
              >
                {!isMobile && t('actions.delete')}
              </Button>
            </Popconfirm>
          </DetailTopAction>
        </Space>
      </div>}

      <Tabs className="aw-repo-tabs" activeKey={mobileEditor ? 'info' : activeTab} onChange={setActiveTab}
        renderTabBar={mobileEditor ? () => <></> : undefined} items={tabItems} />

      <Modal className="aw-mobile-edit-modal" title={t('actions.addRepoRelation')} open={addRelationOpen}
        onOk={handleAddRelation} onCancel={cancelRelation}
        confirmLoading={createRelationMut.isPending}>
        <Form form={relationForm} layout="vertical" onValuesChange={() => setRelationChanged(true)} disabled={createRelationMut.isPending}>
          <Form.Item label={t('fields.source')}>
            <Input value={repo.name} disabled />
          </Form.Item>
          <Form.Item label={t('fields.target')} name="toRepoId" rules={[{ required: true, message: t('validation.targetRequired') }]}>
            <Select placeholder={t('placeholders.target')} showSearch optionFilterProp="label"
              options={allRepos.filter(r => String(r.id) !== repoId).map(r => ({ value: r.id, label: r.name }))}
            />
          </Form.Item>
          <Form.Item
            label={t('fields.relationType')}
            name="relationType"
            rules={[{ required: true, message: t('validation.typeRequired') }]}
            extra={(
              <span data-testid="relation-direction-hint">
                {relationTypeValue
                  ? relationHintOf(relationTypeValue, relationHintVars.source, relationHintVars.target)
                  : t('relation.directionPrompt')}
              </span>
            )}
          >
            <Select
              placeholder={t('placeholders.type')}
              options={RELATION_TYPES.map(type => ({ value: type.value, label: type.label, title: type.label }))}
              optionRender={(option) => (
                <div style={{ display: 'flex', flexDirection: 'column', lineHeight: 'var(--aw-lh-table)', padding: '2px 0' }}>
                  <span>{option.data.label as string}</span>
                  <span style={{ fontSize: 'var(--aw-fs-table)', color: 'var(--aw-text-3)' }}>
                    {relationHintOf(option.data.value as string, t('fields.source'), t('fields.target'))}
                  </span>
                </div>
              )}
            />
          </Form.Item>
          <Form.Item label={t('fields.description')} name="description">
            <Input placeholder={t('placeholders.description')} />
          </Form.Item>
        </Form>
      </Modal>

      <Drawer
        title={t('scan.drawer')}
        width={880}
        open={aiScanOpen}
        onClose={() => setAiScanOpen(false)}
        destroyOnClose
      >
        <AiSessionPanel
          scene="REPO_SCAN"
          bizRefType="REPO"
          bizRefId={repoId}
          autoStartInput={`请扫描仓库 ${repo.name}，仓库地址：${repo.url}，默认分支：${repo.defaultBranch || '未配置'}。请分析其作用、关键业务、上下游关系，并输出结构化 JSON。`}
          onConfirm={() => {
            queryClient.invalidateQueries({ queryKey: ['repo', repoId] });
            queryClient.invalidateQueries({ queryKey: ['repo-conclusion', repoId] });
            setAiScanOpen(false);
            message.success(i18n.t('repo:feedback.scanConfirmed'));
          }}
        />
      </Drawer>
    </div>
  );
}
