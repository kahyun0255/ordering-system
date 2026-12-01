package com.orderingsystem.restaurant.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.common.saga.SagaConstants;
import com.orderingsystem.kafka.KafkaConsumer;
import com.orderingsystem.restaurant.application.InventoryFacade;
import com.orderingsystem.restaurant.infra.kafka.message.InventoryRequestDebeziumMessage;
import com.orderingsystem.restaurant.infra.kafka.message.InventoryRequestMessage;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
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

@RequiredArgsConstructor
@Component
@Slf4j
public class InventoryKafkaListener implements KafkaConsumer<String> {

    private final ObjectMapper objectMapper;
    private final InventoryFacade inventoryFacade;

    @Override
    @KafkaListener(id = "${kafka-consumer-config.product-consumer-group-id}",
            topics = "${restaurant-topic.product-topic-name}")
    public void receive(@Payload List<String> messages,
                        @Header(KafkaHeaders.RECEIVED_KEY) List<String> keys,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) List<Integer> partitions,
                        @Header(KafkaHeaders.OFFSET) List<Long> offsets) {
        log.info("{}개의 Product 메시지를 받았습니다. keys : {}, partitions : {}, offsets : {}",
                messages.size(), keys.toString(), partitions.toString(), offsets.toString());

        for (int index = 0; index < messages.size(); index++) {
            try {
                handleInventoryRequest(messages.get(index));
            } catch (JsonProcessingException e) {
                log.error("InventoryRequestMessage Json 파싱에 실패했습니다. offset : {}, error : {}",
                        offsets.get(index), e.getMessage());
                throw new BatchListenerFailedException("InventoryRequestMessage Json 파싱 실패", e, index);
            } catch (OptimisticLockingFailureException e) {
                log.error("재고 메시지 처리 중 낙관적 락 충돌이 발생했습니다. offset : {}", offsets.get(index));
                throw new BatchListenerFailedException("재고 메시지 처리 중 낙관적 락 충돌", e, index);
            } catch (DataAccessException e) {
                if (isDuplicateKeyViolation(e)) {
                    //NO-OP
                    log.warn("유니크 제약 위반 발생. 이미 처리된 메시지로 보고 건너뜁니다. offset : {}", offsets.get(index));
                    continue;
                }
                throw new BatchListenerFailedException("재고 메시지 처리 중 DB 예외 발생", e, index);
            } catch (RuntimeException e) {
                throw new BatchListenerFailedException("재고 메시지 처리 실패", e, index);
            }
        }
    }

    private void handleInventoryRequest(String message) throws JsonProcessingException {
        InventoryRequestDebeziumMessage inventoryRequestDebeziumMessage =
                objectMapper.readValue(message, InventoryRequestDebeziumMessage.class);

        if (inventoryRequestDebeziumMessage.getBefore() == null &&
                inventoryRequestDebeziumMessage.getOp().equals(DebeziumOp.CREATE.getValue())) {

            InventoryRequestMessage requestMessage =
                    objectMapper.readValue(inventoryRequestDebeziumMessage.getAfter().getPayload(),
                            InventoryRequestMessage.class);

            if (requestMessage.getType().equals(SagaConstants.INVENTORY_COMPENSATE)) {
                log.info("주문 재고 KafkaListener 수신. Order Id : [{}]", requestMessage.getOrderId());
                inventoryFacade.cancelByState(requestMessage.toProductRequest(
                        UUID.fromString(inventoryRequestDebeziumMessage.getAfter().getId())));
            }
        }
    }

    private boolean isDuplicateKeyViolation(DataAccessException e) {
        return e.getRootCause() instanceof SQLException sqlEx && "23000".equals(sqlEx.getSQLState())
                && sqlEx.getErrorCode() == 1062;
    }

}
