package com.stardive.android.protocol

import kotlinx.coroutines.flow.Flow

/**
 * A control the user can see, taken from the AccessibilityService node hierarchy.
 */
data class ScreenElement(
    val index: Int,
    val kind: String,
    val label: String,
    val identifier: String = "",
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val password: Boolean = false,
) {
    val centerX: Double get() = x + width / 2.0
    val centerY: Double get() = y + height / 2.0
}

/**
 * One look at the screen.
 */
data class Observation(
    val jpeg: ByteArray?,
    val width: Double,
    val height: Double,
    val elements: List<ScreenElement>,
    val appBundleID: String = "",
    val keyboardVisible: Boolean = false,
    val capturedAtMs: Long = System.currentTimeMillis(),
) {
    fun element(index: Int): ScreenElement? = elements.firstOrNull { it.index == index }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Observation) return false
        return jpeg.contentEquals(other.jpeg) &&
            width == other.width &&
            height == other.height &&
            elements == other.elements &&
            appBundleID == other.appBundleID &&
            keyboardVisible == other.keyboardVisible &&
            capturedAtMs == other.capturedAtMs
    }

    override fun hashCode(): Int {
        var result = jpeg?.contentHashCode() ?: 0
        result = 31 * result + width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + elements.hashCode()
        result = 31 * result + appBundleID.hashCode()
        result = 31 * result + keyboardVisible.hashCode()
        result = 31 * result + capturedAtMs.hashCode()
        return result
    }
}

enum class SwipeDirection(val wireName: String) {
    UP("up"),
    DOWN("down"),
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun fromWire(value: String): SwipeDirection? =
            entries.firstOrNull { it.wireName.equals(value, ignoreCase = true) }
    }
}

/**
 * One step decided by a model.
 *
 * Line format:
 *   tap <number>
 *   tap_xy <x> <y>
 *   type "<text>"
 *   enter
 *   swipe <up|down|left|right>
 *   home
 *   back
 *   open "<app name>"
 *   wait <seconds>
 *   confirm "<what>"
 *   say "<text>"
 *   done "<few words>"
 */
sealed class Action {
    data class Tap(val element: Int) : Action()
    data class TapPoint(val x: Double, val y: Double) : Action()
    data class Type(val text: String) : Action()
    data object Enter : Action()
    data class Swipe(val direction: SwipeDirection) : Action()
    data object Home : Action()
    data object Back : Action()
    data class Open(val app: String) : Action()
    data class Volume(val mode: String) : Action()
    data class Brightness(val mode: String) : Action()
    data class Torch(val on: Boolean) : Action()
    data class Media(val command: String) : Action()
    data object QuickSettings : Action()
    data object Notifications : Action()
    data object Recents : Action()
    data object SplitScreen : Action()
    data object Screenshot : Action()
    data object LockScreen : Action()
    data object ShowNumbers : Action()
    data object HideNumbers : Action()
    data class SetAlarm(val hour: Int, val minute: Int, val label: String = "") : Action()
    data class SetTimer(val seconds: Int, val label: String = "") : Action()
    data class Dial(val number: String) : Action()
    data class OpenUrl(val url: String) : Action()
    data class SearchInApp(val app: String, val query: String) : Action()
    data class SystemPanel(val panel: String) : Action()
    data class Plan(val steps: List<String>) : Action()
    data class Verify(val check: String) : Action()
    data class ListDir(val path: String) : Action()
    data class InspectFile(val path: String) : Action()
    data class MakeDir(val path: String) : Action()
    data class MoveFile(val from: String, val to: String) : Action()
    data class RenameFile(val path: String, val newName: String) : Action()
    data class OrganizeDir(val path: String) : Action()
    data object Rollback : Action()
    data class Shell(val command: String) : Action()
    data class Wait(val seconds: Double) : Action()
    data class Confirm(val what: String) : Action()
    data class Say(val text: String) : Action()
    data class Done(val summary: String) : Action()

    val touchesPhone: Boolean
        get() = when (this) {
            is Confirm, is Say, is Done, is Plan, is Verify,
            is ListDir, is InspectFile, is MakeDir, is MoveFile,
            is RenameFile, is OrganizeDir, is Rollback, is Shell,
            -> false
            else -> true
        }

    val isTap: Boolean
        get() = this is Tap || this is TapPoint
}

interface PhoneControl {
    suspend fun observe(includeImage: Boolean): Observation

    suspend fun perform(action: Action, decidedFrom: Observation)

    suspend fun perform(taps: List<Action>, decidedFrom: Observation) {
        for (tap in taps) {
            perform(tap, decidedFrom)
        }
    }

    /** Optional structured tool executor (file/dir ops, rollback, safe shell). Returns null if unsupported. */
    suspend fun executeTool(action: Action): com.stardive.android.agent.ToolResult? = null
}

data class CompletedStep(
    val action: Action,
    val target: String = "",
    val outcome: String = "ok",
)

data class ModelRequest(
    val instruction: String,
    val observation: Observation,
    val history: List<CompletedStep> = emptyList(),
    val sentenceUnfinished: Boolean = false,
    val memoryContext: String = "",
    val taskStateContext: String = "",
    val recoveryHint: String = "",
    val untrustedToolOutput: String = "",
)

data class ModelTiming(
    val firstTokenMs: Double,
    val firstActionMs: Double,
    val totalMs: Double,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
)

sealed class ModelEvent {
    data class ActionEvent(val action: Action) : ModelEvent()
    data class Finished(val timing: ModelTiming) : ModelEvent()
}

interface ActionModel {
    val name: String
    fun actions(forRequest: ModelRequest): Flow<ModelEvent>
}

sealed class SpeechEvent {
    data class Partial(val text: String) : SpeechEvent()
    data class Utterance(val text: String) : SpeechEvent()
    data class Failed(val reason: String) : SpeechEvent()
}

interface SpeechRecognizing {
    val events: Flow<SpeechEvent>
    suspend fun start(sampleRate: Int)
    fun append(pcm16: ByteArray)
    suspend fun stop()
}

enum class AgentPhase {
    LISTENING, THINKING, ACTING, CONFIRMING, DONE, ERROR
}

data class AgentStatus(
    val phase: AgentPhase,
    val label: String,
    val detail: String = "",
    val countdown: Int? = null,
)
