package com.portfolio.webhook.api.controller;

import com.portfolio.webhook.api.dto.IngestResponse;
import com.portfolio.webhook.application.dto.IngestCommand;
import com.portfolio.webhook.application.dto.IngestResult;
import com.portfolio.webhook.application.usecase.IngestWebhookUseCase;
import com.portfolio.webhook.infrastructure.observability.CorrelationIdFilter;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/webhooks")
public class WebhookIngestController {

    private final IngestWebhookUseCase ingestWebhookUseCase;

    public WebhookIngestController(IngestWebhookUseCase ingestWebhookUseCase) {
        this.ingestWebhookUseCase = ingestWebhookUseCase;
    }

    /**
     * Receives raw request body bytes to guarantee HMAC-SHA256 verification happens
     * before any JSON parsing or re-serialization.
     */
    @PostMapping(value = "/ingest", consumes = MediaType.ALL_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<IngestResponse> ingest(
            @RequestBody(required = false) byte[] rawBody,
            @RequestHeader(value = "X-Signature-256", required = false) String signature,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "X-Event-Type", required = false) String eventType,
            @RequestHeader(value = "X-Endpoint-Key", required = false) String endpointKey
    ) {
        IngestCommand command = new IngestCommand(
                rawBody == null ? new byte[0] : rawBody,
                signature,
                timestamp,
                idempotencyKey,
                eventType,
                endpointKey,
                MDC.get(CorrelationIdFilter.MDC_CORRELATION_ID)
        );
        IngestResult result = ingestWebhookUseCase.ingest(command);
        IngestResponse response = new IngestResponse(
                result.eventId(),
                result.outboxEventId(),
                result.idempotencyKey(),
                result.eventType(),
                result.status(),
                result.duplicate(),
                result.createdAt()
        );
        HttpStatus status = result.duplicate() ? HttpStatus.OK : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status).body(response);
    }
}
