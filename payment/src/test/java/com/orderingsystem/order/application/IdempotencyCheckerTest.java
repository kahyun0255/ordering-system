package com.orderingsystem.order.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orderingsystem.payment.application.IdempotencyChecker;
import com.orderingsystem.payment.domain.model.outbox.MessageType;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class IdempotencyCheckerTest {

    @Autowired
    private IdempotencyChecker idempotencyChecker;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @DisplayName("처음 받은 메시지면 false를 반환한다.")
    @Test
    void shouldReturnFalse_whenMessageIsFirstReceived() {
        //given
        UUID messageId = UUID.randomUUID();

        //when
        Boolean result = transactionTemplate.execute(status ->
                idempotencyChecker.isAlreadyProcessed(messageId, MessageType.COMPLETE_PAYMENT));

        //then
        assertThat(result).isFalse();
    }

    @DisplayName("같은 메시지 id와 종류로 다시 받으면 true(중복)를 반환한다.")
    @Test
    void shouldReturnTrue_whenSameMessageIsReceivedAgain() {
        //given
        UUID messageId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status ->
                idempotencyChecker.isAlreadyProcessed(messageId, MessageType.COMPLETE_PAYMENT));

        //when
        Boolean result = transactionTemplate.execute(status ->
                idempotencyChecker.isAlreadyProcessed(messageId, MessageType.COMPLETE_PAYMENT));

        //then
        assertThat(result).isTrue();
    }

    @DisplayName("메시지 id가 같아도 종류가 다르면 중복이 아니다.")
    @Test
    void shouldReturnFalse_whenSameMessageIdHasDifferentType() {
        //given
        UUID messageId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status ->
                idempotencyChecker.isAlreadyProcessed(messageId, MessageType.COMPLETE_PAYMENT));

        //when
        Boolean result = transactionTemplate.execute(status ->
                idempotencyChecker.isAlreadyProcessed(messageId, MessageType.CANCEL_PAYMENT));

        //then
        assertThat(result).isFalse();
    }

    @DisplayName("처리 중 트랜잭션이 롤백되면 처리 완료 표시도 취소되어 같은 메시지를 다시 처리할 수 있다.")
    @Test
    void shouldReturnFalseAgain_whenPreviousTransactionRolledBack() {
        //given
        UUID messageId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            idempotencyChecker.isAlreadyProcessed(messageId, MessageType.COMPLETE_PAYMENT);
            status.setRollbackOnly();
        });

        //when
        Boolean result = transactionTemplate.execute(status ->
                idempotencyChecker.isAlreadyProcessed(messageId, MessageType.COMPLETE_PAYMENT));

        //then
        assertThat(result).isFalse();
    }

    @DisplayName("트랜잭션 밖에서 호출하면 예외가 발생한다.")
    @Test
    void shouldThrowIllegalTransactionStateException_whenCalledOutsideTransaction() {
        //when, then
        assertThatThrownBy(() -> idempotencyChecker.isAlreadyProcessed(UUID.randomUUID(),
                MessageType.COMPLETE_PAYMENT))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @DisplayName("메시지 id가 없으면 예외가 발생한다.")
    @Test
    void shouldThrowIllegalArgumentException_whenMessageIdIsNull() {
        //when, then
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status ->
                idempotencyChecker.isAlreadyProcessed(null, MessageType.COMPLETE_PAYMENT)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("메시지 ID가 없어");
    }

}
