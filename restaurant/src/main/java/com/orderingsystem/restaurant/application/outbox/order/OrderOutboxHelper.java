package com.orderingsystem.restaurant.application.outbox.order;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;

import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.common.outbox.OutboxHelperSupport;
import com.orderingsystem.common.outbox.OutboxPayloadSerializer;
import com.orderingsystem.restaurant.application.outbox.order.model.OrderEventPayload;
import com.orderingsystem.restaurant.domain.model.outbox.OrderOutbox;
import com.orderingsystem.restaurant.domain.repository.outbox.OrderOutboxRepository;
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
        return "Restaurant OrderOutbox";
    }

    @Override
    protected boolean isAlreadySaved(OrderOutbox outbox) {
        return orderOutboxRepository.existsByTypeAndSagaIdAndOrderApprovalStatus(ORDER_SAGA_NAME, outbox.getSagaId(),
                outbox.getOrderApprovalStatus());
    }

    @Override
    protected String describeKey(OrderOutbox outbox) {
        return "Saga Id : " + outbox.getSagaId() + ", Order Approval Status : " + outbox.getOrderApprovalStatus();
    }

    @Transactional
    public void saveOrderOutboxMessage(OrderEventPayload orderEventPayload, OrderApprovalStatus status, UUID sagaId) {
        save(OrderOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .createdAt(orderEventPayload.getCreatedAt())
                .processedAt(ZonedDateTime.now())
                .type(ORDER_SAGA_NAME)
                .payload(createPayload(orderEventPayload))
                .orderApprovalStatus(status)
                .build());
    }

}
