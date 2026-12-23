package com.orderingsystem.payment.application.outbox;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;

import com.orderingsystem.common.domain.status.PaymentStatus;
import com.orderingsystem.common.outbox.OutboxHelperSupport;
import com.orderingsystem.common.outbox.OutboxPayloadSerializer;
import com.orderingsystem.payment.application.outbox.model.OrderEventPayload;
import com.orderingsystem.payment.domain.model.outbox.OrderOutbox;
import com.orderingsystem.payment.domain.repository.outbox.OrderOutboxRepository;
import java.time.ZonedDateTime;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OrderOutboxHelper extends OutboxHelperSupport<OrderOutbox> {

    private final OrderOutboxRepository orderOutboxRepository;

    public OrderOutboxHelper(OrderOutboxRepository orderOutboxRepository,
                             OutboxPayloadSerializer outboxPayloadSerializer) {
        super(orderOutboxRepository, outboxPayloadSerializer);
        this.orderOutboxRepository = orderOutboxRepository;
    }

    @Override
    public String getOutboxName() {
        return "Payment OrderOutbox";
    }

    @Override
    protected boolean isAlreadySaved(OrderOutbox outbox) {
        return orderOutboxRepository.existsByTypeAndSagaIdAndPaymentStatus(ORDER_SAGA_NAME, outbox.getSagaId(),
                outbox.getPaymentStatus());
    }

    @Override
    protected String describeKey(OrderOutbox outbox) {
        return "Saga Id : " + outbox.getSagaId() + ", Payment Status : " + outbox.getPaymentStatus();
    }

    @Transactional
    public void saveOrderOutboxMessage(OrderEventPayload orderEventPayload, PaymentStatus paymentStatus, UUID sagaId) {
        save(OrderOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .processedAt(ZonedDateTime.now())
                .createdAt(orderEventPayload.getCreatedAt())
                .type(ORDER_SAGA_NAME)
                .payload(createPayload(orderEventPayload))
                .paymentStatus(paymentStatus)
                .build());
    }

}
