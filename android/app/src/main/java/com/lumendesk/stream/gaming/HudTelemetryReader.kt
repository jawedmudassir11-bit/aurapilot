package com.lumendesk.stream.gaming

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.lumendesk.stream.ocr.OfflineOcrEngine
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * On-device HUD Telemetry Reader — reads exact live numbers (Score, Moves, Timer, Wave) via
 * ML Kit OCR and HP/Mana/Stamina % via HSV color-bar fill scanning over pinned HUD regions!
 */
class HudTelemetryReader(context: Context) {
    private val prefs = context.getSharedPreferences("lumendesk_hud_regions", Context.MODE_PRIVATE)

    fun saveRegion(gameId: String, name: String, leftNx: Float, topNx: Float, rightNx: Float, bottomNx: Float, mode: String = "ocr"): JSONObject {
        val all = loadAll()
        val g = all.optJSONObject(gameId.lowercase(Locale.US)) ?: JSONObject()
        g.put(
            name.lowercase(Locale.US),
            JSONObject()
                .put("l", leftNx.coerceIn(0f, 0.98f))
                .put("t", topNx.coerceIn(0f, 0.98f))
                .put("r", rightNx.coerceIn(0.02f, 1f))
                .put("b", bottomNx.coerceIn(0.02f, 1f))
                .put("mode", mode) // "ocr" or "bar"
        )
        all.put(gameId.lowercase(Locale.US), g)
        prefs.edit().putString("hud_json", all.toString()).apply()
        return JSONObject().put("ok", true).put("game", gameId).put("region", name).put("mode", mode)
    }

    suspend fun readAll(gameId: String, frame: Bitmap): JSONObject {
        val g = loadAll().optJSONObject(gameId.lowercase(Locale.US)) ?: JSONObject()
        val result = JSONObject()
        val keys = g.keys()
        val fw = frame.width
        val fh = frame.height
        while (keys.hasNext()) {
            val k = keys.next()
            val reg = g.optJSONObject(k) ?: continue
            val l = (reg.optDouble("l") * fw).toInt().coerceIn(0, fw - 2)
            val t = (reg.optDouble("t") * fh).toInt().coerceIn(0, fh - 2)
            val r = (reg.optDouble("r") * fw).toInt().coerceIn(l + 2, fw)
            val b = (reg.optDouble("b") * fh).toInt().coerceIn(t + 2, fh)
            val crop = Bitmap.createBitmap(frame, l, t, r - l, b - t)
            try {
                if (reg.optString("mode") == "bar") {
                    result.put(k, "${estimateBarFillPct(crop)}%")
                } else {
                    val hits = OfflineOcrEngine.scanAll(crop, 8)
                    result.put(k, hits.joinToString(" ") { it.text }.trim())
                }
            } finally {
                crop.recycle()
            }
        }
        return JSONObject().put("ok", true).put("game", gameId).put("telemetry", result)
    }

    private fun estimateBarFillPct(bar: Bitmap): Int {
        val midY = bar.height / 2
        val hsv = FloatArray(3)
        var filled = 0
        for (x in 0 until bar.width) {
            Color.colorToHSV(bar.getPixel(x, midY), hsv)
            // Saturated bright pixels represent active bar fill (red/green/cyan/gold/blue)
            if (hsv[1] >= 0.35f && hsv[2] >= 0.35f) filled++
        }
        return ((filled * 100f) / bar.width.coerceAtLeast(1)).toInt().coerceIn(0, 100)
    }

    fun listRegionsJson(gameId: String): JSONArray {
        val g = loadAll().optJSONObject(gameId.lowercase(Locale.US)) ?: return JSONArray()
        val arr = JSONArray()
        val it = g.keys()
        while (it.hasNext()) arr.put(it.next())
        return arr
    }

    private fun loadAll(): JSONObject = try {
        JSONObject(prefs.getString("hud_json", "{}").orEmpty())
    } catch (_: Throwable) { JSONObject() }
}
