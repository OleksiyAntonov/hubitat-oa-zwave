def fixture = new GroovyShell().evaluate(new File('tests/drivers/common/zwave_device_fixture.groovy'))
def ids = [MSR: '0403-0002-0003']
def h = fixture('abus/oa_abus_smoke.groovy', [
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
], ids)
def driver = h.driver
def smoke = { -> h.events.findAll { it.name == 'smoke' } }
def notify = { type, event, parameters ->
    driver.zwaveEvent(h.report('notificationv3.NotificationReport',
        [notificationType: type, event: event, eventParameter: parameters]))
}
assert h.calls.isEmpty() && smoke().isEmpty()
assert !h.capabilities.contains('CarbonMonoxideDetector')
assert h.commands.contains('Diag Parameter: Read All')
notify(1, 2, [])
assert smoke().last().value == 'detected'
int before = smoke().size()
[[1,0,[]], [1,0,[3]], [1,3,[]], [1,4,[]], [1,5,[]], [1,6,[]],
 [1,7,[]], [1,8,[]], [2,2,[]], [10,2,[]]].each { args -> notify(*args) }
assert smoke().size() == before
notify(1,0,[(short)2])
assert smoke().last().value == 'clear'
driver.zwaveEvent(h.report('sensorbinaryv2.SensorBinaryReport', [sensorType: 2, sensorValue: 255]))
assert smoke().last().value == 'detected'
before = smoke().size()
driver.zwaveEvent(h.report('sensorbinaryv2.SensorBinaryReport', [sensorType: 12, sensorValue: 0]))
driver.zwaveEvent(h.report('sensorbinaryv1.SensorBinaryReport', [sensorValue: 1]))
assert smoke().size() == before
driver.zwaveEvent(h.report('sensorbinaryv1.SensorBinaryReport', [sensorValue: 0]))
assert smoke().last().value == 'clear'
driver.zwaveEvent(h.report('batteryv1.BatteryReport', [batteryLevel: 80]))
driver.zwaveEvent(h.report('batteryv1.BatteryReport', [batteryLevel: 255]))
assert h.events.findAll { it.name == 'battery' }.last().value == 80
assert h.events.findAll { it.name == 'batteryReportValue' }.last().value == 255
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Smoke Alarm","propertyKey":"Sensor status","newValue":2}]}')
assert smoke().last().value == 'detected'
before = smoke().size()
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Smoke Alarm","propertyKey":"Maintenance status","newValue":5}]}')
assert h.events.findAll { it.name == 'smokeMaintenanceStatus' }.last().value == 'end of life'
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Smoke Alarm","propertyKey":"Sensor status","newValue":4}]}')
assert h.events.findAll { it.name == 'smokeMaintenanceStatus' }.last().value == 'end of life'
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Smoke Alarm","propertyKey":"Alarm status","newValue":0}]}')
driver.parse('{"cc":113,"cmd":5,"ep":1,"values":[{"commandClass":113,"endpoint":1,"property":"Smoke Alarm","propertyKey":"Sensor status","newValue":0}]}')
assert smoke().size() == before
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Smoke Alarm","propertyKey":"Sensor status","newValue":0}]}')
assert smoke().last().value == 'clear'
def stateless = { notification -> driver.parse(groovy.json.JsonOutput.toJson(
    [cc:113,cmd:5,ep:0,values:[[notificationEvent:notification]]])) }
stateless(type:1,event:2)
assert smoke().last().value == 'detected'
before = smoke().size()
stateless(type:1,event:3,label:'Smoke Alarm',eventLabel:'Smoke alarm test')
assert h.events.findAll { it.name == 'smokeAlarmStatus' }.last().value == 'test'
stateless(type:1,event:6)
assert h.events.findAll { it.name == 'smokeAlarmStatus' }.last().value == 'silenced'
stateless(type:1,event:0)
stateless(type:1,event:0,parameters:[3])
stateless(type:2,event:2)
stateless(type:1,event:'2')
assert smoke().size() == before
stateless(type:1,event:0,parameters:[2])
assert smoke().last().value == 'clear'
def get = { cc, args, response -> driver.parse(groovy.json.JsonOutput.toJson(
    [cc:cc,cmd:cc == 0x80 ? 3 : 5,ep:0,
     values:[[request:[methodName:'get',nodeId:140,args:args],response:response]]])) }
