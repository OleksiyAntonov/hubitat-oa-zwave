// Run with: groovy tests/drivers/mcohome/oa_mcohome_a8_9_test.groovy
def loader = new GroovyClassLoader()
[
    '''package hubitat.device
       class HubMultiAction {
           HubMultiAction(List commands, Object protocol) { assert false: 'Unexpected guarded write' }
       }''',
    'package hubitat.zwave; class Command {}',
    '''package hubitat.zwave.commands.notificationv3
       class NotificationReport extends hubitat.zwave.Command { Short v1AlarmType, v1AlarmLevel }''',
    '''package hubitat.zwave.commands.sensormultilevelv5
       class SensorMultilevelReport extends hubitat.zwave.Command { Short sensorType, scale; Number scaledSensorValue }''',
    '''package hubitat.zwave.commands.configurationv1
       class ConfigurationReport extends hubitat.zwave.Command { Short parameterNumber; Number scaledConfigurationValue }''',
    '''package hubitat.zwave.commands.securityv1
       class SecurityMessageEncapsulation extends hubitat.zwave.Command {
           Object payload; Object encapsulatedCommand(Map versions) { payload }
       }''',
    '''package hubitat.zwave.commands.supervisionv1
       class SupervisionGet extends hubitat.zwave.Command {
           Object payload; Short sessionID; Object encapsulatedCommand(Map versions) { payload }
       }''',
    '''package hubitat.device
       enum Protocol { ZWAVE }
       class HubAction {
           String command; Protocol protocol
           HubAction(String command, Protocol protocol) { this.command=command; this.protocol=protocol }
       }'''
].each { loader.parseClass(it) }
def makeReport = { name, fields ->
    def report = loader.loadClass("hubitat.zwave.commands.${name}").newInstance()
    fields.each { key, value -> report."${key}" = value }
    report
}
def identifiers = [manufacturer: '351', deviceType: '43011', deviceId: '4946']
def events = [], calls = [], hubCommands = [], commands = [], capabilities = []
def jobs = [:], parsed = [:], settings = [:]
long clock = 1795200000000L
def frame = { name, args ->
    [format: { -> calls << [name: name, args: args]; name },
     getJsonCMD: { Object... values ->
         calls << [name: name, args: args, json: values.toList()]; name
     }]
}
def zwave = [
    sensorMultilevelV5: [sensorMultilevelGet: { Map args -> frame('sensorGet', args) }],
    configurationV1: [
        configurationGet: { Map args -> frame('parameterGet', args) },
        configurationSet: { Map args -> frame('parameterSet', args) }
    ],
    supervisionV1: [supervisionReport: { Map args -> frame('supervisionReport', args) }],
    associationV1: [
        associationGroupingsGet: { -> frame('associationGroupingsGet', [:]) },
        associationGet: { Map args -> frame('associationGet', args) },
        associationSet: { Map args -> frame('associationSet', args) },
        associationRemove: { Map args -> frame('associationRemove', args) }
    ],
    parse: { description, versions ->
        assert versions[0x31] == 5 && versions[0x71] == 3
        parsed[description]
    }
]
def binding = new Binding(state: [:], zwave: zwave, settings: settings,
    device: [getDataValue: { identifiers[it] }],
    log: [warn: { text -> }, info: { text -> }, debug: { text -> }])
def file = new File('drivers/mcohome/oa_mcohome_a8_9.groovy')
def source = file.text
[zwaveDiagnostics: 'oa_zwave_diagnostics.groovy', zwaveVersionDiagnostics: 'oa_zwave_version_diagnostics.groovy',
 zwaveSensorCommon: 'oa_zwave_sensor_common.groovy'].each { name, path ->
    source = source.replace("#include oa.${name}",
        new File("drivers/common/${path}").text.split('\n', 2)[1])
}
def driver = new GroovyShell(loader, binding).parse(source, file.name)
driver.metaClass.metadata = { Closure body -> body() }
driver.metaClass.definition = { Map args, Closure body -> body() }
driver.metaClass.command = { String name, List inputs = null -> commands << name }
driver.metaClass.capability = { name -> capabilities << name }
driver.metaClass.attribute = { name, type -> }
driver.metaClass.preferences = { Closure body -> body() }
driver.metaClass.input = { Map args -> }
driver.metaClass.sendEvent = { Map event -> events << event }
driver.metaClass.now = { -> clock }
driver.metaClass.runIn = { seconds, handler -> jobs[handler] = seconds }
driver.metaClass.unschedule = { handler -> jobs.remove(handler) }
driver.metaClass.zwaveSecureEncap = { String command -> "secure ${command}".toString() }
driver.metaClass.delayBetween = { List frames, seconds -> assert seconds in [1000,3000]; frames }
driver.metaClass.sendHubCommand = { command -> hubCommands << command }
driver.run()
assert calls.isEmpty() && events.isEmpty()
assert capabilities.contains('MotionSensor') && capabilities.contains('SmokeDetector') &&
    !capabilities.contains('Configuration')
