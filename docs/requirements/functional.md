<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Functional requirements

| Item | Value |
| --- | --- |
| Document | Functional requirements |
| Product | `oa-zwave` Hubitat Z-Wave drivers, libraries and app |
| Version | 0.1 (draft) |
| Author | Oleksiy Antonov |
| ID prefixes | `FR-LIB`, `FR-DRV`, `FR-APP`, `FR-PKG` |
| Related | [Requirements overview](index.md), [Design](../design.md), [Drivers](../drivers.md) |

Product-specific rules (fingerprints, parameter allowlists, verified
association groups, measurement decoding) are maintained in
`.github/instructions/drivers.instructions.md` and refine these
requirements per driver.

## Libraries

| ID | Requirement | Rationale | Prio | Verif. | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| FR-LIB-001 | Shared code shall be provided as Hubitat libraries in namespace `oa`; a library shall not include another library, and every `#include` of a driver shall resolve to a library of the package. | Hubitat resolves includes at save time; flat libraries can be installed in any order before drivers. | High | T | Verified | STK-005 |
| FR-LIB-002 | `oa.zwaveDiagnostics` shall implement the common diagnostic commands, the parameter and association guards and the bounded manual request tracking used by every driver. | One implementation of the safety-relevant guards. | High | T | Verified | STK-002, STK-003 |
| FR-LIB-003 | `oa.zwaveVersionDiagnostics` and `oa.zwaveWakeUpDiagnostics` shall request Version and Wake-Up information only on an explicit manual command and report missing responses as unknown. | On-demand investigation without background traffic. | Medium | T | Verified | STK-003 |
| FR-LIB-004 | The family libraries (`zwaveSensorCommon`, `zwaveContactCommon`, `zwaveButtonCommon`, `zwaveLightingCommon`, `zwavePowerCommon`, `aeotecMotionCommon`, `qubinoRelayCommon`, `shellyPowerCommon`) shall validate the exact device identity, decode only documented reports within model-scoped units and bounds, and leave undocumented or out-of-range values unknown. | Accurate state without guesses. | High | T | Verified | STK-001 |
| FR-LIB-005 | When Hubitat rejects a driver-initiated Z-Wave send with `IllegalStateException` (for example "Z-Wave is unavailable" while its Z-Wave stack restarts), `oa.zwaveDiagnostics` shall end the pending request as `Not sent` without a timeout, leave node health and its timeout counter unchanged, keep polling due times and send no retry. | A command that never reached the radio is not evidence of an unresponsive node. | High | T | Implemented | STK-001, STK-004 |

For FR-LIB-004, the MultiSensor 6 shall treat root `wakeUpInterval` value
updates from Wake Up Interval Report as metadata, not sensor state or motion
recovery evidence. It shall flag malformed updates without sending commands.

For FR-LIB-004, the MultiSensor 7 shall publish root Power Management
"Mains status" events 2/3 as attribute `mainsStatus` (`disconnected`,
`reconnected`) without changing `powerSource`, because the manual does not
document these notifications. Other Power Management events stay invalid.

For FR-LIB-003, every driver shall accept unsolicited Version reports that
Z-Wave JS requests during an interview or after a firmware update: Command
Class and Capabilities Reports are interview metadata and are not published;
root Z-Wave Software Reports are logged and kept in driver state. Malformed
reports are flagged invalid, never unsupported, and send no commands.

## Drivers