get(0x71, [[notificationType:1,notificationEvent:0]], [notificationEvent:2])
assert smoke().last().value == 'detected'
before = smoke().size()
get(0x71, [[notificationType:1]], [notificationEvent:3])
assert h.events.findAll { it.name == 'smokeAlarmStatus' }.last().value == 'test'
get(0x71, [[notificationType:1]], [notificationEvent:0])
get(0x71, [[notificationType:1]], [notificationEvent:0,eventParameters:[3]])
get(0x71, [[notificationType:2]], [notificationEvent:2])
get(0x71, [[notificationType:1]], [notificationType:2,notificationEvent:2])
get(0x71, [[notificationType:1]], [notificationEvent:'2'])
assert smoke().size() == before
get(0x71, [[notificationType:1]], [notificationEvent:0,eventParameters:2])
assert smoke().last().value == 'clear'
get(0x80, [], [level:76,isLow:false])
assert h.events.findAll { it.name == 'battery' }.last().value == 76
get(0x80, [], [level:0,isLow:true])
assert h.events.findAll { it.name == 'batteryReportValue' }.last().value == 255
int batteryReports = h.events.count { it.name == 'batteryReportValue' }
get(0x80, [], [level:'100',isLow:false])
get(0x80, [], [level:101,isLow:true])
get(0x80, [], [level:0.5,isLow:true])
get(0x80, [], [level:100,isLow:'false'])
get(0x80, [1], [level:100,isLow:false])
get(0x80, [], [:])
assert h.events.count { it.name == 'batteryReportValue' } == batteryReports
h.zwave.notificationV3 = [notificationGet: { Map args -> h.frame('notificationGet', args) }]
h.zwave.batteryV1 = [batteryGet: { -> h.frame('batteryGet', [:]) }]
assert driver.refresh().size() == 2
assert h.calls*.name == ['notificationGet','batteryGet']
assert h.calls*.json == [[0x71,'get',[[notificationType:1,notificationEvent:0]],0x05],
                        [0x80,'get',[],0x03]]
driver.diagnosticRefreshTimeout()
assert h.events.findAll { it.name == 'refreshStatus' }.last().value.contains('unknown, not offline')
assert !driver."Diag Parameter: Read All"()
assert h.calls.size() == 2
assert !h.jobs.keySet().any { it.toLowerCase().contains('clear') }
ids.MSR = '0403-0002-0004'
assert !driver.refresh()
ids.MSR = '0403-0002-0003'
// Both reviewed sources list no Configuration CC: every parameter read/write stays refused.
int sent = h.calls.size()
assert !driver."Diag Parameter: Get"(1) && !driver."Diag Parameter: Set"(1, 1, 0)
assert h.calls.size() == sent
assert !driver."Diag Association: Read"() && !driver."Diag Association: Add"(2, 26)
assert h.calls.size() == sent
assert driver."Diag Association: Count"() == 'secure associationCount'
driver.parse('{"cc":133,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getGroupCount","nodeId":133,"args":[]},"response":2}]}')
assert driver."Diag Association: Read"() == ['secure associationGet'] * 2
assert h.calls.findAll { it.name == 'associationGet' }*.args*.groupingIdentifier == [1, 2]
assert driver."Diag Association: Add"(2, 26) == 'secure associationSet'
assert h.calls.last().json == [0x85, 'addNodeIds', [2, 26]]
assert driver."Diag Association: Remove"(2, 26) == 'secure associationRemove'
assert h.calls.last().json == [0x85, 'removeNodeIds', [[groupId: 2, nodeIds: [26]]]]
sent = h.calls.size()
assert !driver."Diag Association: Add"(3, 26) && !driver."Diag Association: Remove"(3, 26)
assert !driver."Diag Association: Add"(4, 26) && !driver."Diag Association: Remove"(1, 1)
assert !driver."Diag Association: Add"(1, 0) && !driver."Diag Association: Add"(1, 233)
assert h.calls.size() == sent
driver.parse('{"cc":133,"cmd":3,"ep":0,"values":[{"request":{"methodName":"getGroup","args":[2]},"response":{"maxNodes":5,"nodeIds":[1,26]}}]}')
assert h.events.findAll { it.name == 'associationReport' }.last().value == '{"requestedGroup":2,"maxNodes":5,"nodeIds":[1,26]}'
int associationReports = h.events.count { it.name == 'associationReport' }
driver.parse('{"cc":133,"cmd":3,"ep":0,"values":[{"request":{"methodName":"getGroup","args":[3]},"response":{"maxNodes":5,"nodeIds":[1]}}]}')
assert h.events.count { it.name == 'associationReport' } == associationReports
ids.MSR = '0403-0002-0004'
assert !driver."Diag Association: Read"() && !driver."Diag Association: Add"(2, 26)
assert h.calls.size() == sent
ids.MSR = '0403-0002-0003'
// Wake Up reads are answered at the next check-in; setting stays user-only.
h.zwave.wakeUpV2 = [wakeUpIntervalCapabilitiesGet: { -> h.frame('wakeUpCapabilitiesGet', [:]) },
                    wakeUpIntervalGet: { -> h.frame('wakeUpIntervalGet', [:]) },
                    wakeUpIntervalSet: { Map args -> h.frame('wakeUpIntervalSet', args) }]
