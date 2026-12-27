#!/usr/bin/env python3
"""Read JaCoCo XML, including all compiled production sources and all branches."""
import csv
import sys
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
counts = {}
files = {}


def add(label, node, output=counts):
    row = output.setdefault(label, [0, 0, 0, 0])
    for index, kind in [(0, "LINE"), (2, "BRANCH")]:
        c = node.find(f"counter[@type='{kind}']")
        if c is not None:
            row[index] += int(c.get("covered"))
            row[index + 1] += int(c.get("covered")) + int(c.get("missed"))


for module in sorted(root.glob("services/*/pom.xml")):
    report = ET.parse(module.parent / "target/site/jacoco/jacoco.xml")
    add(module.parent.name, report)
    add("All artifacts", report)
    for package in report.findall("package"):
        # Count all service-specific production code, including HTTP, configuration and persistence.
        # Shared technical sources compile separately into each applicable artifact.
        add("Platform copies" if package.get("name") == "dev/diagramforge/platform"
            else "Service packages", package)
        for source in package.findall("sourcefile"):
            add((module.parent.name, package.get("name"), source.get("name")), source, files)

if "--csv" in sys.argv:
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(["module", "package", "source", "lines_hit", "lines", "branches_hit", "branches"])
    for key, row in sorted(files.items()):
        writer.writerow([*key, *row])
    sys.exit(0)


def fraction(hit, total):
    return f"{hit}/{total} ({hit * 100 / total:.2f}%)" if total else "n/a"

print("| Scope | Lines | Branches |")
print("| --- | --- | --- |")
for scope, (lines, total, branches, paths) in sorted(counts.items()):
    print(f"| {scope} | {fraction(lines,total)} | {fraction(branches,paths)} |")
