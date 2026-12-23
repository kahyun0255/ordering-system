package com.orderingsystem.order.application.outbox.restaurant;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;

import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.outbox.OutboxHelperSupport;
import com.orderingsystem.common.outbox.OutboxPayloadSerializer;
import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.outbox.restaurant.model.RestaurantAcceptEventPayload;
import com.orderingsystem.order.domain.model.outbox.RestaurantAcceptOutbox;
import com.orderingsystem.order.domain.repository.outbox.RestaurantAcceptOutboxRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class RestaurantAcceptOutboxHelper extends OutboxHelperSupport<RestaurantAcceptOutbox> {

    private final RestaurantAcceptOutboxRepository restaurantAcceptOutboxRepository;

    public RestaurantAcceptOutboxHelper(OutboxRepository<RestaurantAcceptOutbox> outboxRepository,
                                        OutboxPayloadSerializer outboxPayloadSerializer,
                                        RestaurantAcceptOutboxRepository restaurantAcceptOutboxRepository) {
        super(outboxRepository, outboxPayloadSerializer);
        this.restaurantAcceptOutboxRepository = restaurantAcceptOutboxRepository;
    }


    @Override
    public String getOutboxName() {
        return "Order RestaurantAcceptOutbox";
    }

    @Override
    protected boolean isAlreadySaved(RestaurantAcceptOutbox outbox) {
        return restaurantAcceptOutboxRepository.existsByTypeAndSagaIdAndOrderStatusAndSagaStatus(ORDER_SAGA_NAME,
                outbox.getSagaId(), outbox.getOrderStatus(), outbox.getSagaStatus());
    }

    @Override
    protected String describeKey(RestaurantAcceptOutbox outbox) {
        return "Saga Id : " + outbox.getSagaId() + ", Saga Status : " + outbox.getSagaStatus() + ", Order Status : "
                + outbox.getOrderStatus();
    }

    @Transactional
    public void saveRestaurantAcceptOutboxMessage(RestaurantAcceptEventPayload restaurantAcceptEventPayload,
                                                  OrderStatus orderStatus, SagaStatus sagaStatus,
                                                  UUID sagaId) {
        save(RestaurantAcceptOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .createdAt(restaurantAcceptEventPayload.getCreatedAt())
                .type(ORDER_SAGA_NAME)
                .payload(createPayload(restaurantAcceptEventPayload))
                .orderStatus(orderStatus)
                .sagaStatus(sagaStatus)
                .build());
    }

    public Optional<RestaurantAcceptOutbox> getRestaurantAcceptOutboxBySagaIdAndSagaStatus(UUID sagaId,
                                                                                           SagaStatus sagaStatus) {
        return restaurantAcceptOutboxRepository.findByTypeAndSagaIdAndSagaStatus(ORDER_SAGA_NAME, sagaId, sagaStatus);
    }

}
