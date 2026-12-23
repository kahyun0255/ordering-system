package com.orderingsystem.order.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.kafka.AbstractDebeziumBatchListener;
import com.orderingsystem.order.application.OrderCouponSagaCoordinator;
import com.orderingsystem.order.infra.kafka.message.CouponResponseDebeziumMessage;
import com.orderingsystem.order.infra.kafka.message.CouponResponseMessage;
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
public class CouponResponseKafkaListener extends AbstractDebeziumBatchListener {

    private final ObjectMapper objectMapper;
    private final OrderCouponSagaCoordinator orderCouponSagaCoordinator;

    @Override
    @KafkaListener(id = "${kafka-consumer-config.coupon-response-consumer-group-id}",
            topics = "${order-topic.coupon-response-topic-name}")
    public void receive(@Payload List<String> messages,
                        @Header(KafkaHeaders.RECEIVED_KEY) List<String> keys,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) List<Integer> partitions,
                        @Header(KafkaHeaders.OFFSET) List<Long> offsets) {
        processBatch(messages, keys, partitions, offsets);
    }

    @Override
    protected String messageName() {
        return "CouponResponse";
    }

    @Override
    protected void handle(String message) throws JsonProcessingException {
        CouponResponseDebeziumMessage debeziumMessage =
                objectMapper.readValue(message, CouponResponseDebeziumMessage.class);

        if (debeziumMessage.getBefore() == null &&
                debeziumMessage.getOp().equals(DebeziumOp.CREATE.getValue())) {

            CouponResponseMessage responseMessage = objectMapper.readValue(
                    debeziumMessage.getAfter().getPayload(), CouponResponseMessage.class);

            log.info("쿠폰 응답 수신. Order Id : {}, updatedCount : {}",
                    responseMessage.getOrderId(), responseMessage.getUpdatedCount());

            if ((responseMessage.getFailureMessages() == null || responseMessage.getFailureMessages().isEmpty())
                    && responseMessage.getUpdatedCount() > 0) {
                log.info("쿠폰 사용 성공. Order Id : [{}]", responseMessage.getOrderId());
                orderCouponSagaCoordinator.process(responseMessage.toCouponResponse(
                        UUID.fromString(debeziumMessage.getAfter().getId())));
            } else {
                log.info("쿠폰 사용 실패. Order Id : {}, failureMessage: [{}], updatedCount : {}",
                        responseMessage.getOrderId(), responseMessage.getFailureMessages(),
                        responseMessage.getUpdatedCount());
                orderCouponSagaCoordinator.rollback(responseMessage.toCouponResponse(
                        UUID.fromString(debeziumMessage.getAfter().getId())));
            }
        }
    }

}
