package com.orderingsystem.order.domain.repository.saga;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orderingsystem.order.domain.model.saga.OrderSaga;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class OrderSagaRepositoryTest {

    @Autowired
    private OrderSagaRepository orderSagaRepository;

    @Autowired
    private TestEntityManager testEntityManager;

    @DisplayName("주문 ID로 사가를 조회할 수 있다.")
    @Test
    void shouldFindOrderSaga_whenOrderIdMatches() {
        //given
        UUID orderId = UUID.randomUUID();
        OrderSaga saved = orderSagaRepository.saveAndFlush(OrderSaga.start(UUID.randomUUID(), orderId, true));

        //when
        Optional<OrderSaga> found = orderSagaRepository.findByOrderId(orderId);

        //then
        assertThat(found).isPresent();
        assertThat(found.get().getSagaId()).isEqualTo(saved.getSagaId());
    }

    @DisplayName("한 주문에 사가를 두 개 저장하면 unique 제약 위반 예외가 발생한다.")
    @Test
    void shouldThrowDataIntegrityViolationException_whenSavingSecondSagaForSameOrder() {
        //given
        UUID orderId = UUID.randomUUID();
        orderSagaRepository.saveAndFlush(OrderSaga.start(UUID.randomUUID(), orderId, false));

        //when, then
        assertThatThrownBy(() -> orderSagaRepository.saveAndFlush(OrderSaga.start(UUID.randomUUID(), orderId, false)))
                .isInstanceOf(DataIntegrityViolationException.class);

        testEntityManager.clear();
    }

}
