<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Configuration parameter UI plan

Planning only: no preferences, parameters, write guards or on-wire behavior
change. The scope is the product drivers' current read lists and notable
excluded parameters; the generic diagnostic and log-capture drivers do not
have a product settings UI. Byte sizes are from the current model
documentation or write guards, not inferred from report bytes. `—` means
not established here; grouped sizes correspond to the IDs in order unless
marked **each**. A candidate is not approval to write.

| Decision | Meaning |
| --- | --- |
| Named | Candidate for a simple toggle, choice or number with units. |
| Advanced | Candidate for a named expert control after checking interactions and firmware scope. |
| Raw only | Keep the observation in diagnostics; no normal editor. |
| Hold | Do not translate to an editor until the stated conflict, revision or prerequisite is resolved. |
| Exclude | Reset, calibration trigger or other non-setting; do not add to normal settings or broaden the current read/write list. |

The future UI should show the last reported raw value, its ID and observation
time alongside the interpretation or through an advanced view. Unknown and
unconfirmed values stay explicit; defaults never stand in for actual values.
Use one guarded write path and matching read-back, with no writes on Save
Preferences or ordinary refresh. Preserve reports and raw access before
deciding whether to retire the raw Set command. Discuss performance separately:
compare reuse of existing state, on-demand snapshots and extra per-parameter
events before picking a publication strategy. See the
[diagnostic controls review](diagnostics-review.md).

## ABUS SHLM10000 bulb

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1 | 1 | Internal temperature, not a user setting | Raw only; keep revision scope |
| 255 | 4 | Factory reset | Exclude |

## ABUS SHRM10000 smoke detector

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| — | — | No documented configuration list in the driver | Hold; no editor. Smoke, battery and Wake-Up are separate capabilities |

## Aeotec LED Bulb 6 Multi-Color (ZWA002)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1, 2, 4 | 1 each | Animation, strobe and blink color selection | Advanced; don't duplicate existing effect commands |
| 3 | — | Color transition rate | Hold; source size/range conflict, existing effects are narrowly scoped |
| 16, 80 | 1 each | Dimming ramp; state reporting | Named; distinguish ramp from driver-side transitions |
| 81, 82 | 2 each | Warm/cool white calibration | Advanced; retain per-channel units and bounds |

## Aeotec Door/Window Sensor 6 (ZW112)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1, 39 | 1 each | Contact polarity; low battery threshold (%) | Named |
| 101, 111 | 1, 4 | Enable battery checks; check interval | Advanced; present the dependency together |
| 121 | 1 | Contact report type | Advanced; changes report decoding and downstream consumers |
| 252 | 1 | Lock or reset | Exclude; source conflict |

## Aeotec Door/Window Sensor 7 (ZWA008)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1, 2, 3 | 1 each | Sensor mode, contact polarity, LED indications | Hold; firmware applicability unresolved and LED writes experimental |
| 4, 5–8 | 1 each | Range test gesture and association behavior | Hold; exact profile and association scope required |
| 9, 10 | 2 each | Association delay | Hold; ambiguous source descriptions; not writable |
| 11 | 2 | Tamper clear delay | Hold; firmware applicability |
| 12–14 | 1 each | Tamper clear report, scene commands, tilt detection | Hold; firmware applicability |

## Aeotec Door/Window Sensor 7 Pro (ZWA012)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1, 4 | 1 each | Contact sensor mode and LED indications | Named; only current writable IDs |
| 2, 3, 5–9 | 1 each | Dry contact, sensor state, range-test gesture and group behavior | Raw only; no write expansion |
| 10–12 | 2 each | Contact and tamper delays | Raw only |
| 13, 14, 16–21 | 1 each | Tamper, scene, tilt state and group behavior | Raw only |
| 15, 255 | 1, — | Tilt calibration; factory reset | Exclude from editing |
| 22–24 | 1 each | Extra contact reporting; battery threshold and interval | Hold; current firmware 2 read gate remains |

## Aeotec MultiSensor 6 (ZW100-C)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 2, 3, 5, 8, 39 | 1, 2, 1, 1, 1 | Battery wake behavior, motion clear delay, motion report type, wake timeout, low battery threshold | Named for delay/threshold; advanced for wake and report type |
| 4 | 1 | Motion sensitivity | Hold; documented meanings conflict |
| 9, 61, 252 | 2, 2, 1 | Power mode, limit status, configuration lock | Raw only; power mode is consumed by the driver |
| 40, 42–46, 48, 51, 52, 55, 58–60, 64 | 1 except 43: 2 | Change thresholds, limit checks and temperature report units | Advanced; show exact sensor units |
| 41, 49, 50, 53, 54, 56, 57 | 4, 4, 4, 1, 1, 1, 2 | Temperature/light/UV threshold and limit settings | Hold; documented conflicts |
| 101–103, 111–113 | 4 each | Measurement checkboxes and interval per report group | Advanced; preserve raw bitmasks and group coupling |
| 201–204 | 2, 1, 2, 1 | Sensor offsets | Advanced for humidity/light; hold temperature and UV conflicts |
| 100, 110, 255 | — | Reset triggers | Exclude; no Get/Set migration |

