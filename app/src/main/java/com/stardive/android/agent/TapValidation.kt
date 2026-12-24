package com.stardive.android.agent

import com.stardive.android.protocol.Action
import com.stardive.android.protocol.Observation
import com.stardive.android.protocol.ScreenElement
import kotlin.math.abs

class MissedPoint(
    val x: Double,
    val y: Double,
    previous: MissedPoint?,
) {
    private val repeated: Boolean = previous?.near(x, y) == true

    private fun near(px: Double, py: Double): Boolean = abs(px - x) <= 22.0 && abs(py - y) <= 22.0

    fun repeats(action: Action): Boolean =
        repeated && action is Action.TapPoint && near(action.x, action.y)
}

fun ScreenElement.sameControl(other: ScreenElement): Boolean =
    kind == other.kind && label == other.label && identifier == other.identifier &&
        x == other.x && y == other.y && width == other.width && height == other.height

val ScreenElement.editorKind: String?
    get() {
        if (kind != "Button") return null
        val w = RiskGate.words(label.ifEmpty { identifier })
        if (w.size != 2 || w[0] !in setOf("compose", "create", "new")) return null
        return if (w[1] in setOf("post", "message", "email", "note", "draft")) w[1] else null
    }

fun Observation.sameControls(other: Observation): Boolean =
    appBundleID == other.appBundleID && width == other.width && height == other.height &&
        keyboardVisible == other.keyboardVisible && elements == other.elements

fun Observation.conflictingTap(action: Action, instruction: String): String? {
    val button = targetOf(action) ?: return null
    if (button.kind != "Button" || button.label.lowercase() !in setOf("add", "+", "plus", "post", "send")) {
        return null
    }
    val w = RiskGate.words(instruction).filter { it !in setOf("a", "an", "the") }.toMutableList()
    if (w.size >= 4 && w[w.size - 2] in setOf("on", "in")) {
        w.removeAt(w.lastIndex)
        w.removeAt(w.lastIndex)
    }
    val noun = w.removeLastOrNull() ?: return null
    val verb = w.lastOrNull() ?: return null
    if (verb !in setOf("new", "compose", "create")) return null
    val matches = elements.filter { it.editorKind == noun }
    if (matches.size != 1) return null
    val match = matches.first()
    val name = match.label.ifEmpty { match.identifier }
    return "not tapped: for a new $noun choose the specific $name button, not ${button.label}"
}

fun Observation.repeatsEditorTap(action: Action, missed: ScreenElement?): Boolean {
    if (missed == null) return false
    val (px, py) = pointOf(action) ?: return false
    return missed.contains(px, py) && elements.any { it.sameControl(missed) }
}

fun Observation.stillShows(action: Action, from: Observation): Boolean {
    if (width != from.width || height != from.height || appBundleID != from.appBundleID ||
        keyboardVisible != from.keyboardVisible
    ) return false
    val (px, py) = from.pointOf(action) ?: return false
    val previous = from.elementsAt(px, py)
    val current = elementsAt(px, py)
    if (previous.isEmpty()) return elements.isNotEmpty() && from.elements == elements
    if (previous.size != current.size) return false
    return previous.indices.all { previous[it].sameControl(current[it]) }
}

fun Observation.openedEditor(since: Observation): Boolean {
    if (appBundleID != since.appBundleID) return false
    return elements.any { field ->
        if (!field.isTextInput) return@any false
        (keyboardVisible && !since.keyboardVisible) ||
            since.elements.none { it.kind == field.kind && it.identifier == field.identifier && it.label == field.label }
    }
}
