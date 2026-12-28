package com.lumendesk.stream.data

enum class KeyHealth { READY, COOLDOWN, INVALID }

data class KeyStatus(
    val index: Int,
    val masked: String,
    val health: KeyHealth,
    val cooldownSecsLeft: Int,
    val latencyMs: Int,
    val lastError: String,
    val isActive: Boolean
)

/**
 * Thread-safe unlimited Google AI Studio API key pool with automatic failover/rotation
 * on rate limits (429 / RESOURCE_EXHAUSTED / quota) and invalid-key detection.
 * Keys are strictly local on-device and always masked before display or logging.
 */
object ApiKeyPool {
    private val lock = Any()
    private val keys = mutableListOf<String>()
    private val cooldownUntil = mutableMapOf<String, Long>()
    private val invalidSet = mutableSetOf<String>()
    private val lastErrorMap = mutableMapOf<String, String>()
    private val latencyMap = mutableMapOf<String, Int>()
    private var activeIndex = 0

    fun syncFromList(list: List<String>) = synchronized(lock) {
        val cleaned = list.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        keys.clear()
        keys.addAll(cleaned)
        cooldownUntil.keys.retainAll(cleaned.toSet())
        invalidSet.retainAll(cleaned.toSet())
        lastErrorMap.keys.retainAll(cleaned.toSet())
        latencyMap.keys.retainAll(cleaned.toSet())
        if (keys.isEmpty()) activeIndex = 0
        else activeIndex = activeIndex.coerceIn(0, keys.lastIndex)
    }

    fun recordLatency(key: String, rttMs: Int) = synchronized(lock) {
        latencyMap[key] = rttMs.coerceAtLeast(1)
    }

    /** Sorts keys so the fastest healthy key is always tried first! */
    fun sortByLatency(): List<String> = synchronized(lock) {
        keys.sortBy { k ->
            when {
                k in invalidSet -> Int.MAX_VALUE
                (cooldownUntil[k] ?: 0L) > System.currentTimeMillis() -> Int.MAX_VALUE / 2
                else -> latencyMap[k] ?: (Int.MAX_VALUE / 4)
            }
        }
        activeIndex = 0
        keys.toList()
    }

    fun snapshotKeys(): List<String> = synchronized(lock) { keys.toList() }

    fun parseBulkKeys(raw: String): List<String> =
        raw.split(Regex("[\\s,;]+"))
            .map { it.trim() }
            .filter { it.length >= 10 }
            .distinct()

    fun mask(key: String): String {
        val k = key.trim()
        if (k.length <= 10) return "••••"
        return "${k.take(6)}…${k.takeLast(4)}"
    }

    fun size(): Int = synchronized(lock) { keys.size }

    fun activeDisplayIndex(): Int = synchronized(lock) {
        if (keys.isEmpty()) 0 else activeIndex + 1
    }

    fun currentHealthyKey(): String? = synchronized(lock) {
        if (keys.isEmpty()) return null
        val now = System.currentTimeMillis()
        // Clear expired cooldowns
        cooldownUntil.entries.removeAll { it.value <= now }
        for (offset in keys.indices) {
            val idx = (activeIndex + offset) % keys.size
            val k = keys[idx]
            if (k !in invalidSet && !cooldownUntil.containsKey(k)) {
                activeIndex = idx
                return k
            }
        }
        // Fallback: pick soonest-expiring cooldown key (excluding invalid keys)
        val nonInvalid = keys.indices.filter { keys[it] !in invalidSet }
        if (nonInvalid.isEmpty()) return null
        val bestIdx = nonInvalid.minByOrNull { cooldownUntil[keys[it]] ?: 0L } ?: return null
        activeIndex = bestIdx
        return keys[bestIdx]
    }

    fun rotateNext(): String? = synchronized(lock) {
        if (keys.isEmpty()) return null
        val now = System.currentTimeMillis()
        cooldownUntil.entries.removeAll { it.value <= now }
        for (offset in 1..keys.size) {
            val idx = (activeIndex + offset) % keys.size
            val k = keys[idx]
            if (k !in invalidSet && !cooldownUntil.containsKey(k)) {
                activeIndex = idx
                return k
            }
        }
        activeIndex = (activeIndex + 1) % keys.size
        return keys[activeIndex]
    }

    fun markFailure(key: String, reason: String, httpCode: Int = 0, wsCode: Int = 0): Boolean = synchronized(lock) {
        val lower = reason.lowercase()
        val isAuthError = httpCode == 401 || lower.contains("api_key_invalid") || lower.contains("api key not valid") || (httpCode == 400 && lower.contains("key"))
        val isQuotaOrRate = httpCode == 429 || httpCode == 503 || wsCode == 1008 || wsCode == 1011 ||
            lower.contains("quota") || lower.contains("rate") || lower.contains("resource_exhausted") || lower.contains("overloaded") || lower.contains("limit")

        lastErrorMap[key] = reason.take(64)
        if (isAuthError) {
            invalidSet.add(key)
            return true
        }
        if (isQuotaOrRate) {
            cooldownUntil[key] = System.currentTimeMillis() + 65_000L
            return true
        }
        return false
    }

    fun markSuccess(key: String) = synchronized(lock) {
        cooldownUntil.remove(key)
        invalidSet.remove(key)
        lastErrorMap.remove(key)
    }

    fun resetHealth() = synchronized(lock) {
        cooldownUntil.clear()
        invalidSet.clear()
        lastErrorMap.clear()
        activeIndex = 0
    }

    fun statuses(): List<KeyStatus> = synchronized(lock) {
        val now = System.currentTimeMillis()
        keys.mapIndexed { idx, k ->
            val cd = cooldownUntil[k] ?: 0L
            val secs = ((cd - now) / 1000L).toInt().coerceAtLeast(0)
            val health = when {
                k in invalidSet -> KeyHealth.INVALID
                secs > 0 -> KeyHealth.COOLDOWN
                else -> KeyHealth.READY
            }
            KeyStatus(
                index = idx + 1,
                masked = mask(k),
                health = health,
                cooldownSecsLeft = secs,
                latencyMs = latencyMap[k] ?: 0,
                lastError = lastErrorMap[k].orEmpty(),
                isActive = idx == activeIndex
            )
        }
    }
}
