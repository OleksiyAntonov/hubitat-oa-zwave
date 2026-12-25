import groovy.json.JsonOutput

#include oa.zwaveVersionDiagnostics
#include oa.zwaveDiagnostics
#include oa.zwavePowerCommon

metadata {
    definition(name: 'oa@fibaro-smart-plug', namespace: 'oa', author: 'Local', singleThreaded: true) {
        diagnosticMetadata()
        capability 'Switch'
        capability 'PowerMeter'
        capability 'EnergyMeter'
        capability 'Refresh'
        attribute 'deviceFingerprint', 'string'
        attribute 'meterCommandClassVersion', 'number'
        attribute 'lastNotification', 'string'
        command 'Diag Parameter: Read All'
        command 'Diag System: Get Version'
        attribute 'parameterValues', 'string'
        attribute 'parametersReadStatus', 'string'
        parameterProfiles().values().flatten().unique().each {
            attribute "parameter${it}", 'number'
        }
    }
    preferences {
        powerStartupPreferences()
        input name:'confirmed1001', type:'bool', defaultValue:false,
            title:'I confirmed the 1001 manual applies to this device',
            description:'Enables only reviewed manual parameter writes for this device.'
    }
}

private Map parameterProfiles() {
    [
        // Independently documented by ZC10-16035016's v2.0 manual, pages 12-18.
        '010F/0602/1001': [1, 2, 3, 10, 11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 30, 31, 32, 40, 41, 42, 43, 50],
        '010F/0602/1003': [1, 2, 3, 10, 11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 30, 31, 32, 40, 41, 42, 43, 50]
    ]
}

private Map diagnosticToolsProfile() {
    def fingerprint = device.getDataValue('MSR') ?: state.deviceFingerprint
    def normalized = fingerprint instanceof String ? fingerprint.replace('-', '/').toUpperCase(Locale.ROOT) : null
    def parameters = parameterProfiles()[normalized]
    return parameters ? [parameters:parameters] + diagnosticApprovedProfile(normalized, settings.confirmed1001 == true) : null
}

def "Diag Parameter: Read All"() {
    if (state.parametersPending || state.parameterWritePending) {
        log.warn 'Parameter read already in progress; wait for its reports or timeout.'
        return
    }
    def fingerprint = device.getDataValue('MSR') ?: state.deviceFingerprint
    def parameters = fingerprint instanceof String ?
        parameterProfiles()[fingerprint.replace('-', '/').toUpperCase(Locale.ROOT)] : null
    if (!parameters) {
        log.warn "Diag Parameter: Read All refused: no verified parameter list for fingerprint ${fingerprint ?: 'unknown'}."
        return
    }
    def commands = parameters.collect {
        zwaveSecureEncap(zwave.configurationV1.configurationGet(parameterNumber: it).format())
    }
    state.parametersPending = parameters.toList()
    diagnosticParametersStarted()
    state.parameterValues = [:]
    sendEvent(name: 'parameterValues', value: '{}')
    sendEvent(name: 'parametersReadStatus', value: "Requested parameters: ${parameters.join(', ')}")
    runIn(parameters.size() + 30, 'parametersReadTimeout')
    log.info "Diag Parameter: Read All requested: ${parameters.join(', ')}. Read-only; no settings written."
    if (fingerprint.replace('-', '/').equalsIgnoreCase('010F/0602/1001')) {
        log.info '1001 parameter IDs use its own v2.0 manual; reported values remain raw, with installed-firmware interpretations unverified.'
    }
    return delayBetween(commands, 1000)
}

def parametersReadTimeout() {
    def pending = state.parametersPending
    if (pending) {
        diagnosticParametersFinished()
        state.remove('parametersPending')
        def message = "Incomplete: no report for parameters ${pending.join(', ')}; missing values are unknown."
        sendEvent(name: 'parametersReadStatus', value: message)
        log.warn message
    }
}

