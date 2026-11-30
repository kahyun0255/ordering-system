package com.orderingsystem.restaurant.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InventoryFacadeTest {

    @Mock
    private StockCachePort stockCachePort;

    @Mock
    private InventoryService inventoryService;

    @Mock
    private OrderCancelService orderCancelService;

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

    @DisplayName("예약 내역이 없으면 Redis 확정과 DB 차감을 모두 호출하지 않는다.")
    @Test
    void shouldNotCallConfirm_whenHistoryIsEmpty() {
        //given
        UUID sagaId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        given(stockCachePort.getHistory(sagaId)).willReturn(Map.of());

        //when
        inventoryFacade.confirm(sagaId, orderId);

        //then
        then(stockCachePort).should(never()).confirm(any(), any(), any());
        then(inventoryService).should(never()).confirm(any());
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

    @DisplayName("Redis 확정이 실패(이미 해제된 예약)하면 DB 재고를 차감하지 않는다.")
    @Test
    void shouldNotDecreaseDbStock_whenRedisConfirmReturnsFalse() {
        //given
        UUID sagaId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Map<Object, Object> history = Map.of(UUID.randomUUID().toString(), "2");

        given(stockCachePort.getHistory(sagaId)).willReturn(history);
        given(stockCachePort.confirm(history, sagaId, orderId)).willReturn(false);

        //when
        inventoryFacade.confirm(sagaId, orderId);

        //then
        then(inventoryService).should(never()).confirm(any());
    }

    @DisplayName("Redis 확정이 성공하면 DB 재고를 차감한다.")
    @Test
    void shouldDecreaseDbStock_whenRedisConfirmReturnsTrue() {
        //given
        UUID sagaId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Map<Object, Object> history = Map.of(UUID.randomUUID().toString(), "2");

        given(stockCachePort.getHistory(sagaId)).willReturn(history);
        given(stockCachePort.confirm(history, sagaId, orderId)).willReturn(true);

        //when
        inventoryFacade.confirm(sagaId, orderId);

        //then
        then(inventoryService).should().confirm(history);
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

}
