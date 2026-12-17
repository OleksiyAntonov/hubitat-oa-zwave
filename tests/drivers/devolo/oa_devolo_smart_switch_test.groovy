// Run with: groovy tests/drivers/devolo/oa_devolo_smart_switch_test.groovy
def loader = new GroovyClassLoader()
[
    '''package hubitat.device
       enum Protocol { ZWAVE }
       class HubMultiAction {
           List commands; Object protocol
           HubMultiAction(List commands, Object protocol) { this.commands = commands; this.protocol = protocol }
       }''',
    'package hubitat.zwave.commands.notificationv3; class NotificationReport { Short v1AlarmType, v1AlarmLevel }',
    '''
    package hubitat.zwave.commands.configurationv1
    class ConfigurationReport {
        Short parameterNumber
        Object scaledConfigurationValue
    }
    ''',
    '''
    package hubitat.zwave.commands.securityv1
    class SecurityMessageEncapsulation {
        Object payload
        Object encapsulatedCommand(Map versions) { payload }
    }
    ''',
    '''
    package hubitat.zwave.commands.basicv1
    class BasicReport { Object value }
    ''',
    '''
    package hubitat.zwave.commands.switchbinaryv1
    class SwitchBinaryReport { Short value }
    ''',
    '''
    package hubitat.zwave.commands.meterv4
    class MeterReport {
        Short meterType
        Short rateType
        Short scale
        Short scale2
        Object scaledMeterValue
    }
    ''',
    '''
    package hubitat.zwave
    class Command {}
    '''
].each { loader.parseClass(it) }

def events = []
def logs = []
def delays = []
def clock = [value: 1795200000000L]
def binding = new Binding(settings: [:], state: [:], log: [
    info: { value -> logs << [level: 'info', text: value.toString()] },
    debug: { value -> logs << [level: 'debug', text: value.toString()] },
    warn: { value -> logs << [level: 'warn', text: value.toString()] }
])
def driverFile = new File('drivers/devolo/oa_devolo_smart_switch.groovy')
def versionLibrary = new File('drivers/common/oa_zwave_version_diagnostics.groovy').text
def diagnosticsLibrary = new File('drivers/common/oa_zwave_diagnostics.groovy').text
def powerLibrary = new File('drivers/common/oa_zwave_power_common.groovy').text
def source = driverFile.text.replace('#include oa.zwaveVersionDiagnostics', versionLibrary.split('\n', 2)[1])
    .replace('#include oa.zwaveDiagnostics', diagnosticsLibrary.split('\n', 2)[1])
    .replace('#include oa.zwavePowerCommon', powerLibrary.split('\n', 2)[1])
def driver = new GroovyShell(loader, binding).parse(source, driverFile.name)
def capabilities = []
def definition = [:]
def driverCommands = []
def preferences = []
def attributes = [:]
driver.metaClass.metadata = { Closure body -> body() }
driver.metaClass.definition = { Map args, Closure body -> definition = args; body() }
driver.metaClass.capability = { String capability -> capabilities << capability }
driver.metaClass.attribute = { String name, String type -> attributes[name] = type }
driver.metaClass.command = { Object... args -> driverCommands << args.toList() }
driver.metaClass.preferences = { Closure body -> body() }
driver.metaClass.input = { Map args -> preferences << args }
driver.metaClass.sendEvent = { Map event -> if (!(event.name in driver.diagnosticAttributeNames())) events << event }
driver.metaClass.now = { -> clock.value }
driver.metaClass.runIn = { seconds, handler -> }
driver.metaClass.unschedule = { handler -> }
driver.run()

assert definition == [name: 'oa@devolo-smart-switch', namespace: 'oa', author: 'Local', singleThreaded: true]
assert capabilities == ['Initialize', 'Switch', 'PowerMeter', 'EnergyMeter', 'VoltageMeasurement', 'CurrentMeter', 'Refresh']
assert driverCommands*.first().containsAll(['Diag Logging: Start', 'Diag Logging: Stop', 'Diag Parameter: Read All',
    'Diag Parameter: Get', 'Diag Parameter: Set', 'Diag Association: Count', 'Diag Association: Read',
    'Diag Association: Add', 'Diag Association: Remove', 'Diag System: Get Version'])