assert h.commands.containsAll(['Diag Wake-Up: Read Capabilities', 'Diag Wake-Up: Read Interval'])
assert h.commands.contains('Diag Wake-Up: Set Interval')
assert driver."Diag Wake-Up: Read Capabilities"() == 'secure wakeUpCapabilitiesGet'
assert h.calls.last().json == [0x84, 'getIntervalCapabilities', [], 0x0A]
// Interval still unknown: cover the 24 h inclusion default plus 10%.
assert h.jobs.diagnosticWakeUpCapabilitiesTimeout == 95040
assert !driver."Diag Wake-Up: Read Capabilities"()
driver.parse('{"cc":132,"cmd":10,"ep":0,"values":[{"request":{"methodName":"getIntervalCapabilities","args":[]},"response":{"minWakeUpInterval":600,"maxWakeUpInterval":86400,"defaultWakeUpInterval":4200,"wakeUpIntervalSteps":600}}]}')
assert h.events.findAll { it.name == 'wakeUpCapabilities' }.last().value == '{"min":600,"max":86400,"default":4200,"step":600}'
assert h.events.findAll { it.name == 'wakeUpCapabilitiesStatus' }.last().value.startsWith('Complete')
assert !h.jobs.containsKey('diagnosticWakeUpCapabilitiesTimeout')
assert driver."Diag Wake-Up: Read Interval"() == 'secure wakeUpIntervalGet'
assert h.calls.last().json == [0x84, 'getInterval', [], 0x06]
driver.parse('{"cc":132,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getInterval","args":[]},"response":{"wakeUpInterval":4200,"controllerNodeId":1}}]}')
assert h.events.findAll { it.name == 'wakeUpInterval' }.last().value == 4200
assert h.events.findAll { it.name == 'wakeUpControllerNodeId' }.last().value == 1
assert h.infos.last() == 'Wake Up interval: 4200 s (70.0 min), controller node: 1'
// Delayed, unlinked updates count only while a read is pending; a foreign controller warns.
int intervals = h.events.count { it.name == 'wakeUpInterval' }
def delayedWakeUp = { property, value -> driver.parse(groovy.json.JsonOutput.toJson([cc: 0x84, cmd: 6, ep: 0,
    values: [[commandClass: 0x84, endpoint: 0, property: property, newValue: value]]])) }
