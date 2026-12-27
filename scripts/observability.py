#!/usr/bin/env python3
"""Check local dashboard provisioning, all PromQL expressions and cross-service trace propagation."""
import base64
import json
import os
from pathlib import Path
import secrets
import subprocess
import time
from urllib.parse import urlencode
from urllib.request import build_opener, ProxyHandler, Request, HTTPRedirectHandler

root = Path(__file__).resolve().parents[1]
project = os.getenv("COMPOSE_PROJECT_NAME", "diagramforge-ai")
config = dict(line.split("=", 1) for line in (root / ".env").read_text().splitlines()
              if "=" in line and not line.startswith("#"))


class LocalOnly(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def get(port, path, headers=None):
    req = Request(f"http://127.0.0.1:{int(port)}{path}", headers=headers or {})
    with build_opener(ProxyHandler({}), LocalOnly).open(req, timeout=8) as r:
        return json.load(r)


def setting(key, default=None):
    return os.getenv(key, config.get(key, default))


def logs(service):
    return subprocess.check_output(["docker", "compose", "-p", project, "--profile", "observability", "logs",
                                    "--no-log-prefix", "--since", "2m", service], cwd=root, text=True, stderr=subprocess.STDOUT)


def prometheus(path):
    return get(setting("PROMETHEUS_PORT", 9090), "/api/v1/" + path)["data"]


def main():
    targets = prometheus("targets")["activeTargets"]
    assert len(targets) == 6 and all(t["health"] == "up" for t in targets), [
        (t["labels"]["instance"], t["health"]) for t in targets]
    print("PASS six scrape targets")
    admin = base64.b64encode(("admin:" + setting("GRAFANA_PASSWORD")).encode()).decode()
    for uid in ("df-platform", "df-jobs"):
        dash = get(setting("GRAFANA_PORT", 3000), "/api/dashboards/uid/" + uid,
                   {"Authorization": "Basic " + admin})["dashboard"]
        assert len(dash["panels"]) == 8
        for panel in dash["panels"]:
            expr = panel["targets"][0]["expr"]
            results = prometheus("query?" + urlencode({"query": expr}))["result"]
            print(uid, panel["title"], "series", len(results))
    trace = secrets.token_hex(16)
    cid = "quality-" + secrets.token_hex(8)
    get(setting("WEB_PORT", 5173), "/api/v1/architecture/status",
        {"X-Correlation-ID": cid, "traceparent": f"00-{trace}-{secrets.token_hex(8)}-01"})
    time.sleep(7)
    for service in ("api-gateway", "architecture-service"):
        records = [json.loads(line) for line in logs(service).splitlines() if cid in line and line.startswith("{")]
        assert any(r.get("correlationId") == cid and r.get("traceId") == trace for r in records), (
            service, [sorted(r.keys()) for r in records])
    assert "spans" in logs("otel-collector")
    print("PASS gateway and architecture logged the supplied W3C trace and correlation IDs, collector recorded spans")


if __name__ == "__main__":
    main()
