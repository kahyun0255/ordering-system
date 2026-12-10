package com.orderingsystem.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.response.RestaurantOrderDecisionResponse;
import com.orderingsystem.order.application.exception.OrderApplicationException;
import com.orderingsystem.order.application.mapper.OrderDataMapper;
import com.orderingsystem.order.application.outbox.coupon.CouponOutboxHelper;
import com.orderingsystem.order.application.outbox.payment.PaymentOutboxHelper;
import com.orderingsystem.order.application.outbox.restaurant.RestaurantAcceptOutboxHelper;
import com.orderingsystem.order.domain.exception.OrderNotFoundException;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.outbox.MessageType;
import com.orderingsystem.order.domain.model.outbox.PaymentOutbox;
import com.orderingsystem.order.domain.model.outbox.RestaurantAcceptOutbox;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.ProcessedMessageRepository;
import java.time.Instant;
import java.util.ArrayList;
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
class OrderRestaurantApprovalServiceTest {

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

    @DisplayName("처리되지 않은 승인 메시지면 주문을 승인하고 원래 사가의 outbox를 SUCCEEDED로 갱신한다.")
    @Test
    void shouldApproveOrderAndMarkOutboxesSucceeded_whenMessageIsNotAlreadyProcessed() {
        //given
        RestaurantOrderDecisionResponse response = approvedResponse();
        Order order = orderOf(OrderStatus.ACCEPTED);
        RestaurantAcceptOutbox restaurantAcceptOutbox = restaurantAcceptOutboxOf(SagaStatus.PROCESSING);
        PaymentOutbox paymentOutbox = paymentOutboxOf(SagaStatus.PROCESSING);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.of(restaurantAcceptOutbox));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));
        given(paymentOutboxHelper.getPaymentOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.of(paymentOutbox));

        //when
        orderRestaurantApprovalService.approve(response);

        //then
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.APPROVED);
        assertThat(restaurantAcceptOutbox.getSagaStatus()).isEqualTo(SagaStatus.SUCCEEDED);
        assertThat(restaurantAcceptOutbox.getOrderStatus()).isEqualTo(OrderStatus.APPROVED);
        assertThat(paymentOutbox.getSagaStatus()).isEqualTo(SagaStatus.SUCCEEDED);
        assertThat(paymentOutbox.getOrderStatus()).isEqualTo(OrderStatus.APPROVED);
    }

    @DisplayName("이미 처리된 승인 메시지면 주문 승인 로직을 실행하지 않는다.")
    @Test
    void shouldSkipApproval_whenMessageAlreadyProcessed() {
        //given
        RestaurantOrderDecisionResponse response = approvedResponse();

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(0);

        //when
        orderRestaurantApprovalService.approve(response);

        //then
        then(restaurantAcceptOutboxHelper).shouldHaveNoInteractions();
        then(orderRepository).should(never()).findById(any());
    }

    @DisplayName("원래 사가의 PROCESSING 상태 RestaurantAcceptOutbox가 없으면 승인 메시지를 무시한다.")
    @Test
    void shouldSkipApproval_whenProcessingRestaurantAcceptOutboxDoesNotExist() {
        //given
        RestaurantOrderDecisionResponse response = approvedResponse();

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.empty());

        //when
        orderRestaurantApprovalService.approve(response);

        //then
        then(orderRepository).should(never()).findById(any());
        then(paymentOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("주문이 취소 중이거나 취소된 상태면 승인하지 않고 outbox도 바꾸지 않는다.")
    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CANCELLING", "CANCELLED"})
    void shouldSkipApproval_whenOrderCancelIsInProgress(OrderStatus orderStatus) {
        //given
        RestaurantOrderDecisionResponse response = approvedResponse();
        Order order = orderOf(orderStatus);
        RestaurantAcceptOutbox restaurantAcceptOutbox = restaurantAcceptOutboxOf(SagaStatus.PROCESSING);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.of(restaurantAcceptOutbox));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        //when
        orderRestaurantApprovalService.approve(response);

        //then
        assertThat(order.getOrderStatus()).isEqualTo(orderStatus);
        assertThat(restaurantAcceptOutbox.getSagaStatus()).isEqualTo(SagaStatus.PROCESSING);
        then(paymentOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("원래 사가의 PROCESSING 상태 PaymentOutbox가 없으면 예외가 발생한다.")
    @Test
    void shouldThrowOrderApplicationException_whenProcessingPaymentOutboxDoesNotExist() {
        //given
        RestaurantOrderDecisionResponse response = approvedResponse();

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.of(restaurantAcceptOutboxOf(SagaStatus.PROCESSING)));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(orderOf(OrderStatus.ACCEPTED)));
        given(paymentOutboxHelper.getPaymentOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.empty());

        //when, then
        assertThatThrownBy(() -> orderRestaurantApprovalService.approve(response))
                .isInstanceOf(OrderApplicationException.class);
    }

    @DisplayName("주문 정보가 존재하지 않으면 예외가 발생한다.")
    @Test
    void shouldThrowOrderNotFoundException_whenOrderDoesNotExist() {
        //given
        RestaurantOrderDecisionResponse response = approvedResponse();

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(sagaId, SagaStatus.PROCESSING))
                .willReturn(Optional.of(restaurantAcceptOutboxOf(SagaStatus.PROCESSING)));
        given(orderRepository.findById(orderId)).willReturn(Optional.empty());

        //when, then
        assertThatThrownBy(() -> orderRestaurantApprovalService.approve(response))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessage("주문 정보를 찾을 수 없습니다.");
    }

    private RestaurantOrderDecisionResponse approvedResponse() {
        return RestaurantOrderDecisionResponse.builder()
                .id(messageId)
                .sagaId(sagaId)
                .orderId(orderId)
                .restaurantId(UUID.randomUUID())
                .orderApprovalStatus(OrderApprovalStatus.APPROVED)
                .createdAt(Instant.now())
                .failureMessages(new ArrayList<>())
                .build();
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

    private PaymentOutbox paymentOutboxOf(SagaStatus sagaStatus) {
        return PaymentOutbox.builder()
                .id(UUID.randomUUID())
                .sagaId(sagaId)
                .orderStatus(OrderStatus.ACCEPTED)
                .sagaStatus(sagaStatus)
                .payload("{}")
                .build();
    }

}
