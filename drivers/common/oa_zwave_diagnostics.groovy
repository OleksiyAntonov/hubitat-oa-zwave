library(author: 'Local', name: 'zwaveDiagnostics', namespace: 'oa', description: 'Passive report diagnostics and bounded manual request tracking')

// Called by the drivers and libraries that include this library.
@SuppressWarnings('UnusedPrivateMethod')
private Map diagnosticApprovedProfile(String fingerprint, boolean confirmed1001 = false, boolean acknowledgedZwa008 = false,
                                      boolean experimentalZwa008Led = false) {
    def profiles = [
        '0086/0002/0064': [groups:[1], writes:[
            2:[size:1,ranges:[[0,1]]], 3:[size:2,ranges:[[10,3600]]],
            5:[size:1,ranges:[[1,2]]], 8:[size:1,ranges:[[10,30]]],
            39:[size:1,ranges:[[10,50]]], 40:[size:1,ranges:[[0,1]]],
            42:[size:1,ranges:[[1,100]]], 43:[size:2,ranges:[[1,30000]]],
            44:[size:1,ranges:[[1,100]]], 45:[size:1,ranges:[[1,11]]],
            46:[size:1,ranges:[[0,1]]], 48:[size:1,ranges:[[0,1]]],
            51:[size:1,ranges:[[0,100]]], 52:[size:1,ranges:[[0,100]]],
            55:[size:1,ranges:[[1,11]]], 58:[size:1,ranges:[[1,50]]],
            60:[size:1,ranges:[[1,5]]], 64:[size:1,ranges:[[1,2]]],
            101:[size:4,ranges:[[0,241]],mask:241], 102:[size:4,ranges:[[0,241]],mask:241],
            103:[size:4,ranges:[[0,241]],mask:241],
            111:[size:4,ranges:[[5,2678400]]], 112:[size:4,ranges:[[5,2678400]]],
            113:[size:4,ranges:[[5,2678400]]],
            202:[size:1,ranges:[[-50,50]]], 203:[size:2,ranges:[[-1000,1000]]]]],
        '0371/0002/0018': [groups:(1..11).toList(), writes:[
            3:[size:2,ranges:[[30,3600]],prerequisite:2],
            4:[size:1,ranges:[[0,11]]], 5:[size:1,ranges:[[0,2]]],
            7:[size:1,ranges:[[0,1]]], 9:[size:1,ranges:[[0,255]]],
            11:[size:1,ranges:[[0,6]]], 12:[size:2,ranges:[[0,65535]]],
            13:[size:2,ranges:[[0,30000]]], 14:[size:1,ranges:[[0,100]]],
            16:[size:2,ranges:[[-400,850]]], 18:[size:2,ranges:[[0,30000]]],
            21:[size:1,ranges:[[0,11]]], 39:[size:1,ranges:[[10,90]]],
            40:[size:1,ranges:[[0,1]]], 41:[size:1,ranges:[[0,255]]],
            42:[size:1,ranges:[[0,50]]], 43:[size:2,ranges:[[0,10000]]],
            44:[size:1,ranges:[[0,11]]], 45:[size:2,ranges:[[60,65535]]],
            46:[size:1,ranges:[[0,1]]],
            48:[size:1,ranges:[[0,255]]], 49:[size:2,ranges:[[-400,1000]]],
            50:[size:2,ranges:[[-400,1000]]], 51:[size:1,ranges:[[1,255]]],
            52:[size:1,ranges:[[0,100]]], 53:[size:1,ranges:[[0,100]]],
            54:[size:1,ranges:[[1,50]]], 55:[size:2,ranges:[[0,30000]]],
            57:[size:1,ranges:[[1,255]]], 58:[size:1,ranges:[[1,11]]],
            59:[size:1,ranges:[[1,11]]], 60:[size:1,ranges:[[1,5]]],
            64:[size:1,ranges:[[0,1]]], 81:[size:1,ranges:[[0,1]]],
            82:[size:1,ranges:[[0,9]]], 83:[size:1,ranges:[[0,9]]],
            84:[size:1,ranges:[[0,9]]], 85:[size:1,ranges:[[0,9]]],
            86:[size:1,ranges:[[0,9]]], 87:[size:1,ranges:[[0,9]]],
            88:[size:1,ranges:[[0,9]]], 89:[size:1,ranges:[[0,9]]],
            90:[size:1,ranges:[[0,9]]],
            101:[size:1,ranges:[[0,241]],mask:241], 102:[size:1,ranges:[[0,241]],mask:241],
            103:[size:1,ranges:[[0,241]],mask:241],
            111:[size:2,ranges:[[30,65535]]], 112:[size:2,ranges:[[30,65535]]],
            113:[size:2,ranges:[[30,65535]]],
            201:[size:2,ranges:[[-200,200]]], 202:[size:1,ranges:[[-100,100]]],
            203:[size:2,ranges:[[-10000,10000]]], 204:[size:1,ranges:[[-10,10]]]]],
        '0371/0003/00AF': [groups:[1,2], writes:[
            20:[size:1,ranges:[[0,2]]], 80:[size:1,ranges:[[0,2]]],
            81:[size:1,ranges:[[0,2]]], 91:[size:2,ranges:[[0,2300]]],
            92:[size:2,ranges:[[0,10000]]], 93:[size:1,ranges:[[0,100]]],
            // User-approved Aeotec F-plug guide definitions (2026-11-12): bits 1/2/4/8, 30-2592000 s.
            101:[size:4,ranges:[[0,15]],mask:15], 111:[size:4,ranges:[[30,2592000]]]]],
        '0371/0003/0002': [groups:[1], writes:[
            1:[size:1,ranges:[[0,2]]], 2:[size:1,ranges:[[0,1]]],
            4:[size:1,ranges:[[0,255]]], 16:[size:1,ranges:[[0,100]]],
            80:[size:1,ranges:[[0,1]]], 81:[size:2,ranges:[[2700,4999]]],
            82:[size:2,ranges:[[5000,6500]]]]],
        // Range Extender 6 ZW117-C15 (ZC10-16095248, manufacturer manual p. 3): only LED 82 and
        // device tag 254 are writable; 254=0 stays blocked (default 0 vs range 1-32767), 33/200/252/255 blocked.
        '0086/0004/0075': [groups:[1], writes:[
            82:[size:1,ranges:[[0,1]]], 254:[size:2,ranges:[[1,32767]]]]],
        // WallMote Quad ZW130-C (ZC10-17035521 Europe manual); 255 (reset/exclude) stays blocked.
        '0086/0002/0082': [groups:(1..9).toList(), writes:[
            1:[size:1,ranges:[[0,1]]], 2:[size:1,ranges:[[0,1]]], 3:[size:1,ranges:[[0,1]]],
            4:[size:1,ranges:[[1,1],[3,3]]], 39:[size:1,ranges:[[5,50]]]]],
        '0086/0002/0070': [groups:[1], writes:[
            1:[size:1,ranges:[[0,1]]], 39:[size:1,ranges:[[10,50]]],
            101:[size:1,ranges:[[0,1]]], 111:[size:4,ranges:[[0,2147483647]]],
            121:[size:1,ranges:[[1,3]]]]],
        // ZWA008 manufacturer PDF is firmware 1.00; owned 1.01 applicability and identity scope are unresolved.
        '0371/0002/0007': [groups:[1,2,3,4]],
        // Devolo MT2652 Europe manual (ZC10-14090021); parameter 13 value 6 is a source conflict and stays unwritable.
        '0175/0100/0101': [groups:(1..5).toList(), writes:[
            1:[size:1,ranges:[[0,2]]], 2:[size:1,ranges:[[0,2]]],
            11:[size:1,ranges:[[0,8]]], 12:[size:1,ranges:[[0,8]]],
            13:[size:1,ranges:[[0,5],[7,8]]], 14:[size:1,ranges:[[0,8]]],
            21:[size:1,ranges:[[1,2],[255,255]]], 22:[size:1,ranges:[[0,1]]],
            25:[size:1,ranges:[[0,1]]], 30:[size:1,ranges:[[0,2]]]]],
        // User-confirmed Pro Europe manual (ZC12-20060075); 15 (calibration) and 255 (reset) stay blocked.
        '0371/0002/000C': [groups:[1,2,3,4,5], writes:[
            1:[size:1,ranges:[[0,1]]], 4:[size:1,ranges:[[0,7]],mask:7]]],
        '0403/0002/0003': [groups:[1,2,3], associationCountRequired:true],
        '0403/0003/0001': [groups:[1]],
        // User-approved: this model may remove controller Node 1 to stop firmware power-report flooding.
        '0175/0001/0012': [groups:[1], controllerRemovalAllowed:true, writes:[
            1:[size:2,ranges:[[1,32767]]], 2:[size:2,ranges:[[1,32767]]],
            3:[size:2,ranges:[[10,1300]]], 4:[size:2,ranges:[[1,10000]]],
            5:[size:1,ranges:[[0,2]]], 6:[size:1,ranges:[[0,1]]],
            7:[size:1,ranges:[[1,3]]], 8:[size:2,ranges:[[0,32767]]],
            9:[size:1,ranges:[[0,3]]]]],
        // ZC10-16035016 v2.0 manual; writes require per-device compatibility confirmation.
        '010F/0602/1001': [groups:[1,2,3], writes:[
            1:[size:1,ranges:[[0,0]]], 2:[size:1,ranges:[[1,1]]],
            10:[size:1,ranges:[[100,100]]], 11:[size:1,ranges:[[100,100]]],
            12:[size:2,ranges:[[30,30]]], 13:[size:2,ranges:[[0,0]]],
            14:[size:2,ranges:[[60,60]]], 15:[size:1,ranges:[[1,1]]],
            40:[size:2,ranges:[[25000,25000]]], 42:[size:1,ranges:[[0,0]]]]],
        // ZC10-18025991 and its Fibaro v2.1 manual; conflicting 31/43 and undocumented 250-253 stay unwritable.
        '010F/0602/1003': [groups:[1,2,3], writes:[
            1:[size:1,ranges:[[0,1]]], 2:[size:1,ranges:[[0,1]]],
            3:[size:2,ranges:[[0,0],[10,30000]]], 10:[size:1,ranges:[[1,100]]],
            11:[size:1,ranges:[[1,100]]], 12:[size:2,ranges:[[5,600]]],
            13:[size:2,ranges:[[0,500]]], 14:[size:2,ranges:[[0,0],[5,32400]]],
            15:[size:1,ranges:[[0,1]]], 20:[size:1,ranges:[[0,1]]],
            21:[size:2,ranges:[[0,24900]]], 22:[size:2,ranges:[[100,25000]]],
            23:[size:1,ranges:[[1,6]]], 24:[size:2,ranges:[[0,99],[255,255]]],
            30:[size:1,ranges:[[0,63]],mask:63], 32:[size:2,ranges:[[1,32400]]],
            40:[size:2,ranges:[[1000,30000]]], 41:[size:1,ranges:[[0,9]]],
            42:[size:1,ranges:[[0,1],[3,9]]], 50:[size:1,ranges:[[0,3]],mask:3]]],
        '010F/0701/1001': [groups:[1,2,3,4,5]],
        '0159/0002/0051': [groups:(1..8).toList(), writes:[
            1:[size:1,ranges:[[0,1]]], 2:[size:1,ranges:[[0,1]]],
            10:[size:2,ranges:[[0,2],[255,255]]],
            11:[size:2,ranges:[[0,32535]]], 13:[size:2,ranges:[[0,32535]]],
            15:[size:1,ranges:[[0,1]]], 30:[size:1,ranges:[[0,1]]],
            40:[size:1,ranges:[[0,100]]], 41:[size:1,ranges:[[0,100]]],
            42:[size:2,ranges:[[0,32535]]], 43:[size:2,ranges:[[0,32535]]],
            110:[size:2,ranges:[[1,100],[1001,1100],[32536,32536]]],
            120:[size:1,ranges:[[0,127]]]]],
        // User-approved Flush 1 Relay PLUS manual v2.2 (SW S6) and Europe manual ZC10-18015974: root groups 1-9.
        // Blocked: 10 (2 vs 1 byte across sources), 12 (32535/32536), 63 (contradictory NO/NC text),
        // 100/101 (change endpoints and require exclusion/re-inclusion).
        '0159/0002/0052': [groups:(1..9).toList(), writes:[
            1:[size:1,ranges:[[0,1]]], 2:[size:1,ranges:[[0,1]]], 3:[size:1,ranges:[[0,1]]],
            11:[size:2,ranges:[[0,32535]]], 15:[size:1,ranges:[[0,1]]],
            30:[size:1,ranges:[[0,1]]], 40:[size:1,ranges:[[0,100]]],
            42:[size:2,ranges:[[0,32535]]],
            110:[size:2,ranges:[[1,100],[1001,1100],[32536,32536]]],
            120:[size:1,ranges:[[0,127]]]]],
        '0159/0002/0054': [groups:[1,2,3], writes:[
            11:[size:2,ranges:[[0,32535]]], 12:[size:2,ranges:[[0,32535]]],
            30:[size:1,ranges:[[0,1]]], 40:[size:1,ranges:[[0,100]]],
            42:[size:2,ranges:[[0,0],[30,32535]]],
            50:[size:2,ranges:[[0,4000]]], 51:[size:2,ranges:[[0,4000]]],
            52:[size:1,ranges:[[0,6]]], 70:[size:2,ranges:[[0,4000]]],
            71:[size:2,ranges:[[0,4000]]], 72:[size:1,ranges:[[0,125]]],
            73:[size:1,ranges:[[0,1]]], 74:[size:1,ranges:[[0,1]]]]],
        '0271/0001/1A75': [groups:[1,2,3,4], writes:[
            1:[size:2,ranges:[[5,900]]], 2:[size:2,ranges:[[0,0],[2,2000]]],
            3:[size:1,ranges:[[-1,-1],[0,60]]], 4:[size:2,ranges:[[100,500]]],
            6:[size:1,ranges:[[0,0],[5,120]]], 8:[size:1,ranges:[[0,1]]],
            9:[size:1,ranges:[[0,4]]], 10:[size:2,ranges:[[0,209],[255,255]]],
            11:[size:2,ranges:[[0,209],[255,255]]], 12:[size:2,ranges:[[0,209],[255,255]]],
            13:[size:2,ranges:[[0,209],[255,255]]], 14:[size:2,ranges:[[0,209],[255,255]]],
            15:[size:1,ranges:[[10,50]]], 16:[size:2,ranges:[[0,209],[255,255]]]]],
        // User-approved Z-Wave Europe MCOEMH9-CO2 manual: groups 1/2, parameter 1 only (1-2000 ppm).
        '015F/0902/5102': [groups:[1], controllerRemovalAllowed:true, writes:[1:[size:2,ranges:[[1,2000]]]]],
        // User-authorized manual writes for A8-9 EU units; parameter semantics are documented for KR 135A, not verified for EU 1352.
        // Europe manual and Z-Wave JS (which lists 1352) document only Lifeline group 1 (1 node); reads only.
        '015F/A803/1352': [groups:[1], associationReadOnly:true, writes:[
            1:[size:1,ranges:[[0,127]]], 2:[size:1,ranges:[[0,127]]],
            3:[size:1,ranges:[[0,127]]], 4:[size:1,ranges:[[0,127]]],
            5:[size:1,ranges:[[0,127]]], 6:[size:2,ranges:[[0,32767]]],
            7:[size:1,ranges:[[0,127]]], 8:[size:1,ranges:[[0,1]]],
            9:[size:1,ranges:[[0,1]]],
            10:[size:2,ranges:[[0,0],[35,32767]]], 11:[size:2,ranges:[[0,0],[35,32767]]],
            12:[size:2,ranges:[[0,0],[35,32767]]], 13:[size:2,ranges:[[0,0],[35,32767]]],
            14:[size:2,ranges:[[0,0],[35,32767]]], 15:[size:2,ranges:[[0,0],[35,32767]]],
            16:[size:2,ranges:[[0,0],[35,32767]]], 17:[size:2,ranges:[[0,0],[35,32767]]],
            18:[size:2,ranges:[[0,0],[35,32767]]]]],
        // Z-Wave Europe ZWA021 manual (ZC10-20076945) parameters 1-8; 8: 128 = external sensor, 206-255 = negative offset.
        // Only the mandatory Z-Wave Plus Lifeline group 1 is read; no other groups are documented, so no association writes.
        '0371/0002/0015': [groups:[1], associationReadOnly:true, writes:[
            1:[size:1,ranges:[[0,1]]], 2:[size:1,ranges:[[0,0],[5,30]]],
            3:[size:1,ranges:[[0,1]]], 4:[size:1,ranges:[[0,1]]],
            5:[size:1,ranges:[[0,50]]], 6:[size:1,ranges:[[0,100]]],
            7:[size:1,ranges:[[0,3]]], 8:[size:1,ranges:[[0,50],[128,128],[206,255]]]]],
        '0460/0007/0081': [groups:[1]],
        '0460/0002/0084': [groups:[1,2,3]]
    ]
    def profile = profiles[fingerprint]
    if (fingerprint == '0371/0002/0007' && acknowledgedZwa008) {
        profile = profile + [writes:[
            1:[size:1,ranges:[[0,1]]], 2:[size:1,ranges:[[0,1]]],
            4:[size:1,ranges:[[0,1]]], 5:[size:1,ranges:[[0,2]]],
            6:[size:1,ranges:[[0,2]]], 7:[size:1,ranges:[[0,99],[255,255]]],
            8:[size:1,ranges:[[0,99],[255,255]]], 11:[size:2,ranges:[[0,32400]]],
            12:[size:1,ranges:[[0,1]]], 13:[size:1,ranges:[[0,1]]],
            14:[size:1,ranges:[[0,1]]]]]
        if (experimentalZwa008Led) {
            profile.writes[3] = [size:1,ranges:[[0,7],[16,23]]]
        }
    }
    if (fingerprint == '010F/0602/1001' && !confirmed1001) {
        profile = [groups:profile.groups]
    }
    if (fingerprint in ['0460/0007/0081','0460/0002/0084']) {
        profile = profile + [writes:[
            36:[size:1,ranges:[[0,100]]], 39:[size:1,ranges:[[0,120]]]]]
    }
    if (fingerprint == '0460/0002/0084') {
        profile = profile + [writes:profile.writes + [1:[size:1,ranges:[[0,2]]]]]
    }
    return profile ?: [:]
}

