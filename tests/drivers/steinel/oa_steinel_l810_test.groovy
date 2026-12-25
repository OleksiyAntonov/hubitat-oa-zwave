import java.nio.file.Path

def fixture = new GroovyShell().evaluate(
    Path.of('tests/drivers/common/zwave_device_fixture.groovy').toUri())
def ids = [MSR:'0271-0001-1A75']
def h = fixture('steinel/oa_steinel_l810.groovy',[
    '''package hubitat.zwave.commands.switchmultilevelv2
       class SwitchMultilevelReport extends hubitat.zwave.Command { Short value }''',
    '''package hubitat.zwave.commands.switchbinaryv1
       class SwitchBinaryReport extends hubitat.zwave.Command { Short value }''',
    '''package hubitat.zwave.commands.basicv1
       class BasicReport extends hubitat.zwave.Command { Short value }''',
    '''package hubitat.zwave.commands.notificationv3
       class NotificationReport extends hubitat.zwave.Command { Short notificationType,event,v1AlarmType,v1AlarmLevel; List<Short> eventParameter }''',
    '''package hubitat.zwave.commands.multichannelv4
       class MultiChannelCmdEncap extends hubitat.zwave.Command {
           Short sourceEndPoint,destinationEndPoint=0; Boolean bitAddress=false; Object payload
           Object encapsulatedCommand(Map versions) { payload }
       }'''
],ids)
def d = h.driver
h.zwave.switchMultilevelV2 = [
    switchMultilevelGet:{ -> h.frame('levelGet',[:]) },
    switchMultilevelSet:{ Map args -> h.frame('levelSet',args) }]
h.zwave.switchMultilevelV1 = [
    switchMultilevelStartLevelChange:{ Map args -> h.frame('levelStart',args) },
    switchMultilevelStopLevelChange:{ -> h.frame('levelStop',[:]) }]
h.zwave.notificationV3 = [notificationGet:{ Map args -> h.frame('notificationGet',args) }]
h.zwave.configurationV1.configurationSet = { Map args -> h.frame('parameterSet',args) }
h.zwave.associationV1 = [
    associationGroupingsGet:{ -> h.frame('associationCount',[:]) },
    associationGet:{ Map args -> h.frame('associationGet',args) },
    associationSet:{ Map args -> h.frame('associationSet',args) },
    associationRemove:{ Map args -> h.frame('associationRemove',args) }]
def endpoint = { ep, report ->
    d.zwaveEvent(h.report('multichannelv4.MultiChannelCmdEncap',[sourceEndPoint:ep,payload:report]))
}
def motion = { type,event,params ->
    h.report('notificationv3.NotificationReport',[notificationType:type,event:event,eventParameter:params])
}
def lux = { type,scale,value ->
    h.report('sensormultilevelv5.SensorMultilevelReport',[sensorType:type,scale:scale,scaledSensorValue:value])
}
def level = { value -> h.report('switchmultilevelv2.SwitchMultilevelReport',[value:value]) }
def values = { name -> h.events.findAll { it.name == name } }

