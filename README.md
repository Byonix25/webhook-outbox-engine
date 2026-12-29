# Webhook & Outbox Engine

MVP de un motor de ingesta y entrega confiable de webhooks con **Transactional Outbox**, **HMAC-SHA256**, **idempotencia atómica en PostgreSQL**, **rate limiting por endpoint en Redis**, **reintentos con backoff exponencial + jitter**, **Dead Letter Queue (DLQ)** y **observabilidad (Actuator + Prometheus + logs JSON)**.

Diseñado como proyecto de portafolio backend en **Java 21 + Spring Boot 3.4 + PostgreSQL 16 + Redis 7**.

---

## Arquitectura y flujo

```mermaid
flowchart LR
    P["Producer / Webhook Sender"] -->|"POST /api/v1/webhooks/ingest<br/>X-Signature-256, X-Timestamp,<br/>Idempotency-Key"| API["WebhookIngestController"]
    API --> HMAC["Validación HMAC-SHA256<br/>en bytes crudos + ventana 300s<br/>(MessageDigest.isEqual)"]
    HMAC -->|"Firma inválida o timestamp vencido"| R401["401 Unauthorized"]
    HMAC -->|"Válido"| TX["@Transactional<br/>ON CONFLICT DO NOTHING"]
    TX -->|"Duplicado"| R200["200 OK (duplicate: true)"]
    TX -->|"Nuevo"| DB[("PostgreSQL<br/>events + outbox_events")]
    TX --> R202["202 Accepted"]

    W["Outbox Worker<br/>(@Scheduled)"] -->|"SELECT ... FOR UPDATE<br/>SKIP LOCKED"| DB
    W --> RL{"Redis Lua<br/>Token Bucket"}
    RL -->|"Sin tokens"| REQUEUE["Liberar lock<br/>(sin consumir intento)"]
    REQUEUE --> DB
    RL -->|"Permitido"| HTTP["RestClient POST<br/>(connect/read timeout<br/>+ firma saliente)"]
    HTTP -->|"2xx"| DEL["DELIVERED"]
    HTTP -->|"429 / 5xx / timeout"| RETRY{"attempts < maxAttempts?"}
    RETRY -->|"Sí"| BF["FAILED<br/>Backoff exponencial + jitter<br/>update next_attempt_at"]
    RETRY -->|"No (o 4xx permanente)"| DLQ["DEAD (DLQ)"]
    DEL --> DB
    BF --> DB
    DLQ --> DB
    DLQ -->|"POST /api/v1/events/{id}/replay"| REPLAY["Reset -> PENDING"]
    REPLAY --> DB
```

### Decisiones técnicas destacadas
- **Validación HMAC en bytes crudos**: el controlador recibe `byte[]`, nunca re-serializa JSON antes de verificar la firma. Se firma `<X-Timestamp>.<rawBody>` y se compara con `MessageDigest.isEqual` (tiempo constante) para mitigar *timing* y *replay attacks*.
- **Idempotencia libre de carreras**: `INSERT INTO events ... ON CONFLICT (idempotency_key) DO NOTHING` garantiza exactamente 1 evento y 1 registro de outbox incluso bajo solicitudes concurrentes idénticas, sin envenenar la transacción de PostgreSQL.
- **Zero ORM magic**: repositorios con `JdbcClient` + Flyway para control explícito de `JSONB`, índices parciales de polling y `FOR UPDATE SKIP LOCKED`.
- **Rate limiting sin quemar intentos**: script Lua atómico en Redis (token bucket por endpoint); si no hay tokens, se libera el lock y se reagenda con jitter sin incrementar `attempts`.
- **Recuperación de locks huérfanos**: el worker recupera automáticamente filas en `PROCESSING` cuyo `locked_at` excede `WORKER_LOCK_TIMEOUT_SECONDS`.
- **Observabilidad lista para producción**: `/actuator/health` (liveness/readiness), `/actuator/metrics`, `/actuator/prometheus` (métricas `webhook.ingest.total`, `webhook.delivery.total`, `webhook.delivery.duration`, `webhook.replay.total`) y logs JSON estructurados (`logstash`) con `correlationId` / `traceId`.

---

## Estructura de paquetes

```text
src/main/java/com/portfolio/webhook
├── api
│   ├── advice          # GlobalExceptionHandler (RFC 7807 ProblemDetail)
│   ├── controller      # Ingest, Operations, Endpoints, Chaos Mock
│   └── dto             # Request/Response records
├── application
│   ├── dto             # Comandos y resultados
│   ├── exception       # Excepciones de aplicación
│   └── usecase         # Ingest, ProcessOutbox, QueryEvents, Replay, Endpoints, Chaos
├── domain
│   ├── model           # Records y EventStatus (puro Java)
│   ├── port            # Interfaces de repositorios, RateLimiter y WebhookHttpClient
│   └── service         # HmacSignatureService, BackoffCalculator
└── infrastructure
    ├── config          # AppConfig, HttpClientConfig
    ├── http            # RestClientWebhookHttpClient
    ├── observability   # CorrelationIdFilter (MDC)
    ├── persistence     # JdbcClient repositories (PostgreSQL)
    ├── redis           # RedisRateLimiter (Lua token bucket)
    └── worker          # OutboxWorkerScheduler
```

---

