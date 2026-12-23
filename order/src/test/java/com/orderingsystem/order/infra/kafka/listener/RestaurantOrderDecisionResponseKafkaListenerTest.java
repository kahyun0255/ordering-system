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
import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.order.application.OrderRestaurantAcceptService;
import com.orderingsystem.order.application.OrderRestaurantApprovalService;
import com.orderingsystem.order.infra.kafka.message.RestaurantOrderDecisionMessage;
import com.orderingsystem.order.infra.kafka.message.RestaurantResponseDebeziumMessage;
import com.orderingsystem.persistence.MySqlErrorCodes;
import com.orderingsystem.persistence.SqlStates;
import java.sql.SQLException;
import java.time.Instant;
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
class RestaurantOrderDecisionResponseKafkaListenerTest {

    private static final String MESSAGE = "message";
    private static final String PAYLOAD = "payload";

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private OrderRestaurantAcceptService orderRestaurantAcceptService;

    @Mock
    private OrderRestaurantApprovalService orderRestaurantApprovalService;

    @InjectMocks
    private RestaurantOrderDecisionResponseKafkaListener restaurantOrderDecisionResponseKafkaListener;

    @Test
    @DisplayName("두 번째 승인 메시지에서 낙관적 락 충돌이 나면 삼키지 않고 실패 인덱스 1을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedExceptionWithFailedIndex_whenOptimisticLockingFailureOccurs()
            throws Exception {
        //given
        givenApprovedDecisionMessage();
        willDoNothing()
                .willThrow(new OptimisticLockingFailureException("version conflict"))
                .given(orderRestaurantApprovalService).approve(any());

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> restaurantOrderDecisionResponseKafkaListener.receive(List.of(MESSAGE, MESSAGE),
                        List.of("key", "key"), List.of(0, 0), List.of(0L, 1L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(1);
        assertThat(exception).hasCauseInstanceOf(OptimisticLockingFailureException.class);
        then(orderRestaurantApprovalService).should(times(2)).approve(any());
    }

    @Test
    @DisplayName("Json 파싱에 실패하면 RuntimeException 대신 실패 인덱스 0을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedException_whenJsonParsingFails() throws Exception {
        //given
        given(objectMapper.readValue(MESSAGE, RestaurantResponseDebeziumMessage.class))
                .willThrow(new JsonProcessingException("invalid json") {});

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> restaurantOrderDecisionResponseKafkaListener.receive(List.of(MESSAGE), List.of("key"),
                        List.of(0), List.of(0L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(0);
        assertThat(exception).hasCauseInstanceOf(JsonProcessingException.class);
        then(orderRestaurantApprovalService).shouldHaveNoInteractions();
        then(orderRestaurantAcceptService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("유니크 제약 위반(중복 키)이 나면 이미 처리된 메시지로 보고 건너뛴 뒤 다음 메시지를 처리한다")
    void shouldSkipMessageAndProcessNext_whenDuplicateKeyViolationOccurs() throws Exception {
        //given
        givenApprovedDecisionMessage();
        willThrow(new DataIntegrityViolationException("duplicate key",
                new SQLException("Duplicate entry", SqlStates.INTEGRITY_CONSTRAINT_VIOLATION,
                        MySqlErrorCodes.DUPLICATE_ENTRY)))
                .willDoNothing()
                .given(orderRestaurantApprovalService).approve(any());

        //when, then
        assertThatCode(() -> restaurantOrderDecisionResponseKafkaListener.receive(List.of(MESSAGE, MESSAGE),
                List.of("key", "key"), List.of(0, 0), List.of(0L, 1L)))
                .doesNotThrowAnyException();
        then(orderRestaurantApprovalService).should(times(2)).approve(any());
    }

    private void givenApprovedDecisionMessage() throws Exception {
        RestaurantResponseDebeziumMessage debeziumMessage = mock(RestaurantResponseDebeziumMessage.class);
        RestaurantResponseDebeziumMessage.Payload after = mock(RestaurantResponseDebeziumMessage.Payload.class);

        given(objectMapper.readValue(MESSAGE, RestaurantResponseDebeziumMessage.class)).willReturn(debeziumMessage);
        given(debeziumMessage.getOp()).willReturn(DebeziumOp.CREATE.getValue());
        given(debeziumMessage.getAfter()).willReturn(after);
        given(after.getPayload()).willReturn(PAYLOAD);
        given(after.getSagaId()).willReturn(UUID.randomUUID().toString());
        given(after.getId()).willReturn(UUID.randomUUID().toString());
        given(objectMapper.readValue(PAYLOAD, RestaurantOrderDecisionMessage.class))
                .willReturn(RestaurantOrderDecisionMessage.builder()
                        .orderId(UUID.randomUUID())
                        .restaurantId(UUID.randomUUID())
                        .createdAt(Instant.now())
                        .orderApprovalStatus(OrderApprovalStatus.APPROVED)
                        .failureMessages(List.of())
                        .build());
    }

}