private List diagnosticAttributeNames() {
    return ['lastMessageAt', 'lastReportAt', 'lastReportType', 'reportReceivedAt',
     'diagnosticCounters', 'diagnosticLastIssue', 'refreshStatus', 'refreshRequestedAt',
     'refreshFinishedAt', 'versionReadStatus', 'versionRequestedAt', 'versionFinishedAt',
     'switchCommandStatus', 'switchRequestedAt', 'switchFinishedAt',
     'parametersReadStartedAt', 'parametersReadFinishedAt', 'parameterObservedAt',
     'parameterSnapshot', 'associationGroupCount', 'associationReport', 'legacyAlarmObservations'] +
        (diagnosticHealthTracked() ? ['healthStatus', 'healthDetail'] : [])
}

@SuppressWarnings('UnusedPrivateMethod')
private void diagnosticMetadata() {
    capability 'Initialize'
    diagnosticAttributeNames().each { attribute it, 'string' }
    attribute 'parameterWriteStatus', 'string'
    command 'Diag Logging: Start'
    command 'Diag Logging: Stop'
    command 'Diag Counters: Reset Unsupported'
    command 'Diag Parameter: Get', [[name:'Parameter number', type:'NUMBER']]
    command 'Diag Parameter: Set', [
        [name:'Parameter number', type:'NUMBER'],
        [name:'Size', type:'NUMBER', description:'Documented size in bytes'],
        [name:'Value', type:'NUMBER', description:'Verify the documented meaning before writing']]
    command 'Diag Association: Count'
    command 'Diag Association: Read'
    command 'Diag Association: Add', [[name:'Group number', type:'NUMBER'], [name:'Node ID', type:'NUMBER']]
    command 'Diag Association: Remove', [[name:'Group number', type:'NUMBER'], [name:'Node ID', type:'NUMBER']]
    if (diagnosticHealthTracked()) command 'Diag Health: Retry'
}

