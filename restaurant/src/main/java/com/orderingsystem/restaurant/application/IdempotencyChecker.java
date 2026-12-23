package com.orderingsystem.restaurant.application;

import com.orderingsystem.restaurant.domain.model.outbox.MessageType;
import com.orderingsystem.restaurant.domain.repository.outbox.ProcessedMessageRepository;
import java.time.ZonedDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Slf4j
public class IdempotencyChecker {

    private final ProcessedMessageRepository processedMessageRepository;

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean isAlreadyProcessed(UUID messageId, MessageType messageType) {
        if (messageId == null) {
            throw new IllegalArgumentException("메시지 ID가 없어 중복 처리 여부를 확인할 수 없습니다. Message Type : " + messageType);
        }

        int inserted = processedMessageRepository.insertIgnore(messageId, messageType.name(), ZonedDateTime.now());

        if (inserted == 0) {
            log.info("이미 처리된 메시지입니다. Message Type : [{}], Message Id : [{}]", messageType, messageId);
            return true;
        }
        return false;
    }

}
