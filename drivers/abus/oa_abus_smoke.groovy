#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwaveWakeUpDiagnostics

metadata {
    definition(name: 'oa@abus-smoke', namespace: 'oa', author: 'Local', singleThreaded: true) {
        sensorMetadata()
        capability 'SmokeDetector'
        capability 'Battery'
        capability 'Refresh'
        attribute 'batteryReportValue', 'number'
        attribute 'smokeAlarmStatus', 'string'
        attribute 'smokeMaintenanceStatus', 'string'
        attribute 'smokeInspectionStatus', 'string'
        attribute 'smokeDustStatus', 'string'
        attribute 'notificationType', 'number'
        attribute 'notificationEvent', 'number'
        attribute 'lastWakeUpAt', 'string'
        attribute 'wakeUpCount', 'number'
    }
}

private Map sensorProfile() {
    [fingerprint: '0403/0002/0003', parameters: [], refreshExpected: ['smoke', 'battery'],
     refreshTimeout: 32, extraJsonReports: true, emptyWakeUpNotification: true,
     debugGetResponses: true,
     // Cover the documented 24 h inclusion default plus 10% while unknown.
     wakeUpTimeout: 95040,
     // Range reported by Node 133 at inclusion (Wake Up Interval Capabilities).
     wakeUpIntervalLimits: [min: 60, max: 86400, step: 60]]
}

private Map sensorCommandVersions() {
    // V3 decodes stable Notification V8 leading fields, not the complete V8 API.
    [0x30: 2, 0x31: 5, 0x70: 1, 0x71: 3, 0x80: 1, 0x84: 2, 0x98: 1, 0x6C: 1]
}

private List sensorRefreshCommands() {
    // A sleeping unit can time out; do not poll, wake it, or change its interval.
    [zwave.notificationV3.notificationGet(notificationType: 1, event: 0)
         .getJsonCMD(0x71, 'get', [[notificationType: 1, notificationEvent: 0]], 0x05),
     zwave.batteryV1.batteryGet().getJsonCMD(0x80, 'get', [], 0x03)]
}

private Boolean publishSensorMeasurement(type, scale, value) {
    diagnosticIssue('unsupported', 'Multilevel report cannot establish SHRM10000 smoke state.')
    return null
}

// The detector sends an unsolicited Battery Report before each Wake Up
// Notification, so a wake-up is recorded without polling. The only exception is
// a bounded read-only Wake Up Interval Get while the stored interval is unverified.
private Boolean recordSmokeWakeUp() {
    long count = ((state.smokeWakeUps ?: 0) as long) + 1
    state.smokeWakeUps = count
    diagnosticPublish(name: 'lastWakeUpAt', value: diagnosticTimestamp())
    sendEvent(name: 'wakeUpCount', value: count)
    diagnosticDebug 'Wake-Up observed; no polling, writes, queue management or No More Information sent.'
    wakeUpIntervalVerifyOnWake()
    return true
}

def zwaveEvent(hubitat.zwave.commands.batteryv1.BatteryReport command) {
    return diagnosticBattery(command.batteryLevel)
}

def zwaveEvent(hubitat.zwave.commands.wakeupv2.WakeUpNotification command) {
    return recordSmokeWakeUp()
}

def zwaveEvent(hubitat.zwave.commands.sensorbinaryv1.SensorBinaryReport command) {
    // The product manual explicitly describes untyped smoke/no-smoke reports.
    return publishSmokeByte(command.sensorValue)
}

def zwaveEvent(hubitat.zwave.commands.sensorbinaryv2.SensorBinaryReport command) {
    if (command.sensorType != 2) {
        diagnosticIssue('unsupported', 'Binary report is not typed as smoke.')
        return null
    }
    return publishSmokeByte(command.sensorValue)
}

private Boolean publishSmokeByte(value) {
    if (value != 0 && value != 255) {
        diagnosticIssue('invalid', 'Invalid binary smoke value; previous state retained.')
        return false
    }
    return diagnosticPublish(name: 'smoke', value: value == 255 ? 'detected' : 'clear')
}

def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    diagnosticLegacyAlarmReport(command,0)
    return publishSmokeNotification(command.notificationType, command.event, command.eventParameter)
}

