#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwaveLightingCommon

metadata {
    definition(name:'oa@abus-bulb',namespace:'oa',author:'Local', singleThreaded: true) { lightingMetadata() }
    preferences { lightingPreferences() }
}

private Map lightingProfile() {
    // ABUS manual v1.3: white channels span 2700-6500 K; NTC is read-only, reset 255 excluded.
    [fingerprint:'0403/0003/0001',parameters:[1],colorTemperatureRange:[min:2700,max:6500]]
}
