package com.lxr.gdap.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Redis template configuration enabled conditionally via gdap.redis.enabled.
 */
@Configuration
public class RedisConfig {

    /**
     * Create StringRedisTemplate bean only when Redis support is enabled and a connection factory is present.
     */
    @Bean
    @ConditionalOnBean(RedisConnectionFactory.class)
    @ConditionalOnProperty(prefix = "gdap.redis", name = "enabled", havingValue = "true")
    public StringRedisTemplate gdapStringRedisTemplate(RedisConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }
}