private Boolean publishSmokeNotification(type, event, parameters) {
    if (!(type instanceof Number) || type.intValue() != type || type < 0 || type > 255 ||
        !(event instanceof Number) || event.intValue() != event || event < 0 || event > 255) {
        diagnosticIssue('invalid', 'Invalid notification identifiers.')
        return false
    }
    sendEvent(name: 'notificationType', value: type)
    sendEvent(name: 'notificationEvent', value: event)
    if (type != 1) {
        diagnosticIssue('unsupported', 'Notification is not Smoke Alarm; no smoke or CO state inferred.')
        return null
    }
    if (event == 1 || event == 2) return diagnosticPublish(name: 'smoke', value: 'detected')
    if (event == 0 && parameters instanceof List && parameters.size() == 1 &&
        (parameters[0] == 1 || parameters[0] == 2)) {
        return diagnosticPublish(name: 'smoke', value: 'clear')
    }
    def statuses = [
        3: [name: 'smokeAlarmStatus', value: 'test'],
        6: [name: 'smokeAlarmStatus', value: 'silenced'],
        4: [name: 'smokeMaintenanceStatus', value: 'replacement required'],
        5: [name: 'smokeMaintenanceStatus', value: 'end of life'],
        7: [name: 'smokeInspectionStatus', value: 'inspection required'],
        8: [name: 'smokeDustStatus', value: 'dust detected']
    ]
    def status = statuses[event.intValue()]
    if (status) {
        diagnosticIssue('alarmStatus', "Reported smoke notification: ${status.value}; smoke state is not cleared.")
        return diagnosticPublish(status)
    }
    diagnosticIssue('unsupported', 'Unknown or ambiguous smoke notification; previous state retained.')
    return null
}

private Boolean sensorSpecificJson(Map message, Map entry) {
    if (message.cc == 0x84 && message.cmd == 7 && message.values == []) {
        return recordSmokeWakeUp()
    }
    if (entry.request instanceof Map) {
        if (message.cc == 0x80 && message.cmd == 3 && entry.request.args == [] &&
            entry.response instanceof Map &&
            (diagnosticInteger(entry.response.level, 0, 100) || entry.response.level == 255) &&
            (!entry.response.containsKey('isLow') || entry.response.isLow instanceof Boolean)) {
            return diagnosticBattery(entry.response.isLow == true ? 255 : entry.response.level)
        }
        if (message.cc == 0x71 && message.cmd == 5 &&
            entry.request.args in [[[notificationType: 1]], [[notificationType: 1, notificationEvent: 0]]] &&
            entry.response instanceof Map &&
            (!entry.response.containsKey('notificationType') || entry.response.notificationType == 1)) {
            def parameters = entry.response.eventParameters
            return publishSmokeNotification(1, entry.response.notificationEvent,
                parameters instanceof Number ? [parameters] : parameters)
        }
        if (message.cc == 0x30 && message.cmd == 3 && entry.request.args == [2] &&
            entry.response instanceof Boolean) {
            return publishSmokeByte(entry.response ? 255 : 0)
        }
        return null
    }
    if (message.cc == 0x80 && message.cmd == 3 && entry.property == 'level') {
        return diagnosticBattery(entry.newValue)
    }
    if (message.cc == 0x71 && message.cmd == 5 && entry.notificationEvent instanceof Map) {
        def notification = entry.notificationEvent
        return publishSmokeNotification(notification.type, notification.event, notification.parameters)
    }
    def specific = entry.metadata instanceof Map ? entry.metadata.ccSpecific : null
    if (message.cc == 0x30 && message.cmd == 3 && specific instanceof Map &&
        specific.sensorType == 2 && entry.newValue instanceof Boolean) {
        return publishSmokeByte(entry.newValue ? 255 : 0)
    }
    if (message.cc == 0x71 && message.cmd == 5 && entry.property == 'Smoke Alarm' &&
        entry.propertyKey == 'Sensor status') {
        if (entry.newValue == 0) return publishSmokeNotification(1, 0, [2])
        if (entry.newValue == 1 || entry.newValue == 2) return publishSmokeNotification(1, entry.newValue, [])
        return null
    }
    if (message.cc == 0x71 && message.cmd == 5 && entry.property == 'Smoke Alarm') {
        def variables = [
            'Alarm status':[name:'smokeAlarmStatus',events:[3,6]],
            'Maintenance status':[name:'smokeMaintenanceStatus',events:[4,5]],
            'Periodic inspection status':[name:'smokeInspectionStatus',events:[7]],
            'Dust in device status':[name:'smokeDustStatus',events:[8]]
        ]
        def variable = variables[entry.propertyKey]
        if (variable && entry.newValue instanceof Number && entry.newValue.intValue() == entry.newValue) {
            if (entry.newValue == 0) return diagnosticPublish(name:variable.name,value:'idle')
            if (variable.events.contains(entry.newValue.intValue())) return publishSmokeNotification(1,entry.newValue,[])
        }
    }
    return null
}
