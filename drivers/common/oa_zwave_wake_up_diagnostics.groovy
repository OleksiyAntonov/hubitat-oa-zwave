library(author: 'Local', name: 'zwaveWakeUpDiagnostics', namespace: 'oa', description: 'Read-only Z-Wave JS Wake Up interval diagnostics')

// Requires the including driver to define wakeUpDiagnosticsAllowed(),
// wakeUpDiagnosticsTimeout() (fallback wait while the interval is unknown) and
// wakeUpIntervalSetLimits() ([min:, max:, step:] in seconds, or null to offer
// no Wake Up Interval Set).

private void wakeUpMetadata() {
    command 'Diag Wake-Up: Read Capabilities'
    command 'Diag Wake-Up: Read Interval'
    ['wakeUpCapabilitiesStatus', 'wakeUpCapabilitiesRequestedAt', 'wakeUpCapabilitiesFinishedAt',
     'wakeUpCapabilities', 'wakeUpIntervalStatus', 'wakeUpIntervalRequestedAt',
     'wakeUpIntervalFinishedAt'].each { attribute it, 'string' }
    attribute 'wakeUpInterval', 'number'
    attribute 'wakeUpControllerNodeId', 'number'
    if (wakeUpIntervalSetLimits()) {
        def limits = wakeUpIntervalSetLimits()
        command 'Diag Wake-Up: Set Interval', [[name: 'Seconds*', type: 'NUMBER',
            description: "${limits.min}-${limits.max} s in ${limits.step} s steps; applied at the next wake-up"]]
        attribute 'wakeUpIntervalSetStatus', 'string'
    }
}

// A queued request is answered at the next wake-up, which follows the interval
// currently stored on the node, so wait for the last reported interval plus margin.
private int wakeUpRequestTimeout() {
    def known = device.currentValue('wakeUpInterval')
    if (diagnosticInteger(known, 60, 0xFFFFFF)) {
        long interval = known.longValue()
        return (int) (interval + Math.max(600L, (long) (interval / 10)))
    }
    return wakeUpDiagnosticsTimeout()
}

def "Diag Wake-Up: Read Capabilities"() {
    if (!wakeUpDiagnosticsAllowed()) {
        log.warn 'Diag Wake-Up: Read Capabilities refused: Wake Up is not approved for this fingerprint.'
        return
    }
    if (!diagnosticStartRequest('wakeUpCapabilities', ['wakeUpCapabilities'], wakeUpRequestTimeout())) return
    log.info 'Requesting Wake Up interval capabilities; a sleeping node answers only at its next wake-up. A missing response is unknown.'
    def request = zwave.wakeUpV2.wakeUpIntervalCapabilitiesGet()
    return zwaveSecureEncap(request.getJsonCMD(0x84, 'getIntervalCapabilities', [], 0x0A))
}

def "Diag Wake-Up: Read Interval"() {
    if (!wakeUpDiagnosticsAllowed()) {
        log.warn 'Diag Wake-Up: Read Interval refused: Wake Up is not approved for this fingerprint.'
        return
    }
    if (!diagnosticStartRequest('wakeUpInterval', ['wakeUpInterval'], wakeUpRequestTimeout())) return
    state.remove('diagnosticWakeUpUpdates')
    log.info 'Requesting Wake Up interval; a sleeping node answers only at its next wake-up. A missing response is unknown.'
    def request = zwave.wakeUpV2.wakeUpIntervalGet()
    return zwaveSecureEncap(request.getJsonCMD(0x84, 'getInterval', [], 0x06))
}

// The user enters the value; it is queued and both the Set and a verifying Get
// reach the sleeping node only at its next wake-up. Wake-ups always go to node 1.
def "Diag Wake-Up: Set Interval"(Number seconds) {
    def limits = wakeUpIntervalSetLimits()
    if (!limits || !wakeUpDiagnosticsAllowed()) {
        log.warn 'Diag Wake-Up: Set Interval refused: no approved interval range for this fingerprint.'
        return
    }
    if (!diagnosticInteger(seconds, limits.min, limits.max) || seconds.longValue() % limits.step != 0) {
        log.warn "Diag Wake-Up: Set Interval refused: ${seconds} s is outside ${limits.min}-${limits.max} s or not a multiple of ${limits.step} s."
        return
    }
    int requested = seconds.intValue()
    if (!diagnosticStartRequest('wakeUpInterval', ['wakeUpInterval'], wakeUpRequestTimeout())) return
    state.remove('diagnosticWakeUpUpdates')
    state.remove('wakeUpIntervalUnconfirmed')
    state.remove('wakeUpVerifyAttempts')
    state.wakeUpIntervalRequested = requested
    sendEvent(name: 'wakeUpIntervalSetStatus', value: "Requested ${requested} s (controller node 1) at ${diagnosticTimestamp()}; queued until the next wake-up.")
    log.warn "Requesting Wake Up interval ${requested} s with controller node 1; the node applies it at its next wake-up and a read-back follows."
    def set = zwave.wakeUpV2.wakeUpIntervalSet(seconds: requested, nodeid: 1)
    def get = zwave.wakeUpV2.wakeUpIntervalGet()
    return delayBetween([zwaveSecureEncap(set.getJsonCMD(0x84, 'setInterval', [requested, 1])),
        zwaveSecureEncap(get.getJsonCMD(0x84, 'getInterval', [], 0x06))], 500)
}

