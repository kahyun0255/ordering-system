package com.orderingsystem.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.orderingsystem.kafka.data.KafkaConfigData;
import com.orderingsystem.kafka.data.KafkaConsumerConfigData;
import com.orderingsystem.kafka.data.KafkaProducerConfigData;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.BatchListenerFailedException;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig(KafkaConsumerConfigDeadLetterTest.TestConfig.class)
@EmbeddedKafka(partitions = 1, topics = {KafkaConsumerConfigDeadLetterTest.TOPIC,
        KafkaConsumerConfigDeadLetterTest.DEAD_LETTER_TOPIC})
class KafkaConsumerConfigDeadLetterTest {

    static final String TOPIC = "dead-letter-test-topic";
    static final String DEAD_LETTER_TOPIC = TOPIC + ".DLT";
    private static final String OPTIMISTIC_LOCK_MESSAGE_PREFIX = "optimistic-lock-";
    private static final String INVALID_JSON_MESSAGE_PREFIX = "invalid-json-";

    @Configuration
    @EnableKafka
    @Import({KafkaConsumerConfig.class, KafkaProducerConfig.class})
    static class TestConfig {

        @Bean
        KafkaConfigData kafkaConfigData(EmbeddedKafkaBroker embeddedKafkaBroker) {
            KafkaConfigData kafkaConfigData = new KafkaConfigData();
            kafkaConfigData.setBootstrapServers(embeddedKafkaBroker.getBrokersAsString());
            return kafkaConfigData;
        }

        @Bean
        KafkaConsumerConfigData kafkaConsumerConfigData() {
            KafkaConsumerConfigData kafkaConsumerConfigData = new KafkaConsumerConfigData();
            kafkaConsumerConfigData.setKeyDeserializer(StringDeserializer.class.getName());
            kafkaConsumerConfigData.setValueDeserializer(StringDeserializer.class.getName());
            kafkaConsumerConfigData.setAutoOffsetReset("earliest");
            kafkaConsumerConfigData.setBatchListener(true);
            kafkaConsumerConfigData.setAutoStartup(true);
            kafkaConsumerConfigData.setConcurrencyLevel(1);
            kafkaConsumerConfigData.setSessionTimeoutMs(10000);
            kafkaConsumerConfigData.setHeartbeatIntervalMs(3000);
            kafkaConsumerConfigData.setMaxPollIntervalMs(300000);
            kafkaConsumerConfigData.setPollTimeoutMs(150L);
            kafkaConsumerConfigData.setMaxPollRecords(500);
            kafkaConsumerConfigData.setMaxPartitionFetchBytesDefault(1048576);
            kafkaConsumerConfigData.setMaxPartitionFetchBytesBoostFactor(1);
            return kafkaConsumerConfigData;
        }

        @Bean
        KafkaProducerConfigData kafkaProducerConfigData() {
            KafkaProducerConfigData kafkaProducerConfigData = new KafkaProducerConfigData();
            kafkaProducerConfigData.setKeySerializerClass(StringSerializer.class.getName());
            kafkaProducerConfigData.setValueSerializerClass(StringSerializer.class.getName());
            kafkaProducerConfigData.setCompressionType("none");
            kafkaProducerConfigData.setAcks("all");
            kafkaProducerConfigData.setBatchSize(16384);
            kafkaProducerConfigData.setBatchSizeBoostFactor(1);
            kafkaProducerConfigData.setLingerMs(5);
            kafkaProducerConfigData.setRequestTimeoutMs(60000);
            kafkaProducerConfigData.setRetryCount(5);
            return kafkaProducerConfigData;
        }

        @Bean
        FailingBatchListener failingBatchListener() {
            return new FailingBatchListener();
        }
    }

    static class FailingBatchListener {

        private final List<String> processedMessages = new CopyOnWriteArrayList<>();
        private final Map<String, AtomicInteger> attemptCounts = new ConcurrentHashMap<>();

