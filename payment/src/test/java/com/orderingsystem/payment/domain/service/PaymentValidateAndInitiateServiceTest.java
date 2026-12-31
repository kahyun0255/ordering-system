package com.orderingsystem.payment.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.domain.status.PaymentOrderStatus;
import com.orderingsystem.common.domain.status.PaymentStatus;
import com.orderingsystem.payment.application.dto.request.PaymentRequest;
import com.orderingsystem.payment.domain.event.PaymentEvent;
import com.orderingsystem.payment.domain.event.PaymentFailedEvent;
import com.orderingsystem.payment.domain.model.CreditHistory;
import com.orderingsystem.payment.domain.model.CreditInfo;
import com.orderingsystem.payment.domain.model.Payment;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentValidateAndInitiateServiceTest {

    @Mock
    private ValidateCreditHistoryService validateCreditHistoryService;

    @InjectMocks
    private PaymentValidateAndInitiateService paymentValidateAndInitiateService;

    @DisplayName("결제 금액이 없으면 크레딧을 계산하지 않고 FAILED 이벤트를 반환한다.")
    @Test
    void shouldReturnFailedEventWithoutCreditCalculation_whenPriceIsNull() {
        //given
        UUID customerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();

        Payment payment = Payment.builder()
                .customerId(customerId)
                .orderId(orderId)
                .price(new Money(null))
                .build();

        Money balance = new Money(new BigDecimal("1000.00"));
        CreditInfo creditInfo = CreditInfo.builder()
                .id(UUID.randomUUID())
                .customerId(customerId)
                .totalCreditAmount(balance)
                .build();

        PaymentRequest paymentRequest = PaymentRequest.builder()
                .id(UUID.randomUUID())
                .sagaId(UUID.randomUUID())
                .orderId(orderId)
                .customerId(customerId)
                .price(null)
                .createdAt(Instant.now())
                .paymentOrderStatus(PaymentOrderStatus.PENDING)
                .build();

        List<CreditHistory> creditHistories = new ArrayList<>();
        List<String> failureMessages = new ArrayList<>();

        //when
        PaymentEvent paymentEvent = paymentValidateAndInitiateService.validateAndInitiate(payment, creditInfo,
                creditHistories, failureMessages, paymentRequest);

        //then
        assertThat(paymentEvent).isInstanceOf(PaymentFailedEvent.class);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getId()).isNotNull();
        assertThat(failureMessages).containsExactly("총 가격은 0 이상이어야 합니다.");
        assertThat(creditHistories).isEmpty();
        assertThat(creditInfo.getTotalCreditAmount()).isEqualTo(balance);
        then(validateCreditHistoryService).should(never()).validateCreditHistory(any(), any(), any());
    }

}
