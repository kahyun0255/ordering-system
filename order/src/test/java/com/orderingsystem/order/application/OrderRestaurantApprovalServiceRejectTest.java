package com.orderingsystem.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.response.PaymentResponse;
import com.orderingsystem.order.application.dto.response.RestaurantOrderDecisionResponse;
import com.orderingsystem.order.application.mapper.OrderDataMapper;
import com.orderingsystem.order.application.outbox.coupon.CouponOutboxHelper;
import com.orderingsystem.order.application.outbox.coupon.model.OrderCouponEventPayload;
import com.orderingsystem.order.application.outbox.payment.PaymentOutboxHelper;
import com.orderingsystem.order.application.outbox.payment.model.OrderPaymentEventPayload;
import com.orderingsystem.order.domain.event.OrderRejectedEvent;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.outbox.MessageType;
import com.orderingsystem.order.domain.model.saga.OrderSaga;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.ProcessedMessageRepository;
import com.orderingsystem.order.domain.repository.saga.OrderSagaRepository;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderRestaurantApprovalServiceRejectTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ProcessedMessageRepository processedMessageRepository;

    @Mock
    private PaymentOutboxHelper paymentOutboxHelper;

    @Mock
    private OrderDataMapper orderDataMapper;

    @Mock
    private CouponOutboxHelper couponOutboxHelper;

    @Mock
    private OrderSagaRepository orderSagaRepository;

    @InjectMocks
    private OrderRestaurantApprovalService orderRestaurantApprovalService;

    private final UUID orderId = UUID.randomUUID();
    private final UUID sagaId = UUID.randomUUID();
    private final UUID messageId = UUID.randomUUID();

    @DisplayName("레스토랑이 거절하면 원래 sagaId로 환불 요청을 저장하고 레스토랑, 결제 단계를 COMPENSATING으로 바꾼다.")
    @Test
    void shouldSaveRefundOutboxAndMarkStepsCompensating_whenRestaurantRejectsOrder() {
        //given
        Order order = orderOf(OrderStatus.ACCEPTED, null);
        OrderSaga orderSaga = sagaOf(SagaStatus.PROCESSING, SagaStatus.PROCESSING);
        OrderPaymentEventPayload paymentEventPayload = mock(OrderPaymentEventPayload.class);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_REJECT.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));
        given(orderDataMapper.orderRejectedEventToOrderPaymentEventPayload(any(OrderRejectedEvent.class), eq(sagaId)))
                .willReturn(paymentEventPayload);

        //when
        orderRestaurantApprovalService.rejecting(rejectedResponse());

        //then
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.REJECTING);
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(SagaStatus.COMPENSATING);
        assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATING);
        then(paymentOutboxHelper).should().savePaymentOutboxMessage(eq(paymentEventPayload),
                eq(OrderStatus.REJECTING), eq(SagaStatus.COMPENSATING), eq(sagaId));
    }

    @DisplayName("레스토랑 거절 메시지가 이미 처리되었으면 다시 처리하지 않는다.")
    @Test
    void shouldNotProcessRejection_whenMessageAlreadyHandled() {
        //given
        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_REJECT.name()),
                any(ZonedDateTime.class))).willReturn(0);

        //when
        orderRestaurantApprovalService.rejecting(rejectedResponse());

        //then
        then(orderSagaRepository).shouldHaveNoInteractions();
        then(orderRepository).shouldHaveNoInteractions();
        then(paymentOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("레스토랑 단계가 PROCESSING이 아니면 거절 메시지를 무시한다.")
    @ParameterizedTest
    @EnumSource(value = SagaStatus.class, names = {"PROCESSING"}, mode = EnumSource.Mode.EXCLUDE)
    void shouldSkipRejection_whenRestaurantStepIsNotProcessing(SagaStatus restaurantStatus) {
        //given
        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_REJECT.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(orderSagaRepository.findById(sagaId))
                .willReturn(Optional.of(sagaOf(SagaStatus.PROCESSING, restaurantStatus)));

        //when
        orderRestaurantApprovalService.rejecting(rejectedResponse());

        //then
        then(orderRepository).shouldHaveNoInteractions();
        then(paymentOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("주문이 취소 중이거나 취소된 상태면 거절하지 않고 환불 요청도 저장하지 않는다.")
    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CANCELLING", "CANCELLED"})
    void shouldSkipRejection_whenOrderCancelIsInProgress(OrderStatus orderStatus) {
        //given
        Order order = orderOf(orderStatus, null);
        OrderSaga orderSaga = sagaOf(SagaStatus.PROCESSING, SagaStatus.PROCESSING);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_REJECT.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        //when
        orderRestaurantApprovalService.rejecting(rejectedResponse());

        //then
        assertThat(order.getOrderStatus()).isEqualTo(orderStatus);
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(SagaStatus.PROCESSING);
        then(paymentOutboxHelper).should(never()).savePaymentOutboxMessage(any(), any(), any(), any());
    }

    @DisplayName("환불 완료 응답을 받으면 주문을 REJECTED로 바꾸고 쿠폰 복구를 요청하며 모든 단계를 COMPENSATED로 마무리한다.")
    @Test
    void shouldRejectOrderAndCompensateAllSteps_whenRefundCompletedForOrderWithCoupon() {
        //given
        Order order = orderOf(OrderStatus.REJECTING, List.of(1L));
        OrderSaga orderSaga = sagaOf(SagaStatus.COMPENSATING, SagaStatus.COMPENSATING);
        orderSaga.updateCouponStatus(SagaStatus.SUCCEEDED);
        OrderCouponEventPayload couponEventPayload = mock(OrderCouponEventPayload.class);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.PAYMENT_ROLLBACK.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));
        given(orderDataMapper.orderToCouponRollbackEventPayload(order, sagaId)).willReturn(couponEventPayload);

        //when
        orderRestaurantApprovalService.reject(refundedResponse());

        //then
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.REJECTED);
        then(couponOutboxHelper).should().saveCouponOutboxMessage(eq(couponEventPayload), eq(OrderStatus.REJECTED),
                eq(SagaStatus.COMPENSATED), eq(sagaId));
        assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.COMPENSATED);
    }

    @DisplayName("쿠폰을 쓰지 않은 주문이면 환불 완료 후 쿠폰 복구를 요청하지 않는다.")
    @Test
    void shouldNotSaveCouponRollbackOutbox_whenRefundCompletedForOrderWithoutCoupon() {
        //given
        Order order = orderOf(OrderStatus.REJECTING, null);
        OrderSaga orderSaga = sagaOf(SagaStatus.COMPENSATING, SagaStatus.COMPENSATING);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.PAYMENT_ROLLBACK.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        //when
        orderRestaurantApprovalService.reject(refundedResponse());

        //then
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATED);
        then(couponOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("이미 처리된 환불 완료 메시지면 다시 처리하지 않는다.")
    @Test
    void shouldNotProcessRefund_whenMessageAlreadyHandled() {
        //given
        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.PAYMENT_ROLLBACK.name()),
                any(ZonedDateTime.class))).willReturn(0);

        //when
        orderRestaurantApprovalService.reject(refundedResponse());

        //then
        then(orderSagaRepository).shouldHaveNoInteractions();
        then(orderRepository).shouldHaveNoInteractions();
        then(couponOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("고객 취소로 결제만 COMPENSATING이고 레스토랑 단계가 COMPENSATING이 아니면 환불 완료 메시지를 무시한다.")
    @Test
    void shouldSkipRefund_whenRestaurantStepIsNotCompensating() {
        //given
        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.PAYMENT_ROLLBACK.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(orderSagaRepository.findById(sagaId))
                .willReturn(Optional.of(sagaOf(SagaStatus.COMPENSATING, SagaStatus.PROCESSING)));

        //when
        orderRestaurantApprovalService.reject(refundedResponse());

        //then
        then(orderRepository).shouldHaveNoInteractions();
        then(couponOutboxHelper).shouldHaveNoInteractions();
    }

    private RestaurantOrderDecisionResponse rejectedResponse() {
        return RestaurantOrderDecisionResponse.builder()
                .id(messageId)
                .sagaId(sagaId)
                .orderId(orderId)
                .restaurantId(UUID.randomUUID())
                .orderApprovalStatus(OrderApprovalStatus.REJECTED)
                .createdAt(Instant.now())
                .failureMessages(new ArrayList<>())
                .build();
    }

    private PaymentResponse refundedResponse() {
        return PaymentResponse.builder()
                .id(messageId)
                .sagaId(sagaId)
                .orderId(orderId)
                .paymentStatus("REFUNDED")
                .build();
    }

    private Order orderOf(OrderStatus orderStatus, List<Long> couponIds) {
        return Order.builder()
                .id(orderId)
                .customerId(UUID.randomUUID())
                .orderStatus(orderStatus)
                .couponIds(couponIds)
                .build();
    }

    private OrderSaga sagaOf(SagaStatus paymentStatus, SagaStatus restaurantStatus) {
        OrderSaga orderSaga = OrderSaga.start(sagaId, orderId, false);
        orderSaga.updatePaymentStatus(paymentStatus);
        orderSaga.updateRestaurantStatus(restaurantStatus);
        return orderSaga;
    }

}
