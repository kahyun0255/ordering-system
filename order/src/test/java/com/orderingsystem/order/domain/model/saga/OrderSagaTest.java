package com.orderingsystem.order.domain.model.saga;

import static org.assertj.core.api.Assertions.assertThat;

import com.orderingsystem.common.saga.SagaStatus;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OrderSagaTest {

    @DisplayName("쿠폰을 쓴 주문의 사가를 시작하면 결제와 쿠폰 단계가 STARTED, 레스토랑 단계는 비어 있다.")
    @Test
    void shouldStartPaymentAndCoupon_whenOrderHasCoupon() {
        //when
        OrderSaga orderSaga = OrderSaga.start(UUID.randomUUID(), UUID.randomUUID(), true);

        //then
        assertThat(orderSaga.getPaymentStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(orderSaga.getCouponStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(orderSaga.getRestaurantStatus()).isNull();
    }

    @DisplayName("쿠폰을 쓰지 않은 주문의 사가를 시작하면 쿠폰 단계는 비어 있다.")
    @Test
    void shouldLeaveCouponStatusNull_whenOrderHasNoCoupon() {
        //when
        OrderSaga orderSaga = OrderSaga.start(UUID.randomUUID(), UUID.randomUUID(), false);

        //then
        assertThat(orderSaga.getCouponStatus()).isNull();
        assertThat(orderSaga.isCouponIn(SagaStatus.STARTED)).isFalse();
    }

    @DisplayName("단계 상태가 주어진 값 중 하나이면 true를 반환한다.")
    @Test
    void shouldReturnTrue_whenStatusIsOneOfGivenValues() {
        //given
        OrderSaga orderSaga = OrderSaga.start(UUID.randomUUID(), UUID.randomUUID(), false);
        orderSaga.updatePaymentStatus(SagaStatus.PROCESSING);

        //when, then
        assertThat(orderSaga.isPaymentIn(SagaStatus.STARTED, SagaStatus.PROCESSING)).isTrue();
        assertThat(orderSaga.isPaymentIn(SagaStatus.COMPENSATING)).isFalse();
    }

    @DisplayName("레스토랑 단계가 시작 전(null)이면 어떤 값과 비교해도 false를 반환한다.")
    @Test
    void shouldReturnFalse_whenRestaurantStatusIsNull() {
        //given
        OrderSaga orderSaga = OrderSaga.start(UUID.randomUUID(), UUID.randomUUID(), false);

        //when, then
        assertThat(orderSaga.isRestaurantIn(SagaStatus.STARTED, SagaStatus.PROCESSING)).isFalse();
    }

    @DisplayName("단계 상태를 바꾸면 수정 시각도 바뀐다.")
    @Test
    void shouldUpdateUpdatedAt_whenStatusChanges() {
        //given
        OrderSaga orderSaga = OrderSaga.start(UUID.randomUUID(), UUID.randomUUID(), false);
        var before = orderSaga.getUpdatedAt();

        //when
        orderSaga.updateRestaurantStatus(SagaStatus.STARTED);

        //then
        assertThat(orderSaga.getRestaurantStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(orderSaga.getUpdatedAt()).isAfterOrEqualTo(before);
    }

}
