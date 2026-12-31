package com.orderingsystem.restaurant.application;

import com.orderingsystem.restaurant.application.dto.request.ProductRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class InventoryFacade {

    private final StockCachePort stockCachePort;
    private final InventoryService inventoryService;

    public void reserve(Map<UUID, Integer> quantities, UUID sagaId) {
        stockCachePort.reserve(quantities, sagaId);
    }

    public void confirm(UUID sagaId, UUID orderId) {
        // Redis 확정 뒤 DB 커밋이 실패해 다시 들어온 경우 : Redis는 이미 확정되었으므로 DB 재고만 차감.
        Map<Object, Object> confirmed = stockCachePort.getConfirmed(orderId);
        if (confirmed != null && !confirmed.isEmpty()) {
            log.info("Redis 재고가 이미 확정된 주문입니다. DB 재고만 차감합니다. OrderId : [{}]", orderId);
            inventoryService.confirm(confirmed);
            return;
        }

        Map<Object, Object> history = stockCachePort.getHistory(sagaId);
        if (history == null || history.isEmpty()) {
            log.warn("확정할 재고 예약 내역이 존재하지 않습니다. sagaId : [{}]", sagaId);
            throw new IllegalStateException("확정할 재고 예약 내역이 존재하지 않습니다.");
        }

        // DB 차감을 먼저 하고 Redis를 확정한다. Redis가 실패하면 같은 트랜잭션의 DB 차감도 롤백된다.
        inventoryService.confirm(history);
        if (!stockCachePort.confirm(history, sagaId, orderId)) {
            log.info("이미 확정되었거나 해제된 재고 예약입니다. SagaId : [{}]", sagaId);
            throw new IllegalStateException("이미 확정되었거나 해제된 재고 예약입니다.");
        }
    }

    public void cancelByState(ProductRequest productRequest) {
        UUID orderId = productRequest.getOrderId();
        UUID sagaId = productRequest.getSagaId();
        log.info("주문 취소로 인한 재고 복구 진행. OrderId : [{}]", orderId);

        Map<Object, Object> confirmed = stockCachePort.getConfirmed(orderId);
        if (confirmed != null && !confirmed.isEmpty()) {
            inventoryService.cancel(confirmed, productRequest);
            stockCachePort.restoreConfirmed(confirmed, orderId);
            return;
        }

        Map<Object, Object> history = stockCachePort.getHistory(sagaId);
        if (history != null && !history.isEmpty()) {
            inventoryService.cancelReservation(productRequest);
            stockCachePort.cancelReservation(history, sagaId);
            return;
        }

        log.info("복구할 Redis 재고 상태가 없습니다. 이미 복구되었거나 예약되지 않은 주문입니다. orderId : [{}], sagaId : [{}]",
                orderId, sagaId);
    }

    public void cancelReservation(UUID sagaId) {
        Map<Object, Object> history = stockCachePort.getHistory(sagaId);
        stockCachePort.cancelReservation(history, sagaId);
    }

    public Map<Object, Object> getConfirmed(UUID orderId) {
        Map<Object, Object> confirmed = stockCachePort.getConfirmed(orderId);
        if (confirmed == null || confirmed.isEmpty()) {
            log.warn("복구할 확정 재고 내역이 없습니다. OrderId : [{}]", orderId);
            return Map.of();
        }
        return confirmed;
    }

    public void restoreConfirmedCache(Map<Object, Object> confirmed, UUID orderId) {
        try {
            stockCachePort.restoreConfirmed(confirmed, orderId);
        } catch (Exception e) {
            // DB 재고는 이미 복구되어 커밋되었으므로, Redis는 재고 동기화 스케줄러가 DB 기준으로 맞춘다.
            log.error("Redis 재고 복구 실패. 재고 동기화 스케줄러가 DB 기준으로 맞춥니다. OrderId : [{}]", orderId, e);
        }
    }

    public int releaseExpiredReservations(long nowEpochSecond, int limit) {
        List<UUID> expiredSagaIds = stockCachePort.findExpiredReservations(nowEpochSecond, limit);

        for (UUID sagaId : expiredSagaIds) {
            try {
                log.info("재고 예약 유효시간이 지나 예약을 해제합니다. SagaId : [{}]", sagaId);
                cancelReservation(sagaId);
            } catch (Exception e) {
                log.error("만료된 재고 예약 해제에 실패했습니다. SagaId : [{}]", sagaId, e);
            }
        }

        return expiredSagaIds.size();
    }

}