## Aeotec MultiSensor 7 (ZWA024)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 3, 4, 5, 7, 39 | 2, 1, 1, 1, 1 | Motion clear delay, sensitivity, motion/vibration report choices and battery threshold | Named; 3 needs the current prerequisite check |
| 2, 6, 13, 15, 17, 19–21 | 2, 1, 2, 1, 2, 2, 1, 1 | Retrigger, vibration enable and group threshold/conditions | Hold; source conflicts |
| 1, 9, 10, 61 | 1 each | Beaming, wake timeout, power status and limit state | Raw only under current guards |
| 11, 12, 14, 16, 18 | 1, 2, 1, 2, 2 | Association behaviors and thresholds | Advanced; preserve scope and units |
| 40–46, 48–55, 57–60, 64 | 2 for 43, 45, 49, 50, 55; otherwise 1 | Measurement thresholds, limit/recovery controls and temperature units | Advanced |
| 81–90, 101–103 | 1 each | Activity LEDs and report-group checklists | Named for the master LED; advanced for per-report LEDs and bitmasks |
| 111–113 | 2 each | Report-group intervals | Advanced; do not reuse MultiSensor 6 encoding |
| 201–204 | 2, 1, 2, 1 | Temperature, humidity, light and UV offsets | Advanced; explicit signed conversion |
| 56 | — | No sourced definition for this profile | Exclude; do not infer from adjacent IDs |

## Aeotec Radiator Thermostat (ZWA021)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1–4 | 1 each | Display inversion, timeout (seconds), backlight and battery reporting | Named |
| 5, 6 | 1 each | Temperature change to report (0.1 °C steps); valve change to report (%) | Named; zero disables reporting. Investigate invalid valve reports separately |
| 7 | 1 | Open-window detection sensitivity | Named; disabled/low/medium/high |
| 8 | 1 | Temperature offset (°C) or external temperature source | Advanced; hold external source until transport is verified. Preserve signed encoding |

## Aeotec Range Extender 6 (ZW117)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 82 | 1 | Indicator LED | Named |
| 200, 252 | 1 each | Partner ID and configuration lock | Raw only |
| 254 | 2 | Device tag | Hold; documented default conflicts with allowed write range |
| 33, 255 | 4 each | LED quality test and reset | Exclude |

## Aeotec Smart Switch 7 (ZW175)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 20, 80, 81 | 1 each | Restore mode, switch-state reporting, load indicator | Named; distinguish from repeater-only driver preference |
| 91–93, 101, 111 | 2, 2, 1, 4, 4 | Report thresholds, periodic measurements and interval | Advanced; use units, named bitmask and report limits |
| 4, 8–10, 18, 82 | 2, 1, 2, 2, 1, 4 | Protection, alarm and LED schedule | Raw only; some sources conflict and product writes are blocked |
| 19, 255 | 2, 1 | LED test and reset/initialization | Exclude; generic diagnostic list differs |

## Aeotec WallMote Quad (ZW130)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1, 3, 39 | 1 each | Touch sound, slide gestures and low battery threshold | Named |
| 2, 4 | 1 each | Haptic feedback and report type | Hold disputed vibration semantics; advanced for report type |
| 255 | 4 | Reset or exclusion | Exclude |

## devolo Scene Switch (MT2652)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1, 2, 22 | 1 each | Button pair modes and inversion | Named; explain impact on scene mappings |
| 11–14, 21 | 1 each | Group command type and Switch All | Advanced; keep parameter 13 value 6 blocked |
| 25, 30 | 1 each | Wake-Up blocking and unsolicited battery reporting | Advanced; do not hide effect on battery operation |

## devolo Metering Plug (MT02792)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1, 3, 5–9 | 2, 2, 1, 1, 1, 2, 1 | Power report interval, load warning, restore behavior, switch-off action, LED, auto-off and RF off behavior | Named or advanced depending on effect; keep distinct from Hubitat polling |
| 2, 4 | 2 each | Energy report interval and energy warning | Hold; resolve conflicting source definitions |

## Fibaro Door/Window Sensor (FGK-10x)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1–4, 10–15, 20, 30–31, 50–56, 70–72 | — for this fingerprint | Contact/LED, associations, tamper, temperature and scenes | Raw only. Source profile identity differs, so do not carry sizes or enable editing; 71 also has a value conflict |