assert h.calls.isEmpty() && h.events.isEmpty()
assert h.jobs.steinelStartupRefresh in 420..479
assert h.preferences.find { it.name == 'startupRefreshEnabled' }.defaultValue == true
h.jobs.clear()
d.steinelStartupRefresh()
assert h.hubCommands.size() == 1 && h.hubCommands[0].commands.size() == 3
assert h.calls*.name == ['levelGet','sensorGet','notificationGet'] && h.calls[2].args == [notificationType:7,event:8]
assert !h.events.any { it.name in ['switch','level','motion'] }
d.diagnosticRefreshTimeout()
h.calls.clear(); h.hubCommands.clear(); h.events.clear()
h.settings.startupRefreshEnabled = false
d.initialize()
assert !h.jobs.containsKey('steinelStartupRefresh') && h.hubCommands.isEmpty() && h.calls.isEmpty()
h.settings.remove('startupRefreshEnabled')
h.events.clear()
assert h.definitions.singleThreaded == [true]
assert h.capabilities.containsAll(['Switch','SwitchLevel','ChangeLevel','MotionSensor','IlluminanceMeasurement','Refresh'])
assert h.commands.contains('Diag Parameter: Read All')
assert h.commands.contains('Diag Illuminance: Get With Scale')
assert !h.commands.contains('Parameters: Read All')
assert d."Diag Illuminance: Get With Scale"() == 'secure sensorGet'
assert h.calls.last() == [name:'sensorGet',args:[sensorType:3],json:[0x31,'get',[3],0x05]]
h.calls.clear()
assert d.refresh().size() == 3
assert h.calls*.name == ['levelGet','sensorGet','notificationGet']
assert h.calls[1] == [name:'sensorGet',args:[sensorType:3],json:[0x31,'get',[3],0x05]]
assert h.calls[2].args == [notificationType:7,event:8]
assert !d.refresh()
d.zwaveEvent(level(99))
d.zwaveEvent(lux(3,1,2))
d.zwaveEvent(motion(7,8,[]))
assert values('refreshStatus').last().value.startsWith('Complete')
assert values('motion').last().value == 'active'
d.zwaveEvent(motion(7,0,[(short)8]))
assert values('motion').last().value == 'inactive'
endpoint(2,motion(7,8,[]))
endpoint(2,motion(7,0,[(short)8]))
assert values('motion').last().value == 'inactive'
h.parsed.motion = h.report('securityv1.SecurityMessageEncapsulation',[payload:
    h.report('multichannelv4.MultiChannelCmdEncap',[sourceEndPoint:2,payload:motion(7,8,[])])])
d.parse('motion')
assert values('motion').last().value == 'active'
d.zwaveEvent(motion(7,0,[(short)8]))
def supervised = h.report('supervisionv1.SupervisionGet',[sessionID:1,payload:
    h.report('multichannelv4.MultiChannelCmdEncap',[sourceEndPoint:2,payload:motion(7,8,[])])])
