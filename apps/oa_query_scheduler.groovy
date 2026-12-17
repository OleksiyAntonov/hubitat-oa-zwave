// oa@queryscheduler: one shared FIFO for read-only queries across oa@ drivers.
// One scheduler invocation holds the slot until its driver finishes or the watchdog expires.
// Drivers suspend their own polling while the lease is renewed and decide what is due.
import groovy.transform.Field

@Field private static final int MAX_DRIVER_POLL_SECONDS = 35

definition(
    name: 'oa@queryscheduler',
    namespace: 'oa',
    author: 'Local',
    description: 'Serializes read-only Refresh queries of oa@ devices; never writes parameters or switches devices.',
    category: 'Utility',
    singleInstance: true,
    singleThreaded: true,
    iconUrl: '',
    iconX2Url: ''
)

preferences {
    page(name: 'mainPage')
}

def mainPage() {
  dynamicPage(name: 'mainPage', title: 'oa@queryscheduler', install: true, uninstall: true) {
        section('Queue') {
      input name: 'checkIntervalSeconds', type: 'number', title: 'Scheduler check interval (seconds)',
                defaultValue: 30, range: '10..86400', required: true,
                description: 'How often the app asks selected drivers whether any device-specific polling is due.'
      input name: 'gapSeconds', type: 'number', title: 'Gap after a real query (seconds)',
                defaultValue: 5, range: '0..600', required: true
      input name: 'timeoutSeconds', type: 'number', title: 'Minimum query watchdog (seconds)',
                defaultValue: 5, range: '5..600', required: true,
                description: 'The initial watchdog is at least 40 seconds. After a driver starts, it is at least the driver timeout plus 5 seconds.'
        }
        section('Device access') {
      input name: 'accessDevices', type: 'capability.*', title: 'Grant device access', multiple: true,
                required: false, submitOnChange: true,
                defaultValue: schedulerLegacyDevices(),
                description: 'Hubitat requires access to be granted here. The scheduler list below filters these to supported drivers only.'
        }
        section('Devices') {
      input name: 'devices', type: 'enum', title: 'Devices', multiple: true, required: false,
                options: schedulerDeviceOptions(), defaultValue: schedulerDeviceIds(),
                description: 'Only MCOHome CO2 observers, Devolo smart switches, Qubino Flush 2 Relays and Steinel L 810 lamps are listed.'
        }
  }
}

// Drivers tag refreshStatus with the invocation ID from schedulerPollTracked.
private List<String> schedulerTypes() {
  ['oa@mcohome-co2-observer', 'oa@devolo-smart-switch', 'oa@qubino-flush-2-relays', 'oa@steinel-l810']
}

def installed() { initialize() }

def updated() { initialize() }

def uninstalled() { unschedule() }

def initialize() {
  unschedule()
  unsubscribe()
  state.queue = []
  state.remove('active')
  state.remove('gapUntil')
  state.remove('missingPoll')
  Map config = schedulerConfig()
  if (config == null) return
  def devices = schedulerDevices()
  if (devices) {
    subscribe(devices, 'refreshStatus', 'schedulerRefreshStatus')
    runIn(10, 'schedulerCycle', [data: [:], overwrite: false])
    log.info "${devices.size()} compatible device(s) selected."
    log.info "Shared queue check every ${config.interval} s; gap ${config.gap} s; initial watchdog ${schedulerWatchdog(config)} s."
  }
}

// Hubitat has no app instance (settings == null) while compiling saved source or before install.
private Map schedulerSettings() {
  return settings instanceof Map ? settings : [:]
}

private List schedulerLegacyDevices() {
  return ['co2Devices', 'devoloDevices', 'qubinoDevices'].collectMany { name ->
        def value = schedulerSettings()[name]
        value == null ? [] : (value instanceof Collection ? value.toList() : [value])
    }.unique { it.id.toString() }
}

private List schedulerAccessibleDevices() {
  def granted = schedulerSettings().accessDevices
  def devices = granted == null ? [] : (granted instanceof Collection ? granted.toList() : [granted])
  return (devices + schedulerLegacyDevices()).unique { it.id.toString() }
}

private List schedulerDeviceIds() {
  Map current = schedulerSettings()
  if (current.containsKey('devices')) {
    def value = current.devices
    return value == null ? [] : (value instanceof Collection ? value.collect { it.toString() } : [value.toString()])
  }
  return schedulerLegacyDevices().collect { it.id.toString() }
}

private Map schedulerDeviceOptions() {
  def options = schedulerAccessibleDevices().findAll { device ->
        device.typeName in schedulerTypes()
    }.collectEntries { device ->
        [(device.id.toString()): "${device.displayName} (${device.typeName})".toString()]
  }
  return options.sort { first, second -> first.value <=> second.value }
}

private List schedulerDevices() {
  Map authorized = schedulerAccessibleDevices().collectEntries { [(it.id.toString()): it] }
  return schedulerDeviceIds().collect { authorized[it] }.findAll { device ->
        device && device.typeName in schedulerTypes()
    }.unique { it.id.toString() }
}

private Map schedulerConfig() {
  def values = [
        interval: schedulerSetting('checkIntervalSeconds', 30, 10, 86400),
        gap: schedulerSetting('gapSeconds', 5, 0, 600),
        timeout: schedulerSetting('timeoutSeconds', 5, 5, 600)
    ]
  if (values.values().any { it == null }) {
    log.warn 'Invalid scheduler check interval, gap or timeout; queries not scheduled.'
    return null
  }
  return values
}