delayedWakeUp('wakeUpInterval', 3600)
assert h.events.count { it.name == 'wakeUpInterval' } == intervals
driver."Diag Wake-Up: Read Interval"()
delayedWakeUp('wakeUpInterval', 3600)
assert h.events.count { it.name == 'wakeUpInterval' } == intervals
delayedWakeUp('controllerNodeId', 5)
assert h.events.findAll { it.name == 'wakeUpInterval' }.last().value == 3600
assert h.warnings.last().contains('not hub node 1')
// Invalid payloads never publish; a timeout reports unknown, not offline.
intervals = h.events.count { it.name == 'wakeUpInterval' }
driver."Diag Wake-Up: Read Interval"()
driver.parse('{"cc":132,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getInterval","args":[]},"response":{"wakeUpInterval":"4200","controllerNodeId":1}}]}')
driver.parse('{"cc":132,"cmd":10,"ep":0,"values":[{"request":{"methodName":"getIntervalCapabilities","args":[]},"response":{"minWakeUpInterval":600}}]}')
assert h.events.count { it.name == 'wakeUpInterval' } == intervals
driver.diagnosticWakeUpIntervalTimeout()
assert h.events.findAll { it.name == 'wakeUpIntervalStatus' }.last().value.contains('unknown, not offline')
// Later waits follow the last reported interval (3600 s) plus margin.
driver."Diag Wake-Up: Read Capabilities"()
assert h.jobs.diagnosticWakeUpCapabilitiesTimeout == 4200
driver.diagnosticWakeUpCapabilitiesTimeout()
// Interval Set: only user-entered values in 60-86400 s, 60 s steps; nothing sent otherwise.
sent = h.calls.size()
[0, 30, 43230, 90000, -60, 43200.5].each { assert !driver."Diag Wake-Up: Set Interval"(it) }
assert h.calls.size() == sent && !h.events.any { it.name == 'wakeUpIntervalSetStatus' }
assert driver."Diag Wake-Up: Set Interval"(43200) == ['secure wakeUpIntervalSet', 'secure wakeUpIntervalGet']
assert h.calls[-2].args == [seconds: 43200, nodeid: 1]
assert h.calls[-2].json == [0x84, 'setInterval', [43200, 1]]
assert h.calls[-1].json == [0x84, 'getInterval', [], 0x06]
// The queued Set and Get arrive at the next wake-up of the current 3600 s interval.
assert h.jobs.diagnosticWakeUpIntervalTimeout == 4200
assert h.events.findAll { it.name == 'wakeUpIntervalSetStatus' }.last().value.startsWith('Requested 43200 s')
assert !driver."Diag Wake-Up: Set Interval"(86400) && !driver."Diag Wake-Up: Read Interval"()
driver.parse('{"cc":132,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getInterval","args":[]},"response":{"wakeUpInterval":43200,"controllerNodeId":1}}]}')
assert h.events.findAll { it.name == 'wakeUpIntervalSetStatus' }.last().value.startsWith('Read back 43200 s')
assert h.events.findAll { it.name == 'wakeUpIntervalStatus' }.last().value.startsWith('Complete')
driver."Diag Wake-Up: Read Interval"()
assert h.jobs.diagnosticWakeUpIntervalTimeout == 47520
driver.parse('{"cc":132,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getInterval","args":[]},"response":{"wakeUpInterval":43200,"controllerNodeId":1}}]}')
assert h.events.findAll { it.name == 'wakeUpIntervalSetStatus' }.last().value.startsWith('Read back')
// A different read-back is reported as a mismatch; no read-back stays unconfirmed.
driver."Diag Wake-Up: Set Interval"(86400)
driver.parse('{"cc":132,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getInterval","args":[]},"response":{"wakeUpInterval":43200,"controllerNodeId":1}}]}')
assert h.events.findAll { it.name == 'wakeUpIntervalSetStatus' }.last().value.startsWith('Mismatch')
assert h.warnings.last().contains('not the requested 86400 s')
driver."Diag Wake-Up: Set Interval"(43200)
driver.diagnosticWakeUpIntervalTimeout()
assert h.events.findAll { it.name == 'wakeUpIntervalSetStatus' }.last().value.startsWith('Unconfirmed')
sent = h.calls.size()
ids.MSR = '0403-0002-0004'
assert !driver."Diag Wake-Up: Read Capabilities"() && !driver."Diag Wake-Up: Read Interval"() &&
    !driver."Diag Wake-Up: Set Interval"(43200)
