<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Copilot instructions for hubitat-oa-zwave

Hubitat Elevation Z-Wave drivers, shared libraries and the
`oa@queryscheduler` app, distributed as Hubitat Bundles that the Hubitat
Package Manager (HPM) installs.

## Repository layout

| Path | Content |
| --- | --- |
| `drivers/<vendor>/` | Product drivers (`oa` namespace). |
| `drivers/common/` | Shared libraries (`#include oa.<name>`). |
| `drivers/_diag/` | Optional diagnostics drivers (`local.diagnostics`). |
| `apps/` | The `oa@queryscheduler` app. |
| `tests/drivers/`, `tests/apps/` | Groovy tests with hub stubs. |
| `tests/scripts/` | pytest tests of the tooling. |
| `scripts/` | Bundle builder, manifest and component traceability tools. |
| `packageManifest.json`, `repository.json` | HPM manifest and repository entry. |
| `docs/requirements/` | Requirements, one document per type (overview in `index.md`). |
| `docs/` | Sphinx site (MyST Markdown) published on GitHub Pages. |
| `.github/workflows/` | CI, docs, CodeQL and release. |

## Commands

Use `uv` with Python 3.14.2+, Java 21+ and Groovy 6. `make check` must pass
before you finish:

- `make setup` — install the locked dependencies; `make ci-deps` installs
  hash-checked dependencies from `uv.lock` (workflows set `UV_NO_SYNC=1`)
- `make lint` / `make format` / `make typecheck` / `make reuse` /
  `make markdownlint` / `make spell` (cspell, English and German; add
  project terms to `cspell.json` `words` in lower case)
- `make test` — pytest with coverage (minimum 90 %)
- `make test-groovy` — every `tests/**/*_test.groovy` (the shared
  version-diagnostics contract runs from the driver tests)
- `make build` — `dist/oa-zwave.zip` and `dist/oa-zwave-diagnostics.zip`
- `make traceability` / `make traceability-check` (`belaypin trace` and the
  component matrix)
- `make audit` — read-only check of the GitHub repository settings
- `make version-show` / `make version-check` /
  `make version-major|minor|patch`
- `make docs` — Sphinx with warnings as errors; `make docs-serve` previews it

## Mandatory rules

1. **Hubitat rules.** Follow
   [drivers.instructions.md](instructions/drivers.instructions.md) and the
   safety requirements (`SR-*`). Never write configuration, associations or
   intervals implicitly; refresh and diagnostics stay read-only.
2. **No live devices.** Never send commands to, or change settings on, a real
   hub or device. Tell the user what to change and let them do it. Tests use
   stubs only.
3. **Stable identities.** Hubitat matches code by namespace and name. Never
   rename a driver, app, library or namespace without a migration note in the
   changelog. Product code uses `oa`; diagnostics drivers use
   `local.diagnostics`.
4. **Packaging.** `scripts/build_bundle.py` derives bundle contents from the
   `#include` statements and the manifest's bundle list; it fails on unknown
   or unused libraries and duplicate definitions. Bundle `location` URLs are
   release assets of the tag `v<version>`; only `make version-*` changes them.
   Never hand-edit generated ZIPs or add files the builder cannot discover.
5. **Requirements traceability.** Each requirement document's Traceability
   section names the implementing code and verifying tests. When behaviour
   changes, update the matching document in `docs/requirements/`
   (including its Traceability section) and `docs/design.md` in the same
   change. New and changed requirements follow
   `docs/requirements/writing.md`. `docs/requirements/traceability.md` is
   generated: run `make traceability`, never edit it. Tables omit Owner.
   Release runs `--require-verified`: every requirement must be `Verified`.
   Promote applicable cases and fully satisfied requirements to `Verified`
   in the same change that records sufficient current evidence from normal
   testing, inspection, or logs; never wait for a dedicated test session.
   Record scope and evidence in `docs/requirements/component-evidence.md`,
   with at least one case per driver/library. Stub tests prove only their
   tested code paths, not hub or device behavior. Keep component matrices
   generated, and require both matrices to be current in traceability checks.
6. **Licensing.** Every file carries the SPDX header naming Oleksiy Antonov
   and `Apache-2.0`; Groovy and JSON files are covered by `REUSE.toml` so
   that hub code stays unchanged. Never copy code from unlicensed or
   incompatible projects; implement from manuals and name the source.
7. **Privacy.** The repository is public. Never commit hub IDs, node IDs,
   device names, asset numbers, addresses, network keys, DSKs, log captures
   or references to private repositories. Describe field evidence
   generically.
8. **Git.** Never commit, tag or push autonomously. Branch flow is
   `main` ← `dev` ← feature branches. The persistent `dev` branch MUST be
   protected by the active `protect_dev` ruleset (rule `deletion`, target
   `refs/heads/dev`, no bypass actors). Dependabot update PRs MUST target
   `dev`.
9. **Lint rules.** When adding or changing a lint/CI rule, update this file
   in the same change with the resulting permanent requirement. Code
   scanning MUST use only the CodeQL advanced setup in
   `.github/workflows/codeql.yml` (`python` and `actions`); keep default
   setup disabled. CI MUST run the jobs `lint`, `test`, `groovy` and
   `bundle`; the Groovy version is pinned with its SHA-256 checksum.
10. **Changelog and versions (NFR-MNT-001).** Add user-visible changes
    under *Unreleased* in `CHANGELOG.md`. The single `MAJOR.MINOR.PATCH`
    version lives in `packageManifest.json`; change it only with
    `make version-*`, which refuses an empty Unreleased section and never
    commits or tags.
11. **Releases (NFR-MNT-002).** Dispatch `release.yml` manually from the
    latest `v<version>` tag on `main`. It runs `make check`, publishes both
    bundle ZIPs as release assets and then deploys Pages, which serves
    `packageManifest.json` to HPM. PRs never deploy. Before the first
    published release, only a `dev` push may deploy the development preview:
    the commit hook must build from staged inputs, the workflow must reject
    stale output without cloud-building it, and the preview must omit both
    HPM manifests. Never deploy a preview over a published release.
12. **Documentation.** Write MyST Markdown. `make docs` must build without
    warnings. Keep `README.md` compact with links to the site; details belong
    in `docs/user-guide.md` and `docs/drivers.md`. New pages go into a
    toctree in `docs/index.md`.
13. **Parameter UI planning.** Keep `docs/parameter-ui.md` aligned with each
    product driver's read/write profile. Separate planned named controls,
    raw-only observations, and unresolved or excluded IDs. A proposal never
    expands write access. Keep raw reported values accessible when introducing
    named controls and assess the event cost before adding publications.
