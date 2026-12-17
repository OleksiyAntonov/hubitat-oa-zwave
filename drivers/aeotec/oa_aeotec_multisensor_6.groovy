#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.aeotecMotionCommon

metadata {
    definition(name: 'oa@aeotec-multisensor-6', namespace: 'oa', author: 'Local', singleThreaded: true) {
        motionMetadata()
    }
    preferences { motionPreferences() }
}

private Map motionProfile() {
    // 100, 110 and 255 are write-only reset triggers; FW 1.13 does not answer Gets for them.
    [fingerprint: '0086/0002/0064', generation: 6, powerParameter: 9,
     parameters: [2, 3, 4, 5, 8, 9, 39, 40, 41, 42, 43, 44, 45, 46, 48, 49, 50,
        51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 64, 101, 102, 103,
        111, 112, 113, 201, 202, 203, 204, 252]]
}
