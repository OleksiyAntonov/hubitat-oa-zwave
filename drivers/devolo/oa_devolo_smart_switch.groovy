import groovy.json.JsonOutput

#include oa.zwaveVersionDiagnostics
#include oa.zwaveDiagnostics
#include oa.zwavePowerCommon

metadata {
    definition(name: 'oa@devolo-smart-switch', namespace: 'oa', author: 'Local', singleThreaded: true) {
        diagnosticMetadata()
        capability 'Switch'
        capability 'PowerMeter'
        capability 'EnergyMeter'
        capability 'VoltageMeasurement'
        capability 'CurrentMeter'
        capability 'Refresh'
        command 'Diag Parameter: Read All'
        command 'Diag System: Get Version'
        diagnosticSchedulerMetadata('Suspend own polling for 30-86400 s and read state, power and energy when due.')
        attribute 'apparentEnergy', 'number'
        attribute 'pulseCount', 'number'
        attribute 'powerFactor', 'number'
        attribute 'reactivePower', 'number'
        attribute 'reactiveEnergy', 'number'
        attribute 'parameterValues', 'string'
        attribute 'parametersReadStatus', 'string'
        parameterProfiles().values().flatten().unique().each {
            attribute "parameter${it}", 'number'
        }
    }
    preferences {
        powerStartupPreferences()
        input name: 'pollingEnabled', type: 'bool', title: 'Enable polling', defaultValue: true,
            description: 'Read relay state, power and energy periodically; never write reporting parameters or associations.'
        input name: 'pollingIntervalSeconds', type: 'number', title: 'Polling period (seconds)',
            defaultValue: 90, range: '30..2147483647',
            description: 'Whole seconds, minimum 30. Short periods increase Z-Wave traffic; the default is 90 seconds.'
    }
}

def installed() { scheduleDevoloPolling() }

def updated() { scheduleDevoloPolling() }

def powerPollingInitialize() { scheduleDevoloPolling() }

private void scheduleDevoloPolling() {
    unschedule('devoloPoll')
    def seconds = devoloPollingInterval()
    if (seconds != null) {
        state.devoloPollDue = now() + seconds * 1000L
        runIn(seconds, 'devoloPoll')
        log.info "Devolo state, power and energy polling scheduled every ${seconds} s."
    } else if (settings?.pollingEnabled == false) {
        state.remove('devoloPollDue')
        log.info 'Devolo polling disabled; manual Refresh and switch commands are unchanged.'
    }
}

private Integer devoloPollingInterval() {
    if (settings?.pollingEnabled == false) return null
    if (!diagnosticToolsProfile()) {
        log.warn 'Devolo polling blocked: unknown or unsupported fingerprint; last-known state retained.'
        return null
    }
    def seconds = settings?.pollingIntervalSeconds
    if (seconds == null) return 90
    if (!(seconds instanceof Number) || seconds < 30 || seconds > Integer.MAX_VALUE ||
        seconds.intValue() != seconds) {
        diagnosticIssue('invalid', 'Devolo polling period must be a whole number of seconds from 30; polling stopped.')
        return null
    }
    return seconds.intValue()
}

def devoloPoll() {
    def seconds = devoloPollingInterval()
    if (seconds == null) {
        unschedule('devoloPoll')
        return
    }
    runIn(seconds, 'devoloPoll')
    if (schedulerLeaseActive()) return
    if (!devoloPollDue()) return
    if (devoloSendRefresh()) devoloAdvancePollDue(seconds)
}

private boolean devoloSendRefresh(String pollId = null) {
    def commands = devoloRefresh(pollId)
    if (!commands) return false
    return diagnosticSendZwave('refresh') { new hubitat.device.HubMultiAction(commands, hubitat.device.Protocol.ZWAVE) }
}

private boolean devoloPollDue() {
    def due = state.devoloPollDue
    if (!(due instanceof Number)) {
        state.devoloPollDue = now() + (devoloPollingInterval() ?: 90) * 1000L
        return false
    }
    return now() >= due.longValue()
}

private void devoloAdvancePollDue(int seconds) {
    long due = (state.devoloPollDue ?: now()) as long
    long period = seconds * 1000L
    long timestamp = now()
    while (due <= timestamp) due += period
    state.devoloPollDue = due
}

// The oa@queryscheduler app calls this once per queued query: it renews the lease (own polling is
// skipped while valid, checks the instance's polling period and sends only when due. A final
// refreshStatus is always published so the app never waits for a query that was not sent.
def schedulerPollTracked(seconds, String pollId) { schedulerPoll(seconds, pollId) }

