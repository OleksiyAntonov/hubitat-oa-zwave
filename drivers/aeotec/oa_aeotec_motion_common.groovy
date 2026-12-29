library(author: 'Local', name: 'aeotecMotionCommon', namespace: 'oa', description: 'Read-only Aeotec MultiSensor 6/7 reports and manual reads')

// Called by the including driver.
@SuppressWarnings('UnusedPrivateMethod')
private void motionMetadata() {
    sensorMetadata()
    ['MotionSensor', 'TemperatureMeasurement', 'RelativeHumidityMeasurement',
     'IlluminanceMeasurement', 'UltravioletIndex', 'TamperAlert',
     'Battery', 'PowerSource', 'Refresh'].each { capability it }
    attribute 'batteryReportValue', 'number'
    attribute 'motionRecoveryStatus', 'string'
    attribute 'mainsStatus', 'string'
    command 'Diag Temperature: Get With Scale'
}

// Hook for oa.zwaveSensorCommon.
@SuppressWarnings('UnusedPrivateMethod')
private Map sensorProfile() {
    motionProfile() + [
        refreshExpected: ['motion', 'temperature', 'illuminance', 'humidity', 'ultravioletIndex'] +
            (motionUsbPowered() ? [] : ['battery']),
        refreshTimeout: 36, extraJsonReports: true,
        powerModes: motionPowerModes(),
        parameterObserver: { number, value -> motionPowerObserved(number, value) },
        // Hubitat's sandbox compiler crashes on zero-parameter closures (`{ -> }`) inside maps.
        messageObserver: { description -> motionRepairPowerSourceState() }
    ]
}

// device.currentValue() on a device without any stored state (fresh inclusion/driver change)
// leaves a null currentStates placeholder that breaks the Hubitat device page; read stored states only.
@SuppressWarnings(['CatchException', 'ReturnNullFromCatchBlock'])
private def motionStoredState(String name) {
    if (!device) return null
    try {
        return device.getCurrentStates()?.find { it?.name == name }?.value
    } catch (Exception error) {
        log.warn "Stored state ${name} could not be read: ${error.message}"
        return null
    }
}

// Removes a null powerSource placeholder left by earlier driver versions; the power source stays
// unknown until parameter 9 is reported.
@SuppressWarnings('CatchException')
private void motionRepairPowerSourceState() {
    if (!device || state.powerSourcePlaceholderChecked || motionStoredState('powerSource') != null) return
    state.powerSourcePlaceholderChecked = true
    try {
        device.deleteCurrentState('powerSource')
        log.info 'Power source unknown: removed empty powerSource placeholder; read parameter 9 to observe it.'
    } catch (Exception error) {
        log.warn "Power source placeholder cleanup failed: ${error.message}"
    }
}

// USB is a 5 V DC supply; Hubitat PowerSource has no USB value, so it is published as dc.
// Z-Wave JS #3688 identifies ZW100 0x0002 as USB, always awake (firmware 1.13 extension).
private Map motionPowerModes() {
    return motionProfile().generation == 6 ? [0: 'dc', 2: 'dc', 256: 'battery', 257: 'battery'] :
        [0: 'battery', 1: 'dc']
}

private boolean motionUsbPowered() {
    // metadata evaluates sensorProfile() when the driver is saved, before any device exists.
    return motionStoredState('powerSource') == 'dc'
}

// Re-derives powerSource from the last stored power-parameter read after a mapping change;
// it does not count as a new device report.
private void motionPowerResync() {
    def raw = state.parameterValues?.get(motionProfile().powerParameter.toString())
    def mode = motionPowerModes().find { key, name -> key == raw }?.value
    if (!mode || motionStoredState('powerSource') == mode) return
    sendEvent(name: 'powerSource', value: mode,
        descriptionText: "Power source re-derived from stored parameter ${motionProfile().powerParameter} value ${raw}.")
    motionPowerObserved(motionProfile().powerParameter, raw)
}

private void motionPowerObserved(number, value) {
    if (number != motionProfile().powerParameter) return
    if (motionPowerModes().find { key, name -> key == value }?.value != 'dc') return
    if (motionStoredState('battery') == null) return
    device.deleteCurrentState('battery')
    log.info 'USB power observed: stale battery percentage removed; raw reports remain in batteryReportValue.'
}

