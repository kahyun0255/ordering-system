package com.orderingsystem.common.outbox;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class OutboxCleanerSchedulerTest {

    @DisplayName("등록된 모든 outbox helper의 오래된 행을 삭제한다.")
    @Test
    void shouldDeleteOldOutboxOfAllHelpers_whenSchedulerRuns() {
        //given
        OutboxHelperSupport<?> firstHelper = mock(OutboxHelperSupport.class);
        OutboxHelperSupport<?> secondHelper = mock(OutboxHelperSupport.class);
        OutboxCleanerScheduler scheduler = schedulerOf(List.of(firstHelper, secondHelper));

        //when
        scheduler.deleteOldOutboxMessages();

        //then
        then(firstHelper).should().deleteOlderThan(any(ZonedDateTime.class));
        then(secondHelper).should().deleteOlderThan(any(ZonedDateTime.class));
    }

    @DisplayName("한 helper의 삭제가 실패해도 다음 helper의 삭제는 계속한다.")
    @Test
    void shouldContinueDeleting_whenOneHelperFails() {
        //given
        OutboxHelperSupport<?> failingHelper = mock(OutboxHelperSupport.class);
        OutboxHelperSupport<?> nextHelper = mock(OutboxHelperSupport.class);
        given(failingHelper.deleteOlderThan(any(ZonedDateTime.class))).willThrow(new RuntimeException("db down"));
        OutboxCleanerScheduler scheduler = schedulerOf(List.of(failingHelper, nextHelper));

        //when
        scheduler.deleteOldOutboxMessages();

        //then
        then(nextHelper).should().deleteOlderThan(any(ZonedDateTime.class));
    }

    private OutboxCleanerScheduler schedulerOf(List<OutboxHelperSupport<?>> helpers) {
        OutboxCleanerScheduler scheduler = new OutboxCleanerScheduler(helpers);
        ReflectionTestUtils.setField(scheduler, "deleteTtl", 3L);
        return scheduler;
    }

}
