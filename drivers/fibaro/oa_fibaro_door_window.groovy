#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwaveContactCommon

metadata {
    definition(name: 'oa@fibaro-door-window', namespace: 'oa', author: 'Local', singleThreaded: true) {
        contactMetadata()
    }
}

private Map contactProfile() {
    // The owned ZW5 revision differs from the confirmed ZC10-15110001 sources
    // (0702/1002). Read-only parameter numbers follow that manual; no writes are
    // approved. Untyped binary/Basic and legacy alarm meanings remain unverified.
    [fingerprint: '010F/0701/1001', untypedBinaryContact: false,
     parameters: [1, 2, 3, 4, 10, 11, 12, 13, 14, 15, 20, 30, 31, 50, 51, 52, 53, 54, 55, 56, 70, 71, 72]]
}
