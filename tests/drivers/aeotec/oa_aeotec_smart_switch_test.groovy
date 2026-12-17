// Run with: groovy tests/drivers/aeotec/oa_aeotec_smart_switch_test.groovy
def loader = new GroovyClassLoader()
[
    '''package hubitat.device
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
    package hubitat.zwave.commands.supervisionv1
    class SupervisionGet {
        Object payload
        Object sessionID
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
    ''',
    '''
    package hubitat.device
    enum Protocol { ZWAVE }
    class HubAction {
        String command
        Protocol protocol
        HubAction(String command, Protocol protocol) {
            this.command = command
            this.protocol = protocol
        }
    }
    '''
].each { loader.parseClass(it) }

def events = []
def logs = []
def delays = []
def hubCommands = []
def binding = new Binding(settings: [:], state: [:], log: [
    info: { value -> logs << [level: 'info', text: value.toString()] },
    debug: { value -> logs << [level: 'debug', text: value.toString()] },
    warn: { value -> logs << [level: 'warn', text: value.toString()] }
])
def driverFile = new File('drivers/aeotec/oa_aeotec_smart_switch.groovy')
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
driver.metaClass.metadata = { Closure body -> body() }
driver.metaClass.definition = { Map args, Closure body -> definition = args; body() }
driver.metaClass.capability = { String capability -> capabilities << capability }
driver.metaClass.attribute = { String name, String type -> }
driver.metaClass.command = { Object... args -> driverCommands << args.toList() }
driver.metaClass.preferences = { Closure body -> body() }
driver.metaClass.input = { Map args -> preferences << args }
driver.metaClass.sendEvent = { Map event -> if (!(event.name in driver.diagnosticAttributeNames())) events << event }
driver.metaClass.now = { -> 1795200000000L }
driver.metaClass.runIn = { seconds, handler -> }
driver.metaClass.unschedule = { handler -> }
driver.metaClass.sendHubCommand = { command -> hubCommands << command }
driver.run()

assert definition == [name: 'oa@aeotec-smart-switch', namespace: 'oa', author: 'Local', singleThreaded: true]
assert capabilities == ['Initialize', 'Switch', 'PowerMeter', 'EnergyMeter', 'VoltageMeasurement', 'CurrentMeter', 'Refresh']
assert driverCommands*.first().containsAll(['Diag Logging: Start', 'Diag Logging: Stop', 'Diag Parameter: Read All',
    'Diag Parameter: Get', 'Diag Parameter: Set', 'Diag Association: Count', 'Diag Association: Read',
    'Diag Association: Add', 'Diag Association: Remove', 'Diag System: Get Version'])
assert preferences*.name == ['startupRefreshEnabled', 'repeaterOnly'] && preferences[0].defaultValue == true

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
    ],
    supervisionV1: [
        supervisionReport: { Map args -> makeCommand('supervisionReport', args) }
    ]
]
def parsed = [:]
zwave.parse = { String description, Map versions ->
    assert versions[0x32] == 4
    assert versions[0x6C] == 1
    assert versions[0x9F] == 1
    assert versions[0x71] == 3
    parsed[description]
}
binding.setVariable('zwave', zwave)
parsed.notification = loader.loadClass('hubitat.zwave.commands.notificationv3.NotificationReport').newInstance(
    v1AlarmType: 8, v1AlarmLevel: 9)
driver.parse('notification')
assert binding.state.legacyAlarmObservations['0'].alarmType.value == 8
assert binding.state.legacyAlarmObservations['0'].alarmLevel.value == 9
assert events.isEmpty() && hubCommands.isEmpty()
driver.metaClass.zwaveSecureEncap = { String command -> "secure ${command}" }
driver.metaClass.delayBetween = { List commands, Integer delay ->
    delays << delay
    commands
}

new GroovyShell(new Binding(driver: driver)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))

