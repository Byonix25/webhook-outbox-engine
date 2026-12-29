package com.portfolio.webhook.domain.port;

import com.portfolio.webhook.domain.model.DeliveryAttempt;

import java.util.List;
import java.util.UUID;

public interface DeliveryAttemptRepository {

    void insert(DeliveryAttempt attempt);

    int nextAttemptNo(UUID outboxEventId);

    List<DeliveryAttempt> findByEventId(UUID eventId);
}
