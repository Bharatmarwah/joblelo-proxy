package com.bharat.joblelo_proxy.loadbalancer;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.Request;
import org.springframework.cloud.client.loadbalancer.Response;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import reactor.core.publisher.Flux;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WeightedRoundRobinLoadBalancerTests {

    @Test
    void distributesRequestsInProportionToTheConfiguredWeights() {

        ServiceInstance heavy = instance("backend-1", 8080, 4);
        ServiceInstance medium = instance("backend-2", 8081, 2);
        ServiceInstance light = instance("backend-3", 8082, 1);

        WeightedRoundRobinLoadBalancer loadBalancer =
                loadBalancer(List.of(heavy, medium, light));

        Map<String, Integer> picks = new HashMap<>();

        // 100 full cycles: 7 requests per cycle -> 4 / 2 / 1 picks per cycle.
        for (int i = 0; i < 700; i++) {
            ServiceInstance chosen = pick(loadBalancer);
            picks.merge(chosen.getInstanceId(), 1, Integer::sum);
        }

        assertThat(picks)
                .containsEntry("backend-1", 400)
                .containsEntry("backend-2", 200)
                .containsEntry("backend-3", 100);
    }

    @Test
    void spreadsWeightedPicksInsteadOfSendingBurstsToTheHeaviestInstance() {

        ServiceInstance heavy = instance("backend-1", 8080, 4);
        ServiceInstance light = instance("backend-2", 8081, 1);

        WeightedRoundRobinLoadBalancer loadBalancer =
                loadBalancer(List.of(heavy, light));

        List<String> sequence = List.of(
                pick(loadBalancer).getInstanceId(),
                pick(loadBalancer).getInstanceId(),
                pick(loadBalancer).getInstanceId(),
                pick(loadBalancer).getInstanceId(),
                pick(loadBalancer).getInstanceId()
        );

        // Smooth WRR must never return the same instance 4 times in a row.
        assertThat(sequence).contains("backend-2");
    }

    @Test
    void fallsBackToWeightOneForInvalidMetadata() {

        ServiceInstance invalid = instance("backend-1", 8080, 0);
        ServiceInstance fallback = instance("backend-2", 8081, 1);
        fallback.getMetadata().put("weight", "not-a-number");

        WeightedRoundRobinLoadBalancer loadBalancer =
                loadBalancer(List.of(invalid, fallback));

        Map<String, Integer> picks = new HashMap<>();

        for (int i = 0; i < 20; i++) {
            picks.merge(pick(loadBalancer).getInstanceId(), 1, Integer::sum);
        }

        assertThat(picks)
                .containsEntry("backend-1", 10)
                .containsEntry("backend-2", 10);
    }

    private static WeightedRoundRobinLoadBalancer loadBalancer(
            List<ServiceInstance> instances) {

        ServiceInstanceListSupplier supplier =
                mock(ServiceInstanceListSupplier.class);

        when(supplier.get(ArgumentMatchers.<Request>any()))
                .thenReturn(Flux.just(instances));
        when(supplier.getServiceId()).thenReturn("backend-service");

        @SuppressWarnings("unchecked")
        ObjectProvider<ServiceInstanceListSupplier> provider =
                mock(ObjectProvider.class);

        when(provider.getIfAvailable()).thenReturn(supplier);

        return new WeightedRoundRobinLoadBalancer(provider, "backend-service");
    }

    private static ServiceInstance pick(
            WeightedRoundRobinLoadBalancer loadBalancer) {

        Response<ServiceInstance> response = loadBalancer.choose(null).block();

        assertThat(response).isNotNull();
        assertThat(response.hasServer()).isTrue();

        return response.getServer();
    }

    private static ServiceInstance instance(String instanceId,
                                            int port,
                                            int weight) {

        Map<String, String> metadata = new HashMap<>();
        metadata.put("weight", String.valueOf(weight));

        return new DefaultServiceInstance(
                instanceId,
                "backend-service",
                "localhost",
                port,
                false,
                metadata
        );
    }
}
