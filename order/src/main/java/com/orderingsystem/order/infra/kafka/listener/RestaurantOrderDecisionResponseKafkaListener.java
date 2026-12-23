package com.orderingsystem.order.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.kafka.AbstractDebeziumBatchListener;
import com.orderingsystem.order.application.OrderRestaurantAcceptService;
import com.orderingsystem.order.application.OrderRestaurantApprovalService;
import com.orderingsystem.order.infra.kafka.message.RestaurantOrderDecisionMessage;
import com.orderingsystem.order.infra.kafka.message.RestaurantResponseDebeziumMessage;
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
public class RestaurantOrderDecisionResponseKafkaListener extends AbstractDebeziumBatchListener {

    private final ObjectMapper objectMapper;
    private final OrderRestaurantAcceptService orderRestaurantAcceptService;
    private final OrderRestaurantApprovalService orderRestaurantApprovalService;

    @Override
    @KafkaListener(id = "${kafka-consumer-config.restaurant-response-consumer-group-id}",
            topics = "${order-topic.restaurant-response-topic-name}")
    public void receive(@Payload List<String> messages,
                        @Header(KafkaHeaders.RECEIVED_KEY) List<String> keys,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) List<Integer> partitions,
                        @Header(KafkaHeaders.OFFSET) List<Long> offsets) {
        processBatch(messages, keys, partitions, offsets);
    }

    @Override
    protected String messageName() {
        return "RestaurantOrderDecisionResponse";
    }

    @Override
    protected void handle(String message) throws JsonProcessingException {
        RestaurantResponseDebeziumMessage restaurantResponseDebeziumMessage =
                objectMapper.readValue(message, RestaurantResponseDebeziumMessage.class);

        if (restaurantResponseDebeziumMessage.getBefore() == null &&
                restaurantResponseDebeziumMessage.getOp().equals(DebeziumOp.CREATE.getValue())) {
            RestaurantOrderDecisionMessage responseMessage = toRestaurantOrderDecisionMessage(
                    restaurantResponseDebeziumMessage);

            if (OrderApprovalStatus.ACCEPTED.name().equals(responseMessage.getOrderApprovalStatus().name())) {
                log.info("주문 접수 진행. Order Id : {}", responseMessage.getOrderId());
                orderRestaurantAcceptService.process(responseMessage.toDecisionResponse(
                        UUID.fromString(restaurantResponseDebeziumMessage.getAfter().getId())));
            } else if (OrderApprovalStatus.DECLINED.name()
                    .equals(responseMessage.getOrderApprovalStatus().name())) {
                log.info("주문 접수 거절 진행. Order Id :{}", responseMessage.getOrderId());
                orderRestaurantAcceptService.rollback(responseMessage.toDecisionResponse(
                        UUID.fromString(restaurantResponseDebeziumMessage.getAfter().getId())));
            } else if (OrderApprovalStatus.APPROVED.name()
                    .equals(responseMessage.getOrderApprovalStatus().name())) {
                log.info("주문 승인 진행. Order Id : {}", responseMessage.getOrderId());
                orderRestaurantApprovalService.approve(responseMessage.toDecisionResponse(
                        UUID.fromString(restaurantResponseDebeziumMessage.getAfter().getId())));
            } else if (OrderApprovalStatus.REJECTED.name()
                    .equals(responseMessage.getOrderApprovalStatus().name())) {
                log.info("주문 거절 진행. Order Id : {}", responseMessage.getOrderId());
                orderRestaurantApprovalService.rejecting(responseMessage.toDecisionResponse(
                        UUID.fromString(restaurantResponseDebeziumMessage.getAfter().getId())
                ));
            }
        }
    }

    private RestaurantOrderDecisionMessage toRestaurantOrderDecisionMessage(
            RestaurantResponseDebeziumMessage restaurantResponseDebeziumMessage) throws JsonProcessingException {
        RestaurantOrderDecisionMessage restaurantOrderDecisionMessage =
                objectMapper.readValue(restaurantResponseDebeziumMessage.getAfter().getPayload(),
                        RestaurantOrderDecisionMessage.class);

        return RestaurantOrderDecisionMessage.builder()
                .sagaId(UUID.fromString(restaurantResponseDebeziumMessage.getAfter().getSagaId()))
                .orderId(restaurantOrderDecisionMessage.getOrderId())
                .restaurantId(restaurantOrderDecisionMessage.getRestaurantId())
                .createdAt(restaurantOrderDecisionMessage.getCreatedAt())
                .orderApprovalStatus(restaurantOrderDecisionMessage.getOrderApprovalStatus())
                .failureMessages(restaurantOrderDecisionMessage.getFailureMessages())
                .build();
    }

}
