package com.orderingsystem.restaurant.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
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

}
