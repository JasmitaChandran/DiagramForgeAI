# Operating the single-host deployment

Read [deployment and cost checks](DEPLOYMENT.md) before starting. All examples
run from the reviewed project checkout on the host. They assume the dedicated
`df-cloud` project and the standard loopback ports. Run each command with
the same host identity. The [local guide](docs/operations.md) covers the
development environment and service internals.

## Initial memory budget

The target is **2 OCPUs and 12 GB**. Even if 12 GB is interpreted as just
11,444 MiB, the lightweight limits leave room for the host. All cloud
containers share CPU indices 0 and 1. Ollama additionally has a 1.5 CPU
quota. Do not run builds alongside an inference demo.

| Process | Limit MiB | Sampled peak MiB | Control |
| --- | ---: | ---: | --- |
| API gateway | 384 | 253.9 | 48–176 MiB heap, two Reactor Netty workers |
| Architecture service | 512 | 307.3 | 64–224 MiB heap, four DB connections |
| AI orchestration | 512 | 266.2 | 64–224 MiB heap, five DB connections, two active generation jobs including queued work |
| Knowledge service | 576 | 351.3 | 64–224 MiB heap, four DB connections and room for the extraction child process |
| PostgreSQL 17 with pgvector | 768 | 86.2 | 128 MiB shared buffers, 2 MiB work memory per operation, 32 connections, no parallel query workers |
| RabbitMQ | 512 | 214.5 | Two schedulers, 320 MiB memory watermark, 2 GiB disk alarm |
| Valkey rate windows | 192 | 21.9 | 110 MiB data limit, no eviction and append-only storage |
| Valkey audit cache | 64 | 29.9 | 32 MiB data limit, LRU eviction, no persistence |
| Nginx | 64 | 8.2 | One worker, streaming proxy |
| Optional Ollama | 4,608 | 4,528.4 | One loaded model, one active inference, two compute threads, queue length two, 6,144 chat tokens |
| Optional monitoring | 960 | — | Collector 160, Prometheus 384, metrics endpoint 32, Grafana 384 |
| OS, Docker and host tools | 1,536 reserved | — | Planning allowance, no OS measurement on OCI |

The steady application ceilings are 3,584 MiB for the core, 8,192 MiB
with models and 9,152 MiB with both optional profiles. The transient
bootstrap adds up to 96 MiB. After the host allowance, budget at least
1,716 MiB of unassigned memory with models alone, or 756 MiB with both
profiles, before the bootstrap job. Prefer one optional profile at a time
unless the target host has been measured. Each JVM uses two active CPUs,
Serial GC, 512 KiB thread stacks, a 64 MiB direct memory limit and exits
on heap exhaustion. Servlet pools allow 24 request threads, two idle
threads, 96 connections and a 32-entry accept queue. Hikari has one idle
connection per service and a four-second connection acquisition deadline.

### What was measured

On 2026-12-19, the application ran in Linux ARM64 containers on an Apple
M3 Pro with 18 GiB physical memory. Docker Desktop provided 12 logical CPUs
and 8,214,519,808 bytes to its Linux VM. The profile restricted each
container to CPU indices 0–1. [Cgroup samples](docs/deployment/cgroups.csv)
record each container's current usage, high-water mark and hard limit during
the first job. For Ollama the table shows the higher of the two runs. These are sequential reads of cgroup v2 files, including charged
file cache. Peaks may occur at different times. Monitoring was disabled
during this run. These figures do not predict Ampere performance.

The synthetic project had one short delivery policy. The original model
runner detected 12 threads and a cold embedding missed the six-second
deadline. Explicit Spring AI request options reduced both runners to two
threads. A semantic query then took 40 ms. One Qwen3 4B Instruct proposal
retrieved its evidence in 21 ms. Extraction took 17,459 ms and generation
78,865 ms, each in one attempt. Polling observed completion after 99.2
seconds with three nodes and two edges. Ollama reported 6,144 context
tokens and zero cgroup OOM events. The [repeat run](docs/deployment/inference.json)
took 94.7 seconds, also with three nodes, two edges and no OOM event.
Ollama's peak rose from 4,471,193,600 to 4,748,369,920 bytes.
Only 79.6 MiB remained under its hard limit in that second sample, including
page cache. Keep inference off by default. Use Qwen only for short, serial
jobs if the host passes the smoke test. Choose Gemma or disable inference
on memory pressure. Larger contexts, long replies, rapid switches and
simultaneous document processing can cause timeouts or OOM kills.

Use the optional local model smoke check only on a dedicated demo instance
with models enabled. It registers a synthetic account, stores one project
and policy and requests a real proposal. It does not approve the result.

```sh
./scripts/record-portfolio.py --inference
sudo docker exec df-cloud-ollama-1 ollama ps
sudo docker exec df-cloud-ollama-1 cat /sys/fs/cgroup/memory.peak /sys/fs/cgroup/memory.events
```

