# ADR 0008 · Project evidence and bounded model review

**Accepted on 2026-12-15**. Extends [ADR 0007](0007-generation-proposals.md).

## Context

The small deployment has one PostgreSQL cluster and local model capacity.
Evidence must remain attributable across reindexing and approved graph changes.
An authenticated upload can still contain malicious content or bad requirements.

## Decision

1. Keep originals, extracted text, embedding provenance and chunk indexes in
   knowledge_db. A hash identifies duplicate bytes within the authorized project.
   A changed upload under the same filename creates a new document UUID and
   revision. Stable chunk locators include document identity, ordinal and text hash.
2. Deliver indexing work through RabbitMQ with the existing transactional
   outbox and inbox. Parse in a short-lived memory-limited JVM. Compute vectors
   outside database transactions. Atomically replace the scoped index only
   for a live attempt. Retain manual reindexing as the recovery path.
3. Use PostgreSQL GIN full-text search and exact filtered pgvector cosine
   search. Fuse ranks to avoid calibrating unrelated raw scores. Exact vector
   scans suit the current small collections. Benchmark scoped recall, latency and
   memory before adding an approximate index.
4. Authorize retrieval while the user token is available. Pass a bounded set
   of untrusted excerpts to AI over HTTP. The model sees temporary keys and
   quotations. Only application code maps these to source IDs. Store results
   privately and exclude document text and credentials from broker messages.
5. Scope the first saved-architecture changes to delivery citations, retry policy
   and proposed decisions. Java calculates attempts. A separate optional model
   review chooses a source and one of four operational risks. Java supplies the
   corresponding mitigation. Only a human-approved graph write creates a revision.

## Consequences

A missing or incompatible embedding model can leave indexing failed until
reindexing. Lexical mode supports low-resource operation. Existing graph references
cannot confer document access. Deleting an upload removes its original and chunks.
Already completed proposals can retain excerpts as historical records. General
semantic entailment and arbitrary natural-language patches remain separate work.
See [the knowledge guide](../knowledge.md) for configuration and verification.
