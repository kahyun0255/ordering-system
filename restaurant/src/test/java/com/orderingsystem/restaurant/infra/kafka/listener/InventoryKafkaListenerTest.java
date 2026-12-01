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
import com.orderingsystem.common.saga.SagaConstants;
import com.orderingsystem.restaurant.application.InventoryFacade;
import com.orderingsystem.restaurant.infra.kafka.message.InventoryRequestDebeziumMessage;
import com.orderingsystem.restaurant.infra.kafka.message.InventoryRequestMessage;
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
class InventoryKafkaListenerTest {

    private static final String MESSAGE = "message";
    private static final String PAYLOAD = "payload";

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private InventoryFacade inventoryFacade;

    @InjectMocks
    private InventoryKafkaListener inventoryKafkaListener;

    @Test
    @DisplayName("두 번째 재고 보상 메시지에서 낙관적 락 충돌이 나면 실패 인덱스 1을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedExceptionWithFailedIndex_whenOptimisticLockingFailureOccurs()
            throws Exception {
        //given
        InventoryRequestDebeziumMessage debeziumMessage = mock(InventoryRequestDebeziumMessage.class);
        InventoryRequestDebeziumMessage.Payload after = mock(InventoryRequestDebeziumMessage.Payload.class);
        given(objectMapper.readValue(MESSAGE, InventoryRequestDebeziumMessage.class)).willReturn(debeziumMessage);
        given(debeziumMessage.getOp()).willReturn(DebeziumOp.CREATE.getValue());
        given(debeziumMessage.getAfter()).willReturn(after);
        given(after.getPayload()).willReturn(PAYLOAD);
        given(after.getId()).willReturn(UUID.randomUUID().toString());
        given(objectMapper.readValue(PAYLOAD, InventoryRequestMessage.class)).willReturn(InventoryRequestMessage.builder()
                .orderId(UUID.randomUUID())
                .sagaId(UUID.randomUUID())
                .restaurantId(UUID.randomUUID())
                .createdAt(Instant.now())
                .type(SagaConstants.INVENTORY_COMPENSATE)
                .failureMessage(List.of())
                .products(List.of())
                .build());
        willDoNothing()
                .willThrow(new OptimisticLockingFailureException("version conflict"))
                .given(inventoryFacade).cancelByState(any());

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> inventoryKafkaListener.receive(List.of(MESSAGE, MESSAGE), List.of("key", "key"),
                        List.of(0, 0), List.of(0L, 1L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(1);
        assertThat(exception).hasCauseInstanceOf(OptimisticLockingFailureException.class);
        then(inventoryFacade).should(times(2)).cancelByState(any());
    }

    @Test
    @DisplayName("Json 파싱에 실패하면 RuntimeException 대신 실패 인덱스 0을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedException_whenJsonParsingFails() throws Exception {
        //given
        given(objectMapper.readValue(MESSAGE, InventoryRequestDebeziumMessage.class))
                .willThrow(new JsonProcessingException("invalid json") {});

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> inventoryKafkaListener.receive(List.of(MESSAGE), List.of("key"), List.of(0), List.of(0L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(0);
        assertThat(exception).hasCauseInstanceOf(JsonProcessingException.class);
        then(inventoryFacade).shouldHaveNoInteractions();
    }

}
