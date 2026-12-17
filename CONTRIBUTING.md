<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Contributing

Participation in this project is governed by the
[Code of Conduct](CODE_OF_CONDUCT.md).

## Setup

Requires [uv](https://docs.astral.sh/uv/), Python 3.14.2 or newer, Java 21+
with Groovy 6 for the driver tests and [Node.js](https://nodejs.org/) for
markdownlint and cspell via `npx`.

```bash
make setup        # uv sync --python 3.14
make check        # ruff, markdownlint, cspell, mypy, reuse, pytest, Groovy tests, bundles, docs
make bundle       # dist/oa-zwave.zip and dist/oa-zwave-diagnostics.zip
make docs-serve   # documentation preview at http://127.0.0.1:8000
```

Run `make help` for all targets. Test a change on your own hub by importing
the bundle from `dist/` through **Developer tools → Bundles → Import ZIP**.

## Rules

- **License:** contributions are accepted under Apache-2.0 (inbound =
  outbound). Every new file needs the SPDX header (see existing files);
  Groovy and JSON files are covered by `REUSE.toml`. `make reuse` must pass.
- **Clean room:** never copy code from projects without a license or with an
  incompatible license. Implement device behaviour from manufacturer manuals
  and Z-Wave documentation and name the source.
- **Safety:** read the [safety requirements](docs/requirements/safety.md)
  first. Never add implicit configuration or association writes. Add a Groovy
  test for every changed behaviour, including refusals.
- **Stable identities:** do not rename drivers, apps, libraries or namespaces
  without a migration note in the changelog; Hubitat matches code by name.
- **Traceability:** reference requirement IDs from
  [docs/requirements/](docs/requirements/index.md) in tests where they verify
  a requirement. Add a new requirement to the document of its type, update its
  Traceability section and run `make traceability`; never edit the
  [traceability matrix](docs/requirements/traceability.md) by hand.
- **Privacy:** never commit hub IDs, node IDs, device names, addresses, keys,
  DSKs or log captures.
- **Documentation:** keep the README compact and edit the details in the
  [user guide](docs/user-guide.md) and [drivers](docs/drivers.md) pages. See
  the [development workflow](docs/development.md) for branches and releases.
- **Changelog and versions:** add an entry under *Unreleased* in
  `CHANGELOG.md` for each change; bump only with the `make version-*` targets
  (see [docs/versioning.md](docs/versioning.md)).

## Commit messages

Use short imperative subjects, for example `Add Fibaro Wall Plug LED read`.
