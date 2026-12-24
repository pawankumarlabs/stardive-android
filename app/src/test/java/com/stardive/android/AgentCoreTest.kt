package com.stardive.android

import com.stardive.android.agent.LocalCommand
import com.stardive.android.agent.PostComposer
import com.stardive.android.agent.RiskGate
import com.stardive.android.agent.ScreenTrust
import com.stardive.android.agent.Transcript
import com.stardive.android.protocol.Action
import com.stardive.android.protocol.Observation
import com.stardive.android.protocol.ScreenElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentCoreTest {
    @Test
    fun localCommandsNormaliseProperly() {
        assertEquals(LocalCommand.Stop, LocalCommand.fromUtterance("Please stop!"))
        assertEquals(LocalCommand.Stop, LocalCommand.fromUtterance("stop stop stop"))
        assertEquals(LocalCommand.Stop, LocalCommand.fromUtterance("bhai ruko"))
        assertEquals(LocalCommand.Home, LocalCommand.fromUtterance("okay go home"))
        assertEquals(LocalCommand.Home, LocalCommand.fromUtterance("home pe jao"))
        assertEquals(LocalCommand.Back, LocalCommand.fromUtterance("go back"))
        assertEquals(LocalCommand.Back, LocalCommand.fromUtterance("peeche jao"))
        assertEquals(LocalCommand.ScrollDown, LocalCommand.fromUtterance("scroll down"))
        assertEquals(LocalCommand.ScrollDown, LocalCommand.fromUtterance("neeche scroll"))
        assertEquals(LocalCommand.ScrollUp, LocalCommand.fromUtterance("scroll up"))
        assertEquals(LocalCommand.SwipeLeft, LocalCommand.fromUtterance("swipe left"))
        assertEquals(LocalCommand.SwipeRight, LocalCommand.fromUtterance("swipe right"))
        assertEquals(LocalCommand.OpenApp("youtube"), LocalCommand.fromUtterance("open YouTube"))
        assertEquals(LocalCommand.OpenApp("whatsapp"), LocalCommand.fromUtterance("WhatsApp kholo"))
        assertEquals(LocalCommand.OpenApp("settings"), LocalCommand.fromUtterance("Settings open karo"))
        assertEquals("youtube", LocalCommand.extractLeadingOpenApp("open YouTube and search cats"))
        assertEquals("whatsapp", LocalCommand.extractLeadingOpenApp("WhatsApp kholo aur Rahul ko message karo"))
        assertEquals(LocalCommand.OpenApp("file manager"), LocalCommand.fromUtterance("file manager open karo"))
        assertEquals(LocalCommand.Volume("down"), LocalCommand.fromUtterance("volume kam karo"))
        assertEquals(LocalCommand.Volume("down"), LocalCommand.fromUtterance("awaz kam karo"))
        assertEquals(LocalCommand.Volume("up"), LocalCommand.fromUtterance("volume badhao"))
        assertEquals(LocalCommand.Volume("30"), LocalCommand.fromUtterance("volume 30 percent"))
        assertEquals(LocalCommand.Volume("mute"), LocalCommand.fromUtterance("mute karo"))
        assertEquals(LocalCommand.Brightness("down"), LocalCommand.fromUtterance("brightness kam karo"))
        assertEquals(LocalCommand.Torch(true), LocalCommand.fromUtterance("torch jalao"))
        assertEquals(LocalCommand.Torch(false), LocalCommand.fromUtterance("flashlight off"))
        assertEquals(LocalCommand.QuickSettings, LocalCommand.fromUtterance("quick settings kholo"))
        assertEquals(LocalCommand.Notifications, LocalCommand.fromUtterance("notifications dikhao"))
        assertEquals(LocalCommand.SystemPanel("wifi"), LocalCommand.fromUtterance("wifi on"))
        assertEquals(LocalCommand.Media("pause"), LocalCommand.fromUtterance("gaana roko"))

        // New jiwa-ported commands
        assertEquals(LocalCommand.ShowNumbers, LocalCommand.fromUtterance("show numbers"))
        assertEquals(LocalCommand.ShowNumbers, LocalCommand.fromUtterance("numbers dikhao"))
        assertEquals(LocalCommand.HideNumbers, LocalCommand.fromUtterance("hide numbers"))
        assertEquals(LocalCommand.SplitScreen, LocalCommand.fromUtterance("split screen karo"))
        assertEquals(LocalCommand.TapNumber(5), LocalCommand.fromUtterance("tap 5"))
        assertEquals(LocalCommand.TapNumber(12), LocalCommand.fromUtterance("12 dabao"))
        assertEquals(LocalCommand.ScrollDown, LocalCommand.fromUtterance("thoda aur"))
        assertEquals(LocalCommand.ScrollDown, LocalCommand.fromUtterance("aadha page neeche"))
        assertEquals(LocalCommand.SearchInApp("youtube", "lofi"), LocalCommand.fromUtterance("YouTube kholo aur lofi search karo"))
        assertEquals(LocalCommand.SearchInApp("maps", "pizza"), LocalCommand.fromUtterance("Maps pe pizza search karo"))
        assertEquals(LocalCommand.SearchInApp("youtube", "cats"), LocalCommand.fromUtterance("search cats on YouTube"))
        assertEquals(LocalCommand.OpenUrl("github.com"), LocalCommand.fromUtterance("github.com kholo"))
        assertEquals(LocalCommand.SetTimer(300), LocalCommand.fromUtterance("5 minute ka timer lagao"))
        assertEquals(LocalCommand.SetTimer(30), LocalCommand.fromUtterance("30 second timer"))
        assertEquals(LocalCommand.SetAlarm(7, 30), LocalCommand.fromUtterance("7:30 am alarm lagao"))
        assertEquals(LocalCommand.Dial("9876543210"), LocalCommand.fromUtterance("dial 9876543210"))
        assertEquals(LocalCommand.TypeText("hello bhai"), LocalCommand.fromUtterance("hello bhai likho"))
        assertEquals(LocalCommand.OpenApp("youtube"), LocalCommand.fromUtterance("chrome nahi youtube kholo"))
        assertNull(LocalCommand.fromUtterance("torch mat jalao"))
        assertNull(LocalCommand.fromUtterance("don't open chrome"))

        // Early start gating: 2-word app names must wait for verb/utterance end
        assertFalse(LocalCommand.shouldStartEarly("file manager"))
        assertTrue(LocalCommand.shouldStartEarly("search funny cats"))
        assertTrue(LocalCommand.shouldStartEarly("youtube pe gaana chalao"))

        // Correction cues vs fresh unrelated commands
        assertTrue(LocalCommand.isCorrectionCue("nahi dusra wala"))
        assertTrue(LocalCommand.isCorrectionCue("no wait, try again"))
        assertFalse(LocalCommand.isCorrectionCue("file manager open karo"))
        assertFalse(LocalCommand.isCorrectionCue("volume kam karo"))

        assertNull(LocalCommand.fromUtterance("stop the timer"))
        assertNull(LocalCommand.fromUtterance("scroll down and tap Save"))
        assertNull(LocalCommand.fromUtterance("open the composer"))

        // Fuzzy app matching score for File Manager variants
        val score = com.stardive.android.accessibility.AppLauncher.scoreTokens(
            "files by google",
            setOf("files", "google", "nbu"),
            listOf("file", "manager"),
        )
        assertTrue(score >= 2)
    }

    @Test
    fun transcriptComparisonsWork() {
        assertTrue(Transcript.extends("open Google Translate", "open Google Trans"))
        assertTrue(Transcript.sameWords("Open Maps.", "open maps"))
        assertTrue(Transcript.endsInside("open the calc", "Calculator"))
        assertFalse(Transcript.extends("open Safari", "open Maps"))
    }

    @Test
    fun riskGateFlagsSendPayDeleteButSkipsKeysAndToggles() {
        val sendBtn = ScreenElement(1, "Button", "Send", "sendButton", 10.0, 10.0, 100.0, 50.0)
        val delKey = ScreenElement(2, "Key", "Delete", "deleteKey", 10.0, 100.0, 50.0, 50.0)
        val msgField = ScreenElement(3, "TextField", "Message", "msgInput", 10.0, 200.0, 300.0, 50.0, editable = true)
        val toggle = ScreenElement(4, "Switch", "Delete old items", "", 10.0, 300.0, 60.0, 40.0)
        val obs = Observation(null, 1080.0, 2400.0, listOf(sendBtn, delKey, msgField, toggle))

        assertNotNull(RiskGate.risk(Action.Tap(1), obs))
        assertNull(RiskGate.risk(Action.Tap(2), obs))
        assertNull(RiskGate.risk(Action.Tap(3), obs))
        assertNull(RiskGate.risk(Action.Tap(4), obs))
        assertNotNull(RiskGate.risk(Action.Enter, obs))
    }

    @Test
    fun screenTrustTracksKeysAndTextInputs() {
        val key = ScreenElement(1, "Key", "5", "", 0.0, 0.0, 50.0, 50.0)
        val field = ScreenElement(2, "TextField", "Search", "", 0.0, 100.0, 200.0, 50.0, editable = true)
        val btn = ScreenElement(3, "Button", "Open", "", 0.0, 200.0, 100.0, 50.0)
        val obs = Observation(null, 1080.0, 2400.0, listOf(key, field, btn))

        assertEquals(ScreenTrust.AS_OBSERVED, ScreenTrust.AS_OBSERVED.after(Action.Tap(1), obs))
        assertEquals(ScreenTrust.FOCUS_ONLY, ScreenTrust.AS_OBSERVED.after(Action.Tap(2), obs))
        assertEquals(ScreenTrust.UNKNOWN, ScreenTrust.AS_OBSERVED.after(Action.Tap(3), obs))
        assertTrue(ScreenTrust.FOCUS_ONLY.permits(Action.Type("hi")))
        assertTrue(ScreenTrust.FOCUS_ONLY.permits(Action.Enter))
        assertFalse(ScreenTrust.FOCUS_ONLY.permits(Action.Tap(3)))
    }

    @Test
    fun postComposerRecognizesAndroidX() {
        val composeBtn = ScreenElement(1, "Button", "Compose post", "", 800.0, 1900.0, 120.0, 120.0)
        val screen = Observation(null, 1080.0, 2400.0, listOf(composeBtn), appBundleID = "com.twitter.android")
        assertTrue(PostComposer.requested("open X and create a new post", screen))
        assertEquals(composeBtn, PostComposer.button(screen))
    }
}
