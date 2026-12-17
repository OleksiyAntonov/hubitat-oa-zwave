#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwaveContactCommon

metadata {
    definition(name: 'oa@aeotec-door-window-7', namespace: 'oa', author: 'Local', singleThreaded: true) {
        contactMetadata()
    }
    preferences {
        input name: 'acknowledgeZwa008Writes', type: 'bool', defaultValue: false,
            title: 'Allow manual writes using the non-Pro ZWA008 firmware 1.00 manual',
            description: 'Installed 1.01 applicability, product-type identity and EAN differ or remain unresolved. Parameters 9 and 10 remain blocked; parameter 3 requires a separate experimental opt-in. No writes are automatic.'
        input name: 'experimentalZwa008LedWrites', type: 'bool', defaultValue: false,
            title: 'Allow experimental parameter 3 LED writes',
            description: 'Requires the manual-write acknowledgement above. Parameter 3 meanings are conflicted; enable only for deliberate testing. Restore the original value after testing. No writes are automatic.'
    }
}

private Map contactProfile() {
    // User-confirmed Alliance-linked ZWA008 PDF, not the differently numbered Pro table.
    [fingerprint: '0371/0002/0007', tilt: true, tamperEvents: [3],
     untypedBinaryContact: false, parameters: (1..14).toList(),
     acknowledgedZwa008: nonProPreference('acknowledgeZwa008Writes'),
     experimentalZwa008Led: nonProPreference('experimentalZwa008LedWrites')]
}

private boolean nonProPreference(String name) {
    try {
        return settings?."${name}" == true
    } catch (Exception ignored) {
        // Hubitat evaluates metadata without a settings context.
        return false
    }
}
