package com.orderingsystem.restaurant.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;

import com.orderingsystem.restaurant.application.dto.request.ProductRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InventoryFacadeTest {

    @Mock
    private StockCachePort stockCachePort;

    @Mock
    private InventoryService inventoryService;

    @InjectMocks
    private InventoryFacade inventoryFacade;

    @DisplayName("상품 재고 예약이 정상적으로 위임된다.")
    @Test
    void shouldDelegateReserve_whenReserveIsCalled() {
        //given
        UUID productId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        Map<UUID, Integer> quantities = Map.of(productId, 3);

        //when
        inventoryFacade.reserve(quantities, sagaId);

        //then
        then(stockCachePort).should().reserve(quantities, sagaId);
    }

    @DisplayName("확정 내역도 예약 내역도 없으면 예외를 던져 주문 접수 트랜잭션을 롤백시킨다.")
    @Test
    void shouldThrowException_whenNeitherConfirmedNorHistoryExists() {
        //given
        UUID sagaId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        given(stockCachePort.getConfirmed(orderId)).willReturn(Map.of());
        given(stockCachePort.getHistory(sagaId)).willReturn(Map.of());

        //when, then
        assertThatThrownBy(() -> inventoryFacade.confirm(sagaId, orderId))
                .isInstanceOf(IllegalStateException.class);
        then(inventoryService).should(never()).confirm(any());
        then(stockCachePort).should(never()).confirm(any(), any(), any());
    }

    @DisplayName("만료된 예약이 없으면 0을 반환하고 예약 해제를 호출하지 않는다.")
    @Test
    void shouldReturnZero_whenNoReservationIsExpired() {
        //given
        given(stockCachePort.findExpiredReservations(100L, 10)).willReturn(List.of());

        //when
        int expiredCount = inventoryFacade.releaseExpiredReservations(100L, 10);

        //then
        assertThat(expiredCount).isZero();
        then(stockCachePort).should(never()).getHistory(any());
        then(stockCachePort).should(never()).cancelReservation(any(), any());
    }

    @DisplayName("Redis 확정이 실패(이미 해제된 예약)하면 예외를 던져 먼저 한 DB 차감까지 롤백시킨다.")
    @Test
    void shouldThrowException_whenRedisConfirmReturnsFalse() {
        //given
        UUID sagaId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Map<Object, Object> history = Map.of(UUID.randomUUID().toString(), "2");

        given(stockCachePort.getConfirmed(orderId)).willReturn(Map.of());
        given(stockCachePort.getHistory(sagaId)).willReturn(history);
        given(stockCachePort.confirm(history, sagaId, orderId)).willReturn(false);

        //when, then
        assertThatThrownBy(() -> inventoryFacade.confirm(sagaId, orderId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("이미 확정되었거나 해제된 재고 예약입니다.");
    }

    @DisplayName("예약 내역이 있으면 DB 재고를 먼저 차감하고 Redis 재고를 확정한다.")
    @Test
    void shouldDecreaseDbStockBeforeRedisConfirm_whenReservationExists() {
        //given
        UUID sagaId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Map<Object, Object> history = Map.of(UUID.randomUUID().toString(), "2");

        given(stockCachePort.getConfirmed(orderId)).willReturn(Map.of());
        given(stockCachePort.getHistory(sagaId)).willReturn(history);
        given(stockCachePort.confirm(history, sagaId, orderId)).willReturn(true);

        //when
        inventoryFacade.confirm(sagaId, orderId);

        //then
        InOrder inOrder = inOrder(inventoryService, stockCachePort);
        then(inventoryService).should(inOrder).confirm(history);
        then(stockCachePort).should(inOrder).confirm(history, sagaId, orderId);
    }

    @DisplayName("Redis가 이미 확정된 주문이면 Redis는 건너뛰고 확정 내역으로 DB 재고만 차감한다.")
    @Test
    void shouldDecreaseOnlyDbStock_whenRedisIsAlreadyConfirmed() {
        //given
        UUID sagaId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Map<Object, Object> confirmed = Map.of(UUID.randomUUID().toString(), "2");
        given(stockCachePort.getConfirmed(orderId)).willReturn(confirmed);

        //when
        inventoryFacade.confirm(sagaId, orderId);

        //then
        then(inventoryService).should().confirm(confirmed);
        then(stockCachePort).should(never()).getHistory(any());
        then(stockCachePort).should(never()).confirm(any(), any(), any());
    }

    @DisplayName("history가 비어 있어도 예약 해제를 위임해 만료 목록을 정리한다.")
    @Test
    void shouldDelegateCancelReservation_whenHistoryIsEmpty() {
        //given
        UUID sagaId = UUID.randomUUID();
        given(stockCachePort.getHistory(sagaId)).willReturn(Map.of());

        //when
        inventoryFacade.cancelReservation(sagaId);

        //then
        then(stockCachePort).should().cancelReservation(Map.of(), sagaId);
    }

    @DisplayName("만료된 예약 중 하나의 해제가 실패해도 나머지 예약은 계속 해제한다.")
    @Test
    void shouldContinueReleasing_whenOneExpiredReservationFails() {
        //given
        UUID failedSagaId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();

        given(stockCachePort.findExpiredReservations(100L, 10)).willReturn(List.of(failedSagaId, sagaId));
        given(stockCachePort.getHistory(failedSagaId)).willReturn(Map.of());
        given(stockCachePort.getHistory(sagaId)).willReturn(Map.of());
        willThrow(new IllegalStateException("Redis 오류"))
                .given(stockCachePort).cancelReservation(Map.of(), failedSagaId);

        //when
        int expiredCount = inventoryFacade.releaseExpiredReservations(100L, 10);

        //then
        assertThat(expiredCount).isEqualTo(2);
        then(stockCachePort).should().cancelReservation(Map.of(), sagaId);
    }

    @DisplayName("확정된 재고를 보상할 때 DB 복구를 먼저 하고 Redis 복구를 나중에 한다.")
    @Test
    void shouldRestoreDbBeforeRedis_whenConfirmedStockExists() {
        //given
        ProductRequest productRequest = productRequest();
        Map<Object, Object> confirmed = Map.of(UUID.randomUUID().toString(), "2");
        given(stockCachePort.getConfirmed(productRequest.getOrderId())).willReturn(confirmed);

        //when
        inventoryFacade.cancelByState(productRequest);

        //then
        InOrder inOrder = inOrder(inventoryService, stockCachePort);
        then(inventoryService).should(inOrder).cancel(confirmed, productRequest);
        then(stockCachePort).should(inOrder).restoreConfirmed(confirmed, productRequest.getOrderId());
    }

    @DisplayName("DB 재고 복구가 실패하면 Redis 재고를 복구하지 않아 메시지가 다시 오면 처음부터 다시 복구할 수 있다.")
    @Test
    void shouldNotRestoreRedisStock_whenDbRestoreFails() {
        //given
        ProductRequest productRequest = productRequest();
        Map<Object, Object> confirmed = Map.of(UUID.randomUUID().toString(), "2");
        given(stockCachePort.getConfirmed(productRequest.getOrderId())).willReturn(confirmed);
        willThrow(new IllegalStateException("DB 오류")).given(inventoryService).cancel(confirmed, productRequest);

        //when, then
        assertThatThrownBy(() -> inventoryFacade.cancelByState(productRequest))
                .isInstanceOf(IllegalStateException.class);
        then(stockCachePort).should(never()).restoreConfirmed(any(), any());
    }

    @DisplayName("예약만 된 재고를 보상할 때 DB 처리를 먼저 하고 Redis 예약 해제를 나중에 한다.")
    @Test
    void shouldCancelDbReservationBeforeRedis_whenOnlyReservationExists() {
        //given
        ProductRequest productRequest = productRequest();
        Map<Object, Object> history = Map.of(UUID.randomUUID().toString(), "2");
        given(stockCachePort.getConfirmed(productRequest.getOrderId())).willReturn(Map.of());
        given(stockCachePort.getHistory(productRequest.getSagaId())).willReturn(history);

        //when
        inventoryFacade.cancelByState(productRequest);

        //then
        InOrder inOrder = inOrder(inventoryService, stockCachePort);
        then(inventoryService).should(inOrder).cancelReservation(productRequest);
        then(stockCachePort).should(inOrder).cancelReservation(history, productRequest.getSagaId());
    }

    @DisplayName("Redis 재고 복구가 실패해도 예외를 던지지 않는다.")
    @Test
    void shouldNotThrow_whenRestoreConfirmedCacheFails() {
        //given
        UUID orderId = UUID.randomUUID();
        Map<Object, Object> confirmed = Map.of(UUID.randomUUID().toString(), "2");
        willThrow(new RuntimeException("redis down"))
                .given(stockCachePort).restoreConfirmed(confirmed, orderId);

        //when, then
        assertDoesNotThrow(() -> inventoryFacade.restoreConfirmedCache(confirmed, orderId));
        then(stockCachePort).should().restoreConfirmed(confirmed, orderId);
    }

    @DisplayName("확정 재고 내역이 없으면 빈 맵을 반환한다.")
    @Test
    void shouldReturnEmptyMap_whenConfirmedStockDoesNotExist() {
        //given
        UUID orderId = UUID.randomUUID();
        given(stockCachePort.getConfirmed(orderId)).willReturn(Map.of());

        //when
        Map<Object, Object> result = inventoryFacade.getConfirmed(orderId);

        //then
        assertThat(result).isEmpty();
    }

    private ProductRequest productRequest() {
        return ProductRequest.builder()
                .id(UUID.randomUUID())
                .orderId(UUID.randomUUID())
                .sagaId(UUID.randomUUID())
                .build();
    }

}
