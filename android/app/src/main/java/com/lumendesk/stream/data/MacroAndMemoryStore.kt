package com.lumendesk.stream.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local on-device Macro Recorder & Per-App Memory store (private SharedPreferences, zero cloud upload).
 */
class MacroAndMemoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("lumendesk_macros_memory", Context.MODE_PRIVATE)

    fun saveMacro(name: String, steps: JSONArray): JSONObject {
        val clean = name.trim().take(40).ifEmpty { "Macro" }
        val all = loadMacrosObj()
        all.put(clean, steps)
        prefs.edit().putString("macros_json", all.toString()).apply()
        return JSONObject().put("ok", true).put("name", clean).put("steps", steps.length())
    }

    fun getMacro(name: String): JSONArray? = loadMacrosObj().optJSONArray(name.trim())

    fun listMacrosJson(): JSONObject {
        val all = loadMacrosObj()
        val arr = JSONArray()
        val it = all.keys()
        while (it.hasNext()) {
            val k = it.next()
            arr.put(JSONObject().put("name", k).put("steps", all.optJSONArray(k)?.length() ?: 0))
        }
        return JSONObject().put("ok", true).put("count", arr.length()).put("macros", arr)
    }

    fun deleteMacro(name: String): JSONObject {
        val all = loadMacrosObj()
        all.remove(name.trim())
        prefs.edit().putString("macros_json", all.toString()).apply()
        return JSONObject().put("ok", true).put("deleted", name.trim())
    }

    fun rememberNote(appKey: String, note: String): JSONObject {
        val k = appKey.trim().lowercase().take(48).ifEmpty { "global" }
        val mem = loadMemoryObj()
        val arr = mem.optJSONArray(k) ?: JSONArray()
        arr.put(note.trim().take(200))
        while (arr.length() > 15) arr.remove(0)
        mem.put(k, arr)
        prefs.edit().putString("memory_json", mem.toString()).apply()
        return JSONObject().put("ok", true).put("app", k).put("notesCount", arr.length())
    }

    fun getAppMemory(appKey: String): JSONObject {
        val k = appKey.trim().lowercase()
        val mem = loadMemoryObj()
        val notes = mem.optJSONArray(k) ?: JSONArray()
        return JSONObject().put("ok", true).put("app", k).put("notes", notes)
    }

    private fun loadMacrosObj(): JSONObject = try {
        JSONObject(prefs.getString("macros_json", "{}").orEmpty())
    } catch (_: Throwable) { JSONObject() }

    private fun loadMemoryObj(): JSONObject = try {
        JSONObject(prefs.getString("memory_json", "{}").orEmpty())
    } catch (_: Throwable) { JSONObject() }
}
