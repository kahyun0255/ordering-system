package com.orderingsystem.order.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.OutboxEventOperation;
import com.orderingsystem.kafka.KafkaConsumer;
import com.orderingsystem.order.application.CustomerService;
import com.orderingsystem.order.infra.kafka.message.CustomerMessage;
import java.sql.SQLException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.BatchListenerFailedException;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
public class CustomerKafkaListener implements KafkaConsumer<String> {

    private final ObjectMapper objectMapper;
    private final CustomerService customerService;

    @Override
    @KafkaListener(id = "${kafka-consumer-config.customer-group-id}",
            topics = "${order-topic.customer-topic-name}")
    public void receive(@Payload List<String> messages,
                        @Header(KafkaHeaders.RECEIVED_KEY) List<String> keys,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) List<Integer> partitions,
                        @Header(KafkaHeaders.OFFSET) List<Long> offsets) {

        for (int index = 0; index < messages.size(); index++) {
            try {
                handleCustomerMessage(messages.get(index));
            } catch (JsonProcessingException e) {
                log.error("CustomerMessage Json 파싱에 실패했습니다. offset : {}, error : {}",
                        offsets.get(index), e.getMessage());
                throw new BatchListenerFailedException("CustomerMessage Json 파싱 실패", e, index);
            } catch (OptimisticLockingFailureException e) {
                log.error("customer 메시지 처리 중 낙관적 락 충돌이 발생했습니다. offset : {}", offsets.get(index));
                throw new BatchListenerFailedException("customer 메시지 처리 중 낙관적 락 충돌", e, index);
            } catch (DataAccessException e) {
                if (isDuplicateKeyViolation(e)) {
                    //NO-OP
                    log.warn("유니크 제약 위반 발생. 이미 처리된 메시지로 보고 건너뜁니다. offset : {}", offsets.get(index));
                    continue;
                }
                throw new BatchListenerFailedException("customer 메시지 처리 중 DB 예외 발생", e, index);
            } catch (RuntimeException e) {
                throw new BatchListenerFailedException("customer 메시지 처리 실패", e, index);
            }
        }
    }

    private void handleCustomerMessage(String message) throws JsonProcessingException {
        String payload = message;
        if (payload.startsWith("\"") && payload.endsWith("\"")) {
            payload = objectMapper.readValue(payload, String.class);
        }
        CustomerMessage customerMessage = objectMapper.readValue(payload, CustomerMessage.class);

        if (customerMessage.getType().equals(OutboxEventOperation.INSERT.name())) {
            log.info("customer 생성 메시지 수신. customer Id : {}", customerMessage.getId());
            customerService.createCustomer(customerMessage.toCustomerApplicationRequest());
        } else if (customerMessage.getType().equals(OutboxEventOperation.DELETE.name())) {
            log.info("customer 삭제 메시지 수신. customer Id : {}", customerMessage.getId());
            customerService.deleteCustomer(customerMessage.toCustomerApplicationRequest());
        }
    }

    private boolean isDuplicateKeyViolation(DataAccessException e) {
        return e.getRootCause() instanceof SQLException sqlEx && "23000".equals(sqlEx.getSQLState())
                && sqlEx.getErrorCode() == 1062;
    }

}
