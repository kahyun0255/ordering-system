package com.orderingsystem.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.response.CouponResponse;
import com.orderingsystem.order.application.mapper.OrderDataMapper;
import com.orderingsystem.order.application.outbox.payment.PaymentOutboxHelper;
import com.orderingsystem.order.application.outbox.payment.model.OrderPaymentEventPayload;
import com.orderingsystem.order.application.outbox.restaurant.RestaurantAcceptOutboxHelper;
import com.orderingsystem.order.application.outbox.restaurant.model.RestaurantAcceptEventPayload;
import com.orderingsystem.order.domain.exception.OrderNotFoundException;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.saga.OrderSaga;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.ProcessedMessageRepository;
import com.orderingsystem.order.domain.repository.saga.OrderSagaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderCouponServiceTest {

    @InjectMocks
    private OrderCouponService orderCouponService;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ProcessedMessageRepository processedMessageRepository;

    @Mock
    private RestaurantAcceptOutboxHelper restaurantAcceptOutboxHelper;

    @Mock
    private OrderDataMapper orderDataMapper;

    @Mock
    private PaymentOutboxHelper paymentOutboxHelper;

    @Mock
    private OrderSagaRepository orderSagaRepository;

    private final UUID orderId = UUID.randomUUID();
    private final UUID sagaId = UUID.randomUUID();

    @Test
    @DisplayName("결제가 이미 완료(PAID)된 상태라면, 쿠폰 단계를 SUCCEEDED로 바꾸고 레스토랑 접수를 요청한다.")
    void shouldCompleteCouponAndRequestRestaurantAccept_whenPaymentIsAlreadyPaid() {
        //given
        CouponResponse couponResponse = createCouponResponse(null);
        OrderSaga orderSaga = createOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));

        Order order = createOrder(OrderStatus.PENDING);
        order.pay();
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        given(processedMessageRepository.insertIgnore(any(), any(), any())).willReturn(1);

        RestaurantAcceptEventPayload payload = RestaurantAcceptEventPayload.builder().build();
        given(orderDataMapper.orderToRestaurantAcceptEventPayload(order, sagaId)).willReturn(payload);

        //when
        orderCouponService.process(couponResponse);

        //then
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.SUCCEEDED);
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(order.isCouponCompleted()).isTrue();

        then(restaurantAcceptOutboxHelper).should().saveRestaurantAcceptOutboxMessage(
                eq(payload),
                eq(OrderStatus.PAID),
                any(SagaStatus.class),
                eq(sagaId)
        );
    }

    @Test
    @DisplayName("결제가 아직 대기중(PENDING)이라면, 쿠폰 단계만 SUCCEEDED로 바꾸고 레스토랑 접수는 요청하지 않는다.")
    void shouldCompleteCouponWithoutRequestingRestaurantAccept_whenPaymentIsPending() {
        //given
        CouponResponse couponResponse = createCouponResponse(null);
        OrderSaga orderSaga = createOrderSaga(SagaStatus.STARTED, SagaStatus.STARTED);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));

        Order order = createOrder(OrderStatus.PENDING);
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        given(processedMessageRepository.insertIgnore(any(), any(), any())).willReturn(1);

        //when
        orderCouponService.process(couponResponse);

        //then
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.SUCCEEDED);
        assertThat(orderSaga.getRestaurantStatus()).isNull();
        then(restaurantAcceptOutboxHelper).should(never()).saveRestaurantAcceptOutboxMessage(any(), any(), any(), any());
    }

    @Test
    @DisplayName("사가가 없다면 아무것도 하지 않는다.")
    void shouldDoNothing_whenOrderSagaDoesNotExist() {
        //given
        CouponResponse couponResponse = createCouponResponse(null);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.empty());

        //when
        orderCouponService.process(couponResponse);

        //then
        then(orderRepository).should(never()).findById(any());
        then(restaurantAcceptOutboxHelper).should(never()).saveRestaurantAcceptOutboxMessage(any(), any(), any(), any());
    }

    @Test
    @DisplayName("쿠폰 단계가 STARTED가 아니라면 아무것도 하지 않는다.")
    void shouldDoNothing_whenCouponStepIsNotStarted() {
        //given
        CouponResponse couponResponse = createCouponResponse(null);
        OrderSaga orderSaga = createOrderSaga(SagaStatus.PROCESSING, SagaStatus.SUCCEEDED);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));

        //when
        orderCouponService.process(couponResponse);

        //then
        then(orderRepository).should(never()).findById(any());
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.SUCCEEDED);
    }

    @Test
    @DisplayName("주문이 이미 취소(CANCELLED)된 상태라면 처리를 중단한다.")
    void shouldStopProcessing_whenOrderIsAlreadyCancelled() {
        //given
        CouponResponse couponResponse = createCouponResponse(null);
        OrderSaga orderSaga = createOrderSaga(SagaStatus.STARTED, SagaStatus.STARTED);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));

        Order order = createOrder(OrderStatus.CANCELLED);
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        //when
        orderCouponService.process(couponResponse);

        //then
        then(processedMessageRepository).should(never()).insertIgnore(any(), any(), any());
        then(restaurantAcceptOutboxHelper).should(never()).saveRestaurantAcceptOutboxMessage(any(), any(), any(), any());
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.STARTED);
    }

    @Test
    @DisplayName("이미 처리된 메시지라면 처리를 중단한다.")
    void shouldIgnoreProcessing_whenMessageAlreadyHandled() {
        //given
        CouponResponse couponResponse = createCouponResponse(null);
        OrderSaga orderSaga = createOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));

        Order order = createOrder(OrderStatus.PAID);
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));
        given(processedMessageRepository.insertIgnore(any(), any(), any())).willReturn(0);

        //when
        orderCouponService.process(couponResponse);

        //then
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.STARTED);
        then(restaurantAcceptOutboxHelper).should(never()).saveRestaurantAcceptOutboxMessage(any(), any(), any(), any());
    }

    @Test
    @DisplayName("주문을 찾을 수 없으면 예외가 발생한다.")
    void shouldThrowOrderNotFoundException_whenOrderDoesNotExist() {
        //given
        CouponResponse couponResponse = createCouponResponse(null);
        given(orderSagaRepository.findById(sagaId))
                .willReturn(Optional.of(createOrderSaga(SagaStatus.STARTED, SagaStatus.STARTED)));
        given(orderRepository.findById(orderId)).willReturn(Optional.empty());

        //when, then
        assertThatThrownBy(() -> orderCouponService.process(couponResponse))
                .isInstanceOf(OrderNotFoundException.class);
    }

    @DisplayName("쿠폰 사용에 실패하면 쿠폰 단계를 FAILED, 결제 단계를 COMPENSATING으로 바꾸고 주문을 CANCELLING으로 바꾸며 결제 취소 요청을 보낸다.")
    @Test
    void shouldRollbackAndTriggerCompensation_whenCouponFailed() {
        //given
        List<String> failureMessages = List.of("쿠폰 만료", "재고 부족");
        CouponResponse couponResponse = createCouponResponse(failureMessages);

        OrderSaga orderSaga = createOrderSaga(SagaStatus.STARTED, SagaStatus.STARTED);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));

        Order order = createOrder(OrderStatus.PENDING);
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        given(processedMessageRepository.insertIgnore(any(), any(), any())).willReturn(1);

        given(orderDataMapper.orderToPaymentRollbackEventPayload(any(), any())).willReturn(
                mock(OrderPaymentEventPayload.class));

        //when
        orderCouponService.rollback(couponResponse);

        //then
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.CANCELLING);
        assertThat(order.getFailureMessageList()).containsAll(failureMessages);
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.FAILED);
        assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATING);

        then(paymentOutboxHelper).should().savePaymentOutboxMessage(any(OrderPaymentEventPayload.class),
                eq(OrderStatus.CANCELLING), eq(SagaStatus.FAILED), eq(sagaId));
    }

    @DisplayName("주문이 이미 취소된(CANCELLED) 경우, 쿠폰 단계만 바꾸고 추가 보상 트랜잭션은 생략한다.")
    @Test
    void shouldUpdateCouponStepButSkipCompensation_whenOrderAlreadyCancelled() {
        //given
        CouponResponse couponResponse = createCouponResponse(List.of("Error"));

        OrderSaga orderSaga = createOrderSaga(SagaStatus.COMPENSATED, SagaStatus.STARTED);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));

        Order order = createOrder(OrderStatus.CANCELLED);
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        given(processedMessageRepository.insertIgnore(any(), any(), any())).willReturn(1);

        //when
        orderCouponService.rollback(couponResponse);

        //then
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.FAILED);
        assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.COMPENSATED);
        then(paymentOutboxHelper).should(never()).savePaymentOutboxMessage(any(), any(), any(), any());
    }

    @DisplayName("롤백시 쿠폰 단계가 STARTED가 아니면(이미 처리됨 등) 아무것도 하지 않는다.")
    @Test
    void shouldDoNothingOnRollback_whenCouponStepIsNotStarted() {
        //given
        CouponResponse couponResponse = createCouponResponse(List.of("Error"));
        given(orderSagaRepository.findById(sagaId))
                .willReturn(Optional.of(createOrderSaga(SagaStatus.COMPENSATING, SagaStatus.FAILED)));

        //when
        orderCouponService.rollback(couponResponse);

        //then
        then(orderRepository).should(never()).findById(any());
        then(paymentOutboxHelper).should(never()).savePaymentOutboxMessage(any(), any(), any(), any());
    }

    @DisplayName("롤백시 이미 처리된 메시지(멱등성 체크)라면 중복해서 처리하지 않는다.")
    @Test
    void shouldIgnoreRollback_whenMessageAlreadyHandled() {
        //given
        CouponResponse couponResponse = createCouponResponse(List.of("Error"));

        OrderSaga orderSaga = createOrderSaga(SagaStatus.PROCESSING, SagaStatus.STARTED);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));

        Order order = createOrder(OrderStatus.PAID);
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        given(processedMessageRepository.insertIgnore(any(), any(), any())).willReturn(0);

        //when
        orderCouponService.rollback(couponResponse);

        //then
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.STARTED);
        then(paymentOutboxHelper).should(never()).savePaymentOutboxMessage(any(), any(), any(), any());
    }

    @DisplayName("쿠폰 사용 실패 응답을 받았을 때 고객 취소로 주문이 이미 CANCELLING이면, 결제 취소 요청을 다시 보내지 않고 쿠폰 단계만 FAILED로 바꾼다.")
    @Test
    void shouldSkipPaymentCancelRequest_whenOrderIsAlreadyCancelling() {
        //given
        CouponResponse couponResponse = createCouponResponse(List.of("쿠폰이 사용 불가능한 상태입니다."));

        OrderSaga orderSaga = createOrderSaga(SagaStatus.COMPENSATING, SagaStatus.STARTED);
        given(orderSagaRepository.findById(sagaId)).willReturn(Optional.of(orderSaga));

        Order order = createOrder(OrderStatus.CANCELLING);
        given(orderRepository.findById(orderId)).willReturn(Optional.of(order));

        given(processedMessageRepository.insertIgnore(any(), any(), any())).willReturn(1);

        //when
        orderCouponService.rollback(couponResponse);

        //then
        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.CANCELLING);
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.FAILED);
        then(paymentOutboxHelper).should(never()).savePaymentOutboxMessage(any(), any(), any(), any());
    }

    private CouponResponse createCouponResponse(List<String> failureMessages) {
        return CouponResponse.builder()
                .orderId(orderId)
                .sagaId(sagaId)
                .id(UUID.randomUUID())
                .failureMessages(failureMessages)
                .build();
    }

    private Order createOrder(OrderStatus status) {
        return Order.builder()
                .id(orderId)
                .orderStatus(status)
                .build();
    }

    private OrderSaga createOrderSaga(SagaStatus paymentStatus, SagaStatus couponStatus) {
        OrderSaga orderSaga = OrderSaga.start(sagaId, orderId, true);
        orderSaga.updatePaymentStatus(paymentStatus);
        orderSaga.updateCouponStatus(couponStatus);
        return orderSaga;
    }

}
