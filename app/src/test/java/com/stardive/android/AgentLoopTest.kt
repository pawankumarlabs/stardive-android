package com.stardive.android

import com.stardive.android.agent.AgentClock
import com.stardive.android.agent.AgentLoop
import com.stardive.android.agent.AgentLoopConfig
import com.stardive.android.protocol.Action
import com.stardive.android.protocol.ActionModel
import com.stardive.android.protocol.AgentPhase
import com.stardive.android.protocol.ModelEvent
import com.stardive.android.protocol.ModelRequest
import com.stardive.android.protocol.ModelTiming
import com.stardive.android.protocol.Observation
import com.stardive.android.protocol.PhoneControl
import com.stardive.android.protocol.ScreenElement
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AgentLoopTest {
    private class FakePhone : PhoneControl {
        val performed = mutableListOf<Action>()
        var screen = Observation(
            jpeg = null,
            width = 1080.0,
            height = 2400.0,
            elements = listOf(
                ScreenElement(1, "Key", "5", "", 100.0, 1000.0, 100.0, 100.0),
                ScreenElement(2, "Key", "×", "", 220.0, 1000.0, 100.0, 100.0),
                ScreenElement(3, "Button", "Send", "sendBtn", 800.0, 2000.0, 150.0, 80.0),
            ),
            appBundleID = "com.test.app",
        )

        override suspend fun observe(includeImage: Boolean): Observation = screen

        override suspend fun perform(action: Action, decidedFrom: Observation) {
            performed.add(action)
        }

        override suspend fun perform(taps: List<Action>, decidedFrom: Observation) {
            performed.addAll(taps)
        }
    }

    private class FakeClock : AgentClock {
        private var now = 1000L
        override fun nowMs(): Long = now
        override suspend fun sleepMs(millis: Long) {
            now += millis
        }
    }

    private class ScriptedModel(private val events: List<Action>) : ActionModel {
        override val name = "scripted"
        override fun actions(forRequest: ModelRequest): Flow<ModelEvent> = flow {
            for (a in events) emit(ModelEvent.ActionEvent(a))
            emit(ModelEvent.Finished(ModelTiming(10.0, 20.0, 30.0)))
        }
    }

    @Test
    fun runsGroupedKeypadTapsAndFinishes() = runTest(kotlinx.coroutines.test.UnconfinedTestDispatcher()) {
        val phone = FakePhone()
        val model = ScriptedModel(listOf(Action.Tap(1), Action.Tap(2), Action.Tap(1), Action.Done("Calculated")))
        val loop = AgentLoop(
            phone = phone,
            model = model,
            config = AgentLoopConfig(startsWhileSpeaking = false, outcomePauseMs = 10L, tapGatherPauseMs = 0L),
            clock = FakeClock(),
            parentScope = backgroundScope,
        )
        loop.handleUtterance("calculate 5 times 5")
        assertEquals("status=${loop.statuses.value}", listOf(Action.Tap(1), Action.Tap(2), Action.Tap(1)), phone.performed)
        loop.close()
    }

    @Test
    fun localStopAndHomeBypassModel() = runTest(kotlinx.coroutines.test.UnconfinedTestDispatcher()) {
        val phone = FakePhone()
        var modelCalled = false
        val model = object : ActionModel {
            override val name = "never"
            override fun actions(forRequest: ModelRequest): Flow<ModelEvent> = flow {
                modelCalled = true
            }
        }
        val loop = AgentLoop(
            phone = phone,
            model = model,
            config = AgentLoopConfig(outcomePauseMs = 50L),
            clock = FakeClock(),
            parentScope = backgroundScope,
        )
        loop.handleUtterance("go home")
        assertEquals("status=${loop.statuses.value}", listOf(Action.Home), phone.performed)
        assertTrue(!modelCalled)
        assertEquals(AgentPhase.LISTENING, loop.statuses.value.phase)
        loop.close()
    }

    @Test
    fun instantOpenBypassesModelCompletely() = runTest(kotlinx.coroutines.test.UnconfinedTestDispatcher()) {
        val phone = FakePhone()
        var modelCalled = false
        val model = object : ActionModel {
            override val name = "never"
            override fun actions(forRequest: ModelRequest): Flow<ModelEvent> = flow {
                modelCalled = true
            }
        }
        val loop = AgentLoop(
            phone = phone,
            model = model,
            config = AgentLoopConfig(outcomePauseMs = 10L),
            clock = FakeClock(),
            parentScope = backgroundScope,
        )
        loop.handleUtterance("YouTube kholo")
        assertEquals(listOf(Action.Open("youtube")), phone.performed)
        assertTrue(!modelCalled)
        loop.close()
    }

    @Test
    fun compoundOpenLaunchesAppBeforeFirstModelCall() = runTest(kotlinx.coroutines.test.UnconfinedTestDispatcher()) {
        val phone = FakePhone()
        var capturedHistorySize = -1
        val model = object : ActionModel {
            override val name = "spy"
            override fun actions(forRequest: ModelRequest): Flow<ModelEvent> = flow {
                capturedHistorySize = forRequest.history.size
                emit(ModelEvent.ActionEvent(Action.Done("Messaged")))
                emit(ModelEvent.Finished(ModelTiming(5.0, 10.0, 15.0)))
            }
        }
        val loop = AgentLoop(
            phone = phone,
            model = model,
            config = AgentLoopConfig(startsWhileSpeaking = false, outcomePauseMs = 10L),
            clock = FakeClock(),
            parentScope = backgroundScope,
        )
        // Compound search collapses to direct SearchInApp (0 LLM calls!)
        loop.handleUtterance("open YouTube and search music")
        assertEquals(listOf(Action.SearchInApp("youtube", "music")), phone.performed)
        assertEquals(-1, capturedHistorySize)

        // Compound non-search opens WhatsApp first, then calls LLM inside it
        loop.handleUtterance("open WhatsApp and message Rahul")
        assertEquals(listOf(Action.SearchInApp("youtube", "music"), Action.Open("whatsapp")), phone.performed)
        assertEquals(1, capturedHistorySize)
        loop.close()
    }

    @Test
    fun finishedTaskDoesNotBleedIntoNextFreshCommand() = runTest(kotlinx.coroutines.test.UnconfinedTestDispatcher()) {
        val phone = FakePhone()
        val seenInstructions = mutableListOf<String>()
        val model = object : ActionModel {
            override val name = "spy"
            override fun actions(forRequest: ModelRequest): Flow<ModelEvent> = flow {
                seenInstructions.add(forRequest.instruction)
                emit(ModelEvent.ActionEvent(Action.Done("ok")))
                emit(ModelEvent.Finished(ModelTiming(5.0, 10.0, 15.0)))
            }
        }
        val loop = AgentLoop(
            phone = phone,
            model = model,
            config = AgentLoopConfig(startsWhileSpeaking = true, correctionWindowMs = 5000L, outcomePauseMs = 10L),
            clock = FakeClock(),
            parentScope = backgroundScope,
        )
        // 1. Finish a YouTube task
        loop.handleUtterance("play trending video on youtube")
        // 2. Partial "file manager" must NOT prematurely start a confused task inside YouTube
        loop.handlePartial("file manager")
        assertEquals(1, seenInstructions.size)
        // 3. Complete command opens File Manager directly without touching LLM
        loop.handleUtterance("file manager open karo")
        assertEquals(listOf(Action.Open("file manager")), phone.performed)
        // 4. Volume command executes natively without LLM
        loop.handleUtterance("volume kam karo")
        assertEquals(listOf(Action.Open("file manager"), Action.Volume("down")), phone.performed)
        assertEquals(1, seenInstructions.size)
        loop.close()
    }
}
