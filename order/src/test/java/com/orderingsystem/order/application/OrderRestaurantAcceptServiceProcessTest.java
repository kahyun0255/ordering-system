package com.orderingsystem.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.response.RestaurantOrderDecisionResponse;
import com.orderingsystem.order.application.exception.OrderApplicationException;
import com.orderingsystem.order.domain.exception.OrderDomainException;
import com.orderingsystem.order.domain.exception.OrderNotFoundException;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.OrderItem;
import com.orderingsystem.order.domain.model.outbox.MessageType;
import com.orderingsystem.order.domain.model.outbox.ProcessedMessage;
import com.orderingsystem.order.domain.model.saga.OrderSaga;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.ProcessedMessageRepository;
import com.orderingsystem.order.domain.repository.saga.OrderSagaRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
class OrderRestaurantAcceptServiceProcessTest {

    @Autowired
    private OrderRestaurantAcceptService orderRestaurantAcceptService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private ProcessedMessageRepository processedMessageRepository;

    @Autowired
    private OrderSagaRepository orderSagaRepository;

    private final UUID sagaId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID restaurantId = UUID.randomUUID();
    private final Instant createdAt = Instant.parse("2025-08-05T15:06:00Z");
    private final UUID productId = UUID.randomUUID();
    private final OrderItem orderItem = OrderItem.builder()
            .productId(productId)
            .build();

    @DisplayName("레스토랑에서 ACCEPT 되었고, 해당 주문이 PAID 상태라면 주문을 접수 처리하고 레스토랑 단계를 PROCESSING으로 바꾼다.")
    @Test
    void shouldAcceptOrderAndMarkRestaurantStepProcessing_whenOrderIsPaid() {
        //given
        saveOrder(OrderStatus.PAID);
        saveOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        RestaurantOrderDecisionResponse request = getRestaurantAcceptResponse();

        //when
        orderRestaurantAcceptService.process(request);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.ACCEPTED);

