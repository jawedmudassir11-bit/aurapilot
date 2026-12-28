package com.lumendesk.stream.gaming

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class ReflexWatcherRule(
    val id: String,
    val regionName: String,
    val operator: String, // "lt" | "gt" | "contains"
    val threshold: String,
    val actionNote: String,
    val cooldownMs: Long = 3500L,
    var lastFiredAt: Long = 0L
)

/**
 * Local <15ms Reflex Watchers — pure zero-API rule evaluator over HUD telemetry
 * (e.g., "if hp < 30 -> Alert / heal slot", "if text contains 'Play Again' -> notify").
 * Strictly fair-play (no memory hacks or competitive PvP auto-aim).
 */
object ReflexWatcherEngine {
    private val lock = Any()
    private val rules = mutableListOf<ReflexWatcherRule>()

    fun addRule(id: String, regionName: String, operator: String, threshold: String, actionNote: String): JSONObject = synchronized(lock) {
        val cleanId = id.trim().ifEmpty { "rule_${rules.size + 1}" }
        rules.removeAll { it.id == cleanId }
        rules.add(ReflexWatcherRule(cleanId, regionName.trim().lowercase(Locale.US), operator.trim().lowercase(Locale.US), threshold.trim(), actionNote.trim()))
        JSONObject().put("ok", true).put("id", cleanId).put("totalRules", rules.size)
    }

    /** Evaluates rules against a telemetry map (e.g. {"hp": "24%", "status": "Play Again"}). */
    fun evaluate(telemetry: Map<String, String>, nowMs: Long = System.currentTimeMillis()): List<ReflexWatcherRule> = synchronized(lock) {
        val fired = mutableListOf<ReflexWatcherRule>()
        for (rule in rules) {
            if (nowMs - rule.lastFiredAt < rule.cooldownMs) continue
            val actual = telemetry[rule.regionName] ?: continue
            val hit = when (rule.operator) {
                "lt" -> {
                    val a = actual.replace("%", "").trim().toFloatOrNull()
                    val t = rule.threshold.replace("%", "").trim().toFloatOrNull()
                    a != null && t != null && a < t
                }
                "gt" -> {
                    val a = actual.replace("%", "").trim().toFloatOrNull()
                    val t = rule.threshold.replace("%", "").trim().toFloatOrNull()
                    a != null && t != null && a > t
                }
                "contains" -> actual.lowercase(Locale.US).contains(rule.threshold.lowercase(Locale.US))
                else -> false
            }
            if (hit) {
                rule.lastFiredAt = nowMs
                fired.add(rule)
            }
        }
        fired
    }

    fun listJson(): JSONObject = synchronized(lock) {
        val arr = JSONArray()
        rules.forEach {
            arr.put(JSONObject().put("id", it.id).put("region", it.regionName).put("op", it.operator).put("threshold", it.threshold).put("action", it.actionNote))
        }
        JSONObject().put("ok", true).put("count", arr.length()).put("rules", arr)
    }

    fun clear() = synchronized(lock) { rules.clear() }
}
