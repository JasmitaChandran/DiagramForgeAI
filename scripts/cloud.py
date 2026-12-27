#!/usr/bin/env python3
"""Operate one private Compose project. No cloud APIs, remote registry pushes or secret sourcing."""
import argparse
import datetime as dt
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import resource
import secrets
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
os.chdir(ROOT)
os.umask(0o077)
PROJECT = os.environ.get("DF_PROJECT", "df-cloud")
STATE = ROOT / ".cloud" / PROJECT
APPS = ("frontend", "api-gateway", "architecture-service", "knowledge-service", "ai-orchestration-service")
DATA = ("postgres", "rabbit", "valkey")
MODELS = {
    "qwen3:4b-instruct": "0edcdef34593eac1aa2be9c7d06c432dcf81945adca5eca2f27662c18f168ba0",
    "gemma3:1b": "8648f39daa8fbf5b18c7b4e6a8fb4990c692751d49917417b8842ca5758e7ffc",
    "all-minilm:22m": "1b226e2802dbb772b5fc32a58f103ca1804ef7501331012de126ab22f67475ef",
}
GIB = 1024 ** 3


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def settings():
    path = Path(os.environ.get("DF_CONFIG", ".env.cloud"))
    require(path.is_file() and Path(".env").is_file(), "Run scripts/init-env.py and copy .env.cloud.example to .env.cloud")
    options = {}
    for line in path.read_text().splitlines():
        if line.strip() and not line.startswith("#"):
            key, _, val = line.partition("=")
            require(key not in options, "Duplicate cloud setting")
            options[key] = val
    require(set(options) == {"DF_MODEL", "DF_INFERENCE", "DF_ORIGIN", "DF_OBSERVABILITY"}, "Check .env.cloud keys")
    require(options["DF_MODEL"] in ("qwen3:4b-instruct", "gemma3:1b"), "Choose a supported local chat model")
    require(all(options[k] in ("true", "false") for k in ("DF_INFERENCE", "DF_OBSERVABILITY")), "Expected true or false")
    origin = options["DF_ORIGIN"]
    require(origin == "http://127.0.0.1:5173" or re.fullmatch(r"https://[a-z0-9.-]+[.][a-z]{2,63}", origin),
            "Only the loopback tunnel or an explicit HTTPS origin is allowed")
    return options


def run(*cmd, capture=False, **kw):
    proc = subprocess.run(cmd, check=True, stdout=subprocess.PIPE if capture else None, **kw)
    return proc.stdout.decode().strip() if capture else None


def validate(tag, data):
    require(re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}", tag) and tag != "latest", "Use a versioned release tag")
    require(re.fullmatch(r"primary|r[0-9a-f]{12}", data), "Invalid volume generation")


