package rw.lexora.identity.security;

import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * Counts in Redis so every backend instance shares one count and a restart does not reset it. If Redis cannot be reached
 * the count falls back to this server's memory (never "allow everything"), and {@link #degraded()} says so for the status page.
 */
public class ResilientRateCounter implements RateCounter {
    private static final Logger log = LoggerFactory.getLogger(ResilientRateCounter.class);
    private static final DefaultRedisScript<Long> COUNT = new DefaultRedisScript<>(
            "local c = redis.call('INCR', KEYS[1]) if c == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end return c", Long.class);

    private final StringRedisTemplate redis; // null: no Redis in this setup
    private final MemoryRateCounter memory = new MemoryRateCounter();
    private volatile long failedAt;

    public ResilientRateCounter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public long hit(String key, int windowSeconds) {
        if (redis != null) {
            try {
                Long n = redis.execute(COUNT, List.of("rl:" + key), String.valueOf(windowSeconds));
                if (n != null) {
                    if (failedAt != 0) log.info("Rate limiting is back on Redis");
                    failedAt = 0;
                    return n;
                }
            } catch (RuntimeException e) {
                if (failedAt == 0) log.warn("Redis is not reachable, so rate limits are counted in this server's memory only: {}", e.toString());
                failedAt = System.currentTimeMillis();
            }
        }
        return memory.hit(key, windowSeconds);
    }

    public boolean usesRedis() { return redis != null; }

    /** True when Redis was tried in the last minute and failed. */
    public boolean degraded() { return redis != null && failedAt != 0 && System.currentTimeMillis() - failedAt < Duration.ofMinutes(1).toMillis(); }
}
