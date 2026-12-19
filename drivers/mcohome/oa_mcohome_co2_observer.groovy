#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon

metadata {
    definition(name:'oa@mcohome-co2-observer',namespace:'oa',author:'Local', singleThreaded: true) {
        sensorMetadata()
        capability 'CarbonDioxideMeasurement'
        capability 'RelativeHumidityMeasurement'
        capability 'TemperatureMeasurement'
        capability 'Refresh'
        attribute 'co2AlarmEvent','number'
        command 'Diag Read-only: Probe undocumented values'
        diagnosticSchedulerMetadata('Suspend own polling for 30-86400 s and request due measurements.')
    }
    preferences {
        input name: 'pollingEnabled', type: 'bool', title: 'Enable polling', defaultValue: true,
            description: 'Read CO2, humidity and temperature periodically; never write parameters or associations.'
        mcohomePollingMeasurements().each { name, measurement ->
            input name: measurement.setting, type: 'number', title: "${measurement.title} polling period (seconds)",
                defaultValue: measurement.interval, range: '30..86400',
                description: "Whole seconds from 30 to 86400; default ${measurement.interval}. Short periods increase Z-Wave traffic."
        }
    }
}

// Polled measurements in request order, with their own period preference and default.
private Map mcohomePollingMeasurements() {
    [carbonDioxide: [type: 0x11, title: 'CO2', setting: 'co2PollingSeconds', interval: 100],
     humidity: [type: 5, title: 'Humidity', setting: 'humidityPollingSeconds', interval: 260],
     temperature: [type: 1, title: 'Temperature', setting: 'temperaturePollingSeconds', interval: 180]]
}

def installed() { scheduleMcohomePolling() }

def updated() { scheduleMcohomePolling() }

def productInitialize() { scheduleMcohomePolling() }

// Listening/FLiRS node: consecutive switch/refresh timeouts mark it offline and block further commands.
private boolean diagnosticHealthTracking() { true }

private void scheduleMcohomePolling() {
    unschedule('mcohomePoll')
    state.remove('mcohomePollDue')
    Map intervals = mcohomePollingIntervals()
    if (intervals != null) {
        long start = now()
        state.mcohomePollDue = intervals.collectEntries { name, seconds -> [(name): start + seconds * 1000L] }
        runIn(intervals.values().min(), 'mcohomePoll')
        log.info "MCOHome polling scheduled: CO2 every ${intervals.carbonDioxide} s, " +
            "temperature every ${intervals.temperature} s, humidity every ${intervals.humidity} s."
    } else if (settings?.pollingEnabled == false) {
        log.info 'MCOHome polling disabled; manual Refresh is unchanged.'
    }
}

private Map mcohomePollingIntervals() {
    if (settings?.pollingEnabled == false) return null
    if (!matchingSensorDevice()) {
        log.warn 'MCOHome polling blocked: unknown or unsupported fingerprint; last-known values retained.'
        return null
    }
    Map intervals = [:]
    for (entry in mcohomePollingMeasurements()) {
        def seconds = settings?.get(entry.value.setting)
        if (seconds == null) {
            intervals[entry.key] = entry.value.interval
        } else if (diagnosticInteger(seconds, 30, 86400)) {
            intervals[entry.key] = seconds.intValue()
        } else {
            diagnosticIssue('invalid', "MCOHome ${entry.value.title} polling period must be whole seconds from 30 to 86400; polling stopped.")
            return null
        }
    }
    return intervals
}

// Each measurement advances by whole periods from its previous due time, so polling cycles coarser
// than a period (queued scheduler cycles) still keep the configured long-term average. A slack of a
// quarter period (at most 30 s) absorbs queue jitter; after a long pause the period restarts from now.
private Map mcohomeDuePlan(Map intervals) {
    long t = now()
    Map due = [:] + (state.mcohomePollDue ?: [:])
    List names = []
    intervals.each { name, seconds ->
        long period = seconds * 1000L
        long slack = Math.min(period.intdiv(4), 30000L)
        Long next = due[name] as Long
        if (next != null && next - slack > t) return
        long advanced = (next ?: t) + period
        due[name] = advanced - slack > t ? advanced : t + period
        names << name
    }
    return [names: names, due: due]
}

private String mcohomeSendDue(Map intervals, String pollId = null) {
    Map plan = mcohomeDuePlan(intervals)
    if (!plan.names) return 'none'
    if (state.diagnosticRequests?.refresh) return 'pending'
    if (!diagnosticStartRequest('refresh', plan.names, sensorProfile().refreshTimeout, pollId)) return 'blocked'
    Map measurements = mcohomePollingMeasurements()
    boolean sent = diagnosticSendZwave('refresh') {
        new hubitat.device.HubMultiAction(delayBetween(plan.names.collect { name ->
            zwaveSecureEncap(zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType: measurements[name].type, scale: 0).format())
        }, 1000), hubitat.device.Protocol.ZWAVE)
    }
    // A rejected send keeps the previous due times, so the next regular poll requests them again.
    if (!sent) return 'notSent'
    state.mcohomePollDue = plan.due
    return 'sent'
}

