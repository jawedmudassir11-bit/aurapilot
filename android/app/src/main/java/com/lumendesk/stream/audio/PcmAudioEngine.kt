package com.lumendesk.stream.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import kotlin.concurrent.thread
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-JVM Adaptive Barge-In Echo Gate (zero local AI, <0.1ms DSP math!):
 * Lets you talk/interrupt OVER loud phone/laptop speakers while stopping speaker loopback!
 *
 * - Tracks live AI speaker output RMS (with decay tail).
 * - While AI is silent: mic streams freely.
 * - While AI is speaking: drops steady speaker echo (micRms <= max(estEcho * ratio, floor)).
 * - When the user genuinely speaks over the AI for 2+ consecutive frames (~160ms):
 *   returns triggerBargeIn=true -> caller flushes AI speaker playback immediately & grants the floor!
 */
class AdaptiveEchoGate(
    private val baseCoupling: Float = 0.52f,
    private val bargeInRatio: Float = 1.65f,
    private val minBargeInRms: Float = 0.16f,
    private val confirmFrames: Int = 2,
    private val hangoverMs: Long = 450L,
    private val floorHoldMs: Long = 1600L
) {
    data class Decision(val sendMic: Boolean, val triggerBargeIn: Boolean)

    private var smoothedRefRms: Float = 0f
    private var playEndTimeMs: Long = 0L
    private var userFloorUntilMs: Long = 0L
    private var loudStreak: Int = 0

    fun onSpeakerOutput(rms: Float, nowMs: Long, durationMs: Long) {
        val clamped = rms.coerceIn(0f, 1f)
        smoothedRefRms = maxOf(clamped, smoothedRefRms * 0.78f)
        playEndTimeMs = maxOf(playEndTimeMs, nowMs) + durationMs.coerceAtLeast(0L)
    }

    fun onInterrupted() {
        playEndTimeMs = 0L
        smoothedRefRms = 0f
        loudStreak = 0
    }

    fun forceInterruptAndGrantFloor(nowMs: Long) {
        onInterrupted()
        userFloorUntilMs = nowMs + floorHoldMs
    }

    fun reset() {
        onInterrupted()
        userFloorUntilMs = 0L
    }

    fun evaluateMic(
        micRms: Float,
        nowMs: Long,
        echoGuardEnabled: Boolean,
        allowVoiceInterrupt: Boolean = true,
        hardwareAecActive: Boolean = false
    ): Decision {
        if (!echoGuardEnabled) return Decision(sendMic = true, triggerBargeIn = false)

        // User already interrupted — keep the mic wide open so the rest of their sentence flows cleanly!
        if (nowMs <= userFloorUntilMs) {
            return Decision(sendMic = true, triggerBargeIn = false)
        }

        val aiActive = playEndTimeMs > 0L && nowMs <= (playEndTimeMs + hangoverMs)
        if (!aiActive) {
            smoothedRefRms *= 0.85f
            loudStreak = 0
            return Decision(sendMic = true, triggerBargeIn = false)
        }

        // Manual override ("Interrupt Live responses" OFF): strictly block voice barge-in during AI speech!
        if (!allowVoiceInterrupt) {
            loudStreak = 0
            return Decision(sendMic = false, triggerBargeIn = false)
        }

        // Decay reference RMS during hangover tail
        if (nowMs > playEndTimeMs) {
            smoothedRefRms *= 0.70f
        }

        // Hardware AEC (VOICE_COMMUNICATION chip) already subtracts ~95% of speaker echo,
        // so normal voice interrupts cleanly without shouting; software-only mode uses a tighter threshold.
        val coupling = if (hardwareAecActive) 0.30f else baseCoupling
        val minFloor = if (hardwareAecActive) 0.11f else minBargeInRms
        val estEcho = smoothedRefRms * coupling
        val bargeThreshold = maxOf(estEcho * bargeInRatio, minFloor)
        if (micRms >= bargeThreshold) {
            loudStreak += 1
            if (loudStreak >= confirmFrames) {
                loudStreak = 0
                userFloorUntilMs = nowMs + floorHoldMs
                playEndTimeMs = 0L
                smoothedRefRms = 0f
                return Decision(sendMic = true, triggerBargeIn = true)
            }
            // Wait for 2nd consecutive frame to avoid false interrupts from coughs/taps
            return Decision(sendMic = false, triggerBargeIn = false)
        }

        loudStreak = 0
        return Decision(sendMic = false, triggerBargeIn = false)
    }
}

/** Backwards-compatible static helper used by tests & quick checks. */
object EchoGuard {
    const val HANGOVER_MS = 550L

    fun shouldSuppressMic(
        echoGuardEnabled: Boolean,
        nowMs: Long,
        playEndTimeMs: Long,
        hangoverMs: Long = HANGOVER_MS
    ): Boolean = echoGuardEnabled && playEndTimeMs > 0L && nowMs <= (playEndTimeMs + hangoverMs)
}

