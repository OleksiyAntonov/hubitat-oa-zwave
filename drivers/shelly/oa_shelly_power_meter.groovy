import groovy.json.JsonOutput
import groovy.json.JsonSlurper

#include oa.shellyPowerCommon
#include oa.zwaveVersionDiagnostics
#include oa.zwaveDiagnostics
#include oa.zwavePowerCommon

metadata {
    definition(name: 'oa@shelly-power-meter', namespace: 'oa', author: 'Local', singleThreaded: true) {
        diagnosticMetadata()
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
    [fingerprint: '0460/0007/0081', relay: false,
     parameters: [36, 39, 120, 201, 202, 203]]
}
