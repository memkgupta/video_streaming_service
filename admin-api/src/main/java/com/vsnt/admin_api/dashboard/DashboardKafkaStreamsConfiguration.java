package com.vsnt.admin_api.dashboard;

import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.KStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;

@Configuration
@EnableKafkaStreams
public class DashboardKafkaStreamsConfiguration {
    @Bean
    KStream<String, String> dashboardMediaUpdates(StreamsBuilder streamsBuilder,
                                                  DashboardMediaEventConsumer eventConsumer,
                                                  @Value("${app.dashboard.kafka.topic:media-updates}") String topic) {
        KStream<String, String> updates = streamsBuilder.stream(topic,
                Consumed.with(Serdes.String(), Serdes.String()));
        updates.filter((key, value) -> eventConsumer.supports(value))
                .foreach((key, value) -> eventConsumer.consume(value));
        return updates;
    }
}
