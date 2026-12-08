package com.bharat.joblelo_proxy.ratelimit;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

/**
 * Keys a rate-limit bucket by the client IP address.
 *
 * <p>Useful for endpoints that are called before the user is authenticated (for
 * example login or sign-up), where per-user limiting is not possible yet.</p>
 */
public class IpKeyResolver implements KeyResolver {

    @Override
    public Mono<String> resolve(ServerWebExchange exchange) {
        return Mono.just("ip:" + clientIp(exchange));
    }

    /**
     * Resolves the client IP, honouring the first hop of {@code X-Forwarded-For} when
     * the proxy runs behind another load balancer.
     */
    public static String clientIp(ServerWebExchange exchange) {

        ServerHttpRequest request = exchange.getRequest();

        String forwardedFor = request.getHeaders().getFirst("X-Forwarded-For");

        if (StringUtils.hasText(forwardedFor)) {
            return forwardedFor.split(",")[0].trim();
        }

        InetSocketAddress remoteAddress = request.getRemoteAddress();

        if (remoteAddress != null && remoteAddress.getAddress() != null) {
            return remoteAddress.getAddress().getHostAddress();
        }

        return "unknown";
    }
}
