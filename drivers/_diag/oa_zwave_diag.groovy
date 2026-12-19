// Standalone Hubitat Z-Wave JS diagnostic driver. Association changes target
// classic nodes; node 1 is protected from removal and bulk clearing is disabled.
// Structured logs identify the requested group, not a group ID from the device.
// A removal response never substitutes for a separate membership read-back.
// Parameter writes request a read-back after 3 seconds and time out after 30.
// Confirmation means the reported value matches, not that the write caused it.
// Verify each parameter's meaning, size and signedness in the device manual.
// Values are encoded as bits; Hubitat may report a high unsigned value as signed.
import groovy.json.JsonOutput
import groovy.json.JsonSlurper

#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics

metadata {
    definition(name: 'oa@zwave-diagnostic', namespace: 'local.diagnostics', author: 'Local', singleThreaded: true) {
        diagnosticMetadata()
        command 'Diag System: Get Version'
        attribute 'colorWarmWhite', 'number'
        attribute 'colorColdWhite', 'number'
        attribute 'colorRed', 'number'
        attribute 'colorGreen', 'number'
        attribute 'colorBlue', 'number'
        attribute 'colorMode', 'enum', ['RGB', 'CT', 'Mixed', 'Off', 'Unknown']
        attribute 'parameter1', 'number'
        attribute 'parameter2', 'number'
        attribute 'parameter3', 'number'
        attribute 'parameter4', 'number'
        attribute 'parameter16', 'number'
        attribute 'parameter80', 'number'
        attribute 'parameter81', 'number'
        attribute 'parameter82', 'number'
        attribute 'parameter83', 'number'
        attribute 'switch', 'enum', ['on', 'off']
        attribute 'level', 'number'
        attribute 'temperature', 'number'
        attribute 'humidity', 'number'
        attribute 'illuminance', 'number'
        attribute 'ultravioletIndex', 'number'
        attribute 'motion', 'enum', ['active', 'inactive']
        attribute 'parameterValues', 'string'
        attribute 'parametersReadStatus', 'string'
        parameterProfiles().values().flatten().unique().findAll {
            !(it in [1, 2, 3, 4, 16, 80, 81, 82, 83])
        }.each {
            attribute "parameter${it}", 'number'
        }
        command 'Diag Parameter: Read All'
        command 'System: Refresh'
        command 'Switch: On'
        command 'Switch: Off'
        command 'Group: Get Info', [[name: 'Group number', type: 'NUMBER', description: 'Association group number (1-255)']]
        command 'Group Association: Get', [[name: 'Group number', type: 'NUMBER', description: 'Association group number (1-255)']]
        command 'Group Association: Count'
        command 'Association: Report'
        command 'Version Info'
        command 'Parameter: Get', [[name: 'Parameter number', type: 'NUMBER', description: 'Configuration parameter number (0-255)']]
        command 'Color: Get'
        command 'Color: Set RGB', [
            [name: 'Red', type: 'NUMBER', description: 'Red component (0-255)'],
            [name: 'Green', type: 'NUMBER', description: 'Green component (0-255)'],
            [name: 'Blue', type: 'NUMBER', description: 'Blue component (0-255); both white components are set to 0']
        ]
        command 'Color: Set White', [
            [name: 'Warm white', type: 'NUMBER', description: 'Warm-white channel level (0-255), not kelvin'],
            [name: 'Cold white', type: 'NUMBER', description: 'Cold-white channel level (0-255); red, green and blue are set to 0']
        ]
        command 'Color: Set Animation Mode', [
            [name: 'Mode', type: 'NUMBER', description: 'Aeotec ZWA002 parameter 1: 0 disabled, 1 sequential colors, 2 random colors']
        ]
        command 'Color: Set Strobe', [
            [name: 'Strobe', type: 'NUMBER', description: 'Aeotec ZWA002 parameter 2: 0 disabled, 1 enabled']
        ]
        command 'Color: Set Blink Colors', [
            [name: 'Color flags', type: 'NUMBER', description: 'Aeotec ZWA002 parameter 4: sum flags, 0 none; white 1, red 2, orange 4, yellow 8, green 16, blue 32, indigo 64, purple 128']
        ]
        command 'Color: Set Dimming Ramp', [
            [name: 'Ramp', type: 'NUMBER', description: 'Aeotec ZWA002 parameter 16: 0-100 in 100 ms steps; applies to Multilevel Switch V1']
        ]
        command 'Color: Set Warm White Calibration', [
            [name: 'Kelvin', type: 'NUMBER', description: 'Aeotec ZWA002 parameter 81: 2700-4999 K; calibration, not current color temperature']
        ]
        command 'Color: Set Cold White Calibration', [
            [name: 'Kelvin', type: 'NUMBER', description: 'Aeotec ZWA002 parameter 82: 5000-6500 K; calibration, not current color temperature']
        ]
    }
    preferences {
        input name: 'enableRawLogging', type: 'bool', title: 'Enable raw logging', defaultValue: false
        input name: 'enableJsonLogging', type: 'bool', title: 'Enable JSON logging', defaultValue: false
    }
}

def "System: Refresh"() { refreshSystem() }
def "Switch: On"() { setSwitchState(true) }
def "Switch: Off"() { setSwitchState(false) }
def "Group: Get Info"(Number groupNumber) { getGroupInformation(groupNumber) }
def "Group Association: Get"(Number groupNumber) { getAssociationGroup(groupNumber) }
def "Group Association: Count"() { getAssociationGroupCount() }
def "Association: Report"() { getAssociationsReport() }
def "Version Info"() { getVersionInfo() }
def "Parameter: Get"(Number parameterNumber) { getParameter(parameterNumber) }
def "Diag Parameter: Read All"() { readAllParameters() }
def "Color: Get"() { getColorComponents() }
def "Color: Set RGB"(Number red, Number green, Number blue) { setRgbColor(red, green, blue) }
def "Color: Set White"(Number warmWhite, Number coldWhite) { setWhiteColor(warmWhite, coldWhite) }
def "Color: Set Animation Mode"(Number value) { setColorParameter(1, 1, value, 0, 2) }
def "Color: Set Strobe"(Number value) { setColorParameter(2, 1, value, 0, 1) }
def "Color: Set Blink Colors"(Number value) { setColorParameter(4, 1, value, 0, 255) }
def "Color: Set Dimming Ramp"(Number value) { setColorParameter(16, 1, value, 0, 100) }
def "Color: Set Warm White Calibration"(Number value) { setColorParameter(81, 2, value, 2700, 4999) }
def "Color: Set Cold White Calibration"(Number value) { setColorParameter(82, 2, value, 5000, 6500) }

