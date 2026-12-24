package com.stardive.android.agent

import com.stardive.android.protocol.Action
import com.stardive.android.protocol.ActionModel
import com.stardive.android.protocol.AgentStatus
import com.stardive.android.protocol.CompletedStep
import com.stardive.android.protocol.ModelEvent
import com.stardive.android.protocol.ModelRequest
import com.stardive.android.protocol.Observation
import com.stardive.android.protocol.PhoneControl
import com.stardive.android.protocol.ScreenElement
import com.stardive.android.protocol.SwipeDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.ArrayDeque

/**
 * Turns utterances into actions on the phone.
 * Faithfully ports Stardive's iOS AgentLoop:
 * - Early start from 2+ word partial transcripts
 * - Streaming action execution & grouped taps
 * - Interruption & correction window
 * - Local commands (stop, home, back, scroll down, scroll up)
 * - Deterministic RiskGate + cancellable countdown
 * - ScreenTrust & tap freshness & stuck tap protection
 */
class AgentLoop(
    private val phone: PhoneControl,
    private val model: ActionModel,
    private val config: AgentLoopConfig = AgentLoopConfig(),
    private val clock: AgentClock = SystemClock(),
    parentScope: CoroutineScope? = null,
    private val memoryProvider: () -> String = { "" },
    private val onTurnRecorded: (userSaid: String, summary: String, app: String) -> Unit = { _, _, _ -> },
    private val onLog: (tag: String, message: String) -> Unit = { _, _ -> },
    private val taskStateStore: TaskStateStore? = null,
) {
    private val scope: CoroutineScope = parentScope ?: CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private val ownsScope: Boolean = parentScope == null

    private val _statuses = MutableStateFlow(AgentStatuses.listening)
    val statuses: StateFlow<AgentStatus> = _statuses.asStateFlow()

    private val _taskState = MutableStateFlow<AgentTaskState?>(taskStateStore?.load())
    val taskState: StateFlow<AgentTaskState?> = _taskState.asStateFlow()

    private val _lastLatencyMs = MutableStateFlow<Long?>(null)
    val lastLatencyMs: StateFlow<Long?> = _lastLatencyMs.asStateFlow()

    private val _metrics = MutableSharedFlow<TaskMetrics>(extraBufferCapacity = 32)
    val metrics: SharedFlow<TaskMetrics> = _metrics.asSharedFlow()

    private val lock = Mutex()
    private val loopGuard = LoopGuard()
    private var lastStatus: AgentStatus = AgentStatuses.listening
    private var assignment: Assignment? = null
    private var assignmentCount = 0
    private var work: Job? = null
    private var unfinishedWork = 0
    private var isCountingDown = false
    private var activeTurnSerial: Int? = null
    private var activeTurnAssignmentId: Int? = null
    private var turnCount = 0
    private var speechCount = 0
    private val speechWaiters = mutableListOf<CompletableDeferred<Unit>>()
    private var glance: Glance? = null
    private var isGlancing = false
    private var unsettledSinceMs: Long? = null
    private var lastTouchDrewItsScreen = false

    private fun setTaskState(state: AgentTaskState?) {
        _taskState.value = state
        if (state == null) {
            taskStateStore?.clear()
        } else {
            taskStateStore?.save(state)
        }
    }

    private fun updateTaskState(transform: (AgentTaskState) -> AgentTaskState) {
        val current = _taskState.value ?: return
        setTaskState(transform(current).copy(updatedAtMs = clock.nowMs()))
    }

    suspend fun handleUtterance(utterance: String) {
        val heard = utterance.trim()
        if (heard.isEmpty()) return
        val local = LocalCommand.fromUtterance(heard)
        if (local != null) {
            runLocalCommand(local, heard)
            return
        }
        val now = clock.nowMs()
        val continued = lock.withLock {
            val current = assignment
            if (current != null && !current.isSpoken && activeTurnAssignmentId == current.id) {
                current.spoken = heard
                current.isSpoken = true
                current.spokenAtMs = now
                speechMovedLocked()
                true
            } else {
                false
            }
        }
        if (!continued) {
            begin(heard, isSpoken = true, nowMs = now)
        }
    }

    suspend fun handlePartial(partial: String) {
        val heard = partial.trim()
        if (heard.isEmpty()) return
        val now = clock.nowMs()
        var startEarly = false
        lock.withLock {
            if (isCountingDown) {
                isCountingDown = false
                work?.cancel()
                speechMovedLocked()
                assignment?.endedAtMs = now
                emitLocked(AgentStatuses.listening)
                return
            }
            val current = assignment
            if (config.startsWhileSpeaking && current != null && !current.isSpoken && activeTurnAssignmentId == current.id) {
                if (current.spoken == heard) return
                current.spoken = heard
                speechMovedLocked()
                return
            }
            if (LocalCommand.fromUtterance(heard) != null) return
            if (config.startsWhileSpeaking && LocalCommand.shouldStartEarly(heard)) {
                startEarly = true
                return@withLock
            }
            val hasFreshGlance = glance?.let { now - it.startedAtMs < config.glanceFreshnessMs } == true
            if (unfinishedWork == 0 && !isGlancing && !hasFreshGlance) {
                isGlancing = true
                val deferred = scope.async { takeGlance() }
                glance = Glance(startedAtMs = now, look = deferred)
            }
        }
        if (startEarly) {
            begin(heard, isSpoken = false, nowMs = now)
        }
    }

    suspend fun cancelPendingConfirmation() {
        val shouldCancel = lock.withLock { isCountingDown }
        if (shouldCancel) {
            val detail = lock.withLock { lastStatus.detail }
            dismiss(AgentStatuses.halted("Cancelled", detail))
        }
    }

    suspend fun stop() {
        dismiss(AgentStatuses.halted("Stopped", ""))
    }

    fun close() {
        work?.cancel()
        glance?.look?.cancel()
        if (ownsScope) scope.cancel()
    }

    private suspend fun begin(heard: String, isSpoken: Boolean, nowMs: Long) {
        val turn = lock.withLock {
            val current = assignment
            val isExplicitCorrection = LocalCommand.isCorrectionCue(heard)
            val shouldContinue = current != null &&
                current.acceptsCorrection(nowMs, config.correctionWindowMs) &&
                // Only merge onto a finished task if the user actually uttered a correction cue
                // ("no, not that", "nahi dusra", "try again"). Fresh commands always start clean!
                (isExplicitCorrection || (current.endedAtMs == null && LocalCommand.extractLeadingOpenApp(heard) == null))
            val assigned = if (shouldContinue && current != null) {
                if (current.isSpoken) current.earlier = current.instruction
                current.spoken = heard
                current.isSpoken = isSpoken
                current.spokenAtMs = if (isSpoken) nowMs else null
                current.endedAtMs = null
                current
            } else {
                assignmentCount++
                loopGuard.reset()
                val intent = IntentUnderstandingEngine.analyze(heard)
                val initialPlan = intent.suggestedSteps.map { PlanStep(it) }
                setTaskState(
                    AgentTaskState(
                        goal = intent.goal,
                        intentKind = intent.kind,
                        phase = if (initialPlan.isNotEmpty()) AgentLoopPhase.PLAN else AgentLoopPhase.OBSERVE,
                        planSteps = initialPlan,
                        updatedAtMs = nowMs,
                    )
                )
                onLog("AI", "Intent=${intent.kind.name} plan=${initialPlan.size} goal='${intent.goal.take(60)}'")
                Assignment(
                    id = assignmentCount,
                    spoken = heard,
                    isSpoken = isSpoken,
                    spokenAtMs = if (isSpoken) nowMs else null,
                ).also { assignment = it }
            }
            turnCount++
            activeTurnSerial = turnCount
            activeTurnAssignmentId = assigned.id
            emitLocked(AgentStatuses.thinking(about = heard))
            Turn(
                serial = turnCount,
                assignmentId = assigned.id,
                heard = heard,
                startedAtMs = nowMs,
                spokenAtMs = assigned.spokenAtMs,
                metrics = TaskMetrics(instruction = assigned.instruction, utteranceReceivedAtMs = nowMs),
            )
        }
        startWork { runTurn(turn) }
    }

    private suspend fun startWork(body: suspend () -> Unit) {
        val previous = lock.withLock {
            val prev = work
            prev?.cancel()
            speechMovedLocked()
            isCountingDown = false
            unfinishedWork++
            prev
        }
        val job = scope.launch {
            try {
                previous?.join()
                currentCoroutineContext().ensureActive()
                body()
            } finally {
                lock.withLock { unfinishedWork = (unfinishedWork - 1).coerceAtLeast(0) }
            }
        }
        lock.withLock { work = job }
    }

    private suspend fun dismiss(status: AgentStatus) {
        lock.withLock {
            assignment = null
            emitLocked(status)
        }
        startWork { returnToListening() }
    }

    private suspend fun returnToListening() {
        try {
            clock.sleepMs(config.outcomePauseMs)
            currentCoroutineContext().ensureActive()
            lock.withLock { emitLocked(AgentStatuses.listening) }
        } catch (_: CancellationException) {
            // Interrupted by newer work.
        }
    }

    private fun emitLocked(status: AgentStatus) {
        if (status == lastStatus) return
        lastStatus = status
        _statuses.value = status
    }

    private suspend fun emit(status: AgentStatus) {
        lock.withLock { emitLocked(status) }
    }

    private suspend fun runLocalCommand(command: LocalCommand, heard: String) {
        when (command) {
            LocalCommand.Stop -> {
                _lastLatencyMs.value = 0L
                dismiss(AgentStatuses.halted("Stopped", heard))
            }
            LocalCommand.Home -> runOnPhone(Action.Home, heard)
            LocalCommand.Back -> runOnPhone(Action.Back, heard)
            LocalCommand.ScrollDown -> runOnPhone(Action.Swipe(SwipeDirection.UP), heard)
            LocalCommand.ScrollUp -> runOnPhone(Action.Swipe(SwipeDirection.DOWN), heard)
            LocalCommand.SwipeLeft -> runOnPhone(Action.Swipe(SwipeDirection.LEFT), heard)
            LocalCommand.SwipeRight -> runOnPhone(Action.Swipe(SwipeDirection.RIGHT), heard)
            is LocalCommand.OpenApp -> runInstantOpen(command.appName, heard)
            is LocalCommand.Volume -> runInstantSystem(Action.Volume(command.mode), heard)
            is LocalCommand.Brightness -> runInstantSystem(Action.Brightness(command.mode), heard)
            is LocalCommand.Torch -> runInstantSystem(Action.Torch(command.on), heard)
            is LocalCommand.Media -> runInstantSystem(Action.Media(command.command), heard)
            LocalCommand.QuickSettings -> runInstantSystem(Action.QuickSettings, heard)
            LocalCommand.Notifications -> runInstantSystem(Action.Notifications, heard)
            LocalCommand.Recents -> runInstantSystem(Action.Recents, heard)
            LocalCommand.SplitScreen -> runInstantSystem(Action.SplitScreen, heard)
            LocalCommand.Screenshot -> runInstantSystem(Action.Screenshot, heard)
            LocalCommand.LockScreen -> runInstantSystem(Action.LockScreen, heard)
            LocalCommand.ShowNumbers -> runInstantSystem(Action.ShowNumbers, heard)
            LocalCommand.HideNumbers -> runInstantSystem(Action.HideNumbers, heard)
            is LocalCommand.TapNumber -> runInstantTapNumber(command.number, heard)
            is LocalCommand.TypeText -> runInstantSystem(Action.Type(command.text), heard)
            is LocalCommand.SetAlarm -> runInstantSystem(Action.SetAlarm(command.hour, command.minute, command.label), heard)
            is LocalCommand.SetTimer -> runInstantSystem(Action.SetTimer(command.seconds, command.label), heard)
            is LocalCommand.Dial -> runInstantSystem(Action.Dial(command.number), heard)
            is LocalCommand.OpenUrl -> runInstantSystem(Action.OpenUrl(command.url), heard)
            is LocalCommand.SearchInApp -> runInstantSystem(Action.SearchInApp(command.app, command.query), heard)
            is LocalCommand.SystemPanel -> runInstantSystem(Action.SystemPanel(command.panel), heard)
        }
    }

    private suspend fun runInstantTapNumber(number: Int, heard: String) {
        val action = Action.Tap(number)
        lock.withLock {
            assignment = null
            emitLocked(AgentStatuses.acting(action, heard))
        }
        startWork {
            val startMs = clock.nowMs()
            collectGlance()
            currentCoroutineContext().ensureActive()
            val obs = runCatching { phone.observe(includeImage = false) }.getOrNull()
            val ok = if (obs != null && obs.element(number) != null) {
                runCatching {
                    phone.perform(action, obs)
                    true
                }.getOrElse { false }
            } else {
                false
            }
            if (ok) {
                lock.withLock { unsettledSinceMs = clock.nowMs() }
                _lastLatencyMs.value = (clock.nowMs() - startMs).coerceAtLeast(0L)
                onTurnRecorded(heard, "Tapped #$number", obs?.appBundleID.orEmpty())
                emit(AgentStatuses.done("Tapped #$number"))
                returnToListening()
            } else {
                begin(heard, isSpoken = true, nowMs = clock.nowMs())
            }
        }
    }

    private suspend fun runInstantSystem(action: Action, heard: String) {
        lock.withLock {
            assignment = null
            emitLocked(AgentStatuses.acting(action, heard))
        }
        startWork {
            val startMs = clock.nowMs()
            collectGlance()
            currentCoroutineContext().ensureActive()
            val emptyObs = Observation(jpeg = null, width = 0.0, height = 0.0, elements = emptyList())
            val ok = runCatching {
                phone.perform(action, emptyObs)
                true
            }.getOrElse { false }
            if (ok) {
                lock.withLock { unsettledSinceMs = clock.nowMs() }
                val elapsed = (clock.nowMs() - startMs).coerceAtLeast(0L)
                _lastLatencyMs.value = elapsed
                val app = if (action is Action.SearchInApp) action.app else ""
                onTurnRecorded(heard, action.statusLabel, app)
                onLog("ACT", "Instant ${action.statusLabel} (${elapsed}ms)")
                emit(AgentStatuses.done(action.statusLabel))
                returnToListening()
            } else {
                onLog("ACT", "Instant ${action.statusLabel} unsupported -> falling back to AI")
                // Fall back to LLM cleanly if native system API is unsupported on this device
                begin(heard, isSpoken = true, nowMs = clock.nowMs())
            }
        }
    }

    private suspend fun runInstantOpen(appName: String, heard: String) {
        val action = Action.Open(appName)
        lock.withLock {
            assignment = null
            emitLocked(AgentStatuses.acting(action, heard))
        }
        startWork {
            val startMs = clock.nowMs()
            collectGlance()
            currentCoroutineContext().ensureActive()
            val emptyObs = Observation(jpeg = null, width = 0.0, height = 0.0, elements = emptyList())
            val opened = runCatching {
                phone.perform(action, emptyObs)
                true
            }.getOrElse { false }
            if (opened) {
                lock.withLock { unsettledSinceMs = clock.nowMs() }
                val elapsed = (clock.nowMs() - startMs).coerceAtLeast(0L)
                _lastLatencyMs.value = elapsed
                onTurnRecorded(heard, "Opened $appName", appName)
                onLog("ACT", "Instant Open '$appName' (${elapsed}ms)")
                emit(AgentStatuses.done("Opened $appName"))
                returnToListening()
            } else {
                onLog("ACT", "Local open '$appName' not found -> falling back to AI")
                // App name wasn't matched locally; hand off cleanly to the LLM instead of failing.
                begin(heard, isSpoken = true, nowMs = clock.nowMs())
            }
        }
    }

    private suspend fun runOnPhone(action: Action, heard: String) {
        lock.withLock {
            assignment = null
            emitLocked(AgentStatuses.acting(action, heard))
        }
        startWork { performLocal(action) }
    }

    private suspend fun performLocal(action: Action) {
        val startMs = clock.nowMs()
        try {
            collectGlance()
            currentCoroutineContext().ensureActive()
            val emptyObs = Observation(jpeg = null, width = 0.0, height = 0.0, elements = emptyList())
            try {
                onPhone { phone.perform(action, emptyObs) }
            } finally {
                lock.withLock { unsettledSinceMs = clock.nowMs() }
            }
            _lastLatencyMs.value = (clock.nowMs() - startMs).coerceAtLeast(0L)
            emit(AgentStatuses.listening)
        } catch (ce: CancellationException) {
            throw ce
        } catch (failure: TaskFailure) {
            emit(AgentStatuses.failed(failure))
            returnToListening()
        }
    }

    private suspend fun runTurn(turn: Turn) {
        var cancelled = false
        try {
            currentCoroutineContext().ensureActive()
            pursue(turn)
            turn.metrics.outcome = "done"
        } catch (_: CancellationException) {
            cancelled = true
            turn.metrics.outcome = if (turn.isDone) "done" else "interrupted"
        } catch (e: Throwable) {
            if (turn.isDone) {
                turn.metrics.outcome = "done"
            } else {
                val failure = e as? TaskFailure ?: TaskFailure.Model(TaskFailure.describe(e))
                lock.withLock {
                    endLocked(turn.assignmentId)
                    emitLocked(AgentStatuses.failed(failure))
                }
                turn.metrics.outcome = "failed: ${failure.message}"
            }
        }
        lock.withLock {
            if (!cancelled) noteSentenceEndLocked(turn)
            if (activeTurnSerial == turn.serial) {
                if (turn.startedAtMs != turn.spokenAtMs) {
                    assignment?.let { turn.metrics.instruction = it.instruction }
                }
                activeTurnSerial = null
                activeTurnAssignmentId = null
            }
        }
        val ref = turn.spokenAtMs ?: turn.startedAtMs
        turn.metrics.utteranceReceivedAtMs = ref
        turn.metrics.startedEarlyByMs = (ref - turn.startedAtMs).coerceAtLeast(0L)
        turn.metrics.firstActionEmittedAfterMs = turn.firstEmittedAtMs?.let { it - ref }
        turn.metrics.firstActionPerformedAfterMs = turn.firstPerformedAtMs?.let { it - ref }
        turn.metrics.totalTimeMs = clock.nowMs() - ref
        _metrics.tryEmit(turn.metrics)
        if (turn.metrics.outcome.startsWith("failed")) {
            onLog("ERR", "Turn failed (${turn.metrics.totalTimeMs}ms): ${turn.metrics.outcome}")
        } else if (!cancelled || turn.isDone) {
            onLog(
                "AI",
                "Turn ${turn.metrics.outcome} (${turn.metrics.totalTimeMs}ms, calls=${turn.metrics.modelCalls}, actions=${turn.metrics.actions})",
            )
        }
        if (!cancelled || turn.isDone) {
            val summary = turn.answer ?: turn.metrics.outcome
            onTurnRecorded(turn.metrics.instruction.ifBlank { turn.heard }, summary, turn.lastApp)
        }
        if (!cancelled) {
            returnToListening()
        }
    }

    private suspend fun pursue(turn: Turn) {
        val leadingApp = lock.withLock {
            val a = assignment
            if (a != null && a.isSpoken && a.history.isEmpty()) {
                LocalCommand.extractLeadingOpenApp(a.spoken)
            } else {
                null
            }
        }
        var observation = if (leadingApp != null) {
            val emptyObs = Observation(jpeg = null, width = 0.0, height = 0.0, elements = emptyList())
            val openAction = Action.Open(leadingApp)
            val isPostComposer = PostComposer.requested(heardIn(turn), emptyObs)
            if (!isPostComposer) {
                emit(AgentStatuses.acting(openAction, heardIn(turn)))
                val opened = runCatching {
                    phone.perform(openAction, emptyObs)
                    true
                }.getOrElse { false }
                if (opened) {
                    record(CompletedStep(openAction, leadingApp), turn.assignmentId)
                    turn.metrics.actions++
                    if (turn.firstPerformedAtMs == null) turn.firstPerformedAtMs = clock.nowMs()
                    _lastLatencyMs.value = (clock.nowMs() - (turn.spokenAtMs ?: turn.startedAtMs)).coerceAtLeast(0L)
                    lock.withLock {
                        unsettledSinceMs = null
                        lastTouchDrewItsScreen = true
                    }
                    onPhone { phone.observe(includeImage = true) }
                } else {
                    firstLook()
                }
            } else {
                firstLook()
            }
        } else {
            firstLook()
        }
        var lookedAtMs = clock.nowMs()
        while (true) {
            emit(AgentStatuses.thinking(about = heardIn(turn)))
            val before = observation
            val performed = turn.metrics.actions
            val end = runBatch(observation, turn)
            if (end is BatchEnd.Done) return
            if (turn.metrics.modelCalls - turn.metrics.earlyModelCalls >= config.maxModelCalls) {
                throw TaskFailure.Limit("Stopped after ${config.maxModelCalls} model calls without finishing")
            }
            observation = when (end) {
                is BatchEnd.Done -> return
                is BatchEnd.Reconsider -> end.observation
                is BatchEnd.AskAgain -> {
                    if (clock.nowMs() - lookedAtMs <= config.earlyLookLifetimeMs) continue
                    onPhone { phone.observe(includeImage = true) }
                }
                is BatchEnd.LookAgain -> {
                    if (!end.afterTouching) {
                        onPhone { phone.observe(includeImage = true) }
                    } else if (lock.withLock { lastTouchDrewItsScreen }) {
                        val look = onPhone { phone.observe(includeImage = true) }
                        lock.withLock { unsettledSinceMs = null }
                        look
                    } else {
                        settledLook()
                    }
                }
            }
            if (turn.metrics.actions > performed) {
                noteTapResult(before, observation, turn)
            } else if (!before.sameControls(observation)) {
                turn.missedPoint = null
            }
            lookedAtMs = clock.nowMs()
        }
    }

    private suspend fun settle() {
        onPhone { config.settling.waitUntilSettled(phone, clock) }
        lock.withLock { unsettledSinceMs = null }
    }

    private suspend fun settledLook(): Observation {
        val look = onPhone { config.settling.settledLook(phone, clock) }
        lock.withLock { unsettledSinceMs = null }
        return look
    }

    private sealed class BatchEnd {
        data object Done : BatchEnd()
        data class Reconsider(val observation: Observation) : BatchEnd()
        data class LookAgain(val afterTouching: Boolean) : BatchEnd()
        data object AskAgain : BatchEnd()
    }

    private suspend fun openPostComposer(initial: Observation, turn: Turn): BatchEnd {
        var screen = initial
        if (!PostComposer.isX(screen)) {
            val launch = ReplyBuffer()
            launch.add(ModelEvent.ActionEvent(Action.Open("X")))
            launch.endSuccess()
            carryOut(launch, screen, askedWhileHearing = null, openingPost = false, turn = turn)
            screen = onPhone { phone.observe(includeImage = false) }
        }
        if (!PostComposer.editorVisible(screen) && PostComposer.button(screen) == null) {
            clock.sleepMs(150L)
            currentCoroutineContext().ensureActive()
            screen = onPhone { phone.observe(includeImage = false) }
        }
        val steps = ReplyBuffer()
        if (!PostComposer.editorVisible(screen)) {
            val target = PostComposer.button(screen)
                ?: throw TaskFailure.Phone("Couldn't identify the Compose post button. Open X's Home tab and try again.")
            steps.add(ModelEvent.ActionEvent(Action.Tap(target.index)))
        }
        steps.add(ModelEvent.ActionEvent(Action.Done("Post editor open")))
        steps.endSuccess()
        val result = carryOut(steps, screen, askedWhileHearing = null, openingPost = true, turn = turn)
        if (result !is BatchEnd.Done) {
            throw TaskFailure.Phone("Couldn't verify the post editor. Stopped without another tap.")
        }
        return BatchEnd.Done
    }

    private suspend fun runBatch(observation: Observation, turn: Turn): BatchEnd {
        if (observation.appBundleID.isNotBlank()) turn.lastApp = observation.appBundleID
        currentCoroutineContext().ensureActive()
        if (!sentenceHasEnded(turn) && turn.metrics.earlyModelCalls >= config.maxEarlyModelCalls) {
            while (!sentenceHasEnded(turn)) nextSpeech()
        }
        val pendingRecovery = turn.recoveryHint
        val pendingToolOutput = turn.untrustedToolOutput
        turn.recoveryHint = ""
        turn.untrustedToolOutput = ""
        updateTaskState { st ->
            if (st.phase == AgentLoopPhase.OBSERVE || st.phase == AgentLoopPhase.PLAN || st.phase == AgentLoopPhase.REFLECT) {
                st.copy(phase = AgentLoopPhase.DECIDE)
            } else st
        }
        val (request, early, spoken) = lock.withLock {
            val a = assignment
            if (a == null || !ownsLocked(turn)) throw CancellationException()
            noteSentenceEndLocked(turn)
            val isEarly = !a.isSpoken
            Triple(
                ModelRequest(
                    instruction = a.instruction,
                    observation = observation,
                    history = a.history.toList(),
                    sentenceUnfinished = isEarly,
                    memoryContext = memoryProvider(),
                    taskStateContext = _taskState.value?.toPromptContext().orEmpty(),
                    recoveryHint = pendingRecovery,
                    untrustedToolOutput = pendingToolOutput,
                ),
                isEarly,
                a.spoken,
            )
        }
        if (PostComposer.requested(spoken, observation)) {
            if (early) {
                speechAfter(spoken, turn)
                return BatchEnd.AskAgain
            }
            return openPostComposer(observation, turn)
        }
        turn.metrics.modelCalls++
        if (early) turn.metrics.earlyModelCalls++

        val buffer = ReplyBuffer()
        val streamJob = scope.launch {
            try {
                model.actions(request).collect { event -> buffer.add(event) }
                buffer.endSuccess()
            } catch (ce: CancellationException) {
                buffer.endError(ce)
                throw ce
            } catch (e: Throwable) {
                buffer.endError(e)
            }
        }
        return try {
            carryOut(buffer, observation, askedWhileHearing = if (early) spoken else null, openingPost = false, turn = turn)
        } finally {
            streamJob.cancel()
        }
    }

    private suspend fun carryOut(
        reply: ReplyBuffer,
        observation: Observation,
        askedWhileHearing: String?,
        openingPost: Boolean,
        turn: Turn,
    ): BatchEnd {
        var trust = ScreenTrust.AS_OBSERVED
        var announcedRisk: String? = null
        var sawAction = false
        var touchedPhone = false
        var expectsEditor = false
        var heardThen: String? = askedWhileHearing
        try {
            while (true) {
                val event = reply.next() ?: break
                currentCoroutineContext().ensureActive()
                if (event is ModelEvent.Finished) {
                    turn.metrics.modelTimings.add(event.timing)
                    continue
                }
                val action = (event as ModelEvent.ActionEvent).action
                if (turn.isDone) continue
                if (turn.firstEmittedAtMs == null) turn.firstEmittedAtMs = clock.nowMs()
                sawAction = true

                val asked = heardThen
                if (asked != null) {
                    if (PostComposer.requested(heardIn(turn), observation)) {
                        return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                    }
                    var speech = speechSince(asked, turn)
                    if (action is Action.Wait) continue
                    val needsRest = needsRestOfSentence(action, observation, asked)
                    if (needsRest && speech == Speech.UNCHANGED) {
                        speech = speechAfter(asked, turn)
                    }
                    when (speech) {
                        Speech.ENDED_AS_ASKED -> {
                            heardThen = null
                            lock.withLock { noteSentenceEndLocked(turn) }
                        }
                        Speech.SAID_MORE -> if (needsRest) return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                        Speech.UNCHANGED -> Unit
                        Speech.REVISED -> return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                    }
                }

                when (action) {
                    is Action.Plan -> {
                        updateTaskState { st ->
                            st.copy(
                                phase = AgentLoopPhase.PLAN,
                                planSteps = action.steps.map { PlanStep(it) },
                            )
                        }
                        onLog("AI", "Plan (${action.steps.size} steps): ${action.steps.joinToString(" | ").take(120)}")
                        record(CompletedStep(action, outcome = "plan set"), turn.assignmentId)
                    }
                    is Action.Verify -> {
                        updateTaskState { st ->
                            st.copy(
                                phase = AgentLoopPhase.VERIFY,
                                lastVerification = "Check requested: ${action.check}",
                            )
                        }
                        record(CompletedStep(action, outcome = "verify: ${action.check}"), turn.assignmentId)
                    }
                    is Action.Done -> {
                        if (expectsEditor) {
                            val checked = settledLook()
                            val opened = if (openingPost) PostComposer.editorVisible(checked) else checked.openedEditor(observation)
                            if (!opened) return BatchEnd.Reconsider(checked)
                        }
                        val currentTask = _taskState.value
                        if (!openingPost && currentTask != null && turn.rejectedDoneCount < 1) {
                            val historySnapshot = lock.withLock { assignment?.history?.toList().orEmpty() }
                            val eval = TaskCompletionEvaluator.evaluateDone(action.summary, historySnapshot, currentTask)
                            if (!eval.verified) {
                                turn.rejectedDoneCount++
                                turn.recoveryHint = eval.note
                                updateTaskState { st ->
                                    st.copy(
                                        phase = AgentLoopPhase.REPLAN,
                                        replans = st.replans + 1,
                                        lastVerification = eval.note,
                                    )
                                }
                                onLog("AI", "Rejected premature done -> REPLAN: ${eval.note}")
                                return BatchEnd.LookAgain(touchedPhone)
                            }
                        }
                        updateTaskState { st ->
                            st.copy(
                                phase = AgentLoopPhase.COMPLETE,
                                planSteps = st.planSteps.map { it.copy(done = true) },
                                lastVerification = "Verified complete: ${action.summary}",
                            )
                        }
                        record(CompletedStep(action), turn.assignmentId)
                        lock.withLock { endLocked(turn.assignmentId) }
                        turn.isDone = true
                        emit(AgentStatuses.done(turn.answer ?: action.summary))
                    }
                    is Action.Say -> {
                        record(CompletedStep(action), turn.assignmentId)
                        turn.answer = action.text
                        emit(AgentStatuses.acting(action, action.text))
                    }
                    is Action.Confirm -> {
                        announcedRisk = action.what
                    }
                    is Action.ListDir, is Action.InspectFile, is Action.MakeDir,
                    is Action.MoveFile, is Action.RenameFile, is Action.OrganizeDir,
                    is Action.Rollback, is Action.Shell,
                    -> {
                        val verdict = PermissionPolicyEngine.evaluate(action, observation)
                        if (verdict.decision == PermissionDecision.BLOCK_DANGEROUS) {
                            val msg = "Blocked dangerous action: ${verdict.reason}"
                            loopGuard.recordAction(action, succeeded = false, screenChanged = false)
                            turn.recoveryHint = "Use a safe alternative or dedicated file tool. $msg"
                            updateTaskState { st ->
                                st.copy(
                                    phase = AgentLoopPhase.REPLAN,
                                    failedStrategies = (st.failedStrategies + msg).takeLast(6),
                                    lastVerification = msg,
                                )
                            }
                            record(CompletedStep(action, outcome = "failed: $msg"), turn.assignmentId)
                            onLog("ERR", msg)
                            return BatchEnd.LookAgain(touchedPhone)
                        }
                        loopGuard.checkStuck(action)?.let { loopMsg ->
                            turn.recoveryHint = loopMsg
                            updateTaskState { st ->
                                st.copy(
                                    phase = AgentLoopPhase.REPLAN,
                                    replans = st.replans + 1,
                                    failedStrategies = (st.failedStrategies + loopMsg).takeLast(6),
                                )
                            }
                            onLog("AI", "LoopGuard triggered: $loopMsg")
                            return BatchEnd.LookAgain(touchedPhone)
                        }
                        if (config.confirmationSeconds > 0) {
                            val risk = announcedRisk ?: if (verdict.decision == PermissionDecision.CONFIRM_USER) verdict.reason else null
                            if (risk != null) countDown(risk)
                        }
                        announcedRisk = null

                        updateTaskState { it.copy(phase = AgentLoopPhase.EXECUTE) }
                        emit(AgentStatuses.acting(action, heardIn(turn)))
                        val toolRes = phone.executeTool(action)
                            ?: ToolResult(false, "Structured tool not supported on this host.")
                        val verification = ResultVerificationEngine.verifyStep(action, null, null, toolRes)
                        loopGuard.recordAction(action, succeeded = toolRes.ok, screenChanged = false)
                        turn.metrics.actions++
                        if (turn.firstPerformedAtMs == null) turn.firstPerformedAtMs = clock.nowMs()
                        record(
                            CompletedStep(
                                action = action,
                                outcome = if (toolRes.ok) "ok: ${toolRes.summary}" else "failed: ${toolRes.summary}",
                            ),
                            turn.assignmentId,
                        )
                        if (toolRes.rawOutput.isNotBlank()) {
                            turn.untrustedToolOutput = toolRes.rawOutput
                        }
                        if (!toolRes.ok) {
                            turn.recoveryHint = loopGuard.recoveryHintFor(action, toolRes.summary)
                        }
                        updateTaskState { st ->
                            val updatedSteps = if (toolRes.ok) {
                                val nextIdx = st.planSteps.indexOfFirst { !it.done }
                                if (nextIdx >= 0) st.planSteps.mapIndexed { i, p -> if (i == nextIdx) p.copy(done = true) else p } else st.planSteps
                            } else st.planSteps
                            st.copy(
                                phase = if (verification.verified) AgentLoopPhase.VERIFY else AgentLoopPhase.REFLECT,
                                planSteps = updatedSteps,
                                verifiedActions = st.verifiedActions + if (verification.verified) 1 else 0,
                                retries = if (toolRes.ok) st.retries else st.retries + 1,
                                lastVerification = verification.note,
                                lastToolSummary = toolRes.summary,
                                failedStrategies = if (toolRes.ok) st.failedStrategies else (st.failedStrategies + toolRes.summary).takeLast(6),
                            )
                        }
                        return BatchEnd.LookAgain(touchedPhone)
                    }
                    else -> {
                        if (!trust.permits(action)) return BatchEnd.LookAgain(touchedPhone)
                        if (turn.metrics.actions >= config.maxActions) {
                            throw TaskFailure.Limit("Stopped after ${config.maxActions} actions without finishing")
                        }
                        observation.problemWith(action)?.let { problem ->
                            record(CompletedStep(action, outcome = "failed: $problem"), turn.assignmentId)
                            turn.recoveryHint = loopGuard.recoveryHintFor(action, problem)
                            return BatchEnd.LookAgain(touchedPhone)
                        }
                        if (observation.repeatsEditorTap(action, turn.unconfirmedEditor)) {
                            throw TaskFailure.Phone("The editor didn't open. Stopped before tapping the same button again.")
                        }
                        if (turn.missedPoint?.repeats(action) == true) {
                            throw TaskFailure.Phone("The last taps didn't change the controls. Stopped before tapping there again.")
                        }
                        loopGuard.checkStuck(action)?.let { loopMsg ->
                            turn.recoveryHint = loopMsg
                            updateTaskState { st ->
                                st.copy(
                                    phase = AgentLoopPhase.REPLAN,
                                    replans = st.replans + 1,
                                    failedStrategies = (st.failedStrategies + loopMsg).takeLast(6),
                                )
                            }
                            onLog("AI", "LoopGuard triggered: $loopMsg")
                            return BatchEnd.LookAgain(touchedPhone)
                        }
                        if (action.isTap) {
                            val conflict = observation.conflictingTap(action, heardIn(turn))
                            if (conflict != null) {
                                record(CompletedStep(action, outcome = conflict), turn.assignmentId)
                                return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                            }
                        }
                        val policyVerdict = PermissionPolicyEngine.evaluate(action, observation)
                        if (config.confirmationSeconds > 0) {
                            val risk = announcedRisk ?: if (policyVerdict.decision == PermissionDecision.CONFIRM_USER) policyVerdict.reason else null
                            if (risk != null) {
                                countDown(risk)
                            }
                        }
                        announcedRisk = null
                        updateTaskState { it.copy(phase = AgentLoopPhase.EXECUTE) }

                        val together = mutableListOf(action)
                        var trustAfter = trust.after(action, observation)
                        while (action.isTap && together.size < config.maxTapsTogether) {
                            if (trustAfter == ScreenTrust.AS_OBSERVED && config.tapGatherPauseMs > 0) {
                                reply.waitForArrival(config.tapGatherPauseMs)
                                currentCoroutineContext().ensureActive()
                                val aNow = heardThen
                                if (aNow != null && speechSince(aNow, turn) == Speech.REVISED) {
                                    return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                                }
                            }
                            val performedCount = turn.metrics.actions + together.size
                            val currentHeard = heardIn(turn)
                            val aNow = heardThen
                            val nextTap = reply.takeArrivedAction { tap ->
                                tap.isTap &&
                                    trustAfter.permits(tap) &&
                                    performedCount < config.maxActions &&
                                    observation.problemWith(tap) == null &&
                                    turn.missedPoint?.repeats(tap) != true &&
                                    !observation.repeatsEditorTap(tap, turn.unconfirmedEditor) &&
                                    observation.conflictingTap(tap, currentHeard) == null &&
                                    RiskGate.risk(tap, observation) == null &&
                                    (aNow == null || !needsRestOfSentence(tap, observation, aNow))
                            } ?: break
                            together.add(nextTap)
                            trustAfter = trustAfter.after(nextTap, observation)
                        }

                        if (action.isTap && clock.nowMs() - observation.capturedAtMs >= TAP_FRESHNESS_MS) {
                            val fresh = onPhone { phone.observe(includeImage = false) }
                            val stillValid = (!openingPost || PostComposer.button(fresh) != null) &&
                                together.all { fresh.stillShows(it, observation) }
                            if (!stillValid) {
                                record(
                                    CompletedStep(action, outcome = "not tapped: target changed; choose from the new screen"),
                                    turn.assignmentId,
                                )
                                return BatchEnd.LookAgain(touchedPhone)
                            }
                            val aNow = heardThen
                            if (aNow != null && speechSince(aNow, turn) == Speech.REVISED) {
                                return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                            }
                        }

                        emit(AgentStatuses.acting(action, heardIn(turn)))
                        perform(together, observation, turn)
                        expectsEditor = together.lastOrNull()?.let { observation.targetOf(it)?.editorKind } != null
                        if (trustAfter != ScreenTrust.AS_OBSERVED) turn.unconfirmedEditor = null
                        touchedPhone = true
                        trust = trustAfter
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            if (turn.isDone) return BatchEnd.Done
            if (e is TaskFailure) throw e
            val asked = heardThen ?: throw TaskFailure.Model(TaskFailure.describe(e))
            speechAfter(asked, turn)
            return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
        }

        currentCoroutineContext().ensureActive()
        if (turn.isDone) return BatchEnd.Done
        val asked = heardThen
        if (asked != null) {
            if (speechSince(asked, turn) != Speech.UNCHANGED) {
                return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
            }
            if (!touchedPhone) {
                speechAfter(asked, turn)
                return BatchEnd.AskAgain
            }
            if (lock.withLock { lastTouchDrewItsScreen }) {
                lock.withLock { unsettledSinceMs = null }
            } else {
                settle()
            }
            speechAfter(asked, turn)
            return BatchEnd.LookAgain(afterTouching = false)
        }
        if (!sawAction) throw TaskFailure.Model("The model returned no actions")
        return BatchEnd.LookAgain(touchedPhone)
    }

    private enum class Speech { UNCHANGED, SAID_MORE, REVISED, ENDED_AS_ASKED }

    private fun ownsLocked(turn: Turn): Boolean =
        assignment?.id == turn.assignmentId && activeTurnSerial == turn.serial

    private suspend fun sentenceHasEnded(turn: Turn): Boolean = lock.withLock {
        val a = assignment
        if (a == null || !ownsLocked(turn)) throw CancellationException()
        a.isSpoken
    }

    private suspend fun speechSince(asked: String, turn: Turn): Speech = lock.withLock {
        val a = assignment
        if (a == null || !ownsLocked(turn)) throw CancellationException()
        when {
            Transcript.sameWords(a.spoken, asked) -> if (a.isSpoken) Speech.ENDED_AS_ASKED else Speech.UNCHANGED
            Transcript.extends(a.spoken, asked) -> Speech.SAID_MORE
            else -> Speech.REVISED
        }
    }

    private suspend fun speechAfter(asked: String, turn: Turn): Speech {
        while (true) {
            val s = speechSince(asked, turn)
            if (s != Speech.UNCHANGED) return s
            nextSpeech()
        }
    }

    private suspend fun nextSpeech() {
        currentCoroutineContext().ensureActive()
        val (seen, waiter) = lock.withLock {
            val d = CompletableDeferred<Unit>()
            speechWaiters.add(d)
            Pair(speechCount, d)
        }
        try {
            val changed = lock.withLock { speechCount != seen }
            if (!changed) waiter.await()
        } finally {
            lock.withLock { speechWaiters.remove(waiter) }
        }
        currentCoroutineContext().ensureActive()
    }

    private fun speechMovedLocked() {
        speechCount++
        val waiters = speechWaiters.toList()
        speechWaiters.clear()
        for (w in waiters) w.complete(Unit)
    }

    private fun needsRestOfSentence(action: Action, obs: Observation, heard: String): Boolean {
        return when (action) {
            is Action.Done, is Action.Say, is Action.Confirm, is Action.Type, is Action.Enter,
            is Action.LockScreen, is Action.Dial,
            is Action.MakeDir, is Action.MoveFile, is Action.RenameFile, is Action.OrganizeDir,
            is Action.Rollback, is Action.Shell,
            -> true
            is Action.Wait, is Action.Swipe, is Action.Home, is Action.Back,
            is Action.Volume, is Action.Brightness, is Action.Torch, is Action.Media,
            is Action.QuickSettings, is Action.Notifications, is Action.Recents, is Action.SplitScreen,
            is Action.Screenshot, is Action.ShowNumbers, is Action.HideNumbers,
            is Action.SetAlarm, is Action.SetTimer, is Action.OpenUrl, is Action.SearchInApp,
            is Action.SystemPanel, is Action.Plan, is Action.Verify, is Action.ListDir, is Action.InspectFile,
            -> false
            is Action.Open -> Transcript.endsInside(heard, action.app)
            is Action.Tap, is Action.TapPoint -> {
                if (PostComposer.isX(obs)) return true
                if (action is Action.TapPoint && !obs.isOnKeypad(action.x, action.y)) return true
                if (RiskGate.risk(action, obs) != null) return true
                val target = obs.targetOf(action) ?: return false
                Transcript.endsInside(heard, target.label)
            }
        }
    }

    private fun noteSentenceEndLocked(turn: Turn) {
        val a = assignment ?: return
        if (turn.spokenAtMs == null && a.id == turn.assignmentId && activeTurnSerial == turn.serial && a.isSpoken) {
            turn.spokenAtMs = a.spokenAtMs
        }
    }

    private suspend fun heardIn(turn: Turn): String = lock.withLock {
        val a = assignment
        if (a != null && a.id == turn.assignmentId && activeTurnSerial == turn.serial) a.spoken else turn.heard
    }

    private suspend fun countDown(what: String) {
        lock.withLock { isCountingDown = true }
        try {
            for (sec in config.confirmationSeconds downTo 1) {
                emit(AgentStatuses.confirming(what, sec))
                clock.sleepMs(1000L)
                currentCoroutineContext().ensureActive()
            }
        } finally {
            lock.withLock { isCountingDown = false }
        }
    }

    private suspend fun perform(actions: List<Action>, observation: Observation, turn: Turn) {
        fun targetLabel(a: Action): String = observation.targetOf(a)?.label.orEmpty()
        try {
            if (actions.size == 1) {
                phone.perform(actions[0], observation)
            } else {
                phone.perform(actions, observation)
            }
        } catch (ce: CancellationException) {
            lock.withLock { unsettledSinceMs = clock.nowMs() }
            for (a in actions) {
                record(CompletedStep(a, targetLabel(a), "interrupted; it may not have happened"), turn.assignmentId)
            }
            throw ce
        } catch (e: Throwable) {
            val failure = TaskFailure.Phone(TaskFailure.describe(e))
            for (a in actions) {
                record(CompletedStep(a, targetLabel(a), "failed: ${failure.message}"), turn.assignmentId)
            }
            throw failure
        }
        lock.withLock {
            unsettledSinceMs = clock.nowMs()
            lastTouchDrewItsScreen = actions.lastOrNull() is Action.Open
        }
        for (a in actions) {
            record(CompletedStep(a, targetLabel(a)), turn.assignmentId)
        }
        turn.metrics.actions += actions.size
        if (turn.firstPerformedAtMs == null) {
            val now = clock.nowMs()
            turn.firstPerformedAtMs = now
            _lastLatencyMs.value = (now - (turn.spokenAtMs ?: turn.startedAtMs)).coerceAtLeast(0L)
        }
        currentCoroutineContext().ensureActive()
    }

    private suspend fun <T> onPhone(block: suspend () -> T): T {
        return try {
            val result = block()
            currentCoroutineContext().ensureActive()
            result
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            throw TaskFailure.Phone(TaskFailure.describe(e))
        }
    }

    private suspend fun noteTapResult(before: Observation, after: Observation, turn: Turn) {
        val prevPoint = turn.missedPoint
        turn.missedPoint = null
        lock.withLock {
            val a = assignment ?: return
            if (a.id != turn.assignmentId) return
            val lastIdx = a.history.lastIndex
            if (lastIdx < 0) return
            val step = a.history[lastIdx]
            val verification = ResultVerificationEngine.verifyStep(step.action, before, after, null)
            val screenChanged = !before.sameControls(after) || before.appBundleID != after.appBundleID || before.keyboardVisible != after.keyboardVisible
            loopGuard.recordAction(step.action, succeeded = !step.outcome.startsWith("failed"), screenChanged = screenChanged)
            updateTaskState { st ->
                st.copy(
                    phase = if (verification.verified) AgentLoopPhase.VERIFY else AgentLoopPhase.REFLECT,
                    verifiedActions = st.verifiedActions + if (verification.verified) 1 else 0,
                    lastVerification = verification.note,
                )
            }
            if (!step.action.isTap || step.outcome != "ok") return
            val target = before.targetOf(step.action)
            if (target?.editorKind != null) {
                val opened = after.openedEditor(before)
                if (!opened && before.appBundleID == after.appBundleID) {
                    turn.unconfirmedEditor = target
                }
                a.history[lastIdx] = step.copy(
                    outcome = if (opened) "editor opened" else "touch sent, no editor visible; check the screen before continuing"
                )
            } else if (before.sameControls(after) && ScreenTrust.AS_OBSERVED.after(step.action, before) == ScreenTrust.UNKNOWN) {
                a.history[lastIdx] = step.copy(outcome = "touch sent, controls unchanged; do not blindly repeat")
                val act = step.action
                if (act is Action.TapPoint && !before.keyboardVisible) {
                    turn.missedPoint = MissedPoint(act.x, act.y, prevPoint)
                }
            }
        }
    }

    private suspend fun record(step: CompletedStep, assignmentId: Int) {
        lock.withLock {
            if (assignment?.id == assignmentId) {
                assignment?.history?.add(step)
            }
        }
    }

    private fun endLocked(assignmentId: Int) {
        if (assignment?.id == assignmentId) {
            assignment?.endedAtMs = clock.nowMs()
        }
    }

    private suspend fun firstLook(): Observation {
        val g = collectGlance()
        currentCoroutineContext().ensureActive()
        val now = clock.nowMs()
        val unsettled = lock.withLock { unsettledSinceMs }
        if (unsettled != null && now - unsettled < UNSETTLED_WINDOW_MS) {
            return settledLook()
        }
        if (g != null && now - g.second <= config.glanceFreshnessMs) {
            return g.first
        }
        return onPhone { phone.observe(includeImage = true) }
    }

    private suspend fun collectGlance(): Pair<Observation, Long>? {
        val deferred = lock.withLock {
            val g = glance ?: return null
            glance = null
            g.look
        }
        return runCatching { deferred.await() }.getOrNull()
    }

    private suspend fun takeGlance(): Pair<Observation, Long> {
        return try {
            val seen = phone.observe(includeImage = true)
            Pair(seen, clock.nowMs())
        } finally {
            lock.withLock { isGlancing = false }
        }
    }

    private class Assignment(
        val id: Int,
        var earlier: String = "",
        var spoken: String,
        var isSpoken: Boolean,
        var spokenAtMs: Long? = null,
        val history: MutableList<CompletedStep> = mutableListOf(),
        var endedAtMs: Long? = null,
    ) {
        val instruction: String get() = if (earlier.isEmpty()) spoken else "$earlier\n$spoken"
        fun acceptsCorrection(nowMs: Long, windowMs: Long): Boolean =
            endedAtMs == null || (nowMs - (endedAtMs ?: nowMs)) <= windowMs
    }

    private class Turn(
        val serial: Int,
        val assignmentId: Int,
        val heard: String,
        val startedAtMs: Long,
        var spokenAtMs: Long?,
        val metrics: TaskMetrics,
        var firstEmittedAtMs: Long? = null,
        var firstPerformedAtMs: Long? = null,
        var unconfirmedEditor: ScreenElement? = null,
        var missedPoint: MissedPoint? = null,
        var answer: String? = null,
        var isDone: Boolean = false,
        var lastApp: String = "",
        var recoveryHint: String = "",
        var untrustedToolOutput: String = "",
        var rejectedDoneCount: Int = 0,
    )

    private data class Glance(
        val startedAtMs: Long,
        val look: Deferred<Pair<Observation, Long>>,
    )

    /**
     * Thread-safe buffered reply queue allowing lookahead for grouped taps.
     */
    private class ReplyBuffer {
        private val queue = ArrayDeque<ModelEvent>()
        private var finished = false
        private var failure: Throwable? = null
        private val signal = Channel<Unit>(Channel.CONFLATED)

        @Synchronized
        fun add(event: ModelEvent) {
            queue.addLast(event)
            signal.trySend(Unit)
        }

        @Synchronized
        fun endSuccess() {
            finished = true
            signal.trySend(Unit)
        }

        @Synchronized
        fun endError(error: Throwable) {
            failure = error
            finished = true
            signal.trySend(Unit)
        }

        suspend fun next(): ModelEvent? {
            while (true) {
                val (item, isDone, err) = pollState()
                if (item != null) return item
                if (err != null) throw err
                if (isDone) return null
                signal.receive()
            }
        }

        @Synchronized
        private fun pollState(): Triple<ModelEvent?, Boolean, Throwable?> =
            Triple(queue.pollFirst(), finished, failure)

        suspend fun waitForArrival(timeoutMs: Long) {
            if (hasQueuedOrFinished()) return
            withTimeoutOrNull(timeoutMs) {
                signal.receive()
            }
        }

        @Synchronized
        private fun hasQueuedOrFinished(): Boolean = queue.isNotEmpty() || finished

        @Synchronized
        fun takeArrivedAction(predicate: (Action) -> Boolean): Action? {
            val head = queue.peekFirst() ?: return null
            if (head !is ModelEvent.ActionEvent) return null
            return if (predicate(head.action)) {
                queue.removeFirst()
                head.action
            } else {
                null
            }
        }
    }

    companion object {
        private const val UNSETTLED_WINDOW_MS = 700L
        private const val TAP_FRESHNESS_MS = 2000L
    }
}
