#!/usr/bin/env python3
"""Install missing local credentials without rotating existing database passwords or keys."""
import os
from pathlib import Path
import secrets
import subprocess

os.umask(0o077)
root = Path(__file__).resolve().parents[1]
env = root / ".env"
keys = root / ".secrets"
keys.mkdir(mode=0o700, exist_ok=True)
if keys.stat().st_mode & 0o077:
    raise SystemExit("Restrict .secrets directory permissions to 0700 before continuing")
if not env.exists():
    env.write_text((root / ".env.example").read_text())
env.chmod(0o600)
values = env.read_text().splitlines()
for line in (root / ".env.example").read_text().splitlines():
    if not line.endswith("_PASSWORD="):
        continue
    matches = [i for i, value in enumerate(values) if value.startswith(line)]
    if not matches:
        values.append(line + secrets.token_hex(32))
    elif values[matches[0]] == line:
        values[matches[0]] += secrets.token_hex(32)
content = "\n".join(values) + "\n"
if content != env.read_text():
    env.write_text(content)

private = keys / "jwt-private.pem"
public = keys / "jwt-public.pem"
if not private.exists():
    if public.exists():
        raise SystemExit("Private signing key missing. Restore the existing pair before continuing.")
    data = subprocess.check_output(["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:3072"],
                                   stderr=subprocess.DEVNULL)
    with private.open("xb") as out:
        out.write(data)
derived = subprocess.check_output(["openssl", "pkey", "-in", private, "-pubout"])
if public.exists() and public.read_bytes() != derived:
    raise SystemExit("JWT key pair mismatch")
if not public.exists():
    public.write_bytes(derived)
# Compose bind mounts these individual files into non-root containers.
# Their parent directory is accessible only by this host user.
for file in (public, private):
    file.chmod(0o444)
print("Local environment ready. Existing credentials preserved.")
