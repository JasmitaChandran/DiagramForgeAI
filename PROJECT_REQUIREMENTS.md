# Product requirements

DiagramForge AI helps a developer explain how a system works, evaluate a
proposed change and preserve why the team made it. An architecture is a
versioned graph with supporting evidence, decisions and visual layout. A saved
revision must be understandable without rerunning the original model.

## Delivery boundary

Phase 1 covers repository setup, documentation, contracts, deployable service
skeletons, a read-only platform map, opt-in dependencies, test harnesses and CI.
The backend increment adds self-hosted authentication, project ownership,
three logical databases, controlled gateway traffic, resilient messaging and
job progress. A narrow snapshot, analysis and lexical indexing path exercises
those capabilities. Phase 2A adds architecture CRUD, graph and canvas storage,
optimistic revisions, typed element edits, groups, validation, search and
portable JSON. [Graph API rules](docs/graph-api.md) define the current bounds.
Phase 2B exposes these operations in the [browser workspace](docs/workspace.md).
[Local generation](docs/generation.md) adds F01 with explicit approval and
[project-scoped hybrid retrieval](docs/knowledge.md) adds F05, including
versioned document evidence, citation inspection and a measured comparison.
[Scoped changes and impact](docs/changes.md) deliver F03 and F04 for the six
supported requests. Approval must validate the selected operations, detect
stale versions and atomically record the decision, version and outbox entry.
[Health auditing and simulation](docs/assessment.md) add F06 and F07. The
score is a transparent, adjustable heuristic. Report coverage and uncertainty,
preserve graph history and compare a single scenario across saved versions.
Only optional explanations of those findings may invoke an LLM.
[History and ADR memory](docs/history.md) deliver F08 and F09. Validate both
branch tips before a merge, retain immutable parents and preserve element IDs
when comparing versions. Bind decisions to snapshots and index only accepted
main decisions. A conflicting AI change requires explicit human review. [Exploration](docs/exploration.md) delivers
F10 and F11 through safe configuration import, classified drift, reviewed
changes and saved request flows with failure overlays.
The separate status map describes DiagramForge itself. The following
product acceptance criteria track the full roadmap. [Progress](PROGRESS.md) is
the delivery record.

| ID | Capability | Acceptance example |
| --- | --- | --- |
| F01 | Natural-language generation | A description yields a typed graph proposal with stable node identities, edges, assumptions and validation feedback. |
| F02 | Interactive editing | A developer can add, connect, drag, rename and delete components, then reload a saved layout. Invalid edges are rejected. |
| F03 | Natural-language changes | “Add a cache before the catalog” yields a scoped patch and preview. Rejection leaves the current revision unchanged. |
| F04 | Impact analysis | A changed dependency identifies affected callers and paths with a reason for each impact. Cycles terminate. |
| F05 | Evidence-backed generation | Retrieved sources include document revision and chunk references. Unsupported claims are marked. No results leave an explicit evidence gap. |
| F06 | Health auditing | Deterministic checks report severity, rationale, affected components and possible remediation for a given revision. |
| F07 | What-if simulation | Disabling a node in a copy shows affected paths and known fallbacks while the source revision and running systems stay unchanged. |
| F08 | Git-inspired history | A developer can commit, branch, compare and restore. Restores append a new revision. Concurrent saves surface conflicts. |
| F09 | ADR memory | Decisions preserve status, context, alternatives, trade-offs and supersession. A conflicting proposal links the applicable ADR. |
| F10 | Drift detection | Compare an imported observation to a chosen intended revision and report additions, removals, changed links and uncertain matches. |
| F11 | Request-flow visualization | Selecting an entry point and route allows stepping through calls and highlighting failures and alternative paths. |
| F12 | Documentation | Preview and export selected sections for a saved revision with requirements, graph facts, decisions, citations, assessments and workflows. Support diagram files, written formats, print to PDF, export history and JSON round-trip. |

## System constraints

- Keep exactly four independently buildable and deployable Java service
  boundaries with runtime communication through defined contracts. A single
  PostgreSQL instance may host distinct databases with isolated logins.
- Use the mandatory stack and safeguards in [AGENTS.md](AGENTS.md). Keep
  model inference local. No payment, subscription, expiring credit, commercial
  UI purchase or paid account upgrade can be a prerequisite.
- Support development without a VM or running LLM. Plan for a 2 OCPU, 12 GB
  Linux ARM64 host. Verify peak RAM, latency, disk and failure behavior before
  declaring that deployment viable. [Budget and evidence](COST_AND_LICENSES.md)
  distinguish limits from measurements.
- Keep every write behind authentication and project authorization when writes
  are introduced. Apply validation at both the API and domain boundaries.
  Never use the model as the source of truth, a permission checker or an executor.
- Record origins of graph changes, evidence versions and model settings.
  Preserve historical snapshots. Never infer missing evidence or false certainty.
- Expose health and operational metrics separately from business behavior.
  No prompt contents, database credentials or private diagrams in telemetry.
  Use deterministic tests, synthetic demo data and accessible alternatives to
  pointer interactions.

## Phase 1 acceptance

A fresh checkout can package all four JARs and build each image independently.
The UI queries actual status routes and represents failure honestly. The gateway
keeps unrelated services reachable when one is down. The base stack has no
external service prerequisite. Optional profiles exercise real migrations in
separate databases. Status and operational contracts, design decisions, license
sources, CI, short run instructions and an explicit verification record ship
with the code.
