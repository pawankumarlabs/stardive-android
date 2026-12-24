package com.stardive.android.agent

import com.stardive.android.protocol.Action
import com.stardive.android.protocol.Observation
import com.stardive.android.protocol.ScreenElement

val ScreenElement.isKey: Boolean
    get() = kind == "Key"

val ScreenElement.isTextInput: Boolean
    get() = editable || kind in setOf("TextField", "SecureTextField", "SearchField", "TextView", "EditText")

val ScreenElement.isToggle: Boolean
    get() = kind in setOf("Switch", "Toggle", "CheckBox")

fun ScreenElement.contains(pointX: Double, pointY: Double): Boolean =
    pointX >= x && pointX <= x + width && pointY >= y && pointY <= y + height

fun Observation.elementsAt(x: Double, y: Double): List<ScreenElement> =
    elements
        .filter { it.contains(x, y) }
        .sortedBy { it.width * it.height }

fun Observation.elementAt(x: Double, y: Double): ScreenElement? =
    elementsAt(x, y).firstOrNull()

fun Observation.targetOf(action: Action): ScreenElement? = when (action) {
    is Action.Tap -> element(action.element)
    is Action.TapPoint -> elementAt(action.x, action.y)
    else -> null
}

fun Observation.pointOf(action: Action): Pair<Double, Double>? = when (action) {
    is Action.Tap -> element(action.element)?.let { Pair(it.centerX, it.centerY) }
    is Action.TapPoint -> Pair(action.x, action.y)
    else -> null
}

fun Observation.isOnKeypad(x: Double, y: Double): Boolean {
    val keys = elements.filter { it.isKey }
    val first = keys.firstOrNull() ?: return false
    var left = first.x
    var top = first.y
    var right = first.x + first.width
    var bottom = first.y + first.height
    for (i in 1 until keys.size) {
        val k = keys[i]
        if (k.x < left) left = k.x
        if (k.y < top) top = k.y
        if (k.x + k.width > right) right = k.x + k.width
        if (k.y + k.height > bottom) bottom = k.y + k.height
    }
    if (x < left || x > right || y < top || y > bottom) return false
    val hit = elementAt(x, y) ?: return true
    if (hit.isKey) return true
    val hitInsideKeypad = hit.x >= left && hit.y >= top && hit.x + hit.width <= right && hit.y + hit.height <= bottom
    return !hitInsideKeypad
}

fun Observation.problemWith(action: Action): String? = when (action) {
    is Action.Tap -> if (element(action.element) == null) "there is no element ${action.element} on the screen" else null
    is Action.TapPoint -> if (action.x < 0 || action.y < 0 || action.x > width || action.y > height) "the point is off the screen" else null
    else -> null
}
