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
import com.orderingsystem.order.domain.exception.OrderNotFoundException;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.outbox.MessageType;
import com.orderingsystem.order.domain.model.saga.OrderSaga;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.ProcessedMessageRepository;
import com.orderingsystem.order.domain.repository.saga.OrderSagaRepository;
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
    private OrderSagaRepository orderSagaRepository;

    @InjectMocks
    private OrderRestaurantApprovalService orderRestaurantApprovalService;

    private final UUID orderId = UUID.randomUUID();
    private final UUID sagaId = UUID.randomUUID();
    private final UUID messageId = UUID.randomUUID();

    @DisplayName("레스토랑 단계가 PROCESSING이면 주문을 승인하고 레스토랑, 결제 단계를 SUCCEEDED로 바꾼다.")
    @Test
    void shouldApproveOrderAndMarkStepsSucceeded_whenRestaurantStepIsProcessing() {
        //given
        RestaurantOrderDecisionResponse response = approvedResponse();
        Order order = orderOf(OrderStatus.ACCEPTED);
        OrderSaga orderSaga = sagaOf(SagaStatus.PROCESSING, SagaStatus.PROCESSING);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        //when
        orderRestaurantApprovalService.approve(response);

        //then
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.APPROVED);
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(SagaStatus.SUCCEEDED);
        assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.SUCCEEDED);
    }

    @DisplayName("이미 처리된 승인 메시지면 사가를 조회하지 않는다.")
    @Test
    void shouldSkipApproval_whenMessageAlreadyProcessed() {
        //given
        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(0);

        //when
        orderRestaurantApprovalService.approve(approvedResponse());

        //then
        then(orderSagaRepository).shouldHaveNoInteractions();
        then(orderRepository).should(never()).findById(any());
    }

    @DisplayName("레스토랑 단계가 PROCESSING이 아니면 승인 메시지를 무시한다.")
    @ParameterizedTest
    @EnumSource(value = SagaStatus.class, names = {"PROCESSING"}, mode = EnumSource.Mode.EXCLUDE)
    void shouldSkipApproval_whenRestaurantStepIsNotProcessing(SagaStatus restaurantStatus) {
        //given
        OrderSaga orderSaga = sagaOf(SagaStatus.PROCESSING, restaurantStatus);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));

        //when
        orderRestaurantApprovalService.approve(approvedResponse());

        //then
        then(orderRepository).should(never()).findById(any());
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(restaurantStatus);
    }

    @DisplayName("사가가 없으면 승인 메시지를 무시한다.")
    @Test
    void shouldSkipApproval_whenSagaDoesNotExist() {
        //given
        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.empty());

        //when
        orderRestaurantApprovalService.approve(approvedResponse());

        //then
        then(orderRepository).should(never()).findById(any());
    }

    @DisplayName("주문이 취소 중이거나 취소된 상태면 승인하지 않고 사가 단계도 바꾸지 않는다.")
    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CANCELLING", "CANCELLED"})
    void shouldSkipApproval_whenOrderCancelIsInProgress(OrderStatus orderStatus) {
        //given
        Order order = orderOf(orderStatus);
        OrderSaga orderSaga = sagaOf(SagaStatus.PROCESSING, SagaStatus.PROCESSING);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        //when
        orderRestaurantApprovalService.approve(approvedResponse());

        //then
        assertThat(order.getOrderStatus()).isEqualTo(orderStatus);
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(SagaStatus.PROCESSING);
    }

    @DisplayName("결제 단계가 PROCESSING이 아니면 예외가 발생한다.")
    @Test
    void shouldThrowOrderApplicationException_whenPaymentStepIsNotProcessing() {
        //given
        OrderSaga orderSaga = sagaOf(SagaStatus.COMPENSATING, SagaStatus.PROCESSING);

        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));
        given(orderRepository.findById(orderId)).willReturn(Optional.of(orderOf(OrderStatus.ACCEPTED)));

        //when, then
        assertThatThrownBy(() -> orderRestaurantApprovalService.approve(approvedResponse()))
                .isInstanceOf(OrderApplicationException.class);
    }

    @DisplayName("주문 정보가 존재하지 않으면 예외가 발생한다.")
    @Test
    void shouldThrowOrderNotFoundException_whenOrderDoesNotExist() {
        //given
        given(processedMessageRepository.insertIgnore(eq(messageId), eq(MessageType.RESTAURANT_APPROVAL.name()), any()))
                .willReturn(1);
        given(orderSagaRepository.findById(sagaId))
                .willReturn(Optional.of(sagaOf(SagaStatus.PROCESSING, SagaStatus.PROCESSING)));
        given(orderRepository.findById(orderId)).willReturn(Optional.empty());

        //when, then
        assertThatThrownBy(() -> orderRestaurantApprovalService.approve(approvedResponse()))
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

    private OrderSaga sagaOf(SagaStatus paymentStatus, SagaStatus restaurantStatus) {
        OrderSaga orderSaga = OrderSaga.start(sagaId, orderId, false);
        orderSaga.updatePaymentStatus(paymentStatus);
        orderSaga.updateRestaurantStatus(restaurantStatus);
        return orderSaga;
    }

}
