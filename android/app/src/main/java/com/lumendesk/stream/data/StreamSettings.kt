package com.lumendesk.stream.data

import android.content.Context
import org.json.JSONArray

data class StreamSettings(
    val apiKeys: List<String> = emptyList(),
    val rememberKeys: Boolean = true,
    val liveModel: String = "models/gemini-live-1",
    val plannerModel: String = "gemini-4-carbon",
    val plannerEnabled: Boolean = true,
    val modality: String = "AUDIO",
    val voice: String = "Fola",
    val fps: Float = 1f,
    val maxWidth: Int = 720,
    val jpegQuality: Int = 66,
    val gridEnabled: Boolean = true,
    val somEnabled: Boolean = true,
    val ripplesEnabled: Boolean = true,
    val ringEnabled: Boolean = true,
    val micEnabled: Boolean = true,
    val toolsEnabled: Boolean = true,
    val minecraftPro: Boolean = false
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("lumendesk_stream_prefs", Context.MODE_PRIVATE)

    fun load(): StreamSettings {
        val remember = prefs.getBoolean("remember_key", true)
        val keys = if (remember) {
            val rawJson = prefs.getString("api_keys_json", "").orEmpty()
            val parsed = try {
                val arr = JSONArray(rawJson)
                (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotEmpty() }
            } catch (_: Throwable) {
                emptyList()
            }
            val legacy = prefs.getString("api_key", "").orEmpty().trim()
            val combined = (parsed + listOfNotNull(legacy.takeIf { it.isNotEmpty() })).distinct()
            combined
        } else {
            emptyList()
        }
        ApiKeyPool.syncFromList(keys)
        return StreamSettings(
            apiKeys = keys,
            rememberKeys = remember,
            liveModel = prefs.getString("live_model", "models/gemini-live-1").orEmpty().ifBlank { "models/gemini-live-1" },
            plannerModel = prefs.getString("planner_model", "gemini-4-carbon").orEmpty().ifBlank { "gemini-4-carbon" },
            plannerEnabled = prefs.getBoolean("planner_enabled", true),
            modality = prefs.getString("modality", "AUDIO").orEmpty().ifBlank { "AUDIO" },
            voice = prefs.getString("voice", "Fola").orEmpty().ifBlank { "Fola" },
            fps = prefs.getFloat("fps", 1f).coerceIn(0.5f, 2f),
            maxWidth = prefs.getInt("max_width", 720).coerceIn(540, 1080),
            jpegQuality = prefs.getInt("jpeg_quality", 66).coerceIn(40, 88),
            gridEnabled = prefs.getBoolean("grid_enabled", true),
            somEnabled = prefs.getBoolean("som_enabled", true),
            ripplesEnabled = prefs.getBoolean("ripples_enabled", true),
            ringEnabled = prefs.getBoolean("ring_enabled", true),
            micEnabled = prefs.getBoolean("mic_enabled", true),
            toolsEnabled = prefs.getBoolean("tools_enabled", true),
            minecraftPro = prefs.getBoolean("minecraft_pro", false)
        )
    }

    fun save(s: StreamSettings) {
        val cleanedKeys = s.apiKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        ApiKeyPool.syncFromList(cleanedKeys)
        val arr = JSONArray()
        if (s.rememberKeys) cleanedKeys.forEach { arr.put(it) }
        prefs.edit()
            .putBoolean("remember_key", s.rememberKeys)
            .putString("api_keys_json", arr.toString())
            .remove("api_key")
            .putString("live_model", s.liveModel.trim().ifBlank { "models/gemini-live-1" })
            .putString("planner_model", s.plannerModel.trim().ifBlank { "gemini-4-carbon" })
            .putBoolean("planner_enabled", s.plannerEnabled)
            .putString("modality", s.modality)
            .putString("voice", s.voice)
            .putFloat("fps", s.fps)
            .putInt("max_width", s.maxWidth)
            .putInt("jpeg_quality", s.jpegQuality)
            .putBoolean("grid_enabled", s.gridEnabled)
            .putBoolean("som_enabled", s.somEnabled)
            .putBoolean("ripples_enabled", s.ripplesEnabled)
            .putBoolean("ring_enabled", s.ringEnabled)
            .putBoolean("mic_enabled", s.micEnabled)
            .putBoolean("tools_enabled", s.toolsEnabled)
            .putBoolean("minecraft_pro", s.minecraftPro)
            .apply()
    }
}
