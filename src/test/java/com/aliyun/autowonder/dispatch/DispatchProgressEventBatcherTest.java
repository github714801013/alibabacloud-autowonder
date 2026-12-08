package com.aliyun.autowonder.dispatch;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class DispatchProgressEventBatcherTest {

    @Test
    void flushWritesOneBatchAndRunsAfterCommitInOrder() {
        DispatchRuntimeEventDao dao = mock(DispatchRuntimeEventDao.class);
        DispatchProgressEventBatcher batcher = new DispatchProgressEventBatcher(dao);
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(7L);
        DispatchRuntimeEventDO first = new DispatchRuntimeEventDO();
        first.setDispatchId(7L);
        DispatchRuntimeEventDO second = new DispatchRuntimeEventDO();
        second.setDispatchId(7L);
        StringBuilder commits = new StringBuilder();

        batcher.offer(dispatch, first, () -> commits.append("1"));
        batcher.offer(dispatch, second, () -> commits.append("2"));

        verify(dao, never()).insertBatch(anyList());
        batcher.flush(7L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DispatchRuntimeEventDO>> captor = ArgumentCaptor.forClass(List.class);
        verify(dao).insertBatch(captor.capture());
        assertEquals(List.of(first, second), captor.getValue());
        assertEquals("12", commits.toString());
    }

    @Test
    void batchFailureFallsBackToSingleInsertsAndStillPublishes() {
        DispatchRuntimeEventDao dao = mock(DispatchRuntimeEventDao.class);
        doThrow(new RuntimeException("batch failed")).when(dao).insertBatch(anyList());
        DispatchProgressEventBatcher batcher = new DispatchProgressEventBatcher(dao);
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(8L);
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setDispatchId(8L);
        StringBuilder commits = new StringBuilder();

        batcher.offer(dispatch, event, () -> commits.append("1"));
        batcher.flush(8L);

        verify(dao, times(2)).insertBatch(anyList());
        verify(dao).insert(event);
        assertEquals("1", commits.toString());
    }

    @Test
    void fiftyEventsFlushAsOneBatchWithoutManualFlush() {
        DispatchRuntimeEventDao dao = mock(DispatchRuntimeEventDao.class);
        DispatchProgressEventBatcher batcher = new DispatchProgressEventBatcher(dao);
        DispatchDO dispatch = dispatch(7L);
        List<DispatchRuntimeEventDO> events = new ArrayList<>();
        List<Integer> commits = new ArrayList<>();

        for (int i = 1; i <= 50; i++) {
            DispatchRuntimeEventDO event = event(7L, "e-" + i);
            events.add(event);
            int seq = i;
            batcher.offer(dispatch, event, () -> commits.add(seq));
            if (i < 50) {
                verify(dao, never()).insertBatch(anyList());
            }
        }

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DispatchRuntimeEventDO>> captor = ArgumentCaptor.forClass(List.class);
        verify(dao).insertBatch(captor.capture());
        assertEquals(events, captor.getValue());
        assertEquals(IntStream.rangeClosed(1, 50).boxed().toList(), commits);
    }

    @Test
    void batchFailureFallsBackToSingleInsertsForAllEvents() {
        DispatchRuntimeEventDao dao = mock(DispatchRuntimeEventDao.class);
        doThrow(new RuntimeException("batch failed")).when(dao).insertBatch(anyList());
        DispatchProgressEventBatcher batcher = new DispatchProgressEventBatcher(dao);
        DispatchDO dispatch = dispatch(8L);
        List<DispatchRuntimeEventDO> events = new ArrayList<>();
        List<Integer> commits = new ArrayList<>();

        for (int i = 1; i <= 50; i++) {
            DispatchRuntimeEventDO event = event(8L, "e-" + i);
            events.add(event);
            int seq = i;
            batcher.offer(dispatch, event, () -> commits.add(seq));
        }

        verify(dao, times(2)).insertBatch(anyList());
        ArgumentCaptor<DispatchRuntimeEventDO> inserted =
                ArgumentCaptor.forClass(DispatchRuntimeEventDO.class);
        verify(dao, times(50)).insert(inserted.capture());
        assertEquals(events, inserted.getAllValues());
        assertEquals(IntStream.rangeClosed(1, 50).boxed().toList(), commits);
    }

    @Test
    void flushPendingFlushesEveryDispatchBuffer() {
        DispatchRuntimeEventDao dao = mock(DispatchRuntimeEventDao.class);
        DispatchProgressEventBatcher batcher = new DispatchProgressEventBatcher(dao);

        batcher.offer(dispatch(1L), event(1L, "e-1"), () -> { });
        batcher.offer(dispatch(2L), event(2L, "e-2"), () -> { });
        batcher.flushPending();

        verify(dao, times(2)).insertBatch(anyList());
    }

    @Test
    void globalDispatchQueueFullFallsBackToSynchronousInsert() {
        DispatchRuntimeEventDao dao = mock(DispatchRuntimeEventDao.class);
        DispatchProgressEventBatcher batcher = new DispatchProgressEventBatcher(dao);
        for (int i = 1; i <= DispatchProgressEventBatcher.MAX_BUFFERED_DISPATCHES; i++) {
            batcher.offer(dispatch(i), event(i, "e-" + i), () -> { });
        }
        DispatchRuntimeEventDO overflow = event(2001L, "overflow");

        batcher.offer(dispatch(2001L), overflow, () -> { });

        verify(dao).insert(overflow);
        verify(dao, never()).insertBatch(anyList());
    }

    private static DispatchDO dispatch(long id) {
        DispatchDO dispatch = new DispatchDO();
        dispatch.setId(id);
        return dispatch;
    }

    private static DispatchRuntimeEventDO event(long dispatchId, String eventId) {
        DispatchRuntimeEventDO event = new DispatchRuntimeEventDO();
        event.setDispatchId(dispatchId);
        event.setEventId(eventId);
        return event;
    }
}