d.zwaveEvent(supervised)
assert h.calls.findAll { it.name == 'supervisionReport' }.last().args.status == 255
supervised.payload.sourceEndPoint = 1
d.zwaveEvent(supervised)
assert h.calls.findAll { it.name == 'supervisionReport' }.last().args.status == 0
int n = values('motion').size()
[motion(7,0,[]),motion(7,0,[(short)3]),motion(7,7,[]),motion(1,8,[])].each { d.zwaveEvent(it) }
endpoint(1,motion(7,8,[]))
assert values('motion').size() == n
d.zwaveEvent(motion(9,3,[]))
assert values('deviceSystemStatus').last().value == 'hardware failure reported'
endpoint(2,motion(9,4,[]))
assert values('deviceSystemStatus').size() == 1
assert values('motion').size() == n
endpoint(3,lux(3,1,12))
assert values('illuminance').last().value == 12
n = values('illuminance').size()
endpoint(2,lux(3,1,99))
endpoint(3,lux(3,0,99))
endpoint(3,lux(3,1,-1))
assert values('illuminance').size() == n
endpoint(1,level(10))
assert values('level').last().value == 10
n = values('level').size()
endpoint(2,level(20))
d.zwaveEvent(level(255))
assert values('level').size() == n
assert values('switch').last().value == 'on'
d.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"commandClass":49,"endpoint":0,"metadata":{"ccSpecific":{"sensorType":3,"scale":1}},"newValue":14}]}')
assert values('illuminance').last().value == 14
d.parse('{"cc":113,"cmd":5,"ep":2,"values":[{"commandClass":113,"endpoint":2,"property":"Home Security","propertyKey":"Motion sensor status","newValue":8}]}')
assert values('motion').last().value == 'active'
d.parse('{"cc":113,"cmd":5,"ep":2,"values":[{"commandClass":113,"endpoint":2,"property":"Home Security","propertyKey":"Motion sensor status","newValue":0}]}')
assert values('motion').last().value == 'inactive'
d.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":75,"args":[{"notificationType":7,"notificationEvent":8}]},"response":{"notificationEvent":8}}]}')
assert values('motion').last().value == 'active'
d.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":75,"args":[{"notificationType":7,"notificationEvent":8}]},"response":{"notificationEvent":0,"eventParameters":8}}]}')
assert values('motion').last().value == 'inactive'
n = values('motion').size()
d.parse('{"cc":113,"cmd":5,"ep":1,"values":[{"commandClass":113,"endpoint":1,"property":"Home Security","propertyKey":"Motion sensor status","newValue":8}]}')
d.parse('{"cc":113,"cmd":5,"ep":2,"values":[{"commandClass":113,"endpoint":0,"property":"Home Security","propertyKey":"Motion sensor status","newValue":8}]}')
assert values('motion').size() == n
d.parse('{"cc":49,"cmd":5,"ep":3,"values":[{"commandClass":49,"endpoint":3,"metadata":{"ccSpecific":{"sensorType":3,"scale":1}},"newValue":18}]}')
assert values('illuminance').last().value == 18
d.parse('{"cc":38,"cmd":3,"ep":1,"values":[{"commandClass":38,"endpoint":1,"property":"currentValue","newValue":33}]}')
assert values('level').last().value == 33
def issueCount = values('diagnosticLastIssue').size()
d.parse('{"cc":38,"cmd":3,"ep":0,"values":[{"commandClass":38,"endpoint":0,"property":"targetValue","newValue":99},{"commandClass":38,"endpoint":0,"property":"duration","newValue":{"value":5,"unit":"seconds"}}]}')
assert values('diagnosticLastIssue').size() == issueCount
assert values('switch').last().value == 'on' && values('level').last().value == 100
assert h.jobs.steinelConfirmLevel == 8
h.jobs.clear()
// Captured fade-off report: current 99, target 0, duration 3 s; the lamp sends no final report.
d.parse('{"cc":38,"cmd":3,"ep":0,"values":[{"commandClass":38,"endpoint":0,"property":"currentValue","newValue":99},{"commandClass":38,"endpoint":0,"property":"targetValue","newValue":0},{"commandClass":38,"endpoint":0,"property":"duration","newValue":{"value":3,"unit":"seconds"}}]}')
assert values('switch').last().value == 'off' && values('level').last().value == 0
assert h.jobs.steinelConfirmLevel == 6
h.hubCommands.clear()
d.steinelConfirmLevel()
assert h.hubCommands.size() == 1 && h.hubCommands[0].command.contains('levelGet')
// Captured fade-on report: current 1, target 99, duration 1 s.
d.parse('{"cc":38,"cmd":3,"ep":0,"values":[{"commandClass":38,"endpoint":0,"property":"currentValue","newValue":1},{"commandClass":38,"endpoint":0,"property":"targetValue","newValue":99},{"commandClass":38,"endpoint":0,"property":"duration","newValue":{"value":1,"unit":"seconds"}}]}')
assert values('switch').last().value == 'on' && values('level').last().value == 100
h.jobs.clear()
d.parse('{"cc":38,"cmd":3,"ep":0,"values":[{"commandClass":38,"endpoint":0,"property":"currentValue","newValue":0},{"commandClass":38,"endpoint":0,"property":"targetValue","newValue":0},{"commandClass":38,"endpoint":0,"property":"duration","newValue":0}]}')
assert values('switch').last().value == 'off' && !h.jobs.containsKey('steinelConfirmLevel')
issueCount = values('diagnosticLastIssue').size()
d.parse('{"cc":38,"cmd":3,"ep":2,"values":[{"commandClass":38,"endpoint":2,"property":"targetValue","newValue":99}]}')
assert values('diagnosticLastIssue').size() == issueCount + 1
d."Diag Logging: Start"()
d.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":75,"args":[3]},"response":{"value":2,"scale":{"key":1}}}]}')
assert values('illuminance').last().value == 2
assert h.debug.last() == 'Illuminance Get with reported scale: value=2, scale=1 (1=lx).'
d.parse('{"cc":49,"cmd":5,"ep":3,"values":[{"request":{"methodName":"get","nodeId":75,"args":[3]},"response":{"value":3,"scale":{"key":1}}}]}')
assert values('illuminance').last().value == 3
assert h.debug.last() == 'Illuminance Get with reported scale: value=3, scale=1 (1=lx).'
n = values('illuminance').size()
d.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":75,"args":[3]},"response":2}]}')
d.parse('{"cc":49,"cmd":5,"ep":3,"values":[{"request":{"methodName":"get","nodeId":75,"args":[3]},"response":{"value":2,"scale":{"key":0}}}]}')
assert values('illuminance').size() == n
d.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":75,"args":[3,1]},"response":2}]}')
assert h.debug.last().contains('argument=sensor-type-3-scale-1, response fields=not-map, response type=number')
def motionCount = values('motion').size()
issueCount = values('diagnosticLastIssue').size()
['alarmType','alarmLevel'].each { property ->
    d.parse("""{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"${property}","newValue":0}]}""")
    assert h.debug.last() == "Observed legacy Notification ${property} on endpoint 0; meaning unknown."
}
assert values('motion').size() == motionCount
assert values('diagnosticLastIssue').size() == issueCount
def legacy = new groovy.json.JsonSlurper().parseText(values('legacyAlarmObservations').last().value)
assert legacy['0'].alarmType.value == 0 && legacy['0'].alarmLevel.value == 0
d.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"alarmType","newValue":3},{"commandClass":113,"endpoint":0,"property":"Home Security","propertyKey":"Motion sensor status","newValue":8}]}')
legacy = new groovy.json.JsonSlurper().parseText(values('legacyAlarmObservations').last().value)
assert legacy['0'].alarmType.value == 3 && values('motion').last().value == 'active'
assert values('diagnosticLastIssue').last().value.contains('Nonzero legacy Notification')
d.zwaveEvent(h.report('notificationv3.NotificationReport',[notificationType:7,event:8,eventParameter:[],
    v1AlarmType:4,v1AlarmLevel:5]))
