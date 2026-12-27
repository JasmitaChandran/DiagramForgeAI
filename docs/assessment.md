# Architecture health and failure simulation

Open a saved architecture, then use **Workspace menu → Health report** or
**Failure simulation**. Both tools work on the default stack without model
weights. They read immutable snapshots. Neither tool contacts the components
in your diagram or creates a revision.

## Five-minute walkthrough

1. Choose **Try demo** and select **Orders DB** in the canvas. Open
   **Runtime metadata**. Enable deployment, set replicas to 2 and enable
   availability with active-passive redundancy. Enter **Checkout** as the
   business workflow. Save version 2.
2. Open **Health report**. Expand **Dead-letter handling** to see the
   affected links, rationale and recommended checks. Under **Scoring formula
   and rule settings**, set the fan-out ceiling to 1 and the dead-letter
   weight to 0. Apply the settings and inspect the changed rules. Restore the
   defaults to return to the initial report.
3. In **Failure simulation** select **Database Outage**, **Orders DB** and
   **One replica**. Pick v2 as the saved version and compare with v1. Run
   the simulation. The surviving replica in v2 leaves four components degraded,
   including the caller path from Web Client through API Gateway and Order
   Service. Those four states are unknown in v1. Its replica metadata is
   absent. Three other components remain operational in both versions.
4. Switch to **Whole component**. Now the target is unavailable even in v2.
   The modeled Checkout workflow is blocked. Expand affected connections for
   the dependency behavior, recovery options and mitigation advice.

See the [audit](images/audit.png), [comparison](images/simulation.png) and
[actual example responses](../demo-data/assessment.json). IDs are specific to
the synthetic run. A new demo creates fresh IDs.

## How to read the score

The score is a **design heuristic**. It has no calibration against production
reliability, traffic, availability or security outcomes. Review category
coverage alongside every score. A high score on a few known checks can
coexist with a large evidence gap.

Each rule is a Java strategy. A rule emits one check per applicable unit
such as a connection, component or synchronous group. A check can pass,
request review or remain unknown. The report lists review and unknown
findings with the affected node and edge UUIDs. It summarizes passes as a
count. A rule with a review takes precedence in the status column, even if
other checks are unknown. The Unknown filter also finds these mixed rules.

For an applicable rule with weight **w** and **n** checks, each check
receives **w/n**. Add these weights over all rules or just one category.

- **Score** = 100 × passing weight / (passing weight + review weight).
- **Coverage** = 100 × (passing weight + review weight) / total applicable weight.
- Unknown checks contribute only to the last denominator. Rules with no
  applicable units and rules disabled by zero weight contribute nothing.
- Round once to a whole percent. Zero assessed weight gives a null score,
  shown as a dash. Zero applicable weight gives zero coverage. The UI marks
  coverage below 50% as limited. This label does not change the score.
- Severity indicates review priority. It does not multiply the weight.

For example, one passing and one unknown check under weight 4 contribute
2 passing and 2 unknown. Another rule of weight 2 with one review makes the
score 50 and coverage 67%. The browser example has 17 assessed and 22 unknown
checks. Their weights give **82/100 at 42% coverage**.

### Rule catalog

All built-in rules currently use version 1.0. Architecture type is a report
setting. Unspecified uses structural evidence. Shared storage and fragmentation
are excluded for monoliths and modular monoliths. Other rules test the elements
present regardless of the chosen style.

| Rule ID | Category | Weight | What triggers review |
| --- | --- | ---: | --- |
| SYNC_CYCLE | Coupling | 9 | A synchronous strongly connected component with multiple nodes or a self-loop |
| SHARED_DB | Coupling | 6 | Access to one store from several microservices. Confirm actual write ownership separately |
| SINGLE_POINT | Reliability | 10 | A gateway or required fail-fast dependency with a single replica or explicitly absent redundancy |
| ENTRY_AUTH | Security | 10 | A relevant entry explicitly requires authentication but lacks enforcement |
| TIMEOUT | Reliability | 8 | A blocking link explicitly disables its timeout |
| RETRY | Reliability | 5 | A required replay-safe call or required asynchronous delivery permits a single attempt |
| REPLAY | Reliability | 9 | Multiple attempts on a declared non-idempotent operation |
| DLQ | Reliability | 6 | Required asynchronous delivery with no modeled dead-letter behavior |
| SYNC_CHAIN | Reliability | 8 | A chain of at least three required high or critical synchronous calls between distinct tiers |
| FAN_OUT | Scalability | 6 | An application service calls more than five distinct providers |
| FALLBACK | Reliability | 5 | Critical blocking calls fail fast without an alternative or cached response |
| TELEMETRY | Observability | 6 | An application component explicitly disables observability |
| TRANSPORT | Security | 9 | Explicitly unencrypted traffic or a plaintext protocol with no recorded protection |
| FRAGMENTS | Maintainability | 4 | At least four services each have a single responsibility and one synchronous neighbor |
| ISOLATION | Maintainability | 3 | No incoming or outgoing connection to another component |

