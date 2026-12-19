library(author: 'Local', name: 'zwaveLightingCommon', namespace: 'oa', description: 'Observed RGBWW lamp state and explicit lighting controls; no configuration writes')

// Listening/FLiRS node: consecutive switch/refresh timeouts mark it offline and block further commands.
private boolean diagnosticHealthTracking() { true }

private void lightingMetadata() {
    sensorMetadata()
    ['Switch', 'SwitchLevel', 'ColorControl', 'Refresh'].each { capability it }
    if (lightingProfile().colorTemperatureRange) capability 'ColorTemperature'
    ['colorWarmWhite','colorColdWhite','colorRed','colorGreen','colorBlue'].each { attribute it, 'number' }
    // 'CT' is reserved for Kelvin ColorTemperature; consumers such as HA reject it without that capability.
    attribute 'colorMode', 'enum', lightingProfile().colorTemperatureRange ?
        ['RGB','White','CT','Mixed','Off','Unknown'] : ['RGB','White','Mixed','Off','Unknown']
    attribute 'colorCommandStatus', 'string'
    attribute 'scene', 'enum', ['Nachtlicht','Konzentration','Hell','Effect']
    attribute 'sceneStatus', 'string'
    command 'Scene: Select', [[name:'Scene*', type:'ENUM',
        constraints:['Konzentration','Nachtlicht','Hell','Effect']]]
    if (lightingProfile().effectPresets) {
        capability 'LightEffects'
        attribute 'effectStatus', 'string'
    }
    command 'Color: Get'
    command 'Color: Set RGB', [[name: 'Red', type: 'NUMBER'], [name: 'Green', type: 'NUMBER'], [name: 'Blue', type: 'NUMBER']]
    command 'Color: Set White', [[name: 'Warm white', type: 'NUMBER'], [name: 'Cold white', type: 'NUMBER']]
}

private void lightingPreferences() {
    input name:'fadeOnSeconds', type:'number', title:'On transition (seconds)', range:'0..127', defaultValue:1
    input name:'fadeOffSeconds', type:'number', title:'Off transition (seconds)', range:'0..127', defaultValue:10
    input name:'startupRefreshEnabled', type:'bool', title:'Read actual state after hub start', defaultValue:true,
        description:'Sends read-only level and color Get commands 7-8 minutes after hub start or Initialize; never switches the lamp.'
}

private Map sensorProfile() {
    lightingProfile() + [refreshExpected: ['switch','colorWarmWhite','colorColdWhite','colorRed','colorGreen','colorBlue'],
        refreshTimeout: 36, extraJsonReports: true, parameterObserver: { number, value ->
            publishLightingParameter(number, value)
        }]
}

def installed() { publishLightingCatalogs() }
def updated() { publishLightingCatalogs() }

// Called by diagnostics initialize() at hub start: read actual level/colors once, never set them.
def productInitialize() {
    unschedule('lightingStartupRefresh')
    if (settings?.startupRefreshEnabled == false) return
    int seconds = diagnosticStartupReadDelaySeconds()
    runIn(seconds, 'lightingStartupRefresh')
    log.info "Startup state read scheduled in ${seconds} s; last-known state retained until a report."
}

def lightingStartupRefresh() {
    def commands = refresh()
    if (commands) diagnosticSendZwave('refresh') { new hubitat.device.HubMultiAction(commands, hubitat.device.Protocol.ZWAVE) }
}

private void publishLightingCatalogs() {
    publishEffectCatalog()
    if (device.currentValue('colorMode') == 'CT' && !lightingProfile().colorTemperatureRange) {
        sendEvent(name:'colorMode', value:'White',
            descriptionText:'Renamed stored white-channel mode CT; no device command sent.')
    }
    if (!device.currentValue('scene')) {
        sendEvent(name:'scene', value:'Konzentration')
        sendEvent(name:'sceneStatus', value:'Default selection only; initialization sent no scene command.')
    }
}

private void publishEffectCatalog() {
    def presets = lightingProfile().effectPresets
    if (presets) {
        sendEvent(name:'lightEffects', value:groovy.json.JsonOutput.toJson(
            presets.collectEntries { id, preset -> [(id.toString()):preset.name] }))
    }
}

