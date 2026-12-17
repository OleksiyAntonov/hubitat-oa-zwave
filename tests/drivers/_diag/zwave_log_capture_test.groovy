// Run with: groovy tests/drivers/_diag/zwave_log_capture_test.groovy
import java.time.Instant

def source = new File('drivers/_diag/zwave_log_capture.groovy')
def driverClass = new GroovyClassLoader().parseClass(source)
int sequence = 0
def fixture = {
    def context = [
        clock: Instant.parse('2026-11-17T12:00:00Z').toEpochMilli(),
        events: [], logs: [], jobs: [:], files: [:], connections: [], closes: 0,
        writes: 0, reads: 0, writeError: false, connectError: false, closeError: false, readError: false,
        preferences: [], attributes: [:], commands: []
    ]
    def binding = new Binding(
        settings: [captureEnabled: false, startTime: '14:00:00', captureDuration: '01:00', repeatDaily: false],
        state: [:], device: [id: (++sequence).toString()],
        location: [timeZone: TimeZone.getTimeZone('Europe/Berlin')],
        log: [
            info: { text -> context.logs << ['info', text.toString()] },
            warn: { text -> context.logs << ['warn', text.toString()] },
            error: { text -> context.logs << ['error', text.toString()] }
        ],
        interfaces: [webSocket: [
            connect: { String url ->
                context.connections << url
                if (context.connectError) throw new IOException('test connection failure')
            },
            close: { ->
                context.closes++
                if (context.closeError) throw new IOException('test close failure')
            }
        ]]
    )
    def driver = driverClass.newInstance(binding)
    driver.metaClass.metadata = { Closure body -> body() }
    driver.metaClass.definition = { Map args, Closure body ->
        assert args.singleThreaded
        body()
    }
    driver.metaClass.capability = { String name -> assert name == 'Initialize' }
    driver.metaClass.attribute = { String name, String type, List values = [] -> context.attributes[name] = [type, values] }
    driver.metaClass.command = { String name -> context.commands << name }
    driver.metaClass.preferences = { Closure body -> body() }
    driver.metaClass.input = { Map args -> context.preferences << args }
    driver.metaClass.now = { -> context.clock }
    driver.metaClass.sendEvent = { Map event -> context.events << event }
    driver.metaClass.unschedule = { String handler = null ->
        if (handler == null) context.jobs.clear()
        else context.jobs.remove(handler)
    }
    driver.metaClass.runOnce = { Date at, String handler, Map options ->
        context.jobs[handler] = [at: at.time, data: options.data]
    }
    driver.metaClass.runIn = { Number seconds, String handler, Map options ->
        context.jobs[handler] = [at: context.clock + seconds * 1000L, data: options.data]
    }
    driver.metaClass.uploadHubFile = { String name, byte[] bytes ->
        if (context.writeError) throw new IOException('test disk failure')
        context.files[name] = bytes
        context.writes++
    }
    driver.metaClass.downloadHubFile = { String name ->
        context.reads++
        if (context.readError) throw new IOException('test read failure')
        context.files[name]
    }
    driver.run()
    context.driver = driver
    context.binding = binding
    context.value = { String name -> context.events.findAll { it.name == name }[-1].value }
    context.text = { -> new String(context.files.values().first(), 'UTF-8') }
    context.fire = { String handler ->
        def job = context.jobs.remove(handler)
        assert job != null
        context.clock = job.at
        driver."${handler}"(job.data)
    }
    driver.installed()
    context
}

