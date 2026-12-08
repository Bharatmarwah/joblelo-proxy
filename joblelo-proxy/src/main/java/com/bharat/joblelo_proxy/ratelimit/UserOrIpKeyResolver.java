package com.bharat.joblelo_proxy.ratelimit;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

/**
 * Keys a rate-limit bucket by the authenticated user when possible, and by the client
 * IP address otherwise.
 *
 * <p>The user id is taken from:</p>
 * <ol>
 *     <li>the {@code X-User-Id} header (set by the auth service or another trusted
 *     upstream component),</li>
 *     <li>the name of the authenticated {@link java.security.Principal}, if Spring
 *     Security is in the request chain,</li>
 *     <li>the client IP address as a fallback.</li>
 * </ol>
 *
 * <p>Do not trust {@code X-User-Id} from the public internet: it must only be set by a
 * component in front of this proxy (otherwise a caller can pick its own bucket).</p>
 */
public class UserOrIpKeyResolver implements KeyResolver {

    public static final String USER_ID_HEADER = "X-User-Id";

    @Override
    public Mono<String> resolve(ServerWebExchange exchange) {

        String userId = exchange.getRequest()
                .getHeaders()
                .getFirst(USER_ID_HEADER);

        if (StringUtils.hasText(userId)) {
            return Mono.just("user:" + userId.trim());
        }

        return exchange.getPrincipal()
                .map(java.security.Principal::getName)
                .filter(StringUtils::hasText)
                .map(name -> "user:" + name)
                .switchIfEmpty(
                        Mono.fromSupplier(
                                () -> "ip:" + IpKeyResolver.clientIp(exchange)
                        )
                );
    }
}
