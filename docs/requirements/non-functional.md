<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Non-functional requirements

| Item | Value |
| --- | --- |
| Document | Quality requirements |
| Product | `oa-zwave` Hubitat Z-Wave drivers, libraries and app |
| Version | 0.1 (draft) |
| Author | Oleksiy Antonov |
| ID prefixes | `NFR-MNT`, `NFR-CMP`, `NFR-DOC` |
| Related | [Requirements overview](index.md), [Design](../design.md) |

Security and legal requirements are specified in [security.md](security.md)
and [legal.md](legal.md).

## Maintainability

| ID | Requirement | Rationale | Prio | Verif. | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| NFR-MNT-001 | The package shall have one `MAJOR.MINOR.PATCH` version in `packageManifest.json` and a Keep a Changelog `CHANGELOG.md`; make targets shall bump the version, the release date and the bundle locations and release the changelog section without committing or tagging, and checks shall fail on inconsistencies ([Versioning](../versioning.md)). | One version for HPM, bundles and documentation. | High | T | Verified | STK-006 |
| NFR-MNT-002 | A release shall be built only from a `v*` tag on `main` that equals the manifest version and is the latest tag, after `make check` and a traceability check requiring every requirement to be Verified. | Reproducible, verified releases. | High | I | Verified | STK-006 |
| NFR-MNT-003 | Every library, driver and app shall have Groovy tests that run locally and in CI without a hub; Python tooling shall pass ruff, strict mypy and pytest, and every file shall pass REUSE lint. | Regression protection without live devices. | High | T | Verified | STK-006 |

## Compatibility

| ID | Requirement | Rationale | Prio | Verif. | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| NFR-CMP-001 | The package shall declare `minimumHEVersion` 2.5.3, the oldest Hubitat Elevation platform version on which it was run. | HPM refuses installation on older hubs. | High | I | Verified | STK-005 |
| NFR-CMP-002 | Code identities shall stay stable: driver and app names, namespaces `oa` and `local.diagnostics`, and library references `oa.<name>` shall not change without a MAJOR (below 1.0.0: MINOR) version and a migration note in the changelog. | Hubitat matches existing code records and devices by name and namespace. | High | I | Verified | STK-005 |

## Documentation

| ID | Requirement | Rationale | Prio | Verif. | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| NFR-DOC-001 | The README shall summarise the package and link to the published user guide covering HPM installation, manual bundle import, updates, the drivers and removal. | Compact entry point. | High | I | Verified | STK-005 |
| NFR-DOC-002 | The documentation site shall be built with warnings as errors; only the manually dispatched Release workflow shall publish it to GitHub Pages, together with `packageManifest.json` and `repository.json`, from the release tag. | Published manifest always matches released assets. | Medium | I, T | Verified | STK-005, STK-006 |
| NFR-DOC-003 | A traceability matrix (stakeholder need → requirement → design element → verification, with a status summary) shall be generated from the requirement documents; generation shall fail on untraced requirements and unknown or unrefined stakeholder needs, and CI shall fail when the committed matrix is stale. | Requirements stay connected to code and tests. | Medium | T | Verified | STK-006 |

## Traceability

| Requirement | Design element | Verification |
| --- | --- | --- |
| NFR-MNT-001 | `scripts/versioning.py`, `Makefile` version targets | `tests/scripts/test_versioning.py` |
| NFR-MNT-002 | `.github/workflows/release.yml` | Inspection |
| NFR-MNT-003 | `Makefile` `test-groovy`, `lint`, `typecheck`, `reuse`; `.github/workflows/ci.yml` | CI `lint`, `test` and `groovy` jobs, `make check` |
| NFR-CMP-001 | `packageManifest.json` `minimumHEVersion` | Inspection |
| NFR-CMP-002 | `definition`/`library` names in `apps/` and `drivers/` | `tests/scripts/test_build_bundle.py::test_repository_bundles`; inspection on changes |
| NFR-DOC-001 | `README.md`, `docs/user-guide.md` | Inspection |
| NFR-DOC-002 | `docs/conf.py`, `.github/workflows/docs.yml`, `.github/workflows/release.yml` | `make docs` (`-W`), inspection |
| NFR-DOC-003 | `scripts/traceability.py`, `docs/requirements/traceability.md` | `tests/scripts/test_traceability.py` |
