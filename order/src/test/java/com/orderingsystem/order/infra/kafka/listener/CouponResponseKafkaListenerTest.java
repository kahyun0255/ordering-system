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
import com.orderingsystem.order.application.OrderCouponSagaCoordinator;
import com.orderingsystem.order.infra.kafka.message.CouponResponseDebeziumMessage;
import com.orderingsystem.order.infra.kafka.message.CouponResponseMessage;
import com.orderingsystem.persistence.MySqlErrorCodes;
import com.orderingsystem.persistence.SqlStates;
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
class CouponResponseKafkaListenerTest {

    private static final String MESSAGE = "message";
    private static final String PAYLOAD = "payload";
    private static final List<String> TWO_MESSAGES = List.of(MESSAGE, MESSAGE);
    private static final List<String> TWO_KEYS = List.of("key", "key");
    private static final List<Integer> TWO_PARTITIONS = List.of(0, 0);
    private static final List<Long> TWO_OFFSETS = List.of(0L, 1L);

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private OrderCouponSagaCoordinator orderCouponSagaCoordinator;

    @InjectMocks
    private CouponResponseKafkaListener couponResponseKafkaListener;

    @Test
    @DisplayName("두 번째 메시지에서 낙관적 락 재시도가 모두 소진되면 실패 인덱스 1을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedExceptionWithFailedIndex_whenOptimisticLockingFailureIsExhausted()
            throws Exception {
        //given
        givenSucceededCouponResponse();
        willDoNothing()
                .willThrow(new OptimisticLockingFailureException("version conflict"))
                .given(orderCouponSagaCoordinator).process(any());

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> couponResponseKafkaListener.receive(TWO_MESSAGES, TWO_KEYS, TWO_PARTITIONS, TWO_OFFSETS));

        //then
        assertThat(exception.getIndex()).isEqualTo(1);
        assertThat(exception).hasCauseInstanceOf(OptimisticLockingFailureException.class);
        then(orderCouponSagaCoordinator).should(times(2)).process(any());
    }

    @Test
    @DisplayName("Json 파싱에 실패하면 메시지를 버리지 않고 실패 인덱스 0을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedException_whenJsonParsingFails() throws Exception {
        //given
        given(objectMapper.readValue(MESSAGE, CouponResponseDebeziumMessage.class))
                .willThrow(new JsonProcessingException("invalid json") {
                });

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> couponResponseKafkaListener.receive(List.of(MESSAGE), List.of("key"), List.of(0), List.of(0L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(0);
        assertThat(exception).hasCauseInstanceOf(JsonProcessingException.class);
        then(orderCouponSagaCoordinator).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("유니크 제약 위반(1062)이 나면 이미 처리된 메시지로 보고 건너뛴 뒤 다음 메시지를 처리한다")
    void shouldSkipMessageAndProcessNext_whenDuplicateKeyViolationOccurs() throws Exception {
        //given
        givenSucceededCouponResponse();
        willThrow(new DataIntegrityViolationException("duplicate key",
                new SQLException("Duplicate entry", SqlStates.INTEGRITY_CONSTRAINT_VIOLATION,
                        MySqlErrorCodes.DUPLICATE_ENTRY)))
                .willDoNothing()
                .given(orderCouponSagaCoordinator).process(any());

        //when, then
        assertThatCode(() -> couponResponseKafkaListener.receive(TWO_MESSAGES, TWO_KEYS, TWO_PARTITIONS, TWO_OFFSETS))
                .doesNotThrowAnyException();
        then(orderCouponSagaCoordinator).should(times(2)).process(any());
    }

    private void givenSucceededCouponResponse() throws Exception {
        CouponResponseDebeziumMessage debeziumMessage = mock(CouponResponseDebeziumMessage.class);
        CouponResponseDebeziumMessage.Payload after = mock(CouponResponseDebeziumMessage.Payload.class);

        given(objectMapper.readValue(MESSAGE, CouponResponseDebeziumMessage.class)).willReturn(debeziumMessage);
        given(debeziumMessage.getOp()).willReturn(DebeziumOp.CREATE.getValue());
        given(debeziumMessage.getAfter()).willReturn(after);
        given(after.getPayload()).willReturn(PAYLOAD);
        given(after.getId()).willReturn(UUID.randomUUID().toString());
        given(objectMapper.readValue(PAYLOAD, CouponResponseMessage.class)).willReturn(
                succeededCouponResponseMessage());
    }

    private CouponResponseMessage succeededCouponResponseMessage() {
        return CouponResponseMessage.builder()
                .orderId(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .sagaId(UUID.randomUUID())
                .createdAt(OffsetDateTime.now())
                .issuedCouponId(List.of(1L))
                .updatedCount(1)
                .failureMessages(List.of())
                .build();
    }

}
