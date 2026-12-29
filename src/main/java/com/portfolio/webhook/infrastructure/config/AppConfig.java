package com.portfolio.webhook.infrastructure.config;

import com.portfolio.webhook.domain.service.BackoffCalculator;
import com.portfolio.webhook.domain.service.HmacSignatureService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@Configuration
@EnableScheduling
public class AppConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public HmacSignatureService hmacSignatureService() {
        return new HmacSignatureService();
    }

    @Bean
    public BackoffCalculator backoffCalculator(
            @Value("${webhook.worker.base-backoff-ms:1000}") long baseBackoffMs,
            @Value("${webhook.worker.max-backoff-ms:300000}") long maxBackoffMs
    ) {
        return new BackoffCalculator(baseBackoffMs, maxBackoffMs);
    }
}
