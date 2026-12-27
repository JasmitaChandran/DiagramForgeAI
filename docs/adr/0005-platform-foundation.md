# ADR 0005 · Ownership, durable work and authenticated delivery

**Accepted on 2026-12-12.** Updates [ADR 0002](0002-database-ownership.md)
and [ADR 0004](0004-local-first-runtime.md) for the backend infrastructure phase.

## Context

Asynchronous jobs must survive restarts and stay private. The previous
read-only runtime had no identities, AI storage or event guarantees.
Introducing an external identity service would increase the footprint.

## Decision

Architecture signs short-lived RS256 tokens and owns account and project data.
All services check signatures locally. A protected resource query outside
architecture delegates an immediate ownership check over REST using the same
token. Docker DNS resolves the service. The newly persistent AI service owns
only job metadata, input and results. No graph or evidence tables move to it.

Use `architecture_db`, `ai_db` and `knowledge_db` in the same cluster, with
separate logins. Reserve pgvector for knowledge. Start the broker and Valkey
with the application. Keep models and observability optional. Share build-time
transport code, never domain objects or persistence models.

Publish from a transactional outbox, deduplicate at consumption and persist
progress independently of SSE connections. Keep external calls bounded.
Do not retry mutating HTTP requests. Make a stopped limiter or unavailable
ownership authority deny access.

## Consequences

Resource authorization is current and makes a REST round trip. A temporary
architecture outage prevents job and document access. Generation and analysis
are asynchronous and can fail after acceptance. Outbox tables, retained
progress and dead letters require monitoring, backup and future retention
policies. The local design relies on a trusted private Compose network.
