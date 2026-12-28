package com.lumendesk.stream.automation

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class VoiceStyle(val id: String, val instruction: String) {
    BALANCED("balanced", "Keep replies crisp, natural, and concise."),
    GAMING_CALLOUT("gaming", "VOICE STYLE: Ultra-short gaming callouts ONLY (2-5 words, e.g., 'Jump left', 'HP low — heal!'). Zero filler!"),
    STUDY_DETAIL("study", "VOICE STYLE: Clear step-by-step teacher explanations with exact reasoning and examples.")
}

/**
 * "Watch Me Once" (OCR-anchored demonstration recorder — survives window moves/resizes!),
 * Auto QA Test Report builder, and On-Screen Live Translator prompt helper.
 */
object DemoAndQaEngine {
    private val lock = Any()
    private var recording = false
    private val steps = mutableListOf<JSONObject>()

    fun startRecording(): JSONObject = synchronized(lock) {
        recording = true
        steps.clear()
        JSONObject().put("ok", true).put("recording", true)
    }

    fun isRecording(): Boolean = synchronized(lock) { recording }

    fun recordAnchorStep(tool: String, anchorText: String, fallbackNx: Float, fallbackNy: Float, extraText: String = "") = synchronized(lock) {
        if (!recording) return@synchronized
        steps.add(
            JSONObject()
                .put("tool", tool)
                .put("anchorText", anchorText.take(64))
                .put("fallbackNx", fallbackNx)
                .put("fallbackNy", fallbackNy)
                .put("text", extraText.take(120))
        )
    }

    fun stopAndExport(name: String): JSONObject = synchronized(lock) {
        recording = false
        val arr = JSONArray()
        steps.forEach { arr.put(it) }
        JSONObject().put("ok", true).put("name", name.ifBlank { "DemoWorkflow" }).put("steps", arr).put("count", arr.length())
    }

    /** Formats a structured Auto-QA pass/fail report from executed assertion results. */
    fun buildQaReport(suiteName: String, results: List<Triple<String, Boolean, String>>): JSONObject {
        val passed = results.count { it.second }
        val arr = JSONArray()
        results.forEach { (step, ok, detail) ->
            arr.put(JSONObject().put("step", step).put("passed", ok).put("detail", detail))
        }
        return JSONObject()
            .put("ok", true)
            .put("suite", suiteName)
            .put("passed", passed)
            .put("failed", results.size - passed)
            .put("total", results.size)
            .put("results", arr)
    }

    fun voiceStyleById(id: String): VoiceStyle =
        VoiceStyle.values().firstOrNull { it.id == id.lowercase(Locale.US) } ?: VoiceStyle.BALANCED
}
