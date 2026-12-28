package com.lumendesk.stream.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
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
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.lumendesk.stream.capture.UiMark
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
        @Volatile
        var instance: LumenAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val markCacheLock = Any()
    private var cachedMarks: List<UiMark> = emptyList()
    private var cachedMarkNodes: Map<Int, Rect> = emptyMap()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        StreamState.update { it.copy(isAccessibilityReady = true) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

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

    /** Captures exact interactive UI nodes mapped 1:1 to real full-screen physical pixels! */
    fun collectUiMarks(maxMarks: Int = 48): List<UiMark> {
        val root = rootInActiveWindow ?: return emptyList()
        val (w, h) = realScreenPx()
        val list = mutableListOf<UiMark>()
        val rects = mutableMapOf<Int, Rect>()
        val seenCenters = mutableSetOf<String>()
        val rect = Rect()

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || list.size >= maxMarks) return
            if (node.isVisibleToUser) {
                val interactive = node.isClickable || node.isEditable || node.isCheckable || node.isLongClickable
                val text = (node.text ?: "").toString().trim()
                val desc = (node.contentDescription ?: "").toString().trim()
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    (node.hintText ?: "").toString().trim()
                } else ""
                val label = when {
                    text.isNotEmpty() -> text
                    desc.isNotEmpty() -> desc
                    hint.isNotEmpty() -> hint
                    else -> ""
                }
                val resId = node.viewIdResourceName?.substringAfterLast('/').orEmpty()

                if (interactive || (label.isNotEmpty() && node.parent?.isClickable == true)) {
                    node.getBoundsInScreen(rect)
                    if (rect.width() >= 14 && rect.height() >= 14 && rect.right > 0 && rect.bottom > 0 && rect.left < w && rect.top < h) {
                        val cl = rect.left.coerceIn(0, w)
                        val ct = rect.top.coerceIn(0, h)
                        val cr = rect.right.coerceIn(cl + 1, w)
                        val cb = rect.bottom.coerceIn(ct + 1, h)
                        val pxX = ((cl + cr) / 2f).roundToInt().coerceIn(0, w - 1)
                        val pxY = ((ct + cb) / 2f).roundToInt().coerceIn(0, h - 1)
                        val dedupKey = "${pxX / 18}_${pxY / 18}"
                        if (seenCenters.add(dedupKey) && (label.isNotEmpty() || resId.isNotEmpty() || node.isEditable)) {
                            val id = list.size + 1
                            val mark = UiMark(
                                id = id,
                                label = (label.ifEmpty { resId }).take(52),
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
                            list.add(mark)
                            rects[id] = Rect(cl, ct, cr, cb)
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
        synchronized(markCacheLock) {
            cachedMarks = list
            cachedMarkNodes = rects
        }
        StreamState.update { it.copy(detectedMarks = list.size) }
        return list
    }

    fun getScreenStateJson(): JSONObject {
        val root = rootInActiveWindow
        val (w, h) = realScreenPx()
        val marks = collectUiMarks(48)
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
            .put("markCount", marks.size)
            .put("marks", arr)
    }

    suspend fun clickMark(id: Int): JSONObject {
        val mark = synchronized(markCacheLock) { cachedMarks.firstOrNull { it.id == id } }
            ?: collectUiMarks(48).firstOrNull { it.id == id }
            ?: return JSONObject().put("ok", false).put("error", "Mark #$id not found — call get_screen_state first.")

        val ok = tapPx(mark.centerPxX, mark.centerPxY, 1)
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

    suspend fun tapNormalized(nx: Float, ny: Float, clicks: Int = 1): Triple<Boolean, Int, Int> {
        val (w, h) = realScreenPx()
        val x = (nx.coerceIn(0f, 1f) * w).roundToInt().coerceIn(0, w - 1)
        val y = (ny.coerceIn(0f, 1f) * h).roundToInt().coerceIn(0, h - 1)
        val ok = tapPx(x, y, clicks)
        return Triple(ok, x, y)
    }

    suspend fun tapPx(x: Int, y: Int, clicks: Int = 1): Boolean {
        val count = clicks.coerceIn(1, 3)
        var ok = true
        repeat(count) { idx ->
            ok = dispatchStroke(x.toFloat(), y.toFloat(), x.toFloat(), y.toFloat(), 40L) && ok
            if (idx + 1 < count) delay(85L)
        }
        return ok
    }

    suspend fun longPress(nx: Float, ny: Float, durationMs: Long = 650L): Triple<Boolean, Int, Int> {
        val (w, h) = realScreenPx()
        val x = (nx.coerceIn(0f, 1f) * w).roundToInt().coerceIn(0, w - 1)
        val y = (ny.coerceIn(0f, 1f) * h).roundToInt().coerceIn(0, h - 1)
        val ok = dispatchStroke(x.toFloat(), y.toFloat(), x.toFloat(), y.toFloat(), durationMs.coerceIn(250L, 3500L))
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

    /** Simultaneous 2-finger gesture (e.g. Minecraft left thumb walk + right thumb camera look!). */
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
        return dispatchMultiStroke(listOf(p1, p2), durationMs.coerceIn(120L, 2500L))
    }

    suspend fun scroll(direction: String): Boolean {
        return when (direction.lowercase(Locale.US)) {
            "down" -> swipe(0.5f, 0.72f, 0.5f, 0.28f, 300L)
            "up" -> swipe(0.5f, 0.28f, 0.5f, 0.72f, 300L)
            "left" -> swipe(0.80f, 0.5f, 0.20f, 0.5f, 280L)
            "right" -> swipe(0.20f, 0.5f, 0.80f, 0.5f, 280L)
            else -> swipe(0.5f, 0.72f, 0.5f, 0.28f, 300L)
        }
    }

    /** Automatically scrolls until a node containing `query` appears (saves multiple AI turns!). */
    suspend fun scrollUntilFound(query: String, maxScrolls: Int = 6, direction: String = "down"): JSONObject {
        val q = query.trim().lowercase(Locale.US)
        repeat(maxScrolls.coerceIn(1, 10) + 1) { attempt ->
            val marks = collectUiMarks(48)
            val hit = marks.firstOrNull {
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
                delay(420L)
            }
        }
        return JSONObject().put("ok", false).put("error", "Did not find '$query' after $maxScrolls scrolls.")
    }

    /** Locally waits until text appears on screen (zero redundant AI polling!). */
    suspend fun waitForText(query: String, timeoutMs: Long = 5000L): JSONObject {
        val q = query.trim().lowercase(Locale.US)
        val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(500L, 12000L)
        while (System.currentTimeMillis() < deadline) {
            val marks = collectUiMarks(48)
            val hit = marks.firstOrNull { it.label.lowercase(Locale.US).contains(q) }
            if (hit != null) {
                return JSONObject()
                    .put("ok", true)
                    .put("id", hit.id)
                    .put("label", hit.label)
                    .put("nx", hit.centerNx)
                    .put("ny", hit.centerNy)
            }
            delay(320L)
        }
        return JSONObject().put("ok", false).put("error", "Timed out waiting for '$query'.")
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
            for (p in paths) {
                builder.addStroke(GestureDescription.StrokeDescription(p, 0L, durationMs))
            }
            val desc = builder.build()
            mainHandler.post {
                val started = dispatchGesture(desc, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }
                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                }, null)
                if (!started && cont.isActive) cont.resume(false)
            }
        }
    }

    fun performNav(action: String): Boolean {
        val code = when (action.lowercase(Locale.US)) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents", "overview" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            "lock" -> return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else false
            else -> return false
        }
        return performGlobalAction(code)
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findEditableNode(root) ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (target != null && target.isEditable) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
            copyToClipboard(text)
            return target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
        copyToClipboard(text)
        return false
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isFocused) return node
        for (i in 0 until node.childCount) {
            val found = findEditableNode(node.getChild(i))
            if (found != null) return found
        }
        if (node.isEditable) return node
        return null
    }

    fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("lumendesk", text))
    }

    /** Matches by text, contentDescription, hintText, or resourceId, walks to clickable parent if needed! */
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
        val ok = clickedNode || tapPx(pxX, pxY, 1)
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
        if (match == null) {
            return JSONObject().put("ok", false).put("error", "App not found: $name")
        }
        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return JSONObject().put("ok", false).put("error", "Cannot launch ${match.activityInfo.packageName}")
        startActivity(launch)
        return JSONObject()
            .put("ok", true)
            .put("app", match.loadLabel(pm).toString())
            .put("package", match.activityInfo.packageName)
    }
}
