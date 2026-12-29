package com.lumendesk.stream.privacy

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.lumendesk.stream.R
import com.lumendesk.stream.accessibility.LumenAccessibilityService
import com.lumendesk.stream.security.CostAndScopeEngine
import com.lumendesk.stream.service.StreamForegroundService
import com.lumendesk.stream.ui.MsgRole
import com.lumendesk.stream.ui.StreamState
import com.lumendesk.stream.voice.WakeWordService

/**
 * Single authoritative Zero-Trace Bank-Safe Lockdown orchestrator:
 * 1) Kills MediaProjection, VirtualDisplay, ImageReader & PhoneSyncServer completely.
 * 2) Removes ALL floating overlays (SYSTEM_ALERT_WINDOW).
 * 3) Stops WakeWordService (mic + PARTIAL_WAKE_LOCK).
 * 4) Disables LumenAccessibilityService (via WRITE_SECURE_SETTINGS if granted, plus disableSelf()).
 * 5) Wipes sensitive preview bitmaps from RAM caches.
 * 6) Logs non-sensitive BANK_LOCK audit entry & posts 1-tap Resume / Settings notification
 *    (plus optional Auto-Resume reminder after 3 minutes!).
 */
object BankSafeManager {
    const val CHANNEL_ID = "lumendesk_bank_safe_channel"
    const val NOTIF_ID = 4220
    const val ACTION_RESUME = "com.lumendesk.stream.BANK_RESUME"

    private val handler = Handler(Looper.getMainLooper())
    private var remindRunnable: Runnable? = null

    fun triggerZeroTraceShutdown(context: Context, reasonPkg: String = "", scheduleRemindMinutes: Int = 3) {
        val appCtx = context.applicationContext
        // 1 & 2 & 4b: Kill active capture, overlays, PhoneSyncServer & RAM bitmaps
        StreamForegroundService.fullBankShutdown(appCtx)
        // 3: Stop microphone & wake lock completely
        try { WakeWordService.stop(appCtx) } catch (_: Throwable) {}
        // 4: Disable ONLY LumenDesk's Accessibility entry (official disableSelf + optional WRITE_SECURE_SETTINGS)
        val secureOff = SecureAccessibilityToggle.disableOwnService(appCtx)
        LumenAccessibilityService.disableForBanking(appCtx, reasonPkg, postNotif = false)
        // 5: Wipe RAM preview thumbnail immediately
        StreamState.update {
            it.copy(
                latestPreviewJpeg = null,
                isRingActive = false,
                isAccessibilityReady = false,
                privacyShieldActive = true
            )
        }
        // 6: Audit entry (never logs screen contents!)
        CostAndScopeEngine.logAudit("BANK_LOCK", true, "Zero-trace shutdown${if (reasonPkg.isNotBlank()) " ($reasonPkg)" else ""}")
        StreamState.addMessage(
            MsgRole.SYS,
            "Bank Safe complete: capture, overlay, mic, sync & Accessibility OFF${if (secureOff) " (auto-restore ready!)" else ""}. Swipe-close & reopen your bank app if it cached the warning."
        )
        postResumeNotification(appCtx, reasonPkg, canAutoRestore = SecureAccessibilityToggle.hasPermission(appCtx))

        // Optional 3-minute reminder notification if still paused
        remindRunnable?.let { handler.removeCallbacks(it) }
        if (scheduleRemindMinutes > 0) {
            val r = Runnable {
                if (!LumenAccessibilityService.isConnected()) {
                    postResumeNotification(appCtx, "", canAutoRestore = SecureAccessibilityToggle.hasPermission(appCtx), reminder = true)
                }
            }
            remindRunnable = r
            handler.postDelayed(r, scheduleRemindMinutes * 60_000L)
        }
    }

    fun postResumeNotification(context: Context, reasonPkg: String, canAutoRestore: Boolean, reminder: Boolean = false) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Bank Safe Lockdown & Resume", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val resumePi = PendingIntent.getBroadcast(
                context, NOTIF_ID + 1,
                Intent(context, BankResumeReceiver::class.java).setAction(ACTION_RESUME),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val settingsPi = PendingIntent.getActivity(
                context, NOTIF_ID,
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val title = if (reminder) "Done banking? Resume LumenDesk" else "Bank Safe — Everything OFF"
            val body = if (canAutoRestore) {
                "Capture, overlay, mic & Accessibility stopped${if (reasonPkg.isNotBlank()) " ($reasonPkg)" else ""}. Tap Resume to turn back ON — swipe-close bank app if cached."
            } else {
                "Capture, overlay, mic & Accessibility stopped${if (reasonPkg.isNotBlank()) " ($reasonPkg)" else ""}. Swipe-close & reopen bank app if cached. Tap when done to re-enable."
            }
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_lumendesk_mark)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(if (canAutoRestore) resumePi else settingsPi)
            if (canAutoRestore) {
                builder.addAction(0, "Resume A11y", resumePi)
            }
            builder.addAction(0, "Settings", settingsPi)
            nm.notify(NOTIF_ID, builder.build())
        } catch (_: Throwable) {}
    }
}

class BankResumeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != BankSafeManager.ACTION_RESUME) return
        val restored = SecureAccessibilityToggle.enableOwnService(context)
        if (restored) {
            StreamState.addMessage(MsgRole.SYS, "LumenDesk Accessibility auto-restored after banking!")
            try {
                context.getSystemService(NotificationManager::class.java)?.cancel(BankSafeManager.NOTIF_ID)
            } catch (_: Throwable) {}
        } else {
            try {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Throwable) {}
        }
    }
}
