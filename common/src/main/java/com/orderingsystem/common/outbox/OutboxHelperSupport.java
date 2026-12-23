package com.orderingsystem.common.outbox;

import java.time.ZonedDateTime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
public abstract class OutboxHelperSupport<T extends BaseOutbox> {

    private final OutboxRepository<T> outboxRepository;
    private final OutboxPayloadSerializer outboxPayloadSerializer;

    protected OutboxHelperSupport(OutboxRepository<T> outboxRepository,
                                  OutboxPayloadSerializer outboxPayloadSerializer) {
        this.outboxRepository = outboxRepository;
        this.outboxPayloadSerializer = outboxPayloadSerializer;
    }

    public abstract String getOutboxName(); // 로그에 쓰는 이름

    protected abstract boolean isAlreadySaved(T outbox);

    protected abstract String describeKey(T outbox); // 중복일 때 로그에 남길 식별 정보

    @Transactional
    public void save(T outbox) {
        if (isAlreadySaved(outbox)) {
            log.warn("이미 저장된 {}가 존재합니다. Type : {}, {}", getOutboxName(), outbox.getType(), describeKey(outbox));
            return;
        }

        outboxRepository.save(outbox);
        log.info("{} 저장했습니다. Outbox Id : {}, {}", getOutboxName(), outbox.getId(), describeKey(outbox));
    }

    protected String createPayload(Object payload) {
        return outboxPayloadSerializer.serialize(payload);
    }

    @Transactional
    public int deleteOlderThan(ZonedDateTime threshold) {
        return outboxRepository.deleteOrderThan(threshold);
    }

}
