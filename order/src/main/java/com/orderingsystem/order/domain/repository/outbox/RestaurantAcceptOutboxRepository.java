package com.orderingsystem.order.domain.repository.outbox;

import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.domain.model.outbox.RestaurantAcceptOutbox;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public interface RestaurantAcceptOutboxRepository extends OutboxRepository<RestaurantAcceptOutbox> {

    boolean existsByTypeAndSagaIdAndOrderStatusAndSagaStatus(String type, UUID sagaId, OrderStatus orderStatus,
                                                             SagaStatus sagaStatus);

}
