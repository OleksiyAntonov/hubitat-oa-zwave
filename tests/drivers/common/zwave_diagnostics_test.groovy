// Run with: groovy tests/drivers/common/zwave_diagnostics_test.groovy
def events = []
def warnings = []
def debug = []
def jobs = [:]
long clock = 1795200000000L
def loader = new GroovyClassLoader()
loader.parseClass('''package hubitat.device
    enum Protocol { ZWAVE }
    class HubMultiAction {
        HubMultiAction(List commands, Protocol protocol) { assert false: 'Unexpected guarded write' }
    }''')
def driver = new GroovyShell(loader,new Binding(state: [:], log: [
    info: { message -> }, warn: { warnings << it.toString() }, debug: { debug << it.toString() }
])).parse(new File('drivers/common/oa_zwave_diagnostics.groovy').text.split('\n', 2)[1])
driver.metaClass.now = { -> clock }
driver.metaClass.sendEvent = { Map event -> events << event }
driver.metaClass.runIn = { seconds, handler -> jobs[handler] = seconds }
driver.metaClass.unschedule = { handler -> jobs.remove(handler) }
def lastValue = { name -> events.findAll { it.name == name }.last().value }

driver."Diag Counters: Reset Unsupported"()
assert new groovy.json.JsonSlurper().parseText(lastValue('diagnosticCounters')) == [unsupported: 0]
assert driver.diagnosticStartRequest('refresh', ['power', 'energy'], 32)
assert !driver.diagnosticStartRequest('refresh', ['power'], 32)
driver.diagnosticPublish(name: 'power', value: 0, unit: 'W')
assert lastValue('refreshStatus').startsWith('Partial:')
String firstReport = lastValue('lastReportAt')
int counterEvents = events.count { it.name == 'diagnosticCounters' }
clock += 1000
driver.diagnosticMessage()
driver.diagnosticPublish(name: 'power', value: 0, unit: 'W')
// Service attributes are limited to one event per minute for every driver; state stays exact.
assert lastValue('lastReportAt') == firstReport && events.count { it.name == 'diagnosticCounters' } == counterEvents
assert events.count { it.name == 'lastMessageAt' } == 1 && events.count { it.name == 'power' } == 2
assert driver.binding.state.diagnosticCounters.reports == 2 && driver.binding.state.diagnosticCounters.messages == 1
assert driver.binding.state.diagnosticReportTimes.power == driver.diagnosticTimestamp()
clock += 60000
driver.diagnosticPublish(name: 'power', value: 0, unit: 'W')
assert lastValue('lastReportAt') != firstReport
assert new groovy.json.JsonSlurper().parseText(lastValue('diagnosticCounters')).reports == 3
assert new groovy.json.JsonSlurper().parseText(lastValue('reportReceivedAt')).power == lastValue('lastReportAt')
driver.diagnosticRefreshTimeout()
assert lastValue('refreshStatus').contains('missing energy')
assert !driver.binding.state.diagnosticRequests.refresh
assert !jobs.diagnosticRefreshTimeout
driver.diagnosticPublish(name: 'energy', value: 1, unit: 'kWh')
assert lastValue('refreshStatus').startsWith('Timed out:')

assert driver.diagnosticStartRequest('refresh', ['power', 'energy'], 32)
assert driver.diagnosticStartRequest('switch', ['switch:on'], 32)
driver.diagnosticPublish(name: 'switch', value: 'off')
assert lastValue('switchCommandStatus').startsWith('Requested:')
driver.diagnosticPublish(name: 'switch', value: 'on')
assert lastValue('switchCommandStatus').startsWith('Complete:')
assert driver.binding.state.diagnosticRequests.refresh
driver.diagnosticPublish(name: 'power', value: 5)
driver.diagnosticPublish(name: 'energy', value: 2)
assert lastValue('refreshStatus').startsWith('Complete:')
assert !jobs.diagnosticRefreshTimeout

