package com.orderingsystem.order.infra.kafka.listener;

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
import com.orderingsystem.order.application.CustomerService;
import com.orderingsystem.order.infra.kafka.message.CustomerMessage;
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
class CustomerKafkaListenerTest {

    private static final String MESSAGE = "message";

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private CustomerService customerService;

    @InjectMocks
    private CustomerKafkaListener customerKafkaListener;

    @Test
    @DisplayName("두 번째 고객 생성 메시지에서 낙관적 락 충돌이 나면 실패 인덱스 1을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedExceptionWithFailedIndex_whenOptimisticLockingFailureOccurs()
            throws Exception {
        //given
        given(objectMapper.readValue(MESSAGE, CustomerMessage.class)).willReturn(CustomerMessage.builder()
                .id(UUID.randomUUID())
                .username("customer")
                .createdAt(Instant.now())
                .type(OutboxEventOperation.INSERT.name())
                .build());
        willDoNothing()
                .willThrow(new OptimisticLockingFailureException("version conflict"))
                .given(customerService).createCustomer(any());

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> customerKafkaListener.receive(List.of(MESSAGE, MESSAGE), List.of("key", "key"),
                        List.of(0, 0), List.of(0L, 1L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(1);
        assertThat(exception).hasCauseInstanceOf(OptimisticLockingFailureException.class);
        then(customerService).should(times(2)).createCustomer(any());
    }

    @Test
    @DisplayName("Json 파싱에 실패하면 메시지를 버리지 않고 실패 인덱스 0을 담은 BatchListenerFailedException을 던진다")
    void shouldThrowBatchListenerFailedException_whenJsonParsingFails() throws Exception {
        //given
        given(objectMapper.readValue(MESSAGE, CustomerMessage.class))
                .willThrow(new JsonProcessingException("invalid json") {});

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> customerKafkaListener.receive(List.of(MESSAGE), List.of("key"), List.of(0), List.of(0L)));

        //then
        assertThat(exception.getIndex()).isEqualTo(0);
        assertThat(exception).hasCauseInstanceOf(JsonProcessingException.class);
        then(customerService).shouldHaveNoInteractions();
    }

}
