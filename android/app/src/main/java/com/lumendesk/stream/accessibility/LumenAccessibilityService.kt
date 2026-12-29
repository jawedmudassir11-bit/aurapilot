package com.lumendesk.stream.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import com.lumendesk.stream.R
import com.lumendesk.stream.capture.UiMark
import com.lumendesk.stream.data.SettingsStore
import com.lumendesk.stream.privacy.BankSafeManager
import com.lumendesk.stream.privacy.PrivacyShield
import com.lumendesk.stream.ui.MsgRole
import com.lumendesk.stream.ui.StreamState
import com.lumendesk.stream.util.ScreenMetricsHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

class LumenAccessibilityService : AccessibilityService() {

    companion object {
        private const val BANK_CHANNEL_ID = "lumendesk_bank_safe_channel"
        private const val BANK_NOTIF_ID = 4220

        @Volatile
        var instance: LumenAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null

        /** Programmatically turns OFF LumenDesk's OWN Accessibility Service (API 24+, zero root/ADB!) so UPI/Bank apps work! */
        fun disableForBanking(context: Context, reasonPkg: String = "", postNotif: Boolean = true): Boolean {
            val svc = instance ?: return false
            if (postNotif) svc.postReenableNotification(context, reasonPkg)
            StreamState.addMessage(
                MsgRole.SYS,
                "Bank Safe: Accessibility turned OFF${if (reasonPkg.isNotBlank()) " for $reasonPkg" else ""}. Tap notification when done to re-enable."
            )
            svc.disableSelf()
            instance = null
            StreamState.update { it.copy(isAccessibilityReady = false) }
            return true
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val markCacheLock = Any()
    private var cachedMarks: List<UiMark> = emptyList()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        StreamState.update { it.copy(isAccessibilityReady = true) }
    }

    /** Inspects ALL active windows (split-screen / pop-up safe!) for any banking or UPI app. */
    private fun detectBankingAcrossWindows(eventPkg: String, customKw: List<String>): String? {
        if (eventPkg.isNotEmpty() && eventPkg != packageName && PrivacyShield.isBankingOrPaymentPackage(eventPkg, customKw)) {
            return eventPkg
        }
        try {
            for (win in windows.orEmpty()) {
                val wp = win.root?.packageName?.toString().orEmpty()
                if (wp.isNotEmpty() && wp != packageName && PrivacyShield.isBankingOrPaymentPackage(wp, customKw)) {
                    return wp
                }
            }
        } catch (_: Throwable) {}
        return null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString().orEmpty()
        val customKw = try {
            SettingsStore(this).load().customPrivacyKeywords.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        } catch (_: Throwable) { emptyList() }
        val bankPkg = detectBankingAcrossWindows(pkg, customKw)
        if (bankPkg != null) {
            val autoOff = try { SettingsStore(this).load().autoDisableA11yForBanking } catch (_: Throwable) { true }
            if (autoOff) {
                BankSafeManager.triggerZeroTraceShutdown(this, bankPkg)
            }
        }
    }

    private fun postReenableNotification(context: Context, reasonPkg: String) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(BANK_CHANNEL_ID, "Bank Safe Accessibility Toggle", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val openA11y = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(
                context, BANK_NOTIF_ID, openA11y,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val text = if (reasonPkg.isNotBlank()) {
                "Paused for banking/UPI safety ($reasonPkg). Tap after payment to turn back ON."
            } else {
                "Paused so UPI & banking apps open cleanly. Tap when done to turn back ON."
            }
            val notif = NotificationCompat.Builder(context, BANK_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_lumendesk_mark)
                .setContentTitle("LumenDesk Bank Safe — Accessibility OFF")
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(BANK_NOTIF_ID, notif)
        } catch (_: Throwable) {}
    }
    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        StreamState.update { it.copy(isAccessibilityReady = false) }
        super.onDestroy()
    }

    fun realScreenPx(): Pair<Int, Int> {
        val sz = ScreenMetricsHelper.realSize(this)
        return sz.widthPx to sz.heightPx
    }

