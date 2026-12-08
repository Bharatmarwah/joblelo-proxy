package com.bharat.joblelo_proxy.ratelimit;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Wires Redis-backed rate limiting into Spring Cloud Gateway.
 *
 * <p>The {@link RedisRateLimiter} itself comes from Gateway's
 * {@code GatewayRedisAutoConfiguration}, which needs
 * {@code spring-boot-starter-data-redis-reactive} on the classpath. The bean declared
 * here replaces it with one whose default bucket is built from
 * {@code rate-limit.defaults.*}; the auto-configured bean has no default bucket at all
 * and would fail for routes that do not carry their own limiter configuration.</p>
 *
 * <p>Routes are limited by the {@code RequestRateLimiter} filter, applied in
 * {@code RouteResolver}.</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimiterConfiguration {

    /**
     * Default key resolver used by the gateway filter factory when a route does not
     * select one explicitly.
     */
    @Bean
    @Primary
    public KeyResolver userKeyResolver() {
        return new UserOrIpKeyResolver();
    }

    /**
     * Per-IP resolver, used by routes that are reachable without an authenticated user.
     */
    @Bean
    public KeyResolver ipKeyResolver() {
        return new IpKeyResolver();
    }

    @Bean
    public RedisRateLimiter redisRateLimiter(RateLimitProperties properties) {

        RateLimitProperties.Limit defaultLimit = properties.getDefaults();

        RedisRateLimiter rateLimiter = new RedisRateLimiter(
                defaultLimit.getReplenishRate(),
                defaultLimit.getBurstCapacity(),
                defaultLimit.getRequestedTokens()
        );

        // Expose the rate-limit state to clients (X-RateLimit-* response headers).
        rateLimiter.setIncludeHeaders(true);

        return rateLimiter;
    }
}
