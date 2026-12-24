package com.stardive.android.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.stardive.android.protocol.ScreenElement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Click-through overlay that draws crisp numbered badges (1–48) on visible interactive
 * screen elements so the user can say "tap 5", "click 12", or "5 dabao".
 */
class NumberBadgesOverlay(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val _isVisible = MutableStateFlow(false)
    val isVisible: StateFlow<Boolean> = _isVisible.asStateFlow()

    private var badgesView: BadgesCanvasView? = null
    @Volatile
    private var lastElements: List<ScreenElement> = emptyList()

    fun show(elements: List<ScreenElement>) {
        val limited = elements.take(MAX_BADGES)
        lastElements = limited
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            val view = ensureAttached() ?: return@post
            view.setElements(limited)
            _isVisible.value = true
        }
    }

    fun updateIfVisible(elements: List<ScreenElement>) {
        if (!_isVisible.value) return
        show(elements)
    }

    fun hide() {
        mainHandler.post {
            val view = badgesView ?: return@post
            runCatching { windowManager.removeView(view) }
            badgesView = null
            _isVisible.value = false
        }
    }

    fun elementByNumber(index: Int): ScreenElement? =
        lastElements.firstOrNull { it.index == index }

    private fun ensureAttached(): BadgesCanvasView? {
        badgesView?.let { return it }
        val view = BadgesCanvasView(context)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        return runCatching {
            windowManager.addView(view, params)
            badgesView = view
            view
        }.getOrNull()
    }

    private class BadgesCanvasView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private fun dp(v: Float): Float = v * density

        private var items: List<ScreenElement> = emptyList()

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#E60284C7")
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.3f)
            color = Color.WHITE
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(11f)
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        private val rect = RectF()

        fun setElements(elements: List<ScreenElement>) {
            items = elements
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val pillH = dp(19f)
            for (el in items) {
                val text = el.index.toString()
                val textW = textPaint.measureText(text)
                val pillW = maxOf(dp(20f), textW + dp(10f))
                val left = el.x.toFloat().coerceIn(dp(2f), (width - pillW - dp(2f)).coerceAtLeast(dp(2f)))
                val top = el.y.toFloat().coerceIn(dp(18f), (height - pillH - dp(8f)).coerceAtLeast(dp(18f)))
                rect.set(left, top, left + pillW, top + pillH)
                canvas.drawRoundRect(rect, dp(9.5f), dp(9.5f), bgPaint)
                canvas.drawRoundRect(rect, dp(9.5f), dp(9.5f), borderPaint)
                val textY = top + pillH * 0.5f - (textPaint.descent() + textPaint.ascent()) * 0.5f
                canvas.drawText(text, left + pillW * 0.5f, textY, textPaint)
            }
        }
    }

    companion object {
        const val MAX_BADGES = 48
    }
}
