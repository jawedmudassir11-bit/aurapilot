package com.lumendesk.stream

import com.lumendesk.stream.data.ApiKeyPool
import com.lumendesk.stream.data.KeyHealth
import com.lumendesk.stream.audio.AdaptiveEchoGate
import com.lumendesk.stream.audio.EchoGuard
import com.lumendesk.stream.automation.DemoAndQaEngine
import com.lumendesk.stream.driving.CarBluetoothMatcher
import com.lumendesk.stream.gaming.GameProfiles
import com.lumendesk.stream.gaming.ShizukuHelper
import com.lumendesk.stream.privacy.SecureAccessibilityToggle
import com.lumendesk.stream.gaming.Match3Solver
import com.lumendesk.stream.gaming.ReflexWatcherEngine
import com.lumendesk.stream.gaming.UniversalGameEngine
import com.lumendesk.stream.packs.ToolPacksEngine
import com.lumendesk.stream.security.CostAndScopeEngine
import com.lumendesk.stream.security.PermissionScope
import com.lumendesk.stream.security.SafetyGateAndTimeline
import com.lumendesk.stream.voice.WakeWordMatcher
import com.lumendesk.stream.privacy.PrivacyShield
import com.lumendesk.stream.update.AppUpdater
import com.lumendesk.stream.voice.OfflineReflexEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CoreTests {
    @Before
    fun resetPool() {
        ApiKeyPool.syncFromList(emptyList())
        ApiKeyPool.resetHealth()
    }

    @Test
    fun bulkKeyParserDeduplicatesAndFiltersShortTokens() {
        val parsed = ApiKeyPool.parseBulkKeys("AIzaKeyOne123456\nshort, AIzaKeyOne123456; AIzaKeyTwo987654  ")
        assertEquals(listOf("AIzaKeyOne123456", "AIzaKeyTwo987654"), parsed)
    }

    @Test
    fun apiKeyPoolRotatesAroundRateLimitedKeyAndSortsByLatency() {
        ApiKeyPool.syncFromList(listOf("AIzaSlowKey00001", "AIzaFastKey00002", "AIzaMidKey000003"))
        ApiKeyPool.recordLatency("AIzaSlowKey00001", 450)
        ApiKeyPool.recordLatency("AIzaFastKey00002", 80)
        ApiKeyPool.recordLatency("AIzaMidKey000003", 190)
        val sorted = ApiKeyPool.sortByLatency()
        assertEquals("AIzaFastKey00002", sorted.first())
        val rotated = ApiKeyPool.markFailure("AIzaFastKey00002", "429 RESOURCE_EXHAUSTED", httpCode = 429)
        assertTrue(rotated)
        assertEquals("AIzaMidKey000003", ApiKeyPool.currentHealthyKey())
        assertEquals(KeyHealth.COOLDOWN, ApiKeyPool.statuses().first().health)
    }

    @Test
    fun apiKeyPoolSkipsInvalidKeysAndMasksSafely() {
        ApiKeyPool.syncFromList(listOf("AIzaBadKey1234567", "AIzaGoodKey987654"))
        ApiKeyPool.markFailure("AIzaBadKey1234567", "API_KEY_INVALID", httpCode = 401)
        assertEquals("AIzaGoodKey987654", ApiKeyPool.currentHealthyKey())
        assertEquals("AIzaGo…7654", ApiKeyPool.mask("AIzaGoodKey987654"))
        ApiKeyPool.markFailure("AIzaGoodKey987654", "API_KEY_INVALID", httpCode = 401)
        assertNull(ApiKeyPool.currentHealthyKey())
        ApiKeyPool.resetHealth()
        assertNotNull(ApiKeyPool.currentHealthyKey())
    }

    @Test
    fun privacyShieldBlocksSensitiveAppsOnly() {
        assertTrue(PrivacyShield.isSensitivePackage("com.google.android.apps.nbu.paisa.user"))
        assertTrue(PrivacyShield.isSensitivePackage("com.phonepe.app"))
        assertTrue(PrivacyShield.isBankingOrPaymentPackage("com.sbi.lotusintouch"))
        assertTrue(PrivacyShield.isBankingOrPaymentPackage("com.hdfc.mbanking"))
        assertTrue(PrivacyShield.isBankingOrPaymentPackage("com.dreamplug.androidapp"))
        assertTrue(PrivacyShield.isBankingAppName("Google Pay"))
        assertTrue(PrivacyShield.isBankingAppName("YONO SBI"))
        assertFalse(PrivacyShield.isBankingAppName("Minecraft"))
        assertTrue(PrivacyShield.containsOtpOrBankSecret("Your OTP is 482910"))
        assertFalse(PrivacyShield.containsOtpOrBankSecret("Hey are you home?"))
        assertTrue(PrivacyShield.matchesRegionalBankLabel("Gramin Cooperative Bank"))
        assertFalse(PrivacyShield.matchesRegionalBankLabel("Minecraft"))
        assertTrue(PrivacyShield.isSensitivePackage("com.x8bit.bitwarden"))
        assertTrue(PrivacyShield.isSensitivePackage("com.custom.vault", listOf("custom.vault")))
        assertFalse(PrivacyShield.isSensitivePackage("com.mojang.minecraftpe"))
        assertFalse(PrivacyShield.isSensitivePackage("com.roblox.client"))
    }

    @Test
    fun secureAccessibilityTogglePreservesOtherServicesAndShizukuEscapesSafely() {
        val other = "com.other.reader/com.other.Svc"
        val lumen = "com.lumendesk.stream/com.lumendesk.stream.accessibility.LumenAccessibilityService"
        val both = "$other:$lumen"
        assertEquals(other, SecureAccessibilityToggle.removeServiceEntry(both, lumen))
        assertEquals(both, SecureAccessibilityToggle.addServiceEntry(other, lumen))
        assertEquals(both, SecureAccessibilityToggle.addServiceEntry(both, lumen))
        assertEquals("input tap 0 250", ShizukuHelper.buildTapCommand(-5, 250))
        assertEquals("input text 'hello%sworld'\\''s'", ShizukuHelper.buildTextCommand("hello world's"))
    }

    @Test
    fun offlineReflexEngineParsesVoiceCommands() {
        val f = OfflineReflexEngine.parse("Hey Lumen, flashlight on")
        assertEquals("flashlight", f?.action)
        assertEquals(1, f?.argInt)

        val v = OfflineReflexEngine.parse("Lumen volume 75")
        assertEquals("volume", v?.action)
        assertEquals(75, v?.argInt)

        val b = OfflineReflexEngine.parse("brightness max")
        assertEquals("brightness", b?.action)
        assertEquals(100, b?.argInt)

        val app = OfflineReflexEngine.parse("open Camera")
        assertEquals("open_app", app?.action)
        assertEquals("camera", app?.argStr)

        assertNull(OfflineReflexEngine.parse("explain quantum entanglement"))
    }

    @Test
    fun gameProfilesDetectAllFiveRequestedGames() {
        assertEquals("minecraft", GameProfiles.detectForPackage("com.mojang.minecraftpe")?.id)
        assertEquals("roblox", GameProfiles.detectForPackage("com.roblox.client")?.id)
        assertEquals("geometry_dash", GameProfiles.detectForPackage("com.robtopx.geometryjump")?.id)
        assertEquals("candy_crush", GameProfiles.detectForPackage("com.king.candycrushsaga")?.id)
        assertEquals("cod_mobile", GameProfiles.detectForPackage("com.activision.callofduty.shooter")?.id)
    }

    @Test
    fun updaterComparesVersionCodesCorrectly() {
        assertTrue(AppUpdater.isNewer(remoteCode = 550, localCode = 540))
        assertFalse(AppUpdater.isNewer(remoteCode = 550, localCode = 550))
        assertFalse(AppUpdater.isNewer(remoteCode = 540, localCode = 550))
        assertTrue(AppUpdater.isValidApkHeader(byteArrayOf(0x50, 0x4B, 0x03, 0x04), 5_000_000L))
        assertFalse(AppUpdater.isValidApkHeader(byteArrayOf(0x3C, 0x21, 0x44, 0x4F), 5_000_000L))
        assertFalse(AppUpdater.isValidApkHeader(byteArrayOf(0x50, 0x4B, 0x03, 0x04), 10_000L))
    }

    @Test
    fun adaptiveEchoGateBlocksSteadyEchoAndAllowsUserBargeIn() {
        val gate = AdaptiveEchoGate()
        // Quiet room -> mic always open
        val quiet = gate.evaluateMic(micRms = 0.05f, nowMs = 1_000L, echoGuardEnabled = true)
        assertTrue(quiet.sendMic)
        assertFalse(quiet.triggerBargeIn)

        // AI speaks loudly over speakers (RMS 0.25 for 1000ms)
        gate.onSpeakerOutput(rms = 0.25f, nowMs = 2_000L, durationMs = 1_000L)

        // Steady speaker echo (0.14 < max(0.25 * 0.52 * 1.65, 0.16) = 0.2145) -> blocked!
        val echo = gate.evaluateMic(micRms = 0.14f, nowMs = 2_200L, echoGuardEnabled = true)
        assertFalse(echo.sendMic)
        assertFalse(echo.triggerBargeIn)

        // Single brief loud spike (cough/tap) -> does NOT trigger barge-in yet
        val spike = gate.evaluateMic(micRms = 0.45f, nowMs = 2_300L, echoGuardEnabled = true)
        assertFalse(spike.sendMic)
        assertFalse(spike.triggerBargeIn)

        // 2nd consecutive loud frame (real user speaking over AI) -> instant barge-in + floor open!
        val barge = gate.evaluateMic(micRms = 0.45f, nowMs = 2_380L, echoGuardEnabled = true)
        assertTrue(barge.sendMic)
        assertTrue(barge.triggerBargeIn)

        // Trailing AI packet arrives, but user floor hold keeps mic open smoothly
        gate.onSpeakerOutput(rms = 0.25f, nowMs = 2_420L, durationMs = 400L)
        val duringFloor = gate.evaluateMic(micRms = 0.08f, nowMs = 2_800L, echoGuardEnabled = true)
        assertTrue(duringFloor.sendMic)
        assertFalse(duringFloor.triggerBargeIn)

        // Manual 1-tap interrupt immediately grants user floor too
        gate.reset()
        gate.onSpeakerOutput(rms = 0.30f, nowMs = 5_000L, durationMs = 800L)
        gate.forceInterruptAndGrantFloor(5_100L)
        val afterTap = gate.evaluateMic(micRms = 0.04f, nowMs = 5_400L, echoGuardEnabled = true)
        assertTrue(afterTap.sendMic)

        // Manual override ("Interrupt Live responses" OFF) blocks voice barge-in even on loud sound
        gate.reset()
        gate.onSpeakerOutput(rms = 0.25f, nowMs = 7_000L, durationMs = 1_000L)
        assertFalse(gate.evaluateMic(0.60f, 7_100L, echoGuardEnabled = true, allowVoiceInterrupt = false).triggerBargeIn)
        assertFalse(gate.evaluateMic(0.60f, 7_200L, echoGuardEnabled = true, allowVoiceInterrupt = false).sendMic)

        // Hardware AEC (VOICE_COMMUNICATION chip) allows softer natural voice barge-in (0.13 >= 0.12375)
        gate.reset()
        gate.onSpeakerOutput(rms = 0.25f, nowMs = 9_000L, durationMs = 1_000L)
        assertFalse(gate.evaluateMic(0.13f, 9_100L, echoGuardEnabled = true, allowVoiceInterrupt = true, hardwareAecActive = false).triggerBargeIn)
        gate.reset()
        gate.onSpeakerOutput(rms = 0.25f, nowMs = 9_000L, durationMs = 1_000L)
        assertFalse(gate.evaluateMic(0.13f, 9_100L, echoGuardEnabled = true, allowVoiceInterrupt = true, hardwareAecActive = true).triggerBargeIn)
        val hwBarge = gate.evaluateMic(0.13f, 9_180L, echoGuardEnabled = true, allowVoiceInterrupt = true, hardwareAecActive = true)
        assertTrue(hwBarge.sendMic)
        assertTrue(hwBarge.triggerBargeIn)
    }

    @Test
    fun echoGuardSuppressesSpeakerLoopbackAndHangover() {
        // AI audio scheduled to end at t=10_000ms -> suppress until 10_550ms
        assertTrue(EchoGuard.shouldSuppressMic(echoGuardEnabled = true, nowMs = 9_500L, playEndTimeMs = 10_000L))
        assertTrue(EchoGuard.shouldSuppressMic(echoGuardEnabled = true, nowMs = 10_400L, playEndTimeMs = 10_000L))
        assertFalse(EchoGuard.shouldSuppressMic(echoGuardEnabled = true, nowMs = 10_700L, playEndTimeMs = 10_000L))
        // Disabled for headphone full-duplex barge-in mode
        assertFalse(EchoGuard.shouldSuppressMic(echoGuardEnabled = false, nowMs = 9_500L, playEndTimeMs = 10_000L))
    }

    @Test
    fun wakeWordMatcherCatchesPhoneticVariants() {
        assertTrue(WakeWordMatcher.matches("Hey Lumen"))
        assertTrue(WakeWordMatcher.matches("hay luman open camera"))
        assertTrue(WakeWordMatcher.matches("lumen"))
        assertTrue(WakeWordMatcher.matches("hey loomen"))
        assertTrue(WakeWordMatcher.matches("hey lemon"))
        assertFalse(WakeWordMatcher.matches("what is the weather today"))
        // Strict 2-word mode cuts false single-word triggers in noisy cars!
        assertTrue(WakeWordMatcher.matches("Hey Lumen driving mode", strictTwoWord = true))
        assertTrue(WakeWordMatcher.matches("ok lumen answer call", strictTwoWord = true))
        assertFalse(WakeWordMatcher.matches("lumen is bright", strictTwoWord = true))
    }

    @Test
    fun drivingModeReflexesWorkOffline() {
        assertEquals("driving_on", OfflineReflexEngine.parse("Hey Lumen, driving mode")?.action)
        assertEquals("driving_off", OfflineReflexEngine.parse("stop driving")?.action)
        assertEquals("answer_call", OfflineReflexEngine.parse("Hey Lumen pick up the call")?.action)
        assertEquals("answer_call", OfflineReflexEngine.parse("call uthao")?.action)
        assertEquals("end_call", OfflineReflexEngine.parse("hang up")?.action)
        assertEquals("end_call", OfflineReflexEngine.parse("call kato")?.action)
        assertEquals(1, OfflineReflexEngine.parse("speaker on")?.argInt)
        assertEquals(0, OfflineReflexEngine.parse("speaker off")?.argInt)
        val nav = OfflineReflexEngine.parse("Hey Lumen navigate to Mumbai Airport")
        assertEquals("navigate", nav?.action)
        assertEquals("mumbai airport", nav?.argStr)
        assertEquals("read_messages", OfflineReflexEngine.parse("read messages")?.action)
        assertEquals("sos_location", OfflineReflexEngine.parse("SOS emergency")?.action)
        assertEquals("drive_summary", OfflineReflexEngine.parse("drive summary")?.action)
    }

    @Test
    fun carBluetoothMatcherDetectsCarsAndCustomNames() {
        assertTrue(CarBluetoothMatcher.matches("Honda Audio"))
        assertTrue(CarBluetoothMatcher.matches("MyCar BT-Audio"))
        assertTrue(CarBluetoothMatcher.matches("Nexon EV", "nexon,xuv"))
        assertFalse(CarBluetoothMatcher.matches("Living Room Speaker"))
    }

    @Test
    fun costRouterScopesAndSafetyGateWork() {
        CostAndScopeEngine.reset()
        assertFalse(CostAndScopeEngine.isToolAllowed(PermissionScope.READ_ONLY, "tap"))
        assertTrue(CostAndScopeEngine.isToolAllowed(PermissionScope.READ_ONLY, "ocr_scan"))
        assertFalse(CostAndScopeEngine.isToolAllowed(PermissionScope.NO_MESSAGING, "reply_notification"))
        assertEquals("local/offline-reflex", CostAndScopeEngine.routeModel("complex", preferOffline = true))
        assertEquals("gemini-4-hydrogen", CostAndScopeEngine.routeModel("simple"))
        CostAndScopeEngine.recordUsage("gemini-4-carbon", 4000, 800)
        assertEquals(1, CostAndScopeEngine.costReportJson().optInt("calls"))

        assertNotNull(SafetyGateAndTimeline.checkRisk("tap", "confirm UPI pay 500"))
        assertNull(SafetyGateAndTimeline.checkRisk("tap", "open minecraft"))
        SafetyGateAndTimeline.clear()
        SafetyGateAndTimeline.recordStep("tap", "Clicked Play", 4.2f)
        assertEquals(1, SafetyGateAndTimeline.timelineJson().optInt("count"))
    }

    @Test
    fun reflexWatchersAndDemoRecorderWork() {
        ReflexWatcherEngine.clear()
        ReflexWatcherEngine.addRule("hp_low", "hp", "lt", "30", "Drink potion")
        val fired = ReflexWatcherEngine.evaluate(mapOf("hp" to "22%"), nowMs = 10_000L)
        assertEquals(1, fired.size)
        assertEquals("hp_low", fired.first().id)
        // Cooldown prevents double-fire immediately
        assertEquals(0, ReflexWatcherEngine.evaluate(mapOf("hp" to "20%"), nowMs = 10_500L).size)

        DemoAndQaEngine.startRecording()
        DemoAndQaEngine.recordAnchorStep("click_node", "Save", 0.9f, 0.1f)
        val exported = DemoAndQaEngine.stopAndExport("SaveFlow")
        assertEquals(1, exported.optInt("count"))
        val qa = DemoAndQaEngine.buildQaReport("Smoke", listOf(Triple("Open", true, "OK"), Triple("Save", false, "Missing")))
        assertEquals(1, qa.optInt("passed"))
        assertEquals(1, qa.optInt("failed"))
    }

    @Test
    fun hindiHinglishReflexesWorkOffline() {
        assertEquals("flashlight", OfflineReflexEngine.parse("Hey Lumen, flashlight chalu karo")?.action)
        assertEquals(1, OfflineReflexEngine.parse("Hey Lumen, flashlight chalu karo")?.argInt)
        assertEquals(80, OfflineReflexEngine.parse("Lumen volume 80 kar do")?.argInt)
        assertEquals(-20, OfflineReflexEngine.parse("brightness kam karo")?.deltaInt)
        assertEquals("home", OfflineReflexEngine.parse("ghar jao")?.argStr)
        assertEquals("camera", OfflineReflexEngine.parse("camera kholo")?.argStr)
    }

    @Test
    fun match3SolverFindsFiveMatchOverThreeMatch() {
        // Row 2 has four reds separated by one gap; row 1 col 2 has red -> swapping (1,2) with (2,2) makes 5-in-a-row!
        val g = arrayOf(
            intArrayOf(1, 2, 3, 4, 5),
            intArrayOf(2, 3, 0, 4, 1),
            intArrayOf(0, 0, 4, 0, 0),
            intArrayOf(3, 4, 5, 1, 2),
            intArrayOf(4, 5, 1, 2, 3)
        )
        val moves = Match3Solver.solveGrid(g)
        assertTrue(moves.isNotEmpty())
        assertTrue(moves.first().score >= 1000)
        assertTrue(moves.first().reason.contains("5-match"))
    }

    @Test
    fun universalGameEngineDetectsGenresAndValidatesPacks() {
        assertEquals("sandbox_survival", UniversalGameEngine.autoDetectGenre("com.terraria.game")?.id)
        assertEquals("match3_puzzle", UniversalGameEngine.autoDetectGenre("com.king.candycrushsaga")?.id)
        assertEquals("obby_platformer", UniversalGameEngine.autoDetectGenre("com.roblox.client")?.id)
        assertNotNull(UniversalGameEngine.validatePack("""{"schema":"lumendesk.playbook.v1","gameId":"test"}"""))
        assertNull(UniversalGameEngine.validatePack("""{"schema":"wrong","gameId":"test"}"""))
    }

    @Test
    fun toolPacksCatalogHas100ToolsAndBankLock() {
        assertEquals(10, ToolPacksEngine.CATALOG.size)
        assertEquals(100, ToolPacksEngine.TOOL_COUNT)
        assertEquals("gaming", ToolPacksEngine.packForTool("craft_recipe_lookup"))
        assertEquals("productivity", ToolPacksEngine.packForTool("create_note"))
        assertEquals("driving", ToolPacksEngine.packForTool("save_parking_spot"))
        assertNull(ToolPacksEngine.packForTool("does_not_exist"))
    }
}