@SuppressWarnings('UnusedPrivateMethod')
private List sensorRefreshCommands() {
    def commands = [motionGetCommand()]
    [[type: 1, scale: 0], [type: 3, scale: 1], [type: 5, scale: 0], [type: 27, scale: 0]].each {
        commands << (motionProfile().generation == 6 && it.type == 1 ?
            temperatureGetWithScale() :
            zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType: it.type, scale: it.scale).format())
    }
    if (!motionUsbPowered()) commands << zwave.batteryV1.batteryGet().format()
    return commands
}

private String motionGetCommand() {
    return motionProfile().generation == 6 ? zwave.sensorBinaryV1.sensorBinaryGet().format() :
        zwave.sensorBinaryV2.sensorBinaryGet(sensorType: 12).format()
}

def "Diag Temperature: Get With Scale"() {
    if (!matchingSensorDevice()) {
        log.warn 'Temperature Get refused: unsupported or unknown sensor fingerprint.'
        return
    }
    log.info 'Requesting temperature with reported scale; a missing response is unknown.'
    return zwaveSecureEncap(temperatureGetWithScale())
}

private String temperatureGetWithScale() {
    def request = zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType: 1)
    return request.getJsonCMD(0x31, 'get', [1], 0x05)
}

@SuppressWarnings('UnusedPrivateMethod')
private Map sensorCommandVersions() {
    // V5 decodes the stable temperature/lux/humidity/UV report fields of V11.
    [0x20: 1, 0x30: motionProfile().generation == 6 ? 1 : 2, 0x31: 5,
     0x70: 1, 0x71: 3, 0x80: 1, 0x98: 1, 0x6C: 1]
}

def zwaveEvent(hubitat.zwave.commands.basicv1.BasicSet command) {
    if (motionProfile().generation != 6) {
        diagnosticIssue('unsupported', 'MultiSensor 7 Basic Set is not an unambiguous motion report.')
        return null
    }
    return publishMotionByte(command.value)
}

def zwaveEvent(hubitat.zwave.commands.sensorbinaryv1.SensorBinaryReport command) {
    if (motionProfile().generation != 6) {
        diagnosticIssue('unsupported', 'Untyped binary report cannot establish MultiSensor 7 motion.')
        return null
    }
    return publishMotionByte(command.sensorValue)
}

def zwaveEvent(hubitat.zwave.commands.sensorbinaryv2.SensorBinaryReport command) {
    if (command.sensorType != 12) {
        diagnosticIssue('unsupported', 'Binary sensor report is not typed as motion.')
        return null
    }
    return publishMotionByte(command.sensorValue)
}

private Boolean publishMotionByte(value) {
    if (value != 0 && value != 255) {
        diagnosticIssue('invalid', 'Unknown binary motion value; previous state retained.')
        return false
    }
    return publishMotionState(value == 255)
}

@SuppressWarnings('UnusedPrivateMethod')
private Boolean publishSensorMeasurement(type, scale, value) {
    def sensors = [1: [name: 'temperature', units: [0: 'C', 1: 'F']],
        3: [name: 'illuminance', units: [1: 'lx'], min:0],
        5: [name: 'humidity', units: [0: '%'], min:0, max:100],
        27: [name: 'ultravioletIndex', units: [0: ''], min:0]]
    def result = sensorMeasurement(sensors,type,scale,value)
    if (result == true && type == 1) {
        diagnosticDebug "Temperature measurement: value=${value}, reported scale=${scale} (0=C, 1=F)."
    }
    return result
}

def zwaveEvent(hubitat.zwave.commands.batteryv1.BatteryReport command) {
    return publishMotionBattery(command.batteryLevel)
}

private Boolean publishMotionBattery(value) {
    if (motionUsbPowered() && value instanceof Number && value.intValue() == value &&
        ((value >= 0 && value <= 100) || value == 255)) {
        sendEvent(name: 'batteryReportValue', value: value)
        diagnosticDebug "Battery report ${value} not published as a percentage: USB power observed."
        return true
    }
    return diagnosticBattery(value)
}

def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    diagnosticLegacyAlarmReport(command,0)
    return publishMotionNotification(command.notificationType, command.event)
}

