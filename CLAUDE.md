# SlotGuard: notes for Claude Code sessions

Scheduling API for independent professionals (Java 21, Spring Boot 3.5, PostgreSQL, RabbitMQ).
It is a portfolio project: the owner must be able to explain every line in an interview, so
**prefer clear code to clever code**, and explain non-obvious decisions in a comment or an ADR.

## Commands

```bash
./mvnw verify                     # everything: unit + ArchUnit + Testcontainers integration tests + JaCoCo
./mvnw test -Dtest=ArchitectureTest
./mvnw spring-boot:run            # dev profile: starts compose.yaml (Postgres, RabbitMQ, Grafana LGTM)
docker compose up -d              # infrastructure only
docker build -t slotguard .       # production image (prod profile, OTel agent, 512 MB JVM flags)
docker run --rm -i -e BASE_URL=http://host.docker.internal:8080 grafana/k6 run - < load-test/booking.js
DEMO_PROVIDER_PASSWORD=... BASE_URL=http://localhost:8081 scripts/seed-demo.sh   # demo-barber (idempotent)
BASE_URL=http://localhost:8081 scripts/race.sh   # N simultaneous bookings; exit 0 only for exactly one 201
```

- Docker must be running for integration tests and for `spring-boot:run`.
- Local secrets go in `.env` (git-ignored; template in `.env.example`). `JWT_SECRET` is required.
  Every credential the owner provides (e.g. the Neon `SPRING_DATASOURCE_*` values) is kept only in
  `.env`, with its key and an example in `.env.example`; never in tracked files, commits, logs or
  terminal output. `.env` is read as properties: in bash read one key with
  `grep '^KEY=' .env | cut -d= -f2-` (values with `&` break `source .env`).
- Port 8080 is taken on the owner's machine: use `-Dspring-boot.run.arguments=--server.port=8081`.
- CI: `.github/workflows/ci.yml` runs `./mvnw -B verify`, then builds the Docker image, then (only on
  `main`, only if the repo variable `RENDER_DEPLOY_ENABLED` is `true`) calls the Render deploy hook from
  the secret `RENDER_DEPLOY_HOOK_URL`. Watch with `gh run watch`.
- Git Bash on Windows rewrites `/app/...` arguments of `docker run` into Windows paths: prefix the
  command with `MSYS_NO_PATHCONV=1`.
- Never deploy, change production settings (Render, Neon, CloudAMQP, Grafana Cloud, GitHub secrets or
  variables) or create credentials: describe the step and let the owner do it.

## Structure (hexagonal, one package per business module)

```
com.joaofsdev.scheduling
├── <module>/            auth, provider, customer, booking, notification
│   ├── domain/          plain Java: no Spring, no JPA
│   ├── application/     services (@Transactional lives here)
│   │   ├── port/in/     use-case interfaces + command records: the module's public API
│   │   └── port/out/    what the services need (repositories, publishers)
│   └── adapter/
│       ├── in/web/      controllers + request/response records
│       └── out/…        persistence (JPA entities stay package-private here), messaging…
└── shared/              error (domain exceptions), web (ProblemDetail advice), time (Clock),
                         security, config, persistence, paging, messaging (exchanges),
                         outbox (OutboxWriter, OutboxRelay, TraceParent), observability (Tracer, Spans).
                         shared depends on no module.
```

Rules enforced by `ArchitectureTest`:
- `domain` never imports `org.springframework`, `jakarta.persistence` or `org.hibernate`, nor application/adapter code.
- Another module may only use a module's `application.port.in` and `domain` packages. Adapters never call adapters of other modules.
- `shared` never depends on a module.
- Nobody calls `Instant.now()`, `LocalDate.now()`, `Clock.systemUTC()`… except `ClockConfig`. Inject `Clock`.

## Conventions

- Everything in English: code, commits (Conventional Commits), README, ADRs, **API error messages**
  (overrides the `novo-endpoint` skill, which says Portuguese). Chat with the owner in Portuguese.
