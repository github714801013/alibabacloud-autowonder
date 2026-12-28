import { i18n } from '@/shared/i18n';
import { useLocalizedValidation } from '@/shared/i18n/useLocalizedValidation';
import { useTranslation } from 'react-i18next';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Modal, Form, DatePicker, message } from 'antd';
import { getSquadMembers } from '@/features/squad/api';
import type { SquadMember } from '@/features/squad/api';
import type { Dayjs } from 'dayjs';
import { ApiError } from '@/shared/types/common';
import { useAssignWorkitem } from '../hooks';
import { useAccessCommand } from '@/shared/auth/useAccessCommand';
import { MobileDeliverySheet } from './MobileDeliverySheet';
import { DeliveryTargetFields } from './DeliveryTargetFields';
import { configureWorkitemDelivery } from '../api';
import { ExecutionApprovalUnavailable, executeWithApproval, executionApprovalPath, executionApprovalReason, readExecutionApproval, showExecutionApprovalRequired } from '../executionApproval';
import type { Workitem } from '@/shared/types/workitem';
import {
  readDeliveryPrefill,
  writeDeliveryPrefill,
  clearDeliveryPrefill,
} from '../clarification/prefill';
import './StartDeliveryModal.css';
import { getAiCollaborationDefaults } from '@/features/settings/api';
import {
  mergeDeliveryDefaults,
  readLocalDeliveryDefaults,
  resolveDeliverySelection,
} from '@/features/settings/aiDefaults';

interface StartDeliveryModalProps {
  open: boolean;
  workitemId: number | string;
  mobile?: boolean;
  /** True only after an actual delivery has started, rather than configuration alone. */
  hasSdlc?: boolean;
  /** Current agent assignee, used to tell a same-agent re-assign from a switch. */
  currentAgentId?: number | null;
  /** Current bound SDLC, used to tell whether the target agent brings a different flow. */
  currentSdlcId?: number | null;
  onClose: () => void;
  onReviewApproval?: (path: string) => void;
  currentWorkitem?: Pick<Workitem, 'assigneeType' | 'assigneeRef' | 'assigneeDisplayName' | 'assigneeName' | 'sdlcId' | 'sdlcName'>;
}

interface DeliveryTargetValues {
  agentId: number;
  sdlcId?: number;
  squadId?: number;
}

function createRestartToken(): string {
  const webCrypto = globalThis.crypto;
  if (typeof webCrypto?.randomUUID === 'function') {
    return webCrypto.randomUUID();
  }
  return `restart-${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`;
}

