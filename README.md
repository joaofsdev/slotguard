# SlotGuard

[![CI](https://github.com/joaofsdev/slotguard/actions/workflows/ci.yml/badge.svg)](https://github.com/joaofsdev/slotguard/actions/workflows/ci.yml)

A scheduling API for independent professionals where two customers can never book the same slot,
booking confirmations are delivered reliably through a transactional outbox, and every request
can be traced end to end across the message queue.

> Work in progress. The full README (architecture, decisions, measured numbers) arrives with the final milestone.

## Run locally

Requirements: Java 21 and Docker.

```bash
cp .env.example .env              # then set JWT_SECRET (openssl rand -base64 32)
./mvnw spring-boot:run            # starts Postgres, RabbitMQ and Grafana via compose.yaml
```

- Swagger UI: http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health

## Known trade-offs

### Offerings: last write wins

Concurrent updates to the same offering are not detected: if two requests change it at the same
time, the one that commits last overwrites the other. The `offering` table has no `version` column
on purpose.

**Why:** only the provider who owns an offering can edit it, so a real conflict means one person
editing from two tabs at once. Losing one of those edits is acceptable, and nothing else depends on
the offering's details at that moment. Optimistic locking is kept where a lost update would cause
harm: the `booking` table (coming with the booking milestone) gets a `version` column, so a
cancellation cannot silently overwrite a concurrent change.

**If this ever needs to change:** add a `version bigint NOT NULL DEFAULT 0` column in a new Flyway
migration, map it with `@Version` on the JPA entity, return it to clients (as an `ETag` or a field)
and require it on `PUT`. A stale version then raises `OptimisticLockingFailureException`, which
the persistence adapter translates into a `ConflictException`: HTTP 409 with a ProblemDetail, so
the client can reload and retry.

## Tests

```bash
./mvnw verify                     # unit, architecture (ArchUnit) and integration tests (Testcontainers)
```
