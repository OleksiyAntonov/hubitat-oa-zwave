# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
"""Build the Hubitat Bundle ZIP files of the package (FR-PKG-001..003).

A Hubitat Bundle is a ZIP archive with the Groovy sources and the identical
manifests ``install.txt`` and ``update.txt``. A manifest lists the bundle
namespace, the bundle name and one ``library``, ``driver`` or ``app`` entry
per archived file; libraries come first so that drivers can include them.
Every bundle in ``packageManifest.json`` is built. Its contents are selected
by :data:`SELECTIONS`; libraries needed through ``#include`` are added
automatically. The archives are deterministic: identical sources give
byte-identical ZIP files.
"""

from __future__ import annotations

import argparse
from collections.abc import Callable, Iterable
from dataclasses import dataclass
import json
from pathlib import Path
import re
import sys
import zipfile

ROOT = Path(__file__).resolve().parent.parent
MANIFEST_FILE = Path("packageManifest.json")
SOURCE_DIRS = ("apps", "drivers")
DIAGNOSTICS_DIR = Path("drivers/_diag")
ZIP_DATE = (1980, 1, 1, 0, 0, 0)
KIND_ORDER = ("library", "driver", "app")

_ARGS = r"\s*\((?P<args>(?:'[^']*'|[^')])*)\)"
_LIBRARY_RE = re.compile(r"^library" + _ARGS, re.MULTILINE)
_DEFINITION_RE = re.compile(r"^\s*definition" + _ARGS, re.MULTILINE)
_ARG_RE = re.compile(r"\b(?P<key>name|namespace)\s*:\s*'(?P<value>[^']+)'")
_INCLUDE_RE = re.compile(r"^#include\s+(?P<ref>\S+)\s*$", re.MULTILINE)


class BundleError(Exception):
    """Invalid sources or bundle configuration."""


@dataclass(frozen=True)
class Source:
    """One Groovy library, driver or app."""

    path: Path
    kind: str
    namespace: str
    name: str
    includes: tuple[str, ...]

    @property
    def ref(self) -> str:
        """Return the ``namespace.name`` reference used by ``#include``."""
        return f"{self.namespace}.{self.name}"

    @property
    def archive_name(self) -> str:
        """Return the file name of the source inside a bundle."""
        identifier = self.name if self.kind == "library" else self.path.stem
        return f"{self.namespace}.{identifier}.groovy"


def _args(text: str, path: Path) -> dict[str, str]:
    values = {m.group("key"): m.group("value") for m in _ARG_RE.finditer(text)}
    if set(values) != {"name", "namespace"}:
        raise BundleError(f"{path}: definition needs a quoted name and namespace")
    return values


def parse_source(path: Path, root: Path = ROOT) -> Source:
    """Classify a Groovy file and read its identity and includes."""
    text = (root / path).read_text("utf-8")
    includes = tuple(m.group("ref") for m in _INCLUDE_RE.finditer(text))
    if library := _LIBRARY_RE.search(text):
        if includes:
            raise BundleError(f"{path}: libraries must not include other libraries")
        args, kind = _args(library.group("args"), path), "library"
    elif definition := _DEFINITION_RE.search(text):
        args = _args(definition.group("args"), path)
        kind = "app" if path.parts[0] == "apps" else "driver"
    else:
        raise BundleError(f"{path}: neither a library nor a definition")
    return Source(path, kind, args["namespace"], args["name"], includes)


def discover(root: Path = ROOT) -> list[Source]:
    """Return every Groovy source in the package directories."""
    paths = sorted(
        path.relative_to(root)
        for directory in SOURCE_DIRS
        for path in (root / directory).rglob("*.groovy")
    )
    return [parse_source(path, root) for path in paths]


def _is_diagnostic(source: Source) -> bool:
    return source.path.is_relative_to(DIAGNOSTICS_DIR)


SELECTIONS: dict[str, Callable[[Source], bool]] = {
    "oa-zwave": lambda source: not _is_diagnostic(source),
    "oa-zwave-diagnostics": _is_diagnostic,
}


def select(sources: Iterable[Source], chosen: Callable[[Source], bool]) -> list[Source]:
    """Return the chosen sources plus every library they include, in install order."""
    sources = list(sources)
    libraries = {s.ref: s for s in sources if s.kind == "library"}
    selected = {s.path: s for s in sources if chosen(s)}
    for source in list(selected.values()):
        for ref in source.includes:
            if ref not in libraries:
                raise BundleError(f"{source.path}: unknown library {ref}")
            selected[libraries[ref].path] = libraries[ref]
    return sorted(selected.values(), key=lambda s: (KIND_ORDER.index(s.kind), s.archive_name))


def validate(sources: list[Source]) -> None:
    """Reject duplicate identities or archive names and unused libraries."""
    for label, key in (
        ("archive name", lambda s: s.archive_name),
        ("definition", lambda s: (s.kind, s.ref)),
    ):
        seen: dict[object, Path] = {}
        for source in sources:
            if (value := key(source)) in seen:
                raise BundleError(f"duplicate {label} in {seen[value]} and {source.path}")
            seen[value] = source.path
    used = {ref for s in sources for ref in s.includes}
    if unused := sorted(s.ref for s in sources if s.kind == "library" and s.ref not in used):
        raise BundleError("unused libraries: " + ", ".join(unused))


def install_text(namespace: str, name: str, sources: list[Source]) -> str:
    """Return the ``install.txt``/``update.txt`` content of a bundle."""
    lines = [namespace, name, *(f"{s.kind} {s.archive_name}" for s in sources)]
    return "\n".join(lines)


def write_zip(target: Path, files: dict[str, bytes]) -> None:
    """Write a deterministic ZIP archive with the given members."""
    target.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(target, "w") as archive:
        for member, data in files.items():
            info = zipfile.ZipInfo(member, date_time=ZIP_DATE)
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            archive.writestr(info, data)


def build(root: Path = ROOT, output: Path | None = None) -> list[Path]:
    """Build every bundle of the package manifest; return the written paths."""
    manifest = json.loads((root / MANIFEST_FILE).read_text("utf-8"))
    sources = discover(root)
    validate(sources)
    bundles = manifest.get("bundles", [])
    names = [bundle.get("name") for bundle in bundles]
    if sorted(names) != sorted(SELECTIONS):
        raise BundleError(f"{MANIFEST_FILE}: bundles must be {sorted(SELECTIONS)}, got {names}")
    covered: set[Path] = set()
    written: list[Path] = []
    out = output or root / "dist"
    for bundle in bundles:
        selected = select(sources, SELECTIONS[bundle["name"]])
        covered.update(s.path for s in selected)
        text = install_text(bundle["namespace"], bundle["name"], selected).encode()
        files = {"install.txt": text, "update.txt": text}
        files |= {s.archive_name: (root / s.path).read_bytes() for s in selected}
        target = out / f"{bundle['name']}.zip"
        write_zip(target, files)
        written.append(target)
    if missing := sorted(str(s.path) for s in sources if s.path not in covered):
        raise BundleError("sources in no bundle: " + ", ".join(missing))
    return written


def main(argv: list[str] | None = None) -> int:
    """Command-line entry point."""
    parser = argparse.ArgumentParser(description=(__doc__ or "").splitlines()[0])
    parser.add_argument("--output", type=Path, default=None, help="output directory (dist/)")
    args = parser.parse_args(argv)
    try:
        for path in build(output=args.output):
            sys.stdout.write(f"{path}\n")
    except (BundleError, OSError, json.JSONDecodeError) as err:
        sys.stderr.write(f"error: {err}\n")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
