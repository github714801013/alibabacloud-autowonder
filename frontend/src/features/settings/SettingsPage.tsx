import { useDisplayMode } from '@/shared/layout/DisplayModeProvider';
import { useConfirmDiscard } from '@/shared/ui/MobileDetail';
import { useSearchParams } from 'react-router-dom';
import { MobileSettingsSections } from './MobileSettingsSections';
import { useTranslation } from 'react-i18next';
import type { ParseKeys } from 'i18next';
import { i18n } from '@/shared/i18n';
import { formatNumber } from '@/shared/i18n/format';
import { PageHeading } from '@/shared/ui/PageHeading';
import { createContext, useContext, useEffect, useMemo, useRef, type ReactNode } from 'react';
import { Card, Tabs, Form, Input, InputNumber, Button, Spin, message, Row, Col, Statistic, Switch, Space } from 'antd';
import { Table } from '@/shared/theme/ThemedTable';
import { EyeInvisibleOutlined } from '@ant-design/icons';
import { AwStrokeIcon } from '@/shared/ui/AwStrokeIcon';
import type { ColumnsType } from 'antd/es/table';
import type { FormInstance } from 'antd/es/form';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import {
  getAiQuota,
  listAiUsage,
  listNotifyPrefs,
  listSettingsByGroup,
  updateAiQuota,
  updateNotifyPrefs,
  updateSettings,
} from './api';
import type { AiUsageVO, SettingItem, SettingVO, UpdateQuotaRequest } from './api';
import { AiCollaborationDefaultsPage } from './AiCollaborationDefaultsPage';
import { getPlatformImChannels, PLATFORM_IM_CHANNELS_QUERY_KEY, selectedImProvider } from '@/features/platform/brandingApi';
import { Alert } from 'antd';
import { useAccessCommand } from '@/shared/auth/useAccessCommand';
import { useAuthStore } from '@/shared/auth/store';


type SettingSchema = {
  key: string;
  labelKey: ParseKeys<'settings'>;
  hintKey?: ParseKeys<'settings'>;
  secret?: boolean;
  placeholderKey?: ParseKeys<'settings'>;
};

const AI_SETTINGS: SettingSchema[] = [
  { key: 'default_model', labelKey: 'defaultModel', hintKey: 'defaultModelHint' },
  { key: 'request_timeout_seconds', labelKey: 'timeout', hintKey: 'secondsHint' },
  { key: 'api_key', labelKey: 'apiKey', hintKey: 'secretHint', secret: true, placeholderKey: 'replaceSecret' },
];

const NOTIFY_SETTINGS: SettingSchema[] = [
  { key: 'dingtalk_enabled', labelKey: 'enableDingTalk', hintKey: 'booleanHint' },
];

const SYSTEM_SETTINGS: SettingSchema[] = [
  { key: 'default_sdlc_id', labelKey: 'defaultSdlc', hintKey: 'defaultSdlcHint' },
  { key: 'default_status_template_id', labelKey: 'defaultTemplate', hintKey: 'defaultTemplateHint' },
  { key: 'artifact_bucket', labelKey: 'bucket', hintKey: 'bucketHint' },
  { key: 'upload_max_size_mb', labelKey: 'uploadLimit', hintKey: 'mbHint' },
];

const NOTIFY_TYPES = [
  { type: 'WORKITEM_ASSIGNED', labelKey: 'assigned' },
  { type: 'COMMENT_MENTION', labelKey: 'commentMention' },
  { type: 'WORKITEM_INPUT_REQUIRED', labelKey: 'inputRequired' },
  { type: 'WORKITEM_CLARIFICATION_REPLY', labelKey: 'clarificationReply' },
  { type: 'WORKITEM_APPROVAL_REQUIRED', labelKey: 'approvalRequired' },
  { type: 'DELIVERY_BLOCKED', labelKey: 'deliveryBlocked' },
  { type: 'AI_SESSION_DONE', labelKey: 'aiDone' },
  { type: 'REVIEW_REQUIRED', labelKey: 'reviewRequired' },
  { type: 'CONVERSATION_DISPATCH_FAILED', labelKey: 'conversationDispatchFailed' },
] as const;

function settingsToInitialValues(schema: SettingSchema[], settings: SettingVO[]) {
  const values = new Map(settings.map((item) => [item.key, item.valueJson]));
  return Object.fromEntries(schema.map((item) => [item.key, values.get(item.key) ?? '']));
}

