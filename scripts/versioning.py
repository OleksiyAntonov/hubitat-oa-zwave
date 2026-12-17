# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
"""Show, check and bump the package version (NFR-MNT-001).

The package has one Semantic Version ``MAJOR.MINOR.PATCH`` in the Hubitat
Package Manager manifest ``packageManifest.json``. Every bundle ``location``
in that manifest points at the GitHub release asset of the same version. A
bump updates the version, the release date and the bundle URLs and turns the
*Unreleased* changelog section into a dated version section. Nothing is
committed or tagged.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
from pathlib import Path
import re
import sys
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
MANIFEST_FILE = Path("packageManifest.json")
CHANGELOG = Path("CHANGELOG.md")
PARTS = ("major", "minor", "patch")
UNRELEASED = "## [Unreleased]"
RELEASE_URL = "https://github.com/OleksiyAntonov/hubitat-oa-zwave/releases/download"

_VERSION_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)$")
_HEADING_RE = re.compile(r"^## \[(?P<version>[^\]]+)\](?: - (?P<date>\S+))?\s*$", re.MULTILINE)


class VersionError(Exception):
    """Inconsistent or invalid version data."""


def parse(version: str) -> tuple[int, int, int]:
    """Return the numeric parts of a ``MAJOR.MINOR.PATCH`` version."""
    match = _VERSION_RE.match(version)
    if match is None:
        raise VersionError(f"{version!r} is not MAJOR.MINOR.PATCH")
    major, minor, patch = (int(part) for part in match.groups())
    return major, minor, patch


def bumped(version: str, part: str) -> str:
    """Return ``version`` with ``part`` incremented and lower parts reset."""
    major, minor, patch = parse(version)
    if part == "major":
        return f"{major + 1}.0.0"
    if part == "minor":
        return f"{major}.{minor + 1}.0"
    if part == "patch":
        return f"{major}.{minor}.{patch + 1}"
    raise VersionError(f"unknown part {part!r}")


def bundle_url(version: str, name: str) -> str:
    """Return the release asset URL of bundle ``name`` for ``version``."""
    return f"{RELEASE_URL}/v{version}/{name}.zip"


def read_manifest(root: Path = ROOT) -> dict[str, Any]:
    """Read the HPM manifest."""
    try:
        data = json.loads((root / MANIFEST_FILE).read_text("utf-8"))
    except (OSError, json.JSONDecodeError) as err:
        raise VersionError(f"{MANIFEST_FILE}: {err}") from err
    if not isinstance(data, dict):
        raise VersionError(f"{MANIFEST_FILE}: must be a JSON object")
    return data


def write_manifest(data: dict[str, Any], root: Path = ROOT) -> None:
    """Write the HPM manifest with stable formatting."""
    (root / MANIFEST_FILE).write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n")


def release_changelog(text: str, version: str, date: dt.date) -> str:
    """Move the *Unreleased* entries into a new dated ``version`` section."""
    matches = list(re.finditer(r"^## \[Unreleased\]\s*$", text, re.MULTILINE))
    if len(matches) != 1:
        raise VersionError(f"expected exactly one {UNRELEASED}, found {len(matches)}")
    match = matches[0]
    following = _HEADING_RE.search(text, match.end())
    end = following.start() if following else len(text)
    body = text[match.end() : end].strip("\n")
    if not body.strip():
        raise VersionError("the Unreleased section is empty; nothing to release")
    released = f"{UNRELEASED}\n\n## [{version}] - {date.isoformat()}\n\n{body}\n"
    rest = text[end:]
    return text[: match.start()] + released + ("\n" + rest if rest else "")


def check_changelog(text: str, current: str, name: str) -> list[str]:
    """Return problems in the changelog for the ``current`` version."""
    problems: list[str] = []
    headings = list(_HEADING_RE.finditer(text))
    if not headings or headings[0].group("version") != "Unreleased":
        problems.append(f"{name}: the first section must be {UNRELEASED}")
    released = [h for h in headings if h.group("version") != "Unreleased"]
    previous: tuple[int, int, int] | None = None
    for heading in released:
        version, date = heading.group("version"), heading.group("date")
        try:
            numbers = parse(version)
            dt.date.fromisoformat(date or "")
        except ValueError, VersionError:
            problems.append(f"{name}: invalid heading {heading.group(0).strip()!r}")
            continue
        if previous is not None and numbers >= previous:
            problems.append(f"{name}: {version} is not below the section above it")
        previous = numbers
    if released and released[0].group("version") != current:
        problems.append(
            f"{name}: newest section {released[0].group('version')} differs from version {current}"
        )
    return problems


def check_manifest(data: dict[str, Any]) -> list[str]:
    """Return problems in the manifest version, date and bundle URLs."""
    problems: list[str] = []
    version = str(data.get("version"))
    try:
        parse(version)
    except VersionError as err:
        problems.append(f"{MANIFEST_FILE}: version {err}")
        return problems
    try:
        dt.date.fromisoformat(str(data.get("dateReleased")))
    except ValueError:
        problems.append(f"{MANIFEST_FILE}: dateReleased must be YYYY-MM-DD")
    bundles = data.get("bundles")
    if not isinstance(bundles, list) or not bundles:
        problems.append(f"{MANIFEST_FILE}: bundles must be a non-empty list")
        return problems
    for bundle in bundles:
        name = bundle.get("name") if isinstance(bundle, dict) else None
        if not isinstance(name, str) or not name:
            problems.append(f"{MANIFEST_FILE}: every bundle needs a name")
            continue
        if bundle.get("location") != bundle_url(version, name):
            problems.append(
                f"{MANIFEST_FILE}: bundle {name} location must be {bundle_url(version, name)}"
            )
    return problems


def check(root: Path = ROOT) -> list[str]:
    """Return every versioning problem in the repository."""
    try:
        data = read_manifest(root)
    except VersionError as err:
        return [str(err)]
    problems = check_manifest(data)
    if not (root / CHANGELOG).is_file():
        problems.append(f"{CHANGELOG}: missing")
    else:
        problems += check_changelog(
            (root / CHANGELOG).read_text("utf-8"), str(data.get("version")), str(CHANGELOG)
        )
    return problems


def bump(part: str, root: Path = ROOT, date: dt.date | None = None) -> str:
    """Bump the package by ``part`` and release the changelog; return the new version."""
    if part not in PARTS:
        raise VersionError(f"unknown part {part!r}")
    if problems := check(root):
        raise VersionError("fix before bumping:\n  " + "\n  ".join(problems))
    data = read_manifest(root)
    new = bumped(str(data["version"]), part)
    today = date or dt.datetime.now().astimezone().date()
    changelog = release_changelog((root / CHANGELOG).read_text("utf-8"), new, today)
    data["version"] = new
    data["dateReleased"] = today.isoformat()
    for bundle in data["bundles"]:
        bundle["location"] = bundle_url(new, bundle["name"])
    (root / CHANGELOG).write_text(changelog, "utf-8")
    write_manifest(data, root)
    return new


def show(root: Path = ROOT) -> str:
    """Return a human-readable summary of the version."""
    data = read_manifest(root)
    return f"package  {data.get('packageName')} {data.get('version')} ({data.get('dateReleased')})"


def main(argv: list[str] | None = None) -> int:
    """Command-line entry point."""
    parser = argparse.ArgumentParser(description=(__doc__ or "").splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("show", help="print the version")
    sub.add_parser("check", help="fail on an inconsistent version, manifest or changelog")
    bump_parser = sub.add_parser("bump", help="increment the package version")
    bump_parser.add_argument("part", choices=PARTS)
    args = parser.parse_args(argv)

    try:
        if args.command == "show":
            sys.stdout.write(show() + "\n")
        elif args.command == "check":
            if problems := check():
                sys.stderr.write("Versioning problems:\n  " + "\n  ".join(problems) + "\n")
                return 1
            sys.stdout.write("Versions consistent.\n")
        else:
            new = bump(args.part)
            sys.stdout.write(f"package version is now {new}; nothing committed or tagged.\n")
    except VersionError as err:
        sys.stderr.write(f"error: {err}\n")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
