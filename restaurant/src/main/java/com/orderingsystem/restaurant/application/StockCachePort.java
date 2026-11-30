package com.orderingsystem.restaurant.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface StockCachePort {

    void reserve(Map<UUID, Integer> quantities, UUID sagaId);

    Map<Object, Object> getHistory(UUID sagaId);

    boolean confirm(Map<Object, Object> history, UUID sagaId, UUID orderId);

    void cancelReservation(Map<Object, Object> history, UUID sagaId);

    List<UUID> findExpiredReservations(long nowEpochSecond, int limit);

    Map<Object, Object> getConfirmed(UUID orderId);

    void restoreConfirmed(Map<Object, Object> confirmed, UUID orderId);

    void update(UUID productId, int quantity);

    void delete(UUID productId);
}
