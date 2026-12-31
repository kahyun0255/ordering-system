package com.orderingsystem.restaurant.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.orderingsystem.common.exception.AccessDeniedException;
import com.orderingsystem.restaurant.domain.exception.RestaurantNotFoundException;
import com.orderingsystem.restaurant.domain.model.Restaurant;
import com.orderingsystem.restaurant.domain.model.RestaurantStatus;
import com.orderingsystem.restaurant.domain.repository.RestaurantRepository;
import com.orderingsystem.restaurant.domain.service.RestaurantStatusValidatorService;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderApprovalFacadeTest {

    @Mock
    private OrderApprovalService orderApprovalService;

    @Mock
    private RestaurantRepository restaurantRepository;

    @Mock
    private RestaurantStatusValidatorService restaurantStatusValidatorService;

    @Mock
    private RestaurantAccessValidatorService restaurantAccessValidatorService;

    @Mock
    private InventoryFacade inventoryFacade;

    @InjectMocks
    private OrderApprovalFacade orderApprovalFacade;

    @DisplayName("레스토랑 소유자라면 주문 승인 처리를 위임한다.")
    @Test
    void shouldApproveOrder_whenUserIsRestaurantOwner() {
        //given
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        Restaurant restaurant = Restaurant.builder()
                .restaurantId(restaurantId)
                .name("레스토랑")
                .status(RestaurantStatus.ACTIVE)
                .build();

        given(restaurantRepository.findById(restaurantId)).willReturn(Optional.of(restaurant));
        given(restaurantAccessValidatorService.isRestaurantOwnership(ownerId, restaurantId)).willReturn(true);

        //when
        orderApprovalFacade.approve(orderId, restaurantId, ownerId);

        //then
        verify(orderApprovalService, times(1)).approval(restaurantId, orderId, ownerId);
    }

    @DisplayName("레스토랑 소유자가 아니면 주문 승인 시도시 예외가 발생한다.")
    @Test
    void shouldThrowAccessDeniedException_whenUserIsNotRestaurantOwner() {
        //given
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        given(restaurantAccessValidatorService.isRestaurantOwnership(ownerId, restaurantId)).willReturn(false);

        //when, then
        assertThatThrownBy(() -> orderApprovalFacade.approve(orderId, restaurantId, ownerId))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("해당 레스토랑의 주문을 승인할 권한이 없습니다.");
    }

    @DisplayName("레스토랑이 존재하지 않으면 예외가 발생한다.")
    @Test
    void shouldThrowException_whenRestaurantDoesNotExist() {
        //given
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        //when
        given(restaurantAccessValidatorService.isRestaurantOwnership(ownerId, restaurantId)).willReturn(true);
        given(restaurantRepository.findById(restaurantId)).willReturn(Optional.empty());

        //then
        assertThatThrownBy(() -> orderApprovalFacade.approve(orderId, restaurantId, ownerId))
                .isInstanceOf(RestaurantNotFoundException.class)
                .hasMessage("레스토랑 정보를 찾을 수 없습니다.");
    }

    @DisplayName("레스토랑 소유자가 거절하면 Redis 조회 → 거절과 DB 재고 복구 → Redis 재고 복구 순서로 처리한다.")
    @Test
    void shouldRestoreCacheAfterRejectTransaction_whenUserIsRestaurantOwner() {
        //given
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Map<Object, Object> confirmed = Map.of(UUID.randomUUID().toString(), "2");

        given(restaurantRepository.findById(restaurantId)).willReturn(Optional.of(activeRestaurant(restaurantId)));
        given(restaurantAccessValidatorService.isRestaurantOwnership(ownerId, restaurantId)).willReturn(true);
        given(inventoryFacade.getConfirmed(orderId)).willReturn(confirmed);

        //when
        orderApprovalFacade.reject(orderId, restaurantId, ownerId);

        //then
        InOrder inOrder = inOrder(inventoryFacade, orderApprovalService);
        then(inventoryFacade).should(inOrder).getConfirmed(orderId);
        then(orderApprovalService).should(inOrder).reject(restaurantId, orderId, ownerId, confirmed);
        then(inventoryFacade).should(inOrder).restoreConfirmedCache(confirmed, orderId);
    }

    @DisplayName("거절 트랜잭션이 실패하면 Redis 재고를 복구하지 않는다.")
    @Test
    void shouldNotRestoreCache_whenRejectTransactionFails() {
        //given
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Map<Object, Object> confirmed = Map.of(UUID.randomUUID().toString(), "2");

        given(restaurantRepository.findById(restaurantId)).willReturn(Optional.of(activeRestaurant(restaurantId)));
        given(restaurantAccessValidatorService.isRestaurantOwnership(ownerId, restaurantId)).willReturn(true);
        given(inventoryFacade.getConfirmed(orderId)).willReturn(confirmed);
        willThrow(new IllegalArgumentException("주문을 거절할 수 없는 상태입니다."))
                .given(orderApprovalService).reject(restaurantId, orderId, ownerId, confirmed);

        //when, then
        assertThatThrownBy(() -> orderApprovalFacade.reject(orderId, restaurantId, ownerId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("주문을 거절할 수 없는 상태입니다.");
        then(inventoryFacade).should(never()).restoreConfirmedCache(any(), any());
    }

    private Restaurant activeRestaurant(UUID restaurantId) {
        return Restaurant.builder()
                .restaurantId(restaurantId)
                .name("레스토랑")
                .status(RestaurantStatus.ACTIVE)
                .build();
    }

    @DisplayName("레스토랑 소유자가 아니면 주문 거절 시도시 예외가 발생한다.")
    @Test
    void shouldDenyOrderRejection_whenUserIsNotOwner() {
        //given
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        given(restaurantAccessValidatorService.isRestaurantOwnership(ownerId, restaurantId)).willReturn(false);

        //when, then
        assertThatThrownBy(() -> orderApprovalFacade.reject(orderId, restaurantId, ownerId))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("해당 레스토랑의 주문을 거절할 권한이 없습니다.");
    }

    @DisplayName("레스토랑이 존재하지 않으면 주문 거절시 예외가 발생한다.")
    @Test
    void shouldFailToRejectOrder_whenRestaurantNotFound() {
        //given
        UUID orderId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        //when
        given(restaurantAccessValidatorService.isRestaurantOwnership(ownerId, restaurantId)).willReturn(true);
        given(restaurantRepository.findById(restaurantId)).willReturn(Optional.empty());

        //then
        assertThatThrownBy(() -> orderApprovalFacade.reject(orderId, restaurantId, ownerId))
                .isInstanceOf(RestaurantNotFoundException.class)
                .hasMessage("레스토랑 정보를 찾을 수 없습니다.");
    }

}