assert driver.refresh() == ['secure switchBinaryGet'] + ['secure meterGet'] * 4
assert delays.last() == 1000
assert zwaveCalls == [
    [name: 'switchBinaryGet', arguments: [:]],
    [name: 'meterGet', arguments: [properties1: (short) 80, scale2: (short) 0]],
    [name: 'meterGet', arguments: [properties1: (short) 64, scale2: (short) 0]],
    [name: 'meterGet', arguments: [properties1: (short) 96, scale2: (short) 0]],
    [name: 'meterGet', arguments: [properties1: (short) 104, scale2: (short) 0]]
]
assert binding.state.diagnosticRequests.refresh.expected == ['switch', 'power', 'energy', 'voltage', 'amperage']
binding.state.remove('diagnosticRequests')

zwaveCalls.clear()
events.clear()
assert driver.on() == ['secure switchBinarySet', 'secure switchBinaryGet']
assert zwaveCalls[0] == [name: 'switchBinarySet', arguments: [switchValue: (short) 255]]
assert events.isEmpty()
zwaveCalls.clear()
assert driver.off() == ['secure switchBinarySet', 'secure switchBinaryGet']
assert zwaveCalls[0] == [name: 'switchBinarySet', arguments: [switchValue: (short) 0]]
assert events.isEmpty()

binding.settings.repeaterOnly = true
zwaveCalls.clear()
binding.state.remove('diagnosticRequests')
assert driver.on() == null
assert driver.off() == null
assert driver.refresh() == null
assert zwaveCalls.isEmpty()
assert !binding.state.diagnosticRequests
assert logs.last().text.contains('repeater-only')
binding.settings.remove('repeaterOnly')

def reportClass = loader.loadClass('hubitat.zwave.commands.meterv4.MeterReport')
def switchReportClass = loader.loadClass('hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport')
def basicReportClass = loader.loadClass('hubitat.zwave.commands.basicv1.BasicReport')
def supervisionClass = loader.loadClass('hubitat.zwave.commands.supervisionv1.SupervisionGet')
def securityClass = loader.loadClass('hubitat.zwave.commands.securityv1.SecurityMessageEncapsulation')
def makeReport = { Class commandClass, Map values ->
    def command = commandClass.newInstance()
    values.each { key, value -> command."${key}" = value }
    command
}

parsed['switch'] = makeReport(switchReportClass, [value: 0])
driver.parse('switch')
assert events.last() == [name: 'switch', value: 'off']
parsed['switch'] = makeReport(basicReportClass, [value: 42])
driver.parse('switch')
assert events.last() == [name: 'switch', value: 'on']

events.clear()
parsed['power'] = makeReport(reportClass, [
    meterType: 1, rateType: 1, scale: 2, scale2: 0, scaledMeterValue: 42.375
])
driver.parse('power')
assert events == [[
    name: 'power', value: 42.375, unit: 'W', descriptionText: 'Power is 42.375 W'
]]
events.clear()
parsed['energy'] = makeReport(reportClass, [
    meterType: 1, rateType: 1, scale: 0, scale2: 0, scaledMeterValue: 12.345
])
driver.parse('energy')
assert events == [[
    name: 'energy', value: 12.345, unit: 'kWh', descriptionText: 'Energy is 12.345 kWh'
]]

events.clear()
parsed['voltage'] = makeReport(reportClass, [meterType: 1, rateType: 1, scale: 4, scale2: 0, scaledMeterValue: 231.862])
driver.parse('voltage')
parsed['amperage'] = makeReport(reportClass, [meterType: 1, rateType: 1, scale: 5, scale2: 0, scaledMeterValue: 0.205])
driver.parse('amperage')
assert events == [
    [name: 'voltage', value: 231.862, unit: 'V', descriptionText: 'Voltage is 231.862 V'],
    [name: 'amperage', value: 0.205, unit: 'A', descriptionText: 'Current is 0.205 A']
]

[
    [meterType: 2, rateType: 1, scale: 2, scaledMeterValue: 10],
    [meterType: 1, rateType: 1, scale: 6, scaledMeterValue: 10],
    [meterType: 1, rateType: 2, scale: 2, scaledMeterValue: 10],
    [meterType: 1, rateType: 1, scale: 1, scaledMeterValue: 10],
    [meterType: 1, rateType: 1, scale: 2, scale2: 1, scaledMeterValue: 10],
    [meterType: 1, rateType: 1, scale: 2, scaledMeterValue: null]
].each { values ->
    events.clear()
    driver.zwaveEvent(makeReport(reportClass, values))
    assert events.isEmpty()
}

