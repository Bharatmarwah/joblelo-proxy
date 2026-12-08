package com.bharat.joblelo_proxy.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-route token-bucket settings for the Gateway {@code RequestRateLimiter} filter.
 *
 * <p>Example configuration:</p>
 *
 * <pre>
 * rate-limit.defaults.replenish-rate=20
 * rate-limit.defaults.burst-capacity=40
 * rate-limit.defaults.requested-tokens=1
 *
 * rate-limit.routes.auth-route.replenish-rate=5
 * rate-limit.routes.auth-route.burst-capacity=10
 * </pre>
 *
 * <p>{@code replenish-rate} is the number of tokens added per second,
 * {@code burst-capacity} the maximum bucket size and {@code requested-tokens} how many
 * tokens a single request costs.</p>
 */
@ConfigurationProperties(prefix = "rate-limit")
public class RateLimitProperties {

    private Limit defaults = new Limit();

    private Map<String, Limit> routes = new HashMap<>();

    /**
     * Returns the limit configured for the given route id, falling back to the defaults.
     */
    public Limit resolve(String routeId) {
        Limit routeLimit = routes.get(routeId);
        return routeLimit != null ? routeLimit : defaults;
    }

    public Limit getDefaults() {
        return defaults;
    }

    public void setDefaults(Limit defaults) {
        this.defaults = defaults;
    }

    public Map<String, Limit> getRoutes() {
        return routes;
    }

    public void setRoutes(Map<String, Limit> routes) {
        this.routes = routes;
    }

    public static class Limit {

        private int replenishRate = 10;

        private long burstCapacity = 20;

        private int requestedTokens = 1;

        public Limit() {
        }

        public Limit(int replenishRate, long burstCapacity, int requestedTokens) {
            this.replenishRate = replenishRate;
            this.burstCapacity = burstCapacity;
            this.requestedTokens = requestedTokens;
        }

        public int getReplenishRate() {
            return replenishRate;
        }

        public void setReplenishRate(int replenishRate) {
            this.replenishRate = replenishRate;
        }

        public long getBurstCapacity() {
            return burstCapacity;
        }

        public void setBurstCapacity(long burstCapacity) {
            this.burstCapacity = burstCapacity;
        }

        public int getRequestedTokens() {
            return requestedTokens;
        }

        public void setRequestedTokens(int requestedTokens) {
            this.requestedTokens = requestedTokens;
        }
    }
}
