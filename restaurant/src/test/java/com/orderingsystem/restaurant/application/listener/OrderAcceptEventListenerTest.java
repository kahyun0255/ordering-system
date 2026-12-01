package com.orderingsystem.restaurant.application.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.restaurant.application.InventoryFacade;
import com.orderingsystem.restaurant.domain.event.order.orderaccept.OrderAcceptedEvent;
import com.orderingsystem.restaurant.domain.model.OrderApproval;
import com.orderingsystem.restaurant.domain.model.Product;
import com.orderingsystem.restaurant.domain.repository.ProductRepository;
import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class OrderAcceptEventListenerTest {

    @Autowired
    private ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private InventoryFacade inventoryFacade;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Value("${key.stock}")
    private String stockKey;

    @Value("${key.reserved}")
    private String reserveKey;

    @Value("${key.history}")
    private String historyKey;

    @Value("${key.confirmed}")
    private String confirmedKey;

    @Value("${key.reservation-expiry}")
    private String reservationExpiryKey;

    private UUID productId;
    private UUID orderId;
    private UUID sagaId;

    @BeforeEach
    void setUp() {
        productId = UUID.randomUUID();
        orderId = UUID.randomUUID();
        sagaId = UUID.randomUUID();

        productRepository.save(Product.builder()
                .productId(productId)
                .name("상품1")
                .price(new Money(BigDecimal.valueOf(1000)))
                .available(true)
                .quantity(100)
                .build());

        redisTemplate.opsForValue().set(stockKey + productId, "100");
        redisTemplate.delete(reserveKey + productId);
        inventoryFacade.reserve(Map.of(productId, 10), sagaId);
    }

    @AfterEach
    void tearDown() {
        redisTemplate.delete(List.of(stockKey + productId, reserveKey + productId,
                historyKey + sagaId, confirmedKey + orderId));
        redisTemplate.opsForZSet().remove(reservationExpiryKey, sagaId.toString());
        productRepository.deleteAllInBatch();
    }

    @DisplayName("주문 접수 트랜잭션이 커밋되면 DB 재고 차감과 Redis 재고 확정이 함께 반영된다.")
    @Test
    void shouldDecreaseDbAndRedisStockTogether_whenOrderAcceptTransactionCommits() {
        //given
        OrderAcceptedEvent orderAcceptedEvent = orderAcceptedEvent();

        //when
        transactionTemplate.executeWithoutResult(status -> applicationEventPublisher.publishEvent(orderAcceptedEvent));

        //then
        assertThat(productRepository.findById(productId).orElseThrow().getQuantity()).isEqualTo(90);
        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("90");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("0");
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();
        assertThat(redisTemplate.opsForHash().entries(confirmedKey + orderId))
                .containsEntry(productId.toString(), "10");
    }

    @DisplayName("Redis 재고 확정이 실패하면 같은 트랜잭션의 DB 재고 차감도 롤백되고 예약 내역은 남는다.")
    @Test
    void shouldRollbackDbStockAndKeepReservation_whenRedisConfirmFails() {
        //given
        OrderAcceptedEvent orderAcceptedEvent = orderAcceptedEvent();
        redisTemplate.delete(stockKey + productId);

        //when, then
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(
                status -> applicationEventPublisher.publishEvent(orderAcceptedEvent)))
                .isInstanceOf(RuntimeException.class);

        assertThat(productRepository.findById(productId).orElseThrow().getQuantity()).isEqualTo(100);
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isTrue();
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("10");
    }

    private OrderAcceptedEvent orderAcceptedEvent() {
        OrderApproval orderApproval = OrderApproval.builder()
                .id(UUID.randomUUID())
                .orderId(orderId)
                .restaurantId(UUID.randomUUID())
                .status(OrderApprovalStatus.ACCEPTED)
                .build();
        return new OrderAcceptedEvent(orderApproval, orderApproval.getRestaurantId(), sagaId, List.of(),
                ZonedDateTime.now());
    }

}
