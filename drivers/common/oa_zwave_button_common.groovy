library(author: 'Local', name: 'zwaveButtonCommon', namespace: 'oa', description: 'Central Scene buttons and passive battery-controller diagnostics')

private void buttonMetadata() {
    sensorMetadata()
    ['Sensor', 'PushableButton', 'HoldableButton', 'ReleasableButton', 'Battery', 'Refresh'].each { capability it }
    attribute 'batteryReportValue', 'number'
    attribute 'buttonReportSource', 'string'
    attribute 'buttonRawScene', 'string'
    attribute 'buttonObservedAt', 'string'
    attribute 'buttonSceneSequence', 'number'
    attribute 'buttonDuplicateCount', 'number'
    attribute 'buttonSceneObservations', 'string'
    attribute 'powerManagementEvent', 'number'
    attribute 'powerManagementObservedAt', 'string'
    attribute 'lastWakeUpAt', 'string'
    attribute 'wakeUpCount', 'number'
}

private Map sensorProfile() {
    [parameters: []] + buttonProfile() + [refreshExpected: ['battery'], refreshTimeout: 32,
        extraJsonReports: true, emptyWakeUpNotification: true, valueNotifications: true]
}

private Map sensorCommandVersions() {
    // Decode stable fields only; these parser versions are not installed-version claims.
    [0x20: 1, 0x5B: 3, 0x70: 1, 0x71: 3, 0x80: 1, 0x84: 2, 0x98: 1, 0x6C: 1]
}

private List sensorRefreshCommands() {
    [zwave.batteryV1.batteryGet().format()]
}

def installed() { publishButtonCount() }
def updated() { publishButtonCount() }

private void productInitialize() {
    // Hold tracking cannot survive a restart; a later release is still published.
    state.remove('buttonsHeld')
}

private void publishButtonCount() {
    if (device.currentValue('numberOfButtons') != buttonProfile().buttons) {
        sendEvent(name: 'numberOfButtons', value: buttonProfile().buttons)
    }
}

private Boolean publishSensorMeasurement(type, scale, value) {
    diagnosticIssue('unsupported', 'No multilevel measurement is verified for this button controller.')
    return null
}

def zwaveEvent(hubitat.zwave.commands.centralscenev3.CentralSceneNotification command) {
    return publishSceneKey(command.sceneNumber, command.keyAttributes, command.sequenceNumber,
        'Central Scene notification')
}

private Boolean publishSceneKey(scene, key, sequence, String source) {
    if (diagnosticInteger(scene, 0, 255) && diagnosticInteger(key, 0, 255)) {
        // Raw report shows whether the unit numbers scenes per button (1-4) or per button and action (1-8).
        sendEvent(name: 'buttonRawScene', value: "scene=${scene} key=${key} sequence=${sequence ?: 'none'}".toString())
        recordSceneObservation(scene as int, key as int)
    }
    int buttons = buttonProfile().buttons
    Map sceneMap = buttonProfile().sceneMap
    int button
    if (sceneMap != null) {
        // Only scenes confirmed by a live press test produce button events.
        if (!diagnosticInteger(scene, 1, 255) || !diagnosticInteger(key, 0, 255) ||
            (sequence != null && !diagnosticInteger(sequence, 0, 255))) {
            diagnosticIssue('invalid', 'Invalid Central Scene scene/key attribute; no button event.')
            return false
        }
        def mapped = sceneMap[scene as int]
        if (mapped == null || !diagnosticInteger(key, 0, 2)) {
            diagnosticIssue('unsupported', "Scene ${scene} key ${key} has no confirmed button mapping; no button event.")
            return null
        }
        button = mapped as int
    } else {
        if (diagnosticInteger(scene, buttons + 1, buttons * 2) && diagnosticInteger(key, 0, 6)) {
            diagnosticIssue('unsupported', "Scene ${scene} matches the specification's per-action numbering; no mapping is confirmed, so no button event.")
            return null
        }
        if (!diagnosticInteger(scene, 1, buttons) || !diagnosticInteger(key, 0, 2) ||
            (sequence != null && !diagnosticInteger(sequence, 0, 255))) {
            diagnosticIssue('invalid', 'Invalid or unsupported Central Scene scene/key attribute; no button event.')
            return false
        }
        button = scene as int
    }
    String identity = "${scene}/${key}/${sequence}"
    if (sequence != null && state.buttonLastScene == identity) {
        long duplicates = ((state.buttonDuplicates ?: 0) as long) + 1
        state.buttonDuplicates = duplicates
        sendEvent(name: 'buttonDuplicateCount', value: duplicates)
        diagnosticDebug "Duplicate Central Scene ${identity} ignored; sequence number repeated."
        return true
    }
    if (sequence != null) {
        state.buttonLastScene = identity
        sendEvent(name: 'buttonSceneSequence', value: sequence)
    }
    publishButtonCount()
    def held = (state.buttonsHeld ?: []).collect { it as int }
    String action
    if (key == 2) {
        if (held.contains(button)) {
            diagnosticDebug "Button ${button} hold repeat suppressed until release."
            return true
        }
        state.buttonsHeld = held + button
        action = 'held'
    } else if (key == 1) {
        if (!held.contains(button)) {
            diagnosticDebug "Button ${button} release without an observed hold; published as reported."
        }
        state.buttonsHeld = held - button
        action = 'released'
    } else {
        action = 'pushed'
    }
    sendEvent(name: 'buttonReportSource', value: source)
    sendEvent(name: 'buttonObservedAt', value: diagnosticTimestamp())
    return diagnosticPublish(name: action, value: button, isStateChange: true, type: 'physical',
        descriptionText: "${device.displayName} button ${button} was ${action}")
}

