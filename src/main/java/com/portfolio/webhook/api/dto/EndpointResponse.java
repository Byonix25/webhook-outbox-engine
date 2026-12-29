package com.portfolio.webhook.api.dto;

import com.portfolio.webhook.domain.model.WebhookEndpoint;

import java.time.Instant;
import java.util.UUID;

public record EndpointResponse(
        UUID id,
        String endpointKey,
        String name,
        String targetUrl,
        int rateLimitPerSecond,
        int maxAttempts,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
    public static EndpointResponse from(WebhookEndpoint endpoint) {
        return new EndpointResponse(
                endpoint.id(),
                endpoint.endpointKey(),
                endpoint.name(),
                endpoint.targetUrl(),
                endpoint.rateLimitPerSecond(),
                endpoint.maxAttempts(),
                endpoint.active(),
                endpoint.createdAt(),
                endpoint.updatedAt()
        );
    }
}
