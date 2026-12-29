package com.lumendesk.stream.driving

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lumendesk.stream.R
import com.lumendesk.stream.data.SettingsStore
import com.lumendesk.stream.ui.MainActivity
import java.util.Locale

/** Pure-JVM matcher for car Bluetooth device names (tested in CoreTests!). */
object CarBluetoothMatcher {
    private val DEFAULT_KEYWORDS = listOf(
        "car", "sync", "carplay", "android auto", "honda", "hyundai", "kia",
        "toyota", "maruti", "suzuki", "tata", "mahindra", "ford", "vw",
        "volkswagen", "skoda", "bmw", "audi", "mercedes", "benz", "multimedia",
        "uconnect", "mycar", "bt-audio", "handsfree", "hands-free", "headunit"
    )

    fun matches(deviceName: String?, customKeywords: String = ""): Boolean {
        val clean = deviceName?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isEmpty()) return false
        val extras = customKeywords.split(",").map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }
        val pool = DEFAULT_KEYWORDS + extras
        return pool.any { clean.contains(it) }
    }
}

/**
 * Posts a safe, Android 12–15 compliant heads-up prompt when a saved car Bluetooth device connects
 * so the driver can tap once to launch Hands-Free Voice-Only Driving Mode (zero idle mic dot!).
 */
class CarBluetoothReceiver : BroadcastReceiver() {
    companion object {
        private const val CHANNEL_ID = "lumendesk_car_bt_channel"
        private const val NOTIF_ID = 4215
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val settings = SettingsStore(context).load()
        if (!settings.carBtAutoPrompt) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        val name = try { dev?.name.orEmpty() } catch (_: SecurityException) { "" }
        if (!CarBluetoothMatcher.matches(name, settings.carBtKeywords)) return

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Car Bluetooth Driving Prompt", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val launch = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            putExtra(MainActivity.EXTRA_DRIVING_TRIGGER, true)
        }
        val pi = PendingIntent.getActivity(
            context, NOTIF_ID, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lumendesk_mark)
            .setContentTitle("Connected to $name")
            .setContentText("Tap to start Hands-Free Driving Mode")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            nm.notify(NOTIF_ID, notif)
        } catch (_: Throwable) {}
    }
}
