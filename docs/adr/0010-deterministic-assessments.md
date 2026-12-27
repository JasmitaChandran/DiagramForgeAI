# ADR 0010 · Deterministic design checks on immutable versions

**Accepted on 2026-12-16**. Extends [ADR 0006](0006-structured-graph-revisions.md)
and [ADR 0009](0009-reviewed-patches.md).

## Context

Topology alone cannot establish security posture, runtime failure probabilities
or the availability of a fallback. The saved graph already supports 100 nodes,
300 edges, immutable version IDs and owner checks. The historical compact
analysis projection omits most metadata needed to assess design risk.

## Decision

1. Keep full-graph calculations in architecture-service. Read the authorized
   saved version for each request. Reuse existing JSONB snapshots and add only
   optional fields. Preserve the snapshot analysis worker and structural checks.
2. Represent each audit strategy with a rule definition, version and independent
   checks. New HealthRule beans can extend the built-in catalog. Reject duplicate
   IDs and unknown settings. Apply Kosaraju's two passes to synchronous edges
   and use dynamic programming on the acyclic graph of critical tiers. Isolate
   unknown weight from assessed weight. Publish the formula and per-rule counts.
3. Model one sustained disruption. Evaluate all incoming effects from the
   previous round. Combine effects in the order operational, degraded, unknown,
   unavailable. Each node can escalate at most three times, so 3V + 1 rounds
   suffice including the final stable check. Each round scans V components
   and E links. Propagate from provider to caller, except for asynchronous
   broker deliveries to a consumer. Keep link and caller states distinct.
4. Compare identical target UUIDs within one architecture. Reject an invalid
   primary target. Treat an unavailable comparison target as inapplicable.
   Never attempt to discover, call, change or disrupt the described system.
5. Keep explanation requests separate. AI orchestration authorizes the caller,
   requests an authoritative report through REST and selects one observation.
   The bounded Spring AI worker may return text advice only. Changes to the
   graph, audit outcomes and simulated states are outside that contract.

## Consequences

Results can be recomputed synchronously under the graph limits. The design
needs neither a new service nor a shared result cache. Changing the settings
changes the score and requires retaining those settings to reproduce it.
The model of a failure excludes time evolution, correlated faults, traffic
distributions, quorum behavior and real failover verification. Operational
measurements and explicit workflow metadata are still needed for decisions.
See the [guide](../assessment.md) for the exact assumptions.
