import groovy.transform.Field
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.RoundingMode

@Field static final int MAX_FILE_BYTES = 50000000
@Field static final int FOOTER_RESERVE = 2048
// Raw traffic stays outside serialized driver state; the file is checkpointed.
@Field static Map buffers = Collections.synchronizedMap([:])

metadata {
    definition(name: 'Z-Wave Log Capture', namespace: 'local.diagnostics', author: 'Local', singleThreaded: true) {
        capability 'Initialize'
        attribute 'Capture', 'enum', ['Not Started', 'In Progress', 'Success', 'Failed', 'Incomplete']
        attribute 'captureDetails', 'string'
        attribute 'capturedBytes', 'number'
        attribute 'fillPercent', 'number'
        attribute 'capturedMessages', 'number'
        attribute 'captureStarted', 'string'
        attribute 'captureFinished', 'string'
        attribute 'nextCapture', 'string'
        attribute 'fileName', 'string'
        attribute 'downloadUrl', 'string'
        attribute 'downloadMessage', 'string'
        command 'Capture: Start Now'
        command 'Capture: Stop'
        command 'Capture: Download'
    }
    preferences {
        input name: 'captureEnabled', type: 'bool', title: 'Enable scheduled captures', defaultValue: false
        input name: 'startTime', type: 'text', title: 'Start time HH:mm:ss (hub local time; blank disables scheduling)', required: false
        input name: 'captureDuration', type: 'text', title: 'Duration MM:ss (00:01 to 99:59; blank means manual stop)', required: false
        input name: 'repeatDaily', type: 'bool', title: 'Repeat every day while scheduled captures are enabled', defaultValue: false
    }
}

def installed() {
    setCaptureStatus('Not Started', 'Save preferences to schedule a capture, or use Capture: Start Now.')
    publishCounts(0, 0)
    initialize()
}

def updated() {
    if (state.captureActive) finishCapture('Incomplete', 'Capture interrupted by a preferences change.')
    unschedule()
    state.remove('nextStart')
    state.oneShotConsumed = false
    publishFile()
    armSchedule()
}

def initialize() {
    boolean interrupted = state.captureActive == true
    if (interrupted) finishCapture('Incomplete', 'Capture interrupted by hub restart or driver initialization; only checkpointed data may remain.')
    unschedule()
    publishFile()
    if (!state.captureStatus) setCaptureStatus('Not Started', 'No capture has started.')
    if (state.nextStart && (state.nextStart as Long) <= now()) {
        state.oneShotConsumed = true
        log.error 'A scheduled capture was missed while the driver was unavailable.'
        if (!interrupted) setCaptureStatus('Failed', 'Scheduled capture missed while the driver was unavailable; the previous file is unchanged.')
    }
    state.remove('nextStart')
    armSchedule()
}

def uninstalled() {
    if (state.captureActive) finishCapture('Incomplete', 'Capture interrupted by device removal.')
    unschedule()
    buffers.remove(device.id.toString())
}

def 'Capture: Start Now'() {
    if (state.captureActive) {
        log.error 'A capture is already in progress; the file has not been overwritten.'
        return
    }
    if (blank(settings.captureDuration)) {
        beginCapture(null, false)
    } else {
        def seconds = durationSeconds()
        if (seconds == null) return
        beginCapture(now() + seconds * 1000L, false)
    }
}

def 'Capture: Stop'() {
    if (state.captureActive) {
        if (state.deadline == null) {
            completeWindow(true)
        } else {
            finishCapture('Incomplete', 'Capture stopped manually before its deadline.')
        }
    } else {
        log.warn 'No capture is in progress.'
    }
}

def 'Capture: Download'() {
    if (state.captureActive) {
        String message = 'Please stop capture manually before download'
        publishDownload('', message)
        log.warn message
        return
    }
    byte[] bytes
    try {
        bytes = downloadHubFile(logFileName())
    } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException error) {
        String message = "Cannot read the capture file: ${error.message}"
        publishDownload('', message)
        log.error message
        return
    }
    if (bytes == null || !bytes.length) {
        String message = 'No finished capture file is available.'
        publishDownload('', message)
        log.warn message
        return
    }
    String content = new String(bytes, 'UTF-8')
    String footer = content.substring(Math.max(0, content.length() - FOOTER_RESERVE))
    if (bytes.length > MAX_FILE_BYTES || !state.captureId ||
        !content.startsWith("# Z-Wave Log Capture\n# Capture ID: ${state.captureId}\n") ||
        !(footer ==~ /(?s).*\n# Result: (?:Success|Failed|Incomplete)\n# Finished: [^\r\n]+\n# .*\n\z/)) {
        String message = 'No finalized file for the latest capture is available; the saved file may be only a checkpoint.'
        publishDownload('', message)
        log.error message
        return
    }
    String url = "/local/${logFileName()}"
    String message = "Finished file validated. Open ${url} on this hub, or download it from Settings > File Manager."
    publishDownload(url, message)
    log.info message
}

