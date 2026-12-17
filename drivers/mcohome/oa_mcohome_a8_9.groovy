#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon

metadata {
    definition(name: 'oa@mcohome-a8-9', namespace: 'oa', author: 'Local', singleThreaded: true) {
        sensorMetadata()
        ['MotionSensor', 'TemperatureMeasurement', 'RelativeHumidityMeasurement',
         'IlluminanceMeasurement', 'CarbonDioxideMeasurement', 'SmokeDetector', 'Refresh'].each { capability it }
        ['pm25', 'pm1', 'voc', 'loudness', 'smokeDensity', 'pirReportValue', 'pirReportScale'].each {
            attribute it, 'number'
        }
        command 'Diag Motion: Get'
    }
    preferences {
        input name: 'motionTimeoutSeconds', type: 'number', title: 'Motion hold timeout (seconds)',
            defaultValue: 120, range: '1..86400',
            description: 'Motion becomes active once and stays active for this many whole seconds after the latest PIR 1 report; repeated reports only extend the hold without new motion events. Local timer only; no device parameter writes.'
    }
}

def updated() { restoreMcohomeMotionTimeout() }

// Service attributes (counters, report timestamps) publish at most once per minute; state stays exact.
private Integer diagnosticServiceEventIntervalSeconds() { 60 }

// Listening/FLiRS node: consecutive switch/refresh timeouts mark it offline and block further commands.
private boolean diagnosticHealthTracking() { true }

def productInitialize() { restoreMcohomeMotionTimeout() }

private Integer mcohomeMotionTimeoutSeconds() {
    def seconds = settings?.motionTimeoutSeconds
    if (seconds == null) return 120
    if (!diagnosticInteger(seconds, 1, 86400)) {
        diagnosticIssue('invalid', 'A8-9 motion timeout must be whole seconds from 1 to 86400; no new timeout applied.')
        return null
    }
    return seconds.intValue()
}

private void restoreMcohomeMotionTimeout() {
    if (state.mcohomeLastMotionAt == null) return
    if (!matchingSensorDevice()) {
        unschedule('mcohomeMotionTimeout')
        log.warn 'A8-9 motion timer stopped: unsupported or unknown fingerprint; previous state retained.'
        return
    }
    def seconds = mcohomeMotionTimeoutSeconds()
    if (seconds == null) return
    state.mcohomeMotionDeadline = state.mcohomeLastMotionAt + seconds * 1000L
    mcohomeMotionTimeout()
}

def mcohomeMotionTimeout() {
    if (state.mcohomeMotionDeadline == null) return
    if (!matchingSensorDevice()) {
        unschedule('mcohomeMotionTimeout')
        log.warn 'A8-9 motion timer stopped: unsupported or unknown fingerprint; previous state retained.'
        return
    }
    long remaining = state.mcohomeMotionDeadline - now()
    if (remaining > 0) {
        // A callback already queued before a new report must not clear newer motion.
        runIn((int) Math.ceil(remaining / 1000.0), 'mcohomeMotionTimeout')
        return
    }
    unschedule('mcohomeMotionTimeout')
    state.remove('mcohomeMotionDeadline')
    state.remove('mcohomeLastMotionAt')
    sendEvent(name: 'motion', value: 'inactive',
        descriptionText: 'Motion cleared by local A8-9 inactivity timeout, not a new sensor report.')
}

private Map sensorProfile() {
    // Approved A8-9 source is KR 135A/HW255/FW6.00; owned units report EU 1352.
    [fingerprint: '015F/A803/1352', parameters: (1..18).toList() + [47] + (50..56).toList(),
     refreshExpected: ['motion', 'temperature', 'illuminance', 'humidity', 'carbonDioxide',
        'pm25', 'voc', 'loudness', 'smokeDensity'],
     refreshTimeout: 42, extraJsonReports: false,
     getResponseUsesRequestedScale: true, debugGetResponses: true]
}

def "Diag Motion: Get"() {
    if (!matchingSensorDevice()) {
        log.warn 'Motion Get refused: unsupported or unknown A8-9 fingerprint.'
        return
    }
    log.info 'Requesting A8-9 General purpose PIR value with its reported scale; no response means unknown.'
    def request = zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType: 2)
    return zwaveSecureEncap(request.getJsonCMD(0x31, 'get', [2], 0x05))
}

