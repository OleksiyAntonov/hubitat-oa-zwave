library(author: 'Local', name: 'zwaveContactCommon', namespace: 'oa', description: 'Scoped contact reports and passive door/window diagnostics')

private void contactMetadata() {
    sensorMetadata()
    ['Sensor', 'ContactSensor', 'Battery', 'TamperAlert', 'Refresh'].each { capability it }
    attribute 'batteryReportValue', 'number'
    attribute 'contactReportSource', 'string'
    attribute 'contactObservedAt', 'string'
    attribute 'contactTransitionCount', 'number'
    attribute 'lastWakeUpAt', 'string'
    attribute 'wakeUpCount', 'number'
    if (contactProfile().tilt) {
        attribute 'tilt', 'enum', ['inactive', 'active']
        attribute 'windowState', 'enum', ['closed', 'tilted', 'open', 'unknown']
        attribute 'tiltReportValue', 'number'
        attribute 'tiltReportSource', 'string'
        attribute 'tiltObservedAt', 'string'
    }
}

private Map sensorProfile() {
    [parameters: []] + contactProfile() + [refreshExpected:
        contactProfile().tilt ? ['contact', 'tamper', 'tilt', 'battery'] : ['contact', 'battery'],
        refreshTimeout: 32, extraJsonReports: true, emptyWakeUpNotification: true]
}

private Map sensorCommandVersions() {
    // Decode stable fields only; these parser versions are not installed-version claims.
    [0x20: 1, 0x30: 2, 0x31: 5, 0x70: 1, 0x71: 3, 0x80: 1, 0x84: 2, 0x98: 1, 0x6C: 1]
}

private List sensorRefreshCommands() {
    def polarityParameter = contactProfile().binaryPolarityParameter
    if (polarityParameter) {
        def commands = []
        // Read-only: an unknown polarity is read first so the binary Get result can be decoded.
        if (!contactPolarityKnown()) {
            commands << zwave.configurationV1.configurationGet(parameterNumber: polarityParameter).format()
        }
        commands << zwave.sensorBinaryV1.sensorBinaryGet().getJsonCMD(0x30, 'get', [], 0x03)
        commands << zwave.batteryV1.batteryGet().format()
        state.contactBatteryRequestedAt = now()
        return commands
    }
    def commands = [zwave.notificationV3.notificationGet(notificationType: 6)
        .getJsonCMD(0x71, 'get', [[notificationType: 6]], 0x05)]
    if (contactProfile().tilt) {
        commands << zwave.notificationV3.notificationGet(notificationType: 7)
            .getJsonCMD(0x71, 'get', [[notificationType: 7]], 0x05)
        commands << zwave.sensorBinaryV2.sensorBinaryGet(sensorType: 11)
            .getJsonCMD(0x30, 'get', [11], 0x03)
    }
    commands << zwave.batteryV1.batteryGet().format()
    state.contactBatteryRequestedAt = now()
    return commands
}

private Boolean publishSensorMeasurement(type, scale, value) {
    diagnosticIssue('unsupported', 'No temperature probe or multilevel capability verified for this contact profile.')
    return null
}

private Boolean publishContactByte(value, String source) {
    if (!diagnosticInteger(value, 0, 255) || (value != 0 && value != 255)) {
        diagnosticIssue('invalid', 'Invalid contact byte; previous contact state retained.')
        return false
    }
    String contact = value == 255 ? 'open' : 'closed'
    def previous = state.contactObservedState
    long transitions = (state.contactTransitions ?: 0) as long
    if (previous in ['open', 'closed'] && previous != contact) transitions++
    state.contactObservedState = contact
    state.contactTransitions = transitions
    sendEvent(name: 'contactReportSource', value: source)
    sendEvent(name: 'contactObservedAt', value: diagnosticTimestamp())
    sendEvent(name: 'contactTransitionCount', value: transitions)
    diagnosticDebug "Contact report: ${contact}, source=${source}; repeated reports are not extra transitions."
    def accepted = diagnosticPublish(name: 'contact', value: contact)
    publishContactWindowState(contact, state.tiltObservedState ?: device.currentValue('tilt', true))
    return accepted
}

