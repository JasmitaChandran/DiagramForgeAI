# Verification guide

## Draft validation regression checks

Run `mvn -f services/ai-orchestration-service/pom.xml verify -DwithDocker=true`
for mocked generation, malformed patches, citation checks, token limits,
Flyway, failed-job privacy and the outbox. Add `-DwithOllama=true` to
exercise the installed model on a notification system, a ShopSphere
request with a synthetic excerpt and an injected broken draft whose
endpoint correction uses real inference.

With the [local model stack](docs/generation.md) running, run the following
from `frontend/` to check the UI in Chrome. These tests create disposable
demo records on the target stack. The validation panel case intercepts
the job response. The ShopSphere case indexes the full example document,
submits the microservices request and checks the rendered proposal and
its asynchronous broker path without approving it.

```sh
PW_CHANNEL=chrome E2E_OLLAMA=true E2E_BASE_URL=http://127.0.0.1:5173 npm run test:e2e -- generation.spec.ts --workers=1
```

## Local results from 2026-12-18 and 2026-12-19

| Check | Result | Scope |
| --- | --- | --- |
| Maven reactor with Docker | 90 passed, one opt-in test skipped | JUnit 5, Mockito, Spring Boot Test and PostgreSQL 17.10 with pgvector in Testcontainers. Gateway 8, architecture 44, orchestration 26 and knowledge 12. All four services packaged independently. |
| Isolated Compose | 17 groups passed | Real HTTP, SSE, PostgreSQL permissions, RabbitMQ, Valkey, disabled inference and recovery from outages. All four processes supplied coverage. |
| Contract checks | Passed | Both OpenAPI documents validated. The stack checks representative HTTP payloads and nine emitted event types against versioned schemas. |
| Frontend | 16 Vitest tests passed including four documentation snapshots | TypeScript and Vite production build passed. Cases include graph handling, pagination, refused jobs and safe exports. |
| Opt-in local model | One JUnit test passed | Qwen generated a notification graph with asynchronous connections, email, SMS and push, classified requirements and recorded token usage. |
| Playwright | 18 of 18 passed in 3.1 minutes | Installed Chrome, one worker, production Nginx and gateway with local Qwen and MiniLM. |
| Telemetry | Passed | Six healthy Prometheus targets, two provisioned Grafana dashboards with 16 queries returning data after activity, matching trace and correlation IDs in gateway and architecture logs, and spans received by the collector. |
| Static checks | Passed | Python script compilation, actionlint, and Compose model, monitoring and production override validation. |

The [security review](SECURITY.md) covers trust boundaries and dependency findings.
The [performance report](PERFORMANCE.md) describes hardware and workload.
These results use synthetic data on a local ARM64 host. Hosted Actions,
the target cloud VM and a production backup upgrade remain unverified.

The full live-model browser suite and separate Qwen JUnit run above are
from December 18. On December 19 the updated request thread settings
passed the reactor and isolated integration suites, two live grounded
generation jobs on Linux ARM64, the main Vite and Vitest checks and the
independent static [portfolio browser journey](frontend/portfolio/portfolio.spec.ts).
Reproduce the latter with `npm run build:portfolio` and
`npm run test:portfolio` from `frontend/`. See the
[deployment rehearsal](OPERATIONS.md) and [observed stage times](docs/deployment/inference.json).
The coverage counts below are from the December 19 deterministic rerun.

## Repeat the deterministic checks

Use Java 21, Maven, Docker with Compose, the Node release in
[.nvmrc](frontend/.nvmrc), Python 3.10+ and OpenSSL. Run from the repository
root. A fresh checkout needs network access to dependency and image registries.
The initializer fills missing credentials and preserves existing values.

```sh
./scripts/init-env.py
python3 -m venv .cache/checks
.cache/checks/bin/pip install -r scripts/requirements-test.txt
.cache/checks/bin/python -m openapi_spec_validator contracts/*.json
mvn -B -ntp -Pquality clean verify -DwithDocker=true
./scripts/coverage.py
(cd frontend && npm ci --ignore-scripts && npm test && npm run build)
```

The gateway tests use Spring Boot Test's `ReactiveWebApplicationContextRunner`.
HTTP tests also boot applications on ephemeral ports. A trial with
`@SpringBootTest` hit a Spring 7 extension API incompatible with JUnit 5.
The context runner preserves the project's JUnit version. Ordinary Java tests
use deterministic model replies, controlled HTTP failures and known vectors.
The Compose suite disables inference and embeddings to exercise explicit
unavailable states.

### Run with real infrastructure and measure coverage

```sh
COVERAGE_AGENT="$HOME/.m2/repository/org/jacoco/org.jacoco.agent/0.8.16/org.jacoco.agent-0.8.16-runtime.jar" \
  .cache/checks/bin/python scripts/integration.py
mvn -B -ntp -Pquality jacoco:report
./scripts/coverage.py
./scripts/coverage.py --csv > docs/quality/coverage.csv
```

Adjust the agent path for a custom Maven repository. Start with a clean
reactor build and keep the same sources through the report. The suite
creates a unique Compose project, binds random loopback ports and removes
its own volumes on exit. Run separately from browser and benchmark suites
on small machines. It deliberately interrupts RabbitMQ and Valkey and
restarts the gateway. Without `COVERAGE_AGENT` it exercises the same checks
without instrumentation.