private List supportedCommandClasses() {
  def clusters = ['inClusters', 'secureInClusters'].collect {
        device.getDataValue(it) ?: ''
    }.join(',').split(/[,\s]+/).findAll { !it.isEmpty() }
  if (!clusters.every { it ==~ /(?i)(0x)?[0-9a-f]{2}/ }) {
    log.error 'Invalid supported command-class data; no commands sent.'
    return null
  }
  return clusters.collect { Integer.parseInt(it.replaceFirst(/(?i)^0x/, ''), 16) }
}

def setSwitchState(boolean on) {
  if (state.switchWritePending || state.parameterWritePending || state.colorWritePending ||
        state.systemRefreshColorPending || state.systemRefreshSensorsPending) {
    log.warn 'Switch command deferred: a write read-back or state discovery is pending; try again after it completes.'
    return
  }
  def supported = supportedCommandClasses()
  if (supported == null) return
  int commandClass = supported.contains(0x25) ? 0x25 : (supported.contains(0x26) ? 0x26 : 0)
  if (!commandClass) {
    log.error 'Switch command refused: no supported Binary Switch or Multilevel Switch command class is recorded.'
    return
  }
  def factory = commandClass == 0x25 ? zwave.switchBinaryV1 : zwave.switchMultilevelV1
  int value = on ? 255 : 0
  def set = commandClass == 0x25 ?
        factory.switchBinarySet(switchValue: value) : factory.switchMultilevelSet(value: value)
  def get = commandClass == 0x25 ? factory.switchBinaryGet() : factory.switchMultilevelGet()
  def commands = [
        zwaveSecureEncap(set.getJsonCMD(commandClass, 'set', [commandClass == 0x25 ? on : value])),
        zwaveSecureEncap(get.getJsonCMD(commandClass, 'get', [], 0x03))
    ]
  state.switchWritePending = [commandClass: commandClass, expected: on ? 'on' : 'off']
  runIn(30, 'switchWriteTimeout')
  log.warn "Requesting switch ${on ? 'on' : 'off'}; read-back follows after 3 seconds. Multilevel on restores the previous level; no state is assumed until reported."
  return delayBetween(commands, 3000)
}

def switchWriteTimeout() {
  if (state.switchWritePending) {
    state.remove('switchWritePending')
    log.warn 'Switch write result unknown: no matching read-back within 30 seconds; previous state attributes are retained.'
  }
}

def refreshSystem() {
  if (state.parameterWritePending || state.colorWritePending || state.switchWritePending ||
        state.systemRefreshColorPending || state.systemRefreshSensorsPending) {
    log.warn 'System refresh deferred: a write read-back or state discovery is pending; try again after it completes.'
    return
  }
  def supported = supportedCommandClasses()
  if (supported == null) return
  def commands = []
  if (supported.contains(0x25)) {
    def request = zwave.switchBinaryV1.switchBinaryGet()
    commands << zwaveSecureEncap(request.getJsonCMD(0x25, 'get', [], 0x03))
  }
  if (supported.contains(0x26)) {
    def request = zwave.switchMultilevelV1.switchMultilevelGet()
    commands << zwaveSecureEncap(request.getJsonCMD(0x26, 'get', [], 0x03))
  }
  if (supported.contains(0x33)) {
    def request = zwave.switchColorV1.switchColorSupportedGet()
    commands << zwaveSecureEncap(request.getJsonCMD(0x33, 'getSupported', [], 0x02))
    state.systemRefreshColorPending = true
    runIn(30, 'systemRefreshColorTimeout')
  }
  def sensorDiscovery = [:]
  if (supported.contains(0x31)) {
    def request = zwave.sensorMultilevelV5.sensorMultilevelSupportedGetSensor()
    commands << zwaveSecureEncap(request.getJsonCMD(0x31, 'getSupportedSensorTypes', [], 0x02))
    sensorDiscovery['49'] = true
  }
  if (supported.contains(0x30)) {
    def request = zwave.sensorBinaryV2.sensorBinarySupportedGet()
    commands << zwaveSecureEncap(request.getJsonCMD(0x30, 'getSupportedSensorTypes', [], 0x04))
    sensorDiscovery['48'] = true
  }
  if (sensorDiscovery) {
    state.systemRefreshSensorsPending = sensorDiscovery
    runIn(30, 'systemRefreshSensorsTimeout')
  }
  if (commands.isEmpty()) {
    log.warn 'System refresh: no supported switch, color or sensor command classes are recorded; no queries sent.'
    return
  }
  log.info 'System refresh: requesting supported root-device state; color and sensor discovery precede value reads. Results are logged and recognized state attributes updated; missing reports remain unknown. No settings are written.'
  return delayBetween(commands, 1000)
}

def systemRefreshColorTimeout() {
  if (state.systemRefreshColorPending) {
    state.remove('systemRefreshColorPending')
    log.warn 'System refresh: no valid supported-color report within 30 seconds; color state is unknown.'
  }
}

def systemRefreshSensorsTimeout() {
  if (state.systemRefreshSensorsPending) {
    log.warn "System refresh: missing sensor discovery reports for command classes ${state.systemRefreshSensorsPending.keySet()}; sensor states remain unknown."
    state.remove('systemRefreshSensorsPending')
  }
}

