def fixture = new GroovyShell().evaluate(new File('tests/drivers/common/zwave_device_fixture.groovy'))
def ids = [MSR:'0159-0002-0052']
def h = fixture('qubino/oa_qubino_flush_1_relay.groovy',[
    '''package hubitat.zwave.commands.notificationv3
       class NotificationReport extends hubitat.zwave.Command { Short v1AlarmType, v1AlarmLevel, notificationType, event }''',
    '''package hubitat.zwave.commands.sensorbinaryv1
       class SensorBinaryReport extends hubitat.zwave.Command { Short sensorValue }''',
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
driver.metaClass.now = { -> clock.value }
h.zwave.switchBinaryV1 = [
    switchBinaryGet:{ -> h.frame('switchGet',[:]) },
    switchBinarySet:{ Map args -> h.frame('switchSet',args) }]
h.zwave.meterV4 = [meterGet:{ Map args -> h.frame('meterGet',args) }]
h.zwave.multiChannelV4 = [multiChannelCmdEncap:{ Map args ->
    [encapsulate:{ inner -> [format:{ -> def body=inner.format(); h.calls << [name:'encap',args:args]; body }] }]
}]
def last = { String name -> h.events.findAll { it.name == name }.with { it ? it.last() : null } }
def endpointReport = { endpoint,report ->
    driver.zwaveEvent(h.report('multichannelv4.MultiChannelCmdEncap',[sourceEndPoint:endpoint,payload:report]))
}
def meter = { scale,value -> h.report('meterv4.MeterReport',[meterType:1,rateType:1,scale:scale,scaledMeterValue:value]) }
def notification = { type,event -> h.report('notificationv3.NotificationReport',[notificationType:type,event:event]) }

// Metadata: one relay with W/kWh, optional temperature and the two input endpoints; no dual-relay or scheduler surface.
assert h.capabilities.containsAll(['Switch','PowerMeter','EnergyMeter','TemperatureMeasurement'])
assert !h.capabilities.any { it in ['VoltageMeasurement','CurrentMeter'] }
assert h.commands.contains('Temperature: Read')
assert !h.commands.any { it in ['Relay 1: On','Relay 2: On','schedulerPoll','schedulerPollTracked'] }
assert h.attributes.collect { it.first().toString() }.containsAll(['powerStatus','endpoint2Input','endpoint3Input'])
assert h.preferences*.name == ['startupRefreshEnabled','powerFreshnessMinutes']

// Startup read is read-only and addresses the root relay.
assert h.jobs.powerStartupRefresh in 420..479
h.jobs.remove('powerStartupRefresh')
driver.powerStartupRefresh()
assert h.hubCommands.size() == 1 && h.hubCommands[0].commands.size() == 3
assert !h.calls.any { it.name in ['switchSet','encap'] }
driver.diagnosticRefreshTimeout()
h.calls.clear(); h.hubCommands.clear(); h.events.clear(); h.warnings.clear()

// Guarded manual writes: blocked contradictory/structural parameters, documented ranges only.
assert !driver."Diag Parameter: Set"(10,2,255)
assert !driver."Diag Parameter: Set"(12,2,5)
assert !driver."Diag Parameter: Set"(63,1,1)
assert !driver."Diag Parameter: Set"(100,1,9)
assert !driver."Diag Parameter: Set"(101,1,1)
assert !driver."Diag Parameter: Set"(1,1,2)
assert !driver."Diag Parameter: Set"(42,1,300)
assert !driver."Diag Parameter: Set"(110,2,101)
assert h.calls.isEmpty()
assert driver."Diag Parameter: Set"(42,2,300) == ['secure parameterSet','secure parameterGet']
assert h.calls.first().args == [parameterNumber:42,size:2,scaledConfigurationValue:300]
driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:42,scaledConfigurationValue:300]))
assert last('parameterWriteStatus').value.contains('confirmed')
h.calls.clear(); h.events.clear()

// Relay commands go to the root; reports from root and endpoint 1 describe the same relay.
assert !driver."Relay 1: On"()
assert driver.on().size() == 2
assert h.calls*.name == ['switchSet','switchGet'] && h.calls[0].args.switchValue == 255
driver.zwaveEvent(h.report('switchbinaryv1.SwitchBinaryReport',[value:255]))
assert last('switch').value == 'on' && last('switchCommandStatus').value.startsWith('Complete')
endpointReport(1,h.report('switchbinaryv1.SwitchBinaryReport',[value:0]))
assert last('switch').value == 'off'
endpointReport(1,meter(0,1.25))
assert last('energy') == [name:'energy',value:1.25,unit:'kWh']
int voltages = h.events.count { it.name == 'voltage' }
driver.zwaveEvent(meter(4,230))
endpointReport(1,meter(2,-1))
assert h.events.count { it.name == 'voltage' } == voltages && !h.events.any { it.name == 'power' }

