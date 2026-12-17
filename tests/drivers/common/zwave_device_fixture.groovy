return { String path, List extraClasses, Map identifiers, Closure sourceTransform = null ->
    def loader = new GroovyClassLoader()
    [
        'package hubitat.zwave; class Command {}',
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
           }
           class HubMultiAction {
               List commands; Protocol protocol
               HubMultiAction(List commands, Protocol protocol) { this.commands=commands; this.protocol=protocol }
           }'''
    ].each { loader.parseClass(it) }
    extraClasses.each { loader.parseClass(it) }
    def events = [], calls = [], hubCommands = [], commands = [], capabilities = [], attributes = [], warnings = [], debug = [], infos = [], definitions = []
    def jobs = [:], parsed = [:], zwave = [:], settings = [:], preferences = []
    def frame = { name, args ->
        [format: { -> calls << [name: name, args: args]; name },
         getJsonCMD: { Object... values -> calls << [name: name, args: args, json: values.toList()]; name }]
    }
    zwave.configurationV1 = [configurationGet: { Map args -> frame('parameterGet', args) },
                             configurationSet: { Map args -> frame('parameterSet', args) }]
    zwave.associationV1 = [
        associationGroupingsGet: { -> frame('associationCount', [:]) },
        associationGet: { Map args -> frame('associationGet', args) },
        associationSet: { Map args -> frame('associationSet', args) },
        associationRemove: { Map args -> frame('associationRemove', args) }
    ]
    zwave.supervisionV1 = [supervisionReport: { Map args -> frame('supervisionReport', args) }]
    zwave.sensorMultilevelV5 = [
        sensorMultilevelGet: { Map args -> frame('sensorGet', args) },
        sensorMultilevelSupportedGetSensor: { -> frame('sensorSupportedGet', [:]) }
    ]
    zwave.parse = { description, versions -> parsed[description] }
    def colorUtils = [
        hsvToRGB: { List hsv ->
            float hue = hsv[0]/100, saturation = hsv[1]/100, value = hsv[2]/100
            int rgb = java.awt.Color.HSBtoRGB(hue,saturation,value)
            [(rgb >> 16)&255,(rgb >> 8)&255,rgb&255]
        },
        rgbToHSV: { List rgb ->
            def hsv = java.awt.Color.RGBtoHSB(rgb[0],rgb[1],rgb[2],null)
            hsv.collect { Math.round(it*10000)/100 }
        }
    ]
    def binding = new Binding(state: [:], settings: settings, zwave: zwave, colorUtils:colorUtils,
        device: [getDataValue: { identifiers[it] },
                 currentValue: { name, skipCache = false -> events.findAll { it.name == name }.with { it ? it.last().value : null } }],
        log: [warn: { text -> warnings << text }, error: { text -> warnings << text },
              info: { text -> infos << text }, debug: { text -> debug << text }])
    def includePaths = [
        zwaveDiagnostics: 'common/oa_zwave_diagnostics.groovy',
        zwaveVersionDiagnostics: 'common/oa_zwave_version_diagnostics.groovy',
        zwaveWakeUpDiagnostics: 'common/oa_zwave_wake_up_diagnostics.groovy',
        zwaveSensorCommon: 'common/oa_zwave_sensor_common.groovy',
        zwaveContactCommon: 'common/oa_zwave_contact_common.groovy',
        zwaveButtonCommon: 'common/oa_zwave_button_common.groovy',
        zwaveLightingCommon: 'common/oa_zwave_lighting_common.groovy',
        zwavePowerCommon: 'common/oa_zwave_power_common.groovy',
        qubinoRelayCommon: 'qubino/oa_qubino_relay_common.groovy'
    ]
    def file = new File("drivers/${path}")
    def source = file.text.replaceAll(/#include oa\.([A-Za-z0-9]+)/) { match, name ->
        assert includePaths.containsKey(name): "Unknown include ${name}"
        new File("drivers/${includePaths[name]}").text.split('\n', 2)[1]
    }
    if (sourceTransform) source = sourceTransform(source)
    def driver = new GroovyShell(loader, binding).parse(source, file.name)
    driver.metaClass.metadata = { Closure body -> body() }
    driver.metaClass.definition = { Map args, Closure body -> definitions << args; body() }
    driver.metaClass.preferences = { Closure body -> body() }
    driver.metaClass.input = { Map args -> preferences << args }
    driver.metaClass.command = { String name, List args = null -> commands << name }
    driver.metaClass.capability = { name -> capabilities << name }
    driver.metaClass.attribute = { Object... args -> attributes << args.toList() }
    driver.metaClass.sendEvent = { Map event -> events << event }
    driver.metaClass.now = { -> 1795200000000L }
    def jobData = [:]
    driver.metaClass.runIn = { seconds, handler, Map options = [:] ->
        jobs[handler] = seconds
        jobData[handler] = options.data
    }
    driver.metaClass.unschedule = { handler -> jobs.remove(handler); jobData.remove(handler) }
    driver.metaClass.zwaveSecureEncap = { String command -> "secure ${command}".toString() }
    driver.metaClass.delayBetween = { List frames, seconds -> frames }
    driver.metaClass.sendHubCommand = { command -> hubCommands << command }
    driver.run()
    assert capabilities.contains('Initialize')
    driver.initialize()
    assert calls.isEmpty() && hubCommands.isEmpty() && events.isEmpty()
    assert definitions.every { it.singleThreaded == true }
    assert commands.containsAll(['Diag Logging: Start','Diag Logging: Stop','Diag Counters: Reset Unsupported','Diag System: Get Version',
        'Diag Parameter: Read All','Diag Parameter: Get','Diag Parameter: Set',
        'Diag Association: Count','Diag Association: Read','Diag Association: Add','Diag Association: Remove'])
    def report = { String name, Map fields ->
        def value = loader.loadClass("hubitat.zwave.commands.${name}").newInstance()
        fields.each { key, entry -> value."${key}" = entry }
        value
    }
    [driver: driver, events: events, calls: calls, commands: commands, capabilities: capabilities, attributes: attributes,
     warnings: warnings, debug: debug, infos: infos, definitions: definitions, jobs: jobs, jobData: jobData,
     parsed: parsed, zwave: zwave, frame: frame,
     report: report, state: binding.state, settings:settings, preferences:preferences, hubCommands: hubCommands, loader: loader]
}
