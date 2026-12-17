<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Security requirements

| Item | Value |
| --- | --- |
| Document | Security requirements |
| Product | `oa-zwave` Hubitat Z-Wave drivers, libraries and app |
| Version | 0.1 (draft) |
| Author | Oleksiy Antonov |
| ID prefixes | `NFR-SEC` |
| Related | [Requirements overview](index.md), [Security policy](https://github.com/OleksiyAntonov/hubitat-oa-zwave/blob/main/SECURITY.md) |

| ID | Requirement | Rationale | Prio | Verif. | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| NFR-SEC-001 | The drivers and the app shall communicate only through the hub's Z-Wave stack and, for the log capture, the hub's local log socket; they shall not contact cloud services or other network hosts. | Local-only operation, no data leaves the hub. | High | T | Verified | STK-001, STK-003 |
| NFR-SEC-002 | Secure command classes shall be sent through the hub's S0/S2 encapsulation as negotiated; drivers shall not downgrade or bypass security. | Preserves the negotiated Z-Wave security class. | High | I | Verified | STK-002 |
| NFR-SEC-003 | The repository shall not contain credentials, network keys, home IDs, pairing codes, DSKs or capture files. | Public repository. | High | I | Verified | STK-006 |
| NFR-SEC-004 | Release workflows shall use pinned action versions, least-privilege permissions and the protected `github-pages` environment, and CodeQL shall analyse the workflows and Python tooling. | Supply-chain protection of the published bundles. | High | I | Verified | STK-006 |

## Traceability

| Requirement | Design element | Verification |
| --- | --- | --- |
| NFR-SEC-001 | `drivers/_diag/zwave_log_capture.groovy` | `tests/drivers/_diag/zwave_log_capture_test.groovy`; inspection: no `httpGet`/`httpPost`/`asynchttp` in `apps/` and `drivers/` |
| NFR-SEC-002 | `zwaveSecureEncap` in libraries and drivers | Inspection of `drivers/` |
| NFR-SEC-003 | `.gitignore`, `SECURITY.md` | Inspection before each release |
| NFR-SEC-004 | `.github/workflows/*.yml`, `.github/dependabot.yml` | Inspection; CodeQL workflow |
