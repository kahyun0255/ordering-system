package com.orderingsystem.restaurant.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.restaurant.application.mapper.RestaurantDataMapper;
import com.orderingsystem.restaurant.application.outbox.order.OrderOutboxHelper;
import com.orderingsystem.restaurant.domain.event.order.orderapproval.OrderApprovedEvent;
import com.orderingsystem.restaurant.domain.event.order.orderapproval.OrderRejectedEvent;
import com.orderingsystem.restaurant.domain.exception.RestaurantDomainException;
import com.orderingsystem.restaurant.domain.exception.RestaurantNotFoundException;
import com.orderingsystem.restaurant.domain.model.OrderApproval;
import com.orderingsystem.restaurant.domain.repository.OrderApprovalRepository;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderApprovalServiceTest {

    @Mock
    private OrderApprovalRepository orderApprovalRepository;

    @Mock
    private OrderOutboxHelper orderOutboxHelper;

    @Mock
    private RestaurantDataMapper restaurantDataMapper;

    @Mock
    private InventoryService inventoryService;

    @InjectMocks
    private OrderApprovalService orderApprovalService;

    @DisplayName("주문이 존재하면 주문을 승인하고, 주문 접수 때의 sagaId로 outbox를 저장한다.")
    @Test
    void shouldSaveOutboxWithOriginalSagaId_whenApprovingOrder() {
        //given
        UUID restaurantId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();

        OrderApproval orderApproval = mock(OrderApproval.class);
        OrderApprovedEvent orderApprovedEvent = mock(OrderApprovedEvent.class);

        given(orderApprovalRepository.findByOrderIdAndRestaurantId(orderId, restaurantId))
                .willReturn(Optional.of(orderApproval));
        given(orderApproval.getSagaId()).willReturn(sagaId);
        given(orderApproval.approval()).willReturn(orderApprovedEvent);
        given(orderApprovedEvent.getOrderApproval()).willReturn(orderApproval);
        given(orderApproval.getStatus()).willReturn(OrderApprovalStatus.APPROVED);

        //when
        orderApprovalService.approval(restaurantId, orderId, ownerId);

        //then
        then(orderApproval).should().approval();
        then(orderOutboxHelper).should()
                .saveOrderOutboxMessage(any(), eq(OrderApprovalStatus.APPROVED), eq(sagaId));
    }

    @DisplayName("주문 승인시 주문이 존재하지 않으면 예외가 발생한다.")
    @Test
    void shouldThrowRestaurantNotFoundException_whenOrderDoesNotExist() {
        //given
        UUID restaurantId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        given(orderApprovalRepository.findByOrderIdAndRestaurantId(orderId, restaurantId))
                .willReturn(Optional.empty());

        //when, then
        assertThatThrownBy(() -> orderApprovalService.approval(restaurantId, orderId, ownerId))
                .isInstanceOf(RestaurantNotFoundException.class)
                .hasMessage("주문 내역을 찾을 수 없습니다.");
    }

    @DisplayName("해당 레스토랑의 주문이 존재하면 주문을 거절하고, 주문 접수 때의 sagaId로 outbox를 저장한다.")
    @Test
    void shouldSaveOutboxWithOriginalSagaId_whenRejectingOrder() {
        //given
        UUID restaurantId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();

        OrderApproval orderApproval = mock(OrderApproval.class);
        OrderRejectedEvent orderRejectedEvent = mock(OrderRejectedEvent.class);

        given(orderApprovalRepository.findByOrderIdAndRestaurantId(orderId, restaurantId))
                .willReturn(Optional.of(orderApproval));
        given(orderApproval.getSagaId()).willReturn(sagaId);
        given(orderApproval.reject()).willReturn(orderRejectedEvent);
        given(orderRejectedEvent.getOrderApproval()).willReturn(orderApproval);
        given(orderApproval.getStatus()).willReturn(OrderApprovalStatus.REJECTED);
        Map<Object, Object> confirmed = Map.of(UUID.randomUUID().toString(), "2");

        //when
        orderApprovalService.reject(restaurantId, orderId, ownerId, confirmed);

        //then
        then(orderApproval).should().reject();
        then(inventoryService).should().restore(confirmed);
        then(orderOutboxHelper).should()
                .saveOrderOutboxMessage(any(), eq(OrderApprovalStatus.REJECTED), eq(sagaId));
    }

    @DisplayName("주문 거절시 주문이 존재하지 않으면 예외가 발생한다.")
    @Test
    void shouldThrowOrderNotFoundException_whenOrderDoesNotExist() {
        //given
        UUID restaurantId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        given(orderApprovalRepository.findByOrderIdAndRestaurantId(orderId, restaurantId))
                .willReturn(Optional.empty());

        //when, then
        assertThatThrownBy(() -> orderApprovalService.reject(restaurantId, orderId, ownerId, Map.of()))
                .isInstanceOf(RestaurantNotFoundException.class)
                .hasMessage("주문 내역을 찾을 수 없습니다.");
    }

    @DisplayName("주문 접수 정보에 sagaId가 없으면 승인하지 않고 예외가 발생한다.")
    @Test
    void shouldThrowRestaurantDomainException_whenApprovingOrderWithoutSagaId() {
        //given
        UUID restaurantId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        OrderApproval orderApproval = mock(OrderApproval.class);
        given(orderApprovalRepository.findByOrderIdAndRestaurantId(orderId, restaurantId))
                .willReturn(Optional.of(orderApproval));
        given(orderApproval.getSagaId()).willReturn(null);

        //when, then
        assertThatThrownBy(() -> orderApprovalService.approval(restaurantId, orderId, ownerId))
                .isInstanceOf(RestaurantDomainException.class)
                .hasMessage("주문 접수 정보에 Saga Id가 없습니다.");

        then(orderApproval).should(never()).approval();
        then(orderOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("주문 접수 정보에 sagaId가 없으면 거절하지 않고 예외가 발생한다.")
    @Test
    void shouldThrowRestaurantDomainException_whenRejectingOrderWithoutSagaId() {
        //given
        UUID restaurantId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        OrderApproval orderApproval = mock(OrderApproval.class);
        given(orderApprovalRepository.findByOrderIdAndRestaurantId(orderId, restaurantId))
                .willReturn(Optional.of(orderApproval));
        given(orderApproval.getSagaId()).willReturn(null);

        //when, then
        assertThatThrownBy(() -> orderApprovalService.reject(restaurantId, orderId, ownerId, Map.of()))
                .isInstanceOf(RestaurantDomainException.class)
                .hasMessage("주문 접수 정보에 Saga Id가 없습니다.");

        then(orderApproval).should(never()).reject();
        then(orderOutboxHelper).shouldHaveNoInteractions();
        then(inventoryService).should(never()).restore(any());
    }

}
