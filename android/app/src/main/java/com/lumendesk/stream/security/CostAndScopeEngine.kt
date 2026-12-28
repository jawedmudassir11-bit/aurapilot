package com.lumendesk.stream.security

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class PermissionScope(val id: String, val label: String) {
    FULL("full", "Full Control"),
    NO_MESSAGING("no_messaging", "No Messages/Calls"),
    READ_ONLY("read_only", "Read-Only Coach"),
    GAMING_ONLY("gaming_only", "Games & Vision Only")
}

/**
 * Pure-JVM Cost-Aware Multi-Model Router + Per-AI Permission Scopes + Audit Log.
 * Picks fast/cheap local/lite routing for trivial taps and reserves frontier reasoning
 * (gemini-4-carbon) for hard steps while enforcing fine-grained client permissions!
 */
object CostAndScopeEngine {
    private val lock = Any()
    private var totalCalls = 0
    private var estInputTokens = 0L
    private var estOutputTokens = 0L
    private var estUsdMicros = 0L // 1 USD = 1_000_000 micros
    private val auditLog = ArrayDeque<JSONObject>()

    private val READ_ONLY_ALLOWED = setOf(
        "get_screen_state", "ocr_scan", "get_motion_strip", "read_hud_telemetry",
        "solve_match3_board", "device_status", "get_notifications", "list_macros",
        "get_app_memory", "search_encrypted_memory", "translate_screen", "get_timeline",
        "get_cost_report", "get_audit_log", "stop_stream"
    )

    private val MESSAGING_TOOLS = setOf("reply_notification", "dial_number")

    fun isToolAllowed(scope: PermissionScope, toolName: String): Boolean {
        val t = toolName.lowercase(Locale.US)
        return when (scope) {
            PermissionScope.FULL -> true
            PermissionScope.READ_ONLY -> t in READ_ONLY_ALLOWED
            PermissionScope.NO_MESSAGING -> t !in MESSAGING_TOOLS
            PermissionScope.GAMING_ONLY -> t !in MESSAGING_TOOLS && t != "open_url" && t != "forget_app_memory"
        }
    }

    /** Routes trivial actions to fast/local tiers and complex planning to frontier reasoning. */
    fun routeModel(taskComplexity: String, preferredFrontier: String = "gemini-4-carbon", preferOffline: Boolean = false): String {
        if (preferOffline) return "local/offline-reflex"
        return when (taskComplexity.lowercase(Locale.US)) {
            "trivial", "reflex", "tap" -> "local/reflex-or-ocr"
            "simple", "ui" -> "gemini-4-hydrogen"
            "balanced" -> "gemini-helium"
            else -> preferredFrontier.ifBlank { "gemini-4-carbon" }
        }
    }

    fun recordUsage(model: String, inChars: Int, outChars: Int) = synchronized(lock) {
        totalCalls += 1
        val inTok = (inChars / 4).coerceAtLeast(1)
        val outTok = (outChars / 4).coerceAtLeast(1)
        estInputTokens += inTok
        estOutputTokens += outTok
        // Rough relative planning estimates per 1M tokens (micros per token)
        val (inRate, outRate) = when {
            model.startsWith("local/") -> 0.0 to 0.0
            model.contains("hydrogen") -> 0.10 to 0.40
            model.contains("helium") -> 0.30 to 1.20
            model.contains("carbon") -> 1.25 to 5.00
            else -> 0.50 to 2.00
        }
        estUsdMicros += ((inTok * inRate) + (outTok * outRate)).toLong()
    }

    fun logAudit(tool: String, allowed: Boolean, note: String) = synchronized(lock) {
        auditLog.addFirst(
            JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("tool", tool)
                .put("allowed", allowed)
                .put("note", note.take(100))
        )
        while (auditLog.size > 80) auditLog.removeLast()
    }

    fun costReportJson(): JSONObject = synchronized(lock) {
        JSONObject()
            .put("ok", true)
            .put("calls", totalCalls)
            .put("estInputTokens", estInputTokens)
            .put("estOutputTokens", estOutputTokens)
            .put("estUsd", "%.5f".format(Locale.US, estUsdMicros / 1_000_000.0))
            .put("note", "Estimated relative API budget tracker (billing console is authoritative).")
    }

    fun auditLogJson(limit: Int = 25): JSONObject = synchronized(lock) {
        val arr = JSONArray()
        auditLog.take(limit.coerceIn(1, 80)).forEach { arr.put(it) }
        JSONObject().put("ok", true).put("count", arr.length()).put("entries", arr)
    }

    fun reset() = synchronized(lock) {
        totalCalls = 0; estInputTokens = 0; estOutputTokens = 0; estUsdMicros = 0; auditLog.clear()
    }
}
