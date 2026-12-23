package com.orderingsystem.coupon.domain.repository.outbox;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;
import static org.assertj.core.api.Assertions.assertThat;

import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.coupon.domain.model.outbox.OrderOutbox;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class OrderOutboxRepositoryTest {

    @Autowired
    private OrderOutboxRepository orderOutboxRepository;

    @DisplayName("기준 시각보다 먼저 만들어진 order_outbox 행만 삭제한다.")
    @Test
    void shouldDeleteOnlyOutboxCreatedBeforeThreshold_whenDeletingOlderThan() {
        //given
        OrderOutbox oldOutbox = outboxCreatedAt(ZonedDateTime.now().minusDays(5));
        OrderOutbox recentOutbox = outboxCreatedAt(ZonedDateTime.now().minusDays(1));
        orderOutboxRepository.saveAllAndFlush(List.of(oldOutbox, recentOutbox));

        //when
        int deleted = orderOutboxRepository.deleteOrderThan(ZonedDateTime.now().minusDays(3));

        //then
        assertThat(deleted).isEqualTo(1);
        assertThat(orderOutboxRepository.findAll())
                .extracting(OrderOutbox::getId)
                .containsExactly(recentOutbox.getId());
    }

    private OrderOutbox outboxCreatedAt(ZonedDateTime createdAt) {
        return OrderOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(UUID.randomUUID())
                .createdAt(createdAt)
                .type(ORDER_SAGA_NAME)
                .payload("{}")
                .sagaStatus(SagaStatus.PROCESSING)
                .build();
    }

}
