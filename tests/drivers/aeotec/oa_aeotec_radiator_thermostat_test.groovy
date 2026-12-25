import java.nio.file.Path

def fixture = new GroovyShell().evaluate(
    Path.of('tests/drivers/common/zwave_device_fixture.groovy').toUri())
def h = fixture('aeotec/oa_aeotec_radiator_thermostat.groovy', [
    '''package hubitat.zwave.commands.thermostatmodev2
       class ThermostatModeReport extends hubitat.zwave.Command { Short mode }''',
    '''package hubitat.zwave.commands.thermostatsetpointv2
       class ThermostatSetpointReport extends hubitat.zwave.Command { Short setpointType, scale; Number scaledValue }''',
    '''package hubitat.zwave.commands.batteryv1
       class BatteryReport extends hubitat.zwave.Command { Short batteryLevel }''',
    '''package hubitat.zwave.commands.switchmultilevelv1
       class SwitchMultilevelReport extends hubitat.zwave.Command { Short value }''',
    '''package hubitat.zwave.commands.notificationv3
       class NotificationReport extends hubitat.zwave.Command { Short notificationType, event }'''
], [manufacturer: '881', deviceType: '2', deviceId: '21'])
def driver = h.driver
def device = h.driver.binding.device
device.deviceNetworkId = 'ZWA021'
device.displayName = 'Bathroom Thermostat'
def children = [:], childEvents = [], createdChildren = []
def makeChild = { String dni, Integer id, Map data = [:] ->
    def childState = [:]
    [id: id, deviceNetworkId: dni, data: data,
     getDataValue: { key -> data[key] },
     updateDataValue: { key, value -> data[key] = value },
     currentValue: { name -> childState[name] },
     parse: { events ->
         childEvents.addAll(events)
         events.each { childState[it.name] = it.value }
     }]
}
driver.metaClass.getChildDevice = { String dni -> children[dni] }
driver.metaClass.addChildDevice = { String namespace, String type, String dni, Map properties ->
    createdChildren << [namespace: namespace, type: type, dni: dni] + properties
    children[dni] = makeChild(dni, 9001)
}
h.zwave.thermostatModeV2 = [thermostatModeGet: { -> h.frame('modeGet', [:]) },
                            thermostatModeSet: { Map args -> h.frame('modeSet', args) }]
h.zwave.thermostatSetpointV2 = [thermostatSetpointGet: { Map args -> h.frame('setpointGet', args) },
                                thermostatSetpointSet: { Map args -> h.frame('setpointSet', args) }]
h.zwave.batteryV1 = [batteryGet: { -> h.frame('batteryGet', [:]) }]
h.zwave.switchMultilevelV1 = [switchMultilevelGet: { -> h.frame('valveGet', [:]) }]
def last = { name -> h.events.findAll { it.name == name }.with { it ? it.last().value : null } }
def lastUnit = { name -> h.events.findAll { it.name == name }.with { it ? it.last().unit : null } }

assert h.capabilities.containsAll(['Thermostat', 'ThermostatHeatingSetpoint', 'TemperatureMeasurement', 'Battery', 'Refresh'])
assert h.commands.containsAll(['Energy Save Setpoint: Set', 'Mode: Energy Save Heat', 'Mode: Full Power'])

driver.updated()
assert last('supportedThermostatModes') == '["off","heat","energy save heat","full power"]'
assert last('supportedThermostatFanModes') == '[]'
assert last('minSetpoint') == 8 && last('maxSetpoint') == 28
assert lastUnit('minSetpoint') == '°C' && lastUnit('maxSetpoint') == '°C'
assert h.calls.isEmpty()
assert createdChildren == [[namespace: 'hubitat', type: 'Generic Component Switch', dni: 'ZWA021-full-power',
    name: 'Bathroom Thermostat - Full Power', label: 'Bathroom Thermostat - Full Power', isComponent: false]]
assert children.size() == 1 && childEvents.isEmpty() && h.hubCommands.isEmpty()
int supportEvents = h.events.size()
driver.updated()
assert h.events.size() == supportEvents
assert createdChildren.size() == 1

