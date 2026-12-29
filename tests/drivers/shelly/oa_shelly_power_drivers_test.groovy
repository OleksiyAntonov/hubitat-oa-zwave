// Run from the repository root with Groovy.
def loader = new GroovyClassLoader()
[
    '''package hubitat.device
       class HubMultiAction {
           List commands; Object protocol
           HubMultiAction(List commands, Object protocol) { this.commands = commands; this.protocol = protocol }
       }''',
    'package hubitat.device; enum Protocol { ZWAVE }',
    'package hubitat.zwave; class Command {}',
    'package hubitat.zwave.commands.notificationv3; class NotificationReport extends hubitat.zwave.Command { Short v1AlarmType, v1AlarmLevel }',
    'package hubitat.zwave.commands.basicv1; class BasicReport extends hubitat.zwave.Command { Short value }',
    'package hubitat.zwave.commands.switchbinaryv1; class SwitchBinaryReport extends hubitat.zwave.Command { Short value }',
    '''package hubitat.zwave.commands.configurationv1
       class ConfigurationReport { Short parameterNumber; Object scaledConfigurationValue }''',
    '''package hubitat.zwave.commands.meterv4
       class MeterReport { Short meterType, rateType, scale, scale2; Object scaledMeterValue }''',
    '''package hubitat.zwave.commands.securityv1
       class SecurityMessageEncapsulation {
           Object payload
           Object encapsulatedCommand(Map versions) { payload }
       }'''
].each { loader.parseClass(it) }

