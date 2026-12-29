package com.portfolio.webhook.domain.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class HmacSignatureServiceTest {

    private static final String SECRET = "whsec_unit_test_secret";
    private final HmacSignatureService service = new HmacSignatureService();

    @Test
    void shouldVerifyValidSignatureOnExactRawBytes() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        String ts = String.valueOf(now.getEpochSecond());
        byte[] rawBody = "{ \"event_type\" : \"order.paid\", \"amount\": 100 }".getBytes(StandardCharsets.UTF_8);
        String signature = service.computeSignature(SECRET, ts, rawBody);

        var result = service.verify(SECRET, signature, ts, rawBody, now, Duration.ofSeconds(300));
        assertThat(result.valid()).isTrue();
    }

    @Test
    void shouldRejectWhenBodyWhitespaceDiffersEvenIfJsonEquivalent() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        String ts = String.valueOf(now.getEpochSecond());
        byte[] original = "{ \"a\": 1 }".getBytes(StandardCharsets.UTF_8);
        byte[] reserialized = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        String signature = service.computeSignature(SECRET, ts, original);

        var result = service.verify(SECRET, signature, ts, reserialized, now, Duration.ofSeconds(300));
        assertThat(result.valid()).isFalse();
        assertThat(result.reason()).contains("Signature verification failed");
    }

    @Test
    void shouldRejectExpiredTimestampOutsideTolerance() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        String expiredTs = String.valueOf(now.minusSeconds(301).getEpochSecond());
        byte[] rawBody = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        String signature = service.computeSignature(SECRET, expiredTs, rawBody);

        var result = service.verify(SECRET, signature, expiredTs, rawBody, now, Duration.ofSeconds(300));
        assertThat(result.valid()).isFalse();
        assertThat(result.reason()).contains("tolerance");
    }

    @Test
    void shouldRejectInvalidSignaturePrefixOrMissingHeader() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        String ts = String.valueOf(now.getEpochSecond());
        byte[] rawBody = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);

        assertThat(service.verify(SECRET, null, ts, rawBody, now, Duration.ofSeconds(300)).valid()).isFalse();
        assertThat(service.verify(SECRET, "deadbeef", ts, rawBody, now, Duration.ofSeconds(300)).valid()).isFalse();
    }

    @Test
    void shouldDeriveDeterministicIdempotencyKey() {
        byte[] rawBody = "{\"id\":42}".getBytes(StandardCharsets.UTF_8);
        String k1 = service.deriveIdempotencyKey("default", "1700000000", rawBody);
        String k2 = service.deriveIdempotencyKey("default", "1700000000", rawBody);
        String k3 = service.deriveIdempotencyKey("default", "1700000001", rawBody);

        assertThat(k1).isEqualTo(k2).startsWith("sha256:");
        assertThat(k1).isNotEqualTo(k3);
    }
}
