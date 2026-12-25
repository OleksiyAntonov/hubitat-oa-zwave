// Run with: groovy tests/drivers/fibaro/oa_fibaro_smart_plug_test.groovy
def loader = new GroovyClassLoader()
[
    '''package hubitat.device
       class HubMultiAction {
           List commands
           HubMultiAction(List commands, Object protocol) { this.commands = commands }
       }''',
    'package hubitat.device; enum Protocol { ZWAVE }',
    'package hubitat.zwave.commands.notificationv3; class NotificationReport { Short v1AlarmType, v1AlarmLevel, notificationType, event; List<Short> eventParameter }',
    '''
    package hubitat.zwave.commands.crc16encapv1
    class Crc16Encap { Short commandClass, command; List<Short> data }
    ''',
    '''
    package hubitat.zwave.commands.sensormultilevelv5
    class SensorMultilevelReport { Short sensorType, scale; Object scaledSensorValue }
    ''',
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
    package hubitat.zwave.commands.manufacturerspecificv1
    class ManufacturerSpecificReport {
        Object manufacturerId
        Object productTypeId
        Object productId
    }
    ''',
    '''
    package hubitat.zwave.commands.versionv1
    class VersionCommandClassReport {
        Object requestedCommandClass
        Object commandClassVersion
    }
    ''',
    '''
    package hubitat.zwave.commands.meterv1
    class MeterReport {
        Object meterType
        Object scale
        Object scaledMeterValue
    }
    ''',
    '''
    package hubitat.zwave.commands.meterv2
    class MeterReport {
        Object meterType
        Object rateType
        Object scale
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
def hubCommands = []
def binding = new Binding(settings: [:], state: [:], log: [
    info: { value -> logs << [level: 'info', text: value.toString()] },
    debug: { value -> logs << [level: 'debug', text: value.toString()] },
    warn: { value -> logs << [level: 'warn', text: value.toString()] }
])
def driverFile = new File('drivers/fibaro/oa_fibaro_smart_plug.groovy')
def versionLibrary = new File('drivers/common/oa_zwave_version_diagnostics.groovy').text
def diagnosticsLibrary = new File('drivers/common/oa_zwave_diagnostics.groovy').text
def powerLibrary = new File('drivers/common/oa_zwave_power_common.groovy').text
def source = driverFile.text.replace('#include oa.zwaveVersionDiagnostics', versionLibrary.split('\n', 2)[1])
    .replace('#include oa.zwaveDiagnostics', diagnosticsLibrary.split('\n', 2)[1])
    .replace('#include oa.zwavePowerCommon', powerLibrary.split('\n', 2)[1])
def driver = new GroovyShell(loader, binding).parse(source, driverFile.name)
def capabilities = []
def attributes = [:]
def definition = [:]
def driverCommands = []
def preferences = []
driver.metaClass.metadata = { Closure body -> body() }
driver.metaClass.definition = { Map args, Closure body -> definition = args; body() }
driver.metaClass.capability = { String capability -> capabilities << capability }
driver.metaClass.attribute = { String name, String type -> attributes[name] = type }
driver.metaClass.command = { Object... args -> driverCommands << args.toList() }
driver.metaClass.preferences = { Closure body -> body() }
driver.metaClass.input = { Map args -> preferences << args }
driver.metaClass.sendEvent = { Map event -> if (!(event.name in driver.diagnosticAttributeNames())) events << event }
driver.metaClass.now = { -> 1795200000000L }
driver.metaClass.runIn = { seconds, handler -> }
driver.metaClass.unschedule = { handler -> }
driver.metaClass.sendHubCommand = { action ->
    def commands = action.commands*.toString()
    assert commands.every { it in ['secure meterV1Get', 'secure meterV2Get'] }
    hubCommands << commands
}
driver.run()

assert definition == [name: 'oa@fibaro-smart-plug', namespace: 'oa', author: 'Local', singleThreaded: true]
assert capabilities == ['Initialize', 'Switch', 'PowerMeter', 'EnergyMeter', 'Refresh']
assert attributes.deviceFingerprint == 'string'
assert attributes.meterCommandClassVersion == 'number'
assert driverCommands*.first().containsAll(['Diag Logging: Start', 'Diag Logging: Stop', 'Diag Parameter: Read All',
    'Diag Parameter: Get', 'Diag Parameter: Set', 'Diag Association: Count', 'Diag Association: Read',
    'Diag Association: Add', 'Diag Association: Remove', 'Diag System: Get Version'])
assert preferences*.name == ['startupRefreshEnabled', 'confirmed1001']
assert preferences[0].defaultValue == true && preferences[1].defaultValue == false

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
    manufacturerSpecificV1: [
        manufacturerSpecificGet: { -> makeCommand('manufacturerSpecificGet') }
    ],
    versionV1: [
        versionCommandClassGet: { Map args -> makeCommand('versionCommandClassGet', args) }
    ],
    meterV1: [
        meterGet: { -> makeCommand('meterV1Get') }
    ],
    sensorMultilevelV5: [
        sensorMultilevelGet: { Map args -> makeCommand('sensorMultilevelGet', args) }
    ],
    meterV2: [
        meterGet: { Map args -> makeCommand('meterV2Get', args) }
    ]
]
def parsed = [:]
zwave.parse = { String description, Map versions ->
    int expectedMeterVersion = binding.state.meterCommandClassVersion == 2 ? 2 : 1
    assert versions[0x32] == expectedMeterVersion
    assert versions[0x72] == 1
    assert versions[0x86] == 1
    assert versions[0x71] == 3
    parsed[description]
}
binding.setVariable('zwave', zwave)
parsed.notification = loader.loadClass('hubitat.zwave.commands.notificationv3.NotificationReport').newInstance(
    v1AlarmType: 8, v1AlarmLevel: 9)
driver.parse('notification')
assert binding.state.legacyAlarmObservations['0'].alarmType.value == 8
assert binding.state.legacyAlarmObservations['0'].alarmLevel.value == 9
assert events.isEmpty()
parsed.notification = loader.loadClass('hubitat.zwave.commands.notificationv3.NotificationReport').newInstance(
    notificationType: 8, event: 6, eventParameter: [(short) 1, (short) 255])
driver.parse('notification')
assert events.size() == 1 && events[0].name == 'lastNotification'
assert events[0].value == 'type 0x08 event 0x06 parameters 0x01 0xFF'
assert logs.last().level == 'warn' && logs.last().text.contains('Native Notification type 0x08 event 0x06')
assert !events.any { it.name == 'switch' }
events.clear()
parsed.notification = loader.loadClass('hubitat.zwave.commands.notificationv3.NotificationReport').newInstance(
    notificationType: 4, event: 2)
driver.parse('notification')
assert events*.value == ['type 0x04 event 0x02 parameters none']
assert logs.last().text == 'Native Notification type 0x04 event 0x02 parameters none is not interpreted by this driver; device state unchanged.'
events.clear()
driver.metaClass.zwaveSecureEncap = { String command -> "secure ${command}" }
driver.metaClass.delayBetween = { List commands, Integer delay ->
    delays << delay
    commands
}

new GroovyShell(new Binding(driver: driver)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))

