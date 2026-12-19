<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Versioning

This page defines how the package is versioned and released (NFR-MNT-001).

## Version location

The package has one version for all bundles, drivers, libraries and the app:
`version` in `packageManifest.json`. It uses
[Semantic Versioning](https://semver.org/) in the form `MAJOR.MINOR.PATCH`
without pre-release suffixes. Tags are named `vX.Y.Z`.

The repository starts at `0.0.0`, which is never released. The first release
is created with `make version-minor` and becomes `0.1.0`.

A bump updates, in one step:

| Field | Value |
| --- | --- |
| `version` | New version |
| `dateReleased` | Local date of the bump |
| `bundles[].location` | `https://github.com/OleksiyAntonov/hubitat-oa-zwave/releases/download/vX.Y.Z/<bundle>.zip` |
| `CHANGELOG.md` | *Unreleased* entries become `## [X.Y.Z] - YYYY-MM-DD` |

## Which part to bump

| Part | Change |
| --- | --- |
| MAJOR | Breaking change: renamed or removed driver, app or library, changed namespace, removed attribute or command |
| MINOR | New driver, product, command, attribute or preference |
| PATCH | Bug fix, documentation or tooling change |

While the package is below `1.0.0`, breaking changes bump MINOR instead of
MAJOR. Renames require a migration note in the changelog (NFR-CMP-002): Hubitat
matches code and devices by name and namespace, so a renamed driver is a new
driver for the hub.

## Changelog flow

Every change adds an entry to the *Unreleased* section of `CHANGELOG.md`.
Released sections are listed newest first; the newest one must equal the
manifest version. A bump refuses to run when the *Unreleased* section is empty
or the repository is inconsistent.

## Make targets

| Target | Effect |
| --- | --- |
| `make version-show` | Print the package name, version and release date |
| `make version-check` | Fail on an invalid version or date, a bundle location of another version or a stale changelog |
| `make version-major`, `-minor`, `-patch` | Bump the version and release the changelog |
| `make version-bump PART=major\|minor\|patch` | Parameterised form of the bump targets |

The targets only edit files. Review the diff, run `make check`, then commit and
tag yourself; they never commit, tag or push.

## Releases and tags

The [development workflow](development.md) describes branch protection and
the GitHub Pages setup.

1. On `dev`, run `make version-minor` (or the appropriate part),
   `make traceability`, `make check` and
   `uv run python scripts/traceability.py --require-verified`. Merge the
   release candidate into `main` by pull request and wait for the checks.
2. Tag the checked `main` commit. The following assumes your GitHub remote is
   named `github`:

   ```bash
   git fetch github
   git tag -a vX.Y.Z -m "oa Z-Wave X.Y.Z" github/main
   git push github vX.Y.Z
   ```

3. In **Actions → Release → Run workflow**, select **Tags → vX.Y.Z** and start
   it. Pushing a tag does not publish anything. The workflow requires the
   latest `vX.Y.Z` tag, on `main`, matching the manifest version. It checks
   verification and builds both bundles and the site from that commit.
   Publishing then waits for maintainer approval in the `release` environment
   (*Review deployments → Approve and deploy*); it has the maintainer as
   required reviewer, allows only tags `v*`, and does not let administrators
   bypass it. After approval it attaches
   `oa-zwave.zip` and `oa-zwave-diagnostics.zip` to the GitHub release, then
   deploys the site with `packageManifest.json` and `repository.json` to
   GitHub Pages.
4. Confirm the release assets, the site title `vX.Y.Z` and that
   `https://oleksiyantonov.github.io/hubitat-oa-zwave/packageManifest.json`
   shows the new version. HPM offers the update from then on. If the release
   succeeded but Pages failed, fix the setting and re-run the failed job; do
   not move the tag.
