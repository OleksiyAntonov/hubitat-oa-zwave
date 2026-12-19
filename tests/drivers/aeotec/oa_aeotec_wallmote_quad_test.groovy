def fixture = new GroovyShell().evaluate(new File('tests/drivers/common/zwave_device_fixture.groovy'))
def classes = [
    '''package hubitat.zwave.commands.batteryv1
       class BatteryReport extends hubitat.zwave.Command { Short batteryLevel }''',
    '''package hubitat.zwave.commands.centralscenev3
       class CentralSceneNotification extends hubitat.zwave.Command { Short sceneNumber, keyAttributes, sequenceNumber }''',
    '''package hubitat.zwave.commands.notificationv3
       class NotificationReport extends hubitat.zwave.Command { Short notificationType, event, v1AlarmType, v1AlarmLevel; List<Short> eventParameter }''',
    '''package hubitat.zwave.commands.wakeupv2
       class WakeUpNotification extends hubitat.zwave.Command {}'''
]
// Hubitat reports decimal identifiers 134/2/130 for this model.
def ids = [manufacturer: 134, deviceType: 2, deviceId: 130]
def h = fixture('aeotec/oa_aeotec_wallmote_quad.groovy', classes, ids)
def d = h.driver
assert h.capabilities.containsAll(['PushableButton', 'HoldableButton', 'ReleasableButton', 'Battery'])
def values = { name -> h.events.findAll { it.name == name }*.value }
def scene = { button, key, sequence ->
    d.zwaveEvent(h.report('centralscenev3.CentralSceneNotification',
        [sceneNumber: button, keyAttributes: key, sequenceNumber: sequence]))
}

d.updated()
assert values('numberOfButtons') == [4]
d.updated()
assert values('numberOfButtons') == [4]

// Distinct S0 messages with new sequence numbers are separate touches, even milliseconds apart.
scene(3, 0, 10)
scene(3, 0, 11)
assert values('pushed') == [3, 3]
assert h.events.findAll { it.name == 'pushed' }.every { it.isStateChange == true }
scene(3, 0, 11)
assert values('pushed') == [3, 3] && values('buttonDuplicateCount') == [1]

// Hold repeats are suppressed until release; release ends the hold.
scene(2, 2, 12)
scene(2, 2, 13)
scene(2, 2, 14)
scene(2, 1, 15)
assert values('held') == [2] && values('released') == [2]
scene(2, 2, 16)
assert values('held') == [2, 2]
d.initialize()
scene(2, 1, 17)
assert values('released') == [2, 2]

int pushed = values('pushed').size()
scene(5, 0, 18)
scene(0, 0, 19)
scene(1, 3, 20)
scene(1, 0, 256)
assert values('pushed').size() == pushed
// Specification scene IDs 5-8 stay raw-only until the unit's numbering is confirmed.
assert values('buttonRawScene').contains('scene=5 key=0 sequence=18')
assert h.events.any { it.name == 'diagnosticLastIssue' && it.value.toString().startsWith('unsupported: Scene 5 ') }

// Z-Wave JS stateless value notifications use `value`; no sequence number is supplied.
def jsScene = { key, value, Map extra = [:] ->
    d.parse(groovy.json.JsonOutput.toJson([cc: 91, cmd: 3, ep: 0,
        values: [[commandClass: 91, endpoint: 0, property: 'scene', propertyKey: key, value: value] + extra]]))
}
jsScene('004', 0)
assert values('pushed').last() == 4 && h.events.find { it.name == 'buttonReportSource' && it.value.contains('value notification') }
jsScene('001', 2)
jsScene('001', 2)
jsScene('001', 1)
assert values('held').last() == 1 && values('released').last() == 1 && values('held').size() == 3
pushed = values('pushed').size()
jsScene('005', 0)
jsScene('slowRefresh', 0)
jsScene('001', 3)
jsScene('001', 0, [endpoint: 1])
assert values('pushed').size() == pushed
// A value-update form with newValue is accepted as well.
d.parse('{"cc":91,"cmd":3,"ep":0,"values":[{"commandClass":91,"endpoint":0,"property":"scene","propertyKey":"002","newValue":0}]}')
assert values('pushed').last() == 2

// Battery accepts only the level byte; the built-in driver's paired "1" is not reproduced.
d.zwaveEvent(h.report('batteryv1.BatteryReport', [batteryLevel: 100]))
d.parse('{"cc":128,"cmd":3,"ep":0,"values":[{"commandClass":128,"endpoint":0,"property":"level","newValue":16}]}')
d.parse('{"cc":128,"cmd":3,"ep":0,"values":[{"commandClass":128,"endpoint":0,"property":"chargingStatus","newValue":1}]}')
d.parse('{"cc":128,"cmd":3,"ep":0,"values":[{"commandClass":128,"endpoint":0,"property":"isLow","newValue":true}]}')
assert values('battery') == [100, 16]
d.zwaveEvent(h.report('batteryv1.BatteryReport', [batteryLevel: 255]))
assert values('battery') == [100, 16] && values('batteryReportValue').last() == 255

// Power Management is recorded raw, never as battery state.
d.zwaveEvent(h.report('notificationv3.NotificationReport', [notificationType: 8, event: 12, eventParameter: []]))
d.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Power Management","propertyKey":"Battery load status","newValue":12}]}')
assert values('powerManagementEvent') == [12, 12] && values('battery') == [100, 16]
d.zwaveEvent(h.report('notificationv3.NotificationReport', [notificationType: 7, event: 3, eventParameter: []]))
assert !values('tamper')

d.zwaveEvent(h.report('wakeupv2.WakeUpNotification', [:]))
d.parse('{"cc":132,"cmd":7,"ep":0,"values":[]}')
assert values('wakeUpCount').last() == 2
assert h.calls.isEmpty() && h.hubCommands.isEmpty()

h.zwave.batteryV1 = [batteryGet: { -> h.frame('batteryGet', [:]) }]
assert d.refresh().size() == 1
d.diagnosticRefreshTimeout()
assert values('refreshStatus').last().contains('unknown, not offline')
h.calls.clear()

d."Diag Parameter: Read All"()
assert h.calls*.args*.parameterNumber == [1, 2, 3, 4, 39]
d.parametersReadTimeout()
h.calls.clear()
d."Diag Parameter: Get"(255)
assert !d."Diag Parameter: Set"(255, 4, 0) && !d."Diag Parameter: Set"(255, 4, 1431655765)
assert !d."Diag Parameter: Set"(4, 1, 2) && !d."Diag Parameter: Set"(39, 1, 4) &&
    !d."Diag Parameter: Set"(39, 1, 51) && !d."Diag Parameter: Set"(1, 2, 0) && !d."Diag Parameter: Set"(11, 1, 0)
assert h.calls.isEmpty()
assert d."Diag Parameter: Set"(4, 1, 3)
d.state.remove('parameterWritePending')
h.calls.clear()
d."Diag Association: Read"()
assert h.calls*.json == (1..9).collect { [133, 'getGroup', [it], 3] }
h.calls.clear()

// Unknown identity: no events, no commands.
ids.deviceId = 100
int before = values('pushed').size()
d.parse('{"cc":91,"cmd":3,"ep":0,"values":[{"commandClass":91,"endpoint":0,"property":"scene","propertyKey":"001","value":0}]}')
assert values('pushed').size() == before
assert !d.refresh() && h.calls.isEmpty()
ids.deviceId = 130
new GroovyShell(new Binding(driver: d)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
println 'Aeotec WallMote Quad: scene sequence de-duplication, hold suppression, JS value notifications, battery level only, raw power management, manual reads and reset refusal passed.'
