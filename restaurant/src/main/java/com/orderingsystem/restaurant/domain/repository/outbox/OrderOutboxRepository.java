package com.orderingsystem.restaurant.domain.repository.outbox;

import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.restaurant.domain.model.outbox.OrderOutbox;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public interface OrderOutboxRepository extends OutboxRepository<OrderOutbox> {

    boolean existsByTypeAndSagaIdAndOrderApprovalStatus(String type, UUID sagaId,
                                                        OrderApprovalStatus orderApprovalStatus);

}
