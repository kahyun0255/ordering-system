package com.orderingsystem.order.domain.repository.outbox;

import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.domain.model.outbox.ProductOutbox;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public interface ProductOutboxRepository extends OutboxRepository<ProductOutbox> {

    boolean existsByTypeAndSagaIdAndSagaStatus(String type, UUID sagaId, SagaStatus sagaStatus);

}