// Optional driver hook diagnosticHealthTracking() returns true for listening/FLiRS actuators.
// Consecutive switch/refresh timeouts mark the node offline and block further switch/refresh
// radio traffic; any frame from the node restores online. Battery sleepers must not opt in.
private boolean diagnosticHealthTracked() {
    try {
        return diagnosticHealthTracking() == true
    } catch (MissingMethodException error) {
        if (error.method != 'diagnosticHealthTracking') throw error
        return false
    }
}

private int diagnosticHealthTimeoutLimit() { 5 }

private int diagnosticHealthProbeSeconds() { 600 }

// Timeout-based offline: blocks switch/refresh and probes periodically.
private boolean diagnosticHealthOffline() {
    return diagnosticHealthTracked() && state.diagnosticHealth instanceof Map &&
        state.diagnosticHealth.status == 'offline' && state.diagnosticHealth.reason != 'silence'
}

// Optional driver hook diagnosticSilenceLimitSeconds() (health-tracked drivers only): when no frame
// arrives for that long, healthStatus becomes offline (reason silence). Observation only: no radio
// traffic, no probe and no command blocking; any frame restores online.
@SuppressWarnings('ReturnNullFromCatchBlock')
private Integer diagnosticSilenceLimit() {
    if (!diagnosticHealthTracked()) return null
    try {
        def limit = diagnosticSilenceLimitSeconds()
        return limit instanceof Number && limit >= 3600 ? limit.intValue() : null
    } catch (MissingMethodException error) {
        if (error.method != 'diagnosticSilenceLimitSeconds') throw error
        return null
    }
}

// The Hubitat sandbox rejects locale category classes, so the default locale is kept.
@SuppressWarnings(['ReturnNullFromCatchBlock', 'SimpleDateFormatMissingLocale'])
private Long diagnosticLastFrameMs() {
    if (state.diagnosticLastFrameMs instanceof Number) return state.diagnosticLastFrameMs.longValue()
    String stamp = state.diagnosticLastMessageAt
    if (!stamp) return null
    try {
        return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX").parse(stamp).time
    } catch (java.text.ParseException error) {
        log.warn 'Stored diagnostic timestamp could not be parsed; last frame time is unknown.'
        return null
    }
}

