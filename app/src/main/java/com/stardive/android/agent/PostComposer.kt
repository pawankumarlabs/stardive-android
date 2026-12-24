package com.stardive.android.agent

import com.stardive.android.protocol.Observation
import com.stardive.android.protocol.ScreenElement

/**
 * Fast-path for "Open X and create a new post" / "Open the composer" — stops in the draft editor, never posts.
 */
object PostComposer {
    private val requestRegex = Regex(
        """^(?:(?:can|could|would) you )?(?:(?:open |launch |go to |in |on )?(?:x|twitter) (?:and |then |and then )?)?(?:(?:tap|click|press)(?: on)? )?(?:the )?(?:(?:create|compose|make|start|write) (?:a |the )?(?:new )?(?:post|tweet)|(?:open (?:a |the )?)?new (?:post|tweet)|open (?:the )?(?:post )?composer)(?: button)?(?: (?:on|in) (?:x|twitter))?$"""
    )

    fun isX(screen: Observation): Boolean {
        val pkg = screen.appBundleID.lowercase()
        return pkg == "com.twitter.android" || pkg == "com.atebits.tweetie2"
    }

    fun requested(speech: String, on: Observation): Boolean {
        val words = LocalCommand.normalised(speech)
        val mentionsX = words.split(' ').any { it == "x" || it == "twitter" }
        if (!isX(on) && !mentionsX) return false
        return requestRegex.matches(words)
    }

    fun editorVisible(screen: Observation): Boolean =
        isX(screen) &&
            screen.elements.any { it.isTextInput } &&
            screen.elements.any { it.kind == "Button" && it.label.equals("post", ignoreCase = true) } &&
            (screen.keyboardVisible || screen.elements.any { it.kind == "Button" && it.label.equals("cancel", ignoreCase = true) })

    fun button(on: Observation): ScreenElement? {
        if (!isX(on) || on.keyboardVisible || editorVisible(on)) return null
        val buttons = on.elements.filter { it.editorKind == "post" }
        if (buttons.size != 1) return null
        val btn = buttons.first()
        val hits = on.elementsAt(btn.centerX, btn.centerY)
        if (!hits.all { it.index == btn.index || it.kind in setOf("Cell", "Image", "StaticText") }) {
            return null
        }
        return btn
    }
}
