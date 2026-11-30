package com.orderingsystem.restaurant.application.dto.request;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class RestaurantValidationApplicationRequest {
    private UUID sagaId;
    private UUID orderId;
    private List<Item> items;
    private BigDecimal totalPrice;

    public Map<UUID, Integer> toReservationQuantities() {
        Map<UUID, Integer> quantities = new LinkedHashMap<>();
        for (Item item : items) {
            quantities.merge(item.getProductId(), item.getQuantity(), Integer::sum);
        }
        return quantities;
    }

    @Getter
    @Builder
    public static class Item {
        private UUID productId;
        private int quantity;
        private BigDecimal price;
    }
}