assert preferences*.name == ['startupRefreshEnabled', 'pollingEnabled', 'pollingIntervalSeconds']
assert preferences[0].defaultValue == true
driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"alarmType","newValue":4}]}')
assert binding.state.legacyAlarmObservations['0'].alarmType.value == 4
assert binding.state.diagnosticCounters.legacyAlarm == 1
assert events.isEmpty()
def nativeNotification = loader.loadClass('hubitat.zwave.commands.notificationv3.NotificationReport').newInstance(
    v1AlarmType: 8, v1AlarmLevel: 9)
driver.zwaveEvent(nativeNotification)
assert binding.state.legacyAlarmObservations['0'].alarmType.value == 8
assert binding.state.legacyAlarmObservations['0'].alarmLevel.value == 9
assert events.isEmpty()

def zwaveCalls = []
def makeCommand = { String name, Map arguments = [:] ->
    [format: { -> zwaveCalls << [name: name, arguments: arguments]; name }]
}
def zwave = [
    configurationV1: [
        configurationGet: { Map args -> makeCommand('configurationGet', args) },
        configurationSet: { Map args -> makeCommand('configurationSet', args) }
    ],
    switchBinaryV1: [
        switchBinarySet: { Map args -> makeCommand('switchBinarySet', args) },
        switchBinaryGet: { -> makeCommand('switchBinaryGet') }
    ],
    meterV4: [
        meterGet: { Map args -> makeCommand('meterGet', args) }
    ]
]
def parsed = [:]
zwave.parse = { String description, Map versions -> assert versions[0x71] == 3; parsed[description] }
binding.setVariable('zwave', zwave)
parsed.notification = nativeNotification
driver.parse('notification')
assert binding.state.legacyAlarmObservations['0'].alarmLevel.value == 9
driver.metaClass.zwaveSecureEncap = { String command -> "secure ${command}" }
driver.metaClass.delayBetween = { List commands, Integer delay ->
    delays << delay
    commands
}

new GroovyShell(new Binding(driver: driver)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))

assert driver.refresh() == ['secure switchBinaryGet', 'secure meterGet', 'secure meterGet']
assert delays.last() == 1000
assert zwaveCalls == [
    [name: 'switchBinaryGet', arguments: [:]],
    [name: 'meterGet', arguments: [properties1: (short) 80, scale2: (short) 0]],
    [name: 'meterGet', arguments: [properties1: (short) 64, scale2: (short) 0]]
]

zwaveCalls.clear()
events.clear()
assert driver.on() == ['secure switchBinarySet', 'secure switchBinaryGet']
assert delays.last() == 1000
assert zwaveCalls[0] == [name: 'switchBinarySet', arguments: [switchValue: (short) 255]]
assert events.isEmpty()
zwaveCalls.clear()
assert driver.off() == ['secure switchBinarySet', 'secure switchBinaryGet']
assert delays.last() == 1000
assert zwaveCalls[0] == [name: 'switchBinarySet', arguments: [switchValue: (short) 0]]
assert events.isEmpty()

def basicReportClass = loader.loadClass('hubitat.zwave.commands.basicv1.BasicReport')
def switchReportClass = loader.loadClass('hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport')
def meterReportClass = loader.loadClass('hubitat.zwave.commands.meterv4.MeterReport')
def securityClass = loader.loadClass('hubitat.zwave.commands.securityv1.SecurityMessageEncapsulation')
def makeReport = { Class reportClass, Map values ->
    def report = reportClass.newInstance()
    values.each { key, value -> report."${key}" = value }
    report
}

parsed['switch'] = makeReport(switchReportClass, [value: 0])
driver.parse('switch')
assert events.last() == [name: 'switch', value: 'off']
parsed['switch'] = makeReport(basicReportClass, [value: 255])
driver.parse('switch')
assert events.last() == [name: 'switch', value: 'on']
parsed['switch'] = makeReport(basicReportClass, [value: 42])
driver.parse('switch')
assert events.last() == [name: 'switch', value: 'on']
parsed['switch'] = makeReport(basicReportClass, [value: 254])
events.clear()
driver.parse('switch')
assert events.isEmpty()

