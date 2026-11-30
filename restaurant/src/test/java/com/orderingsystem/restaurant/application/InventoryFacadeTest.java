package com.orderingsystem.restaurant.application;

import static org.mockito.BDDMockito.then;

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

}
