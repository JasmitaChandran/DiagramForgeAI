# Local operations

## Initialization and upgrade

Run `./scripts/init-env.py` as the user who will operate Compose. This helper
uses Python's secrets module and OpenSSL. It generates random local credentials
in `.env` with mode 0600 and a 3072-bit key pair in `.secrets/` with directory
mode 0700. Individual PEM files must be readable by the non-root container UID
through Compose file mounts. Keep their enclosing directory private. Only
architecture gets the private key. Secrets are excluded from Git and build
contexts. Database, broker, Valkey and Grafana passwords are supplied through
local container environment variables. Users with Docker administration access
can inspect them. Do not publish rendered Compose configurations or logs.

For an earlier installation, stop the old applications and retain the original
credentials and volumes. Back up valuable data with PostgreSQL tooling before
changing database names. Run the initializer, then `docker compose up --build -d --wait`.
The `db-init` container runs [the bootstrap SQL](../infrastructure/postgres/init.sql)
after PostgreSQL accepts TCP connections. It renames the former databases in
place, creates missing roles and databases, assigns owners and revokes public
database access. A conflicting old and new name stops the script. Resolve it
from the backup before proceeding. No tables or volumes are dropped. The
three Flyway histories advance when the applications start.

An existing volume retains its passwords. Editing `.env` alone will not rotate
them. If a key pair is lost, restore the pair together. Deliberate signing key
rotation requires coordinated replacement and restarts of all four processes.
Existing JWTs will be invalidated. The local setup has no overlapping key window.

## Configuration

| Variable | Default | Effect |
| --- | --- | --- |
| `VITE_GITHUB_URL` | empty | Optional public HTTPS GitHub repository URL. Rebuild the frontend to change the link. |
| `WEB_PORT`, `GATEWAY_PORT` | 5173, 8080 | Local loopback ports |
| `JWT_TTL_SECONDS` | 900 | Lifetime in seconds, between 1 and 3600 |
| `CORS_ORIGINS` | http://127.0.0.1:5173,http://localhost:5173 | Comma-separated exact origins. Wildcards are rejected. |
| `AUTH_LIMIT`, `REQUEST_LIMIT` | 20, 120 | Requests per fixed 60-second window |
| `MAX_REQUEST_BYTES` | 131072 | Ordinary request limit, maximum 1 MiB. The multipart document route separately permits 2,112 KiB including form overhead and 2 MiB of file content. |
| `EMBEDDINGS_ENABLED` | false | Enable [local MiniLM indexing](knowledge.md). Reindex previous lexical uploads after enabling. |
| `CHUNK_OVERLAP` | 32 | Overlap in UTF-16 units, 0–74 |
| `RETRIEVAL_TOP_K` | 5 | Default number of hits, 1–20 |
| `TRACE_EXPORT`, `TRACE_SAMPLE` | false, 0.1 | Enable OTLP tracing and set sampling proportion |
| `GENERATION_CAPACITY` | 8 | Maximum queued plus running generation jobs, from 1 to 128 |
| `AUDIT_CACHE_PASSWORD` | generated | Separate credential for disposable report caching. Rerun the initializer when upgrading. |
| `GENERATION_ENABLED` | false | Allow calls to the optional local Ollama runtime |

The gateway uses the immediate network peer for anonymous requests. Users
behind one reverse proxy share that anonymous limit. Protected traffic uses
the verified JWT subject. Client-supplied forwarding headers cannot choose
a rate-limit key. Revisit trusted proxy configuration for a larger deployment.

The Compose stack injects the `platform` Spring profile, Docker DNS URLs,
per-service DB settings, broker settings and mounted keys. No discovery
server is required. A service running outside Docker must set the equivalent
platform configuration. For keys use Spring resource URLs in `JWT_PUBLIC_KEY`
and, on architecture only, `JWT_PRIVATE_KEY`. For local development without
those dependencies, starting a bare JAR exposes only the original read-only
probe mode. It cannot create accounts or modify data.

## Health, traces and failure recovery

