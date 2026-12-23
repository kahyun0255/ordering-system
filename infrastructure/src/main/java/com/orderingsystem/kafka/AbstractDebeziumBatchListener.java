package com.orderingsystem.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.orderingsystem.persistence.DuplicateKeyExceptions;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.kafka.listener.BatchListenerFailedException;

/**
 * Debezium CDC 토픽을 배치로 받는 리스너의 공통 흐름(템플릿 메서드).
 * 하위 클래스는 메시지 한 건의 파싱과 디스패치(handle)와 로그용 이름(messageName)만 구현하고,
 * @KafkaListener를 붙인 receive에서 processBatch를 호출한다.
 *
 * 재처리/DLT 규칙 (KafkaConsumerConfig.kafkaErrorHandler와 함께 동작)
 * 1. Json 파싱 실패: 실패 인덱스로 BatchListenerFailedException을 던진다. 원인이 JsonProcessingException이라 재시도 없이 바로 DLT로 간다.
 * 2. 유니크 제약 위반: 이미 처리된 메시지로 보고 건너뛴 뒤 다음 메시지를 처리한다.
 * 3. 그 밖의 예외(낙관적 락 재시도 소진 포함): 실패 인덱스로 BatchListenerFailedException을 던진다. 1초 간격으로 3번 재시도한 뒤 DLT로 간다.
 * 실패 인덱스 앞의 메시지는 커밋되고, 실패한 메시지부터 다시 받는다.
 */
@Slf4j
public abstract class AbstractDebeziumBatchListener implements KafkaConsumer<String> {

    protected final void processBatch(List<String> messages, List<String> keys, List<Integer> partitions,
                                      List<Long> offsets) {
        log.info("{}개의 {} 메시지를 받았습니다. keys : {}, partitions : {}, offsets : {}",
                messages.size(), messageName(), keys, partitions, offsets);

        for (int index = 0; index < messages.size(); index++) {
            processRecord(messages.get(index), index, offsets.get(index));
        }
    }

    private void processRecord(String message, int index, Long offset) {
        try {
            handle(message);
        } catch (JsonProcessingException e) {
            log.error("{} Json 파싱에 실패했습니다. offset : {}, error : {}", messageName(), offset, e.getMessage());
            throw new BatchListenerFailedException(messageName() + " Json 파싱 실패", e, index);
        } catch (RuntimeException e) {
            if (DuplicateKeyExceptions.isDuplicateKey(e)) {
                // 이미 처리된 메시지를 다시 받은 경우라 재시도하지 않고 건너뜀
                log.warn("유니크 제약 위반 발생. 이미 처리된 {} 메시지로 보고 건너뜁니다. offset : {}", messageName(), offset);
                return;
            }
            if (e instanceof OptimisticLockingFailureException) {
                log.error("{} 처리 중 낙관적 락 재시도를 모두 소진했습니다. offset : {}", messageName(), offset);
            }
            throw new BatchListenerFailedException(messageName() + " 처리 실패", e, index);
        }
    }

    // 로그와 예외 메시지에 쓰는 메시지 이름.
    protected abstract String messageName();

    // 메시지 한 건을 파싱해서 알맞은 서비스로 넘긴다.
    protected abstract void handle(String message) throws JsonProcessingException;

}
