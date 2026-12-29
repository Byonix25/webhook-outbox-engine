package com.portfolio.webhook.domain.model;

import java.time.Instant;
import java.util.UUID;

public record OutboxEvent(
        UUID id,
        UUID eventId,
        UUID endpointId,
        EventStatus status,
        int attempts,
        int maxAttempts,
        Instant nextAttemptAt,
        String lockedBy,
        Instant lockedAt,
        String lastError,
        Instant createdAt,
        Instant updatedAt
) {
}