The agent writes into private temporary mounts with no TCP listener. After
successful teardown the script combines the four shutdown recordings with
their respective Maven sessions. It preserves each original Maven session in
`target/unit.exec`. Check Maven output for class mismatch warnings and inspect
`services/<module>/target/site/jacoco/index.html` for missed paths.

## JaCoCo 0.8.16

Maven alone, including Testcontainers, covered **4,051/5,916 lines (68.48%)**
and **1,984/3,384 branches (58.63%)**. The following combined report includes
the isolated Compose tests. Browser activity, k6 and live inference contribute
no hits. The [source-level counts](docs/quality/coverage.csv) include all
production packages, including HTTP, configuration and persistence code.
Shared platform sources are counted once in each artifact that compiles them.
Service and platform rows partition the overall result. Module rows give
another view of the same total. There is no coverage gate.

| Scope | Lines | Branches |
| --- | --- | --- |
| All artifacts | 5353/5916 (90.48%) | 2364/3384 (69.86%) |
| Platform copies | 510/580 (87.93%) | 137/239 (57.32%) |
| Service packages | 4843/5336 (90.76%) | 2227/3145 (70.81%) |
| ai-orchestration-service | 1333/1541 (86.50%) | 532/858 (62.00%) |
| api-gateway | 176/182 (96.70%) | 71/96 (73.96%) |
| architecture-service | 3050/3289 (92.73%) | 1465/1986 (73.77%) |
| knowledge-service | 794/904 (87.83%) | 296/444 (66.67%) |

The 80% line coverage aim was met across service packages. Specific examples
include dependency traversal (56/56 lines), patch compilation (227/241),
history (143/149), simulation (191/203), drift detection (235/288) and
retrieval (139/139). Branch coverage remains lower. Decision conflicts
(16/54 branches), generation worker paths (9/32) and evidence changes
(44/92) warrant more cases. Coverage alone cannot establish correctness.

## Behaviors under test

- **Graph and version integrity.** Validate invalid references, disconnected
  components, cycles, optional dependencies, metadata gaps, redundancy and
  cascades. Exercise two simultaneous writers, stale proposals, partial
  operations, broker rerouting, authentication extraction, three-way
  conflicts, immutable restores and current accepted ADRs.
- **Trust boundaries.** Test signature and claim checks, malformed paths,
  body limits, owner and project separation, redacted configuration, hostile
  YAML and archives, citation provenance, bounded repair, embedding order,
  schema violations, redirects and Resilience4j circuit opening.
- **Storage and delivery.** Apply Flyway through architecture V9, AI V5 and
  knowledge V6. Verify pgvector ranking, lexical fallback, model incompatibility,
  deletion and reindex behavior. Validate publisher confirms, inbox
  deduplication, rollback, poison events, durable dead letters, retained
  outbox rows, backoff and recovery. Race four submissions for two slots
  during a broker outage, assert exactly two persisted jobs and two refusals,
  then cancel both. Check cache isolation and fallback during cache loss,
  and gateway refusal when the limiter is down.

## Browser and model suites

Use a local test stack with disposable data. Browser scenarios create real
accounts, projects, versions and documents. Ordinary CI runs the following
against the lightweight stack. Model-dependent cases explicitly skip.

```sh
docker compose up --build -d --wait --wait-timeout 180
./scripts/smoke.py
./scripts/smoke.py http://127.0.0.1:5173
(cd frontend && npx playwright install chromium && \
  E2E_BASE_URL=http://127.0.0.1:5173 npm run test:e2e -- --workers=1)
```

For the complete journeys, follow the [local model setup](docs/generation.md)
to enable generation and embeddings. The direct Java test also needs a
reachable local Ollama daemon with Qwen installed. Use `OLLAMA_URL` for a
non-default loopback port. Set `PW_CHANNEL=chrome` to use installed Chrome.

```sh
mvn -B -ntp -f services/ai-orchestration-service/pom.xml \
  -DwithOllama=true -Dtest=RealModelTest test
(cd frontend && E2E_OLLAMA=true E2E_BASE_URL=http://127.0.0.1:5173 \
  npm run test:e2e -- --workers=1)
```

The [browser suite](frontend/e2e) exercises registration, project creation,
manual editing, mobile navigation, undo, import and stale drafts. It follows
generation through review and persistence, uploads a delivery policy,
compares grounded and ungrounded results, checks the original excerpt and
applies selected AI edits. It resolves a merge, compares versions, restores
history, supersedes an ADR, simulates failure, approves a drift proposal,
plays a workflow and downloads version-bound documentation. A regression
test holds a real commit in flight to check that an old success notice cannot
trigger early branch navigation. Keep screenshots and model output private.

## Inventory and operations

```sh
./scripts/inventory.py
./scripts/audit-maven.py
(cd frontend && npm audit)
```

Run the inventory after an online quality build and npm installation. It
reads the aggregate CycloneDX report, npm lockfile and image pins.
The [license CSV](docs/quality/licenses.csv) records declared metadata for
258 Maven and 146 npm packages. The [Java](docs/quality/maven.cdx.json)
and [npm](docs/quality/npm.cdx.json) SBOMs include dependency relationships.
The optional audit commands send dependency coordinates to OSV and the
npm registry. See [operations](docs/operations.md) for the optional metrics
sampler, dashboard checks and trace probe. [CI](.github/workflows/ci.yml)
publishes the deterministic coverage summary on public-repository runners.

To check independent packaging after generating the reports, run the
following from the repository root.

```sh
for service in services/*/pom.xml
do
  mvn -B -ntp -f "$service" -DskipTests package || exit 1
done
```
