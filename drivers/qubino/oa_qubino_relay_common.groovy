library(author:'Local',name:'qubinoRelayCommon',namespace:'oa',description:'Exact-model Qubino switch/meter reports with separate relay endpoints')

// Flush 1 Relay: one relay (root/EP1), inputs I2/I3 on EP2/EP3 and the optional TS sensor on EP4.
private boolean qubinoFlush1() { qubinoProfile().flush1 == true }

// Hook called by the including driver or the shared sensor/diagnostics libraries.
@SuppressWarnings('UnusedPrivateMethod')
private void qubinoMetadata() {
    sensorMetadata()
    capability 'Refresh'
    if (qubinoProfile().dual) {
        ['Switch','PowerMeter','EnergyMeter'].each { capability it }
        capability 'TemperatureMeasurement'
        [1,2].each { endpoint ->
            attribute "relay${endpoint}Switch",'string'
            attribute "relay${endpoint}Power",'number'
            attribute "relay${endpoint}Energy",'number'
            command "Relay ${endpoint}: On"
            command "Relay ${endpoint}: Off"
        }
        attribute 'rootSwitch','string'
        attribute 'rootPower','number'
        attribute 'rootEnergy','number'
        attribute 'totalPowerStatus','string'
        command 'Temperature: Read'
        diagnosticSchedulerMetadata('Suspend own freshness reads for 30-86400 s and read due relays.')
    } else if (qubinoFlush1()) {
        ['Switch','PowerMeter','EnergyMeter','TemperatureMeasurement'].each { capability it }
        attribute 'powerStatus','string'
        [2,3].each { attribute "endpoint${it}Input",'string' }
        command 'Temperature: Read'
    } else {
        ['Switch','PowerMeter','EnergyMeter','VoltageMeasurement','CurrentMeter'].each { capability it }
    }
}

// Hook called by the including driver or the shared sensor/diagnostics libraries.
@SuppressWarnings('UnusedPrivateMethod')
private Map sensorProfile() {
    def profile = qubinoProfile()
    profile + [endpoints:profile.dual ? [0,1,2,3] : (qubinoFlush1() ? [0,1,2,3,4] : [0]),
        refreshExpected:profile.dual ?
            ['relay1Switch','relay1Power','relay1Energy','relay2Switch','relay2Power','relay2Energy'] :
            ['switch','power','energy'],
        refreshTimeout:profile.dual ? 36 : 33,extraJsonReports:true]
}

// Hook called by the including driver or the shared sensor/diagnostics libraries.
@SuppressWarnings('UnusedPrivateMethod')
private Map sensorCommandVersions() {
    // V1 Switch Binary consumes only the shared current-value field of V2.
    [0x20:1,0x25:1,0x31:5,0x32:4,0x60:4,0x70:1,0x98:1,0x6C:1] + (qubinoFlush1() ? [0x30:1] : [:])
}

private String qubinoFrame(int endpoint,command) {
    if (endpoint == 0) return command.format()
    return zwave.multiChannelV4.multiChannelCmdEncap(sourceEndPoint:0,destinationEndPoint:endpoint,
        bitAddress:false).encapsulate(command).format()
}

// Hook called by the including driver or the shared sensor/diagnostics libraries.
@SuppressWarnings('UnusedPrivateMethod')
private List sensorRefreshCommands() {
    return qubinoRefreshCommands(qubinoProfile().dual ? [1,2] : [0])
}

private List qubinoRefreshCommands(List endpoints) {
    endpoints.collectMany { endpoint ->
        [qubinoFrame(endpoint,zwave.switchBinaryV1.switchBinaryGet())] +
            [2,0].collect { scale ->
                qubinoFrame(endpoint,powerMeterV4Get(scale))
            }
    }
}

def on() { qubinoSwitchCommand(0,255) }
def off() { qubinoSwitchCommand(0,0) }
def "Relay 1: On"() { qubinoSwitchCommand(1,255) }
def "Relay 1: Off"() { qubinoSwitchCommand(1,0) }
def "Relay 2: On"() { qubinoSwitchCommand(2,255) }
def "Relay 2: Off"() { qubinoSwitchCommand(2,0) }