private void publishLightingParameter(number, value) {
    if (number == 1) lightingSceneObserve('animation', value)
    def presets = lightingProfile().effectPresets
    if (!presets || !(number in [1,2,3,4])) return
    if (number == 1) publishEffectCatalog()
    if (number == 1 && !(value in [0,1,2])) {
        diagnosticIssue('invalid', 'Unrecognized animation mode; configured effect is unknown.')
    }
    def values = state.parameterValues ?: [:]
    def pending = state.lightingEffectPending
    if (pending) {
        pending.observed[number.toString()] = value
        state.lightingEffectPending = pending
        if (pending.observed.keySet().containsAll(['1','2','3','4'])) {
            state.remove('lightingEffectPending')
            unschedule('lightingEffectTimeout')
            def mismatches = pending.expected.findAll { key, expected -> pending.observed[key] != expected }
            if (mismatches) {
                sendEvent(name:'effectName', value:'unknown')
                sendEvent(name:'effectStatus', value:"Different: effect parameter reports do not match ${pending.name}; inspect parameterValues.")
                log.warn "Effect read-back differs from requested ${pending.name}: ${mismatches.keySet().join(', ')}."
            } else {
                sendEvent(name:'effectName', value:pending.name)
                String colorNote = pending.expected.containsKey('4') ? '' : ' This request did not write color flags.'
                sendEvent(name:'effectStatus', value:"Matched: configuration for ${pending.name}.${colorNote} Visible animation and write causality are unverified.")
            }
        }
        return
    }
    if (values['1'] == 0) {
        sendEvent(name:'effectName', value:'Disabled')
        sendEvent(name:'effectStatus', value:'Custom animation disabled by last parameter 1 report.')
    } else if (values.keySet().containsAll(['1','2','3','4'])) {
        def matched = presets.find { id, preset ->
            values['1'] == preset.mode && values['2'] == preset.strobe &&
                values['3'] == preset.rate && (!preset.containsKey('colors') || values['4'] == preset.colors)
        }
        sendEvent(name:'effectName', value:matched?.value?.name ?: 'unknown')
        sendEvent(name:'effectStatus', value:'Last reported configuration; visible animation is unverified.')
    } else {
        sendEvent(name:'effectName', value:'unknown')
        sendEvent(name:'effectStatus', value:'Incomplete effect parameter observations.')
    }
}

def setEffect(Number effect) {
    def presets = lightingProfile().effectPresets
    if (!presets || !matchingSensorDevice() || !lightingInteger(effect,1,6) ||
        !presets.containsKey(effect.intValue())) {
        log.warn 'Effect refused: unsupported identity or effect number.'
        return
    }
    if (state.parametersPending || state.parameterWritePending || state.lightingEffectPending || state.lightingScenePending) {
        log.warn 'Effect refused: another parameter operation is pending.'
        return
    }
    def preset = presets[effect.intValue()]
    publishEffectCatalog()
    def expected = ['1':preset.mode, '2':preset.strobe, '3':preset.rate]
    if (preset.containsKey('colors')) expected['4'] = preset.colors
    def writes = []
    if (preset.containsKey('colors')) writes << [number:4, size:1, value:preset.colors]
    writes += [[number:2, size:1, value:preset.strobe],
               [number:3, size:4, value:preset.rate],
               [number:1, size:1, value:preset.mode]]
    def frames = writes.collect { entry ->
        zwaveSecureEncap(diagnosticFrame(zwave.configurationV1.configurationSet(
            parameterNumber:entry.number, size:entry.size, scaledConfigurationValue:entry.value)))
    }
    frames += [1,2,3,4].collect { number ->
        zwaveSecureEncap(diagnosticFrame(zwave.configurationV1.configurationGet(parameterNumber:number)))
    }
    frames << zwaveSecureEncap(zwave.switchMultilevelV2.switchMultilevelGet().format())
    state.parameterValues = [:]
    state.parametersPending = [1,2,3,4]
    state.lightingEffectPending = [name:preset.name, expected:expected, observed:[:]]
    diagnosticParametersStarted()
    sendEvent(name:'parameterValues', value:'{}')
    sendEvent(name:'parametersReadStatus', value:'Requested effect parameter read-back: 1, 2, 3, 4')
    sendEvent(name:'effectName', value:'unknown')
    sendEvent(name:'effectStatus', value:"Requested ${preset.name}; configuration read-back pending.")
    runIn(45,'parametersReadTimeout')
    runIn(46,'lightingEffectTimeout')
    log.warn "Experimental effect ${preset.name}: parameter 3 uses the observed four-byte encoding despite the documentation conflict."
    return delayBetween(frames,1000)
}

