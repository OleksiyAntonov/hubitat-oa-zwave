<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Development workflow

Develop on a persistent `dev` branch (or short feature branches merged into
`dev`) and merge `dev` into the protected `main` branch by pull request. CI
and the required pull-request Docs build remain in place.
Follow [Versioning](versioning.md) when the merged commit is ready to publish.

## Local setup

| Tool | Purpose |
| --- | --- |
| [uv](https://docs.astral.sh/uv/) and Python 3.14 | Tooling, tests and documentation |
| Java 21+ and Groovy 6 (CI pins 6.0.1) | Groovy driver and app tests |
| Node.js 24 | Markdown lint (`npx markdownlint-cli2`) and spell check (`npx cspell`, English and German) |

```bash
make setup        # create .venv with locked tools
make check        # every local quality gate
make bundle       # build dist/*.zip
```

Run `make help` for all targets. `make test-groovy` runs the Groovy tests
from the repository root; they use local stubs and never contact a hub.

`make spell` checks every file against the English (`en-GB`, `en`) and
German (`de-DE`) dictionaries configured in `cspell.json`. Add genuine
project terms to its `words` list in lower case; with German enabled, cspell
matches case-sensitively and lower-case entries accept every capitalisation.
In VS Code, install Code Spell Checker and its German extension.
If the editor cannot resolve `@cspell/dict-de-de/cspell-ext.json`, install the
dictionary in the repository root. `make spell` uses a separate `npx`
environment and does not install it for the editor:

```bash
npm install --no-save --package-lock=false --ignore-scripts \
  @cspell/dict-de-de@4.1.5
```

Groovy Lint in VS Code checks files individually. It cannot expand Hubitat's
`#include` directives or see calls from a driver into its included libraries.
Use `make test-groovy` to verify the assembled source before treating those
editor diagnostics as driver errors.

## Publish development documentation

After `make setup`, enable the repository hooks once per clone:

```bash
git config --local core.hooksPath .githooks
```

If the clone already has custom hooks, integrate these hooks instead of
overwriting the existing configuration.

When you commit or create a merge commit locally on `dev`, the hook runs
Sphinx with warnings treated as errors, building from staged documentation
and dependency inputs only. It stages `pages/dev-preview.tar.gz` with the
commit; a failed build stops the commit. No build runs on other branches.
After you push `dev`, GitHub Actions checks and deploys that static archive
without running Sphinx. The [Pages site](https://oleksiyantonov.github.io/hubitat-oa-zwave/)
then shows the latest pushed development preview, not local-only commits.
GitHub still runs the lightweight deployment job; the other CI jobs
and the required Docs check for pull requests are unchanged.

Do not skip the hook on `dev`. GitHub web edits, automated merges and other
updates that bypass it can leave the archive stale. In that case, update
local `dev`, then make and push a local commit with the hook enabled (use
`git commit --allow-empty` if there are no source changes).

The preview contains no HPM manifests. Once a GitHub release is published,
development deployments stop so they cannot overwrite release documentation or
HPM manifests. Only an approved release may publish those manifests.

## Change drivers safely

- Follow the [requirements](requirements/index.md), in particular the
  [safety requirements](requirements/safety.md). Add a Groovy test for each
  changed behaviour, including refusals.
- Keep driver and app names, namespaces and library names stable
  (NFR-CMP-002). A new library is picked up by the build automatically; a new
  source outside `drivers/_diag/` goes into `oa-zwave`.
- Do not copy code from other drivers or vendors unless its license permits it
  and it is recorded in `REUSE.toml` (NFR-LEG-002).
- Test on your own hub by importing `dist/oa-zwave.zip` through **Bundles →
  Import ZIP**. Never commit hub IDs, device names, addresses or captures.

## Set up GitHub

1. Keep `main` as the default branch. Under **Settings → Rules → Rulesets**,
   create an active `protect_main` ruleset targeting only `refs/heads/main`.
   Require a pull request with resolved conversations (no automatic Copilot
   review; request it manually when needed), CodeQL code scanning (high or
   higher security alerts, errors), code
   quality (errors), the status checks below with **Require branches to be up
   to date**, restrict deletion, block force pushes and leave the bypass list
   empty. For solo development, require zero approvals and no Code Owner
   review.
2. Create an active `protect_dev` ruleset targeting only `refs/heads/dev` that
   restricts deletion, with no bypass actors. Automatic head-branch deletion
   would otherwise remove `dev` after a `dev` → `main` merge.
3. Create the `Enforce v*` tag ruleset for `refs/tags/v*` (deletion, update and
   force push blocked).
4. Required status checks: `lint`, `test`, `groovy`, `bundle` and
   `Build documentation`. Select the exact names from a recent run.
5. Code scanning uses the advanced CodeQL setup in
   `.github/workflows/codeql.yml`. Do not also enable the default setup.
6. Under **Settings → General → Pull Requests**, enable **Automatically
   delete head branches** and allow merge commits. Use **Create a merge
   commit** for `dev` → `main` pull requests.
7. Under **Settings → Pages**, set the source to **GitHub Actions**. Under
   **Settings → Environments → github-pages**, choose **Selected branches and
   tags**, allow the **Tag** rule `v*` and the exact **Branch** rule `dev`
   for the preview. Do not allow `main` or a wildcard branch rule.
8. On the repository home page add the topics `hubitat`, `hubitat-package`,
   `hubitat-driver`, `hpm` and `z-wave`.
9. Dependabot version-update pull requests target `dev`; promote them to
   `main` through the normal `dev` → `main` pull request.
10. Under **Settings → Code security**, enable Dependabot alerts and
    Dependabot security updates.

## Work on dev

The commands assume the GitHub remote is named `github`. Create `dev` once
from the public `main`:

```bash
git fetch github
git switch -c dev github/main
git push -u github dev
```

Commit and push changes to `dev`, open a pull request with base `main`, wait
for the required checks and merge with **Create a merge commit**. Then
fast-forward `dev`:

```bash
git switch dev
git fetch github
git merge --ff-only github/main
git push github dev
```

## Verify requirements before release

Run `make check` and review the
[traceability matrix](requirements/traceability.md). `make check` checks
freshness; it does not certify that all behaviour has been verified. Review
the referenced tests and manual checks against each requirement. Record only
anonymised outcomes: no timestamps, device names, node IDs, addresses or raw
captures.

Before tagging, `uv run python scripts/traceability.py --require-verified`
must pass. Change a status only after verification; do not relabel an
unresolved requirement to let CI pass. FR-PKG-004 (bundle import on a real
hub) requires a manual import of the release candidate's bundles.
