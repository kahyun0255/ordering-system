package com.orderingsystem.order.application;

import static com.orderingsystem.common.saga.SagaConstants.INVENTORY_COMPENSATE;
import static com.orderingsystem.common.saga.SagaConstants.ORDER_SAGA_NAME;
import static org.assertj.core.api.Assertions.assertThat;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.domain.status.PaymentStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.response.PaymentResponse;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.OrderItem;
import com.orderingsystem.order.domain.model.outbox.PaymentOutbox;
import com.orderingsystem.order.domain.model.saga.OrderSaga;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.CouponOutboxRepository;
import com.orderingsystem.order.domain.repository.outbox.PaymentOutboxRepository;
import com.orderingsystem.order.domain.repository.outbox.ProcessedMessageRepository;
import com.orderingsystem.order.domain.repository.outbox.ProductOutboxRepository;
import com.orderingsystem.order.domain.repository.saga.OrderSagaRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class OrderPaymentServiceRollbackTest {

    @Autowired
    private OrderPaymentService orderPaymentService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentOutboxRepository paymentOutboxRepository;

    @Autowired
    private CouponOutboxRepository couponOutboxRepository;

    @Autowired
    private ProductOutboxRepository productOutboxRepository;

    @Autowired
    private ProcessedMessageRepository processedMessageRepository;

    @Autowired
    private OrderSagaRepository orderSagaRepository;

    private final UUID sagaId = UUID.randomUUID();
    private final UUID paymentId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final Instant createdAt = Instant.parse("2025-08-02T19:15:00Z");
    private final UUID restaurantId = UUID.randomUUID();
    private final UUID productId = UUID.randomUUID();
    private final OrderItem orderItem = OrderItem.builder()
            .productId(productId)
            .build();

    @AfterEach
    void tearDown() {
        paymentOutboxRepository.deleteAllInBatch();
        processedMessageRepository.deleteAllInBatch();
        couponOutboxRepository.deleteAllInBatch();
        productOutboxRepository.deleteAllInBatch();
        orderSagaRepository.deleteAllInBatch();
    }

    @DisplayName("주문 상태가 PENDING이고 결제 단계가 STARTED이면 주문을 취소하고 결제 단계를 COMPENSATED로 바꾼다.")
    @Test
    void shouldCancelOrderAndCompensatePaymentStep_whenOrderStatusIsPending() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId);
        saveOrder(OrderStatus.PENDING);
        saveOrderSaga(SagaStatus.STARTED, null);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Optional<Order> order = orderRepository.findById(orderId);
        assertThat(order).isPresent();
        assertThat(order.get().getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(findOrderSaga().getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATED);
    }

    @DisplayName("주문 상태가 CANCELLING이고 결제 단계가 COMPENSATING이면 주문을 취소하고 결제 단계를 COMPENSATED로 바꾼다.")
    @Test
    void shouldCancelOrderAndCompensatePaymentStep_whenOrderStatusIsCancelling() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId);
        saveOrder(OrderStatus.CANCELLING);
        saveOrderSaga(SagaStatus.COMPENSATING, null);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Optional<Order> order = orderRepository.findById(orderId);
        assertThat(order).isPresent();
        assertThat(order.get().getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(findOrderSaga().getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATED);
    }

    @DisplayName("사가가 없으면 주문 취소를 처리하지 않는다.")
    @Test
    void shouldNotCancelOrder_whenOrderSagaDoesNotExist() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId);
        saveOrder(OrderStatus.APPROVED);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Optional<Order> order = orderRepository.findById(orderId);
        assertThat(order).isPresent();
        assertThat(order.get().getOrderStatus()).isEqualTo(OrderStatus.APPROVED);
    }

    @DisplayName("결제 단계가 이미 SUCCEEDED(승인 완료)이면 주문 취소를 처리하지 않는다.")
    @Test
    void shouldNotCancelOrder_whenPaymentStepIsSucceeded() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId);
        saveOrder(OrderStatus.APPROVED);
        saveOrderSaga(SagaStatus.SUCCEEDED, null);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Optional<Order> order = orderRepository.findById(orderId);
        assertThat(order).isPresent();
        assertThat(order.get().getOrderStatus()).isEqualTo(OrderStatus.APPROVED);
        assertThat(findOrderSaga().getPaymentStatus()).isEqualTo(SagaStatus.SUCCEEDED);
    }

    @DisplayName("주문이 이미 취소되었으면 보상 Outbox를 저장하지 않고 결제 단계만 COMPENSATED로 바꾼다.")
    @Test
    void shouldOnlyCompensatePaymentStep_whenOrderIsAlreadyCancelled() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId);
        saveOrder(OrderStatus.CANCELLED);
        saveOrderSaga(SagaStatus.COMPENSATING, null);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Optional<Order> order = orderRepository.findById(orderId);
        assertThat(order).isPresent();
        assertThat(order.get().getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(findOrderSaga().getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(productOutboxRepository.count()).isZero();
    }

    @DisplayName("주문 상태가 PAID이면 주문 취소에 성공하고 쿠폰 복구와 재고 해제 Outbox가 저장된다.")
    @Test
    void shouldCancelOrderAndSaveCompensationOutboxes_whenOrderStatusIsPaidWithCoupon() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId);
        saveOrder(OrderStatus.PAID, List.of(1L, 2L));
        saveOrderSaga(SagaStatus.PROCESSING, SagaStatus.SUCCEEDED);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Optional<Order> order = orderRepository.findById(orderId);
        assertThat(order).isPresent();
        assertThat(order.get().getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(findOrderSaga().getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATED);

        assertThat(couponOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(ORDER_SAGA_NAME, sagaId,
                SagaStatus.COMPENSATED)).isTrue();
        assertThat(productOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(INVENTORY_COMPENSATE, sagaId,
                SagaStatus.COMPENSATED)).isTrue();
    }

    @DisplayName("결제 실패(FAILED) 응답이면 주문을 취소하고 결제 단계를 FAILED로 바꾼다.")
    @Test
    void shouldCancelOrderAndMarkPaymentStepFailed_whenPaymentStatusIsFailed() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId, PaymentStatus.FAILED);
        saveOrder(OrderStatus.PENDING);
        saveOrderSaga(SagaStatus.STARTED, null);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Optional<Order> order = orderRepository.findById(orderId);
        assertThat(order).isPresent();
        assertThat(order.get().getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(findOrderSaga().getPaymentStatus()).isEqualTo(SagaStatus.FAILED);
    }

    @DisplayName("레스토랑 접수 거절로 같은 sagaId에 PROCESSING, COMPENSATING PaymentOutbox가 함께 있어도, 주문을 취소하고 outbox 행은 바꾸지 않는다.")
    @Test
    void shouldCancelOrderWithoutUpdatingOutboxes_whenRestaurantDeclinedOutboxAlsoExists() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId);
        saveOrder(OrderStatus.CANCELLING);
        OrderSaga orderSaga = saveOrderSaga(SagaStatus.COMPENSATING, null);
        orderSaga.updateRestaurantStatus(SagaStatus.FAILED);

        PaymentOutbox originalOutbox = savePaymentOutbox(SagaStatus.PROCESSING, OrderStatus.PAID);
        PaymentOutbox cancelRequestOutbox = savePaymentOutbox(SagaStatus.COMPENSATING, OrderStatus.CANCELLING);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(findOrderSaga().getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATED);

        // outbox는 INSERT 전용이라 저장 당시 상태 그대로 남는다
        assertThat(paymentOutboxRepository.findById(originalOutbox.getId()).orElseThrow().getSagaStatus())
                .isEqualTo(SagaStatus.PROCESSING);
        assertThat(paymentOutboxRepository.findById(cancelRequestOutbox.getId()).orElseThrow().getSagaStatus())
                .isEqualTo(SagaStatus.COMPENSATING);

        assertThat(productOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(INVENTORY_COMPENSATE, sagaId,
                SagaStatus.COMPENSATED)).isTrue();
    }

    @DisplayName("쿠폰 사용 실패로 같은 sagaId에 STARTED, FAILED PaymentOutbox가 함께 있으면, 주문을 취소하고 쿠폰 복구와 재고 해제 Outbox를 저장한다.")
    @Test
    void shouldCancelOrderAndSaveCompensationOutboxes_whenCouponFailedOutboxAlsoExists() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId);
        saveOrder(OrderStatus.CANCELLING, List.of(1L));
        saveOrderSaga(SagaStatus.COMPENSATING, SagaStatus.FAILED);

        savePaymentOutbox(SagaStatus.STARTED, OrderStatus.PENDING);
        savePaymentOutbox(SagaStatus.FAILED, OrderStatus.CANCELLING);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(findOrderSaga().getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATED);

        assertThat(productOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(INVENTORY_COMPENSATE, sagaId,
                SagaStatus.COMPENSATED)).isTrue();
        assertThat(couponOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(ORDER_SAGA_NAME, sagaId,
                SagaStatus.COMPENSATED)).isTrue();
    }

    @DisplayName("고객 취소로 결제 단계가 COMPENSATING이면, 주문을 취소하고 결제 단계를 COMPENSATED로 바꾼다.")
    @Test
    void shouldCancelOrder_whenPaymentStepIsCompensatingByCustomerCancel() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId);
        saveOrder(OrderStatus.CANCELLING);
        saveOrderSaga(SagaStatus.COMPENSATING, null);
        savePaymentOutbox(SagaStatus.COMPENSATING, OrderStatus.CANCELLING);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(findOrderSaga().getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATED);
    }

    @DisplayName("결제 단계가 이미 COMPENSATED이면, 롤백을 다시 처리하지 않고 재고 해제 Outbox도 저장하지 않는다.")
    @Test
    void shouldSkipRollback_whenPaymentStepIsAlreadyCompensated() {
        //given
        PaymentResponse paymentResponse = getPaymentResponse(sagaId, orderId);
        saveOrder(OrderStatus.CANCELLING);
        saveOrderSaga(SagaStatus.COMPENSATED, null);

        //when
        orderPaymentService.rollback(paymentResponse);

        //then
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.CANCELLING);
        assertThat(productOutboxRepository.existsByTypeAndSagaIdAndSagaStatus(INVENTORY_COMPENSATE, sagaId,
                SagaStatus.COMPENSATED)).isFalse();
    }

    private void saveOrder(OrderStatus orderStatus) {
        saveOrder(orderStatus, null);
    }

    private void saveOrder(OrderStatus orderStatus, List<Long> couponIds) {
        orderRepository.save(Order.builder()
                .id(orderId)
                .customerId(customerId)
                .orderStatus(orderStatus)
                .restaurantId(restaurantId)
                .address(UUID.randomUUID())
                .trackingId(UUID.randomUUID())
                .price(new Money(new BigDecimal("25.00")))
                .items(List.of(orderItem))
                .couponIds(couponIds)
                .build());
    }

    private OrderSaga saveOrderSaga(SagaStatus paymentStatus, SagaStatus couponStatus) {
        OrderSaga orderSaga = OrderSaga.start(sagaId, orderId, couponStatus != null);
        orderSaga.updatePaymentStatus(paymentStatus);
        if (couponStatus != null) {
            orderSaga.updateCouponStatus(couponStatus);
        }
        return orderSagaRepository.save(orderSaga);
    }

    private OrderSaga findOrderSaga() {
        return orderSagaRepository.findById(sagaId).orElseThrow();
    }

    private PaymentResponse getPaymentResponse(UUID sagaId, UUID orderId) {
        return getPaymentResponse(sagaId, orderId, PaymentStatus.CANCELLED);
    }

    private PaymentResponse getPaymentResponse(UUID sagaId, UUID orderId, PaymentStatus paymentStatus) {
        return PaymentResponse.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .paymentId(paymentId)
                .orderId(orderId)
                .customerId(customerId)
                .price(new BigDecimal("100.00"))
                .createdAt(createdAt)
                .paymentStatus(paymentStatus.name())
                .failureMessages(new ArrayList<>())
                .build();
    }

    private PaymentOutbox savePaymentOutbox(SagaStatus sagaStatus, OrderStatus orderStatus) {
        return paymentOutboxRepository.save(PaymentOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .sagaStatus(sagaStatus)
                .orderStatus(orderStatus)
                .type(ORDER_SAGA_NAME)
                .payload("")
                .build());
    }

}
