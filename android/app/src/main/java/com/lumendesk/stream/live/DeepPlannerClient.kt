package com.lumendesk.stream.live

import android.util.Base64
import com.lumendesk.stream.data.ApiKeyPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Paired Frontier Reasoning Brain (default: gemini-4-carbon; selectable gemini-4-neon / gemini-helium / custom).
 * Uses the unlimited ApiKeyPool with automatic failover across keys on quota / 429 / 503 errors!
 * Calls v1beta /interactions first (with clean :generateContent fallback for legacy/custom model IDs).
 */
class DeepPlannerClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun analyzeAndPlan(
        plannerModel: String,
        goal: String,
        screenshotJpeg: ByteArray?,
        marksJson: String
    ): JSONObject {
        val model = plannerModel.trim().removePrefix("models/").ifBlank { "gemini-4-carbon" }
        val maxAttempts = ApiKeyPool.size().coerceAtLeast(1)
        var lastError = "No API keys configured"

        val systemPrompt = """
            You are LumenDesk Deep Planner ($model), paired with a fast real-time voice/action Live model on Android.
            Inspect the screenshot (with Set-of-Mark #ID boxes and exact 10x10 grid ticks) plus the JSON mark table,
            and return a crisp, exact, pixel-perfect execution plan!
            Prefer `click_mark(id)` when a #mark covers the target; otherwise give exact normalized `(nx, ny)` coords (3 decimals).
            Keep the plan concise, ordered, and unambiguous so the Live model executes it immediately with zero mis-clicks.
        """.trimIndent()

        val userPrompt = "Goal: $goal\n\nVisible UI Marks:\n${marksJson.take(4500)}"
        val b64 = screenshotJpeg?.let { Base64.encodeToString(it, Base64.NO_WRAP) }

        for (attempt in 0 until maxAttempts) {
            val key = if (attempt == 0) ApiKeyPool.currentHealthyKey() else ApiKeyPool.rotateNext()
            if (key == null) break

            val res = callInteractionsApi(model, key, systemPrompt, userPrompt, b64)
            if (res.first == 200) {
                ApiKeyPool.markSuccess(key)
                return JSONObject()
                    .put("ok", true)
                    .put("model", model)
                    .put("keyIndex", ApiKeyPool.activeDisplayIndex())
                    .put("plan", res.second)
            }

            // Fallback to :generateContent if /interactions rejects endpoint/model format
            if (res.first == 404 || (res.first == 400 && !res.second.lowercase().contains("api key"))) {
                val fb = callGenerateContentFallback(model, key, systemPrompt, userPrompt, b64)
                if (fb.first == 200) {
                    ApiKeyPool.markSuccess(key)
                    return JSONObject()
                        .put("ok", true)
                        .put("model", model)
                        .put("keyIndex", ApiKeyPool.activeDisplayIndex())
                        .put("plan", fb.second)
                }
                lastError = "HTTP ${fb.first}: ${fb.second.take(180)}"
                val rotated = ApiKeyPool.markFailure(key, fb.second, httpCode = fb.first)
                if (!rotated) break
            } else {
                lastError = "HTTP ${res.first}: ${res.second.take(180)}"
                val rotated = ApiKeyPool.markFailure(key, res.second, httpCode = res.first)
                if (!rotated) break
            }
        }
        return JSONObject().put("ok", false).put("model", model).put("error", lastError)
    }

    private fun callInteractionsApi(
        model: String,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageB64: String?
    ): Pair<Int, String> {
        val inputArr = JSONArray().put(JSONObject().put("text", userPrompt))
        if (imageB64 != null) {
            inputArr.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().put("mime_type", "image/jpeg").put("data", imageB64)
                )
            )
        }
        val body = JSONObject()
            .put("model", model)
            .put("store", false)
            .put("system_instruction", systemPrompt)
            .put("input", inputArr)

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/interactions")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody(jsonType))
            .build()

        return try {
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return resp.code to raw
                200 to extractTextFromInteraction(raw)
            }
        } catch (e: Throwable) {
            0 to (e.message ?: "Network error")
        }
    }

    private fun callGenerateContentFallback(
        model: String,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageB64: String?
    ): Pair<Int, String> {
        val parts = JSONArray().put(JSONObject().put("text", userPrompt))
        if (imageB64 != null) {
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().put("mimeType", "image/jpeg").put("data", imageB64)
                )
            )
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody(jsonType))
            .build()

        return try {
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return resp.code to raw
                val j = JSONObject(raw)
                val pArr = j.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                val sb = StringBuilder()
                if (pArr != null) {
                    for (i in 0 until pArr.length()) {
                        pArr.optJSONObject(i)?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
                            if (sb.isNotEmpty()) sb.append('\n')
                            sb.append(it)
                        }
                    }
                }
                200 to sb.toString().ifBlank { raw.take(400) }
            }
        } catch (e: Throwable) {
            0 to (e.message ?: "Network error")
        }
    }

    private fun extractTextFromInteraction(raw: String): String {
        val root = try { JSONObject(raw) } catch (_: Throwable) { return raw.take(500) }
        val sb = StringBuilder()
        val steps = root.optJSONArray("steps")
        if (steps != null) {
            for (i in steps.length() - 1 downTo 0) {
                val step = steps.optJSONObject(i) ?: continue
                val type = step.optString("type")
                if (type == "model_output" || type.isEmpty()) {
                    val content = step.optJSONArray("content")
                    if (content != null) {
                        for (j in 0 until content.length()) {
                            val c = content.optJSONObject(j) ?: continue
                            c.optString("text").takeIf { it.isNotEmpty() }?.let {
                                if (sb.isNotEmpty()) sb.append('\n')
                                sb.append(it)
                            }
                        }
                    } else {
                        step.optString("text").takeIf { it.isNotEmpty() }?.let { sb.append(it) }
                    }
                    if (sb.isNotEmpty()) break
                }
            }
        }
        if (sb.isEmpty()) {
            root.optString("output_text").takeIf { it.isNotEmpty() }?.let { sb.append(it) }
        }
        return sb.toString().ifBlank { raw.take(500) }
    }
}
