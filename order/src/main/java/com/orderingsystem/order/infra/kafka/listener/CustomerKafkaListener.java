package com.orderingsystem.order.infra.kafka.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.domain.status.OutboxEventOperation;
import com.orderingsystem.kafka.AbstractDebeziumBatchListener;
import com.orderingsystem.order.application.CustomerService;
import com.orderingsystem.order.infra.kafka.message.CustomerMessage;
import java.util.List;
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
public class CustomerKafkaListener extends AbstractDebeziumBatchListener {

    private final ObjectMapper objectMapper;
    private final CustomerService customerService;

    @Override
    @KafkaListener(id = "${kafka-consumer-config.customer-group-id}",
            topics = "${order-topic.customer-topic-name}")
    public void receive(@Payload List<String> messages,
                        @Header(KafkaHeaders.RECEIVED_KEY) List<String> keys,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) List<Integer> partitions,
                        @Header(KafkaHeaders.OFFSET) List<Long> offsets) {
        processBatch(messages, keys, partitions, offsets);
    }

    @Override
    protected String messageName() {
        return "Customer";
    }

    @Override
    protected void handle(String message) throws JsonProcessingException {
        String payload = message;
        if (payload.startsWith("\"") && payload.endsWith("\"")) {
            payload = objectMapper.readValue(payload, String.class);
        }
        CustomerMessage customerMessage = objectMapper.readValue(payload, CustomerMessage.class);

        if (customerMessage.getType().equals(OutboxEventOperation.INSERT.name())) {
            log.info("customer 생성 메시지 수신. customer Id : {}", customerMessage.getId());
            customerService.createCustomer(customerMessage.toCustomerApplicationRequest());
        } else if (customerMessage.getType().equals(OutboxEventOperation.DELETE.name())) {
            log.info("customer 삭제 메시지 수신. customer Id : {}", customerMessage.getId());
            customerService.deleteCustomer(customerMessage.toCustomerApplicationRequest());
        }
    }

}
