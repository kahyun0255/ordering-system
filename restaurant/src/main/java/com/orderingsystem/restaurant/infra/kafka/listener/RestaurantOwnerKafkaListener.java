package com.orderingsystem.restaurant.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.OutboxEventOperation;
import com.orderingsystem.kafka.AbstractDebeziumBatchListener;
import com.orderingsystem.restaurant.application.OwnerService;
import com.orderingsystem.restaurant.infra.kafka.message.RestaurantOwnerMessage;
import java.util.List;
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
public class RestaurantOwnerKafkaListener extends AbstractDebeziumBatchListener {

    private final ObjectMapper objectMapper;
    private final OwnerService ownerService;

    @Override
    @KafkaListener(id = "${kafka-consumer-config.restaurant-consumer-group-id}",
            topics = "${restaurant-topic.restaurant-owner-topic-name}")
    public void receive(@Payload List<String> messages,
                        @Header(KafkaHeaders.RECEIVED_KEY) List<String> keys,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) List<Integer> partitions,
                        @Header(KafkaHeaders.OFFSET) List<Long> offsets) {
        processBatch(messages, keys, partitions, offsets);
    }

    @Override
    protected String messageName() {
        return "RestaurantOwner";
    }

    @Override
    protected void handle(String message) throws JsonProcessingException {
        String payload = message;
        if (payload.startsWith("\"") && payload.endsWith("\"")) {
            payload = objectMapper.readValue(payload, String.class);
        }
        RestaurantOwnerMessage restaurantOwnerMessage =
                objectMapper.readValue(payload, RestaurantOwnerMessage.class);

        if (restaurantOwnerMessage.getType().equals(OutboxEventOperation.INSERT.name())) {
            log.info("레스토랑 오너 생성 메시지 수신. Owner Id : {}", restaurantOwnerMessage.getId());
            ownerService.createOwner(restaurantOwnerMessage.toRestaurantOwnerApplicationRequest());
        } else if (restaurantOwnerMessage.getType().equals(OutboxEventOperation.DELETE.name())) {
            log.info("레스토랑 오너 삭제 메시지 수신. Owner Id : {}", restaurantOwnerMessage.getId());
            ownerService.deleteOwner(restaurantOwnerMessage.toRestaurantOwnerApplicationRequest());
        }
    }

}