def lightingEffectTimeout() {
    def pending = state.remove('lightingEffectPending')
    if (!pending) return
    sendEvent(name:'effectName', value:'unknown')
    sendEvent(name:'effectStatus', value:"Incomplete: configuration for ${pending.name} is unknown.")
    log.warn "Effect ${pending.name} read-back timed out; result unknown."
}

def setNextEffect() { return adjacentEffect(1) }
def setPreviousEffect() { return adjacentEffect(-1) }

private def adjacentEffect(int step) {
    def presets = lightingProfile().effectPresets
    def current = presets?.find { id, preset -> preset.name == device.currentValue('effectName') }?.key
    if (!(current instanceof Number)) {
        log.warn 'Effect navigation refused: current named effect is unknown; select an effect explicitly.'
        return
    }
    return setEffect(((current.intValue() - 1 + step + presets.size()) % presets.size()) + 1)
}

private Map sensorCommandVersions() { [0x20: 1, 0x26: 2, 0x31: 5, 0x33: 1, 0x70: 1, 0x98: 1, 0x6C: 1] }
private List lightingColorGets() { (0..4).collect { zwave.switchColorV1.switchColorGet(colorComponentId: it).format() } }
private List sensorRefreshCommands() { [zwave.switchMultilevelV2.switchMultilevelGet().format()] + lightingColorGets() }

private boolean lightingInteger(value, int minimum, int maximum) {
    value instanceof Number && value.intValue() == value && value >= minimum && value <= maximum
}

private Integer lightingTransition(boolean turningOn) {
    def value = turningOn ? settings.fadeOnSeconds : settings.fadeOffSeconds
    if (value == null) return turningOn ? 1 : 10
    if (!lightingInteger(value, 0, 127)) {
        log.warn "Lighting command refused: ${turningOn ? 'On' : 'Off'} transition must be an integer from 0 to 127 seconds."
        return null
    }
    return value.intValue()
}

private void lightingExpireStaleRefresh() {
    if (!state.diagnosticRequests?.refresh) return
    def started = device.currentValue('refreshRequestedAt')
    if (!(started instanceof String) || !(started ==~ /\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z/)) return
    String cutoff = new Date(now() - (sensorProfile().refreshTimeout + 5) * 1000L)
        .format("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", TimeZone.getTimeZone('UTC'))
    if (started <= cutoff) {
        log.warn 'Clearing an expired refresh before scene selection; missing reports remain unknown.'
        diagnosticRefreshTimeout()
    }
}