assert commands.containsAll(['Diag Parameter: Get','Diag Parameter: Set',
    'Diag Association: Count','Diag Association: Read','Diag Association: Add','Diag Association: Remove',
    'Diag Motion: Get'])

def motionEvents = { -> events.findAll { it.name == 'motion' } }
def expireMotion = { ->
    clock = binding.state.mcohomeMotionDeadline
    driver.mcohomeMotionTimeout()
    assert motionEvents().last().value == 'inactive'
    assert !jobs.containsKey('mcohomeMotionTimeout')
}
parsed.notification = makeReport('notificationv3.NotificationReport', [v1AlarmType: 8, v1AlarmLevel: 9])
driver.parse('notification')
assert binding.state.legacyAlarmObservations['0'].alarmType.value == 8
assert binding.state.legacyAlarmObservations['0'].alarmLevel.value == 9
assert motionEvents().isEmpty() && hubCommands.isEmpty()
def sensor = { type, scale, value ->
    makeReport('sensormultilevelv5.SensorMultilevelReport',
        [sensorType: type, scale: scale, scaledSensorValue: value])
}
parsed.pir = sensor(2, 0, 1)
driver.parse('pir')
assert motionEvents().last().value == 'active'
assert jobs.mcohomeMotionTimeout == 120
driver.zwaveEvent(sensor(2, 1, 0))
assert motionEvents().last().value == 'active'
assert events.findAll { it.name == 'pirReportValue' }.last().value == 0
expireMotion()
assert motionEvents().last().value == 'inactive'
int before = motionEvents().size()
[2, 255, 0.5, Double.NaN, Double.POSITIVE_INFINITY].each { driver.zwaveEvent(sensor(2, 0, it)) }
driver.zwaveEvent(sensor(2, 2, 1))
driver.zwaveEvent(sensor(0x37, 0, 0))
assert motionEvents().size() == before
assert events.findAll { it.name == 'smokeDensity' }.last().value == 0
assert events.findAll { it.name == 'smoke' }.last().value == 'clear'
def smokeEvents = { -> events.findAll { it.name == 'smoke' } }
driver.zwaveEvent(sensor(0x37, 0, 1))
assert smokeEvents().last().value == 'detected' && motionEvents().size() == before
int smokeBefore = smokeEvents().size()
[0.5, 2, 100, 101, -1, Double.NaN].each { driver.zwaveEvent(sensor(0x37, 0, it)) }
driver.zwaveEvent(sensor(0x37, 1, 0))
assert smokeEvents().size() == smokeBefore && smokeEvents().last().value == 'detected'
assert events.findAll { it.name == 'smokeDensity' }.last().value == 100
driver.zwaveEvent(sensor(0x37, 0, 0))
assert smokeEvents().last().value == 'clear'
driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":97,"args":[2]},"response":{"scale":{"key":0},"value":1}}]}')
assert motionEvents().last().value == 'active'
driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"commandClass":49,"endpoint":0,"metadata":{"ccSpecific":{"sensorType":2,"scale":1}},"newValue":0}]}')
assert motionEvents().last().value == 'active'
expireMotion()
assert motionEvents().last().value == 'inactive'
before = motionEvents().size()
driver.parse('{"cc":49,"cmd":5,"ep":1,"values":[{"commandClass":49,"endpoint":1,"metadata":{"ccSpecific":{"sensorType":2,"scale":0}},"newValue":1}]}')
driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"commandClass":49,"endpoint":0,"metadata":{"ccSpecific":{"sensorType":2.5,"scale":0}},"newValue":1}]}')
driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"commandClass":49,"endpoint":0,"metadata":{"ccSpecific":{"sensorType":4294967298,"scale":0}},"newValue":1}]}')
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Home Security","propertyKey":"Motion sensor status","newValue":8}]}')
driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":"invalid","commandClass":49,"endpoint":0,"metadata":{"ccSpecific":{"sensorType":2,"scale":0}},"newValue":1}]}')
driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":97.5,"args":[2]},"response":{"scale":{"key":0},"value":1}}]}')
assert motionEvents().size() == before