    fun foregroundPackage(): String = rootInActiveWindow?.packageName?.toString().orEmpty()

    /**
     * Smooth continuous thumbstick hold using StrokeDescription.willContinue + continueStroke
     * so mobile games (Minecraft, Roblox) don't see finger-lift jitter between movement segments!
     */
    suspend fun holdJoystick(
        centerNx: Float,
        centerNy: Float,
        dirX: Float,
        dirY: Float,
        durationMs: Long = 1000L
    ): Boolean {
        val (w, h) = realScreenPx()
        val sx = centerNx.coerceIn(0.05f, 0.95f) * w
        val sy = centerNy.coerceIn(0.05f, 0.95f) * h
        val tx = (centerNx + dirX.coerceIn(-0.18f, 0.18f)).coerceIn(0.02f, 0.98f) * w
        val ty = (centerNy + dirY.coerceIn(-0.18f, 0.18f)).coerceIn(0.02f, 0.98f) * h
        val total = durationMs.coerceIn(200L, 4000L)
        val seg = (total / 2L).coerceAtLeast(120L)

        val pMove = Path().apply { moveTo(sx, sy); lineTo(tx, ty) }
        val stroke1 = try {
            GestureDescription.StrokeDescription(pMove, 0L, seg, true)
        } catch (_: Throwable) { return false }
        val ok1 = dispatchStrokeObject(stroke1)
        if (!ok1) return false

        val pHold = Path().apply { moveTo(tx, ty); lineTo((tx + 0.5f).coerceAtMost((w - 2).toFloat()), ty) }
        val stroke2 = try {
            stroke1.continueStroke(pHold, 0L, seg, false)
        } catch (_: Throwable) {
            GestureDescription.StrokeDescription(pHold, 0L, seg, false)
        }
        return dispatchStrokeObject(stroke2)
    }

