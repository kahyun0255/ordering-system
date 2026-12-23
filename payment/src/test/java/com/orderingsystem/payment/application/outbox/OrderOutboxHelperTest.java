package com.orderingsystem.payment.application.outbox;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.orderingsystem.common.domain.status.PaymentStatus;
import com.orderingsystem.common.outbox.OutboxPayloadSerializationException;
import com.orderingsystem.common.outbox.OutboxPayloadSerializer;
import com.orderingsystem.payment.application.outbox.model.OrderEventPayload;
import com.orderingsystem.payment.domain.model.outbox.OrderOutbox;
import com.orderingsystem.payment.domain.repository.outbox.OrderOutboxRepository;
import java.time.ZonedDateTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("test")
@SpringBootTest
class OrderOutboxHelperTest {

    @Mock
    private OrderOutboxRepository orderOutboxRepository;

    @InjectMocks
    private OrderOutboxHelper orderOutboxHelper;

    @Mock
    private OutboxPayloadSerializer outboxPayloadSerializer;

    @DisplayName("이미 저장된 Outbox 메시지가 존재하면 저장하지 않는다.")
    @Test
    void doNotSaveWhenOutboxMessageAlreadyExists() {
        // given
        UUID sagaId = UUID.randomUUID();
        OrderOutbox existingOutbox = OrderOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .paymentStatus(PaymentStatus.COMPLETED)
                .createdAt(ZonedDateTime.now())
                .processedAt(ZonedDateTime.now())
                .type(ORDER_SAGA_NAME)
                .payload("payload")
                .build();

        given(orderOutboxRepository.existsByTypeAndSagaIdAndPaymentStatus(
                anyString(), any(), any())).willReturn(true);

        // when
        orderOutboxHelper.save(existingOutbox);

        // then
        verify(orderOutboxRepository, never()).save(any());
    }

    @DisplayName("payload 직렬화에 실패하면 예외를 그대로 던지고 저장하지 않는다.")
    @Test
    void shouldThrowAndNotSave_whenPayloadSerializationFails() {
        //given
        OrderEventPayload payload = OrderEventPayload.builder()
                .paymentId(UUID.randomUUID().toString())
                .orderId(UUID.randomUUID().toString())
                .customerId(UUID.randomUUID().toString())
                .sagaId(UUID.randomUUID().toString())
                .build();

        given(outboxPayloadSerializer.serialize(any())).willThrow(
                new OutboxPayloadSerializationException("Outbox payload 직렬화에 실패했습니다.", new RuntimeException()));

        //when, then
        assertThatThrownBy(() -> orderOutboxHelper.saveOrderOutboxMessage(
                payload, PaymentStatus.COMPLETED, UUID.randomUUID()))
                .isInstanceOf(OutboxPayloadSerializationException.class);

        then(orderOutboxRepository).should(never()).save(any());
    }

}
