# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
"""Generate the driver and library traceability matrix (NFR-DOC-003).

``belaypin trace`` generates and checks the system matrix
``docs/requirements/traceability.md``. This tool renders the component matrix
``docs/requirements/component-traceability.md`` from the explicit scoped
evidence in ``component-evidence.md``: every driver and library needs at least
one case, every case cites known requirements and existing Groovy tests. Run
with ``--check`` to fail when the committed matrix is stale or the evidence is
inconsistent.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent.parent
REQUIREMENTS_DIR = ROOT / "docs" / "requirements"
COMPONENT_EVIDENCE = "component-evidence.md"
COMPONENT_MATRIX = "component-traceability.md"

# Requirement documents whose tables define the requirement IDs.
DOCUMENTS = ("functional.md", "safety.md", "security.md", "non-functional.md", "legal.md")
COMPONENT_HEADER = ["Component", "Requirement", "Verified or pending scope", "Status", "Evidence"]
COMPONENT_STATUSES = {"Draft", "Implemented", "Verified", "Open", "Rejected", "Obsolete"}

_ID_RE = re.compile(r"^(?:STK|FR-(?:LIB|DRV|APP|PKG)|SR|NFR-[A-Z0-9]+)-\d{3}$")
_RANGE_RE = re.compile(r"^(?P<prefix>.+-)(?P<start>\d{3})\.\.(?P<end>\d{3})$")
_SEPARATOR_RE = re.compile(r"^\|(?:\s*:?-{3,}:?\s*\|)+$")

SPDX_HEADER = """<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->
"""


class TraceabilityError(Exception):
    """Raised when the component evidence is inconsistent."""


def _split_row(line: str) -> list[str]:
    return [cell.strip() for cell in line.strip().strip("|").split("|")]


def parse_tables(text: str) -> list[tuple[list[str], list[list[str]]]]:
    """Return every Markdown table as (header, rows)."""
    tables: list[tuple[list[str], list[list[str]]]] = []
    lines = text.splitlines()
    index = 0
    while index < len(lines) - 1:
        if lines[index].startswith("|") and _SEPARATOR_RE.match(lines[index + 1]):
            header = _split_row(lines[index])
            rows: list[list[str]] = []
            index += 2
            while index < len(lines) and lines[index].startswith("|"):
                rows.append(_split_row(lines[index]))
                index += 1
            tables.append((header, rows))
        else:
            index += 1
    return tables


def expand_ids(cell: str) -> list[str]:
    """Expand ``A-001, A-003`` lists and ``A-001..003`` ranges into IDs."""
    ids: list[str] = []
    for raw_part in cell.split(","):
        part = raw_part.strip()
        if match := _RANGE_RE.match(part):
            start, end = int(match["start"]), int(match["end"])
            if end <= start:
                raise TraceabilityError(f"invalid ID range {part!r}")
            ids.extend(f"{match['prefix']}{number:03d}" for number in range(start, end + 1))
        elif _ID_RE.match(part):
            ids.append(part)
        else:
            raise TraceabilityError(f"invalid requirement reference {part!r}")
    return ids


def requirement_ids(requirements_dir: Path) -> set[str]:
    """Return the IDs defined in the requirement tables (validated by belaypin trace)."""
    ids: set[str] = set()
    for file_name in DOCUMENTS:
        text = (requirements_dir / file_name).read_text("utf-8")
        for header, rows in parse_tables(text):
            if header and header[0] == "ID" and "Status" in header:
                ids.update(row[0] for row in rows)
    return ids


def _counts(statuses: list[str]) -> list[int]:
    counts = [
        len(statuses),
        sum(status.startswith("Verified") for status in statuses),
        sum(status.startswith("Implemented") for status in statuses),
        sum(status.startswith("Open") for status in statuses),
    ]
    counts.append(counts[0] - sum(counts[1:]))
    return counts


def render_components(root: Path, evidence: str, requirements: set[str]) -> str:
    """Render independently scoped verification matrices for all drivers and libraries."""
    rows: dict[str, list[tuple[str, str, str, str]]] = {
        path.relative_to(root).as_posix(): []
        for path in sorted((root / "drivers").rglob("*.groovy"))
    }
    seen: set[tuple[str, str]] = set()
    for header, records in parse_tables(evidence):
        if header != COMPONENT_HEADER:
            continue
        for row in records:
            if len(row) != len(COMPONENT_HEADER) or not all(row):
                raise TraceabilityError(f"{COMPONENT_EVIDENCE}: incomplete row {row}")
            path, refs, scope, status, proof = row
            if path not in rows or status not in COMPONENT_STATUSES or (path, scope) in seen:
                raise TraceabilityError(f"{COMPONENT_EVIDENCE}: invalid or duplicate row {row}")
            if any(ref not in requirements for ref in expand_ids(refs)):
                raise TraceabilityError(f"{COMPONENT_EVIDENCE}: unknown requirement in {refs}")
            tests = re.findall(r"`(tests/[^`]+_test\.groovy)`", proof)
            if (status == "Verified" and proof == "—") or any(
                not (root / test).is_file() for test in tests
            ):
                raise TraceabilityError(
                    f"{COMPONENT_EVIDENCE}: missing evidence for {path}: {scope}"
                )
            seen.add((path, scope))
            rows[path].append((refs, scope, status, proof))

    missing = [path for path, entries in rows.items() if not entries]
    if missing:
        raise TraceabilityError(f"{COMPONENT_EVIDENCE}: missing components: {', '.join(missing)}")

    lines = [
        SPDX_HEADER,
        "# Driver and library traceability",
        "",
        "Generated by `make traceability` from [Component evidence](component-evidence.md).",
        "Counts cover only the listed cases, not overall release or hardware readiness.",
        "",
        "## Readiness overview",
        "",
        "| Component | Cases | Verified | Implemented | Open | Other |",
        "| --- | --- | --- | --- | --- | --- |",
    ]
    for path, entries in rows.items():
        heading = Path(path).stem.replace("_", "-")
        counts = _counts([status for _, _, status, _ in entries])
        lines.append(f"| [{heading}](#{heading}) | " + " | ".join(map(str, counts)) + " |")

    for path, entries in rows.items():
        lines += [
            "",
            f"## {Path(path).stem.replace('_', '-')}",
            "",
            f"Design: `{path}`.",
            "",
            "| Requirement | Scope | Status | Evidence or gap |",
            "| --- | --- | --- | --- |",
        ]
        lines.extend(
            f"| {refs} | {scope} | {status} | {proof} |" for refs, scope, status, proof in entries
        )
    return "\n".join(lines) + "\n"


def main(argv: list[str] | None = None) -> int:
    """Generate or check the component traceability matrix."""
    parser = argparse.ArgumentParser(description="Generate the component traceability matrix.")
    parser.add_argument("--check", action="store_true", help="fail if the matrix is stale")
    parser.add_argument("--dir", type=Path, default=REQUIREMENTS_DIR, help="requirements folder")
    args = parser.parse_args(argv)
    requirements_dir: Path = args.dir
    target = requirements_dir / COMPONENT_MATRIX
    try:
        content = render_components(
            ROOT,
            (requirements_dir / COMPONENT_EVIDENCE).read_text("utf-8"),
            requirement_ids(requirements_dir),
        )
    except (TraceabilityError, OSError) as err:
        sys.stderr.write(f"traceability: {err}\n")
        return 1
    if args.check:
        if not target.exists() or target.read_text("utf-8") != content:
            sys.stderr.write(f"traceability: {target} is stale; run `make traceability`\n")
            return 1
    else:
        target.write_text(content, "utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
