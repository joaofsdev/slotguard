# ADR 0004: Carry the trace context through the outbox

- **Status:** Accepted
- **Date:** 2026-12-02
- **Code:** `shared.outbox` (`TraceParent`, `OutboxWriter`, `OutboxRelay`, `OutboxRelayScheduler`),
  `shared.observability`

## Context

Tracing is done by the OpenTelemetry Java agent. It instruments HTTP, JDBC and RabbitMQ without
code changes, and propagates the trace through the message headers from producer to consumer.

The outbox breaks that chain. The booking request writes the event and returns. The relay publishes
it later, on a scheduler thread where no trace is active. Left alone, one booking produces two
unrelated traces: "POST /bookings" and "relay published something". Nothing connects the
notification to the request that caused it.

A second problem comes from the agent. It traces every relay run, which happens every second, so
mostly empty `SELECT`s would make up most of the traces.

## Decision

1. **Save the trace with the event.** `OutboxWriter` stores the current span as a W3C
   `traceparent` string (`00-<trace id>-<span id>-<flags>`) in `outbox_event.traceparent`, in the
   same insert. The current span at that moment is `booking.create`, a manual span with the
   booking, provider and offering ids (never personal data).
2. **Restore it in the relay.** For each event, `OutboxRelay` starts an `outbox.relay` span whose
   parent is the stored context, and makes it current while sending. The agent's RabbitMQ publish
   span becomes its child and injects the trace into the message headers. The consumer's span
   continues it.

   Result: one trace, `POST /api/v1/bookings → booking.create → INSERT booking / INSERT outbox_event
   → outbox.relay → publish → process (consumer) → INSERT notification_log`.

   A missing or malformed value starts a new trace. Publishing never fails because of tracing.
3. **Do not trace the polls.** The scheduler runs each poll under a valid span context marked
   *not sampled*. With the default sampler (`parentbased_always_on`), the agent records none of the
   JDBC spans under it. `outbox.relay` spans are still recorded, because their parent is the
   event's own (sampled) trace. The agent's `@Scheduled` instrumentation is switched off
   (`OTEL_INSTRUMENTATION_SPRING_SCHEDULING_ENABLED=false`); otherwise it would open a traced span
   around each run.
4. **Manual spans only where the agent cannot know.** `booking.create` (business ids, and the
   outcome code of a refused booking) and `outbox.relay`. They use the OpenTelemetry API through an
   injected `Tracer`: the agent's implementation in production, an in-memory SDK in tests.

## Consequences

- A slow notification can be followed from the request that caused it, across the queue, in one
  view. The time between `booking.create` and `outbox.relay` is the outbox delay.
- The propagation is tested without the agent (`OutboxTracingIntegrationTest`):
  - the stored `traceparent` matches the `booking.create` span;
  - the `outbox.relay` span is its child;
  - a broken value starts a new trace.

  The agent's own spans are not part of the build. They were checked by hand against the local
  Grafana stack.
- The trace keeps a parent/child link across a delay of up to one relay interval (more if the broker
  was down). Tempo shows it as one long trace. That is accurate, if unusual.
- If someone configures a sampler that ignores the parent (`always_on`), the polls are traced
  again. The sampler setting is part of the runtime configuration, next to the scheduling flag.
- Log lines written during a poll carry the random, not-sampled trace id (`trace_flags` `00`).
  It is not found in Tempo, by design.

## Alternatives considered

- **Span links instead of parent/child** (the relay span starts a new trace and links to the
  booking). This is closer to the OpenTelemetry messaging guidance for batches, but it gives two
  traces per booking, and the end-to-end view needs a click through the link. Parent/child gives the
  single trace the project wants to show.
- **Put the trace context in the event payload.** That mixes transport metadata with the business
  contract, and every consumer would need to read it. A column next to the payload keeps the
  payload clean, and the headers carry the context on the wire.
- **Keep the poll traces and filter them in the backend.** They would still be generated, shipped
  and billed against the quota. Not recording them is cheaper.
