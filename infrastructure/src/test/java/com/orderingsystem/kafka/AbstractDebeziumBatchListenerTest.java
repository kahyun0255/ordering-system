package com.orderingsystem.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.orderingsystem.persistence.MySqlErrorCodes;
import com.orderingsystem.persistence.SqlStates;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.kafka.listener.BatchListenerFailedException;

class AbstractDebeziumBatchListenerTest {

    private static final List<String> KEYS = List.of("k0", "k1", "k2");
    private static final List<Integer> PARTITIONS = List.of(0, 0, 0);
    private static final List<Long> OFFSETS = List.of(10L, 11L, 12L);

    // 메시지별로 던질 예외를 정해 둘 수 있는 테스트용 하위 클래스
    static class TestBatchListener extends AbstractDebeziumBatchListener {

        private final Map<String, Exception> failures = new HashMap<>();
        private final List<String> handledMessages = new ArrayList<>();

        void failOn(String message, Exception exception) {
            failures.put(message, exception);
        }

        @Override
        public void receive(List<String> messages, List<String> keys, List<Integer> partitions, List<Long> offsets) {
            processBatch(messages, keys, partitions, offsets);
        }

        @Override
        protected String messageName() {
            return "TestMessage";
        }

        @Override
        protected void handle(String message) throws JsonProcessingException {
            Exception failure = failures.get(message);
            if (failure instanceof JsonProcessingException jsonProcessingException) {
                throw jsonProcessingException;
            }
            if (failure instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            handledMessages.add(message);
        }
    }

    private TestBatchListener listener;

    @BeforeEach
    void setUp() {
        listener = new TestBatchListener();
    }

    @DisplayName("모든 메시지 처리에 성공하면 예외 없이 순서대로 모두 처리한다.")
    @Test
    void shouldHandleAllMessagesInOrder_whenEveryMessageSucceeds() {
        //when
        listener.receive(List.of("m0", "m1", "m2"), KEYS, PARTITIONS, OFFSETS);

        //then
        assertThat(listener.handledMessages).containsExactly("m0", "m1", "m2");
    }

    @DisplayName("Json 파싱에 실패하면 실패 인덱스와 JsonProcessingException 원인을 담은 BatchListenerFailedException을 던지고 이후 메시지는 처리하지 않는다.")
    @Test
    void shouldThrowBatchListenerFailedExceptionWithJsonCause_whenJsonParsingFails() {
        //given
        listener.failOn("m1", new JsonProcessingException("invalid json") {
        });

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> listener.receive(List.of("m0", "m1", "m2"), KEYS, PARTITIONS, OFFSETS));

        //then
        assertThat(exception.getIndex()).isEqualTo(1);
        assertThat(exception).hasCauseInstanceOf(JsonProcessingException.class);
        assertThat(exception).hasMessageContaining("TestMessage Json 파싱 실패");
        assertThat(listener.handledMessages).containsExactly("m0");
    }

    @DisplayName("유니크 제약 위반이 나면 그 메시지를 건너뛰고 다음 메시지를 처리한다.")
    @Test
    void shouldSkipMessageAndHandleNext_whenDuplicateKeyViolationOccurs() {
        //given
        listener.failOn("m0", new DataIntegrityViolationException("duplicate",
                new SQLException("Duplicate entry", SqlStates.INTEGRITY_CONSTRAINT_VIOLATION,
                        MySqlErrorCodes.DUPLICATE_ENTRY)));

        //when, then
        assertThatCode(() -> listener.receive(List.of("m0", "m1", "m2"), KEYS, PARTITIONS, OFFSETS))
                .doesNotThrowAnyException();
        assertThat(listener.handledMessages).containsExactly("m1", "m2");
    }

    @DisplayName("낙관적 락 재시도가 모두 소진되면 실패 인덱스와 OptimisticLockingFailureException 원인을 담은 BatchListenerFailedException을 던진다.")
    @Test
    void shouldThrowBatchListenerFailedExceptionWithOptimisticLockCause_whenOptimisticLockingFails() {
        //given
        listener.failOn("m2", new OptimisticLockingFailureException("version conflict"));

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> listener.receive(List.of("m0", "m1", "m2"), KEYS, PARTITIONS, OFFSETS));

        //then
        assertThat(exception.getIndex()).isEqualTo(2);
        assertThat(exception).hasCauseInstanceOf(OptimisticLockingFailureException.class);
        assertThat(listener.handledMessages).containsExactly("m0", "m1");
    }

    @DisplayName("유니크 위반이 아닌 DB 예외가 나면 건너뛰지 않고 실패 인덱스를 담은 BatchListenerFailedException을 던진다.")
    @Test
    void shouldThrowBatchListenerFailedException_whenDataAccessExceptionIsNotDuplicateKey() {
        //given
        listener.failOn("m0", new DataIntegrityViolationException("fk",
                new SQLException("Cannot add or update a child row", SqlStates.INTEGRITY_CONSTRAINT_VIOLATION, 1452)));

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> listener.receive(List.of("m0", "m1"), KEYS.subList(0, 2), PARTITIONS.subList(0, 2),
                        OFFSETS.subList(0, 2)));

        //then
        assertThat(exception.getIndex()).isEqualTo(0);
        assertThat(exception).hasCauseInstanceOf(DataIntegrityViolationException.class);
        assertThat(listener.handledMessages).isEmpty();
    }

    @DisplayName("그 밖의 RuntimeException이 나면 실패 인덱스와 원인을 담은 BatchListenerFailedException을 던진다.")
    @Test
    void shouldThrowBatchListenerFailedExceptionWithCause_whenUnexpectedRuntimeExceptionOccurs() {
        //given
        listener.failOn("m1", new IllegalStateException("unexpected"));

        //when
        BatchListenerFailedException exception = catchThrowableOfType(BatchListenerFailedException.class,
                () -> listener.receive(List.of("m0", "m1", "m2"), KEYS, PARTITIONS, OFFSETS));

        //then
        assertThat(exception.getIndex()).isEqualTo(1);
        assertThat(exception).hasCauseInstanceOf(IllegalStateException.class);
        assertThat(exception).hasMessageContaining("TestMessage 처리 실패");
    }

}