def capture = fixture()
assert capture.value('Capture') == 'Not Started'
assert capture.files.isEmpty()
assert capture.jobs.isEmpty()
capture.driver.'Capture: Start Now'()
assert capture.value('Capture') == 'In Progress'
assert capture.connections == ['ws://127.0.0.1:8080/zwaveLogsocket']
assert capture.files.size() == 1
String name = capture.files.keySet().first()
assert capture.value('downloadUrl') == ''
int readsBeforeDownload = capture.reads
def captureJobs = new LinkedHashMap(capture.jobs)
capture.driver.'Capture: Download'()
assert capture.reads == readsBeforeDownload
assert capture.value('downloadMessage') == 'Please stop capture manually before download'
assert capture.logs[-1] == ['warn', 'Please stop capture manually before download']
assert capture.value('Capture') == 'In Progress'
assert capture.jobs == captureJobs
capture.driver.webSocketStatus('status: open')
String raw = '{"plainTextMessage":"[Node 059] inbound report","time":"13:00:01"}'
capture.driver.parse(raw)
capture.driver.parse('second frame\n')
capture.fire('checkpointCapture')
assert capture.text().contains(raw + '\nsecond frame\n')
assert capture.value('capturedMessages') == 2
capture.fire('captureDeadline')
assert capture.value('Capture') == 'Success'
assert capture.text().contains('# Result: Success')
assert capture.value('capturedBytes') == capture.files[name].length
assert capture.jobs.isEmpty()
byte[] finishedFile = capture.files[name]
int finishedWrites = capture.writes
capture.driver.'Capture: Download'()
assert capture.value('downloadUrl') == "/local/${name}"
assert capture.value('downloadMessage').contains('Finished file validated')
assert capture.value('Capture') == 'Success'
assert capture.files[name].is(finishedFile)
assert capture.writes == finishedWrites
capture.readError = true
capture.driver.'Capture: Download'()
assert capture.value('downloadUrl') == ''
assert capture.value('downloadMessage').contains('Cannot read the capture file')
assert capture.logs[-1][0] == 'error'
assert capture.value('Capture') == 'Success'
capture.readError = false
int writes = capture.writes
capture.driver.parse('late frame must not be stored')
assert capture.writes == writes
capture.driver.'Capture: Start Now'()
assert capture.files.keySet() == [name] as Set
assert !capture.text().contains(raw)
assert capture.value('downloadUrl') == ''
String token = capture.binding.state.captureId
capture.driver.'Capture: Start Now'()
assert capture.binding.state.captureId == token
assert capture.logs[-1][0] == 'error'
capture.driver.'Capture: Stop'()
assert capture.value('Capture') == 'Incomplete'
capture.driver.'Capture: Download'()
assert capture.value('downloadUrl') == "/local/${name}"
capture.driver.captureDeadline([captureId: token])
assert capture.value('Capture') == 'Incomplete'

// Missing or blank timing preferences permit explicit start/stop without a deadline.
[[:], [startTime: null, captureDuration: null], [startTime: '', captureDuration: ''],
 [startTime: '  ', captureDuration: '  '], [startTime: '14:00:00', captureDuration: '']].each { timing ->
    def manual = fixture()
    manual.binding.settings.clear()
    manual.binding.settings.putAll(timing)
    manual.binding.settings.captureEnabled = true
    manual.driver.updated()
    assert manual.value('Capture') == 'Not Started'
    assert manual.value('nextCapture') == 'Not scheduled'
    assert manual.jobs.isEmpty()
    manual.driver.'Capture: Start Now'()
    assert manual.value('Capture') == 'In Progress'
    assert manual.binding.state.deadline == null
    assert !manual.jobs.containsKey('captureDeadline')
    assert manual.text().contains('# Deadline: Manual stop (no time limit)')
    manual.driver.webSocketStatus('status: open')
    manual.driver.parse('\u20ac' * 100000)
    manual.fire('checkpointCapture')
    assert manual.value('fillPercent') == 0.6
    assert manual.events.findAll { it.name == 'fillPercent' }[-1].unit == '%'
    manual.clock += 3600000L
    manual.driver.parse('still recording after an hour')
    manual.driver.captureDeadline([captureId: manual.binding.state.captureId])
    assert manual.value('Capture') == 'In Progress'
    manual.driver.'Capture: Stop'()
    assert manual.value('Capture') == 'Success'
    assert manual.value('captureFinished') != 'Not finished'
    assert manual.text().contains('# Result: Success')
    assert manual.value('fillPercent') == (manual.files.values().first().length * 100.0G / 50000000).setScale(1, java.math.RoundingMode.DOWN)
    manual.driver.'Capture: Download'()
    assert manual.value('downloadUrl').startsWith('/local/')
    assert manual.jobs.isEmpty()
}

