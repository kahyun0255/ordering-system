package com.orderingsystem.restaurant.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.restaurant.application.dto.request.ProductRequest;
import com.orderingsystem.restaurant.application.mapper.RestaurantDataMapper;
import com.orderingsystem.restaurant.application.outbox.order.OrderOutboxHelper;
import com.orderingsystem.restaurant.application.outbox.order.model.OrderEventPayload;
import com.orderingsystem.restaurant.domain.exception.RestaurantNotFoundException;
import com.orderingsystem.restaurant.domain.model.OrderApproval;
import com.orderingsystem.restaurant.domain.model.outbox.MessageType;
import com.orderingsystem.restaurant.domain.repository.OrderApprovalRepository;
import com.orderingsystem.restaurant.domain.repository.outbox.ProcessedMessageRepository;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InventoryServiceCancelTest {

    @Mock
    private OrderApprovalRepository orderApprovalRepository;

    @Mock
    private RestaurantDataMapper restaurantDataMapper;

    @Mock
    private OrderOutboxHelper orderOutboxHelper;

    @Mock
    private ProcessedMessageRepository processedMessageRepository;

    @InjectMocks
    private InventoryService inventoryService;

    private ProductRequest productRequest;

    @BeforeEach
    void setUp() {
        productRequest = ProductRequest.builder()
                .id(UUID.randomUUID())
                .orderId(UUID.randomUUID())
                .sagaId(UUID.randomUUID())
                .build();
    }

    @DisplayName("주문을 취소할 때, 처음 받은 메시지이고 주문 내역이 존재하면 주문 취소와 outbox 저장에 성공한다.")
    @Test
    void shouldCancelOrder_whenOrderExists() {
        //given
        Map<Object, Object> confirmed = new HashMap<>();
        OrderApproval orderApproval = acceptedOrderApproval();
        OrderEventPayload payload = OrderEventPayload.builder().build();

        givenFirstReceivedMessage();
        given(orderApprovalRepository.findByOrderId(productRequest.getOrderId())).willReturn(Optional.of(orderApproval));
        given(restaurantDataMapper.restaurantApprovalEventToOrderEventPayload(any())).willReturn(payload);

        //when
        inventoryService.cancel(confirmed, productRequest);

        //then
        then(orderOutboxHelper).should()
                .saveOrderOutboxMessage(payload, OrderApprovalStatus.CANCELLED, productRequest.getSagaId());
        assertThat(orderApproval.getStatus()).isEqualTo(OrderApprovalStatus.CANCELLED);
    }

    @DisplayName("주문을 취소할 때, 주문 내역이 존재하지 않으면 예외가 발생해 처리 완료 표시도 함께 롤백된다.")
    @Test
    void shouldThrowException_whenOrderDoesNotExist() {
        //given
        Map<Object, Object> confirmed = new HashMap<>();

        givenFirstReceivedMessage();
        given(orderApprovalRepository.findByOrderId(productRequest.getOrderId())).willReturn(Optional.empty());

        //when, then
        assertThatThrownBy(() -> inventoryService.cancel(confirmed, productRequest))
                .isInstanceOf(RestaurantNotFoundException.class)
                .hasMessage("주문 정보를 찾을 수 없습니다.");
    }

    @DisplayName("주문을 취소할 때, 이미 DB 복구가 끝난 메시지이면 재고 복구와 주문 취소를 다시 하지 않는다.")
    @Test
    void shouldSkipDbRestore_whenMessageIsAlreadyProcessed() {
        //given
        given(processedMessageRepository.insertIgnore(eq(productRequest.getId()),
                eq(MessageType.INVENTORY_COMPENSATE.name()), any(ZonedDateTime.class))).willReturn(0);

        //when
        inventoryService.cancel(new HashMap<>(), productRequest);

        //then
        then(orderApprovalRepository).shouldHaveNoInteractions();
        then(orderOutboxHelper).shouldHaveNoInteractions();
    }

    @DisplayName("예약을 취소할 때, 주문 내역이 존재하면 주문이 취소된다.")
    @Test
    void shouldCancelReservation_whenOrderExists() {
        //given
        OrderApproval orderApproval = acceptedOrderApproval();

        givenFirstReceivedMessage();
        given(orderApprovalRepository.findByOrderId(productRequest.getOrderId())).willReturn(Optional.of(orderApproval));

        //when
        inventoryService.cancelReservation(productRequest);

        //then
        assertThat(orderApproval.getStatus()).isEqualTo(OrderApprovalStatus.CANCELLED);
    }

    @DisplayName("예약을 취소할 때, 주문 접수 전이라 주문 내역이 없으면 예외 없이 처리 완료로 표시만 한다.")
    @Test
    void shouldNotThrowException_whenCancellingReservationBeforeOrderIsAccepted() {
        //given
        givenFirstReceivedMessage();
        given(orderApprovalRepository.findByOrderId(productRequest.getOrderId())).willReturn(Optional.empty());

        //when, then
        assertThatCode(() -> inventoryService.cancelReservation(productRequest))
                .doesNotThrowAnyException();
    }

    @DisplayName("예약을 취소할 때, 이미 처리된 메시지이면 주문 상태를 다시 바꾸지 않는다.")
    @Test
    void shouldSkipCancelReservation_whenMessageIsAlreadyProcessed() {
        //given
        given(processedMessageRepository.insertIgnore(eq(productRequest.getId()),
                eq(MessageType.INVENTORY_COMPENSATE.name()), any(ZonedDateTime.class))).willReturn(0);

        //when
        inventoryService.cancelReservation(productRequest);

        //then
        then(orderApprovalRepository).shouldHaveNoInteractions();
    }

    private void givenFirstReceivedMessage() {
        given(processedMessageRepository.insertIgnore(eq(productRequest.getId()),
                eq(MessageType.INVENTORY_COMPENSATE.name()), any(ZonedDateTime.class))).willReturn(1);
    }

    private OrderApproval acceptedOrderApproval() {
        return OrderApproval.builder()
                .id(UUID.randomUUID())
                .orderId(productRequest.getOrderId())
                .restaurantId(UUID.randomUUID())
                .status(OrderApprovalStatus.ACCEPTED)
                .build();
    }

}