private def qubinoSwitchCommand(int endpoint,int value) {
    if (!matchingSensorDevice() || !(endpoint in (qubinoProfile().dual ? [0,1,2] : [0]))) {
        log.warn 'Switch command refused: unsupported identity or relay endpoint.'
        return
    }
    def endpoints = qubinoProfile().dual && endpoint == 0 ? [1,2] : [endpoint]
    def expected = endpoints.collect { ep ->
        String name = qubinoProfile().dual ? "relay${ep}Switch".toString() : 'switch'
        "${name}:${value == 0 ? 'off' : 'on'}".toString()
    }
    if (!diagnosticStartRequest('switch',expected,32)) return null
    return delayBetween(endpoints.collectMany { ep ->
        [zwaveSecureEncap(qubinoFrame(ep,zwave.switchBinaryV1.switchBinarySet(switchValue:value))),
         zwaveSecureEncap(qubinoFrame(ep,zwave.switchBinaryV1.switchBinaryGet()))]
    },1000)
}

// Hook called by the including driver or the shared sensor/diagnostics libraries.
@SuppressWarnings('UnusedPrivateMethod')
private void qubinoPreferences() {
    input name:'powerFreshnessMinutes', type:'number', title:'Relay power freshness limit (minutes)', defaultValue:15,
        range:'3..1440', description:'A relay power value older than two thirds of this limit is read once (read-only Gets); ' +
            'after the limit, the power status is marked incomplete.'
}

// addChildDevice raises hub-specific exception types; a failure is logged and the parent keeps working.
@SuppressWarnings('CatchException')
private void qubinoEnsureChildren() {
    if (!qubinoProfile().dual) return
    [1,2].each { endpoint ->
        String dni = "${device.deviceNetworkId}-${endpoint}".toString()
        def child = getChildDevice(dni)
        if (child) {
            if (!qubinoAdoptChild(child,endpoint)) log.warn "Child ${dni} belongs to another endpoint; it was left unchanged."
            return
        }
        try {
            String label = "${device.displayName}-Q${endpoint}".toString()
            child = addChildDevice('hubitat','Generic Component Metering Switch',dni,[name:label,label:label,isComponent:false])
            child.updateDataValue('endpoint',endpoint.toString())
            log.info "Created child ${dni} for relay Q${endpoint}."
        } catch (Exception error) {
            log.warn "Child ${dni} for relay Q${endpoint} could not be created: ${error.message}"
        }
    }
}

// Adopts children created by the built-in driver, which use the same <parent DNI>-<endpoint> identity.
private def qubinoAdoptChild(child,int endpoint) {
    if (!child) return null
    String value = child.getDataValue('endpoint')
    if (value == null) {
        child.updateDataValue('endpoint',endpoint.toString())
        log.info "Adopted existing child ${child.deviceNetworkId} for relay Q${endpoint}."
        return child
    }
    return value == endpoint.toString() ? child : null
}

private def qubinoChild(int endpoint) {
    def child = qubinoAdoptChild(getChildDevice("${device.deviceNetworkId}-${endpoint}".toString()),endpoint)
    if (!child) {
        diagnosticIssue('invalid',"Missing or mismatched existing child for endpoint ${endpoint}; Save Preferences creates missing children.")
        return null
    }
    return child
}

private Integer qubinoChildEndpoint(child) {
    if (!qubinoProfile().dual || !matchingSensorDevice() || !child || child.id == null) {
        log.warn 'Child command refused: unsupported identity or missing child.'
        return null
    }
    def endpoint = [1,2].find { ep ->
        def existing = qubinoAdoptChild(getChildDevice("${device.deviceNetworkId}-${ep}".toString()),ep)
        existing && existing.id != null && existing.id.toString() == child.id.toString()
    }
    if (endpoint == null) log.warn 'Child command refused: child identity or endpoint does not match this parent.'
    return endpoint
}