// Freshness watchdog: missing reading reads once at setup, then fresh, one read when ageing, stale after the limit.
h.calls.clear(); h.hubCommands.clear()
driver.updated()
assert last('powerStatus').value.startsWith('Incomplete')
assert h.hubCommands.size() == 1 && h.hubCommands[0].commands.size() == 3 && !h.calls.any { it.name == 'encap' }
endpointReport(1,meter(2,25))
assert last('power') == [name:'power',value:25,unit:'W']
assert last('powerStatus').value.startsWith('Fresh')
assert h.jobs.qubinoPowerFreshnessTimeout == 600
assert !h.events.any { it.name == 'totalPowerStatus' }
clock.value += 600000
driver.qubinoPowerFreshnessTimeout()
assert h.hubCommands.size() == 2 && !h.calls.any { it.name == 'switchSet' }
assert last('powerStatus').value.startsWith('Fresh') && h.jobs.qubinoPowerFreshnessTimeout == 300
clock.value += 300000
driver.qubinoPowerFreshnessTimeout()
assert h.hubCommands.size() == 2
assert last('powerStatus').value.startsWith('Stale') && last('power').value == 25
driver.zwaveEvent(meter(2,0))
assert last('power').value == 0 && last('powerStatus').value.startsWith('Fresh')

// Scheduler leases are a Flush 2 feature; Flush 1 refuses them without sending.
int sent = h.hubCommands.size()
driver.schedulerPoll(600)
assert last('refreshStatus').value == 'Skipped: unsupported identity; nothing requested.' && h.hubCommands.size() == sent

// Inputs I2/I3 on endpoints 2/3: only documented notification events and binary sensor values.
endpointReport(2,notification(7,8))
assert last('endpoint2Input').value == 'active'
endpointReport(2,notification(7,0))
assert last('endpoint2Input').value == 'inactive'
int inputs = h.events.count { it.name in ['endpoint2Input','endpoint3Input'] }
endpointReport(2,notification(7,3))
endpointReport(3,notification(5,8))
endpointReport(1,notification(7,8))
assert h.events.count { it.name in ['endpoint2Input','endpoint3Input'] } == inputs
assert last('diagnosticLastIssue').value.contains('not interpreted')
endpointReport(3,h.report('sensorbinaryv1.SensorBinaryReport',[sensorValue:255]))
assert last('endpoint3Input').value == 'active'
endpointReport(3,h.report('sensorbinaryv1.SensorBinaryReport',[sensorValue:7]))
assert last('endpoint3Input').value == 'active'
driver.zwaveEvent(h.report('sensorbinaryv1.SensorBinaryReport',[sensorValue:0]))
assert last('endpoint3Input').value == 'active'
driver.parse('{"cc":48,"cmd":3,"ep":3,"values":[{"commandClass":48,"endpoint":3,"property":"Any","newValue":false}]}')
assert last('endpoint3Input').value == 'inactive'
driver.parse('{"cc":113,"cmd":5,"ep":2,"values":[{"commandClass":113,"endpoint":2,"property":"Water Alarm","propertyKey":"Sensor status","metadata":{"ccSpecific":{"notificationType":5}},"newValue":2}]}')
assert last('endpoint2Input').value == 'active'
driver.parse('{"cc":113,"cmd":5,"ep":2,"values":[{"notificationEvent":{"type":5,"event":0,"label":"Water Alarm"}}]}')
assert last('endpoint2Input').value == 'inactive'
inputs = h.events.count { it.name in ['endpoint2Input','endpoint3Input'] }
driver.parse('{"cc":48,"cmd":3,"ep":1,"values":[{"commandClass":48,"endpoint":1,"property":"Any","newValue":true}]}')
assert h.events.count { it.name in ['endpoint2Input','endpoint3Input'] } == inputs

// Optional TS sensor: endpoint 4 or root only; explicit read targets endpoint 4.
endpointReport(4,h.report('sensormultilevelv5.SensorMultilevelReport',[sensorType:1,scale:0,scaledSensorValue:21.5]))
assert last('temperature') == [name:'temperature',value:21.5,unit:'C']
endpointReport(3,h.report('sensormultilevelv5.SensorMultilevelReport',[sensorType:1,scale:0,scaledSensorValue:30]))
endpointReport(5,h.report('sensormultilevelv5.SensorMultilevelReport',[sensorType:1,scale:0,scaledSensorValue:30]))
assert last('temperature').value == 21.5
h.calls.clear()
assert driver."Temperature: Read"() == 'secure sensorGet'
assert h.calls.find { it.name == 'encap' }.args.destinationEndPoint == 4

// Read-only configuration and association diagnostics.
h.calls.clear()
assert driver."Diag Parameter: Read All"().size() == 15
assert h.calls*.args*.parameterNumber == [1,2,3,10,11,12,15,30,40,42,63,100,101,110,120]
driver.parametersReadTimeout()
h.calls.clear()
assert driver."Diag Association: Read"().size() == 9
assert h.calls*.args*.groupingIdentifier == (1..9).toList()
h.calls.clear()

// Model isolation: another Qubino fingerprint is refused without sending.
ids.MSR = '0159-0002-0051'
assert !driver.refresh() && !driver.on() && !driver."Temperature: Read"()
assert h.calls.isEmpty()
ids.MSR = '0159-0002-0052'
new GroovyShell(new Binding(driver:driver)).evaluate(
    new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
println 'qubino/oa_qubino_flush_1_relay.groovy: root relay, freshness, inputs, temperature and guarded configuration tests passed.'
