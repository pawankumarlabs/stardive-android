package com.stardive.android.data

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.stardive.android.accessibility.AndroidPhoneControl
import com.stardive.android.accessibility.AppLauncher
import com.stardive.android.accessibility.ScreenMirrorManager
import com.stardive.android.accessibility.StardiveAccessibilityService
import com.stardive.android.accessibility.TapLog
import com.stardive.android.actionmodels.ChatCompletionsActionModel
import com.stardive.android.actionmodels.FallbackActionModel
import com.stardive.android.actionmodels.RetryingActionModel
import com.stardive.android.agent.AgentLoop
import com.stardive.android.agent.AgentLoopConfig
import com.stardive.android.overlay.FloatingPillOverlay
import com.stardive.android.overlay.StardiveSessionService
import com.stardive.android.protocol.ActionModel
import com.stardive.android.protocol.AgentPhase
import com.stardive.android.protocol.AgentStatus
import com.stardive.android.protocol.SpeechEvent
import com.stardive.android.protocol.SpeechRecognizing
import com.stardive.android.speech.AndroidSpeechRecognizer
import com.stardive.android.speech.MicCapture
import com.stardive.android.speech.OpenRouterSpeechRecognizer
import com.stardive.android.speech.SonioxSpeechRecognizer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Coordinates the live voice session:
 * MicCapture -> SpeechRecognizer -> AgentLoop -> AndroidPhoneControl (powered by live ScreenMirrorManager)
 * + FloatingPillOverlay + StardiveSessionService.
 */
