<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# User guide

## Requirements

- Hubitat Elevation hub with platform version 2.5.3 or later.
- Z-Wave devices of the [supported products](drivers.md). The drivers declare
  no fingerprints: Hubitat never selects them automatically during inclusion.

## Packages

| Bundle | Content | HPM |
| --- | --- | --- |
| `oa-zwave` | All `oa.*` libraries, the `oa@` product drivers and the `oa@queryscheduler` app | Required |
| `oa-zwave-diagnostics` | `oa@zwave-diagnostic` and `Z-Wave Log Capture` (namespace `local.diagnostics`) with the libraries they include | Optional |

## Install with Hubitat Package Manager

1. Install HPM if it is not yet installed (see its documentation).
2. Open **Apps → Hubitat Package Manager → Install → From a URL** and enter
   `https://oleksiyantonov.github.io/hubitat-oa-zwave/packageManifest.json`.
3. Select the optional diagnostics bundle if you need it and confirm.

HPM downloads the bundle ZIPs attached to the matching GitHub release and
imports them. Alternatively, add the repository list
`https://oleksiyantonov.github.io/hubitat-oa-zwave/repository.json` under
**Package Manager Settings → Add a custom repository** and install
*oa Z-Wave drivers* from **Install → Browse by Tags**.

## Install manually

1. Download `oa-zwave.zip` (and optionally `oa-zwave-diagnostics.zip`) from
   the [latest release](https://github.com/OleksiyAntonov/hubitat-oa-zwave/releases/latest).
2. Open **Developer tools → Bundles → Import ZIP**, choose the file and import.
   The hub creates or updates every library, driver and app in the bundle.

Do not mix manual imports and HPM for the same package: HPM only updates code
that it installed. To switch to HPM, use **Package Manager → Match Up**.

## Use a driver

1. Open the device page, select the `oa@…` driver for the exact product in
   **Type** and save.
2. Save the preferences once. Saving never writes device parameters or
   associations.
3. Use **Refresh** or the diagnostics commands to read the current state.
   Battery devices answer only when they wake up.

Parameter writes (*Diag Parameter: Set*) are accepted only for parameters on
the reviewed allowlist of the exact product and are followed by a read-back.
Association changes are accepted only for verified groups and never remove
the hub (node 1) unless the product explicitly allows it. Any other change
must be made by you with the manufacturer's procedure.

## Serialise refresh queries

`oa@queryscheduler` queues read-only refresh queries of selected `oa@`
devices in one FIFO so that they never overlap on the Z-Wave mesh.

1. **Apps → Add user app → oa@queryscheduler** (one instance only).
2. Set the check interval (10–86400 s, default 30 s), the gap after a real
   query (0–600 s, default 5 s) and the minimum watchdog (5–600 s, default 5 s).
3. Grant access to the devices under **Device access**, then select them in
   **Devices**. Only `oa@mcohome-co2-observer`, `oa@devolo-smart-switch`,
   `oa@qubino-flush-2-relays` and `oa@steinel-l810` devices are listed.

The app asks each selected driver whether its own polling is due; the driver
decides from its preferences. The app never switches devices or writes
parameters.

## Update

- **HPM:** **Update** installs the newest release. Read the
  [changelog](https://github.com/OleksiyAntonov/hubitat-oa-zwave/blob/main/CHANGELOG.md)
  first: changes of driver names or namespaces are announced there.
- **Manual:** import the newer ZIP again through **Bundles → Import ZIP**.

After an update, open each affected device once and click **Save
Preferences** if the changelog asks for it.

## Remove

1. Switch every device that uses an `oa@` driver to another driver and remove
   the `oa@queryscheduler` app.
2. **HPM → Uninstall** removes the package. For manual installs, delete the
   apps, then the drivers, then the `oa` libraries under **Developer tools**.

## Report problems

Open an issue with the driver name and version, the Hubitat platform version
and a log excerpt. Remove personal data such as names, IDs and addresses.
For security problems see the
[security policy](https://github.com/OleksiyAntonov/hubitat-oa-zwave/security/policy).
