package com.orderingsystem.common.outbox;

public class OutboxPayloadSerializationException extends RuntimeException {

    public OutboxPayloadSerializationException(String message, Throwable cause) {
        super(message, cause);
    }

}
