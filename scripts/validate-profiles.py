#!/usr/bin/env python3
"""Check effective Compose models. Never print interpolated secrets."""
import json
import subprocess
from pathlib import Path


def config(files, profiles=()):
    command = ["docker", "compose", "-p", "df-verify"]
    for filename in files:
        command.extend(["-f", filename])
    for profile in profiles:
        command.extend(["--profile", profile])
    data = subprocess.check_output(command + ["config", "--format", "json"], cwd=Path(__file__).resolve().parents[1])
    return json.loads(data)


base = ["docker-compose.yml"]
for extensions, profiles, published, ceiling in (
    ([], [], {"frontend", "api-gateway"}, 3648),
    (["test"], [], {"frontend", "api-gateway"}, 3648),
    (["cloud"], [], {"frontend"}, 3584),
    (["cloud"], ["models"], {"frontend"}, 8192),
    (["cloud", "observability"], ["observability", "models"], {"frontend", "grafana", "prometheus"}, 9152),
):
    model = config(base + ["docker-compose." + key + ".yml" for key in extensions], profiles)
    services = model["services"]
    actual = {s for s, spec in services.items() if spec.get("ports")}
    assert published == actual, actual
    assert all(port["host_ip"] == "127.0.0.1" for s in published for port in services[s]["ports"])
    assert model["networks"]["backend"]["internal"]
    assert sum(int(s["mem_limit"]) for name, s in services.items() if name != "db-init") == ceiling * 1024**2
    if "cloud" in extensions:
        assert all(s["logging"]["driver"] == "local" and s["cpuset"] == "0,1" for s in services.values())
        assert services["frontend"]["ports"][0]["published"] == "5173"
    if "models" in profiles:
        env = services["ollama"]["environment"]
        assert env["OLLAMA_MAX_LOADED_MODELS"] == env["OLLAMA_NUM_PARALLEL"] == env["OLLAMA_NO_CLOUD"] == "1"
    print("PASS", extensions or ["local"], profiles, ceiling, "MiB")
