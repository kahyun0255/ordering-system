package com.orderingsystem.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.response.PaymentResponse;
import com.orderingsystem.order.application.dto.response.RestaurantOrderDecisionResponse;
import com.orderingsystem.order.application.mapper.OrderDataMapper;
import com.orderingsystem.order.application.outbox.coupon.CouponOutboxHelper;
import com.orderingsystem.order.application.outbox.coupon.model.OrderCouponEventPayload;
import com.orderingsystem.order.application.outbox.payment.PaymentOutboxHelper;
import com.orderingsystem.order.application.outbox.payment.model.OrderPaymentEventPayload;
import com.orderingsystem.order.application.outbox.restaurant.RestaurantAcceptOutboxHelper;
import com.orderingsystem.order.domain.event.OrderRejectedEvent;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.outbox.MessageType;
import com.orderingsystem.order.domain.model.outbox.PaymentOutbox;
import com.orderingsystem.order.domain.model.outbox.RestaurantAcceptOutbox;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.ProcessedMessageRepository;
import java.time.ZonedDateTime;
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
    private RestaurantAcceptOutboxHelper restaurantAcceptOutboxHelper;

    @InjectMocks
    private OrderRestaurantApprovalService orderRestaurantApprovalService;

    private final UUID orderId = UUID.randomUUID();
    private final UUID sagaId = UUID.randomUUID();
    private final UUID messageId = UUID.randomUUID();

    @DisplayName("레스토랑이 주문을 거절하면 원래 sagaId로 환불 요청 outbox를 저장하고 접수 outbox를 COMPENSATING으로 바꾼다.")
    @Test
    void shouldSaveRefundOutboxWithOriginalSagaId_whenRestaurantRejectsOrder() {
        //given
        RestaurantOrderDecisionResponse response = rejectedResponse();
        Order order = orderOf(OrderStatus.ACCEPTED);
        RestaurantAcceptOutbox restaurantAcceptOutbox = restaurantAcceptOutboxOf(SagaStatus.PROCESSING);
        OrderPaymentEventPayload paymentEventPayload = mock(OrderPaymentEventPayload.class);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_REJECT.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.of(restaurantAcceptOutbox));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));
        given(orderDataMapper.orderRejectedEventToOrderPaymentEventPayload(any(OrderRejectedEvent.class), eq(sagaId)))
                .willReturn(paymentEventPayload);

        //when
        orderRestaurantApprovalService.rejecting(response);

        //then
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.REJECTING);
        assertThat(restaurantAcceptOutbox.getSagaStatus()).isEqualTo(SagaStatus.COMPENSATING);
        assertThat(restaurantAcceptOutbox.getOrderStatus()).isEqualTo(OrderStatus.REJECTING);
        then(paymentOutboxHelper).should().savePaymentOutboxMessage(eq(paymentEventPayload),
                eq(OrderStatus.REJECTING), eq(SagaStatus.COMPENSATING), eq(sagaId));
    }

    @DisplayName("레스토랑 거절 메시지가 이미 처리되었으면 다시 처리하지 않는다.")
    @Test
    void shouldNotProcessRejection_whenMessageAlreadyHandled() {
        //given
        RestaurantOrderDecisionResponse response = rejectedResponse();

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_REJECT.name()),
                any(ZonedDateTime.class))).willReturn(0);

        //when
        orderRestaurantApprovalService.rejecting(response);

        //then
        then(restaurantAcceptOutboxHelper).shouldHaveNoInteractions();
        then(orderRepository).shouldHaveNoInteractions();
        then(paymentOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("원래 사가의 PROCESSING 상태 RestaurantAcceptOutbox가 없으면 거절 메시지를 무시한다.")
    @Test
    void shouldSkipRejection_whenProcessingRestaurantAcceptOutboxDoesNotExist() {
        //given
        RestaurantOrderDecisionResponse response = rejectedResponse();

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_REJECT.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.empty());

        //when
        orderRestaurantApprovalService.rejecting(response);

        //then
        then(orderRepository).shouldHaveNoInteractions();
        then(paymentOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("주문이 취소 중이거나 취소된 상태면 거절하지 않고 환불 요청도 저장하지 않는다.")
    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CANCELLING", "CANCELLED"})
    void shouldSkipRejection_whenOrderCancelIsInProgress(OrderStatus orderStatus) {
        //given
        RestaurantOrderDecisionResponse response = rejectedResponse();
        Order order = orderOf(orderStatus);
        RestaurantAcceptOutbox restaurantAcceptOutbox = restaurantAcceptOutboxOf(SagaStatus.PROCESSING);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_REJECT.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.of(restaurantAcceptOutbox));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        //when
        orderRestaurantApprovalService.rejecting(response);

        //then
        assertThat(order.getOrderStatus()).isEqualTo(orderStatus);
        assertThat(restaurantAcceptOutbox.getSagaStatus()).isEqualTo(SagaStatus.PROCESSING);
        then(paymentOutboxHelper).should(never()).savePaymentOutboxMessage(any(), any(), any(), any());
    }

    @DisplayName("환불 완료 응답을 받으면 주문을 REJECTED로 바꾸고 쿠폰 복구를 요청하며 원래 사가의 outbox를 COMPENSATED로 마무리한다.")
    @Test
    void shouldRejectOrderAndRequestCouponRollback_whenRefundCompletedForOrderWithCoupon() {
        //given
        PaymentResponse response = refundedResponse();
        Order order = orderWithCouponOf(OrderStatus.REJECTING, List.of(1L));
        PaymentOutbox refundOutbox = paymentOutboxOf(OrderStatus.REJECTING, SagaStatus.COMPENSATING);
        PaymentOutbox originalPaymentOutbox = paymentOutboxOf(OrderStatus.ACCEPTED, SagaStatus.PROCESSING);
        RestaurantAcceptOutbox restaurantAcceptOutbox = restaurantAcceptOutboxOf(SagaStatus.COMPENSATING);
        OrderCouponEventPayload couponEventPayload = mock(OrderCouponEventPayload.class);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.PAYMENT_ROLLBACK.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(paymentOutboxHelper.getPaymentOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.COMPENSATING))
                .willReturn(Optional.of(refundOutbox));
        given(paymentOutboxHelper.getPaymentOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.of(originalPaymentOutbox));
        given(restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.COMPENSATING))
                .willReturn(Optional.of(restaurantAcceptOutbox));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));
        given(orderDataMapper.orderToCouponRollbackEventPayload(order, sagaId)).willReturn(couponEventPayload);

        //when
        orderRestaurantApprovalService.reject(response);

        //then
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.REJECTED);
        then(couponOutboxHelper).should().saveCouponOutboxMessage(eq(couponEventPayload), eq(OrderStatus.REJECTED),
                eq(SagaStatus.COMPENSATED), eq(sagaId));
        assertThat(refundOutbox.getSagaStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(originalPaymentOutbox.getSagaStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(restaurantAcceptOutbox.getSagaStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(restaurantAcceptOutbox.getOrderStatus()).isEqualTo(OrderStatus.REJECTED);
    }

    @DisplayName("쿠폰을 쓰지 않은 주문이면 환불 완료 후 쿠폰 복구를 요청하지 않는다.")
    @Test
    void shouldNotSaveCouponRollbackOutbox_whenRefundCompletedForOrderWithoutCoupon() {
        //given
        PaymentResponse response = refundedResponse();
        Order order = orderWithCouponOf(OrderStatus.REJECTING, null);
        PaymentOutbox refundOutbox = paymentOutboxOf(OrderStatus.REJECTING, SagaStatus.COMPENSATING);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.PAYMENT_ROLLBACK.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(paymentOutboxHelper.getPaymentOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.COMPENSATING))
                .willReturn(Optional.of(refundOutbox));
        given(paymentOutboxHelper.getPaymentOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.empty());
        given(restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.COMPENSATING))
                .willReturn(Optional.empty());
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        //when
        orderRestaurantApprovalService.reject(response);

        //then
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(refundOutbox.getSagaStatus()).isEqualTo(SagaStatus.COMPENSATED);
        then(couponOutboxHelper).shouldHaveNoInteractions();
        then(orderDataMapper).should(never()).orderToCouponRollbackEventPayload(any(), any());
    }

    @DisplayName("이미 처리된 환불 완료 메시지면 다시 처리하지 않는다.")
    @Test
    void shouldNotProcessRefund_whenMessageAlreadyHandled() {
        //given
        PaymentResponse response = refundedResponse();

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.PAYMENT_ROLLBACK.name()),
                any(ZonedDateTime.class))).willReturn(0);

        //when
        orderRestaurantApprovalService.reject(response);

        //then
        then(paymentOutboxHelper).shouldHaveNoInteractions();
        then(orderRepository).shouldHaveNoInteractions();
        then(couponOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("COMPENSATING 상태의 환불 요청 outbox가 없으면 환불 완료 메시지를 무시한다.")
    @Test
    void shouldSkipRefund_whenCompensatingPaymentOutboxDoesNotExist() {
        //given
        PaymentResponse response = refundedResponse();

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.PAYMENT_ROLLBACK.name()),
                any(ZonedDateTime.class))).willReturn(1);
        given(paymentOutboxHelper.getPaymentOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.COMPENSATING))
                .willReturn(Optional.empty());

        //when
        orderRestaurantApprovalService.reject(response);

        //then
        then(orderRepository).shouldHaveNoInteractions();
        then(couponOutboxHelper).shouldHaveNoInteractions();
    }

    private PaymentResponse refundedResponse() {
        return PaymentResponse.builder()
                .id(messageId)
                .sagaId(sagaId)
                .orderId(orderId)
                .paymentStatus("REFUNDED")
                .build();
    }

    private Order orderWithCouponOf(OrderStatus orderStatus, List<Long> couponIds) {
        return Order.builder()
                .id(orderId)
                .customerId(UUID.randomUUID())
                .orderStatus(orderStatus)
                .couponIds(couponIds)
                .build();
    }

    private PaymentOutbox paymentOutboxOf(OrderStatus orderStatus, SagaStatus sagaStatus) {
        return PaymentOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .orderStatus(orderStatus)
                .sagaStatus(sagaStatus)
                .payload("{}")
                .build();
    }

    private RestaurantOrderDecisionResponse rejectedResponse() {
        RestaurantOrderDecisionResponse response = mock(RestaurantOrderDecisionResponse.class);
        given(response.getId()).willReturn(messageId);
        given(response.getOrderId()).willReturn(orderId);
        given(response.getSagaId()).willReturn(sagaId);
        return response;
    }

    private Order orderOf(OrderStatus orderStatus) {
        return Order.builder()
                .id(orderId)
                .customerId(UUID.randomUUID())
                .orderStatus(orderStatus)
                .build();
    }

    private RestaurantAcceptOutbox restaurantAcceptOutboxOf(SagaStatus sagaStatus) {
        return RestaurantAcceptOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .orderStatus(OrderStatus.ACCEPTED)
                .sagaStatus(sagaStatus)
                .payload("{}")
                .build();
    }

}
