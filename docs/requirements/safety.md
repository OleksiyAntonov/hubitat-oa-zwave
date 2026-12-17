<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Safety requirements

| Item | Value |
| --- | --- |
| Document | Safety requirements |
| Product | `oa-zwave` Hubitat Z-Wave drivers, libraries and app |
| Version | 0.1 (draft) |
| Author | Oleksiy Antonov |
| ID prefixes | `SR` |
| Related | [Requirements overview](index.md), [Design](../design.md) |

The drivers control relays, lamps, thermostats and safety sensors. A wrong
configuration write or association change can disable reporting, alarms or
switching. All safety requirements have priority Critical.

| ID | Requirement | Rationale | Prio | Verif. | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| SR-001 | Installation, update, preference saves, logging commands, Refresh, scheduler polls and background processing shall never send Configuration Set, Association Set/Remove or any other configuration write. | Device settings change only by deliberate user action. | Critical | T | Verified | STK-002 |
| SR-002 | Diag Parameter: Set shall be accepted only for parameters on the exact fingerprint's reviewed allowlist, with the documented size and range, and shall otherwise refuse without sending; an accepted write shall be followed by one Get after three seconds that reports a matching, different or timed-out value. | Prevents undocumented writes and makes the result observable. | Critical | T | Verified | STK-002 |
| SR-003 | Diag Association: Add and Remove shall be accepted only for verified root groups and classic node IDs 1-232; removal of node 1 shall be refused unless the exact product opt-in allows it. A change shall not be reported as verified without a separate read-back. | Removing the controller's lifeline stops all reports. | Critical | T | Verified | STK-002 |
| SR-004 | Parameter Read All, Get and Set shall not overlap on a device. | Overlapping requests make read-backs ambiguous. | Critical | T | Verified | STK-002, STK-003 |
| SR-005 | `oa@queryscheduler` shall only invoke the read-only `schedulerPollTracked` command of selected, authorised `oa@` devices and shall never switch devices or write parameters. | The app runs unattended. | Critical | T | Verified | STK-002, STK-004 |
| SR-006 | The diagnostics drivers shall not provide unrestricted parameter writes or association changes; their standard commands shall use the same guards as the product drivers. | No generic bypass of SR-002 and SR-003. | Critical | T | Verified | STK-002 |
| SR-007 | Unknown, missing or out-of-range reports shall leave the attribute unknown or unchanged and shall never be replaced by defaults or inferred values. | Misleading safety states (for example smoke or contact) are worse than unknown. | Critical | T | Verified | STK-001 |

## Traceability

| Requirement | Design element | Verification |
| --- | --- | --- |
| SR-001 | `oa.zwaveDiagnostics`, driver `installed`/`updated`/`refresh` | `tests/drivers/common/zwave_diagnostics_test.groovy`, Groovy driver tests under `tests/drivers/` |
| SR-002 | `oa.zwaveDiagnostics` write guards, per-driver parameter profiles | `tests/drivers/common/zwave_diagnostics_test.groovy`, `tests/drivers/fibaro/oa_fibaro_smart_plug_test.groovy`, `tests/drivers/aeotec/oa_aeotec_smart_switch_test.groovy` |
| SR-003 | `oa.zwaveDiagnostics` association guards | `tests/drivers/common/zwave_diagnostics_test.groovy`, `tests/drivers/devolo/oa_devolo_smart_switch_test.groovy` |
| SR-004 | `oa.zwaveDiagnostics` request tracking | `tests/drivers/common/zwave_diagnostics_test.groovy` |
| SR-005 | `apps/oa_query_scheduler.groovy` | `tests/apps/oa_query_scheduler_test.groovy` |
| SR-006 | `drivers/_diag/oa_zwave_diag.groovy` | `tests/drivers/_diag/oa_zwave_diag_test.groovy` |
| SR-007 | Family libraries and product drivers | Groovy driver tests under `tests/drivers/` |
