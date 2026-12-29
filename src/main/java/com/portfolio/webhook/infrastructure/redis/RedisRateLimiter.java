package com.portfolio.webhook.infrastructure.redis;

import com.portfolio.webhook.domain.port.RateLimiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Atomic Redis token-bucket rate limiter executed via Lua script.
 * Fails open if Redis is temporarily unreachable to prevent total delivery stalls.
 */
@Component
public class RedisRateLimiter implements RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);
    private static final String KEY_PREFIX = "webhook:ratelimit:";

    private static final DefaultRedisScript<Long> TOKEN_BUCKET_SCRIPT = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local refill_rate = tonumber(ARGV[2])
            local now_ms = tonumber(ARGV[3])
            local requested = tonumber(ARGV[4])

            local data = redis.call('HMGET', key, 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local last_ts = tonumber(data[2])

            if tokens == nil then
                tokens = capacity
                last_ts = now_ms
            else
                local elapsed_sec = math.max(0, now_ms - last_ts) / 1000.0
                tokens = math.min(capacity, tokens + (elapsed_sec * refill_rate))
                last_ts = now_ms
            end

            local allowed = 0
            if tokens >= requested then
                tokens = tokens - requested
                allowed = 1
            end

            local ttl_sec = math.ceil((capacity / refill_rate) * 2)
            if ttl_sec < 10 then
                ttl_sec = 10
            end

            redis.call('HMSET', key, 'tokens', tokens, 'ts', last_ts)
            redis.call('EXPIRE', key, ttl_sec)
            return allowed
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    public RedisRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public boolean tryAcquire(String key, int tokensPerSecond) {
        int rate = Math.max(1, tokensPerSecond);
        String redisKey = KEY_PREFIX + key;
        long nowMs = System.currentTimeMillis();
        try {
            Long result = redisTemplate.execute(
                    TOKEN_BUCKET_SCRIPT,
                    List.of(redisKey),
                    String.valueOf(rate),
                    String.valueOf(rate),
                    String.valueOf(nowMs),
                    "1"
            );
            return result != null && result == 1L;
        } catch (Exception e) {
            log.warn("Redis rate limiter unavailable for key={}, failing open: {}", key, e.getMessage());
            return true;
        }
    }
}
