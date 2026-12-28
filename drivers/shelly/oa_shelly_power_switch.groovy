import groovy.json.JsonOutput
import groovy.json.JsonSlurper

#include oa.shellyPowerCommon
#include oa.zwaveVersionDiagnostics
#include oa.zwaveDiagnostics
#include oa.zwavePowerCommon

metadata {
    definition(name: 'oa@shelly-power-switch', namespace: 'oa', author: 'Local', singleThreaded: true) {
        diagnosticMetadata()
        capability 'Switch'
        capability 'PowerMeter'
        capability 'EnergyMeter'
        capability 'Refresh'
        command 'Diag System: Get Version'
        command 'Diag Parameter: Read All'
        attribute 'parameterValues', 'string'
        attribute 'parametersReadStatus', 'string'
        shellyProfile().parameters.each { attribute "parameter${it}", 'number' }
    }
    preferences { powerStartupPreferences() }
}

private Map shellyProfile() {
    [fingerprint: '0460/0002/0084', relay: true,
     parameters: [1, 17, 19, 20, 23, 25, 36, 39, 91, 92, 93, 94, 120, 201, 202, 203],
     removedParameters: [sinceMajor: 13, numbers: [91, 92, 93, 94]]]
}

def on() {
    return setRelay(0xFF)
}

def off() {
    return setRelay(0x00)
}

private List setRelay(int value) {
    if (!deviceProfile()) {
        log.warn 'On/Off refused: no supported Shelly switch fingerprint.'
        return null
    }
    if (!diagnosticStartRequest('switch', [value == 0 ? 'switch:off' : 'switch:on'], 32)) return null
    return sendSecure([
        zwave.switchBinaryV1.switchBinarySet(switchValue: (short) value),
        zwave.switchBinaryV1.switchBinaryGet()
    ])
}

def zwaveEvent(hubitat.zwave.commands.switchbinaryv1.SwitchBinaryReport command) {
    if (!deviceProfile()) return
    if (command.value == 0 || command.value == 0xFF) {
        diagnosticPublish(name: 'switch', value: command.value == 0 ? 'off' : 'on')
    } else {
        diagnosticIssue('invalid', "Ignoring indeterminate relay value: ${command.value}.")
    }
}

def zwaveEvent(hubitat.zwave.commands.basicv1.BasicReport command) {
    if (!deviceProfile()) return
    if (command.value == 0 || command.value == 0xFF || command.value instanceof Number && command.value >= 1 && command.value <= 99) {
        diagnosticPublish(name: 'switch', value: command.value == 0 ? 'off' : 'on')
    } else {
        diagnosticIssue('invalid', "Ignoring indeterminate Basic value: ${command.value}.")
    }
}
