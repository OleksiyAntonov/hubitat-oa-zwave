// Run with: groovy tests/drivers/aeotec/oa_aeotec_multisensor_test.groovy
def loader = new GroovyClassLoader()
[
    'package hubitat.zwave; class Command {}',
    'package hubitat.zwave.commands.basicv1; class BasicSet extends hubitat.zwave.Command { Short value }',
    'package hubitat.zwave.commands.sensorbinaryv1; class SensorBinaryReport extends hubitat.zwave.Command { Short sensorValue }',
    'package hubitat.zwave.commands.sensorbinaryv2; class SensorBinaryReport extends hubitat.zwave.Command { Short sensorValue, sensorType }',
    'package hubitat.zwave.commands.sensormultilevelv5; class SensorMultilevelReport extends hubitat.zwave.Command { Short sensorType, scale; Object scaledSensorValue }',
    'package hubitat.zwave.commands.batteryv1; class BatteryReport extends hubitat.zwave.Command { Short batteryLevel }',
    'package hubitat.zwave.commands.notificationv3; class NotificationReport extends hubitat.zwave.Command { Short notificationType, event, v1AlarmType, v1AlarmLevel; List<Short> eventParameter }',
    'package hubitat.zwave.commands.configurationv1; class ConfigurationReport extends hubitat.zwave.Command { Short parameterNumber; Object scaledConfigurationValue }',
    '''package hubitat.zwave.commands.securityv1
       class SecurityMessageEncapsulation extends hubitat.zwave.Command {
           Object payload; Object encapsulatedCommand(Map versions) { payload }
       }''',
    '''package hubitat.zwave.commands.supervisionv1
       class SupervisionGet extends hubitat.zwave.Command {
           Object payload, sessionID; Object encapsulatedCommand(Map versions) { payload }
       }''',
    '''package hubitat.device
       enum Protocol { ZWAVE }
       class HubAction { String command; Protocol protocol
           HubAction(String command, Protocol protocol) { this.command=command; this.protocol=protocol }
       }
       class HubMultiAction { List commands; Protocol protocol
           HubMultiAction(List commands, Protocol protocol) { this.commands=commands; this.protocol=protocol }
       }'''
].each { loader.parseClass(it) }