def durationOnly = fixture()
durationOnly.binding.settings.startTime = ''
durationOnly.binding.settings.captureEnabled = true
durationOnly.driver.updated()
assert durationOnly.jobs.isEmpty()
durationOnly.driver.'Capture: Start Now'()
assert durationOnly.jobs.captureDeadline.at == durationOnly.clock + 60000L
durationOnly.driver.'Capture: Stop'()
assert durationOnly.value('Capture') == 'Incomplete'

def emptyManual = fixture()
emptyManual.binding.settings.captureDuration = ''
emptyManual.driver.'Capture: Start Now'()
emptyManual.driver.webSocketStatus('status: open')
emptyManual.driver.'Capture: Stop'()
assert emptyManual.value('Capture') == 'Incomplete'
assert emptyManual.value('captureDetails').contains('No log messages')

// Exact file-size accounting includes multibyte messages and the result footer.
def capped = fixture()
capped.binding.settings.captureDuration = ''
capped.driver.'Capture: Start Now'()
capped.driver.webSocketStatus('status: open')
int header = capped.files.values().first().length
int available = 50000000 - 2048 - header
String huge = ('\u20ac' * ((available - 1).intdiv(3))) + '\n'
capped.driver.parse(huge)
assert capped.binding.state.captureActive
capped.driver.parse('overflow' * 1000)
assert capped.value('Capture') == 'Incomplete'
byte[] limitedFile = capped.files.values().first()
assert limitedFile.length <= 50000000
assert limitedFile.length > 49990000
assert capped.text().contains(huge)
assert !capped.text().contains('overflow')
assert capped.text().contains('50 MB file limit')
assert capped.value('capturedMessages') == 1
assert capped.value('fillPercent') == 99.9
capped.driver.'Capture: Download'()
assert capped.value('downloadUrl').startsWith('/local/')
assert capped.value('Capture') == 'Incomplete'

def daily = fixture()
daily.binding.settings.captureEnabled = true
daily.binding.settings.repeatDaily = true
daily.binding.settings.startTime = '23:59:50'
daily.binding.settings.captureDuration = '00:20'
daily.driver.updated()
assert daily.jobs.scheduledCapture.at == Instant.parse('2026-11-17T22:59:50Z').toEpochMilli()
def oldJob = daily.jobs.scheduledCapture
daily.fire('scheduledCapture')
assert daily.value('Capture') == 'In Progress'
assert daily.jobs.captureDeadline.at == Instant.parse('2026-11-17T23:00:10Z').toEpochMilli()
assert daily.jobs.scheduledCapture.at == Instant.parse('2026-11-18T22:59:50Z').toEpochMilli()
daily.driver.webSocketStatus('status: open')
daily.driver.parse('cross-midnight record')
daily.fire('captureDeadline')
assert daily.value('Capture') == 'Success'
daily.driver.scheduledCapture(oldJob.data)
assert daily.value('Capture') == 'Success'
daily.binding.settings.captureEnabled = false
daily.driver.updated()
assert daily.jobs.isEmpty()

def once = fixture()
once.binding.settings.captureEnabled = true
once.binding.settings.startTime = '12:00:00'
once.driver.updated()
assert once.jobs.scheduledCapture.at == Instant.parse('2026-11-18T11:00:00Z').toEpochMilli()
once.fire('scheduledCapture')
once.driver.webSocketStatus('status: open')
once.driver.parse('one-shot record')
once.fire('captureDeadline')
once.driver.initialize()
assert once.value('Capture') == 'Success'
assert once.jobs.isEmpty()
once.driver.updated()
assert once.jobs.scheduledCapture
once.clock = once.jobs.scheduledCapture.at + 100000L
once.driver.initialize()
assert once.value('Capture') == 'Failed'
assert once.value('captureDetails').contains('missed')
assert once.jobs.isEmpty()

