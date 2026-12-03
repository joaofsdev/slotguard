# ADR 0007: A modular monolith with hexagonal modules, not microservices

- **Status:** Accepted
- **Date:** 2026-12-02
- **Code:** `com.joaofsdev.scheduling.<module>` (auth, provider, customer, booking, notification), `ArchitectureTest`

## Context

The system has a few clear business areas: accounts and tokens, provider profiles and offerings,
customers, bookings, notifications. One person builds and runs it, on free-tier infrastructure with
512 MB of memory. The interesting problems (no double booking, reliable notifications) need strong
consistency inside the booking flow and loose coupling only towards notifications.

## Decision

One deployable application, split into modules with hard boundaries:

- One package per module, each hexagonal: `domain` (plain Java), `application` (services and ports;
  `port.in` is the module's public API), `adapter` (web, persistence, messaging).
- A module may use another module only through its `application.port.in` and `domain` packages.
  Adapters never call adapters of other modules; `shared` depends on no module. `ArchitectureTest`
  (ArchUnit) fails the build when a rule is broken.
- Aggregates reference each other by id, never by JPA association, so no module reaches into
  another's tables through the ORM.
- The notification module is reached **asynchronously**, through the outbox and RabbitMQ (ADR 0002),
  exactly as a separate service would be. Booking does not wait for it and does not fail with it.

## Consequences

- One build, one deploy, one database transaction where consistency matters (booking + outbox).
  No distributed transactions, no network calls between modules on the request path.
- Boundaries are enforced by tests, not by network hops, so they are cheap to keep and to change
  while the domain is still moving.
- Modules share one database and one process: a memory leak or a slow query in one affects all, and
  they scale together.
- Extracting a module later is prepared: the notification module already talks to the rest only
  through events plus one input port (`emailOf` from auth), and its tables are its own.

## Alternatives considered

- **Microservices (one per module).** Independent deploys and scaling, at the cost of a network
  call or an event for every cross-module step, eventual consistency where a transaction is enough
  today, and several services to deploy, monitor and pay for. None of the benefits matter at this
  size and team, and the free tier gives one small instance.
- **A layered monolith without module boundaries** (controllers / services / repositories for
  everything). Faster to start, but nothing stops one area from depending on any other, which is
  what makes later extraction or reasoning about a change hard.
- **Separate Maven modules per business module.** Stronger compile-time boundaries, but more build
  configuration; ArchUnit gives the same guarantees here with one module.
