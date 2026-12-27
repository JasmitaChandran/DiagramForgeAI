# ADR 0002 · Database ownership on a small host

**Accepted on 2026-12-12**

## Context

A shared table model could let indexing changes bypass architecture invariants.
Two full PostgreSQL servers add resource overhead on a 12 GB machine.

## Decision

Run one PostgreSQL cluster with distinct `architecture` and `knowledge`
databases. Revoke public connection access to both and grant each login
access only to its own application database. A bootstrap role installs
pgvector in knowledge. Services own their Flyway histories and migration files.
JPA validates schema mappings. The gateway and AI service have no database
credentials.

## Consequences

The two databases share a failure domain and compete for I/O. They can be
moved to independent hosts through environment configuration. There are no
cross-database joins, shared entity classes or distributed write transactions.
Future ADR indexes are rebuildable projections populated via contracts.
Bootstrap scripts run once on an empty volume. Subsequent schema changes need
versioned migrations and tested recovery.
