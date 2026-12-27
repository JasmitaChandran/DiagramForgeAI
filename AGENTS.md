# DiagramForge AI working agreement

Read [requirements](PROJECT_REQUIREMENTS.md), [architecture](ARCHITECTURE.md),
[phase plan](IMPLEMENTATION_PLAN.md), [cost and licenses](COST_AND_LICENSES.md),
[decisions](docs/adr/) and [progress](PROGRESS.md) before making changes. These
files form the durable project brief. Follow the user's current scope. The
backend infrastructure phase extends the original probe-only demo. Do not implement the whole roadmap
or create placeholder business endpoints. Preserve previous work and describe
any migration or retirement of behavior.

## Product and stack

Build a zero-cost, interview-ready architecture intelligence and evolution platform.
The product backlog contains all twelve capabilities.

1. Generate an architecture from natural language.
2. Visualize and edit it with drag and drop.
3. Translate natural-language changes into reviewable edits.
4. Analyze change impact.
5. Ground generation in retrieved, attributable evidence.
6. Audit architecture health.
7. Simulate hypothetical failures without changing real systems.
8. Track immutable Git-inspired revisions, branches, diffs and restores.
9. Recall architectural decisions with their rationale and scope.
10. Detect drift between intended and observed architecture.
11. Visualize request flows step by step.
12. Generate technical documentation tied to a revision.

Retain Java 21, Maven, Spring Boot, Spring Cloud Gateway, Spring AI, Spring
Security, Spring Data JPA, Resilience4j and Flyway. Use PostgreSQL with pgvector,
RabbitMQ, Valkey, Ollama with `qwen3:4b-instruct` and `all-minilm:22m`, and Docker
Engine with Compose. Use React, TypeScript, Vite, Tailwind CSS, XYFlow / React
Flow, ELK.js, TanStack Query and Zustand. Use JUnit 5, Mockito, Testcontainers,
Vitest, Playwright, Prometheus, Grafana OSS, OpenTelemetry and GitHub Actions.
Introduce runtime integrations only when their phase calls for them.

## Boundaries that must hold

- Keep the root Maven reactor and four standalone service modules, each with a
  main class, own artifact, configuration, tests and Dockerfile. The parent
  manages builds and dependency versions. No cross-service Java imports,
  shared domain runtime, JPA entities, direct table access or shared write path.
- `api-gateway` owns HTTP routing and edge policy. Keep it reactive and stateless.
  Deny routes by default. Never add business logic or model prompts to the edge.
- `architecture-service` owns accounts, password hashes, signing keys, projects
  and authorization checks. It exclusively owns graphs, changes, revisions, audits,
  simulation inputs, drift comparisons and canonical ADRs. It decides whether
  a proposed mutation is authorized and valid.
- `ai-orchestration-service` owns job state, progress and results in `ai_db`.
  It coordinates local generation, structured proposals
  and retrieval calls. It cannot commit a graph or operate another database.
- `knowledge-service` owns ingestion, chunk provenance, embeddings, pgvector
  queries and rebuildable evidence indexes. It reads other domains via approved
  APIs or events. It cannot edit an ADR or architecture.
- The browser calls only the gateway. Separate server state in TanStack Query
  from ephemeral view state in Zustand. Keep layout coordinates independent of
  graph semantics. Never expose secrets through Vite variables.
  Keep the [workspace](docs/workspace.md) honest about unavailable features.
  Use real owner-scoped data for signed-in views. Local templates are for
  preview or explicit import. Preserve access to the diagnostic service map.
- Keep `architecture_db`, `ai_db` and `knowledge_db` isolated in the single
  cluster. Only knowledge uses pgvector. Verify JWTs downstream and delegate
  ownership checks over REST. Keep technical sources in `infrastructure/java`
  independent of service implementations. Preserve mandatory publisher confirms,
  local transaction boundaries, duplicate handling and bounded retries. Update
  the versioned event schema and isolated Compose suite with contract changes.
- Preserve the [graph API](docs/graph-api.md) and [revision model](docs/adr/0006-structured-graph-revisions.md).
  Use stable UUIDs, validate whole candidate graphs and protect every edit with
  its revision. Keep compact projections and events transactional. Treat
  disconnected components as warnings. Keep generation outside architecture.
- Keep HTTP contracts in `contracts/`. Version breaking API or event changes.
  Use DTOs, Jakarta validation on request boundaries and consistent RFC 9457
  errors. Use constructor injection, immutable records where practical, explicit
  timeouts, bounded concurrency and idempotent consumers. Own Flyway migrations
  per service. Do not edit migrations that may already have run.
- Treat prompts, documents, retrieved text and every model output as untrusted.
  Enforce project access before retrieval. Validate size, JSON schema, allowed
  operations, references, policy and base revision. Reject invalid results.
  Show the proposed diff and require explicit acceptance before applying edits.
  Escape content in the UI. Never execute generated code, SQL or instructions.

## Cost and engineering discipline

- Use self-hosted open-source software and stable pinned versions. Check release
  compatibility, licenses, Linux ARM64 manifests and memory use on upgrades.
  Prefer the smallest dependency set. Keep npm's lockfile and image digests in
  sync. Use no secrets in source, logs, fixtures, screenshots or images.
- No paid APIs (including OpenAI or Claude), vector databases, commercial UI
  kits, paid diagram or identity products, subscriptions, trial credits, paid
  hosting or paid runner minutes. Never provision billable resources, upgrade a
  cloud account or assume capacity. Target an optional Oracle Always Free ARM64
  VM with 2 OCPUs and 12 GB RAM. Keep local operation fully supported.
- Keep `services/`, `frontend/`, `infrastructure/`, `contracts/`, `docs/`,
  `demo-data/`, `scripts/` and `.github/workflows/`. Add decisions to `docs/adr/`.
  Preserve every required root document, `.env.example` and `.gitignore`.
- After every phase, run the relevant tests and builds in [README](README.md).
  Include Docker-backed database checks, independent packaging, contract and
  browser checks where applicable. Verify failure paths. Update `PROGRESS.md`
  with commands, real results, outstanding risks and the next phase. Explicitly
  distinguish simulated inputs, tested behavior and planned work. Never claim a
  skipped check, model call, deployment or fake implementation worked.
