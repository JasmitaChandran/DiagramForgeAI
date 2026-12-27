#!/usr/bin/env python3
"""Opt-in OSV lookup using only third-party Maven coordinates from the generated inventory."""
import json
from pathlib import Path
from urllib.request import Request, urlopen

root = Path(__file__).resolve().parents[1]
bom = json.loads((root / "docs/quality/maven.cdx.json").read_text())
queries = [{"package": {"ecosystem": "Maven", "name": c["group"] + ":" + c["name"]}, "version": c["version"]}
           for c in bom["components"] if c["group"] != "dev.diagramforge"]
assert queries
body = json.dumps({"queries": queries}).encode()
request = Request("https://api.osv.dev/v1/querybatch", data=body, headers={"Content-Type": "application/json"})
with urlopen(request, timeout=45) as response:
    results = json.load(response)["results"]
if len(results) != len(queries):
    raise SystemExit("Incomplete OSV response")
matches = 0
for query, result in zip(queries, results):
    for advisory in result.get("vulns", []):
        print(query["package"]["name"], query["version"], advisory["id"])
        matches += 1
    if result.get("next_page_token"):
        raise SystemExit("Additional advisories available. Inspect this dependency separately.")
print(f"OSV checked {len(queries)} Maven coordinates and returned {matches} matches.")
raise SystemExit(1 if matches else 0)