// Uses driver state, not device.currentValue: Hubitat's cached current values
// lagged during rapid handle movement and swallowed real position changes.
private void publishContactWindowState(contact, tilt) {
    if (!contactProfile().tilt) return
    String position = 'unknown'
    if (tilt == 'inactive' && contact == 'closed') position = 'closed'
    if (tilt == 'inactive' && contact == 'open') position = 'open'
    if (tilt == 'active' && contact == 'open') position = 'tilted'
    if (state.windowStatePublished != position) {
        state.windowStatePublished = position
        sendEvent(name: 'windowState', value: position, isStateChange: true)
    }
}

private Boolean publishContactBinary(value, String source) {
    if (!diagnosticInteger(value, 0, 255) || (value != 0 && value != 255)) {
        diagnosticIssue('invalid', 'Invalid contact binary value; previous contact state retained.')
        return false
    }
    def parameter = contactProfile().binaryPolarityParameter
    if (parameter) {
        if (!contactPolarityKnown()) {
            // Deliberately deferred, not unsupported: the report is valid but cannot be decoded yet.
            diagnosticIssue('deferred', "Contact binary polarity is unknown or changing; run Refresh or Diag Parameter: Get ${parameter} while awake.")
            return false
        }
        if (device.currentValue("parameter${parameter}") == 1) value = 255 - value
    }
    return publishContactByte(value, source)
}

private boolean contactPolarityKnown() {
    def parameter = contactProfile().binaryPolarityParameter
    return diagnosticInteger(device.currentValue("parameter${parameter}"), 0, 1) &&
        state.parameterWritePending?.parameter != parameter
}

def zwaveEvent(hubitat.zwave.commands.basicv1.BasicSet command) {
    if (contactProfile().basicContact) return publishContactBinary(command.value, 'Basic Set')
    diagnosticIssue('unsupported', 'Basic Set has no verified contact meaning for this profile.')
    return null
}

def zwaveEvent(hubitat.zwave.commands.sensorbinaryv1.SensorBinaryReport command) {
    if (!contactProfile().untypedBinaryContact) {
        diagnosticIssue('unsupported', 'Untyped binary report has no verified contact meaning.')
        return null
    }
    return publishContactBinary(command.sensorValue, 'Sensor Binary untyped')
}

def zwaveEvent(hubitat.zwave.commands.sensorbinaryv2.SensorBinaryReport command) {
    if ((command.sensorType == null || command.sensorType == 0) && contactProfile().untypedBinaryContact) {
        return publishContactBinary(command.sensorValue, 'Sensor Binary untyped')
    }
    if (command.sensorType == 11 && contactProfile().tilt) {
        return publishContactTilt(command.sensorValue, 'Sensor Binary Tilt')
    }
    if (command.sensorType != 10) {
        diagnosticIssue('unsupported', 'Binary report is not typed as Door/Window; contact unchanged.')
        return null
    }
    return publishContactBinary(command.sensorValue, 'Sensor Binary Door/Window')
}

private Boolean publishContactTilt(value, String source) {
    if (!diagnosticInteger(value, 0, 255) || (value != 0 && value != 255)) {
        diagnosticIssue('invalid', 'Invalid tilt byte; previous tilt state retained.')
        return false
    }
    sendEvent(name: 'tiltReportValue', value: value)
    sendEvent(name: 'tiltReportSource', value: source)
    sendEvent(name: 'tiltObservedAt', value: diagnosticTimestamp())
    String tilt = value == 255 ? 'active' : 'inactive'
    def accepted = diagnosticPublish(name: 'tilt', value: tilt)
    state.tiltObservedState = tilt
    publishContactWindowState(state.contactObservedState ?: device.currentValue('contact', true), tilt)
    return accepted
}

def zwaveEvent(hubitat.zwave.commands.batteryv1.BatteryReport command) {
    return publishContactBattery(command.batteryLevel)
}

def zwaveEvent(hubitat.zwave.commands.wakeupv2.WakeUpNotification command) {
    return recordContactWakeUp()
}

private Boolean recordContactWakeUp() {
    long count = ((state.contactWakeUps ?: 0) as long) + 1
    state.contactWakeUps = count
    diagnosticPublish(name: 'lastWakeUpAt', value: diagnosticTimestamp())
    sendEvent(name: 'wakeUpCount', value: count)
    requestContactBatteryIfStale()
    diagnosticDebug 'Wake-Up observed; only a stale battery read may be requested; no writes, queue management or No More Information sent.'
    return true
}

