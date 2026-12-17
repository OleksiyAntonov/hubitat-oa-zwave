import groovy.json.JsonOutput

#include oa.zwaveVersionDiagnostics
#include oa.zwaveDiagnostics
#include oa.zwavePowerCommon

metadata {
    definition(name: 'oa@aeotec-smart-switch', namespace: 'oa', author: 'Local', singleThreaded: true) {
        diagnosticMetadata()
        capability 'Switch'
        capability 'PowerMeter'
        capability 'EnergyMeter'
        capability 'VoltageMeasurement'
        capability 'CurrentMeter'
        capability 'Refresh'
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
        input name:'repeaterOnly', type:'bool', title:'Repeater only (relay unusable)', defaultValue:false,
            description:'Blocks On, Off and Refresh without sending commands. Also turn off the startup state read. Disable device reports separately with manual parameter writes.'
    }
}

private Map parameterProfiles() {
    ['0371/0003/00AF': [4, 8, 9, 10, 18, 20, 80, 81, 82, 91, 92, 93, 101, 111]]
}

private String switchFingerprint() {
    String msr = device.getDataValue('MSR')?.trim()
    if (msr) return msr.replace('-', '/').toUpperCase(Locale.ROOT)
    // Devices included before MSR was stored expose only Hubitat's decimal interview identifiers.
    def ids = ['manufacturer', 'deviceType', 'deviceId'].collect { device.getDataValue(it)?.toString()?.trim() }
    if (!ids.every { it ==~ /[0-9]{1,5}/ }) return null
    def values = ids.collect { Integer.parseInt(it, 10) }
    if (values.any { it > 0xFFFF }) return null
    return values.collect { String.format(Locale.ROOT, '%04X', it) }.join('/')
}

private Map diagnosticToolsProfile() {
    def fingerprint = switchFingerprint()
    def parameters = parameterProfiles()[fingerprint]
    return parameters ? [parameters:parameters] + diagnosticApprovedProfile(fingerprint) : null
}

def "Diag Parameter: Read All"() {
    if (state.parametersPending || state.parameterWritePending) {
        log.warn 'Parameter read already in progress; wait for its reports or timeout.'
        return
    }
    def fingerprint = switchFingerprint()
    def parameters = parameterProfiles()[fingerprint]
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
        return false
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
    return true
}

def on() {
    return setSwitch(true)
}

def off() {
    return setSwitch(false)
}

private List setSwitch(boolean enabled) {
    if (settings?.repeaterOnly == true) {
        log.warn 'Switch command refused: repeater-only mode; no relay command sent.'
        return null
    }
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
    if (settings?.repeaterOnly == true) {
        log.warn 'Refresh refused: repeater-only mode; no switch or meter query sent.'
        return
    }
    // Periodic reports omit voltage/current (parameter 101 = 3); only a manual Refresh requests them.
    boolean electrical = state.powerStartupRead != true
    def expected = ['switch', 'power', 'energy'] + (electrical ? ['voltage', 'amperage'] : [])
    if (!diagnosticStartRequest('refresh', expected, electrical ? 35 : 33)) return
    def scales = [2, 0] + (electrical ? [4, 5] : [])
    def commands = [zwave.switchBinaryV1.switchBinaryGet().format()] +
        scales.collect { powerMeterV4Get(it).format() }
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
        return false
    }
    return zwaveEvent(encapsulated)
}

def zwaveEvent(hubitat.zwave.commands.supervisionv1.SupervisionGet command) {
    def encapsulated = command.encapsulatedCommand(zwaveCommandClassVersions())
    def result
    if (encapsulated == null) {
        diagnosticIssue('malformed', 'Received a Supervision Get without a decodable command.')
        result = false
    } else {
        result = zwaveEvent(encapsulated)
    }
    def report = zwave.supervisionV1.supervisionReport(
        sessionID: command.sessionID,
        reserved: 0,
        moreStatusUpdates: false,
        status: result == true ? 0xFF : (result == false ? 0x02 : 0x00),
        duration: 0
    ).format()
    sendHubCommand(new hubitat.device.HubAction(
        zwaveSecureEncap(report),
        hubitat.device.Protocol.ZWAVE
    ))
}

def zwaveEvent(hubitat.zwave.commands.basicv1.BasicReport command) {
    return publishBasicSwitch(command.value)
}

def zwaveEvent(hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport command) {
    return publishSwitch(command.value)
}

def zwaveEvent(hubitat.zwave.commands.meterv4.MeterReport command) {
    if (command.meterType != 1) {
        diagnosticIssue('unsupported', "Ignoring non-electric meter report (type ${command.meterType}).")
        return
    }
    if (command.rateType != 1) {
        diagnosticIssue('unsupported', "Ignoring non-consumption or unspecified meter report (rate ${command.rateType}).")
        return
    }
    if (!powerMeterFinite(command.scaledMeterValue)) {
        diagnosticIssue('invalid', 'Ignoring meter report with a missing or invalid scaled value.')
        return false
    }
    if (command.scale2 != null && command.scale2 != 0) {
        diagnosticIssue('unsupported', "Ignoring extended meter scale ${command.scale2}:${command.scale}.")
        return
    }

    if (!(command.scale instanceof Number) || !(command.scale.intValue() in [0, 2, 4, 5])) {
        diagnosticIssue('unsupported', "Ignoring unsupported electric meter scale ${command.scale}.")
        return null
    }
    def measurement = powerMeterDefinition(command.scale)
    diagnosticPublish(name:measurement.name, value:command.scaledMeterValue, unit:measurement.unit,
        descriptionText:"${measurement.label} is ${command.scaledMeterValue} ${measurement.unit}")
    return true
}

def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    diagnosticUnknownNativeNotification(command)
    return null
}

def zwaveEvent(hubitat.zwave.Command command) {
    diagnosticIssue('unsupported', "Ignoring unsupported Z-Wave command ${command.class.simpleName}.")
    return null
}

private Boolean publishSwitch(value) {
    if (!(value instanceof Number)) {
        diagnosticIssue('invalid', 'Ignoring switch report with a missing or invalid value.')
        return false
    }
    if (value == 0) {
        diagnosticPublish(name: 'switch', value: 'off')
    } else if (value == 0xFF) {
        diagnosticPublish(name: 'switch', value: 'on')
    } else {
        diagnosticIssue('invalid', "Ignoring non-binary switch report value ${value}.")
        return false
    }
    return true
}

private Boolean publishBasicSwitch(value) {
    if (!(value instanceof Number)) {
        diagnosticIssue('invalid', 'Ignoring Basic report with a missing or invalid value.')
        return false
    }
    if (value == 0) {
        diagnosticPublish(name: 'switch', value: 'off')
    } else if ((value > 0 && value <= 99) || value == 0xFF) {
        diagnosticPublish(name: 'switch', value: 'on')
    } else {
        diagnosticIssue('invalid', "Ignoring unknown Basic report value ${value}.")
        return false
    }
    return true
}

private Map zwaveCommandClassVersions() {
    [
        0x20: 1,
        0x25: 1,
        0x32: 4,
        0x6C: 1,
        0x70: 1,
        0x71: 3,
        0x98: 1,
        0x9F: 1
    ]
}
