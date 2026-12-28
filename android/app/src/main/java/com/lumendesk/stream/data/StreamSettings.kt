package com.lumendesk.stream.data

import android.content.Context

data class StreamSettings(
    val apiKey: String = "",
    val rememberKey: Boolean = true,
    val model: String = "models/gemini-live-1",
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
        return StreamSettings(
            apiKey = if (remember) prefs.getString("api_key", "").orEmpty() else "",
            rememberKey = remember,
            model = prefs.getString("model", "models/gemini-live-1").orEmpty().ifBlank { "models/gemini-live-1" },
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
        prefs.edit()
            .putBoolean("remember_key", s.rememberKey)
            .putString("api_key", if (s.rememberKey) s.apiKey.trim() else "")
            .putString("model", s.model)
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
