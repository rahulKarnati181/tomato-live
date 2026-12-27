# Architecture

One Spring Boot app with clear modules, PostgreSQL and Redis.

```mermaid
flowchart TB
    Users["Customers, restaurants, riders"]:::ext
    Pay["Payment provider"]:::ext

    subgraph App["Spring Boot app"]
        API["REST API<br/>auth, orders, payments, locations"]:::app
        Track["Live tracking<br/>SSE stream with ETA"]:::app
        Dispatch["Dispatch<br/>4 workers and a sweeper"]:::work
        AI["AI support<br/>3 read-only tools"]:::app
    end

    PG[("PostgreSQL<br/>orders, offers, users")]:::pg
    Redis[("Redis<br/>rider locations, dispatch queue")]:::redis
    LLM["LLM provider"]:::ext

    Users -->|"HTTPS"| API
    Pay -->|"signed webhook"| API
    API -->|"status and location events"| Track
    API -->|"READY orders, via Redis queue"| Dispatch
    API -->|"questions"| AI

    Track --> Redis
    Dispatch --> Redis
    Dispatch --> PG
    AI --> PG
    AI --> LLM

    classDef ext fill:#e2e8f0,stroke:#64748b,color:#0f172a
    classDef app fill:#dbeafe,stroke:#2563eb,color:#0f172a
    classDef work fill:#dcfce7,stroke:#16a34a,color:#0f172a
    classDef redis fill:#fee2e2,stroke:#dc2626,color:#0f172a
    classDef pg fill:#ede9fe,stroke:#7c3aed,color:#0f172a
    style App fill:transparent,stroke:#94a3b8
```

The REST API also reads and writes PostgreSQL and Redis directly. Those arrows are left out to keep the diagram readable.

| Package | Job |
|---|---|
| `auth` | Login, JWT, roles |
| `orders` | Order creation and state machine |
| `payments` | Webhook signature and idempotency |
| `location` | Rider locations in Redis |
| `dispatch` | Queue, workers, offers, accepting |
| `tracking` | Live stream and ETA |
| `support` | AI answers and delay reasons |
| `eval` | Test hook and test logins |

PostgreSQL is the source of truth. If Redis loses its data, no order is lost: the sweeper finds waiting orders in
PostgreSQL, and riders are back on the map with their next ping.

## Data model

```mermaid
erDiagram
    users ||--o| restaurants : "is a"
    users ||--o| riders : "is a"
    users ||--o{ orders : places
    restaurants ||--o{ orders : ""
    riders |o--o{ orders : ""
    riders ||--o{ offers : gets
    orders ||--o{ offers : has
    orders ||--|{ order_items : has
    orders ||--|{ order_status_history : has
    orders ||--o{ payment_events : has

    orders {
        uuid id PK
        text status
        boolean paid
        uuid rider_id FK
        text idempotency_key
    }
    riders {
        uuid id PK
        int capacity
        int active_orders
    }
    offers {
        uuid id PK
        text status
        timestamptz expires_at
    }
    payment_events {
        text id PK
        numeric amount
    }
```

Redis keys: `riders:geo` (positions), `riders:last_seen` (last ping), `dispatch:queue` (jobs), `rate:*` (request counts).

## Order states

`PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`

- Accepting needs a successful payment.
- The customer can cancel only while `PLACED`. The restaurant or an admin can cancel any time before `PICKED_UP`.
- Cancelling after assignment frees the rider and closes the offer.

## How double assignment is prevented

1. Accepting an offer locks the order row, so accepts for one order run one at a time.
2. Inside the lock we check that the offer is open, not expired, and that the order has no rider.
3. We then lock the rider row and check capacity before adding the order.
4. As a second guard, a unique index allows only one live offer per order, and a `CHECK` keeps
   `active_orders` at or below `capacity`.

Locks are always taken in the order "order, then rider", and workers skip a locked rider instead of waiting,
so they can't deadlock.

**A rider accepts after the timeout:** expiry is checked inside the locked transaction, so the rider gets
`409 OFFER_EXPIRED` even if the sweeper has not run yet. The order goes to the next rider.

## Dispatch

```mermaid
sequenceDiagram
    participant S as Restaurant
    participant A as API
    participant Q as Redis queue
    participant W as Worker
    participant R as Rider

    S->>A: Order is READY
    A->>Q: Add order (after commit)
    Q->>W: Next order
    W->>W: Find nearest free rider within 5 km
    W-->>R: Offer, open for 30 s
    alt Accepted in time
        R->>A: Accept
        A->>A: Lock, check, assign
        A-->>R: 200 ACCEPTED
    else Too late
        R->>A: Accept
        A-->>R: 409 OFFER_EXPIRED
        Note over Q,R: Sweeper queues the order again, next rider is asked
    end
```

1. `READY` is committed, then the order id goes into a Redis sorted set. An order can be in it only once.
2. A worker takes it and finds online riders within 5 km of the restaurant, nearest first.
3. Open offers count towards capacity. Riders already asked about this order go to the back.
4. The rider has 30 seconds. Every 2 seconds the sweeper queues orders that have no rider and no open offer.
   This covers timeouts, all riders being busy, and jobs lost in a crash.

## Location writes

Each ping is one Redis round trip and does not touch PostgreSQL. 1,000 riders pinging every 5 seconds is only
200 writes a second. Beyond one Redis server, keys can be split by city. We keep only the latest position, not a history.

## Live tracking

Server-Sent Events, because data only flows from server to customer. Every event carries the full state, so a client
that reconnects is correct after one event. Each client has its own virtual thread, so a slow one delays nobody else.

ETA = the remaining distance (straight line × 1.3, at 20 km/h) plus fixed times for the steps still ahead:

| Status | Fixed time added |
|---|---|
| `PLACED`, `ACCEPTED` | 15 min cooking + 5 min to find a rider |
| `READY`, no rider yet | 5 min to find a rider |
| `READY`, rider assigned | 2 min pickup |
| `PICKED_UP` | none, only the trip to the customer |

If the assigned rider is offline, we send no ETA instead of guessing.

## Payment webhook

HMAC-SHA256 over the raw body, compared in constant time. Signatures older than 5 minutes are rejected. The event id is
the primary key of `payment_events`, so a repeated event returns `200 duplicate` and changes nothing.

## AI support

The LLM can only call three read-only tools, which run as the logged-in user, so permission does not depend on the prompt.
An answer given without a tool call is thrown away. The response also includes the real order data next to the text.
If the LLM is down or over its limit, the answer is built from the data. Delay reasons come from fixed time limits per
step, not from AI, so ops can count and trust them.

## Trade-offs and known limits

- **Redis queue, not Kafka or RabbitMQ:** one less service to run. The sweeper covers lost jobs.
- **Tracking streams live in one app's memory:** running several copies needs Redis pub/sub between them.
- **Item prices come from the request:** there is no menu service. A missing price counts as 100.
- **A missing drop location** is placed about 1.5 km from the restaurant, and distance is not limited.
- **ETA is an estimate:** no real roads or traffic, and cooking time does not count down on the tracking stream.
- **Rate limits use fixed one-minute windows**, so a short burst across two minutes can pass.
- **Free LLM tier:** we send no names, emails or coordinates, but the customer's question is sent as typed.
