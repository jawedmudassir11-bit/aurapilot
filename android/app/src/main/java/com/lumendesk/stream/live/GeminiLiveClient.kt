package com.lumendesk.stream.live

import android.util.Base64
import com.lumendesk.stream.automation.DemoAndQaEngine
import com.lumendesk.stream.data.StreamSettings
import com.lumendesk.stream.gaming.GameProfiles
import com.lumendesk.stream.gaming.UniversalGameEngine
import com.lumendesk.stream.ui.ConnectionPhase
import com.lumendesk.stream.ui.MsgRole
import com.lumendesk.stream.ui.StreamState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class GeminiLiveClient(
    private val scope: CoroutineScope,
    private val settings: StreamSettings,
    private val apiKey: String,
    private val drivingMode: Boolean = false,
    private val onAudioPcm24k: (ByteArray) -> Unit,
    private val onInterrupted: () -> Unit,
    private val onSetupComplete: () -> Unit,
    private val onToolCall: suspend (name: String, args: JSONObject) -> JSONObject,
    private val onClosed: (code: Int, reason: String) -> Unit
) {
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    @Volatile private var ws: WebSocket? = null
    @Volatile private var setupReady = false

    fun isReady(): Boolean = setupReady && ws != null

    fun connect() {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            StreamState.setStatus(ConnectionPhase.ERROR, "Missing Google AI Studio API key")
            onClosed(1008, "Missing API key")
            return
        }
        val encoded = URLEncoder.encode(key, "UTF-8")
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$encoded"
        val req = Request.Builder().url(url).build()
        StreamState.setStatus(ConnectionPhase.CONNECTING, "Connecting to Gemini Live…")

        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(buildSetupPayload().toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleJsonMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleJsonMessage(bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                val wasReady = setupReady
                setupReady = false
                ws = null
                val note = if (!wasReady && code != 1000) {
                    "Connection failed ($code${if (reason.isNotBlank()) ": $reason" else ""})"
                } else if (code != 1000) {
                    "Live session ended ($code${if (reason.isNotBlank()) ": $reason" else ""})"
                } else {
                    "Live stream stopped."
                }
                onClosed(code, note)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                setupReady = false
                ws = null
                val httpCode = response?.code ?: 0
                onClosed(if (httpCode > 0) httpCode else 1011, "WebSocket error: ${t.message ?: "check key or internet"}")
            }
        })
    }

    fun sendAudioPcm16k(pcmBytes: ByteArray) {
        if (!isReady() || pcmBytes.isEmpty()) return
        val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "audio",
                JSONObject()
                    .put("mimeType", "audio/pcm;rate=16000")
                    .put("data", b64)
            )
        )
        ws?.send(payload.toString())
    }

    fun sendVideoJpeg(jpegBytes: ByteArray) {
        if (!isReady() || jpegBytes.isEmpty()) return
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "video",
                JSONObject()
                    .put("mimeType", "image/jpeg")
                    .put("data", b64)
            )
        )
        ws?.send(payload.toString())
    }

    fun sendText(text: String) {
        if (!isReady() || text.isBlank()) return
        val payload = JSONObject().put("realtimeInput", JSONObject().put("text", text))
        ws?.send(payload.toString())
    }

    fun disconnect() {
        setupReady = false
        val old = ws
        ws = null
        try { old?.close(1000, "User stopped") } catch (_: Throwable) {}
    }

    private fun handleJsonMessage(raw: String) {
        val msg = try { JSONObject(raw) } catch (_: Throwable) { return }

        if (msg.has("setupComplete")) {
            setupReady = true
            onSetupComplete()
            return
        }

        msg.optJSONObject("goAway")?.let { ga ->
            StreamState.addMessage(MsgRole.SYS, "Session refreshing soon (${ga.optString("timeLeft", "shortly")}).")
        }

        msg.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            scope.launch(Dispatchers.IO) {
                val responses = JSONArray()
                for (i in 0 until calls.length()) {
                    val fc = calls.optJSONObject(i) ?: continue
                    val id = fc.optString("id")
                    val name = fc.optString("name")
                    val args = fc.optJSONObject("args") ?: JSONObject()
                    val t0 = System.currentTimeMillis()
                    val resultObj = try {
                        val r = onToolCall(name, args)
                        val ms = System.currentTimeMillis() - t0
                        val extra = if (r.has("changedPct")) " Δ${r.optDouble("changedPct")}%" else ""
                        StreamState.addMessage(MsgRole.TOOL, "⚡ $name ✓ ${ms}ms$extra")
                        JSONObject().put("result", r)
                    } catch (e: Throwable) {
                        val err = e.message ?: "failed"
                        StreamState.addMessage(MsgRole.ERROR, "✗ $name: $err")
                        JSONObject().put("error", err)
                    }
                    responses.put(JSONObject().put("id", id).put("name", name).put("response", resultObj))
                }
                ws?.send(
                    JSONObject()
                        .put("toolResponse", JSONObject().put("functionResponses", responses))
                        .toString()
                )
            }
        }

        val sc = msg.optJSONObject("serverContent") ?: return
        if (sc.optBoolean("interrupted", false)) {
            onInterrupted()
            StreamState.resetTurnBubbles()
            return
        }

        sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
            StreamState.appendBubble(MsgRole.USER, it)
        }
        sc.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
            StreamState.appendBubble(MsgRole.MODEL, it)
        }

        val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                p.optString("text").takeIf { it.isNotEmpty() }?.let {
                    StreamState.appendBubble(MsgRole.MODEL, it)
                }
                val inline = p.optJSONObject("inlineData")
                if (inline != null && inline.optString("mimeType").startsWith("audio/pcm")) {
                    val b64 = inline.optString("data")
                    if (b64.isNotEmpty()) {
                        try { onAudioPcm24k(Base64.decode(b64, Base64.DEFAULT)) } catch (_: Throwable) {}
                    }
                }
            }
        }

        if (sc.optBoolean("turnComplete", false)) {
            StreamState.resetTurnBubbles()
        }
    }

    private fun buildSetupPayload(): JSONObject {
        val genCfg = JSONObject()
            .put("responseModalities", JSONArray().put(settings.modality))

        if (settings.modality == "AUDIO") {
            genCfg.put(
                "speechConfig",
                JSONObject().put(
                    "voiceConfig",
                    JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", settings.voice))
                )
            )
        }

        val realtimeInputCfg = JSONObject()
            .put("activityHandling", if (settings.allowVoiceInterrupt) "START_OF_ACTIVITY_INTERRUPTS" else "NO_INTERRUPTION")
            .put(
                "automaticActivityDetection",
                JSONObject()
                    .put("startOfSpeechSensitivity", "START_SENSITIVITY_LOW")
                    .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                    .put("prefixPaddingMs", 200)
                    .put("silenceDurationMs", 500)
            )

        val setup = JSONObject()
            .put("model", settings.liveModel.trim().ifBlank { "models/gemini-live-1" })
            .put("generationConfig", genCfg)
            .put("realtimeInputConfig", realtimeInputCfg)
            .put("inputAudioTranscription", JSONObject())
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", buildSystemInstruction()))))

        if (settings.modality == "AUDIO") {
            setup.put("outputAudioTranscription", JSONObject())
        }
        if (settings.toolsEnabled) {
            setup.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", buildToolDeclarations())))
        }
        return JSONObject().put("setup", setup)
    }

    private fun buildSystemInstruction(): String {
        val base = """
            You are LumenDesk Live 6.3 on Android — ultra-fast, razor-sharp, hands-free on the road, and built to PLAY GAMES!
            - CRITICAL: You CAN execute fast pixel-exact touches, gestures, OCR clicks, `game_burst` combos, 2×2 motion strips, Match-3 math solving (auto-detects bounds!), HUD telemetry, notifications, macros, volume/brightness, **hands-free calls (`answer_call`, `end_call`, `set_speakerphone`), turn-by-turn navigation (`navigate_to`), emergency SOS draft (`sos_location`), drive summary (`drive_summary`), diagnostics (`get_device_health`)**, **100 modular pack tools (`list_tool_packs`, `run_pack_tool`)**, and app launches using your **74 schemas (172 reachable actions)**. NEVER say "I can't tap", "I can't answer calls", or "I can't play games".
            - **FAST & FURIOUS EXECUTION:** Combine multi-step sequences into **`batch_actions`** or **`game_burst`** (`18ms` pacing!) in ONE turn instead of waiting step by step!
            - **PIXEL-PERFECT 5-LAYER TARGETING (ALWAYS follow in order!):**
              1. **Set-of-Mark (`#1..#60`):** Call **`click_mark(id)`** whenever a numbered box sits on your target — exact hardware-pixel center!
              2. **Node Match (`click_node` / `get_screen_state`):** Matches text/description/hint/id (auto OCR fallback!).
              3. **On-Device OCR (`ocr_scan` / `click_ocr_text`):** Zero-API offline ML Kit text recognition for **games, WebViews, images & PDFs**!
              4. **Sub-Pixel Ruler Zoom (`zoom_crop`):** For tiny/unlabeled icons, call `zoom_crop(nx, ny)` for a **`560×560` crop with `0.01` micro-lines & `0.02` bold labels**, then `tap(nx, ny)`!
              5. **Self-Healing Post-Click Proof:** Every click returns a magenta crosshair + `uiChanged` / `changedPct` (and auto-heals after 2 misses!).
            - **PLAY GAMES LIKE A PRO (Zero Cheats/Aimbots):**
              - Use `game_burst` for instant rapid combos (e.g. jump + swipe + tap with `18ms` gap!).
              - Use `hold_joystick` (`continueStroke` smooth movement), `multi_finger_game` (walk + camera pan + jump simultaneously!), `rapid_tap` (mining/combat/clickers), `ocr_scan` / `click_ocr_text` (custom game menus), `solve_match3_board` + immediate `swipe` (Candy Crush/Royal Match), `get_motion_strip` (moving jumps/velocity), `read_hud_telemetry` (HP/score/moves), `auto_map_game` (unknown games), and `analyze_death_replay` (self-learn from losses).
            - **Device & Life Tools:** `set_volume`, `set_brightness`, `set_flashlight`, `media_control`, `open_settings_panel`, `set_timer`, `set_alarm`, `open_url`, `dial_number`, `device_status`, `get_notifications`, `reply_notification`, `save_macro`, `run_macro`, `remember_note`, `get_app_memory`, `deep_think_plan`.
            - Keep spoken replies ultra-fast, natural, and direct.
        """.trimIndent()

        val selected = GameProfiles.byId(settings.gameProfileId)
        val genre = UniversalGameEngine.byId(settings.genreBrainId)
        val playbook = when {
            selected.id != "auto" && selected.playbook.isNotEmpty() -> "\n\n" + selected.playbook
            settings.minecraftPro -> "\n\n" + GameProfiles.byId("minecraft").playbook
            else -> ""
        }
        val genreNote = if (genre != null) "\n\n" + genre.strategy else ""
        val voiceNote = "\n\n" + DemoAndQaEngine.voiceStyleById(settings.voiceStyle).instruction
        val drivingNote = if (drivingMode) {
            """

            HANDS-FREE DRIVING MODE ACTIVE (CRITICAL SAFETY RULES):
            - The user is DRIVING! Keep EVERY spoken reply ultra-short (max 1 crisp sentence, under 16 words).
            - NEVER ask the user to look at, read, or tap the phone screen!
            - NEVER launch games or distracting visual apps while driving.
            - Handle requests purely by voice using: `answer_call`, `end_call`, `set_speakerphone`, `dial_number`, `navigate_to`, `get_notifications`, `reply_notification`, `media_control`, `set_volume`, `set_timer`, `device_status`.
            - Always read an outgoing message/reply text briefly and ask "Send it?" before calling `reply_notification` unless the user clearly confirmed!
            - When an incoming call/message alert arrives, announce sender + short preview concisely and ask if they want to answer or reply.
            """.trimIndent().let { "\n\n$it" }
        } else ""
        return base + playbook + genreNote + voiceNote + drivingNote
    }

    private fun fn(name: String, description: String, properties: JSONObject = JSONObject(), required: List<String> = emptyList()): JSONObject {
        val params = JSONObject().put("type", "OBJECT").put("properties", properties)
        if (required.isNotEmpty()) params.put("required", JSONArray(required))
        return JSONObject().put("name", name).put("description", description).put("parameters", params)
    }

    private fun prop(type: String, desc: String): JSONObject =
        JSONObject().put("type", type).put("description", desc)

    private fun buildToolDeclarations(): JSONArray = JSONArray()
        .put(fn("get_screen_state", "Get foreground app, exact physical screen pixels (widthPx x heightPx), and the complete numbered Set-of-Mark (#1..#48) interactive element table with exact coords."))
        .put(fn("click_mark", "PIXEL-PERFECT click on numbered Set-of-Mark pill #id drawn on the live screen. Best choice whenever a #mark sits on the target!", JSONObject().put("id", prop("INTEGER", "Mark number e.g. 7")), listOf("id")))
        .put(fn("click_node", "Click a visible Android UI element by text, contentDescription, hintText, or resourceId (walks to clickable parent automatically).", JSONObject().put("query", prop("STRING", "Element text/label/id.")), listOf("query")))
        .put(fn("tap", "Tap exact normalized coords (0..1) mapped 1:1 to full physical pixels. Returns magenta crosshair verify frame + uiChanged/changedPct.", JSONObject().put("nx", prop("NUMBER", "0..1 horizontal")).put("ny", prop("NUMBER", "0..1 vertical")), listOf("nx", "ny")))
        .put(fn("double_tap", "Double-tap exact normalized coords (0..1) with post-click verification.", JSONObject().put("nx", prop("NUMBER", "0..1")).put("ny", prop("NUMBER", "0..1")), listOf("nx", "ny")))
        .put(fn("rapid_tap", "Rapid multi-click for games (mining, combat, placing blocks, clickers) at exact (nx, ny).", JSONObject().put("nx", prop("NUMBER", "0..1")).put("ny", prop("NUMBER", "0..1")).put("count", prop("INTEGER", "Number of taps 1..30.")).put("intervalMs", prop("INTEGER", "Gap ms (default 70).")), listOf("nx", "ny", "count")))
        .put(fn("set_volume", "Change Android volume stream (media, ring, alarm, notification, call) to exact levelPct (0..100) or relative deltaPct (-100..+100).", JSONObject().put("stream", prop("STRING", "media, ring, alarm, notification, or call.")).put("levelPct", prop("INTEGER", "Exact volume 0..100.")).put("deltaPct", prop("INTEGER", "Relative change e.g. +20 or -20."))))
        .put(fn("set_brightness", "Change screen brightness to exact levelPct (1..100) or relative deltaPct (-100..+100).", JSONObject().put("levelPct", prop("INTEGER", "Exact brightness 1..100.")).put("deltaPct", prop("INTEGER", "Relative change e.g. +25 or -25."))))
        .put(fn("set_flashlight", "Turn phone flashlight torch on or off.", JSONObject().put("on", prop("BOOLEAN", "true for ON, false for OFF.")), listOf("on")))
        .put(fn("media_control", "Control music/video playback: play_pause, next, prev, or stop.", JSONObject().put("action", prop("STRING", "play_pause, next, prev, or stop.")), listOf("action")))
        .put(fn("open_settings_panel", "Open Android quick panel: wifi, volume, display, bluetooth, battery, airplane.", JSONObject().put("panel", prop("STRING", "Panel name.")), listOf("panel")))
        .put(fn("set_timer", "Start a countdown timer in the Clock app.", JSONObject().put("seconds", prop("INTEGER", "Duration in seconds.")).put("label", prop("STRING", "Timer label.")), listOf("seconds")))
        .put(fn("set_alarm", "Set an alarm in the Clock app.", JSONObject().put("hour", prop("INTEGER", "0..23")).put("minute", prop("INTEGER", "0..59")).put("label", prop("STRING", "Alarm label.")), listOf("hour", "minute")))
        .put(fn("open_url", "Open a website URL in the browser.", JSONObject().put("url", prop("STRING", "URL to open.")), listOf("url")))
        .put(fn("dial_number", "Open the phone dialer prefilled with a number.", JSONObject().put("phone", prop("STRING", "Phone number.")), listOf("phone")))
        .put(fn("answer_call", "Answer an incoming ringing phone call hands-free (requires Phone Call permission)."))
        .put(fn("end_call", "Reject an incoming call or hang up an active call hands-free (Android 9+, requires Phone Call permission)."))
        .put(fn("set_speakerphone", "Toggle phone speakerphone ON or OFF hands-free (ideal for driving).", JSONObject().put("on", prop("BOOLEAN", "true for speakerphone ON, false for earpiece/Bluetooth.")), listOf("on")))
        .put(fn("navigate_to", "Start turn-by-turn voice navigation in Google Maps (or default geo app).", JSONObject().put("destination", prop("STRING", "Place, address, or landmark.")), listOf("destination")))
        .put(fn("set_driving_mode", "Turn hands-free Driving Mode ON or OFF.", JSONObject().put("on", prop("BOOLEAN", "true to enter Driving Mode, false to exit.")), listOf("on")))
        .put(fn("sos_location", "Open an emergency SMS draft prefilled with a Google Maps GPS link (NEVER sends automatically without confirmation!).", JSONObject().put("recipient", prop("STRING", "Optional phone number."))))
        .put(fn("drive_summary", "Read one-sentence Driving Mode summary: battery, charging, volume, Bluetooth car audio, and unread notifications."))
        .put(fn("get_device_health", "Run full device diagnostics: permissions, battery optimization, Bluetooth device, screen resolution, and status."))
        .put(fn("device_status", "Read live battery %, charging state, media/ring volume %, brightness %, screen resolution, and portrait/landscape orientation."))
        .put(fn("long_press", "Press and hold at (nx, ny) for durationMs (useful for mining in Minecraft or context menus).", JSONObject().put("nx", prop("NUMBER", "0..1")).put("ny", prop("NUMBER", "0..1")).put("durationMs", prop("INTEGER", "Hold ms (default 650).")), listOf("nx", "ny")))
        .put(fn("swipe", "Smooth single-finger swipe from (from_nx, from_ny) to (to_nx, to_ny).", JSONObject().put("from_nx", prop("NUMBER", "0..1")).put("from_ny", prop("NUMBER", "0..1")).put("to_nx", prop("NUMBER", "0..1")).put("to_ny", prop("NUMBER", "0..1")).put("durationMs", prop("INTEGER", "Swipe ms.")), listOf("from_nx", "from_ny", "to_nx", "to_ny")))
        .put(fn("pinch", "Two-finger pinch-in or pinch-out zoom around (center_nx, center_ny).", JSONObject().put("center_nx", prop("NUMBER", "0..1")).put("center_ny", prop("NUMBER", "0..1")).put("zoomIn", prop("BOOLEAN", "true to zoom in, false to zoom out.")), listOf("zoomIn")))
        .put(fn("multi_touch_move", "Simultaneous two-finger gesture for mobile games/Minecraft (finger 1 joystick walk + finger 2 camera look!).", JSONObject().put("f1_from_nx", prop("NUMBER", "0..1")).put("f1_from_ny", prop("NUMBER", "0..1")).put("f1_to_nx", prop("NUMBER", "0..1")).put("f1_to_ny", prop("NUMBER", "0..1")).put("f2_from_nx", prop("NUMBER", "0..1")).put("f2_from_ny", prop("NUMBER", "0..1")).put("f2_to_nx", prop("NUMBER", "0..1")).put("f2_to_ny", prop("NUMBER", "0..1")).put("durationMs", prop("INTEGER", "Duration ms.")), listOf("f1_from_nx", "f1_from_ny", "f1_to_nx", "f1_to_ny", "f2_from_nx", "f2_from_ny", "f2_to_nx", "f2_to_ny")))
        .put(fn("scroll", "Scroll screen in direction: down, up, left, or right.", JSONObject().put("direction", prop("STRING", "down, up, left, or right.")), listOf("direction")))
        .put(fn("scroll_until_found", "Locally scroll up to maxScrolls times until text/label appears, returning its exact #id and coords in ONE turn!", JSONObject().put("query", prop("STRING", "Text to find.")).put("maxScrolls", prop("INTEGER", "Max scrolls (default 6).")).put("direction", prop("STRING", "down or up (default down).")), listOf("query")))
        .put(fn("wait_for_text", "Locally poll until loading finishes and text appears on screen (zero wasted AI polling).", JSONObject().put("query", prop("STRING", "Expected text.")).put("timeoutMs", prop("INTEGER", "Max wait ms (default 5000).")), listOf("query")))
        .put(fn("zoom_crop", "Capture a high-res 500x500 3x magnified reticle crop with 0.02 coordinate ruler ticks directly into the video stream for sub-pixel targeting!", JSONObject().put("nx", prop("NUMBER", "0..1")).put("ny", prop("NUMBER", "0..1")).put("cropFraction", prop("NUMBER", "Zoom fraction (default 0.22).")), listOf("nx", "ny")))
        .put(fn("type_text", "Type text directly into the focused input field (clipboard paste fallback if needed).", JSONObject().put("text", prop("STRING", "Text to type.")), listOf("text")))
        .put(fn("global_action", "System navigation: back, home, recents, notifications, quick_settings, lock.", JSONObject().put("action", prop("STRING", "Action name.")), listOf("action")))
        .put(fn("open_app", "Launch an installed Android app by name.", JSONObject().put("name", prop("STRING", "App name.")), listOf("name")))
        .put(fn("copy_text", "Copy text to the clipboard.", JSONObject().put("text", prop("STRING", "Text.")), listOf("text")))
        .put(fn("wait", "Wait briefly for animations (max 4000ms).", JSONObject().put("ms", prop("INTEGER", "Milliseconds.")), listOf("ms")))
        .put(fn("game_burst", "Execute a fast 18ms-paced sequence of game inputs (tap, double_tap, rapid_tap, long_press, swipe, hold_joystick, multi_finger_game, wait) in ONE turn!", JSONObject().put("steps", JSONObject().put("type", "ARRAY").put("description", "Array of game step objects.").put("items", JSONObject().put("type", "OBJECT").put("properties", JSONObject().put("tool", prop("STRING", "Game tool name.")).put("nx", prop("NUMBER", "0..1")).put("ny", prop("NUMBER", "0..1")).put("dir_x", prop("NUMBER", "Joystick x.")).put("dir_y", prop("NUMBER", "Joystick y.")).put("from_nx", prop("NUMBER", "Swipe start x.")).put("from_ny", prop("NUMBER", "Swipe start y.")).put("to_nx", prop("NUMBER", "Swipe end x.")).put("to_ny", prop("NUMBER", "Swipe end y.")).put("count", prop("INTEGER", "Rapid tap count.")).put("durationMs", prop("INTEGER", "Hold/swipe ms.")).put("ms", prop("INTEGER", "Optional wait ms."))))), listOf("steps")))
        .put(fn("batch_actions", "Execute multiple fast local steps sequentially with zero AI latency between them. Each item has 'tool' + args (click_mark, click_node, tap, type_text, scroll, swipe, wait, global_action).", JSONObject().put("steps", JSONObject().put("type", "ARRAY").put("description", "JSON array of step objects.").put("items", JSONObject().put("type", "OBJECT").put("properties", JSONObject().put("tool", prop("STRING", "Tool name.")).put("id", prop("INTEGER", "Optional mark id.")).put("query", prop("STRING", "Optional text query.")).put("nx", prop("NUMBER", "Optional x 0..1.")).put("ny", prop("NUMBER", "Optional y 0..1.")).put("text", prop("STRING", "Optional text.")).put("direction", prop("STRING", "Optional scroll direction.")).put("action", prop("STRING", "Optional nav action.")).put("ms", prop("INTEGER", "Optional wait ms."))))), listOf("steps")))
        .put(fn("set_ring", "Show or hide the curved LumenDesk blue perimeter ring overlay.", JSONObject().put("on", prop("BOOLEAN", "True to show ring.")), listOf("on")))
        .put(fn("minecraft_command", "Open Minecraft chat, enter exact slash command, and tap Send automatically.", JSONObject().put("command", prop("STRING", "Slash command e.g. /time set day")), listOf("command")))
        .put(fn("deep_think_plan", "Ask the paired frontier reasoning brain (${settings.plannerModel}) to inspect the latest screenshot + Set-of-Mark table and return a precise step-by-step plan for hard, ambiguous, or multi-step tasks.", JSONObject().put("goal", prop("STRING", "What to accomplish or solve.")), listOf("goal")))
        .put(fn("ocr_scan", "Run offline on-device ML Kit OCR to read text hidden inside games, WebViews, images, and PDFs (zero API cost!)."))
        .put(fn("click_ocr_text", "Find text using offline on-device ML Kit OCR and tap its exact center (great for games & custom canvases!).", JSONObject().put("query", prop("STRING", "Visible text to tap.")), listOf("query")))
        .put(fn("hold_joystick", "Smooth continuous virtual thumbstick hold (continueStroke, no finger-lift jitter!) for Minecraft, Roblox & mobile games.", JSONObject().put("center_nx", prop("NUMBER", "Joystick center x (default 0.16).")).put("center_ny", prop("NUMBER", "Joystick center y (default 0.72).")).put("dir_x", prop("NUMBER", "Push offset x (-0.18..+0.18).")).put("dir_y", prop("NUMBER", "Push offset y (-0.18..+0.18, negative=forward).")).put("durationMs", prop("INTEGER", "Hold duration ms (default 1000).")), listOf("dir_x", "dir_y")))
        .put(fn("calibrate_game_control", "Save a calibrated touch button coordinate (joystick, jump, attack, place, chat, send) for a game profile.", JSONObject().put("game", prop("STRING", "Game id e.g. minecraft, roblox.")).put("control", prop("STRING", "Control name.")).put("nx", prop("NUMBER", "0..1")).put("ny", prop("NUMBER", "0..1")), listOf("game", "control", "nx", "ny")))
        .put(fn("get_notifications", "Read recent notifications (WhatsApp, SMS, Telegram, etc.) stored strictly in RAM."))
        .put(fn("reply_notification", "Reply directly to a notification by its id using native Android RemoteInput (hands-free, no app switch needed!).", JSONObject().put("id", prop("INTEGER", "Notification id.")).put("text", prop("STRING", "Reply text.")), listOf("id", "text")))
        .put(fn("save_macro", "Save a named multi-step touch macro locally for offline replay.", JSONObject().put("name", prop("STRING", "Macro name.")).put("steps", JSONObject().put("type", "ARRAY").put("description", "Array of step objects.").put("items", JSONObject().put("type", "OBJECT").put("properties", JSONObject().put("tool", prop("STRING", "Tool name.")).put("nx", prop("NUMBER", "0..1")).put("ny", prop("NUMBER", "0..1")).put("query", prop("STRING", "Optional query.")).put("text", prop("STRING", "Optional text.")).put("ms", prop("INTEGER", "Optional wait ms."))))), listOf("name", "steps")))
        .put(fn("run_macro", "Replay a saved local macro by name.", JSONObject().put("name", prop("STRING", "Macro name.")), listOf("name")))
        .put(fn("list_macros", "List saved offline touch macros."))
        .put(fn("remember_note", "Save a short per-app memory note locally on-device (e.g. preferences, game server tips).", JSONObject().put("app", prop("STRING", "App or game name.")).put("note", prop("STRING", "Short note to remember.")), listOf("app", "note")))
        .put(fn("get_app_memory", "Recall saved local memory notes for an app or game.", JSONObject().put("app", prop("STRING", "App or game name.")), listOf("app")))
        .put(fn("get_motion_strip", "Send a 2x2 temporal Motion Strip (t-3, t-2, t-1, NOW) into the live video stream so you can see velocity, jumps, falling, and moving enemies in one frame!"))
        .put(fn("solve_match3_board", "Zero-API math Match-3 solver (Candy Crush, Royal Match, Bejeweled): returns top swaps ranked 5-match Color Bomb > L/T Wrapped > 4-match Striped > cascade!", JSONObject().put("rows", prop("INTEGER", "Board rows (default 9).")).put("cols", prop("INTEGER", "Board cols (default 9).")).put("left_nx", prop("NUMBER", "Board left 0..1")).put("top_ny", prop("NUMBER", "Board top 0..1")).put("right_nx", prop("NUMBER", "Board right 0..1")).put("bottom_ny", prop("NUMBER", "Board bottom 0..1"))))
        .put(fn("save_hud_region", "Pin an on-device HUD region (ocr for score/moves/timer, bar for HP/mana %) for zero-API live telemetry.", JSONObject().put("game", prop("STRING", "Game id.")).put("name", prop("STRING", "Region name e.g. hp, moves, score.")).put("left_nx", prop("NUMBER", "0..1")).put("top_ny", prop("NUMBER", "0..1")).put("right_nx", prop("NUMBER", "0..1")).put("bottom_ny", prop("NUMBER", "0..1")).put("mode", prop("STRING", "ocr or bar.")), listOf("game", "name", "left_nx", "top_ny", "right_nx", "bottom_ny")))
        .put(fn("read_hud_telemetry", "Read exact pinned HUD numbers & HP/mana bar % locally (zero API cost).", JSONObject().put("game", prop("STRING", "Game id."))))
        .put(fn("auto_map_game", "Auto-discover controls and HUD layout on ANY unknown game using OCR + Deep Planner.", JSONObject().put("game", prop("STRING", "Optional game name or package."))))
        .put(fn("analyze_death_replay", "Analyze the last 4 frames before a loss/death using Deep Planner and save ONE concrete lesson into local game memory!", JSONObject().put("game", prop("STRING", "Game id."))))
        .put(fn("multi_finger_game", "Simultaneous 3-finger human-like game gesture: thumbstick walk + smooth camera pan + optional action tap (e.g. jump).", JSONObject().put("joy_nx", prop("NUMBER", "Joystick center x.")).put("joy_ny", prop("NUMBER", "Joystick center y.")).put("dir_x", prop("NUMBER", "Push x (-0.18..+0.18).")).put("dir_y", prop("NUMBER", "Push y (-0.18..+0.18, neg=forward).")).put("look_from_nx", prop("NUMBER", "Look start x.")).put("look_from_ny", prop("NUMBER", "Look start y.")).put("look_dx", prop("NUMBER", "Look delta x.")).put("look_dy", prop("NUMBER", "Look delta y.")).put("tap_nx", prop("NUMBER", "Optional action tap x.")).put("tap_ny", prop("NUMBER", "Optional action tap y.")).put("durationMs", prop("INTEGER", "Gesture ms (default 520)."))))
        .put(fn("search_encrypted_memory", "Search AES-256-GCM encrypted on-device memory by app or keyword.", JSONObject().put("query", prop("STRING", "Search keyword."))))
        .put(fn("forget_app_memory", "Permanently wipe encrypted local memory notes for a specific app.", JSONObject().put("app", prop("STRING", "App name.")), listOf("app")))
        .put(fn("add_reflex_watcher", "Add a local <15ms zero-API HUD watcher rule (e.g. if hp lt 30 -> alert).", JSONObject().put("id", prop("STRING", "Rule id.")).put("region", prop("STRING", "Telemetry region name e.g. hp.")).put("operator", prop("STRING", "lt, gt, or contains.")).put("threshold", prop("STRING", "Threshold value.")).put("actionNote", prop("STRING", "Action/alert note.")), listOf("region", "operator", "threshold", "actionNote")))
        .put(fn("list_reflex_watchers", "List active local <15ms HUD reflex watcher rules."))
        .put(fn("get_cost_report", "Read estimated API token usage and spend across models."))
        .put(fn("get_audit_log", "Read recent permission-checked tool audit log entries."))
        .put(fn("get_timeline", "Read the last 20 visual before/after replay timeline steps."))
        .put(fn("start_demo_recording", "Start 'Watch Me Once' OCR-anchor workflow recording."))
        .put(fn("stop_demo_recording", "Stop recording and save OCR-anchor workflow into local macros.", JSONObject().put("name", prop("STRING", "Workflow name.")), listOf("name")))
        .put(fn("translate_screen", "OCR all visible text on screen and ask Deep Planner to translate it to targetLanguage.", JSONObject().put("targetLanguage", prop("STRING", "Target language e.g. English, Hindi, Japanese.")), listOf("targetLanguage")))
        .put(fn("run_qa_suite", "Verify a list of visible text assertions on screen and output a structured pass/fail QA report.", JSONObject().put("suite", prop("STRING", "Test suite name.")).put("expectedTexts", JSONObject().put("type", "ARRAY").put("description", "Visible text strings to assert.").put("items", prop("STRING", "Expected label."))), listOf("suite", "expectedTexts")))
        .put(fn("list_tool_packs", "List all 10 modular tool packs (100 extra tools: workspace, browser, files, text, hardware, creator, dev, productivity, driving, gaming)."))
        .put(fn("run_pack_tool", "Run any of the 100 modular pack tools by name and JSON args object (Bank-Safe locked, zero cheats, zero local LLMs).", JSONObject().put("tool", prop("STRING", "Exact pack tool name e.g. craft_recipe_lookup, create_note, word_stats, save_parking_spot.")).put("args", JSONObject().put("type", "OBJECT").put("description", "Tool arguments JSON object.")), listOf("tool")))
        .put(fn("stop_stream", "Stop the live LumenDesk stream cleanly."))
}