class SessionController private constructor(private val context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = appContext.getSharedPreferences("stardive_prefs", Context.MODE_PRIVATE)

    val actionCatalog = ActionCatalog(appContext)
    val memory = ConversationMemory(appContext)
    val screenMirror = ScreenMirrorManager(appContext)
    val cursorOverlay = com.stardive.android.overlay.AgentCursorOverlay(appContext)
    val numberBadges = com.stardive.android.overlay.NumberBadgesOverlay(appContext)
    val speaker = com.stardive.android.speech.VoiceSpeaker(appContext)
    private val phoneControl = AndroidPhoneControl(
        appContext,
        screenMirror = screenMirror,
        cursorOverlay = cursorOverlay,
        numberBadges = numberBadges,
    )

    private val _actionChoice = MutableStateFlow(ActionChoice.fromRaw(prefs.getString("actionChoice", null)))
    val actionChoice: StateFlow<ActionChoice> = _actionChoice.asStateFlow()

    private val _voiceChoice = MutableStateFlow(VoiceChoice.fromRaw(prefs.getString("voiceChoice", null)))
    val voiceChoice: StateFlow<VoiceChoice> = _voiceChoice.asStateFlow()

    private val _skipActionCountdowns = MutableStateFlow(prefs.getBoolean("skipActionCountdowns", false))
    val skipActionCountdowns: StateFlow<Boolean> = _skipActionCountdowns.asStateFlow()

    private val _turboMode = MutableStateFlow(prefs.getBoolean("turboMode", true))
    val turboMode: StateFlow<Boolean> = _turboMode.asStateFlow()

    private val _mirrorEnabled = MutableStateFlow(prefs.getBoolean("mirrorEnabled", true))
    val mirrorEnabled: StateFlow<Boolean> = _mirrorEnabled.asStateFlow()

    private val _cursorEnabled = MutableStateFlow(prefs.getBoolean("cursorEnabled", true))
    val cursorEnabled: StateFlow<Boolean> = _cursorEnabled.asStateFlow()

    private val _voiceReplyEnabled = MutableStateFlow(prefs.getBoolean("voiceReplyEnabled", true)).also {
        speaker.enabled = it.value
    }
    val voiceReplyEnabled: StateFlow<Boolean> = _voiceReplyEnabled.asStateFlow()

    val memoryEnabled: StateFlow<Boolean> = memory.enabled
    val memoryEntries: StateFlow<List<MemoryEntry>> = memory.entries

    private val taskStateStore = object : com.stardive.android.agent.TaskStateStore {
        private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        override fun save(state: com.stardive.android.agent.AgentTaskState) {
            runCatching {
                prefs.edit().putString("activeTaskState", json.encodeToString(com.stardive.android.agent.AgentTaskState.serializer(), state)).apply()
            }
        }
        override fun load(): com.stardive.android.agent.AgentTaskState? {
            val raw = prefs.getString("activeTaskState", null) ?: return null
            return runCatching { json.decodeFromString(com.stardive.android.agent.AgentTaskState.serializer(), raw) }.getOrNull()
        }
        override fun clear() {
            prefs.edit().remove("activeTaskState").apply()
        }
    }

    private val _activeTaskState = MutableStateFlow(taskStateStore.load())
    val activeTaskState: StateFlow<com.stardive.android.agent.AgentTaskState?> = _activeTaskState.asStateFlow()

    private val _canRollback = MutableStateFlow(false)
    val canRollback: StateFlow<Boolean> = _canRollback.asStateFlow()

    fun rollbackLastAction() {
        val result = phoneControl.rollbackLast()
        _canRollback.value = phoneControl.canRollback()
        speaker.speak(result.summary)
        com.stardive.android.accessibility.DiagLog.log("ACT", "Undo/Rollback: ${result.summary}")
    }

    private val _credits = MutableStateFlow<CreditsSnapshot?>(null)
    val credits: StateFlow<CreditsSnapshot?> = _credits.asStateFlow()

    private val _creditsLoading = MutableStateFlow(false)
    val creditsLoading: StateFlow<Boolean> = _creditsLoading.asStateFlow()

    private val _lastLatencyBadge = MutableStateFlow("")
    val lastLatencyBadge: StateFlow<String> = _lastLatencyBadge.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _isStarting = MutableStateFlow(false)
    val isStarting: StateFlow<Boolean> = _isStarting.asStateFlow()

    private val _isStopping = MutableStateFlow(false)
    val isStopping: StateFlow<Boolean> = _isStopping.asStateFlow()

    private val _label = MutableStateFlow("Listening")
    val label: StateFlow<String> = _label.asStateFlow()

    private val _heard = MutableStateFlow("")
    val heard: StateFlow<String> = _heard.asStateFlow()

    private val _utterances = MutableStateFlow<List<String>>(memory.recentUtterances())
    val utterances: StateFlow<List<String>> = _utterances.asStateFlow()

    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _problem = MutableStateFlow("")
    val problem: StateFlow<String> = _problem.asStateFlow()

    val recentTaps: StateFlow<List<String>> = TapLog.entries
    val diagLogs: StateFlow<List<String>> = com.stardive.android.accessibility.DiagLog.entries
    val accessibilityConnected: StateFlow<Boolean> = StardiveAccessibilityService.isConnected
    val isMirroring: StateFlow<Boolean> = screenMirror.isMirroring
    val mirrorFrameCount: StateFlow<Long> = screenMirror.frameCount

    val canConfigure: Boolean get() = !_isRunning.value && !_isStarting.value && !_isStopping.value

    private val overlay = FloatingPillOverlay(
        context = appContext,
        onStop = { stopAsync() },
        onCancelCountdown = { cancelCountdownAsync() },
        onToggleNumbers = { toggleNumbers() },
    )

    fun toggleNumbers() {
        if (numberBadges.isVisible.value) {
            numberBadges.hide()
            com.stardive.android.accessibility.DiagLog.log("UI", "Numbers hidden")
        } else {
            val service = StardiveAccessibilityService.instance.value ?: return
            val (elements, _, _) = service.readElements()
            numberBadges.show(elements)
            com.stardive.android.accessibility.DiagLog.log("UI", "Numbers shown (${elements.size.coerceAtMost(48)})")
        }
    }

    private var agentLoop: AgentLoop? = null
    private var recognizer: SpeechRecognizing? = null
    private var micCapture: MicCapture? = null
    private var statusJob: Job? = null
    private var speechJob: Job? = null
    private var latencyJob: Job? = null
    private var mirrorJob: Job? = null
    private var taskStateJob: Job? = null
    private var mirrorReadyDeferred: CompletableDeferred<Unit>? = null

    fun setActionChoice(choice: ActionChoice) {
        _actionChoice.value = choice
        prefs.edit().putString("actionChoice", choice.rawValue).apply()
    }

    fun setVoiceChoice(choice: VoiceChoice) {
        _voiceChoice.value = choice
        prefs.edit().putString("voiceChoice", choice.rawValue).apply()
    }

    fun setSkipActionCountdowns(skip: Boolean) {
        _skipActionCountdowns.value = skip
        prefs.edit().putBoolean("skipActionCountdowns", skip).apply()
    }

    fun setTurboMode(enabled: Boolean) {
        _turboMode.value = enabled
        phoneControl.turboMode = enabled
        prefs.edit().putBoolean("turboMode", enabled).apply()
    }

    fun setMirrorEnabled(enabled: Boolean) {
        _mirrorEnabled.value = enabled
        prefs.edit().putBoolean("mirrorEnabled", enabled).apply()
        if (!enabled) {
            screenMirror.stop()
        }
    }

    fun setCursorEnabled(enabled: Boolean) {
        _cursorEnabled.value = enabled
        cursorOverlay.enabled = enabled
        prefs.edit().putBoolean("cursorEnabled", enabled).apply()
    }

    fun setVoiceReplyEnabled(enabled: Boolean) {
        _voiceReplyEnabled.value = enabled
        speaker.enabled = enabled
        prefs.edit().putBoolean("voiceReplyEnabled", enabled).apply()
        com.stardive.android.accessibility.DiagLog.log("SYS", "Voice Reply (Speaker) ${if (enabled) "ON" else "OFF"}")
    }

    fun setMemoryEnabled(enabled: Boolean) {
        memory.setEnabled(enabled)
        if (!enabled) {
            _utterances.value = emptyList()
        } else {
            _utterances.value = memory.recentUtterances()
        }
        com.stardive.android.accessibility.DiagLog.log("MEM", "Memory ${if (enabled) "enabled" else "paused"}")
    }

    fun clearMemory() {
        memory.clear()
        _utterances.value = emptyList()
        com.stardive.android.accessibility.DiagLog.log("MEM", "Conversation memory cleared")
    }

    fun onNetworkAvailable() {
        val openRouterKey = SecretStore.get(appContext, SecretStore.Name.OPENROUTER) ?: return
        scope.launch(Dispatchers.IO) {
            ChatCompletionsActionModel.prewarm(openRouterKey)
            com.stardive.android.accessibility.DiagLog.log("NET", "Network active — prewarmed HTTP/2 pool")
        }
    }

    fun clearTaps() {
        TapLog.clear()
    }

    fun refreshCredits() {
        if (_creditsLoading.value) return
        val key = SecretStore.get(appContext, SecretStore.Name.OPENROUTER)
        if (key.isNullOrBlank()) {
            _credits.value = CreditsSnapshot(error = "Add OpenRouter API key first")
            return
        }
        scope.launch {
            _creditsLoading.value = true
            val snap = OpenRouterCredits.fetch(key)
            _credits.value = snap
            _creditsLoading.value = false
            if (snap.error == null) {
                com.stardive.android.accessibility.DiagLog.log(
                    "NET",
                    "Credits refreshed: remaining=${OpenRouterCredits.formatUsd(snap.remainingUsd)} used=${OpenRouterCredits.formatUsd(snap.usedUsd)}",
                )
            } else {
                com.stardive.android.accessibility.DiagLog.log("ERR", "Credits check failed: ${snap.error}")
            }
        }
    }

    fun buildDiagnosticsReport(): String {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val statusSummary = buildString {
            append("a11y=").append(StardiveAccessibilityService.isConnected.value)
            append(" overlay=").append(hasOverlayPermission())
            append(" batteryUnrestricted=").append(pm.isIgnoringBatteryOptimizations(appContext.packageName))
            append(" mirror=").append(screenMirror.isMirroring.value)
            append(" turbo=").append(_turboMode.value)
            append(" memory=").append(memory.enabled.value).append("(").append(memory.entries.value.size).append(")")
            append(" voice=").append(_voiceChoice.value.title)
            append(" running=").append(_isRunning.value)
        }
        return com.stardive.android.accessibility.DiagLog.exportReport(
            appVersion = com.stardive.android.BuildConfig.VERSION_NAME,
            statusSummary = statusSummary,
            recentTaps = TapLog.entries.value,
        )
    }

    fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(appContext)
    fun hasGeminiKey(): Boolean = SecretStore.get(appContext, SecretStore.Name.GEMINI) != null
    fun hasOpenRouterKey(): Boolean = SecretStore.get(appContext, SecretStore.Name.OPENROUTER) != null
    fun hasAnyActionKey(): Boolean = hasGeminiKey() || hasOpenRouterKey()
    fun hasSonioxKey(): Boolean = SecretStore.get(appContext, SecretStore.Name.SONIOX) != null

    /** True when the next session will call Google Gemini's direct API instead of OpenRouter. */
    fun willUseGeminiDirect(): Boolean = hasGeminiKey()

    /** Called by [StardiveSessionService] once startForeground(MEDIA_PROJECTION) is active. */
    fun onMirrorServiceReady() {
        mirrorReadyDeferred?.complete(Unit)
    }

    fun startAsync(mirrorResultCode: Int? = null, mirrorData: Intent? = null) {
        if (_isRunning.value || _isStarting.value || _isStopping.value) return
        scope.launch { start(mirrorResultCode, mirrorData) }
    }

    fun stopAsync() {
        if (!_isRunning.value && !_isStarting.value) return
        scope.launch { stop() }
    }

    fun cancelCountdownAsync() {
        scope.launch { agentLoop?.cancelPendingConfirmation() }
    }

    suspend fun start(mirrorResultCode: Int? = null, mirrorData: Intent? = null) {
        _problem.value = ""
        _lastLatencyBadge.value = ""
        _isStarting.value = true
        try {
            if (!StardiveAccessibilityService.isConnected.value) {
                _problem.value = "Enable Stardive Accessibility Service in Settings first."
                return
            }
            val geminiKey = SecretStore.get(appContext, SecretStore.Name.GEMINI)
            val openRouterKey = SecretStore.get(appContext, SecretStore.Name.OPENROUTER)
            if (geminiKey == null && openRouterKey == null) {
                _problem.value = "Add your Google Gemini API key (recommended) or OpenRouter key in Settings first."
                return
            }
            val sonioxKey = SecretStore.get(appContext, SecretStore.Name.SONIOX)
            val turbo = _turboMode.value
            phoneControl.turboMode = turbo
            cursorOverlay.enabled = _cursorEnabled.value

            // Start foreground service first (Android 14+ requires mediaProjection FGS before getMediaProjection)
            val hasMirrorGrant = _mirrorEnabled.value && mirrorResultCode != null && mirrorData != null
            if (hasMirrorGrant) {
                val ready = CompletableDeferred<Unit>()
                mirrorReadyDeferred = ready
                StardiveSessionService.start(appContext, withMirror = true)
                withTimeoutOrNull(1500L) { ready.await() }
                mirrorReadyDeferred = null
                screenMirror.start(mirrorResultCode!!, mirrorData!!, turboMode = turbo)
            } else {
                StardiveSessionService.start(appContext, withMirror = false)
            }

            // Pre-warm HTTP/2 pool + installed app index in background
            if (openRouterKey != null) {
                ChatCompletionsActionModel.prewarm(openRouterKey)
            }
            scope.launch(Dispatchers.IO) {
                AppLauncher.prewarm(appContext)
            }

            val useGemini = geminiKey != null
            val (primary, fallback) = if (useGemini) {
                val selectedId = if (_actionChoice.value is ActionChoice.Model &&
                    (_actionChoice.value.primaryId.contains("gemini", ignoreCase = true)) &&
                    !_actionChoice.value.primaryId.contains("2.0-flash") &&
                    !_actionChoice.value.primaryId.contains("2.5-flash")
                ) {
                    _actionChoice.value.primaryId
                } else {
                    com.stardive.android.actionmodels.GeminiPreset.FLASH_LITE.modelId
                }
                val p = com.stardive.android.actionmodels.ActionModelPresets.geminiModel(
                    id = selectedId,
                    apiKey = geminiKey!!,
                    turboMode = turbo,
                )
                val f = com.stardive.android.actionmodels.ActionModelPresets.geminiModel(
                    id = com.stardive.android.actionmodels.GeminiPreset.HELIUM.modelId,
                    apiKey = geminiKey,
                    turboMode = turbo,
                )
                Pair(p, f)
            } else {
                actionCatalog.actionModels(_actionChoice.value, openRouterKey!!, turboMode = turbo)
            }
            val actionModel: ActionModel = if (fallback != null) {
                FallbackActionModel(RetryingActionModel(primary, maxAttempts = 1), RetryingActionModel(fallback, maxAttempts = 1))
            } else {
                RetryingActionModel(primary, maxAttempts = 1)
            }

            val speech = createSpeechRecognizer(_voiceChoice.value, openRouterKey ?: "", sonioxKey)
                ?: run {
                    _problem.value = "Add a Soniox API key in Settings or switch Voice input to Automatic."
                    return
                }
            val usesRawMic = speech !is AndroidSpeechRecognizer

            val loopConfig = AgentLoopConfig(
                confirmationSeconds = if (_skipActionCountdowns.value) 0 else 3,
                startsWhileSpeaking = _voiceChoice.value !is VoiceChoice.OpenRouter ||
                    (_voiceChoice.value as VoiceChoice.OpenRouter).model.isLive,
                tapGatherPauseMs = if (turbo) 20L else 40L,
                outcomePauseMs = if (turbo) 600L else 1200L,
            )
            val loop = AgentLoop(
                phone = phoneControl,
                model = actionModel,
                config = loopConfig,
                memoryProvider = { memory.promptSummary(maxItems = 5) },
                onTurnRecorded = { said, summary, app ->
                    memory.record(said, summary, app)
                },
                onLog = { tag, message ->
                    com.stardive.android.accessibility.DiagLog.log(tag, message)
                },
                taskStateStore = taskStateStore,
            )
            taskStateJob = scope.launch {
                loop.taskState.collect { st ->
                    _activeTaskState.value = st
                    _canRollback.value = phoneControl.canRollback()
                }
            }
            com.stardive.android.accessibility.DiagLog.log(
                "SYS",
                "Session starting · backend=${if (useGemini) "Gemini-Direct" else "OpenRouter"} · model=${primary.name} · voice=${_voiceChoice.value.title} · turbo=$turbo · mirror=$hasMirrorGrant",
            )
            agentLoop = loop
            recognizer = speech
            _heard.value = ""
            if (memory.enabled.value && _utterances.value.isEmpty()) {
                _utterances.value = memory.recentUtterances()
            }

            val initialStatus = AgentStatus(AgentPhase.LISTENING, "Listening")
            overlay.show(initialStatus, mirroring = screenMirror.isMirroring.value)

            statusJob = scope.launch {
                loop.statuses.collect { status ->
                    _label.value = status.label
                    val live = screenMirror.isMirroring.value
                    overlay.update(status, mirroring = live)
                    StardiveSessionService.update(appContext, status, mirroring = live)
                    when (status.phase) {
                        AgentPhase.CONFIRMING -> {
                            val sec = status.countdown?.let { " ($it)" }.orEmpty()
                            cursorOverlay.showAction("Confirm$sec: ${status.detail}", risky = true)
                            if (status.countdown == 3 || status.countdown == null) {
                                speaker.speak("Confirm ${status.detail}")
                            }
                        }
                        AgentPhase.THINKING -> {
                            cursorOverlay.showAction("Thinking…")
                        }
                        AgentPhase.ACTING -> {
                            val text = status.label.trim()
                            if (text.startsWith("Saying", ignoreCase = true) && status.detail.isNotBlank()) {
                                speaker.speak(status.detail)
                            } else if (text.startsWith("Opening", ignoreCase = true) ||
                                text.startsWith("Searching", ignoreCase = true)
                            ) {
                                speaker.speak("Haan, $text", interrupt = false)
                            }
                        }
                        AgentPhase.DONE -> {
                            val spoken = status.detail.ifBlank { status.label }.trim()
                            if (spoken.isNotEmpty() && !spoken.equals("Listening", ignoreCase = true)) {
                                speaker.speak(spoken)
                            }
                        }
                        AgentPhase.ERROR -> {
                            val errMsg = status.detail.ifBlank { status.label }.take(120)
                            speaker.speak("Error: $errMsg")
                        }
                        AgentPhase.LISTENING -> Unit
                    }
                }
            }

            mirrorJob = scope.launch {
                screenMirror.isMirroring.collect { live ->
                    val current = loop.statuses.value
                    overlay.update(current, mirroring = live)
                    StardiveSessionService.update(appContext, current, mirroring = live)
                }
            }

            latencyJob = scope.launch {
                loop.lastLatencyMs.collect { ms ->
                    _lastLatencyBadge.value = when {
                        ms == null -> ""
                        ms < 120L -> "Instant (${ms}ms)"
                        else -> String.format(Locale.US, "%.2fs", ms / 1000.0)
                    }
                }
            }

            speechJob = scope.launch {
                speech.events.collect { event ->
                    when (event) {
                        is SpeechEvent.Partial -> {
                            _heard.value = event.text
                            loop.handlePartial(event.text)
                        }
                        is SpeechEvent.Utterance -> {
                            _heard.value = event.text
                            _utterances.value = (_utterances.value + event.text).takeLast(12)
                            com.stardive.android.accessibility.DiagLog.log("VOICE", event.text)
                            loop.handleUtterance(event.text)
                        }
                        is SpeechEvent.Failed -> {
                            com.stardive.android.accessibility.DiagLog.log("ERR", event.reason)
                            _problem.value = event.reason
                            stop()
                        }
                    }
                }
            }

            speech.start(16_000)

            if (usesRawMic) {
                val mic = MicCapture(
                    sampleRate = 16_000,
                    onAudio = { pcm -> speech.append(pcm) },
                    onLevel = { lvl -> _level.value = lvl },
                )
                if (!mic.start()) {
                    _problem.value = "Could not open the microphone. Check permissions."
                    stop()
                    return
                }
                micCapture = mic
            }

            _isRunning.value = true
            _label.value = "Listening"
        } catch (e: Exception) {
            _problem.value = e.message ?: "Failed to start session."
            stop()
        } finally {
            _isStarting.value = false
        }
    }

    suspend fun stop() {
        if (_isStopping.value) return
        _isStopping.value = true
        try {
            micCapture?.stop()
            micCapture = null
            _level.value = 0f

            speechJob?.cancel()
            speechJob = null
            runCatching { recognizer?.stop() }
            recognizer = null

            statusJob?.cancel()
            statusJob = null
            mirrorJob?.cancel()
            mirrorJob = null
            latencyJob?.cancel()
            latencyJob = null
            taskStateJob?.cancel()
            taskStateJob = null
            runCatching { agentLoop?.stop() }
            agentLoop?.close()
            agentLoop = null

            mirrorReadyDeferred?.cancel()
            mirrorReadyDeferred = null
            screenMirror.stop()

            numberBadges.hide()
            cursorOverlay.hide()
            speaker.stop()
            overlay.hide()
            StardiveSessionService.stop(appContext)
            _isRunning.value = false
            _label.value = "Listening"
        } finally {
            _isStopping.value = false
        }
    }

    private fun createSpeechRecognizer(
        choice: VoiceChoice,
        openRouterKey: String,
        sonioxKey: String?,
    ): SpeechRecognizing? = when (choice) {
        VoiceChoice.Automatic -> if (sonioxKey != null) {
            SonioxSpeechRecognizer(sonioxKey)
        } else {
            AndroidSpeechRecognizer(appContext)
        }
        VoiceChoice.Soniox -> sonioxKey?.let { SonioxSpeechRecognizer(it) }
        VoiceChoice.AndroidSpeech -> AndroidSpeechRecognizer(appContext)
        is VoiceChoice.OpenRouter -> OpenRouterSpeechRecognizer(openRouterKey, choice.model)
    }

    companion object {
        @Volatile
        private var instance: SessionController? = null

        fun get(context: Context): SessionController =
            instance ?: synchronized(this) {
                instance ?: SessionController(context.applicationContext).also { instance = it }
            }
    }
}
