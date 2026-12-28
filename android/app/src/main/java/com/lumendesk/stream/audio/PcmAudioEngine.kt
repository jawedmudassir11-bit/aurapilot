package com.lumendesk.stream.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import kotlin.concurrent.thread
import kotlin.math.sqrt

class PcmAudioEngine(
    private val onMicChunk: (pcm16kBytes: ByteArray, rms: Float) -> Unit
) {
    @Volatile private var recording = false
    @Volatile var isMuted = false
    private var recordThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var sawFirstNonZeroChunk = false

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
        } catch (_: Throwable) {}

        audioRecord = recorder
        recording = true
        recorder.startRecording()

        // 100ms chunks = 1600 samples * 2 bytes = 3200 bytes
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

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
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
            .setBufferSizeInBytes(minBuf * 3)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track.play()
        audioTrack = track
    }

    fun playPcm24k(pcmBytes: ByteArray) {
        if (pcmBytes.isEmpty()) return
        // Per Gemini Live API best practices, skip tiny leading all-zero chunks
        if (!sawFirstNonZeroChunk && pcmBytes.size <= 4 && pcmBytes.all { it == 0.toByte() }) return
        sawFirstNonZeroChunk = true
        val track = audioTrack ?: run {
            startPlayback()
            audioTrack
        } ?: return
        try {
            track.write(pcmBytes, 0, pcmBytes.size)
        } catch (_: Throwable) {}
    }

    fun interruptPlayback() {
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
        recordThread?.interrupt()
        recordThread = null
        audioRecord?.let {
            try { it.stop() } catch (_: Throwable) {}
            try { it.release() } catch (_: Throwable) {}
        }
        audioRecord = null
        audioTrack?.let {
            try { it.pause(); it.flush(); it.stop() } catch (_: Throwable) {}
            try { it.release() } catch (_: Throwable) {}
        }
        audioTrack = null
    }
}
