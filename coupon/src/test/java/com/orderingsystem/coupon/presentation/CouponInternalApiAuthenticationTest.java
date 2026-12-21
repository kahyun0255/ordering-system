package com.orderingsystem.coupon.presentation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.orderingsystem.common.security.InternalApiHeaders;
import com.orderingsystem.coupon.application.CouponValidationService;
import com.orderingsystem.coupon.application.dto.response.CouponValidationResponse;
import com.orderingsystem.coupon.presentation.request.CouponValidationRequest;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class CouponInternalApiAuthenticationTest extends ControllerTestSupport {

    @MockitoBean
    private CouponValidationService couponValidationService;

    @Value("${internal-api.secret}")
    private String internalApiSecret;

    @DisplayName("내부 API 키가 일치하면 쿠폰 검증을 실행한다.")
    @Test
    void shouldValidateCoupons_whenInternalApiKeyMatches() throws Exception {
        //given
        given(couponValidationService.validateAndCalculate(any()))
                .willReturn(CouponValidationResponse.builder()
                        .valid(true)
                        .discountAmount(BigDecimal.ZERO)
                        .finalAmount(new BigDecimal("10000"))
                        .build());

        //when, then
        mockMvc.perform(post("/api/internal/coupons/validation")
                        .header(InternalApiHeaders.INTERNAL_API_KEY, internalApiSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validationRequest())))
                .andExpect(status().isOk());

        then(couponValidationService).should().validateAndCalculate(any());
    }

    @DisplayName("내부 API 키 없이 쿠폰 검증을 요청하면 401을 반환하고 검증을 실행하지 않는다.")
    @Test
    void shouldReturn401_whenInternalApiKeyIsMissing() throws Exception {
        //when, then
        mockMvc.perform(post("/api/internal/coupons/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validationRequest())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("내부 API 인증에 실패했습니다."));

        then(couponValidationService).shouldHaveNoInteractions();
    }

    @DisplayName("잘못된 내부 API 키로 쿠폰 검증을 요청하면 401을 반환하고 검증을 실행하지 않는다.")
    @Test
    void shouldReturn401_whenInternalApiKeyIsWrong() throws Exception {
        //when, then
        mockMvc.perform(post("/api/internal/coupons/validation")
                        .header(InternalApiHeaders.INTERNAL_API_KEY, "wrong-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validationRequest())))
                .andExpect(status().isUnauthorized());

        then(couponValidationService).shouldHaveNoInteractions();
    }

    private CouponValidationRequest validationRequest() {
        return CouponValidationRequest.builder()
                .customerId(UUID.randomUUID())
                .couponIds(List.of(1L))
                .totalOrderAmount(new BigDecimal("10000"))
                .sagaId(UUID.randomUUID())
                .build();
    }

}
