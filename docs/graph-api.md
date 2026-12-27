# Architecture graph API

Run `./scripts/demo.py --graph` from the root of a running local checkout.
It uses a disposable login, imports [the orders example](../demo-data/orders.json),
checks export equality, removes an edge, submits a stale edit and analyzes the
new revision. Like the original demo it leaves synthetic records in local storage.

The [OpenAPI 3.1 contract](../contracts/openapi.json) includes a complete
`GraphDocument` example. Authenticate with an access token from the existing
register or login API. Use `Authorization: Bearer <accessToken>` on every
request. The following paths are relative to `/api/v1/projects/{project}`.

| Path | Method | Behavior |
| --- | --- | --- |
| Project itself | GET, PUT, DELETE | Read, rename or soft-delete. Create and list via POST and GET on `/api/v1/projects`. |
| `/architectures` | POST | Supply `name` and optional `description` for an empty canvas on main at revision zero. |
| `/architectures?q=java&offset=0` | GET | At most 100 summaries, most recently saved first. Case-insensitive literal search across current name, description, node name, technology and component type. Omit `q` to list. |
| `/architectures/import` | POST | Create a new architecture from a schema version 1 document. |
| `/architectures/validate` | POST | Check a proposed graph without persisting it. Returns `valid` and `issues`. |
| `/architectures/{id}` | GET, PUT, DELETE | Read, replace metadata or soft-delete. An omitted description on PUT clears it. |
| `/architectures/{id}/versions/{version}` | GET | Read a structured immutable version by UUID. Use `parentId` to follow its lineage. |
| `/architectures/{id}/export` | GET | Export schema version, name, description and graph. Excludes accounts, ownership, revision history and job data. |
| `/architectures/{id}/graph` | PUT | Replace topology, groups, canvas, decisions and proposals together. Omitted optional collections become empty. |
| `/architectures/{id}/{collection}` | POST | Add one element. Use `nodes`, `edges` or `groups`. |
| `/architectures/{id}/{collection}/{element}` | GET, PUT, DELETE | Read, replace or remove the element at its UUID. PUT must retain the ID. |

The [revision API](history.md#api-and-operations) handles branches,
commits, merge previews, restores, semantic comparisons and ADR history.
Legacy graph endpoints operate on main. Use `/commits` with an explicit
branch and revision for edits on other branches.

The [proposal API](changes.md#http-lifecycle) applies a server-stored patch to
an existing version. Its request bodies carry operation IDs. The graph's
embedded `proposals` collection remains portable annotation data. A pending AI
review has a separate lifecycle and stays out of export files.

Edges can carry a `circuitBreaker` on a synchronous link. Its
`failureRatePercent` ranges from 1 to 100 and `openIntervalMs` from 100 to
3,600,000. A `deadLetterQueue` name requires DEAD_LETTER failure behavior on
an asynchronous or event-driven edge. Both fields are optional.

The [assessment API](assessment.md#api-and-optional-explanation) accepts
version UUIDs for audits and simulations. Optional edge `semantics` carry
idempotency, encryption, timeout policy, latency, outbox, cached responses,
workflow names and alternative edge IDs. The validator requires an alternative
to use the same source and another target over an optional link. It rejects
contradictory timeout settings and outbox flags on blocking edges. See
[metadata](assessment.md#input-metadata) for the node configuration keys.

## Editing safely

1. Read the current architecture. `branch.revision` is a counter, `branch.headId`
   is the UUID of the current immutable version and `version.graph` contains
   the editable JSON. A project has a separate `revision` for its own metadata.
2. Supply `?revision=0` on the first mutation of an existing architecture.
   Use the latest counter on every subsequent edit, including element additions
   and deletion. A successful graph edit returns the full updated architecture.
   Project edits use the project counter. Creates and imports need no counter.
3. A stale counter returns 409. Reload and reconcile changes before resubmitting.
   A missing counter, malformed JSON, unknown field, bad enum or malformed
   individual DTO returns 400. A missing, deleted or foreign resource returns
   404. A graph failing semantic validation returns 422 with `issues`. The
   gateway returns 413 for oversized requests. Errors carry `correlationId`.
4. Submit `branch.headId` as the `versionId` of an ANALYSIS job to inspect the
   exact revision. Analysis counts and isolated IDs operate on its compact
   projection. Empty drafts can be saved and exported. An analysis of an empty
   draft ends in `EMPTY_GRAPH` because successful analysis requires a node.

## Data rules

- Supply UUIDs for graph elements. One namespace per graph covers nodes,
  edges, groups, decisions, proposals and individual citation IDs. Different
  graphs may reuse these IDs, which makes exported graphs portable.
- A node belongs to zero or one group through `groupId`. Canvas and group
  coordinates are absolute. Group membership does not add graph edges.
  To move a group with its contents, submit updated positions in one bulk
  replacement. The default viewport is (0, 0) at zoom 1 with MANUAL layout.
- Removing a node removes its incident edges. Removing a referenced group
  or leaving a decision or proposal with a missing node fails validation.
  Change those references in the same bulk replacement.
- All edges are directed. Cycles, self-dependencies and parallel edges with
  different IDs are permitted. An iterative breadth-first traversal visits both
  directions to check weak connectivity. The warning lists the first node
  encountered in each component in input order. Empty and single-node graphs
  have no disconnection warning. Traversal takes O(V + E) time and space.
- A dead-letter failure mode requires asynchronous or event-driven communication.
  Multiple attempts require positive backoff. Active redundancy with a declared
  deployment requires two or more replicas. Configuration is a bounded flat
  map of string values. Keep secrets out of metadata and graph exports.
- At most 100 nodes, 300 edges, 50 groups, 50 decisions and 50 proposals fit in
  one graph. The normalized graph must fit in 120 KiB of UTF-8 JSON. The gateway
  also bounds the entire request at 128 KiB by default. Send compact JSON for
  large documents. Individual fields and numeric ranges appear in OpenAPI.
- Evidence references retain opaque document UUID, source revision and chunk
  identifier on both components and decisions. A [citation lookup](knowledge.md)
  checks project ownership again. Graph import accepts historic opaque IDs
  and does not attest their provenance. The sample uses a
  fictional reference. Decisions and proposals are versioned metadata.
  Accepted main decisions update the asynchronous knowledge index.

Deleting a project hides its architectures, legacy snapshots and downstream
job and document routes. Deleting an architecture hides its structured versions
and projections. These actions preserve stored history. A project-level job
already completed remains part of that project's job history while the project
is active. No service deletes another service's data.
