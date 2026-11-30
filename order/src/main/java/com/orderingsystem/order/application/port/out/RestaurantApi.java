package com.orderingsystem.order.application.port.out;

import com.orderingsystem.order.application.dto.request.CreateOrderApplicationRequest;
import java.util.UUID;

public interface RestaurantApi {

    void validateAndReserveStock(CreateOrderApplicationRequest createOrderRequest, UUID sagaId);

    void cancelStockReservation(UUID sagaId);

}
