package com.orderingsystem.restaurant.infra.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orderingsystem.common.util.RedisTransaction;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class RedisStockRepositoryTest {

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
    private RedisStockRepository redisStockRepository;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private RedisTransaction redisTransaction;

    @Value("${key.stock}")
    private String stockKey;

    @Value("${key.reserved}")
    private String reserveKey;

    @Value("${key.lock}")
    private String lockKey;

    @Value("${key.history}")
    private String historyKey;

    @Value("${key.confirmed}")
    private String confirmedKey;

    @Value("${key.reservation-expiry}")
    private String reservationExpiryKey;

    @Value("${stock.reserve.ttl-second}")
    private long reserveTtl;

    @Value("${stock.reserve.history-ttl-second}")
    private long historyTtl;

    private UUID productId;
    private UUID productId2;
    private UUID sagaId;
    private UUID orderId;

    @BeforeEach
    void setUp() {
        productId = UUID.randomUUID();
        productId2 = UUID.randomUUID();
        sagaId = UUID.randomUUID();
        orderId = UUID.randomUUID();

        ValueOperations<String, String> ops = redisTemplate.opsForValue();
        ops.set(stockKey + productId, "10");
        ops.set(stockKey + productId2, "20");

        redisTemplate.delete(reserveKey + productId);
        redisTemplate.delete(reserveKey + productId2);
    }

    @DisplayName("정상적으로 재고가 예약된다.")
    @Test
    void testReserveSuccess() {
        //when
        redisStockRepository.reserve(Map.of(productId, 3), sagaId);

        //then
        String reserved = redisTemplate.opsForValue().get(reserveKey + productId);
        assertThat(reserved).isEqualTo("3");

        String history = (String) redisTemplate.opsForHash().get(historyKey + sagaId, productId.toString());
        assertThat(history).isEqualTo("3");
    }

    @DisplayName("재고가 부족할 경우 예외가 발생한다.")
    @Test
    void testReserveInsufficientStock() {
        //given
        redisTemplate.opsForValue().set(stockKey + productId, "2");

        //when, then
        assertThatThrownBy(() -> redisStockRepository.reserve(Map.of(productId, 5), sagaId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("재고 부족");
    }

    @DisplayName("락이 걸린 상태에서는 재고 수정 중 예외가 발생한다.")
    @Test
    void testReserveLockConflict() {
        //given
        redisTemplate.opsForValue().set(stockKey + productId, "1");
        redisTemplate.opsForValue().set(reserveKey + productId, "0");

        //when
        redisStockRepository.reserve(Map.of(productId, 1), sagaId);

        //then
        String reserved = redisTemplate.opsForValue().get(reserveKey + productId);
        assertThat(reserved).isEqualTo("1");
    }

    @DisplayName("한개의 상품을 주문 할 경우, 레스토랑 승인에 성공하면 재고 차감, 예약 해제, 히스토리 삭제가 이루어진다.")
    @Test
    void testConfirmSingleSuccess() {
        //given
        redisTemplate.opsForValue().set(stockKey + productId, "10");
        redisTemplate.opsForValue().set(reserveKey + productId, "3");
        redisTemplate.opsForHash().put(historyKey + sagaId, productId.toString(), "3");

        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);

        //when
        redisStockRepository.confirm(history, sagaId, orderId);

        //then
        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("7");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("0");
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();
        Map<Object, Object> confirmed = redisTemplate.opsForHash().entries(confirmedKey + orderId);
        assertThat(confirmed).containsEntry(productId.toString(), "3");
    }

    @DisplayName("여러개의 상품을 주문 할 경우, 레스토랑 승인에 성공하면 각각의 상품에 대해 재고 차감, 예약 해제, 히스토리 삭제가 이루어진다.")
    @Test
    void testConfirmMultipleProducts() {
        //given
        UUID productId1 = UUID.randomUUID();
        UUID productId2 = UUID.randomUUID();

        redisTemplate.opsForValue().set(stockKey + productId1, "10");
        redisTemplate.opsForValue().set(stockKey + productId2, "20");
        redisTemplate.opsForValue().set(reserveKey + productId1, "5");
        redisTemplate.opsForValue().set(reserveKey + productId2, "7");

        redisTemplate.opsForHash().put(historyKey + sagaId, productId1.toString(), "5");
        redisTemplate.opsForHash().put(historyKey + sagaId, productId2.toString(), "7");

        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);

        //when
        redisStockRepository.confirm(history, sagaId, orderId);

        //then
        assertThat(redisTemplate.opsForValue().get(stockKey + productId1)).isEqualTo("5");
        assertThat(redisTemplate.opsForValue().get(stockKey + productId2)).isEqualTo("13");

        assertThat(redisTemplate.opsForValue().get(reserveKey + productId1)).isEqualTo("0");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId2)).isEqualTo("0");

        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();

        Map<Object, Object> confirmed = redisTemplate.opsForHash().entries(confirmedKey + orderId);
        assertThat(confirmed).containsEntry(productId1.toString(), "5");
        assertThat(confirmed).containsEntry(productId2.toString(), "7");
    }

    @DisplayName("히스토리가 비어있을 경우 아무 동작도 하지 않는다.")
    @Test
    void testConfirmEmptyHistory() {
        //given
        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);

        //when
        boolean confirmed = redisStockRepository.confirm(history, sagaId, orderId);

        //then
        assertThat(confirmed).isFalse();
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();
        assertThat(redisTemplate.hasKey(confirmedKey+orderId)).isFalse();
    }

    @DisplayName("재고 키가 존재하지 않으면 예외가 발생한다.")
    @Test
    void testConfirmMissingStockKey() {
        //given
        UUID missingProductId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        redisTemplate.opsForHash().put(historyKey + sagaId, missingProductId.toString(), "2");

        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);

        //when, then
        assertThatThrownBy(() -> redisStockRepository.confirm(history, sagaId, orderId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("재고 데이터가 존재하지 않습니다. [" + missingProductId + "]");
    }

    @DisplayName("Saga Id 기준으로 예약을 취소하면 예약 수량이 감소하고 히스토리가 삭제된다.")
    @Test
    void testCancelReservation() {
        //given
        redisTemplate.opsForValue().set(reserveKey + productId, "3");
        redisTemplate.opsForValue().set(reserveKey + productId2, "10");

        redisTemplate.opsForHash().put(historyKey + sagaId, productId.toString(), "3");
        redisTemplate.opsForHash().put(historyKey + sagaId, productId2.toString(), "5");
        redisTemplate.opsForZSet().add(reservationExpiryKey, sagaId.toString(), 100);

        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);

        //when
        redisStockRepository.cancelReservation(history, sagaId);

        //then
        String reserved1 = redisTemplate.opsForValue().get(reserveKey + productId);
        String reserved2 = redisTemplate.opsForValue().get(reserveKey + productId2);
        assertThat(reserved1).isEqualTo("0");
        assertThat(reserved2).isEqualTo("5");

        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();
        assertThat(redisTemplate.opsForZSet().score(reservationExpiryKey, sagaId.toString())).isNull();
        assertThat(redisTemplate.hasKey(sagaId.toString())).isFalse();
    }

    @DisplayName("재고 업데이트시 Redis에 기존 상품이 존재하지 않으면 새로운 수량이 반영된다.")
    @Test
    void testUpdateStockSuccess() {
        //given
        UUID newProductId = UUID.randomUUID();

        //when
        redisStockRepository.update(newProductId, 10);

        //then
        String updateStock = redisTemplate.opsForValue().get(stockKey + newProductId);
        assertThat(updateStock).isEqualTo("10");
    }

    @DisplayName("재고 업데이트시 Redis에 기존 상품이 존재하면 새로운 수량이 반영된다.")
    @Test
    void testUpdateStockSuccess2() {
        //when
        redisStockRepository.update(productId, 1000000);

        //then
        String updateStock = redisTemplate.opsForValue().get(stockKey + productId);
        assertThat(updateStock).isEqualTo("1000000");
    }

    @DisplayName("업데이트 할 재고가 음수라면 예외가 발생한다.")
    @Test
    void testUpdateNegativeStock() {
        //when, then
        assertThatThrownBy(() -> redisStockRepository.update(productId, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("재고 수량은 음수가 될 수 없습니다.");
    }

    @DisplayName("업데이트 할 productId가 null이라면 예외가 발생한다.")
    @Test
    void testUpdateNullProductId() {
        //when, then
        assertThatThrownBy(() -> redisStockRepository.update(null, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("상품 id는 null이 불가능합니다.");
    }

    @DisplayName("상품 삭제시 Redis 재고 및 예약 키가 모두 삭제된다.")
    @Test
    void testDeleteStockSuccess() {
        //given
        UUID deleteId = UUID.randomUUID();
        redisTemplate.opsForValue().set(stockKey + deleteId, "50");
        redisTemplate.opsForValue().set(reserveKey + deleteId, "50");

        //when
        redisStockRepository.delete(deleteId);

        //then
        Boolean stockExists = redisTemplate.hasKey(stockKey + deleteId);
        Boolean reserveExists = redisTemplate.hasKey(reserveKey + deleteId);

        assertThat(stockExists).isFalse();
        assertThat(reserveExists).isFalse();
    }

    @DisplayName("Redis에 해당 상품 키가 없어도 삭제 시 예외가 발생하지 않는다.")
    @Test
    void testDeleteNonExistingKeys() {
        //given
        UUID unknownId = UUID.randomUUID();

        //when
        redisStockRepository.delete(unknownId);

        //then
        Boolean stockExists = redisTemplate.hasKey(stockKey + unknownId);
        Boolean reserveExists = redisTemplate.hasKey(reserveKey + unknownId);

        assertThat(stockExists).isFalse();
        assertThat(reserveExists).isFalse();
    }

    @DisplayName("예약할 상품이 비어있으면 예외가 발생한다.")
    @Test
    void shouldThrowException_whenQuantitiesIsEmpty() {
        //when, then
        assertThatThrownBy(() -> redisStockRepository.reserve(Map.of(), sagaId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("예약할 상품이 없습니다.");
    }

    @DisplayName("두 번째 상품의 재고 키가 없으면 첫 번째 상품도 예약되지 않는다.")
    @Test
    void shouldNotReserveAnyProduct_whenSecondProductStockKeyIsMissing() {
        //given
        UUID missingProductId = UUID.randomUUID();
        Map<UUID, Integer> quantities = new LinkedHashMap<>();
        quantities.put(productId, 2);
        quantities.put(missingProductId, 1);

        //when, then
        assertThatThrownBy(() -> redisStockRepository.reserve(quantities, sagaId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("재고 키가 존재하지 않습니다.");

        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isNull();
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();
        assertThat(redisTemplate.opsForZSet().score(reservationExpiryKey, sagaId.toString())).isNull();
    }

    @DisplayName("같은 sagaId로 다른 수량이 다시 들어와도 첫 예약을 유지한다.")
    @Test
    void shouldKeepFirstReservation_whenSameSagaIdIsRetriedWithDifferentQuantity() {
        //given
        redisStockRepository.reserve(Map.of(productId, 3), sagaId);

        //when
        redisStockRepository.reserve(Map.of(productId, 5), sagaId);

        //then
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("3");
        assertThat(redisTemplate.opsForHash().get(historyKey + sagaId, productId.toString())).isEqualTo("3");
    }

    @DisplayName("다른 saga의 예약 때문에 한 상품이라도 가용 재고가 부족하면 어떤 상품도 예약하지 않는다.")
    @Test
    void shouldNotReserveAnyProduct_whenOtherSagaReservationLeavesNotEnoughStock() {
        //given
        UUID otherSagaId = UUID.randomUUID();
        redisStockRepository.reserve(Map.of(productId, 8), otherSagaId);

        Map<UUID, Integer> quantities = new LinkedHashMap<>();
        quantities.put(productId2, 1);
        quantities.put(productId, 3);

        //when, then
        assertThatThrownBy(() -> redisStockRepository.reserve(quantities, sagaId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("재고 부족");

        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("8");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId2)).isNull();
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();
    }

    @DisplayName("재고 부족으로 실패한 뒤 재고가 채워지면 같은 sagaId로 다시 예약할 수 있다.")
    @Test
    void shouldReserve_whenRetriedWithSameSagaIdAfterFailedReservation() {
        //given
        redisTemplate.opsForValue().set(stockKey + productId, "2");
        assertThatThrownBy(() -> redisStockRepository.reserve(Map.of(productId, 3), sagaId))
                .isInstanceOf(IllegalStateException.class);

        redisTemplate.opsForValue().set(stockKey + productId, "10");

        //when
        redisStockRepository.reserve(Map.of(productId, 3), sagaId);

        //then
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("3");
        assertThat(redisTemplate.opsForHash().get(historyKey + sagaId, productId.toString())).isEqualTo("3");
    }

    @DisplayName("예약에 성공하면 만료 시각은 지금부터 예약 유효 시간 뒤로 등록되고, history는 그보다 길게 유지되며, 예약 수량 키에는 TTL이 없다.")
    @Test
    void shouldRegisterExpiryAfterReserveTtl_whenReserveSucceeds() {
        //given
        long before = Instant.now().getEpochSecond();

        //when
        redisStockRepository.reserve(Map.of(productId, 3), sagaId);

        //then
        long after = Instant.now().getEpochSecond();
        Double expireAt = redisTemplate.opsForZSet().score(reservationExpiryKey, sagaId.toString());
        assertThat(expireAt).isBetween((double) (before + reserveTtl), (double) (after + reserveTtl));

        assertThat(redisTemplate.getExpire(historyKey + sagaId))
                .isGreaterThan(reserveTtl)
                .isLessThanOrEqualTo(historyTtl);
        assertThat(redisTemplate.getExpire(reserveKey + productId)).isEqualTo(-1L);
    }

    @DisplayName("같은 sagaId로 다시 예약해도 예약 만료 시각이 연장되지 않는다.")
    @Test
    void shouldNotExtendExpiry_whenSameSagaIdIsReservedAgain() {
        //given
        redisStockRepository.reserve(Map.of(productId, 3), sagaId);
        redisTemplate.opsForZSet().add(reservationExpiryKey, sagaId.toString(), 100);

        //when
        redisStockRepository.reserve(Map.of(productId, 3), sagaId);

        //then
        assertThat(redisTemplate.opsForZSet().score(reservationExpiryKey, sagaId.toString())).isEqualTo(100.0);
    }

    @DisplayName("예약을 확정하면 true를 반환하고 만료 목록에서 제거된다.")
    @Test
    void shouldReturnTrueAndRemoveExpiry_whenConfirmSucceeds() {
        //given
        redisStockRepository.reserve(Map.of(productId, 3), sagaId);
        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);

        //when
        boolean confirmed = redisStockRepository.confirm(history, sagaId, orderId);

        //then
        assertThat(confirmed).isTrue();
        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("7");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("0");
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();
        assertThat(redisTemplate.opsForZSet().score(reservationExpiryKey, sagaId.toString())).isNull();
        assertThat(redisTemplate.opsForHash().get(confirmedKey + orderId, productId.toString())).isEqualTo("3");
    }

    @DisplayName("history를 읽은 뒤 예약이 먼저 해제되면 확정은 false를 반환하고 재고를 차감하지 않는다.")
    @Test
    void shouldReturnFalseAndNotDecreaseStock_whenReservationIsCancelledAfterHistoryIsRead() {
        //given
        redisStockRepository.reserve(Map.of(productId, 2), sagaId);
        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);
        redisStockRepository.cancelReservation(history, sagaId);

        //when
        boolean confirmed = redisStockRepository.confirm(history, sagaId, orderId);

        //then
        assertThat(confirmed).isFalse();
        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("10");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("0");
        assertThat(redisTemplate.hasKey(confirmedKey + orderId)).isFalse();
    }

    @DisplayName("history를 읽은 뒤 예약이 먼저 확정되면 해제는 다른 saga의 예약 수량을 줄이지 않는다.")
    @Test
    void shouldNotDecreaseOtherReservation_whenReservationIsConfirmedAfterHistoryIsRead() {
        //given
        UUID otherSagaId = UUID.randomUUID();
        redisStockRepository.reserve(Map.of(productId, 3), otherSagaId);
        redisStockRepository.reserve(Map.of(productId, 2), sagaId);
        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);
        redisStockRepository.confirm(history, sagaId, orderId);

        //when
        redisStockRepository.cancelReservation(history, sagaId);

        //then
        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("8");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("3");
        assertThat(redisTemplate.opsForZSet().score(reservationExpiryKey, sagaId.toString())).isNull();
        assertThat(redisTemplate.opsForZSet().score(reservationExpiryKey, otherSagaId.toString())).isNotNull();
    }

    @DisplayName("같은 history로 확정을 두 번 요청해도 재고는 한 번만 차감된다.")
    @Test
    void shouldDecreaseStockOnce_whenConfirmIsCalledTwiceWithSameHistory() {
        //given
        redisStockRepository.reserve(Map.of(productId, 2), sagaId);
        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);

        //when
        boolean first = redisStockRepository.confirm(history, sagaId, orderId);
        boolean second = redisStockRepository.confirm(history, sagaId, orderId);

        //then
        assertThat(first).isTrue();
        assertThat(second).isFalse();
        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("8");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("0");
    }

    @DisplayName("두 번째 상품의 예약 수량 키가 없으면 첫 번째 상품도 확정되지 않고 예약이 그대로 남는다.")
    @Test
    void shouldNotConfirmAnyProduct_whenSecondProductReservedKeyIsMissing() {
        //given
        redisTemplate.opsForValue().set(reserveKey + productId, "2");
        redisTemplate.opsForHash().put(historyKey + sagaId, productId.toString(), "2");
        redisTemplate.opsForHash().put(historyKey + sagaId, productId2.toString(), "1");
        redisTemplate.opsForZSet().add(reservationExpiryKey, sagaId.toString(), 100);

        Map<Object, Object> history = new LinkedHashMap<>();
        history.put(productId.toString(), "2");
        history.put(productId2.toString(), "1");

        //when, then
        assertThatThrownBy(() -> redisStockRepository.confirm(history, sagaId, orderId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("재고 데이터가 존재하지 않습니다.");

        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("10");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("2");
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isTrue();
        assertThat(redisTemplate.opsForZSet().score(reservationExpiryKey, sagaId.toString())).isEqualTo(100.0);
        assertThat(redisTemplate.hasKey(confirmedKey + orderId)).isFalse();
    }

    @DisplayName("history가 이미 없으면 예약 해제는 만료 목록에서만 제거하고 예외 없이 끝난다.")
    @Test
    void shouldRemoveExpiryOnly_whenHistoryIsMissing() {
        //given
        redisTemplate.opsForValue().set(reserveKey + productId, "4");
        redisTemplate.opsForZSet().add(reservationExpiryKey, sagaId.toString(), 100);

        //when
        redisStockRepository.cancelReservation(Map.of(), sagaId);

        //then
        assertThat(redisTemplate.opsForZSet().score(reservationExpiryKey, sagaId.toString())).isNull();
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("4");
    }

    @DisplayName("예약 수량 키가 없을 때 해제하면 예약 수량은 음수가 아니라 0이 된다.")
    @Test
    void shouldSetReservedToZero_whenReservedKeyIsMissing() {
        //given
        redisTemplate.opsForHash().put(historyKey + sagaId, productId.toString(), "3");
        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);

        //when
        redisStockRepository.cancelReservation(history, sagaId);

        //then
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("0");
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isFalse();
    }

    @DisplayName("만료 시각이 기준 시각 이하인 sagaId만 만료 시각 순서대로 조회된다.")
    @Test
    void shouldReturnOnlyExpiredSagaIdsInOrder_whenSomeReservationsAreNotExpired() {
        //given
        redisTemplate.delete(reservationExpiryKey);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID notExpired = UUID.randomUUID();
        redisTemplate.opsForZSet().add(reservationExpiryKey, second.toString(), 200);
        redisTemplate.opsForZSet().add(reservationExpiryKey, notExpired.toString(), 300);
        redisTemplate.opsForZSet().add(reservationExpiryKey, first.toString(), 100);

        //when
        List<UUID> expired = redisStockRepository.findExpiredReservations(200, 10);

        //then
        assertThat(expired).containsExactly(first, second);
    }

    @DisplayName("만료된 예약이 limit보다 많으면 limit 개수만 오래된 순서로 조회된다.")
    @Test
    void shouldReturnAtMostLimit_whenExpiredReservationsExceedLimit() {
        //given
        redisTemplate.delete(reservationExpiryKey);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        redisTemplate.opsForZSet().add(reservationExpiryKey, first.toString(), 100);
        redisTemplate.opsForZSet().add(reservationExpiryKey, second.toString(), 200);
        redisTemplate.opsForZSet().add(reservationExpiryKey, third.toString(), 300);

        //when
        List<UUID> expired = redisStockRepository.findExpiredReservations(300, 2);

        //then
        assertThat(expired).containsExactly(first, second);
    }

    @DisplayName("만료된 예약이 없으면 빈 리스트를 반환한다.")
    @Test
    void shouldReturnEmptyList_whenNoReservationIsExpired() {
        //given
        redisTemplate.delete(reservationExpiryKey);
        redisTemplate.opsForZSet().add(reservationExpiryKey, sagaId.toString(), 300);

        //when
        List<UUID> expired = redisStockRepository.findExpiredReservations(299, 10);

        //then
        assertThat(expired).isEmpty();
    }

    @DisplayName("확정 내역이 있으면 재고를 복구하고 확정 내역을 삭제한다.")
    @Test
    void shouldRestoreStockAndDeleteConfirmed_whenConfirmedExists() {
        //given
        redisTemplate.opsForValue().set(stockKey + productId, "7");
        redisTemplate.opsForHash().put(confirmedKey + orderId, productId.toString(), "3");
        Map<Object, Object> confirmed = redisStockRepository.getConfirmed(orderId);

        //when
        redisStockRepository.restoreConfirmed(confirmed, orderId);

        //then
        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("10");
        assertThat(redisTemplate.hasKey(confirmedKey + orderId)).isFalse();
    }

    @DisplayName("같은 주문의 재고 복구가 두 번 호출되어도 재고는 한 번만 복구된다.")
    @Test
    void shouldRestoreStockOnlyOnce_whenRestoreConfirmedIsCalledTwice() {
        //given
        redisTemplate.opsForValue().set(stockKey + productId, "7");
        redisTemplate.opsForHash().put(confirmedKey + orderId, productId.toString(), "3");
        Map<Object, Object> confirmed = redisStockRepository.getConfirmed(orderId);

        //when
        redisStockRepository.restoreConfirmed(confirmed, orderId);
        redisStockRepository.restoreConfirmed(confirmed, orderId);

        //then
        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("10");
    }

    @DisplayName("Redis 재고가 확정할 수량보다 적으면 예외가 발생하고 재고와 예약 내역은 그대로 남는다.")
    @Test
    void shouldThrowException_whenRedisStockIsLessThanConfirmQuantity() {
        //given
        redisTemplate.opsForValue().set(stockKey + productId, "2");
        redisTemplate.opsForValue().set(reserveKey + productId, "3");
        redisTemplate.opsForHash().put(historyKey + sagaId, productId.toString(), "3");
        Map<Object, Object> history = redisStockRepository.getHistory(sagaId);

        //when, then
        assertThatThrownBy(() -> redisStockRepository.confirm(history, sagaId, orderId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("Redis 재고가 확정할 수량보다 적습니다.");
        assertThat(redisTemplate.opsForValue().get(stockKey + productId)).isEqualTo("2");
        assertThat(redisTemplate.hasKey(historyKey + sagaId)).isTrue();
        assertThat(redisTemplate.hasKey(confirmedKey + orderId)).isFalse();
    }

}
