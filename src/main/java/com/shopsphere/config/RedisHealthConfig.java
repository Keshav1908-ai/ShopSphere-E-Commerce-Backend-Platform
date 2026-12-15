package com.shopsphere.config;

import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * Replaces Spring Boot's Redis health indicator, which parses the INFO command output as a
 * Java properties file. Native Windows Redis builds report a Windows executable path in INFO,
 * whose backslashes break that parser ("Malformed \\uxxxx encoding"). A PING is sufficient and
 * works on every platform. The bean name makes Boot's auto-configured indicator back off.
 */
@Configuration
public class RedisHealthConfig {

    @Bean(name = "redisHealthIndicator")
    public HealthIndicator redisHealthIndicator(RedisConnectionFactory connectionFactory) {
        return new AbstractHealthIndicator("Redis health check failed") {
            @Override
            protected void doHealthCheck(Health.Builder builder) {
                try (RedisConnection connection = connectionFactory.getConnection()) {
                    builder.up().withDetail("ping", connection.ping());
                }
            }
        };
    }
}