assert driver.refresh() == [
    'secure switchBinaryGet',
    'secure sensorMultilevelGet',
    'secure manufacturerSpecificGet',
    'secure versionCommandClassGet'
]
assert zwaveCalls.last() == [
    name: 'versionCommandClassGet',
    arguments: [requestedCommandClass: (short) 0x32]
]
assert delays.last() == 1000

def makeReport = { Class reportClass, Map values ->
    def report = reportClass.newInstance()
    values.each { key, value -> report."${key}" = value }
    report
}
def manufacturerReportClass = loader.loadClass(
    'hubitat.zwave.commands.manufacturerspecificv1.ManufacturerSpecificReport'
)
def versionReportClass = loader.loadClass(
    'hubitat.zwave.commands.versionv1.VersionCommandClassReport'
)
def meterV1ReportClass = loader.loadClass('hubitat.zwave.commands.meterv1.MeterReport')
def meterV2ReportClass = loader.loadClass('hubitat.zwave.commands.meterv2.MeterReport')
def switchReportClass = loader.loadClass('hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport')
def basicReportClass = loader.loadClass('hubitat.zwave.commands.basicv1.BasicReport')
def securityClass = loader.loadClass('hubitat.zwave.commands.securityv1.SecurityMessageEncapsulation')
def sensorClass = loader.loadClass('hubitat.zwave.commands.sensormultilevelv5.SensorMultilevelReport')
def crcClass = loader.loadClass('hubitat.zwave.commands.crc16encapv1.Crc16Encap')

