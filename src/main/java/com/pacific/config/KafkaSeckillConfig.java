package com.pacific.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
@EnableKafka
@ConditionalOnProperty(name = "pacific.seckill.queue.type", havingValue = "kafka")
public class KafkaSeckillConfig {

    @Bean
    public NewTopic voucherOrderTopic(@Value("${pacific.seckill.queue.kafka.topic:voucher-orders}") String topic) {
        return TopicBuilder.name(topic)
                .partitions(6)
                .replicas(1)
                .build();
    }
}