private void qubinoSendChildCommand(child,int value) {
    Integer endpoint = qubinoChildEndpoint(child)
    if (endpoint == null) return
    def commands = qubinoSwitchCommand(endpoint,value)
    if (commands) diagnosticSendZwave('switch') { new hubitat.device.HubMultiAction(commands,hubitat.device.Protocol.ZWAVE) }
}

def componentOn(child) { qubinoSendChildCommand(child,255) }
def componentOff(child) { qubinoSendChildCommand(child,0) }

def componentRefresh(child) {
    Integer endpoint = qubinoChildEndpoint(child)
    if (endpoint == null) return
    def expected = ["relay${endpoint}Switch","relay${endpoint}Power","relay${endpoint}Energy"].collect { it.toString() }
    if (!diagnosticStartRequest('refresh',expected,33)) return
    diagnosticSendZwave('refresh') {
        new hubitat.device.HubMultiAction(delayBetween(qubinoRefreshCommands([endpoint]).collect { zwaveSecureEncap(it) },1000),
            hubitat.device.Protocol.ZWAVE)
    }
}

private void qubinoPublishChild(int endpoint,Map event) {
    if (!qubinoProfile().dual || !(endpoint in [1,2])) return
    def child = qubinoChild(endpoint)
    if (child) child.parse([event])
}

def installed() { qubinoSetup() }
def updated() { qubinoSetup() }

private void qubinoSetup() {
    if (!qubinoProfile().dual && !qubinoFlush1()) return
    qubinoEnsureChildren()
    qubinoPowerFreshnessTimeout(true)
}

// Flush 2 sums relays 1/2; Flush 1 tracks its single relay under key 0 (root and EP1 are the same relay).
private List qubinoFreshnessEndpoints() { qubinoProfile().dual ? [1,2] : [0] }

private long qubinoPowerMaxAge() {
    def minutes = settings?.powerFreshnessMinutes
    return (minutes instanceof Number && minutes >= 3 && minutes <= 1440 ? minutes.longValue() : 15L) * 60000L
}

private BigDecimal qubinoRelaySum(Map readings) {
    return (readings['1'].value.toString() as BigDecimal) + (readings['2'].value.toString() as BigDecimal)
}

// Steady loads may not report (power thresholds, periodic reports disabled): read an ageing relay once before it goes stale.
def qubinoPowerFreshnessTimeout(boolean pollMissing = false) {
    if (!qubinoProfile().dual && !qubinoFlush1()) return
    def readings = state.qubinoPowerReadings instanceof Map ? state.qubinoPowerReadings : [:]
    long timestamp = now()
    long maxAge = qubinoPowerMaxAge()
    long pollAge = (long) (maxAge * 2 / 3)
    def missing = [], stale = [], deadlines = [], poll = []
    qubinoFreshnessEndpoints().each { endpoint ->
        def reading = readings[endpoint.toString()]
        if (!(reading instanceof Map) || !(reading.value instanceof Number) ||
            !(reading.at instanceof Number)) {
            missing << endpoint
            if (pollMissing) poll << endpoint
            return
        }
        boolean polled = reading.polledAt instanceof Number
        long age = timestamp - reading.at
        if (reading.at > timestamp || age >= maxAge) {
            stale << endpoint
        } else {
            deadlines << reading.at + (polled || age >= pollAge ? maxAge : pollAge)
        }
        if (reading.at <= timestamp && age >= pollAge && !polled) {
            poll << endpoint
            reading.polledAt = timestamp
        }
    }
    state.qubinoPowerReadings = readings
    if (qubinoFlush1()) {
        sendEvent(name:'powerStatus',value:missing ? 'Incomplete: no relay power report yet; last power is not current.' :
            (stale ? 'Stale: no relay power report within the freshness limit; last power is not current.' :
                'Fresh: the latest relay power report is within the freshness limit.'))
    } else if (missing || stale) {
        sendEvent(name:'totalPowerStatus',value:"Incomplete: missing endpoints ${missing ?: 'none'}; stale endpoints ${stale ?: 'none'}. Last power is not current.")
    } else {
        sendEvent(name:'power',value:qubinoRelaySum(readings),unit:'W')
        sendEvent(name:'totalPowerStatus',value:'Fresh: sum of the latest reports from both endpoints; not a root meter report.')
    }
    def pending = ((state.qubinoPollPending ?: []) + poll).unique().sort()
    if (pending && schedulerLeaseActive()) {
        // The oa@queryscheduler app sends the read; wake at lease expiry so a lost lease cannot drop it.
        state.qubinoPollPending = pending
        deadlines << state.schedulerLeaseUntil
    } else {
        state.remove('qubinoPollPending')
        qubinoPollRelays(pending)
    }
    unschedule('qubinoPowerFreshnessTimeout')
    if (deadlines) runIn(Math.max(1,Math.ceil((deadlines.min() - timestamp) / 1000.0).intValue()),'qubinoPowerFreshnessTimeout')
}

