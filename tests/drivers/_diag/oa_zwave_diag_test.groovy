// Run with: groovy tests/drivers/_diag/oa_zwave_diag_test.groovy
import groovy.json.JsonOutput
import groovy.json.JsonSlurper

def messages = []
def binding = new Binding(settings: [:], state: [:], log: [
    info: { value -> messages << [level: "info", text: value.toString()] },
    warn: { value -> messages << [level: "warn", text: value.toString()] },
    error: { value -> messages << [level: "error", text: value.toString()] }
])
def identifiers = [:]
binding.setVariable('device', [getDataValue: { String key -> identifiers[key] }])
def driverFile = new File("drivers/_diag/oa_zwave_diag.groovy")
def loader = new GroovyClassLoader()
loader.parseClass('''
    package hubitat.device
    enum Protocol { ZWAVE }
    class HubMultiAction {
        List commands
        Protocol protocol
        HubMultiAction(List commands, Protocol protocol) {
            this.commands = commands
            this.protocol = protocol
        }
    }
''')
def source = driverFile.text
['zwaveDiagnostics':'oa_zwave_diagnostics.groovy',
 'zwaveVersionDiagnostics':'oa_zwave_version_diagnostics.groovy'].each { name, file ->
    source = source.replace("#include oa.${name}", new File("drivers/common/${file}").text.split('\n', 2)[1])
}
def driver = new GroovyShell(loader, binding).parse(source, driverFile.name)
def preferences = []
def commands = []
def attributes = [:]
def capabilities = []
def events = []
def diagnosticEvents = []
driver.metaClass.metadata = { Closure body -> body() }
driver.metaClass.definition = { Map args, Closure body ->
    assert args == [name:'oa@zwave-diagnostic', namespace:'local.diagnostics', author:'Local', singleThreaded:true]
    body()
}
driver.metaClass.command = { Object... args -> commands << args.toList() }
driver.metaClass.capability = { name -> capabilities << name }
driver.metaClass.attribute = { String name, String type, List values = [] -> attributes[name] = type }
driver.metaClass.sendEvent = { Map event ->
    diagnosticEvents << event
    if (!(event.name in driver.diagnosticAttributeNames())) events << event
}
driver.metaClass.now = { -> 1795200000000L }
driver.metaClass.preferences = { Closure body -> body() }
driver.metaClass.input = { Map args -> preferences << args }
driver.run()
assert capabilities == ['Initialize']
assert preferences == [
    [name: "enableRawLogging", type: "bool", title: "Enable raw logging", defaultValue: false],
    [name: "enableJsonLogging", type: "bool", title: "Enable JSON logging", defaultValue: false]
]
assert commands.collect { it[0] }.sort() == [
    "Association: Report", "Color: Get", "Color: Set RGB", "Color: Set White", "Group Association: Count", "Group Association: Get",
    "Color: Set Animation Mode", "Color: Set Strobe", "Color: Set Blink Colors", "Color: Set Dimming Ramp",
    "Color: Set Warm White Calibration", "Color: Set Cold White Calibration",
    "Group: Get Info", "Parameter: Get", "Version Info", "System: Refresh",
    "Switch: On", "Switch: Off", "Diag Parameter: Read All", "Diag Parameter: Get", "Diag Parameter: Set",
    "Diag Association: Count", "Diag Association: Read", "Diag Association: Add", "Diag Association: Remove",
    "Diag Logging: Start", "Diag Logging: Stop", "Diag Counters: Reset Unsupported", "Diag System: Get Version"
].sort()

def parseResponse = { String method, int cc, int cmd, List args, response ->
    messages.clear()
    driver.parse(JsonOutput.toJson([
        cc: cc, cmd: cmd, ep: 0,
        values: [[request: [methodName: method, nodeId: 26, args: args], response: response]]
    ]))
    def prefix = [
        get: "Version Info", getGroupCount: "Association Group Count",
        getGroup: "Association Group", getGroupName: "Association Group Name",
        getGroupInfo: "Association Group Info", getCommands: "Association Commands",
        removeNodeIds: "Association Removal", addNodeIds: "Association Addition"
    ][method] + " (j): "
    def line = messages.find { it.text.startsWith(prefix) }
    line ? new JsonSlurper().parseText(line.text.substring(prefix.size())) : null
}
def assertReadable = { String jsonPrefix, String expected ->
    int index = messages.findIndexOf { it.text.startsWith(jsonPrefix) }
    assert index >= 0
    def humanPrefix = jsonPrefix.replace(" (j): ", ": ")
    assert messages[index + 1] == [level: "info", text: "${humanPrefix}${expected}".toString()]
}

def versionRequestArgs
binding.setVariable("zwave", [versionV1: [versionGet: { ->
    [getJsonCMD: { cc, method, args, cmd ->
        versionRequestArgs = [cc, method, args, cmd]
        "version request"
    }]
}]])
driver.metaClass.zwaveSecureEncap = { request -> "encapsulated ${request}" }
assert driver."Version Info"() == "encapsulated version request"
assert versionRequestArgs == [0x86, "get", [], 0x12]

def groupInfoRequests = []
def makeGroupInfoCommand = { String kind -> { Map args ->
    groupInfoRequests << [kind: kind, args: args]
    [getJsonCMD: { cc, method, jsonArgs, cmd -> method }]
} }
binding.setVariable("zwave", [associationGrpInfoV1: [
    associationGroupNameGet: makeGroupInfoCommand("name"),
    associationGroupInfoGet: makeGroupInfoCommand("info"),
    associationGroupCommandListGet: makeGroupInfoCommand("commands")
]])
driver.metaClass.delayBetween = { values, delay -> assert delay == 1000; values }
assert driver."Group: Get Info"(1) == [
    "encapsulated getGroupName", "encapsulated getGroupInfo", "encapsulated getCommands"
]
assert groupInfoRequests.collect { it.kind } == ["name", "info", "commands"]
assert groupInfoRequests.every { it.args.groupingIdentifier == 1 }

def version = [libraryType: 3, protocolVersion: "7.18", firmwareVersions: ["1.13", "2.0"], hardwareVersion: 1]
assert parseResponse("get", 134, 18, [], version) == null
assert messages.any { it.text.startsWith("Version Info: ") }
assert !messages.any { it.text.contains(" (j): ") }
binding.settings.enableRawLogging = true
assert parseResponse("addNodeIds", 133, 0, [1, 26], [status: 2]) == null
assert messages.any { it.text.startsWith("Raw Z-Wave response: ") }
assert messages.any { it.text.startsWith("Association Addition: ") }
assert messages.any { it.level == "warn" && it.text.contains("not a membership read-back") }
assert !messages.any { it.text.contains(" (j): ") }
binding.settings.enableRawLogging = false
binding.settings.enableJsonLogging = true
assert parseResponse("get", 134, 18, [], version) ==
    [operation: "get", sourceNodeId: 26, endpoint: 0, version: version]
assertReadable("Version Info (j): ", "node: 26, endpoint: 0, firmware version(s): 1.13 / 2.0, protocol version: 7.18, hardware: 1, library type: Enhanced Slave (3)")
assert !messages.any { it.text.startsWith("Raw Z-Wave response: ") }
assert parseResponse("get", 134, 18, [], [libraryType: 0, protocolVersion: "1.0", firmwareVersions: ["1.0"]]).version.libraryType == 0
assertReadable("Version Info (j): ", "node: 26, endpoint: 0, firmware version(s): 1.0, protocol version: 1.0, hardware: unknown, library type: Unknown (0)")
assert parseResponse("get", 134, 18, [], [libraryType: 42, protocolVersion: "1.0", firmwareVersions: ["1.0"]]).version.libraryType == 42
assertReadable("Version Info (j): ", "node: 26, endpoint: 0, firmware version(s): 1.0, protocol version: 1.0, hardware: unknown, library type: Unrecognized (42)")

