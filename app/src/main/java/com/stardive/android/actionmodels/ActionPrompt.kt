package com.stardive.android.actionmodels

import com.stardive.android.accessibility.AppLauncher
import com.stardive.android.protocol.ModelRequest
import com.stardive.android.protocol.Observation
import com.stardive.android.protocol.ScreenElement
import kotlin.math.round

/**
 * Android-native system prompt & user text optimized for fast single-shot actions,
 * native Android system controls (never hunting through Settings for volume/brightness/torch),
 * and bilingual English + Hindi/Hinglish voice understanding.
 */
object ActionPrompt {
    fun system(coordinates: ModelCoordinates = ModelCoordinates.POINTS): String {
        val (tapPoint, readPoint) = when (coordinates) {
            ModelCoordinates.POINTS -> Pair(
                "tap a point in screen pixels (not 0-1000), origin top left",
                "read it from the screenshot, which matches the reported screen dimensions"
            )
            ModelCoordinates.NORMALIZED_1000 -> Pair(
                "tap a point, 0-1000 across and 0-1000 down the screen",
                "read it from the screenshot"
            )
        }
        return """
You operate the user's Android phone in real time. Each message gives their instruction, steps already taken, screen size, active app, numbered visible elements, and a live mirrored screen image.

Reply in plain text with actions only, one per line, nothing else:
tap <n>                 tap element n of the list
tap_xy <x> <y>          $tapPoint
type "<text>"           type into the focused field
enter                   press the keyboard's Return, Search or Send key
swipe <up|down|left|right>
home                    go to the Home Screen
back                    press the Android Back button
open "<app name>"       open an app directly (e.g. open "File Manager")
volume <up|down|mute|unmute|max|0-100>   adjust media volume directly (NEVER open Settings!)
brightness <up|down|max|low|0-100>       adjust screen brightness directly
torch <on|off>          toggle flashlight/torch directly
media <play|pause|toggle|next|prev>      control music/video playback
quick_settings          pull down Quick Settings shade
notifications           pull down Notifications shade
recents                 open recent apps switcher
screenshot              take a system screenshot
lock_screen             lock the phone
panel <internet|wifi|volume|bluetooth|nfc|hotspot>   open compact floating system panel
wait <seconds>
confirm "<what>"        announce a risky action before it
say "<text>"            a short answer for the user
done "<few words>"      the instruction is complete

Critical rules:
- SYSTEM FIRST: Never open the full Settings app to change volume, brightness, flashlight, Wi-Fi, mobile data, Bluetooth, notifications, or media. Always use volume, brightness, torch, panel, quick_settings, notifications, or media directly and end with done.
- INDEPENDENT INTENT: The currently open app is NOT the target if the user asks to open a different app! For example, if YouTube is open and the user says "file manager open karo" or "open WhatsApp", immediately emit: open "File Manager" (and done), NEVER search for it inside YouTube.
- ENGLISH & HINGLISH: Understand Hindi/Hinglish naturally: kholo/chalao=open, band karo=turn off/close, chalu karo=turn on, kam karo/dheere=decrease, badhao/badao/tez=increase, awaz=volume, roshni=brightness, peeche/wapas=back, neeche=scroll down, upar=scroll up, likho=type, dhundo/khojo=search, bhejo=send.
- Emit every action you can decide from this screen, in order, then stop. Unless you emitted done, you will be shown the new screen. Stop after an action that opens an unknown screen.
- Prefer tap <n> on the most specific control. Use tap_xy only when no listed element fits; otherwise $readPoint.
- The dark pill at the top centre is this assistant's own status overlay. Ignore it.
- type needs a focused field: tap the field first unless the keyboard is up.
- Right before an action that sends, posts, pays, buys or deletes, emit confirm "<what it will do>".
- Answer questions with say, from what is on the screen.
- CONVERSATION MEMORY: Use "Recent conversation memory" when the user refers to earlier turns (e.g. "wohi", "aage badhao", "jo pehle bola tha", "continue", "same one"). Still treat fresh unrelated commands independently.
- An instruction marked unfinished is cut off mid-sentence: emit only certain steps (like opening the app named), or just: wait
- When the instruction is complete, or your actions will complete it, end with done.
""".trimIndent()
    }