legacy = new groovy.json.JsonSlurper().parseText(values('legacyAlarmObservations').last().value)
assert legacy['0'].alarmType.value == 4 && legacy['0'].alarmLevel.value == 5
assert values('motion').last().value == 'active'
motionCount = values('motion').size()
endpoint(1,h.report('notificationv3.NotificationReport',[notificationType:7,event:8,eventParameter:[],
    v1AlarmType:6,v1AlarmLevel:7]))
legacy = new groovy.json.JsonSlurper().parseText(values('legacyAlarmObservations').last().value)
assert legacy['1'].alarmType.value == 6 && legacy['1'].alarmLevel.value == 7
assert values('motion').size() == motionCount
issueCount = values('diagnosticLastIssue').size()
d.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"alarmType","newValue":"private-value"}]}')
assert values('diagnosticLastIssue').size() == issueCount + 1
assert !h.debug.last().contains('private-value')
d.parse('{"cc":38,"cmd":3,"ep":0,"values":[{"commandClass":38,"endpoint":0,"property":"private-secret","newValue":"private-value"}]}')
assert h.debug.last().contains('property=other')
assert !h.debug.last().contains('private')
d.parse('{"cc":49,"cmd":5,"ep":3,"values":[{"request":{"methodName":"get","nodeId":75,"args":[3]},"response":{"value":2}}]}')
assert h.debug.last().contains('cc=49, cmd=5, ep=3, argument=sensor-type-3, response fields=value')
d."Diag Logging: Stop"()
assert d.refresh().size() == 3
d.parse('{"cc":38,"cmd":3,"ep":1,"values":[{"commandClass":38,"endpoint":1,"property":"targetValue","newValue":0},{"commandClass":38,"endpoint":1,"property":"duration","newValue":0}]}')
assert values('refreshStatus').last().value.startsWith('Partial: received switch')
d.parse('{"cc":38,"cmd":3,"ep":0,"values":[{"commandClass":38,"endpoint":0,"property":"currentValue","newValue":0}]}')
d.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":75,"args":[3]},"response":{"value":2,"scale":{"key":1}}}]}')
d.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Home Security","propertyKey":"Motion sensor status","newValue":8}]}')
assert values('refreshStatus').last().value.startsWith('Complete: received switch, illuminance, motion')
h.calls.clear()
assert d.setLevel(100).size() == 2
assert h.calls[0].args.value == 99
assert !d.setLevel(101) && !d.setLevel(1.5)
assert d.startLevelChange('down').contains('levelStart')
assert h.calls.find { it.name == 'levelStart' }.args.upDown == 1
assert !d.startLevelChange('invalid')
assert d.stopLevelChange().size() == 2
h.calls.clear()
assert d."Diag Parameter: Read All"().size() == 14
assert h.calls.collect { it.args.parameterNumber } == [1,2,3,4,6,8,9,10,11,12,13,14,15,16]
d.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:180]))
assert values('parameter1').last().value == 180
d.parametersReadTimeout()
assert values('parametersReadStatus').last().value.contains('no report for parameters')
h.calls.clear()
assert !d."Diag Parameter: Get"(5) && !d."Diag Parameter: Get"(1.5)
assert h.calls.isEmpty()
assert d."Diag Parameter: Get"(1) == 'secure parameterGet'
assert h.calls.last().args == [parameterNumber:1]
assert !d."Diag Parameter: Set"(1,2,60)
d.parse('{"cc":112,"cmd":6,"ep":0,"values":[{"request":{"methodName":"get","nodeId":75,"args":[1]},"response":180}]}')
assert values('parametersReadStatus').last().value.startsWith('Complete')
assert !h.jobs.parametersReadTimeout
h.calls.clear()
assert !d."Diag Parameter: Set"(1,1,60)
assert !d."Diag Parameter: Set"(1,2,901)
assert !d."Diag Parameter: Set"(5,1,1)
assert h.calls.isEmpty()
assert d."Diag Parameter: Set"(1,2,60) == ['secure parameterSet','secure parameterGet']
assert h.calls[0].args == [parameterNumber:1,size:2,scaledConfigurationValue:60]
assert !d."Diag Parameter: Get"(1) && !d."Diag Parameter: Read All"()
d.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:61]))
assert values('parameterWriteStatus').last().value.contains('not confirmed')
assert !h.jobs.parameterWriteTimeout
assert d."Diag Parameter: Set"(3,1,-1)
d.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:3,scaledConfigurationValue:255]))
assert values('parameterWriteStatus').last().value.contains('confirmed')
assert d."Diag Parameter: Set"(1,2,60)
d.parameterWriteTimeout()
assert values('parameterWriteStatus').last().value.contains('unknown')
h.calls.clear()
assert d."Diag Association: Count"() == 'secure associationCount'
assert d."Diag Association: Read"().size() == 4
assert h.calls.findAll { it.name == 'associationGet' }*.args*.groupingIdentifier == [1,2,3,4]
assert !d."Diag Association: Add"(5,2) && !d."Diag Association: Remove"(1,1)
assert !d."Diag Association: Add"(1,1.5)
assert d."Diag Association: Add"(2,26) == 'secure associationSet'
assert h.calls.last().json == [0x85,'addNodeIds',[2,26]]
assert d."Diag Association: Remove"(2,26) == 'secure associationRemove'
assert h.calls.last().json == [0x85,'removeNodeIds',[[groupId:2,nodeIds:[26]]]]
d.parse('{"cc":133,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getGroupCount","nodeId":75,"args":[]},"response":4}]}')
assert values('associationGroupCount').last().value == '4'
d.parse('{"cc":133,"cmd":3,"ep":0,"values":[{"request":{"methodName":"getGroup","args":[2]},"response":{"maxNodes":16,"nodeIds":[]}}]}')
assert new groovy.json.JsonSlurper().parseText(values('associationReport').last().value) ==
    [requestedGroup:2,maxNodes:16,nodeIds:[]]