private void refreshSupportedSensors(int commandClass, List types) {
  def pending = state.systemRefreshSensorsPending
  if (!pending?.containsKey(commandClass.toString())) return
  pending.remove(commandClass.toString())
  if (pending) {
    state.systemRefreshSensorsPending = pending
    } else {
    state.remove('systemRefreshSensorsPending')
    unschedule('systemRefreshSensorsTimeout')
  }
  def selected = types.findAll { commandClass == 0x31 ? it in [1, 3, 5, 27] : it == 12 }.unique()
  if (selected.isEmpty()) {
    log.warn "System refresh: no supported climate/light or typed motion sensors reported for command class ${commandClass}."
    return
  }
  def commands = selected.collect { type ->
        def request = commandClass == 0x31 ?
            zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType: type) :
            zwave.sensorBinaryV2.sensorBinaryGet(sensorType: type)
        zwaveSecureEncap(request.getJsonCMD(commandClass, 'get', [type], commandClass == 0x31 ? 0x05 : 0x03))
  }
  diagnosticSendZwave { new hubitat.device.HubMultiAction(delayBetween(commands, 1000), hubitat.device.Protocol.ZWAVE) }
}

private void refreshSupportedColors(List components) {
  if (!state.systemRefreshColorPending) return
  state.remove('systemRefreshColorPending')
  unschedule('systemRefreshColorTimeout')
  if (state.colorWritePending) {
    log.warn 'System refresh color reads skipped: a color write is awaiting read-back.'
    return
  }
  def selected = components.findAll { it <= 4 }.collect { it.intValue() }.unique().sort()
  state.colorSupportedComponents = selected.collect { it.toString() }
  publishColorMode()
  if (selected.isEmpty()) {
    log.warn 'System refresh: the device reports no supported RGB or white channels.'
    return
  }
  diagnosticSendZwave {
    new hubitat.device.HubMultiAction(delayBetween(colorGetCommands(selected), 1000), hubitat.device.Protocol.ZWAVE)
  }
}

def getGroupInformation(Number groupNumber) {
  if (!validInteger(groupNumber, 1, 255)) {
    log.error 'Enter an integer association group number between 1 and 255.'
    return
  }

  int group = groupNumber.intValue()
  def factory = zwave.associationGrpInfoV1
  def nameGet = factory.associationGroupNameGet(groupingIdentifier: group)
  def infoGet = factory.associationGroupInfoGet(groupingIdentifier: group, listMode: false, refreshCache: true)
  def commandsGet = factory.associationGroupCommandListGet(groupingIdentifier: group, allowCache: false)

  log.info "Requesting group ${group}: name, information and command list. Missing reports are unknown, not empty."
  return delayBetween([
        zwaveSecureEncap(nameGet.getJsonCMD(0x59, 'getGroupName', [group], 0x02)),
        zwaveSecureEncap(infoGet.getJsonCMD(0x59, 'getGroupInfo', [group, true], 0x04)),
        zwaveSecureEncap(commandsGet.getJsonCMD(0x59, 'getCommands', [group, false], 0x06))
    ], 1000)
}

def getAssociationGroup(Number groupNumber) {
  if (!validInteger(groupNumber, 1, 255)) {
    log.error 'Enter an integer association group number between 1 and 255.'
    return
  }
  int group = groupNumber.intValue()
  def request = zwave.associationV1.associationGet(groupingIdentifier: group)
  log.info "Requesting association membership for group ${group}. Missing reports are unknown, not empty."
  return zwaveSecureEncap(request.getJsonCMD(0x85, 'getGroup', [group], 0x03))
}

def getAssociationGroupCount() {
  if (state.associationsReportPending) {
    log.warn 'An associations report is waiting for the group count.'
    return
  }
  return requestAssociationGroupCount()
}

def getAssociationsReport() {
  if (state.associationsReportPending) {
    log.warn 'An associations report is already waiting for the group count.'
    return
  }
  state.associationsReportPending = true
  runIn(30, 'associationsReportCountTimeout')
  log.info 'Starting associations report; only groups within the reported count will be requested.'
  return requestAssociationGroupCount()
}

def associationsReportCountTimeout() {
  if (state.associationsReportPending) {
    state.remove('associationsReportPending')
    log.warn 'Associations report stopped: no valid group count response was received.'
  }
}

private def requestAssociationGroupCount() {
  def request = zwave.associationV1.associationGroupingsGet()
  log.info 'Requesting the number of supported association groups.'
  return zwaveSecureEncap(request.getJsonCMD(0x85, 'getGroupCount', [], 0x06))
}

private void requestReportedAssociationGroups(Map request, Map message, Number count) {
  if (!state.associationsReportPending || message.ep != 0 ||
        !(request.args instanceof List) || !request.args.isEmpty()) {
    return
  }

  state.remove('associationsReportPending')
  unschedule('associationsReportCountTimeout')
  if (!validInteger(count, 0, 255)) {
    log.error "Associations report stopped: invalid group count ${count}."
    return
  }
  if (count == 0) {
    log.info 'Associations report: the device reported no groups.'
    return
  }
  int total = count.intValue()
  def commands = (1..total).collect { group ->
        def groupRequest = zwave.associationV1.associationGet(groupingIdentifier: group)
        zwaveSecureEncap(groupRequest.getJsonCMD(0x85, 'getGroup', [group], 0x03))
  }
  log.info "Associations report: requesting groups 1 through ${total}; missing responses are unknown."
  diagnosticSendZwave { new hubitat.device.HubMultiAction(delayBetween(commands, 1000), hubitat.device.Protocol.ZWAVE) }
}

def getVersionInfo() {
  def request = zwave.versionV1.versionGet()
  log.info 'Requesting device Z-Wave version information. A missing response is unknown.'
  return zwaveSecureEncap(request.getJsonCMD(0x86, 'get', [], 0x12))
}