def updates = [
    [property: "libraryType", newValue: 3, value: 3, prevValue: 3, ts: 1794778283837],
    [property: "protocolVersion", newValue: "4.38", value: "4.38", prevValue: "4.38", ts: 1794778283837],
    [property: "firmwareVersions", newValue: ["2.5"], value: ["2.5"], prevValue: ["2.5"], ts: 1794778283834],
    [property: "hardwareVersion", newValue: 1, value: 1, prevValue: 1, ts: 1794778283821]
]
def versionEvents = updates.collect { update ->
    update + [commandClass: 134, endpoint: 0, propertyName: update.property, ccVersion: 2]
}
messages.clear()
driver.parse(JsonOutput.toJson([cc: 134, cmd: 18, ep: 0, values: versionEvents]))
assert messages == []

binding.settings.enableRawLogging = true
messages.clear()
driver.parse(JsonOutput.toJson([cc: 134, cmd: 18, ep: 0, values: versionEvents]))
assert messages.any { it.text.startsWith("Raw Z-Wave response: ") }
assert messages.size() == 1
binding.settings.enableRawLogging = false

messages.clear()
def badVersionEvents = [
    versionEvents[0] + [endpoint: 1],
    versionEvents[1] + [propertyName: "other"],
    versionEvents[2] + [newValue: "2.5"],
    versionEvents[3] + [request: "invalid"]
]
driver.parse(JsonOutput.toJson([cc: 134, cmd: 18, ep: 0, values: badVersionEvents]))
assert !messages.any { it.text.contains("no request context") }
assert messages.count { it.level == "warn" && it.text.contains("Invalid Z-Wave request context") } == 1
assert !messages.any { it.text.startsWith("Version Updates (j): ") }

binding.settings.enableRawLogging = true
messages.clear()
driver.parse(JsonOutput.toJson([cc: 134, cmd: 18, ep: 0, values: badVersionEvents + [[request: null], "invalid"]]))
assert messages.count { it.level == "warn" && it.text.contains("no request context") } == 4
assert messages.any { it.level == "warn" && it.text.contains("Invalid Z-Wave request context") }
assert messages.any { it.level == "warn" && it.text.contains("Invalid Z-Wave value entry") }
binding.settings.enableRawLogging = false
messages.clear()
driver.parse(JsonOutput.toJson([cc: 134, cmd: 18, ep: 0, values: [[request: null], "invalid"]]))
assert !messages.any { it.text.contains("no request context") }
assert messages.any { it.level == "warn" && it.text.contains("Invalid Z-Wave value entry") }

messages.clear()
def versionResponse = [request: [methodName: "get", nodeId: 26, args: []], response: version]
driver.parse(JsonOutput.toJson([cc: 134, cmd: 18, ep: 0, values: versionEvents + [versionResponse]]))
assert messages.size() == 2
assertReadable("Version Info (j): ", "node: 26, endpoint: 0, firmware version(s): 1.13 / 2.0, protocol version: 7.18, hardware: 1, library type: Enhanced Slave (3)")

assert parseResponse("getGroupCount", 133, 6, [], 1) ==
    [operation: "getGroupCount", sourceNodeId: 26, endpoint: 0, groupCount: 1]
assertReadable("Association Group Count (j): ", "node: 26, endpoint: 0, association group count: 1")
assert parseResponse("getGroupCount", 133, 6, [], 0).groupCount == 0
assert parseResponse("getGroup", 133, 3, [2], [maxNodes: 1, nodeIds: [1]]) ==
    [operation: "getGroup", sourceNodeId: 26, endpoint: 0, requestedGroup: 2,
     reportedGroup: null, groupIdentity: "unverified",
     membership: [maxNodes: 1, nodeIds: [1]]]
assertReadable("Association Group (j): ", "node: 26, endpoint: 0, requested group: 2, reported group: unknown, group identity: unverified, max nodes: 1, node IDs: [1]")
assert !messages.any { it.level == "warn" }
assert parseResponse("getGroup", 133, 3, [2], [maxNodes: 1, nodeIds: []]).membership.nodeIds == []
assert messages.any { it.text.contains("node IDs: []") }
assert parseResponse("getGroupName", 89, 2, [1], "Lifeline").name == "Lifeline"
assertReadable("Association Group Name (j): ", "node: 26, endpoint: 0, requested group: 1, name: Lifeline")
assert parseResponse("getGroupInfo", 89, 4, [1], [eventCode: 0, hasDynamicInfo: false, mode: 0, profile: 1]).information.profile == 1
assertReadable("Association Group Info (j): ", "node: 26, endpoint: 0, requested group: 1, eventCode: 0, hasDynamicInfo: false, mode: 0, profile: 1")
assert parseResponse("getCommands", 89, 6, [1], ["32": [3], "90": [1]]).commands == ["32": [3], "90": [1]]
assertReadable("Association Commands (j): ", "node: 26, endpoint: 0, requested group: 1, commands by class: [32:[3], 90:[1]]")
assert parseResponse("removeNodeIds", 133, 0, [[groupId: 2, nodeIds: [1]]], [status: 2]).verification == "required"
assertReadable("Association Removal (j): ", "removal request: [[groupId:2, nodeIds:[1]]], response: [status:2], verification: required (not a membership read-back)")
assert messages.any { it.level == "warn" && it.text.contains("not a membership read-back") }
assert parseResponse("removeNodeIds", 133, 0, [[groupId: 2]], [status: 2]).requestArguments == [[groupId: 2]]
assert messages.any { it.level == "warn" && it.text.contains("not a membership read-back") }
assert parseResponse("addNodeIds", 133, 0, [1, 26], [status: 2]).verification == "required"
assertReadable("Association Addition (j): ", "addition request: [1, 26], response: [status:2], verification: required (not a membership read-back)")
assert messages.any { it.level == "warn" && it.text.contains("not a membership read-back") }

[
    ["getGroupCount", 133, 6, [], null],
    ["getGroupCount", 133, 6, [], [status: 2]],
    ["getGroup", 133, 3, [2], [maxNodes: 1]],
    ["getGroup", 133, 3, [], [maxNodes: 1, nodeIds: []]],
    ["getGroup", 133, 6, [2], [maxNodes: 1, nodeIds: []]],
    ["getGroupInfo", 89, 4, [1], [status: 2]],
    ["getCommands", 89, 6, [1], [status: 2]],
    ["get", 134, 18, [], null],
    ["get", 134, 18, [], [status: 2]],
    ["get", 134, 18, [], [libraryType: 3, protocolVersion: "7.18", firmwareVersions: []]],
    ["get", 134, 18, [], [libraryType: 3, protocolVersion: "7.18", firmwareVersions: ["1.13"], hardwareVersion: "1"]],
    ["get", 134, 19, [], [libraryType: 3, protocolVersion: "7.18", firmwareVersions: ["1.13"]]]
].each { method, cc, cmd, args, response ->
    assert parseResponse(method, cc, cmd, args, response) == null
    assert messages.any { it.level == "warn" }
    assert !messages.any { it.text.startsWith("Raw Z-Wave response: ") }
}

messages.clear()
driver.parse("not JSON")
assert messages.any { it.level == "warn" }
assert !messages.any { it.text.contains("not JSON") }

binding.settings.enableRawLogging = true
assert parseResponse("getGroupCount", 133, 6, [], 1).groupCount == 1
assert messages.any { it.text.startsWith("Raw Z-Wave response: ") }
assertReadable("Association Group Count (j): ", "node: 26, endpoint: 0, association group count: 1")
messages.clear()
driver.parse("not JSON")
assert messages.any { it.text == "Raw Z-Wave response: not JSON" }
assert messages.any { it.level == "warn" }
binding.settings.enableRawLogging = false
assert parseResponse("getGroupCount", 133, 6, [], 1).groupCount == 1
assert !messages.any { it.text.startsWith("Raw Z-Wave response: ") }

messages.clear()
driver.parse('{"cc":133,"cmd":6,"ep":0,"values":[]}')
assert messages.any { it.level == "warn" && it.text.contains("no values") }

