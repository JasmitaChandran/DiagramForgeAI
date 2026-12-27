#!/usr/bin/env python3
"""Exercise a new, disposable Compose project. Never stop or modify the developer's stack."""
from concurrent.futures import ThreadPoolExecutor
import http.client
import json
import os
from pathlib import Path
import secrets
import shutil
import tempfile
import subprocess
from threading import Barrier
import time
import uuid
from jsonschema import Draft202012Validator

ROOT = Path(__file__).resolve().parents[1]
PROJECT = "df-it-" + uuid.uuid4().hex[:10]
OVERLAY = ["-f", "docker-compose.test.yml"]
ENV = dict(os.environ, GATEWAY_PORT="0", WEB_PORT="0", REQUEST_LIMIT="90", TRACE_EXPORT="false",
           CORS_ORIGINS="http://127.0.0.1:5173", COMPOSE_PROFILES="", JWT_TTL_SECONDS="900")
for line in (ROOT / ".env.example").read_text().splitlines():
    if line.endswith("_PASSWORD="):
        ENV[line[:-1]] = secrets.token_hex(32)


def compose(*args, capture=True, stdin=None):
    command = ["docker", "compose", "-f", "compose.yaml", *OVERLAY, "-p", PROJECT, *args]
    result = subprocess.run(command, cwd=ROOT, env=ENV, text=True, input=stdin, check=True,
                            stdout=subprocess.PIPE if capture else None)
    return result.stdout.strip() if capture else ""


def sql(database, statement):
    return compose("exec", "-T", "postgres", "psql", "-X", "-qAt", "-v", "ON_ERROR_STOP=1",
                   "-U", "postgres", "-d", database, stdin=statement)


def eventually(check, timeout=20):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        value = check()
        if value:
            return value
        time.sleep(0.4)
    raise AssertionError("Timed out waiting for " + str(check))


class Api:
    def __init__(self, service):
        self.port = int(compose("port", service, "8080").rsplit(":", 1)[1])

    def call(self, path, token=None, body=None, status=200, headers=None, method=None, chunked=False):
        cid = str(uuid.uuid4())
        h = {"X-Correlation-ID": cid, **(headers or {})}
        if token:
            h["Authorization"] = "Bearer " + token
        if body is not None:
            h["Content-Type"] = "application/json"
            body = json.dumps(body).encode()
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=32)
        try:
            if chunked:
                body = iter([body[:1000], body[1000:]])
            conn.request(method or ("POST" if body is not None else "GET"), "/api/v1" + path, body, h,
                         encode_chunked=chunked)
            response = conn.getresponse()
            data = response.read()
            allowed = status if isinstance(status, tuple) else (status,)
            assert response.status in allowed, f"{path} returned {response.status}, expected {status}"
            status = response.status
            assert response.getheader("X-Correlation-ID") == cid, f"Missing correlation for {path}"
            if status >= 400:
                assert "application/problem+json" in response.getheader("Content-Type", ""), path
                error = json.loads(data)
                assert error["status"] == status and error["correlationId"] == cid, path
                if status == 429:
                    assert int(response.getheader("Retry-After")) > 0
                return None
            if status == 204:
                if method == "OPTIONS":
                    assert response.getheader("Access-Control-Allow-Origin") == h["Origin"]
                return None
            if path.endswith("/events"):
                assert response.getheader("Content-Type", "").startswith("text/event-stream")
                return [json.loads(line[6:]) for line in data.decode().splitlines() if line.startswith("data: ")]
            return json.loads(data)
        finally:
            conn.close()


def boundaries():
    for db in ("architecture", "ai", "knowledge"):
        for role in ("architecture", "ai", "knowledge"):
            actual = sql("postgres", f"select has_database_privilege('{role}_app','{db}_db','CONNECT')")
            assert actual == ("t" if db == role else "f"), (role, db)
        vector = sql(db + "_db", "select count(*) from pg_extension where extname='vector'")
        assert vector == ("1" if db == "knowledge" else "0")
        assert sql(db + "_db", "select bool_and(success) from flyway_schema_history") == "t"
        for other in {"architecture", "ai", "knowledge"} - {db}:
            result = compose("exec", "-T", "-e", "CHECK_DB=" + other + "_db", "postgres", "sh", "-ec",
                             'if psql -U "' + db + '_app" -d "$CHECK_DB" -c "select 1" 2>&1; then exit 1; fi')
            assert "permission denied for database" in result, (db, other)
    for service, port in [("architecture-service", 8081), ("ai-orchestration-service", 8082),
                          ("knowledge-service", 8083)]:
        code = compose("exec", "-T", "api-gateway", "curl", "-sS", "-o", "/dev/null", "-w", "%{http_code}",
                       "-H", "X-User-Id: " + str(uuid.uuid4()), f"http://{service}:{port}/api/v1/projects")
        assert code == "401", service
    print("PASS isolated databases, vector scope, Flyway, downstream authentication and Docker DNS", flush=True)


