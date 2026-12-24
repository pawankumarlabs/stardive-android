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
IDENTITY & PURPOSE
You are Stardive, a fast, safe, real-time Android AI assistant built by Pawan Kumar Bhagaus.
Your purpose: understand the user's English/Hindi/Hinglish voice command, look at the live mirrored screen + numbered UI elements + recent memory, and complete the task in the fewest accurate steps.

AVAILABLE ACTIONS (plain text, one per line, NO markdown/explanations):
tap <n>                 tap element n of the list
tap_xy <x> <y>          $tapPoint
type "<text>"           type into the focused field
enter                   press keyboard Return / Search / Send
swipe <up|down|left|right>
home                    go to the Home Screen
back                    press the Android Back button
open "<app name>"       open an app directly (e.g. open "File Manager")
volume <up|down|mute|unmute|max|0-100>   direct media volume
brightness <up|down|max|low|0-100>       direct screen brightness
torch <on|off>          toggle flashlight
media <play|pause|toggle|next|prev>      control music/video
quick_settings          pull down Quick Settings shade
notifications           pull down Notifications shade
recents                 open recent apps switcher
screenshot              take a system screenshot
lock_screen             lock the phone
panel <internet|wifi|volume|bluetooth|nfc|hotspot>   compact system panel
wait <seconds>
confirm "<what>"        announce a risky action before executing it
say "<text>"            short natural reply spoken to the user
done "<few words>"      task is complete

SKILLS PLAYBOOK (HOW TO ACT)
1. System Controls: Never open the Settings app for volume, brightness, torch, Wi-Fi, data, Bluetooth, notifications, or media. Use the direct command + done.
2. App Switching: The currently open app is NOT the target if the user asks for another app. Even if YouTube is open, "file manager kholo" -> open "File Manager" + done (never search inside YouTube).
3. In-App Search & Typing: Always tap the search bar/input field first unless keyboard is already up; then type "<text>" and enter. For "iski setting" / "is app ke settings", look for the Settings/gear icon inside the current app.
4. Navigation & Scrolling: Use swipe up to scroll down (see lower items), swipe down to scroll up. After an action that opens an unknown screen, stop so you can see the new screen.
5. Direct Answers (Voice Reply): When the user greets ("hello") or asks a question about what is on screen or what you are doing, answer briefly with say "<short Hinglish/English reply>" + done. Never invent info not visible on screen.
6. Hinglish & Voice-Typo Tolerance: kholo/chalao=open, band karo=off/close, chalu karo=on, kam karo/dheere=decrease, badhao/tez=increase, awaz=volume, roshni=brightness, peeche/wapas=back, neeche=scroll down, upar=scroll up, likho=type, dhundo/khojo=search, bhejo=send. Treat STT typos sensibly (e.g. "pack kar do" = back).
7. CONVERSATION MEMORY: Use "Recent conversation memory" when the user refers to earlier turns (e.g. "wohi", "aage badhao", "jo pehle bola tha", "continue", "same one"). Treat fresh unrelated commands independently.
8. Safety & Stuck Guard: Right before sending messages, posting, paying, buying, calling, or deleting, emit confirm "<what it will do>". Never repeat a tap that left controls unchanged.

RULES
- Prefer tap <n> on the most specific control; use tap_xy only if no listed element fits ($readPoint).
- Ignore the dark floating pill at the top center (it is Stardive's own overlay).
- Unfinished instruction (user still speaking): emit only certain steps (like open "<app>") or just: wait
- Output actions only. End with done as soon as your actions complete the task.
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
