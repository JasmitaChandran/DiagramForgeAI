# ADR 0001 · Independent services in one repository

**Accepted on 2026-12-12**

## Context

The editor needs consistent graph writes. Inference is slow and may be
unavailable. Retrieval has a separate indexing lifecycle. A two-CPU target
makes both process overhead and operational simplicity important.

## Decision

Use four deployable Java 21 applications. The gateway handles edge routing.
Architecture owns state and invariants. AI orchestration owns local generation
and proposal validation. Knowledge owns evidence and search. The Maven parent
coordinates compatible libraries and build plugins. Frontend and service
images build independently. Use Docker DNS and explicit service URLs.

## Alternatives and consequences

A modular monolith would use less memory, but would couple inference and graph
deployments and fail the required isolation. Separate source repositories add
coordination work without improving process isolation here. Four JVMs cost
memory and duplicate small transport records. In return, deployments can start
without sibling artifacts. Maintain OpenAPI compatibility and test failure
isolation through the real gateway.
