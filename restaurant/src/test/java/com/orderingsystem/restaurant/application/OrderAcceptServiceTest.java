package com.orderingsystem.restaurant.application;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.common.domain.status.RestaurantOrderStatus;
import com.orderingsystem.restaurant.application.dto.request.ApprovalRequest;
import com.orderingsystem.restaurant.application.dto.request.OrderItemRequest;
import com.orderingsystem.restaurant.application.mapper.RestaurantDataMapper;
import com.orderingsystem.restaurant.application.outbox.order.OrderOutboxHelper;
import com.orderingsystem.restaurant.domain.event.order.orderaccept.OrderAcceptedEvent;
import com.orderingsystem.restaurant.domain.event.order.orderaccept.OrderDeclinedEvent;
import com.orderingsystem.restaurant.domain.model.Restaurant;
import com.orderingsystem.restaurant.domain.model.RestaurantInfoView;
import com.orderingsystem.restaurant.domain.model.RestaurantStatus;
import com.orderingsystem.restaurant.domain.model.outbox.MessageType;
import com.orderingsystem.restaurant.domain.repository.OrderApprovalRepository;
import com.orderingsystem.restaurant.domain.repository.RestaurantRepository;
import com.orderingsystem.restaurant.domain.repository.outbox.ProcessedMessageRepository;
import com.orderingsystem.restaurant.domain.service.RestaurantValidateOrderService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class OrderAcceptServiceTest {

    @Mock
    private ProcessedMessageRepository processedMessageRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private RestaurantRepository restaurantRepository;

    @Spy
    private RestaurantValidateOrderService restaurantValidateOrderService;

    @Mock
    private OrderApprovalRepository orderApprovalRepository;

    @Mock
    private OrderOutboxHelper orderOutboxHelper;

    @Mock
    private RestaurantDataMapper restaurantDataMapper;

    @Mock
    private StockCachePort stockCachePort;

    @InjectMocks
    private OrderAcceptService orderAcceptService;

    private UUID restaurantId;
    private UUID productId;
    private ApprovalRequest approvalRequest;

    @BeforeEach
    void setUp() {
        restaurantId = UUID.randomUUID();
        productId = UUID.randomUUID();
        approvalRequest = ApprovalRequest.builder()
                .id(UUID.randomUUID())
                .sagaId(UUID.randomUUID())
                .orderId(UUID.randomUUID())
                .restaurantId(restaurantId)
                .restaurantOrderStatus(RestaurantOrderStatus.PAID)
                .products(List.of(OrderItemRequest.builder().productId(productId).quantity(2).build()))
                .price(BigDecimal.valueOf(2000))
                .createdAt(Instant.now())
                .build();
    }

    @DisplayName("재고 예약 내역이 있으면 주문을 접수(ACCEPTED)한다.")
    @Test
    void shouldAcceptOrder_whenStockReservationExists() {
        //given
        givenAcceptableOrder();
        given(stockCachePort.getConfirmed(approvalRequest.getOrderId())).willReturn(Map.of());
        given(stockCachePort.getHistory(approvalRequest.getSagaId())).willReturn(Map.of(productId.toString(), "2"));

        //when
        orderAcceptService.accept(approvalRequest);

        //then
        then(applicationEventPublisher).should().publishEvent(any(OrderAcceptedEvent.class));
        then(orderApprovalRepository).should()
                .save(argThat(orderApproval -> orderApproval.getStatus() == OrderApprovalStatus.ACCEPTED));
    }

    @DisplayName("재고 예약이 만료되어 예약 내역도 확정 내역도 없으면 주문 접수를 거절(DECLINED)한다.")
    @Test
    void shouldDeclineOrder_whenStockReservationIsExpired() {
        //given
        givenAcceptableOrder();
        given(stockCachePort.getConfirmed(approvalRequest.getOrderId())).willReturn(Map.of());
        given(stockCachePort.getHistory(approvalRequest.getSagaId())).willReturn(Map.of());

        //when
        orderAcceptService.accept(approvalRequest);

        //then
        then(applicationEventPublisher).should().publishEvent(any(OrderDeclinedEvent.class));
        then(orderApprovalRepository).should()
                .save(argThat(orderApproval -> orderApproval.getStatus() == OrderApprovalStatus.DECLINED));
    }

    @DisplayName("Redis 확정 내역이 남아 있으면(커밋 실패 후 재처리) 예약이 있는 것으로 보고 주문을 접수한다.")
    @Test
    void shouldAcceptOrder_whenConfirmedStockRemainsFromPreviousAttempt() {
        //given
        givenAcceptableOrder();
        given(stockCachePort.getConfirmed(approvalRequest.getOrderId())).willReturn(Map.of(productId.toString(), "2"));

        //when
        orderAcceptService.accept(approvalRequest);

        //then
        then(applicationEventPublisher).should().publishEvent(any(OrderAcceptedEvent.class));
        then(stockCachePort).should(org.mockito.Mockito.never()).getHistory(any());
    }

    private void givenAcceptableOrder() {
        Restaurant restaurant = mock(Restaurant.class);
        RestaurantInfoView restaurantInfoView = mock(RestaurantInfoView.class);

        given(processedMessageRepository.insertIgnore(eq(approvalRequest.getId()),
                eq(MessageType.ORDER_APPROVAL.name()), any(ZonedDateTime.class))).willReturn(1);
        given(restaurantRepository.findById(restaurantId)).willReturn(Optional.of(restaurant));
        given(restaurant.getRestaurantId()).willReturn(restaurantId);
        given(restaurantRepository.findRestaurantInfo(restaurantId, List.of(productId)))
                .willReturn(List.of(restaurantInfoView));
        given(restaurantInfoView.getRestaurantStaus()).willReturn(RestaurantStatus.ACTIVE);
        given(restaurantInfoView.getProductId()).willReturn(productId);
        given(restaurantInfoView.getProductName()).willReturn("상품1");
        given(restaurantInfoView.getProductPrice()).willReturn(new Money(BigDecimal.valueOf(1000)));
        given(restaurantInfoView.getProductAvailable()).willReturn(true);
    }

}
