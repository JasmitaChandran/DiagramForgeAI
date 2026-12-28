# Generate and review a new architecture

Select a project, open **Generate with AI**, enter requirements, choose an
architecture style or automatic selection and select **Generate proposal**.
The review page displays the candidate graph, exact user clauses classified
by the model, project excerpts, AI decisions, assumptions, risks and call
metrics. Inspect the component and connection details. **Approve and save**
followed by **Create architecture** creates a new main branch at revision
one. **Dismiss proposal** leaves architectures untouched. Save the proposal
JSON before leaving if you need the complete inference record.

![Proposal review](images/generation-review.png)

## Local runtime

The lightweight stack defaults to disabled inference. In Docker Desktop, with
Ollama running locally, install the desired weights and run the following
from an initialized checkout. The host override enables both generation and embeddings.

```sh
ollama pull qwen3:4b-instruct
ollama pull all-minilm:22m
ollama list
docker compose -f compose.yaml -f infrastructure/compose.host-ollama.yaml up -d --build --wait --wait-timeout 180
```

Alternatively use the Compose model container on a local Linux host.

```sh
docker compose --profile models up -d --wait ollama
docker compose exec ollama ollama pull qwen3:4b-instruct
docker compose exec ollama ollama pull all-minilm:22m
docker compose exec ollama ollama list
EMBEDDINGS_ENABLED=true GENERATION_ENABLED=true docker compose --profile models up -d --build --wait --wait-timeout 180
```

For persistent enablement set `GENERATION_ENABLED=true` and `EMBEDDINGS_ENABLED=true` in the untracked
`.env` for that stack. Keep the model container private. The container
sets `OLLAMA_NO_CLOUD=1`, `OLLAMA_NUM_PARALLEL=1` and
`OLLAMA_MAX_LOADED_MODELS=1`. Use the same settings on a dedicated host
daemon. Compare installed manifests with [the model inventory](../COST_AND_LICENSES.md).
The application never downloads models. To install the optional fallback,
review its terms and run `ollama pull gemma3:1b` against the chosen daemon.
All inference is local. No hosted API key or paid provider is needed.

| Setting | Default | Behavior |
| --- | --- | --- |
| GENERATION_MODEL | qwen3:4b-instruct | Local primary model tag |
| GENERATION_FALLBACK | gemma3:1b | Used when primary local weights are absent. Set both tags equal for a single model. |
| GENERATION_CONTEXT | 8192 | Context tokens per call, 4096–32768. Large windows increase memory use. |
| GENERATION_TIMEOUT_SECONDS | 90 | Per-call deadline, 1–120 seconds. Jobs expire after five minutes, checked every 30 seconds. |
| GENERATION_OLLAMA_URL | http://ollama:11434 | Compose setting mapped to OLLAMA_URL. Standalone Java defaults to local port 11434. |

The client restricts plain HTTP endpoints to loopback names, Compose service
`ollama`, or Docker Desktop's host alias. It checks local GGUF metadata through
`/api/show` and rejects cloud tags and remote model metadata. Only trusted
operators should configure a daemon. A missing primary can select the smaller
model. Inference errors, timeouts and validation failures never silently
switch models. Run a single orchestration instance and one Ollama model
server for the resource-constrained deployment. The worker serializes
inference in every mode. No cloud resources are provisioned.

## Request and results

Submit to `POST /api/v1/projects/{project}/jobs` with the project owner's
bearer token and JSON. The style field is optional.

```json
{
  "kind": "GENERATION",
  "prompt": "Design a notification management system that supports email, SMS and push notifications using asynchronous message processing.",
  "style": "EVENT_DRIVEN"
}
```