[[1,1,64.4,'temperature','F'], [0x11,0,591,'carbonDioxide','ppm'],
 [5,0,57,'humidity','%'], [3,1,12,'illuminance','lx'], [0x23,1,3,'pm25','\u00b5g/m3'],
 [0x56,1,2,'pm1','\u00b5g/m3'], [0x27,1,0.521,'voc','ppm'],
 [0x1E,1,35,'loudness','dBA']].each { type, scale, value, name, unit ->
    driver.zwaveEvent(sensor(type, scale, value))
    assert events.last() == [name: name, value: value, unit: unit]
}
assert driver.refresh().size() == 9
assert calls.any { it.name == 'sensorGet' && it.args == [sensorType: 2, scale: 0] }
int requests = calls.size()
assert !driver.refresh() && calls.size() == requests
driver.diagnosticRefreshTimeout()
assert events.findAll { it.name == 'refreshStatus' }.last().value.contains('missing motion')
assert jobs.isEmpty()

// Hubitat explicit-scale Gets return scalar measurements, including PIR.
assert driver.refresh().size() == 9
[[1,0,18.5,'temperature'], [2,0,1,'motion'], [3,1,24,'illuminance'],
 [5,0,48,'humidity'], [0x11,0,620,'carbonDioxide'], [0x23,1,4,'pm25'],
 [0x27,1,0.521,'voc'], [0x1E,0,35,'loudness'], [0x37,0,0,'smokeDensity']].each {
    type, scale, value, name ->
    driver.parse(groovy.json.JsonOutput.toJson([
        cc:49, cmd:5, ep:0,
        values:[[request:[methodName:'get', nodeId:97, args:[type,scale]], response:value]]
    ]))
    assert events.findAll { it.name == name }.last().value == (name == 'motion' ? 'active' : value)
}
assert events.findAll { it.name == 'refreshStatus' }.last().value.startsWith('Complete')
assert jobs == [mcohomeMotionTimeout:120]
before = motionEvents().size()
driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":97,"args":[2,0]},"response":255}]}')
driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":97,"args":[2,2]},"response":0}]}')
assert motionEvents().size() == before
expireMotion()
before = motionEvents().size()
calls.clear()
assert driver."Diag Motion: Get"() == 'secure sensorGet'
assert calls == [[name:'sensorGet', args:[sensorType:2], json:[0x31,'get',[2],0x05]]]
assert jobs.isEmpty() && motionEvents().size() == before
driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":97,"args":[2]},"response":{"scale":{"key":0},"value":0}}]}')
assert motionEvents().last().value == 'inactive'

// Repeated active reports replace the deadline; idle and invalid reports do not shorten it.
driver.zwaveEvent(sensor(2, 0, 1))
clock += 90000L
driver.parse('pir')
assert binding.state.mcohomeMotionDeadline == clock + 120000L
clock += 30000L
driver.mcohomeMotionTimeout()
assert motionEvents().last().value == 'active' && jobs.mcohomeMotionTimeout == 90
driver.zwaveEvent(sensor(2, 0, 0))
driver.zwaveEvent(sensor(2, 0, 255))
assert binding.state.mcohomeMotionDeadline == clock + 90000L
clock += 89999L
driver.mcohomeMotionTimeout()
assert motionEvents().last().value == 'active' && jobs.mcohomeMotionTimeout == 1
expireMotion()

