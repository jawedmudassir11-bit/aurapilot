package com.lumendesk.stream.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class LumenRingOverlay(
    private val context: Context,
    private val onStopClicked: () -> Unit,
    private val onMuteClicked: () -> Unit,
    private val onInterruptClicked: (() -> Unit)? = null
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var ringView: RingView? = null
    private var pillView: LinearLayout? = null
    private var typingView: LinearLayout? = null
    private var typingTextView: TextView? = null
    private var typingKeyView: TextView? = null
    private var statusLabel: TextView? = null
    private var muteLabel: TextView? = null
    private val hideTypingRunnable = Runnable { hideTypingHudImmediate() }

    fun showRing() {
        if (!Settings.canDrawOverlays(context)) return
        handler.post {
            if (ringView != null) {
                ringView?.visibility = View.VISIBLE
                return@post
            }
            val view = RingView(context)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            try {
                wm.addView(view, lp)
                ringView = view
            } catch (_: Throwable) {}
        }
    }

    /** Shows an animated cyan crosshair + ripple at the exact physical pixel tapped! */
    fun showTapRipple(xPx: Int, yPx: Int, label: String? = null) {
        handler.post {
            ringView?.triggerRipple(xPx.toFloat(), yPx.toFloat())
            if (label != null) {
                statusLabel?.text = label.take(18)
            }
        }
    }

    fun setStatusBadge(label: String) {
        handler.post {
            statusLabel?.text = label.take(18)
        }
    }

    /** Shows a glowing Apple-glass live keystroke HUD above the keyboard so every typed character is visible! */
    fun showTypingKey(typedSoFar: String, activeChar: String) {
        if (!Settings.canDrawOverlays(context)) return
        handler.post {
            handler.removeCallbacks(hideTypingRunnable)
            if (typingView == null) {
                val dp = { v: Int ->
                    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
                }
                val box = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(18).toFloat()
                        setColor(Color.argb(232, 23, 27, 36))
                        setStroke(dp(1), Color.argb(145, 33, 216, 247))
                    }
                }
                val keyBadge = TextView(context).apply {
                    textSize = 13f
                    setTextColor(Color.WHITE)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(Color.rgb(24, 148, 245))
                    }
                }
                val preview = TextView(context).apply {
                    textSize = 12f
                    maxLines = 1
                    setTextColor(Color.rgb(226, 236, 250))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { leftMargin = dp(10) }
                }
                box.addView(keyBadge)
                box.addView(preview)
                typingKeyView = keyBadge
                typingTextView = preview

                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = dp(310)
                }
                try {
                    wm.addView(box, lp)
                    typingView = box
                } catch (_: Throwable) {}
            }
            typingKeyView?.text = when (activeChar) {
                " " -> "␣"
                "\n" -> "↵"
                "" -> "✓"
                else -> activeChar
            }
            val tail = if (typedSoFar.length > 26) "…" + typedSoFar.takeLast(25) else typedSoFar
            typingTextView?.text = "Typing: $tail"
            handler.postDelayed(hideTypingRunnable, 1300L)
        }
    }

    private fun hideTypingHudImmediate() {
        typingView?.let {
            try { wm.removeView(it) } catch (_: Throwable) {}
            typingView = null
            typingKeyView = null
            typingTextView = null
        }
    }

    fun hideRing() {
        handler.post {
            ringView?.let {
                try { wm.removeView(it) } catch (_: Throwable) {}
                ringView = null
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun showFloatingPill(muted: Boolean) {
        if (!Settings.canDrawOverlays(context)) return
        handler.post {
            if (pillView != null) {
                updateMuteState(muted)
                return@post
            }
            val dp = { v: Int ->
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
            }
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), dp(6), dp(7), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(99).toFloat()
                    setColor(Color.argb(232, 23, 27, 36))
                    setStroke(dp(1), Color.argb(120, 137, 201, 248))
                }
            }

            val dot = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(7) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.rgb(33, 216, 247))
                }
            }
            val title = TextView(context).apply {
                text = "LumenDesk"
                setTextColor(Color.WHITE)
                textSize = 11.5f
                setPadding(0, 0, dp(8), 0)
            }
            val muteBtn = TextView(context).apply {
                text = if (muted) "Muted" else "Mic"
                setTextColor(Color.rgb(137, 201, 248))
                textSize = 11f
                setPadding(dp(9), dp(4), dp(9), dp(4))
                background = GradientDrawable().apply {
                    cornerRadius = dp(99).toFloat()
                    setColor(Color.argb(42, 137, 201, 248))
                }
                setOnClickListener { onMuteClicked() }
            }
            val stopBtn = TextView(context).apply {
                text = "Stop"
                setTextColor(Color.WHITE)
                textSize = 11f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = dp(5) }
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    cornerRadius = dp(99).toFloat()
                    setColor(Color.rgb(217, 56, 78))
                }
                setOnClickListener { onStopClicked() }
            }

            pill.addView(dot)
            pill.addView(title)
            if (onInterruptClicked != null) {
                val interruptBtn = TextView(context).apply {
                    text = "Talk"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = dp(5) }
                    setPadding(dp(9), dp(4), dp(9), dp(4))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(99).toFloat()
                        setColor(Color.argb(95, 33, 216, 247))
                    }
                    setOnClickListener { onInterruptClicked.invoke() }
                }
                pill.addView(interruptBtn)
            }
            pill.addView(muteBtn)
            pill.addView(stopBtn)
            statusLabel = title
            muteLabel = muteBtn

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(12)
                y = dp(72)
            }

            var startX = 0; var startY = 0; var touchX = 0f; var touchY = 0f; var moved = false
            pill.setOnTouchListener { _, ev ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = lp.x; startY = lp.y; touchX = ev.rawX; touchY = ev.rawY; moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (touchX - ev.rawX).toInt()
                        val dy = (ev.rawY - touchY).toInt()
                        if (abs(dx) > 6 || abs(dy) > 6) {
                            moved = true
                            lp.x = (startX + dx).coerceAtLeast(0)
                            lp.y = (startY + dy).coerceAtLeast(24)
                            try { wm.updateViewLayout(pill, lp) } catch (_: Throwable) {}
                        }
                        true
                    }
                    else -> moved
                }
            }

            try {
                wm.addView(pill, lp)
                pillView = pill
            } catch (_: Throwable) {}
        }
    }

    fun updateMuteState(muted: Boolean) {
        handler.post {
            muteLabel?.text = if (muted) "Muted" else "Mic"
            muteLabel?.setTextColor(if (muted) Color.rgb(255, 180, 180) else Color.rgb(137, 201, 248))
        }
    }

    fun hideAll() {
        hideRing()
        handler.post {
            handler.removeCallbacks(hideTypingRunnable)
            hideTypingHudImmediate()
            pillView?.let {
                try { wm.removeView(it) } catch (_: Throwable) {}
                pillView = null
                statusLabel = null
                muteLabel = null
            }
        }
    }

    private class RingView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.2f * density
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 9.0f * density
            alpha = 72
        }
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.0f * density
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        }
        private val rect = RectF()
        private var ripX = -1f
        private var ripY = -1f
        private var ripStart = 0L

        fun triggerRipple(x: Float, y: Float) {
            ripX = x
            ripY = y
            ripStart = System.currentTimeMillis()
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val grad = LinearGradient(
                0f, h.toFloat(), w.toFloat(), 0f,
                intArrayOf(
                    Color.rgb(56, 97, 232),
                    Color.rgb(24, 148, 245),
                    Color.rgb(33, 216, 247)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            corePaint.shader = grad
            glowPaint.shader = grad
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val pad = 4.5f * density
            val rad = 28f * density
            rect.set(pad, pad, width - pad, height - pad)
            canvas.drawRoundRect(rect, rad, rad, glowPaint)
            canvas.drawRoundRect(rect, rad, rad, corePaint)

            if (ripStart > 0L) {
                val age = System.currentTimeMillis() - ripStart
                val dur = 520L
                if (age < dur) {
                    val t = age.toFloat() / dur
                    val alpha = ((1f - t) * 235f).toInt().coerceIn(0, 255)
                    val radius = (10f + t * 34f) * density
                    ripplePaint.color = Color.argb(alpha, 33, 216, 247)
                    canvas.drawCircle(ripX, ripY, radius, ripplePaint)
                    canvas.drawLine(ripX - 14f * density, ripY, ripX + 14f * density, ripY, ripplePaint)
                    canvas.drawLine(ripX, ripY - 14f * density, ripX, ripY + 14f * density, ripplePaint)
                    dotPaint.alpha = alpha
                    canvas.drawCircle(ripX, ripY, 3.2f * density, dotPaint)
                    postInvalidateOnAnimation()
                } else {
                    ripStart = 0L
                }
            }
        }
    }
}
