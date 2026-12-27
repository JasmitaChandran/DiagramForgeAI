# ADR 0013 · Version-bound architecture documentation

**Accepted on 2026-12-17.** Extends [ADR 0006](0006-structured-graph-revisions.md)
and [ADR 0010](0010-deterministic-assessments.md).

A document can still be exported after its architecture advances. Requirements
therefore live in immutable graph snapshots. Export context is loaded from the
existing owned snapshot, workflow, history, evidence and assessment APIs.
Citations preserve revision provenance.

The browser composes typed sections and uses fixed renderers for Markdown,
HTML, diagrams and the portable JSON envelope. Rasterization runs on canvas.
The browser print dialog produces PDFs. The server records the owned version,
format and action for export history. It does not retain rendered copies.

Local Spring AI selects one commentary focus from a bounded schema. The server
validates the component and renders the selected narrative from authoritative
counts. This limits prose expressiveness and keeps unsupported claims out of
the documentation. Add a new focus only when its factual inputs and
recommendation can be checked.
