def fixture = new GroovyShell().evaluate(new File('tests/drivers/common/zwave_device_fixture.groovy'))
[[dual:true,path:'qubino/oa_qubino_flush_2_relays.groovy'],
 [dual:false,path:'qubino/oa_qubino_smart_plug.groovy']].each { profile ->
    boolean dual = profile.dual
    String path = profile.path
    def ids = [MSR:dual ? '0159-0002-0051' : '0159-0002-0054']
    def h = fixture(path,[
        '''package hubitat.zwave.commands.notificationv3
           class NotificationReport extends hubitat.zwave.Command { Short v1AlarmType, v1AlarmLevel }''',
        '''package hubitat.zwave.commands.switchbinaryv1
           class SwitchBinaryReport extends hubitat.zwave.Command { Short value }''',
        '''package hubitat.zwave.commands.basicv1
           class BasicReport extends hubitat.zwave.Command { Short value }''',
        '''package hubitat.zwave.commands.meterv4
           class MeterReport extends hubitat.zwave.Command { Short meterType,rateType,scale,scale2=0; Number scaledMeterValue }''',
        '''package hubitat.zwave.commands.multichannelv4
           class MultiChannelCmdEncap extends hubitat.zwave.Command {
               Short sourceEndPoint,destinationEndPoint=0; Boolean bitAddress=false; Object payload
               Object encapsulatedCommand(Map versions) { payload }
           }'''
    ],ids)
    def driver = h.driver
    def clock = [value:1795200000000L]
    def childEvents = [1:[],2:[]]
    def children = [:], created = []
    def makeChild = { int ep, Integer endpointData ->
        def data = endpointData == null ? [:] : [endpoint:endpointData.toString()]
        [id:314 + ep, deviceNetworkId:"4C-${ep}".toString(), data:data,
         getDataValue:{ key -> data[key] }, updateDataValue:{ key, value -> data[key] = value },
         parse:{ events -> childEvents[ep].addAll(events) }]
    }
    if (dual) {
        driver.binding.device.deviceNetworkId = '4C'
        driver.binding.device.displayName = 'UG-Hobbyraum-D'
        [1,2].each { ep -> children["4C-${ep}".toString()] = makeChild(ep,ep) }
        driver.metaClass.getChildDevice = { String dni -> children[dni] }
        driver.metaClass.addChildDevice = { String ns, String type, String dni, Map props ->
            created << [ns:ns,type:type,dni:dni] + props
            children[dni] = makeChild(dni[-1] as int,null)
        }
        driver.metaClass.now = { -> clock.value }
    }
    h.zwave.switchBinaryV1 = [
        switchBinaryGet:{ -> h.frame('switchGet',[:]) },
        switchBinarySet:{ Map args -> h.frame('switchSet',args) }]
    h.zwave.meterV4 = [meterGet:{ Map args -> h.frame('meterGet',args) }]
    h.zwave.multiChannelV4 = [multiChannelCmdEncap:{ Map args ->
        [encapsulate:{ inner -> [format:{ -> def body=inner.format(); h.calls << [name:'encap',args:args]; body }] }]
    }]
    assert h.jobs.powerStartupRefresh in 420..479
    assert h.preferences*.name == (dual ? ['startupRefreshEnabled','powerFreshnessMinutes'] : ['startupRefreshEnabled'])
    assert h.preferences[0].defaultValue == true
    h.jobs.remove('powerStartupRefresh')
    driver.powerStartupRefresh()
    assert h.hubCommands.size() == 1 && h.hubCommands[0].commands.size() == (dual ? 6 : 3)
    assert !h.calls*.name.any { it == 'switchSet' }
    driver.diagnosticRefreshTimeout()
    h.calls.clear(); h.hubCommands.clear(); h.events.clear(); h.warnings.clear()
    def endpointReport = { endpoint,report ->
        driver.zwaveEvent(h.report('multichannelv4.MultiChannelCmdEncap',[sourceEndPoint:endpoint,payload:report]))
    }
    def meter = { scale,value ->
        h.report('meterv4.MeterReport',[meterType:1,rateType:1,scale:scale,scaledMeterValue:value])
    }
    assert h.calls.isEmpty() && h.events.isEmpty()
    assert !driver."Diag Parameter: Set"(10,1,255)
    if (dual) {
        assert !driver."Diag Parameter: Set"(10,2,3)
        assert driver."Diag Parameter: Set"(10,2,255) == ['secure parameterSet','secure parameterGet']
        assert h.calls.first().args == [parameterNumber:10,size:2,scaledConfigurationValue:255]
        driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:10,scaledConfigurationValue:255]))
        assert h.events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('confirmed')
        assert !driver."Diag Parameter: Set"(110,2,101)
        h.calls.clear()
        h.events.clear()
    } else {
        assert !driver."Diag Parameter: Set"(10,2,255)
        assert !driver."Diag Parameter: Set"(42,2,29)
        assert !driver."Diag Parameter: Set"(40,2,0)
        assert !driver."Diag Parameter: Set"(52,1,7)
        assert driver."Diag Parameter: Set"(42,2,45) == ['secure parameterSet','secure parameterGet']
        assert h.calls.first().args == [parameterNumber:42,size:2,scaledConfigurationValue:45]
        driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:42,scaledConfigurationValue:45]))
        assert h.events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('confirmed')
        h.calls.clear()
        h.events.clear()
    }
    if (dual) {
        endpointReport(2,h.report('notificationv3.NotificationReport',[v1AlarmType:3,v1AlarmLevel:4]))
        assert driver.binding.state.legacyAlarmObservations['2'].alarmType.value == 3
        assert driver.binding.state.legacyAlarmObservations['2'].alarmLevel.value == 4
        assert !h.events.any { it.name in ['switch','power','energy'] }
    }
    assert driver.refresh().size() == (dual ? 6 : 3)
    assert h.calls.findAll { it.name == 'meterGet' }.every {
        it.args.properties1.intValue() in [0x40,0x50] && it.args.scale2 == 0
    }
    driver.diagnosticRefreshTimeout()
    h.calls.clear()
    if (dual) {
        assert h.capabilities.containsAll(['Switch','PowerMeter','EnergyMeter'])
        children.remove('4C-2')
        children['4C-1'].data.remove('endpoint')
        driver.updated()
        assert children['4C-1'].data.endpoint == '1'
        assert created == [[ns:'hubitat',type:'Generic Component Metering Switch',dni:'4C-2',
            name:'UG-Hobbyraum-D-Q2',label:'UG-Hobbyraum-D-Q2',isComponent:false]]
        assert children['4C-2'].data.endpoint == '2'
        children['4C-2'].id = 316
        driver.updated()
        assert created.size() == 1
        assert h.events.findAll { it.name == 'totalPowerStatus' }.last().value.contains('missing endpoints [1, 2]')
        assert h.hubCommands.last().commands.size() == 6
        assert h.calls.findAll { it.name == 'encap' }*.args*.destinationEndPoint.unique() == [1,2]
        h.calls.clear(); h.hubCommands.clear()
        assert driver.on().size() == 4
        assert h.calls.findAll { it.name == 'encap' }.collect { it.args.destinationEndPoint } == [1,1,2,2]
        endpointReport(1,h.report('switchbinaryv1.SwitchBinaryReport',[value:255]))
        assert h.events.findAll { it.name == 'switchCommandStatus' }.last().value.startsWith('Partial')
        endpointReport(2,h.report('switchbinaryv1.SwitchBinaryReport',[value:255]))
        assert h.events.findAll { it.name == 'switchCommandStatus' }.last().value.startsWith('Complete')
        h.calls.clear()
        assert driver.off().size() == 4
        assert h.calls.findAll { it.name == 'encap' }.collect { it.args.destinationEndPoint } == [1,1,2,2]
        assert h.calls.findAll { it.name == 'switchSet' }.every { it.args.switchValue == 0 }
        h.calls.clear()
        assert driver."Relay 2: On"().size() == 2
        assert h.calls.findAll { it.name == 'encap' }.every { it.args.destinationEndPoint == 2 }
        endpointReport(1,h.report('switchbinaryv1.SwitchBinaryReport',[value:255]))
        assert childEvents[1].last() == [name:'switch',value:'on']
        assert !h.events.findAll { it.name == 'switchCommandStatus' }.last().value.startsWith('Complete')
        endpointReport(2,h.report('switchbinaryv1.SwitchBinaryReport',[value:255]))
        assert h.events.findAll { it.name == 'switchCommandStatus' }.last().value.startsWith('Complete')
        endpointReport(1,meter(2,10))
        assert !h.events.any { it.name == 'power' }
        int measurements = h.events.count { it.name == 'relay1Power' }
        endpointReport(1,meter(2,-1))
        endpointReport(1,meter(2,Double.NaN))
        assert h.events.count { it.name == 'relay1Power' } == measurements
        assert h.events.findAll { it.name == 'totalPowerStatus' }.last().value.contains('missing endpoints [2]')
        endpointReport(2,meter(2,20))
        assert h.events.findAll { it.name == 'relay1Power' }.last().value == 10
        assert h.events.findAll { it.name == 'relay2Power' }.last().value == 20
        assert childEvents[1].last() == [name:'power',value:10,unit:'W']
        assert childEvents[2].last() == [name:'power',value:20,unit:'W']
        assert h.events.findAll { it.name == 'power' }.last().value == 30
        assert h.events.findAll { it.name == 'totalPowerStatus' }.last().value.startsWith('Fresh')
        assert h.jobs.qubinoPowerFreshnessTimeout == 600
        h.calls.clear(); h.hubCommands.clear()
        clock.value += 600000
        endpointReport(1,meter(2,12))
        assert h.events.findAll { it.name == 'power' }.last().value == 32
        assert h.hubCommands.size() == 1 && h.hubCommands[0].commands.size() == 3
        assert h.calls.findAll { it.name == 'encap' }.every { it.args.destinationEndPoint == 2 }
        assert !h.calls.any { it.name == 'switchSet' }
        assert h.jobs.qubinoPowerFreshnessTimeout == 300
        clock.value += 300000
        driver.qubinoPowerFreshnessTimeout()
        assert h.hubCommands.size() == 1
        assert h.events.findAll { it.name == 'totalPowerStatus' }.last().value.contains('stale endpoints [2]')
        assert h.events.findAll { it.name == 'power' }.last().value == 32
        assert h.jobs.qubinoPowerFreshnessTimeout == 300
        endpointReport(2,meter(2,0))
        assert h.events.findAll { it.name == 'power' }.last().value == 12
        assert h.events.findAll { it.name == 'totalPowerStatus' }.last().value.startsWith('Fresh')
        // oa@queryscheduler: under a lease the freshness check only marks relays due; schedulerPoll reads them.
        def status = { -> h.events.findAll { it.name == 'refreshStatus' }.last().value }
        h.hubCommands.clear(); h.calls.clear()
        driver.schedulerPoll(600)
        assert status() == 'Skipped: no relay power read due; nothing requested.' && h.hubCommands.isEmpty()
        assert driver.binding.state.schedulerLeaseUntil == clock.value + 600000L
        clock.value += 300000
        driver.qubinoPowerFreshnessTimeout()
        assert h.hubCommands.isEmpty() && driver.binding.state.qubinoPollPending == [1]
        assert h.jobs.qubinoPowerFreshnessTimeout == 300
        driver.schedulerPollTracked(600, 'qubino-poll')
        assert h.hubCommands.size() == 1 && h.hubCommands[0].commands.size() == 3
        assert h.calls.findAll { it.name == 'encap' }.every { it.args.destinationEndPoint == 1 }
        assert !driver.binding.state.qubinoPollPending && status().startsWith('Requested')
        assert h.events.findAll { it.name == 'refreshStatus' }.last().data == [schedulerPollId:'qubino-poll', timeoutSeconds:33]
        driver.binding.state.qubinoPollPending = [2]
        driver.schedulerPoll(600)
        assert status() == 'Skipped: previous Refresh still pending; nothing requested.' && h.hubCommands.size() == 1
        driver.diagnosticRefreshTimeout([pollId:'qubino-poll'])
        [29, 1.5, 86401].each { invalid ->
            driver.schedulerPoll(invalid)
            assert status() == 'Skipped: invalid scheduler lease; nothing requested.'
        }
        // Lease expiry: the pending read is sent by the driver itself, with a warning.
        clock.value += 601000
        driver.qubinoPowerFreshnessTimeout()
        assert h.warnings.last() == 'oa@queryscheduler lease expired; driver freshness reads resumed.'
        assert h.hubCommands.size() == 2 && !driver.binding.state.qubinoPollPending
        endpointReport(1,meter(2,12)); endpointReport(2,meter(2,0))
        driver.diagnosticRefreshTimeout()
        h.hubCommands.clear(); h.calls.clear()
        driver.parse('{"cc":50,"cmd":2,"ep":2,"values":[{"commandClass":50,"endpoint":2,"property":"value","metadata":{"ccSpecific":{"meterType":1,"rateType":1,"scale":2}},"newValue":3.5}]}')
        assert childEvents[2].last() == [name:'power',value:3.5,unit:'W']
        assert h.events.findAll { it.name == 'power' }.last().value == 15.5
        driver.zwaveEvent(meter(2,50))
        assert h.events.findAll { it.name == 'rootPower' }.last().value == 50
        assert h.events.findAll { it.name == 'power' }.last().value == 15.5
        driver.zwaveEvent(meter(0,5))
        assert !h.events.any { it.name == 'energy' }
        assert h.events.findAll { it.name == 'rootEnergy' }.last().value == 5
        driver.zwaveEvent(h.report('switchbinaryv1.SwitchBinaryReport',[value:0]))
        assert h.events.findAll { it.name == 'switch' }.last().value == 'off'
        assert h.events.findAll { it.name == 'rootSwitch' }.last().value == 'off'
        int before = h.events.count { it.name in ['relay1Power','relay2Power'] }
        endpointReport(3,meter(2,50))
        assert h.events.count { it.name in ['relay1Power','relay2Power'] } == before
        endpointReport(1,meter(4,233))
        assert !h.events.any { it.name == 'voltage' || it.name == 'relay1Voltage' }
        endpointReport(3,h.report('sensormultilevelv5.SensorMultilevelReport',[sensorType:1,scale:1,scaledSensorValue:68]))
        assert h.events.findAll { it.name == 'temperature' }.last().unit == 'F'
        driver.parse('{"cc":50,"cmd":2,"ep":1,"values":[{"commandClass":50,"endpoint":1,"property":"value","metadata":{"ccSpecific":{"meterType":1,"rateType":1,"scale":0}},"newValue":1.5}]}')
        assert h.events.findAll { it.name == 'relay1Energy' }.last().value == 1.5
        assert childEvents[1].last() == [name:'energy',value:1.5,unit:'kWh']
        assert !h.events.any { it.name == 'energy' }
        endpointReport(2,meter(0,38.8))
        assert h.events.findAll { it.name == 'energy' }.last() == [name:'energy',value:40.3G,unit:'kWh']
        driver.parse('{"cc":37,"cmd":3,"ep":2,"values":[{"request":{"methodName":"get","nodeId":76,"args":[]},"response":{"currentValue":false}}]}')
        assert h.events.findAll { it.name == 'relay2Switch' }.last().value == 'off'
        driver.parse('{"cc":32,"cmd":3,"ep":1,"values":[{"commandClass":32,"endpoint":1,"property":"currentValue","newValue":0}]}')
        assert h.events.findAll { it.name == 'relay1Switch' }.last().value == 'off'
        h.calls.clear()
        driver.componentOn(children['4C-1'])
        assert h.hubCommands.last().commands.size() == 2
        assert h.calls.findAll { it.name == 'encap' }.every { it.args.destinationEndPoint == 1 }
        h.calls.clear()
        driver.componentOff(children['4C-2'])
        assert h.hubCommands.last().commands.size() == 2
        assert h.calls.findAll { it.name == 'encap' }.every { it.args.destinationEndPoint == 2 }
        int sent = h.hubCommands.size()
        driver.componentOn([id:999,deviceNetworkId:'4C-2'])
        driver.componentOn([deviceNetworkId:'4C-2'])
        assert h.hubCommands.size() == sent
        h.calls.clear()
        driver.componentRefresh(children['4C-1'])
        assert h.hubCommands.last().commands.size() == 3
        assert h.calls.findAll { it.name == 'encap' }.every { it.args.destinationEndPoint == 1 }
        driver.componentRefresh(children['4C-2'])
        assert h.hubCommands.size() == sent + 1
        driver.diagnosticRefreshTimeout()
        def child = children['4C-2']
        child.getDataValue = { key -> key == 'endpoint' ? '1' : null }
        driver.componentOn(child)
        assert h.hubCommands.size() == sent + 1
        child.getDataValue = { key -> key == 'endpoint' ? '2' : null }
        int previousChildEvents = childEvents[2].size()
        children.remove('4C-2')
        endpointReport(2,meter(2,4))
        assert h.events.findAll { it.name == 'diagnosticLastIssue' }.last().value.contains('Missing or mismatched existing child')
        assert childEvents[2].size() == previousChildEvents
        assert driver."Diag Parameter: Read All"().size() == 17
        driver.parametersReadTimeout()
    } else {
        assert h.capabilities.containsAll(['VoltageMeasurement','CurrentMeter'])
        assert driver.on().size() == 2
        driver.zwaveEvent(h.report('switchbinaryv1.SwitchBinaryReport',[value:255]))
        driver.zwaveEvent(meter(2,11))
        assert h.events.findAll { it.name == 'power' }.last().value == 11
        driver.zwaveEvent(meter((short)4,233))
        assert h.events.findAll { it.name == 'voltage' }.last() == [name:'voltage',value:233,unit:'V']
        driver.parse('{"cc":50,"cmd":2,"ep":0,"values":[{"commandClass":50,"endpoint":0,"property":"value","metadata":{"ccSpecific":{"meterType":1,"rateType":1,"scale":5}},"newValue":0}]}')
        assert h.events.findAll { it.name == 'amperage' }.last() == [name:'amperage',value:0,unit:'A']
        int before = h.events.count { it.name == 'voltage' }
        driver.zwaveEvent(meter(4,-1))
        driver.zwaveEvent(h.report('meterv4.MeterReport',[meterType:1,rateType:2,scale:4,scaledMeterValue:230]))
        driver.zwaveEvent(h.report('meterv4.MeterReport',[meterType:1,rateType:1,scale:4,scale2:1,scaledMeterValue:230]))
        assert h.events.count { it.name == 'voltage' } == before
        assert !driver."Relay 1: On"()
        assert h.commands.contains('Diag Parameter: Read All')
        assert driver."Diag Parameter: Read All"().size() == 13
        driver.parametersReadTimeout()
    }
    h.calls.clear()
    if (dual) {
        assert driver."Diag Association: Read"().size() == 8
        assert h.calls*.args*.groupingIdentifier == (1..8).toList()
    } else {
        assert driver."Diag Association: Read"().size() == 3
        assert h.calls*.args*.groupingIdentifier == [1,2,3]
        assert !driver."Diag Association: Add"(4,2)
    }
    h.calls.clear()
    ids.MSR = dual ? '0159-0002-0054' : '0159-0002-0051'
    assert !driver.refresh()
    assert h.calls.isEmpty()
    ids.MSR = dual ? '0159-0002-0051' : '0159-0002-0054'
    new GroovyShell(new Binding(driver:driver)).evaluate(
        new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
    println "${path}: model isolation, endpoint switching/meters, optional temperature and read-only configuration tests passed."
}
