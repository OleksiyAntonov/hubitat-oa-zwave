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
// Hubitat reports decimal identifiers 373/256/257 for this model.
def ids = [manufacturer: 373, deviceType: 256, deviceId: 257]
// The raw-only path is exercised with an empty map; the shipped map is tested below.
def h = fixture('devolo/oa_devolo_scene_switch.groovy', classes, ids) {
    assert it.contains('sceneMap: [1: 1, 2: 2, 5: 3, 6: 4]')
    it.replace('sceneMap: [1: 1, 2: 2, 5: 3, 6: 4]', 'sceneMap: [:]')
}
def d = h.driver
assert h.capabilities.containsAll(['PushableButton', 'HoldableButton', 'ReleasableButton', 'Battery'])
def values = { name -> h.events.findAll { it.name == name }*.value }
def scene = { number, key, sequence ->
    d.zwaveEvent(h.report('centralscenev3.CentralSceneNotification',
        [sceneNumber: number, keyAttributes: key, sequenceNumber: sequence]))
}

d.updated()
assert values('numberOfButtons') == [4]

// No scene is mapped until a press test confirms the unit's numbering; reports stay raw evidence.
scene(1, 0, 10)
scene(5, 2, 11)
scene(5, 1, 12)
scene(5, 1, 12)
scene(6, 3, 13)
assert !values('pushed') && !values('held') && !values('released')
assert values('buttonRawScene').contains('scene=5 key=2 sequence=11')
assert values('buttonSceneObservations').last() == '{"1/0":1,"5/1":2,"5/2":1,"6/3":1}'
assert h.events.any { it.name == 'diagnosticLastIssue' && it.value.toString().startsWith('unsupported: Scene 1 key 0 has no confirmed') }

// Z-Wave JS value notifications with three-digit scene keys are recorded the same way.
d.parse(groovy.json.JsonOutput.toJson([cc: 91, cmd: 3, ep: 0,
    values: [[commandClass: 91, endpoint: 0, property: 'scene', propertyKey: '006', value: 0]]]))
assert values('buttonSceneObservations').last().contains('"6/0":1') && !values('pushed')
scene(0, 0, 14)
assert h.events.any { it.name == 'diagnosticLastIssue' && it.value.toString().startsWith('invalid: ') }

// The press-test map publishes buttons 1-4 for scenes 1, 2, 5, 6; other scenes and keys above 2 stay raw.
def mapped = fixture('devolo/oa_devolo_scene_switch.groovy', classes, ids)
def mappedScene = { number, key, sequence ->
    mapped.driver.zwaveEvent(mapped.report('centralscenev3.CentralSceneNotification',
        [sceneNumber: number, keyAttributes: key, sequenceNumber: sequence]))
}
def mappedValues = { name -> mapped.events.findAll { it.name == name }*.value }
mappedScene(1, 0, 16)
mappedScene(2, 0, 17)
mappedScene(6, 0, 18)
mappedScene(3, 0, 19)
assert mappedValues('pushed') == [1, 2, 4]
mappedScene(5, 0, 20)
mappedScene(5, 2, 21)
mappedScene(5, 2, 22)
mappedScene(5, 1, 23)
mappedScene(5, 1, 23)
mappedScene(2, 0, 24)
mappedScene(1, 3, 25)
assert mappedValues('pushed') == [1, 2, 4, 3, 2] && mappedValues('held') == [3] && mappedValues('released') == [3]
assert mappedValues('buttonDuplicateCount') == [1]

d.zwaveEvent(h.report('batteryv1.BatteryReport', [batteryLevel: 52]))
assert values('battery') == [52]
d.zwaveEvent(h.report('wakeupv2.WakeUpNotification', [:]))
assert values('wakeUpCount').last() == 1
assert h.calls.isEmpty() && h.hubCommands.isEmpty()

d."Diag Parameter: Read All"()
assert h.calls*.args*.parameterNumber == [1, 2, 11, 12, 13, 14, 21, 22, 25, 30]
d.parametersReadTimeout()
h.calls.clear()
// Parameter 13 value 6 is a source conflict; other values outside the manual are refused.
assert !d."Diag Parameter: Set"(13, 1, 6) && !d."Diag Parameter: Set"(1, 1, 3) &&
    !d."Diag Parameter: Set"(21, 1, 3) && !d."Diag Parameter: Set"(11, 2, 8) && !d."Diag Parameter: Set"(3, 1, 0)
assert h.calls.isEmpty()
assert d."Diag Parameter: Set"(21, 1, 255)
d.state.remove('parameterWritePending')
h.calls.clear()
d."Diag Association: Read"()
assert h.calls*.json == (1..5).collect { [133, 'getGroup', [it], 3] }
h.calls.clear()

// Unknown identity: no events, no commands.
ids.deviceId = 100
int before = values('buttonRawScene').size()
d.parse('{"cc":91,"cmd":3,"ep":0,"values":[{"commandClass":91,"endpoint":0,"property":"scene","propertyKey":"001","value":0}]}')
assert values('buttonRawScene').size() == before
assert !d.refresh() && h.calls.isEmpty()
ids.deviceId = 257
new GroovyShell(new Binding(driver: d)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
println 'Devolo Scene Switch: raw-only unmapped scenes, observation counts, confirmed map events, battery, reads, conflict-safe writes and groups passed.'
