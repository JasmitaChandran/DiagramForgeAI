#!/usr/bin/env python3
"""Wait for the four live OpenAPI status operations and verify the security boundary."""
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
import json
import sys
import time

contract = json.loads((Path(__file__).resolve().parents[1] / "contracts/openapi.json").read_text())
base = sys.argv[1].rstrip("/") if len(sys.argv) > 1 else contract["servers"][0]["url"]
deadline = time.monotonic() + 90

for path, operation in contract["paths"].items():
    if not path.endswith("/status"):
        continue
    content = operation["get"]["responses"]["200"]["content"]["application/json"]
    expected = content["example"]["service"]
    while True:
        try:
            with urlopen(base + path, timeout=6) as response:
                identity = json.load(response)
                if (response.status != 200 or identity.get("service") != expected
                        or not isinstance(identity.get("version"), str) or not identity["version"].strip()):
                    raise SystemExit(f"Unexpected build identity at {path}")
                print(expected, identity["version"])
                break
        except (URLError, TimeoutError) as error:
            if time.monotonic() >= deadline:
                raise SystemExit(f"{path} did not become reachable: {error}")
            time.sleep(2)

for method, path in (("GET", "/api/v1/unknown/status"), ("POST", "/api/v1/gateway/status")):
    try:
        with urlopen(Request(base + path, method=method), timeout=6):
            raise SystemExit(f"Unexpected access to {method} {path}")
    except HTTPError as error:
        if (error.code != 403 or error.headers.get_content_type() != "application/problem+json"
                or json.load(error).get("status") != 403):
            raise SystemExit(f"Unexpected denial for {method} {path}")
print("Routing and access checks passed.")