// The capture carries Fibaro watts in CRC16 Sensor Multilevel, not Meter.
def powerSensor = makeReport(sensorClass, [sensorType: 4, scale: 0, scaledSensorValue: 166.4])
zwave.getCommand = { cc, cmd, data, version ->
    assert [cc, cmd, data, version] == [0x31, 0x05, [1, 2], 5]
    powerSensor
}
events.clear()
driver.zwaveEvent(makeReport(crcClass, [commandClass: 0x31, command: 0x05, data: [1, 2]]))
assert events == [[name: 'power', value: 166.4, unit: 'W', descriptionText: 'Power is 166.4 W']]
[
    [sensorType: 1, scale: 0, scaledSensorValue: 10],
    [sensorType: 4, scale: 1, scaledSensorValue: 10],
    [sensorType: 4, scale: 0, scaledSensorValue: Double.NaN],
    [sensorType: 4, scale: 0, scaledSensorValue: Double.POSITIVE_INFINITY],
    [sensorType: 4, scale: 0, scaledSensorValue: null]
].each { values ->
    events.clear()
    driver.zwaveEvent(makeReport(sensorClass, values))
    assert events.isEmpty()
}
events.clear()
zwave.getCommand = { cc, cmd, data, version -> null }
driver.zwaveEvent(makeReport(crcClass, [commandClass: 0x31, command: 0x05, data: [1, 2]]))
assert events.isEmpty()
assert logs.last().text.contains('CRC16')

driver.zwaveEvent(makeReport(manufacturerReportClass, [
    manufacturerId: 271, productTypeId: 1538, productId: 4097
]))
assert events.last() == [
    name: 'deviceFingerprint',
    value: '010F/0602/1001',
    descriptionText: 'Device fingerprint is 010F/0602/1001'
]
driver.zwaveEvent(makeReport(manufacturerReportClass, [
    manufacturerId: 271, productTypeId: 1538, productId: 4099
]))
assert events.last().value == '010F/0602/1003'

events.clear()
driver.zwaveEvent(makeReport(meterV2ReportClass, [
    meterType: 1, rateType: 1, scale: 2, scaledMeterValue: 9
]))
assert events.isEmpty()

zwaveCalls.clear()
parsed['version1'] = makeReport(versionReportClass, [
    requestedCommandClass: 0x32, commandClassVersion: 1
])
assert driver.parse('version1') == null
assert hubCommands == [['secure meterV1Get']]
assert binding.state.meterCommandClassVersion == 1
assert events.last() == [
    name: 'meterCommandClassVersion',
    value: 1,
    descriptionText: 'Meter command-class version is 1'
]
driver.parse('version1')
assert hubCommands.size() == 1

events.clear()
driver.zwaveEvent(makeReport(meterV1ReportClass, [
    meterType: 1, scale: 0, scaledMeterValue: 4.25
]))
assert events == [[
    name: 'energy', value: 4.25, unit: 'kWh', descriptionText: 'Energy is 4.25 kWh'
]]
events.clear()
driver.zwaveEvent(makeReport(meterV1ReportClass, [
    meterType: 1, scale: 2, scaledMeterValue: 12
]))
assert events == [[
    name: 'power', value: 12, unit: 'W', descriptionText: 'Power is 12 W'
]]
events.clear()
driver.zwaveEvent(makeReport(meterV1ReportClass, [
    meterType: 1, scale: 1, scaledMeterValue: 12
]))
assert events.isEmpty()
driver.zwaveEvent(makeReport(meterV1ReportClass, [
    meterType: 1, scale: 0, scaledMeterValue: Double.NaN
]))
assert events.isEmpty()

zwaveCalls.clear()
parsed['version2'] = makeReport(versionReportClass, [
    requestedCommandClass: 0x32, commandClassVersion: 2
])
driver.diagnosticRefreshTimeout()
binding.state.remove('meterCommandClassVersion')
driver.refresh()
driver.diagnosticRefreshTimeout()
driver.parse('version2')
assert hubCommands.size() == 1 && zwaveCalls*.name == ['switchBinaryGet', 'sensorMultilevelGet', 'versionCommandClassGet']

binding.state.remove('meterCommandClassVersion')
driver.refresh()
parsed['unsupportedVersion'] = makeReport(versionReportClass, [
    requestedCommandClass: 0x32, commandClassVersion: 3
])
driver.parse('unsupportedVersion')
assert hubCommands.size() == 1 && binding.state.meterCommandClassVersion == 3
assert logs.last().text.contains('unsupported; no meter request sent')
driver.diagnosticRefreshTimeout()