events.clear()
parsed['power'] = makeReport(meterReportClass, [
    meterType: 1, rateType: 1, scale: 2, scale2: 0, scaledMeterValue: 42.375
])
driver.parse('power')
assert events == [[
    name: 'power', value: 42.375, unit: 'W', descriptionText: 'Power is 42.375 W'
]]
events.clear()
parsed['energy'] = makeReport(meterReportClass, [
    meterType: 1, rateType: 1, scale: 0, scale2: 0, scaledMeterValue: 12.345
])
driver.parse('energy')
assert events == [[
    name: 'energy', value: 12.345, unit: 'kWh', descriptionText: 'Energy is 12.345 kWh'
]]

[
    [1, 0, 'apparentEnergy', 1.25, 'kVAh'],
    [3, 0, 'pulseCount', 0, null],
    [(short) 4, 0, 'voltage', 230.2, 'V'],
    [5, null, 'amperage', 0, 'A'],
    [6, 0, 'powerFactor', 0.32, null],
    [7, 0, 'reactivePower', -0.02, 'kVar'],
    [7, 1, 'reactiveEnergy', 0.01, 'kVarh']
].each { scale, scale2, name, value, unit ->
    events.clear()
    def meter = makeReport(meterReportClass, [
        meterType: 1, rateType: 1, scale: scale, scale2: scale2, scaledMeterValue: value
    ])
    parsed['measurement'] = scale2 == 1 ? makeReport(securityClass, [payload: meter]) : meter
    driver.parse('measurement')
    assert events.size() == 1
    assert events[0].name == name
    assert events[0].value == value
    assert events[0].unit == unit
    assert events[0].containsKey('unit') == (unit != null)
    if (!(name in ['voltage', 'amperage'])) {
        assert attributes[name] == 'number'
    }
}

[
    [meterType: 2, rateType: 1, scale: 2, scaledMeterValue: 10],
    [meterType: 1, rateType: 2, scale: 2, scaledMeterValue: 10],
    [meterType: 1, rateType: 1, scale: 7, scale2: 2, scaledMeterValue: 10],
    [meterType: 1, rateType: 1, scale: 7, scale2: null, scaledMeterValue: 10],
    [meterType: 1, rateType: 1, scale: 4, scale2: 1, scaledMeterValue: 10],
    [meterType: 1, rateType: 1, scale: 2, scaledMeterValue: null],
    [meterType: 1, rateType: 1, scale: 2, scaledMeterValue: Double.NaN],
    [meterType: 1, rateType: 1, scale: 0, scaledMeterValue: Double.NEGATIVE_INFINITY]
].each { values ->
    events.clear()
    driver.zwaveEvent(makeReport(meterReportClass, values))
    assert events.isEmpty()
}

def security = makeReport(securityClass, [
    payload: makeReport(switchReportClass, [value: 255])
])
events.clear()
driver.zwaveEvent(security)
assert events == [[name: 'switch', value: 'on']]

println 'Devolo read-only meter and switch driver tests passed.'

def scheduled = []
def cancelled = []
def deviceData = [MSR: '0175-0001-0012']
binding.setVariable('device', [getDataValue: { String key -> deviceData[key] }])
driver.metaClass.runIn = { seconds, method, Map options = [:] -> scheduled << [seconds, method] }
driver.metaClass.unschedule = { method -> cancelled << method }
zwaveCalls.clear()
assert driver."Diag Parameter: Read All"() == (1..9).collect { 'secure configurationGet' }
assert zwaveCalls == (1..9).collect { [name: 'configurationGet', arguments: [parameterNumber: it]] }
assert scheduled.last() == [39, 'parametersReadTimeout']
assert binding.state.parameterValues == [:]
assert driver."Diag Parameter: Read All"() == null
assert zwaveCalls.size() == 9

