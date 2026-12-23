package com.orderingsystem.restaurant.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.kafka.AbstractDebeziumBatchListener;
import com.orderingsystem.restaurant.application.OrderAcceptService;
import com.orderingsystem.restaurant.infra.kafka.message.RestaurantAcceptRequestDebeziumMessage;
import com.orderingsystem.restaurant.infra.kafka.message.RestaurantAcceptRequestMessage;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
public class RestaurantAcceptRequestKafkaListener extends AbstractDebeziumBatchListener {

    private final ObjectMapper objectMapper;
    private final OrderAcceptService orderAcceptService;

    @Override
    @KafkaListener(id = "${kafka-consumer-config.restaurant-consumer-user-group-id}",
            topics = "${restaurant-topic.restaurant-accept-request-topic-name}")
    public void receive(@Payload List<String> messages,
                        @Header(KafkaHeaders.RECEIVED_KEY) List<String> keys,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) List<Integer> partitions,
                        @Header(KafkaHeaders.OFFSET) List<Long> offsets) {
        processBatch(messages, keys, partitions, offsets);
    }

    @Override
    protected String messageName() {
        return "RestaurantAcceptRequest";
    }

    @Override
    protected void handle(String message) throws JsonProcessingException {
        RestaurantAcceptRequestDebeziumMessage restaurantAcceptRequestDebeziumMessage =
                objectMapper.readValue(message, RestaurantAcceptRequestDebeziumMessage.class);

        if (restaurantAcceptRequestDebeziumMessage.getBefore() == null &&
                restaurantAcceptRequestDebeziumMessage.getOp().equals(DebeziumOp.CREATE.getValue())) {

            RestaurantAcceptRequestMessage requestMessage =
                    objectMapper.readValue(restaurantAcceptRequestDebeziumMessage.getAfter().getPayload(),
                            RestaurantAcceptRequestMessage.class);

            log.info("주문 접수 시작. Order Id : {}", requestMessage.getOrderId());
            orderAcceptService.accept(requestMessage.toApprovalRequest(
                    UUID.fromString(restaurantAcceptRequestDebeziumMessage.getAfter().getId())));
        }
    }

}