export function StartDeliveryModal({
  open,
  workitemId,
  hasSdlc,
  mobile,
  currentAgentId,
  currentSdlcId,
  onClose,
  onReviewApproval,
  currentWorkitem,
}: StartDeliveryModalProps) {
  const { t } = useTranslation('workitem');
  const [form] = Form.useForm();
  useLocalizedValidation(form, open && !mobile);
  const assignMut = useAssignWorkitem();
  const accessCommand = useAccessCommand();
  const queryClient = useQueryClient();
  const [checking, setChecking] = useState(false);
  const [prepared, setPrepared] = useState<Workitem | null>(null);
  const [editingTarget, setEditingTarget] = useState(false);
  const submitting = useRef(false);
  const approval = useQuery({
    queryKey: ['execution-approval', String(workitemId)],
    queryFn: () => readExecutionApproval(workitemId),
    enabled: open,
    refetchInterval: open ? 5000 : false,
    refetchOnWindowFocus: 'always',
    retry: false,
  });
  const approvalEnabled = approval.data?.executionPreflight?.enabled === true;
  const savedTarget = prepared ?? currentWorkitem;
  const useSavedTarget = approvalEnabled && !editingTarget && savedTarget?.assigneeType === 'AGENT'
    && savedTarget.assigneeRef != null && savedTarget.sdlcId != null;
  const readyToStart = useSavedTarget && approval.data?.executionPreflight?.allowed === true;
  const squadId = Form.useWatch('squadId', form);
  const selectedAgentId = Form.useWatch('agentId', form);
  // One token per modal session: duplicate submits and network retries of this
  // reassignment converge onto one restart round server-side; reopening the modal
  // and reassigning again is an explicit new round.
  const restartTokenRef = useRef(createRestartToken());
  useEffect(() => {
    if (open) {
      restartTokenRef.current = createRestartToken();
      setPrepared(null);
      setEditingTarget(false);
    }
  }, [open]);

  // 本次选择 > 交付工单记忆 > 我的本地交付默认 > 交付空间默认。
  // 交付记忆与需求澄清记忆相互独立；记忆命中时不再应用默认值。
  const [memoryPrefill, setMemoryPrefill] = useState<ReturnType<typeof readDeliveryPrefill>>(null);
  const [prefillChecked, setPrefillChecked] = useState(false);
  useEffect(() => {
    if (!open) {
      setMemoryPrefill(null);
      setPrefillChecked(false);
      return;
    }
    const prefill = readDeliveryPrefill(workitemId);
    setMemoryPrefill(prefill);
    setPrefillChecked(true);
    if (prefill) form.setFieldsValue({ squadId: prefill.squadId, agentId: prefill.agentId });
  }, [open, workitemId, form]);

  const aiDefaults = useQuery({
    queryKey: ['ai-collaboration-defaults'],
    queryFn: getAiCollaborationDefaults,
    staleTime: 5 * 60_000,
    enabled: open,
  });
  // 空间拥有人没有本地覆盖，其自身始终按空间默认解析。
  const localDeliveryDefaults = useMemo(
    () => (open && !aiDefaults.data?.owner ? readLocalDeliveryDefaults() : {}),
    [open, aiDefaults.data?.owner],
  );
  const deliveryDefaults = useMemo(
    () => (open
      ? mergeDeliveryDefaults(aiDefaults.data?.delivery, localDeliveryDefaults)
      : { defaultSquadId: null, defaultAgentId: null }),
    [open, aiDefaults.data, localDeliveryDefaults],
  );
  const localPairOverridden = localDeliveryDefaults.defaultSquadId !== undefined
    || localDeliveryDefaults.defaultAgentId !== undefined;
  const defaultPairComplete = deliveryDefaults.defaultSquadId != null
    && deliveryDefaults.defaultAgentId != null;
  // 本地默认组合必须仍是该小队的当前成员，且不能是平台数字人，才允许预选。
  const { data: defaultMembers, isPending: defaultMembersPending, fetchStatus: defaultMembersFetchStatus } = useQuery({
    queryKey: ['squad-members', 'delivery-default', deliveryDefaults.defaultSquadId],
    queryFn: () => getSquadMembers(deliveryDefaults.defaultSquadId as number),
    enabled: open && localPairOverridden && defaultPairComplete && prefillChecked && !memoryPrefill,
  });

  const userTouchedRef = useRef(false);
  useEffect(() => {
    if (open) userTouchedRef.current = false;
  }, [open]);
  useEffect(() => {
    if (!open || !prefillChecked || memoryPrefill || userTouchedRef.current) return;
    if (!aiDefaults.isSuccess) return;
    // 只有本地档需要按成员校验；空间档的合法性由服务端 valid 判定。
    if (localPairOverridden && defaultPairComplete
        && defaultMembersPending && defaultMembersFetchStatus !== 'idle') return;
    const localValid = !!defaultMembers?.some((item) => item.agentId === deliveryDefaults.defaultAgentId
      && item.agentKind !== 'PLATFORM');
    const resolved = resolveDeliverySelection({
      memory: null,
      local: localDeliveryDefaults,
      space: aiDefaults.data?.delivery,
      localValid,
    });
    if (resolved.selection) form.setFieldsValue(resolved.selection);
  }, [open, prefillChecked, memoryPrefill, aiDefaults.isSuccess, aiDefaults.data,
    localDeliveryDefaults, localPairOverridden, defaultPairComplete, defaultMembers,
    defaultMembersPending, defaultMembersFetchStatus,
    deliveryDefaults.defaultAgentId, form]);
  // 与官方 DeliveryTargetFields 同 key 查询，命中同一缓存，仅用于换绑提示的成员流程信息。
  const { data: members = [] } = useQuery({
    queryKey: ['squad-members', squadId],
    queryFn: () => getSquadMembers(squadId),
    enabled: open && !!squadId,
  });

  // 换绑提示只对已绑定流程的工单、且在选中成员数据可用时展示。
  const selectedMember = members.find((member: SquadMember) => member.agentId === selectedAgentId);
  const sameAgent = hasSdlc && currentAgentId != null && selectedAgentId === currentAgentId;
  const targetSdlcId = selectedMember?.sdlcId ?? null;
  const switchesSdlc = hasSdlc && !sameAgent && targetSdlcId != null && targetSdlcId !== currentSdlcId;
  const targetSdlcName = selectedMember?.sdlcName?.trim()
    || (targetSdlcId != null ? t('start.switchSdlcUnknownFlow') : '');
  const reassignHint = !hasSdlc || selectedAgentId == null || !selectedMember
    ? null
    : sameAgent
      ? t('start.switchSdlcSameAgent')
      : targetSdlcId == null
        ? t('start.switchSdlcNoFlow')
        : switchesSdlc
          ? t('start.switchSdlcHint', { name: targetSdlcName })
          : t('start.switchSdlcSameFlow');
  // 官方字段组件不暴露 onChange，用表单级 onValuesChange 做触碰检测与交付记忆写入；
  // 程序性 setFieldsValue/setFieldValue 不会触发该回调，只有用户操作才会。
  const handleValuesChange = (changed: Record<string, unknown>) => {
    if ('agentId' in changed || 'squadId' in changed) setPrepared(null);
    if (!('squadId' in changed) && !('agentId' in changed)) return;
    userTouchedRef.current = true;
    if (!('agentId' in changed)) return;
    const squad = form.getFieldValue('squadId');
    const agent = changed.agentId;
    if (typeof squad === 'number' && typeof agent === 'number') writeDeliveryPrefill(workitemId, { squadId: squad, agentId: agent });
  };

  const submitDelivery = async (
    values: DeliveryTargetValues,
    scheduledStartAt: string | undefined,
    mobileSubmit: boolean,
  ): Promise<string | undefined> => {
    if (submitting.current || assignMut.isPending) return;
    submitting.current = true;
    try {
      return await accessCommand('READ_WRITE', hasSdlc ? t('start.reassignCommand') : t('start.deliveryCommand'), async () => {
        if (switchesSdlc && !mobileSubmit) {
          const confirmed = await new Promise<boolean>((resolve) => {
            Modal.confirm({
              title: t('start.switchSdlcTitle'),
              content: t('start.switchSdlcConfirm', { name: targetSdlcName }),
              okText: t('start.switchSdlcOk'),
              cancelText: t('start.switchSdlcCancel'),
              onOk: () => resolve(true),
              onCancel: () => resolve(false),
            });
          });
          if (!confirmed) return;
        }
        // Preserve the action the user chose even when the policy changes while the
        // request is in flight. Saving or reviewing must never start a delivery.
        const targetMatchesSaved = useSavedTarget
          && (!mobileSubmit || savedTarget?.assigneeRef === values.agentId);
        const requestedExecution = !approvalEnabled || (targetMatchesSaved && readyToStart);
        setChecking(true);
        try {
          const freshApproval = async () => {
            const overview = await readExecutionApproval(workitemId);
            queryClient.setQueryData(['execution-approval', String(workitemId)], overview);
            return overview;
          };
          const saveConfiguration = async () => {
            const configured = await configureWorkitemDelivery(workitemId, {
              agentId: values.agentId, ...(values.sdlcId != null ? { sdlcId: values.sdlcId } : {}),
              ...(values.squadId != null ? { squadId: values.squadId } : {}),
            });
            setPrepared(configured);
            setEditingTarget(false);
            queryClient.setQueryData(['workitem', workitemId], configured);
            queryClient.invalidateQueries({ queryKey: ['workitems'] });
          };
          const preparing = approvalEnabled && !targetMatchesSaved;
          if (preparing) await saveConfiguration();
          let overview = await freshApproval();
          if (!requestedExecution || preparing || (overview.executionPreflight!.enabled && (!readyToStart || !overview.executionPreflight!.allowed))) {
            if (!preparing && !targetMatchesSaved) {
              await saveConfiguration();
              overview = await freshApproval();
            }
            if (overview.executionPreflight!.allowed) {
              message.info(t('executionApproval.savedReady'));
              return;
            }
            message.info(t('executionApproval.savedForReview', { reason: executionApprovalReason(overview.executionPreflight!.reason) }));
            const path = await executionApprovalPath(workitemId, overview.executionPreflight!.discussionKey);
            if (onReviewApproval) onReviewApproval(path);
            else window.location.assign(path);
            form.resetFields();
            onClose();
            return;
          }
          await executeWithApproval(workitemId, overview, () => assignMut.mutateAsync({
            id: workitemId,
            assigneeRef: values.agentId,
            squadId: values.squadId,
            ...(values.sdlcId != null ? { sdlcId: values.sdlcId } : {}),
            scheduledStartAt,
            restartToken: restartTokenRef.current,
          }));
          // The restart itself is asynchronous (stop old executions, then start the
          // new round); its live progress shows in the delivery recovery panel.
          if (overview.executionPreflight!.enabled) {
            message.success(t(scheduledStartAt ? 'executionApproval.scheduled' : 'executionApproval.started'));
          } else if (hasSdlc) {
            const successKey = scheduledStartAt
              ? (switchesSdlc ? 'workitem:start.reassignedScheduledSwitched' : 'workitem:start.reassignedScheduled')
              : (switchesSdlc ? 'workitem:start.reassignedSwitched' : 'workitem:start.reassigned');
            message.success(i18n.t(successKey));
          } else {
            message.success(i18n.t('workitem:start.started'));
          }
          queryClient.invalidateQueries({ queryKey: ['workitem-recovery', String(workitemId)] });
          if (!hasSdlc) {
            clearDeliveryPrefill(workitemId);
          }
          if (!mobileSubmit) form.resetFields();
          onClose();
        } catch (err) {
          const failure = err instanceof ApiError || err instanceof ExecutionApprovalUnavailable
            ? err.message
            : i18n.t('workitem:start.failed');
          const approvalRequired = showExecutionApprovalRequired(err);
          if (!approvalRequired && !mobileSubmit) message.error(failure);
          queryClient.invalidateQueries({ queryKey: ['execution-approval', String(workitemId)] });
          return mobileSubmit && !approvalRequired ? failure : undefined;
        } finally {
          setChecking(false);
        }
      }, 'WORKITEM');
    } finally {
      submitting.current = false;
    }
  };

  if (mobile) {
    return open ? (
      <MobileDeliverySheet key={workitemId} workitemId={workitemId} reassign={!!hasSdlc}
        busy={assignMut.isPending || checking}
        onSubmit={(squadId, agentId, scheduledStartAt) => submitDelivery({ squadId, agentId }, scheduledStartAt, true)}
        onClose={onClose} />
    ) : null;
  }

  const handleOk = async () => {
    const values: DeliveryTargetValues & { scheduledStartAt?: Dayjs } | null = useSavedTarget ? {
      agentId: savedTarget!.assigneeRef!, sdlcId: savedTarget!.sdlcId!, squadId: undefined,
      scheduledStartAt: form.getFieldValue('scheduledStartAt') as Dayjs | undefined,
    } : await form.validateFields().catch(() => null);
    if (!values) return;
    const scheduledStartAt = values.scheduledStartAt
      ? (values.scheduledStartAt as Dayjs).toISOString()
      : undefined;
    await submitDelivery(values, scheduledStartAt, false);
  };

  return (
    <Modal
      className="aw-start-delivery-modal"
      width={640}
      title={hasSdlc ? t('start.reassign') : t('start.title')}
      open={open}
      onOk={handleOk}
      onCancel={() => {
        form.resetFields();
        onClose();
      }}
      confirmLoading={assignMut.isPending || checking}
      okText={approvalEnabled ? readyToStart ? t('executionApproval.approvedStart') : useSavedTarget ? t('executionApproval.review') : t('executionApproval.saveAndReview') : hasSdlc ? t('start.reassign') : t('start.title')}
      cancelText={t('schedule.cancelEdit')}
      destroyOnHidden
    >
      <div className="aw-start-delivery-content">
        {approval.isPending ? <Alert type="info" showIcon message={t('executionApproval.loading')} /> : null}
        {approval.isError ? <Alert type="error" showIcon message={t('executionApproval.unavailable')} /> : null}
        {approvalEnabled ? <Alert type="info" showIcon message={t('executionApproval.prepareHint')}
          description={!approval.data?.executionPreflight?.allowed ? executionApprovalReason(approval.data?.executionPreflight?.reason) : undefined} /> : null}
        {useSavedTarget ? <Alert className="aw-start-delivery-saved-target" type={readyToStart ? 'success' : 'info'} showIcon message={t('executionApproval.savedTarget', {
          agent: savedTarget!.assigneeDisplayName || savedTarget!.assigneeName || '—',
          sdlc: savedTarget!.sdlcName || '—',
        })} description={<Button onClick={() => setEditingTarget(true)}>{t('executionApproval.editTarget')}</Button>} /> : null}
        <Form form={form} layout="vertical" disabled={checking} onValuesChange={handleValuesChange}>
          {!useSavedTarget ? <DeliveryTargetFields form={form} required /> : null}
          {!useSavedTarget && reassignHint && (
            <Alert
              type={sameAgent ? 'success' : 'info'}
              showIcon
              message={reassignHint}
              style={{ marginBottom: 16 }}
            />
          )}
          {!approvalEnabled || readyToStart ? <Form.Item name="scheduledStartAt" label={t('start.scheduledTime')}>
            <DatePicker
              showTime
              style={{ width: '100%' }}
              placeholder={t('start.timePlaceholder')}
              disabledDate={(current) => !!current && current.isBefore(new Date(), 'minute')}
            />
          </Form.Item> : null}
        </Form>
      </div>
    </Modal>
  );
}
