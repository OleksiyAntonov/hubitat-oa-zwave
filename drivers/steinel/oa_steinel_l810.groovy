#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon

metadata {
    definition(name:'oa@steinel-l810',namespace:'oa',author:'Local',singleThreaded:true) {
        sensorMetadata()
        ['Switch','SwitchLevel','ChangeLevel','MotionSensor','IlluminanceMeasurement','Refresh'].each { capability it }
        attribute 'deviceSystemStatus','string'
        attribute 'selfReportStatus','string'
        attribute 'lastSelfReportAt','string'
        command 'Diag Illuminance: Get With Scale'
        diagnosticSchedulerMetadata('Read the lamp level when due; read illuminance while self-reporting is silent.')
    }
    preferences {
        input name:'startupRefreshEnabled', type:'bool', title:'Read actual state after hub start', defaultValue:true,
            description:'Sends read-only lamp level, illuminance and motion Get commands 7-8 minutes after hub start or Initialize; never switches the lamp.'
        input name:'pollingEnabled', type:'bool', title:'Enable scheduler polling', defaultValue:true,
            description:'Lets oa@queryscheduler read the lamp level (one Multilevel Switch Get) to catch missed on/off reports. The driver never polls on its own and never switches the lamp.'
        input name:'pollingIntervalSeconds', type:'number', title:'Polling period (seconds)', defaultValue:300, range:'30..86400',
            description:'Whole seconds from 30 to 86400; default 300 s. Shorter periods add Z-Wave traffic on the lamp\'s route.'
        input name:'selfReportTimeoutMinutes', type:'number', title:'Self-report silence limit (minutes)', defaultValue:30, range:'20..1440',
            description:'Whole minutes from 20 to 1440; default 30. The lamp normally sends illuminance every 15 min. Without its own illuminance or motion report for this long, selfReportStatus becomes Silent.'
        input name:'illuminanceFallbackSeconds', type:'number', title:'Illuminance read period while silent (seconds)', defaultValue:600, range:'300..3600',
            description:'Whole seconds from 300 to 3600; default 600. Only while Silent, scheduler polls add one read-only Illuminance Get when no illuminance was received or requested for this long.'
    }
}

def installed() { steinelSelfReportCheck() }

def updated() { steinelSelfReportCheck() }

// Called by diagnostics initialize() at hub start: read lamp level and motion once, never set them.
def productInitialize() {
    steinelSelfReportCheck()
    unschedule('steinelStartupRefresh')
    if (settings?.startupRefreshEnabled == false) return
    int seconds = diagnosticStartupReadDelaySeconds()
    runIn(seconds, 'steinelStartupRefresh')
    log.info "Startup state read scheduled in ${seconds} s; last-known lamp and motion state retained until a report."
}

def steinelStartupRefresh() {
    def commands = refresh()
    if (commands) diagnosticSendZwave('refresh') { new hubitat.device.HubMultiAction(commands, hubitat.device.Protocol.ZWAVE) }
}

// The lamp can stop sending its own motion and illuminance reports while still answering Gets.
// A scheduler-managed level read catches missed on/off changes. While self-reporting is silent it also reads
// illuminance. Only oa@queryscheduler calls this; there is no own polling chain.
// A final refreshStatus is always published so the app never waits for a query that was not sent.
def schedulerPollTracked(seconds, String pollId) { schedulerPoll(seconds, pollId) }

