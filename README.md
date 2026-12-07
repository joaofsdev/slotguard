# SlotGuard

**English** · [Português](README.pt-BR.md)

Java 21 · Spring Boot 3.5 · PostgreSQL 18 · RabbitMQ · OpenTelemetry · Testcontainers · Docker

[![CI](https://github.com/joaofsdev/slotguard/actions/workflows/ci.yml/badge.svg)](https://github.com/joaofsdev/slotguard/actions/workflows/ci.yml)

## Try it in 2 minutes

Two customers can never book the same slot, not even at the same instant. Here 20 of them try at once
and exactly one wins:

![scripts/race.sh: 20 simultaneous bookings for one slot, 1 x 201 Created, 19 x 409 Conflict, 1 confirmed booking](docs/images/race.gif)

*Recorded locally with Docker.*

Open **https://slotguard-bygh.onrender.com**, which goes to the Swagger UI. It is a free instance,
awake on weekdays from 07:00 to 20:00 Brasília time; at other times the first request may take about
2 minutes while it starts, so open
[`/actuator/health`](https://slotguard-bygh.onrender.com/actuator/health) first to wake it. In
Swagger, use **Try it out** on each operation:

1. **Create a customer and log in.** In *Authentication*, `POST /api/v1/auth/register` with this body.
   **Change the e-mail** to one of your own, such as `your-name+slotguard@example.com`: each e-mail
   registers only once, and nothing is ever sent to it.
   ```json
   {"email": "your-name+slotguard@example.com", "password": "correct-horse-battery", "role": "CUSTOMER", "name": "Your Name"}
   ```
   Then `POST /api/v1/auth/login` with the same e-mail and password, copy `accessToken`, click
   **Authorize** (top right), paste it and close the dialog.
2. **Find a free slot.** In *Public catalogue*, `GET /api/v1/providers/{slug}/offerings` with slug
   `demo-barber`, and copy the `id` of "Haircut". In *Slots*, `GET /api/v1/providers/{slug}/slots` with
   slug `demo-barber`, that id as `offeringId` and a `date` such as tomorrow (`YYYY-MM-DD`); copy one
   `startAt`.
3. **Book it.** In *Bookings*, `POST /api/v1/bookings`:
   ```json
   {"offeringId": "paste the Haircut id", "startAt": "paste the startAt"}
   ```
   The answer is `201 Created`. Send it again: `409 Conflict`, `slot-already-taken`.
   `GET /api/v1/customers/me/bookings` lists your bookings.

The race in the GIF, on your machine (Java 21, Docker, bash and curl; Git Bash on Windows). Start
the app, which brings up Postgres and RabbitMQ from `compose.yaml` (see [Run locally](#run-locally)),
then run the race in another terminal:

```bash
cp .env.example .env              # then set JWT_SECRET (openssl rand -base64 32)
./mvnw spring-boot:run            # the API on http://localhost:8080
scripts/race.sh                   # in another terminal; BASE_URL defaults to http://localhost:8080
```

Against production instead, it creates throwaway accounts there (one provider and 20 customers), like
the [load test](#latency-under-load-k6), and its setup takes a minute or two. On the free plan's
0.1 CPU some requests may get no answer and show up as "No response"; what counts is the number of
201s and of confirmed bookings:

```bash
BASE_URL=https://slotguard-bygh.onrender.com scripts/race.sh
```

**A scheduling API for independent professionals where two customers can never book the same slot,
even under concurrent requests, and no booking notification is lost, even when the message broker
is down.**

- **Production:** https://slotguard-bygh.onrender.com opens the Swagger UI (free instance: kept
  awake on weekdays from 07:00 to 20:00 Brasília time; at other times the first request may wait
  about 2 minutes while it starts, see [Deploy](#deploy))
- **Swagger UI:** https://slotguard-bygh.onrender.com/swagger-ui.html
- **CI:** [GitHub Actions](https://github.com/joaofsdev/slotguard/actions/workflows/ci.yml)

What it demonstrates, with tests that prove each point:
- **Concurrency:** 50 simultaneous requests for one slot → exactly one `201`, 49 `409`. The database
  decides (exclusion constraint), and an advisory lock keeps losers fast instead of deadlocked.
- **Reliable messaging:** transactional outbox, relay with `FOR UPDATE SKIP LOCKED`, idempotent
  consumer, retries and a dead letter queue, out-of-order events handled.
- **Observability:** one trace from `POST /bookings` through the outbox and RabbitMQ to the
  notification, JSON logs carrying the trace id, Prometheus metrics.
- **Operations:** a 512 MB Docker image sized by measurement, health groups that survive a broker
  outage, deploy only after a green build.

## Architecture

A modular monolith ([ADR 0007](docs/adr/0007-modular-monolith.md)): five business modules, each
hexagonal (domain → application ports → adapters), with boundaries enforced by ArchUnit. Bookings and
their events commit in one transaction; notifications are reached only through RabbitMQ.

```mermaid
flowchart TB
    client(["Client"]) -- "HTTPS + JWT" --> web["Web adapters<br/>controllers, ProblemDetail"]

    subgraph booking["booking module (hexagonal)"]
        direction LR
        bport["port.in<br/>BookingUseCase"] --> bsvc["BookingService<br/>domain rules"] --> bout["port.out<br/>repository, event publisher"]
    end
    others["auth · provider · customer<br/>same shape"]
    web --> bport
    web --> others
    bsvc -. "port.in only" .-> others

    bout -- "one transaction:<br/>advisory lock → INSERT booking → INSERT outbox_event" --> db[("PostgreSQL<br/>booking: EXCLUDE booking_no_overlap<br/>outbox_event")]
    db --> relay["Outbox relay<br/>every 1 s, FOR UPDATE SKIP LOCKED"]
    relay -- "publish, wait for confirm" --> mq{{"RabbitMQ<br/>slotguard.events"}}

    subgraph notification["notification module (hexagonal)"]
        direction LR
        listener["listener"] --> nsvc["BookingNotificationService<br/>idempotent, per-booking lock"] --> sender["NotificationSender<br/>log or Resend"]
    end
    mq -- "booking.*" --> listener
    mq -. "failed 4×" .-> dlq[["dead letter queue"]]
    nsvc --> ndb[("PostgreSQL<br/>processed_message, notification_log")]
```

How a concurrent booking is decided is in the sequence diagram under
[Concurrency](#concurrency-why-the-database-decides-who-gets-the-slot); the outbox flow in detail is
under [Reliable messaging](#reliable-messaging-outbox-relay-and-an-idempotent-consumer).

## Architecture decisions & trade-offs

Each decision has an ADR (context, decision, consequences, alternatives) in [docs/adr](docs/adr).

| Decision | Chosen | Instead of | Why, in one line |
|---|---|---|---|
| Prevent double booking | PostgreSQL exclusion constraint ([0005](docs/adr/0005-exclusion-constraint-for-double-booking.md)) | Pessimistic lock + check in Java; optimistic locking | Holds for every writer and instance; optimistic locking cannot see a *new* conflicting row |
| Make losers fail fast | Per-provider advisory lock before the insert ([0001](docs/adr/0001-serialize-booking-inserts-per-provider.md)) | Constraint alone; retry on deadlock | Simultaneous overlapping inserts deadlocked (49 × `500` after ~39 s in 7 of 20 runs) |
| Publish events | Transactional outbox + relay ([0002](docs/adr/0002-transactional-outbox.md)) | Publish in/after the transaction; CDC (Debezium) | No lost or phantom events, bookings work with the broker down; CDC needs Kafka Connect to run |
| Handle redeliveries | Idempotent consumer, retry 4×, DLQ ([0003](docs/adr/0003-idempotent-consumer-retry-and-dlq.md)) | Exactly-once delivery | At-least-once is what brokers give; dedup by message id in the same transaction as the work |
| Follow a request across the queue | `traceparent` saved in the outbox ([0004](docs/adr/0004-trace-context-through-the-outbox.md)) | A new trace per relay run | One booking = one trace, from HTTP to the notification |
| Authentication | 15-min JWT + rotating opaque refresh token with reuse detection ([0006](docs/adr/0006-stateless-jwt-with-refresh-token-rotation.md)) | Server sessions; long-lived JWT | No lookup per request, revocation where it matters |
| Shape of the system | Modular monolith, hexagonal modules ([0007](docs/adr/0007-modular-monolith.md)) | Microservices | One transaction where consistency matters; boundaries enforced by tests, not network hops |
| Deploy and operate | Render free tier + Neon + CloudAMQP + Grafana Cloud, deploy from CI ([0008](docs/adr/0008-deployment-and-operations.md)) | Auto-deploy; a VM | Only tested commits go live; no server to administer; no secret in the repository |

What was consciously **not** done: no Kafka, Redis or microservices (not needed at this scale), no
cleanup job for published outbox rows yet ([Known limitations](#known-limitations)), real e-mail
sending not validated end to end, Prometheus endpoint not public in production.

## Numbers

Every number below was measured, with its date, environment and the command that reproduces it.

### Latency under load (k6)

| Environment | Date | `POST /bookings` p95 | `GET /slots` p95 | Requests | Errors |
|---|---|---|---|---|---|
| Local Docker, 512 MB / 1 CPU | 2026-12-02 | **111 ms** | **80 ms** | 25,784 (203/s) | 0 |
| Production (Render free + Neon + CloudAMQP) | 2026-12-07 | **1.99 s** | **796 ms** | 1,765 (11/s) | 0 |

- **Local:** the production image (`SPRING_PROFILES_ACTIVE=prod`, OpenTelemetry agent on, Hikari pool
  of 5) in `docker run --memory=512m --cpus=1`, PostgreSQL 16 (what `compose.yaml` used then) and
  RabbitMQ from `compose.yaml`, on a Windows 11 machine with Docker Desktop. k6 2.4.0 in a container
  on the same Docker network, 10 virtual users, 60 s per scenario, after a discarded 30 s warm-up
  run. Every booking is a different slot (no conflicts); slots are queried for a random provider
  and day.
- **Memory** of that container under the load: peak 447 MiB of 512, no restart. With the first plan's
  `-XX:MaxRAMPercentage=75` it peaked at ~494 MiB, too close to the limit; the reasons and the chosen
  flags are in [ADR 0008](docs/adr/0008-deployment-and-operations.md).
- **No event lost under load:** counting every load run made on that database, 48,526 outbox events =
  48,526 processed messages = 48,526 notifications, nothing in the dead letter queue. Right after the
  last run no event was waiting in the outbox, but about 12,600 messages were still queued for the
  single notification consumer, which then worked through all of them.
- **Render's free plan has 0.1 CPU, a tenth of the CPU used above**, so production will be much slower.
  The same image limited to `--cpus=0.1` locally, with the production JIT setting (2026-12-04, 10
  virtual users, 60 s per scenario, no warm-up): p95 3.7 s for `POST /bookings` and 1.2 s for
  `GET /slots`, 0 errors. With the full JIT: 4.8 s and 3.2 s. Start-up times are under [Deploy](#deploy).
- **Production:** https://slotguard-bygh.onrender.com on Render's free plan (0.1 CPU, 512 MB, C1 only),
  region Virginia, with Neon PostgreSQL 18 and CloudAMQP in us-east-1; traces to Grafana Cloud.
  k6 2.4.0 in Docker on the development machine, over the internet: 10 virtual users, 60 s per
  scenario, instance already awake, no warm-up run. 524 bookings (all `201`) and 1,181 slot queries (all `200`); the other 60
  requests are the script's setup. Medians: 1.10 s and 495 ms. Every number includes the trip from the
  client to Render: a request that does nothing (`/actuator/health/liveness`) took about 0.18 s from
  there. Production was faster than the local `--cpus=0.1` run above; the reason was not measured.

```bash
# Local: start the image (see "Run with Docker") with --cpus=1 added, run this once to warm up, then
# again to measure. (The measured run had k6 and the API on one Docker network, not through the host.)
docker run --rm -i -e BASE_URL=http://host.docker.internal:8080 -e DURATION=60s grafana/k6 run - < load-test/booking.js
# Production (creates throwaway accounts and bookings there):
docker run --rm -i -e BASE_URL=https://slotguard-bygh.onrender.com -e DURATION=60s grafana/k6 run - < load-test/booking.js
```

Wake the service first (one request to `/actuator/health`), or the cold start lands in the first
scenario. `VUS` (default 10) and `DURATION` (default 30s per scenario) are environment variables.

### Double booking: 50 simultaneous requests for one slot

Measured on the development machine (Windows 11, Docker Desktop, PostgreSQL 16 in Testcontainers,
the version the tests used then, HikariCP pool of 10 connections) on 2026-12-02.

| Code | `booking_no_overlap` | Confirmed bookings for the slot | Responses |
|---|---|---|---|
| `if (free) insert` | dropped | **2, 7, 8** (3 runs) | one `201` per confirmed booking, `409` for the rest |
| `if (free) insert` | present | **1** (3 runs) | 1 × `201`, 49 × `409` |
| SlotGuard (no `if`) | present | **1** (every run) | 1 × `201`, 49 × `409` |

Without the constraint the count changes from run to run (earlier runs during development gave 5,
6, 7 and 10), because it depends on how many checks run before the first commit. It can never go
above the pool size: a new transaction only gets a connection after another one has finished, and
in this experiment that means a booking is already committed and visible to its check.

Reproduce (prints lines starting with `[experiment]`):

```bash
./mvnw test -Dtest=DoubleBookingExperimentTest -Dslotguard.experiments=true
```

`DoubleBookingExperimentTest` swaps the booking repository for one that checks before inserting
(a test bean; the HTTP, service and transaction path is the production one) and drops the
constraint for the first scenario. It runs in its own Spring context and PostgreSQL container and is
skipped by `./mvnw verify`, because it asserts that a race happens.

### Deadlocks: constraint alone vs. constraint + advisory lock

The official 50-request test, repeated 20 times in one JVM:

| Version | Outcome of the 20 repetitions | Time for the 50 requests |
|---|---|---|
| Constraint only | 13 × (1 `201`, 49 `409`); **7 × (1 `201`, 49 `500`)** | 65–93 ms; the failures ~39 s |
| Constraint + per-provider advisory lock | 20 × (1 `201`, 49 `409`) | 93–172 ms |

Reproduce the first row by removing the `lockBookingsOfProvider` call in
`BookingPersistenceAdapter.insert` and raising `@RepeatedTest(5)` to 20 in
`BookingConcurrencyIntegrationTest`.

## Run locally

Requirements: Java 21 and Docker.

```bash
cp .env.example .env              # then set JWT_SECRET (openssl rand -base64 32)
./mvnw spring-boot:run            # starts Postgres, RabbitMQ and Grafana via compose.yaml
```

- Swagger UI: http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health
- RabbitMQ management (queues, dead letter queue): http://localhost:15672 (guest/guest)
- Grafana (traces in Tempo): http://localhost:3000
- Metrics: http://localhost:8080/actuator/prometheus

### Run with Docker (the production image)

```bash
docker compose up -d                      # Postgres, RabbitMQ, Grafana
docker build -t slotguard .
docker run --rm -p 8080:8080 --memory=512m --env-file .env \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://host.docker.internal:5432/slotguard \
  -e SPRING_DATASOURCE_USERNAME=slotguard -e SPRING_DATASOURCE_PASSWORD=slotguard \
  -e SPRING_RABBITMQ_ADDRESSES=amqp://guest:guest@host.docker.internal:5672 \
  -e OTEL_EXPORTER_OTLP_ENDPOINT=http://host.docker.internal:4318 \
  slotguard
```

The image runs the `prod` profile: only `/actuator/health` is exposed, so use the dev setup above for
metrics.

## Tests

```bash
./mvnw verify                     # unit, architecture (ArchUnit) and integration tests (Testcontainers) + JaCoCo
```

234 tests on 2026-12-07 (2 of them skipped: the opt-in experiment described in [Numbers](#numbers)),
about 1.5 minutes on the development machine. JaCoCo line coverage 95%, branch coverage 77%
(report in `target/site/jacoco/index.html`). Docker must be running.

- Integration tests use real PostgreSQL and RabbitMQ (Testcontainers), real HTTP on a random port, and
  a controllable clock. RabbitMQ sits behind Toxiproxy so tests can cut the broker.
- Concurrency rules are tested with threads released together by a `CountDownLatch`, repeated because
  races do not fail every time.
- The JVM runs in `Asia/Kolkata` (UTC+5:30) on purpose, so code that depends on the server's time zone
  fails everywhere, including CI.

## Deploy

Production runs the same Docker image on Render's free tier
([ADR 0008](docs/adr/0008-deployment-and-operations.md)):

| Piece | Service | Configured by |
|---|---|---|
| API (Docker, 512 MB) | Render web service, `render.yaml` Blueprint, `autoDeploy: false` | `render.yaml` |
| PostgreSQL | Neon, direct endpoint, `sslmode=require` | `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` |
| RabbitMQ | CloudAMQP, `amqps://` | `SPRING_RABBITMQ_ADDRESSES` |
| Traces | Grafana Cloud (OTLP) | `OTEL_EXPORTER_OTLP_ENDPOINT`, `OTEL_EXPORTER_OTLP_HEADERS` |
| Access-token key | — | `JWT_SECRET` |

- **Secrets** live only in Render's dashboard (`sync: false` in `render.yaml`) and in GitHub
  secrets. Nothing secret is in the repository or the image.
- **Deploys happen only after a green build.** `.github/workflows/ci.yml` runs `./mvnw verify`,
  builds the image, then calls Render's deploy hook (`RENDER_DEPLOY_HOOK_URL` secret). The deploy job
  runs only while the repository variable `RENDER_DEPLOY_ENABLED` is `true` (it is, since 2026-12-07).
- **Health:** Render checks `/actuator/health/readiness` (app + database). RabbitMQ is visible in
  `/actuator/health` but not part of readiness or liveness: with the broker down, bookings keep working
  and their events wait in the outbox.
- **`/actuator/prometheus` is not exposed in production.** ADR 0008 lists the ways to collect the
  metrics (private port, credentials, or OTLP push).
- **The free instance sleeps after 15 minutes without traffic**, and the outbox relay and the
  notification consumer sleep with it: events wait in the outbox until a request wakes the instance.
  Nothing is lost; notifications are delayed.
- **Awake on weekdays, 07:00–20:00 Brasília time.** An external scheduler (cron-job.org) calls
  `/actuator/health/liveness` every 10 minutes (`*/10 7-19 * * 1-5`, `America/Sao_Paulo`); liveness
  does not touch the database. Not around the clock, because of the database's free plan: while the
  app is awake the outbox relay queries the database every second, so Neon's compute never suspends,
  and Neon's free plan has 100 compute-hours a month. Always on (about 186 hours at the smallest
  compute) would use them up around the middle of the month and leave the API without a database
  until the next one. These hours (about 13 a day, 23 weekdays at most) use at most about 75.
- **Waking up is slow on 0.1 CPU, so production uses only the JVM's fast JIT compiler (C1):**
  `JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1` in `render.yaml`. Start-up drops from 291 s to **153 s**.
  The trade-off: code is less optimized, so under long sustained load the API would be slower than
  with the full compiler. Process start to ready, production image, `--memory=512m`, existing database
  schema, measured locally on 2026-12-04:

  | CPU | Configuration | Start-up |
  |---|---|---|
  | 0.1 | **C1 only (production)** | **153 s** (158 s on an empty database) |
  | 0.1 | full JIT (the image's default) | 291 s |
  | 0.1 | full JIT, `OTEL_JAVAAGENT_ENABLED=false` (no traces) | 191 s |
  | 0.1 | C1 only, no agent | 91 s |
  | 0.5 | full JIT | 56 s |

  On Render itself, the first start (empty database, 11 migrations applied in 0.7 s) had the web
  server listening 128 s after the JVM started (deploy log, 2026-12-07).

### Demo data and the race GIF

`scripts/seed-demo.sh` creates the demo provider of [Try it in 2 minutes](#try-it-in-2-minutes)
through the public API (bash and curl): `demo-barber`, a 30-minute "Haircut" and availability every
day 08:00–20:00 in `America/Sao_Paulo`. Running it again changes nothing. Its password comes from the
environment, never from the repository; `read -s` keeps it out of the shell history:

```bash
read -rsp 'Demo provider password: ' DEMO_PROVIDER_PASSWORD && export DEMO_PROVIDER_PASSWORD
BASE_URL=https://slotguard-bygh.onrender.com scripts/seed-demo.sh
```

The GIF is recorded with [VHS](https://github.com/charmbracelet/vhs) in Docker from
`docs/demo/race.tape` (`docs/demo/Dockerfile` adds curl to the VHS image), against the app running
locally as above. `BASE_URL` can point elsewhere; the tape creates the same throwaway accounts as
`scripts/race.sh` wherever it points:

```bash
docker build -t slotguard-vhs docs/demo
docker run --rm -v "$PWD:/vhs" -e BASE_URL=http://host.docker.internal:8080 slotguard-vhs docs/demo/race.tape
```

On Git Bash (Windows), put `MSYS_NO_PATHCONV=1` before `docker run` and use `"$(pwd -W):/vhs"`.

## Bookings

| Endpoint | Who | What it does |
|---|---|---|
| `GET /api/v1/providers/{slug}/offerings` | anyone | The provider's active offerings (id, name, duration, price), by name |
| `GET /api/v1/providers/{slug}/slots?offeringId=&date=` | anyone | Free start times of one local date |
| `POST /api/v1/bookings` | CUSTOMER | Books `{offeringId, startAt}`; `201` with `Location: /api/v1/bookings/{id}` |
| `GET /api/v1/bookings/{id}` | its customer or its provider | One booking |
| `POST /api/v1/bookings/{id}/cancel` | its customer or its provider | Cancels it and frees the time |
| `GET /api/v1/providers/me/bookings?from=&to=&page=&size=` | PROVIDER | Bookings starting in `[from, to)`, oldest first |
| `GET /api/v1/customers/me/bookings?page=&size=` | CUSTOMER | Own bookings, newest first |

A booking that belongs to someone else answers `404 booking-not-found`, exactly like one that does
not exist, so trying ids reveals nothing. Pages hold at most 100 items.

- **The client sends only `startAt`.** The end comes from the offering's duration, so a booking of
  the wrong length cannot be requested. `startAt` must be one of the slots the API lists: in the
  future, on the 15-minute grid, and with the whole booking inside one availability window.
- **Offering durations are multiples of 15 minutes** (15 to 720), the same step as the grid, so
  back-to-back bookings fill a window with no unbookable gaps. Checked in the domain (`422`) and by
  the `offering_duration_step_ck` constraint.
- **Daylight saving time.** Availability is local time in the provider's zone; slots are UTC
  instants. Each window is first turned into a real interval, then cut every 15 real minutes. On the
  day clocks spring forward, the missing local hour simply has no slots. On the day they fall back,
  the repeated hour is offered twice: in New York on 2026-11-01, `localStart` is `01:00` for both
  `05:00Z` and `06:00Z`, and both can be booked. Clients should always send back `startAt` (UTC).

### 409 or 422?

- **409 Conflict:** the request is valid, but the current state of what it targets (or a concurrent
  request) prevents it. Unique values already taken, a booking's lifecycle, a lost race.
- **422 Unprocessable Content:** the request itself breaks a business rule. It fails whatever other
  bookings or accounts exist; the client has to change what it sends.

| Status | Code | When |
|---|---|---|
| 409 | `slot-already-taken` | Another confirmed booking of the provider overlaps (the `booking_no_overlap` constraint) |
| 409 | `booking-already-cancelled` | Cancelling a cancelled booking |
| 409 | `booking-already-started` | Cancelling at or after the start: the booking is now history |
| 409 | `booking-modified-concurrently` | The booking changed between read and write (`@Version`) |
| 409 | `email-already-registered`, `slug-already-taken` | Unique index |
| 409 | `data-conflict` | Any other integrity violation (fallback) |
| 503 | `temporarily-unavailable` | Booking only: a database lock was not obtained within 2 s, or a deadlock. Comes with `Retry-After: 1`; the same request may succeed |
| 422 | `start-in-the-past` | The requested start is not in the future |
| 422 | `outside-availability` | Off the 15-minute grid, or not fully inside an availability window |
| 422 | `invalid-time-range` | `to` is not after `from` |
| 422 | `invalid-offering-duration`, `invalid-offering-name`, `invalid-offering-price` | Offering rules |
| 422 | `invalid-availability-window`, `overlapping-availability` | Windows in the same request |
| 422 | `invalid-time-zone`, `invalid-slug`, `invalid-provider-name`, `invalid-customer-name` | Profile rules |
| 422 | `weak-password`, `password-too-long` | Password policy |

Two cases near the line. `booking-already-started` is 409 while `start-in-the-past` is 422: the
first targets a booking that exists and whose state moved on; the second asks for something that can
never exist. `outside-availability` is 422 even though availability is data the provider can change:
it defines what may be requested, like a menu, while the conflict case (another booking took the
time) is the 409.

## Concurrency: why the database decides who gets the slot

The obvious implementation has a race condition:

```java
if (bookingRepository.existsOverlapping(providerId, start, end)) {  // 1. check
    throw new SlotAlreadyTakenException(...);
}
bookingRepository.save(booking);                                    // 2. insert
```

Two requests can both run step 1 before either runs step 2: both see a free slot and both insert.
This is not theoretical: with exactly that code and no database constraint, 50 simultaneous
requests for one slot confirmed between 2 and 10 bookings (see [Numbers](#numbers)).

SlotGuard puts the rule in PostgreSQL instead, as an exclusion constraint:

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;
ALTER TABLE booking ADD CONSTRAINT booking_no_overlap
  EXCLUDE USING gist (provider_id WITH =, tstzrange(start_at, end_at, '[)') WITH &&)
  WHERE (status = 'CONFIRMED');
```

- It rejects any **overlap** for the same provider, not only equal start times: 10:00–11:00 and
  10:30–11:30 conflict, while back-to-back 10:00–11:00 and 11:00–12:00 do not (`'[)'` is half-open).
- Only `CONFIRMED` rows count, so cancelling a booking frees its time.
- The losing `INSERT` fails with SQLState `23P01`. The persistence adapter translates exactly that
  constraint into `SlotAlreadyTakenException`, which the API returns as `409` with
  `type: urn:slotguard:problem:slot-already-taken`.

### The deadlock the constraint caused on its own

The first version relied on the constraint alone, and its 50-request test passed in CI. Repeating
that test 20 times showed a problem: in 7 of the 20 repetitions the 49 losers got **HTTP 500 after
about 39 seconds** instead of an immediate 409. There was still exactly one booking: the guarantee
held, but the answer and the latency were wrong.

The cause is how PostgreSQL checks an exclusion constraint: it adds the new index entry first and
only then looks for conflicting entries. When two overlapping `INSERT`s run at the same instant, each
finds the other's uncommitted entry and waits for the other transaction to finish: a deadlock.
PostgreSQL detects it after `deadlock_timeout` (1 s) and aborts one transaction (SQLState `40P01`),
the same wait forms again among the remaining ones, and while all 10 pooled connections were stuck
in that loop the other requests gave up waiting for a connection (30 s).

The fix ([ADR 0001](docs/adr/0001-serialize-booking-inserts-per-provider.md)): before its
`INSERT`, a booking transaction takes a PostgreSQL advisory lock for that provider, held until commit:

```sql
SET LOCAL lock_timeout = '2s';
SELECT pg_advisory_xact_lock(1, hashtext(provider_id::text));  -- namespace 1 = booking inserts
```

Inserts for the same provider now run one after another, so the second `INSERT` finds the first
booking already committed and fails at once with `23P01`. Result: 20 of 20 repetitions with one
`201` and 49 `409`, in 93–172 ms for all 50 requests. Bookings of other providers never wait for
each other. The lock does not replace the constraint: without the constraint, two queued inserts
would both succeed.

No lock wait can hold a connection for long: `lock_timeout` stops any wait after 2 s. If that
happens (`55P03`), or a deadlock still occurs for some other reason (`40P01`), the API answers
`503 temporarily-unavailable` with `Retry-After: 1`, because the slot may be free and the same request
may succeed. `BookingLockFailureIntegrationTest` produces both errors for real with a second
database connection.

```mermaid
sequenceDiagram
    autonumber
    participant A as Customer A
    participant B as Customer B
    participant API as SlotGuard API
    participant DB as PostgreSQL
    A->>API: POST /bookings (Tue 10:00)
    B->>API: POST /bookings (Tue 10:00)
    API->>DB: tx 1: advisory lock (provider) - granted
    API->>DB: tx 2: advisory lock (provider) - waits
    API->>DB: tx 1: INSERT booking (A)
    DB-->>API: tx 1 COMMIT ok, lock released
    API-->>A: 201 Created
    API->>DB: tx 2: lock granted, INSERT booking (B)
    DB-->>API: tx 2 fails: 23P01 booking_no_overlap
    API-->>B: 409 slot-already-taken (ProblemDetail)
```

**Tests** (`BookingConcurrencyIntegrationTest`, Testcontainers PostgreSQL, real HTTP):
50 requests for the same slot are released together with a `CountDownLatch` → exactly one `201`,
49 `409`, one `CONFIRMED` row, repeated 5 times per build because the deadlock was a race. The same
holds for 50 requests split between two overlapping times. Two parallel cancels of one booking →
one `200`, one `409` (optimistic locking with `@Version`).

Other choices:
- *Check inside a lock, no constraint* (the same lock, then "is it free?" in Java) is correct only
  as long as every code path takes the lock. The constraint holds for any writer, including a manual
  SQL fix, so it stays the guarantee and the lock is only there to make losing fast.
- *Retry on deadlock* instead of the lock would still pay 1 s per deadlock while holding connections.
- *Optimistic locking* cannot help: the conflicting booking is a *new* row, there is no existing
  version to compare.

## Reliable messaging: outbox, relay and an idempotent consumer

When a booking is confirmed or cancelled, the customer gets a notification. It must not be lost,
must not be sent twice, and must never announce a booking that was rolled back.

```mermaid
flowchart LR
    subgraph TX["one database transaction (POST /bookings)"]
        B["INSERT booking"] --> O["INSERT outbox_event"]
    end
    O -. after commit .-> R["Outbox relay<br/>every 1 s, FOR UPDATE SKIP LOCKED"]
    R -- "publish, wait for confirm" --> X(["slotguard.events<br/>topic exchange"])
    R -- "ack → published_at" --> O
    X -- "booking.*" --> Q[["notification.booking-events"]]
    Q --> C["Consumer: INSERT processed_message<br/>ON CONFLICT DO NOTHING → send → notification_log"]
    C -- "failed 4 times" --> D[["notification.booking-events.dlq"]]
```

- **Transactional outbox** ([ADR 0002](docs/adr/0002-transactional-outbox.md)). The booking and an
  `outbox_event` row commit together; nothing is sent to RabbitMQ inside that transaction. Publishing
  before the commit could announce a booking that is then rolled back; publishing after it loses the
  event if the process dies or the broker is down. A booking succeeds even when RabbitMQ is down: the
  event waits in the table (tested by cutting the broker connection with Toxiproxy).
- **Relay.** Every second it locks up to 50 pending rows with `FOR UPDATE SKIP LOCKED`, publishes
  each one with publisher confirms (message id = outbox id), and sets `published_at` only for the
  events the broker acknowledged and routed. Why this is safe with several app instances: the row
  lock, held until the relay commits, keeps every other relay off those rows, and `SKIP LOCKED`
  makes the others take the next rows instead of waiting. 4 relays in parallel on 200 events publish
  200 messages, each row attempted once; without the lock, 800.
- **At-least-once delivery.** If the relay dies after the broker's ack but before its commit, the
  event is published again; RabbitMQ also redelivers anything not acknowledged. So the consumer is
  idempotent ([ADR 0003](docs/adr/0003-idempotent-consumer-retry-and-dlq.md)): in one transaction it
  inserts the message id into `processed_message` with `ON CONFLICT DO NOTHING`; no row inserted
  means a duplicate, acknowledged and ignored. 10 simultaneous deliveries of one message → 1
  notification.
- **Retry and dead letter queue.** A failing message is retried 4 times (waits 1 s, 2 s, 4 s), then
  rejected into `notification.booking-events.dlq` for a person to inspect.
- **No personal data in events.** Payloads carry ids and times. The consumer asks the auth module for
  the e-mail address when it sends.
- **The external effect is not transactional, and this is the risk that remains.** Sending an
  e-mail cannot be rolled back, so no database transaction can cover it. The consumer sends inside
  its transaction and acknowledges the message only after the commit:
  - *Send fails:* the transaction rolls back (including `processed_message`), the message is retried,
    and after 4 failures it waits in the dead letter queue. Nothing is lost silently.
  - *Send succeeds, then the commit fails* (database down, process killed between the two): the
    message is redelivered, is not recorded as processed, and the e-mail is sent **again**.
    - With **Resend** (the real sender here), the request carries the message id as
      `Idempotency-Key`, and Resend drops a repeat of the same key within 24 hours: the customer
      gets one e-mail.
    - With **a provider that has no idempotency key**, the customer receives the same e-mail twice.
      Nothing on our side can prevent that.

  This is a deliberate choice: a rare duplicate is better than a lost booking confirmation.

The default `NotificationSender` only writes a log line (ids, never the address). Real e-mail:
`SLOTGUARD_NOTIFICATION_SENDER=resend` and `RESEND_API_KEY`. **Not validated end to end:** the
Resend sender is tested against a local fake of Resend's HTTP API, both on its own and in a full
application context with `sender=resend` (`ProductionWiringIntegrationTest`), but no e-mail has
been sent through the real Resend service.

### Events can arrive out of order

The relay publishes oldest first, but a later event can overtake an earlier one for the same
booking:
- two app instances run their relays at the same time, and the one holding `booking.cancelled`
  publishes before the one holding `booking.confirmed`;
- the broker rejects `booking.confirmed` while accepting the `booking.cancelled` sent after it, so the
  confirmation goes out on the next relay run;
- `booking.confirmed` fails 4 times, goes to the dead letter queue, and is moved back after the
  cancellation was handled.

**How a consumer must handle it:** never assume an event's predecessor was processed, and never let
an older event undo a newer one.
- Every event is self-contained (a cancellation carries the customer, the start time and the time
  zone), so a cancellation that arrives first can be notified on its own.
- `CANCELLED` is final, and `occurredAt` says which event is newer. A consumer that keeps state per
  booking ignores a `booking.confirmed` that arrives after a `booking.cancelled` for the same booking.

**What the notification consumer does:** before sending a confirmation, it checks `notification_log`.
If the booking's cancellation was already sent, the confirmation is skipped (outcome `OUTDATED`) but
still marked processed. Otherwise the customer would get "confirmed" after "cancelled".

That check alone would be "check, then act". A confirmation handled while the cancellation is still
being sent (not yet committed) would not see it. So both run under a per-booking advisory lock
(namespace 2, 10 s `lock_timeout`): the confirmation waits for the cancellation's transaction to end,
then sees its row. Different bookings never wait for each other.

`OutOfOrderEventsIntegrationTest` holds the lock from another connection, as an in-flight
cancellation would. It shows the confirmation waiting, then skipped once the cancellation commits.
Without the lock, that test gets `SENT`.

### Known limitations

- **Tables grow without bound.** Published `outbox_event` rows and `processed_message` rows are
  never deleted. A scheduled cleanup is not implemented yet; it would delete:
  - published outbox rows older than a few days;
  - `processed_message` rows older than the longest time a message can still be redelivered.

## Observability: one trace from the request to the notification

The OpenTelemetry Java agent traces HTTP, JDBC and RabbitMQ without code changes. The outbox would
break the trace: the relay publishes later, on another thread. So the trace is saved with the event
and restored by the relay ([ADR 0004](docs/adr/0004-trace-context-through-the-outbox.md)). One booking
is one trace. This is the real span tree of a booking, from local Tempo (repeated framework spans
trimmed):

```text
POST /api/v1/bookings                                  SERVER    (agent)
├─ booking.create                                      INTERNAL  (manual: booking.id, provider.id, offering.id)
│  ├─ SELECT offering / provider / weekly_availability CLIENT
│  ├─ SELECT pg_advisory_xact_lock(...)                CLIENT
│  ├─ INSERT booking                                   CLIENT
│  ├─ INSERT outbox_event   (saves the traceparent)    CLIENT
│  └─ outbox.relay                                     INTERNAL  (manual, ~1 s later, other thread; parent restored)
│     ├─ slotguard.events publish                      PRODUCER  (agent; trace goes into the message headers)
│     │  └─ booking.confirmed process                  CONSUMER  (agent, notification module)
│     │     ├─ INSERT processed_message                CLIENT
│     │     ├─ SELECT user_account                     CLIENT
│     │     └─ INSERT notification_log                 CLIENT
│     └─ Channel.waitForConfirms                       CLIENT
└─ Transaction.commit
```

The same tree in production: a test booking on 2026-12-07, in Grafana Cloud (Tempo). The overview at
the top shows the time line: the HTTP response ends first, then the relay publishes and the consumer
writes the notification, all in the same trace (1.81 s, 36 spans).

![One booking, one trace: POST /api/v1/bookings through the outbox and RabbitMQ to the notification, in Grafana Cloud](docs/images/trace.png)

- **Manual spans only where the agent cannot know:** `booking.create` and `outbox.relay`. Attributes
  are ids only, never an e-mail or a name. A refused booking (409, 422) is not an error of the system:
  it gets `slotguard.problem` = its problem code (searchable with TraceQL
  `{ span.slotguard.problem = "slot-already-taken" }`). Failures (including 503) set the error status.
- **The relay's polls are not traced.** Otherwise there would be a trace every second, mostly an
  empty `SELECT`. Each poll runs under a "not sampled" context, so the agent records nothing under
  it; each event's `outbox.relay` span is still recorded, because its parent is the event's trace.
- **Logs are JSON** (Logstash field names), one object per line. With the agent attached, every line
  written inside a trace carries `trace_id` and `span_id`, so a log line leads to its trace and back.
- **Metrics** at `/actuator/prometheus` (local and test profiles only; not exposed in production, see
  [Deploy](#deploy)), next to the standard JVM, HTTP and pool metrics:

  | Metric | Meaning |
  |---|---|
  | `slotguard_bookings_confirmed_total` | Bookings created, counted when their transaction commits |
  | `slotguard_bookings_conflicts_total` | Bookings refused because the slot was already taken (409) |
  | `slotguard_outbox_pending` | Events not yet published. Should stay near 0; a value that keeps growing means the broker is down or the relay is stuck |

- **Configuration is environment variables only:**

  | Variable | Value |
  |---|---|
  | `OTEL_SERVICE_NAME` | `slotguard` |
  | `OTEL_EXPORTER_OTLP_ENDPOINT` | Where to send traces. Local default `http://localhost:4318` (the otel-lgtm container) |
  | `OTEL_EXPORTER_OTLP_HEADERS` | Credentials for Grafana Cloud (secret; not needed locally) |
  | `OTEL_METRICS_EXPORTER`, `OTEL_LOGS_EXPORTER` | `none`: metrics are scraped from Prometheus, logs go to stdout |
  | `OTEL_INSTRUMENTATION_SPRING_SCHEDULING_ENABLED` | `false`: keeps the relay's polls out of the traces |

  `./mvnw spring-boot:run` attaches the agent (`target/otel/opentelemetry-javaagent.jar`, version
  pinned in `pom.xml`) and sets these for local use.
- **See it locally:** start the app, make a booking, open Grafana at http://localhost:3000, then
  Explore → Tempo → TraceQL `{ name = "booking.create" }`.
- **What the build tests, and what it does not:** tests run without the agent and use an in-memory
  OpenTelemetry SDK. They prove that the `traceparent` saved with the event is the `booking.create`
  span, that `outbox.relay` is its child, that a missing or broken value starts a new trace, and that
  no attribute holds personal data. They also check the three metrics. The agent's own spans (HTTP,
  JDBC, RabbitMQ, the consumer) were checked by hand, with agent 2.34.0 and the local otel-lgtm
  stack, as shown above.
- **Remaining noise in the traces:** startup work (Flyway, schema validation, queue declarations)
  appears once per start. The connection pool's periodic connection checks
  (`HikariPool-1:housekeeper`) appear as a few tiny traces per minute. Each consumed message leaves a
  separate one-span `basic.ack` trace.

## Authentication

| Endpoint | What it does |
|---|---|
| `POST /api/v1/auth/register` | Creates an account (`PROVIDER` or `CUSTOMER`) and its profile in one transaction |
| `POST /api/v1/auth/login` | E-mail + password → access token (JWT, 15 min) + refresh token (opaque, 14 days) |
| `POST /api/v1/auth/refresh` | Refresh token → new access token + **new** refresh token (rotation) |

Send the access token as `Authorization: Bearer <token>`. Errors are RFC 7807 ProblemDetail:
401 `urn:slotguard:problem:invalid-credentials`, `invalid-refresh-token`, `refresh-token-reused`,
`unauthorized`; 403 `forbidden`; 409 `email-already-registered`, `slug-already-taken`.

Decisions that are not obvious:

- **Short JWT + opaque refresh token.** A JWT is verified without a database lookup, which keeps
  every request cheap, but it cannot be revoked before it expires. So it lives only 15 minutes.
  The refresh token is the revocable part: it is a random 256-bit value stored server-side.
- **The refresh token is stored as a SHA-256 hash, not BCrypt.** If the table leaks, the hashes
  are useless. A slow hash is unnecessary here: with 256 random bits there is nothing to guess,
  and an unsalted hash can be looked up by an index. Passwords, which have little entropy, use BCrypt.
- **Rotation with reuse detection.** Every refresh token works once. If a used token comes back,
  either the client or an attacker has a copy and the server cannot tell which one, so every token
  of that login (the *family*) is revoked and the user logs in again. Other sessions (other logins)
  are not affected. The revocation is committed even though the request fails with 401
  (`@Transactional(noRollbackFor = RefreshTokenReusedException.class)`): with the default
  rollback, the revocation would be undone.
- **Concurrent refreshes are serialized.** The token row is read with `SELECT ... FOR UPDATE`.
  Without the lock, two requests with the same token could both see it as unused and both get a
  valid new token. With the lock, the second one sees a used token and is treated as a replay.
  This is strict: a client that retries a refresh after a network timeout loses its session. A
  short grace period would be the usual relaxation if that turns out to hurt real users.
- **BCrypt runs outside the database transaction.** Hashing is slow on purpose (tens of
  milliseconds). Register and login hash first and only then open a transaction, so a pooled
  connection is not held while the CPU works.
- **Same answer, same cost, for an unknown e-mail and a wrong password.** Login compares against a
  dummy BCrypt hash when the e-mail does not exist, so response time does not reveal which e-mails
  are registered. Registration does reveal it (409), which is the usual trade-off for a sign-up form.
- **Passwords are limited to 72 bytes**, not characters: BCrypt ignores everything after byte 72,
  so longer passwords would be silently truncated.
- **Uniqueness is enforced by the database.** There is no "does this e-mail exist?" query before
  the insert (two concurrent sign-ups would both pass it). The unique index decides, and the
  persistence adapter translates that specific violation into a 409.
- **HS256 (shared secret)** because this service both issues and verifies tokens. If other services
  had to verify them, RS256 would let them hold only the public key. The key comes from the
  `JWT_SECRET` environment variable; startup fails if it is missing or shorter than 256 bits.

Not implemented (would be next for a production system): login rate limiting, a logout endpoint,
and a job that deletes expired refresh tokens.

## Known trade-offs

### Offerings: last write wins

Concurrent updates to the same offering are not detected: if two requests change it at the same
time, the one that commits last overwrites the other. The `offering` table has no `version` column
on purpose.

**Why:** only the provider who owns an offering can edit it, so a real conflict means one person
editing from two tabs at once. Losing one of those edits is acceptable, and nothing else depends on
the offering's details at that moment. Optimistic locking is kept where a lost update would cause
harm: the `booking` table has a `version` column, so a cancellation cannot silently overwrite a
concurrent change.

**If this ever needs to change:** add a `version bigint NOT NULL DEFAULT 0` column in a new Flyway
migration, map it with `@Version` on the JPA entity, return it to clients (as an `ETag` or a field)
and require it on `PUT`. A stale version then raises `OptimisticLockingFailureException`, which
the persistence adapter translates into a `ConflictException`: HTTP 409 with a ProblemDetail, so
the client can reload and retry.