def encapsulatedSwitch = makeReport(switchReportClass, [value: 255])
def supervision = makeReport(supervisionClass, [payload: encapsulatedSwitch, sessionID: 7])
events.clear()
hubCommands.clear()
driver.zwaveEvent(supervision)
assert events == [[name: 'switch', value: 'on']]
assert zwaveCalls.last() == [
    name: 'supervisionReport',
    arguments: [sessionID: 7, reserved: 0, moreStatusUpdates: false, status: 255, duration: 0]
]
assert hubCommands.size() == 1
assert hubCommands[0].command == 'secure supervisionReport'
assert hubCommands[0].protocol == loader.loadClass('hubitat.device.Protocol').ZWAVE

[
    [payload: null, expected: 2],
    [payload: loader.loadClass('hubitat.zwave.Command').newInstance(), expected: 0],
    [payload: makeReport(reportClass, [
        meterType: 1, rateType: 1, scale: 2, scaledMeterValue: Double.NaN
    ]), expected: 2],
    [payload: makeReport(switchReportClass, [value: 254]), expected: 2]
].each { test ->
    events.clear()
    hubCommands.clear()
    driver.zwaveEvent(makeReport(supervisionClass, [payload: test.payload, sessionID: 9]))
    assert events.isEmpty()
    assert zwaveCalls.last().arguments.status == test.expected
    assert hubCommands.size() == 1
}

def s0 = makeReport(securityClass, [payload: encapsulatedSwitch])
events.clear()
driver.zwaveEvent(s0)
assert events == [[name: 'switch', value: 'on']]

println 'Aeotec read-only meter and switch driver tests passed.'

def scheduled = []
def cancelled = []
def msr = '0371-0003-00af'
def interview = [:]
binding.setVariable('device', [getDataValue: { String key -> key == 'MSR' ? msr : interview[key] }])
driver.metaClass.runIn = { seconds, method -> scheduled << [seconds, method] }
driver.metaClass.unschedule = { method -> cancelled << method }
def parameters = [4, 8, 9, 10, 18, 20, 80, 81, 82, 91, 92, 93, 101, 111]
zwaveCalls.clear()
assert driver."Diag Parameter: Read All"() == parameters.collect { 'secure configurationGet' }
assert zwaveCalls == parameters.collect { [name: 'configurationGet', arguments: [parameterNumber: it]] }
assert scheduled.last() == [44, 'parametersReadTimeout']
assert driver."Diag Parameter: Read All"() == null
assert zwaveCalls.size() == parameters.size()
def configurationClass = loader.loadClass('hubitat.zwave.commands.configurationv1.ConfigurationReport')
events.clear()
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber: 4, scaledConfigurationValue: 0.5]))
assert events.isEmpty()
parameters.each { number ->
    driver.zwaveEvent(makeReport(supervisionClass, [
        sessionID: 8,
        payload: makeReport(configurationClass, [parameterNumber: number, scaledConfigurationValue: 0])
    ]))
}
assert !binding.state.parametersPending
assert binding.state.parameterValues['111'] == 0
assert cancelled.last() == 'parametersReadTimeout'
assert events.last().value == 'Complete: all requested parameters reported.'
assert driver."Diag Parameter: Read All"()
driver.parametersReadTimeout()
assert !binding.state.parametersPending
assert events.last().value.startsWith('Incomplete:')
zwaveCalls.clear()
assert !driver."Diag Parameter: Set"(8,1,1)
assert !driver."Diag Parameter: Set"(19,2,1)
assert !driver."Diag Parameter: Set"(91,2,2301)
assert !driver."Diag Parameter: Set"(101,4,16)
assert !driver."Diag Parameter: Set"(111,4,29)
assert !driver."Diag Parameter: Set"(111,2,60)
binding.settings.repeaterOnly = true
assert driver."Diag Parameter: Set"(101,4,0) == ['secure configurationSet', 'secure configurationGet']
assert zwaveCalls.first().arguments == [parameterNumber:101,size:4,scaledConfigurationValue:0]
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber:101,scaledConfigurationValue:0]))
zwaveCalls.clear()
assert driver."Diag Parameter: Set"(80,1,0) == ['secure configurationSet', 'secure configurationGet']
assert zwaveCalls.first().arguments == [parameterNumber:80,size:1,scaledConfigurationValue:0]
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber:80,scaledConfigurationValue:0]))
binding.settings.remove('repeaterOnly')
zwaveCalls.clear()
assert driver."Diag Parameter: Set"(101,4,3) == ['secure configurationSet', 'secure configurationGet']
assert zwaveCalls.first().arguments == [parameterNumber:101,size:4,scaledConfigurationValue:3]
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber:101,scaledConfigurationValue:3]))
assert events.findAll { it.name == 'parameterWriteStatus' }.last().value == 'Parameter write confirmed: 101 = 3.'
zwaveCalls.clear()
assert driver."Diag Parameter: Set"(111,4,60) == ['secure configurationSet', 'secure configurationGet']
assert zwaveCalls.first().arguments == [parameterNumber:111,size:4,scaledConfigurationValue:60]
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber:111,scaledConfigurationValue:60]))
zwaveCalls.clear()
assert driver."Diag Parameter: Set"(91,2,2300) == ['secure configurationSet', 'secure configurationGet']
assert delays.last() == 3000
assert zwaveCalls.first().arguments == [parameterNumber:91,size:2,scaledConfigurationValue:2300]
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber:91,scaledConfigurationValue:2299]))
assert events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('not confirmed')
zwaveCalls.clear()
[null, '0371-0002-0007', '0371-0003-0002'].each {
    msr = it
    assert driver."Diag Parameter: Read All"() == null
    assert driver."Diag Parameter: Set"(91,2,100) == null
}
assert zwaveCalls.isEmpty()

