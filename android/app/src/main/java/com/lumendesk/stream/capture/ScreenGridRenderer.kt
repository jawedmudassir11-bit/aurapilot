package com.lumendesk.stream.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Exact screen-space interactive element mark produced by AccessibilityService. */
data class UiMark(
    val id: Int,
    val label: String,
    val type: String,
    val resourceId: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val leftNx: Float,
    val topNx: Float,
    val rightNx: Float,
    val bottomNx: Float,
    val centerNx: Float,
    val centerNy: Float,
    val centerPxX: Int,
    val centerPxY: Int
)

object ScreenGridRenderer {
    private val COLS = arrayOf("A", "B", "C", "D", "E", "F", "G", "H", "I", "J")

    /**
     * Renders Set-of-Mark (#1, #2, #3...) exact bounding boxes + exact 10x10 Precision Grid
     * (0.1..0.9 cyan dividers, A·0.05..J·0.95 centers) + optional post-click magenta crosshair!
     */
    fun render(
        source: Bitmap,
        drawGrid: Boolean,
        marks: List<UiMark> = emptyList(),
        markerNx: Float? = null,
        markerNy: Float? = null,
        markerLabel: String? = null
    ): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = max(1f, w / 640f) }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(188, 23, 27, 36) }
        val textSize = max(10.5f, w / 60f)
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(33, 216, 247)
            this.textSize = max(9f, textSize - 1.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        if (drawGrid) {
            // Crisp 20x20 Precision Sub-Grid: minor 0.05 ticks so AI reads exact centers without guessing!
            val minorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(42, 33, 216, 247)
                strokeWidth = max(0.8f, w / 960f)
            }
            for (m in 1..19 step 2) {
                val f = m / 20f
                canvas.drawLine(f * w, 0f, f * w, h, minorPaint)
                canvas.drawLine(0f, f * h, w, f * h, minorPaint)
            }

            // Major 10x10 Razor-Sharp Lines (0.5 axis highlighted bright cyan!)
            for (i in 1..9) {
                val f = i / 10f
                linePaint.strokeWidth = if (i == 5) max(2.2f, w / 420f) else max(1.4f, w / 620f)
                linePaint.color = if (i == 5) Color.argb(185, 33, 216, 247) else Color.argb(102, 56, 148, 245)
                canvas.drawLine(f * w, 0f, f * w, h, linePaint)
                canvas.drawLine(0f, f * h, w, f * h, linePaint)

                val divLbl = String.format(Locale.US, "%.1f", f)
                val dw = divPaint.measureText(divLbl)
                val bx = (f * w - dw / 2f).coerceIn(2f, w - dw - 4f)
                val bRect = RectF(bx - 3f, h - textSize - 10f, bx + dw + 3f, h - 4f)
                canvas.drawRoundRect(bRect, 4f, 4f, bgPaint)
                canvas.drawText(divLbl, bx, bRect.bottom - 3f, divPaint)

                val ry = (f * h + divPaint.textSize / 3f).coerceIn(textSize + 4f, h - 6f)
                val rRect = RectF(w - dw - 10f, ry - divPaint.textSize - 2f, w - 2f, ry + 4f)
                canvas.drawRoundRect(rRect, 4f, 4f, bgPaint)
                canvas.drawText(divLbl, rRect.left + 4f, ry, divPaint)
            }

            // Center crosshair marker at exact (0.50, 0.50)
            val midPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(210, 33, 216, 247)
                style = Paint.Style.STROKE
                strokeWidth = max(1.6f, w / 520f)
            }
            canvas.drawCircle(w * 0.5f, h * 0.5f, max(6f, w / 110f), midPaint)

            for (i in 0..9) {
                val cv = (i + 0.5f) / 10f
                val cx = cv * w
                val lbl = "${COLS[i]}·${String.format(Locale.US, "%.2f", cv)}"
                val lw = labelPaint.measureText(lbl)
                val tx = (cx - lw / 2f).coerceIn(2f, w - lw - 4f)
                val tRect = RectF(tx - 3f, 4f, tx + lw + 3f, textSize + 10f)
                canvas.drawRoundRect(tRect, 4f, 4f, bgPaint)
                canvas.drawText(lbl, tx, tRect.bottom - 3f, labelPaint)

                val cy = cv * h
                val rlbl = "${i + 1}·${String.format(Locale.US, "%.2f", cv)}"
                val rw = labelPaint.measureText(rlbl)
                val ty = (cy + textSize / 3f).coerceIn(textSize + 14f, h - textSize - 12f)
                val rRect = RectF(4f, ty - textSize - 1f, rw + 10f, ty + 4f)
                canvas.drawRoundRect(rRect, 4f, 4f, bgPaint)
                canvas.drawText(rlbl, rRect.left + 3f, ty, labelPaint)
            }
        }

        // Set-of-Mark (#1, #2, #3...) exact accessibility bounding boxes & numbered pills!
        if (marks.isNotEmpty()) {
            val boxStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1.4f, w / 460f)
            }
            val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG)
            val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                this.textSize = max(10f, w / 64f)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            for (m in marks.take(60)) {
                val l = (m.leftNx * w).coerceIn(0f, w - 1f)
                val t = (m.topNx * h).coerceIn(0f, h - 1f)
                val r = (m.rightNx * w).coerceIn(l + 2f, w)
                val b = (m.bottomNx * h).coerceIn(t + 2f, h)
                val accent = when {
                    m.editable -> Color.rgb(33, 216, 247)
                    m.clickable -> Color.rgb(56, 130, 246)
                    else -> Color.rgb(137, 201, 248)
                }
                boxStroke.color = Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent))
                canvas.drawRoundRect(RectF(l, t, r, b), 5f, 5f, boxStroke)

                val tag = "#${m.id}"
                val tw = badgeText.measureText(tag)
                val th = badgeText.textSize
                val bl = l.coerceIn(2f, max(2f, w - tw - 10f))
                val bt = (t - th * 0.45f).coerceIn(2f, max(2f, h - th - 6f))
                badgeBg.color = Color.argb(228, 18, 52, 128)
                val pill = RectF(bl, bt, bl + tw + 7f, bt + th + 4f)
                canvas.drawRoundRect(pill, 4f, 4f, badgeBg)
                canvas.drawText(tag, pill.left + 3.5f, pill.bottom - 3f, badgeText)
            }
        }

        // Optional post-click verification crosshair showing EXACT pixel hit!
        if (markerNx != null && markerNy != null) {
            val mx = markerNx.coerceIn(0f, 1f) * w
            val my = markerNy.coerceIn(0f, 1f) * h
            val r = max(16f, w / 32f)
            val mPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(255, 62, 115)
                style = Paint.Style.STROKE
                strokeWidth = max(3f, w / 210f)
            }
            canvas.drawCircle(mx, my, r, mPaint)
            canvas.drawLine(mx - r * 1.75f, my, mx - r * 0.35f, my, mPaint)
            canvas.drawLine(mx + r * 0.35f, my, mx + r * 1.75f, my, mPaint)
            canvas.drawLine(mx, my - r * 1.75f, mx, my - r * 0.35f, mPaint)
            canvas.drawLine(mx, my + r * 0.35f, mx, my + r * 1.75f, mPaint)
            canvas.drawCircle(mx, my, max(3f, w / 180f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })

            val tag = markerLabel ?: String.format(Locale.US, "HIT (%.3f,%.3f)", markerNx, markerNy)
            val tw = labelPaint.measureText(tag)
            val tx = (mx + r + 8f).let { if (it + tw + 12f > w) mx - r - tw - 16f else it }.coerceIn(4f, max(4f, w - tw - 12f))
            val ty = (my - labelPaint.textSize / 2f).coerceIn(labelPaint.textSize + 8f, max(labelPaint.textSize + 8f, h - 18f))
            val tagBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(232, 210, 36, 86) }
            canvas.drawRoundRect(RectF(tx - 4f, ty - labelPaint.textSize - 2f, tx + tw + 6f, ty + 6f), 5f, 5f, tagBg)
            canvas.drawText(tag, tx, ty, labelPaint)
        }
        return out
    }

    /**
     * Sub-pixel 500x500 magnified reticle crop with exact normalized coordinate rulers along top/left
     * so non-labeled canvas/game buttons can be targeted pixel-perfectly!
     */
    fun zoomCrop(
        source: Bitmap,
        nx: Float,
        ny: Float,
        cropFraction: Float = 0.22f,
        outSize: Int = 500
    ): Bitmap {
        val fw = source.width
        val fh = source.height
        val cnx = nx.coerceIn(0f, 1f)
        val cny = ny.coerceIn(0f, 1f)
        val side = max(84, (min(fw, fh) * cropFraction.coerceIn(0.08f, 0.50f)).roundToInt())
        val cx = (cnx * fw).roundToInt()
        val cy = (cny * fh).roundToInt()
        val left = (cx - side / 2).coerceIn(0, max(0, fw - side))
        val top = (cy - side / 2).coerceIn(0, max(0, fh - side))
        val cropW = min(side, fw - left)
        val cropH = min(side, fh - top)

        val cropped = Bitmap.createBitmap(source, left, top, cropW, cropH)
        val scaled = Bitmap.createScaledBitmap(cropped, outSize, outSize, true)
        if (cropped != source) cropped.recycle()

        val canvas = Canvas(scaled)
        val lNx = left.toFloat() / fw
        val tNx = top.toFloat() / fh
        val rNx = (left + cropW).toFloat() / fw
        val bNx = (top + cropH).toFloat() / fh

        // Draw fine coordinate ruler ticks (0.01 micro-lines + bold 0.02 labels!)
        val microPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(46, 255, 255, 255)
            strokeWidth = 0.8f
        }
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(135, 33, 216, 247)
            strokeWidth = 1.4f
        }
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(33, 216, 247)
            textSize = 13.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(220, 14, 18, 28) }

        var mx = ((lNx * 100f).toInt() + 1) / 100f
        while (mx < rNx) {
            val sx = ((mx - lNx) / (rNx - lNx)) * outSize
            canvas.drawLine(sx, 0f, sx, outSize.toFloat(), microPaint)
            mx += 0.01f
        }
        var my = ((tNx * 100f).toInt() + 1) / 100f
        while (my < bNx) {
            val sy = ((my - tNx) / (bNx - tNx)) * outSize
            canvas.drawLine(0f, sy, outSize.toFloat(), sy, microPaint)
            my += 0.01f
        }

        val xStart = ((lNx * 50f).toInt() + 1) / 50f
        var vx = xStart
        while (vx < rNx) {
            val sx = ((vx - lNx) / (rNx - lNx)) * outSize
            canvas.drawLine(sx, 0f, sx, outSize.toFloat(), gridPaint)
            val s = String.format(Locale.US, "%.2f", vx)
            val tw = tickPaint.measureText(s)
            canvas.drawRoundRect(RectF(sx - tw / 2f - 2f, 2f, sx + tw / 2f + 2f, 19f), 3f, 3f, pillBg)
            canvas.drawText(s, sx - tw / 2f, 15f, tickPaint)
            vx += 0.02f
        }
        val yStart = ((tNx * 50f).toInt() + 1) / 50f
        var vy = yStart
        while (vy < bNx) {
            val sy = ((vy - tNx) / (bNx - tNx)) * outSize
            canvas.drawLine(0f, sy, outSize.toFloat(), sy, gridPaint)
            val s = String.format(Locale.US, "%.2f", vy)
            val tw = tickPaint.measureText(s)
            canvas.drawRoundRect(RectF(2f, sy - 9f, tw + 8f, sy + 8f), 3f, 3f, pillBg)
            canvas.drawText(s, 5f, sy + 4f, tickPaint)
            vy += 0.02f
        }

        // Exact reticle centered on target (nx, ny)
        val relX = ((cx - left).toFloat() / max(1, cropW)) * outSize
        val relY = ((cy - top).toFloat() / max(1, cropH)) * outSize
        val reticle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 62, 115)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawCircle(relX, relY, 20f, reticle)
        canvas.drawLine(relX - 38f, relY, relX - 5f, relY, reticle)
        canvas.drawLine(relX + 5f, relY, relX + 38f, relY, reticle)
        canvas.drawLine(relX, relY - 38f, relX, relY - 5f, reticle)
        canvas.drawLine(relX, relY + 5f, relX, relY + 38f, reticle)
        canvas.drawCircle(relX, relY, 2.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })

        val tag = String.format(Locale.US, "3x (%.3f,%.3f) X[%.2f..%.2f] Y[%.2f..%.2f]", cnx, cny, lNx, rNx, tNx, bNx)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val tw = tp.measureText(tag)
        canvas.drawRoundRect(RectF(8f, outSize - 32f, tw + 18f, outSize - 8f), 6f, 6f, pillBg)
        canvas.drawText(tag, 13f, outSize - 15f, tp)
        return scaled
    }

    fun encodeJpeg(bitmap: Bitmap, quality: Int = 66): ByteArray {
        val bos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 92), bos)
        return bos.toByteArray()
    }

    fun extractLumaThumb(bitmap: Bitmap, w: Int = 32, h: Int = 18): IntArray {
        val tiny = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val px = IntArray(w * h)
        tiny.getPixels(px, 0, w, 0, 0, w, h)
        if (tiny != bitmap) tiny.recycle()
        return IntArray(px.size) { i ->
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            (r * 77 + g * 150 + b * 29) shr 8
        }
    }

    fun diffPct(prev: IntArray?, cur: IntArray): Float {
        if (prev == null || prev.size != cur.size) return 100f
        var sum = 0L
        for (i in cur.indices) sum += abs(cur[i] - prev[i])
        return (sum.toFloat() / (cur.size * 255f)) * 100f
    }
}
