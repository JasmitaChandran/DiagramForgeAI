# Architecture

The browser connects to Nginx, which proxies only `/api/` to Spring Cloud
Gateway. Four separate Java 21 processes communicate by HTTP and RabbitMQ.
A service can be packaged without building or installing any sibling. Docker
DNS resolves the configured service names on the private network.

```mermaid
flowchart LR
  UI[React or API client] --> N[Nginx]
  N --> G[Gateway]
  G --> V[(Valkey rate limits)]
  A --> AC[(Ephemeral Valkey reports)]
  G --> A[Architecture]
  G --> I[AI orchestration]
  G --> K[Knowledge]
  I -->|verify project and read saved head| A
  A -->|read authorized change job| I
  I -->|authorized excerpt lookup| K
  K -->|verify project| A
  A <--> R[RabbitMQ]
  I <--> R
  K <--> R
  subgraph P[One PostgreSQL process]
    DA[(architecture_db)]
    DI[(ai_db)]
    DK[(knowledge_db + vector)]
  end
  A --> DA
  I --> DI
  K --> DK
  I -. optional local drafts .-> O[Ollama]
  K -. optional MiniLM vectors .-> O
```

## Authority and runtime boundaries

| Process | Default port | Decisions and storage |
| --- | --- | --- |
| `api-gateway` | 8080 | WebFlux edge policy, JWT verification, rate windows, CORS, body limits and exact route allowlist. No SQL credentials. |
| `architecture-service` | 8081 | Account registration and login, sole token signer, project ownership, structured graphs, reviewed patches, deterministic impact, immutable versions and analysis worker. Only `architecture_app` can use `architecture_db` among application roles. |
| `ai-orchestration-service` | 8082 | Job submission, state transitions, replayable progress and Spring AI proposals and local model controls. `ai_app` owns `ai_db`. No graph writes. |
| `knowledge-service` | 8083 | Versioned uploads, bounded extraction, MiniLM, pgvector and text search. `knowledge_app` owns `knowledge_db`. No graph or job writes. |
| `frontend` | 8080 inside Docker | React graph editor, project dashboard, document and revision views, service diagnostics and Nginx reverse proxy. |

The parent POM pins dependencies and build plugins. Maven compiles the selected
[technical sources](infrastructure/java/) directly into each independent
artifact. Common code contains policy, HTTP handling and transport mechanics.
Service-specific DTOs, migrations, stores and workers stay inside their modules.
No shared application JAR, cross-service imports, shared JPA entities or SQL
joins between services exist. The servlet services use parameterized JdbcClient
queries for ownership predicates and transactional state transitions. Flyway
owns DDL. The two existing JPA configurations retain schema validation.

## Browser workspace

The [React application](docs/workspace.md) uses hash navigation so direct
links need no server rewrite. TanStack Query manages authenticated requests,
paginated lists, revision pages and job results. Zustand holds session,
preference and notification state. The editor maintains a working copy
separate from the last server version, with bounded in-memory undo and redo.
XYFlow renders nodes and edges. ELK runs in a worker for automatic layout.
The Activity panel uses a bearer-authenticated fetch stream and the server's
event cursor. The analysis view fetches the durable result. Job IDs stay in
the current tab and are keyed by saved version. Document summaries come
from a project-authorized knowledge-service endpoint and omit document text.

Comparison displays a server-computed semantic diff with two saved diagrams.
The browser renders Markdown from the saved graph.
The landing preview uses local templates. Demo access imports a template
through authenticated APIs. The browser does not issue model requests.

## Structured graph storage

Architecture is the sole writer. [ADR 0006](docs/adr/0006-structured-graph-revisions.md)
records the storage choice. A branch points to one immutable version. Each
version has author, parent, name, description and a structured JSONB graph.
Java records model nodes, edges, groups, deployment and availability, canvas
layout, decisions, proposals and evidence links. Validation issues are
derived from graph content. A signed owner can search active main heads
within one project and retrieve prior versions by ID.

