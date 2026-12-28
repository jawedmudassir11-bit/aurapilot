package com.lumendesk.stream

import com.lumendesk.stream.data.ApiKeyPool
import com.lumendesk.stream.data.KeyHealth
import com.lumendesk.stream.update.AppUpdater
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
    fun apiKeyPoolRotatesAroundRateLimitedKey() {
        ApiKeyPool.syncFromList(listOf("AIzaFirstKey00001", "AIzaSecondKey0002", "AIzaThirdKey00003"))
        assertEquals("AIzaFirstKey00001", ApiKeyPool.currentHealthyKey())
        val rotated = ApiKeyPool.markFailure("AIzaFirstKey00001", "429 RESOURCE_EXHAUSTED", httpCode = 429)
        assertTrue(rotated)
        assertEquals("AIzaSecondKey0002", ApiKeyPool.currentHealthyKey())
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
    fun updaterComparesVersionCodesCorrectly() {
        assertTrue(AppUpdater.isNewer(remoteCode = 431, localCode = 430))
        assertFalse(AppUpdater.isNewer(remoteCode = 430, localCode = 430))
        assertFalse(AppUpdater.isNewer(remoteCode = 420, localCode = 430))
    }
}