def zwaveEvent(hubitat.zwave.commands.configurationv1.ConfigurationReport command) {
    def parameter = command.parameterNumber
    def value = command.scaledConfigurationValue
    if (!(parameter instanceof Number) || parameter < 1 || parameter > 255 ||
        parameter.intValue() != parameter || !(value instanceof Number) || value.longValue() != value) {
        diagnosticIssue('invalid', 'Ignoring invalid configuration parameter report.')
        return
    }
    def values = state.parameterValues ?: [:]
    values[parameter.intValue().toString()] = value
    state.parameterValues = values
    diagnosticParameterReport(parameter, value)
    sendEvent(name: 'parameterValues', value: JsonOutput.toJson(values))
    if (parameter.intValue() in parameterProfiles().values().flatten()) {
        sendEvent(name: "parameter${parameter.intValue()}", value: value)
    }
    log.info "Parameter ${parameter.intValue()} reported: ${value} (raw value)."
    def pending = state.parametersPending
    if (pending && pending.contains(parameter.intValue())) {
        pending = pending.findAll { it != parameter.intValue() }
        if (pending) {
            state.parametersPending = pending
            sendEvent(name: 'parametersReadStatus', value: "Waiting for parameters: ${pending.join(', ')}")
        } else {
            state.remove('parametersPending')
            unschedule('parametersReadTimeout')
            diagnosticParametersFinished()
            sendEvent(name: 'parametersReadStatus', value: 'Complete: all requested parameters reported.')
        }
    }
}

def on() {
    return setSwitch(true)
}

def off() {
    return setSwitch(false)
}

private List setSwitch(boolean enabled) {
    if (!diagnosticStartRequest('switch', [enabled ? 'switch:on' : 'switch:off'], 32)) return null
    short value = (short) (enabled ? 0xFF : 0x00)
    def setCommand = zwave.switchBinaryV1.switchBinarySet(switchValue: value).format()
    def getCommand = zwave.switchBinaryV1.switchBinaryGet().format()
    return delayBetween([
        zwaveSecureEncap(setCommand),
        zwaveSecureEncap(getCommand)
    ], 1000)
}

def refresh() {
    if (!diagnosticStartRequest('refresh', ['switch', 'power', 'energy'], 36)) return
    def commands = [zwave.switchBinaryV1.switchBinaryGet().format()]
    commands << zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType: 4, scale: 0).format()
    if (!state.deviceFingerprint) {
        commands << zwave.manufacturerSpecificV1.manufacturerSpecificGet().format()
    }

    def meterVersion = state.meterCommandClassVersion
    if (!(meterVersion instanceof Number)) {
        def requests = state.diagnosticRequests
        requests.refresh.awaitingMeterVersion = true
        state.diagnosticRequests = requests
        commands << zwave.versionV1.versionCommandClassGet(
            requestedCommandClass: (short) 0x32
        ).format()
    } else if (meterVersion == 1 || meterVersion == 2) {
        commands.addAll(meterReadCommands(meterVersion.intValue()))
    } else {
        log.warn "Meter command-class version ${meterVersion} is unsupported; no meter request sent."
    }

    return delayBetween(commands.collect { zwaveSecureEncap(it) }, 1000)
}

def parse(String description) {
    diagnosticMessage()
    if (diagnosticLegacyAlarmJson(description)) return
    if (parseVersionDiagnostics(description)) return
    if (parseDiagnosticAssociation(description)) return
    if (description == null || description.trim().isEmpty()) {
        diagnosticIssue('malformed', 'Ignoring empty Z-Wave message.')
        return
    }
    def command = zwave.parse(description, zwaveCommandClassVersions())
    if (command == null) {
        diagnosticIssue('unsupported', 'Unrecognized native Z-Wave message.')
        return
    }
    return zwaveEvent(command)
}

def zwaveEvent(hubitat.zwave.commands.securityv1.SecurityMessageEncapsulation command) {
    def encapsulated = command.encapsulatedCommand(zwaveCommandClassVersions())
    if (encapsulated == null) {
        diagnosticIssue('malformed', 'Ignoring unrecognized S0-secure Z-Wave command.')
        return
    }
    return zwaveEvent(encapsulated)
}

def zwaveEvent(hubitat.zwave.commands.crc16encapv1.Crc16Encap command) {
    if (command.commandClass == null || command.command == null || !(command.data instanceof List)) {
        diagnosticIssue('malformed', 'Ignoring incomplete CRC16 wrapper.')
        return
    }
    def version = zwaveCommandClassVersions()[command.commandClass.intValue()] ?: 1
    def encapsulated = zwave.getCommand(command.commandClass, command.command, command.data, version)
    if (encapsulated == null) {
        diagnosticIssue('malformed', 'Ignoring undecodable CRC16-encapsulated Z-Wave command.')
        return
    }
    return zwaveEvent(encapsulated)
}

