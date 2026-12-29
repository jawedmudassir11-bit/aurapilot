package com.lumendesk.stream.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.lumendesk.stream.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val notes: String
)

/**
 * In-place self-updater backed by GitHub Pages metadata + persistent APK signing key.
 * Users keep ALL API keys, settings, and permissions across updates — zero uninstall/reinstall!
 */
object AppUpdater {
    const val VERSION_JSON_URL = "https://jawedmudassir11-bit.github.io/aurapilot/android-version.json"

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun isNewer(remoteCode: Int, localCode: Int = BuildConfig.VERSION_CODE): Boolean = remoteCode > localCode

    fun isValidApkHeader(header: ByteArray, fileSize: Long): Boolean {
        return fileSize > 1_000_000L &&
            header.size >= 4 &&
            header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
    }

    suspend fun checkForUpdate(): UpdateInfo? = checkForUpdateResult().getOrNull()

    suspend fun checkForUpdateResult(): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$VERSION_JSON_URL?t=${System.currentTimeMillis()}")
                .header("Cache-Control", "no-cache")
                .header("Pragma", "no-cache")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Update check failed (HTTP ${resp.code})"))
                }
                val raw = resp.body?.string().orEmpty()
                val j = JSONObject(raw)
                val code = j.optInt("versionCode", 0)
                val name = j.optString("versionName", "")
                val url = j.optString("apkUrl", "")
                val notes = j.optString("notes", "")
                if (isNewer(code) && url.startsWith("https://")) {
                    Result.success(UpdateInfo(code, name, url, notes))
                } else {
                    Result.success(null)
                }
            }
        } catch (t: Throwable) {
            Result.failure(IllegalStateException("Update check error: ${t.message ?: "network unavailable"}"))
        }
    }

    suspend fun downloadAndInstall(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                withContext(Dispatchers.Main) { context.startActivity(permIntent) }
                return@withContext Result.failure(IllegalStateException("Allow 'Install unknown apps' for LumenDesk, then tap Update again."))
            }

            val dir = File(context.getExternalFilesDir(null) ?: context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(dir, "LumenDesk-Stream-${info.versionName}.apk")
            val partFile = File(dir, "LumenDesk-Stream-${info.versionName}.apk.part")
            if (partFile.exists()) partFile.delete()
            if (outFile.exists()) outFile.delete()

            val sep = if (info.apkUrl.contains("?")) "&" else "?"
            val req = Request.Builder()
                .url("${info.apkUrl}${sep}t=${System.currentTimeMillis()}")
                .header("Cache-Control", "no-cache")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext Result.failure(IllegalStateException("Download failed (HTTP ${resp.code})"))
                val body = resp.body ?: return@withContext Result.failure(IllegalStateException("Empty download body"))
                val total = body.contentLength()
                var readTotal = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            readTotal += n
                            if (total > 0) {
                                val pct = ((readTotal * 100L) / total).toInt().coerceIn(0, 100)
                                withContext(Dispatchers.Main) { onProgress(pct) }
                            }
                        }
                    }
                }
                if (total > 0 && readTotal != total) {
                    partFile.delete()
                    return@withContext Result.failure(IllegalStateException("Incomplete download ($readTotal / $total bytes)"))
                }
            }

            val header = ByteArray(4)
            partFile.inputStream().use { it.read(header) }
            if (!isValidApkHeader(header, partFile.length())) {
                partFile.delete()
                return@withContext Result.failure(IllegalStateException("Downloaded file is not a valid APK package."))
            }
            if (!partFile.renameTo(outFile)) {
                partFile.copyTo(outFile, overwrite = true)
                partFile.delete()
            }

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            withContext(Dispatchers.Main) { context.startActivity(installIntent) }
            Result.success(Unit)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
