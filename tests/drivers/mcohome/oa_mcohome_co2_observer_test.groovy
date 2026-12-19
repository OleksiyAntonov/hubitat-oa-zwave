def fixture = new GroovyShell().evaluate(new File('tests/drivers/common/zwave_device_fixture.groovy'))
def ids = [MSR:'015F-0902-5102']
def h = fixture('mcohome/oa_mcohome_co2_observer.groovy',[
    '''package hubitat.zwave.commands.notificationv3
       class NotificationReport extends hubitat.zwave.Command { Short notificationType,event,v1AlarmType,v1AlarmLevel; List<Short> eventParameter }'''
],ids)
def driver = h.driver
assert h.calls.isEmpty() && h.events.isEmpty()
assert h.commands.contains('Diag Parameter: Read All')
assert h.commands.contains('Diag Read-only: Probe undocumented values')
assert h.commands.contains('schedulerPoll') && !h.commands.contains('schedulerLease')
[[17,0,591,'carbonDioxide','ppm'],[5,0,57,'humidity','%'],[1,0,15.4,'temperature','C'],[1,1,59.7,'temperature','F']].each { type,scale,value,name,unit ->
    driver.zwaveEvent(h.report('sensormultilevelv5.SensorMultilevelReport',
        [sensorType:type,scale:scale,scaledSensorValue:value]))
    assert h.events.last() == [name:name,value:value,unit:unit]
}
int unsupportedBeforeGet = h.state.diagnosticCounters?.unsupported ?: 0
[[17,0,591,'carbonDioxide','ppm'],[5,0,45,'humidity','%'],[1,0,16.2,'temperature','C']].each {
    type,scale,value,name,unit ->
    driver.parse(groovy.json.JsonOutput.toJson([
        cc:0x31,cmd:5,ep:0,
        values:[[request:[methodName:'get',nodeId:72,args:[type,scale]],response:value]]
    ]))
    assert h.events.last() == [name:name,value:value,unit:unit]
}
assert (h.state.diagnosticCounters?.unsupported ?: 0) == unsupportedBeforeGet
driver.zwaveEvent(h.report('notificationv3.NotificationReport',[notificationType:3,event:2,eventParameter:[]]))
assert h.events.last() == [name:'co2AlarmEvent',value:2]
int before = h.events.count { it.name == 'humidity' }
driver.zwaveEvent(h.report('sensormultilevelv5.SensorMultilevelReport',[sensorType:5,scale:0,scaledSensorValue:101]))
assert h.events.count { it.name == 'humidity' } == before
[[1,0,1615],[1,1,-40],[17,0,10001],[17,0,-1]].each { type,scale,value ->
    int count = h.events.count { it.name in ['temperature','carbonDioxide'] }
    assert driver.zwaveEvent(h.report('sensormultilevelv5.SensorMultilevelReport',
        [sensorType:type,scale:scale,scaledSensorValue:value])) == false
    assert h.events.count { it.name in ['temperature','carbonDioxide'] } == count
}
assert driver.refresh().size() == 3
assert h.calls.every { it.name == 'sensorGet' }
h.calls.clear()
assert driver."Diag Parameter: Read All"().size() == 1
assert h.calls.collect { it.args.parameterNumber } == [1]
driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:1000]))
assert h.events.findAll { it.name == 'parameter1' }.last().value == 1000
assert h.events.findAll { it.name == 'parametersReadStatus' }.last().value.startsWith('Complete')
h.calls.clear()
driver."Diag Logging: Start"()
driver.parse(groovy.json.JsonOutput.toJson([
    cc:0x31,cmd:5,ep:0,
    values:[[request:[methodName:'get',nodeId:71,args:[]],response:[unexpected:'raw-response']]]
]))
assert h.debug.any { it.contains('"response":{"unexpected":"raw-response"}') }
h.calls.clear()
assert driver."Diag Read-only: Probe undocumented values"().size() == 5
assert h.calls.collect { it.name } == ['parameterGet','parameterGet','parameterGet','parameterGet','sensorSupportedGet']
assert h.calls.take(4).collect { it.args.parameterNumber } == [2,3,4,255]
assert h.calls.take(4).collect { it.json } == [
    [0x70,'get',[2],0x06],[0x70,'get',[3],0x06],
    [0x70,'get',[4],0x06],[0x70,'get',[255],0x06]
]
assert h.calls.last().json == [0x31,'getSupportedSensorTypes',[],0x02]
assert !driver."Diag Parameter: Get"(1)
assert h.calls.size() == 5
[2:17,3:5,4:2,255:0].each { number,value ->
    driver.parse(groovy.json.JsonOutput.toJson([
        cc:0x70,cmd:6,ep:0,
        values:[[request:[methodName:'get',nodeId:71,args:[number]],response:value]]
    ]))
}
driver.parse(groovy.json.JsonOutput.toJson([
    cc:0x31,cmd:2,ep:0,
    values:[[request:[methodName:'getSupportedSensorTypes',nodeId:71,args:[]],response:[1,5,17]]]
]))
assert h.infos.any { it.contains('parameter 2: raw response 17') }
assert h.infos.any { it.contains('supported Multilevel Sensor types: raw response [1,5,17]') }
assert h.infos.any { it == 'Read-only probe complete.' }
assert !h.events.any { it.name in ['parameter2','parameter3','parameter4','parameter255'] }
h.calls.clear()
driver."Diag Read-only: Probe undocumented values"()
driver.parse(groovy.json.JsonOutput.toJson([
    cc:0x70,cmd:6,ep:0,
    values:[[request:[methodName:'get',nodeId:71,args:[2]],response:17]]
]))
driver.sensorReadOnlyProbeTimeout()
assert h.infos.any { it.contains('no response for parameters 3, 4, 255 and supported Multilevel Sensor types') }
h.calls.clear()
assert !driver."Diag Parameter: Get"(2)
assert !driver."Diag Parameter: Set"(2,1,10)
assert !driver."Diag Parameter: Set"(1,1,1500)
assert !driver."Diag Parameter: Set"(1,2,0)
assert !driver."Diag Parameter: Set"(1,2,2001)
assert h.calls.isEmpty()
assert driver."Diag Parameter: Set"(1,2,2000)
assert h.calls[0].args == [parameterNumber:1,size:2,scaledConfigurationValue:2000]
driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:2000]))
assert h.events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('confirmed')
h.calls.clear()
assert driver."Diag Association: Read"().size() == 1
assert h.calls.findAll { it.name == 'associationGet' }*.args*.groupingIdentifier == [1]
assert !driver."Diag Association: Add"(3,2) && !driver."Diag Association: Remove"(3,1)
assert !driver."Diag Association: Add"(2,2) && !driver."Diag Association: Remove"(2,1)
assert !driver."Diag Association: Remove"(1,0) && !driver."Diag Association: Remove"(1,233)
assert driver."Diag Association: Remove"(1,5)
h.calls.clear()
// User-approved like Devolo: only an explicit command may remove the controller from a verified group.
assert driver."Diag Association: Remove"(1,1)
assert h.calls.find { it.name == 'associationRemove' }.args == [groupingIdentifier:1,nodeId:[1]]
driver.diagnosticRefreshTimeout()
ids.MSR = '015F-0901-5102'
h.calls.clear()
assert !driver.refresh() && h.calls.isEmpty()
assert !driver."Diag Read-only: Probe undocumented values"() && h.calls.isEmpty()
ids.MSR = '015F-0902-5102'