def reportsBefore = values('associationReport').size()
d.parse('{"cc":133,"cmd":3,"ep":0,"values":[{"request":{"methodName":"getGroup","args":[2]},"response":{"maxNodes":1,"nodeIds":[2,2]}}]}')
d.parse('{"cc":133,"cmd":3,"ep":0,"values":[{"request":{"methodName":"getGroup","args":[2]},"response":{"groupId":3,"maxNodes":5,"nodeIds":[4]}}]}')
assert values('associationReport').size() == reportsBefore
d.parse('{"cc":133,"cmd":3,"ep":0,"values":[{"request":{"methodName":"getGroup","args":[2]},"response":{"groupId":2,"maxNodes":5,"nodeIds":[4]}}]}')
assert new groovy.json.JsonSlurper().parseText(values('associationReport').last().value).nodeIds == [4]
ids.MSR = '0271-0001-1A73'
h.calls.clear()
n = values('motion').size()
assert !d.refresh() && !d.on() && !d.startLevelChange('up') && !d."Diag Parameter: Read All"()
assert !d."Diag Parameter: Get"(1) && !d."Diag Parameter: Set"(1,2,60)
assert !d."Diag Illuminance: Get With Scale"()
assert !d."Diag Association: Read"() && !d."Diag Association: Add"(2,26)
d.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Home Security","propertyKey":"Motion sensor status","newValue":8}]}')
assert values('motion').size() == n
assert h.calls.isEmpty()
ids.MSR = '0271-0001-1A75'
ids.remove('MSR')
ids.putAll([manufacturer:'625',deviceType:'1',deviceId:'6773'])
assert d.matchingSensorDevice()
ids.MSR = '0271-0001-1A75'
new GroovyShell(new Binding(driver:d)).evaluate(
    Path.of('tests/drivers/common/zwave_version_diagnostics_test.groovy').toUri())
