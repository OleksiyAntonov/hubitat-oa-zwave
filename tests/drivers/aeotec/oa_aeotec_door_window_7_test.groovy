def fixture = new GroovyShell().evaluate(new File('tests/drivers/common/zwave_device_fixture.groovy'))
def classes = [
    '''package hubitat.zwave.commands.basicv1
       class BasicSet extends hubitat.zwave.Command { Short value }
       class BasicReport extends hubitat.zwave.Command { Short value }''',
    '''package hubitat.zwave.commands.batteryv1
       class BatteryReport extends hubitat.zwave.Command { Short batteryLevel }''',
    '''package hubitat.zwave.commands.notificationv3
       class NotificationReport extends hubitat.zwave.Command { Short notificationType, event, v1AlarmType, v1AlarmLevel; List<Short> eventParameter }''',
    '''package hubitat.zwave.commands.sensorbinaryv1
       class SensorBinaryReport extends hubitat.zwave.Command { Short sensorValue }''',
    '''package hubitat.zwave.commands.sensorbinaryv2
       class SensorBinaryReport extends hubitat.zwave.Command { Short sensorValue, sensorType }''',
    '''package hubitat.zwave.commands.wakeupv2
       class WakeUpNotification extends hubitat.zwave.Command {}'''
]
['7': 7, '7_pro': 12].each { variant, product ->
    def ids = [manufacturer: 881, deviceType: 2, deviceId: product]
    def h = fixture("aeotec/oa_aeotec_door_window_${variant}.groovy", classes, ids)
    def d = h.driver
    d.binding.setVariable('settings', null)
    d.run()
    // Hubitat save-time metadata: settings access throws even with safe navigation.
    d.binding.setVariable('settings', new GroovyShell().evaluate('''
        class ThrowingSettings { def propertyMissing(String n) {
            throw new NullPointerException("Cannot get property '${n}' on null object") } }
        new ThrowingSettings()'''))
    d.run()
    d.binding.setVariable('settings', h.settings)
    assert h.calls.isEmpty() && h.hubCommands.isEmpty()
    def values = { name -> h.events.findAll { it.name == name }*.value }
    def update = { type, value, endpoint = 0 ->
        d.parse(groovy.json.JsonOutput.toJson([cc: 48, cmd: 3, ep: 0,
            values: [[commandClass: 48, endpoint: endpoint,
                      metadata: [ccSpecific: [sensorType: type]], newValue: value]]]))
    }
    def get = { cc, args, response ->
        d.parse(groovy.json.JsonOutput.toJson([cc: cc, cmd: cc == 48 ? 3 : 5, ep: 0,
            values: [[request: [nodeId: 105, methodName: 'get', args: args], response: response]]]))
    }
    def notify = { type, event, parameters ->
        d.zwaveEvent(h.report('notificationv3.NotificationReport',
            [notificationType: type, event: event, eventParameter: parameters]))
    }
    assert values('contact').isEmpty() && values('tilt').isEmpty()
    // Decimal numeric identifiers are observed on test device 530, not just strings.
    update(11, true)
    assert values('tilt') == ['active'] && !values('contact')
    assert values('windowState') == ['unknown']
    assert values('tiltReportValue') == [255] && values('tiltObservedAt')
    notify(6, 23, [])
    assert values('contact').last() == 'closed' && values('tilt').last() == 'active'
    assert values('windowState') == ['unknown']
    update(11, false)
    assert values('windowState').last() == 'closed'
    update(10, true)
    assert values('windowState').last() == 'open'
    assert values('tilt').last() == 'inactive' && values('contact').last() == 'open'
    get(48, [11], true)
    assert values('tilt').last() == 'active'
    assert values('windowState').last() == 'tilted'
    get(48, [11], true)
    assert values('windowState') == ['unknown', 'closed', 'open', 'tilted']
    // Access Control idle (event 0) answers a Notification Get without a door/window state.
    int idleContactCount = values('contact').size()
    def issues = values('diagnosticLastIssue').size()
    get(113, [[notificationType: 6]], [notificationEvent: 0, eventParameters: []])
    notify(6, 0, [])
    assert values('contact').size() == idleContactCount && values('diagnosticLastIssue').size() == issues
    assert values('windowState').last() == 'tilted'
    assert d.state.diagnosticCounters.notificationIdle == 2
    // Unrecognized values remain unsupported; the observed root 254 is counted separately without publishing state.
    [['Access Control', 77], ['Home Security', 254]].each { property, value ->
        d.parse(groovy.json.JsonOutput.toJson([cc: 113, cmd: 5, ep: 0,
            values: [[commandClass: 113, endpoint: 0, property: property, propertyKey: 'unknown', newValue: value]]]))
        assert values('contact').size() == idleContactCount
        assert values('diagnosticLastIssue').last() ==
            "unsupported: Unsupported Z-Wave JS value update (cc=113, cmd=5, property=${property}, propertyKey=unknown, newValue=${value}); no sensor state inferred."
    }
    issues = values('diagnosticLastIssue').size()
    def stateCounts = ['contact', 'windowState', 'tamper'].collect { values(it).size() }
    d.parse(groovy.json.JsonOutput.toJson([cc: 113, cmd: 5, ep: 0,
        values: [[commandClass: 113, endpoint: 0, property: 'Access Control', propertyKey: 'unknown', newValue: 254]]]))
    assert ['contact', 'windowState', 'tamper'].collect { values(it).size() } == stateCounts
    assert values('diagnosticLastIssue').size() == issues && d.state.diagnosticCounters.notificationUnknown == 1
    assert d.state.diagnosticCounters.notificationIdle == 2
    // Node 38 reported Access Control `unknown` = 0 (Notification idle, 2026-12-06): counted, contact not inferred.
    issues = values('diagnosticLastIssue').size()
    d.parse(groovy.json.JsonOutput.toJson([cc: 113, cmd: 5, ep: 0,
        values: [[commandClass: 113, endpoint: 0, property: 'Access Control', propertyKey: 'unknown', newValue: 0]]]))
    assert values('contact').size() == idleContactCount && values('diagnosticLastIssue').size() == issues
    assert d.state.diagnosticCounters.notificationIdle == 3
    issues = values('diagnosticLastIssue').size()
    def doorState = { value, key = 'Door state', endpoint = 0 ->
        d.parse(groovy.json.JsonOutput.toJson([cc: 113, cmd: 5, ep: 0,
            values: [[commandClass: 113, endpoint: endpoint, property: 'Access Control',
                propertyKey: key, metadata: [ccSpecific: [notificationType: 6]],
                newValue: value]]]))
    }
    if (product == 12) {
        int tiltCount = values('tilt').size()
        [5632, 5633].each { code ->
            notify(6, 23, [])
            doorState(code)
            assert values('contact').last() == 'open'
        }
        notify(6, 23, [])
        doorState(2, 'Opening state')
        assert values('contact').last() == 'open'
        assert values('tilt').size() == tiltCount
        int contactCount = values('contact').size()
        doorState(5634)
        doorState('5632')
        doorState(5632, 'Door state (simple)')
        doorState(5632, 'Door state', 1)
        assert values('contact').size() == contactCount
    } else {
        int contactCount = values('contact').size()
        doorState(5632)
        doorState(5633)
        doorState(2, 'Opening state')
        assert values('contact').size() == contactCount
    }
    int before = values('tilt').size()
    int positionCount = values('windowState').size()
    update(11, 1)
    update(11, true, 1)
    update(255, true)
    get(48, [11], 255)
    d.zwaveEvent(h.report('sensorbinaryv2.SensorBinaryReport', [sensorType: 11, sensorValue: 1]))
    assert values('tilt').size() == before
    assert values('windowState').size() == positionCount
    d.zwaveEvent(h.report('sensorbinaryv1.SensorBinaryReport', [sensorValue: 0]))
    d.zwaveEvent(h.report('basicv1.BasicSet', [value: 0]))
    d.zwaveEvent(h.report('basicv1.BasicReport', [value: 0]))
    assert values('contact').last() == 'open'
    notify(7, 3, [])
    // Home Security idle without a parameter is counted as idle, not as an unmapped warning.
    int tamperIdle = d.state.diagnosticCounters.notificationIdle
    def tamperIssues = values('diagnosticLastIssue').size()
    notify(7, 0, [])
    assert values('diagnosticLastIssue').size() == tamperIssues
    assert d.state.diagnosticCounters.notificationIdle == tamperIdle + 1
    notify(7, 9, [])
    notify(7, 0, [(short)9])
    assert values('tamper') == ['detected']
    notify(7, 0, [(short)3])
    assert values('tamper').last() == 'clear'
    get(113, [[notificationType: 7]], [notificationEvent: 3])
    assert values('tamper').last() == 'detected'
    tamperIssues = values('diagnosticLastIssue').size()
    get(113, [[notificationType: 7]], [notificationEvent: 0])
    assert values('tamper').last() == 'detected'
    get(113, [[notificationType: 7]], [notificationEvent: 0, eventParameters: []])
    assert values('tamper').last() == 'detected'
    assert values('diagnosticLastIssue').size() == tamperIssues
    get(113, [[notificationType: 7]], [notificationEvent: 0, eventParameters: [3]])
    assert values('tamper').last() == 'clear'
    d.zwaveEvent(h.report('batteryv1.BatteryReport', [batteryLevel: 76]))
    d.zwaveEvent(h.report('wakeupv2.WakeUpNotification', [:]))
    d.parse('{"cc":132,"cmd":7,"ep":0,"values":[]}')
    assert values('wakeUpCount').last() == 2
    assert h.calls.isEmpty() && h.hubCommands.isEmpty()
    assert !h.jobs.keySet().any { it.toLowerCase().contains('clear') }
    def inner = h.report('sensorbinaryv2.SensorBinaryReport', [sensorType: 11, sensorValue: 0])
    d.zwaveEvent(h.report('supervisionv1.SupervisionGet', [payload: inner, sessionID: 4]))
    assert values('tilt').last() == 'inactive'
    assert values('windowState').last() == 'open'
    assert h.calls.last().args.status == 255 && h.hubCommands.size() == 1
    d.zwaveEvent(h.report('supervisionv1.SupervisionGet',
        [payload: h.report('sensorbinaryv2.SensorBinaryReport', [sensorType: 11, sensorValue: 1]), sessionID: 5]))
    assert h.calls.last().args.status == 2
    h.calls.clear()
    h.zwave.notificationV3 = [notificationGet: { Map args -> h.frame('notificationGet', args) }]
    h.zwave.sensorBinaryV2 = [sensorBinaryGet: { Map args -> h.frame('binaryGet', args) }]
    h.zwave.batteryV1 = [batteryGet: { -> h.frame('batteryGet', [:]) }]
    assert d.refresh().size() == 4
    assert h.calls*.json.take(3) == [[113, 'get', [[notificationType: 6]], 5],
        [113, 'get', [[notificationType: 7]], 5], [48, 'get', [11], 3]]
    d.diagnosticRefreshTimeout()
    assert values('refreshStatus').last().contains('unknown, not offline')
    h.calls.clear()
    d."Diag Parameter: Read All"()
    if (product == 7) {
        assert h.calls*.args*.parameterNumber == (1..14).toList()
        d.parametersReadTimeout()
    } else {
        assert h.calls*.args*.parameterNumber == (1..21).toList()
        d.parametersReadTimeout()
        h.settings.proFirmware2Parameters = true
        h.calls.clear()
        d."Diag Parameter: Read All"()
        assert h.calls*.args*.parameterNumber == (1..24).toList()
        d.parse('{"cc":112,"cmd":6,"ep":0,"values":[{"request":{"nodeId":105,"methodName":"get","args":[15]},"response":1}]}')
        assert values('parameter15').last() == 1
        d.parametersReadTimeout()
        assert values('parametersReadStatus').last().startsWith('Incomplete')
    }
    h.calls.clear()
    d."Diag Parameter: Set"(15, 1, 2)
    d."Diag Parameter: Get"(255)
    d."Diag Parameter: Set"(255, 4, 1431655765)
    assert h.calls.isEmpty()
    assert !d."Diag Parameter: Set"(1, 1, 2) && !d."Diag Parameter: Set"(1, 2, 0)
    def modeWrite = d."Diag Parameter: Set"(1, 1, 0)
    assert product == 12 ? modeWrite : !modeWrite
    d.state.remove('parameterWritePending')
    h.calls.clear()
    assert !d."Diag Parameter: Set"(4, 2, 0)
    assert !d."Diag Parameter: Set"(4, 1, 8)
    assert !d."Diag Parameter: Set"(4, 1, -1)
    assert h.calls.isEmpty()
    (0..7).each { value ->
        def ledWrite = d."Diag Parameter: Set"(4, 1, value)
        assert product == 12 ? ledWrite : !ledWrite
        if (product == 12) {
            assert h.calls == [[name:'parameterSet', args:[parameterNumber:4, size:1, scaledConfigurationValue:value]],
                               [name:'parameterGet', args:[parameterNumber:4]]]
        } else {
            assert h.calls.isEmpty()
        }
        d.state.remove('parameterWritePending')
        h.calls.clear()
    }
    if (product == 7) {
        h.settings.acknowledgeZwa008Writes = true
        def cases = [
            1:[1, 0, 1], 2:[1, 0, 1], 4:[1, 0, 1], 5:[1, 0, 2],
            6:[1, 0, 2], 7:[1, 0, 99, 255], 8:[1, 0, 99, 255],
            11:[2, 0, 32400], 12:[1, 0, 1], 13:[1, 0, 1], 14:[1, 0, 1]
        ]
        cases.each { number, entry ->
            int size = entry[0]
            entry.drop(1).each { value ->
                assert d."Diag Parameter: Set"(number, size, value)
                int encoded = size == 1 && value == 255 ? -1 : value
                assert h.calls == [[name:'parameterSet', args:[parameterNumber:number, size:size, scaledConfigurationValue:encoded]],
                                   [name:'parameterGet', args:[parameterNumber:number]]]
                d.state.remove('parameterWritePending')
                h.calls.clear()
            }
            assert !d."Diag Parameter: Set"(number, size == 1 ? 2 : 1, entry[1])
        }
        [3, 15, 255].each { assert !d."Diag Parameter: Set"(it, 1, 0) }
        [9, 10].each { assert !d."Diag Parameter: Set"(it, 2, 0) }
        assert !d."Diag Parameter: Set"(7, 1, 100)
        assert !d."Diag Parameter: Set"(8, 1, 254)
        assert !d."Diag Parameter: Set"(11, 2, 32401)
        assert h.calls.isEmpty()
        assert d."Diag Parameter: Set"(1, 1, 0)
        h.calls.clear()
        assert !d."Diag Parameter: Set"(2, 1, 0)
        assert h.calls.isEmpty()
        d.state.remove('parameterWritePending')
        h.settings.acknowledgeZwa008Writes = false
        assert !d."Diag Parameter: Set"(1, 1, 0)
        h.settings.experimentalZwa008LedWrites = true
        assert !d."Diag Parameter: Set"(3, 1, 7)
        h.settings.acknowledgeZwa008Writes = true
        ((0..7).toList() + (16..23).toList()).each { value ->
            assert d."Diag Parameter: Set"(3, 1, value)
            assert h.calls == [[name:'parameterSet', args:[parameterNumber:3, size:1, scaledConfigurationValue:value]],
                               [name:'parameterGet', args:[parameterNumber:3]]]
            d.state.remove('parameterWritePending')
            h.calls.clear()
        }
        [-1, 8, 15, 24, 255].each { assert !d."Diag Parameter: Set"(3, 1, it) }
        assert !d."Diag Parameter: Set"(3, 2, 7)
        assert h.calls.isEmpty()
        h.settings.experimentalZwa008LedWrites = false
        assert !d."Diag Parameter: Set"(3, 1, 7)
    }
    d."Diag Association: Read"()
    assert h.calls*.json == (1..(product == 7 ? 4 : 5)).collect { [133, 'getGroup', [it], 3] }
    h.calls.clear()
    if (product == 7) {
        assert d."Diag Association: Add"(4, 26)
        assert d."Diag Association: Remove"(4, 26)
        assert h.calls*.json == [[133, 'addNodeIds', [4, 26]],
                                 [133, 'removeNodeIds', [[groupId:4, nodeIds:[26]]]]]
        h.calls.clear()
        assert !d."Diag Association: Add"(5, 26)
        assert !d."Diag Association: Add"(1, 233)
        assert !d."Diag Association: Remove"(1, 1)
        assert h.calls.isEmpty()
    }
    h.settings.acknowledgeZwa008Writes = true
    notify(6, 23, [])
    assert values('windowState').last() == 'closed'
    update(11, true)
    assert values('windowState').last() == 'unknown'
    update(10, true)
    assert values('windowState').last() == 'tilted'
    update(11, false)
    assert values('windowState').last() == 'open'
    notify(6, 23, [])
    assert values('windowState').last() == 'closed'
    update(11, false)
    assert values('windowState').takeRight(5) == ['closed', 'unknown', 'tilted', 'open', 'closed']
    // Device 253 on 2026-12-04: Hubitat's cached currentValue lagged during rapid
    // handle movement and swallowed real tilted/open changes.
    def device = d.binding.getVariable('device')
    def liveValue = device.currentValue
    device.currentValue = { name, skipCache = false ->
        skipCache ? liveValue(name) : [windowState: 'open', tilt: 'inactive', contact: 'closed'][name] }
    int staleStart = values('windowState').size()
    notify(6, 22, [])
    update(11, true)
    update(11, false)
    update(10, true)
    update(11, true)
    assert values('windowState').drop(staleStart) == ['open', 'tilted', 'open', 'tilted']
    notify(6, 23, [])
    update(11, false)
    assert values('windowState').takeRight(2) == ['unknown', 'closed']
    device.currentValue = liveValue
    ids.deviceId = product == 7 ? 12 : 7
    before = h.events.size()
    update(11, true)
    assert !d.refresh()
    assert !d."Diag Parameter: Set"(4, 1, 0)
    assert !d."Diag Association: Add"(1, 26)
    assert h.calls.isEmpty() && h.events.size() > before
    assert values('tilt').last() == 'inactive'
    ids.deviceId = product
    new GroovyShell(new Binding(driver: d)).evaluate(
        new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
}
println 'Aeotec 7/Pro: exact numeric identity, separate typed tilt/contact, explicit tamper clear, sleeping safety, manual reads and reset refusal passed.'
