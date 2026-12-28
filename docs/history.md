# Version history and decision records

Open **Try demo → Workspace menu → Version history**. All examples use
owner-scoped saved data. Branching, comparison, restoring and manual
decisions work without inference. [Local Ollama](generation.md) enables
the two AI workflows.

## Branch and compare

1. Choose **New branch**, enter `experimental`, then **Edit branch**.
   Choose **Branch here** on any earlier commit to start from that version.
   Branches share their starting snapshot and have independent revision counters.
2. Rename Core Service to Processing Service. Add a commit message in the
   editor and save. The branch badge opens the [timeline](images/timeline.png).
   **New commit** creates a named checkpoint of the current graph. Version
   name and description are stored as `label` and `notes`, independently of
   the diagram's name and description.
3. Switch to main and give the same service a different name. Open
   **Merge**, select the source branch, inspect the common ancestor and
   [choose the intended value](images/merge.png) for each disputed path.
   Preview does not move either head. Confirming appends one two-parent
   commit to the target. A concurrent edit requires a fresh preview.
4. Open **Compare versions** and choose any two saved UUIDs. Both diagrams
   support zoom and pan. Expand a changed field to see the old and new
   values. Filter by category. An unchanged identifier survives renames
   and moves.
5. Select **Restore** on a past commit. Review the source and destination
   and confirm the copy. The new version points to the previous tip and
   records the copied UUID in `restoredFromId`. Intervening commits remain
   accessible. Restoring an older acceptance changes the current ADR set.

![A rename shown on the original and merged diagrams](images/compare.png)

| Category | Examples |
| --- | --- |
| Structural | Added or removed nodes and edges, changed node type or endpoint |
| Configuration | Deployment, availability, timeouts, retry settings and metadata |
| Technology | Component technology |
| Communication | Protocol, communication mode or dependency type |
| Layout | Position, dimensions, group membership and canvas settings |
| Documentation | Display names, descriptions, responsibilities, evidence, decisions and proposals |

`layoutOnly` is true only for a nonempty diff made entirely of layout
changes. Array ordering of top-level elements has no effect. Lists inside
an element are compared as a unit. The merge walks both parents and uses the
unique common ancestor with no newer common descendant. It combines independent
edits, including separate fields of one node. Concurrent changes to a single
field, divergent additions with the same ID and deletion versus edit require
choices. Deleting a component while another branch introduces a reference
also requires review. Every merge passes through whole-graph validation.
Fix inconsistent choices or edit the source branch if the combined graph
still violates invariants. Criss-cross histories with multiple best bases
require a new branch from the intended common snapshot.

## Decision workflow

**Decision records** shows the current branch. Search text or filter status.
Use **New decision** for a manual record. Choose related components, open
**Source evidence**, search authorized documents and attach passages.
The record includes context, decision, rationale, alternatives, benefits,
trade-offs and constraints. **Revision history** shows each change with its
commit, branch and timestamp. Opening a source checks project access again.

- Save a proposal, revise it, then accept or reject it. An accepted
  record may be revised. **Supersede** creates an accepted successor and
  retires its predecessor together. Rejected and superseded entries stay
  available for inspection.
- On main, **Propose with AI** takes one saved component and a question.
  Spring AI sends bounded component text to the local model. A schema
  rejects extra fields, including status and identifiers. The draft stays
  in the job result until reviewed. The editor starts it as proposed.
- Only accepted decisions on main feed **Knowledge base → Accepted
  decisions**. A separate PostgreSQL full-text index records decision
  updates and withdrawals through RabbitMQ. A branch decision becomes
  searchable there when merged to main. Uploaded ADR files remain ordinary
  document evidence and do not set canonical status.

### RabbitMQ to Kafka

Create an accepted record titled **Use RabbitMQ** on the demo's Event Bus
with the rationale “Straightforward routing and work queues” and the
constraint “Preserve work queue behavior.” Open **Modify with AI** and
request “Replace RabbitMQ with Kafka.”

![Decision conflict against the accepted messaging policy](images/decision-conflict.png)

The [captured review](../demo-data/decision-review.json) comes from a
separate synthetic run of `scripts/evaluate-changes.mjs`. Its `after` graph
shows the outcome of approval, including the two new ADR statuses. The
original remains current until the approval transaction succeeds.

The job ranks indexed decisions and checks the current version for accepted
matches. Up to four short excerpts enter the v5 prompt. The server also
checks accepted decisions on the base graph, including while the index is
unavailable. It identifies the broker change and asks the reviewer to
revisit routing, work queues and delivery semantics. The replacement includes
benefits, risks and assumptions. Rejecting leaves the graph untouched.
Approving requires the entire affected patch and explicit acknowledgement
of each conflicting ADR. It stores the replacement as accepted, links its
predecessors and retires them atomically. Independent mandatory document
conflicts still block approval.

Conflict detection uses component scope and phrases for the six supported
[change intents](changes.md). It can miss paraphrases or flag compatible
design choices. Inspect the proposed rationale before accepting. AI changes
operate on main. Manual decisions and graph edits also work on branches.

## API and operations

Paths below extend `/api/v1/projects/{project}/architectures/{id}`.
The [OpenAPI contract](../contracts/openapi.json) defines the payloads.
All reads and writes require a verified owner. A commit carries `branch`,
`revision`, `message` and optional `label` and `notes`.

| Method and path | Behavior |
| --- | --- |
| GET `/timeline?offset=0` | Up to 100 commit headers across branches with author and parent IDs |
| GET or POST `/branches` | List heads or fork using a name and versionId |
| GET `/branches/{branch}` | Read a saved head |
| POST `/commits` | Append a checkpoint or edited graph |
| GET `/compare?from=…&to=…` | Compare two versions of this architecture |
| POST `/merge/preview`, POST `/merge` | Supply the target commit, source branch, both expected heads and a map of conflict paths to SOURCE or TARGET |
| POST `/restore` | Supply a commit and the versionId to copy |
| GET `/decisions` | Filter by branch, q and status |
| POST `/decisions` | Submit a commit, decision and create flag |
| GET `/decisions/{decisionId}/history` | List changes across branches relative to first parents, including removals |

At the project level, POST `/documents/decisions` takes query, topK and
an optional architectureId. POST `/jobs/decision` takes architectureId,
baseVersionId, revision, nodeId and question. Use the existing job and SSE
routes for progress. HTTP 404 hides inaccessible resources, 409 reports
stale heads or duplicate branches and 422 reports invalid choices or graphs.

Architecture V7 backfills accepted main decisions into the transactional
outbox. Knowledge V5 adds the index. Upgrade consumers and the shared binding
before publishing new events in a rolling deployment. Follow the
[delivery guide](../contracts/events/README.md) for parked messages.
The projection can briefly lag. Stored graphs are authoritative. Limits
remain 50 decisions and 120 KiB per graph including historical statuses.
