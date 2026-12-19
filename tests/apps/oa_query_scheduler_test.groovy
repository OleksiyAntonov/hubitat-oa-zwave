// Run from the repository root: groovy tests/apps/oa_query_scheduler_test.groovy
def jobs = []
def subscriptions = []
def warnings = []
def infos = []
def calls = []
def pollIds = []
def inputs = []
def settings = [:]
def device = { int id, String typeName ->
    def entry = [id: id, typeName: typeName, displayName: "Device ${id}".toString(),
     commands: ['schedulerPoll', 'schedulerPollTracked'], schedulerPollTracked: { seconds, pollId ->
        calls << "poll:${id}:${seconds}".toString()
        pollIds << pollId
    }]
    entry.hasCommand = { String name -> entry.commands.contains(name) }
    entry
}
def authorized = [
    device(7101, 'oa@mcohome-co2-observer'), device(7102, 'oa@mcohome-co2-observer'),
    device(7103, 'oa@mcohome-co2-observer'), device(7104, 'oa@devolo-smart-switch'),
    device(7105, 'oa@devolo-smart-switch'), device(7106, 'oa@qubino-flush-2-relays'),
    device(5, 'Generic Z-Wave Sensor'), device(7107, 'oa@steinel-l810')
]
settings.accessDevices = authorized
settings.devices = ['7101', '7102', '7103', '7104', '7105', '7106']
def binding = new Binding(state: [:], settings: null, log: [
    warn: { warnings << it.toString() }, info: { infos << it.toString() }])
def app = new GroovyShell(binding).parse(new File('apps/oa_query_scheduler.groovy'))
def definitionArgs = null
app.metaClass.definition = { Map args -> definitionArgs = args }
app.metaClass.preferences = { Closure body -> body() }
def pages = []
app.metaClass.page = { Map args -> pages << args }
app.metaClass.dynamicPage = { Map args, Closure body -> body() }
app.metaClass.section = { Object... args -> args.last().call() }
app.metaClass.input = { Map args -> inputs << args }
app.metaClass.runIn = { seconds, String handler, Map options = [:] ->
    jobs << [handler: handler, seconds: seconds, data: options.data]
}
app.metaClass.unschedule = { String handler = null -> handler ? jobs.removeAll { it.handler == handler } : jobs.clear() }
app.metaClass.subscribe = { devices, String attribute, String handler -> subscriptions << [devices*.id, attribute, handler] }
app.metaClass.unsubscribe = { -> subscriptions.clear() }
long clock = 1795200000000L
app.metaClass.now = { -> clock }
def status = { int id, String value, String pollId = binding.state.active?.pollId, int timeout = 32 ->
    app.schedulerRefreshStatus([deviceId: id, displayName: "Device ${id}", value: value,
        jsonData: pollId == null ? null : [schedulerPollId: pollId, timeoutSeconds: timeout]])
}
def watchdog = { jobs.find { it.handler == 'schedulerTimeout' } }
def finishGap = {
    jobs.removeAll { it.handler == 'schedulerPump' }
    clock += 5000L
    app.schedulerPump()
}
app.run()
assert definitionArgs.name == 'oa@queryscheduler' && definitionArgs.singleInstance && definitionArgs.singleThreaded
assert pages == [[name: 'mainPage']] && inputs.isEmpty()
// Saving source / opening a fresh app has no settings object; it must not dereference null.
app.mainPage()
assert inputs*.name == ['checkIntervalSeconds', 'gapSeconds', 'timeoutSeconds', 'accessDevices', 'devices']
assert inputs.find { it.name == 'devices' }.options == [:]
app.updated()
assert subscriptions.isEmpty() && jobs.isEmpty()
inputs.clear()
binding.setVariable('settings', settings)
app.mainPage()
assert inputs*.name == ['checkIntervalSeconds', 'gapSeconds', 'timeoutSeconds', 'accessDevices', 'devices']
assert inputs*.defaultValue == [30, 5, 5, [], ['7101', '7102', '7103', '7104', '7105', '7106']]
assert inputs.find { it.name == 'accessDevices' }.type == 'capability.*'
def deviceInput = inputs.find { it.name == 'devices' }
assert deviceInput.type == 'enum' && deviceInput.multiple
assert deviceInput.options.keySet() == ['7101', '7102', '7103', '7104', '7105', '7106', '7107'] as Set
assert !deviceInput.options.values().any { it.contains('Generic Z-Wave Sensor') }

app.installed()
assert subscriptions == [[ [7101, 7102, 7103, 7104, 7105, 7106], 'refreshStatus', 'schedulerRefreshStatus' ]]
assert jobs == [[handler: 'schedulerCycle', seconds: 10, data: [:]]]
assert warnings.isEmpty()
assert infos.any { it.contains('Shared queue check every 30 s; gap 5 s; initial watchdog 40 s') }

// All device types are checked on one cadence and serialized through one FIFO.
jobs.clear(); calls.clear()
app.schedulerCycle([:])
assert calls == ['poll:7101:540']
assert binding.state.active.id == '7101' && binding.state.queue*.id == ['7102', '7103', '7104', '7105', '7106']
assert jobs.find { it.handler == 'schedulerCycle' }.seconds == 30
assert watchdog().seconds == 40
def firstStart = watchdog().data
String firstPoll = pollIds.last()

