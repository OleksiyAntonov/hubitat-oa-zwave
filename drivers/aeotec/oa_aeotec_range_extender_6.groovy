#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon

metadata {
    definition(name: 'oa@aeotec-range-extender-6', namespace: 'oa', author: 'Local', singleThreaded: true) {
        sensorMetadata()
        ['PowerSource', 'Refresh'].each { capability it }
    }
}

private Map sensorProfile() {
    // ZW117-C15, certification ZC10-16095248. P33 (set-only LED test) and P255 (reset) are never read or written.
    // Refresh is a read-only Version Get health check; a reply shows the node answered, not repeater traffic quality.
    [fingerprint: '0086/0004/0075', parameters: [82, 200, 252, 254],
        refreshExpected: ['version'], refreshTimeout: 32]
}

private Map sensorCommandVersions() {
    // Decode stable fields only; these parser versions are not installed-version claims.
    [0x20: 1, 0x70: 1, 0x72: 1, 0x86: 1]
}

private List sensorRefreshCommands() {
    [zwave.versionV1.versionGet().getJsonCMD(0x86, 'get', [], 0x12)]
}

def installed() { publishPowerSource() }
def updated() { publishPowerSource() }

private void publishPowerSource() {
    // Mains-only product (230 V plug-in); fixed by the product, not an observed report.
    if (matchingSensorDevice() && device.currentValue('powerSource') != 'mains') {
        sendEvent(name: 'powerSource', value: 'mains')
    }
}

private Boolean publishSensorMeasurement(type, scale, value) {
    diagnosticIssue('unsupported', 'No measurement is verified for this range extender.')
    return null
}

// Listening/FLiRS node: consecutive switch/refresh timeouts mark it offline and block further commands.
private boolean diagnosticHealthTracking() { true }