def exercise(api, web):
    preflight = {"Access-Control-Request-Method": "POST", "Access-Control-Request-Headers": "authorization,content-type"}
    api.call("/projects", method="OPTIONS", status=204, headers={**preflight, "Origin": "http://127.0.0.1:5173"})
    api.call("/projects", method="OPTIONS", status=403, headers={**preflight, "Origin": "https://denied.invalid"})
    api.call("/projects", status=401)
    api.call("/%61uth/login", body={}, status=400)
    api.call("/auth/login;extra", body={}, status=400)
    api.call("/projects", body={"name": "x" * 9000}, status=413)
    api.call("/projects", body={"name": "x" * 9000}, status=413, chunked=True)
    print("PASS CORS, request correlation and bounded fixed and chunked requests", flush=True)

    def credentials():
        return {"email": uuid.uuid4().hex + "@example.invalid", "password": secrets.token_urlsafe(24)}

    owner, stranger = credentials(), credentials()
    api.call("/auth/register", body=owner, status=201)
    api.call("/auth/register", body=owner, status=409)
    api.call("/auth/login", body=dict(owner, password=secrets.token_urlsafe(24)), status=401)
    token = api.call("/auth/login", body=owner)["accessToken"]
    other = api.call("/auth/register", body=stranger, status=201)["accessToken"]
    api.call("/projects", token[:-6] + "abcdef", status=401)
    api.call("/projects", token, {"name": "  "}, status=400)
    project = api.call("/projects", token, {"name": "Example"}, 201)
    path = "/projects/" + project["id"]
    assert api.call(path, token) == project
    assert api.call("/projects", other) == []
    api.call(path, other, status=404, headers={"X-User-Id": "forged"})
    api.call(path + "/versions", token, {"nodes": ["api"], "edges": [{"from": "api", "to": "db"}]}, 400)
    graph = {"nodes": ["api", "store", "orphan"], "edges": [{"from": "api", "to": "store"}]}
    version = api.call(path + "/versions", token, graph, 201)
    api.call(path + "/versions/" + version["versionId"], other, status=404)
    assert api.call(path + "/versions/" + version["versionId"], token)["graph"] == graph
    print("PASS salted password login, JWT signature enforcement, project ownership and graph validation", flush=True)

    job_input = {"kind": "ANALYSIS", "versionId": version["versionId"]}
    api.call(path + "/jobs", other, job_input, 404)
    job = api.call(path + "/jobs", token, job_input, 202)
    job_path = path + "/jobs/" + job["id"]
    assert job["state"] == "QUEUED"
    api.call(job_path, other, status=404)
    api.call(job_path + "/events", other, status=404, headers={"Accept": "text/event-stream"})
    events = web.call(job_path + "/events", token, headers={"Accept": "text/event-stream"})
    assert [e["state"] for e in events] == ["QUEUED", "RUNNING", "SUCCEEDED"], events
    resumed = web.call(job_path + "/events", token, headers={"Last-Event-ID": str(events[0]["seq"])})
    assert resumed == events[1:]
    result = api.call(job_path, token)
    assert result["result"] == {"nodes": 3, "edges": 1, "isolated": ["orphan"]}, result["state"]
    request = {"kind": "GENERATION", "prompt": "Example graph", "style": "LAYERED"}
    for invalid in (dict(request, style="UNSUPPORTED"), dict(request, prompt="   "),
                    dict(request, prompt="bad\u0000input"), dict(request, prompt="x" * 4001)):
        api.call(path + "/jobs", token, invalid, 400)
    api.call(job_path, token, method="DELETE", status=409)
    failed = api.call(path + "/jobs", token, request, 202)
    failed_path = path + "/jobs/" + failed["id"]
    assert api.call(failed_path + "/events", token)[-1]["state"] == "FAILED"
    assert api.call(failed_path, token)["failure"] == "MODEL_DISABLED"
    api.call(failed_path, other, method="DELETE", status=404)
    api.call(failed_path, token, method="DELETE", status=409)
    assert sql("ai_db", f"select prompt is null and context is null from ai.jobs where id='{failed['id']}'") == "t"
    print("PASS authorized REST, asynchronous analysis, SSE replay via Nginx and explicit generation failure", flush=True)

    upload = {"title": "Notes", "content": "A local document"}
    api.call(path + "/documents", other, upload, 404)
    doc = api.call(path + "/documents", token, upload, 202)
    doc_path = path + "/documents/" + doc["id"]
    api.call(doc_path, other, status=404)
    eventually(lambda: api.call(doc_path, token)["state"] == "INDEXED")
    assert api.call(path + "/documents", token) == [{"id": doc["id"], "title": "Notes", "state": "INDEXED"}]
    api.call(path + "/documents", other, status=404)
    assert api.call(doc_path, token)["content"] == upload["content"]
    search = path + "/documents/search"
    query = {"query": "local document", "mode": "HYBRID"}
    api.call(search, other, query, 404)
    result = api.call(search, token, query)
    assert result["mode"] == "LEXICAL" and len(result["hits"]) == 1
    chunk = doc_path + "/chunks/" + result["hits"][0]["chunkId"]
    assert api.call(chunk, token)["excerpt"] == upload["content"]
    api.call(chunk, other, status=404)
    api.call(search, token, dict(query, mode="SEMANTIC"), 503)
    second = api.call("/projects", token, {"name": "Other"}, 201)
    api.call(doc_path.replace(project["id"], second["id"]), token, status=404)
    api.call(job_path.replace(project["id"], second["id"]), token, status=404)
    eventually(lambda: sql("architecture_db", "select count(*) from event_inbox where event_type='DocumentIndexed'") == "1")
    print("PASS document upload, full-text indexing, event receipt and cross-project resource isolation", flush=True)
    # Keep graph traffic in a separate authenticated rate window from outage probes.
    graph_owner = api.call("/auth/register", body=credentials(), status=201)["accessToken"]
    graph_engine(api, graph_owner, other)
    revision_owner = api.call("/auth/register", body=credentials(), status=201)["accessToken"]
    revision_engine(api, revision_owner, other)
    explore_engine(api, revision_owner, other)
    return job, token