// Polling: separate CO2/humidity/temperature periods on a controllable clock.
assert h.preferences*.name == ['pollingEnabled','co2PollingSeconds','humidityPollingSeconds','temperaturePollingSeconds']
assert h.preferences.findAll { it.name.endsWith('PollingSeconds') }*.defaultValue == [100,260,180]
assert h.preferences.find { it.name == 'pollingEnabled' }.defaultValue == true
long t0 = 1795200000000L
long clock = t0
driver.metaClass.now = { -> clock }
def at = { long seconds -> clock = t0 + seconds * 1000L }
def reply = { List types ->
    Map values = [0x11: 640, 5: 48, 1: 15.6]
    types.each { type ->
        driver.zwaveEvent(h.report('sensormultilevelv5.SensorMultilevelReport',[sensorType:type,scale:0,scaledSensorValue:values[type]]))
    }
}
def polled = { -> List types = h.calls.collect { it.args.sensorType }; h.calls.clear(); h.hubCommands.clear(); types }
driver.diagnosticRefreshTimeout()
h.jobs.clear(); h.hubCommands.clear(); h.calls.clear()
driver.initialize()
assert h.jobs.mcohomePoll == 100 && h.hubCommands.isEmpty() && h.calls.isEmpty()
assert h.state.mcohomePollDue == [carbonDioxide: t0 + 100000L, humidity: t0 + 260000L, temperature: t0 + 180000L]
assert h.infos.last().toString() == 'MCOHome polling scheduled: CO2 every 100 s, temperature every 180 s, humidity every 260 s.'
at(100); driver.mcohomePoll()
def action = h.hubCommands[0]
assert action.getClass().name == 'hubitat.device.HubMultiAction' && action.protocol.name() == 'ZWAVE'
assert action.commands.every { it.startsWith('secure ') } && action.commands.size() == 1
assert polled() == [0x11] && h.jobs.mcohomePoll == 80 && h.jobs.diagnosticRefreshTimeout == 32
assert h.events.findAll { it.name == 'refreshStatus' }.last().value.startsWith('Requested: carbonDioxide;')
reply([0x11])
assert h.events.findAll { it.name == 'refreshStatus' }.last().value.startsWith('Complete')
// CO2 due at 200 s is inside its 25 s slack, so it joins the temperature request at 180 s.
at(180); driver.mcohomePoll()
assert polled() == [0x11,1] && h.jobs.mcohomePoll == 80
reply([0x11,1])
at(260); driver.mcohomePoll()
assert polled() == [5] && h.jobs.mcohomePoll == 40
reply([5])
// A pending Refresh keeps due times and the chain (fallback = shortest period).
at(300); driver.refresh(); polled()
driver.mcohomePoll()
assert polled().isEmpty() && h.jobs.mcohomePoll == 100 && h.state.mcohomePollDue.carbonDioxide == t0 + 300000L
reply([0x11,5,1])
driver.mcohomePoll()
assert polled() == [0x11]
reply([0x11])

