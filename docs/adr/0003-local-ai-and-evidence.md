# ADR 0003 · Local inference with reviewed proposals

**Accepted on 2026-12-12**

## Context

The system must operate without paid API access. Generated and retrieved
content can contain fabricated claims, hostile instructions and invalid graphs.

## Decision

Use Spring AI and local Ollama. Assign `qwen3:4b-instruct` to orchestration
and `all-minilm:22m` to knowledge. Disable automatic pulls. Limit Ollama to
one loaded model and one concurrent request initially. Pin model identities
against the manifest hashes in [the inventory](../../COST_AND_LICENSES.md)
before future ingestion or evaluation.

Future requests must carry a project scope and base revision. Treat all model
output as data. Validate schemas, limits, operations and references. Require
a preview, user acceptance and a fresh authorization and conflict check by
architecture. Preserve citations and label unsupported claims.

## Consequences

Local inference avoids API charges and external prompt transfers. Cold starts
and model switches can be expensive. Measure memory and latency with real
prompts before setting service objectives. A changed embedding model requires
a versioned reindex. Phase 1 constructs clients without performing inference.
