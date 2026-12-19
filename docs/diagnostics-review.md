<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Diagnostic controls review

This is a source and test audit, not a survey of deployed automations.
It distinguishes **Hubitat preferences and commands**, **diagnostic
attributes** and **Z-Wave configuration parameters**. No runtime controls
are removed by this review. See the [parameter UI plan](parameter-ui.md)
for the last category.

## Shared driver diagnostics

| Surface | Decision | Reason or prerequisite |
| --- | --- | --- |
| Diag Logging Start/Stop | Keep, off by default | Bounded logging lets developers obtain the raw context behind invalid or unsupported reports without continuous log traffic. |
| Diag System: Get Version | Keep advanced | Firmware and hardware identity determine whether a profile applies; a missing response stays unknown. |
| Parameter Get, Read All and raw read-back | Keep advanced | Compare an individual observation with the complete tracked snapshot; omissions and firmware exceptions matter. |
| Parameter Set | Keep guarded during development | A future named control can use the same exact-profile validation and matching read-back, not a parallel write path. Review whether to hide raw writes later; preserve raw reads. |
| Association Count/Read | Keep advanced | Needed to distinguish unknown groups, empty membership and firmware quirks. |
| Association Add/Remove | Keep guarded and advanced | Refusal on read-only or unresolved profiles is a safety boundary; don't make association writes ordinary preferences. |
| Wake-Up capabilities, interval and guarded Set | Keep model-specific | Applies to eligible sleeping nodes only; do not show it for FLiRS or infer support from battery power. |
| Health Retry | Keep where exposed | Explicit recovery after failures, distinct from Refresh and automatic health tracking. |
| Reset Unsupported | Keep advanced | Separates the unsupported counter from other history when diagnosing a change; it is manual and emits no Z-Wave frame. |
| `refreshStatus`, `switchCommandStatus`, `healthStatus`, `healthDetail` | Keep | Completion/refusal and health are operational information, not debug noise. `refreshStatus` also carries tracked scheduler results. |
| `refreshRequestedAt` and request timestamps | Keep for correlation | Lighting refresh uses `refreshRequestedAt`; do not treat the timestamps as unconsumed based on UI appearance. |
| `lastMessageAt`, `lastReportAt`, `lastReportType`, `reportReceivedAt`, `diagnosticCounters` | Keep during development | Freshness and traffic evidence complement each other. Published values are throttled; driver state is exact. Measure event and serialization costs separately before changing the representation. |
| `parameter<N>`, `parameterValues`, `parameterObservedAt`, `parameterSnapshot` | Preserve raw data; review publication overlap | Individual events, aggregate values, timing and a tracked batch are distinct outputs. MultiSensor power-mode logic reads raw parameter state. A named UI should derive from the same observations. Inventory consumers before hiding or retiring any event. |
| `legacyAlarmObservations` and scene duplicate counters | Keep while decoding is unresolved | Raw alarm data is not a confirmed alarm; duplicate counters are not second button presses. Revisit event publication after mappings and consumers are known. |

## Model-specific controls

| Scope | Keep now | Review later |
| --- | --- | --- |
| Aeotec MultiSensor 6/7 | Explicit temperature Get with scale; motion recovery and tamper clear preferences | The Get helps separate protocol scale from UI units. Keep the preferences as behavior controls, not debug toggles; document their distinction from firmware timeouts. |
| Aeotec Door/Window 7 and 7 Pro | Firmware/write acknowledgments and experimental LED gate | Not obsolete: they prevent applying definitions to the wrong revision. Revisit only after exact revision evidence, not after a successful read alone. |
| Fibaro Wall Plug | `confirmed1001` gate | Keep while only selected hardware is verified. It is not a general setting for all plugs. |
| Aeotec Smart Switch | Repeater-only and startup read controls | Operational settings: repeater-only prevents issuing commands to an unusable relay. |
| RGBWW bulbs | Transition preferences, color and effect commands | Product controls. Keep experimental Aeotec color calibration separate from general Z-Wave parameter editing until its scope is resolved. |
| MCOHome A8-9 | Explicit motion Get and motion hold preference | Distinguish real reports from synthesized hold/clear behavior. |
| MCOHome CO2 | Explicit undocumented-value probe; per-measurement polling settings | Probe remains read-only and advanced; remove it from everyday UI only after missing protocol evidence is recorded. Polling settings are operational and affect mesh load. |
| devolo switch, Steinel L 810, Qubino Flush 2 | Polling, self-report silence/fallback and relay freshness controls | These tune actual behavior and traffic. Don't remove them or fold them into configuration parameter settings. |
| Steinel L 810 | Explicit illuminance Get with scale | Keep during fallback and reporting validation; review once equivalent diagnostic coverage is demonstrated. |
| Aeotec Radiator Thermostat | Full Power and Energy Save controls, valve/mode diagnostics | Thermostat controls are not debug commands. Keep raw valve evidence while the unexpected report is unresolved. |
| Optional diagnostic driver and capture driver | Raw/JSON logging controls and bounded capture scheduling | These are the tools' purpose, not product-driver preferences. Keep opt-in. |

## Retirement candidates, not removals

| Candidate | What the audit found | Exit criteria |
| --- | --- | --- |
| Diagnostic driver's `Version Info` vs `Diag System: Get Version` | Both request a version, but the shared path tracks a pending request and the legacy driver has its own parser and output. Not drop-in aliases. | Prove equivalent native and JSON behavior, retain intentional output or migrate its consumers, then deprecate the old name. |
| Diagnostic driver's `Group Association: Count` and `Parameter: Get` vs `Diag` commands | Legacy commands have different pending-state or scope checks. `Group: Get Info` and `Association: Report` serve distinct purposes. | Audit callers and request/result semantics before redirecting or removing anything. Do not replace a guarded write with a more permissive path. |
| Raw event overlap after named settings | Several attributes can expose the same raw value at different granularity. No evidence establishes that an existing event has no consumers. | Inventory scheduler, dashboards, rules and external consumers. Measure event rates and payload sizes under equivalent traffic before choosing removal, batching or on-demand rendering. |
| Diagnostic profile divergence | The generic diagnostic driver's Smart Switch read list includes 19 and 255, which the product driver's list omits; the bulb lists also differ for 3. | Reconcile exact readable IDs and their side effects against the relevant revision, then test the lists. Do not promote diagnostic-only IDs to normal controls. |

No existing user-facing debug control is proven safe to remove solely by
this audit. The smallest follow-up is to compare the generic diagnostic
driver's two version-read paths without changing product driver commands.
Changing the public command or attribute surface needs its own evidence and
migration.
