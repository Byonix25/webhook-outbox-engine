package com.portfolio.webhook.domain.model;

import java.time.Instant;
import java.util.UUID;

public record WebhookEvent(
        UUID id,
        String idempotencyKey,
        UUID endpointId,
        String eventType,
        String payloadJson,
        EventStatus status,
        String correlationId,
        Instant createdAt,
        Instant updatedAt
) {
}
