package com.shalvi.ratelimiter.service;

import com.shalvi.ratelimiter.model.RateLimitResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * Fixed Window Rate Limiter using Redis + atomic Lua script.
 *
 * Redis key: rate_limit:{clientId}:{endpoint}:{windowEpoch}
 *
 * Algorithm:
 *  - Divide time into fixed windows of windowSizeSeconds
 *  - Atomically INCR counter; SET TTL on first request in window
 *  - counter <= limit → ALLOW, else → DENY
 *
 * Fails open on Redis error (never block traffic due to infra failure).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FixedWindowRateLimiterService {

    private final StringRedisTemplate redisTemplate;

    @Value("${rate-limiter.limit:100}")
    private long limit;

    @Value("${rate-limiter.window-size-seconds:60}")
    private long windowSizeSeconds;

    private static final String LUA_SCRIPT = """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """;

    private final DefaultRedisScript<Long> redisScript = new DefaultRedisScript<>(LUA_SCRIPT, Long.class);

    public RateLimitResult checkRateLimit(String clientId, String endpoint) {
        long windowStart = getCurrentWindowStart();
        String key = String.format("rate_limit:%s:%s:%d", clientId, endpoint, windowStart);
        long resetAt = windowStart + windowSizeSeconds;

        try {
            Long count = redisTemplate.execute(redisScript, List.of(key), String.valueOf(windowSizeSeconds));
            if (count == null) {
                log.error("Redis returned null for key: {}. Failing open.", key);
                return buildResult(clientId, endpoint, true, limit, resetAt);
            }
            boolean allowed = count <= limit;
            long remaining = Math.max(0, limit - count);
            log.debug("Rate limit check: clientId={}, endpoint={}, count={}, allowed={}", clientId, endpoint, count, allowed);
            return buildResult(clientId, endpoint, allowed, remaining, resetAt);
        } catch (Exception e) {
            log.error("Redis error for key: {}. Failing open.", key, e);
            return buildResult(clientId, endpoint, true, limit, resetAt);
        }
    }

    private long getCurrentWindowStart() {
        long now = Instant.now().getEpochSecond();
        return (now / windowSizeSeconds) * windowSizeSeconds;
    }

    private RateLimitResult buildResult(String clientId, String endpoint, boolean allowed, long remaining, long resetAt) {
        return RateLimitResult.builder()
                .allowed(allowed).remaining(remaining)
                .resetAtEpoch(resetAt).clientId(clientId).endpoint(endpoint)
                .build();
    }
}
