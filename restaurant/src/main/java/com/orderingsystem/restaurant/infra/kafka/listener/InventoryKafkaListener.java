package com.orderingsystem.restaurant.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.common.saga.SagaConstants;
import com.orderingsystem.kafka.AbstractDebeziumBatchListener;
import com.orderingsystem.restaurant.application.InventoryFacade;
import com.orderingsystem.restaurant.infra.kafka.message.InventoryRequestDebeziumMessage;
import com.orderingsystem.restaurant.infra.kafka.message.InventoryRequestMessage;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

@RequiredArgsConstructor
@Component
@Slf4j
public class InventoryKafkaListener extends AbstractDebeziumBatchListener {

    private final ObjectMapper objectMapper;
    private final InventoryFacade inventoryFacade;

    @Override
    @KafkaListener(id = "${kafka-consumer-config.product-consumer-group-id}",
            topics = "${restaurant-topic.product-topic-name}")
    public void receive(@Payload List<String> messages,
                        @Header(KafkaHeaders.RECEIVED_KEY) List<String> keys,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) List<Integer> partitions,
                        @Header(KafkaHeaders.OFFSET) List<Long> offsets) {
        processBatch(messages, keys, partitions, offsets);
    }

    @Override
    protected String messageName() {
        return "InventoryRequest";
    }

    @Override
    protected void handle(String message) throws JsonProcessingException {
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

}