        @KafkaListener(id = "dead-letter-test-listener", topics = TOPIC)
        public void receive(List<String> messages) {
            for (int index = 0; index < messages.size(); index++) {
                String message = messages.get(index);
                attemptCounts.computeIfAbsent(message, key -> new AtomicInteger()).incrementAndGet();

                if (message.startsWith(OPTIMISTIC_LOCK_MESSAGE_PREFIX)) {
                    throw new BatchListenerFailedException("낙관적 락 충돌",
                            new OptimisticLockingFailureException("version conflict"), index);
                }
                if (message.startsWith(INVALID_JSON_MESSAGE_PREFIX)) {
                    throw new BatchListenerFailedException("Json 파싱 실패",
                            new JsonProcessingException("invalid json") {}, index);
                }
                processedMessages.add(message);
            }
        }

        List<String> getProcessedMessages() {
            return processedMessages;
        }

        int getAttemptCount(String message) {
            return attemptCounts.getOrDefault(message, new AtomicInteger()).get();
        }
    }

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private FailingBatchListener failingBatchListener;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    private Consumer<String, String> deadLetterConsumer;

    @BeforeEach
    void setUp() {
        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, embeddedKafkaBroker.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "dead-letter-verifier-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        deadLetterConsumer = new DefaultKafkaConsumerFactory<String, String>(props).createConsumer();
        deadLetterConsumer.subscribe(List.of(DEAD_LETTER_TOPIC));
    }

    @AfterEach
    void tearDown() {
        deadLetterConsumer.close();
    }

    @Test
    @DisplayName("낙관적 락 충돌이 계속되면 첫 시도와 재시도 3회, 총 4번 시도한 뒤 메시지를 DLT로 보낸다")
    void shouldPublishToDeadLetterTopicAfterRetries_whenOptimisticLockingFailureKeepsOccurring() throws Exception {
        //given
        String failedMessage = OPTIMISTIC_LOCK_MESSAGE_PREFIX + UUID.randomUUID();

        //when
        kafkaTemplate.send(TOPIC, failedMessage).get();

        //then
        assertThat(pollDeadLetterMessagesUntilContains(failedMessage)).contains(failedMessage);
        assertThat(failingBatchListener.getAttemptCount(failedMessage)).isEqualTo(4);
    }

    @Test
    @DisplayName("Json 파싱 실패는 재시도하지 않고 1번만 시도한 뒤 바로 DLT로 보낸다")
    void shouldPublishToDeadLetterTopicWithoutRetry_whenJsonParsingFails() throws Exception {
        //given
        String failedMessage = INVALID_JSON_MESSAGE_PREFIX + UUID.randomUUID();

        //when
        kafkaTemplate.send(TOPIC, failedMessage).get();

        //then
        assertThat(pollDeadLetterMessagesUntilContains(failedMessage)).contains(failedMessage);
        assertThat(failingBatchListener.getAttemptCount(failedMessage)).isEqualTo(1);
    }

    @Test
    @DisplayName("배치 안의 메시지 하나가 실패해도 앞뒤의 정상 메시지는 버려지지 않고 처리된다")
    void shouldProcessRemainingMessages_whenAnotherMessageInBatchFails() throws Exception {
        //given
        String messageBefore = "ok-before-" + UUID.randomUUID();
        String failedMessage = INVALID_JSON_MESSAGE_PREFIX + UUID.randomUUID();
        String messageAfter = "ok-after-" + UUID.randomUUID();

        //when
        kafkaTemplate.send(TOPIC, messageBefore).get();
        kafkaTemplate.send(TOPIC, failedMessage).get();
        kafkaTemplate.send(TOPIC, messageAfter).get();

        //then
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(failingBatchListener.getProcessedMessages()).contains(messageBefore, messageAfter));
        assertThat(failingBatchListener.getProcessedMessages()).doesNotContain(failedMessage);
        assertThat(pollDeadLetterMessagesUntilContains(failedMessage)).contains(failedMessage);
    }

    private List<String> pollDeadLetterMessagesUntilContains(String expectedMessage) {
        List<String> deadLetterMessages = new ArrayList<>();
        await().pollInSameThread().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            deadLetterConsumer.poll(Duration.ofMillis(500))
                    .forEach(record -> deadLetterMessages.add(record.value()));
            assertThat(deadLetterMessages).contains(expectedMessage);
        });
        return deadLetterMessages;
    }

}
