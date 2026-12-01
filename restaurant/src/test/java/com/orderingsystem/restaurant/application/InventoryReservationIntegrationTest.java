package com.orderingsystem.restaurant.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.util.RedisTransaction;
import com.orderingsystem.restaurant.application.dto.request.RestaurantValidationApplicationRequest;
import com.orderingsystem.restaurant.application.dto.request.RestaurantValidationApplicationRequest.Item;
import com.orderingsystem.restaurant.domain.model.Product;
import com.orderingsystem.restaurant.domain.repository.ProductRepository;
import java.math.BigDecimal;
import java.time.Instant;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class InventoryReservationIntegrationTest {

    @TestConfiguration
    static class TestRedisConfig {
        @Bean
        public RedisTransaction redisTransaction() {
            return new RedisTransaction() {
                @Override
                public void execute(RedisTemplate<String, String> redisTemplate,
                                    java.util.function.Consumer<RedisOperations<String, String>> callback) {
                    callback.accept(redisTemplate);
                }
            };
        }
    }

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

    @Value("${key.reservation-expiry}")
    private String reservationExpiryKey;

    private UUID productId;
    private UUID sagaId;
    private UUID orderId;

    @BeforeEach
    void setUp() {
        productId = UUID.randomUUID();
        sagaId = UUID.randomUUID();
        orderId = UUID.randomUUID();

        productRepository.save(Product.builder()
                .productId(productId)
                .name("상품")
                .price(new Money(BigDecimal.valueOf(1000)))
                .quantity(10)
                .available(true)
                .build());

        redisTemplate.opsForValue().set(stockKey + productId, "10");
    }

    @AfterEach
    void tearDown() {
        redisTemplate.delete(List.of(stockKey + productId, reserveKey + productId, historyKey + sagaId));
        redisTemplate.opsForZSet().remove(reservationExpiryKey, sagaId.toString());
        productRepository.deleteAllInBatch();
    }

    @DisplayName("예약 유효 시간이 지나면 만료 해제로 예약 수량과 history가 정리된다.")
    @Test
    void shouldReleaseReservation_whenReservationExpired() {
        //given
        inventoryFacade.reserve(Map.of(productId, 3), sagaId);

        //when
        int expiredCount = inventoryFacade.releaseExpiredReservations(
                Instant.now().plusSeconds(3600).getEpochSecond(), 1000);

        //then
        assertThat(expiredCount).isGreaterThanOrEqualTo(1);
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("0");
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();
        assertThat(redisTemplate.opsForZSet().score(reservationExpiryKey, sagaId.toString())).isNull();
    }

    @DisplayName("예약 유효 시간이 지나지 않았으면 만료 해제 대상이 아니다.")
    @Test
    void shouldNotReleaseReservation_whenReservationNotExpired() {
        //given
        inventoryFacade.reserve(Map.of(productId, 3), sagaId);

        //when
        inventoryFacade.releaseExpiredReservations(Instant.now().minusSeconds(3600).getEpochSecond(), 1000);

        //then
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("3");
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isTrue();
        assertThat(redisTemplate.opsForZSet().score(reservationExpiryKey, sagaId.toString())).isNotNull();
    }

    @DisplayName("예약을 두 번 해제해도 다른 saga의 예약 수량은 줄지 않는다.")
    @Test
    void shouldReleaseOnlyOnce_whenCancelReservationIsCalledTwice() {
        //given
        UUID otherSagaId = UUID.randomUUID();
        inventoryFacade.reserve(Map.of(productId, 2), sagaId);
        inventoryFacade.reserve(Map.of(productId, 3), otherSagaId);

        //when
        inventoryFacade.cancelReservation(sagaId);
        inventoryFacade.cancelReservation(sagaId);

        //then
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("3");

        inventoryFacade.cancelReservation(otherSagaId);
    }

    @DisplayName("예약이 이미 해제된 뒤 확정을 요청하면 예외가 발생하고 Redis와 DB 재고는 차감되지 않는다.")
    @Test
    void shouldThrowExceptionAndNotDecreaseStock_whenConfirmAfterReservationReleased() {
        //given
        inventoryFacade.reserve(Map.of(productId, 2), sagaId);
        inventoryFacade.cancelReservation(sagaId);

        //when, then
        assertThatThrownBy(() -> inventoryFacade.confirm(sagaId, orderId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("확정할 재고 예약 내역이 존재하지 않습니다.");

        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("10");
        assertThat(productRepository.findById(productId).orElseThrow().getQuantity()).isEqualTo(10);
    }

    @DisplayName("확정된 예약에 해제를 요청해도 예약 수량이 다시 줄지 않는다.")
    @Test
    void shouldNotReleaseAgain_whenCancelReservationAfterConfirm() {
        //given
        UUID otherSagaId = UUID.randomUUID();
        inventoryFacade.reserve(Map.of(productId, 2), sagaId);
        inventoryFacade.reserve(Map.of(productId, 3), otherSagaId);
        inventoryFacade.confirm(sagaId, orderId);

        //when
        inventoryFacade.cancelReservation(sagaId);

        //then
        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("8");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("3");
        assertThat(productRepository.findById(productId).orElseThrow().getQuantity()).isEqualTo(8);

        inventoryFacade.cancelReservation(otherSagaId);
    }

    @DisplayName("같은 상품이 중복으로 들어온 주문을 예약 후 해제하면 예약 수량이 0으로 돌아온다.")
    @Test
    void shouldReleaseMergedQuantity_whenDuplicateProductIsReservedAndCancelled() {
        //given
        RestaurantValidationApplicationRequest request = RestaurantValidationApplicationRequest.builder()
                .sagaId(sagaId)
                .items(List.of(
                        Item.builder().productId(productId).quantity(2).price(BigDecimal.valueOf(1000)).build(),
                        Item.builder().productId(productId).quantity(3).price(BigDecimal.valueOf(1000)).build()))
                .totalPrice(BigDecimal.valueOf(5000))
                .build();

        inventoryFacade.reserve(request.toReservationQuantities(), sagaId);
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("5");
        assertThat(redisTemplate.opsForHash().get(historyKey + sagaId, productId.toString())).isEqualTo("5");

        //when
        inventoryFacade.cancelReservation(sagaId);

        //then
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("0");
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();
    }

}