messages.clear()
driver.parse('{"cc":133,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getGroupCount","nodeId":26,"args":[]},"response":1},{"request":{"methodName":"getGroupCount","nodeId":26,"args":[]},"response":2}]}')
assert messages.count { it.text.startsWith("Association Group Count (j): ") } == 2

def groupRequests = []
def dispatched = []
def scheduled = []
def cancelled = []
binding.setVariable("zwave", [associationV1: [
    associationGroupingsGet: { ->
        [getJsonCMD: { cc, method, args, cmd ->
            assert [cc, method, args, cmd] == [0x85, "getGroupCount", [], 0x06]
            "group count request"
        }]
    },
    associationGet: { Map args ->
        def group = args.groupingIdentifier
        groupRequests << group
        [getJsonCMD: { cc, method, jsonArgs, cmd ->
            assert [cc, method, jsonArgs, cmd] == [0x85, "getGroup", [group], 0x03]
            "group ${group} request".toString()
        }]
    }
]])
driver.metaClass.runIn = { seconds, method -> scheduled << [seconds, method] }
driver.metaClass.unschedule = { method -> cancelled << method }
driver.metaClass.delayBetween = { values, delay -> assert delay == 1000; values }
driver.metaClass.sendHubCommand = { action -> dispatched << action }

assert driver."Group Association: Count"() == "encapsulated group count request"
assert driver."Group Association: Get"(1) == "encapsulated group 1 request"
groupRequests.clear()
assert driver."Association: Report"() == "encapsulated group count request"
assert binding.state.associationsReportPending
assert scheduled[-1] == [30, "associationsReportCountTimeout"]
assert driver.getAssociationsReport() == null
assert driver.getAssociationGroupCount() == null
assert parseResponse("getGroupCount", 133, 6, [], 1).groupCount == 1
assert !binding.state.associationsReportPending
assert cancelled[-1] == "associationsReportCountTimeout"
assert groupRequests == [1]
assert dispatched[-1].commands == ["encapsulated group 1 request"]
assert dispatched[-1].protocol.toString() == "ZWAVE"

groupRequests.clear()
dispatched.clear()
assert driver.getAssociationsReport() == "encapsulated group count request"
assert parseResponse("getGroupCount", 133, 6, [], 3).groupCount == 3
assert groupRequests == [1, 2, 3]
assert dispatched[-1].commands == [
    "encapsulated group 1 request", "encapsulated group 2 request", "encapsulated group 3 request"
]
driver.parse('{"cc":133,"cmd":6,"ep":0,"values":[{"request":{"methodName":"getGroupCount","nodeId":26,"args":[]},"response":3}]}')
assert dispatched.size() == 1

groupRequests.clear()
dispatched.clear()
driver.getAssociationsReport()
assert parseResponse("getGroupCount", 133, 6, [], 0).groupCount == 0
assert messages.any { it.text.contains("reported no groups") }
assert groupRequests.isEmpty() && dispatched.isEmpty()

[-1, 1.5, 256].each { invalid ->
    driver.getAssociationsReport()
    parseResponse("getGroupCount", 133, 6, [], invalid)
    assert messages.any { it.level == "error" && it.text.contains("invalid group count") }
    assert !binding.state.associationsReportPending
    assert groupRequests.isEmpty() && dispatched.isEmpty()
}
driver.getAssociationsReport()
assert parseResponse("getGroupCount", 133, 6, [], 255).groupCount == 255
assert groupRequests == (1..255).toList()
assert dispatched[-1].commands.size() == 255
groupRequests.clear()
dispatched.clear()

driver.getAssociationsReport()
driver.parse('{"cc":133,"cmd":6,"ep":1,"values":[{"request":{"methodName":"getGroupCount","nodeId":26,"args":[]},"response":2}]}')
assert binding.state.associationsReportPending
assert groupRequests.isEmpty() && dispatched.isEmpty()
assert parseResponse("getGroupCount", 133, 6, [], null) == null
assert binding.state.associationsReportPending
messages.clear()
driver.associationsReportCountTimeout()
assert !binding.state.associationsReportPending
assert messages.any { it.level == "warn" && it.text.contains("no valid group count") }
parseResponse("getGroupCount", 133, 6, [], 2)
assert groupRequests.isEmpty() && dispatched.isEmpty()

def associationCalls = []
binding.setVariable("zwave", [associationV1: [
    associationSet: { Map args ->
        associationCalls << args
        [getJsonCMD: { cc, method, jsonArgs -> "association addition request" }]
    },
    associationRemove: { Map args ->
        associationCalls << args
        [getJsonCMD: { cc, method, jsonArgs -> "association removal request" }]
    }
]])
assert !driver."Diag Association: Add"(1, 26)
assert associationCalls.isEmpty()
identifiers.MSR = '0371-0003-0002'
assert driver."Diag Association: Add"(1, 26) == "encapsulated association addition request"
assert driver."Diag Association: Remove"(1, 26) == "encapsulated association removal request"
assert !driver."Diag Association: Remove"(1, 1)
assert !driver."Diag Association: Add"(2, 26)
assert associationCalls.size() == 2
assert !driver.clearAssociationGroup(1)

def parameterCalls = []
binding.setVariable("zwave", [configurationV1: [
    configurationGet: { Map args ->
        parameterCalls << [operation: "get", args: args]
        "parameter get"
    },
    configurationSet: { Map args ->
        parameterCalls << [operation: "set", args: args]
        "parameter set"
    }
]])
driver.metaClass.delayBetween = { values, delay -> assert delay == 3000; values }
messages.clear()
assert driver."Parameter: Get"(3) == "encapsulated parameter get"
assert messages[0] == [level: "info", text: "Parameter 3 requested (Get)."]
assert parameterCalls == [[operation: "get", args: [parameterNumber: 3]]]
parameterCalls.clear()
assert !driver."Diag Parameter: Set"(3, 1, 50)
assert !driver."Diag Parameter: Set"(81, 1, 2700)
assert parameterCalls.isEmpty()
assert driver."Diag Parameter: Set"(81, 2, 2700) ==
    ["encapsulated parameter set", "encapsulated parameter get"]
assert !driver."Parameter: Get"(81)
driver.parse(JsonOutput.toJson([cc:112,cmd:6,ep:0,values:[[
    request:[methodName:"get",nodeId:21,args:[81]],response:2700
]]]))
assert events.findAll { it.name == 'parameterWriteStatus' }.last().value == 'Parameter write confirmed: 81 = 2700.'
assert !binding.state.parameterWritePending
parameterCalls.clear()
messages.clear()
assert driver.getParameter(256) == null
assert parameterCalls.isEmpty()
assert messages.any { it.level == "error" }

messages.clear()
driver.parse(JsonOutput.toJson([cc: 112, cmd: 6, ep: 0, values: [[
    request: [methodName: "get", nodeId: 21, args: [3]], response: null
]]]))
assert messages.any { it.level == "warn" && it.text.contains("parameter response") }
assert !messages.any { it.text.startsWith("Parameter Report (j): ") }

[
    [command: "Color: Set Animation Mode", parameter: 1, size: 1, minimum: 0, maximum: 2],
    [command: "Color: Set Strobe", parameter: 2, size: 1, minimum: 0, maximum: 1],
    [command: "Color: Set Blink Colors", parameter: 4, size: 1, minimum: 0, maximum: 255],
    [command: "Color: Set Dimming Ramp", parameter: 16, size: 1, minimum: 0, maximum: 100],
    [command: "Color: Set Warm White Calibration", parameter: 81, size: 2, minimum: 2700, maximum: 4999],
    [command: "Color: Set Cold White Calibration", parameter: 82, size: 2, minimum: 5000, maximum: 6500]
].each { control ->
    [control.minimum, control.maximum].each { value ->
        parameterCalls.clear()
        messages.clear()
        assert driver."${control.command}"(value.longValue()) ==
            ["encapsulated parameter set", "encapsulated parameter get"]
        assert parameterCalls == [
            [operation: "set", args: [
                parameterNumber: control.parameter, size: control.size,
                scaledConfigurationValue: value == 255 ? -1 : value
            ]],
            [operation: "get", args: [parameterNumber: control.parameter]]
        ]
        assert scheduled[-1] == [30, "parameterWriteTimeout"]
        assert driver."${control.command}"(value) == null
        assert parameterCalls.size() == 2
        assert messages.any { it.level == "warn" && it.text.contains("already pending") }
        parseResponse("get", 0x70, 0x06, [control.parameter], value)
        assert messages.any { it.text.contains("Parameter write confirmed: ${control.parameter} = ${value}.") }
        assert !binding.state.parameterWritePending
    }
    parameterCalls.clear()
    [null, control.minimum - 1, control.maximum + 1, control.minimum + 0.5].each { value ->
        messages.clear()
        assert driver."${control.command}"(value) == null
        assert messages.any { it.level == "error" && it.text.contains("parameter ${control.parameter}") }
        assert parameterCalls.isEmpty()
        assert !binding.state.parameterWritePending
    }
}