def schedulerPoll(seconds, String pollId = null) {
    state.steinelLastSchedulerPollAt = diagnosticTimestamp()
    if (!diagnosticInteger(seconds,30,86400)) {
        diagnosticIssue('invalid','Scheduler lease must be a whole number of seconds from 30 to 86400; ignored.')
        diagnosticSchedulerSkip(pollId, 'invalid scheduler lease')
        return
    }
    Integer interval = steinelPollingInterval()
    if (interval == null) {
        diagnosticSchedulerSkip(pollId, 'driver polling disabled, invalid or unsupported')
        return
    }
    long timestamp = now()
    boolean silent = steinelCheckSelfReports(timestamp)
    long period = interval * 1000L
    def due = state.steinelPollDue
    // A shortened period takes effect at once; a first call polls immediately.
    long next = due instanceof Number ? Math.min(due.longValue(),timestamp + period) : timestamp
    state.steinelPollDue = next
    boolean levelDue = timestamp >= next
    boolean luxDue = silent && steinelIlluminanceDue(timestamp)
    if (!levelDue && !luxDue) {
        diagnosticSchedulerSkip(pollId, 'no lamp level or illuminance read due')
        return
    }
    if (state.diagnosticRequests?.refresh) {
        diagnosticSchedulerSkip(pollId, 'previous Refresh still pending')
        return
    }
    if (levelDue) {
        while (next <= timestamp) next += period
        state.steinelPollDue = next
    }
    if (luxDue) state.steinelSensorGetAt = timestamp
    List expected = (levelDue ? ['switch'] : []) + (luxDue ? ['illuminance'] : [])
    // An offline-marked node publishes Blocked here; due times still advance to avoid repeats.
    if (!diagnosticStartRequest('refresh',expected,sensorProfile().refreshTimeout,pollId)) return
    List commands = (levelDue ? [zwave.switchMultilevelV2.switchMultilevelGet().format()] : []) +
        (luxDue ? [illuminanceGetWithScale()] : [])
    diagnosticSendZwave('refresh') {
        commands.size() == 1 ?
            new hubitat.device.HubAction(zwaveSecureEncap(commands[0]),hubitat.device.Protocol.ZWAVE) :
            new hubitat.device.HubMultiAction(delayBetween(commands.collect { zwaveSecureEncap(it) },1000),
                hubitat.device.Protocol.ZWAVE)
    }
}

// Own (unsolicited) reports are illuminance or motion reports received more than 40 s after this
// driver last requested either; Get responses and level reports never count. A missing baseline
// starts at the first check, so a lamp already silent at install is flagged after the full limit.
def steinelSelfReportCheck() {
    if (!matchingSensorDevice()) {
        unschedule('steinelSelfReportCheck')
        return
    }
    steinelCheckSelfReports(now(), true)
}

private boolean steinelCheckSelfReports(long timestamp, boolean arm = false) {
    if (!(state.steinelSelfReportAt instanceof Number)) state.steinelSelfReportAt = timestamp
    long limit = steinelSettingInteger('selfReportTimeoutMinutes',30,20,1440) * 60000L
    long last = state.steinelSelfReportAt.longValue()
    long remaining = last + limit - timestamp
    if (remaining > 0) {
        if (arm) runIn((int) ((remaining + 999L).intdiv(1000L)), 'steinelSelfReportCheck')
        return false
    }
    if (arm) unschedule('steinelSelfReportCheck')
    if (state.steinelSelfReportSilent != true) {
        state.steinelSelfReportSilent = true
        String since = new Date(last).format("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", TimeZone.getTimeZone('UTC'))
        String lastPoll = state.steinelLastSchedulerPollAt ?: 'none observed'
        String detail = "Silent: no own illuminance or motion report since ${since} (limit ${limit.intdiv(60000)} min). " +
            "Last scheduler invocation: ${lastPoll}. Fallback illuminance reads require the scheduler; motion is not polled."
        sendEvent(name:'selfReportStatus',value:detail,isStateChange:true)
        diagnosticIssue('selfReportSilent',"${detail} Check or power-cycle the lamp.")
    }
    return true
}

private boolean steinelIlluminanceDue(long timestamp) {
    long period = steinelSettingInteger('illuminanceFallbackSeconds',600,300,3600) * 1000L
    long last = [state.steinelIlluminanceAt,state.steinelSensorGetAt].findAll { it instanceof Number }
        .collect { it.longValue() }.max() ?: 0L
    return timestamp - last >= period
}

private int steinelSettingInteger(String name,int fallback,int min,int max) {
    def value = settings?."${name}"
    if (value == null) return fallback
    if (!diagnosticInteger(value,min,max)) {
        diagnosticIssue('invalid',"${name} must be a whole number from ${min} to ${max}; default ${fallback} used.")
        return fallback
    }
    return value.intValue()
}

