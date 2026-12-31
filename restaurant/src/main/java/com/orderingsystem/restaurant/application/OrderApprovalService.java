package com.orderingsystem.restaurant.application;

import com.orderingsystem.restaurant.application.mapper.RestaurantDataMapper;
import com.orderingsystem.restaurant.application.outbox.order.OrderOutboxHelper;
import com.orderingsystem.restaurant.domain.event.order.orderapproval.OrderApprovedEvent;
import com.orderingsystem.restaurant.domain.event.order.orderapproval.OrderRejectedEvent;
import com.orderingsystem.restaurant.domain.exception.RestaurantDomainException;
import com.orderingsystem.restaurant.domain.exception.RestaurantNotFoundException;
import com.orderingsystem.restaurant.domain.model.OrderApproval;
import com.orderingsystem.restaurant.domain.repository.OrderApprovalRepository;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class OrderApprovalService {

    private final OrderApprovalRepository orderApprovalRepository;
    private final OrderOutboxHelper orderOutboxHelper;
    private final RestaurantDataMapper restaurantDataMapper;
    private final InventoryService inventoryService;

    @Transactional
    public void approval(UUID restaurantId, UUID orderId, UUID ownerId) {
        OrderApproval orderApproval = getOrderApproval(restaurantId, orderId);
        UUID sagaId = getSagaId(orderApproval);
        OrderApprovedEvent orderApprovedEvent = orderApproval.approval();

        orderOutboxHelper.saveOrderOutboxMessage(
                restaurantDataMapper.restaurantApprovalEventToOrderEventPayload(orderApprovedEvent),
                orderApprovedEvent.getOrderApproval().getStatus(),
                sagaId
        );

        log.info("[{}] 유저가 [{}] 레스토랑의 [{}] 주문 승인 완료.", ownerId, restaurantId, orderId);
    }

    @Transactional
    public void reject(UUID restaurantId, UUID orderId, UUID ownerId, Map<Object, Object> confirmed) {
        OrderApproval orderApproval = getOrderApproval(restaurantId, orderId);
        UUID sagaId = getSagaId(orderApproval);
        OrderRejectedEvent orderRejectedEvent = orderApproval.reject();
        inventoryService.restore(confirmed);

        orderOutboxHelper.saveOrderOutboxMessage(
                restaurantDataMapper.restaurantApprovalEventToOrderEventPayload(orderRejectedEvent),
                orderRejectedEvent.getOrderApproval().getStatus(),
                sagaId
        );

        log.info("[{}] 유저가 [{}] 레스토랑의 [{}] 주문 거절 완료.", ownerId, restaurantId, orderId);
    }

    private OrderApproval getOrderApproval(UUID restaurantId, UUID orderId) {
        return orderApprovalRepository.findByOrderIdAndRestaurantId(orderId, restaurantId)
                .orElseThrow(() -> {
                    log.warn("[{}] 레스토랑에서 [{}] 주문 내역을 찾을 수 없습니다.", restaurantId, orderId);
                    return new RestaurantNotFoundException("주문 내역을 찾을 수 없습니다.");
                });
    }

    private UUID getSagaId(OrderApproval orderApproval) {
        if (orderApproval.getSagaId() == null) {
            // 이 컬럼이 생기기 전에 접수된 주문이라 원래 사가와 연결할 수 없으므로 직접 확인해야 해서 error로 남김
            log.error("주문 접수 정보에 Saga Id가 없습니다. Order Id : [{}], Restaurant Id : [{}]",
                    orderApproval.getOrderId(), orderApproval.getRestaurantId());
            throw new RestaurantDomainException("주문 접수 정보에 Saga Id가 없습니다.");
        }
        return orderApproval.getSagaId();
    }

}
