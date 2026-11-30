package com.orderingsystem.restaurant.infra.scheduler;

import com.orderingsystem.restaurant.application.InventoryFacade;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@ConditionalOnProperty(prefix = "stock.reserve.expire", name = "enabled", havingValue = "true")
@Component
@RequiredArgsConstructor
@Slf4j
public class ReservationExpiryScheduler {

    private final InventoryFacade inventoryFacade;

    @Value("${stock.reserve.expire.batch-size}")
    private int batchSize;

    @Scheduled(cron = "${stock.reserve.expire.cron}")
    public void releaseExpiredReservations() {
        int releasedCount = inventoryFacade.releaseExpiredReservations(Instant.now().getEpochSecond(), batchSize);

        if (releasedCount > 0) {
            log.info("유효 시간이 지난 재고 예약 {}건의 해제를 처리했습니다.", releasedCount);
        }
    }

}
