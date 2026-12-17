def fixture = new GroovyShell().evaluate(new File('tests/drivers/common/zwave_device_fixture.groovy'))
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
def ids = [MSR: '010F-0701-1001']
def h = fixture('fibaro/oa_fibaro_door_window.groovy', classes, ids)
def driver = h.driver
def values = { name -> h.events.findAll { it.name == name }*.value }
def notify = { type, event, parameters ->
    driver.zwaveEvent(h.report('notificationv3.NotificationReport',
        [notificationType: type, event: event, eventParameter: parameters]))
}
def update = { cc, cmd, fields ->
    driver.parse(groovy.json.JsonOutput.toJson([cc: cc, cmd: cmd, ep: 0,
        values: [[commandClass: cc, endpoint: 0] + fields]]))
}
assert h.capabilities.containsAll(['ContactSensor', 'Battery', 'TamperAlert', 'Refresh'])
assert values('contact').isEmpty()
notify(6, 22, [])
notify(6, 22, [])
assert values('contact') == ['open', 'open']
assert values('contactTransitionCount') == [0L, 0L]
notify(6, 23, [])
assert values('contact').last() == 'closed'
assert values('contactTransitionCount').last() == 1L
int before = values('contact').size()
[[6, 0, []], [7, 8, []], [7, 0, []], [0, 255, []]].each { notify(*it) }
driver.zwaveEvent(h.report('sensorbinaryv1.SensorBinaryReport', [sensorValue: 255]))
driver.zwaveEvent(h.report('basicv1.BasicSet', [value: 255]))
driver.zwaveEvent(h.report('basicv1.BasicReport', [value: 255]))
driver.zwaveEvent(h.report('sensorbinaryv2.SensorBinaryReport', [sensorType: 12, sensorValue: 255]))
driver.zwaveEvent(h.report('sensorbinaryv2.SensorBinaryReport', [sensorType: 10, sensorValue: 1]))
assert values('contact').size() == before
driver.zwaveEvent(h.report('sensorbinaryv2.SensorBinaryReport', [sensorType: 10, sensorValue: 255]))
assert values('contact').last() == 'open'
notify(7, 3, [])
notify(7, 0, [])
assert values('tamper') == ['detected']
notify(7, 0, [(short)3])
assert values('tamper').last() == 'clear'
assert values('contact').last() == 'open'
assert !h.jobs.keySet().any { it.toLowerCase().contains('clear') }
update(0x71, 5, [property: 'alarmType', newValue: 1])
update(0x71, 5, [property: 'alarmLevel', newValue: 0])
assert values('legacyAlarmObservations')
assert values('contact').last() == 'open'
update(0x71, 5, [property: 'Access Control', propertyKey: 'Door state (simple)', newValue: 23])
assert values('contact').last() == 'closed'
update(0x71, 5, [property: 'Access Control', propertyKey: 'Door state', newValue: 22])
assert values('contact').last() == 'open'
update(0x71, 5, [property: 'Access Control', propertyKey: 'Opening state', newValue: 0])
assert values('contact').last() == 'closed'
update(0x71, 5, [property: 'Access Control', propertyKey: 'Opening state', newValue: 1])
assert values('contact').last() == 'open'
update(0x71, 5, [property: 'Home Security', propertyKey: 'Cover status', newValue: 3])
assert values('tamper').last() == 'detected'
update(0x71, 5, [property: 'Home Security', propertyKey: 'Cover status', newValue: 0])
assert values('tamper').last() == 'clear'
update(0x30, 3, [metadata: [ccSpecific: [sensorType: 10]], newValue: true])
assert values('contact').last() == 'open'
before = values('contact').size()
update(0x30, 3, [metadata: [ccSpecific: [sensorType: 10]], newValue: 1])
update(0x71, 5, [property: 'Access Control', propertyKey: 'Door state (simple)', newValue: 0])
update(0x71, 5, [property: 'Access Control', propertyKey: 'Opening state', newValue: 2])
update(0x71, 5, [property: 'Access Control', propertyKey: 'Door state', newValue: 5632])
update(0x71, 5, [property: 'Access Control', propertyKey: 'Door state', newValue: 5633])
update(0x30, 3, [property: 'Any', metadata: [ccSpecific: [sensorType: 255]], newValue: true])
driver.parse('{"cc":113,"cmd":5,"ep":1,"values":[{"commandClass":113,"endpoint":1,"property":"Access Control","propertyKey":"Door state (simple)","newValue":23}]}')
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":1,"property":"Access Control","propertyKey":"Door state (simple)","newValue":23}]}')
assert values('contact').size() == before
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"notificationEvent":{"type":6,"event":23}}]}')
assert values('contact').last() == 'closed'
driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"request":{"nodeId":49,"methodName":"get","args":[10]},"response":true}]}')
assert values('contact').last() == 'open'
before = values('contact').size()
driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"request":{"nodeId":0,"methodName":"get","args":[10]},"response":false}]}')
assert values('contact').size() == before
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"request":{"nodeId":49,"methodName":"get","args":[{"notificationType":6}]},"response":{"notificationEvent":23}}]}')
assert values('contact').last() == 'closed'
before = values('contact').size()
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"request":{"nodeId":49,"methodName":"get","args":[{"notificationType":6}]},"response":{"notificationEvent":254}}]}')
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"request":{"nodeId":49,"methodName":"get","args":[{"notificationType":7}]},"response":{"notificationEvent":22}}]}')
assert values('contact').size() == before
driver.parse('bad')
assert h.state.diagnosticCounters.malformed
driver.zwaveEvent(h.report('batteryv1.BatteryReport', [batteryLevel: 80]))
driver.zwaveEvent(h.report('batteryv1.BatteryReport', [batteryLevel: 255]))
assert values('battery').last() == 80
assert values('batteryReportValue').last() == 255
h.zwave.batteryV1 = [batteryGet: { -> h.frame('batteryGet', [:]) }]
long dayMillis = 24L * 60 * 60 * 1000
h.state.contactBatteryReportedAt = driver.now() - dayMillis
h.state.contactBatteryRequestedAt = driver.now() - dayMillis
long staleBatteryReportAt = h.state.contactBatteryReportedAt
driver.zwaveEvent(h.report('batteryv1.BatteryReport', [batteryLevel: 256]))
assert h.state.contactBatteryReportedAt == staleBatteryReportAt
assert values('diagnosticLastIssue').last().contains('Invalid battery report')
driver.zwaveEvent(h.report('wakeupv2.WakeUpNotification', [:]))
assert values('wakeUpCount').last() == 1
assert values('lastWakeUpAt')
assert h.calls*.name == ['batteryGet']
assert h.hubCommands.size() == 1 && h.hubCommands[0].command == 'secure batteryGet'
driver.parse('{"cc":132,"cmd":7,"ep":0,"values":[]}')
assert values('wakeUpCount').last() == 2
assert h.calls*.name == ['batteryGet']
assert h.hubCommands.size() == 1
driver.parse('{"cc":128,"cmd":3,"ep":0,"values":[{"commandClass":128,"endpoint":0,"property":"level","newValue":80}]}')
assert h.state.contactBatteryReportedAt == driver.now()
h.state.contactBatteryRequestedAt = driver.now() - dayMillis
driver.zwaveEvent(h.report('wakeupv2.WakeUpNotification', [:]))
assert values('wakeUpCount').last() == 3
assert h.calls*.name == ['batteryGet']
assert h.hubCommands.size() == 1
h.calls.clear()
h.hubCommands.clear()
driver.parse('{"cc":132,"cmd":7,"ep":1,"values":[]}')
driver.parse('{"cc":132,"cmd":6,"ep":0,"values":[]}')
assert values('wakeUpCount').last() == 3
assert h.calls.isEmpty() && h.hubCommands.isEmpty()
def secure = h.report('securityv1.SecurityMessageEncapsulation',
    [payload: h.report('sensorbinaryv2.SensorBinaryReport', [sensorType: 10, sensorValue: 0])])
