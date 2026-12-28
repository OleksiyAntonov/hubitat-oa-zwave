#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwavePowerCommon
#include oa.qubinoRelayCommon

metadata {
    definition(name:'oa@qubino-flush-1-relay',namespace:'oa',author:'Local', singleThreaded: true) { qubinoMetadata() }
    preferences {
        powerStartupPreferences()
        qubinoPreferences()
    }
}

private Map qubinoProfile() {
    // User-approved ZMNHAD1 manual v2.2 (SW S6); fingerprint from Z-Wave JS, pending installed-unit confirmation.
    [fingerprint:'0159/0002/0052',dual:false,flush1:true,
     parameters:[1,2,3,10,11,12,15,30,40,42,63,100,101,110,120]]
}
