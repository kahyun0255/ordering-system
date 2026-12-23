package com.orderingsystem.order.domain.repository.outbox;

import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.domain.model.outbox.CouponOutbox;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public interface CouponOutboxRepository extends OutboxRepository<CouponOutbox> {

    Optional<CouponOutbox> findByTypeAndSagaIdAndSagaStatusIn(String type, UUID sagaId,
                                                              List<SagaStatus> sagaStatuses);

    boolean existsByTypeAndSagaIdAndSagaStatus(String type, UUID sagaId, SagaStatus sagaStatus);

}
