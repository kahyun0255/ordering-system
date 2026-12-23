package com.orderingsystem.coupon.domain.repository.outbox;

import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.coupon.domain.model.outbox.OrderOutbox;
import java.util.UUID;

public interface OrderOutboxRepository extends OutboxRepository<OrderOutbox> {

    boolean existsByTypeAndSagaIdAndSagaStatus(String type, UUID sagaId, SagaStatus sagaStatus);

}