class Stack:
    def __init__(self, tag, data):
        validate(tag, data)
        self.tag, self.data = tag, data
        self.env = dict(os.environ, **CONFIG, DF_RELEASE=tag, DF_DATA=data, COMPOSE_PROFILES="",
                        COMPOSE_PROJECT_NAME=PROJECT)
        self.options = ["-p", PROJECT, "-f", "docker-compose.yml", "-f", "docker-compose.cloud.yml"]
        if MONITOR:
            self.options += ["-f", "docker-compose.observability.yml", "--profile", "observability"]
        if INFERENCE:
            self.options += ["--profile", "models"]

    def compose(self, *cmd, **kwargs):
        return run("docker", "compose", *self.options, *cmd, env=self.env, **kwargs)

    def volume(self, name):
        return f"{PROJECT}-{self.data}-{name}"

    def inspect(self):
        config = json.loads(self.compose("config", "--format", "json", capture=True))
        for name, service in config["services"].items():
            for bind in service.get("ports", []):
                allowed = {"frontend", "grafana", "prometheus"} if MONITOR else {"frontend"}
                require(name in allowed and bind["host_ip"] == "127.0.0.1", "Refusing unexpected published port")
        return config["services"]["postgres"]["image"]

    def require_images(self):
        self.inspect()
        for app in APPS:
            platform = run("docker", "image", "inspect", "--format", "{{.Os}}/{{.Architecture}}",
                           f"diagramforge/{app}:{self.tag}", capture=True)
            require(platform == "linux/" + ARCH, "Missing native release image")

    def models(self, pull=False):
        if pull:
            self.compose("--profile", "models", "up", "-d", "--wait", "ollama")
        for tag in (CONFIG["DF_MODEL"], "all-minilm:22m"):
            if pull:
                self.compose("--profile", "models", "exec", "-T", "ollama", "ollama", "pull", tag)
            model, version = tag.split(":")
            path = f"/root/.ollama/models/manifests-v2/ollama.com/library/{model}/{version}"
            digest = self.compose("--profile", "models", "exec", "-T", "ollama", "sha256sum", path, capture=True)
            require(digest.split()[0] == MODELS[tag], "Unexpected manifest for " + tag + ". Review before enabling.")
            print("Verified model", tag)

    def health(self):
        rows = self.compose("ps", "--all", "--format", "json", capture=True)
        status = {row["Service"]: row for row in map(json.loads, rows.splitlines())}
        required = [*APPS, "rabbitmq", "postgres", "valkey", "audit-cache"]
        if INFERENCE:
            required.append("ollama")
        if MONITOR:
            required.extend(["prometheus", "grafana", "otel-collector", "container-metrics"])
        for name in required:
            row = status.get(name, {})
            require(row.get("State") == "running" and row.get("Health", "") in ("", "healthy"),
                    name + " is not ready")
            if name in APPS:
                require(row["Image"] == f"diagramforge/{name}:{self.tag}", "Release mismatch on " + name)
        init = status.get("db-init", {})
        require(init.get("State") == "exited" and init.get("ExitCode") == 0, "DB bootstrap failed")
        if INFERENCE:
            self.models()
        run(sys.executable, "scripts/smoke.py", "http://127.0.0.1:5173",
            env=dict(os.environ, NO_PROXY="*", no_proxy="*"))
        print(f"Healthy {PROJECT} {self.tag} / {self.data} ({len(required)} services)")

    def start(self):
        # Re-resolve Docker DNS after replacing a service. A healthy JVM can
        # otherwise keep proxying to the previous container address.
        self.compose("stop", "frontend", "api-gateway")
        if not INFERENCE:
            self.compose("--profile", "models", "stop", "ollama")
        if not MONITOR:
            self.compose("--profile", "observability", "stop", "grafana", "prometheus", "otel-collector", "container-metrics")
        if INFERENCE:
            self.compose("up", "-d", "--wait", "ollama")
            self.models()
        self.compose("up", "-d", "--no-build", "--wait", "--wait-timeout", "300")
        self.health()

    def save(self, rollback):
        temp = STATE / "current.tmp"
        temp.write_text(json.dumps({"tag": self.tag, "data": self.data, "rollback": rollback}) + "\n")
        temp.replace(STATE / "current.json")

    def archive(self, path, restore=False):
        command = ["docker", "run", "--rm", "-i", "--network", "none", "--read-only", "--entrypoint", "tar"]
        for name in DATA:
            volume = self.volume(name)
            if restore:
                require(not run("docker", "volume", "ls", "-q", "--filter", "name=^" + volume + "$", capture=True),
                        "Volume already exists")
                run("docker", "volume", "create", "--label", "com.docker.compose.project=" + PROJECT,
                    "--label", "com.docker.compose.volume=" + name + "-data", volume)
            else:
                run("docker", "volume", "inspect", volume, capture=True)
                require(not run("docker", "ps", "-q", "--filter", "volume=" + volume, capture=True), "Volume still in use")
            mode = "rw" if restore else "ro"
            command += ["-v", f"{volume}:/snapshot/{name}:{mode}"]
        command += [self.inspect(), "-C", "/snapshot"]
        if restore:
            with path.open("rb") as source:
                run(*command, "-xzpf", "-", "--numeric-owner", stdin=source)
        else:
            with path.open("xb") as output:
                # Bound a single host archive even if the database grows unexpectedly.
                soft, hard = resource.getrlimit(resource.RLIMIT_FSIZE)
                maximum = min(4 * GIB, soft) if soft != resource.RLIM_INFINITY else 4 * GIB
                try:
                    resource.setrlimit(resource.RLIMIT_FSIZE, (maximum, hard))
                    subprocess.run([*command, "-czpf", "-", "--numeric-owner", *DATA], stdout=output, check=True)
                finally:
                    resource.setrlimit(resource.RLIMIT_FSIZE, (soft, hard))

    def backup(self, restart=True):
        folder = STATE / "backups"
        folder.mkdir(exist_ok=True)
        require(len(list(folder.glob("*/snapshot.tar.gz"))) < 5, "Archive limit reached. Verify and move an older copy off-host.")
        require(shutil.disk_usage(folder).free > 8 * GIB, "Less than 8 GiB free. Move verified archives off-host.")
        dest = folder / (dt.datetime.now(dt.timezone.utc).strftime("%Y%m%dT%H%M%SZ-") + secrets.token_hex(3))
        dest.mkdir()
        image = self.inspect()
        try:
            self.compose("--profile", "*", "stop")
            self.archive(dest / "snapshot.tar.gz")
            meta = {"release": self.tag, "architecture": ARCH, "postgres": image,
                    "sha256": checksum(dest / "snapshot.tar.gz")}
            (dest / "manifest.json").write_text(json.dumps(meta, indent=2) + "\n")
            print("Backup", dest, flush=True)
        except BaseException:
            self.start()
            raise
        if restart:
            self.start()
        return str(dest.relative_to(ROOT))


