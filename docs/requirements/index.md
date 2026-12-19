<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# oa-zwave — Requirements specification

| Item | Value |
| --- | --- |
| Document | Requirements specification overview |
| Product | `oa-zwave` Hubitat Z-Wave drivers, libraries and app |
| Version | 0.1 (draft) |
| Author | Oleksiy Antonov |
| Related | [Design](../design.md) |

## Purpose

The requirements specification is split into one document per requirement
type. Each requirement has a stable ID and is traced to design elements and
verification in the Traceability section of its own document. The
[traceability matrix](traceability.md) is generated from these sections
and shows stakeholder coverage and the status of every requirement.

## Documents

| Document | Content | ID prefixes |
| --- | --- | --- |
| [Stakeholder needs](stakeholder.md) | Needs of users and the maintainer; source of all requirements. | `STK` |
| [Functional](functional.md) | Behaviour of the libraries, drivers, app and packaging. | `FR-LIB`, `FR-DRV`, `FR-APP`, `FR-PKG` |
| [Safety](safety.md) | Prevention of unintended configuration writes, association changes and misleading states. | `SR` |
| [Security](security.md) | Local-only communication, Z-Wave security and supply chain. | `NFR-SEC` |
| [Non-functional](non-functional.md) | Maintainability, compatibility, documentation. | `NFR-MNT`, `NFR-CMP`, `NFR-DOC` |
| [Legal](legal.md) | Licensing, disclaimers and third-party compliance. | `NFR-LEG` |
| [Constraints and assumptions](constraints.md) | Platform and device facts the requirements rely on. | — |
| [Writing requirements](writing.md) | Quality checklist and EARS sentence templates for new and changed requirements. | — |
| [Traceability matrix](traceability.md) | Generated STK → requirement → design → verification matrix with coverage summary. | — |
| [Driver and library traceability](component-traceability.md) | Separate matrices by component with scoped verification and open evidence gaps. | — |
| [Component evidence](component-evidence.md) | Editable case-level source for the component matrices. | — |

```{toctree}
:hidden:

stakeholder
functional
safety
security
non-functional
legal
constraints
writing
traceability
component-traceability
component-evidence
```

## Scope

In scope: Hubitat Elevation libraries, drivers and an app for the Z-Wave
devices listed in [Drivers](../drivers.md), their diagnostics, and their
distribution as Hubitat bundles through Hubitat Package Manager.

Out of scope: Z-Wave inclusion, exclusion and controller management,
firmware updates, automatic configuration of devices, cloud services and
devices or revisions without product-specific documentation.

## Definitions

| Term | Meaning |
| --- | --- |
| HE | Hubitat Elevation hub platform. |
| HPM | Hubitat Package Manager, a community app that installs packages from a manifest. |
| Bundle | Hubitat ZIP archive of libraries, drivers and apps, imported under *Developer tools → Bundles*. |
| Fingerprint | Z-Wave manufacturer ID, product type and product ID (MSR) of a device. |
| Lifeline | Association group 1, through which a device reports to the controller. |
| Read-back | A value reported by the device after a Get request. |

## Requirement attributes

| Attribute | Values |
| --- | --- |
| Priority | Critical, High, Medium, Low |
| Verification | T = test, I = inspection, A = analysis, D = demonstration |
| Status | Draft, Implemented, Verified, Open (blocked by an open point), Rejected, Obsolete |

Priorities express importance, independently of the normative **shall** wording:
Critical applies to all SR-* safety requirements; High replaces Must,
Medium replaces Should, and Low replaces Could.
Rationale columns use a 100px minimum width and otherwise auto-size.
Stakeholder and requirement tables omit the redundant Owner column.

Set a case or requirement to `Verified` as soon as current evidence meets its
acceptance criteria. Reuse passing tests, direct observation, inspection and
decoded logs from routine work; no dedicated session is needed. Update the
status, its trace or component evidence and both generated matrices in the
same change. Record the actual scope, method, result and remaining gaps
without publishing private logs or household identifiers.

Verify narrower cases first when the evidence covers only part of a
requirement. For example, a simulated ZWA021 mode report verifies switch
state handling in the driver, not Maker API export. A read-back verifies a
reported setting, not periodic behavior; encrypted traffic without decoded
commands cannot verify a report's contents. Reopen verification when the
behavior, relevant firmware scope or evidence changes. The release gate
still requires every system-level requirement to be `Verified` (NFR-MNT-002);
the component tables do not change that gate or certify unlisted cases.
