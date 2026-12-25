#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon

metadata {
    definition(name: 'oa@aeotec-radiator-thermostat', namespace: 'oa', author: 'Local', singleThreaded: true) {
        sensorMetadata()
        ['Thermostat', 'ThermostatHeatingSetpoint', 'ThermostatMode', 'ThermostatSetpoint',
         'ThermostatOperatingState', 'TemperatureMeasurement', 'Battery', 'Refresh'].each { capability it }
        attribute 'energySaveHeatingSetpoint', 'number'
        attribute 'thermostatModeCode', 'number'
        attribute 'valvePosition', 'number'
        attribute 'batteryMaintenance', 'string'
        attribute 'hardwareStatus', 'string'
        attribute 'minSetpoint', 'number'
        attribute 'maxSetpoint', 'number'
        attribute 'batteryReportValue', 'number'
        command 'Energy Save Setpoint: Set', [[name: 'Temperature (°C)', type: 'NUMBER', description: '8 to 28 °C, one decimal']]
        command 'Mode: Energy Save Heat'
        command 'Mode: Full Power'
    }
}

// Thermostat Mode values reported as supported in a Z-Wave JS interview.
private Map thermostatModes() {
    [0: 'off', 1: 'heat', 11: 'energy save heat', 15: 'full power']
}

// Setpoint types 1 (Heating) and 11 (Energy Save Heating); 8-28 °C from Thermostat Setpoint Capabilities.
private Map thermostatSetpoints() {
    [1: 'heatingSetpoint', 11: 'energySaveHeatingSetpoint']
}

private Map sensorProfile() {
    // Z-Wave Europe manual ZWA021 (ZC10-20076945) and owned unit report 0371/0002/0015; Alliance lists 0x0016.
    [fingerprint: '0371/0002/0015', parameters: (1..8).toList(),
     refreshExpected: ['temperature', 'thermostatMode', 'heatingSetpoint', 'energySaveHeatingSetpoint', 'battery'],
     refreshTimeout: 40, extraJsonReports: true, debugGetResponses: true]
}

private Map sensorCommandVersions() {
    [0x26: 1, 0x31: 5, 0x40: 2, 0x43: 2, 0x70: 1, 0x71: 3, 0x80: 1, 0x98: 1, 0x6C: 1]
}

def installed() {
    publishThermostatSupport()
    thermostatEnsureFullPowerChild()
    diagnosticSilenceArm()
}

def updated() {
    publishThermostatSupport()
    thermostatEnsureFullPowerChild()
    diagnosticSilenceArm()
}

private String thermostatFullPowerChildDni() {
    return "${device.deviceNetworkId}-full-power".toString()
}

private void thermostatEnsureFullPowerChild() {
    if (!matchingSensorDevice()) {
        log.warn 'Full Power switch child not created: unsupported or unknown thermostat fingerprint.'
        return
    }
    String dni = thermostatFullPowerChildDni()
    def child = getChildDevice(dni)
    if (child) {
        if (child.getDataValue('oaControl') != 'full-power') {
            log.warn "Full Power switch child ${dni} already exists but is not owned by this control."
            return
        }
    } else {
        try {
            String label = "${device.displayName} - Full Power".toString()
            child = addChildDevice('hubitat', 'Generic Component Switch', dni,
                [name: label, label: label, isComponent: false])
            if (!child) {
                log.warn "Full Power switch child ${dni} could not be created."
                return
            }
            child.updateDataValue('oaControl', 'full-power')
            log.info "Created Full Power switch child ${dni}."
        } catch (Exception error) {
            log.warn "Full Power switch child ${dni} could not be created: ${error.message}"
            return
        }
    }
    String mode = device.currentValue('thermostatMode', true)?.toString()
    if (mode in thermostatModes().values()) thermostatSyncFullPowerChild(mode)
}

private def thermostatFullPowerChild() {
    String dni = thermostatFullPowerChildDni()
    def child = getChildDevice(dni)
    return child?.deviceNetworkId == dni && child.getDataValue('oaControl') == 'full-power' ? child : null
}

private void thermostatSyncFullPowerChild(String mode) {
    def child = thermostatFullPowerChild()
    if (!child) return
    String value = mode == 'full power' ? 'on' : 'off'
    if (child.currentValue('switch') != value) child.parse([[name: 'switch', value: value]])
}

