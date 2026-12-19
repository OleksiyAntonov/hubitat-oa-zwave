<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# oa Z-Wave drivers for Hubitat

````{only} dev_preview
```{note}
This site tracks the development branch. It is not a release and does not
serve Hubitat Package Manager manifests.
```
````

Local Hubitat Elevation drivers, shared libraries and one app for selected
Z-Wave devices (Aeotec, ABUS, devolo, Fibaro, MCOHome, Qubino, Shelly Wave,
Steinel). The drivers report what the device actually sent, keep unknown
values unknown and never change device configuration on their own: parameter
and association writes are manual, guarded diagnostics commands.

The package is installed with
[Hubitat Package Manager](https://github.com/HubitatCommunity/hubitatpackagemanager)
(HPM), which downloads two Hubitat bundles from the GitHub release, or by
importing these bundles manually.

```{important}
This project is not made by, endorsed by or connected to Hubitat, Inc. or the
device manufacturers. You use it at your own risk; it is provided "AS IS" under
the Apache License 2.0.
```

```{toctree}
:caption: User guide
:maxdepth: 2

user-guide
drivers
```

```{toctree}
:caption: Development
:maxdepth: 2

requirements/index
diagnostics-review
parameter-ui
design
development
versioning
```
