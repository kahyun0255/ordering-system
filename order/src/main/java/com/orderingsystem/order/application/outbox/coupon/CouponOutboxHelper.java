package com.orderingsystem.order.application.outbox.coupon;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;

import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.outbox.OutboxHelperSupport;
import com.orderingsystem.common.outbox.OutboxPayloadSerializer;
import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.outbox.coupon.model.OrderCouponEventPayload;
import com.orderingsystem.order.domain.model.outbox.CouponOutbox;
import com.orderingsystem.order.domain.repository.outbox.CouponOutboxRepository;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CouponOutboxHelper extends OutboxHelperSupport<CouponOutbox> {

    private final CouponOutboxRepository couponOutboxRepository;

    public CouponOutboxHelper(OutboxRepository<CouponOutbox> outboxRepository,
                              OutboxPayloadSerializer outboxPayloadSerializer,
                              CouponOutboxRepository couponOutboxRepository) {
        super(outboxRepository, outboxPayloadSerializer);
        this.couponOutboxRepository = couponOutboxRepository;
    }

    @Override
    public String getOutboxName() {
        return "Order CouponOutbox";
    }

    @Override
    protected boolean isAlreadySaved(CouponOutbox outbox) {
        return couponOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(ORDER_SAGA_NAME, outbox.getSagaId(),
                outbox.getSagaStatus());
    }

    @Override
    protected String describeKey(CouponOutbox outbox) {
        return "Saga Id : " + outbox.getSagaId() + ", Saga Status : " + outbox.getSagaStatus()
                + ", Order Status : " + outbox.getOrderStatus();
    }

    @Transactional
    public void saveCouponOutboxMessage(OrderCouponEventPayload orderCouponEventPayload, OrderStatus orderStatus,
                                        SagaStatus sagaStatus, UUID sagaId) {
        save(CouponOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .createdAt(orderCouponEventPayload.getCreatedAt())
                .type(ORDER_SAGA_NAME)
                .payload(createPayload(orderCouponEventPayload))
                .orderStatus(orderStatus)
                .sagaStatus(sagaStatus)
                .build());
    }


    @Transactional
    public Optional<CouponOutbox> getCouponOutboxBySagaIdAndSagaStatus(UUID sagaId, SagaStatus... sagaStatus) {
        return couponOutboxRepository.findByTypeAndSagaIdAndSagaStatusIn(ORDER_SAGA_NAME, sagaId,
                Arrays.asList(sagaStatus));
    }

}
