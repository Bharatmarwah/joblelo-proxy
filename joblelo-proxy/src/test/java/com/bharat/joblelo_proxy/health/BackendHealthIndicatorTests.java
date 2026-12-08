package com.bharat.joblelo_proxy.health;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.ReactiveDiscoveryClient;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link BackendHealthIndicator}: no Spring context is needed, the
 * discovery client is mocked and the WebClient uses a stub exchange function.
 */
class BackendHealthIndicatorTests {

    private static final String SERVICE_ID = "backend-service";

    private final ReactiveDiscoveryClient discoveryClient =
            mock(ReactiveDiscoveryClient.class);

    @Test
    void isUpWhenAtLeastOneInstanceAnswers() {

        when(discoveryClient.getInstances(SERVICE_ID)).thenReturn(Flux.just(
                instance("backend-1", 8080),
                instance("backend-2", 8081)
        ));

        // backend-1 is healthy, backend-2 refuses the connection.
        ExchangeFunction exchange = request -> request.url().getPort() == 8080
                ? Mono.just(ClientResponse.create(HttpStatus.OK).build())
                : Mono.error(new IOException("Connection refused"));

        var health = indicator(exchange).health();

        StepVerifier.create(health)
                .assertNext(result -> {
                    assertThat(result.getStatus().getCode()).isEqualTo("UP");
                    assertThat(result.getDetails())
                            .containsEntry("service", SERVICE_ID)
                            .containsEntry("instances", 2)
                            .containsEntry("up", 1L)
                            .containsEntry("down", 1L);
                })
                .verifyComplete();
    }

    @Test
    void isDownWhenNoInstanceAnswers() {

        when(discoveryClient.getInstances(SERVICE_ID)).thenReturn(Flux.just(
                instance("backend-1", 8080),
                instance("backend-2", 8081)
        ));

        ExchangeFunction exchange =
                request -> Mono.error(new IOException("Connection refused"));

        StepVerifier.create(indicator(exchange).health())
                .assertNext(result -> {
                    assertThat(result.getStatus().getCode()).isEqualTo("DOWN");
                    assertThat(result.getDetails()).containsEntry("up", 0L);
                })
                .verifyComplete();
    }

    @Test
    void isDownWhenNoInstanceIsDiscovered() {

        when(discoveryClient.getInstances(SERVICE_ID)).thenReturn(Flux.empty());

        ExchangeFunction exchange =
                request -> Mono.just(ClientResponse.create(HttpStatus.OK).build());

        StepVerifier.create(indicator(exchange).health())
                .assertNext(result -> {
                    assertThat(result.getStatus().getCode()).isEqualTo("DOWN");
                    assertThat(result.getDetails())
                            .containsEntry("reason", "No instances discovered")
                            .containsEntry("instances", 0);
                })
                .verifyComplete();
    }

    @Test
    void isDownWhenDiscoveryFails() {

        when(discoveryClient.getInstances(anyString()))
                .thenReturn(Flux.error(new IllegalStateException("Discovery offline")));

        ExchangeFunction exchange =
                request -> Mono.just(ClientResponse.create(HttpStatus.OK).build());

        StepVerifier.create(indicator(exchange).health())
                .assertNext(result -> {
                    assertThat(result.getStatus().getCode()).isEqualTo("DOWN");
                    assertThat(result.getDetails())
                            .containsEntry("reason", "Discovery lookup failed");
                })
                .verifyComplete();
    }

    private BackendHealthIndicator indicator(ExchangeFunction exchange) {

        HealthMonitoringProperties properties = new HealthMonitoringProperties();
        properties.setServiceId(SERVICE_ID);
        properties.setPath("/actuator/health");
        properties.setTimeout(Duration.ofSeconds(2));

        WebClient webClient = WebClient.builder()
                .exchangeFunction(exchange)
                .build();

        return new BackendHealthIndicator(discoveryClient, webClient, properties);
    }

    private static ServiceInstance instance(String instanceId, int port) {
        return new DefaultServiceInstance(
                instanceId,
                SERVICE_ID,
                "localhost",
                port,
                false
        );
    }
}