// Refresh: JSON Gets only, no writes.
assert driver.refresh().size() == 6
assert h.calls*.name == ['sensorGet', 'modeGet', 'setpointGet', 'setpointGet', 'batteryGet', 'valveGet']
assert h.calls.findAll { it.name == 'setpointGet' }*.json == [[0x43, 'get', [1], 0x03], [0x43, 'get', [11], 0x03]]
h.calls.clear()
driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":143,"args":[1]},"response":{"value":17.35,"scale":{"key":0}}}]}')
driver.parse('{"cc":64,"cmd":3,"ep":0,"values":[{"request":{"methodName":"get","nodeId":143,"args":[]},"response":{"mode":1}}]}')
driver.parse('{"cc":67,"cmd":3,"ep":0,"values":[{"request":{"methodName":"get","nodeId":143,"args":[1]},"response":{"value":22,"scale":{"key":0}}}]}')
driver.parse('{"cc":67,"cmd":3,"ep":0,"values":[{"request":{"methodName":"get","nodeId":143,"args":[11]},"response":{"value":18,"scale":{"key":0}}}]}')
assert last('refreshStatus').startsWith('Partial')
driver.parse('{"cc":128,"cmd":3,"ep":0,"values":[{"request":{"methodName":"get","nodeId":143,"args":[]},"response":{"level":100,"isLow":false}}]}')
assert last('refreshStatus').startsWith('Complete')
assert last('temperature') == 17.35 && lastUnit('temperature') == '°C' && last('thermostatMode') == 'heat' && last('thermostatModeCode') == 1
assert last('heatingSetpoint') == 22 && last('energySaveHeatingSetpoint') == 18 && last('battery') == 100
assert last('thermostatSetpoint') == 22
assert last('thermostatOperatingState') == null
assert childEvents.last() == [name: 'switch', value: 'off']

// Setpoint: native Set, JSON Get, confirmed by the matching report.
assert !driver.setHeatingSetpoint(7.5) && !driver.setHeatingSetpoint(28.5) && !driver.setHeatingSetpoint(21.25)
assert h.calls.isEmpty()
assert driver.setHeatingSetpoint(21.5) == ['secure setpointSet', 'secure setpointGet']
assert h.calls[0].args.setpointType == 1 && h.calls[0].args.scale == 0 && h.calls[0].args.precision == 1 &&
    h.calls[0].args.scaledValue == 21.5
assert h.calls[1].json == [0x43, 'get', [1], 0x03]
int requestsBeforeDuplicate = h.events.count { it.name == 'switchRequestedAt' }
assert !driver.setHeatingSetpoint(21.50)
assert h.calls*.name == ['setpointSet', 'setpointGet']
assert h.events.count { it.name == 'switchRequestedAt' } == requestsBeforeDuplicate
driver.parse('{"cc":67,"cmd":3,"ep":0,"values":[{"commandClass":67,"endpoint":0,"property":"setpoint","propertyKey":1,"metadata":{"unit":"°C","ccSpecific":{"setpointType":1}},"newValue":21.5}]}')
assert last('heatingSetpoint') == 21.5 && last('thermostatSetpoint') == 21.5
// Home Assistant shows a bare 'C' verbatim for the thermostatSetpoint sensor.
assert lastUnit('heatingSetpoint') == '°C' && lastUnit('thermostatSetpoint') == '°C'
assert last('switchCommandStatus').startsWith('Complete')
h.calls.clear()
assert driver."Energy Save Setpoint: Set"(17) == ['secure setpointSet', 'secure setpointGet']
assert h.calls[0].args.setpointType == 11
driver.zwaveEvent(h.report('thermostatsetpointv2.ThermostatSetpointReport', [setpointType: 11, scale: 0, scaledValue: 17.0]))
assert last('energySaveHeatingSetpoint') == 17 && last('switchCommandStatus').startsWith('Complete')
driver.parse('{"cc":67,"cmd":3,"ep":0,"values":[{"commandClass":67,"endpoint":0,"property":"setpoint","propertyKey":1,"metadata":{"unit":"°F"},"newValue":70}]}')
assert last('heatingSetpoint') == 21.5
h.calls.clear()

// Hub cache: currentValue without skipCache returns the pre-execution value; thermostatSetpoint must follow reports.
def liveValue = device.currentValue
def staleSnapshot = [thermostatMode: 'energy save heat', heatingSetpoint: 22, energySaveHeatingSetpoint: 18]
device.currentValue = { name, skipCache = false -> skipCache ? liveValue(name, true) : staleSnapshot[name] }
driver.zwaveEvent(h.report('thermostatmodev2.ThermostatModeReport', [mode: 1]))
assert last('thermostatMode') == 'heat' && last('thermostatSetpoint') == 21.5
driver.zwaveEvent(h.report('thermostatsetpointv2.ThermostatSetpointReport', [setpointType: 1, scale: 0, scaledValue: 19.0]))
assert last('heatingSetpoint') == 19 && last('thermostatSetpoint') == 19
driver.zwaveEvent(h.report('thermostatsetpointv2.ThermostatSetpointReport', [setpointType: 11, scale: 0, scaledValue: 17.0]))
assert last('thermostatSetpoint') == 19
device.currentValue = liveValue
h.calls.clear()

