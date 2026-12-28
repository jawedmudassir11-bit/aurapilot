package com.lumendesk.stream.security

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class TimelineEntry(
    val id: Int,
    val tsMs: Long,
    val tool: String,
    val summary: String,
    val changedPct: Float,
    val beforeJpeg: ByteArray? = null,
    val afterJpeg: ByteArray? = null
)

/**
 * Safety Confirmation Gate (prevents accidental irreversible actions like payments, deletes,
 * uninstalls, or sending messages) + Visual Before/After Replay Timeline (last 20 steps in RAM).
 */
object SafetyGateAndTimeline {
    private val RISKY_KEYWORDS = listOf(
        "pay", "send money", "upi", "transfer", "checkout", "buy now", "purchase",
        "delete", "uninstall", "factory reset", "format", "send email", "post now", "confirm order"
    )

    private val lock = Any()
    private val timeline = ArrayDeque<TimelineEntry>()
    private var nextId = 1

    /** Returns a warning reason if the action needs explicit user confirmation, else null. */
    fun checkRisk(tool: String, argsText: String): String? {
        val lower = "$tool $argsText".lowercase(Locale.US)
        if (tool == "reply_notification" || tool == "dial_number") {
            return "External communication ($tool) requires confirmation."
        }
        val hit = RISKY_KEYWORDS.firstOrNull { lower.contains(it) }
        return hit?.let { "Potentially irreversible action ('$it') — confirm first!" }
    }

    fun recordStep(tool: String, summary: String, changedPct: Float, beforeJpeg: ByteArray? = null, afterJpeg: ByteArray? = null) = synchronized(lock) {
        timeline.addFirst(TimelineEntry(nextId++, System.currentTimeMillis(), tool, summary.take(90), changedPct, beforeJpeg, afterJpeg))
        while (timeline.size > 20) timeline.removeLast()
    }

    fun timelineJson(limit: Int = 15): JSONObject = synchronized(lock) {
        val arr = JSONArray()
        timeline.take(limit.coerceIn(1, 20)).forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("ts", e.tsMs)
                    .put("tool", e.tool)
                    .put("summary", e.summary)
                    .put("changedPct", e.changedPct)
                    .put("hasFrames", e.beforeJpeg != null || e.afterJpeg != null)
            )
        }
        JSONObject().put("ok", true).put("count", arr.length()).put("steps", arr)
    }

    fun snapshotLatest(): List<TimelineEntry> = synchronized(lock) { timeline.toList() }

    fun clear() = synchronized(lock) { timeline.clear() }
}
