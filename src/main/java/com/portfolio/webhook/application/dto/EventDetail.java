package com.portfolio.webhook.application.dto;

import com.portfolio.webhook.domain.model.EventStatus;

import java.time.Instant;
import java.util.UUID;

public record EventDetail(
        UUID id,
        String idempotencyKey,
        UUID endpointId,
        String eventType,
        String payloadJson,
        EventStatus status,
        String correlationId,
        int attempts,
        int maxAttempts,
        Instant nextAttemptAt,
        String lastError,
        Instant createdAt,
        Instant updatedAt
) {
}
