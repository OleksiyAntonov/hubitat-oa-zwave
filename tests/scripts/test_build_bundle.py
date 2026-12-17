# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
"""Tests for the Hubitat bundle builder (FR-PKG-001, FR-PKG-002)."""

from __future__ import annotations

import json
from pathlib import Path
import zipfile

import pytest

from scripts import build_bundle

LIBRARY = "library(author: 'Local', name: '{name}', namespace: 'oa', description: 'x')\n"
DRIVER = (
    "#include oa.{library}\n"
    "metadata {{\n"
    "    definition(name: 'oa@{name}', namespace: 'oa', author: 'Local') {{\n"
    "    }}\n"
    "}}\n"
)
APP = "definition(\n    name: 'oa@app',\n    namespace: 'oa',\n    description: 'a (b)'\n)\n"


@pytest.fixture
def repo(tmp_path: Path) -> Path:
    """Create a minimal package with one library, driver, app and diagnostics driver."""
    files = {
        "drivers/common/lib.groovy": LIBRARY.format(name="lib"),
        "drivers/vendor/dev.groovy": DRIVER.format(library="lib", name="dev"),
        "drivers/_diag/diag.groovy": DRIVER.format(library="lib", name="diag"),
        "apps/app.groovy": APP,
    }
    for name, text in files.items():
        (tmp_path / name).parent.mkdir(parents=True, exist_ok=True)
        (tmp_path / name).write_text(text)
    manifest = json.loads((build_bundle.ROOT / build_bundle.MANIFEST_FILE).read_text())
    (tmp_path / build_bundle.MANIFEST_FILE).write_text(json.dumps(manifest))
    return tmp_path


def _members(path: Path) -> dict[str, bytes]:
    with zipfile.ZipFile(path) as archive:
        return {name: archive.read(name) for name in archive.namelist()}


def test_minimal_bundles(repo: Path) -> None:
    main, diag = build_bundle.build(repo)
    files = _members(main)
    assert files["install.txt"] == files["update.txt"]
    assert files["install.txt"].decode().splitlines() == [
        "oa",
        "oa-zwave",
        "library oa.lib.groovy",
        "driver oa.dev.groovy",
        "app oa.app.groovy",
    ]
    assert files["oa.dev.groovy"] == (repo / "drivers/vendor/dev.groovy").read_bytes()
    assert not files["install.txt"].endswith(b"\n")
    assert _members(diag)["install.txt"].decode().splitlines()[2:] == [
        "library oa.lib.groovy",
        "driver oa.diag.groovy",
    ]


def test_repository_bundles(tmp_path: Path) -> None:
    main, diag = build_bundle.build(output=tmp_path)
    sources = build_bundle.discover()
    entries = _members(main)["install.txt"].decode().splitlines()
    kinds = [line.split()[0] for line in entries[2:]]
    assert kinds == sorted(kinds, key=build_bundle.KIND_ORDER.index)
    libraries = [s for s in sources if s.kind == "library"]
    assert {f"library {s.archive_name}" for s in libraries} <= set(entries)
    assert "app oa.oa_query_scheduler.groovy" in entries
    diag_entries = _members(diag)["install.txt"].decode().splitlines()
    assert "driver local.diagnostics.zwave_log_capture.groovy" in diag_entries
    assert not any("oa_abus" in line for line in diag_entries)


def test_build_is_deterministic(repo: Path, tmp_path: Path) -> None:
    first = [path.read_bytes() for path in build_bundle.build(repo, tmp_path / "a")]
    second = [path.read_bytes() for path in build_bundle.build(repo, tmp_path / "b")]
    assert first == second


def test_unknown_include_fails(repo: Path) -> None:
    (repo / "drivers/vendor/dev.groovy").write_text(DRIVER.format(library="missing", name="dev"))
    with pytest.raises(build_bundle.BundleError, match=r"unknown library oa\.missing"):
        build_bundle.build(repo)


def test_duplicate_definition_fails(repo: Path) -> None:
    (repo / "drivers/vendor/copy.groovy").write_text(DRIVER.format(library="lib", name="dev"))
    with pytest.raises(build_bundle.BundleError, match="duplicate definition"):
        build_bundle.build(repo)


def test_unused_library_fails(repo: Path) -> None:
    (repo / "drivers/common/spare.groovy").write_text(LIBRARY.format(name="spare"))
    with pytest.raises(build_bundle.BundleError, match=r"unused libraries: oa\.spare"):
        build_bundle.build(repo)


def test_library_include_and_unknown_file_fail(repo: Path) -> None:
    (repo / "drivers/common/lib.groovy").write_text("#include oa.x\n" + LIBRARY.format(name="lib"))
    with pytest.raises(build_bundle.BundleError, match="must not include"):
        build_bundle.build(repo)
    (repo / "drivers/common/lib.groovy").write_text("def x() {}\n")
    with pytest.raises(build_bundle.BundleError, match="neither a library nor a definition"):
        build_bundle.build(repo)


def test_manifest_bundles_must_match(repo: Path) -> None:
    manifest = json.loads((repo / build_bundle.MANIFEST_FILE).read_text())
    manifest["bundles"].pop()
    (repo / build_bundle.MANIFEST_FILE).write_text(json.dumps(manifest))
    with pytest.raises(build_bundle.BundleError, match="bundles must be"):
        build_bundle.build(repo)


def test_main_reports_errors(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    assert build_bundle.main(["--output", str(tmp_path)]) == 0
    assert (tmp_path / "oa-zwave.zip").is_file()

    def fail(**_: object) -> list[Path]:
        raise build_bundle.BundleError("broken")

    monkeypatch.setattr(build_bundle, "build", fail)
    assert build_bundle.main([]) == 1
    assert "error: broken" in capsys.readouterr().err
