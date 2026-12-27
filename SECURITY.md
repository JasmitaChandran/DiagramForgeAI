# DiagramForge AI security review

Reviewed 2026-12-18 against the local Compose stack, synthetic users and
the pinned dependencies. The supported environment is a trusted host with
private service networking. This review covers implementation paths and
regression checks. Internet exposure, hostile co-tenants and compromised
service accounts require additional work.

## Deployment boundary added 2026-12-19

Use the [private Compose profile](DEPLOYMENT.md). It publishes the web
listener to loopback and supports a restricted SSH tunnel. The optional
ACME listener serves only validation files, and the TLS configuration
requires an explicit client allowlist. Keep former volumes and
unencrypted cold backups protected like live credentials. The static
portfolio ignores session tokens and blocks API connections. Only the
reviewed static build may be sent to Pages. Neither a public TLS issuance
nor a remote security assessment has been performed.

## Findings addressed

| Finding | Control and verification |
| --- | --- |
| The Boot-managed OpenTelemetry API 1.62.0 was affected by [GHSA-ccrj-gw8r-854m](https://github.com/open-telemetry/opentelemetry-java/security/advisories/GHSA-ccrj-gw8r-854m). | Pinned the aligned Java BOM to the patched 1.67.0. Nginx strips inbound trace state and baggage. The trace parent and correlation ID still propagate. |
| Gateway routing and rate-bucket selection could see different representations of a path. | Reject ambiguous encoded and matrix paths before route matching. Remove untrusted forwarding, identity and baggage headers. Verify rejection in the reactive filter and through HTTP. |
| Multipart buffering ran before authentication with no concurrent upload cap. | Four simultaneous upload slots per gateway, 10-second read bound and 2,112 KiB multipart envelope. Excess requests receive 429 with a retry delay. The service enforces 2 MiB per file. |
| A single worker did not bound durable work during outages. | The AI transaction checks admission against the total queued and running generation jobs. The outage suite filled a two-job limit, observed 429 with no extra row, then cancelled both. |
| The browser had no explicit content policy at the reverse proxy. | Serve local scripts, restrict frames, forms, base URLs, objects, image and worker sources and disable sniffing. Inline styles remain necessary for diagram positioning. Test hostile labels through documentation preview, Markdown, HTML, SVG and rasterization. |
| Case variants in archives and misordered embeddings could undermine filtering or attribution. | Compare DOCX names case-insensitively and reject drive-qualified entries. Reject remote embedding metadata, duplicate response ordinals and malformed vectors. Restore provider order before persisting. |
| AI context trusted inconsistent counts or repeated chunk IDs. | Check expected retrieval mode, unique canonical UUIDs, keys, excerpt budget and actual character total. An inconsistent response yields an unavailable context. Closed prompt schemas and deterministic source lookup still apply. |

## Trust boundaries reviewed

- **Identity.** Architecture uses salted PBKDF2-HMAC-SHA256 with 600,000
  iterations. Login checks a dummy hash for unknown accounts. Registration
  conflicts reveal that an address is in use. JWTs use RS256 and pinned keys.
  Every process checks signature, issuer, audience, canonical UUID subject,
  expiry and time validity. Default lifetime is 900 seconds. A bearer token
  grants access until expiration or key rotation. There is no refresh or
  immediate revocation service. Logout clears tab storage and query caches.
- **Access and SQL.** Architecture queries active projects by signed owner.
  Knowledge and orchestration verify ownership over authenticated HTTP before
  their own scoped queries. The audit path resolves the owned snapshot before
  reading Valkey. Its separate key includes principal, project, architecture
  and version. PostgreSQL roles cannot connect to the other applications'
  databases. JDBC binds request values, including search filters. Retrieval
  appends predefined SQL clauses and builds text-search terms from bounded
  word tokens. Never concatenate caller-supplied SQL fragments.
- **Files and parsers.** Extraction validates names, signatures, sizes and
  format. The parser child has a cleared environment, fixed arguments, 80 MiB
  heap and 18-second deadline. DOCX entries remain in memory, with count,
  expansion and total byte limits. DTDs and external XML entities are disabled.
  YAML uses a safe constructor with duplicate-key, alias and nesting limits.
  Configuration drift uses a separate bounded projection. Uploaded manifests
  and URL-like fields are data. The parsers do not run containers, resolve
  remote specifications or run commands supplied in a file. The parser JVM
  shares its container's OS permissions. It is not an OS sandbox.
- **Evidence and inference.** Original knowledge documents can contain sensitive
  text. Remove credentials before uploading. Known instruction patterns are
  excluded from retrieval. Regexes cannot establish semantic safety. Treat all
  excerpts and model replies as untrusted. The model receives no tool authority.
  Java validates JSON schemas, references, permitted patch choices and source
  keys, and architecture verifies the current revision before approval.
  Citation identity does not establish the truth of a generated claim.
  Deleting a document removes its indexed chunks. Already saved private
  proposals and jobs can retain excerpts.
- **Network and browser.** Local Ollama hosts and model tags are constrained.
  No user-selected fetch URL exists on the reviewed application paths.
  Service base URLs and model installations are trusted operator inputs.
  React text rendering, escaped output templates and sandboxed print previews
  limit active content. Tab-scoped tokens remain accessible to same-origin
  scripts. Use a dedicated trusted origin. Anonymous quotas use the immediate
  peer, so users behind one proxy share the bucket. Caller-supplied forwarding
  headers never select the rate key. The limiter fails closed on Valkey loss.
- **Secrets and telemetry.** Run `./scripts/init-env.py` locally. Keep the
  generated environment and signing keys private. Only architecture mounts
  the private key. Never publish rendered Compose configuration, browser traces
  or raw logs. HTTP access records avoid bodies, query values and bearer
  headers. Correlation IDs can be caller supplied and must contain no secrets.
  Keep Actuator, RabbitMQ metrics and collector endpoints on trusted networks.
  The production override publishes only Nginx on loopback. Docker administrators
  can inspect process environments.

## Supply chain and follow-up

The final [Maven SBOM](docs/quality/maven.cdx.json) yielded zero OSV matches
across 258 third-party coordinates. npm reported zero known vulnerabilities.
These are point-in-time registry results. The inventories omit container OS
packages, build tools, transitive Python utilities and model weights. Review
[image pins](docs/quality/images.txt) and [model licenses](COST_AND_LICENSES.md)
separately. Repeat checks with the commands in [TESTING.md](TESTING.md).

Before remote use, configure TLS termination, registration policy, secret
rotation, distinct least-privilege broker identities, backup and restore,
data retention, per-principal storage budgets and monitoring access controls.
Treat the shared broker and private service network as a single trust zone.
There was no external penetration test, independent code audit or exhaustive
malicious-file corpus run. Report security issues privately to the repository
owner with version, sanitized reproduction steps and impact. Omit credentials,
private documents, raw tokens and production traces.

Review references include the OWASP guidance on [file uploads](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html),
[logging](https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html)
and [prompt injection](https://cheatsheetseries.owasp.org/cheatsheets/LLM_Prompt_Injection_Prevention_Cheat_Sheet.html).