def dst = fixture()
dst.binding.settings.captureEnabled = true
dst.binding.settings.startTime = '02:30:00'
dst.clock = Instant.parse('2026-03-28T23:00:00Z').toEpochMilli()
dst.driver.updated()
assert dst.jobs.scheduledCapture.at == Instant.parse('2026-03-30T00:30:00Z').toEpochMilli()
assert dst.logs.any { it[0] == 'warn' && it[1].contains('daylight-saving') }
dst.clock = Instant.parse('2026-10-24T22:00:00Z').toEpochMilli()
dst.driver.updated()
assert dst.jobs.scheduledCapture.at == Instant.parse('2026-10-25T01:30:00Z').toEpochMilli()

['00:00', '1:00', '00:60', '-1:00', '100:00'].each { invalid ->
    def bad = fixture()
    bad.binding.settings.captureDuration = invalid
    bad.driver.'Capture: Start Now'()
    assert bad.value('Capture') == 'Failed'
    assert bad.files.isEmpty()
    assert bad.connections.isEmpty()
}
['24:00:00', '12:60:00', '12:00', '12:00:60'].each { invalid ->
    def bad = fixture()
    bad.binding.settings.captureEnabled = true
    bad.binding.settings.startTime = invalid
    bad.driver.updated()
    assert bad.value('Capture') == 'Failed'
    assert bad.jobs.isEmpty()
}

def disconnected = fixture()
disconnected.driver.'Capture: Start Now'()
disconnected.driver.webSocketStatus('status: open')
disconnected.driver.parse('before disconnect')
disconnected.driver.webSocketStatus('failure: connection reset')
assert disconnected.value('Capture') == 'Incomplete'
assert disconnected.text().contains('before disconnect')
assert disconnected.text().contains('# Result: Incomplete')
assert disconnected.jobs.isEmpty()

def empty = fixture()
empty.driver.'Capture: Start Now'()
empty.driver.webSocketStatus('status: open')
empty.fire('captureDeadline')
assert empty.value('Capture') == 'Incomplete'
assert empty.value('captureDetails').contains('No log messages')

def timeout = fixture()
timeout.driver.'Capture: Start Now'()
timeout.fire('connectionTimeout')
assert timeout.value('Capture') == 'Failed'
assert timeout.text().contains('# Result: Failed')

def noConnect = fixture()
noConnect.connectError = true
noConnect.driver.'Capture: Start Now'()
assert noConnect.value('Capture') == 'Failed'
assert noConnect.jobs.isEmpty()

def disk = fixture()
disk.writeError = true
disk.driver.'Capture: Start Now'()
assert disk.value('Capture') == 'Failed'
assert disk.connections.isEmpty()
assert disk.jobs.isEmpty()
assert !disk.binding.state.captureActive
assert disk.value('captureFinished') != 'Not finished'

def fullDisk = fixture()
fullDisk.driver.'Capture: Start Now'()
fullDisk.driver.webSocketStatus('status: open')
fullDisk.driver.parse('persisted before file failure')
fullDisk.fire('checkpointCapture')
fullDisk.writeError = true
fullDisk.driver.parse('not persisted after file failure')
fullDisk.fire('captureDeadline')
assert fullDisk.value('Capture') == 'Failed'
assert fullDisk.text().contains('persisted before file failure')
assert !fullDisk.text().contains('not persisted after file failure')
assert fullDisk.jobs.isEmpty()
fullDisk.driver.'Capture: Download'()
assert fullDisk.value('downloadUrl') == ''
assert fullDisk.value('downloadMessage').contains('only a checkpoint')
assert fullDisk.value('Capture') == 'Failed'