function buildSettingItems(schema: SettingSchema[], values: Record<string, string | undefined>): SettingItem[] {
  return schema.flatMap((item) => {
    const value = values[item.key] ?? '';
    if (item.secret && (!value || /^\*+$/.test(value))) {
      return [];
    }
    return [{ key: item.key, valueJson: value, secret: Boolean(item.secret) }];
  });
}

function SettingFields({ schema }: { schema: SettingSchema[] }) {
  const { t } = useTranslation('settings');
  return (
    <>
      {schema.map((item) => (
        <Form.Item key={item.key} label={t(item.labelKey)} name={item.key} extra={item.hintKey ? t(item.hintKey) : undefined}>
          {item.secret ? <Input.Password placeholder={item.placeholderKey ? t(item.placeholderKey) : undefined} iconRender={(visible) => <Button type="text" htmlType="button" aria-label={visible ? t('hideSecret') : t('showSecret')} icon={visible ? <AwStrokeIcon name="eye" /> : <EyeInvisibleOutlined aria-hidden="true" />} />} /> : <Input />}
        </Form.Item>
      ))}
    </>
  );
}

function useSettingsGroup(
  group: string,
  form: FormInstance<Record<string, string>>,
  schema: SettingSchema[],
  enabled = true,
) {
  const query = useQuery({
    queryKey: ['settings', group],
    queryFn: () => listSettingsByGroup(group),
    // 二次开发：通知配置已对普通成员开放，非管理员不请求 ADMIN 级的 /api/settings 接口，避免整页加载失败；上游同步时保留。
    enabled,
  });

  useEffect(() => {
    if (query.data) {
      form.setFieldsValue(settingsToInitialValues(schema, query.data));
    }
  }, [form, query.data, schema]);

  return query;
}

const MobileEditor = createContext<{ cancel: () => void; saved: () => void } | null>(null);

function EditorLayout({ children }: { children: ReactNode }) {
  const editor = useContext(MobileEditor);
  return editor ? <div className="aw-settings-editor">{children}</div>
    : <Space direction="vertical" size="middle" style={{ width: '100%' }}>{children}</Space>;
}

function SaveActions({ children }: { children: ReactNode }) {
  const editor = useContext(MobileEditor);
  const { t } = useTranslation('settings');
  if (!editor) return <>{children}</>;
  return <div className="aw-settings-actions">
    <Button onClick={editor.cancel}>{t('cancel')}</Button>
    {children}
  </div>;
}

