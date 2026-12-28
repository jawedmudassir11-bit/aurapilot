package com.lumendesk.stream.sync

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.lumendesk.stream.accessibility.LumenAccessibilityService
import com.lumendesk.stream.device.DeviceControlEngine
import com.lumendesk.stream.ui.StreamState
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * Optional PC <-> Phone Sync Bridge (port 47922, Bearer-token protected, OFF by default!).
 * Works cleanly over USB (`adb forward tcp:47922 tcp:47922`) or Tailscale/local Wi-Fi so
 * macOS/Windows LumenDesk, Antigravity, or Claude Code can share clipboard & trigger phone actions.
 */
class PhoneSyncServer(
    private val context: Context,
    private val frameProvider: () -> ByteArray?
) {
    private val prefs = context.getSharedPreferences("lumendesk_phone_sync", Context.MODE_PRIVATE)
    private var serverSocket: ServerSocket? = null
    @Volatile var isRunning = false
        private set

    fun getOrCreateToken(): String {
        val cur = prefs.getString("sync_token", "").orEmpty()
        if (cur.length >= 24) return cur
        val bytes = ByteArray(18)
        SecureRandom().nextBytes(bytes)
        val tok = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString("sync_token", tok).apply()
        return tok
    }

    fun start(port: Int = 47922) {
        if (isRunning) return
        val expected = getOrCreateToken()
        isRunning = true
        thread(name = "lumendesk-phone-sync", isDaemon = true) {
            try {
                // Bind loopback by default so it's USB adb-forward safe (zero exposure on public Wi-Fi!)
                val ss = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
                serverSocket = ss
                while (isRunning) {
                    val sock = try { ss.accept() } catch (_: Throwable) { break }
                    thread(isDaemon = true) { handle(sock, expected) }
                }
            } catch (_: Throwable) {
            } finally {
                isRunning = false
            }
        }
    }

    fun stop() {
        isRunning = false
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
    }

    private fun handle(sock: Socket, expected: String) {
        sock.use { s ->
            try {
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                val reqLine = reader.readLine() ?: return
                val parts = reqLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val path = parts[1].substringBefore("?")
                val headers = mutableMapOf<String, String>()
                var line: String?
                while (reader.readLine().also { line = it } != null && line!!.isNotEmpty()) {
                    val idx = line!!.indexOf(':')
                    if (idx > 0) headers[line!!.substring(0, idx).trim().lowercase()] = line!!.substring(idx + 1).trim()
                }
                val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
                val body = if (contentLen in 1..65536) {
                    val buf = CharArray(contentLen)
                    var read = 0
                    while (read < contentLen) {
                        val n = reader.read(buf, read, contentLen - read)
                        if (n <= 0) break
                        read += n
                    }
                    String(buf, 0, read)
                } else ""

                if (path == "/health") {
                    writeJson(s, 200, JSONObject().put("ok", true).put("platform", "android").put("version", "4.5.0"))
                    return
                }
                val auth = headers["authorization"].orEmpty()
                if (!auth.startsWith("Bearer ", ignoreCase = true) || auth.substring(7).trim() != expected) {
                    writeJson(s, 401, JSONObject().put("ok", false).put("error", "Unauthorized"))
                    return
                }

                when {
                    method == "GET" && path == "/api/status" -> {
                        val st = StreamState.state.value
                        writeJson(s, 200, JSONObject().put("ok", true).put("phase", st.phase.name).put("framesSent", st.framesSent).put("activeGame", st.activeGameLabel))
                    }
                    method == "GET" && path == "/frame.jpg" -> {
                        val jpg = frameProvider() ?: ByteArray(0)
                        val out = s.getOutputStream()
                        val hdr = "HTTP/1.1 ${if (jpg.isNotEmpty()) "200 OK" else "204 No Content"}\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpg.size}\r\nConnection: close\r\n\r\n"
                        out.write(hdr.toByteArray())
                        if (jpg.isNotEmpty()) out.write(jpg)
                        out.flush()
                    }
                    method == "POST" && path == "/api/clipboard" -> {
                        val obj = JSONObject(body)
                        val txt = obj.optString("text")
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("LumenDesk", txt))
                        writeJson(s, 200, JSONObject().put("ok", true))
                    }
                    method == "POST" && path == "/api/action" -> {
                        val obj = JSONObject(body)
                        val dc = DeviceControlEngine(context)
                        val res = when (obj.optString("type")) {
                            "tap" -> {
                                val ok = runBlocking {
                                    LumenAccessibilityService.instance?.tapNormalized(
                                        obj.optDouble("nx", 0.5).toFloat(),
                                        obj.optDouble("ny", 0.5).toFloat()
                                    )?.first ?: false
                                }
                                JSONObject().put("ok", ok)
                            }
                            "volume" -> dc.setVolume("media", obj.optInt("levelPct", 60), null)
                            "flashlight" -> dc.setFlashlight(obj.optBoolean("on", true))
                            else -> JSONObject().put("ok", false).put("error", "Unsupported sync action")
                        }
                        writeJson(s, 200, res)
                    }
                    else -> writeJson(s, 404, JSONObject().put("ok", false).put("error", "Not found"))
                }
            } catch (_: Throwable) {}
        }
    }

    private fun writeJson(s: Socket, code: Int, obj: JSONObject) {
        val bytes = obj.toString().toByteArray(Charsets.UTF_8)
        val statusText = when (code) { 200 -> "OK"; 401 -> "Unauthorized"; 404 -> "Not Found"; else -> "Error" }
        val hdr = "HTTP/1.1 $code $statusText\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        val out = s.getOutputStream()
        out.write(hdr.toByteArray())
        out.write(bytes)
        out.flush()
    }
}