private void steinelObserveSensorReport(boolean illuminance) {
    long timestamp = now()
    if (illuminance) state.steinelIlluminanceAt = timestamp
    def requested = state.steinelSensorGetAt
    if (requested instanceof Number && timestamp - requested.longValue() <= 40000L) return
    state.steinelSelfReportAt = timestamp
    String at = diagnosticTimestamp()
    sendEvent(name:'lastSelfReportAt',value:at)
    if (state.steinelSelfReportSilent != false) {
        boolean recovered = state.steinelSelfReportSilent == true
        state.steinelSelfReportSilent = false
        sendEvent(name:'selfReportStatus',value:"OK: own ${illuminance ? 'illuminance' : 'motion'} report at ${at}.",
            isStateChange:true)
        steinelSelfReportCheck()
        if (recovered) log.info 'Self-reporting resumed; illuminance fallback reads stopped.'
    }
}

private Integer steinelPollingInterval() {
    if (settings?.pollingEnabled == false) return null
    if (!matchingSensorDevice()) {
        log.warn 'Steinel polling blocked: unknown or unsupported fingerprint; last-known state retained.'
        return null
    }
    def seconds = settings?.pollingIntervalSeconds
    if (seconds == null) return 300
    if (!diagnosticInteger(seconds,30,86400)) {
        diagnosticIssue('invalid','Steinel polling period must be a whole number of seconds from 30 to 86400; polling stopped.')
        return null
    }
    return seconds.intValue()
}

private Map sensorProfile() {
    [fingerprint:'0271/0001/1A75', parameters:[1,2,3,4,6,8,9,10,11,12,13,14,15,16],
     endpoints:[0,1,2,3], refreshExpected:['switch','illuminance','motion'],
     refreshTimeout:35, extraJsonReports:true]
}

private Map sensorCommandVersions() {
    [0x20:1,0x25:1,0x26:2,0x31:5,0x60:4,0x70:1,0x71:3,0x98:1,0x6C:1]
}

private List sensorRefreshCommands() {
    state.steinelSensorGetAt = now()
    [zwave.switchMultilevelV2.switchMultilevelGet().format(),
     illuminanceGetWithScale(),
     zwave.notificationV3.notificationGet(notificationType:7,event:8).format()]
}

def "Diag Illuminance: Get With Scale"() {
    if (!matchingSensorDevice()) {
        log.warn 'Illuminance Get refused: unsupported or unknown sensor fingerprint.'
        return
    }
    log.info 'Requesting illuminance with reported scale; a missing response is unknown.'
    state.steinelSensorGetAt = now()
    return zwaveSecureEncap(illuminanceGetWithScale())
}

private String illuminanceGetWithScale() {
    def request = zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType:3)
    return request.getJsonCMD(0x31,'get',[3],0x05)
}

def on() { steinelSetLevel(255,0) }
def off() { steinelSetLevel(0,0) }

def setLevel(Number level, Number duration = 0) {
    if (!(level instanceof Number) || level.intValue() != level || level < 0 || level > 100 ||
        !(duration instanceof Number) || duration.intValue() != duration || duration < 0 || duration > 127) {
        log.warn 'Set Level refused: integer level 0-100 and duration 0-127 required.'
        return
    }
    return steinelSetLevel(level == 100 ? 99 : level.intValue(),duration.intValue())
}

private def steinelSetLevel(int value,int duration) {
    if (!matchingSensorDevice()) {
        log.warn 'Lighting command refused: unsupported or unknown fingerprint.'
        return
    }
    def expected = ["switch:${value == 0 ? 'off' : 'on'}".toString()]
    if (value != 255) expected << "level:${value == 99 ? 100 : value}".toString()
    if (!diagnosticStartRequest('switch',expected,duration + 32)) return null
    return delayBetween([
        zwaveSecureEncap(zwave.switchMultilevelV2.switchMultilevelSet(value:value,dimmingDuration:duration).format()),
        zwaveSecureEncap(zwave.switchMultilevelV2.switchMultilevelGet().format())],1000)
}