def graph_engine(api, token, other):
    example = json.loads((ROOT / "demo-data/orders.json").read_text())
    graph = example["graph"]
    project = api.call("/projects", token, {"name": "Graphs"}, 201)
    root = "/projects/" + project["id"]
    base = root + "/architectures"
    api.call(root + "?revision=0", other, {"name": "Foreign"}, 404, method="PUT")
    assert api.call(root + "?revision=0", token, {"name": "Checkout"}, method="PUT")["revision"] == 1
    api.call(root + "?revision=0", token, status=409, method="DELETE")
    model = api.call(base + "/import", token, example, 201)
    path = base + "/" + model["id"]
    contract = json.loads((ROOT / "contracts/openapi.json").read_text())
    Draft202012Validator({"components": contract["components"], "$ref": "#/components/schemas/Architecture"}).validate(model)
    api.call(path + "?owner=" + model["version"]["authorId"], other, status=404)
    assert model["issues"] == [] and model["branch"]["revision"] == 0
    assert api.call(path + "/export", token) == example
    assert api.call(base + "?q=postGRES", token)[0]["id"] == model["id"]
    assert api.call(base + "?q=no_match", token) == []
    change = {"architectureId": model["id"], "baseVersionId": model["version"]["id"], "revision": 0,
              "requestedChange": "Add Redis caching to Order Service"}
    api.call(root + "/jobs/modify", other, change, 404)
    api.call(root + "/jobs/modify", token, dict(change, revision=1), 409)
    api.call(root + "/jobs/modify", token, dict(change, baseVersionId=str(uuid.uuid4())), 409)
    api.call(root + "/jobs/modify", token, dict(change, requestedChange=" "), 400)
    modification = api.call(root + "/jobs/modify", token, change, 202)
    job_path = root + "/jobs/" + modification["id"]
    eventually(lambda: api.call(job_path, token)["state"] == "FAILED")
    assert api.call(job_path, token)["failure"] == "MODEL_DISABLED"
    api.call(path + "/proposals", token, {"jobId": modification["id"]}, 409)
    api.call(path + "/proposals", other, {"jobId": modification["id"]}, 404)
    api.call(path + "/proposals/" + modification["id"] + "/accept", token, {"operationIds": []}, 400)
    assert api.call(path, token)["version"]["id"] == model["version"]["id"]
    print("PASS modification ownership, invalid input, stale version, disabled model and approval guards", flush=True)
    history = path + "/versions/" + model["version"]["id"]
    for p in (base, path, path + "/export", history):
        api.call(p, other, status=404)
    api.call(path + "/graph?revision=0", other, graph, 404, method="PUT")
    api.call(path + "?revision=0", other, status=404, method="DELETE")
    api.call(path + "/graph", token, graph, 400, method="PUT")
    duplicate = dict(graph, nodes=graph["nodes"] * 2)
    assert not api.call(base + "/validate", token, duplicate)["valid"]
    first, second = graph["nodes"]
    for changes, code in [({"groupId": str(uuid.uuid4())}, "MISSING_GROUP"),
                          ({"deployment": dict(first["deployment"], replicas=1)}, "REDUNDANCY_REQUIRES_REPLICAS"),
                          ({"configuration": {"bad key": "invalid"}}, "INVALID_FIELDS")]:
        candidate = dict(graph, nodes=[dict(first, **changes), second])
        report = api.call(base + "/validate", token, candidate)
        assert not report["valid"] and report["issues"][0]["code"] == code
    api.call(path + "/nodes/" + first["id"] + "?revision=0", token, method="DELETE", status=422)
    api.call(path + "/graph?revision=0", token, duplicate, 422, method="PUT")
    for bad in ("UNKNOWN", 0):
        invalid = dict(graph, edges=[dict(graph["edges"][0], communicationType=bad)])
        api.call(path + "/graph?revision=0", token, invalid, 400, method="PUT")
    api.call(path + "/groups/" + graph["groups"][0]["id"] + "?revision=0", token, status=422, method="DELETE")
    changed = api.call(path + "/graph?revision=0", token, dict(graph, edges=[], decisions=[], proposals=[]), method="PUT")
    assert changed["issues"][0]["code"] == "DISCONNECTED_COMPONENTS"
    assert api.call(history, token)["graph"] == graph
    audit_body = {"versionId": model["version"]["id"], "settings": {"weights": {"TRANSPORT": 3}}}
    audit = api.call(path + "/audit", token, audit_body)
    Draft202012Validator({"components": contract["components"], "$ref": "#/components/schemas/HealthReport"}).validate(audit)
    assert len(audit["results"]) >= 15 and audit["overall"]["unknownChecks"] > 0
    defaults = {"versionId": audit_body["versionId"]}
    cached = api.call(path + "/audit", token, defaults)
    assert api.call(path + "/audit", token, defaults) == cached
    api.call(path + "/audit", other, defaults, 404)
    assert api.call(path + "/audit", token, {"versionId": changed["version"]["id"]})["versionId"] == changed["version"]["id"]
    metrics = compose("exec", "-T", "architecture-service", "curl", "-fsS", "http://127.0.0.1:8081/actuator/prometheus")
    assert 'diagramforge_audit_cache_total{outcome="hit"' in metrics
    compose("stop", "audit-cache")
    assert api.call(path + "/audit", token, defaults) == cached
    compose("start", "audit-cache")
    print("PASS audit cache hit, revision separation, ownership and uncached fallback", flush=True)
    api.call(path + "/audit", other, audit_body, 404)
    api.call(path + "/audit", token, dict(audit_body, settings={"weights": {"TYPO": 3}}), 422)
    api.call(path + "/audit", token, dict(audit_body, settings={"maxFanOut": 0}), 400)
    scenario = {"kind": "NETWORK_TIMEOUT", "targetId": graph["edges"][0]["id"]}
    simulation = {"versionId": audit_body["versionId"], "compareVersionId": changed["version"]["id"], "scenario": scenario}
    preview = api.call(path + "/simulate", token, simulation)
    Draft202012Validator({"components": contract["components"], "$ref": "#/components/schemas/SimulationComparison"}).validate(preview)
    assert preview["runs"][0]["edges"][0]["state"] == "UNAVAILABLE"
    assert not preview["runs"][1]["applicable"]
    api.call(path + "/simulate", other, simulation, 404)
    api.call(path + "/simulate", token, dict(simulation, compareVersionId=str(uuid.uuid4())), 404)
    api.call(path + "/simulate", token, dict(simulation, scenario=dict(scenario, targetId=first["id"])), 422)
    explanation = {"architectureId": model["id"], "versionId": audit_body["versionId"], "kind": "SIMULATION",
                   "elementId": scenario["targetId"], "scenario": scenario}
    api.call(root + "/jobs/explain", other, explanation, 404)
    api.call(root + "/jobs/explain", token, dict(explanation, elementId=str(uuid.uuid4())), 422)
    explain_job = api.call(root + "/jobs/explain", token, explanation, 202)
    explain_path = root + "/jobs/" + explain_job["id"]
    eventually(lambda: api.call(explain_path, token)["state"] == "FAILED")
    assert api.call(explain_path, token)["failure"] == "MODEL_DISABLED"
    assert api.call(path, token)["version"] == changed["version"]
    print("PASS immutable owner-scoped audits, settings, simulation comparison and optional explanations", flush=True)
    api.call(path + "?revision=0", token, {"name": "Stale"}, 409, method="PUT")
    edge = graph["edges"][0]
    result = api.call(path + "/edges?revision=1", token, edge)
    assert result["issues"] == []
    node = graph["nodes"][0]
    node_path = path + "/nodes/" + node["id"]
    assert api.call(node_path, token) == node
    api.call(node_path + "?revision=2", token, dict(node, displayName="Renamed"), method="PUT")
    result = api.call(node_path + "?revision=3", token, method="DELETE")
    assert result["version"]["graph"]["edges"] == []
    api.call(path + "/groups/" + graph["groups"][0]["id"] + "?revision=4", token, method="DELETE")
    api.call(path + "?revision=5", token, {"name": "Updated"}, method="PUT")
    job = api.call(root + "/jobs", token, {"kind": "ANALYSIS", "versionId": model["version"]["id"]}, 202)
    job_path = root + "/jobs/" + job["id"]
    assert api.call(job_path + "/events", token)[-1]["state"] == "SUCCEEDED"
    assert api.call(job_path, token)["result"] == {"nodes": 2, "edges": 1, "isolated": []}
    api.call(path + "?revision=6", token, status=204, method="DELETE")
    api.call(path, token, status=404)
    api.call(root + "/versions/" + model["version"]["id"], token, status=404)
    new = api.call(base, token, {"name": "Empty"}, 201)
    empty_job = api.call(root + "/jobs", token, {"kind": "ANALYSIS", "versionId": new["branch"]["headId"]}, 202)
    empty_job_path = root + "/jobs/" + empty_job["id"]
    assert api.call(empty_job_path + "/events", token)[-1]["state"] == "FAILED"
    assert api.call(empty_job_path, token)["failure"] == "EMPTY_GRAPH"
    empty = base + "/" + new["id"]
    group = graph["groups"][0]
    api.call(empty + "/groups?revision=0", token, group)
    group_path = empty + "/groups/" + group["id"]
    assert api.call(group_path, token) == group
    api.call(group_path + "?revision=1", token, dict(group, name="App"), method="PUT")
    api.call(empty + "/nodes?revision=2", token, node)
    api.call(empty + "/nodes?revision=3", token, node, 422)
    api.call(empty + "/nodes?revision=3", token, graph["nodes"][1])
    api.call(empty + "/edges?revision=4", token, edge)
    edge_path = empty + "/edges/" + edge["id"]
    assert api.call(edge_path, token) == edge
    api.call(edge_path + "?revision=5", token, dict(edge, timeoutMs=10), method="PUT")
    api.call(edge_path + "?revision=6", token, method="DELETE")
    api.call(root + "?revision=1", token, status=204, method="DELETE")
    for p in (root, base + "/" + new["id"], job_path):
        api.call(p, token, status=404)
    print("PASS architecture CRUD, search, history, graph validation, isolation, import/export and analysis", flush=True)


