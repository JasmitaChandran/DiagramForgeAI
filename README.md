# DiagramForge AI

DiagramForge AI is a self-hosted architecture intelligence and evolution project.
The API supports private projects, structured architecture graphs, versioned
edits, analysis jobs with live progress and versioned evidence uploads.
New to the workspace? Follow the [six-step walkthrough](docs/workspace.md#guided-workspace)
or choose **All tools** to open the full sidebar.
See [graph operations](docs/graph-api.md) and [a sample graph](demo-data/orders.json).
Use the [workspace guide](docs/workspace.md) for canvas tools, keyboard shortcuts,
version comparison, graph health, document indexing and Markdown export.
[Generate with AI](docs/generation.md) uses local Spring AI and Ollama for
new graph proposals. Review the [notification system result](demo-data/notification-proposal.json)
and [saved graph](docs/images/generated-workspace.png).
The [knowledge base](docs/knowledge.md) retrieves project evidence with
MiniLM, pgvector and PostgreSQL full-text search. Generation searches project evidence
by default and produces a single draft. [Requirements compliance](docs/knowledge.md#requirements-compliance)
checks that draft or a saved architecture and offers reviewable fixes.

[Version history and decision records](docs/history.md) let you branch a
snapshot, resolve competing edits, compare [two saved diagrams](docs/images/compare.png)
and restore an earlier design. Inspect a [commit timeline](docs/images/timeline.png)
or see the [RabbitMQ to Kafka conflict](docs/images/decision-conflict.png).
Accepted main decisions are indexed asynchronously and rechecked before approval.

[Modify with AI](docs/changes.md) proposes a focused patch to a saved graph.
Compare the [two diagrams](docs/images/change-review.png), inspect dependency
paths and choose compatible edits. Approval creates one immutable child
version. See a [real Redis cache proposal](demo-data/change-review.json).
The six supported edits are listed in the guide.

[Architecture drift and request flows](docs/exploration.md) compare uploaded
configuration with intended versions and replay proposed business interactions.
Review a drift proposal before saving it, or export a sequence diagram with
branch and failure paths. Both features work without inference.

The [documentation studio](docs/documentation.md) assembles a selected
snapshot with requirements, evidence, ADRs, workflows, assessments and
version history. It supports eight formats, browser PDF printing, export
history and JSON re-import.

The [health auditor and failure simulator](docs/assessment.md) run in Java
on saved versions. Review 15 rules, adjust their weights and inspect score
coverage in the [health report](docs/images/audit.png). Try seven scenarios
and [compare the same failure across versions](docs/images/simulation.png).
Both tools work with inference disabled. Optional local AI can explain one
finding. [Sample responses](demo-data/assessment.json) include two real explanations.

![DiagramForge AI graph editor with its component library and inspector](docs/images/workspace.png)

## Private deployment and static portfolio

[Deployment](DEPLOYMENT.md) describes the five configurations, the Oracle
Always Free eligibility checks and a separate browser-only GitHub Pages demo.
[Operations](OPERATIONS.md) includes the ARM64 rehearsal, resource budget,
optional monitoring, backups and rollback. Cloud access defaults to SSH
forwarding. Cloud provisioning and public publishing have not been performed.

The standalone editor is built with `npm run build:portfolio` in
`frontend/`. It uses real exported graphs and labels the AI, comparison
and outage examples as recorded. It does not call an API. To preview it
locally after `npm ci --ignore-scripts`, use the following from `frontend/`.

```sh
npm run build:portfolio
npm run preview -- --outDir portfolio-dist --base /showcase/ --host 127.0.0.1 --port 4182
```

## Engineering quality

The [verification guide](TESTING.md) covers deterministic CI, separate local
model tests, coverage and inventory generation. See [the security review](SECURITY.md)
for trust boundaries and remaining risks, and [the performance report](PERFORMANCE.md)
for observed k6 measurements and monitoring. The [license inventory](docs/quality/licenses.csv)
and [Maven](docs/quality/maven.cdx.json) and [npm](docs/quality/npm.cdx.json)
CycloneDX files track third-party versions.

Existing checkouts should rerun `./scripts/init-env.py` to add the independent
audit-cache credential. It preserves existing keys and passwords. Start with
the regular build command below to apply the additive performance indexes.

## Run locally

Use Docker Engine with BuildKit, a recent Compose plugin supporting `!reset`,
Python 3.10+ and OpenSSL 3. No cloud, managed identity provider, model or paid
API is needed. From the repository root, run the following.

```sh
./scripts/init-env.py
docker compose up --build -d --wait --wait-timeout 180
./scripts/smoke.py
./scripts/smoke.py http://127.0.0.1:5173
```

Open [DiagramForge AI](http://127.0.0.1:5173) and choose **Walk me through it**
to follow a request through the example diagram. **Try demo** creates a
separate temporary login with a real project. Choose **Register** to
register a reusable account and [build a workflow in five steps](docs/workspace.md#first-diagram-in-five-steps).
For diagnostics, open
[the service map](http://127.0.0.1:5173/#/platform) or
[the gateway status route](http://127.0.0.1:8080/api/v1/gateway/status).
Expect nine long-running containers and a successful, exited `db-init` job.
Use `docker compose ps -a` and `docker compose logs --tail=80 api-gateway`
for troubleshooting. After replacing individual service containers, check
`./scripts/smoke.py http://127.0.0.1:5173` before starting a demo. If the
containers are healthy but the gateway keeps returning 503 after replacement,
restart the local gateway with `docker compose restart api-gateway` and repeat
the smoke check. Stop with `docker compose down`. Named volumes survive.

**Upgrading the earlier demo** — keep its `.env` and volumes. The initialization
script fills missing secrets without rotating existing values. Stop the old
application containers and back up valuable data before upgrading. Bootstrap
renames `architecture` and `knowledge` in place, creates `ai_db` and retains
Flyway histories. A name conflict stops bootstrap. See the
[operations guide](docs/operations.md) for details.

## Structured graph walkthrough

Run the following from the repository root after starting the stack.

```sh
./scripts/demo.py --graph
```

This creates a synthetic account and project, imports a two-node graph, verifies
the export, removes the JDBC edge and checks for a disconnection warning.
A stale save receives HTTP 409. The job API then analyzes the new version.
The [graph API guide](docs/graph-api.md) covers revisions, grouping, bulk edits,
history, limits and validation. Existing volumes receive Flyway migration V5 on
startup. Legacy project snapshots retain their original IDs and format.

## Original interview walkthrough

The [OpenAPI contract](contracts/openapi.json) describes payloads, status
codes and bearer authentication. The following small demo uses only Python's
standard library. It creates a synthetic local account, project, version and
job. It prints progress and the result without printing credentials.

```sh
./scripts/demo.py
```

1. Inspect the saved graph. Its three components have one edge. The analysis
   should identify `orphan` as isolated.
2. Explain the trust boundary. The AI service checks project access over REST.
   RabbitMQ carries the request to the architecture worker. The worker rechecks
   snapshot ownership and returns an event. The job API streams durable progress.
3. On a local demo stack, stop `ai-orchestration-service` with Docker Compose
   and refresh the map. The gateway should return 503 for that route while the
   other paths respond. Start the service again and refresh.
4. Run the isolated integration suite below to see duplicate handling, denied
   cross-user access, broker recovery and rate limiting without interrupting
   the demo.

| Route under `/api/v1` | Method | Owner |
| --- | --- | --- |
| `/auth/register`, `/auth/login` | POST | Architecture issues signed, expiring JWTs |
| `/projects`, `/projects/{project}` | POST, GET, PUT, DELETE | Architecture checks the signed owner and revisions |
| `/projects/{project}/architectures` and child paths | POST, GET, PUT, DELETE | Graphs, search, nodes, directed edges, groups, layout, import, export and history |
| `/projects/{project}/versions`, `…/versions/{id}` | POST, GET | Architecture validates and retains immutable graph snapshots |
| `/projects/{project}/jobs`, `…/jobs/{id}` | POST, GET, DELETE | Submit and read jobs, cancel generation |
| `/projects/{project}/jobs/{id}/events` | GET | Authenticated SSE with `Last-Event-ID` replay |
| `/projects/{project}/documents`, `…/documents/{id}` | POST, GET, DELETE | Submit text, list, inspect or delete a version |
| `…/documents/upload`, `…/documents/{id}/reindex` | POST | Multipart upload and asynchronous indexing |
| `…/documents/search`, `…/documents/{id}/chunks/{chunk}` | POST, GET | Filtered retrieval and source lookup |
| `…/jobs/ground` | POST | Review delivery changes against a saved revision |

All project routes require `Authorization: Bearer <accessToken>`. Do not put
tokens in URLs. Status probes remain at `/api/v1/{gateway|architecture|ai|knowledge}/status`.
See [operations endpoints](contracts/operations.json) and
[the event schema](contracts/events/v1.schema.json).

## Profiles and exposure

- The default starts the gateway, three domain services, Nginx, one PostgreSQL
  instance, RabbitMQ and Valkey. Only Nginx and the gateway publish loopback ports.
- Use `TRACE_EXPORT=true TRACE_SAMPLE=1.0 docker compose --profile observability up -d --wait`
  for [Prometheus](http://127.0.0.1:9090/targets), [Grafana OSS](http://127.0.0.1:3000)
  and the trace collector. Stop with `docker compose --profile observability down`.
- Follow [the generation guide](docs/generation.md) to use host Ollama or
  the `models` profile with Qwen and optional Gemma fallback. There is no automatic weight download.
  Generation jobs report `MODEL_DISABLED` unless explicitly enabled. The base stack uses
  full-text search. Enable `EMBEDDINGS_ENABLED=true` with local `all-minilm:22m`
  for hybrid retrieval. Reindex any previously lexical-only uploads.
- Use `docker compose -f compose.yaml -f infrastructure/compose.production.yaml up -d --wait`
  for the restricted port layout. Only Nginx publishes a port, on loopback
  for a host TLS proxy. Review [production gaps](docs/operations.md) before
  external access. Nothing provisions cloud resources.

## Build and test

Use JDK 21, Maven 3.9.x and the Node version in [frontend/.nvmrc](frontend/.nvmrc).
Run the secret initializer first for Compose tests. There is no dependency
between service JARs.

```sh
mvn -B -ntp clean verify                       # no Docker, database tests skipped
mvn -B -ntp clean verify -DwithDocker=true     # includes Testcontainers
mvn -f services/architecture-service/pom.xml package
docker build -f services/architecture-service/Dockerfile -t diagramforge/architecture:local .

python3 -m venv .cache/checks
.cache/checks/bin/pip install -r scripts/requirements-test.txt
.cache/checks/bin/python -m openapi_spec_validator contracts/*.json
.cache/checks/bin/python scripts/integration.py

cd frontend
npm ci --ignore-scripts
npm test
npm run build
npx playwright install chromium
E2E_BASE_URL=http://127.0.0.1:5173 npm run test:e2e
```

For the model-enabled workflow, follow [the local runtime setup](docs/generation.md#local-runtime).
Run `node scripts/evaluate-rag.mjs` and `node scripts/evaluate-changes.mjs`
from the root. Set `E2E_OLLAMA=true` on the Playwright command to include
real generation, retrieval, selective approval, rejection and the side-by-side
comparison. These checks write synthetic data locally. Run them sequentially
on a constrained machine.

The integration suite starts a **separate randomly named project**, assigns
ephemeral ports and uses disposable databases and credentials. It stops its
own services during fault checks and removes only its own volumes on exit.
The browser tests need a running stack. Set `PW_CHANNEL=chrome` for installed
Chrome. These tests register synthetic users and store projects and sample
documents on their target. Use only a local development or disposable stack.
Without `E2E_BASE_URL` Playwright starts a Vite preview on port 4173.
For development, run `npm run dev -- --port 5174` inside `frontend/`.
To allow writes from these additional local origins, start the gateway from
the repository root with the command below. Running `docker compose up -d
api-gateway` without the override restores the configured origins.

```sh
CORS_ORIGINS=http://127.0.0.1:5173,http://localhost:5173,http://127.0.0.1:5174,http://127.0.0.1:4173 docker compose up -d --wait api-gateway
```

Without Docker, run `mvn -f services/<module>/pom.xml spring-boot:run` for
each service in a separate terminal and start Vite. This standalone mode
serves the earlier read-only probes. All authenticated business routes and
message delivery require the `platform` Spring profile used by Compose.

## Project guide

[Architecture](ARCHITECTURE.md) · [Operations](docs/operations.md) ·
[Decision records](docs/adr/) · [Progress and limitations](PROGRESS.md) ·
[Requirements](PROJECT_REQUIREMENTS.md) · [Phase plan](IMPLEMENTATION_PLAN.md) ·
[Cost and licenses](COST_AND_LICENSES.md) · [Working agreement](AGENTS.md) ·
[CI](.github/workflows/ci.yml)