function AiSettingsTab() {
  const { isMobile } = useDisplayMode();
  const { t } = useTranslation('settings');
  const editor = useContext(MobileEditor);
  const queryClient = useQueryClient();
  const runAccessCommand = useAccessCommand();
  const [quotaForm] = Form.useForm<UpdateQuotaRequest>();
  const [settingsForm] = Form.useForm<Record<string, string>>();

  const quotaQuery = useQuery({ queryKey: ['ai-quota'], queryFn: getAiQuota });
  const usageQuery = useQuery({ queryKey: ['ai-usage'], queryFn: listAiUsage });
  const settingsQuery = useSettingsGroup('AI', settingsForm, AI_SETTINGS);

  useEffect(() => {
    if (quotaQuery.data) {
      quotaForm.setFieldsValue({
        maxCalls: quotaQuery.data.maxCalls,
        maxTokens: quotaQuery.data.maxTokens,
        concurrencyLimit: quotaQuery.data.concurrencyLimit,
      });
    }
  }, [quotaForm, quotaQuery.data]);

  const saveMut = useMutation({
    mutationFn: async () => {
      const quotaValues = await quotaForm.validateFields();
      const settingValues = settingsForm.getFieldsValue();
      await Promise.all([
        updateAiQuota({
          maxCalls: quotaValues.maxCalls ?? null,
          maxTokens: quotaValues.maxTokens ?? null,
          concurrencyLimit: quotaValues.concurrencyLimit ?? null,
        }),
        updateSettings('AI', buildSettingItems(AI_SETTINGS, settingValues)),
      ]);
    },
    onSuccess: () => {
      editor?.saved();
      message.success(i18n.t('settings:aiSaved'));
      queryClient.invalidateQueries({ queryKey: ['ai-quota'] });
      queryClient.invalidateQueries({ queryKey: ['settings', 'AI'] });
    },
  });

  if (quotaQuery.isLoading || usageQuery.isLoading || settingsQuery.isLoading) {
    return <Spin />;
  }

  const usage = usageQuery.data ?? [];
  const totalCalls = usage.reduce((sum, item) => sum + item.callCount, 0);
  const totalTokens = usage.reduce((sum, item) => sum + item.inputTokens + item.outputTokens, 0);

  const usageColumns: ColumnsType<AiUsageVO> = [
    { title: t('scene'), dataIndex: 'scene' },
    { title: t('callCount'), align: 'center', dataIndex: 'callCount', render: (value: number) => formatNumber(value) },
    { title: t('inputTokens'), align: 'center', dataIndex: 'inputTokens', render: (value: number) => formatNumber(value) },
    { title: t('outputTokens'), align: 'center', dataIndex: 'outputTokens', render: (value: number) => formatNumber(value) },
  ];

  return (
    <EditorLayout>
      {isMobile ? <Card size="small">
        <div className="aw-settings-metrics"><span>{t('monthCalls')}</span><strong>{formatNumber(totalCalls)}</strong></div>
        <div className="aw-settings-metrics"><span>{t('tokenUsage')}</span><strong>{formatNumber(totalTokens)}</strong></div>
        <div className="aw-settings-metrics"><span>{t('activeScenes')}</span><strong>{formatNumber(usage.length)}</strong></div>
      </Card> : <Row gutter={16}>
        <Col xs={24} md={8}><Card size="small"><Statistic title={t('monthCalls')} value={totalCalls} formatter={() => formatNumber(totalCalls)} /></Card></Col>
        <Col xs={24} md={8}><Card size="small"><Statistic title={t('tokenUsage')} value={totalTokens} formatter={() => formatNumber(totalTokens)} /></Card></Col>
        <Col xs={24} md={8}><Card size="small"><Statistic title={t('activeScenes')} value={usage.length} formatter={() => formatNumber(usage.length)} /></Card></Col>
      </Row>}

      <Row gutter={16}>
        <Col xs={24} lg={12}>
          <Card title={t('aiQuota')} size="small">
            <Form form={quotaForm} layout="vertical">
              {/* ponytail: upstream steppers hardcode English aria labels; restore pointer controls when the public API supports localized parent names. */}
              <Form.Item label={t('monthlyCalls')} name="maxCalls">
                <InputNumber controls={false} min={0} style={{ width: '100%' }} />
              </Form.Item>
              <Form.Item label={t('monthlyTokens')} name="maxTokens">
                <InputNumber controls={false} min={0} style={{ width: '100%' }} />
              </Form.Item>
              <Form.Item label={t('concurrency')} name="concurrencyLimit">
                <InputNumber controls={false} min={0} style={{ width: '100%' }} />
              </Form.Item>
            </Form>
          </Card>
        </Col>
        <Col xs={24} lg={12}>
          <Card title={t('modelDefaults')} size="small">
            <Form form={settingsForm} layout="vertical">
              <SettingFields schema={AI_SETTINGS} />
            </Form>
          </Card>
        </Col>
      </Row>

      <Card title={t('sceneUsage')} size="small">
        <Table rowKey={(row) => row.scene} columns={usageColumns} dataSource={usage} pagination={false} size="small" />
      </Card>

      <SaveActions><Button type="primary" icon={<AwStrokeIcon name="check" />} aria-label={t('saveAi')} loading={saveMut.isPending} onClick={() =>
        runAccessCommand('ADMIN', t('saveAi'), () => saveMut.mutate())
      }>
        {t('saveAi')}
      </Button></SaveActions>
    </EditorLayout>
  );
}

