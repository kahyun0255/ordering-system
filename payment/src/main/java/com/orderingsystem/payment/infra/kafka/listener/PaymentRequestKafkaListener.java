package com.orderingsystem.payment.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.common.domain.status.OrderStatus;
import com.orderingsystem.common.domain.status.PaymentOrderStatus;
import com.orderingsystem.kafka.KafkaSingleConsumer;
import com.orderingsystem.payment.application.PaymentService;
import com.orderingsystem.payment.application.exception.PaymentApplicationException;
import com.orderingsystem.payment.infra.kafka.message.PaymentRequestDebeziumMessage;
import com.orderingsystem.payment.infra.kafka.message.PaymentRequestMessage;
import com.orderingsystem.persistence.DuplicateKeyExceptions;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
public class PaymentRequestKafkaListener implements KafkaSingleConsumer<String> {

    private final ObjectMapper objectMapper;
    private final PaymentService paymentService;

    @Override
    @KafkaListener(id = "${kafka-consumer-config.payment-consumer-group-id}", topics = "${payment-topic.payment-request-topic-name}")
    public void receive(@Payload String message,
                        @Header(KafkaHeaders.RECEIVED_KEY) String key,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) Integer partition,
                        @Header(KafkaHeaders.OFFSET) Long offset) {

        try {
            PaymentRequestDebeziumMessage debeziumMessage = objectMapper.readValue(message,
                    PaymentRequestDebeziumMessage.class);

            if (debeziumMessage.getBefore() == null && debeziumMessage.getOp().equals(DebeziumOp.CREATE.getValue())) {
                log.info("PaymentRequestKafkaListener에서 메시지를 받았습니다. message : {}, key : {}, partition : {}, offset: {}",
                        message, key, partition, offset);

                PaymentRequestDebeziumMessage.Payload payload = debeziumMessage.getAfter();
                UUID messageId = UUID.fromString(payload.getId());
                PaymentRequestMessage requestMessage = objectMapper.readValue(payload.getPayload(),
                        PaymentRequestMessage.class);

                if (PaymentOrderStatus.PENDING.equals(requestMessage.getPaymentOrderStatus())) {
                    log.info("결제 진행. order Id : {}", requestMessage.getOrderId());
                    paymentService.completePayment(requestMessage.toPaymentRequest(messageId));
                } else if (PaymentOrderStatus.CANCELLED.equals(requestMessage.getPaymentOrderStatus())) {
                    log.info("결제 취소 진행. order Id : {}", requestMessage.getOrderId());
                    paymentService.cancelPayment(requestMessage.toPaymentRequest(messageId),
                            getRollbackOrderStatus(payload, requestMessage));
                }
            }

        } catch (JsonProcessingException e) {
            log.error("PaymentRequestMessage Json 파싱에 실패했습니다. offset : {}", offset, e);
            throw new PaymentApplicationException("PaymentRequestMessage Json 파싱 실패", e);
        } catch (DataAccessException e) {
            if (DuplicateKeyExceptions.isDuplicateKey(e)) {
                // 이미 처리된 메시지를 다시 받은 경우라 재시도하지 않고 건너뜀 (NO-OP)
                log.warn("유니크 제약 위반 발생. 이미 처리된 메시지로 보고 건너뜁니다. offset : {}", offset);
            } else {
                // 낙관적 락 충돌(OptimisticLockingFailureException)도 여기서 던져져 ErrorHandler가 재시도 후 DLT로 보냄
                throw new PaymentApplicationException("DB 예외 발생", e);
            }
        }
    }

    private OrderStatus getRollbackOrderStatus(PaymentRequestDebeziumMessage.Payload payload,
                                               PaymentRequestMessage requestMessage) {
        if (payload.getOrderStatus() == null) {
            log.error("결제 rollback 메시지에 order_status가 없습니다. Order Id : {}", requestMessage.getOrderId());
            throw new PaymentApplicationException(
                    "결제 rollback 메시지에 order_status가 없습니다. Order Id : " + requestMessage.getOrderId());
        }

        return OrderStatus.valueOf(payload.getOrderStatus());
    }

}
