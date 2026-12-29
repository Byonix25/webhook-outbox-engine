package com.portfolio.webhook.domain.port;

public interface RateLimiter {

    /**
     * Attempts to acquire one token for the given endpoint key.
     *
     * @param key                unique identifier (e.g. endpoint UUID)
     * @param tokensPerSecond    sustained rate and bucket capacity
     * @return {@code true} if allowed, {@code false} if rate-limited
     */
    boolean tryAcquire(String key, int tokensPerSecond);
}
