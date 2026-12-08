package com.bharat.joblelo_proxy.loadbalancer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.DefaultResponse;
import org.springframework.cloud.client.loadbalancer.EmptyResponse;
import org.springframework.cloud.client.loadbalancer.Request;
import org.springframework.cloud.client.loadbalancer.Response;
import org.springframework.cloud.loadbalancer.core.ReactorServiceInstanceLoadBalancer;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Smooth weighted round-robin load balancer, using the same algorithm as nginx.
 *
 * <p>On every pick each instance gets its configured weight added to its running
 * "current weight"; the instance with the highest current weight wins and then has the
 * total weight of all instances subtracted from it. Over time this distributes requests
 * evenly and also spreads them out (a weight of 4 does not produce 4 back-to-back
 * requests).</p>
 *
 * <p>The configured weight is read from the instance metadata key {@code weight}
 * (for example {@code spring.cloud.discovery.client.simple.instances...metadata.weight}).
 * Instances without a valid positive weight default to {@code 1}.</p>
 *
 * <p>All mutable state is guarded by {@code synchronized} because
 * {@link #choose(Request)} can be invoked concurrently by many gateway threads.</p>
 */
public class WeightedRoundRobinLoadBalancer
        implements ReactorServiceInstanceLoadBalancer {

    private static final Logger log =
            LoggerFactory.getLogger(WeightedRoundRobinLoadBalancer.class);

    private static final String WEIGHT_METADATA_KEY = "weight";

    private static final long DEFAULT_WEIGHT = 1L;

    /**
     * Upper bound for a single weight. Keeping weights small guarantees that the
     * running totals can never overflow a {@code long}.
     */
    private static final long MAX_WEIGHT = 1_000_000L;

    private final ObjectProvider<ServiceInstanceListSupplier> supplierProvider;

    private final String serviceId;

    /** Running (current) weight of every instance, keyed by instance id. */
    private final Map<String, Long> currentWeights = new HashMap<>();

    /** Last configured weight of every instance, used to detect weight changes. */
    private final Map<String, Long> configuredWeights = new HashMap<>();

    public WeightedRoundRobinLoadBalancer(
            ObjectProvider<ServiceInstanceListSupplier> supplierProvider,
            String serviceId) {

        this.supplierProvider = supplierProvider;
        this.serviceId = serviceId;
    }

    @Override
    public Mono<Response<ServiceInstance>> choose(Request request) {

        ServiceInstanceListSupplier supplier =
                supplierProvider.getIfAvailable();

        if (supplier == null) {
            return Mono.just(new EmptyResponse());
        }

        return supplier.get(request)
                .next()
                .map(this::selectInstance)
                .defaultIfEmpty(new EmptyResponse());
    }

    private synchronized Response<ServiceInstance> selectInstance(
            List<ServiceInstance> instances) {

        Set<String> activeInstanceIds = new HashSet<>();

        if (instances == null || instances.isEmpty()) {
            // Forget everything so that a later scaling event starts from a clean state.
            currentWeights.clear();
            configuredWeights.clear();
            return new EmptyResponse();
        }

        ServiceInstance selected = null;
        long maximumWeight = Long.MIN_VALUE;
        long totalWeight = 0L;

        for (ServiceInstance instance : instances) {

            String instanceId = getInstanceId(instance);
            activeInstanceIds.add(instanceId);

            long weight = getWeight(instance);
            Long previousWeight = configuredWeights.put(instanceId, weight);

            long currentWeight = currentWeights.getOrDefault(instanceId, 0L);

            if (previousWeight != null && previousWeight.longValue() != weight) {
                // The configured weight changed: restart this instance's accounting.
                currentWeight = 0L;
            }

            currentWeight += weight;
            currentWeights.put(instanceId, currentWeight);
            totalWeight += weight;

            if (selected == null || currentWeight > maximumWeight) {
                maximumWeight = currentWeight;
                selected = instance;
            }
        }

        // Drop state for instances that are no longer registered.
        currentWeights.keySet().retainAll(activeInstanceIds);
        configuredWeights.keySet().retainAll(activeInstanceIds);

        if (selected == null) {
            return new EmptyResponse();
        }

        String selectedId = getInstanceId(selected);
        long selectedWeight = currentWeights.getOrDefault(selectedId, 0L);
        currentWeights.put(selectedId, selectedWeight - totalWeight);

        if (log.isDebugEnabled()) {
            log.debug(
                    "Selected instance {} for service {} (current weights: {})",
                    getInstanceDescription(selected),
                    serviceId,
                    currentWeights
            );
        }

        return new DefaultResponse(selected);
    }

    private long getWeight(ServiceInstance instance) {

        Map<String, String> metadata = instance.getMetadata();

        if (metadata == null) {
            return DEFAULT_WEIGHT;
        }

        String weightValue = metadata.get(WEIGHT_METADATA_KEY);

        if (weightValue == null || weightValue.isBlank()) {
            return DEFAULT_WEIGHT;
        }

        try {

            long weight = Long.parseLong(weightValue.trim());

            if (weight <= 0) {
                return DEFAULT_WEIGHT;
            }

            return Math.min(weight, MAX_WEIGHT);

        } catch (NumberFormatException exception) {

            log.debug(
                    "Ignoring invalid weight '{}' for instance {} of service {}",
                    weightValue,
                    getInstanceDescription(instance),
                    serviceId
            );

            return DEFAULT_WEIGHT;
        }
    }

    private String getInstanceId(ServiceInstance instance) {

        String instanceId = instance.getInstanceId();

        if (instanceId != null && !instanceId.isBlank()) {
            return instanceId;
        }

        return instance.getServiceId()
                + ":" + instance.getHost()
                + ":" + instance.getPort();
    }

    private String getInstanceDescription(ServiceInstance instance) {

        return instance.getServiceId()
                + ":" + instance.getHost()
                + ":" + instance.getPort();
    }
}
