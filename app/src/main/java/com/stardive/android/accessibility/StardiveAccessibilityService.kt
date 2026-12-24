package com.stardive.android.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.stardive.android.protocol.ScreenElement
import com.stardive.android.protocol.SwipeDirection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Native Android replacement for iCTRL runner:
 * Reads UI accessibility tree, takes screenshots (API 30+), dispatches taps, grouped taps,
 * swipes, text input, and global Home/Back actions directly on the phone with no Mac required.
 */
class StardiveAccessibilityService : AccessibilityService() {

    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance.value = this
        _isConnected.value = true
    }

    override fun onDestroy() {
        if (_instance.value === this) {
            _instance.value = null
            _isConnected.value = false
        }
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrEmpty() && pkg != packageName) {
                lastForegroundPackage = pkg
            }
        }
    }

    @Volatile
    var lastForegroundPackage: String = ""
        private set

    fun screenSize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            Pair(bounds.width(), bounds.height())
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            Pair(metrics.widthPixels, metrics.heightPixels)
        }
    }

    fun readElements(): Triple<List<ScreenElement>, String, Boolean> {
        val (w, h) = screenSize()
        val allWindows = runCatching { windows }.getOrNull().orEmpty()
        var keyboardVisible = false
        var activePkg = lastForegroundPackage
        val elements = mutableListOf<ScreenElement>()

        val appRoot = rootInActiveWindow
        if (appRoot != null) {
            val pkg = appRoot.packageName?.toString()
            if (!pkg.isNullOrEmpty() && pkg != packageName) {
                activePkg = pkg
                lastForegroundPackage = pkg
            }
        }

        // Check if soft keyboard window is visible
        for (win in allWindows) {
            if (win.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                keyboardVisible = true
            }
        }

        // Prefer reading interactive windows (app + IME) so keyboard keys are listed
        val sortedWindows = allWindows.sortedBy {
            if (it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) 1 else 0
        }
        if (sortedWindows.isNotEmpty()) {
            for (win in sortedWindows) {
                if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION ||
                    win.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
                    win.type == AccessibilityWindowInfo.TYPE_SYSTEM
                ) {
                    val root = runCatching { win.root }.getOrNull() ?: continue
                    val pkg = root.packageName?.toString().orEmpty()
                    if (pkg == packageName) continue
                    val parsed = AccessibilityTreeReader.read(root, w, h, packageName)
                    for (el in parsed) {
                        elements.add(el.copy(index = elements.size + 1))
                        if (elements.size >= 100) break
                    }
                    if (elements.size >= 100) break
                }
            }
        } else if (appRoot != null) {
            elements.addAll(AccessibilityTreeReader.read(appRoot, w, h, packageName))
        }

        return Triple(elements, activePkg, keyboardVisible)
    }

    suspend fun captureScreenshotJpeg(maxDimension: Int = 640, quality: Int = 52): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val deferred = CompletableDeferred<ByteArray?>()
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            screenshotExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val bytes = runCatching {
                        val buffer = screenshot.hardwareBuffer
                        val hwBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                        val swBitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                        hwBitmap?.recycle()
                        buffer.close()
                        if (swBitmap == null) return@runCatching null

                        val scaled = scaleDown(swBitmap, maxDimension)
                        if (scaled !== swBitmap) swBitmap.recycle()
                        val out = ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                        scaled.recycle()
                        out.toByteArray()
                    }.getOrNull()
                    deferred.complete(bytes)
                }

                override fun onFailure(errorCode: Int) {
                    deferred.complete(null)
                }
            },
        )
        return withTimeoutOrNull(1100L) { deferred.await() }
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = maxOf(w, h)
        if (longest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(bitmap, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
    }

    suspend fun tapPoints(points: List<Pair<Float, Float>>): Boolean {
        if (points.isEmpty()) return true
        val builder = GestureDescription.Builder()
        var startTime = 0L
        val tapDuration = 30L
        val gap = 35L
        for ((x, y) in points) {
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, startTime, tapDuration)
            builder.addStroke(stroke)
            startTime += tapDuration + gap
        }
        return dispatchAndAwait(builder.build(), timeoutMs = startTime + 900L)
    }

    suspend fun swipe(direction: SwipeDirection): Boolean {
        val (w, h) = screenSize()
        val cx = w * 0.5f
        val cy = h * 0.52f
        val (sx, sy, ex, ey) = when (direction) {
            SwipeDirection.UP -> floatArrayOf(cx, h * 0.72f, cx, h * 0.25f)
            SwipeDirection.DOWN -> floatArrayOf(cx, h * 0.28f, cx, h * 0.76f)
            SwipeDirection.LEFT -> floatArrayOf(w * 0.80f, cy, w * 0.18f, cy)
            SwipeDirection.RIGHT -> floatArrayOf(w * 0.20f, cy, w * 0.82f, cy)
        }
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 200L))
            .build()
        return dispatchAndAwait(gesture, timeoutMs = 1000L)
    }

    fun typeText(text: String, submit: Boolean = false): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditable(root)
            ?: return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val typed = if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            true
        } else {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("stardive", text))
            focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
        if (typed && submit) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
        }
        return typed
    }

    fun scrollNodeFallback(direction: SwipeDirection): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findFirstScrollable(root) ?: return false
        val action = when (direction) {
            SwipeDirection.UP, SwipeDirection.LEFT -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            SwipeDirection.DOWN, SwipeDirection.RIGHT -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        return scrollable.performAction(action)
    }

    fun pressEnter(): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
                return true
            }
        }
        return false
    }

    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun splitScreen(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
        } else {
            false
        }

    fun takeSystemScreenshot(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }

    fun lockScreen(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isFocused) return node
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(runCatching { node.getChild(i) }.getOrNull())
            if (found != null) return found
        }
        return null
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val found = findFirstScrollable(runCatching { node.getChild(i) }.getOrNull())
            if (found != null) return found
        }
        return null
    }

    private suspend fun dispatchAndAwait(gesture: GestureDescription, timeoutMs: Long): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    deferred.complete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    deferred.complete(false)
                }
            },
            null,
        )
        if (!dispatched) return false
        return withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
    }

    companion object {
        private val _instance = MutableStateFlow<StardiveAccessibilityService?>(null)
        val instance: StateFlow<StardiveAccessibilityService?> = _instance.asStateFlow()

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}
