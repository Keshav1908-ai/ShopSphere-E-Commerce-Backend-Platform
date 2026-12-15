package com.shopsphere.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@Configuration
@EnableScheduling
public class CoreConfig {

    /** Injected everywhere time is needed, so that tests can control it. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