def startLevelChange(String direction) {
    if (!matchingSensorDevice() || !(direction in ['up','down'])) {
        log.warn 'Start Level Change refused: unsupported identity or direction.'
        return
    }
    return zwaveSecureEncap(zwave.switchMultilevelV1.switchMultilevelStartLevelChange(
        upDown:direction == 'down' ? 1 : 0,ignoreStartLevel:1,startLevel:0).format())
}

def stopLevelChange() {
    if (!matchingSensorDevice()) {
        log.warn 'Stop Level Change refused: unsupported or unknown fingerprint.'
        return
    }
    return delayBetween([zwaveSecureEncap(zwave.switchMultilevelV1.switchMultilevelStopLevelChange().format()),
        zwaveSecureEncap(zwave.switchMultilevelV2.switchMultilevelGet().format())],1000)
}

def zwaveEvent(hubitat.zwave.commands.multichannelv4.MultiChannelCmdEncap command) {
    if (command.bitAddress || command.destinationEndPoint != 0 ||
        !(command.sourceEndPoint instanceof Number) || !(command.sourceEndPoint.intValue() in [1,2,3])) {
        diagnosticIssue('unsupported','Unsupported multi-channel addressing.')
        return null
    }
    def inner = command.encapsulatedCommand(sensorCommandVersions())
    if (!inner) {
        diagnosticIssue('malformed','Undecodable multi-channel report.')
        return false
    }
    return steinelEndpointEvent(inner,command.sourceEndPoint.intValue())
}

def zwaveEvent(hubitat.zwave.commands.switchmultilevelv2.SwitchMultilevelReport command) {
    return steinelLevel(command.value)
}
def zwaveEvent(hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport command) {
    return steinelBinary(command.value)
}
def zwaveEvent(hubitat.zwave.commands.basicv1.BasicReport command) {
    return steinelLevel(command.value)
}
def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    diagnosticLegacyAlarmReport(command,0)
    return steinelMotion(command.notificationType,command.event,command.eventParameter)
}

private Boolean steinelEndpointEvent(hubitat.zwave.commands.switchmultilevelv2.SwitchMultilevelReport command,int endpoint) {
    return endpoint == 1 ? steinelLevel(command.value) : steinelWrongEndpoint()
}
private Boolean steinelEndpointEvent(hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport command,int endpoint) {
    return endpoint == 1 ? steinelBinary(command.value) : steinelWrongEndpoint()
}
private Boolean steinelEndpointEvent(hubitat.zwave.commands.basicv1.BasicReport command,int endpoint) {
    return endpoint == 1 ? steinelLevel(command.value) : steinelWrongEndpoint()
}
private Boolean steinelEndpointEvent(hubitat.zwave.commands.notificationv3.NotificationReport command,int endpoint) {
    diagnosticLegacyAlarmReport(command,endpoint)
    return endpoint == 2 && command.notificationType == 7 ?
        steinelMotion(command.notificationType,command.event,command.eventParameter) : steinelWrongEndpoint()
}
private Boolean steinelEndpointEvent(hubitat.zwave.commands.sensormultilevelv5.SensorMultilevelReport command,int endpoint) {
    return endpoint == 3 ? publishSensorMeasurement(command.sensorType,command.scale,command.scaledSensorValue) : steinelWrongEndpoint()
}
private Boolean steinelEndpointEvent(hubitat.zwave.Command command,int endpoint) { steinelWrongEndpoint() }
private Boolean steinelWrongEndpoint() {
    diagnosticIssue('unsupported','Report does not belong to this endpoint; previous state retained.')
    return null
}

private Boolean steinelLevel(value) {
    if (value == 255) return diagnosticPublish(name:'switch',value:'on')
    if (!(value instanceof Number) || value.intValue() != value || value < 0 || value > 99) {
        diagnosticIssue('invalid','Invalid dimmer value; previous state retained.')
        return false
    }
    diagnosticPublish(name:'level',value:value == 99 ? 100 : value,unit:'%')
    return diagnosticPublish(name:'switch',value:value == 0 ? 'off' : 'on')
}