For the original non-inference workload see [the k6 report](PERFORMANCE.md).
If the VM cannot keep enough headroom, disable monitoring, switch to the
[verified smaller model](COST_AND_LICENSES.md) after checking its terms, or
leave inference disabled. Do not increase capacity or buy more resources.

## Routine checks

```sh
sudo ./healthcheck.sh
sudo docker ps --filter label=com.docker.compose.project=df-cloud
sudo docker stats --no-stream
free -h
df -h / /var/lib/docker
sudo docker system df
sudo du -sh .cloud/df-cloud/backups
```

Expect nine running application containers in lightweight mode, ten with
models, plus four with observability. The database initializer must exit
successfully. The health script checks this, required containers, application
image tags, selected model manifests when enabled and all four HTTP
identities through Nginx. It checks two denied requests. It does not perform
a model call. Use `sudo ./deploy.sh stop` for a planned stop and
`sudo ./deploy.sh "$TAG"` to resume. A host restart may restart services
with the unless-stopped policy. Verify health after every restart.

Inspect a narrow time range with
`sudo docker logs --since 5m df-cloud-api-gateway-1`. Use the correlation
ID to follow a request. Avoid publishing raw logs, environment files, bearer
tokens, model inputs or the output of a fully rendered Compose config.

## Monitoring

Set `DF_OBSERVABILITY=true` in `.env.cloud` and run the same release tag.
The overlay enables OTLP export with 10% sampling, two Grafana dashboards,
six Prometheus targets and a read-only container metrics endpoint.
Start the sampler separately on the host. It needs access to the Docker
CLI. No container receives the Docker socket.

```sh
sudo ./deploy.sh "$TAG"
sudo ./scripts/container-stats.py --project df-cloud
# In another session after two 20-second scrapes
sudo env COMPOSE_PROJECT_NAME=df-cloud WEB_PORT=5173 ./scripts/observability.py
```

The script checks target health, all dashboard queries, trace propagation
and collector output. Empty series are expected without corresponding
traffic. CPU and memory charts suppress stale samples after 60 seconds.
Use SSH forwarding for Grafana and Prometheus. Set `VM` on the workstation.

```sh
ssh -NT -i ~/.ssh/diagramforge -o ExitOnForwardFailure=yes \
  -L 127.0.0.1:3000:127.0.0.1:3000 -L 127.0.0.1:9090:127.0.0.1:9090 ubuntu@"$VM"
```