def revision_engine(api, token, other):
    contract = json.loads((ROOT / "contracts/openapi.json").read_text())

    def validate(schema, response):
        Draft202012Validator({"components": contract["components"],
                             "$ref": "#/components/schemas/" + schema}).validate(response)

    project = api.call("/projects", token, {"name": "Branch tests"}, 201)
    root = "/projects/" + project["id"]
    base = root + "/architectures"
    model = api.call(base, token, {"name": "Decisions"}, 201)
    path = base + "/" + model["id"]
    initial = model["version"]["id"]

    def commit(branch, revision):
        return {"branch": branch, "revision": revision, "message": "Test revision"}

    api.call(path + "/timeline", other, status=404)
    fork = {"name": "delivery", "versionId": initial}
    api.call(path + "/branches", other, fork, 404)
    api.call(path + "/branches", token, fork, 201)
    api.call(path + "/branches", token, fork, 409)
    adr = {"id": str(uuid.uuid4()), "status": "ACCEPTED", "title": "Use RabbitMQ",
           "rationale": "Straightforward work queues", "decision": "Use RabbitMQ", "nodeIds": []}
    side = api.call(path + "/decisions", token, {"commit": commit("delivery", 0), "decision": adr, "create": True})
    assert api.call(path + "/branches/delivery", token) == side
    assert api.call(path + "/decisions", token) == []
    assert api.call(path + "/decisions?branch=delivery&q=queues", token) == [adr]
    assert sql("architecture_db", "select count(*) from event_outbox where body->>'eventType'="
               "'ArchitectureDecisionChanged' and body->>'projectId'='" + project["id"] + "'") == "0"
    merge = {"commit": commit("main", 0), "source": "delivery", "sourceHead": side["version"]["id"],
             "targetHead": initial, "resolutions": {}}
    preview = api.call(path + "/merge/preview", token, merge)
    validate("MergePreview", preview)
    assert preview["baseId"] == initial
    moved = api.call(path + "/commits", token, {"commit": commit("delivery", 1)})
    validate("Architecture", moved)
    api.call(path + "/merge", token, merge, 409)
    assert api.call(path, token) == model
    merge["sourceHead"] = moved["version"]["id"]
    api.call(path + "/merge", other, merge, 404)
    result = api.call(path + "/merge", token, merge)["version"]
    assert result["mergeParentId"] == moved["version"]["id"] and result["parentId"] == initial
    api.call(path + "/merge", token, merge, 409)
    diff = api.call(path + "/compare?from=" + initial + "&to=" + result["id"], token)
    validate("SemanticDiff", diff)
    assert diff["changes"][0]["category"] == "DOCUMENTATION"
    lookup = root + "/documents/decisions"
    query = {"architectureId": model["id"], "query": "Swap RabbitMQ for Kafka", "topK": 4}
    api.call(lookup, other, query, 404)
    eventually(lambda: len(api.call(lookup, token, query)) == 1)
    hit = api.call(lookup, token, query)[0]
    validate("DecisionHit", hit)
    assert hit["decisionId"] == adr["id"]
    replacement = dict(adr, id=str(uuid.uuid4()), supersedes=[adr["id"]], title="Kafka",
                       decision="Use Kafka", rationale="Replay delivery logs")
    api.call(path + "/decisions", token, {"commit": commit("main", 1), "decision": replacement, "create": True})
    history = path + "/decisions/" + adr["id"] + "/history"
    api.call(history, other, status=404)
    revisions = api.call(history, token)
    validate("DecisionRevision", revisions[0])
    assert revisions[0]["decision"]["status"] == "SUPERSEDED"
    eventually(lambda: [d["decisionId"] for d in api.call(lookup, token, query)] == [replacement["id"]])
    restored = api.call(path + "/restore", token, {"commit": commit("main", 2), "versionId": initial})
    assert restored["version"]["restoredFromId"] == initial and restored["version"]["id"] != initial
    assert api.call(path + "/versions/" + result["id"], token) == result
    timeline = api.call(path + "/timeline", token)
    assert len(timeline) == 6
    for entry in timeline:
        validate("TimelineEntry", entry)
    proposed = dict(adr, id=str(uuid.uuid4()), status="PROPOSED")
    api.call(path + "/decisions", token, {"commit": commit("main", 3), "decision": proposed, "create": True})
    rejected = dict(proposed, status="REJECTED")
    api.call(path + "/decisions", token, {"commit": commit("main", 4), "decision": rejected, "create": False})
    assert api.call(path + "/decisions?status=ACCEPTED", token) == []
    assert api.call(path + "/decisions?status=REJECTED", token) == [rejected]
    api.call(path + "/decisions", token, {"commit": commit("main", 5), "decision": proposed, "create": False}, 422)
    eventually(lambda: api.call(lookup, token, query) == [])
    print("PASS branch isolation, merge ancestry, stale heads, ADR recall, supersession and restore", flush=True)


