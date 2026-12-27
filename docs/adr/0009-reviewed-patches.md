# ADR 0009 · Review scoped patches against an immutable base

**Accepted on 2026-12-15**. Extends [ADR 0006](0006-structured-graph-revisions.md)
and [ADR 0008](0008-project-evidence.md).

## Context

A developer requesting a cache should keep existing layout, identities,
decisions and unrelated dependencies. Concurrent edits can invalidate a good
recommendation between inference and approval. The AI worker owns job data.
Only architecture-service has authority to update the graph.

## Decision

1. Use the existing authenticated generation queue and real progress events.
   Give the local model scoped choices and bounded source excerpts. Validate
   the answer against the v3 schema, offered choices and retrieved keys.
   An explicit abstention ends the job. Java resolves persistent identities.
2. Read the successful change job over authenticated REST before taking
   database locks. Bind the proposal ID to the job ID and store the compiled
   patch once in architecture_db. Keep the existing portable graph annotations
   separate. Additions contain whole typed elements, updates carry only changed
   fields and removals require explicit reference cleanup.
3. Permit independent choices by operation UUID. Enforce linked operations
   together, including protocol migrations and database reference cleanup.
   The optional decision describes the complete edit. Prevent applying this
   rationale to a subset. Recompute graph validity and impact for each preview.
4. Traverse directed and reversed adjacency lists separately for each graph.
   Use visited predecessors for cycle safety and reproducible shortest paths.
   Each search costs O(V + E) plus the size of the paths returned. Keep all
   graph findings independent of model prose.
5. Serialize acceptance and rejection on the proposal row. Compare the head
   UUID and optimistic revision, then apply the selected operations through
   the existing immutable append and outbox transaction. A stale or repeated
   approval returns a conflict. Keep the old version and require a fresh
   proposal after an intervening write.

## Consequences

A new natural-language edit family needs a tested compiler rule and prompt
option. Cached plans and proposals can retain authorized excerpts after
document deletion. Source lookup still requires current access. The initial
review depends on AI job availability. Once compiled, acceptance does not need
Ollama or another model call. No deployment or data-plane action follows from
a graph edit.
