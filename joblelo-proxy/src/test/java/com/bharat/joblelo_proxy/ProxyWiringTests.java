package com.bharat.joblelo_proxy;

import com.bharat.joblelo_proxy.loadbalancer.WeightedRoundRobinLoadBalancer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.loadbalancer.core.HealthCheckServiceInstanceListSupplier;
import org.springframework.cloud.loadbalancer.core.ReactorServiceInstanceLoadBalancer;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import org.springframework.cloud.loadbalancer.support.LoadBalancerClientFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the custom load balancer and the Redis rate limiter are actually wired
 * into the application, not just present on the classpath.
 */
@SpringBootTest
class ProxyWiringTests {

    @Autowired
    private LoadBalancerClientFactory loadBalancerClientFactory;

    @Autowired
    private RedisRateLimiter redisRateLimiter;

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("userKeyResolver")
    private KeyResolver userKeyResolver;

    @Test
    void customWeightedLoadBalancerIsUsedForBackendService() {

        ReactorServiceInstanceLoadBalancer loadBalancer =
                loadBalancerClientFactory.getInstance(
                        "backend-service",
                        ReactorServiceInstanceLoadBalancer.class
                );

        assertThat(loadBalancer)
                .isInstanceOf(WeightedRoundRobinLoadBalancer.class);
    }

    @Test
    void loadBalancerUsesActiveHealthChecks() {

        ServiceInstanceListSupplier supplier =
                loadBalancerClientFactory.getInstance(
                        "backend-service",
                        ServiceInstanceListSupplier.class
                );

        assertThat(supplier)
                .isInstanceOf(HealthCheckServiceInstanceListSupplier.class);
    }

    @Test
    void routesHaveTheirOwnRateLimiterBuckets() {

        assertThat(redisRateLimiter.getConfig())
                .containsKeys(
                        "auth-route",
                        "chat-route",
                        "gmail-route",
                        "user-route"
                );

        RedisRateLimiter.Config authLimit =
                redisRateLimiter.getConfig().get("auth-route");

        assertThat(authLimit.getReplenishRate()).isEqualTo(5);
        assertThat(authLimit.getBurstCapacity()).isEqualTo(10);
    }

    @Test
    void defaultKeyResolverPrefersTheUserHeader() {

        assertThat(userKeyResolver)
                .isInstanceOf(
                        com.bharat.joblelo_proxy.ratelimit.UserOrIpKeyResolver.class
                );
    }
}