private void qubinoPollRelays(List endpoints) {
    if (!endpoints) return
    if (!matchingSensorDevice()) {
        log.warn 'Relay read refused: unsupported identity.'
        return
    }
    log.info "Reading relay state, power and energy for endpoints ${endpoints}."
    diagnosticSendZwave {
        new hubitat.device.HubMultiAction(delayBetween(qubinoRefreshCommands(endpoints).collect { zwaveSecureEncap(it) },500),
            hubitat.device.Protocol.ZWAVE)
    }
}

// Called once per queued query by the oa@queryscheduler app: renews the lease and reads only the relays
// whose power the freshness check marked due. A final refreshStatus is always published.
def schedulerPollTracked(seconds, String pollId) { schedulerPoll(seconds, pollId) }

def schedulerPoll(seconds, String pollId = null) {
    if (!diagnosticInteger(seconds, 30, 86400)) {
        diagnosticIssue('invalid', 'Scheduler lease must be a whole number of seconds from 30 to 86400; ignored.')
        diagnosticSchedulerSkip(pollId, 'invalid scheduler lease')
        return
    }
    if (!qubinoProfile().dual || !matchingSensorDevice()) {
        diagnosticSchedulerSkip(pollId, 'unsupported identity')
        return
    }
    if (!schedulerLeaseActive()) log.info "Relay freshness reads delegated to oa@queryscheduler for ${seconds.intValue()} s (renewable)."
    state.schedulerLeaseUntil = now() + seconds.longValue() * 1000L
    List endpoints = (state.qubinoPollPending ?: []).collect { it as int }
    if (!endpoints) {
        diagnosticSchedulerSkip(pollId, 'no relay power read due')
        return
    }
    if (state.diagnosticRequests?.refresh) {
        diagnosticSchedulerSkip(pollId, 'previous Refresh still pending')
        return
    }
    state.remove('qubinoPollPending')
    def expected = endpoints.collectMany { ep -> ["relay${ep}Switch","relay${ep}Power","relay${ep}Energy"].collect { it.toString() } }
    if (!diagnosticStartRequest('refresh',expected,33,pollId)) return
    qubinoPollRelays(endpoints)
}

private boolean schedulerLeaseActive() {
    def until = state.schedulerLeaseUntil
    if (until == null) return false
    if (now() < until) return true
    state.remove('schedulerLeaseUntil')
    log.warn 'oa@queryscheduler lease expired; driver freshness reads resumed.'
    return false
}

def "Temperature: Read"() {
    if (!matchingSensorDevice() || !(qubinoProfile().dual || qubinoFlush1())) {
        log.warn 'Temperature read refused: supported Flush 1 or Flush 2 Relays identity required.'
        return
    }
    return zwaveSecureEncap(qubinoFrame(qubinoFlush1() ? 4 : 3,zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType:1,scale:0)))
}

def zwaveEvent(hubitat.zwave.commands.multichannelv4.MultiChannelCmdEncap command) {
    def sources = qubinoProfile().dual ? [0,1,2,3] : (qubinoFlush1() ? [0,1,2,3,4] : [])
    if (!sources || command.bitAddress || command.destinationEndPoint != 0 ||
        !(command.sourceEndPoint instanceof Number) || !(command.sourceEndPoint.intValue() in sources)) {
        diagnosticIssue('unsupported','Unsupported multi-channel addressing; no relay state inferred.')
        return null
    }
    def inner = command.encapsulatedCommand(sensorDecodeVersions())
    if (!inner) {
        diagnosticIssue('malformed','Undecodable multi-channel report.')
        return false
    }
    return qubinoEndpointEvent(inner,command.sourceEndPoint.intValue())
}

