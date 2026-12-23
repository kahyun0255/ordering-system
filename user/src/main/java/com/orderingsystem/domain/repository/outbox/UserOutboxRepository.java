package com.orderingsystem.domain.repository.outbox;

import com.orderingsystem.common.outbox.OutboxRepository;
import com.orderingsystem.domain.model.outbox.UserOutbox;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public interface UserOutboxRepository extends OutboxRepository<UserOutbox> {

    boolean existsByTypeAndEventId(String type, UUID eventId);

}
