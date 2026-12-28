<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Design

| Item | Value |
| --- | --- |
| Document | Software design description |
| Product | `oa-zwave` Hubitat Z-Wave drivers, libraries and app |
| Related | [Requirements](requirements/index.md), [Traceability](requirements/traceability.md) |

## Repository layout

| Path | Content |
| --- | --- |
| `drivers/<vendor>/` | Product drivers and vendor family libraries |
| `drivers/common/` | Cross-vendor `oa.*` libraries |
| `drivers/_diag/` | Diagnostics drivers (namespace `local.diagnostics`) |
| `apps/` | `oa@queryscheduler` |
| `tests/drivers/`, `tests/apps/` | Groovy tests with local Hubitat stubs |
| `scripts/` | Bundle build, manifest and component traceability tools |
| `tests/scripts/` | pytest tests of the tools |
| `packageManifest.json`, `repository.json` | Hubitat Package Manager metadata |
| `docs/` | This site and the requirements |

The traceability generator produces the system matrix and a separate matrix
for every driver and library. The component matrices use explicit evidence
cases, not inherited readiness from a shared dependency or the system
requirement status. Both generated outputs are checked for drift.

## Components

```mermaid
flowchart LR
  subgraph hub[Hubitat hub]
    app[oa@queryscheduler] -- schedulerPollTracked --> drv
    drv[Product drivers oa@...] --> fam[Family libraries]
    drv --> diag[oa.zwaveDiagnostics]
    drv --> ver[oa.zwaveVersionDiagnostics]
    ddrv[Diagnostics drivers] --> diag
    ddrv --> ver
  end
  drv <-- Z-Wave commands and reports --> dev[(Z-Wave device)]
```

- **Product drivers** contain only the product-specific metadata, parameter
  profiles, report mapping and allowlists. They delegate transport, reads and
  diagnostics to libraries.
- **Family libraries** (`zwaveSensorCommon`, `zwavePowerCommon`,
  `zwaveContactCommon`, `zwaveButtonCommon`, `zwaveLightingCommon`,
  `aeotecMotionCommon`, `qubinoRelayCommon`, `shellyPowerCommon`) implement
  behaviour shared by several products of one family.
- **`oa.zwaveDiagnostics`** implements the common diagnostics commands and the
  write and association guards (SR-001 to SR-004). Every driver includes it,
  so the guards cannot be bypassed by a single driver.
- **`oa.zwaveVersionDiagnostics`** and **`oa.zwaveWakeUpDiagnostics`** provide
  read-only Version and Wake Up diagnostics.
- **`oa@queryscheduler`** asks scheduler-capable drivers through
  `schedulerPollTracked` whether polling is due. It keeps one FIFO, one active
  query, a gap after real queries and a watchdog (FR-APP-001, FR-APP-002).
- **Diagnostics drivers** are optional: a temporary generic diagnostics driver
  and a hub Z-Wave log capture that connects only to the hub's own loopback
  log socket.

Hubitat libraries are inlined into each driver when the driver is saved. A
library must therefore not include another library, and a changed library is
shipped together with all drivers that include it. Bundles list libraries
before drivers and apps so that includes resolve during import.

## Safety design

The Aeotec MultiSensor 6 handles valid root Wake Up interval updates only
as debug metadata. They do not complete a motion recovery request or
change any sensor state. Motion recovery still requires an actual motion
report and retains the last-known state on timeout.

Device configuration belongs to the user. The drivers never write parameters
or associations implicitly (SR-001). Manual writes are restricted:

| Operation | Guard |
| --- | --- |
| Diag Parameter: Set | Exact fingerprint allowlist with documented size and range; one Get read-back after three seconds (SR-002) |
| Diag Association: Add/Remove | Verified root groups and node IDs 1–232; node 1 removal only with an explicit product opt-in; no claim of success without a separate read-back (SR-003) |
| Parameter Read All/Get/Set | Never overlap on one device (SR-004) |
| Unknown or invalid reports | Attribute stays unknown or unchanged (SR-007) |

## Packaging

```mermaid
flowchart LR
  src[apps/ and drivers/] --> build[scripts/build_bundle.py]
  manifest[packageManifest.json] --> build
  build --> zip1[oa-zwave.zip]
  build --> zip2[oa-zwave-diagnostics.zip]
  zip1 & zip2 --> rel[GitHub release vX.Y.Z]
  manifest --> pages[GitHub Pages]
  repo[repository.json] --> pages
  pages -- packageManifest.json --> hpm[Hubitat Package Manager]
  rel -- bundle location --> hpm
  hpm --> hub[Hubitat hub]
```

`scripts/build_bundle.py` classifies every Groovy file by its `library(...)`
or `definition(...)` header and selects:

| Bundle | Selection |
| --- | --- |
| `oa-zwave` | Every source outside `drivers/_diag/` |
| `oa-zwave-diagnostics` | `drivers/_diag/` and the libraries they include |

Each ZIP contains the sources named `<namespace>.<name>.groovy` (libraries) or
`<namespace>.<file stem>.groovy` (drivers and apps), and identical
`install.txt`/`update.txt` files listing the namespace, the bundle name and
then `library`, `driver` and `app` entries in that order. Archives are
deterministic (fixed timestamps and permissions) so a rebuild of a tag gives
the same bytes (FR-PKG-001, FR-PKG-002).

The build fails on an include without a matching library, a library that
includes another library, duplicate names, unused libraries, a source in no
bundle and a mismatch between the selected bundles and `packageManifest.json`.

HPM installs bundles listed in `packageManifest.json`. Each bundle `location`
points to the release asset of the manifest version, which
`scripts/manifest.py` rewrites after every `belaypin version` bump, together
with `dateReleased` from the changelog (FR-PKG-003). The Release
workflow publishes the manifest with the documentation, so the manifest seen
by HPM always matches published assets.

## Tests

- **Groovy tests** (`tests/drivers`, `tests/apps`) load the driver or app with
  its included libraries into a Groovy shell with stubs for the Hubitat
  sandbox and assert sent commands, events and refusals.
- **pytest** (`tests/scripts`) tests the bundle build, the manifest tool and
  the component traceability generator. `belaypin` generates the system
  matrix and checks the version and changelog.
- Hub-only behaviour (bundle import, real devices) is verified manually and
  recorded as anonymised outcomes.