def checksum(path):
    digest = hashlib.sha256()
    with path.open("rb") as data:
        for block in iter(lambda: data.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def restore(folder, current):
    folder = Path(folder)
    meta = json.loads((folder / "manifest.json").read_text())
    archive = folder / "snapshot.tar.gz"
    require(checksum(archive) == meta["sha256"], "Snapshot checksum mismatch")
    candidate = Stack(meta["release"], "r" + secrets.token_hex(6))
    require(ARCH == meta["architecture"] and candidate.inspect() == meta["postgres"], "Snapshot requires matching platform and PostgreSQL image")
    candidate.require_images()
    candidate.archive(archive, restore=True)
    if current:
        current.compose("--profile", "*", "stop")
    try:
        candidate.start()
    except BaseException:
        candidate.compose("--profile", "*", "stop")
        if current:
            current.start()
        raise
    candidate.save(None)
    if current:
        print("Retained prior volumes", current.data, "from", current.tag)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["deploy", "healthcheck", "backup", "restore", "rollback"])
    parser.add_argument("target", nargs="?", help="release tag, 'models', or backup folder")
    parser.add_argument("--build", action="store_true")
    parser.add_argument("--confirm", action="store_true", help="switch to new volumes populated from a trusted snapshot")
    args = parser.parse_args()
    state_file = STATE / "current.json"
    state = json.loads(state_file.read_text()) if state_file.exists() else {}
    current = Stack(state["tag"], state["data"]) if state else None
    if args.action == "deploy":
        if args.target == "stop":
            require(current, "No deployment to stop")
            current.compose("--profile", "*", "stop")
            return
        if args.target == "models":
            Stack("download", "primary").models(pull=True)
            return
        require(args.target, "Supply a release tag, or 'models' to install the selected weights")
        require(shutil.disk_usage(ROOT).free > 6 * GIB, "Need at least 6 GiB free")
        candidate = Stack(args.target, current.data if current else "primary")
        if args.build:
            require(not current or candidate.tag != current.tag, "Build a new version tag")
            candidate.compose("build")
        candidate.require_images()
        rollback = state.get("rollback")
        if current and candidate.tag != current.tag:
            # Keep ingress closed between the consistent backup and the new release.
            rollback = current.backup(restart=False)
            current.save(rollback)
        try:
            candidate.start()
        except BaseException:
            candidate.compose("stop", "frontend", "api-gateway")
            print("Startup failed. Kept web ingress closed. Check logs and rollback snapshot.", file=sys.stderr)
            raise
        candidate.save(rollback)
    elif args.action in ("restore", "rollback"):
        folder = args.target if args.action == "restore" else state.get("rollback")
        require(folder, "Supply a backup directory or deploy an upgrade before rollback")
        require(args.confirm, f"Switch to a fresh copy of {folder}? Re-run with --confirm. Later writes stay on the old volumes.")
        restore(folder, current)
    else:
        require(current, "No successful deployment for " + PROJECT)
        if args.action == "healthcheck":
            current.health()
        else:
            current.health()
            current.backup()


if __name__ == "__main__":
    require(re.fullmatch(r"df-cloud(?:-[a-z0-9-]{1,30})?", PROJECT), "Use a dedicated df-cloud project")
    STATE.mkdir(parents=True, exist_ok=True)
    lock = (STATE / "lock").open("a")
    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    CONFIG = settings()
    MONITOR = CONFIG["DF_OBSERVABILITY"] == "true"
    INFERENCE = CONFIG["DF_INFERENCE"] == "true"
    ARCH = {"aarch64": "arm64", "x86_64": "amd64", "arm64": "arm64"}.get(
        run("docker", "info", "--format", "{{.Architecture}}", capture=True))
    require(ARCH, "Unsupported Docker architecture")
    try:
        main()
    except subprocess.CalledProcessError as error:
        sys.exit(f"{error.cmd[0]} failed with code {error.returncode}. Inspect protected local logs.")
