package com.lumendesk.stream.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import com.lumendesk.stream.R
import com.lumendesk.stream.accessibility.LumenAccessibilityService
import com.lumendesk.stream.device.DeviceControlEngine
import com.lumendesk.stream.notifications.LumenNotificationService
import com.lumendesk.stream.privacy.PrivacyShield
import com.lumendesk.stream.service.StreamForegroundService
import com.lumendesk.stream.ui.MainActivity
import com.lumendesk.stream.ui.MsgRole
import com.lumendesk.stream.ui.StreamState
import java.util.Locale

/**
 * Reliable hands-free wake-word listener ("Hey Lumen" / "Lumen") using Android SpeechRecognizer.
 * - Matches common phonetic variants ("hey luman", "loomen", "hay lumen", "a lumen", "lu men", etc.)!
 * - Recreates SpeechRecognizer automatically on hard errors so it never silently dies!
 * - Uses Android Overlay exemption + high-priority wake notification fallback on Android 10-15!
 * - Pauses recognition during TTS replies (+650ms) so it never hears itself!
 */
/** Pure-JVM phonetic wake-word matcher (handles real Android SpeechRecognizer mis-spellings of "Lumen"!). */
object WakeWordMatcher {
    private val WAKE_REGEX = Regex(
        "\\b(hey|hay|hi|ok|okay|he|a)?\\s*(lumen|luman|loomen|leuman|louman|luming|lu\\s+men|le\\s+men|luminous|lumean|lomen)\\b"
    )
    private val STRICT_TWO_WORD_REGEX = Regex(
        "\\b(hey|hay|hi|ok|okay)\\s+(lumen|luman|loomen|leuman|louman|luming|lu\\s+men|le\\s+men|luminous|lumean|lomen|human|lemon|newman)\\b"
    )
    private val WAKE_PREFIX_REGEX = Regex(
        "\\b(hey|hay|hi|ok|okay)\\s+(human|lemon|roman|newman|woman|lumen|luman|loomen|luming)\\b"
    )

    fun matches(raw: String, strictTwoWord: Boolean = false): Boolean {
        val p = raw.trim().lowercase(Locale.US)
        if (p.isEmpty()) return false
        return if (strictTwoWord) STRICT_TWO_WORD_REGEX.containsMatchIn(p)
        else WAKE_REGEX.containsMatchIn(p) || WAKE_PREFIX_REGEX.containsMatchIn(p)
    }
}

class WakeWordService : Service() {

