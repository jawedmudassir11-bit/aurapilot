package com.lumendesk.stream.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

data class OcrHit(
    val text: String,
    val centerNx: Float,
    val centerNy: Float,
    val centerPxX: Int,
    val centerPxY: Int
)

/**
 * Zero-API offline on-device OCR (Google ML Kit Latin) — reads text inside games, WebViews,
 * images, and PDFs where AccessibilityNodeInfo returns zero labels!
 */
object OfflineOcrEngine {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun scanAll(bitmap: Bitmap, maxItems: Int = 35): List<OcrHit> =
        suspendCancellableCoroutine { cont ->
            val img = InputImage.fromBitmap(bitmap, 0)
            val fw = bitmap.width.coerceAtLeast(1)
            val fh = bitmap.height.coerceAtLeast(1)
            recognizer.process(img)
                .addOnSuccessListener { visionText ->
                    val hits = mutableListOf<OcrHit>()
                    for (block in visionText.textBlocks) {
                        for (line in block.lines) {
                            if (hits.size >= maxItems) break
                            val box = line.boundingBox ?: continue
                            val txt = line.text.trim()
                            if (txt.isEmpty()) continue
                            val cx = (box.exactCenterX() / fw).coerceIn(0f, 1f)
                            val cy = (box.exactCenterY() / fh).coerceIn(0f, 1f)
                            hits.add(OcrHit(txt.take(64), cx, cy, box.centerX(), box.centerY()))
                        }
                        if (hits.size >= maxItems) break
                    }
                    if (cont.isActive) cont.resume(hits)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }

    suspend fun findBest(bitmap: Bitmap, query: String): OcrHit? {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return null
        val all = scanAll(bitmap, 60)
        return all.firstOrNull { it.text.lowercase(Locale.US) == q }
            ?: all.firstOrNull { it.text.lowercase(Locale.US).startsWith(q) }
            ?: all.firstOrNull { it.text.lowercase(Locale.US).contains(q) }
    }

    suspend fun scanJson(bitmap: Bitmap, maxItems: Int = 35): JSONObject {
        val hits = scanAll(bitmap, maxItems)
        val arr = JSONArray()
        for (h in hits) {
            arr.put(
                JSONObject()
                    .put("text", h.text)
                    .put("nx", ((h.centerNx * 1000f).roundToInt()) / 1000f)
                    .put("ny", ((h.centerNy * 1000f).roundToInt()) / 1000f)
            )
        }
        return JSONObject().put("ok", true).put("count", hits.size).put("items", arr)
    }
}