## Arranque rápido con Docker Compose

```bash
cp .env.example .env
docker compose up --build -d
```

Verificar estado:
```bash
curl -s http://localhost:8080/actuator/health | jq .
```

*(Si usas Podman: `podman-compose up --build -d`.)*

---

## Variables de entorno

| Variable | Default | Descripción |
|---|---|---|
| `APP_PORT` | `8080` | Puerto HTTP expuesto por la app |
| `DB_URL` | `jdbc:postgresql://localhost:5432/webhooks` | URL JDBC de PostgreSQL |
| `DB_USERNAME` | `webhooks` | Usuario de PostgreSQL |
| `DB_PASSWORD` | `webhooks` | Contraseña de PostgreSQL |
| `REDIS_HOST` | `localhost` | Host de Redis |
| `REDIS_PORT` | `6379` | Puerto de Redis |
| `WEBHOOK_INGEST_SECRET` | `whsec_dev_secret_change_me` | Secreto HMAC-SHA256 para validar `/ingest` |
| `WEBHOOK_TIMESTAMP_TOLERANCE_SECONDS` | `300` | Ventana máxima permitida para `X-Timestamp` |
| `DEFAULT_TARGET_URL` | `http://localhost:8080/api/v1/mock/receiver` | Destino del endpoint `default` sembrado por Flyway |
| `DEFAULT_ENDPOINT_SIGNING_SECRET` | `whsec_outbound_dev_secret` | Secreto HMAC para firmar entregas salientes del endpoint `default` |
| `WORKER_ENABLED` | `true` | Activa/desactiva el scheduler del worker |
| `WORKER_POLL_INTERVAL_MS` | `1000` | Frecuencia de polling en ms |
| `WORKER_BATCH_SIZE` | `10` | Lote reclamado con `FOR UPDATE SKIP LOCKED` |
| `WORKER_LOCK_TIMEOUT_SECONDS` | `60` | Tiempo antes de recuperar un lock en `PROCESSING` |
| `WORKER_MAX_ATTEMPTS` | `5` | Intentos máximos antes de pasar a `DEAD` (DLQ) |
| `WORKER_BASE_BACKOFF_MS` | `1000` | Backoff base exponencial (ms) |
| `WORKER_MAX_BACKOFF_MS` | `300000` | Backoff máximo (ms) |
| `CHAOS_MOCK_ENABLED` | `true` | Habilita `/api/v1/mock/*` |
| `LOG_FORMAT` | `logstash` | Formato de logs (`logstash` JSON o vacío para texto plano) |

---

## Pruebas manuales con `curl`

### 1. Enviar webhook válido (firmado con HMAC-SHA256)

```bash
SECRET="whsec_dev_secret_change_me"
TS=$(date +%s)
BODY='{"event_type":"order.paid","data":{"orderId":"ord-1001","amount":99.50}}'
SIG="sha256=$(printf '%s.%s' "$TS" "$BODY" | openssl dgst -sha256 -hmac "$SECRET" | awk '{print $2}')"

curl -i -X POST http://localhost:8080/api/v1/webhooks/ingest \
  -H "Content-Type: application/json" \
  -H "X-Timestamp: $TS" \
  -H "X-Signature-256: $SIG" \
  -H "Idempotency-Key: idem-order-1001" \
  -H "X-Correlation-Id: demo-trace-001" \
  -d "$BODY"
```

Reenvía exactamente el mismo comando para comprobar idempotencia: devolverá `200 OK` con `"duplicate": true` sin crear otro evento.

### 2. Probar firma inválida (401)

```bash
curl -i -X POST http://localhost:8080/api/v1/webhooks/ingest \
  -H "Content-Type: application/json" \
  -H "X-Timestamp: $(date +%s)" \
  -H "X-Signature-256: sha256=deadbeef" \
  -d '{"event_type":"order.paid"}'
```

### 3. Simular caos (fallos 500 + latencia) y llevar un evento a DLQ

```bash
# 100% de fallos con HTTP 500 y 150ms de latencia
curl -s -X PUT http://localhost:8080/api/v1/mock/chaos \
  -H "Content-Type: application/json" \
  -d '{"failureRate":1.0,"failureStatus":500,"latencyMs":150}'
```

Envía un evento con un nuevo `Idempotency-Key` y consulta su progreso:

```bash
# Listar eventos (opcional: ?status=DEAD | FAILED | DELIVERED | PENDING)
curl -s "http://localhost:8080/api/v1/events?status=FAILED" | jq .

# Ver intentos de entrega de un evento
curl -s "http://localhost:8080/api/v1/events/<EVENT_ID>/attempts" | jq .
```

### 4. Restaurar destino y hacer Replay manual desde DLQ

```bash
curl -s -X PUT http://localhost:8080/api/v1/mock/chaos \
  -H "Content-Type: application/json" \
  -d '{"failureRate":0.0,"failureStatus":500,"latencyMs":0}'

curl -i -X POST "http://localhost:8080/api/v1/events/<EVENT_ID>/replay"
```

### 5. Métricas Prometheus

```bash
curl -s http://localhost:8080/actuator/prometheus | grep webhook_
```

---

## Ejecutar tests

Con Maven y Docker/Podman activos (los tests de integración usan Testcontainers PostgreSQL + Redis + WireMock):

```bash
mvn test
```