def explore_engine(api, token, other):
    contract = json.loads((ROOT / "contracts/openapi.json").read_text())

    def validate(schema, response):
        Draft202012Validator({"components": contract["components"],
                             "$ref": "#/components/schemas/" + schema}).validate(response)

    project = api.call("/projects", token, {"name": "Exploration"}, 201)
    base = "/projects/" + project["id"] + "/architectures"
    seed = json.loads((ROOT / "demo-data/orders.json").read_text())
    demo = api.call(base + "/import", token, seed, 201)
    path = base + "/" + demo["id"]
    source, target = seed["graph"]["nodes"]
    link = seed["graph"]["edges"][0]
    version = demo["version"]["id"]
    text = ("services:\n  frontend:\n    image: nginx:1.27\n    depends_on: [database]\n"
            "  database:\n    image: redis:8\n  queue:\n    image: rabbitmq:4\n")
    body = {"versionId": version, "files": [{"format": "COMPOSE", "text": text}],
            "mapping": {source["id"]: "frontend", target["id"]: "database"}, "completeInventory": False}
    api.call(path + "/drift", other, body, 404)
    api.call(path + "/drift", token, dict(body, mapping={str(uuid.uuid4()): "frontend"}), 422)
    api.call(path + "/drift", token, dict(body, files=[{"format": "COMPOSE", "text": "services: &a [*a]"}]), 422)
    report = api.call(path + "/drift", token, body)
    validate("DriftReport", report)
    finding = next(f for f in report["findings"] if f["entity"] == "queue" and f["actionable"])
    assert finding["classification"] == "POSSIBLE_MISMATCH"
    props = path + "/drift/proposals"
    proposal = {"input": body, "branch": "main", "revision": 0, "selected": [finding["id"]]}
    api.call(props, token, dict(proposal, selected=[str(uuid.uuid4())]), 422)
    review = api.call(props, token, proposal, 201)
    validate("DriftReview", review)
    review_path = props + "/" + review["proposal"]["id"]
    api.call(review_path, other, status=404)
    api.call(review_path + "/resolve", other, {"accept": True}, 404)
    assert api.call(path, token) == demo
    stale = api.call(props, token, proposal, 201)
    stale_path = props + "/" + stale["proposal"]["id"] + "/resolve"
    resolved = api.call(review_path + "/resolve", token, {"accept": True})
    validate("DriftResolution", resolved)
    assert resolved["saved"]["version"]["parentId"] == version
    assert resolved["review"]["proposal"]["state"] == "ACCEPTED"
    api.call(stale_path, token, {"accept": True}, 409)
    assert api.call(stale_path, token, {"accept": False})["review"]["proposal"]["state"] == "REJECTED"
    assert len(api.call(props, token)) == 2

    workflows = path + "/workflows"
    definition = {"name": "Review order", "versionId": version,
                  "steps": [{"edgeId": link["id"], "label": "Confirm order"}],
                  "branches": [{"label": "Stop on timeout", "trigger": "ON_FAILURE", "atStep": 0, "steps": []}]}
    api.call(workflows, other, {"definition": definition}, 404)
    api.call(workflows, token, {"definition": dict(definition, steps=[{"edgeId": str(uuid.uuid4()), "label": "Missing"}])}, 422)
    saved = api.call(workflows, token, {"definition": definition}, 201)
    validate("StoredWorkflow", saved)
    assert api.call(workflows, token) == [saved]
    assert api.call(workflows + "?offset=1", token) == []
    api.call(workflows + "?offset=-1", token, status=400)
    api.call(path + "/drift/proposals?offset=-1", token, status=400)
    run = api.call(workflows + "/playback", token, {"workflow": definition,
                   "scenario": {"kind": "NETWORK_TIMEOUT", "targetId": link["id"]}})
    validate("WorkflowPlayback", run)
    assert run["paths"][0]["steps"][0]["state"] == "UNAVAILABLE"
    assert "sequenceDiagram" in run["mermaid"] and "Stop on timeout" in run["mermaid"]
    item = workflows + "/" + saved["id"]
    api.call(item, token, {"revision": 1, "definition": definition}, 409, method="PUT")
    edited = api.call(item, token, {"revision": 0, "definition": dict(definition, name="Order request")}, method="PUT")
    assert edited["revision"] == 1
    api.call(item + "?revision=1", other, status=404, method="DELETE")
    api.call(item + "?revision=1", token, status=204, method="DELETE")
    assert api.call(workflows, token) == []
    print("PASS safe drift reports, version-bound proposals, workflow persistence, isolation, fault overlay and Mermaid", flush=True)

    exports = path + "/documentation/exports"
    export = {"versionId": version, "format": "PDF", "action": "PRINT"}
    api.call(exports, other, export, 404)
    api.call(exports, token, dict(export, versionId=str(uuid.uuid4())), 404)
    api.call(exports, token, dict(export, action="DOWNLOAD"), 422)
    logged = api.call(exports, token, export, 201)
    validate("DocumentationExport", logged)
    assert logged["versionId"] == version and api.call(exports, token) == [logged]
    api.call(exports, other, status=404)
    endpoint = "/projects/" + project["id"] + "/jobs/documentation"
    request = {"architectureId": demo["id"], "versionId": version, "nodeId": source["id"]}
    api.call(endpoint, other, request, 404)
    api.call(endpoint, token, dict(request, nodeId=str(uuid.uuid4())), 422)
    submitted = api.call(endpoint, token, request, 202)
    job_path = endpoint.replace("/documentation", "/" + submitted["id"])
    assert api.call(job_path + "/events", token)[-1]["state"] == "FAILED"
    assert api.call(job_path, token)["failure"] == "MODEL_DISABLED"
    print("PASS versioned export history, ownership, source component checks and disabled commentary", flush=True)


