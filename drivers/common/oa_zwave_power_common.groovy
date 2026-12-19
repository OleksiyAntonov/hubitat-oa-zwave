library(author: 'Local', name: 'zwavePowerCommon', namespace: 'oa', description: 'Shared Z-Wave electric meter definitions and V4 reads')

// Listening/FLiRS node: consecutive switch/refresh timeouts mark it offline and block further commands.
private boolean diagnosticHealthTracking() { true }

private void powerStartupPreferences() {
    input name:'startupRefreshEnabled', type:'bool', title:'Read actual state after hub start', defaultValue:true,
        description:'Sends the read-only Refresh (switch and meter Gets) 7-8 minutes after hub start or Initialize; never switches the device.'
}

// Called by diagnostics initialize() at hub start: read actual switch/meter state once, never set it.
def productInitialize() {
    try {
        powerPollingInitialize()
    } catch (MissingMethodException error) {
        if (error.method != 'powerPollingInitialize') throw error
    }
    unschedule('powerStartupRefresh')
    if (settings?.startupRefreshEnabled == false) return
    if (!diagnosticToolsProfile()) {
        log.warn 'Startup state read blocked: unknown or unsupported fingerprint; last-known state retained.'
        return
    }
    int seconds = diagnosticStartupReadDelaySeconds()
    runIn(seconds, 'powerStartupRefresh')
    log.info "Startup state read scheduled in ${seconds} s; last-known state retained until a report."
}

def powerStartupRefresh() {
    if (!diagnosticToolsProfile()) return
    // Lets a driver limit its startup read to fewer meter Gets than a manual Refresh.
    state.powerStartupRead = true
    def commands
    try {
        commands = refresh()
    } finally {
        state.remove('powerStartupRead')
    }
    if (commands) diagnosticSendZwave('refresh') { new hubitat.device.HubMultiAction(commands, hubitat.device.Protocol.ZWAVE) }
}

private Map powerMeterDefinition(scale) {
    return [
        0: [name:'energy', unit:'kWh', label:'Energy'],
        1: [name:'apparentEnergy', unit:'kVAh', label:'Apparent energy'],
        2: [name:'power', unit:'W', label:'Power'],
        3: [name:'pulseCount', unit:null, label:'Pulse count'],
        4: [name:'voltage', unit:'V', label:'Voltage'],
        5: [name:'amperage', unit:'A', label:'Current'],
        6: [name:'powerFactor', unit:null, label:'Power factor'],
        7: [name:'reactivePower', unit:'kVar', label:'Reactive power'],
        8: [name:'reactiveEnergy', unit:'kVarh', label:'Reactive energy']
    ].find { it.key == scale }?.value
}

private boolean powerMeterFinite(value) {
    return value instanceof Number && Double.isFinite(value.doubleValue())
}

private def powerMeterV4Get(int scale) {
    return zwave.meterV4.meterGet(properties1:(short) (0x40 | (scale << 3)),scale2:(short) 0)
}
