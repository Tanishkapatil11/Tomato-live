package com.tomatolive.config;

import org.springframework.amqp.core.Queue;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@EnableConfigurationProperties(AppProperties.class)
public class InfrastructureConfig {

    public static final String DISPATCH_QUEUE = "tomato.dispatch";

    @Bean
    @Profile("!test")
    Queue dispatchQueue() {
        return new Queue(DISPATCH_QUEUE, true);
    }
}
