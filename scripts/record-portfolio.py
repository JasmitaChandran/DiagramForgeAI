#!/usr/bin/env python3
"""Record only synthetic graph, diff and simulation fields through the loopback app."""
import argparse
import json
import time
from pathlib import Path
import secrets
from urllib.request import build_opener, HTTPRedirectHandler, ProxyHandler, Request
import uuid


class LocalOnly(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


http = build_opener(ProxyHandler({}), LocalOnly)
headers = {"Content-Type": "application/json"}


def call(path, body=None, method=None):
    data = json.dumps(body).encode() if body is not None else None
    req = Request("http://127.0.0.1:5173/api/v1" + path, data, headers, method=method)
    with http.open(req, timeout=20) as response:
        return json.load(response)


folder = Path(__file__).resolve().parents[1] / "demo-data"


def project_path():
    account = call("/auth/register", {"email": uuid.uuid4().hex + "@example.invalid",
                                     "password": secrets.token_urlsafe(30)})
    headers["Authorization"] = "Bearer " + account["accessToken"]
    project = call("/projects", {"name": "Portfolio simulation"})
    return "/projects/" + project["id"]


def record():
    base = project_path() + "/architectures"
    document = json.loads((folder / "notification.json").read_text())
    graph = document["graph"]
    broker = next(n for n in graph["nodes"] if n["componentType"] == "MESSAGE_BROKER")
    broker.update(deployment=dict(environment="demo", region="local", replicas=1),
                  availability=dict(redundancy="NONE", targetPercent=99))
    first = call(base + "/import", document)
    path = base + "/" + first["id"]
    broker["deployment"]["replicas"] = 2
    broker["availability"]["redundancy"] = "ACTIVE_ACTIVE"
    second = call(path + "/graph?revision=0", graph, "PUT")
    left, right = first["version"]["id"], second["version"]["id"]
    assert second["version"]["parentId"] == left
    runs = call(path + "/simulate", {"versionId": left, "compareVersionId": right,
                "scenario": {"kind": "BROKER_OUTAGE", "targetId": broker["id"], "scope": "REPLICA"}})
    assert [run["versionId"] for run in runs["runs"]] == [left, right]
    diff = call(path + "/compare?from=" + left + "&to=" + right)
    result = {"versions": [{"id": x["version"]["id"], "graph": x["version"]["graph"]}
                           for x in (first, second)], "changes": diff["changes"], "simulation": runs}
    return path, result


def measure():
    project = project_path()
    seed = json.loads((folder / "rag-pair.json").read_text())
    text = seed["withDocs"]["context"]["sources"][0]["excerpt"]
    doc = call(project + "/documents", {"title": "Delivery policy", "content": text})
    for _ in range(60):
        status = call(project + "/documents/" + doc["id"])["state"]
        if status == "INDEXED":
            break
        if status == "FAILED":
            raise SystemExit("Document indexing failed")
        time.sleep(1)
    else:
        raise SystemExit("Document indexing timed out")
    search = call(project + "/documents/search", {"mode": "SEMANTIC", "query": "delivery"})
    if search["mode"] != "SEMANTIC" or len(search["hits"]) != 1:
        raise SystemExit("Expected one semantic search result")
    start = time.monotonic()
    job = call(project + "/jobs", dict(kind="GENERATION", prompt=seed["prompt"], style="EVENT_DRIVEN", rag=True))
    while time.monotonic() - start < 325:
        status = call(project + "/jobs/" + job["id"])
        if status["state"] == "SUCCEEDED":
            data = status["result"]
            if data["context"]["status"] != "RETRIEVED":
                raise SystemExit("Generation did not retrieve the policy")
            return {"model": data["model"], "semanticMs": search["latencyMs"],
                    "retrievalMs": data["context"]["latencyMs"], "calls": data["calls"],
                    "wallSeconds": round(time.monotonic() - start, 1),
                    "nodes": len(data["graph"]["nodes"]), "edges": len(data["graph"]["edges"])}
        if status["state"] not in ("RUNNING", "QUEUED"):
            raise SystemExit("Job stopped: " + str(status.get("failure")))
        time.sleep(2)
    raise SystemExit("Job polling timed out")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--inference", action="store_true", help="Measure a real local grounded job instead")
    print(json.dumps(measure() if parser.parse_args().inference else record()[1], indent=2))
