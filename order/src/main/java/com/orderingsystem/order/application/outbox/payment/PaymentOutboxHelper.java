package com.orderingsystem.order.application.outbox.payment;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;

import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.outbox.OutboxHelperSupport;
import com.orderingsystem.common.outbox.OutboxPayloadSerializer;
import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.outbox.payment.model.OrderPaymentEventPayload;
import com.orderingsystem.order.domain.model.outbox.PaymentOutbox;
import com.orderingsystem.order.domain.repository.outbox.PaymentOutboxRepository;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class PaymentOutboxHelper extends OutboxHelperSupport<PaymentOutbox> {

    private final PaymentOutboxRepository paymentOutboxRepository;

    public PaymentOutboxHelper(OutboxRepository<PaymentOutbox> outboxRepository,
                               OutboxPayloadSerializer outboxPayloadSerializer,
                               PaymentOutboxRepository paymentOutboxRepository) {
        super(outboxRepository, outboxPayloadSerializer);
        this.paymentOutboxRepository = paymentOutboxRepository;
    }

    @Override
    public String getOutboxName() {
        return "Order PaymentOutbox";
    }

    @Override
    protected boolean isAlreadySaved(PaymentOutbox outbox) {
        return paymentOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(ORDER_SAGA_NAME, outbox.getSagaId(),
                outbox.getSagaStatus());
    }

    @Override
    protected String describeKey(PaymentOutbox outbox) {
        return "Saga Id : " + outbox.getSagaId() + ", Saga Status : " + outbox.getSagaStatus() + ", Order Status : "
                + outbox.getOrderStatus();
    }

    @Transactional
    public void savePaymentOutboxMessage(OrderPaymentEventPayload orderPaymentEventPayload, OrderStatus orderStatus,
                                         SagaStatus sagaStatus, UUID sagaId) {
        save(PaymentOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .createdAt(orderPaymentEventPayload.getCreatedAt())
                .type(ORDER_SAGA_NAME)
                .payload(createPayload(orderPaymentEventPayload))
                .orderStatus(orderStatus)
                .sagaStatus(sagaStatus)
                .build());
    }

    @Transactional
    public Optional<PaymentOutbox> getPaymentOutboxBySagaIdAndSagaStatus(UUID sagaId, SagaStatus... sagaStatus) {
        return paymentOutboxRepository.findByTypeAndSagaIdAndSagaStatusIn(ORDER_SAGA_NAME, sagaId,
                Arrays.asList(sagaStatus));
    }

}
