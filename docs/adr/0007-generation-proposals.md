# ADR 0007 · Local generation with explicit graph creation

**Accepted on 2026-12-15**. Extends [ADR 0003](0003-local-ai-and-evidence.md).

## Decision

Generate a proposed **new** architecture. The signed caller submits a project
request. Capture a bounded snapshot of matching indexed excerpts during that
request, while the bearer token is available. The asynchronous worker can
classify requirements and construct the design without storing credentials or
sending the model any authorization headers. Source labels are local to one
request. Java resolves each label to the retrieved record and assigns UUIDs.

Use native Ollama JSON Schema decoding for both model calls and independent
Java checks for shape, bounds, references, style and uniqueness. The model
receives no tools, SQL access or write capabilities. Permit one corrective
regeneration per stage. Never replay raw output as privileged instructions.

Commit the RabbitMQ inbox receipt and READY transition together. A single
worker claims pending work via PostgreSQL. Keep inference outside transactions
to let progress, expiry, cancellation and unrelated events proceed. Persist
the final job and enqueue a v1 completion projection or failure atomically.
Keeping the compact v1 event protects existing consumers and avoids replicating
document excerpts, user text and generated prose into broker storage.

Only the user-initiated architecture import writes a revision. The browser
previews the additions to an empty graph, asks for confirmation and submits the
displayed graph to architecture-service under the current identity. This is
a new resource with no base head. Any future modification to an existing head
must carry its base revision and present the actual change set.

## Consequences

Completed jobs retain model output, extracted clauses and evidence excerpts.
Dismissing a review clears the tab pointer. It does not delete job data.
The approval action is a normal authenticated creation request. A separate
approval ledger and replay-safe import key would be needed for audited approvals.
A crash after claiming work leaves the job subject to the existing deadline.
No automatic replay of a partially executed inference is attempted.
See [operation and verification](../generation.md).