private void recordSceneObservation(int scene, int key) {
    // Counts include duplicates and unmapped reports; they are evidence for press tests, not button events.
    Map observations = (state.buttonSceneObservations ?: [:]) as Map
    String observed = "${scene}/${key}".toString()
    if (!observations.containsKey(observed) && observations.size() >= 32) return
    observations[observed] = ((observations[observed] ?: 0) as long) + 1
    state.buttonSceneObservations = observations
    sendEvent(name: 'buttonSceneObservations', value: groovy.json.JsonOutput.toJson(observations.sort()))
}

def zwaveEvent(hubitat.zwave.commands.batteryv1.BatteryReport command) {
    return diagnosticBattery(command.batteryLevel)
}

def zwaveEvent(hubitat.zwave.commands.wakeupv2.WakeUpNotification command) {
    return recordButtonWakeUp()
}

private Boolean recordButtonWakeUp() {
    long count = ((state.buttonWakeUps ?: 0) as long) + 1
    state.buttonWakeUps = count
    diagnosticPublish(name: 'lastWakeUpAt', value: diagnosticTimestamp())
    sendEvent(name: 'wakeUpCount', value: count)
    diagnosticDebug 'Wake-Up observed; no queued reads, writes or awake-state changes initiated by this driver.'
    return true
}

def zwaveEvent(hubitat.zwave.commands.notificationv3.NotificationReport command) {
    diagnosticLegacyAlarmReport(command, 0)
    return recordButtonNotification(command.notificationType, command.event)
}

private Boolean recordButtonNotification(type, event) {
    if (!diagnosticInteger(type, 0, 255) || !diagnosticInteger(event, 0, 255)) {
        diagnosticIssue('invalid', 'Invalid notification identifiers.')
        return false
    }
    if (type != 8) {
        diagnosticIssue('unsupported', "Unmapped notification type=${type}, event=${event}.")
        return null
    }
    // Raw Power Management event only; battery percentage and charging state are not inferred.
    sendEvent(name: 'powerManagementObservedAt', value: diagnosticTimestamp())
    return diagnosticPublish(name: 'powerManagementEvent', value: event)
}

private Boolean sensorSpecificJson(Map message, Map entry) {
    if (message.cc == 0x84 && message.cmd == 7 && message.values == []) {
        return recordButtonWakeUp()
    }
    if (entry.request instanceof Map) return null
    def value = entry.containsKey('newValue') ? entry.newValue : entry.value
    if (message.cc == 0x5B && entry.property == 'scene') {
        def match = entry.propertyKey instanceof String ? (entry.propertyKey =~ /^0*([1-9][0-9]?)$/) : null
        if (!match) {
            diagnosticIssue('invalid', 'Central Scene value without a numeric scene key; no button event.')
            return false
        }
        return publishSceneKey(Integer.parseInt(match[0][1]), value, null, 'Central Scene value notification')
    }
    if (message.cc == 0x80 && entry.property == 'level' && entry.containsKey('newValue')) {
        return diagnosticBattery(entry.newValue)
    }
    if (message.cc == 0x71 && entry.notificationEvent instanceof Map) {
        return recordButtonNotification(entry.notificationEvent.type, entry.notificationEvent.event)
    }
    if (message.cc == 0x71 && entry.property == 'Power Management' && entry.containsKey('newValue')) {
        return recordButtonNotification(8, entry.newValue)
    }
    return null
}
