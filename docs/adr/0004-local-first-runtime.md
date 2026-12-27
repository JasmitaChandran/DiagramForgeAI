# ADR 0004 · Local-first delivery and a bounded deployment target

**Accepted on 2026-12-12**

## Context

Free ARM capacity can be unavailable. A deployment that silently falls back to
a billable host or a paid runner would break the project's cost constraint.

## Decision

Use a five-container core and opt-in Compose overlays. Keep published ports on
loopback. Pin image manifests that include Linux ARM64. Run hosted CI only on
standard public-repository runners. Keep verification commands usable locally.
No infrastructure provisioning, payment configuration or deployment steps
belong to the bootstrap workflow.

## Consequences

A developer can demonstrate routing without models or a cloud account. A
green base stack does not establish that all optional dependencies fit.
Validate the complete workload separately before considering an existing,
confirmed Always Free machine. Local orchestration does not provide high
availability, managed secrets or disaster recovery.
