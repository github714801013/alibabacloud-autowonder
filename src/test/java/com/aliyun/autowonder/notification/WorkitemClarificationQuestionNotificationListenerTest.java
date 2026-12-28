package com.aliyun.autowonder.notification;

import com.aliyun.autowonder.conversation.ConversationElicitationService.WorkitemClarificationQuestionOpened;
import com.aliyun.autowonder.im.PlatformImChannelConfigService;
import com.aliyun.autowonder.im.UserImIdentityDO;
import com.aliyun.autowonder.im.UserImIdentityService;
import com.aliyun.autowonder.im.notification.ImNotificationQueue;
import com.aliyun.autowonder.im.notification.ImNotificationTask;
import com.aliyun.autowonder.im.notification.SystemNotificationImDispatcher;
import com.aliyun.autowonder.workitem.WorkitemDO;
import com.aliyun.autowonder.workitem.WorkitemDao;
import com.aliyun.autowonder.workitem.WorkitemService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.event.TransactionalEventListenerFactory;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WorkitemClarificationQuestionNotificationListenerTest {

    @Test
    void notifiesHumanParticipantsWithClarifyDeepLink() {
        var notificationDao = mock(NotificationDao.class);
        doAnswer(i -> { ((NotificationDO) i.getArgument(0)).setId(42L); return null; })
                .when(notificationDao).insert(any());
        var prefDao = mock(NotifyPrefDao.class);
        var pref = new NotifyPrefDO();
        pref.setWecom(1);
        when(prefDao.findByUserAndType(1L, 9L, "WORKITEM_INPUT_REQUIRED")).thenReturn(pref);
        var queue = mock(ImNotificationQueue.class);
        var configs = mock(PlatformImChannelConfigService.class);
        when(configs.selectedProvider()).thenReturn("WECOM");
        when(configs.isReady("WECOM")).thenReturn(true);
        var identities = mock(UserImIdentityService.class);
        var identity = new UserImIdentityDO();
        identity.setExternalUserId("staff-001");
        when(identities.find(9L, "WECOM")).thenReturn(identity);
        var channel = new PlatformImNotifyChannel(configs, new SystemNotificationImDispatcher(configs,
                identities, queue, mock(com.aliyun.autowonder.branding.PlatformBrandingService.class)));
        var notifications = new NotifyService(notificationDao, prefDao, List.of(channel));

        var workitem = new WorkitemDO();
        workitem.setId(10L);
        workitem.setTenantId(1L);
        workitem.setTitle("测试工单");
        var workitemDao = mock(WorkitemDao.class);
        when(workitemDao.findById(10L)).thenReturn(workitem);
        var workitemService = mock(WorkitemService.class);
        when(workitemService.getHumanParticipantIds(10L, 1L)).thenReturn(List.of(9L));
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkitemService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(workitemService);

        new WorkitemClarificationQuestionNotificationListener(notifications, workitemDao, provider)
                .onOpened(new WorkitemClarificationQuestionOpened(1L, 10L, 20L, 10035L, 100L, null,
                        "req-1", "请确认以下问题"));

        var row = ArgumentCaptor.forClass(NotificationDO.class);
        verify(notificationDao).insert(row.capture());
        assertEquals("WORKITEM_INPUT_REQUIRED", row.getValue().getType());
        assertEquals("需求澄清待回答", row.getValue().getTitle());
        assertEquals("工单「测试工单」\n请确认以下问题", row.getValue().getContent());
        assertEquals("/workitems/10?workspaceId=1&panel=clarify&fullscreen=1&agent=10035&conversation=20",
                row.getValue().getLink());
        var task = ArgumentCaptor.forClass(ImNotificationTask.class);
        verify(queue).enqueue(task.capture());
        assertEquals("WORKITEM_INPUT_REQUIRED", task.getValue().notificationType());
        assertEquals(9L, task.getValue().recipientUserId());
        // 官方快照通道：澄清深链以 notificationLink 承载，渠道标识仍为 WECOM。
        assertEquals("WECOM", task.getValue().provider());
        assertEquals("/workitems/10?workspaceId=1&panel=clarify&fullscreen=1&agent=10035&conversation=20",
                task.getValue().notificationLink());
    }

    @Test
    void notifiesOnlyTurnSubmitterWhenQuestionHasSubmitter() {
        var notificationDao = mock(NotificationDao.class);
        doAnswer(i -> { ((NotificationDO) i.getArgument(0)).setId(42L); return null; })
                .when(notificationDao).insert(any());
        var notifications = new NotifyService(notificationDao, mock(NotifyPrefDao.class), List.of());

        var workitem = new WorkitemDO();
        workitem.setId(10L);
        workitem.setTenantId(1L);
        workitem.setTitle("测试工单");
        var workitemDao = mock(WorkitemDao.class);
        when(workitemDao.findById(10L)).thenReturn(workitem);
        var workitemService = mock(WorkitemService.class);
        when(workitemService.getHumanParticipantIds(10L, 1L)).thenReturn(List.of(1L));
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkitemService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(workitemService);

        new WorkitemClarificationQuestionNotificationListener(notifications, workitemDao, provider)
                .onOpened(new WorkitemClarificationQuestionOpened(1L, 10L, 20L, 10035L, 100L, 9L,
                        "req-1", "请确认以下问题"));

        var row = ArgumentCaptor.forClass(NotificationDO.class);
        verify(notificationDao).insert(row.capture());
        assertEquals(9L, row.getValue().getRecipientId());
        verify(workitemService, never()).getHumanParticipantIds(10L, 1L);
    }

    @Test
    void notifiesWhileWorkitemIsBeingDelivered() {
        var notificationDao = mock(NotificationDao.class);
        doAnswer(i -> { ((NotificationDO) i.getArgument(0)).setId(42L); return null; })
                .when(notificationDao).insert(any());
        var workitem = new WorkitemDO();
        workitem.setId(10L);
        workitem.setTenantId(1L);
        workitem.setTitle("交付中工单");
        workitem.setSdlcId(30004L);
        workitem.setCurrentStepId(300041L);
        workitem.setAssigneeType("AGENT");
        workitem.setAssigneeRef(10035L);
        var workitemDao = mock(WorkitemDao.class);
        when(workitemDao.findById(10L)).thenReturn(workitem);
        var workitemService = mock(WorkitemService.class);
        when(workitemService.getHumanParticipantIds(10L, 1L)).thenReturn(List.of(9L));
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkitemService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(workitemService);

        new WorkitemClarificationQuestionNotificationListener(
                new NotifyService(notificationDao, mock(NotifyPrefDao.class), List.of()), workitemDao, provider)
                .onOpened(new WorkitemClarificationQuestionOpened(1L, 10L, 20L, 10035L, 100L, null,
                        "req-2", "交付过程中确认下一项"));

        var row = ArgumentCaptor.forClass(NotificationDO.class);
        verify(notificationDao).insert(row.capture());
        assertEquals("WORKITEM_INPUT_REQUIRED", row.getValue().getType());
        assertEquals("工单「交付中工单」\n交付过程中确认下一项", row.getValue().getContent());
    }

    @Test
    void skipsBlankQuestionWithoutLoadingWorkitem() {
        var notificationDao = mock(NotificationDao.class);
        var workitemDao = mock(WorkitemDao.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkitemService> provider = mock(ObjectProvider.class);

        new WorkitemClarificationQuestionNotificationListener(
                new NotifyService(notificationDao, mock(NotifyPrefDao.class), List.of()), workitemDao, provider)
                .onOpened(new WorkitemClarificationQuestionOpened(1L, 10L, 20L, 10035L, 100L, null, "req-1", "   "));

        verifyNoInteractions(notificationDao);
        verifyNoInteractions(workitemDao);
    }

    @Test
    void truncatesLongQuestionToTwoHundredCharacters() {
        var notificationDao = mock(NotificationDao.class);
        doAnswer(i -> { ((NotificationDO) i.getArgument(0)).setId(42L); return null; })
                .when(notificationDao).insert(any());
        var workitem = new WorkitemDO();
        workitem.setId(10L);
        workitem.setTenantId(1L);
        workitem.setTitle("测试工单");
        var workitemDao = mock(WorkitemDao.class);
        when(workitemDao.findById(10L)).thenReturn(workitem);
        var workitemService = mock(WorkitemService.class);
        when(workitemService.getHumanParticipantIds(10L, 1L)).thenReturn(List.of(9L));
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkitemService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(workitemService);

        new WorkitemClarificationQuestionNotificationListener(
                new NotifyService(notificationDao, mock(NotifyPrefDao.class), List.of()), workitemDao, provider)
                .onOpened(new WorkitemClarificationQuestionOpened(1L, 10L, 20L, 10035L, 100L, null, "req-1",
                        "a".repeat(201)));

        var row = ArgumentCaptor.forClass(NotificationDO.class);
        verify(notificationDao).insert(row.capture());
        assertEquals("工单「测试工单」\n" + "a".repeat(199) + "…", row.getValue().getContent());
    }

    @Test
    void doesNotSplitSurrogatePairsWhenTruncatingQuestion() {
        var notificationDao = mock(NotificationDao.class);
        doAnswer(i -> { ((NotificationDO) i.getArgument(0)).setId(42L); return null; })
                .when(notificationDao).insert(any());
        var workitem = new WorkitemDO();
        workitem.setId(10L);
        workitem.setTenantId(1L);
        workitem.setTitle("测试工单");
        var workitemDao = mock(WorkitemDao.class);
        when(workitemDao.findById(10L)).thenReturn(workitem);
        var workitemService = mock(WorkitemService.class);
        when(workitemService.getHumanParticipantIds(10L, 1L)).thenReturn(List.of(9L));
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkitemService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(workitemService);

        new WorkitemClarificationQuestionNotificationListener(
                new NotifyService(notificationDao, mock(NotifyPrefDao.class), List.of()), workitemDao, provider)
                .onOpened(new WorkitemClarificationQuestionOpened(1L, 10L, 20L, 10035L, 100L, null, "req-1",
                        "x".repeat(198) + "😀y"));

        var row = ArgumentCaptor.forClass(NotificationDO.class);
        verify(notificationDao).insert(row.capture());
        assertEquals("工单「测试工单」\n" + "x".repeat(198) + "…", row.getValue().getContent());
    }

    @Test
    void skipsWorkitemFromAnotherTenant() {
        var notificationDao = mock(NotificationDao.class);
        var workitem = new WorkitemDO();
        workitem.setId(10L);
        workitem.setTenantId(2L);
        var workitemDao = mock(WorkitemDao.class);
        when(workitemDao.findById(10L)).thenReturn(workitem);
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkitemService> provider = mock(ObjectProvider.class);

        new WorkitemClarificationQuestionNotificationListener(
                new NotifyService(notificationDao, mock(NotifyPrefDao.class), List.of()), workitemDao, provider)
                .onOpened(new WorkitemClarificationQuestionOpened(1L, 10L, 20L, 10035L, 100L, null, "req-1", "请确认"));

        verifyNoInteractions(notificationDao);
    }

    @Test
    void skipsWhenNoHumanParticipants() {
        var notificationDao = mock(NotificationDao.class);
        var workitem = new WorkitemDO();
        workitem.setId(10L);
        workitem.setTenantId(1L);
        var workitemDao = mock(WorkitemDao.class);
        when(workitemDao.findById(10L)).thenReturn(workitem);
        var workitemService = mock(WorkitemService.class);
        when(workitemService.getHumanParticipantIds(10L, 1L)).thenReturn(List.of());
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkitemService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(workitemService);

        new WorkitemClarificationQuestionNotificationListener(
                new NotifyService(notificationDao, mock(NotifyPrefDao.class), List.of()), workitemDao, provider)
                .onOpened(new WorkitemClarificationQuestionOpened(1L, 10L, 20L, 10035L, 100L, null, "req-1", "请确认"));

        verifyNoInteractions(notificationDao);
    }

    @Test
    void notificationFailureDoesNotEscapeToPublisher() {
        var workitem = new WorkitemDO();
        workitem.setId(10L);
        workitem.setTenantId(1L);
        var workitemDao = mock(WorkitemDao.class);
        when(workitemDao.findById(10L)).thenReturn(workitem);
        var workitemService = mock(WorkitemService.class);
        when(workitemService.getHumanParticipantIds(10L, 1L)).thenThrow(new IllegalStateException("boom"));
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkitemService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(workitemService);
        var listener = new WorkitemClarificationQuestionNotificationListener(
                new NotifyService(mock(NotificationDao.class), mock(NotifyPrefDao.class), List.of()),
                workitemDao, provider);

        assertDoesNotThrow(() -> listener.onOpened(
                new WorkitemClarificationQuestionOpened(1L, 10L, 20L, 10035L, 100L, null, "req-1", "请确认")));
    }

    /** 无事务发布时 fallbackExecution=true 才执行监听器；不设回退的探针作为反向对照。 */
    @Test
    void fallbackExecutionInvokesListenerWithoutActiveTransaction() {
        var notifications = mock(NotifyService.class);
        var workitem = new WorkitemDO();
        workitem.setId(10L);
        workitem.setTenantId(1L);
        workitem.setTitle("测试工单");
        var workitemDao = mock(WorkitemDao.class);
        when(workitemDao.findById(10L)).thenReturn(workitem);
        var workitemService = mock(WorkitemService.class);
        when(workitemService.getHumanParticipantIds(10L, 1L)).thenReturn(List.of(9L));
        @SuppressWarnings("unchecked")
        ObjectProvider<WorkitemService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(workitemService);

        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(TransactionalEventListenerFactory.class);
            context.registerBean(NoFallbackProbe.class);
            context.registerBean(WorkitemClarificationQuestionNotificationListener.class,
                    () -> new WorkitemClarificationQuestionNotificationListener(
                            notifications, workitemDao, provider));
            context.refresh();

            context.publishEvent(new WorkitemClarificationQuestionOpened(1L, 10L, 20L, 10035L,
                    100L, 9L, "req-1", "请确认"));

            assertEquals(0, context.getBean(NoFallbackProbe.class).invocations);
            verify(notifications).notify(any());
        }
    }

    static class NoFallbackProbe {
        int invocations;

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        public void onOpened(WorkitemClarificationQuestionOpened question) {
            invocations++;
        }
    }
}