int before = warnings.size()
20.times { driver.diagnosticIssue('unsupported', 'Unknown CC; no payload logged.') }
assert warnings.size() == before + 1
assert driver.binding.state.diagnosticCounters.unsupported == 20
clock += 60000
driver.diagnosticIssue('unsupported', 'Unknown CC again.')
assert warnings.size() == before + 2
String acceptedAt = lastValue('lastReportAt')
driver.diagnosticMessage()
assert lastValue('lastReportAt') == acceptedAt
assert driver.binding.state.diagnosticCounters.messages == 2
// Manual reset inside the throttle interval still publishes at once.
int resetEvents = events.count { it.name == 'diagnosticCounters' }
assert clock - driver.binding.state.diagnosticServicePublishedAt.diagnosticCounters < 60000
driver."Diag Counters: Reset Unsupported"()
assert events.count { it.name == 'diagnosticCounters' } == resetEvents + 1
assert new groovy.json.JsonSlurper().parseText(lastValue('diagnosticCounters')).unsupported == 0
driver.diagnosticIssue('unsupported', 'Unknown CC within the interval.')
assert events.count { it.name == 'diagnosticCounters' } == resetEvents + 1
def previousCounters = new LinkedHashMap(driver.binding.state.diagnosticCounters)
def previousWarnings = new LinkedHashMap(driver.binding.state.diagnosticWarnings)
def previousIssue = lastValue('diagnosticLastIssue')
driver."Diag Counters: Reset Unsupported"()
assert driver.binding.state.diagnosticCounters == previousCounters + [unsupported: 0]
assert new groovy.json.JsonSlurper().parseText(lastValue('diagnosticCounters')) == previousCounters + [unsupported: 0]
assert driver.binding.state.diagnosticWarnings == previousWarnings
assert lastValue('diagnosticLastIssue') == previousIssue
driver."Diag Counters: Reset Unsupported"()
assert driver.binding.state.diagnosticCounters.unsupported == 0
int warningCount = warnings.size()
driver.diagnosticIssue('unsupported', 'Another unknown CC.')
assert driver.binding.state.diagnosticCounters.unsupported == 1
assert warnings.size() == warningCount
driver.diagnosticDebug('off by default')
assert debug.isEmpty()
driver."Diag Logging: Start"()
assert jobs.diagnosticLoggingStop == 600
driver.diagnosticDebug('bounded')
assert debug == ['bounded']
clock += 600000
driver.diagnosticDebug('expired even if the scheduled job is delayed')
assert debug == ['bounded']
driver.diagnosticLoggingStop()
assert !driver.binding.state.diagnosticDebugUntil

driver.binding.state.parametersPending = [1, 2]
driver.diagnosticParametersStarted()
driver.diagnosticParameterReport((short) 1, 720)
def snapshot = new groovy.json.JsonSlurper().parseText(lastValue('parameterSnapshot'))
assert snapshot.values == ['1': 720]
assert snapshot.observedAt['1']
driver.diagnosticParametersFinished()
driver.binding.state.parametersPending = [1, 2]
clock += 1000
driver.diagnosticParametersStarted()
assert new groovy.json.JsonSlurper().parseText(lastValue('parameterSnapshot')).values == [:]
driver.diagnosticParameterReport(2, 6)
snapshot = new groovy.json.JsonSlurper().parseText(lastValue('parameterSnapshot'))
assert snapshot.values == ['2': 6]
assert new groovy.json.JsonSlurper().parseText(lastValue('parameterObservedAt')).keySet() == ['1', '2'] as Set
def legacyMessage = { ep, property, value ->
    [cc:113,cmd:5,ep:ep,values:[[commandClass:113,endpoint:ep,property:property,newValue:value]]]
}
def json = new groovy.json.JsonSlurper()
assert driver.diagnosticLegacyAlarmJson(groovy.json.JsonOutput.toJson(legacyMessage(0,'alarmType',0)))
def legacy = json.parseText(lastValue('legacyAlarmObservations'))
assert legacy['0'].alarmType.value == 0 && legacy['0'].alarmType.observedAt
clock += 1000
assert driver.diagnosticLegacyAlarmJson(groovy.json.JsonOutput.toJson(legacyMessage(0,'alarmLevel',7)))
legacy = json.parseText(lastValue('legacyAlarmObservations'))
assert legacy['0'].alarmLevel.value == 7
assert legacy['0'].alarmType.observedAt != legacy['0'].alarmLevel.observedAt
assert warnings.last().contains('Nonzero legacy Notification alarmLevel')
assert driver.diagnosticLegacyAlarmJson(groovy.json.JsonOutput.toJson(legacyMessage(2,'alarmType',255)))
assert json.parseText(lastValue('legacyAlarmObservations'))['2'].alarmType.value == 255
int count = events.count { it.name == 'legacyAlarmObservations' }
assert driver.diagnosticLegacyAlarmJson(groovy.json.JsonOutput.toJson(legacyMessage(0,'alarmType',256)))
assert driver.diagnosticLegacyAlarmJson(groovy.json.JsonOutput.toJson(legacyMessage(0,'alarmType','1')))
assert events.count { it.name == 'legacyAlarmObservations' } == count
def mixed = legacyMessage(0,'alarmLevel',0)
mixed.values << [commandClass:113,endpoint:0,property:'Home Security',propertyKey:'Motion sensor status',newValue:8]
assert !driver.diagnosticLegacyAlarmJson(groovy.json.JsonOutput.toJson(mixed))
assert json.parseText(lastValue('legacyAlarmObservations'))['0'].alarmLevel.value == 0
def wrongEndpoint = legacyMessage(0,'alarmType',3)
wrongEndpoint.values[0].endpoint = 2
count = events.count { it.name == 'legacyAlarmObservations' }
assert driver.diagnosticLegacyAlarmJson(groovy.json.JsonOutput.toJson(wrongEndpoint))
assert events.count { it.name == 'legacyAlarmObservations' } == count
assert !driver.diagnosticLegacyAlarmJson('{"cc":113')
def response = [cc:113,cmd:5,ep:0,values:[[request:[methodName:'get',nodeId:21,args:[[notificationType:7]]],
    response:[alarmLevel:42,notificationEvent:8]]]]