assert h.calls.size() == sent
ids.MSR = '0403-0002-0003'
// Observed wake-up: unsolicited battery, then an empty Wake Up Notification.
// The earlier 43200 s Set is unconfirmed, so one read-only Get is sent per gap.
sent = h.calls.size()
int invalidWarnings = h.warnings.count { it.contains('Empty Z-Wave JS envelope') }
driver.parse('{"cc":132,"cmd":7,"ep":0,"values":[]}')
assert h.calls.size() == sent + 1 && h.calls.last().json == [0x84, 'getInterval', [], 0x06]
assert h.hubCommands*.command == ['secure wakeUpIntervalGet']
assert h.jobs.diagnosticWakeUpIntervalTimeout == 300
driver.parse('{"cc":132,"cmd":7,"ep":0,"values":[]}')
assert h.calls.size() == sent + 1 && h.hubCommands.size() == 1
assert h.warnings.count { it.contains('Empty Z-Wave JS envelope') } == invalidWarnings
assert h.events.findAll { it.name == 'wakeUpCount' }*.value[-2..-1] == [1, 2]
assert h.events.any { it.name == 'lastWakeUpAt' }
driver.parse('{"cc":132,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getInterval","args":[]},"response":{"wakeUpInterval":43200,"controllerNodeId":1}}]}')
assert h.events.findAll { it.name == 'wakeUpInterval' }.last().value == 43200
assert h.events.findAll { it.name == 'wakeUpIntervalSetStatus' }.last().value ==~ /Read back 43200 s, controller node 1, at .* \(read at a later wake-up\); .*/
// Verified: later wake-ups send nothing.
h.hubCommands.clear()
sent = h.calls.size()
driver.zwaveEvent(h.report('wakeupv2.WakeUpNotification', [:]))
assert h.events.findAll { it.name == 'wakeUpCount' }.last().value == 3
assert h.calls.size() == sent && h.hubCommands.isEmpty()
// A status left by an older driver version is recognised; reads stop after three unanswered wakes.
h.events << [name: 'wakeUpIntervalSetStatus', value: 'Unconfirmed: no read-back for requested 86400 s; the stored interval is unknown, not offline.']
3.times {
    driver.parse('{"cc":132,"cmd":7,"ep":0,"values":[]}')
    driver.diagnosticWakeUpIntervalTimeout()
}
driver.parse('{"cc":132,"cmd":7,"ep":0,"values":[]}')
assert h.hubCommands.size() == 3 && h.calls.size() == sent + 3
assert h.events.findAll { it.name == 'wakeUpIntervalSetStatus' }.last().value.startsWith('Unconfirmed: no read-back for requested 86400 s')
driver."Diag Wake-Up: Read Interval"()
driver.parse('{"cc":132,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getInterval","args":[]},"response":{"wakeUpInterval":43200,"controllerNodeId":1}}]}')
assert h.events.findAll { it.name == 'wakeUpIntervalSetStatus' }.last().value.startsWith('Mismatch: read back 43200 s')
h.hubCommands.clear()
h.parsed.secureSmoke = h.report('securityv1.SecurityMessageEncapsulation',
    [payload:h.report('notificationv3.NotificationReport',
        [notificationType:1,event:2,eventParameter:[]])])
driver.parse('secureSmoke')
assert smoke().last().value == 'detected' && h.hubCommands.isEmpty()
driver.zwaveEvent(h.report('supervisionv1.SupervisionGet',
    [sessionID:7,payload:h.report('notificationv3.NotificationReport',
        [notificationType:1,event:0,eventParameter:[(short)2]])]))
assert smoke().last().value == 'clear'
assert h.calls.last().name == 'supervisionReport' && h.calls.last().args.status == 255
assert h.hubCommands.size() == 1
new GroovyShell(new Binding(driver: driver)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
println 'ABUS smoke: scoped alarm clearing, health/test isolation, native/JSON reports, battery/sleep safety, association and parameter-refusal tests passed.'
