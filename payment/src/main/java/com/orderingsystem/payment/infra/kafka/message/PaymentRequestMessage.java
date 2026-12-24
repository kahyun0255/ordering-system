package com.orderingsystem.payment.infra.kafka.message;

import com.orderingsystem.common.domain.status.PaymentOrderStatus;
import com.orderingsystem.payment.application.dto.request.PaymentRequest;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@AllArgsConstructor
public class PaymentRequestMessage {

    private UUID id;
    private UUID sagaId;
    private UUID orderId;
    private UUID customerId;
    private BigDecimal price;
    private OffsetDateTime createdAt;
    private PaymentOrderStatus paymentOrderStatus;
    private List<String> failureMessage;

    public PaymentRequest toPaymentRequest(UUID messageId) {
        return PaymentRequest.builder()
                .id(messageId)
                .sagaId(this.getSagaId())
                .orderId(this.getOrderId())
                .customerId(this.getCustomerId())
                .price(this.getPrice())
                .createdAt(this.getCreatedAt().toInstant())
                .paymentOrderStatus(this.getPaymentOrderStatus())
                .failureMessages(failureMessage)
                .build();
    }
}
