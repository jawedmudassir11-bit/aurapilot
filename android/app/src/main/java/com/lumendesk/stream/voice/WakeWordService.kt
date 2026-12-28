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
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import com.lumendesk.stream.R
import com.lumendesk.stream.service.StreamForegroundService
import com.lumendesk.stream.ui.MainActivity
import com.lumendesk.stream.ui.MsgRole
import com.lumendesk.stream.ui.StreamState
import java.util.Locale

/**
 * Hands-free wake-word listener ("Hey Lumen" / "Lumen") using on-device Android SpeechRecognizer.
 * ZERO Gemini API cost while listening! Automatically pauses while Stream is active so the mic never conflicts.
 */
class WakeWordService : Service() {

    companion object {
        const val ACTION_START = "com.lumendesk.stream.WAKE_START"
        const val ACTION_STOP = "com.lumendesk.stream.WAKE_STOP"
        const val ACTION_PAUSE_FOR_STREAM = "com.lumendesk.stream.WAKE_PAUSE"
        const val ACTION_RESUME_AFTER_STREAM = "com.lumendesk.stream.WAKE_RESUME"

        private const val CHANNEL_ID = "lumendesk_wake_channel"
        private const val NOTIF_ID = 4202

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val i = Intent(context, WakeWordService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(i)
            else context.startService(i)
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
    private var pausedForStream = false
    private var active = false
    private var lastTriggerAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                active = false
                isRunning = false
                destroyRecognizer()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_FOR_STREAM -> {
                pausedForStream = true
                destroyRecognizer()
                return START_STICKY
            }
            ACTION_RESUME_AFTER_STREAM -> {
                pausedForStream = false
                if (active) scheduleListen(700L)
                return START_STICKY
            }
            ACTION_START -> {
                active = true
                isRunning = true
                pausedForStream = false
                val notif = buildNotification()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                } else {
                    startForeground(NOTIF_ID, notif)
                }
                scheduleListen(250L)
            }
        }
        return START_STICKY
    }

    private fun scheduleListen(delayMs: Long) {
        handler.removeCallbacks(listenRunnable)
        if (active && !pausedForStream) {
            handler.postDelayed(listenRunnable, delayMs)
        }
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
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            recognizer?.startListening(intent)
        } catch (_: Throwable) {
            scheduleListen(1200L)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onError(error: Int) {
            scheduleListen(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 900L else 550L)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            checkMatch(partialResults)
        }

        override fun onResults(results: Bundle?) {
            if (!checkMatch(results)) scheduleListen(350L)
        }
    }

    private fun checkMatch(bundle: Bundle?): Boolean {
        val list = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        val hit = list.any { phrase ->
            val p = phrase.lowercase(Locale.US)
            p.contains("hey lumen") || p.contains("hi lumen") || p.contains("ok lumen") ||
                p.contains("okay lumen") || Regex("\\blumen\\b").containsMatchIn(p)
        }
        if (!hit) return false
        val now = System.currentTimeMillis()
        if (now - lastTriggerAt < 4000L) return true
        lastTriggerAt = now

        try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 70).startTone(ToneGenerator.TONE_PROP_BEEP, 160)
        } catch (_: Throwable) {}

        pausedForStream = true
        destroyRecognizer()
        StreamState.addMessage(MsgRole.SYS, "Wake word detected (\"Hey Lumen\") — activating live view!")

        if (StreamForegroundService.hasWarmProjection()) {
            StreamForegroundService.resumeFromWake(this)
        } else {
            val wakeIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_WAKE_TRIGGER, true)
            }
            startActivity(wakeIntent)
        }
        return true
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
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "LumenDesk Wake Word", NotificationManager.IMPORTANCE_LOW))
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
            .setContentText("On-device wake word active (zero API cost)")
            .setOngoing(true)
            .addAction(0, "Off", stopPi)
            .build()
    }
}
