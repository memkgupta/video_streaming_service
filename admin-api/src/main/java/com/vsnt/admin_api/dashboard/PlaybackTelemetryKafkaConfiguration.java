package com.vsnt.admin_api.dashboard;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
@EnableKafka
public class PlaybackTelemetryKafkaConfiguration {
    @Bean
    CommonErrorHandler playbackTelemetryErrorHandler(KafkaTemplate<Object, Object> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, exception) -> new org.apache.kafka.common.TopicPartition(
                        record.topic() + ".DLT", record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1_000L, 3L));
    }

    @Bean
    NewTopic playbackTelemetryTopic(
            @Value("${app.playback-telemetry.kafka.topic:playback-telemetry}") String topic,
            @Value("${app.playback-telemetry.kafka.partitions:3}") int partitions,
            @Value("${app.playback-telemetry.kafka.replication-factor:1}") short replicationFactor) {
        return TopicBuilder.name(topic).partitions(partitions).replicas(replicationFactor).build();
    }

    @Bean
    NewTopic playbackTelemetryDeadLetterTopic(
            @Value("${app.playback-telemetry.kafka.topic:playback-telemetry}") String topic,
            @Value("${app.playback-telemetry.kafka.partitions:3}") int partitions,
            @Value("${app.playback-telemetry.kafka.replication-factor:1}") short replicationFactor) {
        return TopicBuilder.name(topic + ".DLT").partitions(partitions).replicas(replicationFactor).build();
    }
}
