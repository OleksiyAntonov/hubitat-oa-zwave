def fixture = new GroovyShell().evaluate(new File('tests/drivers/common/zwave_device_fixture.groovy'))
// Hubitat reports decimal identifiers 134/4/117 for this model.
def ids = [manufacturer: 134, deviceType: 4, deviceId: 117]
def h = fixture('aeotec/oa_aeotec_range_extender_6.groovy', [], ids)
def d = h.driver
assert h.capabilities.containsAll(['PowerSource', 'Refresh'])
assert !h.capabilities.any { it in ['Battery', 'Switch', 'SwitchLevel', 'ColorControl'] }
assert h.definitions*.name == ['oa@aeotec-range-extender-6']
def values = { name -> h.events.findAll { it.name == name }*.value }

// Power source is product-fixed and published once.
d.installed()
d.updated()
assert values('powerSource') == ['mains']
assert h.calls.isEmpty() && h.hubCommands.isEmpty()

// Refresh is a read-only Version Get; the response completes it.
h.zwave.versionV1 = [versionGet: { -> h.frame('versionGet', [:]) }]
assert d.refresh() == ['secure versionGet']
assert h.calls*.json == [[0x86, 'get', [], 0x12]]
assert !d.refresh()
d.parse(groovy.json.JsonOutput.toJson([cc: 0x86, cmd: 0x12, ep: 0,
    values: [[request: [methodName: 'get', nodeId: 15, args: []],
              response: [libraryType: 3, protocolVersion: '4.54', firmwareVersions: ['1.3'], hardwareVersion: 0]]]]))
assert values('refreshStatus').last().startsWith('Complete: received version')
assert !h.state.diagnosticRequests?.refresh
h.calls.clear()
assert d.refresh().size() == 1
d.diagnosticRefreshTimeout()
assert values('refreshStatus').last().contains('unknown, not offline')
h.calls.clear()

// Measurements are never inferred.
assert d.zwaveEvent(h.report('sensormultilevelv5.SensorMultilevelReport', [sensorType: 1, scale: 0, scaledSensorValue: 20])) == null

// Read All covers documented readable parameters only.
d."Diag Parameter: Read All"()
assert h.calls*.args*.parameterNumber == [82, 200, 252, 254]
d.zwaveEvent(h.report('configurationv1.ConfigurationReport', [parameterNumber: 82, scaledConfigurationValue: 0]))
assert values('parameter82') == [0]
d.parametersReadTimeout()
h.calls.clear()
[33, 255].each { d."Diag Parameter: Get"(it) }
assert h.calls.isEmpty()

// Writes: LED 82 (0/1) and tag 254 (1-32767) only; tests, reset, lock and partner ID stay blocked.
assert !d."Diag Parameter: Set"(33, 4, 0) && !d."Diag Parameter: Set"(255, 4, 1431655765) &&
    !d."Diag Parameter: Set"(255, 1, 0) && !d."Diag Parameter: Set"(252, 1, 1) &&
    !d."Diag Parameter: Set"(200, 1, 1) && !d."Diag Parameter: Set"(254, 2, 0) &&
    !d."Diag Parameter: Set"(254, 2, 32768) && !d."Diag Parameter: Set"(254, 1, 5) &&
    !d."Diag Parameter: Set"(82, 1, 2) && !d."Diag Parameter: Set"(82, 2, 1)
assert h.calls.isEmpty()
assert d."Diag Parameter: Set"(82, 1, 1)
d.state.remove('parameterWritePending')
assert d."Diag Parameter: Set"(254, 2, 1)
d.state.remove('parameterWritePending')
assert d."Diag Parameter: Set"(254, 2, 32767)
d.state.remove('parameterWritePending')
assert h.calls.findAll { it.name == 'parameterSet' }*.args*.parameterNumber == [82, 254, 254]
h.calls.clear()

// Lifeline group 1 only; the controller stays protected.
d."Diag Association: Read"()
assert h.calls*.json == [[133, 'getGroup', [1], 3]]
h.calls.clear()
assert !d."Diag Association: Remove"(1, 1) && !d."Diag Association: Add"(2, 1)
assert h.calls.isEmpty()

// Unknown identity: no events, no commands.
ids.deviceId = 100
int events = h.events.size()
assert !d.refresh() && h.calls.isEmpty()
d."Diag Parameter: Read All"()
assert !d."Diag Parameter: Set"(82, 1, 1) && h.calls.isEmpty()
d.updated()
assert values('powerSource') == ['mains']
ids.deviceId = 117
new GroovyShell(new Binding(driver: d)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
println 'Aeotec Range Extender 6: mains power source, read-only refresh, documented reads, LED/tag writes only, lifeline group and controller protection passed.'
