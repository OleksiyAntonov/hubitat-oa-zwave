# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
"""Tests for the manifest release data tool (FR-PKG-003, NFR-MNT-001)."""

from __future__ import annotations

from pathlib import Path
import shutil
from typing import Any

import pytest

from scripts import manifest

VERSION = "0.1.0"


@pytest.fixture
def repo(tmp_path: Path) -> Path:
    """Write a consistent manifest and changelog for a released version."""
    shutil.copy(manifest.ROOT / manifest.MANIFEST_FILE, tmp_path / manifest.MANIFEST_FILE)
    data = manifest.read_manifest(tmp_path)
    data["version"] = VERSION
    data["dateReleased"] = "2026-01-01"
    for bundle in data["bundles"]:
        bundle["location"] = manifest.bundle_url(VERSION, bundle["name"])
    manifest.write_manifest(data, tmp_path)
    (tmp_path / manifest.CHANGELOG).write_text(
        "# Changelog\n\n## [Unreleased]\n\n"
        f"## [{VERSION}] - 2026-01-01\n\n### Added\n\n- Initial release.\n"
    )
    return tmp_path


def _manifest(repo: Path) -> dict[str, Any]:
    return manifest.read_manifest(repo)


def test_repository_is_consistent() -> None:
    assert manifest.check() == []


def test_sync_after_bump_updates_bundle_locations(repo: Path) -> None:
    # As after `belaypin version bump minor`: new version and changelog section.
    data = _manifest(repo)
    data["version"] = "0.2.0"
    manifest.write_manifest(data, repo)
    changelog = repo / manifest.CHANGELOG
    changelog.write_text(
        changelog.read_text().replace(
            "## [Unreleased]\n", "## [Unreleased]\n\n## [0.2.0] - 2026-12-12\n\n- Change.\n"
        )
    )
    assert any("location must be" in p for p in manifest.check(repo))
    assert manifest.sync(repo) is True
    data = _manifest(repo)
    assert data["dateReleased"] == "2026-12-12"
    assert {b["location"] for b in data["bundles"]} == {
        f"{manifest.RELEASE_URL}/v0.2.0/{b['name']}.zip" for b in data["bundles"]
    }
    assert manifest.check(repo) == []
    assert manifest.sync(repo) is False


def test_check_rejects_wrong_location(repo: Path) -> None:
    data = _manifest(repo)
    data["bundles"][0]["location"] = "https://example.com/oa-zwave.zip"
    manifest.write_manifest(data, repo)
    assert any("location must be" in p for p in manifest.check(repo))


def test_check_rejects_stale_release_date(repo: Path) -> None:
    data = _manifest(repo)
    data["dateReleased"] = "2026-02-02"
    manifest.write_manifest(data, repo)
    assert manifest.check(repo) == [
        f"{manifest.MANIFEST_FILE}: dateReleased must be 2026-01-01 as in {manifest.CHANGELOG}"
    ]


def test_unreleased_version_keeps_valid_date(repo: Path) -> None:
    (repo / manifest.CHANGELOG).write_text("# Changelog\n\n## [Unreleased]\n")
    assert manifest.check(repo) == []
    data = _manifest(repo)
    data["dateReleased"] = "soon"
    manifest.write_manifest(data, repo)
    assert any("dateReleased" in p for p in manifest.check(repo))


def test_check_rejects_invalid_manifest(repo: Path) -> None:
    data = _manifest(repo)
    data["bundles"] = []
    manifest.write_manifest(data, repo)
    assert any("non-empty list" in p for p in manifest.check(repo))
    data["bundles"] = [{"location": "x"}]
    manifest.write_manifest(data, repo)
    assert any("needs a name" in p for p in manifest.check(repo))
    (repo / manifest.MANIFEST_FILE).write_text("[]")
    assert manifest.check(repo) == [f"{manifest.MANIFEST_FILE}: must be a JSON object"]
    (repo / manifest.CHANGELOG).unlink()
    (repo / manifest.MANIFEST_FILE).write_text("{")
    assert manifest.check(repo)[0].startswith(f"{manifest.MANIFEST_FILE}:")


def test_missing_changelog_fails(repo: Path) -> None:
    (repo / manifest.CHANGELOG).unlink()
    assert manifest.check(repo)[0].startswith(f"{manifest.CHANGELOG}:")


def test_main(capsys: pytest.CaptureFixture[str]) -> None:
    assert manifest.main(["check"]) == 0
    assert "consistent" in capsys.readouterr().out
    assert manifest.main(["sync"]) == 0
    assert "already up to date" in capsys.readouterr().out
