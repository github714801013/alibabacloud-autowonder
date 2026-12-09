package com.aliyun.autowonder.dispatch;

import org.apache.ibatis.executor.result.DefaultResultContext;
import org.apache.ibatis.session.ResultHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeliveryProgressQueryCustomizationTest {

    @Test
    void appendsLatestAgentMessagePerDispatchAfterTheStreamedProjection() {
        DispatchRuntimeEventDao delegate = mock(DispatchRuntimeEventDao.class);
        DeliveryProgressEventDao progressEventDao = mock(DeliveryProgressEventDao.class);
        DispatchDao dispatchDao = mock(DispatchDao.class);
        DispatchRuntimeEventDO streamed = event(1L, 10L);
        DispatchRuntimeEventDO latest = event(2L, 10L);
        latest.setDetailJson("{\"private\":true}");
        doAnswer(invocation -> {
            ResultHandler<DispatchRuntimeEventDO> handler = invocation.getArgument(2);
            DefaultResultContext<DispatchRuntimeEventDO> context = new DefaultResultContext<>();
            context.nextResultObject(streamed);
            handler.handleResult(context);
            return null;
        }).when(progressEventDao).streamForProgress(eq(7L), eq(List.of(10L, 11L)), any());
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of(dispatch(10L), dispatch(11L)));
        when(delegate.findLatestByDispatchAndType(7L, 10L, "agent.message")).thenReturn(latest);

        List<DispatchRuntimeEventDO> received = new ArrayList<>();
        DeliveryProgressQueryCustomization.streamProgress(delegate, progressEventDao, dispatchDao, 7L, 100L,
                context -> received.add(context.getResultObject()));

        assertEquals(List.of(streamed, latest), received);
        assertNull(received.get(1).getDetailJson());
        verify(delegate).findLatestByDispatchAndType(7L, 10L, "agent.message");
        verify(delegate).findLatestByDispatchAndType(7L, 11L, "agent.message");
    }

    @Test
    void skipsLatestLookupWhenTheWorkitemHasNoDispatches() {
        DispatchRuntimeEventDao delegate = mock(DispatchRuntimeEventDao.class);
        DeliveryProgressEventDao progressEventDao = mock(DeliveryProgressEventDao.class);
        DispatchDao dispatchDao = mock(DispatchDao.class);
        when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(null);

        DeliveryProgressQueryCustomization.streamProgress(delegate, progressEventDao, dispatchDao, 7L, 100L,
                context -> { });

        verify(progressEventDao, never()).streamForProgress(anyLong(), any(), any());
        verify(delegate, never()).findLatestByDispatchAndType(any(), any(), any());
    }

    @Test
    void primaryBeanWrapsTheMapperWhileOtherMethodsStillDelegate() {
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
                    when(dispatchDao.listByWorkitem(7L, 100L)).thenReturn(List.of());
                    primary.streamForProgress(7L, 100L, resultContext -> { });
                    verify(progressEventDao, never()).streamForProgress(anyLong(), any(), any());
                    primary.findLatestByDispatchAndType(7L, 10L, "agent.message");
                    verify(delegate).findLatestByDispatchAndType(7L, 10L, "agent.message");
                });
    }

    private static DispatchDO dispatch(long id) {
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(id);
        return dispatch;
    }

    private static DispatchRuntimeEventDO event(long id, long dispatchId) {
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setId(id);
        event.setDispatchId(dispatchId);
        return event;
    }
}
