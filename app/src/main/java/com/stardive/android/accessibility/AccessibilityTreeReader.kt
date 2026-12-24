package com.stardive.android.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.stardive.android.protocol.ScreenElement

/**
 * Converts Android's [AccessibilityNodeInfo] tree into a numbered [ScreenElement] list
 * mirroring Stardive's compact element representation for vision+tree models.
 */
object AccessibilityTreeReader {
    private const val MAX_ELEMENTS = 100

    fun read(
        root: AccessibilityNodeInfo?,
        screenWidth: Int,
        screenHeight: Int,
        ownPackage: String,
    ): List<ScreenElement> {
        if (root == null) return emptyList()
        val results = mutableListOf<ScreenElement>()
        val seen = HashSet<String>()
        val rect = Rect()

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || results.size >= MAX_ELEMENTS || depth > 18) return
            if (!node.isVisibleToUser) return
            if (node.packageName?.toString() == ownPackage) return

            node.getBoundsInScreen(rect)
            val validBounds = rect.width() > 4 && rect.height() > 4 &&
                rect.right > 0 && rect.bottom > 0 &&
                rect.left < screenWidth && rect.top < screenHeight

            if (validBounds) {
                val cls = node.className?.toString().orEmpty()
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val viewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
                val label = when {
                    desc.isNotEmpty() -> desc
                    text.isNotEmpty() -> text
                    else -> ""
                }
                val kind = mapKind(cls, node)
                val interactive = node.isClickable || node.isEditable || node.isCheckable ||
                    node.isScrollable || node.isLongClickable || kind == "Key"
                val meaningful = interactive || label.isNotEmpty()

                if (meaningful && shouldEmit(kind, label, interactive, rect, screenWidth, screenHeight)) {
                    val key = "$kind|$label|$viewId|${rect.left},${rect.top},${rect.right},${rect.bottom}"
                    if (seen.add(key)) {
                        val clippedLeft = rect.left.coerceIn(0, screenWidth).toDouble()
                        val clippedTop = rect.top.coerceIn(0, screenHeight).toDouble()
                        val clippedRight = rect.right.coerceIn(0, screenWidth).toDouble()
                        val clippedBottom = rect.bottom.coerceIn(0, screenHeight).toDouble()
                        val w = clippedRight - clippedLeft
                        val h = clippedBottom - clippedTop
                        if (w > 2 && h > 2) {
                            results.add(
                                ScreenElement(
                                    index = results.size + 1,
                                    kind = kind,
                                    label = label.take(120),
                                    identifier = viewId.take(64),
                                    x = clippedLeft,
                                    y = clippedTop,
                                    width = w,
                                    height = h,
                                    clickable = node.isClickable,
                                    editable = node.isEditable,
                                    scrollable = node.isScrollable,
                                    password = node.isPassword,
                                )
                            )
                        }
                    }
                }
            }

            val count = node.childCount
            for (i in 0 until count) {
                if (results.size >= MAX_ELEMENTS) break
                val child = runCatching { node.getChild(i) }.getOrNull()
                visit(child, depth + 1)
            }
        }

        visit(root, 0)
        return results
    }

    private fun shouldEmit(
        kind: String,
        label: String,
        interactive: Boolean,
        rect: Rect,
        screenWidth: Int,
        screenHeight: Int,
    ): Boolean {
        val coversWholeScreen = rect.width() >= screenWidth * 0.96 && rect.height() >= screenHeight * 0.90
        if (coversWholeScreen && label.isEmpty() && kind in setOf("View", "Cell", "ScrollView")) {
            return false
        }
        if (label.isEmpty() && kind in setOf("View", "ScrollView", "Image") && !interactive) {
            return false
        }
        return interactive || label.isNotEmpty()
    }

    private fun mapKind(className: String, node: AccessibilityNodeInfo): String {
        val simple = className.substringAfterLast('.').lowercase()
        val pkg = node.packageName?.toString().orEmpty().lowercase()
        val isIme = pkg.contains("inputmethod") || pkg.contains("keyboard") || pkg.contains("gboard") || pkg.contains("swiftkey")
        if (isIme && node.isClickable && simple !in setOf("edittext", "autocompletetextview")) {
            return "Key"
        }
        return when {
            node.isPassword -> "SecureTextField"
            node.isEditable || simple.contains("edittext") || simple.contains("textfield") -> "TextField"
            simple.contains("switch") || simple.contains("toggle") -> "Switch"
            simple.contains("checkbox") -> "CheckBox"
            simple.contains("radiobutton") -> "Button"
            simple.contains("button") || simple.contains("fab") || simple.contains("imagebutton") -> "Button"
            simple.contains("imageview") -> if (node.isClickable) "Button" else "Image"
            simple.contains("textview") -> if (node.isClickable) "Button" else "StaticText"
            simple.contains("webview") -> "WebView"
            simple.contains("recyclerview") || simple.contains("listview") || simple.contains("scrollview") -> "ScrollView"
            node.isClickable -> "Button"
            else -> "View"
        }
    }
}
