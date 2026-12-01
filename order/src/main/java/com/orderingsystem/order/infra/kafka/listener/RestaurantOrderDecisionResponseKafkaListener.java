package com.orderingsystem.order.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.kafka.KafkaConsumer;
import com.orderingsystem.order.application.OrderRestaurantAcceptService;
import com.orderingsystem.order.application.OrderRestaurantApprovalService;
import com.orderingsystem.order.infra.kafka.message.RestaurantOrderDecisionMessage;
import com.orderingsystem.order.infra.kafka.message.RestaurantResponseDebeziumMessage;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
public class RestaurantOrderDecisionResponseKafkaListener implements KafkaConsumer<String> {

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

        log.info("{}개의 Restaurant Order Decision Response 메시지를 받았습니다. keys : {}, partitions : {}, offsets : {}",
                messages.size(), keys.toString(), partitions.toString(), offsets.toString());

        for (int index = 0; index < messages.size(); index++) {
            try {
                handleRestaurantOrderDecision(messages.get(index));
            } catch (JsonProcessingException e) {
                log.error("RestaurantOrderDecisionMessage Json 파싱에 실패했습니다. offset : {}, error : {}",
                        offsets.get(index), e.getMessage());
                throw new BatchListenerFailedException("RestaurantOrderDecisionMessage Json 파싱 실패", e, index);
            } catch (OptimisticLockingFailureException e) {
                log.error("레스토랑 응답 처리 중 낙관적 락 충돌이 발생했습니다. offset : {}", offsets.get(index));
                throw new BatchListenerFailedException("레스토랑 응답 처리 중 낙관적 락 충돌", e, index);
            } catch (RuntimeException e) {
                throw new BatchListenerFailedException("레스토랑 응답 처리 실패", e, index);
            }
        }
    }

    private void handleRestaurantOrderDecision(String message) throws JsonProcessingException {
        RestaurantResponseDebeziumMessage restaurantResponseDebeziumMessage =
                objectMapper.readValue(message, RestaurantResponseDebeziumMessage.class);

        if (restaurantResponseDebeziumMessage.getBefore() == null &&
                restaurantResponseDebeziumMessage.getOp().equals(DebeziumOp.CREATE.getValue())) {
            RestaurantOrderDecisionMessage responseMessage = getRestaurantApprovalResponseMessage(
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

    private RestaurantOrderDecisionMessage getRestaurantApprovalResponseMessage(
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