| ID | Requirement | Rationale | Prio | Verif. | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| FR-DRV-001 | Every `oa@` driver shall select its behaviour by the exact verified manufacturer/product-type/product-ID fingerprint and shall fail explicitly for unknown or unverified fingerprints instead of reusing another revision's profile. | Parameters and reports differ between revisions. | High | T | Verified | STK-001, STK-002 |
| FR-DRV-002 | Every `oa@` driver shall offer the common diagnostic command surface (Diag Logging Start/Stop, Diag System: Get Version, Diag Counters: Reset Unsupported, Diag Parameter Read All/Get/Set, Diag Association Count/Read/Add/Remove); unsupported or unverified operations shall stay visible and refuse without sending a command. | Consistent investigation on every device. | Medium | T | Verified | STK-003 |
| FR-DRV-003 | Diag Parameter: Read All shall send only Configuration Get requests for the fingerprint's documented parameter list, spaced one second apart, report `parametersReadStatus` as pending, complete or incomplete and name missing parameters after the queued requests plus 30 s, without automatic retries or default values. | Bounded, honest read-back. | High | T | Verified | STK-001, STK-003 |
| FR-DRV-004 | Drivers shall publish reported raw parameter values as `parameter<N>` attributes and `parameterValues`, without inferring meanings, signedness, defaults or sizes. | Read-backs are observations, not interpretations. | Medium | T | Verified | STK-001 |
| FR-DRV-005 | Drivers that support the scheduler shall implement `schedulerPollTracked(leaseSeconds, pollId)` and report the lifecycle of that poll in `refreshStatus` events carrying `data.schedulerPollId`, delivered with `isStateChange: true`. | Correlation of scheduler leases with driver work. | High | T | Verified | STK-004 |
| FR-DRV-006 | The diagnostics bundle shall provide `oa@zwave-diagnostic` and `Z-Wave Log Capture` in namespace `local.diagnostics`; the log capture shall connect only to the hub's local `ws://127.0.0.1:8080/zwaveLogsocket`. | Investigation of devices without a product driver; existing code records keep their namespace. | Medium | T | Verified | STK-003 |
| FR-DRV-007 | The Aeotec ZWA021 driver shall create one standalone `Generic Component Switch` child on install/update; On requests `full power`, Off requests `heat`, and the child's switch state changes only after a supported Thermostat Mode report confirms the mode. Child commands shall validate the child and thermostat identity and use the driver's guarded Set/Get path. | Expose Full Power to automation platforms that cannot represent this device-specific thermostat mode. | Medium | T, D | Implemented | STK-001 |

## App

| ID | Requirement | Rationale | Prio | Verif. | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| FR-APP-001 | `oa@queryscheduler` (single instance, single-threaded) shall queue the selected authorised `oa@` devices in one FIFO in selection order, without duplicating an active or queued device, using the common check interval (10-86400 s, default 30 s), gap after a real query (0-600 s, default 5 s) and minimum watchdog (5-600 s, default 5 s). | One mesh-wide query at a time. | High | T | Verified | STK-004 |
| FR-APP-002 | A slot shall be released only by a matching final status or the watchdog; the gap shall follow completed, timed-out, interrupted or unknown dispatches, while `Skipped:` and `Blocked:` results shall continue immediately. Stale callbacks and manual Refresh events shall be ignored. | No overlapping queries and no early retry. | High | T | Verified | STK-004 |

## Packaging

| ID | Requirement | Rationale | Prio | Verif. | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| FR-PKG-001 | The build shall create the Hubitat bundles `oa-zwave` (all libraries, `oa@` drivers and the app) and `oa-zwave-diagnostics` (diagnostics drivers and the libraries they include), each with identical `install.txt` and `update.txt` that list the namespace, the bundle name and libraries before drivers before apps. | Official Hubitat import format; libraries must exist before dependent code. | High | T | Verified | STK-005 |
| FR-PKG-002 | The build shall fail on an unresolved include, a duplicate definition or archive name, an unused library or a source in no bundle, and shall produce byte-identical archives for identical sources. | Complete and reproducible bundles. | High | T | Verified | STK-005, STK-006 |
| FR-PKG-003 | `packageManifest.json` shall install the bundles through Hubitat Package Manager; every bundle `location` shall be the GitHub release asset of the manifest version, and the manifest shall be published with the documentation at `https://oleksiyantonov.github.io/hubitat-oa-zwave/packageManifest.json`. | HPM install and update from one URL. | High | T | Verified | STK-005 |
| FR-PKG-004 | A generated bundle shall import into a Hubitat hub through *Bundles → Import ZIP* and through HPM, creating or updating all its libraries, drivers and apps. | The archive format is not documented by Hubitat. | High | D | Implemented | STK-005 |

## Traceability