// Modes: only device-supported heating modes; cooling and fan commands refused.
['auto', 'cool', 'emergencyHeat', 'fanOn', 'fanAuto', 'fanCirculate'].each { assert !driver."${it}"() }
assert !driver.setThermostatMode('cool') && !driver.setThermostatFanMode('on') && !driver.setCoolingSetpoint(25)
assert h.calls.isEmpty()
assert driver."Mode: Energy Save Heat"() == ['secure modeSet', 'secure modeGet']
assert h.calls[0].args == [mode: 11]
driver.parse('{"cc":64,"cmd":3,"ep":0,"values":[{"commandClass":64,"endpoint":0,"property":"mode","newValue":11}]}')
assert last('thermostatMode') == 'energy save heat' && last('thermostatSetpoint') == 17
assert last('switchCommandStatus').startsWith('Complete')
h.calls.clear()
assert driver.off() == ['secure modeSet', 'secure modeGet'] && h.calls[0].args == [mode: 0]
driver.zwaveEvent(h.report('thermostatmodev2.ThermostatModeReport', [mode: 0]))
assert last('thermostatMode') == 'off'
driver.zwaveEvent(h.report('thermostatmodev2.ThermostatModeReport', [mode: 15]))
assert last('thermostatMode') == 'full power'
assert childEvents.last() == [name: 'switch', value: 'on']
int childStateEvents = childEvents.size()
driver.zwaveEvent(h.report('thermostatmodev2.ThermostatModeReport', [mode: 15]))
assert childEvents.size() == childStateEvents
driver.zwaveEvent(h.report('thermostatmodev2.ThermostatModeReport', [mode: 2]))
assert last('thermostatMode') == 'full power' && last('thermostatModeCode') == 2
assert childEvents.size() == childStateEvents
h.calls.clear()
def fullPowerChild = children['ZWA021-full-power']
driver.componentOff(fullPowerChild)
assert h.calls*.name == ['modeSet', 'modeGet']
assert h.calls[0].args == [mode: 1]
assert h.hubCommands.size() == 1 && h.hubCommands.last().commands == ['secure modeSet', 'secure modeGet']
assert childEvents.size() == childStateEvents
driver.zwaveEvent(h.report('thermostatmodev2.ThermostatModeReport', [mode: 1]))
assert childEvents.last() == [name: 'switch', value: 'off']
h.calls.clear()
driver.componentOn(fullPowerChild)
assert h.calls*.name == ['modeSet', 'modeGet'] && h.calls[0].args == [mode: 15]
assert h.hubCommands.size() == 2 && childEvents.last() == [name: 'switch', value: 'off']
driver.zwaveEvent(h.report('thermostatmodev2.ThermostatModeReport', [mode: 15]))
assert childEvents.last() == [name: 'switch', value: 'on']
h.calls.clear()
driver.componentOn([id: 9002, deviceNetworkId: 'ZWA021-full-power'])
assert h.calls.isEmpty() && h.hubCommands.size() == 2
h.warnings.clear()

// Missing a matching setpoint report is a confirmation failure, not a failed-node timeout.
h.hubCommands.clear()
5.times {
    assert driver.setHeatingSetpoint(20) == ['secure setpointSet', 'secure setpointGet']
    driver.diagnosticSwitchTimeout()
    assert last('switchCommandStatus').startsWith('Timed out:') &&
        last('switchCommandStatus').contains('heatingSetpoint:20')
}
assert h.calls*.name == ['setpointSet', 'setpointGet'] * 5
assert last('healthStatus') == 'online' && !h.jobs.diagnosticHealthProbe && h.hubCommands.isEmpty()
h.calls.clear()
assert driver.setHeatingSetpoint(20) && driver.setHeatingSetpoint(19.5)
driver.zwaveEvent(h.report('thermostatsetpointv2.ThermostatSetpointReport', [setpointType: 1, scale: 0, scaledValue: 20]))
assert last('switchCommandStatus').startsWith('Requested: heatingSetpoint:19.5')
driver.zwaveEvent(h.report('thermostatsetpointv2.ThermostatSetpointReport', [setpointType: 1, scale: 0, scaledValue: 19.5]))
assert last('switchCommandStatus').startsWith('Complete')
assert driver.heat()
driver.diagnosticSwitchTimeout()
assert h.state.diagnosticHealth.timeouts == 1
h.calls.clear()

