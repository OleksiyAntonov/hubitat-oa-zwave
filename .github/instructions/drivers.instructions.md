---
applyTo: "drivers/**,apps/**,tests/**"
---
<!--
SPDX-FileCopyrightText: 2026 Oleksiy Antonov
SPDX-License-Identifier: Apache-2.0
-->

# Hubitat driver and app rules

Behaviour rules for the drivers, libraries and the app. They complement the
[safety requirements](../../docs/requirements/safety.md); when a rule and a
requirement disagree, fix the disagreement in the same change. Device
evidence is described without hub, node or asset identifiers.

## Custom Hubitat driver configuration reads

The standalone drivers under `drivers/{devolo,fibaro,aeotec}/`
and `_diag/oa_zwave_diag.groovy` expose **Diag Parameter: Read All** separately
from
normal Refresh (the diagnostic driver's only refresh is **System: Refresh**).
This action sends only secure Configuration Get
requests, spaced one second apart; never add automatic reads on installation,
preference saves, or routine Refresh.

Choose the parameter list by the exact `MSR`
manufacturer/product-type/product-ID
fingerprint (four hexadecimal digits per identifier, `-` or `/` separators).
When MSR is absent, the Fibaro driver can use its observed `deviceFingerprint`;
the Devolo MT02792 driver can normalize Hubitat's decimal `manufacturer`,
`deviceType`, and `deviceId` fields and match the complete verified fingerprint.
Unknown fingerprints and undocumented revisions must fail explicitly,
not scan parameter numbers or reuse another revision's list. In particular,
Fibaro `010F/0602/1001` must not borrow the `1003` parameter list.

The device drivers cover Devolo `0175/0001/0012` (MT02792), Aeotec
`0371/0003/00AF` (ZW175), and Fibaro `010F/0602/1001` and `010F/0602/1003`. The
diagnostic driver
additionally covers Aeotec `0086/0002/0064` (ZW100-C) and `0371/0003/0002`
(ZWA002), Devolo `0175/0100/0101` (MT2652), and Shelly `0460/0007/0081`
(Wave PM Mini). Keep these explicit lists aligned with the corresponding
authoritative profile frontmatter in the maintainer's private knowledge base
(reviewed Z-Wave profiles).
Do not treat alternate fingerprints as confirmation of parameter applicability.

The Fibaro device driver's `1001` read list is independently evidenced by the
user-confirmed [Alliance listing
ZC10-16035016](https://products.z-wavealliance.org/z-wave-product/fibaro-wall-plug-e-f/),
its linked [manufacturer v2.0 manual, pages
12-18](https://products.z-wavealliance.org/wp-content/uploads/products/50029/FGWPx-102-EN-A-v2.0%2029.01.2016-3.pdf),
and the separately confirmed [Z-Wave Europe
manual](https://manual.zwave.eu/backend/make.php?lang=en&sku=FGWPE%2FF-102&cert=ZC10-16035016).
Read only IDs `1, 2, 3, 10-15, 20-24, 30-32, 40-43, 50`; the complete list
comes from the manuals, not the incomplete Alliance parameter table.
The listing identifies FGWPE/F-102, fingerprint `010F/0602/1001`, hardware 2
and OEM firmware `3.15:03.02`. This does not independently establish the
installed firmware `3.2` or `1003` capabilities. The user confirmed that
the 1001 manual applies to the maintainer's tested unit, not to all 1001
devices.
Preserve existing wiki observations as unverified against the shared `1003`
profile; missing read responses remain unknown. Do not extend the general
diagnostic driver's lists or promote the shared `1003` wiki profile on this
basis.

Display reported raw integers as `parameter<N>` attributes and a
`parameterValues` JSON attribute; do not infer meanings, signedness, defaults,
or sizes from these read-backs. Read All clears its aggregate result before
requesting values, while existing individual attributes remain last-known
observations. `parametersReadStatus` distinguishes pending, complete, and
incomplete reads. Timeout after the queued requests plus 30 seconds must name
missing parameters rather than claiming success; do not auto-retry or replace
missing values with defaults. The diagnostic driver's single-parameter reads
remain available for manually investigated devices outside these lists.

Run the product Groovy driver tests under `tests/drivers/`
after changes. These are local tests, not live device validation; do not install
drivers or execute device commands without explicit approval.

## oa@ diagnostic command parity

Every `oa@` device driver must offer a consistent diagnostic command surface:
**Diag Logging: Start**, **Diag Logging: Stop**, **Diag System: Get Version**,
**Diag Counters: Reset Unsupported**,
**Diag Parameter: Read All**, **Diag Parameter: Get**, **Diag Parameter: Set**,
**Diag Association: Count**, **Diag Association: Read**,
**Diag Association: Add**, and **Diag Association: Remove**. Unsupported or
unverified operations remain visible and explicitly refuse without sending a
command. Parameter writes and association changes are manual only, require
product-specific verified support and safeguards, and must never run during
installation, preference saves, refresh, or background processing. Do not
change live device settings or associations on the user's behalf. Preserve
existing model-specific restrictions until evidence supports a safe operation.
The common command implementation and the approved group/write rules live in
`oa.zwaveDiagnostics`; drivers supply exact-fingerprint parameter profiles.
Get reads only
listed parameters. Set checks the documented size and range, sends a Get after
three seconds, and reports matching, different or timed-out values; a matching
report does not prove causation. Signed and unsigned representations of the
same bits may match. Read All, Get and Set cannot overlap.

Association Read requests all verified root groups, not endpoint associations.
It reports the requested group and its returned members without inferring an
omitted returned group ID; conflicting returned IDs and malformed responses
remain unknown. Add/Remove support classic node IDs 1-232 and require separate
read-back; removal of node 1 is blocked (except the Devolo MT02792 opt-in
below), but that does not prove that the
controller uses node 1. Review the actual lifeline and group purpose before
any manual change. Sleeping devices can time out.

Verified group lists are Shelly Wave 1PM/PM Mini, Steinel L 810, Aeotec
MultiSensor 6/7, Smart Switch 7 and ZWA002, ABUS SHLM10000/SHRM10000, Devolo
MT02792, Fibaro FGWPx-102 fingerprints `010F/0602/1001` and `010F/0602/1003`
(each independently documented), Qubino Flush 2
Relays, Qubino Flush 1 Relay `0159/0002/0052` (groups 1-9) and Qubino Smart
Plug 16A `0159/0002/0054` (groups 1-3), Aeotec WallMote
Quad
`0086/0002/0082` (groups 1-9), Aeotec Range Extender 6 `0086/0004/0075`
(group 1). The A8-9 `015F/A803/1352` lists only Lifeline group 1, read-only:
the Europe manual and Z-Wave JS (which includes `1352`) agree on it; groups
from the South Korean source are not copied. Other group lists remain unverified
and explicitly refuse, not evidence that the hardware lacks associations.
Manual parameter Set is enabled for Shelly parameters 36/39, Shelly Wave 1PM
`0460/0002/0084` parameter 1 (one byte, 0-2), the source-reviewed
Steinel parameters, Devolo 1-9, Aeotec ZWA002 parameters 1, 2, 4, 16, 80-82,
WallMote Quad parameters 1-4 and 39, Range Extender 6 parameters 82 and 254,
and the exact-fingerprint MultiSensor 6/7,
Smart Switch 7, Qubino Flush 1, Flush 2 and Qubino Smart Plug rules below. A8-9
`015F/A803/1352` also permits manual writes only for parameters 1-5 and 7-9
at the documented one-byte sizes/ranges, parameter 6 at two bytes, and 10-18
at two bytes with values 0 or 35-32767, under the user-authorized exception
below. Fibaro Wall Plug Type F `010F/0602/1003`
permits parameters 1-3, 10-15, 20-24, 30, 32, 40-42 and 50 with the sizes and
ranges of the maintainer's reviewed profile (ZC10-18025991 and Fibaro v2.1
manual); conflicting 31/43 and undocumented 250-253 remain blocked, and the
21 <= 22 cross-parameter constraint is the user's responsibility. ZWA002
parameter 3 retains its unresolved size/range conflict;
reset parameters are not writable. Wave 1PM firmware 13.0 and later has no
parameters 91-94: its product driver drops them from Read All and Get once
**Diag System: Get Version** has reported such firmware; without a version
report the full list stays. On such firmware the driver adds parameter 7
(detached mode, 1 byte, 0 or 1) to Read All and Get and permits its manual
write, and **Diag System: Reboot Device** sends 117 = 1 (no read-back; the
result is unknown); both are refused without a reported firmware version of
13.0 or later (Z-Wave JS `qnsw-001P16`). Other devices/parameters remain explicitly
refused until individually reviewed. Writes can change reporting, safety,
relay or motion behavior; the user must review the exact setting and perform
each live change. No driver sends these commands automatically.
Smart Switch 7 `0371/0003/00AF` permits parameters 20, 80, 81 and 91-93
from its confirmed Z-Wave Europe manual, plus the user-selected Aeotec
definitions for 101 (4-byte mask 0-15) and 111 (4-byte seconds 30-2592000).
Conflicting, write-only and reset parameters remain blocked. Its product
Read All excludes write-only 19 and 255. Manual firmware scope is not proof
of installed firmware behavior.
Its `repeaterOnly` preference blocks On, Off and Refresh without issuing
commands, including a delayed startup Refresh; turn off `startupRefreshEnabled`
on repeater-only units as well to avoid scheduling that refused read.
Parameter/association diagnostics remain manual and available in this mode.
Manual Refresh requests switch, watts, kWh, voltage and current; the delayed
startup read (flagged by `state.powerStartupRead` in the shared power library)
requests switch, watts and kWh only. Cached V/A values between manual
Refreshes are not refreshed measurements. Device report suppression
requires explicit user-performed writes, not filtering or dropping reports:
101=3 selects energy/power only; 91/92/93=0 disable threshold reports.
For a unit whose switching relay failed and which is kept only as a
repeater, 101=0 and 80=0 also disable timed meter and switch-state reports.
Keep mandatory RF/security/forwarding traffic
and safety protections intact; do not promise a silent repeater.
For Fibaro `010F/0602/1001`, the plug driver requires the user to enable its
default-off per-device compatibility confirmation before manual writes.
Only the selected v2.0 manual values 1=0, 2=1, 10=100, 11=100, 12=30,
13=0, 14=60, 15=1, 40=25000 and 42=0 are allowed, with their documented sizes.
The user confirmed compatibility only for the maintainer's tested unit; never
infer it for another
unit or bypass the confirmation. Other values and parameters remain blocked.
This confirms neither actual behavior nor firmware-version equivalence.
The A8-9 write allowlist uses the reviewed Korean `015F/A803/135A` manual, but
does not verify applicability to the owned EU `015F/A803/1352` units. It is
limited to explicit manual writes for 1-18 and does not authorize automatic
writes, association changes, or additional parameters. Do not copy this
allowlist to another fingerprint. No parameter writes are approved for ABUS
smoke or ABUS bulb: their exact parameter applicability is unresolved or only
reset operations are documented.
All device definitions use `singleThreaded: true` for Hubitat's top-level
per-device state serialization; local tests do not establish hub scheduling.

The standalone `_diag/oa_zwave_diag.groovy` is named `oa@zwave-diagnostic` and
retains namespace `local.diagnostics` for the existing Hubitat code record.
Install/update `oa.zwaveDiagnostics` and `oa.zwaveVersionDiagnostics` first.
Its standardized commands use the same verified group/write rules as product
drivers; its own Read All/Get parameter list is limited to the exact
fingerprints in `parameterProfiles()` and may be narrower than a product
driver's. Its separate legacy `Parameter: Get`, group-information and
association-report tools remain available for manual investigation. Remove the
old unrestricted `Parameter: Set`, `Association: Add` and `Association: Remove`
commands; do not retain hidden generic write methods. Aeotec ZWA002 color
calibration shortcuts require that exact fingerprint and use the shared
parameter write guards. Existing generic switch/color controls remain explicit
manual actions. Re-saving the renamed driver is a user-controlled operation;
verify its device assignment and integrations afterwards, not by assumption.

## Z-Wave device version diagnostics

All `oa@` device drivers expose **Diag System: Get Version** through the
shared `oa.zwaveVersionDiagnostics` Hubitat library at
`drivers/common/oa_zwave_version_diagnostics.groovy`.
Install/update that source in Hubitat **Libraries code** before saving drivers
that include it; Shelly drivers also retain their `oa.shellyPowerCommon`
library.
The command uses the diagnostic driver's Z-Wave JS Version Get path and logs
primary/additional firmware versions, protocol, hardware (unknown when omitted),
and library type. Preserve version strings exactly, including trailing zeros;
never convert versions to decimal numbers or overwrite Hubitat Device Data.
Run it only on explicit request, not from Refresh, installation or preferences.
Sleeping nodes answer at wake-up with unlinked Version property updates; accept
these only while the version request is pending, validate each value, combine
them across messages and report once library type, protocol and firmware are
present (hardware unknown if not yet received). Unlinked updates without a
pending request remain ignored.
The shared regression contract at
`tests/drivers/common/zwave_version_diagnostics_test.groovy`
is executed by each device-driver test, including both Shelly variants.

## Z-Wave Wake-Up diagnostics (opt-in)

Sleeping sensor profiles MAY opt in to the shared library
`oa.zwaveWakeUpDiagnostics`
(`drivers/common/oa_zwave_wake_up_diagnostics.groovy`)
by including it and setting a positive `wakeUpTimeout` (seconds) in
`sensorProfile()`; only such drivers may set that key. It adds
**Diag Wake-Up: Read Capabilities** and **Diag Wake-Up: Read Interval**
(Z-Wave JS `getIntervalCapabilities` / `getInterval`, Wake Up V2 reports
0x0A / 0x06), with status/requested/finished attributes, `wakeUpCapabilities`
(JSON min/max/default/step and optional V3 onDemand), `wakeUpInterval` (s) and
`wakeUpControllerNodeId`. This is not part of the parity list above. Install the
library in Hubitat **Libraries code** before saving including drivers.
Commands refuse without sending on a non-matching fingerprint. Requests reach
the node only at its next wake-up, so the timeout must exceed the observed
check-in period; a timeout means unknown. Validate integers (interval
0-0xFFFFFF, controller 1-232); warn when the controller is not Node 1 or the
default lies outside min-max. Delayed unlinked
`wakeUpInterval`/`controllerNodeId`
updates are combined only while an interval read is pending; unlinked
capabilities stay unknown. A profile MAY additionally expose
**Diag Wake-Up: Set Interval** with explicit product-specific
`wakeUpIntervalLimits`; only the user invokes it. Validate the range/step,
send Set plus Get to controller Node 1, and retain Read back, Mismatch or
Unconfirmed status without treating queuing as successful application.

## Passive device diagnostics

All `oa@` device drivers include `oa.zwaveDiagnostics` from
`drivers/common/oa_zwave_diagnostics.groovy`.
Install/update this library in Hubitat Libraries code before the version
library and dependent drivers; motion drivers also need `oa.aeotecMotionCommon`,
and Shelly drivers retain `oa.shellyPowerCommon`. No installation, preference
save or logging command may query/configure a device.
Every driver-initiated send (scheduled poll, health probe, follow-up read,
parameter write, Supervision Report) MUST use
`diagnosticSendZwave(operation) { action }`, never `sendHubCommand` directly.
Build the action inside the closure. Hubitat throws `IllegalStateException`
("Z-Wave is unavailable") while its Z-Wave stack restarts; the wrapper then
ends the named pending request as `Not sent`, cancels its timeout and returns
`false`. Update request bookkeeping (due times, requested-at stamps) only
after a `true` result. A rejected send is never a timeout: node health and its
timeout counter stay unchanged, and nothing is retried. Frames returned from
command methods are sent by Hubitat itself and cannot be intercepted.
Sensor, lamp and Qubino drivers additionally include `oa.zwaveSensorCommon` from
`drivers/common/oa_zwave_sensor_common.groovy`. Install it after the diagnostic
and version libraries, before `oa.aeotecMotionCommon` and sensor shells.
It owns exact identity checks, manual Refresh/Read All, parameter snapshots,
native S0/Supervision, and validated Z-Wave JS envelopes. Root endpoint 0 is
the default; only the exact multi-channel product profile may declare other
endpoints. Inner value-update endpoints must match the outer envelope.
For sensors without Wake Up interval diagnostics, a standalone root
`controllerNodeId` value update from Wake Up Interval Report (`0x84/0x06`)
is metadata only. Validate it as a controller node ID (1-232); never use it
to infer an interval, count a sensor report, or send a response.
Validate Get node IDs as positive safe integers. Keep product
measurement meanings and optional message adapters in the product library/shell;
do not duplicate transport/request handling or broaden one family's decoders
because another family accepts the same command class.
Use its shared `sensorMeasurement` validator with model-scoped unit/bounds
tables; it does not establish unsupported capabilities or reinterpret sensor
IDs.
Use `diagnosticBattery` for raw battery bytes and low-battery flags. Products
without documented readable parameters must show the Read All button and
explicitly refuse the request; never issue an empty successful read or scan IDs.

Door/window drivers additionally include `oa.zwaveContactCommon` from
`drivers/common/oa_zwave_contact_common.groovy`, installed after the sensor
library.
The `oa@fibaro-door-window` shell accepts only the observed
`010F/0701/1001` FGK-10x ZW5 identity, not either conflicting archived-source
fingerprint or FGDW-002. Use explicit Access Control door events 22/23 or typed
Door/Window binary reports (type 10, values 0/255). Do not infer contact from
Basic, untyped Binary Any, legacy alarm bytes, tamper,
idle events or elapsed time. Preserve prior state on ambiguous reports.
Keep contact observation/source timestamps and transition counts; repeated
reports are not extra physical transitions. Tamper clears only on explicit
cover-status idle or an idle event identifying its tamper event, never a timer.
The exact Z-Wave JS Access Control `Opening state` variable uses 0/1 for
closed/open; accept it only with validated root value-update context.
Notification
Get uses the JS API's explicit `notificationType:6` request and its returned
`notificationEvent`; an idle/unknown response (0/254) is not a closed report.
For validated root Notification CC `0x71` Report `0x05` updates with
`property: Access Control` and `propertyKey: unknown`, classify numeric
`newValue: 0` as idle (observed on one device) and `254` as unknown (observed
on two devices). Count the latter as `notificationUnknown`. Neither
value changes contact, tilt, window or tamper state or completes a Refresh.
Other values stay unsupported and the warning includes the raw octet.
Refresh manually requests Access Control and battery only.
Record native Wake-Up and root JSON `cc:132, cmd:7, values:[]` notifications,
the latter enabled only by the contact profile's `emptyWakeUpNotification`.
Other empty envelopes remain invalid. On either supported Wake-Up form, send
at most one secure Battery Get when no valid Battery Report and no previous
Battery Get have been observed in the preceding 24 hours; manual Refresh counts
as a Battery Get for this guard. A missing timestamp is stale; invalid stored
timestamps suppress the read and warn. Valid Battery Reports, including the
low-battery flag, refresh the report timestamp. No other reads, configuration,
queue management or No More Information may be initiated on wake-up; Initialize
remains command-free.
Parameters and association operations remain visible but refused until exact
revision evidence is reviewed; do not copy FGK/FGDW parameter or group lists.
Run the Fibaro contact regression and existing sensor tests after shared
transport changes. Local tests are not proof of live contact or RF reliability.

The Aeotec shells `oa@aeotec-door-window-7` and `oa@aeotec-door-window-7-pro`
accept only `0371/0002/0007` and `0371/0002/000C`, respectively. Decimal
fingerprint fields may be strings or integer values. Both expose typed Sensor
Binary 11 as independent `tilt` active/inactive (255/0), with raw value,
source and observation time; contact never changes tilt or vice versa.
This is the reported logical signal, not a physical angle or inferred window
position; Pro parameter 16 can invert it. Tilt-capable shells also publish
the user-requested derived `windowState`: inactive tilt + closed contact is
`closed`, active tilt + open contact is `tilted`, and inactive tilt + open
contact is `open`. Missing/invalid values or closed contact + active tilt are
`unknown`. Recompute after each accepted contact/tilt report, publish only
changes, preserve both raw signals. Compute from the driver's observed
`state` (`contactObservedState`, `tiltObservedState`) and dedupe against
`state.windowStatePublished`, never against `device.currentValue()`: its cache
lags across rapid sequential reports and suppressed real changes. Keep the
stale-cache regression in the Aeotec 7 test. Do not send commands or change
counters
for this derived state. Untyped binary and Basic are not
contact/tilt evidence. For the Pro only, validated root Z-Wave JS Access
Control updates additionally map `Door state` 5632 (open in regular position)
and 5633 (open in tilt position), plus `Opening state` 2 (tilted), to contact
open. These are decoded value-variable states, not raw Notification event
bytes. Do not synthesize tilt from them; retain independent typed tilt reports.
Unknown codes, other variables and non-root updates must not change contact.
Aeotec tamper uses Home Security event 3 only; an
unqualified idle cannot clear it. Refresh manually requests contact, tamper,
typed tilt and battery; incomplete responses remain explicitly unknown.
Wake-Up may request only a stale battery read under the shared 24-hour guard;
Initialize does not trigger reads, configuration or awake changes.
The Europe simple-7 HTML manual lacks a complete parameter table, but the
user confirmed read-only use of its Alliance-linked manufacturer ZWA008 PDF
on the owned 0002/0007 revision: Read All/Get cover 1-14, groups 1-4.
Retain PDF firmware 1.00 versus observed 1.01, differing EAN, unresolved
product-type scope, conflicting LED parameter 3 and both delay 9/10 labels;
do not infer corrections. Tilt is simple-7 parameter 14, tamper cancellation
11/12, not Pro 15 and 12/13. Never copy the Pro list. At the user's request,
the simple-7 shell offers a default-off per-device acknowledgement of these
source limitations, enabling manual writes for 1, 2, 4-8 and 11-14 within
the PDF's documented sizes and ranges. A separate default-off per-device
experimental opt-in, together with that acknowledgement, permits manual
one-byte parameter 3 test values 0-7 and 16-23 only (combinations of the
published 1, 2, 4 and 16 flags). These values are experimental, not verified
semantics; record read-back and physical observations and restore the original
value after testing. Parameters 9 and 10 and reset 255 stay blocked. The generic
diagnostic shell does not expose this exception. Acknowledgement is not proof
that the PDF applies to the installed revision; never enable it or write on
the user's behalf.
The confirmed Pro manual (ZC12-20060075, firmware 02.00)
documents parameters 1-21, with 22-24 included only after the user enables
`proFirmware2Parameters` for a confirmed installed 2.x firmware. Hubitat
evaluates metadata before `settings` is available, and its save-time access
can throw even with safe navigation (`settings?.x` failed on the hub). Profile
methods called from metadata MUST read settings inside a guarded helper that
falls back to the conservative default; test null and throwing settings.
Firmware 2.02
is observed, not proven equivalent to 02.00. Pro groups are 1-5. Manual
Pro writes permit sensor mode 1 (size 1, values 0-1) and LED indications 4
(size 1, mask 0-7). Parameter 1 was added after inventory 81 read 1=1
(external dry contact) with nothing wired and sent no magnet or tilt reports.
Parameter 4 is the documented combination of contact, wake-up and tamper
LED flags. Tilt calibration 15=2, reset 255 and all other Pro parameters remain
refused; 255 is never read.
Save actual read-backs separately from Hubitat preferences.
Run both Aeotec and Fibaro contact regressions after shared contact changes.

The Sensor 6 shell `oa@aeotec-door-window-6` accepts only ZW112-C
`0086/0002/0070`, using the user-confirmed Alliance ZC10-16010008 and Europe
manual AEOEZW112. Only this profile enables Basic and untyped Sensor Binary
contact decoding; Z-Wave JS value updates label that untyped report as
sensorType 0 or 255 ("Any"). Parameter 1 must have an observed value: 0 maps
255/0 to
open/closed; 1 reverses it. Unknown/invalid polarity or a pending polarity
write must preserve contact and report the limitation as a `deferred` diagnostic
(not unsupported), never assume the default. Z-Wave JS Basic `currentValue`
value updates arrive as cc 32 cmd 1 or 3 (cmd 3 observed on one device) and both
decode through the same polarity; classic BasicReport frames stay rejected.
Typed Access Control events retain their independent meaning. Manual Refresh
requests untyped Sensor Binary and battery, preceded by a read-only parameter 1
Get only while polarity is unknown. Wake-Up may request only a stale battery
read under the shared 24-hour guard; no parameter reads or writes are automatic.
Unsupported value-update diagnostics name cc/cmd/property(/propertyKey) only,
never values.
Read All/Get and manual Set cover only 1, 39, 101, 111 and 121, with the
confirmed sizes/ranges. Group 1 is the sole documented root association group.
The manual labels both configuration lock (1 byte) and reset (4 bytes) as
parameter 252: preserve this conflict and block both reads and writes of 252
and reset 255. Do not guess a corrected number. Parameter 111's timing prose
has unresolved boundary semantics; its read-back is not a confirmed interval.
Run `test/aeotec/oa_aeotec_door_window_6_test.groovy` and the existing Aeotec
7/Pro, Fibaro contact and shared diagnostic regressions after related changes.

Button controllers include `oa.zwaveButtonCommon` from
`drivers/common/oa_zwave_button_common.groovy`, installed after the sensor library.
`oa@aeotec-wallmote-quad` accepts only WallMote Quad ZW130-C `0086/0002/0082`
(ZC10-17035521). Central Scene scenes 1-4 map to buttons 1-4: key 0 pushed,
2 held (repeats suppressed until release) and 1 released. Every report with
integer scene/key publishes raw `buttonRawScene`; specification-style scene
IDs 5-8 (per-button tap/hold numbering) are reported as unsupported without a
button event until a live test confirms the unit's numbering, and other
scenes/keys are invalid. Slides reach only nodes associated in groups 2-9,
never the hub's Central Scene lifeline. Native notifications de-duplicate only
an identical
button/key/sequence; distinct sequence numbers are separate touches even
milliseconds apart, never timing-based duplicates. Z-Wave JS stateless value
notifications (`property: scene`, `propertyKey` `001`-`004`, `value`) reach the
hook only through the profile flag `valueNotifications`; other sensor profiles
keep requiring `newValue`. Swipe/gesture meanings and slow-refresh are not
decoded. Battery accepts only the level byte; charging/isLow and Notification
Power Management (raw `powerManagementEvent`) never change battery state.
Refresh requests battery only and waits for the user-woken device; wake-up
never triggers reads or writes. `numberOfButtons` is published on install or
preference save and before the first button event. Read All/Get cover
documented parameters 1-4 and 39; manual Set allows 1-3 (0-1), 4 (1 or 3) and
39 (5-50), all size 1. Parameter 255 (reset/exclude) and the Z-Wave JS-only
11, 81-84 and 252 are never read or written. Groups 1-9. Run
`groovy tests/drivers/aeotec/oa_aeotec_wallmote_quad_test.groovy`
after sensor/button library changes.

`oa@aeotec-range-extender-6` (`drivers/aeotec/oa_aeotec_range_extender_6.groovy`)
includes only the diagnostics, version and sensor libraries and accepts only
Range Extender 6 ZW117-C15 `0086/0004/0075` (ZC10-16095248 and the
manufacturer manual, page 3). `powerSource` is the product-fixed value `mains`,
published on install or preference save, not an observed report. Refresh sends
only a read-only Version Get and completes on its Version Report; a response
shows the node answered, not repeater traffic quality, and a timeout is
unknown, not offline. No measurements, switch, level or color state are
inferred from its Basic/Switch/Color classes. Read All/Get cover 82, 200, 252
and 254; manual Set allows 82 (size 1, 0-1) and 254 (size 2, 1-32767). Value
0 of 254 stays blocked (documented default 0 versus range 1-32767); partner ID
200 and config lock 252 are read-only; set-only LED test 33 and reset 255 are
never read or written. Group 1 Lifeline only; Node 1 removal stays blocked.
Run `groovy tests/drivers/aeotec/oa_aeotec_range_extender_6_test.groovy`.

`oa@devolo-scene-switch` (`drivers/devolo/oa_devolo_scene_switch.groovy`) accepts
only Devolo MT2652 / DEVE9359 `0175/0100/0101` (ZC10-14090021). The manual does
not number Central Scene scenes, so its `buttonProfile().sceneMap` maps only
scenes confirmed by a live press test. The tap test in pair mode
(parameters 1/2 = 1) confirmed scenes 1, 2, 5, 6 = buttons
1-4; only button 1 hold/release has been observed, so holds of buttons 2-4
remain unconfirmed. Do not change the map without new press-test evidence.
A product `sceneMap` replaces the WallMote identity rule: mapped
scenes with keys 0-2 publish pushed/held/released for the mapped button, while
unmapped scenes and other keys are unsupported. Every valid report updates raw
`buttonRawScene` and the per-`scene/key` counts in `buttonSceneObservations`
(at most 32 keys; duplicates included), which are press-test evidence, not
events. Read All/Get cover 1, 2, 11-14, 21, 22, 25 and 30 (size 1); manual Set
follows the manual's values, but parameter 13 value 6 is a source conflict and
stays unwritable. Groups 1-5. Run
`groovy tests/drivers/devolo/oa_devolo_scene_switch_test.groovy`.
The shared test fixture accepts an optional source transform closure for
driver-variant tests; it never changes driver files.

Meter drivers for Shelly, Aeotec Smart Switch, Devolo, Fibaro and Qubino also
include `oa.zwavePowerCommon` from `drivers/common/oa_zwave_power_common.groovy`;
install this library before saving those drivers. It shares electric meter
scale definitions, finite-value validation and the Meter V4 import Get encoding.
It does not establish product support for a scale: each driver retains its
own accepted types, rates, bounds, extended-scale and endpoint rules. Fibaro
still uses its version-specific Meter V1/V2 requests and Sensor Multilevel
power path; Qubino retains per-endpoint routing and aggregation. Shelly-specific
profiles remain in `oa.shellyPowerCommon`; shared association
diagnostics and explicitly requested parameter writes use `oa.zwaveDiagnostics`.
Preserve existing
commands, event values, descriptions and confirmation behavior. Run the Shelly,
Aeotec Smart Switch, Devolo, Fibaro and Qubino product regression tests.

`lastMessageAt` records entry into `parse`; `lastReportAt`, `lastReportType`
and `reportReceivedAt` record accepted reports and per-measurement receipt
times, even when the value is unchanged. Timestamps use explicit UTC offsets.
Do not infer offline status from an unchanged value or an old event date.
Every driver publishes `lastMessageAt`, `lastReportAt`, `lastReportType`,
`reportReceivedAt` and `diagnosticCounters` at most once per attribute per
60 s (fixed in `oa.zwaveDiagnostics`, no per-driver override and no catch-up
job) to reduce hub/integration load; exact latest values stay in state
(`diagnosticLastMessageAt`, `diagnosticLastReport`, `diagnosticReportTimes`,
`diagnosticCounters`), so attributes may lag until the next frame after the
interval. Measurement, status and `diagnosticLastIssue` events are never
throttled; the manual counter reset publishes immediately.
Failed-node handling is opt-in through optional `diagnosticHealthTracking()`
returning true; only listening/FLiRS nodes may opt in (`oa.zwavePowerCommon`,
`oa.zwaveLightingCommon`, Steinel L810, both MCOHome drivers, Aeotec radiator
thermostat and Range Extender 6), never battery sleepers. Opted-in drivers add
`healthStatus`/`healthDetail` and **Diag Health: Retry**. Five consecutive
health-counted `switch`/`refresh` request timeouts mark
`healthStatus: offline`; this is a driver inference, not the controller's
node state. Thermostat setpoint confirmation timeouts do not count. While offline,
`diagnosticStartRequest` refuses `switch`/`refresh` (and lighting color/scene
writes) with an explicit `Blocked:` status and sends no frame; every
`switch` caller MUST return early when it returns false. A read-only Refresh
probe runs every 600 s (restored by Initialize) or on Retry; any received frame
restores `online` and cancels the probe. Parameter, association, version and
wake-up diagnostics are not counted or blocked. The vendored HA Hubitat
integration does not expose these attributes, so HA automations cannot
condition on them.
`diagnosticCounters` counts messages, accepted reports, unsupported messages,
malformed messages, invalid values and reported low-battery flags; these are
parser observations, not RF loss statistics. `diagnosticLastIssue` exposes the
latest input issue or reported low-battery flag. **Diag Counters: Reset
Unsupported**
sets only the current device's unsupported count to zero and publishes the
updated
counter attribute. It does not send Z-Wave commands or clear other counters,
the last issue, warning throttles, observations, events or device state.
Do not log raw payloads or secret values through this layer.

All `oa@` drivers passively record validated Notification `alarmType` and
`alarmLevel` JSON value updates and Get response fields in the
`legacyAlarmObservations` attribute,
keyed by endpoint and field, each with its own raw byte and UTC observation
time. Native root Notification V3 reports also record present legacy fields;
Steinel and Qubino additionally record valid multi-channel endpoints.
The diagnostic decoder's V3 leading fields do not establish the installed CC
version. Independent updates do not establish
an atomic type/level pair. Nonzero values increment `legacyAlarm` diagnostics
and warn that their meaning is unknown; zero does not establish that an alarm
is clear. Missing, malformed or unsupported messages never invent values,
clear a sensor, or alter existing smoke/motion processing. This passive
observer neither requests reports nor establishes that a device supports the
legacy fields. Full payloads and unrelated fields must not be logged.

Debug is off by default. **Diag Logging: Start** enables it for ten minutes,
with both an expiry check and a local stop job; **Diag Logging: Stop** disables
it immediately. Repeated parser warnings are limited to one per minute per
category while counters and the last issue still update. Manual refusals and
operation timeouts remain explicit warnings.

Every `oa@` driver MUST declare capability `Initialize` through
`oa.zwaveDiagnostics` and use its shared `initialize()` handler. On hub startup
or explicit initialization, clear pending parameter reads/writes, Refresh,
Version and switch confirmations, lighting color/effect/scene confirmations,
and diagnostic-driver switch/color/discovery/association-report locks. Cancel
only their timeout jobs, mark interrupted operations as unknown with explicit
warnings and existing status/finished attributes, and retain observations,
partial snapshots, counters, preferences and unrelated scheduled jobs.
Never retry commands, query devices, change settings or declare success during
recovery. Product libraries must retain this shared handler rather than
overriding it. The shared handler may invoke an optional `productInitialize()`
hook after clearing interrupted operations, detecting its absence only by
catching `MissingMethodException` for that method name (the Hubitat sandbox
does not permit `metaClass` checks). Hooks must not send commands during
initialization; the explicitly enabled Aeotec USB motion recovery below and
the Aeotec/ABUS bulb, Steinel L 810 and plug/relay startup state reads may
schedule a delayed read.
Every driver including `oa.zwavePowerCommon` (Aeotec Smart Switch, Devolo,
Fibaro Smart Plug, Qubino Smart Plug and Flush 2 Relays, Shelly Wave 1PM and
PM Mini) uses its `productInitialize()` hook: when the exact fingerprint is
verified, it schedules one existing read-only Refresh (switch and meter Gets
only) 420-479 seconds (7-8 minutes) after hub start/Initialize, staggered by
device network ID through the shared `diagnosticStartupReadDelaySeconds()`,
through the pending-Refresh guard. Hubitat dropped replies for minutes after
restarts (2026-12-06..09: RF replies arrived, `parse()` was not called), so do
not shorten this delay without new capture evidence. Preference
`startupRefreshEnabled` defaults
On; an explicitly saved Off or an unverified identity schedules nothing. Do not
add switch commands, parameter reads, retries or additional measurements to
this startup read. Power-library drivers must not define their own
`productInitialize()`. Other
drivers retain command-free recovery.
The separate Z-Wave Log Capture driver retains its existing
restart handler, which ends interrupted captures explicitly and releases its
active-capture lock. Updating a Hubitat library alone does not replace already
compiled drivers: users must re-save dependent drivers before relying on the
startup handler. Test recovery with persisted locks and missing timeout jobs,
repeated initialization and a subsequent explicit operation.

The user-approved Devolo MT02792 `0175/0001/0012` exception provides
`pollingEnabled` (**Enable polling**, default On) and
`pollingIntervalSeconds` (default 90, whole seconds from 30 up to 2147483647).
Each polling cycle uses the existing Refresh: relay-state Get, Meter V4 import
power Get and energy Get, securely encapsulated and spaced one second apart.
Retain the pending-Refresh guard and explicit incomplete/timeout diagnostics;
never fabricate values, overlap a pending Refresh or add rapid retries.
Install/preference updates replace only `devoloPoll`; hub initialization
reschedules it through the optional `powerPollingInitialize()` hook in
`oa.zwavePowerCommon`, independently of `startupRefreshEnabled`. Other power
drivers have no hook and retain their one-time startup behavior. Detect an
absent hook only with `MissingMethodException` for that exact method name.
Disabled polling cancels only its own job; invalid periods and unknown
fingerprints stop polling with explicit diagnostics. Its
`schedulerPoll(leaseSeconds)` (whole 30-86400) renews
`state.schedulerLeaseUntil`, checks the instance's `pollingIntervalSeconds`
and sends the same Refresh only when its device-specific period is due.
`state.devoloPollDue` advances by whole periods after a successful request.
While the lease is valid, `devoloPoll` stays scheduled but does not send; expiry
resumes driver polling with a warning. A not-due period, invalid lease,
disabled/invalid polling or a pending Refresh publishes a final `Skipped:`
`refreshStatus`; never overlap a pending Refresh. Saving preferences,
initialization and polling MUST NOT write parameters or associations. Reporting
parameters 1/2 at raw maximum 32767 (two bytes) and removal of the controller
from group 1 are separate user-performed actions; retain parameter 2's unit
conflict. Only this exact fingerprint's approved profile sets
`controllerRemovalAllowed: true`, allowing the user-invoked **Diag Association:
Remove** of Node 1 from any of its verified groups (currently only group 1);
unverified groups and invalid nodes remain refused. The MCOHome CO2
`015F/0902/5102` profile has the same approval for its only verified group 1
(the units report one grouping; group 2 from the older manual is not read or
changed, since its earlier answers echoed group 1); all other
drivers keep the Node 1 removal prohibition. Never remove or re-add it
automatically.
Removing lifeline membership can also remove switch/alarm/reset notifications;
polling restores only requested relay/meter observations, not those alarms.

Refresh, Version and switch commands track separate pending operations,
requested/finished timestamps and partial/complete/timeout statuses. Reject
duplicate pending Refresh/Version requests; the latest explicit switch request
replaces its previous confirmation target. A switch command completes only
after the requested state is reported. An unrelated or late report must not
reopen a finished operation. A report observed during a request is not proof
that the request caused it; protocol acknowledgements and actual device state
are distinct. Do not add retries or background polling except the explicitly
approved Devolo polling above; the single documented startup state read per
eligible driver is not polling.

`parameterObservedAt` records each parameter's receipt time.
`parameterSnapshot` contains only values and observation timestamps from the
current Read All session, with its `startedAt`; clear it when starting a new
session while keeping individual last-known attributes. Record read started/
finished timestamps and retain existing incomplete/missing-ID statuses.
Never use a prior complete snapshot as proof of current configuration.
Run `groovy tests/drivers/common/zwave_diagnostics_test.groovy`
and all affected product runners after changing this contract.

Fibaro's observed watts arrive as Sensor Multilevel Power (type 4, scale 0);
energy also arrives as Meter kWh. Preserve both paths. Decode a delivered
CRC16 wrapper with `zwave.getCommand(commandClass, command, data, version)`,
choosing the inner class's decoder version; CRC16 has no
`encapsulatedCommand(Map)` API. The V5 Sensor Multilevel decoder for shared
leading report fields does not establish a 1001 device's installed CC version.
Reject non-finite measurements. Refresh explicitly requests sensor watts as
well as the version-aware meter reads. If it first needs Meter CC version,
dispatch the secure Meter Gets explicitly with `diagnosticSendZwave` only once,
while that Refresh is still waiting and the version is supported. A version
report outside that wait may update the capability cache but must not issue
Meter Gets. Do not depend on returning the follow-up frames from `parse()`.
Meter V2 Get encodes its two-bit scale in bits 3-4: W is `0x10`, kWh is
`0x00`. Keep reserved bits clear; V2 has no V4 rate selector. Verify command
properties against firmware-bundled Hubitat API documentation and wire
semantics, not only permissive test doubles.
Native command fields commonly use `Short`: normalize validated numeric IDs
before map/list lookup, and compare numeric enum values without Java
type-sensitive membership checks. Do not truncate fractional/overflowing JSON
IDs. Test doubles must preserve real field names/types: Switch Binary V1 Report
uses `value`, not `switchValue`; Notification V3 uses `eventParameter`
(`List<Short>`), not `eventParameters`.

Native Supervision handlers MUST return Success only for an accepted inner
command, Fail for malformed/invalid input and No Support for unsupported
commands. Do not decide success from whether the attribute changed, and do
not emit a second acknowledgement for a wrapper already handled by Z-Wave JS.

## Steinel L 810 outdoor light

`drivers/steinel/oa_steinel_l810.groovy` uses the shared diagnostics, version and
sensor libraries. The user confirmed the
[Alliance
listing](https://products.z-wavealliance.org/z-wave-product/l-810-led-ihf-z-wave/)
and [Z-Wave Europe
manual](https://manuals.zwave.eu/backend/make.php?lang=en&sku=STEEL810&cert=ZC10-17045557&type=mini).
The listing's linked manufacturer manual identifies root 0, lamp 1, motion 2
and ambient light 3 for exact fingerprint `0271/0001/1A75`. Root and matching
endpoint reports alone may update the corresponding state. Do not treat Basic
Set, an unrelated endpoint, an unscoped idle notification, or illuminance as
motion. Home Security event 8 is active; event 0 clears it only when its event
parameter explicitly names 8. The specific Z-Wave JS Motion sensor status
property may report 0 for idle. No software motion-clear timer is used.
Preserve the device's system hardware/software failure notifications separately.

Expose ordinary manual dimming and the guarded manual diagnostics above; never
automatically write configuration, change associations or poll on its own.
Periodic lamp-level reads run only through `oa@queryscheduler` (`schedulerPoll`,
see that section). The local `selfReportStatus` check runs at the configured
silence deadline even when the scheduler is absent or polling is disabled.
Only the scheduler can send fallback illuminance Gets. On a silence
transition, include the last scheduler invocation (or that none has been
observed); a callback is not proof that a read was sent. The only other
automatic query is one read-only startup
Refresh after hub start/Initialize,
420-479 seconds later (shared startup delay), staggered by device network ID:
lamp level Get, scale-less
illuminance Get and the motion-only Notification Get (type 7, event 8), through
the identity and pending-Refresh guards. This is its restart motion
resynchronization; a previously completed Refresh received all three reports.
Preference `startupRefreshEnabled` defaults On; an explicitly saved Off
schedules nothing. Never switch, retry, synthesize inactivity or infer state;
missing responses remain unknown. No stale-motion timer recovery is added
because the lamp exposes no observed motion timeout (parameter 1 is light
duration). Read only
parameters 1-4, 6, 8-16 documented in the confirmed manual; do not infer
installed values, sizes, or source defaults. Third-party OpenZWave describes
parameter 5 and has conflicting defaults; it does not establish support here.
Refresh requests lamp, illuminance and motion and reports missing responses as
unknown. Its illuminance Get requests sensor type 3 without specifying a scale;
publish only a supported scale actually returned. The lamp may withhold an old
lux reading while continuously lit;
receipt time is not proof of measurement time. Published group 3 notifications
have night/motion-enable restrictions, while the manufacturer describes
lifeline reports separately; do not change associations to fix reporting.
The manual `Diag Illuminance: Get With Scale` requests sensor type 3 without
a requested scale for the verified fingerprint only. With diagnostic logging
enabled, accepted structured root or illuminance-endpoint Get responses show
their returned value and scale. Do not infer the result from a missing response.
Local tests do not establish device behavior. Validate switching, dimming,
motion and illuminance manually after user-controlled driver installation.
Run `groovy tests/drivers/steinel/oa_steinel_l810_test.groovy`.
The Steinel driver uses Hubitat `singleThreaded: true` to serialize top-level
calls and preserve diagnostic request/parameter state across simultaneous
reports; local tests cannot prove hub scheduling. Z-Wave JS Multilevel Switch
`targetValue` and `duration` updates at the lamp/root are auxiliary, never
current state or Refresh confirmation. Unknown updates still raise diagnostics.
Notification `alarmType` and `alarmLevel` are recorded by shared passive
diagnostics, never used to infer motion; other shapes remain unhandled.
Opt-in diagnostic logging identifies unhandled Steinel JSON by bounded command
class, endpoint, allowlisted field names (including Notification `alarmType`
and `alarmLevel`), and value/response types without logging raw values or
arbitrary field names. It distinguishes illuminance Get arguments `[3]` and
`[3,1]`; unknown notifications remain unhandled and never imply motion.

## Aeotec USB motion drivers

Use separate `oa@aeotec-multisensor-6` and `oa@aeotec-multisensor-7` shells
under
`drivers/aeotec/`, sharing `oa.aeotecMotionCommon` from
`oa_aeotec_motion_common.groovy`. Exact fingerprints are `0086/0002/0064`
(European ZW100-C, existing authoritative wiki profile) and `0371/0002/0018`
(European ZWA024-C). MSR takes priority; decimal Hubitat manufacturer/type/ID
fields are an explicit fallback. Unknown/mismatched identities must refuse
Refresh/Read All and ignore telemetry with a visible diagnostic issue.
Do not expand to another revision or model from its name alone.

The user confirmed the MultiSensor 7
[Alliance listing
ZC12-20120147](https://products.z-wavealliance.org/z-wave-product/multisensor-7-2/)
and the separate
[Z-Wave Europe
manual](https://manual.zwave.eu/backend/make.php?lang=en&sku=AEOEZWA024&cert=ZC12-20120147).
The certification's HW 1 / FW 1.01 is not installed FW 1.06 evidence.
Use only the manual's listed parameter IDs for Configuration Gets;
it omits parameter 56. Preserve its text/table contradictions rather than
inventing ranges or meanings. New source approval does not migrate wiki
products, fingerprints or observations or create a new authoritative profile.

MultiSensor 6 parameters 100, 110 and 255 are write-only reset triggers;
FW 1.13 (device 564) gave no Configuration Report for them. Exclude them from
the
`oa@aeotec-multisensor-6` and `oa@zwave-diag` read lists, and never add
them as writes. The MultiSensor 7 manual lists no such parameters.

Manual Set permits MultiSensor 6 parameters 2, 3, 5, 8, 39, 40, 42-46,
48, 51, 52, 55, 58, 60, 64, 101-103, 111-113, 202 and 203. It permits
MultiSensor 7 parameters 3 (guarded below), 4, 5, 7, 9, 11-14, 16, 18, 21,
39-46, 48-55,
57-60, 64, 81-90, 101-103, 111-113 and 201-204. Enforce each manual's
exact size and ranges. On both models 101-103 allow only combinations of
bits 1, 16, 32, 64 and 128, including zero; their sizes differ (four bytes
for 6, one for 7). MultiSensor 7 parameter 45 accepts only 60-65535,
the documented range valid on either battery or USB. MultiSensor 7
parameter 2 remains blocked because its documented range conflicts.
Parameter 3 permits two-byte values 30-3600 only through a manual Set guard:
first request fresh parameter 2, accept an integer 30-3600 strictly below
the requested parameter 3 within 30 seconds, then send Set 3 followed by
Get 3 after three seconds and the normal confirmation timeout. Cached
observations cannot authorize a write. Invalid, unsafe, late or missing
reports, identity changes and Initialize must not send Set; parameter 2
must never be written by this guard. Its response-driven continuation belongs
only to that explicit manual operation, not automatic background configuration.
Preserve the source conflict. Other conflicted, ambiguous,
read-only, reset and lock parameters remain blocked. Manual source firmware
does not establish the behavior of the installed firmware; read-back does not
prove the intended behavior. Keep reset, on/off, automatic configuration,
unconditional polling and software motion-clear timers out of these drivers.
Guarded manual
association diagnostics use only each model's confirmed association groups.
USB-powered units need no driver-created sleeping/wake-up queue or interval
writes. MultiSensor 6 accepts valid root Z-Wave JS `wakeUpInterval` updates
as debug-only metadata, with no state publication, motion recovery
completion, or commands. Invalid interval updates remain diagnostics.
A Battery Report does not establish the power source. Decode power
only from observed parameter 9 on model 6 (0 or 2 USB, 256/257 battery) or
parameter
10 on model 7 (1 USB, 0 battery); omit unknown modes, preserving raw
observations.
Model 6 raw 2 (`0x0002`) is the USB/always-awake extension recorded by
[Z-Wave JS #3688](https://github.com/zwave-js/zwave-js/pull/3688) for firmware
1.13; its manufacturer attribution is secondhand and the published engineering
sheet omits that low-byte state. Preserve that provenance. Map only the exact
observed value; do not extend it to model 7, arbitrary byte combinations, or
claims about actually verified listening/routing behavior. Parameter 9 stays
read-only and its raw value must remain unchanged.

All motion-sensor drivers, including future integrations and MCOHome A8-9,
must support the same guarded stale-motion recovery and restart
resynchronization
when the exact product has a validated read-only query for current motion.
Expose a per-device recovery preference, default On for eligible devices while
respecting an explicitly saved Off; unsupported identity, power/sleep state or
query semantics must block the query visibly rather than guess. Use a
motion-only read, accept only a product-validated active/inactive response, and
clear stale motion only on an actual inactive report. A timeout may warn and
retry later but must never synthesize inactivity. Periodic-report configuration
and live parameter changes are separate: never enable them or change settings
as part of recovery. Existing full Refresh commands are not automatically safe
recovery queries; implement and validate a motion-only path per product. If safe
recovery is technically unsupported, document the specific limitation instead
of adding a timer-based fallback.

Store the exact battery byte in `batteryReportValue`; 255 is a low-battery
flag, not a measured percentage. Preserve the previous percentage on that
flag and log it explicitly instead of inventing a 1% or 0% reading.

The user-approved `motionRecoveryEnabled` preference defaults to true.
Metadata and power-source checks MUST read only stored states
(`getCurrentStates()`), never `device.currentValue()` for a possibly missing
attribute: on a freshly included, stateless device a miss leaves a null
`currentStates` placeholder that breaks the Hubitat device page ("Internal
error occurred"). The first parse or Initialize removes such a `powerSource`
placeholder once without inventing a value; USB/battery stays unknown until
parameter 9 is reported.
Hubitat's sandbox compiler (SecureASTCustomizerHub) throws a
NullPointerException
during canonicalization on zero-parameter closures (`{ -> ... }`) inside maps,
which breaks the driver editor and every driver including the library. Declare
at
least one parameter (for example `{ description -> ... }`) in driver/library
code.
An unset preference also means enabled; preserve an explicitly saved false.
Only exact-fingerprint MultiSensor 6/7 units with observed `powerSource: mains`
and a valid observed parameter 3 may send automatic motion-only Binary Sensor
Gets. Enabling/saving preferences or Initialize schedules one read after
30 seconds; initialization itself sends nothing and preserves last-known state.
Every accepted active report restarts a check after parameter 3 plus 30 seconds;
an inactive report cancels it. Climate/tamper reports cannot postpone recovery
or establish motion. Active responses rearm the check; a missing motion response
after 30 seconds must warn visibly, retain motion unchanged and retry no sooner
than ten minutes (or the longer configured timeout plus grace). Never declare
inactive on elapsed time, reset the device, write parameters/associations, or
query battery/unknown-power or mismatched devices. Disabling the preference
cancels only recovery jobs. A restart schedules resynchronization even when the
stored motion is inactive/unknown; successful inactive observation ends polling.
An HA-only stale state with correct Hubitat motion remains an integration issue,
not evidence permitting fabricated motion events. Library updates require
re-saving the dependent driver shells. Recovery defaults on for eligible USB
units; a previously saved Off remains Off. Run MultiSensor and shared
diagnostics regressions.
Apply this same recovery contract to every future motion sensor driver, not
only Aeotec: add product-specific identity, power/sleep and response guards,
motion-only restart/read behavior, visible unconfirmed status, and regression
coverage. Recovery may default On only where the product-specific query is
validated and safe; preserve a user's explicit Off.

Model 6 may decode documented Basic Set 0/255 and untyped Sensor Binary motion;
model 7 MUST NOT treat Basic Set or untyped binary values as motion because its
climate/association commands may use the same class or inverted values.
Typed binary motion is sensor type 12 with only known active/inactive values.
Home Security motion events 7/8 indicate active; an idle event clears only
the event named in its event parameters. Never let tamper/vibration clearing,
empty idle parameters or unrelated alarms clear motion. Preserve unknown state.
Z-Wave JS property updates require matching root endpoint/class and sensor
metadata or the exact Home Security/Motion sensor status key.
Stateful Home Security `Cover status` updates additionally require
`ccSpecific.notificationType: 7`: value 3 uses the existing tamper-detected
handler and auto-clear delay, while value 0 clears tamper and cancels that
timer without clearing motion. Reject other values, types and endpoints.
Typed Get responses use the requested sensor type, actual returned scale, and a
Boolean
binary response; do not invent response shapes from encrypted RF captures.
The manual `Diag Temperature: Get With Scale` command requests sensor type 1
without a requested scale to investigate its response; it does not change
device settings. Diagnostic logging shows the returned value and scale when
the response contains both. Missing responses remain unknown.
MultiSensor 6 Refresh uses this same request for temperature, preserving the
unit actually returned; MultiSensor 7 retains its existing Refresh request.

Preserve explicit Celsius/Fahrenheit units; accept only lux, relative humidity
percent and UV index scales for the respective attributes. Reject non-finite,
out-of-range humidity and negative lux/UV readings. V5/V3 native decoders use
shared leading fields from newer Sensor Multilevel/Notification reports; they
do not claim full V11/V8 coverage or installed-firmware validation.
Run `groovy tests/drivers/aeotec/oa_aeotec_multisensor_test.groovy`
for both models alongside all other device-driver regressions.

## MCOHome A8-9 read-only driver

`drivers/mcohome/oa_mcohome_a8_9.groovy` defines `oa@mcohome-a8-9` and shares
`oa.zwaveSensorCommon`; it has no Configuration capability or parameter writes.
Match only owned fingerprint `015F/A803/1352`, including decimal Device Data
fallback. The maintainer owns one old and two new A8-9 versions. Do not infer
firmware-specific
behavior or identifiers from that distinction.

The user approved the official
[Alliance A8-9
listing](https://products.z-wavealliance.org/z-wave-product/9-in-1-multi-sensor/)
and separately its
[Z-Wave Europe
manual](https://manual.zwave.eu/backend/make.php?lang=en&sku=A8-9&cert=ZC10-19086697)
and [linked manufacturer
PDF](https://products.z-wavealliance.org/wp-content/uploads/products/52062/A8-9.pdf).
Keep discrepancies explicit: these sources describe KR `015F/A803/135A`,
certification `ZC10-19086697`, HW255/FW6.00, not the owned EU `1352` units.
The PDF's Lifeline table specifies Sensor Multilevel V5, while the catalogue
lists V10. Using stable V5 fields is not full V10 or installed-version
validation.

The A8-9 PIR adapter uses its General purpose multilevel reports (type 2),
only documented 0/1 states and standard scales 0/1. Preserve raw values/scales
in `pirReportValue`/`pirReportScale`; other values must not change motion.
Publish those raw attributes only when their value or scale changes; state
keeps the latest report.
This is an A8-9-specific adapter, not a generic General purpose-to-motion rule.
Do not interpret Basic, Binary Sensor, Home Security notifications or unrelated
smoke/environment reports as A8-9 motion.
**Motion hold timeout** (`motionTimeoutSeconds`, default 120, whole seconds
1-86400) is a local hold: the first PIR 1 report publishes `motion: active`
once; repeated PIR 1 reports only extend `state.mcohomeMotionDeadline` without
new motion events or rescheduling. The single `mcohomeMotionTimeout` callback
re-arms for the remaining time and publishes `inactive` only after the hold
expires; PIR 0 and invalid reports never shorten it. This clears motion
locally from the absence of reports, not from a device report.
Future A8-9 work must add guarded motion-only stale-state recovery and startup
resynchronization using a type-2 read only after its query/response semantics
are validated for the owned 1352 fingerprint; the existing full Refresh's
type-2 request is not sufficient proof. Do not broaden full Refresh or change
parameter 11 to implement recovery. Keep recovery On by default only when the
exact identity and safe query conditions are established, retain explicit user
Off, and never clear motion without a real type-2 value/scale report.
The secured 2026-11-20 capture does not validate inner A8-9 PIR payloads;
manual live motion validation remains required.

Association Count and Read are enabled for the owned `1352` fingerprint and
only Lifeline group 1 (maximum 1 node), as documented by the Europe manual and
the Z-Wave JS device file that lists `1352`. The profile's
`associationReadOnly` flag refuses Add/Remove so the hub Lifeline cannot be
changed from the driver; other groups and fingerprints remain refused.

Read parameters 1-18, 47 and 50-56 only. Parameter 8 controls change reports
and 11 periodic PIR reports; read their actual values, never apply defaults or
enable reporting automatically. Record absent responses as unknown.
The approved manufacturer manual documents periodic timers 10-18 for all
nine sensors (0 disables; 35-32767 seconds), so do not add duplicate
CO2-style polling on the assumption that periodic reporting is unsupported.
EU installed-revision applicability remains unverified. Explicit-scale
Refresh Gets accept Hubitat scalar responses using the requested scale;
`Diag Motion: Get` instead requests type 2 without a scale and requires the
returned value and scale. This manual read sends no configuration and schedules
no recovery: validate active/inactive replies on the owned units before
enabling automatic motion recovery. Never fabricate inactivity on timeout.
The future alarm-packet suppression task lives in the maintainer's private
backlog and
must wait for asset registration, source/current-value review and specific
user approval. Never suppress PIR or ABUS smoke alarms as part of that task.

Keep reported units intact, including C/F, lux, humidity %, CO2 ppm, VOC ppm
versus mol/m3, and noise dB/dBA. Do not relabel particulate matter 1 as PM2.5:
the Alliance sensor list and advertised PM2.5 description differ; expose
distinct `pm1`/`pm25` readings only when actually reported. Smoke density
(type `0x37`, scale 0) keeps its raw `smokeDensity` measurement (0-100). At the
user's request, its documented 0/1 smoke state also publishes `SmokeDetector`
`smoke` as `clear`/`detected`; any other value or scale never changes `smoke`.
This A8-9 adapter supplements, never replaces, dedicated smoke alarms. Do not
calculate
an air-quality index or convert ppm to ppb from descriptive specifications.
Run the MCOHome runner at `test/mcohome/oa_mcohome_a8_9_test.groovy`,
both Aeotec motion regressions and the shared diagnostics tests after changes.

## Aeotec and ABUS RGBWW lamp drivers

`drivers/aeotec/oa_aeotec_bulb.groovy` and
`drivers/abus/oa_abus_bulb.groovy` share `oa.zwaveLightingCommon` from
`drivers/common/oa_zwave_lighting_common.groovy`, after diagnostics, version and
sensor transport libraries. Match only ZWA002 `0371/0003/0002` or SHLM10000
`0403/0003/0001` respectively. Preserve the existing standalone diagnostic
driver's explicit calibration controls. The new ZWA002 driver permits the
guarded manual parameter writes listed above and the experimental effect
presets below; ABUS parameter 255 is reset and must remain refused.

The ZWA002 source remains its authoritative wiki profile. The user separately
confirmed the [ABUS Alliance
listing](https://products.z-wavealliance.org/z-wave-product/abus-z-wave-led-rgbw-lampe/),
[Europe
manual](https://manual.zwave.eu/backend/make.php?lang=en&sku=SHLM10000&cert=ZC10-18106286)
and [linked manufacturer
PDF](https://products.z-wavealliance.org/wp-content/uploads/products/51840/Anleitung%20SHLM100x0%20EN.pdf).
The source is EU SHLM10000 HW255/FW2.23; One unit displays cached FW2.25.
Do not treat cached versions or source approval as fresh installed-version
proof.
Read only ZWA002 parameters 1-4, 16, 80-82; parameter 3's encoding conflict
remains unresolved. For SHLM10000, the older Alliance-linked manual v1.0 and
Europe summary omit parameter 1. The manufacturer manual v1.3,
[page
9](https://opensmarthouse.org/zwavedatabase/1183/reference/ABUS-SHLM100x0-BDA-EN-1-3.pdf),
documents parameter 1 (one byte, Temperature of NTC) as read-only. Read All/Get
may request only 1 for exact fingerprint `0403/0003/0001`; publish the raw
integer, not ambient temperature, degrees, or an inferred scale/default.
This does not prove that every firmware responds. Parameter 255 is write-only
reset, not an ordinary setting; all ABUS bulb parameter writes and Get 255
remain refused. Never copy Aeotec animation/effect parameters to ABUS.

Both lamps expose five raw channels (warm/cold white, R/G/B), observed
RGB/White/Mixed/Off mode, manual Refresh/Color Get, on/off/level and RGB/white
commands. After hub start/Initialize, both bulb drivers schedule one read-only
Refresh (level Get plus five color Gets) 420-479 seconds later (shared startup
delay), staggered by device network ID, through the existing identity and
pending-Refresh guards.
The per-device preference `startupRefreshEnabled` defaults On and an explicitly
saved Off schedules nothing. Never send Set/switch commands, retry, or infer a
state from the startup read; keep last-known values until actual reports. The
ABUS SHLM10000 additionally exposes ColorTemperature using the
manual's 2700-6500 K range and warm/cold channel mixing; this mapping is
approximate and uncalibrated. Publish `colorMode` `CT` only with the
ColorTemperature capability, because the HA Hubitat integration maps `CT` to
Kelvin color temperature and rejects state updates when that capability is
missing. Install or update renames a stored unsupported `CT` to `White` without
device commands. The Aeotec ZWA002 remains without ColorTemperature support.
Standard ColorControl uses Hubitat `colorUtils.hsvToRGB`/`rgbToHSV`
with hue/saturation/value percentages, not degrees or `java.awt` on the hub.
Both expose **Scene: Select** and a `scene` selection with `Nachtlicht`,
`Konzentration`, `Hell` and `Effect`. Default selection is `Konzentration`;
installing or updating never applies it or sends device commands. Explicit
`Nachtlicht` selects warm white at 1%, `Konzentration` cold white at 100%,
and `Hell` warm white at 100%, using full raw white channel levels and zero
RGB. These are approximate choices, not calibrated Philips Hue colors.
Selecting `Effect` only selects that mode; it does not start an effect. ABUS
still has no verified effect list. Selecting a static ZWA002 scene explicitly
also requests parameter 1 = 0 to disable animation. Scene status reports
matched, different or incomplete parameter/channel/level observations, never
asserting appearance or causality. Use Hubitat's last known level, including
when the switch is off, without claiming it is a fresh measurement. When the
target is lower, send brightness first and wait for its transition before
changing color. When higher or equal, send color first, then brightness; if
the level is unknown, warn and use color first. Disable animation first on
ZWA002. Send all writes before requesting the parameter, brightness and five
color reports, retaining at least one-second command spacing.
Do not treat a request as a confirmation. Block overlapping scene and lighting
operations; do not apply a scene automatically after installation.
When a previously interrupted Refresh still blocks scene selection, expire it
only if its recorded UTC start is older than its normal timeout plus five
seconds; report the missing data as timed out. A missing, malformed or
non-expired start time must remain blocked, not guessed. Show the refusal in
`sceneStatus` as well as the log. This recovery sends no device command.
Publish hue, saturation and hex color only from observed pure RGB state;
set `color` to `unknown` when the last reported complete channel state is
white, mixed or all-zero rather than retaining a misleading RGB value.
For ZWA002 only, expose the Hubitat LightEffects capability with the six
system-driver effect names and their observed presets. Explicit user commands
are experimental: the 2026-11-27 LC-0 capture showed the system driver sending
parameter 3 as four bytes, despite the manual's unresolved size/range conflict;
the lamp later reported 6000. Do not treat this as a correction to the source or
allow arbitrary parameter 3 writes. Match only the observed preset values and
order; random presets leave parameter 4 unchanged, as in the capture, so the
actual color set may depend on its previous value. Read parameters 1-4 after
each request and show matched, different or incomplete status; do not publish
the requested effect as confirmed before read-back or claim it is visible.
Also request a multilevel switch report after the effect writes; do not
optimistically change the switch state.
Populate the catalog on driver installation/update without device commands.
Unknown identity, invalid effect numbers, concurrent parameter operations
and unknown next/previous position must fail explicitly. Preserve raw
observations and report invalid modes. SHLM10000 has no verified effect list;
do not fabricate one.
Do not claim an exact Kelvin value from white levels or calibration settings.
For ABUS, derive the reported colorTemperature estimate from observed white
channel ratios and label it uncalibrated; never present it as a measured value.
Its setColorTemperature command maps Kelvin to warm/cold channels and supports
an optional brightness transition, but a color-mix transition is unsupported.
Do not send commands or publish optimistic states on install/preferences.
Read back all five channels after a color command, reporting matched,
different or incomplete values. Level completion must match the requested
level, not merely an on-state; map Hubitat 100% to protocol 99 and back.
On restores the prior level through protocol 255 without inventing that level.
Both lamp drivers provide separate On and Off transition preferences in whole
seconds from 0 to 127, defaulting to 1 second On and 10 seconds Off; preference
changes send no commands, and existing explicit settings remain unchanged.
The On preference also applies to static scenes and to nonzero `setLevel`
without an explicit duration; the Off preference applies to zero `setLevel`.
An explicit `setLevel` duration overrides the preference. A scene changes
brightness over that duration but does not claim a calibrated color fade.
Request level and scene read-backs after the transition and color write, and
extend their timeouts accordingly; ignore scene and color confirmation
observations until both writes and the transition have been scheduled.
Actual device timing remains subject to manual verification. HA's existing
Hubitat light adapter forwards an explicit transition for off and for on with
brightness, but not for on without brightness or for RGB color commands.
Received on indications of 255 update switch only, retaining last-known level.
Get responses use `response.currentValue`; target updates are not current state.
Native V1 Switch Color Report uses `colorComponentId` and `value`.
Run `test/common/oa_zwave_lighting_test.groovy` for both shells.

## ABUS SHRM10000 smoke observer

`drivers/abus/oa_abus_smoke.groovy` uses the four shared
diagnostics/version/sensor/Wake-Up
libraries and only fingerprint `0403/0002/0003`. The user separately confirmed
the [Alliance
listing](https://products.z-wavealliance.org/z-wave-product/abus-z-wave-smoke-detector/),
[Europe
manual](https://manual.zwave.eu/backend/make.php?lang=en&sku=SHRM10000&cert=ZC10-18096244)
and [manufacturer
PDF](https://products.z-wavealliance.org/wp-content/uploads/products/51792/Anleitung%20SHRM10000%20EN.pdf).
These identify EU HW255/FW3.01 and Notification V8. Keep the source discrepancy:
association text describes Binary Sensor reports, but the supported-class list
omits Binary Sensor. V3 notification decoding uses only stable leading fields.
Neither source lists the Configuration command class, so the driver exposes no
readable or writable parameters; Get/Set/Read All must stay refused. Association
Count/Read/Add/Remove are limited to documented groups 1-3 (5 nodes each), and
controller Node 1 stays protected from removal. Before Read/Add/Remove,
require a successful **Diag Association: Count** on that unit and restrict
groups to the intersection of 1-3 and its reported count. One unit reports
only two groups; its group-3 query returned group 1, so never infer group-3
membership from that reply. Repeat Count after reinclusion.
The device is a sleeping node
(Wake Up V2): requests are delivered only when it wakes, and a missing reply is
unknown. Captures 2026-11-19 to 2026-12-03 show three units opening an S2
session about every 70 minutes (median 69.5-69.9 min), each matching a Hubitat
battery event; the manufacturer's 5-year battery estimate assumes one heartbeat
per day. Their S2 report contents cannot be decoded by the sniffer.
The 2026-12-08 review
corroborated the user-requested 43,200 s interval using controller cache and
subsequent approximately 12 h check-ins, not S2 payload decoding; one
RF session lacked a driver wake-up event. Never change intervals autonomously.
The driver includes `oa.zwaveWakeUpDiagnostics` with `wakeUpTimeout: 95040`
(24 h inclusion default plus 10% while unknown). After an interval read,
wait that interval plus max(600 s, 10%). The user-only setter accepts
60-86,400 s in 60 s steps, as reported by one unit at inclusion.
Neither source lists a CO notification type (only
Smoke Alarm and Emergency Alarm). The installed units have no CO
sensor; the built-in driver's CarbonMonoxideDetector capability never produced
a `carbonMonoxide` attribute, so HA CO entities read `unknown`/`off` by default.

Expose SmokeDetector/Battery, not unsupported CarbonMonoxideDetector, reset,
mute or test commands. Read All remains visible but refuses: no readable
parameter list is documented. Refresh is manual and may time
out while sleeping; no polling, automatic wake interval writes, automatic alarm
clears
or fabricated initial clear. Battery 255 is a low-battery flag, not a
percentage.
Smoke Alarm events 1/2 indicate detected; native idle may clear only with an
explicit smoke event 1/2 parameter. JSON `Smoke Alarm` / `Sensor status` 0 is
an explicit variable idle; restrict that variable to 0/1/2.
Manual Refresh uses explicit Z-Wave JS Notification/Battery Get requests.
Accept root Battery Get maps with numeric `level` and optional boolean
`isLow` (true is the low-battery flag, never a percentage), and Smoke Alarm
Get maps only for the exact type-1 request with optional event 0. Use the same
scoped alarm handler for their `notificationEvent` and `eventParameters`
(a single numeric parameter may be normalized to a one-entry list).
An idle Get without an explicit smoke event 1/2 parameter must not clear
smoke. Reject contradictory types and malformed responses; keep unmatched
Get context available during user-enabled diagnostic logging rather than
suppressing unsupported warnings. No Get is sent automatically.
Test, silencing, replacement/end-of-life, periodic inspection and dust statuses
use separate named attributes, with matching JSON variable keys. Their idle,
unrelated notification types and ambiguous idle parameters must never clear
smoke. Read documented smoke/no-smoke binary bytes only for this exact product,
and require smoke type 2 for typed reports. An accepted event does not establish
that the product supports every possible standard notification event.
Accept validated Z-Wave JS `notificationEvent` callbacks through the same
scoped notification handler as native reports; test/silence must not become
smoke detected or clear. Record native Wake Up V2 and empty JSON Wake Up
Notifications identically, without sending commands or ending the wake session.

## Aeotec Radiator Thermostat driver

`drivers/aeotec/oa_aeotec_radiator_thermostat.groovy` supports only the ZWA021
fingerprint `0371/0002/0015` (Z-Wave Europe manual ZC10-20076945; the Alliance
listing's product ID 0x0016 differs). It uses the shared diagnostics, version
and
sensor libraries; the unit is FLiRS, not a Wake Up node. Keep S2: the user
observed
that an insecure inclusion does not report all parameters.
Expose Hubitat Thermostat with only device-reported modes 0 `off`, 1 `heat`,
11 `energy save heat` and 15 `full power`; setpoint types 1 (`heatingSetpoint`)
and 11 (`energySaveHeatingSetpoint`), Celsius only, 8-28 °C in 0.1 °C steps.
`thermostatSetpoint` mirrors the active mode's setpoint. Cooling, auto,
emergency heat, fan and schedule commands are refused; `updated()` publishes
changed supported-mode lists, an empty fan-mode list and min/max setpoints so
the Home Assistant Hubitat integration creates a heating-only climate entity
(it maps eco/full power to no HVAC mode). Setpoint and mode commands send one
Set plus a JSON Get and are confirmed only by the matching report via
`switchCommandStatus`. An identical pending setpoint request sends nothing
and leaves the confirmation deadline unchanged. A setpoint timeout keeps
its result unknown and does not count toward offline health; mode and Refresh
timeouts still count. Never retry the Set automatically. Refresh sends JSON Gets
for temperature, mode, both
setpoints, battery and valve; no polling. Valve 0-99 publishes
`valvePosition` and derived operating state; the valve may not report while
parameter 6 is 0. Notifications map Power Management battery events 0/10/11
and System hardware events 0/1/3; window-open reports are not mapped until
observed. Parameters 1-8 are limited to the manual's ranges (1 byte each);
parameter 8 accepts 0-50, 128 (external sensor) and 206-255 (negative offset,
sent signed). Create one standalone Hubitat `Generic Component Switch` child
on install/update so automations can use Full Power independently of the
climate entity: child On requests `full power`, child Off requests `heat`, and
its switch state follows supported Thermostat Mode reports only (no optimistic
state). Refuse commands from an unrecognized child or thermostat fingerprint.
The user must separately include the child in Maker API for Home Assistant.
Association access is read-only Lifeline group 1. Run
`tests/drivers/aeotec/oa_aeotec_radiator_thermostat_test.groovy`.

## Qubino relay drivers

Keep `oa@qubino-smart-plug` (`0159/0002/0054`),
`oa@qubino-flush-2-relays` (`0159/0002/0051`) and
`oa@qubino-flush-1-relay` (`0159/0002/0052`) separate. All three include
`oa.qubinoRelayCommon` from `drivers/qubino/oa_qubino_relay_common.groovy`,
after the diagnostics/version/sensor libraries. The user approved Smart Plug
reads and guarded writes from the Z-Wave Europe ZMNHYD1 manual (HW2/FW3.00,
`ZC10-18116325`). Read All covers only parameters 11, 12, 30, 40, 42, 50-52 and
70-74 as raw values; Set enforces their documented sizes and ranges (42: 0 or
30-32535; 52: 0-6; 72: 0-125). Installed FW41.11 applicability remains
unverified: record read-backs as unverified and do not infer defaults, the
p50 < p51 device constraint or undocumented parameters 10, 15 and 249.
The built-in Hubitat driver exposes voltage and amperage as well as
W/kWh. Preserve those capabilities in the Smart Plug shell and passively decode
electric import Meter V4 scales 4 (V) and 5 (A), without expanding the Flush 2
relay measurements or adding automatic/manual Refresh queries. The S2 capture
cannot establish the actual underlying report format or rate; native and JSON
decoding remains subject to live verification.

The user separately confirmed the
[Flush 2 Relays Alliance
listing](https://products.z-wavealliance.org/z-wave-product/qubino-flush-2-relays/),
[Europe
manual](https://manual.zwave.eu/backend/make.php?lang=en&sku=ZMNHB&cert=ZC10-15100010)
and [manufacturer manual
2.2](https://products.z-wavealliance.org/wp-content/uploads/products/18332/Qubino_Flush%202%20Relay%20PLUS%20extended%20manual_eng_2.2.pdf).
Its scope is EU ZMNHB/App5.0/SW S5, not fresh installed FW5.01 verification.
Read only parameters 1, 2, 10-15, 30, 40-43, 63, 64, 110, 120 as raw values.
Do not adopt source defaults, reset counters or write settings automatically.
Its root association groups are available for guarded manual diagnostics.
Manual Set accepts parameters 1, 2, 10, 11, 13, 15, 30, 40-43, 110 and 120
with their documented sizes and ranges. Parameters 12/14 and 63/64 remain
blocked because of contradictory source descriptions. Parameter 15 changes
the units for both relay timers; review the full configuration before changing
it. Do not equate manual App 5.0 with verified installed FW 5.01.

Flush 2 endpoints 1/2 have independent switch/W/kWh attributes and explicit
Relay 1/2 on/off commands. Children use Hubitat `Generic Component Metering
Switch` at `<parent DNI>-1` and `-2`; route child On/Off/Refresh only to the
matching endpoint. On install/Save Preferences (user-approved 2026-12-06), adopt
an existing child at that DNI by setting its missing `endpoint` data value and
create only a missing child (label `<parent>-Q<endpoint>`, `isComponent:false`).
Never delete, rename or replace children; a child whose stored endpoint differs
is left unchanged and reported. Existing children keep their device IDs, labels
and integrations.

Parent On/Off explicitly sends separate commands to both endpoints, with
independent report confirmation. Parent `power` is the calculated sum of the
latest endpoint reports, recomputed on every endpoint W report, only while both
are younger than the `powerFreshnessMinutes` preference (default 15, 3-1440);
never substitute zero for unknown/stale data. Because steady loads may not
report (thresholds 40/41, periodic reports 42/43 = 0), a reading reaching two
thirds of that limit triggers one read-only switch/W/kWh Get for that endpoint;
Save Preferences also reads missing endpoints. If no reply arrives before the
limit, `totalPowerStatus` reports the stale endpoint without further polling
until a new report. While an `oa@queryscheduler` lease is valid
(`schedulerPoll(leaseSeconds)`, whole 30-86400), due endpoints are only stored
in `state.qubinoPollPending` and read by the next `schedulerPoll` (tracked
`refresh` for exactly those endpoints; nothing due, pending Refresh or invalid
lease publish `Skipped:`). The freshness timer also wakes at lease expiry, then
warns and sends pending reads itself; the smart plug answers `Skipped:
unsupported identity`. The previous `power` value remains visible when
incomplete/stale; consumers must check the status. Parent `energy` is the sum
of the latest endpoint 1 and 2 kWh reports once both are known (user-approved
2026-12-06). Root reports remain separate as `rootSwitch/rootPower/rootEnergy`;
only root switch reports also populate the parent `switch`. Never add root and
endpoint measurements together. No spike filter: valid non-negative W values
are published as reported (user decision 2026-12-06). The normal parent Refresh
requests switch/W/kWh from endpoints only, not a root energy report.
These behaviors require live verification before migration; retained child
identity and integrations must be checked, not assumed.
Endpoint 3 is an optional external temperature sensor; accept actual readings
at root/3, preserve C/F, and read it only explicitly, not in routine Refresh.
No connected-sensor or unused-relay assumptions from names or class lists.
Match native source endpoints and root destination, rejecting bit-addressing.
The additional 2026-11-20 capture through 23:31:47 confirms originating
Consumed/W Meter reports from one unit's endpoints 1 and 2 and another unit's
endpoint 1,
each addressed to destination endpoint 0. Lack of endpoint 2 reports from
the second unit in that window does not establish an absent or unused second
relay.
V4 Meter Get uses import `0x40 | (scale << 3)` and `scale2: 0`; W scale 2,
kWh scale 0. Preserve meter type/rate/scale and JSON endpoint context.
Run `test/qubino/oa_qubino_relay_test.groovy` for both products.

The user approved the Flush 1 Relay PLUS manual v2.2 (valid for SW S6) and
the Europe manual ZMNHAD1 (`ZC10-18015974`) on 2026-12-28. The fingerprint
`0159/0002/0052` is confirmed on one installed unit (hardware 1, firmware 6.10),
which was included without Multi Channel endpoints; driver reports on real
hardware are still to be observed before calling the profile field-verified.
Read All covers parameters 1-3, 10-12, 15, 30, 40, 42, 63, 100, 101, 110 and
120 as raw values. Manual Set accepts 1-3, 11, 15, 30, 40, 42, 110 and 120 with
their documented sizes and ranges; 10 (2 bytes in the manual, 1 byte in
Z-Wave JS), 12 (32535 versus 32536), 63 (contradictory NO/NC text) and 100/101
(change the endpoint structure and need exclusion/re-inclusion) stay blocked.
Root groups 1-9 are available for guarded association diagnostics.

Flush 1 switches its single relay at the root; root and endpoint 1 reports
both publish `switch`, `power` and `energy` (W and kWh only, no V/A). The
freshness watchdog of the Flush 2 applies to that relay with `powerStatus`
(Incomplete/Fresh/Stale) instead of a total; it reads once at two thirds of
`powerFreshnessMinutes` and never polls again until a new report. Flush 1 is not
an `oa@queryscheduler` device: `schedulerPoll` answers `Skipped: unsupported
identity`. Endpoints 2 and 3 publish `endpoint2Input`/`endpoint3Input` as
active/inactive from Sensor Binary values 0/255 or from the documented
notification (type 7 event 8, types 1-5 event 2, event 0 idle); other events and
root input reports stay unknown. The manual names endpoint 2 as I2 and 3 as I3
when both are enabled; numbering with only one enabled is unverified, so the
attributes are named after the endpoint, not the input. TS temperature is
accepted from endpoint 4 or the root, and `Temperature: Read` targets
endpoint 4. Run `tests/drivers/qubino/oa_qubino_flush_1_relay_test.groovy`.

## MCOHome CO2 protocol observer

`drivers/mcohome/oa_mcohome_co2_observer.groovy` matches only `015F/0902/5102`.
It deliberately makes no MH9-CO2-12 versus mains-variant claim. The
2026-11-20 capture confirms CO2 ppm and humidity %; the 2026-11-24..30
captures also confirm unsolicited Air temperature (°C) from three units.
Use the shared scoped measurement validator for only these fields (CO2
0-10000 ppm, humidity 0-100 %, temperature -20..70 °C / -4..158 °F), plus raw
CO2 Alarm event IDs. CO2 Alarm event 1 repeats about every 30 s above the
threshold and no idle/clear event was observed; never assume a clear.
Manual Refresh requests only these three measurements. Do not infer alarm
thresholds/current configuration, meanings beyond the observed raw events,
reporting controls or firmware-specific parameters.
The user approved the Z-Wave Europe MCOEMH9-CO2 (12 V) manual as source,
although it lists `015f.0905.0201` FW 1.02 while owned units report FW 2.03.
Only parameter 1 (CO2 threshold, 2 bytes, 1-2000 ppm, default 1000) may be
read/written, and only groups 1 (Notification, 5) / 2 (Lifeline, 1) may be
read/changed. No reporting interval or delta parameter is documented for this
firmware; never write parameters 2-4/255 known only for FW >= 2.4. No public
firmware update was found (2026-11-30). No reset or automatic configuration. Run
`test/mcohome/oa_mcohome_co2_observer_test.groovy`.
Following the Devolo model, the user approved `pollingEnabled` (**Enable
polling**, default On) and separate per-measurement periods: `co2PollingSeconds`
(default **100**), `temperaturePollingSeconds` (default **180**) and
`humidityPollingSeconds` (default **260**), each whole seconds from 30 to 86400;
the former single `pollingIntervalSeconds` is unused. Sensor Multilevel carries
one value per frame and the node lists no Multi Command class, so measurements
cannot be combined into one packet. A self-rescheduling `mcohomePoll` job sends
only the due Gets (CO2, humidity, temperature order, one second apart) through
the guarded Refresh tracker, scheduling a fallback run first. Due times live in
`state.mcohomePollDue`, advance by whole periods from the previous due time
(phase carry) and accept a slack of a quarter period (at most 30 s), so coarser
scheduler cycles keep the configured long-term average (with 100 s cycles,
temperature alternates 100/200 s and humidity 200/300 s). After a long pause the
period restarts from now. A refused request (pending Refresh or failed-node
block) leaves due times unchanged. Manual Refresh still requests all three
values and does not change due times. `productInitialize()` reschedules on
Initialize; install/preference updates replace only that job. Disabled
polling, invalid periods and unknown fingerprints stop it with explicit
diagnostics. Polling never writes parameters or associations, retries or
fabricates values. The user removes Node 1 from group 1 explicitly; polling
does not replace CO2 Alarm notifications lost with that association.
The CO2 observer's `schedulerPoll(leaseSeconds)` command (whole 30-86400)
renews the scheduler lease and requests only due measurements. It always ends
with a `refreshStatus`: the tracker's `Complete:`/`Partial:`/`Blocked:` result,
or `Skipped:` (nothing due, previous Refresh pending, polling disabled/invalid/
unsupported or invalid lease). While the lease is valid `mcohomePoll` keeps its
chain but sends nothing; expiry resumes driver polling with a warning. Only the
oa@queryscheduler app calls it.

## oa@queryscheduler app

`apps/oa_query_scheduler.groovy` (single instance,
single-threaded) serializes read-only queries of selected `oa@` devices in
one FIFO. Each check queues selected devices in selection order without
duplicating an active or queued device. The **Scheduler check interval**
(default 30 s, range 10-86400), **Gap after a real query** (default 5 s, range
0-600) and **Minimum query watchdog** (existing `timeoutSeconds`, default
5 s, range 5-600) apply to all selected drivers.

Call `schedulerPollTracked(leaseSeconds, pollId)` with a new ID per invocation.
Store the ID on the actual driver request, include it as
`data.schedulerPollId` in every related `refreshStatus` event, and force
delivery with `isStateChange: true` even for repeated status values.
`Requested:` and `Partial:` include the driver `data.timeoutSeconds` (a
whole number from 1 to 35 s); they never release the slot. The first matching
start or partial report changes the watchdog from `max(timeoutSeconds, 40)`
to `max(timeoutSeconds, driver timeout + 5)`, without restarting it for
subsequent reports. Correlate app events by both device and poll ID, and
timeouts by poll ID and, for the app, watchdog phase. Ignore manual Refresh
events and stale callbacks. This correlates driver lifecycle events, not RF
reports: an unsolicited report can still satisfy a diagnostic request.

Only a matching final status or watchdog releases the slot. Apply the gap
after a completed, timed-out, interrupted or unknown dispatch, even if a
regular scheduler check runs during that gap. A `Skipped:` or `Blocked:`
result means no send, so continue immediately. Distinguish no start, no
final status after start/partial, and explicit driver timeout; no early
retry. A throwing dispatch holds the slot until the watchdog because the
send is unknown. Budget the renewable lease as the greater of three check
intervals and one check interval plus the selected device count times
`(2 x initial watchdog + gap)`, capped by the driver's 86400 s limit.
This delays autonomous polling fallback after the app stops renewing leases.

Device-specific measurement periods remain in the device preferences: MCOHome
uses its separate CO2/temperature/humidity periods, Devolo uses
`pollingIntervalSeconds` (default 90 s), and Qubino Flush 2 Relays only queues
reads when an endpoint's power freshness deadline is reached; Steinel L 810
uses `pollingEnabled` (default on) and `pollingIntervalSeconds` (default 300 s,
range 30-86400) for one lamp-level Multilevel Switch Get. The app check
interval is only how quickly a due request is noticed; for Qubino it should
remain below one third of `powerFreshnessMinutes`. The scheduler supports
`oa@mcohome-co2-observer`, `oa@devolo-smart-switch`,
`oa@qubino-flush-2-relays` and `oa@steinel-l810`; all share the FIFO. Hubitat
custom apps cannot
enumerate devices unless the user grants access, so the app has one
`capability.*` access-grant input plus one actual **Devices** enum. The latter
is dynamically populated only from authorized selections whose exact driver
matches this supported list; runtime checks enforce the same restriction.
Declare only `page(name: 'mainPage')` inside `preferences`; build the inputs
in `mainPage()` using `dynamicPage`. Hubitat evaluates static preferences while
saving app code without instance `settings`, so never read selections there.
Existing per-driver selections seed both inputs during migration. The
access-grant input is Hubitat's authorization step and may show other device
types; the actual scheduler-selection list must remain filtered. Before
each call check `hasCommand('schedulerPollTracked')`; skip an uncompiled or
older driver with one warning until the command returns. For rollout, the
user saves `oa.zwaveDiagnostics` and updated dependent libraries first,
re-saves the selected drivers, then saves the app and its instance. Keep
legacy `schedulerPoll(leaseSeconds)` working while the older app is still
installed. The app never writes parameters, switches devices or changes
associations. Run
`groovy tests/apps/oa_query_scheduler_test.groovy`.

Policy: every `oa@` driver that sends periodic or freshness-triggered Get
queries (own `runIn`/`schedule` polling, stale-value reads) MUST be integrated
into this scheduler instead of polling independently; add its tracked
command, correlated status lifecycle and exact driver name to
`schedulerTypes()`, with tests and docs. Update the watchdog/lease bound if
a new driver needs more than 35 seconds. Diagnostic health probes for
offline nodes remain separate.
Prefer device self-reporting. When read-only evidence (Hubitat events or
capture logs) shows inconsistent self-reporting for a value that matters,
for example a measurement staying stale while the load changes, add
scheduler-managed polling as an optimization: preferably a freshness-triggered
read of only the stale values, not a fixed blanket poll. Steady loads with
expected sparse reports (such as Qubino Smart Plugs with only standby
devices, user-accepted 2026-12-09) need no polling. Record the evidence and
decision; never change device reporting parameters autonomously.
Steinel L 810 field evidence, 2026-12-09: no own
switch/motion/illuminance frame after 17:34:05 CET while it kept routing another
node's frames, so its last `on` stayed stale and the HA terrace sync never
turned the separate, synchronised terrace light off. The user requested
scheduler polling: its `schedulerPoll`
reads only the lamp level when due, never switches it; a first call polls at
once, a shortened period applies immediately, a pending Refresh is not
overlapped. Unanswered reads count as diagnostic timeouts, so a hung lamp
becomes `healthStatus: offline` (then `Blocked:`) instead of silently stale.
Silence protection (2026-12-10 evidence: after 2026-12-09 17:34 the lamp sent
no own illuminance or motion report but answered every Get, so HA kept 238 lx
from a 13:19 response and `outdoor_dark`/`outdoor_dusk` never turned on): an
illuminance or motion report counts as an own report only when it arrives more
than 40 s after the driver last requested illuminance or motion (Refresh,
startup read, Diag Illuminance or a fallback read); level reports and Get
responses never count. `schedulerPoll` publishes `selfReportStatus` `Silent:`
plus a `selfReportSilent` diagnostic warning once when no own report arrived for
`selfReportTimeoutMinutes` (default 30, 20-1440; a missing baseline starts at
the first check), then adds one read-only illuminance Get when no illuminance
was received or requested for `illuminanceFallbackSeconds` (default 600,
300-3600), even when no level read is due. Level and illuminance together use
one delayed `HubMultiAction`. An own report restores `OK:` and stops fallback
reads; healthy lamps get no extra traffic. Motion is never polled, and the
signal is Hubitat-only (not `healthStatus`, which would block commands).
The later capture through 23:31:47 also contains CO2 Alarm notifications from
a second unit, not only the earlier sample. A notification does not identify
the configured alarm threshold or authorize changing it.