// Null maps to Supervision No Support rather than Fail.
@SuppressWarnings('BooleanMethodReturnsNull')
private Boolean publishMotionNotification(type, event) {
    if (type == 8 && motionProfile().generation == 7) return publishMotionMains(event)
    if (type != 7) {
        diagnosticIssue('unsupported', 'Notification is not Home Security; no motion inferred.')
        return null
    }
    if (event == 7 || event == 8) return publishMotionState(true)
    if (event == 3 || event == 9) return publishMotionTamper()
    if (event == 0) return publishMotionIdle()
    diagnosticIssue('unsupported', 'Unknown or ambiguous Home Security event; previous state retained.')
    return null
}

// Standard Power Management (type 8) mains events 2/3 observed from a USB-powered MultiSensor 7.
// The ZWA024 manual does not document them, so they are recorded as observations only:
// powerSource stays derived from parameter 10 and motion/climate state is unchanged.
private Boolean publishMotionMains(event) {
    if (!diagnosticInteger(event, 2, 3)) {
        diagnosticIssue('invalid', 'Unknown Power Management mains event; mainsStatus unchanged.')
        return false
    }
    String status = event.intValue() == 2 ? 'disconnected' : 'reconnected'
    return diagnosticPublish(name: 'mainsStatus', value: status,
        descriptionText: "Power Management notification: AC mains ${status}; powerSource unchanged.")
}

// Matches SmartThings Edge (Aeotec's own hub): cover-removed and product-moved set tamper,
// which clears 10 seconds after the latest event; any Home Security idle clears motion and tamper.
@SuppressWarnings('UnusedPrivateMethod')
private void motionPreferences() {
    input name: 'tamperClearSeconds', type: 'number', range: '10..3600', defaultValue: 10,
        title: 'Tamper auto-clear (seconds)',
        description: 'The sensor sends no idle event for tampering/vibration; tamper returns to clear after this delay.'
    input name: 'motionRecoveryEnabled', type: 'bool', defaultValue: true,
        title: 'Recover missed motion reports (USB only)',
        description: 'Read motion after the observed timeout plus 30 seconds and after hub startup. Never force inactive without a report.'
}

def installed() { productInitialize() }
def updated() { productInitialize() }

def productInitialize() {
    motionRepairPowerSourceState()
    motionPowerResync()
    unschedule('motionRecoveryCheck')
    unschedule('motionRecoveryTimeout')
    if (state.remove('motionRecoveryPending')) {
        motionRecoveryStatus('Interrupted: motion recovery read result unknown; last-known state retained.', true)
    }
    state.remove('motionRecoveryDue')
    if (motionRecoveryDelay() == null) return
    motionRecoveryStatus('Scheduled: motion resynchronization in 30 seconds; last-known state retained.')
    scheduleMotionRecovery(30)
}

private Integer motionRecoveryDelay() {
    if (settings?.motionRecoveryEnabled == false) {
        motionRecoveryStatus('Disabled: no automatic motion queries.')
        return null
    }
    if (!matchingSensorDevice() || !motionUsbPowered()) {
        motionRecoveryStatus('Blocked: verified sensor identity and observed USB power required.', true)
        return null
    }
    def timeout = device.currentValue('parameter3')
    if (timeout instanceof String && timeout ==~ /[0-9]{1,4}/) timeout = Integer.parseInt(timeout)
    if (!diagnosticInteger(timeout, motionProfile().generation == 6 ? 10 : 30, 3600)) {
        motionRecoveryStatus('Blocked: read parameter 3 manually; a valid observed motion timeout is required.', true)
        return null
    }
    return timeout.intValue() + 30
}

private void motionRecoveryStatus(String message, boolean warning = false) {
    sendEvent(name: 'motionRecoveryStatus', value: message)
    if (warning) log.warn message
}

private void scheduleMotionRecovery(int seconds) {
    state.motionRecoveryDue = now() + seconds * 1000L
    runIn(seconds, 'motionRecoveryCheck')
}

