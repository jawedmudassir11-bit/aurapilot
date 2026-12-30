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
import com.lumendesk.stream.automation.DemoAndQaEngine
import com.lumendesk.stream.capture.MotionStripBuffer
import com.lumendesk.stream.capture.ScreenGridRenderer
import com.lumendesk.stream.data.ApiKeyPool
import com.lumendesk.stream.data.EncryptedMemoryStore
import com.lumendesk.stream.data.MacroAndMemoryStore
import com.lumendesk.stream.data.SettingsStore
import com.lumendesk.stream.data.StreamSettings
import com.lumendesk.stream.device.DeviceControlEngine
import com.lumendesk.stream.device.ThermalBatteryGuard
import com.lumendesk.stream.gaming.GameCalibrationStore
import com.lumendesk.stream.gaming.GameProfiles
import com.lumendesk.stream.gaming.HudTelemetryReader
import com.lumendesk.stream.gaming.Match3Solver
import com.lumendesk.stream.gaming.ReflexWatcherEngine
import com.lumendesk.stream.gaming.UniversalGameEngine
import com.lumendesk.stream.security.CostAndScopeEngine
import com.lumendesk.stream.security.PermissionScope
import com.lumendesk.stream.security.SafetyGateAndTimeline
import com.lumendesk.stream.live.DeepPlannerClient
import com.lumendesk.stream.live.GeminiLiveClient
import com.lumendesk.stream.notifications.LumenNotificationService
import com.lumendesk.stream.ocr.OfflineOcrEngine
import com.lumendesk.stream.overlay.LumenRingOverlay
import com.lumendesk.stream.packs.ToolPacksEngine
import com.lumendesk.stream.privacy.BankSafeManager
import com.lumendesk.stream.privacy.PrivacyShield
import com.lumendesk.stream.sync.PhoneSyncServer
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
        const val ACTION_START_DRIVING = "com.lumendesk.stream.START_DRIVING"
        const val ACTION_EXIT_DRIVING = "com.lumendesk.stream.EXIT_DRIVING"
        const val ACTION_BANK_PAUSE = "com.lumendesk.stream.BANK_PAUSE"
        const val ACTION_STOP = "com.lumendesk.stream.STOP"
        const val ACTION_STANDBY = "com.lumendesk.stream.STANDBY"
        const val ACTION_RESUME_WAKE = "com.lumendesk.stream.RESUME_WAKE"
        const val ACTION_SEND_TEXT = "com.lumendesk.stream.SEND_TEXT"
        const val ACTION_TOGGLE_MUTE = "com.lumendesk.stream.TOGGLE_MUTE"
        const val ACTION_INTERRUPT = "com.lumendesk.stream.INTERRUPT"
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

        fun applyLiveAudio(
            volume: Float,
            boost: Boolean,
            echoGuard: Boolean = true,
            hardwareAecMode: Boolean = true,
            allowVoiceInterrupt: Boolean = true
        ) {
            activeInstance?.audioEngine?.applyOutputSettings(volume, boost, echoGuard, hardwareAecMode, allowVoiceInterrupt)
        }

        fun toggleMute() { activeInstance?.toggleMuteInternal() }

        fun interruptNow() { activeInstance?.interruptInternal() }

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

        /** Hard Zero-Trace shutdown for banking/UPI: kills MediaProjection, overlays, PhoneSync & RAM bitmaps without restarting wake mic! */
        fun fullBankShutdown(context: Context) {
            activeInstance?.let { svc ->
                svc.shuttingDown = true
                svc.teardownResources()
                StreamState.setStatus(ConnectionPhase.IDLE, "Bank Safe — capture, overlay & mic stopped.")
                svc.stopForeground(STOP_FOREGROUND_REMOVE)
                svc.stopSelf()
                return
            }
            try { context.stopService(Intent(context, StreamForegroundService::class.java)) } catch (_: Throwable) {}
        }

        fun startDriving(context: Context) {
            val i = Intent(context, StreamForegroundService::class.java).apply { action = ACTION_START_DRIVING }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(i)
            else context.startService(i)
        }

        fun exitDriving(context: Context) {
            activeInstance?.let {
                if (it.drivingAudioOnly) it.shutdownStream("Exited Driving Mode.")
                else it.setDrivingFlag(false)
                return
            }
            StreamState.update { it.copy(drivingMode = false, drivingAudioOnly = false) }
        }

        fun answerCall(context: Context): JSONObject {
            val dc = activeInstance?.deviceControl ?: DeviceControlEngine(context)
            return dc.answerCall()
        }

        fun endCall(context: Context): JSONObject {
            val dc = activeInstance?.deviceControl ?: DeviceControlEngine(context)
            return dc.endCall()
        }

        fun toggleSpeaker(context: Context): JSONObject {
            val next = !StreamState.state.value.speakerOn
            val dc = activeInstance?.deviceControl ?: DeviceControlEngine(context)
            val res = dc.setSpeakerphone(next)
            if (res.optBoolean("ok")) StreamState.update { it.copy(speakerOn = next) }
            return res
        }

        fun navigate(context: Context, destination: String): JSONObject {
            val dc = activeInstance?.deviceControl ?: DeviceControlEngine(context)
            return dc.navigateTo(destination)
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
    private lateinit var macroStore: MacroAndMemoryStore
    private lateinit var encMemory: EncryptedMemoryStore
    private lateinit var gameCalStore: GameCalibrationStore
    private lateinit var hudReader: HudTelemetryReader
    private val motionBuffer = MotionStripBuffer(5)
    private var phoneSyncServer: PhoneSyncServer? = null
    private var overlay: LumenRingOverlay? = null
    private var currentSettings = StreamSettings()
    @Volatile private var shuttingDown = false
    @Volatile private var drivingActive = false
    @Volatile private var drivingAudioOnly = false
    private var failoverAttempts = 0
    private var consecutiveMisses = 0
    private var privacyBlockedNow = false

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
        macroStore = MacroAndMemoryStore(this)
        encMemory = EncryptedMemoryStore(this)
        gameCalStore = GameCalibrationStore(this)
        hudReader = HudTelemetryReader(this)
        phoneSyncServer = PhoneSyncServer(this) { StreamState.state.value.latestPreviewJpeg }
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        scope.launch { PrivacyShield.refreshRegionalBankPackages(this@StreamForegroundService) }
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { shutdownStream("Live stream stopped."); return START_NOT_STICKY }
            ACTION_BANK_PAUSE -> {
                BankSafeManager.triggerZeroTraceShutdown(this)
                return START_NOT_STICKY
            }
            ACTION_EXIT_DRIVING -> {
                if (drivingAudioOnly) shutdownStream("Exited Driving Mode.")
                else setDrivingFlag(false)
                return START_NOT_STICKY
            }
            ACTION_START_DRIVING -> {
                currentSettings = SettingsStore(this).load()
                WakeWordService.pauseForStream(this)
                startForegroundMicOnly("Hands-Free Driving Mode — tap Stop to end")
                startDrivingSession()
                return START_STICKY
            }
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
            ACTION_INTERRUPT -> { interruptInternal(); return START_STICKY }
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
        val notif = buildNotification("LumenDesk 6.3 — tap Stop to end")
        val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
            this, android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                if (includeMic && hasMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(NOTIF_ID, notif, types)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (t: Throwable) {
            StreamState.addMessage(MsgRole.ERROR, "Service start warning: ${t.message}")
            try { startForeground(NOTIF_ID, notif) } catch (_: Throwable) {}
        }
    }

    private fun startForegroundMicOnly(text: String) {
        val notif = buildNotification(text)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (t: Throwable) {
            StreamState.addMessage(MsgRole.ERROR, "Driving service warning: ${t.message}")
            try { startForeground(NOTIF_ID, notif) } catch (_: Throwable) {}
        }
    }

    private fun setDrivingFlag(on: Boolean) {
        drivingActive = on
        StreamState.update { it.copy(drivingMode = on, drivingAudioOnly = if (on) drivingAudioOnly else false) }
        if (on && currentSettings.drivingAnnounceNotifs) {
            LumenNotificationService.onDrivingNotification = { summary ->
                if (drivingActive && liveClient?.isReady() == true) {
                    liveClient?.sendText("[INCOMING ALERT — read briefly to driver]: $summary")
                    StreamState.addMessage(MsgRole.SYS, "Alert: $summary")
                }
            }
        } else {
            LumenNotificationService.onDrivingNotification = null
        }
    }

    private fun startDrivingSession() {
        teardownResources()
        drivingAudioOnly = true
        setDrivingFlag(true)

        val audio = PcmAudioEngine(
            context = applicationContext,
            onMicChunk = { chunk, rms ->
                StreamState.update { it.copy(micLevel = rms.coerceIn(0f, 1f)) }
                liveClient?.sendAudioPcm16k(chunk)
            },
            onUserBargeIn = {
                StreamState.resetTurnBubbles()
                StreamState.addMessage(MsgRole.SYS, "Interrupted — listening…")
            }
        ).apply {
            applyOutputSettings(
                currentSettings.assistantVolume,
                currentSettings.loudnessBoost,
                currentSettings.echoGuardEnabled,
                currentSettings.hardwareAecMode,
                currentSettings.allowVoiceInterrupt
            )
        }
        audioEngine = audio

        shuttingDown = false
        failoverAttempts = 0
        val firstKey = ApiKeyPool.currentHealthyKey()
        if (firstKey == null) {
            shutdownStream("No valid API keys in pool — add one in Settings.")
            return
        }
        StreamState.addMessage(MsgRole.SYS, "Hands-Free Driving Mode active (voice-only, zero screen capture heat). Say 'Navigate to...', 'Answer call', or 'Exit driving mode'.")
        connectLiveWithKey(firstKey)
    }

    private fun startSession(resultCode: Int, data: Intent) {
        teardownResources()

        overlay = LumenRingOverlay(
            context = this,
            onStopClicked = { shutdownStream("Stopped from floating pill.") },
            onMuteClicked = { toggleMuteInternal() },
            onInterruptClicked = { interruptInternal() }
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

        val audio = PcmAudioEngine(
            context = applicationContext,
            onMicChunk = { chunk, rms ->
                StreamState.update { it.copy(micLevel = rms.coerceIn(0f, 1f)) }
                liveClient?.sendAudioPcm16k(chunk)
            },
            onUserBargeIn = {
                StreamState.resetTurnBubbles()
                StreamState.addMessage(MsgRole.SYS, "Interrupted — listening…")
            }
        ).apply {
            applyOutputSettings(
                currentSettings.assistantVolume,
                currentSettings.loudnessBoost,
                currentSettings.echoGuardEnabled,
                currentSettings.hardwareAecMode,
                currentSettings.allowVoiceInterrupt
            )
        }
        audioEngine = audio

        shuttingDown = false
        failoverAttempts = 0
        val firstKey = ApiKeyPool.currentHealthyKey()
        if (firstKey == null) {
            shutdownStream("No valid API keys in pool — add one in Settings.")
            return
        }
        if (currentSettings.phoneSyncEnabled) phoneSyncServer?.start(47922) else phoneSyncServer?.stop()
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
            drivingMode = drivingActive,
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
                        statusText = if (drivingActive) "DRIVING · Voice-Only · Key $curLabel" else "LIVE · ${currentSettings.captureProfile} · Key $curLabel · 72 tools",
                        framesSent = 0,
                        isMuted = false
                    )
                }
                StreamState.addMessage(
                    MsgRole.SYS,
                    when {
                        drivingActive -> "Driving Mode live — eyes on the road! Ask to answer/end calls, navigate, read messages, or control music."
                        currentSettings.minecraftPro -> "Live (${currentSettings.captureProfile}) — Minecraft Pro + Volume/Brightness + ${currentSettings.plannerModel} ready!"
                        else -> "Live (${currentSettings.captureProfile}) — 74 schemas (172 reachable actions), Bank-Safe Fortress, Driving Mode 6.3 & Pixel-Perfect SoM ready!"
                    }
                )
                if (currentSettings.modality == "AUDIO" || drivingActive) {
                    audioEngine?.applyOutputSettings(
                        currentSettings.assistantVolume,
                        currentSettings.loudnessBoost,
                        currentSettings.echoGuardEnabled,
                        currentSettings.hardwareAecMode,
                        currentSettings.allowVoiceInterrupt
                    )
                    audioEngine?.startPlayback()
                    if (currentSettings.micEnabled || drivingActive) audioEngine?.startMic()
                }
                if (!(drivingActive && (drivingAudioOnly || currentSettings.drivingPauseVideo))) {
                    startMotionGatedVideoLoop()
                }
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
                override fun onCapturedContentResize(width: Int, height: Int) {
                    // Android 14/15: prevent black-bar letterboxing on rotation / split-screen / full-screen games!
                    val real = ScreenMetricsHelper.realSize(this@StreamForegroundService)
                    if (mediaProjection != null && (real.widthPx != lastDisplayW || real.heightPx != lastDisplayH)) {
                        recreateVirtualDisplay()
                    }
                }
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

        val reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2)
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

    private fun snapshotBitmap(): Bitmap? {
        val fg = LumenAccessibilityService.instance?.foregroundPackage().orEmpty()
        if (fg.isNotEmpty() && PrivacyShield.isBankingOrPaymentPackage(fg)) return null
        return synchronized(bitmapLock) {
            val b = latestRawBitmap ?: return@synchronized null
            if (b.isRecycled) null else b.copy(Bitmap.Config.ARGB_8888, false)
        }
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
            while (isActive && liveClient?.isReady() == true) {
                val fgPkg = LumenAccessibilityService.instance?.foregroundPackage().orEmpty()
                val customKw = currentSettings.customPrivacyKeywords.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                // Hard banking/UPI lock is ALWAYS active regardless of Privacy Shield checkbox!
                val isBanking = PrivacyShield.isBankingOrPaymentPackage(fgPkg, customKw)
                val isSensitive = isBanking || (currentSettings.privacyShieldEnabled && PrivacyShield.isSensitivePackage(fgPkg, customKw))
                if (isSensitive) {
                    if (!privacyBlockedNow) {
                        privacyBlockedNow = true
                        overlay?.hideRing()
                        overlay?.setStatusBadge(if (isBanking) "Bank Lock" else "Privacy Shield")
                        StreamState.update { it.copy(privacyShieldActive = true, isRingActive = false) }
                        StreamState.addMessage(MsgRole.SYS, if (isBanking) "Bank Lock active — screen capture & controls blocked ($fgPkg)." else "Privacy Shield paused screen frames for sensitive app ($fgPkg).")
                        if (isBanking && currentSettings.autoDisableA11yForBanking) {
                            BankSafeManager.triggerZeroTraceShutdown(this@StreamForegroundService, fgPkg)
                            break
                        }
                    }
                    delay(900L)
                    continue
                } else if (privacyBlockedNow) {
                    privacyBlockedNow = false
                    if (currentSettings.ringEnabled) overlay?.showRing()
                    overlay?.setStatusBadge("LumenDesk")
                    StreamState.update { it.copy(privacyShieldActive = false, isRingActive = currentSettings.ringEnabled) }
                    forceNextFrame = true
                }

                // Auto-detect game playbook & universal genre brain
                val detectedGame = GameProfiles.detectForPackage(fgPkg)
                val detectedGenre = UniversalGameEngine.byId(currentSettings.genreBrainId) ?: UniversalGameEngine.autoDetectGenre(fgPkg)
                StreamState.update { it.copy(activeGameLabel = detectedGame?.title.orEmpty(), activeGenreLabel = detectedGenre?.title.orEmpty()) }

                // Adaptive Thermal & Battery Guard
                val baseFps = currentSettings.fps.coerceIn(0.5f, 2f)
                val therm = if (currentSettings.thermalGuardEnabled) {
                    ThermalBatteryGuard.evaluate(this@StreamForegroundService, baseFps, 1080)
                } else null
                val effFps = therm?.effectiveFps ?: baseFps
                val effEdge = therm?.effectiveMaxEdge ?: 1080
                StreamState.update { it.copy(thermalStatusText = if (therm?.throttled == true) therm.reason else "") }

                val raw = snapshotBitmap()
                if (raw != null) {
                    val streamBmp = downscaleForAiStream(raw, effEdge)
                    try {
                        motionBuffer.push(streamBmp)
                        val now = System.currentTimeMillis()
                        val thumb = ScreenGridRenderer.extractLumaThumb(streamBmp)
                        val diff = ScreenGridRenderer.diffPct(lastSentThumb, thumb)
                        val heartbeatDue = (now - lastSentAtMs) >= 4200L
                        if (forceNextFrame || heartbeatDue || diff >= 1.2f) {
                            // Always send single-frame SoM + 10x10 grid on the main stream so (nx, ny) stays 100% exact!
                            // (2x2 Motion Strip stays on-demand via get_motion_strip so it never scrambles click coordinates.)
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
                            if (jpeg.isNotEmpty()) {
                                liveClient?.sendVideoJpeg(jpeg)
                                lastSentThumb = thumb
                                lastSentAtMs = now
                                forceNextFrame = false
                                StreamState.update { it.copy(framesSent = it.framesSent + 1, latestPreviewJpeg = jpeg) }
                            }
                        }
                    } finally {
                        if (streamBmp != raw) streamBmp.recycle()
                        raw.recycle()
                    }
                }
                delay((1000f / effFps).toLong())
            }
        }
    }

    private fun verifyAfterClick(beforeThumb: IntArray?, nx: Float, ny: Float, pxX: Int, pxY: Int, label: String): Float {
        val raw = snapshotBitmap() ?: return 0f
        val bmp = downscaleForAiStream(raw, 900)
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
            val jpeg = ScreenGridRenderer.encodeJpeg(marked, 82)
            marked.recycle()
            liveClient?.sendVideoJpeg(jpeg)
            lastSentThumb = afterThumb
            lastSentAtMs = System.currentTimeMillis()
            forceNextFrame = true
            StreamState.update {
                it.copy(
                    framesSent = it.framesSent + 1,
                    latestPreviewJpeg = jpeg,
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

    /** Self-Healing Tap Helper: after 2 consecutive no-change taps, runs 540x540 zoom_crop -> gemini-4-carbon correction -> retries ONCE! */
    private suspend fun maybeSelfHealTap(a11y: LumenAccessibilityService, lastNx: Float, lastNy: Float, changedPct: Float): JSONObject? {
        if (changedPct >= 0.7f) {
            consecutiveMisses = 0
            return null
        }
        consecutiveMisses += 1
        if (!currentSettings.selfHealEnabled || !currentSettings.plannerEnabled || consecutiveMisses < 2) return null
        consecutiveMisses = 0

        val raw = snapshotBitmap() ?: return null
        return try {
            overlay?.setStatusBadge("Self-Healing…")
            val crop = ScreenGridRenderer.zoomCrop(raw, lastNx, lastNy, 0.24f, 540)
            val cropJpeg = ScreenGridRenderer.encodeJpeg(crop, 85)
            crop.recycle()
            val plan = deepPlanner.analyzeAndPlan(
                currentSettings.plannerModel,
                "The previous tap at (${String.format(Locale.US, "%.3f", lastNx)}, ${String.format(Locale.US, "%.3f", lastNy)}) did NOT change the screen. Read the 0.02 ruler ticks on this 3x zoomed crop and reply ONLY with JSON {\"nx\":0.000,\"ny\":0.000} pointing at the exact center of the intended button.",
                cropJpeg,
                "{}"
            )
            if (!plan.optBoolean("ok")) return null
            val txt = plan.optString("plan")
            val m = Regex("\"nx\"\\s*:\\s*(0\\.\\d+)[^}]*\"ny\"\\s*:\\s*(0\\.\\d+)").find(txt) ?: return null
            val fixNx = m.groupValues[1].toFloatOrNull() ?: return null
            val fixNy = m.groupValues[2].toFloatOrNull() ?: return null
            val before2 = snapshotThumb()
            val (ok2, px2, py2) = a11y.tapNormalized(fixNx, fixNy, 1, 75L)
            if (currentSettings.ripplesEnabled) overlay?.showTapRipple(px2, py2, "Healed")
            delay(280L)
            val d2 = verifyAfterClick(before2, fixNx, fixNy, px2, py2, "HEAL")
            StreamState.addMessage(MsgRole.TOOL, "Self-heal retry → (${String.format(Locale.US, "%.3f", fixNx)},${String.format(Locale.US, "%.3f", fixNy)}) Δ$d2%")
            JSONObject().put("selfHealed", ok2).put("nx", fixNx).put("ny", fixNy).put("changedPct", d2)
        } finally {
            raw.recycle()
        }
    }

    private suspend fun executeTool(name: String, args: JSONObject): JSONObject {
        val a11y = LumenAccessibilityService.instance
        // NON-BYPASSABLE HARD BANKING/UPI LOCK: LumenDesk NEVER interacts with banking or UPI apps!
        val fgPkgNow = a11y?.foregroundPackage().orEmpty()
        val customKwNow = currentSettings.customPrivacyKeywords.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val nonBankSafeTools = setOf("device_status", "drive_summary", "get_device_health", "set_volume", "media_control", "stop_stream", "set_driving_mode", "answer_call", "end_call", "set_speakerphone", "sos_location")
        if (name !in nonBankSafeTools && PrivacyShield.isBankingOrPaymentPackage(fgPkgNow, customKwNow)) {
            CostAndScopeEngine.logAudit(name, false, "Blocked by HARD BANKING LOCK ($fgPkgNow)")
            return JSONObject().put("ok", false).put("blockedBy", "BANKING_LOCK").put("error", "LumenDesk strictly refuses to read, capture, or touch banking/UPI apps.")
        }
        if (name == "open_app" && PrivacyShield.isBankingAppName(args.optString("name"))) {
            CostAndScopeEngine.logAudit(name, false, "Blocked opening banking app: ${args.optString("name")}")
            return JSONObject().put("ok", false).put("blockedBy", "BANKING_LOCK").put("error", "LumenDesk never opens or operates online banking/UPI apps.")
        }
        forceNextFrame = true
        val scopeEnum = PermissionScope.values().firstOrNull { it.id == currentSettings.permissionScope } ?: PermissionScope.FULL
        if (!CostAndScopeEngine.isToolAllowed(scopeEnum, name)) {
            CostAndScopeEngine.logAudit(name, false, "Blocked by scope=${scopeEnum.id}")
            return JSONObject().put("ok", false).put("error", "Tool '$name' blocked by permission scope '${scopeEnum.label}'.")
        }
        if (currentSettings.safetyGateEnabled && !args.optBoolean("confirmed", false)) {
            SafetyGateAndTimeline.checkRisk(name, args.toString())?.let { warning ->
                CostAndScopeEngine.logAudit(name, false, warning)
                return JSONObject().put("ok", false).put("needsConfirmation", true).put("warning", warning)
            }
        }
        CostAndScopeEngine.logAudit(name, true, "Executed")
        CostAndScopeEngine.recordUsage(currentSettings.liveModel, args.toString().length, 160)
        SafetyGateAndTimeline.recordStep(name, args.toString().take(80), 0f)
        return when (name) {
            "search_encrypted_memory" -> encMemory.search(args.optString("query"))
            "forget_app_memory" -> encMemory.forgetApp(args.optString("app"))
            "add_reflex_watcher" -> ReflexWatcherEngine.addRule(
                args.optString("id"), args.optString("region"), args.optString("operator", "lt"),
                args.optString("threshold"), args.optString("actionNote")
            )
            "list_reflex_watchers" -> ReflexWatcherEngine.listJson()
            "get_cost_report" -> CostAndScopeEngine.costReportJson()
            "get_audit_log" -> CostAndScopeEngine.auditLogJson(25)
            "get_timeline" -> SafetyGateAndTimeline.timelineJson(20)
            "start_demo_recording" -> DemoAndQaEngine.startRecording()
            "stop_demo_recording" -> {
                val exp = DemoAndQaEngine.stopAndExport(args.optString("name", "DemoWorkflow"))
                macroStore.saveMacro(exp.optString("name"), exp.optJSONArray("steps") ?: JSONArray())
                exp
            }
            "translate_screen" -> {
                val lang = args.optString("targetLanguage", "English")
                val snap = snapshotBitmap() ?: return JSONObject().put("ok", false).put("error", "No screen frame yet")
                val ocr = try { OfflineOcrEngine.scanJson(snap, 45) } finally { snap.recycle() }
                if (currentSettings.plannerEnabled) {
                    runPlanner("Translate all visible OCR text cleanly into $lang. Keep exact short UI lines.\n$ocr")
                } else JSONObject().put("ok", true).put("targetLanguage", lang).put("ocr", ocr)
            }
            "run_qa_suite" -> {
                val suite = args.optString("suite", "QA")
                val exp = args.optJSONArray("expectedTexts") ?: JSONArray()
                val snap = snapshotBitmap() ?: return JSONObject().put("ok", false).put("error", "No screen frame yet")
                val ocr = try { OfflineOcrEngine.scanAll(snap, 60) } finally { snap.recycle() }
                val corpus = ocr.joinToString(" ") { it.text }.lowercase(Locale.US)
                val rows = (0 until exp.length()).map { i ->
                    val label = exp.optString(i)
                    val ok = corpus.contains(label.lowercase(Locale.US))
                    Triple(label, ok, if (ok) "Found on screen" else "Missing")
                }
                DemoAndQaEngine.buildQaReport(suite, rows)
            }
            "get_motion_strip" -> {
                val strip = motionBuffer.buildStripJpeg(82)
                    ?: return JSONObject().put("ok", false).put("error", "Not enough frames yet.")
                liveClient?.sendVideoJpeg(strip)
                StreamState.update { it.copy(framesSent = it.framesSent + 1, latestPreviewJpeg = strip) }
                JSONObject().put("ok", true).put("note", "2x2 temporal motion strip sent into live video stream (t-3, t-2, t-1, NOW).")
            }
            "solve_match3_board" -> {
                val snap = snapshotBitmap() ?: return JSONObject().put("ok", false).put("error", "No screen frame yet")
                try {
                    Match3Solver.solveFromBitmap(
                        snap,
                        rows = args.optInt("rows", 9),
                        cols = args.optInt("cols", 9),
                        leftNx = args.optDouble("left_nx", 0.05).toFloat(),
                        topNx = args.optDouble("top_ny", 0.24).toFloat(),
                        rightNx = args.optDouble("right_nx", 0.95).toFloat(),
                        bottomNx = args.optDouble("bottom_ny", 0.78).toFloat()
                    )
                } finally {
                    snap.recycle()
                }
            }
            "save_hud_region" -> hudReader.saveRegion(
                args.optString("game", currentSettings.gameProfileId),
                args.optString("name", "hp"),
                args.optDouble("left_nx", 0.05).toFloat(),
                args.optDouble("top_ny", 0.04).toFloat(),
                args.optDouble("right_nx", 0.35).toFloat(),
                args.optDouble("bottom_ny", 0.09).toFloat(),
                args.optString("mode", "ocr")
            )
            "read_hud_telemetry" -> {
                val snap = snapshotBitmap() ?: return JSONObject().put("ok", false).put("error", "No screen frame yet")
                try {
                    hudReader.readAll(args.optString("game", currentSettings.gameProfileId), snap)
                } finally {
                    snap.recycle()
                }
            }
            "auto_map_game" -> {
                val snap = snapshotBitmap() ?: return JSONObject().put("ok", false).put("error", "No screen frame yet")
                val gameId = args.optString("game", LumenAccessibilityService.instance?.foregroundPackage().orEmpty().ifBlank { "custom" })
                val ocr = try { OfflineOcrEngine.scanJson(snap, 40) } finally { snap.recycle() }
                val plan = if (currentSettings.plannerEnabled) {
                    runPlanner("Auto-map game controls for '$gameId'. OCR labels: $ocr. Return concise JSON of approximate normalized button coords for joystick, jump, primary, inventory, chat, pause, score/hp HUD regions.")
                } else JSONObject().put("ok", true).put("ocr", ocr)
                plan.put("game", gameId).put("ocrCount", ocr.optInt("count"))
            }
            "analyze_death_replay" -> {
                val frames = motionBuffer.recentJpegs(5)
                val last = frames.lastOrNull() ?: return JSONObject().put("ok", false).put("error", "No recent replay frames.")
                val gameId = args.optString("game", currentSettings.gameProfileId)
                val strip = motionBuffer.buildStripJpeg(82) ?: last
                val res = deepPlanner.analyzeAndPlan(
                    currentSettings.plannerModel,
                    "Death/Fail Replay for '$gameId'. Inspect this 2x2 sequence right before failure and give ONE short concrete lesson (<140 chars) to avoid repeating this mistake.",
                    strip,
                    "{}"
                )
                if (res.optBoolean("ok")) {
                    val lesson = res.optString("plan").replace("\n", " ").take(180)
                    macroStore.rememberNote(gameId, lesson)
                    res.put("savedToMemory", true).put("game", gameId)
                } else res
            }
            "ocr_scan" -> {
                val snap = snapshotBitmap() ?: return JSONObject().put("ok", false).put("error", "No screen frame yet")
                try { OfflineOcrEngine.scanJson(snap, 35) } finally { snap.recycle() }
            }
            "get_notifications" -> LumenNotificationService.recentJson(15)
            "reply_notification" -> LumenNotificationService.replyTo(args.optInt("id", -1), args.optString("text"))
            "save_macro" -> macroStore.saveMacro(args.optString("name"), args.optJSONArray("steps") ?: JSONArray())
            "list_macros" -> macroStore.listMacrosJson()
            "run_macro" -> {
                val nm = args.optString("name")
                val steps = macroStore.getMacro(nm) ?: return JSONObject().put("ok", false).put("error", "Macro '$nm' not found.")
                val out = JSONArray()
                for (i in 0 until steps.length().coerceAtMost(20)) {
                    val s = steps.optJSONObject(i) ?: continue
                    val t = s.optString("tool")
                    if (t.isNotEmpty() && t != "run_macro") {
                        out.put(executeTool(t, s))
                        delay(120L)
                    }
                }
                JSONObject().put("ok", true).put("macro", nm).put("stepsRun", out.length())
            }
            "remember_note" -> macroStore.rememberNote(args.optString("app"), args.optString("note"))
            "get_app_memory" -> macroStore.getAppMemory(args.optString("app"))
            "calibrate_game_control" -> gameCalStore.saveControl(
                args.optString("game", "minecraft"),
                args.optString("control", "jump"),
                args.optDouble("nx", 0.5).toFloat(),
                args.optDouble("ny", 0.5).toFloat()
            )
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
            "answer_call" -> deviceControl.answerCall()
            "end_call" -> deviceControl.endCall()
            "set_speakerphone" -> {
                val on = args.optBoolean("on", true)
                val res = deviceControl.setSpeakerphone(on)
                if (res.optBoolean("ok")) StreamState.update { it.copy(speakerOn = on) }
                res
            }
            "navigate_to" -> deviceControl.navigateTo(args.optString("destination"))
            "set_driving_mode" -> {
                val on = args.optBoolean("on", true)
                if (!on && drivingAudioOnly) {
                    shutdownStream("Exited Driving Mode.")
                } else {
                    setDrivingFlag(on)
                }
                JSONObject().put("ok", true).put("drivingMode", on)
            }
            "sos_location" -> deviceControl.sosLocationDraft(args.optString("recipient"))
            "drive_summary" -> deviceControl.driveSummary()
            "get_device_health" -> deviceControl.deviceHealthReport()
            "device_status" -> deviceControl.deviceStatus()
            "list_tool_packs" -> ToolPacksEngine.catalogJson()
            "run_pack_tool" -> ToolPacksEngine.run(
                context = applicationContext,
                tool = args.optString("tool"),
                args = args.optJSONObject("args") ?: JSONObject(),
                foregroundPkg = fgPkgNow
            )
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
                    val crop = ScreenGridRenderer.zoomCrop(snap, nx, ny, frac, outSize = 560)
                    val jpeg = ScreenGridRenderer.encodeJpeg(crop, 90)
                    crop.recycle()
                    liveClient?.sendVideoJpeg(jpeg)
                    StreamState.update { it.copy(framesSent = it.framesSent + 1) }
                    JSONObject().put("ok", true).put("nx", nx).put("ny", ny).put("nativeResolution", "${snap.width}x${snap.height}")
                } finally {
                    snap.recycle()
                }
            }
            "game_burst" -> {
                val steps = args.optJSONArray("steps") ?: JSONArray()
                val out = JSONArray()
                for (i in 0 until steps.length().coerceAtMost(24)) {
                    val step = steps.optJSONObject(i) ?: continue
                    val t = step.optString("tool")
                    if (t.isNotEmpty() && t != "game_burst" && t != "batch_actions") {
                        out.put(executeTool(t, step))
                        delay(18L)
                    }
                }
                JSONObject().put("ok", true).put("burstSteps", out.length()).put("results", out)
            }
            "batch_actions" -> {
                val steps = args.optJSONArray("steps") ?: JSONArray()
                val results = JSONArray()
                for (i in 0 until steps.length().coerceAtMost(18)) {
                    val step = steps.optJSONObject(i) ?: continue
                    val t = step.optString("tool")
                    if (t.isNotEmpty() && t != "batch_actions" && t != "game_burst") {
                        results.put(executeTool(t, step))
                        delay(40L)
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
                            delay(110L)
                            val diff = verifyAfterClick(before, nx, ny, pxX, pxY, "#$id")
                            res.put("changedPct", diff).put("uiChanged", diff >= 0.7f)
                        }
                        res
                    }
                    "click_ocr_text" -> {
                        val q = args.optString("query")
                        val snap = snapshotBitmap() ?: return JSONObject().put("ok", false).put("error", "No screen frame yet")
                        val hit = try { OfflineOcrEngine.findBest(snap, q) } finally { snap.recycle() }
                        if (hit == null) return JSONObject().put("ok", false).put("error", "OCR could not find '$q' on screen.")
                        val before = snapshotThumb()
                        val (ok, pxX, pxY) = a11y.tapNormalized(hit.centerNx, hit.centerNy, 1, 58L)
                        if (currentSettings.ripplesEnabled) overlay?.showTapRipple(pxX, pxY, "OCR")
                        delay(110L)
                        val diff = verifyAfterClick(before, hit.centerNx, hit.centerNy, pxX, pxY, "OCR")
                        val res = JSONObject().put("ok", ok).put("matched", hit.text).put("nx", hit.centerNx).put("ny", hit.centerNy).put("changedPct", diff).put("uiChanged", diff >= 0.7f)
                        maybeSelfHealTap(a11y, hit.centerNx, hit.centerNy, diff)?.let { res.put("heal", it) }
                        res
                    }
                    "multi_finger_game" -> {
                        val gameId = currentSettings.gameProfileId.takeIf { it != "auto" } ?: "minecraft"
                        val cal = gameCalStore.getControl(gameId, "joystick")
                        val jx = if (args.has("joy_nx")) args.optDouble("joy_nx").toFloat() else (cal?.first ?: 0.16f)
                        val jy = if (args.has("joy_ny")) args.optDouble("joy_ny").toFloat() else (cal?.second ?: 0.72f)
                        val ok = a11y.multiFingerGame(
                            joyCx = jx, joyCy = jy,
                            dirX = args.optDouble("dir_x", 0.0).toFloat(),
                            dirY = args.optDouble("dir_y", -0.14).toFloat(),
                            lookFromNx = args.optDouble("look_from_nx", 0.65).toFloat(),
                            lookFromNy = args.optDouble("look_from_ny", 0.50).toFloat(),
                            lookDx = args.optDouble("look_dx", 0.0).toFloat(),
                            lookDy = args.optDouble("look_dy", 0.0).toFloat(),
                            tapNx = if (args.has("tap_nx")) args.optDouble("tap_nx").toFloat() else null,
                            tapNy = if (args.has("tap_ny")) args.optDouble("tap_ny").toFloat() else null,
                            durationMs = args.optLong("durationMs", 520L)
                        )
                        JSONObject().put("ok", ok)
                    }
                    "hold_joystick" -> {
                        val gameId = currentSettings.gameProfileId.takeIf { it != "auto" } ?: "minecraft"
                        val cal = gameCalStore.getControl(gameId, "joystick")
                        val cx = if (args.has("center_nx")) args.optDouble("center_nx").toFloat() else (cal?.first ?: 0.16f)
                        val cy = if (args.has("center_ny")) args.optDouble("center_ny").toFloat() else (cal?.second ?: 0.72f)
                        val ok = a11y.holdJoystick(
                            cx, cy,
                            args.optDouble("dir_x", 0.0).toFloat(),
                            args.optDouble("dir_y", -0.14).toFloat(),
                            args.optLong("durationMs", 1000L)
                        )
                        JSONObject().put("ok", ok).put("centerNx", cx).put("centerNy", cy)
                    }
                    "click_node" -> {
                        val q = args.optString("query")
                        val before = snapshotThumb()
                        var res = a11y.clickNodeByText(q)
                        // Automatic zero-API on-device ML Kit OCR fallback when Accessibility node is missing!
                        if (!res.optBoolean("ok")) {
                            val snap = snapshotBitmap()
                            val hit = if (snap != null) try { OfflineOcrEngine.findBest(snap, q) } finally { snap.recycle() } else null
                            if (hit != null) {
                                val (okOcr, pxX, pxY) = a11y.tapNormalized(hit.centerNx, hit.centerNy, 1, 70L)
                                res = JSONObject().put("ok", okOcr).put("matched", hit.text).put("method", "ocr_fallback").put("xPx", pxX).put("yPx", pxY).put("nx", hit.centerNx).put("ny", hit.centerNy)
                            }
                        }
                        if (res.optBoolean("ok")) {
                            val pxX = res.optInt("xPx"); val pxY = res.optInt("yPx")
                            val nx = res.optDouble("nx", 0.5).toFloat(); val ny = res.optDouble("ny", 0.5).toFloat()
                            if (currentSettings.ripplesEnabled) overlay?.showTapRipple(pxX, pxY, "Click")
                            delay(110L)
                            val diff = verifyAfterClick(before, nx, ny, pxX, pxY, "NODE")
                            res.put("changedPct", diff).put("uiChanged", diff >= 0.7f)
                            maybeSelfHealTap(a11y, nx, ny, diff)?.let { res.put("heal", it) }
                        }
                        res
                    }
                    "tap" -> {
                        val nx = args.optDouble("nx", 0.5).toFloat().coerceIn(0f, 1f)
                        val ny = args.optDouble("ny", 0.5).toFloat().coerceIn(0f, 1f)
                        val before = snapshotThumb()
                        val (ok, pxX, pxY) = a11y.tapNormalized(nx, ny, 1, 58L)
                        if (currentSettings.ripplesEnabled) overlay?.showTapRipple(pxX, pxY, "Tap")
                        delay(110L)
                        val diff = verifyAfterClick(before, nx, ny, pxX, pxY, "TAP")
                        val res = JSONObject().put("ok", ok).put("nx", nx).put("ny", ny).put("xPx", pxX).put("yPx", pxY).put("changedPct", diff).put("uiChanged", diff >= 0.7f)
                        maybeSelfHealTap(a11y, nx, ny, diff)?.let { res.put("heal", it) }
                        res
                    }
                    "double_tap" -> {
                        val nx = args.optDouble("nx", 0.5).toFloat().coerceIn(0f, 1f)
                        val ny = args.optDouble("ny", 0.5).toFloat().coerceIn(0f, 1f)
                        val before = snapshotThumb()
                        val (ok, pxX, pxY) = a11y.tapNormalized(nx, ny, 2, 52L)
                        if (currentSettings.ripplesEnabled) overlay?.showTapRipple(pxX, pxY, "2× Tap")
                        delay(110L)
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

    private fun interruptInternal() {
        audioEngine?.forceInterrupt()
        StreamState.resetTurnBubbles()
        StreamState.addMessage(MsgRole.SYS, "Interrupted — listening…")
    }

    private fun toggleMuteInternal() {
        val next = !(audioEngine?.isMuted ?: false)
        audioEngine?.isMuted = next
        overlay?.updateMuteState(next)
        StreamState.update { it.copy(isMuted = next) }
    }

    private fun teardownResources() {
        LumenNotificationService.onDrivingNotification = null
        drivingActive = false
        drivingAudioOnly = false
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
        motionBuffer.clear()
        phoneSyncServer?.stop()
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        synchronized(bitmapLock) {
            latestRawBitmap?.recycle()
            latestRawBitmap = null
        }
        StreamState.update { it.copy(isRingActive = false, micLevel = 0f, isMuted = false, drivingMode = false, drivingAudioOnly = false) }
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
        val intPi = PendingIntent.getService(this, 2, Intent(this, StreamForegroundService::class.java).apply { action = ACTION_INTERRUPT }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val bankPi = PendingIntent.getService(this, 3, Intent(this, StreamForegroundService::class.java).apply { action = ACTION_BANK_PAUSE }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lumendesk_mark)
            .setContentTitle(if (drivingActive) "LumenDesk 6.3 Driving Mode" else "LumenDesk Stream 6.3")
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(0, "Talk", intPi)
            .addAction(0, "Bank Pause", bankPi)
            .addAction(0, "Stop", stopPi)
            .build()
    }
}