    /**
     * Simultaneous 3-finger human-like game input:
     * Finger 1 = continuous thumbstick hold, Finger 2 = smooth camera look pan, Finger 3 = optional action tap (e.g. jump).
     */
    suspend fun multiFingerGame(
        joyCx: Float, joyCy: Float, dirX: Float, dirY: Float,
        lookFromNx: Float, lookFromNy: Float, lookDx: Float, lookDy: Float,
        tapNx: Float? = null, tapNy: Float? = null,
        durationMs: Long = 520L
    ): Boolean {
        val (w, h) = realScreenPx()
        val dur = durationMs.coerceIn(180L, 3000L)
        val b = GestureDescription.Builder()

        val jx = joyCx.coerceIn(0.04f, 0.96f) * w
        val jy = joyCy.coerceIn(0.04f, 0.96f) * h
        val jtx = (joyCx + dirX.coerceIn(-0.18f, 0.18f)).coerceIn(0.02f, 0.98f) * w
        val jty = (joyCy + dirY.coerceIn(-0.18f, 0.18f)).coerceIn(0.02f, 0.98f) * h
        val pJoy = Path().apply { moveTo(jx, jy); lineTo(jtx, jty) }
        b.addStroke(GestureDescription.StrokeDescription(pJoy, 0L, dur, false))

        if (kotlin.math.abs(lookDx) > 0.005f || kotlin.math.abs(lookDy) > 0.005f) {
            val lx = lookFromNx.coerceIn(0.05f, 0.95f) * w
            val ly = lookFromNy.coerceIn(0.05f, 0.95f) * h
            val ltx = (lookFromNx + lookDx.coerceIn(-0.45f, 0.45f)).coerceIn(0.02f, 0.98f) * w
            val lty = (lookFromNy + lookDy.coerceIn(-0.45f, 0.45f)).coerceIn(0.02f, 0.98f) * h
            val pLook = Path().apply { moveTo(lx, ly); lineTo(ltx, lty) }
            b.addStroke(GestureDescription.StrokeDescription(pLook, 0L, dur, false))
        }
        if (tapNx != null && tapNy != null) {
            val ax = tapNx.coerceIn(0.02f, 0.98f) * w
            val ay = tapNy.coerceIn(0.02f, 0.98f) * h
            val pTap = Path().apply { moveTo(ax, ay); lineTo(ax + 0.5f, ay) }
            b.addStroke(GestureDescription.StrokeDescription(pTap, (dur * 0.25f).toLong().coerceAtLeast(30L), 70L, false))
        }
        val built = b.build()
        return suspendCancellableCoroutine { cont ->
            mainHandler.post {
                try {
                    val ok = dispatchGesture(built, object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }
                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    }, null)
                    if (!ok && cont.isActive) cont.resume(false)
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(false)
                }
            }
        }
    }

    private suspend fun dispatchStrokeObject(stroke: GestureDescription.StrokeDescription): Boolean {
        return suspendCancellableCoroutine { cont ->
            val desc = GestureDescription.Builder().addStroke(stroke).build()
            mainHandler.post {
                try {
                    val started = dispatchGesture(desc, object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }
                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    }, null)
                    if (!started && cont.isActive) cont.resume(false)
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(false)
                }
            }
        }
    }

    /** Captures up to 60 exact interactive UI marks (HARD-BLOCKED on banking/UPI apps, multi-window safe!) mapped 1:1 to real pixels. */
    fun collectUiMarks(maxMarks: Int = 60): List<UiMark> {
        val root = rootInActiveWindow ?: return emptyList()
        if (detectBankingAcrossWindows(root.packageName?.toString().orEmpty(), emptyList()) != null) return emptyList()
        val (w, h) = realScreenPx()
        val list = mutableListOf<UiMark>()
        val seenCenters = mutableSetOf<String>()
        val rect = Rect()

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || list.size >= maxMarks) return
            if (node.isVisibleToUser) {
                val interactive = node.isClickable || node.isEditable || node.isCheckable || node.isLongClickable
                val text = (node.text ?: "").toString().trim()
                val desc = (node.contentDescription ?: "").toString().trim()
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) (node.hintText ?: "").toString().trim() else ""
                val resId = node.viewIdResourceName?.substringAfterLast('/').orEmpty()
                val label = when {
                    text.isNotEmpty() -> text
                    desc.isNotEmpty() -> desc
                    hint.isNotEmpty() -> hint
                    resId.isNotEmpty() -> resId
                    else -> ""
                }
                val isIcon = node.className?.toString()?.contains("Image", ignoreCase = true) == true && interactive

                if (interactive || isIcon || (label.isNotEmpty() && node.parent?.isClickable == true)) {
                    node.getBoundsInScreen(rect)
                    if (rect.width() >= 12 && rect.height() >= 12 && rect.right > 0 && rect.bottom > 0 && rect.left < w && rect.top < h) {
                        val cl = rect.left.coerceIn(0, w)
                        val ct = rect.top.coerceIn(0, h)
                        val cr = rect.right.coerceIn(cl + 1, w)
                        val cb = rect.bottom.coerceIn(ct + 1, h)
                        val pxX = ((cl + cr) / 2f).roundToInt().coerceIn(0, w - 1)
                        val pxY = ((ct + cb) / 2f).roundToInt().coerceIn(0, h - 1)
                        // Tighter 10px dedup preserves adjacent game/toolbar buttons!
                        val dedupKey = "${pxX / 10}_${pxY / 10}"
                        if (seenCenters.add(dedupKey) && (label.isNotEmpty() || interactive)) {
                            val id = list.size + 1
                            list.add(
                                UiMark(
                                    id = id,
                                    label = (label.ifEmpty { node.className?.toString()?.substringAfterLast('.') ?: "btn" }).take(52),
                                    type = node.className?.toString()?.substringAfterLast('.') ?: "View",
                                    resourceId = resId.take(40),
                                    clickable = node.isClickable || node.parent?.isClickable == true,
                                    editable = node.isEditable,
                                    scrollable = node.isScrollable,
                                    leftNx = cl.toFloat() / w,
                                    topNx = ct.toFloat() / h,
                                    rightNx = cr.toFloat() / w,
                                    bottomNx = cb.toFloat() / h,
                                    centerNx = pxX.toFloat() / w,
                                    centerNy = pxY.toFloat() / h,
                                    centerPxX = pxX,
                                    centerPxY = pxY
                                )
                            )
                        }
                    }
                }
            }
            for (i in 0 until node.childCount) {
                if (list.size >= maxMarks) break
                walk(node.getChild(i))
            }
        }
        walk(root)
        synchronized(markCacheLock) { cachedMarks = list }
        StreamState.update { it.copy(detectedMarks = list.size) }
        return list
    }

    fun getScreenStateJson(): JSONObject {
        val root = rootInActiveWindow
        val (w, h) = realScreenPx()
        val marks = collectUiMarks(60)
        val arr = JSONArray()
        for (m in marks) {
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("label", m.label)
                    .put("type", m.type)
                    .put("clickable", m.clickable)
                    .put("editable", m.editable)
                    .put("nx", ((m.centerNx * 1000f).roundToInt()) / 1000f)
                    .put("ny", ((m.centerNy * 1000f).roundToInt()) / 1000f)
                    .put("px", JSONArray().put(m.centerPxX).put(m.centerPxY))
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("package", root?.packageName?.toString().orEmpty())
            .put("widthPx", w)
            .put("heightPx", h)
            .put("orientation", if (w > h) "landscape" else "portrait")
            .put("markCount", marks.size)
            .put("marks", arr)
    }

    suspend fun clickMark(id: Int): JSONObject {
        val mark = synchronized(markCacheLock) { cachedMarks.firstOrNull { it.id == id } }
            ?: collectUiMarks(60).firstOrNull { it.id == id }
            ?: return JSONObject().put("ok", false).put("error", "Mark #$id not found — call get_screen_state first.")
        val ok = tapPx(mark.centerPxX, mark.centerPxY, 1, 68L)
        return JSONObject()
            .put("ok", ok)
            .put("id", mark.id)
            .put("label", mark.label)
            .put("xPx", mark.centerPxX)
            .put("yPx", mark.centerPxY)
            .put("nx", mark.centerNx)
            .put("ny", mark.centerNy)
            .put("method", "som_mark_exact")
    }

    suspend fun tapNormalized(nx: Float, ny: Float, clicks: Int = 1, durationMs: Long = 68L): Triple<Boolean, Int, Int> {
        val (w, h) = realScreenPx()
        val x = (nx.coerceIn(0f, 1f) * w).roundToInt().coerceIn(1, (w - 2).coerceAtLeast(1))
        val y = (ny.coerceIn(0f, 1f) * h).roundToInt().coerceIn(1, (h - 2).coerceAtLeast(1))
        val ok = tapPx(x, y, clicks, durationMs)
        return Triple(ok, x, y)
    }

    /** Multi-click / rapid tap for games (mining, combat, cookie clickers, placing blocks). */
    suspend fun rapidTap(nx: Float, ny: Float, count: Int = 5, intervalMs: Long = 70L): Triple<Boolean, Int, Int> {
        val (w, h) = realScreenPx()
        val x = (nx.coerceIn(0f, 1f) * w).roundToInt().coerceIn(0, w - 1)
        val y = (ny.coerceIn(0f, 1f) * h).roundToInt().coerceIn(0, h - 1)
        val n = count.coerceIn(1, 30)
        val gap = intervalMs.coerceIn(30L, 600L)
        var ok = true
        repeat(n) { i ->
            ok = dispatchStroke(x.toFloat(), y.toFloat(), x + 0.5f, y.toFloat(), 48L) && ok
            if (i + 1 < n) delay(gap)
        }
        return Triple(ok, x, y)
    }

    suspend fun tapPx(x: Int, y: Int, clicks: Int = 1, durationMs: Long = 68L): Boolean {
        val (w, h) = realScreenPx()
        val sx = x.coerceIn(1, (w - 2).coerceAtLeast(1)).toFloat()
        val sy = y.coerceIn(1, (h - 2).coerceAtLeast(1)).toFloat()
        val count = clicks.coerceIn(1, 4)
        var ok = true
        repeat(count) { idx ->
            // Tiny 0.1f displacement + 68ms hold ensures games & Compose buttons never drop synthetic taps!
            ok = dispatchStroke(sx, sy, sx + 0.1f, sy, durationMs) && ok
            if (idx + 1 < count) delay(85L)
        }
        return ok
    }

    suspend fun longPress(nx: Float, ny: Float, durationMs: Long = 700L): Triple<Boolean, Int, Int> {
        val (w, h) = realScreenPx()
        val x = (nx.coerceIn(0f, 1f) * w).roundToInt().coerceIn(0, w - 1)
        val y = (ny.coerceIn(0f, 1f) * h).roundToInt().coerceIn(0, h - 1)
        val ok = dispatchStroke(x.toFloat(), y.toFloat(), x + 0.5f, y.toFloat(), durationMs.coerceIn(250L, 4000L))
        return Triple(ok, x, y)
    }

    suspend fun swipe(fromNx: Float, fromNy: Float, toNx: Float, toNy: Float, durationMs: Long = 320L): Boolean {
        val (w, h) = realScreenPx()
        return dispatchStroke(
            fromNx.coerceIn(0f, 1f) * w,
            fromNy.coerceIn(0f, 1f) * h,
            toNx.coerceIn(0f, 1f) * w,
            toNy.coerceIn(0f, 1f) * h,
            durationMs.coerceIn(80L, 2500L)
        )
    }

    suspend fun pinch(centerNx: Float, centerNy: Float, zoomIn: Boolean, durationMs: Long = 340L): Boolean {
        val (w, h) = realScreenPx()
        val cx = centerNx.coerceIn(0.2f, 0.8f) * w
        val cy = centerNy.coerceIn(0.2f, 0.8f) * h
        val dSmall = w * 0.08f
        val dLarge = w * 0.28f
        val startD = if (zoomIn) dSmall else dLarge
        val endD = if (zoomIn) dLarge else dSmall
        val p1 = Path().apply { moveTo(cx - startD, cy); lineTo(cx - endD, cy) }
        val p2 = Path().apply { moveTo(cx + startD, cy); lineTo(cx + endD, cy) }
        return dispatchMultiStroke(listOf(p1, p2), durationMs.coerceIn(180L, 1200L))
    }

    suspend fun multiTouchMove(
        f1FromNx: Float, f1FromNy: Float, f1ToNx: Float, f1ToNy: Float,
        f2FromNx: Float, f2FromNy: Float, f2ToNx: Float, f2ToNy: Float,
        durationMs: Long = 450L
    ): Boolean {
        val (w, h) = realScreenPx()
        val p1 = Path().apply {
            moveTo(f1FromNx.coerceIn(0f, 1f) * w, f1FromNy.coerceIn(0f, 1f) * h)
            lineTo(f1ToNx.coerceIn(0f, 1f) * w, f1ToNy.coerceIn(0f, 1f) * h)
        }
        val p2 = Path().apply {
            moveTo(f2FromNx.coerceIn(0f, 1f) * w, f2FromNy.coerceIn(0f, 1f) * h)
            lineTo(f2ToNx.coerceIn(0f, 1f) * w, f2ToNy.coerceIn(0f, 1f) * h)
        }
        return dispatchMultiStroke(listOf(p1, p2), durationMs.coerceIn(120L, 3000L))
    }

    suspend fun scroll(direction: String): Boolean = when (direction.lowercase(Locale.US)) {
        "down" -> swipe(0.5f, 0.74f, 0.5f, 0.26f, 290L)
        "up" -> swipe(0.5f, 0.26f, 0.5f, 0.74f, 290L)
        "left" -> swipe(0.82f, 0.5f, 0.18f, 0.5f, 270L)
        "right" -> swipe(0.18f, 0.5f, 0.82f, 0.5f, 270L)
        else -> swipe(0.5f, 0.74f, 0.5f, 0.26f, 290L)
    }

    suspend fun scrollUntilFound(query: String, maxScrolls: Int = 6, direction: String = "down"): JSONObject {
        val q = query.trim().lowercase(Locale.US)
        repeat(maxScrolls.coerceIn(1, 10) + 1) { attempt ->
            val hit = collectUiMarks(60).firstOrNull {
                it.label.lowercase(Locale.US).contains(q) || it.resourceId.lowercase(Locale.US).contains(q)
            }
            if (hit != null) {
                return JSONObject()
                    .put("ok", true)
                    .put("foundAfterScrolls", attempt)
                    .put("id", hit.id)
                    .put("label", hit.label)
                    .put("nx", hit.centerNx)
                    .put("ny", hit.centerNy)
                    .put("xPx", hit.centerPxX)
                    .put("yPx", hit.centerPxY)
            }
            if (attempt < maxScrolls) {
                scroll(direction)
                delay(200L)
            }
        }
        return JSONObject().put("ok", false).put("error", "Did not find '$query' after $maxScrolls scrolls.")
    }

    suspend fun waitForText(query: String, timeoutMs: Long = 5000L): JSONObject {
        val q = query.trim().lowercase(Locale.US)
        val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(500L, 12000L)
        while (System.currentTimeMillis() < deadline) {
            val hit = collectUiMarks(60).firstOrNull { it.label.lowercase(Locale.US).contains(q) }
            if (hit != null) {
                return JSONObject().put("ok", true).put("id", hit.id).put("label", hit.label).put("nx", hit.centerNx).put("ny", hit.centerNy)
            }
            delay(160L)
        }
        return JSONObject().put("ok", false).put("error", "Timed out waiting for '$query'.")
    }

    /**
     * Live Animated Typing:
     * Pops open the soft keyboard by focusing the field, then types character-by-character so
     * the user visibly watches every letter enter live (with optional floating key HUD callback!).
     */
    suspend fun typeTextLive(
        text: String,
        delayMs: Int = 32,
        onCharProgress: (typedSoFar: String, activeChar: String) -> Unit = { _, _ -> }
    ): Boolean {
        val root = rootInActiveWindow ?: run {
            copyToClipboard(text)
            return false
        }
        val target = findEditableNode(root) ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (target == null || !target.isEditable) {
            copyToClipboard(text)
            return false
        }

        // Click + focus so the real Android keyboard opens visibly!
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val rect = Rect()
        target.getBoundsInScreen(rect)
        if (rect.width() > 6 && rect.height() > 6) {
            tapPx(rect.exactCenterX().roundToInt(), rect.exactCenterY().roundToInt(), 1, 55L)
            delay(140L)
        }

        if (delayMs <= 0 || text.length > 140) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            onCharProgress(text, "")
            return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }

        val sb = StringBuilder()
        var lastOk = false
        for (ch in text) {
            sb.append(ch)
            val current = sb.toString()
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, current)
            }
            lastOk = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            onCharProgress(current, ch.toString())
            delay(delayMs.toLong().coerceIn(10L, 120L))
        }
        if (!lastOk) {
            copyToClipboard(text)
            return target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
        return true
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isFocused) return node
        for (i in 0 until node.childCount) {
            val found = findEditableNode(node.getChild(i))
            if (found != null) return found
        }
        return if (node.isEditable) node else null
    }

    fun performNav(action: String): Boolean {
        val code = when (action.lowercase(Locale.US)) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents", "overview" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            "power_dialog" -> GLOBAL_ACTION_POWER_DIALOG
            "split_screen" -> GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN
            "screenshot" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_TAKE_SCREENSHOT else return false
            "lock" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_LOCK_SCREEN else return false
            else -> return false
        }
        return performGlobalAction(code)
    }

    fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("lumendesk", text))
    }

    suspend fun clickNodeByText(query: String): JSONObject {
        val root = rootInActiveWindow ?: return JSONObject().put("ok", false).put("error", "No active window")
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return JSONObject().put("ok", false).put("error", "Empty query")

        val (w, h) = realScreenPx()
        var best: AccessibilityNodeInfo? = null
        var bestScore = -1
        val rect = Rect()

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || !node.isVisibleToUser) return
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) (node.hintText ?: "").toString() else ""
            val candidates = listOf(
                (node.text ?: "").toString().trim().lowercase(Locale.US),
                (node.contentDescription ?: "").toString().trim().lowercase(Locale.US),
                hint.trim().lowercase(Locale.US),
                node.viewIdResourceName?.substringAfterLast('/')?.lowercase(Locale.US).orEmpty()
            ).filter { it.isNotEmpty() }

            var score = -1
            for (c in candidates) {
                val s = when {
                    c == q -> 100
                    c.startsWith(q) -> 80
                    c.contains(q) -> 60
                    else -> -1
                }
                if (s > score) score = s
            }
            if (score > 0) {
                val bonus = if (node.isClickable) 20 else if (node.parent?.isClickable == true) 10 else 0
                if (score + bonus > bestScore) {
                    bestScore = score + bonus
                    best = node
                }
            }
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }
        walk(root)

        val matched = best ?: return JSONObject().put("ok", false).put("error", "No UI element matching '$query'")
        val clickable = when {
            matched.isClickable -> matched
            matched.parent?.isClickable == true -> matched.parent
            else -> matched
        }
        clickable.getBoundsInScreen(rect)
        val pxX = rect.exactCenterX().roundToInt().coerceIn(0, w - 1)
        val pxY = rect.exactCenterY().roundToInt().coerceIn(0, h - 1)
        val clickedNode = if (clickable.isClickable) clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK) else false
        val ok = clickedNode || tapPx(pxX, pxY, 1, 68L)
        return JSONObject()
            .put("ok", ok)
            .put("matched", (matched.text ?: matched.contentDescription ?: matched.viewIdResourceName ?: "").toString().take(60))
            .put("method", if (clickedNode) "accessibility_node" else "gesture_bounds")
            .put("xPx", pxX)
            .put("yPx", pxY)
            .put("nx", pxX.toFloat() / w)
            .put("ny", pxY.toFloat() / h)
    }

    fun openAppByName(name: String): JSONObject {
        val target = name.trim().lowercase(Locale.US)
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)
        val match = apps.firstOrNull {
            it.loadLabel(pm).toString().lowercase(Locale.US) == target
        } ?: apps.firstOrNull {
            it.loadLabel(pm).toString().lowercase(Locale.US).contains(target) ||
                it.activityInfo.packageName.lowercase(Locale.US).contains(target)
        }
        if (match == null) return JSONObject().put("ok", false).put("error", "App not found: $name")
        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return JSONObject().put("ok", false).put("error", "Cannot launch ${match.activityInfo.packageName}")
        startActivity(launch)
        return JSONObject().put("ok", true).put("app", match.loadLabel(pm).toString()).put("package", match.activityInfo.packageName)
    }

    private suspend fun dispatchStroke(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        return dispatchMultiStroke(listOf(path), durationMs)
    }

    private suspend fun dispatchMultiStroke(paths: List<Path>, durationMs: Long): Boolean {
        return suspendCancellableCoroutine { cont ->
            val builder = GestureDescription.Builder()
            val safeDur = durationMs.coerceIn(20L, 10_000L)
            for (p in paths) builder.addStroke(GestureDescription.StrokeDescription(p, 0L, safeDur))
            val desc = builder.build()
            mainHandler.post {
                try {
                    val started = dispatchGesture(desc, object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }
                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    }, null)
                    if (!started && cont.isActive) cont.resume(false)
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(false)
                }
            }
        }
    }
}
