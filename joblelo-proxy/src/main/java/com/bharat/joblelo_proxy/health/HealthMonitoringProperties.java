package com.bharat.joblelo_proxy.health;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings for the backend instance health check performed by
 * {@link BackendHealthIndicator} and, optionally, by the load balancer's health-check
 * supplier.
 */
@ConfigurationProperties(prefix = "health.monitoring")
public class HealthMonitoringProperties {

    /** Service id whose instances should be probed. */
    private String serviceId = "backend-service";

    /** Path that returns the instance health, for example {@code /actuator/health}. */
    private String path = "/actuator/health";

    /** Maximum time to wait for one instance to answer. */
    private Duration timeout = Duration.ofSeconds(2);

    public String getServiceId() {
        return serviceId;
    }

    public void setServiceId(String serviceId) {
        this.serviceId = serviceId;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }
}
