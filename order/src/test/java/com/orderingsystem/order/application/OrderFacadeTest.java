package com.orderingsystem.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.saga.SagaStatus;
import com.orderingsystem.order.application.dto.request.CreateOrderApplicationRequest;
import com.orderingsystem.order.application.dto.request.OrderAddressApplicationRequest;
import com.orderingsystem.order.application.dto.request.OrderItemApplicationRequest;
import com.orderingsystem.order.application.dto.response.CouponValidationResponse;
import com.orderingsystem.order.application.dto.response.CreateOrderResponse;
import com.orderingsystem.order.application.mapper.OrderDataMapper;
import com.orderingsystem.order.application.port.out.CouponApi;
import com.orderingsystem.order.application.port.out.RestaurantApi;
import com.orderingsystem.order.domain.exception.OrderNotFoundException;
import com.orderingsystem.order.domain.exception.RestaurantServiceException;
import com.orderingsystem.order.domain.model.Customer;
import com.orderingsystem.order.domain.repository.CustomerRepository;
import com.orderingsystem.order.domain.repository.outbox.CouponOutboxRepository;
import com.orderingsystem.order.domain.repository.outbox.PaymentOutboxRepository;
import com.orderingsystem.order.domain.repository.saga.OrderSagaRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class OrderFacadeTest {

    @Autowired
    private OrderFacade orderFacade;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private PaymentOutboxRepository paymentOutboxRepository;

    @Autowired
    private CouponOutboxRepository couponOutboxRepository;

    @Autowired
    private OrderSagaRepository orderSagaRepository;

    @MockitoBean
    private RestaurantApi restaurantApi;

    @MockitoBean
    private CouponApi couponApi;

    @MockitoSpyBean
    private OrderDataMapper orderDataMapper;

    @AfterEach
    void tearDown() {
        customerRepository.deleteAllInBatch();
        paymentOutboxRepository.deleteAllInBatch();
        orderSagaRepository.deleteAllInBatch();
    }

    @BeforeEach
    void before() {
        customerRepository.save(Customer.builder()
                .id(customerId)
                .name("user1")
                .build());
    }

    private final UUID customerId = UUID.randomUUID();
    private final UUID restaurantId = UUID.randomUUID();
    private final UUID productId1 = UUID.randomUUID();
    private final UUID productId2 = UUID.randomUUID();
    private final Money product1Price = new Money(new BigDecimal("25.00"));
    private final Money product2Price = new Money(new BigDecimal("20.00"));

    @DisplayName("주문 물품이 1개이고 쿠폰 검증 및 레스토랑 검증에 성공하면, 주문 생성에 성공한다.")
    @Test
    void createOrder_withOneProduct() {
        //given
        CreateOrderApplicationRequest request = getOneProductCreateOrderApplicationRequest();

        CouponValidationResponse couponValidationResponse = mock(CouponValidationResponse.class);
        given(couponApi.validateCoupons(any(), any())).willReturn(couponValidationResponse);
        given(couponValidationResponse.isValid()).willReturn(true);

        //when
        CreateOrderResponse response = orderFacade.createOrder(request);

        //then
        assertThat(response.getOrderStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(response.getMessage()).isEqualTo("주문이 성공적으로 생성되었습니다.");

        assertThat(paymentOutboxRepository.count()).isEqualTo(1L);
        assertThat(couponOutboxRepository.count()).isEqualTo(1L);

        assertThat(orderSagaRepository.findAll()).singleElement().satisfies(orderSaga -> {
            assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.STARTED);
            assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.STARTED);
            assertThat(orderSaga.getRestaurantStatus()).isNull();
        });
    }

    @DisplayName("주문 물품이 2개이고 쿠폰 검증 및 레스토랑 검증에 성공하면, 주문 생성에 성공한다.")
    @Test
    void createOrder_withTwoProducts() {
        //given
        CreateOrderApplicationRequest request = getTwoProductCreateOrderApplicationRequest();

        CouponValidationResponse couponValidationResponse = mock(CouponValidationResponse.class);
        given(couponApi.validateCoupons(any(), any())).willReturn(couponValidationResponse);
        given(couponValidationResponse.isValid()).willReturn(true);

        //when
        CreateOrderResponse response = orderFacade.createOrder(request);

        //then
        assertThat(response.getOrderStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(response.getMessage()).isEqualTo("주문이 성공적으로 생성되었습니다.");

        assertThat(paymentOutboxRepository.count()).isEqualTo(1L);
        assertThat(couponOutboxRepository.count()).isEqualTo(1L);

        assertThat(orderSagaRepository.findAll()).singleElement().satisfies(orderSaga -> {
            assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.STARTED);
            assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.STARTED);
            assertThat(orderSaga.getRestaurantStatus()).isNull();
        });
    }

    @DisplayName("주문자가 존재하지 않을 경우, 주문 생성에 실패한다.")
    @Test
    void failToCreateOrder_whenCustomerNotFound() {
        //given
        UUID notCustomerId = UUID.randomUUID();

        CreateOrderApplicationRequest request = CreateOrderApplicationRequest.builder()
                .customerId(notCustomerId)
                .restaurantId(restaurantId)
                .address(OrderAddressApplicationRequest.builder()
                        .street("street1")
                        .postalCode("123-78")
                        .city("city1")
                        .build())
                .price(new BigDecimal("100.00"))
                .items(List.of(OrderItemApplicationRequest.builder()
                                .productId(productId1)
                                .quantity(1)
                                .price(new BigDecimal("50.00"))
                                .subTotal(new BigDecimal("50.00"))
                                .build(),
                        OrderItemApplicationRequest.builder()
                                .productId(productId2)
                                .quantity(2)
                                .price(new BigDecimal("25.00"))
                                .subTotal(new BigDecimal("50.00"))
                                .build()))
                .build();

        CouponValidationResponse couponValidationResponse = mock(CouponValidationResponse.class);
        given(couponApi.validateCoupons(any(), any())).willReturn(couponValidationResponse);
        given(couponValidationResponse.isValid()).willReturn(true);

        //when, then
        assertThatThrownBy(() -> orderFacade.createOrder(request))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessage("주문자를 찾을 수 없습니다.");

        assertThat(paymentOutboxRepository.count()).isEqualTo(0L);
        assertThat(couponOutboxRepository.count()).isEqualTo(0L);
    }

    @DisplayName("쿠폰 검증에 실패하면, 주문은 생성하지만 별도 결제 요청이 이뤄지지 않고 주문은 취소처리된다.")
    @Test
    void shouldCancelOrder_whenCouponValidationFailsAfterOrderCreation() {
        //given
        CreateOrderApplicationRequest request = getOneProductCreateOrderApplicationRequest();

        CouponValidationResponse couponValidationResponse = mock(CouponValidationResponse.class);
        given(couponApi.validateCoupons(any(), any())).willReturn(couponValidationResponse);
        given(couponValidationResponse.isValid()).willReturn(false);

        //when
        CreateOrderResponse response = orderFacade.createOrder(request);

        //then
        assertThat(response.getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(response.getMessage()).isEqualTo("주문이 취소되었습니다.");

        assertThat(paymentOutboxRepository.count()).isEqualTo(0L);
        assertThat(couponOutboxRepository.count()).isEqualTo(0L);
    }

    @DisplayName("주문 시 쿠폰을 사용하면 쿠폰 서비스에서 리턴받은 값으로 결제를 요청하고, 쿠폰 사용을 요청한다.")
    @Test
    void shouldRequestPaymentWithReturnedValueFromCouponService_whenUsingCouponDuringOrder() {
        //given
        CreateOrderApplicationRequest request = getOneProductCreateOrderApplicationRequest();

        CouponValidationResponse couponValidationResponse = mock(CouponValidationResponse.class);
        given(couponValidationResponse.getFinalAmount()).willReturn(BigDecimal.valueOf(12));
        given(couponApi.validateCoupons(any(), any())).willReturn(couponValidationResponse);
        given(couponValidationResponse.isValid()).willReturn(true);

        //when
        CreateOrderResponse response = orderFacade.createOrder(request);

        //then
        assertThat(response.getOrderStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(response.getMessage()).isEqualTo("주문이 성공적으로 생성되었습니다.");

        assertThat(paymentOutboxRepository.count()).isEqualTo(1L);
        assertThat(couponOutboxRepository.count()).isEqualTo(1L);

        verify(orderDataMapper, times(1)).orderCreatedToOrderPaymentEventPayload(any(), any(),
                eq(BigDecimal.valueOf(12)));
    }

    @DisplayName("주문자가 없으면 쿠폰 검증과 재고 예약을 호출하지 않고 실패한다.")
    @Test
    void shouldNotCallCouponAndRestaurant_whenCustomerNotFound() {
        //given
        CreateOrderApplicationRequest request = CreateOrderApplicationRequest.builder()
                .customerId(UUID.randomUUID())
                .restaurantId(restaurantId)
                .address(OrderAddressApplicationRequest.builder()
                        .street("street1")
                        .postalCode("123-78")
                        .city("city1")
                        .build())
                .price(product1Price.getAmount())
                .items(List.of(OrderItemApplicationRequest.builder()
                        .productId(productId1)
                        .quantity(1)
                        .price(product1Price.getAmount())
                        .subTotal(product1Price.getAmount())
                        .build()))
                .couponId(List.of(1L))
                .build();

        //when, then
        assertThatThrownBy(() -> orderFacade.createOrder(request))
                .isInstanceOf(OrderNotFoundException.class);

        then(couponApi).shouldHaveNoInteractions();
        then(restaurantApi).shouldHaveNoInteractions();
    }

    @DisplayName("쿠폰이 무효이면 재고를 예약하지 않고 주문을 취소 상태로 저장한다.")
    @Test
    void shouldNotReserveStock_whenCouponIsInvalid() {
        //given
        CreateOrderApplicationRequest request = getOneProductCreateOrderApplicationRequest();

        CouponValidationResponse couponValidationResponse = mock(CouponValidationResponse.class);
        given(couponApi.validateCoupons(any(), any())).willReturn(couponValidationResponse);
        given(couponValidationResponse.isValid()).willReturn(false);

        //when
        CreateOrderResponse response = orderFacade.createOrder(request);

        //then
        assertThat(response.getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        then(restaurantApi).shouldHaveNoInteractions();
    }

    @DisplayName("주문이 도메인 검증에 실패해 취소 상태로 저장되면 같은 sagaId로 재고 예약 해제를 요청한다.")
    @Test
    void shouldCancelStockReservation_whenOrderIsSavedAsCancelled() {
        //given
        CreateOrderApplicationRequest request = noCouponCreateOrderApplicationRequestOf(BigDecimal.ZERO);
        ArgumentCaptor<UUID> reservedSagaId = ArgumentCaptor.forClass(UUID.class);

        //when
        CreateOrderResponse response = orderFacade.createOrder(request);

        //then
        assertThat(response.getOrderStatus()).isEqualTo(OrderStatus.CANCELLED);
        then(restaurantApi).should().validateAndReserveStock(any(), reservedSagaId.capture());
        then(restaurantApi).should().cancelStockReservation(reservedSagaId.getValue());
    }

    @DisplayName("주문 저장 중 예외가 나면 재고 예약 해제를 요청하고 원래 예외를 던진다.")
    @Test
    void shouldCancelStockReservation_whenOrderCreationThrowsException() {
        //given
        CreateOrderApplicationRequest request = noCouponCreateOrderApplicationRequestOf(product1Price.getAmount());
        willThrow(new IllegalStateException("주문 주소 변환 실패"))
                .given(orderDataMapper).orderAddressToStreetAddress(any());

        //when, then
        assertThatThrownBy(() -> orderFacade.createOrder(request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("주문 주소 변환 실패");

        then(restaurantApi).should().cancelStockReservation(any(UUID.class));
    }

    @DisplayName("레스토랑이 5xx로 실패하면 예약이 끝났을 수 있으므로 재고 예약 해제를 요청한다.")
    @Test
    void shouldCancelStockReservation_whenRestaurantFailsWith5xx() {
        //given
        CreateOrderApplicationRequest request = noCouponCreateOrderApplicationRequestOf(product1Price.getAmount());
        willThrow(new RestaurantServiceException("레스토랑 서비스 오류"))
                .given(restaurantApi).validateAndReserveStock(any(), any());

        //when, then
        assertThatThrownBy(() -> orderFacade.createOrder(request))
                .isInstanceOf(RestaurantServiceException.class);

        then(restaurantApi).should().cancelStockReservation(any(UUID.class));
        assertThat(paymentOutboxRepository.count()).isEqualTo(0L);
    }

    @DisplayName("레스토랑이 4xx로 거절하면 예약이 없으므로 재고 예약 해제를 요청하지 않는다.")
    @Test
    void shouldNotCancelStockReservation_whenRestaurantRejectsWith4xx() {
        //given
        CreateOrderApplicationRequest request = noCouponCreateOrderApplicationRequestOf(product1Price.getAmount());
        willThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "재고 부족"))
                .given(restaurantApi).validateAndReserveStock(any(), any());

        //when, then
        assertThatThrownBy(() -> orderFacade.createOrder(request))
                .isInstanceOf(ResponseStatusException.class);

        then(restaurantApi).should(never()).cancelStockReservation(any());
    }

    @DisplayName("재고 예약 해제 요청이 실패해도 원래 예외를 그대로 던진다.")
    @Test
    void shouldThrowOriginalException_whenCancelStockReservationFails() {
        //given
        CreateOrderApplicationRequest request = noCouponCreateOrderApplicationRequestOf(product1Price.getAmount());
        willThrow(new RestaurantServiceException("레스토랑 서비스 오류"))
                .given(restaurantApi).validateAndReserveStock(any(), any());
        willThrow(new IllegalStateException("해제 요청 실패"))
                .given(restaurantApi).cancelStockReservation(any());

        //when, then
        assertThatThrownBy(() -> orderFacade.createOrder(request))
                .isInstanceOf(RestaurantServiceException.class)
                .hasMessage("레스토랑 서비스 오류");
    }

    @DisplayName("주문 생성에 성공하면 재고 예약 해제를 요청하지 않는다.")
    @Test
    void shouldNotCancelStockReservation_whenOrderIsCreated() {
        //given
        CreateOrderApplicationRequest request = noCouponCreateOrderApplicationRequestOf(product1Price.getAmount());

        //when
        CreateOrderResponse response = orderFacade.createOrder(request);

        //then
        assertThat(response.getOrderStatus()).isEqualTo(OrderStatus.PENDING);
        then(restaurantApi).should(never()).cancelStockReservation(any());
    }

    private CreateOrderApplicationRequest noCouponCreateOrderApplicationRequestOf(BigDecimal price) {
        return CreateOrderApplicationRequest.builder()
                .customerId(customerId)
                .restaurantId(restaurantId)
                .address(OrderAddressApplicationRequest.builder()
                        .street("street1")
                        .postalCode("123-78")
                        .city("city1")
                        .build())
                .price(price)
                .items(List.of(OrderItemApplicationRequest.builder()
                        .productId(productId1)
                        .quantity(1)
                        .price(product1Price.getAmount())
                        .subTotal(product1Price.getAmount())
                        .build()))
                .build();
    }

    private CreateOrderApplicationRequest getOneProductCreateOrderApplicationRequest() {
        return CreateOrderApplicationRequest.builder()
                .customerId(customerId)
                .restaurantId(restaurantId)
                .address(OrderAddressApplicationRequest.builder()
                        .street("street1")
                        .postalCode("123-78")
                        .city("city1")
                        .build())
                .price(product1Price.getAmount())
                .items(List.of(OrderItemApplicationRequest.builder()
                        .productId(productId1)
                        .quantity(1)
                        .price(product1Price.getAmount())
                        .subTotal(product1Price.getAmount())
                        .build()))
                .couponId(List.of(1L, 2L))
                .build();
    }

    private CreateOrderApplicationRequest getTwoProductCreateOrderApplicationRequest() {
        return CreateOrderApplicationRequest.builder()
                .customerId(customerId)
                .restaurantId(restaurantId)
                .address(OrderAddressApplicationRequest.builder()
                        .street("street1")
                        .postalCode("123-78")
                        .city("city1")
                        .build())
                .price(product1Price.add(product2Price.multiply(2)).getAmount())
                .items(List.of(OrderItemApplicationRequest.builder()
                                .productId(productId1)
                                .quantity(1)
                                .price(product1Price.getAmount())
                                .subTotal(product1Price.getAmount())
                                .build(),
                        OrderItemApplicationRequest.builder()
                                .productId(productId2)
                                .quantity(2)
                                .price(product2Price.getAmount())
                                .subTotal(product2Price.multiply(2).getAmount())
                                .build()))
                .couponId(List.of(1L, 2L))
                .build();
    }

}