private Boolean publishContactBattery(value) {
    def accepted = diagnosticBattery(value)
    if (accepted) state.contactBatteryReportedAt = now()
    return accepted
}

private void requestContactBatteryIfStale() {
    long timestamp = now()
    long interval = 24L * 60 * 60 * 1000
    if (!contactBatteryTimestampIsStale(state.contactBatteryReportedAt, timestamp, interval) ||
        !contactBatteryTimestampIsStale(state.contactBatteryRequestedAt, timestamp, interval)) return

    String command = zwave.batteryV1.batteryGet().format()
    if (diagnosticSendZwave { new hubitat.device.HubAction(zwaveSecureEncap(command), hubitat.device.Protocol.ZWAVE) }) {
        state.contactBatteryRequestedAt = timestamp
    }
}

private boolean contactBatteryTimestampIsStale(value, long timestamp, long interval) {
    if (value == null) return true
    if (!(value instanceof Number)) {
        log.warn 'Wake-Up Battery Get skipped: invalid stored battery timestamp.'
        return false
    }
    long previous = ((Number)value).longValue()
    if (previous <= 0 || previous > timestamp) {
        log.warn 'Wake-Up Battery Get skipped: invalid stored battery timestamp.'
        return false
    }
    return timestamp - previous >= interval
}

def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    diagnosticLegacyAlarmReport(command, 0)
    return publishContactNotification(command.notificationType, command.event, command.eventParameter)
}

private Boolean publishContactNotification(type, event, parameters) {
    if (!diagnosticInteger(type, 0, 255) || !diagnosticInteger(event, 0, 255)) {
        diagnosticIssue('invalid', 'Invalid contact notification identifiers.')
        return false
    }
    if (type == 6 && (event == 22 || event == 23)) {
        return publishContactByte(event == 22 ? 255 : 0, 'Access Control Door/Window')
    }
    def tamperEvents = contactProfile().tamperEvents ?: [3, 9]
    if (type == 7 && tamperEvents.any { it == event }) {
        return diagnosticPublish(name: 'tamper', value: 'detected')
    }
    if (type == 7 && event == 0 && parameters instanceof List &&
        parameters.size() == 1 && tamperEvents.any { it == parameters[0] }) {
        return diagnosticPublish(name: 'tamper', value: 'clear')
    }
    // Access Control idle (event 0), e.g. the DWS7 Pro answer to Notification Get type 6:
    // the device reports no active event; it does not state whether the window is open or closed.
    if (type == 6 && event == 0) {
        diagnosticCount('notificationIdle')
        diagnosticDebug "Access Control idle (type=6, event=0, parameters=${parameters}); contact unchanged and not inferred."
        return true
    }
    // Home Security idle without an event parameter (DWS7 Pro answer to Notification Get type 7)
    // does not identify which tamper event cleared, so tamper is not inferred.
    if (type == 7 && event == 0 && (parameters == null || (parameters instanceof List && parameters.isEmpty()))) {
        diagnosticCount('notificationIdle')
        diagnosticDebug "Home Security idle (type=7, event=0, no parameters); tamper unchanged and not inferred."
        return true
    }
    diagnosticIssue('unsupported', "Unmapped notification type=${type}, event=${event}; contact unchanged.")
    return null
}