    fun userText(request: ModelRequest, coordinates: ModelCoordinates = ModelCoordinates.POINTS): String {
        val obs = request.observation
        val sb = StringBuilder()
        if (request.memoryContext.isNotBlank()) {
            sb.append("Recent conversation memory (prior turns — continue naturally if user refers back):\n")
            sb.append(request.memoryContext.trim()).append("\n\n")
        }
        if (request.sentenceUnfinished) {
            sb.append("Instruction (unfinished, user still speaking): ").append(request.instruction).append('\n')
        } else {
            sb.append("Instruction: ").append(request.instruction).append('\n')
        }
        if (request.history.isEmpty()) {
            sb.append("Steps already taken: none\n")
        } else {
            sb.append("Steps already taken:\n")
            for (step in request.history) {
                val action = coordinates.fromScreen(step.action, obs.width, obs.height)
                val target = if (step.target.isEmpty()) "" else " (${step.target})"
                sb.append(ActionLine.format(action)).append(target).append(" -> ").append(step.outcome).append('\n')
            }
        }
        when (coordinates) {
            ModelCoordinates.POINTS -> sb.append("Screen: ").append(integer(obs.width)).append('x').append(integer(obs.height)).append(" px")
            ModelCoordinates.NORMALIZED_1000 -> sb.append("Screen: positions 0-1000 across and down")
        }
        if (obs.appBundleID.isNotEmpty()) {
            val friendly = runCatching { AppLauncher.friendlyAppName(obs.appBundleID) }.getOrDefault("")
            if (friendly.isNotEmpty() && !friendly.equals(obs.appBundleID, ignoreCase = true)) {
                sb.append(", current app ").append(friendly).append(" (").append(obs.appBundleID).append(')')
            } else {
                sb.append(", current app ").append(obs.appBundleID)
            }
        }
        if (obs.keyboardVisible) sb.append(", keyboard up")
        if (obs.elements.isEmpty()) {
            sb.append("\nElements: none")
        } else {
            sb.append("\nElements:")
            for (el in obs.elements) {
                val (cx, cy) = coordinates.fromScreen(el.centerX, el.centerY, obs.width, obs.height)
                sb.append('\n').append(el.index).append(' ').append(el.kind)
                    .append(quotedName(el))
                    .append(" at ").append(integer(cx)).append(',').append(integer(cy))
                if (el.kind == "Button" && el.label.isNotEmpty()) {
                    sb.append(buttonHint(el, obs))
                }
            }
        }
        return sb.toString()
    }

    private fun buttonHint(button: ScreenElement, screen: Observation): String {
        val x = button.centerX
        val y = button.centerY
        var hint = ""
        if ((x < screen.width / 3.0 || x > screen.width * 2.0 / 3.0) &&
            (y < screen.height / 3.0 || y > screen.height * 2.0 / 3.0)
        ) {
            val vert = if (y < screen.height / 2.0) "top" else "bottom"
            val horiz = if (x < screen.width / 2.0) "left" else "right"
            hint = " [$vert $horiz]"
        }
        val id = button.identifier
        if (id.length <= 48 &&
            id.lowercase().endsWith("button") &&
            !id.equals(button.label, ignoreCase = true) &&
            id.all { it.code < 128 && (it.isLetter() || it in "._-") }
        ) {
            hint += " id:$id"
        }
        return hint
    }

    private fun quotedName(element: ScreenElement): String {
        val name = element.label.ifEmpty { element.identifier }
        if (name.isEmpty()) return ""
        val clean = name.replace("\"", "\\\"").replace("\n", " ")
        return " \"$clean\""
    }

    private fun integer(value: Double): Int = if (value.isFinite()) round(value).toInt() else 0
}
