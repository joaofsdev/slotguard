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