def makeReport = { type, fields ->
    def report = loader.loadClass("hubitat.zwave.commands.${type}").newInstance()
    fields.each { key, value -> report."${key}" = value }
    report
}
[6, 7].each { generation ->
    def events = []
    def diagnosticEvents = []
    def calls = []
    def jobs = [:]
    def hubCommands = []
    def parsed = [:]
    def metadataCommands = []
    def debugLogs = []
    def warnings = []
    def currentValues = [:]
    def capabilities = []
    def identifiers = generation == 6 ? [manufacturer: '134', deviceType: '2', deviceId: '100'] :
        [manufacturer: '881', deviceType: '2', deviceId: '24']
    def frame = { name, args = [:] ->
        [format: { -> calls << [name: name, args: args]; name.toString() },
         getJsonCMD: { cc, method, jsonArgs, cmd ->
             calls << [name: name, args: args, json: [cc, method, jsonArgs, cmd]]
             name.toString()
         }]
    }
    def zwave = [
        sensorBinaryV1: [sensorBinaryGet: { -> frame('binaryGet') }],
        sensorBinaryV2: [sensorBinaryGet: { Map args -> frame('binaryGet', args) }],
        sensorMultilevelV5: [sensorMultilevelGet: { Map args -> frame('sensorGet', args) }],
        batteryV1: [batteryGet: { -> frame('batteryGet') }],
        configurationV1: [configurationGet: { Map args -> frame('parameterGet', args) },
                          configurationSet: { Map args -> frame('parameterSet', args) }],
        supervisionV1: [supervisionReport: { Map args -> frame('supervisionReport', args) }],
        parse: { text, versions ->
            assert versions[0x30] == (generation == 6 ? 1 : 2)
            parsed[text]
        }
    ]
    def currentValueMisses = []
    def deletedStates = []
    // Hubitat leaves a null currentStates placeholder when currentValue() misses on a stateless device.
    def deviceMock = [getDataValue: { identifiers[it] },
                      currentValue: { name -> if (!currentValues.containsKey(name)) currentValueMisses << name; currentValues[name] },
                      getCurrentStates: { -> currentValues.collect { name, value -> [name: name, value: value] } },
                      deleteCurrentState: { name -> deletedStates << name; currentValues.remove(name) }]
    // Hubitat evaluates metadata on driver save without a device.
    def binding = new Binding(state: [:], settings: [motionRecoveryEnabled: false], zwave: zwave,
        device: null,
        log: [warn: { text -> warnings << text }, info: { text -> }, debug: { text -> debugLogs << text }])
    def file = new File("drivers/aeotec/oa_aeotec_multisensor_${generation}.groovy")
    def source = file.text
    [zwaveDiagnostics: 'common/oa_zwave_diagnostics.groovy',
     zwaveVersionDiagnostics: 'common/oa_zwave_version_diagnostics.groovy',
     zwaveSensorCommon: 'common/oa_zwave_sensor_common.groovy',
     aeotecMotionCommon: 'aeotec/oa_aeotec_motion_common.groovy'].each { name, path ->
        def library = new File("drivers/${path}").text
        source = source.replace("#include oa.${name}", library.split('\n', 2)[1])
    }
    def driver = new GroovyShell(loader, binding).parse(source, file.name)
    driver.metaClass.metadata = { Closure body -> body() }
    driver.metaClass.definition = { Map args, Closure body ->
        assert args.name == "oa@aeotec-multisensor-${generation}"
        body()
    }
    driver.metaClass.capability = { name -> capabilities << name }
    driver.metaClass.attribute = { name, type -> }
    def preferenceInputs = []
    driver.metaClass.preferences = { Closure body -> body() }
    driver.metaClass.input = { Map args -> preferenceInputs << args }
    driver.metaClass.command = { String name, List inputs = null -> metadataCommands << name }
    driver.metaClass.sendEvent = { Map event ->
        currentValues[event.name] = event.value
        if (event.name in driver.diagnosticAttributeNames()) diagnosticEvents << event else events << event
    }
    driver.metaClass.now = { -> 1795200000000L }
    driver.metaClass.runIn = { seconds, handler -> jobs[handler] = seconds }
    driver.metaClass.unschedule = { handler -> jobs.remove(handler) }
    driver.metaClass.zwaveSecureEncap = { String command -> "secure ${command}".toString() }
    driver.metaClass.delayBetween = { commands, seconds -> assert seconds in [1000, 3000]; commands }
    driver.metaClass.sendHubCommand = { command -> hubCommands << command }
    driver.run()
    binding.device = deviceMock
    // Driver change on a freshly included device re-evaluates metadata with a stateless device.
    driver.run()
    assert currentValueMisses.isEmpty()
    assert !driver.motionUsbPowered() && currentValueMisses.isEmpty()
    def readStoredStates = deviceMock.getCurrentStates
    deviceMock.getCurrentStates = { -> throw new IllegalStateException('State read unavailable') }
    assert driver.motionStoredState('powerSource') == null
    assert warnings.last().contains('State read unavailable')
    deviceMock.getCurrentStates = readStoredStates
    driver.motionRepairPowerSourceState()
    driver.motionRepairPowerSourceState()
    assert deletedStates == ['powerSource'] && binding.state.powerSourcePlaceholderChecked
    binding.state.remove('powerSourcePlaceholderChecked')
    deletedStates.clear()
    capabilities.clear()
    preferenceInputs.clear()
    metadataCommands.clear()
    driver.run()
    assert calls.isEmpty()
    assert events.isEmpty()
    assert !capabilities.contains('Configuration')
    assert capabilities.contains('Initialize') && capabilities.contains('TamperAlert') && !capabilities.contains('AccelerationSensor')
    assert preferenceInputs*.name == ['tamperClearSeconds', 'motionRecoveryEnabled']
    assert preferenceInputs[0].defaultValue == 10 && preferenceInputs[1].defaultValue == true
    assert metadataCommands.containsAll(['Diag Parameter: Get','Diag Parameter: Set',
        'Diag Association: Count','Diag Association: Read','Diag Association: Add','Diag Association: Remove',
        'Diag Temperature: Get With Scale'])
    assert driver."Diag Temperature: Get With Scale"() == 'secure sensorGet'
    assert calls.last() == [name: 'sensorGet', args: [sensorType: 1], json: [0x31, 'get', [1], 0x05]]
    calls.clear()
    assert driver.refresh() == ['secure binaryGet'] + (1..4).collect { 'secure sensorGet' } + ['secure batteryGet']
    assert calls*.name == ['binaryGet', 'sensorGet', 'sensorGet', 'sensorGet', 'sensorGet', 'batteryGet']
    assert calls[0].args == (generation == 6 ? [:] : [sensorType: 12])
    assert calls[1] == (generation == 6 ?
        [name: 'sensorGet', args: [sensorType: 1], json: [0x31, 'get', [1], 0x05]] :
        [name: 'sensorGet', args: [sensorType: 1, scale: 0]])
    assert calls[2..4]*.args == [[sensorType: 3, scale: 1], [sensorType: 5, scale: 0], [sensorType: 27, scale: 0]]
    assert jobs.diagnosticRefreshTimeout == 36
    assert !driver.refresh()
    assert calls.size() == 6

    if (generation == 6) {
        driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":209,"args":[1]},"response":{"scale":{"key":0},"value":15.3}}]}')
        assert events.last() == [name: 'temperature', value: 15.3, unit: 'C']
        assert diagnosticEvents.findAll { it.name == 'refreshStatus' }.last().value.contains('received temperature')
    }

    parsed.motion = makeReport(generation == 6 ? 'sensorbinaryv1.SensorBinaryReport' :
        'sensorbinaryv2.SensorBinaryReport', generation == 6 ? [sensorValue: 255] : [sensorValue: 255, sensorType: 12])
    driver.parse('motion')
    assert events.last() == [name: 'motion', value: 'active']
    driver.zwaveEvent(makeReport('sensorbinaryv2.SensorBinaryReport', [sensorType: 12, sensorValue: 0]))
    assert events.last() == [name: 'motion', value: 'inactive']
    int before = events.size()
    driver.zwaveEvent(makeReport('sensorbinaryv2.SensorBinaryReport', [sensorType: 10, sensorValue: 255]))
    driver.zwaveEvent(makeReport('sensorbinaryv2.SensorBinaryReport', [sensorType: 12, sensorValue: 254]))
    assert events.size() == before
    driver.zwaveEvent(makeReport('basicv1.BasicSet', [value: 255]))
    assert events.size() == before + (generation == 6 ? 1 : 0)
    before = events.size()
    driver.zwaveEvent(makeReport('notificationv3.NotificationReport', [notificationType: 7, event: 3]))
    assert events.last() == [name: 'tamper', value: 'detected'] && jobs.motionTamperClear == 10
    // SmartThings Edge parity: any Home Security idle clears both motion and tamper.
    driver.zwaveEvent(makeReport('notificationv3.NotificationReport', [notificationType: 7, event: 0, eventParameter: []]))
    assert events.takeRight(2) == [[name: 'motion', value: 'inactive'], [name: 'tamper', value: 'clear']] && !jobs.containsKey('motionTamperClear')
    driver.zwaveEvent(makeReport('notificationv3.NotificationReport', [notificationType: 7, event: 8]))
    assert events.last() == [name: 'motion', value: 'active']
    driver.zwaveEvent(makeReport('notificationv3.NotificationReport', [notificationType: 7, event: 3]))
    driver.zwaveEvent(makeReport('notificationv3.NotificationReport', [notificationType: 7, event: 0, eventParameter: [(short) 8]]))
    assert events.takeRight(2) == [[name: 'motion', value: 'inactive'], [name: 'tamper', value: 'clear']] && !jobs.containsKey('motionTamperClear')
    driver.zwaveEvent(makeReport('notificationv3.NotificationReport', [notificationType: 7, event: 0, eventParameter: [(short) 3]]))
    assert events.takeRight(2) == [[name: 'motion', value: 'inactive'], [name: 'tamper', value: 'clear']]

    // Observed Hubitat Z-Wave JS frame shape.
    int invalid = binding.state.diagnosticCounters?.invalid ?: 0
    int unsupportedBefore = binding.state.diagnosticCounters?.unsupported ?: 0
    def moved = '{"cmd":5,"cc":113,"ep":0,"values":[{"notificationEvent":{"event":9,"eventLabel":"Tampering, product moved","label":"Home Security","type":7}}]}'
    driver.parse(moved)
    assert events.last() == [name: 'tamper', value: 'detected']
    assert jobs.motionTamperClear == 10
    binding.settings.tamperClearSeconds = 120
    driver.parse(moved)
    assert jobs.motionTamperClear == 120
    driver.motionTamperClear()
    assert events.last() == [name: 'tamper', value: 'clear']
    assert !events.any { it.name == 'acceleration' }
    assert (binding.state.diagnosticCounters?.invalid ?: 0) == invalid
    assert (binding.state.diagnosticCounters?.unsupported ?: 0) == unsupportedBefore
    binding.settings.tamperClearSeconds = 5
    driver.zwaveEvent(makeReport('notificationv3.NotificationReport', [notificationType: 7, event: 9]))
    assert events.last() == [name: 'tamper', value: 'detected'] && jobs.motionTamperClear == 10
    assert binding.state.diagnosticCounters.invalid == invalid + 1
    binding.settings.remove('tamperClearSeconds')
    driver.zwaveEvent(makeReport('notificationv3.NotificationReport', [notificationType: 7, event: 0, eventParameter: [(short) 9]]))
    assert events.takeRight(2) == [[name: 'motion', value: 'inactive'], [name: 'tamper', value: 'clear']] && !jobs.containsKey('motionTamperClear')
    before = events.size()
    driver.parse('{"cmd":5,"cc":113,"ep":0,"values":[{"notificationEvent":{"event":5,"eventLabel":"Heartbeat","label":"System","type":9}}]}')
    assert binding.state.diagnosticCounters.unsupported == unsupportedBefore + 1
    driver.parse('{"cmd":5,"cc":113,"ep":0,"values":[{"notificationEvent":{"event":9,"type":7,"extra":1}}]}')
    driver.parse('{"cmd":5,"cc":113,"ep":0,"values":[{"notificationEvent":{"event":"9","type":7}}]}')
    driver.parse('{"cmd":3,"cc":48,"ep":0,"values":[{"notificationEvent":{"event":9,"type":7}}]}')
    assert binding.state.diagnosticCounters.invalid == invalid + 4
    assert events.size() == before && !jobs.containsKey('motionTamperClear')
    int motionEvents = events.count { it.name == 'motion' }
    int unsupportedCover = binding.state.diagnosticCounters?.unsupported ?: 0
    before = events.size()
    def coverStatus = [cc: 113, cmd: 5, ep: 0, values: [
        [commandClass: 113, endpoint: 0, property: 'alarmType', newValue: 0],
        [commandClass: 113, endpoint: 0, property: 'alarmLevel', newValue: 0],
        [commandClass: 113, endpoint: 0, property: 'Home Security', propertyKey: 'Cover status',
         metadata: [ccSpecific: [notificationType: 7]], newValue: 3]]]
    driver.parse(groovy.json.JsonOutput.toJson(coverStatus))
    assert events.size() == before + 1
    assert events.last() == [name: 'tamper', value: 'detected'] && jobs.motionTamperClear == 10
    assert (binding.state.diagnosticCounters?.unsupported ?: 0) == unsupportedCover
    coverStatus.values.last().newValue = 0
    driver.parse(groovy.json.JsonOutput.toJson(coverStatus))
    assert events.last() == [name: 'tamper', value: 'clear'] && !jobs.containsKey('motionTamperClear')
    assert events.count { it.name == 'motion' } == motionEvents
    before = events.size()
    [1, 8, 9, 255, '3', 3.5].each { value ->
        coverStatus.values.last().newValue = value
        driver.parse(groovy.json.JsonOutput.toJson(coverStatus))
    }
    coverStatus.values.last().newValue = 3
    coverStatus.values.last().metadata.ccSpecific.notificationType = 6
    driver.parse(groovy.json.JsonOutput.toJson(coverStatus))
    coverStatus.values.last().metadata.ccSpecific.notificationType = 7
    coverStatus.values.last().endpoint = 1
    driver.parse(groovy.json.JsonOutput.toJson(coverStatus))
    coverStatus.values.last().endpoint = 0
    coverStatus.ep = 1
    driver.parse(groovy.json.JsonOutput.toJson(coverStatus))
    assert events.size() == before && !jobs.containsKey('motionTamperClear')
    [[type: 1, scale: 0, value: 15.7, name: 'temperature', unit: 'C'],
     [type: 1, scale: 1, value: 60.26, name: 'temperature', unit: 'F'],
     [type: 3, scale: 1, value: 0, name: 'illuminance', unit: 'lx'],
     [type: 5, scale: 0, value: 46, name: 'humidity', unit: '%'],
     [type: 27, scale: 0, value: 0, name: 'ultravioletIndex', unit: '']].each { sensor ->
        driver.zwaveEvent(makeReport('sensormultilevelv5.SensorMultilevelReport',
            [sensorType: sensor.type, scale: sensor.scale, scaledSensorValue: sensor.value]))
        assert events.last() == [name: sensor.name, value: sensor.value, unit: sensor.unit]
    }
    before = events.size()
    [[sensorType: 5, scale: 0, scaledSensorValue: 101],
     [sensorType: 3, scale: 0, scaledSensorValue: 50],
     [sensorType: 27, scale: 0, scaledSensorValue: -1],
     [sensorType: 1, scale: 0, scaledSensorValue: Double.NaN],
     [sensorType: 1, scale: 0, scaledSensorValue: Double.POSITIVE_INFINITY]].each {
        driver.zwaveEvent(makeReport('sensormultilevelv5.SensorMultilevelReport', it))
    }
    assert events.size() == before
    driver.zwaveEvent(makeReport('batteryv1.BatteryReport', [batteryLevel: 100]))
    assert events.last() == [name: 'battery', value: 100, unit: '%']
    int batteryPercentages = events.count { it.name == 'battery' }
    driver.zwaveEvent(makeReport('batteryv1.BatteryReport', [batteryLevel: 255]))
    assert events.last() == [name: 'batteryReportValue', value: 255]
    assert events.count { it.name == 'battery' } == batteryPercentages
    before = events.size()
    [-1, 101, null].each { value ->
        driver.zwaveEvent(makeReport('batteryv1.BatteryReport', [batteryLevel: value]))
    }
    driver.parse('{"cc":128,"cmd":3,"ep":0,"values":[{"commandClass":128,"endpoint":0,"property":"level","newValue":1.5}]}')
    assert events.size() == before
    assert !events.any { it.name == 'powerSource' }
    assert diagnosticEvents.findAll { it.name == 'refreshStatus' }.last().value.startsWith('Complete:')

    driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"commandClass":49,"endpoint":0,"property":"Air temperature","metadata":{"ccSpecific":{"sensorType":1,"scale":0}},"newValue":16.5}]}')
    assert events.last() == [name: 'temperature', value: 16.5, unit: 'C']
    driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"commandClass":48,"endpoint":0,"property":"Motion","metadata":{"ccSpecific":{"sensorType":12}},"newValue":true}]}')
    assert events.last() == [name: 'motion', value: 'active']
    before = events.size()
    driver.parse(moved)
    driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"Home Security","propertyKey":"Motion sensor status","newValue":0}]}')
    assert events.takeRight(2) == [[name: 'motion', value: 'inactive'], [name: 'tamper', value: 'clear']] && !jobs.containsKey('motionTamperClear')
    driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"request":{"methodName":"get","nodeId":209,"args":[12]},"response":true}]}')
    assert events.last() == [name: 'motion', value: 'active']
    driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":209,"args":[5]},"response":{"scale":{"key":0},"value":42}}]}')
    assert events.last() == [name: 'humidity', value: 42, unit: '%']
    before = events.size()
    driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"request":{"methodName":"get","nodeId":209,"args":[10]},"response":true}]}')
    driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"commandClass":48,"endpoint":0,"metadata":{"ccSpecific":"invalid"},"newValue":true}]}')
    [1.5, 4294967297L].each { invalidType ->
        driver.parse(groovy.json.JsonOutput.toJson([cc: 49, cmd: 5, ep: 0, values: [
            [commandClass: 49, endpoint: 0, metadata: [ccSpecific: [sensorType: invalidType, scale: 0]], newValue: 20]]]))
    }
    driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"commandClass":49,"endpoint":0,"metadata":{"ccSpecific":{"sensorType":1,"scale":0.5}},"newValue":20}]}')
    assert events.size() == before
    before = events.size()
    driver.parse('{"cc":48,"cmd":3,"ep":1,"values":[{"commandClass":48,"endpoint":1,"property":"Motion","newValue":true}]}')
    assert events.size() == before
    // Observed legacy alarm and Get response shapes.
    int unsupported = binding.state.diagnosticCounters?.unsupported ?: 0
    driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"alarmType","newValue":0}]}')
    driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"alarmLevel","newValue":0}]}')
    def legacy = new groovy.json.JsonSlurper().parseText(diagnosticEvents.findAll { it.name == 'legacyAlarmObservations' }.last().value)
    assert legacy['0'].alarmType.value == 0 && legacy['0'].alarmLevel.value == 0
    driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":209,"args":[1,0]},"response":15.3}]}')
    assert events.size() == before
    assert (binding.state.diagnosticCounters?.unsupported ?: 0) == unsupported
    driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"commandClass":48,"endpoint":0,"property":"Any","metadata":{"ccSpecific":{"sensorType":255}},"newValue":true}]}')
    if (generation == 6) {
        assert events.last() == [name: 'motion', value: 'active']
        driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"commandClass":48,"endpoint":0,"property":"Any","metadata":{"ccSpecific":{"sensorType":255}},"newValue":false}]}')
        assert events.last() == [name: 'motion', value: 'inactive']
        // Hubitat forwards the V1 Get response without ccSpecific metadata.
        int beforeBare = events.size()
        binding.state.motionRecoveryPending = 1795200000000L + 30000L
        driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"commandClass":48,"endpoint":0,"property":"Any","newValue":true}]}')
        assert events.size() == beforeBare + 1 && events.last() == [name: 'motion', value: 'active']
        assert !binding.state.containsKey('motionRecoveryPending')
        int unsupportedBare = binding.state.diagnosticCounters?.unsupported ?: 0
        driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"commandClass":48,"endpoint":0,"property":"Any","metadata":{"ccSpecific":{"sensorType":1}},"newValue":false}]}')
        driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"commandClass":48,"endpoint":0,"property":"Any","newValue":1}]}')
        driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"commandClass":48,"endpoint":0,"property":"Motion","newValue":false}]}')
        assert events.last() == [name: 'motion', value: 'active']
        assert (binding.state.diagnosticCounters?.unsupported ?: 0) == unsupportedBare + 3
    } else {
        driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"commandClass":48,"endpoint":0,"property":"Any","newValue":true}]}')
        assert events.size() == before
    }
    before = events.size()
    def wakeIntervalUpdate = { value, endpoint, propertyKey ->
        groovy.json.JsonOutput.toJson([cc: 132, cmd: 6, ep: endpoint, values: [
            [commandClass: 132, endpoint: endpoint, property: 'wakeUpInterval',
             propertyKey: propertyKey, newValue: value]]])
    }
    int unsupportedWake = binding.state.diagnosticCounters?.unsupported ?: 0
    int invalidWake = binding.state.diagnosticCounters?.invalid ?: 0
    int sendsBeforeWake = hubCommands.size()
    def jobsBeforeWake = jobs.clone()
    long pendingBeforeWake = 1795200030000L
    binding.state.motionRecoveryPending = pendingBeforeWake
    driver.parse(wakeIntervalUpdate(3600, 0, null))
    assert (binding.state.diagnosticCounters?.unsupported ?: 0) == unsupportedWake + (generation == 6 ? 0 : 1)
    if (generation == 6) {
        [wakeIntervalUpdate(0x1000000, 0, null), wakeIntervalUpdate(3600, 1, null),
         wakeIntervalUpdate(3600, 0, 'other')].each { driver.parse(it) }
        assert (binding.state.diagnosticCounters?.invalid ?: 0) == invalidWake + 3
    }
    assert events.size() == before && hubCommands.size() == sendsBeforeWake && jobs == jobsBeforeWake
    assert binding.state.remove('motionRecoveryPending') == pendingBeforeWake
    assert debugLogs.isEmpty()
    binding.state.diagnosticDebugUntil = 1795200000000L + 1
    driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"other","newValue":7}]}')
    driver.parse('{"cc":48,"cmd":2,"ep":0,"values":[{"request":{"methodName":"get","nodeId":209,"args":[]},"response":null}]}')
    driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"endpoint":0,"property":"private/secret","newValue":{"text":"x/y"}}]}')
    driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"commandClass":113,"property":"Home Security","propertyKey":"private/secret","value":"x/y"}]}')
    assert debugLogs == [
        'Unhandled Aeotec JS update: cc=113, cmd=5, ep=0, {"property":"other","propertyKey":null,"ccSpecific":null,"newValue":7}',
        'Unhandled Aeotec JS Get: cc=48, cmd=2, ep=0, {"method":"get","args":[],"response":null}',
        'Unhandled Aeotec JS update: cc=113, cmd=5, ep=0, {"property":"other","propertyKey":null,"ccSpecific":null,"newValue":{"text":"other"}}',
        'Rejected JS value entry: cc=113, cmd=5, ep=0, {"keys":["commandClass","property","propertyKey","value"],"endpoint":null,"commandClass":113,"property":"Home Security","propertyKey":"other","newValue":"absent","value":"string"}']
    binding.state.remove('diagnosticDebugUntil')
    debugLogs.clear()
    assert events.size() == before

    // Power Management mains events (observed on a USB-powered MultiSensor 7) are recorded only.
    def mainsUpdate = { value ->
        groovy.json.JsonOutput.toJson([cc: 113, cmd: 5, ep: 0, values: [
            [commandClass: 113, endpoint: 0, property: 'Power Management', propertyKey: 'Mains status',
             metadata: [ccSpecific: [notificationType: 8]], newValue: value]]])
    }
    int unsupportedMains = binding.state.diagnosticCounters?.unsupported ?: 0
    int invalidMains = binding.state.diagnosticCounters?.invalid ?: 0
    def powerBefore = events.findAll { it.name == 'powerSource' }
    int sendsBeforeMains = hubCommands.size()
    driver.parse(mainsUpdate(2))
    if (generation == 7) {
        assert events.last().subMap(['name', 'value']) == [name: 'mainsStatus', value: 'disconnected']
        driver.parse(mainsUpdate(3))
        assert events.last().subMap(['name', 'value']) == [name: 'mainsStatus', value: 'reconnected']
        driver.parse('{"cc":113,"cmd":5,"ep":0,"values":[{"notificationEvent":{"type":8,"event":2,"label":"Power Management","eventLabel":"AC mains disconnected"}}]}')
        assert events.last().subMap(['name', 'value']) == [name: 'mainsStatus', value: 'disconnected']
        driver.zwaveEvent(makeReport('notificationv3.NotificationReport', [notificationType: 8, event: 3]))
        assert events.last().subMap(['name', 'value']) == [name: 'mainsStatus', value: 'reconnected']
        int mainsEvents = events.size()
        driver.parse(mainsUpdate(5))
        assert events.size() == mainsEvents
        assert (binding.state.diagnosticCounters?.invalid ?: 0) == invalidMains + 1
        assert (binding.state.diagnosticCounters?.unsupported ?: 0) == unsupportedMains
    } else {
        assert events.size() == before
        assert (binding.state.diagnosticCounters?.unsupported ?: 0) == unsupportedMains + 1
    }
    assert events.findAll { it.name == 'powerSource' } == powerBefore
    assert hubCommands.size() == sendsBeforeMains
    before = events.size()
    driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":209,"args":[1,0]},"response":15.3}]}')
    driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"commandClass":49,"endpoint":0,"metadata":{"ccSpecific":{"sensorType":1,"scale":0}},"newValue":15.3}]}')
    assert debugLogs.isEmpty()
    before = events.size()
    binding.state.diagnosticDebugUntil = 1795200000000L + 1
    driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":209,"args":[1,0]},"response":15.3}]}')
    assert events.size() == before
    driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"commandClass":49,"endpoint":0,"metadata":{"ccSpecific":{"sensorType":1,"scale":0}},"newValue":15.3}]}')
    assert debugLogs.find { it == 'Temperature Get response: value=15.3, requested scale=0; reported scale unavailable.' }
    assert debugLogs.find { it == 'Temperature measurement: value=15.3, reported scale=0 (0=C, 1=F).' }
    assert events.last() == [name: 'temperature', value: 15.3, unit: 'C']
    driver.parse('{"cc":49,"cmd":5,"ep":0,"values":[{"request":{"methodName":"get","nodeId":209,"args":[1]},"response":{"scale":{"key":1},"value":59.54}}]}')
    assert debugLogs.find { it == 'Temperature Get with reported scale: value=59.54, scale=1 (0=C, 1=F).' }
    assert events.last() == [name: 'temperature', value: 59.54, unit: 'F']
    binding.state.remove('diagnosticDebugUntil')
    debugLogs.clear()
    before = events.size()
    driver.parse('{"broken')
    assert events.size() == before

    def numbers = driver.motionProfile().parameters
    // Write-only reset triggers never answer Configuration Get and must not stall Read All.
    assert numbers.intersect([100, 110, 255]).isEmpty()
    calls.clear()
    assert driver."Diag Parameter: Read All"().size() == numbers.size()
    assert calls*.args*.parameterNumber == numbers
    assert !driver."Diag Parameter: Read All"()
    numbers.each { number ->
        driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport',
            [parameterNumber: number, scaledConfigurationValue: 0]))
    }
    assert !binding.state.parametersPending
    assert !jobs.parametersReadTimeout
    assert events.findAll { it.name == 'parametersReadStatus' }.last().value.startsWith('Complete:')
    int powerParameter = generation == 6 ? 9 : 10
    driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport',
        [parameterNumber: powerParameter, scaledConfigurationValue: generation == 6 ? 0 : 1]))
    assert events.findAll { it.name == 'powerSource' }.last().value == 'dc'
    if (generation == 6) {
        int powerReports = events.count { it.name == 'powerSource' }
        int powerErrors = binding.state.diagnosticCounters?.invalid ?: 0
        driver.parse('{"cc":112,"cmd":6,"ep":0,"values":[{"request":{"methodName":"get","nodeId":120,"args":[9]},"response":2}]}')
        assert events.count { it.name == 'powerSource' } == powerReports + 1
        assert events.findAll { it.name == 'powerSource' }.last().value == 'dc'
        assert binding.state.parameterValues['9'] == 2
        assert (binding.state.diagnosticCounters?.invalid ?: 0) == powerErrors
        powerReports = events.count { it.name == 'powerSource' }
        driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport',
            [parameterNumber: 9, scaledConfigurationValue: 258]))
        assert events.count { it.name == 'powerSource' } == powerReports
    } else {
        int powerReports = events.count { it.name == 'powerSource' }
        driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport',
            [parameterNumber: 10, scaledConfigurationValue: 2]))
        assert events.count { it.name == 'powerSource' } == powerReports
    }
    driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport',
        [parameterNumber: powerParameter, scaledConfigurationValue: generation == 6 ? 256 : 0]))
    assert currentValues.powerSource == 'battery'
    calls.clear()
    driver.refresh()
    assert calls*.name.contains('batteryGet')
    assert binding.state.diagnosticRequests.refresh.expected.contains('battery')
    binding.state.diagnosticRequests.remove('refresh')
    driver.zwaveEvent(makeReport('batteryv1.BatteryReport', [batteryLevel: 90]))
    assert currentValues.battery == 90
    driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport',
        [parameterNumber: powerParameter, scaledConfigurationValue: generation == 6 ? 0 : 1]))
    assert currentValues.powerSource == 'dc' && !currentValues.containsKey('battery')
    int usbBatteryEvents = events.count { it.name == 'battery' }
    driver.zwaveEvent(makeReport('batteryv1.BatteryReport', [batteryLevel: 100]))
    assert events.count { it.name == 'battery' } == usbBatteryEvents
    assert events.last() == [name: 'batteryReportValue', value: 100]
    assert !currentValues.containsKey('battery')
    binding.state.diagnosticRequests.remove('refresh')
    calls.clear()
    driver.refresh()
    assert !calls*.name.contains('batteryGet')
    assert !binding.state.diagnosticRequests?.refresh?.expected?.contains('battery')
    currentValues.powerSource = 'mains'
    currentValues.battery = 100
    int resyncReports = binding.state.diagnosticCounters.reports
    driver.updated()
    assert currentValues.powerSource == 'dc' && !currentValues.containsKey('battery')
    assert binding.state.diagnosticCounters.reports == resyncReports
    before = events.count { it.name == 'powerSource' }
    driver.updated()
    assert events.count { it.name == 'powerSource' } == before
    driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport',
        [parameterNumber: powerParameter, scaledConfigurationValue: 4294967296L]))
    assert events.count { it.name == 'powerSource' } == before
    assert driver."Diag Parameter: Read All"()
    def lastKnown = new LinkedHashMap(binding.state.diagnosticParameterTimes)
    jobs.clear()
    calls.clear()
    driver.initialize()
    assert !binding.state.parametersPending
    assert binding.state.diagnosticParameterTimes == lastKnown
    assert calls.isEmpty() && hubCommands.isEmpty()
    assert events.findAll { it.name == 'parametersReadStatus' }.last().value.startsWith('Interrupted:')
    assert driver."Diag Parameter: Read All"().size() == numbers.size()
    assert calls*.args*.parameterNumber == numbers
    driver.parametersReadTimeout()
    assert events.last().value.startsWith('Incomplete:')

    calls.clear()
    if (generation == 6) {
        assert !driver."Diag Parameter: Set"(3,1,300)
        assert !driver."Diag Parameter: Set"(4,1,5)
        assert !driver."Diag Parameter: Set"(100,1,1)
        assert !driver."Diag Parameter: Set"(101,4,2)
        assert !driver."Diag Parameter: Set"(101,4,242)
        assert driver."Diag Parameter: Set"(101,4,224) == ['secure parameterSet','secure parameterGet']
        assert calls.first().args == [parameterNumber:101,size:4,scaledConfigurationValue:224]
        assert !driver."Diag Parameter: Set"(3,2,300)
        driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport', [parameterNumber:101,scaledConfigurationValue:224]))
        assert events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('confirmed')
        assert driver."Diag Parameter: Set"(3,2,300)
        assert calls.findAll { it.name == 'parameterSet' }.last().args.scaledConfigurationValue == 300
        driver.parameterWriteTimeout()
        assert events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('unknown')
        assert driver."Diag Parameter: Set"(202,1,-50)
        assert calls.findAll { it.name == 'parameterSet' }.last().args.scaledConfigurationValue == -50
        driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport', [parameterNumber:202,scaledConfigurationValue:206]))
        assert events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('confirmed')
    } else {
        assert !driver."Diag Parameter: Set"(2,2,30)
        assert !driver."Diag Parameter: Set"(10,1,1)
        assert !driver."Diag Parameter: Set"(4,1,12)
        assert driver."Diag Parameter: Set"(12,2,65535)
        assert calls.first().args == [parameterNumber:12,size:2,scaledConfigurationValue:-1]
        driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport', [parameterNumber:12,scaledConfigurationValue:-1]))
        assert events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('confirmed')
        assert !driver."Diag Parameter: Set"(101,1,2)
        assert driver."Diag Parameter: Set"(101,1,224)
        assert calls.findAll { it.name == 'parameterSet' }.last().args.scaledConfigurationValue == -32
        driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport', [parameterNumber:101,scaledConfigurationValue:224]))
        assert events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('confirmed')
        assert driver."Diag Parameter: Set"(101,1,0)
        driver.parameterWriteTimeout()

        calls.clear()
        long clock = 1795200000000L
        driver.metaClass.now = { -> clock }
        def parameterReport = { int parameter, value ->
            driver.zwaveEvent(makeReport('configurationv1.ConfigurationReport',
                [parameterNumber:parameter,scaledConfigurationValue:value]))
        }
        def writeStatus = { -> events.findAll { it.name == 'parameterWriteStatus' }.last().value }
        assert !driver."Diag Parameter: Set"(3,1,300)
        assert !driver."Diag Parameter: Set"(3,2,29)
        assert !driver."Diag Parameter: Set"(3,2,3601)
        assert calls.isEmpty()
        parameterReport(2,30)
        assert driver."Diag Parameter: Set"(3,2,300) == ['secure parameterGet']
        assert calls == [[name:'parameterGet',args:[parameterNumber:2]]]
        assert writeStatus().contains('no write sent')
        assert !driver."Diag Parameter: Get"(2)
        assert !driver."Diag Parameter: Read All"()
        assert !driver."Diag Parameter: Set"(101,1,224)
        parameterReport(3,300)
        assert binding.state.parameterWritePending.prerequisite == 2
        parameterReport(2,30)
        assert calls*.name == ['parameterGet','parameterSet','parameterGet']
        assert calls[1].args == [parameterNumber:3,size:2,scaledConfigurationValue:300]
        assert calls[2].args == [parameterNumber:3]
        assert hubCommands.last().commands == ['secure parameterSet','secure parameterGet']
        assert !binding.state.parameterWritePending.prerequisite
        int dispatched = hubCommands.size()
        parameterReport(2,30)
        assert hubCommands.size() == dispatched
        parameterReport(3,300)
        assert writeStatus().contains('confirmed')
        assert !binding.state.parameterWritePending && !jobs.parameterWriteTimeout
        hubCommands.clear()

        [0,29,300,301,3600,3601,-1].each { unsafe ->
            calls.clear()
            assert driver."Diag Parameter: Set"(3,2,300)
            parameterReport(2,unsafe)
            assert calls*.name == ['parameterGet']
            assert writeStatus().contains('refused')
            assert !binding.state.parameterWritePending && !jobs.parameterWriteTimeout
            assert hubCommands.isEmpty()
        }
        calls.clear()
        assert driver."Diag Parameter: Set"(3,2,3600)
        driver.parse('{"cc":112,"cmd":6,"ep":0,"values":[{"request":{"methodName":"get","nodeId":210,"args":[2]},"response":3599}]}')
        assert calls[1].args == [parameterNumber:3,size:2,scaledConfigurationValue:3600]
        driver.parse('{"cc":112,"cmd":6,"ep":0,"values":[{"request":{"methodName":"get","nodeId":210,"args":[3]},"response":3600}]}')
        assert writeStatus().contains('confirmed')
        hubCommands.clear()
        calls.clear()
        assert driver."Diag Parameter: Set"(3,2,300)
        parameterReport(2,30.5)
        parameterReport(4,5)
        assert calls*.name == ['parameterGet']
        assert binding.state.parameterWritePending.prerequisite == 2
        assert hubCommands.isEmpty()
        driver.parameterWriteTimeout()
        assert driver."Diag Parameter: Set"(3,2,300)
        parameterReport(2,30)
        driver.parameterWriteTimeout()
        assert writeStatus().contains('write result unknown')
        assert !binding.state.parameterWritePending
        hubCommands.clear()
        calls.clear()
        assert driver."Diag Parameter: Set"(3,2,300)
        driver.parameterWriteTimeout()
        parameterReport(2,30)
        assert calls*.name == ['parameterGet']
        assert writeStatus().contains('was not written')
        assert hubCommands.isEmpty()
        assert driver."Diag Parameter: Set"(3,2,300)
        clock += 30000
        parameterReport(2,30)
        assert writeStatus().contains('timed out')
        assert !binding.state.parameterWritePending && !jobs.parameterWriteTimeout
        assert hubCommands.isEmpty()

        assert driver."Diag Parameter: Set"(3,2,300)
        identifiers.MSR = '0086-0002-0064'
        driver.diagnosticParameterReport(2,30)
        assert writeStatus().contains('refused')
        assert !binding.state.parameterWritePending
        assert hubCommands.isEmpty()
        identifiers.remove('MSR')
        assert driver."Diag Parameter: Set"(3,2,300)
        driver.initialize()
        parameterReport(2,30)
        assert writeStatus().startsWith('Interrupted:')
        assert writeStatus().contains('no write sent')
        assert !binding.state.parameterWritePending && !jobs.parameterWriteTimeout
        assert hubCommands.isEmpty()
        driver.metaClass.now = { -> 1795200000000L }
    }

    def supervised = makeReport('supervisionv1.SupervisionGet', [sessionID: 5, payload: null])
    driver.zwaveEvent(supervised)
    assert calls.last().args.status == 2
    driver.zwaveEvent(makeReport('supervisionv1.SupervisionGet',
        [sessionID: 5, payload: loader.loadClass('hubitat.zwave.Command').newInstance()]))
    assert calls.last().args.status == 0
    driver.zwaveEvent(makeReport('supervisionv1.SupervisionGet', [sessionID: 5, payload: parsed.motion]))
    assert calls.last().args.status == 255
    assert hubCommands.every { it.command == 'secure supervisionReport' }
    driver.zwaveEvent(makeReport('securityv1.SecurityMessageEncapsulation', [payload: parsed.motion]))
    assert events.last() == [name: 'motion', value: 'active']

    long recoveryClock = 1795200000000L
    driver.metaClass.now = { -> recoveryClock }
    calls.clear()
    hubCommands.clear()
    jobs.clear()
    binding.settings.motionRecoveryEnabled = false
    driver.updated()
    driver.initialize()
    assert calls.isEmpty() && hubCommands.isEmpty() && !jobs.motionRecoveryCheck
    assert currentValues.motion == 'active'

    binding.settings.remove('motionRecoveryEnabled')
    currentValues.powerSource = 'dc'
    currentValues.parameter3 = '300'
    driver.updated()
    assert jobs.motionRecoveryCheck == 30
    jobs.clear()
    driver.initialize()
    assert jobs.motionRecoveryCheck == 30 && hubCommands.isEmpty()
    binding.settings.motionRecoveryEnabled = true
    driver.updated()
    assert jobs.motionRecoveryCheck == 30 && hubCommands.isEmpty()
    binding.settings.remove('motionRecoveryEnabled')
    driver.motionRecoveryCheck()
    assert calls.isEmpty()
    recoveryClock += 30000
    driver.motionRecoveryCheck()
    assert calls == [[name: 'binaryGet', args: generation == 6 ? [:] : [sensorType: 12]]]
    assert hubCommands*.command == ['secure binaryGet']
    assert jobs.motionRecoveryTimeout == 30 && currentValues.motion == 'active'
    driver.motionRecoveryCheck()
    assert hubCommands.size() == 1
    def lastMotionTime = binding.state.diagnosticReportTimes.motion
    driver.motionRecoveryTimeout()
    assert binding.state.motionRecoveryPending
    recoveryClock += 30000
    driver.motionRecoveryTimeout()
    assert currentValues.motion == 'active'
    assert binding.state.diagnosticReportTimes.motion == lastMotionTime
    assert currentValues.motionRecoveryStatus.startsWith('Unconfirmed:')
    assert warnings.last().contains('last-known state retained')
    assert jobs.motionRecoveryCheck == 600
    recoveryClock += 600000
    driver.motionRecoveryCheck()
    assert hubCommands.size() == 2
    driver.parse('{"cc":48,"cmd":3,"ep":0,"values":[{"request":{"methodName":"get","nodeId":210,"args":[12]},"response":false}]}')
    assert currentValues.motion == 'inactive'
    assert currentValues.motionRecoveryStatus.contains('Observed: motion inactive during recovery')
    assert !binding.state.motionRecoveryPending && !binding.state.motionRecoveryDue
    assert !jobs.motionRecoveryCheck && !jobs.motionRecoveryTimeout
    driver.motionRecoveryTimeout()
    assert currentValues.motion == 'inactive'

    driver.parse('motion')
    assert jobs.motionRecoveryCheck == 330
    long originalDue = binding.state.motionRecoveryDue
    recoveryClock += 120000
    driver.parse('motion')
    assert binding.state.motionRecoveryDue == originalDue + 120000
    driver.parse(moved)
    driver.zwaveEvent(makeReport('sensormultilevelv5.SensorMultilevelReport',
        [sensorType: 1, scale: 0, scaledSensorValue: 16]))
    assert binding.state.motionRecoveryDue == originalDue + 120000
    recoveryClock = originalDue
    driver.motionRecoveryCheck()
    assert hubCommands.size() == 2 && jobs.motionRecoveryCheck == 120
    recoveryClock += 120000
    driver.motionRecoveryCheck()
    assert hubCommands.size() == 3
    driver.parse('motion')
    assert !binding.state.motionRecoveryPending && !jobs.motionRecoveryTimeout
    assert jobs.motionRecoveryCheck == 330 && currentValues.motion == 'active'

    binding.state.motionRecoveryPending = recoveryClock + 30000
    jobs.motionRecoveryTimeout = 30
    jobs.unrelatedJob = 17
    calls.clear()
    driver.initialize()
    driver.initialize()
    assert calls.isEmpty() && hubCommands.size() == 3
    assert !binding.state.motionRecoveryPending && !jobs.motionRecoveryTimeout
    assert jobs.motionRecoveryCheck == 30 && jobs.unrelatedJob == 17
    recoveryClock += 30000
    driver.motionRecoveryCheck()
    assert hubCommands.size() == 4
    driver.zwaveEvent(makeReport('sensorbinaryv2.SensorBinaryReport', [sensorType: 12, sensorValue: 0]))
    assert currentValues.motion == 'inactive' && !jobs.motionRecoveryCheck

    [null, 0, 3601, 300.5, 'unknown'].each { invalidTimeout ->
        currentValues.parameter3 = invalidTimeout
        driver.updated()
        assert !jobs.motionRecoveryCheck
        assert currentValues.motionRecoveryStatus.startsWith('Blocked:')
    }
    currentValues.parameter3 = 300
    currentValues.powerSource = 'battery'
    driver.updated()
    assert !jobs.motionRecoveryCheck
    currentValues.powerSource = 'dc'
    driver.updated()
    identifiers.MSR = '0371-0002-0019'
    recoveryClock += 30000
    driver.motionRecoveryCheck()
    assert hubCommands.size() == 4 && !binding.state.motionRecoveryDue
    identifiers.remove('MSR')
    driver.updated()
    binding.settings.motionRecoveryEnabled = false
    recoveryClock += 30000
    driver.motionRecoveryCheck()
    assert hubCommands.size() == 4
    driver.updated()
    assert !jobs.motionRecoveryCheck && !jobs.motionRecoveryTimeout
    assert jobs.unrelatedJob == 17
    assert calls.every { it.name == 'binaryGet' }
    binding.settings.remove('motionRecoveryEnabled')
    driver.metaClass.now = { -> 1795200000000L }

    before = events.size()
    identifiers.MSR = '0371-0002-0019'
    calls.clear()
    assert !driver.refresh()
    assert !driver."Diag Parameter: Read All"()
    assert !driver."Diag Temperature: Get With Scale"()
    assert !driver."Diag Parameter: Set"(generation == 6 ? 3 : 4, generation == 6 ? 2 : 1, generation == 6 ? 300 : 5)
    driver.parse('motion')
    assert calls.isEmpty()
    assert events.size() == before
    identifiers.remove('MSR')
    new GroovyShell(new Binding(driver: driver)).evaluate(
        new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
    println "MultiSensor ${generation}: native/JSON motion, scoped clearing, sensor units, power, manual reads and supervision tests passed."
}
