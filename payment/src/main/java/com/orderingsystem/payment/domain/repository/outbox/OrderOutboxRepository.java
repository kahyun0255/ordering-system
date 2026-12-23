package com.orderingsystem.payment.domain.repository.outbox;

import com.orderingsystem.common.domain.status.PaymentStatus;
import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.payment.domain.model.outbox.OrderOutbox;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public interface OrderOutboxRepository extends OutboxRepository<OrderOutbox> {
    Optional<OrderOutbox> findByTypeAndSagaIdAndPaymentStatus(String type, UUID sagaId,
                                                              PaymentStatus paymentStatus);

    boolean existsByTypeAndSagaIdAndPaymentStatus(String type, UUID sagaId, PaymentStatus paymentStatus);

    boolean existsByTypeAndSagaIdAndPaymentStatusIn(String type, UUID sagaId, Collection<PaymentStatus> paymentStatuses);

}