def report = { String className, Map properties ->
    def instance = loader.loadClass("hubitat.zwave.commands.${className}").newInstance()
    properties.each { key, value -> instance."${key}" = value }
    instance
}
def events = []
def reports = [:]
def info = []
def warnings = []
def debug = []
def delays = []
def scheduled = [:]
def hubCommands = []
def identifiers = [manufacturer: '1120', deviceType: '2', deviceId: '132']
def frame = { String value -> [format: { -> value }] }
def zwave = [
    configurationV1: [
        configurationGet: { Map args -> "parameter:get:${args.parameterNumber}".toString() },
        configurationSet: { Map args -> "parameter:set:${args.parameterNumber}:${args.size}:${args.scaledConfigurationValue}".toString() }
    ],
    associationV1: [
        associationGroupingsGet: { ->
            [getJsonCMD: { int cc, String method, List args, int cmd ->
                assert [cc, method, args, cmd] == [0x85, 'getGroupCount', [], 0x06]
                'association:count'
            }]
        },
        associationGet: { Map args ->
            [getJsonCMD: { int cc, String method, List groups, int cmd ->
                assert groups == [args.groupingIdentifier]
                "association:${cc}:${method}:${groups[0]}:${cmd}".toString()
            }]
        }
    ],
    switchBinaryV1: [
        switchBinarySet: { Map args -> frame("set:${args.switchValue}") },
        switchBinaryGet: { -> frame('get:relay') }
    ],
    meterV4: [
        meterGet: { Map args -> frame("get:meter:${args.properties1}:${args.scale2}") }
    ],
    parse: { String message, Map versions -> assert versions[0x71] == 3; reports[message] }
]
def binding = new Binding(zwave: zwave, state: [:], settings: [:], device: [getDataValue: { identifiers[it] }], log: [
    debug: { debug << it.toString() }, info: { info << it.toString() }, warn: { warnings << it.toString() }
])
def sourceDir = new File('drivers/shelly')
def library = new File(sourceDir, 'oa_shelly_power_common.groovy').text
def versionLibrary = new File('drivers/common/oa_zwave_version_diagnostics.groovy').text
def diagnosticsLibrary = new File('drivers/common/oa_zwave_diagnostics.groovy').text
def powerLibrary = new File('drivers/common/oa_zwave_power_common.groovy').text
def loadDriver = { String family, List expectedCapabilities, List parameters, List extraCommands = [] ->
    def file = new File(sourceDir, "oa_shelly_power_${family}.groovy")
    assert file.readLines().contains('#include oa.shellyPowerCommon')
    assert library.readLines().first().startsWith('library(')
    def source = file.text.replace('#include oa.shellyPowerCommon', '')
        .replace('#include oa.zwaveVersionDiagnostics', versionLibrary.split('\n', 2)[1]) +
        '\n' + library.split('\n', 2)[1]
    source = source.replace('#include oa.zwaveDiagnostics', diagnosticsLibrary.split('\n', 2)[1])
        .replace('#include oa.zwavePowerCommon', powerLibrary.split('\n', 2)[1])
    def instance = new GroovyShell(loader, binding).parse(source, file.name)
    def capabilities = []
    def commands = []
    def commandInputs = [:]
    def attributes = [:]
    instance.metaClass.metadata = { Closure body -> body() }
    instance.metaClass.definition = { Map args, Closure body ->
        assert args.name == "oa@shelly-power-${family}" && args.singleThreaded
        body()
    }
    instance.metaClass.capability = { String capability -> capabilities << capability }
    instance.metaClass.command = { String command, List inputs = [] ->
        commands << command
        commandInputs[command] = inputs
    }
    instance.metaClass.attribute = { String name, String type -> attributes[name] = type }
    instance.metaClass.zwaveSecureEncap = { String value -> "secure:${value}".toString() }
    instance.metaClass.delayBetween = { List frames, Integer delay -> delays << delay; frames }
    instance.metaClass.sendEvent = { Map event -> if (!(event.name in instance.diagnosticAttributeNames())) events << event }
    instance.metaClass.now = { -> 1795200000000L }
    instance.metaClass.runIn = { Integer seconds, String handler -> scheduled[handler] = seconds }
    instance.metaClass.unschedule = { String handler -> scheduled.remove(handler) }
    def preferences = []
    instance.metaClass.preferences = { Closure body -> body() }
    instance.metaClass.input = { Map args -> preferences << args }
    instance.metaClass.sendHubCommand = { command -> hubCommands << command }
    instance.run()
    assert capabilities == ['Initialize'] + expectedCapabilities
    assert preferences*.name == ['startupRefreshEnabled'] && preferences[0].defaultValue == true
    assert commands == ['Diag Logging: Start', 'Diag Logging: Stop', 'Diag Counters: Reset Unsupported', 'Diag Parameter: Get',
        'Diag Parameter: Set', 'Diag Association: Count', 'Diag Association: Read',
        'Diag Association: Add', 'Diag Association: Remove', 'Diag Health: Retry', 'Diag System: Get Version', 'Diag Parameter: Read All'] + extraCommands
    assert commandInputs['Diag Parameter: Set']*.name == ['Parameter number', 'Size', 'Value']
    assert commandInputs['Diag Parameter: Set']*.type == ['NUMBER', 'NUMBER', 'NUMBER']
    assert attributes.findAll { key, value -> !(key in instance.diagnosticAttributeNames()) } == [parameterValues: 'string', parametersReadStatus: 'string', parameterWriteStatus: 'string'] +
        parameters.collectEntries { [("parameter${it}".toString()): 'number'] }
    assert commands.every { instance.metaClass.respondsTo(instance, it) }
    new GroovyShell(new Binding(driver: instance)).evaluate(
        new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
    return instance
}
def expected = [1, 17, 19, 20, 23, 25, 36, 39, 91, 92, 93, 94, 120, 201, 202, 203]
def driver = loadDriver('switch', ['Switch', 'PowerMeter', 'EnergyMeter', 'Refresh'], ([7] + expected).sort(),
    ['Diag System: Reboot Device'])

reports.notification = report('securityv1.SecurityMessageEncapsulation', [
    payload: report('notificationv3.NotificationReport', [v1AlarmType:8,v1AlarmLevel:9])
])
driver.parse('notification')
assert binding.state.legacyAlarmObservations['0'].alarmType.value == 8
assert binding.state.legacyAlarmObservations['0'].alarmLevel.value == 9
assert events.isEmpty()
assert driver.on() == ['secure:set:255', 'secure:get:relay']
assert driver.off() == ['secure:set:0', 'secure:get:relay']
assert driver.refresh() == ['secure:get:relay', 'secure:get:meter:80:0', 'secure:get:meter:64:0']
assert events.isEmpty()

reports.on = report('switchbinaryv1.SwitchBinaryReport', [value: 255])
reports.off = report('basicv1.BasicReport', [value: 0])
reports.unknown = report('switchbinaryv1.SwitchBinaryReport', [value: 254])
reports.power = report('meterv4.MeterReport', [
    meterType: 1, rateType: 1, scale: 2, scale2: 0, scaledMeterValue: 34.5
])
reports.energy = report('securityv1.SecurityMessageEncapsulation', [
    payload: report('meterv4.MeterReport', [
        meterType: 1, rateType: 1, scale: 0, scale2: 0, scaledMeterValue: 47.123
    ])
])
reports.production = report('meterv4.MeterReport', [
    meterType: 1, rateType: 2, scale: 2, scale2: 0, scaledMeterValue: 20
])
['on', 'off', 'unknown', 'power', 'energy', 'production', 'bad'].each { driver.parse(it) }
assert events == [
    [name: 'switch', value: 'on'],
    [name: 'switch', value: 'off'],
    [name: 'power', value: 34.5, unit: 'W'],
    [name: 'energy', value: 47.123, unit: 'kWh']
]
events.clear()
[
    [meterType:1, rateType:1, scale:2, scale2:0, scaledMeterValue:Double.NaN],
    [meterType:1, rateType:1, scale:0, scale2:0, scaledMeterValue:Double.POSITIVE_INFINITY],
    [meterType:1, rateType:1, scale:4, scale2:0, scaledMeterValue:230],
    [meterType:1, rateType:1, scale:2, scale2:1, scaledMeterValue:1]
].each { driver.zwaveEvent(report('meterv4.MeterReport', it)) }
assert events.isEmpty()
driver.zwaveEvent(report('meterv4.MeterReport',
    [meterType:1, rateType:1, scale:2, scale2:0, scaledMeterValue:-1]))
assert events == [[name:'power', value:-1, unit:'W']]
events.clear()
assert driver."Diag Association: Read"() == (1..3).collect { "secure:association:133:getGroup:${it}:3".toString() }
assert delays.last() == 1000
driver.parse('''{"cc":133,"cmd":3,"ep":0,"values":[
  {"request":{"methodName":"getGroup","args":[2]},"response":{"maxNodes":9,"nodeIds":[]}},
  {"request":{"methodName":"getGroup","args":[3]},"response":null}
]}''')
assert info.last() == 'Association Report: requested group 2, returned group ID unavailable, max nodes: 9, node IDs: []'
assert warnings.last().contains('membership remains unknown')
assert info.size() == 2
assert driver."Diag Association: Count"() == 'secure:association:count'
driver.parse('{"cc":133,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getGroupCount","nodeId":92,"args":[]},"response":3}]}')
assert info.last() == 'Association Group Count: 3'
def infoBeforeInvalidCount = info.size()
['null', '3.5', '256'].each { invalid ->
    driver.parse("""{"cc":133,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getGroupCount","nodeId":92,"args":[]},"response":${invalid}}]}""")
    assert warnings.last().contains('count remains unknown')
}
assert info.size() == infoBeforeInvalidCount
events.clear()
driver.parse('''{"cc":37,"cmd":3,"ep":0,"values":[
  {"request":{"methodName":"get","nodeId":92,"args":[]},"response":{"currentValue":false}},
  {"commandClass":37,"endpoint":0,"property":"currentValue","newValue":true}
]}''')
driver.parse('''{"cc":50,"cmd":2,"ep":0,"values":[
  {"request":{"methodName":"get","nodeId":92},"response":{"type":1,"rateType":1,"scale":{"key":0},"value":49.9}},
  {"commandClass":50,"endpoint":0,"property":"value","metadata":{"ccSpecific":{"meterType":1,"rateType":1,"scale":2}},"newValue":0},
  {"commandClass":50,"endpoint":0,"property":"value","metadata":{"ccSpecific":{"meterType":1,"rateType":2,"scale":2}},"newValue":30},
  {"request":{"methodName":"get","nodeId":92},"response":null}
]}''')
driver.parse('{"cc":37,"cmd":3,"ep":1,"values":[{"commandClass":37,"endpoint":1,"property":"currentValue","newValue":false}]}')
assert events == [
    [name: 'switch', value: 'off'],
    [name: 'switch', value: 'on'],
    [name: 'energy', value: 49.9, unit: 'kWh'],
    [name: 'power', value: 0, unit: 'W']
]
assert binding.state.diagnosticCounters.unsupported > 0

identifiers.MSR = '0460-0007-0081'
assert driver."Diag Parameter: Read All"() == null
assert driver."Diag Parameter: Set"(39, 1, 60) == null
assert driver."Diag Association: Read"() == null
assert driver."Diag Association: Count"() == null
assert driver.refresh() == null
assert driver.on() == null
assert scheduled.isEmpty()
identifiers.remove('MSR')
assert driver."Diag Parameter: Read All"() == expected.collect { "secure:parameter:get:${it}".toString() }
assert delays.last() == 1000
assert scheduled.parametersReadTimeout == 46
assert driver."Diag Parameter: Read All"() == null
assert driver."Diag Parameter: Set"(39, 1, 60) == null
driver.parse('''{"cc":112,"cmd":6,"ep":0,"values":[
  {"request":{"methodName":"get","nodeId":92,"args":[36]},"response":5},
  {"request":{"methodName":"get","nodeId":92,"args":[39]},"response":null}
]}''')
assert events.findAll { it.name == 'parameterValues' }.last().value == '{"36":5}'
reports.param = report('configurationv1.ConfigurationReport', [parameterNumber: 39, scaledConfigurationValue: 60])
driver.parse('param')
assert events.findAll { it.name == 'parameterValues' }.last().value == '{"36":5,"39":60}'
driver.parametersReadTimeout()
assert events.last().value.contains('missing values are unknown')
assert !binding.state.containsKey('parametersPending')

identifiers.MSR = '0460/0002/0084'
driver."Diag Parameter: Read All"()
expected.each { id ->
    reports.param = report('configurationv1.ConfigurationReport', [parameterNumber: id, scaledConfigurationValue: 0])
    driver.parse('param')
}
assert events.last().value == 'Complete: all requested parameters reported.'
assert scheduled.isEmpty()
assert driver."Diag Parameter: Set"(120, 1, 1) == null
assert driver."Diag Parameter: Set"(1, 1, 3) == null
assert driver."Diag Parameter: Set"(1, 2, 1) == null
assert driver."Diag Parameter: Set"(1, 1, 1) == ['secure:parameter:set:1:1:1', 'secure:parameter:get:1']
reports.param = report('configurationv1.ConfigurationReport', [parameterNumber: 1, scaledConfigurationValue: 1])
driver.parse('param')
assert events.last().value == 'Parameter write confirmed: 1 = 1.'
def reportFirmware = { List versions ->
    driver.parse(groovy.json.JsonOutput.toJson([cc: 0x86, cmd: 0x12, ep: 0, values: [[
        request: [methodName: 'get', nodeId: 86, args: []],
        response: [libraryType: 3, protocolVersion: '7.19', firmwareVersions: versions, hardwareVersion: 1]]]]))
}
def readNumbers = {
    def numbers = driver."Diag Parameter: Read All"()*.tokenize(':')*.last()*.toInteger()
    driver.parametersReadTimeout()
    numbers
}
assert driver."Diag Parameter: Set"(7, 1, 1) == null
assert driver."Diag System: Reboot Device"() == null
reportFirmware(['12.9', '2.2'])
assert readNumbers() == expected
assert driver."Diag Parameter: Set"(7, 1, 1) == null
assert driver."Diag System: Reboot Device"() == null
assert warnings.last().startsWith('Reboot refused')
reportFirmware(['14.2', '2.2'])
def firmware14 = ([7] + expected - [91, 92, 93, 94]).sort()
assert readNumbers() == firmware14
assert driver."Diag Parameter: Get"(91) == null
assert driver."Diag Parameter: Get"(7) == 'secure:parameter:get:7'
driver.parametersReadTimeout()
assert driver."Diag Parameter: Set"(7, 1, 2) == null
assert driver."Diag Parameter: Set"(7, 2, 1) == null
assert driver."Diag Parameter: Set"(117, 1, 1) == null
assert driver."Diag Parameter: Set"(39, 1, 60) == ['secure:parameter:set:39:1:60', 'secure:parameter:get:39']
assert driver."Diag System: Reboot Device"() == null
driver.parameterWriteTimeout()
assert driver."Diag Parameter: Set"(7, 1, 1) == ['secure:parameter:set:7:1:1', 'secure:parameter:get:7']
reports.param = report('configurationv1.ConfigurationReport', [parameterNumber: 7, scaledConfigurationValue: 1])
driver.parse('param')
assert events.last().value == 'Parameter write confirmed: 7 = 1.'
assert driver."Diag System: Reboot Device"() == 'secure:parameter:set:117:1:1'
assert events.last() == [name: 'parameterWriteStatus',
    value: 'Requested device reboot (parameter 117 = 1); no read-back is requested and the result is unknown.']
assert !binding.state.parameterWritePending
binding.state.remove('diagnosticFirmwareVersions')
assert readNumbers() == expected
assert driver."Diag Parameter: Set"(7, 1, 0) == null
scheduled.clear()
assert driver."Diag Parameter: Set"(39.5G, 1, 60) == null
assert driver."Diag Parameter: Set"(39, 2, 60) == null
assert driver."Diag Parameter: Set"(39, 1, 60.5) == null
assert driver."Diag Parameter: Set"(36, 1, 101) == null
assert !binding.state.parameterWritePending
assert driver."Diag Parameter: Set"(39.0G, 1L, 60d) == ['secure:parameter:set:39:1:60', 'secure:parameter:get:39']
assert delays.last() == 3000
assert scheduled.parameterWriteTimeout == 30
assert events.last().value.contains('awaiting read-back')
assert driver."Diag Parameter: Read All"() == null
assert driver."Diag Parameter: Set"(36, 1, 5) == null
driver.parse('param') // A report for another parameter must not complete the write.
assert binding.state.parameterWritePending.parameter == 39
driver.parse('''{"cc":112,"cmd":6,"ep":0,"values":[
  {"request":{"methodName":"get","nodeId":92,"args":[39.0]},"response":60}
]}''')
assert events.last() == [name: 'parameterWriteStatus', value: 'Parameter write confirmed: 39 = 60.']
assert binding.state.parameterValues['39'] == 60
assert scheduled.isEmpty()
identifiers.MSR = '0460-0007-0081'
def meterParameters = [36, 39, 120, 201, 202, 203]
driver = loadDriver('meter', ['PowerMeter', 'EnergyMeter', 'Refresh'], meterParameters)
assert !driver.metaClass.respondsTo(driver, 'on')
assert !driver.metaClass.respondsTo(driver, 'off')
assert driver.refresh() == ['secure:get:meter:80:0', 'secure:get:meter:64:0']
assert driver."Diag Association: Read"() == ['secure:association:133:getGroup:1:3']
assert driver."Diag Association: Count"() == 'secure:association:count'
driver.parse('{"cc":133,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getGroupCount","nodeId":103,"args":[]},"response":1}]}')
assert info.last() == 'Association Group Count: 1'
events.clear()
driver.parse('on')
driver.parse('off')
driver.parse('{"cc":37,"cmd":3,"ep":0,"values":[{"commandClass":37,"endpoint":0,"property":"currentValue","newValue":true}]}')
driver.parse('power')
driver.parse('energy')
driver.parse('''{"cc":50,"cmd":2,"ep":0,"values":[
  {"commandClass":50,"endpoint":0,"property":"value","metadata":{"ccSpecific":{"meterType":1,"rateType":1,"scale":2}},"newValue":12}
]}''')
assert events == [
    [name: 'power', value: 34.5, unit: 'W'],
    [name: 'energy', value: 47.123, unit: 'kWh'],
    [name: 'power', value: 12, unit: 'W']
]
identifiers.MSR = '0460-0002-0084'
assert driver.refresh() == null
assert driver."Diag Association: Read"() == null
assert driver."Diag Parameter: Read All"() == null
identifiers.remove('MSR')
identifiers.deviceType = '7'
identifiers.deviceId = '129'
assert driver."Diag Parameter: Read All"() == meterParameters.collect {
    "secure:parameter:get:${it}".toString()
}
assert scheduled.parametersReadTimeout == 36
events.clear()
reports.param = report('configurationv1.ConfigurationReport', [parameterNumber: 1, scaledConfigurationValue: 1])
driver.parse('param')
assert events.isEmpty()
assert binding.state.parametersPending == meterParameters
driver.parametersReadTimeout()
assert driver."Diag Parameter: Set"(1, 1, 1) == null
assert driver."Diag Parameter: Set"(39, 1, 60) == ['secure:parameter:set:39:1:60', 'secure:parameter:get:39']
reports.param = report('configurationv1.ConfigurationReport', [parameterNumber: 39, scaledConfigurationValue: 30])
driver.parse('param')
assert events.last().value == 'Parameter write not confirmed: 39 requested 60, reported 30.'
assert binding.state.parameterValues['39'] == 30
assert driver."Diag Parameter: Set"(39, 1, 60)
driver.parameterWriteTimeout()
assert events.last().value.contains('write result unknown')
assert !binding.state.parameterWritePending
println 'Shelly Wave 1PM and Wave PM Mini driver tests passed.'

// Startup read for the verified meter: read-only Refresh only, explicit Off schedules nothing.
binding.state.remove('diagnosticRequests')
scheduled.clear(); hubCommands.clear()
driver.productInitialize()
assert scheduled == [powerStartupRefresh: 420] && hubCommands.isEmpty()
driver.powerStartupRefresh()
assert hubCommands.size() == 1 && hubCommands[0].commands.size() == 2
assert hubCommands[0].commands.every { it.contains('get:meter') }
binding.state.remove('diagnosticRequests')
scheduled.clear(); hubCommands.clear()
binding.setVariable('settings', [startupRefreshEnabled: false])
driver.productInitialize()
assert scheduled.isEmpty()
println 'Shelly startup state read tests passed.'

// Failed-node health: five consecutive switch/refresh timeouts block commands until a frame arrives.
identifiers.remove('MSR'); identifiers.deviceType = '2'; identifiers.deviceId = '132'
binding.setVariable('settings', [:])
def sw = loadDriver('switch', ['Switch', 'PowerMeter', 'EnergyMeter', 'Refresh'], ([7] + expected).sort(),
    ['Diag System: Reboot Device'])
binding.state.clear(); scheduled.clear(); hubCommands.clear(); warnings.clear()
def allEvents = []
sw.metaClass.sendEvent = { Map event -> allEvents << event }
4.times {
    assert sw.on()
    sw.diagnosticSwitchTimeout()
}
assert binding.state.diagnosticHealth == [status: 'online', timeouts: 4] && !scheduled.diagnosticHealthProbe
assert sw.refresh()
sw.diagnosticRefreshTimeout()
assert binding.state.diagnosticHealth.status == 'offline' && scheduled.diagnosticHealthProbe == 600
assert allEvents.find { it.name == 'healthStatus' }.value == 'offline'
assert warnings.last().contains('5 consecutive switch/refresh timeouts')
allEvents.clear()
assert sw.on() == null && sw.off() == null && sw.refresh() == null
assert allEvents.find { it.name == 'switchCommandStatus' }.value.startsWith('Blocked: node unresponsive')
assert allEvents.find { it.name == 'refreshStatus' }.value.startsWith('Blocked: node unresponsive')
assert !binding.state.diagnosticRequests?.switch && hubCommands.isEmpty()
scheduled.remove('diagnosticHealthProbe')
sw.diagnosticHealthProbe()
assert scheduled.diagnosticHealthProbe == 600
assert hubCommands.size() == 1 && hubCommands[0].commands == ['secure:get:relay', 'secure:get:meter:80:0', 'secure:get:meter:64:0']
assert !binding.state.diagnosticHealthProbe
sw.diagnosticRefreshTimeout()
assert binding.state.diagnosticHealth.status == 'offline' && binding.state.diagnosticHealth.timeouts == 6
sw."Diag Health: Retry"()
assert hubCommands.size() == 2
sw.diagnosticRefreshTimeout()
scheduled.clear()
sw.initialize()
assert scheduled.diagnosticHealthProbe == 600
allEvents.clear()
sw.parse('on')
assert binding.state.diagnosticHealth == [status: 'online', timeouts: 0] && !scheduled.diagnosticHealthProbe
assert allEvents.find { it.name == 'healthStatus' }.value == 'online'
assert sw.on() == ['secure:set:255', 'secure:get:relay']
sw."Diag Health: Retry"()
sw.diagnosticHealthProbe()
assert hubCommands.size() == 2
println 'Shelly failed-node health tests passed.'
