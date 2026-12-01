package com.orderingsystem.restaurant.infra.kafka.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.restaurant.application.OrderAcceptService;
import com.orderingsystem.restaurant.infra.kafka.message.RestaurantAcceptRequestDebeziumMessage;
import com.orderingsystem.restaurant.infra.kafka.message.RestaurantAcceptRequestMessage;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.kafka.listener.BatchListenerFailedException;

@ExtendWith(MockitoExtension.class)
class RestaurantAcceptRequestKafkaListenerTest {

    private static final String MESSAGE = "message";
    private static final String PAYLOAD = "payload";

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private OrderAcceptService orderAcceptService;

    @InjectMocks
    private RestaurantAcceptRequestKafkaListener restaurantAcceptRequestKafkaListener;

    @Test
    @DisplayName("두 번째 주문 접수 메시지에서 낙관적 락 충돌이 나면 실패 인덱스 1을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedExceptionWithFailedIndex_whenOptimisticLockingFailureOccurs()
            throws Exception {
        //given
        RestaurantAcceptRequestDebeziumMessage debeziumMessage = mock(RestaurantAcceptRequestDebeziumMessage.class);
        RestaurantAcceptRequestDebeziumMessage.Payload after = mock(RestaurantAcceptRequestDebeziumMessage.Payload.class);
        given(objectMapper.readValue(MESSAGE, RestaurantAcceptRequestDebeziumMessage.class)).willReturn(debeziumMessage);
        given(debeziumMessage.getOp()).willReturn(DebeziumOp.CREATE.getValue());
        given(debeziumMessage.getAfter()).willReturn(after);
        given(after.getPayload()).willReturn(PAYLOAD);
        given(after.getId()).willReturn(UUID.randomUUID().toString());
        given(objectMapper.readValue(PAYLOAD, RestaurantAcceptRequestMessage.class))
                .willReturn(RestaurantAcceptRequestMessage.builder()
                        .sagaId(UUID.randomUUID())
                        .orderId(UUID.randomUUID())
                        .restaurantId(UUID.randomUUID())
                        .products(List.of())
                        .price(new BigDecimal("25.00"))
                        .createdAt(Instant.now())
                        .build());
        willDoNothing()
                .willThrow(new OptimisticLockingFailureException("version conflict"))
                .given(orderAcceptService).accept(any());

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> restaurantAcceptRequestKafkaListener.receive(List.of(MESSAGE, MESSAGE), List.of("key", "key"),
                        List.of(0, 0), List.of(0L, 1L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(1);
        assertThat(exception).hasCauseInstanceOf(OptimisticLockingFailureException.class);
        then(orderAcceptService).should(times(2)).accept(any());
    }

    @Test
    @DisplayName("Json 파싱에 실패하면 RuntimeException 대신 실패 인덱스 0을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedException_whenJsonParsingFails() throws Exception {
        //given
        given(objectMapper.readValue(MESSAGE, RestaurantAcceptRequestDebeziumMessage.class))
                .willThrow(new JsonProcessingException("invalid json") {});

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> restaurantAcceptRequestKafkaListener.receive(List.of(MESSAGE), List.of("key"),
                        List.of(0), List.of(0L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(0);
        assertThat(exception).hasCauseInstanceOf(JsonProcessingException.class);
        then(orderAcceptService).shouldHaveNoInteractions();
    }

}
