package com.orderingsystem.restaurant.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.orderingsystem.restaurant.infra.redis.RedisStockRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
public class RestaurantStockConcurrencyTest {

    @Autowired
    private InventoryFacade inventoryFacade;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private RedisStockRepository redisStockRepository;

    @Value("${key.stock}")
    private String stockKey;

    @Value("${key.reserved}")
    private String reserveKey;

    @Value("${key.history}")
    private String historyKey;

    private final UUID productId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        redisTemplate.delete(reserveKey + productId);
    }

    @DisplayName("여러 스레드가 동시에 같은 상품 재고를 예약해도 일관성 있게 처리된다.")
    @Test
    void concurrentReserveTest() throws InterruptedException {
        //given
        int treadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(treadCount);
        CountDownLatch latch = new CountDownLatch(treadCount);

        redisTemplate.opsForValue().set(stockKey + productId, "100");

        //when
        for (int i = 0; i < treadCount; i++) {
            executor.submit(() -> {
                try {
                    inventoryFacade.reserve(Map.of(productId, 3), UUID.randomUUID());
                } catch (Exception e) {

                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        //then
        String totalStock = redisTemplate.opsForValue().get(stockKey + productId);
        String reserved = redisTemplate.opsForValue().get(reserveKey + productId);

        assertThat(totalStock).isEqualTo("100");
        assertThat(reserved).isEqualTo("30");
    }

    @DisplayName("여러 스레드가 동시에 같은 상품을 판매해도 일관성 있게 처리된다.")
    @Test
    void concurrentConfirmTest() throws InterruptedException {
        //given
        int treadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(treadCount);
        CountDownLatch latch = new CountDownLatch(treadCount);

        redisTemplate.opsForValue().set(stockKey + productId, "100");

        //when
        for (int i = 0; i < treadCount; i++) {
            executor.submit(() -> {
                UUID sagaId = UUID.randomUUID();
                UUID orderId = UUID.randomUUID();
                try {
                    inventoryFacade.reserve(Map.of(productId, 3), sagaId);
                    inventoryFacade.confirm(sagaId, orderId);
                } catch (Exception e) {

                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        //then
        String totalStock = redisTemplate.opsForValue().get(stockKey + productId);
        String reserved = redisTemplate.opsForValue().get(reserveKey + productId);

        assertThat(totalStock).isEqualTo("70");
        assertThat(reserved).isEqualTo("0");
    }

    @DisplayName("여러 saga가 동시에 여러 상품을 예약해도 한 상품이 부족하면 다른 상품 예약도 남지 않는다.")
    @Test
    void shouldReserveOnlyAsScarceProductAllows_whenSagasReserveMultipleProductConcurrently()
            throws InterruptedException {
        //given
        UUID scarceProductId = UUID.randomUUID();
        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger();

        redisTemplate.opsForValue().set(stockKey + productId, "100");
        redisTemplate.opsForValue().set(stockKey + scarceProductId, "5");

        //when
        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    inventoryFacade.reserve(Map.of(productId, 3, scarceProductId, 1), UUID.randomUUID());
                    successCount.incrementAndGet();
                } catch (Exception e) {

                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        //then
        assertThat(successCount.get()).isEqualTo(5);
        assertThat(redisTemplate.opsForValue().get(reserveKey + scarceProductId)).isEqualTo("5");
        assertThat(redisTemplate.opsForValue().get(reserveKey + productId)).isEqualTo("15");

        redisTemplate.delete(List.of(stockKey + scarceProductId, reserveKey + scarceProductId));
    }

    @DisplayName("같은 예약에 확정과 해제가 동시에 들어와도 둘 중 하나만 적용된다.")
    @Test
    void shouldApplyOnlyOneOfConfirmAndCancel_whenCalledConcurrentlyWithSameHistory()
            throws InterruptedException {
        //given
        UUID raceProductId = UUID.randomUUID();
        UUID otherSagaId = UUID.randomUUID();
        int sagaCount = 20;
        ExecutorService executor = Executors.newFixedThreadPool(2);
        AtomicInteger confirmedCount = new AtomicInteger();

        redisTemplate.opsForValue().set(stockKey + raceProductId, "100");
        redisStockRepository.reserve(Map.of(raceProductId, 10), otherSagaId);

        //when
        for (int i = 0; i < sagaCount; i++) {
            UUID sagaId = UUID.randomUUID();
            redisStockRepository.reserve(Map.of(raceProductId, 2), sagaId);
            Map<Object, Object> history = redisStockRepository.getHistory(sagaId);

            CountDownLatch start = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(2);

            executor.submit(() -> {
                try {
                    start.await();
                    if (redisStockRepository.confirm(history, sagaId, orderId)) {
                        confirmedCount.incrementAndGet();
                    }
                } catch (Exception e) {

                } finally {
                    done.countDown();
                }
            });
            executor.submit(() -> {
                try {
                    start.await();
                    redisStockRepository.cancelReservation(history, sagaId);
                } catch (Exception e) {

                } finally {
                    done.countDown();
                }
            });

            start.countDown();
            done.await();
        }

        executor.shutdown();

        //then
        assertThat(redisTemplate.opsForValue().get(reserveKey + raceProductId)).isEqualTo("10");
        assertThat(redisTemplate.opsForValue().get(stockKey + raceProductId))
                .isEqualTo(String.valueOf(100 - 2 * confirmedCount.get()));

        redisStockRepository.cancelReservation(redisStockRepository.getHistory(otherSagaId), otherSagaId);
        redisTemplate.delete(List.of(stockKey + raceProductId, reserveKey + raceProductId));
    }

    @DisplayName("같은 예약을 여러 스레드가 동시에 해제해도 예약 수량은 한 번만 줄어든다.")
    @Test
    void shouldReleaseOnlyOnce_whenSameReservationIsCancelledConcurrently() throws InterruptedException {
        //given
        UUID raceProductId = UUID.randomUUID();
        UUID otherSagaId = UUID.randomUUID();
        int sagaCount = 20;
        int threadCount = 2;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        redisTemplate.opsForValue().set(stockKey + raceProductId, "100");
        redisStockRepository.reserve(Map.of(raceProductId, 10), otherSagaId);

        //when
        for (int i = 0; i < sagaCount; i++) {
            UUID sagaId = UUID.randomUUID();
            inventoryFacade.reserve(Map.of(raceProductId, 2), sagaId);

            CountDownLatch start = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(threadCount);

            for (int t = 0; t < threadCount; t++) {
                executor.submit(() -> {
                    try {
                        start.await();
                        inventoryFacade.cancelReservation(sagaId);
                    } catch (Exception e) {

                    } finally {
                        done.countDown();
                    }
                });
            }

            start.countDown();
            done.await();
        }

        executor.shutdown();

        //then
        assertThat(redisTemplate.opsForValue().get(reserveKey + raceProductId)).isEqualTo("10");
        assertThat(redisTemplate.opsForValue().get(stockKey + raceProductId)).isEqualTo("100");

        redisStockRepository.cancelReservation(redisStockRepository.getHistory(otherSagaId), otherSagaId);
        redisTemplate.delete(List.of(stockKey + raceProductId, reserveKey + raceProductId));
    }

}
