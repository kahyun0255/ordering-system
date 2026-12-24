package com.orderingsystem.order.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.order.domain.exception.OrderNotFoundException;
import com.orderingsystem.order.domain.model.Order;
import com.orderingsystem.order.domain.model.OrderItem;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class OrderRepositoryTest {

    @Autowired
    private OrderRepository orderRepository;

    @DisplayName("주문이 있으면 주문을 반환한다.")
    @Test
    void shouldReturnOrder_whenOrderExists() {
        //given
        UUID orderId = UUID.randomUUID();
        orderRepository.save(Order.builder()
                .id(orderId)
                .customerId(UUID.randomUUID())
                .restaurantId(UUID.randomUUID())
                .trackingId(UUID.randomUUID())
                .address(UUID.randomUUID())
                .price(new Money(new BigDecimal("20.00")))
                .items(List.of(OrderItem.builder().productId(UUID.randomUUID()).build()))
                .orderStatus(OrderStatus.PENDING)
                .couponIds(List.of())
                .failureMessages("")
                .build());

        //when
        Order order = orderRepository.getOrThrow(orderId);

        //then
        assertThat(order.getId()).isEqualTo(orderId);
    }

    @DisplayName("주문이 없으면 주문 ID 없이 OrderNotFoundException이 발생하고, 주문 ID는 로그에만 남는다.")
    @Test
    void shouldThrowOrderNotFoundExceptionAndLogOrderId_whenOrderDoesNotExist(CapturedOutput output) {
        //given
        UUID orderId = UUID.randomUUID();

        //when, then
        assertThatThrownBy(() -> orderRepository.getOrThrow(orderId))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessage("주문 정보를 찾을 수 없습니다.")
                .hasMessageNotContaining(orderId.toString());
        assertThat(output.getAll()).contains("주문 정보를 찾을 수 없습니다. Order Id : " + orderId);
    }

}