## Fibaro Wall Plug (FGWPF-102, product ID 1003)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1–3, 40–42 | 1, 1, 2, 2, 1, 1 | Always on, restore, load cutoff and LED controls | Named for restore and LED display; advanced for cutoff and always-on |
| 10–15 | 2 for 12–14; otherwise 1 | Meter reporting thresholds, window, periodic reports and internal consumption | Advanced; show the traffic effect |
| 20–24, 30, 32, 50 | 2 for 21, 22, 24, 32; otherwise 1 | Association triggers and security; alarm selection and duration | Advanced; retain bitmasks and group restrictions |
| 31, 43 | 1 each | Alarm response and alarm LED | Hold; conflicting sources |

## Fibaro Wall Plug (product ID 1001)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1, 2, 10–15, 40, 42 | 2 for 12–14 and 40; otherwise 1 | Selected per-device configuration values | Hold for normal UI; existing confirmation permits only specific values, not the 1003 ranges |
| 3, 20–24, 30–32, 41, 43, 50 | — | Other readable values | Raw only; independently scoped profile, no inference from 1003 |

## MCOHome A8-9 EU

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1–18, 47, 50–56 | — for UI scope | Raw configuration observations | Hold; EU semantics not verified. Existing guarded developer writes do not establish meanings |

## MCOHome MH9-CO2 (12 V)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1 | 2 | CO₂ threshold (ppm) | Named; do not infer the current alarm threshold from notifications |
| 2–4, 255 | — | Undocumented probe values | Raw only through the existing read-only developer probe |

## Qubino Flush 1 Relay (ZMNHAD1)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1–3, 11, 15, 30 | 1, 1, 1, 2, 1, 1 | Input I1 switch type, I2/I3 contact type, auto-off, timer units and restore | Advanced; manual v2.2 is for SW S6, confirm installed firmware scope |
| 40, 42, 110, 120 | 1, 2, 2, 1 | Meter threshold/interval, temperature offset/reporting | Advanced; exact manual options and installed firmware scope required |
| 10, 12, 63 | 2, 2, 1 | All-switch size conflict, auto-on range text, contradictory NO/NC text | Hold; current write blocks remain |
| 100, 101 | 1, 1 | I2/I3 endpoint type | Hold; changes the endpoint structure and needs exclusion and re-inclusion |

## Qubino Flush 2 Relays (ZMNHBD1)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1, 2, 10, 11, 13, 15, 30 | 1, 1, 2, 2, 2, 1, 1 | Input type, all-switch behavior, relay auto-off, timer units and restore | Advanced; timer units affect both relays. Confirm installed firmware scope |
| 40–43, 110, 120 | 1, 1, 2, 2, 2, 1 | Meter thresholds/intervals, temperature offset/reporting | Advanced; exact manual options and installed firmware scope required |
| 12, 14, 63, 64 | — | Conflicting relay timer and switch-type descriptions | Hold; current write blocks remain |

## Qubino Smart Plug (ZMNHYD1)

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 11, 12, 30, 40, 42 | 2, 2, 1, 1, 2 | Auto-off/on, restore and metering | Advanced proposal; manual and installed firmware applicability must be resolved before a normal UI |
| 50–52, 70–74 | 2, 2, 1, 2, 2, 1, 1, 1 | Load threshold, dimmer/notification and safety options | Hold; preserve exact source constraints and don't infer dependencies |

## Shelly Wave PM Mini

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 36, 39 | 1 each | Power-change threshold and minimum report interval | Named; preserve exact units and zero semantics |
| 120 | 1 | Reset | Exclude; sources disagree |
| 201–203 | 4 each | Serial-number segments | Raw only; not settings |

## Shelly Wave 1PM

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 36, 39 | 1 each | Power reporting controls | Advanced proposal; confirm this model's exact labels and bounds before exposing normal settings |
| 1 | 1 | SW switch type: 0 push button, 1 follow switch, 2 change on toggle (default) | Manual **Diag Parameter: Set** only; affects a switch wired to SW |
| 17, 19, 20, 23, 25, 91–94, 120, 201–203 | — | Other profile reads | Raw only until exact 1PM definitions are reviewed; do not copy PM Mini meanings. Firmware 13.0 and later has no 91–94 |
| 7 | 1 | Detached mode: 0 normal (default), 1 output O detached from SW | Firmware 13.0 and later only, after **Diag System: Get Version**; read in Read All, manual **Diag Parameter: Set** 0 or 1 |
| 117 | 1 | Device reboot: 1 reboots the device | Action, not a setting: **Diag System: Reboot Device** on firmware 13.0 and later; not read, no read-back |

## Steinel L 810

| ID | Bytes | Proposed display | Decision |
| --- | --- | --- | --- |
| 1, 2, 3, 4, 6 | 2, 2, 1, 2, 1 | Motion time, light threshold, night dimming, motion range and measurement interval | Named; show units and special values explicitly |
| 8–14, 16 | 1 for 8 and 9; otherwise 2 | External ambient light, operation mode, sequences and motion disable | Advanced; preserve special values and sequence behavior |
| 15 | 1 | Sequence timing | Hold; documented range disagreement |
