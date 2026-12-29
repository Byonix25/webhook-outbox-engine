package com.portfolio.webhook.domain.service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Pure domain service implementing HMAC-SHA256 webhook signature computation
 * and constant-time verification against {@code <timestamp>.<rawBody>}.
 */
public class HmacSignatureService {

    public static final String SIGNATURE_PREFIX = "sha256=";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    public String computeSignature(String secret, String timestampHeader, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
            mac.init(keySpec);
            mac.update(timestampHeader.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) '.');
            mac.update(rawBody);
            byte[] digest = mac.doFinal();
            return SIGNATURE_PREFIX + HEX_FORMAT.formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", e);
        }
    }

    public VerificationResult verify(
            String secret,
            String signatureHeader,
            String timestampHeader,
            byte[] rawBody,
            Instant now,
            Duration tolerance
    ) {
        if (timestampHeader == null || timestampHeader.isBlank()) {
            return VerificationResult.failure("Missing X-Timestamp header");
        }
        final long epochSeconds;
        try {
            epochSeconds = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException e) {
            return VerificationResult.failure("Invalid X-Timestamp header; expected epoch seconds");
        }

        Instant requestTime = Instant.ofEpochSecond(epochSeconds);
        long skewSeconds = Math.abs(Duration.between(requestTime, now).getSeconds());
        if (skewSeconds > tolerance.getSeconds()) {
            return VerificationResult.failure("X-Timestamp is outside allowed tolerance window");
        }

        if (signatureHeader == null || signatureHeader.isBlank()) {
            return VerificationResult.failure("Missing X-Signature-256 header");
        }

        String normalizedProvided = signatureHeader.trim().toLowerCase();
        if (!normalizedProvided.startsWith(SIGNATURE_PREFIX)) {
            return VerificationResult.failure("Invalid X-Signature-256 format; expected sha256=<hex>");
        }

        String expected = computeSignature(secret, timestampHeader.trim(), rawBody);
        boolean match = MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                normalizedProvided.getBytes(StandardCharsets.UTF_8)
        );
        if (!match) {
            return VerificationResult.failure("Signature verification failed");
        }

        return VerificationResult.success();
    }

    public String deriveIdempotencyKey(String endpointKey, String timestampHeader, byte[] rawBody) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(endpointKey.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
            if (timestampHeader != null) {
                digest.update(timestampHeader.trim().getBytes(StandardCharsets.UTF_8));
            }
            digest.update((byte) ':');
            digest.update(rawBody);
            return "sha256:" + HEX_FORMAT.formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }

    public record VerificationResult(boolean valid, String reason) {
        public static VerificationResult success() {
            return new VerificationResult(true, null);
        }

        public static VerificationResult failure(String reason) {
            return new VerificationResult(false, reason);
        }
    }
}
