package com.orderingsystem.payment.infra.kafka.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.domain.status.PaymentOrderStatus;
import com.orderingsystem.payment.application.PaymentService;
import com.orderingsystem.payment.application.dto.request.PaymentRequest;
import com.orderingsystem.payment.application.exception.PaymentApplicationException;
import com.orderingsystem.payment.infra.kafka.message.PaymentRequestDebeziumMessage;
import com.orderingsystem.payment.infra.kafka.message.PaymentRequestMessage;
import com.orderingsystem.persistence.MySqlErrorCodes;
import com.orderingsystem.persistence.SqlStates;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;

@ExtendWith(MockitoExtension.class)
class PaymentRequestKafkaListenerTest {

    private static final String MESSAGE = "message";
    private static final String PAYLOAD = "payload";
    private static final UUID MESSAGE_ID = UUID.randomUUID();

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private PaymentService paymentService;

    @InjectMocks
    private PaymentRequestKafkaListener paymentRequestKafkaListener;

    private PaymentRequestDebeziumMessage debeziumMessage;
    private PaymentRequestDebeziumMessage.Payload after;

    @BeforeEach
    void setUp() throws Exception {
        debeziumMessage = mock(PaymentRequestDebeziumMessage.class);
        after = mock(PaymentRequestDebeziumMessage.Payload.class);

        given(objectMapper.readValue(MESSAGE, PaymentRequestDebeziumMessage.class)).willReturn(debeziumMessage);
        given(debeziumMessage.getOp()).willReturn(DebeziumOp.CREATE.getValue());
        given(debeziumMessage.getAfter()).willReturn(after);
        given(after.getPayload()).willReturn(PAYLOAD);
        given(after.getId()).willReturn(MESSAGE_ID.toString());
        given(objectMapper.readValue(PAYLOAD, PaymentRequestMessage.class)).willReturn(rollbackRequestMessage());
    }

    @Test
    @DisplayName("결제 rollback 메시지의 order_status가 REJECTING이면 REJECTING으로 cancelPayment를 호출한다")
    void shouldCallCancelPaymentWithRejecting_whenOrderStatusIsRejecting() {
        //given
        given(after.getOrderStatus()).willReturn(OrderStatus.REJECTING.name());

        //when
        paymentRequestKafkaListener.receive(MESSAGE, "key", 0, 0L);

        //then
        then(paymentService).should().cancelPayment(any(PaymentRequest.class), eq(OrderStatus.REJECTING));
    }

    @Test
    @DisplayName("결제 rollback 메시지의 order_status가 CANCELLING이면 CANCELLING으로 cancelPayment를 호출한다")
    void shouldCallCancelPaymentWithCancelling_whenOrderStatusIsCancelling() {
        //given
        given(after.getOrderStatus()).willReturn(OrderStatus.CANCELLING.name());

        //when
        paymentRequestKafkaListener.receive(MESSAGE, "key", 0, 0L);

        //then
        then(paymentService).should().cancelPayment(any(PaymentRequest.class), eq(OrderStatus.CANCELLING));
    }

