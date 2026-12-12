package com.q4labs.event_service.config;

import com.vsnt.common_lib.security.WebhookCallbackUrlPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WebhookPolicyConfiguration {
    @Bean
    WebhookCallbackUrlPolicy webhookCallbackUrlPolicy() {
        return new WebhookCallbackUrlPolicy();
    }
}
