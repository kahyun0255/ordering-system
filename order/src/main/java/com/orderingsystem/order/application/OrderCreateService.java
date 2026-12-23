package com.orderingsystem.order.application;

import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.request.CreateOrderApplicationRequest;
import com.orderingsystem.order.application.dto.response.CouponValidationResponse;
import com.orderingsystem.order.application.mapper.OrderDataMapper;
import com.orderingsystem.order.application.outbox.coupon.CouponOutboxHelper;
import com.orderingsystem.order.application.outbox.payment.PaymentOutboxHelper;
import com.orderingsystem.order.application.outbox.payment.model.OrderPaymentEventPayload;
import com.orderingsystem.order.domain.event.OrderCreateEvent;
import com.orderingsystem.order.domain.exception.OrderDomainException;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.OrderAddress;
import com.orderingsystem.order.domain.model.saga.OrderSaga;
import com.orderingsystem.order.domain.repository.OrderAddressRepository;
import com.orderingsystem.order.domain.repository.OrderRepository;
import com.orderingsystem.order.domain.repository.saga.OrderSagaRepository;
import com.orderingsystem.order.domain.service.OrderValidateAndInitiateService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderCreateService {

    private final OrderDataMapper orderDataMapper;
    private final OrderRepository orderRepository;
    private final OrderValidateAndInitiateService orderValidateAndInitiateService;
    private final OrderAddressRepository orderAddressRepository;
    private final PaymentOutboxHelper paymentOutboxHelper;
    private final CouponOutboxHelper couponOutboxHelper;
    private final OrderSagaRepository orderSagaRepository;

    @Transactional
    public OrderCreateEvent createOrder(CreateOrderApplicationRequest createOrderRequest, List<String> failureMessages,
                                        UUID sagaId, List<Long> couponId,
                                        CouponValidationResponse couponValidationResponse) {
        OrderAddress orderAddress = orderDataMapper.orderAddressToStreetAddress(createOrderRequest.getAddress());
        Order order = orderDataMapper.createOrderRequestToOrder(createOrderRequest, orderAddress.getId());

        OrderCreateEvent orderCreateEvent = orderValidateAndInitiateService.validateAndInitiate(order, failureMessages);

        Order savedOrder = saveOrder(order);
        saveOrderAddress(orderAddress, order);

        if (failureMessages.isEmpty()) {
            saveOutboxMessages(sagaId, couponId, orderCreateEvent, couponValidationResponse);
            log.info("주문이 생성되었습니다. Order Id : {}", savedOrder.getId());
        } else {
            log.warn("주문이 취소되었습니다. Order Id : {}", orderCreateEvent.getOrder().getId());
            order.cancel(failureMessages);
        }

        return orderCreateEvent;
    }

    private Order saveOrder(Order order) {
        try {
            Order savedOrder = orderRepository.save(order);
            log.info("주문이 저장되었습니다. Order Id : {}", savedOrder.getId());
            return savedOrder;
        } catch (Exception e) {
            log.warn("주문이 저장되지 않았습니다.");
            throw new OrderDomainException("주문이 저장되지 않았습니다.");
        }
    }

    private void saveOrderAddress(OrderAddress orderAddress, Order order) {
        try {
            orderAddress.updateOrderId(order.getId());
            orderAddressRepository.save(orderAddress);
        } catch (Exception e) {
            log.warn("주문 주소가 저장되지 않았습니다.");
            throw new OrderDomainException("주문 주소가 저장되지 않았습니다.");
        }
    }

    private void saveOutboxMessages(UUID sagaId, List<Long> couponIds, OrderCreateEvent orderCreateEvent,
                                    CouponValidationResponse couponValidationResponse) {
        OrderStatus orderStatus = orderCreateEvent.getOrder().getOrderStatus();
        SagaStatus sagaStatus = OrderStatusToSagaStatus.orderStatusToSagaStatus(orderStatus);
        boolean hasCoupon = couponIds != null && !couponIds.isEmpty();

        OrderPaymentEventPayload paymentPayload =
                createPaymentPayload(orderCreateEvent, sagaId, couponValidationResponse, hasCoupon);

        orderSagaRepository.save(OrderSaga.start(sagaId, orderCreateEvent.getOrder().getId(), hasCoupon));
        paymentOutboxHelper.savePaymentOutboxMessage(paymentPayload, orderStatus, sagaStatus, sagaId);

        if (hasCoupon) {
            couponOutboxHelper.saveCouponOutboxMessage(
                    orderDataMapper.orderCreatedToOrderCouponEventPayload(orderCreateEvent, sagaId, couponIds),
                    orderStatus, sagaStatus, sagaId);
        }
    }

    private OrderPaymentEventPayload createPaymentPayload(OrderCreateEvent event, UUID sagaId,
                                                          CouponValidationResponse response, boolean hasCoupon) {
        if (hasCoupon) {
            return orderDataMapper.orderCreatedToOrderPaymentEventPayload(event, sagaId, response.getFinalAmount());
        }
        return orderDataMapper.orderCreatedToOrderPaymentEventPayload(event, sagaId);
    }

}