- The README has a full Portuguese translation, `README.pt-BR.md`. Every README change goes into both
  in the same commit (same sections, numbers, commands and diagrams); ADRs stay English-only.
- One service per aggregate implements that aggregate's input port (e.g. `OfferingService implements
  ManageOfferingsUseCase`), instead of one class per use case.
- Errors: throw `ResourceNotFoundException` (404), `BusinessRuleException` (422), `ConflictException` (409),
  `UnauthenticatedException` (401), `TemporarilyUnavailableException` (503 + `Retry-After`) from `shared.error`, with a stable kebab-case `code`. `GlobalExceptionHandler` turns them into ProblemDetail
  with `type = urn:slotguard:problem:<code>`. Bean Validation errors are 400 with an `errors` array.
- 401/403 from the filter chain are written by `SecurityProblemHandler` (same ProblemDetail format).
- Roles are checked by URL in `SecurityConfig`; ownership is checked in the services. A resource the
  caller cannot see (another provider's offering, someone else's booking) answers 404, not 403, so ids
  are never confirmed to exist.
- Booking overlap is decided only by the `booking_no_overlap` exclusion constraint (23P01 →
  `SlotAlreadyTakenException` → 409). Never add a Java "is it free?" check before the insert as a guarantee.
  Keep the per-provider advisory lock in `BookingPersistenceAdapter.insert` (ADR 0001): without it,
  simultaneous overlapping inserts deadlock (40P01). Order inside the booking transaction:
  `SET LOCAL lock_timeout = '2s'` → advisory lock → booking INSERT → outbox INSERT (M4).
  Lock failures (40P01, 55P03, see `LockFailures`) become 503 `temporarily-unavailable`.
- 409 = valid request blocked by the current state of what it targets (or a race); 422 = the request
  itself breaks a rule. The full list of codes is in the README ("409 or 422?"); keep it up to date.
- Slots: turn each availability window into a real [start, end) of instants first, then step in real
  time (`SlotCalculator`). Never iterate local times (it loses the repeated hour when clocks fall back).
- Paginated endpoints take `page`/`size` (max 100) and return `shared.web.PageResponse`; ports use
  `shared.paging.PageQuery`/`PageResult`, not Spring Data types.
- The authenticated user id is the JWT `sub` (`CurrentUser.id(jwt)`); roles are in the `roles` claim.
- Uniqueness: never "check, then insert". Insert with `saveAndFlush` in the persistence adapter and
  translate the specific constraint with `ConstraintViolations.isViolationOf(ex, "<constraint_name>")`.
- Slow work (BCrypt, network calls) stays outside DB transactions; use `TransactionTemplate` when a
  use case needs both (see `AuthService`). Two deliberate exceptions: the outbox relay publishes while
  holding its row locks, because those locks keep other relays off the rows until `published_at` is
  written (ADR 0002); the notification consumer sends inside its transaction, because a send after
  the commit would be lost if it failed (ADR 0003). Both keep strict timeouts.
- Events: a use case calls its module's event port (e.g. `BookingEventPublisher`); the adapter writes
  the outbox with `OutboxWriter` (`Propagation.MANDATORY`). Never publish to RabbitMQ inside a business
  transaction. Payloads: ids and times only, no personal data. Event type = routing key (`booking.confirmed`).
- Consumers are idempotent: `processed_message` insert with `ON CONFLICT DO NOTHING` in the same
  transaction as the work; failures are retried 4 times, then go to the module's DLQ. Event order is
  not guaranteed: a consumer never lets an older event undo a newer one (a booking's `CANCELLED` is final).
  The notification consumer skips a confirmation (`OUTDATED`) once the cancellation was sent, under the
  per-booking advisory lock (namespace 2), never as an unlocked check.
- Tracing: the OpenTelemetry Java agent does HTTP/JDBC/RabbitMQ. Manual spans only where the agent
  cannot know (`booking.create`, `outbox.relay`), through the injected `Tracer`; attributes are ids only,
  never e-mail or names. A `DomainException` (409/422) is an attribute (`slotguard.problem`), not an
  error status (`Spans.recordFailure`). The outbox stores the W3C `traceparent` and the relay restores
  it as parent (ADR 0004). Relay polls run unsampled; `OTEL_INSTRUMENTATION_SPRING_SCHEDULING_ENABLED=false`
  must be set wherever the agent runs (pom for `spring-boot:run`, Dockerfile, render.yaml).
- Metrics: Micrometer, names `slotguard.<area>.<what>`, no high-cardinality tags (no ids). Never end a
  counter name with `.created` (Prometheus drops the `_created` suffix). Logs are JSON (Logstash format).
- Actuator: only `health` is exposed by default (`application.yml`); `dev` and `test` add `prometheus`.
  Never expose more in `prod` without a decision (ADR 0008 lists the options). Health groups:
  liveness = `livenessState`, readiness = `readinessState, db`. RabbitMQ stays out of both (bookings
  work without it) but visible in `/actuator/health`. `HealthIntegrationTest` and
  `ProductionDefaultsTest` guard this.
- Profiles: `dev` (compose), `test`, `prod` (`application-prod.yml`: forwarded headers, Hikari pool 5).
  Every production value and secret is an env var listed in `render.yaml` (`sync: false` for secrets).
- Memory: the image targets 512 MB. JVM flags in the `Dockerfile` (`MaxRAMPercentage=40`, code cache
  64m, SerialGC) come from measurements (ADR 0008); re-measure under k6 before changing them.
  `render.yaml` adds `JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1` (C1 only) because the free plan has
  0.1 CPU: test start-up with `--cpus=0.1`, not with the whole machine.
- Secrets: only from env vars (`JWT_SECRET`). Tests use the fixed test key in `application-test.yml`
  and `AuthApi.PASSWORD`. Never log passwords, tokens or token hashes.
- Aggregates reference each other by id (no `@ManyToOne`). IDs are UUIDs generated in the domain.
- Money: `BigDecimal`, scale 2, `numeric(12,2)`. Time: `Instant` / `timestamptz` (UTC); local times only
  in availability windows, interpreted in the provider's `ZoneId`.
- Flyway owns the schema (`ddl-auto=validate`). Never edit an applied migration; add a new `V{n}__…sql`.
  Name every constraint. Use the `migracao-flyway` skill.
- Public routes (no token) are only `GET /` (302 to Swagger UI), `GET /api/v1/providers/{slug}/slots`,
  `GET /api/v1/providers/{slug}/offerings`, auth, health, the API docs and
  `/actuator/prometheus` (exposed only in `dev`/`test`). Anything else needs a role.
- Swagger request examples form one working flow (Monday 09:00-12:00 window, 30-minute "Haircut",
  booking at 10:00 local on 2030-01-07). `SwaggerExamplesIntegrationTest` books with them: change them together.
- Swagger sections follow the tag list declared in `OpenApiConfig` (visitor's path first, provider-only
  last; no `tagsSorter`). A new controller `@Tag` goes into that list too (`OpenApiTagsIntegrationTest`).
- `scripts/*.sh`: bash + curl only (no jq), public API only, `BASE_URL` with a localhost default,
  secrets only from env vars and never on curl's command line. LF endings (`.gitattributes`) and the
  executable bit (`git update-index --chmod=+x`). They must also run in Git Bash, whose curl is a
  Windows program: `cygpath -m` for paths curl reads from a file or after `@`, and strip `\r` from
  `--write-out`. Lint with `MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd -W)/scripts:/mnt" koalaman/shellcheck:stable /mnt/<file>`.
  `race.sh` and k6 create throwaway accounts wherever they run; say so next to any command that targets production.
- `docs/images/race.gif` is recorded with VHS (`docs/demo/race.tape`, image in `docs/demo/Dockerfile`)
  against a local instance ("Recorded locally with Docker." under it in both READMEs); re-record it
  whenever `race.sh`'s output changes. Production stayed out: on 0.1 CPU some of the 20 bookings got
  no response (2026-12-07); `race.sh` now shows them as "No response" instead of aborting.
- Do not add technology that was not asked for (Kafka, Redis, microservices, frontend). Suggest and wait.

## Advisory locks

Always the two-key, transaction-scoped form: `pg_advisory_xact_lock(<namespace>, hashtext(<id>::text))`.
The namespace says what kind of thing is locked; register it in `shared.persistence.AdvisoryLockNamespaces`
and in this table, and never reuse a number. Set a `lock_timeout` in transactions that wait on one.

| Namespace | Constant | Key | Held by |
|---|---|---|---|
| 1 | `BOOKING_INSERT` | `hashtext(provider_id::text)` | Booking insert transaction (ADR 0001) |
| 2 | `BOOKING_NOTIFICATION` | `hashtext(booking_id::text)` | Notification consumer transaction, first statement (ADR 0003) |

## Decisions

Architecture decisions go in `docs/adr/NNNN-title.md` (context, decision, consequences, alternatives).

## Tests

- PostgreSQL 18 everywhere: Neon (production), `compose.yaml` and Testcontainers. Change them together.
- Integration tests extend `support.IntegrationTest`: real Postgres (Testcontainers, `@ServiceConnection`),
  real HTTP server on a random port (`baseUrl()`), tables truncated and `MutableClock` reset before each
  test (Monday 2030-01-07 12:00 UTC). Arrange data with `TestData` (SQL); `accessToken(id, role)` mints a
  real signed JWT for HTTP calls.
- Surefire runs the JVM in `Asia/Kolkata` (UTC+5:30) on purpose: any code that depends on the server's
  default time zone fails everywhere, including CI. Never set `hibernate.jdbc.time_zone` (it shifts
  `LocalTime` columns).
- Concurrency rules are proven with parallel threads released by a `CountDownLatch`
  (`support.ParallelRequests`; `BookingConcurrencyIntegrationTest`: 50 HTTP requests, exactly one 201,
  `@RepeatedTest(5)` because races do not fail every time). Run a new concurrency test 20 times once
  before trusting it.
- RabbitMQ runs in Testcontainers behind Toxiproxy: `broker.cut()` / `broker.restore()` simulate an
  outage. Queues are purged before each test. The scheduled relay is OFF in tests: call
  `OutboxRelay.publishPending()` yourself, and use `Eventually.within(...)` for consumer results.
  `ProductionWiringIntegrationTest` turns it on, with the Resend sender against `FakeResendApi`,
  in its own context.
- Tests run without the agent. `TestTracingConfiguration` replaces the OpenTelemetry bean with an
  in-memory SDK: assert manual spans with the inherited `spans` exporter (reset before each test).
  Prometheus export is on in `application-test.yml`; counters are shared by the whole run, so compare
  before/after. Logs are plain text in tests.
- `DoubleBookingExperimentTest` is opt-in (`-Dslotguard.experiments=true`), so `verify` reports it as
  2 skipped tests. It produces the README's numbers; do not make it part of the normal build.
- `TestTokens.asProvider(id)` / `asCustomer(id)` authenticate MockMvc requests without a real token.
  `AuthApi` registers and logs in through the real endpoints when a genuine token is needed
  (`RoleBasedAccessIntegrationTest`). Test BCrypt strength is 4 (`application-test.yml`).
- Test names describe behaviour: `shouldReturn404WhenOfferingBelongsToAnotherProvider`.

## Milestones

M1 foundation ✅ · M2 auth ✅ · M3 booking + concurrency ✅ · M4 outbox + RabbitMQ ✅ · M5 observability ✅ · M6 deploy + numbers ✅
· M7 reviewer experience ✅ (root → Swagger, public catalogue, working Swagger examples, seed and race scripts, GIF, "Try it in 2 minutes")
(live at https://slotguard-bygh.onrender.com since 2026-12-07; production k6 numbers in the README).
Still the owner's: running `scripts/seed-demo.sh` against production (with `DEMO_PROVIDER_PASSWORD`) and,
optionally, re-recording the GIF against production.
After each milestone: `./mvnw verify`, small Conventional Commits, push, `gh run watch`, then stop for review.
