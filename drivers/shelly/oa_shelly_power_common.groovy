library(author: 'Local', name: 'shellyPowerCommon', namespace: 'oa', description: 'Shared Shelly Wave metering and diagnostics')

def refresh() {
    def profile = deviceProfile()
    if (!profile) {
        log.warn 'Refresh refused: no supported Shelly fingerprint.'
        return
    }
    if (!diagnosticStartRequest('refresh', profile.relay ? ['switch', 'power', 'energy'] : ['power', 'energy'], 33)) return
    def commands = []
    if (profile.relay) {
        commands << zwave.switchBinaryV1.switchBinaryGet()
    }
    commands.addAll([powerMeterV4Get(2), powerMeterV4Get(0)])
    return sendSecure(commands)
}

private Map deviceProfile() {
    def profile = firmwareProfile(shellyProfile())
    String msr = device.getDataValue('MSR')?.trim()
    if (msr) {
        return msr.replace('-', '/').equalsIgnoreCase(profile.fingerprint) ? profile : null
    }
    def ids = ['manufacturer', 'deviceType', 'deviceId'].collect {
        device.getDataValue(it)?.trim()
    }
    if (!ids.every { it ==~ /[0-9]{1,5}/ }) return null
    def numbers = ids.collect { Integer.parseInt(it) }
    if (numbers.any { it > 0xFFFF }) return null
    return numbers.collect { String.format(Locale.ROOT, '%04X', it) }.join('/') == profile.fingerprint ?
        profile : null
}

// Without a version report the full list stays; removed parameters then time out as unknown.
// Added parameters and the reboot action need a reported firmware version.
private Map firmwareProfile(Map profile) {
    String major = state.diagnosticFirmwareVersions?.getAt(0)?.tokenize('.')?.getAt(0)
    if (!major?.isInteger()) return profile
    int firmware = major.toInteger()
    def result = profile
    def removed = profile.removedParameters
    if (removed && firmware >= removed.sinceMajor) {
        result = result + [parameters: result.parameters - removed.numbers]
    }
    def added = profile.addedParameters
    if (added && firmware >= added.sinceMajor) {
        result = result + [parameters: (result.parameters + added.numbers).sort(),
            firmwareWrites: added.writes ?: [:], rebootParameter: added.rebootParameter]
    }
    return result
}

private Map diagnosticToolsProfile() {
    def profile = deviceProfile()
    if (!profile) return null
    def tools = profile + diagnosticApprovedProfile(profile.fingerprint)
    return profile.firmwareWrites ? tools + [writes: (tools.writes ?: [:]) + profile.firmwareWrites] : tools
}

def "Diag Parameter: Read All"() {
    if (state.parametersPending || state.parameterWritePending) {
        log.warn 'Parameter operation already in progress; wait for its reports or timeout.'
        return
    }
    def numbers = deviceProfile()?.parameters
    if (!numbers) {
        log.warn 'Diag Parameter: Read All refused: no supported Shelly fingerprint.'
        return
    }
    def commands = numbers.collect { zwaveSecureEncap(zwave.configurationV1.configurationGet(parameterNumber: it)) }
    state.parametersPending = numbers
    diagnosticParametersStarted()
    state.parameterValues = [:]
    sendEvent(name: 'parameterValues', value: '{}')
    sendEvent(name: 'parametersReadStatus', value: "Requested parameters: ${numbers.join(', ')}")
    runIn(numbers.size() + 30, 'parametersReadTimeout')
    return delayBetween(commands, 1000)
}

def parametersReadTimeout() {
    def pending = state.remove('parametersPending')
    if (pending) {
        diagnosticParametersFinished()
        def message = "Incomplete: no report for parameters ${pending.join(', ')}; missing values are unknown."
        sendEvent(name: 'parametersReadStatus', value: message)
        log.warn message
    }
}

