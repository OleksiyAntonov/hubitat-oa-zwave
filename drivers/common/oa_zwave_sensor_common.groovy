library(author: 'Local', name: 'zwaveSensorCommon', namespace: 'oa', description: 'Read-only sensor transport, manual reads and Z-Wave JS envelopes')

// Called by the including driver or its product library.
@SuppressWarnings('UnusedPrivateMethod')
private void sensorMetadata() {
    diagnosticMetadata()
    command 'Diag Parameter: Read All'
    command 'Diag System: Get Version'
    attribute 'parameterValues', 'string'
    attribute 'parametersReadStatus', 'string'
    sensorProfile().parameters.each { attribute "parameter${it}", 'number' }
    // Only drivers that #include oa.zwaveWakeUpDiagnostics may set wakeUpTimeout.
    if (sensorProfile().wakeUpTimeout) wakeUpMetadata()
}

// Hooks for oa.zwaveWakeUpDiagnostics.
@SuppressWarnings('UnusedPrivateMethod')
private boolean wakeUpDiagnosticsAllowed() {
    return matchingSensorDevice() && sensorProfile().wakeUpTimeout
}

@SuppressWarnings('UnusedPrivateMethod')
private int wakeUpDiagnosticsTimeout() {
    return sensorProfile().wakeUpTimeout
}

// Null means the Wake Up interval cannot be set.
@SuppressWarnings(['UnusedPrivateMethod', 'ReturnsNullInsteadOfEmptyCollection'])
private Map wakeUpIntervalSetLimits() {
    return sensorProfile().wakeUpTimeout ? sensorProfile().wakeUpIntervalLimits : null
}

private boolean matchingSensorDevice() {
    String msr = device.getDataValue('MSR')?.trim()
    if (msr) return msr.replace('-', '/').equalsIgnoreCase(sensorProfile().fingerprint)
    def ids = ['manufacturer', 'deviceType', 'deviceId'].collect { device.getDataValue(it)?.toString()?.trim() }
    if (!ids.every { it ==~ /[0-9]{1,5}/ }) return false
    def values = ids.collect { Integer.parseInt(it) }
    if (values.any { it > 0xFFFF }) return false
    return values.collect { String.format(Locale.ROOT, '%04X', it) }.join('/') == sensorProfile().fingerprint
}

// Hook for oa.zwaveDiagnostics; null denies access for an unrecognized device.
@SuppressWarnings(['UnusedPrivateMethod', 'ReturnsNullInsteadOfEmptyCollection'])
private Map diagnosticToolsProfile() {
    if (!matchingSensorDevice()) return null
    def profile = sensorProfile()
    return [parameters:profile.parameters] + diagnosticApprovedProfile(profile.fingerprint, false,
        profile.acknowledgedZwa008 == true, profile.experimentalZwa008Led == true)
}

def refresh() {
    if (!matchingSensorDevice()) {
        log.warn 'Refresh refused: unsupported or unknown sensor fingerprint.'
        return
    }
    if (!diagnosticStartRequest('refresh', sensorProfile().refreshExpected, sensorProfile().refreshTimeout)) return
    return delayBetween(sensorRefreshCommands().collect { zwaveSecureEncap(it) }, 1000)
}

def "Diag Parameter: Read All"() {
    if (!matchingSensorDevice()) {
        log.warn 'Diag Parameter: Read All refused: unsupported or unknown sensor fingerprint.'
        return
    }
    if (state.parametersPending || state.parameterWritePending || state.sensorReadOnlyProbe) {
        log.warn 'Parameter operation already pending; wait for completion or timeout.'
        return
    }
    def numbers = sensorProfile().parameters
    if (!numbers) {
        log.warn 'Diag Parameter: Read All refused: no documented readable parameters for this product.'
        return
    }
    def commands = numbers.collect {
        zwaveSecureEncap(zwave.configurationV1.configurationGet(parameterNumber: it).format())
    }
    state.parametersPending = numbers.toList()
    state.parameterValues = [:]
    diagnosticParametersStarted()
    sendEvent(name: 'parameterValues', value: '{}')
    sendEvent(name: 'parametersReadStatus', value: "Requested parameters: ${numbers.join(', ')}")
    runIn(numbers.size() + 30, 'parametersReadTimeout')
    log.info 'Reading documented parameters only; values are raw and published defaults are not current settings.'
    return delayBetween(commands, 1000)
}

