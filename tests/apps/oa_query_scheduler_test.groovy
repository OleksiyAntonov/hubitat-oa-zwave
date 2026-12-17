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
    device(296, 'oa@mcohome-co2-observer'), device(297, 'oa@mcohome-co2-observer'),
    device(298, 'oa@mcohome-co2-observer'), device(533, 'oa@devolo-smart-switch'),
    device(534, 'oa@devolo-smart-switch'), device(267, 'oa@qubino-flush-2-relays'),
    device(5, 'Generic Z-Wave Sensor'), device(313, 'oa@steinel-l810')
]
settings.accessDevices = authorized
settings.devices = ['296', '297', '298', '533', '534', '267']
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
assert inputs*.defaultValue == [30, 5, 5, [], ['296', '297', '298', '533', '534', '267']]
assert inputs.find { it.name == 'accessDevices' }.type == 'capability.*'
def deviceInput = inputs.find { it.name == 'devices' }
assert deviceInput.type == 'enum' && deviceInput.multiple
assert deviceInput.options.keySet() == ['296', '297', '298', '533', '534', '267', '313'] as Set
assert !deviceInput.options.values().any { it.contains('Generic Z-Wave Sensor') }

app.installed()
assert subscriptions == [[ [296, 297, 298, 533, 534, 267], 'refreshStatus', 'schedulerRefreshStatus' ]]
assert jobs == [[handler: 'schedulerCycle', seconds: 10, data: [:]]]
assert warnings.isEmpty()
assert infos.any { it.contains('Shared queue check every 30 s; gap 5 s; initial watchdog 40 s') }

// All device types are checked on one cadence and serialized through one FIFO.
jobs.clear(); calls.clear()
app.schedulerCycle([:])
assert calls == ['poll:296:540']
assert binding.state.active.id == '296' && binding.state.queue*.id == ['297', '298', '533', '534', '267']
assert jobs.find { it.handler == 'schedulerCycle' }.seconds == 30
assert watchdog().seconds == 40
def firstStart = watchdog().data
String firstPoll = pollIds.last()

// Acknowledgement gives the driver its full deadline; Partial and a stale start timer cannot close it.
status(296, 'Requested: carbonDioxide')
assert watchdog().seconds == 37 && watchdog().data.requested
status(296, 'Partial: received carbonDioxide; waiting for humidity, temperature.')
status(297, 'Complete: all reports')
status(296, 'Complete: manual Refresh', null)
app.schedulerTimeout(firstStart)
assert binding.state.active.id == '296'
def firstCompletion = watchdog().data
status(296, 'Complete: all reports')
assert jobs.find { it.handler == 'schedulerPump' }.seconds == 5
app.schedulerCycle([:])
app.schedulerPump()
assert calls == ['poll:296:540']
finishGap()
assert calls.last() == 'poll:297:540'

// A skipped device does not incur the gap; a blocked query advances immediately.
status(297, 'Skipped: no measurement due; nothing requested.')
assert calls.last() == 'poll:298:540' && !jobs.any { it.handler == 'schedulerPump' }
status(298, 'Blocked: node unresponsive')
assert warnings.last() == 'Device 298: Blocked: node unresponsive'
assert calls.last() == 'poll:533:540'

// Partial is also a start acknowledgement if Requested was missed. No final status is distinct from a driver-reported timeout.
status(533, 'Partial: received switch; waiting for power, energy.', binding.state.active.pollId, 33)
assert watchdog().seconds == 38
app.schedulerTimeout(watchdog().data)
assert warnings.last().contains('no driver final status after reports') && warnings.last().contains('waiting for power, energy')
finishGap()
assert calls.last() == 'poll:534:540'

// Skipped polls are immediate, with the next type following in the same FIFO.
status(534, 'Skipped: no device polling due; nothing requested.')
assert calls.last() == 'poll:267:540'
app.schedulerCycle([:])
assert binding.state.queue*.id == ['296', '297', '298', '533', '534']
status(267, 'Timed out: received none; missing relay1Power; unknown, not offline.')
assert warnings.last().contains('received none; missing relay1Power')
finishGap()
assert calls.last() == 'poll:296:540' && pollIds.last() != firstPoll
status(296, 'Complete: all reports', firstPoll)
app.schedulerTimeout(firstCompletion)
assert binding.state.active.id == '296' && !binding.state.active.requested

// Invalid common settings stop rescheduling explicitly.
settings.checkIntervalSeconds = 5
jobs.clear()
app.updated()
assert !jobs && warnings.last().contains('Invalid scheduler check interval')
app.schedulerCycle([:])
assert calls.last() == 'poll:296:540'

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
assert inputs.find { it.name == 'accessDevices' }.defaultValue*.id == [296, 533, 267]
assert inputs.find { it.name == 'devices' }.defaultValue == ['296', '533', '267']
assert inputs.find { it.name == 'devices' }.options.keySet() == ['296', '533', '267'] as Set
jobs.clear(); subscriptions.clear()
app.updated()
assert subscriptions == [[ [296, 533, 267], 'refreshStatus', 'schedulerRefreshStatus' ]]
assert jobs == [[handler: 'schedulerCycle', seconds: 10, data: [:]]]
jobs.clear(); calls.clear()
app.schedulerCycle([:])
assert calls == ['poll:296:285']
assert binding.state.queue*.id == ['533', '267']

// Old metadata is skipped once; an uncertain dispatch holds the slot until the watchdog.
binding.state.remove('active')
binding.state.queue = []
authorized[0].commands = ['schedulerPoll']
authorized[3].schedulerPollTracked = { seconds, pollId -> throw new IllegalArgumentException('dispatch failed') }
calls.clear(); warnings.clear(); jobs.clear()
app.schedulerCycle([:])
assert calls.isEmpty() && binding.state.active.id == '533'
assert warnings.size() == 2
assert warnings[0].contains('Device 296 (296)') && warnings[0].contains('does not expose schedulerPollTracked')
assert warnings[1].contains('Device 533 (533)') && warnings[1].contains('dispatch unknown')
assert jobs.count { it.handler == 'schedulerTimeout' } == 1
app.schedulerTimeout(watchdog().data)
assert warnings.last().contains('no driver start or skip status')
finishGap()
assert calls == ['poll:267:285'] && binding.state.active.id == '267'
binding.state.remove('active')
app.schedulerCycle([:])
assert warnings.count { it.contains('does not expose schedulerPollTracked') } == 1
authorized[0].commands = ['schedulerPoll', 'schedulerPollTracked']
binding.state.remove('active'); binding.state.queue = []
calls.clear()
app.schedulerCycle([:])
assert calls == ['poll:296:285'] && !binding.state.missingPoll
assert infos.last().contains('available again')

// Higher configured minima apply to both watchdog phases and the lease calculation.
settings.timeoutSeconds = 55
app.updated()
calls.clear(); jobs.clear()
app.schedulerCycle([:])
assert calls == ['poll:296:375'] && watchdog().seconds == 55
status(296, 'Requested: carbonDioxide', pollIds.last(), 36)
assert !binding.state.active.requested && warnings.last().contains('from 1 to 35 s')
status(296, 'Requested: carbonDioxide', pollIds.last(), 32)
assert binding.state.active.requested && watchdog().seconds == 55
app.schedulerTimeout(watchdog().data)
assert warnings.last().contains('no driver final status after start')
println 'oa@queryscheduler: one filtered device list, access grant, shared cadence/settings, global FIFO, gap, skipped, timeout, missing-command and validation tests passed.'
