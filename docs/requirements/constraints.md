<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Constraints and assumptions

| Item | Value |
| --- | --- |
| Document | Constraints and assumptions |
| Product | `oa-zwave` Hubitat Z-Wave drivers, libraries and app |
| Version | 0.1 (draft) |
| Author | Oleksiy Antonov |
| Related | [Requirements overview](index.md), [Design](../design.md) |

- The code runs in the Hubitat Elevation Groovy sandbox; libraries are
  inlined by the hub at `#include`, and a library must exist on the hub
  before a driver that includes it is saved.
- Hubitat does not document the bundle ZIP format. The generated format
  follows bundles exported by hubs: identical `install.txt` and
  `update.txt` plus the Groovy sources. Import compatibility is verified by
  demonstration (FR-PKG-004).
- Hubitat Package Manager is a community application, not part of the
  Hubitat platform. Users without HPM import the bundles manually.
- Device behaviour is taken from product-specific manuals and Z-Wave
  Alliance or Z-Wave Europe listings. Fingerprints, parameter lists and
  association groups that are not documented for the exact product revision
  stay unsupported; local tests do not prove installed firmware behaviour.
- Groovy tests run the sources with a local harness that imitates the hub
  APIs they use; they do not establish hub scheduling or RF behaviour.
- Sleeping devices answer only when awake; manual requests to them can time
  out without indicating a fault.