def motionRecoveryCheck() {
    def due = state.motionRecoveryDue
    if (!(due instanceof Number)) return
    Integer delay = motionRecoveryDelay()
    if (delay == null) {
        state.remove('motionRecoveryDue')
        return
    }
    if (now() < due) {
        runIn(Math.max(1, (int) Math.ceil((due - now()) / 1000.0)), 'motionRecoveryCheck')
        return
    }
    state.remove('motionRecoveryDue')
    state.motionRecoveryPending = now() + 30000L
    motionRecoveryStatus('Requested: motion only; waiting for a real report, not assuming inactive.')
    runIn(30, 'motionRecoveryTimeout')
    if (!diagnosticSendZwave { new hubitat.device.HubAction(zwaveSecureEncap(motionGetCommand()), hubitat.device.Protocol.ZWAVE) }) {
        state.remove('motionRecoveryPending')
        unschedule('motionRecoveryTimeout')
        motionRecoveryStatus('Not sent: Hubitat rejected the Z-Wave command; last-known state retained, nothing retried.', true)
    }
}

def motionRecoveryTimeout() {
    def deadline = state.motionRecoveryPending
    if (!(deadline instanceof Number)) return
    if (now() < deadline) {
        runIn(Math.max(1, (int) Math.ceil((deadline - now()) / 1000.0)), 'motionRecoveryTimeout')
        return
    }
    state.remove('motionRecoveryPending')
    Integer delay = motionRecoveryDelay()
    motionRecoveryStatus('Unconfirmed: no motion report within 30 seconds; last-known state retained.', true)
    if (delay != null) scheduleMotionRecovery(Math.max(600, delay))
}

private Boolean publishMotionState(boolean active) {
    boolean recovering = state.motionRecoveryPending instanceof Number
    state.remove('motionRecoveryPending')
    unschedule('motionRecoveryTimeout')
    unschedule('motionRecoveryCheck')
    state.remove('motionRecoveryDue')
    diagnosticPublish(name: 'motion', value: active ? 'active' : 'inactive')
    if (settings?.motionRecoveryEnabled != false) {
        Integer delay = motionRecoveryDelay()
        if (delay != null) {
            motionRecoveryStatus("Observed: motion ${active ? 'active' : 'inactive'}${recovering ? ' during recovery; report does not prove request causality' : ''}.")
            if (active) scheduleMotionRecovery(delay)
        }
    }
    return true
}

// Each event restarts the delay; Hubitat runIn replaces the pending job by default.
private Boolean publishMotionTamper() {
    def configured = settings?.tamperClearSeconds
    int seconds = configured instanceof Number && configured.intValue() == configured &&
        configured >= 10 && configured <= 3600 ? configured.intValue() : 10
    if (configured != null && seconds != configured) {
        diagnosticIssue('invalid', 'Invalid tamper auto-clear delay; using 10 seconds.')
    }
    diagnosticPublish(name: 'tamper', value: 'detected')
    runIn(seconds, 'motionTamperClear')
    return true
}

private Boolean publishMotionIdle() {
    unschedule('motionTamperClear')
    publishMotionState(false)
    diagnosticPublish(name: 'tamper', value: 'clear')
    return true
}

def motionTamperClear() {
    diagnosticPublish(name: 'tamper', value: 'clear')
}