private void diagnosticSilenceArm() {
    Integer limit = diagnosticSilenceLimit()
    if (limit == null) {
        unschedule('diagnosticSilenceCheck')
        return
    }
    Long last = diagnosticLastFrameMs()
    long remaining = last == null ? limit : limit - (now() - last).intdiv(1000L)
    runIn((int) Math.max(1L, remaining), 'diagnosticSilenceCheck')
}

def diagnosticSilenceCheck() {
    Integer limit = diagnosticSilenceLimit()
    if (limit == null) return
    Long last = diagnosticLastFrameMs()
    if (last == null) {
        diagnosticSilenceArm()
        return
    }
    long silent = (now() - last).intdiv(1000L)
    if (silent < limit) {
        runIn((int) (limit - silent), 'diagnosticSilenceCheck')
        return
    }
    def health = state.diagnosticHealth instanceof Map ? state.diagnosticHealth : [status: 'online', timeouts: 0]
    if (health.status == 'offline') return
    health.status = 'offline'
    health.reason = 'silence'
    health.since = diagnosticTimestamp()
    state.diagnosticHealth = health
    String lastSeen = state.diagnosticLastMessageAt ?: 'unknown'
    String detail = "Offline since ${health.since}: no frame from the node for ${(silent / 3600).intValue()} h " +
        "(limit ${(limit / 3600).intValue()} h; last frame ${lastSeen}). Observation only: no command sent or blocked; " +
        'any frame from the node restores online. Check the device physically. Driver inference, not the controller node state.'
    sendEvent(name: 'healthStatus', value: 'offline', descriptionText: detail)
    sendEvent(name: 'healthDetail', value: detail)
    log.warn detail
}

private void diagnosticHealthTimedOut(String operation) {
    if (!(operation in ['switch', 'refresh']) || !diagnosticHealthTracked()) return
    def health = state.diagnosticHealth instanceof Map ? state.diagnosticHealth : [status: 'online', timeouts: 0]
    health.timeouts = (health.timeouts ?: 0) + 1
    if ((health.status != 'offline' || health.reason == 'silence') && health.timeouts >= diagnosticHealthTimeoutLimit()) {
        health.remove('reason')
        health.status = 'offline'
        health.since = diagnosticTimestamp()
        state.diagnosticHealth = health
        String detail = "Offline since ${health.since}: ${health.timeouts} consecutive switch/refresh timeouts. " +
            "Switch and refresh commands are blocked; one probe Refresh every ${diagnosticHealthProbeSeconds()} s; " +
            'any frame from the node restores online. Driver inference, not the controller node state.'
        sendEvent(name: 'healthStatus', value: 'offline', descriptionText: detail)
        sendEvent(name: 'healthDetail', value: detail)
        log.warn detail
        runIn(diagnosticHealthProbeSeconds(), 'diagnosticHealthProbe')
        return
    }
    state.diagnosticHealth = health
}

private void diagnosticHealthSeen() {
    if (!diagnosticHealthTracked()) return
    def health = state.diagnosticHealth
    if (health instanceof Map && health.status == 'online' && !health.timeouts) return
    boolean wasOffline = health instanceof Map && health.status == 'offline'
    state.diagnosticHealth = [status: 'online', timeouts: 0]
    if (health instanceof Map && !wasOffline) return
    unschedule('diagnosticHealthProbe')
    String detail = wasOffline && health.reason == 'silence' ?
        "Online: frame received at ${diagnosticTimestamp()} after silence since ${health.since}." :
        wasOffline ?
        "Online: frame received at ${diagnosticTimestamp()} after offline since ${health.since}; commands allowed again." :
        "Online: frame received at ${diagnosticTimestamp()}."
    sendEvent(name: 'healthStatus', value: 'online', descriptionText: detail)
    sendEvent(name: 'healthDetail', value: detail)
    if (wasOffline) log.info detail
}

private boolean diagnosticHealthBlocks(String operation, String pollId = null) {
    if (!(operation in ['switch', 'refresh']) || state.diagnosticHealthProbe || !diagnosticHealthOffline()) return false
    String message = "Blocked: node unresponsive (healthStatus offline since ${state.diagnosticHealth.since}); " +
        'no Z-Wave command sent. Wait for a report, the periodic probe or use Diag Health: Retry.'
    diagnosticRequestStatus(operation, message, pollId)
    diagnosticIssue('blocked', message)
    return true
}

def diagnosticHealthProbe() {
    if (!diagnosticHealthOffline()) {
        unschedule('diagnosticHealthProbe')
        return
    }
    runIn(diagnosticHealthProbeSeconds(), 'diagnosticHealthProbe')
    diagnosticHealthSendProbe('Scheduled')
}

def "Diag Health: Retry"() {
    if (!diagnosticHealthOffline()) {
        log.info state.diagnosticHealth?.reason == 'silence' ?
            'Health retry not used for silence: no command sent. Check the device, then use Refresh if needed.' :
            'Health retry not needed: node is not marked offline; no command sent.'
        return
    }
    diagnosticHealthSendProbe('Manual')
}

private void diagnosticHealthSendProbe(String reason) {
    def commands
    state.diagnosticHealthProbe = true
    try {
        commands = refresh()
    } finally {
        state.remove('diagnosticHealthProbe')
    }
    if (commands && diagnosticSendZwave('refresh') { new hubitat.device.HubMultiAction(commands, hubitat.device.Protocol.ZWAVE) }) {
        log.info "${reason} health probe: read-only Refresh sent to an offline-marked node."
    }
}

// Hubitat throws IllegalStateException ("Z-Wave is unavailable") while its Z-Wave stack starts or
// restarts (for example after a hub reboot or driver update). Such a command never reached the radio,
// so the given pending operation ends as Not sent instead of timing out, the node health timeout counter
// is unchanged and nothing is retried. Returns true only when Hubitat accepted the command.
private boolean diagnosticSendZwave(String operation = null, Closure build) {
    try {
        def action = build()
        if (action == null) return false
        sendHubCommand(action)
        return true
    } catch (IllegalStateException error) {
        diagnosticSendRejected(operation, error.message)
        return false
    }
}

private void diagnosticSendRejected(String operation, String reason) {
    String message = "Not sent: Hubitat rejected the Z-Wave command (${reason ?: 'no reason given'}), " +
        'for example while its Z-Wave stack restarts; node health unchanged, nothing retried.'
    def requests = state.diagnosticRequests ?: [:]
    def request = operation ? requests.remove(operation) : null
    if (request) {
        state.diagnosticRequests = requests
        def fields = diagnosticOperation(operation)
        unschedule(fields.handler)
        diagnosticRequestStatus(operation, message, request.pollId, null, true)
        sendEvent(name: fields.finished, value: diagnosticTimestamp())
    }
    diagnosticIssue('notSent', message)
}

// Hubitat can drop Z-Wave replies for minutes after a restart (observed through 2026-12-09:
// nodes answered over RF, but parse() was not called). Startup reads therefore wait 7-8 minutes,
// staggered by device network ID.
@SuppressWarnings('UnusedPrivateMethod')
private int diagnosticStartupReadDelaySeconds() {
    String dni = device.deviceNetworkId ?: ''
    return 420 + Math.floorMod(dni.hashCode(), 60)
}

