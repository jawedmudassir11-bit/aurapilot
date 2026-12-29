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
    val maxWidth: Int = 1080,
    val jpegQuality: Int = 74,
    val captureProfile: String = "1080p",
    val assistantVolume: Float = 1.25f,
    val loudnessBoost: Boolean = true,
    val echoGuardEnabled: Boolean = true,
    val hardwareAecMode: Boolean = true,
    val allowVoiceInterrupt: Boolean = true,
    val wakeWordEnabled: Boolean = true,
    val gridEnabled: Boolean = true,
    val somEnabled: Boolean = true,
    val ripplesEnabled: Boolean = true,
    val ringEnabled: Boolean = true,
    val showTypingHud: Boolean = true,
    val typingSpeedMs: Int = 32,
    val micEnabled: Boolean = true,
    val toolsEnabled: Boolean = true,
    val minecraftPro: Boolean = false,
    val gameProfileId: String = "auto",
    val genreBrainId: String = "auto",
    val motionStripAuto: Boolean = false,
    val phoneSyncEnabled: Boolean = false,
    val permissionScope: String = "full",
    val voiceStyle: String = "balanced",
    val safetyGateEnabled: Boolean = true,
    val preferOfflineRouter: Boolean = false,
    val selfHealEnabled: Boolean = true,
    val privacyShieldEnabled: Boolean = true,
    val thermalGuardEnabled: Boolean = true,
    val customPrivacyKeywords: String = "",
    val drivingAnnounceNotifs: Boolean = true,
    val drivingPauseVideo: Boolean = true,
    val strictTwoWordWake: Boolean = false,
    val carBtAutoPrompt: Boolean = true,
    val carBtKeywords: String = "",
    val autoDisableA11yForBanking: Boolean = true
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
            (parsed + listOfNotNull(legacy.takeIf { it.isNotEmpty() })).distinct()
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
            maxWidth = prefs.getInt("max_width", 1080).coerceIn(540, 3840),
            jpegQuality = prefs.getInt("jpeg_quality", 74).coerceIn(45, 92),
            captureProfile = prefs.getString("capture_profile", "1080p").orEmpty().ifBlank { "1080p" },
            assistantVolume = prefs.getFloat("assistant_volume", 1.25f).coerceIn(0f, 1.5f),
            loudnessBoost = prefs.getBoolean("loudness_boost", true),
            echoGuardEnabled = prefs.getBoolean("echo_guard_enabled", true),
            hardwareAecMode = prefs.getBoolean("hardware_aec_mode", true),
            allowVoiceInterrupt = prefs.getBoolean("allow_voice_interrupt", true),
            wakeWordEnabled = prefs.getBoolean("wake_word_enabled", true),
            gridEnabled = prefs.getBoolean("grid_enabled", true),
            somEnabled = prefs.getBoolean("som_enabled", true),
            ripplesEnabled = prefs.getBoolean("ripples_enabled", true),
            ringEnabled = prefs.getBoolean("ring_enabled", true),
            showTypingHud = prefs.getBoolean("show_typing_hud", true),
            typingSpeedMs = prefs.getInt("typing_speed_ms", 32).coerceIn(0, 120),
            micEnabled = prefs.getBoolean("mic_enabled", true),
            toolsEnabled = prefs.getBoolean("tools_enabled", true),
            minecraftPro = prefs.getBoolean("minecraft_pro", false),
            gameProfileId = prefs.getString("game_profile_id", "auto").orEmpty().ifBlank { "auto" },
            genreBrainId = prefs.getString("genre_brain_id", "auto").orEmpty().ifBlank { "auto" },
            motionStripAuto = prefs.getBoolean("motion_strip_auto", false),
            phoneSyncEnabled = prefs.getBoolean("phone_sync_enabled", false),
            permissionScope = prefs.getString("permission_scope", "full").orEmpty().ifBlank { "full" },
            voiceStyle = prefs.getString("voice_style", "balanced").orEmpty().ifBlank { "balanced" },
            safetyGateEnabled = prefs.getBoolean("safety_gate_enabled", true),
            preferOfflineRouter = prefs.getBoolean("prefer_offline_router", false),
            selfHealEnabled = prefs.getBoolean("self_heal_enabled", true),
            privacyShieldEnabled = prefs.getBoolean("privacy_shield_enabled", true),
            thermalGuardEnabled = prefs.getBoolean("thermal_guard_enabled", true),
            customPrivacyKeywords = prefs.getString("custom_privacy_kw", "").orEmpty(),
            drivingAnnounceNotifs = prefs.getBoolean("driving_announce_notifs", true),
            drivingPauseVideo = prefs.getBoolean("driving_pause_video", true),
            strictTwoWordWake = prefs.getBoolean("strict_two_word_wake", false),
            carBtAutoPrompt = prefs.getBoolean("car_bt_auto_prompt", true),
            carBtKeywords = prefs.getString("car_bt_keywords", "").orEmpty(),
            autoDisableA11yForBanking = prefs.getBoolean("auto_disable_a11y_banking", true)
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
            .putString("capture_profile", s.captureProfile)
            .putFloat("assistant_volume", s.assistantVolume.coerceIn(0f, 1.5f))
            .putBoolean("loudness_boost", s.loudnessBoost)
            .putBoolean("echo_guard_enabled", s.echoGuardEnabled)
            .putBoolean("hardware_aec_mode", s.hardwareAecMode)
            .putBoolean("allow_voice_interrupt", s.allowVoiceInterrupt)
            .putBoolean("wake_word_enabled", s.wakeWordEnabled)
            .putBoolean("grid_enabled", s.gridEnabled)
            .putBoolean("som_enabled", s.somEnabled)
            .putBoolean("ripples_enabled", s.ripplesEnabled)
            .putBoolean("ring_enabled", s.ringEnabled)
            .putBoolean("show_typing_hud", s.showTypingHud)
            .putInt("typing_speed_ms", s.typingSpeedMs)
            .putBoolean("mic_enabled", s.micEnabled)
            .putBoolean("tools_enabled", s.toolsEnabled)
            .putBoolean("minecraft_pro", s.minecraftPro)
            .putString("game_profile_id", s.gameProfileId)
            .putString("genre_brain_id", s.genreBrainId)
            .putBoolean("motion_strip_auto", s.motionStripAuto)
            .putBoolean("phone_sync_enabled", s.phoneSyncEnabled)
            .putString("permission_scope", s.permissionScope)
            .putString("voice_style", s.voiceStyle)
            .putBoolean("safety_gate_enabled", s.safetyGateEnabled)
            .putBoolean("prefer_offline_router", s.preferOfflineRouter)
            .putBoolean("self_heal_enabled", s.selfHealEnabled)
            .putBoolean("privacy_shield_enabled", s.privacyShieldEnabled)
            .putBoolean("thermal_guard_enabled", s.thermalGuardEnabled)
            .putString("custom_privacy_kw", s.customPrivacyKeywords)
            .putBoolean("driving_announce_notifs", s.drivingAnnounceNotifs)
            .putBoolean("driving_pause_video", s.drivingPauseVideo)
            .putBoolean("strict_two_word_wake", s.strictTwoWordWake)
            .putBoolean("car_bt_auto_prompt", s.carBtAutoPrompt)
            .putString("car_bt_keywords", s.carBtKeywords)
            .putBoolean("auto_disable_a11y_banking", s.autoDisableA11yForBanking)
            .apply()
    }
}