private Integer schedulerSetting(String name, int fallback, int min, int max) {
  def value = schedulerSettings()[name]
  if (value == null) return fallback
  if (!(value instanceof Number) || value.intValue() != value || value < min || value > max) return null
  return value.intValue()
}

def schedulerCycle(Map data) {
  Map config = schedulerConfig()
  if (config == null) return
  runIn(config.interval, 'schedulerCycle', [data: [:], overwrite: false])
  def queue = state.queue ?: []
  def active = state.active
  schedulerDevices().each { device ->
        String id = device.id.toString()
        if (active?.id == id || queue.any { it.id == id }) return
        queue << [id: id, type: device.typeName]
  }
  state.queue = queue
  if ((state.gapUntil ?: 0L) <= now()) schedulerPump()
}

def schedulerPump() {
  if (state.active) return
  long remaining = (state.gapUntil ?: 0L) - now()
  if (remaining > 0) {
    runIn((int) ((remaining + 999L).intdiv(1000L)), 'schedulerPump')
    return
  }
  state.remove('gapUntil')
  Map config = schedulerConfig()
  if (config == null) return
  def devices = schedulerDevices()
  def queue = state.queue ?: []
  while (queue) {
    def entry = queue.remove(0)
    state.queue = queue
    def device = devices.find { it.id.toString() == entry.id && it.typeName == entry.type }
    if (device == null) continue
    if (!schedulerPollAvailable(device)) continue
    String pollId = UUID.randomUUID().toString()
    int watchdog = schedulerWatchdog(config)
    // Budget both waits per device; each is bounded by the initial watchdog.
    long lease = Math.max(config.interval * 3L, config.interval + devices.size() * (2L * watchdog + config.gap))
    state.active = [id: entry.id, pollId: pollId, requested: false]
    runIn(watchdog, 'schedulerTimeout', [data: [pollId: pollId, requested: false]])
    try {
      device.schedulerPollTracked(Math.min(lease, 86400L).intValue(), pollId)
        } catch (Exception error) {
      log.warn "${device.displayName} (${entry.id}): schedulerPollTracked failed (${error.message}); dispatch unknown, waiting for result or watchdog."
    }
    return
  }
}

private int schedulerWatchdog(Map config, int driverTimeout = MAX_DRIVER_POLL_SECONDS) {
  return Math.max(config.timeout, driverTimeout + 5)
}

private boolean schedulerPollAvailable(device) {
  String id = device.id.toString()
  def missing = state.missingPoll ?: []
  if (device.hasCommand('schedulerPollTracked')) {
    if (missing.contains(id)) {
      state.missingPoll = missing - id
      log.info "${device.displayName} (${id}): schedulerPollTracked is available again; scheduling resumed."
    }
    return true
  }
  if (!missing.contains(id)) {
    state.missingPoll = missing + id
    log.warn "${device.displayName} (${id}): driver ${device.typeName} does not expose schedulerPollTracked; skipped. Update and re-save the driver and its libraries."
  }
  return false
}

def schedulerRefreshStatus(event) {
  def active = state.active
  if (!active || event.deviceId.toString() != active.id) return
  Map data = event.jsonData
  if (data?.schedulerPollId != active.pollId || !active.pollId) return
  String value = event.value?.toString() ?: ''
  if (value.startsWith('Requested:') || value.startsWith('Partial:')) {
    if (!active.requested) {
      def timeout = data.timeoutSeconds
      if (!(timeout instanceof Number) || timeout < 1 || timeout > MAX_DRIVER_POLL_SECONDS || timeout.intValue() != timeout) {
        log.warn "Device ${active.id}: driver query timeout must be a whole number from 1 to ${MAX_DRIVER_POLL_SECONDS} s; keeping the initial watchdog."
        return
      }
      Map config = schedulerConfig()
      if (config == null) return
      active.requested = true
      unschedule('schedulerTimeout')
      runIn(schedulerWatchdog(config, timeout.intValue()), 'schedulerTimeout',
                [data: [pollId: active.pollId, requested: true]])
    }
    if (value.startsWith('Partial:')) active.partial = value
    state.active = active
    return
  }
  if (value.startsWith('Skipped:') || value.startsWith('Blocked:')) {
    schedulerFinish(value.startsWith('Skipped:') ? null : "${event.displayName}: ${value}", false)
    } else if (value.startsWith('Complete:') || value.startsWith('Timed out:') || value.startsWith('Interrupted:')) {
    schedulerFinish(value.startsWith('Complete:') ? null : "${event.displayName}: ${value}", true)
    } else {
    log.warn "Device ${active.id}: unexpected tracked refreshStatus; waiting for final status or watchdog."
  }
}

def schedulerTimeout(Map data = [:]) {
  def active = state.active
  if (!active?.pollId || data?.pollId != active.pollId || data.requested != active.requested) return
  String reason = !active.requested ? 'no driver start or skip status' :
        (active.partial ? "no driver final status after reports (${active.partial})" : 'no driver final status after start')
  schedulerFinish("Device ${active.id}: ${reason} before watchdog; result unknown.", true)
}

private void schedulerFinish(String problem, boolean applyGap) {
  state.remove('active')
  unschedule('schedulerTimeout')
  if (problem) log.warn problem
  Map config = schedulerConfig()
  int gap = config?.gap ?: 0
  if (applyGap && gap > 0) {
    state.gapUntil = now() + gap * 1000L
    runIn(gap, 'schedulerPump')
    } else {
    schedulerPump()
  }
}