def mcohomePoll() {
    Map intervals = mcohomePollingIntervals()
    if (intervals == null) {
        unschedule('mcohomePoll')
        return
    }
    int fallback = intervals.values().min()
    // Schedule first so a pending or timed-out Refresh never ends the polling chain.
    runIn(fallback, 'mcohomePoll')
    if (schedulerLeaseActive()) return
    if (mcohomeSendDue(intervals) in ['pending', 'blocked', 'notSent']) return
    long earliest = (state.mcohomePollDue ?: [:]).values().collect { it as Long }.min()
    runIn((int) Math.max(5L, Math.ceil((earliest - now()) / 1000.0d) as long), 'mcohomePoll')
}

// The oa@queryscheduler app calls this once per queued query: it renews the lease (own polling is
// skipped while valid and resumes when the app stops renewing it) and requests only due measurements.
// A final refreshStatus is always published so the app never waits for a query that was not sent.
def schedulerPollTracked(seconds, String pollId) { schedulerPoll(seconds, pollId) }

def schedulerPoll(seconds, String pollId = null) {
    if (!diagnosticInteger(seconds, 30, 86400)) {
        diagnosticIssue('invalid', 'Scheduler lease must be a whole number of seconds from 30 to 86400; ignored.')
        diagnosticSchedulerSkip(pollId, 'invalid scheduler lease')
        return
    }
    if (!schedulerLeaseActive()) log.info "Polling delegated to oa@queryscheduler for ${seconds.intValue()} s (renewable)."
    state.schedulerLeaseUntil = now() + seconds.longValue() * 1000L
    Map intervals = mcohomePollingIntervals()
    if (intervals == null) {
        diagnosticSchedulerSkip(pollId, 'driver polling disabled, invalid or unsupported')
        return
    }
    String result = mcohomeSendDue(intervals, pollId)
    if (result == 'none') {
        diagnosticSchedulerSkip(pollId, 'no measurement due')
    } else if (result == 'pending') {
        diagnosticSchedulerSkip(pollId, 'previous Refresh still pending')
    }
}

private boolean schedulerLeaseActive() {
    def until = state.schedulerLeaseUntil
    if (until == null) return false
    if (now() < until) return true
    state.remove('schedulerLeaseUntil')
    log.warn 'oa@queryscheduler lease expired; driver polling resumed.'
    return false
}

private Map sensorProfile() {
    // User-approved source: Z-Wave Europe MCOEMH9-CO2 (12 V) manual, which lists 015F/0905/0201 FW 1.02;
    // owned units report 015F/0902/5102 FW 2.03. Only parameter 1 (CO2 threshold, 2 bytes, 1-2000 ppm,
    // default 1000) and groups 1 (Notification, 5) / 2 (Lifeline, 1) are documented; no reporting interval.
    // Captures 2026-11-24..30: unsolicited CO2 ppm, humidity % and air temperature C reports; CO2 Alarm
    // (type 3, event 1) repeats about every 30 s above threshold and no idle/clear event was observed.
    [fingerprint:'015F/0902/5102',parameters:[1],readOnlyProbeParameters:[2,3,4,255],
     debugGetResponses:true,getResponseUsesRequestedScale:true,
     refreshExpected:['carbonDioxide','humidity','temperature'],
     refreshTimeout:32,extraJsonReports:true]
}

private Map sensorCommandVersions() { [0x31:5,0x70:1,0x71:3,0x98:1,0x6C:1] }
private List sensorRefreshCommands() {
    [0x11,5,1].collect { zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType:it,scale:0).format() }
}

private Boolean publishSensorMeasurement(type,scale,value) {
    sensorMeasurement([
        0x11:[name:'carbonDioxide',units:[0:'ppm'],min:0,max:10000],
        5:[name:'humidity',units:[0:'%'],min:0,max:100],
        // Plausibility bounds around the published -9..50 C display range; scale-specific.
        1:(scale == 1 ? [name:'temperature',units:[1:'F'],min:-4,max:158] :
            [name:'temperature',units:[0:'C'],min:-20,max:70])
    ],type,scale,value)
}

def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    diagnosticLegacyAlarmReport(command,0)
    return publishCo2Event(command.notificationType,command.event)
}

private Boolean publishCo2Event(type,event) {
    if (type != 3) {
        diagnosticIssue('unsupported','Notification is not CO2 Alarm.')
        return null
    }
    if (!(event instanceof Number) || event.intValue() != event || event < 0 || event > 255) {
        diagnosticIssue('invalid','Invalid CO2 Alarm event identifier.')
        return false
    }
    return diagnosticPublish(name:'co2AlarmEvent',value:event)
}

private Boolean sensorSpecificJson(Map message,Map entry) {
    if (!entry.containsKey('request') && message.cc == 0x71 && message.cmd == 5 &&
        entry.property == 'CO2 Alarm' && entry.propertyKey == 'Sensor status') {
        return publishCo2Event(3,entry.newValue)
    }
    return null
}