private Boolean steinelBinary(value) {
    if (value != 0 && value != 255) {
        diagnosticIssue('invalid','Invalid binary switch report.')
        return false
    }
    return diagnosticPublish(name:'switch',value:value == 0 ? 'off' : 'on')
}

private Boolean steinelMotion(type,event,parameters) {
    if (type == 9 && (event == 3 || event == 4)) {
        String status = event == 3 ? 'hardware failure reported' : 'software failure reported'
        diagnosticIssue('alarmStatus',"Device system notification: ${status}; verify the device.")
        return diagnosticPublish(name:'deviceSystemStatus',value:status)
    }
    if (type == 7 && event == 8) return steinelPublishMotion('active')
    if (type == 7 && event == 0 && parameters instanceof List &&
        parameters.size() == 1 && parameters[0] == 8) return steinelPublishMotion('inactive')
    diagnosticIssue('unsupported','Unrelated or ambiguous notification; motion state retained.')
    return null
}

private Boolean steinelPublishMotion(String value) {
    steinelObserveSensorReport(false)
    return diagnosticPublish(name:'motion',value:value)
}

private Boolean publishSensorMeasurement(type,scale,value) {
    def result = sensorMeasurement([3:[name:'illuminance',units:[1:'lx'],min:0]],type,scale,value)
    if (result == true) steinelObserveSensorReport(true)
    return result
}

private Boolean sensorSpecificJson(Map message,Map entry) {
    int ep = message.ep.intValue()
    if (entry.request instanceof Map) {
        if (ep == 0 && message.cc == 0x26 && message.cmd == 3 &&
            entry.request.args == [] && entry.response instanceof Map) return steinelLevel(entry.response.currentValue)
        if (ep == 3 && message.cc == 0x31 && message.cmd == 5 && entry.request.args == [3] &&
            entry.response instanceof Map && entry.response.scale instanceof Map) {
            def result = publishSensorMeasurement(3,entry.response.scale.key,entry.response.value)
            if (result == true) {
                diagnosticDebug "Illuminance Get with reported scale: value=${entry.response.value}, scale=${entry.response.scale.key} (1=lx)."
            }
            return result
        }
        if (ep in [0,2] && message.cc == 0x71 && message.cmd == 5 &&
            entry.request.args == [[notificationType:7,notificationEvent:8]] && entry.response instanceof Map) {
            def parameters = entry.response.eventParameters
            return steinelMotion(7,entry.response.notificationEvent,
                parameters instanceof Number ? [parameters] : parameters)
        }
        steinelJsonContext(message,entry,true)
        return null
    }
    def specific = entry.metadata instanceof Map ? entry.metadata.ccSpecific : null
    if (ep in [0,1] && message.cc == 0x26 && message.cmd == 3 && entry.property == 'duration' &&
        entry.propertyKey == null) {
        diagnosticDebug 'Multilevel Switch duration used only to schedule confirmation.'
        return true
    }
    if (ep in [0,1] && message.cc == 0x26 && message.cmd == 3 && entry.property == 'targetValue' &&
        entry.propertyKey == null) {
        // The lamp sends no final report after a fade; its target is the settled state.
        def result = steinelLevel(entry.newValue)
        if (result == true) steinelScheduleConfirm(message)
        return result
    }
    if (ep in [0,1] && message.cc == 0x26 && message.cmd == 3 && entry.property == 'currentValue') {
        def target = steinelSibling(message,'targetValue')
        if (target instanceof Number && target != entry.newValue) {
            diagnosticDebug 'Ignored transitional Multilevel Switch currentValue; target is authoritative.'
            return true
        }
        return steinelLevel(entry.newValue)
    }
    if (ep in [0,1] && message.cc == 0x20 && message.cmd == 3 && entry.property == 'currentValue')
        return steinelLevel(entry.newValue)
    if (ep in [0,1] && message.cc == 0x25 && message.cmd == 3 && entry.property == 'currentValue' &&
        entry.newValue instanceof Boolean) return steinelBinary(entry.newValue ? 255 : 0)
    if (ep == 3 && message.cc == 0x31 && message.cmd == 5 && specific instanceof Map)
        return publishSensorMeasurement(specific.sensorType,specific.scale,entry.newValue)
    if (ep in [0,2] && message.cc == 0x71 && message.cmd == 5 && entry.property == 'Home Security' &&
        entry.propertyKey == 'Motion sensor status' && entry.newValue in [0,8])
        return steinelPublishMotion(entry.newValue == 0 ? 'inactive' : 'active')
    steinelJsonContext(message,entry,false)
    return null
}

