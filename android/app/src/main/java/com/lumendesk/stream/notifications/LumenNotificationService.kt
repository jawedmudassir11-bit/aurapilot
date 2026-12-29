package com.lumendesk.stream.notifications

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.lumendesk.stream.privacy.PrivacyShield
import org.json.JSONArray
import org.json.JSONObject

data class CachedNotif(
    val id: Int,
    val pkg: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    val replyAction: NotificationCompat.Action?
)

/**
 * Optional hands-free Notification Reader & Quick Reply service.
 * Stores up to 25 recent notifications strictly in RAM (never written to disk!).
 */
class LumenNotificationService : NotificationListenerService() {
    companion object {
        @Volatile
        var instance: LumenNotificationService? = null
            private set

        @Volatile
        var onDrivingNotification: ((summary: String) -> Unit)? = null

        private val lock = Any()
        private val items = ArrayDeque<CachedNotif>()
        private var nextId = 1
        private var lastAnnouncedAt = 0L

        fun isConnected(): Boolean = instance != null

        fun latestSpeakableSummary(): String {
            val top = synchronized(lock) {
                items.filter { !PrivacyShield.isBankingOrPaymentPackage(it.pkg) && !PrivacyShield.containsOtpOrBankSecret("${it.title} ${it.text}") }
                    .take(2).toList()
            }
            if (top.isEmpty()) return "No recent non-sensitive notifications."
            return top.joinToString(". ") { n ->
                val app = n.pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
                "From ${n.title.ifBlank { app }}: ${n.text.take(120)}"
            }
        }

        fun recentJson(limit: Int = 12): JSONObject {
            val arr = JSONArray()
            synchronized(lock) {
                items.take(limit.coerceIn(1, 25)).forEach { n ->
                    arr.put(
                        JSONObject()
                            .put("id", n.id)
                            .put("app", n.pkg.substringAfterLast('.'))
                            .put("title", n.title)
                            .put("text", n.text)
                            .put("canReply", n.replyAction != null)
                    )
                }
            }
            return JSONObject().put("ok", true).put("connected", isConnected()).put("count", arr.length()).put("notifications", arr)
        }

        fun replyTo(id: Int, replyText: String): JSONObject {
            val svc = instance ?: return JSONObject().put("ok", false).put("error", "Enable Notification Access for LumenDesk first.")
            val target = synchronized(lock) { items.firstOrNull { it.id == id } }
                ?: return JSONObject().put("ok", false).put("error", "Notification #$id not found.")
            val action = target.replyAction ?: return JSONObject().put("ok", false).put("error", "This notification does not support quick reply.")
            val remoteInputs = action.remoteInputs ?: return JSONObject().put("ok", false).put("error", "No reply input found.")
            val intent = Intent()
            val bundle = Bundle()
            for (ri in remoteInputs) bundle.putCharSequence(ri.resultKey, replyText)
            RemoteInput.addResultsToIntent(remoteInputs, intent, bundle)
            return try {
                action.actionIntent?.send(svc, 0, intent)
                JSONObject().put("ok", true).put("repliedTo", target.title).put("text", replyText)
            } catch (e: PendingIntent.CanceledException) {
                JSONObject().put("ok", false).put("error", "Reply expired.")
            } catch (e: Throwable) {
                JSONObject().put("ok", false).put("error", e.message ?: "Reply failed")
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        if ((n.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty().trim()
        if (title.isEmpty() && text.isEmpty()) return

        val compatActions = (0 until (NotificationCompat.getActionCount(n))).mapNotNull {
            NotificationCompat.getAction(n, it)
        }
        val replyAct = compatActions.firstOrNull { !it.remoteInputs.isNullOrEmpty() && it.actionIntent != null }

        val pkgLow = sbn.packageName.lowercase()
        // Never cache or read aloud banking/UPI/password-manager alerts or OTPs/PINs!
        if (PrivacyShield.isSensitivePackage(pkgLow) || PrivacyShield.containsOtpOrBankSecret("$title $text")) {
            return
        }
        val item = CachedNotif(nextId++, sbn.packageName, title.take(60), text.take(240), sbn.postTime, replyAct)
        synchronized(lock) {
            items.addFirst(item)
            while (items.size > 25) items.removeLast()
        }
        val listener = onDrivingNotification
        val now = System.currentTimeMillis()
        if (listener != null && now - lastAnnouncedAt >= 4000L) {
            val isComm = pkgLow.contains("whatsapp") || pkgLow.contains("sms") || pkgLow.contains("mms") ||
                pkgLow.contains("messaging") || pkgLow.contains("telegram") || pkgLow.contains("dialer") ||
                pkgLow.contains("telecom") || pkgLow.contains("phone") || replyAct != null
            if (isComm) {
                lastAnnouncedAt = now
                val replyHint = if (replyAct != null) " (id=${item.id}, can reply)" else ""
                listener("New notification from ${item.title.ifBlank { pkgLow.substringAfterLast('.') }}$replyHint: ${item.text.take(120)}")
            }
        }
    }
}