    companion object {
        const val ACTION_START = "com.lumendesk.stream.WAKE_START"
        const val ACTION_STOP = "com.lumendesk.stream.WAKE_STOP"
        const val ACTION_PAUSE_FOR_STREAM = "com.lumendesk.stream.WAKE_PAUSE"
        const val ACTION_RESUME_AFTER_STREAM = "com.lumendesk.stream.WAKE_RESUME"

        private const val CHANNEL_ID = "lumendesk_wake_channel"
        private const val ALERT_CHANNEL_ID = "lumendesk_wake_alert_channel"
        private const val NOTIF_ID = 4202
        private const val ALERT_NOTIF_ID = 4203

        fun matchesWakePhrase(raw: String, strictTwoWord: Boolean = false): Boolean = WakeWordMatcher.matches(raw, strictTwoWord)

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                return
            }
            try {
                val i = Intent(context, WakeWordService::class.java).apply { action = ACTION_START }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(i)
                else context.startService(i)
            } catch (_: Throwable) {}
        }

        fun stop(context: Context) {
            context.startService(Intent(context, WakeWordService::class.java).apply { action = ACTION_STOP })
        }

        fun pauseForStream(context: Context) {
            if (isRunning) context.startService(Intent(context, WakeWordService::class.java).apply { action = ACTION_PAUSE_FOR_STREAM })
        }

        fun resumeAfterStream(context: Context) {
            if (isRunning) context.startService(Intent(context, WakeWordService::class.java).apply { action = ACTION_RESUME_AFTER_STREAM })
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private lateinit var deviceControl: DeviceControlEngine
    private var pausedForStream = false
    private var active = false
    private var lastTriggerAt = 0L
    private var useOfflineHint = true
    private var consecutiveErrors = 0
    private var wakeLock: PowerManager.WakeLock? = null

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LumenDesk::WakeWord").apply {
                setReferenceCounted(false)
                acquire(12L * 60L * 60L * 1000L)
            }
        } catch (_: Throwable) {}
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Throwable) {}
        wakeLock = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        deviceControl = DeviceControlEngine(this)
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                try { tts?.language = Locale.US } catch (_: Throwable) {}
            }
        }
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                active = false
                isRunning = false
                destroyRecognizer()
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_FOR_STREAM -> {
                pausedForStream = true
                destroyRecognizer()
                releaseWakeLock()
                return START_STICKY
            }
            ACTION_RESUME_AFTER_STREAM -> {
                pausedForStream = false
                if (active) {
                    acquireWakeLock()
                    scheduleListen(800L)
                }
                return START_STICKY
            }
            ACTION_START -> {
                active = true
                isRunning = true
                pausedForStream = false
                consecutiveErrors = 0
                acquireWakeLock()
                val notif = buildNotification()
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                    } else {
                        startForeground(NOTIF_ID, notif)
                    }
                } catch (t: Throwable) {
                    active = false
                    isRunning = false
                    StreamState.addMessage(MsgRole.ERROR, "Wake service blocked by OS: ${t.message}")
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                    StreamState.addMessage(MsgRole.ERROR, "Wake word unavailable: install/enable Google Speech Services on this device.")
                } else {
                    StreamState.addMessage(MsgRole.SYS, "Hey Lumen wake listener active! Say \"Hey Lumen\" anytime.")
                    scheduleListen(300L)
                }
            }
        }
        return START_STICKY
    }

    private fun scheduleListen(delayMs: Long, recreate: Boolean = false) {
        handler.removeCallbacks(listenRunnable)
        if (!active || pausedForStream) return
        if (recreate) {
            try { recognizer?.destroy() } catch (_: Throwable) {}
            recognizer = null
        }
        handler.postDelayed(listenRunnable, delayMs)
    }

    private val listenRunnable = Runnable {
        if (!active || pausedForStream) return@Runnable
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return@Runnable
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(listener)
            }
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            if (useOfflineHint) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        try {
            recognizer?.startListening(intent)
        } catch (_: Throwable) {
            scheduleListen(1200L, recreate = true)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { consecutiveErrors = 0 }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onError(error: Int) {
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                active = false
                isRunning = false
                releaseWakeLock()
                StreamState.addMessage(MsgRole.ERROR, "Wake word paused: grant Microphone permission first.")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            consecutiveErrors += 1
            // If offline language pack isn't downloaded, automatically fall back to default recognition!
            if (error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE || error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_NETWORK) {
                useOfflineHint = false
            }
            val hard = error == SpeechRecognizer.ERROR_CLIENT ||
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_AUDIO ||
                error == SpeechRecognizer.ERROR_SERVER ||
                consecutiveErrors >= 3
            val delay = when (error) {
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1400L
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 450L
                else -> 950L
            }
            if (hard) consecutiveErrors = 0
            scheduleListen(delay, recreate = hard)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            checkMatch(partialResults)
        }

        override fun onResults(results: Bundle?) {
            if (!checkMatch(results)) scheduleListen(300L)
        }
    }

    private fun checkMatch(bundle: Bundle?): Boolean {
        val list = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        val strict = com.lumendesk.stream.data.SettingsStore(this).load().strictTwoWordWake
        val hitPhrase = list.firstOrNull { matchesWakePhrase(it, strictTwoWord = strict) } ?: return false

        val now = System.currentTimeMillis()
        if (now - lastTriggerAt < 2600L) return true
        lastTriggerAt = now

        // 1) Try ZERO-API offline reflex first ("Hey Lumen, flashlight on" / "answer call" / "driving mode" / "navigate to ...")
        val reflex = OfflineReflexEngine.parse(hitPhrase)
        if (reflex != null) {
            if (reflex.action == "driving_on") {
                pausedForStream = true
                destroyRecognizer()
                releaseWakeLock()
                StreamState.addMessage(MsgRole.SYS, "Wake word detected (\"$hitPhrase\") — starting Driving Mode!")
                launchActivityReliably(driving = true)
                return true
            }
            val reply = executeOfflineReflex(reflex)
            StreamState.addMessage(MsgRole.TOOL, "⚡ Offline Reflex: $reply")
            // Pause mic briefly so TTS reply doesn't trigger the wake listener again!
            destroyRecognizer()
            try { tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "ld_reflex") } catch (_: Throwable) {}
            scheduleListen(2200L, recreate = true)
            return true
        }

        // 2) Full wake-up! Beep (safely released!) + bring LumenDesk Stream right up!
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 160)
            handler.postDelayed({ try { tg.release() } catch (_: Throwable) {} }, 260L)
        } catch (_: Throwable) {}

        pausedForStream = true
        destroyRecognizer()
        releaseWakeLock()
        StreamState.addMessage(MsgRole.SYS, "Wake word detected (\"$hitPhrase\") — starting live view!")

        if (StreamForegroundService.hasWarmProjection()) {
            StreamForegroundService.resumeFromWake(this)
        } else {
            launchActivityReliably(driving = false)
        }
        return true
    }

    private fun launchActivityReliably(driving: Boolean = false) {
        val wakeIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            if (driving) putExtra(MainActivity.EXTRA_DRIVING_TRIGGER, true)
            else putExtra(MainActivity.EXTRA_WAKE_TRIGGER, true)
        }
        try {
            startActivity(wakeIntent)
        } catch (_: Throwable) {}

        // Also post a high-priority heads-up notification fallback in case Android 12-15 blocks background activity launch!
        val pi = PendingIntent.getActivity(
            this, if (driving) 4204 else 4203, wakeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alert = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lumendesk_mark)
            .setContentTitle(if (driving) "Hey Lumen — Driving Mode ready" else "Hey Lumen heard you!")
            .setContentText(if (driving) "Tap to start hands-free voice assistant" else "Tap to start live screen stream")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .build()
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(ALERT_NOTIF_ID, alert)
        } catch (_: Throwable) {}
    }

    private fun executeOfflineReflex(r: ReflexIntent): String {
        val a11y = LumenAccessibilityService.instance
        return when (r.action) {
            "driving_off" -> { StreamForegroundService.exitDriving(this); r.speakReply }
            "answer_call" -> {
                val res = deviceControl.answerCall()
                if (res.optBoolean("ok")) r.speakReply else res.optString("error", "Could not answer call.")
            }
            "end_call" -> {
                val res = deviceControl.endCall()
                if (res.optBoolean("ok")) r.speakReply else res.optString("error", "Could not end call.")
            }
            "speaker" -> {
                val on = r.argInt == 1
                deviceControl.setSpeakerphone(on)
                StreamState.update { it.copy(speakerOn = on) }
                r.speakReply
            }
            "navigate" -> {
                val res = deviceControl.navigateTo(r.argStr)
                if (res.optBoolean("ok")) r.speakReply else res.optString("error", "Could not open maps.")
            }
            "read_messages" -> LumenNotificationService.latestSpeakableSummary()
            "sos_location" -> deviceControl.sosLocationDraft().optString("note", "Opened SOS draft.")
            "drive_summary" -> deviceControl.driveSummary().optString("summary", "Checking drive status.")
            "flashlight" -> { deviceControl.setFlashlight(r.argInt == 1); r.speakReply }
            "volume" -> { deviceControl.setVolume(r.argStr, r.argInt, r.deltaInt); r.speakReply }
            "brightness" -> {
                val res = deviceControl.setBrightness(r.argInt, r.deltaInt)
                if (res.optBoolean("ok")) r.speakReply else "Grant brightness permission first."
            }
            "media" -> { deviceControl.mediaControl(r.argStr); r.speakReply }
            "nav" -> { a11y?.performNav(r.argStr); r.speakReply }
            "open_app" -> {
                if (PrivacyShield.isBankingAppName(r.argStr)) {
                    "Blocked — LumenDesk never opens banking or UPI apps."
                } else {
                    a11y?.openAppByName(r.argStr); r.speakReply
                }
            }
            "battery" -> {
                val st = deviceControl.deviceStatus()
                "Battery is ${st.optInt("batteryPct")} percent."
            }
            else -> r.speakReply
        }
    }

    private fun destroyRecognizer() {
        handler.removeCallbacks(listenRunnable)
        handler.post {
            try { recognizer?.destroy() } catch (_: Throwable) {}
            recognizer = null
        }
    }

    override fun onDestroy() {
        active = false
        isRunning = false
        destroyRecognizer()
        releaseWakeLock()
        try { tts?.shutdown() } catch (_: Throwable) {}
        tts = null
        super.onDestroy()
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "LumenDesk Wake Word", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(ALERT_CHANNEL_ID, "Hey Lumen Wake Alert", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    private fun buildNotification(): Notification {
        val stopPi = PendingIntent.getService(
            this, 2, Intent(this, WakeWordService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lumendesk_mark)
            .setContentTitle("Say \"Hey Lumen\" to activate")
            .setContentText("Wake word active (works with Hey Lumen / Lumen)")
            .setOngoing(true)
            .addAction(0, "Off", stopPi)
            .build()
    }
}
