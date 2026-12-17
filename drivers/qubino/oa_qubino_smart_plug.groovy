#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwavePowerCommon
#include oa.qubinoRelayCommon

metadata {
    definition(name:'oa@qubino-smart-plug',namespace:'oa',author:'Local', singleThreaded: true) { qubinoMetadata() }
    preferences { powerStartupPreferences() }
}

private Map qubinoProfile() {
    // Z-Wave Europe ZMNHYD1 manual (HW2/FW3.00); installed FW41.11 applicability is unverified.
    [fingerprint:'0159/0002/0054',dual:false,
     parameters:[11,12,30,40,42,50,51,52,70,71,72,73,74]]
}