// Scheduler: one command renews the lease and requests due measurements; own polling is skipped.
h.infos.clear()
at(400); driver.schedulerPollTracked(300, 'co2-poll')
assert h.state.schedulerLeaseUntil == clock + 300000L
assert h.infos*.toString().contains('Polling delegated to oa@queryscheduler for 300 s (renewable).')
assert polled() == [0x11,1]
assert h.events.findAll { it.name == 'refreshStatus' }.last().data == [schedulerPollId:'co2-poll', timeoutSeconds:32]
reply([0x11,1])
def tracked = h.events.findAll { it.name == 'refreshStatus' && it.data?.schedulerPollId == 'co2-poll' }
assert tracked*.value.collect { it.split(':')[0] } == ['Requested','Partial','Complete']
assert tracked[1].data.timeoutSeconds == 32
driver.mcohomePoll()
assert polled().isEmpty() && h.jobs.mcohomePoll == 100
// Nothing due and a pending Refresh both publish a final, always-delivered Skipped status.
driver.schedulerPoll(300)
assert polled().isEmpty()
assert h.events.last() == [name:'refreshStatus', value:'Skipped: no measurement due; nothing requested.', isStateChange:true]
at(560); driver.refresh(); polled()
driver.schedulerPoll(300)
assert polled().isEmpty() && h.events.last().value == 'Skipped: previous Refresh still pending; nothing requested.'
reply([0x11,5,1])
long lease = h.state.schedulerLeaseUntil
[29, 86401, 30.5, '60'].each {
    driver.schedulerPoll(it)
    assert h.events.last().value == 'Skipped: invalid scheduler lease; nothing requested.'
}
assert h.state.schedulerLeaseUntil == lease && polled().isEmpty()
// 100 s scheduler cycles keep the configured long-term averages (due times advance by whole periods).
driver.updated()
Map counts = [(0x11): 0, 5: 0, 1: 0]
(1..117).each { cycle ->
    at(560 + cycle * 100L)
    driver.schedulerPoll(300)
    List types = polled()
    types.each { counts[it]++ }
    reply(types)
}
assert counts == [(0x11): 117, 5: 45, 1: 65]
// Lease expiry resumes own polling with a warning.
at(560 + 117 * 100L + 300); driver.mcohomePoll()
assert h.warnings.last() == 'oa@queryscheduler lease expired; driver polling resumed.' && !h.state.schedulerLeaseUntil
assert polled() == [0x11,5,1]
reply([0x11,5,1])

