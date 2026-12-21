package com.orderingsystem.restaurant.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.orderingsystem.common.security.InternalApiHeaders;
import com.orderingsystem.restaurant.application.RestaurantInternalFacade;
import com.orderingsystem.restaurant.domain.exception.RestaurantNotFoundException;
import com.orderingsystem.restaurant.presentation.request.RestaurantValidationRequest;
import com.orderingsystem.restaurant.presentation.request.RestaurantValidationRequest.Item;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class RestaurantInternalControllerTest extends ControllerTestSupport {

    @MockitoBean
    private RestaurantInternalFacade restaurantInternalFacade;

    @Value("${internal-api.secret}")
    private String internalApiSecret;

    @DisplayName("주문 검증에 성공한다.")
    @Test
    void validateOrderSuccessfully() throws Exception {
        //given
        UUID restaurantId = UUID.randomUUID();

        RestaurantValidationRequest request = RestaurantValidationRequest.builder()
                .sagaId(UUID.randomUUID())
                .items(List.of(
                        Item.builder()
                                .productId(UUID.randomUUID())
                                .price(new BigDecimal("10.00"))
                                .quantity(1)
                                .build()
                ))
                .totalPrice(new BigDecimal("10.00"))
                .build();

        doNothing().when(restaurantInternalFacade).validateAndReserveStock(eq(restaurantId), any());

        //when, then
        mockMvc.perform(post("/api/internal/restaurants/{restaurantId}/validate", restaurantId)
                .header(InternalApiHeaders.INTERNAL_API_KEY, internalApiSecret)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)));

        verify(restaurantInternalFacade, times(1))
                .validateAndReserveStock(eq(restaurantId), any());
    }

    @DisplayName("도메인 검증 실패시 400을 반환한다.")
    @Test
    void validate_badRequest() throws Exception {
        //given
        UUID restaurantId = UUID.randomUUID();

        RestaurantValidationRequest request = RestaurantValidationRequest.builder()
                .sagaId(UUID.randomUUID())
                .items(List.of())
                .totalPrice(new BigDecimal("10.00"))
                .build();

        doThrow(new IllegalArgumentException("주문 상품이 비어있습니다."))
                .when(restaurantInternalFacade)
                .validateAndReserveStock(eq(restaurantId), any());

        //when, then
        mockMvc.perform(post("/api/internal/restaurants/{id}/validate", restaurantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(InternalApiHeaders.INTERNAL_API_KEY, internalApiSecret)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("주문 상품이 비어있습니다.")));
    }

    @DisplayName("레스토랑이 존재하지 않으면 404를 반환한다.")
    @Test
    void notFoundRestaurant() throws Exception {
        //given
        UUID restaurantId = UUID.randomUUID();

        RestaurantValidationRequest request = RestaurantValidationRequest.builder()
                .sagaId(UUID.randomUUID())
                .items(List.of())
                .totalPrice(new BigDecimal("10.00"))
                .build();

        doThrow(new RestaurantNotFoundException("레스토랑 정보를 찾을 수 없습니다."))
                .when(restaurantInternalFacade)
                .validateAndReserveStock(eq(restaurantId), any());

        //when, then
        mockMvc.perform(post("/api/internal/restaurants/{id}/validate", restaurantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(InternalApiHeaders.INTERNAL_API_KEY, internalApiSecret)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("레스토랑 정보를 찾을 수 없습니다.")));
    }

    @DisplayName("SagaId로 재고 예약 해제를 요청하면 204를 반환한다.")
    @Test
    void shouldReturn204_whenCancelStockReservationIsRequested() throws Exception {
        //given
        UUID sagaId = UUID.randomUUID();

        //when, then
        mockMvc.perform(delete("/api/internal/restaurants/reservations/" + sagaId)
                .header(InternalApiHeaders.INTERNAL_API_KEY, internalApiSecret));

        then(restaurantInternalFacade).should().cancelStockReservation(sagaId);
    }

    @DisplayName("내부 API 키 없이 재고 예약을 요청하면 401을 반환하고 재고를 예약하지 않는다.")
    @Test
    void shouldReturn401AndNotReserveStock_whenInternalApiKeyIsMissing() throws Exception {
        //given
        UUID restaurantId = UUID.randomUUID();
        RestaurantValidationRequest request = RestaurantValidationRequest.builder()
                .sagaId(UUID.randomUUID())
                .items(List.of(Item.builder()
                        .productId(UUID.randomUUID())
                        .price(new BigDecimal("10.00"))
                        .quantity(1)
                        .build()))
                .totalPrice(new BigDecimal("10.00"))
                .build();

        //when, then
        mockMvc.perform(post("/api/internal/restaurants/{restaurantId}/validate", restaurantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("내부 API 인증에 실패했습니다."));

        then(restaurantInternalFacade).shouldHaveNoInteractions();
    }

    @DisplayName("잘못된 내부 API 키로 재고 예약 해제를 요청하면 401을 반환하고 예약을 해제하지 않는다.")
    @Test
    void shouldReturn401AndNotCancelReservation_whenInternalApiKeyIsWrong() throws Exception {
        //given
        UUID sagaId = UUID.randomUUID();

        //when, then
        mockMvc.perform(delete("/api/internal/restaurants/reservations/" + sagaId)
                        .header(InternalApiHeaders.INTERNAL_API_KEY, "wrong-secret"))
                .andExpect(status().isUnauthorized());

        then(restaurantInternalFacade).shouldHaveNoInteractions();
    }

    @DisplayName("내부 API 인증 필터는 일반 사용자 API에는 적용되지 않는다.")
    @Test
    void shouldNotApplyInternalApiFilter_whenRequestingPublicApi() throws Exception {
        //given
        UUID restaurantId = UUID.randomUUID();

        //when, then
        mockMvc.perform(get("/api/restaurants/{restaurantId}", restaurantId))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(401));
    }

}
