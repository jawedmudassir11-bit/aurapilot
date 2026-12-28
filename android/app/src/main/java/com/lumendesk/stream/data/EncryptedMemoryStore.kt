package com.lumendesk.stream.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted Local Context Memory (AES-256-GCM backed by AndroidKeyStore).
 * Zero cloud sync — supports voice/text recall and 1-tap "Forget This App"!
 */
class EncryptedMemoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("lumendesk_enc_memory", Context.MODE_PRIVATE)
    private val alias = "lumendesk_mem_aes_v1"

    fun remember(appKey: String, note: String): JSONObject {
        val k = appKey.trim().lowercase(Locale.US).ifEmpty { "global" }.take(48)
        val root = loadDecrypted()
        val arr = root.optJSONArray(k) ?: JSONArray()
        arr.put(JSONObject().put("text", note.trim().take(240)).put("ts", System.currentTimeMillis()))
        while (arr.length() > 30) arr.remove(0)
        root.put(k, arr)
        saveEncrypted(root)
        return JSONObject().put("ok", true).put("app", k).put("count", arr.length()).put("encrypted", true)
    }

    fun recall(appKey: String): JSONObject {
        val k = appKey.trim().lowercase(Locale.US)
        val root = loadDecrypted()
        return JSONObject().put("ok", true).put("app", k).put("notes", root.optJSONArray(k) ?: JSONArray()).put("encrypted", true)
    }

    fun search(query: String): JSONObject {
        val q = query.trim().lowercase(Locale.US)
        val root = loadDecrypted()
        val hits = JSONArray()
        val keys = root.keys()
        while (keys.hasNext()) {
            val app = keys.next()
            val arr = root.optJSONArray(app) ?: continue
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val txt = obj.optString("text")
                if (q.isEmpty() || app.contains(q) || txt.lowercase(Locale.US).contains(q)) {
                    hits.put(JSONObject().put("app", app).put("text", txt))
                }
            }
        }
        return JSONObject().put("ok", true).put("count", hits.length()).put("hits", hits)
    }

    fun forgetApp(appKey: String): JSONObject {
        val k = appKey.trim().lowercase(Locale.US)
        val root = loadDecrypted()
        root.remove(k)
        saveEncrypted(root)
        return JSONObject().put("ok", true).put("forgot", k)
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun saveEncrypted(obj: JSONObject) {
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ct = cipher.doFinal(obj.toString().toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString("ct", Base64.encodeToString(ct, Base64.NO_WRAP))
                .apply()
        } catch (_: Throwable) {}
    }

    private fun loadDecrypted(): JSONObject {
        return try {
            val ivB64 = prefs.getString("iv", null) ?: return JSONObject()
            val ctB64 = prefs.getString("ct", null) ?: return JSONObject()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
            val plain = String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8)
            JSONObject(plain)
        } catch (_: Throwable) {
            JSONObject()
        }
    }
}
