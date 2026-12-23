package com.orderingsystem.order.application;

import static com.orderingsystem.common.domain.status.OrderStatus.CANCELLING;

import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.domain.status.PaymentStatus;
import com.orderingsystem.common.saga.SagaConstants;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.common.saga.SagaStep;
import com.orderingsystem.order.application.dto.response.PaymentResponse;
import com.orderingsystem.order.application.mapper.OrderDataMapper;
import com.orderingsystem.order.application.outbox.coupon.CouponOutboxHelper;
import com.orderingsystem.order.application.outbox.product.ProductOutboxHelper;
import com.orderingsystem.order.application.outbox.restaurant.RestaurantAcceptOutboxHelper;
import com.orderingsystem.order.domain.event.OrderPaidEvent;
import com.orderingsystem.order.domain.exception.OrderNotFoundException;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.outbox.MessageType;
import com.orderingsystem.order.domain.model.saga.OrderSaga;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.ProcessedMessageRepository;
import com.orderingsystem.order.domain.repository.saga.OrderSagaRepository;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Slf4j
@RequiredArgsConstructor
public class OrderPaymentService implements SagaStep<PaymentResponse> {

    private final OrderRepository orderRepository;
    private final RestaurantAcceptOutboxHelper restaurantAcceptOutboxHelper;
    private final OrderDataMapper orderDataMapper;
    private final ProcessedMessageRepository processedMessageRepository;
    private final ProductOutboxHelper productOutboxHelper;
    private final CouponOutboxHelper couponOutboxHelper;
    private final OrderSagaRepository orderSagaRepository;

    @Override
    @Transactional
    public void process(PaymentResponse paymentResponse) {
        log.info("해당 주문의 결제 처리를 시작합니다. Order Id : {}", paymentResponse.getOrderId());

        Optional<OrderSaga> orderSagaResponse = orderSagaRepository.findById(paymentResponse.getSagaId());

        if (orderSagaResponse.isEmpty() || !orderSagaResponse.get().isPaymentIn(SagaStatus.STARTED)){
            log.info("결제 단계가 STARTED가 아니므로 결제 완료 메시지를 처리하지 않습니다. SagaId : [{}]", paymentResponse.getSagaId());
            return;
        }

        OrderSaga orderSaga = orderSagaResponse.get();

        Order order = findOrder(paymentResponse.getOrderId());

        if (order.getOrderStatus() == OrderStatus.APPROVED
                || order.getOrderStatus() == OrderStatus.CANCELLED
                || order.getOrderStatus() == CANCELLING) {
            log.info("주문이 이미 승인/취소 처리된 상태입니다. 결제 처리를 생략합니다. Order Id : {}", paymentResponse.getOrderId());
            return;
        }

        if (checkAndMarkProcessed(paymentResponse, MessageType.PAYMENT_COMPLETE)) {
            return;
        }

        boolean hasCoupon = order.hasCoupon();

        OrderPaidEvent orderPaidEvent = order.pay();
        orderSaga.updatePaymentStatus(SagaStatus.PROCESSING);

        SagaStatus sagaStatus =
                OrderStatusToSagaStatus.orderStatusToSagaStatus(orderPaidEvent.getOrder().getOrderStatus());

        if (hasCoupon && !order.isCouponCompleted()) {
            log.info("결제는 완료되었으나 쿠폰 처리 대기중. OrderId : [{}], SagaId : [{}]",
                    paymentResponse.getOrderId(), paymentResponse.getSagaId());
            return;
        }

        log.info("주문 결제 완료, 레스토랑 접수 요청. OrderId : [{}], SagaId : [{}]", paymentResponse.getOrderId(), paymentResponse.getSagaId());
        sendToRestaurant(paymentResponse.getSagaId(), orderPaidEvent, sagaStatus, orderSaga);
    }

