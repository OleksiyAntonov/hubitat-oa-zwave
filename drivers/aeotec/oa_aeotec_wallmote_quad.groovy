#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwaveButtonCommon

metadata {
    definition(name: 'oa@aeotec-wallmote-quad', namespace: 'oa', author: 'Local', singleThreaded: true) {
        buttonMetadata()
    }
}

private Map buttonProfile() {
    // ZW130-C, certification ZC10-17035521; P255 (reset/exclude) is never read or written.
    [fingerprint: '0086/0002/0082', buttons: 4, parameters: [1, 2, 3, 4, 39]]
}
