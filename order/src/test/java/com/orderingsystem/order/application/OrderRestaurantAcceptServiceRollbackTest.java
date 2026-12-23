package com.orderingsystem.order.application;

import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;
import static org.assertj.core.api.Assertions.assertThat;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.response.RestaurantOrderDecisionResponse;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.OrderItem;
import com.orderingsystem.order.domain.model.outbox.MessageType;
import com.orderingsystem.order.domain.model.outbox.ProcessedMessage;
import com.orderingsystem.order.domain.model.saga.OrderSaga;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.PaymentOutboxRepository;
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
class OrderRestaurantAcceptServiceRollbackTest {

    @Autowired
    private OrderRestaurantAcceptService orderRestaurantAcceptService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentOutboxRepository paymentOutboxRepository;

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

    @DisplayName("레스토랑에서 접수를 거절(DECLINED)했고 주문이 PAID 상태라면, 주문 취소를 시작하고 레스토랑 단계를 FAILED, 결제 단계를 COMPENSATING으로 바꾸며 결제 취소 요청을 저장한다.")
    @Test
    void shouldStartCancelAndRequestPaymentCancel_whenRestaurantDeclinedPaidOrder() {
        //given
        saveOrder(OrderStatus.PAID);
        saveOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        RestaurantOrderDecisionResponse request = getRestaurantDeclineResponse();
        long beforePaymentOutboxCount = paymentOutboxRepository.count();

        //when
        orderRestaurantAcceptService.rollback(request);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.CANCELLING);

        OrderSaga orderSaga = findOrderSaga();
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(SagaStatus.FAILED);
        assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATING);

        assertThat(paymentOutboxRepository.count()).isEqualTo(beforePaymentOutboxCount + 1);
        assertThat(paymentOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(ORDER_SAGA_NAME, sagaId,
                SagaStatus.COMPENSATING)).isTrue();
    }

    @DisplayName("주문이 이미 APPROVED, CANCELLED, CANCELLING 상태라면 취소 처리를 진행하지 않고 사가 단계도 바꾸지 않는다.")
    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"APPROVED", "CANCELLED", "CANCELLING"})
    void shouldNotStartCancel_whenOrderIsAlreadyApprovedOrCancelled(OrderStatus orderStatus) {
        //given
        saveOrder(orderStatus);
        saveOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        RestaurantOrderDecisionResponse request = getRestaurantDeclineResponse();

        //when
        orderRestaurantAcceptService.rollback(request);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(orderStatus);

        OrderSaga orderSaga = findOrderSaga();
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.PROCESSING);
        assertThat(paymentOutboxRepository.count()).isZero();
    }

    @DisplayName("레스토랑 단계가 STARTED가 아니면(이미 접수됨, 거절됨, 승인됨, 보상 중/완료) 취소 처리를 진행하지 않는다.")
    @ParameterizedTest
    @EnumSource(value = SagaStatus.class, names = {"STARTED"}, mode = EnumSource.Mode.EXCLUDE)
    void shouldNotStartCancel_whenRestaurantStepIsNotStarted(SagaStatus restaurantStatus) {
        //given
        saveOrder(OrderStatus.PAID);
        saveOrderSaga(SagaStatus.PROCESSING, restaurantStatus);
        RestaurantOrderDecisionResponse request = getRestaurantDeclineResponse();

        //when
        orderRestaurantAcceptService.rollback(request);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(findOrderSaga().getRestaurantStatus()).isEqualTo(restaurantStatus);
        assertThat(paymentOutboxRepository.count()).isZero();
    }

    @DisplayName("사가가 없으면 취소 처리를 진행하지 않는다.")
    @Test
    void shouldNotStartCancel_whenOrderSagaDoesNotExist() {
        //given
        saveOrder(OrderStatus.PAID);
        RestaurantOrderDecisionResponse request = getRestaurantDeclineResponse();

        //when
        orderRestaurantAcceptService.rollback(request);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(paymentOutboxRepository.count()).isZero();
    }

    @DisplayName("해당 메시지가 ProcessedMessage에 저장되어 있다면 취소 처리를 진행하지 않는다.")
    @Test
    void shouldNotStartCancel_whenMessageAlreadyProcessed() {
        //given
        saveOrder(OrderStatus.PAID);
        saveOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        RestaurantOrderDecisionResponse request = getRestaurantDeclineResponse();

        processedMessageRepository.save(ProcessedMessage.builder()
                .messageId(request.getId())
                .messageType(MessageType.RESTAURANT_DECLINE)
                .processedAt(ZonedDateTime.now())
                .build());

        //when
        orderRestaurantAcceptService.rollback(request);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(findOrderSaga().getRestaurantStatus()).isEqualTo(SagaStatus.STARTED);
    }

    private RestaurantOrderDecisionResponse getRestaurantDeclineResponse() {
        return RestaurantOrderDecisionResponse.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .orderId(orderId)
                .restaurantId(restaurantId)
                .createdAt(createdAt)
                .orderApprovalStatus(OrderApprovalStatus.DECLINED)
                .failureMessages(new ArrayList<>(List.of("재고 예약이 만료되었습니다.")))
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