def parametersReadTimeout() {
    def pending = state.remove('parametersPending')
    if (!pending) return
    diagnosticParametersFinished()
    String message = "Incomplete: no report for parameters ${pending.join(', ')}; missing values are unknown."
    sendEvent(name: 'parametersReadStatus', value: message)
    log.warn message
}

def "Diag Read-only: Probe undocumented values"() {
    if (!matchingSensorDevice()) {
        log.warn 'Read-only probe refused: unsupported or unknown sensor fingerprint.'
        return
    }
    def profileNumbers = sensorProfile().readOnlyProbeParameters
    if (!(profileNumbers instanceof List) || profileNumbers.isEmpty()) {
        log.warn 'Read-only probe refused: no product-specific probe list is approved.'
        return
    }
    if (state.parametersPending || state.parameterWritePending || state.sensorReadOnlyProbe) {
        log.warn 'Read-only probe refused: another parameter operation is pending.'
        return
    }
    def numbers = profileNumbers
    def commands = numbers.collect { number ->
        def request = zwave.configurationV1.configurationGet(parameterNumber:number)
        zwaveSecureEncap(request.getJsonCMD(0x70, 'get', [number], 0x06))
    }
    def supported = zwave.sensorMultilevelV5.sensorMultilevelSupportedGetSensor()
    commands << zwaveSecureEncap(supported.getJsonCMD(0x31, 'getSupportedSensorTypes', [], 0x02))
    state.sensorReadOnlyProbe = [parameters:numbers.toList(), sensorTypes:true]
    runIn(30, 'sensorReadOnlyProbeTimeout')
    log.info "Read-only probe requested undocumented parameters ${numbers.join(', ')} and supported Multilevel Sensor types; results are raw and missing responses remain unknown."
    return delayBetween(commands, 1000)
}

def sensorReadOnlyProbeTimeout() {
    def pending = state.remove('sensorReadOnlyProbe')
    if (!pending) return
    def missing = []
    if (pending.parameters) missing << "parameters ${pending.parameters.join(', ')}"
    if (pending.sensorTypes) missing << 'supported Multilevel Sensor types'
    log.info "Read-only probe incomplete; no response for ${missing.join(' and ')}. Missing values remain unknown."
}

private boolean sensorReadOnlyProbeResponse(Map message, Map entry) {
    def pending = state.sensorReadOnlyProbe
    if (!(pending instanceof Map) || !(entry.request instanceof Map)) return false
    def request = entry.request
    if (!(request.nodeId instanceof Number) || request.nodeId.longValue() != request.nodeId ||
        request.nodeId < 1 || request.nodeId > 9007199254740991L) return false
    if (message.ep == 0 && message.cc == 0x70 && message.cmd == 6 &&
        request.methodName == 'get' && request.args instanceof List && request.args.size() == 1 &&
        request.args[0] instanceof Number && request.args[0].intValue() in pending.parameters) {
        int number = request.args[0].intValue()
        log.info "Read-only probe parameter ${number}: raw response ${groovy.json.JsonOutput.toJson(entry.response)}."
        pending.parameters = pending.parameters - number
        state.sensorReadOnlyProbe = pending
        sensorReadOnlyProbeFinished(pending)
        return true
    }
    if (message.ep == 0 && message.cc == 0x31 && message.cmd == 2 &&
        request.methodName == 'getSupportedSensorTypes' && request.args == []) {
        log.info "Read-only probe supported Multilevel Sensor types: raw response ${groovy.json.JsonOutput.toJson(entry.response)}."
        pending.sensorTypes = false
        state.sensorReadOnlyProbe = pending
        sensorReadOnlyProbeFinished(pending)
        return true
    }
    return false
}

private void sensorReadOnlyProbeFinished(Map pending) {
    if (pending.parameters || pending.sensorTypes) return
    state.remove('sensorReadOnlyProbe')
    unschedule('sensorReadOnlyProbeTimeout')
    log.info 'Read-only probe complete.'
}

