package com.portfolio.webhook.domain.port;

import com.portfolio.webhook.domain.model.EventStatus;
import com.portfolio.webhook.domain.model.OutboxEvent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OutboxEventRepository {

    void insert(OutboxEvent outboxEvent);

    Optional<OutboxEvent> findByEventId(UUID eventId);

    List<OutboxEvent> claimNextBatch(String workerId, int batchSize);

    int recoverStaleLocks(Instant staleBefore);

    void markDelivered(UUID outboxEventId, UUID eventId);

    void scheduleRetry(UUID outboxEventId, UUID eventId, int attempts, Instant nextAttemptAt, String lastError);

    void markDead(UUID outboxEventId, UUID eventId, int attempts, String lastError);

    void releaseRateLimited(UUID outboxEventId, UUID eventId, Instant nextAttemptAt);

    boolean replayEvent(UUID eventId, Instant nextAttemptAt);

    void updateEventStatus(UUID eventId, EventStatus status);
}