def initialize() {
    String reason = 'Interrupted: hub restart or driver initialization; result unknown. No commands retried.'
    def operations = [
        parametersPending: ['parametersReadTimeout', 'parametersReadStatus'],
        parameterWritePending: ['parameterWriteTimeout', 'parameterWriteStatus'],
        lightingEffectPending: ['lightingEffectTimeout', 'effectStatus'],
        lightingScenePending: ['lightingSceneTimeout', 'sceneStatus'],
        lightingColorPending: ['lightingColorTimeout', 'colorCommandStatus'],
        switchWritePending: ['switchWriteTimeout', 'switchCommandStatus'],
        colorWritePending: ['colorWriteTimeout', null],
        systemRefreshColorPending: ['systemRefreshColorTimeout', null],
        systemRefreshSensorsPending: ['systemRefreshSensorsTimeout', null],
        associationsReportPending: ['associationsReportCountTimeout', null]
    ]
    operations.each { key, fields ->
        def pending = state.remove(key)
        unschedule(fields[0])
        if (pending) {
            String message = key == 'parameterWritePending' && pending.prerequisite ?
                "Interrupted: prerequisite read for parameter ${pending.parameter} cancelled; no write sent." : reason
            if (fields[1]) sendEvent(name: fields[1], value: message)
            if (key == 'parametersPending') diagnosticParametersFinished()
            log.warn "${key}: ${message}"
        }
    }
    def requests = state.remove('diagnosticRequests') ?: [:]
    state.remove('diagnosticWakeUpUpdates')
    ['refresh', 'version', 'switch', 'wakeUpCapabilities', 'wakeUpInterval'].each { operation ->
        def fields = diagnosticOperation(operation)
        unschedule(fields.handler)
        if (requests[operation]) {
            diagnosticRequestStatus(operation, reason, requests[operation].pollId)
            sendEvent(name: fields.finished, value: diagnosticTimestamp())
            log.warn "${operation}: ${reason}"
        }
    }
    if (diagnosticHealthOffline()) runIn(diagnosticHealthProbeSeconds(), 'diagnosticHealthProbe')
    diagnosticSilenceArm()
    // Optional product hook; the Hubitat sandbox does not allow metaClass checks.
    try {
        productInitialize()
    } catch (MissingMethodException error) {
        if (error.method != 'productInitialize') throw error
    }
}

private boolean diagnosticInteger(value, long minimum, long maximum) {
    return value instanceof Number && Double.isFinite(value.doubleValue()) &&
        value >= minimum && value <= maximum && value.longValue() == value
}

def "Diag Parameter: Get"(Number number) {
    def profile = diagnosticToolsProfile()
    if (!profile || !diagnosticInteger(number,1,255) || !profile.parameters?.contains(number.intValue())) {
        log.warn 'Parameter Get refused: unknown identity or parameter is not in the verified read list.'
        return
    }
    if (state.parametersPending || state.parameterWritePending || state.sensorReadOnlyProbe) {
        log.warn 'Parameter operation already pending; wait for its reports or timeout.'
        return
    }
    int parameter = number.intValue()
    def request = zwave.configurationV1.configurationGet(parameterNumber:parameter)
    state.parametersPending = [parameter]
    state.parameterValues = [:]
    diagnosticParametersStarted()
    sendEvent(name:'parameterValues',value:'{}')
    sendEvent(name:'parametersReadStatus',value:"Requested parameters: ${parameter}")
    runIn(31,'parametersReadTimeout')
    log.info "Requesting parameter ${parameter}; a missing response is unknown."
    return zwaveSecureEncap(diagnosticFrame(request))
}

private def diagnosticFrame(command) {
    return command instanceof String ? command : command.format()
}

def "Diag Parameter: Set"(Number number, Number size, Number value) {
    def commands = diagnosticParameterWriteCommands(number, size, value)
    return commands ? delayBetween(commands, 3000) : null
}

// Null means the write was refused; the mask check rejects undocumented bits.
@SuppressWarnings(['ReturnsNullInsteadOfEmptyCollection', 'BitwiseOperatorInConditional'])
private List diagnosticParameterWriteCommands(Number number, Number size, Number value) {
    def profile = diagnosticToolsProfile()
    if (!profile || !diagnosticInteger(number,1,255)) {
        log.warn 'Parameter write refused: unknown identity or invalid parameter number.'
        return
    }
    def rule = profile.writes?.get(number.intValue())
    if (!rule || !diagnosticInteger(size,1,4) || size.intValue() != rule.size ||
        !diagnosticInteger(value,-2147483648L,4294967295L) ||
        !rule.ranges.any { value >= it[0] && value <= it[1] } ||
        (rule.containsKey('mask') && (value.longValue() & ~rule.mask.longValue()) != 0)) {
        log.warn 'Parameter write refused: no verified writable rule or invalid size/value for this device.'
        return
    }
    if (state.parametersPending || state.parameterWritePending || state.sensorReadOnlyProbe) {
        log.warn 'Parameter operation already pending; wait for its reports or timeout.'
        return
    }
    int parameter = number.intValue()
    int bytes = size.intValue()
    long requested = value.longValue()
    if (rule.prerequisite) {
        def get = zwave.configurationV1.configurationGet(parameterNumber:rule.prerequisite)
        state.parameterWritePending = [parameter:parameter,value:requested,size:bytes,
            prerequisite:rule.prerequisite,expiresAt:now() + 30000]
        runIn(30,'parameterWriteTimeout')
        String message = "Checking parameter ${rule.prerequisite} before writing parameter ${parameter}; no write sent."
        sendEvent(name:'parameterWriteStatus',value:message)
        log.info message
        return [zwaveSecureEncap(diagnosticFrame(get))]
    }
    return diagnosticStartParameterWrite(parameter,bytes,requested)
}

private List diagnosticStartParameterWrite(int parameter, int bytes, long requested) {
    long unsigned = requested < 0 ? requested + (1L << (bytes * 8)) : requested
    long encoded = requested >= (1L << (bytes * 8 - 1)) ? requested - (1L << (bytes * 8)) : requested
    def set = zwave.configurationV1.configurationSet(parameterNumber:parameter,size:bytes,scaledConfigurationValue:encoded.intValue())
    def get = zwave.configurationV1.configurationGet(parameterNumber:parameter)
    def commands = [zwaveSecureEncap(diagnosticFrame(set)),zwaveSecureEncap(diagnosticFrame(get))]
    state.parameterWritePending = [parameter:parameter,value:requested,unsigned:unsigned,size:bytes]
    runIn(30,'parameterWriteTimeout')
    sendEvent(name:'parameterWriteStatus',value:"Requested parameter ${parameter} = ${requested}; awaiting read-back.")
    log.warn "Requested parameter ${parameter} = ${requested}; a matching report is not proof of write causality."
    return commands
}

private void diagnosticCompleteParameterPrerequisite(Map pending, Number value) {
    state.remove('parameterWritePending')
    unschedule('parameterWriteTimeout')
    def rule = diagnosticToolsProfile()?.writes?.get(pending.parameter)
    String refusal
    if (now() >= pending.expiresAt) {
        refusal = "Prerequisite read timed out; parameter ${pending.parameter} was not written."
    } else if (rule?.prerequisite != pending.prerequisite ||
        !diagnosticInteger(value,30,3600) || value >= pending.value) {
        refusal = "Parameter ${pending.parameter} write refused: fresh parameter ${pending.prerequisite} must be 30-3600 and less than ${pending.value}; no write sent."
    }
    if (refusal) {
        sendEvent(name:'parameterWriteStatus',value:refusal)
        log.warn refusal
        return
    }
    def commands = diagnosticStartParameterWrite(pending.parameter,pending.size,pending.value)
    if (!diagnosticSendZwave { new hubitat.device.HubMultiAction(delayBetween(commands,3000),hubitat.device.Protocol.ZWAVE) }) {
        state.remove('parameterWritePending')
        unschedule('parameterWriteTimeout')
        sendEvent(name:'parameterWriteStatus',value:"Parameter ${pending.parameter} not written: Hubitat rejected the Z-Wave command; nothing retried.")
    }
}

