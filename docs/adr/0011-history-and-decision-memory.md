# ADR 0011 · Branch history and architectural decision memory

**Accepted on 2026-12-16.** Extends [ADR 0006](0006-structured-graph-revisions.md),
[ADR 0008](0008-project-evidence.md) and [ADR 0009](0009-reviewed-patches.md).

## Context

A decision can apply to one experiment and be obsolete in another. A restore
must bring back the decisions, component references and evidence associated
with the chosen design. An asynchronous search projection can lag behind
an approved change.

## Decision

- Keep ADRs in the immutable graph owned by architecture-service. A decision
  UUID identifies the record. The enclosing version UUID identifies the
  revision. Expose changes relative to the first parent and keep both merge
  parents. The existing embedded title, rationale, status and component links
  remain readable. Optional fields preserve older imports.
- Make version rows append-only. Compare named graph collections by UUID and
  merge their fields against the unique best common ancestor. Explicit
  resolutions choose a side at each conflicting path. Recompute inside the
  transaction after locking both branch heads in name order. A restore copies
  a saved snapshot into a new child of the current head.
- Publish accepted decision changes for main in the graph transaction.
  The knowledge service maintains a separate project-scoped PostgreSQL text
  index. Retain a revision watermark even after removing content. This keeps
  old messages from reviving a retired record. The UI labels the projection
  and links to the canonical decision view.
- Search the index during modification and resolve hits against the authorized
  immutable graph. Also check directly related and matching decisions on that
  graph. Only accepted records qualify. A server-side review checks all
  applicable records independently of model context limits. Explicit
  acknowledgement, changes, retirement and replacement share one transaction.

## Alternatives and trade-offs

An independent ADR table with its own mutable head would require coordinating
two histories on every branch and restore. A document upload per decision
would duplicate evidence and make withdrawal depend on document processing.
Embedded records consume the existing graph size budget. Text retrieval works
without an embedding model but can miss synonyms. Rules target the supported
edit vocabulary. A person still evaluates the meaning of each decision.

## Consequences

Comparison is independent of array order. Competing changes to lists require
a whole-field choice. Multiple best merge bases return a validation error.
Large histories cost more to traverse. The current approach fits bounded
portfolio graphs and can later move ancestry indexing into a dedicated
projection. [The workflow guide](../history.md) covers review and recovery.