// Valve position and notifications.
driver.parse('{"cc":38,"cmd":3,"ep":0,"values":[{"commandClass":38,"endpoint":0,"property":"currentValue","newValue":42}]}')
assert last('valvePosition') == 42 && last('thermostatOperatingState') == 'heating'
driver.zwaveEvent(h.report('switchmultilevelv1.SwitchMultilevelReport', [value: 0]))
assert last('thermostatOperatingState') == 'idle'
driver.zwaveEvent(h.report('switchmultilevelv1.SwitchMultilevelReport', [value: 120]))
assert last('valvePosition') == 0
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Power Management","propertyKey":"Battery maintenance status","newValue":10}]}')
assert last('batteryMaintenance') == 'replace soon'
driver.zwaveEvent(h.report('notificationv3.NotificationReport', [notificationType: 8, event: 11]))
assert last('batteryMaintenance') == 'replace now'
driver.zwaveEvent(h.report('notificationv3.NotificationReport', [notificationType: 9, event: 3]))
assert last('hardwareStatus') == 'failure'
driver.zwaveEvent(h.report('notificationv3.NotificationReport', [notificationType: 6, event: 22]))
assert last('diagnosticLastIssue').contains('not mapped')

// Parameters: documented ranges only; parameter 8 negative offsets use the signed read-back.
assert !driver."Diag Parameter: Set"(2, 1, 3)
assert !driver."Diag Parameter: Set"(8, 1, 100)
assert !driver."Diag Parameter: Set"(9, 1, 0)
assert driver."Diag Parameter: Set"(8, 1, 251) == ['secure parameterSet', 'secure parameterGet']
assert h.calls[0].args == [parameterNumber: 8, size: 1, scaledConfigurationValue: -5]
driver.zwaveEvent(h.report('configurationv1.ConfigurationReport', [parameterNumber: 8, scaledConfigurationValue: -5]))
assert last('parameterWriteStatus').contains('confirmed')
assert !driver."Diag Association: Add"(1, 1)
h.calls.clear()

// Silence watchdog: every frame re-arms 24 h; silence marks offline without sending or blocking commands.
assert h.jobs.diagnosticSilenceCheck == 86400
long nowMs = 1795200000000L
h.state.diagnosticLastFrameMs = nowMs - 3600000L
driver.diagnosticSilenceCheck()
assert h.jobs.diagnosticSilenceCheck == 82800 && last('healthStatus') != 'offline'
h.state.remove('diagnosticLastFrameMs')
h.state.diagnosticLastMessageAt = 'not a timestamp'
driver.diagnosticSilenceCheck()
assert last('healthStatus') != 'offline'
assert h.warnings.last().contains('last frame time is unknown')
h.state.diagnosticLastMessageAt = new Date(nowMs - 90000000L).format("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", TimeZone.getTimeZone('UTC'))
h.jobs.remove('diagnosticSilenceCheck')
driver.updated()
assert h.jobs.diagnosticSilenceCheck == 1
h.calls.clear(); h.hubCommands.clear()
driver.diagnosticSilenceCheck()
assert last('healthStatus') == 'offline' && last('healthDetail').contains('no frame from the node for 25 h')
assert h.state.diagnosticHealth.reason == 'silence' && !h.jobs.diagnosticHealthProbe
assert h.calls.isEmpty() && h.hubCommands.isEmpty()
assert driver.refresh().size() == 6
h.calls.clear()
driver.parse('{"cc":38,"cmd":3,"ep":0,"values":[{"commandClass":38,"endpoint":0,"property":"currentValue","newValue":0}]}')
assert last('healthStatus') == 'online' && last('healthDetail').contains('after silence since')
assert h.state.diagnosticHealth == [status: 'online', timeouts: 0] && h.jobs.diagnosticSilenceCheck == 86400

// Unknown identity: no commands.
new GroovyShell(new Binding(driver: driver)).evaluate(
    Path.of('tests/drivers/common/zwave_version_diagnostics_test.groovy').toUri())
h.calls.clear()
h.driver.binding.device.getDataValue = { null }
assert !driver.refresh() && !driver.setHeatingSetpoint(21) && !driver.heat()
driver.componentOn(fullPowerChild)
assert h.calls.isEmpty()
assert h.hubCommands.isEmpty() && h.warnings.any { it.contains('identity or thermostat fingerprint') }
println 'oa_aeotec_radiator_thermostat_test: OK'
