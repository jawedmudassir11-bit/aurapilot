package com.lumendesk.stream.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.lumendesk.stream.accessibility.LumenAccessibilityService
import com.lumendesk.stream.notifications.LumenNotificationService
import com.lumendesk.stream.util.ScreenMetricsHelper
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Full Android device control ("do everything"):
 * - Volume control (media, ring, alarm, notification, call) by % or +/- delta
 * - Screen brightness control (0..100% or +/- delta via WRITE_SETTINGS)
 * - Flashlight torch toggle
 * - Media playback keys (play/pause, next, prev, stop)
 * - System Settings Panels (Wi-Fi, Bluetooth, Sound, Display, Battery, Airplane)
 * - Timer, Alarm, URL, Dialer, and live battery/volume/brightness status telemetry
 */
class DeviceControlEngine(private val context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private fun streamType(name: String): Int = when (name.lowercase(Locale.US)) {
        "ring", "ringer" -> AudioManager.STREAM_RING
        "alarm" -> AudioManager.STREAM_ALARM
        "notif", "notification", "notifications" -> AudioManager.STREAM_NOTIFICATION
        "call", "voice", "voice_call" -> AudioManager.STREAM_VOICE_CALL
        else -> AudioManager.STREAM_MUSIC
    }

    fun setVolume(stream: String, levelPct: Int? = null, deltaPct: Int? = null): JSONObject {
        val sType = streamType(stream)
        val max = audioManager.getStreamMaxVolume(sType).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(sType)
        val targetPct = when {
            levelPct != null -> levelPct.coerceIn(0, 100)
            deltaPct != null -> (((cur.toFloat() / max) * 100f) + deltaPct).roundToInt().coerceIn(0, 100)
            else -> ((cur.toFloat() / max) * 100f).roundToInt()
        }
        val targetVol = ((targetPct / 100f) * max).roundToInt().coerceIn(0, max)
        audioManager.setStreamVolume(sType, targetVol, AudioManager.FLAG_SHOW_UI)
        val finalPct = ((audioManager.getStreamVolume(sType).toFloat() / max) * 100f).roundToInt()
        return JSONObject()
            .put("ok", true)
            .put("stream", stream)
            .put("volumePct", finalPct)
            .put("step", audioManager.getStreamVolume(sType))
            .put("maxStep", max)
    }

    fun setBrightness(levelPct: Int? = null, deltaPct: Int? = null): JSONObject {
        if (!Settings.System.canWrite(context)) {
            return JSONObject()
                .put("ok", false)
                .put("needsPermission", "WRITE_SETTINGS")
                .put("error", "Grant 'Modify system settings' in LumenDesk Setup Permissions to adjust brightness.")
        }
        val cr = context.contentResolver
        val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
        val targetPct = when {
            levelPct != null -> levelPct.coerceIn(1, 100)
            deltaPct != null -> (((cur / 255f) * 100f) + deltaPct).roundToInt().coerceIn(1, 100)
            else -> ((cur / 255f) * 100f).roundToInt()
        }
        val value = ((targetPct / 100f) * 255f).roundToInt().coerceIn(1, 255)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, value)
        return JSONObject().put("ok", true).put("brightnessPct", targetPct).put("rawValue", value)
    }

    fun setFlashlight(on: Boolean): JSONObject {
        return try {
            val camId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return JSONObject().put("ok", false).put("error", "No flashlight found on device.")
            cameraManager.setTorchMode(camId, on)
            JSONObject().put("ok", true).put("flashlightOn", on)
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("error", e.message ?: "Flashlight unavailable")
        }
    }

    fun mediaControl(action: String): JSONObject {
        val code = when (action.lowercase(Locale.US)) {
            "play_pause", "toggle", "pause", "play" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "prev", "previous", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return JSONObject().put("ok", false).put("error", "Unknown media action: $action")
        }
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return JSONObject().put("ok", true).put("action", action)
    }

    fun openSettingsPanel(panel: String): JSONObject {
        val intent = when (panel.lowercase(Locale.US)) {
            "wifi", "internet" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent(Settings.ACTION_WIFI_SETTINGS)
            "volume", "sound" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_VOLUME) else Intent(Settings.ACTION_SOUND_SETTINGS)
            "display", "brightness" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "battery" -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
            "airplane" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            JSONObject().put("ok", true).put("panel", panel)
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("error", e.message ?: "Could not open settings panel")
        }
    }

    fun setTimer(seconds: Int, label: String = "LumenDesk Timer"): JSONObject {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceIn(1, 86400))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            JSONObject().put("ok", true).put("seconds", seconds).put("label", label)
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("error", e.message ?: "Timer app unavailable")
        }
    }

    fun setAlarm(hour: Int, minute: Int, label: String = "LumenDesk Alarm"): JSONObject {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            JSONObject().put("ok", true).put("hour", hour).put("minute", minute)
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("error", e.message ?: "Clock app unavailable")
        }
    }

    fun openUrl(url: String): JSONObject {
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            JSONObject().put("ok", true).put("url", normalized)
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("error", e.message ?: "Could not open URL")
        }
    }

    fun dialNumber(phone: String): JSONObject {
        return try {
            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            JSONObject().put("ok", true).put("phone", phone)
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("error", e.message ?: "Dialer unavailable")
        }
    }

    @SuppressLint("MissingPermission")
    fun answerCall(): JSONObject {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            return JSONObject()
                .put("ok", false)
                .put("needsPermission", "ANSWER_PHONE_CALLS")
                .put("error", "Grant Phone Call permission in LumenDesk Permissions to answer calls hands-free.")
        }
        return try {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            @Suppress("DEPRECATION")
            tm.acceptRingingCall()
            JSONObject().put("ok", true).put("action", "answer_call")
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("error", e.message ?: "No ringing call or blocked by OS")
        }
    }

    @SuppressLint("MissingPermission")
    fun endCall(): JSONObject {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return JSONObject().put("ok", false).put("error", "Ending calls programmatically requires Android 9+.")
        }
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            return JSONObject()
                .put("ok", false)
                .put("needsPermission", "ANSWER_PHONE_CALLS")
                .put("error", "Grant Phone Call permission in LumenDesk Permissions to end calls hands-free.")
        }
        return try {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            @Suppress("DEPRECATION")
            val ended = tm.endCall()
            JSONObject().put("ok", ended).put("action", "end_call")
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("error", e.message ?: "Could not end call")
        }
    }

    fun setSpeakerphone(on: Boolean): JSONObject {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (on) {
                    val spk = audioManager.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (spk != null) audioManager.setCommunicationDevice(spk)
                } else {
                    audioManager.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = on
            }
            JSONObject().put("ok", true).put("speakerOn", on)
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("error", e.message ?: "Speaker toggle failed")
        }
    }

    fun navigateTo(destination: String): JSONObject {
        val clean = destination.trim()
        if (clean.isEmpty()) return JSONObject().put("ok", false).put("error", "Destination is empty.")
        val encoded = Uri.encode(clean)
        val navIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$encoded")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage("com.google.android.apps.maps")
        }
        return try {
            context.startActivity(navIntent)
            JSONObject().put("ok", true).put("destination", clean).put("provider", "google_maps")
        } catch (_: Throwable) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                JSONObject().put("ok", true).put("destination", clean).put("provider", "geo")
            } catch (e: Throwable) {
                JSONObject().put("ok", false).put("error", e.message ?: "No navigation app found")
            }
        }
    }

    fun bluetoothAudioDevice(): String {
        return try {
            val outs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val bt = outs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
            bt?.productName?.toString().orEmpty()
        } catch (_: Throwable) { "" }
    }

    @SuppressLint("MissingPermission")
    fun sosLocationDraft(recipient: String = ""): JSONObject {
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        var mapsLink = ""
        if (hasCoarse || hasFine) {
            try {
                val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                val loc = (if (hasFine) lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) else null)
                    ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                if (loc != null) {
                    mapsLink = "https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
                }
            } catch (_: Throwable) {}
        }
        val body = if (mapsLink.isNotEmpty()) "SOS — please check on me. My location: $mapsLink" else "SOS — please call me right away (location unavailable)."
        return try {
            val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${recipient.trim()}")).apply {
                putExtra("sms_body", body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(sms)
            JSONObject().put("ok", true).put("drafted", true).put("hasLocation", mapsLink.isNotEmpty()).put("mapsLink", mapsLink).put("note", "Opened SMS draft — never sends automatically without your confirmation.")
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("error", e.message ?: "SMS app unavailable")
        }
    }

    fun driveSummary(): JSONObject {
        val st = deviceStatus()
        val bt = bluetoothAudioDevice()
        val unread = LumenNotificationService.recentJson(10).optInt("count", 0)
        val btText = if (bt.isNotEmpty()) "Bluetooth $bt connected" else "No car Bluetooth audio"
        val summary = "Battery ${st.optInt("batteryPct")}%${if (st.optBoolean("charging")) " charging" else ""}, volume ${st.optInt("mediaVolumePct")}%, $btText, $unread recent notification(s)."
        return st.put("bluetoothDevice", bt).put("recentNotifications", unread).put("summary", summary)
    }

    fun deviceHealthReport(): JSONObject {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val unrestricted = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        val bt = bluetoothAudioDevice()
        val st = deviceStatus()
        return JSONObject()
            .put("ok", true)
            .put("sdkInt", Build.VERSION.SDK_INT)
            .put("accessibility", LumenAccessibilityService.isConnected())
            .put("overlay", Settings.canDrawOverlays(context))
            .put("mic", ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            .put("calls", ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED)
            .put("notifListener", LumenNotificationService.isConnected())
            .put("brightness", Settings.System.canWrite(context))
            .put("unrestrictedBattery", unrestricted)
            .put("bluetoothDevice", bt)
            .put("batteryPct", st.optInt("batteryPct"))
            .put("charging", st.optBoolean("charging"))
            .put("resolution", "${st.optInt("widthPx")}x${st.optInt("heightPx")}")
    }

    fun deviceStatus(): JSONObject {
        val batIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else -1
        val status = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val mediaMax = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val mediaPct = (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / mediaMax).roundToInt()
        val ringMax = audioManager.getStreamMaxVolume(AudioManager.STREAM_RING).coerceAtLeast(1)
        val ringPct = (audioManager.getStreamVolume(AudioManager.STREAM_RING) * 100f / ringMax).roundToInt()
        val brightness = ((Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f) * 100f).roundToInt()
        val real = ScreenMetricsHelper.realSize(context)
        val orientation = if (real.widthPx > real.heightPx) "landscape" else "portrait"

        return JSONObject()
            .put("ok", true)
            .put("batteryPct", pct)
            .put("charging", charging)
            .put("mediaVolumePct", mediaPct)
            .put("ringVolumePct", ringPct)
            .put("brightnessPct", brightness)
            .put("canWriteBrightness", Settings.System.canWrite(context))
            .put("widthPx", real.widthPx)
            .put("heightPx", real.heightPx)
            .put("orientation", orientation)
    }
}