assert !driver.diagnosticLegacyAlarmJson(groovy.json.JsonOutput.toJson(response))
assert json.parseText(lastValue('legacyAlarmObservations'))['0'].alarmLevel.value == 42
response.values[0].request.nodeId = 0
count = events.count { it.name == 'legacyAlarmObservations' }
assert !driver.diagnosticLegacyAlarmJson(groovy.json.JsonOutput.toJson(response))
assert events.count { it.name == 'legacyAlarmObservations' } == count

def retained = [
    diagnosticCounters: new LinkedHashMap(driver.binding.state.diagnosticCounters),
    diagnosticReportTimes: new LinkedHashMap(driver.binding.state.diagnosticReportTimes),
    diagnosticParameterSnapshot: driver.binding.state.diagnosticParameterSnapshot,
    diagnosticParameterTimes: driver.binding.state.diagnosticParameterTimes,
    legacyAlarmObservations: driver.binding.state.legacyAlarmObservations,
    parameterValues: ['2': 6], colorComponentValues: ['0': 42],
    qubinoPowerReadings: ['1': [value: 5, at: clock]], unrelatedPreference: 'keep'
]
driver.binding.state.clear()
driver.binding.state.putAll(retained)
def locks = [
    parametersPending: [1, 2], parameterWritePending: [parameter: 101],
    lightingEffectPending: [name: 'Effect'], lightingScenePending: [name: 'Hell'],
    lightingColorPending: [expected: ['0': 42]], switchWritePending: [expected: 'on'],
    colorWritePending: [expected: ['0': 42]], systemRefreshColorPending: true,
    systemRefreshSensorsPending: ['49': true], associationsReportPending: true
]
driver.binding.state.putAll(locks)
driver.binding.state.diagnosticRequests = [
    refresh: [expected: ['power'], received: []],
    version: [expected: ['version'], received: []],
    switch: [expected: ['switch:on'], received: []]
]
jobs.clear()
jobs.qubinoPowerFreshnessTimeout = 60
jobs.unrelatedJob = 10
driver.metaClass.sendHubCommand = { command -> assert false: 'Initialization must not send commands' }
driver.metaClass.zwaveSecureEncap = { command -> assert false: 'Initialization must not build device commands' }
driver.initialize()
assert driver.binding.state == retained
assert jobs == [qubinoPowerFreshnessTimeout: 60, unrelatedJob: 10]
['parametersReadStatus', 'parameterWriteStatus', 'effectStatus', 'sceneStatus',
 'colorCommandStatus', 'refreshStatus', 'versionReadStatus', 'switchCommandStatus'].each {
    assert lastValue(it).startsWith('Interrupted:')
    assert lastValue(it).contains('result unknown')
}
['parametersReadFinishedAt', 'refreshFinishedAt', 'versionFinishedAt', 'switchFinishedAt'].each {
    assert lastValue(it) == driver.diagnosticTimestamp()
}
assert warnings.findAll { it.contains('No commands retried.') }.size() == locks.size() + 3
int recoveryEvents = events.size(), recoveryWarnings = warnings.size()
driver.initialize()
assert events.size() == recoveryEvents && warnings.size() == recoveryWarnings
assert driver.binding.state == retained
assert driver.diagnosticStartRequest('refresh', ['power'], 32)
driver.diagnosticPublish(name: 'power', value: 6)
assert lastValue('refreshStatus').startsWith('Complete:')

driver.binding.state.parameterWritePending = [parameter: 111]
jobs.parameterWriteTimeout = 30
jobs.parametersReadTimeout = 31
jobs.lightingEffectTimeout = 46
jobs.lightingSceneTimeout = 75
jobs.lightingColorTimeout = 45
jobs.switchWriteTimeout = 30
jobs.colorWriteTimeout = 45
jobs.systemRefreshColorTimeout = 30
jobs.systemRefreshSensorsTimeout = 30
jobs.associationsReportCountTimeout = 30
jobs.diagnosticRefreshTimeout = 32
jobs.diagnosticVersionTimeout = 30
jobs.diagnosticSwitchTimeout = 32
driver.initialize()
assert jobs == [qubinoPowerFreshnessTimeout: 60, unrelatedJob: 10]
assert !driver.binding.state.parameterWritePending
println 'Shared passive diagnostics, freshness, snapshots, logging and request timeout tests passed.'
