# SPDX-FileCopyrightText: 2026 Oleksiy Antonov
# SPDX-License-Identifier: Apache-2.0
"""Sphinx configuration for the oa Z-Wave documentation site."""

from __future__ import annotations

import json
from pathlib import Path
import sys

__version__ = json.loads(
    (Path(__file__).parent.parent / "packageManifest.json").read_text("utf-8")
)["version"]

sys.path.insert(0, str(Path(__file__).parent / "_ext"))

project = "oa Z-Wave drivers for Hubitat"
author = "Oleksiy Antonov"
copyright = "2026, Oleksiy Antonov"  # noqa: A001
release = __version__
version = __version__

extensions = [
    "myst_parser",
    "sphinxcontrib.mermaid",
    "reqlinks",
]

source_suffix = {".md": "markdown"}
root_doc = "index"
exclude_patterns = ["_build"]

myst_heading_anchors = 3
myst_fence_as_directive = ["mermaid"]

html_theme = "furo"
html_title = f"{project} v{release}"
html_show_sourcelink = False
html_copy_source = False
html_static_path = ["_static"]
html_css_files = ["custom.css"]
# Only release builds should offer installation manifests on the published site.
if tags.has("dev_preview"):  # noqa: F821  # Sphinx injects tags when loading this file.
    html_title = f"{project} — development preview"
    html_extra_path = []
else:
    html_extra_path = ["../packageManifest.json", "../repository.json"]
