package com.lumendesk.stream.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.lumendesk.stream.R
import com.lumendesk.stream.accessibility.LumenAccessibilityService
import com.lumendesk.stream.audio.PcmAudioEngine
import com.lumendesk.stream.capture.ScreenGridRenderer
import com.lumendesk.stream.data.ApiKeyPool
import com.lumendesk.stream.data.SettingsStore
import com.lumendesk.stream.data.StreamSettings
import com.lumendesk.stream.device.DeviceControlEngine
import com.lumendesk.stream.live.DeepPlannerClient
import com.lumendesk.stream.live.GeminiLiveClient
import com.lumendesk.stream.overlay.LumenRingOverlay
import com.lumendesk.stream.ui.ConnectionPhase
import com.lumendesk.stream.ui.MainActivity
import com.lumendesk.stream.ui.MsgRole
import com.lumendesk.stream.ui.StreamState
import com.lumendesk.stream.util.ScreenMetricsHelper
import com.lumendesk.stream.voice.WakeWordService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

class StreamForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.lumendesk.stream.START"
        const val ACTION_STOP = "com.lumendesk.stream.STOP"
        const val ACTION_STANDBY = "com.lumendesk.stream.STANDBY"
        const val ACTION_RESUME_WAKE = "com.lumendesk.stream.RESUME_WAKE"
        const val ACTION_SEND_TEXT = "com.lumendesk.stream.SEND_TEXT"
        const val ACTION_TOGGLE_MUTE = "com.lumendesk.stream.TOGGLE_MUTE"
        const val ACTION_SWITCH_KEY = "com.lumendesk.stream.SWITCH_KEY"
        const val ACTION_DEEP_PLAN = "com.lumendesk.stream.DEEP_PLAN"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_TEXT = "text"

        private const val CHANNEL_ID = "lumendesk_live_channel"
        private const val NOTIF_ID = 4201

        @Volatile
        private var activeInstance: StreamForegroundService? = null

        fun hasWarmProjection(): Boolean = activeInstance?.mediaProjection != null

        fun resumeFromWake(context: Context) {
            context.startService(Intent(context, StreamForegroundService::class.java).apply { action = ACTION_RESUME_WAKE })
        }

        fun sendText(context: Context, text: String) {
            activeInstance?.let {
                it.liveClient?.sendText(text)
                StreamState.addMessage(MsgRole.USER, text)
                return
            }
            context.startService(Intent(context, StreamForegroundService::class.java).apply {
                action = ACTION_SEND_TEXT
                putExtra(EXTRA_TEXT, text)
            })
        }

        fun applyLiveAudio(volume: Float, boost: Boolean) {
            activeInstance?.audioEngine?.applyOutputSettings(volume, boost)
        }

        fun toggleMute() { activeInstance?.toggleMuteInternal() }

        fun switchKey() { activeInstance?.rotateAndReconnectLive("Manual key switch") }

        fun runDeepPlan(goal: String) {
            activeInstance?.let { svc ->
                svc.scope.launch {
                    val res = svc.runPlanner(goal)
                    if (res.optBoolean("ok")) {
                        val plan = res.optString("plan")
                        val model = res.optString("model")
                        StreamState.addMessage(MsgRole.MODEL, "[$model] $plan")
                        svc.liveClient?.sendText("Deep Planner ($model) plan for '$goal': $plan")
                    } else {
                        StreamState.addMessage(MsgRole.ERROR, "Planner failed: ${res.optString("error")}")
                    }
                }
            }
        }

        fun stopStream(context: Context) {
            context.startService(Intent(context, StreamForegroundService::class.java).apply { action = ACTION_STOP })
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var displayManager: DisplayManager? = null
    private var lastDisplayW = 0
    private var lastDisplayH = 0

    @Volatile private var latestRawBitmap: Bitmap? = null
    private val bitmapLock = Any()
    private var lastSentThumb: IntArray? = null
    private var lastSentAtMs = 0L
    @Volatile private var forceNextFrame = true

    private var videoLoopJob: Job? = null
    private var audioEngine: PcmAudioEngine? = null
    private var liveClient: GeminiLiveClient? = null
    private val deepPlanner = DeepPlannerClient()
    private lateinit var deviceControl: DeviceControlEngine
    private var overlay: LumenRingOverlay? = null
    private var currentSettings = StreamSettings()
    @Volatile private var shuttingDown = false
    private var failoverAttempts = 0

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            val real = ScreenMetricsHelper.realSize(this@StreamForegroundService)
            if (mediaProjection != null && (real.widthPx != lastDisplayW || real.heightPx != lastDisplayH)) {
                recreateVirtualDisplay()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        deviceControl = DeviceControlEngine(this)
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { shutdownStream("Live stream stopped."); return START_NOT_STICKY }
            ACTION_STANDBY -> { enterStandby(); return START_STICKY }
            ACTION_RESUME_WAKE -> {
                currentSettings = SettingsStore(this).load()
                if (mediaProjection != null) {
                    val key = ApiKeyPool.currentHealthyKey()
                    if (key != null) {
                        overlay?.showRing()
                        overlay?.showFloatingPill(muted = false)
                        connectLiveWithKey(key)
                    }
                }
                return START_STICKY
            }
            ACTION_TOGGLE_MUTE -> { toggleMuteInternal(); return START_STICKY }
            ACTION_SWITCH_KEY -> { rotateAndReconnectLive("Manual key switch"); return START_STICKY }
            ACTION_DEEP_PLAN -> {
                runDeepPlan(intent.getStringExtra(EXTRA_TEXT).orEmpty().ifBlank { "Analyze screen and give best next step." })
                return START_STICKY
            }
            ACTION_SEND_TEXT -> {
                val txt = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                if (txt.isNotBlank()) {
                    liveClient?.sendText(txt)
                    StreamState.addMessage(MsgRole.USER, txt)
                }
                return START_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
                currentSettings = SettingsStore(this).load()
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    StreamState.setStatus(ConnectionPhase.ERROR, "Screen capture permission cancelled")
                    stopSelf()
                    return START_NOT_STICKY
                }
                WakeWordService.pauseForStream(this)
                startForegroundWithTypes(includeMic = currentSettings.micEnabled && currentSettings.modality == "AUDIO")
                startSession(resultCode, resultData)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithTypes(includeMic: Boolean) {
        val notif = buildNotification("LumenDesk 4.3 live — tap Stop to end")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (includeMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(NOTIF_ID, notif, types)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun startSession(resultCode: Int, data: Intent) {
        teardownResources()

        overlay = LumenRingOverlay(
            context = this,
            onStopClicked = { shutdownStream("Stopped from floating pill.") },
            onMuteClicked = { toggleMuteInternal() }
        )
        if (currentSettings.ringEnabled) {
            overlay?.showRing()
            StreamState.update { it.copy(isRingActive = true) }
        }
        overlay?.showFloatingPill(muted = false)

        if (!startMediaProjection(resultCode, data)) {
            shutdownStream("Could not start screen capture.")
            return
        }

        val audio = PcmAudioEngine { chunk, rms ->
            StreamState.update { it.copy(micLevel = rms.coerceIn(0f, 1f)) }
            liveClient?.sendAudioPcm16k(chunk)
        }.apply {
            applyOutputSettings(currentSettings.assistantVolume, currentSettings.loudnessBoost)
        }
        audioEngine = audio

        shuttingDown = false
        failoverAttempts = 0
        val firstKey = ApiKeyPool.currentHealthyKey()
        if (firstKey == null) {
            shutdownStream("No valid API keys in pool — add one in Settings.")
            return
        }
        connectLiveWithKey(firstKey)
    }

    private fun enterStandby() {
        videoLoopJob?.cancel(); videoLoopJob = null
        liveClient?.disconnect(); liveClient = null
        audioEngine?.stopAll()
        overlay?.hideRing()
        StreamState.setStatus(ConnectionPhase.IDLE, "Standby — say \"Hey Lumen\" to resume instantly")
        if (currentSettings.wakeWordEnabled) WakeWordService.resumeAfterStream(this)
    }

    private fun connectLiveWithKey(key: String) {
        val keyLabel = "${ApiKeyPool.activeDisplayIndex()}/${ApiKeyPool.size()}"
        val modelsLabel = if (currentSettings.plannerEnabled) {
            "${currentSettings.liveModel.substringAfterLast('/')} + ${currentSettings.plannerModel.substringAfterLast('/')}"
        } else currentSettings.liveModel.substringAfterLast('/')
        StreamState.update { it.copy(activeKeyLabel = keyLabel, activeModelsLabel = modelsLabel) }

        liveClient?.disconnect()
        liveClient = GeminiLiveClient(
            scope = scope,
            settings = currentSettings,
            apiKey = key,
            onAudioPcm24k = { pcm -> audioEngine?.playPcm24k(pcm) },
            onInterrupted = { audioEngine?.interruptPlayback() },
            onSetupComplete = {
                ApiKeyPool.markSuccess(key)
                failoverAttempts = 0
                val curLabel = "${ApiKeyPool.activeDisplayIndex()}/${ApiKeyPool.size()}"
                StreamState.update {
                    it.copy(
                        phase = ConnectionPhase.LIVE,
                        activeKeyLabel = curLabel,
                        statusText = "LIVE · ${currentSettings.captureProfile} · Key $curLabel · 34 tools",
                        framesSent = 0,
                        isMuted = false
                    )
                }
                StreamState.addMessage(
                    MsgRole.SYS,
                    if (currentSettings.minecraftPro) "Live (${currentSettings.captureProfile}) — Minecraft Pro + Volume/Brightness + ${currentSettings.plannerModel} ready!"
                    else "Live (${currentSettings.captureProfile}) — Pixel-Perfect SoM + Loud Audio + Device Control ready!"
                )
                if (currentSettings.modality == "AUDIO") {
                    audioEngine?.applyOutputSettings(currentSettings.assistantVolume, currentSettings.loudnessBoost)
                    audioEngine?.startPlayback()
                    if (currentSettings.micEnabled) audioEngine?.startMic()
                }
                startMotionGatedVideoLoop()
            },
            onToolCall = { name, args -> executeTool(name, args) },
            onClosed = { code, reason ->
                if (shuttingDown) return@GeminiLiveClient
                val isNormal = code == 1000 && reason.contains("stopped", ignoreCase = true)
                if (isNormal) {
                    StreamState.addMessage(MsgRole.SYS, reason)
                    shutdownStream(reason)
                    return@GeminiLiveClient
                }
                val rotatable = ApiKeyPool.markFailure(key, reason, wsCode = code, httpCode = if (code in 400..599) code else 0)
                if (rotatable && ApiKeyPool.size() > 1 && failoverAttempts < ApiKeyPool.size()) {
                    failoverAttempts += 1
                    val nextKey = ApiKeyPool.rotateNext()
                    if (nextKey != null && nextKey != key) {
                        val nextLabel = "${ApiKeyPool.activeDisplayIndex()}/${ApiKeyPool.size()}"
                        StreamState.addMessage(MsgRole.SYS, "Key ${ApiKeyPool.mask(key)} hit limit — switching to Key $nextLabel…")
                        scope.launch {
                            delay(900L)
                            if (!shuttingDown) connectLiveWithKey(nextKey)
                        }
                        return@GeminiLiveClient
                    }
                }
                StreamState.addMessage(MsgRole.ERROR, reason)
                shutdownStream(reason)
            }
        )
        liveClient?.connect()
    }

    private fun rotateAndReconnectLive(reason: String) {
        if (shuttingDown || ApiKeyPool.size() == 0) return
        val nextKey = ApiKeyPool.rotateNext() ?: return
        val label = "${ApiKeyPool.activeDisplayIndex()}/${ApiKeyPool.size()}"
        StreamState.addMessage(MsgRole.SYS, "$reason → Key $label (${ApiKeyPool.mask(nextKey)})")
        connectLiveWithKey(nextKey)
    }

    private fun startMediaProjection(resultCode: Int, data: Intent): Boolean {
        return try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = mpm.getMediaProjection(resultCode, data) ?: return false

            proj.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { shutdownStream("Screen capture ended.") }
            }, Handler(mainLooper))

            val ht = HandlerThread("lumendesk-capture").apply { start() }
            captureThread = ht
            captureHandler = Handler(ht.looper)
            mediaProjection = proj
            displayManager?.registerDisplayListener(displayListener, Handler(mainLooper))
            recreateVirtualDisplay()
            true
        } catch (t: Throwable) {
            StreamState.addMessage(MsgRole.ERROR, "Capture init failed: ${t.message}")
            false
        }
    }

    /** Rebuilds VirtualDisplay + ImageReader dynamically on EVERY rotation (fixes portrait/landscape mis-clicks!). */
    private fun recreateVirtualDisplay() {
        val proj = mediaProjection ?: return
        val h = captureHandler ?: return
        val real = ScreenMetricsHelper.realSize(this)
        lastDisplayW = real.widthPx
        lastDisplayH = real.heightPx

        // Supports true native / 4K panel capture capped to device max pixels (zero upscaling waste!)
        val targetLongEdge = when (currentSettings.captureProfile) {
            "native4k" -> max(real.widthPx, real.heightPx).coerceAtMost(3840)
            "1440p" -> 1440
            "1080p" -> 1080
            else -> 720
        }
        val scale = (targetLongEdge.toFloat() / max(real.widthPx, real.heightPx).toFloat()).coerceAtMost(1f)
        val capW = (real.widthPx * scale).roundToInt().coerceAtLeast(2)
        val capH = (real.heightPx * scale).roundToInt().coerceAtLeast(2)

        try { virtualDisplay?.release() } catch (_: Throwable) {}
        try { imageReader?.close() } catch (_: Throwable) {}

        val reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 3)
        reader.setOnImageAvailableListener({ ir ->
            val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = img.planes[0]
                val buf = plane.buffer
                buf.rewind()
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * capW
                val paddedW = capW + rowPadding / pixelStride
                val padded = Bitmap.createBitmap(paddedW, capH, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(buf)
                val clean = if (rowPadding > 0) {
                    val cropped = Bitmap.createBitmap(padded, 0, 0, capW, capH)
                    padded.recycle()
                    cropped
                } else padded
                synchronized(bitmapLock) {
                    latestRawBitmap?.recycle()
                    latestRawBitmap = clean
                }
            } catch (_: Throwable) {
            } finally {
                img.close()
            }
        }, h)

        virtualDisplay = proj.createVirtualDisplay(
            "LumenDeskStream4K",
            capW, capH, real.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, h
        )
        imageReader = reader
        forceNextFrame = true
    }

    private fun snapshotBitmap(): Bitmap? = synchronized(bitmapLock) {
        val b = latestRawBitmap ?: return@synchronized null
        if (b.isRecycled) null else b.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun downscaleForAiStream(src: Bitmap, maxEdge: Int = 1080): Bitmap {
        val longEdge = max(src.width, src.height)
        if (longEdge <= maxEdge) return src
        val ratio = maxEdge.toFloat() / longEdge
        return Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).roundToInt().coerceAtLeast(2),
            (src.height * ratio).roundToInt().coerceAtLeast(2),
            true
        )
    }

    private fun snapshotThumb(): IntArray? {
        val snap = snapshotBitmap() ?: return null
        return try { ScreenGridRenderer.extractLumaThumb(snap) } finally { snap.recycle() }
    }

    private fun startMotionGatedVideoLoop() {
        videoLoopJob?.cancel()
        lastSentThumb = null
        lastSentAtMs = 0L
        forceNextFrame = true
        videoLoopJob = scope.launch {
            val intervalMs = (1000f / currentSettings.fps.coerceIn(0.5f, 2f)).toLong()
            while (isActive && liveClient?.isReady() == true) {
                val raw = snapshotBitmap()
                if (raw != null) {
                    val streamBmp = downscaleForAiStream(raw, 1080)
                    try {
                        val now = System.currentTimeMillis()
                        val thumb = ScreenGridRenderer.extractLumaThumb(streamBmp)
                        val diff = ScreenGridRenderer.diffPct(lastSentThumb, thumb)
                        val heartbeatDue = (now - lastSentAtMs) >= 4200L
                        if (forceNextFrame || heartbeatDue || diff >= 1.2f) {
                            val marks = if (currentSettings.somEnabled) {
                                LumenAccessibilityService.instance?.collectUiMarks(60) ?: emptyList()
                            } else emptyList()
                            val rendered = ScreenGridRenderer.render(
                                source = streamBmp,
                                drawGrid = currentSettings.gridEnabled,
                                marks = marks
                            )
                            val jpeg = ScreenGridRenderer.encodeJpeg(rendered, currentSettings.jpegQuality)
                            rendered.recycle()
                            liveClient?.sendVideoJpeg(jpeg)
                            lastSentThumb = thumb
                            lastSentAtMs = now
                            forceNextFrame = false
                            StreamState.update { it.copy(framesSent = it.framesSent + 1) }
                        }
                    } finally {
                        if (streamBmp != raw) streamBmp.recycle()
                        raw.recycle()
                    }
                }
                delay(intervalMs)
            }
        }
    }

    private fun verifyAfterClick(beforeThumb: IntArray?, nx: Float, ny: Float, pxX: Int, pxY: Int, label: String): Float {
        val raw = snapshotBitmap() ?: return 0f
        val bmp = downscaleForAiStream(raw, 1080)
        return try {
            val afterThumb = ScreenGridRenderer.extractLumaThumb(bmp)
            val changed = ScreenGridRenderer.diffPct(beforeThumb, afterThumb)
            val marks = if (currentSettings.somEnabled) {
                LumenAccessibilityService.instance?.collectUiMarks(60) ?: emptyList()
            } else emptyList()
            val marked = ScreenGridRenderer.render(
                source = bmp,
                drawGrid = currentSettings.gridEnabled,
                marks = marks,
                markerNx = nx,
                markerNy = ny,
                markerLabel = "$label Δ${String.format(Locale.US, "%.1f", changed)}%"
            )
            val jpeg = ScreenGridRenderer.encodeJpeg(marked, currentSettings.jpegQuality)
            marked.recycle()
            liveClient?.sendVideoJpeg(jpeg)
            lastSentThumb = afterThumb
            lastSentAtMs = System.currentTimeMillis()
            forceNextFrame = true
            StreamState.update {
                it.copy(
                    framesSent = it.framesSent + 1,
                    lastTapInfo = "$label ($pxX,$pxY) Δ${String.format(Locale.US, "%.1f", changed)}%"
                )
            }
            ((changed * 10f).roundToInt()) / 10f
        } finally {
            if (bmp != raw) bmp.recycle()
            raw.recycle()
        }
    }

    private fun runPlanner(goal: String): JSONObject {
        if (!currentSettings.plannerEnabled) return JSONObject().put("ok", false).put("error", "Deep Planner disabled in Settings.")
        overlay?.setStatusBadge("Thinking…")
        val raw = snapshotBitmap()
        val jpeg = if (raw != null) {
            val bmp = downscaleForAiStream(raw, 1440)
            try {
                val marks = LumenAccessibilityService.instance?.collectUiMarks(60) ?: emptyList()
                val rendered = ScreenGridRenderer.render(bmp, drawGrid = currentSettings.gridEnabled, marks = marks)
                val out = ScreenGridRenderer.encodeJpeg(rendered, 82)
                rendered.recycle()
                out
            } finally {
                if (bmp != raw) bmp.recycle()
                raw.recycle()
            }
        } else null
        val marksJson = LumenAccessibilityService.instance?.getScreenStateJson()?.toString() ?: "{}"
        return deepPlanner.analyzeAndPlan(currentSettings.plannerModel, goal, jpeg, marksJson)
    }

    private suspend fun executeTool(name: String, args: JSONObject): JSONObject {
        val a11y = LumenAccessibilityService.instance
        forceNextFrame = true
        return when (name) {
            // System & Device ("do everything" — zero Accessibility required!)
            "set_volume" -> deviceControl.setVolume(
                stream = args.optString("stream", "media"),
                levelPct = if (args.has("levelPct")) args.optInt("levelPct") else null,
                deltaPct = if (args.has("deltaPct")) args.optInt("deltaPct") else null
            )
            "set_brightness" -> deviceControl.setBrightness(
                levelPct = if (args.has("levelPct")) args.optInt("levelPct") else null,
                deltaPct = if (args.has("deltaPct")) args.optInt("deltaPct") else null
            )
            "set_flashlight" -> deviceControl.setFlashlight(args.optBoolean("on", true))
            "media_control" -> deviceControl.mediaControl(args.optString("action", "play_pause"))
            "open_settings_panel" -> deviceControl.openSettingsPanel(args.optString("panel", "wifi"))
            "set_timer" -> deviceControl.setTimer(args.optInt("seconds", 60), args.optString("label", "LumenDesk Timer"))
            "set_alarm" -> deviceControl.setAlarm(args.optInt("hour", 7), args.optInt("minute", 0), args.optString("label", "LumenDesk Alarm"))
            "open_url" -> deviceControl.openUrl(args.optString("url"))
            "dial_number" -> deviceControl.dialNumber(args.optString("phone"))
            "device_status" -> deviceControl.deviceStatus()
            "stop_stream" -> { shutdownStream("Stopped by AI request."); JSONObject().put("ok", true) }
            "deep_think_plan" -> runPlanner(args.optString("goal", "Analyze screen and give exact next clicks."))
            "wait" -> {
                val ms = args.optLong("ms", 400L).coerceIn(50L, 4000L)
                delay(ms)
                JSONObject().put("ok", true).put("waitedMs", ms)
            }
            "set_ring" -> {
                val on = args.optBoolean("on", true)
                if (on) overlay?.showRing() else overlay?.hideRing()
                StreamState.update { it.copy(isRingActive = on) }
                JSONObject().put("ok", true).put("ringOn", on)
            }
            "zoom_crop" -> {
                val nx = args.optDouble("nx", 0.5).toFloat()
                val ny = args.optDouble("ny", 0.5).toFloat()
                val frac = args.optDouble("cropFraction", 0.22).toFloat()
                // Uses FULL native-panel (up to 4K!) raw bitmap for razor-sharp zoom detail!
                val snap = snapshotBitmap() ?: return JSONObject().put("ok", false).put("error", "No screen frame yet")
                try {
                    overlay?.setStatusBadge("Zoom-Verify")
                    val crop = ScreenGridRenderer.zoomCrop(snap, nx, ny, frac, outSize = 540)
                    val jpeg = ScreenGridRenderer.encodeJpeg(crop, 88)
                    crop.recycle()
                    liveClient?.sendVideoJpeg(jpeg)
                    StreamState.update { it.copy(framesSent = it.framesSent + 1) }
                    JSONObject().put("ok", true).put("nx", nx).put("ny", ny).put("nativeResolution", "${snap.width}x${snap.height}")
                } finally {
                    snap.recycle()
                }
            }
            "batch_actions" -> {
                val steps = args.optJSONArray("steps") ?: JSONArray()
                val results = JSONArray()
                for (i in 0 until steps.length().coerceAtMost(14)) {
                    val step = steps.optJSONObject(i) ?: continue
                    val t = step.optString("tool")
                    if (t.isNotEmpty() && t != "batch_actions") {
                        results.put(executeTool(t, step))
                        delay(120L)
                    }
                }
                JSONObject().put("ok", true).put("stepsRun", results.length()).put("results", results)
            }
            else -> {
                if (a11y == null) {
                    return JSONObject().put("ok", false).put("error", "Enable Accessibility Service for LumenDesk in Android Settings first.")
                }
                when (name) {
                    "get_screen_state" -> a11y.getScreenStateJson()
                    "click_mark" -> {
                        val id = args.optInt("id", -1)
                        val before = snapshotThumb()
                        val res = a11y.clickMark(id)
                        if (res.optBoolean("ok")) {
                            val pxX = res.optInt("xPx"); val pxY = res.optInt("yPx")
                            val nx = res.optDouble("nx", 0.5).toFloat(); val ny = res.optDouble("ny", 0.5).toFloat()
                            if (currentSettings.ripplesEnabled) overlay?.showTapRipple(pxX, pxY, "Tap #$id")
                            delay(280L)
                            val diff = verifyAfterClick(before, nx, ny, pxX, pxY, "#$id")
                            res.put("changedPct", diff).put("uiChanged", diff >= 0.7f)
                        }
                        res
                    }
                    "click_node" -> {
                        val before = snapshotThumb()
                        val res = a11y.clickNodeByText(args.optString("query"))
                        if (res.optBoolean("ok")) {
                            val pxX = res.optInt("xPx"); val pxY = res.optInt("yPx")
                            val nx = res.optDouble("nx", 0.5).toFloat(); val ny = res.optDouble("ny", 0.5).toFloat()
                            if (currentSettings.ripplesEnabled) overlay?.showTapRipple(pxX, pxY, "Click node")
                            delay(280L)
                            val diff = verifyAfterClick(before, nx, ny, pxX, pxY, "NODE")
                            res.put("changedPct", diff).put("uiChanged", diff >= 0.7f)
                        }
                        res
                    }
                    "tap" -> {
                        val nx = args.optDouble("nx", 0.5).toFloat().coerceIn(0f, 1f)
                        val ny = args.optDouble("ny", 0.5).toFloat().coerceIn(0f, 1f)
                        val before = snapshotThumb()
                        val (ok, pxX, pxY) = a11y.tapNormalized(nx, ny, 1, 68L)
                        if (currentSettings.ripplesEnabled) overlay?.showTapRipple(pxX, pxY, "Tap")
                        delay(280L)
                        val diff = verifyAfterClick(before, nx, ny, pxX, pxY, "TAP")
                        JSONObject().put("ok", ok).put("nx", nx).put("ny", ny).put("xPx", pxX).put("yPx", pxY).put("changedPct", diff).put("uiChanged", diff >= 0.7f)
                    }
                    "double_tap" -> {
                        val nx = args.optDouble("nx", 0.5).toFloat().coerceIn(0f, 1f)
                        val ny = args.optDouble("ny", 0.5).toFloat().coerceIn(0f, 1f)
                        val before = snapshotThumb()
                        val (ok, pxX, pxY) = a11y.tapNormalized(nx, ny, 2, 60L)
                        if (currentSettings.ripplesEnabled) overlay?.showTapRipple(pxX, pxY, "2× Tap")
                        delay(280L)
                        val diff = verifyAfterClick(before, nx, ny, pxX, pxY, "2×")
                        JSONObject().put("ok", ok).put("nx", nx).put("ny", ny).put("xPx", pxX).put("yPx", pxY).put("changedPct", diff).put("uiChanged", diff >= 0.7f)
                    }
                    "rapid_tap" -> {
                        val nx = args.optDouble("nx", 0.5).toFloat().coerceIn(0f, 1f)
                        val ny = args.optDouble("ny", 0.5).toFloat().coerceIn(0f, 1f)
                        val cnt = args.optInt("count", 5)
                        val iv = args.optLong("intervalMs", 70L)
                        overlay?.setStatusBadge("Tap ×$cnt")
                        val (ok, pxX, pxY) = a11y.rapidTap(nx, ny, cnt, iv)
                        if (currentSettings.ripplesEnabled) overlay?.showTapRipple(pxX, pxY, "×$cnt")
                        JSONObject().put("ok", ok).put("count", cnt).put("xPx", pxX).put("yPx", pxY)
                    }
                    "long_press" -> {
                        val nx = args.optDouble("nx", 0.5).toFloat().coerceIn(0f, 1f)
                        val ny = args.optDouble("ny", 0.5).toFloat().coerceIn(0f, 1f)
                        val dur = args.optLong("durationMs", 700L)
                        overlay?.setStatusBadge("Hold ${dur}ms")
                        val (ok, pxX, pxY) = a11y.longPress(nx, ny, dur)
                        if (currentSettings.ripplesEnabled) overlay?.showTapRipple(pxX, pxY, "Hold")
                        JSONObject().put("ok", ok).put("xPx", pxX).put("yPx", pxY).put("durationMs", dur)
                    }
                    "swipe" -> {
                        overlay?.setStatusBadge("Swiping")
                        val ok = a11y.swipe(
                            args.optDouble("from_nx", 0.5).toFloat(),
                            args.optDouble("from_ny", 0.7).toFloat(),
                            args.optDouble("to_nx", 0.5).toFloat(),
                            args.optDouble("to_ny", 0.3).toFloat(),
                            args.optLong("durationMs", 320L)
                        )
                        JSONObject().put("ok", ok)
                    }
                    "pinch" -> {
                        overlay?.setStatusBadge(if (args.optBoolean("zoomIn", true)) "Zoom In" else "Zoom Out")
                        JSONObject().put("ok", a11y.pinch(args.optDouble("center_nx", 0.5).toFloat(), args.optDouble("center_ny", 0.5).toFloat(), args.optBoolean("zoomIn", true)))
                    }
                    "multi_touch_move" -> {
                        overlay?.setStatusBadge("Multi-Touch")
                        val ok = a11y.multiTouchMove(
                            args.optDouble("f1_from_nx", 0.18).toFloat(), args.optDouble("f1_from_ny", 0.72).toFloat(),
                            args.optDouble("f1_to_nx", 0.18).toFloat(), args.optDouble("f1_to_ny", 0.52).toFloat(),
                            args.optDouble("f2_from_nx", 0.65).toFloat(), args.optDouble("f2_from_ny", 0.50).toFloat(),
                            args.optDouble("f2_to_nx", 0.80).toFloat(), args.optDouble("f2_to_ny", 0.50).toFloat(),
                            args.optLong("durationMs", 450L)
                        )
                        JSONObject().put("ok", ok)
                    }
                    "scroll" -> {
                        val dir = args.optString("direction", "down")
                        overlay?.setStatusBadge("Scroll $dir")
                        JSONObject().put("ok", a11y.scroll(dir))
                    }
                    "scroll_until_found" -> {
                        overlay?.setStatusBadge("Searching…")
                        a11y.scrollUntilFound(args.optString("query"), args.optInt("maxScrolls", 6), args.optString("direction", "down"))
                    }
                    "wait_for_text" -> a11y.waitForText(args.optString("query"), args.optLong("timeoutMs", 5000L))
                    "type_text" -> {
                        val txt = args.optString("text")
                        overlay?.setStatusBadge("Typing")
                        val ok = a11y.typeTextLive(txt, delayMs = if (currentSettings.showTypingHud) currentSettings.typingSpeedMs else 0) { soFar, ch ->
                            if (currentSettings.showTypingHud) overlay?.showTypingKey(soFar, ch)
                        }
                        if (currentSettings.showTypingHud) overlay?.showTypingKey(txt, "")
                        JSONObject().put("ok", ok).put("length", txt.length)
                    }
                    "global_action" -> JSONObject().put("ok", a11y.performNav(args.optString("action")))
                    "open_app" -> {
                        val nm = args.optString("name")
                        overlay?.setStatusBadge("Open $nm")
                        a11y.openAppByName(nm)
                    }
                    "copy_text" -> { a11y.copyToClipboard(args.optString("text")); JSONObject().put("ok", true) }
                    "minecraft_command" -> {
                        val rawCmd = args.optString("command").trim()
                        val cmd = if (rawCmd.startsWith("/")) rawCmd else "/$rawCmd"
                        a11y.copyToClipboard(cmd)
                        val opened = a11y.clickNodeByText("Chat").optBoolean("ok")
                        delay(220L)
                        val typed = a11y.typeTextLive(cmd, delayMs = 20) { soFar, ch ->
                            if (currentSettings.showTypingHud) overlay?.showTypingKey(soFar, ch)
                        }
                        delay(180L)
                        val sent = if (typed) a11y.clickNodeByText("Send").optBoolean("ok") else false
                        JSONObject().put("ok", sent || typed || opened).put("command", cmd).put("sent", sent)
                    }
                    else -> JSONObject().put("ok", false).put("error", "Unknown tool: $name")
                }
            }
        }
    }

    private fun toggleMuteInternal() {
        val next = !(audioEngine?.isMuted ?: false)
        audioEngine?.isMuted = next
        overlay?.updateMuteState(next)
        StreamState.update { it.copy(isMuted = next) }
    }

    private fun teardownResources() {
        videoLoopJob?.cancel(); videoLoopJob = null
        liveClient?.disconnect(); liveClient = null
        audioEngine?.stopAll(); audioEngine = null
        overlay?.hideAll(); overlay = null
        try { displayManager?.unregisterDisplayListener(displayListener) } catch (_: Throwable) {}
        try { virtualDisplay?.release() } catch (_: Throwable) {}
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Throwable) {}
        imageReader = null
        try { mediaProjection?.stop() } catch (_: Throwable) {}
        mediaProjection = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        synchronized(bitmapLock) {
            latestRawBitmap?.recycle()
            latestRawBitmap = null
        }
        StreamState.update { it.copy(isRingActive = false, micLevel = 0f, isMuted = false) }
    }

    private fun shutdownStream(status: String) {
        shuttingDown = true
        teardownResources()
        StreamState.setStatus(ConnectionPhase.IDLE, status)
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (currentSettings.wakeWordEnabled) WakeWordService.resumeAfterStream(this)
        stopSelf()
    }

    override fun onDestroy() {
        teardownResources()
        scope.cancel()
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "LumenDesk Stream", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun buildNotification(text: String): Notification {
        val openPi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stopPi = PendingIntent.getService(this, 1, Intent(this, StreamForegroundService::class.java).apply { action = ACTION_STOP }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lumendesk_mark)
            .setContentTitle("LumenDesk Stream 4.3")
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(0, "Stop", stopPi)
            .build()
    }
}
