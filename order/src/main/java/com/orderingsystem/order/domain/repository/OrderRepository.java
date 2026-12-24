package com.orderingsystem.order.domain.repository;

import com.orderingsystem.order.domain.exception.OrderNotFoundException;
import com.orderingsystem.order.domain.model.Order;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface OrderRepository extends JpaRepository<Order, UUID> {

    Optional<Order> findByTrackingId(UUID trackingId);

    Optional<Order> findByTrackingIdAndCustomerId(UUID trackingId, UUID customerId);

    default Order getOrThrow(UUID orderId) {
        return findById(orderId)
                .orElseThrow(() -> {
                    LoggerFactory.getLogger(OrderRepository.class)
                            .warn("주문 정보를 찾을 수 없습니다. Order Id : {}", orderId);
                    return new OrderNotFoundException("주문 정보를 찾을 수 없습니다.");
                });
    }

}
