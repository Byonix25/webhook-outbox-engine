package com.portfolio.webhook.domain.port;

import com.portfolio.webhook.domain.model.EventStatus;
import com.portfolio.webhook.domain.model.WebhookEvent;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EventRepository {

    /**
     * Atomically inserts an event using {@code ON CONFLICT (idempotency_key) DO NOTHING}.
     * Returns {@code true} if the row was newly inserted, {@code false} if an event with the same
     * {@code idempotency_key} already existed.
     */
    boolean insertIfAbsent(WebhookEvent event);

    Optional<WebhookEvent> findById(UUID id);

    Optional<WebhookEvent> findByIdempotencyKey(String idempotencyKey);

    List<WebhookEvent> findAll(EventStatus status, int offset, int limit);

    long count(EventStatus status);

    void updateStatus(UUID eventId, EventStatus status);
}