The [graph API](docs/graph-api.md) uses a project counter for project edits and
a separate branch counter for graph edits. A conditional SQL update protects
the branch from concurrent saves. A successful commit includes the structured
version, a legacy projection with UUID strings and an ArchitectureVersionCreated
outbox entry. The existing analysis job consumes the projection. Deletion is
logical and every read, including the earlier snapshot path, checks visibility.
Evidence links are opaque and confer no knowledge-service access.

## History and decision memory

[ADR 0011](docs/adr/0011-history-and-decision-memory.md) extends this storage
model. Branch heads have separate counters. Commit headers include author,
name, notes, message, time, first parent, optional merge parent and restore
source. A database trigger rejects version updates and deletes. Java computes
UUID-keyed field changes, resolves the common ancestor and validates merge
candidates. Finalization locks both branch rows and verifies their expected
heads. The [history guide](docs/history.md) describes limits and recovery.

Decision identity is stable inside immutable graphs. Main graph commits
produce ArchitectureDecisionChanged events for admitted, revised and
withdrawn constraints. Knowledge stores a project, owner and architecture
scoped full-text projection with monotonically increasing revision markers.
The AI service uses search hits to rank authorized current decisions.
The architecture service checks conflicts against the saved graph, requires
explicit acknowledgement and commits replacements with the patch.

## Configuration drift and request flows

[ADR 0012](docs/adr/0012-configuration-drift-and-request-flows.md) keeps
parsing, comparison and workflow validation in architecture-service.
Drift reads typed facts from bounded, owner-supplied text and uses an
immutable intended version. Browser analysis inputs are transient. Only
selected findings and the resulting candidate are persisted on proposal
creation. Approval uses the normal optimistic graph commit and outbox.
Workflow definitions pin a version, and playback can invoke the existing
simulation without changing architecture state. Mermaid derives from the
same validated interactions shown in the browser.

## Version-bound documentation

[ADR 0013](docs/adr/0013-version-bound-documentation.md) keeps requirements in
graph versions and uses the existing owned APIs for the document's context.
The browser renders all formats from deterministic templates. Architecture
records export metadata and AI orchestration runs an optional commentary job
against one validated component from an immutable snapshot.

## Authentication and authorization

Architecture hashes passwords with Spring Security PBKDF2-HMAC-SHA256, a
16-byte random salt and 600,000 iterations. Login uses the same mismatch
response for unknown users and wrong passwords. The signing process reads the
RSA private key. All four services verify RS256 against a pinned public key,
check the issuer `urn:diagramforge:architecture`, audience `diagramforge-api`,
canonical UUID subject, validity window and required expiry. Default lifetime
is 900 seconds. Bearer tokens are stateless. There are no session cookies,
refresh tokens or immediate revocation endpoint.

The caller cannot supply an owner in a request DTO. Architecture queries by
project ID and signed subject. AI and knowledge pass the caller's bearer token
and correlation ID to the architecture GET endpoint. Only an HTTP 200 with the
expected project ID authorizes the operation. Each then queries its own records
using project ID, owner ID and resource ID. A missing or foreign resource
returns 404. Verification failures fail closed. The worker rechecks the
snapshot's project and owner before analysis. Only private services receive
message-broker credentials. No user JWT, password, raw prompt or document body
is placed on RabbitMQ.

## Request path and failure containment

- The gateway accepts GET probes and register/login POSTs publicly. It verifies
  bearer credentials for explicit project routes and denies unlisted paths.
  It strips cookies and untrusted identity headers. It bounds declared and
  chunked request bodies at 131,072 bytes by default. HTTP failures use
  `application/problem+json` with a safe correlation ID.
- Valkey executes one atomic counter-and-expiry script per allowed API call.
  Fixed windows begin on first use and expire after 60 seconds. Login and
  registration share 20 requests per peer address. Other routes allow 120 per
  subject or anonymous peer. An active limit returns 429 with `Retry-After`.
  Loss of the limiter returns 503. Health probes bypass this dependency.
- The edge uses a 1-second connection timeout, 4-second ordinary response
  timeout, per-route Resilience4j breakers and a 5-second time limit. A
  connection failure returns a sanitized 503. Upstream HTTP errors pass through.
  The ownership client uses a separate eight-permit bulkhead, circuit breaker,
  400 ms connect and 900 ms read limits. Only transient GET failures receive
  a second attempt with a 75 ms delay. Writes have no HTTP retry.
