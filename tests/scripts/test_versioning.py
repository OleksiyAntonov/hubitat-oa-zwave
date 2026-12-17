# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
"""Tests for the version tool (NFR-MNT-001, FR-PKG-003)."""

from __future__ import annotations

import datetime as dt
import json
from pathlib import Path
import shutil
from typing import Any

import pytest

from scripts import versioning

DATE = dt.date(2026, 12, 12)
VERSION = "0.1.0"


@pytest.fixture
def repo(tmp_path: Path) -> Path:
    """Write a manifest and changelog for a fixed version into a temporary repository."""
    shutil.copy(versioning.ROOT / versioning.MANIFEST_FILE, tmp_path / versioning.MANIFEST_FILE)
    data = versioning.read_manifest(tmp_path)
    data["version"] = VERSION
    data["dateReleased"] = "2026-01-01"
    for bundle in data["bundles"]:
        bundle["location"] = versioning.bundle_url(VERSION, bundle["name"])
    versioning.write_manifest(data, tmp_path)
    (tmp_path / versioning.CHANGELOG).write_text(
        "# Changelog\n\n## [Unreleased]\n\n### Added\n\n- Example change.\n\n"
        f"## [{VERSION}] - 2026-01-01\n\n### Added\n\n- Initial release.\n"
    )
    return tmp_path


def _manifest(repo: Path) -> dict[str, Any]:
    return versioning.read_manifest(repo)


def test_repository_is_consistent() -> None:
    assert versioning.check() == []


@pytest.mark.parametrize(
    ("part", "expected"), [("major", "1.0.0"), ("minor", "0.2.0"), ("patch", "0.1.1")]
)
def test_bumped(part: str, expected: str) -> None:
    assert versioning.bumped(VERSION, part) == expected


def test_parse_rejects_suffixes() -> None:
    with pytest.raises(versioning.VersionError):
        versioning.parse("1.0.0-rc1")
    with pytest.raises(versioning.VersionError):
        versioning.bumped(VERSION, "build")


def test_bump_updates_bundle_locations(repo: Path) -> None:
    assert versioning.bump("minor", repo, DATE) == "0.2.0"
    data = _manifest(repo)
    assert data["version"] == "0.2.0"
    assert data["dateReleased"] == "2026-12-12"
    assert {b["location"] for b in data["bundles"]} == {
        f"{versioning.RELEASE_URL}/v0.2.0/{b['name']}.zip" for b in data["bundles"]
    }
    changelog = (repo / versioning.CHANGELOG).read_text()
    assert "## [Unreleased]\n\n## [0.2.0] - 2026-12-12\n\n### Added\n\n- Example change.\n" in (
        changelog
    )
    assert versioning.check(repo) == []


def test_bump_refuses_empty_unreleased(repo: Path) -> None:
    versioning.bump("patch", repo, DATE)
    with pytest.raises(versioning.VersionError, match="empty"):
        versioning.bump("patch", repo, DATE)


def test_check_rejects_wrong_location(repo: Path) -> None:
    data = _manifest(repo)
    data["bundles"][0]["location"] = "https://example.com/oa-zwave.zip"
    versioning.write_manifest(data, repo)
    assert any("location must be" in p for p in versioning.check(repo))
    with pytest.raises(versioning.VersionError, match="fix before bumping"):
        versioning.bump("patch", repo, DATE)


def test_check_rejects_changelog_problems(repo: Path) -> None:
    (repo / versioning.CHANGELOG).write_text(
        "# Changelog\n\n## [0.0.9] - 2026-01-01\n\n## [0.1.0] - bad\n"
    )
    problems = versioning.check(repo)
    assert any("first section" in p for p in problems)
    assert any("invalid heading" in p for p in problems)
    assert any("differs from version" in p for p in problems)


def test_check_rejects_invalid_manifest(repo: Path) -> None:
    data = _manifest(repo)
    data["dateReleased"] = "soon"
    data["bundles"] = []
    versioning.write_manifest(data, repo)
    problems = versioning.check(repo)
    assert any("dateReleased" in p for p in problems)
    assert any("non-empty list" in p for p in problems)
    (repo / versioning.MANIFEST_FILE).write_text("[]")
    assert versioning.check(repo) == [f"{versioning.MANIFEST_FILE}: must be a JSON object"]


def test_main(capsys: pytest.CaptureFixture[str]) -> None:
    assert versioning.main(["show"]) == 0
    assert "oa Z-Wave drivers" in capsys.readouterr().out
    assert versioning.main(["check"]) == 0
    assert json.loads((versioning.ROOT / versioning.MANIFEST_FILE).read_text())["version"]