    @Test
    @DisplayName("결제 rollback 메시지에 order_status가 없으면 PaymentApplicationException을 던지고 cancelPayment를 호출하지 않는다")
    void shouldThrowPaymentApplicationException_whenOrderStatusIsMissing() {
        //given
        given(after.getOrderStatus()).willReturn(null);

        //when, then
        assertThatThrownBy(() -> paymentRequestKafkaListener.receive(MESSAGE, "key", 0, 0L))
                .isInstanceOf(PaymentApplicationException.class)
                .hasMessageStartingWith("결제 rollback 메시지에 order_status가 없습니다.");

        then(paymentService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("결제 취소 중 낙관적 락 충돌이 나면 예외를 삼키지 않고 PaymentApplicationException으로 감싸 던진다")
    void shouldThrowPaymentApplicationException_whenOptimisticLockingFailureOccurs() {
        //given
        given(after.getOrderStatus()).willReturn(OrderStatus.CANCELLING.name());
        willThrow(new OptimisticLockingFailureException("version conflict"))
                .given(paymentService).cancelPayment(any(PaymentRequest.class), eq(OrderStatus.CANCELLING));

        //when, then
        assertThatThrownBy(() -> paymentRequestKafkaListener.receive(MESSAGE, "key", 0, 0L))
                .isInstanceOf(PaymentApplicationException.class)
                .hasCauseInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    @DisplayName("결제 요청 payload Json 파싱에 실패하면 메시지를 버리지 않고 PaymentApplicationException으로 감싸 던진다")
    void shouldThrowPaymentApplicationException_whenPayloadJsonParsingFails() throws Exception {
        //given
        given(objectMapper.readValue(PAYLOAD, PaymentRequestMessage.class))
                .willThrow(new JsonProcessingException("invalid json") {});

        //when, then
        assertThatThrownBy(() -> paymentRequestKafkaListener.receive(MESSAGE, "key", 0, 0L))
                .isInstanceOf(PaymentApplicationException.class)
                .hasCauseInstanceOf(JsonProcessingException.class);
        then(paymentService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("MySQL 유니크 제약 위반(23000, 1062)이 나면 이미 처리된 메시지로 보고 예외 없이 건너뛴다")
    void shouldSkipMessage_whenMySqlDuplicateEntryOccurs() {
        //given
        given(after.getOrderStatus()).willReturn(OrderStatus.CANCELLING.name());
        willThrow(new DataIntegrityViolationException("duplicate key",
                new SQLException("Duplicate entry", SqlStates.INTEGRITY_CONSTRAINT_VIOLATION,
                        MySqlErrorCodes.DUPLICATE_ENTRY)))
                .given(paymentService).cancelPayment(any(PaymentRequest.class), eq(OrderStatus.CANCELLING));

        //when, then
        assertThatCode(() -> paymentRequestKafkaListener.receive(MESSAGE, "key", 0, 0L))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("표준 SQLState(23505) 유니크 제약 위반이 나도 이미 처리된 메시지로 보고 예외 없이 건너뛴다")
    void shouldSkipMessage_whenStandardUniqueViolationOccurs() {
        //given
        given(after.getOrderStatus()).willReturn(OrderStatus.CANCELLING.name());
        willThrow(new DataIntegrityViolationException("duplicate key",
                new SQLException("Unique index or primary key violation", SqlStates.UNIQUE_VIOLATION, 23505)))
                .given(paymentService).cancelPayment(any(PaymentRequest.class), eq(OrderStatus.CANCELLING));

        //when, then
        assertThatCode(() -> paymentRequestKafkaListener.receive(MESSAGE, "key", 0, 0L))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Debezium 메시지의 outbox 행 id를 결제 취소 요청의 메시지 id로 넘긴다")
    void shouldPassOutboxRowIdAsMessageId_whenCancellingPayment() {
        //given
        given(after.getOrderStatus()).willReturn(OrderStatus.CANCELLING.name());
        ArgumentCaptor<PaymentRequest> captor = ArgumentCaptor.forClass(PaymentRequest.class);

        //when
        paymentRequestKafkaListener.receive(MESSAGE, "key", 0, 0L);

        //then
        then(paymentService).should().cancelPayment(captor.capture(), eq(OrderStatus.CANCELLING));
        assertThat(captor.getValue().getId()).isEqualTo(MESSAGE_ID);
    }

    private PaymentRequestMessage rollbackRequestMessage() {
        return PaymentRequestMessage.builder()
                .sagaId(UUID.randomUUID())
                .orderId(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .price(new BigDecimal("25.00"))
                .createdAt(OffsetDateTime.now())
                .paymentOrderStatus(PaymentOrderStatus.CANCELLED)
                .failureMessage(List.of())
                .build();
    }

}
