package com.stardive.android.agent

import com.stardive.android.protocol.Action
import com.stardive.android.protocol.Observation

enum class ScreenTrust {
    AS_OBSERVED,
    FOCUS_ONLY,
    UNKNOWN;

    fun permits(action: Action): Boolean = when {
        this == AS_OBSERVED || action.isStructuredTool -> true
        this == FOCUS_ONLY && (action is Action.Type || action is Action.Enter) -> true
        else -> false
    }

    fun after(action: Action, decidedFrom: Observation): ScreenTrust {
        return when (action) {
            is Action.Wait, is Action.Confirm, is Action.Say, is Action.Done,
            is Action.Volume, is Action.Brightness, is Action.Torch, is Action.Media,
            is Action.Screenshot, is Action.ShowNumbers, is Action.HideNumbers,
            is Action.SetAlarm, is Action.SetTimer,
            is Action.Plan, is Action.Verify, is Action.ListDir, is Action.InspectFile,
            is Action.MakeDir, is Action.MoveFile, is Action.RenameFile, is Action.OrganizeDir,
            is Action.Rollback, is Action.Shell,
            -> this
            is Action.Type -> FOCUS_ONLY
            is Action.Enter, is Action.Swipe, is Action.Home, is Action.Back, is Action.Open,
            is Action.QuickSettings, is Action.Notifications, is Action.Recents, is Action.SplitScreen,
            is Action.LockScreen, is Action.Dial, is Action.OpenUrl, is Action.SearchInApp,
            is Action.SystemPanel,
            -> UNKNOWN
            is Action.Tap -> {
                val el = decidedFrom.element(action.element) ?: return UNKNOWN
                when {
                    el.isKey -> this
                    el.isTextInput -> FOCUS_ONLY
                    else -> UNKNOWN
                }
            }
            is Action.TapPoint -> {
                if (decidedFrom.isOnKeypad(action.x, action.y)) return this
                if (decidedFrom.elementAt(action.x, action.y)?.isTextInput == true) FOCUS_ONLY else UNKNOWN
            }
        }
    }
}