def noDownload = fixture()
noDownload.driver.'Capture: Download'()
assert noDownload.value('downloadUrl') == ''
assert noDownload.value('downloadMessage') == 'No finished capture file is available.'
assert noDownload.value('Capture') == 'Not Started'

def wrongDownload = fixture()
wrongDownload.driver.'Capture: Start Now'()
wrongDownload.driver.'Capture: Stop'()
String wrongName = wrongDownload.files.keySet().first()
wrongDownload.files[wrongName] = wrongDownload.text().replace(
    "# Capture ID: ${wrongDownload.binding.state.captureId}", '# Capture ID: other-capture').getBytes('UTF-8')
wrongDownload.driver.'Capture: Download'()
assert wrongDownload.value('downloadUrl') == ''
assert wrongDownload.value('downloadMessage').contains('No finalized file for the latest capture')
assert wrongDownload.value('Capture') == 'Incomplete'

def reload = fixture()
reload.binding.settings.captureDuration = ''
reload.driver.'Capture: Start Now'()
reload.driver.webSocketStatus('status: open')
reload.driver.parse('saved checkpoint record')
reload.fire('checkpointCapture')
reload.driver.parse('unsaved record')
reload.jobs.clear()
driverClass.getDeclaredField('buffers').with { field ->
    field.accessible = true
    field.get(null).remove(reload.binding.device.id)
}
reload.driver.initialize()
assert reload.binding.state.captureActive == false
assert reload.value('Capture') == 'Incomplete'
assert reload.text().contains('saved checkpoint record')
assert !reload.text().contains('unsaved record')
assert reload.text().contains('# Result: Incomplete')
assert reload.jobs.isEmpty()

def missingCheckpoint = fixture()
missingCheckpoint.driver.'Capture: Start Now'()
driverClass.getDeclaredField('buffers').with { field ->
    field.accessible = true
    field.get(null).remove(missingCheckpoint.binding.device.id)
}
missingCheckpoint.files.clear()
missingCheckpoint.driver.initialize()
assert missingCheckpoint.value('Capture') == 'Failed'
assert missingCheckpoint.value('captureDetails').contains('checkpoint is missing')
assert missingCheckpoint.files.isEmpty()

def changed = fixture()
changed.binding.settings.captureEnabled = true
changed.driver.updated()
changed.driver.'Capture: Start Now'()
String staleToken = changed.binding.state.captureId
changed.driver.webSocketStatus('status: open')
changed.driver.parse('before preferences change')
changed.binding.settings.captureEnabled = false
changed.driver.updated()
assert changed.value('Capture') == 'Incomplete'
assert changed.text().contains('before preferences change')
assert changed.jobs.isEmpty()
changed.driver.'Capture: Start Now'()
assert changed.binding.state.captureId != staleToken
changed.driver.captureDeadline([captureId: staleToken])
assert changed.value('Capture') == 'In Progress'
changed.driver.'Capture: Stop'()

def late = fixture()
late.binding.settings.captureEnabled = true
late.driver.updated()
def lateJob = late.jobs.remove('scheduledCapture')
late.clock = lateJob.at + 5000L
late.driver.scheduledCapture(lateJob.data)
assert late.jobs.captureDeadline.at == lateJob.at + 60000L
late.driver.webSocketStatus('status: open')
late.driver.parse('remaining window')
late.fire('captureDeadline')
assert late.value('Capture') == 'Incomplete'
assert late.value('captureDetails').contains('started late')

def failedClose = fixture()
failedClose.driver.'Capture: Start Now'()
failedClose.driver.webSocketStatus('status: open')
failedClose.driver.parse('retained despite close failure')
failedClose.closeError = true
failedClose.fire('captureDeadline')
assert failedClose.value('Capture') == 'Incomplete'
assert failedClose.text().contains('Log stream close failed')

println 'Z-Wave log capture tests passed.'
