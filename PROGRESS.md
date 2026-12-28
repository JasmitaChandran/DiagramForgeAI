# Delivery record

## Logout destination · 2026-12-29

Confirmed logout opens the landing page. The expired-session “Log in again”
action keeps its login destination. Frontend build and 27 unit tests passed.
Rebuilt the local frontend and verified logout, protected browser history
and subsequent login in Chrome. Session expiration was not exercised.

## Landing helper text · 2026-12-29

Increased the signup note from 12 to 14 px with balanced wrapping.
Rebuilt the local frontend and passed the Chrome landing preview test.
Verified two balanced lines at 390 px.

## Landing navigation alignment · 2026-12-29

Removed the service map footer link while retaining diagnostics in Settings.
Centered the desktop links, increased their type to 16–18 px and kept both
links available in the phone menu. The frontend build, 27 unit tests and
two targeted Chrome tests passed, including the live service map and the
desktop and mobile landing checks. The local frontend container is healthy.

## Landing page cleanup · 2026-12-28

Removed the GitHub navigation link and hero label from the main application.
The frontend build, 27 Vitest tests and the Chrome landing preview test at
desktop and mobile widths passed. Rebuilt the local Compose frontend and
confirmed health. The separate static portfolio was unchanged.

## Landing page navigation · 2026-12-28

Renamed the signed-out header action to Register and added it to the phone
menu. Removed the stack section and navigation link. Older bookmarks still
open the landing page. Service map access moved to the footer. The GitHub
link and documentation export sections remain unchanged.

Ran `npm --prefix frontend run build` and `npm --prefix frontend test`
(27 passing), rebuilt the Compose frontend and verified its health. Two
Chrome Playwright checks passed for the landing page, mobile registration
link and account journey. Other browser suites were not repeated. A public
repository URL can be configured when ready.

## General workspace guidance · 2026-12-28

Removed project-specific suggestions from the first session, form hints,
guided workflow, landing walkthrough and workspace guide. The three editable
starters now describe common interaction patterns. The default template and
new demo sessions use generic service labels. Existing saved names, drafts
and recorded data are unchanged.

Node 22 checks passed with `npm --prefix frontend test` (27 tests), `run build`
and `run build:portfolio`. Rebuilt the local frontend and verified its Compose
health. Chrome passed `test:portfolio` and 22 standard `test:e2e` cases with one
worker. Seven opt-in cases were skipped by default. Separately ran both live
AI editing and documentation checks successfully with `E2E_OLLAMA=true`.
The other five model cases and backend suites were not repeated. Next,
verify the starter wording with first-time users across different domains.

## Guided navigation and full tool access · 2026-12-28

