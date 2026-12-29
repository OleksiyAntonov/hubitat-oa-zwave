library(author: 'Local', name: 'zwaveVersionDiagnostics', namespace: 'oa', description: 'Read-only Z-Wave JS version diagnostics')

def "Diag System: Get Version"() {
    def request = zwave.versionV1.versionGet()
    if (!diagnosticStartRequest('version', ['version'], 30)) return
    state.remove('diagnosticVersionUpdates')
    log.info 'Requesting device Z-Wave version information. A missing response is unknown.'
    return zwaveSecureEncap(request.getJsonCMD(0x86, 'get', [], 0x12))
}

private boolean parseVersionDiagnostics(String description) {
    if (!description?.trim()?.startsWith('{')) return false
    def message
    try {
        message = new groovy.json.JsonSlurper().parseText(description)
    } catch (groovy.json.JsonException error) {
        diagnosticIssue('malformed', 'Invalid Z-Wave JS JSON response.')
        return true
    }
    if (!(message instanceof Map) || message.cc != 0x86) return false
    // Z-Wave JS interviews (inclusion, re-interview, firmware update) also deliver these reports.
    if (message.cmd == 0x14 || message.cmd == 0x16) return versionInterviewReport(message)
    if (message.cmd == 0x18) return versionSoftwareReport(message)
    if (message.cmd != 0x12) return false
    if (message.ep != 0 || !(message.values instanceof List) || message.values.isEmpty()) {
        diagnosticIssue('invalid', 'Incomplete or unexpected version response; versions remain unknown.')
        return true
    }
    message.values.each { entry ->
        def request = entry instanceof Map ? entry.request : null
        if (!(request instanceof Map)) {
            versionValueUpdate(message, entry)
            return
        }
        def response = entry.response
        if (request.methodName != 'get' || !(request.nodeId instanceof Number) ||
            request.args != [] || !(response instanceof Map) ||
            !(response.libraryType instanceof Number) ||
            !(response.protocolVersion instanceof String) || !response.protocolVersion.trim() ||
            !(response.firmwareVersions instanceof List) || response.firmwareVersions.isEmpty() ||
            !response.firmwareVersions.every { it instanceof String && it.trim() } ||
            (response.containsKey('hardwareVersion') && !(response.hardwareVersion instanceof Number))) {
            diagnosticIssue('invalid', 'Incomplete or unexpected version response; versions remain unknown.')
            return
        }
        def hardware = response.containsKey('hardwareVersion') ? response.hardwareVersion : 'unknown'
        log.info "Version Info: node: ${request.nodeId}, endpoint: ${message.ep}, firmware version(s): ${response.firmwareVersions.join(' / ')}, protocol version: ${response.protocolVersion}, hardware: ${hardware}, library type: ${response.libraryType}"
        state.diagnosticFirmwareVersions = response.firmwareVersions
        diagnosticReport('version')
    }
    completeVersionValueUpdates()
    return true
}

// A sleeping node answers a pending Get at wake-up; Z-Wave JS then delivers
// unlinked property updates. Accept them only while a version read is pending.
private void versionValueUpdate(Map message, entry) {
    if (!state.diagnosticRequests?.version) {
        diagnosticDebug 'Ignoring Version Report property update without a pending version request.'
        return
    }
    if (!(entry instanceof Map) || entry.commandClass != 0x86 || entry.endpoint != message.ep ||
        entry.propertyName != entry.property || !entry.containsKey('newValue') ||
        !versionValueValid(entry.property, entry.newValue)) {
        diagnosticIssue('invalid', 'Unexpected version property update; versions remain unknown.')
        return
    }
    def updates = state.diagnosticVersionUpdates ?: [:]
    updates[entry.property] = entry.newValue
    state.diagnosticVersionUpdates = updates
}

private boolean versionValueValid(property, value) {
    switch (property) {
        case 'libraryType':
        case 'hardwareVersion':
            return value instanceof Number && value.intValue() == value
        case 'protocolVersion':
            return value instanceof String && value.trim()
        case 'firmwareVersions':
            return value instanceof List && !value.isEmpty() && value.every { it instanceof String && it.trim() }
        default:
            return false
    }
}

private void completeVersionValueUpdates() {
    def updates = state.diagnosticVersionUpdates
    if (!state.diagnosticRequests?.version || !(updates instanceof Map) ||
        !['libraryType', 'protocolVersion', 'firmwareVersions'].every { updates.containsKey(it) }) return
    state.remove('diagnosticVersionUpdates')
    def hardware = updates.containsKey('hardwareVersion') ? updates.hardwareVersion : 'unknown'
    log.info "Version Info: node: not reported, endpoint: 0, firmware version(s): ${updates.firmwareVersions.join(' / ')}, protocol version: ${updates.protocolVersion}, hardware: ${hardware}, library type: ${updates.libraryType} (delayed property update while request pending)"
    state.diagnosticFirmwareVersions = updates.firmwareVersions
    diagnosticReport('version')
}

// Command Class and Capabilities Reports only feed the Z-Wave JS interview; nothing is published.
private boolean versionInterviewReport(Map message) {
    if (message.values != null && !(message.values instanceof List)) {
        diagnosticIssue('invalid', 'Unexpected Version interview report shape; ignored.')
        return true
    }
    diagnosticDebug "Version interview report (cmd=${message.cmd}, ep=${message.ep}) handled by Z-Wave JS; ignored."
    return true
}

private Map versionSoftwareFields() {
    [sdkVersion: 'SDK', applicationFrameworkAPIVersion: 'application framework API',
     applicationFrameworkBuildNumber: 'application framework build', hostInterfaceVersion: 'host interface',
     hostInterfaceBuildNumber: 'host interface build', zWaveProtocolVersion: 'Z-Wave protocol',
     zWaveProtocolBuildNumber: 'Z-Wave protocol build', applicationVersion: 'application',
     applicationBuildNumber: 'application build']
}

private boolean versionSoftwareValueValid(String property, value) {
    if (property.endsWith('BuildNumber')) return diagnosticInteger(value, 0, 65535)
    return value instanceof String && value ==~ /unused|[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}/
}

// Z-Wave Software Report (Version V3) arrives as a Get response or as unlinked value updates.
private boolean versionSoftwareReport(Map message) {
    def fields = versionSoftwareFields()
    def received = [:]
    boolean valid = message.ep == 0 && message.values instanceof List && !message.values.isEmpty()
    if (valid) {
        message.values.each { entry ->
            def values = null
            if (entry instanceof Map && entry.request instanceof Map) {
                values = entry.response
            } else if (entry instanceof Map && entry.commandClass == 0x86 && entry.endpoint == 0 &&
                entry.property instanceof String && entry.containsKey('newValue')) {
                values = [(entry.property): entry.newValue]
            }
            if (!(values instanceof Map) || values.isEmpty() || !values.every { key, value ->
                fields.containsKey(key) && versionSoftwareValueValid(key, value) }) {
                valid = false
            } else {
                received.putAll(values)
            }
        }
    }
    if (!valid) {
        diagnosticIssue('invalid', 'Incomplete or unexpected Z-Wave Software report; software versions remain unknown.')
        return true
    }
    def software = state.diagnosticZWaveSoftware instanceof Map ? state.diagnosticZWaveSoftware : [:]
    software.putAll(received)
    state.diagnosticZWaveSoftware = software
    def text = fields.findAll { key, label -> received.containsKey(key) }.collect { key, label -> "${label}: ${received[key]}" }
    log.info "Z-Wave Software Info: endpoint: 0, ${text.join(', ')}"
    diagnosticReport('zwaveSoftware')
    return true
}