def parameterWriteTimeout() {
    def pending = state.remove('parameterWritePending')
    if (!pending) return
    def message = pending.prerequisite ?
        "No fresh report for prerequisite parameter ${pending.prerequisite}; parameter ${pending.parameter} was not written." :
        "No matching report for parameter ${pending.parameter}; write result unknown."
    sendEvent(name:'parameterWriteStatus',value:message)
    log.warn message
}

def "Diag Association: Count"() {
    def profile = diagnosticToolsProfile()
    if (!profile?.groups) {
        log.warn 'Association count refused: identity or association support has not been verified for this driver.'
        return
    }
    def request = zwave.associationV1.associationGroupingsGet()
    log.info 'Requesting association group count; a missing response is unknown.'
    return zwaveSecureEncap(request.getJsonCMD(0x85,'getGroupCount',[],0x06))
}

def "Diag Association: Read"() {
    def groups = diagnosticAssociationGroups(diagnosticToolsProfile())
    if (!groups) {
        log.warn 'Association read refused: identity or association groups have not been verified for this driver.'
        return
    }
    log.info "Requesting association groups ${groups.join(', ')}; missing responses are unknown."
    return delayBetween(groups.collect { group ->
        def request = zwave.associationV1.associationGet(groupingIdentifier:group)
        zwaveSecureEncap(request.getJsonCMD(0x85,'getGroup',[group],0x03))
    },1000)
}

// Null means the allowed groups could not be determined, not an empty verified list.
@SuppressWarnings('ReturnsNullInsteadOfEmptyCollection')
private List diagnosticAssociationGroups(Map profile) {
    def groups = profile?.groups
    if (!groups || profile.associationCountRequired != true) return groups
    String count = device.currentValue('associationGroupCount')?.toString()
    if (!(count ==~ /[0-9]{1,3}/) || !diagnosticInteger(Integer.parseInt(count), 1, 255)) {
        log.warn 'Association operation refused: run Diag Association: Count and wait for its response first.'
        return null
    }
    return groups.findAll { it <= Integer.parseInt(count) }
}

def "Diag Association: Add"(Number group, Number node) { diagnosticChangeAssociation(group,node,false) }
def "Diag Association: Remove"(Number group, Number node) { diagnosticChangeAssociation(group,node,true) }

private def diagnosticChangeAssociation(Number group, Number node, boolean remove) {
    def profile = diagnosticToolsProfile()
    def groups = diagnosticAssociationGroups(profile)
    if (profile?.associationReadOnly) {
        log.warn 'Association change refused: this driver permits association reads only.'
        return
    }
    if (!groups || !diagnosticInteger(group,1,255) || !groups.contains(group.intValue()) ||
        !diagnosticInteger(node,1,232) || (remove && node.intValue() == 1 && profile.controllerRemovalAllowed != true)) {
        log.warn 'Association change refused: unverified group or invalid node; node 1 is protected from removal.'
        return
    }
    int groupId = group.intValue(), nodeId = node.intValue()
    def request = remove ? zwave.associationV1.associationRemove(groupingIdentifier:groupId,nodeId:[nodeId]) :
        zwave.associationV1.associationSet(groupingIdentifier:groupId,nodeId:[nodeId])
    log.warn "Requesting ${remove ? 'removal' : 'addition'} of node ${nodeId} in group ${groupId}; read the group separately to verify."
    return zwaveSecureEncap(remove ?
        request.getJsonCMD(0x85,'removeNodeIds',[[groupId:groupId,nodeIds:[nodeId]]]) :
        request.getJsonCMD(0x85,'addNodeIds',[groupId,nodeId]))
}

@SuppressWarnings('UnusedPrivateMethod')
private boolean parseDiagnosticAssociation(String description) {
    if (!description?.trim()?.startsWith('{')) return false
    def message
    try {
        message = new groovy.json.JsonSlurper().parseText(description)
    } catch (groovy.json.JsonException error) {
        return false
    }
    if (!(message instanceof Map) || message.cc != 0x85 || !(message.cmd in [3,6])) return false
    def groups = diagnosticToolsProfile()?.groups
    if (!groups || message.ep != 0 || !(message.values instanceof List) || message.values.isEmpty()) {
        log.warn 'Incomplete or invalid association response; membership remains unknown.'
        return true
    }
    message.values.each { entry ->
        def request = entry instanceof Map ? entry.request : null
        def response = entry instanceof Map ? entry.response : null
        if (message.cmd == 6 && request instanceof Map && request.methodName == 'getGroupCount' &&
            diagnosticInteger(request.nodeId,1,9007199254740991L) &&
            request.args == [] && diagnosticInteger(response,0,255)) {
            sendEvent(name:'associationGroupCount',value:response.toString())
            log.info "Association Group Count: ${response.intValue()}"
        } else if (message.cmd == 3 && request instanceof Map && request.methodName == 'getGroup' &&
            request.args instanceof List && request.args.size() == 1 &&
            diagnosticInteger(request.args[0],1,255) &&
            diagnosticAssociationGroups(diagnosticToolsProfile())?.contains(request.args[0].intValue()) &&
            response instanceof Map && diagnosticInteger(response.maxNodes,0,9007199254740991L) &&
            (!response.containsKey('groupId') || response.groupId == request.args[0]) &&
            (!response.containsKey('groupingIdentifier') || response.groupingIdentifier == request.args[0]) &&
            response.nodeIds instanceof List &&
            response.nodeIds.every { diagnosticInteger(it,1,9007199254740991L) } &&
            response.nodeIds.unique(false).size() == response.nodeIds.size() &&
            response.nodeIds.size() <= response.maxNodes) {
            def result = [requestedGroup:request.args[0].intValue(),maxNodes:response.maxNodes,nodeIds:response.nodeIds]
            sendEvent(name:'associationReport',value:groovy.json.JsonOutput.toJson(result))
            def reportedGroup = response.containsKey('groupId') || response.containsKey('groupingIdentifier')
            log.info "Association Report: requested group ${result.requestedGroup}, returned group ID ${reportedGroup ? 'matches' : 'unavailable'}, max nodes: ${result.maxNodes}, node IDs: ${result.nodeIds}"
        } else if (message.cmd == 6) {
            log.warn 'Missing or invalid Association Group Count response; count remains unknown.'
        } else {
            log.warn 'Incomplete or invalid association response; membership remains unknown.'
        }
    }
    return true
}

private String diagnosticTimestamp() {
    return new Date(now()).format("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", TimeZone.getTimeZone('UTC'))
}

private void diagnosticCount(String name) {
    def counters = state.diagnosticCounters ?: [:]
    counters[name] = (counters[name] ?: 0) + 1
    state.diagnosticCounters = counters
    diagnosticServiceEvent('diagnosticCounters', groovy.json.JsonOutput.toJson(counters))
}

// Every driver publishes each service attribute at most once per minute to limit hub load.
// No catch-up job is scheduled: state always keeps the exact latest values and the next frame
// after the interval publishes them.
private long diagnosticServiceIntervalMs() { 60000L }

// Explicit user actions pass force = true so their result is never hidden by the interval.
private void diagnosticServiceEvent(String name, value, boolean force = false) {
    def published = state.diagnosticServicePublishedAt instanceof Map ? state.diagnosticServicePublishedAt : [:]
    def last = published[name]
    if (!force && last instanceof Number && now() - last < diagnosticServiceIntervalMs()) return
    published[name] = now()
    state.diagnosticServicePublishedAt = published
    sendEvent(name: name, value: value)
}