private void thermostatSetChildMode(child, String mode) {
    def registeredChild = thermostatFullPowerChild()
    if (!matchingSensorDevice() || !registeredChild || child?.id == null ||
        registeredChild.id?.toString() != child.id.toString()) {
        log.warn 'Full Power child command refused: child identity or thermostat fingerprint does not match.'
        return
    }
    def commands = setThermostatMode(mode)
    if (commands) diagnosticSendZwave('switch') { new hubitat.device.HubMultiAction(commands, hubitat.device.Protocol.ZWAVE) }
}

def componentOn(child) { thermostatSetChildMode(child, 'full power') }
def componentOff(child) { thermostatSetChildMode(child, 'heat') }

private void publishThermostatSupport() {
    def values = [
        supportedThermostatModes: groovy.json.JsonOutput.toJson(thermostatModes().values().toList()),
        supportedThermostatFanModes: '[]',
        minSetpoint: 8, maxSetpoint: 28]
    values.each { name, value ->
        if (device.currentValue(name)?.toString() != value.toString()) {
            Map event = [name: name, value: value]
            if (name in ['minSetpoint', 'maxSetpoint']) event.unit = '°C'
            sendEvent(event)
        }
    }
}

private List sensorRefreshCommands() {
    [zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType: 1).getJsonCMD(0x31, 'get', [1], 0x05),
     zwave.thermostatModeV2.thermostatModeGet().getJsonCMD(0x40, 'get', [], 0x03),
     zwave.thermostatSetpointV2.thermostatSetpointGet(setpointType: 1).getJsonCMD(0x43, 'get', [1], 0x03),
     zwave.thermostatSetpointV2.thermostatSetpointGet(setpointType: 11).getJsonCMD(0x43, 'get', [11], 0x03),
     zwave.batteryV1.batteryGet().getJsonCMD(0x80, 'get', [], 0x03),
     zwave.switchMultilevelV1.switchMultilevelGet().getJsonCMD(0x26, 'get', [], 0x03)]
}

private Number thermostatNumber(value) {
    def decimal = new BigDecimal(value.toString())
    return decimal.scale() <= 0 || decimal.remainder(BigDecimal.ONE) == 0 ?
        decimal.intValue() : decimal.setScale(1, BigDecimal.ROUND_HALF_UP)
}

private boolean thermostatValidSetpoint(value) {
    return value instanceof Number && Double.isFinite(value.doubleValue()) &&
        value >= 8 && value <= 28 && (value * 10) == Math.round(value * 10)
}

private def thermostatSetpointCommand(int type, value) {
    if (!matchingSensorDevice()) {
        log.warn 'Setpoint refused: unsupported or unknown thermostat fingerprint.'
        return
    }
    if (!thermostatValidSetpoint(value)) {
        log.warn 'Setpoint refused: use 8 to 28 °C with at most one decimal.'
        return
    }
    def requested = thermostatNumber(value)
    List expected = ["${thermostatSetpoints()[type]}:${requested}".toString()]
    if (state.diagnosticRequests?.switch?.expected == expected) {
        diagnosticDebug "Ignoring duplicate setpoint request while waiting for ${expected[0]}."
        return null
    }
    if (!diagnosticStartRequest('switch', expected, 32, null, false)) return null
    def set = zwave.thermostatSetpointV2.thermostatSetpointSet(setpointType: type, scale: 0, precision: 1,
        size: 2, scaledValue: new BigDecimal(requested.toString()))
    def get = zwave.thermostatSetpointV2.thermostatSetpointGet(setpointType: type)
    return delayBetween([zwaveSecureEncap(set.format()), zwaveSecureEncap(get.getJsonCMD(0x43, 'get', [type], 0x03))], 1000)
}

def setHeatingSetpoint(temperature) { thermostatSetpointCommand(1, temperature) }

def "Energy Save Setpoint: Set"(Number temperature) { thermostatSetpointCommand(11, temperature) }

