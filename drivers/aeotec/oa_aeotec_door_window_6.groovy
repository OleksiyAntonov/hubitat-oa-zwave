#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwaveContactCommon

metadata {
    definition(name: 'oa@aeotec-door-window-6', namespace: 'oa', author: 'Local', singleThreaded: true) {
        contactMetadata()
    }
}

private Map contactProfile() {
    // The confirmed EU manual reverses binary polarity with P1; ambiguous P252 and reset P255 stay blocked.
    [fingerprint: '0086/0002/0070', binaryPolarityParameter: 1, basicContact: true,
     untypedBinaryContact: true, parameters: [1, 39, 101, 111, 121]]
}
