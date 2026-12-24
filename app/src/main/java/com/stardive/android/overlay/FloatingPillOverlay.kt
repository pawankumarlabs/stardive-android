package com.stardive.android.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.stardive.android.protocol.AgentPhase
import com.stardive.android.protocol.AgentStatus
import kotlin.math.abs

/**
 * Android's Dynamic Island equivalent: a dark translucent pill pinned at the top center
 * showing live status, heard transcript, risky countdown, and Stop / Cancel controls.
 */
class FloatingPillOverlay(
    private val context: Context,
    private val onStop: () -> Unit,
    private val onCancelCountdown: () -> Unit,
    private val onToggleNumbers: () -> Unit = {},
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var rootView: LinearLayout? = null
    private var dotView: View? = null
    private var labelView: TextView? = null
    private var detailView: TextView? = null
    private var numbersButton: TextView? = null
    private var actionButton: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var expanded = true
    private var currentStatus = AgentStatus(AgentPhase.LISTENING, "Listening")
    private var currentMirroring = false

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    @SuppressLint("ClickableViewAccessibility")
    fun show(initial: AgentStatus = currentStatus, mirroring: Boolean = false) {
        currentStatus = initial
        currentMirroring = mirroring
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            if (rootView != null) {
                render(initial)
                return@post
            }

            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(9), dp(10), dp(9))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(24).toFloat()
                    setColor(Color.parseColor("#E60B0F17"))
                    setStroke(dp(1), Color.parseColor("#3338BDF8"))
                }
                elevation = dp(10).toFloat()
            }

            val headerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val dot = View(context).apply {
                val size = dp(9)
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(8) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(phaseColor(initial.phase))
                }
            }

            val label = TextView(context).apply {
                textSize = 13.5f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                }
            }

            val numBtn = TextView(context).apply {
                text = "#"
                textSize = 12f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(dp(9), dp(5), dp(9), dp(5))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(6) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#2638BDF8"))
                }
                setOnClickListener { onToggleNumbers() }
            }

            val button = TextView(context).apply {
                textSize = 11.5f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setPadding(dp(11), dp(5), dp(11), dp(5))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#DC2626"))
                }
                setOnClickListener {
                    if (currentStatus.countdown != null) onCancelCountdown() else onStop()
                }
            }

            headerRow.addView(dot)
            headerRow.addView(label)
            headerRow.addView(numBtn)
            headerRow.addView(button)

            val detail = TextView(context).apply {
                textSize = 12f
                setTextColor(Color.parseColor("#B8C5D6"))
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(17), dp(3), dp(6), dp(1))
                visibility = View.GONE
            }

            container.addView(headerRow)
            container.addView(detail)

            val maxWidth = (context.resources.displayMetrics.widthPixels * 0.88f).toInt()
            val minWidth = dp(196)
            val params = WindowManager.LayoutParams(
                maxWidth.coerceAtLeast(minWidth),
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                },
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(42)
            }

            // Allow dragging the pill vertically and toggling compact/expanded on tap
            var startY = 0
            var touchY = 0f
            var moved = false
            container.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startY = params.y
                        touchY = event.rawY
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = (event.rawY - touchY).toInt()
                        if (abs(dy) > dp(6)) moved = true
                        if (moved) {
                            params.y = (startY + dy).coerceIn(dp(12), dp(600))
                            runCatching { windowManager.updateViewLayout(container, params) }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            expanded = !expanded
                            render(currentStatus)
                        }
                        true
                    }
                    else -> false
                }
            }

            runCatching {
                windowManager.addView(container, params)
                rootView = container
                dotView = dot
                labelView = label
                detailView = detail
                numbersButton = numBtn
                actionButton = button
                layoutParams = params
                render(initial)
            }
        }
    }

    fun update(status: AgentStatus, mirroring: Boolean = currentMirroring) {
        currentStatus = status
        currentMirroring = mirroring
        mainHandler.post {
            if (rootView != null) {
                render(status)
            }
        }
    }

    fun hide() {
        mainHandler.post {
            rootView?.let { runCatching { windowManager.removeView(it) } }
            rootView = null
            dotView = null
            labelView = null
            detailView = null
            numbersButton = null
            actionButton = null
            layoutParams = null
        }
    }

    private fun render(status: AgentStatus) {
        val tint = phaseColor(status.phase)
        (rootView?.background as? GradientDrawable)?.setStroke(
            dp(1),
            Color.argb(120, Color.red(tint), Color.green(tint), Color.blue(tint)),
        )
        (dotView?.background as? GradientDrawable)?.setColor(tint)

        val countdown = status.countdown
        val baseLabel = if (countdown != null) "${status.label} $countdown" else status.label
        labelView?.text = if (currentMirroring) "$baseLabel  · LIVE" else baseLabel

        val btn = actionButton
        if (btn != null) {
            if (countdown != null) {
                btn.text = "Cancel ($countdown)"
                (btn.background as? GradientDrawable)?.setColor(Color.parseColor("#EA580C"))
            } else {
                btn.text = "Stop"
                (btn.background as? GradientDrawable)?.setColor(Color.parseColor("#DC2626"))
            }
        }

        val d = detailView
        if (d != null) {
            val text = status.detail.ifBlank {
                if (status.phase == AgentPhase.LISTENING) "Say what you want done." else ""
            }
            if (expanded && text.isNotEmpty()) {
                d.text = text
                d.visibility = View.VISIBLE
            } else {
                d.visibility = View.GONE
            }
        }
    }

    private fun phaseColor(phase: AgentPhase): Int = when (phase) {
        AgentPhase.LISTENING -> Color.parseColor("#22D3EE")
        AgentPhase.THINKING -> Color.parseColor("#818CF8")
        AgentPhase.ACTING -> Color.parseColor("#3B82F6")
        AgentPhase.CONFIRMING -> Color.parseColor("#FB923C")
        AgentPhase.DONE -> Color.parseColor("#4ADE80")
        AgentPhase.ERROR -> Color.parseColor("#F87171")
    }
}
