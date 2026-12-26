package com.neora.httpguard;

import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

public final class RedisAttemptLimiter implements AttemptLimiter {
    private final StringRedisTemplate redis;
    // Single-key Lua gives atomic increment+expiry across gateway/auth replicas.
    // First request starts the window; denied attempts never extend its TTL.
    private static final DefaultRedisScript<List> SCRIPT = new DefaultRedisScript<>("""
        local count = tonumber(redis.call('GET', KEYS[1]) or '0')
        if count >= tonumber(ARGV[1]) then
            return {0, math.max(1, redis.call('TTL', KEYS[1]))}
        end
        count = redis.call('INCR', KEYS[1])
        if count == 1 or redis.call('TTL', KEYS[1]) < 0 then
            redis.call('EXPIRE', KEYS[1], ARGV[2])
        end
        return {1, math.max(1, redis.call('TTL', KEYS[1]))}
        """, List.class);

    public RedisAttemptLimiter(StringRedisTemplate redis) { this.redis = redis; }
    @Override public Decision acquire(String key, int limit, int windowSeconds) {
        List<?> result = redis.execute(SCRIPT, List.of(key), String.valueOf(limit), String.valueOf(windowSeconds));
        if (result == null || result.size() != 2) throw new IllegalStateException("Rate-limit store unavailable");
        return new Decision(((Number) result.get(0)).longValue() == 1, ((Number) result.get(1)).longValue());
    }
}
