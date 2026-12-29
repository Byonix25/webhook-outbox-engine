package com.portfolio.webhook.domain.model;

import java.time.Instant;
import java.util.UUID;

public record WebhookEndpoint(
        UUID id,
        String endpointKey,
        String name,
        String targetUrl,
        String signingSecret,
        int rateLimitPerSecond,
        int maxAttempts,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
}