def zwaveEvent(hubitat.zwave.commands.sensormultilevelv5.SensorMultilevelReport command) {
    if (command.sensorType != 4 || command.scale != 0) {
        diagnosticIssue('unsupported', 'Ignoring unsupported multilevel sensor type or scale.')
        return
    }
    if (!powerMeterFinite(command.scaledSensorValue)) {
        diagnosticIssue('invalid', 'Ignoring power sensor report with an invalid scaled value.')
        return
    }
    diagnosticPublish(name: 'power', value: command.scaledSensorValue, unit: 'W',
        descriptionText: "Power is ${command.scaledSensorValue} W")
}

def zwaveEvent(hubitat.zwave.commands.basicv1.BasicReport command) {
    publishBasicSwitch(command.value)
}

def zwaveEvent(hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport command) {
    publishSwitch(command.value)
}

def zwaveEvent(hubitat.zwave.commands.manufacturerspecificv1.ManufacturerSpecificReport command) {
    def identifiers = [command.manufacturerId, command.productTypeId, command.productId]
    if (!identifiers.every { it instanceof Number && it >= 0 && it <= 0xFFFF }) {
        diagnosticIssue('invalid', 'Ignoring manufacturer report with invalid fingerprint identifiers.')
        return
    }
    String fingerprint = String.format(
        '%04X/%04X/%04X',
        command.manufacturerId,
        command.productTypeId,
        command.productId
    )
    state.deviceFingerprint = fingerprint
    diagnosticReport('deviceFingerprint')
    sendEvent(
        name: 'deviceFingerprint',
        value: fingerprint,
        descriptionText: "Device fingerprint is ${fingerprint}"
    )
}

void zwaveEvent(hubitat.zwave.commands.versionv1.VersionCommandClassReport command) {
    if (command.requestedCommandClass != 0x32) {
        diagnosticIssue('unsupported', "Ignoring command-class version report for ${command.requestedCommandClass}.")
        return
    }
    if (!diagnosticInteger(command.commandClassVersion, 1, 255)) {
        diagnosticIssue('invalid', 'Ignoring meter version report with an invalid version.')
        return
    }

    int meterVersion = command.commandClassVersion.intValue()
    state.meterCommandClassVersion = meterVersion
    diagnosticReport('meterCommandClassVersion')
    sendEvent(
        name: 'meterCommandClassVersion',
        value: meterVersion,
        descriptionText: "Meter command-class version is ${meterVersion}"
    )
    boolean supported = meterVersion in [1, 2]
    if (!supported) {
        log.warn "Meter command-class version ${meterVersion} is unsupported; no meter request sent."
    }
    def requests = state.diagnosticRequests ?: [:]
    if (!requests.refresh?.awaitingMeterVersion) return
    requests.refresh.remove('awaitingMeterVersion')
    state.diagnosticRequests = requests
    if (!supported) return
    diagnosticSendZwave('refresh') {
        new hubitat.device.HubMultiAction(delayBetween(meterReadCommands(meterVersion).collect { zwaveSecureEncap(it) }, 1000),
            hubitat.device.Protocol.ZWAVE)
    }
}

def zwaveEvent(hubitat.zwave.commands.meterv1.MeterReport command) {
    if (state.meterCommandClassVersion != 1) {
        diagnosticIssue('unsupported', 'Ignoring Meter V1 report until the command-class version is confirmed.')
        return
    }
    publishMeterReport(command)
}

def zwaveEvent(hubitat.zwave.commands.meterv2.MeterReport command) {
    if (state.meterCommandClassVersion != 2) {
        diagnosticIssue('unsupported', 'Ignoring Meter V2 report until the command-class version is confirmed.')
        return
    }
    if (command.rateType != 1) {
        diagnosticIssue('unsupported', "Ignoring non-consumption or unspecified meter report (rate ${command.rateType}).")
        return
    }
    publishMeterReport(command)
}

