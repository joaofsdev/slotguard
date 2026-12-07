# ADR 0008: Deploy on Render's free tier with managed Postgres, broker and tracing

- **Status:** Accepted; deployed on 2026-12-07 (https://slotguard-bygh.onrender.com)
- **Date:** 2026-12-02
- **Code:** `Dockerfile`, `render.yaml`, `.github/workflows/ci.yml` (jobs `image`, `deploy`),
  `application.yml` (management), `application-prod.yml`

## Context

The project must run publicly so a reviewer can call the API and open Swagger, at no cost and with
no server to administer. Constraints of free tiers: one web instance with 512 MB of memory and
0.1 CPU that sleeps after 15 minutes without traffic; managed PostgreSQL and RabbitMQ with few
connections. Secrets (JWT key, database and broker passwords, tracing credentials) must never be in
the repository.

## Decision

**Platform**
- **Render** web service built from the repository's `Dockerfile`, described by `render.yaml`
  (Blueprint): free plan, region Virginia, `autoDeploy: false`.
- **Neon** PostgreSQL, direct endpoint with `sslmode=require`, and a Hikari pool of 5 connections
  (`application-prod.yml`). Not the `-pooler` endpoint: the app already pools its connections, so a
  second pool (PgBouncer in transaction mode) adds nothing at this size and brings its own caveats
  (server-side prepared statements, session settings). The transaction-scoped advisory locks and
  `SET LOCAL` would work through it, so switching later is a URL change.
- **CloudAMQP** RabbitMQ over `amqps://`.
- **Grafana Cloud** receives the agent's traces over OTLP; endpoint and `Authorization` header are
  environment variables.
- Every secret is a `sync: false` variable in `render.yaml`: Render asks for it when the Blueprint is
  created and keeps it; the file holds no values.

**Deploys only after a green build.** CI runs `./mvnw verify`, then builds the Docker image (job
`image`), then the job `deploy` calls the service's Render deploy hook. The hook URL is the GitHub
secret `RENDER_DEPLOY_HOOK_URL`; the job runs only on pushes to `main` and only when the repository
variable `RENDER_DEPLOY_ENABLED` is `true`, so it stays off until the owner sets up the service.

**Image and memory**, measured with `docker run --memory=512m --cpus=1` and the k6 load test:
- Outside the heap the app needs about 300 MB under load (Native Memory Tracking: metaspace ~120 MB,
  JIT code 45–85 MB, symbols ~45 MB, the rest threads and GC). The OpenTelemetry agent is a large part
  of it: it instruments thousands of classes.
- With `-XX:MaxRAMPercentage=75` (the first plan) the container peaked at ~494 MiB of 512 under load:
  the heap was not even full, and a heap allowed to grow to 384 MB plus ~300 MB outside it would get
  the process killed by the platform.
- Chosen: `-XX:MaxRAMPercentage=40` (205 MB heap), `-XX:ReservedCodeCacheSize=64m`,
  `-XX:+UseSerialGC`, `-XX:+ExitOnOutOfMemoryError`. Peak under the same load: ~447 MiB, with the
  same latency and no errors.
- These were measured with 1 CPU, to size the memory. Render's free plan has 0.1 CPU (next item).
- Multi-stage build (JDK to build, JRE alpine to run), Spring Boot layers, non-root user, no `.env`
  in the build context (`.dockerignore`).

**Start-up on 0.1 CPU: C1 compiler only.** `render.yaml` sets
`JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1`. The image does not define that variable, and the JVM adds
it to the `ENTRYPOINT` flags, so the memory flags and the OpenTelemetry agent stay in effect (checked
with `jcmd VM.flags` on the running process).
- Measured locally with `--cpus=0.1 --memory=512m` on 2026-12-04: **153 s** from process start to ready,
  instead of 291 s with the full JIT.
- Trade-off: without C2 the code is less optimized, so long sustained load would be slower than with
  the full JIT. In a 60 s test at 0.1 CPU it was not: p95 of `POST /bookings` 3.7 s against 4.8 s,
  probably because the C2 compiler was still competing for the CPU. Long load was not measured.
- It is set for Render only, not in the image: on a bigger instance, remove the variable.

**Health.**
- `/actuator/health` is public and lists each component's status (`show-components: always`), without
  details such as host names or versions.
- Liveness = `livenessState` only. Readiness = `readinessState` + `db`. Render's health check uses
  readiness.
- **RabbitMQ is in neither group.** It appears in `/actuator/health` (which becomes `503 DOWN` when the
  broker is down, so the outage is visible), but liveness and readiness stay `200`. Bookings do not
  need the broker: their events wait in the outbox. Taking the instance out of rotation, or
  restarting it, would turn a broker outage into a full outage and fix nothing.
  Tested by `HealthIntegrationTest` (broker cut with Toxiproxy).

**Prometheus endpoint not public.** `management.endpoints.web.exposure.include` is `health` by
default; only the `dev` and `test` profiles add `prometheus`. Production exposes nothing else under
`/actuator` (`ProductionDefaultsTest`). The metrics themselves stay registered, so exposing them is a
configuration change. When a scraper is set up, the options are:

1. **Separate management port** (`management.server.port`, e.g. 9090) reachable only from a private
   network. Needs private networking between the scraper and the instance, which a free web service
   with a single public port does not give; a paid plan or another host would.
2. **Credentials on the public endpoint**: a dedicated `SecurityFilterChain` for `/actuator/**`
   requiring HTTP Basic (or a bearer token) for a scraper user whose password is an environment
   variable. Works on any platform; the scraper (Grafana Cloud's hosted Prometheus, Grafana Alloy)
   sends the credential.
3. **Push instead of scrape**: set `OTEL_METRICS_EXPORTER=otlp` so the agent pushes metrics to Grafana
   Cloud with the same credentials as traces; no endpoint is exposed.

No option is configured and no credential is created: that choice is the owner's.

## Consequences

- No credentials in the repository, the image or the logs; rotating one is a change in Render's
  dashboard and a redeploy.
- **The instance sleeps** after 15 minutes without HTTP traffic. The first request after that waits
  for a cold start: about 2.5 minutes at 0.1 CPU in a local test; on Render the first start had the
  web server listening after 128 s. While it sleeps,
  **the outbox relay and the notification consumer sleep too**: events written just before stay in
  the outbox and messages stay in the queue until the next request wakes the instance. Nothing is
  lost (outbox and durable queue), only delayed.
- **Kept awake only on weekdays, 07:00–20:00 (America/Sao_Paulo)**, by an external scheduler
  (cron-job.org, set up by the owner) calling `/actuator/health/liveness` every 10 minutes
  (`*/10 7-19 * * 1-5`). Liveness, because it does not query the database. Not 24/7: while the app is
  awake the outbox relay polls the database every second, so Neon's compute never reaches its
  5-minute idle suspend, and the free plan has 100 CU-hours a month (400 hours at 0.25 CU). Always on
  would need about 186 CU-hours and suspend the database around mid-month; 13 hours on at most 23
  weekdays need at most about 75. Render's 750 free instance hours a month would cover 24/7 for this
  one service.
- One instance: no redundancy. The design already supports several (relay `SKIP LOCKED`, idempotent
  consumer, database-enforced rules), but the free tier does not.
- Free tiers change their limits; the numbers in the README say when and where they were measured.
- Neon's free compute also suspends when idle; the first query after that adds its own wake-up time.

## Alternatives considered

- **A paid plan with 0.5 CPU.** Starts in about a minute (56 s locally, full JIT) and does not sleep,
  but costs money every month; a portfolio project can wait.
- **Turning the OpenTelemetry agent off.** Starts faster (91 s with C1), but loses the traces the
  project wants to show.
- **Fly.io, Railway, Koyeb.** Similar; Render has a declarative Blueprint and a free web tier with a
  Docker runtime, which keeps the whole setup in the repository.
- **A VM (Oracle Cloud free tier, EC2) with Docker Compose.** Everything in one place, but the owner
  would administer the server, TLS and updates.
- **Render's own PostgreSQL.** The free one expires after a limited period; Neon's free tier does not.
- **GraalVM native image.** Far less memory and a fast cold start, but the OpenTelemetry Java agent
  does not work with native images, and the build becomes slower and more fragile.
- **Render auto-deploy on push.** Would deploy commits whose tests fail; the deploy hook from CI
  deploys only what passed.