private void recordParameter(rawParameter, value) {
    if (!(rawParameter instanceof Number) || rawParameter.intValue() != rawParameter ||
        !(rawParameter.intValue() in (deviceProfile()?.parameters ?: [])) ||
        !(value instanceof Number) || value.longValue() != value) {
        diagnosticIssue('invalid', 'Ignoring invalid or unsupported configuration parameter response.')
        return
    }
    int parameter = rawParameter.intValue()
    def pending = state.parametersPending
    def write = state.parameterWritePending
    if (!pending?.contains(parameter) && write?.parameter != parameter) {
        diagnosticDebug "Ignoring parameter ${parameter} outside the pending read or write."
        return
    }
    def values = state.parameterValues ?: [:]
    values[parameter.toString()] = value
    state.parameterValues = values
    sendEvent(name: "parameter${parameter}", value: value)
    sendEvent(name: 'parameterValues', value: JsonOutput.toJson(values))
    diagnosticParameterReport(parameter, value)
    log.info "Parameter Report: id: ${parameter}, value: ${value}"
    if (write?.parameter == parameter) {
        return
    }
    pending = pending.findAll { it != parameter }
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

private void parseZwaveJsResponse(String description) {
    def message
    try {
        message = new JsonSlurper().parseText(description)
    } catch (groovy.json.JsonException error) {
        diagnosticIssue('malformed', 'Invalid Z-Wave JS JSON response.')
        return
    }
    if (!(message instanceof Map)) {
        diagnosticIssue('malformed', 'Invalid Z-Wave JS response envelope.')
        return
    }
    if (message.ep == 0 && ((shellyProfile().relay && message.cc == 0x25 && message.cmd == 0x03) ||
        (message.cc == 0x32 && message.cmd == 0x02))) {
        if (!(message.values instanceof List) || message.values.isEmpty()) {
            diagnosticIssue('invalid', "Z-Wave JS measurement message has no values (CC ${message.cc}).")
            return
        }
        message.values.each { entry -> parseMeasurement(message.cc, entry) }
        return
    }
    if (message.ep == 0 && message.cc == 0x70 && message.cmd == 0x06) {
        if (!(message.values instanceof List) || message.values.isEmpty()) {
            log.warn 'Configuration query returned no values.'
            return
        }
        message.values.each { entry ->
            def request = entry instanceof Map ? entry.request : null
            if (request instanceof Map && request.methodName == 'get' &&
                request.nodeId instanceof Number && request.args instanceof List && request.args.size() == 1) {
                recordParameter(request.args[0], entry.response)
            } else {
                diagnosticIssue('unsupported', 'Ignoring configuration message without a matching Get context.')
            }
        }
        return
    }
    def context = ['cc', 'cmd', 'ep'].collect { key ->
        message[key] instanceof Number ? message[key] : '?'
    }
    diagnosticIssue('unsupported', "Unhandled Z-Wave JS message: CC ${context[0]}, command ${context[1]}, endpoint ${context[2]}.")
}

private void parseMeasurement(Number cc, entry) {
    if (!(entry instanceof Map)) {
        diagnosticIssue('invalid', "Invalid Z-Wave JS measurement entry (CC ${cc}).")
        return
    }
    def request = entry.request
    if (request instanceof Map && request.methodName == 'get' && request.nodeId instanceof Number) {
        def response = entry.response
        if (!(response instanceof Map)) {
            diagnosticIssue('invalid', "No measurement returned by Z-Wave JS Get (CC ${cc}).")
        } else if (cc == 0x25) {
            publishJsSwitch(response.currentValue)
        } else {
            def scale = response.scale
            publishMeter(response.type, response.rateType, scale instanceof Map ? scale.key : scale, response.value)
        }
    } else if (!entry.containsKey('request') && entry.endpoint == 0 && entry.commandClass == cc &&
        entry.containsKey('newValue')) {
        if (cc == 0x25 && entry.property == 'currentValue') {
            publishJsSwitch(entry.newValue)
        } else if (cc == 0x32 && entry.property == 'value') {
            def specific = entry.metadata instanceof Map ? entry.metadata.ccSpecific : null
            if (specific instanceof Map) {
                publishMeter(specific.meterType, specific.rateType, specific.scale, entry.newValue)
            } else {
                diagnosticIssue('invalid', 'Ignoring meter value notification without meter type, rate and scale metadata.')
            }
        }
    } else {
        diagnosticIssue('unsupported', "Ignoring Z-Wave JS measurement entry without Get or value-update context (CC ${cc}).")
    }
}

private void publishJsSwitch(value) {
    if (deviceProfile()?.relay != true) return
    if (value instanceof Boolean) {
        diagnosticPublish(name: 'switch', value: value ? 'on' : 'off')
    } else {
        diagnosticIssue('invalid', 'Ignoring Z-Wave JS switch state that is not a boolean.')
    }
}

private List sendSecure(List commands) {
    return delayBetween(commands.collect { zwaveSecureEncap(it.format()) }, 1000)
}

private Map commandVersions() {
    // Decode the leading fields shared by the newer reports and these Hubitat classes.
    def versions = [0x32: 4, 0x70: 1, 0x71: 3, 0x98: 1]
    if (shellyProfile().relay) {
        versions.putAll([(0x20): 1, (0x25): 1])
    }
    return versions
}

def parse(String description) {
    diagnosticMessage()
    if (diagnosticLegacyAlarmJson(description)) return
    if (parseVersionDiagnostics(description)) return
    if (parseDiagnosticAssociation(description)) return
    if (description?.trim()?.startsWith('{')) {
        parseZwaveJsResponse(description)
        return
    }
    def command = description?.trim() ? zwave.parse(description, commandVersions()) : null
    if (command == null) {
        diagnosticIssue('unsupported', 'Ignoring unrecognized Z-Wave message.')
        return
    }
    return zwaveEvent(command)
}

def zwaveEvent(hubitat.zwave.commands.securityv1.SecurityMessageEncapsulation command) {
    def inner = command.encapsulatedCommand(commandVersions())
    if (inner == null) {
        diagnosticIssue('malformed', 'Ignoring undecodable secure Z-Wave message.')
        return
    }
    return zwaveEvent(inner)
}

def zwaveEvent(hubitat.zwave.commands.configurationv1.ConfigurationReport command) {
    recordParameter(command.parameterNumber, command.scaledConfigurationValue)
}

def zwaveEvent(hubitat.zwave.commands.meterv4.MeterReport command) {
    if (command.scale2 != null && command.scale2 != 0) {
        diagnosticIssue('unsupported', 'Ignoring extended meter scale.')
        return
    }
    publishMeter(command.meterType, command.rateType, command.scale, command.scaledMeterValue)
}

private void publishMeter(type, rate, scale, value) {
    if (type != 1 || rate != 1 || (scale != 0 && scale != 2) ||
        !powerMeterFinite(value)) {
        diagnosticIssue('invalid', 'Ignoring unsupported or invalid meter report.')
        return
    }
    def measurement = powerMeterDefinition(scale)
    diagnosticPublish(name:measurement.name, value:value, unit:measurement.unit)
}

def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    diagnosticUnknownNativeNotification(command)
}

def zwaveEvent(hubitat.zwave.Command command) {
    diagnosticIssue('unsupported', "Ignoring unsupported Z-Wave command: ${command.class.simpleName}.")
}
