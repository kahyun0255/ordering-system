package com.orderingsystem.payment.domain.repository;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orderingsystem.common.domain.Money;
import com.orderingsystem.payment.domain.model.CreditEntry;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
class CreditEntryRepositoryTest {

    @Autowired
    private CreditEntryRepository creditEntryRepository;

    @DisplayName("같은 고객 ID로 크레딧 계좌를 두 번 저장하면 unique 제약 위반 예외가 발생한다.")
    @Test
    void shouldThrowDataIntegrityViolationException_whenSavingDuplicateCustomerId() {
        //given
        UUID customerId = UUID.randomUUID();
        creditEntryRepository.saveAndFlush(creditEntryOf(customerId));

        //when, then
        assertThatThrownBy(() -> creditEntryRepository.saveAndFlush(creditEntryOf(customerId)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private CreditEntry creditEntryOf(UUID customerId) {
        return CreditEntry.builder()
                .id(UUID.randomUUID())
                .customerId(customerId)
                .totalCreditAmount(new Money(new BigDecimal("1000.00")))
                .build();
    }

}