def setThermostatMode(String mode) {
    String requested = mode?.trim()?.toLowerCase()
    def code = thermostatModes().find { key, name -> name == requested }?.key
    if (code == null) {
        log.warn "Thermostat mode refused: ${mode} is not supported by this radiator thermostat."
        return
    }
    if (!matchingSensorDevice()) {
        log.warn 'Thermostat mode refused: unsupported or unknown thermostat fingerprint.'
        return
    }
    if (!diagnosticStartRequest('switch', ["thermostatMode:${requested}".toString()], 32)) return null
    def set = zwave.thermostatModeV2.thermostatModeSet(mode: code)
    def get = zwave.thermostatModeV2.thermostatModeGet()
    return delayBetween([zwaveSecureEncap(set.format()), zwaveSecureEncap(get.getJsonCMD(0x40, 'get', [], 0x03))], 1000)
}

def heat() { setThermostatMode('heat') }
def off() { setThermostatMode('off') }
def "Mode: Energy Save Heat"() { setThermostatMode('energy save heat') }
def "Mode: Full Power"() { setThermostatMode('full power') }

private void thermostatUnsupported(String name) {
    log.warn "${name} refused: this radiator thermostat only heats and has no fan or cooling."
}

def auto() { thermostatUnsupported('Auto mode') }
def cool() { thermostatUnsupported('Cool mode') }
def emergencyHeat() { thermostatUnsupported('Emergency heat') }
def fanAuto() { thermostatUnsupported('Fan mode') }
def fanCirculate() { thermostatUnsupported('Fan mode') }
def fanOn() { thermostatUnsupported('Fan mode') }
def setThermostatFanMode(String mode) { thermostatUnsupported('Fan mode') }
def setCoolingSetpoint(temperature) { thermostatUnsupported('Cooling setpoint') }
def setSchedule(schedule) { log.warn 'Schedules refused: no device schedule support is implemented.' }

private Boolean publishSensorMeasurement(type, scale, value) {
    def sensors = [1: [name: 'temperature', units: [0: '°C', 1: '°F']]]
    return sensorMeasurement(sensors, type, scale, value)
}

// The hub's cached currentValue can still return the previous value right after sendEvent,
// so use the value just published and bypass the cache for the other attribute.
private void publishActiveSetpoint(Map published) {
    String mode = published.containsKey('thermostatMode') ? published.thermostatMode : device.currentValue('thermostatMode', true)
    String source = mode == 'heat' ? 'heatingSetpoint' : (mode == 'energy save heat' ? 'energySaveHeatingSetpoint' : null)
    if (!source) return
    def value = published.containsKey(source) ? published[source] : device.currentValue(source, true)
    if (value != null) sendEvent(name: 'thermostatSetpoint', value: value, unit: '°C')
}

private Boolean publishThermostatMode(value) {
    if (!diagnosticInteger(value, 0, 31)) {
        diagnosticIssue('invalid', 'Invalid thermostat mode report.')
        return false
    }
    sendEvent(name: 'thermostatModeCode', value: value)
    String mode = thermostatModes()[value.intValue()]
    if (!mode) {
        diagnosticIssue('unsupported', "Thermostat mode ${value} is not in the supported list; previous mode retained.")
        return null
    }
    publishThermostatSupport()
    diagnosticPublish(name: 'thermostatMode', value: mode)
    publishActiveSetpoint(thermostatMode: mode)
    thermostatSyncFullPowerChild(mode)
    return true
}

private Boolean publishThermostatSetpoint(type, scale, value) {
    String name = type instanceof Number && type.intValue() == type ? thermostatSetpoints()[type.intValue()] : null
    if (!name) {
        diagnosticIssue('unsupported', 'Unsupported thermostat setpoint type.')
        return null
    }
    if (scale != 0) {
        diagnosticIssue('unsupported', 'Thermostat setpoint is not reported in Celsius; previous setpoint retained.')
        return null
    }
    if (!(value instanceof Number) || !Double.isFinite(value.doubleValue()) || value < 0 || value > 100) {
        diagnosticIssue('invalid', 'Invalid thermostat setpoint report.')
        return false
    }
    def setpoint = thermostatNumber(value)
    diagnosticPublish(name: name, value: setpoint, unit: '°C')
    publishActiveSetpoint([(name): setpoint])
    return true
}

private Boolean publishValvePosition(value) {
    if (!diagnosticInteger(value, 0, 99)) {
        diagnosticIssue('invalid', 'Invalid valve position report.')
        return false
    }
    diagnosticPublish(name: 'valvePosition', value: value, unit: '%')
    // An open valve is treated as heating; position 0 is idle.
    sendEvent(name: 'thermostatOperatingState', value: value > 0 ? 'heating' : 'idle')
    return true
}

