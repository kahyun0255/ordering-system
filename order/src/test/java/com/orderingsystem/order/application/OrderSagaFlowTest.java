package com.orderingsystem.order.application;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;
import static org.assertj.core.api.Assertions.assertThat;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.response.PaymentResponse;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.outbox.PaymentOutbox;
import com.orderingsystem.order.domain.model.saga.OrderSaga;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.PaymentOutboxRepository;
import com.orderingsystem.order.domain.repository.saga.OrderSagaRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class OrderSagaFlowTest {

    @Autowired
    private OrderPaymentService orderPaymentService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentOutboxRepository paymentOutboxRepository;

    @Autowired
    private OrderSagaRepository orderSagaRepository;

    private final UUID sagaId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();

    @DisplayName("같은 sagaId로 결제 정방향·보상 outbox가 여러 행 있어도 결제 취소 응답을 정상 처리한다.")
    @Test
    void shouldRollbackPayment_whenMultiplePaymentOutboxRowsExistForSameSaga() {
        //given
        orderRepository.save(Order.builder()
                .id(orderId)
                .customerId(UUID.randomUUID())
                .restaurantId(UUID.randomUUID())
                .trackingId(UUID.randomUUID())
                .address(UUID.randomUUID())
                .price(new Money(new BigDecimal("1000.00")))
                .orderStatus(OrderStatus.CANCELLING)
                .items(List.of())
                .build());

        paymentOutboxRepository.saveAll(List.of(
                paymentOutbox(OrderStatus.PAID, SagaStatus.PROCESSING),
                paymentOutbox(OrderStatus.CANCELLING, SagaStatus.COMPENSATING)));

        OrderSaga orderSaga = OrderSaga.start(sagaId, orderId, false);
        orderSaga.updatePaymentStatus(SagaStatus.COMPENSATING);
        orderSagaRepository.save(orderSaga);

        PaymentResponse response = PaymentResponse.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .orderId(orderId)
                .paymentStatus("CANCELLED")
                .createdAt(Instant.now())
                .failureMessages(List.of())
                .build();

        //when
        orderPaymentService.rollback(response);

        //then
        assertThat(orderRepository.findById(orderId).orElseThrow().getOrderStatus())
                .isEqualTo(OrderStatus.CANCELLED);
        assertThat(orderSagaRepository.findById(sagaId).orElseThrow().getPaymentStatus())
                .isEqualTo(SagaStatus.COMPENSATED);
    }

    @DisplayName("결제 단계가 이미 COMPENSATED이면 같은 결제 취소 응답이 다시 와도 처리하지 않는다.")
    @Test
    void shouldIgnorePaymentRollback_whenPaymentStepIsAlreadyCompensated() {
        //given
        orderRepository.save(Order.builder()
                .id(orderId)
                .customerId(UUID.randomUUID())
                .restaurantId(UUID.randomUUID())
                .trackingId(UUID.randomUUID())
                .address(UUID.randomUUID())
                .price(new Money(new BigDecimal("1000.00")))
                .orderStatus(OrderStatus.CANCELLED)
                .items(List.of())
                .build());

        OrderSaga orderSaga = OrderSaga.start(sagaId, orderId, false);
        orderSaga.updatePaymentStatus(SagaStatus.COMPENSATED);
        orderSagaRepository.save(orderSaga);

        long paymentOutboxCountBefore = paymentOutboxRepository.count();

        PaymentResponse response = PaymentResponse.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .orderId(orderId)
                .paymentStatus("CANCELLED")
                .createdAt(Instant.now())
                .failureMessages(List.of())
                .build();

        //when
        orderPaymentService.rollback(response);

        //then
        assertThat(orderSagaRepository.findById(sagaId).orElseThrow().getPaymentStatus())
                .isEqualTo(SagaStatus.COMPENSATED);
        assertThat(paymentOutboxRepository.count()).isEqualTo(paymentOutboxCountBefore);
    }

    private PaymentOutbox paymentOutbox(OrderStatus orderStatus, SagaStatus sagaStatus) {
        return PaymentOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .createdAt(ZonedDateTime.now())
                .type(ORDER_SAGA_NAME)
                .payload("{}")
                .orderStatus(orderStatus)
                .sagaStatus(sagaStatus)
                .build();
    }

}
