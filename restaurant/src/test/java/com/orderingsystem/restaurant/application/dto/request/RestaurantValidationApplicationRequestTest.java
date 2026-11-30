package com.orderingsystem.restaurant.application.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.orderingsystem.restaurant.application.dto.request.RestaurantValidationApplicationRequest.Item;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RestaurantValidationApplicationRequestTest {

    @DisplayName("같은 상품이 여러 번 들어오면 수량을 합친 예약 수량을 반환한다.")
    @Test
    void shouldMergeQuantities_whenSameProductIsRequestedTwice() {
        //given
        UUID productId = UUID.randomUUID();
        UUID productId2 = UUID.randomUUID();
        RestaurantValidationApplicationRequest request = RestaurantValidationApplicationRequest.builder()
                .sagaId(UUID.randomUUID())
                .items(List.of(
                        Item.builder().productId(productId).quantity(2).price(BigDecimal.TEN).build(),
                        Item.builder().productId(productId2).quantity(1).price(BigDecimal.TEN).build(),
                        Item.builder().productId(productId).quantity(3).price(BigDecimal.TEN).build()))
                .totalPrice(new BigDecimal("60"))
                .build();

        //when
        Map<UUID, Integer> quantities = request.toReservationQuantities();

        //then
        assertThat(quantities).containsExactlyInAnyOrderEntriesOf(Map.of(productId, 5, productId2, 1));
    }

    @DisplayName("상품이 처음 나온 순서대로 예약 수량을 반환한다.")
    @Test
    void shouldKeepFirstAppearanceOrder_whenItemsAreMerged() {
        //given
        UUID productId = UUID.randomUUID();
        UUID productId2 = UUID.randomUUID();
        RestaurantValidationApplicationRequest request = RestaurantValidationApplicationRequest.builder()
                .sagaId(UUID.randomUUID())
                .items(List.of(
                        Item.builder().productId(productId2).quantity(1).price(BigDecimal.TEN).build(),
                        Item.builder().productId(productId).quantity(2).price(BigDecimal.TEN).build(),
                        Item.builder().productId(productId2).quantity(4).price(BigDecimal.TEN).build()))
                .totalPrice(new BigDecimal("70"))
                .build();

        //when
        Map<UUID, Integer> quantities = request.toReservationQuantities();

        //then
        assertThat(quantities.keySet()).containsExactly(productId2, productId);
    }

}
