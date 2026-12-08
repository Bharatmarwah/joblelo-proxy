package com.bharat.joblelo_proxy.routing;

import com.bharat.joblelo_proxy.ratelimit.RateLimitProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.GatewayFilterSpec;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

@Configuration(proxyBeanMethods = false)
public class RouteResolver {

    private static final String BACKEND_URI = "lb://backend-service";

    private static final String AUTH_ROUTE = "auth-route";
    private static final String CHAT_ROUTE = "chat-route";
    private static final String GMAIL_ROUTE = "gmail-route";
    private static final String USER_ROUTE = "user-route";

    private final String authPath;
    private final String chatPath;
    private final String gmailPath;
    private final String userPath;

    private final RateLimitProperties rateLimitProperties;
    private final KeyResolver userKeyResolver;
    private final KeyResolver ipKeyResolver;

    public RouteResolver(@Value("${auth.backend.path}") String authPath,
                         @Value("${chat.backend.path}") String chatPath,
                         @Value("${gmail.backend.path}") String gmailPath,
                         @Value("${user.backend.path}") String userPath,
                         RateLimitProperties rateLimitProperties,
                         @Qualifier("userKeyResolver") KeyResolver userKeyResolver,
                         @Qualifier("ipKeyResolver") KeyResolver ipKeyResolver) {
        this.authPath = authPath;
        this.chatPath = chatPath;
        this.gmailPath = gmailPath;
        this.userPath = userPath;
        this.rateLimitProperties = rateLimitProperties;
        this.userKeyResolver = userKeyResolver;
        this.ipKeyResolver = ipKeyResolver;
    }

    @Bean
    public RouteLocator routeLocator(RouteLocatorBuilder builder) {

        return builder.routes()

                // Login/sign-up happens before a user is known, so limit by IP.
                .route(AUTH_ROUTE, r -> r
                        .path(authPath)
                        .filters(f -> rateLimited(f, AUTH_ROUTE, ipKeyResolver))
                        .uri(BACKEND_URI))

                .route(CHAT_ROUTE, r -> r
                        .path(chatPath)
                        .filters(f -> rateLimited(f, CHAT_ROUTE, userKeyResolver))
                        .uri(BACKEND_URI))

                .route(GMAIL_ROUTE, r -> r
                        .path(gmailPath)
                        .filters(f -> rateLimited(f, GMAIL_ROUTE, userKeyResolver))
                        .uri(BACKEND_URI))

                .route(USER_ROUTE, r -> r
                        .path(userPath)
                        .filters(f -> rateLimited(f, USER_ROUTE, userKeyResolver))
                        .uri(BACKEND_URI))

                .build();
    }

    /**
     * Adds the Redis token-bucket limiter to the route. Limits come from
     * {@code rate-limit.routes.<route-id>.*} and fall back to {@code rate-limit.defaults.*}.
     */
    private GatewayFilterSpec rateLimited(GatewayFilterSpec filters,
                                          String routeId,
                                          KeyResolver keyResolver) {

        RateLimitProperties.Limit limit = rateLimitProperties.resolve(routeId);

        return filters.requestRateLimiter()
                .rateLimiter(RedisRateLimiter.class, config -> config
                        .setReplenishRate(limit.getReplenishRate())
                        .setBurstCapacity(limit.getBurstCapacity())
                        .setRequestedTokens(limit.getRequestedTokens()))
                .configure(config -> config
                        .setKeyResolver(keyResolver)
                        .setStatusCode(HttpStatus.TOO_MANY_REQUESTS)
                        .setDenyEmptyKey(true));
    }
}
