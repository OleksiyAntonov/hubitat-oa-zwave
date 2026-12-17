<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Security policy

## Supported versions

Only the latest release receives fixes, including security fixes, for as
long as the project is maintained. There is no fixed end date.

## Reporting a vulnerability

Please report vulnerabilities privately through GitHub's
[security advisories](https://github.com/OleksiyAntonov/hubitat-oa-zwave/security/advisories/new),
not as a public issue. Include the affected version, the driver or app, a
description and steps to reproduce. Do not include network keys, DSKs, hub or
device identifiers or addresses.

This is a volunteer project with a single maintainer; no response or fix
times are promised. Reports are handled as time allows and fixes are
published in a new release with a CHANGELOG entry.

## Scope notes

The drivers run inside the Hubitat sandbox and communicate only through the
hub's Z-Wave stack; the optional log capture driver reads only the hub's own
local log socket. Z-Wave security (S0/S2) is negotiated by the hub at
inclusion; the drivers cannot raise it. Parameter and association writes are
limited to reviewed allowlists, but any code you install on your hub runs with
the hub's privileges: install only releases from this repository.
