# Tomato Live

Tomato Live is an order dispatch and live rider tracking service built with Java 21 and Spring Boot. PostgreSQL stores application data, Redis stores live rider locations, and RabbitMQ transports dispatch work.

Live link: https://your-app.vercel.app (API docs at `/docs`)

See [ARCHITECTURE.md](ARCHITECTURE.md) for the diagram, data model and trade-offs.

## Prerequisites

Install the following:

- Java 21
- Maven 3.9 or newer
- Docker Desktop with Docker Compose

Verify them with:

```powershell
java -version
mvn -version
docker --version
docker compose version
```

## Quick start with Docker

1. Create the local environment file:

   ```powershell
   Copy-Item .env.example .env
   ```

2. Open `.env` and set `JWT_SECRET` to at least 32 characters:

   ```dotenv
   JWT_SECRET=replace-with-a-random-secret-of-at-least-32-characters
   EVAL_MODE=true
   PAYMENT_WEBHOOK_SECRET=whsec_aiopen_r2_test
   ANTHROPIC_API_KEY=
   ```

   `EVAL_MODE=true` enables the demo actor creation endpoint. This is useful for local testing and evaluation, but should be disabled in production.

3. Build and start every service:

   ```powershell
   docker compose up --build -d
   ```

4. Confirm that all containers are running and healthy:

   ```powershell
   docker compose ps
   ```

5. Open the application:
   - Swagger/API docs: http://localhost:8080/docs
   - OpenAPI JSON: http://localhost:8080/v3/api-docs
   - Health check: http://localhost:8080/actuator/health

Stop the stack with:

```powershell
docker compose down
```

Stop the stack and remove its database/cache data with:

```powershell
docker compose down -v
```

## Verify the system

Check the health endpoint:

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
```

View service containers and logs:

```powershell
docker compose ps
docker compose logs app
docker compose logs postgres redis rabbitmq
```

Follow application logs while troubleshooting:

```powershell
docker compose logs -f app
```

## Run tests

Unit tests:

```powershell
mvn test
```

Integration and race tests require Docker:

```powershell
mvn verify
```

Run the included simulator against a running server:

```powershell
java simulator/Simulator.java http://localhost:8080
```

## Demo flow

With `EVAL_MODE=true`, create demo actors and receive test credentials:

```powershell
$body = @{
    riders = 1
    restaurants = 1
    customers = 1
    near = @{ lat = 18.5; lng = 73.8 }
    rider_capacity = 2
} | ConvertTo-Json

Invoke-RestMethod `
  -Method Post `
  -Uri http://localhost:8080/api/eval/actors `
  -ContentType "application/json" `
  -Body $body
```

Use the Swagger UI at http://localhost:8080/docs to explore authenticated endpoints. Supply a bearer token in the Swagger authorization dialog after registering or logging in.

## Test logins

Easiest: `POST /api/eval/actors` (with `EVAL_MODE=true`) returns ready-made tokens.

Or register an account, then use the returned `access_token`:

    POST /api/auth/register
    {"email":"customer@demo.test","name":"Demo Customer","password":"<12+ characters>","role":"CUSTOMER"}

Roles: CUSTOMER, RESTAURANT, RIDER.

## Feature status

| Feature                                       | Status                            |
| --------------------------------------------- | --------------------------------- |
| Auth and roles                                | Built                             |
| Order state machine, idempotent creation      | Built                             |
| Rider locations and offline detection         | Built                             |
| Dispatch with 30-second offers                | Built                             |
| Live tracking (SSE) and ETA                   | Built                             |
| Signed payment webhook                        | Built                             |
| AI support (rules, or an LLM with an API key) | Built                             |
| Rate limiting (bonus)                         | Built                             |
| Race tests and simulator                      | Written; results not yet recorded |
| Order batching, surge pricing, frontend       | Not built                         |

## AI usage log

| Date        | AI tool and work                                                                                                             | My part                                                                                         |
| ----------- | ---------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| 25 Dec 2026 | Claude reviewed my code and listed gaps                                                                                      | Built the starting code: auth, restaurant APIs, schema, order logic, webhook check, Redis store |
| 25 Dec 2026 | Claude fixed bugs and wrote dispatch, tracking, support, eval actors, rate limiting, tests, simulator, Docker files and docs | Reviewing and running the code                                                                  |
| 26 Dec 2026 | Claude helped with build and deployment errors                                                                               | Ran the builds, set up hosted services and deployed                                             |

## Architecture

    client -> REST API -> PostgreSQL (orders, riders, offers, outbox)
                             |
               outbox publisher -> RabbitMQ -> dispatch consumer -> Redis GEO
    rider ping -> Redis only
    customer   <- SSE (status, rider position, ETA)

## API

