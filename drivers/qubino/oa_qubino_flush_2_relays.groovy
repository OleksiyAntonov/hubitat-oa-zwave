#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwavePowerCommon
#include oa.qubinoRelayCommon

metadata {
    definition(name:'oa@qubino-flush-2-relays',namespace:'oa',author:'Local', singleThreaded: true) { qubinoMetadata() }
    preferences {
        powerStartupPreferences()
        qubinoPreferences()
    }
}

private Map qubinoProfile() {
    // Approved ZMNHB SW S5 manual; no installed-version/default interpretation.
    [fingerprint:'0159/0002/0051',dual:true,
     parameters:[1,2,10,11,12,13,14,15,30,40,41,42,43,63,64,110,120]]
}
