#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.aeotecMotionCommon

metadata {
    definition(name: 'oa@aeotec-multisensor-7', namespace: 'oa', author: 'Local', singleThreaded: true) {
        motionMetadata()
    }
    preferences { motionPreferences() }
}

private Map motionProfile() {
    // ZC12-20120147 manual omits parameter 56; do not infer it from its neighbours.
    [fingerprint: '0371/0002/0018', generation: 7, powerParameter: 10,
     parameters: [1, 2, 3, 4, 5, 6, 7, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21,
        39, 40, 41, 42, 43, 44, 45, 46, 48, 49, 50, 51, 52, 53, 54, 55, 57, 58,
        59, 60, 61, 64, 81, 82, 83, 84, 85, 86, 87, 88, 89, 90, 101, 102, 103,
        111, 112, 113, 201, 202, 203, 204]]
}
