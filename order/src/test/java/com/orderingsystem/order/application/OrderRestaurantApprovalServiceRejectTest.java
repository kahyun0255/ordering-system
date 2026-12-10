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
import com.orderingsystem.order.application.outbox.payment.PaymentOutboxHelper;
import com.orderingsystem.order.application.outbox.payment.model.OrderPaymentEventPayload;
import com.orderingsystem.order.application.outbox.restaurant.RestaurantAcceptOutboxHelper;
import com.orderingsystem.order.domain.event.OrderRejectedEvent;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.outbox.MessageType;
import com.orderingsystem.order.domain.model.outbox.RestaurantAcceptOutbox;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.ProcessedMessageRepository;
import java.time.ZonedDateTime;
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

    // 환불 완료(reject) 테스트는 O-3에서 교체한다.
    @DisplayName("주문을 최종 거절 처리한다.")
    @Test
    void shouldMarkOrderRejected_whenPaymentDeclined() {
        //given
        PaymentResponse paymentResponse = mock(PaymentResponse.class);
        given(paymentResponse.getOrderId()).willReturn(orderId);

        Order order = mock(Order.class);
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));
        given(order.getOrderStatus()).willReturn(OrderStatus.REJECTED);

        //when
        orderRestaurantApprovalService.reject(paymentResponse);

        //then
        then(order).should().reject();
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
