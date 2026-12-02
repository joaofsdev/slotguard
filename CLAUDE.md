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
```

- Docker must be running for integration tests and for `spring-boot:run`.
- Local secrets go in `.env` (git-ignored; template in `.env.example`). `JWT_SECRET` is required.
- Port 8080 is taken on the owner's machine: use `-Dspring-boot.run.arguments=--server.port=8081`.
- CI: `.github/workflows/ci.yml` runs `./mvnw -B verify`. Watch with `gh run watch`.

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
                         security, config. shared depends on no module.
```

Rules enforced by `ArchitectureTest`:
- `domain` never imports `org.springframework`, `jakarta.persistence` or `org.hibernate`, nor application/adapter code.
- Another module may only use a module's `application.port.in` and `domain` packages. Adapters never call adapters of other modules.
- `shared` never depends on a module.
- Nobody calls `Instant.now()`, `LocalDate.now()`, `Clock.systemUTC()`… except `ClockConfig`. Inject `Clock`.

## Conventions

- Everything in English: code, commits (Conventional Commits), README, ADRs, **API error messages**
  (overrides the `novo-endpoint` skill, which says Portuguese). Chat with the owner in Portuguese.
- One service per aggregate implements that aggregate's input port (e.g. `OfferingService implements
  ManageOfferingsUseCase`), instead of one class per use case.
- Errors: throw `ResourceNotFoundException` (404), `BusinessRuleException` (422), `ConflictException` (409),
  `UnauthenticatedException` (401) from `shared.error`, with a stable kebab-case `code`. `GlobalExceptionHandler` turns them into ProblemDetail
  with `type = urn:slotguard:problem:<code>`. Bean Validation errors are 400 with an `errors` array.
- 401/403 from the filter chain are written by `SecurityProblemHandler` (same ProblemDetail format).
- Roles are checked by URL in `SecurityConfig`; ownership is checked in the services. Another user's
  resource under `/providers/me/**` answers 404, not 403.
- The authenticated user id is the JWT `sub` (`CurrentUser.id(jwt)`); roles are in the `roles` claim.
- Uniqueness: never "check, then insert". Insert with `saveAndFlush` in the persistence adapter and
  translate the specific constraint with `ConstraintViolations.isViolationOf(ex, "<constraint_name>")`.
- Slow work (BCrypt, network calls) stays outside DB transactions; use `TransactionTemplate` when a
  use case needs both (see `AuthService`).
- Secrets: only from env vars (`JWT_SECRET`). Tests use the fixed test key in `application-test.yml`
  and `AuthApi.PASSWORD`. Never log passwords, tokens or token hashes.
- Aggregates reference each other by id (no `@ManyToOne`). IDs are UUIDs generated in the domain.
- Money: `BigDecimal`, scale 2, `numeric(12,2)`. Time: `Instant` / `timestamptz` (UTC); local times only
  in availability windows, interpreted in the provider's `ZoneId`.
- Flyway owns the schema (`ddl-auto=validate`). Never edit an applied migration; add a new `V{n}__…sql`.
  Name every constraint. Use the `migracao-flyway` skill.
- Do not add technology that was not asked for (Kafka, Redis, microservices, frontend). Suggest and wait.

## Tests

- Integration tests extend `support.IntegrationTest`: real Postgres (Testcontainers, `@ServiceConnection`),
  tables truncated and `MutableClock` reset before each test. Arrange data with `TestData` (SQL).
- `TestTokens.asProvider(id)` / `asCustomer(id)` authenticate MockMvc requests without a real token.
  `AuthApi` registers and logs in through the real endpoints when a genuine token is needed
  (`RoleBasedAccessIntegrationTest`). Test BCrypt strength is 4 (`application-test.yml`).
- Test names describe behaviour: `shouldReturn404WhenOfferingBelongsToAnotherProvider`.

## Milestones

M1 foundation ✅ · M2 auth ✅ · M3 booking + concurrency · M4 outbox + RabbitMQ · M5 observability · M6 deploy + numbers.
After each milestone: `./mvnw verify`, small Conventional Commits, push, `gh run watch`, then stop for review.
