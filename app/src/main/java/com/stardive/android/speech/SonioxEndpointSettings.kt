package com.stardive.android.speech

data class SonioxEndpointSettings(
    val latencyAdjustmentLevel: Int = 3,
    val sensitivity: Double = 0.5,
    val maxDelayMs: Long = 900L,
    val fallbackDelayMs: Long? = 1300L,
)