// Nodes without MSR fall back to Hubitat's decimal interview identifiers only when all three are valid.
msr = null
interview = [manufacturer: '881', deviceType: '3', deviceId: '175']
assert driver."Diag Parameter: Read All"() == parameters.collect { 'secure configurationGet' }
driver.parametersReadTimeout()
[[manufacturer: '881', deviceType: '3', deviceId: '24'], [manufacturer: '881', deviceType: '3'],
 [manufacturer: '0x371', deviceType: '3', deviceId: '175'], [manufacturer: '65536', deviceType: '3', deviceId: '175']].each {
    interview = it
    zwaveCalls.clear()
    assert driver."Diag Parameter: Read All"() == null
    assert driver."Diag Parameter: Set"(91,2,100) == null
    assert zwaveCalls.isEmpty()
}
interview = [:]
println 'Aeotec parameter read tests passed.'

// Startup read: only for a verified identity, read-only Refresh, never a Set; explicit Off schedules nothing.
msr = '0371-0003-00af'
binding.state.remove('diagnosticRequests')
scheduled.clear(); hubCommands.clear(); zwaveCalls.clear()
driver.productInitialize()
assert scheduled == [[420, 'powerStartupRefresh']] && hubCommands.isEmpty() && zwaveCalls.isEmpty()
driver.powerStartupRefresh()
assert hubCommands.size() == 1 && hubCommands[0].commands == ['secure switchBinaryGet'] + ['secure meterGet'] * 2
assert zwaveCalls*.name == ['switchBinaryGet'] + ['meterGet'] * 2
assert zwaveCalls*.arguments*.properties1.findAll() == [(short) 80, (short) 64]
assert binding.state.diagnosticRequests.refresh.expected == ['switch', 'power', 'energy']
assert !binding.state.containsKey('powerStartupRead')
binding.settings.repeaterOnly = true
binding.state.remove('diagnosticRequests')
hubCommands.clear(); zwaveCalls.clear()
driver.powerStartupRefresh()
assert hubCommands.isEmpty() && zwaveCalls.isEmpty()
binding.settings.remove('repeaterOnly')
binding.state.remove('diagnosticRequests')
scheduled.clear(); hubCommands.clear()
binding.settings.startupRefreshEnabled = false
driver.productInitialize()
assert scheduled.isEmpty()
binding.settings.remove('startupRefreshEnabled')
msr = '0371-0002-0007'
driver.productInitialize()
driver.powerStartupRefresh()
assert scheduled.isEmpty() && hubCommands.isEmpty()
println 'Aeotec startup state read tests passed.'
