// Shared contract invoked with a loaded device driver by each vendor's test.
def originalLog = driver.binding.getVariable('log')
def zwave = driver.binding.getVariable('zwave')
def originalVersion = zwave.versionV1
def info = []
def warnings = []
def requests = []
def originalState = groovy.json.JsonOutput.toJson(driver.binding.getVariable('state').findAll { key, value -> !key.startsWith('diagnostic') })
try {
    driver.binding.setVariable('log', [
        info: { info << it.toString() },
        warn: { warnings << it.toString() },
        debug: { }
    ])
    zwave.versionV1 = [
        versionGet: { ->
            [getJsonCMD: { cc, method, args, responseCommand ->
                requests << [cc, method, args, responseCommand]
                'version:get'
            }]
        }
    ]
    assert driver."Diag System: Get Version"() == driver.zwaveSecureEncap('version:get')
    assert requests == [[0x86, 'get', [], 0x12]]
    def parseResponse = { response ->
        driver.parse(groovy.json.JsonOutput.toJson([
            cc: 0x86, cmd: 0x12, ep: 0,
            values: [[request: [methodName: 'get', nodeId: 92, args: []], response: response]]
        ]))
    }
    def version = [
        libraryType: 3, protocolVersion: '7.19',
        firmwareVersions: ['11.10', '2.02', '11.1'], hardwareVersion: 1
    ]
    parseResponse(version)
    assert info.last() == 'Version Info: node: 92, endpoint: 0, firmware version(s): 11.10 / 2.02 / 11.1, protocol version: 7.19, hardware: 1, library type: 3'
    parseResponse(version.findAll { key, value -> key != 'hardwareVersion' })
    assert info.last().contains('hardware: unknown')
    int validReports = info.size()
    [null, version + [firmwareVersions: [11.10]], version + [firmwareVersions: []],
     version + [hardwareVersion: '1'], version + [protocolVersion: null]].each {
        int before = driver.binding.state.diagnosticCounters.invalid ?: 0
        parseResponse(it)
        assert driver.binding.state.diagnosticCounters.invalid == before + 1
    }
    driver.parse('{"cc":134,"cmd":18,"ep":0,"values":[]}')
    assert driver.binding.state.diagnosticCounters.invalid >= 6
    driver.parse('{"cc":134,"cmd":18,"ep":0,"values":[{"commandClass":134,"endpoint":0,"property":"firmwareVersions","newValue":["11.10"]}]}')
    assert info.size() == validReports
    assert requests.size() == 1
    assert !driver.binding.state.diagnosticRequests.version

    def delayed = { Map values ->
        driver.parse(groovy.json.JsonOutput.toJson([cc: 0x86, cmd: 0x12, ep: 0, values: values.collect { key, value ->
            [commandClass: 0x86, endpoint: 0, property: key, propertyName: key, newValue: value, ccVersion: 2]
        }]))
    }
    assert driver."Diag System: Get Version"() == driver.zwaveSecureEncap('version:get')
    validReports = info.size()
    delayed([firmwareVersions: ['1.3'], hardwareVersion: 112])
    assert info.size() == validReports && driver.binding.state.diagnosticRequests.version
    int invalidBefore = driver.binding.state.diagnosticCounters.invalid
    delayed([protocolVersion: 4.54])
    assert driver.binding.state.diagnosticCounters.invalid == invalidBefore + 1
    delayed([libraryType: 3, protocolVersion: '4.54'])
    assert info.size() == validReports + 1
    assert info.last().contains('firmware version(s): 1.3, protocol version: 4.54, hardware: 112, library type: 3 (delayed')
    assert !driver.binding.state.diagnosticRequests.version
    assert !driver.binding.state.diagnosticVersionUpdates
    delayed([libraryType: 3, protocolVersion: '4.54', firmwareVersions: ['1.3']])
    assert info.size() == validReports + 1
    assert requests.size() == 2
    assert groovy.json.JsonOutput.toJson(driver.binding.getVariable('state').findAll { key, value -> !key.startsWith('diagnostic') }) == originalState

    // Version V3 interview reports from Z-Wave JS are recognised, never counted as unsupported.
    int unsupportedBefore = driver.binding.state.diagnosticCounters.unsupported ?: 0
    int infoBefore = info.size()
    driver.parse('{"cc":134,"cmd":20,"ep":0,"values":[]}')
    driver.parse('{"cc":134,"cmd":22,"ep":0}')
    assert info.size() == infoBefore
    def software = { List values -> driver.parse(groovy.json.JsonOutput.toJson([cc: 0x86, cmd: 0x18, ep: 0, values: values])) }
    def softwareValue = { key, value -> [commandClass: 0x86, endpoint: 0, property: key, propertyName: key, newValue: value] }
    software([softwareValue('sdkVersion', '7.23.1'), softwareValue('applicationVersion', '14.2.0'),
              softwareValue('applicationBuildNumber', 300)])
    assert info.last() == 'Z-Wave Software Info: endpoint: 0, SDK: 7.23.1, application: 14.2.0, application build: 300'
    software([[request: [methodName: 'getZWaveSoftware', nodeId: 92, args: []],
               response: [zWaveProtocolVersion: '7.23.1', hostInterfaceVersion: 'unused']]])
    assert info.last() == 'Z-Wave Software Info: endpoint: 0, host interface: unused, Z-Wave protocol: 7.23.1'
    assert driver.binding.state.diagnosticZWaveSoftware == [sdkVersion: '7.23.1', applicationVersion: '14.2.0',
        applicationBuildNumber: 300, zWaveProtocolVersion: '7.23.1', hostInterfaceVersion: 'unused']
    assert (driver.binding.state.diagnosticCounters.unsupported ?: 0) == unsupportedBefore
    infoBefore = info.size()
    int invalidSoftware = driver.binding.state.diagnosticCounters.invalid
    [[softwareValue('sdkVersion', 7.23)], [softwareValue('applicationBuildNumber', 70000)],
     [softwareValue('firmwareVersions', ['1.0'])], []].each { software(it) }
    driver.parse('{"cc":134,"cmd":24,"ep":1,"values":[{"commandClass":134,"endpoint":1,"property":"sdkVersion","newValue":"7.23.1"}]}')
    assert driver.binding.state.diagnosticCounters.invalid == invalidSoftware + 5
    assert info.size() == infoBefore
    assert (driver.binding.state.diagnosticCounters.unsupported ?: 0) == unsupportedBefore
    assert groovy.json.JsonOutput.toJson(driver.binding.getVariable('state').findAll { key, value -> !key.startsWith('diagnostic') }) == originalState
} finally {
    driver.binding.setVariable('log', originalLog)
    if (originalVersion == null) {
        zwave.remove('versionV1')
    } else {
        zwave.versionV1 = originalVersion
    }
}