private Integer durationSeconds() {
    String value = settings.captureDuration
    if (!(value ==~ /[0-9]{2}:[0-5][0-9]/)) {
        setCaptureStatus('Failed', 'Invalid duration: enter MM:ss from 00:01 to 99:59.')
        return null
    }
    def parts = value.split(':').collect { it.toInteger() }
    int seconds = parts[0] * 60 + parts[1]
    if (!seconds) {
        setCaptureStatus('Failed', 'Duration must be at least one second.')
        return null
    }
    return seconds
}

private boolean blank(String value) {
    return value == null || value.trim().isEmpty()
}

private void armSchedule() {
    sendEvent(name: 'nextCapture', value: 'Not scheduled')
    if (settings.captureEnabled != true || (settings.repeatDaily != true && state.oneShotConsumed == true)) return
    String clock = settings.startTime
    if (blank(clock) || blank(settings.captureDuration)) {
        log.info 'Scheduled captures require both a start time and a duration; manual capture remains available.'
        return
    }
    if (!(clock ==~ /(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9]/)) {
        setCaptureStatus('Failed', 'Invalid start time: enter HH:mm:ss from 00:00:00 to 23:59:59.')
        return
    }
    if (durationSeconds() == null) return
    if (!location.timeZone) {
        setCaptureStatus('Failed', 'Set the hub location time zone before scheduling.')
        return
    }
    def parts = clock.split(':').collect { it.toInteger() }
    long next = nextStartTime(now(), parts, location.timeZone)
    state.nextStart = next
    runOnce(new Date(next), 'scheduledCapture', [overwrite: true, data: [scheduledAt: next]])
    sendEvent(name: 'nextCapture', value: new Date(next).format('yyyy-MM-dd HH:mm:ss z', location.timeZone))
}

private long nextStartTime(long after, List parts, TimeZone zone) {
    Calendar today = Calendar.getInstance(zone)
    today.timeInMillis = after
    for (int offset = 0; offset < 3; offset++) {
        Calendar candidate = (Calendar) today.clone()
        candidate.add(Calendar.DAY_OF_MONTH, offset)
        candidate.setLenient(false)
        candidate.set(Calendar.HOUR_OF_DAY, parts[0])
        candidate.set(Calendar.MINUTE, parts[1])
        candidate.set(Calendar.SECOND, parts[2])
        candidate.set(Calendar.MILLISECOND, 0)
        long time
        try {
            time = candidate.timeInMillis
        } catch (IllegalArgumentException ignored) {
            log.warn 'Skipping a start time that does not exist due to a daylight-saving transition.'
            continue
        }
        if (time > after) return time
    }
    throw new IllegalStateException('Could not calculate the next local capture time.')
}

def scheduledCapture(Map data = [:]) {
    if (data.scheduledAt != state.nextStart || !state.nextStart) return
    long planned = state.nextStart as Long
    state.remove('nextStart')
    state.oneShotConsumed = true
    sendEvent(name: 'nextCapture', value: 'Not scheduled')
    if (settings.captureEnabled != true) return
    if (state.captureActive) {
        log.error 'Scheduled capture skipped because another capture is in progress.'
    } else {
        def seconds = durationSeconds()
        if (seconds != null) {
            long deadline = planned + seconds * 1000L
            if (deadline <= now()) {
                setCaptureStatus('Failed', 'The scheduled capture window was missed; the previous file is unchanged.')
            } else {
                beginCapture(deadline, now() > planned + 1000L)
            }
        }
    }
    if (settings.repeatDaily == true) armSchedule()
}

