package com.portfolio.webhook.application.usecase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.portfolio.webhook.application.dto.IngestCommand;
import com.portfolio.webhook.application.dto.IngestResult;
import com.portfolio.webhook.application.exception.InvalidPayloadException;
import com.portfolio.webhook.application.exception.ResourceNotFoundException;
import com.portfolio.webhook.application.exception.UnauthorizedWebhookException;
import com.portfolio.webhook.domain.model.EventStatus;
import com.portfolio.webhook.domain.model.OutboxEvent;
import com.portfolio.webhook.domain.model.WebhookEndpoint;
import com.portfolio.webhook.domain.model.WebhookEvent;
import com.portfolio.webhook.domain.port.EventRepository;
import com.portfolio.webhook.domain.port.OutboxEventRepository;
import com.portfolio.webhook.domain.port.WebhookEndpointRepository;
import com.portfolio.webhook.domain.service.HmacSignatureService;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class IngestWebhookUseCase {

    private static final Logger log = LoggerFactory.getLogger(IngestWebhookUseCase.class);
    private static final String DEFAULT_ENDPOINT_KEY = "default";

    private final HmacSignatureService signatureService;
    private final WebhookEndpointRepository endpointRepository;
    private final EventRepository eventRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final Clock clock;
    private final String ingestSecret;
    private final Duration timestampTolerance;
    private final int maxPayloadBytes;
    private final int defaultMaxAttempts;

    public IngestWebhookUseCase(
            HmacSignatureService signatureService,
            WebhookEndpointRepository endpointRepository,
            EventRepository eventRepository,
            OutboxEventRepository outboxEventRepository,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            Clock clock,
            @Value("${webhook.security.ingest-secret}") String ingestSecret,
            @Value("${webhook.security.timestamp-tolerance-seconds:300}") long timestampToleranceSeconds,
            @Value("${webhook.security.max-payload-bytes:1048576}") int maxPayloadBytes,
            @Value("${webhook.worker.max-attempts:5}") int defaultMaxAttempts
    ) {
        this.signatureService = signatureService;
        this.endpointRepository = endpointRepository;
        this.eventRepository = eventRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
        this.ingestSecret = ingestSecret;
        this.timestampTolerance = Duration.ofSeconds(timestampToleranceSeconds);
        this.maxPayloadBytes = maxPayloadBytes;
        this.defaultMaxAttempts = defaultMaxAttempts;
    }

    @Transactional
    public IngestResult ingest(IngestCommand command) {
        byte[] rawBody = command.rawBody() == null ? new byte[0] : command.rawBody();
        if (rawBody.length > maxPayloadBytes) {
            throw new InvalidPayloadException("Payload exceeds max allowed size of " + maxPayloadBytes + " bytes");
        }

        // 1. Validate HMAC-SHA256 strictly on raw body bytes BEFORE parsing JSON
        Instant now = clock.instant();
        HmacSignatureService.VerificationResult verification = signatureService.verify(
                ingestSecret,
                command.signatureHeader(),
                command.timestampHeader(),
                rawBody,
                now,
                timestampTolerance
        );
        if (!verification.valid()) {
            meterRegistry.counter("webhook.ingest.total", "result", "unauthorized").increment();
            log.warn("Rejected webhook ingest: reason={}", verification.reason());
            throw new UnauthorizedWebhookException(verification.reason());
        }

        // 2. Parse JSON only after authenticity is verified
        JsonNode jsonNode = parseJson(rawBody);
        String endpointKey = (command.endpointKeyHeader() == null || command.endpointKeyHeader().isBlank())
                ? DEFAULT_ENDPOINT_KEY
                : command.endpointKeyHeader().trim();

        WebhookEndpoint endpoint = endpointRepository.findByEndpointKey(endpointKey)
                .filter(WebhookEndpoint::active)
                .orElseThrow(() -> new ResourceNotFoundException("Active webhook endpoint not found: " + endpointKey));

        String eventType = resolveEventType(command.eventTypeHeader(), jsonNode);
        String idempotencyKey = (command.idempotencyKeyHeader() == null || command.idempotencyKeyHeader().isBlank())
                ? signatureService.deriveIdempotencyKey(endpointKey, command.timestampHeader(), rawBody)
                : command.idempotencyKeyHeader().trim();

        String payloadJson = new String(rawBody, StandardCharsets.UTF_8);
        UUID eventId = UUID.randomUUID();
        WebhookEvent newEvent = new WebhookEvent(
                eventId,
                idempotencyKey,
                endpoint.id(),
                eventType,
                payloadJson,
                EventStatus.PENDING,
                command.correlationId(),
                now,
                now
        );

        // 3. Atomic idempotent insert (ON CONFLICT DO NOTHING) avoids poisoned PG transactions under concurrency
        boolean inserted = eventRepository.insertIfAbsent(newEvent);
        if (!inserted) {
            WebhookEvent existing = eventRepository.findByIdempotencyKey(idempotencyKey)
                    .orElseThrow(() -> new IllegalStateException("Duplicate idempotency_key disappeared: " + idempotencyKey));
            UUID existingOutboxId = outboxEventRepository.findByEventId(existing.id())
                    .map(OutboxEvent::id)
                    .orElse(null);
            meterRegistry.counter("webhook.ingest.total", "result", "duplicate").increment();
            log.info("Duplicate webhook ignored: eventId={}, idempotencyKey={}", existing.id(), idempotencyKey);
            return new IngestResult(
                    existing.id(),
                    existingOutboxId,
                    existing.idempotencyKey(),
                    existing.eventType(),
                    existing.status(),
                    true,
                    existing.createdAt()
            );
        }

        // 4. Transactional Outbox insert in the SAME database transaction
        int maxAttempts = endpoint.maxAttempts() > 0 ? endpoint.maxAttempts() : defaultMaxAttempts;
        UUID outboxId = UUID.randomUUID();
        OutboxEvent outboxEvent = new OutboxEvent(
                outboxId,
                eventId,
                endpoint.id(),
                EventStatus.PENDING,
                0,
                maxAttempts,
                now,
                null,
                null,
                null,
                now,
                now
        );
        outboxEventRepository.insert(outboxEvent);

        meterRegistry.counter("webhook.ingest.total", "result", "accepted").increment();
        log.info("Webhook accepted and queued in outbox: eventId={}, outboxId={}, endpointKey={}, eventType={}",
                eventId, outboxId, endpoint.endpointKey(), eventType);

        return new IngestResult(
                eventId,
                outboxId,
                idempotencyKey,
                eventType,
                EventStatus.PENDING,
                false,
                now
        );
    }

    private JsonNode parseJson(byte[] rawBody) {
        if (rawBody.length == 0) {
            throw new InvalidPayloadException("Request body must not be empty");
        }
        try {
            JsonNode node = objectMapper.readTree(rawBody);
            if (node == null || !node.isObject()) {
                throw new InvalidPayloadException("Webhook payload must be a valid JSON object");
            }
            return node;
        } catch (IOException e) {
            throw new InvalidPayloadException("Webhook payload is not valid JSON");
        }
    }

    private String resolveEventType(String headerValue, JsonNode jsonNode) {
        if (headerValue != null && !headerValue.isBlank()) {
            return headerValue.trim();
        }
        if (jsonNode.hasNonNull("event_type") && jsonNode.get("event_type").isTextual()) {
            return jsonNode.get("event_type").asText();
        }
        if (jsonNode.hasNonNull("type") && jsonNode.get("type").isTextual()) {
            return jsonNode.get("type").asText();
        }
        return "webhook.event";
    }
}
