package com.portfolio.webhook.application.dto;

public record IngestCommand(
        byte[] rawBody,
        String signatureHeader,
        String timestampHeader,
        String idempotencyKeyHeader,
        String eventTypeHeader,
        String endpointKeyHeader,
        String correlationId
) {
}
