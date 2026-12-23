package com.orderingsystem.order.domain.repository.saga;

import com.orderingsystem.order.domain.model.saga.OrderSaga;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderSagaRepository extends JpaRepository<OrderSaga, UUID> {

    Optional<OrderSaga> findByOrderId(UUID orderId);

}
