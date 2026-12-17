def fixture = new GroovyShell().evaluate(new File('tests/drivers/common/zwave_device_fixture.groovy'))
['aeotec/oa_aeotec_bulb.groovy':'0371-0003-0002','abus/oa_abus_bulb.groovy':'0403-0003-0001'].each { path,msr ->
    def ids = [MSR:msr]
    def h = fixture(path,[
        '''package hubitat.zwave.commands.switchmultilevelv2
           class SwitchMultilevelReport extends hubitat.zwave.Command { Short value }''',
        '''package hubitat.zwave.commands.basicv1
           class BasicReport extends hubitat.zwave.Command { Short value }''',
        '''package hubitat.zwave.commands.switchcolorv1
           class SwitchColorReport extends hubitat.zwave.Command { short colorComponentId, value }'''
    ],ids)
    def driver = h.driver
    boolean aeotec = path.startsWith('aeotec')
    boolean abus = path.startsWith('abus')
    assert h.preferences.find { it.name == 'fadeOnSeconds' }.defaultValue == 1
    assert h.preferences.find { it.name == 'fadeOffSeconds' }.defaultValue == 10
    h.settings.putAll([fadeOnSeconds:0, fadeOffSeconds:0])
    assert h.capabilities.contains('LightEffects') == aeotec
    assert h.capabilities.contains('ColorTemperature') == abus
    assert h.attributes.any { it[0] == 'effectStatus' } == aeotec
    assert !h.events.any { it.name in ['effectName', 'lightEffects'] }
    h.zwave.switchMultilevelV2 = [
        switchMultilevelGet:{ -> h.frame('levelGet',[:]) },
        switchMultilevelSet:{ Map args -> h.frame('levelSet',args) }]
    h.zwave.switchColorV1 = [
        switchColorGet:{ Map args -> h.frame('colorGet',args) },
        switchColorSet:{ Map args -> h.frame('colorSet',args) }]
    def reportColor = { component,value ->
        driver.zwaveEvent(h.report('switchcolorv1.SwitchColorReport',[colorComponentId:component,value:value]))
    }
    assert h.calls.isEmpty() && h.events.isEmpty()
    assert h.jobs.lightingStartupRefresh in 420..479
    assert h.preferences.find { it.name == 'startupRefreshEnabled' }.defaultValue == true
    h.jobs.clear()
    driver.lightingStartupRefresh()
    assert h.hubCommands.size() == 1 && h.hubCommands[0].commands.size() == 6
    assert h.calls*.name.toSet() == ['levelGet','colorGet'] as Set
    driver.diagnosticRefreshTimeout()
    h.calls.clear(); h.hubCommands.clear(); h.events.clear()
    h.settings.startupRefreshEnabled = false
    driver.initialize()
    assert !h.jobs.containsKey('lightingStartupRefresh') && h.hubCommands.isEmpty()
    h.settings.remove('startupRefreshEnabled')
    h.events.clear()
    assert driver.refresh().size() == 6
    assert h.calls.count { it.name == 'colorGet' } == 5
    assert !driver.refresh()
    driver.diagnosticRefreshTimeout()
    h.calls.clear()
    assert driver.setLevel(100).size() == 2
    assert h.calls[0].args.value == 99
    assert !h.events.any { it.name == 'switch' }
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:20]))
    assert !h.events.findAll { it.name == 'switchCommandStatus' }.last().value.startsWith('Complete')
    driver.parse('{"cc":32,"cmd":3,"ep":0,"values":[{"commandClass":32,"endpoint":0,"property":"currentValue","newValue":255}]}')
    assert h.events.findAll { it.name == 'level' }.last().value == 20
    assert !h.events.findAll { it.name == 'switchCommandStatus' }.last().value.startsWith('Complete')
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:99]))
    assert h.events.findAll { it.name == 'level' }.last().value == 100
    assert h.events.findAll { it.name == 'switchCommandStatus' }.last().value.startsWith('Complete')
    h.calls.clear()
    assert driver."Color: Set RGB"(255,0,0).size() == 6
    assert h.calls.find { it.name == 'colorSet' }.args.colorComponents == [0:0,1:0,2:255,3:0,4:0]
    assert !driver."Color: Set RGB"(0,255,0)
    reportColor(2,255)
    assert !h.events.any { it.name == 'colorMode' }
    [0,1,3,4].each { reportColor(it,0) }
    assert h.events.findAll { it.name == 'colorMode' }.last().value == 'RGB'
    assert h.events.findAll { it.name == 'color' }.last().value == '#FF0000'
    assert h.events.findAll { it.name == 'colorCommandStatus' }.last().value.startsWith('Matched')
    h.calls.clear()
    assert driver.setColor([hue:100/3,saturation:100]).size() == 6
    assert h.calls.find { it.name == 'colorSet' }.args.colorComponents[3] == 255
    driver.lightingColorTimeout()
    assert h.events.findAll { it.name == 'colorCommandStatus' }.last().value.contains('missing')
    assert driver."Color: Set White"(100,200).size() == 6
    [0:100,1:200,2:0,3:0,4:0].each { key,value -> reportColor(key,value) }
    assert h.events.findAll { it.name == 'colorMode' }.last().value == (abus ? 'CT' : 'White')
    if (abus) {
        assert h.events.findAll { it.name == 'colorTemperature' }.last().value == 4424
        h.calls.clear()
        assert driver.setColorTemperature(2700).size() == 6
        assert h.calls.find { it.name == 'colorSet' }.args.colorComponents == [0:255,1:0,2:0,3:0,4:0]
        [0:255,1:0,2:0,3:0,4:0].each { key,value -> reportColor(key,value) }
        h.calls.clear()
        assert driver.setColorTemperature(6500,60,3).size() == 8
        assert h.calls.find { it.name == 'colorSet' }.args.colorComponents == [0:0,1:255,2:0,3:0,4:0]
        assert h.calls.find { it.name == 'levelSet' }.args == [value:60,dimmingDuration:3]
        [0:0,1:255,2:0,3:0,4:0].each { key,value -> reportColor(key,value) }
        driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:60]))
        assert !driver.setColorTemperature(2699) && !driver.setColorTemperature(6501)
        assert !driver.setColorTemperature(4000,101) && !driver.setColorTemperature(4000,null,1)
    } else {
        assert !h.events.any { it.name == 'colorTemperature' }
        assert !driver.setColorTemperature(4000)
    }
    assert h.attributes.find { it[0] == 'colorMode' }[2].contains('CT') == abus
    if (!abus) h.events << [name:'colorMode', value:'CT']
    h.calls.clear()
    driver.updated()
    assert h.events.findAll { it.name == 'colorMode' }.last().value == (abus ? 'CT' : 'White')
    assert h.calls.isEmpty()
    assert h.events.findAll { it.name == 'color' }.last().value == 'unknown'
    h.calls.clear()
    assert !driver.setColor([hue:Double.NaN,saturation:100])
    assert !driver."Color: Set RGB"(0.5,0,0)
    assert !driver.setLevel(101)
    assert h.calls.isEmpty()
    def redReports = { -> h.events.findAll { it.name == 'colorRed' } }
    int before = redReports().size()
    driver.parse('{"cc":51,"cmd":4,"ep":1,"values":[{"commandClass":51,"endpoint":1,"property":"currentColor","propertyKey":2,"newValue":0}]}')
    driver.parse('{"cc":51,"cmd":4,"ep":0,"values":[{"commandClass":51,"endpoint":0,"property":"targetColor","propertyKey":2,"newValue":0}]}')
    assert redReports().size() == before
    driver.parse('{"cc":51,"cmd":4,"ep":0,"values":[{"request":{"methodName":"get","nodeId":53,"args":[2]},"response":{"currentValue":123}}]}')
    assert redReports().last().value == 123
    driver.parse('{"cc":38,"cmd":3,"ep":0,"values":[{"request":{"methodName":"get","nodeId":53,"args":[]},"response":{"currentValue":40}}]}')
    assert h.events.findAll { it.name == 'level' }.last().value == 40
    if (path.startsWith('abus')) {
        assert h.commands.contains('Diag Parameter: Read All')
        h.calls.clear()
        assert driver."Diag Parameter: Read All"() == ['secure parameterGet']
        assert h.calls*.args == [[parameterNumber:1]]
        h.calls.clear()
        assert !driver."Diag Parameter: Get"(1)
        assert !driver."Diag Parameter: Set"(1,1,25)
        assert h.calls.isEmpty()
        driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:25]))
        assert h.events.findAll { it.name == 'parameter1' }.last().value == 25
        assert h.events.findAll { it.name == 'parameterValues' }.last().value == '{"1":25}'
        assert h.events.findAll { it.name == 'parametersReadStatus' }.last().value.startsWith('Complete')
        assert !h.events.any { it.name in ['temperature','effectName','lightEffects'] }
        assert driver."Diag Parameter: Get"(1) == 'secure parameterGet'
        driver.parse('{"cc":112,"cmd":6,"ep":0,"values":[{"request":{"methodName":"get","nodeId":122,"args":[1]},"response":26}]}')
        assert h.events.findAll { it.name == 'parameter1' }.last().value == 26
        assert h.events.findAll { it.name == 'parametersReadStatus' }.last().value.startsWith('Complete')
        h.calls.clear()
        assert driver."Diag Parameter: Read All"() == ['secure parameterGet']
        driver.parametersReadTimeout()
        assert h.events.findAll { it.name == 'parametersReadStatus' }.last().value.contains('Incomplete: no report for parameters 1')
        assert h.events.findAll { it.name == 'parameter1' }.last().value == 26
        h.calls.clear()
        [2,255].each { number -> assert !driver."Diag Parameter: Get"(number) }
        [[1,1,25],[255,4,2290649224L],[255,4,2281701376L]].each { args ->
            assert !driver."Diag Parameter: Set"(*args)
        }
        driver.installed()
        driver.updated()
        assert h.calls.isEmpty()
        ids.MSR = '0403-0003-0002'
        assert !driver."Diag Parameter: Read All"() && !driver."Diag Parameter: Get"(1)
        assert h.calls.isEmpty()
        ids.MSR = msr
    } else {
        assert driver."Diag Parameter: Read All"().size() == 8
        assert h.calls.every { it.name == 'parameterGet' }
        driver.parametersReadTimeout()
    }
    h.calls.clear()
    assert driver."Diag Association: Read"() == ['secure associationGet']
    assert h.calls.last().args.groupingIdentifier == 1
    h.calls.clear()
    if (path.startsWith('aeotec')) {
        driver.updated()
        def effects = new groovy.json.JsonSlurper().parseText(h.events.findAll { it.name == 'lightEffects' }.last().value)
        assert effects == ['1':'Christmas','2':'Fire','3':'Flash','4':'Police','5':'Random Colors Fast','6':'Random Colors Slow']
        driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:1]))
        assert h.events.findAll { it.name == 'effectName' }.last().value == 'unknown'
        driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:0]))
        assert h.events.findAll { it.name == 'effectName' }.last().value == 'Disabled'
        assert !driver.setEffect(0) && !driver.setNextEffect()
        assert h.calls.isEmpty()
        assert driver.setEffect(1).size() == 9
        assert h.calls.findAll { it.name == 'parameterSet' }*.args == [
            [parameterNumber:4,size:1,scaledConfigurationValue:18],
            [parameterNumber:2,size:1,scaledConfigurationValue:0],
            [parameterNumber:3,size:4,scaledConfigurationValue:400],
            [parameterNumber:1,size:1,scaledConfigurationValue:1]]
        assert !driver.setEffect(2) && !driver."Diag Parameter: Get"(1)
        [1:1,2:0,3:400,4:18].each { number,value ->
            driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:number,scaledConfigurationValue:value]))
        }
        assert h.events.findAll { it.name == 'effectName' }.last().value == 'Christmas'
        assert h.events.findAll { it.name == 'effectStatus' }.last().value.startsWith('Matched')
        h.calls.clear()
        assert driver.setNextEffect().size() == 9
        [1:1,2:1,3:15,4:1].each { number,value ->
            driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:number,scaledConfigurationValue:value]))
        }
        assert h.events.findAll { it.name == 'effectStatus' }.last().value.startsWith('Different')
        h.calls.clear()
        assert driver.setEffect(6).size() == 8
        assert h.calls.findAll { it.name == 'parameterSet' }*.args*.parameterNumber == [2,3,1]
        [1:2,2:0,3:6000,4:34].each { number,value ->
            driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:number,scaledConfigurationValue:value]))
        }
        assert h.events.findAll { it.name == 'effectName' }.last().value == 'Random Colors Slow'
        assert h.events.findAll { it.name == 'effectStatus' }.last().value.contains('did not write color flags')
        h.calls.clear()
        [
            2:[[4,1,2],[2,1,1],[3,4,15],[1,1,1]],
            3:[[4,1,1],[2,1,1],[3,4,150],[1,1,1]],
            4:[[4,1,34],[2,1,1],[3,4,8],[1,1,1]],
            5:[[2,1,0],[3,4,500],[1,1,2]]
        ].each { effect, expected ->
            assert driver.setEffect(effect)
            assert h.calls.findAll { it.name == 'parameterSet' }.collect {
                [it.args.parameterNumber,it.args.size,it.args.scaledConfigurationValue]
            } == expected
            driver.parametersReadTimeout()
            driver.lightingEffectTimeout()
            h.calls.clear()
        }
        assert driver.setEffect(3)
        driver.parametersReadTimeout()
        driver.lightingEffectTimeout()
        assert h.events.findAll { it.name == 'effectStatus' }.last().value.startsWith('Incomplete')
        h.calls.clear()
        assert !driver."Diag Parameter: Set"(3,1,50)
        assert !driver."Diag Parameter: Set"(81,2,5000)
        assert h.calls.isEmpty()
        assert driver."Diag Parameter: Set"(81,2,2700) == ['secure parameterSet','secure parameterGet']
        assert h.calls.first().args == [parameterNumber:81,size:2,scaledConfigurationValue:2700]
        driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:81,scaledConfigurationValue:2700]))
        assert h.events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('confirmed')
        assert driver."Diag Parameter: Set"(4,1,255)
        assert h.calls.findAll { it.name == 'parameterSet' }.last().args.scaledConfigurationValue == -1
        driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:4,scaledConfigurationValue:-1]))
        assert h.events.findAll { it.name == 'parameterWriteStatus' }.last().value.contains('confirmed')
        assert driver."Diag Parameter: Get"(1) == 'secure parameterGet'
        driver.parse('{"cc":112,"cmd":6,"ep":0,"values":[{"request":{"methodName":"get","nodeId":53,"args":[1]},"response":2}]}')
        assert h.events.findAll { it.name == 'parametersReadStatus' }.last().value.startsWith('Complete')
    } else {
        assert !driver.setEffect(1)
        assert !driver."Diag Parameter: Get"(255) && !driver."Diag Parameter: Set"(255,4,0)
        assert h.calls.isEmpty()
    }
    h.calls.clear()
    driver.updated()
    assert h.events.findAll { it.name == 'scene' }.last().value == 'Konzentration'
    assert h.calls.isEmpty()
    h.state.diagnosticRequests = [refresh:[expected:['colorBlue'], received:[]]]
    driver.sendEvent(name:'refreshRequestedAt',value:'2000-01-01T00:00:00.000Z')
    assert !driver."Scene: Select"('Effect')
    assert h.events.findAll { it.name == 'scene' }.last().value == 'Effect'
    assert h.events.findAll { it.name == 'refreshStatus' }.last().value.startsWith('Timed out')
    assert !h.state.diagnosticRequests.refresh
    driver.updated()
    assert h.events.findAll { it.name == 'scene' }.last().value == 'Effect'
    assert h.calls.isEmpty()
    h.state.diagnosticRequests = [refresh:[expected:['colorBlue'], received:[]]]
    driver.sendEvent(name:'refreshRequestedAt',value:'9999-01-01T00:00:00.000Z')
    assert !driver."Scene: Select"('Hell')
    assert h.events.findAll { it.name == 'sceneStatus' }.last().value.contains('Refresh is still pending')
    assert h.state.diagnosticRequests.refresh && h.calls.isEmpty()
    driver.sendEvent(name:'refreshRequestedAt',value:'invalid')
    assert !driver."Scene: Select"('Hell')
    assert h.state.diagnosticRequests.refresh && h.calls.isEmpty()
    driver.diagnosticRefreshTimeout()
    long clock = 1795200000000L
    driver.metaClass.now = { -> clock }
    [
        Nachtlicht:[255,0,1],
        Konzentration:[0,255,100],
        Hell:[255,0,100]
    ].each { scene, preset ->
        h.calls.clear()
        def previousLevel = h.events.findAll { it.name == 'level' }.last().value
        def sceneFrames = driver."Scene: Select"(scene)
        def writes = preset[2] < previousLevel ?
            ['secure levelSet','delay 1000','secure colorSet','delay 1000'] :
            ['secure colorSet','delay 1000','secure levelSet','delay 1000']
        assert sceneFrames == (aeotec ? ['secure parameterSet','delay 1000'] : []) + writes +
            (aeotec ? ['secure parameterGet'] : []) +
            ['secure levelGet'] + (1..5).collect { 'secure colorGet' }
        assert h.calls.find { it.name == 'colorSet' }.args.colorComponents ==
            [0:preset[0],1:preset[1],2:0,3:0,4:0]
        assert h.calls.find { it.name == 'levelSet' }.args.value == (preset[2] == 100 ? 99 : 1)
        assert h.calls.findAll { it.name == 'parameterSet' }*.args*.parameterNumber == (aeotec ? [1] : [])
        assert h.events.findAll { it.name == 'sceneStatus' }.last().value.startsWith('Requested')
        assert !driver."Scene: Select"('Effect') && !driver.setLevel(10) &&
            !driver.setColor([hue:0,saturation:100,level:50])
        clock += 10000
        if (aeotec) driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:0]))
        [0:preset[0],1:preset[1],2:0,3:0,4:0].each { key,value -> reportColor(key,value) }
        driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:preset[2] == 100 ? 99 : 1]))
        assert h.events.findAll { it.name == 'sceneStatus' }.last().value.startsWith('Matched')
    }
    h.calls.clear()
    assert driver."Scene: Select"('Hell')
    clock += 10000
    if (aeotec) driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:2]))
    (aeotec ? [0:255,1:0,2:0,3:0,4:0] : [0:0,1:255,2:0,3:0,4:0]).each { key,value -> reportColor(key,value) }
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:99]))
    assert h.events.findAll { it.name == 'sceneStatus' }.last().value.startsWith('Different')
    assert driver."Scene: Select"('Nachtlicht')
    driver.lightingSceneTimeout()
    assert h.events.findAll { it.name == 'sceneStatus' }.last().value.startsWith('Incomplete')
    driver.lightingColorTimeout()
    driver.diagnosticSwitchTimeout()
    if (aeotec) driver.parameterWriteTimeout()
    def delays = []
    driver.metaClass.now = { -> clock }
    driver.metaClass.delayBetween = { List frames, delay -> delays << delay; frames }
    h.settings.fadeOnSeconds = 10
    h.settings.fadeOffSeconds = 4
    h.calls.clear()
    assert driver.on() == ['secure levelSet','secure levelGet']
    assert h.calls.first().args == [value:255,dimmingDuration:10]
    assert delays.last() == 11000
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:255]))
    h.calls.clear()
    assert driver.off() == ['secure levelSet','secure levelGet']
    assert h.calls.first().args == [value:0,dimmingDuration:4]
    assert delays.last() == 5000
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:0]))
    h.calls.clear()
    assert driver.setLevel(50, 2)
    assert h.calls.first().args.dimmingDuration == 2 && delays.last() == 3000
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:50]))
    h.calls.clear()
    def transitionFrames = driver."Scene: Select"('Konzentration')
    assert transitionFrames.contains('delay 11000')
    assert h.calls.find { it.name == 'levelSet' }.args.dimmingDuration == 10
    assert h.jobs.lightingSceneTimeout == 85 && h.jobs.lightingColorTimeout == 55
    if (aeotec) driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:0]))
    [0:0,1:255,2:0,3:0,4:0].each { key,value -> reportColor(key,value) }
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:99]))
    assert h.events.findAll { it.name == 'sceneStatus' }.last().value.startsWith('Requested')
    assert h.events.findAll { it.name == 'colorCommandStatus' }.last().value.startsWith('Requested')
    clock += (aeotec ? 13000 : 12000)
    if (aeotec) driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:0]))
    [0:0,1:255,2:0,3:0,4:0].each { key,value -> reportColor(key,value) }
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:99]))
    assert h.events.findAll { it.name == 'sceneStatus' }.last().value.startsWith('Matched')
    driver.metaClass.delayBetween = { List frames, delay ->
        frames.withIndex().collectMany { frame, index -> index ? ["delay ${delay}".toString(), frame] : [frame] }
    }
    [
        [level:100, switchValue:'on', scene:'Nachtlicht', duration:10, decreasing:true],
        [level:1, switchValue:'on', scene:'Hell', duration:10, decreasing:false],
        [level:'100', switchValue:'on', scene:'Hell', duration:0, decreasing:false],
        [level:100, switchValue:'off', scene:'Nachtlicht', duration:0, decreasing:true],
        [level:null, switchValue:'on', scene:'Hell', duration:127, decreasing:false],
        [level:255, switchValue:'on', scene:'Nachtlicht', duration:1, decreasing:false]
    ].each { test ->
        h.events.removeAll { it.name == 'level' }
        if (test.level != null) driver.sendEvent(name:'level', value:test.level)
        driver.sendEvent(name:'switch', value:test.switchValue)
        h.settings.fadeOnSeconds = test.duration
        h.warnings.clear()
        def frames = driver."Scene: Select"(test.scene)
        def expectedWrites = test.decreasing ?
            ['secure levelSet', "delay ${(test.duration + 1) * 1000}".toString(), 'secure colorSet', 'delay 1000'] :
            ['secure colorSet', 'delay 1000', 'secure levelSet', "delay ${(test.duration + 1) * 1000}".toString()]
        def reads = (aeotec ? ['secure parameterGet'] : []) +
            ['secure levelGet'] + (1..5).collect { 'secure colorGet' }
        def spacedReads = reads.withIndex().collectMany { frame, index -> index ? ['delay 1000', frame] : [frame] }
        assert frames == (aeotec ? ['secure parameterSet', 'delay 1000'] : []) + expectedWrites + spacedReads
        assert (test.level != null && test.level != 255) || h.warnings.any { it.contains('brightness is unknown') }
        driver.lightingSceneTimeout()
        driver.lightingColorTimeout()
        driver.diagnosticSwitchTimeout()
        if (aeotec) driver.parameterWriteTimeout()
        // zwaveEvent() bypasses parse(); a real report would clear the consecutive-timeout count.
        h.state.remove('diagnosticHealth')
    }
    driver.sendEvent(name:'level', value:100)
    h.settings.fadeOnSeconds = 10
    assert driver."Scene: Select"('Nachtlicht')
    clock += (aeotec ? 13000 : 12000) - 1
    if (aeotec) driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:0]))
    [0:255,1:0,2:0,3:0,4:0].each { key,value -> reportColor(key,value) }
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:1]))
    assert h.state.lightingScenePending && h.state.lightingColorPending
    clock++
    if (aeotec) driver.zwaveEvent(h.report('configurationv1.ConfigurationReport',[parameterNumber:1,scaledConfigurationValue:0]))
    [0:255,1:0,2:0,3:0,4:0].each { key,value -> reportColor(key,value) }
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:1]))
    assert h.events.findAll { it.name == 'sceneStatus' }.last().value.startsWith('Matched')
    assert h.events.findAll { it.name == 'colorCommandStatus' }.last().value.startsWith('Matched')
    driver.metaClass.delayBetween = { List frames, delay -> delays << delay; frames }
    h.settings.fadeOnSeconds = 128
    h.calls.clear()
    assert !driver.on() && !driver."Scene: Select"('Hell') &&
        !driver.setColor([hue:0,saturation:100,level:50])
    assert h.calls.isEmpty()
    assert driver.setLevel(50, 0)
    assert h.calls.first().args.dimmingDuration == 0
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:50]))
    h.settings.fadeOffSeconds = 127
    h.calls.clear()
    assert driver.off()
    assert h.calls.first().args.dimmingDuration == 127 && delays.last() == 128000
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:0]))
    h.settings.clear()
    h.calls.clear()
    assert driver.on()
    assert h.calls.first().args.dimmingDuration == 1 && delays.last() == 2000
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:255]))
    h.calls.clear()
    assert driver.off()
    assert h.calls.first().args.dimmingDuration == 10 && delays.last() == 11000
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:0]))
    h.settings.putAll([fadeOnSeconds:0, fadeOffSeconds:0])
    h.calls.clear()
    assert driver.on()
    assert h.calls.first().args.dimmingDuration == 0
    driver.zwaveEvent(h.report('switchmultilevelv2.SwitchMultilevelReport',[value:255]))
    h.calls.clear()
    assert !driver."Scene: Select"('invalid')
    assert h.calls.isEmpty()
    ids.MSR = '0000-0000-0000'
    h.calls.clear()
    assert !driver.on() && !driver."Color: Set White"(0,255) && !driver.setEffect(1) && !driver."Scene: Select"('Hell')
    assert h.calls.isEmpty()
    ids.MSR = msr
    new GroovyShell(new Binding(driver:driver)).evaluate(
        new File('tests/drivers/common/zwave_version_diagnostics_test.groovy'))
    println "${path}: RGBWW, HSV, observed state, read-back, units, identity and read-only parameter tests passed."
}