/**
 * Google-style Hardware AEC + Adaptive Barge-In PCM audio engine for Android:
 * - hardwareAecMode=true (default): uses AudioManager.MODE_IN_COMMUNICATION +
 *   USAGE_VOICE_COMMUNICATION + speakerphone routing (when no headset is attached),
 *   activating the phone's built-in hardware AEC DSP chip to subtract Gemini's exact
 *   speaker waveform from the microphone input!
 * - hardwareAecMode=false: uses USAGE_MEDIA for maximum speaker volume + stronger AdaptiveEchoGate.
 * - allowVoiceInterrupt=false: strict manual override (button-only Interrupt).
 * - Keeps LoudnessEnhancer (+11 dB optional boost) + independent Assistant Volume (0..150% + tanh limiter).
 */
class PcmAudioEngine(
    private val context: Context? = null,
    private val onMicChunk: (pcm16kBytes: ByteArray, rms: Float) -> Unit,
    private val onUserBargeIn: (() -> Unit)? = null
) {
    @Volatile private var recording = false
    @Volatile var isMuted = false
    @Volatile var echoGuardEnabled: Boolean = true
    @Volatile var hardwareAecMode: Boolean = true
    @Volatile var allowVoiceInterrupt: Boolean = true
    @Volatile var assistantVolume: Float = 1.25f
    @Volatile var loudnessBoost: Boolean = true
    private val echoGate = AdaptiveEchoGate()
    private val audioLock = Any()
    private var previousAudioMode: Int? = null
    private var commModeApplied = false

    private var recordThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var enhancer: LoudnessEnhancer? = null
    private var sawFirstNonZeroChunk = false

    fun applyOutputSettings(
        volume: Float,
        boost: Boolean,
        echoGuard: Boolean = echoGuardEnabled,
        hwAec: Boolean = hardwareAecMode,
        voiceInterrupt: Boolean = allowVoiceInterrupt
    ) {
        assistantVolume = volume.coerceIn(0f, 1.5f)
        loudnessBoost = boost
        echoGuardEnabled = echoGuard
        hardwareAecMode = hwAec
        allowVoiceInterrupt = voiceInterrupt
        try {
            enhancer?.setTargetGain(if (boost) 1100 else 0)
            enhancer?.enabled = boost
        } catch (_: Throwable) {}
    }

    private fun activateCommunicationRoutingIfNeeded() = synchronized(audioLock) {
        if (!hardwareAecMode || commModeApplied) return@synchronized
        val am = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@synchronized
        try {
            previousAudioMode = am.mode
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devs = am.availableCommunicationDevices
                val hasExternal = devs.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                if (!hasExternal) {
                    devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let {
                        am.setCommunicationDevice(it)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                if (!am.isWiredHeadsetOn && !am.isBluetoothScoOn) {
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = true
                }
            }
            commModeApplied = true
        } catch (_: Throwable) {
            commModeApplied = false
        }
    }

    private fun restoreAudioRouting() = synchronized(audioLock) {
        if (!commModeApplied) return@synchronized
        val am = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@synchronized
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = false
            }
            previousAudioMode?.let { am.mode = it }
        } catch (_: Throwable) {}
        previousAudioMode = null
        commModeApplied = false
    }

    fun forceInterrupt() {
        echoGate.forceInterruptAndGrantFloor(System.currentTimeMillis())
        audioTrack?.let {
            try {
                it.pause()
                it.flush()
                it.play()
            } catch (_: Throwable) {}
        }
    }

    @SuppressLint("MissingPermission")
    fun startMic() {
        if (recording) return
        activateCommunicationRoutingIfNeeded()
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        val recorder = try {
            val primarySource = if (hardwareAecMode) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.MIC
            val r = AudioRecord(primarySource, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2)
            if (r.state == AudioRecord.STATE_INITIALIZED) r else {
                r.release()
                AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2)
            }
        } catch (_: Throwable) {
            return
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            try { recorder.release() } catch (_: Throwable) {}
            return
        }
        try {
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(recorder.audioSessionId)?.enabled = true
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(recorder.audioSessionId)?.enabled = true
            if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(recorder.audioSessionId)?.enabled = true
        } catch (_: Throwable) {}

        audioRecord = recorder
        recording = true
        try {
            recorder.startRecording()
        } catch (_: Throwable) {
            recording = false
            try { recorder.release() } catch (_: Throwable) {}
            audioRecord = null
            return
        }

        val chunkBytes = 3200
        recordThread = thread(name = "lumendesk-mic") {
            val buf = ByteArray(chunkBytes)
            while (recording) {
                val read = recorder.read(buf, 0, chunkBytes)
                if (read > 0) {
                    var sumSq = 0.0
                    val samples = read / 2
                    var i = 0
                    while (i + 1 < read) {
                        val s = ((buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)).toShort()
                        val norm = s / 32768.0
                        sumSq += norm * norm
                        i += 2
                    }
                    val rms = if (samples > 0) sqrt(sumSq / samples).toFloat() else 0f
                    if (isMuted) {
                        onMicChunk(ByteArray(0), 0f)
                    } else {
                        val decision = echoGate.evaluateMic(
                            micRms = rms,
                            nowMs = System.currentTimeMillis(),
                            echoGuardEnabled = echoGuardEnabled,
                            allowVoiceInterrupt = allowVoiceInterrupt,
                            hardwareAecActive = hardwareAecMode && commModeApplied
                        )
                        if (decision.triggerBargeIn) {
                            // User spoke clearly OVER the AI speaker -> INSTANTLY stop AI playback & yield the floor!
                            interruptPlayback()
                            onUserBargeIn?.invoke()
                        }
                        if (decision.sendMic) {
                            onMicChunk(buf.copyOf(read), rms)
                        } else {
                            onMicChunk(ByteArray(0), 0f)
                        }
                    }
                }
            }
        }
    }

    fun startPlayback() {
        if (audioTrack != null) return
        activateCommunicationRoutingIfNeeded()
        sawFirstNonZeroChunk = false
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4800)

        // USAGE_VOICE_COMMUNICATION routes through the phone's hardware AEC DSP chip (with loudspeaker routing!);
        // automatically falls back to USAGE_MEDIA if an OEM ROM rejects voice-communication AudioTrack!
        val primaryUsage = if (hardwareAecMode) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(primaryUsage)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Throwable) {
            try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 4)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (_: Throwable) { return }
        }

        track.setVolume(1.0f)
        try {
            val le = LoudnessEnhancer(track.audioSessionId)
            le.setTargetGain(if (loudnessBoost) 1100 else 0)
            le.enabled = loudnessBoost
            enhancer = le
        } catch (_: Throwable) {}

        try {
            track.play()
        } catch (_: Throwable) {
            try { track.release() } catch (_: Throwable) {}
            return
        }
        audioTrack = track
    }

    fun playPcm24k(pcmBytes: ByteArray) {
        if (pcmBytes.isEmpty()) return
        if (!sawFirstNonZeroChunk && pcmBytes.size <= 4 && pcmBytes.all { it == 0.toByte() }) return
        sawFirstNonZeroChunk = true
        val track = audioTrack ?: run {
            startPlayback()
            audioTrack
        } ?: return

        val gain = assistantVolume.coerceIn(0f, 1.5f)
        val out = if (gain == 1.0f) {
            pcmBytes
        } else {
            scalePcm16(pcmBytes, gain)
        }
        // Feed exact speaker output RMS into AdaptiveEchoGate so steady echo is suppressed while real barge-in passes!
        val chunkDurationMs = ((out.size / 2L) * 1000L) / 24000L
        var outSq = 0.0
        var idx = 0
        while (idx + 1 < out.size) {
            val s = ((out[idx].toInt() and 0xFF) or (out[idx + 1].toInt() shl 8)).toShort()
            val n = s / 32768.0
            outSq += n * n
            idx += 2
        }
        val outSamples = (out.size / 2).coerceAtLeast(1)
        val outRms = sqrt(outSq / outSamples).toFloat()
        echoGate.onSpeakerOutput(outRms, System.currentTimeMillis(), chunkDurationMs)
        try {
            track.write(out, 0, out.size)
        } catch (_: Throwable) {}
    }

    private fun scalePcm16(input: ByteArray, gain: Float): ByteArray {
        val out = ByteArray(input.size)
        var i = 0
        while (i + 1 < input.size) {
            val sample = ((input[i].toInt() and 0xFF) or (input[i + 1].toInt() shl 8)).toShort()
            val norm = (sample / 32768.0) * gain
            // Gentle soft limiter prevents harsh clipping even at 150% Assistant Volume!
            val limited = if (gain > 1.0f) tanh(norm) else norm.coerceIn(-1.0, 1.0)
            val s = (limited * 32767.0).toInt().coerceIn(-32768, 32767)
            out[i] = (s and 0xFF).toByte()
            out[i + 1] = ((s shr 8) and 0xFF).toByte()
            i += 2
        }
        return out
    }

    fun interruptPlayback() {
        echoGate.onInterrupted()
        audioTrack?.let {
            try {
                it.pause()
                it.flush()
                it.play()
            } catch (_: Throwable) {}
        }
    }

    fun stopAll() {
        recording = false
        echoGate.reset()
        recordThread?.interrupt()
        recordThread = null
        audioRecord?.let {
            try { it.stop() } catch (_: Throwable) {}
            try { it.release() } catch (_: Throwable) {}
        }
        audioRecord = null
        try { enhancer?.release() } catch (_: Throwable) {}
        enhancer = null
        audioTrack?.let {
            try { it.pause(); it.flush(); it.stop() } catch (_: Throwable) {}
            try { it.release() } catch (_: Throwable) {}
        }
        audioTrack = null
        restoreAudioRouting()
    }
}
