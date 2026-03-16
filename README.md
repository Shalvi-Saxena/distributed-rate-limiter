# Distributed Rate Limiter

A production-grade, cloud-native **distributed rate limiting service** built with **Java 17 + Spring Boot**, exposing both **REST** and **gRPC** interfaces. Uses **Redis** for atomic, race-condition-free enforcement via Lua scripting. Deployable on **Kubernetes** with environment-driven configuration.

---

## Architecture

```
┌─────────────────┐        ┌─────────────────┐
│   REST Client   │        │   gRPC Client   │
│  (HTTP :8080)   │        │  (gRPC :9090)   │
└────────┬────────┘        └────────┬────────┘
         │                          │
         ▼                          ▼
┌─────────────────────────────────────────────┐
│           Spring Boot Application           │
│                                             │
│  ┌─────────────────────────────────────┐   │
│  │     FixedWindowRateLimiterService   │   │
│  │                                     │   │
│  │  key: rate_limit:{clientId}:        │   │
│  │       {endpoint}:{windowEpoch}      │   │
│  └──────────────┬──────────────────────┘   │
└─────────────────┼───────────────────────────┘
                  │ Lua Script (atomic)
                  ▼
        ┌─────────────────┐
        │      Redis      │
        │  (TTL per key)  │
        └─────────────────┘
```

### Fixed Window Algorithm

- Time is divided into fixed windows of configurable size (default: 60s)
- Each `clientId + endpoint` gets an isolated Redis key per window
- An atomic **Lua script** increments the counter and sets TTL on first request
- If counter exceeds the limit → `429 Too Many Requests` / `DENIED`
- Keys auto-expire — no cleanup jobs needed

**Trade-off:** Simple and fast, but allows burst at window boundaries. Sliding window is a natural next enhancement.

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 3.2 |
| Cache | Redis 7 (via Lettuce) |
| RPC | gRPC (protobuf) |
| Containerization | Docker |
| Orchestration | Kubernetes |
| Build | Maven |
| Testing | JUnit 5, Mockito, Testcontainers |

---

## Project Structure

```
distributed-rate-limiter/
├── src/
│   ├── main/
│   │   ├── java/com/shalvi/ratelimiter/
│   │   │   ├── RateLimiterApplication.java
│   │   │   ├── config/
│   │   │   │   └── RedisConfig.java
│   │   │   ├── controller/
│   │   │   │   └── RateLimiterController.java     # REST API
│   │   │   ├── grpc/
│   │   │   │   └── RateLimiterGrpcService.java    # gRPC API
│   │   │   ├── model/
│   │   │   │   └── RateLimitResult.java
│   │   │   └── service/
│   │   │       └── FixedWindowRateLimiterService.java  # Core logic
│   │   ├── proto/
│   │   │   └── rate_limiter.proto                 # gRPC contract
│   │   └── resources/
│   │       └── application.yml
│   └── test/
│       └── java/com/shalvi/ratelimiter/
│           └── service/
│               └── FixedWindowRateLimiterServiceTest.java
├── docker-compose.yml
├── Dockerfile
├── pom.xml
└── README.md
```

---

## Getting Started

### Prerequisites

- Java 17+
- Docker & Docker Compose
- Maven 3.9+

### Run Locally (Docker Compose)

```bash
# Clone the repo
git clone https://github.com/Shalvi-Saxena/distributed-rate-limiter.git
cd distributed-rate-limiter

# Start Redis + App
docker-compose up --build
```

The service will be available at:
- REST: `http://localhost:8080`
- gRPC: `localhost:9090`

### Run Without Docker

```bash
# Start Redis separately
docker run -d -p 6379:6379 redis:7-alpine

# Run the app
mvn spring-boot:run
```

---

## API Reference

### REST

#### `POST /api/rate-limit/check`

Check if a request is allowed under the current window quota.

**Query Parameters**

