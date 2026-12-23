package com.orderingsystem.application.outbox;

import static com.orderingsystem.common.saga.SagaConstants.USER_CREATED_NAME;
import static com.orderingsystem.common.saga.SagaConstants.USER_DELETE_NAME;

import com.orderingsystem.application.outbox.model.UserCreatedEventPayload;
import com.orderingsystem.application.outbox.model.UserDeletedEventPayload;
import com.orderingsystem.common.domain.status.UserType;
import com.orderingsystem.common.outbox.OutboxHelperSupport;
import com.orderingsystem.common.outbox.OutboxPayloadSerializer;
import com.orderingsystem.domain.model.outbox.UserOutbox;
import com.orderingsystem.domain.repository.outbox.UserOutboxRepository;
import java.time.ZonedDateTime;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class UserOutboxHelper extends OutboxHelperSupport<UserOutbox> {

    private final UserOutboxRepository userOutboxRepository;

    public UserOutboxHelper(UserOutboxRepository userOutboxRepository, OutboxPayloadSerializer outboxPayloadSerializer) {
        super(userOutboxRepository, outboxPayloadSerializer);
        this.userOutboxRepository = userOutboxRepository;
    }

    @Override
    public String getOutboxName() {
        return "User UserOutbox";
    }

    @Override
    protected boolean isAlreadySaved(UserOutbox outbox) {
        return userOutboxRepository.existsByTypeAndEventId(USER_CREATED_NAME, outbox.getEventId());
    }

    @Override
    protected String describeKey(UserOutbox outbox) {
        return "Event Id : " + outbox.getEventId();
    }

    @Transactional
    public void saveUserOutboxMessage(UserCreatedEventPayload userCreatedEventPayload, UUID eventId,
                                      UserType userType) {
        save(UserOutbox.builder()
                .id(UUID.randomUUID())
                .eventId(eventId)
                .createdAt(userCreatedEventPayload.getCreatedAt())
                .type(USER_CREATED_NAME)
                .userType(userType)
                .payload(createPayload(userCreatedEventPayload))
                .build());
    }

    @Transactional
    public void deleteUserOutboxMessage(UserDeletedEventPayload userDeletedEventPayload,
                                        UUID eventId, UserType userType) {
        save(UserOutbox.builder()
                .id(UUID.randomUUID())
                .eventId(eventId)
                .createdAt(ZonedDateTime.now())
                .type(USER_DELETE_NAME)
                .userType(userType)
                .payload(createPayload(userDeletedEventPayload))
                .build());
    }

}
