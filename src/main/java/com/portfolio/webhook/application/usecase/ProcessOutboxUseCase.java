package com.portfolio.webhook.application.usecase;

import com.portfolio.webhook.domain.model.DeliveryAttempt;
import com.portfolio.webhook.domain.model.DeliveryResult;
import com.portfolio.webhook.domain.model.OutboxEvent;
import com.portfolio.webhook.domain.model.WebhookEndpoint;
import com.portfolio.webhook.domain.model.WebhookEvent;
import com.portfolio.webhook.domain.port.DeliveryAttemptRepository;
import com.portfolio.webhook.domain.port.EventRepository;
import com.portfolio.webhook.domain.port.OutboxEventRepository;
import com.portfolio.webhook.domain.port.RateLimiter;
import com.portfolio.webhook.domain.port.WebhookEndpointRepository;
import com.portfolio.webhook.domain.port.WebhookHttpClient;
import com.portfolio.webhook.domain.service.BackoffCalculator;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

@Service
public class ProcessOutboxUseCase {

    private static final Logger log = LoggerFactory.getLogger(ProcessOutboxUseCase.class);

    private final OutboxEventRepository outboxEventRepository;
    private final EventRepository eventRepository;
    private final WebhookEndpointRepository endpointRepository;
    private final DeliveryAttemptRepository deliveryAttemptRepository;
    private final RateLimiter rateLimiter;
    private final WebhookHttpClient httpClient;
    private final BackoffCalculator backoffCalculator;
    private final MeterRegistry meterRegistry;
    private final Clock clock;
    private final String workerId;
    private final int batchSize;
    private final Duration lockTimeout;
    private final long rateLimitRetryDelayMs;

    public ProcessOutboxUseCase(
            OutboxEventRepository outboxEventRepository,
            EventRepository eventRepository,
            WebhookEndpointRepository endpointRepository,
            DeliveryAttemptRepository deliveryAttemptRepository,
            RateLimiter rateLimiter,
            WebhookHttpClient httpClient,
            BackoffCalculator backoffCalculator,
            MeterRegistry meterRegistry,
            Clock clock,
            @Value("${webhook.worker.id}") String workerId,
            @Value("${webhook.worker.batch-size:10}") int batchSize,
            @Value("${webhook.worker.lock-timeout-seconds:60}") long lockTimeoutSeconds,
            @Value("${webhook.worker.rate-limit-retry-delay-ms:1000}") long rateLimitRetryDelayMs
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventRepository = eventRepository;
        this.endpointRepository = endpointRepository;
        this.deliveryAttemptRepository = deliveryAttemptRepository;
        this.rateLimiter = rateLimiter;
        this.httpClient = httpClient;
        this.backoffCalculator = backoffCalculator;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
        this.workerId = workerId;
        this.batchSize = batchSize;
        this.lockTimeout = Duration.ofSeconds(lockTimeoutSeconds);
        this.rateLimitRetryDelayMs = rateLimitRetryDelayMs;
    }

    public int processBatch() {
        Instant now = clock.instant();
        int recovered = outboxEventRepository.recoverStaleLocks(now.minus(lockTimeout));
        if (recovered > 0) {
            log.warn("Recovered {} stale outbox lock(s)", recovered);
        }

        List<OutboxEvent> claimed = outboxEventRepository.claimNextBatch(workerId, batchSize);
        if (claimed.isEmpty()) {
            return 0;
        }

        for (OutboxEvent outboxEvent : claimed) {
            processSingle(outboxEvent);
        }
        return claimed.size();
    }

