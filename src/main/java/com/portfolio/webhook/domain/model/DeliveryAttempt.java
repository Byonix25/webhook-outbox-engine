package com.portfolio.webhook.domain.model;

import java.time.Instant;
import java.util.UUID;

public record DeliveryAttempt(
        UUID id,
        UUID outboxEventId,
        int attemptNo,
        Integer httpStatus,
        long latencyMs,
        String responseBody,
        String errorMessage,
        Instant createdAt
) {
}
