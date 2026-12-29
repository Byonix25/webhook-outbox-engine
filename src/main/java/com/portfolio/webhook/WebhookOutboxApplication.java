package com.portfolio.webhook;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class WebhookOutboxApplication {

    public static void main(String[] args) {
        SpringApplication.run(WebhookOutboxApplication.class, args);
    }
}
