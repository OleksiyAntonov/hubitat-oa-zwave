---
applyTo: "tests/**"
---
<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Test rules

- Groovy tests load the real driver or app source with plain Groovy and stub
  the hub API; they never contact a hub or device.
- Put Groovy tests in the folder under `tests/` that mirrors the source folder
  and end their names with `_test.groovy`. `make test-groovy` runs every such
  file except the shared
  version-diagnostics contract, which the driver tests invoke.
- Cover refusals as well as success: blocked writes, unknown values,
  timeouts and missing replies.
- List each test that verifies a requirement in the Traceability section of
  that requirement's document, then run `make traceability`.
- pytest tests in `tests/scripts/` use temporary mini repositories; they must
  not depend on network access or modify the working tree.
- Use invented identifiers only; never real node IDs, device names or keys.
