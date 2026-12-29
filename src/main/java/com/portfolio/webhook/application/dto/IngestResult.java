package com.portfolio.webhook.application.dto;

import com.portfolio.webhook.domain.model.EventStatus;

import java.time.Instant;
import java.util.UUID;

public record IngestResult(
        UUID eventId,
        UUID outboxEventId,
        String idempotencyKey,
        String eventType,
        EventStatus status,
        boolean duplicate,
        Instant createdAt
) {
}