def "Scene: Select"(String scene) {
    def presets = [
        Nachtlicht:[warm:255, cold:0, level:1],
        Konzentration:[warm:0, cold:255, level:100],
        Hell:[warm:255, cold:0, level:100]
    ]
    if (!matchingSensorDevice() || !(scene in ['Nachtlicht','Konzentration','Hell','Effect'])) {
        log.warn 'Scene refused: unsupported identity or unknown scene.'
        return
    }
    lightingExpireStaleRefresh()
    if (state.lightingScenePending || state.lightingColorPending || state.lightingEffectPending ||
        state.parametersPending || state.parameterWritePending ||
        state.diagnosticRequests?.refresh || state.diagnosticRequests?.switch) {
        String message = state.diagnosticRequests?.refresh ?
            'Scene refused: Refresh is still pending or its start time is unknown.' :
            'Scene refused: another lighting or parameter operation is pending.'
        sendEvent(name:'sceneStatus', value:message)
        log.warn message
        return
    }
    if (scene != 'Effect' && diagnosticHealthBlocks('switch')) {
        sendEvent(name:'sceneStatus', value:'Scene refused: node unresponsive (healthStatus offline); no command sent.')
        return
    }
    sendEvent(name:'scene', value:scene)
    if (scene == 'Effect') {
        sendEvent(name:'sceneStatus', value:'Effect selected only; no effect or device command was started.')
        return
    }
    def preset = presets[scene]
    def duration = lightingTransition(true)
    if (duration == null) {
        sendEvent(name:'sceneStatus', value:'Scene refused: invalid On transition setting.')
        return
    }
    def parameterFrames = []
    def expected = ['0':preset.warm, '1':preset.cold, '2':0, '3':0, '4':0, level:preset.level]
    if (lightingProfile().effectPresets) {
        parameterFrames = diagnosticParameterWriteCommands(1, 1, 0)
        if (!parameterFrames) {
            sendEvent(name:'sceneStatus', value:'Scene refused: animation-disable command could not be prepared.')
            log.warn 'Scene refused: animation-disable command could not be prepared.'
            return
        }
        expected.animation = 0
    }
    def levelFrames = lightingLevelWriteCommands(preset.level == 100 ? 99 : preset.level, 'on', duration)
    def colorFrames = lightingColorWriteCommands([0:preset.warm, 1:preset.cold, 2:0, 3:0, 4:0])
    def lastLevel = device.currentValue('level')
    if (lastLevel instanceof String && lastLevel ==~ /\d{1,3}/) lastLevel = lastLevel.toInteger()
    boolean knownLevel = lightingInteger(lastLevel, 0, 100)
    if (!knownLevel) log.warn 'Scene brightness is unknown; applying color before level without comparing brightness.'
    boolean decreasing = knownLevel && preset.level < lastLevel
    def writes = parameterFrames ? [parameterFrames[0], 'delay 1000'] : []
    if (decreasing) {
        writes += [levelFrames[0], "delay ${(duration + 1) * 1000}".toString(), colorFrames[0], 'delay 1000']
    } else {
        writes += [colorFrames[0], 'delay 1000', levelFrames[0], "delay ${(duration + 1) * 1000}".toString()]
    }
    def reads = (parameterFrames ? [parameterFrames[1]] : []) + [levelFrames[1]] + colorFrames.drop(1)
    state.lightingScenePending = [name:scene, expected:expected, observed:[:],
        notBefore: now() + (duration + 2 + (parameterFrames ? 1 : 0)) * 1000L]
    state.lightingColorPending.notBefore = state.lightingScenePending.notBefore
    sendEvent(name:'sceneStatus', value:"Requested ${scene}; configuration and lighting reports pending.")
    if (parameterFrames) runIn(duration + 30, 'parameterWriteTimeout')
    runIn(duration + 45, 'lightingColorTimeout')
    runIn(duration + 75, 'lightingSceneTimeout')
    return writes + delayBetween(reads, 1000)
}

private void lightingSceneObserve(String key, value) {
    def pending = state.lightingScenePending
    if (!pending || !pending.expected.containsKey(key) ||
        (pending.notBefore instanceof Number && now() < pending.notBefore)) return
    pending.observed[key] = value
    state.lightingScenePending = pending
    if (!pending.observed.keySet().containsAll(pending.expected.keySet())) return
    state.remove('lightingScenePending')
    unschedule('lightingSceneTimeout')
    def mismatches = pending.expected.findAll { field, expected -> pending.observed[field] != expected }
    String message = mismatches ?
        "Different: ${pending.name} read-back differs for ${mismatches.keySet().join(', ')}." :
        "Matched: ${pending.name} read-backs; appearance and write causality are unverified."
    sendEvent(name:'sceneStatus', value:message)
    if (mismatches) log.warn message
}

def lightingSceneTimeout() {
    def pending = state.remove('lightingScenePending')
    if (!pending) return
    String message = "Incomplete: ${pending.name} read-back missing ${(pending.expected.keySet() - pending.observed.keySet()).join(', ')}."
    sendEvent(name:'sceneStatus', value:message)
    log.warn message
}

