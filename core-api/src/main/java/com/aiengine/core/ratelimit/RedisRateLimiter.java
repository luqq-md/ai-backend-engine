package com.aiengine.core.ratelimit;

import com.aiengine.core.config.RateLimitProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class RedisRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

    // Atomic Redis Lua script: increments counter and guarantees TTL is always set
    private static final String FIXED_WINDOW_LUA = """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))
            end
            local ttl = redis.call('TTL', KEYS[1])
            if ttl < 0 then
                redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))
                ttl = tonumber(ARGV[1])
            end
            return {current, ttl}
            """;

    private final StringRedisTemplate redisTemplate;
    private final RateLimitProperties props;
    @SuppressWarnings("rawtypes")
    private final DefaultRedisScript<List> rateLimitScript;

    public RedisRateLimiter(StringRedisTemplate redisTemplate, RateLimitProperties props) {
        this.redisTemplate = redisTemplate;
        this.props = props;
        this.rateLimitScript = new DefaultRedisScript<>(FIXED_WINDOW_LUA, List.class);
    }

    public record Decision(
            boolean allowed,
            int limit,
            int remaining,
            long retryAfterSeconds
    ) {
    }

    public Decision check(String clientKey) {
        if (!props.enabled()) {
            return new Decision(true, props.maxRequests(), props.maxRequests(), 0);
        }

        String redisKey = "ratelimit:ai:" + clientKey;
        try {
            List<?> result = redisTemplate.execute(
                    rateLimitScript,
                    List.of(redisKey),
                    String.valueOf(props.windowSeconds())
            );

            if (result == null || result.size() < 2) {
                return new Decision(true, props.maxRequests(), props.maxRequests(), 0);
            }

            long currentCount = ((Number) result.get(0)).longValue();
            long ttlSeconds = Math.max(1L, ((Number) result.get(1)).longValue());
            boolean allowed = currentCount <= props.maxRequests();
            int remaining = (int) Math.max(0L, props.maxRequests() - currentCount);

            return new Decision(allowed, props.maxRequests(), remaining, allowed ? 0 : ttlSeconds);
        } catch (Exception ex) {
            // Fail-open: never take down the AI API if Redis blips
            log.warn("Redis rate-limiter unavailable (failing open for key={}): {}", clientKey, ex.getMessage());
            return new Decision(true, props.maxRequests(), props.maxRequests(), 0);
        }
    }
}