Added a six-step workspace plan from project creation to export. Guided is
the default. All tools opens the previous grouped sidebar in place and
remembers the preference in this browser. Existing editor panels, tool
search, dashboard actions, imports and advanced routes remain available.
The plan highlights the current task and the next action. It does not
record completion or require visiting every page. Generation prompts and
styles survive project and document navigation in the same tab, scoped by
project and cleared on approval or sign-out. See the
[ride booking guide](docs/workspace.md#guided-workspace).

Verified with Node 22 and the local Compose stack.

- `npm --prefix frontend test` passed all 27 tests. Both `npm --prefix frontend run build`
  and `npm --prefix frontend run build:portfolio` passed. Vite warned about
  bundle size and a React compiler runtime directive.
- Rebuilt the frontend alone with the host Ollama Compose override.
  Its health check passed. `PW_CHANNEL=chrome E2E_BASE_URL=http://127.0.0.1:5173 npm --prefix frontend run test:e2e -- --workers=1`
  passed 22 standard cases, including the 16 original sidebar destinations,
  phone navigation, proposal fixes with a mocked job and a real saved
  workflow through playback, health and documentation.
- Extended the tests further for project switching and returning to a
  submitted job. The return test initially targeted a pre-review link.
  Corrected it to use Dashboard and reran `compliance.spec.ts journey.spec.ts`
  with all four passing. The proposal still submits only one job.
- A two-worker rerun hit the gateway login rate limit. Kept the policy
  unchanged. The final single-worker rerun passed all 22 standard cases.
- Ran all seven opt-in Chrome cases separately with `E2E_OLLAMA=true`.
  All seven passed with local inference, including retrieval, approval,
  cancellation, decision conflicts, selective edits and documentation.

No backend changes. Backend suites, physical phones and other browsers
were outside this check. Next, observe a first-time user completing the
guided path without help and verify keyboard and screen-reader navigation
on additional browsers.

## Guided first session · 2026-12-28

Added an interactive landing walkthrough, first-project checklist,
dashboard shortcuts, editable AI examples, an optional canvas guide,
task search and expandable instructions on 11 tools. Existing actions
and routes remain accessible in their project and diagram context. The
request-flow builder suggests a shortest directed path from the saved
graph, keeps manual editing and explains where a path ends. The guide in
[docs/workspace.md](docs/workspace.md) uses the web template to walk through
a ride request. Its labels are editable examples, with no inferred timings.

Using Node 22, ran `npm --prefix frontend test` (27 passing) and
`npm --prefix frontend run build` and `build:portfolio` (both passed).
Rebuilt only the local Compose frontend and confirmed its health.
The first Playwright run found that the documentation test matched
collapsed help text. Scoped it to the section picker and verified exports
and JSON import on rerun. The final `npm --prefix frontend run test:e2e`
run in Chrome against 127.0.0.1:5173 passed all 20 standard cases with
7 model cases skipped. The opt-in Chrome run of `rag.spec.ts` with
`E2E_OLLAMA=true` passed against local retrieval and generation.

No backend change. Other browsers, physical phones, backend suites
and the six other opt-in model journeys were not checked this phase.
Next, observe first-time users trying the walkthrough without instructions.

## Single generation and requirements compliance · 2026-12-28

Retired paired generation in the UI and mapped legacy rag links to the saved
report. The existing Jobs API defaults to project retrieval. Generate now
requests it explicitly once and labels no-match and unavailable fallbacks.
The report uses deterministic browser checks, cited excerpts and accepted
graph decisions. Preview individual edits in the draft or approve a revision-
checked commit on a saved branch. Added a ride-booking practice document.
Historical comparison fixtures and the API opt-out remain intact.

Both frontend production builds passed. npm test passed 24 Vitest cases.
Rebuilt only the local frontend with Compose and checked container health.
Chrome Playwright on 127.0.0.1:5173 passed 17 standard cases with 7 model
cases skipped. After heading and label cleanup, reran compliance.spec.ts
and rag.spec.ts with E2E_OLLAMA=true. All 3 passed, including mocked
prompt-only generation, real indexed source and commit, simulated changed
evidence, and real hybrid retrieval with local Qwen. Other opt-in model
tests and backend unit suites were not run in this frontend phase.

Checks are bounded to retrieved evidence and supported graph declarations.
They cannot establish runtime compliance. Future work could add explicit
service scoping for requirements. See docs/knowledge.md.

## PNG downloads · 2026-12-27

Added full-diagram PNG downloads to the editor, proposal review and static
demo. Shared the browser renderer with Documentation and included group
frames. Drafts and proposals are labelled and skip version export history.

Both production builds and all 16 Vitest tests passed. Rebuilt just the
local frontend container and verified its health. Chrome Playwright passed
the workspace PNG test (decoded saved and draft files), versioned documentation,
static portfolio and real local Ollama proposal review through approval.
Other browsers and the full end-to-end suite were not checked this phase.

## Icon help · 2026-12-27

Added short descriptions on hover and keyboard focus for icon controls,
workspace navigation and component glyphs in the editor and portfolio.
Escape dismisses the tooltip. Rebuilt the local frontend container.
Both production builds and 16 Vitest cases passed. Chrome passed the
tooltip, landing page and static portfolio journeys, including disabled
controls, component hover, keyboard dismissal and canvas editing.

## Draft diagnostics and repair · 2026-12-27

- Preserved `INVALID_DRAFT` and the compact v1 broker event. Flyway V6
  persists the failed stage's validation issues in ai_db. The job owner
  sees rule codes, paths and guidance in generation and RAG comparison.
  Older failures have no recorded details. The reported job's rejected
  output and exact failure cause cannot be recovered.
- A missing or self-referencing endpoint can trigger an endpoint-only
  correction. Other graph errors request a concise new draft with the
  failing field and validator guidance. Both paths retain one retry per
  stage, full candidate validation and explicit human approval. See
  [the diagnostic guide](docs/generation.md#if-a-draft-fails-validation).
- Rebuilt the AI and frontend containers and applied the additive migration
  to the local stack after checking for active jobs. All four service routes
  and access checks passed through Nginx. Existing projects were preserved.
- `mvn -f services/ai-orchestration-service/pom.xml verify -DwithDocker=true -DwithOllama=true`
  with the workspace Maven cache passed 35 tests including PostgreSQL,
  the synthetic broken-link case repaired by local Qwen, notification
  generation and ShopSphere with a short synthetic excerpt. Both OpenAPI
  specifications, 16 Vitest cases and the production frontend build passed.
- All four [generation journeys](frontend/e2e/generation.spec.ts) passed
  in Chrome. The failure display used intercepted job responses. With
  the full indexed ShopSphere document, the first live generation failed
  `MISSING_ASYNC_LINK`. The retry succeeded and the browser rendered
  seven components and six connections. Synthetic demo records remain
  local. No approval occurred on the ShopSphere test proposal.
- This is a targeted local update. The earlier packaged release and
  hosted deployments have not been updated. Model responses can still
  fail the validation rules and proposals need review for completeness.

## Phase 8B · Zero-cost deployment rehearsal · 2026-12-19

[Deployment](DEPLOYMENT.md) · [Operations](OPERATIONS.md) ·
[ADR 0015](docs/adr/0015-private-deployment.md) · [Portfolio screenshot](docs/images/portfolio.png)

- Rechecked Oracle's home-region A1, storage and reclamation conditions
  and GitHub's public standard-runner and Pages conditions. The A1 quota
  fits one 2 OCPU, 12 GB VM when no other usage competes. No authorized
  OCI session, target IP, DNS hostname or repository remote was configured.
  No cloud resources, publication or account upgrade took place.
- Kept local Compose intact. Added a private cloud overlay, optional
  observability overlay, isolated test configuration and separate static
  build. Pinned native application images by release tag. Added deploy,
  health, cold backup, fresh-volume restore, rollback and stop commands.
  Cold recovery includes PostgreSQL, RabbitMQ and durable Valkey. Preserve
  keys, secrets, matching images and encrypted off-host backups separately.
- The public-only workflows check both frontend builds, contracts, tests,
  dependencies, image builds and a manual release path. Native ARM64 and
  amd64 jobs attach archives to a draft only when explicitly requested.
  Pages requires an explicit check of remaining free storage. No VM secrets
  or paid runners are configured.
- The [portfolio](frontend/portfolio) uses the existing XYFlow canvas,
  graph editing, JSON download, recorded project evidence and two change
  proposals. A real database-backed pair of revisions and Java broker
  failure runs are stored in [the new fixture](demo-data/portfolio-versions.json).
  API connections are blocked in the static build.

### Verification

| Check | Result |
| --- | --- |
| Local delivery | Verified SHA-256 for the source, ARM64 images and static ZIP under `dist/v0.1.0`. Checked the source and site for local secrets. Extracted the source into a clean directory, initialized fresh credentials and validated the Compose profiles. |
| Native Docker and release | All 11 pinned indexes include ARM64 and amd64. All five application images built natively on Linux ARM64. The local v0.1.0 image bundle and SHA-256 verified. Source tags and hosted workflows were not published. |
| Profiles and secure ingress | `scripts/validate-profiles.py` checked five resolved combinations, loopback bindings and memory ceilings. Both host Nginx templates passed `nginx -t` with a disposable certificate in an isolated container. SSH and live ACME issuance require an actual host. |
| Full stack | Nine core services, ten with models, and thirteen with monitoring passed local health checks. Exercised graph import, editing, stale rejection and SSE completion. Fixed a 503 after service replacement by restarting the edge and checking HTTP through Nginx. |
| Recovery | `backup.sh` stopped the test project and produced a cold archive. After a subsequent edit, `restore.sh --confirm` recovered the exact previous graph and UUID on fresh volumes. An image upgrade, `rollback.sh --confirm`, pre-upgrade head check and second upgrade passed. Removed the disposable containers and test volumes. |
| Resource limits | Two shared CPU indices, 1.5 CPU Ollama quota, 4.5 GiB model limit. Initially the model detected 12 threads and missed the embedding deadline. Passing two threads on each Spring AI request fixed indexing. Two local grounded Qwen jobs succeeded in 99.2 and 94.7 seconds. Peak model memory reached 4,528.4 MiB including cache with zero OOM events. See [limits and measured samples](OPERATIONS.md). |
| Observability | All six targets up and both dashboards queryable. Trace and correlation IDs matched and the collector received spans. Series without relevant activity were empty on the monitoring-only run. |
| Tests | `mvn -Pquality clean verify -DwithDocker=true` passed 90 tests with the opt-in JUnit case skipped. All 17 isolated integration groups passed. Combined JaCoCo measured 90.48% of lines and 69.86% of branches. All 16 Vitest cases, TypeScript, both Vite builds and the independent static Chrome journey passed. Verified editing, offline navigation, download, dark theme, mobile and no API calls. The prior full application Chrome suite was not repeated. |

The model rehearsal used existing local weights and verified manifest
digests. A registry download on a new VM, the smaller Gemma fallback on
the constrained host, combined live monitoring and inference, a separate
amd64 build, public DNS, actual GitHub Actions and Pages remain unverified.
Keep inference off until local eligibility and memory are checked. The next
operator step is to choose a reviewed public repository for the static
portfolio or verify an eligible free home-region host and repeat the
smoke and recovery checks there.

## Engineering quality · 2026-12-18 to 2026-12-19

[Verification](TESTING.md) · [Security review](SECURITY.md) ·
[Performance](PERFORMANCE.md) · [ADR 0014](docs/adr/0014-quality-controls.md)

- Extended the existing four services and editor. Fixed a race where a
  previous save notice could prompt navigation before the next branch
  commit completed. The editor synchronizes its dirty state, clears the
  previous notice and disables header navigation during the write.
- Hardened gateway paths, forwarded headers, upload concurrency, request
  limits and the Nginx content policy. Tightened archive checks, embedding
  response validation and retrieved citation provenance. Updated the
  OpenTelemetry Java BOM to 1.67.0 after a dependency advisory.
- Added transactional generation admission, bounded workflow and drift
  pagination, Flyway AI V5 and knowledge V6 indexes, and an isolated Valkey
  cache for default audit results. Authorization runs before cache lookup.
  Each version selects a fresh key. Existing checkouts should run
  `./scripts/init-env.py` once to add the new cache credential. Existing
  keys, database passwords and historical migrations are preserved.
- Added structured request logs, trace correlation at the reactive gateway,
  model and retrieval timers, job and queue metrics, two optional Grafana
  dashboards and host-side container measurements. The sampler requires a
  separate local process. No monitoring container mounts the engine socket.
- Added a Maven quality profile, combined test coverage, inventory and OSV
  helpers, a local k6 workload and public CI summary. The additive HTTP
  contract is version 1.10.0. Ordinary CI uses mocked model calls and
  disabled-model checks. Real inference remains opt-in.

### Verification

| Local check on 2026-12-18 | Result |
| --- | --- |
| `mvn -B -ntp -Pquality clean verify -DwithDocker=true` | 90 passed and one live-model test skipped. PostgreSQL Testcontainers applied all three Flyway histories. All four independent packages built. |
| `scripts/integration.py` with JaCoCo | 17 groups passed. Four concurrent generation requests during broker loss yielded exactly two queued jobs at the test limit of two. Refused requests included retry guidance. Both accepted jobs were cancelled. Tested outbox recovery, duplicate delivery, dead letters, cache loss and limiter failure. |
| `mvn -Pquality jacoco:report` and `scripts/coverage.py` | 5,347/5,910 lines (90.47%) and 2,356/3,372 branches (69.87%). Service packages covered 90.75% of lines. [Source counts](docs/quality/coverage.csv) and reproduction instructions are included. |
| `npm test`, `npm run build` and Playwright | 16 Vitest tests with four snapshots and the production build passed. Three focused branch-save runs passed. All 18 Chrome workflows passed together with local Qwen and MiniLM. The separate `RealModelTest` passed. |
| Live monitoring, contracts and inventories | Six targets healthy, all 16 panel queries returned data after traffic, trace and correlation IDs matched across services and the collector received spans. OpenAPI, Compose and actionlint checks passed. Two CycloneDX SBOMs and 404 declared license rows generated. Post-update OSV and npm checks returned zero matches in scope. |
| k6 OSS | 336 checks passed. The four-user warm local run recorded 215.72 requests/s including setup. Operation p95 ranged from 13.97 to 17.85 ms. See the [workload](PERFORMANCE.md) and [paired inference sample](docs/quality/ollama-sample.json). |

One overlapping run had three browser timeouts and a Docker error stopping
RabbitMQ. Enabled an init process and 30-second shutdown grace for the
broker. The final browser and fault suites passed separately. Removed the
disposable stacks and stopped the temporary Ollama daemon. Vite reported
large bundles and the macOS Java run used Netty's fallback DNS resolver.
The final counts and reports were reconciled on 2026-12-19.

Remaining work includes generation failure and decision conflict branches,
retention, broker identity separation and deployment hardening. Hosted CI,
the two-CPU cloud target and sustained throughput remain unverified.
Phase 8B should rehearse backup restoration and repeat load tests under
the target limits. No cloud resources were provisioned.

## Phase 8A · Version-bound documentation · 2026-12-17

[Documentation guide](docs/documentation.md) · [ADR 0013](docs/adr/0013-version-bound-documentation.md)

- Replaced the basic Markdown report with a saved-version picker, selectable
  preview sections, clipboard actions, diagram downloads, printable HTML and
  browser PDF printing. JSON imports retain stable graph element IDs and
  create a new architecture version.
- Added optional versioned functional and non-functional requirements.
  Approved generation carries forward the extracted user requirements, and
  a manual edit creates a new commit. Existing snapshots and imports
  remain usable. The templates use graph and version facts, accepted ADRs,
  matching workflows, the default audit, selected failure simulations,
  attached evidence and separately labelled RAG passages.
- The local Spring AI job verifies an owner-scoped component in the
  selected immutable version. Qwen selects a focus from a closed schema.
  Trusted templates turn it into explanatory prose and a recommendation,
  using verified counts. V9 stores export action metadata and OpenAPI 1.9.0
  specifies the new routes.
- Snapshot tests cover revision selection, accepted decision filtering,
  simulated findings and safe diagram source. Renderers escape data in
  Markdown, HTML and SVG. Eight formats use the source version identifier.

### Verification

| Check | Result |
| --- | --- |
| Maven reactor with PostgreSQL Testcontainers | 76 passed. The separate opt-in generation test was skipped by the reactor. All four services packaged independently. |
| Vitest and Vite build | 14 passed, with four snapshots in the documentation engine. TypeScript and the production build passed. |
| Isolated Compose integration suite | 15 groups passed. Verified owned history, invalid version rejection, source component validation, correlation, response contracts and disabled-model behavior. |
| Chrome with local inference | All 18 regression workflows passed, then both documentation workflows were rerun after the final export changes. Verified revision selection, source retrieval with MiniLM, simulated timeout, live Qwen commentary, Markdown and PNG clipboard actions, downloads, browser PDF rendering, export history and JSON import. |
| Contracts and runtime | Both OpenAPI documents validated. Production Compose rendered and the isolated gateway passed smoke checks. |

Audit uses the default rubric. The document includes selected, reproducible
scenario inputs and labels the results as simulated. The export history
records browser actions and does not store rendered copies. Print
invocation and printable HTML were exercised in Chrome. Saving a file from
the native PDF dialog remains a local browser choice. The documentation
phase introduces no new dependencies or cloud deployment.

## Phase 7B · Architecture drift and request-flow playback · 2026-12-16

[Workflow guide](docs/exploration.md) · [ADR 0012](docs/adr/0012-configuration-drift-and-request-flows.md) · [Drift comparison](docs/images/drift-report.png) · [Request playback](docs/images/request-flow.png)

- Added bounded Java readers for Compose, OpenAPI, Kubernetes and Spring Boot
  configuration. The observed graph contains allowlisted declarations. The
  reader discards raw uploads and omits credential fields, server URLs and
  commands. Each accepted input has a numbered provenance reference.
- Compared observations against immutable versions with manual mapping,
  four finding classifications and separate startup and communication links.
  Selected actionable findings become database-backed proposals. Approval
  checks the original branch tip and commits a new version through the
  existing revision path. Rejection closes the proposal.
- Added persistent, revision-checked workflow definitions, directed step
  validation, alternatives and failure paths, playback controls, the saved
  graph's protocols, optional latency assumptions and Mermaid export.
  The failure overlay reuses the deterministic simulator. The UI labels
  every workflow as a proposed design.
- Architecture V8 adds the proposal and workflow tables. Gateway OpenAPI
  1.8.0 documents the routes. The existing event schema continues to carry
  ArchitectureVersionCreated on acceptance.

### Verification on local ARM64

| Check | Result |
| --- | --- |
| Maven `verify -DwithDocker=true` | 75 passed, with one model-dependent test skipped. Covered safe parser behavior, profile declarations, drift classes, directed and branched workflows, failure simulation and Mermaid text. All four services packaged independently. |
| `scripts/integration.py` | 14 groups passed. Checked upload denial, malformed input, invalid mapping, owner isolation, unpublished proposals, stale approval, workflow revision checks, simulated playback and response schemas. |
| `npm test` and `npm run build` | 12 Vitest cases and the production build passed. |
| Chrome Playwright | 11 workflows passed, including both new workflows. Verified redaction, manual mapping, visual proposal review, persisted approvals and workflows, animated stepping, failure fallback, Mermaid download and phone width. Five existing model-dependent workflows were skipped. |
| Contracts and runtime | Both OpenAPI documents validated. The production Compose configuration rendered. The disposable stack passed gateway and routing smoke tests on loopback. |

The verification data and fault targets were synthetic. The phase required
no inference calls. Both disposable Compose projects and their synthetic
volumes were removed after verification.

### Limits and next work

The parsers inspect a bounded set of literal declarations. They do not expand
profiles, references, environment values or templates. The report does not
prove deployment or runtime traffic. Workflow alternatives fork from main
steps, and timings are user-supplied assumptions. Live trace import,
production topology verification and the cloud deployment rehearsal were
outside this phase. The next planned phase covers revision-specific
documentation and deployment rehearsal.

## Phases 3 and 5B · Version control and decision memory · 2026-12-16

[Workflow guide](docs/history.md) · [ADR 0011](docs/adr/0011-history-and-decision-memory.md) · [Timeline](docs/images/timeline.png) · [Comparison](docs/images/compare.png) · [Merge](docs/images/merge.png) · [Conflict](docs/images/decision-conflict.png) · [Recorded review](demo-data/decision-review.json)

- Extended the existing immutable graph snapshots and branch counters.
  Architecture V7 adds commit metadata, merge parents, restore provenance,
  protection against row changes and backfill events for accepted decisions.
  Restores append. Three-way merge uses both parents and locked head checks.
  A semantic diff classifies changes into six categories by stable UUID.
- Added a branch-aware editor, commit timeline, manual conflict choices
  and two interactive diagrams. The full comparison replaces the earlier
  browser-only list. The editor's first-parent history and JSON export remain.
- Decision records support proposals, acceptance, revision history,
  supersession, rejection, search, related components and evidence.
  The architecture version enclosing a record identifies its revision.
  The RabbitMQ event and knowledge V5 migration maintain a full-text
  projection of accepted main decisions. Inactive markers reject delayed
  events. Canonical status is rechecked before AI use.
- Added v5 prompts for local ADR suggestions and decision-aware patches.
  Conflicting approvals require an exact acknowledgement set and the
  complete patch. A new decision and the superseded predecessors commit
  with the graph. Rejection leaves constraints untouched. Existing v3
  change plans and earlier graph exports remain readable.

### Verification on local ARM64

| Check | Result |
| --- | --- |
| Maven `verify -DwithDocker=true` | 69 passed across four services. PostgreSQL tests covered immutability, restore, branch isolation, atomic approval, replay and index withdrawal. All four modules also packaged independently. |
| `-DwithOllama=true -Dtest=RealModelTest` | The separate opt-in Qwen test passed. Netty used system DNS after its optional macOS resolver failed to load. |
| `scripts/integration.py` | All 13 groups passed, including both stale tips, branch-only decisions, manual supersession, rejection, restore, authenticated search, response validation, nine observed event types, retry and recovery. |
| `npm test` and `npm run build` | 12 Vitest tests passed. TypeScript and Vite production build passed. |
| Chrome Playwright with `E2E_OLLAMA=true` | 14 workflows passed, including local Qwen, MiniLM, mobile comparison, a rename conflict, five preserved commits after restore, accepted-decision search, explicit replacement approval and a separate AI-generated ADR draft. |
| `scripts/evaluate-changes.mjs` | All six real requests selected the expected operation and target. Broker replacement and database removal returned 422 without acknowledgement. Reviewed acceptance succeeded, and repeated acceptance returned 409. |
| Contracts and runtime | Both OpenAPI documents validated. The earlier cache example and two current model reviews validated as PatchReview. Production Compose rendered. All eight services were healthy in the isolated application stack and gateway smoke passed. |

Test accounts, architectures and uploaded documents were synthetic. Inference
used the local `qwen3:4b-instruct` and `all-minilm:22m` models. The final
browser run used a dedicated Compose project on loopback with a separate
Ollama cache. Both new browser tests passed again after the final conflict
label change. The isolated test stacks were removed and the temporary local
model server stopped. Model weights remain under the ignored project path
`.cache/history-models` for reuse. No paid service, deployment or new
dependency was introduced.

### Limits and next work

Only main publishes active constraints and receives AI patches. The index
can lag and uses lexical ranking. Conflict rules cover six intents and
can miss paraphrases or flag compatible policies. Review remains essential.
Merges reject ambiguous multiple best bases. Nested lists require a side
choice. Whole snapshots include retired decisions in the existing 50-record,
120 KiB graph limits. Large-history performance, multi-host failover and
cloud deployment were not tested. Next work includes architecture drift
and request-flow playback.

## Phases 6A and 7A · Health auditing and failure simulation · 2026-12-16

[Guide and scoring formula](docs/assessment.md) · [ADR 0010](docs/adr/0010-deterministic-assessments.md) · [Audit](docs/images/audit.png) · [Simulation](docs/images/simulation.png) · [Captured results](demo-data/assessment.json)

- Architecture-service now evaluates 15 Java rule strategies against owned
  versions. The report separates unknowns, review items, passes, disabled
  and inapplicable rules. Six categories expose weighted scores, coverage,
  thresholds, affected elements, reasoning and recommendations. Synchronous
  cycles use strongly connected components. Critical chains use the condensed
  acyclic graph.
- Added seven read-only fault scenarios, bounded propagation, explicit
  component and connection states, workflow impact, recovery guidance and
  comparison of the same target in two versions. Optional metadata extends
  graph JSONB. No Flyway migration, historical rewrite or new dependency
  was required. Draft validation and the existing snapshot job remain available.
- Replaced the simulation placeholder and extended Health report with the
  rubric, settings and findings. Added metadata controls to the editor.
  The authenticated OpenAPI 1.6.0 endpoints include an optional explanation
  job. Java resolves the finding again before sending the deterministic text
  to Spring AI. The v4 prompt and bounded validation keep scores, graph writes
  and state transitions outside inference. The v1 event wire format is unchanged.

### Verification on the local ARM64 stack

| Check | Result |
| --- | --- |
| Maven `verify -DwithDocker=true` | 59 passed including 10 assessment tests, PostgreSQL Testcontainers and mocked-model validation. The single opt-in test passed separately with `-DwithOllama=true -Dtest=RealModelTest`. Gateway, architecture and AI packaged independently. |
| `scripts/integration.py` | All 12 isolated Compose groups passed. Checked authorization for both versions, unknown targets, bad weights and thresholds, unchanged saved state, disabled inference, event schemas, isolation and recovery. The disposable stack was removed. |
| `npm test` and `npm run build` | 12 Vitest cases and the production build passed, including alternative-link duplication and removal guards. |
| Playwright with Chrome, one worker, `E2E_OLLAMA=true` | All 12 workflows passed through port 5173. Edited replica and workflow metadata, saved v2, changed weights and fan-out, compared the same failure on two diagrams, checked phone width and unchanged version count. Qwen explained a real audit finding and a simulated outage. |
| Contracts and runtime | Both OpenAPI documents validated. Captured audit, simulation, both explanations and the previous patch example passed JSON Schema checks. Production Compose configuration and gateway smoke passed. All eight local containers reported healthy. |

The synthetic store received 82/100 with 42% weighted coverage, 17 assessed
checks and 22 unknowns. Loss of one Orders DB replica left four components
degraded in v2 and unknown in v1. Three others remained operational.
Loss of the whole database blocked Checkout. These numbers describe that
example only. Early browser tests used ambiguous field locators, corrected
before the full run. An early explanation overstated message loss. The final
prompt and phrasing validation require conditional language. Human review is
still needed, including when model text takes the form of a question.

### Limits and next work

The score is an adjustable design heuristic. Simulation models one sustained
fault and explicit dependencies, without traffic, timing distributions or live
failure injection. Rule settings apply to the current report. Observed service
behavior, production reliability, cloud capacity and constrained-VM performance
remain unverified. No cloud or paid resources were used. Synthetic projects
remain in local volumes. The host JVM used system DNS after a macOS native
resolver warning. Existing Vite bundle and directive warnings remain.
Potential next work includes applying impact analysis to manual changes,
stepwise request flows and drift comparison.

## Phase 4B · Scoped AI changes and deterministic impact · 2026-12-15

[Guide](docs/changes.md) · [ADR 0009](docs/adr/0009-reviewed-patches.md) · [Review screen](docs/images/change-review.png) · [Live proposal](demo-data/change-review.json)

- Added a local v3 planning prompt, bounded candidate choices, validated
  source keys, conflict guards and explicit abstention. Reused the authenticated
  generation queue, stages, cancellation, metrics and SSE. The earlier new-graph
  and evidence-only workflows remain available.
- Added Flyway V6 for architecture-owned proposal state and OpenAPI 1.5.0 for
  change jobs, reviews, previews and resolution. Java compiles all eight patch
  operations and checks selection dependencies, ownership, version UUID, revision
  and the whole graph. Acceptance atomically writes the selected IDs, child
  version, compact projection, branch update and version event outbox row.
- Brought F04 forward for patch review. Forward and reverse breadth-first
  searches traverse each revision independently. The UI separates graph findings
  from AI interpretation. It offers original and proposed diagrams, colored
  differences, operation details, selective approval and rejection.

### Local verification

- Maven reactor `verify -DwithDocker=true` passed 48 tests with one opt-in
  model test skipped. The separate `-DwithOllama=true -Dtest=RealModelTest`
  run passed. Packaged gateway, architecture and AI modules individually.
  Tests include cyclic reachability, invalid operations, selection compatibility,
  immutable snapshots, simultaneous approvals, stale versions and ownership.
- Both OpenAPI files passed validation. The captured review passed JSON Schema
  checks. The isolated `scripts/integration.py` run passed all 11 groups,
  including authorization, stale submissions, disabled inference and delivery
  recovery. Production Compose model configuration validated locally.
- `npm test` passed 11 tests and `npm run build` succeeded. All 11 Playwright
  tests passed with Chrome, one worker and real Ollama. Reran the focused
  modification test after the last changes, including partial approval, two
  rejections, rendered outline colors and phone sizing.
- `node scripts/evaluate-changes.mjs` used Qwen3 4B Instruct, local MiniLM and
  synthetic projects. All six intents matched the expected targets. Approved
  graphs equaled their previews. Verified a real document citation and a single
  selected retry link, rejected invalid selections, cross-owner and duplicate
  approvals. The final run produced one correctly parented child per request,
  six confirmed ArchitectureVersionCreated outbox rows and six matching AI
  inbox receipts. The Template Service cache had API Gateway and Web App as
  transitive callers.
- An earlier parallel run recorded one EMBEDDING_FAILED result. A direct local
  MiniLM check returned 384 dimensions and the sequential browser run passed.
  The underlying cause remains unconfirmed. A partial container replacement
  also produced HTTP 503 during registration. Restarting the local gateway
  restored all four routes. Smoke, live edits and the browser workflow passed
  again. All eight long-running services reported healthy.

### Limits and next work

The planner handles one of six supported edit families at a time. It requires
a fresh request after a conflict. Reachability is structural and operational
checks need human review. No live infrastructure changes, production deployment
or constrained VM load test ran. Local tests leave synthetic project data.
Next candidates include impact review for manual edits, decision recall and
branch restoration.

## Phase 5A · Evidence and grounded proposals · 2026-12-15

[Knowledge guide](docs/knowledge.md) · [ADR 0008](docs/adr/0008-project-evidence.md) · [Comparison](docs/images/rag-comparison.png) · [Captured proposals](demo-data/rag-pair.json)

- Extended knowledge-service with Flyway V4, owner-scoped versioned originals,
  SHA-256 deduplication, RabbitMQ handoff, isolated Tika/PDFBox and bounded
  DOCX, UTF-8, JSON and safe YAML extraction. Old text records queue for
  indexing. Rebuilds replace a complete index and deletion cascades to chunks.
- Added structure-aware chunking, pinned local MiniLM through Spring AI,
  384-dimensional pgvector search, indexed full text, RRF, optional reranking,
  metadata filtering, budgets, citation deduplication and authorized excerpt APIs.
  The default stack remains usable without weights. Reindex lexical-only
  uploads after enabling embeddings.
- Added v2 generation and review prompts, source-key validation, conflict
  warnings, technology labels, decision references, evidence-based delivery
  changes, and a real two-job comparison. Users approve saved changes through
  architecture-service. OpenAPI 1.4.0 retains the v1 wire event payloads.

### Local measurements

The notification example ran with Qwen3 4B Instruct and MiniLM on the
Apple Silicon host through the Docker override. Both jobs used prompt v2.
Hybrid retrieval took 43 ms. Model calls totaled 11,419 ms with evidence
and 15,562 ms without it. These timings describe one pair only. The
grounded graph cited the delivery section on the broker and retry decision.
Both asynchronous links carried an initial attempt and three retries.
RabbitMQ remained an AI recommendation. The baseline omitted retry policies.

An early free-text review misread four attempts as four retries. The final
review limits the model to a retrieved source and an operational risk.
Java owns counts and maps risks to mitigations. The [live review](demo-data/rag-review.json)
selected exhausted retries in 1,099 ms. Rechecking the saved graph offered
no duplicate decision. Browser testing also caught a form submit on citation
click and missing legacy chunk IDs. Both regressions were fixed.

| Check | Result |
| --- | --- |
| Maven verify with `-DwithDocker=true` | 41 passed including PostgreSQL Testcontainers, six ingestion tests and ten deterministic generation tests. The opt-in RealModelTest passed separately with Qwen. Both changed service modules packaged independently. |
| `scripts/integration.py` | Ten isolated Compose groups passed including the new search, authorization and disabled-embedding checks. Disposable stack removed. |
| `node scripts/evaluate-rag.mjs` | [Nine labeled queries](demo-data/rag-evaluation.json). Semantic and hybrid Recall@3 and MRR@3 were 1.0. Full text scored 0.667 for both. All 38 returned excerpts resolved correctly. [Raw results](demo-data/rag-results.json). |
| Lifecycle and safety | Tested duplicate uploads, version selection, reindex identity, deletion, user and project isolation, unsafe YAML and instruction quarantine through the gateway. Incompatible digests, zero, non-finite and wrong-dimensional vectors were rejected with unit inputs. |
| Formats | Local gateway accepted generated text PDF, minimal DOCX, TXT, Markdown, Compose YAML and OpenAPI JSON/YAML. Verified page and section filters. Invalid extension and PDF signature returned 400. Two oversized requests returned 413. |
| Browser and contracts | 11 Vitest cases, production build and all ten Playwright workflows passed with real local models. Both OpenAPI files validated. The two proposals and change review passed their JSON schemas. |

Eight containers were healthy. The Nginx smoke test and production Compose
configuration check passed. The host override remains active with synthetic
projects in local volumes. Vite still reports bundle and directive warnings.
The host Java test used system DNS after the macOS native resolver failed
to load. No paid service, managed
model or cloud deployment was used. No VM load test, OCR, broad adversarial
file corpus or general claim verification was attempted. Rule-based conflict
checks cover selected English delivery requirements. Deleting a document
does not revoke the text of an existing private job snapshot. Next, expand
revision-bound changes beyond messaging and evaluate larger evidence sets
before choosing an approximate vector index.

## Phase 4A · Local generation · 2026-12-15

**Implemented and verified locally.** [Generation guide](docs/generation.md)
and [ADR 0007](docs/adr/0007-generation-proposals.md) cover the pipeline,
configuration, storage and explicit approval boundary. This increment
delivers F01 ahead of the rest of history and conversational modification.

- Java 21 and Spring AI 2.0.3 use Ollama native JSON Schema decoding
  for classification and design. Java copies exact input clauses and
  verifies both responses with strict parsing, Draft 2020-12 schemas and
  deterministic reference checks. Unknown sources and dangling edges fail.
  Disconnected components warn. One corrective regeneration per stage.
- Six v1 prompt templates, seven styles plus AUTO, bounded context and
  calls, generated UUIDs, provider metadata, measured tokens and latency.
  Owner-scoped lexical excerpts from knowledge-service can be cited by
  document, immutable revision and text span.
- RabbitMQ inbox handoff, Flyway V4 migration, cancellable single-worker
  inference, durable SSE stage history and full private job results.
  The original compact v1 completion contract remains in place.
- New Generate with AI page, review details and read-only XYFlow preview,
  JSON download, cancellation and explicit approval through the existing
  architecture import API. Gateway OpenAPI updated to 1.3.0.

### Measured results

The supplied notification request ran against host Ollama 0.34.0 on Apple
Silicon. The [exported proposal](demo-data/notification-proposal.json) used
Qwen, event-driven style, prompt v1, an 8192-token context and no matching
documents. Classification took 822 ms and generation took 15,098 ms.
Total usage was 1,432 input and 598 output tokens across two first attempts.
The [preview](docs/images/generation-review.png) and [reloaded editor](docs/images/generated-workspace.png)
show one Spring Boot publisher, RabbitMQ and three Java workers. Four AMQP
edges were rendered and all IDs survived approval and reload. The
[importable document](demo-data/notification.json) reproduces that layout.

A [second run](demo-data/notification-evidence.json) omitted the style, used
an indexed synthetic decision, selected EVENT_DRIVEN and cited the broker
source. Architecture-service returned valid with no issues on dry run.
The project still contained zero architectures after generation.

| Check | Result |
| --- | --- |
| Maven offline reactor verify with withDocker=true | 33 passed including PostgreSQL Testcontainers and 8 deterministic generator tests. The opt-in real-model case ran separately. |
| Standalone AI service package | Passed. Rebuilt local service and frontend images and replaced temporary verification mounts. |
| RealModelTest with withOllama=true | Passed with Qwen and again with a missing primary and expectedModel=gemma3:1b. Both selected the expected model and produced structured graphs. |
| scripts/integration.py | Ten isolated Docker groups passed, including invalid request rejection, disabled inference, terminal cleanup, access checks and broker recovery. Disposable stack removed. |
| Frontend | 11 Vitest cases and production build passed. All nine Playwright tests passed against port 5173 with E2E_OLLAMA=true, including cancellation, project evidence retrieval, no pre-approval import and rendered nodes and edge paths. |
| Contracts and runtime | Both OpenAPI files validated. Export and import samples passed their schemas. Production Compose config with models passed. Live Prometheus token and latency series, Nginx smoke and eight healthy containers confirmed. |

Early runs rejected malformed or ungrounded drafts. Switching from model
paraphrases to positional labels, constraining source keys and providing
a compact example improved both models. The original preview minimap
overlapped a node and is now limited to the editable view. No inference
uses Python. The stack is running with the host override. Synthetic test
data remains in the local development volumes. Vite retains its bundle
and React directive warnings. Host Java reported a native DNS resolver
fallback without affecting calls.

The six other explicit styles have mocked coverage. Real-model semantic
quality across those styles, high-load behavior and the 2 OCPU VM have
not been evaluated. No hosted inference, cloud deployment or paid resource
was used. Automatic edits, semantic RAG and verification of source meaning
remain open. Next, evaluate additional prompts and improve revision-bound
change proposals without bypassing the review gate.

## Phase 2B · Browser workspace · 2026-12-13

**Implemented and verified on the local ARM64 stack.** The application is
available at [port 5173](http://127.0.0.1:5173). The original read-only map is
available at [diagnostics](http://127.0.0.1:5173/#/platform).

### Delivered

- React, TypeScript, Tailwind, XYFlow, ELK, TanStack Query and Zustand power
  a responsive [workspace](docs/workspace.md) with locally served Inter,
  light and dark themes, keyboard controls, dialogs and unsaved-edit warnings.
  See the [landing page](docs/images/landing.png) and [editor](docs/images/workspace.png).
- Registration, login, isolated demo access, project and architecture management,
  search and filters, graph editing, grouping, layout, import/export, optimistic
  saves, version comparison, health validation and Markdown export.
- Full-text uploads and status checks use a new GET collection in knowledge-service
  with project authorization, owner predicates, pagination and OpenAPI definitions.
  Activity replays authenticated job progress. No new model integration.
- User preferences persist locally. The access token and recent job IDs remain
  in tab session storage. Demo access uses random credentials. The development
  stack retains synthetic records created by demos and browser tests.

### Verification

| Check | Result |
| --- | --- |
| `npm test` and `npm run build` | 11 Vitest cases passed. Strict TypeScript and Vite production builds passed. |
| `PW_CHANNEL=chrome E2E_BASE_URL=http://127.0.0.1:5173 npm run test:e2e -- --workers=1` | Seven Playwright scenarios passed against Nginx. Verified mobile navigation, preview templates and theme, registration and login, project creation, indexing, drag and drop, grouping, undo/redo, layout, saving, analysis, SSE transitions, comparison, history, documentation and imported references. Two tabs produced a real 409 and the losing draft exported successfully. The diagnostic outage test intercepts one status endpoint. |
| `mvn -o clean verify -DwithDocker=true` with an isolated cache | 26 Java tests passed with zero skips. |
| `scripts/integration.py` | All ten isolated Compose groups passed, including document-list ownership denial and indexing status. Removed only the disposable integration volumes. |
| OpenAPI and Docker | Both OpenAPI documents validated. Built frontend, gateway and knowledge images. Smoke checks passed at ports 5173 and 8080. All eight persistent containers healthy after restoring the default origin policy. |

A login form remount and a mobile menu that intercepted clicks after canceling
navigation were corrected during testing. The temporary Vite server was stopped.
Vite reports a bundle size warning for the initial chunk and a React compiler
directive warning. No hosted CI, cloud deployment, physical-device test,
formal accessibility audit or performance benchmark was performed.

### Remaining scope

The AI assistant, semantic retrieval, proposal generation, citation verification,
failure simulation and advanced audits are explicitly unavailable. Comparison
and Markdown export run in the browser. The application shows imported
decisions and proposals. Branch management, restore and full decision editing
remain future work. No Git remote exists, so the optional GitHub URL defaults
to the GitHub home page. See [the implementation plan](IMPLEMENTATION_PLAN.md).

---

## Phase 2A · Structured architecture graphs · 2026-12-13

**Implemented and verified locally.** The existing ARM64 Compose stack received
the additive V5 migration. The service map stays read-only. Graph editing is
available through the authenticated gateway and [API guide](docs/graph-api.md).

### Delivered

- Architecture-owned Java domain records and typed JSONB graphs with UUIDs,
  14 component categories, five communication modes, dependency and failure
  policies, groups, layout, evidence links, decisions and proposal metadata.
- Project and architecture CRUD, search, individual node, edge and group
  edits, whole-graph replacement, validation, version reads and import/export.
  Graph validation checks limits, membership, configuration, references and
  duplicate IDs. Iterative traversal reports disconnected components as warnings.
- Immutable versions on main, optimistic locking, historical projections for
  the existing analysis worker and a transactional outbox. Deletion hides
  resources and preserves history. See [ADR 0006](docs/adr/0006-structured-graph-revisions.md).
- Extended gateway allowlists, CORS and OpenAPI. Added [sample input](demo-data/orders.json),
  a graph demo and new database and end-to-end regression checks. No new
  dependency, model runtime or AI engine changes.

### Verification record

| Check | Observed result |
| --- | --- |
| `mvn -o clean verify -DwithDocker=true` with isolated cache | 26 passed, zero skips. Gateway 5, architecture 12, AI 5 and knowledge 4. Includes five Java graph algorithm tests and four new PostgreSQL Testcontainers tests. |
| Concurrent writers | Synchronized two real transactions after reading revision zero. One committed and one returned 409. Exactly two versions, projections and events remained including the original. Confirmed persistence, rollback and denied cross-owner and wrong-project access. |
| Independent Maven packaging and Docker | Gateway and architecture packaged individually. Compose built all service images. Local stack passed both smoke entry points. |
| `scripts/integration.py` | All ten groups passed in an isolated Compose project. Exercised CRUD and every element type, imported document equality, authorization, search, history, stale writes, graph errors, empty and nonempty analysis, eight event types against v1, recovery and quota checks. Test volumes removed. |
| `./scripts/demo.py --graph` and `./scripts/demo.py` | Verified export equality, disconnected warning, stale-edit 409 and successful analysis of both isolated UUIDs. Legacy graph still reported `orphan`. Both demos left synthetic development records. |
| Contracts and UI | Both OpenAPI documents validated. The integration run checked an actual graph response against OpenAPI. Five Vitest cases, the Vite build and two Playwright cases against Nginx with installed Chrome passed. |

The first startup exposed an obsolete Jackson enum property. Moving it to
the Jackson 3 enum settings fixed startup. The longer integration suite
initially exhausted its shared actor's quota during broker recovery. Graph
tests now use a separate principal. Recovery waits for the durable state
before checking HTTP. Quotas were unchanged. The final run passed.

### Remaining work

Graph storage uses bounded full snapshots with a single main branch.
Validation issues are derived on read. Evidence references are opaque and
unverified. Interactive editing, branch management, diff and merge workflows,
ADR lifecycle, citation resolution and simulation remain on the roadmap.
No hosted CI, cloud deployment or sustained-load benchmark was run. Next
connect the authenticated editor to the [graph API](docs/graph-api.md).

---

## Phase 1B · Backend infrastructure · 2026-12-12

**Implemented and tested locally on Linux ARM64 containers.** The default
Compose stack now runs the secured `platform` profile. Eight long-running
containers were left running on loopback after verification. The one-shot
database bootstrap exited successfully. The earlier five-container setup
and its limitations are recorded below for historical context.

### Delivered

- The gateway validates signed JWTs, propagates correlation IDs, enforces a
  configurable origin allowlist, bounds request bodies, checks atomic Valkey
  quotas and proxies authenticated server-sent events. Downstream services
  independently validate tokens and enforce project and resource ownership.
- Architecture owns accounts with salted PBKDF2 hashes, RSA signing, projects,
  immutable snapshots and a graph analysis worker. AI orchestration owns jobs,
  deadlines, durable progress and draft validation. Knowledge owns plain-text
  documents and their PostgreSQL full-text indexes.
- A single cluster hosts `architecture_db`, `ai_db` and `knowledge_db`.
  The upgrade renamed the original two databases in place, retained histories
  and added the third. Every application role has a distinct password and
  exclusive access to its own application database. Only knowledge has vector.
- Docker DNS and bounded REST permission checks connect the services. RabbitMQ
  delivers versioned events using durable queues, publisher confirmations,
  retries, transactional outboxes, idempotent inboxes and dead-letter queues.
  See [the delivery contract](contracts/events/README.md).
- Added the production port override, optional monitoring and models profiles,
  a credential initializer, a local API demo and a disposable integration suite.
  Updated OpenAPI, architecture, CI and [operations](docs/operations.md).

### Verification record

| Check | Observed result |
| --- | --- |
| `mvn -o clean verify -DwithDocker=true` with a populated isolated cache | 17 passed, zero failures or skips. Gateway 5, architecture 3, AI 5 and knowledge 4. Includes JWT rejection cases, simulated model outputs and three real Testcontainers database checks. |
| Independent Maven packages and Docker builds | Packaged each service with `mvn -o -f services/<module>/pom.xml package -DskipTests` after the full run. Built all four Java images and Nginx with the React bundle. |
| `scripts/integration.py` in its own Compose project | All nine groups passed. Confirmed refused cross-database logins, Flyway, vector scope, DNS, downstream JWT checks, CORS, correlation, declared and chunked size limits, login and ownership with two users. A foreign user could not access the other user's project, job, stream or document. |
| Asynchronous workflows in the same suite | Verified analysis, replay through Nginx, disabled-generation failure and document indexing. Seven observed event types matched the v1 schema. Checked publisher confirms, duplicates, rollback, poison messages reaching a DLQ, outbox recovery after a real broker outage, persistent quotas across a gateway restart and fail-closed behavior when Valkey stopped. Disposed of test volumes. |
| `./scripts/smoke.py` and `./scripts/demo.py` | All four identities available through both local entry points. The live demo progressed from QUEUED through RUNNING to SUCCEEDED with three nodes, one edge and `orphan` isolated. It left synthetic records in the development databases. |
| Telemetry and topology | All four Prometheus targets up, Grafana healthy, collector received spans. Matched the supplied W3C trace and correlation ID in gateway and downstream logs. Checked Compose models and observability configuration and verified the production override publishes only Nginx on loopback. Stopped the optional monitoring stack after tests. |
| Frontend and static checks | Five Vitest cases, production build and two Playwright cases using local Chrome against Nginx passed. Both OpenAPI documents validated. The workflow passed actionlint. Updated dependency and resource inventory. |

### Remaining work

- Live Qwen and MiniLM inference, embedding retrieval, full RAG, graph editing
  and richer history remain open. The UI is still a service map. No model
  weights were pulled. Only the failure path and simulated outputs were tested
  for generation.
- The local stack trusts a private broker account. TLS, secret rotation,
  account recovery, backup restoration and sustained two-OCPU load testing
  remain deployment work. No hosted GitHub Actions run, cloud provisioning
  or public deployment took place.
- Next, connect the editor to authenticated graph reads and writes and add
  concurrency checks. See [the phase plan](IMPLEMENTATION_PLAN.md).

---

## Phase 1 · Foundation · 2026-12-12

**Status — implemented and verified locally.** Git was initialized on `main`
in the existing workspace. IntelliJ metadata was preserved and ignored. No
remote, hosted deployment or paid resource was created.

### Delivered

- Four Java 21 Spring Boot modules and standalone non-root images, with a Maven
  parent, independent service configurations and GET-only status contracts.
- Spring Cloud Gateway routes, Spring Security denials, Resilience4j timeouts
  and failure responses. Management probes are separate from service identity.
- Opt-in PostgreSQL with two application databases and logins, Spring Data JPA
  configuration, Flyway schema creation and a pgvector type check. No domain
  tables or graph persistence yet.
- Spring AI chat and embedding clients, with automated pulls disabled. Separate
  Compose options for infrastructure and monitoring.
- A read-only React and TypeScript service map with ELK layout, XYFlow, Tailwind,
  TanStack Query and Zustand. Reachability and versions come from the gateway.
- Two OpenAPI 3.1 contracts, four initial ADRs, durable project instructions,
  requirements, roadmap, cost and license review, setup scripts and public-only CI.

### Verification record

The local host was Apple Silicon with Java 21, Maven 3.9.8, Node 22.23.1 and
npm 10.9.8. Docker ran Linux ARM64. Maven used a project-local cache and a
clean settings file to isolate verification from personal repository settings.

| Check | Observed result |
| --- | --- |
| `mvn clean verify -DwithDocker=true` | 14 passed, zero skips. Gateway 4, architecture 3, AI 3, knowledge 4. Includes real HTTP listeners, Mockito request checks, denial and outage cases, client selection and two Testcontainers migrations. |
| `mvn -o verify` with populated cache | 12 passed, only the two explicitly gated database tests skipped. |
| `mvn -o -f services/<module>/pom.xml package -DskipTests` | Each module packaged independently after the full test run. Each Dockerfile also packaged its service from the parent plus that module alone. |
| `npm ci --ignore-scripts`, `npm test` and `npm run build` | Lockfile install, five Vitest cases, TypeScript and production bundling passed. npm reported zero known vulnerabilities during install. |
| `PW_CHANNEL=chrome npm run test:e2e` | Two Playwright scenarios passed with the Vite preview and again with `E2E_BASE_URL=http://127.0.0.1:5173` against Nginx. Desktop selection and mobile refresh were exercised. The mobile outage response is intercepted by the test. |
| Compose configurations and `scripts/smoke.py` | Base stack and database overlay ran. Gateway and Nginx returned all four expected identities. Disallowed methods and paths returned 403 problem responses. Both Compose configurations passed `config --quiet`. |
| Real outage | Stopped AI orchestration. Its route returned 503 while knowledge still returned 200. Restarted the minimal stack and verified all four routes. |
| Database isolation | PostgreSQL `has_database_privilege` showed each application role could connect to its own application database and could not connect to the other. |
| Optional dependencies | Valkey returned PONG. A first RabbitMQ diagnostic during startup encountered an Erlang cookie permission problem. After restart, checks under the broker user reported a successful ping and a fully booted node. |
| Monitoring | Prometheus reported four targets up. Grafana's health API returned a healthy database. The OpenTelemetry collector reported received spans. |
| Static checks | Both contracts passed `openapi-spec-validator` 0.7.2. The workflow passed checksum-verified actionlint 1.7.12. Reviewed dependency license metadata and Linux ARM64 manifest indexes. |

### Limitations and next work

- The downloaded Playwright headless shell stalled on screenshots on this Mac.
  The passing runs used installed Chrome through Playwright. GitHub Actions was
  linted locally and has not run on a hosted runner.
- Third-party warnings remain for Spring Cloud's collection validation
  annotations, Mockito's dynamic test agent and a React compiler runtime
  directive during Vite bundling. They did not fail the checks.
- Ollama's Linux ARM64 manifest and the two model manifests were checked.
  No model was downloaded, loaded or evaluated. There is no RAG, job consumer,
  cache client, product editor, user identity or write API yet.
- No Oracle VM, full-load resource test, production hardening, backup restore,
  Grafana dashboard or end-to-end trace correlation was verified. See
  [cost and license scope](COST_AND_LICENSES.md).
- The base five-container stack was left available on loopback. Optional
  containers were stopped. Local `.env` and database and broker volumes were
  retained. Use `docker compose down` to stop the demo.

**Next phase** — add project authorization and the smallest validated graph
round trip through the architecture service and editor. See
[the phase plan](IMPLEMENTATION_PLAN.md) before expanding scope.