private void beginCapture(Long deadline, boolean lateStart) {
    state.captureSequence = (state.captureSequence ?: 0) + 1
    String token = "${now()}-${state.captureSequence}"
    def output = new ByteArrayOutputStream()
    output.write(("# Z-Wave Log Capture\n# Capture ID: ${token}\n" +
        "# Started: ${stamp(now())}\n# Deadline: ${deadline == null ? 'Manual stop (no time limit)' : stamp(deadline)}\n" +
        "# Raw WebSocket messages from /zwaveLogsocket follow.\n").getBytes('UTF-8'))
    buffers[device.id.toString()] = [output: output, messages: 0, opened: false, lateStart: lateStart]
    state.captureId = token
    state.captureActive = true
    state.deadline = deadline
    sendEvent(name: 'captureStarted', value: stamp(now()))
    sendEvent(name: 'captureFinished', value: 'Not finished')
    setCaptureStatus('In Progress', 'Connecting to the hub-local Z-Wave log stream.')
    publishFile()
    if (!checkpoint()) return
    runIn(10, 'connectionTimeout', [overwrite: true, data: [captureId: token]])
    runIn(30, 'checkpointCapture', [overwrite: true, data: [captureId: token]])
    scheduleDeadline()
    try {
        interfaces.webSocket.connect('ws://127.0.0.1:8080/zwaveLogsocket')
    } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException error) {
        finishCapture('Failed', "Cannot connect to the log stream: ${error.message}")
    }
}

def webSocketStatus(String message) {
    if (!state.captureActive) return
    def buffer = buffers[device.id.toString()]
    if (!buffer) {
        finishCapture('Incomplete', 'Capture memory was lost; only the last checkpoint is available.')
    } else if (message == 'status: open') {
        buffer.opened = true
        unschedule('connectionTimeout')
        setCaptureStatus('In Progress', 'Connected; recording raw Z-Wave log messages.')
    } else {
        finishCapture(buffer.messages ? 'Incomplete' : 'Failed', "Log stream interrupted: ${message}")
    }
}

def parse(String message) {
    if (!state.captureActive) return
    def buffer = buffers[device.id.toString()]
    if (!buffer) {
        finishCapture('Incomplete', 'Capture memory was lost; only the last checkpoint is available.')
        return
    }
    if (state.deadline != null && now() >= (state.deadline as Long)) {
        completeWindow()
        return
    }
    if (message == null || message.isEmpty()) return
    byte[] bytes = (message.endsWith('\n') ? message : message + '\n').getBytes('UTF-8')
    if (buffer.output.size() + bytes.length > MAX_FILE_BYTES - FOOTER_RESERVE) {
        finishCapture('Incomplete', '50 MB file limit reached; capture stopped before the next complete message.')
        return
    }
    buffer.output.write(bytes)
    buffer.messages++
    buffer.opened = true
    unschedule('connectionTimeout')
}

def connectionTimeout(Map data = [:]) {
    if (!currentCapture(data)) return
    def buffer = buffers[device.id.toString()]
    if (!buffer || !buffer.opened) finishCapture('Failed', 'Log stream did not open within 10 seconds.')
}

def checkpointCapture(Map data = [:]) {
    if (!currentCapture(data)) return
    if (state.deadline != null && now() >= (state.deadline as Long)) {
        completeWindow()
    } else if (checkpoint()) {
        runIn(30, 'checkpointCapture', [overwrite: true, data: [captureId: state.captureId]])
    }
}

def captureDeadline(Map data = [:]) {
    if (!currentCapture(data) || state.deadline == null) return
    if (now() < (state.deadline as Long)) {
        scheduleDeadline()
    } else {
        completeWindow()
    }
}

private boolean currentCapture(Map data) {
    return state.captureActive == true && data.captureId == state.captureId
}

private void scheduleDeadline() {
    if (state.deadline == null) return
    int seconds = Math.max(1, Math.ceil(((state.deadline as Long) - now()) / 1000.0d).intValue())
    runIn(seconds, 'captureDeadline', [overwrite: true, data: [captureId: state.captureId]])
}

private void completeWindow(boolean manualStop = false) {
    def buffer = buffers[device.id.toString()]
    if (!buffer) {
        finishCapture('Incomplete', 'Capture memory was lost; only the last checkpoint is available.')
    } else if (!buffer.opened) {
        finishCapture('Failed', 'The log stream never connected.')
    } else if (!buffer.messages) {
        finishCapture('Incomplete', 'No log messages received; verify that the hub log stream is emitting traffic.')
    } else if (buffer.lateStart) {
        finishCapture('Incomplete', 'Scheduled capture started late; only the remainder of its time window was recorded.')
    } else {
        finishCapture('Success', manualStop ?
            'Untimed capture stopped manually and the local file was saved.' :
            'Capture window completed and the local file was saved.')
    }
}

