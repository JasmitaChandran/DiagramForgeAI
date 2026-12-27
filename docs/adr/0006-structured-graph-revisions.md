# ADR 0006 · Structured graph revisions

**Accepted on 2026-12-13.** Extends [ADR 0005](0005-platform-foundation.md).

## Context

A canvas edit can simultaneously change nodes, directed edges, layout and
decision references. Concurrent saves must avoid overwriting a collaborator's
work. The existing analysis protocol accepts immutable IDs and a compact
node and edge projection.

## Decision

Use Java records and an architecture-owned JSONB graph per committed version.
Keep owners, projects, architectures, parent links and branch heads relational.
Validate the candidate across all collections before changing the main head.
Use the same version UUID for the compact snapshot projection. Write the
version, projection, branch update and outbox event in one local transaction.
Preserve pre-existing snapshots without assigning invented node identities.

A graph writer reads the branch counter, then updates only a matching revision.
An unsuccessful compare-and-set aborts the whole transaction. A project lock
shared by writers serializes deletion with saves. Access predicates use the
signed owner and active project at the database boundary.

## Consequences

Atomic imports and restoration of layout are straightforward. Each edit
writes a full bounded graph. Search scans current documents inside one project.
High-frequency drag events should be coalesced into a single save. Reassess
storage growth, indexing and retention after measuring real usage. The initial
branch is main. Branch creation, merging, visual comparisons and proposal
execution remain separate work. See [the graph API](../graph-api.md).