- Safe `X-Correlation-ID` values are preserved through HTTP, outbox and event
  consumers. Invalid or absent IDs are regenerated. Micrometer and OpenTelemetry
  instrument HTTP and AMQP. The outbox defers publishing to a scheduled task,
  so correlation ID links the separate tracing spans across that boundary.

## Example job lifecycle

```mermaid
sequenceDiagram
  participant C as Client via gateway
  participant I as AI service
  participant A as Architecture
  participant B as RabbitMQ
  C->>I: Submit ANALYSIS and version ID
  I->>A: GET project with caller JWT
  A-->>I: Owned project
  I->>I: Commit QUEUED job and request outbox row
  I-->>C: 202 with job ID
  I->>B: Publish ArchitectureAnalysisRequested
  B-->>I: Publisher confirmation
  I->>I: Record RUNNING
  B->>A: Deliver request
  A->>A: Check version, calculate counts, commit inbox and result outbox
  A->>B: Publish ArchitectureAnalysisCompleted
  B->>I: Deliver result
  I->>I: Commit inbox and SUCCEEDED result
  C->>I: GET job events with Last-Event-ID
  I-->>C: Replay persisted progress as SSE
```

`RUNNING` means dispatched to the broker. A fast completion can arrive before
the publishing transaction commits, so the handler records that transition
before the final state. Conditional updates prevent overwriting terminal
results. Publication exhaustion can go directly from `QUEUED` to `FAILED`.
A sweeper fails jobs older than five minutes. A database trigger records every
state change in the same transaction. Streams poll the history at 500 ms,
send keep-alives, and end at a terminal state, token expiration or 25 seconds.
The service allows 16 concurrent streams per instance. Clients can reconnect
with `Last-Event-ID`. Use a fetch-based SSE client capable of attaching the
bearer header. Nginx buffering and the ordinary gateway stream timeout are
disabled for this path.

Analysis computes node count, edge count and isolated nodes from an immutable
snapshot. [Local generation](docs/generation.md) captures up to five
authorized hybrid search excerpts within 1,100 UTF-16 units before job submission. The RabbitMQ request
consumer commits READY. A scheduled Java worker claims it atomically, marks
real phases, verifies local model availability and invokes Spring AI with
Ollama JSON schemas. A bounded single-thread executor limits concurrent
calls. Each stage permits one corrective retry and defaults to a 90-second
call limit. Cancelling changes the state to CANCELLED, terminates SSE and
prevents late writes. Terminal transitions clear the transient prompt and
context columns. Failed validation retains only safe rule diagnostics for
the owner alongside the existing failure code. The v1 failure event still
carries only the job identifier and code. Broken graph endpoints can use
the single retry for a constrained endpoint patch. All repairs pass through
the full schema and graph checks. Successful results retain extracted clauses, evidence
excerpts, generated data and token/latency metadata in ai_db. The outbox
carries a v1 compact graph projection. The browser renders the additions,
then imports a new architecture only after explicit approval. See
[ADR 0007](docs/adr/0007-generation-proposals.md).

## Evidence retrieval

[ADR 0008](docs/adr/0008-project-evidence.md) describes immutable uploads,
repeatable extraction and hybrid search. The knowledge service stores
originals, SHA-256 hashes, extracted sections and versioned 384-dimensional
vectors in its own database. The RabbitMQ consumer records a pending attempt.
The worker extracts in a separate JVM and computes embeddings outside a
database transaction. A guarded write publishes the complete index and event
together. Every search checks project ownership before querying both indexes.
Only the returned keys can become model citations. A proposed messaging
change targets the saved head and can queue a short review on the same
inference worker. Only the standard revision-checked graph API writes it.
See the [knowledge guide](docs/knowledge.md) for trust limits and retention.

## Scoped changes and impact

[ADR 0009](docs/adr/0009-reviewed-patches.md) separates AI intent selection
from graph editing. AI orchestration reads a saved head with the caller's
token and builds a bounded list of possible edits. The local model chooses a
candidate and explains benefits, risks and assumptions. A v3 job keeps the
selected target, evidence and version constraints. Neither the model nor the
browser supplies graph mutation bodies to the approval route.