def zwaveEvent(hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport command) { qubinoEndpointEvent(command,0) }
def zwaveEvent(hubitat.zwave.commands.basicv1.BasicReport command) { qubinoEndpointEvent(command,0) }
def zwaveEvent(hubitat.zwave.commands.meterv4.MeterReport command) { qubinoEndpointEvent(command,0) }

private Boolean qubinoEndpointEvent(hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport command,int endpoint) {
    return publishQubinoSwitch(endpoint,command.value)
}
private Boolean qubinoEndpointEvent(hubitat.zwave.commands.basicv1.BasicReport command,int endpoint) {
    return publishQubinoSwitch(endpoint,command.value)
}
// Null maps to Supervision No Support rather than Fail.
@SuppressWarnings('BooleanMethodReturnsNull')
private Boolean qubinoEndpointEvent(hubitat.zwave.commands.meterv4.MeterReport command,int endpoint) {
    if (command.scale2 != null && command.scale2 != 0) {
        diagnosticIssue('unsupported','Extended meter scale is not supported.')
        return null
    }
    return publishQubinoMeter(endpoint,command.meterType,command.rateType,command.scale,command.scaledMeterValue)
}
private Boolean qubinoEndpointEvent(hubitat.zwave.commands.sensormultilevelv5.SensorMultilevelReport command,int endpoint) {
    return publishQubinoTemperature(endpoint,command.sensorType,command.scale,command.scaledSensorValue)
}
// Null maps to Supervision No Support rather than Fail.
@SuppressWarnings('BooleanMethodReturnsNull')
private Boolean qubinoEndpointEvent(hubitat.zwave.Command command,int endpoint) {
    if (qubinoFlush1() && endpoint in [2,3]) {
        if (command.class.name == 'hubitat.zwave.commands.notificationv3.NotificationReport') {
            return qubinoInputNotification(endpoint,command.notificationType,command.event)
        }
        if (command.class.name == 'hubitat.zwave.commands.sensorbinaryv1.SensorBinaryReport') {
            def value = command.sensorValue
            if (value != 0 && value != 255) {
                diagnosticIssue('invalid','Invalid binary input value.')
                return false
            }
            return publishQubinoInput(endpoint,value == 255)
        }
    }
    if (command.class.name == 'hubitat.zwave.commands.notificationv3.NotificationReport') {
        diagnosticUnknownNativeNotification(command,endpoint)
        return null
    }
    diagnosticIssue('unsupported',"Unsupported endpoint ${endpoint} report ${command.class.simpleName}.")
    return null
}

private String qubinoAttribute(int endpoint,String suffix) {
    if (qubinoFlush1()) return endpoint in [0,1] ? suffix.toLowerCase(Locale.ROOT) : null
    if (!qubinoProfile().dual) return endpoint == 0 ? suffix.toLowerCase(Locale.ROOT) : null
    if (endpoint == 0) return "root${suffix}".toString()
    if (endpoint == 1 || endpoint == 2) return "relay${endpoint}${suffix}".toString()
    return null
}

// Null maps to Supervision No Support rather than Fail.
@SuppressWarnings('BooleanMethodReturnsNull')
private Boolean publishQubinoSwitch(int endpoint,value) {
    String name = qubinoAttribute(endpoint,'Switch')
    if (!name) {
        diagnosticIssue('unsupported','Switch report is not from a relay endpoint.')
        return null
    }
    if (value != 0 && value != 255) {
        diagnosticIssue('invalid','Invalid binary switch value.')
        return false
    }
    def stateValue = value == 255 ? 'on' : 'off'
    diagnosticPublish(name:name,value:stateValue)
    if (qubinoProfile().dual && endpoint == 0) sendEvent(name:'switch',value:stateValue)
    qubinoPublishChild(endpoint,[name:'switch',value:stateValue])
    return true
}