private Boolean recordSensorParameter(number, value) {
    if (!(number instanceof Number) || number.intValue() != number ||
        !(number.intValue() in sensorProfile().parameters) ||
        !(value instanceof Number) || value.longValue() != value) {
        diagnosticIssue('invalid', 'Invalid or undocumented configuration parameter response.')
        return false
    }
    int parameter = number.intValue()
    def values = state.parameterValues ?: [:]
    values[parameter.toString()] = value
    state.parameterValues = values
    diagnosticParameterReport(parameter, value)
    sendEvent(name: "parameter${parameter}", value: value)
    sendEvent(name: 'parameterValues', value: groovy.json.JsonOutput.toJson(values))
    def parameterObserver = sensorProfile().parameterObserver
    if (parameterObserver instanceof Closure) parameterObserver(parameter, value)
    if (parameter == sensorProfile().powerParameter) {
        def mode = sensorProfile().powerModes.find { key, name -> key == value }?.value
        if (mode) diagnosticPublish(name: 'powerSource', value: mode)
        else diagnosticIssue('invalid', 'Unrecognized observed power mode; previous power-source state retained, current source is unknown.')
    }
    def pending = state.parametersPending
    if (pending?.contains(parameter)) {
        pending = pending - parameter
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

private Map sensorDecodeVersions() {
    return [(0x71): 3] + sensorCommandVersions()
}

def parse(String description) {
    diagnosticMessage()
    sensorProfile().messageObserver?.call(description)
    if (!matchingSensorDevice()) {
        diagnosticIssue('unsupported', 'Message ignored: unsupported or unknown sensor fingerprint.')
        return
    }
    if (parseVersionDiagnostics(description)) return
    if (sensorProfile().wakeUpTimeout && parseWakeUpDiagnostics(description)) return
    if (parseDiagnosticAssociation(description)) return
    if (description?.trim()?.startsWith('{')) return parseSensorJson(description)
    def command = description?.trim() ? zwave.parse(description, sensorDecodeVersions()) : null
    if (!command) {
        diagnosticIssue('malformed', 'Undecodable sensor message.')
        return
    }
    return zwaveEvent(command)
}

def zwaveEvent(hubitat.zwave.commands.securityv1.SecurityMessageEncapsulation command) {
    def inner = command.encapsulatedCommand(sensorDecodeVersions())
    if (!inner) {
        diagnosticIssue('malformed', 'Undecodable secure sensor message.')
        return false
    }
    return zwaveEvent(inner)
}

def zwaveEvent(hubitat.zwave.commands.supervisionv1.SupervisionGet command) {
    def inner = command.encapsulatedCommand(sensorDecodeVersions())
    def result = inner ? zwaveEvent(inner) : false
    if (!inner) diagnosticIssue('malformed', 'Supervision without a decodable inner command.')
    def response = zwave.supervisionV1.supervisionReport(sessionID: command.sessionID,
        reserved: 0, moreStatusUpdates: false, status: result == true ? 255 : (result == false ? 2 : 0), duration: 0)
    diagnosticSendZwave { new hubitat.device.HubAction(zwaveSecureEncap(response.format()), hubitat.device.Protocol.ZWAVE) }
}

def zwaveEvent(hubitat.zwave.commands.sensormultilevelv5.SensorMultilevelReport command) {
    return publishSensorMeasurement(command.sensorType, command.scale, command.scaledSensorValue)
}

def zwaveEvent(hubitat.zwave.commands.configurationv1.ConfigurationReport command) {
    return recordSensorParameter(command.parameterNumber, command.scaledConfigurationValue)
}

// Included drivers use null for Supervision No Support and false for Fail.
@SuppressWarnings(['UnusedPrivateMethod', 'BooleanMethodReturnsNull'])
private Boolean sensorMeasurement(Map sensors,type,scale,value) {
    if (!(type instanceof Number) || type.intValue() != type ||
        !(scale instanceof Number) || scale.intValue() != scale) {
        diagnosticIssue('invalid','Invalid measurement type or scale identifier.')
        return false
    }
    def sensor = sensors[type.intValue()]
    if (!sensor || !sensor.units.containsKey(scale.intValue())) {
        diagnosticIssue('unsupported','Unsupported product measurement type or scale.')
        return null
    }
    if (!(value instanceof Number) || !Double.isFinite(value.doubleValue()) ||
        (sensor.containsKey('min') && value < sensor.min) ||
        (sensor.containsKey('max') && value > sensor.max)) {
        diagnosticIssue('invalid','Invalid or out-of-range measurement; previous state retained.')
        return false
    }
    return diagnosticPublish(name:sensor.name,value:value,unit:sensor.units[scale.intValue()])
}

// Invalid JSON is diagnosed and discarded; there is no result.
@SuppressWarnings('ReturnNullFromCatchBlock')
private def parseSensorJson(String description) {
    def message
    try {
        message = new groovy.json.JsonSlurper().parseText(description)
    } catch (groovy.json.JsonException error) {
        diagnosticIssue('malformed', 'Invalid Z-Wave JS JSON.')
        return
    }
    def endpoints = sensorProfile().endpoints ?: [0]
    if (!(message instanceof Map) || !(message.ep instanceof Number) ||
        message.ep.intValue() != message.ep || !endpoints.contains(message.ep.intValue()) ||
        !(message.values instanceof List)) {
        diagnosticIssue('invalid', 'Invalid or non-root Z-Wave JS envelope.')
        return
    }
    if (message.values.isEmpty()) {
        if (sensorProfile().emptyWakeUpNotification && message.ep == 0 &&
            message.cc == 0x84 && message.cmd == 7) {
            sensorSpecificJson(message, [:])
        } else {
            diagnosticIssue('invalid', 'Empty Z-Wave JS envelope without a supported stateless event.')
        }
        return
    }
    message.values.each { entry ->
        if (!(entry instanceof Map)) {
            diagnosticIssue('invalid', 'Invalid Z-Wave JS value entry.')
            return
        }
        diagnosticLegacyAlarmResponse(message,entry)
        if (diagnosticLegacyAlarmEntry(message,entry)) return
        if (entry.containsKey('request') && !(entry.request instanceof Map)) {
            diagnosticIssue('invalid', 'Invalid Z-Wave JS request envelope.')
            return
        }
        if (entry.request instanceof Map) {
            def request = entry.request
            def response = entry.response
            if (sensorReadOnlyProbeResponse(message, entry)) {
                return
            }
            if (!(request.methodName in ['get', 'getSupportedSensorTypes']) ||
                !(request.nodeId instanceof Number) ||
                request.nodeId.longValue() != request.nodeId || request.nodeId < 1 ||
                request.nodeId > 9007199254740991L) {
                diagnosticIssue('unsupported', 'Unsupported Z-Wave JS request context.')
            } else if (message.ep == 0 && message.cc == 0x70 && message.cmd == 6 &&
                request.args instanceof List && request.args.size() == 1) {
                recordSensorParameter(request.args[0], response)
            } else if (message.ep == 0 && message.cc == 0x31 && message.cmd == 5 &&
                request.args instanceof List && request.args.size() == 1 &&
                response instanceof Map && response.scale instanceof Map) {
                def result = publishSensorMeasurement(request.args[0], response.scale.key, response.value)
                if (result == true && request.args[0] == 1) {
                    diagnosticDebug "Temperature Get with reported scale: value=${response.value}, scale=${response.scale.key} (0=C, 1=F)."
                }
                if (result == true && request.args[0] == 3) {
                    diagnosticDebug "Illuminance Get with reported scale: value=${response.value}, scale=${response.scale.key} (1=lx)."
                }
            } else if (message.ep == 0 && message.cc == 0x31 && message.cmd == 5 &&
                sensorProfile().getResponseUsesRequestedScale &&
                request.args instanceof List && request.args.size() == 2 &&
                request.args.every { it instanceof Number } && response instanceof Number) {
                publishSensorMeasurement(request.args[0], request.args[1], response)
            } else {
                def result = sensorProfile().extraJsonReports ? sensorSpecificJson(message, entry) : null
                if (result == null) {
                    sensorDebugGetResponse(message, entry)
                    diagnosticIssue('unsupported', 'Unsupported or incomplete Z-Wave JS Get response.')
                }
            }
            return
        }
        if (entry.containsKey('notificationEvent')) {
            parseSensorNotificationEvent(message, entry)
            return
        }
        // Stateless Z-Wave JS value notifications (e.g. Central Scene) carry `value`, not `newValue`.
        boolean valueNotification = sensorProfile().valueNotifications == true &&
            !entry.containsKey('newValue') && entry.containsKey('value')
        if (entry.endpoint != message.ep || entry.commandClass != message.cc ||
            !(entry.containsKey('newValue') || valueNotification)) {
            diagnosticIssue('invalid', 'Missing root endpoint/value-update context.')
            sensorJsonShape(message, entry)
            return
        }
        def specific = entry.metadata instanceof Map ? entry.metadata.ccSpecific : null
        if (message.cc == 0x84 && message.cmd == 0x06 && entry.property == 'controllerNodeId') {
            // Without a linked interval read this is only destination metadata, not a sensor report.
            if (message.ep != 0 || entry.propertyKey != null || !diagnosticInteger(entry.newValue, 1, 232)) {
                diagnosticIssue('invalid', 'Invalid Wake Up Interval Report destination.')
            }
        } else if (message.ep == 0 && message.cc == 0x31 && message.cmd == 5 && specific instanceof Map) {
            publishSensorMeasurement(specific.sensorType, specific.scale, entry.newValue)
        } else {
            def result = sensorProfile().extraJsonReports ? sensorSpecificJson(message, entry) : null
            if (result == null) diagnosticIssue('unsupported', "Unsupported Z-Wave JS value update (${sensorValueIdentity(message, entry)}); no sensor state inferred.")
        }
    }
}

private void sensorDebugGetResponse(Map message, Map entry) {
    if (!sensorProfile().debugGetResponses) return
    def details = [cc:message.cc, cmd:message.cmd, ep:message.ep,
                   request:entry.request, response:entry.response]
    String raw = groovy.json.JsonOutput.toJson(details)
    diagnosticDebug "Unmatched JS Get envelope: ${raw.length() <= 1500 ? raw : raw.take(1500) + '…'}"
}

// Z-Wave JS forwards stateless Notification events without value-update context, e.g.
// {"notificationEvent":{"type":7,"event":9,"label":"Home Security","eventLabel":"Tampering, product moved"}}.
private void parseSensorNotificationEvent(Map message, Map entry) {
    def notification = entry.notificationEvent
    def octet = { value -> value instanceof Number && value.intValue() == value && value >= 0 && value <= 255 }
    if (message.cc != 0x71 || message.cmd != 5 || entry.size() != 1 || !(notification instanceof Map) ||
        !(notification.keySet() - ['type', 'event', 'label', 'eventLabel', 'parameters']).isEmpty() ||
        !octet(notification.type) || !octet(notification.event)) {
        diagnosticIssue('invalid', 'Invalid Z-Wave JS notification event envelope.')
        sensorJsonShape(message, entry)
        return
    }
    def result = sensorProfile().extraJsonReports ? sensorSpecificJson(message, entry) : null
    if (result == null) {
        diagnosticIssue('unsupported', 'Unsupported Z-Wave JS notification event; no sensor state inferred.')
        diagnosticDebug "Unhandled JS notification event: type=${notification.type}, event=${notification.event}, ep=${message.ep}"
    }
}

// Identifiers only (never values), so diagnosticLastIssue names the rejected update without debug logging.
private String sensorValueIdentity(Map message, Map entry) {
    def id = { value -> value instanceof Number && Double.isFinite(value.doubleValue()) ? value :
        (value == null ? null : (value instanceof String && value ==~ /[A-Za-z0-9 _.()-]{1,40}/ ? value : 'other')) }
    def parts = ["cc=${id(message.cc)}", "cmd=${id(message.cmd)}", "property=${id(entry.property)}"]
    if (entry.propertyKey != null) parts << "propertyKey=${id(entry.propertyKey)}"
    // An `unknown` Notification variable carries only a raw octet; expose it so the event can be identified.
    if (message.cc == 0x71 && entry.propertyKey == 'unknown' && diagnosticInteger(entry.newValue, 0, 255)) {
        parts << "newValue=${entry.newValue}"
    }
    return parts.join(', ')
}

// Debug-only structure of a rejected value entry: keys and identifiers, never string values.
private void sensorJsonShape(Map message, Map entry) {
    def id = { value -> value instanceof Number && Double.isFinite(value.doubleValue()) ? value :
        (value == null ? null : (value instanceof String && value ==~ /[A-Za-z0-9 _.()-]{1,40}/ ? value : 'other')) }
    def kind = { value -> value == null ? 'null' : (value instanceof Boolean ? 'boolean' : (value instanceof Number ? 'number' :
        (value instanceof String ? 'string' : (value instanceof Map ? 'map' : (value instanceof List ? 'list' : 'other'))))) }
    def shape = [keys: entry.keySet().collect { id(it) }.take(12).sort(), endpoint: id(entry.endpoint),
                 commandClass: id(entry.commandClass), property: id(entry.property), propertyKey: id(entry.propertyKey),
                 newValue: entry.containsKey('newValue') ? kind(entry.newValue) : 'absent',
                 value: entry.containsKey('value') ? kind(entry.value) : 'absent']
    diagnosticDebug "Rejected JS value entry: cc=${id(message.cc)}, cmd=${id(message.cmd)}, ep=${id(message.ep)}, ${groovy.json.JsonOutput.toJson(shape)}"
}

def zwaveEvent(hubitat.zwave.Command command) {
    if (command.class.name == 'hubitat.zwave.commands.notificationv3.NotificationReport') {
        diagnosticUnknownNativeNotification(command)
        return null
    }
    diagnosticIssue('unsupported', "Unsupported sensor command ${command.class.simpleName}.")
    return null
}
