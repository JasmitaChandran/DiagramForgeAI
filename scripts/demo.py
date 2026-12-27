#!/usr/bin/env python3
"""Create a synthetic private graph and stream a real analysis through the local reverse proxy."""
import argparse
import json
from pathlib import Path
import secrets
from urllib.error import HTTPError
from urllib.request import Request, urlopen
import uuid

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--graph", action="store_true", help="Import and edit a structured graph before analysis")
args = parser.parse_args()

BASE = "http://127.0.0.1:5173/api/v1"
headers = {"Content-Type": "application/json", "X-Correlation-ID": str(uuid.uuid4())}


def call(path, data=None, method=None):
    body = json.dumps(data).encode() if data is not None else None
    with urlopen(Request(BASE + path, data=body, headers=headers, method=method), timeout=10) as response:
        return json.load(response)


account = call("/auth/register", {"email": uuid.uuid4().hex + "@example.invalid", "password": secrets.token_urlsafe(24)})
headers["Authorization"] = "Bearer " + account["accessToken"]
project = "/projects/" + call("/projects", {"name": "Order processing"})["id"]
if args.graph:
    document = json.loads((Path(__file__).resolve().parents[1] / "demo-data/orders.json").read_text())
    model = call(project + "/architectures/import", document)
    root = project + "/architectures/" + model["id"]
    if call(root + "/export") != document:
        raise SystemExit("Graph export differed from the imported document.")
    print("Imported", model["id"], "and verified export")
    path = root + "/graph?revision=0"
    edited = call(path, dict(document["graph"], edges=[]), "PUT")
    print("Revision", edited["branch"]["revision"], "validation", edited["issues"][0]["code"])
    try:
        call(path, document["graph"], "PUT")
        raise SystemExit("A stale revision was accepted.")
    except HTTPError as error:
        if error.code != 409:
            raise
        print("Stale edit rejected with HTTP 409")
    version_id = edited["branch"]["headId"]
else:
    graph = {"nodes": ["api", "store", "orphan"], "edges": [{"from": "api", "to": "store"}]}
    snapshot = call(project + "/versions", graph)
    print("Snapshot", snapshot)
    version_id = snapshot["versionId"]
job = call(project + "/jobs", {"kind": "ANALYSIS", "versionId": version_id})
path = project + "/jobs/" + job["id"]
print("Job", job["id"], "correlation", job["correlationId"])
headers.pop("Content-Type")
headers["Accept"] = "text/event-stream"
with urlopen(Request(BASE + path + "/events", headers=headers), timeout=30) as stream:
    for line in stream:
        if line.startswith(b"data: "):
            print(json.loads(line[6:])["state"], flush=True)
headers.pop("Accept")
result = call(path)
print("Result", result["result"] or result["failure"] or result["state"])
if result["state"] != "SUCCEEDED":
    raise SystemExit("Check the job and broker health.")
