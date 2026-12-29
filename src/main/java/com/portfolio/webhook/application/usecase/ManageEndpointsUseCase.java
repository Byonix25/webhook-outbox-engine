package com.portfolio.webhook.application.usecase;

import com.portfolio.webhook.domain.model.WebhookEndpoint;
import com.portfolio.webhook.domain.port.WebhookEndpointRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ManageEndpointsUseCase {

    private final WebhookEndpointRepository endpointRepository;
    private final Clock clock;

    public ManageEndpointsUseCase(WebhookEndpointRepository endpointRepository, Clock clock) {
        this.endpointRepository = endpointRepository;
        this.clock = clock;
    }

    public List<WebhookEndpoint> listAll() {
        return endpointRepository.findAll();
    }

    public WebhookEndpoint create(
            String endpointKey,
            String name,
            String targetUrl,
            String signingSecret,
            int rateLimitPerSecond,
            int maxAttempts
    ) {
        Instant now = clock.instant();
        WebhookEndpoint endpoint = new WebhookEndpoint(
                UUID.randomUUID(),
                endpointKey.trim(),
                name.trim(),
                targetUrl.trim(),
                signingSecret,
                rateLimitPerSecond,
                maxAttempts,
                true,
                now,
                now
        );
        return endpointRepository.save(endpoint);
    }
}
