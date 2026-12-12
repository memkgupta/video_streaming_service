package com.vsnt.user.config;

import com.vsnt.common_lib.dtos.notifications.NotificationQueueConstants;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration
public class RabbitMQConfig {
    @Bean
    public MessageConverter rabbitMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public DirectExchange notificationExchange() {
        return new DirectExchange(NotificationQueueConstants.EXCHANGE);
    }

    @Bean
    public Queue emailOtpQueue() {
        return QueueBuilder.durable(NotificationQueueConstants.EMAIL_OTP_QUEUE)
                .withArguments(Map.of(
                        "x-dead-letter-exchange", NotificationQueueConstants.DEAD_LETTER_EXCHANGE,
                        "x-dead-letter-routing-key", NotificationQueueConstants.EMAIL_OTP_DLQ))
                .build();
    }

    @Bean
    public Binding emailOtpBinding(DirectExchange notificationExchange, Queue emailOtpQueue) {
        return BindingBuilder.bind(emailOtpQueue)
                .to(notificationExchange)
                .with(NotificationQueueConstants.EMAIL_OTP_ROUTING_KEY);
    }
}
