package com.orderingsystem.order.application;

import com.orderingsystem.order.application.dto.request.CreateOrderApplicationRequest;
import com.orderingsystem.order.application.dto.response.CouponValidationResponse;
import com.orderingsystem.order.application.dto.response.CreateOrderResponse;
import com.orderingsystem.order.application.mapper.OrderDataMapper;
import com.orderingsystem.order.application.port.out.CouponApi;
import com.orderingsystem.order.application.port.out.RestaurantApi;
import com.orderingsystem.order.domain.event.OrderCreateEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderFacade {

    private final RestaurantApi restaurantApi;
    private final OrderCreateService orderCreateService;
    private final OrderCancelService orderCancelService;
    private final OrderService orderService;
    private final OrderDataMapper orderDataMapper;
    private final CouponApi couponApi;

    public CreateOrderResponse createOrder(CreateOrderApplicationRequest createOrderRequest) {
        List<String> failureMessages = new ArrayList<>();

        UUID sagaId = UUID.randomUUID();

        orderService.checkCustomer(createOrderRequest.getCustomerId());

        CouponValidationResponse couponValidationResponse = null;
        if (createOrderRequest.getCouponId() != null && !createOrderRequest.getCouponId().isEmpty()) {
            couponValidationResponse = couponApi.validateCoupons(
                    orderDataMapper.createOrderRequestToValidationCouponApplicationRequest(createOrderRequest), sagaId);

            checkCouponValidity(couponValidationResponse, failureMessages, createOrderRequest.getCustomerId(), sagaId);
        }

        boolean isStockReserved = false;
        if (failureMessages.isEmpty()) {
            validateAndReserveStock(createOrderRequest, sagaId);
            isStockReserved = true;
        }

        OrderCreateEvent orderCreateEvent;

        try {
            orderCreateEvent = orderCreateService.createOrder(createOrderRequest, failureMessages, sagaId,
                    createOrderRequest.getCouponId(), couponValidationResponse);
        } catch (RuntimeException e) {
            if (isStockReserved) {
                cancelStockReservation(sagaId);
            }
            throw e;
        }

        if (isStockReserved && !failureMessages.isEmpty()) {
            cancelStockReservation(sagaId);
        }

        log.info("주문이 생성되었습니다. Order Id : {}", orderCreateEvent.getOrder().getId());

        String resultMessage = "주문이 성공적으로 생성되었습니다.";
        if (!failureMessages.isEmpty()) {
            resultMessage = "주문이 취소되었습니다.";
        }

        return orderDataMapper.orderToCreateOrderResponse(orderCreateEvent.getOrder(), resultMessage);
    }

    private void checkCouponValidity(CouponValidationResponse couponValidationResponse, List<String> failureMessages,
                                     UUID userId, UUID sagaId) {
        if (!couponValidationResponse.isValid()) {
            log.info("[{}] 유저의 주문 쿠폰 검증 실패 : {}, SagaId : [{}]", userId, couponValidationResponse.getMessage(), sagaId);
            failureMessages.add(couponValidationResponse.getMessage());
        }
    }

    private void validateAndReserveStock(CreateOrderApplicationRequest request, UUID sagaId) {
        try {
            restaurantApi.validateAndReserveStock(request, sagaId);
        } catch (RuntimeException e) {
            // 4xx는 레스토랑이 검증/재고 단계에서 거절한 것이라 예약이 없다.
            // 5xx, 시간 초과, 네트워크 오류는 레스토랑에서 예약이 끝났을 수 있으므로 해제를 요청한다.
            if (!isClientError(e)) {
                cancelStockReservation(sagaId);
            }
            throw e;
        }
    }

    private boolean isClientError(RuntimeException e) {
        return e instanceof ResponseStatusException responseStatusException &&
                responseStatusException.getStatusCode().is4xxClientError();
    }

    private void cancelStockReservation(UUID sagaId) {
        try {
            restaurantApi.cancelStockReservation(sagaId);
            log.info("주문 생성 실패로 재고 예약 해제를 요청. SagaId : [{}]", sagaId);
        } catch (Exception e) {
            log.error("재고 예약 해제 요청 실패. SagaId : [{}], error : [{}]", sagaId, e.toString());
        }
    }

    public void cancelOrder(UUID trackingId, UUID userId) {
        log.info("[{}] 유저가 [{}] trackingId에 해당하는 주문을 취소.", userId, trackingId);

        orderService.checkCustomer(userId);
        orderCancelService.cancelOrder(trackingId, userId);
    }

}
