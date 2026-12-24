package com.stardive.android

import com.stardive.android.actionmodels.ActionLine
import com.stardive.android.actionmodels.ActionLineParser
import com.stardive.android.protocol.Action
import com.stardive.android.protocol.SwipeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActionLineTest {
    @Test
    fun parsesBasicAndDecoratedActions() {
        assertEquals(Action.Tap(12), ActionLine.parse("tap 12"))
        assertEquals(Action.Tap(7), ActionLine.parse("1. **tap #7** (the seven key)"))
        assertEquals(Action.TapPoint(376.0, 870.0), ActionLine.parse("tap_xy(376, 870)"))
        assertEquals(Action.TapPoint(120.5, 440.0), ActionLine.parse("tap 120.5 440"))
        assertEquals(Action.Type("hello \"world\""), ActionLine.parse("""type "hello \"world\"""""))
        assertEquals(Action.Enter, ActionLine.parse("enter"))
        assertEquals(Action.Home, ActionLine.parse("home"))
        assertEquals(Action.Back, ActionLine.parse("back"))
        assertEquals(Action.Swipe(SwipeDirection.UP), ActionLine.parse("swipe up"))
        assertEquals(Action.Open("Google Maps"), ActionLine.parse("""open "Google Maps""""))
        assertEquals(Action.Wait(1.0), ActionLine.parse("wait"))
        assertEquals(Action.Wait(2.5), ActionLine.parse("wait 2.5s"))
        assertEquals(Action.Confirm("Send message"), ActionLine.parse("""confirm "Send message""""))
        assertEquals(Action.Say("It is 25"), ActionLine.parse("""say "It is 25""""))
        assertEquals(Action.Done("Finished"), ActionLine.parse("""done "Finished""""))
        assertNull(ActionLine.parse("Type the number into the field"))
        assertNull(ActionLine.parse("tap 12 would be the 7 key"))
    }

    @Test
    fun formatRoundTrips() {
        val actions = listOf(
            Action.Tap(3),
            Action.TapPoint(100.0, 200.0),
            Action.Type("hi\nthere"),
            Action.Enter,
            Action.Back,
            Action.Home,
            Action.Swipe(SwipeDirection.DOWN),
            Action.Open("Maps"),
            Action.Volume("down"),
            Action.Brightness("50"),
            Action.Torch(true),
            Action.Media("pause"),
            Action.QuickSettings,
            Action.Notifications,
            Action.Recents,
            Action.Screenshot,
            Action.LockScreen,
            Action.SystemPanel("wifi"),
            Action.Wait(2.0),
            Action.Confirm("Pay \$10"),
            Action.Say("Done!"),
            Action.Done("All set"),
        )
        for (a in actions) {
            assertEquals(a, ActionLine.parse(ActionLine.format(a)))
        }
    }

    @Test
    fun streamingParserSplitsRunTogetherAndCommaActions() {
        val parser = ActionLineParser()
        val a1 = parser.feed("tap 38tap_xy 376 905\n")
        assertEquals(listOf(Action.Tap(38), Action.TapPoint(376.0, 905.0)), a1)

        val a2 = parser.feed("tap 12, tap 14; ")
        assertEquals(emptyList<Action>(), a2)
        val a3 = parser.feed("enter\n")
        assertEquals(listOf(Action.Tap(12), Action.Tap(14), Action.Enter), a3)

        val a4 = parser.feed("""type "hello, tap 99" """)
        assertEquals(emptyList<Action>(), a4)
        assertEquals(listOf(Action.Type("hello, tap 99")), parser.finish())
    }
}
