package com.orderingsystem.payment.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.common.domain.status.PaymentStatus;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class PaymentTest {

    @Test
    @DisplayName("결제 상태가 COMPLETED이면 취소할 수 있다")
    void shouldReturnTrue_whenPaymentStatusIsCompleted() {
        //given
        Payment payment = paymentOf(PaymentStatus.COMPLETED);

        //when
        boolean cancellable = payment.isCancellable();

        // then
        assertThat(cancellable).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"FAILED", "CANCELLED", "REFUNDED"})
    @DisplayName("결제 상태가 COMPLETED가 아니면 취소할 수 없다")
    void shouldReturnFalse_whenPaymentStatusIsNotCompleted(PaymentStatus paymentStatus) {
        //given
        Payment payment = paymentOf(paymentStatus);

        //when
        boolean cancellable = payment.isCancellable();

        //then
        assertThat(cancellable).isFalse();
    }

    @Test
    @DisplayName("결제 금액이 0원이면 검증 실패 메시지를 추가하지 않는다")
    void shouldNotAddFailureMessage_whenPriceIsZero() {
        //given
        Payment payment = paymentOf(new Money(new BigDecimal("0.00")));
        List<String> failureMessages = new ArrayList<>();

        //when
        payment.validatePayment(failureMessages);

        //then
        assertThat(failureMessages).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "-25.00"})
    @DisplayName("결제 금액이 0원보다 작으면 검증 실패 메시지를 추가한다")
    void shouldAddFailureMessage_whenPriceIsNegative(String price) {
        //given
        Payment payment = paymentOf(new Money(new BigDecimal(price)));
        List<String> failureMessages = new ArrayList<>();

        //when
        payment.validatePayment(failureMessages);

        //then
        assertThat(failureMessages).containsExactly("총 가격은 0 이상이어야 합니다.");
    }

    @Test
    @DisplayName("결제 금액이 없으면 검증 실패 메시지를 추가한다")
    void shouldAddFailureMessage_whenPriceIsNull() {
        //given
        Payment payment = paymentOf((Money) null);
        List<String> failureMessages = new ArrayList<>();

        //when
        payment.validatePayment(failureMessages);

        //then
        assertThat(failureMessages).containsExactly("총 가격은 0 이상이어야 합니다.");
    }

    private Payment paymentOf(Money price) {
        return Payment.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .orderId(UUID.randomUUID())
                .price(price)
                .status(PaymentStatus.COMPLETED)
                .build();
    }

    private Payment paymentOf(PaymentStatus paymentStatus) {
        return Payment.builder()
                .id(UUID.randomUUID())
                .customerId(UUID.randomUUID())
                .orderId(UUID.randomUUID())
                .price(new Money(new BigDecimal("25.00")))
                .status(paymentStatus)
                .build();
    }

}
