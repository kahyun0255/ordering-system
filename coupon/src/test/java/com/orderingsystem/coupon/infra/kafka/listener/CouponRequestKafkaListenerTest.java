package com.orderingsystem.coupon.infra.kafka.listener;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.CouponActions;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.coupon.application.CouponRedemptionService;
import com.orderingsystem.coupon.domain.exception.CouponApplicationException;
import com.orderingsystem.coupon.infra.kafka.message.CouponRequestDebeziumMessage;
import com.orderingsystem.coupon.infra.kafka.message.CouponRequestMessage;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;

@ExtendWith(MockitoExtension.class)
class CouponRequestKafkaListenerTest {

    private static final String MESSAGE = "message";
    private static final String PAYLOAD = "payload";

    @Mock
    private CouponRedemptionService couponRedemptionService;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private CouponRequestKafkaListener couponRequestKafkaListener;

    @Test
    @DisplayName("쿠폰 사용 처리 중 낙관적 락 충돌이 나면 예외를 삼키지 않고 CouponApplicationException으로 감싸 던진다")
    void shouldThrowCouponApplicationException_whenOptimisticLockingFailureOccurs() throws Exception {
        //given
        CouponRequestDebeziumMessage debeziumMessage = mock(CouponRequestDebeziumMessage.class);
        CouponRequestDebeziumMessage.Payload after = mock(CouponRequestDebeziumMessage.Payload.class);
        given(objectMapper.readValue(MESSAGE, CouponRequestDebeziumMessage.class)).willReturn(debeziumMessage);
        given(debeziumMessage.getOp()).willReturn(DebeziumOp.CREATE.getValue());
        given(debeziumMessage.getAfter()).willReturn(after);
        given(after.getPayload()).willReturn(PAYLOAD);
        given(after.getId()).willReturn(UUID.randomUUID().toString());
        given(objectMapper.readValue(PAYLOAD, CouponRequestMessage.class)).willReturn(CouponRequestMessage.builder()
                .orderId(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .sagaId(UUID.randomUUID())
                .issuedCouponId(List.of("1"))
                .createdAt(OffsetDateTime.now())
                .failureMessage(List.of())
                .action(CouponActions.USE.name())
                .build());
        willThrow(new OptimisticLockingFailureException("version conflict"))
                .given(couponRedemptionService).redeem(any());

        //when, then
        assertThatThrownBy(() -> couponRequestKafkaListener.receive(MESSAGE, "key", 0, 0L))
                .isInstanceOf(CouponApplicationException.class)
                .hasCauseInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    @DisplayName("쿠폰 요청 Json 파싱에 실패하면 메시지를 버리지 않고 CouponApplicationException으로 감싸 던진다")
    void shouldThrowCouponApplicationException_whenJsonParsingFails() throws Exception {
        //given
        given(objectMapper.readValue(MESSAGE, CouponRequestDebeziumMessage.class))
                .willThrow(new JsonProcessingException("invalid json") {});

        //when, then
        assertThatThrownBy(() -> couponRequestKafkaListener.receive(MESSAGE, "key", 0, 0L))
                .isInstanceOf(CouponApplicationException.class)
                .hasCauseInstanceOf(JsonProcessingException.class);
        then(couponRedemptionService).shouldHaveNoInteractions();
    }

}