// Settings: custom periods, disabled polling, invalid values and unsupported identities stop polling.
h.settings.co2PollingSeconds = 120
h.settings.temperaturePollingSeconds = 30
driver.updated()
assert h.jobs.mcohomePoll == 30
h.settings.pollingEnabled = false
driver.updated()
assert !h.jobs.containsKey('mcohomePoll')
h.jobs.mcohomePoll = 120
driver.mcohomePoll()
assert polled().isEmpty() && !h.jobs.containsKey('mcohomePoll')
driver.schedulerPoll(300)
assert polled().isEmpty() && h.events.last().value.startsWith('Skipped: driver polling disabled')
h.settings.pollingEnabled = true
['co2PollingSeconds','humidityPollingSeconds','temperaturePollingSeconds'].each { setting ->
    [0, -1, 1.5, 29, 29.9, '100', 86401].each { invalid ->
        h.settings[setting] = invalid
        int issues = h.state.diagnosticCounters?.invalid ?: 0
        driver.updated()
        assert !h.jobs.containsKey('mcohomePoll')
        assert (h.state.diagnosticCounters?.invalid ?: 0) == issues + 1
    }
    h.settings.remove(setting)
}
ids.MSR = '015F-0901-5102'
driver.updated()
assert !h.jobs.containsKey('mcohomePoll')
h.jobs.mcohomePoll = 100
driver.mcohomePoll()
assert polled().isEmpty() && !h.jobs.containsKey('mcohomePoll')
ids.MSR = '015F-0902-5102'
driver.initialize()
assert h.jobs.mcohomePoll == 100
// Hubitat rejects sends while its Z-Wave stack restarts: each poll ends as Not sent without a timeout,
// due times are kept, nothing is retried and repeated rejections never mark the node offline.
driver.metaClass.sendHubCommand = { command -> throw new IllegalStateException('Z-Wave is unavailable') }
Map dueBefore = new LinkedHashMap(h.state.mcohomePollDue)
h.state.remove('schedulerLeaseUntil')
def healthBefore = new LinkedHashMap(h.state.diagnosticHealth ?: [status:'online', timeouts:0])
long rejectedAt = clock
(1..6).each { n ->
    clock = rejectedAt + n * 100000L
    driver.mcohomePoll()
    assert h.events.findAll { it.name == 'refreshStatus' }.last().value.startsWith('Not sent: Hubitat rejected the Z-Wave command (Z-Wave is unavailable)')
    assert !h.state.diagnosticRequests?.refresh && !h.jobs.containsKey('diagnosticRefreshTimeout')
    assert h.jobs.mcohomePoll == 100
}
assert h.state.mcohomePollDue == dueBefore
assert (h.state.diagnosticHealth ?: [status:'online', timeouts:0]) == healthBefore && healthBefore.status != 'offline'
assert h.state.diagnosticCounters.notSent >= 1
clock += 100000L
driver.schedulerPollTracked(300, 'co2-rejected')
def rejected = h.events.findAll { it.name == 'refreshStatus' }.last()
assert rejected.value.startsWith('Not sent:') && rejected.data?.schedulerPollId == 'co2-rejected' && rejected.isStateChange
assert h.state.mcohomePollDue == dueBefore
h.state.remove('schedulerLeaseUntil')
driver.metaClass.sendHubCommand = { command -> h.hubCommands << command }
polled()
clock += 100000L
driver.mcohomePoll()
assert polled() == [0x11,5,1] && h.events.findAll { it.name == 'refreshStatus' }.last().value.startsWith('Requested:')
reply([0x11,5,1])
driver.metaClass.now = { -> t0 }
// The fixed fixture clock keeps all reports inside one minute: service attributes are not republished.
h.events.clear()
3.times { driver.zwaveEvent(h.report('sensormultilevelv5.SensorMultilevelReport',[sensorType:0x11,scale:0,scaledSensorValue:700 + it])) }
assert h.events.count { it.name == 'carbonDioxide' } == 3
assert !h.events.any { it.name in ['lastReportAt','lastReportType','reportReceivedAt','diagnosticCounters','lastMessageAt'] }
assert h.state.diagnosticLastReport.type == 'carbonDioxide'
new GroovyShell(new Binding(driver:driver)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
println 'MCOHome CO2 observer: captured units incl. temperature, range checks, raw alarm events, source-scoped parameter 1, group 1 only, approved controller removal, per-measurement polling, scheduler poll and exact identity tests passed.'
