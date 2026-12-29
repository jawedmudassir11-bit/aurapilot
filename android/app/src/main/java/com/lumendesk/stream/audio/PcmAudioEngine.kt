package com.lumendesk.stream.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.NoiseSuppressor
import kotlin.concurrent.thread
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-JVM Acoustic Echo Gate so loud USAGE_MEDIA speaker playback NEVER loops back
 * into the mic and causes the AI to transcribe or reply to itself!
 */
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
 * Loud, crystal-clear, ZERO-LOOPBACK PCM audio engine for Android:
 * - Uses USAGE_MEDIA + CONTENT_TYPE_SPEECH so voice plays out the LOUD bottom stereo speaker.
 * - Applies LoudnessEnhancer (+11 dB optional boost) + independent Assistant Volume slider (0..150%)
 *   with smooth tanh soft-limiting so loud speech never clips or distorts.
 * - Smart Half-Duplex Echo Guard suppresses mic streaming while AI audio is playing (+550ms
 *   room-reverb hangover) because Android's AEC doesn't cancel USAGE_MEDIA speaker output!
 */
class PcmAudioEngine(
    private val onMicChunk: (pcm16kBytes: ByteArray, rms: Float) -> Unit
) {
    @Volatile private var recording = false
    @Volatile var isMuted = false
    @Volatile var echoGuardEnabled: Boolean = true
    @Volatile var assistantVolume: Float = 1.25f
    @Volatile var loudnessBoost: Boolean = true
    @Volatile private var playEndTimeMs: Long = 0L

    private var recordThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var enhancer: LoudnessEnhancer? = null
    private var sawFirstNonZeroChunk = false

    fun applyOutputSettings(volume: Float, boost: Boolean, echoGuard: Boolean = echoGuardEnabled) {
        assistantVolume = volume.coerceIn(0f, 1.5f)
        loudnessBoost = boost
        echoGuardEnabled = echoGuard
        try {
            enhancer?.setTargetGain(if (boost) 1100 else 0)
            enhancer?.enabled = boost
        } catch (_: Throwable) {}
    }

    fun isAiSpeaking(nowMs: Long = System.currentTimeMillis()): Boolean =
        EchoGuard.shouldSuppressMic(echoGuardEnabled, nowMs, playEndTimeMs)

    @SuppressLint("MissingPermission")
    fun startMic() {
        if (recording) return
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return
        }
        try {
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(recorder.audioSessionId)?.enabled = true
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(recorder.audioSessionId)?.enabled = true
            if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(recorder.audioSessionId)?.enabled = true
        } catch (_: Throwable) {}

        audioRecord = recorder
        recording = true
        recorder.startRecording()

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
                    val gated = EchoGuard.shouldSuppressMic(echoGuardEnabled, System.currentTimeMillis(), playEndTimeMs)
                    if (isMuted || gated) {
                        // Drop speaker loopback audio while AI is speaking (+550ms hangover) so it NEVER echoes into chat!
                        onMicChunk(ByteArray(0), 0f)
                    } else {
                        onMicChunk(buf.copyOf(read), rms)
                    }
                }
            }
        }
    }

    fun startPlayback() {
        if (audioTrack != null) return
        sawFirstNonZeroChunk = false
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4800)

        // USAGE_MEDIA routes loudly to bottom stereo speakers (never stuck in quiet earpiece!)
        val track = AudioTrack.Builder()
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

        track.setVolume(1.0f)
        try {
            val le = LoudnessEnhancer(track.audioSessionId)
            le.setTargetGain(if (loudnessBoost) 1100 else 0)
            le.enabled = loudnessBoost
            enhancer = le
        } catch (_: Throwable) {}

        track.play()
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
        // Track exact playback end timestamp so EchoGuard blocks mic loopback while speakers play!
        val chunkDurationMs = ((out.size / 2L) * 1000L) / 24000L
        val now = System.currentTimeMillis()
        playEndTimeMs = maxOf(playEndTimeMs, now) + chunkDurationMs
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
        playEndTimeMs = 0L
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
        playEndTimeMs = 0L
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
    }
}