private Map parameterProfiles() {
  [
    // MultiSensor 6 reset triggers 100, 110 and 255 are write-only and never answer Gets.
    '0086/0002/0064': [2, 3, 4, 5, 8, 9, 39, 40, 41, 42, 43, 44, 45, 46, 48, 49, 50, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 64, 101, 102, 103, 111, 112, 113, 201, 202, 203, 204, 252],
    '0371/0003/00AF': [4, 8, 9, 10, 18, 19, 20, 80, 81, 82, 91, 92, 93, 101, 111, 255],
    '0371/0003/0002': [1, 2, 3, 4, 16, 80, 81, 82],
    '0175/0001/0012': (1..9).toList(),
    '0175/0100/0101': [1, 2, 11, 12, 13, 14, 21, 22, 25, 30],
    '010F/0602/1003': [1, 2, 3, 10, 11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 30, 31, 32, 40, 41, 42, 43, 50],
    '0460/0007/0081': [36, 39, 120, 201, 202, 203],
    '0460/0002/0084': [1, 17, 19, 20, 23, 25, 36, 39, 91, 92, 93, 94, 120, 201, 202, 203],
    '0271/0001/1A75': [1, 2, 3, 4, 6, 8, 9, 10, 11, 12, 13, 14, 15, 16]
  ]
}

private Map diagnosticToolsProfile() {
  def msr = device.getDataValue('MSR')
  if (!(msr instanceof String)) return null
  String fingerprint = msr.trim().replace('-', '/').toUpperCase(Locale.ROOT)
  def parameters = parameterProfiles()[fingerprint] ?: []
  def approved = diagnosticApprovedProfile(fingerprint)
  if (!parameters && !approved) return null
  return [parameters:parameters] + approved
}

def readAllParameters() {
  if (state.parametersPending || state.parameterWritePending) {
    log.warn 'Parameter read refused: a parameter read or write is already pending.'
    return
  }
  def fingerprint = device.getDataValue('MSR')
  def parameters = fingerprint instanceof String ?
      parameterProfiles()[fingerprint.replace('-', '/').toUpperCase(Locale.ROOT)] : null
  if (!parameters) {
    log.warn "Diag Parameter: Read All refused: no verified parameter list for fingerprint ${fingerprint ?: 'unknown'}."
    return
  }
  def commands = parameters.collect {
    zwaveSecureEncap(zwave.configurationV1.configurationGet(parameterNumber: it))
  }
  state.parametersPending = parameters.toList()
  state.parameterValues = [:]
  diagnosticParametersStarted()
  sendEvent(name: 'parameterValues', value: '{}')
  sendEvent(name: 'parametersReadStatus', value: "Requested parameters: ${parameters.join(', ')}")
  runIn(parameters.size() + 30, 'parametersReadTimeout')
  log.info "Diag Parameter: Read All requested: ${parameters.join(', ')}. Read-only; no settings written."
  return delayBetween(commands, 1000)
}

def parametersReadTimeout() {
  def pending = state.parametersPending
  if (pending) {
    state.remove('parametersPending')
    diagnosticParametersFinished()
    def message = "Incomplete: no report for parameters ${pending.join(', ')}; missing values are unknown."
    sendEvent(name: 'parametersReadStatus', value: message)
    log.warn message
  }
}

def getParameter(Number parameterNumber) {
  log.info "Parameter ${parameterNumber} requested (Get)."
  if (!validInteger(parameterNumber, 0, 255)) {
    log.error 'Enter an integer parameter number between 0 and 255.'
    return
  }
  if (state.parametersPending) {
    log.warn 'A parameter read is already in progress; wait for its reports or timeout.'
    return
  }
  if (state.parameterWritePending) {
    log.warn 'A parameter write is awaiting a report; wait for its result or timeout before another read.'
    return
  }
  int parameter = parameterNumber.intValue()
  def request = zwave.configurationV1.configurationGet(parameterNumber: parameter)
  return zwaveSecureEncap(request)
}