def diagnosticWakeUpCapabilitiesTimeout() { diagnosticFinishRequest('wakeUpCapabilities', true) }
def diagnosticWakeUpIntervalTimeout() {
    state.remove('diagnosticWakeUpUpdates')
    def requested = state.remove('wakeUpIntervalRequested')
    if (requested != null) {
        state.wakeUpIntervalUnconfirmed = requested
        sendEvent(name: 'wakeUpIntervalSetStatus', value: "Unconfirmed: no read-back for requested ${requested} s; the stored interval is unknown, not offline.")
    }
    diagnosticFinishRequest('wakeUpInterval', true)
}

// Requested interval whose read-back never arrived, including statuses written
// before this state key existed.
private Integer wakeUpUnconfirmedRequest() {
    if (state.wakeUpIntervalUnconfirmed != null) return state.wakeUpIntervalUnconfirmed as Integer
    def matcher = (device.currentValue('wakeUpIntervalSetStatus') ?: '') =~ /^Unconfirmed: no read-back for requested (\d+) s/
    return matcher.find() ? matcher.group(1) as Integer : null
}

// Called on a received Wake Up Notification. While the interval is unknown or a
// Set was never read back, the hub and this driver keep expecting a stale
// cadence (missed wake-up warnings). Send one read-only Get while the node is
// awake; never a Set. Bounded per pending gap so a broken delivery path does not
// turn into polling.
private void wakeUpIntervalVerifyOnWake() {
    int maxAttempts = 3
    if (!wakeUpDiagnosticsAllowed() || state.diagnosticRequests?.wakeUpInterval) return
    Integer unconfirmed = wakeUpUnconfirmedRequest()
    if (unconfirmed == null && device.currentValue('wakeUpInterval') != null) return
    int attempts = (state.wakeUpVerifyAttempts ?: 0) as int
    if (attempts >= maxAttempts) {
        diagnosticDebug "Wake Up interval still unverified after ${attempts} wake-time reads; use Diag Wake-Up: Read Interval."
        return
    }
    if (!diagnosticStartRequest('wakeUpInterval', ['wakeUpInterval'], 300)) return
    state.wakeUpVerifyAttempts = attempts + 1
    state.remove('diagnosticWakeUpUpdates')
    log.info "Wake-Up: reading the stored interval while the node is awake (${unconfirmed != null ? "unconfirmed request ${unconfirmed} s" : 'interval unknown'}; attempt ${attempts + 1}/${maxAttempts}). Read-only; nothing is written."
    def request = zwave.wakeUpV2.wakeUpIntervalGet()
    diagnosticSendZwave('wakeUpInterval') {
        new hubitat.device.HubAction(zwaveSecureEncap(request.getJsonCMD(0x84, 'getInterval', [], 0x06)),
            hubitat.device.Protocol.ZWAVE)
    }
}

private boolean parseWakeUpDiagnostics(String description) {
    if (!description?.trim()?.startsWith('{')) return false
    def message
    try {
        message = new groovy.json.JsonSlurper().parseText(description)
    } catch (groovy.json.JsonException error) {
        return false
    }
    if (!(message instanceof Map) || message.cc != 0x84 || !(message.cmd in [0x06, 0x0A])) return false
    if (message.ep != 0 || !(message.values instanceof List) || message.values.isEmpty()) {
        diagnosticIssue('invalid', 'Incomplete or unexpected Wake Up response; values remain unknown.')
        return true
    }
    message.values.each { entry ->
        def request = entry instanceof Map ? entry.request : null
        if (!(request instanceof Map)) {
            if (message.cmd == 0x06) {
                wakeUpIntervalValueUpdate(entry)
            } else {
                diagnosticIssue('unsupported', 'Unlinked Wake Up capabilities update; capabilities remain unknown.')
            }
            return
        }
        if (message.cmd == 0x0A && request.methodName == 'getIntervalCapabilities' && request.args == []) {
            publishWakeUpCapabilities(entry.response)
        } else if (message.cmd == 0x06 && request.methodName == 'getInterval' && request.args == []) {
            def response = entry.response
            publishWakeUpInterval(response instanceof Map ? response.wakeUpInterval : null,
                response instanceof Map ? response.controllerNodeId : null, '')
        } else {
            diagnosticIssue('invalid', 'Unexpected Wake Up request linkage; values remain unknown.')
        }
    }
    return true
}