// Held motion and repeated identical PIR reports publish no duplicate events; service
// attributes publish at most once per minute while state keeps the exact latest values.
clock += 61000L
events.clear()
driver.zwaveEvent(sensor(2, 0, 1))
assert events.count { it.name == 'motion' } == 1 && events.count { it.name == 'pirReportValue' } == 1
assert events.count { it.name == 'lastReportAt' } == 1 && events.count { it.name == 'diagnosticCounters' } == 1
5.times {
    clock += 10000L
    driver.zwaveEvent(sensor(2, 0, 1))
}
assert events.count { it.name == 'motion' } == 1 && events.count { it.name == 'pirReportValue' } == 1
assert events.count { it.name == 'pirReportScale' } == 0
assert ['lastReportAt', 'lastReportType', 'reportReceivedAt', 'diagnosticCounters'].every { name ->
    events.count { it.name == name } == 1
}
assert binding.state.diagnosticLastReport == [at: binding.state.diagnosticReportTimes.motion, type: 'motion']
assert binding.state.mcohomeMotionDeadline == clock + 120000L && jobs.mcohomeMotionTimeout == 120
clock += 10000L
driver.zwaveEvent(sensor(2, 0, 1))
assert events.count { it.name == 'lastReportAt' } == 2 && events.count { it.name == 'motion' } == 1
clock += 60000L
driver.mcohomeMotionTimeout()
assert jobs.mcohomeMotionTimeout == 60 && events.count { it.name == 'motion' } == 1
expireMotion()
assert events.count { it.name == 'motion' } == 2

settings.motionTimeoutSeconds = 180
driver.zwaveEvent(sensor(2, 1, 1))
assert jobs.mcohomeMotionTimeout == 180
clock += 60000L
driver.initialize()
assert jobs.mcohomeMotionTimeout == 120 && motionEvents().last().value == 'active'
settings.motionTimeoutSeconds = 90
driver.updated()
assert jobs.mcohomeMotionTimeout == 30
clock += 30000L
driver.initialize()
assert motionEvents().last().value == 'inactive' && !jobs.containsKey('mcohomeMotionTimeout')
settings.motionTimeoutSeconds = 120
driver.zwaveEvent(sensor(2, 0, 1))
def deadline = binding.state.mcohomeMotionDeadline
[0, -1, 0.5, 86401, Double.NaN, '120'].each {
    settings.motionTimeoutSeconds = it
    driver.updated()
    assert binding.state.mcohomeMotionDeadline == deadline
    assert events.findAll { e -> e.name == 'diagnosticLastIssue' }.last().value.contains('motion timeout')
}
settings.clear()
assert driver.refresh().size() == 9
def requestsBeforeExpiry = groovy.json.JsonOutput.toJson(binding.state.diagnosticRequests)
def countersBeforeExpiry = groovy.json.JsonOutput.toJson(binding.state.diagnosticCounters)
expireMotion()
assert groovy.json.JsonOutput.toJson(binding.state.diagnosticRequests) == requestsBeforeExpiry
assert groovy.json.JsonOutput.toJson(binding.state.diagnosticCounters) == countersBeforeExpiry
driver.diagnosticRefreshTimeout()
assert hubCommands.isEmpty()

calls.clear()
assert driver."Diag Parameter: Read All"().size() == 26
assert calls.every { it.name == 'parameterGet' }
driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport',
    [parameterNumber: 8, scaledConfigurationValue: 0]))
def snapshot = new groovy.json.JsonSlurper().parseText(events.findAll { it.name == 'parameterSnapshot' }.last().value)
assert snapshot.values == ['8': 0]
assert binding.state.parametersPending.contains(11)
driver.parametersReadTimeout()
assert events.last().value.contains('Incomplete')
assert !events.last().value.contains('parameters 8,')
assert calls.every { it.name == 'parameterGet' }

// Manual writes are restricted to the documented parameter IDs, sizes and ranges.
def writeCases = (1..9).collect { number ->
    [number, number == 6 ? 2 : 1, number in [8,9] ? 1 : 0]
} + [[1,1,127],[6,2,32767]] + (10..18).collect { number -> [number,2,60] } +
    [[10,2,0],[10,2,35],[10,2,32767]]
