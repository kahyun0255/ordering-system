package com.orderingsystem.persistence;

/**
 * SQL 표준 SQLState 값. SQLException#getSQLState()로 비교한다.
 */
public final class SqlStates {

    // 무결성 제약 위반(클래스 23). MySQL은 유니크·FK·NOT NULL 위반 모두 이 값이라 에러 코드로 구분해야 한다.
    public static final String INTEGRITY_CONSTRAINT_VIOLATION = "23000";

    // 유니크 제약 위반. H2, PostgreSQL이 사용한다.
    public static final String UNIQUE_VIOLATION = "23505";

    private SqlStates() {
    }
}
