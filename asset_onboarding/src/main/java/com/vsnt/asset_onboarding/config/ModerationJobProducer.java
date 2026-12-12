package com.vsnt.asset_onboarding.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsnt.common_lib.dtos.ModerationJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

@Service
public class ModerationJobProducer {
    private static final Logger log = LoggerFactory.getLogger(ModerationJobProducer.class);

    private final RabbitTemplate template;
    private final ObjectMapper objectMapper = new ObjectMapper();
    public ModerationJobProducer(RabbitTemplate template) {
        this.template = template;
    }
    public void sendMessage(ModerationJob job)
    {
        try{
            template.convertAndSend(
                    RabbitMQConfig.MODERATION_JOBS,objectMapper.writeValueAsString(
                            job
                    )
            );
            log.info("Sent moderation job for media {} (asset {}) to queue {}",
                    job.getJob_id(), job.getAsset_id(), RabbitMQConfig.MODERATION_JOBS);
        }
        catch (AmqpException e)
        {
            log.error("Failed to send moderation job for media {} (asset {})",
                    job.getJob_id(), job.getAsset_id(), e);
           throw new RuntimeException(
                   e.getMessage()
           );
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize moderation job for media {} (asset {})",
                    job.getJob_id(), job.getAsset_id(), e);
            throw new RuntimeException(e);
        }
    }
}
