package com.portfolio.webhook.infrastructure.http;

import com.portfolio.webhook.domain.model.DeliveryResult;
import com.portfolio.webhook.domain.model.WebhookEndpoint;
import com.portfolio.webhook.domain.model.WebhookEvent;
import com.portfolio.webhook.domain.port.WebhookHttpClient;
import com.portfolio.webhook.domain.service.HmacSignatureService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Clock;

@Component
public class RestClientWebhookHttpClient implements WebhookHttpClient {

    private final RestClient restClient;
    private final HmacSignatureService signatureService;
    private final Clock clock;
    private final int maxResponseBodyBytes;

    public RestClientWebhookHttpClient(
            RestClient webhookRestClient,
            HmacSignatureService signatureService,
            Clock clock,
            @Value("${webhook.http.max-response-body-bytes:4096}") int maxResponseBodyBytes
    ) {
        this.restClient = webhookRestClient;
        this.signatureService = signatureService;
        this.clock = clock;
        this.maxResponseBodyBytes = maxResponseBodyBytes;
    }

    @Override
    public DeliveryResult deliver(WebhookEndpoint endpoint, WebhookEvent event, int attemptNo) {
        byte[] payloadBytes = event.payloadJson().getBytes(StandardCharsets.UTF_8);
        String timestamp = String.valueOf(clock.instant().getEpochSecond());
        String signature = signatureService.computeSignature(endpoint.signingSecret(), timestamp, payloadBytes);

        long startNanos = System.nanoTime();
        try {
            return restClient.post()
                    .uri(endpoint.targetUrl())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Webhook-Event-Id", event.id().toString())
                    .header("X-Webhook-Event-Type", event.eventType())
                    .header("X-Webhook-Attempt", String.valueOf(attemptNo))
                    .header("X-Timestamp", timestamp)
                    .header("X-Signature-256", signature)
                    .header("X-Correlation-Id", event.correlationId() != null ? event.correlationId() : event.id().toString())
                    .body(payloadBytes)
                    .exchange((request, response) -> {
                        long latencyMs = elapsedMs(startNanos);
                        int status = response.getStatusCode().value();
                        String body = readTruncatedBody(response.getBody().readNBytes(maxResponseBodyBytes + 1));

                        if (status >= 200 && status < 300) {
                            return DeliveryResult.delivered(status, latencyMs, body);
                        }
                        if (status == 429 || status >= 500) {
                            return DeliveryResult.retryableFailure(status, latencyMs, body, "Target returned HTTP " + status);
                        }
                        return DeliveryResult.permanentFailure(status, latencyMs, body, "Non-retryable client error HTTP " + status);
                    });
        } catch (ResourceAccessException e) {
            long latencyMs = elapsedMs(startNanos);
            return DeliveryResult.retryableFailure(null, latencyMs, null, "Network/timeout error: " + e.getMessage());
        } catch (Exception e) {
            long latencyMs = elapsedMs(startNanos);
            return DeliveryResult.retryableFailure(null, latencyMs, null, "HTTP client error: " + e.getMessage());
        }
    }

    private String readTruncatedBody(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        int length = Math.min(bytes.length, maxResponseBodyBytes);
        String body = new String(bytes, 0, length, StandardCharsets.UTF_8);
        return bytes.length > maxResponseBodyBytes ? body + "...[truncated]" : body;
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }
}
