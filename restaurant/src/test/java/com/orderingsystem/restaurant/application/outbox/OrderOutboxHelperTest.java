package com.orderingsystem.restaurant.application.outbox;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.common.outbox.OutboxPayloadSerializationException;
import com.orderingsystem.common.outbox.OutboxPayloadSerializer;
import com.orderingsystem.restaurant.application.outbox.order.OrderOutboxHelper;
import com.orderingsystem.restaurant.application.outbox.order.model.OrderEventPayload;
import com.orderingsystem.restaurant.domain.model.outbox.OrderOutbox;
import com.orderingsystem.restaurant.domain.repository.outbox.OrderOutboxRepository;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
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
                .orderApprovalStatus(OrderApprovalStatus.APPROVED)
                .createdAt(ZonedDateTime.now())
                .processedAt(ZonedDateTime.now())
                .type(ORDER_SAGA_NAME)
                .payload("payload")
                .build();

        given(orderOutboxRepository.existsByTypeAndSagaIdAndOrderApprovalStatus(
                anyString(), any(), any())).willReturn(true);

        // when
        orderOutboxHelper.save(existingOutbox);

        // then
        verify(orderOutboxRepository, never()).save(any());
    }

    @DisplayName("OrderEventPayload 직렬화 실패 시 예외를 던진다.")
    @Test
    void shouldThrowAndNotSave_whenPayloadSerializationFails() throws JsonProcessingException {
        //given
        OrderEventPayload payload = OrderEventPayload.builder()
                .orderId(UUID.randomUUID().toString())
                .restaurantId(UUID.randomUUID().toString())
                .createdAt(ZonedDateTime.now())
                .orderApprovalStatus(OrderApprovalStatus.APPROVED.toString())
                .failureMessages(new ArrayList<>())
                .build();

        given(outboxPayloadSerializer.serialize(any())).willThrow(
                new OutboxPayloadSerializationException("Outbox payload 직렬화에 실패했습니다.", new RuntimeException()));

        //when, then
        assertThatThrownBy(() -> orderOutboxHelper.saveOrderOutboxMessage(
                payload, OrderApprovalStatus.APPROVED, UUID.randomUUID()))
                .isInstanceOf(OutboxPayloadSerializationException.class)
                .hasMessageContaining("Outbox payload 직렬화에 실패했습니다.");

        then(orderOutboxRepository).should(never()).save(any());
    }

    @DisplayName("정해진 threshold보다 짧은 시간 동안 저장된 Outbox 메시지를 삭제한다.")
    @Test
    void shouldDeleteOutboxMessagesStoredShorterThanThreshold() {
        // given
        ZonedDateTime threshold = ZonedDateTime.now().minusDays(3);
        given(orderOutboxRepository.deleteOrderThan(threshold)).willReturn(5);

        // when
        int deleted = orderOutboxHelper.deleteOlderThan(threshold);

        // then
        assertThat(deleted).isEqualTo(5);
    }

}