// Null maps to Supervision No Support rather than Fail.
@SuppressWarnings('BooleanMethodReturnsNull')
private Boolean publishQubinoMeter(int endpoint,type,rate,scale,value) {
    def scales = qubinoProfile().dual || qubinoFlush1() ? [0,2] : [0,2,4,5]
    if (type != 1 || rate != 1 || !(scale instanceof Number) || scale.intValue() != scale ||
        !scales.contains(scale.intValue())) {
        diagnosticIssue('unsupported','Meter is not a supported electric import measurement for this model.')
        return null
    }
    def measurement = powerMeterDefinition(scale.intValue())
    String name = qubinoAttribute(endpoint,measurement.name.capitalize())
    if (!name) {
        diagnosticIssue('unsupported','Meter report is not from a relay endpoint.')
        return null
    }
    if (!powerMeterFinite(value) || value < 0) {
        diagnosticIssue('invalid','Invalid electric meter value.')
        return false
    }
    diagnosticPublish(name:name,value:value,unit:measurement.unit)
    if (qubinoFlush1() && scale == 2) {
        def readings = state.qubinoPowerReadings instanceof Map ? state.qubinoPowerReadings : [:]
        readings['0'] = [value:value,at:now()]
        state.qubinoPowerReadings = readings
        qubinoPowerFreshnessTimeout()
    }
    if (qubinoProfile().dual && endpoint in [1,2]) {
        qubinoPublishChild(endpoint,[name:measurement.name,value:value,unit:measurement.unit])
        if (scale == 2) {
            def readings = state.qubinoPowerReadings instanceof Map ? state.qubinoPowerReadings : [:]
            readings[endpoint.toString()] = [value:value,at:now()]
            state.qubinoPowerReadings = readings
            qubinoPowerFreshnessTimeout()
        } else {
            def energies = state.qubinoEnergyReadings instanceof Map ? state.qubinoEnergyReadings : [:]
            energies[endpoint.toString()] = [value:value]
            state.qubinoEnergyReadings = energies
            if (energies['1'] instanceof Map && energies['2'] instanceof Map) {
                sendEvent(name:'energy',value:qubinoRelaySum(energies),unit:measurement.unit)
            }
        }
    }
    return true
}

// Hook called by the including driver or the shared sensor/diagnostics libraries.
@SuppressWarnings('UnusedPrivateMethod')
private Boolean publishSensorMeasurement(type,scale,value) { publishQubinoTemperature(0,type,scale,value) }
// Null maps to Supervision No Support rather than Fail.
@SuppressWarnings('BooleanMethodReturnsNull')
private Boolean publishQubinoTemperature(int endpoint,type,scale,value) {
    def endpoints = qubinoProfile().dual ? [0,3] : (qubinoFlush1() ? [0,4] : [])
    if (!(endpoint in endpoints) || type != 1 || (scale != 0 && scale != 1)) {
        diagnosticIssue('unsupported','Report cannot establish the optional temperature sensor measurement.')
        return null
    }
    if (!(value instanceof Number) || !Double.isFinite(value.doubleValue())) {
        diagnosticIssue('invalid','Invalid temperature measurement.')
        return false
    }
    return diagnosticPublish(name:'temperature',value:value,unit:scale == 0 ? 'C' : 'F')
}

// I2/I3 report the notification type chosen by parameter 100/101 (manual v2.2): type -> "detected" event.
private Map qubinoInputEvents() { [1:2,2:2,3:2,4:2,5:2,7:8] }

// Null maps to Supervision No Support rather than Fail.
@SuppressWarnings('BooleanMethodReturnsNull')
private Boolean publishQubinoInput(int endpoint,boolean active) {
    if (!qubinoFlush1() || !(endpoint in [2,3])) {
        diagnosticIssue('unsupported','Input report is not from input endpoint 2 or 3.')
        return null
    }
    return diagnosticPublish(name:"endpoint${endpoint}Input".toString(),value:active ? 'active' : 'inactive')
}

