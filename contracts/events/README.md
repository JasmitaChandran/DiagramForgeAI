# RabbitMQ events v1

[JSON Schema](v1.schema.json) specifies the envelope and eleven per-type payloads.
The direct exchange `df.events.v1` uses the case-sensitive event type as the
routing key. All three services declare the same durable topology so producers
can start before consumers. Message IDs equal `eventId`. The schema version is
the integer 1. Timestamps are UTC instants.

| Event | Producer | Consumer | Payload |
| --- | --- | --- | --- |
| ArchitectureVersionCreated | Architecture | AI | versionId |
| ArchitectureDecisionChanged | Architecture | Knowledge | ownerId, architectureId, decisionId, versionId, revision, active, title, text |
| ArchitectureAnalysisRequested | AI | Architecture | jobId, ownerId, versionId |
| ArchitectureAnalysisCompleted | Architecture | AI | jobId, result with nodes, edges and isolated identifiers |
| ArchitectureAnalysisFailed | Architecture | AI | jobId, code |
| ArchitectureGenerationRequested | AI | AI | jobId |
| ArchitectureGenerationCompleted | AI | AI | jobId, result containing a compact UUID projection of the validated graph |
| ArchitectureGenerationFailed | AI | AI | jobId, code |
| DocumentUploaded | Knowledge | Knowledge | documentId |
| DocumentIndexed | Knowledge | Architecture | documentId |
| DocumentIndexingFailed | Knowledge | Architecture | documentId, code |

Decision changes publish only for main. The event carries a bounded searchable
text projection of an accepted ADR. Treat the broker and retained outbox as
private project storage. Retirement sends blank title and text. A knowledge
transaction accepts only a higher revision for the same owner, project,
architecture and decision. The inactive row prevents stale replay. Branch
versions and unapproved proposals never activate the index. A standalone
decision draft uses the existing generation events and a single component
in its completion projection. Draft text stays in the authorized job.

Both initial indexing and reindexing use DocumentUploaded. Knowledge matches
the project, document ID and correlation in the waiting state and commits
READY with the inbox receipt. The worker claims a single attempt. Its final
transaction replaces chunks and appends DocumentIndexed or records a failure
and appends DocumentIndexingFailed. Deletion prevents a late attempt from
recreating an index. File bytes, filenames and embeddings stay in knowledge_db.

Evidence change reviews use ArchitectureGenerationRequested. Completion
carries the scoped broker IDs and an empty edge list. The advisory text and
citation are only visible through the authorized job API.

Scoped patch jobs also use ArchitectureGenerationRequested. The v1 completion
projection contains the target component ID and an empty edge list. It signals
a completed plan. Only approval appends ArchitectureVersionCreated with the
new immutable version ID. Preview and rejection emit no version event. Full
patches and selected operation IDs stay in architecture_db.

Optional finding explanations reuse ArchitectureGenerationRequested. Their
completion projection contains a single affected node and an empty edge list.
The advice stays in ai_db. Auditing and simulating a version are read-only
operations with no domain events.

Generation retains the original v1 payloads. The full proposal, source
excerpts and token metrics remain in ai_db. A request commits the READY
stage with its inbox receipt. A worker commits the outcome and the compact
completion or failure event together. Receiving the completion cannot
replace the proposal. Cancellation is an owner-scoped state change and
a terminal progress event on the existing SSE stream.

The version and document notifications currently record inbox receipts for
downstream consumers. They do not create copies of the source documents.

## Delivery and recovery

- Every service has a durable `df.<service-name>.v1` queue, dead-lettered through
  `df.dead.v1` to `df.<service-name>.v1.dlq`. Prefetch is one. Events are
  persistent. The broker uses a named volume. A single node has no replicas.
- Publishing polls up to 16 ready rows per pass at a default 400 ms interval.
  One locked row per transaction uses `FOR UPDATE SKIP LOCKED`. A positive
  confirmation within three seconds and no mandatory return marks delivery.
  Missing confirms, transport errors and unroutable messages retry after 1, 2,
  4, 8 and 16 seconds. Six failed attempts park a row. Malformed local rows
  are parked immediately. Inspect parked rows before replay.
- Receivers validate the envelope, routing key and required identifiers.
  The consumer's transaction inserts the event ID once, applies the effect and
  writes any follow-up event. A duplicate is acknowledged without repeating
  the effect. A thrown exception rolls all three back. Two retries use 500 ms
  and one second of backoff. Exhaustion rejects the message to the DLQ.
- Keep a redelivery's original event ID to deduplicate successful prior work.
  A corrected business intent needs a new job. Preserve the correlation ID
  when investigating retries. Avoid bulk redrives or editing published payloads.
  Add a new schema and explicit binding for an incompatible format.

## Example

```json
{
  "eventId": "dccebf7f-9889-4eef-9292-fb7a885b713a",
  "eventType": "ArchitectureAnalysisRequested",
  "schemaVersion": 1,
  "correlationId": "sample-001",
  "projectId": "db776d5b-107e-49c9-a7be-786fa6687d2a",
  "timestamp": "2026-12-12T09:30:00Z",
  "payload": {
    "jobId": "43ecdb3b-f95d-4436-82bb-879b246e3093",
    "ownerId": "603f333d-2057-4573-95cc-7358a574e607",
    "versionId": "72de1318-3340-4c1f-86da-53a65f8c32d5"
  }
}
```