def on() {
    def duration = lightingTransition(true)
    if (duration != null) return lightingLevelCommand(255, 'on', duration)
}
def off() {
    def duration = lightingTransition(false)
    if (duration != null) return lightingLevelCommand(0, 'off', duration)
}
def setLevel(Number level, Number duration = null) {
    if (!lightingInteger(level, 0, 100)) {
        log.warn 'Set Level refused: integer level 0-100 required.'
        return
    }
    if (duration == null) duration = lightingTransition(level != 0)
    if (!lightingInteger(duration, 0, 127)) {
        log.warn 'Set Level refused: integer level 0-100 and duration 0-127 seconds required.'
        return
    }
    return lightingLevelCommand(level == 100 ? 99 : level.intValue(), level == 0 ? 'off' : 'on', duration.intValue())
}

private def lightingLevelCommand(int level, String expected, int duration) {
    def commands = lightingLevelWriteCommands(level, expected, duration)
    return commands ? delayBetween(commands, (duration + 1) * 1000) : null
}

private List lightingLevelWriteCommands(int level, String expected, int duration) {
    if (!matchingSensorDevice() || state.lightingScenePending) {
        log.warn 'Lighting command refused: unsupported identity or scene read-back pending.'
        return
    }
    def targets = ["switch:${expected}".toString()]
    if (level != 255) targets << "level:${level == 99 ? 100 : level}".toString()
    if (!diagnosticStartRequest('switch', targets, duration + 32)) return null
    return [
        zwaveSecureEncap(zwave.switchMultilevelV2.switchMultilevelSet(value: level, dimmingDuration: duration).format()),
        zwaveSecureEncap(zwave.switchMultilevelV2.switchMultilevelGet().format())]
}

def "Color: Get"() {
    if (!matchingSensorDevice()) {
        log.warn 'Color read refused: unsupported or unknown fingerprint.'
        return
    }
    return delayBetween(lightingColorGets().collect { zwaveSecureEncap(it) }, 1000)
}

def "Color: Set RGB"(Number red, Number green, Number blue) {
    if (![red,green,blue].every { lightingInteger(it,0,255) }) {
        log.warn 'RGB command refused: integer channel values 0-255 required.'
        return
    }
    return lightingColorCommand([0:0, 1:0, 2:red.intValue(), 3:green.intValue(), 4:blue.intValue()])
}

def "Color: Set White"(Number warmWhite, Number coldWhite) {
    if (![warmWhite,coldWhite].every { lightingInteger(it,0,255) }) {
        log.warn 'White command refused: integer channel levels 0-255, not kelvin, required.'
        return
    }
    return lightingColorCommand([0:warmWhite.intValue(), 1:coldWhite.intValue(), 2:0, 3:0, 4:0])
}

def setColorTemperature(Number temperature, Number level = null, Number transitionTime = null) {
    def range = lightingProfile().colorTemperatureRange
    if (!range || !matchingSensorDevice() || !lightingInteger(temperature,range.min,range.max) ||
        (level != null && !lightingInteger(level,0,100)) ||
        (transitionTime != null && !lightingInteger(transitionTime,0,127))) {
        log.warn 'Set Color Temperature refused: unsupported identity or invalid temperature, level, or transition.'
        return
    }
    if (state.lightingColorPending || state.lightingScenePending || (level != null && state.diagnosticRequests?.switch)) {
        log.warn 'Set Color Temperature refused: another lighting operation is pending.'
        return
    }
    if (transitionTime != null && transitionTime > 0 && level == null) {
        log.warn 'Set Color Temperature refused: transitions apply only to an accompanying brightness change.'
        return
    }
    Integer duration = level == null ? null :
        (transitionTime == null ? lightingTransition(level != 0) : transitionTime.intValue())
    if (level != null && duration == null) return
    def components = lightingColorTemperatureComponents(temperature.intValue(), range)
    def commands = lightingColorWriteCommands(components)
    if (!commands) return
    if (level != null) {
        commands += lightingLevelWriteCommands(
            level == 100 ? 99 : level.intValue(), level == 0 ? 'off' : 'on', duration.intValue())
        if (commands.size() < 8) return
    }
    return delayBetween(commands,1000)
}