| Parameter | Type | Description |
|---|---|---|
| `clientId` | string | Unique identifier for the caller (API key, user ID, IP) |
| `endpoint` | string | The endpoint being rate-limited |

**Example Request**

```bash
curl -X POST "http://localhost:8080/api/rate-limit/check?clientId=user-123&endpoint=/api/orders"
```

**Response — Allowed (200 OK)**

```json
{
  "allowed": true,
  "remaining": 97,
  "resetAt": 1718000060
}
```

**Response Headers**

```
X-RateLimit-Remaining: 97
X-RateLimit-Reset: 1718000060
```

**Response — Denied (429 Too Many Requests)**

```json
{
  "error": "Rate limit exceeded",
  "retryAfter": 1718000060,
  "clientId": "user-123"
}
```

#### `GET /api/rate-limit/health`

```bash
curl http://localhost:8080/api/rate-limit/health
# {"status":"UP"}
```

---

### gRPC

Proto definition: [`src/main/proto/rate_limiter.proto`](src/main/proto/rate_limiter.proto)

```protobuf
service RateLimiterService {
  rpc CheckRateLimit (RateLimitRequest) returns (RateLimitResponse);
}
```

**Example with grpcurl**

```bash
grpcurl -plaintext -d '{"client_id": "user-123", "endpoint": "/api/orders"}' \
  localhost:9090 ratelimiter.RateLimiterService/CheckRateLimit
```

**Response**

```json
{
  "allowed": true,
  "remaining": 96,
  "resetAtEpoch": 1718000060,
  "message": "Request allowed. Remaining: 96"
}
```

---

## Configuration

All values are configurable via environment variables — no code changes needed per environment.

| Variable | Default | Description |
|---|---|---|
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `RATE_LIMIT` | `100` | Max requests per window |
| `WINDOW_SIZE` | `60` | Window duration in seconds |

```bash
# Example: 10 requests per 30 seconds
RATE_LIMIT=10 WINDOW_SIZE=30 mvn spring-boot:run
```

---

## Key Design Decisions

### Atomic Lua Script
The INCR and EXPIRE operations are executed as a single atomic Lua script in Redis, preventing race conditions in concurrent environments where multiple instances of the service run simultaneously.

### Fail Open
If Redis becomes unavailable, the service **allows requests through** rather than blocking all traffic. Rate limiting is a best-effort control — denying all traffic due to an infra failure is worse than temporarily skipping enforcement.

### Per Client + Per Endpoint Isolation
Keys are namespaced as `rate_limit:{clientId}:{endpoint}:{windowEpoch}` so client A hitting `/orders` never affects client B, and different endpoints have independent quotas.

### Standard Rate Limit Headers
Every response includes `X-RateLimit-Remaining` and `X-RateLimit-Reset` headers, following the de facto industry standard used by GitHub, Stripe, and other APIs.

---

## Running Tests

```bash
mvn test
```

Test coverage includes:
- Allow under limit
- Deny when limit exceeded
- Boundary condition (exactly at limit)
- Fail open on Redis error
- Client isolation (client A denied does not affect client B)

---

## Kubernetes Deployment

```bash
# Build image
docker build -t rate-limiter:latest .

# Apply manifests (example)
kubectl apply -f k8s/

# Check pods
kubectl get pods -n rate-limiter
```

Recommended environment variables are injected via Kubernetes `ConfigMap` and `Secret`.

---

## Future Enhancements

- [ ] Sliding Window algorithm (fixes boundary burst problem)
- [ ] Spring AOP `@RateLimited` annotation for declarative per-endpoint limiting
- [ ] Per-tier quota support (free vs. paid plans)
- [ ] Prometheus metrics endpoint for rate limit hit rates
- [ ] Admin REST API to view/reset quotas per client

---

## Author

**Shalvi Saxena** — [LinkedIn](https://www.linkedin.com/in/shalvisaxena/) · [Portfolio](https://shalvi-saxena.vercel.app/) · [GitHub](https://github.com/Shalvi-Saxena)
