# SlotGuard

[English](README.md) · **Português**

Java 21 · Spring Boot 3.5 · PostgreSQL 18 · RabbitMQ · OpenTelemetry · Testcontainers · Docker

[![CI](https://github.com/joaofsdev/slotguard/actions/workflows/ci.yml/badge.svg)](https://github.com/joaofsdev/slotguard/actions/workflows/ci.yml)

## Teste em 2 minutos

Dois clientes nunca conseguem reservar o mesmo horário, nem no mesmo instante. Aqui 20 deles tentam
ao mesmo tempo e exatamente um consegue:

![scripts/race.sh: 20 reservas simultâneas para um horário, 1 x 201 Created, 19 x 409 Conflict, 1 reserva confirmada](docs/images/race.gif)

*Gravado localmente, com Docker.*

Abra **https://slotguard-bygh.onrender.com**, que leva ao Swagger UI. É uma instância gratuita,
acordada em dias úteis das 7h às 20h no horário de Brasília; fora disso, a primeira requisição pode
levar uns 2 minutos enquanto ela sobe, então abra antes
[`/actuator/health`](https://slotguard-bygh.onrender.com/actuator/health) para acordá-la. No
Swagger, use **Try it out** em cada operação:

1. **Crie um cliente e faça login.** Em *Authentication*, `POST /api/v1/auth/register` com este corpo.
   **Troque o e-mail** por um seu, como `seu-nome+slotguard@example.com`: cada e-mail se cadastra uma
   vez só, e nada é enviado para ele.
   ```json
   {"email": "seu-nome+slotguard@example.com", "password": "correct-horse-battery", "role": "CUSTOMER", "name": "Seu Nome"}
   ```
   Depois, `POST /api/v1/auth/login` com o mesmo e-mail e senha, copie o `accessToken`, clique em
   **Authorize** (no alto, à direita), cole e feche a janela.
2. **Ache um horário livre.** Em *Public catalogue*, `GET /api/v1/providers/{slug}/offerings` com slug
   `demo-barber`, e copie o `id` do "Haircut". Em *Slots*, `GET /api/v1/providers/{slug}/slots` com
   slug `demo-barber`, esse id como `offeringId` e uma `date`, por exemplo amanhã (`AAAA-MM-DD`);
   copie um `startAt`.
3. **Reserve.** Em *Bookings*, `POST /api/v1/bookings`:
   ```json
   {"offeringId": "cole o id do Haircut", "startAt": "cole o startAt"}
   ```
   A resposta é `201 Created`. Envie de novo: `409 Conflict`, `slot-already-taken`.
   `GET /api/v1/customers/me/bookings` lista as suas reservas.

A corrida do GIF, na sua máquina (Java 21, Docker, bash e curl; Git Bash no Windows). Suba o app,
que sobe o Postgres e o RabbitMQ do `compose.yaml` (veja [Rodar localmente](#rodar-localmente)), e
rode a corrida em outro terminal:

```bash
cp .env.example .env              # depois defina JWT_SECRET (openssl rand -base64 32)
./mvnw spring-boot:run            # a API em http://localhost:8080
scripts/race.sh                   # em outro terminal; BASE_URL padrão é http://localhost:8080
```

Contra a produção, ela cria contas descartáveis lá (um profissional e 20 clientes), como o
[teste de carga](#latência-sob-carga-k6), e a preparação leva um ou dois minutos. Com 0,1 CPU no plano
gratuito, algumas requisições podem ficar sem resposta e aparecer como "No response"; o que vale é a
contagem de 201 e de reservas confirmadas:

```bash
BASE_URL=https://slotguard-bygh.onrender.com scripts/race.sh
```

**Uma API de agendamento para profissionais autônomos em que dois clientes nunca conseguem reservar
o mesmo horário, mesmo com requisições simultâneas, e nenhuma notificação de agendamento se perde,
mesmo com o broker de mensagens fora do ar.**

- **Produção:** https://slotguard-bygh.onrender.com abre o Swagger UI (instância gratuita: fica
  acordada em dias úteis, das 7h às 20h no horário de Brasília; fora disso, a primeira requisição
  pode esperar uns 2 minutos enquanto ela sobe, veja [Deploy](#deploy))
- **Swagger UI:** https://slotguard-bygh.onrender.com/swagger-ui.html
- **CI:** [GitHub Actions](https://github.com/joaofsdev/slotguard/actions/workflows/ci.yml)

O que o projeto demonstra, com testes que provam cada ponto:
- **Concorrência:** 50 requisições simultâneas para um horário → exatamente um `201` e 49 `409`. Quem
  decide é o banco (exclusion constraint), e um advisory lock faz os perdedores falharem rápido em
  vez de entrarem em deadlock.
- **Mensageria confiável:** transactional outbox, relay com `FOR UPDATE SKIP LOCKED`, consumidor
  idempotente, retentativas e dead letter queue, eventos fora de ordem tratados.
- **Observabilidade:** um trace só, de `POST /bookings` passando pelo outbox e pelo RabbitMQ até a
  notificação; logs em JSON com o trace id; métricas Prometheus.
- **Operação:** uma imagem Docker de 512 MB dimensionada por medição, grupos de health que
  sobrevivem a uma queda do broker, deploy só depois de um build verde.

> A API, o código, os commits e os ADRs ficam em inglês; este README é a tradução do
> [README em inglês](README.md), com os mesmos números.

## Arquitetura

Um monolito modular ([ADR 0007](docs/adr/0007-modular-monolith.md)): cinco módulos de negócio, cada
um hexagonal (domínio → portas da aplicação → adaptadores), com fronteiras garantidas pelo ArchUnit.
Um agendamento e seus eventos são gravados na mesma transação; as notificações só são alcançadas
pelo RabbitMQ.

```mermaid
flowchart TB
    client(["Cliente"]) -- "HTTPS + JWT" --> web["Adaptadores web<br/>controllers, ProblemDetail"]

    subgraph booking["módulo booking (hexagonal)"]
        direction LR
        bport["port.in<br/>BookingUseCase"] --> bsvc["BookingService<br/>regras de domínio"] --> bout["port.out<br/>repositório, publicador de eventos"]
    end
    others["auth · provider · customer<br/>mesmo formato"]
    web --> bport
    web --> others
    bsvc -. "só port.in" .-> others

    bout -- "uma transação:<br/>advisory lock → INSERT booking → INSERT outbox_event" --> db[("PostgreSQL<br/>booking: EXCLUDE booking_no_overlap<br/>outbox_event")]
    db --> relay["Outbox relay<br/>a cada 1 s, FOR UPDATE SKIP LOCKED"]
    relay -- "publica, espera o confirm" --> mq{{"RabbitMQ<br/>slotguard.events"}}

    subgraph notification["módulo notification (hexagonal)"]
        direction LR
        listener["listener"] --> nsvc["BookingNotificationService<br/>idempotente, lock por agendamento"] --> sender["NotificationSender<br/>log ou Resend"]
    end
    mq -- "booking.*" --> listener
    mq -. "falhou 4×" .-> dlq[["dead letter queue"]]
    nsvc --> ndb[("PostgreSQL<br/>processed_message, notification_log")]
```

Como um agendamento concorrente é decidido está no diagrama de sequência em
[Concorrência](#concorrência-por-que-o-banco-decide-quem-fica-com-o-horário); o fluxo do outbox em
detalhe está em [Mensageria confiável](#mensageria-confiável-outbox-relay-e-consumidor-idempotente).

## Decisões de arquitetura e trade-offs

Cada decisão tem um ADR (contexto, decisão, consequências, alternativas) em [docs/adr](docs/adr), em
inglês.

| Decisão | Escolhido | Em vez de | Por quê, em uma linha |
|---|---|---|---|
| Impedir agendamento duplo | Exclusion constraint do PostgreSQL ([0005](docs/adr/0005-exclusion-constraint-for-double-booking.md)) | Lock pessimista + verificação em Java; lock otimista | Vale para qualquer escrita e qualquer instância; o lock otimista não enxerga uma linha *nova* em conflito |
| Fazer os perdedores falharem rápido | Advisory lock por profissional antes do insert ([0001](docs/adr/0001-serialize-booking-inserts-per-provider.md)) | Só a constraint; repetir em caso de deadlock | Inserts simultâneos que se sobrepõem entravam em deadlock (49 × `500` depois de ~39 s em 7 de 20 execuções) |
| Publicar eventos | Transactional outbox + relay ([0002](docs/adr/0002-transactional-outbox.md)) | Publicar dentro/depois da transação; CDC (Debezium) | Nenhum evento perdido ou fantasma, agendamentos funcionam com o broker fora; CDC exige rodar Kafka Connect |
| Lidar com reentregas | Consumidor idempotente, 4 retentativas, DLQ ([0003](docs/adr/0003-idempotent-consumer-retry-and-dlq.md)) | Entrega exactly-once | Brokers entregam at-least-once; deduplicação pelo id da mensagem, na mesma transação do trabalho |
| Seguir uma requisição através da fila | `traceparent` salvo no outbox ([0004](docs/adr/0004-trace-context-through-the-outbox.md)) | Um trace novo por execução do relay | Um agendamento = um trace, do HTTP até a notificação |
| Autenticação | JWT de 15 min + refresh token opaco com rotação e detecção de reuso ([0006](docs/adr/0006-stateless-jwt-with-refresh-token-rotation.md)) | Sessões no servidor; JWT de longa duração | Nenhuma consulta por requisição, revogação onde importa |
| Formato do sistema | Monolito modular, módulos hexagonais ([0007](docs/adr/0007-modular-monolith.md)) | Microsserviços | Uma transação onde a consistência importa; fronteiras garantidas por testes, não por chamadas de rede |
| Deploy e operação | Render gratuito + Neon + CloudAMQP + Grafana Cloud, deploy pelo CI ([0008](docs/adr/0008-deployment-and-operations.md)) | Auto-deploy; uma VM | Só commits testados vão ao ar; nenhum servidor para administrar; nenhum segredo no repositório |

O que conscientemente **não** foi feito: nada de Kafka, Redis ou microsserviços (desnecessários nesta
escala), ainda não há job de limpeza das linhas já publicadas do outbox
([Limitações conhecidas](#limitações-conhecidas)), envio real de e-mail não validado de ponta a
ponta, endpoint Prometheus não público em produção.

## Números

Todo número abaixo foi medido, com data, ambiente e o comando que o reproduz.

### Latência sob carga (k6)

| Ambiente | Data | p95 de `POST /bookings` | p95 de `GET /slots` | Requisições | Erros |
|---|---|---|---|---|---|
| Docker local, 512 MB / 1 CPU | 2026-12-02 | **111 ms** | **80 ms** | 25.784 (203/s) | 0 |
| Produção (Render gratuito + Neon + CloudAMQP) | 2026-12-07 | **1,99 s** | **796 ms** | 1.765 (11/s) | 0 |

- **Local:** a imagem de produção (`SPRING_PROFILES_ACTIVE=prod`, agente OpenTelemetry ligado, pool
  Hikari de 5) em `docker run --memory=512m --cpus=1`, PostgreSQL 16 (o que o `compose.yaml` usava
  na época) e RabbitMQ do `compose.yaml`, numa máquina Windows 11 com Docker Desktop. k6 2.4.0 num
  container na mesma rede Docker, 10 usuários virtuais, 60 s por cenário, depois de uma rodada de
  aquecimento de 30 s descartada. Cada agendamento é um horário diferente (sem conflitos); os
  horários livres são consultados para um profissional e um dia aleatórios.
- **Memória** desse container sob a carga: pico de 447 MiB de 512, sem reinício. Com o
  `-XX:MaxRAMPercentage=75` do plano inicial, o pico foi ~494 MiB, perto demais do limite; os motivos
  e as flags escolhidas estão no [ADR 0008](docs/adr/0008-deployment-and-operations.md).
- **Nenhum evento perdido sob carga:** somando todas as rodadas de carga feitas nesse banco, 48.526
  eventos no outbox = 48.526 mensagens processadas = 48.526 notificações, nada na dead letter queue.
  Logo depois da última rodada nenhum evento esperava no outbox, mas cerca de 12.600 mensagens ainda
  estavam na fila do único consumidor de notificações, que depois processou todas.
- **O plano gratuito do Render tem 0,1 CPU, um décimo da CPU usada acima**, então a produção é bem
  mais lenta. A mesma imagem limitada a `--cpus=0.1` localmente, com o ajuste de JIT de produção
  (2026-12-04, 10 usuários virtuais, 60 s por cenário, sem aquecimento): p95 de 3,7 s em
  `POST /bookings` e 1,2 s em `GET /slots`, 0 erros. Com o JIT completo: 4,8 s e 3,2 s. Os tempos de
  inicialização estão em [Deploy](#deploy).
- **Produção:** https://slotguard-bygh.onrender.com no plano gratuito do Render (0,1 CPU, 512 MB, só
  C1), região Virginia, com Neon PostgreSQL 18 e CloudAMQP em us-east-1; traces no Grafana Cloud.
  k6 2.4.0 em Docker na máquina de desenvolvimento, pela internet: 10 usuários virtuais, 60 s por
  cenário, instância já acordada, sem aquecimento. 524 agendamentos (todos `201`) e 1.181 consultas de
  horários (todas `200`); as outras 60 requisições são o setup do script. Medianas: 1,10 s e 495 ms.
  Todo número inclui o trajeto do cliente até o Render: uma requisição que não faz nada
  (`/actuator/health/liveness`) levou cerca de 0,18 s de lá. A produção foi mais rápida que a rodada
  local com `--cpus=0.1` acima; o motivo não foi medido.

```bash
# Local: suba a imagem (veja "Rodar com Docker") acrescentando --cpus=1, rode isto uma vez para
# aquecer e de novo para medir. (Na rodada medida, k6 e API estavam na mesma rede Docker, não via host.)
docker run --rm -i -e BASE_URL=http://host.docker.internal:8080 -e DURATION=60s grafana/k6 run - < load-test/booking.js
# Produção (cria contas e agendamentos descartáveis lá):
docker run --rm -i -e BASE_URL=https://slotguard-bygh.onrender.com -e DURATION=60s grafana/k6 run - < load-test/booking.js
```

Acorde o serviço antes (uma requisição a `/actuator/health`), senão a inicialização a frio cai no
primeiro cenário. `VUS` (padrão 10) e `DURATION` (padrão 30s por cenário) são variáveis de ambiente.

### Agendamento duplo: 50 requisições simultâneas para um horário

Medido na máquina de desenvolvimento (Windows 11, Docker Desktop, PostgreSQL 16 no Testcontainers,
a versão que os testes usavam na época, pool HikariCP de 10 conexões) em 2026-12-02.

| Código | `booking_no_overlap` | Agendamentos confirmados no horário | Respostas |
|---|---|---|---|
| `if (livre) insert` | removida | **2, 7, 8** (3 execuções) | um `201` por agendamento confirmado, `409` para o resto |
| `if (livre) insert` | presente | **1** (3 execuções) | 1 × `201`, 49 × `409` |
| SlotGuard (sem `if`) | presente | **1** (toda execução) | 1 × `201`, 49 × `409` |

Sem a constraint, o número muda de uma execução para outra (rodadas anteriores durante o
desenvolvimento deram 5, 6, 7 e 10), porque depende de quantas verificações rodam antes do primeiro
commit. Ele nunca passa do tamanho do pool: uma transação nova só consegue conexão depois que outra
termina, e neste experimento isso significa que um agendamento já foi gravado e está visível para a
verificação dela.

Para reproduzir (imprime linhas começando com `[experiment]`):

```bash
./mvnw test -Dtest=DoubleBookingExperimentTest -Dslotguard.experiments=true
```

O `DoubleBookingExperimentTest` troca o repositório de agendamentos por um que verifica antes de
inserir (um bean de teste; o caminho HTTP, de serviço e de transação é o de produção) e remove a
constraint no primeiro cenário. Ele roda no próprio contexto Spring e container PostgreSQL e é
pulado pelo `./mvnw verify`, porque ele afirma que uma condição de corrida acontece.

### Deadlocks: só a constraint vs. constraint + advisory lock

O teste oficial de 50 requisições, repetido 20 vezes na mesma JVM:

| Versão | Resultado das 20 repetições | Tempo das 50 requisições |
|---|---|---|
| Só a constraint | 13 × (1 `201`, 49 `409`); **7 × (1 `201`, 49 `500`)** | 65–93 ms; as falhas ~39 s |
| Constraint + advisory lock por profissional | 20 × (1 `201`, 49 `409`) | 93–172 ms |

Para reproduzir a primeira linha, remova a chamada a `lockBookingsOfProvider` em
`BookingPersistenceAdapter.insert` e aumente `@RepeatedTest(5)` para 20 em
`BookingConcurrencyIntegrationTest`.

## Rodar localmente

Requisitos: Java 21 e Docker.

```bash
cp .env.example .env              # depois defina JWT_SECRET (openssl rand -base64 32)
./mvnw spring-boot:run            # sobe Postgres, RabbitMQ e Grafana pelo compose.yaml
```

- Swagger UI: http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health
- Painel do RabbitMQ (filas, dead letter queue): http://localhost:15672 (guest/guest)
- Grafana (traces no Tempo): http://localhost:3000
- Métricas: http://localhost:8080/actuator/prometheus

### Rodar com Docker (a imagem de produção)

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

A imagem roda o perfil `prod`: só `/actuator/health` fica exposto, então use o setup de
desenvolvimento acima para ver as métricas.

## Testes

```bash
./mvnw verify                     # testes unitários, de arquitetura (ArchUnit) e de integração (Testcontainers) + JaCoCo
```

234 testes em 2026-12-07 (2 deles pulados: o experimento opcional descrito em [Números](#números)),
cerca de 1,5 minuto na máquina de desenvolvimento. Cobertura de linhas do JaCoCo 95%, de branches
77% (relatório em `target/site/jacoco/index.html`). O Docker precisa estar rodando.

- Os testes de integração usam PostgreSQL e RabbitMQ reais (Testcontainers), HTTP real numa porta
  aleatória e um relógio controlável. O RabbitMQ fica atrás de um Toxiproxy, para os testes poderem
  derrubar o broker.
- As regras de concorrência são testadas com threads liberadas juntas por um `CountDownLatch`,
  repetidas porque condições de corrida não falham toda vez.
- A JVM roda em `Asia/Kolkata` (UTC+5:30) de propósito: código que dependa do fuso do servidor falha
  em qualquer lugar, inclusive no CI.

## Deploy

A produção roda a mesma imagem Docker no plano gratuito do Render
([ADR 0008](docs/adr/0008-deployment-and-operations.md)):

| Peça | Serviço | Configurado por |
|---|---|---|
| API (Docker, 512 MB) | Web service do Render, Blueprint `render.yaml`, `autoDeploy: false` | `render.yaml` |
| PostgreSQL | Neon, endpoint direto, `sslmode=require` | `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` |
| RabbitMQ | CloudAMQP, `amqps://` | `SPRING_RABBITMQ_ADDRESSES` |
| Traces | Grafana Cloud (OTLP) | `OTEL_EXPORTER_OTLP_ENDPOINT`, `OTEL_EXPORTER_OTLP_HEADERS` |
| Chave do access token | — | `JWT_SECRET` |

- **Os segredos** ficam só no painel do Render (`sync: false` no `render.yaml`) e nos secrets do
  GitHub. Nada secreto está no repositório nem na imagem.
- **Deploy só depois de um build verde.** O `.github/workflows/ci.yml` roda `./mvnw verify`, gera a
  imagem e então chama o deploy hook do Render (secret `RENDER_DEPLOY_HOOK_URL`). O job de deploy só
  roda enquanto a variável do repositório `RENDER_DEPLOY_ENABLED` for `true` (é, desde 2026-12-07).
- **Health:** o Render verifica `/actuator/health/readiness` (aplicação + banco). O RabbitMQ aparece em
  `/actuator/health`, mas não faz parte de readiness nem de liveness: com o broker fora, os
  agendamentos continuam funcionando e seus eventos esperam no outbox.
- **`/actuator/prometheus` não fica exposto em produção.** O ADR 0008 lista as formas de coletar as
  métricas (porta privada, credenciais ou push via OTLP).
- **A instância gratuita dorme depois de 15 minutos sem tráfego**, e o relay do outbox e o consumidor
  de notificações dormem junto: os eventos esperam no outbox até uma requisição acordar a instância.
  Nada se perde; as notificações atrasam.
- **Acordada em dias úteis, das 7h às 20h (horário de Brasília).** Um agendador externo
  (cron-job.org) chama `/actuator/health/liveness` a cada 10 minutos (`*/10 7-19 * * 1-5`,
  `America/Sao_Paulo`); a liveness não consulta o banco. Não fica acordada 24 horas por causa do plano
  gratuito do banco: com a aplicação acordada, o relay do outbox consulta o banco a cada segundo,
  então o compute da Neon nunca suspende, e o plano gratuito da Neon tem 100 horas de compute por mês.
  Ligado o tempo todo (cerca de 186 horas no menor compute), esse limite acabaria por volta da metade
  do mês e deixaria a API sem banco até o mês seguinte. Esse horário (cerca de 13 horas por dia, no
  máximo 23 dias úteis) usa no máximo umas 75.
- **Acordar é lento com 0,1 CPU, então a produção usa só o compilador JIT rápido da JVM (C1):**
  `JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1` no `render.yaml`. A inicialização cai de 291 s para
  **153 s**. A troca: o código fica menos otimizado, então sob carga longa e contínua a API seria mais
  lenta do que com o compilador completo. Do início do processo até ficar pronta, imagem de produção,
  `--memory=512m`, banco com o esquema já criado, medido localmente em 2026-12-04:

  | CPU | Configuração | Inicialização |
  |---|---|---|
  | 0,1 | **Só C1 (produção)** | **153 s** (158 s com o banco vazio) |
  | 0,1 | JIT completo (o padrão da imagem) | 291 s |
  | 0,1 | JIT completo, `OTEL_JAVAAGENT_ENABLED=false` (sem traces) | 191 s |
  | 0,1 | Só C1, sem agente | 91 s |
  | 0,5 | JIT completo | 56 s |

  No próprio Render, a primeira inicialização (banco vazio, 11 migrações aplicadas em 0,7 s) teve o
  servidor web escutando 128 s depois de a JVM iniciar (log do deploy, 2026-12-07).

### Dados de demonstração e o GIF da corrida

`scripts/seed-demo.sh` cria o profissional de demonstração do [Teste em 2 minutos](#teste-em-2-minutos)
pela API pública (bash e curl): `demo-barber`, um "Haircut" de 30 minutos e disponibilidade todos os
dias, das 8h às 20h em `America/Sao_Paulo`. Rodar de novo não muda nada. A senha vem do ambiente,
nunca do repositório; o `read -s` a deixa fora do histórico do shell:

```bash
read -rsp 'Demo provider password: ' DEMO_PROVIDER_PASSWORD && export DEMO_PROVIDER_PASSWORD
BASE_URL=https://slotguard-bygh.onrender.com scripts/seed-demo.sh
```

O GIF é gravado com o [VHS](https://github.com/charmbracelet/vhs) no Docker, a partir de
`docs/demo/race.tape` (o `docs/demo/Dockerfile` acrescenta o curl à imagem do VHS), contra o app
rodando localmente, como acima. O `BASE_URL` pode apontar para outro lugar; o tape cria as mesmas
contas descartáveis que o `scripts/race.sh` onde quer que aponte:

```bash
docker build -t slotguard-vhs docs/demo
docker run --rm -v "$PWD:/vhs" -e BASE_URL=http://host.docker.internal:8080 slotguard-vhs docs/demo/race.tape
```

No Git Bash (Windows), coloque `MSYS_NO_PATHCONV=1` antes do `docker run` e use `"$(pwd -W):/vhs"`.

## Agendamentos

| Endpoint | Quem | O que faz |
|---|---|---|
| `GET /api/v1/providers/{slug}/offerings` | qualquer um | Os serviços ativos do profissional (id, nome, duração, preço), por nome |
| `GET /api/v1/providers/{slug}/slots?offeringId=&date=` | qualquer um | Horários de início livres de uma data local |
| `POST /api/v1/bookings` | CUSTOMER | Agenda `{offeringId, startAt}`; `201` com `Location: /api/v1/bookings/{id}` |
| `GET /api/v1/bookings/{id}` | o cliente ou o profissional do agendamento | Um agendamento |
| `POST /api/v1/bookings/{id}/cancel` | o cliente ou o profissional do agendamento | Cancela e libera o horário |
| `GET /api/v1/providers/me/bookings?from=&to=&page=&size=` | PROVIDER | Agendamentos que começam em `[from, to)`, do mais antigo para o mais novo |
| `GET /api/v1/customers/me/bookings?page=&size=` | CUSTOMER | Os próprios agendamentos, do mais novo para o mais antigo |

Um agendamento de outra pessoa responde `404 booking-not-found`, exatamente como um que não existe,
então testar ids não revela nada. As páginas têm no máximo 100 itens.

- **O cliente envia só `startAt`.** O fim vem da duração do serviço (offering), então não dá para
  pedir um agendamento com a duração errada. O `startAt` precisa ser um dos horários que a API lista:
  no futuro, na grade de 15 minutos e com o agendamento inteiro dentro de uma janela de
  disponibilidade.
- **As durações dos serviços são múltiplos de 15 minutos** (de 15 a 720), o mesmo passo da grade,
  então agendamentos em sequência preenchem uma janela sem sobrar buracos impossíveis de agendar.
  Verificado no domínio (`422`) e pela constraint `offering_duration_step_ck`.
- **Horário de verão.** A disponibilidade é em hora local, no fuso do profissional; os horários são
  instantes UTC. Cada janela vira primeiro um intervalo real e depois é cortada a cada 15 minutos
  reais. No dia em que o relógio adianta, a hora local que não existe simplesmente não tem horários.
  No dia em que o relógio atrasa, a hora repetida é oferecida duas vezes: em Nova York, em
  2026-11-01, o `localStart` é `01:00` tanto para `05:00Z` quanto para `06:00Z`, e os dois podem ser
  agendados. Os clientes devem sempre devolver o `startAt` (UTC).

### 409 ou 422?

- **409 Conflict:** a requisição é válida, mas o estado atual do que ela atinge (ou uma requisição
  concorrente) a impede. Valores únicos já usados, o ciclo de vida de um agendamento, uma corrida
  perdida.
- **422 Unprocessable Content:** a própria requisição quebra uma regra de negócio. Ela falha
  independentemente dos outros agendamentos ou contas; o cliente precisa mudar o que envia.

| Status | Código | Quando |
|---|---|---|
| 409 | `slot-already-taken` | Outro agendamento confirmado do profissional se sobrepõe (a constraint `booking_no_overlap`) |
| 409 | `booking-already-cancelled` | Cancelar um agendamento já cancelado |
| 409 | `booking-already-started` | Cancelar no início ou depois dele: o agendamento já é histórico |
| 409 | `booking-modified-concurrently` | O agendamento mudou entre a leitura e a escrita (`@Version`) |
| 409 | `email-already-registered`, `slug-already-taken` | Índice único |
| 409 | `data-conflict` | Qualquer outra violação de integridade (caso genérico) |
| 503 | `temporarily-unavailable` | Só no agendamento: um lock do banco não foi obtido em 2 s, ou houve deadlock. Vem com `Retry-After: 1`; a mesma requisição pode dar certo |
| 422 | `start-in-the-past` | O início pedido não está no futuro |
| 422 | `outside-availability` | Fora da grade de 15 minutos, ou não totalmente dentro de uma janela de disponibilidade |
| 422 | `invalid-time-range` | `to` não é depois de `from` |
| 422 | `invalid-offering-duration`, `invalid-offering-name`, `invalid-offering-price` | Regras do serviço |
| 422 | `invalid-availability-window`, `overlapping-availability` | Janelas na mesma requisição |
| 422 | `invalid-time-zone`, `invalid-slug`, `invalid-provider-name`, `invalid-customer-name` | Regras do perfil |
| 422 | `weak-password`, `password-too-long` | Política de senha |

Dois casos no limite. `booking-already-started` é 409 enquanto `start-in-the-past` é 422: o primeiro
atinge um agendamento que existe e cujo estado mudou; o segundo pede algo que nunca pode existir.
`outside-availability` é 422 mesmo a disponibilidade sendo um dado que o profissional pode mudar: ela
define o que pode ser pedido, como um cardápio, enquanto o caso de conflito (outro agendamento pegou
o horário) é o 409.

## Concorrência: por que o banco decide quem fica com o horário

A implementação óbvia tem uma condição de corrida:

```java
if (bookingRepository.existsOverlapping(providerId, start, end)) {  // 1. verifica
    throw new SlotAlreadyTakenException(...);
}
bookingRepository.save(booking);                                    // 2. insere
```

Duas requisições podem executar o passo 1 antes de qualquer uma executar o passo 2: as duas veem o
horário livre e as duas inserem. Isso não é teórico: com exatamente esse código e sem constraint no
banco, 50 requisições simultâneas para um horário confirmaram de 2 a 10 agendamentos (veja
[Números](#números)).

O SlotGuard coloca a regra no PostgreSQL, como uma exclusion constraint:

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;
ALTER TABLE booking ADD CONSTRAINT booking_no_overlap
  EXCLUDE USING gist (provider_id WITH =, tstzrange(start_at, end_at, '[)') WITH &&)
  WHERE (status = 'CONFIRMED');
```

- Ela rejeita qualquer **sobreposição** do mesmo profissional, não só inícios iguais: 10:00–11:00 e
  10:30–11:30 conflitam, enquanto 10:00–11:00 e 11:00–12:00 em sequência não (`'[)'` é semiaberto).
- Só contam linhas `CONFIRMED`, então cancelar um agendamento libera o horário.
- O `INSERT` perdedor falha com SQLState `23P01`. O adaptador de persistência traduz exatamente essa
  constraint em `SlotAlreadyTakenException`, que a API devolve como `409` com
  `type: urn:slotguard:problem:slot-already-taken`.

### O deadlock que a constraint causava sozinha

A primeira versão dependia só da constraint, e o teste de 50 requisições passou no CI. Repetir esse
teste 20 vezes mostrou um problema: em 7 das 20 repetições, os 49 perdedores receberam **HTTP 500
depois de uns 39 segundos**, em vez de um 409 imediato. Continuava existindo exatamente um
agendamento: a garantia se manteve, mas a resposta e a latência estavam erradas.

A causa é como o PostgreSQL verifica uma exclusion constraint: ele adiciona a nova entrada no índice
primeiro e só depois procura entradas em conflito. Quando dois `INSERT`s sobrepostos rodam no mesmo
instante, cada um encontra a entrada ainda não confirmada do outro e espera a outra transação
terminar: um deadlock. O PostgreSQL detecta depois do `deadlock_timeout` (1 s) e aborta uma das
transações (SQLState `40P01`), a mesma espera se forma de novo entre as restantes, e enquanto as 10
conexões do pool estavam presas nesse ciclo, as outras requisições desistiram de esperar por uma
conexão (30 s).

A correção ([ADR 0001](docs/adr/0001-serialize-booking-inserts-per-provider.md)): antes do
`INSERT`, a transação do agendamento pega um advisory lock do PostgreSQL para aquele profissional,
mantido até o commit:

```sql
SET LOCAL lock_timeout = '2s';
SELECT pg_advisory_xact_lock(1, hashtext(provider_id::text));  -- namespace 1 = inserts de agendamento
```

Os inserts do mesmo profissional agora rodam um depois do outro, então o segundo `INSERT` encontra o
primeiro agendamento já gravado e falha na hora com `23P01`. Resultado: 20 de 20 repetições com um
`201` e 49 `409`, em 93–172 ms para as 50 requisições. Agendamentos de profissionais diferentes
nunca esperam uns pelos outros. O lock não substitui a constraint: sem ela, dois inserts enfileirados
dariam certo.

Nenhuma espera por lock segura uma conexão por muito tempo: o `lock_timeout` interrompe qualquer
espera depois de 2 s. Se isso acontecer (`55P03`), ou se ainda houver um deadlock por outro motivo
(`40P01`), a API responde `503 temporarily-unavailable` com `Retry-After: 1`, porque o horário pode
estar livre e a mesma requisição pode dar certo. O `BookingLockFailureIntegrationTest` produz os dois
erros de verdade com uma segunda conexão ao banco.

```mermaid
sequenceDiagram
    autonumber
    participant A as Cliente A
    participant B as Cliente B
    participant API as API SlotGuard
    participant DB as PostgreSQL
    A->>API: POST /bookings (ter 10:00)
    B->>API: POST /bookings (ter 10:00)
    API->>DB: tx 1: advisory lock (profissional) - concedido
    API->>DB: tx 2: advisory lock (profissional) - espera
    API->>DB: tx 1: INSERT booking (A)
    DB-->>API: tx 1 COMMIT ok, lock liberado
    API-->>A: 201 Created
    API->>DB: tx 2: lock concedido, INSERT booking (B)
    DB-->>API: tx 2 falha: 23P01 booking_no_overlap
    API-->>B: 409 slot-already-taken (ProblemDetail)
```

**Testes** (`BookingConcurrencyIntegrationTest`, PostgreSQL no Testcontainers, HTTP real):
50 requisições para o mesmo horário são liberadas juntas com um `CountDownLatch` → exatamente um
`201`, 49 `409`, uma linha `CONFIRMED`, repetido 5 vezes por build porque o deadlock era uma
corrida. O mesmo vale para 50 requisições divididas entre dois horários sobrepostos. Dois
cancelamentos paralelos do mesmo agendamento → um `200`, um `409` (lock otimista com `@Version`).

Outras escolhas:
- *Verificar dentro de um lock, sem constraint* (o mesmo lock e depois "está livre?" em Java) só é
  correto enquanto todo caminho do código pegar o lock. A constraint vale para qualquer escrita,
  inclusive uma correção manual em SQL, então ela continua sendo a garantia, e o lock só existe para
  o perdedor falhar rápido.
- *Repetir em caso de deadlock*, em vez do lock, ainda pagaria 1 s por deadlock segurando conexões.
- *Lock otimista* não ajuda: o agendamento em conflito é uma linha *nova*, não há versão existente
  para comparar.

## Mensageria confiável: outbox, relay e consumidor idempotente

Quando um agendamento é confirmado ou cancelado, o cliente recebe uma notificação. Ela não pode se
perder, não pode ser enviada duas vezes e nunca pode anunciar um agendamento que foi desfeito
(rollback).

```mermaid
flowchart LR
    subgraph TX["uma transação no banco (POST /bookings)"]
        B["INSERT booking"] --> O["INSERT outbox_event"]
    end
    O -. depois do commit .-> R["Outbox relay<br/>a cada 1 s, FOR UPDATE SKIP LOCKED"]
    R -- "publica, espera o confirm" --> X(["slotguard.events<br/>topic exchange"])
    R -- "ack → published_at" --> O
    X -- "booking.*" --> Q[["notification.booking-events"]]
    Q --> C["Consumidor: INSERT processed_message<br/>ON CONFLICT DO NOTHING → envia → notification_log"]
    C -- "falhou 4 vezes" --> D[["notification.booking-events.dlq"]]
```

- **Transactional outbox** ([ADR 0002](docs/adr/0002-transactional-outbox.md)). O agendamento e uma
  linha em `outbox_event` são gravados juntos; nada é enviado ao RabbitMQ dentro dessa transação.
  Publicar antes do commit poderia anunciar um agendamento que depois sofre rollback; publicar depois
  perde o evento se o processo morrer ou o broker estiver fora. Um agendamento funciona mesmo com o
  RabbitMQ fora: o evento espera na tabela (testado cortando a conexão com o broker via Toxiproxy).
- **Relay.** A cada segundo ele trava até 50 linhas pendentes com `FOR UPDATE SKIP LOCKED`, publica
  cada uma com publisher confirms (id da mensagem = id do outbox) e preenche `published_at` só nos
  eventos que o broker confirmou e roteou. Por que isso é seguro com várias instâncias: o lock da
  linha, mantido até o relay dar commit, deixa os outros relays longe dessas linhas, e o `SKIP LOCKED`
  faz os outros pegarem as próximas linhas em vez de esperar. 4 relays em paralelo sobre 200 eventos
  publicam 200 mensagens, cada linha tentada uma vez; sem o lock, 800.
- **Entrega at-least-once.** Se o relay morrer depois do ack do broker e antes do commit, o evento é
  publicado de novo; o RabbitMQ também reentrega o que não foi confirmado. Por isso o consumidor é
  idempotente ([ADR 0003](docs/adr/0003-idempotent-consumer-retry-and-dlq.md)): numa transação, ele
  insere o id da mensagem em `processed_message` com `ON CONFLICT DO NOTHING`; nenhuma linha inserida
  significa duplicata, confirmada e ignorada. 10 entregas simultâneas da mesma mensagem → 1
  notificação.
- **Retentativas e dead letter queue.** Uma mensagem que falha é tentada 4 vezes (esperas de 1 s,
  2 s, 4 s) e depois rejeitada para `notification.booking-events.dlq`, para uma pessoa inspecionar.
- **Nenhum dado pessoal nos eventos.** Os payloads levam ids e horários. O consumidor pede o e-mail ao
  módulo de auth na hora de enviar.
- **O efeito externo não é transacional, e esse é o risco que sobra.** Um e-mail enviado não volta
  atrás, então nenhuma transação do banco consegue cobri-lo. O consumidor envia dentro da própria
  transação e só confirma a mensagem depois do commit:
  - *O envio falha:* a transação sofre rollback (incluindo `processed_message`), a mensagem é
    tentada de novo e, depois de 4 falhas, espera na dead letter queue. Nada se perde em silêncio.
  - *O envio dá certo e depois o commit falha* (banco fora, processo morto entre os dois): a mensagem
    é reentregue, não está registrada como processada, e o e-mail é enviado **de novo**.
    - Com o **Resend** (o remetente real aqui), a requisição leva o id da mensagem como
      `Idempotency-Key`, e o Resend descarta uma repetição da mesma chave por 24 horas: o cliente
      recebe um e-mail só.
    - Com **um provedor sem chave de idempotência**, o cliente recebe o mesmo e-mail duas vezes.
      Nada do nosso lado consegue evitar isso.

  É uma escolha deliberada: uma duplicata rara é melhor que uma confirmação de agendamento perdida.

O `NotificationSender` padrão só escreve uma linha de log (ids, nunca o endereço). E-mail de verdade:
`SLOTGUARD_NOTIFICATION_SENDER=resend` e `RESEND_API_KEY`. **Não validado de ponta a ponta:** o
remetente do Resend é testado contra uma imitação local da API HTTP do Resend, sozinho e num contexto
completo da aplicação com `sender=resend` (`ProductionWiringIntegrationTest`), mas nenhum e-mail foi
enviado pelo serviço real do Resend.

### Eventos podem chegar fora de ordem

O relay publica do mais antigo para o mais novo, mas um evento posterior pode ultrapassar um anterior
do mesmo agendamento:
- duas instâncias da aplicação rodam seus relays ao mesmo tempo, e a que tem o `booking.cancelled`
  publica antes da que tem o `booking.confirmed`;
- o broker rejeita o `booking.confirmed` e aceita o `booking.cancelled` enviado depois dele, então a
  confirmação sai na próxima execução do relay;
- o `booking.confirmed` falha 4 vezes, vai para a dead letter queue e é devolvido depois que o
  cancelamento já foi tratado.

**Como um consumidor deve lidar com isso:** nunca supor que o evento anterior foi processado, e nunca
deixar um evento mais antigo desfazer um mais novo.
- Todo evento é autossuficiente (um cancelamento leva o cliente, o horário de início e o fuso), então
  um cancelamento que chega primeiro pode ser notificado sozinho.
- `CANCELLED` é final, e `occurredAt` diz qual evento é mais novo. Um consumidor que guarda estado
  por agendamento ignora um `booking.confirmed` que chega depois de um `booking.cancelled` do mesmo
  agendamento.

**O que o consumidor de notificações faz:** antes de enviar uma confirmação, ele consulta o
`notification_log`. Se o cancelamento do agendamento já foi enviado, a confirmação é pulada
(resultado `OUTDATED`), mas ainda marcada como processada. Senão o cliente receberia "confirmado"
depois de "cancelado".

Essa verificação sozinha seria "verifica e depois age". Uma confirmação tratada enquanto o
cancelamento ainda está sendo enviado (sem commit) não o veria. Por isso os dois rodam sob um
advisory lock por agendamento (namespace 2, `lock_timeout` de 10 s): a confirmação espera a transação
do cancelamento terminar e então enxerga a linha dele. Agendamentos diferentes nunca esperam uns
pelos outros.

O `OutOfOrderEventsIntegrationTest` segura o lock a partir de outra conexão, como faria um
cancelamento em andamento. Ele mostra a confirmação esperando e depois sendo pulada quando o
cancelamento dá commit. Sem o lock, esse teste obtém `SENT`.

### Limitações conhecidas

- **As tabelas crescem sem limite.** Linhas publicadas de `outbox_event` e linhas de
  `processed_message` nunca são apagadas. Ainda não existe uma limpeza agendada; ela apagaria:
  - linhas publicadas do outbox com mais de alguns dias;
  - linhas de `processed_message` mais antigas que o maior tempo em que uma mensagem ainda pode ser
    reentregue.

## Observabilidade: um trace da requisição até a notificação

O agente Java do OpenTelemetry rastreia HTTP, JDBC e RabbitMQ sem mudar o código. O outbox quebraria
o trace: o relay publica depois, em outra thread. Por isso o trace é salvo junto com o evento e
restaurado pelo relay ([ADR 0004](docs/adr/0004-trace-context-through-the-outbox.md)). Um
agendamento é um trace. Esta é a árvore de spans real de um agendamento, do Tempo local (spans
repetidos do framework removidos):

```text
POST /api/v1/bookings                                  SERVER    (agente)
├─ booking.create                                      INTERNAL  (manual: booking.id, provider.id, offering.id)
│  ├─ SELECT offering / provider / weekly_availability CLIENT
│  ├─ SELECT pg_advisory_xact_lock(...)                CLIENT
│  ├─ INSERT booking                                   CLIENT
│  ├─ INSERT outbox_event   (salva o traceparent)      CLIENT
│  └─ outbox.relay                                     INTERNAL  (manual, ~1 s depois, outra thread; pai restaurado)
│     ├─ slotguard.events publish                      PRODUCER  (agente; o trace vai nos headers da mensagem)
│     │  └─ booking.confirmed process                  CONSUMER  (agente, módulo notification)
│     │     ├─ INSERT processed_message                CLIENT
│     │     ├─ SELECT user_account                     CLIENT
│     │     └─ INSERT notification_log                 CLIENT
│     └─ Channel.waitForConfirms                       CLIENT
└─ Transaction.commit
```

A mesma árvore em produção: um agendamento de teste em 2026-12-07, no Grafana Cloud (Tempo). O
overview no topo mostra a linha do tempo: a resposta HTTP termina primeiro, depois o relay publica e o
consumidor grava a notificação, tudo no mesmo trace (1,81 s, 36 spans).

![Um agendamento, um trace: POST /api/v1/bookings passando pelo outbox e pelo RabbitMQ até a notificação, no Grafana Cloud](docs/images/trace.png)

- **Spans manuais só onde o agente não tem como saber:** `booking.create` e `outbox.relay`. Os
  atributos são só ids, nunca e-mail ou nome. Um agendamento recusado (409, 422) não é um erro do
  sistema: ele recebe `slotguard.problem` = o código do problema (pesquisável com o TraceQL
  `{ span.slotguard.problem = "slot-already-taken" }`). Falhas (incluindo 503) marcam o status de
  erro.
- **As consultas periódicas do relay não são rastreadas.** Senão haveria um trace por segundo, quase
  sempre um `SELECT` vazio. Cada consulta roda sob um contexto "não amostrado", então o agente não
  registra nada dentro dela; o span `outbox.relay` de cada evento continua sendo registrado, porque o
  pai dele é o trace do evento.
- **Os logs são JSON** (nomes de campo do Logstash), um objeto por linha. Com o agente ligado, toda
  linha escrita dentro de um trace leva `trace_id` e `span_id`, então uma linha de log leva ao trace
  e vice-versa.
- **Métricas** em `/actuator/prometheus` (só nos perfis local e de teste; não expostas em produção,
  veja [Deploy](#deploy)), ao lado das métricas padrão de JVM, HTTP e pool:

  | Métrica | Significado |
  |---|---|
  | `slotguard_bookings_confirmed_total` | Agendamentos criados, contados quando a transação dá commit |
  | `slotguard_bookings_conflicts_total` | Agendamentos recusados porque o horário já estava ocupado (409) |
  | `slotguard_outbox_pending` | Eventos ainda não publicados. Deve ficar perto de 0; um valor que só cresce significa broker fora ou relay travado |

- **A configuração é só por variáveis de ambiente:**

  | Variável | Valor |
  |---|---|
  | `OTEL_SERVICE_NAME` | `slotguard` |
  | `OTEL_EXPORTER_OTLP_ENDPOINT` | Para onde mandar os traces. Padrão local `http://localhost:4318` (o container otel-lgtm) |
  | `OTEL_EXPORTER_OTLP_HEADERS` | Credenciais do Grafana Cloud (secreto; desnecessário localmente) |
  | `OTEL_METRICS_EXPORTER`, `OTEL_LOGS_EXPORTER` | `none`: as métricas são coletadas pelo Prometheus, os logs vão para o stdout |
  | `OTEL_INSTRUMENTATION_SPRING_SCHEDULING_ENABLED` | `false`: deixa as consultas do relay fora dos traces |

  O `./mvnw spring-boot:run` liga o agente (`target/otel/opentelemetry-javaagent.jar`, versão fixada
  no `pom.xml`) e define essas variáveis para uso local.
- **Para ver localmente:** suba a aplicação, faça um agendamento, abra o Grafana em
  http://localhost:3000 e vá em Explore → Tempo → TraceQL `{ name = "booking.create" }`.
- **O que o build testa e o que não testa:** os testes rodam sem o agente e usam um SDK do
  OpenTelemetry em memória. Eles provam que o `traceparent` salvo com o evento é o do span
  `booking.create`, que `outbox.relay` é filho dele, que um valor ausente ou corrompido começa um
  trace novo e que nenhum atributo contém dado pessoal. Também verificam as três métricas. Os spans do
  próprio agente (HTTP, JDBC, RabbitMQ, o consumidor) foram conferidos à mão, com o agente 2.34.0 e a
  stack otel-lgtm local, como mostrado acima.
- **Ruído que sobra nos traces:** o trabalho de inicialização (Flyway, validação do esquema,
  declaração das filas) aparece uma vez por inicialização. As verificações periódicas de conexão do
  pool (`HikariPool-1:housekeeper`) aparecem como alguns traces minúsculos por minuto. Cada mensagem
  consumida deixa um trace separado de um span só, o `basic.ack`.

## Autenticação

| Endpoint | O que faz |
|---|---|
| `POST /api/v1/auth/register` | Cria uma conta (`PROVIDER` ou `CUSTOMER`) e o perfil dela numa transação |
| `POST /api/v1/auth/login` | E-mail + senha → access token (JWT, 15 min) + refresh token (opaco, 14 dias) |
| `POST /api/v1/auth/refresh` | Refresh token → novo access token + **novo** refresh token (rotação) |

Envie o access token como `Authorization: Bearer <token>`. Os erros seguem o ProblemDetail da RFC
7807: 401 `urn:slotguard:problem:invalid-credentials`, `invalid-refresh-token`,
`refresh-token-reused`, `unauthorized`; 403 `forbidden`; 409 `email-already-registered`,
`slug-already-taken`.

Decisões que não são óbvias:

- **JWT curto + refresh token opaco.** Um JWT é verificado sem consultar o banco, o que mantém cada
  requisição barata, mas não pode ser revogado antes de expirar. Por isso ele vive só 15 minutos. O
  refresh token é a parte revogável: um valor aleatório de 256 bits guardado no servidor.
- **O refresh token é guardado como hash SHA-256, não BCrypt.** Se a tabela vazar, os hashes não
  servem para nada. Um hash lento é desnecessário aqui: com 256 bits aleatórios não há o que
  adivinhar, e um hash sem salt pode ser buscado por índice. As senhas, que têm pouca entropia, usam
  BCrypt.
- **Rotação com detecção de reuso.** Cada refresh token funciona uma vez. Se um token já usado
  voltar, o cliente ou um atacante tem uma cópia e o servidor não consegue saber qual, então todos os
  tokens daquele login (a *família*) são revogados e o usuário entra de novo. Outras sessões (outros
  logins) não são afetadas. A revogação é gravada mesmo com a requisição falhando com 401
  (`@Transactional(noRollbackFor = RefreshTokenReusedException.class)`): com o rollback padrão, a
  revogação seria desfeita.
- **Refreshes simultâneos são serializados.** A linha do token é lida com `SELECT ... FOR UPDATE`.
  Sem o lock, duas requisições com o mesmo token poderiam ver o token como não usado e as duas
  receberiam um token novo válido. Com o lock, a segunda vê um token usado e é tratada como
  repetição. Isso é rígido: um cliente que repete um refresh depois de um timeout de rede perde a
  sessão. Um curto período de tolerância seria o relaxamento usual, se isso atrapalhar usuários
  reais.
- **O BCrypt roda fora da transação do banco.** O hash é lento de propósito (dezenas de
  milissegundos). Cadastro e login calculam o hash primeiro e só depois abrem uma transação, para não
  segurar uma conexão do pool enquanto a CPU trabalha.
- **Mesma resposta, mesmo custo, para e-mail desconhecido e senha errada.** O login compara contra um
  hash BCrypt falso quando o e-mail não existe, então o tempo de resposta não revela quais e-mails
  estão cadastrados. O cadastro revela (409), que é a troca usual de um formulário de inscrição.
- **As senhas são limitadas a 72 bytes**, não caracteres: o BCrypt ignora tudo depois do byte 72,
  então senhas maiores seriam cortadas em silêncio.
- **A unicidade é garantida pelo banco.** Não há uma consulta "esse e-mail existe?" antes do insert
  (dois cadastros simultâneos passariam pelos dois). O índice único decide, e o adaptador de
  persistência traduz essa violação específica num 409.
- **HS256 (segredo compartilhado)** porque este serviço emite e verifica os tokens. Se outros
  serviços precisassem verificá-los, o RS256 permitiria que eles tivessem só a chave pública. A chave
  vem da variável de ambiente `JWT_SECRET`; a aplicação não sobe se ela faltar ou tiver menos de 256
  bits.

Não implementado (seria o próximo passo para um sistema em produção): limite de tentativas de login,
um endpoint de logout e um job que apague refresh tokens expirados.

## Trade-offs conhecidos

### Serviços (offerings): a última escrita vence

Atualizações simultâneas do mesmo serviço não são detectadas: se duas requisições o alterarem ao
mesmo tempo, a que der commit por último sobrescreve a outra. A tabela `offering` não tem coluna
`version` de propósito.

**Por quê:** só o profissional dono de um serviço pode editá-lo, então um conflito real significa uma
pessoa editando em duas abas ao mesmo tempo. Perder uma dessas edições é aceitável, e nada mais
depende dos detalhes do serviço naquele momento. O lock otimista fica onde uma atualização perdida
causaria dano: a tabela `booking` tem uma coluna `version`, então um cancelamento não consegue
sobrescrever em silêncio uma mudança concorrente.

**Se isso precisar mudar um dia:** adicione uma coluna `version bigint NOT NULL DEFAULT 0` numa nova
migração Flyway, mapeie com `@Version` na entidade JPA, devolva o valor aos clientes (como `ETag` ou
campo) e exija-o no `PUT`. Uma versão desatualizada passa a lançar
`OptimisticLockingFailureException`, que o adaptador de persistência traduz em `ConflictException`:
HTTP 409 com ProblemDetail, para o cliente recarregar e tentar de novo.