binding.state.remove('meterCommandClassVersion')
driver.refresh()
zwaveCalls.clear()
driver.parse('version2')
assert hubCommands.last() == ['secure meterV2Get', 'secure meterV2Get'] && hubCommands.size() == 2
assert zwaveCalls == [
    [name: 'meterV2Get', arguments: [properties1: (short) 16]],
    [name: 'meterV2Get', arguments: [properties1: (short) 0]]
]
assert zwaveCalls.every { (it.arguments.properties1 & ~0x18) == 0 }
assert binding.state.meterCommandClassVersion == 2
zwave.getCommand = { cc, cmd, data, version ->
    assert [cc, cmd, data, version] == [0x32, 0x02, [1, 2], 2]
    makeReport(meterV2ReportClass, [meterType: 1, rateType: 1, scale: 0, scaledMeterValue: 12.5])
}
events.clear()
driver.zwaveEvent(makeReport(crcClass, [commandClass: 0x32, command: 0x02, data: [1, 2]]))
assert events == [[name: 'energy', value: 12.5, unit: 'kWh', descriptionText: 'Energy is 12.5 kWh']]

zwaveCalls.clear()
driver.diagnosticRefreshTimeout()
assert driver.refresh() == [
    'secure switchBinaryGet',
    'secure sensorMultilevelGet',
    'secure meterV2Get',
    'secure meterV2Get'
]
assert zwaveCalls.collect { it.name } == ['switchBinaryGet', 'sensorMultilevelGet', 'meterV2Get', 'meterV2Get']

events.clear()
parsed['power'] = makeReport(meterV2ReportClass, [
    meterType: 1, rateType: 1, scale: 2, scaledMeterValue: 7.5
])
driver.parse('power')
assert events == [[
    name: 'power', value: 7.5, unit: 'W', descriptionText: 'Power is 7.5 W'
]]
events.clear()
parsed['energy'] = makeReport(meterV2ReportClass, [
    meterType: 1, rateType: 1, scale: 0, scaledMeterValue: 3.125
])
driver.parse('energy')
assert events == [[
    name: 'energy', value: 3.125, unit: 'kWh', descriptionText: 'Energy is 3.125 kWh'
]]
events.clear()
driver.zwaveEvent(makeReport(meterV2ReportClass, [
    meterType: 1, rateType: 2, scale: 2, scaledMeterValue: 7.5
]))
assert events.isEmpty()
driver.zwaveEvent(makeReport(meterV2ReportClass, [
    meterType: 1, rateType: null, scale: 2, scaledMeterValue: 7.5
]))
driver.zwaveEvent(makeReport(meterV2ReportClass, [
    meterType: 1, rateType: 1, scale: 2, scaledMeterValue: Double.POSITIVE_INFINITY
]))
assert events.isEmpty()

zwaveCalls.clear()
assert driver.on() == ['secure switchBinarySet', 'secure switchBinaryGet']
assert zwaveCalls[0] == [name: 'switchBinarySet', arguments: [switchValue: (short) 255]]
zwaveCalls.clear()
assert driver.off() == ['secure switchBinarySet', 'secure switchBinaryGet']
assert zwaveCalls[0] == [name: 'switchBinarySet', arguments: [switchValue: (short) 0]]

parsed['switch'] = makeReport(switchReportClass, [value: 0])
driver.parse('switch')
assert events.last() == [name: 'switch', value: 'off']
parsed['switch'] = makeReport(basicReportClass, [value: 255])
driver.parse('switch')
assert events.last() == [name: 'switch', value: 'on']

def s0 = makeReport(securityClass, [
    payload: makeReport(switchReportClass, [value: 255])
])
events.clear()
driver.zwaveEvent(s0)
assert events == [[name: 'switch', value: 'on']]

zwaveCalls.clear()
def unsupportedVersion = driver.zwaveEvent(makeReport(versionReportClass, [
    requestedCommandClass: 0x32, commandClassVersion: 3
]))
assert unsupportedVersion == null
assert zwaveCalls.isEmpty()
assert logs.any { it.level == 'warn' && it.text.contains('version 3 is unsupported') }

println 'Fibaro read-only meter and switch driver tests passed.'