private Boolean publishThermostatNotification(type, event) {
    if (!diagnosticInteger(type, 0, 255) || !diagnosticInteger(event, 0, 255)) {
        diagnosticIssue('invalid', 'Invalid thermostat notification report.')
        return false
    }
    type = type.intValue()
    event = event.intValue()
    if (type == 8 && event in [0, 10, 11]) {
        return diagnosticPublish(name: 'batteryMaintenance', value: [0: 'ok', 10: 'replace soon', 11: 'replace now'][event])
    }
    if (type == 9 && event in [0, 1, 3]) {
        return diagnosticPublish(name: 'hardwareStatus', value: event == 0 ? 'ok' : 'failure')
    }
    diagnosticIssue('unsupported', "Notification type ${type} event ${event} is not mapped for this thermostat.")
    return null
}

def zwaveEvent(hubitat.zwave.commands.thermostatmodev2.ThermostatModeReport command) {
    return publishThermostatMode(command.mode)
}

def zwaveEvent(hubitat.zwave.commands.thermostatsetpointv2.ThermostatSetpointReport command) {
    return publishThermostatSetpoint(command.setpointType, command.scale, command.scaledValue)
}

def zwaveEvent(hubitat.zwave.commands.batteryv1.BatteryReport command) {
    return diagnosticBattery(command.batteryLevel)
}

def zwaveEvent(hubitat.zwave.commands.switchmultilevelv1.SwitchMultilevelReport command) {
    return publishValvePosition(command.value)
}

def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    return publishThermostatNotification(command.notificationType, command.event)
}

private Boolean sensorSpecificJson(Map message, Map entry) {
    if (message.ep != 0) return null
    if (entry.request instanceof Map) {
        def args = entry.request.args
        def response = entry.response
        if (message.cc == 0x40 && message.cmd == 3 && args == [] && response instanceof Map) {
            return publishThermostatMode(response.mode)
        }
        if (message.cc == 0x43 && message.cmd == 3 && args instanceof List && args.size() == 1 &&
            response instanceof Map && response.scale instanceof Map) {
            return publishThermostatSetpoint(args[0], response.scale.key, response.value)
        }
        if (message.cc == 0x80 && message.cmd == 3 && args == [] && response instanceof Map) {
            return diagnosticBattery(response.level)
        }
        if (message.cc == 0x26 && message.cmd == 3 && args == [] && response instanceof Map) {
            return publishValvePosition(response.currentValue)
        }
        return null
    }
    if (entry.containsKey('notificationEvent')) {
        def notification = entry.notificationEvent
        return publishThermostatNotification(notification.type, notification.event)
    }
    def metadata = entry.metadata instanceof Map ? entry.metadata : [:]
    if (message.cc == 0x40 && entry.property == 'mode') return publishThermostatMode(entry.newValue)
    if (message.cc == 0x43 && entry.property == 'setpoint') {
        // Z-Wave JS carries the setpoint scale only as a metadata unit; absent units are the reported Celsius scale.
        def scale = metadata.unit == null || metadata.unit == '°C' ? 0 : 1
        return publishThermostatSetpoint(entry.propertyKey, scale, entry.newValue)
    }
    if (message.cc == 0x80 && entry.property == 'level') return diagnosticBattery(entry.newValue)
    if (message.cc == 0x80 && entry.property == 'isLow') {
        diagnosticDebug "Battery low flag: ${entry.newValue}."
        return true
    }
    if (message.cc == 0x26 && entry.property == 'currentValue') return publishValvePosition(entry.newValue)
    if (message.cc == 0x71 && entry.property == 'Power Management' && entry.propertyKey == 'Battery maintenance status') {
        return publishThermostatNotification(8, entry.newValue)
    }
    if (message.cc == 0x71 && entry.property == 'System' && entry.propertyKey == 'Hardware status') {
        return publishThermostatNotification(9, entry.newValue)
    }
    return null
}

// FLiRS node: mode/Refresh timeouts count against health; a missing matching setpoint does not.
private boolean diagnosticHealthTracking() { true }

// Unsolicited reports in the capture were at most about 7 h apart before the device fell silent.
// Use a 24 h silence limit because the device can stop reporting while remaining online.
private int diagnosticSilenceLimitSeconds() { 86400 }