parameterCalls.clear()
identifiers.MSR = '0403-0003-0001'
assert !driver."Color: Set Warm White Calibration"(2700)
assert parameterCalls.isEmpty()
identifiers.MSR = '0371-0003-0002'
driver."Color: Set Blink Colors"(18)
assert parameterCalls[0].args.scaledConfigurationValue == 18
assert driver."Color: Set Animation Mode"(1) == null
assert parameterCalls.size() == 2
parseResponse("get", 0x70, 0x06, [4], 1)
assert messages.any { it.level == "warn" && it.text.contains("Parameter write not confirmed: 4") }
assert !binding.state.parameterWritePending
binding.state.parameterWritePending = [parameter:4,value:255,encoded:-1,unsigned:255]
parseResponse('get', 0x70, 0x06, [4], -1)
assert events.findAll { it.name == 'parameterWriteStatus' }.last().value == 'Parameter write confirmed: 4 = -1.'
assert !binding.state.parameterWritePending
driver."Color: Set Warm White Calibration"(3000)
messages.clear()
driver.parameterWriteTimeout()
assert messages.any { it.level == "warn" && it.text.contains("write result unknown") }
assert !binding.state.parameterWritePending

def colorCalls = []
binding.setVariable("zwave", [switchColorV1: [
    switchColorSet: { Map args ->
        colorCalls << [operation: "set", args: args]
        [getJsonCMD: { cc, method, jsonArgs ->
            colorCalls[-1].jsonArguments = [cc, method, jsonArgs]
            "color set"
        }]
    },
    switchColorGet: { Map args ->
        colorCalls << [operation: "get", args: args]
        def call = colorCalls[-1]
        [getJsonCMD: { cc, method, jsonArgs, responseCmd ->
            call.jsonArguments = [cc, method, jsonArgs, responseCmd]
            "color get ${args.colorComponentId}".toString()
        }]
    }
]])
driver.metaClass.delayBetween = { values, delay ->
    assert delay in [1000, 3000]
    values
}
messages.clear()
events.clear()
assert driver."Color: Get"() == (0..4).collect { "encapsulated color get ${it}".toString() }
assert colorCalls.collect { it.args.colorComponentId } == [0, 1, 2, 3, 4]
assert colorCalls[0].jsonArguments == [0x33, "get", [0], 0x04]
colorCalls.clear()
assert driver."Color: Set RGB"(255L, 255, 255) == [
    "encapsulated color set", "encapsulated color get 0", "encapsulated color get 1",
    "encapsulated color get 2", "encapsulated color get 3", "encapsulated color get 4"
]
assert colorCalls[0] == [
    operation: "set", args: [colorComponents: [0: 0, 1: 0, 2: 255, 3: 255, 4: 255]],
    jsonArguments: [0x33, "set", [[warmWhite: 0, coldWhite: 0, red: 255, green: 255, blue: 255]]]
]
assert scheduled[-1] == [45, "colorWriteTimeout"]
assert driver."Color: Get"() == null
assert driver."Color: Set RGB"(1, 2, 3) == null
assert colorCalls.size() == 6
assert events.isEmpty()

def colorResponse = { int component, response, int endpoint = 0 ->
    driver.parse(JsonOutput.toJson([cc: 0x33, cmd: 4, ep: endpoint, values: [[
        request: [methodName: "get", nodeId: 26, args: [component]], response: response
    ]]]))
}
messages.clear()
colorResponse(0, [currentValue: 0], 1)
colorResponse(1, [currentValue: 256])
colorResponse(2, null)
driver.parse(JsonOutput.toJson([cc: 0x33, cmd: 4, ep: 0, values: [[
    property: "currentColor", propertyKey: 3, newValue: 255
]]]))
assert binding.state.colorWritePending.observed.isEmpty()
assert events.isEmpty()
assert messages.count { it.level == "warn" && it.text.contains("unexpected color response") } == 3
driver.parse(JsonOutput.toJson([cc: 0x33, cmd: 4, ep: 0, values: (0..4).collect { component ->
    [commandClass: 0x33, endpoint: 0, property: "currentColor", propertyName: "currentColor",
     propertyKey: component, newValue: 25]
}]))
assert events.findAll { it.name != "colorMode" }.size() == 5
assert events.findAll { it.name != "colorMode" }.every { it.value == 25 && attributes[it.name] == "number" }
assert binding.state.derivedColorMode == "Mixed"
assert binding.state.colorWritePending.observed.isEmpty()
events.clear()
[4, 0, 3, 1, 2].each { component ->
    colorResponse(component, [currentValue: component < 2 ? 0 : 255])
}
assert messages.any { it.text == "Color Report: green (3): 255" }
assert messages.any { it.text.contains("Color read-back matches") && it.text.contains("do not prove") }
assert !binding.state.colorWritePending
assert cancelled[-1] == "colorWriteTimeout"
assert events.findAll { it.name != "colorMode" } == [
    [name: "colorBlue", value: 255], [name: "colorWarmWhite", value: 0],
    [name: "colorGreen", value: 255], [name: "colorColdWhite", value: 0],
    [name: "colorRed", value: 255]
]
assert events.findAll { it.name != "colorMode" }.every { attributes[it.name] == "number" }
assert binding.state.derivedColorMode == "RGB"

events.clear()
colorResponse(2, [currentValue: 17])
assert events == [[name: "colorRed", value: 17]]
assert !binding.state.colorWritePending

colorCalls.clear()
events.clear()
driver.setRgbColor(255, 255, 255)
assert events.isEmpty()
messages.clear()
[0, 1, 2, 3, 4].each { component ->
    colorResponse(component, [currentValue: component < 2 ? 0 : (component == 4 ? 140 : 255)])
}
assert messages.any { it.level == "warn" && it.text.contains("read-back differs") }
assert !binding.state.colorWritePending
assert events[-1] == [name: "colorBlue", value: 140]

colorCalls.clear()
driver.setRgbColor(0, 1, 2)
colorResponse(0, [currentValue: 0])
colorResponse(0, [currentValue: 0])
assert binding.state.colorWritePending.observed.size() == 1
messages.clear()
def eventCountBeforeTimeout = events.size()
driver.colorWriteTimeout()
assert messages.any { it.level == "warn" && it.text.contains("result unknown") }
assert !binding.state.colorWritePending
assert events.size() == eventCountBeforeTimeout
colorCalls.clear()
[[null, 1, 2], [-1, 1, 2], [1, 256, 2], [1, 2, 2.5]].each { red, green, blue ->
    messages.clear()
    assert driver.setRgbColor(red, green, blue) == null
    assert messages.any { it.level == "error" }
    assert colorCalls.isEmpty()
}

binding.state.remove("colorComponentValues")
binding.state.remove("colorSupportedComponents")
binding.state.remove("derivedColorMode")
events.clear()
colorResponse(2, [currentValue: 255])
assert events.find { it.name == "colorMode" } == [name: "colorMode", value: "Unknown"]
assert attributes.colorMode == "enum"
colorResponse(0, [currentValue: 256])
assert binding.state.derivedColorMode == "Unknown"
[
    [values: [0, 0, 255, 0, 0], mode: "RGB"],
    [values: [255, 0, 0, 0, 0], mode: "CT"],
    [values: [1, 0, 1, 0, 0], mode: "Mixed"],
    [values: [0, 0, 0, 0, 0], mode: "Off"]
].each { snapshot ->
    (0..4).each { component -> colorResponse(component, [currentValue: snapshot.values[component]]) }
    assert binding.state.derivedColorMode == snapshot.mode
    assert events.findAll { it.name == "colorMode" }[-1].value == snapshot.mode
}

