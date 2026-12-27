# ADR 0014 · Admission, report caching and local telemetry

**Accepted on 2026-12-18.** Extends [ADR 0005](0005-platform-foundation.md)
and [ADR 0010](0010-deterministic-assessments.md).

One local inference worker can receive more work than its deadline permits.
Worker concurrency alone does not bound the persisted backlog. All generation
entry points use one transaction-scoped advisory lock to check active rows
before inserting a job and its outbox row. Analysis remains independently
available during generation saturation. The cap does not predict wait time.
The local deployment runs one generation worker.

Cache default audit results under owner, project, architecture, immutable
version and cache schema. Reauthorize and load the active snapshot before
lookup. Match settings and rule definitions, including rule versions, on
reads. A new revision uses a different key. Old reports expire in five minutes.
Increment the rule version on logic changes and the cache schema on incompatible
report or scoring changes. Custom settings bypass caching. An outage falls back
to computation. A separate ephemeral Valkey process keeps evictable results
away from the gateway's durable rate windows. The cost is another 64 MiB ceiling
and a cache round trip which may cost more than computation on tiny graphs.

Use service-native meters, RabbitMQ's own Prometheus endpoint and a host-side
Docker CLI sampler. A read-only Nginx endpoint serves the sample without
mounting a privileged engine socket. The optional collector exports span counts.
Long-term trace storage and cross-host capacity tests remain operational work.
