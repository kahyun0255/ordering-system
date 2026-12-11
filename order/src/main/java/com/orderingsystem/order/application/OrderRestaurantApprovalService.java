package com.orderingsystem.order.application;

import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.response.PaymentResponse;
import com.orderingsystem.order.application.dto.response.RestaurantOrderDecisionResponse;
import com.orderingsystem.order.application.exception.OrderApplicationException;
import com.orderingsystem.order.application.mapper.OrderDataMapper;
import com.orderingsystem.order.application.outbox.coupon.CouponOutboxHelper;
import com.orderingsystem.order.application.outbox.payment.PaymentOutboxHelper;
import com.orderingsystem.order.application.outbox.restaurant.RestaurantAcceptOutboxHelper;
import com.orderingsystem.order.domain.event.OrderRejectedEvent;
import com.orderingsystem.order.domain.exception.OrderNotFoundException;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.outbox.MessageType;
import com.orderingsystem.order.domain.model.outbox.PaymentOutbox;
import com.orderingsystem.order.domain.model.outbox.RestaurantAcceptOutbox;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.outbox.ProcessedMessageRepository;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderRestaurantApprovalService {

    private final OrderRepository orderRepository;
    private final ProcessedMessageRepository processedMessageRepository;
    private final PaymentOutboxHelper paymentOutboxHelper;
    private final OrderDataMapper orderDataMapper;
    private final CouponOutboxHelper couponOutboxHelper;
    private final RestaurantAcceptOutboxHelper restaurantAcceptOutboxHelper;

    @Transactional
    public void approve(RestaurantOrderDecisionResponse response) {
        if (checkAndMarkProcessed(response, MessageType.RESTAURANT_APPROVAL)) {
            return;
        }

        Optional<RestaurantAcceptOutbox> restaurantAcceptOutboxResponse =
                restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(
                        response.getSagaId(), SagaStatus.PROCESSING);

        if (restaurantAcceptOutboxResponse.isEmpty()) {
            log.info("해당 Saga Id : [{}]에 대한 PROCESSING 상태의 RestaurantAcceptOutbox가 없어 승인 메시지를 무시합니다. Order Id : [{}]",
                    response.getSagaId(), response.getOrderId());
            return;
        }

        Order order = findOrder(response.getOrderId());

        if (isCancelInProgress(order)) {
            return;
        }

        order.approve();

        SagaStatus sagaStatus = OrderStatusToSagaStatus.orderStatusToSagaStatus(order.getOrderStatus());

        updateRestaurantAcceptOutbox(restaurantAcceptOutboxResponse.get(), order.getOrderStatus(), sagaStatus);
        updatePaymentOutbox(findPaymentOutbox(response.getSagaId(), SagaStatus.PROCESSING), order.getOrderStatus(),
                sagaStatus);

        log.info("주문이 승인되었습니다. OrderId : [{}], SagaId : [{}]", response.getOrderId(), response.getSagaId());
    }

    @Transactional
    public void rejecting(RestaurantOrderDecisionResponse response) {
        log.info("레스토랑 주문 거절 처리 시작. Order Id : {}", response.getOrderId());
        if (checkAndMarkProcessed(response, MessageType.RESTAURANT_REJECT)) {
            return;
        }

        Optional<RestaurantAcceptOutbox> restaurantAcceptOutboxResponse =
                restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(response.getSagaId(),
                        SagaStatus.PROCESSING);

        if (restaurantAcceptOutboxResponse.isEmpty()) {
            log.info("해당 Saga Id : [{}] 에 대한 PROCESSING 상태의 RestaurantAcceptOutbox가 없어 거절 메시지를 무시합니다. Order Id : [{}]",
                    response.getSagaId(), response.getOrderId());
            return;
        }

        Order order = findOrder(response.getOrderId());

        if (isCancelInProgress(order)) {
            return;
        }

        OrderRejectedEvent orderRejectedEvent = order.rejecting();

        SagaStatus sagaStatus = OrderStatusToSagaStatus.orderStatusToSagaStatus(order.getOrderStatus());

        updateRestaurantAcceptOutbox(restaurantAcceptOutboxResponse.get(), order.getOrderStatus(), sagaStatus);

        paymentOutboxHelper.savePaymentOutboxMessage(
                orderDataMapper.orderRejectedEventToOrderPaymentEventPayload(orderRejectedEvent, response.getSagaId()),
                order.getOrderStatus(),
                sagaStatus,
                response.getSagaId()
        );

        log.info("레스토랑 거절로 인해 주문을 rejecting 처리했습니다. Order Id : [{}], Saga Id : [{}]", order.getId(),
                response.getSagaId());
    }

    @Transactional
    public void reject(PaymentResponse response) {
        log.info("환불 완료 응답 수신. 주문 거절 reject 시작. OrderId : [{}], SagaId : [{}]",
                response.getOrderId(), response.getSagaId());

        if (checkAndMarkProcessed(response.getId(), response.getOrderId(), response.getSagaId(),
                MessageType.PAYMENT_ROLLBACK)) {
            return;
        }

        Optional<PaymentOutbox> refundOutboxResponse = paymentOutboxHelper.getPaymentOutboxBySagaIdAndSagaStatus(
                response.getSagaId(), SagaStatus.COMPENSATING);

        if (refundOutboxResponse.isEmpty()) {
            log.info("해당 SagaId : [{}]에 대한 COMPENSATING 상태의 Payment Outbox가 없어 환불 완료 메시지를 무시합니다. OrderId : [{}]",
                    response.getSagaId(), response.getOrderId());
            return;
        }

        Order order = findOrder(response.getOrderId());
        order.reject();

        SagaStatus sagaStatus = OrderStatusToSagaStatus.orderStatusToSagaStatus(order.getOrderStatus());

        if (order.hasCoupon()) {
            couponOutboxHelper.saveCouponOutboxMessage(
                    orderDataMapper.orderToCouponRollbackEventPayload(order, response.getSagaId()),
                    order.getOrderStatus(),
                    sagaStatus,
                    response.getSagaId()
            );
        } else {
            log.info("쿠폰을 사용하지 않는 주문이므로 쿠폰 복구를 요청하지 않습니다. Order Id : [{}]", response.getOrderId());
        }

        updatePaymentOutbox(refundOutboxResponse.get(), order.getOrderStatus(), sagaStatus);

        paymentOutboxHelper.getPaymentOutboxBySagaIdAndSagaStatus(response.getSagaId(), SagaStatus.PROCESSING)
                .ifPresent(paymentOutbox -> updatePaymentOutbox(paymentOutbox, order.getOrderStatus(), sagaStatus));

        restaurantAcceptOutboxHelper.getRestaurantAcceptOutboxBySagaIdAndSagaStatus(response.getSagaId(),
                        SagaStatus.COMPENSATING)
                .ifPresent(restaurantAcceptOutbox ->
                        updateRestaurantAcceptOutbox(restaurantAcceptOutbox, order.getOrderStatus(), sagaStatus));

        log.info("주문 reject 처리 완료. Order Id : [{}], Saga Id : [{}]", response.getOrderId(), response.getSagaId());
    }

    private boolean checkAndMarkProcessed(RestaurantOrderDecisionResponse restaurantOrderDecisionResponse,
                                          MessageType messageType) {
        return checkAndMarkProcessed(restaurantOrderDecisionResponse.getId(),
                restaurantOrderDecisionResponse.getOrderId(), restaurantOrderDecisionResponse.getSagaId(), messageType);
    }

    private boolean checkAndMarkProcessed(UUID messageId, UUID orderId, UUID sagaId, MessageType messageType) {
        int inserted = processedMessageRepository.insertIgnore(
                messageId,
                messageType.name(),
                ZonedDateTime.now()
        );

        if (inserted == 0) {
            log.info("이미 {} 메시지가 처리되었습니다. Order Id : {}, Saga Id : {}", messageType, orderId, sagaId);
            return true;
        }

        return false;
    }

    private boolean isCancelInProgress(Order order) {
        if (order.getOrderStatus() == OrderStatus.CANCELLING || order.getOrderStatus() == OrderStatus.CANCELLED) {
            log.info("주문이 이미 {} 상태이므로 레스토랑 승인/거절 응답을 처리하지 않습니다. Order Id : [{}]",
                    order.getOrderStatus(), order.getId());
            return true;
        }
        return false;
    }

    private void updateRestaurantAcceptOutbox(RestaurantAcceptOutbox restaurantAcceptOutbox, OrderStatus orderStatus,
                                              SagaStatus sagaStatus) {
        restaurantAcceptOutbox.updateProcessedAt(ZonedDateTime.now());
        restaurantAcceptOutbox.updateOrderStatus(orderStatus);
        restaurantAcceptOutbox.updateSagaStatus(sagaStatus);
    }

    private PaymentOutbox findPaymentOutbox(UUID sagaId, SagaStatus sagaStatus) {
        return paymentOutboxHelper.getPaymentOutboxBySagaIdAndSagaStatus(sagaId, sagaStatus)
                .orElseThrow(() -> new OrderApplicationException(
                        "SagaStatus가 " + sagaStatus.name() + " 상태인 PaymentOutbox를 찾지 못했습니다. Saga Id : " + sagaId));
    }

    private void updatePaymentOutbox(PaymentOutbox paymentOutbox, OrderStatus orderStatus, SagaStatus sagaStatus) {
        paymentOutbox.updateProcessedAt(ZonedDateTime.now());
        paymentOutbox.updateOrderStatus(orderStatus);
        paymentOutbox.updateSagaStatus(sagaStatus);
    }

    private Order findOrder(UUID orderId) {
        Optional<Order> order = orderRepository.findById(orderId);

        if (order.isEmpty()) {
            log.error("주문 정보를 찾을 수 없습니다. Order Id : {}", orderId);
            throw new OrderNotFoundException("주문 정보를 찾을 수 없습니다.");
        }
        return order.get();
    }

}
