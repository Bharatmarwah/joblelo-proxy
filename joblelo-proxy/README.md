# joblelo-proxy

API gateway for the Joblelo services, built with **Spring Cloud Gateway** (WebFlux).

It provides:

- path-based routing to the backend services,
- a custom **weighted round-robin** load balancer,
- **Redis token-bucket rate limiting** per route,
- **Actuator health monitoring** of every backend instance through a `WebClient`,
- **SSL termination** on the inbound side (HTTPS to clients, plain HTTP to backends).

---

## Requirements

| Tool | Version |
| --- | --- |
| Java | 21+ (verified with 24) |
| Maven | via the bundled `mvnw` / `mvnw.cmd` wrapper |
| Redis | 6+ running on `localhost:6379` (required for rate limiting) |

Backends are configured through the simple discovery client; no external discovery
server (Eureka, Consul, ...) is required.

---

## Routes

All routes forward to `lb://backend-service`, which is resolved by the custom load
balancer.

| Route id | Path | Rate-limit key |
| --- | --- | --- |
| `auth-route` | `/public/**` | client IP |
| `chat-route` | `/api/v1/agent/**` | `X-User-Id`, principal name, else client IP |
| `gmail-route` | `/api/v1/gmail/**` | `X-User-Id`, principal name, else client IP |
| `user-route` | `/api/v1/user/**` | `X-User-Id`, principal name, else client IP |

Paths and the backend target are configured in
[`application.properties`](src/main/resources/application.properties):

```properties
auth.backend.path=/public/**
chat.backend.path=/api/v1/agent/**
gmail.backend.path=/api/v1/gmail/**
user.backend.path=/api/v1/user/**
```

> `X-User-Id` must only be set by a trusted component in front of this proxy. It is used
> to pick the rate-limit bucket, so a public caller that controls the header could pick
> its own bucket.

---

## Weighted load balancing

[`WeightedRoundRobinLoadBalancer`](src/main/java/com/bharat/joblelo_proxy/loadbalancer/WeightedRoundRobinLoadBalancer.java)
implements smooth weighted round-robin. Each instance's weight is read from
`metadata.weight` (default `1`, invalid values fall back to `1`).

```properties
spring.cloud.discovery.client.simple.instances.backend-service[0].uri=http://localhost:8080
spring.cloud.discovery.client.simple.instances.backend-service[0].metadata.weight=4

spring.cloud.discovery.client.simple.instances.backend-service[1].uri=http://localhost:8081
spring.cloud.discovery.client.simple.instances.backend-service[1].metadata.weight=2

spring.cloud.discovery.client.simple.instances.backend-service[2].uri=http://localhost:8082
spring.cloud.discovery.client.simple.instances.backend-service[2].metadata.weight=1
```

With the configuration above, requests are spread in a 4:2:1 ratio and interleaved
smoothly (8080, 8081, 8080, 8082, 8080, 8081, 8080, ...) instead of sending four
consecutive requests to the same instance.

The load balancer is registered only inside the LoadBalancer child context via
`@LoadBalancerClients(defaultConfiguration = BackendLoadBalancerConfiguration.class)`.
`BackendLoadBalancerConfiguration` deliberately has no `@Configuration` annotation so it
is not picked up by component scanning in the main context.

---

## Rate limiting

The gateway's `RequestRateLimiter` uses `RedisRateLimiter`, so the counters are shared
across gateway instances. Limits are token buckets:

| Property | Meaning |
| --- | --- |
| `replenish-rate` | tokens added per second |
| `burst-capacity` | maximum bucket size |
| `requested-tokens` | tokens consumed per request |

Defaults and per-route overrides:

```properties
rate-limit.defaults.replenish-rate=20
rate-limit.defaults.burst-capacity=40
rate-limit.defaults.requested-tokens=1

rate-limit.routes.auth-route.replenish-rate=5
rate-limit.routes.auth-route.burst-capacity=10

rate-limit.routes.chat-route.replenish-rate=4
rate-limit.routes.chat-route.burst-capacity=8

rate-limit.routes.gmail-route.replenish-rate=10
rate-limit.routes.gmail-route.burst-capacity=20

rate-limit.routes.user-route.replenish-rate=10
rate-limit.routes.user-route.burst-capacity=20
```

When a limit is exceeded the gateway returns `429 Too Many Requests` and the response
includes the usual `X-RateLimit-*` headers.

---

## Health monitoring

Two complementary checks are configured.

### 1. Backend instances (`/actuator/health`)

[`BackendHealthIndicator`](src/main/java/com/bharat/joblelo_proxy/health/BackendHealthIndicator.java)
is registered as the `backends` health component. On every call it:

1. asks `ReactiveDiscoveryClient` for all `backend-service` instances,
2. probes each instance **concurrently** with a plain (non-load-balanced) `WebClient`,
3. reports the result.