private def steinelSibling(Map message,String property) {
    def entry = message.values.find { it instanceof Map && it.property == property && it.propertyKey == null &&
        !(it.request instanceof Map) }
    return entry?.newValue
}

private void steinelScheduleConfirm(Map message) {
    def current = steinelSibling(message,'currentValue')
    def duration = steinelSibling(message,'duration')
    int seconds = 0
    if (duration instanceof Number && duration > 0) seconds = duration.intValue()
    if (duration instanceof Map && duration.value instanceof Number && duration.value > 0)
        seconds = duration.value.intValue() * (duration.unit == 'minutes' ? 60 : 1)
    def target = steinelSibling(message,'targetValue')
    if (seconds == 0 && !(current instanceof Number && current != target)) return
    runIn(Math.min(seconds,600) + 3,'steinelConfirmLevel')
}

def steinelConfirmLevel() {
    if (!matchingSensorDevice()) return
    diagnosticDebug 'Confirming Multilevel Switch state after transition.'
    diagnosticSendZwave {
        new hubitat.device.HubAction(zwaveSecureEncap(zwave.switchMultilevelV2.switchMultilevelGet().format()),
            hubitat.device.Protocol.ZWAVE)
    }
}

private void steinelJsonContext(Map message,Map entry,boolean request) {
    def safeNumber = { value -> value instanceof Number && value.intValue() == value &&
        value >= 0 && value <= 255 ? value.toString() : 'other' }
    def allowed = ['currentValue','targetValue','duration','Home Security','Motion sensor status',
                   'alarmType','alarmLevel']
    if (request) {
        def args = entry.request.args
        String argument = args == [] ? 'none' :
            (args == [3] ? 'sensor-type-3' : (args == [3,1] ? 'sensor-type-3-scale-1' : 'other'))
        def keys = ['currentValue','targetValue','duration','value','scale','notificationEvent','eventParameters']
        String fields = entry.response instanceof Map ?
            keys.findAll { entry.response.containsKey(it) }.join(',') : 'not-map'
        String responseType = entry.response == null ? 'null' : (entry.response instanceof Number ? 'number' :
            (entry.response instanceof Map ? 'map' : 'other'))
        diagnosticDebug "Unhandled Steinel JS Get: cc=${safeNumber(message.cc)}, cmd=${safeNumber(message.cmd)}, ep=${message.ep}, argument=${argument}, response fields=${fields ?: 'none'}, response type=${responseType}."
    } else {
        String property = entry.property in allowed ? entry.property : 'other'
        String key = entry.propertyKey in allowed ? entry.propertyKey : (entry.propertyKey == null ? 'none' : 'other')
        def value = entry.newValue
        String valueType = value == null ? 'null' : (value instanceof Number ? 'number' :
            (value instanceof Boolean ? 'boolean' : (value instanceof Map ? 'map' : (value instanceof List ? 'list' : 'other'))))
        diagnosticDebug "Unhandled Steinel JS update: cc=${safeNumber(message.cc)}, cmd=${safeNumber(message.cmd)}, ep=${message.ep}, property=${property}, key=${key}, value type=${valueType}."
    }
}

// Listening/FLiRS node: consecutive switch/refresh timeouts mark it offline and block further commands.
private boolean diagnosticHealthTracking() { true }
