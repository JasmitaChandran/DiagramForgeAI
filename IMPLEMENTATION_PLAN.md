# Implementation plan

The backend infrastructure increment follows phase 1. It delivers the access,
job and messaging foundation plus small executable examples from later phases.
Phase 2A adds graph storage and APIs. Phase 2B adds the interactive editor,
version comparison, diagnostics and Markdown export. Phase 4A delivers
[local generation](docs/generation.md).
[Phase 5A](docs/knowledge.md) adds document retrieval ahead of general
modification, with reviewable delivery and retry changes.
[Phase 4B](docs/changes.md) adds six scoped changes and brings forward
dependency impact analysis from phase 6. [Phases 6A and 7A](docs/assessment.md)
cover the health rubric and isolated simulation. Both remain usable offline
without model weights. [Phases 3 and 5B](docs/history.md)
add branches, semantic comparisons, three-way merge and restore, versioned
decisions and accepted-decision recall. [Phase 7B](docs/exploration.md)
adds configuration drift, reviewable proposals and request flow playback.
[Phase 8A](docs/documentation.md) adds version-specific documentation and eight export formats.
[Phase 8B](DEPLOYMENT.md) adds native release packaging, an ARM64 Compose
rehearsal, backups, rollback and a browser-only portfolio. Actual provider
availability and public publication remain external checks.

| Phase | Deliverable | Exit check |
| --- | --- | --- |
| 1. Foundation | Four independent Java 21 artifacts, API contracts, gateway policy, local map, infrastructure and automated checks | Package individually, run with and without persistence, exercise an outage and inspect telemetry. |
| 1B. Backend infrastructure | Account and project ownership, secure routing, isolated databases, Valkey limits, transactional events and replayable jobs | Test two principals, real snapshot analysis and indexing, denied access, duplicate and invalid events, dependency outages and recovery. |
| 2A. Graph engine | Structured versions, project and architecture CRUD, node, edge and group edits, search, import and export | Validate graph invariants and owner access. Prove concurrent writers produce one commit and one conflict. |
| 2B. Editor | Authenticated project and graph views, XYFlow editing with ELK layout (F02) | Round-trip a graph and layout. Reject unauthorized writes, missing targets, duplicate IDs and stale versions. |
| 3. History and decisions | Immutable commits, parent links, branches, compare and restore, ADR lifecycle (F08, F09) | Demonstrate a concurrent edit conflict, non-destructive restore and a superseded decision. |
| 4A. Local generation | Bounded Spring AI calls, Qwen JSON proposals, project excerpts, graph preview and explicit approval (F01) | Verify both local models, real progress, cancellation, graph rendering and persistence after approval. |
| 4B. Modification and impact | Eight patch operations, revision-bound approval and caller paths (F03, F04) | Verify six intents, partial selection, cycles, stale proposals and one version per approval. |
| 5A. Project evidence | Versioned uploads, RabbitMQ ingestion, MiniLM, hybrid retrieval, grounded decisions and review (F05) | Trace a cited recommendation to a source revision. Verify isolation, deletion, reindexing, recall and duplicate handling. |
| 5B. Decision recall | Synchronize canonical decision history into project evidence (F09) | Retrieve applicable accepted decisions and flag obsolete ones. |
| 6A. Health audit | Versioned rule strategies, weighted score and coverage, editable rubric (F06) | Test cycles, metadata gaps, per-category scores, rule settings and optional explanations. |
| 6B. Manual diffs | Extend impact analysis to manual diffs and cache by project and revision where beneficial (F04) | Verify known paths, cycles and correct output with the cache unavailable. |
| 7A. Simulation | Seven fault scenarios, bounded propagation, workflows and comparison on two immutable versions (F07) | Exercise optional, redundant, asynchronous and cascading dependencies without contacting real components. |
| 7B. Exploration | Stepwise request flows and observed-versus-intended comparisons (F10, F11) | Detect known drift in a synthetic input and trace a saved request path. |
| 8A. Documentation | Version-specific generation, preview, export history and eight formats (F12) | Compare two saved revisions, download outputs and round-trip the exported JSON. |
| Quality review | Security fixes, cross-service coverage, capacity limits, SBOM, live telemetry and repeatable local benchmarks | Verify the deterministic and opt-in suites, exercise outages, review real coverage and record measurements. |
| 8B. Deployment rehearsal | Portfolio walkthrough, load tests, backup and recovery rehearsal | Restore a backup and measure the stack under the target CPU and RAM limits. Keep the demo local when free capacity is unavailable. |

## Definition of done for each phase

1. Agree the scope and update contracts and decision records before making a
   breaking change. Keep older implementations and data usable through migrations.
2. Run the reactor and affected standalone builds, relevant JUnit and Mockito
   tests, database tests with Testcontainers, frontend build, Vitest and
   Playwright as applicable. Exercise unhappy paths and the actual Compose stack.
3. Review dependency costs, license terms, ARM64 support, resource impact and
   security implications. Confirm no credentials or customer data entered Git.
4. Update the README and [progress ledger](PROGRESS.md). Identify what ran,
   what failed, what remains unverified and which acceptance criteria are open.
   Avoid conflating a process check with a completed product feature.
