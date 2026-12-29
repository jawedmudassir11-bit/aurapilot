package com.lumendesk.stream.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import java.util.Locale

/**
 * Keeps a compact ring buffer of recent frames so LumenDesk can stitch a labeled
 * 2x2 temporal Motion Strip (t-3, t-2, t-1, NOW) in ONE single image for Gemini —
 * giving instant velocity, jump/fall, and movement awareness with zero extra API calls!
 * Also preserves the last 5 frames for Self-Learning Death Replay analysis.
 */
class MotionStripBuffer(private val maxFrames: Int = 5) {
    private data class Entry(val jpeg: ByteArray, val bitmap: Bitmap, val tsMs: Long)

    private val lock = Any()
    private val ring = ArrayDeque<Entry>()

    fun push(source: Bitmap, tsMs: Long = System.currentTimeMillis()) {
        val thumb = scaleThumb(source, 480)
        val jpeg = ScreenGridRenderer.encodeJpeg(thumb, 68)
        synchronized(lock) {
            ring.addLast(Entry(jpeg, thumb, tsMs))
            while (ring.size > maxFrames) {
                ring.removeFirst().bitmap.recycle()
            }
        }
    }

    /** Builds a crisp 960x540 (or aspect-matched) 2x2 temporal grid of the last 4 frames (thread-safe, zero recycled-bitmap crashes!). */
    fun buildStripJpeg(quality: Int = 78): ByteArray? {
        val out: Bitmap
        synchronized(lock) {
            if (ring.isEmpty()) return null
            val snap = ring.takeLast(4).filter { !it.bitmap.isRecycled }
            if (snap.isEmpty()) return null
            val first = snap.first().bitmap
            val cellW = 480
            val cellH = ((first.height.toFloat() / first.width.coerceAtLeast(1)) * cellW).toInt().coerceIn(220, 560)
            out = Bitmap.createBitmap(cellW * 2, cellH * 2, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.rgb(12, 16, 24))

            val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 12, 16, 24) }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(137, 201, 248)
                textSize = 20f
                isFakeBoldText = true
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(160, 33, 216, 247)
                style = Paint.Style.STROKE
                strokeWidth = 3f
            }

            val newestTs = snap.last().tsMs
            val padded = if (snap.size >= 4) snap else List(4 - snap.size) { snap.first() } + snap
            padded.forEachIndexed { idx, entry ->
                val col = idx % 2
                val row = idx / 2
                val dst = Rect(col * cellW, row * cellH, (col + 1) * cellW, (row + 1) * cellH)
                if (!entry.bitmap.isRecycled) canvas.drawBitmap(entry.bitmap, null, dst, null)
                val dt = ((newestTs - entry.tsMs) / 1000f).coerceAtLeast(0f)
                val lbl = if (idx == 3) "NOW" else String.format(Locale.US, "t-%.1fs", dt)
                canvas.drawRect((dst.left + 8).toFloat(), (dst.top + 8).toFloat(), (dst.left + 108).toFloat(), (dst.top + 38).toFloat(), labelBg)
                canvas.drawText(lbl, (dst.left + 16).toFloat(), (dst.top + 30).toFloat(), textPaint)
                canvas.drawRect(dst, borderPaint)
            }
        }
        return try {
            ScreenGridRenderer.encodeJpeg(out, quality)
        } finally {
            out.recycle()
        }
    }

    fun recentJpegs(limit: Int = 5): List<ByteArray> = synchronized(lock) {
        ring.takeLast(limit).map { it.jpeg }
    }

    fun clear() = synchronized(lock) {
        while (ring.isNotEmpty()) ring.removeFirst().bitmap.recycle()
    }

    private fun scaleThumb(src: Bitmap, targetWidth: Int): Bitmap {
        val ratio = targetWidth.toFloat() / src.width.coerceAtLeast(1)
        val w = targetWidth.coerceAtLeast(64)
        val h = (src.height * ratio).toInt().coerceAtLeast(64)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }
}
