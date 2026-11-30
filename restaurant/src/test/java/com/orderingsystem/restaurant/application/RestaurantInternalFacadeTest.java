package com.orderingsystem.restaurant.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;

import com.orderingsystem.restaurant.application.dto.request.RestaurantValidationApplicationRequest;
import com.orderingsystem.restaurant.application.dto.request.RestaurantValidationApplicationRequest.Item;
import com.orderingsystem.restaurant.domain.model.Restaurant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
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

    @DisplayName("검증에 성공하면 중복 상품을 합친 수량으로 한 번만 재고를 예약한다.")
    @Test
    void shouldReserveMergedQuantitiesOnce_whenValidationSucceeds() {
        //given
        UUID restaurantId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        Restaurant restaurant = Mockito.mock(Restaurant.class);
        RestaurantValidationApplicationRequest request = requestOf(sagaId, productId);

        given(restaurantAccessValidatorService.findRestaurant(restaurantId)).willReturn(restaurant);

        //when
        restaurantInternalFacade.validateAndReserveStock(restaurantId, request);

        //then
        InOrder inOrder = Mockito.inOrder(restaurantValidationService, inventoryFacade);
        inOrder.verify(restaurantValidationService).validate(restaurant, request);
        inOrder.verify(inventoryFacade).reserve(Map.of(productId, 5), sagaId);
    }

    @DisplayName("검증에 실패하면 재고를 예약하지 않는다.")
    @Test
    void shouldNotReserveStock_whenValidationFails() {
        //given
        UUID restaurantId = UUID.randomUUID();
        Restaurant restaurant = Mockito.mock(Restaurant.class);
        RestaurantValidationApplicationRequest request = requestOf(UUID.randomUUID(), UUID.randomUUID());

        given(restaurantAccessValidatorService.findRestaurant(restaurantId)).willReturn(restaurant);
        willThrow(new IllegalArgumentException("주문을 요청한 상품의 가격과 판매 가격이 일치하지 않습니다."))
                .given(restaurantValidationService).validate(restaurant, request);

        //when, then
        assertThatThrownBy(() -> restaurantInternalFacade.validateAndReserveStock(restaurantId, request))
                .isInstanceOf(IllegalArgumentException.class);

        then(inventoryFacade).should(Mockito.never()).reserve(any(), any());
    }

    private RestaurantValidationApplicationRequest requestOf(UUID sagaId, UUID productId) {
        return RestaurantValidationApplicationRequest.builder()
                .sagaId(sagaId)
                .items(List.of(
                        Item.builder().productId(productId).quantity(2).price(new BigDecimal("10.00")).build(),
                        Item.builder().productId(productId).quantity(3).price(new BigDecimal("10.00")).build()))
                .totalPrice(new BigDecimal("50.00"))
                .build();
    }

}