// Null maps to Supervision No Support rather than Fail.
@SuppressWarnings('BooleanMethodReturnsNull')
private Boolean qubinoInputNotification(int endpoint,type,event) {
    if (!diagnosticInteger(type,0,255) || !diagnosticInteger(event,0,255)) {
        diagnosticIssue('invalid','Invalid input notification type or event.')
        return false
    }
    def detected = qubinoInputEvents()[type.intValue()]
    if (detected == null || !(event.intValue() in [0,detected])) {
        diagnosticIssue('unsupported',"Input notification type ${type} event ${event} is not a documented I2/I3 state; no input state inferred.")
        return null
    }
    return publishQubinoInput(endpoint,event.intValue() == detected)
}

// The shared parser handles a null result as an unhandled entry.
@SuppressWarnings('BooleanMethodReturnsNull')
private Boolean qubinoInputJson(Map message,Map entry,int endpoint) {
    if (entry.notificationEvent instanceof Map) {
        return qubinoInputNotification(endpoint,entry.notificationEvent.type,entry.notificationEvent.event)
    }
    if (entry.request instanceof Map) return null
    def specific = entry.metadata instanceof Map ? entry.metadata.ccSpecific : null
    if (message.cc == 0x30 && message.cmd == 3 && entry.property == 'Any' && entry.newValue instanceof Boolean) {
        return publishQubinoInput(endpoint,entry.newValue)
    }
    if (message.cc == 0x71 && message.cmd == 5 && specific instanceof Map && entry.containsKey('newValue')) {
        return qubinoInputNotification(endpoint,specific.notificationType,entry.newValue)
    }
    return null
}

// Hook for oa.zwaveSensorCommon; the shared parser handles a null result as an unhandled entry.
@SuppressWarnings(['UnusedPrivateMethod', 'BooleanMethodReturnsNull'])
private Boolean sensorSpecificJson(Map message,Map entry) {
    int endpoint = message.ep.intValue()
    if (qubinoFlush1() && endpoint in [2,3]) return qubinoInputJson(message,entry,endpoint)
    if (entry.request instanceof Map) {
        def response = entry.response
        if (message.cc == 0x25 && message.cmd == 3 && entry.request.args == [] &&
            response instanceof Map && response.currentValue instanceof Boolean) {
            return publishQubinoSwitch(endpoint,response.currentValue ? 255 : 0)
        }
        if (message.cc == 0x20 && message.cmd == 3 && entry.request.args == [] && response instanceof Map) {
            return publishQubinoSwitch(endpoint,response.currentValue)
        }
        if (message.cc == 0x32 && message.cmd == 2 && entry.request.args instanceof List &&
            entry.request.args.size() == 2 && response instanceof Map && response.scale instanceof Map &&
            entry.request.args[0] == response.scale.key && entry.request.args[1] == response.rateType) {
            return publishQubinoMeter(endpoint,response.type,response.rateType,response.scale.key,response.value)
        }
        if (message.cc == 0x31 && message.cmd == 5 && entry.request.args == [1] &&
            response instanceof Map && response.scale instanceof Map) {
            return publishQubinoTemperature(endpoint,1,response.scale.key,response.value)
        }
        return null
    }
    if (message.cc == 0x25 && message.cmd == 3 && entry.property == 'currentValue' && entry.newValue instanceof Boolean) {
        return publishQubinoSwitch(endpoint,entry.newValue ? 255 : 0)
    }
    if (message.cc == 0x20 && message.cmd == 3 && entry.property == 'currentValue') {
        return publishQubinoSwitch(endpoint,entry.newValue)
    }
    def specific = entry.metadata instanceof Map ? entry.metadata.ccSpecific : null
    if (message.cc == 0x32 && message.cmd == 2 && entry.property == 'value' && specific instanceof Map) {
        return publishQubinoMeter(endpoint,specific.meterType,specific.rateType,specific.scale,entry.newValue)
    }
    if (message.cc == 0x31 && message.cmd == 5 && specific instanceof Map) {
        return publishQubinoTemperature(endpoint,specific.sensorType,specific.scale,entry.newValue)
    }
    return null
}