Architecture-service uses a bounded HTTP GET to load the authorized result
before opening a transaction. The V6 migration adds
`architecture.change_proposals`. Opening a review persists the compiled
operations with stable UUIDs. A selection is replayed against the exact base.
The [review page](docs/changes.md) shows deterministic changes and forward
and reverse reachability for each version. Acceptance locks the pending record,
rechecks ownership, head and revision, replays and validates the selected
operations and calls the ordinary graph append path. Proposal resolution, new
version, projection, branch advance and version notification commit together.
The same service handles preview, rejection and approval without further
inference. The previous evidence-only review remains available.

## Health auditing and simulation

[ADR 0010](docs/adr/0010-deterministic-assessments.md) describes two synchronous,
read-only requests to architecture-service. Each loads an immutable version via
the existing owner and project predicates. A comparison loads both versions of
the same architecture and applies one scenario. The Java engine uses directed
adjacency, strongly connected components and bounded failure propagation.
No dependency endpoint is contacted. Optional metadata is part of existing
graph JSONB, so no migration or historical rewrite is necessary.

The [assessment guide](docs/assessment.md) defines scoring, coverage,
rule thresholds, propagation and uncertainty. AI orchestration can request
the same calculation through authenticated REST and queue an explanation of
one selected observation. A v4 prompt takes bounded deterministic text.
The report requires no AI result. The earlier RabbitMQ analysis projection
and editor draft validation remain separate.

## Delivery guarantees

See [event contracts](contracts/events/README.md) for queue bindings and failure
semantics. Each writer persists business changes and a local outbox row in
one database transaction. Publisher confirmations, mandatory returns,
transactional inbox deduplication and post-commit acknowledgments give
at-least-once delivery with idempotent database effects. A process crash during generation can leave a claimed job waiting for expiry. The protocol does not promise
exactly-once external calls.

## Operational controls

[ADR 0014](docs/adr/0014-quality-controls.md) defines generation admission
and the revision-scoped report cache. The two Valkey processes have independent
networks, credentials, persistence and eviction policies. Ownership stays
in PostgreSQL. The generation limit counts queued and running work across
replicas in the AI database. A full queue returns 429 before any job or outbox
insert. All generation variants share this path.

Compose enables structured JSON console logs. The gateway obtains the server
span from the request observation when writing a response. Servlet services
include the correlation ID in the logging context. Prometheus, the OTLP
collector, Grafana and a read-only Docker metrics endpoint run only under
the observability profile. [Operational instructions](docs/operations.md)
describe the separate host stats sampler and the limits of trace retention.

## Deployment limits

The secured default uses the Spring `platform` profile and includes PostgreSQL.
The earlier per-JAR probe mode remains available for standalone development.
A single cluster, broker, limiter and signing instance share a failure domain
on a small host. Review [operations](docs/operations.md) and
[costs](COST_AND_LICENSES.md) before considering a deployment.

## Private deployment and static delivery

[ADR 0015](docs/adr/0015-private-deployment.md) keeps the four service
boundaries intact. The cloud overlay publishes Nginx on IPv4 loopback.
SSH forwarding is sufficient. An operator with a free hostname may deploy
a separate host TLS listener restricted to trusted clients. Optional
telemetry also stays on loopback. The model service has private Docker
DNS and outbound access to download approved weights. Neither operator
commands nor workflows contain OCI credentials or provision capacity.

Cloud releases package native application images. Immutable source tags
supply infrastructure configuration, and the private host supplies all
credentials. The operator stores PostgreSQL, RabbitMQ and limiter volumes
as one cold backup. A restore selects a new set of volumes only after
route health checks. [Operations](OPERATIONS.md) describes retention,
recovery constraints and how to read the measured envelope.

The Pages entry point reuses the graph editor, loads a fixed allowlist of
repository examples at build time and disables browser connections.
It ignores authenticated session storage. Its editable draft is separate
from the recorded RAG, graph patches and saved simulation data.
