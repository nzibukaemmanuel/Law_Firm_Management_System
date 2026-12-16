package rw.lexora.identity.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import rw.lexora.support.ApiTestBase;

/** Two servers share one count through Redis, and a Redis outage falls back to memory instead of letting everything through. */
class RedisRateCounterIntegrationTest extends ApiTestBase {
    @Autowired StringRedisTemplate redis;

    @Test
    void twoInstancesShareOneCount() {
        String key = "test|" + UUID.randomUUID();
        var a = new ResilientRateCounter(redis);
        var b = new ResilientRateCounter(redis);
        assertThat(a.hit(key, 60)).isEqualTo(1);
        assertThat(b.hit(key, 60)).isEqualTo(2);
        assertThat(a.hit(key, 60)).isEqualTo(3);
        assertThat(a.degraded()).isFalse();
        assertThat(redis.getExpire("rl:" + key)).isBetween(1L, 60L); // the count ends by itself
    }

    @Test
    void whenRedisIsDownTheCountFallsBackToMemoryAndIsReported() {
        var factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost", 1),
                LettuceClientConfiguration.builder().commandTimeout(java.time.Duration.ofMillis(300)).build());
        factory.afterPropertiesSet();
        var broken = new StringRedisTemplate(factory);
        broken.afterPropertiesSet();
        var counter = new ResilientRateCounter(broken);
        String key = "down|" + UUID.randomUUID();
        assertThat(counter.hit(key, 60)).isEqualTo(1);
        assertThat(counter.hit(key, 60)).isEqualTo(2); // still counting, not "allow everything"
        assertThat(counter.degraded()).isTrue();
        assertThat(counter.usesRedis()).isTrue();
        factory.destroy();
    }
}
