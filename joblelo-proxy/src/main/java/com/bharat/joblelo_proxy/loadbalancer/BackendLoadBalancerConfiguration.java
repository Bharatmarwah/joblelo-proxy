package com.bharat.joblelo_proxy.loadbalancer;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.loadbalancer.core.ReactorServiceInstanceLoadBalancer;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import org.springframework.cloud.loadbalancer.support.LoadBalancerClientFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * Load balancer configuration applied to every {@code lb://} service.
 *
 * <p>This class is intentionally <strong>not</strong> annotated with
 * {@link org.springframework.context.annotation.Configuration}. It must only be
 * instantiated inside the dedicated Spring Cloud LoadBalancer child context, which is
 * done through
 * {@link org.springframework.cloud.loadbalancer.annotation.LoadBalancerClients#defaultConfiguration()}
 * on the application class.</p>
 *
 * <p>If it were component-scanned (i.e. annotated with {@code @Configuration} in a
 * package under the application's base package), the bean would also be created in the
 * main application context. There,
 * {@link LoadBalancerClientFactory#PROPERTY_NAME} is not set, so the load balancer would
 * either fail to start or be created for the wrong context.</p>
 */
public class BackendLoadBalancerConfiguration {

    @Bean
    public ReactorServiceInstanceLoadBalancer weightedRoundRobinLoadBalancer(
            Environment environment,
            LoadBalancerClientFactory loadBalancerClientFactory) {

        // Name of the service this child context belongs to, e.g. "backend-service".
        String serviceId = environment.getRequiredProperty(
                LoadBalancerClientFactory.PROPERTY_NAME
        );

        // The supplier lives in the same child context; resolve it lazily.
        ObjectProvider<ServiceInstanceListSupplier> supplierProvider =
                loadBalancerClientFactory.getLazyProvider(
                        serviceId,
                        ServiceInstanceListSupplier.class
                );

        return new WeightedRoundRobinLoadBalancer(
                supplierProvider,
                serviceId
        );
    }
}