h.parsed.secure = secure
driver.parse('secure')
assert values('contact').last() == 'closed'
h.zwave.notificationV3 = [notificationGet: { Map args -> h.frame('contactGet', args) }]
h.calls.clear()
assert driver.refresh().size() == 2
assert h.calls*.name == ['contactGet', 'batteryGet']
assert h.calls[0].args == [notificationType: 6]
assert h.calls[0].json == [0x71, 'get', [[notificationType: 6]], 0x05]
driver.diagnosticRefreshTimeout()
assert values('refreshStatus').last().contains('unknown, not offline')
h.state.contactBatteryReportedAt = driver.now() - dayMillis
driver.zwaveEvent(h.report('wakeupv2.WakeUpNotification', [:]))
assert h.hubCommands.isEmpty()
h.state.contactBatteryRequestedAt = driver.now() + 1
driver.zwaveEvent(h.report('wakeupv2.WakeUpNotification', [:]))
assert h.hubCommands.isEmpty()
assert h.warnings.last().contains('invalid stored battery timestamp')
def documented = [1, 2, 3, 4, 10, 11, 12, 13, 14, 15, 20, 30, 31, 50, 51, 52, 53, 54, 55, 56, 70, 71, 72]
assert documented.every { n -> h.attributes.any { it[0] == "parameter${n}".toString() } }
h.calls.clear()
assert driver."Diag Parameter: Read All"()
assert h.calls*.name == ['parameterGet'] * documented.size()
assert h.calls*.args*.parameterNumber == documented
assert !driver."Diag Parameter: Get"(3)
driver.parse('{"cc":112,"cmd":6,"ep":0,"values":[{"request":{"nodeId":116,"methodName":"get","args":[3]},"response":6}]}')
driver.parse('{"cc":112,"cmd":6,"ep":0,"values":[{"request":{"nodeId":116,"methodName":"get","args":[53]},"response":-25}]}')
driver.parse('{"cc":112,"cmd":6,"ep":0,"values":[{"request":{"nodeId":116,"methodName":"get","args":[5]},"response":1}]}')
assert values('parameter3').last() == 6 && values('parameter53').last() == -25
assert !values('parameter5') && h.state.parametersPending.size() == documented.size() - 2
driver.parametersReadTimeout()
assert values('parametersReadStatus').last().startsWith('Incomplete')
h.calls.clear()
driver."Diag Parameter: Get"(5)
driver."Diag Parameter: Set"(3, 1, 0)
assert h.calls.isEmpty()
assert driver."Diag Parameter: Get"(72)
assert h.calls*.args == [[parameterNumber: 72]]
driver.parametersReadTimeout()
h.calls.clear()
driver."Diag Association: Read"()
assert h.calls*.json == (1..5).collect { [0x85, 'getGroup', [it], 0x03] }
driver.parse('{"cc":133,"cmd":3,"ep":0,"values":[{"request":{"nodeId":116,"methodName":"getGroup","args":[2]},"response":{"maxNodes":5,"nodeIds":[]}}]}')
assert values('associationReport').last() == '{"requestedGroup":2,"maxNodes":5,"nodeIds":[]}'
h.calls.clear()
driver."Diag Association: Add"(6, 2)
driver."Diag Association: Remove"(1, 1)
assert h.calls.isEmpty()
driver."Diag Association: Add"(2, 2)
driver."Diag Association: Remove"(2, 2)
assert h.calls*.name == ['associationSet', 'associationRemove'] && h.hubCommands.isEmpty()
ids.MSR = '010F-0700-1000'
before = values('contact').size()
assert !driver.refresh()
driver.parse('secure')
assert values('contact').size() == before
ids.MSR = '010F-0701-1001'
new GroovyShell(new Binding(driver: driver)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
def decimal = fixture('fibaro/oa_fibaro_door_window.groovy', classes,
    [manufacturer: '271', deviceType: '1793', deviceId: '4097'])
decimal.driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"notificationEvent":{"type":6,"event":22}}]}')
assert decimal.events.find { it.name == 'contact' }.value == 'open'
println 'Fibaro contact: exact identity, native/S0/JSON contact, unknown-state preservation, tamper, battery, sleep safety, read-only parameters, associations and diagnostics passed.'