def configurationClass = loader.loadClass('hubitat.zwave.commands.configurationv1.ConfigurationReport')
events.clear()
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber: 0, scaledConfigurationValue: 8]))
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber: 1, scaledConfigurationValue: null]))
assert events.isEmpty()
assert binding.state.parametersPending == (1..9).toList()
(9..1).each { number ->
    parsed['configuration'] = makeReport(securityClass, [
        payload: makeReport(configurationClass, [parameterNumber: number, scaledConfigurationValue: number == 1 ? -1 : 0])
    ])
    driver.parse('configuration')
}
assert !binding.state.parametersPending
assert binding.state.parameterValues['1'] == -1
assert binding.state.parameterValues['2'] == 0
assert new groovy.json.JsonSlurper().parseText(
    events.findAll { it.name == 'parameterValues' }.last().value
) == (1..9).collectEntries { [(it.toString()): it == 1 ? -1 : 0] }
assert cancelled.last() == 'parametersReadTimeout'
assert events.any { it.name == 'parameter1' && it.value == -1 }
assert events.last().value == 'Complete: all requested parameters reported.'
assert driver."Diag Parameter: Read All"()
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber: 1, scaledConfigurationValue: 8]))
driver.parametersReadTimeout()
assert !binding.state.parametersPending
assert events.last().value.contains('Incomplete: no report for parameters 2, 3, 4, 5, 6, 7, 8, 9')
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber: 2, scaledConfigurationValue: 6]))
assert !events.findAll { it.name == 'parametersReadStatus' }.last().value.startsWith('Complete:')
zwaveCalls.clear()
[null, '0175-0001-0013', 'invalid'].each {
    deviceData.MSR = it
    assert driver."Diag Parameter: Read All"() == null
}
assert zwaveCalls.isEmpty()

deviceData = [manufacturer: '373', deviceType: '1', deviceId: '18']
driver.metaClass.zwaveSecureEncap = { String command -> command }
assert driver."Diag Parameter: Read All"() == (1..9).collect { 'configurationGet' }
assert zwaveCalls == (1..9).collect { [name: 'configurationGet', arguments: [parameterNumber: it]] }
assert delays.last() == 1000
(1..9).each { number ->
    parsed['configuration'] = makeReport(configurationClass, [parameterNumber: number, scaledConfigurationValue: number])
    driver.parse('configuration')
}
assert binding.state.parameterValues == (1..9).collectEntries { [(it.toString()): it] }
assert events.last().value == 'Complete: all requested parameters reported.'

zwaveCalls.clear()
assert !driver."Diag Parameter: Set"(1,1,10)
assert !driver."Diag Parameter: Set"(1,2,0)
assert zwaveCalls.isEmpty()
assert driver."Diag Parameter: Set"(1,2,10) == ['configurationSet', 'configurationGet']
assert zwaveCalls.first().arguments == [parameterNumber:1,size:2,scaledConfigurationValue:10]
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber:1,scaledConfigurationValue:10]))
assert events.findAll { it.name == 'parameterWriteStatus' }.last().value == 'Parameter write confirmed: 1 = 10.'
assert driver."Diag Parameter: Get"(2) == 'configurationGet'
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber:2,scaledConfigurationValue:10]))
assert events.last().value == 'Complete: all requested parameters reported.'
zwaveCalls.clear()
deviceData.MSR = '0175-0001-0013'
assert driver."Diag Parameter: Read All"() == null
deviceData.remove('MSR')
[null, '19', '0x12', '65554'].each {
    deviceData.deviceId = it
    assert driver."Diag Parameter: Read All"() == null
}
assert zwaveCalls.isEmpty()