| Method and path                               | Who                         | Body                                                                                                                  |
| --------------------------------------------- | --------------------------- | --------------------------------------------------------------------------------------------------------------------- |
| POST /api/eval/actors                         | EVAL_MODE only              | `{"riders":1,"restaurants":1,"customers":1,"near":{"lat":18.5,"lng":73.8},"rider_capacity":2}`                        |
| GET /api/restaurants/{id}/menu                | any user                    |                                                                                                                       |
| POST /api/orders (Idempotency-Key)            | customer                    | `{"restaurant_id":"..","items":[{"item_id":"..","quantity":1}],"destination":{"address":"..","lat":18.5,"lng":73.8}}` |
| POST /api/orders/{id}/status                  | restaurant, rider, customer | `{"status":"READY"}` (`reason` is required to cancel)                                                                 |
| GET /api/orders/{id}                          | owner                       |                                                                                                                       |
| GET /api/orders/{id}/track                    | owner                       | SSE; `?token=` is accepted for browsers                                                                               |
| POST /api/riders/{id}/location                | that rider                  | `{"lat":18.5,"lng":73.8}`                                                                                             |
| GET /api/riders/{id}/offers                   | that rider                  |                                                                                                                       |
| POST /api/riders/{id}/offers/{offerId}/accept | that rider                  |                                                                                                                       |
| POST /api/payments/webhook                    | signed                      | `{"id":"..","type":"payment.succeeded","data":{"order_id":"..","amount":18750}}`                                      |
| POST /api/support/ask                         | order owner                 | `{"order_id":"..","question":"why is it late?"}`                                                                      |
| GET /api/admin/delays                         | admin                       |                                                                                                                       |

Money is in paise.

## Questions judges may ask

**How do you prevent double assignment?** Accept runs in one transaction. It locks the
order row, then the rider row, and re-checks the offer, order and capacity. A second
request waits for the lock, sees the order is taken and gets 409. The database also
enforces one assignment per order and `active_deliveries <= capacity`.

**What if a rider accepts after the timeout?** The expiry time is checked inside that same
transaction, so the accept gets 409 even if the background job has not run yet. The job
marks the offer expired and the order goes to the next rider.

**How do location writes scale?** A ping writes to Redis only (GEOADD and ZADD, both
logarithmic). The JWT is verified without a database read. 100 riders every 5 seconds is
20 pings per second. Riders silent for 60 seconds are removed.

**Why an outbox?** READY and the dispatch message are saved in one transaction, so a queue
outage cannot lose an order. A sweeper also re-queues any READY order with no rider.

## Bonus: rate limiting

300 requests per user, and 20 logins per IP, every 10 seconds. Excess calls get 429.

## Payment webhook

HMAC-SHA256 over `<t>.<raw body>`, constant-time comparison, 300 second tolerance.
A repeated event id returns 200 and changes nothing.

## ETA

Straight-line distance divided by an average 22 km/h. Before pickup it covers
rider to restaurant to customer, plus 10 minutes while the food is cooking.

## Limits

- One app instance: SSE subscribers are held in memory.
- Straight-line ETA ignores roads and traffic.
- No order batching or surge pricing.

## Configuration

| Variable                 | Default                                        | Purpose                                                                         |
| ------------------------ | ---------------------------------------------- | ------------------------------------------------------------------------------- |
| `JWT_SECRET`             | none                                           | Required secret used to sign access and refresh tokens                          |
| `EVAL_MODE`              | `false`                                        | Enables demo actor creation endpoints                                           |
| `PAYMENT_WEBHOOK_SECRET` | `whsec_aiopen_r2_test`                         | HMAC secret for payment webhooks                                                |
| `DATABASE_URL`           | `jdbc:postgresql://localhost:5432/tomato_live` | PostgreSQL JDBC URL                                                             |
| `DB_USER`                | `tomato`                                       | PostgreSQL username                                                             |
| `DB_PASSWORD`            | `tomato`                                       | PostgreSQL password                                                             |
| `REDIS_HOST`             | `localhost`                                    | Redis host                                                                      |
| `REDIS_PORT`             | `6379`                                         | Redis port                                                                      |
| `RABBIT_HOST`            | `localhost`                                    | RabbitMQ host                                                                   |
| `RABBIT_PORT`            | `5672`                                         | RabbitMQ port                                                                   |
| `RABBIT_USER`            | `tomato`                                       | RabbitMQ username                                                               |
| `RABBIT_PASSWORD`        | `tomato`                                       | RabbitMQ password                                                               |
| `ANTHROPIC_API_KEY`      | empty                                          | Enables Anthropic-backed support answers; otherwise fixed-rule answers are used |
| `BOOTSTRAP_ADMIN`        | `false`                                        | Creates the configured bootstrap administrator at startup                       |
| `ADMIN_EMAIL`            | `admin@tomato.live`                            | Bootstrap administrator email                                                   |
| `ADMIN_PASSWORD`         | empty                                          | Bootstrap administrator password                                                |

The complete list of optional settings is in `.env.example`.

## Troubleshooting

### Docker reports that `JWT_SECRET` is not set

Create `.env` from `.env.example` and set `JWT_SECRET` to at least 32 characters:

```powershell
Copy-Item .env.example .env
```

Then restart:

```powershell
docker compose up --build -d
```

### Port 8080 is already in use

Stop the process or container that owns port 8080, or change the host-side port mapping in `docker-compose.yml`:

```yaml
ports: ["8081:8080"]
```

If the host port changes, use `http://localhost:8081` instead.

### A container is restarting or unhealthy

Inspect status and logs:

```powershell
docker compose ps
docker compose logs app
docker compose logs postgres
docker compose logs redis
docker compose logs rabbitmq
```

### The Docker build is slow or interrupted

Retry the build after Docker has finished pulling images:

```powershell
docker compose up --build -d
```

## Deploy

Use the Dockerfile on any container host, with managed PostgreSQL, Redis and RabbitMQ.
Set the variables in `.env.example`.
