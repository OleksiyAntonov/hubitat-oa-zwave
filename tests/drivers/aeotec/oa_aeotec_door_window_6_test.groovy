import java.nio.file.Path

def fixture = new GroovyShell().evaluate(
    Path.of('tests/drivers/common/zwave_device_fixture.groovy').toUri())
def classes = [
    '''package hubitat.zwave.commands.basicv1
       class BasicSet extends hubitat.zwave.Command { Short value }
       class BasicReport extends hubitat.zwave.Command { Short value }''',
    '''package hubitat.zwave.commands.batteryv1
       class BatteryReport extends hubitat.zwave.Command { Short batteryLevel }''',
    '''package hubitat.zwave.commands.notificationv3
       class NotificationReport extends hubitat.zwave.Command { Short notificationType, event, v1AlarmType, v1AlarmLevel; List<Short> eventParameter }''',
    '''package hubitat.zwave.commands.sensorbinaryv1
       class SensorBinaryReport extends hubitat.zwave.Command { Short sensorValue }''',
    '''package hubitat.zwave.commands.sensorbinaryv2
       class SensorBinaryReport extends hubitat.zwave.Command { Short sensorValue, sensorType }''',
    '''package hubitat.zwave.commands.wakeupv2
       class WakeUpNotification extends hubitat.zwave.Command {}'''
]
def ids = [manufacturer: '134', deviceType: '2', deviceId: '112']
def h = fixture('aeotec/oa_aeotec_door_window_6.groovy', classes, ids)
def d = h.driver
def values = { name -> h.events.findAll { it.name == name }*.value }
def binary = { byteValue ->
    d.zwaveEvent(h.report('sensorbinaryv1.SensorBinaryReport', [sensorValue: byteValue]))
}
def parameter = { value ->
    d.zwaveEvent(h.report('configurationv1.ConfigurationReport',
        [parameterNumber: 1, scaledConfigurationValue: value]))
}
def update = { cc, cmd, fields, endpoint = 0 ->
    d.parse(groovy.json.JsonOutput.toJson([cc: cc, cmd: cmd, ep: endpoint,
        values: [[commandClass: cc, endpoint: endpoint] + fields]]))
}
h.zwave.sensorBinaryV1 = [sensorBinaryGet: { -> h.frame('binaryGet', [:]) }]
h.zwave.batteryV1 = [batteryGet: { -> h.frame('batteryGet', [:]) }]
// After reinclusion polarity is unknown: Refresh reads parameter 1 first, read-only.
assert d.refresh().size() == 3
assert h.calls*.name == ['parameterGet', 'binaryGet', 'batteryGet'] && h.calls[0].args == [parameterNumber: 1]
d.diagnosticRefreshTimeout()
h.calls.clear()
binary(255)
assert !values('contact') && h.warnings.any { it.contains('polarity') }
assert h.state.diagnosticCounters.deferred == 1 && !h.state.diagnosticCounters.unsupported
[0, 1].each { polarity ->
    parameter(polarity)
    [0, 255].each { byteValue ->
        def report = h.report('basicv1.BasicSet', [value: byteValue])
        h.parsed.basic = report
        d.parse('basic')
        String expected = (byteValue == 255) != (polarity == 1) ? 'open' : 'closed'
        assert values('contact').last() == expected
        d.zwaveEvent(h.report('securityv1.SecurityMessageEncapsulation', [payload: report]))
        assert values('contact').last() == expected
        binary(byteValue)
        assert values('contact').last() == expected
        d.zwaveEvent(h.report('sensorbinaryv2.SensorBinaryReport', [sensorValue: byteValue]))
        assert values('contact').last() == expected
        d.zwaveEvent(h.report('sensorbinaryv2.SensorBinaryReport', [sensorType: 0, sensorValue: byteValue]))
        assert values('contact').last() == expected
        update(32, 1, [property: 'currentValue', newValue: byteValue])
        assert values('contact').last() == expected
        update(32, 3, [property: 'currentValue', newValue: byteValue])
        assert values('contact').last() == expected
        update(48, 3, [metadata: [ccSpecific: [sensorType: 0]], newValue: byteValue == 255])
        assert values('contact').last() == expected
        update(48, 3, [metadata: [ccSpecific: [sensorType: 10]], newValue: byteValue == 255])
        assert values('contact').last() == expected
    }
}
// Z-Wave JS labels the observed v1 untyped binary report as sensorType 255 ("Any").
parameter(0)
update(48, 3, [property: 'Any', metadata: [ccSpecific: [sensorType: 255]], newValue: true])
assert values('contact').last() == 'open'
update(48, 3, [property: 'Any', metadata: [ccSpecific: [sensorType: 255]], newValue: false])
assert values('contact').last() == 'closed'
int before = values('contact').size()
binary(1)
d.zwaveEvent(h.report('basicv1.BasicReport', [value: 255]))
update(32, 1, [property: 'currentValue', newValue: 255], 1)
update(32, 1, [property: 'other', newValue: 255])
assert values('diagnosticLastIssue').last().contains('cc=32, cmd=1, property=other')
update(48, 3, [metadata: [ccSpecific: [sensorType: 11]], newValue: true])
parameter(2)
binary(255)
assert values('contact').size() == before
parameter(0)
assert d."Diag Parameter: Set"(1, 1, 1)
binary(255)
assert values('contact').size() == before
parameter(1)
binary(0)
assert values('contact').last() == 'open'
d.zwaveEvent(h.report('notificationv3.NotificationReport',
    [notificationType: 6, event: 23, eventParameter: []]))