// The shared parser handles a null result as an unhandled entry.
@SuppressWarnings(['UnusedPrivateMethod', 'BooleanMethodReturnsNull'])
private Boolean sensorSpecificJson(Map message, Map entry) {
    if (entry.request instanceof Map) {
        if (message.cc == 0x30 && message.cmd == 3 &&
            (entry.request.args == [12] || (motionProfile().generation == 6 && entry.request.args == [])) &&
            entry.response instanceof Boolean) {
            return publishMotionState(entry.response)
        }
        // A bare value has no reported scale; do not infer one from the request.
        if (message.cc == 0x31 && message.cmd == 5 && entry.request.args instanceof List &&
            entry.request.args.size() == 2 && entry.response instanceof Number) {
            if (entry.request.args[0] == 1 && entry.request.args[1] instanceof Number &&
                Double.isFinite(entry.response.doubleValue())) {
                diagnosticDebug "Temperature Get response: value=${entry.response}, requested scale=${entry.request.args[1]}; reported scale unavailable."
            }
            diagnosticDebug 'Ignored scale-less multilevel Get value; no unit was confirmed.'
            return false
        }
        aeotecJsonContext(message, entry)
        return null
    }
    def specific = entry.metadata instanceof Map ? entry.metadata.ccSpecific : null
    if (entry.notificationEvent instanceof Map) {
        def notification = entry.notificationEvent
        if (message.ep == 0 && notification.type == 7 && notification.event in [3, 9]) return publishMotionTamper()
        if (message.ep == 0 && notification.type == 8 && motionProfile().generation == 7) {
            return publishMotionMains(notification.event)
        }
        return null
    }
    if (motionProfile().generation == 7 && message.cc == 0x71 && message.cmd == 5 && message.ep == 0 &&
        entry.property == 'Power Management' && entry.propertyKey == 'Mains status') {
        return publishMotionMains(entry.newValue)
    }
    if (message.cc == 0x30 && message.cmd == 3 && specific instanceof Map &&
        specific.sensorType == 12 && entry.newValue instanceof Boolean) {
        return publishMotionState(entry.newValue)
    }
    // Binary Sensor V1 is untyped; Z-Wave JS labels it "Any" (255). MultiSensor 6 has only motion.
    // Hubitat's value updates for this report carry property "Any" without ccSpecific metadata.
    if (motionProfile().generation == 6 && message.cc == 0x30 && message.cmd == 3 &&
        entry.newValue instanceof Boolean &&
        ((specific instanceof Map && specific.sensorType == 255) ||
         (specific == null && entry.property == 'Any'))) {
        return publishMotionState(entry.newValue)
    }
    if (message.cc == 0x71 && message.cmd == 5 && entry.property == 'Home Security' &&
        entry.propertyKey == 'Motion sensor status' && entry.newValue in [0, 7, 8]) {
        // Z-Wave JS maps the Home Security idle report to this value.
        return entry.newValue == 0 ? publishMotionIdle() : publishMotionState(true)
    }
    if (message.cc == 0x71 && message.cmd == 5 && entry.property == 'Home Security' &&
        entry.propertyKey == 'Cover status' && specific instanceof Map &&
        specific.notificationType == 7 && entry.newValue in [0, 3]) {
        if (entry.newValue == 3) return publishMotionTamper()
        unschedule('motionTamperClear')
        return diagnosticPublish(name: 'tamper', value: 'clear')
    }
    if (message.cc == 0x80 && message.cmd == 3 && entry.property == 'level') {
        return publishMotionBattery(entry.newValue)
    }
    if (motionProfile().generation == 6 && message.cc == 0x84 && message.cmd == 6 &&
        entry.property == 'wakeUpInterval') {
        if (message.ep != 0 || entry.propertyKey != null || !diagnosticInteger(entry.newValue, 0, 0xFFFFFF)) {
            diagnosticIssue('invalid', 'Invalid MultiSensor 6 Wake Up Interval Report value.')
        } else {
            diagnosticDebug 'Ignoring MultiSensor 6 Wake Up interval metadata outside diagnostics.'
        }
        return false
    }
    aeotecJsonContext(message, entry)
    return null
}

// Debug-only shape of unhandled entries; arbitrary strings and nested text are redacted.
private void aeotecJsonContext(Map message, Map entry) {
    def scalar = { value ->
        if (value == null || value instanceof Boolean) return value
        if (value instanceof Number) return Double.isFinite(value.doubleValue()) ? value : 'other'
        if (value instanceof String) return value ==~ /[A-Za-z0-9 _.()-]{1,40}/ ? value : 'other'
        return value instanceof Map ? 'map' : (value instanceof List ? 'list' : 'other')
    }
    def flat = { value ->
        value instanceof Map ? value.take(8).collectEntries { k, v -> [(scalar(k)): scalar(v)] } :
            (value instanceof List ? value.take(8).collect { scalar(it) } : scalar(value))
    }
    def fields = entry.request instanceof Map ?
        [method: scalar(entry.request.methodName), args: flat(entry.request.args), response: flat(entry.response)] :
        [property: scalar(entry.property), propertyKey: scalar(entry.propertyKey),
         ccSpecific: flat(entry.metadata instanceof Map ? entry.metadata.ccSpecific : null),
         newValue: flat(entry.newValue)]
    diagnosticDebug "Unhandled Aeotec JS ${entry.request instanceof Map ? 'Get' : 'update'}: cc=${scalar(message.cc)}, cmd=${scalar(message.cmd)}, ep=${scalar(message.ep)}, ${groovy.json.JsonOutput.toJson(fields)}"
}
