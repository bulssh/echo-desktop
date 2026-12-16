#!/usr/bin/env python3
"""Checks resolved Maven dependencies against the OSV vulnerability database.

Usage: osv_audit.py <dependencies.txt> <allowlist.txt> [--response saved.json]

dependencies.txt: one "group:artifact:version" per line (written by `./gradlew dependencyList`).
allowlist.txt: accepted advisory ids (one per line, "#" comments explain why).
Exit code 1 when an advisory that is not allow-listed affects a dependency.
"""
import json
import sys
import urllib.request

API = "https://api.osv.dev/v1/querybatch"


def read_lines(path):
    with open(path, encoding="utf-8") as f:
        return [l.split("#", 1)[0].strip() for l in f if l.split("#", 1)[0].strip()]


def query(coords):
    results = []
    for i in range(0, len(coords), 500):
        chunk = coords[i:i + 500]
        body = {"queries": [{"package": {"ecosystem": "Maven", "name": f"{g}:{a}"}, "version": v} for g, a, v in chunk]}
        req = urllib.request.Request(API, data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(req, timeout=60) as r:
            results += json.load(r)["results"]
    return results


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 2
    coords = []
    for line in read_lines(argv[1]):
        parts = line.split(":")
        if len(parts) == 3 and all(parts):
            coords.append(tuple(parts))
    allow = set(read_lines(argv[2]))
    if "--response" in argv:
        with open(argv[argv.index("--response") + 1], encoding="utf-8") as f:
            results = json.load(f)["results"]
    else:
        results = query(coords)
    findings = []
    for (g, a, v), res in zip(coords, results):
        for vuln in res.get("vulns", []) or []:
            vid = vuln["id"]
            findings.append((vid in allow, vid, f"{g}:{a}:{v}"))
    print(f"Checked {len(coords)} dependencies against OSV.")
    for allowed, vid, dep in sorted(findings):
        print(f"  {'allowed' if allowed else 'VULNERABLE'}  {vid}  {dep}")
    blocking = [f for f in findings if not f[0]]
    if blocking:
        print(f"{len(blocking)} advisory(ies) to fix or to justify in config/osv-allowlist.txt")
        return 1
    print("No known vulnerability.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
