package com.orderingsystem.restaurant.infra.kafka.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.Mockito.times;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.OutboxEventOperation;
import com.orderingsystem.restaurant.application.OwnerService;
import com.orderingsystem.restaurant.infra.kafka.message.RestaurantOwnerMessage;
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
class RestaurantOwnerKafkaListenerTest {

    private static final String MESSAGE = "message";

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private OwnerService ownerService;

    @InjectMocks
    private RestaurantOwnerKafkaListener restaurantOwnerKafkaListener;

    @Test
    @DisplayName("두 번째 오너 생성 메시지에서 낙관적 락 충돌이 나면 실패 인덱스 1을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedExceptionWithFailedIndex_whenOptimisticLockingFailureOccurs()
            throws Exception {
        //given
        given(objectMapper.readValue(MESSAGE, RestaurantOwnerMessage.class)).willReturn(RestaurantOwnerMessage.builder()
                .id(UUID.randomUUID())
                .username("owner")
                .createdAt(Instant.now())
                .type(OutboxEventOperation.INSERT.name())
                .build());
        willDoNothing()
                .willThrow(new OptimisticLockingFailureException("version conflict"))
                .given(ownerService).createOwner(any());

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> restaurantOwnerKafkaListener.receive(List.of(MESSAGE, MESSAGE), List.of("key", "key"),
                        List.of(0, 0), List.of(0L, 1L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(1);
        assertThat(exception).hasCauseInstanceOf(OptimisticLockingFailureException.class);
        then(ownerService).should(times(2)).createOwner(any());
    }

    @Test
    @DisplayName("Json 파싱에 실패하면 RuntimeException 대신 실패 인덱스 0을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedException_whenJsonParsingFails() throws Exception {
        //given
        given(objectMapper.readValue(MESSAGE, RestaurantOwnerMessage.class))
                .willThrow(new JsonProcessingException("invalid json") {});

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> restaurantOwnerKafkaListener.receive(List.of(MESSAGE), List.of("key"), List.of(0), List.of(0L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(0);
        assertThat(exception).hasCauseInstanceOf(JsonProcessingException.class);
        then(ownerService).shouldHaveNoInteractions();
    }

}