private Map lightingColorTemperatureComponents(int temperature, Map range) {
    double warmMired = 1000000d / range.min
    double coldMired = 1000000d / range.max
    double targetMired = 1000000d / temperature
    int cold = Math.round(255d * (warmMired - targetMired) / (warmMired - coldMired))
    return [0:255 - cold, 1:cold, 2:0, 3:0, 4:0]
}

private Integer lightingReportedColorTemperature(int warm, int cold, Map range) {
    int total = warm + cold
    if (total <= 0) return null
    double warmMired = 1000000d / range.min
    double coldMired = 1000000d / range.max
    double mired = (warm / (double) total) * warmMired + (cold / (double) total) * coldMired
    return Math.round(1000000d / mired)
}

def setColor(Map color) {
    def hue = color?.hue
    def saturation = color?.saturation
    if (![hue,saturation].every { it instanceof Number && Double.isFinite(it.doubleValue()) && it >= 0 && it <= 100 } ||
        (color.containsKey('level') && !lightingInteger(color.level,0,100))) {
        log.warn 'Set Color refused: hue/saturation 0-100 and optional integer level 0-100 required.'
        return
    }
    if (!matchingSensorDevice() || state.lightingColorPending || state.lightingScenePending) {
        log.warn 'Set Color refused: unsupported identity or color read-back already pending.'
        return
    }
    if (color.containsKey('level') && lightingTransition(color.level != 0) == null) return
    def rgb = colorUtils.hsvToRGB([hue,saturation,100])
    def frames = "Color: Set RGB"(rgb[0],rgb[1],rgb[2])
    if (color.containsKey('level')) frames += setLevel(color.level)
    return frames
}

def setHue(Number hue) { setColor([hue:hue, saturation:device.currentValue('saturation')]) }
def setSaturation(Number saturation) { setColor([hue:device.currentValue('hue'), saturation:saturation]) }

private def lightingColorCommand(Map components) {
    def commands = lightingColorWriteCommands(components)
    return commands ? delayBetween(commands, 1000) : null
}

private List lightingColorWriteCommands(Map components) {
    if (!matchingSensorDevice() || state.lightingColorPending || state.lightingScenePending) {
        log.warn 'Color command refused: unsupported identity or color read-back already pending.'
        return
    }
    if (diagnosticHealthBlocks('switch')) return
    state.lightingColorPending = [expected: components.collectEntries { key,value -> [(key.toString()):value] }, observed:[:]]
    sendEvent(name:'colorCommandStatus', value:'Requested: five-channel read-back pending; state is not optimistic.')
    runIn(45, 'lightingColorTimeout')
    def table = [warmWhite:components[0], coldWhite:components[1], red:components[2], green:components[3], blue:components[4]]
    def command = zwave.switchColorV1.switchColorSet(colorComponents:components)
    return [zwaveSecureEncap(command.getJsonCMD(0x33,'set',[table]))] +
        lightingColorGets().collect { zwaveSecureEncap(it) }
}

def lightingColorTimeout() {
    def pending = state.remove('lightingColorPending')
    if (!pending) return
    String message = "Unknown: incomplete color read-back; missing ${(pending.expected.keySet()-pending.observed.keySet()).join(', ')}."
    sendEvent(name:'colorCommandStatus',value:message)
    log.warn message
}

def zwaveEvent(hubitat.zwave.commands.switchmultilevelv2.SwitchMultilevelReport command) { publishLightingLevel(command.value) }
def zwaveEvent(hubitat.zwave.commands.basicv1.BasicReport command) { publishLightingLevel(command.value) }
def zwaveEvent(hubitat.zwave.commands.switchcolorv1.SwitchColorReport command) { publishLightingColor(command.colorComponentId,command.value) }

private Boolean publishLightingLevel(value) {
    if (lightingInteger(value,255,255)) {
        // An on indication does not supply a measured brightness.
        return diagnosticPublish(name:'switch',value:'on')
    }
    if (!lightingInteger(value,0,99)) {
        diagnosticIssue('invalid','Invalid or unknown dimmer level; previous level retained.')
        return false
    }
    lightingSceneObserve('level', value == 99 ? 100 : value)
    diagnosticPublish(name:'level',value:value == 99 ? 100 : value,unit:'%')
    return diagnosticPublish(name:'switch',value:value == 0 ? 'off' : 'on')
}