// Only this fingerprint may remove controller Node 1; unverified groups and invalid nodes stay refused.
deviceData = [manufacturer: '373', deviceType: '1', deviceId: '18']
def associationCalls = []
zwave.associationV1 = [
    associationRemove: { Map args -> [getJsonCMD: { Object... values -> associationCalls << [args, values.toList()]; 'associationRemove' }] },
    associationSet: { Map args -> [getJsonCMD: { Object... values -> associationCalls << [args, values.toList()]; 'associationSet' }] }
]
assert driver."Diag Association: Remove"(1, 1) == 'associationRemove'
assert associationCalls == [[[groupingIdentifier:1,nodeId:[1]], [0x85,'removeNodeIds',[[groupId:1,nodeIds:[1]]]]]]
associationCalls.clear()
assert !driver."Diag Association: Remove"(2, 1) && !driver."Diag Association: Remove"(1, 0)
deviceData.deviceId = '19'
assert !driver."Diag Association: Remove"(1, 1)
assert associationCalls.isEmpty()
println 'Devolo parameter read tests passed.'

def hubCommands = []
driver.metaClass.sendHubCommand = { command -> hubCommands << command }
deviceData = [MSR: '0175-0001-0012']
binding.device.deviceNetworkId = '6C'
driver.metaClass.zwaveSecureEncap = { String command -> "secure ${command}" }
binding.state.remove('diagnosticRequests')
binding.settings.clear()
scheduled.clear(); cancelled.clear(); zwaveCalls.clear(); events.clear()
driver.updated()
assert scheduled == [[90, 'devoloPoll']] && cancelled == ['devoloPoll']
assert zwaveCalls.isEmpty() && hubCommands.isEmpty() && events.isEmpty()
clock.value += 90000
driver.devoloPoll()
assert scheduled.findAll { it[1] == 'devoloPoll' } == [[90, 'devoloPoll'], [90, 'devoloPoll']]
assert hubCommands.size() == 1
assert hubCommands[0].commands == ['secure switchBinaryGet', 'secure meterGet', 'secure meterGet']
assert hubCommands[0].protocol.toString() == 'ZWAVE'
assert zwaveCalls == [
    [name: 'switchBinaryGet', arguments: [:]],
    [name: 'meterGet', arguments: [properties1: (short) 80, scale2: (short) 0]],
    [name: 'meterGet', arguments: [properties1: (short) 64, scale2: (short) 0]]
]
assert delays.last() == 1000
assert binding.state.diagnosticRequests.refresh.expected == ['switch', 'power', 'energy']
driver.devoloPoll()
assert hubCommands.size() == 1 && zwaveCalls.size() == 3
assert events.isEmpty()
driver.diagnosticRefreshTimeout()
assert !binding.state.diagnosticRequests.refresh
assert logs.last().text.contains('missing switch, power, energy')
clock.value += 90000
driver.devoloPoll()
assert hubCommands.size() == 2
driver.parse('power')
driver.parse('energy')
driver.zwaveEvent(makeReport(switchReportClass, [value: 255]))
assert !binding.state.diagnosticRequests.refresh
clock.value += 90000
driver.devoloPoll()
assert hubCommands.size() == 3

scheduled.clear(); cancelled.clear(); zwaveCalls.clear(); hubCommands.clear()
binding.settings.pollingIntervalSeconds = 120
driver.updated()
assert scheduled == [[120, 'devoloPoll']] && cancelled == ['devoloPoll']
assert zwaveCalls.isEmpty() && hubCommands.isEmpty()
binding.settings.pollingEnabled = false
scheduled.clear(); cancelled.clear()
driver.updated()
driver.devoloPoll()
assert scheduled.isEmpty() && cancelled.every { it == 'devoloPoll' }
assert zwaveCalls.isEmpty() && hubCommands.isEmpty()
binding.settings.pollingEnabled = true
binding.settings.pollingIntervalSeconds = 30
scheduled.clear()
driver.updated()
assert scheduled == [[30, 'devoloPoll']]
[0, -1, 1.5, 29, 29.9, '90', Integer.MAX_VALUE + 1L].each { invalid ->
    binding.settings.pollingIntervalSeconds = invalid
    scheduled.clear()
    def previousInvalid = binding.state.diagnosticCounters.invalid ?: 0
    driver.updated()
    assert scheduled.isEmpty()
    assert binding.state.diagnosticCounters.invalid == previousInvalid + 1
}
binding.settings.remove('pollingIntervalSeconds')
deviceData.MSR = '0175-0001-0013'
scheduled.clear()
driver.updated()
driver.devoloPoll()
assert scheduled.isEmpty() && logs.last().text.contains('unsupported fingerprint')
assert zwaveCalls.isEmpty() && hubCommands.isEmpty()
deviceData.MSR = '0175-0001-0012'

