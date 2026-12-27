# Configuration drift and request flows

Both tools start from an owned, saved architecture version. They run locally
and work with inference disabled. Open them from the workspace menu.

## Compare uploaded configuration

Choose a saved version and add up to eight UTF-8 files totalling 100,000
bytes. Assign the format before each upload. For OpenAPI, supply the
deployment entity the API describes. For Spring Boot, an entity override
is optional when the file declares `spring.application.name`.

| Format | Extracted declarations |
| --- | --- |
| Docker Compose | Service names, recognized image families, image references, literal container and published ports, network names, startup dependencies and supported literal Spring connection settings in the environment |
| OpenAPI JSON or YAML | HTTP methods, literal and templated paths, and HTTP or HTTPS schemes from root server declarations |
| Kubernetes YAML or JSON | Pods, Deployments, StatefulSets, DaemonSets, Jobs, CronJobs and Services. Extracts namespaces, container images and numeric Service, container and NodePort declarations. An unambiguous same-namespace selector can identify a Service's technology. |
| Spring Boot YAML or properties | Application name, declared server port and SSL switch, target service names, ports and protocol families for JDBC, R2DBC, RabbitMQ, Redis and Kafka settings |

Port publications and container or Service ports are shown separately.
Use `configuration.port` and `configuration.protocol` on intended nodes
to compare endpoint declarations. Communication comparisons use directed
graph edges with mapped source and target. `depends_on` counts as startup
order and cannot establish a request or message exchange by itself.

A report links sanitized facts to numbered uploads. The service processes
files in memory, discards source text at the end of the request and never
launches anything described by an upload. Credentials, command content,
arbitrary environment values, Secret bodies and server URLs are omitted.
The parser rejects aliases, explicit tags, duplicate keys and excessive
nesting. It does not resolve imports, references, environment substitutions,
templates or profiles. Several literal profile declarations can appear
together. Group names, image references and API paths are treated as
structural identifiers. Keep credentials out of identifiers.

![Intended architecture next to a graph of uploaded configuration](images/drift-report.png)

### Review findings and propose updates

Auto-mapping uses unique normalized names. Expand **Map architecture
components** to choose a different entity and run **Compare configuration**
again. Choose the complete inventory option only if the provided Compose
and Kubernetes files cover every intended deployment in the comparison.

| Classification | Meaning |
| --- | --- |
| Confirmed mismatch | Comparable supplied and intended declarations differ, or a deployed component has no mapping in a declared complete inventory |
| Possible mismatch | The files indicate a difference with uncertain scope, identity or interpretation |
| Unverifiable | The files lack a comparable value or an unambiguous mapping |
| Match | The compared declarations agree or an entity has been mapped |

Select actionable findings and create a proposal against the current branch
head. Supported edits include adding an unmapped service, changing comparable
technology, port or protocol, and proposing a link for a literal configured
connection between mapped entities. Review the two diagrams and the selected
findings. Accepting commits a new version. Rejecting closes the proposal.
A stale proposal cannot be applied. Missing services and startup dependencies
are investigation findings and do not automatically remove nodes or add edges.

The report compares uploaded declarations. It does not establish what is
deployed, whether a connection is used or how it behaves in production.
Manifests that require an overlay or generated configuration can leave gaps.

## Design and play a request flow

1. Open **Request flows**. Enter a business name such as *Send notification*
   or *Refresh cached template* and select a saved architecture version.
2. Add interactions by choosing directed connections. Each call starts where
   the previous call ends. Enter a message for each step. The connection's
   saved communication type and protocol appear during playback.
3. Add an alternative or failure branch. Choose the main step it replaces.
   The branch starts at that step's caller. An empty failure branch represents
   a terminal outcome. Multiple alternatives can fork from the main path.
4. Save the workflow or choose **Preview playback**. Step with **Previous**
   and **Next**, or use **Play** and **Pause**. A highlighted connection shows
   the active interaction. Dashed connections represent asynchronous
   or event-driven communication. A supplied per-step latency is labelled
   as an assumption. Playback speed is independent of the assumption.
5. Expand **Failure scenario**, choose an outage, timeout or increased link
   latency, and preview again. The existing simulator supplies link state
   based on the saved graph and selected fault. An unavailable link stops
   playback. If a failure branch is defined at that step, follow it from
   the same caller. Results depend on saved architecture metadata.
6. Choose **Export Mermaid** to save a sequence diagram with sync and async
   arrows, branches and optional latency assumptions.

![Playback paused on an asynchronous publish step](images/request-flow.png)

Workflow definitions represent proposed business interactions. The application
does not import or display observed distributed traces. Editing a definition
uses its current workflow revision and leaves the associated architecture
snapshot intact. Choosing a different architecture version starts a new step
sequence so each reference can be checked against that version.

## API

Paths below extend `/api/v1/projects/{project}/architectures/{id}`.
Authentication and authorization use the same owner checks as version history.
The schemas are in [OpenAPI](../contracts/openapi.json).

| Method and path | Purpose |
| --- | --- |
| POST `/drift` | Compare uploaded text with an intended version |
| POST `/drift/proposals` | Re-derive and save selected changes against a branch revision |
| GET `/drift/proposals`, GET `/drift/proposals/{proposal}` | List or review saved proposals |
| POST `/drift/proposals/{proposal}/resolve` | Accept or reject a proposal |
| GET or POST `/workflows` | List or create proposed request definitions |
| PUT or DELETE `/workflows/{workflow}` | Update or delete a definition at its expected workflow revision |
| POST `/workflows/playback` | Validate a definition, run an optional failure scenario and produce playback paths with Mermaid |

Workflow limits are 40 steps per path and eight alternatives. The read APIs
list up to 100 recent workflows or proposals per architecture. Files and
reports themselves are transient. Saved drift proposals retain the selected
findings and reviewed graph, with a reference to the original version.
