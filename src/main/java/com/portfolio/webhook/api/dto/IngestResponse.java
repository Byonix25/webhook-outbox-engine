package com.portfolio.webhook.api.dto;

import com.portfolio.webhook.domain.model.EventStatus;

import java.time.Instant;
import java.util.UUID;

public record IngestResponse(
        UUID eventId,
        UUID outboxEventId,
        String idempotencyKey,
        String eventType,
        EventStatus status,
        boolean duplicate,
        Instant createdAt
) {
}