def scheduled = []
def cancelled = []
def msr = '010f/0602/1003'
binding.setVariable('device', [getDataValue: { String key -> msr }])
driver.metaClass.runIn = { seconds, method -> scheduled << [seconds, method] }
driver.metaClass.unschedule = { method -> cancelled << method }
def parameters = [1, 2, 3, 10, 11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 30, 31, 32, 40, 41, 42, 43, 50]
zwaveCalls.clear()
assert driver."Diag Parameter: Read All"() == parameters.collect { 'secure configurationGet' }
assert zwaveCalls == parameters.collect { [name: 'configurationGet', arguments: [parameterNumber: it]] }
assert scheduled.last() == [52, 'parametersReadTimeout']
assert driver."Diag Parameter: Read All"() == null
assert zwaveCalls.size() == parameters.size()
def configurationClass = loader.loadClass('hubitat.zwave.commands.configurationv1.ConfigurationReport')
parameters.each { number ->
    driver.zwaveEvent(makeReport(securityClass, [
        payload: makeReport(configurationClass, [parameterNumber: number, scaledConfigurationValue: number])
    ]))
}
assert !binding.state.parametersPending
assert cancelled.last() == 'parametersReadTimeout'
assert events.last().value == 'Complete: all requested parameters reported.'
assert binding.state.parameterValues['50'] == 50
assert attributes.parameter50 == 'number'
assert driver."Diag Parameter: Read All"()
driver.parametersReadTimeout()
assert !binding.state.parametersPending
assert events.last().value.startsWith('Incomplete:')
zwaveCalls.clear()
msr = '010f-0602-1001'
assert driver.diagnosticToolsProfile().groups == [1,2,3]
assert driver."Diag Parameter: Read All"() == parameters.collect { 'secure configurationGet' }
assert zwaveCalls == parameters.collect { [name: 'configurationGet', arguments: [parameterNumber: it]] }
assert scheduled.last() == [52, 'parametersReadTimeout']
assert binding.state.parameterValues == [:]
assert logs.last().text.contains('installed-firmware interpretations unverified')
parameters.each { number ->
    driver.zwaveEvent(makeReport(configurationClass, [parameterNumber: number, scaledConfigurationValue: number]))
}
assert !binding.state.parametersPending
assert events.last().value == 'Complete: all requested parameters reported.'
assert binding.state.parameterValues['50'] == 50

msr = null
binding.state.deviceFingerprint = '010F/0602/1001'
zwaveCalls.clear()
assert driver."Diag Parameter: Read All"() == parameters.collect { 'secure configurationGet' }
assert zwaveCalls.every { it.name == 'configurationGet' }
driver.zwaveEvent(makeReport(configurationClass, [parameterNumber: 1, scaledConfigurationValue: 0]))
driver.parametersReadTimeout()
assert !binding.state.parametersPending
assert events.last().value == "Incomplete: no report for parameters ${parameters.drop(1).join(', ')}; missing values are unknown."
assert binding.state.parameterValues == ['1': 0]

msr = '010F-0602-1001'
zwaveCalls.clear()
assert !driver."Diag Parameter: Set"(14, 2, 60)
assert zwaveCalls.isEmpty()
binding.settings.confirmed1001 = true
[[1,1,0], [2,1,1], [10,1,100], [11,1,100], [12,2,30], [13,2,0], [14,2,60],
 [15,1,1], [40,2,25000], [42,1,0]].each { number, size, value ->
    assert driver."Diag Parameter: Set"(number, size, value) == ['secure configurationSet', 'secure configurationGet']
    assert zwaveCalls[0] == [name: 'configurationSet', arguments: [parameterNumber: number, size: size, scaledConfigurationValue: value]]
    binding.state.remove('parameterWritePending')
    zwaveCalls.clear()
}
[[1,1,1], [1,2,0], [2,1,0], [14,1,60], [14,2,59], [12,2,10], [40,2,18000], [41,1,1], [42,1,5], [43,1,0]].each {
    assert !driver."Diag Parameter: Set"(*it)
}
assert zwaveCalls.isEmpty()
msr = '010F-0600-1001'
assert !driver."Diag Parameter: Set"(14, 2, 60)
assert zwaveCalls.isEmpty()
binding.settings.confirmed1001 = false

zwaveCalls.clear()
msr = '010F-0602-1003'
assert driver.diagnosticToolsProfile().groups == [1,2,3]
[[31,1,0], [43,1,0], [250,1,0], [10,1,0], [13,1,501], [14,2,4], [42,1,2], [30,1,64], [50,1,4], [10,2,100]].each {
    assert !driver."Diag Parameter: Set"(*it)
}
assert zwaveCalls.isEmpty()
assert driver."Diag Parameter: Set"(14,2,30) == ['secure configurationSet', 'secure configurationGet']
assert zwaveCalls[0] == [name: 'configurationSet', arguments: [parameterNumber: 14, size: 2, scaledConfigurationValue: 30]]
binding.state.remove('parameterWritePending')
zwaveCalls.clear()
['010F-0602-1002', '010F-0600-1001'].each {
    msr = it
    assert driver."Diag Parameter: Read All"() == null
}
assert zwaveCalls.isEmpty()
msr = null
binding.state.remove('deviceFingerprint')
assert driver."Diag Parameter: Read All"() == null
println 'Fibaro parameter read tests passed.'