Use [Grafana](http://127.0.0.1:3000) with the generated local administrator
credential. Stop the sampler, set `DF_OBSERVABILITY=false` and redeploy to
release the monitoring resources. The collector records span summaries.
There is no long-term trace store.

## Disk controls

- On a new dedicated VM, keep Docker and containerd data on the bounded
  eligible boot filesystem. A separate local filesystem quota is preferable
  when available. Do not add paid disks. The optional
  [engine defaults](infrastructure/cloud/daemon.json) limit builder cache
  retention to a 3 GB target and rotate local logs. On a clean installation
  only, validate with
  `sudo dockerd --validate --config-file infrastructure/cloud/daemon.json`.
  Install the file at `/etc/docker/daemon.json` and restart Docker before
  deploying. Merge with pre-existing daemon settings rather than overwriting
  them. Build cache GC is a target and can be exceeded by active builds.
- Compose rotates application logs at three 8 MiB files per container and
  monitoring logs at two 5 MiB files. Prometheus retains up to 24 hours
  or 256 MB of blocks. WAL and working space are additional. PostgreSQL has
  a 64 MiB temporary-file bound per process and a 512 MiB WAL checkpoint
  target. Data tables, named volumes and image layers can keep growing.
- Deployments refuse less than 6 GiB free in the checkout filesystem.
  Backups require over 8 GiB free, cap each compressed file at 4 GiB and
  refuse a sixth local archive. A failed partial file also consumes space.
  Check Docker's filesystem separately, especially on Desktop. Reserve
  enough free space for the **uncompressed** database, RabbitMQ and Valkey
  copies before a restore. Stop writes if disk headroom approaches 8 GiB.
- Move verified backups off-host using encrypted transport and protected
  storage. Inspect old release images, unused model weights, restored data
  generations and expired demo accounts before removing anything. Avoid
  global Docker pruning, deleting volumes or truncating broker files.
  No automatic purge of user data is enabled.

## Backup, recovery and upgrades

Use a maintenance window. Stop user edits and allow in-flight jobs to
finish. No other process should run Compose against this project. The
[operator](scripts/cloud.py) uses a project lock. The active release tag,
data generation and one rollback pointer live in
`.cloud/df-cloud/current.json`. Preserve this private directory.

### Cold backup

```sh
sudo ./healthcheck.sh
sudo ./backup.sh
sudo ./healthcheck.sh
```

The wrapper stops the project, verifies no running container is using the
three volumes and mounts them read-only in a network-disabled helper from
the pinned PostgreSQL image. It writes a compressed physical snapshot and
a manifest to a new private directory under `.cloud/df-cloud/backups/`.
This preserves all three databases, broker state including dead letters and
the limiter's durable data together. The wrapper then restarts the project.
Schedule a backup before significant data changes and after any interview
session whose state matters.

Treat the archive like a database administrator credential. It contains
private documents and authentication data. It is compressed, **unencrypted**
and intended for protected storage. Transfer both files over SSH to
trusted encrypted storage outside the VM. Keep a separate protected copy
of `.env`, `.env.cloud`, both JWT keys, the Git tag and the signed-off
release files. Confirm the copy by comparing the manifest and independently
recorded hash before removing any source. No script uploads data. A local
copy alone cannot survive loss of the VM.

Audit cache entries, downloaded weights, metrics and Grafana preferences
are outside this backup. Reinstall pinned models if necessary. Rebuildable
dashboards are in source control. Never extract an untrusted archive. The
SHA-256 check detects corruption and cannot authenticate its publisher.

### Restore into fresh volumes

On a new machine use the same CPU architecture, reviewed source, PostgreSQL
image digest, RabbitMQ image and node name, application release images,
credentials and keys. Copy the protected snapshot directory, keeping
`manifest.json` and `snapshot.tar.gz` together. For disaster recovery
start with no stale `current.json`. Install Docker, load the matching
application images and pull the pinned PostgreSQL helper with
`sudo docker compose -f docker-compose.yml pull postgres`. Disable model
and monitoring options during recovery if resources are limited. Keep
remote access closed until validation finishes.

```sh
: "${BACKUP:?Set BACKUP to the verified directory containing manifest.json}"
sudo ./restore.sh "$BACKUP" --confirm
sudo ./healthcheck.sh
```

The helper checks the manifest and digest before changing active services.
It creates three fresh volume names, restores into them, stops the previous
project, checks the candidate and only then changes the local state file.
A failed health check attempts to restart the prior stack. A restore on the
same machine retains the former volumes. Newer writes remain on those
volumes and are absent from the restored view. Verify sign-in, a known saved
head ID and graph, a document, broker queues and a new analysis job.
Verify available disk before each drill. Never use `down -v` for recovery.

### Release upgrade and rollback

1. Record the current tag and head ID, make a cold backup and keep a verified
   copy off-host. Review service configuration and migrations. The scripts
   assume compatible Compose files and unchanged underlying data images.
   A major database or RabbitMQ upgrade requires a separate migration plan.
2. Check out the reviewed tag in the same directory. Verify and load its
   native archive as in [deployment](DEPLOYMENT.md). Keep the last release
   locally. Run `sudo ./deploy.sh "$TAG"`. A tag change creates a cold
   rollback snapshot and keeps ingress stopped between backup and rollout.
   The gateway restarts to refresh container DNS. Check
   `sudo ./healthcheck.sh` and a known owner-scoped graph.
3. To undo the most recent tag change, quiesce writers and preserve any
   later writes separately. Inspect the saved release and snapshot in the
   state file. Use `sudo ./rollback.sh --confirm` and repeat the checks.
   This reuses the recorded application tag and restores the pre-upgrade
   data into fresh volumes. It never runs a reverse Flyway migration.
   The pointer is consumed after success. The archive remains available.
   The operator must separately restore matching source/configuration when
   an upgrade changes files outside the application images.
4. On failed startup, keep public traffic closed and inspect the failed
   service. If an upgrade reached the database, use the rollback snapshot.
   Do not start old code on migrated data without reviewing compatibility.
   A first deployment has no automatic predecessor.

### Troubleshooting

| Symptom | Check |
| --- | --- |
| No capacity, unexpected price or missing free label | Stop. Review home region and shared quotas. Use the static site or local stack. |
| No access over SSH | Check the source /32, subnet route, current IP, platform firewall and key. Never open database or app ports to work around this. |
| 503 despite healthy services | Check each worker, Valkey and app logs. Redeploy the same tag to restart the gateway and resolve Docker DNS after replacement. |
| 429 or a refused generation | Honor Retry-After. Inspect active jobs and the broker. A queued job may already exist. Do not replay writes blindly. |
| Missing vectors or generation timeout | Verify pinned manifests, available RAM, thread counts and context. Reindex failed documents after correcting the cause. Switch model or disable inference rather than increasing cost. |
| Missing container charts | Start the sampler for the correct project, check file age and wait two scrapes. |
| Disk alarm or partial backup | Pause writes. Verify archive completeness, free space and off-host copies. Do not remove the last good backup. |
| Retained volume warning | A previous restore left historical data under an older name. Check the active generation and preserve verified copies before any manual cleanup. |
| Lock error | Another lifecycle operation holds the project lock. Let it finish before retrying. |

Revisit the [security review](SECURITY.md) and [deployment cost checks](DEPLOYMENT.md)
before each third-party demo. No automatic idle keepalive, scheduled
synthetic workload, remote credentials or subscription is required.