colorCalls.clear()
events.clear()
assert driver."Color: Set White"(255L, 50) == [
    "encapsulated color set", "encapsulated color get 0", "encapsulated color get 1",
    "encapsulated color get 2", "encapsulated color get 3", "encapsulated color get 4"
]
assert colorCalls[0] == [
    operation: "set", args: [colorComponents: [0: 255, 1: 50, 2: 0, 3: 0, 4: 0]],
    jsonArguments: [0x33, "set", [[warmWhite: 255, coldWhite: 50, red: 0, green: 0, blue: 0]]]
]
assert events.isEmpty()
assert driver."Color: Set White"(0, 0) == null
assert driver."Color: Set RGB"(1, 2, 3) == null
assert colorCalls.size() == 6
assert scheduled[-1] == [45, "colorWriteTimeout"]
[255, 50, 0, 0, 0].eachWithIndex { value, component ->
    colorResponse(component, [currentValue: value])
}
assert binding.state.derivedColorMode == "CT"
assert !binding.state.colorWritePending
assert messages.any { it.text.contains("Color read-back matches") }

driver."Color: Set White"(255, 0)
messages.clear()
[200, 0, 0, 0, 0].eachWithIndex { value, component ->
    colorResponse(component, [currentValue: value])
}
assert messages.any { it.level == "warn" && it.text.contains("read-back differs") }
assert binding.state.colorComponentValues["0"] == 200
assert !binding.state.colorWritePending
driver."Color: Set White"(0, 255)
events.clear()
driver.colorWriteTimeout()
assert events.isEmpty()
assert binding.state.derivedColorMode == "CT"
assert !binding.state.colorWritePending
colorCalls.clear()
[[null, 1], [-1, 1], [1, 256], [1, 2.5], [2700, 6500]].each { warm, cold ->
    messages.clear()
    assert driver."Color: Set White"(warm, cold) == null
    assert messages.any { it.level == "error" }
    assert colorCalls.isEmpty()
}

def refreshCalls = []
def clusterData = [inClusters: "0x25,0x26", secureInClusters: "0x33,0x26"]
binding.setVariable("device", [getDataValue: { String key -> clusterData[key] }])
def refreshRequest = { int expectedClass, String expectedMethod, int expectedResponse -> { ->
    [getJsonCMD: { cc, method, args, responseCommand ->
        assert [cc, method, args, responseCommand] ==
            [expectedClass, expectedMethod, [], expectedResponse]
        refreshCalls << [cc, method]
        "refresh ${cc} ${method}".toString()
    }]
} }
binding.setVariable("zwave", [
    switchBinaryV1: [switchBinaryGet: refreshRequest(0x25, "get", 0x03)],
    switchMultilevelV1: [switchMultilevelGet: refreshRequest(0x26, "get", 0x03)],
    switchColorV1: [
        switchColorSupportedGet: refreshRequest(0x33, "getSupported", 0x02),
        switchColorGet: { Map args ->
            [getJsonCMD: { cc, method, jsonArgs, responseCommand ->
                assert [cc, method, jsonArgs, responseCommand] ==
                    [0x33, "get", [args.colorComponentId], 0x04]
                refreshCalls << [cc, method, args.colorComponentId]
                "refresh color ${args.colorComponentId}".toString()
            }]
        }
    ]
])
driver.metaClass.delayBetween = { values, delay -> assert delay == 1000; values }
assert driver."System: Refresh"() == [
    "encapsulated refresh 37 get", "encapsulated refresh 38 get",
    "encapsulated refresh 51 getSupported"
]
assert refreshCalls == [[0x25, "get"], [0x26, "get"], [0x33, "getSupported"]]
assert scheduled[-1] == [30, "systemRefreshColorTimeout"]
assert driver."System: Refresh"() == null
assert refreshCalls.size() == 3
def dispatchCount = dispatched.size()
parseResponse("getSupported", 0x33, 0x02, [], [0, "red"])
assert messages.any { it.level == "warn" && it.text.contains("supported-color response") }
assert dispatched.size() == dispatchCount
assert binding.state.systemRefreshColorPending
parseResponse("getSupported", 0x33, 0x02, [], [4, 2.0G, 3L])
assert !binding.state.systemRefreshColorPending
assert cancelled[-1] == "systemRefreshColorTimeout"
assert dispatched[-1].commands == [
    "encapsulated refresh color 2", "encapsulated refresh color 3", "encapsulated refresh color 4"
]
assert refreshCalls.drop(3) == [[0x33, "get", 2], [0x33, "get", 3], [0x33, "get", 4]]
assert binding.state.colorSupportedComponents == ["2", "3", "4"]
assert binding.state.derivedColorMode == "Off"
colorResponse(2, [currentValue: 20])
assert binding.state.derivedColorMode == "RGB"
dispatchCount = dispatched.size()
parseResponse("getSupported", 0x33, 0x02, [], [0, 1])
assert dispatched.size() == dispatchCount

clusterData = [secureInClusters: "33"]
refreshCalls.clear()
driver."System: Refresh"()
parseResponse("getSupported", 0x33, 0x02, [], [0, 1])
assert dispatched[-1].commands == ["encapsulated refresh color 0", "encapsulated refresh color 1"]
driver."System: Refresh"()
parseResponse("getSupported", 0x33, 0x02, [], [])
assert messages.any { it.level == "warn" && it.text.contains("no supported RGB or white") }
assert !binding.state.systemRefreshColorPending
assert binding.state.derivedColorMode == "Unknown"
driver."System: Refresh"()
messages.clear()
driver.systemRefreshColorTimeout()
assert !binding.state.systemRefreshColorPending
assert messages.any { it.level == "warn" && it.text.contains("color state is unknown") }

refreshCalls.clear()
[[:], [inClusters: "0x71"], [inClusters: "0x25,invalid"]].each { data ->
    clusterData = data
    messages.clear()
    assert driver."System: Refresh"() == null
    assert messages.any { it.level in ["warn", "error"] }
    assert refreshCalls.isEmpty()
}
clusterData = [inClusters: "25 26"]
["parameterWritePending", "colorWritePending"].each { key ->
    binding.state[key] = [expected: 1]
    messages.clear()
    assert driver."System: Refresh"() == null
    assert messages.any { it.level == "warn" && it.text.contains("deferred") }
    assert refreshCalls.isEmpty()
    binding.state.remove(key)
}
assert driver."System: Refresh"() ==
    ["encapsulated refresh 37 get", "encapsulated refresh 38 get"]
assert !binding.state.systemRefreshColorPending