// oa@queryscheduler: a due poll sends one level Get; the driver has no own polling chain.
assert h.commands.contains('schedulerPoll')
assert h.preferences.find { it.name == 'pollingIntervalSeconds' }.defaultValue == 300
assert h.preferences.find { it.name == 'pollingEnabled' }.defaultValue == true
long clock = 1795200000000L
d.metaClass.now = { -> clock }
h.state.remove('diagnosticRequests'); h.state.remove('diagnosticHealth'); h.state.remove('steinelPollDue')
h.calls.clear(); h.hubCommands.clear(); h.events.clear(); h.jobs.clear()
def polls = { values('refreshStatus')*.value }
def pollEvent = { values('refreshStatus').last() }
assert h.commands.contains('schedulerPollTracked')
d.schedulerPollTracked(90, 'first')
assert h.hubCommands.size() == 1 && h.calls*.name == ['levelGet'] && h.jobs.diagnosticRefreshTimeout == 35
assert polls().last().startsWith('Requested: switch') && h.state.steinelPollDue == clock + 300000L
assert pollEvent().data == [schedulerPollId:'first', timeoutSeconds:35] && pollEvent().isStateChange
def firstTimeout = h.jobData.diagnosticRefreshTimeout
assert firstTimeout == [pollId:'first']
assert !h.jobs.keySet().any { it.toLowerCase().contains('poll') }
d.zwaveEvent(level(0))
assert polls().last().startsWith('Complete') && values('switch').last().value == 'off'
assert pollEvent().data == [schedulerPollId:'first']
clock += 100000
d.schedulerPollTracked(90, 'skip')
assert h.hubCommands.size() == 1 && polls().last() == 'Skipped: no lamp level or illuminance read due; nothing requested.'
assert pollEvent().data == [schedulerPollId:'skip'] && pollEvent().isStateChange
// A shortened period applies immediately.
h.settings.pollingIntervalSeconds = 60
d.schedulerPoll(90)
assert h.state.steinelPollDue == clock + 60000L && h.hubCommands.size() == 1
clock += 60000
d.schedulerPollTracked(90, 'second')
assert h.hubCommands.size() == 2 && h.state.steinelPollDue == clock + 60000L
d.diagnosticRefreshTimeout(firstTimeout)
d.diagnosticRefreshTimeout()
assert h.state.diagnosticRequests.refresh.pollId == 'second' && polls().last().startsWith('Requested:')
// A pending read is not overlapped and keeps its due time.
clock += 60000
d.schedulerPollTracked(90, 'pending')
assert h.hubCommands.size() == 2 && polls().last() == 'Skipped: previous Refresh still pending; nothing requested.'
assert pollEvent().data == [schedulerPollId:'pending']
assert h.state.steinelPollDue == clock
d.diagnosticRefreshTimeout(h.jobData.diagnosticRefreshTimeout)
assert polls().last().startsWith('Timed out:') && pollEvent().data == [schedulerPollId:'second']
// Repeated timeouts mark the lamp offline; later polls report Blocked once per period.
h.state.remove('diagnosticRequests')
h.state.diagnosticHealth = [status:'offline',timeouts:5,since:'2026-12-09T16:40:00Z']
d.schedulerPollTracked(90, 'blocked')
assert h.hubCommands.size() == 2 && polls().last().startsWith('Blocked:') && h.state.steinelPollDue == clock + 60000L
assert pollEvent().data == [schedulerPollId:'blocked']
d.schedulerPoll(90)
assert polls().last().startsWith('Skipped: no lamp level or illuminance read due')
h.state.remove('diagnosticHealth')
[29, 1.5, '270', 86401].each { invalid ->
    d.schedulerPoll(invalid)
    assert polls().last() == 'Skipped: invalid scheduler lease; nothing requested.'
}
h.settings.pollingIntervalSeconds = 20
d.schedulerPoll(90)
assert polls().last().startsWith('Skipped: driver polling disabled')
h.settings.remove('pollingIntervalSeconds')
h.settings.pollingEnabled = false
d.schedulerPoll(90)
assert polls().last().startsWith('Skipped: driver polling disabled') && h.hubCommands.size() == 2
h.settings.remove('pollingEnabled')
ids.MSR = '0271-0001-1A73'
clock += 600000
d.schedulerPoll(90)
assert polls().last().startsWith('Skipped: driver polling disabled') && h.hubCommands.size() == 2
ids.MSR = '0271-0001-1A75'
// Self-report silence: only own illuminance/motion reports count; silence adds illuminance reads.
assert h.preferences.find { it.name == 'selfReportTimeoutMinutes' }.defaultValue == 30
assert h.preferences.find { it.name == 'illuminanceFallbackSeconds' }.defaultValue == 600
def ownLux = { v -> d.parse("""{"cc":49,"cmd":5,"ep":3,"values":[{"commandClass":49,"endpoint":3,"metadata":{"ccSpecific":{"sensorType":3,"scale":1}},"newValue":${v}}]}""") }
def luxGets = { h.calls.findAll { it.name == 'sensorGet' }.size() }
h.state.remove('diagnosticRequests'); h.state.remove('steinelSensorGetAt'); h.state.remove('steinelSelfReportSilent')
h.state.remove('steinelSelfReportAt'); h.state.remove('steinelLastSchedulerPollAt')
int sent = h.hubCommands.size(); int gets = luxGets()
d.updated()
assert h.jobs.steinelSelfReportCheck == 1800 && h.hubCommands.size() == sent && luxGets() == gets
clock += 1800000L
d.steinelSelfReportCheck()
assert values('selfReportStatus').last().value.contains('Last scheduler invocation: none observed.')
assert h.hubCommands.size() == sent && luxGets() == gets
h.state.steinelPollDue = clock + 3600000L
clock += 1000
ownLux(40)
assert h.state.steinelSelfReportAt == clock && values('selfReportStatus').last().value.startsWith('OK: own illuminance')
assert values('lastSelfReportAt').size() > 0
def okCount = values('selfReportStatus').size()
// A refresh response within 40 s of the driver's own Get is not a self-report.
d.refresh()
clock += 5000
d.parse('{"cc":49,"cmd":5,"ep":3,"values":[{"request":{"methodName":"get","nodeId":75,"args":[3]},"response":{"value":38,"scale":{"key":1}}}]}')
d.parse('{"cc":113,"cmd":5,"ep":2,"values":[{"commandClass":113,"endpoint":2,"property":"Home Security","propertyKey":"Motion sensor status","newValue":8}]}')
assert h.state.steinelSelfReportAt == clock - 5000 && values('selfReportStatus').size() == okCount
h.state.remove('diagnosticRequests')
// Healthy: under 30 min without own reports nothing extra is sent.
clock = h.state.steinelSelfReportAt + 1799999L
sent = h.hubCommands.size(); gets = luxGets()
d.schedulerPollTracked(90, 'healthy')
assert h.hubCommands.size() == sent && luxGets() == gets && polls().last().startsWith('Skipped: no lamp level or illuminance')
String lastSchedulerPollAt = h.state.steinelLastSchedulerPollAt
// The local timer warns at 30 min even with polling disabled; only the app may send a fallback Get.
h.settings.pollingEnabled = false
d.steinelSelfReportCheck()
assert h.jobs.steinelSelfReportCheck == 1 && values('selfReportStatus').size() == okCount
clock++
d.steinelSelfReportCheck()
assert h.hubCommands.size() == sent && luxGets() == gets
assert values('selfReportStatus').last().value.startsWith('Silent:') && h.state.steinelSelfReportSilent == true
assert values('selfReportStatus').last().value.contains("Last scheduler invocation: ${lastSchedulerPollAt}.")
assert h.events.find { it.name == 'diagnosticLastIssue' && it.value.startsWith('selfReportSilent:') }
int silentEvents = values('selfReportStatus').size()
d.schedulerPollTracked(90, 'disabled')
assert h.hubCommands.size() == sent && polls().last().startsWith('Skipped: driver polling disabled')
h.settings.remove('pollingEnabled')
d.schedulerPollTracked(90, 'silent')
assert h.hubCommands.size() == sent + 1 && luxGets() == gets + 1 && !(h.calls.last().name == 'levelGet')
assert h.calls.last().json == [0x31,'get',[3],0x05]
assert polls().last() .startsWith('Requested: illuminance') && pollEvent().data.schedulerPollId == 'silent'
// The response completes the request and does not end the silence.
d.parse('{"cc":49,"cmd":5,"ep":3,"values":[{"request":{"methodName":"get","nodeId":75,"args":[3]},"response":{"value":2,"scale":{"key":1}}}]}')
assert polls().last().startsWith('Complete') && h.state.steinelSelfReportSilent == true
clock += 60000
d.schedulerPollTracked(90, 'wait')
assert h.hubCommands.size() == sent + 1 && values('selfReportStatus').size() == silentEvents
// Level and illuminance due together go out as one delayed multi-command action.
clock += 600000
h.state.steinelPollDue = clock
d.schedulerPollTracked(90, 'both')
assert h.hubCommands.size() == sent + 2 && h.hubCommands.last().class.name == 'hubitat.device.HubMultiAction'
assert polls().last().startsWith('Requested: switch, illuminance')
d.zwaveEvent(level(0))
d.parse('{"cc":49,"cmd":5,"ep":3,"values":[{"request":{"methodName":"get","nodeId":75,"args":[3]},"response":{"value":1,"scale":{"key":1}}}]}')
assert polls().last().startsWith('Complete')
// A later own motion report restores OK and stops fallback reads.
clock += 120000
d.parse('{"cc":113,"cmd":5,"ep":2,"values":[{"commandClass":113,"endpoint":2,"property":"Home Security","propertyKey":"Motion sensor status","newValue":8}]}')
assert values('selfReportStatus').last().value.startsWith('OK: own motion') && h.state.steinelSelfReportSilent == false
assert h.jobs.steinelSelfReportCheck == 1800
clock += 600000
gets = luxGets()
h.state.steinelPollDue = clock + 300000L
d.schedulerPoll(90)
assert luxGets() == gets && polls().last().startsWith('Skipped: no lamp level or illuminance')
println 'Steinel L 810 self-report watch: own reports, Get responses, silence, fallback illuminance and recovery passed.'
println 'Steinel L 810 scheduler poll: due level read, skips, period change, pending, blocked and invalid cases passed.'
println 'Steinel L 810 endpoint, motion, illuminance, dimmer, diagnostics and identity tests passed.'