private void publishParameterValue(Number parameter, Number value) {
  if (parameter in ([1, 2, 3, 4, 16, 80, 81, 82, 83] + parameterProfiles().values().flatten())) {
    sendEvent(name: "parameter${parameter.intValue()}", value: value)
  }
  def values = state.parameterValues ?: [:]
  values[parameter.intValue().toString()] = value
  state.parameterValues = values
  diagnosticParameterReport(parameter, value)
  sendEvent(name: 'parameterValues', value: JsonOutput.toJson(values))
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

private def setColorParameter(int parameter, int size, Number value, int minimum, int maximum) {
  if (!validInteger(value, minimum, maximum)) {
    log.error "Aeotec ZWA002 parameter ${parameter}: enter an integer between ${minimum} and ${maximum}."
    return
  }
  if (device.getDataValue('MSR')?.trim()?.replace('-', '/')?.toUpperCase(Locale.ROOT) != '0371/0003/0002') {
    log.warn 'Color calibration refused: the exact Aeotec ZWA002 fingerprint is required.'
    return
  }
  return this."Diag Parameter: Set"(parameter, size, value)
}

private List colorGetCommands(List components = (0..4).toList()) {
  return components.collect { component ->
        def request = zwave.switchColorV1.switchColorGet(colorComponentId: component)
        zwaveSecureEncap(request.getJsonCMD(0x33, 'get', [component], 0x04))
  }
}

def getColorComponents() {
  if (state.colorWritePending) {
    log.warn 'A color write is awaiting read-back; wait for its result or timeout before another read.'
    return
  }
  log.info 'Requesting warm white, cold white, red, green and blue components. Missing reports are unknown.'
  return delayBetween(colorGetCommands(), 1000)
}

def setRgbColor(Number red, Number green, Number blue) {
  if (![red, green, blue].every { validInteger(it, 0, 255) }) {
    log.error 'Enter integer red, green and blue values between 0 and 255.'
    return
  }
  return setColorChannels(0, 0, red.intValue(), green.intValue(), blue.intValue(),
        "RGB ${[red.intValue(), green.intValue(), blue.intValue()]}; warm and cold white will be set to 0")
}

def setWhiteColor(Number warmWhite, Number coldWhite) {
  if (![warmWhite, coldWhite].every { validInteger(it, 0, 255) }) {
    log.error 'Enter integer warm-white and cold-white channel levels between 0 and 255, not kelvin.'
    return
  }
  return setColorChannels(warmWhite.intValue(), coldWhite.intValue(), 0, 0, 0,
        "white channels ${[warmWhite.intValue(), coldWhite.intValue()]}; red, green and blue will be set to 0")
}

private def setColorChannels(int warmWhite, int coldWhite, int red, int green, int blue, String description) {
  if (state.colorWritePending) {
    log.error 'A color write is awaiting read-back; wait for its result or timeout before another write.'
    return
  }
  def components = ['0': warmWhite, '1': coldWhite, '2': red, '3': green, '4': blue]
  def set = zwave.switchColorV1.switchColorSet(colorComponents: [0: warmWhite, 1: coldWhite, 2: red, 3: green, 4: blue])
  def colorTable = [warmWhite: warmWhite, coldWhite: coldWhite, red: red, green: green, blue: blue]
  def commands = [zwaveSecureEncap(set.getJsonCMD(0x33, 'set', [colorTable]))] + colorGetCommands()
  state.colorWritePending = [expected: components, observed: [:]]
  runIn(45, 'colorWriteTimeout')
  log.warn "Requesting ${description}. Read-back follows; reports do not prove which request caused the values."
  return delayBetween(commands, 3000)
}

def colorWriteTimeout() {
  def pending = state.colorWritePending
  if (pending) {
    state.remove('colorWritePending')
    log.warn "Color write result unknown: incomplete read-back after 45 seconds; observed ${pending.observed}."
  }
}

private void recordColorReport(int component, int value, boolean compareWrite = true) {
  def names = ['warm white', 'cold white', 'red', 'green', 'blue']
  def attributes = ['colorWarmWhite', 'colorColdWhite', 'colorRed', 'colorGreen', 'colorBlue']
  log.info "Color Report: ${names[component]} (${component}): ${value}"
  def observed = state.colorComponentValues ?: [:]
  observed[component.toString()] = value
  state.colorComponentValues = observed
  publishColorMode()
  sendEvent(name: attributes[component], value: value)
  def pending = state.colorWritePending
  if (!pending || !compareWrite) return
  pending.observed[component.toString()] = value
  state.colorWritePending = pending
  if (pending.observed.size() != 5) return
  state.remove('colorWritePending')
  unschedule('colorWriteTimeout')
  if (pending.observed == pending.expected) {
    log.info 'Color read-back matches the requested values; reports do not prove which request caused them.'
    } else {
    log.warn "Color read-back differs from the requested values: requested ${pending.expected}, observed ${pending.observed}."
  }
}

private void publishColorMode() {
  def observed = state.colorComponentValues ?: [:]
  def supported = state.colorSupportedComponents instanceof List ?
        state.colorSupportedComponents : ['0', '1', '2', '3', '4']
  def mode = 'Unknown'
  if (supported && supported.every { observed.containsKey(it) }) {
    boolean rgb = supported.any { it in ['2', '3', '4'] && observed[it] > 0 }
    boolean white = supported.any { it in ['0', '1'] && observed[it] > 0 }
    mode = rgb ? (white ? 'Mixed' : 'RGB') : (white ? 'CT' : 'Off')
  }
  if (state.derivedColorMode != mode) {
    state.derivedColorMode = mode
    sendEvent(name: 'colorMode', value: mode)
  }
}

private boolean validSwitchValue(int commandClass, value) {
  return commandClass == 0x25 ? value instanceof Boolean :
        value instanceof Number && validInteger(value, 0, 99)
}

private void publishSwitchState(int commandClass, value, boolean compareWrite = false) {
  if (commandClass == 0x26) sendEvent(name: 'level', value: value, unit: '%')
  def reported = (commandClass == 0x25 ? value : value > 0) ? 'on' : 'off'
  sendEvent(name: 'switch', value: reported)
  def pending = state.switchWritePending
  if (!compareWrite || pending?.commandClass != commandClass) return
  state.remove('switchWritePending')
  unschedule('switchWriteTimeout')
  if (reported == pending.expected) {
    log.info "Switch read-back matches requested ${pending.expected}; this does not prove which request caused it."
  } else {
    log.warn "Switch read-back differs: requested ${pending.expected}, reported ${reported}."
  }
}

private void recordSensorValue(type, scale, value) {
  def sensors = [
        1: [name: 'temperature', units: [0: 'C', 1: 'F']],
        3: [name: 'illuminance', units: [1: 'lx']],
        5: [name: 'humidity', units: [0: '%']],
        27: [name: 'ultravioletIndex', units: [0: '']]
    ]
  if (!(type instanceof Number) || !validInteger(type, 1, 255) ||
        !(scale instanceof Number) || !validInteger(scale, 0, 255) ||
        !(value instanceof Number) || !Double.isFinite(value.doubleValue())) {
    log.warn 'Invalid sensor reading or missing type/scale; no state attribute updated.'
    return
  }
  def sensor = sensors[type.intValue()]
  if (!sensor || !sensor.units.containsKey(scale.intValue())) {
    log.warn "Unsupported sensor type ${type} or scale ${scale}; no state attribute updated."
    return
  }
  if ((type == 5 && (value < 0 || value > 100)) || (type in [3, 27] && value < 0)) {
    log.warn "Out-of-range ${sensor.name} reading ${value}; no state attribute updated."
    return
  }
  def unit = sensor.units[scale.intValue()]
  sendEvent(name: sensor.name, value: value, unit: unit)
  log.info "Sensor Report: ${sensor.name}: ${value} ${unit}"
}

private void recordMotionState(boolean active) {
  def value = active ? 'active' : 'inactive'
  sendEvent(name: 'motion', value: value)
  log.info "Motion Report: ${value}"
}

private boolean publishValueUpdate(Map message, Map entry) {
  if (message.ep != 0 || entry.endpoint != 0 || entry.commandClass != message.cc ||
        entry.propertyName != entry.property || !entry.containsKey('newValue')) {
    return false
  }
  def value = entry.newValue
  if (message.cc in [0x25, 0x26] && message.cmd == 0x03 && entry.property == 'currentValue') {
    if (validSwitchValue(message.cc.intValue(), value)) {
      publishSwitchState(message.cc.intValue(), value)
        } else {
      log.warn 'Invalid switch-state notification; no state attribute updated.'
    }
    return true
  }
  if (message.cc == 0x33 && message.cmd == 0x04 && entry.property == 'currentColor') {
    if (entry.propertyKey instanceof Number && validInteger(entry.propertyKey, 0, 4) &&
            value instanceof Number && validInteger(value, 0, 255)) {
      recordColorReport(entry.propertyKey.intValue(), value.intValue(), false)
        } else {
      log.warn 'Invalid color notification; no state attribute updated.'
    }
    return true
  }
  if (message.cc == 0x31 && message.cmd == 0x05 && entry.metadata instanceof Map &&
        entry.metadata.ccSpecific instanceof Map) {
    recordSensorValue(entry.metadata.ccSpecific.sensorType, entry.metadata.ccSpecific.scale, value)
    return true
  }
  if (message.cc == 0x30 && message.cmd == 0x03 && entry.metadata instanceof Map &&
        entry.metadata.ccSpecific instanceof Map && entry.metadata.ccSpecific.sensorType == 12) {
    if (value instanceof Boolean) recordMotionState(value)
        else log.warn 'Invalid typed motion notification; no state attribute updated.'
    return true
  }
  if (message.cc == 0x71 && message.cmd == 0x05 &&
        entry.property == 'Home Security' && entry.propertyKey == 'Motion sensor status') {
    if (value in [0, 7, 8]) recordMotionState(value != 0)
        else log.warn "Unknown motion notification state ${value}; no state attribute updated."
    return true
  }
  return false
}

def clearAssociationGroup(Number groupNumber) {
  log.error 'Clearing groups is disabled to protect node 1; remove other nodes individually.'
  return
}

private boolean validInteger(Number value, int minimum, int maximum) {
  return value != null && value >= minimum && value <= maximum && value.intValue() == value
}

private boolean validParameterSize(Number value) {
  return validInteger(value, 1, 4) && value != 3
}

def parse(String description) {
  diagnosticMessage()
  if (settings?.enableRawLogging == true) {
    log.info "Raw Z-Wave response: ${description}"
  }
  if (description == null || description.trim().isEmpty()) {
    log.warn 'Empty Z-Wave response; no structured result available.'
    return
  }
  if (description.trim().startsWith('zw device:')) {
    parseNativeReport(description)
    return
  }

  def message
  try {
    message = new JsonSlurper().parseText(description)
    } catch (Exception e) {
    // JsonException is not listed among Hubitat's allowed imports.
    if (e.class.name != 'groovy.json.JsonException') throw e
    log.warn 'Z-Wave response is not valid JSON; enable raw logging for details.'
    return
  }
  if (!(message instanceof Map) || !(message.values instanceof List)) {
    log.warn 'Unexpected Z-Wave response envelope; enable raw logging for details.'
    return
  }
  if (message.cc == 0x85 && diagnosticToolsProfile()?.groups) parseDiagnosticAssociation(description)
  if (message.values.isEmpty()) {
    log.warn 'Z-Wave response contains no values; enable raw logging for details.'
    return
  }

  message.values.each { entry ->
        if (!(entry instanceof Map)) {
      log.warn 'Invalid Z-Wave value entry; enable raw logging for details.'
      return
        }
        diagnosticLegacyAlarmResponse(message,entry)
        if (diagnosticLegacyAlarmEntry(message,entry)) return
        if (!(entry.request instanceof Map)) {
      if (!entry.containsKey('request') && publishValueUpdate(message, entry)) return
      // Suppress recognized value notifications; raw logging still captures them.
      if (isVersionValueUpdate(message, entry)) {
        return
      }
      if (entry.request != null) {
        log.warn 'Invalid Z-Wave request context; enable raw logging for details.'
            } else if (settings?.enableRawLogging == true) {
        log.warn 'Z-Wave response has no request context.'
      }
      return
        }
        def request = entry.request
        def method = request.methodName
        if (message.cc in [0x30, 0x31] && method in ['getSupportedSensorTypes', 'get']) {
      int commandClass = message.cc.intValue()
      boolean discovery = method == 'getSupportedSensorTypes'
      int expectedCommand = discovery ? (commandClass == 0x31 ? 0x02 : 0x04) :
                (commandClass == 0x31 ? 0x05 : 0x03)
      if (message.cmd != expectedCommand || !(request.nodeId instanceof Number) ||
                message.ep != 0 || !(request.args instanceof List) ||
                (discovery ? !request.args.isEmpty() :
                    request.args.size() != 1 || !(request.args[0] instanceof Number) ||
                    !validInteger(request.args[0], 1, 255))) {
        log.warn 'Unexpected sensor response context; no state attribute updated.'
        return
      }
      if (discovery) {
        if (!(entry.response instanceof List) ||
                    !entry.response.every { it instanceof Number && validInteger(it, 1, 255) }) {
          log.warn 'Invalid supported-sensor response; sensor discovery remains pending.'
          return
        }
        refreshSupportedSensors(commandClass, entry.response)
            } else if (commandClass == 0x31) {
        def response = entry.response
        if (!(response instanceof Map) || !(response.scale instanceof Map)) {
          log.warn 'Invalid multilevel sensor response; no state attribute updated.'
          return
        }
        recordSensorValue(request.args[0], response.scale.key, response.value)
            } else if (request.args[0] == 12 && entry.response instanceof Boolean) {
        recordMotionState(entry.response)
            } else {
        log.warn 'Missing or untyped motion response; no state attribute updated.'
      }
      return
        }
        if (message.cc == 0x33 && method == 'getSupported') {
      if (message.cmd != 0x02 || !(request.nodeId instanceof Number) || message.ep != 0 ||
                !(request.args instanceof List) || !request.args.isEmpty() ||
                !(entry.response instanceof List) ||
                !entry.response.every { it instanceof Number && validInteger(it, 0, 8) }) {
        log.warn 'Missing or unexpected supported-color response; enable raw logging for details.'
        return
      }
      log.info "Supported color components: ${entry.response}"
      refreshSupportedColors(entry.response)
      return
        }
        if (message.cc in [0x25, 0x26] && method == 'get') {
      boolean binary = message.cc == 0x25
      def value = entry.response instanceof Map ? entry.response.currentValue : null
      if (message.cmd != 0x03 || !(request.nodeId instanceof Number) || message.ep != 0 ||
                !(request.args instanceof List) || !request.args.isEmpty() ||
                !validSwitchValue(message.cc.intValue(), value)) {
        log.warn 'Missing or unexpected switch-state response; enable raw logging for details.'
        return
      }
      def result = [sourceNodeId: request.nodeId, endpoint: message.ep, currentValue: value]
      def label = binary ? 'Switch Report' : 'Brightness Report'
      logJson(label, result)
      log.info "${label}: " + (binary ? (value ? 'on' : 'off') : "${value}%")
      publishSwitchState(message.cc.intValue(), value, true)
      return
        }
        if (message.cc == 0x33 && method == 'get') {
      if (message.cmd != 0x04 || !(request.nodeId instanceof Number) || message.ep != 0 ||
                !(request.args instanceof List) || request.args.size() != 1 ||
                !(request.args[0] instanceof Number) || !validInteger(request.args[0], 0, 4) ||
                !(entry.response instanceof Map) || !(entry.response.currentValue instanceof Number) ||
                !validInteger(entry.response.currentValue, 0, 255)) {
        log.warn 'Missing or unexpected color response; enable raw logging for details.'
        return
      }
      recordColorReport(request.args[0].intValue(), entry.response.currentValue.intValue())
      return
        }
        if (message.cc == 0x70 && method == 'get') {
      if (message.cmd != 0x06 || !(request.nodeId instanceof Number) ||
                !(message.ep instanceof Number) || !(request.args instanceof List) ||
                request.args.size() != 1 || !(request.args[0] instanceof Number) ||
                !(entry.response instanceof Number) || entry.response.longValue() != entry.response ||
                !validInteger(request.args[0], 0, 255)) {
        log.warn 'Missing or unexpected parameter response; enable raw logging for details.'
        return
      }
      def result = [
                sourceNodeId: request.nodeId, endpoint: message.ep, requestedParameter: request.args[0],
                reportedParameter: null, reportedSize: null, value: entry.response
            ]
      logJson('Parameter Report', result)
      log.info "Parameter Report: id: ${request.args[0]}, value: ${entry.response}"
      if (message.ep == 0) publishParameterValue(request.args[0], entry.response)
      return
        }
        def operations = [
            getGroupCount: [cc: 0x85, cmd: 0x06, field: 'groupCount', type: Number],
            getGroup: [cc: 0x85, cmd: 0x03, field: 'membership', type: Map],
            getGroupName: [cc: 0x59, cmd: 0x02, field: 'name', type: String],
            getGroupInfo: [cc: 0x59, cmd: 0x04, field: 'information', type: Map],
            getCommands: [cc: 0x59, cmd: 0x06, field: 'commands', type: Map],
            get: [cc: 0x86, cmd: 0x12, field: 'version', type: Map]
        ]
        def operation = operations[method]
        if (!operation) {
      if (method in ['addNodeIds', 'removeNodeIds'] && message.cc == 0x85) {
        def label = method == 'addNodeIds' ? 'Addition' : 'Removal'
        if (entry.containsKey('response') && entry.response != null) {
          def changeResult = [
                        operation: method, sourceNodeId: request.nodeId, endpoint: message.ep,
                        requestArguments: request.args, response: entry.response, verification: 'required'
                    ]
          logJson("Association ${label}", changeResult)
          log.info "Association ${label}: ${label.toLowerCase()} request: ${request.args}, response: ${entry.response}, verification: required (not a membership read-back)"
        }
        log.warn "Association ${label.toLowerCase()} response is not a membership read-back; verify with Group Association: Get."
      }
      return
        }
        if (message.cc != operation.cc || message.cmd != operation.cmd ||
            !(request.nodeId instanceof Number) || !(message.ep instanceof Number)) {
      log.warn "Unexpected ${method} response context; enable raw logging for details."
      return
        }
        def response = entry.response
        if (!entry.containsKey('response') || response == null || !operation.type.isInstance(response)) {
      log.warn "Missing or unexpected ${method} response; enable raw logging for details."
      return
        }
        if (method == 'getGroup' &&
            (!(response.maxNodes instanceof Number) || !(response.nodeIds instanceof List))) {
      log.warn 'Incomplete association membership response; enable raw logging for details.'
      return
        }
        if (method == 'getGroupInfo' &&
            (!(response.profile instanceof Number) || !(response.hasDynamicInfo instanceof Boolean))) {
      log.warn 'Incomplete association group information response; enable raw logging for details.'
      return
        }
        if (method == 'getCommands' && !response.values().every { it instanceof List }) {
      log.warn 'Unexpected association command list response; enable raw logging for details.'
      return
        }
        if (method == 'get' &&
            (!(response.libraryType instanceof Number) ||
             !(response.protocolVersion instanceof String) || response.protocolVersion.isEmpty() ||
             !(response.firmwareVersions instanceof List) || response.firmwareVersions.isEmpty() ||
             !response.firmwareVersions.every { it instanceof String && !it.isEmpty() } ||
             (response.containsKey('hardwareVersion') && !(response.hardwareVersion instanceof Number)))) {
      log.warn 'Incomplete or unexpected version response; enable raw logging for details.'
      return
        }

        def result = [operation: method, sourceNodeId: request.nodeId, endpoint: message.ep]
        if (method != 'getGroupCount' && method != 'get') {
      if (!(request.args instanceof List) || request.args.isEmpty() ||
                !(request.args[0] instanceof Number)) {
        log.warn "Missing requested group for ${method}; enable raw logging for details."
        return
      }
      result.requestedGroup = request.args[0]
        }
        if (method == 'getGroup') {
      result.reportedGroup = null
      result.groupIdentity = 'unverified'
        }
        result[operation.field] = response
        def resultType = [
            get: 'Version Info',
            getGroupCount: 'Association Group Count',
            getGroup: 'Association Group',
            getGroupName: 'Association Group Name',
            getGroupInfo: 'Association Group Info',
            getCommands: 'Association Commands'
        ][method]
        logJson(resultType, result)
        def context = "node: ${request.nodeId}, endpoint: ${message.ep}"
        def readable
        switch (method) {
            case 'get':
        if (message.ep == 0 && request.args == [] && request.nodeId > 0) diagnosticReport('version')
        def hardware = response.containsKey('hardwareVersion') ? response.hardwareVersion : 'unknown'
        def libraryTypes = [
                    0: 'Unknown', 1: 'Static Controller', 2: 'Controller',
                    3: 'Enhanced Slave', 4: 'Slave', 5: 'Installer',
                    6: 'Routing Slave', 7: 'Bridge Controller', 8: 'Device under Test',
                    9: 'N/A', 10: 'AV Remote', 11: 'AV Device'
                ]
        def libraryType = libraryTypes[response.libraryType] ?: 'Unrecognized'
        readable = "firmware version(s): ${response.firmwareVersions.join(' / ')}, protocol version: ${response.protocolVersion}, hardware: ${hardware}, library type: ${libraryType} (${response.libraryType})"
        break
            case 'getGroupCount':
        readable = "association group count: ${response}"
        break
            case 'getGroup':
        readable = "requested group: ${result.requestedGroup}, reported group: unknown, group identity: unverified, max nodes: ${response.maxNodes}, node IDs: ${response.nodeIds}"
        break
            case 'getGroupName':
        readable = "requested group: ${result.requestedGroup}, name: ${response}"
        break
            case 'getGroupInfo':
        readable = "requested group: ${result.requestedGroup}, " + response.collect { key, value -> "${key}: ${value}" }.join(', ')
        break
            case 'getCommands':
        readable = "requested group: ${result.requestedGroup}, commands by class: ${response}"
        break
        }
        log.info "${resultType}: ${context}, ${readable}"
        if (method == 'getGroupCount') {
      requestReportedAssociationGroups(request, message, response)
        }
  }
}

private void logJson(String label, Map result) {
  if (settings?.enableJsonLogging == true) {
    log.info "${label} (j): ${JsonOutput.toJson(result)}"
  }
}

private boolean isVersionValueUpdate(Map message, entry) {
  if (!(entry instanceof Map) || entry.containsKey('request') ||
        message.cc != 0x86 || message.cmd != 0x12 || !(message.ep instanceof Number) ||
        entry.commandClass != 0x86 || entry.endpoint != message.ep ||
        entry.propertyName != entry.property || !entry.containsKey('newValue')) {
    return false
  }
  switch (entry.property) {
        case 'libraryType':
        case 'hardwareVersion':
      return entry.newValue instanceof Number
        case 'protocolVersion':
      return entry.newValue instanceof String && !entry.newValue.isEmpty()
        case 'firmwareVersions':
      return entry.newValue instanceof List && !entry.newValue.isEmpty() &&
                entry.newValue.every { it instanceof String && !it.isEmpty() }
        default:
            return false
  }
}

private void parseNativeReport(String description) {
  def versions = [0x70: 1, 0x71: 3, 0x85: 1]
  def command = zwave.parse(description, versions)
  if (command?.class?.name == 'hubitat.zwave.commands.securityv1.SecurityMessageEncapsulation') {
    command = command.encapsulatedCommand(versions)
  }
  if (command?.class?.name == 'hubitat.zwave.commands.notificationv3.NotificationReport') {
    diagnosticUnknownNativeNotification(command)
    return
  }
  if (command?.class?.name == 'hubitat.zwave.commands.configurationv1.ConfigurationReport') {
    if (!(command.parameterNumber instanceof Number) || !validInteger(command.parameterNumber, 0, 255) ||
            !(command.size instanceof Number) || !validParameterSize(command.size) ||
            !(command.scaledConfigurationValue instanceof Number) ||
            command.scaledConfigurationValue.longValue() != command.scaledConfigurationValue) {
      log.warn 'Incomplete native parameter report; enable raw logging for details.'
      return
    }
    def result = [
            reportedParameter: command.parameterNumber,
            reportedSize: command.size,
            value: command.scaledConfigurationValue
        ]
    logJson('Parameter Report', result)
    log.info "Parameter Report: id: ${result.reportedParameter}, reported size: ${result.reportedSize}, value: ${result.value}"
    log.warn 'Hubitat-reported parameter sizes may be unreliable; check the device documentation.'
    publishParameterValue(command.parameterNumber, command.scaledConfigurationValue)
    return
  }
  if (command?.class?.name != 'hubitat.zwave.commands.associationv1.AssociationReport') {
    log.warn 'Native response is not an association or parameter report; enable raw logging for details.'
    return
  }
  if (!(command.groupingIdentifier instanceof Number) ||
        !(command.maxNodesSupported instanceof Number) ||
        !(command.nodeId instanceof List) ||
        !(command.reportsToFollow instanceof Number)) {
    log.warn 'Incomplete native association report; enable raw logging for details.'
    return
  }
  def result = [
        reportedGroup: command.groupingIdentifier,
        maxNodes: command.maxNodesSupported,
        nodeIds: command.nodeId,
        reportsToFollow: command.reportsToFollow
    ]
  logJson('Native Association Report', result)
  log.info "Native Association Report: reported group: ${result.reportedGroup}, max nodes: ${result.maxNodes}, node IDs in this report: ${result.nodeIds}, reports to follow: ${result.reportsToFollow}"
  if (command.reportsToFollow > 0) {
    log.warn 'Association report has additional segments; membership is incomplete.'
  }
}
