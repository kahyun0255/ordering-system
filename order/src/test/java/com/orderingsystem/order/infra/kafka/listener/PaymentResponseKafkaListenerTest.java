package com.orderingsystem.order.infra.kafka.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.common.domain.status.PaymentStatus;
import com.orderingsystem.order.application.OrderPaymentSagaCoordinator;
import com.orderingsystem.order.application.OrderRestaurantApprovalService;
import com.orderingsystem.order.infra.kafka.message.PaymentResponseDebeziumMessage;
import com.orderingsystem.order.infra.kafka.message.PaymentResponseMessage;
import com.orderingsystem.persistence.MySqlErrorCodes;
import com.orderingsystem.persistence.SqlStates;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.kafka.listener.BatchListenerFailedException;

@ExtendWith(MockitoExtension.class)
class PaymentResponseKafkaListenerTest {

    private static final String MESSAGE = "message";
    private static final String PAYLOAD = "payload";
    private static final List<String> TWO_MESSAGES = List.of(MESSAGE, MESSAGE);
    private static final List<String> TWO_KEYS = List.of("key", "key");
    private static final List<Integer> TWO_PARTITIONS = List.of(0, 0);
    private static final List<Long> TWO_OFFSETS = List.of(0L, 1L);

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private OrderPaymentSagaCoordinator orderPaymentSagaCoordinator;

    @Mock
    private OrderRestaurantApprovalService orderRestaurantApprovalService;

    @InjectMocks
    private PaymentResponseKafkaListener paymentResponseKafkaListener;

    @Test
    @DisplayName("두 번째 메시지에서 낙관적 락 재시도가 모두 소진되면 실패 인덱스 1을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedExceptionWithFailedIndex_whenOptimisticLockingFailureIsExhausted()
            throws Exception {
        //given
        givenCompletedPaymentResponse();
        willDoNothing()
                .willThrow(new OptimisticLockingFailureException("version conflict"))
                .given(orderPaymentSagaCoordinator).process(any());

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> paymentResponseKafkaListener.receive(TWO_MESSAGES, TWO_KEYS, TWO_PARTITIONS, TWO_OFFSETS));

        //then
        assertThat(exception.getIndex()).isEqualTo(1);
        assertThat(exception).hasCauseInstanceOf(OptimisticLockingFailureException.class);
        then(orderPaymentSagaCoordinator).should(times(2)).process(any());
    }

    @Test
    @DisplayName("Json 파싱에 실패하면 메시지를 버리지 않고 실패 인덱스 0을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedException_whenJsonParsingFails() throws Exception {
        //given
        given(objectMapper.readValue(MESSAGE, PaymentResponseDebeziumMessage.class))
                .willThrow(new JsonProcessingException("invalid json") {
                });

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> paymentResponseKafkaListener.receive(List.of(MESSAGE), List.of("key"), List.of(0), List.of(0L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(0);
        assertThat(exception).hasCauseInstanceOf(JsonProcessingException.class);
        then(orderPaymentSagaCoordinator).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("예상하지 못한 RuntimeException이 나면 실패 인덱스를 담은 BatchListenerFailedException으로 감싸서 던진다")
    void shouldThrowBatchListenerFailedException_whenUnexpectedExceptionOccurs() throws Exception {
        //given
        givenCompletedPaymentResponse();
        willThrow(new IllegalStateException("unexpected"))
                .given(orderPaymentSagaCoordinator).process(any());

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> paymentResponseKafkaListener.receive(TWO_MESSAGES, TWO_KEYS, TWO_PARTITIONS, TWO_OFFSETS));

        //then
        assertThat(exception.getIndex()).isEqualTo(0);
        assertThat(exception).hasCauseInstanceOf(IllegalStateException.class);
        then(orderPaymentSagaCoordinator).should(times(1)).process(any());
    }

    @Test
    @DisplayName("유니크 제약 위반(1062)이 나면 이미 처리된 메시지로 보고 건너뛴 뒤 다음 메시지를 처리한다")
    void shouldSkipMessageAndProcessNext_whenDuplicateKeyViolationOccurs() throws Exception {
        //given
        givenCompletedPaymentResponse();
        willThrow(duplicateKeyException())
                .willDoNothing()
                .given(orderPaymentSagaCoordinator).process(any());

        //when, then
        assertThatCode(() -> paymentResponseKafkaListener.receive(TWO_MESSAGES, TWO_KEYS, TWO_PARTITIONS, TWO_OFFSETS))
                .doesNotThrowAnyException();
        then(orderPaymentSagaCoordinator).should(times(2)).process(any());
    }

    private void givenCompletedPaymentResponse() throws Exception {
        PaymentResponseDebeziumMessage debeziumMessage = mock(PaymentResponseDebeziumMessage.class);
        PaymentResponseDebeziumMessage.Payload after = mock(PaymentResponseDebeziumMessage.Payload.class);

        given(objectMapper.readValue(MESSAGE, PaymentResponseDebeziumMessage.class)).willReturn(debeziumMessage);
        given(debeziumMessage.getOp()).willReturn(DebeziumOp.CREATE.getValue());
        given(debeziumMessage.getAfter()).willReturn(after);
        given(after.getPayload()).willReturn(PAYLOAD);
        given(after.getId()).willReturn(UUID.randomUUID().toString());
        given(objectMapper.readValue(PAYLOAD, PaymentResponseMessage.class)).willReturn(
                completedPaymentResponseMessage());
    }

    private PaymentResponseMessage completedPaymentResponseMessage() {
        return PaymentResponseMessage.builder()
                .sagaId(UUID.randomUUID())
                .paymentId(UUID.randomUUID())
                .orderId(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .price(new BigDecimal("25.00"))
                .createdAt(OffsetDateTime.now())
                .paymentStatus(PaymentStatus.COMPLETED.name())
                .failureMessages(List.of())
                .build();
    }

    private DataIntegrityViolationException duplicateKeyException() {
        return new DataIntegrityViolationException("duplicate key",
                new SQLException("Duplicate entry", SqlStates.INTEGRITY_CONSTRAINT_VIOLATION,
                        MySqlErrorCodes.DUPLICATE_ENTRY));
    }

}
