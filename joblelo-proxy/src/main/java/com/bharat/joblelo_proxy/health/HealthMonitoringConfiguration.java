package com.bharat.joblelo_proxy.health;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Enables the health-monitoring properties and a dedicated {@link WebClient} used for
 * probing the backends.
 *
 * <p>The client has no base URL and no load-balancing filter: the health indicator must
 * inspect each instance directly, including instances that the load balancer currently
 * considers unhealthy.</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(HealthMonitoringProperties.class)
public class HealthMonitoringConfiguration {

    @org.springframework.context.annotation.Bean
    public WebClient backendHealthWebClient(WebClient.Builder builder) {
        return builder.build();
    }
}