private boolean checkpoint() {
    def buffer = buffers[device.id.toString()]
    if (!buffer) {
        finishCapture('Incomplete', 'Capture memory was lost; only the last checkpoint is available.')
        return false
    }
    if (!saveFile(buffer.output.toByteArray())) return false
    publishCounts(buffer.output.size(), buffer.messages as Integer)
    return true
}

private void finishCapture(String result, String details) {
    state.captureActive = false
    sendEvent(name: 'captureFinished', value: stamp(now()))
    ['connectionTimeout', 'checkpointCapture', 'captureDeadline'].each { unschedule(it) }
    def buffer = buffers.remove(device.id.toString())
    try {
        interfaces.webSocket.close()
    } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException error) {
        log.error "Could not close the log stream: ${error.message}"
        if (result == 'Success') result = 'Incomplete'
        details += ' Log stream close failed.'
    }
    if (!buffer) {
        byte[] previous
        try {
            previous = downloadHubFile(logFileName())
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException error) {
            setCaptureStatus('Failed', "Cannot recover the capture checkpoint: ${error.message}")
            return
        }
        if (previous == null || previous.length > MAX_FILE_BYTES - FOOTER_RESERVE ||
            !new String(previous, 'UTF-8').startsWith("# Z-Wave Log Capture\n# Capture ID: ${state.captureId}\n")) {
            setCaptureStatus('Failed', 'Capture checkpoint is missing or does not belong to this capture; no file was overwritten.')
            return
        }
        def output = new ByteArrayOutputStream()
        output.write(previous)
        buffer = [output: output, messages: state.checkpointMessages ?: 0]
        result = 'Incomplete'
    }
    String finished = stamp(now())
    buffer.output.write(("\n# Result: ${result}\n# Finished: ${finished}\n# ${details.take(200)}\n").getBytes('UTF-8'))
    if (!saveFile(buffer.output.toByteArray())) return
    publishCounts(buffer.output.size(), buffer.messages as Integer)
    sendEvent(name: 'captureFinished', value: finished)
    setCaptureStatus(result, details)
    publishFile()
}

private boolean saveFile(byte[] bytes) {
    if (bytes.length > MAX_FILE_BYTES) {
        fileFailure('The file size exceeded the safety limit; this write was blocked.')
        return false
    }
    try {
        uploadHubFile(logFileName(), bytes)
        return true
    } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException error) {
        fileFailure(error.message)
    }
    return false
}

private void fileFailure(String reason) {
    state.captureActive = false
    sendEvent(name: 'captureFinished', value: stamp(now()))
    buffers.remove(device.id.toString())
    ['connectionTimeout', 'checkpointCapture', 'captureDeadline'].each { unschedule(it) }
    try {
        interfaces.webSocket.close()
    } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException error) {
        log.error "Could not close the log stream after a file failure: ${error.message}"
    }
    setCaptureStatus('Failed', "Cannot save the capture file; an older checkpoint/file may remain. ${reason}")
}

private void publishCounts(int bytes, int messages) {
    state.checkpointMessages = messages
    sendEvent(name: 'capturedBytes', value: bytes)
    sendEvent(name: 'fillPercent', value: (bytes * 100.0G / MAX_FILE_BYTES).setScale(1, RoundingMode.DOWN), unit: '%')
    sendEvent(name: 'capturedMessages', value: messages)
}

private String logFileName() {
    return "zwave-log-capture-${device.id}.log"
}

private void publishFile() {
    sendEvent(name: 'fileName', value: logFileName())
    publishDownload('', state.captureActive ?
        'Capture is in progress; stop it before requesting a download.' :
        'Use Capture: Download to validate the finished file and display its URL.')
}

private void publishDownload(String url, String message) {
    sendEvent(name: 'downloadUrl', value: url)
    sendEvent(name: 'downloadMessage', value: message)
}

private String stamp(long time) {
    return new Date(time).format("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", TimeZone.getTimeZone('UTC'))
}

private void setCaptureStatus(String value, String details) {
    state.captureStatus = value
    sendEvent(name: 'Capture', value: value)
    sendEvent(name: 'captureDetails', value: details)
    if (value == 'Failed') log.error details
    else if (value == 'Incomplete') log.warn details
    else log.info details
}