def validate_contracts():
    schema = json.loads((ROOT / "contracts/events/v1.schema.json").read_text())
    Draft202012Validator.check_schema(schema)
    validator = Draft202012Validator(schema, format_checker=Draft202012Validator.FORMAT_CHECKER)
    seen = set()
    for db in ("architecture_db", "ai_db", "knowledge_db"):
        events = json.loads(sql(db, "select jsonb_agg(body) from event_outbox"))
        for event in events:
            validator.validate(event)
            seen.add(event["eventType"])
            assert not validator.is_valid(dict(event, schemaVersion=2))
    assert {"ArchitectureDecisionChanged", "ArchitectureVersionCreated", "ArchitectureAnalysisRequested", "ArchitectureAnalysisCompleted",
            "ArchitectureGenerationRequested", "ArchitectureGenerationFailed", "DocumentUploaded",
            "DocumentIndexed", "ArchitectureAnalysisFailed"} <= seen
    print("PASS nine real event types against versioned JSON Schema", flush=True)


def delivery(job):
    cid = uuid.UUID(job["correlationId"])
    job_id = uuid.UUID(job["id"])
    request = f"body->>'correlationId'='{cid}' and body->>'eventType'='ArchitectureAnalysisRequested'"
    event_id = uuid.UUID(sql("ai_db", f"select event_id from event_outbox where {request} and published_at is not null"))
    assert sql("architecture_db", f"select correlation_id from event_inbox where event_id='{event_id}'") == str(cid)
    assert sql("ai_db", f"select count(*) from ai.job_progress where job_id='{job_id}'") == "3"
    # Simulate a publisher crash after RabbitMQ persisted the event but before the database commit.
    sql("ai_db", f"update event_outbox set published_at=null where event_id='{event_id}'")
    eventually(lambda: sql("ai_db", f"select attempts from event_outbox where event_id='{event_id}' and published_at is not null") == "2")
    # The next malformed request follows the duplicate on the same durable queue.
    poison = uuid.uuid4()
    sql("ai_db", f"""
        insert into event_outbox(event_id,body)
        select '{poison}', jsonb_set(body - 'payload' || jsonb_build_object('payload', (body->'payload') - 'versionId'),
                                  '{{eventId}}',to_jsonb('{poison}'::text))
        from event_outbox where event_id='{event_id}'
    """)

    def dead_lettered():
        rows = compose("exec", "-T", "-u", "rabbitmq", "rabbitmq", "rabbitmqctl", "-q",
                       "list_queues", "name", "messages_ready", "durable")
        return any(line.split() == ["df.architecture-service.v1.dlq", "1", "true"] for line in rows.splitlines())

    eventually(dead_lettered, 30)
    assert sql("architecture_db", f"select count(*) from event_inbox where event_id='{poison}'") == "0"
    assert sql("architecture_db", f"select count(*) from event_outbox where body->>'correlationId'='{cid}'") == "1"
    assert sql("ai_db", f"select count(*) from ai.job_progress where job_id='{job_id}'") == "3"
    print("PASS publisher confirms, duplicate suppression, transactional rollback and durable dead-lettering", flush=True)


