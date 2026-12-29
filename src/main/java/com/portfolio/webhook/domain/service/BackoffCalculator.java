package com.portfolio.webhook.domain.service;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

/**
 * Exponential backoff with jitter (equal jitter in [0.5, 1.0) of capped exponential delay).
 */
public class BackoffCalculator {

    private final long baseDelayMs;
    private final long maxDelayMs;
    private final DoubleSupplier randomFactorSupplier;

    public BackoffCalculator(long baseDelayMs, long maxDelayMs) {
        this(baseDelayMs, maxDelayMs, () -> ThreadLocalRandom.current().nextDouble());
    }

    public BackoffCalculator(long baseDelayMs, long maxDelayMs, DoubleSupplier randomFactorSupplier) {
        if (baseDelayMs <= 0 || maxDelayMs < baseDelayMs) {
            throw new IllegalArgumentException("Invalid backoff bounds: base=" + baseDelayMs + ", max=" + maxDelayMs);
        }
        this.baseDelayMs = baseDelayMs;
        this.maxDelayMs = maxDelayMs;
        this.randomFactorSupplier = randomFactorSupplier;
    }

    public Duration nextDelay(int attemptNumber) {
        int exponent = Math.max(0, attemptNumber - 1);
        double raw = baseDelayMs * Math.pow(2.0, Math.min(exponent, 30));
        long capped = (long) Math.min(raw, maxDelayMs);
        double jitterFactor = 0.5 + (clamp01(randomFactorSupplier.getAsDouble()) * 0.5);
        long withJitter = Math.max(1L, Math.round(capped * jitterFactor));
        return Duration.ofMillis(withJitter);
    }

    private static double clamp01(double value) {
        if (value < 0.0) {
            return 0.0;
        }
        return Math.min(value, 1.0);
    }
}
