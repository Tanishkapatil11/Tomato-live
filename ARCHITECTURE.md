# Architecture

One Spring Boot application with separate modules.

## Diagram

```mermaid
flowchart LR
  C[Customer / Restaurant / Rider] -->|REST + JWT| API[Spring Boot API]
  P[Mock payment provider] -->|signed webhook| API
  API --> DB[(PostgreSQL)]
  DB -->|outbox| PUB[Outbox publisher]
  PUB --> MQ[[RabbitMQ]]
  MQ --> D[Dispatch worker]
  D --> DB
  D -->|nearest riders| R[(Redis GEO)]
  API -->|location pings| R
  API -->|SSE updates| C
```

## Data model

```mermaid
erDiagram
  USERS ||--o| RIDERS : is
  USERS ||--o| RESTAURANTS : owns
  RESTAURANTS ||--o{ ORDERS : receives
  USERS ||--o{ ORDERS : places
  RIDERS |o--o{ ORDERS : delivers
  ORDERS ||--o{ OFFERS : has
  RIDERS ||--o{ OFFERS : receives
  ORDERS ||--o| ASSIGNMENTS : has
  ORDERS ||--o{ ORDER_EVENTS : records
```

The full schema is in `src/main/resources/db/migration`.

## Dispatch

1. `READY` and an outbox row are saved in one transaction.
2. The publisher sends the order id to RabbitMQ.
3. The worker offers it to the nearest online rider with free capacity, for 30 seconds.
4. An unanswered offer expires and the order goes to the next rider.
5. Accept locks the order, then the rider, and checks status, expiry and capacity.

## Trade-offs

| Choice                  | Why                                        | Cost                                                |
| ----------------------- | ------------------------------------------ | --------------------------------------------------- |
| Modular monolith        | Simple to deploy and explain               | Modules scale together                              |
| Row locks               | Correct across instances                   | Requests for one order wait their turn              |
| Outbox and queue        | A queue outage does not lose orders        | Slight delay, possible duplicate messages (handled) |
| Locations only in Redis | Cheap, frequent writes                     | No location history                                 |
| SSE                     | Simpler than WebSocket for one-way updates | Subscribers held in memory, so one instance         |
| Straight-line ETA       | No map service needed                      | Ignores roads and traffic                           |

## Hosting note

The app runs background jobs. A host that stops idle containers, as Vercel does,
pauses dispatch and offer expiry until the next request starts the app again.
