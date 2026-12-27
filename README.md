# Tomato Live

Order dispatch and live tracking backend for a food delivery app: orders, payments, nearest-rider dispatch,
live tracking with ETA, and AI support.

- **Live:** https://tomato-live-production-72e331ee.up.railway.app
- **API docs:** https://tomato-live-production-72e331ee.up.railway.app/docs
- **Design:** [ARCHITECTURE.md](ARCHITECTURE.md)

Java 25, Spring Boot 4, PostgreSQL 17, Redis 7.

## Run locally

Needs Java 25 and Docker.

```bash
cp .env.example .env      # then fill in the values
docker compose up -d      # Postgres and Redis
./mvnw spring-boot:run    # http://localhost:8080/docs
```

| Variable | Meaning |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_URL`, `PORT` | Have local defaults that match `compose.yaml` |
| `JWT_SECRET` | Required. Create one with `openssl rand -base64 48` |
| `WEBHOOK_SECRET` | Required. Signs payment webhooks |
| `EVAL_ENABLED` | `true` turns on `/api/eval/actors` and the test logins |
| `LLM_API_KEY` | Optional. Without it, support answers come straight from the data |
| `LLM_BASE_URL`, `LLM_MODEL` | Any OpenAI-compatible provider. Default: Gemini |

## Test logins

Password for all: `Tomato@123`

| Role | Email |
|---|---|
| Customer | customer@tomato.test |
| Restaurant | restaurant@tomato.test |
| Rider | rider@tomato.test |
| Admin | admin@tomato.test |

Send the token from `POST /api/auth/login` as `Authorization: Bearer <token>`.

## Main endpoints

| Endpoint | Who |
|---|---|
| `POST /api/auth/login` | Anyone |
| `GET /api/auth/me` | Any logged-in user |
| `POST /api/orders` (header `Idempotency-Key`) | Customer |
| `GET /api/orders/{id}` | Anyone involved in the order |
| `GET /api/orders/{id}/track` (Server-Sent Events) | Anyone involved in the order |
| `POST /api/orders/{id}/status` | Restaurant: `ACCEPTED`, `READY`. Assigned rider: `PICKED_UP`, `DELIVERED`. `CANCELLED`: customer while `PLACED`, restaurant or admin before pickup |
| `POST /api/riders/{id}/location` | That rider |
|`GET /api/riders/{id}/location` | That rider, or an admin |
| `GET /api/riders/{id}/offers` | That rider |
| `POST /api/riders/{id}/offers/{offerId}/accept` | That rider |
| `POST /api/payments/webhook` (header `X-Signature`) | Payment provider |
| `POST /api/support/ask` | Any logged-in user |
| `GET /api/support/delays` | Admin |

Every error looks like `{"error": {"code", "message", "details"}}`.

Track an order: `curl -N -H "Authorization: Bearer <token>" <url>/api/orders/<id>/track`

Log in:

```bash
curl -X POST <url>/api/auth/login -H "Content-Type: application/json" \
  -d '{"email": "customer@tomato.test", "password": "Tomato@123"}'
```

## Tests and simulator

```bash
./mvnw test    # needs Docker; starts its own Postgres and Redis
WEBHOOK_SECRET=<secret> java scripts/Simulator.java http://localhost:8080 200 100 60
```

The simulator runs 200 orders with 100 moving riders and fails on any double assignment or overloaded rider.

## Feature status

| Feature | Status |
|---|---|
| M1 Auth, roles, validation, one error format | Done |
| M2 Order states, cancellation rules, idempotent creation | Done |
| M3 Rider locations, offline after 60 s | Done |
| M4 Dispatch: nearest rider, 30 s to accept, safe in parallel | Done |
| M5 Live tracking with ETA | Done |
| M6 Signed, idempotent payment webhook | Done |
| M7 AI support with tool calls, delay reasons | Done |
| G1 Dispatch race tests | Done |
| G2 Simulator | Done |
| Bonus: rate limiting | Done |
| Bonus: batching, surge-aware assignment | Not built |

## AI usage log

I used AI assistants (Claude Code for concepts) throughout this project.

- **Planning:** Claude broke the brief into phases, and I chose the stack and hosting.
- **Code:** Claude helped with the code drafting. I reviewed each file, made the necessary adjustments, and ran and debugged the application.
- **Tests and simulator:** drafted by Claude and run by me.
- **Docs:** drafted by Claude and checked by me.