def "Diag Counters: Reset Unsupported"() {
    def counters = state.diagnosticCounters ?: [:]
    counters.unsupported = 0
    state.diagnosticCounters = counters
    diagnosticServiceEvent('diagnosticCounters', groovy.json.JsonOutput.toJson(counters), true)
    log.info 'Unsupported diagnostic counter reset to zero; other diagnostics retained.'
}

@SuppressWarnings('UnusedPrivateMethod')
private void diagnosticMessage() {
    diagnosticHealthSeen()
    diagnosticCount('messages')
    state.diagnosticLastFrameMs = now()
    if (diagnosticSilenceLimit() != null) runIn(diagnosticSilenceLimit(), 'diagnosticSilenceCheck')
    state.diagnosticLastMessageAt = diagnosticTimestamp()
    diagnosticServiceEvent('lastMessageAt', state.diagnosticLastMessageAt)
}

private void diagnosticIssue(String kind, String message) {
    diagnosticCount(kind)
    sendEvent(name: 'diagnosticLastIssue', value: "${kind}: ${message}")
    def logged = state.diagnosticWarnings ?: [:]
    if (!logged.containsKey(kind) || now() - logged[kind] >= 60000) {
        log.warn "${kind}: ${message} (repeated warnings are limited to once per minute per category; see diagnosticCounters)"
        logged[kind] = now()
        state.diagnosticWarnings = logged
    }
}

private void diagnosticDebug(String message) {
    if ((state.diagnosticDebugUntil ?: 0) > now()) log.debug message
}

private void diagnosticLegacyAlarmValue(int endpoint, String property, value) {
    if (!diagnosticInteger(value,0,255)) {
        diagnosticIssue('invalid', "Invalid legacy Notification ${property} on endpoint ${endpoint}; observation not recorded.")
        return
    }
    def observations = state.legacyAlarmObservations instanceof Map ? state.legacyAlarmObservations : [:]
    String key = endpoint.toString()
    def fields = observations[key] instanceof Map ? observations[key] : [:]
    fields[property] = [value:value.intValue(), observedAt:diagnosticTimestamp()]
    observations[key] = fields
    state.legacyAlarmObservations = observations
    sendEvent(name:'legacyAlarmObservations',value:groovy.json.JsonOutput.toJson(observations))
    if (value != 0) {
        diagnosticIssue('legacyAlarm', "Nonzero legacy Notification ${property} on endpoint ${endpoint}; meaning unknown.")
    }
    diagnosticDebug "Observed legacy Notification ${property} on endpoint ${endpoint}; meaning unknown."
}

private boolean diagnosticLegacyAlarmEntry(Map message, entry) {
    if (message.cc != 0x71 || message.cmd != 5 || !(entry instanceof Map) ||
        entry.containsKey('request') || !(entry.property in ['alarmType','alarmLevel'])) return false
    if (!diagnosticInteger(message.ep,0,127) || entry.endpoint != message.ep ||
        entry.commandClass != message.cc ||
        entry.propertyKey != null || !entry.containsKey('newValue')) {
        diagnosticIssue('invalid', 'Invalid legacy Notification value-update context; observation not recorded.')
        return true
    }
    diagnosticLegacyAlarmValue(message.ep.intValue(),entry.property,entry.newValue)
    return true
}

private void diagnosticLegacyAlarmReport(command, int endpoint) {
    [alarmType:'v1AlarmType',alarmLevel:'v1AlarmLevel'].each { property, field ->
        def value = command."${field}"
        if (value != null) diagnosticLegacyAlarmValue(endpoint,property,value)
    }
}

@SuppressWarnings('UnusedPrivateMethod')
private void diagnosticUnknownNativeNotification(command, int endpoint = 0) {
    diagnosticLegacyAlarmReport(command,endpoint)
    diagnosticIssue('unsupported', 'Native Notification event is not interpreted by this driver; device state unchanged.')
}

private void diagnosticLegacyAlarmResponse(Map message, entry) {
    if (message.cc != 0x71 || message.cmd != 5 || !(entry instanceof Map) ||
        !(entry.request instanceof Map) || !(entry.response instanceof Map)) return
    def fields = ['alarmType','alarmLevel'].findAll { entry.response.containsKey(it) }
    if (!fields) return
    if (!diagnosticInteger(message.ep,0,127) || entry.request.methodName != 'get' ||
        !diagnosticInteger(entry.request.nodeId,1,9007199254740991L) ||
        !(entry.request.args instanceof List) || entry.request.args.size() != 1 ||
        !(entry.request.args[0] instanceof Map)) {
        diagnosticIssue('invalid', 'Invalid legacy Notification Get context; observation not recorded.')
        return
    }
    fields.each { property -> diagnosticLegacyAlarmValue(message.ep.intValue(),property,entry.response[property]) }
}

@SuppressWarnings('UnusedPrivateMethod')
private boolean diagnosticLegacyAlarmJson(String description) {
    if (!description?.trim()?.startsWith('{')) return false
    def message
    try {
        message = new groovy.json.JsonSlurper().parseText(description)
    } catch (groovy.json.JsonException error) {
        return false
    }
    if (!(message instanceof Map) || message.cc != 0x71 || message.cmd != 5 ||
        !(message.values instanceof List) || message.values.isEmpty()) return false
    boolean onlyLegacy = true
    message.values.each { entry ->
        diagnosticLegacyAlarmResponse(message,entry)
        if (!diagnosticLegacyAlarmEntry(message,entry)) onlyLegacy = false
    }
    return onlyLegacy
}

def "Diag Logging: Start"() {
    state.diagnosticDebugUntil = now() + 600000
    runIn(600, 'diagnosticLoggingStop')
    log.info 'Diagnostic debug enabled for ten minutes; no device queries started.'
}

def "Diag Logging: Stop"() {
    unschedule('diagnosticLoggingStop')
    diagnosticLoggingStop()
}

def diagnosticLoggingStop() {
    state.remove('diagnosticDebugUntil')
    log.info 'Diagnostic debug disabled.'
}

private Map diagnosticOperation(String operation) {
    [
        refresh: ['refreshStatus', 'refreshRequestedAt', 'refreshFinishedAt', 'diagnosticRefreshTimeout'],
        version: ['versionReadStatus', 'versionRequestedAt', 'versionFinishedAt', 'diagnosticVersionTimeout'],
        switch: ['switchCommandStatus', 'switchRequestedAt', 'switchFinishedAt', 'diagnosticSwitchTimeout'],
        wakeUpCapabilities: ['wakeUpCapabilitiesStatus', 'wakeUpCapabilitiesRequestedAt',
            'wakeUpCapabilitiesFinishedAt', 'diagnosticWakeUpCapabilitiesTimeout'],
        wakeUpInterval: ['wakeUpIntervalStatus', 'wakeUpIntervalRequestedAt',
            'wakeUpIntervalFinishedAt', 'diagnosticWakeUpIntervalTimeout']
    ][operation].with { [status: it[0], started: it[1], finished: it[2], handler: it[3]] }
}

@SuppressWarnings('UnusedPrivateMethod')
private void diagnosticSchedulerMetadata(String description) {
    def lease = [name:'Lease seconds', type:'NUMBER', description:description]
    command 'schedulerPoll', [lease]
    command 'schedulerPollTracked', [lease, [name:'Poll ID', type:'STRING', description:'ID supplied by oa@queryscheduler.']]
}

@SuppressWarnings('UnusedPrivateMethod')
private void diagnosticSchedulerSkip(String pollId, String reason) {
    diagnosticRequestStatus('refresh', "Skipped: ${reason}; nothing requested.", pollId, null, true)
}