function NotifySettingsTab() {
  const { isMobile } = useDisplayMode();
  const { t } = useTranslation('settings');
  const editor = useContext(MobileEditor);
  const queryClient = useQueryClient();
  const runAccessCommand = useAccessCommand();
  // 二次开发：个人通知偏好对所有空间成员开放（含只读），平台「通知渠道」配置仍仅管理员可操作；上游同步时保留。
  const isAdmin = useAuthStore((state) => state.accessLevel) === 'ADMIN';
  const [prefForm] = Form.useForm<Record<string, boolean>>();
  const [settingsForm] = Form.useForm<Record<string, string>>();

  const channelQuery = useQuery({ queryKey: PLATFORM_IM_CHANNELS_QUERY_KEY, queryFn: getPlatformImChannels });
  const provider = selectedImProvider(channelQuery.data ?? []);
  const providerKey = provider === 'FEISHU' ? 'feishu' : provider === 'WECOM' ? 'wecom' : 'dingtalk';
  const providerLabel = provider === 'FEISHU' ? t('feishu') : provider === 'WECOM' ? t('wecom') : t('dingtalk');
  const notifySettings = useMemo(() => NOTIFY_SETTINGS.map((item) => ({
    ...item,
    key: `${providerKey}_enabled`,
    labelKey: providerKey === 'feishu' ? 'enableFeishu' as const
      : providerKey === 'wecom' ? 'enableWeCom' as const : item.labelKey,
  })), [providerKey]);
  const prefsQuery = useQuery({ queryKey: ['notify-prefs'], queryFn: listNotifyPrefs });
  const settingsQuery = useSettingsGroup('NOTIFY', settingsForm, notifySettings, isAdmin);

  useEffect(() => {
    const prefs = prefsQuery.data ?? [];
    const byType = new Map(prefs.map((item) => [item.type, item]));
    const values = Object.fromEntries(NOTIFY_TYPES.flatMap(({ type }) => {
      const pref = byType.get(type);
      const providerPref = pref?.[providerKey] ?? false;
      return [
        [`${type}.inApp`, pref?.inApp ?? true],
        [`${type}.${providerKey}`, providerPref],
      ];
    }));
    prefForm.setFieldsValue(values);
  }, [prefForm, prefsQuery.data, providerKey]);

  const saveMut = useMutation({
    mutationFn: async () => {
      const prefValues = prefForm.getFieldsValue();
      const savePrefs = updateNotifyPrefs(NOTIFY_TYPES.map(({ type }) => ({
        type,
        inApp: Boolean(prefValues[`${type}.inApp`]),
        dingtalk: providerKey === 'dingtalk' && Boolean(prefValues[`${type}.dingtalk`]),
        feishu: providerKey === 'feishu' && Boolean(prefValues[`${type}.feishu`]),
        wecom: providerKey === 'wecom' && Boolean(prefValues[`${type}.wecom`]),
      })));
      // 二次开发：普通成员只保存个人偏好；平台配置接口为 ADMIN 级，仅管理员一并提交；上游同步时保留。
      if (!isAdmin) {
        await savePrefs;
        return;
      }
      const settingValues = settingsForm.getFieldsValue();
      await Promise.all([savePrefs, updateSettings('NOTIFY', buildSettingItems(notifySettings, settingValues))]);
    },
    onSuccess: () => {
      editor?.saved();
      message.success(i18n.t('settings:notifySaved'));
      queryClient.invalidateQueries({ queryKey: ['notify-prefs'] });
      queryClient.invalidateQueries({ queryKey: ['settings', 'NOTIFY'] });
    },
  });

  if (channelQuery.isLoading || prefsQuery.isLoading || (isAdmin && settingsQuery.isLoading)) {
    return <Spin />;
  }

  if (channelQuery.isError || prefsQuery.isError || (isAdmin && settingsQuery.isError)) return <Alert type="error" message={t('notifyLoadFailed')} />;

  const prefColumns: ColumnsType<{ type: string; label: string }> = [
    { title: t('eventType'), dataIndex: 'label' },
    {
      title: t('inApp'),
      align: 'center',
      render: (_, row) => (
        <Form.Item name={`${row.type}.inApp`} valuePropName="checked" noStyle>
          <Switch aria-label={t('preferenceName', { event: row.label, channel: t('inApp') })} />
        </Form.Item>
      ),
    },
  ];
  prefColumns.push({
    title: providerLabel,
    align: 'center',
    render: (_, row) => (
      <Form.Item name={`${row.type}.${providerKey}`} valuePropName="checked" noStyle>
        <Switch aria-label={t('preferenceName', { event: row.label, channel: providerLabel })} />
      </Form.Item>
    ),
  });

  const channels = [['inApp', t('inApp')], [providerKey, providerLabel]];
  return (
    <EditorLayout>
      <Row gutter={16}>
        <Col xs={24} lg={isAdmin ? 14 : 24}>
          <Card title={t('notifyPrefs')} size="small">
            <Form form={prefForm}>
              {isMobile ? NOTIFY_TYPES.map(({ type, labelKey }) => (
                <div key={type}>
                  {channels.map(([channel, label]) => {
                    const name = t('preferenceName', { event: t(labelKey), channel: label });
                    return <div className="aw-settings-metrics" key={channel}>
                      <span>{name}</span>
                      <Form.Item name={`${type}.${channel}`} valuePropName="checked" noStyle>
                        <Switch aria-label={name} />
                      </Form.Item>
                    </div>;
                  })}
                </div>
              )) : <Table rowKey="type" columns={prefColumns} dataSource={NOTIFY_TYPES.map(item => ({ ...item, label: t(item.labelKey) }))} pagination={false} size="small" />}
            </Form>
          </Card>
        </Col>
        {/* 二次开发：平台通知渠道配置仅管理员可见，普通成员只操作个人偏好；上游同步时保留。 */}
        {isAdmin && (
          <Col xs={24} lg={10}>
            <Card title={t('notifyChannel')} size="small" data-testid="notify-settings-panel">
              <Form form={settingsForm} layout="vertical">
                <Alert type="info" message={t('providerHint', { provider: providerLabel })} style={{ marginBottom: 16 }} />
                {isMobile ? <Form.Item name={notifySettings[0].key}
                  getValueProps={(value) => ({ checked: value === 'true' })}
                  getValueFromEvent={(checked: boolean) => String(checked)}
                  label={t(notifySettings[0].labelKey)}>
                  <Switch aria-label={t(notifySettings[0].labelKey)} />
                </Form.Item> : <SettingFields schema={notifySettings} />}
              </Form>
            </Card>
          </Col>
        )}
      </Row>

      <SaveActions><Button type="primary" icon={<AwStrokeIcon name="check" />} aria-label={t('saveNotify')} loading={saveMut.isPending} onClick={() =>
        isAdmin
          ? runAccessCommand('ADMIN', t('saveNotify'), () => saveMut.mutate())
          : saveMut.mutate()
      }>
        {t('saveNotify')}
      </Button></SaveActions>
    </EditorLayout>
  );
}

