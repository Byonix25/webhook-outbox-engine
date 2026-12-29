package com.portfolio.webhook.application.usecase;

import com.portfolio.webhook.application.dto.EventDetail;
import com.portfolio.webhook.application.exception.InvalidStateException;
import com.portfolio.webhook.application.exception.ResourceNotFoundException;
import com.portfolio.webhook.domain.model.WebhookEvent;
import com.portfolio.webhook.domain.port.EventRepository;
import com.portfolio.webhook.domain.port.OutboxEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
public class ReplayEventUseCase {

    private static final Logger log = LoggerFactory.getLogger(ReplayEventUseCase.class);

    private final EventRepository eventRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final QueryEventsUseCase queryEventsUseCase;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    public ReplayEventUseCase(
            EventRepository eventRepository,
            OutboxEventRepository outboxEventRepository,
            QueryEventsUseCase queryEventsUseCase,
            MeterRegistry meterRegistry,
            Clock clock
    ) {
        this.eventRepository = eventRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.queryEventsUseCase = queryEventsUseCase;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Transactional
    public EventDetail replay(UUID eventId) {
        WebhookEvent event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));

        if (!event.status().canReplay()) {
            throw new InvalidStateException(
                    "Only DEAD or FAILED events can be replayed. Current status: " + event.status()
            );
        }

        boolean replayed = outboxEventRepository.replayEvent(eventId, clock.instant());
        if (!replayed) {
            throw new InvalidStateException("Event could not be replayed because its status changed concurrently");
        }

        meterRegistry.counter("webhook.replay.total").increment();
        log.info("Event manually re-queued for replay: eventId={}, previousStatus={}", eventId, event.status());
        return queryEventsUseCase.getEvent(eventId);
    }
}
