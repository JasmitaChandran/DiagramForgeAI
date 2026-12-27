# Modify an architecture and inspect its impact

Enable the [local Ollama runtime](generation.md#local-runtime). Open a saved
architecture, save any canvas edits, and choose **AI assistant → Modify with AI**.
In the included demo, try **Add Redis caching to Order Service**. The separate
[recorded request](../demo-data/change-review.json) uses a Template Service.

1. Describe one change and name its target. Choose **Propose changes**.
   See actual job stages under **Job activity**. You can cancel a running job.
2. Compare the original and proposed diagrams. Green additions appear on the
   right, red removals on the left and amber modifications on both. Open
   **Inspect patch** to see original data and exact replacement fields.
3. Deselect a decision or independent retry policies. The server validates
   the subset and recomputes the preview and impact without another model call.
   A cache needs its link. Broker migration includes the protocol changes.
   These linked operations stay together. The optional new decision describes
   the complete request, so including it selects the full patch.
4. Review the dependency paths and operational checks. The separate
   **AI interpretation** section describes the whole request, even when
   reviewing a subset. Open a citation to inspect the authorized source.
5. Choose **Accept selected changes → Save new version** or **Reject proposal**.
   A stale proposal requires a fresh request on the latest saved graph.
   Neither a preview nor rejection changes the graph.

![Comparison, operation selection, paths and AI notes](images/change-review.png)

## Supported scope

| Example | What the proposed patch does |
| --- | --- |
| Add Redis caching to Template Service. | Adds a cache and an optional RESP dependency with fallback. The generic cache choice defaults to Valkey. |
| Replace RabbitMQ with Kafka. | Keeps the broker UUID, updates its technology and changes protocols on incident links. Review existing broker-specific configuration separately. |
| Separate Authentication Service from User Service. | Moves recognized authentication responsibilities, adds a delegation responsibility and creates a required HTTPS call to the new service. Review the responsibility split. |
| Introduce retry and dead-letter queue mechanisms. | Updates asynchronous and event-driven links. Name a component to narrow the scope. Without a specified count the proposal uses three retries after the first delivery. |
| Remove the shared database. | Explicitly removes incident links and the database node. Removes its ID from scoped decisions and supersedes active ones. Multiple matching databases need a more specific request. |
| Add a circuit breaker between Template Service and User Service. | Proposes a 50% failure threshold and a 30 second open interval on the existing directed synchronous call. |

These changes affect the model of the system. They do not provision services,
alter live queues, migrate data or remove an actual database. Review default
values and follow-up work before implementing the design. Automated conflict
detection covers a limited vocabulary for messaging requirements. A citation
identifies the supporting excerpt and still requires human review.

## Decision conflicts

The [decision memory](history.md) supplies relevant accepted decisions to
the v5 modification prompt. The architecture service checks the canonical
base even if knowledge is unavailable. If `decisionConflicts` is nonempty,
inspect the linked decision, affected assumption and revised rationale.
Approval requires every operation and every conflicting ID in
`acknowledgedDecisions`. Rejection leaves the active decision untouched.
The evidence-only retry review flags overlapping accepted policies and
directs the user to resolve the policy before editing.

## HTTP lifecycle

Use the gateway and the same owner bearer token throughout. Paths are relative
to `/api/v1/projects/{project}`. [OpenAPI](../contracts/openapi.json) defines
the request and response schemas.

| POST path | Body | Success |
| --- | --- | --- |
| `/jobs/modify` | `architectureId`, `baseVersionId` from the head, zero-based `revision`, single-line `requestedChange` up to 1,000 characters | 202 with job ID |
| `/architectures/{id}/proposals` | `jobId` of a successful change job | 200 with stable proposal, original, candidate, selected operation IDs, impact and issues |
| `/architectures/{id}/proposals/{proposal}/preview` | `operationIds` | 200 with updated review |
| `/architectures/{id}/proposals/{proposal}/accept` | `operationIds` and any required `acknowledgedDecisions` | 200 with the new architecture head |
| `/architectures/{id}/proposals/{proposal}/reject` | Empty | 204 |

Follow `GET /jobs/{id}/events` and inspect `GET /jobs/{id}` before opening
a review. The job ID doubles as proposal ID. Reopening a pending review returns
the same operations with the full selection. The service accepts a nonempty
selection of unique IDs drawn from that proposal. Clients cannot supply patch
bodies. Rejection closes the review. Neither a closed review nor a stale head
can be applied, even on a retried HTTP request.

An owner mismatch returns 404. A stale or resolved proposal returns 409.
A structurally invalid selection, failed graph validation or unresolved
requirement conflict blocks application with 422. If there are too many
candidate targets, name components explicitly. At most 24 choices go to the
model. A model abstention ends the job with `NO_MATCHING_CHANGE`. Malformed
model data allows one schema repair before `INVALID_DRAFT`. Inference is
optional and the lightweight stack reports `MODEL_DISABLED`.

## Reading the impact report

An edge points from a caller to its dependency. Java compares elements by
UUID. Changed nodes and both endpoints of changed edges form the direct set.
For each revision, a reverse breadth-first search finds additional callers.
Forward traversal identifies downstream exposure separately. A visited
map stops cycles and stores one shortest path per reachable node and direction.
The paths follow the real call direction. Searching each version independently
prevents a path from combining retired edges with new ones.

For the recorded cache addition, Template Service and its cache are directly
affected. The reverse search finds **Web App → API Gateway → Template Service**.
The original database remains a downstream dependency. A removed, redirected
or protocol-incompatible link appears as potentially broken. The report also
lists changed decisions, decisions attached to affected nodes, infrastructure
and rule-based security and reliability checks. These are design review
prompts. The analyzer has no telemetry or deployment access.

## Reproduce locally

Run from the repository root against the model-enabled development stack.
The script registers two synthetic accounts, imports six diagrams, indexes a
delivery requirement, checks ownership and preview equivalence, and saves
the Redis review to `demo-data/change-review.json`. It leaves synthetic
project data in the local deployment. The browser test uses its own demo.

```sh
node scripts/evaluate-changes.mjs
cd frontend
E2E_BASE_URL=http://127.0.0.1:5173 E2E_OLLAMA=true npm run test:e2e -- --workers=1 e2e/modify.spec.ts
```

See [ADR 0009](adr/0009-reviewed-patches.md) for the concurrency and trust boundaries.
