#!/usr/bin/env python3
"""Verify both Linux CPU variants on each pinned image index, without pulling layers."""
from pathlib import Path
import json
import re
import subprocess

root = Path(__file__).resolve().parents[1]
sources = [root / "frontend/Dockerfile", *root.glob("services/*/Dockerfile"),
           *root.glob("infrastructure/compose.*yaml")]
pins = set()
for path in sources:
    pins.update(re.findall(r"[\w./-]+:[\w.-]+@sha256:[a-f0-9]{64}", path.read_text()))
if pins != set((root / "docs/quality/images.txt").read_text().splitlines()) or not pins:
    raise SystemExit("Image inventory mismatch. Review pins and regenerate the inventory.")
print("image,linux_arm64,linux_amd64", flush=True)
for ref in sorted(pins):
    raw = subprocess.check_output(["docker", "buildx", "imagetools", "inspect", "--raw", ref], timeout=100)
    variants = {m["platform"]["architecture"]: m["digest"] for m in json.loads(raw)["manifests"]
                if m.get("platform", {}).get("os") == "linux"}
    print(ref, variants["arm64"], variants["amd64"], sep=",", flush=True)