The overall status is:

- **UP** when at least one instance answers with a 2xx status,
- **DOWN** when none answer, or when no instance is discovered,
- **DOWN** when the discovery lookup itself fails.

Each instance appears in the details with its URI, status, response time and, on
failure, the error (HTTP status, timeout or connection error).

Configuration:

```properties
health.monitoring.service-id=backend-service
health.monitoring.path=/actuator/health
health.monitoring.timeout=2s
```

The endpoint is exposed over HTTPS:

```bash
curl -k https://localhost:8000/actuator/health
```

Example response:

```json
{
  "status": "UP",
  "components": {
    "backends": {
      "status": "UP",
      "details": {
        "service": "backend-service",
        "healthPath": "/actuator/health",
        "instances": 3,
        "up": 2,
        "down": 1,
        "details": [
          { "instance": "backend-1", "uri": "http://localhost:8080/actuator/health", "status": "UP", "responseTimeMs": 12 },
          { "instance": "backend-2", "uri": "http://localhost:8081/actuator/health", "status": "UP", "responseTimeMs": 18 },
          { "instance": "backend-3", "uri": "http://localhost:8082/actuator/health", "status": "DOWN", "responseTimeMs": 2000, "error": "Timed out" }
        ]
      }
    }
  }
}
```

> The Redis health contributor is included automatically. If Redis is not running, the
> overall `/actuator/health` status is `DOWN` even when the backends are healthy,
> because the rate limiter depends on Redis.

### 2. LoadBalancer active health checks

Spring Cloud LoadBalancer is switched to its health-check supplier:

```properties
spring.cloud.loadbalancer.configurations=health-check
spring.cloud.loadbalancer.health-check.interval=10s
spring.cloud.loadbalancer.health-check.path.backend-service=${health.monitoring.path}
```

Every 10 seconds each discovered instance is probed (also via `WebClient`). Instances
that fail are removed from the list used by the weighted round-robin balancer, so
traffic stops going to a dead backend between discovery refreshes.

> The backends must expose the configured probe path. If they do not serve
> `/actuator/health`, point `health.monitoring.path` at a real endpoint or remove the
> `spring.cloud.loadbalancer.configurations=health-check` line.

---

## SSL termination

The gateway accepts **HTTPS on port 8000** and forwards plain **HTTP** to the
`lb://backend-service` instances (via the `http://...` URIs in discovery), so the
backends do not need certificates.

```properties
server.port=8000

server.ssl.enabled=true
server.ssl.key-store=classpath:keystore.p12
server.ssl.key-store-type=PKCS12
server.ssl.key-store-password=${SSL_KEYSTORE_PASSWORD:changeit}
server.ssl.key-alias=joblelo-proxy
server.ssl.key-password=${SSL_KEYSTORE_PASSWORD:changeit}
```

A self-signed development certificate for `localhost` / `127.0.0.1` is shipped in
[`src/main/resources/keystore.p12`](src/main/resources/keystore.p12). Browsers and
`curl` will not trust it, hence `curl -k` in the examples.

- **Override the password:** set the `SSL_KEYSTORE_PASSWORD` environment variable (the
  default is `changeit`).
- **Production:** replace `keystore.p12` with a certificate issued by a trusted CA (and
  update the alias/password if needed). Never ship the development keystore to
  production.

To regenerate the development keystore:

```bash
keytool -genkeypair \
  -alias joblelo-proxy \
  -keyalg RSA -keysize 2048 \
  -storetype PKCS12 \
  -keystore src/main/resources/keystore.p12 \
  -storepass changeit -keypass changeit \
  -validity 3650 \
  -dname "CN=localhost, OU=Joblelo, O=Joblelo, L=Unknown, ST=Unknown, C=IN" \
  -ext "SAN=dns:localhost,ip:127.0.0.1"
```

Plain HTTP on port 8000 is refused; clients must use `https://`.

---

## Running

Start Redis, then:

```bash
# Windows
.\mvnw.cmd spring-boot:run

# Linux / macOS
./mvnw spring-boot:run
```

Check the gateway:

```bash
# health (self-signed cert, so -k)
curl.exe -k https://localhost:8000/actuator/health

# info
curl.exe -k https://localhost:8000/actuator/info

# a proxied request (rate-limit key taken from X-User-Id when present)
curl.exe -k -H "X-User-Id: user-42" https://localhost:8000/api/v1/user/profile
```

Package the application:

```bash
.\mvnw.cmd clean package
java -jar target/joblelo-proxy-0.0.1-SNAPSHOT.jar
```

---

## Tests

```bash
.\mvnw.cmd test
```

The test suite covers:

- weighted round-robin distribution, smoothness and invalid weights,
- load-balancer and rate-limiter wiring in a real Spring context,
- the backend health indicator (UP, DOWN, no instances, discovery failure),
- application context startup.
