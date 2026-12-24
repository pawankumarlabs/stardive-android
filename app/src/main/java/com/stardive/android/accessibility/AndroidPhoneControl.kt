package com.stardive.android.accessibility

import android.content.Context
import com.stardive.android.agent.pointOf
import com.stardive.android.agent.targetOf
import com.stardive.android.overlay.AgentCursorOverlay
import com.stardive.android.protocol.Action
import com.stardive.android.protocol.Observation
import com.stardive.android.protocol.PhoneControl
import com.stardive.android.protocol.SwipeDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/**
 * Implements [PhoneControl] directly on the Android device via [StardiveAccessibilityService].
 *
 * - Reads live frames from [screenMirror] in <1ms (falls back to screenshot only if mirroring is off).
 * - Animates [cursorOverlay] for every tap, grouped tap sequence, swipe trail, and typing/nav action.
 */
class AndroidPhoneControl(
    private val context: Context,
    private val screenMirror: ScreenMirrorManager? = null,
    private val cursorOverlay: AgentCursorOverlay? = null,
    private val numberBadges: com.stardive.android.overlay.NumberBadgesOverlay? = null,
    @Volatile var turboMode: Boolean = true,
) : PhoneControl {

    val fileTools = com.stardive.android.tools.FileSystemToolEngine()
    val terminalTools = com.stardive.android.tools.TerminalToolEngine()

    fun canRollback(): Boolean = fileTools.canRollback()
    fun rollbackLast() = fileTools.rollbackLast()

    private fun requireService(): StardiveAccessibilityService =
        StardiveAccessibilityService.instance.value
            ?: throw IllegalStateException("Enable Stardive Accessibility Service in Settings first.")

    override suspend fun observe(includeImage: Boolean): Observation = coroutineScope {
        val service = requireService()
        val (w, h) = service.screenSize()

        val imageDeferred = if (includeImage) {
            async(Dispatchers.Default) {
                val mirror = screenMirror
                if (mirror != null && mirror.isMirroring.value) {
                    var frame = mirror.latestFrame()
                    if (frame == null) {
                        val waitEnd = System.currentTimeMillis() + 180L
                        while (frame == null && System.currentTimeMillis() < waitEnd) {
                            delay(20L)
                            frame = mirror.latestFrame()
                        }
                    }
                    frame?.jpeg
                } else {
                    val maxDim = if (turboMode) 640 else 960
                    val quality = if (turboMode) 52 else 70
                    service.captureScreenshotJpeg(maxDimension = maxDim, quality = quality)
                }
            }
        } else {
            null
        }

        val treeDeferred = async(Dispatchers.Default) { service.readElements() }
        val (elements, pkg, keyboardVisible) = treeDeferred.await()
        numberBadges?.updateIfVisible(elements)
        val jpeg = imageDeferred?.await()
        Observation(
            jpeg = jpeg,
            width = w.toDouble(),
            height = h.toDouble(),
            elements = elements,
            appBundleID = pkg,
            keyboardVisible = keyboardVisible,
            capturedAtMs = System.currentTimeMillis(),
        )
    }

    override suspend fun perform(action: Action, decidedFrom: Observation) {
        val service = requireService()
        DiagLog.log("ACT", action.toString())
        when (action) {
            is Action.Tap, is Action.TapPoint -> perform(listOf(action), decidedFrom)
            is Action.Type -> {
                cursorOverlay?.showAction("Typing \"${action.text.take(18)}\"")
                if (!service.typeText(action.text)) {
                    throw IllegalStateException("No focused text field to type into.")
                }
            }
            is Action.Enter -> {
                cursorOverlay?.showAction("Enter")
                service.pressEnter()
            }
            is Action.Swipe -> {
                val (w, h) = service.screenSize()
                val cx = w * 0.5f
                val cy = h * 0.52f
                val (sx, sy, ex, ey) = when (action.direction) {
                    SwipeDirection.UP -> floatArrayOf(cx, h * 0.72f, cx, h * 0.25f)
                    SwipeDirection.DOWN -> floatArrayOf(cx, h * 0.28f, cx, h * 0.76f)
                    SwipeDirection.LEFT -> floatArrayOf(w * 0.80f, cy, w * 0.18f, cy)
                    SwipeDirection.RIGHT -> floatArrayOf(w * 0.20f, cy, w * 0.82f, cy)
                }
                val label = when (action.direction) {
                    SwipeDirection.UP -> "Scroll down"
                    SwipeDirection.DOWN -> "Scroll up"
                    SwipeDirection.LEFT -> "Swipe left"
                    SwipeDirection.RIGHT -> "Swipe right"
                }
                cursorOverlay?.showSwipe(sx, sy, ex, ey, label)
                if (!service.swipe(action.direction) && !service.scrollNodeFallback(action.direction)) {
                    throw IllegalStateException("Swipe gesture failed.")
                }
            }
            is Action.Home -> {
                cursorOverlay?.showAction("Home")
                service.goHome()
            }
            is Action.Back -> {
                cursorOverlay?.showAction("Back")
                service.goBack()
            }
            is Action.Open -> {
                cursorOverlay?.showAction("Opening ${action.app}")
                AppLauncher.launch(context, action.app).getOrThrow()
            }
            is Action.Volume -> {
                val msg = SystemActions.setVolume(context, action.mode).getOrThrow()
                cursorOverlay?.showAction(msg)
            }
            is Action.Brightness -> {
                val msg = SystemActions.setBrightness(context, action.mode, service).getOrThrow()
                cursorOverlay?.showAction(msg)
            }
            is Action.Torch -> {
                val msg = SystemActions.setTorch(context, action.on).getOrThrow()
                cursorOverlay?.showAction(msg)
            }
            is Action.Media -> {
                val msg = SystemActions.dispatchMedia(context, action.command).getOrThrow()
                cursorOverlay?.showAction(msg)
            }
            is Action.QuickSettings -> {
                cursorOverlay?.showAction("Quick Settings")
                service.openQuickSettings()
            }
            is Action.Notifications -> {
                cursorOverlay?.showAction("Notifications")
                service.openNotifications()
            }
            is Action.Recents -> {
                cursorOverlay?.showAction("Recent Apps")
                service.openRecents()
            }
            is Action.SplitScreen -> {
                cursorOverlay?.showAction("Split Screen")
                service.splitScreen()
            }
            is Action.Screenshot -> {
                cursorOverlay?.showAction("Screenshot")
                service.takeSystemScreenshot()
            }
            is Action.LockScreen -> {
                cursorOverlay?.showAction("Locking screen")
                service.lockScreen()
            }
            is Action.ShowNumbers -> {
                val (elements, _, _) = service.readElements()
                numberBadges?.show(elements)
                cursorOverlay?.showAction("Numbers shown (${elements.size.coerceAtMost(48)})")
            }
            is Action.HideNumbers -> {
                numberBadges?.hide()
                cursorOverlay?.showAction("Numbers hidden")
            }
            is Action.SetAlarm -> {
                val msg = SystemActions.setAlarm(context, action.hour, action.minute, action.label).getOrThrow()
                cursorOverlay?.showAction(msg)
            }
            is Action.SetTimer -> {
                val msg = SystemActions.setTimer(context, action.seconds, action.label).getOrThrow()
                cursorOverlay?.showAction(msg)
            }
            is Action.Dial -> {
                val msg = SystemActions.dialNumber(context, action.number).getOrThrow()
                cursorOverlay?.showAction(msg)
            }
            is Action.OpenUrl -> {
                val msg = SystemActions.openUrl(context, action.url).getOrThrow()
                cursorOverlay?.showAction(msg)
            }
            is Action.SearchInApp -> {
                val msg = SystemActions.openSearch(context, action.app, action.query).getOrThrow()
                cursorOverlay?.showAction(msg)
            }
            is Action.SystemPanel -> {
                val msg = SystemActions.openPanel(context, action.panel, service).getOrThrow()
                cursorOverlay?.showAction(msg)
            }
            is Action.Wait -> {
                cursorOverlay?.showAction("Waiting")
                val ms = (action.seconds * 1000.0).toLong().coerceIn(0L, 10_000L)
                delay(ms)
            }
            is Action.Confirm, is Action.Say, is Action.Done,
            is Action.Plan, is Action.Verify,
            is Action.ListDir, is Action.InspectFile, is Action.MakeDir,
            is Action.MoveFile, is Action.RenameFile, is Action.OrganizeDir,
            is Action.Rollback, is Action.Shell,
            -> Unit
        }
    }

    override suspend fun executeTool(action: Action): com.stardive.android.agent.ToolResult? {
        val result = when (action) {
            is Action.ListDir -> fileTools.listDir(action.path)
            is Action.InspectFile -> fileTools.inspectFile(action.path)
            is Action.MakeDir -> fileTools.makeDir(action.path)
            is Action.MoveFile -> fileTools.moveFile(action.from, action.to)
            is Action.RenameFile -> fileTools.renameFile(action.path, action.newName)
            is Action.OrganizeDir -> fileTools.organizeDirectory(action.path)
            is Action.Rollback -> fileTools.rollbackLast()
            is Action.Shell -> terminalTools.execute(action.command)
            else -> return null
        }
        DiagLog.log("ACT", "Tool ${action::class.simpleName}: ok=${result.ok} ${result.summary}")
        cursorOverlay?.showAction(result.summary.take(28), risky = !result.ok)
        return result
    }

    override suspend fun perform(taps: List<Action>, decidedFrom: Observation) {
        val service = requireService()
        val screenAgeMs = (System.currentTimeMillis() - decidedFrom.capturedAtMs).coerceAtLeast(0L)
        val coords = mutableListOf<Pair<Float, Float>>()
        val labels = mutableListOf<String>()
        for (tap in taps) {
            val pt = decidedFrom.pointOf(tap)
                ?: throw IllegalStateException("Tap target missing on screen.")
            val rawLabel = decidedFrom.targetOf(tap)?.label.orEmpty()
            TapLog.record(rawLabel, pt.first, pt.second, screenAgeMs)
            coords.add(Pair(pt.first.toFloat(), pt.second.toFloat()))
            labels.add(if (rawLabel.isNotBlank()) "Tap $rawLabel" else "Tap (${pt.first.toInt()}, ${pt.second.toInt()})")
        }
        if (coords.size == 1) {
            cursorOverlay?.showTap(coords[0].first, coords[0].second, labels[0])
        } else {
            cursorOverlay?.showGroupedTaps(coords, labels)
        }
        if (!service.tapPoints(coords)) {
            throw IllegalStateException("Touch gesture was cancelled by Android.")
        }
    }
}