private void publishWakeUpCapabilities(response) {
    def keys = ['minWakeUpInterval', 'maxWakeUpInterval', 'defaultWakeUpInterval', 'wakeUpIntervalSteps']
    if (!(response instanceof Map) || !keys.every { diagnosticInteger(response[it], 0, 0xFFFFFF) } ||
        (response.containsKey('wakeUpOnDemandSupported') && !(response.wakeUpOnDemandSupported instanceof Boolean))) {
        diagnosticIssue('invalid', 'Incomplete or unexpected Wake Up capabilities; capabilities remain unknown.')
        return
    }
    def capabilities = [min: response.minWakeUpInterval, max: response.maxWakeUpInterval,
        default: response.defaultWakeUpInterval, step: response.wakeUpIntervalSteps]
    if (response.containsKey('wakeUpOnDemandSupported')) capabilities.onDemand = response.wakeUpOnDemandSupported
    if (!(capabilities.min <= capabilities.default && capabilities.default <= capabilities.max)) {
        diagnosticIssue('invalid', 'Wake Up capabilities are inconsistent (default outside min-max); recorded as reported.')
    }
    log.info "Wake Up capabilities: min ${capabilities.min} s, max ${capabilities.max} s, default ${capabilities.default} s, step ${capabilities.step} s" +
        (capabilities.containsKey('onDemand') ? ", on demand: ${capabilities.onDemand}" : '')
    sendEvent(name: 'wakeUpCapabilities', value: groovy.json.JsonOutput.toJson(capabilities))
    diagnosticReport('wakeUpCapabilities')
}

private void publishWakeUpInterval(interval, controller, String suffix) {
    if (!diagnosticInteger(interval, 0, 0xFFFFFF) || !diagnosticInteger(controller, 1, 232)) {
        diagnosticIssue('invalid', 'Incomplete or unexpected Wake Up interval; interval remains unknown.')
        return
    }
    log.info "Wake Up interval: ${interval} s (${interval == 0 ? 'periodic wake-up disabled' : String.format(Locale.ROOT, '%.1f min', interval / 60.0)}), controller node: ${controller}${suffix}"
    if (controller != 1) log.warn "Wake Up controller node is ${controller}, not hub node 1; wake-up notifications may not reach the hub."
    sendEvent(name: 'wakeUpInterval', value: interval, unit: 's')
    sendEvent(name: 'wakeUpControllerNodeId', value: controller)
    Integer unconfirmed = wakeUpUnconfirmedRequest()
    state.remove('wakeUpIntervalUnconfirmed')
    state.remove('wakeUpVerifyAttempts')
    def requested = state.remove('wakeUpIntervalRequested')
    String later = ''
    if (requested == null && unconfirmed != null) {
        requested = unconfirmed
        later = ' (read at a later wake-up)'
    }
    if (requested != null) {
        if (interval == requested && controller == 1) {
            sendEvent(name: 'wakeUpIntervalSetStatus', value: "Read back ${interval} s, controller node 1, at ${diagnosticTimestamp()}${later}; confirm the cadence from the following wake-ups.")
        } else {
            log.warn "Wake Up interval read back ${interval} s / controller ${controller}, not the requested ${requested} s / node 1."
            sendEvent(name: 'wakeUpIntervalSetStatus', value: "Mismatch: read back ${interval} s / controller ${controller}, requested ${requested} s / node 1.")
        }
    }
    diagnosticReport('wakeUpInterval')
}

// A sleeping node answers a pending Get at wake-up; Z-Wave JS may then deliver
// unlinked property updates. Accept them only while an interval read is pending.
private void wakeUpIntervalValueUpdate(entry) {
    if (!state.diagnosticRequests?.wakeUpInterval) {
        diagnosticDebug 'Ignoring Wake Up property update without a pending interval request.'
        return
    }
    if (!(entry instanceof Map) || entry.commandClass != 0x84 || entry.endpoint != 0 ||
        !(entry.property in ['wakeUpInterval', 'controllerNodeId']) || !entry.containsKey('newValue')) {
        diagnosticIssue('invalid', 'Unexpected Wake Up property update; interval remains unknown.')
        return
    }
    def updates = state.diagnosticWakeUpUpdates ?: [:]
    updates[entry.property] = entry.newValue
    state.diagnosticWakeUpUpdates = updates
    if (updates.containsKey('wakeUpInterval') && updates.containsKey('controllerNodeId')) {
        state.remove('diagnosticWakeUpUpdates')
        publishWakeUpInterval(updates.wakeUpInterval, updates.controllerNodeId, ' (delayed property update while request pending)')
    }
}
