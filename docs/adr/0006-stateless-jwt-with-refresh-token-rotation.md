# ADR 0006: Short-lived stateless JWT plus rotating opaque refresh tokens

- **Status:** Accepted
- **Date:** 2026-12-02
- **Code:** `auth` module (`AuthService`, `OpaqueTokens`), `shared.security.SecurityConfig`, `V7__create_refresh_token.sql`

## Context

Providers and customers call the API from apps and browsers. Every request must be authenticated
and carry the caller's role; the API must stay cheap per request and run as several instances
without shared session state. A stolen credential must stop working within a bounded time.

## Decision

- **Access token: a JWT (HS256), valid 15 minutes.** `sub` is the user id, `roles` the roles. The
  API verifies the signature, expiry (against the injected `Clock`) and issuer, with no database
  lookup. The key comes only from the `JWT_SECRET` environment variable; startup fails if it is
  missing or shorter than 256 bits.
- **Refresh token: an opaque random 256-bit value, valid 14 days**, stored server-side as a SHA-256
  hash. `POST /auth/refresh` returns a new access token and a **new** refresh token; the old one is
  marked used (rotation).
- **Reuse detection.** A used refresh token presented again means the client or an attacker holds a
  copy. The server cannot tell which, so it revokes every token of that login (the *family*), commits
  that revocation even though the request fails (401 `refresh-token-reused`), and the user logs in
  again. Other logins are not affected.
- **Concurrent refreshes are serialized** with `SELECT ... FOR UPDATE` on the token row, so two
  requests with the same token cannot both see it unused.

## Consequences

- Authenticating a request costs one HMAC, no query; instances share nothing but the key.
- An access token cannot be revoked before it expires: a stolen one works for up to 15 minutes.
  Revocation (logout, reuse detection) acts on refresh tokens.
- A leaked `refresh_token` table is useless (hashes of 256 random bits; a slow hash such as BCrypt
  would add nothing and prevent the indexed lookup).
- Strict rotation: a client that retries a refresh after a network timeout loses its session. A
  short grace period for the previous token is the usual relaxation if that hurts real users.
- HS256 means the issuer and the verifier share a secret. Fine while this service is both.
- Not implemented: logout endpoint, login rate limiting, deletion of expired refresh tokens.

## Alternatives considered

- **Server-side sessions (cookie + session store).** Revocable at once, but every request needs a
  store lookup, and several instances need a shared store (Redis), which this project does not add.
  Cookies would also bring CSRF into scope.
- **Long-lived JWT without refresh tokens.** Simple, but a stolen token works for its whole life and
  nothing can revoke it.
- **JWT refresh tokens.** Would need a server-side record anyway to support rotation and reuse
  detection, so an opaque value is simpler and reveals nothing.
- **RS256.** Lets other services verify with only the public key. Worth it when there are other
  verifiers; here it only adds key management.
- **An external identity provider (Keycloak, Auth0, Cognito).** The right call for a product with
  SSO or many applications; here the goal is to show the mechanics, and it would add a service to
  run.