The other explicit styles are `MICROSERVICES`, `MONOLITH`, `MODULAR_MONOLITH`,
`LAYERED`, `HEXAGONAL` and `SERVERLESS`. Omit style or select `AUTO` for
model selection. Input is limited to 4,000 characters, normalized to NFC
with whitespace collapsed, and checked for blank or invalid control text.
Project authorization precedes [hybrid retrieval](knowledge.md). AI requests
up to five ranked excerpts with a combined 1,100-character limit using the
caller's JWT. The UI submits one generation job with retrieval enabled. An
explicit API-only `"rag": false` opt-out remains for existing clients.
A single job still includes extraction, generation and bounded validation repairs.
See [requirements checks](knowledge.md#requirements-compliance). The result
reports `DISABLED`, `NO_MATCH`, `UNAVAILABLE` or `RETRIEVED` with the actual
mode and latency when measured. Java resolves citation keys and checks
specific messaging constraints. Review other factual claims against the
linked source before approving.

A 202 response includes the job ID. Under the same project use the following.

- GET `jobs/{id}/events` with an authenticated fetch stream. Resume with
  `Last-Event-ID`. State and stage describe real transitions. No percentages.
- GET `jobs/{id}` for durable state, result, failure code and optional validation diagnostics.
- DELETE `jobs/{id}` to cancel queued or active generation. Repeating this
  after cancellation is safe. Completed and analysis jobs return 409.
  The worker checks cancellation during inference and interrupts its pending
  call. Cancellation prevents committing a late result even if the daemon
  takes longer to stop computing.
- After human review, POST an import document containing schemaVersion 1,
  name, description from the proposal summary, and the reviewed graph to
  `architectures/import`. Architecture-service checks ownership and validates
  the graph again. Model jobs have no route to apply changes themselves.

See [OpenAPI](../contracts/openapi.json), [delivery](../contracts/events/README.md)
and [ADR 0007](adr/0007-generation-proposals.md).

## Trust boundary and performance

[Versioned templates](../services/ai-orchestration-service/src/main/resources/prompts/)
include v1 classification and basic generation plus v2 generation with citation
keys and a bounded modification review. The explicit no-retrieval comparison
also uses v2 with no source keys. [Modify with AI](changes.md) uses a separate
v3 prompt for one scoped edit. Open-ended editing, explanation, alternate
recommendations and documentation remain future work. Java partitions the request
into at most 32 clauses. The first model response assigns a category to each.
Java maps the labels onto the original strings. Only user clauses and retrieved
records enter the second user message. Both calls use native structured output.
[Ollama structured outputs](https://docs.ollama.com/capabilities/structured-outputs)
describes the format parameter. The model is never asked for persistent IDs.

A strict Jackson parser rejects duplicate keys and trailing JSON. A separate
Draft 2020-12 validator checks each output against the bundled schema.
Java enforces reference membership, distinct keys, names, links, style and
text policy, and assigns persistent UUIDs. Disconnected components produce a
warning. Generated proposals allow up to 16 nodes and 32 edges. Default edge
policy is REQUIRED and MEDIUM, with DEAD_LETTER for asynchronous and event
delivery, otherwise FAIL_FAST. These are editable recommendations. ELK arranges
the proposal in the browser. The graph's decision records remain PROPOSED.

The model receives at most one correction per stage, up to four calls total.
Spring AI transport retries are disabled. Classification has a 768-token
limit. Generation starts at 2,500 output tokens. When the model reaches
that limit and reports input usage, the compact retry can use up to 4,096
output tokens subject to the remaining context and a 256-token reserve.
The server keeps the configured context window and per-call timeout.
Oversized or truncated outputs may still fail validation. Inspect failure codes such as
MODEL_DISABLED, MODEL_UNAVAILABLE, MODEL_TIMEOUT, INVALID_DRAFT and
DEADLINE_EXCEEDED. Micrometer exports `diagramforge_inference_seconds` timer
series per stage and `diagramforge_tokens_total` by direction at the internal
Prometheus endpoint. Successful job results also record calls, attempts,
tokens, elapsed milliseconds, model, context window and prompt version.
Prompts and document text are excluded from metric labels and messages.

## If a draft fails validation

On **Generate with AI**, open **Validation details**.
The latest issue appears first in the summary. The expanded list shows the
first failed rule on each attempt of the rejected stage. For example, a job
with `failure` equal to `INVALID_DRAFT` and `result` equal to `null` can include
the following owner-only field.

```json
{
  "diagnostics": [
    {
      "stage": "GENERATION",
      "attempt": 1,
      "code": "MISSING_ENDPOINT",
      "path": "$.edges[3].to",
      "message": "A connection refers to a missing component. Use an existing component key."
    },
    {
      "stage": "GENERATION",
      "attempt": 2,
      "code": "SELF_LINK",
      "path": "$.edges[3]",
      "message": "A connection links a component to itself. Use distinct endpoints."
    }
  ]
}
```

Array offsets start at zero. In this example the fourth connection is
invalid. Choose **New request** to edit the requirements in the same tab.
A page reload can recover the job, but the prompt is held only in form
memory. Jobs completed before migration V6 have no saved diagnostics.

For a missing endpoint or self-link with at least two distinct components,
the [repair templates](../services/ai-orchestration-service/src/main/resources/prompts/repair/v1/)
limit the correction to the broken links. The model receives a list of
component keys, names and types and the affected links as untrusted data.
Native structured output restricts the answer to endpoint pairs drawn from
those keys. Java checks the exact shape, merges the patch in memory, then
revalidates the entire graph. Other failures request compact regeneration
from the original brief with a trusted field location and rule. For a
missing asynchronous path, specify the producer, broker and consumer.

The internal `diagramforge_validation_rejections_total` counter tracks each
rejected attempt by stage and reason, including successful recoveries.
Only bounded validator messages and schema locations are saved. Raw answers,
rejected values, prompts and excerpts stay out of diagnostics, logs and
broker events. Architecture creation still requires approval.

## Reproduce the local checks

```sh
mvn -f services/ai-orchestration-service/pom.xml test -Dtest=DraftGeneratorTest
mvn -f services/ai-orchestration-service/pom.xml test -DwithOllama=true -Dtest=RealModelTest
mvn -f services/ai-orchestration-service/pom.xml test -DwithOllama=true -Dtest=RealModelTest -DGENERATION_MODEL=missing:local -DexpectedModel=gemma3:1b
cd frontend
PW_CHANNEL=chrome E2E_OLLAMA=true E2E_BASE_URL=http://127.0.0.1:5173 npm run test:e2e -- --workers=1
```

The real Java tests use a host daemon and write `target/notification.json`
under the AI module. Browser tests create synthetic accounts and projects on
the target stack. The [actual proposal](../demo-data/notification-proposal.json)
includes reviewed layout, original model metadata and server UUIDs.
The [saved editor](images/generated-workspace.png) shows the same graph after
approval and reload. Future runs may differ in wording, topology, IDs and latency.