| Requirement | Design element | Verification |
| --- | --- | --- |
| FR-LIB-001 | `drivers/**` libraries, `scripts/build_bundle.py` include resolution | `tests/scripts/test_build_bundle.py::test_repository_bundles`, `tests/scripts/test_build_bundle.py::test_unknown_include_fails` |
| FR-LIB-002 | `drivers/common/oa_zwave_diagnostics.groovy` | `tests/drivers/common/zwave_diagnostics_test.groovy` |
| FR-LIB-003 | `drivers/common/oa_zwave_version_diagnostics.groovy`, `drivers/common/oa_zwave_wake_up_diagnostics.groovy` | `tests/drivers/common/zwave_version_diagnostics_test.groovy` (shared contract used by the driver tests), `tests/drivers/abus/oa_abus_smoke_test.groovy` |
| FR-LIB-004 | `drivers/common/*_common.groovy`, `drivers/aeotec/oa_aeotec_motion_common.groovy`, `drivers/qubino/oa_qubino_relay_common.groovy`, `drivers/shelly/oa_shelly_power_common.groovy` | Groovy driver tests under `tests/drivers/`, including `tests/drivers/aeotec/oa_aeotec_multisensor_test.groovy` for Wake Up metadata |
| FR-LIB-005 | `diagnosticSendZwave` in `drivers/common/oa_zwave_diagnostics.groovy`, all driver-initiated sends | `tests/drivers/mcohome/oa_mcohome_co2_observer_test.groovy` |
| FR-DRV-001 | Product drivers under `drivers/` | Groovy driver tests under `tests/drivers/` |
| FR-DRV-002 | `oa.zwaveDiagnostics` command surface | `tests/drivers/common/zwave_diagnostics_test.groovy` |
| FR-DRV-003 | `oa.zwaveDiagnostics` Read All | `tests/drivers/common/zwave_diagnostics_test.groovy`, `tests/drivers/fibaro/oa_fibaro_smart_plug_test.groovy` |
| FR-DRV-004 | `oa.zwaveDiagnostics` parameter attributes | `tests/drivers/common/zwave_diagnostics_test.groovy` |
| FR-DRV-005 | `schedulerPollTracked` in the scheduler-capable drivers | `tests/drivers/mcohome/oa_mcohome_co2_observer_test.groovy`, `tests/drivers/devolo/oa_devolo_smart_switch_test.groovy`, `tests/drivers/qubino/oa_qubino_relay_test.groovy`, `tests/drivers/steinel/oa_steinel_l810_test.groovy` |
| FR-DRV-006 | `drivers/_diag/` | `tests/drivers/_diag/oa_zwave_diag_test.groovy`, `tests/drivers/_diag/zwave_log_capture_test.groovy` |
| FR-DRV-007 | `drivers/aeotec/oa_aeotec_radiator_thermostat.groovy` Full Power child switch | `tests/drivers/aeotec/oa_aeotec_radiator_thermostat_test.groovy`; real hub child creation and mode confirmation through Maker API pending |
| FR-APP-001 | `apps/oa_query_scheduler.groovy` | `tests/apps/oa_query_scheduler_test.groovy` |
| FR-APP-002 | `apps/oa_query_scheduler.groovy` watchdog and gap | `tests/apps/oa_query_scheduler_test.groovy` |
| FR-PKG-001 | `scripts/build_bundle.py`, `make build` | `tests/scripts/test_build_bundle.py::test_repository_bundles` |
| FR-PKG-002 | `scripts/build_bundle.py` validation | `tests/scripts/test_build_bundle.py::test_build_is_deterministic`, `tests/scripts/test_build_bundle.py::test_duplicate_definition_fails`, `tests/scripts/test_build_bundle.py::test_unused_library_fails` |
| FR-PKG-003 | `packageManifest.json`, `docs/conf.py` `html_extra_path`, `scripts/manifest.py` | `tests/scripts/test_manifest.py::test_sync_after_bump_updates_bundle_locations`, `tests/scripts/test_manifest.py::test_check_rejects_wrong_location` |
| FR-PKG-004 | Release assets of `.github/workflows/release.yml` | Manual import on the maintainer's hub before the requirement is marked Verified |
