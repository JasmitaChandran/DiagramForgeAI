#!/usr/bin/env python3
"""Publish machine-readable inventories from the Maven reactor, npm lock and image pins."""
import csv
import json
from pathlib import Path
import re
import subprocess

root = Path(__file__).resolve().parents[1]
out = root / "docs/quality"
out.mkdir(parents=True, exist_ok=True)
java = json.loads((root / "target/classes/META-INF/sbom/application.cdx.json").read_text())
web = json.loads(subprocess.check_output(
    ["npm", "sbom", "--sbom-format=cyclonedx", "--package-lock-only"], cwd=root / "frontend"))
# Do not assign the Spring Boot parent project's license or upstream URLs to this repository.
for component in [java["metadata"]["component"], *java["components"]]:
    if component.get("group") == "dev.diagramforge":
        for field in ["description", "externalReferences", "licenses"]:
            component.pop(field, None)
rows = []
for scope, bom in [("maven", java), ("npm", web)]:
    if bom["bomFormat"] != "CycloneDX" or not bom["components"]:
        raise ValueError("Missing component inventory")
    for c in bom["components"]:
        if c.get("group") == "dev.diagramforge":
            continue
        licenses = []
        for item in c.get("licenses", []):
            lic = item.get("license", {})
            licenses.append(item.get("expression") or lic.get("id") or lic.get("name") or "NOASSERTION")
        rows.append([scope, c.get("group", ""), c["name"], c["version"],
                     " | ".join(licenses) or "NOASSERTION", c["purl"]])
    # Keep vendor metadata, component identifiers, hashes and dependency relationships.
    (out / (scope + ".cdx.json")).write_text(json.dumps(bom, indent=2, ensure_ascii=False) + "\n")
    print(scope, len(bom["components"]))
with (out / "licenses.csv").open("w", newline="") as file:
    writer = csv.writer(file, lineterminator="\n")
    writer.writerow(["ecosystem", "group", "package", "version", "declared licenses", "purl"])
    writer.writerows(sorted(rows))
print("Missing license metadata", sum("NOASSERTION" in r[4] for r in rows))
pins = set()
for path in [root / "frontend/Dockerfile", *root.glob("services/*/Dockerfile"), *root.glob("infrastructure/compose.*yaml")]:
    pins.update(re.findall(r"[\w./-]+:[\w.-]+@sha256:[a-f0-9]{64}", path.read_text()))
(out / "images.txt").write_text("\n".join(sorted(pins)) + "\n")
print("Pinned images", len(pins))