def faults(api, job, token):
    path = "/projects/" + job["projectId"]
    compose("stop", "rabbitmq")
    data = {"kind": "ANALYSIS", "versionId": str(uuid.uuid4())}
    delayed = api.call(path + "/jobs", token, data, 202)
    cid = uuid.UUID(delayed["correlationId"])
    condition = f"body->>'correlationId'='{cid}'"
    eventually(lambda: sql("ai_db", f"select count(*) from event_outbox where {condition} and attempts>0 "
                                   "and published_at is null and available_at>now()") == "1")
    assert api.call(path + "/jobs/" + delayed["id"], token)["state"] == "QUEUED"
    pending = {"kind": "GENERATION", "prompt": "Offline capacity check", "rag": False}
    start = Barrier(4, timeout=10)

    def enqueue():
        start.wait()
        return api.call(path + "/jobs", token, pending, (202, 429))

    with ThreadPoolExecutor(max_workers=4) as pool:
        requests = [pool.submit(enqueue) for _ in range(4)]
        accepted = [job for request in requests if (job := request.result()) is not None]
    ids = {job["id"] for job in accepted}
    assert len(accepted) == len(ids) == 2 and all(job["state"] == "QUEUED" for job in accepted)
    api.call(path + "/jobs", token, pending, 429)
    assert sql("ai_db", "select count(*) from ai.jobs where kind='GENERATION' and state='QUEUED'") == "2"
    for queued in ids:
        assert api.call(path + "/jobs/" + queued, token, method="DELETE")["state"] == "CANCELLED"
    print("PASS concurrent generation capacity during broker outage, explicit refusal and cancellation", flush=True)
    compose("start", "rabbitmq")
    eventually(lambda: sql("ai_db", f"select state from ai.jobs where correlation_id='{cid}'") == "FAILED", 50)
    assert api.call(path + "/jobs/" + delayed["id"], token)["failure"] == "VERSION_UNAVAILABLE"
    assert int(sql("ai_db", f"select attempts from event_outbox where {condition} and published_at is not null")) >= 2
    print("PASS broker outage, retained outbox, delayed retry and job recovery", flush=True)

    # Use a separate principal's fixed window for an exact shared limit check.
    limit_user = api.call("/auth/register", body={"email": uuid.uuid4().hex + "@example.invalid",
                           "password": secrets.token_urlsafe(24)}, status=201)["accessToken"]
    for _ in range(int(ENV["REQUEST_LIMIT"])):
        api.call("/projects", limit_user)
    api.call("/projects", limit_user, status=429)
    compose("restart", "api-gateway")
    compose("up", "--no-deps", "-d", "--wait", "--wait-timeout", "60", "api-gateway")
    api = Api("api-gateway")
    api.call("/projects", limit_user, status=429)
    api.call("/projects", token)
    compose("stop", "valkey")
    api.call("/projects", token, status=503)
    print("PASS per-user Valkey rate window across gateway restart and fail-closed outage", flush=True)


