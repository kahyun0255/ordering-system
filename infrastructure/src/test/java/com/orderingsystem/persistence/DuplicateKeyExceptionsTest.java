package com.orderingsystem.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;

class DuplicateKeyExceptionsTest {

    @DisplayName("MySQL 중복 키 SQLException(23000, 1062)이 원인이면 유니크 제약 위반으로 판별한다.")
    @Test
    void shouldReturnTrue_whenCauseIsMySqlDuplicateEntry() {
        //given
        RuntimeException exception = new DataIntegrityViolationException("duplicate",
                new SQLException("Duplicate entry", SqlStates.INTEGRITY_CONSTRAINT_VIOLATION,
                        MySqlErrorCodes.DUPLICATE_ENTRY));

        //when
        boolean result = DuplicateKeyExceptions.isDuplicateKey(exception);

        //then
        assertThat(result).isTrue();
    }

    @DisplayName("표준 유니크 위반 SQLState(23505)가 원인이면 유니크 제약 위반으로 판별한다.")
    @Test
    void shouldReturnTrue_whenCauseHasStandardUniqueViolationState() {
        //given
        RuntimeException exception = new DataIntegrityViolationException("duplicate",
                new SQLException("Unique index or primary key violation", SqlStates.UNIQUE_VIOLATION, 23505));

        //when
        boolean result = DuplicateKeyExceptions.isDuplicateKey(exception);

        //then
        assertThat(result).isTrue();
    }

    @DisplayName("Spring DuplicateKeyException이면 유니크 제약 위반으로 판별한다.")
    @Test
    void shouldReturnTrue_whenExceptionIsDuplicateKeyException() {
        //given
        RuntimeException exception = new DuplicateKeyException("duplicate");

        //when
        boolean result = DuplicateKeyExceptions.isDuplicateKey(exception);

        //then
        assertThat(result).isTrue();
    }

    @DisplayName("중복 키 SQLException이 여러 겹 안쪽에 있어도 유니크 제약 위반으로 판별한다.")
    @Test
    void shouldReturnTrue_whenDuplicateEntryIsDeeplyNested() {
        //given
        SQLException sqlException = new SQLException("Duplicate entry", SqlStates.INTEGRITY_CONSTRAINT_VIOLATION,
                MySqlErrorCodes.DUPLICATE_ENTRY);
        RuntimeException exception = new IllegalStateException("wrapper",
                new DataIntegrityViolationException("duplicate", new RuntimeException("jdbc", sqlException)));

        //when
        boolean result = DuplicateKeyExceptions.isDuplicateKey(exception);

        //then
        assertThat(result).isTrue();
    }

    @DisplayName("MySQL의 23000이라도 에러 코드가 1062가 아니면(FK 위반 1452) 유니크 제약 위반이 아니다.")
    @Test
    void shouldReturnFalse_whenMySqlIntegrityViolationIsNotDuplicateEntry() {
        //given
        RuntimeException exception = new DataIntegrityViolationException("fk",
                new SQLException("Cannot add or update a child row", SqlStates.INTEGRITY_CONSTRAINT_VIOLATION, 1452));

        //when
        boolean result = DuplicateKeyExceptions.isDuplicateKey(exception);

        //then
        assertThat(result).isFalse();
    }

    @DisplayName("SQLException이 없는 예외는 유니크 제약 위반이 아니다.")
    @Test
    void shouldReturnFalse_whenNoSqlExceptionInCauseChain() {
        //given
        RuntimeException exception = new OptimisticLockingFailureException("version conflict");

        //when
        boolean result = DuplicateKeyExceptions.isDuplicateKey(exception);

        //then
        assertThat(result).isFalse();
    }

    @DisplayName("null이면 유니크 제약 위반이 아니다.")
    @Test
    void shouldReturnFalse_whenThrowableIsNull() {
        //when
        boolean result = DuplicateKeyExceptions.isDuplicateKey(null);

        //then
        assertThat(result).isFalse();
    }

}
