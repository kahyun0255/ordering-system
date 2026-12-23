package com.orderingsystem.persistence;

import java.sql.SQLException;
import org.springframework.dao.DuplicateKeyException;

/**
 * 예외가 유니크 제약 위반(중복 키) 때문인지 판별한다.
 * 리스너는 유니크 제약 위반을 "이미 처리된 메시지"로 보고 건너뛴다.
 */
public final class DuplicateKeyExceptions {

    private DuplicateKeyExceptions() {
    }

    public static boolean isDuplicateKey(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof DuplicateKeyException) {
                return true;
            }
            if (current instanceof SQLException sqlException && isUniqueViolation(sqlException)) {
                return true;
            }
            if (current.getCause() == current) {
                return false;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean isUniqueViolation(SQLException sqlException) {
        String sqlState = sqlException.getSQLState();

        boolean mySqlDuplicateEntry = SqlStates.INTEGRITY_CONSTRAINT_VIOLATION.equals(sqlState)
                && sqlException.getErrorCode() == MySqlErrorCodes.DUPLICATE_ENTRY;

        return mySqlDuplicateEntry || SqlStates.UNIQUE_VIOLATION.equals(sqlState);
    }

}