def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    String detail = notificationDetail(command)
    if (detail == null) {
        diagnosticUnknownNativeNotification(command)
        return
    }
    diagnosticLegacyAlarmReport(command, 0)
    // Raw codes only: the reviewed sources do not document this plug's notification meanings.
    sendEvent(name: 'lastNotification', value: detail,
        descriptionText: "Notification report ${detail}; switch state is taken only from switch reports")
    // Not diagnosticIssue: its per-minute log limit would hide a notification arriving right after another.
    String message = "Native Notification ${detail} is not interpreted by this driver; device state unchanged."
    diagnosticCount('unsupported')
    sendEvent(name: 'diagnosticLastIssue', value: "unsupported: ${message}")
    log.warn message
}

private String notificationDetail(command) {
    def type = command.notificationType
    def event = command.event
    if (!diagnosticInteger(type, 0, 255) || !diagnosticInteger(event, 0, 255)) return null
    def parameters = command.eventParameter instanceof List ? command.eventParameter : []
    if (!parameters.every { diagnosticInteger(it, 0, 255) }) return null
    String hex = parameters ? parameters.collect { String.format(Locale.ROOT, '0x%02X', it.intValue()) }.join(' ') : 'none'
    String.format(Locale.ROOT, 'type 0x%02X event 0x%02X parameters %s', type.intValue(), event.intValue(), hex)
}

def zwaveEvent(hubitat.zwave.Command command) {
    diagnosticIssue('unsupported', "Ignoring unsupported Z-Wave command ${command.class.simpleName}.")
}

private List meterReadCommands(int meterVersion) {
    if (meterVersion == 1) {
        return [zwave.meterV1.meterGet().format()]
    }
    if (meterVersion == 2) {
        return [
            zwave.meterV2.meterGet(properties1: (short) (2 << 3)).format(),
            zwave.meterV2.meterGet(properties1: (short) 0).format()
        ]
    }
    log.warn "Meter command-class version ${meterVersion} is unsupported; no meter request sent."
    return []
}

private void publishMeterReport(command) {
    if (command.meterType != 1) {
        diagnosticIssue('unsupported', "Ignoring non-electric meter report (type ${command.meterType}).")
        return
    }
    if (!powerMeterFinite(command.scaledMeterValue)) {
        diagnosticIssue('invalid', 'Ignoring meter report with a missing or invalid scaled value.')
        return
    }

    if (command.scale != 0 && command.scale != 2) {
        diagnosticIssue('unsupported', "Ignoring unsupported electric meter scale ${command.scale}.")
        return
    }
    def measurement = powerMeterDefinition(command.scale)
    diagnosticPublish(name:measurement.name, value:command.scaledMeterValue, unit:measurement.unit,
        descriptionText:"${measurement.label} is ${command.scaledMeterValue} ${measurement.unit}")
}

private void publishSwitch(value) {
    if (!(value instanceof Number)) {
        diagnosticIssue('invalid', 'Ignoring switch report with a missing or invalid value.')
        return
    }
    if (value == 0) {
        diagnosticPublish(name: 'switch', value: 'off')
    } else if (value == 0xFF) {
        diagnosticPublish(name: 'switch', value: 'on')
    } else {
        diagnosticIssue('invalid', "Ignoring non-binary switch report value ${value}.")
    }
}

private void publishBasicSwitch(value) {
    if (!(value instanceof Number)) {
        diagnosticIssue('invalid', 'Ignoring Basic report with a missing or invalid value.')
        return
    }
    if (value == 0) {
        diagnosticPublish(name: 'switch', value: 'off')
    } else if ((value > 0 && value <= 99) || value == 0xFF) {
        diagnosticPublish(name: 'switch', value: 'on')
    } else {
        diagnosticIssue('invalid', "Ignoring unknown Basic report value ${value}.")
    }
}

private Map zwaveCommandClassVersions() {
    int meterVersion = state.meterCommandClassVersion == 2 ? 2 : 1
    [
        0x20: 1,
        0x25: 1,
        0x31: 5,
        0x32: meterVersion,
        0x56: 1,
        0x70: 1,
        0x71: 3,
        0x72: 1,
        0x86: 1,
        0x98: 1
    ]
}
