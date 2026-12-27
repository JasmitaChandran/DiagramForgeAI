#!/usr/bin/env python3
"""Sample this Compose project only. No monitoring container receives the Docker socket."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "infrastructure/observability/stats/docker.prom"


def docker(*args):
    return subprocess.check_output(["docker", *args], text=True, cwd=ROOT, timeout=15)


def memory(value):
    amount, unit = re.fullmatch(r"([\d.]+)([KMGT]?i?B)", value.strip()).groups()
    return round(float(amount) * (1024 if 'i' in unit else 1000) ** "BKMGT".index(unit[0]))


def sample(project):
    services = {}
    for line in docker("compose", "-p", project, "--profile", "observability", "--profile", "models",
                       "ps", "--status", "running", "--format", "json").splitlines():
        container = json.loads(line)
        if container["Project"] == project and re.fullmatch("[a-z0-9-]+", container["Service"]):
            services[container["Name"]] = container["Service"]
    if not services:
        raise SystemExit("No running project containers")
    lines = []
    for line in docker("stats", "--no-stream", "--format", "{{json .}}", *services).splitlines():
        row = json.loads(line)
        label = 'service="' + services[row["Name"]] + '"'
        used, limit = map(memory, row["MemUsage"].split("/"))
        cpu = float(row["CPUPerc"].rstrip("%")) / 100
        lines.extend([f"diagramforge_container_memory_bytes{{{label}}} {used}",
                      f"diagramforge_container_limit_bytes{{{label}}} {limit}",
                      f"diagramforge_container_cpu_cores{{{label}}} {cpu}"])
    lines.append(f"diagramforge_container_sample_seconds {int(time.time())}")
    with tempfile.NamedTemporaryFile("w", dir=OUT.parent, delete=False) as file:
        file.write("\n".join(lines) + "\n")
    os.chmod(file.name, 0o644)
    os.replace(file.name, OUT)


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--project", default="diagramforge-ai")
    cli.add_argument("--once", action="store_true")
    args = cli.parse_args()
    while True:
        sample(args.project)
        if args.once:
            break
        time.sleep(15)
