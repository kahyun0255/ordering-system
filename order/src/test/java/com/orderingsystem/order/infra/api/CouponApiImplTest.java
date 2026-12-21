package com.orderingsystem.order.infra.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.orderingsystem.common.security.InternalApiHeaders;
import com.orderingsystem.order.application.dto.request.ValidationCouponApplicationRequest;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class CouponApiImplTest {

    private static final String INTERNAL_API_SECRET = "test-internal-api-secret";
    private static final String COUPON_ENDPOINT = "/internal/coupons/validation";

    private MockWebServer server;
    private CouponApiImpl couponApi;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        couponApi = new CouponApiImpl(server.url("/").toString(), INTERNAL_API_SECRET);
        ReflectionTestUtils.setField(couponApi, "couponEndpoint", COUPON_ENDPOINT);
    }

    @AfterEach
    void tearDown() throws IOException {
        server.shutdown();
    }

    @DisplayName("쿠폰 검증 요청에 내부 API 인증 헤더를 담아 보낸다.")
    @Test
    void shouldSendInternalApiKeyHeader_whenValidatingCoupons() throws InterruptedException {
        //given
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("{\"valid\":true,\"discountAmount\":0,\"finalAmount\":10000,\"message\":null}"));

        ValidationCouponApplicationRequest request = ValidationCouponApplicationRequest.builder()
                .customerId(UUID.randomUUID())
                .couponIds(List.of(1L))
                .totalOrderAmount(new BigDecimal("10000"))
                .build();

        //when
        couponApi.validateCoupons(request, UUID.randomUUID());

        //then
        RecordedRequest recordedRequest = server.takeRequest(1, TimeUnit.SECONDS);
        assertThat(recordedRequest).isNotNull();
        assertThat(recordedRequest.getPath()).isEqualTo(COUPON_ENDPOINT);
        assertThat(recordedRequest.getHeader(InternalApiHeaders.INTERNAL_API_KEY)).isEqualTo(INTERNAL_API_SECRET);
    }

}
