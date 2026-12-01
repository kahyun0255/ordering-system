package com.orderingsystem.order.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.DebeziumOp;
import com.orderingsystem.common.domain.status.PaymentStatus;
import com.orderingsystem.kafka.KafkaConsumer;
import com.orderingsystem.order.application.OrderPaymentSagaCoordinator;
import com.orderingsystem.order.application.OrderRestaurantApprovalService;
import com.orderingsystem.order.infra.kafka.message.PaymentResponseDebeziumMessage;
import com.orderingsystem.order.infra.kafka.message.PaymentResponseMessage;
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

@Component
@Slf4j
@RequiredArgsConstructor
public class PaymentResponseKafkaListener implements KafkaConsumer<String> {

    private final ObjectMapper objectMapper;
    private final OrderPaymentSagaCoordinator orderPaymentSagaCoordinator;
    private final OrderRestaurantApprovalService orderRestaurantApprovalService;

    @Override
    @KafkaListener(id = "${kafka-consumer-config.payment-response-consumer-group-id}",
            topics = "${order-topic.payment-response-topic-name}")
    public void receive(@Payload List<String> messages,
                        @Header(KafkaHeaders.RECEIVED_KEY) List<String> keys,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) List<Integer> partitions,
                        @Header(KafkaHeaders.OFFSET) List<Long> offsets) {

        log.info("{}개의 payment request 메시지를 받았습니다. keys : {}, partitions : {}, offsets : {}",
                messages.size(), keys.toString(), partitions.toString(), offsets.toString());

        for (int index = 0; index < messages.size(); index++) {
            try {
                handlePaymentResponse(messages.get(index));
            } catch (JsonProcessingException e) {
                log.error("PaymentResponseMessage Json 파싱에 실패했습니다. offset : {}, error : {}",
                        offsets.get(index), e.toString());
                throw new BatchListenerFailedException("PaymentResponseMessage Json 파싱 실패", e, index);
            } catch (OptimisticLockingFailureException e) {
                log.error("결제 응답 처리 중 낙관적 락 재시도를 모두 소진했습니다. offset : {}", offsets.get(index));
                throw new BatchListenerFailedException("결제 응답 처리 중 낙관적 락 충돌", e, index);
            } catch (DataAccessException e) {
                if (isDuplicateKeyViolation(e)) {
                    //NO-OP
                    log.warn("유니크 제약 위반 발생. 이미 처리된 메시지로 보고 건너뜁니다. offset : {}", offsets.get(index));
                    continue;
                }
                throw new BatchListenerFailedException("결제 응답 처리 중 DB 예외 발생", e, index);
            } catch (RuntimeException e) {
                throw new BatchListenerFailedException("결제 응답 처리 실패", e, index);
            }
        }
    }

    private void handlePaymentResponse(String message) throws JsonProcessingException {
        PaymentResponseDebeziumMessage debeziumMessage =
                objectMapper.readValue(message, PaymentResponseDebeziumMessage.class);

        if (debeziumMessage.getBefore() == null &&
                debeziumMessage.getOp().equals(DebeziumOp.CREATE.getValue())) {

            PaymentResponseMessage paymentResponseMessage = objectMapper.readValue(
                    debeziumMessage.getAfter().getPayload(), PaymentResponseMessage.class);

            log.info("결제 응답 수신. Order Id : {}, PaymentStatus: {}", paymentResponseMessage.getOrderId(),
                    paymentResponseMessage.getPaymentStatus());

            if (PaymentStatus.COMPLETED.name().equals(paymentResponseMessage.getPaymentStatus())) {
                log.info("결제 완료. order Id : {}", paymentResponseMessage.getOrderId());
                orderPaymentSagaCoordinator.process(paymentResponseMessage.toPaymentResponse(
                        UUID.fromString(debeziumMessage.getAfter().getId())));
            } else if (PaymentStatus.CANCELLED.name().equals(paymentResponseMessage.getPaymentStatus())) {
                log.info("결제 취소. order Id : {}", paymentResponseMessage.getOrderId());
                orderPaymentSagaCoordinator.rollback(paymentResponseMessage.toPaymentResponse(
                        UUID.fromString(debeziumMessage.getAfter().getId())));
            } else if (PaymentStatus.FAILED.name().equals(paymentResponseMessage.getPaymentStatus())) {
                log.info("결제 실패. order Id : {}", paymentResponseMessage.getOrderId());
                orderPaymentSagaCoordinator.rollback(paymentResponseMessage.toPaymentResponse(
                        UUID.fromString(debeziumMessage.getAfter().getId())));
            } else if (PaymentStatus.REFUNDED.name().equals(paymentResponseMessage.getPaymentStatus())) {
                orderRestaurantApprovalService.reject(paymentResponseMessage.toPaymentResponse(
                        UUID.fromString(debeziumMessage.getAfter().getId())));
            }
        }
    }

    private boolean isDuplicateKeyViolation(DataAccessException e) {
        return e.getRootCause() instanceof SQLException sqlEx && "23000".equals(sqlEx.getSQLState())
                && sqlEx.getErrorCode() == 1062;
    }
}