[true, false].each { value ->
    parseResponse("get", 0x25, 0x03, [], [currentValue: value])
    assert messages.any { it.text == "Switch Report: ${value ? 'on' : 'off'}" }
}
[0, 99].each { value ->
    parseResponse("get", 0x26, 0x03, [], [currentValue: value])
    assert messages.any { it.text == "Brightness Report: ${value}%" }
}
[
    [0x25, 0x03, [], [currentValue: 1]],
    [0x26, 0x03, [], [currentValue: 100]],
    [0x26, 0x03, [], [currentValue: 2.5]],
    [0x26, 0x03, [], null],
    [0x26, 0x03, [1], [currentValue: 50]],
    [0x26, 0x02, [], [currentValue: 50]]
].each { cc, cmd, args, response ->
    parseResponse("get", cc, cmd, args, response)
    assert messages.any { it.level == "warn" && it.text.contains("switch-state response") }
    assert !messages.any { it.text.startsWith("Switch Report") || it.text.startsWith("Brightness Report") }
}
def sensorReads = []
binding.setVariable("zwave", [
    sensorMultilevelV5: [
        sensorMultilevelSupportedGetSensor: refreshRequest(0x31, "getSupportedSensorTypes", 0x02),
        sensorMultilevelGet: { Map args ->
            [getJsonCMD: { cc, method, jsonArgs, responseCmd ->
                assert [cc, method, jsonArgs, responseCmd] == [0x31, "get", [args.sensorType], 0x05]
                sensorReads << args.sensorType
                "sensor ${args.sensorType}".toString()
            }]
        }
    ],
    sensorBinaryV2: [
        sensorBinarySupportedGet: refreshRequest(0x30, "getSupportedSensorTypes", 0x04),
        sensorBinaryGet: { Map args ->
            [getJsonCMD: { cc, method, jsonArgs, responseCmd ->
                assert [cc, method, jsonArgs, responseCmd] == [0x30, "get", [12], 0x03]
                sensorReads << "motion"
                "motion sensor"
            }]
        }
    ]
])
clusterData = [inClusters: "31,30"]
assert driver."System: Refresh"() ==
    ["encapsulated refresh 49 getSupportedSensorTypes", "encapsulated refresh 48 getSupportedSensorTypes"]
assert driver."System: Refresh"() == null
parseResponse("getSupportedSensorTypes", 0x31, 0x02, [], [1, 3, 5, 27, 99])
assert sensorReads == [1, 3, 5, 27]
assert binding.state.systemRefreshSensorsPending == ["48": true]
parseResponse("getSupportedSensorTypes", 0x30, 0x04, [], [10, 12])
assert sensorReads[-1] == "motion"
assert !binding.state.systemRefreshSensorsPending
assert cancelled[-1] == "systemRefreshSensorsTimeout"
assert dispatched[-1].commands == ["encapsulated motion sensor"]
def sensorReadCount = sensorReads.size()
parseResponse("getSupportedSensorTypes", 0x31, 0x02, [], [1])
assert sensorReads.size() == sensorReadCount
driver."System: Refresh"()
parseResponse("getSupportedSensorTypes", 0x31, 0x02, [], null)
assert binding.state.systemRefreshSensorsPending
driver.systemRefreshSensorsTimeout()
assert !binding.state.systemRefreshSensorsPending
assert messages.any { it.level == "warn" && it.text.contains("missing sensor discovery") }

events.clear()
parseResponse("get", 0x25, 0x03, [], [currentValue: false])
parseResponse("get", 0x26, 0x03, [], [currentValue: 42])
assert events == [[name: "switch", value: "off"], [name: "level", value: 42, unit: "%"],
    [name: "switch", value: "on"]]
events.clear()
[
    [1, 0, -4.5, "temperature", "C"],
    [1, 1, 73.4, "temperature", "F"],
    [5, 0, 0, "humidity", "%"],
    [3, 1, 120, "illuminance", "lx"],
    [27, 0, 2, "ultravioletIndex", ""]
].each { type, scale, value, name, unit ->
    parseResponse("get", 0x31, 0x05, [type], [value: value, scale: [key: scale]])
    assert events[-1] == [name: name, value: value, unit: unit]
    assert attributes[name] == "number"
}
events.clear()
[
    [1, [value: 20]],
    [1, [value: 20, scale: [key: 2]]],
    [5, [value: 101, scale: [key: 0]]],
    [3, [value: 50, scale: [key: 0]]],
    [27, [value: -1, scale: [key: 0]]],
    [99, [value: 20, scale: [key: 0]]],
    [1, [value: "20", scale: [key: 0]]]
].each { type, response ->
    parseResponse("get", 0x31, 0x05, [type], response)
    assert events.isEmpty()
    assert messages.any { it.level == "warn" }
}
[true, false].each { active ->
    parseResponse("get", 0x30, 0x03, [12], active)
    assert events[-1] == [name: "motion", value: active ? "active" : "inactive"]
}
events.clear()
parseResponse("get", 0x30, 0x03, [10], true)
assert events.isEmpty()

def valueNotification = { int cc, int cmd, String property, value, Map fields = [:], int endpoint = 0 ->
    messages.clear()
    driver.parse(JsonOutput.toJson([cc: cc, cmd: cmd, ep: endpoint, values: [[
        commandClass: cc, endpoint: endpoint, property: property, propertyName: property,
        newValue: value
    ] + fields]]))
}
valueNotification(0x31, 0x05, "Air temperature", 21.5,
    [metadata: [ccSpecific: [sensorType: 1, scale: 0]]])
assert events[-1] == [name: "temperature", value: 21.5, unit: "C"]
valueNotification(0x31, 0x05, "Humidity", 48,
    [metadata: [ccSpecific: [sensorType: 5, scale: 0]]])
assert events[-1] == [name: "humidity", value: 48, unit: "%"]
valueNotification(0x25, 0x03, "currentValue", true)
assert events[-1] == [name: "switch", value: "on"]
valueNotification(0x30, 0x03, "Motion", false, [metadata: [ccSpecific: [sensorType: 12]]])
assert events[-1] == [name: "motion", value: "inactive"]
driver.parse(JsonOutput.toJson([cc:113,cmd:5,ep:0,values:[
    [commandClass:113,endpoint:0,property:'alarmLevel',newValue:9],
    [commandClass:113,endpoint:0,property:'Home Security',propertyName:'Home Security',
     propertyKey:'Motion sensor status',newValue:8]]]))
assert driver.binding.state.legacyAlarmObservations['0'].alarmLevel.value == 9
assert events[-1] == [name:'motion',value:'active']
[7, 8, 0].each { state ->
    valueNotification(0x71, 0x05, "Home Security", state, [propertyKey: "Motion sensor status"])
    assert events[-1] == [name: "motion", value: state == 0 ? "inactive" : "active"]
}
events.clear()
valueNotification(0x71, 0x05, "Home Security", 3, [propertyKey: "Cover status"])
valueNotification(0x71, 0x05, "Home Security", 255, [propertyKey: "Motion sensor status"])
valueNotification(0x30, 0x03, "Any", true, [metadata: [ccSpecific: [sensorType: 0]]])
valueNotification(0x31, 0x05, "Humidity", 48, [metadata: [ccSpecific: [sensorType: 5]]])
valueNotification(0x25, 0x03, "currentValue", true, [:], 1)
assert events.isEmpty()
driver.metaClass.delayBetween = { values, delay -> assert delay == 3000; values }