function SystemSettingsTab() {
  const { t } = useTranslation('settings');
  const editor = useContext(MobileEditor);
  const queryClient = useQueryClient();
  const runAccessCommand = useAccessCommand();
  const [form] = Form.useForm<Record<string, string>>();
  const settingsQuery = useSettingsGroup('SYSTEM', form, SYSTEM_SETTINGS);

  const saveMut = useMutation({
    mutationFn: () => updateSettings('SYSTEM', buildSettingItems(SYSTEM_SETTINGS, form.getFieldsValue())),
    onSuccess: () => {
      editor?.saved();
      message.success(i18n.t('settings:systemSaved'));
      queryClient.invalidateQueries({ queryKey: ['settings', 'SYSTEM'] });
    },
  });

  if (settingsQuery.isLoading) {
    return <Spin />;
  }

  return (
    <EditorLayout>
      <Card title={t('systemDefaults')} size="small">
        <Form form={form} layout="vertical">
          <SettingFields schema={SYSTEM_SETTINGS} />
        </Form>
      </Card>
      <SaveActions><Button type="primary" icon={<AwStrokeIcon name="check" />} aria-label={t('saveSystem')} loading={saveMut.isPending} onClick={() =>
        runAccessCommand('ADMIN', t('saveSystem'), () => saveMut.mutate())
      }>
        {t('saveSystem')}
      </Button></SaveActions>
    </EditorLayout>
  );
}

export function SettingsPage() {
  const { t } = useTranslation('settings');
  const { isMobile } = useDisplayMode();
  const [params, setParams] = useSearchParams();
  const dirty = useRef(false);
  const confirmDiscard = useConfirmDiscard();
  const tab = params.get('tab');
  useEffect(() => { dirty.current = false; }, [tab]);
  const cancel = () => {
    const leave = () => {
      const next = new URLSearchParams(params);
      next.delete('tab');
      setParams(next, { replace: true });
    };
    if (dirty.current) confirmDiscard(leave);
    else leave();
  };
  const sections = [
    { key: 'AI', icon: 'spark', label: t('aiTab'), description: t('mobileAI'), children: <AiSettingsTab /> },
    { key: 'NOTIFY', icon: 'bell', label: t('notifyTab'), description: t('mobileNotify'), children: <NotifySettingsTab /> },
    { key: 'SYSTEM', icon: 'sliders', label: t('systemTab'), description: t('mobileDefaults'), children: <SystemSettingsTab /> },
    { key: 'AI_DEFAULTS', icon: 'spark', label: t('aiDefaultsTab'), description: t('aiDefaultsTab'), children: <AiCollaborationDefaultsPage /> },
  ];
  if (isMobile) return <MobileEditor.Provider value={{ cancel, saved: () => { dirty.current = false; } }}>
    <Form.Provider onFormChange={() => { dirty.current = true; }}>
      <MobileSettingsSections title={t('settings')} onBack={cancel} items={sections} />
    </Form.Provider>
  </MobileEditor.Provider>;
  return (
    <Card className="aw-content-card" title={<PageHeading title={t('settings')} description={t('settingsDescription')} />}>
      <Tabs items={sections.map(({ key, label, children }) => ({ key, label, children }))} />
    </Card>
  );
}