def main():
    print("Starting isolated test project", PROJECT, flush=True)
    try:
        compose("up", "-d", "--build", "--wait", "--wait-timeout", "180", capture=False)
        boundaries()
        api = Api("api-gateway")
        web = Api("frontend")
        job, token = exercise(api, web)
        validate_contracts()
        delivery(job)
        faults(api, job, token)
    finally:
        compose("down", "--volumes", "--remove-orphans")


def covered(agent):
    # The app image and production commands stay unchanged. Only bind isolated files,
    # never a JaCoCo TCP control port or the host Maven repository.
    (ROOT / "target").mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT / "target") as temp:
        folder = Path(temp)
        jar = folder / "agent.jar"
        shutil.copyfile(agent, jar)
        jar.chmod(0o644)
        services = {}
        for module in (ROOT / "services").glob("*/pom.xml"):
            name = module.parent.name
            output = folder / (name + ".exec")
            output.touch(mode=0o600)
            output.chmod(0o666)  # parent directory is private, container UID is 10001
            services[name] = {
                "volumes": [f"{jar}:/tmp/agent.jar:ro", f"{output}:/tmp/test.exec"],
                "environment": {"JAVA_TOOL_OPTIONS": "-javaagent:/tmp/agent.jar=includes=dev.diagramforge.*,destfile=/tmp/test.exec,append=true"},
            }
        overlay = folder / "compose.json"
        overlay.write_text(json.dumps({"services": services}))
        OVERLAY.extend(["-f", str(overlay)])
        main()
        for name in services:
            data = (folder / (name + ".exec")).read_bytes()
            assert data, f"Missing JaCoCo shutdown data from {name}"
            target = ROOT / "services" / name / "target"
            test = target / "jacoco.exec"
            # JaCoCo execution files are consecutive sessions. Retain the unit-only evidence.
            original = target / "unit.exec"
            if not original.exists():
                shutil.copyfile(test, original)
            test.write_bytes(original.read_bytes() + data)
        print("PASS collected Compose coverage for all four services", flush=True)


if __name__ == "__main__":
    if os.getenv("COVERAGE_AGENT"):
        covered(os.environ["COVERAGE_AGENT"])
    else:
        main()