private Map sensorCommandVersions() {
    // Only stable V5 report fields are decoded; the source also lists V10.
    [0x31: 5, 0x70: 1, 0x98: 1, 0x6C: 1]
}

private List sensorRefreshCommands() {
    [[type: 1, scale: 0], [type: 2, scale: 0], [type: 3, scale: 1],
     [type: 5, scale: 0], [type: 0x11, scale: 0], [type: 0x23, scale: 1],
     [type: 0x27, scale: 1], [type: 0x1E, scale: 0], [type: 0x37, scale: 0]].collect {
        zwave.sensorMultilevelV5.sensorMultilevelGet(sensorType: it.type, scale: it.scale).format()
    }
}

private Boolean publishSensorMeasurement(type, scale, value) {
    if (!(type instanceof Number) || type.intValue() != type ||
        !(scale instanceof Number) || scale.intValue() != scale ||
        !(value instanceof Number) || !Double.isFinite(value.doubleValue())) {
        diagnosticIssue('invalid', 'Invalid A8-9 measurement or sensor identifier.')
        return false
    }
    int sensorType = type.intValue()
    int sensorScale = scale.intValue()
    if (sensorType == 2) {
        if (sensorScale != 0 && sensorScale != 1) {
            diagnosticIssue('unsupported', 'Unsupported A8-9 General purpose scale; no motion inferred.')
            return null
        }
        // Raw PIR values are diagnostic; publish only changes to avoid one event per report.
        def previous = state.mcohomePirReport instanceof Map ? state.mcohomePirReport : [:]
        if (previous.value != value) sendEvent(name: 'pirReportValue', value: value)
        if (previous.scale != sensorScale) sendEvent(name: 'pirReportScale', value: sensorScale)
        state.mcohomePirReport = [value: value, scale: sensorScale]
        if (value != 0 && value != 1) {
            diagnosticIssue('invalid', 'A8-9 PIR is documented as 0/1; other values remain raw and do not change motion.')
            return false
        }
        diagnosticReport('motion', value == 1 ? 'active' : 'inactive')
        if (value == 1) {
            boolean holding = state.mcohomeMotionDeadline != null
            state.mcohomeLastMotionAt = now()
            def seconds = mcohomeMotionTimeoutSeconds()
            if (seconds != null) {
                state.mcohomeMotionDeadline = state.mcohomeLastMotionAt + seconds * 1000L
                // While holding, the pending callback re-arms itself for the extended deadline.
                if (!holding) runIn(seconds, 'mcohomeMotionTimeout')
            }
            if (!holding) sendEvent(name: 'motion', value: 'active')
        } else if (state.mcohomeMotionDeadline == null) {
            sendEvent(name: 'motion', value: 'inactive')
        }
        return true
    }
    if (sensorType == 0x37 && sensorScale == 0) {
        if (value < 0 || value > 100) {
            diagnosticIssue('invalid', 'Invalid or out-of-range measurement; previous state retained.')
            return false
        }
        diagnosticPublish(name: 'smokeDensity', value: value, unit: '%')
        if (value != 0 && value != 1) {
            diagnosticIssue('invalid', 'A8-9 smoke is documented as 0/1; other values remain raw and do not change smoke.')
            return false
        }
        return diagnosticPublish(name: 'smoke', value: value == 1 ? 'detected' : 'clear')
    }
    def measurements = [
        1: [name: 'temperature', units: [0: 'C', 1: 'F']],
        3: [name: 'illuminance', units: [1: 'lx'], min:0],
        5: [name: 'humidity', units: [0: '%'], min:0, max:100],
        0x11: [name: 'carbonDioxide', units: [0: 'ppm'], min:0],
        0x1E: [name: 'loudness', units: [0: 'dB', 1: 'dBA'], min:0],
        0x23: [name: 'pm25', units: [0: 'mol/m3', 1: '\u00b5g/m3'], min:0],
        0x27: [name: 'voc', units: [0: 'mol/m3', 1: 'ppm'], min:0],
        0x37: [name: 'smokeDensity', units: [0: '%'], min:0, max:100],
        0x56: [name: 'pm1', units: [0: 'mol/m3', 1: '\u00b5g/m3'], min:0]
    ]
    return sensorMeasurement(measurements,sensorType,sensorScale,value)
}
