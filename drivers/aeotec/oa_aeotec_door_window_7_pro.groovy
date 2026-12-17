#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwaveContactCommon

metadata {
    definition(name: 'oa@aeotec-door-window-7-pro', namespace: 'oa', author: 'Local', singleThreaded: true) {
        contactMetadata()
        (22..24).each { attribute "parameter${it}", 'number' }
    }
    preferences {
        input name: 'proFirmware2Parameters', type: 'bool', defaultValue: false,
            title: 'Confirmed installed Pro firmware 2.x: include parameters 22-24 in manual reads',
            description: 'The reviewed manual is 02.00; this does not prove equivalence of other firmware. Parameter reads remain manual; only a stale battery may be read on Wake-Up.'
    }
}

private Map contactProfile() {
    [fingerprint: '0371/0002/000C', tilt: true, tamperEvents: [3],
     untypedBinaryContact: false, extendedDoorState: true,
     parameters: (1..(proFirmware2Enabled() ? 24 : 21)).toList()]
}

private boolean proFirmware2Enabled() {
    try {
        return settings?.proFirmware2Parameters == true
    } catch (Exception ignored) {
        // Hubitat compiles metadata without a settings context; safe navigation is not honoured there.
        return false
    }
}