private void diagnosticRequestStatus(String operation, String value, String pollId = null,
    Integer timeoutSeconds = null, boolean force = false) {
    def event = [name: diagnosticOperation(operation).status, value: value]
    if (pollId != null) {
        event.data = [schedulerPollId: pollId]
        if (timeoutSeconds != null) event.data.timeoutSeconds = timeoutSeconds
    }
    if (force || pollId != null) event.isStateChange = true
    sendEvent(event)
}

@SuppressWarnings('UnusedPrivateMethod')
private boolean diagnosticStartRequest(String operation, List expected, int timeoutSeconds,
    String pollId = null, boolean countHealthTimeout = true) {
    if (diagnosticHealthBlocks(operation, pollId)) return false
    def requests = state.diagnosticRequests ?: [:]
    if (requests[operation] && operation != 'switch') {
        log.warn "${operation} request already pending; wait for reports or timeout."
        return false
    }
    if (requests[operation]) log.warn 'Replacing the pending switch confirmation with the latest requested state.'
    requests[operation] = [expected: expected, received: []]
    if (!countHealthTimeout) requests[operation].countHealthTimeout = false
    if (pollId != null) requests[operation] += [pollId: pollId, timeoutSeconds: timeoutSeconds]
    state.diagnosticRequests = requests
    def fields = diagnosticOperation(operation)
    diagnosticRequestStatus(operation, "Requested: ${expected.join(', ')}; reports are not command acknowledgements.", pollId, timeoutSeconds)
    sendEvent(name: fields.started, value: diagnosticTimestamp())
    sendEvent(name: fields.finished, value: '')
    if (pollId == null) runIn(timeoutSeconds, fields.handler)
    else runIn(timeoutSeconds, fields.handler, [data: [pollId: pollId]])
    return true
}

private void diagnosticReport(String type, value = null) {
    diagnosticCount('reports')
    String timestamp = diagnosticTimestamp()
    state.diagnosticLastReport = [at: timestamp, type: type]
    diagnosticServiceEvent('lastReportAt', timestamp)
    diagnosticServiceEvent('lastReportType', type)
    def times = state.diagnosticReportTimes ?: [:]
    times[type] = timestamp
    state.diagnosticReportTimes = times
    diagnosticServiceEvent('reportReceivedAt', groovy.json.JsonOutput.toJson(times))
    diagnosticDebug "Accepted ${type} report."
    def requests = state.diagnosticRequests ?: [:]
    requests.keySet().toList().each { operation ->
        def request = requests[operation]
        def matches = request.expected.findAll { it == type || it == "${type}:${value}".toString() }
        request.received = (request.received + matches).unique()
        state.diagnosticRequests = requests
        if (request.expected.every { it in request.received }) {
            diagnosticFinishRequest(operation, false)
        } else if (matches) {
            diagnosticRequestStatus(operation,
                "Partial: received ${request.received.join(', ')}; waiting for ${(request.expected - request.received).join(', ')}.",
                request.pollId, request.timeoutSeconds)
        }
    }
}

private boolean diagnosticPublish(Map event) {
    diagnosticReport(event.name, event.value)
    sendEvent(event)
    return true
}

@SuppressWarnings('UnusedPrivateMethod')
private Boolean diagnosticBattery(value) {
    if (!(value instanceof Number) || value.intValue() != value ||
        !((value >= 0 && value <= 100) || value == 255)) {
        diagnosticIssue('invalid', 'Invalid battery report; power source is not inferred from percentage.')
        return false
    }
    sendEvent(name: 'batteryReportValue', value: value)
    if (value == 255) {
        diagnosticReport('battery')
        diagnosticIssue('batteryLow', 'Low-battery flag reported; no percentage supplied, previous percentage retained.')
        return true
    }
    return diagnosticPublish(name: 'battery', value: value, unit: '%')
}

private void diagnosticFinishRequest(String operation, boolean timedOut) {
    def requests = state.diagnosticRequests ?: [:]
    def request = requests.remove(operation)
    if (!request) return
    state.diagnosticRequests = requests
    def fields = diagnosticOperation(operation)
    unschedule(fields.handler)
    String status = timedOut ?
        "Timed out: received ${request.received.join(', ') ?: 'none'}; missing ${(request.expected - request.received).join(', ')}; unknown, not offline." :
        "Complete: received ${request.received.join(', ')}; reports observed, not proof of request causality."
    diagnosticRequestStatus(operation, status, request.pollId)
    sendEvent(name: fields.finished, value: diagnosticTimestamp())
    if (timedOut) {
        log.warn "${operation}: ${status}"
        if (request.countHealthTimeout != false) diagnosticHealthTimedOut(operation)
    }
}

def diagnosticRefreshTimeout(Map data = [:]) {
    if (state.diagnosticRequests?.refresh?.pollId != data?.pollId) return
    diagnosticFinishRequest('refresh', true)
}
def diagnosticVersionTimeout() { diagnosticFinishRequest('version', true) }
def diagnosticSwitchTimeout() { diagnosticFinishRequest('switch', true) }

private void diagnosticParametersStarted() {
    String timestamp = diagnosticTimestamp()
    state.diagnosticParameterSnapshot = [startedAt: timestamp, values: [:], observedAt: [:]]
    sendEvent(name: 'parametersReadStartedAt', value: timestamp)
    sendEvent(name: 'parametersReadFinishedAt', value: '')
    sendEvent(name: 'parameterSnapshot', value: groovy.json.JsonOutput.toJson(state.diagnosticParameterSnapshot))
}

@SuppressWarnings('UnusedPrivateMethod')
private void diagnosticParameterReport(Number parameter, Number value) {
    String key = parameter.intValue().toString()
    String timestamp = diagnosticTimestamp()
    def times = state.diagnosticParameterTimes ?: [:]
    times[key] = timestamp
    state.diagnosticParameterTimes = times
    sendEvent(name: 'parameterObservedAt', value: groovy.json.JsonOutput.toJson(times))
    if (state.parametersPending?.contains(parameter.intValue()) && state.diagnosticParameterSnapshot instanceof Map) {
        def snapshot = state.diagnosticParameterSnapshot
        snapshot.values[key] = value
        snapshot.observedAt[key] = timestamp
        state.diagnosticParameterSnapshot = snapshot
        sendEvent(name: 'parameterSnapshot', value: groovy.json.JsonOutput.toJson(snapshot))
    }
    def write = state.parameterWritePending
    if (write?.prerequisite == parameter.intValue()) {
        diagnosticCompleteParameterPrerequisite(write,value)
    } else if (!write?.prerequisite && write?.parameter == parameter.intValue()) {
        state.remove('parameterWritePending')
        unschedule('parameterWriteTimeout')
        long reported = value.longValue()
        def bytes = write.size
        if (bytes in [1,2,4] && reported < 0 && reported >= -(1L << (bytes * 8 - 1))) {
            reported += 1L << (bytes * 8)
        }
        boolean matches = value == write.value || (write.encoded != null && value == write.encoded) ||
            reported == write.unsigned
        String message = matches ? "Parameter write confirmed: ${parameter} = ${value}." :
            "Parameter write not confirmed: ${parameter} requested ${write.value}, reported ${value}."
        sendEvent(name:'parameterWriteStatus',value:message)
        if (matches) log.info "${message} A matching report does not prove causality." else log.warn message
    }
    diagnosticReport("parameter${key}")
}

private void diagnosticParametersFinished() {
    sendEvent(name: 'parametersReadFinishedAt', value: diagnosticTimestamp())
}
