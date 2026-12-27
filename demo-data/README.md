# Demo inputs

The service map reads build identities from live services without seed data.
[The API demo](../scripts/demo.py) creates a synthetic account, project, graph
and analysis job each time it runs. The graph connects `api` to `store` and
leaves `orphan` isolated. Records remain in local development volumes.

[orders.json](orders.json) is a schema version 1 import document for
`./scripts/demo.py --graph`. Its citation is synthetic. The example connects
a grouped Java service to a PostgreSQL database and includes a decision and
a proposal. No document lookup or model call is involved.

[notification-proposal.json](notification-proposal.json) is a real
`qwen3:4b-instruct` proposal exported from the [review page](../docs/images/generation-review.png).
It includes ELK layout, Java-assigned UUIDs, prompt version, measured calls,
risk and assumptions. The project contained no matching documents.
[notification.json](notification.json) contains just the corresponding
import fields. Use it in **Dashboard → Import** to reproduce the
[saved editor view](../docs/images/generated-workspace.png) without inference.
See [the generation guide](../docs/generation.md) to rerun the example.

[notification-evidence.json](notification-evidence.json) is a second real
proposal using automatic style selection and a synthetic project document.
The broker cites the retrieved excerpt from revision 1. The document ID
belongs to the isolated test project and confers no access. This run used
the validation endpoint only and left that project's architecture list empty.

[Infrastructure tests](../scripts/integration.py) use separate disposable
volumes. Keep credentials, personal data, production diagrams and model
weights out of this directory.

[Portfolio versions](portfolio-versions.json) records two real architecture
versions returned by a local ARM64 stack, their semantic comparison and
the Java simulator's replica-outage results. The seed is the synthetic
notification example. The broker changes from one replica to two active
replicas while retaining its ID. Regenerate on a disposable local stack
using `./scripts/record-portfolio.py > /tmp/portfolio-versions.json`.
Review the output before replacing the fixture. Version IDs will differ.
The [static demo](../frontend/portfolio/main.tsx) also uses the recorded
RAG pair and the two cache and Kafka change reviews. It cannot reach
the live services.
