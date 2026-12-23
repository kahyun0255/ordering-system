package com.orderingsystem.coupon.application.outbox.order;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;

import com.orderingsystem.common.outbox.OutboxHelperSupport;
import com.orderingsystem.common.outbox.OutboxPayloadSerializer;
import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.coupon.application.outbox.order.model.CouponOrderEventPayload;
import com.orderingsystem.coupon.domain.model.outbox.OrderOutbox;
import com.orderingsystem.coupon.domain.repository.outbox.OrderOutboxRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OrderOutboxHelper extends OutboxHelperSupport<OrderOutbox> {

    private final OrderOutboxRepository orderOutboxRepository;

    public OrderOutboxHelper(OutboxRepository<OrderOutbox> outboxRepository,
                             OutboxPayloadSerializer outboxPayloadSerializer,
                             OrderOutboxRepository orderOutboxRepository) {
        super(outboxRepository, outboxPayloadSerializer);
        this.orderOutboxRepository = orderOutboxRepository;
    }

    @Override
    public String getOutboxName() {
        return "Coupon OrderOutbox";
    }

    @Override
    protected boolean isAlreadySaved(OrderOutbox outbox) {
        return orderOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(ORDER_SAGA_NAME, outbox.getSagaId(),
                outbox.getSagaStatus());
    }

    @Override
    protected String describeKey(OrderOutbox outbox) {
        return "Saga Id : " + outbox.getSagaId() + ", Saga Status : " + outbox.getSagaStatus();
    }

    @Transactional
    public void saveOrderOutboxMessage(CouponOrderEventPayload couponOrderEventPayload, SagaStatus sagaStatus,
                                       UUID sagaId) {
        save(OrderOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .createdAt(couponOrderEventPayload.getCreatedAt())
                .type(ORDER_SAGA_NAME)
                .payload(createPayload(couponOrderEventPayload))
                .sagaStatus(sagaStatus)
                .build());
    }

}