assert values('contact').last() == 'closed'
d.zwaveEvent(h.report('batteryv1.BatteryReport', [batteryLevel: 76]))
h.calls.clear()
d.zwaveEvent(h.report('wakeupv2.WakeUpNotification', [:]))
d.parse('{"cc":132,"cmd":7,"ep":0,"values":[]}')
assert values('wakeUpCount').last() == 2 && h.calls.isEmpty() && h.hubCommands.isEmpty()
// Hubitat forwards the Wake Up Interval Report destination as a separate value update.
def count = { key -> h.state.diagnosticCounters[key] ?: 0 }
int unsupported = count('unsupported'), invalid = count('invalid'), reports = count('reports')
int contactEvents = values('contact').size()
update(132, 6, [property: 'controllerNodeId', newValue: 1])
assert count('unsupported') == unsupported && count('invalid') == invalid && count('reports') == reports
update(132, 6, [property: 'controllerNodeId', newValue: '1'])
update(132, 6, [property: 'controllerNodeId', newValue: 1], 1)
update(132, 5, [property: 'controllerNodeId', newValue: 1])
assert count('invalid') == invalid + 2 && count('unsupported') == unsupported + 1
assert values('contact').size() == contactEvents && values('wakeUpCount').last() == 2
assert !values('wakeUpInterval') && !values('wakeUpControllerNodeId') && h.calls.isEmpty() && h.hubCommands.isEmpty()
assert d.refresh().size() == 2
assert h.calls*.name == ['binaryGet', 'batteryGet']
d.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"request":{"nodeId":27,"methodName":"get","args":[]},"response":false}]}')
assert values('contact').last() == 'open'
d.diagnosticRefreshTimeout()
h.calls.clear()
d."Diag Parameter: Read All"()
assert h.calls*.args*.parameterNumber == [1, 39, 101, 111, 121]
d.parametersReadTimeout()
h.calls.clear()
[252, 255].each { number ->
    assert !d."Diag Parameter: Get"(number)
    assert !d."Diag Parameter: Set"(number, 4, 1431655765)
}
assert !d."Diag Parameter: Set"(1, 2, 0)
assert !d."Diag Parameter: Set"(39, 1, 9)
assert h.calls.isEmpty()
d."Diag Association: Read"()
assert h.calls*.json == [[133, 'getGroup', [1], 3]]
h.calls.clear()
ids.deviceId = '130'
d.parse('basic')
assert !d.refresh() && !d."Diag Parameter: Read All"()
assert h.calls.isEmpty() && values('contact').last() == 'open'
println 'Sensor 6: observed polarity, raw/S0/JS reports, scoped identity, sleeping safety and blocked reset/lock operations passed.'
