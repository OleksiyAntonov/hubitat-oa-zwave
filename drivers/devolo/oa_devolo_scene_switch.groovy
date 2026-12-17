#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwaveButtonCommon

metadata {
    definition(name: 'oa@devolo-scene-switch', namespace: 'oa', author: 'Local', singleThreaded: true) {
        buttonMetadata()
    }
}

private Map buttonProfile() {
    // MT2652 / DEVE9359, certification ZC10-14090021. The manual does not number Central Scene
    // scenes; this map is from the 2026-12-02 press test on UG-Flur-T (pair modes 1/2 = 1),
    // where taps on buttons 1-4 reported scenes 1, 2, 5 and 6.
    [fingerprint: '0175/0100/0101', buttons: 4, sceneMap: [1: 1, 2: 2, 5: 3, 6: 4],
        parameters: [1, 2, 11, 12, 13, 14, 21, 22, 25, 30]]
}
