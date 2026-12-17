<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Stakeholder needs

| Item | Value |
| --- | --- |
| Document | Stakeholder requirements |
| Product | `oa-zwave` Hubitat Z-Wave drivers, libraries and app |
| Version | 0.1 (draft) |
| Author | Oleksiy Antonov |
| ID prefixes | `STK` |
| Related | [Requirements overview](index.md), [Design](../design.md) |

Stakeholder needs are the source of every requirement; each requirement
lists the needs it refines in its Source column.

| ID | Need |
| --- | --- |
| STK-001 | As a Hubitat user I want local drivers that report my Z-Wave devices' state accurately and never invent values. |
| STK-002 | As a user I want device configuration, associations and controller state to change only when I deliberately perform the change myself. |
| STK-003 | As a user I want on-demand diagnostics (versions, parameters, associations, wake-up, hub Z-Wave log) to investigate a device. |
| STK-004 | As a user I want read-only refresh queries of several devices to be serialised so that they do not flood the Z-Wave mesh. |
| STK-005 | As a user I want to install and update the whole package with Hubitat Package Manager or as a Hubitat bundle. |
| STK-006 | As the maintainer I want versioned, documented and traceable releases with automated checks. |
| STK-007 | As the maintainer I want to be legally safe: clear license, no copied third-party code, no warranty. |