def schedulerPoll(seconds, String pollId = null) {
    if (!diagnosticInteger(seconds, 30, 86400)) {
        diagnosticIssue('invalid', 'Scheduler lease must be a whole number of seconds from 30 to 86400; ignored.')
        diagnosticSchedulerSkip(pollId, 'invalid scheduler lease')
        return
    }
    if (!schedulerLeaseActive()) log.info "Polling delegated to oa@queryscheduler for ${seconds.intValue()} s (renewable)."
    state.schedulerLeaseUntil = now() + seconds.longValue() * 1000L
    if (devoloPollingInterval() == null) {
        diagnosticSchedulerSkip(pollId, 'driver polling disabled, invalid or unsupported')
        return
    }
    if (!devoloPollDue()) {
        diagnosticSchedulerSkip(pollId, 'no device polling due')
        return
    }
    if (state.diagnosticRequests?.refresh) {
        diagnosticSchedulerSkip(pollId, 'previous Refresh still pending')
    } else if (devoloSendRefresh(pollId)) {
        devoloAdvancePollDue(devoloPollingInterval())
    }
}

private boolean schedulerLeaseActive() {
    def until = state.schedulerLeaseUntil
    if (until == null) return false
    if (now() < until) return true
    state.remove('schedulerLeaseUntil')
    log.warn 'oa@queryscheduler lease expired; driver polling resumed.'
    return false
}

private Map parameterProfiles() {
    ['0175/0001/0012': (1..9).toList()]
}

private String parameterFingerprint() {
    String msr = device.getDataValue('MSR')
    if (msr?.trim()) {
        return msr.trim().replace('-', '/').toUpperCase(Locale.ROOT)
    }

    def identifiers = ['manufacturer', 'deviceType', 'deviceId'].collect {
        device.getDataValue(it)?.toString()?.trim()
    }
    // Hubitat exposes these separate identifiers as decimal strings, unlike MSR.
    if (!identifiers.every { it ==~ /[0-9]{1,5}/ }) {
        return null
    }
    def values = identifiers.collect { Integer.parseInt(it, 10) }
    if (values.any { it > 0xFFFF }) {
        return null
    }
    return values.collect { String.format(Locale.ROOT, '%04X', it) }.join('/')
}

private Map diagnosticToolsProfile() {
    def parameters = parameterProfiles()[parameterFingerprint()]
    return parameters ? [parameters:parameters] + diagnosticApprovedProfile(parameterFingerprint()) : null
}

def "Diag Parameter: Read All"() {
    if (state.parametersPending || state.parameterWritePending) {
        log.warn 'Parameter read already in progress; wait for its reports or timeout.'
        return
    }
    def fingerprint = parameterFingerprint()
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

def refresh() { devoloRefresh() }

private List devoloRefresh(String pollId = null) {
    if (!diagnosticStartRequest('refresh', ['switch', 'power', 'energy'], 33, pollId)) return null
    def commands = [
        zwave.switchBinaryV1.switchBinaryGet().format(),
        powerMeterV4Get(2).format(),
        powerMeterV4Get(0).format()
    ].collect { zwaveSecureEncap(it) }
    return delayBetween(commands, 1000)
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
        diagnosticIssue('malformed', 'Ignoring unrecognized secure Z-Wave command.')
        return
    }
    return zwaveEvent(encapsulated)
}

def zwaveEvent(hubitat.zwave.commands.basicv1.BasicReport command) {
    publishBasicSwitch(command.value)
}

def zwaveEvent(hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport command) {
    publishSwitch(command.value)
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
        return
    }
    def scale = command.scale
    def extension = command.scale2
    // Scale 7 is the Meter V4 escape value: 7+0 is kVar, 7+1 is kVarh.
    if (scale == 7 && (extension == 0 || extension == 1)) {
        scale += extension
    } else if (scale == 7 || (extension != null && extension != 0)) {
        diagnosticIssue('unsupported', "Ignoring unsupported electric meter scale ${scale}:${extension}.")
        return
    }

    def measurement = powerMeterDefinition(scale)
    if (!measurement) {
        diagnosticIssue('unsupported', "Ignoring unsupported electric meter scale ${command.scale}.")
        return
    }

    def (name, unit, label) = [measurement.name, measurement.unit, measurement.label]
    def value = command.scaledMeterValue
    def event = [name: name, value: value, descriptionText: "${label} is ${value}"]
    if (unit) {
        event.unit = unit
        event.descriptionText = "${label} is ${value} ${unit}"
    }
    diagnosticPublish(event)
}

def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    diagnosticUnknownNativeNotification(command)
}

def zwaveEvent(hubitat.zwave.Command command) {
    diagnosticIssue('unsupported', "Ignoring unsupported Z-Wave command ${command.class.simpleName}.")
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
    [
        0x20: 1,
        0x25: 1,
        0x32: 4,
        0x70: 1,
        0x71: 3,
        0x98: 1
    ]
}
