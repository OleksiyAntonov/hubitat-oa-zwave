# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
.DEFAULT_GOAL := help
UV ?= uv
PY ?= 3.14
# Pinned Groovy for test-groovy; downloaded into build/ when groovy is not on
# PATH (CI runners). Java 21 is preferred where the runner provides it.
GROOVY_VERSION := 6.0.1
GROOVY_SHA256 := aa04f3eded7761171c2d4260d352bd72ce742b2b6aa3284e5d531e5355ede881
GROOVY_DIR := build/groovy-$(GROOVY_VERSION)
GROOVY ?= $(if $(shell command -v groovy),groovy,$(GROOVY_DIR)/bin/groovy)
GROOVY_JAVA_HOME := $(or $(JAVA_HOME_21_X64),$(JAVA_HOME))
# Same rule engine as the VS Code markdownlint extension.
MARKDOWNLINT ?= npx --yes markdownlint-cli2@0.24.2
# English and German dictionaries; the German one is imported by cspell.json.
CSPELL ?= npx --yes -p cspell@10.7.0 -p @cspell/dict-de-de@4.1.5 cspell
CI_GROUPS ?= --all-groups
# The version-diagnostics test is a shared contract run by the driver tests.
GROOVY_TESTS := $(shell find tests -name '*_test.groovy' ! -name zwave_version_diagnostics_test.groovy | sort)

.PHONY: help setup ci-deps lint markdownlint spell format typecheck reuse test test-groovy \
	traceability traceability-check audit build docs docs-serve check clean \
	version-show version-check version-bump version-major version-minor version-patch

help: ## Show available targets
	@grep -E '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "%-21s %s\n", $$1, $$2}'

setup: ## Create the virtual environment with locked development dependencies
	$(UV) sync --python $(PY)

ci-deps: ## CI: install locked dependencies; run tools with UV_NO_SYNC=1
	$(UV) venv --python $(PY)
	set -e; req=$$(mktemp); \
	trap 'rm -f "$$req"' EXIT; \
	$(UV) export --quiet --locked --no-emit-project $(CI_GROUPS) -o "$$req"; \
	$(UV) pip install --require-hashes -r "$$req"

lint: ## Run ruff lint and format checks
	$(UV) run ruff check .
	$(UV) run ruff format --check .

markdownlint: ## Lint all Markdown files (needs Node.js)
	$(MARKDOWNLINT)

spell: ## Spell-check all files in English and German (needs Node.js)
	$(CSPELL) --no-progress --dot "**"

format: ## Apply ruff fixes and formatting
	$(UV) run ruff check --fix .
	$(UV) run ruff format .

typecheck: ## Run strict mypy
	$(UV) run mypy

reuse: ## Check SPDX license headers (REUSE)
	$(UV) run reuse lint

test: ## Run the Python tool tests with coverage
	$(UV) run pytest --cov --cov-report=term

test-groovy: $(filter $(GROOVY_DIR)/%,$(GROOVY)) ## Run the Groovy driver and app tests (needs Java 17+)
	@set -e; for t in $(GROOVY_TESTS); do echo "== $$t"; \
		JAVA_HOME="$(GROOVY_JAVA_HOME)" $(GROOVY) "$$t"; done

$(GROOVY_DIR)/bin/groovy:
	@set -e; zip="apache-groovy-binary-$(GROOVY_VERSION).zip"; mkdir -p build; \
	curl -fsSLo "build/$$zip" "https://archive.apache.org/dist/groovy/$(GROOVY_VERSION)/distribution/$$zip"; \
	echo "$(GROOVY_SHA256)  build/$$zip" | shasum -a 256 -c -; \
	unzip -q -o "build/$$zip" -d build; rm "build/$$zip"; touch "$@"

traceability: ## Regenerate the system and component traceability matrices
	$(UV) run belaypin trace
	$(UV) run python scripts/traceability.py

traceability-check: ## Fail if either traceability matrix is stale or inconsistent
	$(UV) run belaypin trace --check
	$(UV) run python scripts/traceability.py --check

audit: ## Check the GitHub repository settings (read-only, needs gh)
	$(UV) run belaypin audit

version-show: ## Show the package version
	$(UV) run belaypin version show

version-check: ## Fail on an invalid version, a stale changelog, bundle location or release date
	$(UV) run belaypin version check
	$(UV) run python scripts/manifest.py check

version-bump: ## Bump the package version: PART=major|minor|patch
	@test -n "$(PART)" || { echo "usage: make version-bump PART=major|minor|patch"; exit 2; }
	$(UV) run python scripts/manifest.py check
	$(UV) run belaypin version bump $(PART)
	$(UV) run python scripts/manifest.py sync

version-major: ## Bump the MAJOR version (breaking change)
	@$(MAKE) --no-print-directory version-bump PART=major

version-minor: ## Bump the MINOR version (new feature)
	@$(MAKE) --no-print-directory version-bump PART=minor

version-patch: ## Bump the PATCH version (bug fix)
	@$(MAKE) --no-print-directory version-bump PART=patch

build: ## Build the Hubitat bundles into dist/
	$(UV) run python scripts/build_bundle.py --output dist

docs: ## Build the documentation site (warnings are errors)
	$(UV) run sphinx-build -W --keep-going -b html docs docs/_build/html

docs-serve: ## Serve the documentation with live reload on http://127.0.0.1:8000
	$(UV) run sphinx-autobuild docs docs/_build/html

check: lint markdownlint spell typecheck reuse test test-groovy traceability-check version-check build docs ## Run every local quality gate

clean: ## Remove build and cache artifacts
	rm -rf dist build .mypy_cache .ruff_cache .pytest_cache .coverage htmlcov docs/_build