def switchCalls = []
def makeSwitchSet = { int commandClass -> { Map args ->
    def call = [commandClass: commandClass, operation: "set", args: args]
    switchCalls << call
    [getJsonCMD: { cc, method, jsonArgs ->
        assert cc == commandClass && method == "set"
        call.jsonArgs = jsonArgs
        "switch set ${cc}".toString()
    }]
} }
def makeSwitchGet = { int commandClass -> { ->
    switchCalls << [commandClass: commandClass, operation: "get"]
    [getJsonCMD: { cc, method, jsonArgs, responseCmd ->
        assert [cc, method, jsonArgs, responseCmd] == [commandClass, "get", [], 0x03]
        "switch get ${cc}".toString()
    }]
} }
binding.setVariable("zwave", [
    switchBinaryV1: [switchBinarySet: makeSwitchSet(0x25), switchBinaryGet: makeSwitchGet(0x25)],
    switchMultilevelV1: [switchMultilevelSet: makeSwitchSet(0x26), switchMultilevelGet: makeSwitchGet(0x26)]
])
[
    [data: [inClusters: "25,26"], cc: 0x25],
    [data: [secureInClusters: "0x26"], cc: 0x26]
].each { device ->
    clusterData = device.data
    [true, false].each { on ->
        switchCalls.clear()
        events.clear()
        assert driver."${on ? 'Switch: On' : 'Switch: Off'}"() ==
            ["encapsulated switch set ${device.cc}", "encapsulated switch get ${device.cc}"]
        assert switchCalls == [
            [commandClass: device.cc, operation: "set",
             args: device.cc == 0x25 ? [switchValue: on ? 255 : 0] : [value: on ? 255 : 0],
             jsonArgs: [device.cc == 0x25 ? on : (on ? 255 : 0)]],
            [commandClass: device.cc, operation: "get"]
        ]
        assert events.isEmpty()
        assert scheduled[-1] == [30, "switchWriteTimeout"]
        assert driver."Switch: Off"() == null
        assert driver."System: Refresh"() == null
        assert switchCalls.size() == 2
        def reported = device.cc == 0x25 ? on : (on ? 42 : 0)
        valueNotification(device.cc, 0x03, "currentValue", reported)
        assert binding.state.switchWritePending
        assert events[-1] == [name: "switch", value: on ? "on" : "off"]
        parseResponse("get", device.cc, 0x03, [], [currentValue: reported])
        assert !binding.state.switchWritePending
        assert cancelled[-1] == "switchWriteTimeout"
        assert messages.any { it.text.contains("Switch read-back matches") }
    }
}
clusterData = [inClusters: "25"]
driver."Switch: On"()
parseResponse("get", 0x26, 0x03, [], [currentValue: 20])
assert binding.state.switchWritePending
parseResponse("get", 0x25, 0x03, [], [currentValue: false])
assert !binding.state.switchWritePending
assert messages.any { it.level == "warn" && it.text.contains("Switch read-back differs") }
events.clear()
driver."Switch: Off"()
assert events.isEmpty()
driver.switchWriteTimeout()
assert events.isEmpty()
assert !binding.state.switchWritePending
assert messages.any { it.level == "warn" && it.text.contains("Switch write result unknown") }
switchCalls.clear()
[[:], [inClusters: "0x20,0x33"], [inClusters: "25,invalid"]].each { data ->
    clusterData = data
    messages.clear()
    assert driver."Switch: On"() == null
    assert driver."Switch: Off"() == null
    assert switchCalls.isEmpty()
    assert !binding.state.switchWritePending
    assert messages.any { it.level == "error" }
}
clusterData = [inClusters: "25"]
["parameterWritePending", "colorWritePending", "systemRefreshColorPending", "systemRefreshSensorsPending"].each { key ->
    binding.state[key] = [pending: true]
    assert driver."Switch: On"() == null
    assert switchCalls.isEmpty()
    binding.state.remove(key)
}

events.clear()
[[1, 2], [2, 1], [3, 50], [4, 18], [16, 20], [80, 1], [81, 2700], [82, 6500],
 [81, 2650], [83, 1]].each { parameter, value ->
    parseResponse("get", 0x70, 0x06, [parameter], value)
    assert events.findAll { it.name == "parameter${parameter}" }.last() ==
        [name: "parameter${parameter}", value: value]
    assert attributes["parameter${parameter}".toString()] == "number"
}
events.clear()
parseResponse("get", 0x70, 0x06, [81], null)
parseResponse("get", 0x70, 0x06, [82], 6500.5)
parseResponse("get", 0x70, 0x06, [79], 1)
assert new JsonSlurper().parseText(events.last().value)['79'] == 1
events.clear()
driver.parse(JsonOutput.toJson([cc: 0x70, cmd: 0x06, ep: 1, values: [[
    request: [methodName: "get", nodeId: 26, args: [81]], response: 2700
]]]))
assert events.isEmpty()

def reportClass = new GroovyClassLoader().parseClass('''
    package hubitat.zwave.commands.associationv1
    class AssociationReport {
        Integer groupingIdentifier
        Integer maxNodesSupported
        List nodeId
        Integer reportsToFollow
    }
''')
def nativeReport = reportClass.newInstance(
    groupingIdentifier: 1, maxNodesSupported: 1, nodeId: [1], reportsToFollow: 0)
binding.setVariable("zwave", [
    parse: { description, versions -> assert versions == [0x70: 1, 0x71: 3, 0x85: 1]; nativeReport }
])
messages.clear()
driver.parse("zw device: 1A, command: 8503, payload: 01 01 00 01")
assert !messages.any { it.text.startsWith("Raw Z-Wave response: ") }
def nativeLine = messages.find { it.text.startsWith("Native Association Report (j): ") }
assert new JsonSlurper().parseText(nativeLine.text.substring("Native Association Report (j): ".size())) ==
    [reportedGroup: 1, maxNodes: 1, nodeIds: [1], reportsToFollow: 0]
assertReadable("Native Association Report (j): ", "reported group: 1, max nodes: 1, node IDs in this report: [1], reports to follow: 0")
binding.settings.enableJsonLogging = false
messages.clear()
driver.parse("zw device: 1A, command: 8503, payload: 01 01 00 01")
assert messages.any { it.text.startsWith("Native Association Report: ") }
assert !messages.any { it.text.contains(" (j): ") }
binding.settings.enableJsonLogging = true
binding.settings.enableRawLogging = true
messages.clear()
driver.parse("zw device: 1A, command: 8503, payload: 01 01 00 01")
assert messages.any { it.text.startsWith("Raw Z-Wave response: ") }
assertReadable("Native Association Report (j): ", "reported group: 1, max nodes: 1, node IDs in this report: [1], reports to follow: 0")
binding.settings.enableRawLogging = false
nativeReport.reportsToFollow = 1
messages.clear()
driver.parse("zw device: 1A, command: 8503, payload: 01 01 01 01")
assert messages.any { it.level == "warn" && it.text.contains("membership is incomplete") }
nativeReport.groupingIdentifier = null
messages.clear()
driver.parse("zw device: 1A, command: 8503, payload: malformed")
assert messages.any { it.level == "warn" && it.text.contains("Incomplete native association report") }
assert !messages.any { it.text.startsWith("Native Association Report (j): ") }
def notificationClass = new GroovyClassLoader().parseClass('''
    package hubitat.zwave.commands.notificationv3
    class NotificationReport { Short v1AlarmType, v1AlarmLevel }
''')
def nativeNotification = notificationClass.newInstance(v1AlarmType:3,v1AlarmLevel:4)
binding.setVariable("zwave", [parse: { description, versions -> nativeNotification }])
driver.parse("zw device: 1A, command: 7105, payload: 03 04")
assert binding.state.legacyAlarmObservations['0'].alarmType.value == 3
assert binding.state.legacyAlarmObservations['0'].alarmLevel.value == 4
binding.setVariable("zwave", [parse: { description, versions -> null }])
messages.clear()
driver.parse("zw device: 1A, command: 8503, payload: 01 01 00 01")
assert messages.any { it.level == "warn" && it.text.contains("not an association or parameter report") }
def configurationReportClass = new GroovyClassLoader().parseClass('''
    package hubitat.zwave.commands.configurationv1
    class ConfigurationReport {
        Integer parameterNumber
        Number size
        Integer scaledConfigurationValue
    }
''')
def configurationReport = configurationReportClass.newInstance(parameterNumber: 3, size: 2, scaledConfigurationValue: 300)
binding.setVariable("zwave", [parse: { description, versions -> configurationReport }])
configurationReport.size = 2L
messages.clear()
driver.parse("zw device: 15, command: 7006, payload: 03 02 01 2C")
def parameterLine = messages.find { it.text.startsWith("Parameter Report (j): ") }
assert new JsonSlurper().parseText(parameterLine.text.substring("Parameter Report (j): ".size())) ==
    [reportedParameter: 3, reportedSize: 2, value: 300]