Thresholds for fan-out, chain length and fragmentation, architecture type and
weights from 0 to 10 can be changed for the current report. They do not alter
the saved model. Scores are comparable only under equivalent settings and
evidence coverage. A missing timeout, retry policy, declared dead-letter
destination, idempotency flag or observability setting can leave a check
unknown. A gateway connection to an authentication service alone does not
prove enforcement. A database read does not establish who owns writes.

## Input metadata

Use **Runtime metadata** on a node and **Analysis metadata** on a connection.
Existing JSON imports remain valid. These optional inputs travel with the
saved graph and are editable in the workspace.

| Field | Meaning |
| --- | --- |
| Node deployment and availability | Replica count and NONE, ACTIVE_ACTIVE or ACTIVE_PASSIVE redundancy |
| Node configuration.authentication | ENFORCED, MISSING (required but absent) or PUBLIC (intentional public access) |
| Node configuration.observability | ENABLED or DISABLED |
| Node configuration.workflow or edge semantics.workflow | Name of a business function this element supports |
| Edge semantics.idempotent and encrypted | Explicit replay safety and transport protection |
| Edge semantics.timeoutDisabled and latencyMs | Explicitly absent deadline and baseline latency. A disabled timeout cannot have a numeric deadline |
| Edge semantics.transactionalOutbox | A durable publication handoff on an asynchronous or event-driven link |
| Edge semantics.cachedData | A usable cached response for this operation under the selected scenario |
| Edge semantics.alternativeEdgeId | A distinct optional link from the same source to another provider |

A parallel connection by itself does not prove that providers are
interchangeable. Removing a referenced alternative requires updating the
reference. Duplicating a selected subgraph remaps its internal alternatives.
Missing metadata is left unset. Do not add credentials to these fields.

## Scenario assumptions

- **Service, database, cache, broker or external API outage** removes the
  named component for the scenario. **One replica** removes one instance.
  A declared redundant deployment with survivors is degraded. A sole replica
  is unavailable. Missing evidence of failover yields unknown.
- **Network timeout** fails every attempt on the selected link.
  **Increased latency** adds milliseconds to the recorded baseline. Reaching
  the timeout counts as a timeout. An increment alone at least as large
  as the timeout is sufficient. Missing timing data can leave the result unknown.
- State describes the modeled operation under one sustained fault. An
  operational state means no modeled impact reached the element. An optional
  dependency, declared degradation, usable cache or available alternate can
  limit the caller to degraded. Required fail-fast calls can block a whole
  caller path. Unverified fallback or uncertain buffering is reported explicitly.
- A broker-to-consumer asynchronous link models event delivery toward the
  consumer. Other links propagate from provider to caller. An outbox can defer
  publishing, subject to capacity. Dead lettering alone cannot keep a producer
  operational during broker loss. Retries and circuit breakers influence
  recovery guidance and potential waiting time. No retry success or breaker
  trip is assumed. The displayed budget uses attempts × timeout plus
  (attempts − 1) × fixed backoff before other limits.
- Each workflow takes the worst modeled effect among its labeled elements.
  Explicit failure of the caller also affects its outgoing workflow.
  Unlabeled graphs report that business impact is unknown. The simulator
  does not infer business names or compute a global uptime percentage.
- Comparison reuses the exact same scenario, target UUID and failure scope.
  Both versions must belong to the same authorized architecture. A missing
  or incompatible comparison target is marked inapplicable. Identical names
  never substitute for a missing UUID.

## API and optional explanation

Use the [OpenAPI contract](../contracts/openapi.json) with an owner bearer
token. All paths below are relative to `/api/v1/projects/{project}`.

| POST path | Input | Output |
| --- | --- | --- |
| `/architectures/{id}/audit` | `versionId` and optional `settings` | HealthReport |
| `/architectures/{id}/simulate` | `versionId`, optional `compareVersionId` and one `scenario` | SimulationComparison |
| `/jobs/explain` | Architecture and version IDs with AUDIT, rule ID, finding index and settings, or SIMULATION, element ID and scenario | 202 and private job |

Enable [local models](generation.md#local-runtime) for **Explain with local AI**.
The service recomputes a single finding under the caller's permissions before
submitting a job. The model receives the subject, status, explanation and
recommendation. The graph, real IDs and credentials stay out of the prompt.
The optional output contains a possible consequence and improvement. Verify
the wording against the system. Schema validation and phrasing checks cannot
establish factual correctness. No model output participates in analysis, scoring,
state transitions or graph writes. The regular job polling, SSE and cancellation
APIs apply. Model-disabled deployments retain full access to both reports.
