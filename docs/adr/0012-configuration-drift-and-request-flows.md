# ADR 0012 · Configuration drift and proposed request flows

**Accepted on 2026-12-16.** Extends [ADR 0006](0006-structured-graph-revisions.md)
and [ADR 0010](0010-deterministic-assessments.md).

## Context

An uploaded configuration provides declarations and hints about dependencies.
A business workflow describes the ordered interactions the owner expects.
Runtime traces would be a separate source with its own provenance.

## Decision

- Parse bounded files in architecture-service using the existing pinned
  SnakeYAML version and local JSON and properties readers. Create a typed
  projection of the supported declarations. Ignore content outside that
  projection and keep raw uploads out of persistence.
- Compare the projection against one immutable intended version. Require
  deterministic mapping or an explicit owner choice. Classify by evidence
  strength. Keep startup order distinct from configured connections.
- Store a reviewed drift candidate against its base branch and version.
  Revalidate and use the normal commit transaction on approval. The same
  transaction records resolution. The project owner can reject stale proposals.
- Store workflows separately with immutable architecture references and
  optimistic workflow revisions. Validate directed edges for every path.
  Branches replace a main interaction and reuse its prefix. Reuse the
  existing failure simulator when a scenario is supplied. Generate Mermaid
  from the validated paths with safe aliases.

## Consequences

Both features work without a model server or a network connection from the
parsers. The typed observation omits dynamic values, and mappings may need
human input. Request flows can describe an asynchronous handoff where the
saved graph models that direction. Estimated step timings remain optional
user assumptions. These workflows carry no trace or deployment authority.
