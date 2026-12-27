# Performance and resource limits

## Deployment rehearsal on 2026-12-19

The [two-core ARM64 rehearsal](OPERATIONS.md#what-was-measured) ran a
Dockerized Ollama, the Spring services and their data stores on shared
CPU indices 0 and 1. See [container memory](docs/deployment/cgroups.csv)
and [the repeat Qwen job](docs/deployment/inference.json). Two grounded
proposals completed in 99.2 and 94.7 seconds. The following earlier
benchmark used a different CPU configuration and a host model daemon.

## Local observation on 2026-12-18

[k6 OSS 2.4.0](scripts/benchmark.js) ran on an Apple M3 Pro with 12 CPU
cores and 18 GiB of physical memory. Docker Desktop Engine 29.9.2 reported
Linux aarch64, 12 logical CPUs and 8,214,519,808 bytes of VM memory. The
test used the production frontend image on loopback port 15173, the
gateway, four Java services in total, PostgreSQL 17, two Valkey instances,
RabbitMQ and the optional monitoring profile with full trace sampling.
Ollama ran separately on the Mac. The benchmark issued no inference calls.
No cloud host, TLS, WAN, concurrent browser run or two-CPU constraint was
part of this measurement.

The final run used four virtual users, each with its own synthetic account,
project and imported [Orders graph](demo-data/orders.json) of two nodes and
one edge. Registration, project creation, graph import and warming the default
audit cost 16 setup requests. Each user then performed 20 iterations with
four sequential requests per iteration and no sleep. Assertions checked
HTTP status, list size, head UUID, audit rule count and failure state.
All 336 checks passed, with zero HTTP request failures.
[Raw k6 summary](docs/quality/k6.json) reports 80 iterations, 51.36 iterations/s
and **215.72 HTTP requests/s** including setup. For k6's failure-rate metric,
the numerator counts failed requests. Its value here is zero out of 336.

| Operation | Samples | Mean ms | Median ms | p95 ms | Maximum ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| List architectures | 80 | 8.83 | 7.60 | 14.05 | 20.17 |
| Read current head | 80 | 9.33 | 9.01 | 13.97 | 14.70 |
| Warm default audit | 80 | 11.07 | 10.69 | 17.85 | 24.96 |
| Simulate database outage | 80 | 9.75 | 7.89 | 16.13 | 24.57 |

The custom trends record k6 HTTP duration for the four operations and
exclude setup. This is a short, warm, closed-loop regression workload.
The test establishes neither sustained capacity nor a cache speedup.
The graph, request mix, cache state, host CPU and sampling rate all affect
these observations. A larger corpus, load ramp, cold starts, repeated runs,
soak, peak RAM, model switching and VM measurements are still needed before
setting service objectives.

### One paired local inference sample

Separately, the [RAG browser test](frontend/e2e/rag.spec.ts) generated
the email, SMS and push notification design twice on the same Mac. Local
Ollama 0.40.22 served `qwen3:4b-instruct` and `all-minilm:22m` with one
request at a time. The project contained one short delivery policy.
[Recorded stage times](docs/quality/ollama-sample.json) exclude queue
and UI time.

| Run | Hybrid retrieval | Requirement extraction | Graph generation | Graph output tokens |
| --- | ---: | ---: | ---: | ---: |
| One retrieved chunk | 24 ms | 1,440 ms | 11,838 ms | 409 |
| Retrieval disabled | — | 444 ms | 16,552 ms | 577 |

Both calls to each stage succeeded on their first attempt. Output lengths
and model warmth differed. One pair cannot establish a latency advantage
for either mode.

## Reproduce locally

Use an unused Compose project and unused loopback ports. These commands
create synthetic data. Choose a new project name for each independent run.
Use the local k6 executable from the checksum-verified
[OSS release](https://github.com/grafana/k6/releases/tag/v2.4.0).

```sh
./scripts/init-env.py
export COMPOSE_PROJECT_NAME=df-k6-local WEB_PORT=15173 GATEWAY_PORT=18080
export PROMETHEUS_PORT=19090 GRAFANA_PORT=13000 TRACE_SAMPLE=1 TRACE_EXPORT=true
docker compose --profile observability up --build -d --wait --wait-timeout 180
./scripts/smoke.py http://127.0.0.1:15173
K6_NO_USAGE_REPORT=true k6 run --quiet scripts/benchmark.js
docker compose --profile observability down
```

This starts the same measured endpoints without requiring model weights.
The isolated test stack also had the host Ollama override enabled for browser
checks. The benchmark URL is restricted to loopback and redirects are disabled.
Leave the default rate policy in place. Volumes remain after the sample
shutdown command. Delete only disposable benchmark volumes when finished.

## Capacity controls in the implementation

| Resource | Control |
| --- | --- |
| PostgreSQL | Hikari maxima of 4 architecture, 5 AI and 4 knowledge connections with one idle minimum each. No held inference transaction. Flyway AI V5 adds failure time and job progress cursor indexes. Knowledge V6 adds a ready-queue partial index and ordered project document index. |
| Lists | Project, architecture, document, timeline, workflow and drift-proposal queries use bounded 100-row offset pages. The browser follows pages for full lists. Deep offsets and loading an entire long history still have costs. Export history intentionally shows only the most recent 100 actions. |
| Retrieval | Indexed full-text search, scope-filtered exact cosine distance, five candidates per requested hit per modality, at most 20 results and a 10,000-character upper budget. No approximate index was introduced without large-corpus measurements. |
| Ingestion | Project-locked SHA-256 deduplication, 2 MiB upload, 120,000 extracted characters, up to 800 chunks. MiniLM uses a 256-token context, 224 UTF-16 units per chunk, 32 overlap by default and batches of at most 16. Vector validation checks ordering, dimension, finiteness and nonzero norm. |
| Graphs | 100 nodes, 300 edges, 50 groups, 50 decisions, 50 proposal annotations and 120 KiB serialized graph. Default gateway JSON limit is 128 KiB including wrappers. |
| Caching | The limiter uses durable 60-second counters. A separate 64 MiB Valkey container stores only default audit reports with a 32 MiB eviction budget. A new version immediately selects a new key. The cache checks rule definitions and expires entries in five minutes. Current project authorization runs on every read. |
| AI | A transaction admits up to 8 queued plus running generation jobs by default. Saturation returns 429. One generation worker per instance, one inference executor slot with one waiting task, one Ollama request in parallel, one loaded model, 8192 context tokens by default and one bounded repair per stage. |
| Telemetry | See [operations](docs/operations.md) for the optional 20-second Prometheus scrapes, Grafana dashboards, OTLP collector and host-side CPU and memory sampler. Container limits in [costs](COST_AND_LICENSES.md) are configuration ceilings. |

The local profile can run with inference, vector indexing and observability
disabled. Quotas bound individual inputs and active generation. Historical
snapshots, past jobs, event tables, dead letters and original documents
still require operational storage and retention planning.