private Boolean sensorSpecificJson(Map message, Map entry) {
    if (message.cc == 0x84 && message.cmd == 7 && message.values == []) {
        return recordContactWakeUp()
    }
    if (entry.request instanceof Map) {
        if (message.cc == 0x30 && message.cmd == 3 && entry.request.args == [] &&
            contactProfile().untypedBinaryContact && entry.response instanceof Boolean) {
            return publishContactBinary(entry.response ? 255 : 0, 'Sensor Binary untyped Get')
        }
        if (message.cc == 0x71 && message.cmd == 5 &&
            entry.request.args in [[[notificationType: 6]], [[notificationType: 7]]] &&
            (entry.request.args == [[notificationType: 6]] || contactProfile().tilt) &&
            entry.response instanceof Map) {
            return publishContactNotification(entry.request.args[0].notificationType,
                entry.response.notificationEvent, entry.response.eventParameters)
        }
        if (message.cc == 0x30 && message.cmd == 3 && entry.request.args == [10] &&
            entry.response instanceof Boolean) {
            return publishContactBinary(entry.response ? 255 : 0, 'Sensor Binary Door/Window Get')
        }
        if (message.cc == 0x30 && message.cmd == 3 && entry.request.args == [11] &&
            contactProfile().tilt && entry.response instanceof Boolean) {
            return publishContactTilt(entry.response ? 255 : 0, 'Sensor Binary Tilt Get')
        }
        return null
    }
    if (message.cc == 0x80 && message.cmd == 3 && entry.property == 'level') {
        return publishContactBattery(entry.newValue)
    }
    def specific = entry.metadata instanceof Map ? entry.metadata.ccSpecific : null
    // Hubitat can forward a Z-Wave JS Basic currentValue update as cmd 3, not Basic Set cmd 1.
    if (contactProfile().basicContact && message.cc == 0x20 && message.cmd in [1, 3] &&
        entry.property == 'currentValue') {
        return publishContactBinary(entry.newValue, 'Basic Set value update')
    }
    if (message.cc == 0x30 && message.cmd == 3 && contactProfile().untypedBinaryContact &&
        specific instanceof Map && specific.sensorType in [0, 255] && entry.newValue instanceof Boolean) {
        return publishContactBinary(entry.newValue ? 255 : 0, 'Sensor Binary untyped value update')
    }
    if (message.cc == 0x30 && message.cmd == 3 && specific instanceof Map &&
        specific.sensorType == 11 && contactProfile().tilt && entry.newValue instanceof Boolean) {
        return publishContactTilt(entry.newValue ? 255 : 0, 'Sensor Binary Tilt value update')
    }
    if (message.cc == 0x30 && message.cmd == 3 && specific instanceof Map &&
        specific.sensorType == 10 && entry.newValue instanceof Boolean) {
        return publishContactBinary(entry.newValue ? 255 : 0, 'Sensor Binary Door/Window value update')
    }
    if (message.cc == 0x71 && message.cmd == 5 && entry.notificationEvent instanceof Map) {
        def notification = entry.notificationEvent
        return publishContactNotification(notification.type, notification.event, notification.parameters)
    }
    if (contactProfile().extendedDoorState && message.cc == 0x71 && message.cmd == 5 &&
        entry.property == 'Access Control' &&
        ((entry.propertyKey == 'Door state' && diagnosticInteger(entry.newValue, 5632, 5633)) ||
         (entry.propertyKey == 'Opening state' && diagnosticInteger(entry.newValue, 2, 2)))) {
        return publishContactByte(255, 'Access Control extended Door/Window')
    }
    if (message.cc == 0x71 && message.cmd == 5 && entry.property == 'Access Control' &&
        entry.propertyKey == 'Opening state' && diagnosticInteger(entry.newValue, 0, 1)) {
        return publishContactByte(entry.newValue == 1 ? 255 : 0, 'Access Control Opening state')
    }
    if (message.cc == 0x71 && message.cmd == 5 && entry.property == 'Access Control' &&
        entry.propertyKey in ['Door state (simple)', 'Door state'] && diagnosticInteger(entry.newValue, 0, 255) &&
        (entry.newValue == 22 || entry.newValue == 23)) {
        return publishContactNotification(6, entry.newValue, [])
    }
    // The root Access Control `unknown` variable reports idle (0) or unknown (254), not position.
    if (message.cc == 0x71 && message.cmd == 5 && entry.property == 'Access Control' &&
        entry.propertyKey == 'unknown' && entry.newValue instanceof Number) {
        if (entry.newValue == 0) return publishContactNotification(6, 0, [])
        if (entry.newValue == 254) {
            diagnosticCount('notificationUnknown')
            diagnosticDebug 'Access Control unknown (254); contact unchanged and not inferred.'
            return true
        }
    }
    if (message.cc == 0x71 && message.cmd == 5 && entry.property == 'Home Security' &&
        entry.propertyKey in ['Cover status', 'Tampering, product covering removed'] &&
        diagnosticInteger(entry.newValue, 0, 255) &&
        (entry.newValue == 0 || entry.newValue == 3)) {
        return publishContactNotification(7, entry.newValue, [3])
    }
    return null
}