        OrderSaga orderSaga = findOrderSaga();
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(SagaStatus.PROCESSING);
        assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.PROCESSING);
    }

    @DisplayName("해당 주문에 대한 정보를 찾을 수 없으면 예외가 발생한다.")
    @Test
    void shouldThrowOrderNotFoundException_whenOrderDoesNotExist() {
        //given
        saveOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        RestaurantOrderDecisionResponse request = getRestaurantAcceptResponse();

        //when, then
        assertThatThrownBy(() -> orderRestaurantAcceptService.process(request))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessage("주문 정보를 찾을 수 없습니다. Order Id : " + orderId);
    }

    @DisplayName("결제 단계가 PROCESSING이 아니면 예외가 발생한다.")
    @Test
    void shouldThrowOrderApplicationException_whenPaymentStepIsNotProcessing() {
        //given
        saveOrder(OrderStatus.PAID);
        saveOrderSaga(SagaStatus.STARTED, SagaStatus.STARTED);
        RestaurantOrderDecisionResponse request = getRestaurantAcceptResponse();

        //when, then
        assertThatThrownBy(() -> orderRestaurantAcceptService.process(request))
                .isInstanceOf(OrderApplicationException.class)
                .hasMessageContaining("결제 단계가 PROCESSING이 아니어서 주문을 접수할 수 없습니다.");
    }

    @DisplayName("주문이 PENDING 상태라면 예외가 발생하며 주문 접수에 실패한다.")
    @Test
    void shouldThrowOrderDomainException_whenOrderStatusIsPending() {
        //given
        saveOrder(OrderStatus.PENDING);
        saveOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        RestaurantOrderDecisionResponse request = getRestaurantAcceptResponse();

        //when, then
        assertThatThrownBy(() -> orderRestaurantAcceptService.process(request))
                .isInstanceOf(OrderDomainException.class)
                .hasMessage("접수할 수 없는 주문 상태입니다.");
    }

    @DisplayName("주문이 이미 APPROVED, CANCELLED, CANCELLING 상태라면 접수 처리를 진행하지 않고 레스토랑 단계도 바꾸지 않는다.")
    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"APPROVED", "CANCELLED", "CANCELLING"})
    void shouldNotAcceptOrder_whenOrderIsAlreadyApprovedOrCancelled(OrderStatus orderStatus) {
        //given
        saveOrder(orderStatus);
        saveOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        RestaurantOrderDecisionResponse request = getRestaurantAcceptResponse();

        //when
        orderRestaurantAcceptService.process(request);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(orderStatus);
        assertThat(findOrderSaga().getRestaurantStatus()).isEqualTo(SagaStatus.STARTED);
    }

    @DisplayName("레스토랑 단계가 STARTED가 아니면(이미 접수됨, 거절됨, 승인됨, 보상 중/완료) 접수 처리를 진행하지 않는다.")
    @ParameterizedTest
    @EnumSource(value = SagaStatus.class, names = {"STARTED"}, mode = EnumSource.Mode.EXCLUDE)
    void shouldNotAcceptOrder_whenRestaurantStepIsNotStarted(SagaStatus restaurantStatus) {
        //given
        saveOrder(OrderStatus.PAID);
        saveOrderSaga(SagaStatus.PROCESSING, restaurantStatus);
        RestaurantOrderDecisionResponse request = getRestaurantAcceptResponse();

        //when
        orderRestaurantAcceptService.process(request);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(findOrderSaga().getRestaurantStatus()).isEqualTo(restaurantStatus);
    }

    @DisplayName("사가가 없으면 접수 처리를 진행하지 않는다.")
    @Test
    void shouldNotAcceptOrder_whenOrderSagaDoesNotExist() {
        //given
        saveOrder(OrderStatus.PAID);
        RestaurantOrderDecisionResponse request = getRestaurantAcceptResponse();

        //when
        orderRestaurantAcceptService.process(request);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.PAID);
    }

    @DisplayName("해당 메시지가 ProcessedMessage에 저장되어 있다면 주문 접수를 처리하지 않는다.")
    @Test
    void shouldNotProcessRestaurantAccept_whenMessageAlreadyProcessed() {
        //given
        saveOrder(OrderStatus.PAID);
        saveOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        RestaurantOrderDecisionResponse request = getRestaurantAcceptResponse();

        processedMessageRepository.save(ProcessedMessage.builder()
                .messageId(request.getId())
                .messageType(MessageType.RESTAURANT_ACCEPT)
                .processedAt(ZonedDateTime.now())
                .build());

        //when
        orderRestaurantAcceptService.process(request);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(findOrderSaga().getRestaurantStatus()).isEqualTo(SagaStatus.STARTED);
    }

    private RestaurantOrderDecisionResponse getRestaurantAcceptResponse() {
        return RestaurantOrderDecisionResponse.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .orderId(orderId)
                .restaurantId(restaurantId)
                .createdAt(createdAt)
                .orderApprovalStatus(OrderApprovalStatus.ACCEPTED)
                .failureMessages(new ArrayList<>())
                .build();
    }

    private void saveOrder(OrderStatus orderStatus) {
        orderRepository.save(Order.builder()
                .id(orderId)
                .customerId(customerId)
                .restaurantId(restaurantId)
                .trackingId(UUID.randomUUID())
                .address(UUID.randomUUID())
                .price(new Money(new BigDecimal("20.00")))
                .items(List.of(orderItem))
                .orderStatus(orderStatus)
                .failureMessages("")
                .build());
    }

    private OrderSaga saveOrderSaga(SagaStatus paymentStatus, SagaStatus restaurantStatus) {
        OrderSaga orderSaga = OrderSaga.start(sagaId, orderId, false);
        orderSaga.updatePaymentStatus(paymentStatus);
        orderSaga.updateRestaurantStatus(restaurantStatus);
        return orderSagaRepository.save(orderSaga);
    }

    private OrderSaga findOrderSaga() {
        return orderSagaRepository.findById(sagaId).orElseThrow();
    }
}
