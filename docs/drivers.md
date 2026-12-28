<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Drivers

Every driver targets one exact product. The drivers declare no fingerprints;
select them manually in the device's **Type**. All product drivers also include
`oa.zwaveDiagnostics` and `oa.zwaveVersionDiagnostics`.

## Product drivers (bundle `oa-zwave`)

| Driver | Product | Family libraries | Scheduler |
| --- | --- | --- | --- |
| `oa@abus-bulb` | ABUS Z-Wave RGBWW bulb | `zwaveSensorCommon`, `zwaveLightingCommon` | |
| `oa@abus-smoke` | ABUS SHRM10000 smoke detector | `zwaveSensorCommon`, `zwaveWakeUpDiagnostics` | |
| `oa@aeotec-bulb` | Aeotec LED Bulb 6 Multi-Color (ZWA002) | `zwaveSensorCommon`, `zwaveLightingCommon` | |
| `oa@aeotec-door-window-6` | Aeotec Door/Window Sensor 6 | `zwaveSensorCommon`, `zwaveContactCommon` | |
| `oa@aeotec-door-window-7` | Aeotec Door/Window Sensor 7 (ZWA008) | `zwaveSensorCommon`, `zwaveContactCommon` | |
| `oa@aeotec-door-window-7-pro` | Aeotec Door/Window Sensor 7 Pro | `zwaveSensorCommon`, `zwaveContactCommon` | |
| `oa@aeotec-multisensor-6` | Aeotec MultiSensor 6 (ZW100) | `zwaveSensorCommon`, `aeotecMotionCommon` | |
| `oa@aeotec-multisensor-7` | Aeotec MultiSensor 7 | `zwaveSensorCommon`, `aeotecMotionCommon` | |
| `oa@aeotec-radiator-thermostat` | Aeotec Radiator Thermostat (ZWA021) | `zwaveSensorCommon` | |
| `oa@aeotec-range-extender-6` | Aeotec Range Extender 6 (ZW117) | `zwaveSensorCommon` | |
| `oa@aeotec-smart-switch` | Aeotec Smart Switch | `zwavePowerCommon` | |
| `oa@aeotec-wallmote-quad` | Aeotec WallMote Quad (ZW130) | `zwaveSensorCommon`, `zwaveButtonCommon` | |
| `oa@devolo-scene-switch` | devolo scene switch | `zwaveSensorCommon`, `zwaveButtonCommon` | |
| `oa@devolo-smart-switch` | devolo smart switch (metering plug) | `zwavePowerCommon` | Yes |
| `oa@fibaro-door-window` | Fibaro Door/Window Sensor | `zwaveSensorCommon`, `zwaveContactCommon` | |
| `oa@fibaro-smart-plug` | Fibaro Wall Plug; raw Notification codes in `lastNotification` | `zwavePowerCommon` | |
| `oa@mcohome-a8-9` | MCOHome A8-9 multi-sensor | `zwaveSensorCommon` | |
| `oa@mcohome-co2-observer` | MCOHome MH9-CO2 | `zwaveSensorCommon` | Yes |
| `oa@qubino-flush-1-relay` | Qubino Flush 1 Relay (ZMNHAD1) | `zwaveSensorCommon`, `zwavePowerCommon`, `qubinoRelayCommon` | |
| `oa@qubino-flush-2-relays` | Qubino Flush 2 Relays | `zwaveSensorCommon`, `zwavePowerCommon`, `qubinoRelayCommon` | Yes |
| `oa@qubino-smart-plug` | Qubino Smart Plug | `zwaveSensorCommon`, `zwavePowerCommon`, `qubinoRelayCommon` | |
| `oa@shelly-power-meter` | Shelly Wave power meter | `shellyPowerCommon`, `zwavePowerCommon` | |
| `oa@shelly-power-switch` | Shelly Wave switch with power metering | `shellyPowerCommon`, `zwavePowerCommon` | |
| `oa@steinel-l810` | Steinel L 810 LED iHF lamp | `zwaveSensorCommon` | Yes |

*Scheduler* marks drivers that `oa@queryscheduler` can serialise.

See [driver and library traceability](requirements/component-traceability.md)
for verified cases and open gaps, and the [parameter UI plan](parameter-ui.md)
for the proposed settings by device.

The Aeotec Radiator Thermostat driver creates a standalone **Full Power**
switch child. Include that child in Maker API to expose it to Home Assistant;
turning it off requests the thermostat's normal `heat` mode. Repeating the
same setpoint while its confirmation is pending sends no second Set or Get.
A setpoint timeout is shown in `switchCommandStatus` but does not count
toward the node's offline status.

The Steinel L 810 driver flags missing own motion and illuminance reports in
`selfReportStatus` even without `oa@queryscheduler`. The warning includes
the last time the driver was invoked for a scheduler poll; check
`refreshStatus` for whether an invocation requested a read or skipped it.
Only the scheduler can send periodic and fallback illuminance reads.

## App (bundle `oa-zwave`)

| App | Purpose |
| --- | --- |
| `oa@queryscheduler` | Serialises read-only Refresh queries of the scheduler-capable drivers in one FIFO. See the [user guide](user-guide.md#serialise-refresh-queries). |

## Libraries (bundle `oa-zwave`)

| Library | Purpose |
| --- | --- |
| `oa.zwaveDiagnostics` | Common diagnostics commands, passive report diagnostics, parameter and association guards, bounded manual request tracking |
| `oa.zwaveVersionDiagnostics` | Read-only Version diagnostics |
| `oa.zwaveWakeUpDiagnostics` | Read-only Wake Up interval diagnostics |
| `oa.zwaveSensorCommon` | Read-only sensor transport and manual reads |
| `oa.zwavePowerCommon` | Shared electric meter definitions and reads |
| `oa.zwaveContactCommon` | Scoped contact reports and door/window diagnostics |
| `oa.zwaveButtonCommon` | Central Scene buttons and battery controller diagnostics |
| `oa.zwaveLightingCommon` | Observed RGBWW lamp state and explicit lighting controls |
| `oa.aeotecMotionCommon` | Aeotec MultiSensor 6/7 reports and manual reads |
| `oa.qubinoRelayCommon` | Exact-model Qubino switch/meter reports with relay endpoints |
| `oa.shellyPowerCommon` | Shared Shelly Wave metering and diagnostics |

## Diagnostics drivers (bundle `oa-zwave-diagnostics`)

| Driver | Namespace | Purpose |
| --- | --- | --- |
| `oa@zwave-diagnostic` | `local.diagnostics` | Temporary driver for reading versions, parameters and associations of a device without an `oa@` product driver; writes are limited to reviewed allowlists. |
| `Z-Wave Log Capture` | `local.diagnostics` | Records the hub's own Z-Wave log stream (`ws://127.0.0.1:8080/zwaveLogsocket`) into a file in the hub's File Manager for later analysis. |

Switch a device back to its product driver after a diagnostic session.