// Startup and polling are independent; repeated initialization replaces only their own jobs.
binding.settings.startupRefreshEnabled = false
scheduled.clear(); cancelled.clear()
driver.initialize()
assert scheduled == [[90, 'devoloPoll']]
assert zwaveCalls.isEmpty() && hubCommands.isEmpty()
scheduled.clear()
driver.initialize()
assert scheduled == [[90, 'devoloPoll']]
binding.settings.startupRefreshEnabled = true
binding.settings.pollingEnabled = false
scheduled.clear()
driver.initialize()
assert scheduled.size() == 1 && scheduled[0][1] == 'powerStartupRefresh'
assert scheduled[0][0] in 420..479
binding.settings.pollingEnabled = true
scheduled.clear()
driver.initialize()
assert scheduled.findAll { it[1] == 'devoloPoll' } == [[90, 'devoloPoll']]
assert scheduled.findAll { it[1] == 'powerStartupRefresh' }.size() == 1
assert zwaveCalls.isEmpty() && hubCommands.isEmpty()
println 'Devolo polling: defaults, secure state/power/energy Gets, request guards, preference validation and startup recovery passed.'

// oa@queryscheduler: schedulerPoll renews the lease, sends the normal Refresh and suspends own polling.
binding.state.remove('diagnosticRequests'); binding.state.remove('schedulerLeaseUntil')
scheduled.clear(); hubCommands.clear(); zwaveCalls.clear()
def statuses = []
def trackedStatuses = []
driver.metaClass.sendEvent = { Map event ->
    if (event.name == 'refreshStatus') {
        statuses << event.value
        if (event.data) trackedStatuses << event
    }
}
driver.schedulerPoll(90)
assert binding.state.schedulerLeaseUntil == clock.value + 90000L
assert hubCommands.isEmpty() && statuses.last() == 'Skipped: no device polling due; nothing requested.'
clock.value += 30000
driver.schedulerPoll(90)
assert hubCommands.isEmpty()
clock.value += 30000
driver.schedulerPoll(90)
assert hubCommands.isEmpty()
clock.value += 30000
driver.schedulerPollTracked(90, 'devolo-poll')
assert hubCommands.size() == 1 && hubCommands[0].commands == ['secure switchBinaryGet', 'secure meterGet', 'secure meterGet']
assert trackedStatuses.last().data == [schedulerPollId:'devolo-poll', timeoutSeconds:33]
assert logs.any { it.text == 'Polling delegated to oa@queryscheduler for 90 s (renewable).' }
driver.devoloPoll()
assert hubCommands.size() == 1 && scheduled.findAll { it[1] == 'devoloPoll' } == [[90, 'devoloPoll']]
// A pending Refresh is not overlapped; the app still receives a final status.
clock.value += 90000
driver.schedulerPoll(90)
assert hubCommands.size() == 1
assert statuses.last() == 'Skipped: previous Refresh still pending; nothing requested.'
[29, 1.5, '270', 86401].each { invalid ->
    driver.schedulerPoll(invalid)
    assert statuses.last() == 'Skipped: invalid scheduler lease; nothing requested.'
}
assert hubCommands.size() == 1
binding.settings.pollingEnabled = false
driver.schedulerPoll(90)
assert statuses.last().startsWith('Skipped: driver polling disabled') && hubCommands.size() == 1
binding.settings.pollingEnabled = true
// Lease expiry resumes own polling with a warning.
binding.state.remove('diagnosticRequests')
clock.value += 91000
driver.devoloPoll()
assert logs.last().text == 'oa@queryscheduler lease expired; driver polling resumed.' && !binding.state.schedulerLeaseUntil
assert hubCommands.size() == 2
println 'Devolo scheduler poll: lease, single Refresh, pending/invalid/disabled skips and lease expiry passed.'
