package com.stardive.android.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Full-screen click-through overlay rendering a 60/120fps VSYNC-driven AI mouse cursor.
 *
 * Uses [Choreographer] physics with:
 * - Curved quadratic Bezier glide (never teleports in a straight line)
 * - Subtle velocity-coupled pointer tilt + spring click rebound
 * - Zero-allocation 14-point fading comet wake behind the cursor
 * - Target-lock ring + dual expanding click ripple on tap
 * - Alive breathing halo while Thinking / Confirming
 * - High-contrast white/dark/cyan pointer visible over both dark and light apps
 */
class AgentCursorOverlay(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var cursorView: CursorCanvasView? = null
    private var attached = false

    @Volatile
    var enabled: Boolean = true
        set(value) {
            field = value
            if (!value) hide()
        }

    fun showTap(x: Float, y: Float, label: String = "", risky: Boolean = false) {
        if (!enabled) return
        mainHandler.post {
            val view = ensureAttached() ?: return@post
            view.triggerTap(x, y, label, risky)
        }
    }

    fun showGroupedTaps(points: List<Pair<Float, Float>>, labels: List<String>) {
        if (!enabled || points.isEmpty()) return
        mainHandler.post {
            val view = ensureAttached() ?: return@post
            points.forEachIndexed { idx, pt ->
                val delayMs = idx * 130L
                val lbl = labels.getOrNull(idx).orEmpty()
                mainHandler.postDelayed({
                    if (enabled && attached) {
                        view.triggerTap(pt.first, pt.second, lbl, risky = false)
                    }
                }, delayMs)
            }
        }
    }

    fun showSwipe(startX: Float, startY: Float, endX: Float, endY: Float, label: String) {
        if (!enabled) return
        mainHandler.post {
            val view = ensureAttached() ?: return@post
            view.triggerSwipe(startX, startY, endX, endY, label)
        }
    }

    fun showAction(label: String, risky: Boolean = false) {
        if (!enabled) return
        mainHandler.post {
            val view = ensureAttached() ?: return@post
            view.showStatus(label, risky)
        }
    }

    fun hide() {
        mainHandler.post {
            val v = cursorView ?: return@post
            v.stopLoop()
            runCatching { windowManager.removeView(v) }
            cursorView = null
            attached = false
        }
    }

    private fun ensureAttached(): CursorCanvasView? {
        if (!Settings.canDrawOverlays(context)) return null
        cursorView?.let { if (attached) return it }

        val view = CursorCanvasView(context)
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
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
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
            cursorView = view
            attached = true
            view
        }.getOrNull()
    }

    private class CursorCanvasView(context: Context) : View(context), Choreographer.FrameCallback {
        private val density = context.resources.displayMetrics.density
        private fun dp(v: Float): Float = v * density

        private val choreographer = Choreographer.getInstance()
        private var loopRunning = false
        private var lastFrameNanos = 0L

        // Cursor position & motion state
        private var cursorX: Float = context.resources.displayMetrics.widthPixels * 0.5f
        private var cursorY: Float = context.resources.displayMetrics.heightPixels * 0.48f
        private var tiltDeg: Float = 0f
        private var scale: Float = 1f
        private var globalAlpha: Float = 0f
        private var targetAlpha: Float = 0f
        private var accentColor: Int = COLOR_CYAN
        private var isThinking: Boolean = false
        private var breathPhase: Float = 0f
        private var idleTimerSec: Float = 0f
        private var tagText: String = ""

        // Active Bezier flight (tap or swipe)
        private var moving = false
        private var moveElapsed = 0f
        private var moveDuration = 0.28f
        private var startX = 0f
        private var startY = 0f
        private var ctrlX = 0f
        private var ctrlY = 0f
        private var endX = 0f
        private var endY = 0f
        private var isSwipeMove = false
        private var pendingRipple = false
        private var pendingSwipeAfterGlide = false
        private var swipeEndX = 0f
        private var swipeEndY = 0f

        // Spring-smoothed floating action pill position
        private var tagX = cursorX + dp(20f)
        private var tagY = cursorY + dp(15f)

        // Click ripple burst
        private var rippleActive = false
        private var rippleX = 0f
        private var rippleY = 0f
        private var rippleT = 1f
        private var lockRingAlpha = 0f

        // Zero-allocation circular buffer for silky comet trail
        private val trailCount = 14
        private val trailX = FloatArray(trailCount)
        private val trailY = FloatArray(trailCount)
        private val trailLife = FloatArray(trailCount)
        private var trailHead = 0

        // Pre-allocated vector shapes & paints (zero GC inside onDraw)
        private val arrowPath = Path().apply {
            moveTo(0f, 0f)
            lineTo(0f, dp(25f))
            lineTo(dp(6.4f), dp(19.2f))
            lineTo(dp(11.4f), dp(28.5f))
            lineTo(dp(15.2f), dp(26.6f))
            lineTo(dp(10.2f), dp(17.4f))
            lineTo(dp(18.8f), dp(16.8f))
            close()
        }

        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(95, 0, 0, 0)
        }
        private val bodyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.8f)
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color.parseColor("#0F172A")
        }
        private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(4.5f)
            strokeJoin = Paint.Join.ROUND
            color = COLOR_CYAN
        }
        private val tipDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = COLOR_CYAN
        }
        private val trailDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = COLOR_CYAN
        }
        private val trailLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = COLOR_CYAN
        }
        private val rippleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2.8f)
            color = COLOR_CYAN
        }
        private val rippleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = COLOR_CYAN
        }
        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2.0f)
            color = COLOR_CYAN
        }
        private val tagBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#EB0B1120")
        }
        private val tagBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.25f)
            color = COLOR_CYAN
        }
        private val tagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(11.5f)
            isFakeBoldText = true
        }
        private val tagRect = RectF()

        fun triggerTap(tx: Float, ty: Float, label: String, risky: Boolean) {
            isThinking = false
            pendingSwipeAfterGlide = false
            accentColor = if (risky) COLOR_ORANGE else COLOR_CYAN
            tagText = label.take(26)
            targetAlpha = 1f
            if (globalAlpha < 0.08f) {
                globalAlpha = 0.25f
                cursorX = (tx - dp(80f)).coerceIn(dp(20f), width.coerceAtLeast(100) - dp(20f))
                cursorY = (ty + dp(70f)).coerceIn(dp(20f), height.coerceAtLeast(100) - dp(20f))
                tagX = cursorX + dp(20f)
                tagY = cursorY + dp(15f)
            }
            idleTimerSec = 0f

            startGlideTo(tx, ty, swipe = false)
            val dist = hypot((tx - startX).toDouble(), (ty - startY).toDouble()).toFloat()
            rippleX = tx
            rippleY = ty
            if (dist < dp(18f)) {
                rippleT = 0f
                rippleActive = true
                lockRingAlpha = 1f
                pendingRipple = false
            } else {
                pendingRipple = true
                rippleActive = false
                lockRingAlpha = 0f
            }

            ensureLoop()
        }

        fun triggerSwipe(sx: Float, sy: Float, ex: Float, ey: Float, label: String) {
            isThinking = false
            pendingRipple = false
            accentColor = COLOR_BLUE
            tagText = label.take(26)
            targetAlpha = 1f
            if (globalAlpha < 0.1f) {
                globalAlpha = 0.35f
                cursorX = (sx - dp(50f)).coerceIn(dp(20f), width.coerceAtLeast(100) - dp(20f))
                cursorY = (sy + dp(40f)).coerceIn(dp(20f), height.coerceAtLeast(100) - dp(20f))
                tagX = cursorX + dp(20f)
                tagY = cursorY + dp(15f)
            }
            idleTimerSec = 0f
            rippleActive = false

            val distToStart = hypot((sx - cursorX).toDouble(), (sy - cursorY).toDouble()).toFloat()
            if (distToStart > dp(28f)) {
                // Smoothly glide to swipe start point first instead of teleporting
                pendingSwipeAfterGlide = true
                swipeEndX = ex
                swipeEndY = ey
                startGlideTo(sx, sy, swipe = false, durationCap = 0.24f)
            } else {
                pendingSwipeAfterGlide = false
                startGlideTo(ex, ey, swipe = true)
            }
            ensureLoop()
        }

        private fun startGlideTo(tx: Float, ty: Float, swipe: Boolean, durationCap: Float = 0.48f) {
            startX = cursorX
            startY = cursorY
            endX = tx
            endY = ty
            val dx = tx - startX
            val dy = ty - startY
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()

            if (swipe) {
                // Gentle human thumb arc for swipes
                val arc = (dist * 0.05f).coerceIn(dp(4f), dp(22f))
                val nx = if (dist > 1f) -dy / dist else 0f
                val ny = if (dist > 1f) dx / dist else -1f
                ctrlX = (startX + tx) * 0.5f + nx * arc
                ctrlY = (startY + ty) * 0.5f + ny * arc
                moveDuration = (0.34f + dist / 3200f).coerceIn(0.32f, 0.52f)
            } else {
                // Natural human wrist arc for pointer glides
                val arcSign = if (dx >= 0f) -1f else 1f
                val arcMagnitude = (dist * 0.14f).coerceIn(dp(10f), dp(64f))
                val nx = if (dist > 1f) -dy / dist else 0f
                val ny = if (dist > 1f) dx / dist else -1f
                ctrlX = (startX + tx) * 0.5f + nx * arcMagnitude * arcSign
                ctrlY = (startY + ty) * 0.5f + ny * arcMagnitude * arcSign
                moveDuration = (0.26f + dist / 2400f).coerceIn(0.24f, durationCap)
            }
            moveElapsed = 0f
            moving = true
            isSwipeMove = swipe
        }

        fun showStatus(label: String, risky: Boolean) {
            accentColor = if (risky) COLOR_ORANGE else COLOR_CYAN
            tagText = label.take(30)
            targetAlpha = 1f
            if (globalAlpha < 0.15f) globalAlpha = 0.35f
            isThinking = label.contains("Think", ignoreCase = true) || risky
            idleTimerSec = 0f
            ensureLoop()
        }

        fun stopLoop() {
            if (loopRunning) {
                choreographer.removeFrameCallback(this)
                loopRunning = false
            }
            lastFrameNanos = 0L
        }

        private fun ensureLoop() {
            if (!loopRunning) {
                loopRunning = true
                lastFrameNanos = 0L
                choreographer.postFrameCallback(this)
            }
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (!loopRunning) return
            val dt = if (lastFrameNanos == 0L) {
                0.016f
            } else {
                ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
            }
            lastFrameNanos = frameTimeNanos

            update(dt)
            invalidate()

            val anyTrail = hasLiveTrail()
            val stillBusy = moving || rippleActive || anyTrail || isThinking ||
                globalAlpha > 0.01f || targetAlpha > 0.01f
            if (stillBusy) {
                choreographer.postFrameCallback(this)
            } else {
                loopRunning = false
                lastFrameNanos = 0L
            }
        }

        private fun update(dt: Float) {
            // Smooth alpha fade in/out
            val alphaSpeed = if (targetAlpha > globalAlpha) 9.5f else 3.2f
            globalAlpha += (targetAlpha - globalAlpha) * (1f - kotlin.math.exp(-alphaSpeed * dt))
            breathPhase += dt * 4.2f

            // Decay trail points smoothly
            val trailDecay = if (isSwipeMove) 2.2f else 3.6f
            for (i in 0 until trailCount) {
                if (trailLife[i] > 0f) {
                    trailLife[i] = (trailLife[i] - dt * trailDecay).coerceAtLeast(0f)
                }
            }

            // Minimum-jerk Bezier glide + velocity tilt
            if (moving) {
                moveElapsed += dt
                val rawT = (moveElapsed / moveDuration).coerceIn(0f, 1f)
                val eased = smootherStep(rawT)
                val inv = 1f - eased
                val nextX = inv * inv * startX + 2f * inv * eased * ctrlX + eased * eased * endX
                val nextY = inv * inv * startY + 2f * inv * eased * ctrlY + eased * eased * endY

                val vx = nextX - cursorX
                val vy = nextY - cursorY
                val speed = sqrt(vx * vx + vy * vy)
                if (speed > 0.35f) {
                    pushTrailPoint(nextX, nextY, if (isSwipeMove) 1.0f else 0.72f)
                    val desiredTilt = (vx / dp(28f)).coerceIn(-1f, 1f) * 11f
                    tiltDeg += (desiredTilt - tiltDeg) * (1f - kotlin.math.exp(-14f * dt))
                }
                cursorX = nextX
                cursorY = nextY

                if (isSwipeMove) {
                    scale += (0.86f - scale) * (1f - kotlin.math.exp(-16f * dt))
                }

                // Trigger click ripple naturally right as the pointer lands
                if (pendingRipple && rawT >= 0.86f) {
                    pendingRipple = false
                    rippleT = 0f
                    rippleActive = true
                    lockRingAlpha = 1f
                }

                if (rawT >= 1f) {
                    if (pendingSwipeAfterGlide) {
                        pendingSwipeAfterGlide = false
                        startGlideTo(swipeEndX, swipeEndY, swipe = true)
                    } else {
                        moving = false
                        isSwipeMove = false
                        if (!rippleActive) {
                            scale = 1.0f
                        }
                    }
                }
            } else {
                tiltDeg += (0f - tiltDeg) * (1f - kotlin.math.exp(-10f * dt))
            }

            // Smooth spring-lagged pill tag follow
            val tagFollow = 1f - kotlin.math.exp(-14f * dt)
            val targetTagX = cursorX + dp(20f)
            val targetTagY = cursorY + dp(15f)
            tagX += (targetTagX - tagX) * tagFollow
            tagY += (targetTagY - tagY) * tagFollow

            // Click ripple & tactile press rebound
            if (rippleActive) {
                rippleT += dt * 2.15f
                lockRingAlpha = (1f - rippleT * 1.4f).coerceIn(0f, 1f)
                val p = rippleT.coerceIn(0f, 1f)
                scale = when {
                    p < 0.18f -> 1f - 0.22f * (p / 0.18f)
                    p < 0.42f -> 0.78f + 0.28f * ((p - 0.18f) / 0.24f)
                    p < 0.72f -> 1.06f - 0.06f * ((p - 0.42f) / 0.30f)
                    else -> 1f
                }
                if (rippleT >= 1f) {
                    rippleActive = false
                    scale = 1f
                }
            } else if (!moving) {
                scale += (1f - scale) * (1f - kotlin.math.exp(-14f * dt))
            }

            // Fade out after brief idle pause (unless actively thinking)
            if (!moving && !rippleActive && !isThinking) {
                idleTimerSec += dt
                if (idleTimerSec > 1.85f) {
                    targetAlpha = 0f
                }
            }
        }

        private fun pushTrailPoint(x: Float, y: Float, life: Float) {
            trailX[trailHead] = x
            trailY[trailHead] = y
            trailLife[trailHead] = life
            trailHead = (trailHead + 1) % trailCount
        }

        private fun hasLiveTrail(): Boolean {
            for (i in 0 until trailCount) {
                if (trailLife[i] > 0.01f) return true
            }
            return false
        }

        override fun onDraw(canvas: Canvas) {
            if (globalAlpha <= 0.01f && !rippleActive && !hasLiveTrail()) return

            // 1. Silky fading comet wake behind cursor path
            var prevIdx = -1
            for (step in 0 until trailCount) {
                val idx = (trailHead + step) % trailCount
                val life = trailLife[idx]
                if (life <= 0.02f) {
                    prevIdx = -1
                    continue
                }
                val x = trailX[idx]
                val y = trailY[idx]
                if (prevIdx >= 0) {
                    val prevLife = trailLife[prevIdx]
                    if (prevLife > 0.02f) {
                        trailLinePaint.strokeWidth = dp(2.0f + 5.5f * life)
                        trailLinePaint.color = withAlpha(accentColor, (life * globalAlpha * 135f).toInt())
                        canvas.drawLine(trailX[prevIdx], trailY[prevIdx], x, y, trailLinePaint)
                    }
                }
                trailDotPaint.color = withAlpha(accentColor, (life * globalAlpha * 110f).toInt())
                canvas.drawCircle(x, y, dp(1.5f + 2.8f * life), trailDotPaint)
                prevIdx = idx
            }

            // 2. Dual-ring click ripple + target-lock ring
            if (rippleActive) {
                val p = rippleT.coerceIn(0f, 1f)
                val eased = 1f - (1f - p) * (1f - p)
                val r1 = dp(6f) + dp(34f) * eased
                val a1 = ((1f - p) * 235f * globalAlpha).toInt()
                rippleFillPaint.color = withAlpha(accentColor, ((1f - p) * 60f * globalAlpha).toInt())
                canvas.drawCircle(rippleX, rippleY, r1 * 0.72f, rippleFillPaint)
                rippleStrokePaint.strokeWidth = dp(2.8f * (1f - p * 0.4f))
                rippleStrokePaint.color = withAlpha(accentColor, a1)
                canvas.drawCircle(rippleX, rippleY, r1, rippleStrokePaint)

                if (lockRingAlpha > 0.02f) {
                    val r2 = dp(12f) + dp(10f) * p
                    haloPaint.strokeWidth = dp(1.8f)
                    haloPaint.color = withAlpha(Color.WHITE, (lockRingAlpha * 190f).toInt())
                    canvas.drawCircle(rippleX, rippleY, r2, haloPaint)
                }
            }

            if (globalAlpha <= 0.01f) return
            val alphaInt = (globalAlpha * 255f).toInt().coerceIn(0, 255)

            // 3. Subtle breathing halo when Thinking / Confirming
            val bobY = if (isThinking && !moving) sin(breathPhase) * dp(2.8f) else 0f
            if (isThinking) {
                val pulse = (sin(breathPhase * 1.4f) + 1f) * 0.5f
                haloPaint.strokeWidth = dp(2.2f)
                haloPaint.color = withAlpha(accentColor, ((0.25f + 0.55f * pulse) * globalAlpha * 255f).toInt())
                canvas.drawCircle(cursorX, cursorY + bobY, dp(10f + 12f * pulse), haloPaint)
            }

            // 4. Compact action tag next to pointer
            if (tagText.isNotEmpty()) {
                val textW = tagTextPaint.measureText(tagText)
                val padH = dp(9.5f)
                val pillW = textW + padH * 2f
                val pillH = dp(24f)
                val preferredLeft = tagX
                val left = if (preferredLeft + pillW > width - dp(10f)) {
                    (cursorX - pillW - dp(10f)).coerceAtLeast(dp(8f))
                } else {
                    preferredLeft
                }
                val top = (tagY + bobY)
                    .coerceIn(dp(24f), (height - pillH - dp(24f)).coerceAtLeast(dp(24f)))
                tagRect.set(left, top, left + pillW, top + pillH)

                tagBgPaint.alpha = (globalAlpha * 235f).toInt()
                tagBorderPaint.color = withAlpha(accentColor, (globalAlpha * 200f).toInt())
                tagTextPaint.alpha = alphaInt
                canvas.drawRoundRect(tagRect, pillH * 0.5f, pillH * 0.5f, tagBgPaint)
                canvas.drawRoundRect(tagRect, pillH * 0.5f, pillH * 0.5f, tagBorderPaint)
                val textY = top + pillH * 0.5f - (tagTextPaint.descent() + tagTextPaint.ascent()) * 0.5f
                canvas.drawText(tagText, left + padH, textY, tagTextPaint)
            }

            // 5. High-contrast Skydive pointer (soft shadow + cyan aura + white arrow + dark rim + luminous tip)
            canvas.save()
            canvas.translate(cursorX, cursorY + bobY)
            canvas.rotate(tiltDeg)
            canvas.scale(scale, scale)

            canvas.save()
            canvas.translate(dp(1.8f), dp(2.6f))
            shadowPaint.alpha = (globalAlpha * 95f).toInt()
            canvas.drawPath(arrowPath, shadowPaint)
            canvas.restore()

            auraPaint.color = withAlpha(accentColor, (globalAlpha * 95f).toInt())
            canvas.drawPath(arrowPath, auraPaint)

            bodyFillPaint.alpha = alphaInt
            canvas.drawPath(arrowPath, bodyFillPaint)

            outlinePaint.alpha = (globalAlpha * 235f).toInt()
            canvas.drawPath(arrowPath, outlinePaint)

            tipDotPaint.color = withAlpha(accentColor, alphaInt)
            canvas.drawCircle(0f, 0f, dp(2.6f), tipDotPaint)
            canvas.restore()
        }

        private fun withAlpha(color: Int, alpha: Int): Int =
            Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

    companion object {
        private val COLOR_CYAN = Color.parseColor("#38BDF8")
        private val COLOR_BLUE = Color.parseColor("#60A5FA")
        private val COLOR_ORANGE = Color.parseColor("#FB923C")

        /** Quintic minimum-jerk S-curve (zero velocity & zero acceleration at endpoints). */
        internal fun smootherStep(t: Float): Float {
            val c = t.coerceIn(0f, 1f)
            return c * c * c * (c * (c * 6f - 15f) + 10f)
        }
    }
}
