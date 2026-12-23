package com.orderingsystem.order.domain.repository.outbox;

import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.domain.model.outbox.PaymentOutbox;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public interface PaymentOutboxRepository extends OutboxRepository<PaymentOutbox> {

    boolean existsByTypeAndSagaIdAndSagaStatus(String type, UUID sagaId, SagaStatus sagaStatus);

}