writeCases.each { number, size, value ->
    calls.clear()
    def result = driver."Diag Parameter: Set"(number, size, value)
    assert result == ['secure parameterSet','secure parameterGet']
    assert calls == [
        [name:'parameterSet',args:[parameterNumber:number,size:size,scaledConfigurationValue:value]],
        [name:'parameterGet',args:[parameterNumber:number]]
    ]
    assert binding.state.parameterWritePending.parameter == number
    driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport',
        [parameterNumber:number, scaledConfigurationValue:value]))
    assert !binding.state.parameterWritePending
    assert events.findAll { it.name == 'parameterWriteStatus' }.last().value ==
        "Parameter write confirmed: ${number} = ${value}."
}
calls.clear()
[
    [1,2,0], [1,1,128], [6,1,0], [6,2,32768],
    [10,2,34], [10,2,1], [10,2,32768],
    [19,1,0], [47,1,0], [255,1,0]
].each { number, size, value ->
    assert !driver."Diag Parameter: Set"(number, size, value)
}
assert calls.isEmpty() && !binding.state.parameterWritePending
identifiers.MSR = '015F-A803-135A'
assert !driver."Diag Parameter: Set"(10,2,60)
assert calls.isEmpty() && !binding.state.parameterWritePending
identifiers.MSR = '015F-A803-1352'

// Association reads are limited to documented Lifeline group 1; changes stay refused.
calls.clear()
assert driver."Diag Association: Count"() == 'secure associationGroupingsGet'
assert calls == [[name:'associationGroupingsGet',args:[:],json:[0x85,'getGroupCount',[],0x06]]]
calls.clear()
assert driver."Diag Association: Read"() == ['secure associationGet']
assert calls == [[name:'associationGet',args:[groupingIdentifier:1],json:[0x85,'getGroup',[1],0x03]]]
calls.clear()
assert !driver."Diag Association: Add"(1, 5) && !driver."Diag Association: Remove"(1, 1)
assert calls.isEmpty()
driver.parse('{"cc":133,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getGroupCount","nodeId":97,"args":[]},"response":1}]}')
assert events.findAll { it.name == 'associationGroupCount' }.last().value == '1'
driver.parse('{"cc":133,"cmd":3,"ep":0,"values":[{"request":{"methodName":"getGroup","nodeId":97,"args":[1]},"response":{"maxNodes":1,"nodeIds":[1]}}]}')
assert new groovy.json.JsonSlurper().parseText(events.findAll { it.name == 'associationReport' }.last().value) ==
    [requestedGroup:1,maxNodes:1,nodeIds:[1]]
before = events.count { it.name == 'associationReport' }
driver.parse('{"cc":133,"cmd":3,"ep":0,"values":[{"request":{"methodName":"getGroup","nodeId":97,"args":[2]},"response":{"maxNodes":1,"nodeIds":[1]}}]}')
assert events.count { it.name == 'associationReport' } == before
identifiers.MSR = '015F-A803-135A'
calls.clear()
assert !driver."Diag Association: Count"() && !driver."Diag Association: Read"()
assert calls.isEmpty()
identifiers.MSR = '015F-A803-1352'

driver.zwaveEvent(makeReport('supervisionv1.SupervisionGet', [sessionID: 5, payload: sensor(2,0,1)]))
assert calls.last().args.status == 255
driver.zwaveEvent(makeReport('supervisionv1.SupervisionGet', [sessionID: 5, payload: sensor(2,0,255)]))
assert calls.last().args.status == 2
driver.zwaveEvent(makeReport('supervisionv1.SupervisionGet', [sessionID: 5,
    payload: loader.loadClass('hubitat.zwave.Command').newInstance()]))
assert calls.last().args.status == 0
assert hubCommands.size() == 3
identifiers.MSR = '015F-A803-135A'
calls.clear()
before = motionEvents().size()
driver.parse('pir')
assert !driver.refresh() && !driver."Diag Parameter: Read All"()
assert !driver."Diag Motion: Get"()
assert calls.isEmpty() && motionEvents().size() == before
clock = binding.state.mcohomeMotionDeadline
driver.mcohomeMotionTimeout()
assert motionEvents().size() == before && !jobs.containsKey('mcohomeMotionTimeout')
identifiers.remove('MSR')
new GroovyShell(new Binding(driver: driver)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
println 'MCOHome A8-9 retriggerable motion timeout, native/JSON PIR, environmental units, source identity guards, manual parameter write guards and supervision tests passed.'
