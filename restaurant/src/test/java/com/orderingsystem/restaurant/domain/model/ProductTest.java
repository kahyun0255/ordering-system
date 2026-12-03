package com.orderingsystem.restaurant.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProductTest {

    @DisplayName("재고가 충분하면 요청한 수량만큼 재고를 차감한다.")
    @Test
    void shouldDecreaseStock_whenStockIsEnough() {
        //given
        Product product = Product.create("상품1", true, BigDecimal.valueOf(1000), 5);

        //when
        product.decreaseStock(5);

        //then
        assertThat(product.getQuantity()).isZero();
    }

    @DisplayName("현재 재고보다 많이 차감하면 예외가 발생하고 재고는 그대로 남는다.")
    @Test
    void shouldThrowException_whenDecreasingMoreThanStock() {
        //given
        Product product = Product.create("상품1", true, BigDecimal.valueOf(1000), 5);

        //when, then
        assertThatThrownBy(() -> product.decreaseStock(6))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("상품 재고가 부족합니다.");
        assertThat(product.getQuantity()).isEqualTo(5);
    }

    @DisplayName("차감할 수량이 0 이하이면 예외가 발생한다.")
    @Test
    void shouldThrowException_whenDecreaseQuantityIsNotPositive() {
        //given
        Product product = Product.create("상품1", true, BigDecimal.valueOf(1000), 5);

        //when, then
        assertThatThrownBy(() -> product.decreaseStock(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("차감할 재고 수량은 0보다 커야합니다.");
    }

}
