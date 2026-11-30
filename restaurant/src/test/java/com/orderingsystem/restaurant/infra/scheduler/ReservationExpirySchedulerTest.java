package com.orderingsystem.restaurant.infra.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import com.orderingsystem.restaurant.application.InventoryFacade;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class ReservationExpirySchedulerTest {

    @Mock
    private InventoryFacade inventoryFacade;

    @InjectMocks
    private ReservationExpiryScheduler reservationExpiryScheduler;

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ReservationExpiryScheduler.class)
            .withBean(InventoryFacade.class, () -> mock(InventoryFacade.class))
            .withPropertyValues(
                    "stock.reserve.expire.batch-size=100",
                    "stock.reserve.expire.cron=-");

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(reservationExpiryScheduler, "batchSize", 100);
    }

    @DisplayName("스케줄러가 실행되면 현재 시각과 배치 크기로 만료된 예약 해제를 요청한다.")
    @Test
    void shouldRequestReleaseWithNowAndBatchSize_whenSchedulerRuns() {
        //given
        long before = Instant.now().getEpochSecond();
        ArgumentCaptor<Long> nowCaptor = ArgumentCaptor.forClass(Long.class);

        //when
        reservationExpiryScheduler.releaseExpiredReservations();

        //then
        long after = Instant.now().getEpochSecond();
        then(inventoryFacade).should().releaseExpiredReservations(nowCaptor.capture(), eq(100));
        assertThat(nowCaptor.getValue()).isBetween(before, after);
    }

    @DisplayName("stock.reserve.expire.enabled가 true이면 만료 스케줄러가 등록된다.")
    @Test
    void shouldRegisterScheduler_whenExpireIsEnabled() {
        //when, then
        contextRunner
                .withPropertyValues("stock.reserve.expire.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(ReservationExpiryScheduler.class));
    }

    @DisplayName("stock.reserve.expire.enabled 설정이 없으면 만료 스케줄러가 등록되지 않는다.")
    @Test
    void shouldNotRegisterScheduler_whenExpireEnabledPropertyIsMissing() {
        //when, then
        contextRunner
                .run(context -> assertThat(context).doesNotHaveBean(ReservationExpiryScheduler.class));
    }

    @DisplayName("stock.reserve.expire.enabled가 false이면 만료 스케줄러가 등록되지 않는다.")
    @Test
    void shouldNotRegisterScheduler_whenExpireIsDisabled() {
        //when, then
        contextRunner
                .withPropertyValues("stock.reserve.expire.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(ReservationExpiryScheduler.class));
    }

}
