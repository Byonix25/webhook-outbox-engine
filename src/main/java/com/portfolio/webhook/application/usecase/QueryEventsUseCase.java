package com.portfolio.webhook.application.usecase;

import com.portfolio.webhook.application.dto.EventDetail;
import com.portfolio.webhook.application.dto.PageResult;
import com.portfolio.webhook.application.exception.ResourceNotFoundException;
import com.portfolio.webhook.domain.model.DeliveryAttempt;
import com.portfolio.webhook.domain.model.EventStatus;
import com.portfolio.webhook.domain.model.OutboxEvent;
import com.portfolio.webhook.domain.model.WebhookEvent;
import com.portfolio.webhook.domain.port.DeliveryAttemptRepository;
import com.portfolio.webhook.domain.port.EventRepository;
import com.portfolio.webhook.domain.port.OutboxEventRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class QueryEventsUseCase {

    private final EventRepository eventRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final DeliveryAttemptRepository deliveryAttemptRepository;

    public QueryEventsUseCase(
            EventRepository eventRepository,
            OutboxEventRepository outboxEventRepository,
            DeliveryAttemptRepository deliveryAttemptRepository
    ) {
        this.eventRepository = eventRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.deliveryAttemptRepository = deliveryAttemptRepository;
    }

    public PageResult<EventDetail> listEvents(EventStatus status, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        int offset = safePage * safeSize;

        List<WebhookEvent> events = eventRepository.findAll(status, offset, safeSize);
        long total = eventRepository.count(status);
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / safeSize);

        List<EventDetail> details = events.stream()
                .map(this::toDetail)
                .toList();

        return new PageResult<>(details, safePage, safeSize, total, totalPages);
    }

    public EventDetail getEvent(UUID eventId) {
        WebhookEvent event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));
        return toDetail(event);
    }

    public List<DeliveryAttempt> getAttempts(UUID eventId) {
        eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));
        return deliveryAttemptRepository.findByEventId(eventId);
    }

    private EventDetail toDetail(WebhookEvent event) {
        OutboxEvent outbox = outboxEventRepository.findByEventId(event.id()).orElse(null);
        return new EventDetail(
                event.id(),
                event.idempotencyKey(),
                event.endpointId(),
                event.eventType(),
                event.payloadJson(),
                event.status(),
                event.correlationId(),
                outbox != null ? outbox.attempts() : 0,
                outbox != null ? outbox.maxAttempts() : 0,
                outbox != null ? outbox.nextAttemptAt() : null,
                outbox != null ? outbox.lastError() : null,
                event.createdAt(),
                event.updatedAt()
        );
    }
}
