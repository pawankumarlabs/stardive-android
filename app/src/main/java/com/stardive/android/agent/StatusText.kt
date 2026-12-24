package com.stardive.android.agent

import com.stardive.android.protocol.Action
import com.stardive.android.protocol.AgentPhase
import com.stardive.android.protocol.AgentStatus
import com.stardive.android.protocol.ModelTiming

sealed class TaskFailure(override val message: String) : Exception(message) {
    class Model(val detailText: String) : TaskFailure(detailText)
    class Phone(val detailText: String) : TaskFailure(detailText)
    class Limit(val detailText: String) : TaskFailure(detailText)

    val label: String
        get() = when (this) {
            is Model -> "Model Error"
            is Phone -> "Phone Error"
            is Limit -> "Step Limit"
        }

    companion object {
        fun describe(error: Throwable): String {
            val raw = error.message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
                .ifEmpty { error.javaClass.simpleName }
            return if (raw.length > 120) raw.take(119) + "\u2026" else raw
        }
    }
}

val Action.statusLabel: String
    get() = when (this) {
        is Action.Tap, is Action.TapPoint -> "Tapping"
        is Action.Type -> "Typing"
        is Action.Enter -> "Entering"
        is Action.Swipe -> "Scrolling"
        is Action.Home -> "Going Home"
        is Action.Back -> "Going Back"
        is Action.Open -> "Opening $app"
        is Action.Volume -> "Volume $mode"
        is Action.Brightness -> "Brightness $mode"
        is Action.Torch -> if (on) "Torch On" else "Torch Off"
        is Action.Media -> "Media $command"
        is Action.QuickSettings -> "Quick Settings"
        is Action.Notifications -> "Notifications"
        is Action.Recents -> "Recent Apps"
        is Action.SplitScreen -> "Split Screen"
        is Action.Screenshot -> "Screenshot"
        is Action.LockScreen -> "Locking"
        is Action.ShowNumbers -> "Showing Numbers"
        is Action.HideNumbers -> "Hiding Numbers"
        is Action.SetAlarm -> String.format(java.util.Locale.US, "Alarm %02d:%02d", hour, minute)
        is Action.SetTimer -> if (seconds >= 60 && seconds % 60 == 0) "Timer ${seconds / 60}m" else "Timer ${seconds}s"
        is Action.Dial -> "Dial $number"
        is Action.OpenUrl -> "Opening $url"
        is Action.SearchInApp -> "Searching $app"
        is Action.SystemPanel -> "Opening $panel"
        is Action.Plan -> "Planning (${steps.size} steps)"
        is Action.Verify -> "Verifying"
        is Action.ListDir -> "Inspecting folder"
        is Action.InspectFile -> "Inspecting file"
        is Action.MakeDir -> "Creating folder"
        is Action.MoveFile -> "Moving file"
        is Action.RenameFile -> "Renaming file"
        is Action.OrganizeDir -> "Organizing folder"
        is Action.Rollback -> "Rolling back"
        is Action.Shell -> "Running command"
        is Action.Wait -> "Waiting"
        is Action.Confirm -> "Confirming"
        is Action.Say -> "Answering"
        is Action.Done -> "Done"
    }

object AgentStatuses {
    val listening = AgentStatus(AgentPhase.LISTENING, "Listening")
    fun thinking(about: String) = AgentStatus(AgentPhase.THINKING, "Thinking", detail = about)
    fun acting(action: Action, detail: String) = AgentStatus(AgentPhase.ACTING, action.statusLabel, detail = detail)
    fun confirming(what: String, secondsLeft: Int) = AgentStatus(AgentPhase.CONFIRMING, "Confirming", detail = what, countdown = secondsLeft)
    fun done(detail: String) = AgentStatus(AgentPhase.DONE, "Done", detail = detail)
    fun halted(label: String, detail: String) = AgentStatus(AgentPhase.DONE, label, detail = detail)
    fun failed(failure: TaskFailure) = AgentStatus(AgentPhase.ERROR, failure.label, detail = failure.message)
}

data class TaskMetrics(
    var instruction: String,
    var utteranceReceivedAtMs: Long,
    var startedEarlyByMs: Long = 0L,
    var firstActionEmittedAfterMs: Long? = null,
    var firstActionPerformedAfterMs: Long? = null,
    var totalTimeMs: Long = 0L,
    var actions: Int = 0,
    var modelCalls: Int = 0,
    var earlyModelCalls: Int = 0,
    val modelTimings: MutableList<ModelTiming> = mutableListOf(),
    var outcome: String = "",
)
