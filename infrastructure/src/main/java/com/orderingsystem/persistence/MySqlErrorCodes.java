package com.orderingsystem.persistence;

/**
 * MySQL 벤더 에러 코드. SQLException#getErrorCode()로 비교한다.
 */
public final class MySqlErrorCodes {

    // ER_DUP_ENTRY: 유니크 인덱스(PK 포함)에 같은 값을 넣으려 함
    public static final int DUPLICATE_ENTRY = 1062;

    private MySqlErrorCodes() {
    }

}
