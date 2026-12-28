# Knowledge base and evidence-backed design

## Try it locally

Start the [model-enabled stack](generation.md#local-runtime) with local
`all-minilm:22m` and `qwen3:4b-instruct`. The base Compose configuration works
without weights in full-text mode. The host Ollama override enables both models.
Open the [workspace](http://127.0.0.1:5173), choose **Try demo** and open
**Workspace menu → Project dashboard → Knowledge base**. Paste this text or
upload it as `delivery.md`.

```md
# Delivery guarantees
The notification platform must use asynchronous message delivery with three retry attempts.
```

Wait for **Indexed**. Search for “asynchronous delivery”. Click the source
to fetch the current, authorized excerpt. Open **Generate with AI** and enter
“Design a notification management system that supports email, SMS and push
notifications using asynchronous message processing.”

![Search for delivery requirements](images/knowledge.png)

Choose **Generate proposal**. The app submits one job with hybrid retrieval.
A lexical fallback is possible when embeddings are unavailable. A no-match
or unavailable search produces a visible prompt-only notice on that same job.
Choose **Review requirements** to inspect the retrieved excerpts and graph checks.

## Requirements compliance

The former paired-generation page and its extra baseline job have been retired.
Existing `#/rag/<project>` links open the saved-architecture report.
[Past comparison](images/rag-comparison.png) and [sample outputs](../demo-data/rag-pair.json)
remain as historical evaluation data.

1. For a saved example, open **Try demo**, then **Workspace menu → Knowledge base**.
   Upload a Markdown document containing “Apache Kafka must be used. RabbitMQ must
   not be used.” Wait for **Indexed**.
2. Open **Requirements compliance** for the E-commerce platform. The example
   uses RabbitMQ. Filter **Conflict**, open the cited excerpt and inspect
   **Review fix** on the Kafka row. Review affected links and any accepted ADRs.
3. Cancel to leave the graph untouched or choose **Approve and save version**.
   The report repeats the search to detect changed evidence and posts the graph
   through the standard owner-checked, revision-guarded commit endpoint.
   If the branch advanced, reload and review the new snapshot. Evidence and
   graph writes are separate operations in separate services.
4. Verify the refreshed checks. Open version history to compare or restore.
   For a generated draft, **Apply to draft** only updates local graph data.
   **Reset draft fixes** restores the proposal. **Approve and save** creates
   the architecture. Review the original generated prose separately.

For a ride-booking exercise, upload [these fictional requirements](../demo-data/ride-booking-requirements.md)
to a practice project and check a Web application template. Review the cache
choice and missing broker. After adding Kafka, check the newly created
event link for retries and a dead-letter queue. The graph cannot prove
that a passenger can see a driver on a map, so review that behavior manually.

Checks run in the browser on graph metadata, extracted requirements, accepted
decisions in that graph and scoped evidence. A proposal uses its job snapshot.
Saved graphs use up to 20 latest-revision lexical hits from the project.
**Check requirements** runs a fresh search without inference. Narrow results with
keywords such as Kafka. Empty keywords restore default constraint terms.
Search is bounded, so an absent finding does not establish compliance.

- **Satisfied** means the named graph check passed. **Missing** indicates an
  absent declaration. **Conflict** flags a potential mismatch. **Review** covers
  ambiguous language, unsupported rules and incomplete evidence.
- Rules recognize explicit English constraints for selected database, cache and
  broker technologies, HTTPS, WebSocket, asynchronous links, retry counts and
  dead-letter queues. They do not establish service-specific intent, throughput
  or actual behavior. Each asynchronous link is checked individually. Check the
  correct target before applying a fix. Three retries means four total attempts.
- Fixes use bounded predefined graph edits and never execute document text.
  A missing broker can be attached to a selected service. A technology
  replacement preserves component IDs and updates recognized protocols.
  Source-backed technology changes carry chunk references. Check remaining
  assumptions, credentials, configuration, consumers and deployment separately.
  Resolve contradictory sources or edit unsupported changes manually.

## Files and lifecycle

Use technical designs, business requirements and ADRs in any supported
format. The service extracts text from uploaded ADRs. The [decision index](history.md)
separately tracks accepted main ADRs via ArchitectureDecisionChanged. Search
it through `POST /documents/decisions` with a query and topK. It uses a GIN
index on simple PostgreSQL terms and stores an inactive marker for withdrawals.
The AI service rechecks status and retrieves text from the authorized current
snapshot before constructing prompts.

| Input | Structure and limits |
| --- | --- |
| PDF | Tika type check, PDFBox text by page, up to 100 pages. No OCR. Encrypted PDFs, open actions, named scripts and attachments are rejected. |
| DOCX | Bounded ZIP stream, Word body paragraphs and heading styles. No linked resources, macros or layout-derived page guesses. |
| TXT, Markdown | Strict UTF-8, Markdown, numbered and uppercase heading heuristics. |
| OpenAPI JSON | Duplicate-key and trailing-token checks, top-level fields as sections and original source slices. |
| OpenAPI or Compose YAML | UTF-8 with openapi, swagger or services root. SafeConstructor, no aliases or duplicate keys, bounded nesting. No reference resolution, variable interpolation or execution. |

A multipart upload permits one file up to 2 MiB in a 2,112 KiB envelope.
Extension and signature checks run at admission. Deep parsing runs after HTTP
202. Parser limits include 80 MiB Java heap, 18 seconds, 120,000 extracted
characters, 1,000 sections and 800 chunks. DOCX permits 256 entries, 4 MiB per
entry, 8 MiB expanded in total and a 100-fold expansion limit. XML DTDs and
external entities are disabled. The child receives a fixed file type and
generated temporary paths. Its environment is cleared. This limits resource failures
within the container. Both JVMs still share the same OS security boundary.
Avoid confidential credentials in any input. Keep parser dependencies patched.

The original bytes and SHA-256 hash are stored in knowledge_db. Identical
bytes in one project return the existing record, even under another name.
Different bytes with the same filename get the next available revision above
the current maximum. Lookup defaults to the newest retained revision per
filename, including while a replacement is queued or failed. Older versions
can be selected explicitly. Deleting the latest version exposes the previous
retained version again. Document UUIDs distinguish uploads even after deletion.

RabbitMQ delivers the outbox request. A worker claims the ready attempt and
atomically publishes the new chunks and final event. Read the document to
see QUEUED with WAITING, READY, EXTRACTING or INDEXING, then INDEXED or FAILED.
The sweeper expires abandoned attempts after ten minutes. Reindexing the
same version reloads the original and rebuilds the index. Queued and failed
versions are excluded from retrieval. A late worker cannot resurrect a deleted
version. Flyway V4 queues older text uploads for migration in batches.

## Retrieval API

Use bearer authentication on the [gateway contract](../contracts/openapi.json).
All paths below are relative to `/api/v1/projects/{project}`. Knowledge checks
the signed owner with architecture-service. SQL also checks project and owner
on document and chunk rows. A missing or foreign resource returns 404.

| Method and path | Purpose |
| --- | --- |
| POST `/documents` | Submit JSON with title and content, up to 32,000 characters. |
| POST `/documents/upload` | Submit multipart field `file`. |
| GET `/documents?offset=0` | Read up to 100 summaries. |
| GET `/documents/{id}` | Inspect state, revision, extracted text, hash, chunk count, model and timestamp. |
| POST `/documents/{id}/reindex` | Queue a rebuild. A second active request returns 409. |
| DELETE `/documents/{id}` | Remove the original and cascade to its indexed chunks. |
| POST `/documents/search` | Search scoped chunks using the request below. |
| GET `/documents/{id}/chunks/{chunk}` | Read the indexed excerpt with section, page when available and revision. |
| POST `/jobs/ground` | Propose a change for architectureId, revision and query. Set review to true to request an advisory AI job. |

```json
{
  "query": "How many delivery retries are required?",
  "mode": "HYBRID",
  "topK": 5,
  "budget": 1100,
  "section": "Delivery",
  "rerank": true
}
```

- Optional filters include documentId, exact filename, section substring,
  page and revision. Results include actual mode, latencyMs, characters and
  hits. Each hit has a local key, document ID and revision, chunk UUID,
  excerpt, score and location.
- The installed MiniLM metadata reported 512 positions. Ollama calls request
  256 with truncation disabled. Split at page or section boundaries first,
  then paragraph, sentence and word boundaries. Use a conservative 224 UTF-16
  unit cap with `CHUNK_OVERLAP=32` (0–74). The character bound is a proxy for
  WordPiece length. The semantic query uses its first 224 units. Requests are
  batched up to 16 inputs. Only finite, nonzero 384-dimensional vectors for
  the [pinned local digest](../COST_AND_LICENSES.md) are accepted.
- LEXICAL uses English tsvector and GIN. SEMANTIC uses exact pgvector cosine
  similarity with a 0.25 floor. A disabled embedding lane returns 503 for
  semantic requests. HYBRID falls back visibly to LEXICAL without compatible
  vectors or on model failure. Reindex lexical uploads after enabling embeddings.
- Each channel contributes up to five times K candidates. Reciprocal Rank
  Fusion sums 1/(60 + rank) per chunk. Optional reranking adds up to 0.01
  for query term coverage. SHA-256 text deduplication and a total excerpt
  budget retain whole hits. K defaults to `RETRIEVAL_TOP_K=5` (1–20).
  The default budget is 2,400 units (224–10,000).

## Trust and approval

Generation requests at most five excerpts totaling 1,100 units. Known prompt
override patterns quarantine the matching section from retrieval. Pattern
matching alone cannot catch every injection. The model receives quotations
and temporary keys in a user message, no document-derived system instructions,
tools or database privileges. Native structured decoding, independent schema
validation, allowed values, source-key resolution and graph checks gate the
result. A fabricated source key triggers bounded repair or failure.

The notification example attaches the evidence to the message broker and a
proposed delivery decision. Three retries mean four total attempts. Backoff
and RabbitMQ remain suggestions unless evidence specifically mandates the
technology. The policy recognizes a small set of English phrases for required
delivery modes, retry counts and broker names. It warns on detected conflicts.
Generation blocks UI approval on conflicting requirements. A valid source ID
proves provenance. Human reviewers still check relevance and factual support.

**Evidence changes** checks the saved revision. It proposes broker references,
a decision and retry settings on adjacent asynchronous links. The optional
AI review receives only the excerpt keys, text and a bounded description of
the proposed change. It selects a source and operational risk. Java pairs
the risk with a predefined mitigation. No generated instructions are executed.
Review the diff before saving through the normal revision-checked graph API.
A repeated, already applied change is suppressed. [Modify with AI](changes.md)
also uses project retrieval. Its patch review stores any selected excerpts in
architecture_db along with the original change plan. Conflicting retry counts
and detected mandatory RabbitMQ conflicts block approval.

Citation buttons reauthorize the lookup. Deleted or superseded chunk IDs
can become unavailable. Completed jobs in ai_db can retain their original
excerpt snapshot and user clauses. Deletion in knowledge_db cannot erase
historic proposals or graph revisions. Imported opaque references and old
text offsets remain visible without granting document access.

## Reproduce the evaluation

Run `node scripts/evaluate-rag.mjs` from the repository root with Node 22
against the model-enabled local stack on port 5173. The script registers
synthetic accounts, ingests [nine labeled sections](../demo-data/rag-evaluation.json),
checks retrieval and writes [measurements](../demo-data/rag-results.json).
Each query has one expected chunk. A rank of zero denotes a miss. Recall@3
counts questions with an exact expected hit. MRR@3 averages reciprocal
ranks with zero for misses. Citation integrity checks every returned locator
against the original text and section. The live Playwright test also checks
the expected broker and decision citations, modification review and saved graph.

| Mode | Recall@3 | MRR@3 | Resolved excerpts |
| --- | ---: | ---: | ---: |
| Full text | 0.667 | 0.667 | 11/11 |
| Semantic | 1.000 | 1.000 | 11/11 |
| Hybrid with reranking | 1.000 | 1.000 | 16/16 |

The three paraphrased questions had no matching lexical results. These small,
synthetic measurements do not estimate production retrieval quality. The
script also checks owner and project isolation, duplicate detection, reindexing,
revision selection, deletion, unsafe YAML and instruction quarantine.
