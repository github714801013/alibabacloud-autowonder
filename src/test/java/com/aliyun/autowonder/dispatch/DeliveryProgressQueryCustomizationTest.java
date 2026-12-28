package com.aliyun.autowonder.dispatch;

import com.aliyun.autowonder.workitem.DispatchStepTimings;
import org.apache.ibatis.executor.result.DefaultResultContext;
import org.apache.ibatis.session.ResultHandler;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DeliveryProgressQueryCustomizationTest {

    @Test
    void mergesBatchQueriesDeduplicatesAndDeliversInExpectedOrder() {
        DeliveryProgressEventDao progressEventDao = mock(DeliveryProgressEventDao.class);
        DispatchDao dispatchDao = mock(DispatchDao.class);
        List<Long> dispatchIds = List.of(11L, 10L);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(dispatch(11L), dispatch(10L)));

        DispatchRuntimeEventDO streamedStarted = event(20L, 10L, 100L, "step.started", null, "{\"stepAttempt\":2}");
        DispatchRuntimeEventDO streamedTiming = event(10L, 10L, 100L, "step.timing", null, "timing");
        DispatchRuntimeEventDO streamedCompleted = event(60L, 11L, 200L, "step.completed", null, null);
        doAnswer(invocation -> {
            ResultHandler<DispatchRuntimeEventDO> handler = invocation.getArgument(2);
            for (DispatchRuntimeEventDO event : List.of(streamedStarted, streamedTiming, streamedCompleted)) {
                emit(handler, event);
            }
            return null;
        }).when(progressEventDao).streamForProgress(eq(7L), eq(dispatchIds), any());

        DispatchRuntimeEventDO latestD10 = event(50L, 10L, 100L, "runtime.last_activity", null, null);
        when(progressEventDao.selectLatestProgressEvents(7L, dispatchIds))
                .thenReturn(List.of(streamedCompleted, latestD10));

        DispatchRuntimeEventDO messageD10 = event(80L, 10L, 100L, "agent.message", "d10 msg", "{\"private\":true}");
        DispatchRuntimeEventDO messageD11 = event(90L, 11L, 200L, "agent.message", "d11 msg", "{\"private\":true}");
        when(progressEventDao.selectLatestAgentMessages(7L, dispatchIds))
                .thenReturn(List.of(messageD10, messageD11));

        DispatchRuntimeEventDO plan = event(45L, 11L, 200L, "workflow.plan_applied", null, "{\"steps\":[]}");
        when(progressEventDao.selectLatestPlanEvent(7L, dispatchIds)).thenReturn(plan);

        List<DispatchRuntimeEventDO> progressCandidates = List.of(
                event(30L, 10L, 100L, "agent.progress", "valid old", null),
                event(32L, 10L, 100L, "agent.progress", "   ", null),
                event(31L, 10L, 100L, "agent.progress", "valid new", null),
                event(33L, 10L, 100L, "agent.progress", String.valueOf((char) 0xFFFD) + "乱码", null),
                event(34L, 10L, 101L, "agent.progress", "   ", null),
                event(35L, 10L, 101L, "agent.progress", String.valueOf((char) 0x00C3).repeat(3), null),
                event(36L, 11L, 200L, "agent.progress", "d11 valid old", null),
                event(37L, 11L, 200L, "agent.progress", "d11 valid new", null));
        when(progressEventDao.selectAgentProgressForActivity(7L, dispatchIds)).thenReturn(progressCandidates);

        DispatchRuntimeEventDO activityD10 = event(70L, 10L, 100L, "agent.progress", "highest", null);
        DispatchRuntimeEventDO activityD11 = event(71L, 11L, 200L, "step.started", null, null);
        when(progressEventDao.selectMaxActivityEventsByAgent(eq(7L), eq(dispatchIds), any()))
                .thenReturn(List.of(activityD10, activityD11));

        List<DispatchRuntimeEventDO> received = new ArrayList<>();
        DeliveryProgressQueryCustomization.streamProgress(progressEventDao, dispatchDao, 7L, 100L,
                context -> received.add(context.getResultObject()));

        assertEquals(List.of(10L, 20L, 31L, 37L, 45L, 50L, 60L, 70L, 71L, 90L, 80L),
                received.stream().map(DispatchRuntimeEventDO::getId).toList());
        assertEquals(1, received.stream().filter(event -> event.getId() == 60L).count());
        assertNull(received.stream().filter(event -> event.getId() == 90L).findFirst().orElseThrow().getDetailJson());
        assertNull(received.stream().filter(event -> event.getId() == 80L).findFirst().orElseThrow().getDetailJson());
        assertEquals("{\"steps\":[]}", received.stream().filter(event -> event.getId() == 45L).findFirst().orElseThrow().getDetailJson());
        assertFalse(received.stream().anyMatch(event -> List.of(30L, 32L, 33L, 34L, 35L, 36L).contains(event.getId())));

        verify(progressEventDao, times(1)).streamForProgress(eq(7L), eq(dispatchIds), any());
        verify(progressEventDao, times(1)).selectLatestProgressEvents(7L, dispatchIds);
        verify(progressEventDao, times(1)).selectLatestAgentMessages(7L, dispatchIds);
        verify(progressEventDao, times(1)).selectLatestPlanEvent(7L, dispatchIds);
        verify(progressEventDao, times(1)).selectAgentProgressForActivity(7L, dispatchIds);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> activityTypes = ArgumentCaptor.forClass(List.class);
        verify(progressEventDao, times(1))
                .selectMaxActivityEventsByAgent(eq(7L), eq(dispatchIds), activityTypes.capture());
        assertTrue(activityTypes.getValue().contains("runtime.last_activity"));
        assertFalse(activityTypes.getValue().contains("agent.message"));
        assertEquals(DispatchStepTimings.ACTIVITY_EVENT_TYPES.size(), activityTypes.getValue().size());
    }

    @Test
    void skipsAllQueriesWhenTheWorkitemHasNoDispatches() {
        for (List<DispatchDO> dispatches : Arrays.<List<DispatchDO>>asList(null, List.of())) {
            DeliveryProgressEventDao progressEventDao = mock(DeliveryProgressEventDao.class);
            DispatchDao dispatchDao = mock(DispatchDao.class);
            when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(dispatches);

            DeliveryProgressQueryCustomization.streamProgress(progressEventDao, dispatchDao, 7L, 100L,
                    context -> { });

            verifyNoInteractions(progressEventDao);
        }
    }

    @Test
    void primaryBeanWrapsTheMapperWithoutCallingLatestLookupWhileOtherMethodsStillDelegate() {
        DispatchRuntimeEventDao delegate = mock(DispatchRuntimeEventDao.class);
        DeliveryProgressEventDao progressEventDao = mock(DeliveryProgressEventDao.class);
        DispatchDao dispatchDao = mock(DispatchDao.class);
        new ApplicationContextRunner()
                .withBean("dispatchRuntimeEventDao", DispatchRuntimeEventDao.class, () -> delegate)
                .withBean(DeliveryProgressEventDao.class, () -> progressEventDao)
                .withBean(DispatchDao.class, () -> dispatchDao)
                .withUserConfiguration(DeliveryProgressQueryCustomization.class)
                .run(context -> {
                    DispatchRuntimeEventDao primary = context.getBean(DispatchRuntimeEventDao.class);
                    assertNotSame(delegate, primary);
                    when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(dispatch(10L)));
                    primary.streamForProgress(7L, 100L, List.of(10L), resultContext -> { });
                    verify(delegate, never()).findLatestByDispatchAndType(any(), any(), any());
                    verify(progressEventDao, times(1)).streamForProgress(eq(7L), eq(List.of(10L)), any());
                    verify(progressEventDao, times(1)).selectLatestProgressEvents(7L, List.of(10L));
                    verify(progressEventDao, times(1)).selectLatestAgentMessages(7L, List.of(10L));
                    verify(progressEventDao, times(1)).selectLatestPlanEvent(7L, List.of(10L));
                    verify(progressEventDao, times(1)).selectAgentProgressForActivity(7L, List.of(10L));
                    verify(progressEventDao, times(1))
                            .selectMaxActivityEventsByAgent(eq(7L), eq(List.of(10L)), any());
                    primary.findLatestByDispatchAndType(7L, 10L, "agent.message");
                    verify(delegate).findLatestByDispatchAndType(7L, 10L, "agent.message");
                });
    }

    private static void emit(ResultHandler<DispatchRuntimeEventDO> handler, DispatchRuntimeEventDO event) {
        DefaultResultContext<DispatchRuntimeEventDO> context = new DefaultResultContext<>();
        context.nextResultObject(event);
        handler.handleResult(context);
    }

    private static DispatchDO dispatch(long id) {
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(id);
        return dispatch;
    }

    private static DispatchRuntimeEventDO event(long id, long dispatchId, long agentId, String eventType,
                                                String message, String detailJson) {
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setId(id);
        event.setDispatchId(dispatchId);
        event.setAgentId(agentId);
        event.setEventType(eventType);
        event.setMessage(message);
        event.setDetailJson(detailJson);
        return event;
    }
}
