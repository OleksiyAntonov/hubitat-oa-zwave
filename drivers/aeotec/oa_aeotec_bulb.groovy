#include oa.zwaveDiagnostics
#include oa.zwaveVersionDiagnostics
#include oa.zwaveSensorCommon
#include oa.zwaveLightingCommon

metadata {
    definition(name:'oa@aeotec-bulb',namespace:'oa',author:'Local', singleThreaded: true) { lightingMetadata() }
    preferences { lightingPreferences() }
}

private Map lightingProfile() {
    [fingerprint:'0371/0003/0002',parameters:[1,2,3,4,16,80,81,82],
     effectPresets:[
         1:[name:'Christmas', colors:18, strobe:0, rate:400, mode:1],
         2:[name:'Fire', colors:2, strobe:1, rate:15, mode:1],
         3:[name:'Flash', colors:1, strobe:1, rate:150, mode:1],
         4:[name:'Police', colors:34, strobe:1, rate:8, mode:1],
         5:[name:'Random Colors Fast', strobe:0, rate:500, mode:2],
         6:[name:'Random Colors Slow', strobe:0, rate:6000, mode:2]
     ]]
}
