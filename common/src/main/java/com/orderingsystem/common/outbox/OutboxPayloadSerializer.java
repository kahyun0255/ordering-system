package com.orderingsystem.common.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class OutboxPayloadSerializer {

    private final ObjectMapper objectMapper;

    public String serialize(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            // 직렬화 실패는 코드/설정 문제라 재시도로 해결되지 않으므로 error level
            log.error("Outbox payload 직렬화에 실패했습니다. Payload Type : {}", payload.getClass().getSimpleName(), e);
            throw new OutboxPayloadSerializationException(
                    "Outbox payload 직렬화에 실패했습니다. Payload Type : " + payload.getClass().getSimpleName(), e);
        }
    }

}
