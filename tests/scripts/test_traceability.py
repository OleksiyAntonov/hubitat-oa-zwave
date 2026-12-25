# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
"""Tests for the component traceability matrix generator (NFR-DOC-003)."""

from __future__ import annotations

from pathlib import Path
import shutil
from types import SimpleNamespace

from docutils import nodes
import pytest

from docs._ext import reqlinks
from scripts import traceability

REQUIREMENTS = traceability.REQUIREMENTS_DIR


@pytest.fixture
def req_dir(tmp_path: Path) -> Path:
    """Copy the real requirement documents into a temporary folder."""
    target = tmp_path / "requirements"
    shutil.copytree(REQUIREMENTS, target)
    return target


def test_committed_matrix_is_current() -> None:
    assert traceability.main(["--check"]) == 0


def test_rationale_class_only_marks_requirement_column() -> None:
    def row(*values: str) -> nodes.row:
        return nodes.row("", *(nodes.entry("", nodes.paragraph(text=value)) for value in values))

    header = row("ID", "Requirement", "Rationale")
    body = row("FR-DRV-001", "Statement", "Reason")
    document = nodes.document("", "")
    document += nodes.table("", nodes.thead("", header), nodes.tbody("", body))

    reqlinks._collect(SimpleNamespace(env=SimpleNamespace(docname="test")), document)

    assert "rationale-cell" in body[2]["classes"]
    assert "rationale-cell" not in body[1]["classes"]
    assert "fr-drv-001" in body["ids"]


def test_expand_ids_lists_and_ranges() -> None:
    assert traceability.expand_ids("FR-PKG-001, NFR-SEC-001..003") == [
        "FR-PKG-001",
        "NFR-SEC-001",
        "NFR-SEC-002",
        "NFR-SEC-003",
    ]
    with pytest.raises(traceability.TraceabilityError):
        traceability.expand_ids("NFR-SEC-003..001")
    with pytest.raises(traceability.TraceabilityError):
        traceability.expand_ids("see design")


def test_requirement_ids_read_every_document() -> None:
    ids = traceability.requirement_ids(REQUIREMENTS)
    assert {"FR-LIB-001", "SR-001", "NFR-SEC-001", "NFR-MNT-001", "NFR-LEG-001"} <= ids
    assert not any(req_id.startswith("STK") for req_id in ids)


def test_component_status_change_marks_matrix_stale(req_dir: Path) -> None:
    evidence = req_dir / traceability.COMPONENT_EVIDENCE
    text = evidence.read_text("utf-8")
    scope = "Child identity, mode commands and report-driven switch state in the stub hub"
    evidence.write_text(text.replace(f"{scope} | Verified", f"{scope} | Implemented"), "utf-8")
    args = ["--dir", str(req_dir)]
    assert traceability.main([*args, "--check"]) == 1
    assert traceability.main(args) == 0
    component_matrix = (req_dir / traceability.COMPONENT_MATRIX).read_text("utf-8")
    assert f"{scope} | Implemented" in component_matrix
    assert traceability.main([*args, "--check"]) == 0


def test_unknown_requirement_in_evidence_fails(
    req_dir: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    evidence = req_dir / traceability.COMPONENT_EVIDENCE
    text = evidence.read_text("utf-8")
    row = next(line for line in text.splitlines() if line.startswith("| drivers/"))
    cells = row.split(" | ")
    evidence.write_text(text.replace(row, " | ".join([cells[0], "FR-DRV-999", *cells[2:]])))
    assert traceability.main(["--check", "--dir", str(req_dir)]) == 1
    assert "unknown requirement" in capsys.readouterr().err


def test_component_missing_evidence_fails(tmp_path: Path) -> None:
    source = tmp_path / "drivers" / "example.groovy"
    source.parent.mkdir()
    source.touch()
    requirements = traceability.requirement_ids(REQUIREMENTS)
    header = "| " + " | ".join(traceability.COMPONENT_HEADER) + " |\n"
    separator = "| --- | --- | --- | --- | --- |\n"
    with pytest.raises(traceability.TraceabilityError, match="missing components"):
        traceability.render_components(tmp_path, header + separator, requirements)
    with pytest.raises(traceability.TraceabilityError, match="missing evidence"):
        traceability.render_components(
            tmp_path,
            header
            + separator
            + "| drivers/example.groovy | FR-DRV-001 | Guarded writes | Verified | — |\n",
            requirements,
        )
    with pytest.raises(traceability.TraceabilityError, match="incomplete row"):
        traceability.render_components(
            tmp_path,
            header + separator + "| drivers/example.groovy | FR-DRV-001 | | Verified | — |\n",
            requirements,
        )
