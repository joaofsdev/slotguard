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

## Tests

```bash
./mvnw verify                     # unit, architecture (ArchUnit) and integration tests (Testcontainers)
```