- `docker compose ps -a` shows service health. A successful `db-init` exits 0.
  Inspect a private probe with `docker compose exec -T api-gateway curl -fsS http://knowledge-service:8083/actuator/health`.
  Separate operations contracts describe probes and metrics.
- Use `TRACE_EXPORT=true TRACE_SAMPLE=1.0 docker compose --profile observability up -d --wait`
  for a short local tracing session. Run `./scripts/demo.py`, then look up its
  correlation ID in `docker compose logs --since 5m`. The collector emits
  summary counts rather than retaining searchable traces. Prometheus scrapes
  every 20 seconds and retains up to 24 hours or 256 MB. Sign into local
  Grafana as `admin` with the generated password and query
  `up{job="diagramforge"}` on the provisioned DiagramForge data source.
- A 429 includes `Retry-After`. A 503 can mean a dependency is down or a
  circuit is open. Check health before resubmitting. The gateway does not
  automatically repeat POSTs. Client resubmission can create a second job.
- List broker queues with
  `docker compose exec -T -u rabbitmq rabbitmq rabbitmqctl list_queues name messages_ready messages_unacknowledged`.
  Inspect pending deliveries with a service-local database administrator.
  Check `event_id`, `attempts`, `available_at` and `parked_at` in `event_outbox`.
  Avoid dumping event bodies into logs. Diagnose a DLQ cause before replay.
  See [event delivery](../contracts/events/README.md) for guarantees.
- The optional `models` profile starts Ollama with no automatic pulls. Verify
  model hashes against [the inventory](../COST_AND_LICENSES.md) before enabling
  `GENERATION_ENABLED=true`. See [generation](generation.md) for the alternative
  host daemon, context and timeout settings, fallback model and real tests.
  Proposals require approval before creating an architecture. The standard
  test suite uses mocks and tests disabled generation in isolated Compose.

## Local dashboards

Run the following with the normal loopback ports. Enable full sampling only
for a short verification window.

```sh
TRACE_EXPORT=true TRACE_SAMPLE=1 docker compose --profile observability up -d --build --wait
./scripts/container-stats.py
```

Leave the sampler in a dedicated terminal. It runs Docker CLI stats on the
selected project every 15 seconds plus collection time and atomically updates
an ignored text file. Only numeric samples and Compose service names go to
the read-only metrics endpoint. No monitoring service has Docker socket access.
Use `--project NAME` for a nondefault project or `--once` for a single sample.
Run one sampler per checkout. The CPU and memory charts stop displaying
samples after 60 seconds without an update. Without an initial sample that
target reports down. Stopping the sampler does not stop the application.

Open [Grafana](http://127.0.0.1:3000) with the locally generated admin
credential. The DiagramForge folder contains **Service health** and
**Generation and retrieval**. After at least two 20-second scrapes run
`./scripts/observability.py` in a second terminal. It checks target health,
fetches both provisioned dashboards, executes all 16 queries and verifies
a synthetic trace through Nginx and the gateway. Empty series before relevant
traffic are expected. Model metrics require enabled, loaded models.
The RabbitMQ plugin is internal. Its per-queue endpoint includes the three
application queues and three dead-letter queues.

Stop the sampler with Ctrl+C. To return to the lightweight stack, run
`docker compose --profile observability stop grafana prometheus otel-collector container-metrics`
and `TRACE_EXPORT=false docker compose up -d --wait`.
[Performance notes](../PERFORMANCE.md) document the measurement limits.

## Before external access

The [production override](../infrastructure/compose.production.yaml) removes
the gateway and monitoring port mappings. Nginx binds to loopback only. It
requires a separately configured TLS terminator for remote use. A loopback
deployment alone does not provide TLS, service mTLS, account recovery, JWT
revocation, signup controls, managed secrets, retention or high availability.
The three services currently trust one internal RabbitMQ account. Split
publish and consume permissions, provision a protected secret source and
plan rotation before treating individual services as separate trust zones.
Back up and restore-test the databases and volumes. Measure full-load CPU,
memory, queue depth and disk growth within the target machine limits.

All scripts run locally. Keep the system on existing hardware if a confirmed
zero-cost target is unavailable. No script changes cloud accounts or provisions
compute.
