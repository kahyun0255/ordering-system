package com.orderingsystem.order.application.outbox.product;

import com.orderingsystem.common.outbox.OutboxHelperSupport;
import com.orderingsystem.common.outbox.OutboxPayloadSerializer;
import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.outbox.product.model.OrderProductEventPayload;
import com.orderingsystem.order.domain.model.outbox.ProductOutbox;
import com.orderingsystem.order.domain.repository.outbox.ProductOutboxRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class ProductOutboxHelper extends OutboxHelperSupport<ProductOutbox> {

    private final ProductOutboxRepository productOutboxRepository;

    public ProductOutboxHelper(OutboxRepository<ProductOutbox> outboxRepository,
                               OutboxPayloadSerializer outboxPayloadSerializer,
                               ProductOutboxRepository productOutboxRepository) {
        super(outboxRepository, outboxPayloadSerializer);
        this.productOutboxRepository = productOutboxRepository;
    }

    @Override
    public String getOutboxName() {
        return "Order ProductOutbox";
    }

    @Override
    protected boolean isAlreadySaved(ProductOutbox outbox) {
        return productOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(outbox.getType(), outbox.getSagaId(),
                outbox.getSagaStatus());
    }

    @Override
    protected String describeKey(ProductOutbox outbox) {
        return "Saga Id : " + outbox.getSagaId() + ", Saga Status : " + outbox.getSagaStatus();
    }

    @Transactional
    public void saveProductOutboxMessage(OrderProductEventPayload orderProductEventPayload, String type,
                                         SagaStatus sagaStatus, UUID sagaId) {
        save(ProductOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .createdAt(orderProductEventPayload.getCreatedAt())
                .type(type)
                .payload(createPayload(orderProductEventPayload))
                .sagaStatus(sagaStatus)
                .build());
    }

}
