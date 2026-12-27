# Cost, licenses and ARM64 verification

Updated on **2026-12-19**. Local operation uses existing hardware, Docker
Engine with Compose, public package registries and local model files. No
subscription, payment method, expiring credit or paid API is required. Normal
electricity, storage and internet usage remain the operator's responsibility.

## Cost controls

- No hosted inference, paid vector service, paid identity system, commercial
  component kit, paid diagram library, paid deployment or trial credits. The
  repository contains no cloud creation, upgrade or billing actions.
- Use [Docker Engine on ARM64 Linux](https://docs.docker.com/engine/install/ubuntu/)
  and the [Compose plugin](https://github.com/docker/compose/blob/main/LICENSE).
  The Mac tests used the existing Docker Desktop installation. Desktop is
  optional and has [separate license conditions](https://docs.docker.com/subscription/desktop-license/).
  Use the Linux Engine path if Desktop would require payment.
- [GitHub Actions billing](https://docs.github.com/en/billing/concepts/product-billing/github-actions)
  distinguishes standard public runners from metered configurations. The
  workflow skips non-public repositories and uses a standard Ubuntu runner.
  Run checks locally when the free path is unavailable.
- The optional target is an existing **Always Free** Oracle
  `VM.Standard.A1.Flex` Linux ARM64 host with 2 OCPUs and 12 GB RAM.
  [Oracle's eligibility and quota documentation](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm)
  describes regional capacity and shared quotas. Check all existing usage,
  storage, networking and free eligibility before any future deployment.
  The current A1 allowance is 1,500 OCPU-hours and 9,000 GB-hours per month.
  See [deployment](DEPLOYMENT.md) for usage arithmetic and stop conditions.
  If capacity or eligibility is uncertain, stay local. Never authorize a
  charge, provision a paid fallback or upgrade the account.

## Build and application inventory

The [parent POM](pom.xml), child POMs and [npm lockfile](frontend/package-lock.json)
are the version sources. Stable Spring BOMs pin transitive versions. The
[Spring Cloud matrix](https://spring.io/projects/spring-cloud/) and
[Spring AI 2.0 support matrix](https://docs.spring.io/spring-ai/reference/2.0/getting-started.html)
cover the chosen Boot line. The parent explicitly selects JUnit 5 because
Boot 4 defaults to a later generation.

| Component | Pin or version source | License evidence |
| --- | --- | --- |
| Java 21, Maven | Temurin 21.0.13.1+2 runtime, Maven 3.9.16 build image | [OpenJDK GPLv2 with Classpath Exception](https://adoptium.net/about/), [Maven Apache-2.0](https://maven.apache.org/licenses.html) |
| Spring Boot (including the REST client starter), Security, Data JPA | 4.1.3 parent, Boot BOM | [Apache-2.0](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot/4.1.3/spring-boot-4.1.3.pom) and resolved POMs |
| Spring Cloud, Gateway, Resilience4j | 2025.1.5, 5.0.5, 2.3.0 | [Spring Cloud Gateway](https://github.com/spring-cloud/spring-cloud-gateway), [Resilience4j](https://github.com/resilience4j/resilience4j) Apache-2.0 |
| Spring Security OAuth2, Spring AMQP and Spring Data Redis | 7.1.3, 4.1.3 and 4.1.3 | Apache-2.0 per the resolved Maven POMs |
| Nimbus JOSE + JWT, Lettuce, RabbitMQ Java client | 10.9.1, 7.5.2.RELEASE and 5.37.1 | Apache-2.0, MIT and a choice including Apache-2.0 per the resolved POMs |
| Build Helper Maven Plugin, jsonschema, openapi-spec-validator | 3.6.1, 4.26.0 and 0.7.2 | MIT, MIT and Apache-2.0 per POM and Python package metadata |
| networknt JSON Schema validator | 3.0.1 | [Apache-2.0](https://github.com/networknt/json-schema-validator), JVM, also used by the Spring AI client, YAML excluded |
| Apache Tika core | 3.4.0 | [Apache-2.0](https://tika.apache.org/), MIME detection in the parser JVM |
| Apache PDFBox | 3.0.8 | [Apache-2.0](https://pdfbox.apache.org/), Java PDF text extraction |
| SnakeYAML | 2.6 | [Apache-2.0](https://bitbucket.org/snakeyaml/snakeyaml), restricted YAML readers for evidence and configuration drift |
| Spring AI for Ollama | 2.0.3 | [Apache-2.0](https://github.com/spring-projects/spring-ai) |
| Flyway core and PostgreSQL module, pgJDBC | 12.4.0 and Boot-managed driver | [Flyway OSS Apache-2.0](https://github.com/flyway/flyway), [pgJDBC BSD-2-Clause](https://jdbc.postgresql.org/about/license.html) |
| JUnit Jupiter, Mockito, Testcontainers | 5.14.5, 5.23.0, 2.0.5 | [EPL-2.0](https://github.com/junit-team/junit-framework/blob/main/LICENSE.md), [MIT](https://github.com/mockito/mockito), [MIT](https://github.com/testcontainers/testcontainers-java/blob/main/LICENSE) |
| Node, React, Vite, Tailwind, XYFlow, TanStack Query, Zustand, Vitest | Node 22.23.1 and exact [package pins](frontend/package.json) | MIT for these projects. See [Node component notices](https://github.com/nodejs/node/blob/main/LICENSE) and [XYFlow](https://github.com/xyflow/xyflow). No Pro package. |
| Inter variable font | `@fontsource-variable/inter` 5.2.8 | SIL Open Font License 1.1 from the installed package. Latin WOFF2 served locally. Nginx includes the license at `/inter-license.txt`. |
| TypeScript, Playwright, Lucide, ELK.js | 7.0.2, 1.66.0, 1.91.0, 0.12.2 | Apache-2.0 for TypeScript and Playwright, [Lucide ISC and icon notices](https://lucide.dev/license), [ELK.js EPL-2.0 option](https://github.com/kieler/elkjs) |

The [quality inventory](docs/quality/licenses.csv) lists declared licenses for
258 third-party Maven components and 146 npm components, including the lockfile's
development and platform variants. See [Maven](docs/quality/maven.cdx.json),
[npm](docs/quality/npm.cdx.json) and [image digests](docs/quality/images.txt).
Spring Boot manages the architecture service's Redis starter. The Java
[OpenTelemetry BOM](https://repo.maven.apache.org/maven2/io/opentelemetry/opentelemetry-bom/1.67.0/opentelemetry-bom-1.67.0.pom)
is pinned to 1.67.0 under Apache-2.0. The added runtime libraries are JVM
artifacts tested on Linux ARM64. Both added containers reuse pinned Valkey
and Nginx image digests already listed below.

Quality tooling uses [JaCoCo 0.8.16](https://www.jacoco.org/jacoco/trunk/doc/license.html)
(EPL-2.0), the [CycloneDX Maven plugin 2.9.3](https://repo.maven.apache.org/maven2/org/cyclonedx/cyclonedx-maven-plugin/2.9.3/cyclonedx-maven-plugin-2.9.3.pom)
(Apache-2.0), npm's bundled SBOM command and
[k6 OSS 2.4.0](https://github.com/grafana/k6/blob/v2.4.0/LICENSE.md) (AGPL-3.0).
The macOS ARM64 k6 archive matched its public SHA-256 checksum. The release
also lists a Linux ARM64 archive. No k6 cloud account or runtime agent is required.

The npm lockfile contains SPDX identifiers for direct and transitive packages.
The earlier local Java build produced 233 distinct nested library filenames across
four JARs. Checks matched 232 against Maven metadata including parent POMs,
and checked the remaining Spring Boot jarmode tools artifact against
[its published POM](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-jarmode-tools/4.1.3/spring-boot-jarmode-tools-4.1.3.pom).
This is a metadata review. Before redistributing binaries or modified dependencies,
preserve attribution, license texts and applicable source offers, including
EPL, MPL and AGPL obligations. Container operating-system packages and individual
model training data have not had an exhaustive redistribution audit.

## Container and model checks

Docker Hub manifest indexes were checked for `linux/arm64` and `linux/amd64`.
Exact SHA-256 indexes are in the Dockerfiles and Compose files. The local
runtime checks used Linux ARM64. AMD64 was checked at manifest level only.

| Image tags | License or source | Local ARM64 evidence |
| --- | --- | --- |
| `maven:3.9.16-eclipse-temurin-21`, `eclipse-temurin:21.0.13.1_2-jre-noble` | Maven and Temurin above | All four images built and served requests |
| `node:22.23.1-bookworm-slim`, `nginx:1.30.9-alpine` | Node above and [nginx BSD-2-Clause](https://github.com/nginx/nginx/blob/master/LICENSE) | Production browser build, static serving and API proxy tested |
| `pgvector/pgvector:0.8.2-pg17` | [PostgreSQL](https://www.postgresql.org/about/licence/) and [pgvector](https://github.com/pgvector/pgvector/blob/master/LICENSE) PostgreSQL-style licenses | All three migrations and refused cross-database logins verified |
| `rabbitmq:4.3.8-alpine`, `valkey/valkey:8.1.13-alpine` | [RabbitMQ MPL-2.0](https://github.com/rabbitmq/rabbitmq-server/blob/main/LICENSE), [Valkey BSD-3-Clause](https://github.com/valkey-io/valkey/blob/unstable/COPYING) | Confirmed deliveries, dead lettering, broker recovery and shared request limits tested |
| `ollama/ollama:0.40.22` | [MIT](https://github.com/ollama/ollama/blob/main/LICENSE), [Linux ARM64](https://docs.ollama.com/linux) | Linux ARM64 image served MiniLM and Qwen on two shared CPU cores during the deployment rehearsal. |
| `prom/prometheus:v3.5.5`, `grafana/grafana:13.3.3`, `otel/opentelemetry-collector:0.167.0` | [Apache-2.0](https://github.com/prometheus/prometheus/blob/main/LICENSE), [Grafana OSS AGPL-3.0](https://github.com/grafana/grafana/blob/main/LICENSE), [Apache-2.0](https://github.com/open-telemetry/opentelemetry-collector/blob/main/LICENSE) | All six scrape targets up, Grafana healthy, collector received spans |

Ollama tags can move. The following SHA-256 digests identify the exact manifest
bytes reviewed at the public registry. The cloud wrapper checks installed
manifests before activating inference and during health checks. MiniLM
also verifies its digest on requests. No model files ship in the release.

| Local model | Manifest SHA-256 | License and approximate download |
| --- | --- | --- |
| [qwen3:4b-instruct](https://ollama.com/library/qwen3:4b-instruct) | `0edcdef34593eac1aa2be9c7d06c432dcf81945adca5eca2f27662c18f168ba0` | Apache-2.0, 2.5 GB |
| [gemma3:1b](https://ollama.com/library/gemma3:1b) | `8648f39daa8fbf5b18c7b4e6a8fb4990c692751d49917417b8842ca5758e7ffc` | [Gemma Terms of Use](https://ai.google.dev/gemma/terms), 815 MB. Optional local fallback with separate use and redistribution conditions. |
| [all-minilm:22m](https://ollama.com/library/all-minilm:22m) | `1b226e2802dbb772b5fc32a58f103ca1804ef7501331012de126ab22f67475ef` | Apache-2.0, 46 MB, [384-dimensional vectors](https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2) |

The parser libraries run on Java 21 without a separate native parsing server.
Review [Tika advisories](https://tika.apache.org/security.html) and
[PDFBox advisories](https://pdfbox.apache.org/security.html) before upgrades.
MiniLM was exercised on Apple Silicon from a Linux ARM64 knowledge container.
The service checks the pinned digest and rejects non-finite, zero or
incompatible vectors. The embedding lane uses a 256-token window within
the observed 512-token model metadata limit.

Qwen and Gemma digests were checked against the host's Ollama tag metadata.
Both generated a proposal on Apple Silicon. Gemma weights were already
available locally. No weights are redistributed. Set both model settings to
the Qwen tag for an Apache-licensed model only.

## Resource envelope

The development Compose limits are **planning ceilings**. The core allows 4 × 512 MiB for
JVMs and 64 MiB for Nginx. PostgreSQL adds 768 MiB. RabbitMQ and Valkey add
512 and 192 MiB. The separate audit cache adds 64 MiB for a steady-state default ceiling of 3,648 MiB. The transient
bootstrap job has a separate 96 MiB limit. Prometheus, Grafana, the container metrics endpoint and the collector add 960 MiB. Ollama is
capped at 5 GiB, 1.5 CPUs, an 8192-token default context and one loaded model with one
request at a time. With both optional profiles, the steady-state
limits total 9,728 MiB. Leave the rest for the
kernel, engine and operational headroom. Image builds and model downloads need
separate disk and memory budgets. Build off-host where practical.

The separate [cloud budget](OPERATIONS.md) caps core containers at 3,584 MiB
and the full stack at 9,152 MiB, plus a transient 96 MiB initializer.
[Image indexes](docs/deployment/images.csv) were checked on 2026-12-19.
All 11 pinned Docker images have Linux ARM64 and amd64 variants. Linux ARM64
builds, PostgreSQL Testcontainers, including their Ryuk helper, and the full
runtime were exercised locally. Test actual CPU contention, latency, disk
growth and recovery again if an eligible VM becomes available. No cloud VM
or paid service was used.
