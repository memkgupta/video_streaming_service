package com.vsnt.ai_service.config;

import com.vsnt.common_lib.dtos.events.transcription.TranscriptEvent;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.common.TopicPartition;


@Configuration
@EnableKafka
public class KafkaConfig {
    @Bean
    public Map<String, Object> consumerConfigs(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "ai-service");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, JacksonJsonDeserializer.class);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 1);
        props.put(ConsumerConfig.FETCH_MIN_BYTES_CONFIG, 1);
        props.put(ConsumerConfig.FETCH_MAX_WAIT_MS_CONFIG, 500);
        return props;
    }

    @Bean
    public ProducerFactory<String, Object> transcriptProducerFactory(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        return new DefaultKafkaProducerFactory<>(props, new StringSerializer(),
                new JsonSerializer<>());
    }

    @Bean
    public KafkaTemplate<String, Object> transcriptKafkaTemplate(ProducerFactory<String, Object> transcriptProducerFactory) {
        return new KafkaTemplate<>(transcriptProducerFactory);
    }

    @Bean
    public NewTopic transcriptDeadLetterTopic() {
        return TopicBuilder.name("transcript-event.DLT").partitions(1).replicas(1).build();
    }

    @Bean
    public DefaultErrorHandler transcriptErrorHandler(
            KafkaTemplate<String, Object> transcriptKafkaTemplate,
            TranscriptIndexStatusService statusService) {
        DeadLetterPublishingRecoverer deadLetterRecoverer = new DeadLetterPublishingRecoverer(
                transcriptKafkaTemplate,
                (record, exception) -> new TopicPartition(record.topic() + ".DLT", record.partition()));
        ConsumerRecordRecoverer recoverer = (record, exception) -> {
            deadLetterRecoverer.accept(record, exception);
            if (record.value() instanceof TranscriptEvent event && hasStatusIdentity(event)) {
                try {
                    statusService.markFailed(
                            KafkaConsumer.idempotencyKey(event, "transcript-v1"), event,
                            exception.getClass().getSimpleName());
                } catch (Exception statusException) {
                    // The DLT remains the durable terminal failure path if status storage is unavailable.
                }
            }
        };
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 3L));
    }

    private static boolean hasStatusIdentity(TranscriptEvent event) {
        return event.mediaId() != null && !event.mediaId().isBlank()
                && event.assetId() != null && !event.assetId().isBlank()
                && event.orgId() != null && !event.orgId().isBlank()
                && event.chunkNumber() != null;
    }
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, TranscriptEvent>
    transcriptEventContainerFactory(
            ConsumerFactory<String, TranscriptEvent> transcriptConsumerFactory,
            DefaultErrorHandler transcriptErrorHandler) {

        ConcurrentKafkaListenerContainerFactory<String, TranscriptEvent> factory =
                new ConcurrentKafkaListenerContainerFactory<>();

        factory.setConsumerFactory(transcriptConsumerFactory);
        factory.setCommonErrorHandler(transcriptErrorHandler);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        return factory;
    }
    @Bean
    public ConsumerFactory<String, TranscriptEvent> transcriptConsumerFactory(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        return new DefaultKafkaConsumerFactory<>(
                consumerConfigs(bootstrapServers),
                new StringDeserializer(),
                new JacksonJsonDeserializer<>(TranscriptEvent.class, false)
        );
    }

}