// Acknowledgement gives the driver its full deadline; Partial and a stale start timer cannot close it.
status(7101, 'Requested: carbonDioxide')
assert watchdog().seconds == 37 && watchdog().data.requested
status(7101, 'Partial: received carbonDioxide; waiting for humidity, temperature.')
status(7102, 'Complete: all reports')
status(7101, 'Complete: manual Refresh', null)
app.schedulerTimeout(firstStart)
assert binding.state.active.id == '7101'
def firstCompletion = watchdog().data
status(7101, 'Complete: all reports')
assert jobs.find { it.handler == 'schedulerPump' }.seconds == 5
app.schedulerCycle([:])
app.schedulerPump()
assert calls == ['poll:7101:540']
finishGap()
assert calls.last() == 'poll:7102:540'

// A skipped device does not incur the gap; a blocked query advances immediately.
status(7102, 'Skipped: no measurement due; nothing requested.')
assert calls.last() == 'poll:7103:540' && !jobs.any { it.handler == 'schedulerPump' }
status(7103, 'Blocked: node unresponsive')
assert warnings.last() == 'Device 7103: Blocked: node unresponsive'
assert calls.last() == 'poll:7104:540'

// Partial is also a start acknowledgement if Requested was missed. No final status is distinct from a driver-reported timeout.
status(7104, 'Partial: received switch; waiting for power, energy.', binding.state.active.pollId, 33)
assert watchdog().seconds == 38
app.schedulerTimeout(watchdog().data)
assert warnings.last().contains('no driver final status after reports') && warnings.last().contains('waiting for power, energy')
finishGap()
assert calls.last() == 'poll:7105:540'

// Skipped polls are immediate, with the next type following in the same FIFO.
status(7105, 'Skipped: no device polling due; nothing requested.')
assert calls.last() == 'poll:7106:540'
app.schedulerCycle([:])
assert binding.state.queue*.id == ['7101', '7102', '7103', '7104', '7105']
status(7106, 'Timed out: received none; missing relay1Power; unknown, not offline.')
assert warnings.last().contains('received none; missing relay1Power')
finishGap()
assert calls.last() == 'poll:7101:540' && pollIds.last() != firstPoll
status(7101, 'Complete: all reports', firstPoll)
app.schedulerTimeout(firstCompletion)
assert binding.state.active.id == '7101' && !binding.state.active.requested

// Invalid common settings stop rescheduling explicitly.
settings.checkIntervalSeconds = 5
jobs.clear()
app.updated()
assert !jobs && warnings.last().contains('Invalid scheduler check interval')
app.schedulerCycle([:])
assert calls.last() == 'poll:7101:540'

// Upgrading the previous per-driver app settings retains the old authorized selections.
settings.remove('checkIntervalSeconds')
settings.remove('gapSeconds')
settings.remove('timeoutSeconds')
settings.remove('accessDevices')
settings.remove('devices')
settings.co2Devices = [authorized[0]]
settings.devoloDevices = [authorized[3]]
settings.qubinoDevices = [authorized[5]]
inputs.clear()
app.mainPage()
assert inputs.find { it.name == 'accessDevices' }.defaultValue*.id == [7101, 7104, 7106]
assert inputs.find { it.name == 'devices' }.defaultValue == ['7101', '7104', '7106']
assert inputs.find { it.name == 'devices' }.options.keySet() == ['7101', '7104', '7106'] as Set
jobs.clear(); subscriptions.clear()
app.updated()
assert subscriptions == [[ [7101, 7104, 7106], 'refreshStatus', 'schedulerRefreshStatus' ]]
assert jobs == [[handler: 'schedulerCycle', seconds: 10, data: [:]]]
jobs.clear(); calls.clear()
app.schedulerCycle([:])
assert calls == ['poll:7101:285']
assert binding.state.queue*.id == ['7104', '7106']

// Old metadata is skipped once; an uncertain dispatch holds the slot until the watchdog.
binding.state.remove('active')
binding.state.queue = []
authorized[0].commands = ['schedulerPoll']
authorized[3].schedulerPollTracked = { seconds, pollId -> throw new IllegalArgumentException('dispatch failed') }
calls.clear(); warnings.clear(); jobs.clear()
app.schedulerCycle([:])
assert calls.isEmpty() && binding.state.active.id == '7104'
assert warnings.size() == 2
assert warnings[0].contains('Device 7101 (7101)') && warnings[0].contains('does not expose schedulerPollTracked')
assert warnings[1].contains('Device 7104 (7104)') && warnings[1].contains('dispatch unknown')
assert jobs.count { it.handler == 'schedulerTimeout' } == 1
app.schedulerTimeout(watchdog().data)
assert warnings.last().contains('no driver start or skip status')
finishGap()
assert calls == ['poll:7106:285'] && binding.state.active.id == '7106'
binding.state.remove('active')
app.schedulerCycle([:])
assert warnings.count { it.contains('does not expose schedulerPollTracked') } == 1
authorized[0].commands = ['schedulerPoll', 'schedulerPollTracked']
binding.state.remove('active'); binding.state.queue = []
calls.clear()
app.schedulerCycle([:])
assert calls == ['poll:7101:285'] && !binding.state.missingPoll
assert infos.last().contains('available again')

// Higher configured minima apply to both watchdog phases and the lease calculation.
settings.timeoutSeconds = 55
app.updated()
calls.clear(); jobs.clear()
app.schedulerCycle([:])
assert calls == ['poll:7101:375'] && watchdog().seconds == 55
status(7101, 'Requested: carbonDioxide', pollIds.last(), 36)
assert !binding.state.active.requested && warnings.last().contains('from 1 to 35 s')
status(7101, 'Requested: carbonDioxide', pollIds.last(), 32)
assert binding.state.active.requested && watchdog().seconds == 55
app.schedulerTimeout(watchdog().data)
assert warnings.last().contains('no driver final status after start')
println 'oa@queryscheduler: one filtered device list, access grant, shared cadence/settings, global FIFO, gap, skipped, timeout, missing-command and validation tests passed.'
