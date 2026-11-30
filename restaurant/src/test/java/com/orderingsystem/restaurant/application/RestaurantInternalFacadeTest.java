package com.orderingsystem.restaurant.application;

import static org.mockito.BDDMockito.then;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RestaurantInternalFacadeTest {

    @InjectMocks
    private RestaurantInternalFacade restaurantInternalFacade;

    @Mock
    private RestaurantValidationService restaurantValidationService;

    @Mock
    private RestaurantAccessValidatorService restaurantAccessValidatorService;

    @Mock
    private InventoryFacade inventoryFacade;

    @DisplayName("재고 예약 해제 요청은 sagaId로 InventoryFacade에 위임한다.")
    @Test
    void shouldDelegateCancelReservation_whenCancelStockReservationIsCalled() {
        //given
        UUID sagaId = UUID.randomUUID();

        //when
        restaurantInternalFacade.cancelStockReservation(sagaId);

        //then
        then(inventoryFacade).should().cancelReservation(sagaId);
    }

}