assert messages.any { it.text == "Parameter Report: id: 3, reported size: 2, value: 300" }
assert messages.any { it.level == "warn" && it.text.contains("sizes may be unreliable") }
binding.settings.enableJsonLogging = false
messages.clear()
driver.parse("zw device: 15, command: 7006, payload: 03 02 01 2C")
assert messages.any { it.text == "Parameter Report: id: 3, reported size: 2, value: 300" }
assert !messages.any { it.text.contains(" (j): ") }
binding.settings.enableJsonLogging = true
configurationReport.size = null
messages.clear()
driver.parse("zw device: 15, command: 7006, payload: malformed")
assert messages.any { it.level == "warn" && it.text.contains("Incomplete native parameter report") }
binding.setVariable("zwave", [configurationV1: [
    configurationSet: { Map args -> "parameter set" },
    configurationGet: { Map args -> "parameter get" }
]])
clusterData.MSR = '0175-0001-0012'
assert driver."Diag Parameter: Set"(3, 2, 300)
binding.setVariable("zwave", [parse: { description, versions -> configurationReport }])
messages.clear()
driver.parse("zw device: 15, command: 7006, payload: malformed")
assert binding.state.parameterWritePending
configurationReport.size = 2
messages.clear()
driver.parse("zw device: 15, command: 7006, payload: 03 02 01 2C")
assert messages.any { it.level == "info" && it.text.contains("Parameter write confirmed: 3 = 300.") }
assert !binding.state.parameterWritePending
def securityClass = new GroovyClassLoader().parseClass('''
    package hubitat.zwave.commands.securityv1
    class SecurityMessageEncapsulation {
        def inner
        def encapsulatedCommand(Map versions) { inner }
    }
''')
def secureReport = securityClass.newInstance(inner: configurationReport)
binding.setVariable("zwave", [parse: { description, versions -> secureReport }])
messages.clear()
driver.parse("zw device: 15, command: 9881, payload: 03 02 01 2C")
assert messages.any { it.text.contains("id: 3, reported size: 2, value: 300") }
secureReport.inner = nativeNotification
driver.parse("zw device: 1A, command: 9881, payload: notification")
assert binding.state.legacyAlarmObservations['0'].alarmType.value == 3
secureReport.inner = configurationReport
events.clear()
[[81, 2700], [82, 6500]].each { parameter, value ->
    configurationReport.parameterNumber = parameter
    configurationReport.scaledConfigurationValue = value
    driver.parse("zw device: 1A, command: 9881, payload: parameter report")
    assert events.findAll { it.name == "parameter${parameter}" }.last() ==
        [name: "parameter${parameter}", value: value]
}

def bulkCalls = []
def msr = '0175-0001-0012'
binding.setVariable('device', [getDataValue: { String key -> msr }])
binding.setVariable('zwave', [configurationV1: [
    configurationGet: { Map args ->
        bulkCalls << args.parameterNumber
        "get ${args.parameterNumber}".toString()
    }
]])
driver.metaClass.delayBetween = { values, delay -> assert delay == 1000; values }
assert driver."Diag Parameter: Read All"() == (1..9).collect { "encapsulated get ${it}".toString() }
assert bulkCalls == (1..9).toList()
assert scheduled.last() == [39, 'parametersReadTimeout']
assert binding.state.parameterValues == [:]
assert driver."Diag Parameter: Read All"() == null
assert driver.getParameter(1) == null
assert driver."Diag Parameter: Set"(1, 2, 8) == null
assert bulkCalls.size() == 9

// Endpoint reports and malformed responses cannot complete a root-device read.
driver.parse(JsonOutput.toJson([cc: 0x70, cmd: 0x06, ep: 1, values: [[
    request: [methodName: 'get', nodeId: 85, args: [1]], response: 8
]]]))
parseResponse('get', 0x70, 0x06, [1], null)
assert binding.state.parametersPending == (1..9).toList()
(9..1).each { number -> parseResponse('get', 0x70, 0x06, [number], number == 1 ? -1 : 0) }
assert !binding.state.parametersPending
assert binding.state.parameterValues['1'] == -1
assert binding.state.parameterValues['9'] == 0
assert cancelled.last() == 'parametersReadTimeout'
assert events.any { it.name == 'parametersReadStatus' && it.value.startsWith('Complete:') }

assert driver."Diag Parameter: Read All"()
parseResponse('get', 0x70, 0x06, [1], 8)
driver.parametersReadTimeout()
assert !binding.state.parametersPending
assert events.last().value.contains('Incomplete: no report for parameters 2, 3, 4, 5, 6, 7, 8, 9')
bulkCalls.clear()
[null, 'invalid', '010F-0602-1001', '0371-0002-0007'].each {
    msr = it
    messages.clear()
    assert driver."Diag Parameter: Read All"() == null
    assert messages.any { it.level == 'warn' && it.text.contains('no verified parameter list') }
}
assert bulkCalls.isEmpty()
[
    '0086-0002-0064': [2, 3, 4, 5, 8, 9, 39, 40, 41, 42, 43, 44, 45, 46, 48, 49, 50, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 64, 101, 102, 103, 111, 112, 113, 201, 202, 203, 204, 252],
    '0371/0003/00af': [4, 8, 9, 10, 18, 19, 20, 80, 81, 82, 91, 92, 93, 101, 111, 255],
    '0371-0003-0002': [1, 2, 3, 4, 16, 80, 81, 82],
    '0175-0100-0101': [1, 2, 11, 12, 13, 14, 21, 22, 25, 30],
    '010F-0602-1003': [1, 2, 3, 10, 11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 30, 31, 32, 40, 41, 42, 43, 50],
    '0460-0007-0081': [36, 39, 120, 201, 202, 203]
].each { fingerprint, parameters ->
    msr = fingerprint
    bulkCalls.clear()
    assert driver."Diag Parameter: Read All"()
    assert bulkCalls == parameters
    assert scheduled.last() == [parameters.size() + 30, 'parametersReadTimeout']
    driver.parametersReadTimeout()
}
msr = '0175-0001-0012'
bulkCalls.clear()
binding.state.parameterWritePending = [parameter: 1]
assert driver."Diag Parameter: Read All"() == null
assert bulkCalls.isEmpty()
binding.state.remove('parameterWritePending')

bulkCalls.clear()
assert driver."Diag Parameter: Get"(1) == 'encapsulated get 1'
assert binding.state.parametersPending == [1]
parseResponse('get', 0x70, 0x06, [1], 12)
assert events.findAll { it.name == 'parametersReadStatus' }.last().value.startsWith('Complete:')
assert !driver."Diag Parameter: Get"(255)
assert bulkCalls == [1]

def versionRequests = []
binding.setVariable('zwave', [versionV1:[versionGet:{ ->
    [getJsonCMD:{ cc, method, args, cmd -> versionRequests << [cc,method,args,cmd]; 'version request' }]
}]])
assert driver."Diag System: Get Version"() == 'encapsulated version request'
assert !driver."Diag System: Get Version"()
parseResponse('get', 0x86, 0x12, [99], version)
assert binding.state.diagnosticRequests.version
parseResponse('get', 0x86, 0x12, [], version)
assert diagnosticEvents.findAll { it.name == 'versionReadStatus' }.last().value.startsWith('Complete:')
assert versionRequests.size() == 1

driver."Diag Logging: Start"()
assert binding.state.diagnosticDebugUntil
driver."Diag Logging: Stop"()
assert !binding.state.diagnosticDebugUntil

def associationFrames = []
binding.setVariable('zwave', [associationV1:[
    associationGroupingsGet:{ -> [getJsonCMD:{ cc, method, args, cmd -> associationFrames << method; 'count' }] },
    associationGet:{ Map args -> [getJsonCMD:{ cc, method, values, cmd -> associationFrames << values[0]; 'group' }] }
]])
assert driver."Diag Association: Count"() == 'encapsulated count'
assert driver."Diag Association: Read"() == ['encapsulated group']
assert associationFrames == ['getGroupCount',1]
parseResponse('getGroupCount', 0x85, 0x06, [], 1)
parseResponse('getGroup', 0x85, 0x03, [1], [maxNodes:1,nodeIds:[]])
assert diagnosticEvents.findAll { it.name == 'associationGroupCount' }.last().value == '1'
assert new JsonSlurper().parseText(diagnosticEvents.findAll { it.name == 'associationReport' }.last().value) ==
    [requestedGroup:1,maxNodes:1,nodeIds:[]]
msr = '0000-0000-0000'
assert !driver."Diag Association: Read"()
assert !driver."Diag Parameter: Set"(81,2,2700)
assert associationFrames == ['getGroupCount',1]
println "Z-Wave diagnostics response tests passed."
