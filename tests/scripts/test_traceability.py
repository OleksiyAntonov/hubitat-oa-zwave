# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
"""Tests for the traceability matrix generator (NFR-DOC-003)."""

from __future__ import annotations

from dataclasses import replace
from pathlib import Path
import shutil
from types import SimpleNamespace

from docutils import nodes
import pytest

from docs._ext import reqlinks
from scripts import traceability

REQUIREMENTS = traceability.ROOT / traceability.REQUIREMENTS_DIR


@pytest.fixture
def req_dir(tmp_path: Path) -> Path:
    """Copy the real requirement documents into a temporary folder."""
    target = tmp_path / "requirements"
    shutil.copytree(REQUIREMENTS, target)
    return target


def test_committed_matrix_is_current() -> None:
    assert traceability.main(["--check"]) == 0


def test_release_gate_rejects_pending_requirements_without_writing(
    req_dir: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    legal = req_dir / "legal.md"
    text = legal.read_text("utf-8")
    row = next(line for line in text.splitlines() if line.startswith("| NFR-LEG-001 |"))
    legal.write_text(text.replace(row, row.replace("| Verified |", "| Implemented |")), "utf-8")
    matrix = req_dir / traceability.MATRIX_FILE
    before = matrix.read_bytes()
    assert traceability.main(["--require-verified", "--dir", str(req_dir)]) == 1
    assert "NFR-LEG-001: Implemented" in capsys.readouterr().err
    assert matrix.read_bytes() == before


def test_release_gate_accepts_verified_requirements() -> None:
    _, requirements = traceability.collect(REQUIREMENTS)
    traceability.require_verified(
        {key: replace(req, status="Verified") for key, req in requirements.items()}
    )
    with pytest.raises(traceability.TraceabilityError, match="required"):
        traceability.require_verified({})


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


def test_check_detects_stale_matrix(req_dir: Path) -> None:
    matrix = req_dir / traceability.MATRIX_FILE
    matrix.write_text(matrix.read_text("utf-8") + "edited\n", "utf-8")
    assert traceability.main(["--check", "--dir", str(req_dir)]) == 1
    assert traceability.main(["--dir", str(req_dir)]) == 0
    assert traceability.main(["--check", "--dir", str(req_dir)]) == 0


def test_component_status_change_marks_only_component_matrix_stale(req_dir: Path) -> None:
    matrix = req_dir / traceability.MATRIX_FILE
    before = matrix.read_bytes()
    evidence = req_dir / traceability.COMPONENT_EVIDENCE
    text = evidence.read_text("utf-8")
    scope = "Child identity, mode commands and report-driven switch state in the stub hub"
    evidence.write_text(text.replace(f"{scope} | Verified", f"{scope} | Implemented"), "utf-8")
    args = ["--dir", str(req_dir)]
    assert traceability.main([*args, "--check"]) == 1
    assert traceability.main(args) == 0
    assert matrix.read_bytes() == before
    component_matrix = (req_dir / traceability.COMPONENT_MATRIX).read_text("utf-8")
    assert f"{scope} | Implemented" in component_matrix
    assert traceability.main([*args, "--check"]) == 0


def test_component_missing_evidence_fails(tmp_path: Path) -> None:
    source = tmp_path / "drivers" / "example.groovy"
    source.parent.mkdir()
    source.touch()
    _, requirements = traceability.collect(REQUIREMENTS)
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


def test_untraced_requirement_fails(req_dir: Path, capsys: pytest.CaptureFixture[str]) -> None:
    legal = req_dir / "legal.md"
    trace_row = "| NFR-LEG-003 | `NOTICE`, `README.md`, `docs/index.md` | Inspection |\n"
    legal.write_text(legal.read_text("utf-8").replace(trace_row, ""), "utf-8")
    assert traceability.main(["--check", "--dir", str(req_dir)]) == 1
    assert "NFR-LEG-003 is not traced" in capsys.readouterr().err


def test_unknown_reference_fails(req_dir: Path, capsys: pytest.CaptureFixture[str]) -> None:
    legal = req_dir / "legal.md"
    legal.write_text(legal.read_text("utf-8").replace("| STK-007 |", "| STK-099 |", 1), "utf-8")
    assert traceability.main(["--check", "--dir", str(req_dir)]) == 1
    assert "STK-099" in capsys.readouterr().err


def test_obsolete_owner_column_fails(req_dir: Path) -> None:
    functional = req_dir / "functional.md"
    functional.write_text(
        functional.read_text("utf-8").replace(
            "| ID | Requirement | Rationale | Prio | Verif. | Status | Source |",
            "| ID | Requirement | Rationale | Prio | Verif. | Status | Source | Owner |",
            1,
        ),
        "utf-8",
    )
    with pytest.raises(traceability.TraceabilityError, match="requirement table must omit Owner"):
        traceability.collect(req_dir)
