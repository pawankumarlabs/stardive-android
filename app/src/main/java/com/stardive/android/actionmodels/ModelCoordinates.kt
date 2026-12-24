package com.stardive.android.actionmodels

import com.stardive.android.protocol.Action
import kotlin.math.abs
import kotlin.math.round

enum class ModelCoordinates {
    POINTS,
    NORMALIZED_1000;

    fun toScreen(action: Action, width: Double, height: Double): Action = when (action) {
        is Action.TapPoint -> {
            if (this == NORMALIZED_1000 && width > 0 && height > 0) {
                Action.TapPoint(x = action.x * width / 1000.0, y = action.y * height / 1000.0)
            } else {
                action
            }
        }
        else -> action
    }

    fun fromScreen(action: Action, width: Double, height: Double): Action = when (action) {
        is Action.TapPoint -> {
            val pt = fromScreen(action.x, action.y, width, height)
            Action.TapPoint(pt.first, pt.second)
        }
        else -> action
    }

    fun fromScreen(x: Double, y: Double, width: Double, height: Double): Pair<Double, Double> {
        return if (this == NORMALIZED_1000 && width > 0 && height > 0) {
            Pair((x / width) * 1000.0, (y / height) * 1000.0)
        } else {
            Pair(x, y)
        }
    }

    internal fun roundCoord(v: Double): Int =
        if (v.isFinite() && abs(v) < 1e15) round(v).toInt() else 0
}
