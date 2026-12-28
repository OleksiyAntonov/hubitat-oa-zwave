<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Component evidence

Record only the case the evidence actually proves. A Groovy fixture verifies
the listed code path, not hardware behavior. An open case names the remaining
evidence; promote it as soon as routine testing or observations satisfy it.
For field evidence record the model or revision, expected and observed
behavior and the observation window if it matters. Keep household identifiers,
private links and raw captures out of this public repository.

| Component | Requirement | Verified or pending scope | Status | Evidence |
| --- | --- | --- | --- | --- |
| drivers/_diag/oa_zwave_diag.groovy | FR-DRV-006 | Diagnostic command surface and parsed reports in the stub hub | Verified | `tests/drivers/_diag/oa_zwave_diag_test.groovy` |
| drivers/_diag/zwave_log_capture.groovy | FR-DRV-006, NFR-SEC-001 | Loopback socket and bounded capture lifecycle | Verified | `tests/drivers/_diag/zwave_log_capture_test.groovy` |
| drivers/abus/oa_abus_bulb.groovy | FR-LIB-004 | Scoped bulb color and level handling | Verified | `tests/drivers/common/oa_zwave_lighting_test.groovy` |
| drivers/abus/oa_abus_smoke.groovy | FR-LIB-004, SR-007 | Smoke versus test and maintenance notifications | Verified | `tests/drivers/abus/oa_abus_smoke_test.groovy` |
| drivers/aeotec/oa_aeotec_bulb.groovy | FR-LIB-004 | Scoped bulb color and level handling | Verified | `tests/drivers/common/oa_zwave_lighting_test.groovy` |
| drivers/aeotec/oa_aeotec_door_window_6.groovy | FR-LIB-004 | Contact reports, battery and guarded configuration | Verified | `tests/drivers/aeotec/oa_aeotec_door_window_6_test.groovy` |
| drivers/aeotec/oa_aeotec_door_window_7.groovy | FR-DRV-001, FR-LIB-004 | Contact decoding and opt-in write guards | Verified | `tests/drivers/aeotec/oa_aeotec_door_window_7_test.groovy` |
| drivers/aeotec/oa_aeotec_door_window_7.groovy | FR-DRV-001 | Installed-firmware applicability of the parameter definitions | Open | Resolve firmware and source scope before treating writes as generally applicable. |
| drivers/aeotec/oa_aeotec_door_window_7_pro.groovy | FR-DRV-001, FR-LIB-004 | Pro contact decoding and gated profile | Verified | `tests/drivers/aeotec/oa_aeotec_door_window_7_test.groovy` |
| drivers/aeotec/oa_aeotec_motion_common.groovy | FR-LIB-004 | Shared motion and environmental reports; valid MultiSensor 6 Wake Up interval metadata has no sensor or recovery side effects | Verified | `tests/drivers/aeotec/oa_aeotec_multisensor_test.groovy` |
| drivers/aeotec/oa_aeotec_multisensor_6.groovy | FR-DRV-003, FR-LIB-004 | Motion and sensor paths, including exclusion of reset triggers from reads | Verified | `tests/drivers/aeotec/oa_aeotec_multisensor_test.groovy` |
| drivers/aeotec/oa_aeotec_multisensor_7.groovy | FR-LIB-004 | Motion and sensor paths on the generation 7 profile | Verified | `tests/drivers/aeotec/oa_aeotec_multisensor_test.groovy` |
| drivers/aeotec/oa_aeotec_radiator_thermostat.groovy | FR-DRV-007 | Child identity, mode commands and report-driven switch state in the stub hub | Verified | `tests/drivers/aeotec/oa_aeotec_radiator_thermostat_test.groovy` |
| drivers/aeotec/oa_aeotec_radiator_thermostat.groovy | FR-DRV-007 | Child creation, switch export and mode confirmation through Maker API and Home Assistant | Implemented | Await a real integration observation; the stub cannot verify export. |
| drivers/aeotec/oa_aeotec_radiator_thermostat.groovy | SR-007 | ZWA021 silence watchdog marked the device offline and a later report restored online | Verified | Read-only Hubitat observations on the deployed watchdog build showed offline after 69 h of silence, with a 24 h limit, and online again with a received-frame recovery reason. The exact threshold timing and recovery RF traffic were not observed. |
| drivers/aeotec/oa_aeotec_radiator_thermostat.groovy | FR-LIB-004 | Interpretation of the unexpected physical valve report | Open | Need the decoded value and report context; do not expand accepted values by inference. |
| drivers/aeotec/oa_aeotec_range_extender_6.groovy | FR-DRV-001, FR-DRV-003 | Guarded configuration reads and writes | Verified | `tests/drivers/aeotec/oa_aeotec_range_extender_6_test.groovy` |
| drivers/aeotec/oa_aeotec_smart_switch.groovy | FR-DRV-001, FR-LIB-004 | Meter/switch decoding and repeater-only refusal | Verified | `tests/drivers/aeotec/oa_aeotec_smart_switch_test.groovy` |
| drivers/aeotec/oa_aeotec_wallmote_quad.groovy | FR-LIB-004 | WallMote scene and button handling | Verified | `tests/drivers/aeotec/oa_aeotec_wallmote_quad_test.groovy` |
| drivers/common/oa_zwave_button_common.groovy | FR-LIB-004 | Scene decoding and duplicate handling in the WallMote and devolo cases | Verified | `tests/drivers/aeotec/oa_aeotec_wallmote_quad_test.groovy`, `tests/drivers/devolo/oa_devolo_scene_switch_test.groovy` |
| drivers/common/oa_zwave_contact_common.groovy | FR-LIB-004 | Scoped contact and tamper handling | Verified | `tests/drivers/aeotec/oa_aeotec_door_window_7_test.groovy`, `tests/drivers/fibaro/oa_fibaro_door_window_test.groovy` |
| drivers/common/oa_zwave_diagnostics.groovy | FR-LIB-002, NFR-PRF-001 | Passive tracking, bounded logging and request timeouts, service-event throttling | Verified | `tests/drivers/common/zwave_diagnostics_test.groovy` |
| drivers/common/oa_zwave_lighting_common.groovy | FR-LIB-004 | Report decoding and explicit bulb commands across both profiles | Verified | `tests/drivers/common/oa_zwave_lighting_test.groovy` |
| drivers/common/oa_zwave_power_common.groovy | FR-LIB-004 | Meter decoding and refresh using smart switch drivers | Verified | `tests/drivers/aeotec/oa_aeotec_smart_switch_test.groovy`, `tests/drivers/devolo/oa_devolo_smart_switch_test.groovy` |
| drivers/common/oa_zwave_sensor_common.groovy | FR-DRV-003, FR-LIB-004 | Scoped JSON transport and sensor report handling | Verified | `tests/drivers/aeotec/oa_aeotec_multisensor_test.groovy`, `tests/drivers/aeotec/oa_aeotec_radiator_thermostat_test.groovy` |
| drivers/common/oa_zwave_version_diagnostics.groovy | FR-LIB-003 | JSON responses and delayed updates for pending version reads | Verified | `tests/drivers/common/zwave_version_diagnostics_test.groovy`, invoked by product tests |
| drivers/common/oa_zwave_wake_up_diagnostics.groovy | FR-LIB-003 | Explicit reads and guarded interval handling | Verified | `tests/drivers/abus/oa_abus_smoke_test.groovy`, `tests/drivers/fibaro/oa_fibaro_door_window_test.groovy` |
| drivers/devolo/oa_devolo_scene_switch.groovy | FR-LIB-004 | Scene pair mapping and button events in the fixture | Verified | `tests/drivers/devolo/oa_devolo_scene_switch_test.groovy` |
| drivers/devolo/oa_devolo_scene_switch.groovy | FR-LIB-004 | Physical hold/release coverage beyond the first button | Open | Capture the remaining button reports during ordinary use before counting them as field-verified. |
| drivers/devolo/oa_devolo_smart_switch.groovy | FR-DRV-005, FR-LIB-004 | Meter reports, guarded actions and tracked polling | Verified | `tests/drivers/devolo/oa_devolo_smart_switch_test.groovy` |
| drivers/fibaro/oa_fibaro_door_window.groovy | FR-DRV-001, FR-LIB-004 | Scoped contact events and refusal of configuration writes | Verified | `tests/drivers/fibaro/oa_fibaro_door_window_test.groovy` |
| drivers/fibaro/oa_fibaro_smart_plug.groovy | FR-DRV-001, FR-DRV-003 | Revision gates and guarded manual configuration | Verified | `tests/drivers/fibaro/oa_fibaro_smart_plug_test.groovy` |
| drivers/mcohome/oa_mcohome_a8_9.groovy | FR-LIB-004, NFR-PRF-001 | Sensor parsing, motion hold and throttled diagnostic events | Verified | `tests/drivers/mcohome/oa_mcohome_a8_9_test.groovy` |
| drivers/mcohome/oa_mcohome_a8_9.groovy | FR-DRV-001 | User-facing meaning of EU configuration parameters | Open | Do not transfer the Korean parameter schema to the EU revision. |
| drivers/mcohome/oa_mcohome_co2_observer.groovy | FR-DRV-005, FR-LIB-004 | CO2 decoding, tracked reads and explicit read-only probe | Verified | `tests/drivers/mcohome/oa_mcohome_co2_observer_test.groovy` |
| drivers/qubino/oa_qubino_flush_1_relay.groovy | FR-DRV-001, FR-DRV-003, FR-LIB-004 | Root relay, power freshness, I2/I3 inputs, endpoint-4 temperature and guarded configuration in the fixture | Verified | `tests/drivers/qubino/oa_qubino_flush_1_relay_test.groovy` |
| drivers/qubino/oa_qubino_flush_1_relay.groovy | FR-DRV-001 | Installed-unit fingerprint `0159/0002/0052` | Verified | Read-only hub node details of one unit: hardware 1, firmware 6.10, protocol 4.38, non-secure inclusion. |
| drivers/qubino/oa_qubino_flush_1_relay.groovy | FR-DRV-001 | Reports through the driver on a real unit, and endpoint numbering with I2 or I3 disabled | Open | The observed unit was included without Multi Channel endpoints; observe driver reports and a unit included with inputs enabled. |
| drivers/qubino/oa_qubino_flush_2_relays.groovy | FR-DRV-005, FR-LIB-004 | Component routing, meter totals and tracked polling | Verified | `tests/drivers/qubino/oa_qubino_relay_test.groovy` |
| drivers/qubino/oa_qubino_relay_common.groovy | FR-LIB-004 | Root/endpoint isolation and meter handling across the three profiles | Verified | `tests/drivers/qubino/oa_qubino_relay_test.groovy`, `tests/drivers/qubino/oa_qubino_flush_1_relay_test.groovy` |
| drivers/qubino/oa_qubino_smart_plug.groovy | FR-DRV-001, FR-LIB-004 | Exact-model configuration and metering in the fixture | Verified | `tests/drivers/qubino/oa_qubino_relay_test.groovy` |
| drivers/shelly/oa_shelly_power_common.groovy | FR-LIB-004 | Shared meter transport and guarded configuration | Verified | `tests/drivers/shelly/oa_shelly_power_drivers_test.groovy` |
| drivers/shelly/oa_shelly_power_meter.groovy | FR-DRV-001, FR-LIB-004 | Meter-only behavior and exact-model configuration | Verified | `tests/drivers/shelly/oa_shelly_power_drivers_test.groovy` |
| drivers/shelly/oa_shelly_power_switch.groovy | FR-DRV-001, FR-LIB-004 | Switching, meter reports and exact-model configuration | Verified | `tests/drivers/shelly/oa_shelly_power_drivers_test.groovy` |
| drivers/steinel/oa_steinel_l810.groovy | FR-DRV-005, FR-LIB-004 | Motion, light and level handling, silence and fallback polling | Verified | `tests/drivers/steinel/oa_steinel_l810_test.groovy` |
