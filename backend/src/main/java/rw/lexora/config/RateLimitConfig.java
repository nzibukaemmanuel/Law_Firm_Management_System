package rw.lexora.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import rw.lexora.identity.security.ClientAddress;
import rw.lexora.identity.security.ResilientRateCounter;

/** Wiring for the sign-in rate limiter. Settings: LEXORA_SECURITY_TRUSTEDPROXIES, LEXORA_SECURITY_ACCOUNTRATELIMITPERMINUTE (see the deployment guide). */
@Configuration
public class RateLimitConfig {
    /** Private ranges (the Docker network, a LAN proxy) and loopback are trusted by default; nothing on the public internet is. */
    static final String DEFAULT_TRUSTED = "127.0.0.0/8, ::1, 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16";

    @Bean
    ResilientRateCounter rateCounter(ObjectProvider<StringRedisTemplate> redis) {
        return new ResilientRateCounter(redis.getIfAvailable());
    }

    @Bean
    ClientAddress clientAddress(@Value("${lexora.security.trusted-proxies:" + DEFAULT_TRUSTED + "}") String trusted) {
        return new ClientAddress(trusted);
    }
}
