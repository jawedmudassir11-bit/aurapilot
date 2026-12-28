package com.lumendesk.stream

import com.lumendesk.stream.data.ApiKeyPool
import com.lumendesk.stream.data.KeyHealth
import com.lumendesk.stream.gaming.GameProfiles
import com.lumendesk.stream.gaming.Match3Solver
import com.lumendesk.stream.gaming.UniversalGameEngine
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
        assertTrue(PrivacyShield.isSensitivePackage("com.x8bit.bitwarden"))
        assertTrue(PrivacyShield.isSensitivePackage("com.custom.vault", listOf("custom.vault")))
        assertFalse(PrivacyShield.isSensitivePackage("com.mojang.minecraftpe"))
        assertFalse(PrivacyShield.isSensitivePackage("com.roblox.client"))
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
        assertTrue(AppUpdater.isNewer(remoteCode = 450, localCode = 440))
        assertFalse(AppUpdater.isNewer(remoteCode = 450, localCode = 450))
        assertFalse(AppUpdater.isNewer(remoteCode = 430, localCode = 450))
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
}
