<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Changelog

All notable changes to this package are documented in this file. The format
follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the
package uses [Semantic Versioning](https://semver.org/). See
[Versioning](https://oleksiyantonov.github.io/hubitat-oa-zwave/versioning.html).

## [Unreleased]

### Added

- All drivers recognise Version V3 interview reports from Z-Wave JS: Z-Wave
  Software Reports (CC 134, command 24) are logged as "Z-Wave Software Info"
  and kept in driver state; Command Class and Capabilities Reports are
  ignored as interview metadata instead of counted as unsupported.
- `oa@aeotec-multisensor-7` publishes Power Management "Mains status"
  notifications as `mainsStatus` (`disconnected`/`reconnected`); the
  `powerSource` attribute is not changed.
- `oa@shelly-power-switch` supports Wave 1PM firmware 13.0+ parameter 7
  (detached mode, read and manual write of 0 or 1) and the
  **Diag System: Reboot Device** command (parameter 117 = 1). Both require
  **Diag System: Get Version** to have reported firmware 13.0 or later.

- Development docs are built locally at commit time on `dev` and deployed
  from the static archive on push, without publishing HPM manifests.

- A standalone Full Power switch child for the Aeotec ZWA021 radiator
  thermostat, with state following confirmed mode reports.
- Z-Wave drivers, shared libraries and the `oa@queryscheduler` app, moved from
  the maintainer's private repository.
- Hubitat bundles `oa-zwave` and `oa-zwave-diagnostics`, built in CI and
  installed by Hubitat Package Manager.
- Requirements, traceability matrix and documentation site.
- `oa@qubino-flush-1-relay` for the Qubino Flush 1 Relay (ZMNHAD1,
  `0159/0002/0052`): root relay with W/kWh, a power freshness watchdog with a
  single read-only Get, optional TS temperature (endpoint 4), I2/I3 input
  states on endpoints 2/3 and guarded manual configuration from the user-approved
  manual v2.2 (SW S6). The fingerprint is confirmed on an installed unit
  (hardware 1, firmware 6.10).
- `oa@fibaro-smart-plug` publishes the raw type, event and parameters of
  each native Notification report in `lastNotification` and logs every report
  without the per-minute limit, so a self-initiated switch-off can be traced to
  the plug's report. The codes are not interpreted and do not change state.

### Changed

- The repository uses the belaypin process: `belaypin trace` generates the
  traceability matrix, `belaypin version` bumps the version and changelog,
  CI and releases run its reusable workflows, and `make audit` checks the
  Makefile targets and the repository settings. `make bundle` is now
  `make build`; the Makefile targets follow the belaypin template order.
- All drivers publish the diagnostic service attributes (`lastMessageAt`,
  `lastReportAt`, `lastReportType`, `reportReceivedAt`, `diagnosticCounters`)
  at most once per minute to reduce hub load; exact values remain in state.
  The per-driver `diagnosticServiceEventIntervalSeconds()` hook is removed.
- `oa@shelly-power-switch` allows a manual write of Wave 1PM parameter 1 (SW
  switch type, one byte, values 0-2). Parameters 36 and 39 are unchanged.

### Fixed

- `oa@shelly-power-switch` no longer requests parameters 91-94 once
  **Diag System: Get Version** has reported Wave 1PM firmware 13.0 or later,
  which removed them. Without a version report the full list is still read.
- The Aeotec MultiSensor 6 no longer warns about valid Wake Up interval
  metadata forwarded by Hubitat. It does not treat it as motion or change
  the recovery behavior.
- The Aeotec ZWA021 radiator thermostat publishes its temperature and
  setpoint units as `°C`/`°F` instead of `C`/`F`. Home Assistant showed the
  `thermostatSetpoint` sensor with the unrecognised unit `C`.
- When Hubitat rejects a driver-initiated Z-Wave send (`IllegalStateException:
  Z-Wave is unavailable`, for example during a hub restart or driver update),
  the request ends as `Not sent` instead of timing out. Node health and
  polling due times are unchanged, and nothing is retried.
- `oa@aeotec-radiator-thermostat` keeps `thermostatSetpoint` in line with the
  reported mode and setpoint instead of the hub's cached previous value.
- `oa@aeotec-multisensor-6` accepts the untyped Binary Sensor V1 motion report
  that Hubitat forwards as property `Any` without `ccSpecific` metadata. It no
  longer logs `Unsupported … property=Any` and `Unconfirmed` for its own
  motion recovery read, and it no longer repeats that read every 10 minutes.
- `oa@aeotec-radiator-thermostat` does not send duplicate pending setpoint
  requests or count missing setpoint confirmations as node health failures.
- `oa.zwaveSensorCommon` no longer counts valid standalone Wake Up Interval
  Report destinations as unsupported sensor value updates.
- `oa@steinel-l810` flags missing own reports even when the scheduler does
  not call it. The local check sends no commands; fallback illuminance
  reads still require the scheduler.
