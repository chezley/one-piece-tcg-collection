#!/usr/bin/env python3
"""One version for every platform.

The repo-root `VERSION` file (semver, e.g. `1.4.2`) is the single source of
truth for the iOS app, the Android app and the website, so all three always
ship the same version:

- Android (`android/app/build.gradle.kts`) and the website (`web/vite.config.ts`)
  read `VERSION` directly at build time.
- iOS can't, so this script writes `MARKETING_VERSION` / `CURRENT_PROJECT_VERSION`
  into `OnePieceTCG/project.yml` and the committed `project.pbxproj`.
- `web/package.json` and the Expo preview are kept in sync too, for tidiness.

Build number (iOS CURRENT_PROJECT_VERSION, Android versionCode) is derived:
major * 10000 + minor * 100 + patch, so minor and patch must stay below 100.

Usage:
    python3 tools/version.py            # print the current version
    python3 tools/version.py check      # exit 1 if any platform disagrees (CI runs this)
    python3 tools/version.py set 1.1.0  # bump everything
    python3 tools/version.py bump patch|minor|major
"""
from __future__ import annotations

import json
import os
import re
import sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
VERSION_FILE = os.path.join(ROOT, "VERSION")
SEMVER = re.compile(r"^(\d+)\.(\d+)\.(\d+)$")


def path(*parts: str) -> str:
    return os.path.join(ROOT, *parts)


def build_number(version: str) -> int:
    major, minor, patch = (int(x) for x in SEMVER.match(version).groups())
    return major * 10000 + minor * 100 + patch


def validate(version: str) -> str:
    m = SEMVER.match(version)
    if not m:
        sys.exit(f"invalid version {version!r}: expected MAJOR.MINOR.PATCH")
    if int(m.group(2)) > 99 or int(m.group(3)) > 99:
        sys.exit(f"invalid version {version!r}: minor and patch must be 0-99 (build number scheme)")
    return version


def read_version() -> str:
    with open(VERSION_FILE, encoding="utf-8") as f:
        return validate(f.read().strip())


# Each target: (file, [(regex with one group around the value, value template)]).
# Templates take {v} (marketing version) and {b} (build number).
def targets() -> list[tuple[str, list[tuple[str, str]]]]:
    return [
        (path("OnePieceTCG", "project.yml"), [
            (r'MARKETING_VERSION: "([^"]*)"', "{v}"),
            (r'CURRENT_PROJECT_VERSION: "([^"]*)"', "{b}"),
        ]),
        (path("OnePieceTCG", "OnePieceTCG.xcodeproj", "project.pbxproj"), [
            (r"MARKETING_VERSION = ([^;]*);", "{v}"),
            (r"CURRENT_PROJECT_VERSION = ([^;]*);", "{b}"),
        ]),
        (path("web", "package.json"), [(r'^  "version": "([^"]*)"', "{v}")]),
        (path("expo-preview", "package.json"), [(r'^  "version": "([^"]*)"', "{v}")]),
        (path("expo-preview", "app.json"), [(r'^    "version": "([^"]*)"', "{v}")]),
    ]


def check(version: str) -> list[str]:
    b = str(build_number(version))
    problems = []
    for file, rules in targets():
        if not os.path.exists(file):
            problems.append(f"{os.path.relpath(file, ROOT)}: missing")
            continue
        text = open(file, encoding="utf-8").read()
        for pattern, template in rules:
            want = template.format(v=version, b=b)
            found = re.findall(pattern, text, flags=re.M)
            if not found:
                problems.append(f"{os.path.relpath(file, ROOT)}: no match for {pattern}")
            for value in found:
                if value != want:
                    problems.append(f"{os.path.relpath(file, ROOT)}: {value} (expected {want})")
    gradle = open(path("android", "app", "build.gradle.kts"), encoding="utf-8").read()
    if 'file("../VERSION")' not in gradle:
        problems.append("android/app/build.gradle.kts: must read versionName from ../VERSION")
    vite = open(path("web", "vite.config.ts"), encoding="utf-8").read()
    if "VERSION" not in vite:
        problems.append("web/vite.config.ts: must read the app version from ../VERSION")
    return problems


def apply(version: str) -> None:
    b = str(build_number(version))
    for file, rules in targets():
        text = open(file, encoding="utf-8").read()
        for pattern, template in rules:
            want = template.format(v=version, b=b)
            text = re.sub(pattern, lambda m: m.group(0).replace(m.group(1), want, 1), text, flags=re.M)
        with open(file, "w", encoding="utf-8") as f:
            f.write(text)
    with open(VERSION_FILE, "w", encoding="utf-8") as f:
        f.write(version + "\n")


def main(argv: list[str]) -> int:
    cmd = argv[1] if len(argv) > 1 else "show"
    current = read_version()
    if cmd == "show":
        print(current)
        return 0
    if cmd == "check":
        problems = check(current)
        for p in problems:
            print("version mismatch:", p, file=sys.stderr)
        if problems:
            print(f"Run `python3 tools/version.py set {current}` to resync.", file=sys.stderr)
            return 1
        print(f"iOS, Android and web are all on {current} (build {build_number(current)})")
        return 0
    if cmd == "set" and len(argv) == 3:
        new = validate(argv[2])
    elif cmd == "bump" and len(argv) == 3 and argv[2] in ("major", "minor", "patch"):
        major, minor, patch = (int(x) for x in current.split("."))
        new = {"major": f"{major + 1}.0.0", "minor": f"{major}.{minor + 1}.0", "patch": f"{major}.{minor}.{patch + 1}"}[argv[2]]
        new = validate(new)
    else:
        print(__doc__, file=sys.stderr)
        return 2
    apply(new)
    print(f"{current} -> {new} (build {build_number(new)})")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
