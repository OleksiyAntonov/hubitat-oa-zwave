# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
"""Keep the HPM manifest release data in step with its version (FR-PKG-003).

``belaypin version`` owns the ``version`` field of ``packageManifest.json`` and
the changelog. This tool derives the remaining release data from them: every
bundle ``location`` points at the GitHub release asset of that version, and
``dateReleased`` equals the date of the changelog section of that version.
``sync`` rewrites both after a bump; ``check`` fails when they are stale.
Nothing is committed or tagged.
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
RELEASE_URL = "https://github.com/OleksiyAntonov/hubitat-oa-zwave/releases/download"

_HEADING_RE = re.compile(r"^## \[(?P<version>[^\]]+)\](?: - (?P<date>\S+))?\s*$", re.MULTILINE)


class ManifestError(Exception):
    """Unreadable or invalid manifest data."""


def bundle_url(version: str, name: str) -> str:
    """Return the release asset URL of bundle ``name`` for ``version``."""
    return f"{RELEASE_URL}/v{version}/{name}.zip"


def read_manifest(root: Path = ROOT) -> dict[str, Any]:
    """Read the HPM manifest."""
    try:
        data = json.loads((root / MANIFEST_FILE).read_text("utf-8"))
    except (OSError, json.JSONDecodeError) as err:
        raise ManifestError(f"{MANIFEST_FILE}: {err}") from err
    if not isinstance(data, dict):
        raise ManifestError(f"{MANIFEST_FILE}: must be a JSON object")
    return data


def write_manifest(data: dict[str, Any], root: Path = ROOT) -> None:
    """Write the HPM manifest with stable formatting."""
    (root / MANIFEST_FILE).write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n")


def release_date(root: Path, version: str) -> str | None:
    """Return the changelog date of ``version``, or ``None`` before its release."""
    try:
        text = (root / CHANGELOG).read_text("utf-8")
    except OSError as err:
        raise ManifestError(f"{CHANGELOG}: {err}") from err
    for heading in _HEADING_RE.finditer(text):
        if heading.group("version") == version:
            return heading.group("date")
    return None


def expected(data: dict[str, Any], root: Path = ROOT) -> dict[str, Any]:
    """Return ``data`` with the bundle locations and release date of its version."""
    version = str(data.get("version"))
    bundles = data.get("bundles")
    if not isinstance(bundles, list) or not bundles:
        raise ManifestError(f"{MANIFEST_FILE}: bundles must be a non-empty list")
    result = dict(data)
    result["bundles"] = []
    for bundle in bundles:
        name = bundle.get("name") if isinstance(bundle, dict) else None
        if not isinstance(name, str) or not name:
            raise ManifestError(f"{MANIFEST_FILE}: every bundle needs a name")
        result["bundles"].append({**bundle, "location": bundle_url(version, name)})
    if (date := release_date(root, version)) is not None:
        result["dateReleased"] = date
    try:
        dt.date.fromisoformat(str(result.get("dateReleased")))
    except ValueError:
        raise ManifestError(f"{MANIFEST_FILE}: dateReleased must be YYYY-MM-DD") from None
    return result


def check(root: Path = ROOT) -> list[str]:
    """Return every problem in the manifest release data."""
    try:
        data = read_manifest(root)
        target = expected(data, root)
    except ManifestError as err:
        return [str(err)]
    problems = [
        f"{MANIFEST_FILE}: bundle {new['name']} location must be {new['location']}"
        for old, new in zip(data["bundles"], target["bundles"], strict=True)
        if old.get("location") != new["location"]
    ]
    if data.get("dateReleased") != target["dateReleased"]:
        problems.append(
            f"{MANIFEST_FILE}: dateReleased must be {target['dateReleased']} as in {CHANGELOG}"
        )
    return problems


def sync(root: Path = ROOT) -> bool:
    """Rewrite stale release data; return whether the manifest changed."""
    data = read_manifest(root)
    target = expected(data, root)
    if target == data:
        return False
    write_manifest(target, root)
    return True


def main(argv: list[str] | None = None) -> int:
    """Command-line entry point."""
    parser = argparse.ArgumentParser(description=(__doc__ or "").splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("check", help="fail on stale bundle locations or release date")
    sub.add_parser("sync", help="rewrite the bundle locations and release date")
    args = parser.parse_args(argv)

    try:
        if args.command == "check":
            if problems := check():
                sys.stderr.write("Manifest problems:\n  " + "\n  ".join(problems) + "\n")
                return 1
            sys.stdout.write("Manifest consistent.\n")
        elif sync():
            sys.stdout.write(f"{MANIFEST_FILE} updated; nothing committed or tagged.\n")
        else:
            sys.stdout.write(f"{MANIFEST_FILE} already up to date.\n")
    except ManifestError as err:
        sys.stderr.write(f"error: {err}\n")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