    @Override
    @Transactional
    public void rollback(PaymentResponse paymentResponse) {
        log.info("해당 주문의 주문 취소를 시작합니다. Order Id : {}", paymentResponse.getOrderId());

        Optional<OrderSaga> orderSagaResponse = orderSagaRepository.findById(paymentResponse.getSagaId());

        if (orderSagaResponse.isEmpty() || !orderSagaResponse.get().isPaymentIn(SagaStatus.STARTED, SagaStatus.PROCESSING, SagaStatus.COMPENSATING)){
            log.warn("결제 단계가 롤백 가능한 상태가 아닙니다. 이미 롤백 처리된 사가일 수 있습니다. SagaId : [{}]", paymentResponse.getSagaId());
            return;
        }

        OrderSaga orderSaga = orderSagaResponse.get();
        Order order = findOrder(paymentResponse.getOrderId());

        if (checkAndMarkProcessed(paymentResponse, MessageType.PAYMENT_ROLLBACK)) {
            return;
        }

        if (order.getOrderStatus() != OrderStatus.CANCELLED) {
            rollbackPaymentForOrder(order, paymentResponse);

            log.info("결제 실패/취소로 인한 주문 취소 처리. OrderId : [{}]", order.getId());

            SagaStatus sagaStatus = OrderStatusToSagaStatus.orderStatusToSagaStatus(order.getOrderStatus());

            if (order.hasCoupon()) {
                couponOutboxHelper.saveCouponOutboxMessage(
                        orderDataMapper.orderToCouponRollbackEventPayload(order, paymentResponse.getSagaId()),
                        order.getOrderStatus(),
                        sagaStatus,
                        paymentResponse.getSagaId()
                );
            }

            productOutboxHelper.saveProductOutboxMessage(
                    orderDataMapper.orderToStockReservationCancelEventPayload(order, paymentResponse.getSagaId(),
                            SagaConstants.INVENTORY_COMPENSATE),
                    SagaConstants.INVENTORY_COMPENSATE,
                    sagaStatus,
                    paymentResponse.getSagaId()
            );
        } else {
            log.info("주문이 이미 취소 상태이므로 추가적인 보상 트랜잭션 발행하지 않음. Order Id : [{}]", order.getId());
        }
        orderSaga.updatePaymentStatus(isPaymentFailed(paymentResponse)?SagaStatus.FAILED : SagaStatus.COMPENSATED);

        log.info("해당 주문의 주문 취소가 성공적으로 완료되었습니다. Order Id : {}", paymentResponse.getOrderId());
    }

    private boolean checkAndMarkProcessed(PaymentResponse paymentRequest, MessageType messageType) {
        int inserted = processedMessageRepository.insertIgnore(
                paymentRequest.getId(),
                messageType.name(),
                ZonedDateTime.now()
        );

        if (inserted == 0) {
            log.info("이미 {} 메시지가 처리되었습니다. Order Id : {}, Saga Id : {}",
                    messageType, paymentRequest.getOrderId(), paymentRequest.getSagaId());
            return true;
        }
        return false;
    }

    private void rollbackPaymentForOrder(Order order, PaymentResponse paymentResponse) {
        order.cancel(paymentResponse.getFailureMessages());
    }

    private Order findOrder(UUID orderId) {
        Optional<Order> order = orderRepository.findById(orderId);

        if (order.isEmpty()) {
            log.error("주문을 찾을 수 없습니다. Order Id : {}", orderId);
            throw new OrderNotFoundException("주문을 찾을 수 없습니다. Order Id : " + orderId);
        }
        return order.get();
    }

    private void sendToRestaurant(UUID sagaId, OrderPaidEvent orderPaidEvent, SagaStatus sagaStatus,
                                  OrderSaga orderSaga) {
        orderSaga.updateRestaurantStatus(SagaStatus.STARTED);

        restaurantAcceptOutboxHelper.saveRestaurantAcceptOutboxMessage(
                orderDataMapper.orderPaidEventToRestaurantAcceptEventPayload(orderPaidEvent, sagaId),
                orderPaidEvent.getOrder().getOrderStatus(),
                sagaStatus,
                sagaId
        );
    }

    private boolean isPaymentFailed(PaymentResponse paymentResponse) {
        return PaymentStatus.FAILED.name().equals(paymentResponse.getPaymentStatus());
    }

}