private Boolean publishLightingColor(component,value) {
    if (!lightingInteger(component,0,4) || !lightingInteger(value,0,255)) {
        diagnosticIssue('invalid','Invalid or unsupported color component report.')
        return false
    }
    String key = component.intValue().toString()
    lightingSceneObserve(key, value.intValue())
    def values = state.colorComponentValues ?: [:]
    values[key] = value.intValue()
    state.colorComponentValues = values
    def names = ['colorWarmWhite','colorColdWhite','colorRed','colorGreen','colorBlue']
    diagnosticPublish(name:names[component.intValue()],value:value)
    if ((0..4).every { values.containsKey(it.toString()) }) {
        def active = values.findAll { it.value > 0 }.keySet()
        boolean rgb = active.any { it in ['2','3','4'] }
        boolean white = active.any { it in ['0','1'] }
        def temperatureRange = lightingProfile().colorTemperatureRange
        String mode = rgb ? (white ? 'Mixed' : 'RGB') :
            (white ? (temperatureRange ? 'CT' : 'White') : 'Off')
        sendEvent(name:'colorMode',value:mode)
        if (rgb && !white) {
            def hsv = colorUtils.rgbToHSV([values['2'],values['3'],values['4']])
            sendEvent(name:'hue',value:hsv[0])
            sendEvent(name:'saturation',value:hsv[1])
            sendEvent(name:'color',value:String.format(Locale.ROOT,'#%02X%02X%02X',values['2'],values['3'],values['4']))
        } else {
            sendEvent(name:'color',value:'unknown')
        }
        if (white && !rgb && temperatureRange) {
            Integer temperature = lightingReportedColorTemperature(values['0'],values['1'],temperatureRange)
            if (temperature != null) sendEvent(name:'colorTemperature',value:temperature,
                descriptionText:'Estimated from reported warm/cold channel mix; not calibrated.')
        }
    }
    def pending = state.lightingColorPending
    if (pending && (!(pending.notBefore instanceof Number) || now() >= pending.notBefore)) {
        pending.observed[key] = value.intValue()
        state.lightingColorPending = pending
        if (pending.observed.size() == 5) {
            state.remove('lightingColorPending')
            unschedule('lightingColorTimeout')
            String message = pending.observed == pending.expected ?
                'Matched: observed requested color; reports do not prove request causality.' :
                "Different: requested ${pending.expected}, reported ${pending.observed}."
            sendEvent(name:'colorCommandStatus',value:message)
            if (pending.observed != pending.expected) log.warn message
        }
    }
    return true
}

private Boolean publishSensorMeasurement(type,scale,value) {
    diagnosticIssue('unsupported','Multilevel sensor report cannot establish lamp color.')
    return null
}

private Boolean sensorSpecificJson(Map message,Map entry) {
    if (entry.request instanceof Map) {
        if (message.cc == 0x26 && message.cmd == 3 && entry.request.args == [] && entry.response instanceof Map) {
            return publishLightingLevel(entry.response.currentValue)
        }
        if (message.cc == 0x20 && message.cmd == 3 && entry.request.args == [] && entry.response instanceof Map) {
            return publishLightingLevel(entry.response.currentValue)
        }
        if (message.cc == 0x33 && message.cmd == 4 && entry.request.args instanceof List &&
            entry.request.args.size() == 1 && entry.response instanceof Map) {
            return publishLightingColor(entry.request.args[0],entry.response.currentValue)
        }
        return null
    }
    if (message.cc == 0x26 && message.cmd == 3 && entry.property == 'currentValue') return publishLightingLevel(entry.newValue)
    if (message.cc == 0x20 && message.cmd == 3 && entry.property == 'currentValue') return publishLightingLevel(entry.newValue)
    if (message.cc == 0x33 && message.cmd == 4 && entry.property == 'currentColor') return publishLightingColor(entry.propertyKey,entry.newValue)
    return null
}
