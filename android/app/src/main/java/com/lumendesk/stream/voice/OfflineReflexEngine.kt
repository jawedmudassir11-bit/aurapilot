package com.lumendesk.stream.voice

import java.util.Locale

data class ReflexIntent(
    val action: String,
    val argStr: String = "",
    val argInt: Int? = null,
    val deltaInt: Int? = null,
    val speakReply: String = ""
)

/**
 * Ultra-fast (<20ms) offline local voice reflex parser — runs zero-API on-device right after
 * "Hey Lumen" or from the chat bar without opening Gemini Live!
 */
object OfflineReflexEngine {
    fun parse(raw: String): ReflexIntent? {
        val text = raw.trim().lowercase(Locale.US)
            .replace(Regex("^(hey|hi|ok|okay)\\s+lumen[,\\s]*"), "")
            .replace(Regex("^lumen[,\\s]*"), "")
            .trim()
        if (text.isEmpty()) return null

        val num = Regex("(\\d{1,3})").find(text)?.groupValues?.get(1)?.toIntOrNull()

        return when {
            text.contains("flashlight on") || text.contains("torch on") || text == "light on" ->
                ReflexIntent("flashlight", argInt = 1, speakReply = "Flashlight on.")
            text.contains("flashlight off") || text.contains("torch off") || text == "light off" ->
                ReflexIntent("flashlight", argInt = 0, speakReply = "Flashlight off.")
            text.contains("max volume") || text.contains("volume max") || text.contains("full volume") || text.contains("volume full") ->
                ReflexIntent("volume", argStr = "media", argInt = 100, speakReply = "Volume at 100 percent.")
            text.contains("mute") && text.contains("volume") ->
                ReflexIntent("volume", argStr = "media", argInt = 0, speakReply = "Volume muted.")
            text.contains("volume up") || text.contains("louder") ->
                ReflexIntent("volume", argStr = "media", deltaInt = 20, speakReply = "Volume up.")
            text.contains("volume down") || text.contains("quieter") ->
                ReflexIntent("volume", argStr = "media", deltaInt = -20, speakReply = "Volume down.")
            text.contains("volume") && num != null ->
                ReflexIntent("volume", argStr = "media", argInt = num.coerceIn(0, 100), speakReply = "Volume set to ${num.coerceIn(0, 100)} percent.")
            text.contains("max brightness") || text.contains("brightness max") || text.contains("full brightness") || text.contains("brightness full") ->
                ReflexIntent("brightness", argInt = 100, speakReply = "Brightness at 100 percent.")
            text.contains("brightness up") || text.contains("brighter") ->
                ReflexIntent("brightness", deltaInt = 20, speakReply = "Brightness up.")
            text.contains("brightness down") || text.contains("dimmer") ->
                ReflexIntent("brightness", deltaInt = -20, speakReply = "Brightness down.")
            text.contains("brightness") && num != null ->
                ReflexIntent("brightness", argInt = num.coerceIn(1, 100), speakReply = "Brightness set to ${num.coerceIn(1, 100)} percent.")
            text.contains("next song") || text.contains("next track") || text == "skip" ->
                ReflexIntent("media", argStr = "next", speakReply = "Skipping track.")
            text.contains("previous song") || text.contains("prev song") || text.contains("last song") ->
                ReflexIntent("media", argStr = "prev", speakReply = "Previous track.")
            text.contains("pause music") || text.contains("play music") || text == "pause" || text == "resume music" ->
                ReflexIntent("media", argStr = "play_pause", speakReply = "Toggled playback.")
            text == "go home" || text == "home" ->
                ReflexIntent("nav", argStr = "home", speakReply = "Home.")
            text == "go back" || text == "back" ->
                ReflexIntent("nav", argStr = "back", speakReply = "Back.")
            text == "recents" || text.contains("recent apps") ->
                ReflexIntent("nav", argStr = "recents", speakReply = "Recent apps.")
            text.contains("battery") ->
                ReflexIntent("battery", speakReply = "Checking battery.")
            text.startsWith("open ") -> {
                val app = text.removePrefix("open ").trim()
                if (app.isNotEmpty()) ReflexIntent("open_app", argStr = app, speakReply = "Opening $app.") else null
            }
            else -> null
        }
    }
}
