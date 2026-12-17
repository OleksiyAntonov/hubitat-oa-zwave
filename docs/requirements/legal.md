<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Legal and licensing requirements

| Item | Value |
| --- | --- |
| Document | Compliance requirements |
| Product | `oa-zwave` Hubitat Z-Wave drivers, libraries and app |
| Version | 0.1 (draft) |
| Author | Oleksiy Antonov |
| ID prefixes | `NFR-LEG` |
| Related | [Requirements overview](index.md), [Design](../design.md) |

| ID | Requirement | Rationale | Prio | Verif. | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| NFR-LEG-001 | All files shall be licensed Apache-2.0 with SPDX information naming Oleksiy Antonov (REUSE compliant); Groovy sources and JSON manifests are annotated in `REUSE.toml` so that the hub code stays unchanged. | Clear license for every file. | High | T | Verified | STK-007 |
| NFR-LEG-002 | No code shall be copied from unlicensed or incompatibly licensed projects; device behaviour is implemented from manufacturer manuals and Z-Wave Alliance or Z-Wave Europe documentation, recorded as sources. | No third-party claims. | High | I | Verified | STK-007 |
| NFR-LEG-003 | Documentation shall state non-affiliation with Hubitat and the device makers and the "AS IS" warranty disclaimer of Apache-2.0. | Trademark and liability clarity. | High | I | Verified | STK-007 |

## Traceability

| Requirement | Design element | Verification |
| --- | --- | --- |
| NFR-LEG-001 | `LICENSE`, `NOTICE`, `REUSE.toml` | `reuse lint` |
| NFR-LEG-002 | `.github/instructions/drivers.instructions.md` source rules | Inspection |
| NFR-LEG-003 | `NOTICE`, `README.md`, `docs/index.md` | Inspection |