    private void processSingle(OutboxEvent outboxEvent) {
        String previousCorrelation = MDC.get("correlationId");
        try {
            WebhookEvent event = eventRepository.findById(outboxEvent.eventId()).orElse(null);
            WebhookEndpoint endpoint = endpointRepository.findById(outboxEvent.endpointId()).orElse(null);

            if (event == null || endpoint == null || !endpoint.active()) {
                int attempts = outboxEvent.attempts() + 1;
                String reason = event == null ? "Event missing" : "Endpoint missing or inactive";
                outboxEventRepository.markDead(outboxEvent.id(), outboxEvent.eventId(), attempts, reason);
                meterRegistry.counter("webhook.delivery.total", "result", "dead").increment();
                log.error("Outbox event marked DEAD: outboxId={}, reason={}", outboxEvent.id(), reason);
                return;
            }

            if (event.correlationId() != null) {
                MDC.put("correlationId", event.correlationId());
            }

            // Redis token bucket rate limit per endpoint (does not consume retry attempts)
            if (!rateLimiter.tryAcquire(endpoint.id().toString(), endpoint.rateLimitPerSecond())) {
                long jitterMs = ThreadLocalRandom.current().nextLong(0, Math.max(1L, rateLimitRetryDelayMs / 2));
                Instant retryAt = clock.instant().plusMillis(rateLimitRetryDelayMs + jitterMs);
                outboxEventRepository.releaseRateLimited(outboxEvent.id(), outboxEvent.eventId(), retryAt);
                meterRegistry.counter("webhook.delivery.total", "result", "rate_limited").increment();
                log.info("Delivery rate-limited, rescheduled without consuming attempt: eventId={}, endpointKey={}, retryAt={}",
                        event.id(), endpoint.endpointKey(), retryAt);
                return;
            }

            int attemptNo = outboxEvent.attempts() + 1;
            int auditAttemptNo = deliveryAttemptRepository.nextAttemptNo(outboxEvent.id());
            DeliveryResult result = httpClient.deliver(endpoint, event, auditAttemptNo);
            meterRegistry.timer("webhook.delivery.duration").record(result.latencyMs(), TimeUnit.MILLISECONDS);

            deliveryAttemptRepository.insert(new DeliveryAttempt(
                    UUID.randomUUID(),
                    outboxEvent.id(),
                    auditAttemptNo,
                    result.httpStatus(),
                    result.latencyMs(),
                    result.responseBody(),
                    result.errorMessage(),
                    clock.instant()
            ));

            if (result.success()) {
                outboxEventRepository.markDelivered(outboxEvent.id(), outboxEvent.eventId());
                meterRegistry.counter("webhook.delivery.total", "result", "delivered").increment();
                log.info("Webhook delivered: eventId={}, attemptNo={}, status={}, latencyMs={}",
                        event.id(), attemptNo, result.httpStatus(), result.latencyMs());
            } else if (result.retryable() && attemptNo < outboxEvent.maxAttempts()) {
                Duration backoff = backoffCalculator.nextDelay(attemptNo);
                Instant nextAttemptAt = clock.instant().plus(backoff);
                String error = summarizeError(result);
                outboxEventRepository.scheduleRetry(outboxEvent.id(), outboxEvent.eventId(), attemptNo, nextAttemptAt, error);
                meterRegistry.counter("webhook.delivery.total", "result", "retry").increment();
                log.warn("Webhook delivery failed (retrying): eventId={}, attemptNo={}/{}, status={}, nextAttemptAt={}, error={}",
                        event.id(), attemptNo, outboxEvent.maxAttempts(), result.httpStatus(), nextAttemptAt, error);
            } else {
                String error = summarizeError(result);
                outboxEventRepository.markDead(outboxEvent.id(), outboxEvent.eventId(), attemptNo, error);
                meterRegistry.counter("webhook.delivery.total", "result", "dead").increment();
                log.error("Webhook moved to DLQ (DEAD): eventId={}, attemptNo={}/{}, retryable={}, status={}, error={}",
                        event.id(), attemptNo, outboxEvent.maxAttempts(), result.retryable(), result.httpStatus(), error);
            }
        } catch (Exception e) {
            int attemptNo = outboxEvent.attempts() + 1;
            String error = "Unexpected worker error: " + e.getMessage();
            if (attemptNo < outboxEvent.maxAttempts()) {
                Instant nextAttemptAt = clock.instant().plus(backoffCalculator.nextDelay(attemptNo));
                outboxEventRepository.scheduleRetry(outboxEvent.id(), outboxEvent.eventId(), attemptNo, nextAttemptAt, error);
                meterRegistry.counter("webhook.delivery.total", "result", "retry").increment();
            } else {
                outboxEventRepository.markDead(outboxEvent.id(), outboxEvent.eventId(), attemptNo, error);
                meterRegistry.counter("webhook.delivery.total", "result", "dead").increment();
            }
            log.error("Unexpected error processing outboxId={}", outboxEvent.id(), e);
        } finally {
            if (previousCorrelation == null) {
                MDC.remove("correlationId");
            } else {
                MDC.put("correlationId", previousCorrelation);
            }
        }
    }

    private String summarizeError(DeliveryResult result) {
        if (result.errorMessage() != null && !result.errorMessage().isBlank()) {
            return result.errorMessage();
        }
        return "HTTP " + result.httpStatus();
    }
}
