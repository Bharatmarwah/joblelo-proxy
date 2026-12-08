package com.bharat.joblelo_proxy.health;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.ReactiveHealthIndicator;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.ReactiveDiscoveryClient;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

/**
 * Actuator health indicator that asks every discovered backend instance whether it is
 * alive, using a reactive {@link WebClient}.
 *
 * <p>Exposed as the {@code backends} component of {@code /actuator/health}. The overall
 * status is:</p>
 * <ul>
 *     <li>{@code UP} when at least one instance answers with a 2xx status,</li>
 *     <li>{@code DOWN} when no instances are registered or none of them answers.</li>
 * </ul>
 *
 * <p>All instances are probed concurrently; a slow instance is capped by
 * {@code health.monitoring.timeout} and does not delay the others.</p>
 */
@Component("backendsHealthIndicator")
public class BackendHealthIndicator implements ReactiveHealthIndicator {

    private static final Logger log =
            LoggerFactory.getLogger(BackendHealthIndicator.class);

    private final ReactiveDiscoveryClient discoveryClient;
    private final WebClient webClient;
    private final HealthMonitoringProperties properties;

    public BackendHealthIndicator(
            ReactiveDiscoveryClient discoveryClient,
            @Qualifier("backendHealthWebClient") WebClient webClient,
            HealthMonitoringProperties properties) {

        this.discoveryClient = discoveryClient;
        this.webClient = webClient;
        this.properties = properties;
    }

    @Override
    public Mono<Health> health() {

        String serviceId = properties.getServiceId();

        return discoveryClient.getInstances(serviceId)
                .flatMap(this::probe)
                .collectList()
                .map(instances -> aggregate(serviceId, instances))
                .doOnError(error -> log.warn(
                        "Could not check instances of service {}", serviceId, error
                ))
                .onErrorResume(error -> Mono.just(
                        Health.down(error)
                                .withDetail("service", serviceId)
                                .withDetail("reason", "Discovery lookup failed")
                                .build()
                ));
    }

    private Mono<InstanceHealth> probe(ServiceInstance instance) {

        URI uri = healthUri(instance);
        long startedAt = System.nanoTime();

        return webClient.get()
                .uri(uri)
                .retrieve()
                .toBodilessEntity()
                .timeout(properties.getTimeout())
                .map(entity -> InstanceHealth.up(instance, uri, elapsedMillis(startedAt)))
                .onErrorResume(error -> Mono.just(
                        InstanceHealth.down(
                                instance,
                                uri,
                                elapsedMillis(startedAt),
                                describe(error)
                        )
                ));
    }

    private Health aggregate(String serviceId, List<InstanceHealth> instances) {

        long up = instances.stream()
                .filter(InstanceHealth::isUp)
                .count();

        Health.Builder builder;

        if (instances.isEmpty()) {
            builder = Health.down()
                    .withDetail("reason", "No instances discovered");
        } else if (up > 0) {
            builder = Health.up();
        } else {
            builder = Health.down()
                    .withDetail("reason", "No instance is answering");
        }

        List<Map<String, Object>> instanceDetails = new ArrayList<>(instances.size());

        for (InstanceHealth instance : instances) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("instance", instance.instanceId());
            detail.put("uri", instance.uri().toString());
            detail.put("status", instance.isUp() ? "UP" : "DOWN");
            detail.put("responseTimeMs", instance.responseTimeMillis());

            if (instance.error() != null) {
                detail.put("error", instance.error());
            }

            instanceDetails.add(detail);
        }

        return builder
                .withDetail("service", serviceId)
                .withDetail("healthPath", properties.getPath())
                .withDetail("instances", instanceDetails.size())
                .withDetail("up", up)
                .withDetail("down", instances.size() - up)
                .withDetail("details", instanceDetails)
                .build();
    }

    private URI healthUri(ServiceInstance instance) {

        String path = properties.getPath();

        if (path == null || path.isBlank()) {
            path = "/actuator/health";
        }

        if (!path.startsWith("/")) {
            path = "/" + path;
        }

        return UriComponentsBuilder.fromUri(instance.getUri())
                .path(path)
                .build(true)
                .toUri();
    }

    private static long elapsedMillis(long startedAtNanos) {
        return (System.nanoTime() - startedAtNanos) / 1_000_000L;
    }

    private static String describe(Throwable error) {

        if (error instanceof WebClientResponseException responseException) {
            return "HTTP " + responseException.getStatusCode().value();
        }

        if (error instanceof TimeoutException) {
            return "Timed out";
        }

        String message = error.getMessage();

        return message != null && !message.isBlank()
                ? error.getClass().getSimpleName() + ": " + message
                : error.getClass().getSimpleName();
    }

    private record InstanceHealth(ServiceInstance instance,
                                  URI uri,
                                  boolean up,
                                  long responseTimeMillis,
                                  String error) {

        static InstanceHealth up(ServiceInstance instance,
                                 URI uri,
                                 long responseTimeMillis) {
            return new InstanceHealth(instance, uri, true, responseTimeMillis, null);
        }

        static InstanceHealth down(ServiceInstance instance,
                                   URI uri,
                                   long responseTimeMillis,
                                   String error) {
            return new InstanceHealth(instance, uri, false, responseTimeMillis, error);
        }

        boolean isUp() {
            return up;
        }

        String instanceId() {

            String instanceId = instance.getInstanceId();

            if (instanceId != null && !instanceId.isBlank()) {
                return instanceId;
            }

            return instance.getServiceId()
                    + ":" + instance.getHost()
                    + ":" + instance.getPort();
        }
    }
}
